package com.barberflow.app.ajustes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.hasActiveNeighborhoodWithSameName
import com.barberflow.app.adega.ui.AdegaMoney
import com.barberflow.app.lojapronta.Acao
import com.barberflow.app.lojapronta.Cartao
import com.barberflow.app.lojapronta.Linha
import com.barberflow.app.lojapronta.Secao
import com.barberflow.app.ui.shell.AjusteItem
import java.util.UUID

private const val VALOR_INVALIDO = "Valor inválido. Ex.: 7,00"
private const val NAO_ENTREGO = "Não entrego"

/** Valores de [aberto] que não são o id de um bairro. */
private const val BAIRRO_NOVO = "novo"
private const val OUTROS_BAIRROS = "outros"

private val DINHEIRO = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done)

internal fun taxaEmTexto(centavos: Long): String = if (centavos == 0L) "Grátis" else AdegaMoney.format(centavos)

@Composable
internal fun PaginaEntrega(p: NaPagina) {
    var aberto by rememberSaveable { mutableStateOf<String?>(null) }
    // A lista fica rolada onde estava quando a pessoa volta de um bairro.
    val guardaRolagem = rememberSaveableStateHolder()
    val fechar = { aberto = null }
    when (val qual = aberto) {
        null -> guardaRolagem.SaveableStateProvider("lista") { ListaDeTaxas(p) { aberto = it } }
        OUTROS_BAIRROS -> PaginaOutrosBairros(p, fechar)
        else -> PaginaBairro(p, p.dados.bairros.firstOrNull { it.id == qual }, fechar)
    }
}

@Composable
private fun ListaDeTaxas(p: NaPagina, abrir: (String) -> Unit) {
    val casa = p.dados.casa
    val loja = p.dados.loja
    var mudandoTempo by rememberSaveable { mutableStateOf(false) }
    PaginaDeAjuste("Entrega e taxas", p.ocupado, p.voltar) {
        Cartao({
            LinhaDeChave("Faço entrega", casa.entregaAtiva, !p.ocupado) { ligar ->
                p.host.gravarNaHora(if (ligar) "Entrega ligada." else "Entrega desligada.") {
                    mudarCasa(p.db, { _, depois -> semJeitoDeReceber(depois) }) { it.copy(entregaAtiva = ligar) }
                }
            }
        })
        Secao("Taxa de cada bairro")
        // Os que ela tirou ficam no fim, com a taxa guardada: voltar a entregar não pede cadastrar de novo.
        val bairros = p.dados.bairros.sortedWith(compareByDescending<Neighborhood> { it.active }.thenBy { it.sortOrder })
        Cartao(
            *bairros.map { bairro ->
                @Composable { Linha(bairro.name, if (bairro.active) taxaEmTexto(bairro.deliveryFeeCents) else NAO_ENTREGO, !p.ocupado) { abrir(bairro.id) } }
            }.toTypedArray(),
            {
                Linha("Outros bairros", loja.cityDeliveryFeeCents?.let(::taxaEmTexto) ?: NAO_ENTREGO, !p.ocupado) { abrir(OUTROS_BAIRROS) }
            },
        )
        BotaoDeTexto("+ Outro bairro", !p.ocupado) { abrir(BAIRRO_NOVO) }
        Cartao(
            {
                Linha("Tempo de entrega", tempoEmTexto(loja.estimatedDeliveryMinMinutes, loja.estimatedDeliveryMaxMinutes), !p.ocupado) { mudandoTempo = true }
            },
            {
                val minimo = if (loja.minOrderCents == 0L) "Sem mínimo" else AdegaMoney.format(loja.minOrderCents)
                Linha("Pedido mínimo", minimo, !p.ocupado) { p.abrir(AjusteItem.MINIMO) }
            },
        )
    }
    if (mudandoTempo) {
        EscolherTempo(
            "Tempo de entrega", loja.estimatedDeliveryMinMinutes, loja.estimatedDeliveryMaxMinutes, p.ocupado,
            aoFechar = { mudandoTempo = false },
        ) { de, ate ->
            mudandoTempo = false
            p.host.gravarNaHora("Tempo de entrega salvo.") {
                mudarLoja(p.db) { it.copy(estimatedDeliveryMinMinutes = de, estimatedDeliveryMaxMinutes = ate) }
            }
        }
    }
}

