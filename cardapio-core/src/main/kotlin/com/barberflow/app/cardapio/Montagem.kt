package com.barberflow.app.cardapio

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * O que o motor precisa saber de fora, no instante do turno. A pausa não tira ninguém do meio do pedido (§4.5, regra 9): [momento] e
 * [conferencias] são calculados sem ela, e [parada] diz se na hora de confirmar a casa está pausada ou fechada na mão.
 * [umPorVez]: escolha do dono da casa. `true`, o robô soma um número por vez; `false`, a primeira resposta encerra a pergunta. Os dois
 * jeitos leem a mesma coisa, então trocar no meio de uma conversa não estraga nada.
 */
data class CasaNoTurno(
    val cardapio: CardapioDaCasa,
    val momento: Momento,
    val conferencias: Map<String, Conferencia>,
    val parada: Boolean,
    val fuso: ZoneId,
    val agora: Instant,
    val umPorVez: Boolean = true,
    /** Fechada na mão com dia da volta marcado além de hoje: o robô diz a data ao cliente a partir de 2 dias. */
    val voltaMarcada: Boolean = false,
)

/** [vendeAlcool]: `false` depois da hora em que a casa para de vender bebida alcoólica (§5.4). Ela some das listas e da conferência. */
fun casaNoTurno(
    cardapio: CardapioDaCasa, turnos: List<Turno>, casa: CasaAgora, agora: Instant, fuso: ZoneId, vendeAlcool: Boolean = true, umPorVez: Boolean = true,
): CasaNoTurno {
    val semPausa = casa.copy(pausa = null)
    val estado = momento(cardapio.cardapios, turnos, casa, agora, fuso).estado
    val semPausaMomento = momento(cardapio.cardapios, turnos, semPausa, agora, fuso)
    return CasaNoTurno(
        cardapio = if (vendeAlcool) cardapio else cardapio.semAlcool(),
        momento = semPausaMomento,
        conferencias = cardapio.cardapios.associate { it.id to podeConfirmar(it.id, cardapio.cardapios, turnos, semPausa, agora, fuso) },
        parada = estado == EstadoDaCasa.PAUSADA || estado == EstadoDaCasa.FECHADA_PELA_CASA,
        fuso = fuso,
        agora = agora,
        umPorVez = umPorVez,
        voltaMarcada = casa.fechada?.soNoDia?.isAfter(semPausaMomento.dia) == true,
    )
}

private fun CardapioDaCasa.semAlcool(): CardapioDaCasa {
    val comAlcool = lista.filter { it.alcool }.map { it.id }.toSet()
    return copy(itens = itens.map { if (it.alcool) it.copy(ativo = false) else it }, opcoes = opcoes.map { if (it.opcaoDaCasaId in comAlcool) it.copy(ativa = false) else it })
}

enum class Tela { INICIO, CATEGORIAS, ITENS, VARIOS, QUANTAS, COMO_QUER, ETAPA, IDADE, CARRINHO, QUAL_LINHA, QUANTIDADE, INGREDIENTES, QUAL_ETAPA, BUSCA }

enum class Acao { QUANTIDADE, TIRAR, INGREDIENTE }

/**
 * O item que está sendo montado, fora do carrinho até ficar completo. Etapa sem chave em `escolhas.porEtapa` ainda não foi respondida;
 * "Nenhum" é a chave com lista vazia. [refazer]: etapas que uma conferência precisa perguntar de novo.
 */
data class Rascunho(
    val itemId: String,
    val cardapioId: String,
    val escolhas: Escolhas = Escolhas(),
    val quantidade: Int = 1,
    val refazer: Set<String> = emptySet(),
    val doCarrinho: Boolean = false,
    /** Etapas respondidas nesta montagem, na ordem em que foram perguntadas (etapa pulada não entra). */
    val perguntadas: List<String> = emptyList(),
    /** O que o adicional tinha quando ele tocou em "Mudar": desistir com "Voltar" devolve isto, em vez de apagar calado. */
    val antesDeMudar: List<String> = emptyList(),
)

/**
 * Conferência em andamento: as linhas passam uma a uma de [fila] para o carrinho. [originais] volta inteiro se o cliente sair com 0 no
 * meio, e [mudancas] junta tudo o que mudou até o fim, para nada ser cobrado diferente sem um resumo novo.
 */
data class EmConferencia(
    val fila: List<LinhaDoCarrinho>,
    val originais: List<LinhaDoCarrinho>,
    val repetindo: Boolean,
    /** A resposta de idade que valia para [originais]. */
    val idadeAntes: Boolean?,
    val atual: LinhaDoCarrinho? = null,
    val mudancas: List<Mudanca> = emptyList(),
    /** A observação do último pedido, quando [repetindo]. Só entra no pedido novo com as linhas: desistir no meio não traz nada. */
    val observacao: String = "",
)

sealed interface Mudanca {
    data class Preco(val nome: String, val antesCents: Long, val agoraCents: Long) : Mudanca
    /** O item acabou, foi desligado ou o cardápio dele fechou. */
    data class Saiu(val nome: String) : Mudanca
    data class Acabou(val nome: String, val opcoes: List<String>) : Mudanca
    /** Saiu porque o cliente disse ter menos de 18. */
    data class SoMaior(val nome: String) : Mudanca
    /** A casa mudou as etapas do item e o cliente respondeu de novo. */
    data class Refeita(val nome: String) : Mudanca
    /** O cliente pediu sem, e a casa não oferece mais tirar. Nunca em silêncio. */
    data class NaoDaParaTirar(val nome: String, val ingrediente: String) : Mudanca
}

/** O estado da montagem. O número que o cliente digita vale sobre [mostrados], a lista que ele viu, com o [limite] que ele viu. */
data class Montagem(
    val tela: Tela = Tela.INICIO,
    val mostrados: List<String> = emptyList(),
    /** O que ele leu em cada um de [mostrados] (nome e preço), resumido em um número; 0 = não se confere. Vazio em conversa antiga. */
    val lidos: List<Int> = emptyList(),
    val limite: Limite = Limite(1, 1),
    val pagina: Int = 0,
    val cardapioId: String? = null,
    val categoriaId: String? = null,
    val rascunho: Rascunho? = null,
    val etapaId: String? = null,
    val escolhidos: List<String> = emptyList(),
    /** O que ele já escolheu na pergunta de agora, um número por vez. Só vira resposta quando a pergunta termina. */
    val marcados: List<String> = emptyList(),
    val acao: Acao? = null,
    val linha: Int? = null,
    /** Linhas que acabaram de entrar ou mudar: a tela do carrinho mostra só elas. Vazio = mostra todas. */
    val destaque: List<Int> = emptyList(),
    /** Uma pergunta por pedido. `null` = ainda não perguntou. */
    val maiorDeIdade: Boolean? = null,
    val carrinho: List<LinhaDoCarrinho> = emptyList(),
    val conferencia: EmConferencia? = null,
    /** As quantidades à espera do "é isso mesmo?", na tela de quantidade. Vazio = nada a confirmar. */
    val aConfirmar: List<Int> = emptyList(),
    /** O total de cada linha que a pergunta mostrou: se não é mais esse, o "sim" não grava. */
    val totaisPerguntados: List<Long> = emptyList(),
    /** Tokens (`item:<id>` ou `sabor:<item>:<opcao>`) da busca em [Tela.BUSCA]. */
    val achados: List<String> = emptyList(),
    val procurado: String = "",
    val tipoDeAchado: TipoDeAchado? = null,
)

sealed interface Passo {
    val montagem: Montagem

    /**
     * [refeita]: número digitado antes de esta mensagem sair não vale. É assim quando a lista mudou por baixo do cliente, na pergunta
     * de idade (o "1" nunca confirma sem ter sido lida) e em toda pergunta da conferência (vem depois do "1" de confirmar).
     */
    data class Mostrar(override val montagem: Montagem, val fala: Fala, val refeita: Boolean = false) : Passo
    data class NaoEntendi(override val montagem: Montagem, val motivo: MotivoRuim, val fala: Fala, val refeita: Boolean) : Passo
    data class Fechar(override val montagem: Montagem) : Passo
    data class MenuPrincipal(override val montagem: Montagem) : Passo
    data class NadaAVenda(override val montagem: Montagem, val avisos: List<String> = emptyList()) : Passo
    /** Pausada ou fechada na mão: o carrinho fica como está. */
    data class CasaParada(override val montagem: Montagem) : Passo
    /** Conferência terminada. Sem [mudancas], pode gravar; com elas, precisa de um resumo novo e de outro "1". [observacao]: ver [EmConferencia]. */
    data class Conferido(override val montagem: Montagem, val mudancas: List<Mudanca>, val repetindo: Boolean, val observacao: String = "") : Passo
}

/** "Fazer pedido": o carrinho guardado, se houver, ou o cardápio. */
fun comecar(m: Montagem, casa: CasaNoTurno): Passo = Motor(casa).run { m.semPendencia().let { if (it.carrinho.isEmpty()) abrir(it) else verCarrinho(it) } }

fun responder(m: Montagem, baloes: List<String>, casa: CasaNoTurno): Passo = Motor(casa).responder(m, baloes)

/** Busca por nome no cardápio. `null` = não é busca. De fora do módulo só por [procurarNoCardapio], que barra as telas de decisão. */
internal fun buscar(m: Montagem, escrito: String, casa: CasaNoTurno): Passo? = Motor(casa).buscar(m, escrito)

/** A mesma pergunta de novo, com o que está à venda agora: para foto, áudio, localização e lista que não chegou a sair. */
fun reexibir(m: Montagem, casa: CasaNoTurno): Passo = Motor(casa).reexibir(m)

/** Confere cada linha antes de gravar: turno, item, opções, idade e preço (§5.6). */
fun reconferir(m: Montagem, casa: CasaNoTurno): Passo {
    val limpa = m.semPendencia()
    if (casa.parada) return Passo.CasaParada(limpa)
    return Motor(casa).conferir(limpa, limpa.carrinho, repetindo = false)
}

/**
 * O último pedido com o cardápio e os preços de hoje. É um pedido novo: troca o carrinho e pergunta a idade de novo.
 * [perdidas]: nomes das linhas gravadas que não abriram mais. O cliente fica sabendo que elas saíram. [observacao]: ver [EmConferencia].
 */
fun repetir(linhas: List<LinhaDoCarrinho>, m: Montagem, casa: CasaNoTurno, perdidas: List<String> = emptyList(), observacao: String = ""): Passo =
    Motor(casa).conferir(m.semPendencia(), linhas.take(MAX_LINHAS), repetindo = true, jaSabe = perdidas.map { Mudanca.Saiu(it) }, observacao = observacao)

/** O carrinho inteiro, com avisos do fechamento (pedido mínimo, o que mudou no pedido repetido). */
internal fun mostrarCarrinho(m: Montagem, casa: CasaNoTurno, avisos: List<String>): Passo = Motor(casa).verCarrinho(m, avisos = avisos, refeita = true)

