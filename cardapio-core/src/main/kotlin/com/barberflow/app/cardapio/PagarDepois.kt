package com.barberflow.app.cardapio

private val PAGA = setOf("pagar", "pago", "paga", "pagam", "pagamos", "pagando", "pague", "pagamento", "acertar", "acerto", "acerta", "acertamos")
internal val JA_PAGOU = setOf("ja", "foi", "ta", "esta", "tava", "estava")
private val ANOTA = setOf("bota", "botar", "bote", "poe", "ponha", "coloca", "colocar", "coloque", "marca", "marcar", "marque", "anota", "anotar", "anote", "pendura", "pendurar", "joga", "jogar", "lanca", "lancar")
/** "Põe mais uma coca na conta" pede a coca. */
private val PEDE_MAIS = setOf("mais", "um", "uma", "dois", "duas", "outro", "outra")
private val DE_QUEM = setOf("firma", "empresa", "escritorio", "obra")
/** Entre a hora e o "pago" só cabe isso: "sexta eu te pago". Em "quero pra amanhã e pago no pix", o "e" separa os dois assuntos. */
private val ENTRE_O_DIA_E_PAGAR = setOf("eu", "a", "gente", "nos", "te", "que", "so", "vou", "vamos", "posso", "podemos", "o", "resto", "ai", "feira")
private const val LONGE = 4

/** Quando ele diz que vai pagar. "Depois que chegar" e "depois da entrega" são pagar na hora. [naHora]: "depois, na entrega" também é. */
private fun ehDepois(t: List<String>, i: Int, naHora: Boolean): Boolean = when (t[i]) {
    "depois" -> !naHora && t.getOrNull(i + 1).let { it == null || it !in setOf("que", "de", "da", "do", "das", "dos", "disso") }
    "amanha" -> true
    "outro" -> t.getOrNull(i + 1) == "dia"
    "dia" -> t.getOrNull(i + 1) == "util" || ehDiaMarcado(t, i)
    "mais" -> !naHora && t.getOrNull(i + 1) == "tarde"
    "semana", "mes" -> (t.getOrNull(i + 1) == "que" && t.getOrNull(i + 2) == "vem") || ehFimDeSemana(t, i)
    else -> ehDiaMarcado(t, i)
}

/**
 * Quer pagar depois: fiado, na conta, no fim do mês, "pago sexta"? O cadastro só diz as formas de pagar, e "Aceitamos dinheiro" para quem
 * perguntou do fiado é um sim que ninguém deu. Quem sabe é a casa.
 */
fun falaDePagarDepois(dito: String): Boolean {
    val trechos = trechosDe(dito)
    // "Quando eu receber o salário" vale para a frase toda, e aí "quando receber" não é a comida.
    val noSalario = trechos.any { "salario" in it && "quando" in it }
    if (noSalario && trechos.any { t -> t.indices.any { t[it] in PAGA && t.getOrNull(it - 1) !in JA_PAGOU } }) return true
    val naHora = trechos.none { "salario" in it } && trechos.any(::naEntrega)
    return trechos.any { t ->
        t.any { it == "fiado" || it == "fiada" } || naConta(t) || noFimDoMes(t) || t.indices.any { i -> t[i] in PAGA && t.getOrNull(i - 1) !in JA_PAGOU && pagaDepois(t, i, naHora) }
    }
}

/** "Pagar depois, na entrega", "quando o motoboy chegar", "agora ou depois?": é pagar na hora. Com dia dito não: "sexta, quando eu receber" é o salário. */
private fun naEntrega(t: List<String>): Boolean = ("agora" in t && "ou" in t) || t.indices.any { ehNaPorta(t, it) }

/** Começa em [i] o "na entrega" ou o "quando o motoboy chegar". */
internal fun ehNaPorta(t: List<String>, i: Int): Boolean =
    (t[i] == "na" && t.getOrNull(i + 1) == "entrega") ||
        (t[i] == "quando" && (i + 1..i + LONGE).any { n -> t.getOrNull(n).orEmpty().let { it.startsWith("cheg") || it.startsWith("receb") || it.startsWith("entreg") } })

private fun pagaDepois(t: List<String>, i: Int, naHora: Boolean): Boolean {
    val adiante = (i + 1..minOf(i + 1 + LONGE, t.lastIndex)).firstOrNull { ehDepois(t, it, naHora) }
    if (adiante != null && (i + 1 until adiante).none { t[it] == "e" || ehEntregar(t[it]) }) return true
    val atras = (i - 1 downTo maxOf(i - 1 - LONGE, 0)).firstOrNull { ehDepois(t, it, naHora) } ?: return false
    // De "dia 5" e "mais tarde", a segunda palavra ainda é do dia.
    val fim = when (t[atras]) { "dia", "mais", "outro" -> atras + 2; "semana", "mes" -> if (ehFimDeSemana(t, atras)) atras + 1 else atras + 3; else -> atras + 1 }
    return (fim until i).all { t[it] in ENTRE_O_DIA_E_PAGAR }
}

/** "Bota na conta", "conta da firma". "Qual a conta para o Pix?" quer a chave. */
private fun naConta(t: List<String>): Boolean {
    if ("pix" in t || t.any { it.startsWith("deposit") || it.startsWith("transf") }) return false
    return t.indices.any { i ->
        t[i] == "conta" && ((t.getOrNull(i + 1) in setOf("da", "do") && t.getOrNull(i + 2) in DE_QUEM) || run {
            val na = if (t.getOrNull(i - 1) in setOf("minha", "nossa")) i - 2 else i - 1
            val verbo = (na - 1 downTo maxOf(na - 1 - LONGE, 0)).firstOrNull { t[it] in ANOTA || (t[it] == "por" && it == na - 1) }
            t.getOrNull(na) == "na" && verbo != null && (verbo + 1 until na).none { t[it] in PEDE_MAIS || t[it][0].isDigit() }
        })
    }
}

/** "Vocês entregam até o fim do mês?" não fala de pagar. */
private fun noFimDoMes(t: List<String>): Boolean =
    t.indices.any { (t[it] == "fim" || t[it] == "final") && t.getOrNull(it + 1) in setOf("do", "de") && t.getOrNull(it + 2) == "mes" } &&
        (t.any { it in PAGA } || t.none { ehEntregar(it) || it.startsWith("abr") || it.startsWith("funciona") || it.startsWith("fecha") })
