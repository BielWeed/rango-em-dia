package com.barberflow.app.messaging

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.AppStartup
import com.barberflow.app.MainActivity
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.update.UpdateRuntime
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Prova de ponta a ponta que o toque nos avisos [RobotAlertKind.DESCONECTADO] e [RobotAlertKind.PERMISSAO]
 * abre a [MainActivity] direto na tela `RoboGuiaScreen`, em abertura fria, rotação, e com o app já aberto
 * (tanto na aba Pedidos quanto em Clientes).
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class RobotAlertNavigationTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val notifications: NotificationManager get() = context.getSystemService(NotificationManager::class.java)

    private val originalRebinder = AppStartup.listenerRebinder
    private val originalLicense = robotLicenseProvider
    private val originalKeepAliveEnabled = KeepAlive.enabled
    private val originalKeepAliveStarter = KeepAlive.starter

    private var controller: ActivityController<MainActivity>? = null

    @Before
    fun setUp() {
        UpdateRuntime.resetForTest()
        ActivationRuntime.resetForTest()
        KeepAlive.resetPendingForTest()

        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        notifications.cancelAll()
        notifications.deleteNotificationChannel(RobotAlerts.CHANNEL_PARADO)
        notifications.deleteNotificationChannel(RobotAlerts.CHANNEL_PAUSA)

        AppStartup.listenerRebinder = { }
        KeepAlive.enabled = { false }
        KeepAlive.starter = { _, _ -> }
        robotLicenseProvider = { false }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(true)
    }

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        controller = null
        UpdateRuntime.resetForTest()
        ActivationRuntime.resetForTest()
        KeepAlive.resetPendingForTest()
        RobotWatchdog.cancel(context)

        AppStartup.listenerRebinder = originalRebinder
        robotLicenseProvider = originalLicense
        KeepAlive.enabled = originalKeepAliveEnabled
        KeepAlive.starter = originalKeepAliveStarter

        notifications.cancelAll()
        notifications.deleteNotificationChannel(RobotAlerts.CHANNEL_PARADO)
        notifications.deleteNotificationChannel(RobotAlerts.CHANNEL_PAUSA)
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test(timeout = 30_000)
    fun `tapping DESCONECTADO or PERMISSAO alert cold-starts MainActivity straight on RoboGuia without re-triggering on rotation`() {
        MessagingSettings(context).apply {
            operationalEnabled = true
            paused = false
        }

        // 1) Aviso DESCONECTADO em abertura fria: abre RoboGuia e consome o extra.
        assertTrue(RobotAlerts(context).raise(RobotAlertKind.DESCONECTADO))
        val postedDisconnected = requireNotNull(shadowOf(notifications).getNotification(RobotAlerts.NOTIFICATION_ID))
        val tapDisconnected = Intent(shadowOf(requireNotNull(postedDisconnected.contentIntent)).savedIntent)

        val cold = Robolectric.buildActivity(MainActivity::class.java, tapDisconnected).setup()
        controller = cold
        val coldActivity = cold.get()

        shows(coldActivity, "Ligar o robô do WhatsApp", "3 passos rápidos. Leva 1 minuto.")
        assertFalse("extra de RoboGuia deve ser consumido após abrir a tela", MainActivity.wantsOpenRoboGuia(coldActivity.intent))

        // Voltando para Instalação e girando a tela, não pode pular de volta para RoboGuia.
        coldActivity.onBackPressedDispatcher.onBackPressed()
        settle(coldActivity)
        shows(coldActivity, "Para o robô funcionar")

        cold.recreate()
        val recreated = cold.get()
        settle(recreated)
        shows(recreated, "Para o robô funcionar")
        assertFalse(
            "rotação em Instalação não pode reabrir RoboGuia",
            texts(recreated).any { it.contains("3 passos rápidos. Leva 1 minuto.") },
        )

        cold.pause().stop().destroy()
        controller = null

        // 2) Aviso PERMISSAO em abertura fria: também abre RoboGuia direto e consome o extra.
        RobotAlerts(context).clear()
        assertTrue(RobotAlerts(context).raise(RobotAlertKind.PERMISSAO))
        val postedPermission = requireNotNull(shadowOf(notifications).getNotification(RobotAlerts.NOTIFICATION_ID))
        val tapPermission = Intent(shadowOf(requireNotNull(postedPermission.contentIntent)).savedIntent)

        val coldPermission = Robolectric.buildActivity(MainActivity::class.java, tapPermission).setup()
        controller = coldPermission
        val permissionActivity = coldPermission.get()

        shows(permissionActivity, "Ligar o robô do WhatsApp", "3 passos rápidos. Leva 1 minuto.")
        assertFalse("extra de PERMISSAO deve ser consumido", MainActivity.wantsOpenRoboGuia(permissionActivity.intent))
    }

    @Test(timeout = 30_000)
    fun `tapping DESCONECTADO or PERMISSAO alert while MainActivity is open navigates to RoboGuia from Pedidos and Clientes`() {
        MessagingSettings(context).apply {
            operationalEnabled = true
            paused = false
        }

        // 1) App já aberto na aba inicial Pedidos: navega direto para RoboGuia e consome o extra.
        assertTrue(RobotAlerts(context).raise(RobotAlertKind.DESCONECTADO))
        val postedDisconnected = requireNotNull(shadowOf(notifications).getNotification(RobotAlerts.NOTIFICATION_ID))
        val tapDisconnected = Intent(shadowOf(requireNotNull(postedDisconnected.contentIntent)).savedIntent)

        val warmPedidos = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = warmPedidos
        val pedidosActivity = warmPedidos.get()
        shows(pedidosActivity, "PEDIDOS HOJE")

        warmPedidos.newIntent(tapDisconnected)
        settle(pedidosActivity)
        shows(pedidosActivity, "Ligar o robô do WhatsApp", "3 passos rápidos. Leva 1 minuto.")
        assertFalse("extra via onNewIntent em Pedidos deve ser consumido", MainActivity.wantsOpenRoboGuia(pedidosActivity.intent))

        warmPedidos.pause().stop().destroy()
        controller = null

        // 2) App já aberto em outra aba (Clientes): também navega direto para RoboGuia e consome o extra.
        RobotAlerts(context).clear()
        assertTrue(RobotAlerts(context).raise(RobotAlertKind.PERMISSAO))
        val postedPermission = requireNotNull(shadowOf(notifications).getNotification(RobotAlerts.NOTIFICATION_ID))
        val tapPermission = Intent(shadowOf(requireNotNull(postedPermission.contentIntent)).savedIntent)

        val warmClientes = Robolectric.buildActivity(
            MainActivity::class.java,
            MainActivity.openTabIntent(context, MainTab.CLIENTES),
        ).setup()
        controller = warmClientes
        val clientesActivity = warmClientes.get()
        // Banco sem clientes: a tela Clientes não tem busca, mostra o estado vazio.
        shows(clientesActivity, "Nenhum cliente ainda")

        warmClientes.newIntent(tapPermission)
        settle(clientesActivity)
        shows(clientesActivity, "Ligar o robô do WhatsApp", "3 passos rápidos. Leva 1 minuto.")
        assertFalse("extra via onNewIntent em Clientes deve ser consumido", MainActivity.wantsOpenRoboGuia(clientesActivity.intent))
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun settle(activity: MainActivity) {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val decor = activity.window.decorView
            if (decor.isAttachedToWindow) {
                findRoot(decor)?.measureAndLayoutForTest()
            }
        }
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

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun texts(activity: MainActivity): List<String> {
        val root = findRoot(activity.window.decorView)?.semanticsOwner?.rootSemanticsNode ?: return emptyList()
        return root.walk().toList().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        }
    }

    private fun shows(activity: MainActivity, vararg expected: String) {
        settle(activity)
        var on = texts(activity)
        var tries = 0
        while (expected.any { text -> on.none { it.contains(text) } } && tries++ < 200) {
            Thread.sleep(25)
            settle(activity)
            on = texts(activity)
        }
        for (text in expected) {
            assertTrue("esperava '$text' na tela; tem: $on", on.any { it.contains(text) })
        }
    }
}