/** Larga o que estava pela metade. O carrinho fica, e uma conferência interrompida devolve o carrinho de antes dela. */
fun Montagem.semPendencia(): Montagem = when (val k = conferencia) {
    null -> Montagem(maiorDeIdade = maiorDeIdade, carrinho = carrinho)
    else -> Montagem(maiorDeIdade = idadeDepoisDe(k), carrinho = originaisDe(k))
}

/** Desistir de repetir devolve a resposta de antes, mas "menos de 18" dito agora vale para o pedido todo. */
private fun Montagem.idadeDepoisDe(k: EmConferencia): Boolean? = if (maiorDeIdade == false) false else k.idadeAntes

/** O carrinho de antes da conferência, sem a bebida alcoólica de quem acabou de dizer que tem menos de 18. */
private fun Montagem.originaisDe(k: EmConferencia): List<LinhaDoCarrinho> = if (maiorDeIdade == false) k.originais.filterNot { it.retrato.alcool } else k.originais

/** Pergunta em que cabe mais de uma escolha. */
internal fun aceitaVarias(m: Montagem) = m.tela == Tela.INGREDIENTES || (m.tela == Tela.ETAPA && m.limite.max > 1)

/**
 * A resposta desta tela ainda pode continuar no balão seguinte? "1" e logo "3" é carne e frango. Quando o robô soma a cada resposta
 * ([umPorVez]), só as telas em que o cliente escolhe tudo junto precisam disto. Já completa, o balão seguinte não muda nada nela.
 */
fun respostaAberta(p: Pedido, baloes: List<String>, umPorVez: Boolean, entendeu: Boolean): Boolean {
    val m = p.montagem
    return when {
        p.parte != Parte.MONTANDO -> false
        m.tela == Tela.QUANTAS -> !entendeu && numerosDe(baloes).let { it.isNotEmpty() && it.size < m.escolhidos.size }
        m.tela == Tela.VARIOS || (!umPorVez && aceitaVarias(m)) -> escolhasDe(m, baloes).let { it.isNotEmpty() && it.size < m.limite.max }
        else -> false
    }
}

/** [pedaco] completa a resposta [antes]? Número fora da lista, "Voltar" ou escolha a mais ficam de fora: não desmancham o que ele já escolheu. */
fun cabeNaResposta(p: Pedido, antes: List<String>, pedaco: String): Boolean {
    val m = p.montagem
    if (m.tela == Tela.QUANTAS) return numerosDe(listOf(pedaco)).isNotEmpty() && numerosDe(antes + pedaco).size <= m.escolhidos.size
    return escolhasDe(m, listOf(pedaco)).isNotEmpty() && escolhasDe(m, antes + pedaco).size <= m.limite.max
}

/** O que ele tirou destas opções deixa de valer junto com elas. */
private fun Escolhas.sem(opcoes: List<String>) = copy(semIngredientes = semIngredientes.filterNot { it.substringBefore('/') in opcoes }.toSet())

internal val VOLTA_A_LISTA = setOf("voltar", "volta")
private val SAIDAS = setOf(NENHUM, PRONTO, DE_NOVO, VOLTAR, VER_CARRINHO)

/** Os números que são opções de verdade na lista que ele leu, sem repetir. Vazio se algum não for. */
private fun escolhasDe(m: Montagem, baloes: List<String>): List<Int> =
    opcoesDe(baloes).distinct().let { ns -> if (ns.all { n -> m.mostrados.getOrNull(n - 1)?.let { it !in SAIDAS } == true }) ns else emptyList() }

/** "voltar" ou "volta" escrito. Toda tela da montagem sabe para onde ir: na primeira, repetido, contava erro e chamava a casa. */
internal fun pediuVoltar(baloes: List<String>): Boolean = baloes.singleOrNull()?.let(::nomeSimples) in VOLTA_A_LISTA

/** O token de saída foi escolhido sozinho pelo seu número na lista que o cliente viu. */
internal fun saidaSozinha(m: Montagem, baloes: List<String>, token: String): Boolean {
    val pos = m.mostrados.indexOf(token)
    if (pos < 0) return false
    return lerEscolhas(baloes, m.mostrados.size, Limite(1, 1)) == Resposta.Numeros(listOf(pos + 1))
}

/** Opções antes da saída ("Nenhum"/"Ver carrinho") quando `limite.min == 0`; senão, a lista inteira. */
internal fun opcoesParaLer(m: Montagem): Int = if (m.limite.min == 0) m.mostrados.count { it !in SAIDAS } else m.mostrados.size

/** O token de [Resposta.Nenhum] na lista lida, buscado por token e nunca por posição. */
private fun tokenNenhum(m: Montagem): String =
    m.mostrados.firstOrNull { it == NENHUM || it == PRONTO } ?: m.mostrados.first { it == VER_CARRINHO || it == VOLTAR }

/** As opções vêm primeiro; "Nenhum" ou "Pronto" é a seguinte, quando a tela tem. */
internal fun lerVarias(m: Montagem, baloes: List<String>): Resposta {
    val opcoes = m.mostrados.count { it !in SAIDAS }
    val temSaida = NENHUM in m.mostrados || PRONTO in m.mostrados
    return lerEscolhas(baloes, opcoes, Limite(if (temSaida) 0 else 1, m.mostrados.size), pronto = PRONTO in m.mostrados)
}

/** A quantidade que o robô perguntou "é isso mesmo?", se a tela ainda é a da pergunta. */
private fun aEspera(m: Montagem): List<Int>? = m.aConfirmar.takeIf { it.isNotEmpty() && it.size == if (m.tela == Tela.QUANTAS) m.escolhidos.size else 1 }

/** "sim", "isso mesmo", "certo" e "ok" na frente, até quatro seguidos ("ok, isso mesmo"). Sem teto, o grupo repetido estoura a pilha. */
private val SIM_NA_FRENTE = Regex("^\\s*(?:(?:sim|isso(?: mesmo)?|certo|ok)\\b[\\s,.!]*){1,4}", RegexOption.IGNORE_CASE)
/** "não, 1": o que vale vem depois. */
private val NAO_NA_FRENTE = Regex("^\\s*n[aã]o\\b[\\s,.!]*", RegexOption.IGNORE_CASE)
private val SIM_OU_NAO = setOf("sim", "isso", "mesmo", "certo", "ok", "nao", "so", "quero")
private val NAO_E_LETRA_NEM_NUMERO = Regex("[^a-z0-9]+")
private val NAO_SOZINHO = Regex("\\s*n[aã]o[\\s.!]*", RegexOption.IGNORE_CASE)

/** [unidades]: escreveu "10 unidades" onde o nome já conta peças. O número vem lido, mas não entra sem confirmar. */
internal data class LidaQuantidade(val resposta: Resposta, val unidades: Boolean = false, val negado: Boolean = false)

/**
 * A resposta de uma tela de quantidade. Com a pergunta na tela, "sim" ou "ok" repetem o que foi perguntado, "sim, 3" e "só 3" valem 3, e
 * "não" sozinho sai como [Resposta.Nenhum]. "Não, 3" também vale 3, marcado como [LidaQuantidade.negado].
 */
internal fun lerQuantidadeDaTela(m: Montagem, baloes: List<String>, contaPecas: Boolean): LidaQuantidade {
    val esperadas = if (m.tela == Tela.QUANTAS) m.escolhidos.size else 1
    val espera = aEspera(m)
    var ditos = baloes
    var negado = false
    if (espera != null) {
        if (baloes.isNotEmpty() && baloes.all(NAO_SOZINHO::matches)) return LidaQuantidade(Resposta.Nenhum)
        negado = baloes.firstOrNull()?.let(NAO_NA_FRENTE::containsMatchIn) == true
        // Depois do "não", "sim" não vale sim: só o número.
        ditos = (if (negado) listOf(baloes.first().replace(NAO_NA_FRENTE, "")) + baloes.drop(1) else baloes.map { it.replace(SIM_NA_FRENTE, "") })
            .filter { it.isNotBlank() }
        if (!negado && ditos.isEmpty() && baloes.any(SIM_NA_FRENTE::containsMatchIn)) return LidaQuantidade(Resposta.Numeros(espera))
        ditos = ditos.map(::semSoEQuero)
    }
    val lida = lerQuantidades(ditos, esperadas, contaPecas)
    if (lida !is Resposta.Ruim || !contaPecas || ditos.none(::escreveuUnidades)) return LidaQuantidade(lida, negado = negado)
    val semAPalavra = lerQuantidades(ditos, esperadas, contaPecas = false)
    return if (semAPalavra is Resposta.Numeros) LidaQuantidade(semAPalavra, unidades = true, negado = negado) else LidaQuantidade(lida, negado = negado)
}

internal class Motor(private val casa: CasaNoTurno) {
    private val listas = Listas(casa)
    private val c = casa.cardapio

    // ---- Listas

    fun abrir(m: Montagem, avisos: List<String> = emptyList(), refeita: Boolean = false): Passo {
        val limpa = m.semPendencia()
        val entradas = listas.entradas(limpa)
        val atalho = listas.atalho()
        return when {
            entradas.isEmpty() ->
                if (limpa.carrinho.isEmpty()) Passo.NadaAVenda(limpa, avisos.distinct()) else verCarrinho(limpa, avisos = avisos + Avisos.NADA_NOVO, refeita = refeita)
            atalho != null -> abrirCategoria(limpa, atalho, avisos, refeita)
            entradas.size == 1 -> seguir(limpa, entradas.single(), avisos, refeita)
            else -> mostrar(limpa, avisos, refeita)
        }
    }

    /** [escolheu]: ele acabou de tocar nisto. A lista que o robô abre sozinho não pula nada: "Pedir mais" não pode cair dentro da marmita. */
    private fun seguir(m: Montagem, token: String, avisos: List<String>, refeita: Boolean, escolheu: Boolean = false): Passo {
        val id = token.substringAfter(':')
        return if (token.startsWith("cardapio:")) abrirCardapio(m, id, avisos, refeita, escolheu) else abrirCategoria(m, id, avisos, refeita, escolheu)
    }

    private fun abrirCardapio(m: Montagem, id: String, avisos: List<String>, refeita: Boolean, escolheu: Boolean): Passo {
        val categorias = listas.visiveis(id)
        if (categorias.isEmpty() || !listas.podeEntrar(id)) return abrir(m, avisos + encerrou(id), refeita = true)
        if (categorias.size == 1) return abrirCategoria(m, categorias.single().id, avisos, refeita, escolheu)
        return mostrar(m.copy(tela = Tela.CATEGORIAS, cardapioId = id, categoriaId = null, pagina = 0), avisos, refeita)
    }

