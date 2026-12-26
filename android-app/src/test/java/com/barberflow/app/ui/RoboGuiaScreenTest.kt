package com.barberflow.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.cardapio.hora
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.instalacao.KEY_PASSO2_FEITO
import com.barberflow.app.instalacao.KEY_PASSO3_FEITO
import com.barberflow.app.instalacao.PREFS_BATERIA
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_MARKET_URI
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PLAY_WEB_URI
import com.barberflow.app.instalacao.abrirLojaWhatsAppBusiness
import com.barberflow.app.instalacao.isWhatsAppBusinessInstalled
import com.barberflow.app.instalacao.settingsActivityLauncher
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.OperationalQuotaResult
import com.barberflow.app.messaging.UNSUPPORTED_ANDROID_ROBOT_MESSAGE
import com.barberflow.app.messaging.robotSdkIntProvider
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.licensing.DeviceCode
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class RoboGuiaScreenTest : ShellHarness() {

    private fun recreateActivity(): ShellTestActivity {
        ShellTestActivity.initial = null
        val active = requireNotNull(controller)
        active.recreate()
        settle()
        return active.get()
    }

    private fun ShellTestActivity.awaitNotShowing(vararg unexpected: String) {
        var on = texts(this)
        var tries = 0
        while (unexpected.any { text -> on.any { it == text } } && tries++ < 40) {
            Thread.sleep(25)
            settle()
            on = texts(this)
        }
        doesNotShow(*unexpected)
    }

    private fun installFakePackage(context: Context, packageName: String, enabled: Boolean = true) {
        val info = PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = ApplicationInfo().apply {
                this.packageName = packageName
                this.enabled = enabled
            }
        }
        shadowOf(context.packageManager).installPackage(info)
    }

    @Test
    fun `robot guide shows dedicated number card and install button when WhatsApp Business is missing with market to web fallback`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertFalse(isWhatsAppBusinessInstalled(context))

        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows(
            "Use um número só do restaurante",
            "Use um chip só do restaurante, não o seu número pessoal, para a família e os amigos não receberem o cardápio.",
            "desligue a mensagem de saudação e a de ausência",
            "responder quem escrever para fazer pedido",
            "Instalar WhatsApp Business",
        )
        val allGuideTexts = texts(activity).joinToString("\n")
        assertFalse("Guia do robô não deve citar barbearia; tem: $allGuideTexts", allGuideTexts.contains("barbear", ignoreCase = true))
        assertFalse("Guia do robô não deve citar marcar horário; tem: $allGuideTexts", allGuideTexts.contains("marcar horário", ignoreCase = true))

        activity.click("Instalar WhatsApp Business")
        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("Tocar em Instalar WhatsApp Business deve abrir a loja", started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(WHATSAPP_BUSINESS_MARKET_URI, started.dataString)

        // Sem app para atender market://, deve cair para o link web da Play Store.
        val triedIntents = mutableListOf<Intent>()
        val noMarketWrapper = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                triedIntents += intent
                if (intent.data?.scheme == "market") {
                    throw ActivityNotFoundException("Sem loja instalada")
                }
            }
        }
        assertTrue(abrirLojaWhatsAppBusiness(noMarketWrapper))
        assertEquals(2, triedIntents.size)
        assertEquals(Intent.ACTION_VIEW, triedIntents[0].action)
        assertEquals(WHATSAPP_BUSINESS_MARKET_URI, triedIntents[0].dataString)
        assertEquals(Intent.ACTION_VIEW, triedIntents[1].action)
        assertEquals(WHATSAPP_BUSINESS_PLAY_WEB_URI, triedIntents[1].dataString)

        // Quando nenhuma activity responde nem a market:// nem a https://, devolve false sem lançar exceção.
        val noHandlerWrapper = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                throw ActivityNotFoundException("Nenhuma activity disponível")
            }
        }
        assertFalse(abrirLojaWhatsAppBusiness(noHandlerWrapper))
    }

    @Test
    fun `robot guide shows dedicated number card and hides install button when WhatsApp Business is installed`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        installFakePackage(context, WHATSAPP_BUSINESS_PACKAGE)
        assertTrue(isWhatsAppBusinessInstalled(context))

        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows(
            "Use um número só do restaurante",
            "Use um chip só do restaurante, não o seu número pessoal",
            "desligue a mensagem de saudação e a de ausência",
        )
        activity.doesNotShow("Instalar WhatsApp Business")
    }

    @Test
    fun `regular WhatsApp package does not satisfy WhatsApp Business check and still shows install button`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        installFakePackage(context, "com.whatsapp")
        assertFalse(isWhatsAppBusinessInstalled(context))

        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Use um número só do restaurante", "Instalar WhatsApp Business")
    }

    @Test
    fun `without WhatsApp Business robot guide hides Pronto banner and Hoje shows install warning instead of green`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        var keysDir: File? = null
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            keysDir = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val activationController = ActivationRuntime.newController(context, keys.verifier)
            runBlocking {
                activationController.initialize()
                assertEquals(ActivationResult.ACTIVATED, activationController.activate(keys.issuer().issue(deviceId)))
            }
            ActivationRuntime.setForTest(activationController)

            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            settings.operationalEnabled = true
            settings.paused = false
            settings.setListenerConnected(true)

            assertFalse(isWhatsAppBusinessInstalled(context))
            cadastrarLoja()

            val guideWithoutBusiness = launch(AppNavigationState().navigate(Destination.RoboGuia))
            guideWithoutBusiness.shows(
                "Instale o WhatsApp Business para o robô responder",
                "Instalar WhatsApp Business",
            )
            guideWithoutBusiness.doesNotShow("Pronto! O robô está respondendo seus clientes.")

            installFakePackage(context, WHATSAPP_BUSINESS_PACKAGE)
            assertTrue(isWhatsAppBusinessInstalled(context))

            val guideWithBusiness = relaunch(AppNavigationState().navigate(Destination.RoboGuia))
            // Banco vazio: o robô liga, mas a casa ainda não escolheu o que vende.
            guideWithBusiness.shows("Robô ligado. Falta um passo para vender.")
            guideWithBusiness.doesNotShow("Instalar WhatsApp Business")

        } finally {
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            keysDir?.deleteRecursively()
        }
    }

    @Test
    fun `app details shortcut failing with SecurityException keeps guide alive and points to Apps Rango em Dia`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val previousLauncher = settingsActivityLauncher
        try {
            settings.operationalEnabled = true
            settingsActivityLauncher = { _, _ -> throw SecurityException("bloqueado pela ROM") }

            val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
            activity.shows("Passo 2 de 3", "Abrir informações do app")

            activity.click("Abrir informações do app")
            assertFalse(activity.isFinishing)
            activity.shows("Não foi possível abrir as informações do app. Abra Configurações › Apps › Rango em Dia.")
            activity.doesNotShow("Abra as Configurações do celular e procure “Acesso a notificações”.")
        } finally {
            settingsActivityLauncher = previousLauncher
        }
    }

    @Test
    fun `android 8 disables robot in Clientes and RoboGuia with unsupported message`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val previousSdkProvider = robotSdkIntProvider
        var keysDir: File? = null
        try {
            robotSdkIntProvider = { 26 }
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            keysDir = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val activationController = ActivationRuntime.newController(context, keys.verifier)
            runBlocking {
                activationController.initialize()
                assertEquals(ActivationResult.ACTIVATED, activationController.activate(keys.issuer().issue(deviceId)))
                db.dao().saveClient(ClientEntity("c1", "Maria", "34991234567"))
            }
            ActivationRuntime.setForTest(activationController)
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            installFakePackage(context, WHATSAPP_BUSINESS_PACKAGE)
            settings.operationalEnabled = true
            settings.setListenerConnected(true)
            settings.paused = true

            // 1) Clientes (era a Conversas): o cartão do robô mostra o aviso, sem Resolver, sem Desligar e sem chave para ligar.
            val conversas = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
            conversas.shows(UNSUPPORTED_ANDROID_ROBOT_MESSAGE)
            conversas.doesNotShow("Robô ligado", "Resolver", "Ligar o robô", "Desligar o robô")
            assertTrue(
                "Android 8 não oferece chave nenhuma para ligar o robô",
                roots(conversas).flatMap { it.walk().toList() }.none { it.config.contains(SemanticsProperties.ToggleableState) },
            )
            assertTrue("Android 8 não pode deixar gravar paused = false", settings.paused)

            // 2) RoboGuia: mostra mensagem de Android 9+ sem botão "Ligar o robô agora" nem banner verde "Pronto!".
            settings.paused = false
            val guide = relaunch(AppNavigationState().navigate(Destination.RoboGuia))
            guide.shows("Ligar o robô do WhatsApp", "Robô indisponível neste Android", UNSUPPORTED_ANDROID_ROBOT_MESSAGE)
            guide.doesNotShow(
                "Ligar o robô agora",
                "Pronto! O robô está respondendo seus clientes.",
                "Aceito",
                "Feito",
            )

        } finally {
            robotSdkIntProvider = previousSdkProvider
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            keysDir?.deleteRecursively()
        }
    }

    @Test
    fun `disabled WhatsApp Business package does not count as installed and still shows install button`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        installFakePackage(context, WHATSAPP_BUSINESS_PACKAGE, enabled = false)
        assertFalse(isWhatsAppBusinessInstalled(context))

        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Use um número só do restaurante", "Instalar WhatsApp Business")
    }

    @Test
    fun `android 8 hides continuar configuracao button in Instalacao when only robot is missing without claiming robot ready`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previousSdkProvider = robotSdkIntProvider
        var keysDir: File? = null
        try {
            robotSdkIntProvider = { 27 }
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            keysDir = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val token = keys.issuer().issue(deviceId)
            ActivationRuntime.setForTest(
                ActivationController(MemoryActivationStore(token), keys.verifier, { deviceId }, MemoryClockStore()),
            )
            shadowOf(context.getSystemService(PowerManager::class.java))
                .setIgnoringBatteryOptimizations(context.packageName, true)
            context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PASSO2_FEITO, true)
                .putBoolean(KEY_PASSO3_FEITO, true)
                .commit()

            cadastrarLoja()

            val instalacao = launch(AppNavigationState().navigate(Destination.Instalacao))
            instalacao.shows(
                "Atenção",
                "Aparelho ativado",
                "Robô indisponível neste Android",
                "Bateria sem restrição",
                UNSUPPORTED_ANDROID_ROBOT_MESSAGE,
            )
            instalacao.doesNotShow(
                "Continuar configuração · falta 1",
                "Configurar tudo",
                "Tudo certo",
                "Robô pronto para ligar",
            )
        } finally {
            robotSdkIntProvider = previousSdkProvider
            ActivationRuntime.resetForTest()
            keysDir?.deleteRecursively()
        }
    }

    @Test
    fun `step shortcut guidance survives resume and rotation and clears when shortcut opens or step advances`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val previousLauncher = settingsActivityLauncher
        val fallbackNotificacoes = "Abra as Configurações do celular e procure “Acesso a notificações”."
        val fallbackAppInfo = "Não foi possível abrir as informações do app. Abra Configurações › Apps › Rango em Dia."
        try {
            settings.operationalEnabled = true
            settingsActivityLauncher = { _, _ -> throw SecurityException("bloqueado pela ROM") }

            val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
            activity.shows("Passo 2 de 3", "Abrir acesso a notificações")

            activity.click("Abrir acesso a notificações")
            activity.shows(fallbackNotificacoes)

            // Voltar das configurações sem resolver o passo 2 preserva o caminho escrito.
            controller!!.pause(); settle()
            controller!!.resume(); settle()
            activity.shows(fallbackNotificacoes)

            // Girar a tela preserva o caminho escrito enquanto o passo 2 continua pendente.
            val rotated = recreateActivity()
            rotated.shows("Passo 2 de 3", fallbackNotificacoes)

            // Quando o atalho abre, o texto de erro some.
            settingsActivityLauncher = { _, _ -> }
            rotated.click("Abrir acesso a notificações")
            rotated.doesNotShow(fallbackNotificacoes)

            // Falha no segundo atalho e o passo muda: o erro some e não volta depois. Muda para o 1, e não para o 3, porque a
            // roda de espera do passo 3 nunca para e trava o relógio do Robolectric.
            settingsActivityLauncher = { _, _ -> throw SecurityException("bloqueado pela ROM") }
            rotated.click("Abrir informações do app")
            rotated.shows(fallbackAppInfo)

            settings.operationalEnabled = false
            controller!!.pause(); settle()
            controller!!.resume(); settle()
            rotated.shows("Passo 1 de 3")
            rotated.doesNotShow(fallbackAppInfo)

            settings.operationalEnabled = true
            controller!!.pause(); settle()
            controller!!.resume(); settle()
            rotated.shows("Passo 2 de 3")
            rotated.doesNotShow(fallbackAppInfo)
        } finally {
            settingsActivityLauncher = previousLauncher
        }
    }

    @Test
    fun `store guidance survives resume and rotation and clears when store opens or WhatsApp Business is installed`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previousLauncher = settingsActivityLauncher
        val fallbackLoja = "Abra a Play Store e procure “WhatsApp Business”."
        try {
            settingsActivityLauncher = { _, _ -> throw ActivityNotFoundException("sem loja") }

            val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
            activity.shows("Instalar WhatsApp Business")

            activity.click("Instalar WhatsApp Business")
            activity.shows(fallbackLoja)

            // Voltar sem instalar mantém o caminho escrito.
            controller!!.pause(); settle()
            controller!!.resume(); settle()
            activity.shows(fallbackLoja)

            // Girar a tela mantém o caminho escrito.
            val rotated = recreateActivity()
            rotated.shows("Instalar WhatsApp Business", fallbackLoja)

            // Quando a loja abre, o erro some.
            settingsActivityLauncher = { _, _ -> }
            rotated.click("Instalar WhatsApp Business")
            rotated.doesNotShow(fallbackLoja)

            // Falha de novo e o WhatsApp Business aparece instalado: erro some.
            settingsActivityLauncher = { _, _ -> throw ActivityNotFoundException("sem loja") }
            rotated.click("Instalar WhatsApp Business")
            rotated.shows(fallbackLoja)

            installFakePackage(context, WHATSAPP_BUSINESS_PACKAGE)
            controller!!.pause(); settle()
            controller!!.resume(); settle()
            rotated.awaitNotShowing("Instalar WhatsApp Business", fallbackLoja)

            val afterRotate = recreateActivity()
            afterRotate.awaitNotShowing("Instalar WhatsApp Business", fallbackLoja)
        } finally {
            settingsActivityLauncher = previousLauncher
        }
    }

    @Test
    fun `hourly limit pause shows pause card with resume time in house timezone and Ligar agora clears full count`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keysDir = File(context.cacheDir, "test-keys-hourly-${System.nanoTime()}").apply { mkdirs() }
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val actController = ActivationRuntime.newController(context, keys.verifier)
            runBlocking<Unit> {
                actController.initialize()
                assertEquals(ActivationResult.ACTIVATED, actController.activate(keys.issuer().issue(deviceId)))
                db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Manaus"))
            }
            ActivationRuntime.setForTest(actController)
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            installFakePackage(context, WHATSAPP_BUSINESS_PACKAGE)
            shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            cadastrarLoja()

            val settings = MessagingSettings(context).apply {
                operationalEnabled = true
                setListenerConnected(true)
                paused = false
            }
            val nowMs = System.currentTimeMillis()
            repeat(MessagingSettings.MAX_HOURLY_REPLIES) { i ->
                assertEquals(OperationalQuotaResult.ALLOWED, settings.claimOperationalReplyOutcome("chat-guia-$i", nowMs))
            }
            assertEquals(OperationalQuotaResult.GLOBAL_HOURLY_LIMIT, settings.claimOperationalReplyOutcome("chat-guia-extra", nowMs))
            val resumeAt = requireNotNull(settings.hourlyLimitResumeAt())
            val horaManaus = hora(Instant.ofEpochMilli(resumeAt), ZoneId.of("America/Manaus"))

            val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
            activity.shows(
                "Em pausa por muitas mensagens",
                "O robô volta sozinho às $horaManaus. Até lá, responda no WhatsApp.",
                "Ligar agora",
            )
            activity.doesNotShow("Falta só ligar o robô.", "Ligar o robô agora")

            activity.click("Ligar agora")
            activity.awaitNotShowing("Em pausa por muitas mensagens", "Ligar agora")
            assertFalse(settings.paused)
            assertEquals(
                "ligar pela tela com a conta cheia precisa zerar e responder",
                OperationalQuotaResult.ALLOWED,
                settings.claimOperationalReplyOutcome("chat-guia-depois", System.currentTimeMillis()),
            )
        } finally {
            ActivationRuntime.resetForTest()
            MessagingSettings(context).setListenerConnected(false)
            keysDir.deleteRecursively()
        }
    }
}
