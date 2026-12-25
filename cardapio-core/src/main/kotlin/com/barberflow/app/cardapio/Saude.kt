package com.barberflow.app.cardapio

// Negado não conta: "não passei mal", "nunca vomitei", "ninguém passou mal".
private const val SEM_NEGAR = "(?<!nao )(?<!nunca )(?<!nem )(?<!ninguem )"

/** "Passando mal de fome" e "de rir" são jeito de falar. */
private const val JEITO_DE_FALAR = "(?! (de|com) (tanta |tanto |muita |essa |uma )?(fome|rir|riso|vontade|desejo|saudade)\\b)"

/** O que o corpo sentiu. "Senão me dá diarreia" e "pra não ter dor de barriga" falam do que evitar. */
private val SINTOMA = Regex(
    "$SEM_NEGAR\\b(pass(ei|ou|amos|aram|ando) (muito |bem )?mal|comec(ei|ou|amos|aram) a passar (muito |bem )?mal|vomit(ei|ou|amos|aram|ando|ar|o))\\b$JEITO_DE_FALAR" +
        "|(?<!dar )(?<!ter )(?<!senao da )(?<!senao me da )(?<!sem )\\b(diarreia|dor(es)? de barriga)\\b$JEITO_DE_FALAR",
)

/** Intoxicação, dente quebrado, engasgo, corte: vale até no meio de uma compra. "Hospital" sozinho é lugar de entrega. */
private val SE_MACHUCOU = Regex(
    "$SEM_NEGAR\\bintoxic(acao|ou|ad[oa]s?)\\b|\\binfec(cao|coes) (alimentar|intestinal)\\b|$SEM_NEGAR\\bengasg(uei|ou|amos|aram|ando)\\b" +
        "|$SEM_NEGAR\\b(quebrei|quebrou|lasquei|lascou|trinquei|trincou|perdi|perdeu|parti|partiu) (o |um |meu |o meu )?dentes?\\b(?! de alho)" +
        "|\\bdente (dela |dele |meu )?(quebrou|lascou|trincou|partiu)\\b" +
        "|$SEM_NEGAR\\b(cortei|cortou|machuquei|machucou|feri|feriu|furei|furou) (a |minha |a minha )?(boca|lingua|gengiva|garganta)\\b" +
        "|\\b(me machuquei|se machucou)\\b|\\b(fui|fomos|acabei) parar no (hospital|pronto socorro)\\b",
)

private val FEZ_MAL = Regex("$SEM_NEGAR(?<!nao me )(?<!nunca me )\\b(fez|fizeram) (muito )?mal\\b")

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
private val ESPACOS = Regex("\\s+")
private val PEDACO = Regex("[,.;!?\\n]+|\\b(?=(quero|queria|manda|mande|mandem|me ve|mas) )")

/** "Vomitei, manda outra marmita": quer outra no lugar da que fez mal. */
private val OUTRA_NO_LUGAR = Regex("\\b(quero|queria|manda|mande|mandem) (\\w+ )?outr[oa]\\b")

/**
 * Quem escreveu [texto] passou mal ou se machucou? É o reconhecedor de saúde do app inteiro: só o texto entra, com ou sem acento, e não precisa
 * citar comida. Na dúvida diz que sim, menos no meio de uma compra: "passei mal ontem, quero uma marmita leve" só conta se o mal veio da comida
 * daqui, e "o remédio me fez mal" nunca conta.
 */
fun passouMal(texto: String): Boolean {
    val dito = nomeSimples(texto).replace(ESPACOS, " ")
    if (SE_MACHUCOU.containsMatchIn(dito)) return true
    val sintoma = SINTOMA.containsMatchIn(dito)
    if (!sintoma && !FEZ_MAL.containsMatchIn(dito)) return false
    if (sintoma && !COMPRA.containsMatchIn(dito)) return true
    val pedacos = dito.split(PEDACO)
    return pedacos.any { (SINTOMA.containsMatchIn(it) || FEZ_MAL.containsMatchIn(it)) && (DAQUI.containsMatchIn(it) || E_COISA.containsMatchIn(it)) } ||
        pedacos.any { COMEU.containsMatchIn(it) && E_COISA.containsMatchIn(it) } || OUTRA_NO_LUGAR.containsMatchIn(dito)
}
