package com.barberflow.app.adega.conversation

import java.text.Normalizer
import java.util.Locale

/** Mensagem que é só gentileza: não pede, não responde e não conta nada. */
internal enum class ConversaCurta { CUMPRIMENTO, PRESENCA, OBRIGADO, TCHAU }

/** De que é feita a frase. [TALVEZ]: também é resposta ("beleza", "tudo certo"). [TEMPERO]: só vale junto de outra ("chefe", "sô"). */
private enum class Pedaco { OI, TALVEZ, CHAMA, VALEU, ATE, TEMPERO }

private const val ACENO = "\uD83D\uDC4B"
private val MARCAS = Regex("\\p{Mn}+")
private val PALAVRA = Regex("[a-z0-9]+")
private val REPETIDA = Regex("([a-z])\\1+")
/** Mensagem maior não é gentileza, e um "oi oi oi..." sem fim não segura o robô. */
private const val MAX_LETRAS = 200
private const val MAX_PALAVRAS = 40

/** Só estas aceitam um deslize ("noti", "tade", "obrgado"): nas curtas, uma letra trocada já é outra palavra. */
private val COM_DESLIZE = listOf("noite", "tarde", "obrigado", "obrigada")
private val NAO_E_DESLIZE = setOf("obrigado", "obrigada", "norte", "obriga", "tardes", "noites")

/** "Opaaa" conta como "opa", aqui e nas listas abaixo. */
private fun simples(palavra: String): String {
    // "Helô" é nome; "hello" é oi. Juntar as letras faria dos dois a mesma palavra.
    if (palavra == "hello") return palavra
    val p = REPETIDA.replace(palavra, "$1")
    return if (p in NAO_E_DESLIZE) p else COM_DESLIZE.firstOrNull { it[0] == p.firstOrNull() && umDeslize(p, it) } ?: p
}

/** Uma letra a mais, a menos ou trocada, ou duas vizinhas invertidas. */
private fun umDeslize(a: String, b: String): Boolean {
    if (a.length !in b.length - 1..b.length + 1) return false
    val i = a.zip(b).indexOfFirst { (x, y) -> x != y }.let { if (it < 0) minOf(a.length, b.length) else it }
    val ra = a.substring(i); val rb = b.substring(i)
    return ra.drop(1) == rb.drop(1) || ra.drop(1) == rb || ra == rb.drop(1) ||
        (ra.length >= 2 && rb.length >= 2 && ra[0] == rb[1] && ra[1] == rb[0] && ra.drop(2) == rb.drop(2))
}

private fun palavras(limpo: String): List<String> = PALAVRA.findAll(limpo).take(MAX_PALAVRAS + 1).map { simples(it.value) }.toList()
private fun frases(vararg textos: String): List<List<String>> = textos.flatMap { it.split('|') }.map { palavras(it) }

private val VOCE = listOf("voce", "voces", "vc", "vcs", "ce", "ces", "tu")
private val AI = listOf("ai", "on", "online", "por ai", "disponivel", "atendendo", "atendeno", "atendendo ainda", "atendendo agora", "me ouvindo", "no zap", "nesse zap", "nesse numero")
private val ESTA = listOf("ta", "tao", "esta", "estao")
private val ALGUEM = listOf("alguem", "tem alguem", "gente", "tem gente", "alguem ta", "alguem esta")

