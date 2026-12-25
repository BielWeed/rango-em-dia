package com.barberflow.app.cardapio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O reconhecedor de saúde do app: avisa a casa de quem passou mal, com ou sem o nome da comida. */
class SaudeTest {
    private fun sim(vararg falas: String) { for (f in falas) assertTrue(f, passouMal(f)) }
    private fun nao(vararg falas: String) { for (f in falas) assertFalse(f, passouMal(f)) }

    /** Conta fora e dentro da espera, e até junto de uma compra. */
    private fun sempre(vararg falas: String) { for (f in falas) for (dito in listOf(f, "$f, quero uma marmita leve")) { assertTrue(dito, passouMal(dito)); assertTrue("na espera: $dito", passouMalNaEspera(dito)) } }

    /** Junto de um dia, estas liam só "o pedido é para hoje", e a casa não ficava sabendo. */
    @Test fun naoPrecisaDizerComQue() = sim(
        "passei muito mal, amanhã vou no médico", "minha filha passou mal, amanhã passo aí", "passei mal com a de sexta, manda outra amanhã", "recebi sexta e passei mal",
        "vomitei depois da marmita, amanhã vou ao médico", "tô com intoxicação da marmita, amanhã vou ao médico", "me deu dor de barriga, amanhã passo aí", "tô com diarreia desde ontem",
        "Passei  MAL!!", "tô passando mal", "comecei a passar mal", "minha filha comeu e vomitou", "não, passei mal sim",
    )

    @Test fun seMachucou() = sim(
        "tô com intoxicação", "quebrei o dente", "quebrei meu dente numa pedra", "meu dente quebrou", "meu filho engasgou com um osso", "cortei a boca com um plástico", "fui parar no hospital",
        "quebrei o dente, manda 2 marmitas", "intoxicação alimentar",
    )

    @Test fun daComidaDaqui() = sim(
        "a marmita me fez mal", "a de ontem me fez mal", "comi a marmita, passei mal", "a marmita de ontem me fez mal, quero 2 marmitas", "quero uma marmita, a de ontem me fez mal", "vomitei, manda outra marmita",
    )

    /** Reação de quem acabou de comer: não fala de alergia nem de passar mal, e é o caso mais grave. */
    @Test fun reacao() = sempre(
        "comi e tô com falta de ar", "meu rosto inchou depois que comi", "minha boca inchou", "tô com a língua inchada", "inchou minha garganta", "minha garganta tá fechando", "tô toda empolada", "meu filho ficou empolado",
        "tive uma reação alérgica", "desmaiei", "minha mãe desmaiou", "não consigo respirar",
    )

    @Test fun engoliuOuFoiParaOHospital() = sempre(
        "engoli um caco de vidro", "meu filho engoliu um osso", "fui pro hospital com a marmita", "fui pro hospital por causa da comida", "fui para o hospital depois de comer", "tô no pronto socorro", "fui pra upa",
        "minha filha tá na UPA", "vou pro pronto socorro", "fomos pro pronto-socorro", "fui parar no hospital",
    )

    /** O que se sente agora conta sempre. */
    @Test fun oQueSenteAgora() = sempre(
        "tô enjoada desde a marmita", "tô com caganeira", "tô com piriri", "tô me sentindo mal depois da comida", "passo mal desde ontem",
        "tô passando mal", "minha filha tá vomitando",
    )

    @Test fun outrosJeitosDeDizer() = sim(
        "caganeira", "piriri", "fiquei mal com a marmita", "fiquei doente com a comida", "passei super mal", "passei tão mal", "passei bastante mal", "passei mau",
        "me fez mal", "aquilo me fez mal",
    )

    /** Enjoo, náusea e dor de barriga sem falar da comida daqui são de quem quer comida leve: o robô não para a compra. Na espera, contam. */
    @Test fun leveSemAComidaDaqui() {
        val leves = listOf(
            "tô enjoada, sem cebola por favor", "tô com dor de barriga, manda sem gordura", "tô grávida e enjoada, bem levinha", "tô com dor de estômago, quero uma sopa", "quero uma canja que tô com dor de barriga",
            "vou querer a sopa porque tô enjoada", "tô com náusea, vocês têm algo leve?", "vcs têm sopa pra quem tá com dor de barriga?", "tô enjoada, quero fazer um pedido bem leve", "tô com náusea", "tô com dor na barriga", "enjoo", "me deu náusea",
        )
        for (f in leves) { assertFalse(f, passouMal(f)); assertTrue("na espera: $f", passouMalNaEspera(f)) }
    }

