package com.barberflow.app.cardapio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O reconhecedor de saúde do app: avisa a casa de quem passou mal, com ou sem o nome da comida. */
class SaudeTest {
    private fun sim(vararg falas: String) { for (f in falas) assertTrue(f, passouMal(f)) }
    private fun nao(vararg falas: String) { for (f in falas) assertFalse(f, passouMal(f)) }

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

    /** O mal veio de outra coisa, e ele está comprando. */
    @Test fun compraNaoViraDoenca() = nao(
        "passei mal ontem, quero uma marmita leve", "o remédio me fez mal, quero algo leve", "pimenta me fez mal, vem com pimenta?", "vomitei ontem, tem marmita leve?", "o remédio me fez mal",
    )

    @Test fun negadoOuJeitoDeFalar() = nao(
        "não passei mal", "pra eu não passar mal", "nunca passei mal com a comida de vocês", "ninguém passou mal", "tô passando mal de fome", "passando mal de tanta fome", "morrendo de fome", "passei mal de rir",
        "sem leite, senão me dá diarreia", "pra não ter dor de barriga", "não faz mal",
    )

    /** "Hospital" é lugar de entrega, e dente de alho é tempero. */
    @Test fun palavraParecida() = nao("entrega no hospital", "hospital santa casa, 2 marmitas", "com dente de alho", "carne mal passada", "", "1", "sou alérgica a camarão", "tinha um cabelo na marmita")
}
