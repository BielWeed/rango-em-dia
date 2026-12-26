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

    /** Queixa de entrega como o cliente escreve. O que cair fora vira relato, e um relato de antes calaria o toque. */
    @Test fun queixaDeEntregaDitaDeQualquerJeito() {
        val queixas = listOf(
            "a sacola rasgou no caminho", "ta sem o talher", "faltou o canudo", "veio amassado", "tudo gelado", "moça a marmita chegou toda virada", "o molho vazou na sacola inteira",
            "não mandaram o garfo", "cadê o refri que eu pedi??", "a tampa abriu e derramou tudo", "o feijão entornou dentro da sacola", "meu arroz ta empapado", "a carne ta dura demais",
            "ta faltando a sobremesa", "esqueceram meu suco", "esse não é o meu pedido", "mandaram frango e eu pedi carne", "o pedido veio trocado com o de outra pessoa", "a batata chegou murcha",
            "tá tudo misturado, uma nojeira", "a salada ta passada", "comida sem sal nenhum", "pouca comida dessa vez hein", "a marmita veio pela metade", "o refri chegou quente",
            "o potinho do molho quebrou", "a embalagem chegou aberta e vazando", "não veio guardanapo", "só tem arroz aqui", "cadê a carne da minha marmita", "a pizza ta grudada na tampa",
            "o motoboy derrubou a comida", "o entregador foi super grosso comigo", "demorou 2 horas e chegou frio", "q comida horrível", "nunca mais peço aí", "a sopa derramou no saco todo",
            "a caixa ta toda amassada", "o lanche veio desmontado", "ovo ta cru por dentro", "o saco furou e pingou no carro", "veio sem garfo e faca", "nao colocaram a colher",
            "o caldo escorreu tudo", "a coca tava quente", "faltou metade do meu pedido", "ta tudo revirado aqui dentro", "o arroz grudou todo", "mandaram a marmita errada", "frango seco demais",
            "o copo do suco virou", "nem mandaram o troco nem o guardanapo", "a tampa tava solta", "cheguei em casa e a comida ta congelada", "que marmita sem graça",
        )
        val inocentes = listOf(
            "chegou aqui, obrigada", "pode deixar a sacola no portão", "não precisa mandar talher", "da próxima vez manda sem canudo", "a comida tava uma delícia", "vocês entregam amanhã também?",
            "o entregador foi muito educado", "quero o refri bem gelado", "recebi certinho", "meu marido amou a carne", "manda um abraço pro cozinheiro", "já guardei um pouco pra janta",
            "tem marmita fria pra levar?", "a caixinha de vocês é linda", "adorei a embalagem nova", "amanhã peço de novo", "a sacola é reciclável né", "o molho é apimentado?",
            "deixei a gorjeta com o motoboy", "comi tudo rapidinho", "vou esquentar mais tarde", "a sobremesa é por conta da casa?", "minha filha adorou o suco", "faz marmita sem sal?",
            "tava com muita fome", "o porteiro já me entregou", "que horas abre amanhã", "vocês tem talher de madeira?", "a carne tava macia demais", "o feijão de vocês é igual da minha vó",
            "abri agora e tá cheirando muito bem", "veio até um docinho, amei", "dividi com minha irmã", "sobrou até pro cachorro", "pode misturar o arroz com o feijão", "gosto da salada separada",
            "aqui tá um gelo hoje", "a chuva tá forte aí?", "valeu pessoal, bom trabalho", "o preço continua o mesmo?", "pode vir sem garfo e faca", "guardei a sacola pra reciclar",
            "a coca pode ser quente mesmo", "o suco virou o preferido aqui de casa", "tampa bem a marmita por favor", "manda o caldo separado", "hoje to sem tempo de cozinhar",
            "ta sem movimento hoje ai?", "minha geladeira quebrou por isso to pedindo", "a colher de pau de voces é bonita", "frango seco ou com molho?", "aqui ta tudo certo", "o tempo virou aqui",
            "quebrei a dieta com gosto", "meu carro furou o pneu", "pode mandar sem talher, por favor", "não precisa de canudo", "a feijoada é só no sábado?", "vocês mandam talher?",
            "o suco pode vir bem gelado", "quero uma coca gelada", "tem marmita com pouco arroz?", "quebrou meu interfone, me liga quando chegar", "a tampa do meu portão tá quebrada, cuidado",
            "abriu vaga aí de entregador?", "minha rua tá molhada, cuidado", "o frango vem com molho?", "a marmita vem com salada?", "não coloca molho", "manda o molho separado",
            "o saco de lixo tá na frente do portão", "virei cliente, a comida de vocês é top", "o bife pode ser bem passado", "hoje só tem marmita grande?",
            "chegou tudo certinho e quentinho, obrigada",
        )
        val perdidas = queixas.filter { QUEIXA !in de(it) }; val aToa = inocentes.filter { QUEIXA in de(it) }
        // Estes dois já eram queixa antes: tocar por um elogio custa menos que calar uma reclamação.
        assertEquals("perdidas: $perdidas, à toa: $aToa", listOf(emptyList<String>(), listOf("o entregador foi muito educado", "veio até um docinho, amei")), listOf(perdidas, aToa))
    }
}