    @Test fun leveComAComidaDaquiConta() = sempre(
        "enjoada desde a marmita de vocês", "tô com dor de barriga depois da marmita", "a marmita me deu dor de barriga", "comi aí e tô com náusea", "fiquei com dor de estômago com a de ontem", "tô enjoada por causa do pedido",
        "tô com dor de barriga com a comida daí",
    )

    /** Junto de um sintoma leve, o grave manda. */
    @Test fun leveComGraveConta() = sempre("tô enjoada e com falta de ar", "tô com dor de barriga e vomitando", "tô enjoada, tô passando mal")

    @Test fun leveDeQuemReclama() = sim("me deu dor de barriga, amanhã passo aí", "tô com dor de barriga, quero cancelar", "comi a marmita, tô com dor de barriga")

    /** O sintoma já passou e ele está comprando, mas fala da casa: chama. */
    @Test fun compraDeQuemPassouMalComACasa() = sim(
        "tô passando mal, me manda uma água", "vomitei a noite toda depois do pedido, quero 1 água", "passei mal com o pedido de sábado, manda 2 hoje sem maionese", "passei mal ontem à noite depois de comer aí, manda 1 canja",
        "quero cancelar 1 marmita, passei mal", "passei mal com a sua comida, quero uma água", "vomitei, quero devolver a marmita", "passei mal com a comida daí, quero uma água", "tive dor de barriga com a de vocês, quero uma sopa",
    )

    /** Na espera não há compra a proteger. */
    @Test fun naEsperaContaSempre() {
        for (f in listOf("vomitei tudo, preciso de uma água", "passei mal ontem, quero uma marmita leve", "tô passando mal, me manda uma água", "me fez mal", "a marmita me fez mal", "passei muito mal")) assertTrue(f, passouMalNaEspera(f))
        for (f in listOf("não passei mal", "tô passando mal de fome", "passei mal de tão bom", "quero uma marmita", "entregar no hospital", "sou alérgica a camarão", "veio errado", "ok, obrigada")) assertFalse(f, passouMalNaEspera(f))
    }

    /** O mal veio de outra coisa, e ele está comprando. */
    @Test fun compraNaoViraDoenca() = nao(
        "passei mal ontem, quero uma marmita leve", "o remédio me fez mal, quero algo leve", "pimenta me fez mal, vem com pimenta?", "vomitei ontem, tem marmita leve?", "o remédio me fez mal",
    )

    @Test fun negadoOuJeitoDeFalar() = nao(
        "não passei mal", "pra eu não passar mal", "nunca passei mal com a comida de vocês", "ninguém passou mal", "tô passando mal de fome", "passando mal de tanta fome", "morrendo de fome", "passei mal de rir",
        "sem leite, senão me dá diarreia", "pra não ter dor de barriga", "não faz mal", "passei mal de tão bom", "passei mal de tanto comer kkk", "passei mal de tanto rir", "pra não passar mal",
        "não me machuquei", "não tive intoxicação", "se passar mal a culpa é de vocês", "camarão me faz mal",
    )

    /** "Hospital" é lugar de entrega, e dente de alho é tempero. */
    @Test fun palavraParecida() = nao("entrega no hospital", "entregar no hospital", "entrega na UPA", "é na upa da vila, 2 marmitas", "o pedido foi entregue na UPA?", "vou estar na UPA", "pronto socorro municipal, recepção", "trabalho na upa", "tô na UPA, pode entregar aqui", "enjoei de frango", "a embalagem inchou", "hospital santa casa, 2 marmitas", "com dente de alho", "carne mal passada", "", "1", "sou alérgica a camarão", "tinha um cabelo na marmita")
}
