package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Item
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.ReplyPacing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Oi" e, antes de a resposta sair, "tem feijoada?": a segunda mensagem não pode ficar sem resposta (Adega e Salão tinham o defeito, 30/12/2026).
 * Cada caso compara com a mesma frase mandada sozinha, depois de a tela chegar: o que ele leria ali tem de aparecer também na pressa.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SegundaMensagemTest : RestauranteWhatsAppHarness() {
    override val dbName: String = "segunda-mensagem.db"

    private val novo = "wa:" + "c".repeat(64)
    private var clientes = 0

    private suspend fun casa() {
        seedCasaDaPraca()
        val mudou = RoomCasaRepository(db).mudar { cardapio, turnos ->
            cardapio.copy(itens = cardapio.itens + listOf(
                Item(id = "frango", categoriaId = "pratos", nome = "Parmegiana de frango", precoCents = 3_200L, ordem = 1),
                Item(id = "carne", categoriaId = "pratos", nome = "Parmegiana de carne", precoCents = 3_600L, ordem = 2),
                Item(id = "coca", categoriaId = "pratos", nome = "Coca-Cola lata", precoCents = 600L, ordem = 3),
            )) to turnos
        }
        assertEquals(ResultadoDaMudanca.Gravada, mudou)
    }

    /** Frase e o que o cliente precisa ler por causa dela. */
    private val frases = mapOf(
        "tem feijoada?" to "Feijoada completa",
        "feijoada" to "Feijoada completa",
        "tem fejoada?" to "Feijoada completa",
        "quero uma feijoada completa" to "Feijoada completa",
        "tem parmegiana?" to "Parmegiana de carne",
        // Sozinha, a pergunta pelo que a casa não tem abre a lista do que tem. Na pressa, também.
        "tem lasanha?" to "Não achei",
    )

    /** Até onde a conversa foi antes da pressa, e a mensagem que abre a tela que ainda não saiu. */
    private val antes = mapOf("menu" to (listOf<String>() to "Oi"), "lista" to (listOf("Oi") to "1"), "carrinho" to (listOf("Oi", "1") to "1"))

    private suspend fun outroCliente(): String {
        val quem = "wa:" + (++clientes).toString().padStart(64, '0')
        seedClient(quem, "c-$clientes", "Lucas"); return quem
    }

    private suspend fun manda(quem: String, vararg eventos: OperationalEvent) = processor().process(batch(*eventos, conversationId = quem))

    private suspend fun leu(quem: String, desde: Int) = fake.sent.drop(desde).filter { it.first == quem }.joinToString("\n---\n") { it.second }

    private suspend fun sozinha(caminho: List<String>, abre: String, frase: String): String {
        val quem = outroCliente(); for (f in caminho + abre) say(f, conversationId = quem)
        val desde = fake.sent.size; say(frase, conversationId = quem); return leu(quem, desde)
    }

    private suspend fun mesmoLote(caminho: List<String>, abre: String, frase: String): String {
        val quem = outroCliente(); for (f in caminho) say(f, conversationId = quem)
        val desde = fake.sent.size; now += 10_000L
        manda(quem, event(abre, time = now - 900L), event(frase, time = now - 300L)); return leu(quem, desde)
    }

    /** O robô já preparou a primeira resposta e ainda "digita": chega a segunda mensagem, e a notificação traz as duas. */
    private suspend fun respostaNaFila(caminho: List<String>, abre: String, frase: String): String {
        val quem = outroCliente(); for (f in caminho) say(f, conversationId = quem)
        val desde = fake.sent.size; now += 10_000L; var vale = true
        val primeira = event(abre, time = now)
        processor(pacing = ReplyPacing { vale = false }, snapshotCurrent = { vale }).process(batch(primeira, conversationId = quem))
        assertEquals("a primeira resposta ainda não saiu", desde, fake.sent.size)
        now += 1_500L; manda(quem, primeira, event(frase, time = now)); return leu(quem, desde)
    }

    @Test
    fun segundaMensagemRecebeResposta() = runBlocking<Unit> {
        casa(); val perdidas = mutableListOf<String>()
        for ((onde, caminho) in antes) for ((frase, le) in frases) {
            val (ida, abre) = caminho; val normal = sozinha(ida, abre, frase)
            if (onde == "menu" && le != "Não achei") assertTrue("$frase: $normal", le in normal)
            // Na tela que já mostra o prato, só o nome não prova nada: vale a primeira linha da resposta que ele leria sozinha.
            val titulo = normal.lines().first { it.isNotBlank() }
            for ((jeito, veio) in mapOf("mesmo lote" to mesmoLote(ida, abre, frase), "na fila" to respostaNaFila(ida, abre, frase))) {
                // Na lista e no carrinho, na pressa, o robô mostra o achado e pergunta, em vez de pôr no carrinho uma escolha feita às cegas.
                val achado = onde != "menu" && le in veio && listOf("É esse?", "Você quis dizer?", "Achei no cardápio").any { it in veio }
                val chegou = veio.isNotBlank() && (titulo in veio || achado)
                println("@@${if (chegou) "OK" else "PERDEU"} $onde | $jeito | $frase | quer: $titulo | veio: ${veio.replace("\n", " / ").take(260)}")
                if (!chegou) perdidas += "$onde, $jeito: $frase"
            }
        }
        assertTrue("${perdidas.size} sem resposta:\n${perdidas.joinToString("\n")}", perdidas.isEmpty())
    }

    /** Cliente que ainda não deu o nome: o pedido fica guardado, e depois do nome o robô responde. */
    @Test
    fun antesDoNomeOPedidoFicaGuardado() = runBlocking<Unit> {
        casa(); val perdidas = mutableListOf<String>(); val quem = novo
        for ((n, par) in frases.entries.flatMap { f -> listOf(false, true).map { f to it } }.withIndex()) {
            val (frase, fila) = par; val chatNovo = quem.dropLast(2) + n.toString().padStart(2, '0'); val desde = fake.sent.size
            bindings.observe(chatNovo, "Ana", now); bindings.resume(chatNovo, 0L); now += 10_000L
            val primeira = event("Oi", time = now - 900L); var vale = true
            if (fila) {
                processor(pacing = ReplyPacing { vale = false }, snapshotCurrent = { vale }).process(batch(primeira, conversationId = chatNovo, label = "Ana")); now += 1_500L
            }
            processor().process(batch(primeira, event(frase.key, time = now), conversationId = chatNovo, label = "Ana"))
            say("Ana Paula", conversationId = chatNovo, label = "Ana")
            val veio = leu(chatNovo, desde); val chegou = (if (frase.value == "Não achei") "O que vai ser hoje" else frase.value) in veio
            println("@@${if (chegou) "OK" else "PERDEU"} nome | ${if (fila) "na fila" else "mesmo lote"} | ${frase.key} | veio: ${veio.replace("\n", " / ").take(420)}")
            if (!chegou) perdidas += "nome, fila=$fila: ${frase.key}"
        }
        assertTrue("${perdidas.size} sem resposta:\n${perdidas.joinToString("\n")}", perdidas.isEmpty())
    }

    private suspend fun esperando(quem: String, vararg eventos: OperationalEvent) {
        var vale = true
        processor(pacing = ReplyPacing { vale = false }, snapshotCurrent = { vale }).process(batch(*eventos, conversationId = quem))
    }

    /** "Oi", "tem feijoada?" e o segundo balão apagado antes de a resposta sair: uma resposta sai, e o próximo pedido é ouvido. */
    @Test
    fun apagarOSegundoBalaoNaoDeixaSemResposta() = runBlocking<Unit> {
        casa(); val mudos = mutableListOf<String>()
        for ((onde, caminho) in antes) for (frase in frases.keys) for (apaga in listOf(true, false)) {
            val (ida, abre) = caminho; val quem = outroCliente(); for (f in ida) say(f, conversationId = quem)
            val desde = fake.sent.size; now += 10_000L
            val um = event(abre, time = now); esperando(quem, um)
            now += 1_500L; val dois = event(frase, time = now); esperando(quem, um, dois)
            assertEquals("nada saiu ainda", desde, fake.sent.size)
            val caso = "$onde, apaga=$apaga: $frase"
            val fila = db.dao().pendingOutboxForConversation(quem); assertEquals("$caso: uma resposta só na fila", 1, fila.size)
            now += 1_000L
            val segundo = if (!apaga) dois else OperationalEvent(
                eventKey = dois.eventKey + "-del", body = "🚫 Mensagem apagada", timestamp = dois.timestamp, own = false, media = true,
                mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true,
            )
            manda(quem, um, segundo)
            val saiu = fake.sent.drop(desde).filter { it.first == quem }.map { it.second }
            println("@@${if (saiu.size == 1) "OK" else "MUDO"} $caso | ${saiu.size} | ${saiu.joinToString(" --- ").replace("\n", " / ").take(160)}")
            if (saiu.size != 1) mudos += "$caso: saíram ${saiu.size}"
            now += 5_000L; val antesDoProximo = fake.sent.size
            manda(quem, um, segundo, event("tem parmegiana?", time = now))
            if (leu(quem, antesDoProximo).isBlank()) mudos += "$caso: o próximo pedido não foi ouvido"
        }
        assertTrue("${mudos.size}:\n${mudos.joinToString("\n")}", mudos.isEmpty())
    }

    /** O que não fala de comida continua recebendo uma resposta só: a tela que já ia sair. */
    @Test
    fun oRestoDaRajadaRecebeUmaTelaSo() = runBlocking<Unit> {
        casa()
        for ((onde, caminho) in antes) for (frase in listOf("tudo bem?", "boa noite", "xyzabc", "obrigado")) {
            val (ida, abre) = caminho; val quem = outroCliente(); for (f in ida) say(f, conversationId = quem)
            val desde = fake.sent.size; now += 10_000L
            manda(quem, event(abre, time = now - 900L), event(frase, time = now - 300L))
            val saiu = fake.sent.drop(desde).filter { it.first == quem }.map { it.second }
            println("@@RESTO $onde | $frase | ${saiu.size} | ${saiu.joinToString(" --- ").replace("\n", " / ").take(160)}")
            assertEquals("$onde: $frase: $saiu", 1, saiu.size)
            assertTrue("$onde: $frase: $saiu", mapOf("menu" to "Fazer pedido", "lista" to "O que vai ser hoje", "carrinho" to "Seu pedido até agora").getValue(onde) in saiu.single())
        }
    }

    private suspend fun carrinho(quem: String) = RoomOrderSessionStore(db).load(quem)?.state?.pedido?.montagem?.carrinho.orEmpty().map { it.itemId to it.quantidade }

    /** O nome do prato na pressa nunca vira pedido sozinho: o carrinho fica como a primeira mensagem o deixou. */
    @Test
    fun naPressaNadaVaiAoCarrinhoSozinho() = runBlocking<Unit> {
        casa()
        for ((onde, caminho) in antes) for (frase in frases.keys) {
            val (ida, abre) = caminho
            val calmo = outroCliente(); for (f in ida + abre) say(f, conversationId = calmo)
            val quem = outroCliente(); for (f in ida) say(f, conversationId = quem)
            now += 10_000L; manda(quem, event(abre, time = now - 900L), event(frase, time = now - 300L))
            assertEquals("$onde: $frase", carrinho(calmo), carrinho(quem))
        }
    }

    /** Dois pratos em dois balões: o primeiro não pode sumir atrás do segundo, nem o segundo atrás do primeiro. */
    @Test
    fun doisPratosEmDoisBaloesAparecemOsDois() = runBlocking<Unit> {
        casa(); val perdidas = mutableListOf<String>()
        val pares = listOf(
            Triple("feijoada", "e uma coca", listOf("Feijoada completa", "Coca-Cola lata")),
            Triple("quero uma feijoada", "quero uma coca também", listOf("Feijoada completa", "Coca-Cola lata")),
            Triple("coca", "parmegiana de carne", listOf("Coca-Cola lata", "Parmegiana de carne")),
            Triple("tem feijoada?", "tem parmegiana?", listOf("Feijoada completa", "Parmegiana de carne")),
            Triple("feijoada", "tem lasanha?", listOf("Feijoada completa")),
            Triple("tem lasanha?", "feijoada", listOf("Feijoada completa")),
            Triple("feijoada", "completa", listOf("Feijoada completa")),
            Triple("quero uma", "feijoada", listOf("Feijoada completa")),
            Triple("feijoada", "sem cebola", listOf("Feijoada completa")),
            Triple("feijoada", "obrigado", listOf("Feijoada completa")),
        )
        // Com o carrinho na tela, mesmo com calma o nome do prato não abre a busca: ali não há o que juntar.
        for ((onde, ida) in mapOf("menu" to listOf("Oi"), "lista" to listOf("Oi", "1"))) for ((um, dois, le) in pares) {
            val junto = sozinha(ida.dropLast(1), ida.last(), "$um $dois")
            for ((jeito, veio) in mapOf("mesmo lote" to mesmoLote(ida, um, dois), "na fila" to respostaNaFila(ida, um, dois))) {
                val chegou = le.all { it in veio }
                println("@@${if (chegou) "OK" else "PERDEU"} DOIS $onde | $jeito | $um + $dois | veio: ${veio.replace("\n", " / ").take(420)} | NUMA SO: ${junto.replace("\n", " / ").take(420)}")
                if (!chegou) perdidas += "$onde, $jeito: $um + $dois"
                // "Feijoada é o número 1" em cima de uma tela em que o 1 é a parmegiana faria ele pedir errado.
                for (m in Regex("(.+) é o número (\\d+)\\.").findAll(veio)) {
                    val (prato, numero) = m.destructured
                    if (veio.lines().none { it.startsWith("*$numero*") && prato in it }) perdidas += "$onde, $jeito: $um + $dois: o número $numero não é $prato"
                }
            }
        }
        assertTrue("${perdidas.size} perderam prato:\n${perdidas.joinToString("\n")}", perdidas.isEmpty())
    }

    /** Cliente novo: o pedido lembrado da primeira mensagem ainda não saiu, e o prato dito logo depois do nome vem junto dele. */
    @Test
    fun oPedidoDaChegadaNaoSomeComOutroPratoDepoisDoNome() = runBlocking<Unit> {
        casa(); bindings.observe(novo, "Ana", now); bindings.resume(novo, 0L); now += 10_000L
        val desde = fake.sent.size
        manda(novo, event("Oi, quero uma feijoada", time = now)); now += 20_000L
        manda(novo, event("Ana Paula", time = now - 900L), event("e uma coca", time = now - 300L))
        val veio = leu(novo, desde)
        println("@@CHEGADA ${veio.replace("\n", " / ")}")
        assertTrue(veio, "Feijoada completa" in veio); assertTrue(veio, "Coca-Cola lata" in veio)
        assertEquals("nada vai ao carrinho sozinho", emptyList<Any>(), carrinho(novo))
    }

    /** "Não achei", "acabou" e "se for alergia" da primeira mensagem o cliente precisa ler, mesmo que a segunda chegue antes de ela sair. */
    @Test
    fun oQueAPrimeiraAvisouVaiComASegunda() = runBlocking<Unit> {
        casa()
        val mudou = RoomCasaRepository(db).mudar { cardapio, turnos ->
            cardapio.copy(itens = cardapio.itens + listOf(
                Item(id = "bife", categoriaId = "pratos", nome = "Bife acebolado", precoCents = 3_000L, ordem = 4, acabou = Acabou(null)),
                Item(id = "laranja", categoriaId = "pratos", nome = "Suco de laranja", precoCents = 900L, ordem = 5),
            )) to turnos
        }
        assertEquals(ResultadoDaMudanca.Gravada, mudou)
        val erros = mutableListOf<String>()
        val casos = listOf(
            listOf("tem opção vegana?", "feijoada") to listOf("vegana", "falar com a casa", "Feijoada completa"),
            listOf("opção vegetariana", "quero uma feijoada") to listOf("vegetariana", "falar com a casa", "Feijoada completa"),
            listOf("feijoada", "tem opção vegana?") to listOf("vegana", "falar com a casa", "Feijoada completa"),
            listOf("bife acebolado", "e uma coca") to listOf("Bife acebolado", "cabou", "Coca-Cola lata"),
            listOf("suco de maracujá", "feijoada", "coca") to listOf("suco de maracujá", "Suco de laranja", "Feijoada completa", "Coca-Cola lata"),
            listOf("tem lasanha?", "feijoada") to listOf("Feijoada completa"),
            listOf("feijoada", "tem feijoada vegana?") to listOf("Não achei", "vegana", "falar com a casa", "Feijoada completa"),
            listOf("feijoada", "feijoada vegana") to listOf("Não achei", "vegana", "falar com a casa", "Feijoada completa"),
            listOf("tem opção vegana?", "tem opção vegana?") to listOf("vegana", "falar com a casa"),
            listOf("tem algo vegetariano?", "tem algo vegetariano?", "tem algo vegetariano?") to listOf("vegetariano", "falar com a casa"),
        )
        for ((frases, le) in casos) for (fila in listOf(false, true)) {
            val quem = outroCliente(); say("Oi", conversationId = quem); val desde = fake.sent.size; now += 10_000L
            val eventos = mutableListOf<OperationalEvent>()
            for (f in frases) { eventos += event(f, time = now); if (fila) esperando(quem, *eventos.toTypedArray()); now += 1_000L }
            manda(quem, *eventos.toTypedArray())
            val veio = leu(quem, desde); val falta = le.filter { it !in veio }
            println("@@${if (falta.isEmpty()) "OK" else "PERDEU"} AVISO fila=$fila | ${frases.joinToString(" + ")} | falta $falta | veio: ${veio.replace("\n", " / ").take(600)}")
            if (falta.isNotEmpty()) erros += "fila=$fila $frases: falta $falta"
            val linhas = veio.lines().filter { it.isNotBlank() }; if (linhas.size != linhas.distinct().size) erros += "fila=$fila $frases: linha repetida em $veio"
            if (Regex("Não achei \\*").findAll(veio).count() > 1) erros += "fila=$fila $frases: aviso em dobro em $veio"
        }
        assertTrue("${erros.size}:\n${erros.joinToString("\n")}", erros.isEmpty())
    }

    /** A feijoada entrou no pedido e a tela não saiu: dizer que não achou a feijoada em cima dela seria falso. */
    @Test
    fun maisUmaLogoDepoisDeEntrarNaoDizQueNaoAchou() = runBlocking<Unit> {
        casa()
        for (frase in listOf("só a feijoada", "mais uma feijoada", "cancela a feijoada")) {
            val veio = mesmoLote(listOf("Oi", "1"), "feijoada", frase)
            println("@@MAIS $frase | ${veio.replace("\n", " / ").take(400)}")
            assertTrue("$frase: $veio", "Não achei" !in veio && "Feijoada completa" in veio)
        }
    }

    /** Pede uma feijoada até confirmar, escolhendo cada opção pelo texto dela na última tela. Devolve o id do pedido gravado. */
    private suspend fun pedeUma(quem: String): String {
        val antes = allOrders().map { it.order.id }.toSet()
        say("Oi", conversationId = quem)
        repeat(14) {
            val tela = fake.sent.last { it.first == quem }.second
            val escolha = listOf("Confirmar", "Dinheiro, sem troco", "Está certo", "Centro", "Fechar pedido", "Feijoada completa", "Fazer pedido")
                .firstNotNullOfOrNull { Regex("\\*(\\d+)\\*[^\n]*" + Regex.escape(it)).find(tela)?.groupValues?.get(1) }
            say(escolha ?: if ("Rua, número" in tela) "Rua das Flores, 120" else "1", conversationId = quem)
            allOrders().firstOrNull { it.order.id !in antes }?.let { return it.order.id }
        }
        error("o pedido não fechou: ${fake.sent.last { it.first == quem }.second}")
    }

    /** "Meu pedido" com dois pedidos em preparo e, antes de a resposta sair, "1": a situação dos dois continua inteira. */
    @Test
    fun aSituacaoDeDoisPedidosNaoPerdeLinhasIguais() = runBlocking<Unit> {
        casa(); val quem = outroCliente()
        // Só quem já recebeu um pedido pode ter dois em andamento.
        val entregue = pedeUma(quem)
        for (st in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) assertTrue("$st", OrderStore(db).moveStatus(entregue, st, now) is StatusChangeResult.Moved)
        val ids = listOf(pedeUma(quem), pedeUma(quem))
        for (id in ids) OrderStore(db).moveStatus(id, OrderStatus.ACCEPTED, now)
        say("Oi", conversationId = quem)
        val desde = fake.sent.size; now += 10_000L
        val um = event("meu pedido", time = now); esperando(quem, um)
        now += 1_500L; manda(quem, um, event("1", time = now))
        val veio = leu(quem, desde)
        println("@@DOISPEDIDOS ${veio.replace("\n", " / ").take(700)}")
        for (o in allOrders().map { it.order }.filter { it.id in ids }) assertTrue("#${o.orderNumber}: $veio", "Pedido #${o.orderNumber}" in veio)
        assertEquals(veio, 2, Regex("Em preparo\\.").findAll(veio).count())
        assertEquals(veio, 2, Regex("Previsão:").findAll(veio).count())
    }
}
