package com.barberflow.app.cardapio

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class SituacaoNaTela {
    ABERTA,
    PAUSADA,
    FECHADA_PELA_CASA,
    FORA_DO_HORARIO,
    SEM_CARDAPIO,
    CARDAPIO_ESTRAGADO,
}

data class EstadoNaTela(
    val situacao: SituacaoNaTela,
    val botao: String,
    val titulo: String,
    val prazos: String,
)

/** Texto do botão da casa e do cartão da aba Pedidos para um cardápio montado. */
fun estadoNaTela(
    momento: Momento,
    cardapios: List<Cardapio>,
    casa: CasaAgora,
    entrega: Prazo?,
    retirada: Prazo?,
    agora: Instant,
    fuso: ZoneId,
    vendeAlgo: Boolean = true,
): EstadoNaTela {
    val prazos = textoDosPrazos(entrega, retirada)
    return when (momento.estado) {
        EstadoDaCasa.ABERTA -> EstadoNaTela(
            situacao = SituacaoNaTela.ABERTA,
            botao = "Casa aberta",
            // No horário, mas tudo acabou ou não é do dia: o robô está dizendo ao cliente que não tem nada.
            titulo = if (vendeAlgo) tituloAberta(momento, cardapios, fuso) else "Nenhum produto à venda agora. Veja a aba Cardápio.",
            prazos = prazos,
        )
        EstadoDaCasa.PAUSADA -> EstadoNaTela(
            situacao = SituacaoNaTela.PAUSADA,
            botao = "Pedidos pausados",
            titulo = when (val pausa = casa.pausa) {
                // Pausa que passa do fim do turno: a casa só volta na abertura seguinte, e é isso que o robô diz ao cliente.
                is Pausa.Ate -> voltaDepois(momento, pausa, agora, fuso)?.let { "Pausado, volta $it" } ?: "Pausado até ${hora(pausa.quando, fuso)}"
                Pausa.AteEuVoltar -> "Pausado até você voltar"
                null -> momento.voltaAs?.let { "Pausado até ${hora(it, fuso)}" } ?: "Pausado até você voltar"
            },
            prazos = prazos,
        )
        EstadoDaCasa.FECHADA_PELA_CASA -> {
            val soHoje = when (val fechada = casa.fechada) {
                null -> momento.voltaAs != null
                else -> fechada.soNoDia != null
            }
            EstadoNaTela(
                situacao = SituacaoNaTela.FECHADA_PELA_CASA,
                botao = "Casa fechada",
                titulo = if (soHoje) "Fechada só hoje, volta às 6h" else "Fechada até você abrir",
                prazos = prazos,
            )
        }
        EstadoDaCasa.FORA_DO_HORARIO -> EstadoNaTela(
            situacao = SituacaoNaTela.FORA_DO_HORARIO,
            botao = "Fora do horário",
            titulo = tituloForaDoHorario(momento, cardapios, agora, fuso),
            prazos = prazos,
        )
    }
}

fun estadoSemCardapio(entrega: Prazo?, retirada: Prazo?): EstadoNaTela = EstadoNaTela(
    situacao = SituacaoNaTela.SEM_CARDAPIO,
    botao = "Sem cardápio",
    titulo = "Monte o cardápio para o robô vender",
    prazos = textoDosPrazos(entrega, retirada),
)

fun estadoCardapioEstragado(entrega: Prazo?, retirada: Prazo?): EstadoNaTela = EstadoNaTela(
    situacao = SituacaoNaTela.CARDAPIO_ESTRAGADO,
    botao = "Cardápio com problema",
    titulo = "O cardápio não abriu. Veja a aba Cardápio.",
    prazos = textoDosPrazos(entrega, retirada),
)

/** Algum cardápio principal que vale agora tem produto que o cliente consegue pedir. */
fun vendeAlgoAgora(c: CardapioDaCasa, momento: Momento): Boolean {
    val valendo = momento.valendo.map { it.cardapioId }.toSet()
    val categorias = c.categorias.filter { it.ativa && it.cardapioId in valendo }.map { it.id }.toSet()
    return c.itens.any { it.categoriaId in categorias && situacao(c, it.id, momento.dia) is Situacao.AVenda }
}

