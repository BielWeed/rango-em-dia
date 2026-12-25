package com.barberflow.app

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.OrderNotice
import com.barberflow.app.messaging.OrderNoticeKind
import com.barberflow.app.messaging.PedidoEsperando
import com.barberflow.app.messaging.PedidoVisto
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.shell.MainTab
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** A tela Pedidos aberta no balcão: quem encosta para parar o barulho só para o barulho; quem encosta com tudo calado viu o que estava à vista. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class EncostoNoBalcaoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** A tela Pedidos do aplicativo de verdade, com o dedo chegando por onde chega no celular. */
    private inner class Balcao(private val controle: ActivityController<MainActivity>, private val banco: AppDatabase) {
        fun chega(id: String, tocando: Boolean = false, espera: Boolean = true) {
            runBlocking { banco.orders().insertOrder(testOrderEntity(id, 1 + id.hashCode() % 90, createdAt = System.currentTimeMillis()).copy(customerNameSnapshot = "Cliente $id")) }
            if (tocando) assertTrue(OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, id, 1, "Cliente $id", 2_200L, "Centro")))
            if (espera) aparece("Cliente $id")
        }
        fun aparece(texto: String) = screenTexts(controle.get()) { on -> on.any { texto in it } }.let { on -> assertTrue("$texto; tem: $on", on.any { texto in it }) }
        fun passa(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        fun encosta(x: Float = 1f, y: Float = 1f) {
            for (gesto in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val agora = SystemClock.uptimeMillis(); val toque = MotionEvent.obtain(agora, agora, gesto, x, y, 0); controle.get().dispatchTouchEvent(toque); toque.recycle()
            }
        }
        @OptIn(InternalComposeUiApi::class)
        fun tocaNoCartao(texto: String) {
            fun walk(no: SemanticsNode): Sequence<SemanticsNode> = sequence { yield(no); no.children.forEach { yieldAll(walk(it)) } }
            val no = walk(requireNotNull(findRoot(controle.get().window.decorView)).semanticsOwner.rootSemanticsNode).first { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto } }
            no.boundsInWindow.center.let { encosta(it.x, it.y) }
        }
        fun lembreteAos(minutos: Long) = runBlocking { PedidoEsperando.conferir(context, banco) { System.currentTimeMillis() + minutos * 60_000L } }
        /** Com o app já aberto, o Android pausa a tela, entrega o toque e volta. */
        fun tocaNoLembrete() { controle.pause(); controle.newIntent(MainActivity.openTabIntent(context, MainTab.PEDIDOS, Uri.parse("rangoemdia://pedido/esperando"))); controle.resume() }
        fun tocando() = context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.notification.flags and Notification.FLAG_INSISTENT != 0 }
        fun vistos() = listOf("e1", "e2", "e3").filter { PedidoVisto.foiVisto(context, it) }
    }

    private fun noBalcao(faz: Balcao.() -> Unit) {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // O banco aberto por outro teste não serve neste.
        AppDatabase.closeForTest(); val banco = AppDatabase.open(context); PedidoVisto.esquecerTudo(context)
        val controle = Robolectric.buildActivity(MainActivity::class.java, MainActivity.openTabIntent(context, MainTab.PEDIDOS)).setup()
        try {
            controle.windowFocusChanged(true); Balcao(controle, banco).faz()
        } finally {
            controle.fecharSemSobra()
        }
    }

    /** Com nada tocando, encostar conta como ver o que está à vista, e tocar no lembrete já vale por encostar. */
    @Test fun `touching the quiet screen or tapping the reminder sees the cards in view`() = noBalcao {
        chega("e1"); passa(4_000L); assertEquals(emptyList<String>(), vistos())
        encosta(); assertEquals(listOf("e1"), vistos())
        chega("e2"); tocaNoLembrete(); passa(1_000L); assertEquals("ainda não deu 3 segundos", listOf("e1"), vistos())
        passa(3_000L); assertEquals(listOf("e1", "e2"), vistos())
    }

    /** Quem atravessou a cozinha para parar o barulho não leu nada: nem o que tocava, nem o que já estava ali. */
    @Test fun `the touch that stops a ring sees no order and starts the count again`() = noBalcao {
        chega("e1"); passa(60_000L); chega("e2", tocando = true); passa(10_000L)
        encosta(); assertFalse(tocando()); assertEquals("só calou", emptyList<String>(), vistos())
        lembreteAos(5); assertTrue("o dos 5 minutos toca pelos dois", tocando()); OrderAlerts(context).tirarLembrete()
        passa(1_000L); encosta(); assertEquals("encostou de novo depressa", emptyList<String>(), vistos())
        passa(60_000L); assertEquals("ficar à vista não basta", emptyList<String>(), vistos())
        chega("e3", tocando = true); passa(5_000L); encosta(); passa(1_000L); encosta(); passa(3_000L); encosta()
        assertEquals("aos 4 segundos, sim", listOf("e1", "e2", "e3"), vistos())
    }

    @Test fun `the touch that stops the reminder sees no order`() = noBalcao {
        chega("e1"); passa(60_000L); assertTrue(OrderAlerts(context).lembrar(1, 5)); assertTrue(tocando())
        encosta(); assertFalse(tocando()); assertEquals(emptyList<String>(), vistos())
        lembreteAos(15); assertTrue("e o dos 15 vem", tocando())
    }

    /** Abrir a folha é ver aquele pedido, mesmo no toque que calou o som. */
    @Test fun `opening the ringing order with the first touch sees only that order`() = noBalcao {
        chega("e1"); passa(60_000L); chega("e2", tocando = true); passa(10_000L)
        tocaNoCartao("Cliente e2"); passa(1_000L)
        assertFalse(tocando()); assertEquals(listOf("e2"), vistos())
    }

    /** Tocou no lembrete, e antes dos 3 segundos outro pedido chegou tocando: quem encosta para calar já não está lendo. */
    @Test fun `a ring stopped while the reminder waits cancels the wait`() = noBalcao {
        chega("e1"); tocaNoLembrete(); passa(500L)
        // Sem esperar o cartão: cada volta da espera anda o relógio, e num computador lento os 3 segundos venceriam antes do encosto.
        chega("e2", tocando = true, espera = false); encosta(); passa(20_000L); assertEquals(emptyList<String>(), vistos())
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun screenTexts(activity: MainActivity, ate: (List<String>) -> Boolean): List<String> {
        fun walk(node: SemanticsNode): Sequence<SemanticsNode> = sequence { yield(node); node.children.forEach { yieldAll(walk(it)) } }
        // As leituras (Room e Dispatchers.IO) rodam em linhas de verdade, que o relógio virtual não espera: num computador
        // carregado cinco voltas seguidas acabavam antes delas. Espera em tempo real, com prazo.
        val prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            findRoot(activity.window.decorView)?.measureAndLayoutForTest()
            val root = findRoot(activity.window.decorView)?.semanticsOwner?.rootSemanticsNode ?: error("Compose não montou")
            val textos = walk(root).flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }.toList()
            if (ate(textos) || System.nanoTime() > prazo) return textos
            Thread.sleep(25)
        }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun findRoot(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findRoot(view.getChildAt(i))?.let { return it }
        return null
    }
}
