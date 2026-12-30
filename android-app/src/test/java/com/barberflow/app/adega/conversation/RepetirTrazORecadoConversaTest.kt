package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.ui.OrderMessages
import com.barberflow.app.cardapio.ALERGIA_DITA
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.falaDeRestricao
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Os quatro caminhos do Repetir, com o banco de verdade. Cada mensagem lê o estado gravado pela anterior, como se o aplicativo tivesse
 * morrido entre uma e outra.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RepetirTrazORecadoConversaTest {
    private val aviso = "Trouxe também a observação do último pedido. Se mudou, mande *2* para completar ou apagar."
    private val mantive = "Mantive a observação que você já tinha escrito. Se mudou, mande *2* para completar ou apagar."
    private val camarao = "sou alérgica a camarão, tocar no 12"
    private val naoReconhecida = "Tenho lúpus, nada de verdura crua pra mim"

    private lateinit var db: AppDatabase
    private lateinit var store: OrderStore
    private var agora = Instant.parse("2026-12-25T15:00:00Z").toEpochMilli()
    private var cardapio: CardapioDaCasa = SampleRestaurante.cardapio("marmita")
    private var chaves = 0
    private val conversa = ConversaDoRestaurante { "k${++chaves}" }
    private var gravado = ""
    private var fala = ""
    private val efeitos = mutableListOf<OrderEffect>()

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).allowMainThreadQueries().build()
        store = OrderStore(db)
        db.dao().saveClient(ClientEntity(id = "ana", name = "Ana Teste", phone = "", nameConfirmed = true, createdAt = 1L))
        comeca()
    }

    @After fun tearDown() = db.close()

    private val s: OrderConversationState get() = OrderStateCodec.decode(gravado) { "nova" }
    private fun comeca() { gravado = OrderStateCodec.encode(OrderConversationState(orderKey = "c${++chaves}")); efeitos.clear() }

    /** O começo do texto da opção, ou o que ele digitou. */
    private fun diz(vararg falas: String) = runBlocking {
        for (f in falas) {
            val numero = fala.lines().map(Estilo::semEnfeite).firstOrNull { Regex("\\d+ .*").matches(it) && it.substringAfter(' ').startsWith(f) }?.substringBefore(' ')
            val loja = SampleRestaurante.loja(cardapio, Instant.ofEpochMilli(agora))
            val ctx = AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer(), now = agora).copy(loja = loja, ultimo = store.ultimoDoRestaurante("ana"))
            when (val d = conversa.responder(s, OrderInput(numero ?: f, MediaKind.TEXT), ctx)) {
                is OrderDecision.Reply -> { gravado = OrderStateCodec.encode(d.next); fala = (d.reply as OrderReply.Texto?)?.corpo.orEmpty(); efeitos += d.effects }
                is OrderDecision.GravarPedido -> {
                    val r = store.gravarDoRestaurante(d.state.orderKey, "ana", null, d.state.pedido, agora) { loja }
                    assertTrue("$r", r is ResultadoDaGravacao.Gravado); ultimaChave = d.state.orderKey; fala = ""
                }
                else -> error("$d")
            }
        }
    }
    private var ultimaChave = ""

    private fun ultimo() = runBlocking { store.order(ultimaChave)!! }

    /** Um pedido entregue com [recado], e a conversa nova três dias depois. */
    private fun jaPediu(recado: String) {
        diz("oi", "Fazer pedido", "Marmita", "M,", "Bife", "1 2", "Pronto", "Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Pix")
        assertEquals(Parte.RESUMO, s.pedido.parte); gravado = OrderStateCodec.encode(s.copy(pedido = s.pedido.copy(observacao = recado))); diz("Confirmar")
        runBlocking { for (st in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) store.moveStatus(ultimaChave, st, agora + 1, null) }
        assertEquals(recado, ultimo().order.observacao)
        agora += 3 * 86_400_000L; comeca()
    }

    private fun aCasaNaoFoiChamada() { assertFalse(s.step == OrderStep.HANDOFF); assertEquals(null, s.alergiaEm); assertEquals(emptyList<OrderEffect>(), efeitos) }
    private fun cozinha() = OrderMessages.kitchenText(ultimo(), SampleRestaurante.FUSO)

    private fun chegaACozinhaSemChamarACasa(recado: String) {
        jaPediu(recado)
        for (pede in listOf("Repetir o último", "o mesmo de sempre")) {
            comeca(); diz("oi", pede, "Sim"); assertEquals(Parte.RESUMO, s.pedido.parte)
            assertTrue(fala, fala.startsWith("$aviso\n\n📋 *Confira seu pedido*")); assertTrue(fala, "\nObservação: $recado\n" in fala); aCasaNaoFoiChamada()
            println("--- RESUMO ($pede)\n$fala")
            diz("Confirmar"); aCasaNaoFoiChamada(); assertEquals(recado, ultimo().order.observacao)
            assertTrue(cozinha(), cozinha().endsWith("*OBS DO CLIENTE: $recado*")); println("--- COZINHA\n${cozinha()}")
        }
    }

    @Test fun peloMenuEPorEscritoORecadoChegaAoResumoEACozinhaSemChamarACasa() = chegaACozinhaSemChamarACasa(camarao)

    /** O recado que volta com o Repetir também divide a conta: quem entrega não lê que não há o que cobrar. */
    @Test fun oRepetirTrazAContaDividida() {
        val recado = "a Maria paga na entrega"; jaPediu(recado); diz("oi", "Repetir o último", "Sim")
        assertEquals(Parte.RESUMO, s.pedido.parte); assertTrue(fala, "💳 Pagamento dividido, como está na observação.\n🕐 Previsão: 40 a 60 min\nObservação: $recado\n" in fala)
        diz("Confirmar"); assertEquals(recado, ultimo().order.observacao)
        val entregador = OrderMessages.courierText(ultimo(), false, SampleRestaurante.FUSO); assertFalse(entregador, "R$ 0,00" in entregador); assertTrue(entregador, recado in entregador)
    }

    @Test fun oQueORoboNaoReconheceComoSaudeChegaIgual() {
        assertFalse(ALERGIA_DITA.containsMatchIn(normalizeCommand(naoReconhecida)) || falaDeRestricao(normalizeCommand(naoReconhecida)))
        chegaACozinhaSemChamarACasa(naoReconhecida)
    }

    /** Largou o carrinho com o recado escrito, e o último pedido não tinha observação: o que ele disse chega à cozinha. */
    @Test fun oRecadoDoCarrinhoLargadoFicaMesmoSemOUltimoTer() {
        jaPediu(""); diz("oi", "Fazer pedido", "Marmita", "M,", "Frango", "1 2", "Pronto", "Finalizar", "Sim", "2", naoReconhecida); assertEquals(fala, naoReconhecida, s.pedido.observacao)
        diz("0", "Repetir o último", "Sim"); assertEquals(fala, Parte.RESUMO, s.pedido.parte); assertTrue("é o carrinho do último: $fala", "*1x Marmita M*\n_Bife" in fala)
        assertTrue(fala, fala.startsWith("$mantive\n\n📋 *Confira seu pedido*")); assertTrue(fala, "\nObservação: $naoReconhecida\n" in fala); aCasaNaoFoiChamada(); println("--- MANTIVE\n$fala")
        diz("Confirmar"); aCasaNaoFoiChamada(); assertEquals(naoReconhecida, ultimo().order.observacao); assertTrue(cozinha(), cozinha().endsWith("*OBS DO CLIENTE: $naoReconhecida*"))
    }

    @Test fun completarORecadoCompridoChegaACozinha() {
        val longo = "$naoReconhecida, ".padEnd(190, 'x'); jaPediu(longo); diz("oi", "Repetir o último", "Sim", "2", "sem cebola")
        assertEquals(fala, Parte.RESUMO, s.pedido.parte); assertTrue(fala, "\nObservação: $longo; sem cebola\n" in fala); assertFalse(fala, aviso in fala)
        diz("Confirmar"); assertTrue(cozinha(), cozinha().endsWith("*OBS DO CLIENTE: $longo; sem cebola*"))
    }

    @Test fun apagarNoResumoTiraDoPedidoGravado() {
        jaPediu(camarao); diz("oi", "Repetir o último", "Sim", "2", "1"); assertFalse(fala, aviso in fala || "camarão" in fala)
        diz("Confirmar"); assertEquals("", ultimo().order.observacao); assertFalse(cozinha(), "OBS" in cozinha())
    }

    @Test fun comItemQueMudouECarrinhoComecadoORecadoVemDepoisDoCarrinho() {
        jaPediu(camarao)
        cardapio = cardapio.copy(opcoes = cardapio.opcoes.map { if (it.precoCents == 2_200L) it.copy(precoCents = 2_500L) else it })
        // Carrinho começado, com recado dele: o repetido toma o lugar do carrinho, e o recado fica.
        diz("oi", "Fazer pedido", "Marmita", "G,", "Bife", "1 2", "Pronto"); gravado = OrderStateCodec.encode(s.copy(pedido = s.pedido.copy(observacao = "tocar a campainha")))
        diz("0", "Repetir o último"); assertEquals(Tela.CARRINHO, s.pedido.montagem.tela); assertTrue(fala, "mudou de R$ 22,00 para R$ 25,00" in fala); assertFalse(fala, aviso in fala)
        assertEquals(1, s.pedido.montagem.carrinho.size)
        diz("Finalizar", "Sim"); assertTrue(fala, fala.startsWith(aviso)); assertTrue(fala, "\nObservação: tocar a campainha; $camarao\n" in fala); aCasaNaoFoiChamada()
    }

    /** Dita no menu, antes de "Repetir": a mesma alergia entra uma vez só, e a nova soma à do último. */
    @Test fun alergiaDitaAntesDeRepetirNaoDuplica() {
        jaPediu(camarao)
        for ((dita, linha) in listOf(camarao to camarao, "tenho alergia a amendoim" to "tenho alergia a amendoim; $camarao")) {
            comeca(); diz("oi", dita, dita); assertEquals(dita, s.pedido.observacao)
            gravado = OrderStateCodec.encode(OrderConversationState(orderKey = "volta${++chaves}", pedido = s.pedido.guardado()))
            diz("oi", "Repetir o último", "Sim"); assertEquals(fala, Parte.RESUMO, s.pedido.parte); assertTrue(fala, "\nObservação: $linha\n" in fala)
        }
    }

    @Test fun alergiaEscritaNestaConversaContinuaChamandoACasaEOsDoisEntram() {
        jaPediu(camarao); diz("oi", "Repetir o último", "Sim"); aCasaNaoFoiChamada()
        diz("tenho alergia a amendoim"); assertEquals(OrderStep.HANDOFF, s.step); assertTrue("$efeitos", efeitos.isNotEmpty())
        assertTrue(s.pedido.observacao, camarao in s.pedido.observacao && "tenho alergia a amendoim" in s.pedido.observacao)
        // A casa atendeu e o robô voltou com o carrinho guardado (`retomarOuApagar`): o recado já é outro, e o aviso do último não reaparece.
        gravado = OrderStateCodec.encode(OrderConversationState(orderKey = "volta", pedido = s.pedido.guardado()))
        diz("oi", "Fazer pedido", "Finalizar"); if (s.pedido.parte == Parte.CONFERE_ENDERECO) diz("Está certo")
        assertEquals(fala, Parte.RESUMO, s.pedido.parte); assertFalse(fala, aviso in fala); assertTrue(fala, "amendoim" in fala && "camarão" in fala)
    }
}