private val FRASES: Map<String, List<Pair<List<String>, Pedaco>>> = (
    frases(
        "oi|oie|opa|ola|e ai|eai|eae|e ae|iae|iai|hey|ei|psiu|hello|hi|coe|cole|salve|suave|fala|fala ai|fala tu|fala comigo|fala cmg|diga ai|qual foi|aoba|o de casa",
        "bom dia|bo dia|bon dia|bn dia|bm dia|bdia|b dia|boa dia|boa tarde|bo tarde|btarde|b tarde|boa noite|boa note|bo noite|bom noite|bom tarde|bnoite|b noite|boa madrugada|boa madruga",
        "buenas|buenas tarde|buenas tardes|buenas noite|buenas noites|bom domingo|bom sabado|bom feriado|como vai|como vao|como estao|com licenca|licenca",
        "tudo bem|td bem|tudo bm|td bm|tudo bom|td bom|ta tudo bem|tudo bem por ai|tudo bom por ai|tudo em paz",
    ).map { it to Pedaco.OI } +
        // "Pra todos" sozinho pode ser o resto de um recado ("manda talher").
        listOf("oi", "ola", "opa", "salve", "bom dia", "boa tarde", "boa noite").flatMap { o -> listOf("a", "pra", "para").flatMap { frases("$o $it todos|$o $it todas") } }.map { it to Pedaco.OI } +
        VOCE.flatMap { v -> frases("tudo bem com $v|td bem com $v|tudo bom com $v|tudo bem e $v|e $v|como vai $v|como $v esta|como $v ta|como $v vai|$v ta bem|$v esta bem") }.map { it to Pedaco.OI } +
        frases(
            "blz|beleza|bao|bao demais|ta bao|tranquilo|tranquilidade|joia|firmeza|de boa|na paz|boa|show|show de bola|top|legal",
            "tudo certo|td certo|tudo certinho|td certinho|tudo joia|td joia|tudo tranquilo|td tranquilo|tudo beleza|td beleza|tudo blz|td blz|tudo ok|td ok|tudo bao|td bao|tudo certo por ai",
        ).map { it to Pedaco.TALVEZ } +
        (
            frases("alo|alou|atendendo|atendendo ainda|tem alguem|tem gente") + ESTA.flatMap { e -> AI.flatMap { a -> frases("$e $a") } } +
                VOCE.flatMap { v -> ESTA.flatMap { e -> AI.flatMap { a -> frases("$v $e $a") } } } + ALGUEM.flatMap { q -> AI.flatMap { a -> frases("$q $a") } }
            ).map { it to Pedaco.CHAMA } +
        (
            frases(
                "valeu|valew|vlw|vlws|obrigado|obrigada|obrigadu|obrigadao|brigado|brigada|brigadu|brigadao|brigadinho|brigadinha|obg|obgd|obgda|tmj|tamo junto|tamos junto|estamos juntos",
                "agradeco|agradecido|agradecida|gratidao|grato|grata|deus lhe pague|deus te pague",
            ) + listOf("muito", "mt", "mto").flatMap { frases("$it obrigado|$it obrigada|$it obg|$it grato") } +
                listOf("deus abencoe", "deus te abencoe", "deus lhe abencoe", "que deus abencoe", "que deus te abencoe").flatMap { d -> frases(d) + VOCE.flatMap { frases("$d $it") } } +
                listOf("obrigado", "obrigada", "obg", "valeu").flatMap { o ->
                    listOf("atencao", "atendimento", "ajuda", "informacao", "paciencia", "forca", "carinho", "tudo", "gentileza").flatMap { frases("$o pela $it|$o pelo $it|$o por $it") }
                }
            ).map { it to Pedaco.VALEU } +
        frases(
            "tchau|xau|tchauzinho|ate mais|ate mais tarde|ate logo|ate amanha|ate breve|ate a proxima|ate depois|falou|flw|falows|abraco|abracos|abs|um abraco|grande abraco|bjs|bj|beijo|beijos",
            "fica com deus|fique com deus|fiquem com deus|vai com deus|boas vendas|bom trabalho|bom descanso|bom fim de semana|boa semana|tenha um bom dia|tenha uma boa noite|tenha uma boa tarde",
        ).map { it to Pedaco.ATE } +
        frases(
            "chefe|chefia|chefinho|amigo|amiga|amigos|amigas|amigao|mano|mana|irmao|irma|parceiro|parceira|parca|moco|moca|gente|pessoal|galera|rapaziada|familia|povo|turma|gurizada|guri|guria|pia|pivete",
            "patrao|patroa|querido|querida|queridos|campeao|consagrado|guerreiro|mestre|rei|pai|tio|tia|brother|bro|man|cara|velho|veio|jovem|truta|cria|menor|boy|mah|quebrada|vizinho|vizinha|senhor|senhora",
            "cumpade|compadre|cumpadi|comadre|amor|menino|menina|meninas|lindo|linda|meu|minha|viu|hein|ai|demais|mesmo|so|uai|bah|tche|oxe|oxente|ow|ne|amem|igualmente",
        ).map { it to Pedaco.TEMPERO }
    ).sortedByDescending { it.first.size }.groupBy { it.first.first() }

