package com.barberflow.app.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.OperationalApp
import com.barberflow.app.OperationalExecutionViewModel
import com.barberflow.app.activation.ActivationUiAttemptState
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.isBackBlocked
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.CopiaActions
import com.barberflow.app.screens.InstalacaoItemScreen
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.screens.isInstallItemBackBlocked
import com.barberflow.app.ui.shell.AppNavigationState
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
        ActivationUiAttemptState.resetForTest()
        fechaHarness()
        db?.close()
        db = null
    }

    private fun findBackButton(): SemanticsNode =
        allNodes().firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("Voltar")
                }
        } ?: error("nenhum botão 'Voltar' encontrado na tela")

    private fun awaitCondition(description: String, condition: () -> Boolean) {
        var tries = 0
        while (!condition() && tries++ < 120) {
            Thread.sleep(25)
            settle()
        }
        assertTrue("$description; textos: ${texts()}", condition())
    }

    @Test(timeout = 30_000)
    fun `isBackBlocked guards Instalacao COPIA FUNCIONAMENTO CLIENTES on busy and RoboGuia on roboGuiaBusy`() {
        val protectedOnHostBusy = listOf(
            Destination.Instalacao,
            Destination.InstalacaoItem(InstallItem.COPIA),
            Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO),
            Destination.InstalacaoItem(InstallItem.HORA),
            Destination.Ajuste(com.barberflow.app.ui.shell.AjusteItem.PAGAMENTO),
            Destination.Tab(MainTab.CLIENTES),
        )
        for (destination in protectedOnHostBusy) {
            assertTrue("deve bloquear $destination quando busy=true", isBackBlocked(busy = true, destination = destination))
            assertFalse("não deve bloquear $destination quando busy=false", isBackBlocked(busy = false, destination = destination))
        }

        assertFalse("RoboGuia não bloqueia só por host.busy", isBackBlocked(busy = true, destination = Destination.RoboGuia))
        assertTrue("RoboGuia bloqueia quando roboGuiaBusy=true", isBackBlocked(busy = false, destination = Destination.RoboGuia, roboGuiaBusy = true))

        val unblockedDestinations = listOf(
            Destination.InstalacaoItem(InstallItem.ATIVACAO),
            Destination.InstalacaoItem(InstallItem.ATUALIZACOES),
            Destination.InstalacaoItem(InstallItem.AJUDA),
            Destination.Bateria,
            Destination.Tab(MainTab.PEDIDOS),
            Destination.Tab(MainTab.CARDAPIO),
            Destination.Tab(MainTab.ADEGA),
        )
        for (destination in unblockedDestinations) {
            assertFalse("não deve bloquear $destination quando busy=true", isBackBlocked(busy = true, destination = destination))
            assertFalse("não deve bloquear $destination quando busy=false", isBackBlocked(busy = false, destination = destination))
        }
    }

    @Test(timeout = 30_000)
    fun `isInstallItemBackBlocked matches OperationalApp guard and honors filePickerInFlight activationInFlight and backBlocked`() {
        val guardedOnHostBusy = setOf(
            InstallItem.COPIA,
            InstallItem.FUNCIONAMENTO,
            InstallItem.HORA,
        )
        for (item in InstallItem.entries) {
            assertEquals(item in guardedOnHostBusy, isInstallItemBackBlocked(item, hostBusy = true, backBlocked = false))
            assertFalse(isInstallItemBackBlocked(item, hostBusy = false, backBlocked = false))
            assertTrue(isInstallItemBackBlocked(item, hostBusy = false, backBlocked = true))
            assertEquals(
                item == InstallItem.COPIA,
                isInstallItemBackBlocked(item, hostBusy = false, backBlocked = false, copiaFilePickerInFlight = true),
            )
            assertEquals(
                item == InstallItem.ATIVACAO,
                isInstallItemBackBlocked(item, hostBusy = false, backBlocked = false, activationInFlight = true),
            )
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

    @Test(timeout = 30_000)
    fun `operational app blocks system back and subheader back on funcionamento while busy`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
            db = it
        }
        val launched = mostrar {
            OperationalApp(
                db = database,
                initialState = AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)),
            )
        }
        awaitCondition("esperava Funcionamento carregado") {
            texts().contains("Como está o robô")
        }
        assertFalse("seta Voltar deve começar habilitada", findBackButton().config.contains(SemanticsProperties.Disabled))

        val execState = ViewModelProvider(launched)[OperationalExecutionViewModel::class.java].state
        execState.onBusyChange(true)
        settle()

        val blockedBack = findBackButton()
        assertTrue("seta Voltar deve ficar desabilitada enquanto busy", blockedBack.config.contains(SemanticsProperties.Disabled))
        blockedBack.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        settle()
        mostra("Como está o robô")
        naoMostra("Para o robô funcionar")

        launched.onBackPressedDispatcher.onBackPressed()
        settle()
        mostra("Como está o robô")
        naoMostra("Para o robô funcionar")
        assertFalse(launched.isFinishing)

        execState.onBusyChange(false)
        settle()
        assertFalse("seta Voltar deve reabilitar ao fim de busy", findBackButton().config.contains(SemanticsProperties.Disabled))

        launched.onBackPressedDispatcher.onBackPressed()
        settle()
        awaitCondition("esperava voltar para Instalação após busy terminar") {
            texts().contains("Para o robô funcionar")
        }
        assertFalse(launched.isFinishing)
    }
}
