package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AssuntoGrave.ALERGIA
import com.barberflow.app.adega.domain.AssuntoGrave.CANCELAR
import com.barberflow.app.adega.domain.AssuntoGrave.DINHEIRO
import com.barberflow.app.adega.domain.AssuntoGrave.PASSOU_MAL
import com.barberflow.app.adega.domain.AssuntoGrave.QUEIXA
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O que, na espera, toca o celular da casa. O resto do texto não toca. */
class AssuntosGravesTest {
    private fun de(fala: String): List<AssuntoGrave> = assuntosGraves(normalizeCommand(fala))

    @Test fun osCincoAssuntos() {
        for ((assunto, falas) in mapOf(
            ALERGIA to listOf("sou alérgica a camarão", "tenho alergia a amendoim", "meu filho é celíaco"),
            PASSOU_MAL to listOf(
                "passei muito mal, amanhã vou no médico", "minha filha passou mal, amanhã passo aí", "passei mal com a de sexta, manda outra amanhã", "recebi sexta e passei mal",
                "vomitei depois da marmita, amanhã vou ao médico", "tô com intoxicação da marmita, amanhã vou ao médico", "me deu dor de barriga, amanhã passo aí", "tô com diarreia",
                "passei mal", "a marmita me fez mal", "minha filha tá passando mal", "a comida veio estragada e passei mal",
                "comi e tô com falta de ar", "tô passando mal, me manda uma água", "vomitei tudo, preciso de uma água", "passei mal com o pedido de sábado, manda 2 hoje sem maionese", "me fez mal", "não tô conseguindo respirar", "tô sem ar", "tô enjoada", "minha mãe foi pro hospital",
            ),
            CANCELAR to listOf("quero cancelar", "cancela meu pedido", "desisti, pode cancelar", "não quero mais o pedido", "cancela a coca"),
            QUEIXA to listOf("veio errado", "faltou a bebida", "não chegou ainda", "tinha um cabelo na comida", "chegou fria", "o entregador foi grosso", "cadê meu pedido?"),
            DINHEIRO to listOf("devolve meu dinheiro", "quero reembolso", "cadê meu pix de volta?", "me cobraram duas vezes", "já fiz o pix", "ele levou meu troco", "o pix saiu duas vezes", "cadê meu troco"),
        )) for (fala in falas) assertEquals(fala, listOf(assunto), de(fala))
    }

    /** "Devolver tudo" depois de comer é passar mal, e não dinheiro. Pedir de volta continua dinheiro. */
    @Test fun devolverTudoDepoisDeComerNaoEDinheiro() {
        val corpo = listOf(
        "jantei e meia hora depois tava devolvendo tudo", "comi a marmita e devolvi tudo", "meu filho comeu e devolveu tudo", "almocei aí e tô devolvendo tudo desde as 2", "minha mãe comeu e já devolveu tudo no banheiro",
        "a gente comeu e devolvemos tudo de madrugada", "comi e devolvi quase tudo", "depois da marmita tô devolvendo tudo", "as crianças comeram e devolveram tudo", "tô devolvendo tudo desde que almocei",
        "devolvi tudo que comi", "meu filho devolveu a marmita inteira no banheiro", "ela comeu e tá devolvendo tudo", "meu filho tá devolvendo tudo", "devolveu o que comeu",
        )
        val dinheiro = listOf(
        "quero que devolva tudo", "devolve meu dinheiro", "comi e não gostei, devolve tudo", "comi só metade, quero que vocês devolvam tudo", "vocês não devolveram tudo, e eu comi só uma",
        "comi ontem e vocês ainda não me devolveram tudo", "vão devolver tudo?", "comi uma e devolvi tudo pro motoboy", "comi uma só, já devolveu tudo no pix?", "não comi nada, quero devolver tudo",
        "quero devolver a marmita", "vocês tão devolvendo tudo?", "devolvi a marmita, veio trocada", "quero que devolva o que comi",
        )
        val erros = corpo.filter { de(it) != listOf(PASSOU_MAL) } + dinheiro.filter { DINHEIRO !in de(it) || PASSOU_MAL in de(it) }
        assertEquals(emptyList<String>(), erros.map { "$it ${de(it)}" })
        assertEquals("as duas coisas", listOf(PASSOU_MAL, DINHEIRO), de("vomitei, devolve meu dinheiro"))
        for (fala in listOf("comi, tô devolvendo tudo, quero meu dinheiro", "meu filho comeu e tá devolvendo tudo, devolve meu dinheiro", "almocei aí e tô devolvendo tudo, quero reembolso")) assertEquals(fala, listOf(PASSOU_MAL, DINHEIRO), de(fala))
        assertEquals(listOf(DINHEIRO), de("quero que devolva tudo, comi e não gostei"))
    }

    /** Quem fala de dois assuntos fala de dois, na ordem em que tocam. */
    @Test fun doisAssuntosNaMesmaMensagem() {
        assertEquals(listOf(ALERGIA, CANCELAR), de("quero cancelar, sou alérgica a camarão"))
        assertEquals(listOf(PASSOU_MAL, CANCELAR), de("quero cancelar 1 marmita, passei mal"))
        // Reação é passar mal além de alergia: quem já disse "sou alérgica" tem de tocar de novo.
        assertEquals(listOf(ALERGIA, PASSOU_MAL), de("tive uma reação alérgica"))
        for (fala in listOf("castanha me dá coceira", "Meu filho fica todo empolado com amendoim", "ovo me dá bolinhas na pele", "sou alérgica a camarão, me dá falta de ar")) assertEquals("costume é um aviso só: $fala", listOf(ALERGIA), de(fala))
        for (fala in listOf("minha garganta tá coçando, foi a castanha", "não consigo respirar, sou alérgica a camarão")) assertTrue(fala, PASSOU_MAL in de(fala))
        assertEquals("o que a comida causou", listOf(ALERGIA, PASSOU_MAL), de("meu rosto inchou depois que comi"))
        assertEquals(listOf(QUEIXA, DINHEIRO), de("veio errado, devolve meu dinheiro"))
    }

    /** "E o troco?" só é dinheiro dele com o pedido já entregue. Antes disso é de quem ainda vai pagar. */
    @Test fun trocoSoEDinheiroDepoisDeEntregue() {
        assertEquals(emptyList<AssuntoGrave>(), de("e o troco?")); assertEquals(listOf(DINHEIRO), assuntosGraves(normalizeCommand("e o troco?"), entregue = true))
        assertEquals("já era queixa", listOf(QUEIXA), de("faltou troco")); assertEquals(listOf(QUEIXA, DINHEIRO), assuntosGraves(normalizeCommand("faltou troco"), entregue = true))
        for (fala in listOf("leva troco pra 100", "tem troco?", "ok, obrigada")) assertEquals(fala, emptyList<AssuntoGrave>(), assuntosGraves(normalizeCommand(fala), entregue = true))
    }

    @Test fun oRestoNaoToca() {
        for (fala in listOf(
            "ok, obrigada", "obrigado!", "e manda guardanapo", "tem alguém aí?", "oi", "👍", "não precisa cancelar", "tô esperando", "pode deixar na portaria",
            "veio certinho, obrigada", "a comida estava ótima", "quero uma marmita", "", "1",
        )) assertEquals(fala, emptyList<AssuntoGrave>(), de(fala))
    }
}