    private fun abrirCategoria(m: Montagem, id: String, avisos: List<String>, refeita: Boolean, escolheu: Boolean = false): Passo {
        val categoria = c.categorias.firstOrNull { it.id == id } ?: return abrir(m, avisos, refeita = true)
        if (listas.visiveis(categoria.cardapioId).none { it.id == id }) return abrir(m, avisos + Avisos.acabou(listOf(categoria.nome)), refeita = true)
        if (!listas.podeEntrar(categoria.cardapioId)) return abrir(m, avisos + encerrou(categoria.cardapioId), refeita = true)
        val tela = if (categoria.variosDeUmaVez) Tela.VARIOS else Tela.ITENS
        val lista = m.copy(tela = tela, cardapioId = categoria.cardapioId, categoriaId = id, pagina = 0)
        // "Pizzas" e logo "1 Pizza": lista que só repete o nome não pergunta nada. Com `refeita`, o segundo "1" de quem já decorou não vira tamanho.
        val unico = if (escolheu && tela == Tela.ITENS) listas.soRepeteONome(id) else null
        if (unico != null) return escolherItem(lista, unico).let { if (it is Passo.Mostrar) it.copy(refeita = true) else it }
        return mostrar(lista, avisos, refeita)
    }

    private fun encerrou(cardapioId: String) = Avisos.encerrou(c.cardapios.firstOrNull { it.id == cardapioId }?.nome.orEmpty())

    fun verCarrinho(m: Montagem, destaque: List<Int> = emptyList(), avisos: List<String> = emptyList(), refeita: Boolean = false): Passo =
        if (m.carrinho.isEmpty()) abrir(m, avisos, refeita)
        else mostrar(m.semPendencia().copy(tela = Tela.CARRINHO, destaque = destaque), avisos, refeita)

    /** Desenha a tela do estado com o que vale agora. Tela que não existe mais (a categoria sumiu) volta ao começo. */
    private fun mostrar(m: Montagem, avisos: List<String> = emptyList(), refeita: Boolean = false): Passo {
        val d = listas.desenhar(m) ?: return abrir(m, avisos, refeita = true)
        // A quantidade à espera só vale na tela de quantidade; saiu dela, some.
        val espera = if (m.tela == Tela.QUANTAS || m.tela == Tela.QUANTIDADE) m.aConfirmar else emptyList()
        val totais = listas.aPerguntar(m.copy(aConfirmar = espera)).orEmpty().map { it.totalCents }
        val precisaLer = m.tela == Tela.IDADE || m.conferencia != null || espera.isNotEmpty()
        return Passo.Mostrar(m.copy(mostrados = d.opcoes.map { it.token }, lidos = d.opcoes.map { it.lido }, limite = d.limite, pagina = d.pagina, aConfirmar = espera, totaisPerguntados = totais), d.fala(avisos), refeita || precisaLer)
    }

    fun reexibir(m: Montagem): Passo {
        val novo = when {
            m.tela == Tela.ETAPA || m.tela == Tela.COMO_QUER || (m.tela == Tela.IDADE && m.rascunho != null) -> retomar(m)
            m.tela == Tela.QUANTAS || (m.tela == Tela.IDADE && m.escolhidos.isNotEmpty()) -> continuarVarios(m)
            m.tela == Tela.INGREDIENTES && m.rascunho?.let { listas.itemDe(m, it) == null } == true -> continuar(m)
            else -> mostrar(m)
        }
        return if (novo is Passo.Mostrar) novo.copy(refeita = novo.refeita || novo.montagem.mostrados != m.mostrados || novo.montagem.limite != m.limite || (m.lidos.isNotEmpty() && novo.montagem.lidos != m.lidos)) else novo
    }

    private fun naoEntendi(m: Montagem, motivo: MotivoRuim, detalhe: String = "", aviso: String? = null): Passo {
        val novo = reexibir(m)
        if (novo !is Passo.Mostrar) return novo
        // A tela dele não existe mais: vale o aviso do que mudou, e não o erro da lista antiga em cima da nova.
        if (novo.montagem.tela != m.tela || novo.montagem.etapaId != m.etapaId) return novo.copy(refeita = true)
        // "Responda só com o número" faria quem escolheu dois sabores mandar um número de cada vez, e errar de novo.
        val juntos = m.tela == Tela.QUANTAS && m.escolhidos.size > 1 && (motivo == MotivoRuim.NAO_ENTENDI || motivo == MotivoRuim.QUANTIDADES_DIFERENTES)
        val dito = aviso ?: if (juntos) Avisos.quantidadesJuntas(m.escolhidos.size) else Avisos.motivo(motivo, m.limite, detalhe)
        return Passo.NaoEntendi(novo.montagem, motivo, novo.fala.copy(avisos = novo.fala.avisos + dito), novo.refeita)
    }

    // ---- Resposta do cliente

    fun responder(m: Montagem, baloes: List<String>): Passo {
        if (pediuVoltar(baloes)) return voltar(m)
        // "Voltar" e "Escolher de novo" só valem sozinhos: junto de outro número, ninguém sabe o que ele quis.
        if (saidaSozinha(m, baloes, VOLTAR)) return voltar(m)
        if (aceitaVarias(m) && saidaSozinha(m, baloes, DE_NOVO)) return escolherDeNovo(m)
        if (m.tela == Tela.QUANTAS || m.tela == Tela.QUANTIDADE) return quantidade(m, baloes)
        val lida = when {
            aceitaVarias(m) -> lerVarias(m, baloes)
            else -> lerEscolhas(baloes, opcoesParaLer(m), m.limite)
        }
        return when (lida) {
            Resposta.Menu -> Passo.MenuPrincipal(m.semPendencia())
            is Resposta.Ruim -> naoEntendi(m, lida.motivo)
            Resposta.Nenhum -> mudouDesdeQueLeu(m, emptyList()) ?: agir(m, listOf(tokenNenhum(m)))
            is Resposta.Numeros -> mudouDesdeQueLeu(m, lida.valores) ?: agir(m, lida.valores.map { m.mostrados[it - 1] })
        }
    }

    /** As telas de quantidade: o número é sempre quantidade, nunca opção. Depois do "10 vezes mesmo?", o que vier direito entra. */
    private fun quantidade(m: Montagem, baloes: List<String>): Passo {
        val (lida, unidades, negado) = lerQuantidadeDaTela(m, baloes, contaPecas(m, c))
        val respondeu = aEspera(m) != null
        // "Não, 10" para quem perguntou 10: não dá para saber o que ele quer, e nada entra.
        if (negado && lida is Resposta.Numeros && lida.valores == m.aConfirmar) return perguntarSeEIsso(m, lida.valores)
        if (respondeu && unidades) return naoEntendi(m, MotivoRuim.NAO_ENTENDI, aviso = Avisos.SO_AS_VEZES)
        // "Sem cebola" no "10 vezes mesmo?": não vira recado aqui, e o cliente precisa saber disso.
        if (respondeu && lida is Resposta.Ruim && lida.motivo == MotivoRuim.NAO_ENTENDI && pareceFrase(baloes)) {
            return naoEntendi(m, lida.motivo, aviso = "${TelasDoFechamento.NAO_ANOTEI_RECADO} ${Avisos.SO_AS_VEZES}")
        }
        return when (lida) {
            Resposta.Menu -> Passo.MenuPrincipal(m.semPendencia())
            is Resposta.Ruim -> naoEntendi(m, if (umaSo(m, lida.motivo)) MotivoRuim.PASSOU else lida.motivo)
            // Só o "não" à pergunta chega aqui: volta a "quantas vezes?", sem contar erro. O segundo "não" já é nessa tela, e conta.
            Resposta.Nenhum -> mostrar(m.copy(aConfirmar = emptyList()), refeita = true)
            is Resposta.Numeros ->
                if (m.tela == Tela.QUANTAS) quantas(m, lida.valores, respondeu, unidades) else mudarQuantidade(m, lida.valores.single(), respondeu, unidades)
        }
    }

    /** Duas palavras ou mais, sem ser pergunta nem só "não, isso mesmo": é recado, e não um número errado. */
    private fun pareceFrase(baloes: List<String>): Boolean {
        val dito = baloes.joinToString(" ").trimEnd()
        val palavras = nomeSimples(dito).split(NAO_E_LETRA_NEM_NUMERO).filter { p -> p.any { it.isLetter() } }
        return !dito.endsWith('?') && palavras.size >= 2 && palavras.any { it !in SIM_OU_NAO }
    }

    /** A pergunta sai como tela nova: o "10" mandado de novo antes de ele a ler não confirma. */
    private fun perguntarSeEIsso(m: Montagem, quantidades: List<Int>): Passo = mostrar(m.copy(aConfirmar = quantidades), refeita = true)

    /** É o "sim" ao que estava na tela, e o total de agora não é o que ela mostrou. Outro número é pedido novo. */
    private fun mudouOTotal(m: Montagem, quantidades: List<Int>, totais: List<Long>) = quantidades == m.aConfirmar && totais != m.totaisPerguntados

    /** As opções de cada página desta pergunta, com o que está à venda agora. */
    private fun paginas(m: Montagem): List<List<Opcao>> =
        generateSequence(0) { it + 1 }.map { listas.desenhar(m.copy(pagina = it)) to it }.takeWhile { (d, i) -> d?.pagina == i }.map { it.first!!.opcoes }.toList()

    /** A página em que [token] está agora, para voltar à lista onde ele parou e não à primeira. */
    private fun paginaDe(m: Montagem, token: String?): Int = paginas(m).indexOfFirst { p -> p.any { it.token == token } }.coerceAtLeast(0)

    /** "Ver mais" segue depois do último que ele leu: se um item da página acabou, os de baixo sobem e pular uma página os esconderia. */
    private fun proximaPagina(m: Montagem): Int {
        fun semNavegacao(tokens: List<String>) = tokens.takeWhile { it != MAIS && it != ANTES }
        val todos = paginas(m).flatMap { p -> semNavegacao(p.map { it.token }) }
        val ultimo = semNavegacao(m.mostrados).lastOrNull { it in todos } ?: return m.pagina + 1
        return (todos.indexOf(ultimo) + 1) / POR_PAGINA
    }

    /** A casa trocou o nome ou o preço do que ele escolheu depois que a lista saiu: o número era do que ele leu, então a lista vai de novo. */
    private fun mudouDesdeQueLeu(m: Montagem, numeros: List<Int>): Passo? {
        if (m.lidos.size != m.mostrados.size) return null
        // Todas as páginas: se a casa criou itens, o que ele escolheu pode ter ido para a seguinte.
        val agora = paginas(m).flatten().associateBy { it.token }
        // O que ele já tinha marcado também: o preço novo da calabresa entraria calado junto com o frango de agora.
        val jaMarcados = m.marcados.map { m.mostrados.indexOf("opcao:$it") }.filter { it >= 0 }
        val mudaram = (jaMarcados + numeros.map { it - 1 }).distinct().filter { m.lidos[it] != 0 }.mapNotNull { i -> agora[m.mostrados[i]]?.takeIf { it.lido != m.lidos[i] }?.let { it to m.lidos[i] } }
        if (mudaram.isEmpty()) return null
        val novo = reexibir(m) as? Passo.Mostrar ?: return null
        // O tamanho acabou e a pergunta já é outra: sem ele, o sabor sairia por "R$ 0,00". Basta o que a pergunta nova já diz.
        if (novo.montagem.tela != m.tela || novo.montagem.etapaId != m.etapaId) return novo.copy(refeita = true)
        // Só a conta mudou: repetir "Calabresa, R$ 48,00" como novidade confundiria, porque o preço de cada sabor é o mesmo.
        val soAConta = mudaram.all { (o, lido) -> o.lido - lido == LIDO_MAIS_CARO || lido - o.lido == LIDO_MAIS_CARO }
        val aviso = if (soAConta) Avisos.MUDOU_A_CONTA else Avisos.mudouNaLista(mudaram.map { (o, _) -> o.rotulo.removeSuffix(" ✓") })
        return novo.copy(fala = novo.fala.copy(avisos = novo.fala.avisos + aviso), refeita = true)
    }

