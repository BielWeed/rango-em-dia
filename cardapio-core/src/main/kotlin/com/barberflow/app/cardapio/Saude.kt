package com.barberflow.app.cardapio

/*
 * O reconhecedor de saúde do app. Procura a PALAVRA do corpo, e não a frase: o jeito de contar que passou mal não tem fim, e a palavra quase tem.
 * Na dúvida diz que sim. O texto que o cliente lê é condicional ("se alguém estiver passando mal agora"), então o engano não assusta.
 */

/** Escrita de WhatsApp, desfeita uma vez só, antes de procurar. */
private val ABREVIADO = mapOf(
    "n" to "nao", "nn" to "nao", "naum" to "nao", "c" to "com", "d" to "de", "q" to "que", "to" to "estou", "tou" to "estou", "tow" to "estou", "ta" to "esta", "tava" to "estava", "tamo" to "estamos",
    "tamos" to "estamos", "mto" to "muito", "mt" to "muito", "mtu" to "muito", "muto" to "muito", "mta" to "muita", "dps" to "depois", "dpois" to "depois", "pq" to "porque", "vc" to "voce", "vcs" to "voces",
    "ngm" to "ninguem", "passano" to "passando", "pasando" to "passando", "passanu" to "passando", "pasei" to "passei", "vomitano" to "vomitando", "sentino" to "sentindo", "conseguino" to "conseguindo", "consigu" to "consigo",
    "respirano" to "respirando", "inchano" to "inchando", "cocano" to "cocando", "fechano" to "fechando", "doeno" to "doendo", "formigano" to "formigando", "morreno" to "morrendo",
)
private val PALAVRA = Regex("[a-z0-9]+")
private val LETRA_REPETIDA = Regex("([a-jl-z])\\1{2,}")
private val ESPACOS = Regex("\\s+")

private fun dito(texto: String): String =
    PALAVRA.replace(nomeSimples(texto).replace(ESPACOS, " ").replace(LETRA_REPETIDA, "$1")) { ABREVIADO[it.value] ?: it.value }

/** "Mal atendida", "mal passada": não é o corpo. */
private const val MAL = "ma[lu]\\b(?![ -](?:estar|atend|trat|passad|serv|feit|embal|educ|explic|anot|acab|assad|cozid|temper|humor|informad|entendid|fechad|o cartao|a maquininha))"
private const val PASSOU = "pass?(?:ei|ou|amos|aram|ando|ava|avam)"

/** O que a negação alcança. Respirar e acordar ficam de fora: "não consigo respirar" e "não acorda" são o próprio mal. */
private const val NEGAVEL = "(?:(?:$PASSOU|pass[ao]r?|sent\\w+|sint\\w+|fic\\w+|fiquei|est\\w+|fez|fizeram|faz\\w*)(?: \\w+)? mal|falta de ar|vomit\\w*|desmai\\w*|engasg\\w*|intoxic\\w*|machuq?u?\\w*|inch\\w*|coc[ae]\\w*" +
    "|diarr?\\w*|enjo\\w*|febr\\w*|dor\\w*(?: \\w+){0,2} (?:barriga|estomago|peito)|nause\\w*|tont\\w*|reac\\w*(?: alergic\\w*)?|doentes?|ambulancia|samu|hospital|upa|pronto[ -]socorro|internad\\w*|infecc\\w*|convuls\\w*" +
    "|urticaria|empol\\w*)"
private const val NO_MEIO = "(?:(?:estou|estava|esta|estamos|estao|eu|ela|ele|ja|mais|me|se|foi|e|era|tive|teve|tenho|tem|ter|dar|da|deu|fui|levei|ficar|com|de|uma?|nenhum\\w*|precis\\w+|cham\\w+|no|na|pro|pra|o|a|muito|chegou) )"
private const val DE_FOME_OU_RIR = "de (?:tant[oa] |muit[oa] )?(?:fome|rir|riso|comer|vontade|desejo|saudades?|sono)"

