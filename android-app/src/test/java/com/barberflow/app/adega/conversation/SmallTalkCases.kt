package com.barberflow.app.adega.conversation

/*
 * Frases de cliente, escritas ANTES da correção de 30/12/2026, com a resposta certa. Só dados: os outros apps copiam o arquivo.
 * Conversa curta sozinha nunca é produto, nome, endereço nem confirmação.
 */
internal object SmallTalkCases {
    /** Cumprimento sozinho: o robô cumprimenta e mostra onde a conversa está. */
    val GREETINGS = listOf(
        "opa", "Opa!", "OPA", "opaa", "opaaaa", "oopa", "opa opa", "opa 👋", "ôpa",
        "e aí", "e ai", "E aí?", "eai", "eaí", "eae", "e ae", "iae", "iaê", "eaiii", "e aíííí", "e aí blz", "e aí, beleza?",
        "oi", "Oi!", "oii", "oiiii", "oie", "oiee", "oi oi", "oi 😀", "👋", "olá", "ola", "Olá!!", "olaaa", "oi tudo bem?",
        "olá, tudo bem?", "oi, td bem?", "opa, tudo certo?", "tudo bem?", "tudo bem", "td bem?", "tudo bom?", "td bom", "tudo joia?",
        "tudo certo?", "tudo tranquilo?", "tudo bem com você?", "tudo bem com vc?", "blz?", "blz", "beleza?", "bão?", "tudo bão?",
        "bom dia", "Bom dia!", "bom diaaa", "bom dia 🌞", "boa tarde", "boa noite", "BOA NOITE", "boa noite 🍻", "boa noiteee",
        "boa tarde, tudo bem?", "bom dia amigo", "boa noite chefe", "boa noite pessoal", "oi moça", "oi amigo", "oi gente",
        "fala chefe", "fala, chefe!", "fala aí", "fala ai", "fala mano", "fala parceiro", "fala meu amigo", "fala irmão", "fala tu",
        "salve", "salveee", "salve salve", "salve mano", "salve, chefe", "coé", "alô", "alooo", "hey", "hello",
        "opa, boa noite, tudo bem?", "e aí chefe, tranquilo?", "como vai?", "como você está?", "opa bom dia", "oi boa noite",
    )

    /** "Tem alguém aí?": mesma resposta do cumprimento. */
    val PRESENCE = listOf(
        "tá aí?", "ta ai", "ta aí?", "tem alguém aí?", "tem alguem ai", "alguém aí?", "alguem ai", "oi, tem alguém aí?",
        "você tá aí?", "vc ta ai?", "tá on?", "opa, ta ai?",
    )

    val THANKS = listOf(
        "valeu", "valeu!", "valeuuu", "vlw", "vlww", "obrigado", "Obrigada!", "obrigadooo", "brigado", "obg", "muito obrigado",
        "obrigado 🙏", "valeu mano", "valeu, obrigado", "obrigado viu", "obrigada, boa noite", "tmj", "blz, valeu", "agradeço",
    )

    val GOODBYES = listOf("tchau", "tchau!", "tchauu", "até mais", "até logo", "falou", "flw", "valeu, falou", "tchau, boa noite", "até amanhã")

    /** Cumprimento junto com pedido: a resposta é a mesma do texto da direita. */
    val WITH_ORDER = listOf(
        "opa, tem skol?" to "tem skol?", "opa skol" to "skol", "e aí, me vê 2 brahma" to "me vê 2 brahma", "e ai tem skol" to "tem skol",
        "eai tem carvão" to "tem carvão", "oi quero uma heineken" to "quero uma heineken", "oii, coca cola" to "coca cola",
        "bom dia, tem gelo?" to "tem gelo?", "boa noite chefe, tem cerveja?" to "tem cerveja?", "fala chefe, skol" to "skol",
        "fala aí, tem red label?" to "tem red label?", "salve, coca cola" to "coca cola", "salve mano me ve uma brahma" to "me ve uma brahma",
        "opa, tudo bem? tem skol?" to "tem skol?", "tudo bem? quero skol" to "quero skol", "oi amigo, cerveja" to "cerveja",
        "skol, bom dia" to "skol", "brahma por favor, obrigado" to "brahma por favor", "heineken, valeu" to "heineken",
        "opaa tem agua tonica" to "tem agua tonica", "boa noite\nskol" to "skol", "blz? tem stella" to "tem stella",
        "olá! gostaria de uma budweiser" to "gostaria de uma budweiser", "e aí beleza, tem original?" to "tem original?",
        "tem alguém aí? quero brahma" to "quero brahma", "alô, carvão" to "carvão", "opa stela artois" to "stela artois",
        "oi, cerveja sem álcool" to "cerveja sem álcool",
    )

    /** NÃO são cumprimento: a resposta tem de continuar igual à de antes da correção. */
    val NOT_SMALL_TALK = listOf(
        "skol", "brahma", "sol", "coca", "original", "stella", "cerveja", "gelo", "carvão", "51", "1", "2", "0", "3", "99", "voltar", "menu",
        "sim", "não", "ok", "certo", "pode", "👍", "beleza", "confirmo", "pix", "dinheiro", "cartão", "centro", "oito", "oitenta", "opala",
        "olavo", "aipim", "salvador", "salgado", "falafel", "valeu a pena", "boa sorte", "bom bril", "dia dos pais", "noite",
        "quanto custa a entrega", "cadê meu pedido", "tem?", "tem gelada?", "quero uma lata", "fala com a loja", "atendente", "falar com a loja",
        "opa, 1", "oi 2", "tirar", "tira uma cerveja", "tudo", "quero tudo", "tudo gelado", "nada", "pode ser", "?", "...", "",
        "e a skol", "e o gelo", "vai demorar?", "tá caro", "ta errado", "alguém entrega aqui?",
    )

    /** Endereços com palavra de cumprimento: continuam inteiros. */
    val ADDRESSES = listOf(
        "Rua Boa Noite, 120", "Rua Bom Dia 45 casa 2", "Rua da Boa Vista 10", "Av. Salve Rainha, 300", "Travessa Olá 15",
        "boa noite, rua das flores 120", "Rua das Flores 120, obrigado",
    )

    /** Nome de gente que começa parecido: continua sendo nome. */
    val PEOPLE = listOf("Olavo", "Salvador", "Eloá", "Oilton", "Falcão", "Salvelina", "Bento", "Tainá", "Aloísio", "Valéria", "Blza Maria")

    /** Produto com nome de cumprimento, e o que o cliente escreve. Quem está no cadastro ganha. */
    val PRODUCTS_LIKE_GREETINGS = listOf(
        "Opa Bier" to "opa", "Opa Bier" to "opa bier", "Cerveja Salve" to "salve", "Café Bom Dia" to "bom dia", "Boa" to "boa",
        "Oi Energético" to "oi", "Chopp Valeu" to "valeu", "Opa Bier" to "e aí, tem opa bier?", "Cerveja Salve" to "opa, uma salve",
    )
}
