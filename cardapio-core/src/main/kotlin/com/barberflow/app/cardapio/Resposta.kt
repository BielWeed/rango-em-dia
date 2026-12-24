package com.barberflow.app.cardapio

/** Quantas opções o cliente pode escolher. Mínimo zero = etapa opcional, e a lista ganha a opção "Nenhum". */
data class Limite(val min: Int, val max: Int)

enum class MotivoRuim {
    NAO_ENTENDI, FORA_DA_LISTA, PASSOU, FALTOU, NENHUM_COM_OUTROS, ZERO_COM_OUTROS, QUANTIDADES_DIFERENTES, QUANTIDADE_INVALIDA,
    NAO_MISTURA,
}

sealed interface Resposta {
    data class Numeros(val valores: List<Int>) : Resposta
    data object Nenhum : Resposta
    data object Menu : Resposta
    data class Ruim(val motivo: MotivoRuim) : Resposta
}

const val QUANTIDADE_MAXIMA: Int = 99

/**
 * Número-emoji do teclado: dígito + (U+FE0F opcional) + U+20E3. Vira só o dígito, sem separar do seguinte: 1️⃣2️⃣ é como o cliente
 * escreve 12, e ler "1 e 2" venderia o que ele não pediu.
 */
private val EMOJI_NUMERO = Regex("([0-9])\\uFE0F?\\u20E3")
private const val EMOJI_DEZ = "\uD83D\uDD1F"
private val SEPARADOR = Regex("[\\s\\u00A0,]+")
private val FIM = Regex("[\\s.!)]+$")
/** "opção 2", "número 2", "nº 2": a palavra só diz que vem um número. */
private val ANTES_DO_NUMERO = Regex("^\\s*(op[cç][aã]o|n[uú]mero|n[º°])\\s*(?=[0-9])", RegexOption.IGNORE_CASE)
private val PALAVRAS_NENHUM = setOf("nenhum", "nenhuma", "pronto")

/**
 * Lê os números de um ou mais balões. `null` = tem algo que não é número nem separador conhecido ("1-3", "1/2", "1.3", "2x"): pode
 * querer dizer duas coisas, e o robô nunca adivinha (§4.3). [nenhum]: o número que "nenhum" ou "pronto" representa, se a lista tem.
 */
/** Numa lista, "o 2", "a opção 2" e "quero o número 2" também são o 2. Na quantidade, não: "quero 2" é quanto, e não qual. */
private val QUAL_NUMERO = Regex("^\\s*((eu )?quero )?(([oa]\\s+)?(op[cç][aã]o|n[uú]mero|n[º°.])\\s*|([oa]\\s+)?n\\s+|[oa]\\s+)(?=[0-9])", RegexOption.IGNORE_CASE)

private fun lerNumeros(baloes: List<String>, nenhum: Int? = null, prefixo: Regex = ANTES_DO_NUMERO): List<Int>? {
    val texto = baloes.joinToString("\n") { it.replace(EMOJI_NUMERO, "$1").replace(EMOJI_DEZ, " 10 ").replace(FIM, "").replace(prefixo, "") }
    val partes = texto.lowercase().split(SEPARADOR).filter { it.isNotEmpty() && it != "e" }
    if (partes.isEmpty()) return null
    return partes.map { parte ->
        if (nenhum != null) { if (parte in PALAVRAS_NENHUM) return@map nenhum }
        if (!parte.all { it in '0'..'9' }) return null
        parte.toIntOrNull() ?: return null
    }
}

/** "1.", "1)", "1️⃣", "opção 1": o mesmo 1, em qualquer pergunta da conversa. `null` = não é um número sozinho. */
fun numeroSozinho(texto: String): Int? = lerNumeros(listOf(texto), prefixo = QUAL_NUMERO)?.singleOrNull()

