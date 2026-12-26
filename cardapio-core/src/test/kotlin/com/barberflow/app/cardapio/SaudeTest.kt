package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O reconhecedor de saúde: pela palavra do corpo, em três níveis. As frases vêm das duas revisões e das decisões; as novas são das que o celular vê. */
class SaudeTest {
    /** Junta os erros: uma palavra que falta aparece inteira, e não uma frase por rodada. */
    private fun confere(quer: Boolean, falas: Array<out String>, regra: (String) -> Boolean) = assertEquals(emptyList<String>(), falas.filter { regra(it) != quer })

    /** Conta fora e dentro da espera, e até junto de uma compra. */
    private fun sempre(vararg falas: String) { confere(true, falas, ::passouMal); confere(true, falas, ::passouMalNaEspera); confere(true, falas.map { "$it, quero uma marmita leve" }.toTypedArray(), ::passouMal) }
    private fun conta(vararg falas: String) { confere(true, falas, ::passouMal); confere(true, falas, ::passouMalNaEspera) }
    private fun nunca(vararg falas: String) { confere(false, falas, ::passouMal); confere(false, falas, ::passouMalNaEspera) }
    /** Fora da espera não para a compra; na espera, a casa fica sabendo. */
    private fun soNaEspera(vararg falas: String) { confere(false, falas, ::passouMal); confere(true, falas, ::passouMalNaEspera) }

    @Test fun respirarEReacao() = sempre(
        "não tô conseguindo respirar", "não consigo respirar", "tô sem ar", "to c falta d ar", "comi e tô com falta de ar", "tô respirando mal", "a glote fechou", "minha garganta tá fechando", "tô com dificuldade pra engolir",
        "minha boca tá formigando depois que comi", "comi camarão sem saber e tô me coçando toda", "tô cheia de bolinha vermelha depois que comi", "urticária", "tive uma reação alérgica", "meu rosto inchou depois que comi",
        "minha boca inchou", "tô com a língua inchada", "inchou minha garganta", "tô toda empolada", "meu filho ficou empolado", "apareceram umas manchas no meu corpo", "tô toda vermelha",
    )

    @Test fun apagouOuPediuSocorro() = sempre(
        "desmaiei", "minha mãe desmaiou", "minha filha não acorda", "minha filha convulsionou", "chamei a ambulância", "chama o samu", "tô internada por causa da comida", "minha pressão caiu", "tô com dor no peito",
        "tô no soro", "tô no pronto socorro", "fui pra upa", "minha filha tá na UPA", "fomos pro pronto-socorro", "fui parar no hospital", "vou pro pronto socorro", "fui pro hospital com a marmita", "fui pro hospital por causa da comida",
        "meu marido tá no hospital por causa da comida", "levei minha filha pro hospital depois da marmita", "hospital por causa da comida de vocês",
    )

    @Test fun passouMalOuVomitou() = sempre(
        "passei mal", "Passei  MAL!!", "passei muito mal", "passei super mal", "passei tão mal", "passei bastante mal", "passei mau", "passei mto mal", "to passano mal", "tô passando mal", "comecei a passar mal", "passo mal desde ontem",
        "fiquei mal com a marmita", "tô me sentindo mal depois da comida", "não tô me sentindo bem", "não tô bem", "tô mal", "a comida não me caiu bem", "me caiu mal", "me fez mal", "aquilo me fez mal", "a marmita me fez mal", "a de ontem me fez mal",
        "minha filha comeu e vomitou", "vomitei", "tá vomitando sem parar", "tô botando tudo pra fora", "não para de vomitar", "tô com intoxicação", "intoxicação alimentar", "infecção intestinal", "salmonela", "não, passei mal sim",
        "o feijão tava bom mas passei mal", "tava gostosa mas depois passei mal", "tava uma delícia e vomitei tudo",
    )

    @Test fun engoliuOuSeCortou() = sempre(
        "engoli um caco de vidro", "meu filho engoliu um osso", "engoli um prego", "meu filho engasgou com um osso", "tem um osso preso na minha garganta", "quebrei o dente", "quebrei meu dente numa pedra", "meu dente quebrou",
        "cortei a boca com um plástico", "vomitei sangue", "saiu sangue da minha boca, cuspi sangue",
    )

    /** Junto de um dia, estas liam só "o pedido é para hoje", e a casa não ficava sabendo. */
    @Test fun juntoDeUmDia() = sempre(
        "passei muito mal, amanhã vou no médico", "minha filha passou mal, amanhã passo aí", "passei mal com a de sexta, manda outra amanhã", "recebi sexta e passei mal", "vomitei depois da marmita, amanhã vou ao médico",
        "tô com intoxicação da marmita, amanhã vou ao médico", "me deu dor de barriga, amanhã passo aí",
    )

