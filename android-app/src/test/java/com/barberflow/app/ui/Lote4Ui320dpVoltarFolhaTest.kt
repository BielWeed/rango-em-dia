package com.barberflow.app.ui

import android.content.res.Configuration
import android.os.Build
import android.os.Looper
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.OperationalExecutionState
import com.barberflow.app.adega.ui.calcularDelayProximoMinuto
import com.barberflow.app.clientesconversas.ClienteLinha
import com.barberflow.app.clientesconversas.ClienteLinhaModelo
import com.barberflow.app.clientesconversas.ConversaEstado
import com.barberflow.app.clientesconversas.ConversaIcone
import com.barberflow.app.contatos.ContatoCelular
import com.barberflow.app.contatos.NumeroContato
import com.barberflow.app.contatos.QualNumeroSheet
import com.barberflow.app.conversas.BlockConfirmationDialog
import com.barberflow.app.restaurante.ui.ComoOClienteEscolhe
import java.io.File
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog

@OptIn(ExperimentalMaterial3Api::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class Lote4Ui320dpVoltarFolhaTest : ClientesHarness() {
    override val desabilitarAnimacoes: Boolean = false

    private fun umQuadroPorVez() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @OptIn(InternalComposeUiApi::class)
    private fun encontrarRaiz(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                encontrarRaiz(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun avancar(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        val janelas = (
            listOf(activity.window.decorView) +
                ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
            ).filter { it.isAttachedToWindow }
        janelas.mapNotNull { encontrarRaiz(it) }.forEach { it.measureAndLayoutForTest() }
    }

    private fun dialogoDaFolha(): ComponentDialog =
        ShadowDialog.getShownDialogs().lastOrNull { it.isShowing } as? ComponentDialog
            ?: error("esperava diálogo aberto")

    private fun janelaDaFolhaAberta(): Window = dialogoDaFolha().window!!

    @Test(timeout = 30_000)
    fun `AoLadoOuEmbaixo respeita minHeight e maxHeight ao empilhar embaixo`() {
        var medidoMin = -1
        var sizeMin = -1
        var lateralTopMin = -1f
        var medidoMax = -1
        var sizeMax = -1

        mostrar {
            val d = LocalDensity.current.density
            val larguraPx = (100f * d).roundToInt()
            val minPx = (64f * d).roundToInt()
            val maxCapPx = (20f * d).roundToInt()

            Layout(
                content = {
                    AoLadoOuEmbaixo(
                        principal = { Box(Modifier.size(80.dp, 14.dp)) },
                        lateral = {
                            Box(
                                Modifier
                                    .size(50.dp, 12.dp)
                                    .onGloballyPositioned { lateralTopMin = it.positionInParent().y },
                            )
                        },
                        modifier = Modifier.onSizeChanged { sizeMin = it.height },
                    )
                },
            ) { measurables, _ ->
                val p = measurables.single().measure(
                    Constraints(minWidth = larguraPx, maxWidth = larguraPx, minHeight = minPx, maxHeight = Constraints.Infinity),
                )
                medidoMin = p.measuredHeight
                layout(p.width, p.height) { p.placeRelative(0, 0) }
            }

            Layout(
                content = {
                    AoLadoOuEmbaixo(
                        principal = { Box(Modifier.size(80.dp, 24.dp)) },
                        lateral = { Box(Modifier.size(50.dp, 24.dp)) },
                        modifier = Modifier.onSizeChanged { sizeMax = it.height },
                    )
                },
            ) { measurables, _ ->
                val p = measurables.single().measure(
                    Constraints(minWidth = larguraPx, maxWidth = larguraPx, minHeight = 0, maxHeight = maxCapPx),
                )
                medidoMax = p.measuredHeight
                layout(p.width, p.height) { p.placeRelative(0, 0) }
            }
        }

        val minPx = (64f * density).roundToInt()
        val maxCapPx = (20f * density).roundToInt()
        assertTrue("minHeight deve ser respeitado: medido=$medidoMin size=$sizeMin", medidoMin >= minPx && sizeMin >= minPx)
        assertTrue("lateral deve empilhar abaixo do principal", lateralTopMin >= (14f * density) - 1f)
        assertTrue("maxHeight deve limitar altura: medido=$medidoMax size=$sizeMax", medidoMax <= maxCapPx && sizeMax <= maxCapPx)
    }

    @Test(timeout = 30_000)
    fun `ClienteLinha Selo exibe 2 conversas neste cliente sem truncar em 320dp 2x`() {
        val linha = ClienteLinhaModelo(
            chave = "c:marcos",
            clientId = "c1",
            conversationIds = listOf("w1", "w2"),
            nome = "Marcos Silva",
            naoECliente = false,
            bloqueado = false,
            marcador = false,
            estado = ConversaEstado.DuasConversas,
            iniciais = "MS",
            segundaLinha = "2 conversas neste cliente",
            icone = ConversaIcone.BALOES,
            terceiraLinha = "Resolva em Corrigir",
            data = "Ontem",
            dataDeHoje = false,
        )
        mostrar(fontScale = 2f) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                ClienteLinha(linha = linha, onClick = {})
            }
        }

        val selo = allUnmergedNodes().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == "2 conversas neste cliente"
        } ?: error("Selo ausente; textos=${texts()}")
        val results = mutableListOf<TextLayoutResult>()
        val ok = selo.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results) == true
        assertTrue("GetTextLayoutResult deve existir no Selo", ok && results.isNotEmpty())
        val layout = results.first()
        for (i in 0 until layout.lineCount) {
            assertFalse("linha $i do Selo nao pode truncar com ellipsis em 320dp 2x", layout.isLineEllipsized(i))
        }
        assertFalse("Selo nao pode estourar largura", layout.didOverflowWidth)
        assertFalse("Selo nao pode estourar altura", layout.didOverflowHeight)
    }

    @Test(timeout = 30_000)
    @Config(sdk = [34], qualifiers = "w360dp-h800dp-night-xhdpi")
    fun `ModalBottomSheet com topoLivreDaFolha mantem barras claras em tema escuro e todas de src_main usam`() {
        mostrar {
            ModalBottomSheet(
                onDismissRequest = {},
                modifier = Modifier.topoLivreDaFolha(),
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                Column(Modifier.fillMaxWidth().padding(24.dp)) {
                    Text("FolhaClara")
                }
            }
        }

        assertEquals(
            Configuration.UI_MODE_NIGHT_YES,
            activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK,
        )
        val janela = janelaDaFolhaAberta()
        val controle = WindowCompat.getInsetsController(janela, janela.decorView)
        assertTrue("barra de navegacao deve ficar clara", controle.isAppearanceLightNavigationBars)
        assertTrue("barra de status deve ficar clara", controle.isAppearanceLightStatusBars)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            assertFalse(janela.isNavigationBarContrastEnforced)
        }

        // Contrato estatico: todo ModalBottomSheet em src/main usa topoLivreDaFolha().
        val mainDir = listOf(File("src/main/java"), File("android-app/src/main/java")).first { it.isDirectory }
        val violations = mutableListOf<String>()
        mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val content = file.readText()
                var idx = 0
                while (true) {
                    val found = content.indexOf("ModalBottomSheet(", idx)
                    if (found < 0) break
                    val window = content.substring(found, minOf(content.length, found + 450))
                    if (!window.contains("topoLivreDaFolha()")) {
                        violations += "${file.name}:$found"
                    }
                    idx = found + "ModalBottomSheet(".length
                }
            }
        assertTrue("ModalBottomSheet sem topoLivreDaFolha(): $violations", violations.isEmpty())
    }

    @Test(timeout = 30_000)
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-night-xhdpi")
    fun `QualNumeroSheet em tema escuro mantem barras claras no SDK 35 e apos rotacao`() {
        mostrar {
            QualNumeroSheet(
                contato = ContatoCelular(
                    contactId = 1L,
                    chave = "k-1",
                    nome = "Maria",
                    numeros = listOf(
                        NumeroContato("(34) 99123-4567", null, Phone.TYPE_MOBILE, null),
                        NumeroContato("(34) 99123-4568", null, Phone.TYPE_WORK_MOBILE, null),
                    ),
                ),
                onUsar = {},
                onCancelar = {},
            )
        }

        val controleAntes = WindowCompat.getInsetsController(janelaDaFolhaAberta(), janelaDaFolhaAberta().decorView)
        assertTrue(controleAntes.isAppearanceLightNavigationBars)
        assertTrue(controleAntes.isAppearanceLightStatusBars)
        recriar()
        val controleDepois = WindowCompat.getInsetsController(janelaDaFolhaAberta(), janelaDaFolhaAberta().decorView)
        assertTrue(controleDepois.isAppearanceLightNavigationBars)
        assertTrue(controleDepois.isAppearanceLightStatusBars)
    }

    @Test(timeout = 30_000)
    @Config(sdk = [34], qualifiers = "w360dp-h900dp")
    fun `podeFecharAoVivo fecha corrida de 1 quadro entre hide e salvar e reabre com executionState busy`() {
        var fechou = 0
        val executionState = OperationalExecutionState()
        lateinit var sheetStateRef: SheetState

        mostrar {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val fechamento = rememberFechamentoDaFolha(
                sheetState = sheetState,
                podeFechar = true,
                onFechar = { fechou++ },
                podeFecharAoVivo = { !executionState.busy },
            )
            sheetStateRef = sheetState
            CompositionLocalProvider(LocalOperationalExecutionState provides executionState) {
                ModalBottomSheet(
                    onDismissRequest = fechamento.aoDispensar,
                    modifier = Modifier.topoLivreDaFolha(),
                    sheetState = sheetState,
                    properties = FolhaSemVoltarProprio,
                ) {
                    VoltarDaFolha(fechamento)
                    Column(Modifier.fillMaxWidth().padding(24.dp)) {
                        Text("Folha corrida")
                        Spacer(Modifier.height(120.dp))
                    }
                }
            }
        }

        repeat(5) { settle() }
        mostra("Folha corrida")
        assertTrue(sheetStateRef.isVisible)

        val sheetDialog = dialogoDaFolha()
        umQuadroPorVez()
        try {
            sheetDialog.onBackPressedDispatcher.onBackPressed()
            repeat(2) { avancar(20) }
            assertTrue(
                "esperava hide() em andamento; target=${sheetStateRef.targetValue}, visible=${sheetStateRef.isVisible}",
                sheetStateRef.targetValue == SheetValue.Hidden && sheetStateRef.isVisible,
            )

            // executionState.busy liga antes de SideEffect recompor podeFecharAgora.
            executionState.onBusyChange(true)
            Snapshot.sendApplyNotifications()
            repeat(12) { settle() }

            assertEquals("podeFecharAoVivo deve impedir fechamento durante hide()", 0, fechou)
            assertTrue("folha deve reabrir e permanecer visivel", sheetStateRef.isVisible)
            assertTrue(sheetStateRef.targetValue != SheetValue.Hidden)

            executionState.onBusyChange(false)
            Snapshot.sendApplyNotifications()
            settle()
            sheetDialog.onBackPressedDispatcher.onBackPressed()
            repeat(12) { settle() }
            assertEquals("apos terminar gravacao, voltar deve fechar", 1, fechou)
        } finally {
            ShadowChoreographer.setPaused(false)
        }
    }

    @Test(timeout = 30_000)
    fun `tryAcquireTapWindow e calcularDelayProximoMinuto respeitam limites`() {
        val guard = AtomicLong(-1L)
        assertTrue("primeiro toque em 0L deve passar", tryAcquireTapWindow(guard, 0L))
        assertFalse("toque antes de 800ms deve bloquear", tryAcquireTapWindow(guard, DOUBLE_TAP_GUARD_MS - 1L))
        assertTrue("toque em 800ms deve passar", tryAcquireTapWindow(guard, DOUBLE_TAP_GUARD_MS))

        assertEquals(60_000L, calcularDelayProximoMinuto(0L))
        assertEquals(45_000L, calcularDelayProximoMinuto(15_000L))
        assertEquals(1L, calcularDelayProximoMinuto(59_999L))
        assertEquals(60_000L, calcularDelayProximoMinuto(60_000L))
        assertEquals(15_000L, calcularDelayProximoMinuto(-15_000L))
    }

    @Test(timeout = 30_000)
    fun `BlockConfirmationDialog rola e trava quando ocupado em 320dp 2x`() {
        var busy by mutableStateOf(true)
        var confirmed = 0
        var dismissed = 0

        mostrar(fontScale = 2f) {
            BlockConfirmationDialog(
                name = "Marcos Silva de Albuquerque",
                busy = busy,
                onConfirm = { confirmed++ },
                onDismiss = { dismissed++ },
            )
        }

        val dialogBlock = dialogoDaFolha()
        val blockBtn = clickableWithText("Bloquear")
        val cancelBtn = clickableWithText("Cancelar")
        assertFalse("Bloquear deve estar desabilitado enquanto busy", blockBtn.isEnabled())
        assertFalse("Cancelar deve estar desabilitado enquanto busy", cancelBtn.isEnabled())
        assertTrue("Bloquear >= 48dp", blockBtn.heightDp() >= 47.5f)
        assertTrue("Cancelar >= 48dp", cancelBtn.heightDp() >= 47.5f)

        dialogBlock.onBackPressedDispatcher.onBackPressed()
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, -10f, -10f, 0)
        val up = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_UP, -10f, -10f, 0)
        try {
            dialogBlock.onTouchEvent(down)
            dialogBlock.onTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        settle()
        assertEquals("nao pode fechar por fora/voltar enquanto busy", 0, dismissed)

        busy = false
        Snapshot.sendApplyNotifications()
        settle()
        assertTrue(clickableWithText("Bloquear").isEnabled())
        clicar("Cancelar")
        assertEquals(1, dismissed)
    }

    @Test(timeout = 30_000)
    fun `ComoOClienteEscolhe rola e trava quando ocupado em 320dp 2x`() {
        var ocupado by mutableStateOf(true)
        var escolheu = 0
        var fechou = 0
        mostrar(fontScale = 2f) {
            ComoOClienteEscolhe(
                umPorVez = true,
                ocupado = ocupado,
                onEscolher = { escolheu++ },
                onFechar = { fechou++ },
            )
        }
        val dialogEscolha = dialogoDaFolha()
        val voltarBtn = clickableWithText("Voltar")
        assertFalse("Voltar deve estar desabilitado enquanto ocupado", voltarBtn.isEnabled())
        assertTrue("Voltar >= 48dp", voltarBtn.heightDp() >= 47.5f)
        dialogEscolha.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals("nao pode fechar enquanto ocupado", 0, fechou)
        assertEquals("nao pode escolher enquanto ocupado", 0, escolheu)

        ocupado = false
        Snapshot.sendApplyNotifications()
        settle()
        assertTrue(clickableWithText("Voltar").isEnabled())
        clicar("Voltar")
        assertEquals(1, fechou)
    }
}
