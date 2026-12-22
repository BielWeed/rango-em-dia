package com.barberflow.app.ui

import android.Manifest
import android.os.Looper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModelProvider
import com.barberflow.app.contatos.ContatoCelular
import com.barberflow.app.contatos.ContatosCaminho
import com.barberflow.app.contatos.ContatosFluxo
import com.barberflow.app.contatos.ContatosFluxoTela
import com.barberflow.app.contatos.ContatosFonte
import com.barberflow.app.contatos.ContatosImportacao
import com.barberflow.app.contatos.ContatosTextos
import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.NumeroContato
import com.barberflow.app.contatos.OrigemCliente
import com.barberflow.app.contatos.SincronizarNomesAoEntrar
import com.barberflow.app.contatos.activityEstaGirando
import com.barberflow.app.contatos.decodeOrigem
import com.barberflow.app.contatos.encodeOrigem
import com.barberflow.app.contatos.origemTrazidaDoContato
import com.barberflow.app.contatos.preBlockId
import com.barberflow.app.contatos.rememberContatosFluxo
import com.barberflow.app.contatos.temPermissaoDeContatos
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.DataMaintenanceLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.atomic.AtomicInteger

/**
 * O caminho dos contatos do celular (desenhos 07 a 10b) e o aprendizado do nome novo, com o banco de verdade e uma agenda de
 * mentira (só o elenco inventado). É o mesmo encaixe que a tela Clientes faz ([rememberContatosFluxo], [ContatosFluxoTela],
 * [SincronizarNomesAoEntrar]), montado aqui por um anfitrião mínimo, porque a tela Clientes da Adega só entra na F3. Os testes
 * do Barber Flow que dependem da tela inteira (`ClientesContatosFluxoTest`, `ClientesNomesDosContatosTest`) voltam na F3.
 *
 * O que é da Adega e não existe no Barber Flow: o cliente trazido dos contatos entra com nome NÃO confirmado, sem idade e sem o
 * aviso LGPD, para o robô de pedidos continuar perguntando o nome (com o aviso) e a idade.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class ContatosFluxoTelaTest : ClientesSheetHarness() {
    /** A agenda do celular: conta as leituras e pode segurar a resposta num portão. */
    private class AgendaFalsa(@Volatile var leitura: LeituraContatos) : ContatosFonte {
        val leituras = AtomicInteger()

        @Volatile var portao: CompletableDeferred<Unit>? = null

        @Volatile var lidaNaThreadPrincipal = false

        override suspend fun ler(): LeituraContatos {
            leituras.incrementAndGet()
            if (Thread.currentThread() === Looper.getMainLooper().thread) lidaNaThreadPrincipal = true
            portao?.await()
            return leitura
        }
    }

    private fun celular(chave: String, nome: String, numero: String) =
        ContatoCelular(chave.hashCode().toLong(), chave, nome, listOf(NumeroContato(numero, null, 2, null)))

    private val carlos = celular("k-carlos", "Carlos Mendes", "(34) 99321-4455")
    private val diego = celular("k-diego", "Diego Costa", "(34) 99811-3030")
    private val contatoThiago = celular("k-thiago", "Thiago", "(34) 90000-1111")
    private lateinit var agenda: AgendaFalsa

    private var visivel by mutableStateOf(true)
    private var fonte: ContatosFonte? = null

    private val andre = cliente("André Souza", "(34) 99811-2020")
    private val conversaAndre = conversa("a1", "André Souza", andre)
    private val conversaThiago = conversa("t1", "Thiago", null, paused = true, pausedAt = at("08:40"), lastSeenAt = at("08:40"))

    @Before
    fun preparaAgenda() {
        agenda = AgendaFalsa(LeituraContatos.Lidos(listOf(carlos, diego, contatoThiago), truncado = false))
        fonte = agenda
        visivel = true
    }

    /** O anfitrião: a tela Clientes de mentira, só com o título, os dois links e o encaixe dos contatos. */
    private fun abrirTela() {
        val clientes = clientesNoBanco.toList()
        mostrar {
            if (visivel) {
                val contexto = LocalContext.current
                val app = contexto.applicationContext
                val fluxo = rememberContatosFluxo()
                DisposableEffect(fluxo) { onDispose { if (!contexto.activityEstaGirando()) fluxo.aoSairDaTela() } }
                SincronizarNomesAoEntrar(db = db, fonte = fonte, fluxo = fluxo)
                Column {
                    Text("Clientes")
                    Text("Trazer dos contatos", modifier = Modifier.clickable { fluxo.abrir(ContatosCaminho.TRAZER, temPermissaoDeContatos(app)) })
                    Text("Bloquear dos contatos", modifier = Modifier.clickable { fluxo.abrir(ContatosCaminho.BLOQUEAR, temPermissaoDeContatos(app)) })
                }
                ContatosFluxoTela(
                    fluxo = fluxo,
                    db = db,
                    fonte = checkNotNull(fonte),
                    clientes = clientes,
                    conversas = conversasNoBanco.toList(),
                    criarImportacao = { ContatosImportacao(db, checkNotNull(fonte), onLeftWaiting = { saiuDaEspera += it }) },
                )
            }
        }
    }

    private fun darPermissao() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CONTACTS)

    private fun seletor(rotulo: String, nome: String): SemanticsNode {
        val descricao = "$rotulo, $nome"
        return allNodes().firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { d -> d == descricao } }
            ?: error("nenhum seletor '$descricao'; tem: ${descriptions()}")
    }

    private fun marcar(rotulo: String, nome: String) = tocar(seletor(rotulo, nome), "$rotulo $nome")

    private fun abrirListaDeContatos() {
        darPermissao()
        semear(clientes = listOf(andre), conversas = listOf(conversaAndre, conversaThiago))
        abrirTela()
        clicar("Trazer dos contatos")
        esperar("a lista dos contatos abriu") { texts().contains("Contatos do celular") && texts().contains("Carlos Mendes") }
    }

    private fun salvarCarlos() {
        marcar("Cliente", "Carlos Mendes")
        clicar("Salvar escolhas")
        esperar("o resultado apareceu") { texts().contains("Ver clientes") }
    }

    private fun fluxoDaTela() = ViewModelProvider(activity)[ContatosFluxo::class.java]

    // ---- 07 a 08: a permissão ------------------------------------------------------------------------------------------

    @Test
    fun `with the permission the link opens the list and the contacts are read only then`() {
        darPermissao()
        semear(clientes = listOf(andre), conversas = listOf(conversaAndre))
        abrirTela()
        assertEquals("abrir Clientes não lê os contatos", 0, agenda.leituras.get())

        clicar("Trazer dos contatos")
        esperar("a lista abriu") { texts().contains("Contatos do celular") }

        mostra("Contatos do celular", "Carlos Mendes", "Diego Costa", "Salvar escolhas")
        assertEquals(1, agenda.leituras.get())
    }

    @Test
    fun `without the permission the explanation comes first and nothing is read`() {
        semear(clientes = listOf(andre), conversas = listOf(conversaAndre))
        abrirTela()

        clicar("Trazer dos contatos")

        mostra(ContatosTextos.TRAZER_TITULO, "Continuar", "Agora não")
        naoMostra("Carlos Mendes", "Salvar escolhas")
        assertEquals("sem permissão nada é lido", 0, agenda.leituras.get())
        assertNull("o Android só pergunta no toque em Continuar", shadowOf(activity).lastRequestedPermission)

        clicar("Agora não")
        naoMostra(ContatosTextos.TRAZER_TITULO, "Continuar")
        mostra("Clientes", "Trazer dos contatos")
        assertEquals(0, agenda.leituras.get())
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `bloquear dos contatos asks with the blocking wording`() {
        semear(clientes = listOf(andre), conversas = listOf(conversaAndre))
        abrirTela()

        clicar("Bloquear dos contatos")

        mostra(ContatosTextos.BLOQUEAR_TITULO, "Continuar")
        naoMostra(ContatosTextos.TRAZER_TITULO)
        assertEquals(0, agenda.leituras.get())
    }

    // ---- 09 a 10: salvar e o resultado --------------------------------------------------------------------------------

    @Test
    fun `saving a chosen contact shows the result and the client keeps the robot asking name, age and the lgpd notice`() {
        abrirListaDeContatos()

        salvarCarlos()

        mostra("Pronto", "1 cliente novo.", "Ver clientes", ContatosTextos.DESFAZER_IMPORTACAO)
        val novo = clientesDoBanco().single { it.name == "Carlos Mendes" }
        assertEquals("(34) 99321-4455", novo.phone)
        // Decisão da Adega (a F1 a travou no importador; a tela só confirma que nada a muda): o robô de pedidos continua perguntando o
        // nome (com o aviso LGPD) e a idade de quem a dona trouxe dos contatos.
        assertFalse("o robô de pedidos ainda pergunta o nome de quem veio dos contatos", novo.nameConfirmed)
        assertNull("a idade continua por perguntar", novo.age18ConfirmedAt)
        assertNull("o aviso LGPD continua por mostrar", novo.lgpdNoticeShownAt)
        val origem = decodeOrigem(novo.source) as OrigemCliente.Contatos
        assertEquals("a chave do contato vai junto: é por ela que o nome novo é aprendido", preBlockId("k-carlos"), origem.chaveHash)

        clicar("Ver clientes")
        naoMostra("Ver clientes", ContatosTextos.DESFAZER_IMPORTACAO)
        mostra("Clientes", "Trazer dos contatos")
    }

    @Test
    fun `saving a block of a contact that asked for the store takes the alert off the phone`() {
        darPermissao()
        semear(clientes = listOf(andre), conversas = listOf(conversaAndre, conversaThiago))
        abrirTela()
        clicar("Trazer dos contatos")
        esperar("a lista abriu") { texts().contains("Thiago") }

        marcar("Bloquear", "Thiago")
        clicar("Salvar escolhas")
        esperar("o resultado apareceu") { texts().contains("Ver clientes") }

        assertTrue(binding(conversaThiago.conversationId)!!.blocked)
        assertTrue("quem deixa de esperar sai da bandeja pelo mesmo caminho da tela Clientes", conversaThiago.conversationId in saiuDaEspera)
    }

    @Test
    fun `the receipt survives rotation and Desfazer still works after it`() {
        abrirListaDeContatos()
        salvarCarlos()

        recriar()

        mostra("Pronto", "1 cliente novo.", "Ver clientes", ContatosTextos.DESFAZER_IMPORTACAO)
        clicar(ContatosTextos.DESFAZER_IMPORTACAO)
        esperar("a pergunta do desfazer apareceu") { texts().contains(ContatosTextos.DESFAZER_TITULO) }
        clicar(ContatosTextos.DESFAZER)
        esperar("o desfazer valeu") { clientesDoBanco().none { it.name == "Carlos Mendes" } }
        esperar("a tela mostra o desfeito") { texts().contains(ContatosTextos.DESFEITO_TITULO) }
    }

    @Test
    fun `a rotation while saving neither cancels the save nor loses its result`() {
        abrirListaDeContatos()
        marcar("Cliente", "Carlos Mendes")
        val portao = CompletableDeferred<Unit>()
        agenda.portao = portao
        clicar("Salvar escolhas")
        esperar("a gravação chegou à agenda") { agenda.leituras.get() >= 2 }
        assertTrue("nada foi gravado enquanto a agenda não responde", clientesDoBanco().none { it.name == "Carlos Mendes" })

        recriar()
        portao.complete(Unit)

        esperar("o resultado apareceu depois de girar") { texts().contains("Ver clientes") }
        assertEquals("a gravação rodou uma vez só", 1, clientesDoBanco().count { it.name == "Carlos Mendes" })
        mostra("1 cliente novo.")
    }

    @Test
    fun `leaving the screen ends the undo and coming back shows the list`() {
        abrirListaDeContatos()
        salvarCarlos()

        visivel = false
        settle()
        visivel = true
        settle()

        naoMostra("Ver clientes", ContatosTextos.DESFAZER_IMPORTACAO)
        mostra("Clientes")
        assertNotNull("o que foi gravado continua", clientesDoBanco().singleOrNull { it.name == "Carlos Mendes" })
    }

    @Test
    fun `a failing save keeps the choices and offers to try again`() {
        abrirListaDeContatos()
        marcar("Cliente", "Carlos Mendes")
        // O banco recusa a gravação do cliente: nada pode ficar pela metade.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER recusa_cliente BEFORE INSERT ON clients WHEN NEW.name = 'Carlos Mendes' BEGIN SELECT RAISE(ABORT, 'falha de teste'); END",
        )

        clicar("Salvar escolhas")
        esperar("o aviso de falha apareceu") { texts().contains(ContatosTextos.SALVAR_FALHOU_TITULO) }

        mostra(ContatosTextos.SALVAR_FALHOU_TEXTO, "Tentar de novo", "Salvar escolhas")
        assertTrue(clientesDoBanco().none { it.name == "Carlos Mendes" })
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER recusa_cliente")
        clicar("Tentar de novo")
        esperar("o resultado apareceu") { texts().contains("Ver clientes") }
        assertEquals(1, clientesDoBanco().count { it.name == "Carlos Mendes" })
    }

    @Test
    fun `leaving the screen while saving keeps what was saved but brings back no result and no undo`() {
        abrirListaDeContatos()
        marcar("Cliente", "Carlos Mendes")
        val portao = CompletableDeferred<Unit>()
        agenda.portao = portao
        clicar("Salvar escolhas")
        esperar("a gravação chegou à agenda") { agenda.leituras.get() >= 2 }
        assertTrue(fluxoDaTela().salvando)

        // A dona toca numa notificação e a tela Clientes sai de cena no meio da gravação.
        visivel = false
        settle()
        portao.complete(Unit)
        esperar("a gravação terminou") { !fluxoDaTela().salvando }
        visivel = true
        settle()

        naoMostra("Ver clientes", ContatosTextos.DESFAZER_IMPORTACAO, "Contatos do celular", "Salvar escolhas")
        mostra("Clientes")
        assertEquals("o que foi gravado FICA gravado", 1, clientesDoBanco().count { it.name == "Carlos Mendes" })
        assertNull("sem recibo: o Desfazer não sobrevive à saída", fluxoDaTela().recibo)

        // E o caminho abre de novo normalmente, sem herdar nada.
        clicar("Trazer dos contatos")
        esperar("a lista abriu de novo") { texts().contains("Contatos do celular") }
        naoMostra("Ver clientes")
    }

    @Test
    fun `a restore or erase finishing while the result is open closes the result and the undo`() {
        abrirListaDeContatos()
        salvarCarlos()
        mostra("Ver clientes", ContatosTextos.DESFAZER_IMPORTACAO)

        // O fim de "restaurar cópia" ou "apagar dados": o recibo é de um banco que já não existe.
        DataMaintenanceLock.notifyMaintenanceReset()
        esperar("o resultado fechou") { !texts().contains("Ver clientes") }

        naoMostra(ContatosTextos.DESFAZER_IMPORTACAO, "Contatos do celular")
        mostra("Clientes")
        assertNull(fluxoDaTela().recibo)
    }

    @Test
    fun `a restore finishing while saving writes nothing and shows neither result nor failure`() {
        abrirListaDeContatos()
        marcar("Cliente", "Carlos Mendes")
        val portao = CompletableDeferred<Unit>()
        agenda.portao = portao
        clicar("Salvar escolhas")
        esperar("a gravação chegou à agenda") { agenda.leituras.get() >= 2 }

        DataMaintenanceLock.notifyMaintenanceReset()
        portao.complete(Unit)
        esperar("a gravação terminou") { !fluxoDaTela().salvando }
        settle()

        assertTrue("nada foi gravado: as escolhas eram do banco de antes", clientesDoBanco().none { it.name == "Carlos Mendes" })
        naoMostra("Ver clientes", ContatosTextos.SALVAR_FALHOU_TITULO, "Contatos do celular", "Salvar escolhas")
        mostra("Clientes")
    }

    // ---- T14: o nome novo é aprendido ao entrar na tela ------------------------------------------------------------------

    private fun celularRenomeado(nome: String) = ContatoCelular(1L, "k-carlos", nome, listOf(NumeroContato("(34) 99321-4455", null, 2, null)))

    /** O Carlos veio dos contatos (com a chave) e ainda não escreveu: o nome dele no WhatsApp está pendente. */
    private fun semearCarlosDosContatos() {
        val origem = origemTrazidaDoContato(celularRenomeado("Carlos Mendes"), nomeNoWhatsApp = "Carlos Mendes")
        semear(clientes = listOf(ClientEntity("c-carlos", "Carlos Mendes", "(34) 99321-4455", encodeOrigem(origem), false)))
    }

    private fun agendaComCarlosRenomeado(): AgendaFalsa =
        AgendaFalsa(LeituraContatos.Lidos(listOf(celularRenomeado("Carlos Mendes Filho")), truncado = false)).also { fonte = it }

    private fun origemDoCarlos(): OrigemCliente.Contatos =
        decodeOrigem(runBlocking { db.dao().client("c-carlos") }!!.source) as OrigemCliente.Contatos

    @Test
    fun `with the permission opening the screen teaches the new name, in the background`() {
        darPermissao()
        val agendaNova = agendaComCarlosRenomeado()
        semearCarlosDosContatos()

        abrirTela()

        esperar("o nome novo foi aprendido") { origemDoCarlos().nomeNoWhatsApp == "Carlos Mendes Filho" }
        assertEquals("o nome antigo vira apelido", "Carlos Mendes", origemDoCarlos().apelido)
        assertEquals("o nome que a dona vê não muda", "Carlos Mendes", runBlocking { db.dao().client("c-carlos") }!!.name)
        assertEquals(1, agendaNova.leituras.get())
        assertFalse("a agenda é lida fora da thread principal", agendaNova.lidaNaThreadPrincipal)
    }

    @Test
    fun `without the permission the screen neither reads the contacts nor asks for the permission`() {
        val agendaNova = agendaComCarlosRenomeado()
        semearCarlosDosContatos()

        abrirTela()
        Thread.sleep(300)
        settle()

        assertEquals(0, agendaNova.leituras.get())
        assertEquals("o nome pendente continua o mesmo", "Carlos Mendes", origemDoCarlos().nomeNoWhatsApp)
        assertNull("nunca pede a permissão sozinha", shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `it runs once per visit to the screen, a rotation does not count and coming back does`() {
        darPermissao()
        val agendaNova = agendaComCarlosRenomeado()
        semearCarlosDosContatos()
        abrirTela()
        esperar("a primeira leitura") { agendaNova.leituras.get() == 1 }
        esperar("o nome novo foi aprendido") { origemDoCarlos().nomeNoWhatsApp == "Carlos Mendes Filho" }
        // A gravação termina antes de a volta ser marcada: girar no meio disso é "corrida cortada", que a tela nova refaz de propósito.
        esperar("a volta foi marcada como feita") { fluxoDaTela().nomesAprendidosNestaVolta }

        recriar()
        Thread.sleep(300)
        settle()
        assertEquals("girar a tela é a mesma volta: não lê de novo", 1, agendaNova.leituras.get())

        visivel = false
        settle()
        visivel = true
        settle()
        esperar("voltar à tela lê uma vez mais") { agendaNova.leituras.get() == 2 }
        Thread.sleep(300)
        settle()
        assertEquals(2, agendaNova.leituras.get())
    }

    @Test
    fun `a client that already wrote is never touched by the screen`() {
        darPermissao()
        val agendaNova = agendaComCarlosRenomeado()
        // Já escreveu: o nome pendente foi limpo (o robô o reconheceu), só sobra a chave.
        val origem = origemTrazidaDoContato(celularRenomeado("Carlos Mendes"), nomeNoWhatsApp = null)
        semear(clientes = listOf(ClientEntity("c-carlos", "Carlos Mendes", "(34) 99321-4455", encodeOrigem(origem), true)))
        val antes = runBlocking { db.dao().client("c-carlos") }

        abrirTela()
        Thread.sleep(300)
        settle()

        assertEquals(antes, runBlocking { db.dao().client("c-carlos") })
        assertEquals("nada a aprender: nem lê os contatos", 0, agendaNova.leituras.get())
    }
}