    /** A casa apagou o acréscimo: para o cliente é igual a ter acabado. Só faltar no tamanho novo dele é outra conversa. */
    private fun OpcaoAVenda.semAcrescimo(etapa: EtapaAVenda) = etapa.etapa.tipo == TipoEtapa.ESCOLHA && opcao.precoCents == null && opcao.precoPorTamanho.isEmpty()

    /** Errou uma das escolhas: a mesma pergunta, do zero. */
    private fun escolherDeNovo(m: Montagem): Passo = m.copy(marcados = emptyList()).let { if (it.tela == Tela.ETAPA) retomar(it, refeita = true) else mostrar(it, refeita = true) }

    /** "3 2" para um item só: ele mandou números demais, não "uma quantidade para cada". */
    private fun umaSo(m: Montagem, motivo: MotivoRuim) = motivo == MotivoRuim.QUANTIDADES_DIFERENTES && (m.tela == Tela.QUANTIDADE || m.escolhidos.size == 1)

    private fun agir(m: Montagem, tokens: List<String>): Passo {
        val token = tokens.first()
        val id = token.substringAfter(':')
        val terminou = NENHUM in tokens || PRONTO in tokens
        val escolhas = tokens.filter { it != NENHUM && it != PRONTO }.map { it.substringAfter(':') }
        return when {
            token == MAIS -> virar(m.copy(pagina = proximaPagina(m)))
            token == ANTES -> virar(m.copy(pagina = m.pagina - 1))
            token == VOLTAR -> voltar(m)
            token == VER_CARRINHO -> verCarrinho(m)
            m.tela == Tela.BUSCA -> escolherDaBusca(m, token)
            m.tela == Tela.VARIOS -> escolherVarios(m, tokens.map { it.substringAfter(':') })
            m.tela == Tela.COMO_QUER -> comoQuer(m, token)
            m.tela == Tela.ETAPA -> responderEtapa(m, escolhas, terminou)
            m.tela == Tela.INGREDIENTES -> tirarIngredientes(m, escolhas, terminou)
            m.tela == Tela.IDADE -> responderIdade(m, token == MAIOR)
            m.tela == Tela.CARRINHO -> noCarrinho(m, token)
            m.tela == Tela.QUAL_LINHA -> comLinha(m, id.toInt())
            m.tela == Tela.QUAL_ETAPA -> repetirMudando(m, id)
            token.startsWith("item:") -> escolherItem(m, id)
            else -> seguir(m, token, emptyList(), refeita = false, escolheu = true)
        }
    }

    private fun virar(m: Montagem): Passo = if (m.tela == Tela.ETAPA) retomar(m, refeita = true) else mostrar(m, refeita = true)

    // ---- Voltar uma pergunta

    /** Desfaz uma pergunta. O carrinho nunca perde linha. */
    private fun voltar(m: Montagem): Passo = when (m.tela) {
        Tela.CATEGORIAS -> abrir(m, refeita = true)
        Tela.ITENS, Tela.VARIOS -> if (VOLTAR in m.mostrados) voltarDaLista(m) else voltarDaPrimeiraLista(m)
        Tela.QUANTAS -> mostrar(m.copy(tela = Tela.VARIOS, escolhidos = emptyList(), pagina = 0), refeita = true)
        Tela.QUANTIDADE, Tela.QUAL_LINHA, Tela.QUAL_ETAPA -> verCarrinho(m, refeita = true)
        Tela.INGREDIENTES -> when {
            m.rascunho != null -> continuar(m.copy(tela = Tela.COMO_QUER, etapaId = null, marcados = emptyList(), pagina = 0), refeita = true)
            m.acao == Acao.INGREDIENTE && listas.comRetiraveis(m).size > 1 ->
                mostrar(m.copy(tela = Tela.QUAL_LINHA, linha = null, marcados = emptyList(), pagina = 0), refeita = true)
            else -> verCarrinho(m, refeita = true)
        }
        Tela.IDADE -> voltarDaIdade(m)
        Tela.COMO_QUER -> voltarDoRascunho(m)
        Tela.ETAPA -> voltarDaEtapa(m)
        Tela.INICIO -> voltarDaPrimeiraLista(m)
        // No carrinho, "voltar" segue o mesmo caminho de "Pedir mais" (que trata carrinho cheio) e nunca tira item.
        Tela.CARRINHO -> pedirMais(m, refeita = true)
        Tela.BUSCA -> abrir(m, refeita = true)
    }

    /** Antes da primeira lista só há o carrinho, que ele deixou com "voltar" ou "Pedir mais"; sem carrinho, a lista de novo. */
    private fun voltarDaPrimeiraLista(m: Montagem): Passo = if (m.carrinho.isEmpty()) abrir(m, refeita = true) else verCarrinho(m, refeita = true)

    private fun voltarDaLista(m: Montagem): Passo {
        val cardapioId = m.cardapioId
        val veioDeCategorias = cardapioId != null && "cardapio:$cardapioId" in listas.entradas(m) && listas.visiveis(cardapioId).size > 1
        return if (veioDeCategorias) abrirCardapio(m.semPendencia(), cardapioId, emptyList(), refeita = true, escolheu = false) else abrir(m, refeita = true)
    }

    private fun voltarDaEtapa(m: Montagem): Passo {
        val r = m.rascunho ?: return abrir(m, refeita = true)
        val item = listas.itemDe(m, r)
        val etapa = item?.etapas?.firstOrNull { it.etapa.id == m.etapaId }
        // Subtela de adicional do produto pronto: volta ao "Como você quer?" com o que já estava confirmado, sem o que marcou agora.
        if (item != null && etapa != null && listas.perguntaComoQuer(m, r, item) && listas.adicional(etapa)) {
            // O chope de quem disse ser menor ainda está nas escolhas: sem tirá-lo, a mesma pergunta voltaria para sempre.
            val semEla = r.escolhas.porEtapa - etapa.etapa.id
            val como = r.copy(escolhas = r.escolhas.copy(porEtapa = if (r.antesDeMudar.isEmpty()) semEla else semEla + (etapa.etapa.id to r.antesDeMudar)))
            return continuar(m.copy(tela = Tela.COMO_QUER, rascunho = como, etapaId = null, marcados = emptyList(), pagina = 0), refeita = true)
        }
        return voltarDoRascunho(m)
    }

    /** Reabre a etapa anterior que foi perguntada (pulada não conta), descartando o que tinha nela. */
    private fun voltarDoRascunho(m: Montagem): Passo {
        val r = m.rascunho ?: return abrir(m, refeita = true)
        val item = listas.itemDe(m, r) ?: return voltarDaPrimeiraPergunta(m, r)
        val perguntaComoQuer = listas.perguntaComoQuer(m, r, item)
        // Só o que vem antes desta pergunta: a mistura que acabou é refeita depois da salada, e voltar dela não pode apagar a salada.
        val anteriores = item.etapas.map { it.etapa.id }.let { ids -> if (m.etapaId == null) ids else ids.takeWhile { it != m.etapaId } }
        val depois = r.perguntadas.filter { it !in anteriores }
        val historico = when {
            r.perguntadas.isNotEmpty() -> anteriores.filter { it in r.perguntadas }
            r.doCarrinho || m.conferencia != null -> emptyList()
            // Estado guardado antes desta versão não tem `perguntadas`: infere pelas etapas anteriores já respondidas.
            else -> item.etapas.filter { it.etapa.id in anteriores && it.etapa.id in r.escolhas.porEtapa && !(perguntaComoQuer && listas.adicional(it)) }.map { it.etapa.id }
        }.toMutableList()
        var escolhas = r.escolhas
        var refazer = r.refazer
        while (historico.isNotEmpty()) {
            val anteriorId = historico.removeAt(historico.lastIndex)
            val removidas = escolhas.porEtapa[anteriorId].orEmpty()
            escolhas = escolhas.sem(removidas).copy(porEtapa = escolhas.porEtapa - anteriorId)
            if (m.conferencia != null) refazer = refazer + anteriorId
            val anterior = item.etapas.firstOrNull { it.etapa.id == anteriorId } ?: continue
            val tamanhoId = listas.tamanhoDe(item, escolhas)
            // Etapa que ficou sem opções desde então também é pulada ao voltar.
            if (listas.possiveis(m, anterior, tamanhoId).isEmpty()) continue
            val novo = r.copy(escolhas = escolhas, refazer = refazer, perguntadas = depois + historico)
            val volta = m.copy(tela = Tela.ETAPA, rascunho = novo, etapaId = anteriorId, marcados = emptyList(), pagina = 0)
            return continuar(volta.copy(pagina = paginaDe(volta, removidas.firstOrNull()?.let { "opcao:$it" })), refeita = true)
        }
        return voltarDaPrimeiraPergunta(m, r)
    }

    /** Na tela de idade, voltar nunca confirma nem recusa 18+: desfaz só o passo que trouxe até aqui. */
    private fun voltarDaIdade(m: Montagem): Passo {
        val r = m.rascunho ?: return mostrar(m.copy(tela = Tela.VARIOS, escolhidos = emptyList(), pagina = 0), refeita = true)
        val etapaId = m.etapaId
        if (etapaId != null && etapaId in r.escolhas.porEtapa) {
            val escolhas = r.escolhas.sem(r.escolhas.porEtapa[etapaId].orEmpty()).copy(porEtapa = r.escolhas.porEtapa - etapaId)
            val novo = r.copy(
                escolhas = escolhas,
                refazer = if (m.conferencia != null) r.refazer + etapaId else r.refazer,
                perguntadas = r.perguntadas - etapaId,
            )
            return continuar(m.copy(tela = Tela.ETAPA, rascunho = novo, etapaId = etapaId, marcados = emptyList(), pagina = 0), refeita = true)
        }
        return voltarDaPrimeiraPergunta(m, r)
    }

