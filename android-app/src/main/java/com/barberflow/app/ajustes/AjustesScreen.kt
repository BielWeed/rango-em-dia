package com.barberflow.app.ajustes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.isStoreRegistered
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.ui.ClockPicker
import com.barberflow.app.adega.ui.ClockTilePair
import com.barberflow.app.adega.ui.alcoholLabel
import com.barberflow.app.adega.ui.lembrarOQueFaltaNaCasa
import com.barberflow.app.cardapio.EstadoDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.momento
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.lojapronta.Acao
import com.barberflow.app.lojapronta.Cartao
import com.barberflow.app.lojapronta.Linha
import com.barberflow.app.lojapronta.emLista
import com.barberflow.app.lojapronta.horarios
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.ScreenColumn
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

private const val RELER_A_HORA_MS = 30_000L

/** A tela pode ficar aberta na virada do horário: relê a hora, senão "Aberto agora" passaria do fechamento. */
@Composable
private fun horaDeAgora(): Instant {
    val dono = LocalLifecycleOwner.current
    var agora by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(dono) {
        dono.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                agora = Instant.now()
                delay(RELER_A_HORA_MS)
            }
        }
    }
    return agora
}

/** A aba Ajustes: o robô, as quatro coisas que mudam a venda e o resto atrás de "Mais ajustes". */
@Composable
internal fun AjustesScreen(db: AppDatabase, data: AppData, host: ScreenHost) {
    ScreenColumn {
        Text(
            text = "Ajustes",
            fontSize = 28.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
        )
        ComOsAjustes(db) { dados ->
            val abrir: (AjusteItem) -> Unit = { host.navigate(Destination.Ajuste(it)) }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OQueFalta(db, dados, host)
                Cartao(
                    { ChaveDoRobo(db, host) },
                    { Linha("Não está respondendo?", habilitada = !host.busy) { host.navigate(Destination.Instalacao) } },
                )
                Cartao(
                    { Linha("Horário de venda", vendaAgora(dados.cardapio, dados.casa, horaDeAgora(), data.zone), !host.busy) { abrir(AjusteItem.HORARIO) } },
                    { Linha("Entrega e taxas", entregaEmTexto(dados), !host.busy) { abrir(AjusteItem.ENTREGA) } },
                    { Linha("Retirada no local", retiradaEmTexto(dados.casa), !host.busy) { abrir(AjusteItem.RETIRADA) } },
                    { Linha("Formas de pagamento", pagamentoEmTexto(dados.loja), !host.busy) { abrir(AjusteItem.PAGAMENTO) } },
                )
                Cartao({ Linha("Mais ajustes", "Robô, cozinha, cópia e ajuda", !host.busy) { abrir(AjusteItem.MAIS) } })
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Um aviso por vez, com o botão que resolve. O nome vem primeiro: sem ele o robô não responde ninguém. */
@Composable
private fun OQueFalta(db: AppDatabase, dados: DadosDosAjustes, host: ScreenHost) {
    val falta = lembrarOQueFaltaNaCasa(db)
    if (!isStoreRegistered(dados.cadastrada)) {
        CartaoDoQueFalta("Falta o nome do restaurante. Sem ele o robô não responde.", "Colocar o nome", host) { host.navigate(Destination.Ajuste(AjusteItem.NOME)) }
    } else if (falta != null) {
        CartaoDoQueFalta("${falta.oQue}.", "Resolver", host) { host.navigate(falta.onde) }
    }
}

@Composable
private fun CartaoDoQueFalta(texto: String, botao: String, host: ScreenHost, aoTocar: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(texto, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
            Button(onClick = aoTocar, enabled = !host.busy, shape = RoundedCornerShape(12.dp), modifier = Modifier.heightIn(min = 48.dp)) { Text(botao) }
        }
    }
}

private fun relogio(quando: Instant, fuso: ZoneId): String = quando.atZone(fuso).let { "%02d:%02d".format(it.hour, it.minute) }

/** O que o cliente encontraria se escrevesse agora. */
internal fun vendaAgora(guardado: Guardado, casa: RestauranteEntity, agora: Instant, fuso: ZoneId): String {
    val pronto = when (guardado) {
        Guardado.Nenhum -> return "Monte o cardápio primeiro"
        Guardado.Estragado -> return "O cardápio não abriu"
        is Guardado.Pronto -> guardado
    }
    val principais = pronto.cardapio.cardapios.filter { it.ativo && it.tipo == TipoCardapio.PRINCIPAL }
    val m = momento(pronto.cardapio.cardapios, pronto.turnos, casa.casaAgora(), agora, fuso)
    val volta = m.voltaAs
    return when (m.estado) {
        EstadoDaCasa.FECHADA_PELA_CASA -> "Fechado por você"
        EstadoDaCasa.PAUSADA -> "Pedidos pausados"
        EstadoDaCasa.ABERTA -> m.valendo.maxOfOrNull { it.aceitaAte }?.let { "Aberto agora, até ${relogio(it, fuso)}" } ?: "Aberto agora"
        EstadoDaCasa.FORA_DO_HORARIO -> when {
            principais.any { c -> pronto.turnos.none { it.cardapioId == c.id } } -> "Falta colocar"
            principais.isNotEmpty() && principais.all { it.fechado?.valeEm(m.dia) == true } -> "Fechado por você"
            volta != null && volta.atZone(fuso).toLocalDate() == agora.atZone(fuso).toLocalDate() -> "Fechado agora, abre às ${relogio(volta, fuso)}"
            else -> "Fechado agora"
        }
    }
}

internal fun entregaEmTexto(dados: DadosDosAjustes): String {
    if (!dados.casa.entregaAtiva) return "Desligada"
    val quantos = dados.bairros.count { it.active }
    val outros = dados.loja.cityDeliveryFeeCents != null
    return when {
        quantos == 0 && outros -> "Ligada · a cidade toda"
        quantos == 0 -> "Falta colocar os bairros"
        else -> "Ligada · " + (if (quantos == 1) "1 bairro" else "$quantos bairros") + if (outros) " e os outros" else ""
    }
}

internal fun retiradaEmTexto(casa: RestauranteEntity): String = when {
    !casa.retiradaAtiva -> "Desligada"
    casa.enderecoDaCasa.isBlank() -> "Falta o endereço"
    else -> "Ligada"
}

internal fun pagamentoEmTexto(loja: StoreSettings): String = emLista(
    listOfNotNull(
        "dinheiro".takeIf { loja.accepts(PaymentMethod.CASH) },
        "cartão".takeIf { loja.accepts(PaymentMethod.CARD) },
        "Pix".takeIf { loja.accepts(PaymentMethod.PIX) },
    ),
).ifEmpty { "Nenhuma forma ligada" }.replaceFirstChar { it.uppercase() }

@Composable
internal fun PaginaHorario(p: NaPagina) {
    var aberto by rememberSaveable { mutableStateOf<String?>(null) }
    val guardado = p.dados.cardapio as? Guardado.Pronto
    val cardapio = guardado?.cardapio?.cardapios?.firstOrNull { it.id == aberto && it.ativo && it.tipo == TipoCardapio.PRINCIPAL }
    if (guardado != null && cardapio != null) {
        val hoje = momento(guardado.cardapio.cardapios, guardado.turnos, p.dados.casa.casaAgora(), horaDeAgora(), p.data.zone).dia
        PaginaHorarioDoCardapio(p, cardapio, guardado.turnos, hoje) { aberto = null }
    } else {
        ListaDeHorarios(p) { aberto = it }
    }
}

@Composable
private fun ListaDeHorarios(p: NaPagina, abrir: (String) -> Unit) {
    PaginaDeAjuste("Horário de venda", p.ocupado, p.voltar) {
        when (val guardado = p.dados.cardapio) {
            Guardado.Nenhum -> Explicacao("Monte o cardápio primeiro.")
            Guardado.Estragado -> Explicacao("O cardápio não abriu. Veja a aba Cardápio.")
            is Guardado.Pronto -> {
                val hoje = momento(guardado.cardapio.cardapios, guardado.turnos, p.dados.casa.casaAgora(), horaDeAgora(), p.data.zone).dia
                val principais = guardado.cardapio.cardapios.filter { it.ativo && it.tipo == TipoCardapio.PRINCIPAL }.sortedBy { it.ordem }
                Cartao(
                    *principais.map { cardapio ->
                        val soEle = guardado.cardapio.copy(cardapios = listOf(cardapio))
                        val texto = when {
                            cardapio.fechado?.valeEm(hoje) == true -> "Fechado por você"
                            else -> horarios(soEle, guardado.turnos).joinToString("\n") { "${it.titulo}, ${it.texto}" }.ifEmpty { "Falta colocar" }
                        }
                        @Composable { Linha(cardapio.nome, texto, !p.ocupado) { abrir(cardapio.id) } }
                    }.toTypedArray(),
                )
            }
        }
        Cartao({ Linha("Bebida alcoólica", bebidaEmTexto(p.dados.loja), !p.ocupado) { p.abrir(AjusteItem.BEBIDA) } })
    }
}

internal fun bebidaEmTexto(loja: StoreSettings): String =
    if (loja.alcoholCutoffEnabled) "Não vende das ${alcoholLabel(loja)}" else "Vende até você fechar"

/** Na loja, o álcool é permitido de `alcoholStartMinute` até `alcoholEndMinute`: parar de vender é o fim desse intervalo. */
@Composable
internal fun PaginaBebida(p: NaPagina) {
    val loja = p.dados.loja
    var para by rememberSaveable { mutableStateOf(loja.alcoholCutoffEnabled) }
    var paraAs by rememberSaveable { mutableIntStateOf(loja.alcoholEndMinute) }
    var voltaAs by rememberSaveable { mutableIntStateOf(loja.alcoholStartMinute) }
    var qual by rememberSaveable { mutableIntStateOf(0) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, p.fechar)
    val iguais = paraAs == voltaAs
    PaginaDeAjuste(
        titulo = "Bebida alcoólica",
        ocupado = p.ocupado,
        aoVoltar = p.voltar,
        mudou = para != loja.alcoholCutoffEnabled || (para && (paraAs != loja.alcoholEndMinute || voltaAs != loja.alcoholStartMinute)),
        erro = if (para && iguais && conferido) "Os dois horários não podem ser iguais." else gravacao.erro,
        salvar = Acao("Salvar") {
            conferido = true
            if (!para || !iguais) {
                gravacao.gravar("Horário da bebida salvo.") {
                    mudarLoja(p.db) {
                        if (!para) it.copy(alcoholCutoffEnabled = false) else it.copy(alcoholCutoffEnabled = true, alcoholStartMinute = voltaAs, alcoholEndMinute = paraAs)
                    }
                }
            }
        },
    ) {
        Cartao({
            LinhaDeChave("Parar de vender mais cedo", para, !p.ocupado, "O resto do cardápio continua à venda") {
                para = it
                // "Para às 23:59, volta 00:00" é o dia inteiro guardado, e não um horário de alguém.
                if (it && voltaAs == 0 && paraAs == 1_439) {
                    voltaAs = StoreSettings().alcoholStartMinute
                    paraAs = StoreSettings().alcoholEndMinute
                }
                gravacao.mexeu()
            }
        })
        if (para) {
            ClockTilePair(
                firstLabel = "PARA ÀS",
                firstMinute = paraAs,
                secondLabel = "VOLTA ÀS",
                secondMinute = voltaAs,
                secondHint = "dia seguinte".takeIf { voltaAs < paraAs },
                activeIndex = qual,
                enabled = !p.ocupado,
                onSelectTile = { qual = it },
            )
            ClockPicker(
                title = if (qual == 0) "Hora de parar" else "Hora de voltar",
                selectedMinute = if (qual == 0) paraAs else voltaAs,
                enabled = !p.ocupado,
                onChange = { minuto ->
                    if (qual == 0) paraAs = minuto else voltaAs = minuto
                    gravacao.mexeu()
                },
            )
        }
    }
}

/** A página aberta por cima da aba Ajustes. */
@Composable
internal fun AjustePagina(
    item: AjusteItem,
    db: AppDatabase,
    data: AppData,
    host: ScreenHost,
    aoVoltar: () -> Unit,
    aoFechar: () -> Unit,
    aoApagar: () -> Unit,
) {
    ComOsAjustes(db, naFalha = { aviso -> PaginaDeAjuste(item.label, host.busy, aoVoltar) { aviso() } }) { dados ->
        val p = NaPagina(db, data, host, dados, aoVoltar, aoFechar)
        when (item) {
            AjusteItem.HORARIO -> PaginaHorario(p)
            AjusteItem.BEBIDA -> PaginaBebida(p)
            AjusteItem.ENTREGA -> PaginaEntrega(p)
            AjusteItem.MINIMO -> PaginaMinimo(p)
            AjusteItem.RETIRADA -> PaginaRetirada(p)
            AjusteItem.PAGAMENTO -> PaginaPagamento(p)
            AjusteItem.MAIS -> PaginaMaisAjustes(p)
            AjusteItem.NOME -> PaginaNome(p)
            AjusteItem.COZINHA -> PaginaCozinha(p)
            AjusteItem.ESCOLHE -> PaginaEscolhe(p)
            AjusteItem.APLICATIVO -> PaginaAplicativo(p, aoApagar)
        }
    }
}
