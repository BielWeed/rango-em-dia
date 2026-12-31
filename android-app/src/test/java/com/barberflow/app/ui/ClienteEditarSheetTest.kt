package com.barberflow.app.ui

import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.room.withTransaction
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.clientesconversas.ClienteEditarSheet
import com.barberflow.app.clientesconversas.PodeRemover
import com.barberflow.app.clientesconversas.podeRemoverDe
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.OutboxEntity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * A folha de cadastrar e editar cliente, com o "Remover cliente" no pé (telas 04g, 04h e 04i) e o "Apagar dados" (LGPD) que a
 * Adega já tinha. Banco de verdade em memória: a remoção, o apagamento e o salvamento são conferidos no que ficou gravado.
 * "Remover" só vale com ZERO pedidos (qualquer status conta). Agora são 09:10 de 20/12/2026.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class ClienteEditarSheetTest : ClientesSheetHarness() {
    private var aberta by mutableStateOf(true)
    private val usouCliente = mutableListOf<String>()

    private val gustavo = cliente("Gustavo Reis", source = "whatsapp")
    private val bruno = cliente("Bruno Lima", "(34) 99702-3344")

    /** [remocao] nulo: calcula dos pedidos semeados (o que a tela faz). */
    private fun abrir(
        cliente: ClientEntity?,
        remocao: PodeRemover? = null,
        nomeNoWhatsApp: String? = null,
        bairros: Map<String, String> = emptyMap(),
    ) {
        aberta = true
        val regra = remocao ?: cliente?.let { podeRemoverDe(it.id, pedidosNoBanco.map { p -> p.clientId }) } ?: PodeRemover.Pode
        val todos = clientesNoBanco.toList()
        val dele = conversasDoBanco().filter { it.clientId != null && it.clientId == cliente?.id }
        mostrar {
            if (aberta) {
                ClienteEditarSheet(
                    cliente = cliente,
                    clientes = todos,
                    nomeNoWhatsApp = nomeNoWhatsApp,
                    conversasDoCliente = dele,
                    remocao = regra,
                    zone = zone,
                    nomesDosBairros = bairros,
                    db = db,
                    acoes = acoes,
                    host = hostAgora(),
                    onFechar = { aberta = false },
                    onUsarCliente = { usouCliente += it },
                )
            }
        }
    }

    /** "Remover" só acende depois de a contagem dos pedidos chegar. */
    private fun remover() { esperar("dá para remover") { clickableWithText("Remover").isEnabled() }; clicar("Remover") }

    // ---- 04g: editar e remover quem nunca fez pedido -------------------------------------------------------------------

    @Test
    fun `edit of a client that never ordered shows remover cliente and the hint`() {
        semear(listOf(gustavo))
        abrir(gustavo, nomeNoWhatsApp = "Gustavo Reis")
        mostra(
            "Editar cliente", "Nome", "Telefone",
            "No WhatsApp aparece como “Gustavo Reis”. Mudar o nome aqui não muda isso: o robô continua reconhecendo.",
            "Salvar cliente", "Remover cliente", "Só dá para remover quem nunca fez pedido.", "Cancelar",
        )
        assertEquals("Gustavo Reis", valorDoCampo("Nome"))
        // Telefone vazio: o campo mostra "Sem telefone" (04g); o teste de salvar abaixo prova que o valor guardado continua vazio.
        assertEquals("Sem telefone", textoDesenhadoDoCampo("Telefone"))
    }

    @Test
    fun `remove asks remover gustavo reis and removes only him`() {
        semear(listOf(gustavo, bruno))
        abrir(gustavo)
        clicar("Remover cliente")
        mostra(
            "Remover Gustavo Reis?",
            "Ele sai de Clientes. Se escrever de novo, volta a aparecer em “Pessoas sem cadastro” e o robô pergunta o nome.",
            "Cancelar", "Remover",
        )
        assertNotNull("só perguntar não remove", clienteNoBanco(gustavo.id))

        clicar("Cancelar")
        settle()
        assertNotNull(clienteNoBanco(gustavo.id))
        assertTrue(aberta)

        clicar("Remover cliente")
        remover()
        esperar("o cliente saiu do banco") { clienteNoBanco(gustavo.id) == null }
        esperar("a folha fechou") { !aberta }
        assertNotNull("os outros ficam", clienteNoBanco(bruno.id))
        assertEquals(listOf("Cliente removido."), mensagens.toList())
    }

    // ---- 04i: recusas ---------------------------------------------------------------------------------------------------------

    @Test
    fun `edit of client with an order shows the refusal band and no remover link`() {
        semear(listOf(bruno), pedidos = listOf(pedidoDe(bruno.id, "10:00", "2026-12-03")))
        abrir(bruno)
        mostra("Editar cliente", "Tem pedidos. Não dá para remover.", "Salvar cliente")
        assertEquals("com telefone o campo mostra o número, não o aviso", "(34) 99702-3344", textoDesenhadoDoCampo("Telefone"))
        naoMostra("Remover cliente", "Só dá para remover quem nunca fez pedido.")
    }

    @Test
    fun `an order in progress also blocks removal`() {
        semear(listOf(bruno), pedidos = listOf(pedidoDe(bruno.id, "09:00", "2026-12-20", status = "NEW")))
        abrir(bruno)
        mostra("Tem pedidos. Não dá para remover.")
        naoMostra("Remover cliente")
    }

    @Test
    fun `a cancelled order still blocks removal`() {
        semear(listOf(bruno), pedidos = listOf(pedidoDe(bruno.id, "15:00", "2026-12-19", status = "CANCELLED")))
        abrir(bruno)
        mostra("Tem pedidos. Não dá para remover.")
        naoMostra("Remover cliente")
    }

    @Test
    fun `removal refused at the moment of the action keeps the client and shows the reason`() {
        semear(listOf(gustavo))
        abrir(gustavo) // a folha abre dizendo que pode remover...
        mostra("Remover cliente")
        // ...mas um pedido entra antes do toque (o robô fechou um pedido): quem decide é a transação, não a tela.
        runBlocking { db.orders().insertOrder(pedidoDe(gustavo.id, "09:05", "2026-12-20", status = "NEW")) }
        clicar("Remover cliente")
        remover()
        esperar("a recusa aparece na folha") { texts().contains("Tem pedidos. Não dá para remover.") }
        assertNotNull("o cliente continua cadastrado", clienteNoBanco(gustavo.id))
        assertTrue("a folha continua aberta", aberta)
        naoMostra("Remover cliente")
    }

    @Test
    fun `remove of a client with a conversation lets the robot ask the name again`() {
        val conversaGustavo = conversa("g1", "Gustavo", gustavo)
        semear(listOf(gustavo), listOf(conversaGustavo))
        abrir(gustavo)
        clicar("Remover cliente")
        remover()
        esperar("o cliente saiu") { clienteNoBanco(gustavo.id) == null }
        // A conversa ficou, sem cliente: a próxima mensagem cai em "não é cliente" e o robô pergunta o nome.
        assertNull(binding(conversaGustavo.conversationId)?.clientId)
        assertEquals("a conversa nunca tem de apontar para um cliente que não existe", 0, conversasDoBanco().count { it.clientId == gustavo.id })
    }

    @Test
    fun `remove of a blocked client says he stays blocked and never promises an answer`() {
        val bloqueada = conversa("g1", "Gustavo", gustavo).copy(blocked = true, paused = true)
        semear(listOf(gustavo), listOf(bloqueada))
        abrir(gustavo)
        clicar("Remover cliente")
        mostra("Ele sai de Clientes, mas continua bloqueado: o robô não responde.")
        remover()
        esperar("o cliente saiu") { clienteNoBanco(gustavo.id) == null }
        assertTrue("remover não desbloqueia", binding(bloqueada.conversationId)!!.blocked)
    }

    @Test
    fun `remove of a client with one blocked and one active conversation tells them apart`() {
        semear(listOf(gustavo), listOf(conversa("g1", "Gustavo", gustavo).copy(blocked = true, paused = true), conversa("g2", "Gustavo Reis", gustavo)))
        abrir(gustavo)
        clicar("Remover cliente")
        mostra("Ele sai de Clientes. A conversa bloqueada continua bloqueada; na outra, o robô volta a perguntar o nome.")
    }

    // ---- Cadastrar e salvar (o formulário que morava na tela) ----------------------------------------------------------------

    @Test
    fun `new client without a name says informe o nome and does not save`() {
        abrir(null)
        mostra("Novo cliente", "Adicionar cliente")
        clicar("Adicionar cliente")
        mostra("Informe o nome do cliente.")
        assertTrue("nada foi gravado", clientesDoBanco().isEmpty())
        assertTrue(aberta)
    }

    @Test
    fun `new client is saved trimmed and the sheet closes`() {
        abrir(null)
        digitar("Nome", "  Lucas Andrade ")
        digitar("Telefone", "(34) 99450-7781")
        clicar("Adicionar cliente")
        esperar("gravou o cliente") { clientesDoBanco().any { it.name == "Lucas Andrade" } }
        esperar("a folha fechou") { !aberta }
        assertEquals(listOf("Cliente salvo."), mensagens.toList())
    }

    @Test
    fun `edit saves the new name and keeps the client id`() {
        semear(listOf(bruno))
        abrir(bruno)
        digitar("Nome", "Bruno Lima Souza")
        clicar("Salvar cliente")
        esperar("o nome mudou") { clienteNoBanco(bruno.id)?.name == "Bruno Lima Souza" }
        assertEquals("(34) 99702-3344", clienteNoBanco(bruno.id)?.phone)
        esperar("a folha fechou") { !aberta }
    }

    @Test
    fun `saving a client without phone keeps the phone empty and never saves the sem telefone text`() {
        semear(listOf(gustavo))
        abrir(gustavo)
        digitar("Nome", "Gustavo Reis Neto")
        clicar("Salvar cliente")
        esperar("o nome mudou") { clienteNoBanco(gustavo.id)?.name == "Gustavo Reis Neto" }
        assertEquals("", clienteNoBanco(gustavo.id)?.phone)
    }

    @Test
    fun `phone of another client asks use that client or save anyway`() {
        val maria = cliente("Maria Souza", "(34) 99811-2020")
        semear(listOf(maria, bruno))
        abrir(bruno)
        digitar("Telefone", "(34) 99811-2020")
        clicar("Salvar cliente")
        mostra("Já existe um cliente com esse telefone: Maria Souza.", "Usar esse cliente", "Salvar mesmo assim")
        assertEquals("ainda não gravou", "(34) 99702-3344", clienteNoBanco(bruno.id)?.phone)

        clicar("Usar esse cliente")
        assertEquals(listOf("Maria Souza"), usouCliente)

        clicar("Salvar mesmo assim")
        esperar("gravou mesmo assim") { clienteNoBanco(bruno.id)?.phone == "(34) 99811-2020" }
    }

    // ---- O que a Adega já tinha no cadastro: resumo, "Apagar dados" e o que salvar NUNCA mexe --------------------------------------

    private val comHistorico = cliente("Helena Prado", "(34) 99100-2200", ultimoPedido = at("19:00", "2026-12-10")).copy(
        savedAddress = "Rua das Palmeiras, 40",
        savedReference = "portão azul",
        savedNeighborhoodId = "b-centro",
        age18ConfirmedAt = at("19:00", "2026-11-02"),
        lgpdNoticeShownAt = at("19:00", "2026-11-02"),
    )

    @Test
    fun `edit shows the last order, the saved address and the 18 plus badge but never writes them`() {
        semear(listOf(comHistorico))
        abrir(comHistorico, bairros = mapOf("b-centro" to "Centro"))
        mostra("Último pedido: 10/12", "Endereço salvo: Rua das Palmeiras, 40 — portão azul · Centro", "18+ confirmado")

        digitar("Nome", "Helena Prado Lima")
        clicar("Salvar cliente")
        esperar("o nome mudou") { clienteNoBanco(comHistorico.id)?.name == "Helena Prado Lima" }
        val depois = clienteNoBanco(comHistorico.id)!!
        // Nenhuma tela grava idade nem aviso LGPD: salvar nome e telefone preserva tudo que é do robô.
        assertEquals(comHistorico.age18ConfirmedAt, depois.age18ConfirmedAt)
        assertEquals(comHistorico.lgpdNoticeShownAt, depois.lgpdNoticeShownAt)
        assertEquals(comHistorico.savedAddress, depois.savedAddress)
        assertEquals(comHistorico.savedReference, depois.savedReference)
        assertEquals(comHistorico.savedNeighborhoodId, depois.savedNeighborhoodId)
        assertEquals(comHistorico.lastOrderAt, depois.lastOrderAt)
    }

    @Test
    fun `new client is saved without age and without the lgpd notice so the robot still asks both`() {
        abrir(null)
        digitar("Nome", "Lucas Andrade")
        digitar("Telefone", "(34) 99450-7781")
        clicar("Adicionar cliente")
        esperar("gravou o cliente") { clientesDoBanco().any { it.name == "Lucas Andrade" } }
        val novo = clientesDoBanco().single { it.name == "Lucas Andrade" }
        assertNull(novo.age18ConfirmedAt)
        assertNull(novo.lgpdNoticeShownAt)
    }

    @Test
    fun `apagar dados asks first, then anonymizes the client and keeps the orders`() {
        semear(listOf(bruno), pedidos = listOf(pedidoDe(bruno.id, "10:00", "2026-12-03")))
        abrir(bruno)
        clicar("Apagar dados")
        mostra("Apagar dados de Bruno Lima?", "Confirmar exclusão", "Cancelar")
        assertNull("só perguntar não apaga", clienteNoBanco(bruno.id)?.anonymizedAt)

        clicar("Cancelar")
        settle()
        assertNull(clienteNoBanco(bruno.id)?.anonymizedAt)
        assertTrue(aberta)

        clicar("Apagar dados")
        clicar("Confirmar exclusão")
        esperar("os dados foram apagados") { clienteNoBanco(bruno.id)?.anonymizedAt != null }
        esperar("a folha fechou") { !aberta }
        assertEquals(listOf("Dados do cliente apagados."), mensagens.toList())
        assertEquals("o pedido fica no histórico, sem dono identificado", 1, runBlocking { db.orders().ordersBetween(0L, Long.MAX_VALUE) }.size)
    }

    // ---- "Apagar dados" de quem tem pedido com outro cliente ----------------------------------------------------------------

    private val joao = cliente("João", source = "whatsapp")
    private val maria = cliente("Maria", "(34) 99811-2020")
    private val jose = cliente("José", "(34) 99811-3030")
    private fun naTela() = texts().joinToString(" | ")

    /** João pediu pelo WhatsApp e a conversa foi ligada a [alvo]: os pedidos estão com ele. */
    private fun pedidosCom(alvo: ClientEntity, letra: String, vararg status: String): List<String> {
        val c = conversa(letra, "João", joao)
        val pedidos = status.map { pedidoDe(joao.id, "08:30", "2026-12-20", it).copy(conversationId = c.conversationId, customerNameSnapshot = "João") }
        semear(conversas = listOf(c), pedidos = pedidos); runBlocking { assertTrue(acoes.religarELimpar(c.conversationId, alvo.id, agora)) }; pedidosNoBanco.clear()
        return pedidos.map { it.id }
    }

    @Test
    fun `apagar dados says how many orders are with somebody else before confirming`() {
        semear(listOf(joao, maria)); val ids = pedidosCom(maria, "a", "DELIVERED", "ACCEPTED"); abrir(joao); clicar("Apagar dados")
        val frase = "Inclui 2 pedidos que hoje estão com Maria, 1 em andamento. Se João e Maria são a mesma pessoa, use Remover cliente."
        esperar("a confirmação diz o que inclui") { frase in naTela() }; mostra("Remover cliente"); assertEquals(maria.id, runBlocking { db.orders().order(ids[0]) }?.clientId)
        clicar("Confirmar exclusão"); esperar("os dados foram apagados") { clienteNoBanco(joao.id)?.anonymizedAt != null }; esperar("a folha fechou") { !aberta }
        assertNull(runBlocking { db.orders().order(ids[0]) }?.clientId)
    }

    @Test
    fun `apagar dados uses the singular and only speaks of what is in progress when there is`() {
        semear(listOf(joao, maria)); pedidosCom(maria, "a", "DELIVERED"); abrir(joao); clicar("Apagar dados")
        esperar("singular") { "Inclui 1 pedido que hoje está com Maria. Se João e Maria são a mesma pessoa, use Remover cliente." in naTela() }
    }

    @Test
    fun `apagar dados with orders in more than one client gives the total`() {
        semear(listOf(joao, maria, jose)); pedidosCom(maria, "a", "DELIVERED"); pedidosCom(jose, "b", "DELIVERED", "DELIVERED"); abrir(joao); clicar("Apagar dados")
        esperar("o total") { "Inclui 3 pedidos que hoje estão com outros clientes. Se João e um deles são a mesma pessoa, use Remover cliente." in naTela() }
    }

    /** Com pedido próprio não há "Remover cliente": a frase não manda para um botão que não existe. */
    @Test
    fun `apagar dados does not send to remover cliente when it is not there`() {
        semear(listOf(joao, maria)); pedidosCom(maria, "a", "DELIVERED"); semear(pedidos = listOf(pedidoDe(joao.id, "10:00", "2026-12-03"))); abrir(joao); clicar("Apagar dados")
        esperar("outra saída") { "Inclui 1 pedido que hoje está com Maria. Se João e Maria são a mesma pessoa, não apague." in naTela() }
    }

    @Test
    fun `apagar dados of who received orders of somebody else says whose they are`() {
        semear(listOf(joao, maria)); val ids = pedidosCom(maria, "a", "DELIVERED", "ACCEPTED"); abrir(maria); clicar("Apagar dados")
        esperar("cita o João") { "Inclui 2 pedidos de João, 1 em andamento. Se João é outra pessoa, separe a conversa antes." in naTela() }
        runBlocking { OrderStore(db).moveStatus(ids[1], OrderStatus.CANCELLED, agora) }; clicar("Confirmar exclusão")
        esperar("pede para olhar") { "Os pedidos deste cliente mudaram agora. Confira e confirme de novo." in naTela() }
        assertTrue(aberta); assertNull(clienteNoBanco(maria.id)?.anonymizedAt); assertEquals(maria.id, runBlocking { db.orders().order(ids[0]) }?.clientId)
        clicar("Apagar dados"); esperar("a frase nova") { "Inclui 2 pedidos de João. Se João é outra pessoa, separe a conversa antes." in naTela() }
        clicar("Confirmar exclusão"); esperar("os dados foram apagados") { clienteNoBanco(maria.id)?.anonymizedAt != null }; assertNull(clienteNoBanco(joao.id)?.anonymizedAt)
    }

    /** Pedidos dela com outro, e de outro com ela: a confirmação diz os dois. */
    @Test
    fun `apagar dados says both ways in the same record`() {
        semear(listOf(joao, maria, jose)); val ana = joao.copy(id = "ana", name = "Ana"); semear(listOf(ana)); val c = conversa("c", "Ana", ana)
        semear(conversas = listOf(c), pedidos = listOf(pedidoDe(ana.id, "08:30", "2026-12-20", "DELIVERED").copy(conversationId = c.conversationId, customerNameSnapshot = "Ana")))
        runBlocking { assertTrue(acoes.religarELimpar(c.conversationId, jose.id, agora)) }; pedidosCom(ana, "a", "DELIVERED"); abrir(ana); clicar("Apagar dados")
        esperar("os dois sentidos") { naTela().let { "Inclui 1 pedido que hoje está com José. Se Ana e José são a mesma pessoa, " in it && " Inclui 1 pedido de João. Se João é outra pessoa, separe a conversa antes." in it } }
    }

    @Test
    fun `apagar dados without orders elsewhere is as always`() {
        semear(listOf(joao, maria)); abrir(joao); clicar("Apagar dados"); mostra("Confirmar exclusão"); repeat(6) { Thread.sleep(25); settle() }
        assertFalse("Inclui" in naTela())
    }

    @Test
    fun `apagar dados asks to look again when the orders changed meanwhile`() {
        semear(listOf(joao, maria)); val ids = pedidosCom(maria, "a", "DELIVERED", "ACCEPTED"); abrir(joao); clicar("Apagar dados")
        esperar("dois") { "Inclui 2 pedidos que hoje estão com Maria, 1 em andamento." in naTela() }
        runBlocking { OrderStore(db).moveStatus(ids[1], OrderStatus.CANCELLED, agora) }; clicar("Confirmar exclusão")
        esperar("pede para olhar") { "Os pedidos deste cliente mudaram agora. Confira e confirme de novo." in naTela() }
        assertTrue(aberta); assertNull(clienteNoBanco(joao.id)?.anonymizedAt); assertEquals(maria.id, runBlocking { db.orders().order(ids[0]) }?.clientId)
        clicar("Apagar dados"); esperar("a frase nova") { "Inclui 2 pedidos que hoje estão com Maria. Se João" in naTela() }
        clicar("Confirmar exclusão"); esperar("os dados foram apagados") { clienteNoBanco(joao.id)?.anonymizedAt != null }
    }

    @Test
    fun `remover cliente of the empty record leaves the orders of Maria alone`() {
        semear(listOf(joao, maria)); val ids = pedidosCom(maria, "a", "DELIVERED", "ACCEPTED"); abrir(joao); clicar("Remover cliente")
        esperar("diz onde ficam") { "o robô pergunta o nome. Os 2 pedidos que hoje estão com Maria ficam lá de vez." in naTela() }; remover()
        esperar("removeu") { clienteNoBanco(joao.id) == null }; for (id in ids) assertEquals(maria.id, runBlocking { db.orders().order(id) }?.clientId)
    }

    @Test
    fun `remover waits for the orders to be counted and cancel works meanwhile`() {
        semear(listOf(joao, maria)); pedidosCom(maria, "a", "DELIVERED"); abrir(joao)
        val entrou = CountDownLatch(1); val soltar = CountDownLatch(1)
        val ocupa = thread { runBlocking { db.withTransaction { entrou.countDown(); soltar.await() } } }
        try {
            assertTrue(entrou.await(10, TimeUnit.SECONDS)); clicar("Remover cliente"); repeat(4) { Thread.sleep(25); settle() }
            assertFalse("ainda não contou", clickableWithText("Remover").isEnabled()); assertTrue(clickableWithText("Cancelar").isEnabled()); assertFalse("de vez" in naTela())
        } finally { soltar.countDown(); ocupa.join() }
        esperar("contou") { "O pedido que hoje está com Maria fica lá de vez." in naTela() }; assertTrue(clickableWithText("Remover").isEnabled())
    }

    @Test
    fun `apagar dados cancels what was still queued or reserved for the client and keeps none of its text`() {
        semear(listOf(bruno, gustavo))
        val chatBruno = conversa("b", "Bruno Lima", bruno)
        val chatGustavo = conversa("a", "Gustavo Reis", gustavo)
        semear(conversas = listOf(chatBruno, chatGustavo))
        val texto = "Resumo do pedido de Bruno Lima, Rua das Palmeiras, 40"
        runBlocking {
            for ((id, estado) in listOf("na-fila" to "PENDING", "em-envio" to "UNCERTAIN", "enviada" to "SENT")) {
                db.dao().enqueue(OutboxEntity(id, chatBruno.conversationId, texto, "reply:$id", state = estado))
            }
            db.dao().enqueue(OutboxEntity("do-outro", chatGustavo.conversationId, "Oi, Gustavo", "reply:do-outro"))
        }
        abrir(bruno)
        clicar("Apagar dados")
        clicar("Confirmar exclusão")
        esperar("os dados foram apagados") { clienteNoBanco(bruno.id)?.anonymizedAt != null }
        esperar("a folha fechou") { !aberta }

        val linhas = runBlocking { db.dao().outboxMessages() }.associateBy { it.id }
        assertEquals("CANCELLED", linhas.getValue("na-fila").state)
        assertEquals("CANCELLED", linhas.getValue("em-envio").state)
        assertEquals("SENT", linhas.getValue("enviada").state)
        for (id in listOf("na-fila", "em-envio", "enviada")) assertEquals(id, "", linhas.getValue(id).body)
        assertEquals("PENDING", linhas.getValue("do-outro").state)
        assertEquals("Oi, Gustavo", linhas.getValue("do-outro").body)
    }

    @Test
    fun `apagar dados of a client already erased says so and closes`() {
        semear(listOf(bruno))
        abrir(bruno)
        // Outra tela apagou os dados enquanto a folha estava aberta.
        runBlocking { db.dao().saveClient(clienteNoBanco(bruno.id)!!.copy(anonymizedAt = agora - 1)) }
        clicar("Apagar dados")
        clicar("Confirmar exclusão")
        esperar("a folha fechou") { !aberta }
        assertEquals(listOf("Os dados desse cliente já estavam apagados."), mensagens.toList())
    }

    @Test
    fun `saving a client that was erased while the sheet was open is refused and nothing is rewritten`() {
        semear(listOf(bruno))
        abrir(bruno)
        runBlocking { db.dao().saveClient(clienteNoBanco(bruno.id)!!.copy(name = "Cliente removido", phone = "", anonymizedAt = agora - 1)) }
        digitar("Nome", "Bruno de Volta")
        clicar("Salvar cliente")
        esperar("a recusa aparece") { texts().contains("Este cliente teve os dados apagados e não pode ser editado.") }
        assertEquals("Cliente removido", clienteNoBanco(bruno.id)?.name)
        assertTrue(aberta)
    }

    @Test
    fun `renaming by the robot while the sheet is open is not undone by saving only the phone`() {
        semear(listOf(bruno))
        abrir(bruno)
        // O robô confirmou o nome com a pessoa depois de a folha abrir.
        runBlocking { db.dao().saveClient(clienteNoBanco(bruno.id)!!.copy(name = "Bruno Lima Souza", nameConfirmed = true)) }
        digitar("Telefone", "(34) 99702-0000")
        clicar("Salvar cliente")
        esperar("o telefone mudou") { clienteNoBanco(bruno.id)?.phone == "(34) 99702-0000" }
        assertEquals("o nome que o robô gravou fica", "Bruno Lima Souza", clienteNoBanco(bruno.id)?.name)
    }

    @Test
    fun `a double tap on adicionar writes the same client, not two`() {
        abrir(null)
        digitar("Nome", "Lucas Andrade")
        digitar("Telefone", "(34) 99450-7781")
        // Dois toques seguidos antes de a primeira gravação terminar: o id nasce com a folha, então grava o MESMO cliente.
        val botao = clickableWithText("Adicionar cliente")
        val acao = botao.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        acao.invoke()
        esperar("gravou") { clientesDoBanco().any { it.name == "Lucas Andrade" } }
        Thread.sleep(150)
        assertEquals(1, clientesDoBanco().count { it.name == "Lucas Andrade" })
    }

    // ---- Ocupado ---------------------------------------------------------------------------------------------------------------------

    @Test
    fun `sheet cannot be dismissed while busy and every writing button is off`() {
        semear(listOf(gustavo))
        abrir(gustavo)
        ocupado = true
        Snapshot.sendApplyNotifications()
        settle()
        assertTrue(desligado("Salvar cliente"))
        assertTrue(desligado("Remover cliente"))
        assertTrue(desligado("Apagar dados"))
        assertTrue(desligado("Cancelar"))

        val folha = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing } as? ComponentDialog
        assertNotNull(folha)
        folha!!.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue(folha.isShowing)
        roots().last().walk()
            .filter { it.config.contains(SemanticsActions.Dismiss) }
            .forEach { it.config[SemanticsActions.Dismiss].action?.invoke() }
        settle()
        assertTrue(folha.isShowing)
        assertTrue(aberta)

        ocupado = false
        Snapshot.sendApplyNotifications()
        settle()
        assertFalse(desligado("Salvar cliente"))
    }

    /** Diz se o campo aceitou o texto: o somente leitura não oferece SetText (ou recusa). */
    private fun tentarDigitar(rotulo: String, valor: String): Boolean =
        (campo(rotulo).config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(valor)) == true).also { settle() }

    @Test
    fun `client edit sheet fields stay read-only while busy and accept edits again once finished`() {
        semear(listOf(bruno))
        abrir(bruno)
        assertEquals("Bruno Lima", valorDoCampo("Nome"))
        assertEquals("(34) 99702-3344", valorDoCampo("Telefone"))

        ocupado = true
        Snapshot.sendApplyNotifications()
        settle()

        assertFalse("campo Nome não pode aceitar texto enquanto grava", tentarDigitar("Nome", "Alterado Durante Gravação"))
        assertFalse("campo Telefone não pode aceitar texto enquanto grava", tentarDigitar("Telefone", "34911112222"))
        assertEquals("Bruno Lima", valorDoCampo("Nome"))
        assertEquals("(34) 99702-3344", valorDoCampo("Telefone"))

        ocupado = false
        Snapshot.sendApplyNotifications()
        settle()

        digitar("Nome", "Bruno Editado")
        digitar("Telefone", "(34) 99111-2222")
        assertEquals("Bruno Editado", valorDoCampo("Nome"))
        assertEquals("(34) 99111-2222", valorDoCampo("Telefone"))
    }
}
