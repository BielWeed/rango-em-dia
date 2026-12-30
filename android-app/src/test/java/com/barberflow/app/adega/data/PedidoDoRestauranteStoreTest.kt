package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.PaymentTotals
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.comoUltimo
import com.barberflow.app.adega.domain.summarizeOrders
import com.barberflow.app.cardapio.Andamento
import com.barberflow.app.cardapio.Bairro
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.OUTRO_BAIRRO
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.fazerPedido
import com.barberflow.app.cardapio.responder
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O pedido confirmado, gravado no banco de verdade: uma vez só, com o valor que o cliente viu, ou não gravado. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PedidoDoRestauranteStoreTest {
    private lateinit var db: AppDatabase
    private lateinit var store: OrderStore
    private val agora = Instant.parse("2026-12-25T15:00:00Z").toEpochMilli()
    private val cardapio = SampleRestaurante.cardapio("marmita")

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).allowMainThreadQueries().build()
        store = OrderStore(db)
        db.dao().saveClient(ClientEntity(id = "ana", name = "Ana", phone = "", nameConfirmed = true, createdAt = 1L, savedAddress = "Rua Velha, 1", savedNeighborhoodId = "jardim"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(conversationId = "conversa", displayLabel = "Ana", clientId = "ana", paused = false, lastSeenAt = 1L, detectedPhone = "34999990000"))
    }

    @After fun tearDown() = db.close()

    private fun loja(c: CardapioDaCasa = cardapio): LojaNoTurno = SampleRestaurante.loja(c, Instant.ofEpochMilli(agora))

    /** Conversa até o resumo, escolhendo pela opção que começa com cada texto. */
    private fun noResumo(vararg fim: String, c: CardapioDaCasa = cardapio): Pedido {
        var a: Andamento = fazerPedido(Pedido(), null, loja(c))
        for (f in listOf("Marmita", "M,", "Bife", "1 2", "Pronto", "Finalizar") + fim) {
            val opcoes = (a as Andamento.Falar).fala.opcoes
            val i = opcoes.indexOfFirst { it.texto.startsWith(f) }
            a = responder(a.pedido, listOf(if (i >= 0) "${i + 1}" else f), null, loja(c))
        }
        assertEquals(Parte.RESUMO, a.pedido.parte)
        return a.pedido
    }
    private fun entrega() = noResumo("Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com", "100")
    private fun retirada() = noResumo("Retirar", "Pix")

    private fun gravar(p: Pedido, chave: String = "k1", c: CardapioDaCasa = cardapio, quando: Long = agora) =
        runBlocking { store.gravarDoRestaurante(chave, "ana", "conversa", p, quando) { loja(c) } }
    private fun novo(r: ResultadoDaGravacao): Order = (r as ResultadoDaGravacao.Gravado).also { assertTrue(it.novo) }.pedido
    private fun quantos() = runBlocking { db.orders().ordersBetween(0L, Long.MAX_VALUE).size }

    @Test fun gravaOQueOClienteViu() = runBlocking {
        val p = entrega(); val o = novo(gravar(p)); val lido = store.order("k1")!!
        assertEquals(o, lido.order)
        assertEquals(p.visto!!.totalCents, o.totalCents); assertEquals(2_200L, o.subtotalCents); assertEquals(500L, o.deliveryFeeCents); assertEquals(10_000L, o.cashChangeForCents)
        assertEquals(listOf(1, "Ana", "34999990000", "Rua das Flores, 120", "Centro"), listOf(o.orderNumber, o.customerNameSnapshot, o.customerPhoneSnapshot, o.deliveryAddress, o.neighborhoodName))
        assertEquals(PaymentMethod.CASH, o.paymentMethod); assertEquals(agora + 40 * 60_000L, o.previsaoDe); assertEquals(agora + 60 * 60_000L, o.previsaoAte)
        val item = lido.items.single()
        assertEquals("Marmita M", item.productNameSnapshot); assertTrue(item.variantLabelSnapshot, item.variantLabelSnapshot.contains("Bife acebolado"))
        assertEquals(p.montagem.carrinho, store.ultimoDoRestaurante("ana")!!.linhas)
        val ana = db.adegaCustomers().client("ana")!!
        assertEquals("Rua das Flores, 120", ana.savedAddress); assertEquals("centro", ana.savedNeighborhoodId); assertEquals(agora, ana.lastOrderAt)
    }

    /**
     * A casa repete o nome do item enquanto o cliente confirma: o pedido grava com a categoria, e a mesma confirmação, mandada de novo depois
     * de o aplicativo cair, continua sendo o mesmo pedido.
     */
    @Test fun nomeRepetidoNaHoraDeConfirmarNaoDuplicaOPedido() = runBlocking {
        val p = entrega(); val item = cardapio.itens.first { it.id == p.montagem.carrinho.single().itemId }; val nomeDaCategoria = cardapio.categorias.first { it.id == item.categoriaId }.nome
        val repetido = cardapio.copy(categorias = cardapio.categorias + cardapio.categorias.first().copy(id = "fit", nome = "Linha leve", ordem = 99), itens = cardapio.itens + item.copy(id = "fit", categoriaId = "fit"))
        novo(gravar(p, c = repetido))
        val gravado = store.order("k1")!!.items.single()
        assertEquals("Marmita M", gravado.productNameSnapshot); assertEquals(nomeDaCategoria, JSONObject(gravado.detailsJson!!).getString("categoria"))
        assertEquals(false, (gravar(p, c = repetido) as ResultadoDaGravacao.Gravado).novo); assertEquals(1, quantos())
        // E a cópia de segurança leva e traz o campo.
        val antes = store.order("k1")!!; LocalDataTransfer(db).let { it.restoreJson(it.exportJson()) }; assertEquals(antes, store.order("k1"))
    }

    @Test fun retiradaNaoMexeNoEnderecoSalvo() = runBlocking {
        val o = novo(gravar(retirada()))
        assertEquals(Recebimento.RETIRADA, o.recebimento); assertEquals("", o.deliveryAddress); assertEquals(0L, o.deliveryFeeCents); assertNull(o.neighborhoodId)
        val ana = db.adegaCustomers().client("ana")!!; assertEquals("Rua Velha, 1", ana.savedAddress); assertEquals("jardim", ana.savedNeighborhoodId); assertEquals(agora, ana.lastOrderAt)
        val h = store.ultimoDoRestaurante("ana")!!.habitual!!; assertEquals(Recebimento.RETIRADA, h.recebimento); assertEquals(Pagamento.PIX, h.pagamento)
    }

    @Test fun enderecoQueDependiaDaLocalizacaoNaoVoltaSemEla() = runBlocking {
        val p = entrega()
        assertEquals("Rua das Flores, 120", novo(gravar(p)).let { store.ultimoDoRestaurante("ana")!!.habitual!!.endereco })
        for (st in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) store.moveStatus("k1", st, agora + 1, null)
        novo(gravar(p.copy(endereco = "120", temLocalizacao = true), "k2", quando = agora + 60_000))
        assertNull("120 de qual rua?", store.ultimoDoRestaurante("ana")!!.habitual!!.endereco)
    }

    /** Fechou na segunda, abriu na terça: a linha mostra o domingo. Cancelar a única venda do dia tira o dia dali. */
    @Test fun ultimoDiaDeVendaPulaDiaSemVenda() = runBlocking {
        val fuso = java.time.ZoneId.of("America/Sao_Paulo"); val dia = 86_400_000L
        fun inicio(em: Long) = CashierDay.window(CashierDay.businessDate(em, fuso), fuso).fromEpochMs
        assertNull("primeiro dia de uso", store.observarUltimoDiaDeVenda(inicio(agora), fuso).first())
        novo(gravar(entrega())); store.moveStatus("k1", OrderStatus.ACCEPTED, agora + 1)
        assertNull("hoje não é o dia que passou", store.observarUltimoDiaDeVenda(inicio(agora), fuso).first())
        val depois = store.observarUltimoDiaDeVenda(inicio(agora + 2 * dia), fuso)
        assertEquals(CashierDay.businessDate(agora, fuso), depois.first()!!.dia); assertEquals(listOf("k1"), depois.first()!!.pedidos.map { it.id })
        store.moveStatus("k1", OrderStatus.CANCELLED, agora + 2 * dia, "Não saiu"); assertNull(depois.first())
    }

    /** Recusado não é "último pedido": quem nunca comprou volta a "ainda sem pedido", e quem já comprou volta à compra de verdade. */
    @Test fun pedidoCanceladoNaoFicaComoOUltimoDoCliente() = runBlocking {
        novo(gravar(entrega())); assertEquals(agora, db.dao().client("ana")!!.lastOrderAt)
        store.moveStatus("k1", OrderStatus.CANCELLED, agora + 1, "Trote"); assertNull(db.dao().client("ana")!!.lastOrderAt)
        novo(gravar(entrega(), "k2", quando = agora + 60_000)); store.moveStatus("k2", OrderStatus.ACCEPTED, agora + 70_000); store.moveStatus("k2", OrderStatus.OUT_FOR_DELIVERY, agora + 80_000); store.moveStatus("k2", OrderStatus.DELIVERED, agora + 90_000)
        novo(gravar(retirada(), "k3", quando = agora + 120_000))
        store.moveStatus("k3", OrderStatus.CANCELLED, agora + 130_000, "Acabou"); assertEquals(agora + 60_000, db.dao().client("ana")!!.lastOrderAt)
        assertEquals("o pedido encerrado hoje aparece hoje", listOf("k3", "k1"), db.orders().ordersSinceFlow(agora + 1).first().map { it.id }.filter { it != "k2" })
    }

    /** Pediu em "Outro bairro" e depois a casa cadastrou o bairro dele, com outra taxa: ele escolhe na lista uma vez. */
    @Test fun outroBairroVoltaAPerguntarDepoisQueACasaCadastraBairro() = runBlocking {
        val cidade = loja().copy(bairros = loja().bairros + Bairro(OUTRO_BAIRRO, "Outro bairro", 900))
        val p = entrega().copy(bairroId = OUTRO_BAIRRO)
        assertTrue(runCatching { store.gravarDoRestaurante("k1", "ana", "conversa", p.copy(visto = p.visto!!.copy(taxaCents = 900, totalCents = 3_100)), agora) { cidade } }.getOrThrow() is ResultadoDaGravacao.Gravado)
        assertEquals(OUTRO_BAIRRO, store.ultimoDoRestaurante("ana")!!.habitual!!.bairroId)
        db.dao().saveClient(db.dao().client("ana")!!.copy(savedNeighborhoodId = null))
        assertNull(store.ultimoDoRestaurante("ana")!!.habitual!!.bairroId)
    }

    /** "Não entregamos aí": a casa recusou o segundo, e o "igual à última vez" é o do primeiro, com o bairro e a taxa dele. */
    @Test fun pedidoRecusadoNaoViraIgualAUltimaVez() = runBlocking {
        novo(gravar(entrega()))
        for (st in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) store.moveStatus("k1", st, agora + 1, null)
        novo(gravar(noResumo("Entregar", "Jardim", "Rua Longe, 9", "Está certo", "Pix"), "k2", quando = agora + 60_000))
        store.moveStatus("k2", OrderStatus.CANCELLED, agora + 120_000, "Não entregamos nesse endereço")
        val h = store.ultimoDoRestaurante("ana")!!.habitual!!
        assertEquals("centro", h.bairroId); assertEquals("Rua das Flores, 120", h.endereco)

        // O Pix recusado continua sendo achado depois de um pedido novo, e só dentro do prazo.
        novo(gravar(entrega(), "k3", quando = agora + 180_000))
        assertNull("o mais novo não foi cancelado", store.lastOrderIfCancelled("ana", agora))
        assertEquals("k2", store.lastCancelledPixOrder("ana", agora)!!.id)
        assertNull(store.lastCancelledPixOrder("ana", agora + 120_001)); assertNull(store.lastCancelledPixOrder("outra", agora))
    }

    /** Dinheiro com metade no Pix, cancelado: também pode ter dinheiro a devolver. O mais novo cancelado, dividido sem Pix, não toma o lugar dele. */
    @Test fun canceladoComParteNoPixEAchado() = runBlocking {
        fun cancela(chave: String, recado: String, depois: Long) = runBlocking { novo(gravar(entrega().copy(observacao = recado), chave, quando = agora + depois)); store.moveStatus(chave, OrderStatus.CANCELLED, agora + depois + 1_000, "Acabou") }
        cancela("k1", "metade no pix e metade em dinheiro", 0L); cancela("k2", "metade no cartão e metade em dinheiro", 60_000L); cancela("k3", "sem cebola", 120_000L)
        assertEquals("k1", store.lastCancelledPixOrder("ana", agora)!!.id); assertEquals(listOf("k1"), store.pixCancelados("ana", agora).map { it.id }); assertNull(store.lastCancelledPixOrder("ana", agora + 1_001))
        cancela("k4", "a Maria paga no pix", 180_000L); assertEquals(listOf("k4", "k1"), store.pixCancelados("ana", agora).map { it.id }); assertEquals("k4", store.lastCancelledPixOrder("ana", agora)!!.id)
    }

    @Test fun aMesmaConfirmacaoDuasVezesGravaUma() {
        val p = entrega(); novo(gravar(p))
        val outra = gravar(p) as ResultadoDaGravacao.Gravado; assertEquals(false, outra.novo); assertEquals(1, outra.pedido.orderNumber); assertEquals(1, quantos())
        assertEquals("a mesma chave com outro conteúdo não passa por igual", ResultadoDaGravacao.ChaveUsada, gravar(retirada())); assertEquals(1, quantos())
        // Mesmos itens e mesmo total, e ainda assim outro pedido.
        for (fim in listOf(arrayOf("Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Pix"), arrayOf("Entregar", "Centro", "Rua das Flores, 122", "Está certo", "Dinheiro, com", "100"), arrayOf("Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com", "50"))) {
            assertEquals(fim.toList().toString(), ResultadoDaGravacao.ChaveUsada, gravar(noResumo(*fim)))
        }
        assertEquals(ResultadoDaGravacao.ChaveUsada, gravar(p.copy(observacao = "sem talher"))); assertEquals(1, quantos())
    }

    @Test fun confirmacoesAoMesmoTempoGravamUma() = runBlocking {
        val p = entrega()
        val r = List(6) { async(Dispatchers.Default) { store.gravarDoRestaurante("k1", "ana", "conversa", p, agora) { loja() } } }.awaitAll()
        assertEquals(1, r.count { (it as ResultadoDaGravacao.Gravado).novo }); assertEquals(1, quantos())
    }

    @Test fun oQueMudouDepoisDoResumoNaoGravaENaoPulaNumero() {
        val p = entrega()
        val maisCara = cardapio.copy(opcoes = cardapio.opcoes.map { if (it.precoCents == 2_200L) it.copy(precoCents = 2_300L) else it })
        assertEquals(ResultadoDaGravacao.Mudou, gravar(p, c = maisCara)); assertEquals(0, quantos())
        assertEquals("Rua Velha, 1", runBlocking { db.adegaCustomers().client("ana")!!.savedAddress })
        assertEquals("o número não pulou", 1, novo(gravar(p)).orderNumber)
    }

    @Test fun clienteNovoTemUmPedidoAbertoPorVez() = runBlocking {
        novo(gravar(entrega()))
        assertEquals(ResultadoDaGravacao.LimiteDeAbertos(1), gravar(retirada(), "k2"))
        for (s in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) store.moveStatus("k1", s, agora + 1, null)
        assertEquals(2, novo(gravar(retirada(), "k2")).orderNumber)
        assertEquals("quem já recebeu pode ter dois", 3, novo(gravar(entrega(), "k3")).orderNumber)
    }

    @Test fun semClienteNaoGrava() = runBlocking {
        val p = entrega()
        assertEquals(ResultadoDaGravacao.SemCliente, store.gravarDoRestaurante("k1", "ninguem", null, p, agora) { loja() })
        db.dao().saveClient(db.adegaCustomers().client("ana")!!.copy(nameConfirmed = false))
        assertEquals(ResultadoDaGravacao.SemCliente, gravar(p)); assertEquals(0, quantos())
    }

    @Test fun apagarDadosLimpaAObservacao() = runBlocking {
        novo(gravar(entrega().copy(observacao = "campainha da Ana, fundos", temLocalizacao = true))); assertTrue(store.order("k1")!!.order.hasLocationPin)
        for (s in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) store.moveStatus("k1", s, agora + 1, null)
        assertEquals(agora, db.adegaCustomers().client("ana")!!.lastOrderAt)
        db.orders().anonymizeClosedOrdersForClient("ana", "Cliente removido"); db.adegaCustomers().anonymizeClient("ana", "Cliente removido", agora + 2)
        assertNull("a hora ligaria a conversa ao pedido", db.adegaCustomers().client("ana")!!.lastOrderAt)
        val o = store.order("k1")!!.order; assertEquals("", o.observacao); assertEquals("", o.deliveryAddress); assertEquals(false, o.hasLocationPin); assertEquals("a conta fica", 2_700L, o.totalCents)
    }

    @Test fun pedidoAbertoDeQuemApagouLimpaAoFechar() = runBlocking {
        novo(gravar(entrega().copy(observacao = "campainha da Ana")))
        db.dao().saveClient(db.adegaCustomers().client("ana")!!.copy(anonymizedAt = agora))
        store.moveStatus("k1", OrderStatus.CANCELLED, agora + 1, "teste")
        assertEquals("", store.order("k1")!!.order.observacao)
    }

    private suspend fun entregar(chave: String = "k1") { for (s in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) assertTrue(store.moveStatus(chave, s, agora + 1, null) is StatusChangeResult.Moved) }
    private suspend fun resumo() = ZoneId.of("America/Sao_Paulo").let { z -> summarizeOrders(store.ordersBetween(0L, Long.MAX_VALUE), CashierDay.businessDate(agora, z), z) }

    /** O troco fica guardado na conversa e fora do pedido; a mesma confirmação mandada de novo continua sendo o mesmo pedido. */
    @Test fun pagamentoDivididoGravaSemTrocoEUmaVezSo() = runBlocking {
        val p = entrega().copy(observacao = "2 no pix e 2 em dinheiro, troco pra 50"); assertEquals(10_000L, p.trocoCents)
        val o = novo(gravar(p)); assertNull(o.cashChangeForCents); assertEquals(PaymentMethod.CASH, o.paymentMethod); assertEquals(p.observacao, o.observacao); assertEquals(1, quantos())
        val denovo = gravar(p) as ResultadoDaGravacao.Gravado; assertFalse(denovo.novo); assertEquals(o, denovo.pedido); assertEquals(1, quantos())
    }

    @Test fun trocarOPagamentoMudaSoAFormaEApagaOTroco() = runBlocking {
        novo(gravar(entrega())); entregar(); novo(gravar(retirada(), "k2")); entregar("k2")
        val antes = store.order("k1")!!; val caixa = resumo()
        assertEquals(PaymentMethod.CASH, antes.order.paymentMethod); assertTrue(antes.order.cashChangeForCents != null)

        assertTrue(store.trocarPagamento("k1", PaymentMethod.CARD) is StatusChangeResult.Moved)
        assertEquals("só a forma muda", antes.copy(order = antes.order.copy(paymentMethod = PaymentMethod.CARD, cashChangeForCents = null)), store.order("k1"))
        assertTrue(store.trocarPagamento("k2", PaymentMethod.CASH) is StatusChangeResult.Moved)
        val depois = resumo()
        assertEquals(caixa.cashierTotalCents, depois.cashierTotalCents); assertEquals(caixa.cashierOrderCount, depois.cashierOrderCount)
        val (k1, k2) = antes.order.totalCents to store.order("k2")!!.order.totalCents
        assertEquals(mapOf(PaymentMethod.PIX to PaymentTotals(1, k2), PaymentMethod.CARD to PaymentTotals(0, 0L), PaymentMethod.CASH to PaymentTotals(1, k1)), caixa.byPayment)
        assertEquals(mapOf(PaymentMethod.PIX to PaymentTotals(0, 0L), PaymentMethod.CARD to PaymentTotals(1, k1), PaymentMethod.CASH to PaymentTotals(1, k2)), depois.byPayment)
        assertEquals("repetir o último segue a forma corrigida", Pagamento.CARTAO, store.order("k1")!!.comoUltimo().habitual!!.pagamento)

        // O segundo toque da pressa e um pedido que não existe.
        assertTrue(store.trocarPagamento("k1", PaymentMethod.CARD) is StatusChangeResult.Unchanged)
        assertEquals(StatusChangeResult.NotFound, store.trocarPagamento("nada", PaymentMethod.CARD))
        // Tocar na forma atual não apaga o troco que estava certo.
        novo(gravar(entrega(), "k3")); entregar("k3")
        assertTrue(store.trocarPagamento("k3", PaymentMethod.CASH) is StatusChangeResult.Unchanged); assertTrue(store.order("k3")!!.order.cashChangeForCents != null)
    }

    @Test fun soPedidoEntregueTrocaOPagamento() = runBlocking {
        novo(gravar(entrega()))
        for (s in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
            if (s != OrderStatus.NEW) store.moveStatus("k1", s, agora + 1, null)
            val antes = store.order("k1"); assertTrue("$s", store.trocarPagamento("k1", PaymentMethod.PIX) is StatusChangeResult.NotAllowed); assertEquals("$s", antes, store.order("k1"))
        }
        store.moveStatus("k1", OrderStatus.CANCELLED, agora + 2, "teste")
        assertTrue(store.trocarPagamento("k1", PaymentMethod.PIX) is StatusChangeResult.NotAllowed)
    }

    @Test fun depoisDaTrocaACopiaAFilaEOApagarContinuamFuncionando() = runBlocking {
        novo(gravar(entrega())); entregar(); store.trocarPagamento("k1", PaymentMethod.CARD); val trocado = store.order("k1")!!
        val copia = LocalDataTransfer(db).exportJson(); store.trocarPagamento("k1", PaymentMethod.PIX)
        LocalDataTransfer(db).restoreJson(copia); assertEquals(trocado, store.order("k1"))
        // De volta à fila e entregue de novo, com a forma corrigida.
        assertEquals(PaymentMethod.CARD, (store.voltarParaAFila("k1", agora + 3) as StatusChangeResult.Moved).order.paymentMethod)
        assertTrue(store.trocarPagamento("k1", PaymentMethod.PIX) is StatusChangeResult.NotAllowed)
        assertTrue(store.moveStatus("k1", OrderStatus.DELIVERED, agora + 4, null) is StatusChangeResult.Moved)
        // Cliente apagado: a conta ainda se corrige, e nenhum dado dele volta.
        db.orders().anonymizeClosedOrdersForClient("ana", "Cliente removido"); val limpo = store.order("k1")!!
        assertTrue(store.trocarPagamento("k1", PaymentMethod.CASH) is StatusChangeResult.Moved)
        assertEquals(limpo.copy(order = limpo.order.copy(paymentMethod = PaymentMethod.CASH)), store.order("k1"))
    }

    @Test fun copiaDeSegurancaLevaETrazOPedido() = runBlocking {
        novo(gravar(entrega().copy(observacao = "sem talher"))); val antes = store.order("k1")!!
        val copia = LocalDataTransfer(db).exportJson()
        LocalDataTransfer(db).restoreJson(copia); assertEquals(antes, store.order("k1"))
        // Arquivo antigo, sem os campos novos.
        val velha = JSONObject(copia); val tabelas = velha.getJSONObject("tables")
        tabelas.getJSONArray("orders").getJSONObject(0).let { o -> for (k in listOf("recebimento", "observacao", "previsaoDe", "previsaoAte")) assertTrue(k, o.remove(k) != null) }
        assertTrue(tabelas.getJSONArray("order_items").getJSONObject(0).remove("detailsJson") != null)
        LocalDataTransfer(db).restoreJson(velha.toString())
        val o = store.order("k1")!!; assertEquals(Recebimento.ENTREGA, o.order.recebimento); assertEquals("", o.order.observacao); assertNull(o.order.previsaoDe); assertNull(o.items.single().detailsJson)
        assertEquals("a linha que não abre vira aviso", listOf("Marmita M"), store.ultimoDoRestaurante("ana")!!.perdidas)
    }
}
