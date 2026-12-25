package com.barberflow.app.cardapio

// Negado não conta: "não passei mal", "nunca vomitei", "ninguém passou mal", "não me machuquei".
private const val SEM_NEGAR = "(?<!nao )(?<!nunca )(?<!nem )(?<!ninguem )(?<!nao me )(?<!nao tive )(?<!sem )"
private const val MUITO = "(?:muito |bem |super |tao |bastante |meio |mega )?"

/** "Passando mal de fome", "de rir" e "de tão bom" são jeito de falar. */
private const val JEITO_DE_FALAR = "(?! (?:de|com) (?:(?:tanta |tanto |muita |essa |uma )?(?:fome|rir|riso|vontade|desejo|saudade)|tao \\w+|tanto comer)\\b)"

// "Senão me dá diarreia" e "pra não ter dor de barriga" falam do que evitar.
private const val SEM_EVITAR = "$SEM_NEGAR(?<!dar )(?<!ter )(?<!senao da )(?<!senao me da )"

/** O que o corpo sentiu, menos o que é leve ([SINTOMA_LEVE]). */
private val SINTOMA = Regex(
    "$SEM_NEGAR\\b(?:pass(?:ei|ou|amos|aram|ando) ${MUITO}ma[lu]|passo ${MUITO}mal desde|comec(?:ei|ou|amos|aram) a passar ${MUITO}mal|(?:sentindo|senti|sentiu|sinto) ${MUITO}mal" +
        "|vomit(?:ei|ou|amos|aram|ando|ar|o))\\b$JEITO_DE_FALAR" +
        "|$SEM_NEGAR\\b(?:fiquei|ficou|ficamos|ficaram) $MUITO(?:mal|doentes?) (?:com|depois|desde|por causa)\\b(?! (?:o |a )?(?:atendimento|atraso|demora|entregador|motoboy))" +
        "|$SEM_EVITAR\\b(?:diarreia|caganeira|piriri)\\b$JEITO_DE_FALAR",
)

/** "Tô enjoada, sem cebola" é de quem quer comida leve. "Enjoei de frango" é de quem cansou. */
private val SINTOMA_LEVE = Regex(
    "$SEM_EVITAR\\b(?:dor(?:es)? (?:de|na|no) (?:barriga|estomago)|enjoos?|enjoei(?! d[aeo]s? )|enjoad[oa]s?(?! d[aeo]s? )|nauseas?|nausead[oa]s?)\\b$JEITO_DE_FALAR",
)

private const val PARTE_DO_CORPO = "(?:rosto|(?:a|minha) cara|boca|labios?|lingua|garganta|olhos?|pescoco)"
private const val PRONTO_SOCORRO = "(?:pronto[ -]socorro|upa|ps)"
private const val FOI = "(?:fui|fomos|foi(?! entreg)|foram|corri|corremos|parei|parou|levei|levamos|acabei|acabou)"

/** Reação, desmaio, intoxicação, dente quebrado, engasgo, corte: vale até no meio de uma compra. "Hospital" e "na UPA" sozinhos são lugar de entrega. */
private val SE_MACHUCOU = Regex(
    "$SEM_NEGAR\\bintoxic(?:acao|ou|ad[oa]s?)\\b|\\binfec(?:cao|coes) (?:alimentar|intestinal)\\b|$SEM_NEGAR\\bengasg(?:uei|ou|amos|aram|ando)\\b" +
        "|$SEM_NEGAR\\b(?:quebrei|quebrou|lasquei|lascou|trinquei|trincou|perdi|perdeu|parti|partiu) (?:o |um |meu |o meu )?dentes?\\b(?! de alho)" +
        "|\\bdente (?:dela |dele |meu )?(?:quebrou|lascou|trincou|partiu)\\b" +
        "|$SEM_NEGAR\\b(?:cortei|cortou|machuquei|machucou|feri|feriu|furei|furou) (?:a |minha |a minha )?(?:boca|lingua|gengiva|garganta)\\b" +
        "|$SEM_NEGAR\\bmachuquei\\b|\\bse machucou\\b" +
        "|$SEM_NEGAR\\bfalta de ar\\b|\\b(?:nao consig\\w+|sem conseguir|dificuldade (?:de|pra|para)) respirar\\b" +
        "|\\b$PARTE_DO_CORPO (?:\\w+ ){0,2}inch(?:ou|aram|ando|ad[oa]s?)\\b|\\binch(?:ou|aram|ando|ad[oa]s?) (?:\\w+ ){0,2}$PARTE_DO_CORPO\\b|\\binchei\\b" +
        "|\\b(?:to|tou|estou|fiquei) (?:tod[oa] )?inchad[oa]\\b|\\bgarganta (?:\\w+ ){0,3}fech(?:ando|ou|ada)\\b|\\bempol(?:ad[oa]s?|ei|ou)\\b" +
        "|$SEM_NEGAR(?<!nao ter )\\breac(?:ao|oes) alergicas?\\b|$SEM_NEGAR\\bdesmai(?:ei|ou|aram|ando|ad[oa])\\b$JEITO_DE_FALAR" +
        "|$SEM_NEGAR\\bengol(?:i|iu|imos|iram) (?:\\w+ ){0,3}(?:vidro|ossos?|ossinho|cacos?|espinha|plastico|metal|arame|grampo|pedra)\\b" +
        "|\\b$FOI parar n[oa] (?:hospital|$PRONTO_SOCORRO)\\b|\\b$FOI (?:\\w+ ){0,3}(?:pr[oa]|n[oa]|ao?|para [oa]) $PRONTO_SOCORRO\\b|\\b(?:vou|vamos) (?:\\w+ )?(?:pr[oa]|ao?|para [oa]) $PRONTO_SOCORRO\\b" +
        "|\\b$FOI (?:pro|ao|para o|no) hospital (?:\\w+ ){0,2}(?:com|por causa|por conta|depois)\\b",
)
/** "Tô no pronto socorro" é de quem passou mal. "Tô na UPA, pode entregar aqui" é o endereço de quem trabalha lá. */
private val ESTA_NO_PRONTO_SOCORRO = Regex("\\b(?:to|tou|estou|ta|esta|estamos|tamos) (?:\\w+ )?n[oa] $PRONTO_SOCORRO\\b")
private val ENTREGA_LA = Regex("\\b(?:entregar|entregam|entrega (?:aqui|n[oa]|pr[oa]|em)|trabalh\\w+|plantao)\\b")

