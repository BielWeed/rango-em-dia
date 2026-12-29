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
 * Número-emoji do teclado: dígito + (U+FE0E ou U+FE0F opcional) + U+20E3. Vira só o dígito, sem separar do seguinte: 1️⃣2️⃣ é como o cliente
 * escreve 12, e ler "1 e 2" venderia o que ele não pediu.
 */
private val EMOJI_NUMERO = Regex("([0-9])[\\uFE0E\\uFE0F]?\\u20E3")
private const val EMOJI_DEZ = "\uD83D\uDD1F"

/**
 * Code points invisíveis ou modificadores (ZWJ, seletores de variação, fillers invisíveis e categoria Unicode `Cf`)
 * removidos ao ler comandos/números do cliente (espelha `isIgnoredNameProbeCodePoint` sem depender de `android-app`).
 */
private fun isInvisibleReplyCodePoint(cp: Int): Boolean =
    cp == 0x200D ||
        cp in 0xFE00..0xFE0F ||
        cp == 0x034F ||
        cp in 0x115F..0x1160 ||
        cp in 0x17B4..0x17B5 ||
        cp == 0x180E ||
        cp == 0x2800 ||
        cp == 0x3164 ||
        cp == 0xFFA0 ||
        cp in 0x2061..0x2064 ||
        Character.getType(cp) == Character.FORMAT.toInt()

private fun stripInvisibleReplyMarks(value: String): String = buildString(value.length) {
    var i = 0
    var prevCp = -1
    while (i < value.length) {
        val cp = Character.codePointAt(value, i)
        val count = Character.charCount(cp)
        val brokenDigitVs16 = cp == 0xFE0F && prevCp in '0'.code..'9'.code
        if (brokenDigitVs16 || !isInvisibleReplyCodePoint(cp)) {
            append(value, i, i + count)
            prevCp = cp
        }
        i += count
    }
}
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

/**
 * "*1*", "_sim_" e "*100*" valem sem a marca: na tela o número vai em negrito, e quem o copia sozinho traz o negrito junto. Só a marca que abre na
 * primeira letra e fecha na última: "2*3" fica como está, e "*2*  Filé" também, que é a linha copiada ([numeroDaCopia]). O riscado não sai: veja [riscado].
 */
fun semMarcaNasPontas(texto: String): String {
    var t = texto.trim()
    while (t.length > 2 && t.first() in "*_" && t.last() == t.first() && t.first() !in t.substring(1, t.length - 1)) t = t.substring(1, t.length - 1).trim().ifEmpty { return texto }
    return if (t.length == texto.trim().length) texto else t
}

/** "~sim~": riscar pode querer dizer "desisti", e o robô nunca escreve riscado, então não é cópia. Não escolhe nada: ele pergunta de novo. */
internal fun riscado(texto: String): Boolean = RISCADO.containsMatchIn(texto)
private val RISCADO = Regex("~[^~\\n]+~")

private fun lerNumeros(baloes: List<String>, nenhum: Int? = null, prefixo: Regex = ANTES_DO_NUMERO): List<Int>? {
    val texto = baloes.joinToString("\n") {
        semMarcaNasPontas(stripInvisibleReplyMarks(it.replace(EMOJI_NUMERO, "$1")))
            .replace(EMOJI_DEZ, " 10 ")
            .replace(FIM, "")
            .replace(prefixo, "")
    }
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
internal fun numerosDe(baloes: List<String>): List<Int> =
    lerNumeros(baloes.map { porVezes(stripInvisibleReplyMarks(it.replace(EMOJI_NUMERO, "$1"))) })?.takeIf { 0 !in it }.orEmpty()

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

/** "2 vezes", "duas vezes", "1 porção": nas telas de quantidade é o número. */
private val NUMERO_DE_VEZES = Regex(
    "(?<![\\p{L}\\p{N}])([0-9]+|uma?|dois|duas|tr[eê]s|quatro|cinco|seis|sete|oito|nove|dez)\\s*(vez(es)?|por[cç]([aã]o|[oõ]es))(?![\\p{L}\\p{N}])",
    RegexOption.IGNORE_CASE,
)
private val POR_EXTENSO = mapOf(
    "um" to "1", "uma" to "1", "dois" to "2", "duas" to "2", "tres" to "3", "três" to "3", "quatro" to "4", "cinco" to "5", "seis" to "6",
    "sete" to "7", "oito" to "8", "nove" to "9", "dez" to "10",
)
private fun porVezes(balao: String) = balao.replace(NUMERO_DE_VEZES) { it.groupValues[1].let { n -> POR_EXTENSO[n.lowercase()] ?: n } }

private val QUERO_OU_SO = Regex("^\\s*((eu\\s+)?quero\\s+)?(s[oó]\\s+)?(?=\\S)|\\s+s[oó](?=[\\s.!]*$)", RegexOption.IGNORE_CASE)

/** Na pergunta "vezes mesmo?": "só 1", "1 só", "quero 1" e "só uma" valem o número. */
internal fun semSoEQuero(balao: String): String {
    val limpo = stripInvisibleReplyMarks(balao)
    val resto = limpo.replace(QUERO_OU_SO, "")
    if (resto == limpo) return balao
    return POR_EXTENSO[resto.trim { !it.isLetterOrDigit() }.lowercase()] ?: resto
}

/** Escreveu "10 unidades": onde o nome já conta peças, pode ser peça e não vez. */
internal fun escreveuUnidades(balao: String): Boolean = UNIDADES.containsMatchIn(stripInvisibleReplyMarks(balao))

/**
 * "Quantas de cada, nesta ordem?": a ordem conta e número repetido vale ("2 2" são duas de cada). [contaPecas]: algum nome já diz quantas
 * peças vêm. Em "Hot roll, 8 unidades", "8 unidades" é o prato, e não oito pratos: ali só vale o número.
 */
fun lerQuantidades(baloes: List<String>, esperadas: Int, contaPecas: Boolean = true): Resposta {
    if (terminaEmZero(baloes)) return Resposta.Menu
    val numeros = lerNumeros(
        baloes.map { b ->
            val limpo = stripInvisibleReplyMarks(b.replace(EMOJI_NUMERO, "$1"))
            porVezes(limpo).replace(VEZES, "$1").let { if (contaPecas) it else it.replace(UNIDADES, "$1") }
        },
    ) ?: return Resposta.Ruim(MotivoRuim.NAO_ENTENDI)
    return when {
        numeros.any { it !in 1..QUANTIDADE_MAXIMA } -> Resposta.Ruim(MotivoRuim.QUANTIDADE_INVALIDA)
        numeros.size != esperadas -> Resposta.Ruim(MotivoRuim.QUANTIDADES_DIFERENTES)
        else -> Resposta.Numeros(numeros)
    }
}