private val ESPACOS = Regex("\\s+")
private const val MAX_BLOCO = 6

/**
 * "Oi oi oi..." milhares de vezes vira "oi oi": as regras da conversa andam palavra por palavra, e a repetição sem fim estourava a pilha.
 * Só mexe em mensagem comprida que é quase toda eco; o resto passa como foi escrito.
 */
internal fun semEco(escrito: String): String {
    if (escrito.length <= MAX_LETRAS * 2) return escrito
    val ditas = escrito.trim().split(ESPACOS); val saida = ArrayList<String>()
    for (palavra in ditas) {
        saida += palavra
        for (n in 1..MAX_BLOCO) {
            val fim = saida.size
            if (fim < 3 * n) break
            if ((1..2 * n).all { saida[fim - it].equals(saida[fim - it - n], ignoreCase = true) }) { repeat(n) { saida.removeAt(saida.lastIndex) }; break }
        }
    }
    return if (saida.size * 2 > ditas.size) escrito else saida.joinToString(" ")
}

/** "Tudo certo", "show", "firmeza": concorda com alguma coisa. Não é nome de gente nem rua. */
internal fun soConcorda(escrito: String): Boolean = pedacos(escrito)?.let { Pedaco.TALVEZ in it } == true

/** A frase INTEIRA é gentileza? "Opa, tem feijoada?", "opa, 1" e "beleza" (que pode ser um sim) não são. */
internal fun conversaCurta(escrito: String): ConversaCurta? {
    val feita = pedacos(escrito) ?: return ConversaCurta.CUMPRIMENTO.takeIf { ACENO in escrito && escrito.length <= MAX_LETRAS && escrito.none(Char::isLetterOrDigit) }
    return when {
        Pedaco.CHAMA in feita -> ConversaCurta.PRESENCA
        Pedaco.ATE in feita -> ConversaCurta.TCHAU
        Pedaco.VALEU in feita -> ConversaCurta.OBRIGADO
        Pedaco.OI in feita || ('?' in escrito && Pedaco.TALVEZ in feita) -> ConversaCurta.CUMPRIMENTO
        else -> null
    }
}

/** De que pedaços a frase inteira é feita. `null`: tem outra coisa nela. */
private fun pedacos(escrito: String): Set<Pedaco>? {
    if (escrito.length > MAX_LETRAS) return null
    val ditas = palavras(MARCAS.replace(Normalizer.normalize(escrito, Normalizer.Form.NFD), "").lowercase(Locale.ROOT))
    if (ditas.isEmpty() || ditas.size > MAX_PALAVRAS) return null
    // De trás para a frente: de cada palavra, dá para chegar ao fim só com gentileza? E com quais pedaços?
    val ateOFim = arrayOfNulls<Set<Pedaco>>(ditas.size + 1); ateOFim[ditas.size] = emptySet()
    for (i in ditas.indices.reversed()) {
        val (frase, pedaco) = FRASES[ditas[i]].orEmpty().firstOrNull { (f, _) ->
            i + f.size <= ditas.size && ateOFim[i + f.size] != null && f.indices.all { ditas[i + it] == f[it] }
        } ?: continue
        ateOFim[i] = ateOFim[i + frase.size].orEmpty() + pedaco
    }
    return ateOFim[0]
}