    /** Primeira pergunta do item: volta à lista de itens, ao carrinho (mudança/reconferir) ou ao menu (repetir pedido). */
    private fun voltarDaPrimeiraPergunta(m: Montagem, r: Rascunho): Passo {
        val k = m.conferencia
        if (k != null) {
            val limpa = m.semPendencia()
            return if (k.repetindo) Passo.MenuPrincipal(limpa) else verCarrinho(limpa, refeita = true)
        }
        if (r.doCarrinho) {
            val limpa = m.copy(rascunho = null, etapaId = null, marcados = emptyList(), pagina = 0)
            return if (listas.etapasParaRepetir(limpa).size > 1) mostrar(limpa.copy(tela = Tela.QUAL_ETAPA), refeita = true) else verCarrinho(limpa, refeita = true)
        }
        val limpa = m.copy(rascunho = null, etapaId = null, marcados = emptyList(), pagina = 0)
        val catId = m.categoriaId ?: c.itens.firstOrNull { it.id == r.itemId }?.categoriaId
        val pulouLista = catId != null && listas.atalho() != catId && listas.soRepeteONome(catId) != null
        return when {
            catId == null -> abrir(limpa, refeita = true)
            pulouLista -> voltarDaLista(limpa.copy(cardapioId = m.cardapioId ?: r.cardapioId, categoriaId = catId))
            else -> limpa.copy(tela = Tela.ITENS, cardapioId = m.cardapioId ?: r.cardapioId, categoriaId = catId).let { mostrar(it.copy(pagina = paginaDe(it, "item:${r.itemId}")), refeita = true) }
        }
    }

    // ---- Busca

    fun buscar(m: Montagem, escrito: String): Passo? {
        if (m.conferencia != null) return null
        return when (val r = semRegistroVemComoParecido(procurar(m, escrito, casa, listas), escrito, casa.cardapio)) {
            null -> null
            is ResultadoDaBusca.EmFalta -> abrir(m, r.avisos, refeita = true)
            is ResultadoDaBusca.Lista -> mostrar(
                m.semPendencia().copy(tela = Tela.BUSCA, achados = r.tokens, procurado = r.procurado, tipoDeAchado = r.tipo),
                r.avisos,
                refeita = true,
            )
        }
    }

    private fun escolherDaBusca(m: Montagem, token: String): Passo {
        val parSabor = parseSabor(token)
        val itemId = parSabor?.first ?: if (token.startsWith("item:")) token.removePrefix("item:") else return abrir(m, refeita = true)
        val aVenda = listas.itensAVenda(m).firstOrNull { it.item.id == itemId }
        if (aVenda == null) {
            val cat = c.itens.firstOrNull { it.id == itemId }?.let { i -> c.categorias.firstOrNull { it.id == i.categoriaId } }
            val aviso = if (cat != null && !listas.podeEntrar(cat.cardapioId)) encerrou(cat.cardapioId) else Avisos.acabou(listOf(listas.nomeDoItem(itemId)))
            return mostrar(m, listOf(aviso), refeita = true)
        }
        if (m.maiorDeIdade == false && aVenda.item.alcool) {
            return mostrar(m, listOf(Avisos.menor(aVenda.item.nome)), refeita = true)
        }
        val sabor = if (parSabor != null) {
            listas.saboresDisponiveis(m, aVenda).firstOrNull { it.id == parSabor.second } ?: run {
                val aviso = if (m.maiorDeIdade == false && listas.opcaoTemAlcool(parSabor.second)) {
                    Avisos.menor(listas.nomeDaOpcao(parSabor.second))
                } else {
                    Avisos.acabou(listOf(listas.nomeDaOpcao(parSabor.second)))
                }
                return mostrar(m, listOf(aviso), refeita = true)
            }
        } else {
            null
        }
        val cat = c.categorias.firstOrNull { it.id == aVenda.item.categoriaId } ?: return abrir(m, refeita = true)
        val destino = m.copy(
            cardapioId = cat.cardapioId,
            categoriaId = cat.id,
            pagina = 0,
            achados = emptyList(),
            procurado = "",
            tipoDeAchado = null,
        )
        if (cat.variosDeUmaVez) return escolherVarios(destino, listOf(itemId))
        val passo = escolherItem(destino, itemId)
        return if (sabor != null && passo is Passo.Mostrar) {
            passo.copy(fala = passo.fala.copy(avisos = passo.fala.avisos + "Na pergunta do sabor, escolha *${limpo(sabor.nome)}*."))
        } else {
            passo
        }
    }

    // ---- Um item

    private fun escolherItem(m: Montagem, itemId: String): Passo {
        val cardapioId = m.cardapioId.orEmpty()
        if (!listas.podeEntrar(cardapioId)) return abrir(m, listOf(encerrou(cardapioId)), refeita = true)
        return continuar(m.copy(rascunho = Rascunho(itemId, cardapioId)))
    }

    /** A pergunta de agora, sem resposta nova. O que ele via e acabou nesse meio-tempo é dito antes de seguir. */
    private fun retomar(m: Montagem, refeita: Boolean = false): Passo {
        val r = m.rascunho
        val item = r?.let { listas.itemDe(m, it) }
        if (r == null || item == null) return continuar(m, refeita = refeita)
        semTamanho(m, r, item)?.let { return it }
        if (m.tela == Tela.COMO_QUER) return comoQuer(m, "").let { if (refeita && it is Passo.Mostrar) it.copy(refeita = true) else it }
        val etapa = item.etapas.firstOrNull { it.etapa.id == m.etapaId }
        val pulada = etapa == null || listas.possiveis(m, etapa, listas.tamanhoDe(item, r.escolhas)).isEmpty() && etapa.etapa.limite.min == 0
        val nomes = when {
            m.tela != Tela.ETAPA -> emptyList()
            pulada -> m.mostrados.filter { it.startsWith("opcao:") }.map { listas.nomeDaOpcao(it.substringAfter(':')) }
            else -> m.marcados.filter { id -> listas.possiveis(m, etapa!!, listas.tamanhoDe(item, r.escolhas)).none { it.id == id } }.map(listas::nomeDaOpcao)
        }
        val (novo, avisos) = acabaram(m, nomes)
        return continuar(novo, avisos, refeita || avisos.isNotEmpty())
    }

    /**
     * "Como você quer?", do produto que já vem pronto: assim mesmo, com adicional ou sem algum ingrediente. [token] vazio só mostra de novo.
     * O adicional que ele já tinha posto e acabou nesse meio-tempo sai, e é dito antes de qualquer coisa.
     */
    private fun comoQuer(m: Montagem, token: String): Passo {
        val r = m.rascunho ?: return abrir(m)
        val item = listas.itemDe(m, r) ?: return continuar(m)
        val aindaTem = item.etapas.associate { e -> e.etapa.id to listas.possiveis(m, e, null).map { it.id }.toSet() }
        val sumiram = r.escolhas.porEtapa.flatMap { (etapaId, ids) -> ids.filter { it !in aindaTem[etapaId].orEmpty() } }
        if (sumiram.isNotEmpty()) {
            val ficam = r.escolhas.porEtapa.mapValues { (_, ids) -> ids - sumiram.toSet() }.filterValues { it.isNotEmpty() }
            val (novo, avisos) = acabaram(m, sumiram.map(listas::nomeDaOpcao))
            return continuar(novo.copy(rascunho = r.copy(escolhas = r.escolhas.copy(porEtapa = ficam))), avisos, refeita = true)
        }
        val id = token.substringAfter(':')
        return when {
            token == ASSIM -> continuar(m, pronto = true)
            token == INGREDIENTE -> mostrar(m.copy(tela = Tela.INGREDIENTES, linha = null, marcados = r.escolhas.semIngredientes.toList()))
            token.startsWith("por:") && aindaTem[id].isNullOrEmpty() -> continuar(m, listOf(Avisos.acabou(listOf(c.etapas.firstOrNull { it.id == id }?.nome.orEmpty()))), refeita = true)
            token.startsWith("por:") -> {
                // O que ele já tinha posto volta marcado, para somar ou escolher de novo.
                val semEla = r.copy(escolhas = r.escolhas.copy(porEtapa = r.escolhas.porEtapa - id), antesDeMudar = r.escolhas.porEtapa[id].orEmpty())
                continuar(m.copy(tela = Tela.ETAPA, etapaId = id, pagina = 0, rascunho = semEla, marcados = r.escolhas.porEtapa[id].orEmpty()))
            }
            else -> continuar(m)
        }
    }

    /** O tamanho escolhido acabou: avisa e pergunta de novo. */
    private fun semTamanho(m: Montagem, r: Rascunho, item: ItemAVenda): Passo? {
        val etapaId = item.tamanho?.etapa?.id ?: return null
        val pedido = r.escolhas.porEtapa[etapaId].orEmpty()
        if (pedido.isEmpty() || listas.tamanhoDe(item, r.escolhas) != null) return null
        val (novo, avisos) = acabaram(m, pedido.map(listas::nomeDaOpcao))
        return continuar(novo.copy(rascunho = r.copy(escolhas = r.escolhas.copy(porEtapa = r.escolhas.porEtapa - etapaId), perguntadas = r.perguntadas - etapaId)), avisos, refeita = true)
    }

    /** Na conferência, o que acabou também conta como mudança: o pedido precisa de um resumo novo. */
    private fun acabaram(m: Montagem, nomes: List<String>): Pair<Montagem, List<String>> {
        val ditos = nomes.filter { it.isNotEmpty() }
        val k = m.conferencia
        if (nomes.isEmpty()) return m to emptyList()
        if (k == null) return m to listOf(Avisos.acabou(nomes))
        val mudou = Mudanca.Acabou(k.atual?.let(listas::nomeNoAviso).orEmpty(), ditos)
        return m.copy(conferencia = k.copy(mudancas = k.mudancas + mudou)) to listOf(Avisos.mudanca(mudou))
    }

