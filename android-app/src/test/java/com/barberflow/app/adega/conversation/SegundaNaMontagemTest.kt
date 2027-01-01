package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.ReplyPacing
import com.barberflow.app.messaging.OperationalEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Pizza" e, antes de a pergunta do tamanho sair, "e uma coca": a segunda mensagem dentro das perguntas do prato e do fechamento. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SegundaNaMontagemTest : RestauranteWhatsAppHarness() {
    override val dbName: String = "segunda-na-montagem.db"
    private var clientes = 0

    private suspend fun casa() {
        seedCasaDaPraca()
        val mudou = RoomCasaRepository(db).mudar { c, turnos ->
            c.copy(
                itens = listOf(
                    Item("marmita", "pratos", "Marmita", precoCents = 2_200L, ordem = 1),
                    Item("pizza", "pratos", "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES, ordem = 2),
                    Item("coca", "pratos", "Coca-Cola lata", precoCents = 600L, ordem = 3),
                    Item("strogonoff", "pratos", "Strogonoff", precoCents = 3_300L, ordem = 5),
                    Item("agua", "pratos", "Água", precoCents = 400L, ordem = 6),
                    Item("paulista", "pratos", "Paulista", precoCents = 2_900L, ordem = 7),
                ) + c.itens.map { it.copy(ordem = 4) },
                etapas = listOf(
                    Etapa("mistura", "marmita", TipoEtapa.ESCOLHA, "mistura", Limite(1, 1)),
                    Etapa("tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 1),
                    Etapa("sab", "pizza", TipoEtapa.SABORES, "sabores", Limite(1, 2), ordem = 2),
                ),
                opcoes = listOf(
                    OpcaoDaEtapa("m-frango", "mistura", "frango", precoCents = 0L, ordem = 1), OpcaoDaEtapa("m-bife", "mistura", "bife", precoCents = 0L, ordem = 2),
                    OpcaoDaEtapa("t-g", "tam", "grande", ordem = 1), OpcaoDaEtapa("t-b", "tam", "broto", ordem = 2),
                    OpcaoDaEtapa("s-c", "sab", "calabresa", precoPorTamanho = mapOf("t-g" to 4_600L, "t-b" to 3_000L), ordem = 1),
                    OpcaoDaEtapa("s-p", "sab", "portuguesa", precoPorTamanho = mapOf("t-g" to 4_700L, "t-b" to 3_100L), ordem = 2),
                    OpcaoDaEtapa("s-f", "sab", "frango", precoPorTamanho = mapOf("t-g" to 4_500L, "t-b" to 2_900L), ordem = 3),
                ),
                lista = listOf("frango", "bife", "grande", "broto", "calabresa", "portuguesa").map { OpcaoDaCasa(it, it.replaceFirstChar(Char::uppercase)) },
            ) to turnos
        }
        assertEquals(ResultadoDaMudanca.Gravada, mudou)
    }

    private suspend fun outroCliente(): String { val quem = "wa:" + (++clientes).toString().padStart(64, '0'); seedClient(quem, "c-$clientes", "Lucas"); return quem }
    private suspend fun manda(quem: String, vararg e: OperationalEvent) = processor().process(batch(*e, conversationId = quem))
    private val ateOTamanho = listOf("Oi", "1") to "2"
    private val ateOSabor = listOf("Oi", "1", "2") to "1"
    private val ateAMistura = listOf("Oi", "1") to "1"
    private val ateAQuantidade = listOf("Oi", "1", "3") to "3"
    private val ateOBairro = listOf("Oi", "1", "3") to "1"
    private val ateAConferencia = listOf("Oi", "1", "3", "1", "1") to "Rua das Flores, 120"
    private val ateOPagamento = listOf("Oi", "1", "3", "1", "1", "Rua das Flores, 120") to "1"
    private val ateOResumo = listOf("Oi", "1", "3", "1", "1", "Rua das Flores, 120", "1") to "3"

    private class Conversa(val leu: String, val pedido: com.barberflow.app.cardapio.Pedido)

    /** Tudo chega antes de o robô responder a [caminho].second. */
    private suspend fun naPressa(caminho: Pair<List<String>, String>, vararg frases: String): Conversa {
        val quem = outroCliente(); for (f in caminho.first) say(f, conversationId = quem)
        val n = fake.sent.size; now += 10_000L
        val todas = listOf(caminho.second, *frases)
        manda(quem, *todas.mapIndexed { i, f -> event(f, time = now - 300L * (todas.size - i)) }.toTypedArray())
        return Conversa(fake.sent.drop(n).filter { it.first == quem }.joinToString("\n---\n") { it.second }, RoomOrderSessionStore(db).load(quem)!!.state.pedido)
    }

    private suspend fun comCalma(caminho: Pair<List<String>, String>, frase: String): Conversa {
        val quem = outroCliente(); for (f in caminho.first + caminho.second) say(f, conversationId = quem)
        val n = fake.sent.size; say(frase, conversationId = quem)
        return Conversa(fake.sent.drop(n).filter { it.first == quem }.joinToString("\n---\n") { it.second }, RoomOrderSessionStore(db).load(quem)!!.state.pedido)
    }

    private fun Conversa.tem(vararg partes: String) = apply { for (p in partes) assertTrue("faltou <$p> em:\n$leu", p in leu) }
    private fun Conversa.semTer(vararg partes: String) = apply { for (p in partes) assertFalse("sobrou <$p> em:\n$leu", p in leu) }

    @Test
    fun outroPratoNaPerguntaDoItemEDitoComPressaECalma() = runBlocking<Unit> {
        casa()
        for ((caminho, pergunta) in listOf(ateOTamanho to "qual tamanho?", ateOSabor to "sabores", ateAMistura to "escolha 1 mistura", ateAQuantidade to "Coca-Cola lata")) for (frase in listOf("coca", "e uma coca", "e duas cocas", "quero uma feijoada também")) {
            if (caminho === ateAQuantidade && "coca" in frase) continue
            for (c in listOf(naPressa(caminho, frase), comCalma(caminho, frase))) {
                c.tem("Ainda não anotei \"$frase\". Termine este item primeiro e depois escreva de novo, que eu procuro.", pergunta)
                assertEquals("", c.pedido.observacao)
                assertEquals(if (caminho === ateAQuantidade) listOf("coca" to 1) else emptyList<Pair<String, Int>>(), c.pedido.montagem.carrinho.map { it.itemId to it.quantidade })
            }
        }
    }

    @Test
    fun opcaoEscritaAntesDeLerNaoMarcaNada() = runBlocking<Unit> {
        casa()
        val sabor = naPressa(ateOSabor, "frango").tem("Ainda não marquei \"frango\". Escolha pelo número:", "Calabresa")
        assertTrue(sabor.pedido.montagem.rascunho!!.escolhas.porEtapa["sab"].isNullOrEmpty())
        naPressa(ateOTamanho, "grande").tem("Ainda não marquei \"grande\".")
        // Com calma ele leu a pergunta: continua escolhendo.
        comCalma(ateOSabor, "frango").tem("✓ Frango").semTer("Ainda não marquei")
    }

    @Test
    fun recadoNaPressaEGuardadoEDito() = runBlocking<Unit> {
        casa()
        for (caminho in listOf(ateOTamanho, ateOSabor, ateAMistura, ateOBairro, ateOPagamento, ateOResumo)) {
            val c = naPressa(caminho, "sem cebola").tem("Vai como recado junto com o seu pedido: \"sem cebola\"")
            assertEquals("sem cebola", c.pedido.observacao)
        }
    }

    @Test
    fun noFechamentoOPratoNaoViraRuaNemRecado() = runBlocking<Unit> {
        casa()
        for (caminho in listOf(ateOBairro, ateAConferencia, ateOPagamento)) {
            val c = naPressa(caminho, "e uma coca").tem("Ainda não anotei \"e uma coca\". Para mudar o pedido, faça isso no resumo.")
            assertEquals("", c.pedido.observacao)
        }
        naPressa(ateOResumo, "e uma coca").tem("Ainda não anotei \"e uma coca\". Para mudar o pedido, mande 3.", "Confira seu pedido")
        for (frase in listOf("e uma coca", "frango", "tem coca?", "e um suco")) {
            val c = naPressa(ateAConferencia, frase)
            assertEquals("'$frase' entrou na rua", "Rua das Flores, 120", c.pedido.endereco)
            assertEquals("", c.pedido.observacao)
        }
        // O complemento da rua continua entrando nela.
        assertEquals("Rua das Flores, 120, portão azul", naPressa(ateAConferencia, "portão azul").pedido.endereco)
        naPressa(ateOBairro, "tem lasanha?").tem("Essa eu não sei responder.")
    }

    @Test
    fun carrinhoEntendeNomeDePratoSemColocarNele() = runBlocking<Unit> {
        casa()
        val pronto = listOf("Oi", "1", "1") to "1"
        for (frase in listOf("coca", "e uma coca")) for (c in listOf(comCalma(pronto, frase), naPressa(pronto, frase))) {
            c.tem("É esse?", "Coca-Cola lata")
            assertEquals(listOf("marmita" to 1), c.pedido.montagem.carrinho.map { it.itemId to it.quantidade })
        }
        for (frase in listOf("sin", "confima", "pixx", "capricha no feijão", "troca a coca", "tira a coca", "lasanha")) comCalma(pronto, frase).semTer("É esse?", "Você quis dizer?")
    }

    @Test
    fun trocarNaoEPratoNovo() = runBlocking<Unit> {
        casa()
        naPressa(ateOTamanho, "troca a coca").semTer("Termine este item primeiro")
        comCalma(ateOTamanho, "troca a coca").semTer("Termine este item primeiro")
    }

    @Test
    fun comTresMensagensNenhumAvisoSomeNemLevaNumeroDeOutraTela() = runBlocking<Unit> {
        casa()
        naPressa(ateOSabor, "e uma coca", "e uma feijoada").tem("\"e uma coca\"", "\"e uma feijoada\"")
        naPressa(ateOSabor, "e uma coca", "sem cebola").tem("\"e uma coca\"", "\"sem cebola\"")
        naPressa(ateOBairro, "e uma coca", "obrigado").tem("\"e uma coca\"", "Qual é o seu bairro?")
        naPressa(ateOResumo, "e uma coca", "0").tem("Ainda não anotei \"e uma coca\".", "Fazer pedido").semTer("mande 3")
        naPressa(ateOSabor, "frango", "0").tem("Ainda não marquei \"frango\".").semTer("Escolha pelo número:")
    }

    @Test
    fun ruaComNomeDeComidaContinuaSendoRua() = runBlocking<Unit> {
        casa()
        val ateARua = listOf("Oi", "1", "3", "1") to "1"
        for (rua in listOf("Rua Regente Feijó, 45", "Rua Água Marinha, 45", "Avenida Paulista, 900", "Paulista 900", "Rua do Strogonoff")) {
            assertEquals(rua, comCalma(ateARua, rua).tem("Confira o endereço").pedido.endereco)
        }
        for (frase in listOf("e uma coca", "strogonoff")) comCalma(ateARua, frase).tem("Ainda não anotei \"$frase\".", "Rua, número")
    }

    @Test
    fun preparoComONomeDoPratoContinuaNoRecado() = runBlocking<Unit> {
        casa()
        for (caminho in listOf(ateOPagamento, ateOResumo, ateAConferencia)) for (c in listOf(comCalma(caminho, "strogonoff bem passado"), naPressa(caminho, "strogonoff bem passado"))) {
            assertEquals("strogonoff bem passado", c.tem("Vai como recado").pedido.observacao)
        }
    }

    /** A pergunta ele já leu; o que está na fila é a resposta ao primeiro balão. */
    @Test
    fun rajadaDepoisDeLerContaUmErroSo() = runBlocking<Unit> {
        casa()
        suspend fun rajada(vararg frases: String): Pair<Conversa, OrderConversationState> {
            val quem = outroCliente(); for (f in listOf("Oi", "1", "2")) say(f, conversationId = quem)
            val n = fake.sent.size; now += 10_000L
            manda(quem, *frases.mapIndexed { i, f -> event(f, time = now - 300L * (frases.size - i)) }.toTypedArray())
            val s = RoomOrderSessionStore(db).load(quem)!!.state
            return Conversa(fake.sent.drop(n).filter { it.first == quem }.joinToString("\n---\n") { it.second }, s.pedido) to s
        }
        val (_, solta) = rajada("deixa eu ver", "já te falo", "asdfg")
        assertEquals(OrderStep.PEDIDO, solta.step)
        assertTrue("contou ${solta.invalidCount}", solta.invalidCount <= 1)
        val (c, comRecado) = rajada("asdfg", "sem cebola", "e uma coca")
        c.tem("\"sem cebola\"", "\"e uma coca\"", "qual tamanho?")
        assertEquals("sem cebola", comRecado.pedido.observacao)
        assertTrue(comRecado.invalidCount <= 1)
        // O número da pergunta que ele já leu continua escolhendo, e o recado não se perde.
        val (_, escolheu) = rajada("asdfg", "sem cebola", "1")
        assertEquals("sem cebola", escolheu.pedido.observacao)
        assertEquals(listOf("t-g"), escolheu.pedido.montagem.rascunho!!.escolhas.porEtapa["tam"])
    }

    @Test
    fun quantidadeDoMesmoPratoNaoEPratoNovo() = runBlocking<Unit> {
        casa()
        comCalma(ateAQuantidade, "2 cocas").semTer("Ainda não anotei \"2 cocas\"")
    }

    @Test
    fun pratoPuroNaoViraRecadoNemRua() = runBlocking<Unit> {
        casa()
        val ateARua = listOf("Oi", "1", "3", "1") to "1"
        for (caminho in listOf(ateOTamanho, ateOPagamento, ateOResumo, ateAConferencia)) for (frase in listOf("coca também", "traz a coca", "bota coca"))
            for (c in listOf(comCalma(caminho, frase), naPressa(caminho, frase))) {
                c.semTer("Vai como recado")
                assertEquals("'$frase' foi à cozinha", "", c.pedido.observacao)
            }
        for (frase in listOf("coca também", "2 cocas")) {
            val c = comCalma(ateARua, frase).tem("Ainda não anotei \"$frase\"")
            assertEquals("", c.pedido.observacao)
        }
    }

    /** A casa muda o preço depois de ele escolher: ao fechar ele lê, mesmo que escreva antes de a tela sair. */
    @Test
    fun precoQueMudouNaoSomeNaPressa() = runBlocking<Unit> {
        casa()
        val quem = outroCliente(); for (f in listOf("Oi", "1", "3")) say(f, conversationId = quem)
        RoomCasaRepository(db).mudar { c, t -> c.copy(itens = c.itens.map { if (it.id == "coca") it.copy(precoCents = 900L) else it }) to t }
        val n = fake.sent.size; now += 10_000L
        manda(quem, event("1", time = now - 900L), event("sem gelo", time = now - 300L))
        val leu = fake.sent.drop(n).filter { it.first == quem }.joinToString("\n") { it.second }.replace('\u00a0', ' ')
        assertTrue(leu, "mudou de R$ 6,00 para R$ 9,00" in leu)
        assertTrue(leu, "\"sem gelo\"" in leu)
    }

    /** O primeiro sabor já foi marcado e a mesma pergunta continua: recado e dúvida também são respondidos. */
    @Test
    fun depoisDoPrimeiroSaborRecadoEDuvidaNaoSomem() = runBlocking<Unit> {
        casa()
        val umSabor = listOf("Oi", "1", "2", "1") to "1"
        assertEquals("capricha no feijão", naPressa(umSabor, "capricha no feijão").tem("Vai como recado", "✓ Calabresa").pedido.observacao)
        naPressa(umSabor, "tem coca?").tem("Coca-Cola lata: R$", "✓ Calabresa")
        naPressa(umSabor, "e uma coca").tem("Ainda não anotei \"e uma coca\".", "✓ Calabresa")
    }

    /** O que a casa já lia como recado continua recado, mesmo com nome de prato na frase. */
    @Test
    fun recadoComNomeDePratoContinuaIndoParaACozinha() = runBlocking<Unit> {
        casa()
        for (caminho in listOf(ateOPagamento, ateOResumo, ateAConferencia)) for (frase in listOf("strogonoff com pouco arroz", "strogonoff com arroz por cima", "strogonoff bem passado"))
            for (c in listOf(comCalma(caminho, frase), naPressa(caminho, frase))) assertEquals(frase, c.tem("Vai como recado").pedido.observacao)
    }

    /** "Vários de uma vez" só existe em categoria de item simples. */
    private suspend fun soSimplesDeVarios() = assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { c, t ->
        c.copy(categorias = c.categorias.map { it.copy(variosDeUmaVez = true) }, itens = c.itens.filter { it.id in setOf("coca", "agua", "strogonoff") }, etapas = emptyList(), opcoes = emptyList()) to t
    })

    /** "3", "sem gelo", "6" na lista que aceita vários: o recado no meio não come a segunda escolha. */
    @Test
    fun recadoNoMeioNaoFechaAEscolhaDeVarios() = runBlocking<Unit> {
        casa()
        soSimplesDeVarios()
        val quem = outroCliente(); for (f in listOf("Oi", "1")) say(f, conversationId = quem)
        val lista = fake.sent.last { it.first == quem }.second
        fun numero(nome: String) = lista.lines().first { nome in it }.let { Regex("\\d+").find(it)!!.value }
        for (meio in listOf(emptyList(), listOf("sem gelo"))) {
            val c = naPressa(listOf("Oi", "1") to numero("Coca"), *(meio + numero("Água")).toTypedArray())
            val m = c.pedido.montagem.toString()
            assertTrue("$meio: ${c.leu}", "coca" in m); assertTrue("$meio: ${c.leu}", "agua" in m)
            assertEquals(meio.joinToString(), c.pedido.observacao)
        }
    }

    /** "Mande 3" vale no resumo. Com o menu na frente, o 3 é outra coisa. */
    @Test
    fun avisoComNumeroNaoVaiParaOMenu() = runBlocking<Unit> {
        casa()
        naPressa(ateOResumo.first + ateOResumo.second to "vou buscar, 2 marmitas", "0").semTer("mudar o pedido, mande")
    }

    /** A pergunta "quantas?" já chegou: o número seguinte é quantidade, e não mais um item da lista de antes. */
    @Test
    fun quantidadeDepoisDaPerguntaLidaNaoVoltaParaALista() = runBlocking<Unit> {
        casa(); soSimplesDeVarios()
        val lista = outroCliente().let { q -> for (f in listOf("Oi", "1")) say(f, conversationId = q); fake.sent.last { it.first == q }.second }
        val coca = lista.lines().first { "Coca" in it }.let { Regex("\\d+").find(it)!!.value }
        for (meio in listOf("3", "sem gelo")) {
            val quem = outroCliente(); for (f in listOf("Oi", "1", coca)) say(f, conversationId = quem)
            assertTrue(fake.sent.last { it.first == quem }.second, "quantas" in fake.sent.last { it.first == quem }.second)
            // Um segundo depois do envio ele ainda não leu: a pergunta é repetida, e a repetição ainda "digita" quando o "2" chega, já lido.
            now += 1_000L; var vale = true; val primeira = event(meio, time = now); val desde = fake.sent.size
            processor(pacing = ReplyPacing { vale = false }, snapshotCurrent = { vale }).process(batch(primeira, conversationId = quem))
            assertEquals("a repetição ainda não saiu", desde, fake.sent.size)
            now += 3_000L; manda(quem, primeira, event("2", time = now))
            val p = RoomOrderSessionStore(db).load(quem)!!.state.pedido
            assertEquals("$meio: ${fake.sent.last { it.first == quem }.second}", listOf("coca" to 2), p.montagem.carrinho.map { it.itemId to it.quantidade })
            assertEquals(if (meio == "3") "" else meio, p.observacao)
        }
    }

    /** O número sai do aviso, e o "Não anotei" continua. */
    @Test
    fun oQueNaoFoiAnotadoContinuaDitoNaPressa() = runBlocking<Unit> {
        casa()
        val c = naPressa((ateOResumo.first + ateOResumo.second + "2") to "quero mais uma coca", "sem cebola")
        c.tem("Não anotei esse recado", "sem cebola")
        assertEquals("sem cebola", c.pedido.observacao)
    }

    private val ateOCarrinho = listOf("Oi", "1", "1") to "1"
    private val ateALista = listOf("Oi") to "1"

    /** O prato acabou de entrar e ele escreve antes de o carrinho aparecer: o recado vai com o pedido, e ele lê isso. */
    @Test
    fun recadoLogoQueOPratoEntraNaoSePerde() = runBlocking<Unit> {
        casa()
        for (frase in listOf("sem cebola", "capricha no feijão", "bem passado por favor")) {
            val c = naPressa(ateOCarrinho, frase).tem("Vai como recado junto com o seu pedido: \"$frase\"", "Seu pedido até agora", "Marmita")
            assertEquals(frase, c.pedido.observacao)
            assertEquals(listOf("marmita" to 1), c.pedido.montagem.carrinho.map { it.itemId to it.quantidade })
            assertEquals(frase, naPressa(ateALista, frase).tem("Vai como recado", "Marmita").pedido.observacao)
        }
        // Dois recados seguidos: os dois vão.
        val dois = naPressa(ateOCarrinho, "sem cebola", "capricha no feijão").tem("sem cebola", "capricha no feijão").pedido
        assertTrue(dois.observacao, "sem cebola" in dois.observacao); assertTrue(dois.observacao, "capricha no feijão" in dois.observacao)
    }

    /** O recado vai em cima da resposta que ia sair, e nada do que ela dizia some. */
    @Test
    fun recadoNaPressaNaoApagaOQueARespostaDizia() = runBlocking<Unit> {
        casa()
        val lista = listOf("Oi", "1")
        // O número que não valeu na lista continua explicado. Corrigido logo depois, a explicação velha não aparece.
        naPressa(lista to "3,4", "sem cebola").tem("Aqui é um número só.", "Vai como recado")
        naPressa(lista to "3,4", "sem cebola", "sem cebola").tem("Aqui é um número só.", "Vai como recado")
        naPressa(lista to "3,4", "vou buscar").tem("Aqui é um número só.")
        for (frase in listOf("e uma coca", "coca", "0", "cancela")) naPressa(lista to "3,4", frase).semTer("Aqui é um número só.")
        naPressa(lista to "9", "3").semTer("Não achei esse número", "Vai como recado")
        naPressa(lista to "3", "frango", "sem cebola").tem("Já no pedido: 1x Coca-Cola lata.", "É esse?", "\"sem cebola\"")
        // Dois recados: a explicação que é igual nos dois sai uma vez só.
        val dois = naPressa(ateOCarrinho, "sem cebola", "capricha no feijão").leu
        assertEquals(dois, 1, Regex("Ele não muda os itens").findAll(dois).count())
        val menu = naPressa(ateALista, "sem cebola", "capricha no feijão", "0").leu
        assertTrue(menu, Regex("Ele não muda os itens").findAll(menu).count() <= 1)
    }

    private val outro = "Este será outro pedido, separado."

    /** Cliente que já recebeu um pedido: só ele pode ter outro em andamento. Paga no Pix, e o robô repete essa forma nos seguintes. */
    private inner class Freguesa(val quem: String) {
        fun numero(nome: String) = fake.sent.last { it.first == quem }.second.lines().first { nome in it }.let { Regex("\\d+").find(it)!!.value }

        /** Escolhe pelo texto da opção: no segundo pedido o robô já sabe o endereço, e as perguntas mudam. */
        suspend fun pede() {
            val antes = allOrders().map { it.order.id }.toSet(); say("0", conversationId = quem)
            repeat(14) {
                val tela = fake.sent.last { it.first == quem }.second
                val escolha = listOf("Confirmar", "Pix", "Está certo", "Centro", "Fechar pedido", "Coca-Cola lata", "Fazer pedido")
                    .firstNotNullOfOrNull { Regex("\\*(\\d+)\\*[^\n]*" + Regex.escape(it)).find(tela)?.groupValues?.get(1) }
                say(escolha ?: if ("Rua, número" in tela) "Rua das Flores, 120" else "1", conversationId = quem)
                allOrders().firstOrNull { it.order.id !in antes }?.let { assertEquals(tela, PaymentMethod.PIX, it.order.paymentMethod); return }
            }
            error("o pedido não fechou: ${fake.sent.last { it.first == quem }.second}")
        }

        suspend fun recebe() {
            val p = allOrders().map { it.order }.maxBy { it.orderNumber }
            for (st in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) assertTrue("$st", OrderStore(db).moveStatus(p.id, st, now) is StatusChangeResult.Moved)
        }

        /** Abre o menu com calma, escolhe [abre] e manda [frases] antes de a resposta sair. */
        suspend fun rapido(abre: String, vararg frases: String): String {
            say("0", conversationId = quem)
            return escreve(numero(abre), *frases)
        }

        suspend fun escreve(vararg falas: String): String {
            val n = fake.sent.size; now += 10_000L
            manda(quem, *falas.mapIndexed { i, f -> event(f, time = now - 300L * (falas.size - i)) }.toTypedArray())
            return fake.sent.drop(n).filter { it.first == quem }.joinToString("\n") { it.second }.replace('\u00a0', ' ')
        }
    }

    private suspend fun freguesa(): Freguesa = Freguesa(outroCliente()).also { say("Oi", conversationId = it.quem); it.pede(); it.recebe() }

    private fun temTudo(veio: String, vararg partes: String) { for (p in partes) assertTrue("faltou <$p> em: $veio", p in veio) }

    @Test
    fun recadoNaPressaNaoApagaOAvisoDoOutroPedido() = runBlocking<Unit> {
        casa(); val c = freguesa(); c.pede()
        temTudo(c.rapido("Fazer pedido", "sem cebola"), outro, "\"sem cebola\"")
        // Com outro pedido na casa, a frase com prato vai como recado, igual a quem escreve com calma.
        val recado = "Vai como recado junto com o seu pedido: \"feijoada sem cebola\""
        temTudo(c.rapido("Fazer pedido", "feijoada sem cebola"), outro, recado)
        c.rapido("Fazer pedido"); temTudo(c.escreve("feijoada sem cebola"), recado)
        // No menu não há outro pedido nenhum.
        c.rapido("Fazer pedido", "0").let { assertTrue(it, outro !in it && "Fazer pedido" in it) }
    }

    /** A resposta ao que ele perguntou não some quando ele volta ao menu logo atrás. */
    @Test
    fun aRespostaDaPerguntaAcompanhaQuemVoltaAoMenu() = runBlocking<Unit> {
        casa(); val c = freguesa()
        for (pergunta in listOf("posso pagar depois?", "tem promoção?")) {
            c.rapido("Fazer pedido"); val calma = c.escreve(pergunta).lines().first()
            c.rapido("Fazer pedido"); temTudo(c.escreve(pergunta, "0"), calma, "Fazer pedido")
        }
    }

    /** Pediu a chave do pedido que está na casa e logo escreveu um recado: a chave sai sozinha, para copiar, e o recado entra no pedido novo. */
    @Test
    fun recadoLogoDepoisDaChavePixEntraNoPedido() = runBlocking<Unit> {
        casa(); val c = freguesa(); c.pede(); c.rapido("Fazer pedido")
        assertEquals("pix@bistrodapraca.exemplo", c.escreve("manda a chave", "sem cebola"))
        assertEquals("sem cebola", RoomOrderSessionStore(db).load(c.quem)!!.state.pedido.observacao)
        // "Vou buscar" não é recado: com calma não entra no pedido, e atrás da chave também não.
        assertEquals("pix@bistrodapraca.exemplo", c.escreve("manda a chave", "vou buscar"))
        assertEquals("sem cebola", RoomOrderSessionStore(db).load(c.quem)!!.state.pedido.observacao)
        // A lista que ele já leu continua valendo.
        temTudo(c.escreve("3"), "Seu pedido até agora", "Coca-Cola lata")
    }

    @Test
    fun recadoNaPressaNaoApagaOPrecoQueMudou() = runBlocking<Unit> {
        casa(); val c = freguesa()
        RoomCasaRepository(db).mudar { casa, t -> casa.copy(itens = casa.itens.map { if (it.id == "coca") it.copy(precoCents = 900L) else it }) to t }
        val mudou = "mudou de R$ 6,00 para R$ 9,00"
        temTudo(c.rapido("Repetir o último", "sem feijão"), mudou, "\"sem feijão\"")
        temTudo(c.rapido("Repetir o último", "feijoada sem cebola"), mudou, "É esse?")
        c.rapido("Repetir o último", "cancela").let { assertTrue(it, "cancelei" in it && mudou !in it) }
    }

    /** O que não é recado continua como era: a tela que já ia sair, uma vez só, sem anotar nada. */
    @Test
    fun noCarrinhoOQueNaoERecadoContinuaIgual() = runBlocking<Unit> {
        casa()
        for (frase in listOf("asdfg", "obrigado", "sim", "só isso", "pode fechar", "fechar", "pix", "tira a marmita", "cancelar")) {
            val c = naPressa(ateOCarrinho, frase).semTer("Vai como recado")
            assertEquals("'$frase' foi à cozinha", "", c.pedido.observacao)
        }
        naPressa(ateOCarrinho, "coca").tem("É esse?").semTer("Vai como recado")
    }

    /** Ele apaga a segunda mensagem antes de a resposta sair: ainda recebe uma resposta, no carrinho e nas perguntas. */
    @Test
    fun apagarORecadoNaoDeixaSemResposta() = runBlocking<Unit> {
        casa(); val mudos = mutableListOf<String>()
        for ((onde, caminho) in mapOf("carrinho" to ateOCarrinho, "lista" to ateALista, "tamanho" to ateOTamanho, "pagamento" to ateOPagamento)) {
            val quem = outroCliente(); for (f in caminho.first) say(f, conversationId = quem)
            val desde = fake.sent.size; now += 10_000L; var vale = true
            suspend fun esperando(vararg e: OperationalEvent) { vale = true; processor(pacing = ReplyPacing { vale = false }, snapshotCurrent = { vale }).process(batch(*e, conversationId = quem)) }
            val um = event(caminho.second, time = now); esperando(um)
            now += 1_500L; val dois = event("sem cebola", time = now); esperando(um, dois)
            assertEquals("$onde: nada saiu ainda", desde, fake.sent.size)
            now += 1_000L
            manda(quem, um, OperationalEvent(eventKey = dois.eventKey + "-del", body = "🚫 Mensagem apagada", timestamp = dois.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true))
            val saiu = fake.sent.drop(desde).count { it.first == quem }
            if (saiu != 1) mudos += "$onde: saíram $saiu"
        }
        assertTrue(mudos.joinToString(), mudos.isEmpty())
    }
}
