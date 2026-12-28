package com.barberflow.app.instalacao

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.KeepAlive
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RobotWatchdog
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.shell.Destination
import com.barberflow.licensing.DeviceCode
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-xhdpi")
class Lote4InstalacaoRoboGuiaTest : ClientesHarness() {
    @get:Rule val temporary = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private val originalKeepAliveEnabled = KeepAlive.enabled
    private val originalKeepAliveStarter = KeepAlive.starter

    @Before
    fun setUpState() {
        ActivationRuntime.resetForTest()
        KeepAlive.enabled = { true }
        KeepAlive.starter = { _, _ -> }
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.openHelper.writableDatabase
        MessagingSettings(context).apply {
            clearLocalData()
            setListenerConnected(false)
        }
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        shadowOf(context.getSystemService(PowerManager::class.java))
            .setIgnoringBatteryOptimizations(context.packageName, false)
    }

    @After
    fun tearDownState() {
        roboGuiaAntesDeLigarHook = {}
        KeepAlive.enabled = originalKeepAliveEnabled
        KeepAlive.starter = originalKeepAliveStarter
        KeepAlive.resetPendingForTest()
        RobotWatchdog.cancel(context)
        fechaHarness()
        ActivationRuntime.resetForTest()
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        MessagingSettings(context).apply {
            clearLocalData()
            setListenerConnected(false)
        }
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        db.close()
    }

