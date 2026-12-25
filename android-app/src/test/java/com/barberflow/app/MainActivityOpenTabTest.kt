package com.barberflow.app

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Looper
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
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.OrderNotice
import com.barberflow.app.messaging.OrderNoticeKind
import com.barberflow.app.messaging.PedidoVisto
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.TimeUnit

/** O toque na notificação ("Ver conversa", "Pedido novo") abre o app na aba certa, sem sobrar extra para o próximo toque. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityOpenTabTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun `the open tab intent carries the tab name, a unique data and the single top flags`() {
        val intent = MainActivity.openTabIntent(context, MainTab.PEDIDOS, Uri.parse("rangoemdia://pedido/novo%3Ao1"))
        assertEquals("PEDIDOS", intent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        assertEquals(MainActivity::class.java.name, intent.component!!.className)
        assertEquals("rangoemdia://pedido/novo%3Ao1", intent.dataString)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
    }

    @Test fun `requestedTab reads a real tab and ignores anything else`() {
        assertEquals(MainTab.CLIENTES, MainActivity.requestedTab(MainActivity.openTabIntent(context, MainTab.CLIENTES)))
        assertNull(MainActivity.requestedTab(null))
        assertNull(MainActivity.requestedTab(Intent()))
        assertNull(MainActivity.requestedTab(Intent().putExtra(MainActivity.EXTRA_OPEN_TAB, "APAGAR_TUDO")))
        assertNull(MainActivity.requestedTab(Intent().putExtra(MainActivity.EXTRA_OPEN_TAB, "clientes")))
    }

    @Test fun `launching from the notification lands on Clientes and drops the extra`() {
        val intent = MainActivity.openTabIntent(context, MainTab.CLIENTES, Uri.parse("rangoemdia://pedido-loja/x"))
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        try {
            // Aba certa E leituras chegadas: o estado vazio só aparece depois delas, e o cartão do robô sai de "Conferindo…".
            fun chegou(textos: List<String>) =
                "Nenhum cliente ainda" in textos && "Trazer dos contatos" in textos && ClientesTextos.ROBO_CONFERINDO !in textos
            val on = screenTexts(controller.get(), ::chegou)
            assertTrue("esperava a aba Clientes já carregada; tem: $on", chegou(on))
            assertFalse("o extra sai da intenção (não reabre a aba na rotação)", controller.get().intent.hasExtra(MainActivity.EXTRA_OPEN_TAB))
        } finally {
            controller.fecharSemSobra()
        }
    }

    @Test fun `opening the app or touching its screen stops the new order ring`() {
        val manager = context.getSystemService(NotificationManager::class.java)
        fun chega(id: String) = assertTrue(OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, id, 1, "Ana", 2_200L, "Centro")))
        fun toca(id: String) = shadowOf(manager).getNotification("novo:$id", OrderAlerts.NOTIFICATION_ID).flags and Notification.FLAG_INSISTENT != 0
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        chega("o1"); assertTrue(toca("o1"))
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            assertFalse(toca("o1"))
            chega("o2"); assertTrue("com o app aberto no balcão também toca", toca("o2"))
            val toque = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 1f, 1f, 0)
            controller.get().dispatchTouchEvent(toque); toque.recycle()
            assertFalse(toca("o2"))
        } finally {
            controller.fecharSemSobra()
        }
    }

    /** Tocar no aviso do pedido é ver o pedido. O lembrete vale por todos e o cancelado já não espera ninguém: esses dois não marcam. */
    @Test fun `tapping the notice of an order marks that order as seen`() {
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        fun toqueEm(tag: String) = Intent(shadowOf(requireNotNull(shadowOf(manager).getNotification(tag, OrderAlerts.NOTIFICATION_ID).contentIntent)).savedIntent)
        PedidoVisto.esquecerTudo(context)
        for (id in listOf("o1", "o2", "o3")) OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, id, 1, "Ana", 2_200L, "Centro"))
        OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CANCELLED, "o4", 1, "Ana", 2_200L, "Centro"))
        OrderAlerts(context).lembrar(3, 5)
        // Lidos antes: abrir a fila de Pedidos tira o lembrete da bandeja.
        val (lembrete, cancelado, outro) = listOf("esperando", "cancelado:o4", "novo:o2").map { toqueEm(it) }
        val controller = Robolectric.buildActivity(MainActivity::class.java, toqueEm("novo:o1")).setup()
        try {
            assertTrue("abriu o app pelo aviso", PedidoVisto.foiVisto(context, "o1"))
            controller.newIntent(lembrete); controller.newIntent(cancelado)
            assertEquals(listOf(false, false, false), listOf("o2", "o3", "o4").map { PedidoVisto.foiVisto(context, it) })
            controller.newIntent(outro)
            assertTrue("com o app já aberto", PedidoVisto.foiVisto(context, "o2")); assertFalse(PedidoVisto.foiVisto(context, "o3"))
        } finally {
            controller.fecharSemSobra()
        }
        PedidoVisto.tocouNoAviso(context, null); PedidoVisto.tocouNoAviso(context, Intent()); PedidoVisto.tocouNoAviso(context, Intent().setData(Uri.parse("mailto:a@b")))
    }

    /** O encosto que cala é o mesmo que conta como ver, e tocar no lembrete já vale por ele. */
    @Test @Config(qualifiers = "w360dp-h1400dp") fun `touching the screen or tapping the reminder sees the cards in view`() {
        // O banco aberto por outro teste não serve neste.
        AppDatabase.closeForTest(); val banco = AppDatabase.open(context)
        fun chega(id: String, numero: Int) = runBlocking { banco.orders().insertOrder(testOrderEntity(id, numero, createdAt = System.currentTimeMillis()).copy(customerNameSnapshot = "Cliente $id")) }
        fun passa(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        PedidoVisto.esquecerTudo(context); chega("e1", 1)
        val controller = Robolectric.buildActivity(MainActivity::class.java, MainActivity.openTabIntent(context, MainTab.PEDIDOS)).setup()
        try {
            controller.windowFocusChanged(true)
            assertTrue(screenTexts(controller.get()) { on -> on.any { "Cliente e1" in it } }.any { "Cliente e1" in it }); passa(4_000L)
            assertFalse(PedidoVisto.foiVisto(context, "e1"))
            val toque = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 1f, 1f, 0); controller.get().dispatchTouchEvent(toque); toque.recycle()
            assertTrue(PedidoVisto.foiVisto(context, "e1"))
            chega("e2", 2); assertTrue(screenTexts(controller.get()) { on -> on.any { "Cliente e2" in it } }.any { "Cliente e2" in it })
            controller.newIntent(MainActivity.openTabIntent(context, MainTab.PEDIDOS, Uri.parse("rangoemdia://pedido/esperando"))); passa(1_000L)
            assertFalse("ainda não deu 3 segundos", PedidoVisto.foiVisto(context, "e2")); passa(3_000L); assertTrue(PedidoVisto.foiVisto(context, "e2"))
        } finally {
            controller.fecharSemSobra()
        }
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