/** O que se apaga da frase antes de procurar: negação, jeito de falar e o "mal" que é do atendimento, do cartão ou do pedido. */
private val DERRUBA = Regex(
    "\\b(?:nao|nunca|nem|ninguem|sem|jamais|senao|evitar) $NO_MEIO{0,4}$NEGAVEL" +
        "|\\bse (?:(?:eu|ela|ele|alguem|a gente) )+$NO_MEIO{0,3}$NEGAVEL" +
        // O exagero de quem gostou: "quase passei mal", "tão boa que a gente passou mal".
        "|\\bquase $PASSOU(?: \\w+)? mal\\b|\\btao (?:bo[am]|gostos|delicios|perfeit|maravilh|cheiros|divin|top)\\w*(?: e \\w+)?(?: \\w+)? que (?:quase |ate |eu |a gente |todo mundo |estou |estamos |meu \\w+ |minha \\w+ ){0,3}" +
        "(?:$PASSOU|sent\\w+)(?: \\w+)? mal\\b(?!(?: \\w+){0,3} (?:noite|madrugada|depois|horas))" +
        "|\\b(?:$PASSOU mal|desmai\\w*|engasg\\w*|morr\\w*) $DE_FOME_OU_RIR\\b" +
        "|\\b(?:sent\\w+|sint\\w+|fiquei|fic\\w+|fez|fizeram)(?: \\w+){0,2} mal(?: \\w+){0,3} (?:atend\\w+|trat\\w+|reclam\\w+|demora|atraso|entregador|motoboy|cobr\\w+|pedir|falar)\\b" +
        "|\\b(?:fez|fizeram) mal (?:o|a|os|as) (?:me[ou]s? |minhas? |nosso )?(?:pedidos?|contas?|entrega|troco|embalagem)\\b" +
        "|\\b(?:embalage\\w+|latas?|tampas?|pacotes?|potes?|garrafas?|caixas?|sacos?)(?: \\w+){0,2} inch\\w*|\\b(?:pes?|pernas?|joelhos?|tornozelos?)(?: \\w+){0,2} inch\\w*" +
        "|\\bcomi(?: \\w+){0,3} ate(?: \\w+){1,4}|\\bbarriga (?:cheia|de porco|suina)|\\bench\\w+ (?:a |minha |bem a )?barriga|\\bfrio na barriga|\\benjo(?:ei|o|ad[oa]s?|amos) d[aeo]s? " +
        "|\\b(?:base|posto|predio|frente|lado|perto|sede|entreg\\w+)(?: \\w+){0,3} samu\\b|\\bsem ar condicionado|\\blingua d[eo] boi",
)

/** Elogio derruba só "passei mal": "tava tão boa que passei mal". Vômito, desmaio e falta de ar ele não derruba. */
private val ELOGIO = Regex(
    "(?<!nao )(?<!nada )(?<!nao estava )(?<!nao esta )\\b(?:tao (?:bo[am]|gostos|delicios|perfeit)|gostos|delici|maravilh|perfeit|divin|sensacional|incrivel|espetacul)\\w*|k{3,}|\\b(?:rs)+\\b|\\b(?:ha){2,}|\\btanto (?:que )?(?:comer|rir)\\b|\\bcomi (?:tanto|demais)\\b",
)
/** O "e" também separa: "veio gostosa e meu filho passou mal" elogia a comida, e não o mal dele. */
private val FRASE = Regex("[.!?]+|\\b(?:mas|porem|so que|e)\\b")

private val PASSOU_MAL = Regex(
    "\\b(?:$PASSOU|comec\\w+ a passar|(?:fez|fazendo|deixou)(?: \\w+){1,3} passar|sent(?:i|iu|indo|imos|iram)|sinto|fi(?:quei|cou|camos|caram|cando)|estou|esta|estava|estamos|estao)(?: (?!e\\b|que\\b)\\w+){0,2} $MAL" +
        "|\\bpasso mal desde\\b",
)

private const val NAO_CONSEGUE = "(?:nao|sem|mal|dificuldade|dificil|custando|parou|parando)"
private const val DA_BOCA = "(?:boca|lingua|gengiva|garganta|labios?)"
private const val MENOS_A_PELE = "$DA_BOCA|rosto|cara|olhos?|corpo|bracos?|maos?|pescoco"
private const val CORPO = "(?:$MENOS_A_PELE|pele)"

