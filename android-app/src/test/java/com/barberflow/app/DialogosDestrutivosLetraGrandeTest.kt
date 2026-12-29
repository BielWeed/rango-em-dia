package com.barberflow.app

import android.content.Context
import android.net.Uri
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BancoDanificado
import com.barberflow.app.data.DanoNoBanco
import com.barberflow.app.instalacao.CopiaPanel
import com.barberflow.app.screens.CopiaActions
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Item 5 em tela estreita com letra 2x (`w320dp-h640dp`, `GraphicsMode.NATIVE`):
 * os três diálogos destrutivos ("Restaurar substitui...", "Apagar dados deste aparelho?" e "Começar do zero?")
 * rolam inteiros (título + aviso + botões), mantêm os avisos inteiros, empilham botões com >= 48 dp na largura toda,
 * travam botões e fechamento externo enquanto `busy` e preservam todas as ações.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class DialogosDestrutivosLetraGrandeTest : ClientesHarness() {
    private var db: AppDatabase? = null

    @Before
    fun limparAntes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        EstadoSaidaDoDano.limpar()
        BancoDanificado.resetForTest()
        context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun limparDepois() {
        EstadoSaidaDoDano.limpar()
        BancoDanificado.resetForTest()
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("banco_danificado", Context.MODE_PRIVATE).edit().clear().commit()
        db?.close()
        db = null
    }

    @OptIn(InternalComposeUiApi::class)
    private fun acharRoot(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) acharRoot(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun dialogoAberto(): ComponentDialog =
        ShadowDialog.getShownDialogs().lastOrNull { it.isShowing } as? ComponentDialog
            ?: error("esperava diálogo aberto")

    private fun raizDoDialogo(): SemanticsNode {
        assertTrue("esperava janela de diálogo aberta; raízes=${roots().size}", roots().size >= 2)
        return roots().last()
    }

    @OptIn(InternalComposeUiApi::class)
    private fun unmergedDoDialogo(): SemanticsNode {
        val decor = dialogoAberto().window?.decorView ?: error("diálogo sem decorView")
        return requireNotNull(acharRoot(decor)?.semanticsOwner?.unmergedRootSemanticsNode) { "Compose do diálogo não montou" }
    }

    private fun textoNoDialogo(esperado: String): SemanticsNode =
        unmergedDoDialogo().walk().firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == esperado
        } ?: error("texto '$esperado' ausente no diálogo; textos=${texts()}")

    private fun botaoNoDialogo(rotulo: String): SemanticsNode =
        raizDoDialogo().walk().firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("botão '$rotulo' ausente no diálogo; textos=${texts()}")

    private fun rolavelDoDialogo(): SemanticsNode =
        raizDoDialogo().walk().firstOrNull {
            it.config.contains(SemanticsActions.ScrollBy) &&
                it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
        } ?: error("esperava que o diálogo inteiro fosse rolável")

    private fun rolarDialogo(paraBaixo: Boolean) {
        var tentativas = 0
        while (tentativas++ < 30) {
            val rolavel = rolavelDoDialogo()
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            val passo = if (paraBaixo) minOf(240f, eixo.maxValue() - eixo.value()) else -minOf(240f, eixo.value())
            if (kotlin.math.abs(passo) <= 1f) break
            val moveu = rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, passo) == true
            if (!moveu) break
            repeat(3) { settle() }
        }
    }

    private fun rolarTelaAteBotao(rotulo: String) {
        var tentativas = 0
        while (tentativas++ < 30) {
            val raiz = roots().first()
            val botao = raiz.walk().firstOrNull { no ->
                no.config.contains(SemanticsActions.OnClick) &&
                    no.walk().any { f -> f.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
            }
            if (botao != null) {
                val b = botao.boundsInRoot
                if (b.height > 0f && b.height >= botao.size.height - 1f && b.bottom <= raiz.boundsInRoot.bottom + 0.5f) return
            }
            val rolavel = raiz.walk().firstOrNull {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            } ?: break
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            val restante = eixo.maxValue() - eixo.value()
            if (restante <= 1f) break
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, minOf(220f, restante))
            repeat(3) { settle() }
        }
    }

    private fun confereDialogoInteiroRolavel(
        titulo: String,
        aviso: String,
        rotuloConfirmar: String,
        rotuloCancelar: String,
    ) {
        val rolavel = rolavelDoDialogo()
        val textosNoRolavel = rolavel.walk().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }.toSet()
        assertTrue("o título precisa rolar junto com o diálogo", titulo in textosNoRolavel)
        assertTrue("o aviso precisa estar dentro do diálogo rolável", aviso in textosNoRolavel)
        assertTrue("o botão '$rotuloConfirmar' precisa estar dentro do diálogo rolável", rotuloConfirmar in textosNoRolavel)
        assertTrue("o botão '$rotuloCancelar' precisa estar dentro do diálogo rolável", rotuloCancelar in textosNoRolavel)

        rolarDialogo(paraBaixo = false)
        val noTitulo = textoNoDialogo(titulo)
        val noAviso = textoNoDialogo(aviso)
        confereInteiro(noTitulo, "título '$titulo'")
        confereInteiro(noAviso, "aviso de '$titulo'")

        rolarDialogo(paraBaixo = true)
        val raiz = raizDoDialogo().boundsInRoot
        val larguraUtilDp = rolavelDoDialogo().size.width / density - 40f
        val confirmar = botaoNoDialogo(rotuloConfirmar)
        val cancelar = botaoNoDialogo(rotuloCancelar)

        for ((nome, botao) in listOf(rotuloConfirmar to confirmar, rotuloCancelar to cancelar)) {
            val b = botao.boundsInRoot
            assertTrue("$nome precisa ficar dentro da janela do diálogo ($raiz); bounds=$b", b.width > 0f && b.height > 0f && b.left >= raiz.left - 0.5f && b.right <= raiz.right + 0.5f && b.top >= raiz.top - 0.5f && b.bottom <= raiz.bottom + 0.5f)
            assertTrue("$nome não pode ser cortado: visível=${b.width}x${b.height}, medido=${botao.size.width}x${botao.size.height}", b.width >= botao.size.width - 1f && b.height >= botao.size.height - 1f)
            assertTrue("$nome precisa ter >= 48 dp de altura; veio ${botao.heightDp()} dp", botao.heightDp() >= 47.5f)
            assertEquals("$nome precisa ocupar a largura útil do diálogo", larguraUtilDp, botao.widthDp(), 2f)
            confereInteiro(textoNoDialogo(nome), "rótulo '$nome'")
        }
        assertEquals("botões empilhados têm a mesma largura", confirmar.size.width.toFloat(), cancelar.size.width.toFloat(), 2f)
        assertTrue(
            "botões precisam ficar empilhados ($rotuloCancelar abaixo de $rotuloConfirmar): confirmar=${confirmar.boundsInRoot}, cancelar=${cancelar.boundsInRoot}",
            cancelar.boundsInRoot.top >= confirmar.boundsInRoot.bottom - 1f,
        )
    }

    private fun tentarFecharPorForaEVoltar(dialogo: ComponentDialog) {
        dialogo.onBackPressedDispatcher.onBackPressed()
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, -10f, -10f, 0)
        val up = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_UP, -10f, -10f, 0)
        try {
            dialogo.onTouchEvent(down)
            dialogo.onTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        settle()
    }

    @Test
    fun `item 5 restore dialog in CopiaPanel scrolls whole dialog, stacks buttons, locks when busy and keeps actions`() {
        var busy by mutableStateOf(false)
        val restoreUri = Uri.parse("content://barberflow/backup.json")
        var dismissCount = 0
        var confirmCount = 0

        mostrar(fontScale = 2f) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                CopiaPanel(
                    busy = busy,
                    actions = CopiaActions(
                        restoreUri = restoreUri,
                        onExport = {},
                        onPickBackup = {},
                        onRestoreDismiss = { dismissCount++ },
                        onRestoreConfirm = { confirmCount++ },
                        onEraseConfirmed = {},
                    ),
                )
            }
        }

        val aviso = "Os clientes, o cardápio, os bairros, os pedidos e as configurações da casa deste celular serão substituídos pelo arquivo escolhido: o que não estiver nele será apagado. As conversas em andamento serão limpas, e clientes que pediram exclusão continuam excluídos. O jeito de falar do robô e o pagamento vêm da cópia, e o robô fica desligado: para voltar a responder, passe de novo por “Ligar o robô”. O arquivo deve ser uma cópia do Rango em Dia de até 25 MB."
        confereDialogoInteiroRolavel(
            titulo = "Restaurar substitui os dados atuais da casa. Continuar?",
            aviso = aviso,
            rotuloConfirmar = "Restaurar",
            rotuloCancelar = "Cancelar",
        )

        // Enquanto busy: botões desligados e não fecha por fora nem pelo Voltar.
        busy = true
        Snapshot.sendApplyNotifications()
        settle()
        assertFalse("Restaurar deve desligar enquanto busy", botaoNoDialogo("Restaurar").isEnabled())
        assertFalse("Cancelar deve desligar enquanto busy", botaoNoDialogo("Cancelar").isEnabled())
        val dlgBusy = dialogoAberto()
        tentarFecharPorForaEVoltar(dlgBusy)
        assertTrue("diálogo não pode fechar enquanto busy", dlgBusy.isShowing)
        assertEquals(0, dismissCount)

        // Liberado: cancelar e confirmar chamam as mesmas ações.
        busy = false
        Snapshot.sendApplyNotifications()
        settle()
        clicar("Cancelar")
        assertEquals(1, dismissCount)
        assertEquals(0, confirmCount)
        clicar("Restaurar")
        assertEquals(1, confirmCount)
    }

    @Test
    fun `item 5 erase dialog in CopiaPanel scrolls whole dialog, stacks buttons, locks when busy and keeps actions`() {
        var busy by mutableStateOf(false)
        var eraseCount = 0

        mostrar(fontScale = 2f) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                CopiaPanel(
                    busy = busy,
                    actions = CopiaActions(
                        restoreUri = null,
                        onExport = {},
                        onPickBackup = {},
                        onRestoreDismiss = {},
                        onRestoreConfirm = {},
                        onEraseConfirmed = { eraseCount++ },
                    ),
                )
            }
        }

        rolarTelaAteBotao("Apagar dados do aparelho")
        clicar("Apagar dados do aparelho")

        val aviso = "Clientes, cardápio, bairros, pedidos e configurações da casa serão apagados deste aparelho. Clientes que pediram exclusão continuam excluídos. Faça uma cópia antes se precisar guardar."
        confereDialogoInteiroRolavel(
            titulo = "Apagar dados deste aparelho?",
            aviso = aviso,
            rotuloConfirmar = "Apagar dados",
            rotuloCancelar = "Cancelar",
        )

        // Enquanto busy: botões desligados e não fecha por fora nem pelo Voltar.
        busy = true
        Snapshot.sendApplyNotifications()
        settle()
        assertFalse("Apagar dados deve desligar enquanto busy", botaoNoDialogo("Apagar dados").isEnabled())
        assertFalse("Cancelar deve desligar enquanto busy", botaoNoDialogo("Cancelar").isEnabled())
        val dlgBusy = dialogoAberto()
        tentarFecharPorForaEVoltar(dlgBusy)
        assertTrue("diálogo de apagar não pode fechar enquanto busy", dlgBusy.isShowing)
        assertEquals(0, eraseCount)

        // Liberado: Cancelar fecha sem apagar; Apagar dados confirma.
        busy = false
        Snapshot.sendApplyNotifications()
        settle()
        clicar("Cancelar")
        assertEquals("Cancelar fecha o diálogo", 1, roots().size)
        assertEquals(0, eraseCount)

        clicar("Apagar dados do aparelho")
        rolarDialogo(paraBaixo = true)
        clicar("Apagar dados")
        assertEquals("Apagar dados fecha o diálogo", 1, roots().size)
        assertEquals(1, eraseCount)
    }

    @Test
    fun `item 5 start from scratch dialog in DadosDanificadosTela scrolls whole dialog, stacks buttons and keeps actions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also { db = it }
        testDb.openHelper.writableDatabase
        val dano = DanoNoBanco(hora = 1_000L, arquivo = "rango.danificado-1", guardado = true)
        context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE)
            .edit()
            .putLong("hora", dano.hora)
            .putString("arquivo", dano.arquivo)
            .putBoolean("guardado", dano.guardado)
            .commit()
        var zerarCount = 0

        mostrar(fontScale = 2f) {
            DadosDanificadosTela(
                db = testDb,
                dano = dano,
                restaurar = { _, _ -> RestoreCompletion.COMPLETE },
                zerar = {
                    zerarCount++
                    RestoreCompletion.COMPLETE
                },
            )
        }

        rolarTelaAteBotao("Começar do zero")
        clicar("Começar do zero")

        val aviso = "Os pedidos, o cardápio, os clientes, as configurações da casa e os contatos bloqueados começam vazios. O arquivo danificado continua guardado por até 30 dias."
        confereDialogoInteiroRolavel(
            titulo = "Começar do zero?",
            aviso = aviso,
            rotuloConfirmar = "Sim, começar do zero",
            rotuloCancelar = "Voltar",
        )

        // Voltar fecha sem zerar.
        clicar("Voltar")
        assertEquals("Voltar fecha o diálogo", 1, roots().size)
        assertEquals(0, zerarCount)

        // Confirmar dispara zerar.
        clicar("Começar do zero")
        rolarDialogo(paraBaixo = true)
        clicar("Sim, começar do zero")
        var tentativas = 0
        while (zerarCount == 0 && tentativas++ < 80) {
            Thread.sleep(25)
            settle()
        }
        assertEquals(1, zerarCount)
    }
}
