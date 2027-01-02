package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.ui.OrderMessages
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.isWaitingForStoreNow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Testes ponta a ponta da Caça 77 com Room real, coordenador de rajada e máquina de conversa:
 * 1) "vou pagar no dinheiro" / "em espécie" na observação;
 * 2) rajada na observação com alteração de pedido ou pagamento;
 * 3) correção ou cancelamento de troco em rajada na observação;
 * 4) rajada logo após endereço completo em CONFERE_ENDERECO (e contraexemplos de complementos reais).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RajadaFechamentoCaca77Test : RestauranteWhatsAppHarness() {

    override val dbName: String = "restaurante-caca77.db"

    private suspend fun reachSummaryInCash(comTrocoValor: String? = null) {
        reachCart()
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1")) {
            assertEquals("passo '$input'", SendResult.Sent, say(input))
        }
        assertEquals(Parte.PAGAMENTO, pedido().parte)
        val alvo = if (comTrocoValor == null) "Dinheiro, sem troco" else "Dinheiro, com troco"
        val numero = fake.sent.last().second.lines().map(Estilo::semEnfeite).first { it.endsWith(alvo) }.substringBefore(' ')
        assertEquals(SendResult.Sent, say(numero))
        if (comTrocoValor != null) {
            assertEquals(Parte.TROCO, pedido().parte)
            assertEquals(SendResult.Sent, say(comTrocoValor))
        }
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals(Pagamento.DINHEIRO, pedido().pagamento)
    }

    private suspend fun reachAddressPrompt() {
        reachCart()
        assertEquals(SendResult.Sent, say("1")) // Fechar -> Bairro
        assertEquals(SendResult.Sent, say("1")) // Centro -> Endereço
        assertEquals(Parte.ENDERECO, pedido().parte)
    }

    /** A correção do pedido, antes ou depois da rua e na mesma rajada, não entra no endereço que o entregador lê. */
    @Test
    fun `order correction sent together with the street never joins the address`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (falas in listOf(
            listOf("Rua das Flores, 120", "na verdade são dois"), listOf("Rua das Flores, 120", "na verdade são 2"), listOf("Rua das Flores", "são 2"),
            listOf("na verdade são 2", "Rua das Flores, 120"), listOf("Rua das Flores, 120", "não quero mais"), listOf("esquece", "Rua das Flores, 120"), listOf("Rua das Flores, 120", "deixa quieto"),
        )) {
            reachAddressPrompt()
            baloes(*falas.toTypedArray())
            assertEquals("$falas: ${fake.sent.last().second}", Parte.CONFERE_ENDERECO, pedido().parte)
            assertEquals("$falas", falas.first { "Rua" in it }, pedido().endereco)
            assertEquals("$falas: nada vira recado", "", pedido().observacao)
            assertEquals(SendResult.Sent, say("cancelar"))
        }
        reachAddressPrompt()
        baloes("Av 7", "na verdade são 2")
        assertEquals(fake.sent.last().second, Parte.ENDERECO, pedido().parte)
        assertNull(pedido().endereco)
        assertTrue(fake.sent.last().second, "faça isso no resumo" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("cancelar"))
        // O número da casa corrigido continua chegando ao entregador.
        reachAddressPrompt()
        baloes("Rua das Flores, 54", "na verdade é no 45")
        assertEquals("Rua das Flores, 54, na verdade é no 45", pedido().endereco)
        assertEquals(SendResult.Sent, say("cancelar"))
        reachAddressPrompt()
        baloes("Rua das Flores", "120")
        assertEquals("Rua das Flores, 120", pedido().endereco)
    }

    // ---- 1. "vou pagar no dinheiro" na Parte.OBSERVACAO

    @Test
    fun `vou pagar no dinheiro in observation does not save note or trigger split payment`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (fala in listOf("vou pagar no dinheiro", "vou pagar em dinheiro", "pago em dinheiro", "vou pagar em espécie")) {
            reachSummary()
            assertEquals(SendResult.Sent, say("2"))
            assertEquals(Parte.OBSERVACAO, pedido().parte)
            assertEquals(SendResult.Sent, say(fala))
            assertEquals(fala, Parte.RESUMO, pedido().parte)
            assertEquals(fala, Pagamento.PIX, pedido().pagamento)
            assertEquals(fala, "", pedido().observacao)
            assertTrue(fala, "mande 4 no resumo" in fake.sent.last().second)
            assertFalse(fala, "Pagamento dividido" in fake.sent.last().second)
            assertEquals(SendResult.Sent, say("cancelar"))
        }

        // Contraexemplo: pagamento dividido continua entrando no recado.
        reachSummary()
        assertEquals(SendResult.Sent, say("2"))
        assertEquals(SendResult.Sent, say("metade no pix e metade no dinheiro"))
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("metade no pix e metade no dinheiro", pedido().observacao)
        assertTrue(fake.sent.last().second, "Pagamento dividido" in fake.sent.last().second)
    }

    // ---- 2. Rajada na Parte.OBSERVACAO com alteração de pedido ou pagamento

    @Test
    fun `burst in observation with order change or payment change preserves first note and answers properly`() = runBlocking<Unit> {
        seedCasaDaPraca()
        // "sem cebola" + alteração de pedido
        for (segundo in listOf("quero mais uma marmita", "mudar o pedido")) {
            reachSummary()
            assertEquals(SendResult.Sent, say("2"))
            baloes("sem cebola", segundo)
            assertEquals(segundo, Parte.RESUMO, pedido().parte)
            assertEquals(segundo, "sem cebola", pedido().observacao)
            assertEquals(segundo, 1, pedido().montagem.carrinho.size)
            assertTrue("$segundo: ${fake.sent.last().second}", "Para mudar o pedido, mande 3." in fake.sent.last().second)
            assertFalse(isWaitingForStoreNow(db, chat))
            assertEquals(SendResult.Sent, say("cancelar"))
        }

        // "sem cebola" + alteração de pagamento no Pix (cartão, dinheiro) e no Dinheiro (muda pra pix)
        for (segundo in listOf("vou pagar no cartão", "vou pagar no dinheiro", "muda pra pix")) {
            reachSummary()
            assertEquals(SendResult.Sent, say("2"))
            baloes("sem cebola", segundo)
            assertEquals(segundo, Parte.RESUMO, pedido().parte)
            assertEquals(segundo, "sem cebola", pedido().observacao)
            assertEquals(segundo, Pagamento.PIX, pedido().pagamento)
            assertTrue("$segundo: ${fake.sent.last().second}", "mande 4 no resumo" in fake.sent.last().second)
            assertFalse("$segundo: ${fake.sent.last().second}", "Pagamento dividido" in fake.sent.last().second)
            assertEquals(SendResult.Sent, say("cancelar"))
        }

        // Em dinheiro: "sem cebola" + "muda pra pix" preserva "sem cebola" e mantém dinheiro.
        reachSummaryInCash()
        assertEquals(SendResult.Sent, say("2"))
        baloes("sem cebola", "muda pra pix")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("sem cebola", pedido().observacao)
        assertEquals(Pagamento.DINHEIRO, pedido().pagamento)
        assertTrue(fake.sent.last().second, "mande 4 no resumo" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("cancelar"))

        // "tira a coca" com Coca no carrinho também preserva "sem cebola" e ensina a mudar o pedido.
        val comCoca = CardapioDaCasa(
            cardapios = listOf(Cardapio(id = "almoco", nome = "Almoço", tipo = TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria(id = "pratos", cardapioId = "almoco", nome = "Pratos do dia")),
            itens = listOf(
                Item(id = "feijoada", categoriaId = "pratos", nome = "Feijoada completa", precoCents = 3_500L, ordem = 0),
                Item(id = "coca", categoriaId = "pratos", nome = "Coca-Cola lata", precoCents = 600L, ordem = 1),
            ),
        )
        val turnos = (1..7).map { Turno("almoco-$it", "almoco", it, 360, 360, 1_800) }
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> comCoca to turnos })
        // Oi -> 1 Pedir -> 1 Feijoada -> 2 Pedir mais -> 2 Coca -> 1 Fechar -> 1 Centro -> Rua -> 1 Está certo -> 1 Pix -> 2 Obs
        for (step in listOf("Oi", "1", "1", "2", "2", "1", "1", "Rua das Flores, 120", "1", "1", "2")) {
            assertEquals("passo '$step'", SendResult.Sent, say(step))
        }
        assertEquals(Parte.OBSERVACAO, pedido().parte)
        assertEquals(2, pedido().montagem.carrinho.size)
        baloes("sem cebola", "tira a coca")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("sem cebola", pedido().observacao)
        assertEquals(2, pedido().montagem.carrinho.size)
        assertTrue(fake.sent.last().second, "Para mudar o pedido, mande 3." in fake.sent.last().second)
    }

    // ---- 3. Corrigir ou cancelar troco em rajada na Parte.OBSERVACAO

    @Test
    fun `burst in observation replaces or cancels change while keeping food notes`() = runBlocking<Unit> {
        seedCasaDaPraca()

        // "troco pra 100" + "troco pra 50" -> substitui para 50
        reachSummaryInCash()
        assertEquals(SendResult.Sent, say("2"))
        baloes("troco pra 100", "troco pra 50")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("", pedido().observacao)
        assertTrue(pedido().comTroco)
        assertEquals(5_000L, pedido().trocoCents)
        assertEquals(SendResult.Sent, say("cancelar"))

        // "troco pra 100" + "sem troco" -> cancela o troco
        reachSummaryInCash()
        assertEquals(SendResult.Sent, say("2"))
        baloes("troco pra 100", "sem troco")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("", pedido().observacao)
        assertFalse(pedido().comTroco)
        assertNull(pedido().trocoCents)
        assertEquals(SendResult.Sent, say("cancelar"))

        // Vice-versa: "sem troco" + "troco pra 100" (partindo de dinheiro com troco 50)
        reachSummaryInCash(comTrocoValor = "50")
        assertEquals(SendResult.Sent, say("2"))
        baloes("sem troco", "troco pra 100")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("", pedido().observacao)
        assertTrue(pedido().comTroco)
        assertEquals(10_000L, pedido().trocoCents)
        assertEquals(SendResult.Sent, say("cancelar"))

        // Vice-versa partindo de dinheiro sem troco: "sem troco" + "troco pra 50"
        reachSummaryInCash()
        assertEquals(SendResult.Sent, say("2"))
        baloes("sem troco", "troco pra 50")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("", pedido().observacao)
        assertTrue(pedido().comTroco)
        assertEquals(5_000L, pedido().trocoCents)
        assertEquals(SendResult.Sent, say("cancelar"))

        // Com recado de comida junto: preserva o recado ao trocar ou cancelar o troco.
        reachSummaryInCash()
        assertEquals(SendResult.Sent, say("2"))
        baloes("sem cebola, troco pra 100", "troco pra 50")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("sem cebola", pedido().observacao)
        assertEquals(5_000L, pedido().trocoCents)
        assertEquals(SendResult.Sent, say("cancelar"))

        reachSummaryInCash()
        assertEquals(SendResult.Sent, say("2"))
        baloes("sem cebola, troco pra 100", "sem troco")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("sem cebola", pedido().observacao)
        assertFalse(pedido().comTroco)
        assertNull(pedido().trocoCents)
        assertEquals(SendResult.Sent, say("cancelar"))

        // Três balões: recado + troco 100 + correção para 50
        reachSummaryInCash()
        assertEquals(SendResult.Sent, say("2"))
        baloes("sem cebola", "troco pra 100", "troco pra 50")
        assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals("sem cebola", pedido().observacao)
        assertEquals(5_000L, pedido().trocoCents)
    }

    // ---- 4. Rajada logo após endereço completo em Parte.CONFERE_ENDERECO

    @Test
    fun `burst after complete address separates kitchen note, change, payment and extra item without polluting deliveryAddress`() = runBlocking<Unit> {
        seedCasaDaPraca()

        // Recados de cozinha ("sem bacon", "sem cebola", "manda talher"): vão para a observação da cozinha e NÃO para o endereço.
        for (recado in listOf("sem bacon", "sem cebola", "manda talher")) {
            reachAddressPrompt()
            baloes("Rua das Flores, 120", recado)
            assertEquals(recado, Parte.CONFERE_ENDERECO, pedido().parte)
            assertEquals(recado, "Rua das Flores, 120", pedido().endereco)
            assertEquals(recado, recado, pedido().observacao)
            assertFalse("$recado não pode jogar rua na observação", "Rua das Flores" in pedido().observacao)
            assertEquals(SendResult.Sent, say("cancelar"))
        }

        // Troco, pagamento e item extra na rajada do endereço: endereço fica limpo e sem sujar a observação.
        reachAddressPrompt()
        baloes("Rua das Flores, 120", "troco pra 100")
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals("Rua das Flores, 120", pedido().endereco)
        assertEquals("", pedido().observacao)
        assertTrue(fake.sent.last().second, "O troco ainda não foi anotado" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("cancelar"))

        reachAddressPrompt()
        baloes("Rua das Flores, 120", "muda pra pix")
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals("Rua das Flores, 120", pedido().endereco)
        assertEquals("", pedido().observacao)
        assertTrue(fake.sent.last().second, "Você escolhe o pagamento logo depois de confirmar o endereço." in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("cancelar"))

        reachAddressPrompt()
        baloes("Rua das Flores, 120", "quero mais uma marmita")
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals("Rua das Flores, 120", pedido().endereco)
        assertEquals("", pedido().observacao)
        assertTrue(fake.sent.last().second, "Para mudar o pedido, faça isso no resumo." in fake.sent.last().second)
    }

    @Test
    fun `kitchen note sent in burst after complete address reaches kitchenText while deliveryAddress stays clean`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachAddressPrompt()
        baloes("Rua das Flores, 120", "sem bacon")
        for (step in listOf("1", "1", "1")) assertEquals("passo '$step'", SendResult.Sent, say(step))
        val gravado = allOrders().single()
        assertEquals("Rua das Flores, 120", gravado.order.deliveryAddress)
        assertEquals("sem bacon", gravado.order.observacao)
        val cozinha = OrderMessages.kitchenText(gravado, zone)
        assertTrue(cozinha, "sem bacon" in cozinha)
        assertFalse(cozinha, "Rua das Flores" in cozinha)
    }

    @Test
    fun `burst after complete address still merges real address complements`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val complementos = listOf(
            "apto 302",
            "bloco B",
            "perto da igreja",
            "perto da padaria",
            "casa amarela",
            "casa azul",
            "portão verde",
            "fundos",
            "lado da farmácia",
            "CEP 12345-000",
            "Centro",
        )
        for (complemento in complementos) {
            reachAddressPrompt()
            baloes("Rua das Flores, 120", complemento)
            assertEquals(complemento, Parte.CONFERE_ENDERECO, pedido().parte)
            assertEquals(complemento, "Rua das Flores, 120, $complemento", pedido().endereco)
            assertEquals(complemento, "", pedido().observacao)
            assertEquals(SendResult.Sent, say("cancelar"))
        }
    }

    @Test
    fun `payment question in confere endereco still answers accepted payment methods`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachAddressPrompt()
        assertEquals(SendResult.Sent, say("Rua das Flores, 120"))
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals(SendResult.Sent, say("aceita cartão"))
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals("Rua das Flores, 120", pedido().endereco)
        assertEquals("", pedido().observacao)
        assertTrue(fake.sent.last().second, "Aceitamos " in fake.sent.last().second)
    }

    @Test
    fun `action in observation burst does not restore stale error count from before first balloon`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummaryInCash()
        assertEquals(SendResult.Sent, say("2"))
        assertEquals(Parte.OBSERVACAO, pedido().parte)
        // Dois erros antes do primeiro balão válido ("sem cebola").
        assertEquals(SendResult.Sent, say("123"))
        assertEquals(SendResult.Sent, say("456"))
        assertEquals(2, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.invalidCount)
        assertFalse(isWaitingForStoreNow(db, chat))

        // Primeiro balão zera invalidCount; segundo balão ("troco pra 20" < R$ 40,00) conta apenas 1 erro, sem chamar a casa.
        baloes("sem cebola", "troco pra 20")
        assertFalse(isWaitingForStoreNow(db, chat))
        assertEquals(Parte.OBSERVACAO, pedido().parte)
        assertEquals("sem cebola", pedido().observacao)
        assertEquals(1, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.invalidCount)
        assertTrue(fake.sent.last().second, "não cobre" in fake.sent.last().second)
    }
}