private const val DO_PRATO = "marmit\\w*|quentinhas?|comidas?|pizzas?|lanches?|almoco|janta|jantar|pratos?|arroz|feijao|feijoada|carnes?|frango|bifes?|peixes?|camarao|saladas?|batatas?|ovos?|macarrao|macarronada|lasanha|estrogonofe|strogonoff" +
    "|linguicas?|calabresas?|maionese|molhos?|hamburguer\\w*|hot ?dog|cachorro quente|x[ -]\\w+|pastel|pasteis|coxinhas?|salgad\\w*|churrasco|espetinhos?|sushi|temaki|bolos?|doces?|mistura|farofa|sopas?|canja|caldos?|bebidas?|sucos?|refris?" +
    "|refrigerantes?|acai|sorvetes?"
private const val COMIDA_DAQUI = "(?:$DO_PRATO|pedidos?|entrega|que (?:pedi|comi|veio|chegou|mandaram))"

const val PALAVRA_DE_DINHEIRO = "\\b(?:dinheiro|valor|grana|pix|estorn\\w*|reembols\\w*|reais|troco|cartao|pag\\w+|cobr\\w+)\\b"

/**
 * "Jantei e tava devolvendo tudo" é vômito. É dinheiro quando a frase fala dele, quando quem devolve é a casa, quando ele pede ("devolve tudo") e
 * quando a comida voltou para alguém ("devolvi tudo pro motoboy"). "Comi, tô devolvendo tudo, quero meu dinheiro" são os dois. O app usa a mesma regra para não ouvir dinheiro aqui.
 */
const val DEVOLVEU_O_QUE_COMEU = "^(?!(?!(?=.*\\b(?:com(?:i|eu|emos|eram)|almoc(?:ei|ou)|jant(?:ei|ou))\\b).*\\b(?:est\\w+|to|ta|tao|tava) devolvendo).*$PALAVRA_DE_DINHEIRO)" +
    "(?!.*\\b(?:(?:voces?|vcs?|loja|motoboy|entregador|rapaz|nao|n|nem|nunca|ninguem) (?:(?:nao|ja|ainda|so|me|nos|estou|estao|esta|estava|estavam|to|ta|tao|tava|tavam) ){0,4}|(?:me|nos) )devolv)" +
    "(?=.*\\b(?:(?<!nao )(?:com(?:i|eu|emos|eram|er)|almoc(?:ei|ou|amos|aram|ar)|jant(?:ei|ou|amos|aram))|(?:depois|desde|apos)(?: \\w+){0,2} $COMIDA_DAQUI" +
    "|(?:est\\w+|to|ta|tao|tava|tavam) devolvendo|(?:banheiro|vaso|privada|pia))\\b)" +
    ".*\\bdevolv(?:endo|i|eu|emos|eram) (?:(?:\\w+ ){0,2}(?:tudo|tudinho|td)\\b(?! (?:pro|pra|para|ao|na loja|no restaurante)\\b(?! fora))" +
    "|o que (?:eu |ele |ela )?com(?:i|eu|emos|eram)\\b|(?:\\w+ ){1,5}n[oa] (?:banheiro|vaso|privada|pia)\\b)"

/**
 * Passou mal mesmo, ainda que a frase elogie a comida: outra pessoa ("meu filho passou mal"), mais de um, ou ele com a hora dita ("passei mal de
 * madrugada", "dessa vez passei mal") ou com o que veio depois ("e não consegui trabalhar"). O exagero ("tão boa que passei mal") já foi apagado por [DERRUBA].
 */
