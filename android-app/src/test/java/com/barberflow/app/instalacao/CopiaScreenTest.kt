package com.barberflow.app.instalacao

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.lojapronta.TrocaDaCopia
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.CopiaActions
import com.barberflow.app.screens.InstalacaoItemScreen
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.theme.BarberTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import java.time.ZoneId

private val TROCA =
    TrocaDaCopia("18 itens, 34 clientes, 120 pedidos", "28 de dezembro", "18 itens, 31 clientes, 96 pedidos", celularVazio = false)

class CopiaPanelTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BarberTheme {
                val custom = contentProvider
                if (custom != null) {
                    custom()
                } else {
                    Column {
                        CopiaPanel(
                            busy = busyState.value,
                            actions = CopiaActions(
                                restoreUri = restoreUriState.value,
                                onExport = { exportCount++ },
                                onPickBackup = { pickCount++ },
                                onRestoreDismiss = { restoreDismissCount++ },
                                onRestoreConfirm = { restoreConfirmCount++ },
                                onEraseConfirmed = { eraseConfirmCount++ },
                                troca = trocaState.value,
                                onMandarLoja = { mandou += it },
                                chavePix = { chavePix },
                            ),
                        )
                    }
                }
            }
        }
    }

    companion object {
        var contentProvider: (@Composable () -> Unit)? = null
        val busyState = mutableStateOf(false)
        val restoreUriState = mutableStateOf<Uri?>(null)
        internal val trocaState = mutableStateOf<TrocaDaCopia?>(TROCA)
        val mandou = mutableListOf<Boolean>()
        var chavePix: String? = null
        var exportCount = 0
        var pickCount = 0
        var restoreDismissCount = 0
        var restoreConfirmCount = 0
        var eraseConfirmCount = 0

        fun reset() {
            contentProvider = null
            busyState.value = false
            restoreUriState.value = null
            trocaState.value = TROCA
            mandou.clear()
            chavePix = null
            exportCount = 0
            pickCount = 0
            restoreDismissCount = 0
            restoreConfirmCount = 0
            eraseConfirmCount = 0
        }
    }
}

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class CopiaScreenTest {
    private var controller: ActivityController<CopiaPanelTestActivity>? = null
    private var db: AppDatabase? = null

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        controller = null
        db?.close()
        db = null
        CopiaPanelTestActivity.reset()
    }

    private fun launch(): CopiaPanelTestActivity {
        val started = Robolectric.buildActivity(CopiaPanelTestActivity::class.java).setup()
        controller = started
        settle()
        return started.get()
    }

    private fun settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            flushPendingLayout()
        }
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun flushPendingLayout() {
        val activity = controller?.get() ?: return
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        windows.filter { it.isAttachedToWindow }.mapNotNull { findRoot(it) }.forEach { it.measureAndLayoutForTest() }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun findRoot(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findRoot(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    @OptIn(InternalComposeUiApi::class)
    private fun roots(activity: ComponentActivity): List<SemanticsNode> {
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.rootSemanticsNode }
    }

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    private fun findButton(activity: ComponentActivity, label: String): SemanticsNode =
        roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum botão '$label' encontrado na tela")

    private fun isDisabled(activity: ComponentActivity, label: String): Boolean =
        findButton(activity, label).config.contains(SemanticsProperties.Disabled)

    private fun allTexts(activity: ComponentActivity): List<String> =
        roots(activity).flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun click(activity: ComponentActivity, label: String) {
        val node = findButton(activity, label)
        node.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
    }

    @Test(timeout = 30_000)
    fun `voltar para uma copia mostra o que sai e o que entra e o botao cheio nao apaga nada`() {
        CopiaPanelTestActivity.reset()
        CopiaPanelTestActivity.restoreUriState.value = Uri.parse("content://barberflow/backup.json")
        CopiaPanelTestActivity.trocaState.value = null
        val activity = launch()
        assertTrue("Lendo a cópia" in allTexts(activity))
        assertFalse("sem ler a cópia não há o que trocar", "Guardar o de hoje e trocar" in allTexts(activity))

        CopiaPanelTestActivity.trocaState.value = TROCA
        settle()
        val textos = allTexts(activity)
        for (texto in listOf("Isto apaga o que está hoje no Rango em Dia", "Hoje", TROCA.hoje, "Cópia de 28 de dezembro", TROCA.copia)) {
            assertTrue("faltou '$texto'; tinha: $textos", texto in textos)
        }
        assertTrue("avisa antes de trocar que o robô para; tinha: $textos", textos.any { "O robô fica desligado até você ligar de novo." in it })
        click(activity, "Não apagar nada")
        assertEquals(1, CopiaPanelTestActivity.restoreDismissCount)
        assertEquals(0, CopiaPanelTestActivity.restoreConfirmCount)
        click(activity, "Guardar o de hoje e trocar")
        assertEquals(1, CopiaPanelTestActivity.restoreConfirmCount)

        CopiaPanelTestActivity.trocaState.value = TROCA.copy(celularVazio = true)
        settle()
        assertFalse("celular vazio não tem o que apagar", "Isto apaga o que está hoje no Rango em Dia" in allTexts(activity))
        click(activity, "Usar esta cópia")
        assertEquals(2, CopiaPanelTestActivity.restoreConfirmCount)
    }

    @Test(timeout = 30_000)
    fun `mandar a loja diz o que vai e a chave Pix nasce desligada`() {
        CopiaPanelTestActivity.reset()
        CopiaPanelTestActivity.chavePix = "Telefone (34) 90000-0000"
        val activity = launch()
        click(activity, "Mandar a loja para outra pessoa")
        val textos = allTexts(activity)
        for (texto in listOf("Cardápio e preços", "Horário, entrega e pagamento", "Endereço da casa", "WhatsApp da cozinha", "Clientes, conversas e pedidos", "Código de ativação")) {
            assertTrue("faltou '$texto'; tinha: $textos", texto in textos)
        }
        assertTrue("Não vai. Ligue só se for a chave certa da loja" in textos)
        click(activity, "Escolher para quem mandar")
        assertEquals(listOf(false), CopiaPanelTestActivity.mandou)

        click(activity, "Mandar a loja para outra pessoa")
        click(activity, "Mandar a minha chave Pix")
        assertTrue("a chave que vai aparece antes", "Vai junto: Telefone (34) 90000-0000" in allTexts(activity))
        click(activity, "Escolher para quem mandar")
        assertEquals(listOf(false, true), CopiaPanelTestActivity.mandou)

        // Sem chave cadastrada, a opção nem aparece.
        CopiaPanelTestActivity.chavePix = null
        click(activity, "Mandar a loja para outra pessoa")
        assertFalse("Mandar a minha chave Pix" in allTexts(activity))
        click(activity, "Escolher para quem mandar")
        assertEquals(listOf(false, true, false), CopiaPanelTestActivity.mandou)
    }

    @Test(timeout = 30_000)
    fun `erase card and dialog state that erased clients remain excluded and never promise to erase everything`() {
        CopiaPanelTestActivity.reset()
        val activity = launch()

        val screenCombined = allTexts(activity).joinToString("\n")
        assertTrue(screenCombined.contains("Para você, com clientes e pedidos. Escolha um lugar seguro"))
        assertTrue(screenCombined.contains("Apaga o de hoje e põe o da cópia"))
        assertTrue(screenCombined.contains("Sem clientes e sem pedidos"))
        assertTrue(
            screenCombined.contains(
                "Apaga clientes, cardápio, bairros, pedidos e configurações da casa deste aparelho. Clientes que pediram exclusão continuam excluídos. Faça uma cópia antes se precisar guardar.",
            ),
        )
        assertFalse(screenCombined.contains("Apagar todos os dados", ignoreCase = true))
        assertFalse(screenCombined.contains("agend", ignoreCase = true))

        click(activity, "Apagar dados do aparelho")
        val dialogCombined = allTexts(activity).joinToString("\n")
        assertTrue(dialogCombined.contains("Apagar dados deste aparelho?"))
        assertTrue(
            dialogCombined.contains(
                "Clientes, cardápio, bairros, pedidos e configurações da casa serão apagados deste aparelho. Clientes que pediram exclusão continuam excluídos. Faça uma cópia antes se precisar guardar.",
            ),
        )
        assertFalse(dialogCombined.contains("Apagar tudo", ignoreCase = true))
        assertFalse(dialogCombined.contains("Apagar todos os dados", ignoreCase = true))
    }

    @Test(timeout = 30_000)
    fun `restore confirmation dialog disables confirm and dismiss buttons while busy`() {
        CopiaPanelTestActivity.reset()
        CopiaPanelTestActivity.restoreUriState.value = Uri.parse("content://barberflow/backup.json")
        val activity = launch()

        assertFalse("Confirmar restaurar deve começar habilitado", isDisabled(activity, "Guardar o de hoje e trocar"))
        assertFalse("Cancelar restaurar deve começar habilitado", isDisabled(activity, "Não apagar nada"))

        CopiaPanelTestActivity.busyState.value = true
        settle()

        assertTrue("Confirmar restaurar deve ficar desabilitado enquanto busy", isDisabled(activity, "Guardar o de hoje e trocar"))
        assertTrue("Cancelar restaurar deve ficar desabilitado enquanto busy", isDisabled(activity, "Não apagar nada"))
        assertTrue("Guardar uma cópia deve ficar desabilitado enquanto busy", isDisabled(activity, "Guardar uma cópia"))
        assertTrue("Voltar para uma cópia deve ficar desabilitado enquanto busy", isDisabled(activity, "Voltar para uma cópia"))
        assertTrue("Botão Apagar dados do aparelho deve ficar desabilitado enquanto busy", isDisabled(activity, "Apagar dados do aparelho"))
    }

    @Test(timeout = 30_000)
    fun `erase confirmation dialog disables confirm and dismiss buttons while busy`() {
        CopiaPanelTestActivity.reset()
        val activity = launch()

        click(activity, "Apagar dados do aparelho")
        assertFalse("Confirmar apagar deve começar habilitado", isDisabled(activity, "Apagar dados"))
        assertFalse("Cancelar apagar deve começar habilitado", isDisabled(activity, "Cancelar"))

        CopiaPanelTestActivity.busyState.value = true
        settle()

        assertTrue("Confirmar apagar deve ficar desabilitado enquanto busy", isDisabled(activity, "Apagar dados"))
        assertTrue("Cancelar apagar deve ficar desabilitado enquanto busy", isDisabled(activity, "Cancelar"))
    }

    private fun findBackButton(activity: ComponentActivity): SemanticsNode =
        roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("Voltar")
                }
        } ?: error("nenhum botão 'Voltar' encontrado na tela")

    @Test(timeout = 30_000)
    fun `copia screen disables back arrow and ignores onBack while busy`() {
        CopiaPanelTestActivity.reset()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also { db = it }
        val emptyData = AppData(
            clients = emptyList(),
            messagingBindings = emptyList(),
            botSettings = null,
            zone = ZoneId.of("America/Sao_Paulo"),
        )
        var backCalls = 0
        CopiaPanelTestActivity.contentProvider = {
            InstalacaoItemScreen(
                item = InstallItem.COPIA,
                db = testDb,
                data = emptyData,
                host = ScreenHost(
                    busy = CopiaPanelTestActivity.busyState.value,
                    execute = {},
                    navigate = {},
                ),
                copia = CopiaActions(
                    restoreUri = null,
                    onExport = {},
                    onPickBackup = {},
                    onRestoreDismiss = {},
                    onRestoreConfirm = {},
                    onEraseConfirmed = {},
                ),
                onBack = { backCalls++ },
                backBlocked = CopiaPanelTestActivity.busyState.value,
            )
        }

        val activity = launch()
        val initialBack = findBackButton(activity)
        assertFalse("Seta Voltar deve começar habilitada", initialBack.config.contains(SemanticsProperties.Disabled))
        initialBack.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
        assertEquals(1, backCalls)

        CopiaPanelTestActivity.busyState.value = true
        settle()
        val blockedBack = findBackButton(activity)
        assertTrue("Seta Voltar deve ficar desabilitada enquanto busy", blockedBack.config.contains(SemanticsProperties.Disabled))
        blockedBack.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
        assertEquals("onBack não pode navegar enquanto busy", 1, backCalls)

        CopiaPanelTestActivity.busyState.value = false
        settle()
        val reenabledBack = findBackButton(activity)
        assertFalse("Seta Voltar deve reabilitar quando busy termina", reenabledBack.config.contains(SemanticsProperties.Disabled))
        reenabledBack.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
        assertEquals(2, backCalls)
    }
}
