package com.barberflow.app.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.data.ConversationSessionEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * A tela Clientes quando só a leitura das conversas falha (02d): o cartão no alto e a lista continua, sem afirmar nada que
 * venha das conversas. Fica fora de [ClientesScreenTest] porque o [FreshSandboxRunner] não aguenta classe grande: passando do
 * cache de sandboxes do Robolectric (3 por SDK), o encerramento da classe falha.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class ClientesScreenErroTest : ClientesTelaHarness() {

    private fun filtroTab(nome: String) = allNodes().firstOrNull { no ->
        no.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Tab &&
            no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == nome || it.startsWith("$nome, ") }
    } ?: error("aba '$nome' não está na tela; descrições: ${descriptions()}")

    private fun clicarFiltro(nome: String) {
        val no = filtroTab(nome)
        check(no.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!.invoke()) { "aba '$nome' recusou toque" }
        settle()
    }

    /** A leitura das conversas falha com o que já tinha sido lido ainda em mãos (é o pior caso: estado velho não pode valer). */
    private fun falharConversas() {
        dados = lerDados().copy(conversationsFailed = true)
        esperar("a tela de erro apareceu") { texts().contains(ClientesTextos.ERRO_TITULO) }
    }

    /** André pediu atendimento: sem a leitura das conversas a tela não pode saber disso. */
    private fun semearElencoComPedido() {
        semearElenco()
        runBlocking {
            db.dao().saveMessagingBinding(conversaAndre.copy(attentionReason = "HUMAN"))
            db.dao().saveConversation(ConversationSessionEntity(conversaAndre.conversationId, andre.id, "HANDOFF", at("09:06"), "k"))
        }
    }

    private fun linhaNaTela(nome: String) = descriptions().single { it.startsWith("$nome, ") }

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

    private fun topoDaLinha(nome: String): Float = nodeWithDescription(linhaNaTela(nome)).boundsInRoot.top

    @Test
    fun `a failed read of the conversations shows the 02d card above the clients and the rows claim nothing from conversations`() {
        semearElencoComPedido()
        abrirTela()
        // Lida com sucesso: os números e os estados aparecem e não há erro.
        mostraUnmerged("André Souza", "Bruno Lima")
        mostra(ClientesTextos.BOTAO_DEVOLVER, "Esperando atendimento (1)")
        naoMostra(ClientesTextos.ERRO_TITULO, ClientesTextos.ERRO_TENTAR_DE_NOVO)
        assertTrue("com a leitura boa o filtro tem número", descriptions().any { it.startsWith("Com você, ") })
        assertTrue(linhaNaTela("André Souza"), ClientesTextos.PEDIU_ATENDIMENTO in linhaNaTela("André Souza"))
        val tentativas = AtomicInteger()
        aoTentarDeNovo = { tentativas.incrementAndGet(); dados = lerDados() }
        falharConversas()
        // 1) o cartão fica no alto e os clientes continuam embaixo dele.
        mostra(ClientesTextos.ERRO_TEXTO, ClientesTextos.ERRO_TENTAR_DE_NOVO)
        mostraUnmerged("André Souza", "Bruno Lima")
        assertTrue("o cartão vem antes da lista", topo(ClientesTextos.ERRO_TITULO) < topoDaLinha("André Souza"))
        // As linhas dizem só o que foi lido: nome, telefone e visita. O bloqueio vem dos vínculos.
        assertEquals("André Souza, (34) 99811-2020, Pedido 28 nov", linhaNaTela("André Souza"))
        assertEquals("Bruno Lima, (34) 99702-3344, Pedido 3 dez", linhaNaTela("Bruno Lima"))
        assertEquals("Renato Dias, (34) 99671-4402", linhaNaTela("Renato Dias"))
        // A lista é preguiçosa e o cartão é alto: o quarto cliente se acha pela busca.
        buscar("Rodrigo")
        assertTrue(linhaNaTela("Rodrigo Alves"), ClientesTextos.BLOQUEADO in linhaNaTela("Rodrigo Alves"))
        buscar("")
        naoMostra(ClientesTextos.BOTAO_DEVOLVER, "Esperando atendimento (1)")
        naoMostraUnmerged(ClientesTextos.PEDIU_ATENDIMENTO)
        mostra(ClientesTextos.ROBO_LIGADO)
        // Anúncio calmo pelo leitor de tela.
        assertEquals(LiveRegionMode.Polite, nodeWithText(ClientesTextos.ERRO_TITULO).config.getOrNull(SemanticsProperties.LiveRegion))
        // 2) os filtros continuam, sem número nenhum.
        assertTrue("o filtro Todos continua", filtroSelecionado("Todos") == true)
        assertTrue("Com você sem número", descriptions().contains("Com você"))
        assertTrue("Bloqueados sem número", descriptions().contains("Bloqueados"))
        assertTrue("nenhum filtro com número", descriptions().none { it.startsWith("Com você, ") || it.startsWith("Bloqueados, ") })
        // 7) Tentar de novo relê de verdade e tudo volta.
        clicar(ClientesTextos.ERRO_TENTAR_DE_NOVO)
        esperar("a lista voltou ao normal") { !texts().contains(ClientesTextos.ERRO_TITULO) }
        assertEquals(1, tentativas.get())
        naoMostra(ClientesTextos.ERRO_TENTAR_DE_NOVO)
        mostra(ClientesTextos.BOTAO_DEVOLVER, "Esperando atendimento (1)")
        assertTrue(linhaNaTela("André Souza"), ClientesTextos.PEDIU_ATENDIMENTO in linhaNaTela("André Souza"))
        assertTrue("os números voltaram", descriptions().any { it.startsWith("Com você, ") })
    }

    @Test
    fun `search still finds clients while the conversations cannot be read`() {
        semearElenco()
        abrirTela()
        falharConversas()
        buscar("Bruno")
        mostra(ClientesTextos.ERRO_TITULO, ClientesTextos.resultadosEm(1, ClientesTextos.FILTRO_TODOS))
        mostraUnmerged("Bruno Lima")
        naoMostraUnmerged("André Souza")
    }

    @Test
    fun `with the read failed Com voce shows only the card and Bloqueados keeps the blocked ones`() {
        semearElenco()
        abrirTela()
        falharConversas()
        clicarFiltro("Com você")
        mostra(ClientesTextos.ERRO_TITULO)
        naoMostra("Ninguém esperando você", ClientesTextos.VAZIO_COM_VOCE_TEXTO)
        naoMostraUnmerged("Bruno Lima", "Renato Dias", "Thiago")
        assertTrue("nenhuma linha", descriptions().none { it.startsWith("Bruno Lima, ") || it.startsWith("Renato Dias, ") })
        buscar("Bruno")
        mostra(ClientesTextos.ERRO_TITULO)
        naoMostra(ClientesTextos.SEM_RESULTADO_TITULO, ClientesTextos.resultadosEm(0, ClientesTextos.FILTRO_COM_VOCE))
        buscar("")
        clicarFiltro("Bloqueados")
        mostra(ClientesTextos.ERRO_TITULO)
        mostraUnmerged("Rodrigo Alves", "+55 34 98811-0022")
        naoMostra("Ninguém bloqueado")
        naoMostraUnmerged("André Souza")
    }

    @Test
    fun `with the read failed and nobody blocked Bloqueados shows only the card`() {
        semear(listOf(andre), listOf(conversaAndre))
        abrirTela()
        falharConversas()
        clicarFiltro("Bloqueados")
        mostra(ClientesTextos.ERRO_TITULO)
        naoMostra("Ninguém bloqueado", ClientesTextos.LINK_BLOQUEAR_DOS_CONTATOS)
        naoMostraUnmerged("André Souza")
    }

    @Test
    fun `with the read failed and no registered client only the card shows`() {
        semear(emptyList(), emptyList())
        abrirTela()
        falharConversas()
        naoMostra("Nenhum cliente ainda", "Cadastrar à mão", ClientesTextos.LINK_TRAZER_DOS_CONTATOS)
    }

    @Test
    fun `with no registered clients strangers stay visible with NaoConferido and an open sheet does not close on failure`() {
        semear(emptyList(), listOf(estranho, thiago))
        abrirTela()
        abrirSemCadastro()
        mostra("Thiago", "Com você · volta 09:40")
        tocar(nodeWithDescription(linhaNaTela("Thiago")), "Thiago")
        mostra(ClientesTextos.STATUS_COM_VOCE_TITULO, ClientesTextos.BOTAO_DEVOLVER)

        falharConversas()
        esperar("a folha continua aberta com estado não conferido") {
            texts().contains(ClientesTextos.STATUS_NAO_CONFERIDO_TITULO)
        }
        mostra("Thiago", ClientesTextos.STATUS_NAO_CONFERIDO_TITULO, ClientesTextos.STATUS_NAO_CONFERIDO_TEXTO)
        naoMostra(ClientesTextos.BOTAO_DEVOLVER, ClientesTextos.STATUS_COM_VOCE_TITULO)

        // Fecha a folha para conferir a página embaixo do cartão 02d.
        telaVisivel = false
        settle()
        telaVisivel = true
        settle()
        abrirSemCadastro()
        mostra(ClientesTextos.ERRO_TITULO, "+55 34 99877-1203", ClientesTextos.SEM_CADASTRO_NAO_CONFERIDO)
        assertTrue("o cartão vem antes de quem escreveu", topo(ClientesTextos.ERRO_TITULO) < topo("+55 34 99877-1203"))
        assertEquals("+55 34 99877-1203, Escreveu há 5 min", linhaNaTela("+55 34 99877-1203"))
        assertEquals("Thiago, Escreveu há 30 min", linhaNaTela("Thiago"))
        naoMostra("Com você · volta 09:40", ClientesTextos.VAZIO_TODOS_TITULO)
        // Na lista, o erro continua no alto e o cartão das pessoas vem depois.
        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertTrue(topo(ClientesTextos.ERRO_TITULO) < topo(ClientesTextos.SEM_CADASTRO_TITULO))
        naoMostra(ClientesTextos.VAZIO_TODOS_TITULO)
    }

    @Test
    fun `the detail opened during the failure does not claim a conversation state and does not offer Devolver`() {
        semearElencoComPedido()
        abrirTela()
        falharConversas()
        for (nome in listOf("André Souza", "Bruno Lima")) {
            tocar(nodeWithDescription(linhaNaTela(nome)), nome)
            mostra(ClientesTextos.STATUS_NAO_CONFERIDO_TITULO, ClientesTextos.STATUS_NAO_CONFERIDO_TEXTO)
            naoMostra(
                ClientesTextos.BOTAO_DEVOLVER, ClientesTextos.STATUS_RESPONDE_TITULO, ClientesTextos.STATUS_PEDIU_TITULO,
                ClientesTextos.STATUS_COM_VOCE_TITULO,
            )
            // A folha fecha como na troca de aba: a tela sai da composição e volta.
            telaVisivel = false
            settle()
            telaVisivel = true
            settle()
        }
        buscar("Rodrigo")
        tocar(nodeWithDescription(linhaNaTela("Rodrigo Alves")), "Rodrigo Alves")
        mostra(ClientesTextos.STATUS_BLOQUEADO_TITULO, ClientesTextos.BOTAO_DESBLOQUEAR)
    }

    @Test
    fun `with the robot off for everyone the detail still says the conversation was not checked`() {
        semearElencoComPedido()
        robo = robotLigado().copy(paused = true)
        abrirTela()
        falharConversas()
        tocar(nodeWithDescription(linhaNaTela("Bruno Lima")), "Bruno Lima")
        mostra(ClientesTextos.STATUS_DESLIGADO_TEXTO, "Não deu para conferir a conversa de Bruno agora")
        naoMostra(ClientesTextos.BOTAO_DEVOLVER, "Quando ligar, Bruno continua com você até 09:58")
    }
}