private const val DE_TAO_BOM = "(?: (?:de|por) t(?:ao|anto|anta)\\b)"
private const val PASSOU_MESMO = "\\b(?:(?:pass?(?:ou|amos|aram)|(?:esta|estao|estamos) passando)(?: \\w+)? $MAL(?!$DE_TAO_BOM)" +
    "|(?:me[iu]s? \\w+|minhas? \\w+|el[ea]s?) fic(?:ou|aram)(?: \\w+)? $MAL(?!$DE_TAO_BOM)" +
    "|(?:depois|madrugada|noite|ontem|horas?|agora|acordei)(?:\\W+\\w+){0,4}\\W+(?:$PASSOU|fiquei)(?: \\w+)? $MAL(?!$DE_TAO_BOM)" +
    "|(?:dess[ae]|dest[ae]) vez(?:\\W+\\w+){0,3}\\W+(?:$PASSOU|fiquei)(?: \\w+)? $MAL(?!$DE_TAO_BOM)" +
    "|hoje (?:eu )?(?:$PASSOU|fiquei)(?: \\w+)? $MAL(?!$DE_TAO_BOM)" +
    "|(?:$PASSOU|fiquei)(?: \\w+)? $MAL(?!$DE_TAO_BOM)(?:(?: \\w+){0,6} ontem| e (?:nao consegui|tive|fui|fiquei|faltei|perdi))" +
    // A noite sem dormir é o que veio depois, com ou sem o "e". "Não dormi de felicidade" ainda é exagero.
    "|(?:$PASSOU|fiquei)(?: \\w+)? $MAL(?!$DE_TAO_BOM)(?:\\W+\\w+){0,3}?\\W+(?:nao|nem|sem) (?:consegui )?(?:dorm\\w+|preguei o olho)(?!(?: \\w+){0,3} (?:vontade|ansiedade|felicidade|alegria|pensando|saudades?|fome))" +
    "|(?:$PASSOU|fiquei)(?: \\w+)? $MAL(?!$DE_TAO_BOM)(?: \\w+){0,3} (?:noite|madrugada|tarde (?:toda|inteira)|dia (?:todo|inteiro)|depois|ontem|horas)\\b)"

/** Conta sempre: na espera e fora dela, em qualquer passo, com ou sem compra junto. */
private val GRAVE = Regex(
    "\\b(?:" +
        // respirar
        "$NAO_CONSEGUE(?: \\w+){0,4} (?:respir|engolir)\\w*|respir\\w*(?: \\w+){0,2} (?:mal|ruim|dificil|pesad\\w|curt\\w)|(?:sem|falta(?: de)?|faltando|faltou)(?: o)? (?:ar|folego)|sufoc\\w*|asfixi\\w*|glote" +
        "|garganta(?: \\w+){0,3} (?:fech|apert|trav|inch)\\w*|(?:fech|apert|trav)\\w*(?: \\w+){0,2} garganta" +
        // reação
        "|formig(?:ando|amento|ou)|coc(?:ando|eira|ar)|urticaria|anafil\\w*|(?:reac\\w+|crise|choque|ataque) alergic\\w*|(?:tive|teve|deu|dando|tendo) (?:uma )?reacao|inch(?:ou|a|ei|ando|aram|aco|ad[oa]s?)|empol(?:ad[oa]s?|ou|ei|ando)" +
        "|(?:bolinh|bolh|manch|plac|caroc|verg|pint)\\w*(?: \\w+){0,2} (?:vermelh\\w*|$CORPO)|(?:$MENOS_A_PELE|minha pele|pele del[ea])(?: \\w+){0,3} (?:de|com) (?:bolinha|bolha|mancha|caroco|pinta|verga?o)e?s?\\b|$CORPO(?: \\w+)? (?:vermelh|rox|dorment)\\w*|(?:fiquei|ficou|estou|esta) tod[oa] (?:vermelh|rox)\\w*" +
        // apagou, socorro
        "|desmai\\w*|desacordad[oa]|inconsciente|convuls\\w*|nao(?: \\w+){0,2} acord(?:a|ou|ando|ar)(?! cedo)|ambulancia|samu|internad[oa]s?|internou|internaram" +
        "|(?:vista|visao)(?: \\w+){0,2} (?:escur|turv|embac)\\w*|vendo tudo(?: \\w+)? (?:escur|pret|rod|girand|dobrad)\\w*|pressao(?: \\w+)? (?:caiu|baixou|subiu|despenc\\w*)|dor\\w*(?: \\w+){0,2} peito|coracao(?: \\w+){0,2} (?:dispar|aceler)\\w*|palpitacao|suando frio" +
        // o estômago devolveu, ou a comida fez mal
        "|[vg][ou]mit\\w*|(?:bot|coloc|pond|pus)\\w*(?: \\w+){0,4} (?:pra|para) fora|intoxic\\w*|envenen\\w*|salmonel\\w*|infecc\\w*|(?:fez|fizeram|fazendo)(?: \\w+){0,2} $MAL|(?:caiu|cairam|deixou|deixaram)(?: \\w+){0,2} $MAL" +
        "|nao(?: \\w+){0,2} (?:caiu|cairam|sinto|senti|sentindo|passando|passei|fiquei)(?: \\w+){0,2} bem|nao estou (?:nada |muito )?bem" +
        // engasgou, engoliu, se cortou
        "|engasg\\w*|engol\\w*(?: \\w+){0,4} (?:vidr|oss|preg|cac|metal|metais|aram|plastic|pedr|gramp|paraf|espinh|palit|agulh|dent)\\w*|(?:pres|parad|agarrad|atravessad|entalad|entalou|entalei)\\w*(?: \\w+){0,3} garganta" +
        "|(?:quebr|lasc|trinc|perdi|perdeu|part|arranc)\\w*(?: \\w+){0,2} dentes?(?! de alho)|dentes?(?: \\w+){0,2} (?:quebr|lasc|trinc|part|caiu)\\w*|(?:cortei|cortou|cortando|machuq?u?c?\\w*|feri|feriu|furei|furou|rasg\\w+|queimei|queimou)(?: \\w+){0,2} $DA_BOCA" +
        "|machuquei|se machucou" +
        "|(?:cusp|tossi|evacu|cag|coco|fezes|boca|nariz|dor)\\w*(?: \\w+){0,4} sangue|sangue(?: \\w+){0,3} $CORPO|$DA_BOCA(?: \\w+){0,2} sangr\\w*" +
        ")\\b|$PASSOU_MESMO|$DEVOLVEU_O_QUE_COMEU",
)

