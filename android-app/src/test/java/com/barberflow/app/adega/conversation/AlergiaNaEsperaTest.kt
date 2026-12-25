package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.ALERGIA_INCOMPLETA
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.repetirUltimo
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A regra dos 2 minutos depois da alergia: todo alimento escrito chega ao pedido; se algo sair, sai a marca. */
class AlergiaNaEsperaTest {
    private val cardapio = SampleRestaurante.cardapio("marmita")
    private val agora = Instant.parse("2026-12-25T13:50:00-03:00").toEpochMilli()
    private val loja: LojaNoTurno = Instant.ofEpochMilli(agora).let { quando ->
        val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 840) } }
        SampleRestaurante.loja(cardapio, quando).copy(casa = casaNoTurno(cardapio, turnos, CasaAgora(), quando, SampleRestaurante.FUSO))
    }
    private val contexto = AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer(), now = agora).copy(loja = loja)

    private fun conversar(vararg falas: String): OrderConversationState {
        var chaves = 0
        val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(orderKey = "k0")
        for (f in falas) s = (conversa.responder(s, OrderInput(f, MediaKind.TEXT), contexto) as OrderDecision.Reply).next
        return s
    }

    private val naEntrega = arrayOf("oi", "1", "1", "2", "1", "1", "pronto", "1")
    private val naObservacao = naEntrega + arrayOf("1", "1", "Rua das Flores, 120", "1", "1", "2")

    /** O que o robô calado faz com a mensagem seguinte (`OrderTurnRunner.anotaSemResponder`). */
    private fun OrderConversationState.ouve(fala: String): OrderConversationState =
        copy(pedido = alergiaNoPedido(this, fala, loja, semPedidoNaCasa = true)?.first ?: complementoDeAlergia(this, fala, agora)?.first ?: pedido)

    private fun Pedido.repetido(carrinho: Pedido): Pedido = repetirUltimo(carrinho.montagem.carrinho, emptyList(), this, null, loja).pedido

    private val inicios = listOf(
        "tenho alergia", "sou alérgica a camarão", "meu filho tem alergia", "sou celíaca", "tenho intolerância à lactose",
        "tem pessoa com alergia grave aqui", "sou alérgico", "a moça é alérgica",
    )
    private val molduras = listOf(
        "quero que tirem o %s", "queria que tirassem o %s", "quero que retirem o %s", "queria evitar %s", "quero avisar que é %s",
        "queria dizer que é %s", "quero falar que é %s", "quero zero %s", "quero cuidado com %s", "quero falar com alguém, é %s",
        "quero %s", "é %s", "%s também", "não posso %s", "não posso comer %s", "manda sem %s", "%s, cancela se tiver", "e %s", "zero %s",
        "nada de %s", "sem %s", "tira o %s", "%s", "%s, casa 2", "entrega às 19h, é a %s", "%s da praça", "de %s", "a %s", "nem %s",
        "evita %s", "me vê sem %s", "traz sem %s", "vou querer sem %s", "gostaria que não viesse %s", "vai demorar? é %s",
        "meu pedido não pode ter %s", "atendente, é %s", "falar com a casa sobre %s", "obrigada, mas sem %s", "ok, %s",
        "quero a marmita de %s", "manda uma coca e tira o %s", "quero a comida sem %s", "tem %s?",
    )
    private val alimentos = listOf(
        "leite", "lactose", "glúten", "queijo", "iogurte", "manteiga", "creme de leite", "ovo", "ovos", "camarão", "camarões", "amendoim",
        "castanha", "castanhas", "nozes", "frutos do mar", "peixe", "soja", "trigo", "marisco", "mariscos", "açúcar", "pimenta", "pimentão",
        "cebola", "alho", "tomate", "carne", "porco", "frango", "molho", "maionese", "gordura", "fritura", "corante", "conservante", "glutamato",
        "chocolate", "mel", "abacaxi", "banana", "kiwi", "morango", "milho", "feijão", "coentro", "linguiça", "berinjela", "salsicha",
        "azeitona", "gergelim", "crustáceo", "crustáceos", "caranguejo", "siri", "lagosta", "lula", "polvo", "mostarda", "aipo",
    )

    @Test fun todoAlimentoEscritoChegaAoPedidoOuSaiAMarca() {
        val carrinho = conversar(*naEntrega).pedido
        val falhas = mutableListOf<String>()
        var passaram = 0
        for (inicio in inicios) {
            val caminhos = listOf("direto" to conversar(*naEntrega, inicio), "observação" to conversar(*naObservacao, inicio))
            for ((_, s) in caminhos) assertEquals(inicio, OrderStep.HANDOFF to agora, s.step to s.alergiaEm)
            for (moldura in molduras) for (alimento in alimentos) {
                val fala = moldura.format(alimento)
                val depois = caminhos.map { (nome, s) -> nome to s.ouve(fala).pedido }
                for ((nome, p) in depois + ("repetir" to depois.first().second.repetido(carrinho))) {
                    if (alimento in p.observacao || ALERGIA_INCOMPLETA in p.observacao) passaram++ else falhas += "$inicio | $fala | $nome"
                }
            }
        }
        println("combinações que passaram: $passaram")
        assertEquals(falhas.take(30).joinToString("\n"), 0, falhas.size)
        for (inicio in inicios) for (fora in listOf("12", "0", "quero cancelar", "cancelar", "menu", "voltar", "Rua A 10", "casa 2", "avenida Brasil", "quero 2 marmitas", "manda duas cocas")) {
            assertNull("$inicio | $fora", complementoDeAlergia(conversar(*naEntrega, inicio), fora, agora))
        }
    }

    @Test fun complementoCompridoEntraDepoisDaSaudeEOCorteSaiDele() {
        val prosa = "capricha ".repeat(200)
        fun confere(s: OrderConversationState) {
            val obs = s.pedido.observacao
            for (dito in listOf("camarão", "amendoim", "leite")) assertEquals("$dito: $obs", true, dito in obs)
            assertEquals(obs, true, obs.endsWith(ALERGIA_INCOMPLETA) && obs.length <= 600)
        }
        val inicio = conversar(*naEntrega, "sou alérgica a camarão").ouve("e amendoim").ouve("leite")
        confere(inicio.ouve(prosa.take(700)))
        confere(inicio.ouve(prosa.take(700)).ouve("e amendoim").ouve("leite"))
        val inicioDe1023 = "sou alérgica a camarão, "
        confere(conversar(*naEntrega, inicioDe1023 + prosa.take(1023 - inicioDe1023.length)).ouve("e amendoim").ouve("leite"))
    }
}
