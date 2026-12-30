package com.barberflow.app.ui

import com.barberflow.app.ajustes.ApagarDados
import com.barberflow.app.instalacao.HoraDaCidadePanel
import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.LocalStoreZoneLoaded
import com.barberflow.app.OperationalExecutionState
import com.barberflow.app.adega.data.DEFAULT_STORE_ZONE
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.clientesconversas.RoboGeralCard
import com.barberflow.app.clientesconversas.RoboGeralEstado
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.CopiaPanel
import com.barberflow.app.instalacao.FuncionamentoPanel
import com.barberflow.app.lojapronta.TrocaDaCopia
import com.barberflow.app.screens.CopiaActions
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.ScreenColumn
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class PainelTelasBusyParity05118Test : ClientesHarness() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val zone = DEFAULT_STORE_ZONE
    private val openDbs = mutableListOf<AppDatabase>()

    @After
    fun closeDbs() {
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
    }

    private fun openInMemoryDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs += it }

    private fun awaitCondition(description: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            settle()
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20L)
        }
        settle()
        assertTrue("tempo esgotado ($description); textos=${texts()}", condition())
    }

    private fun mainRoot(): SemanticsNode = roots().first()

    private fun dialogRoot(): SemanticsNode {
        val current = roots()
        check(current.size >= 2) { "esperava diálogo aberto; janelas=${current.size}; textos=${texts()}" }
        return current.last()
    }

    private fun textsIn(root: SemanticsNode): List<String> =
        root.walk().toList().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        }

    private fun findButtonIn(root: SemanticsNode, label: String): SemanticsNode =
        root.walk().firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum botão '$label'; textos=${textsIn(root)}")

    private fun scrollMainToButton(label: String): SemanticsNode {
        val scrollNode = mainRoot().walk().firstOrNull {
            it.config.contains(SemanticsActions.ScrollBy) &&
                it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
        }
        if (scrollNode != null) {
            val existing = mainRoot().walk().firstOrNull { node ->
                node.config.contains(SemanticsActions.OnClick) &&
                    node.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                    }
            }
            if (existing != null) return existing
            repeat(10) {
                scrollNode.config[SemanticsActions.ScrollBy].action?.invoke(0f, 350f)
                settle()
                val found = mainRoot().walk().firstOrNull { node ->
                    node.config.contains(SemanticsActions.OnClick) &&
                        node.walk().any { child ->
                            child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                        }
                }
                if (found != null) return found
            }
        }
        return findButtonIn(mainRoot(), label)
    }

    private fun invokeOnClickDirectly(node: SemanticsNode) {
        node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        settle()
    }

    private fun pressTopDialogBack() {
        val dialog = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing } as? ComponentDialog
        assertNotNull("esperava diálogo aberto para acionar onDismissRequest", dialog)
        dialog!!.onBackPressedDispatcher.onBackPressed()
        settle()
    }

    private fun chaveDoRobo(): SemanticsNode =
        allNodes().firstOrNull { it.config.contains(SemanticsProperties.ToggleableState) }
            ?: error("chave do robô não encontrada; textos=${texts()}")

    @Test(timeout = 30_000)
    fun `RoboGeralCard ConfirmarDesligarDialogo blocks inFlight and closes on exec busy`() {
        val exec = OperationalExecutionState()
        var desligou = 0

        mostrar {
            CompositionLocalProvider(LocalOperationalExecutionState provides exec) {
                RoboGeralCard(
                    estado = RoboGeralEstado.Ligado(atendendoAgora = 2),
                    busy = false,
                    onLigar = {},
                    onDesligar = { desligou++ },
                    onResolver = {},
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }

        tocar(chaveDoRobo(), "chave")
        awaitCondition("esperava diálogo ConfirmarDesligarDialogo") {
            roots().size >= 2 && textsIn(dialogRoot()).contains(ClientesTextos.DESLIGAR_TITULO)
        }

        exec.inFlight.set(true)
        val confirmInFlight = findButtonIn(dialogRoot(), ClientesTextos.DESLIGAR_CONFIRMAR)
        val cancelInFlight = findButtonIn(dialogRoot(), ClientesTextos.CANCELAR)
        assertTrue("inFlight não deve desabilitar Desligar", confirmInFlight.isEnabled())
        assertTrue("inFlight não deve desabilitar Cancelar", cancelInFlight.isEnabled())

        invokeOnClickDirectly(confirmInFlight)
        invokeOnClickDirectly(cancelInFlight)
        pressTopDialogBack()
        assertTrue("diálogo deve seguir aberto com inFlight=true", roots().size >= 2)
        assertEquals("não pode desligar com inFlight=true", 0, desligou)

        exec.inFlight.set(false)
        exec.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        settle()

        assertEquals("exec.busy deve fechar ConfirmarDesligarDialogo", 1, roots().size)
        naoMostra(ClientesTextos.DESLIGAR_TITULO)
        assertFalse("chave deve desabilitar com exec.busy=true", chaveDoRobo().isEnabled())
        invokeOnClickDirectly(chaveDoRobo())
        assertEquals(1, roots().size)
        assertEquals(0, desligou)

        exec.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()

        assertTrue("chave deve reabilitar ao liberar exec.busy", chaveDoRobo().isEnabled())
        tocar(chaveDoRobo(), "chave")
        awaitCondition("esperava diálogo reaberto") {
            roots().size >= 2 && textsIn(dialogRoot()).contains(ClientesTextos.DESLIGAR_TITULO)
        }
        tocar(findButtonIn(dialogRoot(), ClientesTextos.DESLIGAR_CONFIRMAR), "Desligar")
        assertEquals(1, desligou)
        assertEquals(1, roots().size)
    }

    @Test(timeout = 30_000)
    fun `RoboGeralCard FaltaPasso guards inFlight and disables actions on exec busy`() {
        val exec = OperationalExecutionState()
        val resolveu = mutableListOf<Destination>()

        mostrar {
            CompositionLocalProvider(LocalOperationalExecutionState provides exec) {
                RoboGeralCard(
                    estado = RoboGeralEstado.FaltaPasso(
                        motivo = "Falta liberar as notificações no passo a passo.",
                        resolver = Destination.RoboGuia,
                        podeDesligar = true,
                    ),
                    busy = false,
                    onLigar = {},
                    onDesligar = {},
                    onResolver = { resolveu += it },
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }

        exec.inFlight.set(true)
        assertTrue(clickableWithText(ClientesTextos.BOTAO_RESOLVER).isEnabled())
        assertTrue(clickableWithText(ClientesTextos.LINK_DESLIGAR_ROBO).isEnabled())
        invokeOnClickDirectly(clickableWithText(ClientesTextos.BOTAO_RESOLVER))
        invokeOnClickDirectly(clickableWithText(ClientesTextos.LINK_DESLIGAR_ROBO))
        assertTrue("Resolver deve ignorar toque com inFlight=true", resolveu.isEmpty())
        assertEquals("Desligar não deve abrir diálogo com inFlight=true", 1, roots().size)

        exec.inFlight.set(false)
        exec.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        settle()

        assertFalse(clickableWithText(ClientesTextos.BOTAO_RESOLVER).isEnabled())
        assertFalse(clickableWithText(ClientesTextos.LINK_DESLIGAR_ROBO).isEnabled())

        exec.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()

        clicar(ClientesTextos.BOTAO_RESOLVER)
        assertEquals(listOf<Destination>(Destination.RoboGuia), resolveu)
    }

    @Test(timeout = 30_000)
    fun `FuncionamentoPanel timezone and actions guard inFlight, exec busy and BackHandler`() {
        val database = openInMemoryDb()
        val exec = OperationalExecutionState()
        var executeCalls = 0

        val launched = mostrar {
            val scope = rememberCoroutineScope()
            CompositionLocalProvider(
                LocalOperationalExecutionState provides exec,
                LocalStoreZoneLoaded provides true,
            ) {
                ScreenColumn {
                    HoraDaCidadePanel(
                        db = database,
                        zone = zone,
                        busy = false,
                        execute = { block ->
                            executeCalls++
                            scope.launch { block() }
                        },
                    )
                    FuncionamentoPanel(
                        db = database,
                        zone = zone,
                        busy = false,
                        execute = { block ->
                            executeCalls++
                            scope.launch { block() }
                        },
                    )
                }
            }
        }

        awaitCondition("esperava opções de fuso") { textsIn(mainRoot()).contains("Acre") }
        tocar(scrollMainToButton("Acre"), "Acre")
        val callsBefore = executeCalls

        exec.inFlight.set(true)
        val saveInFlight = scrollMainToButton("Salvar horário")
        assertTrue("inFlight não deve desabilitar Salvar horário", saveInFlight.isEnabled())
        invokeOnClickDirectly(saveInFlight)
        invokeOnClickDirectly(scrollMainToButton("Ferramentas de suporte"))
        assertEquals("Salvar horário não pode chamar execute em inFlight", callsBefore, executeCalls)

        exec.inFlight.set(false)
        exec.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        settle()

        assertFalse(scrollMainToButton("Salvar horário").isEnabled())
        assertFalse(scrollMainToButton("Ferramentas de suporte").isEnabled())
        invokeOnClickDirectly(scrollMainToButton("Salvar horário"))
        assertEquals(callsBefore, executeCalls)
        launched.onBackPressedDispatcher.onBackPressed()
        settle()
        assertFalse("BackHandler deve absorver voltar com exec.busy=true", launched.isFinishing)

        exec.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()
        assertTrue(scrollMainToButton("Salvar horário").isEnabled())
        tocar(scrollMainToButton("Salvar horário"), "Salvar horário")
        assertEquals(callsBefore + 1, executeCalls)

        launched.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue("BackHandler deve liberar voltar com exec.busy=false", launched.isFinishing)
    }

    @Test(timeout = 30_000)
    fun `CopiaPanel Apagar dados dialog and actions guard inFlight and exec busy`() {
        val exec = OperationalExecutionState()
        var exportCalls = 0
        var pickCalls = 0
        var eraseCalls = 0

        mostrar {
            CompositionLocalProvider(LocalOperationalExecutionState provides exec) {
                ScreenColumn {
                    CopiaPanel(
                        busy = false,
                        actions = CopiaActions(
                            restoreUri = null,
                            onExport = { exportCalls++ },
                            onPickBackup = { pickCalls++ },
                            onRestoreDismiss = {},
                            onRestoreConfirm = {},
                            onEraseConfirmed = {},
                        ),
                    )
                    ApagarDados(ocupado = false) { eraseCalls++ }
                }
            }
        }

        exec.inFlight.set(true)
        invokeOnClickDirectly(scrollMainToButton("Guardar uma cópia"))
        invokeOnClickDirectly(scrollMainToButton("Voltar para uma cópia"))
        assertEquals(0, exportCalls)
        assertEquals(0, pickCalls)

        exec.inFlight.set(false)
        tocar(scrollMainToButton("Apagar dados do aplicativo"), "Apagar dados do aplicativo")
        awaitCondition("esperava diálogo Apagar dados deste aparelho?") {
            roots().size >= 2 && textsIn(dialogRoot()).contains("Apagar dados deste aparelho?")
        }

        exec.inFlight.set(true)
        val confirmInFlight = findButtonIn(dialogRoot(), "Apagar dados")
        val cancelInFlight = findButtonIn(dialogRoot(), "Cancelar")
        assertTrue("inFlight não deve desabilitar Apagar dados", confirmInFlight.isEnabled())
        assertTrue("inFlight não deve desabilitar Cancelar", cancelInFlight.isEnabled())

        invokeOnClickDirectly(confirmInFlight)
        invokeOnClickDirectly(cancelInFlight)
        pressTopDialogBack()
        assertTrue("diálogo deve seguir aberto com inFlight=true", roots().size >= 2)
        assertEquals(0, eraseCalls)

        exec.inFlight.set(false)
        exec.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        settle()

        val confirmBusy = findButtonIn(dialogRoot(), "Apagar dados")
        val cancelBusy = findButtonIn(dialogRoot(), "Cancelar")
        assertFalse("Apagar dados deve desabilitar com exec.busy=true", confirmBusy.isEnabled())
        assertFalse("Cancelar deve desabilitar com exec.busy=true", cancelBusy.isEnabled())
        invokeOnClickDirectly(confirmBusy)
        invokeOnClickDirectly(cancelBusy)
        pressTopDialogBack()
        assertTrue(roots().size >= 2)
        assertEquals(0, eraseCalls)

        exec.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()

        assertTrue(findButtonIn(dialogRoot(), "Apagar dados").isEnabled())
        tocar(findButtonIn(dialogRoot(), "Cancelar"), "Cancelar")
        awaitCondition("esperava diálogo fechado") { roots().size == 1 }
        assertTrue(scrollMainToButton("Guardar uma cópia").isEnabled())
    }

    @Test(timeout = 30_000)
    fun `CopiaPanel Restaurar dialog guards inFlight and disables buttons on exec busy`() {
        val exec = OperationalExecutionState()
        var dismissCalls = 0
        var confirmCalls = 0
        val uri = Uri.parse("content://barberflow/backup.json")

        mostrar {
            CompositionLocalProvider(LocalOperationalExecutionState provides exec) {
                ScreenColumn {
                    CopiaPanel(
                        busy = false,
                        actions = CopiaActions(
                            restoreUri = uri,
                            troca = TrocaDaCopia("18 itens, 34 clientes, 120 pedidos", "28 de dezembro", "18 itens, 31 clientes, 96 pedidos", celularVazio = false),
                            onExport = {},
                            onPickBackup = {},
                            onRestoreDismiss = { dismissCalls++ },
                            onRestoreConfirm = { confirmCalls++ },
                            onEraseConfirmed = {},
                        ),
                    )
                }
            }
        }

        val titulo = "Isto apaga o que está hoje no Rango em Dia"
        awaitCondition("esperava diálogo Restaurar") {
            roots().size >= 2 && textsIn(dialogRoot()).contains(titulo)
        }

        exec.inFlight.set(true)
        assertTrue(findButtonIn(dialogRoot(), "Guardar o de hoje e trocar").isEnabled())
        assertTrue(findButtonIn(dialogRoot(), "Não apagar nada").isEnabled())
        invokeOnClickDirectly(findButtonIn(dialogRoot(), "Guardar o de hoje e trocar"))
        invokeOnClickDirectly(findButtonIn(dialogRoot(), "Não apagar nada"))
        pressTopDialogBack()
        assertEquals(0, confirmCalls)
        assertEquals(0, dismissCalls)

        exec.inFlight.set(false)
        exec.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        settle()

        assertFalse(findButtonIn(dialogRoot(), "Guardar o de hoje e trocar").isEnabled())
        assertFalse(findButtonIn(dialogRoot(), "Não apagar nada").isEnabled())
        invokeOnClickDirectly(findButtonIn(dialogRoot(), "Guardar o de hoje e trocar"))
        invokeOnClickDirectly(findButtonIn(dialogRoot(), "Não apagar nada"))
        pressTopDialogBack()
        assertEquals(0, confirmCalls)
        assertEquals(0, dismissCalls)

        exec.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()

        tocar(findButtonIn(dialogRoot(), "Não apagar nada"), "Não apagar nada")
        assertEquals(1, dismissCalls)
    }
}