private const val ORGAO = "(?:barriga|estomago|intestin\\w*|bucho)"
private const val QUEIXA_DO_ORGAO = "(?:do[ie]\\w*|dor\\w*|colicas?|solt[oa]|ruim|mal|embrulh\\w+|revir\\w+|queim\\w+|estufad[oa]|inchad[oa])"

/** O que é leve. Barriga e estômago só com a queixa junto: "minha barriga tá roncando" é fome. */
private const val NOME_LEVE = "(?:enjo\\w*|nause\\w*|ansia|tontur\\w*|tonteir\\w*|(?:estou|estamos|esta|estao|fiquei|ficou|ficamos)(?: \\w+){0,2} tont\\w*|vertigem|febr\\w*|diarr?ei?\\w*|caganeira|piriri|desarranjo|soltura|colicas?|azia|mal[ -]?estar" +
    "|desidrat\\w*|doentes?|calafrios?|de cama|me derrubou|$QUEIXA_DO_ORGAO(?: \\w+){0,3} $ORGAO|$ORGAO(?: \\w+){0,3} $QUEIXA_DO_ORGAO|revir(?:ou|ando) tudo|(?:nao|nem|vivo|direto|noite|madrugada)(?: \\w+){0,6} banheiro|banheiro direto" +
    "|(?:estou|estamos|fiquei|ficamos|sentindo|sinto|senti)(?: \\w+)? (?:ruim|pessim[oa]|frac[oa]|mole))"
private val LEVE = Regex("\\b$NOME_LEVE\\b")

/** Na espera basta citar. */
private val CITA_O_ORGAO = Regex("\\b$ORGAO\\b")

/** Pede comida na mesma mensagem: "tô enjoada, sem cebola" é de quem quer comida leve. "Quero falar com alguém" não é. */
private val PEDE_COMIDA = Regex(
    "\\b(?:(?:quer\\w*|vou querer)(?! (?:falar|saber|reclamar|cancelar|meu dinheiro|ajuda))|mand(?:a|ar|e|em)|me ve|traz|traga|faz|fazem|tem|teria|vend\\w+|sem(?! parar)|pouc[oa]|leves?|levinh[oa]s?|fraquinh[oa]|canjas?|sop\\w+|caldos?|opc\\w+|cardapio|pedir|anota|separa|evit\\w+|\\d+ marmitas?)\\b",
)

private const val FORTE = "(?:fort\\w*|muita|sem parar|nao (?:para|paro|passa|melhor\\w+)|sangue|morrendo|insuportavel|horrivel|piorando|(?:39|40) graus|desde (?:ontem|anteontem|cedo|hoje|a noite|as \\d+|de (?:manha|madrugada|noite))" +
    "|(?:noite|dia|madrugada) (?:tod[oa]|inteir[oa])|passei a (?:noite|madrugada)|todo mundo|todos|os dois|as duas|nos dois|a familia)"