    /** O grave conta com ou sem compra junto: o texto que o cliente lê é condicional, e a casa decide. */
    @Test fun compraJuntoNaoDerruba() = sempre(
        "tô passando mal, me manda uma água", "vomitei tudo, preciso de uma água", "passei mal com o pedido de sábado, manda 2 hoje sem maionese", "passei mal ontem à noite depois de comer aí, manda 1 canja", "quero cancelar 1 marmita, passei mal",
        "a marmita de ontem me fez mal, quero 2 marmitas", "vomitei, manda outra marmita", "passei mal ontem, quero uma marmita leve", "vomitei ontem, tem marmita leve?",
    )

    @Test fun leveComForcaOuComAComidaDaqui() = sempre(
        "dor de barriga forte desde ontem à noite", "dor de barriga com sangue", "tô com dor de barriga muito forte", "tô morrendo de dor de barriga", "tô com muita dor de barriga", "tô enjoada e com a boca formigando",
        "enjoada desde a marmita de vocês", "tô com dor de barriga depois da marmita", "a marmita me deu dor de barriga", "comi aí e tô com náusea", "tive dor de estômago com a de ontem", "tô enjoada por causa do pedido", "tô tonta depois de comer",
        "diarreia desde ontem", "tô com dor de barriga com a comida daí", "minha filha tá com febre depois da comida", "fiquei doente com a comida", "tô com dor de barriga, quero cancelar",
    )

    @Test fun leveSozinhoEComidaLeve() = soNaEspera(
        "tô enjoada, sem cebola por favor", "tô com dor de barriga, manda sem gordura", "tô grávida e enjoada, bem levinha", "tô com dor de estômago, quero uma sopa", "quero uma canja que tô com dor de barriga", "vou querer a sopa porque tô enjoada",
        "tô com náusea, vocês têm algo leve?", "vcs têm sopa pra quem tá com dor de barriga?", "tô enjoada, quero fazer um pedido bem leve", "tô com diarreia, quero uma canja", "minha mãe tá doente, quero uma canja",
        "tô com azia, sem molho", "tô de cama, manda uma sopa", "tô com mal-estar, tem algo leve?", "minha barriga tá roncando aqui", "meu estômago agradece",
    )

    /** Sem nenhum pedido de comida na mensagem, quem conta que está enjoado está avisando a casa. */
    @Test fun leveSozinhoSemPedirNada() = conta(
        "que dor de barriga", "tô verde de enjoo", "tô com náusea", "tô com dor na barriga", "enjoo", "me deu náusea", "meu estômago tá doendo", "intestino solto", "piriri", "tô com azia", "deu um mal-estar aqui", "tô desidratada",
        "tô de cama hoje", "tô tonta", "quero falar com alguém, tô com diarreia", "deu uma soltura aqui em casa", "não saio do banheiro", "tô no banheiro direto", "nem deu tempo de chegar no banheiro",
    )

    @Test fun leveComCulpaHoraOuMaisDeUm() = sempre(
        "acho que foi a maionese, tô com cólica", "foi o frango, tô com enjoo", "todo mundo com dor de barriga", "os dois com diarreia", "tô com cólica desde as 5 da tarde", "a feijoada me derrubou, tô de cama", "o molho me deixou enjoada",
        "meu filho comeu a marmita toda e tá com diarreia", "meu filho comeu tudo e vomitou", "devolve a taxa de entrega, minha filha tá no pronto socorro",
    )

    /** Quem comeu e "devolveu tudo" vomitou. Quem pede de volta, ou devolve a comida para alguém, fala de dinheiro. */
    @Test fun devolveuOQueComeu() = sempre(
        "jantei e meia hora depois tava devolvendo tudo", "comi a marmita e devolvi tudo", "meu filho comeu e devolveu tudo", "almocei aí e tô devolvendo tudo desde as 2", "minha mãe comeu e já devolveu tudo no banheiro",
        "a gente comeu e devolvemos tudo de madrugada", "comi e devolvi quase tudo", "depois da marmita tô devolvendo tudo", "as crianças comeram e devolveram tudo", "tô devolvendo tudo desde que almocei",
        "devolvi tudo que comi", "meu filho devolveu a marmita inteira no banheiro", "ela comeu e tá devolvendo tudo", "meu filho tá devolvendo tudo", "devolveu o que comeu",
    )