private val FEZ_MAL = Regex("$SEM_NEGAR(?<!nunca me )\\b(?:fez|fizeram|fazendo) (?:muito |tao |super )?mal\\b")
/** "O remédio me fez mal" não é da comida daqui. */
private val DE_OUTRA_COISA = Regex("\\b(?:remedios?|medicamentos?|comprimidos?|antibioticos?|vacina|pimenta|calor|sol)\\b")

private const val COISA = "marmit\\w*|quentinhas?|comidas?|pizzas?|lanches?|almoco|janta|jantar|pratos?|arroz|feijao|carnes?|frango|bifes?|peixes?|saladas?|batatas?|ovos?|macarrao|macarronada|linguicas?|" +
    "mistura|pure|farofa|sopas?|canja|caldos?|bebidas?|aguas?|sucos?|refris?|refrigerantes?|cocas?|guaranas?|cervejas?|cha|limonadas?|acai|sorvetes?|vitaminas?"
private val E_COISA = Regex("\\b($COISA)\\b")
private val COMPRA = Regex(
    "\\b(quero|queria|querer|gostaria|preciso|manda|mande|mandem|mandar|me ve|faz|faca|separa|traz|traga|anota|pedir|encomendar) (\\w+ ){0,3}(\\d+|dois|duas|tres|quatro|cinco|algo|$COISA)\\b" +
        "|\\b(tem|teria|vendem?|fazem|servem) (\\w+ ){0,2}(algo|alguma coisa|$COISA)\\b",
)
/** A comida daqui: a que ele comeu ou recebeu, "a de ontem", "manda outra". */
private val DAQUI = Regex(
    "\\b(comi|comemos|comeu|comeram|recebi|recebemos|chegou|veio|outr[oa]s?|voces|vcs)\\b" +
        "|\\b[ao]s? (de|da|do) (ontem|anteontem|hoje|segunda|terca|quarta|quinta|sexta|sabado|domingo|semana|almoco|janta)\\b|\\b[ao]s? que (comi|pedi|chegou|veio)\\b",
)
private val COMEU = Regex("\\b(comi|comemos|comeu|comeram|recebi|recebemos|chegou|veio|de ontem)\\b")
/** Com o sintoma já passado e uma compra junto, falar do pedido, "daí" ou "a sua" ainda é falar da comida desta casa. */
private val DA_CASA = Regex("\\b(?:pedidos?|ai|dai|de comer|seus?|suas?|d[aeo]s? (?:voces|vcs|ces)|cancel\\w*|devolv\\w*)\\b")
private val JA_PASSOU = Regex("\\b(?:pass(?:ei|ou|amos|aram)|vomit(?:ei|ou|amos|aram)|fi(?:quei|cou|camos|caram)|senti|sentiu|tive|teve|deu|tava|estava|enjoei|fez|ontem)\\b")
private val AGORA = Regex("\\b(?:passando|passo|sentindo|sinto|vomitando|to|tou|estou|ta|esta|estao|tamos|estamos|comec\\w+|ainda|agora|desde)\\b")
/** O trecho põe a culpa do sintoma leve na comida daqui: "enjoada desde a marmita", "a de ontem me deu dor de barriga". */
private val POR_CAUSA_DAQUI = Regex(
    "(?<!nao )\\b(?:comi|comemos|comeu|comeram|recebi|recebemos)\\b|\\b[ao]s? (?:de|da|do) (?:ontem|anteontem|hoje|segunda|terca|quarta|quinta|sexta|sabado|domingo)\\b|\\b[ao]s? que (?:pedi|chegou|veio)\\b" +
        "|\\b(?:desde|com|depois|apos|causa|conta) (?:\\w+ ){0,2}(?:pedido|$COISA)\\b|\\b(?:$COISA) (?:\\w+ ){0,3}(?:deu|deram|deixou|causou|fez|fizeram)\\b" +
        "|\\bdai\\b|\\bde comer\\b|\\bd[aeo]s? (?:voces|vcs|ces)\\b",
)
private val PEDE_COMIDA = Regex("\\b(?:sem|leves?|levinh[oa]s?|quero|queria|querer|manda|mande|mandem|me ve|tem|fazem)\\b")
private val DESISTE_OU_DEVOLVE = Regex("\\b(?:cancel|devolv)\\w*")
private val ESPACOS = Regex("\\s+")
private val PEDACO = Regex("[,.;!?]+|\\b(?=(quero|queria|manda|mande|mandem|me ve|mas) )")

