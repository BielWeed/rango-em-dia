package com.barberflow.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Contrato de recursos do Rango em Dia (strings, tema/splash v31 com paleta do Rango em Dia,
 * AndroidManifest com enableOnBackInvokedCallback=false e keep rules R8 em proguard-rules.pro).
 */
class ManifestResourcesContractTest {
    private val moduleDir: File =
        listOf(File("."), File("android-app")).first { File(it, "src/main/AndroidManifest.xml").isFile }

    @Test fun `strings xml defines Rango em Dia app and notification listener labels`() {
        val stringsFile = File(moduleDir, "src/main/res/values/strings.xml")
        assertTrue("falta res/values/strings.xml", stringsFile.isFile)
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(stringsFile)
        val nodes = doc.getElementsByTagName("string")
        val strings = (0 until nodes.length)
            .map { nodes.item(it) as Element }
            .associate { it.getAttribute("name") to it.textContent }
        assertEquals("Rango em Dia", strings["app_name"])
        assertEquals("Rango em Dia — mensagens", strings["notification_listener_label"])
    }

    @Test fun `values and values-v31 styles keep Rango em Dia palette and splash background`() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }

        val v31File = File(moduleDir, "src/main/res/values-v31/styles.xml")
        assertTrue("falta res/values-v31/styles.xml", v31File.isFile)
        val v31Doc = factory.newDocumentBuilder().parse(v31File)
        val v31Styles = v31Doc.getElementsByTagName("style")
        val v31Theme = (0 until v31Styles.length)
            .map { v31Styles.item(it) as Element }
            .firstOrNull { it.getAttribute("name") == "Theme.BarberFlow" }
            ?: error("Theme.BarberFlow não está em values-v31/styles.xml")
        assertEquals("android:style/Theme.Material.Light.NoActionBar", v31Theme.getAttribute("parent"))
        val v31Items = (0 until v31Theme.getElementsByTagName("item").length)
            .map { v31Theme.getElementsByTagName("item").item(it) as Element }
            .associateBy { it.getAttribute("name") }
        assertEquals("sans", v31Items.getValue("android:fontFamily").textContent.trim())
        assertEquals("#445C2B", v31Items.getValue("android:colorAccent").textContent.trim())
        assertEquals("#F7F5F1", v31Items.getValue("android:windowBackground").textContent.trim())
        assertEquals("false", v31Items.getValue("android:forceDarkAllowed").textContent.trim())
        assertEquals("#F7F5F1", v31Items.getValue("android:windowSplashScreenBackground").textContent.trim())

        val baseFile = File(moduleDir, "src/main/res/values/styles.xml")
        val baseDoc = factory.newDocumentBuilder().parse(baseFile)
        val baseTheme = (0 until baseDoc.getElementsByTagName("style").length)
            .map { baseDoc.getElementsByTagName("style").item(it) as Element }
            .firstOrNull { it.getAttribute("name") == "Theme.BarberFlow" }
            ?: error("Theme.BarberFlow não está em values/styles.xml")
        val baseItems = (0 until baseTheme.getElementsByTagName("item").length)
            .map { baseTheme.getElementsByTagName("item").item(it) as Element }
            .associateBy { it.getAttribute("name") }
        assertEquals("#445C2B", baseItems.getValue("android:colorAccent").textContent.trim())
        assertEquals("#F7F5F1", baseItems.getValue("android:windowBackground").textContent.trim())
        assertEquals("false", baseItems.getValue("android:forceDarkAllowed").textContent.trim())
    }

    @Test fun `manifest references string labels keeps allowBackup false and disables predictive back`() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val manifestDoc = factory.newDocumentBuilder().parse(File(moduleDir, "src/main/AndroidManifest.xml"))
        val app = manifestDoc.getElementsByTagName("application").item(0) as Element
        assertEquals("false", app.getAttributeNS(ANDROID_NS, "allowBackup"))
        assertEquals("@string/app_name", app.getAttributeNS(ANDROID_NS, "label"))
        assertEquals("false", app.getAttributeNS(ANDROID_NS, "enableOnBackInvokedCallback"))
        assertEquals("@drawable/ic_rango_em_dia", app.getAttributeNS(ANDROID_NS, "icon"))
        val services = manifestDoc.getElementsByTagName("service")
        val listener = (0 until services.length)
            .map { services.item(it) as Element }
            .firstOrNull { it.getAttributeNS(ANDROID_NS, "name") == ".messaging.WhatsAppNotificationService" }
            ?: error("WhatsAppNotificationService não está no manifesto")
        assertEquals("@string/notification_listener_label", listener.getAttributeNS(ANDROID_NS, "label"))
    }

    @Test fun `proguard rules keep Rango em Dia enums and ViewModel without referencing foreign classes`() {
        val proguard = File(moduleDir, "proguard-rules.pro").readText()
        for (expected in listOf(
            "-keepattributes SourceFile,LineNumberTable",
            "-keepnames class * extends java.lang.Throwable",
            "-keep class com.barberflow.app.contatos.ContatosFluxo",
            "-keep enum com.barberflow.app.messaging.RobotAlertKind { *; }",
            "-keep enum com.barberflow.app.activation.ActivationPlan { *; }",
            "-keep enum com.barberflow.app.messaging.OperationalIdentitySource { *; }",
            "-keep enum com.barberflow.app.clientesconversas.FiltroClientes { *; }",
            "-keep enum com.barberflow.app.adega.conversation.OrderStep { *; }",
            "-keep enum com.barberflow.app.adega.domain.OrderStatus { *; }",
            "-keep enum com.barberflow.app.cardapio.Recebimento { *; }",
            "-keep enum com.barberflow.app.ui.shell.MainTab { *; }",
        )) {
            assertTrue("regra R8 ausente: $expected", proguard.contains(expected))
        }
        for (foreign in listOf("BarbeariaSection", "AgendaViewMode", "RemarcarSheetStep", "com.barberflow.app.conversation.Step")) {
            assertFalse("regra R8 não pode citar classe do Salão: $foreign", proguard.contains(foreign))
        }
    }

    companion object {
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
