package com.barberflow.app.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.isBackBlocked
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.CopiaActions
import com.barberflow.app.screens.InstalacaoItemScreen
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.screens.isInstallItemBackBlocked
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class InstalacaoBackGuard05100Test : ClientesHarness() {
    private var db: AppDatabase? = null

    @After
    fun tearDown() {
        fechaHarness()
        db?.close()
        db = null
    }

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    private fun findBackButton(): SemanticsNode =
        allNodes().firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("Voltar")
                }
        } ?: error("nenhum botão 'Voltar' encontrado na tela")

    @Test(timeout = 30_000)
    fun `isBackBlocked guards COPIA FUNCIONAMENTO ATIVACAO and ATUALIZACOES only while busy`() {
        val protectedDestinations = listOf(
            Destination.InstalacaoItem(InstallItem.COPIA),
            Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO),
            Destination.InstalacaoItem(InstallItem.ATIVACAO),
            Destination.InstalacaoItem(InstallItem.ATUALIZACOES),
        )
        for (destination in protectedDestinations) {
            assertTrue("deve bloquear $destination quando busy=true", isBackBlocked(busy = true, destination = destination))
            assertFalse("não deve bloquear $destination quando busy=false", isBackBlocked(busy = false, destination = destination))
        }

        val unblockedDestinations = listOf(
            Destination.InstalacaoItem(InstallItem.AJUDA),
            Destination.Instalacao,
            Destination.Bateria,
            Destination.RoboGuia,
            Destination.Tab(MainTab.PEDIDOS),
            Destination.Tab(MainTab.CLIENTES),
            Destination.Tab(MainTab.CARDAPIO),
            Destination.Tab(MainTab.ADEGA),
        )
        for (destination in unblockedDestinations) {
            assertFalse("não deve bloquear $destination quando busy=true", isBackBlocked(busy = true, destination = destination))
            assertFalse("não deve bloquear $destination quando busy=false", isBackBlocked(busy = false, destination = destination))
        }
    }

    @Test(timeout = 30_000)
    fun `isInstallItemBackBlocked matches OperationalApp guard and honors explicit backBlocked`() {
        val guarded = setOf(
            InstallItem.COPIA,
            InstallItem.FUNCIONAMENTO,
            InstallItem.ATIVACAO,
            InstallItem.ATUALIZACOES,
        )
        for (item in InstallItem.entries) {
            assertEquals(item in guarded, isInstallItemBackBlocked(item, hostBusy = true, backBlocked = false))
            assertFalse(isInstallItemBackBlocked(item, hostBusy = false, backBlocked = false))
            assertTrue(isInstallItemBackBlocked(item, hostBusy = false, backBlocked = true))
        }
    }

    @Test(timeout = 30_000)
    fun `InstalacaoItemScreen disables header back button during host busy for FUNCIONAMENTO`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also { db = it }
        val busyState = mutableStateOf(false)
        var backCalls = 0
        val emptyData = AppData(
            clients = emptyList(),
            messagingBindings = emptyList(),
            botSettings = null,
            zone = ZoneId.of("America/Sao_Paulo"),
        )
        val noOpCopia = CopiaActions(
            restoreUri = null,
            onExport = {},
            onPickBackup = {},
            onRestoreDismiss = {},
            onRestoreConfirm = {},
            onEraseConfirmed = {},
        )

        mostrar {
            InstalacaoItemScreen(
                item = InstallItem.FUNCIONAMENTO,
                db = testDb,
                data = emptyData,
                host = ScreenHost(
                    busy = busyState.value,
                    execute = {},
                    navigate = {},
                ),
                copia = noOpCopia,
                onBack = { backCalls++ },
                backBlocked = false,
            )
        }

        val initialBack = findBackButton()
        assertFalse("seta Voltar deve começar habilitada", initialBack.config.contains(SemanticsProperties.Disabled))
        initialBack.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
        assertEquals(1, backCalls)

        busyState.value = true
        settle()
        val blockedBack = findBackButton()
        assertTrue("seta Voltar deve ficar desabilitada durante host.busy em Funcionamento", blockedBack.config.contains(SemanticsProperties.Disabled))
        blockedBack.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
        assertEquals("onBack não pode disparar enquanto host.busy está ativo", 1, backCalls)

        busyState.value = false
        settle()
        val reenabledBack = findBackButton()
        assertFalse("seta Voltar deve voltar a habilitar quando host.busy termina", reenabledBack.config.contains(SemanticsProperties.Disabled))
        reenabledBack.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
        assertEquals(2, backCalls)
    }
}