/** Os números dos balões, ou vazio se tem outra coisa no meio (palavra, 0). */
internal fun numerosDe(baloes: List<String>): List<Int> = lerNumeros(baloes)?.takeIf { 0 !in it }.orEmpty()

/** O mesmo, numa lista numerada. */
internal fun opcoesDe(baloes: List<String>): List<Int> = lerNumeros(baloes, prefixo = QUAL_NUMERO)?.takeIf { 0 !in it }.orEmpty()

/** O último balão é só `0`: o cliente desistiu da resposta e quer o menu, seja o que for que mandou antes. */
private fun terminaEmZero(baloes: List<String>, prefixo: Regex = ANTES_DO_NUMERO): Boolean =
    baloes.lastOrNull()?.let { lerNumeros(listOf(it), prefixo = prefixo) } == listOf(0)

/**
 * Resposta a uma lista numerada de 1 a [opcoes]. Com `limite.min == 0` existe também "Nenhum", no número `opcoes + 1`.
 * Repetido conta uma vez. Qualquer defeito recusa a resposta inteira: nada é aproveitado pela metade.
 * [pronto]: a última é "Pronto", e aí ela pode vir junto com as outras: "2" e "5" em dois balões é "mais o 2, e acabei".
 */
fun lerEscolhas(baloes: List<String>, opcoes: Int, limite: Limite, pronto: Boolean = false): Resposta {
    if (terminaEmZero(baloes, QUAL_NUMERO)) return Resposta.Menu
    val nenhum = if (limite.min == 0) opcoes + 1 else null
    val numeros = lerNumeros(baloes, nenhum, QUAL_NUMERO)?.distinct() ?: return Resposta.Ruim(MotivoRuim.NAO_ENTENDI)
    if (0 in numeros) return Resposta.Ruim(MotivoRuim.ZERO_COM_OUTROS)
    if (nenhum in numeros) {
        if (numeros.size == 1) return Resposta.Nenhum
        if (!pronto) return Resposta.Ruim(MotivoRuim.NENHUM_COM_OUTROS)
    }
    return when {
        numeros.any { it > (nenhum ?: opcoes) } -> Resposta.Ruim(MotivoRuim.FORA_DA_LISTA)
        numeros.size > limite.max -> Resposta.Ruim(MotivoRuim.PASSOU)
        numeros.size < limite.min -> Resposta.Ruim(MotivoRuim.FALTOU)
        else -> Resposta.Numeros(numeros)
    }
}

/** "2x": aqui não há lista numerada, então só pode ser a quantidade. */
private val VEZES = Regex("(?<![0-9a-z])([0-9]+)x(?![0-9a-z])", RegexOption.IGNORE_CASE)
private val UNIDADES = Regex("(?<![0-9a-z])([0-9]+) ?(un|unid|unidades?)(?![0-9a-z])", RegexOption.IGNORE_CASE)

/**
 * "Quantas de cada, nesta ordem?": a ordem conta e número repetido vale ("2 2" são duas de cada). [contaPecas]: algum nome já diz quantas
 * peças vêm. Em "Hot roll, 8 unidades", "8 unidades" é o prato, e não oito pratos: ali só vale o número.
 */
fun lerQuantidades(baloes: List<String>, esperadas: Int, contaPecas: Boolean = true): Resposta {
    if (terminaEmZero(baloes)) return Resposta.Menu
    val numeros = lerNumeros(baloes.map { b -> b.replace(VEZES, "$1").let { if (contaPecas) it else it.replace(UNIDADES, "$1") } }) ?: return Resposta.Ruim(MotivoRuim.NAO_ENTENDI)
    return when {
        numeros.any { it !in 1..QUANTIDADE_MAXIMA } -> Resposta.Ruim(MotivoRuim.QUANTIDADE_INVALIDA)
        numeros.size != esperadas -> Resposta.Ruim(MotivoRuim.QUANTIDADES_DIFERENTES)
        else -> Resposta.Numeros(numeros)
    }
}