@Composable
private fun PaginaBairro(p: NaPagina, bairro: Neighborhood?, aoFechar: () -> Unit) {
    BackHandler { if (!p.ocupado) aoFechar() }
    val nomeDeHoje = bairro?.name.orEmpty()
    val taxaDeHoje = bairro?.let { AdegaMoney.inputText(it.deliveryFeeCents) }.orEmpty()
    var nome by rememberSaveable { mutableStateOf(nomeDeHoje) }
    var taxa by rememberSaveable { mutableStateOf(taxaDeHoje) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, aoFechar)
    val centavos = AdegaMoney.parseBrlCents(taxa)
    val escrito = nome.trim()
    val erroNome = when {
        escrito.isEmpty() -> "Escreva o nome do bairro."
        escrito.length > 60 -> "Use no máximo 60 caracteres."
        hasActiveNeighborhoodWithSameName(p.dados.bairros, escrito, excludeId = bairro?.id) -> "Esse bairro já está na lista."
        else -> null
    }
    val removido = bairro != null && !bairro.active

    fun gravar(mensagem: String, ativo: Boolean) {
        conferido = true
        if (erroNome != null || centavos == null) return
        gravacao.gravar(mensagem) {
            RoomStoreRepository(p.db).saveNeighborhood(
                Neighborhood(
                    id = bairro?.id ?: UUID.randomUUID().toString(),
                    name = escrito,
                    deliveryFeeCents = centavos,
                    sortOrder = bairro?.sortOrder ?: ((p.dados.bairros.maxOfOrNull { it.sortOrder } ?: 0) + 1),
                    active = ativo,
                ),
            )
            null
        }
    }

    PaginaDeAjuste(
        titulo = nomeDeHoje.ifEmpty { "Novo bairro" },
        ocupado = p.ocupado,
        aoVoltar = aoFechar,
        mudou = nome != nomeDeHoje || taxa != taxaDeHoje,
        erro = gravacao.erro,
        salvar = Acao(if (removido) "Voltar a entregar aqui" else "Salvar") { gravar("$escrito salvo.", ativo = true) },
    ) {
        Campo(
            "Bairro", nome, { nome = it; gravacao.mexeu() }, p.ocupado,
            erro = erroNome.takeIf { conferido },
            exemplo = "Ex.: Jardim América",
            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        )
        Campo(
            "Taxa de entrega", taxa, { taxa = it; gravacao.mexeu() }, p.ocupado,
            erro = VALOR_INVALIDO.takeIf { conferido && centavos == null },
            ajuda = "O robô cobra esse valor. Escreva 0 para entregar grátis.",
            exemplo = "6,00", prefixo = "R$ ", teclado = DINHEIRO,
        )
        if (bairro != null && bairro.active) {
            BotaoVermelho("Remover este bairro", !p.ocupado) {
                // Só para de entregar: o que ela escreveu e não salvou não entra junto.
                gravacao.gravar("O robô não entrega mais em ${bairro.name}.") {
                    RoomStoreRepository(p.db).saveNeighborhood(bairro.copy(active = false))
                    null
                }
            }
        }
    }
}

@Composable
private fun PaginaOutrosBairros(p: NaPagina, aoFechar: () -> Unit) {
    BackHandler { if (!p.ocupado) aoFechar() }
    val hoje = p.dados.loja.cityDeliveryFeeCents
    val taxaDeHoje = hoje?.let(AdegaMoney::inputText).orEmpty()
    var entrega by rememberSaveable { mutableStateOf(hoje != null) }
    var taxa by rememberSaveable { mutableStateOf(taxaDeHoje) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, aoFechar)
    val centavos = AdegaMoney.parseBrlCents(taxa)
    PaginaDeAjuste(
        titulo = "Outros bairros",
        ocupado = p.ocupado,
        aoVoltar = aoFechar,
        mudou = entrega != (hoje != null) || (entrega && taxa != taxaDeHoje),
        erro = gravacao.erro,
        salvar = Acao("Salvar") {
            conferido = true
            if (!entrega || centavos != null) {
                gravacao.gravar(if (entrega) "Taxa dos outros bairros salva." else "O robô só entrega nos bairros da lista.") {
                    mudarLoja(p.db) { it.copy(cityDeliveryFeeCents = if (entrega) centavos else null) }
                }
            }
        },
    ) {
        Explicacao("Para quem mora fora dos bairros da lista.")
        Cartao({ LinhaDeChave("Entrego nos outros bairros", entrega, !p.ocupado) { entrega = it; gravacao.mexeu() } })
        if (entrega) {
            Campo(
                "Taxa de entrega", taxa, { taxa = it; gravacao.mexeu() }, p.ocupado,
                erro = VALOR_INVALIDO.takeIf { conferido && centavos == null },
                ajuda = "O robô cobra esse valor. Escreva 0 para entregar grátis.",
                exemplo = "9,00", prefixo = "R$ ", teclado = DINHEIRO,
            )
        }
    }
}

