package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.CardapioDaCasa
import org.junit.Assert.assertEquals
import org.junit.Test

class SinaisDeRecadoTest {
    private val cardapio = SampleRestaurante.cardapio("marmita")
    private fun tem(fala: String, c: CardapioDaCasa = cardapio) = temSinalDeRecado(fala, normalizeCommand(fala), c)
    private fun agrada(fala: String, c: CardapioDaCasa = cardapio) = soAgrada(fala, normalizeCommand(fala), c)

    private val simpaticas = listOf("arrasou hein", "bom dia flores", "boa noite galera", "bom fim de semana hein", "caraca que felicidade", "tmj", "legal demais", "valeu mesmo", "😍😍", "eita que maravilha!")

    /** Uma frase por marca: apagar qualquer lista deixa uma destas sem som. */
    @Test fun cadaMarcaSozinhaChamaACasa() = assertEquals(
        emptyList<String>(),
        listOf(
            "é 120", "são duas", "só uma", "uma só", "é presente", "sério?", "num gostei", "sem", "portão azul", "nos fundos", "minha sogra recebe", "porteiro", "troca", "bota mais", "caprichem", "embala direito", "mudei de ideia", "tranquei tudo",
            "amanhã", "com pressa", "pagamento", "trocado", "coentro", "talher", "sorvete gelado", "fechado", "errado", "passou direto", "bateria acabando", "me liga no zap", "alagou tudo", "elevador parado", "quebrou", "azia", "sangue",
            "naaaaao", "portaaaao", "arrasou 😡", "arrasou 🆘", "olha https://maps.app.goo.gl/AbCdEf", "спасибо", "um dois três quatro cinco seis sete oito nove", "que coisa boa boa boa boa boa boa boa",
        ).filterNot { tem(it) },
    )

    @Test fun fraseSimpaticaNaoTemMarca() = assertEquals(emptyList<String>(), simpaticas.filter { tem(it) })

    /** O nome que a casa deu ao que vende conta como comida, no singular e no plural. */
    @Test fun oNomeDoCardapioDaCasaEMarca() {
        val c = cardapio.copy(itens = cardapio.itens.take(1).map { it.copy(nome = "Acarajé Arretado") })
        assertEquals(listOf(true, true, false), listOf(tem("acarajé", c), tem("arretados", c), tem("vatapá", c)))
        assertEquals(false, tem("acarajé"))
    }

    /** Frases sérias fora das listas de sinais não têm marca de agrado e precisam tocar. */
    @Test fun fraseSeriaSemMarcaDeAgradoToca() = assertEquals(
        emptyList<String>(),
        listOf(
            "kancela", "canssela", "me arrependi", "suspendam tudo", "aborta missão",
            "paçei mau", "zonza", "taquicardia", "gastrite", "crohn", "grávida", "ardendo horrores",
            "procurar Jurandir", "jurandir recebe", "em nome de Jurandir", "cadeirante", "enfermeira",
            "oficina do beto", "sobe a rampa", "vire à direita", "potao azul", "enterfone mudo", "hotel ibis",
            "incompleto", "mofo", "amassou", "vigilância sanitária", "ladrões", "assediou",
        ).filter { agrada(it) },
    )

    /** Só elogio, saudação ou emoji de agrado sem sinal de recado fica sem som; palavra ambígua e 👍/🙏 tocam. */
    @Test fun fraseSimpaticaFicaCaladaEAmbiguaToca() {
        assertEquals(emptyList<String>(), (simpaticas + listOf("❤️", "💙", "🔥", "🥳", "👏🏽", "vocês são os melhores", "virei fã de vocês", "deus abençoe", "amo vocês", "recomendo", "mandaram bem", "capricharam hein", "lindos", "fantástico")).filterNot { agrada(it) })
        assertEquals(emptyList<String>(), listOf("👍", "🙏", "firmeza", "beleza", "ok", "certo", "forte", "quente", "pesado", "louco", "nota dez", "caraca", "eita que").filter { agrada(it) })
    }

    /** Agrado junto de recado ou de mais palavras desconhecidas toca; palavra desconhecida sozinha também. */
    @Test fun agradoComRecadoOuPalavraDesconhecidaToca() = assertEquals(
        emptyList<String>(),
        listOf(
            "arrasou, mas faltou o suco", "parabéns, jurandir recebe na oficina", "obrigada, kancela",
            "kancela obrigada", "boa noite kancela", "suspende obrigada", "arrependi obrigada", "zonza obrigada", "gastrite obrigada", "crohn obrigada", "boa noite taquicardia",
            "guarita valeu", "enfermeira obrigada", "boa noite incompleto", "que maravilha incompleto", "amei mofado", "show de horrores", "parabéns incompetentes",
            "top, vire à direita", "amei 😡", "arrasou hein jurandir recebe", "xablau", "jurandir",
        ).filter { agrada(it) },
    )
}
