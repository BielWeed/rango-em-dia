package com.barberflow.app.messaging

import android.app.Application
import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * As cenas em que a alergia no meio do pedido encontra quem passou mal e quem já recebeu a comida: a cozinha lê a alergia, a casa é avisada
 * do assunto certo, e quem passou mal lê do SAMU sem nada por cima. Processador, conversa e banco de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlergiaComPedidoEntregueTest : OwnerNoticeHarness() {
    private val NAO_ANOTEI = "Não anotei esse recado. ${TextosDaCasa.PASSOU_MAL}\n\nSe tem algo que você não pode comer, escreva assim: *não posso comer camarão*."
    private val min = 60_000L
    private var agora = 0L
    private var n = 0
    private val avisos = mutableListOf<OwnerNotice>()
    private val passos = listOf(Parte.MONTANDO, Parte.ENDERECO, Parte.CONFERE_ENDERECO, Parte.PAGAMENTO, Parte.RESUMO, Parte.OBSERVACAO)

    @Before fun abrir() = runBlocking {
        RoomStoreRepository(db).saveSettings(StoreSettings(storeName = "Bistrô da Praça", isOpen = true, pixKey = "pix@bistro.exemplo", acceptPix = true, acceptCardOnDelivery = true, acceptCash = true))
        RoomStoreRepository(db).saveNeighborhood(Neighborhood(id = "praca", name = "Praça", deliveryFeeCents = 500L))
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio(id = "almoco", nome = "Almoço", tipo = TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria(id = "pratos", cardapioId = "almoco", nome = "Pratos do dia")),
            itens = listOf(Item(id = "feijoada", categoriaId = "pratos", nome = "Feijoada completa", precoCents = 3_500L)),
        )
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to (1..7).map { Turno("almoco-$it", "almoco", it, 360, 360, 1_800) } })
        agora = clock
    }

    /** Um lote por chamada: dois textos são dois balões na mesma leva. Devolve o que o cliente leu. */
    private suspend fun diz(conversa: String, vararg falas: String, depois: Long = 5_000L): String {
        agora += depois; val saiu = fake.sent.size; avisos.clear()
        OperationalMessageProcessor(db = db, adapter = fake, enabled = { true }, now = { agora + 100 }, onOwnerNotice = { avisos += it })
            .process(batch(conversa, *falas.mapIndexed { i, fala -> event("a-${++n}", fala, time = agora + i) }.toTypedArray()))
        return fake.sent.drop(saiu).joinToString("\n") { it.second }
    }

    private suspend fun estado(conversa: String): OrderConversationState = requireNotNull(RoomOrderSessionStore(db).load(conversa)).state
    private fun assuntos(): List<List<AssuntoGrave>> = avisos.mapNotNull { (it as? OwnerNotice.StoreRequested)?.assuntos ?: (it as? OwnerNotice.AssuntoNaEspera)?.assuntos }

    /** Um cliente novo montando uma feijoada, parado em [parte]. [entregue]: a casa entregou outra a ele há 1 hora. */
    private suspend fun montando(parte: Parte, entregue: Boolean): String {
        val conversa = "wa:" + (++n).toString().padStart(64, '0'); registerLinkedClient(conversa, "cliente-$n", "Cliente Teste")
        if (entregue) db.orders().insertOrder(testOrderEntity("pedido-$n", 5_000 + n, "cliente-$n", OrderStatus.DELIVERED.name, createdAt = agora - 100 * min).copy(deliveredAt = agora - 60 * min))
        diz(conversa, "oi"); diz(conversa, "1"); diz(conversa, "1")
        assertEquals(1, estado(conversa).pedido.montagem.carrinho.size); if (parte != Parte.MONTANDO) segue(conversa, if (parte == Parte.OBSERVACAO) Parte.RESUMO else parte)
        if (parte == Parte.OBSERVACAO) diz(conversa, "2")
        return conversa.also { assertEquals(parte, estado(it).pedido.parte) }
    }

    /** Responde o que o robô for perguntando, até chegar em [ate]. */
    private suspend fun segue(conversa: String, ate: Parte) {
        for (vez in 1..12) {
            val s = estado(conversa); if (s.step == OrderStep.PEDIDO && s.pedido.parte == ate) return
            when {
                s.pedido.parte == Parte.BAIRRO -> diz(conversa, "Praça")
                s.pedido.parte == Parte.ENDERECO -> diz(conversa, "Rua das Flores, 120")
                else -> diz(conversa, "1")
            }
        }
        assertEquals(fake.sent.last().second, ate, estado(conversa).pedido.parte)
    }

    /** Volta com 0, confirma sozinho, e devolve a observação que a cozinha lê. */
    private suspend fun confirma(conversa: String): String {
        diz(conversa, "0"); segue(conversa, Parte.RESUMO); val antes = allOrders().size; diz(conversa, "1")
        assertEquals(fake.sent.last().second, antes + 1, allOrders().size); return allOrders().maxBy { it.order.createdAt }.order.observacao
    }

    // ---- Alergia no meio do pedido, com outro entregue há 1 hora

    @Test fun `allergy in the middle of an order with one delivered an hour ago is an allergy, not a complaint`() = runBlocking {
        for (parte in passos) {
            val conversa = montando(parte, entregue = true)
            assertEquals("$parte", TextosDaCasa.ALERGIA, diz(conversa, "sou alérgica a camarão")); assertEquals("$parte", listOf(listOf(AssuntoGrave.ALERGIA)), assuntos())
            assertEquals("$parte", "", diz(conversa, "e amendoim também", depois = 20_000L)); assertEquals("$parte: a mesma alergia", listOf(listOf(AssuntoGrave.ALERGIA)), assuntos())
            assertEquals("$parte", 1, estado(conversa).pedido.montagem.carrinho.size)
            assertTrue("$parte", "sou alérgica a camarão e amendoim também" in confirma(conversa))
        }
    }

    /** No endereço, a alergia que o robô não reconhece fica guardada, chega à cozinha, e ter recebido outro pedido não muda isso. */
    @Test fun `the address step keeps the phrase whether or not an order was delivered`() = runBlocking {
        for (entregue in listOf(false, true)) {
            val conversa = montando(Parte.ENDERECO, entregue); val lido = diz(conversa, "o hospital me proibiu de comer camarão")
            assertTrue(lido, "Se era um recado, ele já vai com o pedido." in lido); assertEquals(emptyList<List<AssuntoGrave>>(), assuntos()); assertEquals(Parte.CONFERE_ENDERECO, estado(conversa).pedido.parte)
            diz(conversa, "2"); assertEquals("o hospital me proibiu de comer camarão", confirma(conversa))
        }
    }

    /** Dois balões na mesma leva: o primeiro fica no recado, e o "1" não fecha um resumo que ele ainda não leu. */
    @Test fun `a phrase and a number in the same burst keep the phrase and do not confirm`() = runBlocking {
        val conversa = montando(Parte.RESUMO, entregue = false); val antes = allOrders().size
        diz(conversa, "tenho gastrite", "1"); assertEquals(antes, allOrders().size); assertEquals("tenho gastrite", estado(conversa).pedido.observacao)
        assertEquals("tenho gastrite", confirma(conversa))
    }

    /** "Ovo me dá bolinhas na pele" é alergia contada pelo que faz: fica no pedido, soma o que vem depois e resiste ao "cancelar". */
    @Test fun `a reaction told as a habit is kept like any allergy`() = runBlocking {
        val conversa = montando(Parte.MONTANDO, entregue = false); val obs = "ovo me dá bolinhas na pele e leite também"
        assertEquals(TextosDaCasa.ALERGIA, diz(conversa, "ovo me dá bolinhas na pele")); diz(conversa, "e leite também", depois = 20_000L); assertEquals(obs, estado(conversa).pedido.observacao)
        diz(conversa, "0"); diz(conversa, "cancelar"); assertEquals(0, estado(conversa).pedido.montagem.carrinho.size); assertEquals(obs, estado(conversa).pedido.observacao)
        diz(conversa, "1"); diz(conversa, "1"); segue(conversa, Parte.RESUMO); assertTrue(fake.sent.last().second, obs in fake.sent.last().second)
    }

    // ---- "Passei mal" montando o pedido

    @Test fun `being sick while building an order reads only the emergency number in every step`() = runBlocking {
        val erros = mutableListOf<String>()
        for (entregue in listOf(false, true)) for (parte in passos) for (falas in listOf(
            listOf("passei mal"), listOf("passei mal, quero falar com alguém"), listOf("me liga, tô passando muito mal"), listOf("cebola me ataca a enxaqueca forte, tira de tudo", "passei mal"),
        )) {
            val conversa = montando(parte, entregue); val lido = diz(conversa, *falas.toTypedArray())
            val certo = lido == TextosDaCasa.PASSOU_MAL && assuntos() == listOf(listOf(AssuntoGrave.PASSOU_MAL)) && estado(conversa).step == OrderStep.HANDOFF && estado(conversa).pedido.montagem.carrinho.size == 1
            if (!certo) erros += "$parte, entregue=$entregue, $falas: ${assuntos()} | $lido"
        }
        assertEquals("", erros.joinToString("\n"))
    }

    private data class Forma(val opcao: String, val gravada: String, val troco: Long?)
    private val formas = listOf(Forma("Pix", "PIX", null), Forma("Cartão", "CARD", null), Forma("Dinheiro, com troco", "CASH", 10_000L))

    private var ultimoResumo = ""
    private val lugares = listOf("na observação", "com carrinho", "sem carrinho")
    private suspend fun abre(lugar: String): String = when (lugar) {
        "sem carrinho" -> montando(Parte.MONTANDO, entregue = false).also { diz(it, "cancelar"); diz(it, "1"); assertEquals(0, estado(it).pedido.montagem.carrinho.size) }
        else -> montando(Parte.MONTANDO, entregue = false)
    }

    /** Diz [fala] em [lugar], volta com 0, escolhe a [forma] (se ainda não escolheu) e confirma. O pedido leva só o [papel], com a forma, o troco e o total dela. [podeDividir]: a frase inteira cita outra forma, e é o preço aceito. `null`: tudo certo. */
    private suspend fun confirmaDepoisDe(fala: String, lugar: String, forma: Forma, papel: String, podeDividir: Boolean = false): String? {
        val conversa = abre(lugar); val naObservacao = lugar == "na observação"
        suspend fun paga() {
            segue(conversa, Parte.PAGAMENTO)
            val tela = fake.sent.last().second; diz(conversa, requireNotNull(tela.lines().map(Estilo::semEnfeite).firstOrNull { forma.opcao in it && it.first().isDigit() }) { tela }.substringBefore(' ')); if (forma.troco != null) diz(conversa, "100")
            assertEquals(fake.sent.last().second, Parte.RESUMO, estado(conversa).pedido.parte)
        }
        if (naObservacao) { paga(); diz(conversa, "2") }
        val lido = diz(conversa, fala); val chamado = assuntos(); diz(conversa, "0")
        if (naObservacao) segue(conversa, Parte.RESUMO) else { if (lugar == "sem carrinho") { diz(conversa, "1"); if (estado(conversa).pedido.montagem.carrinho.isEmpty()) diz(conversa, "1") }; paga() }
        val resumo = fake.sent.last().second; ultimoResumo = resumo; val feitos = allOrders().map { it.order.id }; val recebido = diz(conversa, "1"); val o = allOrders().map { it.order }.single { it.id !in feitos }
        val texto = if (papel.isEmpty()) listOf(NAO_ANOTEI) else listOf(TextosDaCasa.PASSOU_MAL, TextosDaCasa.ALERGIA)
        val certo = lido in texto && chamado.size == 1 && (papel.isNotEmpty() || chamado.single().containsAll(listOf(AssuntoGrave.PASSOU_MAL, AssuntoGrave.DINHEIRO))) && (podeDividir || "dividido" !in resumo + recebido) &&
            (if (papel.isEmpty()) "Observação:" !in resumo else listOf("$papel\n", "$papel (pagamento: a casa confere)\n").any { "Observação: $it" in resumo }) && o.observacao.removeSuffix(" (pagamento: a casa confere)") == papel && o.paymentMethod.name == forma.gravada && (podeDividir || o.cashChangeForCents == forma.troco) && o.totalCents == 4_000L &&
            (podeDividir || forma.gravada != "PIX" || "Bistrô da Praça, R$ 40,00" in recebido)
        return if (certo) null else "$lugar, ${forma.opcao}, $fala: $chamado | $lido | $resumo | ${o.paymentMethod} ${o.cashChangeForCents} '${o.observacao}' | $recebido".replace("\n", " / ").take(700)
    }

    /** Passou mal e falou de dinheiro na observação: a casa é chamada dos dois assuntos, e o pagamento que ele escolheu chega inteiro ao pedido. */
    @Test fun `money said while being sick never changes how the order is paid`() = runBlocking {
        val falas = listOf(
            "passei mal com a de ontem, quero meu dinheiro de volta", "não quero mais nada, já paguei e tô vomitando", "passei mal, devolve meu pix", "passei mal, devolve o dinheiro do pix", "passei mal, já paguei",
        )
        assertEquals("", formas.flatMap { forma -> falas.mapNotNull { confirmaDepoisDe(it, "na observação", forma, papel = "") } }.joinToString("\n"))
    }

    /** Pedir o dinheiro de volta citando a comida: a frase inteira vai para a cozinha, e o pedido novo é pago como ele escolheu. */
    @Test fun `asking for the money back while citing food keeps the order and the payment whole`() = runBlocking {
        val falas = listOf("passei mal com o camarão, quero meu dinheiro de volta", "da última vez passei mal com o ovo, devolve meu pix, e sem ovo hoje", "passei mal com a pimenta, quero o reembolso do pix", "passei mal ontem, sem bacon, devolve o dinheiro do pix", "passei mal com o leite, estorna meu cartão")
        assertEquals("", lugares.flatMap { lugar -> formas.flatMap { forma -> falas.mapNotNull { confirmaDepoisDe(it, lugar, forma, papel = it) } } }.joinToString("\n"))
    }

    /** "Ovo me dá bolinhas na pele, já paguei": a frase que cita comida vai inteira. Cortar o dinheiro já deixou "capricha no ovo" no lugar da restrição. */
    @Test fun `what they cannot eat stays whole on the paper when money is said along`() = runBlocking {
        val falas = listOf(
            "ovo me dá bolinhas na pele, o pix já foi", "ovo me dá bolinhas na pele, já paguei", "passei mal com a pimenta de ontem, sem pimenta hoje, já paguei",
            "da última vez passei mal com o camarão, sem camarão, pago em dinheiro", "sem leite, minha filha passou mal com queijo ontem, dinheiro na mão",
            "sem cebola, da última vez me fez mal, pago no pix", "já paguei, e camarão me deixa inchada",
            "sem cebola, da última vez me fez mal e pago no pix", "sem cebola, da última vez me fez mal, pago em dinheiro", "passei mal com o camarão da outra vez, sem camarão por favor, pago no cartão",
            "sem pimenta, passei mal da outra vez, leva a maquininha", "tira o ovo, passei mal com ele e não tenho dinheiro trocado",
            "da última vez passei mal, sem camarão e pago no pix", "passei mal com camarão sem camarão pago em dinheiro",
            "passei mal com o ovo e já paguei, capricha no ovo da minha mãe", "gosto de camarão, mas passei mal da última vez, já paguei então tira o camarão",
            "minha filha adora leite, mas passou mal ontem, pago no pix e sem leite", "minha mãe quer camarão, eu passei mal da última vez, já paguei o meu sem camarão",
            "da última vez passei mal com o camarão, pago no pix sem camarão", "passei mal com o camarão, já paguei e sem bacon", "leite me faz mal, já fiz o pix sem bacon por favor", "passei mal ontem, sem bacon, já paguei",
        )
        assertEquals("", lugares.flatMap { lugar -> formas.flatMap { forma -> falas.mapNotNull { confirmaDepoisDe(it, lugar, forma, papel = it, podeDividir = true) } } }.joinToString("\n"))
        // Uma parte em dinheiro num pedido no Pix é pagamento de verdade: a casa lê a frase inteira e o "dividido". Sem dizer quanto nem que outra pessoa paga, fora da observação, quem resolve é a marca.
        val emParte = listOf("sem cebola que me faz mal, R$ 20 em dinheiro", "passei mal com o ovo, quero meu dinheiro de volta e a Maria paga em dinheiro", "passei mal com o ovo, pago em dinheiro, me traz 50 de volta")
        for (lugar in lugares) for (fala in emParte) { assertEquals(null, confirmaDepoisDe(fala, lugar, formas.first(), papel = fala, podeDividir = true)); assertEquals("$lugar: $ultimoResumo", lugar == "na observação" || fala != emParte.last(), "dividido" in ultimoResumo) }
    }

    /** O jeito que o robô ensina grava na espera, com e sem comida no carrinho. */
    @Test fun `the way the robot teaches is kept during the wait`() = runBlocking {
        for (lugar in lugares.drop(1)) for (ensinada in listOf("não posso comer camarão", "*não posso comer camarão*")) {
            val conversa = abre(lugar); diz(conversa, "passei mal, já paguei"); assertEquals(OrderStep.HANDOFF, estado(conversa).step); assertEquals("", estado(conversa).pedido.observacao)
            diz(conversa, ensinada, depois = min); assertEquals(OrderStep.HANDOFF, estado(conversa).step); assertEquals(lugar, ensinada, estado(conversa).pedido.observacao)
            diz(conversa, "0"); if (lugar == "sem carrinho") { diz(conversa, "1"); if (estado(conversa).pedido.montagem.carrinho.isEmpty()) diz(conversa, "1") }; segue(conversa, Parte.RESUMO)
            assertTrue(fake.sent.last().second, "Observação: ${ensinada.trim('*')}" in fake.sent.last().second.replace("*", ""))
            val antes = allOrders().map { it.order.id }; diz(conversa, "1"); assertEquals(ensinada, allOrders().map { it.order }.single { it.id !in antes }.observacao)
        }
    }

    // ---- Alergia na espera

    @Test fun `allergy during the wait reaches the paper and rings as allergy`() = runBlocking {
        for (parte in listOf(Parte.MONTANDO, Parte.ENDERECO, Parte.RESUMO)) {
            val conversa = montando(parte, entregue = true)
            assertEquals("$parte", TextosDaCasa.PESSOA, diz(conversa, "quero falar com o dono")); assertEquals("$parte", listOf(emptyList<AssuntoGrave>()), assuntos())
            for (denovo in listOf("me liga", "quero falar com a dona, por favor")) { assertEquals("", diz(conversa, denovo, depois = min)); assertEquals("$parte, $denovo: já chamou", emptyList<List<AssuntoGrave>>(), assuntos()) }
            diz(conversa, "tenho alergia a leite", depois = min); assertEquals("$parte", listOf(listOf(AssuntoGrave.ALERGIA)), assuntos())
            diz(conversa, "ovo também", depois = 20_000L); assertEquals("$parte", listOf(listOf(AssuntoGrave.ALERGIA)), assuntos())
            // O relato que chega logo depois da alergia continua sendo relato.
            diz(conversa, "o rapaz deixou no vizinho", depois = 3 * min); assertEquals("$parte", listOf(listOf(AssuntoGrave.RECADO)), assuntos())
            assertTrue("$parte", "tenho alergia a leite, ovo também" in confirma(conversa))
        }
    }

    @Test fun `asking for a person along with what happened is still a report`() = runBlocking {
        val relatos = listOf(
            "alguém me ajuda, ele tá sem falar", "me ajuda, a menina tá estranha", "moça me responde, tá tudo gelado", "quero falar com alguém, tá sem o talher", "socorro, me ajuda",
            "me liga, a embalagem tava aberta", "quero falar com o gerente, foi uma vergonha", "preciso falar com alguém, nunca mais compro aí", "alguém me responde, tá um nojo", "chama o dono, isso é um absurdo",
            "quero falar com alguém porque tá um nojo", "quero falar com o dono isso é um absurdo", "me atende logo que ela tá gelada", "quero falar com alguém tá um nojo", "me liga a menina tá estranha",
            "quero falar com uma pessoa vcs mandaram outra coisa",
        )
        // Uma conversa por frase: passados 10 minutos, o pedido de gente chama a casa de novo por conta própria.
        suspend fun naEspera(fala: String): List<List<AssuntoGrave>> { val outra = montando(Parte.MONTANDO, entregue = true); diz(outra, "quero falar com o dono"); assuntos(); diz(outra, fala, depois = min); return assuntos() }
        val mudos = relatos.filter { naEspera(it).singleOrNull().isNullOrEmpty() }
        val aToa = listOf("me liga", "me liga urgente", "oi, me liga", "me liga, por favor", "liga pra mim, obrigada", "não quero falar com robô", "oi me liga por favor", "quero falar com a dona do restaurante por favor", "me atende logo por favor", "quero falar com alguém aí da loja",
            "alguém pode me ligar agora", "quero falar com um atendente humano", "me responde moça", "passa pro atendente", "quero falar com o seu João").filter { naEspera(it).isNotEmpty() }
        assertEquals("sem aviso: $mudos, à toa: $aToa", 0, mudos.size + aToa.size)
        for ((fala, assunto) in listOf("me liga, o rapaz deixou no vizinho" to AssuntoGrave.RECADO, "quero reclamar do entregador" to AssuntoGrave.QUEIXA)) assertEquals(fala, listOf(listOf(assunto)), naEspera(fala))
    }

    /** Com a casa já chamada, "socorro" avisa de novo, com pedido entregue ou não. */
    @Test fun `a bare cry for help rings again during the wait`() = runBlocking {
        val mudos = listOf(false, true).flatMap { entregue -> listOf("socorro", "me acode", "ajuda urgente").filter { fala ->
            val conversa = montando(Parte.MONTANDO, entregue); diz(conversa, "quero falar com o dono"); diz(conversa, fala, depois = min); assuntos() != listOf(listOf(AssuntoGrave.RECADO))
        }.map { "$it, entregue=$entregue" } }
        assertEquals(emptyList<String>(), mudos)
    }
}