    /** O dinheiro na mesma frase não apaga o vômito de quem comeu: valem os dois. */
    @Test fun devolvendoTudoEQuerODinheiro() {
        sempre(
        "comi, tô devolvendo tudo, quero meu dinheiro", "meu filho comeu e tá devolvendo tudo, devolve meu dinheiro", "almocei aí e tô devolvendo tudo, quero reembolso", "jantei e tava devolvendo tudo desde cedo, quero o pix de volta",
        "a gente comeu e tava devolvendo tudo de noite, quero o valor de volta", "quero meu dinheiro, minha filha comeu e tá devolvendo tudo",
        )
        nunca(
        "quero que devolva tudo, comi e não gostei", "comi, vocês tão devolvendo tudo no pix?", "comi metade, devolve tudo no cartão", "meu filho não gostou, quero que devolva tudo, meu dinheiro", "comi uma, tô devolvendo tudo pro motoboy, quero meu dinheiro",
        "tô devolvendo tudo, quero meu dinheiro",
        )
    }

    @Test fun querTudoDeVolta() = nunca(
        "quero que devolva tudo", "devolve meu dinheiro", "comi e não gostei, devolve tudo", "comi só metade, quero que vocês devolvam tudo", "vocês não devolveram tudo, e eu comi só uma",
        "comi ontem e vocês ainda não me devolveram tudo", "vão devolver tudo?", "comi uma e devolvi tudo pro motoboy", "comi uma só, já devolveu tudo no pix?", "não comi nada, quero devolver tudo",
        "quero devolver a marmita", "vocês tão devolvendo tudo?", "devolvi a marmita, veio trocada", "quero que devolva o que comi",
    )

    /** Fora da espera é o lugar da entrega. */
    @Test fun lugarDaEntrega() = soNaEspera(
        "vou pro hospital ficar com minha mãe, manda uma de frango", "vou no hospital visitar meu tio", "entrega no hospital", "entregar no hospital", "hospital santa casa, 2 marmitas", "entrega na UPA", "é na upa da vila, 2 marmitas", "pronto socorro municipal, recepção", "trabalho na upa", "tô na UPA, pode entregar aqui",
        "o pedido foi entregue na UPA?", "vou estar na UPA", "pode deixar na recepção do hospital", "tô de acompanhante na internação, entrega na portaria",
    )

    /** "Tá tão bom que passei mal" lia o 192. */
    @Test fun elogio() = nunca(
        "tá tão bom que passei mal", "tava tão gostosa que passei mal", "passei mal com essa marmita, que delícia", "comi tanto que passei mal kkk", "passei mal de tão bom", "passei mal de tanto comer kkk", "passei mal de tanto rir",
        "tô passando mal de fome", "passando mal de tanta fome", "morrendo de fome", "passei mal de rir", "tô desmaiando de fome", "barriga cheia, obrigada", "vou desmaiar de tanto comer", "comi até a barriga doer", "comi muito até não aguentar", "a comida estava ótima", "que delícia",
    )

    /** Elogiar a comida não apaga quem passou mal: outra pessoa, a hora dita, ou o mal contado depois do "e". */
    @Test fun elogiouEPassouMal() = sempre(
        "a comida tava maravilhosa e minha esposa passou mal", "tudo delicioso, meu pai passou mal de noite", "adorei o tempero, que delícia, e passei mal de madrugada", "a pizza tava perfeita e umas horas depois passei mal",
        "comemos a lasanha, uma delícia, e passamos mal os três", "muito gostoso o almoço, minha filha passou mal logo depois", "tava tão boa a marmita, comi toda e passei mal depois", "sensacional a feijoada e eu passei mal ontem à noite",
        "que delícia de bolo, as crianças passaram mal", "gostosa demais a carne e meu marido tá passando mal", "tava gostoso, agora tô passando mal", "o frango tava divino e hoje acordei passando mal",
        "comida incrível, minha mãe passou mal com ela", "perfeito o atendimento, meu irmão passou mal com o peixe", "uma delícia o camarão e nós passamos mal", "comi tanto dessa delícia e passei mal a noite toda",
        "tava deliciosa, uma hora depois eu passei mal", "a torta é maravilhosa e minha sogra ficou mal depois", "o molho tava gostoso e eu fiquei passando mal a tarde inteira", "espetacular a janta, meu avô passou mal e tá deitado",
        "a marmita veio gostosa e meu filho passou mal", "a feijoada de ontem tava uma delícia e passei mal a noite toda", "comi a lasanha, uma delícia, e passei mal de madrugada", "tava perfeita a pizza, umas horas depois passamos mal",
        "que delícia de almoço, meu bebê ficou mal",
        "amei o tempero, maravilhoso, hoje passei mal com ele", "sempre peço aí, comida perfeita, dessa vez passei mal", "o baião é divino, passei mal e tive que ir embora do serviço", "comida deliciosa, fiquei mal e perdi a prova",
        "adoro a lasanha, uma delícia, passei mal com a de ontem", "que delícia de marmita e eu passei mal", "gostoso demais, hoje eu passei muito mal", "maravilhosa a torta, passei mal e faltei no trabalho",
        "a carne tava perfeita, desta vez eu passei mal", "o almoço tava gostoso, passei mal e fui parar no médico", "eu amo a feijoada, é divina, dessa vez passei mal com ela", "marmita deliciosa, passei mal e não consegui trabalhar",
        "kkkk gente sério, passei mal com a marmita de ontem", "adoro vocês, comida maravilhosa, hoje passei mal",
        "tudo maravilhoso, a gente comeu e passou mal", "amei a marmita mas minha irmã passou mal",
    )

