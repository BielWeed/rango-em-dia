package com.barberflow.app.adega.conversation

import java.text.Normalizer
import java.util.Locale

/** Mensagem que é só gentileza: não pede, não responde e não conta nada. */
internal enum class ConversaCurta { CUMPRIMENTO, PRESENCA, OBRIGADO, TCHAU }

private val MARCAS = Regex("\\p{Mn}+")
private val NAO_LETRA = Regex("[^a-z0-9]+")
private val REPETIDA = Regex("([a-z])\\1+")
private const val ACENO = "\uD83D\uDC4B"

// Escritas já sem letra repetida: "opaaa" e "hello" chegam aqui como "opa" e "helo".
private const val OI = "oi|oie|opa|ola|e ai|eai|eae|e ae|iae|hey|ei|psiu|helo|alo|coe|salve|suave|(?:bom|boa) (?:dia|tarde|noite)|" +
    "(?:tudo|td) (?:bem|bom|joia|tranquilo)(?: (?:com|c) (?:voce|vc))?|como (?:vai|vao)(?: (?:voce|vc)s?)?|como (?:voce|vc) (?:esta|ta)|fala(?: (?:ai|tu))?"
/** Também são resposta ("blz", "beleza", "tudo certo"): sozinhas, só valem como cumprimento em pergunta. */
private const val OI_PERGUNTANDO = "blz|beleza|bao|tudo bao|(?:tudo|td) certo|tranquilo|joia"
private const val TEM_ALGUEM = "(?:(?:voce|vc)s? )?(?:ta|tao|esta|estao) (?:ai|on)|(?:tem )?alguem ai|(?:ta|esta) me ouvindo"
private const val VALEU = "(?:muito )?(?:obrigad[oa]|brigad[oa]|obg)(?: por tudo)?|valeu|vlw|tmj|agradeco|viu"
private const val ATE = "tchau|ate (?:mais|logo|amanha|breve)|falou|flw"
private const val A_QUEM_FALA = "chefe|chefia|mano|mana|amig[oa]s?|irmao|parceir[oa]|moc[oa]|gente|pessoal|galera|meu|minha|patrao|patroa|querid[oa]s?|vizinh[oa]|campeao"

private fun inteira(regra: String) = Regex("(?:(?:$regra)(?: |$))+")
private fun contem(regra: String) = Regex("(?:^| )(?:$regra)(?: |$)")

private val TODA = inteira("$OI|$OI_PERGUNTANDO|$TEM_ALGUEM|$VALEU|$ATE|$A_QUEM_FALA")
private val TEM_OI = contem(OI)
private val TEM_OI_PERGUNTANDO = contem(OI_PERGUNTANDO)
private val TEM_PRESENCA = contem(TEM_ALGUEM)
private val TEM_VALEU = contem(VALEU)
private val TEM_ATE = contem(ATE)

/** A frase INTEIRA é gentileza? "Opa, tem feijoada?", "opa, 1" e "beleza" (que pode ser um sim) não são. */
internal fun conversaCurta(escrito: String): ConversaCurta? {
    val limpo = MARCAS.replace(Normalizer.normalize(escrito, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
    val dito = REPETIDA.replace(NAO_LETRA.replace(limpo, " ").trim(), "$1")
    if (dito.isEmpty()) return ConversaCurta.CUMPRIMENTO.takeIf { ACENO in escrito }
    if (!TODA.matches(dito)) return null
    return when {
        TEM_PRESENCA.containsMatchIn(dito) -> ConversaCurta.PRESENCA
        TEM_ATE.containsMatchIn(dito) -> ConversaCurta.TCHAU
        TEM_VALEU.containsMatchIn(dito) && dito != "viu" -> ConversaCurta.OBRIGADO
        TEM_OI.containsMatchIn(dito) || ('?' in escrito && TEM_OI_PERGUNTANDO.containsMatchIn(dito)) -> ConversaCurta.CUMPRIMENTO
        else -> null
    }
}
