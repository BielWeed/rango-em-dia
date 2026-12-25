package com.barberflow.app.cardapio

/** Onde um pedaço do recado acaba: "entregar no portão, a firma paga amanhã" são dois assuntos. */
private val FIM_DO_TRECHO = Regex("[.,;!?()]")
private val HORA_DITA = Regex(
    "\\b([01]?[0-9]|2[0-3]) ?(h|hs|hr|hrs|hora|horas)\\b|\\b([01]?[0-9]|2[0-3])(h|:)[0-5][0-9]\\b|\\b[0-9]{1,2} em ponto\\b|" +
        "\\b[0-9]{1,2} (da|de) (manha|tarde|noite)\\b|\\bmeio dia\\b|\\bagendar\\b|\\bagendad[oa]\\b",
)
private val DIAS_SO_DIAS = setOf("sabado", "domingo")
/** "A segunda marmita" é ordem, e "na segunda" é dia. */
private val DIAS_QUE_CONTAM = setOf("segunda", "terca", "quarta", "quinta", "sexta")
private val DEPOIS_DO_DIA = setOf("feira", "as", "ao", "a", "de", "por", "ate", "meio", "depois", "antes", "cedo", "que", "eu", "vou", "te")
private val ARTIGO = setOf("a", "as", "uma", "da", "cada")
private val PARA = setOf("para", "pra", "pro")
/** "Amanhã" sozinho, ou só com a parte do dia. */
private val SO_O_DIA = setOf("so", "e", "eh", "depois", "de", "amanha", "cedo", "manha", "a", "tarde", "noite", "no", "na", "almoco", "ao", "meio", "dia")
private const val PERTO = 6

internal fun ehEntregar(p: String) = p.startsWith("entreg") || p.startsWith("cheg") || p.startsWith("mand") || p.startsWith("traz") || p.startsWith("trag")
private fun ehPagar(p: String) = p.startsWith("pag") || p.startsWith("acert") || p.startsWith("deposit") || p.startsWith("transf")

internal fun trechosDe(escrito: String): List<List<String>> =
    FIM_DO_TRECHO.split(semHifen(nomeSimples(escrito))).map { t -> t.split(' ').filter(String::isNotEmpty) }.filter { it.isNotEmpty() }

/** O que está mais perto da palavra [i] é entregar, e não pagar? "Entregar no portão a firma paga amanhã" fala do pagamento. */
private fun fala(palavras: List<String>, i: Int): Boolean {
    fun distancia(eh: (String) -> Boolean) = palavras.indices.filter { eh(palavras[it]) }.minOfOrNull { kotlin.math.abs(it - i) }
    val entregar = distancia(::ehEntregar) ?: return false
    return entregar <= PERTO && entregar <= (distancia(::ehPagar) ?: Int.MAX_VALUE)
}

/** O dia dito em [i] é o da entrega? Com hora no mesmo trecho também: "amanhã às 19h". */
private fun ehODaEntrega(palavras: List<String>, i: Int): Boolean {
    val antes = palavras.take(i)
    val para = antes.lastOrNull { it != "depois" && it != "de" && it != "o" && it != "dia" } in PARA
    if (fala(palavras, i)) return true
    return palavras.none(::ehPagar) && (para || HORA_DITA.containsMatchIn(palavras.joinToString(" ")) || palavras.all { it in SO_O_DIA })
}

/**
 * O recado pede a entrega para outro dia? Anotar faria a cozinha preparar hoje. "Amanhã" conta perto de entregar, chegar, mandar ou trazer,
 * depois de "pra", com hora, ou sozinho. Dia da semana e data só contam com hora marcada: sem ela, são recado como qualquer outro.
 */
fun falaDeOutroDia(escrito: String): Boolean {
    val trechos = trechosDe(escrito)
    if (trechos.any { t -> t.indices.any { t[it] == "amanha" && ehODaEntrega(t, it) } }) return true
    if (!falaDeHora(escrito) || trechos.any { "hoje" in it }) return false
    return trechos.any { t ->
        t.indices.any { i -> ehDiaMarcado(t, i) && ehODaEntrega(t, i) }
    }
}

/** "Sexta", "na segunda", "dia 28". */
internal fun ehDiaMarcado(t: List<String>, i: Int): Boolean {
    val depois = t.getOrNull(i + 1)
    return t[i] in DIAS_SO_DIAS || (t[i] in DIAS_QUE_CONTAM && t.getOrNull(i - 1) !in ARTIGO && (depois == null || depois in DEPOIS_DO_DIA || depois[0].isDigit())) ||
        (t[i] == "dia" && t.getOrNull(i - 1) != "meio" && depois?.toIntOrNull() in 1..31)
}

/**
 * O recado marca hora? O robô anota e avisa que não marca: na dúvida ("o portão fecha 12h") sobra só um aviso. "Mais tarde" e a hora sem o
 * "h" ("chegar até 12") só contam perto de entregar.
 */
fun falaDeHora(escrito: String): Boolean = HORA_DITA.containsMatchIn(semHifen(nomeSimples(escrito))) || trechosDe(escrito).any { t ->
    t.indices.any { i ->
        val depois = t.getOrNull(i + 1)
        when (t[i]) {
            "mais" -> depois == "tarde" && fala(t, i)
            "ate", "as" -> depois?.toIntOrNull() in 1..23 && t.getOrNull(i - 1) != "todas" && t.getOrNull(i + 2).let { it == null || it == "no" || it == "na" || it == "por" } && fala(t, i)
            else -> false
        }
    }
}

/** "Entregar no setor de encomendas" é lugar, e não encomenda para outro dia. */
fun falaDeEncomenda(escrito: String): Boolean = trechosDe(escrito).any { t -> t.any { it.startsWith("encomend") } }
