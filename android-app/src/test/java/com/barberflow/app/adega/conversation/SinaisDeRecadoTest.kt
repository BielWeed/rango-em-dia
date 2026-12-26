package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.CardapioDaCasa
import org.junit.Assert.assertEquals
import org.junit.Test

class SinaisDeRecadoTest {
    private val cardapio = SampleRestaurante.cardapio("marmita")
    private fun tem(fala: String, c: CardapioDaCasa = cardapio) = temSinalDeRecado(fala, normalizeCommand(fala), c)

    /** Uma frase por marca: apagar qualquer lista deixa uma destas sem som. */
    @Test fun cadaMarcaSozinhaChamaACasa() = assertEquals(
        emptyList<String>(),
        listOf(
            "é 120", "são duas", "só uma", "uma só", "é presente", "sério?", "num gostei", "sem", "portão azul", "nos fundos", "minha sogra recebe", "porteiro", "troca", "bota mais", "caprichem", "embala direito", "mudei de ideia", "tranquei tudo",
            "amanhã", "com pressa", "pagamento", "trocado", "coentro", "talher", "sorvete gelado", "fechado", "errado", "passou direto", "bateria acabando", "me liga no zap", "alagou tudo", "elevador parado", "quebrou", "azia", "sangue",
            "naaaaao", "portaaaao", "arrasou 😡", "arrasou 🆘", "olha https://maps.app.goo.gl/AbCdEf", "спасибо", "um dois três quatro cinco seis sete oito nove", "que coisa boa boa boa boa boa boa boa",
        ).filterNot { tem(it) },
    )

    @Test fun fraseSimpaticaNaoTemMarca() = assertEquals(
        emptyList<String>(),
        listOf("arrasou hein", "bom dia flores", "boa noite galera", "bom fim de semana hein", "caraca que felicidade", "tmj", "legal demais", "valeu mesmo", "😍😍", "eita que maravilha!").filter { tem(it) },
    )

    /** O nome que a casa deu ao que vende conta como comida, no singular e no plural. */
    @Test fun oNomeDoCardapioDaCasaEMarca() {
        val c = cardapio.copy(itens = cardapio.itens.take(1).map { it.copy(nome = "Acarajé Arretado") })
        assertEquals(listOf(true, true, false), listOf(tem("acarajé", c), tem("arretados", c), tem("vatapá", c)))
        assertEquals(false, tem("acarajé"))
    }
}