/** "Vomitei, manda outra marmita": quer outra no lugar da que fez mal. */
private val OUTRA_NO_LUGAR = Regex("\\b(quero|queria|manda|mande|mandem) (\\w+ )?outr[oa]\\b")

private fun dito(texto: String) = nomeSimples(texto).replace(ESPACOS, " ")

private fun seMachucou(dito: String) = SE_MACHUCOU.containsMatchIn(dito) || (ESTA_NO_PRONTO_SOCORRO.containsMatchIn(dito) && !ENTREGA_LA.containsMatchIn(dito))

/**
 * Quem escreveu [texto] passou mal ou se machucou? É o reconhecedor de saúde do app inteiro: só o texto entra, com ou sem acento, e não precisa
 * citar comida. Na dúvida diz que sim. A compra junto só derruba o que já passou e não fala desta casa: "passei mal ontem, quero uma marmita
 * leve" é compra; "tô passando mal, me manda uma água" não é. O sintoma leve só conta com a comida daqui ([leveDaqui]). Com a conversa já esperando a casa, use [passouMalNaEspera].
 */
fun passouMal(texto: String): Boolean {
    val dito = dito(texto)
    if (seMachucou(dito) || leveDaqui(dito)) return true
    val sintoma = SINTOMA.containsMatchIn(dito)
    if (!sintoma && !FEZ_MAL.containsMatchIn(dito)) return false
    val pedacos = dito.split(PEDACO)
    val daqui = pedacos.any { (SINTOMA.containsMatchIn(it) || FEZ_MAL.containsMatchIn(it)) && (DAQUI.containsMatchIn(it) || E_COISA.containsMatchIn(it)) } ||
        pedacos.any { COMEU.containsMatchIn(it) && E_COISA.containsMatchIn(it) } || OUTRA_NO_LUGAR.containsMatchIn(dito) || DA_CASA.containsMatchIn(dito)
    if (daqui) return true
    if (COMPRA.containsMatchIn(dito)) return pedacos.any { SINTOMA.containsMatchIn(it) && (AGORA.containsMatchIn(it) || !JA_PASSOU.containsMatchIn(it)) }
    return sintoma || !DE_OUTRA_COISA.containsMatchIn(dito)
}

/** Enjoo, náusea e dor de barriga só contam se a comida daqui tem parte nisso: sem ela, é quem quer comida leve, e o robô não para a compra. */
private fun leveDaqui(dito: String): Boolean {
    if (!SINTOMA_LEVE.containsMatchIn(dito)) return false
    val pedacos = dito.split(PEDACO)
    return pedacos.any { SINTOMA_LEVE.containsMatchIn(it) && POR_CAUSA_DAQUI.containsMatchIn(it) } || pedacos.any { COMEU.containsMatchIn(it) && E_COISA.containsMatchIn(it) } ||
        DESISTE_OU_DEVOLVE.containsMatchIn(dito) || (DA_CASA.containsMatchIn(dito) && !PEDE_COMIDA.containsMatchIn(dito))
}

/** A mesma pergunta para quem já espera a casa: ali não há compra a proteger, e o sintoma conta sempre, até o leve. */
fun passouMalNaEspera(texto: String): Boolean = dito(texto).let { seMachucou(it) || SINTOMA.containsMatchIn(it) || SINTOMA_LEVE.containsMatchIn(it) || FEZ_MAL.containsMatchIn(it) }