    @Test fun exageroDeQuemGostou() = nunca(
        "quase passei mal de tão bom", "tava tão bom que quase passei mal", "passei mal com essa delícia kkk", "gente, que delícia, passei mal",
        "tá tão gostoso que tô passando mal", "passando mal com essa foto, que delícia", "meu marido passou mal de tão gostoso", "tão perfeita que eu passei mal",
        "passei mal de amor por essa lasanha maravilhosa", "minha filha quase passou mal de tanto que gostou, uma delícia", "tô passando mal só de ver, deve ser uma delícia", "maravilhosa, passei mal kkkk",
        "passei mal com o tempero, divino", "incrível esse bolo, passei mal real", "tô passando mal com esse cardápio maravilhoso", "essa pizza tá tão boa que a gente passou mal rindo",
        "passei mal com tanta delícia junto", "tão gostosa e cheirosa que passei mal", "delícia demais e passei mal hahaha", "meu marido quase passou mal de tão gostosa",
        "que delícia, hoje eu quase passei mal", "hoje passei mal de tão bom, maravilhosa", "dessa vez passei mal de tanto que comi, delícia", "passei mal com essa lasanha maravilhosa",
        "gente que tempero divino, passei mal real", "passei mal só de olhar, que delícia", "comi ontem, uma delícia, passei mal de tão gostoso", "uma delícia, passei mal e já quero outra",
        "incrível, passei mal de felicidade com essa feijoada",
        "tava tão deliciosa que todo mundo passou mal de comer", "foi tão boa que passei mal, obrigada",
    )

    @Test fun utiPostoDeSaudeEBolinhaNoCorpo() {
        sempre("corri pro posto de saúde com meu filho por causa do lanche", "minha mãe tá na UTI", "meu corpo encheu de bolinha", "o rosto dele ficou cheio de mancha", "minha pele ficou cheia de mancha", "a pele dela encheu de bolinha")
        soNaEspera("entrega na UTI, quarto 3", "sem problema, moro do lado do posto de saúde")
        nunca("vou na padaria da Rutinha", "fico no posto Ipiranga", "me deu água na boca esse bolinho", "a pele do frango veio com manchas")
    }

    @Test fun negado() = nunca(
        "não passei mal", "pra eu não passar mal", "pra não passar mal", "nunca passei mal com a comida de vocês", "ninguém passou mal", "não tô passando mal", "já não tô passando mal", "não estou com falta de ar", "não me machuquei",
        "não tive intoxicação", "se passar mal a culpa é de vocês", "sem leite, senão me dá diarreia", "pra não ter dor de barriga", "não faz mal", "não tô com dor de barriga", "não é diarreia", "não vomitei não",
    )

    @Test fun oMalDeOutraCoisa() = nunca(
        "tô com o pé inchado, manda o frango", "meu joelho inchou, não posso ir buscar", "me senti mal com o atendimento", "me senti mal tratada", "me sinto mal em reclamar, mas faltou a coca", "passou mal o cartão", "vocês fizeram mal o meu pedido", "fui mal atendida", "a marmita tá mal fechada", "carne mal passada",
        "o motoboy foi mal-educado", "a embalagem inchou", "enjoei de frango", "camarão me faz mal", "com dente de alho", "tem suco de coco?", "tinha uma formiga na marmita", "tinha um cabelo na marmita", "veio errado", "sou alérgica a camarão",
        "sem ar condicionado aqui, tá calor", "barriga de porco", "oi", "ok, obrigada", "quero uma marmita", "não acordei ainda pra almoçar", "", "1",
    )