    /** Soma [ids] ao que já estava marcado. A pergunta acaba com [disseFim] ("Nenhum" ou "Pronto") ou quando não cabe mais nada; tudo junto, acaba sempre. */
    private fun responderEtapa(m: Montagem, ids: List<String>, disseFim: Boolean): Passo {
        val terminou = disseFim || !casa.umPorVez
        val r = m.rascunho ?: return abrir(m)
        val etapaId = m.etapaId.orEmpty()
        val item = listas.itemDe(m, r) ?: return perdeu(m, Avisos.acabou(listOf(listas.nomeDoItem(r.itemId))))
        semTamanho(m, r, item)?.let { return it }
        val tamanhoId = listas.tamanhoDe(item, r.escolhas)
        val etapa = item.etapas.firstOrNull { it.etapa.id == etapaId }
        val possiveis = etapa?.let { listas.possiveis(m, it, tamanhoId) }.orEmpty()
        val juntas = (m.marcados + ids).distinct()
        val sumiram = juntas.filter { id -> possiveis.none { it.id == id } }
        if (sumiram.isNotEmpty()) { val (novo, avisos) = acabaram(m, sumiram.map(listas::nomeDaOpcao)); return continuar(novo, avisos, refeita = true) }
        val limite = etapa?.let { listas.limite(it, tamanhoId, possiveis) } ?: Limite(0, 0)
        if (juntas.size > limite.max) {
            // Passou do que ele viu, ou a casa mudou quantos podem ser escolhidos depois que a lista saiu.
            if (limite.max == m.limite.max) return naoEntendi(m, MotivoRuim.PASSOU)
            return continuar(m, listOf(Avisos.motivo(MotivoRuim.PASSOU, limite, "")), refeita = true)
        }
        val sozinho = possiveis.filter { it.id in juntas }.firstOrNull { it.opcao.naoMistura }
        if (juntas.size > 1) { if (sozinho != null) return naoEntendi(m, MotivoRuim.NAO_MISTURA, sozinho.nome) }
        val cabeMais = juntas.size < limite.max && sozinho == null && possiveis.any { it.id !in juntas && !it.opcao.naoMistura }
        // Tudo marcado e ele manda um que já está: quer tirar ou só confirmar? A lista fica, com "Escolher de novo", em vez de cobrar calada.
        if (!disseFim && (terminou || !cabeMais) && ids.isNotEmpty() && juntas.size == m.marcados.size) return continuar(m, listOf(Avisos.jaEscolhido(ids.map(listas::nomeDaOpcao))))
        if (!terminou && cabeMais) {
            val repetidas = if (juntas.size == m.marcados.size) listOf(Avisos.jaEscolhido(ids.map(listas::nomeDaOpcao))) else emptyList()
            // Passa por todas as etapas: a mistura que acabou enquanto ele escolhia a salada é perguntada agora, e não no fim.
            return continuar(m.copy(marcados = juntas), repetidas)
        }
        if (juntas.size < limite.min) { if (limite == m.limite) return naoEntendi(m, MotivoRuim.FALTOU) }
        if (juntas.size < limite.min) return continuar(m, listOf(Avisos.motivo(MotivoRuim.FALTOU, limite, "")), refeita = true)
        val novas = r.escolhas.copy(porEtapa = r.escolhas.porEtapa + (etapaId to juntas))
        val adicionalPronto = etapa != null && listas.perguntaComoQuer(m, r, item) && listas.adicional(etapa)
        val perguntadas = if (adicionalPronto) r.perguntadas else (r.perguntadas - etapaId) + etapaId
        // Acabou sem ele dizer que terminou: o número que já vinha a caminho era desta pergunta, e não pode responder à próxima.
        val encheu = limite.max > 1 && !disseFim
        return continuar(m.copy(rascunho = r.copy(escolhas = novas, perguntadas = perguntadas), marcados = emptyList(), pagina = 0), refeita = encheu)
    }

    /** Leva o item até a próxima pergunta que falta ou, completo, até o carrinho. [pronto]: ele já disse que é assim mesmo. */
    private fun continuar(m: Montagem, avisos: List<String> = emptyList(), refeita: Boolean = false, pronto: Boolean = false): Passo {
        val r = m.rascunho ?: return abrir(m, avisos, refeita)
        val item = listas.itemDe(m, r) ?: return perdeu(m, Avisos.acabou(listOf(listas.nomeDoItem(r.itemId))), avisos)
        // O cardápio dele fechou no meio, com a casa aberta por outro: dizer já, e não depois de ele responder tudo.
        if (m.conferencia == null) { if (!listas.podeEntrar(r.cardapioId)) return perdeu(m, encerrou(r.cardapioId), avisos) }
        if (item.item.alcool) { if (m.maiorDeIdade == false) return perdeu(m, Avisos.menor(item.item.nome), avisos, idade = true) }
        if (temAlcool(item, r.escolhas)) { if (m.maiorDeIdade == null) return mostrar(m.copy(tela = Tela.IDADE), avisos, refeita) }

        val tamanhoId = listas.tamanhoDe(item, r.escolhas)
        val prontas = mutableMapOf<String, List<String>>()
        val perguntaComoQuer = listas.perguntaComoQuer(m, r, item)
        for (etapa in item.etapas) {
            val id = etapa.etapa.id
            val possiveis = listas.possiveis(m, etapa, tamanhoId)
            val limite = listas.limite(etapa, tamanhoId, possiveis)
            val pedidas = r.escolhas.porEtapa[id]
            val conferindo = m.conferencia != null
            // O que ele já tinha escolhido aqui acabou enquanto respondia outra pergunta: voltar a esta sem dizer por quê confunde.
            // O que só não existe no tamanho novo não acabou: a pergunta é refeita sem essa conversa.
            val acabou = pedidas.orEmpty().filter { p -> !conferindo && etapa.opcoes.none { it.id == p && !it.semAcrescimo(etapa) } }
            if (acabou.isNotEmpty()) {
                val ficam = r.copy(escolhas = r.escolhas.copy(porEtapa = r.escolhas.porEtapa - id), perguntadas = r.perguntadas - id)
                return continuar(m.copy(rascunho = ficam, marcados = emptyList()), avisos + Avisos.acabou(acabou.map(listas::nomeDaOpcao)), refeita = true)
            }
            if (possiveis.size < limite.min || possiveis.isEmpty()) {
                // Menor de 18 num combo em que só sobra bebida alcoólica obrigatória; ou a casa mudou a etapa agora.
                val idade = possiveis.size < etapa.opcoesPara(tamanhoId).size
                if (limite.min > 0) return perdeu(m, if (idade) Avisos.menor(item.item.nome) else Avisos.acabou(listOf(item.item.nome)), avisos, idade)
                prontas[id] = emptyList()
                continue
            }
            // No produto pronto, o adicional só é perguntado a quem pediu para colocar.
            val naoPediu = perguntaComoQuer && listas.adicional(etapa) && !(m.tela == Tela.ETAPA && m.etapaId == id)
            val assumeNenhum = pedidas == null && limite.min == 0 && (naoPediu || (conferindo && id !in r.refazer))
            val valida = pedidas != null && listas.serve(pedidas, possiveis, limite)
            if (!valida && !assumeNenhum) {
                val mesma = m.tela == Tela.ETAPA && m.etapaId == id
                // O que acabou sai das marcadas; se a casa baixou o limite para menos do que ele marcou, a pergunta recomeça.
                val marcados = if (mesma) m.marcados.filter { marcado -> possiveis.any { it.id == marcado && !it.opcao.naoMistura } }
                    // Voltou para mudar com tudo marcado: as marcas ficam. Onde só cabe uma, escolher outra é trocar, e a lista vem limpa.
                    .takeIf { it.size < limite.max || (it.size == limite.max && limite.max > 1) }.orEmpty() else emptyList()
                return mostrar(m.copy(tela = Tela.ETAPA, etapaId = id, pagina = if (mesma) m.pagina else 0, marcados = marcados), avisos, refeita)
            }
            prontas[id] = pedidas.orEmpty()
        }
        // Ele tirou a cebola, e a casa mexeu no que dá para tirar antes de o item entrar: nunca em silêncio.
        val tiraveis = retiraveis(item, Escolhas(prontas)).map { it.chave }.toSet()
        val donos = prontas.values.flatten().toSet() + "item"
        val naoSai = m.conferencia == null && r.escolhas.semIngredientes.any { it !in tiraveis && it.substringBefore('/') in donos }
        val ditos = if (naoSai) avisos + Avisos.mudouOQueTira(item.item.nome) else avisos
        if (perguntaComoQuer && (!pronto || naoSai)) {
            // Só o que ainda vale: o chope de quem disse ser menor não pode aparecer como escolhido, nem entrar no preço mostrado.
            val valem = Escolhas(prontas.filter { (id, ids) -> ids.isNotEmpty() || id in r.escolhas.porEtapa })
            val permitidos = retiraveis(item, valem).map { it.chave }.toSet()
            val arrumado = r.copy(antesDeMudar = emptyList(), escolhas = valem.copy(semIngredientes = r.escolhas.semIngredientes.filter { it in permitidos }.toSet()))
            return mostrar(m.copy(tela = Tela.COMO_QUER, rascunho = arrumado, etapaId = null, marcados = emptyList(), pagina = 0), ditos, refeita || naoSai)
        }
        return concluir(m, r, item, prontas, ditos, refeita || naoSai)
    }

    private fun concluir(m: Montagem, r: Rascunho, item: ItemAVenda, porEtapa: Map<String, List<String>>, avisos: List<String>, refeita: Boolean): Passo {
        val semSobras = Escolhas(porEtapa)
        val permitidos = retiraveis(item, semSobras).map { it.chave }.toSet()
        val escolhas = semSobras.copy(semIngredientes = r.escolhas.semIngredientes.filter { it in permitidos }.toSet())
        val linha = montarLinha(item, r.cardapioId, escolhas, r.quantidade, listas.categoriaADizer(item.item)) ?: return perdeu(m, Avisos.CHEIO, avisos)
        if (m.conferencia != null) return linhaConferida(m, m.conferencia, linha, avisos)
        if (!listas.podeEntrar(r.cardapioId)) return perdeu(m, encerrou(r.cardapioId), avisos)
        val junto = juntar(m.carrinho, linha) ?: return verCarrinho(m, avisos = avisos + Avisos.CHEIO, refeita = true)
        val contem = if (!linha.retrato.temEtapas && !listas.perguntaComoQuer(m, r, item)) listOfNotNull(Avisos.contem(listOf(item.item))) else emptyList()
        return verCarrinho(m.copy(carrinho = junto.carrinho), listOf(junto.indice), avisos + contem, refeita)
    }

    /** O item não pode mais ser montado: diz por quê e volta para onde o cliente estava, com o carrinho como estava. */
    private fun perdeu(m: Montagem, motivo: String, avisos: List<String> = emptyList(), idade: Boolean = false): Passo {
        val k = m.conferencia
        if (k != null) {
            val nome = k.atual?.let(listas::nomeNoAviso).orEmpty()
            val mudou = if (idade) Mudanca.SoMaior(nome) else Mudanca.Saiu(nome)
            return prosseguir(m.copy(rascunho = null, etapaId = null, marcados = emptyList(), conferencia = k.copy(atual = null, mudancas = k.mudancas + mudou)), avisos + Avisos.mudanca(mudou))
        }
        if (m.rascunho?.doCarrinho == true) return verCarrinho(m, avisos = avisos + motivo, refeita = true)
        return mostrar(m.copy(tela = Tela.ITENS, rascunho = null, etapaId = null, marcados = emptyList()), avisos + motivo, refeita = true)
    }

    // ---- Vários de uma vez

    private fun escolherVarios(m: Montagem, ids: List<String>): Passo {
        val cardapioId = m.cardapioId.orEmpty()
        if (!listas.podeEntrar(cardapioId)) return abrir(m, listOf(encerrou(cardapioId)), refeita = true)
        // "1" e logo "3" era carne e frango, e não três de carne: a pergunta das quantidades precisa ser lida antes.
        return when (val p = continuarVarios(m.copy(escolhidos = ids))) { is Passo.Mostrar -> p.copy(refeita = true); else -> p }
    }