/** O leve que é sério: forte, sem parar, em mais de um, ou com a comida daqui de culpada. */
private val LEVE_SERIO = Regex(
    "\\b$FORTE(?:\\W+\\w+){0,4}\\W+(?:$NOME_LEVE|$ORGAO)\\b|\\b(?:$NOME_LEVE|$ORGAO)(?:\\W+\\w+){0,4}\\W+$FORTE\\b|\\b$NOME_LEVE(?: \\w+){0,3} com(?: \\w+){0,2} $COMIDA_DAQUI\\b",
)
private val COMIDA_CULPADA = Regex(
    "(?<!nao )\\b(?:comi|comemos|comeu|comeram|almocei|jantei|recebi|recebemos)\\b|\\b[ao]s? (?:de|da|do) (?:ontem|anteontem|segunda|terca|quarta|quinta|sexta|sabado|domingo)\\b" +
        "|\\b(?:desde|depois|apos|causa|conta|culpa|foi|problema)(?: \\w+){0,3} $COMIDA_DAQUI\\b|\\b$COMIDA_DAQUI(?: \\w+){0,4} (?:deu|deram|deixou|deixaram|causou|fez|fizeram|derrubou|estragad[oa]|azed[oa]|podres?|vencid[oa]|cru[oa]?)\\b" +
        "|\\bdai\\b|\\bpasso ai\\b|\\bdepois de comer\\b|\\b(?:cancel|devolv|reembols|estorn)\\w*",
)

private const val SOCORRO = "(?:hospital|internacao|upa|uti|ps|posto de saude|pronto[ -]?socorro|emergencia|soro)"
private val LUGAR = Regex("\\b$SOCORRO\\b")

/** Quem está lá, foi ou levou alguém. "É na UPA da vila" e "vou estar na UPA" são endereço, e quem vai visitar não passou mal. */
private val FOI_PARA_LA = Regex(
    "\\b(?:fui|foi|fomos|foram|indo|vou(?! estar)|vamos|levei|levou|levamos|levaram|levando|corri|corremos|parei|parou|parar|acabei|vim|viemos|sai|saiu|saindo|estou|esta|estamos|estava|estao|tomando|tomei|tomou)(?: \\w+){0,5} $SOCORRO\\b" +
        "|\\b$SOCORRO\\b(?:\\W+\\w+){0,3}\\W+(?:causa|culpa|depois|com)(?: \\w+){0,3} $COMIDA_DAQUI\\b",
)
private val ENTREGA_LA = Regex("(?<!taxa de )(?<!taxa da )\\b(?:entreg(?:a|ar|am|ue|uem)|deix(?:a|ar|e|em)|trabalh\\w+|plantao|recepcao|portaria|quarto|leito|visitar|buscar|cuidar|acompanhar|ficar com)\\b")

/**
 * "Tô no hospital, quero uma marmita": compra de quem trabalha ou acompanha alguém lá. Só vale se a frase inteira é o lugar, a compra e cortesia: "a comida",
 * "desde ontem", "com meu filho" ou qualquer outra palavra pode ser de quem passou mal, e na dúvida ele lê o 192.
 */
private val ESTOU_LA = Regex("\\b(?:estou|estamos)(?: (?:aqui|agora|ainda|ja))* (?:no|na|num|numa|em)(?: uma?)? (?:hospital|upa|ps|posto de saude|pronto[ -]?socorro|emergencia)\\b")
private val COMPRA_DE_LA = Regex(
    "\\b(?:quero|queria|gostaria de|vou querer|mand(?:a|ar|e|em)|me ve|ve pra mim)(?: (?:pedir|comprar|mais|uma?|o|os|as|a|\\d+|dois|duas|tres)\\b)* (?:(?:$DO_PRATO)(?: (?:de|com|sem) (?!volta\\b|meu\\b|minha\\b)\\w+)*|cardapio|menu)\\b" +
        "|\\b(?:(?:quero|queria|vou|gostaria de) )?(?:fazer|faz) (?:um |outro )?pedido\\b",
)
private val JUNTO_DA_COMPRA = "oi ola opa bom boa dia tarde noite moca moco gente por favor pf pfv eu aqui agora hoje e ai entao obrigada obrigado estou com muita fome trabalhando".split(' ').toSet()
private fun soCompraDeLa(limpo: String): Boolean = ESTOU_LA.containsMatchIn(limpo) && COMPRA_DE_LA.containsMatchIn(limpo) &&
    PALAVRA.findAll(COMPRA_DE_LA.replace(ESTOU_LA.replace(limpo, " "), " ")).all { it.value in JUNTO_DA_COMPRA }