private fun tituloAberta(momento: Momento, cardapios: List<Cardapio>, fuso: ZoneId): String {
    val acabaPrimeiro = momento.valendo.minOfOrNull { it.aceitaAte } ?: return "Casa aberta"
    val ate = hora(acabaPrimeiro, fuso)
    val porId = cardapios.associateBy { it.id }
    val ativos = momento.valendo
        .distinctBy { it.cardapioId }
        .sortedWith(compareBy<Janela> { porId[it.cardapioId]?.ordem ?: Int.MAX_VALUE }.thenBy { it.aceitaDe }.thenBy { it.cardapioId })
    val nomes = ativos.mapNotNull { porId[it.cardapioId]?.nome?.let(::limpo)?.takeIf { nome -> nome.isNotEmpty() } }
    return when {
        ativos.size == 1 && nomes.size == 1 -> "${nomes[0]} valendo até $ate"
        ativos.size == 2 && nomes.size == 2 -> "${nomes[0]} e ${nomes[1]} valendo até $ate"
        ativos.size == 1 -> "1 cardápio valendo até $ate"
        else -> "${ativos.size} cardápios valendo até $ate"
    }
}

private fun tituloForaDoHorario(momento: Momento, cardapios: List<Cardapio>, agora: Instant, fuso: ZoneId): String {
    val proxima = momento.proxima ?: return if (cardapios.any { it.ativo && it.tipo == TipoCardapio.PRINCIPAL && it.fechado != null && it.fechado.soNoDia == null })
        "Fechado por você até abrir" else "Nenhum horário cadastrado"
    val nome = cardapios.firstOrNull { it.id == proxima.cardapioId }?.nome?.let(::limpo).orEmpty()
    val quando = "${diaDaAbertura(proxima.aceitaDe, agora, fuso)} às ${hora(proxima.aceitaDe, fuso)}"
    return if (nome.isEmpty()) "Abre $quando" else "$nome ${abreOuAbrem(nome)} $quando"
}

private fun abreOuAbrem(nome: String): String {
    val primeira = nome.substringBefore(' ').lowercase()
    val plural = primeira.endsWith("s") || nome.lowercase().contains(" e ")
    return if (plural) "abrem" else "abre"
}

/** "amanhã às 11h" quando a [pausa] acaba fora de qualquer turno; `null` se ela acaba com a casa atendendo, ou se ninguém sabe a volta. */
internal fun voltaDepois(momento: Momento, pausa: Pausa.Ate, agora: Instant, fuso: ZoneId): String? =
    momento.voltaAs?.takeIf { it != pausa.quando }?.let { "${diaDaAbertura(it, agora, fuso)} às ${hora(it, fuso)}" }

internal fun diaDaAbertura(quando: Instant, agora: Instant, fuso: ZoneId): String {
    val data = quando.atZone(fuso).toLocalDate()
    val dias = ChronoUnit.DAYS.between(agora.atZone(fuso).toLocalDate(), data)
    return when {
        dias == 0L -> "hoje"
        dias == 1L -> "amanhã"
        else -> {
            val nome = minuscula(textoDosDias(setOf(data.dayOfWeek.value)))
            // Com 7 dias ou mais de distância, só o nome do dia pareceria hoje.
            if (dias >= 7L) "$nome, ${dataCurta(data)}" else nome
        }
    }
}

/** "31/12": data curta para diferenciar um dia da semana que cai daqui a uma semana ou mais. */
internal fun dataCurta(data: LocalDate): String =
    "${data.dayOfMonth.toString().padStart(2, '0')}/${data.monthValue.toString().padStart(2, '0')}"

private fun textoDosPrazos(entrega: Prazo?, retirada: Prazo?): String = when {
    entrega != null && retirada != null -> "Entrega ${textoDoPrazo(entrega)} · retirada ${textoDoPrazo(retirada)}"
    entrega != null -> "Entrega ${textoDoPrazo(entrega)}"
    retirada != null -> "Retirada ${textoDoPrazo(retirada)}"
    else -> "Nem entrega nem retirada: o robô não fecha pedido"
}

private fun textoDoPrazo(prazo: Prazo): String =
    if (prazo.minMin == prazo.maxMin) "${prazo.minMin} min" else "${prazo.minMin} a ${prazo.maxMin} min"
