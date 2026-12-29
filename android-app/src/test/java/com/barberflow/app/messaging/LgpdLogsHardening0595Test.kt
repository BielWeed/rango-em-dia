package com.barberflow.app.messaging

import android.Manifest
import android.app.Application
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.ui.FreshSandboxRunner
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * Testes LGPD de cifragem em repouso em [BlindWindowNotice], [MessagingSettings] e logs sem PII:
 * - entries de [BlindWindowNotice] gravadas com `enc1:` (nunca nome em texto claro), migração de legado,
 *   fail-closed quando `encrypt()` devolve `null` e remoção segura em `esquecer`;
 * - `op_dismissed_confirmations` em [MessagingSettings] cifrado com `enc1:`, preservando `clientId`,
 *   migração de legado, fail-closed e `esquecerNomes`;
 * - catches de [FileDispatcherCacheStore.read] e [RobotWatchdog] emitem `Log.w` apenas com `simpleName` sem PII.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class LgpdLogsHardening0595Test {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app: Application get() = context as Application
    private val blindPrefs get() = context.getSharedPreferences(BlindWindowNotice.PREFS_FILE, Context.MODE_PRIVATE)
    private val safetyPrefs get() = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
    private val baseClock = 1_760_000_000_000L
    private val chatAna = "wa:" + "1".repeat(64)
    private val chatJoao = "wa:" + "2".repeat(64)

    @Before
    fun setup() {
        ShadowLog.clear()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        blindPrefs.edit().clear().commit()
        safetyPrefs.edit().clear().commit()
        BlindWindowNotice(context).clear()
        FileDispatcherCacheStore.clear(context)
    }

    @After
    fun teardown() {
        BlindWindowNotice(context).clear()
        FileDispatcherCacheStore.clear(context)
        blindPrefs.edit().clear().commit()
        safetyPrefs.edit().clear().commit()
        ShadowLog.clear()
    }

    @Test
    fun `BlindWindowNotice cifra entries em repouso e nunca grava nome em claro`() {
        val notice = BlindWindowNotice(context) { _, _ -> }
        assertTrue(notice.record(baseClock, chatAna, "Ana Paula da Silva"))

        val raw = blindPrefs.getString("entries", null)
        assertTrue("entries deve começar com enc1:", raw != null && raw.startsWith(BlindWindowNotice.ENCRYPTED_PREFIX))
        assertFalse(raw!!.contains("Ana Paula"))
        assertEquals(listOf(chatAna to "Ana Paula da Silva"), notice.readEntries())
    }

    @Test
    fun `BlindWindowNotice migra JSON legado em claro para cifrado na proxima gravacao`() {
        val legacy = JSONArray().put(JSONObject().put("id", chatAna).put("name", "Ana Legada")).toString()
        blindPrefs.edit()
            .putLong("window_from", baseClock)
            .putString("entries", legacy)
            .putBoolean("post_pending", false)
            .commit()

        val notice = BlindWindowNotice(context) { _, _ -> }
        assertEquals(listOf(chatAna to "Ana Legada"), notice.readEntries())

        assertTrue(notice.record(baseClock, chatJoao, "João Novo"))
        val raw = blindPrefs.getString("entries", null)!!
        assertTrue(raw.startsWith(BlindWindowNotice.ENCRYPTED_PREFIX))
        assertFalse(raw.contains("Ana Legada"))
        assertFalse(raw.contains("João Novo"))
        assertEquals(listOf(chatAna to "Ana Legada", chatJoao to "João Novo"), notice.readEntries())
    }

    @Test
    fun `BlindWindowNotice falha fechado quando encrypt devolve null e nao grava texto claro`() {
        val failingBox = object : SecretBox {
            override fun encrypt(plaintext: String): String? = null
            override fun decrypt(ciphertext: String): String = error("unused")
        }
        val notice = BlindWindowNotice(context, failingBox, notifier = { _, _ -> })

        assertFalse(notice.record(baseClock, chatAna, "Maria Sigilosa"))
        assertNull(blindPrefs.getString("entries", null))
        assertTrue(ShadowLog.getLogsForTag("BlindWindowNotice").any { it.type == Log.WARN && !it.msg.contains("Maria Sigilosa") })
    }

    @Test
    fun `BlindWindowNotice esquecer limpa armazenamento se recifragem falhar para nao deixar nome apagado`() {
        val okNotice = BlindWindowNotice(context) { _, _ -> }
        assertTrue(okNotice.record(baseClock, chatAna, "Ana Apagada"))
        assertTrue(okNotice.record(baseClock, chatJoao, "João Mantido"))

        val readOnlyBox = object : SecretBox {
            override fun encrypt(plaintext: String): String? = null
            override fun decrypt(ciphertext: String): String =
                BlindWindowNotice(context).readEntries().let { entries ->
                    JSONArray().apply { entries.forEach { (id, name) -> put(JSONObject().put("id", id).put("name", name)) } }.toString()
                }
        }
        BlindWindowNotice(context, readOnlyBox, notifier = { _, _ -> }).esquecer(chatAna)
        assertNull("se falhar ao recifrar em esquecer, limpa para não reter nome apagado", blindPrefs.getString("entries", null))
    }

    @Test
    fun `MessagingSettings cifra dismissedConfirmationWarnings com clientId e migra legado`() {
        val settings = MessagingSettings(context, now = { baseClock })
        assertTrue(
            settings.recordDismissedConfirmationWarning(
                message = respostaNaoEnviada("Carlos Cliente"),
                atEpochMs = baseClock,
                warnedOutboxIds = listOf("reply:ev1"),
                clientId = "cli-1",
            ),
        )
        val raw1 = safetyPrefs.getString("op_dismissed_confirmations", null)!!
        assertTrue(raw1.startsWith(MessagingSettings.DISMISSED_ENCRYPTED_PREFIX))
        assertFalse(raw1.contains("Carlos Cliente"))
        assertEquals(
            listOf(DismissedConfirmationWarning(respostaNaoEnviada("Carlos Cliente"), baseClock, "cli-1")),
            settings.dismissedConfirmationWarnings,
        )

        // Nova gravação gera IV diferente
        assertTrue(
            settings.recordDismissedConfirmationWarning(
                message = respostaNaoEnviada("Beatriz Cliente"),
                atEpochMs = baseClock + 1_000L,
                warnedOutboxIds = listOf("reply:ev2"),
                clientId = "cli-2",
            ),
        )
        val raw2 = safetyPrefs.getString("op_dismissed_confirmations", null)!!
        assertNotEquals(raw1, raw2)
        assertEquals(2, settings.dismissedConfirmationWarnings.size)

        // esquecerNomes remove nome de Carlos mantendo ciphertext cifrado
        settings.esquecerNomes(listOf("Carlos Cliente"))
        val rawAfterErase = safetyPrefs.getString("op_dismissed_confirmations", null)!!
        assertTrue(rawAfterErase.startsWith(MessagingSettings.DISMISSED_ENCRYPTED_PREFIX))
        assertFalse(rawAfterErase.contains("Carlos Cliente"))
        assertTrue(settings.dismissedConfirmationWarnings.any { it.message == respostaNaoEnviada(null) && it.clientId == "cli-1" })
    }

    @Test
    fun `MessagingSettings falha fechado ao gravar aviso se cifra indisponivel e le legado em claro`() {
        val legacy = JSONArray()
            .put(JSONObject().put("message", respostaNaoEnviada("Joana Legada")).put("recordedAt", baseClock).put("clientId", "c-leg"))
            .toString()
        safetyPrefs.edit().putString("op_dismissed_confirmations", legacy).commit()

        val settings = MessagingSettings(context, now = { baseClock })
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertEquals("c-leg", settings.dismissedConfirmationWarnings.single().clientId)

        val failingSettings = MessagingSettings(
            context,
            now = { baseClock },
            secretBox = object : SecretBox {
                override fun encrypt(plaintext: String): String? = null
                override fun decrypt(ciphertext: String): String = error("unused")
            },
        )
        assertFalse(failingSettings.recordUnsentConfirmationWarningIfNew("Segredo", listOf("reply:fail"), baseClock, "c-fail"))
        assertFalse("outboxId não deve ser marcado como avisado se falhou ao cifrar", failingSettings.isConfirmationWarningRecorded("reply:fail"))
    }

    @Test
    fun `FileDispatcherCacheStore read corrompido emite Log w com simpleName sem PII`() {
        val file = File(context.noBackupFilesDir, FileDispatcherCacheStore.FILE_NAME)
        file.parentFile?.mkdirs()
        file.writeText("{json-invalido-ClienteSigiloso", Charsets.UTF_8)

        val snapshot = FileDispatcherCacheStore.forContext(context).read()
        assertEquals(DispatcherCacheSnapshot.EMPTY, snapshot)
        assertFalse(file.exists())
        val logs = ShadowLog.getLogsForTag("DispatcherCacheStore")
        assertTrue(logs.any { it.type == Log.WARN && it.msg.contains("JSONException") && !it.msg.contains("ClienteSigiloso") })
    }
}