    private fun findBackButton(): SemanticsNode =
        roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("Voltar")
                }
        } ?: error("nenhum botão 'Voltar' encontrado na tela; textos: ${texts()}")

    private fun awaitCondition(description: String, check: () -> Boolean) {
        var tries = 0
        while (!check() && tries++ < 120) {
            Thread.sleep(25)
            settle()
        }
        assertTrue("$description; textos=${texts()}", check())
    }

    @Test(timeout = 30_000)
    fun `GuiaBackRow respects enabled parameter`() {
        var calls = 0
        var enabled by mutableStateOf(false)

        mostrar {
            GuiaBackRow(onBack = { calls++ }, enabled = enabled)
        }

        val disabledNode = findBackButton()
        assertFalse(disabledNode.isEnabled())
        disabledNode.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        settle()
        assertEquals(0, calls)

        enabled = true
        settle()
        val enabledNode = findBackButton()
        assertTrue(enabledNode.isEnabled())
        enabledNode.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        settle()
        assertEquals(1, calls)
    }

    @Test(timeout = 30_000)
    fun `RoboGuiaScreen blocks back during salvandoTermo and ligandoRobo and restores afterwards`() {
        val packageInfo = PackageInfo().apply {
            packageName = WHATSAPP_BUSINESS_PACKAGE
            applicationInfo = ApplicationInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                enabled = true
            }
        }
        shadowOf(context.packageManager).installPackage(packageInfo)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val keys = TestKeys(temporary.newFolder("vault-${System.nanoTime()}"))
        ActivationRuntime.setForTest(
            ActivationController(MemoryActivationStore(keys.issuer().issue(deviceId)), keys.verifier, { deviceId }, MemoryClockStore()),
        )
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
        )
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        MessagingSettings(context).setListenerConnected(true)
        runBlocking {
            db.store().upsertSettings(StoreSettingsEntity(storeName = "Rango Teste"))
        }

        // 1) Bloqueio durante salvandoTermo (ao clicar em Aceito): proxy de SharedPreferences bloqueia em Editor.commit().
        val saveEntered = CountDownLatch(1)
        val releaseSave = CountDownLatch(1)
        val interceptSave = AtomicBoolean(false)
        val realPrefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        val blockingPrefs = object : SharedPreferences by realPrefs {
            override fun edit(): SharedPreferences.Editor {
                val delegate = realPrefs.edit()
                return object : SharedPreferences.Editor {
                    override fun putString(key: String?, value: String?) = apply { delegate.putString(key, value) }
                    override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { delegate.putStringSet(key, values) }
                    override fun putInt(key: String?, value: Int) = apply { delegate.putInt(key, value) }
                    override fun putLong(key: String?, value: Long) = apply { delegate.putLong(key, value) }
                    override fun putFloat(key: String?, value: Float) = apply { delegate.putFloat(key, value) }
                    override fun putBoolean(key: String?, value: Boolean) = apply { delegate.putBoolean(key, value) }
                    override fun remove(key: String?) = apply { delegate.remove(key) }
                    override fun clear() = apply { delegate.clear() }
                    override fun apply() = delegate.apply()
                    override fun commit(): Boolean {
                        if (interceptSave.get()) {
                            saveEntered.countDown()
                            releaseSave.await(5, TimeUnit.SECONDS)
                        }
                        return delegate.commit()
                    }
                }
            }
        }
        var backCalls = 0
        var parentBackCalls = 0
        val launched = mostrar {
            BackHandler { parentBackCalls++ }
            val hostContext = LocalContext.current
            val blockingContext = remember(hostContext) {
                object : ContextWrapper(hostContext) {
                    override fun getApplicationContext(): Context = this
                    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
                        if (name == "messaging_safety") blockingPrefs else super.getSharedPreferences(name, mode)
                }
            }
            CompositionLocalProvider(LocalContext provides blockingContext) {
                RoboGuiaScreen(db = db, onBack = { backCalls++ }, onCadastrarLoja = {})
            }
        }

        awaitCondition("esperava botão Aceito") { texts().any { it == "Aceito" } }
        interceptSave.set(true)
        clicar("Aceito")
        assertTrue("salvandoTermo deve entrar na IO", saveEntered.await(5, TimeUnit.SECONDS))
        settle()

        assertFalse("Voltar deve desabilitar durante salvandoTermo", findBackButton().isEnabled())
        findBackButton().config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        launched.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(0, backCalls)
        assertEquals(0, parentBackCalls)

        interceptSave.set(false)
        releaseSave.countDown()
        awaitCondition("Voltar deve reabilitar ao terminar salvandoTermo") { findBackButton().isEnabled() }

        // 2) Bloqueio durante ligandoRobo (via roboGuiaAntesDeLigarHook).
        val turnOnEntered = CountDownLatch(1)
        val releaseTurnOn = CountDownLatch(1)
        roboGuiaAntesDeLigarHook = {
            turnOnEntered.countDown()
            releaseTurnOn.await(5, TimeUnit.SECONDS)
        }
        awaitCondition("esperava botão Ligar o robô agora") { texts().any { it == "Ligar o robô agora" } }
        clicar("Ligar o robô agora")
        assertTrue("ligandoRobo deve entrar no hook", turnOnEntered.await(5, TimeUnit.SECONDS))
        settle()

        assertFalse("Voltar deve desabilitar durante ligandoRobo", findBackButton().isEnabled())
        findBackButton().config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        launched.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(0, backCalls)
        assertEquals(0, parentBackCalls)

        releaseTurnOn.countDown()
        awaitCondition("Voltar deve reabilitar ao concluir ligandoRobo") { findBackButton().isEnabled() }
        launched.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(1, backCalls)
        assertEquals(0, parentBackCalls)
    }

    @Test(timeout = 30_000)
    fun `rememberEtapasPendentes returns null on transient read failure and InstalacaoSummaryCard uses Polite liveRegion`() {
        val observed = AtomicReference<List<EtapaInstalacao>?>(emptyList())
        val observedHistory = CopyOnWriteArrayList<List<EtapaInstalacao>?>()
        val failureCalls = AtomicInteger(0)
        var useFailingContext by mutableStateOf(false)

        val failingContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                failureCalls.incrementAndGet()
                throw IllegalStateException("falha transitória")
            }
        }

        mostrar {
            val activeContext = if (useFailingContext) failingContext else context
            CompositionLocalProvider(LocalContext provides activeContext) {
                val etapas = rememberEtapasPendentes(db)
                observed.set(etapas)
                observedHistory.add(etapas)
            }
            InstalacaoSummaryCard(
                summary = InstallSummary(
                    status = InstallStatus.ATTENTION,
                    title = "Falta configurar",
                    detail = "Conclua os passos.",
                    actionDestination = Destination.RoboGuia,
                ),
                onAction = {},
            )
        }

        awaitCondition("esperava primeira leitura terminar") { observed.get() != null }
        val summaryNode = allNodes().firstOrNull {
            it.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Polite &&
                it.walk().any { c -> c.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == "Falta configurar" } }
        }
        assertTrue("InstalacaoSummaryCard deve usar LiveRegionMode.Polite", summaryNode != null)

        useFailingContext = true
        settle()
        awaitCondition("esperava captura retornar null na falha transitória") {
            failureCalls.get() > 0 && observed.get() == null
        }
        assertNull("falha transitória deve devolver null em vez de emptyList()", observed.get())
        assertTrue(observedHistory.any { it == null })
    }
}