    /** Alergia contada como costume, com a comida citada. O que aconteceu, o que está acontecendo e a dúvida não são. */
    @Test fun costumeComAComidaCitada() {
        for (fala in listOf(
            "fica empolado com amendoim", "castanha me dá coceira", "minha garganta fecha se comer", "se eu comer amendoim não consigo respirar", "camarão me deixa com falta de ar", "sou alérgica a camarão, me dá falta de ar",
            "meu filho tem reação alérgica com leite", "tenho choque anafilático com amendoim", "o médico proibiu ovo, me dá urticária", "ovo me da bolinhas na pele", "qualquer coisa com leite eu vou parar na upa",
        )) { assertTrue(fala, contaOCostume(fala)); assertTrue("a casa é chamada: $fala", passouMal(fala)) }
        for (fala in listOf(
            "comi camarão e minha garganta fechou", "tô empolada", "minha garganta tá fechando", "camarão me ataca, não consigo respirar", "meu rosto tá inchando, sou alérgica a camarão", "o camarão me deu coceira",
            "falta de ar, tinha amendoim?", "socorro, sou alérgica a camarão, falta de ar", "não consigo respirar, sou alérgica a camarão", "me dá falta de ar agora, foi o ovo", "inchou minha boca, sou alérgico a ovo", "fico com falta de ar",
        )) { assertFalse(fala, contaOCostume(fala)); assertTrue(fala, passouMal(fala)) }
    }

    /** Comprar de dentro do hospital não é passar mal. Qualquer coisa a mais na frase, e o 192 sai. */
    @Test fun compraDeDentroDoHospital() {
        soNaEspera(
            "tô no hospital, quero uma marmita com frango", "tô no posto de saúde, quero fazer um pedido", "estou na upa, manda 2 marmitas", "to aqui no hospital, me ve uma feijoada", "to no hospital manda o cardapio",
            "oi estou no hospital quero uma comida", "boa noite, tô na UPA com fome, quero 2 marmitas por favor",
        )
        conta(
            "tô no hospital por causa da comida de vocês, quero uma marmita de volta", "tô no hospital, a comida de ontem me derrubou, quero uma marmita", "tô no hospital, a comida de vocês fez isso, quero uma comida",
            "tô no hospital depois da comida de ontem, manda 2 marmitas", "to no hospital por conta da comida, manda 2 marmitas pra minha mãe", "to no hospital, a comida, quero uma marmita", "estou no hospital com meu filho, quero uma marmita",
            "fui parar no hospital, quero uma marmita", "levei minha mãe na upa, manda 2 marmitas", "to no hospital vomitando, quero uma marmita", "to no hospital tomando soro, quero uma canja", "to no hospital desde ontem, quero uma marmita",
            "to no hospital", "to no hospital quero meu dinheiro", "to no hospital, quero fazer um pedido de reembolso", "to na upa, quero uma explicação", "to no hospital, quero minha marmita de volta", "to no hospital, quero uma marmita leve",
        )
    }

    /** "E não dormi" é o que veio depois: o elogio na mesma frase não esconde. Sem isso, "que delícia, passei mal" continua sendo exagero. */
    @Test fun passouMalENaoDormiu() {
        conta(
            "a comida é muito gostosa mas passei mal e não dormi", "estava deliciosa, passei mal e nao dormi", "tava maravilhosa a marmita passei mal, não dormi nada", "comida perfeita, só que passei mal e nem dormi",
            "uma delícia, passei mal e não preguei o olho", "gostosa demais, passei mal a ponto de não dormir", "maravilhosa, mas passei muito mal e não consegui dormir",
        )
        nunca("tão boa que quase passei mal", "tava tão boa que passei mal", "que delícia, passei mal", "passei mal de tão gostoso", "que delícia, passei mal de tanto comer e não dormi de felicidade")
    }

    @Test fun barrigaComFomeOuElogioNaoLeO192() {
        for (fala in listOf("minha barriga já tá roncando de novo", "meu estômago agradece essa delícia", "a barriga dele ficou feliz", "com fome e de barriga vazia aqui", "meu bucho ficou satisfeito, amei")) assertTrue(fala, barrigaDeQuemGostou(fala))
        for (fala in listOf("tava uma delícia, mas minha barriga não gostou", "minha barriga ronca sem parar desde ontem", "amei a comida, só meu estômago ficou estranho", "a comida é maravilhosa e minha barriga virou um nó", "estômago agradecendo nada, tô ruim")) assertFalse(fala, barrigaDeQuemGostou(fala))
    }
}