    private fun continuarVarios(m: Montagem, avisos: List<String> = emptyList()): Passo {
        val itens = m.escolhidos.map { it to listas.aVenda(it) }
        val sumiram = itens.filter { it.second == null }.map { listas.nomeDoItem(it.first) }
        val barrados = if (m.maiorDeIdade == false) itens.mapNotNull { it.second }.filter { it.item.alcool } else emptyList()
        val ficam = itens.mapNotNull { it.second } - barrados.toSet()
        val todos = avisos + (if (sumiram.isEmpty()) emptyList() else listOf(Avisos.acabou(sumiram))) + barrados.map { Avisos.menor(it.item.nome) }
        val refeita = ficam.size != m.escolhidos.size
        // Saiu um item: os números à espera eram da lista antiga e cairiam no item errado.
        val ids = ficam.map { it.item.id }
        val proxima = m.copy(escolhidos = ids, aConfirmar = if (ids == m.escolhidos) m.aConfirmar else emptyList())
        return when {
            ficam.isEmpty() -> mostrar(proxima.copy(tela = Tela.VARIOS), todos, refeita)
            m.maiorDeIdade == null && ficam.any { it.item.alcool } -> mostrar(proxima.copy(tela = Tela.IDADE), todos, refeita)
            else -> mostrar(proxima.copy(tela = Tela.QUANTAS), todos, refeita)
        }
    }

    private fun quantas(m: Montagem, valores: List<Int>, confirmado: Boolean, unidades: Boolean): Passo {
        val itens = m.escolhidos.mapNotNull(listas::aVenda)
        // Acabou, ou virou bebida alcoólica, depois da pergunta das quantidades.
        val faltaIdade = m.maiorDeIdade != true && itens.any { it.item.alcool }
        if (itens.size != m.escolhidos.size || faltaIdade) return continuarVarios(m)
        val cardapioId = m.cardapioId.orEmpty()
        if (!listas.podeEntrar(cardapioId)) return abrir(m, listOf(encerrou(cardapioId)), refeita = true)
        var carrinho = m.carrinho
        val indices = mutableListOf<Int>()
        val totais = mutableListOf<Long>()
        for ((item, quantidade) in itens.zip(valores)) {
            val linha = montarLinha(item, cardapioId, Escolhas(), quantidade, listas.categoriaADizer(item.item))
            val junto = linha?.let { juntar(carrinho, it) } ?: return verCarrinho(m, avisos = listOf(Avisos.CHEIO), refeita = true)
            carrinho = junto.carrinho
            indices += junto.indice
            totais += linha.totalCents
        }
        val perguntar = if (confirmado) mudouOTotal(m, valores, totais) else unidades || itens.zip(valores).any { (item, vezes) -> pedeConfirmacao(item.item.nome, vezes) }
        if (perguntar) return perguntarSeEIsso(m, valores)
        return verCarrinho(m.copy(carrinho = carrinho), indices.distinct(), listOfNotNull(Avisos.contem(itens.map { it.item })))
    }

    private fun responderIdade(m: Montagem, maior: Boolean): Passo {
        val novo = m.copy(maiorDeIdade = maior)
        if (novo.rascunho == null) return continuarVarios(novo)
        val escolhas = novo.rascunho.escolhas
        val barradas = if (maior) emptyList() else escolhas.porEtapa.values.flatten().filter(listas::opcaoTemAlcool)
        val nomes = barradas.map(listas::nomeDaOpcao)
        // Na conferência, o chope que saiu do combo conta como mudança: o pedido precisa de um resumo novo.
        val anotado = novo.conferencia?.let { k -> k.copy(mudancas = k.mudancas + nomes.map { Mudanca.SoMaior(it) }) }
        return continuar(novo.copy(conferencia = anotado), nomes.map(Avisos::menor), refeita = barradas.isNotEmpty())
    }

    // ---- O carrinho

    private fun noCarrinho(m: Montagem, token: String): Passo = when (token) {
        FECHAR -> Passo.Fechar(m)
        PEDIR -> pedirMais(m)
        MUDAR_QUANTIDADE -> qualLinha(m, Acao.QUANTIDADE, m.carrinho.indices.toList())
        TIRAR -> qualLinha(m, Acao.TIRAR, m.carrinho.indices.toList())
        INGREDIENTE -> qualLinha(m, Acao.INGREDIENTE, listas.comRetiraveis(m))
        else -> qualEtapa(m)
    }

    /** Abre o cardápio para incluir mais itens, barrando se o carrinho já chegou ao limite de linhas. */
    private fun pedirMais(m: Montagem, refeita: Boolean = false): Passo =
        if (m.carrinho.size >= MAX_LINHAS) verCarrinho(m, m.destaque, listOf(Avisos.CHEIO), refeita = refeita) else abrir(m, refeita = refeita)

    private fun qualLinha(m: Montagem, acao: Acao, linhas: List<Int>): Passo {
        val com = m.copy(acao = acao)
        return if (linhas.size == 1) comLinha(com, linhas.single()) else mostrar(com.copy(tela = Tela.QUAL_LINHA, pagina = 0))
    }

    private fun comLinha(m: Montagem, indice: Int): Passo {
        val linha = m.carrinho.getOrNull(indice) ?: return verCarrinho(m)
        return when (m.acao) {
            Acao.TIRAR -> verCarrinho(m.copy(carrinho = m.carrinho.filterIndexed { i, _ -> i != indice }), avisos = listOf(Avisos.tirei(linha.retrato.nomeEscrito)))
            // O que já estava tirado volta marcado: quem tira o tomate não quer a cebola de volta.
            Acao.INGREDIENTE -> mostrar(m.copy(tela = Tela.INGREDIENTES, linha = indice, marcados = linha.escolhas.semIngredientes.toList()))
            else -> mostrar(m.copy(tela = Tela.QUANTIDADE, linha = indice))
        }
    }

    private fun mudarQuantidade(m: Montagem, quantidade: Int, confirmado: Boolean, unidades: Boolean): Passo {
        val aumenta = m.linha?.let(m.carrinho::getOrNull)?.takeIf { quantidade > it.quantidade }
        // "8 unidades" sem aumentar continua sem ser entendido: não há o que confirmar.
        if (unidades && aumenta == null) return naoEntendi(m, MotivoRuim.NAO_ENTENDI)
        // O turno acabou: o que já estava no carrinho tem os 15 minutos, mas mais uma marmita é item novo. Diminuir pode.
        m.linha?.let(m.carrinho::getOrNull)?.let { if (quantidade > it.quantidade && !listas.podeEntrar(it.cardapioId)) return verCarrinho(m, listOfNotNull(m.linha), listOf(encerrou(it.cardapioId))) }
        val novo = m.carrinho.mapIndexed { i, l -> if (i == m.linha) l.copy(quantidade = quantidade) else l }
        if (subtotal(novo) == null) return verCarrinho(m, avisos = listOf(Avisos.CHEIO))
        if (aumenta != null) {
            val perguntar = if (confirmado) mudouOTotal(m, listOf(quantidade), listOf(aumenta.copy(quantidade = quantidade).totalCents))
                else unidades || pedeConfirmacao(aumenta, quantidade)
            if (perguntar) return perguntarSeEIsso(m, listOf(quantidade))
        }
        return verCarrinho(m.copy(carrinho = novo), listOfNotNull(m.linha))
    }

    /** Troca o que estava tirado naquela linha pelo que ele respondeu agora. O preço não muda. */
    private fun tirarIngredientes(m: Montagem, chaves: List<String>, disseFim: Boolean): Passo {
        val juntas = (m.marcados + chaves).distinct()
        val retiraveis = listas.retiraveisAgora(m)
        val encheu = retiraveis.size > 1 && !disseFim
        // Repetiu um já tirado (quer de volta?): a tela fica, com "Escolher de novo", em vez de fechar como se tivesse entendido.
        if (casa.umPorVez && !disseFim && (juntas.size < retiraveis.size || juntas.size == m.marcados.size)) {
            val repetidas = retiraveis.filter { it.chave in chaves }.map { it.nome }
            return mostrar(m.copy(marcados = juntas), if (juntas.size == m.marcados.size) listOf(Avisos.jaTirei(repetidas)) else emptyList())
        }
        val r = m.rascunho
        if (r != null) return continuar(m.copy(tela = Tela.COMO_QUER, rascunho = r.copy(escolhas = r.escolhas.copy(semIngredientes = juntas.toSet())), marcados = emptyList()), refeita = encheu)
        val novo = m.carrinho.mapIndexed { i, l -> if (i == m.linha) l.copy(escolhas = l.escolhas.copy(semIngredientes = juntas.toSet())) else l }
        return verCarrinho(m.copy(carrinho = novo), listOfNotNull(m.linha), refeita = encheu)
    }

    private fun qualEtapa(m: Montagem): Passo {
        val indice = listas.linhaParaRepetir(m) ?: return verCarrinho(m)
        val alvo = m.carrinho[indice]
        if (m.carrinho.size >= MAX_LINHAS) return verCarrinho(m, m.destaque, listOf(Avisos.CHEIO))
        if (!listas.podeEntrar(alvo.cardapioId)) return verCarrinho(m, m.destaque, listOf(encerrou(alvo.cardapioId)))
        // Guarda o índice em `linha` para sobreviver à tela QUAL_ETAPA sem campo novo no estado gravado.
        val comLinha = m.copy(linha = indice)
        val etapas = listas.etapasParaRepetir(comLinha)
        if (etapas.isEmpty()) return verCarrinho(m, m.destaque, listOf(Avisos.acabou(listOf(listas.nomeDoItem(alvo.itemId)))))
        return if (etapas.size == 1) repetirMudando(comLinha, etapas.single().etapa.id) else mostrar(comLinha.copy(tela = Tela.QUAL_ETAPA, pagina = 0))
    }

    /** Copia a linha escolhida e pergunta de novo a etapa escolhida. As outras só voltam se não couberem mais (troca de tamanho). */
    private fun repetirMudando(m: Montagem, etapaId: String): Passo {
        val alvo = listas.linhaParaRepetir(m)?.let(m.carrinho::getOrNull) ?: return verCarrinho(m)
        if (!listas.podeEntrar(alvo.cardapioId)) return verCarrinho(m, avisos = listOf(encerrou(alvo.cardapioId)), refeita = true)
        // Sem o que perguntar, ele ganharia mais um item igual sem ter pedido.
        if (listas.etapasParaRepetir(m).none { it.etapa.id == etapaId }) {
            val nome = c.etapas.firstOrNull { it.id == etapaId }?.nome ?: listas.nomeDoItem(alvo.itemId)
            return verCarrinho(m, avisos = listOf(Avisos.acabou(listOf(nome))), refeita = true)
        }
        val escolhas = alvo.escolhas.sem(alvo.escolhas.porEtapa[etapaId].orEmpty()).copy(porEtapa = alvo.escolhas.porEtapa - etapaId)
        return continuar(m.copy(rascunho = Rascunho(alvo.itemId, alvo.cardapioId, escolhas, doCarrinho = true)))
    }

    // ---- Conferência

    fun conferir(m: Montagem, linhas: List<LinhaDoCarrinho>, repetindo: Boolean, jaSabe: List<Mudanca> = emptyList(), observacao: String = ""): Passo {
        val k = EmConferencia(linhas, originais = m.carrinho, repetindo = repetindo, idadeAntes = m.maiorDeIdade, mudancas = jaSabe, observacao = observacao)
        return prosseguir(m.copy(maiorDeIdade = if (repetindo) null else m.maiorDeIdade, carrinho = emptyList(), conferencia = k), jaSabe.map(Avisos::mudanca))
    }

