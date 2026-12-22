package com.barberflow.app.update

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.AppStartup
import com.barberflow.app.BuildConfig
import com.barberflow.app.MainActivity
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RobotWatchState
import com.barberflow.app.messaging.RobotWatchdog
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.time.Duration
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

/**
 * Provas de ponta a ponta (L1, L2, L4 e M2) na casca real da adega ([MainActivity] + `PedidosScreen` + `UpdatePanel` + `ActivationPanel`).
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class UpdateAndActivationR7UiTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val alarmManager: AlarmManager get() = context.getSystemService(AlarmManager::class.java)
    private val notifications: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val originalRebinder = AppStartup.listenerRebinder
    private var controller: ActivityController<MainActivity>? = null

    private fun testConfig(): UpdateConfiguration {
        val keyPair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
        return UpdateConfiguration(
            manifestUrl = "https://updates.example.test/manifest.json",
            publicKey = Base64.getEncoder().encodeToString(keyPair.public.encoded),
        )
    }

    private fun sampleUpdate(versionCode: Int, versionName: String, nowMs: Long) = VerifiedUpdate(
        versionCode = versionCode,
        versionName = versionName,
        downloadUrl = "https://updates.example.test/v$versionCode.apk",
        sha256 = "a".repeat(64),
        expiresAt = nowMs + 30L * 86_400_000L,
    )

    @Before
    fun setUp() {
        UpdateBackgroundCheck.cancelAlarm(context)
        UpdateRuntime.resetForTest()
        ActivationRuntime.resetForTest()
        RobotWatchdog.cancel(context)
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        notifications.cancelAll()
        notifications.deleteNotificationChannel(UpdateNotification.CHANNEL_ID)
        shadowOf(alarmManager).scheduledAlarms.clear()
        AppStartup.listenerRebinder = { }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(true)
    }

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        controller = null
        UpdateBackgroundCheck.cancelAlarm(context)
        UpdateRuntime.resetForTest()
        ActivationRuntime.resetForTest()
        RobotWatchdog.cancel(context)
        notifications.cancelAll()
        // Nunca recriar o canal apagado: recriar restaura a importância bloqueada anterior no Android/Robolectric.
        notifications.deleteNotificationChannel(UpdateNotification.CHANNEL_ID)
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        AppStartup.listenerRebinder = originalRebinder
    }

    @Test(timeout = 30_000)
    fun `opening MainActivity with robot off arms 4h update alarm, shows banner on Pedidos, and re-checks on ON_RESUME`() {
        var clock = 1_800_000_000_000L
        val config = testConfig()
        val updateV1 = sampleUpdate(BuildConfig.VERSION_CODE + 1, "0.3.0", clock)
        val updateV2 = sampleUpdate(BuildConfig.VERSION_CODE + 2, "0.4.0", clock + UpdateAutoChecker.INTERVAL_MS)
        val fetches = AtomicInteger(0)

        MessagingSettings(context).clearLocalData()
        UpdateRuntime.configProvider = { config }
        UpdateRuntime.clockMillis = { clock }
        UpdateRuntime.manifestFetcher = {
            val n = fetches.incrementAndGet()
            if (n == 1) updateV1 else updateV2
        }

        val started = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = started
        val activity = started.get()

        shows(activity, "PEDIDOS HOJE", UPDATE_BANNER_TITLE)
        awaitCondition(activity) {
            fetches.get() == 1 && shadowOf(alarmManager).scheduledAlarms.any {
                shadowOf(it.operation).savedIntent.action == UpdateBackgroundCheck.ACTION_CHECK
            }
        }
        assertEquals(1, fetches.get())
        assertTrue(
            "L1: alarme de atualização deve ser armado ao abrir mesmo com robô desligado",
            shadowOf(alarmManager).scheduledAlarms.any {
                val intent = shadowOf(it.operation).savedIntent
                intent.component?.className == UpdateCheckReceiver::class.java.name &&
                    intent.action == UpdateBackgroundCheck.ACTION_CHECK
            },
        )

        // Volta ao primeiro plano após 1 h: L2 dispara nova consulta automática em ON_RESUME.
        clock += UpdateAutoChecker.INTERVAL_MS
        started.pause()
        started.resume()
        settle(activity)
        awaitCondition(activity) {
            fetches.get() == 2 && UpdateRuntime.availableBannerUpdate.value?.versionCode == updateV2.versionCode
        }
        assertEquals(2, fetches.get())

        click(activity, UPDATE_BANNER_TITLE)
        shows(activity, "Atualizações", "Versão do app", "Atualizar agora")
    }

    @Test(timeout = 30_000)
    fun `opening UpdatePanel directly runs startup update check`() {
        val nowMs = 1_800_000_000_000L
        val config = testConfig()
        val update = sampleUpdate(BuildConfig.VERSION_CODE + 1, "0.3.0", nowMs)
        val fetches = AtomicInteger(0)

        UpdateRuntime.configProvider = { config }
        UpdateRuntime.clockMillis = { nowMs }
        UpdateRuntime.manifestFetcher = {
            fetches.incrementAndGet()
            update
        }

        val started = Robolectric.buildActivity(MainActivity::class.java, MainActivity.openUpdatesIntent(context)).setup()
        controller = started
        val activity = started.get()

        shows(activity, "Atualizações", "Versão do app", "Atualizar agora")
        assertEquals(1, fetches.get())
    }

    /**
     * K4q na tela de verdade: o botão é de um retrato antigo (o Compose ainda não redesenhou) e o vigia retirou a versão antes do toque.
     * O `UpdatePanel` tem de pedir `startUpdateIfShown`; com `startUpdate` a versão retirada baixaria.
     */
    @Test(timeout = 30_000)
    fun `tap on Atualizar agora drawn before the withdrawal downloads nothing`() {
        val nowMs = 1_800_000_000_000L
        val config = testConfig()
        val update = sampleUpdate(BuildConfig.VERSION_CODE + 1, "0.9.0", nowMs)
        val downloads = AtomicInteger(0)

        UpdateRuntime.configProvider = { config }
        UpdateRuntime.clockMillis = { nowMs }
        UpdateRuntime.manifestReader = { ManifestReading(update, 2_000L) }
        UpdateRuntime.canInstallChecker = { true }
        UpdateRuntime.apkDownloader = { _, _, _, _ ->
            downloads.incrementAndGet()
            throw IOException("sem rede no teste")
        }

        val started = Robolectric.buildActivity(MainActivity::class.java, MainActivity.openUpdatesIntent(context)).setup()
        controller = started
        val activity = started.get()
        shows(activity, "Atualizações", "Versão do app", "Atualizar agora")

        // Sem `settle` entre a retirada e o toque: o botão na tela ainda é o da versão retirada.
        UpdateRuntime.publishBackgroundNoUpdate(context, 3_000L)
        assertEquals(UpdateCheckState.UpToDate, UpdateRuntime.state.value)
        click(activity, "Atualizar agora")

        Thread.sleep(300)
        assertEquals("a versão retirada não é baixada", 0, downloads.get())
        assertEquals(UpdateCheckState.UpToDate, UpdateRuntime.state.value)
    }

    @Test(timeout = 30_000)
    fun `UpdatePanel shows Ligar avisos when POST_NOTIFICATIONS is denied and hides it once granted`() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(false)

        val started = Robolectric.buildActivity(MainActivity::class.java, MainActivity.openUpdatesIntent(context)).setup()
        controller = started
        val activity = started.get()

        shows(activity, "Atualizações", UPDATE_ALERTS_OFF_TEXT, UPDATE_ALERTS_ACTION_LABEL)

        click(activity, UPDATE_ALERTS_ACTION_LABEL)
        val request = shadowOf(activity).lastRequestedPermission
        assertNotNull("L4: tocar em Ligar avisos deve pedir POST_NOTIFICATIONS", request)
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), request.requestedPermissions.toList())
        assertEquals(1, RobotWatchState(context).permissionRequests)

        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(true)
        activity.onRequestPermissionsResult(
            request.requestCode,
            request.requestedPermissions,
            intArrayOf(PackageManager.PERMISSION_GRANTED),
        )
        settle(activity)

        doesNotShow(activity, UPDATE_ALERTS_OFF_TEXT, UPDATE_ALERTS_ACTION_LABEL)
    }

    @Test(timeout = 30_000)
    fun `UpdatePanel shows Ligar avisos when update channel is blocked, opens settings, and refreshes on resume`() {
        notifications.createNotificationChannel(
            NotificationChannel(
                UpdateNotification.CHANNEL_ID,
                UpdateNotification.CHANNEL_NAME,
                NotificationManager.IMPORTANCE_NONE,
            ),
        )
        assertFalse(UpdateNotification.areAlertsEnabled(context))

        val started = Robolectric.buildActivity(MainActivity::class.java, MainActivity.openUpdatesIntent(context)).setup()
        controller = started
        val activity = started.get()

        shows(activity, "Atualizações", UPDATE_ALERTS_OFF_TEXT, UPDATE_ALERTS_ACTION_LABEL)

        click(activity, UPDATE_ALERTS_ACTION_LABEL)
        assertNull("com permissão concedida e canal bloqueado não pede runtime de novo", shadowOf(activity).lastRequestedPermission)
        val settingsIntent = shadowOf(activity).nextStartedActivity
        assertNotNull("deve abrir ajustes de notificação do app", settingsIntent)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, settingsIntent.action)
        assertEquals(context.packageName, settingsIntent.getStringExtra(Settings.EXTRA_APP_PACKAGE))

        // Apaga o canal sem recriar (recriar traria de volta o canal bloqueado) e simula volta dos ajustes.
        notifications.deleteNotificationChannel(UpdateNotification.CHANNEL_ID)
        assertTrue(UpdateNotification.areAlertsEnabled(context))
        started.pause()
        started.resume()
        settle(activity)

        doesNotShow(activity, UPDATE_ALERTS_OFF_TEXT, UPDATE_ALERTS_ACTION_LABEL)
    }

    @Test(timeout = 30_000)
    fun `unlicensed Pedidos banner and activation notification deep link both open Ativacao`() {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")

        // 1) Banner M2 na tela Pedidos abre Ativação ao tocar em "Ativar".
        val fromHome = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = fromHome
        val homeActivity = fromHome.get()

        shows(homeActivity, "PEDIDOS HOJE", "Ative o aparelho para o robô responder", "Ativar")
        click(homeActivity, "Ativar")
        shows(homeActivity, "Código deste aparelho", "Código de ativação")

        // 2) Toque na notificação ATIVACAO com o app já aberto (onNewIntent) navega para Ativação e consome o extra.
        homeActivity.onBackPressedDispatcher.onBackPressed()
        settle(homeActivity)
        fromHome.newIntent(MainActivity.openActivationIntent(context))
        settle(homeActivity)
        shows(homeActivity, "Código deste aparelho", "Código de ativação")
        assertFalse("extra de ativação deve ser consumido em onNewIntent", MainActivity.wantsOpenActivation(homeActivity.intent))

        fromHome.pause().stop().destroy()
        controller = null

        // 3) Abertura fria pelo toque na notificação ATIVACAO cai direto em Ativação e não repete na rotação.
        val cold = Robolectric.buildActivity(MainActivity::class.java, MainActivity.openActivationIntent(context)).setup()
        controller = cold
        val coldActivity = cold.get()

        shows(coldActivity, "Código deste aparelho", "Código de ativação")
        assertFalse("extra de ativação deve ser consumido na abertura fria", MainActivity.wantsOpenActivation(coldActivity.intent))

        coldActivity.onBackPressedDispatcher.onBackPressed()
        settle(coldActivity)
        shows(coldActivity, "Para o robô funcionar")

        cold.recreate()
        val recreated = cold.get()
        settle(recreated)
        shows(recreated, "Para o robô funcionar")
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
    private fun rootNode(activity: MainActivity): SemanticsNode? =
        findRoot(activity.window.decorView)?.semanticsOwner?.rootSemanticsNode

    private fun texts(activity: MainActivity): List<String> {
        val root = rootNode(activity) ?: return emptyList()
        return root.walk().toList().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        }
    }

    private fun awaitCondition(activity: MainActivity, predicate: () -> Boolean) {
        var tries = 0
        while (!predicate() && tries++ < 200) {
            Thread.sleep(25)
            settle(activity)
        }
        assertTrue("condição esperada não foi satisfeita a tempo", predicate())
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

    private fun doesNotShow(activity: MainActivity, vararg unexpected: String) {
        settle(activity)
        var on = texts(activity)
        var tries = 0
        while (unexpected.any { text -> on.any { it.contains(text) } } && tries++ < 80) {
            Thread.sleep(25)
            settle(activity)
            on = texts(activity)
        }
        for (text in unexpected) {
            assertFalse("não esperava '$text' na tela; tem: $on", on.any { it.contains(text) })
        }
    }

    private fun click(activity: MainActivity, label: String) {
        val root = requireNotNull(rootNode(activity)) { "Compose não montou" }
        val node = root.walk().toList().firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.OnClick) &&
                candidate.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum botão '$label' na tela; tem: ${texts(activity)}")
        check(node.config[SemanticsActions.OnClick].action!!.invoke()) { "botão '$label' recusou o toque" }
        settle(activity)
    }
}