private fun grave(limpo: String): Boolean = GRAVE.containsMatchIn(limpo) || limpo.split(FRASE).any { PASSOU_MAL.containsMatchIn(it) && !ELOGIO.containsMatchIn(it) }

/**
 * Quem escreveu [texto] passou mal ou se machucou? Só o texto entra, com ou sem acento. O leve junto de um pedido de comida não conta, para não
 * parar a compra de quem quer comida leve, e hospital só conta quando não é o lugar da entrega. Com a conversa já esperando a casa, use [passouMalNaEspera].
 */
fun passouMal(texto: String): Boolean {
    val limpo = DERRUBA.replace(dito(texto), " ")
    if (grave(limpo) || (FOI_PARA_LA.containsMatchIn(limpo) && !ENTREGA_LA.containsMatchIn(limpo) && !soCompraDeLa(limpo)) || LEVE_SERIO.containsMatchIn(limpo)) return true
    val leve = LEVE.containsMatchIn(limpo)
    return (leve && !PEDE_COMIDA.containsMatchIn(limpo)) || ((leve || CITA_O_ORGAO.containsMatchIn(limpo)) && COMIDA_CULPADA.containsMatchIn(limpo))
}

/** Basta a palavra do corpo: serve quando a casa já foi chamada, e o engano custa um toque ou uma linha a mais. */
fun citaOCorpo(texto: String): Boolean = DERRUBA.replace(dito(texto), " ").let { grave(it) || LEVE.containsMatchIn(it) || CITA_O_ORGAO.containsMatchIn(it) }

private const val FALA_BEM_DELA = "(?:ronc\\w*|vazi[oa]|chei[oa]|colad[oa]|agradec\\w*|feliz|content\\w*|satisfeit\\w*)"
/** O elogio ou a fome colados à barriga: "minha barriga já tá roncando", "de barriga vazia". Entre os dois só cabe palavra que não diz nada. */
private val BARRIGA_ELOGIADA = Regex("\\b$ORGAO (?:(?:esta|estou|estava|ja|aqui|ficou|muito|toda|todo|ate|hoje|agora|so|te|lhe|dele|dela|de novo) ){0,3}$FALA_BEM_DELA\\b|\\b$FALA_BEM_DELA (?:(?:a|o|de|minha|meu) )*$ORGAO\\b")
/** Qualquer coisa que possa ser mal devolve o 192, mesmo no meio de um elogio. Na dúvida, ele sai. */
private val PODE_SER_MAL = Regex(
    "\\b(?:mas|porem|so que|nao|nem|nunca|nada|ninguem|sem|mal|pior\\w*|ruim|ruins|dor\\w*|doi|doe\\w*|estranh\\w*|esquisit\\w*|pesad\\w*|dur[oa]|trav\\w*|embrulh\\w*|revir\\w*|vir(?:ou|ando|ada)|remex\\w*|mexid\\w*|queim\\w*|ard\\w*|inch\\w*|estuf\\w*" +
        "|gas|gases|sofr\\w*|reclam\\w*|banheiro|remedios?|medic\\w*|hospital|desde|depois|ontem|dias?|semanas?|noite toda|ate agora|preocup\\w*|socorro|ajuda|parou|para|parar|aguent\\w*|cuidado)\\b",
)

/** "Minha barriga tá roncando", "meu estômago agradece": cita o corpo só com fome ou elogio colado nele, e nada na frase parece mal. */
fun barrigaDeQuemGostou(texto: String): Boolean {
    val limpo = DERRUBA.replace(dito(texto), " ")
    return !grave(limpo) && !LEVE.containsMatchIn(limpo) && !PODE_SER_MAL.containsMatchIn(limpo) && CITA_O_ORGAO.containsMatchIn(limpo) &&
        !CITA_O_ORGAO.containsMatchIn(BARRIGA_ELOGIADA.replace(limpo, " "))
}

