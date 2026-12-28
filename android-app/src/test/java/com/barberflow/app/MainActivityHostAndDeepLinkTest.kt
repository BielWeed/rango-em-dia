package com.barberflow.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.update.SharedPrefsUpdateCheckStore
import com.barberflow.app.update.UpdateRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class MainActivityHostAndDeepLinkTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val notifications: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val originalRebinder = AppStartup.listenerRebinder
    private var controller: ActivityController<MainActivity>? = null

    @Before
    fun setUp() {
        UpdateRuntime.resetForTest()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        notifications.cancelAll()
        AppStartup.listenerRebinder = { }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(true)
    }

    @After
    fun tearDown() {
        controller?.let { runCatching { it.fecharSemSobra() } }
        controller = null
        UpdateRuntime.resetForTest()
        AppDatabase.closeForTest()
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        AppStartup.listenerRebinder = originalRebinder
    }

    @Test(timeout = 30_000)
    fun `cold launch u1 then onNewIntent u2 then recreate with u1 does not reopen Updates`() {
        val u1 = MainActivity.openUpdatesIntent(context)
        val u2 = MainActivity.openActivationIntent(context, source = "trial")

        val started = Robolectric.buildActivity(MainActivity::class.java, Intent(u1)).setup()
        controller = started
        val activity = started.get()
        shows(activity, "Atualizações", "Versão do app")
        assertFalse(MainActivity.wantsOpenUpdates(activity.intent))

        started.newIntent(Intent(u2))
        settle(activity)
        shows(activity, "Código deste aparelho", "Código de ativação")
        assertFalse(MainActivity.wantsOpenActivation(activity.intent))

        activity.onBackPressedDispatcher.onBackPressed()
        settle(activity)
        shows(activity, "Para o robô funcionar")

        val savedState = Bundle()
        started.pause().stop().saveInstanceState(savedState).destroy()
        controller = null

        val recreatedController = Robolectric.buildActivity(MainActivity::class.java, Intent(u1)).setup(savedState)
        controller = recreatedController
        val recreated = recreatedController.get()
        shows(recreated, "Para o robô funcionar")
        assertTrue(texts(recreated).none { it.contains("Versão do app") })
        assertFalse(MainActivity.wantsOpenUpdates(recreated.intent))
        assertNull(recreated.intent.getStringExtra(MainActivity.EXTRA_NOTIFICATION_TOKEN))
    }

    @Test(timeout = 60_000)
    fun `16 large 64KB onNewIntents save compact SHA-256 hex keys in Bundle and keep launch key pinned`() {
        val u1 = MainActivity.openUpdatesIntent(context)
        val started = Robolectric.buildActivity(MainActivity::class.java, Intent(u1)).setup()
        controller = started
        val activity = started.get()
        shows(activity, "Atualizações", "Versão do app")

        val hugePayload = "x".repeat(32 * 1024)
        for (i in 1..16) {
            val largeIntent = Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_ACTIVATION, true)
                .putExtra(MainActivity.EXTRA_NOTIFICATION_TOKEN, "tok-$i-$hugePayload")
                .setData(Uri.parse("rangoemdia://notif/huge-$i-$hugePayload"))
            started.newIntent(largeIntent)
            settle(activity)
        }

        activity.onBackPressedDispatcher.onBackPressed()
        settle(activity)
        shows(activity, "Para o robô funcionar")

        val savedState = Bundle()
        started.pause().stop().saveInstanceState(savedState).destroy()
        controller = null

        val launchKey = savedState.getString("launch_notification_key")
        val consumedKeys = savedState.getStringArrayList("consumed_notification_keys")
        assertNotNull(launchKey)
        assertNotNull(consumedKeys)
        assertEquals(64, launchKey!!.length)
        assertTrue(launchKey.all { it in '0'..'9' || it in 'a'..'f' })
        assertTrue(consumedKeys!!.size <= 16)
        assertTrue(consumedKeys.all { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } })
        assertTrue("launch key deve permanecer fixada", launchKey in consumedKeys)

        val keysBundle = Bundle().apply {
            putString("launch_notification_key", launchKey)
            putStringArrayList("consumed_notification_keys", consumedKeys)
        }
        assertTrue("chaves de notificação devem ocupar < 4 KB", parcelSizeBytes(keysBundle) < 4 * 1024)
        assertTrue("Bundle total deve ficar < 16 KB", parcelSizeBytes(savedState) < 16 * 1024)

        val recreatedController = Robolectric.buildActivity(MainActivity::class.java, Intent(u1)).setup(savedState)
        controller = recreatedController
        val recreated = recreatedController.get()
        shows(recreated, "Para o robô funcionar")
        assertTrue("u1 nunca pode ser expulsa", texts(recreated).none { it.contains("Versão do app") })
    }

    @Test(timeout = 30_000)
    fun `recreation with unseen notification opens destination while LAUNCHED_FROM_HISTORY ignores it`() {
        val u1 = MainActivity.openUpdatesIntent(context)
        val u99 = MainActivity.openRoboGuiaIntent(context, source = "guia-99")
        val fromHistory = MainActivity.openRoboGuiaIntent(context, source = "guia-history")
            .addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        val started = Robolectric.buildActivity(MainActivity::class.java, Intent(u1)).setup()
        controller = started
        val activity = started.get()
        shows(activity, "Atualizações", "Versão do app")

        activity.onBackPressedDispatcher.onBackPressed()
        settle(activity)
        shows(activity, "Para o robô funcionar")

        val savedState = Bundle()
        started.pause().stop().saveInstanceState(savedState).destroy()
        controller = null

        val historyController = Robolectric.buildActivity(MainActivity::class.java, fromHistory).setup(Bundle(savedState))
        controller = historyController
        val historyActivity = historyController.get()
        shows(historyActivity, "Para o robô funcionar")
        assertTrue(texts(historyActivity).none { it.contains("Ligar o robô do WhatsApp") })
        historyController.pause().stop().destroy()
        controller = null

        val unseenController = Robolectric.buildActivity(MainActivity::class.java, Intent(u99)).setup(Bundle(savedState))
        controller = unseenController
        val unseenActivity = unseenController.get()
        shows(unseenActivity, "Ligar o robô do WhatsApp", "3 passos rápidos. Leva 1 minuto.")
        assertFalse(MainActivity.wantsOpenRoboGuia(unseenActivity.intent))
    }

    @Test(timeout = 30_000)
    fun `consecutive onNewIntents respect arrival order in both directions`() {
        val started = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = started
        val activity = started.get()
        shows(activity, "PEDIDOS HOJE")

        // Direção 1: Tab CLIENTES -> Updates (Updates deve vencer).
        started.newIntent(MainActivity.openTabIntent(context, MainTab.CLIENTES, Uri.parse("rangoemdia://pedido-loja/1")))
        started.newIntent(MainActivity.openUpdatesIntent(context))
        settle(activity)
        shows(activity, "Atualizações", "Versão do app")

        // Direção 2: Activation -> Tab CLIENTES (Clientes deve vencer).
        started.newIntent(MainActivity.openActivationIntent(context, source = "trial"))
        started.newIntent(MainActivity.openTabIntent(context, MainTab.CLIENTES, Uri.parse("rangoemdia://pedido-loja/2")))
        settle(activity)
        shows(activity, "Nenhum cliente ainda")
    }

    @Test(timeout = 30_000)
    fun `OpenRequestTrackerState preserves monotonic arrival order in both directions and survives encode decode`() {
        // Direção A: Tab (seq 1) antes de Updates (seq 2) na mesma recomposição.
        val trackerA = OpenRequestTrackerState().observe(
            openUpdatesRequest = 2,
            openActivationRequest = 0,
            openRoboGuiaRequest = 0,
            openBateriaRequest = 0,
            openTabRequest = 1,
        )
        val restoredA = OpenRequestTrackerState.decode(trackerA.encode())
        assertEquals(
            Destination.InstalacaoItem(InstallItem.ATUALIZACOES),
            restoredA.latestPendingDestination(
                openUpdatesRequest = 2,
                handledOpenUpdatesRequest = 0,
                openActivationRequest = 0,
                handledOpenActivationRequest = 0,
                openRoboGuiaRequest = 0,
                handledOpenRoboGuiaRequest = 0,
                openBateriaRequest = 0,
                handledOpenBateriaRequest = 0,
                openTabRequest = 1,
                handledOpenTabRequest = 0,
                openTab = MainTab.CLIENTES,
            ),
        )

        // Direção B: Updates (seq 1) antes de Tab (seq 2) na mesma recomposição.
        val trackerB = OpenRequestTrackerState().observe(
            openUpdatesRequest = 1,
            openActivationRequest = 0,
            openRoboGuiaRequest = 0,
            openBateriaRequest = 0,
            openTabRequest = 2,
        )
        val restoredB = OpenRequestTrackerState.decode(trackerB.encode())
        assertEquals(
            Destination.Tab(MainTab.CLIENTES),
            restoredB.latestPendingDestination(
                openUpdatesRequest = 1,
                handledOpenUpdatesRequest = 0,
                openActivationRequest = 0,
                handledOpenActivationRequest = 0,
                openRoboGuiaRequest = 0,
                handledOpenRoboGuiaRequest = 0,
                openBateriaRequest = 0,
                handledOpenBateriaRequest = 0,
                openTabRequest = 2,
                handledOpenTabRequest = 0,
                openTab = MainTab.CLIENTES,
            ),
        )
    }

    @Test(timeout = 30_000)
    fun `distinctSafeDatabaseFlow deduplicates equal emissions handles exceptions and rethrows CancellationException`() = runBlocking {
        val values = distinctSafeDatabaseFlow(
            create = {
                flow {
                    emit(listOf("a"))
                    emit(listOf("a"))
                    emit(listOf("a", "b"))
                    emit(listOf("a", "b"))
                    emit(listOf("a"))
                }
            },
        ).toList()
        assertEquals(listOf(listOf("a"), listOf("a", "b"), listOf("a")), values)

        val failures = AtomicInteger(0)
        val afterError = distinctSafeDatabaseFlow<Int>(
            create = { flow { throw IllegalStateException("sqlite fail") } },
            onFailure = { failures.incrementAndGet() },
        ).toList()
        assertTrue(afterError.isEmpty())
        assertEquals(1, failures.get())

        try {
            distinctSafeDatabaseFlow<Int>(
                create = { flow { throw CancellationException("cancelled") } },
                onFailure = { failures.incrementAndGet() },
            ).toList()
            fail("CancellationException deveria ser relançada")
        } catch (_: CancellationException) {
            assertEquals(1, failures.get())
        }
    }

    @Test(timeout = 30_000)
    fun `purgeStaleExportTempFiles removes orphans far in future after clock rollback while keeping near-future files`() {
        val dir = File(context.cacheDir, "purge-future-${System.nanoTime()}").apply { mkdirs() }
        val nowMs = (System.currentTimeMillis() / 1_000L) * 1_000L
        val farFuture = File(dir, "barber-flow-export-far-future.json.tmp")
        val nearFuture = File(dir, "barber-flow-export-near-future.json.tmp")
        val boundaryFuture = File(dir, "barber-flow-export-boundary-future.json.tmp")
        val tooOld = File(dir, "barber-flow-export-old.json.tmp")
        val unrelatedFuture = File(dir, "other-far-future.json.tmp")

        try {
            farFuture.writeText("{}", Charsets.UTF_8)
            nearFuture.writeText("{}", Charsets.UTF_8)
            boundaryFuture.writeText("{}", Charsets.UTF_8)
            tooOld.writeText("{}", Charsets.UTF_8)
            unrelatedFuture.writeText("{}", Charsets.UTF_8)

            assertTrue(farFuture.setLastModified(nowMs + FUTURE_EXPORT_TEMP_TOLERANCE_MS + 60_000L))
            assertTrue(nearFuture.setLastModified(nowMs + 60_000L))
            assertTrue(boundaryFuture.setLastModified(nowMs + FUTURE_EXPORT_TEMP_TOLERANCE_MS))
            assertTrue(tooOld.setLastModified(nowMs - EXPORT_TEMP_MAX_AGE_MS - 60_000L))
            assertTrue(unrelatedFuture.setLastModified(nowMs + FUTURE_EXPORT_TEMP_TOLERANCE_MS + 60_000L))

            purgeStaleExportTempFiles(dir, nowMs = nowMs)

            assertFalse("órfão muito no futuro (> 5 min) deve ser removido", farFuture.exists())
            assertTrue("temporário ligeiramente no futuro (< 5 min) deve permanecer", nearFuture.exists())
            assertTrue("temporário exatamente no limite futuro de 5 min deve permanecer", boundaryFuture.exists())
            assertFalse("órfão antigo (> 1 h) deve ser removido", tooOld.exists())
            assertTrue("arquivo de outro prefixo não pode ser removido", unrelatedFuture.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun parcelSizeBytes(bundle: Bundle): Int {
        val parcel = Parcel.obtain()
        return try {
            bundle.writeToParcel(parcel, 0)
            parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }

    private fun settle(activity: ComponentActivity) {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            flushPendingLayout(activity)
        }
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun flushPendingLayout(activity: ComponentActivity) {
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
            .also { check(it.isNotEmpty()) { "Compose não montou" } }
    }

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    private fun texts(activity: ComponentActivity): List<String> =
        roots(activity).flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun shows(activity: ComponentActivity, vararg expected: String) {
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
