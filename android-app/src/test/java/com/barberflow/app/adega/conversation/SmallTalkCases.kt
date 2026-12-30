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
    val PEOPLE = listOf("Brígida", "Brígido", "Olavo", "Salvador", "Eloá", "Oilton", "Falcão", "Salvelina", "Bento", "Tainá", "Aloísio", "Valéria", "Blza Maria")

    /** Produto com nome de cumprimento, e o que o cliente escreve. Quem está no cadastro ganha. */
    val PRODUCTS_LIKE_GREETINGS = listOf(
        "Opa Bier" to "opa", "Opa Bier" to "opa bier", "Cerveja Salve" to "salve", "Café Bom Dia" to "bom dia", "Boa" to "boa",
        "Oi Energético" to "oi", "Chopp Valeu" to "valeu", "Opa Bier" to "e aí, tem opa bier?", "Cerveja Salve" to "opa, uma salve",
    )

/** Escritas por outra pessoa, sem ver a lista de cima: em 30/12 a primeira versão da correção só reconhecia 39 destas 85. */
    val BLIND_GREETINGS = listOf(
        "oi", "oiiiii", "oie td bem?", "olá", "olaa boa noite", "bom dia", "bdia", "b diaa ☀️", "bom diaaa td certo?", "boa tarde",
        "btarde pessoal", "boa tade", "boa noite", "bnoite", "b noitee 🌙", "boa noiteee galera", "boa noit", "boa madruga", "eae",
        "eai blz?", "e ai mano suave?", "opa", "opaaa td joia?", "salve", "salve parça 🍻", "salvee meu rei", "fala chefe", "fala ai irmao",
        "fala cmg patrão", "fala meu consagrado", "coe cria", "coé mano blz?", "fala tu", "qual foi menor", "opa bão?", "bão demais sô?",
        "uai boa noite", "bah tchê boa noite", "buenas gurizada", "eai piá firmeza?", "oxe eai pivete", "colé pai", "fala boy td certo?",
        "oi mah", "salve quebrada", "eai truta", "suave?", "tudo bem por aí?", "oi gente 👋", "olá pessoal 😊", "tem alguem ai?",
        "alguém aí??", "alguem on?", "oii tem alguem on?", "alô?", "aloooo alguem ai", "boa noite, tem alguém disponível?",
        "ei, tem gente aí?", "oi vcs tao ai?", "opa alguem pra atender?",
    )
    val BLIND_THANKS = listOf(
        "obg", "obgd", "obrigado", "obrigadaaa 🥰", "muito obrigado meu amigo", "brigadao chefia", "brigaduuu 🙏", "vlw", "vlw demais",
        "valeu mano 🤜🤛", "valeuu tmj", "tmj parça", "tamo junto irmão", "deus abençoe 🙏", "gratidão", "agradecido meu rei", "tchau",
        "xauuu 👋", "flw", "falou cria", "até mais", "ate a proxima abraco", "fica com deus, bom trabalho", "bah valeu tchê",
        "obg viu sô, bjs 😘",
    )
    val BLIND_OTHERS = listOf(
        "Rua Boa Vista, 240", "Av Bom Jesus 88 apto 3", "Rua Olavo Bilac, 77", "Rua Oiapoque 312 casa 2", "Condominio Vale Verde bloco B",
        "Travessa das Graças, 15", "Estrada do Bom Retiro, 1020", "Bairro Boa Viagem, rua 4 n 90", "Olavo Pereira", "Eloisa Mendes",
        "Salvador Lima", "Moises Ferreira", "Valeria Costa", "Graça Oliveira", "Tarcisio Bomfim", "Noemia Dias", "Antarctica Boa",
        "Boa 600ml", "Vinho Sangue de Boi", "Cachaça Vale Verde", "Cerveja Bohemia", "Skol Beats", "Heineken long neck", "Corote de limão",
        "quanto ta o fardo de heineken?", "ate q horas vcs entregam a noite?", "ta bem gelada msm?", "vcs abrem de dia tbm?",
        "entrega no bairro boa esperança?", "qual a taxa de entrega?", "aceita pix ou so cartao?", "o motoboy ja saiu?", "sim", "ss", "não",
        "nn, so isso msm", "tudo certo, pode mandar", "ta bom entao", "blz, vou querer no pix", "pode deixar na portaria",
    )

    /** Segunda lista às cegas, de cliente comum: 83 de 100 reconhecidas antes de serem usadas aqui. */
    val BLIND_GREETINGS_2 = listOf(
        "Oi", "Olá", "Bom dia", "Boa tarde", "Boa noite", "Ola", "Oii", "Oie", "Opa", "Oi tudo bem?", "Boa noite tudo bem?",
        "Bom dia tudo bem?", "Boa tarde tudo bem?", "Oi, tudo bom?", "Olá, boa noite", "Olá, boa tarde", "Olá, bom dia", "Oi boa noite",
        "Oi boa tarde", "Oi bom dia", "Tudo bem?", "Oi td bem", "Td bem?", "Oiii", "E aí", "Eai", "Blz?", "Beleza?", "Opa tudo bem?",
        "Opa boa noite", "Fala aí", "Salve", "Alô", "Tem alguém aí?", "Alguém atendendo?", "Oi, estão atendendo?",
        "Boa noite, tá atendendo?", "Ta atendendo?", "Oi, vcs tao atendendo?", "Oi, pode me atender?", "Olá, alguém disponível?",
        "Tem alguem ai", "Oi, tem alguém aí?", "Bom dia! Tudo joia?", "Boa tarde, td certo?", "Boa noite pessoal", "Oi pessoal", "Oi gente",
        "Oi moça", "Oi amigo", "Bom dia meu amigo", "Boa tarde querida", "Fala meu patrão", "Opa, bão?", "Bom dia, tudo bão?",
        "E aí sô, tá bão?", "Opa, firmeza?", "E aí mano, suave?", "Fala meu consagrado", "Oi meu rei, tudo bem?", "Bom dia meu querido",
        "Boa tarde, com licença", "Ei, tá por aí?", "Alo alguem ai", "Ta on?", "Bn dia", "Bon dia", "Boa tade", "Boa notie", "Oii td bm?",
    )
    val BLIND_THANKS_2 = listOf(
        "Obrigado", "Obrigada", "Obg", "Valeu", "Vlw", "Muito obrigado", "Muito obrigada", "Obgd", "Obgda", "Deus abençoe", "Fica com Deus",
        "Tchau", "Até mais", "Obrigado pela atenção", "Obrigada pelo atendimento", "Valeu mesmo", "Obrigadão", "Agradeço",
        "Obrigado, bom trabalho", "Obrigado viu", "Deus te abencoe", "Fiquem com Deus", "Até logo", "Flw vlw", "Brigado",
        "Brigada viu, fica com Deus", "Mto obg", "Obrgado", "Vlw mano, tmj", "Deus lhe abençoe, boas vendas",
    )
    val BLIND_OTHERS_2 = listOf(
        "Sim", "Não", "Ok", "Tá bom", "Pode", "Pode ser", "Não precisa", "Ta bom, pode mandar", "Beleza, manda sim",
        "Tudo bem, pode trazer", "Tudo certo, pode vir", "De boa, eu espero", "Quanto ta a coca 2L?", "Tá aberto ainda?",
        "Quanto é a taxa de entrega?", "Que horas fecha hoje?", "Demora muito pra entregar?", "Qual o valor do fardo de skol?",
        "Qual o horario de funcionamento?", "Até que horas entrega à noite?", "Vcs entregam de tarde?", "Vocês atendem no bairro São José?",
        "Faz entrega de dia?", "Cade meu pedido?", "A cerveja veio quente", "Pedido veio errado", "Veio faltando uma coca",
        "Me deram o troco errado", "Ficou muito tarde já", "Nao ta bom esse atendimento", "Demorou a noite inteira",
        "Não tá nada bem isso aqui", "Antarctica Boa", "Guaraná Jesus", "Café Bom Dia", "Suco do Bem", "Água Bonafont", "Água Lindóia",
        "Cerveja Proibida", "Vinho Sangue de Boi", "Cachaça 51 Boa Ideia", "Bairro Boa Vista", "Rua Bom Jesus 145", "Bairro Bom Sucesso",
        "Rua Boa Esperanca 82", "Av Bom Pastor 310", "Rua da Paz 210", "Rua das Graças 44", "Rua Olavo Bilac 90", "Rua Oiapoque 18",
        "Rua Madre de Deus 55", "Maria das Graças", "João de Deus", "Beto Dias", "Manoel Costa", "Moisés Santos", "Eloisa Oliveira",
        "Olavo Silva", "Aloísio Pereira", "Zé da Paz",
    )
    val BLIND_GREETINGS_3 = listOf(
        "Boa noite", "Oi", "Olá", "Oi, boa noite", "Boa noite, tudo bem?", "Opa", "Boa tarde", "Ola", "Boa noite, tudo bom?",
        "Oi boa noite tudo bem", "Opa, boa noite", "Boa noite, estão atendendo?", "Tem alguém aí?", "Olá, boa noite", "E aí", "Tudo bem?",
        "Oii", "Boa noite pessoal", "Oi, tem alguem ai?", "Boa noit", "Alô", "Bom dia", "Boa noite amigo", "Opa, tudo bem?", "Oi, td bem?",
        "Boa noite, tá atendendo?", "Fala amigo", "E ai, beleza?", "Oi gente", "Boa tarde, tudo bom?", "Alguém atendendo?", "Boa noitee",
        "Olá, tudo bem?", "Oie", "Boa noite, vcs tão atendendo?", "Salve", "Fala chefe", "Opa beleza", "Oi moço", "Oi moça",
        "Boa noite meu amigo", "Alô, tem gente aí?", "Td bem?", "Boa noite, alguem no zap?", "Oi, alguém por aí?", "Boaa noite", "Eai",
        "Fala patrão", "Boa noite, atendendo ainda?", "Bão?", "Buenas", "Opa, bão demais?", "Oi, ta on?", "Boa noite campeão",
        "Alguem ai??", "Fala meu querido", "Olaa, boa noite", "Boa noite, tem alguem atendeno?", "Ei", "Ô de casa",
        "Opa meu rei, boa noite", "Buenas noite, tudo certo?", "Oxe, tem alguém aí?", "Coé, boa noite", "Fala cumpade, tá atendendo?",
        "Boa noite mana, tudo bem?", "E aí mah, tão atendendo?", "Uai, boa noite pessoal", "Alôô, alguém disponível?",
        "Boa noite parceiro, tá por aí?",
    )
    val BLIND_THANKS_3 = listOf(
        "Obrigado", "Obrigada", "Valeu", "Muito obrigado", "Obg", "Deus abençoe", "Muito obrigada", "Vlw", "Brigado", "Obrigado, boa noite",
        "Fica com Deus", "Valeu meu amigo", "Obrigada, Deus abençoe", "Tchau", "Obgd", "Brigadão", "Mto obrigado", "Bom trabalho aí",
        "Obrigda", "Até a próxima", "Deus abencoe vcs", "Obgda, fica com Deus", "Falou, valeu", "Obrigada viu", "Gratidão",
        "Deus lhe pague", "Vlww chefe", "Fiquem com Deus, bom trabalho", "Agradecido, até mais", "Brigado meu rei, bom descanso",
    )
    val BLIND_OTHERS_3 = listOf(
        "Sim", "Não", "Pode", "Pode sim", "Tá bom, pode mandar", "Quanto ta a entrega?", "Que horas vcs fecham?", "Coca Cola",
        "Beleza, pode ser", "Tudo bem, eu espero", "Demora muito pra entregar?", "Aceita pix na entrega?", "Antarctica Boa",
        "O motoboy ja saiu dai?", "Quanto tá a caixa da Boa?", "Tá quanto o fardo de Heineken?", "Até que horas tem entrega?",
        "Hoje vai até meia noite?", "Nao, melhor nao", "Show, pode fechar", "Bom, então manda essa mesmo", "A Boa mesmo",
        "Rua Boa Vista, 420", "Maria das Graças", "A cerveja veio quente, amigo", "Meu Deus, faz uma hora e nada do pedido",
        "Vocês entregam no bairro Boa Vista?", "De tarde vocês entregam também?", "Qnto fica a taxa pro Bom Retiro?",
        "Bairro Bom Retiro, ap 12", "Av. Bom Jesus, 118", "João de Deus", "Dona Graça", "Guaraná Jesus", "Suco Del Valle", "Vinho Pérgola",
        "Pelo amor de Deus, cadê o motoboy?", "Mandaram a cerveja errada, chefe", "Veio faltando duas latas no fardo",
        "Rua das Graças, 305", "Rua João de Deus, 214", "Bairro Boa Viagem, bloco C", "Rua da Paz, 73", "Olavo", "Moisés", "Aloísio",
        "Zé Beleza", "Cerveja Polar", "Cachaça Boazinha", "Vinho Sangue de Boi", "Não tá nada bom isso aqui não",
        "A bebida veio quente de novo, moço", "Rua Olaria, 92", "Rua Oiapoque, 180", "Bairro Vale do Sol, casa 15", "Salvador", "Deusdete",
        "Paulinho Show", "Cerveja Opa Bier", "Valeu pela demora viu, já era pra tá aqui",
    )
}