/** A mesma pergunta de [passouMal] para quem já espera a casa. */
fun passouMalNaEspera(texto: String): Boolean = citaOCorpo(texto) || LUGAR.containsMatchIn(DERRUBA.replace(dito(texto), " "))

/** Diz o que a comida faz nele sempre: "fica", "me dá", "se comer". */
private val DE_COSTUME = Regex(
    "\\b(?:fic[ao]m?|(?:me|nos|lhe) (?:faz|fazem|deixam?|mata)|da|dao|causam?|fecham?|inch[ao]m?|empol[ao]m?|vomit[ao]m?|pass[ao]m?|ataca|morre|morro|tenho|sou|(?:tem|e) (?:\\w+ )?(?:alergi\\w*|intoleran\\w*|celiac\\w*|choque|reacao|crise)|sempre|tod[oa]s? vez(?:es)?|(?:se|quando|que)(?: (?:eu|ele|ela))? (?:comer|come|como|tiver)|vou parar|vai parar)\\b",
)
/** Aconteceu, ou está acontecendo: o verbo no passado, "tá fechando", "tô com", "agora", "depois de". O médico que proibiu não é o mal. */
private val ACONTECEU = Regex(
    "\\b(?!(?:vou|sou|dou|ou|meu|seu|teu|eu|sei|proibiu|mandou|falou|disse|pediu|avisou|cortou|tirou|descobriu|nasceu)\\b)\\w*(?:ou|ei|eu|iu|aram|eram|iram)\\b" +
        "|\\b(?:comi|bebi|senti|foi|fui|fez|fizeram|tive|veio|vieram|estive|sai|saiu)\\b|\\b(?!(?:quando|mando|segundo)\\b)\\w+(?:ando|endo|indo)\\b" +
        "|\\b(?:estou|esta|estamos|estao|estava|estavam|agora|ontem|anteontem|depois|apos|desde|socorro|urgente|ajuda|ambulancia|samu)\\b",
)
private val SE_COMER = Regex("\\b(?:se|quando|sempre que)(?: (?:eu|ele|ela))? (?:comer|come|como|tiver)\\b")

/**
 * Alergia contada como costume, com a comida citada: "fica empolado com amendoim", "minha garganta fecha se comer". A casa é chamada do mesmo
 * jeito que em [passouMal]; só não é caso de mandar ligar para o SAMU. Na dúvida diz que não.
 */
fun contaOCostume(texto: String): Boolean {
    val limpo = dito(texto); val seComer = SE_COMER.containsMatchIn(limpo)
    return (citaAlimento(limpo) || seComer) && DE_COSTUME.containsMatchIn(limpo) && !ACONTECEU.containsMatchIn(limpo) &&
        // "Camarão me ataca, não consigo respirar" é agora. "Se comer camarão não consigo respirar" é sempre.
        (seComer || "nao consig" !in limpo)
}

private val AZIA_DE_COSTUME = Regex("\\b(?:(?:que|porque|pois) )?(?:(?:me|nos|lhe) )?(?:da|dao|causam?) (?:muita |uma )?azia\\b(?: (?:em mim|(?:no|na) (?:meu|minha) \\w+))?")
private val TIRA_DO_PRATO = Regex("\\b(?:sem|(?:re)?tir(?:a|ar|e|em)|nao (?:coloc|pon|bot|mand)\\w*)\\b")

/** "Tira a cebola que me dá azia": recado para a cozinha, e não alergia. Se aconteceu, ou se há outro mal na frase, não vale. */
fun tiraPorAzia(texto: String): Boolean {
    val limpo = dito(texto); val resto = AZIA_DE_COSTUME.replace(limpo, " ")
    return resto != limpo && TIRA_DO_PRATO.containsMatchIn(resto) && !ACONTECEU.containsMatchIn(resto) && !passouMal(resto) && !passouMalNaEspera(resto)
}

/** O mal do corpo contado como costume: "ovo me dá bolinhas na pele". É alergia dita de outro jeito, e a cozinha precisa ler. */
fun reageSempre(texto: String): Boolean = contaOCostume(texto) && passouMal(texto)