@Composable
internal fun PaginaMinimo(p: NaPagina) {
    val hoje = AdegaMoney.inputText(p.dados.loja.minOrderCents)
    var valor by rememberSaveable { mutableStateOf(hoje) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, p.fechar)
    val centavos = AdegaMoney.parseBrlCents(valor)
    PaginaDeAjuste(
        titulo = "Pedido mínimo",
        ocupado = p.ocupado,
        aoVoltar = p.voltar,
        mudou = valor != hoje,
        erro = gravacao.erro,
        salvar = Acao("Salvar") {
            conferido = true
            if (centavos != null) gravacao.gravar("Pedido mínimo salvo.") { mudarLoja(p.db) { it.copy(minOrderCents = centavos) } }
        },
    ) {
        Explicacao("Só para entrega. Quem busca no local não tem mínimo.")
        Campo(
            "Valor mínimo", valor, { valor = it; gravacao.mexeu() }, p.ocupado,
            erro = VALOR_INVALIDO.takeIf { conferido && centavos == null },
            ajuda = "Escreva 0 para não ter mínimo.",
            exemplo = "20,00", prefixo = "R$ ", teclado = DINHEIRO,
        )
    }
}

@Composable
internal fun PaginaRetirada(p: NaPagina) {
    val casa = p.dados.casa
    var endereco by rememberSaveable { mutableStateOf(casa.enderecoDaCasa) }
    var de by rememberSaveable { mutableIntStateOf(casa.retiradaMinMinutes) }
    var ate by rememberSaveable { mutableIntStateOf(casa.retiradaMaxMinutes) }
    var mudandoTempo by rememberSaveable { mutableStateOf(false) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, p.fechar)
    val escrito = endereco.trim()
    // Com a retirada desligada o endereço é opcional: o robô só o usa para responder onde a casa fica.
    var precisaDoEndereco by rememberSaveable { mutableStateOf(casa.retiradaAtiva) }
    fun erroDoEndereco(precisa: Boolean) = when {
        escrito.isEmpty() && precisa -> "Escreva o endereço. O robô manda para quem vai buscar."
        escrito.length > 200 -> "Use no máximo 200 caracteres."
        else -> null
    }

    fun gravar(ativa: Boolean, mensagem: String) {
        conferido = true
        precisaDoEndereco = ativa
        if (erroDoEndereco(ativa) != null) return
        gravacao.gravar(mensagem) {
            mudarCasa(p.db) { it.copy(retiradaAtiva = ativa, enderecoDaCasa = escrito, retiradaMinMinutes = de, retiradaMaxMinutes = ate) }
        }
    }
    val mudou = endereco != casa.enderecoDaCasa || de != casa.retiradaMinMinutes || ate != casa.retiradaMaxMinutes
    PaginaDeAjuste(
        titulo = "Retirada no local",
        ocupado = p.ocupado,
        aoVoltar = p.voltar,
        mudou = mudou,
        erro = gravacao.erro,
        salvar = if (casa.retiradaAtiva) Acao("Salvar") { gravar(true, "Retirada salva.") } else Acao("Ligar retirada") { gravar(true, "Retirada ligada.") },
        alternativa = when {
            casa.retiradaAtiva -> Acao("Desligar retirada") {
                gravacao.gravar("Retirada desligada.") {
                    mudarCasa(p.db, { _, depois -> semJeitoDeReceber(depois) }) { it.copy(retiradaAtiva = false) }
                }
            }
            mudou -> Acao("Salvar sem ligar") { gravar(false, "Salvo. A retirada continua desligada.") }
            else -> null
        },
    ) {
        Explicacao("O cliente vem buscar o pedido.")
        Campo(
            "Endereço para buscar", endereco,
            { endereco = it.replace('\r', ' ').replace('\n', ' '); gravacao.mexeu() },
            p.ocupado,
            erro = if (conferido) erroDoEndereco(precisaDoEndereco) else null,
            ajuda = "O robô também manda quando perguntam onde fica.",
            exemplo = "Ex.: Rua do Mercado, 120", umaLinha = false,
            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        )
        CampoQueAbre("Fica pronto em", tempoEmTexto(de, ate), p.ocupado) { mudandoTempo = true }
    }
    if (mudandoTempo) {
        EscolherTempo("Fica pronto em", de, ate, p.ocupado, aoFechar = { mudandoTempo = false }) { novoDe, novoAte ->
            de = novoDe
            ate = novoAte
            mudandoTempo = false
        }
    }
}