    private fun prosseguir(m: Montagem, jaDitos: List<String> = emptyList()): Passo {
        var avisos = jaDitos
        var k = m.conferencia ?: return abrir(m, avisos)
        while (true) {
            val linha = k.fila.firstOrNull() ?: return conferido(m.copy(conferencia = k), k, avisos)
            k = k.copy(fila = k.fila.drop(1))
            val pode = casa.conferencias[linha.cardapioId]?.pode ?: Confirmacao.NAO
            // Linha que já estava no carrinho tem os 15 minutos; repetir um pedido antigo é item novo.
            val vale = pode == Confirmacao.PODE || (!k.repetindo && pode == Confirmacao.SO_O_QUE_JA_ESTA)
            val rascunho = Rascunho(linha.itemId, linha.cardapioId, linha.escolhas, linha.quantidade)
            val item = if (vale) listas.itemDe(m.copy(conferencia = k), rascunho) else null
            if (item == null) {
                val saiu = Mudanca.Saiu(listas.nomeNoAviso(linha))
                k = k.copy(mudancas = k.mudancas + saiu)
                avisos = avisos + Avisos.mudanca(saiu)
                continue
            }
            val achado = comparar(m, item, linha)
            val limpo = rascunho.copy(escolhas = achado.escolhas, refazer = achado.refazer)
            val seguinte = k.copy(atual = linha, mudancas = k.mudancas + achado.mudancas)
            return continuar(m.copy(tela = Tela.CARRINHO, rascunho = limpo, conferencia = seguinte), avisos + achado.mudancas.map(Avisos::mudanca))
        }
    }

    private class Achado(val escolhas: Escolhas, val refazer: Set<String>, val mudancas: List<Mudanca>)

    /** O que, desta linha, a casa não vende mais. Etapa com perda é perguntada de novo inteira. */
    private fun comparar(m: Montagem, item: ItemAVenda, linha: LinhaDoCarrinho): Achado {
        val porEtapa = linha.escolhas.porEtapa.toMutableMap()
        val refazer = mutableSetOf<String>()
        val perdidas = mutableListOf<String>()
        val mudancas = mutableListOf<Mudanca>()
        val tamanhoId = listas.tamanhoDe(item, linha.escolhas)
        val faltaTamanho = item.tamanho != null && tamanhoId == null
        for ((etapaId, ids) in linha.escolhas.porEtapa) {
            val etapa = item.etapas.firstOrNull { it.etapa.id == etapaId }
            val agora = when {
                etapa == null -> emptySet()
                faltaTamanho -> etapa.opcoes.map { it.id }.toSet()
                else -> listas.possiveis(m, etapa, tamanhoId).map { it.id }.toSet()
            }
            val sumiram = ids.filter { it !in agora }
            if (etapa != null) {
                val possiveis = if (faltaTamanho) emptyList() else listas.possiveis(m, etapa, tamanhoId)
                if (sumiram.isEmpty()) {
                    val limite = listas.limite(etapa, tamanhoId, possiveis)
                    if (faltaTamanho || possiveis.size < limite.min || listas.serve(ids, possiveis, limite)) continue
                    // Tudo à venda, mas a casa mudou quantos podem ou o que mistura.
                    mudancas += Mudanca.Refeita(listas.nomeNoAviso(linha))
                }
            }
            // O que ainda está à venda só some da lista dele por ser bebida alcoólica.
            val barradas = if (etapa == null || faltaTamanho) emptySet() else etapa.opcoesPara(tamanhoId).map { it.id }.toSet().intersect(sumiram.toSet())
            mudancas += barradas.map { Mudanca.SoMaior(listas.nomeDaOpcao(it)) }
            perdidas += sumiram - barradas
            porEtapa.remove(etapaId)
            if (etapa != null) refazer += etapaId
        }
        val nomes = linha.retrato.detalhes.flatMap { it.opcoes }.associate { it.id to it.nome }
        if (perdidas.isNotEmpty()) mudancas += Mudanca.Acabou(listas.nomeNoAviso(linha), perdidas.map { nomes[it].orEmpty() })
        val restam = Escolhas(porEtapa)
        val tiraHoje = retiraveis(item, restam)
        val aindaTira = tiraHoje.map { it.chave }.toSet()
        val escolhidas = porEtapa.values.flatten().toSet() + "item"
        // Ingrediente de opção que saiu vai embora com ela; o que continua no prato e não dá mais para tirar precisa ser dito.
        // Opção de etapa "vem tudo" que acabou ou foi desligada já não vem no prato: não avisa nada.
        linha.sem.filter { it.chave.substringBefore('/') in escolhidas }.filter { it.chave !in aindaTira && !saiuDoVemTudo(item.item.id, it, tiraHoje) }
            .forEach { mudancas += Mudanca.NaoDaParaTirar(listas.nomeNoAviso(linha), it.nome) }
        return Achado(restam.copy(semIngredientes = linha.escolhas.semIngredientes), refazer, mudancas)
    }

    private fun linhaConferida(m: Montagem, k: EmConferencia, nova: LinhaDoCarrinho, avisos: List<String>): Passo {
        val antes = k.atual
        val mesmasEscolhas = antes != null && escolhidasDe(antes) == escolhidasDe(nova)
        // "Frango" que virou "Carne de porco" com o mesmo id é outra comida: o cliente precisa ver antes de confirmar.
        val ignorarSem = if (antes == null) emptySet() else {
            val aindaTira = nova.retrato.retiraveis.map { it.chave }.toSet()
            antes.sem.filter { it.chave !in aindaTira && saiuDoVemTudo(antes.itemId, it, nova.retrato.retiraveis) }.mapTo(HashSet()) { it.chave }
        }
        val mesma = mesmasEscolhas && nomesDe(antes!!, ignorarSem) == nomesDe(nova)
        // Com escolhas diferentes, a queda se explica pelo que saiu. Pagar mais nunca passa calado.
        val preco = if (antes != null && (if (mesmasEscolhas) antes.unidadeCents != nova.unidadeCents else antes.unidadeCents < nova.unidadeCents)) {
            listOf(Mudanca.Preco(nova.retrato.nomeEscrito, antes.unidadeCents, nova.unidadeCents))
        } else {
            emptyList()
        }
        // Resposta diferente da original nunca fecha sem resumo novo, mesmo quando nada "acabou" (a casa criou uma etapa).
        val desta = setOf(nova.retrato.nomeEscrito) + (antes?.let { a -> a.retrato.detalhes.flatMap { d -> d.opcoes.map { it.nome } } + listas.nomeNoAviso(a) }.orEmpty())
        val refeita = if (!mesma && preco.isEmpty() && k.mudancas.none { nomeDe(it) in desta }) listOf(Mudanca.Refeita(nova.retrato.nomeEscrito)) else emptyList()
        val coube = subtotal(m.carrinho + nova) != null
        val novas = if (coube) preco + refeita else listOf(Mudanca.Saiu(nova.retrato.nomeEscrito))
        val seguinte = k.copy(atual = null, mudancas = k.mudancas + novas)
        val carrinho = if (coube) m.carrinho + nova else m.carrinho
        return prosseguir(m.copy(carrinho = carrinho, rascunho = null, etapaId = null, conferencia = seguinte), avisos)
    }

    private fun nomeDe(m: Mudanca): String = when (m) {
        is Mudanca.Preco -> m.nome
        is Mudanca.Saiu -> m.nome
        is Mudanca.Acabou -> m.nome
        is Mudanca.SoMaior -> m.nome
        is Mudanca.Refeita -> m.nome
        is Mudanca.NaoDaParaTirar -> m.nome
    }

    private fun escolhidasDe(l: LinhaDoCarrinho) = l.escolhas.porEtapa.values.flatten().toSet()

    /** Só os nomes que o cliente leu na linha: item, opções e o que mandou tirar. A categoria fica de fora: passar a dizê-la não muda o que ele pediu. */
    private fun nomesDe(l: LinhaDoCarrinho, ignorarSem: Set<String> = emptySet()) =
        Triple(l.retrato.nome, l.retrato.detalhes.flatMap { it.opcoes }.associate { it.id to it.nome }, l.sem.filterNot { it.chave in ignorarSem }.associate { it.chave to it.nome })

    /**
     * Só a opção de "vem tudo" tem chave "item/<opção>": se não dá mais para tirar, é porque acabou ou foi desligada, e já não vem no prato.
     * Opção apagada de vez continua avisando, e também a que ainda vem com outra chave ("Feijão" escrito no item) ou
     * trocada por outra com uma palavra igual ("Feijão preto" no lugar de "Feijão carioca"): calar ali mandaria o feijão a quem pediu sem. Aviso a mais não faz mal.
     */
    private fun saiuDoVemTudo(itemId: String, r: Retiravel, tiraHoje: List<Retiravel>): Boolean {
        if (!r.chave.startsWith("item/")) return false
        val tirado = palavrasDoNome(r.nome)
        if (tiraHoje.any { h -> palavrasDoNome(h.nome).let { it.isEmpty() || tirado.isEmpty() || it.any(tirado::contains) } }) return false
        val etapasDeEscolha = c.etapas.filter { it.itemId == itemId && it.tipo == TipoEtapa.ESCOLHA }.mapTo(HashSet()) { it.id }
        return c.opcoes.any { it.id == r.chave.substringAfter('/') && it.etapaId in etapasDeEscolha }
    }

    /** As palavras que dizem o que é, no singular: "Feijões-pretos" e "Feijão preto" dão as mesmas. "de", "com" e outras de ligação não contam. */
    private fun palavrasDoNome(nome: String): Set<String> = semHifen(nomeSimples(limpo(nome))).split(' ')
        .filter { it.length > 2 && it != "com" && it != "sem" }
        .mapTo(HashSet()) { if (it.endsWith("oes")) it.dropLast(3) + "ao" else it.removeSuffix("s") }

    private fun conferido(m: Montagem, k: EmConferencia, avisos: List<String>): Passo {
        // Nada do pedido antigo está à venda: o carrinho que ele já tinha continua como estava.
        val volta = k.repetindo && m.carrinho.isEmpty()
        val fica = if (volta) m.copy(carrinho = m.originaisDe(k), maiorDeIdade = m.idadeDepoisDe(k)) else m
        val sairam = if (volta) (k.originais - fica.carrinho.toSet()).map { Mudanca.SoMaior(it.retrato.nomeEscrito) } else emptyList()
        val pronta = fica.copy(conferencia = null).semPendencia()
        if (m.carrinho.isEmpty()) return abrir(pronta, (avisos + (k.mudancas + sairam).map(Avisos::mudanca)).distinct(), refeita = true)
        return Passo.Conferido(pronta.copy(tela = Tela.CARRINHO), k.mudancas, k.repetindo, k.observacao)
    }
}

/** O dia da casa com que este rascunho se confere: na conferência do que já estava no carrinho, o do turno dele. */
internal fun CasaNoTurno.diaDe(m: Montagem, cardapioId: String): LocalDate =
    if (m.conferencia?.repetindo == false) conferencias[cardapioId]?.dia ?: momento.dia else momento.dia
