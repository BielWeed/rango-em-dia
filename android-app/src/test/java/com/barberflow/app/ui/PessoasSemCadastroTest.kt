package com.barberflow.app.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.data.ConversationSessionEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * O cartão e a página "Pessoas sem cadastro" (30/12/2026): a lista de Clientes é só de clientes, ninguém some e bloquear usa o mesmo
 * caminho da ficha. Elenco inventado; agora são 09:10 de 20/12/2026 em São Paulo.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PessoasSemCadastroTest : ClientesTelaHarness() {
    private val ana = conversa("ana", "Ana Paula", null, lastSeenAt = at("09:05"))
    private val joao = conversa("joao", "João Entregas", null, lastSeenAt = at("08:00", "2026-12-15"))

    private fun textosUnmerged(): List<String> =
        allUnmergedNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun mostraUnmerged(vararg esperados: String) {
        val on = textosUnmerged()
        for (texto in esperados) assertTrue("esperava '$texto' na árvore sem mesclar; tem: $on", on.any { it == texto })
    }

    private fun naoMostraUnmerged(vararg inesperados: String) {
        val on = textosUnmerged()
        for (texto in inesperados) assertTrue("não esperava '$texto' na árvore sem mesclar; tem: $on", on.none { it == texto })
    }

    private fun clicarFiltro(nome: String) {
        val aba = allNodes().firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.Role) == Role.Tab &&
                no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    .any { it == nome || it.startsWith("$nome, ") }
        } ?: error("aba '$nome' não encontrada; descrições: ${descriptions()}")
        check(aba.config[SemanticsActions.OnClick].action!!.invoke()) { "aba '$nome' recusou o toque" }
        settle()
    }

    private fun topoDaLinha(nome: String): Float =
        allNodes().firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                .any { it == nome || it.startsWith("$nome, ") }
        }?.boundsInRoot?.top ?: error("linha '$nome' não encontrada; descrições: ${descriptions()}")

    private fun voltarDoAndroid() {
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
    }

    private fun bloquearNaPagina(nome: String) {
        tocar(nodeWithDescription("Bloquear $nome"), "Bloquear $nome")
        mostra("Bloquear $nome?")
        clicar("Bloquear")
    }

    @Test
    fun `the card shows even for one person and the page lists most recent first`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        mostra("Pessoas sem cadastro", "1 escreveu no WhatsApp")
        mostraUnmerged("André Souza")
        assertEquals(Role.Button, clickableWithText("Pessoas sem cadastro").role())
        runBlocking { db.dao().saveMessagingBinding(joao) }
        dados = lerDados()
        settle()
        mostra("2 escreveram no WhatsApp")

        abrirSemCadastro()
        mostra("Ana Paula", "Escreveu há 5 min", "João Entregas", "Escreveu 15 dez", ClientesTextos.SEM_CADASTRO_RESPONDE)
        naoMostra("Novo cliente", "Trazer dos contatos")
        naoMostraUnmerged("André Souza")
        assertNull(nodeWithDescriptionOrNull("Todos"))
        assertTrue(topo("Ana Paula") < topo("João Entregas"))
    }

    @Test
    fun `without anybody there is no card`() {
        semear(listOf(andre), listOf(conversaAndre, estranhoBloqueado))
        abrirTela()
        naoMostra("Pessoas sem cadastro")
    }

    @Test
    fun `the screen reader hears who each block button is for and the row says the whole thing`() {
        semear(listOf(andre), listOf(conversaAndre, ana, joao))
        abrirTela()
        abrirSemCadastro()
        assertEquals(Role.Button, nodeWithDescription("Bloquear Ana Paula").role())
        assertEquals(Role.Button, nodeWithDescription("Bloquear João Entregas").role())
        assertEquals(Role.Button, nodeWithDescription("Ana Paula, Escreveu há 5 min").role())
        assertTrue(nodeWithText("Pessoas sem cadastro").config.contains(SemanticsProperties.Heading))
        assertTrue(nodeWithDescription("Bloquear Ana Paula").heightDp() >= 47.5f)
    }

    @Test
    fun `both ways back lead to the clients list`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("1 escreveu no WhatsApp")
        mostraUnmerged("André Souza")
        abrirSemCadastro()
        voltarDoAndroid()
        mostra("1 escreveu no WhatsApp")
        mostraUnmerged("André Souza")
        assertFalse("o voltar não fechou o aplicativo", activity.isFinishing)
    }

    @Test
    fun `blocking from the page asks first, removes the line, offers undo and undo brings the person back`() {
        semear(listOf(andre), listOf(conversaAndre, ana, joao))
        abrirTela()
        abrirSemCadastro()
        tocar(nodeWithDescription("Bloquear Ana Paula"), "Bloquear Ana Paula")
        mostra("Bloquear Ana Paula?")
        clicar("Cancelar")
        assertFalse("cancelar não bloqueia", binding(ana.conversationId)!!.blocked)
        repeat(2) { settle() }

        bloquearNaPagina("Ana Paula")
        esperar("bloqueou") { binding(ana.conversationId)?.blocked == true }
        esperar("a faixa apareceu") { texts().contains("Ana Paula bloqueado.") && !ocupado }
        assertNull("a linha saiu", nodeWithDescriptionOrNull("Bloquear Ana Paula"))
        mostra("João Entregas", "Desfazer")
        assertFalse("só ela foi bloqueada", binding(joao.conversationId)!!.blocked)

        clicar("Desfazer")
        esperar("desfez") { binding(ana.conversationId)?.blocked == false }
        esperar("a linha voltou") { nodeWithDescriptionOrNull("Bloquear Ana Paula") != null }
    }

    @Test
    fun `leaving the tab while the block is being saved still tells how to unblock`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        val entrou = CountDownLatch(1)
        val soltar = CountDownLatch(1)
        // Segura o banco: a gravação do bloqueio só termina depois de a tela sair.
        val segura = thread { db.runInTransaction { entrou.countDown(); soltar.await(20, TimeUnit.SECONDS) } }
        try {
            assertTrue(entrou.await(10, TimeUnit.SECONDS))
            bloquearNaPagina("Ana Paula")
            assertTrue("ainda gravando", ocupado)
            telaVisivel = false
            settle()
        } finally {
            soltar.countDown()
            segura.join(10_000)
        }
        esperar("bloqueou") { binding(ana.conversationId)?.blocked == true && !ocupado }
        assertEquals(listOf(ClientesTextos.bloqueadoSemDesfazerAviso("Ana Paula")), mensagens.toList())
    }

    @Test
    fun `a tap in the instant the lines move opens nothing, not even on the line that just came in`() {
        semear(listOf(andre), listOf(conversaAndre, joao))
        abrirTela()
        abrirSemCadastro()
        // A Ana escreve agora e entra no lugar do João, que desce.
        runBlocking { db.dao().saveMessagingBinding(ana) }
        dados = lerDados()
        settle()
        for (nome in listOf("Ana Paula", "João Entregas")) nodeWithDescription("Bloquear $nome").config[SemanticsActions.OnClick].action!!.invoke()
        nodeWithDescription("Ana Paula, Escreveu há 5 min").config[SemanticsActions.OnClick].action!!.invoke()
        settle()
        naoMostra("Bloquear Ana Paula?", "Bloquear João Entregas?", "É um cliente que já tenho")
        repeat(2) { settle() }
        tocar(nodeWithDescription("Bloquear João Entregas"), "Bloquear João Entregas")
        mostra("Bloquear João Entregas?")
    }

    @Test
    fun `before the conversations are read the page does not say the robot answers everybody`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        dados = lerDados().copy(conversationsLoaded = false, conversations = emptyList())
        settle()
        mostra(ClientesTextos.SEM_CADASTRO_CONFERINDO)
        // A primeira leitura falhou: não há o que esperar, vale a frase neutra.
        dados = lerDados().copy(conversationsLoaded = false, conversationsFailed = true, conversations = emptyList())
        settle()
        mostra(ClientesTextos.ERRO_TITULO, ClientesTextos.SEM_CADASTRO_NAO_CONFERIDO)
        naoMostra(ClientesTextos.SEM_CADASTRO_CONFERINDO)
        dados = lerDados()
        settle()
        mostra(ClientesTextos.SEM_CADASTRO_RESPONDE)
    }

    @Test
    fun `without store timezone loaded the new page never shows wrong hour or day`() {
        val pausadaMaisCedo = conversa("p1", "Thiago", null, paused = true, pausedAt = at("08:40"), lastSeenAt = at("07:00"))
        semear(listOf(andre), listOf(conversaAndre, ana, joao, pausadaMaisCedo))
        abrirTela()
        abrirSemCadastro()
        fusoCarregado = false
        settle()

        // Minutos continuam seguros sem fuso; datas e hora de volta não saem no fuso padrão antes da leitura.
        assertNotNull(nodeWithDescriptionOrNull("Ana Paula, Escreveu há 5 min"))
        assertNotNull(nodeWithDescriptionOrNull("João Entregas, Escreveu antes"))
        assertNotNull(nodeWithDescriptionOrNull("Thiago, Com você, Escreveu antes"))
        naoMostra("Escreveu 15 dez", "Com você · volta 09:40", "Escreveu há 2 h")

        // Quando o fuso da loja carrega, a data e a hora aparecem certas.
        fusoCarregado = true
        settle()
        assertNotNull(nodeWithDescriptionOrNull("João Entregas, Escreveu 15 dez"))
        assertNotNull(nodeWithDescriptionOrNull("Thiago, Com você · volta 09:40, Escreveu há 2 h"))
    }

    @Test
    fun `blocking the last person says so and keeps the undo`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        bloquearNaPagina("Ana Paula")
        esperar("a página diz que não há ninguém") { texts().contains("Ninguém sem cadastro") }
        mostra("Desfazer")
        naoMostra(ClientesTextos.SEM_CADASTRO_RESPONDE)
        tocar(nodeWithDescription("Voltar"), "Voltar")
        naoMostra("Pessoas sem cadastro")
        assertNotNull(nodeWithDescriptionOrNull("Bloqueados, 1"))
        mostra("Desfazer")
    }

    @Test
    fun `the name opens the same sheet with ja tenho and linking removes the line`() {
        semear(listOf(andre), listOf(ana))
        abrirTela()
        abrirSemCadastro()
        tocar(nodeWithDescription("Ana Paula, Escreveu há 5 min"), "Ana Paula")
        mostra("Respondendo", "É um cliente que já tenho")
        clicar("É um cliente que já tenho")
        clicar("André Souza")
        clicar("Confirmar")
        esperar("ligou ao André") { binding(ana.conversationId)?.clientId == andre.id }
        esperar("a página ficou vazia e a ficha fechou") { texts().contains("Ninguém sem cadastro") && !texts().contains("Confirmar") }
    }

    @Test
    fun `whoever waits for the owner shows the special state on the page and stays in com voce`() {
        val anaEsperando = ana.copy(attentionReason = "HUMAN")
        val sessao = ConversationSessionEntity(anaEsperando.conversationId, "", "HANDOFF", at("09:05"), "k")
        semear(listOf(andre), listOf(conversaAndre, anaEsperando, thiago, joao), sessoes = listOf(sessao))
        abrirTela()
        assertNotNull("os dois contam em Com você", nodeWithDescriptionOrNull("Com você, 2"))
        abrirSemCadastro()
        assertNotNull(nodeWithDescriptionOrNull("Ana Paula, Pediu atendimento, Escreveu há 5 min"))
        assertNotNull(nodeWithDescriptionOrNull("Thiago, Com você · volta 09:40, Escreveu há 30 min"))
        mostra(ClientesTextos.SEM_CADASTRO_RESPONDE_MENOS_COM_VOCE)
        tocar(nodeWithDescription("Voltar"), "Voltar")
        clicarFiltro("Com você")
        mostraUnmerged("Ana Paula", "Thiago")
        naoMostra("Pessoas sem cadastro")
        naoMostraUnmerged("João Entregas")
    }

    @Test
    fun `the page text follows the robot`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        robo = robotLigado().copy(paused = true)
        settle()
        mostra(ClientesTextos.SEM_CADASTRO_DESLIGADO)
        naoMostra(ClientesTextos.SEM_CADASTRO_RESPONDE)
        // Pausa automática pelo limite da hora também não diz que o robô responde.
        robo = robotLigado().copy(paused = true, hourlyLimitResumeAt = at("10:00"))
        settle()
        mostra(ClientesTextos.SEM_CADASTRO_DESLIGADO)
        naoMostra(ClientesTextos.SEM_CADASTRO_RESPONDE)
        robo = robotLigado().copy(licensed = false)
        settle()
        mostra(ClientesTextos.SEM_CADASTRO_PARADO)
        naoMostra(ClientesTextos.SEM_CADASTRO_RESPONDE)
        robo = robotLigado().copy(storeRegistered = false)
        settle()
        mostra(ClientesTextos.SEM_CADASTRO_PARADO)
        naoMostra(ClientesTextos.SEM_CADASTRO_RESPONDE)
        robo = null
        settle()
        mostra(ClientesTextos.SEM_CADASTRO_CONFERINDO)
        naoMostra(ClientesTextos.SEM_CADASTRO_RESPONDE)
    }

    @Test
    fun `rotating keeps the page and the open question, and never says there is nobody while loading`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        tocar(nodeWithDescription("Bloquear Ana Paula"), "Bloquear Ana Paula")
        dados = lerDados(carregado = false).copy(clients = emptyList(), messagingBindings = emptyList())
        girar()
        naoMostra("Ninguém sem cadastro", "Clientes")
        dados = lerDados()
        settle()
        mostra("Bloquear Ana Paula?")
        clicar("Bloquear")
        esperar("bloqueou depois do giro") { binding(ana.conversationId)?.blocked == true }
    }

    @Test
    fun `a real client never shows on the page nor in the card while the clients are still being read`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        mostraUnmerged("1 escreveu no WhatsApp")
        abrirSemCadastro()
        // Ao girar, as conversas podem chegar antes dos clientes: a do André fica sem dono por um instante.
        val semClientes = lerDados().copy(clients = emptyList(), clientsLoaded = false)
        dados = semClientes
        girar()
        assertNull(nodeWithDescriptionOrNull("Bloquear André Souza"))
        naoMostraUnmerged("André Souza", "Ninguém sem cadastro")
        mostraUnmerged("Carregando…")
        dados = lerDados()
        repeat(2) { settle() }
        assertNull(nodeWithDescriptionOrNull("Bloquear André Souza"))
        assertNotNull(nodeWithDescriptionOrNull("Bloquear Ana Paula"))
        naoMostraUnmerged("Carregando…")
        voltarDoAndroid()
        dados = semClientes
        settle()
        naoMostraUnmerged("2 escreveram no WhatsApp", "Pessoas sem cadastro")
    }

    @Test
    fun `turning the phone while the block is being saved still blocks only that person`() {
        semear(listOf(andre), listOf(conversaAndre, ana, joao))
        abrirTela()
        abrirSemCadastro()
        val entrou = CountDownLatch(1)
        val soltar = CountDownLatch(1)
        val segura = thread { db.runInTransaction { entrou.countDown(); soltar.await(20, TimeUnit.SECONDS) } }
        try {
            assertTrue(entrou.await(10, TimeUnit.SECONDS))
            bloquearNaPagina("Ana Paula")
            assertTrue("ainda gravando", ocupado)
            girar()
        } finally {
            soltar.countDown()
            segura.join(10_000)
        }
        esperar("bloqueou") { binding(ana.conversationId)?.blocked == true && !ocupado }
        assertFalse(binding(joao.conversationId)!!.blocked)
        assertFalse(binding(conversaAndre.conversationId)!!.blocked)
        assertEquals("a faixa Desfazer não existe mais: o aviso diz como desbloquear", listOf(ClientesTextos.bloqueadoSemDesfazerAviso("Ana Paula")), mensagens.toList())
    }

    @Test
    fun `while the clients are still being read the question waits, and cancel still works`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        tocar(nodeWithDescription("Bloquear Ana Paula"), "Bloquear Ana Paula")
        dados = lerDados().copy(clients = emptyList(), clientsLoaded = false)
        settle()
        mostra("Bloquear Ana Paula?")
        assertFalse("sem os clientes lidos não dá para confirmar", clickableWithText("Bloquear").isEnabled())
        clicar("Cancelar")
        naoMostra("Bloquear Ana Paula?")
        assertFalse(binding(ana.conversationId)!!.blocked)
    }

    @Test
    fun `two quick taps on confirm block once and show no error`() {
        hostDeVerdade = true
        semear(listOf(andre), listOf(conversaAndre, ana, joao))
        abrirTela()
        abrirSemCadastro()
        tocar(nodeWithDescription("Bloquear Ana Paula"), "Bloquear Ana Paula")
        val confirmar = clickableWithText("Bloquear").config[SemanticsActions.OnClick].action!!
        confirmar.invoke()
        confirmar.invoke()
        esperar("bloqueou") { binding(ana.conversationId)?.blocked == true && texts().contains("Ana Paula bloqueado.") && !ocupado }
        assertFalse(binding(joao.conversationId)!!.blocked)
        // Uma gravação só, e sem aviso no topo (vazio): quem fala é a faixa Desfazer.
        assertEquals(listOf(""), mensagens.toList())
        assertEquals("o segundo toque não vira erro", emptyList<String>(), avisosDoTopo.toList())
    }

    @Test
    fun `the person who becomes a client with the question open takes the question away`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        tocar(nodeWithDescription("Bloquear Ana Paula"), "Bloquear Ana Paula")
        mostra("Bloquear Ana Paula?")
        runBlocking { db.dao().saveMessagingBinding(ana.copy(clientId = andre.id)) }
        dados = lerDados()
        repeat(2) { settle() }
        naoMostra("Bloquear Ana Paula?")
        mostra("Ninguém sem cadastro")
        assertFalse(binding(ana.conversationId)!!.blocked)
    }

    @Test
    fun `the request for com voce leaves the page`() {
        semearElenco()
        abrirTela()
        abrirSemCadastro()
        pedidoComVoce = true
        esperar("chegou em Com você") { nodeWithDescriptionOrNull("Com você, 3") != null }
        assertTrue(filtroSelecionado("Com você, 3") == true)
        clicarFiltro("Todos")
        mostraUnmerged("André Souza")
    }

    @Test
    fun `with no clients at all the card, the search and the empty screen live together`() {
        semear(emptyList(), listOf(ana, joao))
        abrirTela()
        mostra("Pessoas sem cadastro", "2 escreveram no WhatsApp", "Nenhum cliente ainda", "Cadastrar à mão", "Buscar por nome ou telefone")
        mostra(ClientesTextos.VAZIO_TODOS_TEXTO_COM_SEM_CADASTRO)
        naoMostra(ClientesTextos.VAZIO_TODOS_TEXTO)
        assertTrue(topo("Pessoas sem cadastro") < topo("Nenhum cliente ainda"))
        buscar("Ana")
        mostra("1 resultado em Todos", "Pessoas sem cadastro")
        mostraUnmerged("Ana Paula")
        naoMostra("Nenhum cliente ainda")
        naoMostraUnmerged("João Entregas")
    }

    @Test
    fun `touching a phone notice closes the question and the page`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        tocar(nodeWithDescription("Bloquear Ana Paula"), "Bloquear Ana Paula")
        mostra("Bloquear Ana Paula?")
        avisosTocados++
        esperar("a pergunta e a página fecharam") { !texts().contains("Bloquear Ana Paula?") && textosUnmerged().contains("André Souza") }
        assertFalse(binding(ana.conversationId)!!.blocked)
    }

    @Test
    fun `when the save fails nobody is blocked, the line stays and there is no undo`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        abrirSemCadastro()
        val sql = db.openHelper.writableDatabase
        for (quando in listOf("INSERT", "UPDATE")) {
            sql.execSQL("CREATE TRIGGER falha_$quando BEFORE $quando ON messaging_bindings BEGIN SELECT RAISE(ABORT, 'falha simulada'); END")
        }
        bloquearNaPagina("Ana Paula")
        esperar("a falha foi contada a quem usa") { avisosDoTopo.isNotEmpty() && !ocupado }
        assertFalse(binding(ana.conversationId)!!.blocked)
        assertNotNull("a linha ficou", nodeWithDescriptionOrNull("Bloquear Ana Paula"))
        naoMostra("Desfazer")
    }

    @Test
    fun `rotating in com voce keeps the filter while the conversations are still being read`() {
        val anaEsperando = ana.copy(attentionReason = "HUMAN")
        val sessao = ConversationSessionEntity(anaEsperando.conversationId, "", "HANDOFF", at("09:05"), "k")
        semear(emptyList(), listOf(anaEsperando), sessoes = listOf(sessao))
        abrirTela()
        clicarFiltro("Com você")
        mostraUnmerged("Ana Paula")
        dados = lerDados().copy(conversations = emptyList(), conversationsLoaded = false)
        girar()
        repeat(2) { settle() }
        dados = lerDados()
        settle()
        assertTrue("continua em Com você", filtroSelecionado("Com você, 1") == true)
    }

    @Test
    fun `search finds both kinds and puts who has no registration under the title`() {
        val anaCliente = cliente("Ana Clara")
        semear(listOf(anaCliente, andre), listOf(ana))
        abrirTela()
        buscar("Ana")
        mostra("2 resultados em Todos", "Pessoas sem cadastro")
        mostraUnmerged("Ana Clara", "Ana Paula")
        assertTrue(topoDaLinha("Ana Clara") < topo("Pessoas sem cadastro"))
        assertTrue(topo("Pessoas sem cadastro") < topoDaLinha("Ana Paula"))
    }

    @Test
    fun `search waits for the clients before saying who has no registration`() {
        semear(listOf(andre), listOf(conversaAndre, ana))
        abrirTela()
        buscar("André")
        mostraUnmerged("André Souza")
        // As conversas chegaram e os clientes ainda não: a do André fica sem dono por um instante.
        dados = lerDados().copy(clients = emptyList(), clientsLoaded = false)
        settle()
        naoMostraUnmerged("Pessoas sem cadastro")
        dados = lerDados()
        settle()
        mostraUnmerged("André Souza")
    }
}
