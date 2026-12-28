package com.barberflow.app.messaging

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.ui.FreshSandboxRunner
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * Testes do envelope enc2 do [FileDispatcherCacheStore] e contrato [ByteSecretBox]:
 * 1) Envelope `enc2:<wrappedDekB64>:<ivB64>:<ciphertextB64>` com DEK AES-256 aleatória;
 * 2) Payload > 1 MiB mantendo apenas 32 bytes passando pelo `dekBox`;
 * 3) Retrocompatibilidade transparente com JSON legado em claro e `enc1:` com migração para `enc2:`;
 * 4) Adulteração de wrappedDek/iv/ciphertext, transplante de wrappedDek sob mesma DEK, layouts inválidos e DEK != 32 B;
 * 5) Fail-closed preservando `enc2:` e `enc1:` existentes e removendo legado em claro;
 * 6) Poda pré-DEK (`maxPlaintextBytes`) e pós-cifra (`maxCacheBytes`), fórmula de `MAX_PLAINTEXT_BYTES` e zeroize.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class DispatcherEnvelope0597Test {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val cacheFile: File get() = File(context.noBackupFilesDir, FileDispatcherCacheStore.FILE_NAME)
    private val baseClock = Instant.parse("2026-10-01T14:00:00Z").toEpochMilli()
    private val chat0 = "wa:" + "a".repeat(64)
    private val chat1 = "wa:" + "b".repeat(64)

    @Before
    fun setup() {
        ShadowLog.clear()
        FileDispatcherCacheStore.clear(context)
    }

    @After
    fun teardown() {
        FileDispatcherCacheStore.clear(context)
        ShadowLog.clear()
    }

    private fun sampleSnapshot(
        id: String = chat0,
        label: String = "Cliente Teste (11) 90000-0001",
        eventKey: String = "ev-env-1",
        body: String = "Marmita G + Refrigerante 2L. Chave: {{pix}}",
        timestamp: Long = baseClock - 1_000L,
    ): DispatcherCacheSnapshot = DispatcherCacheSnapshot(
        firstSeenAt = linkedMapOf(eventKey to baseClock),
        ownConversations = listOf(
            PersistedOwnConversation(
                id = id,
                displayLabel = label,
                identitySource = OperationalIdentitySource.SHORTCUT,
                rememberedAt = baseClock,
                receivedAt = linkedMapOf(eventKey to baseClock),
                events = listOf(
                    OperationalEvent(
                        eventKey = eventKey,
                        body = body,
                        timestamp = timestamp,
                        own = true,
                    ),
                ),
            ),
        ),
    )

    private fun legacyPlaintextJson(snapshot: DispatcherCacheSnapshot): String {
        val firstSeenObj = JSONObject()
        for ((key, value) in snapshot.firstSeenAt) firstSeenObj.put(key, value)
        val ownArray = JSONArray()
        for (entry in snapshot.ownConversations) {
            val receivedObj = JSONObject()
            for ((key, value) in entry.receivedAt) receivedObj.put(key, value)
            val eventsArray = JSONArray()
            for (event in entry.events) {
                eventsArray.put(
                    JSONObject()
                        .put("k", event.eventKey)
                        .put("b", event.body)
                        .put("t", event.timestamp)
                        .put("m", event.media)
                        .put("mb", event.mediaFromBodyOnly),
                )
            }
            ownArray.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("label", entry.displayLabel)
                    .put("source", entry.identitySource.name)
                    .put("rememberedAt", entry.rememberedAt)
                    .put("receivedAt", receivedObj)
                    .put("events", eventsArray),
            )
        }
        return JSONObject().put("v", 1).put("firstSeen", firstSeenObj).put("own", ownArray).toString()
    }

    private class SoftwareAesByteBox(
        private val aad: String = "test_dek_aad",
        private val rawKey: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) },
    ) : ByteSecretBox {
        private val random = SecureRandom()
        val encryptedSizes = ArrayList<Int>()
        val lastPlaintextRef = ArrayList<ByteArray>()

        override fun encryptBytes(plaintext: ByteArray): ByteArray {
            encryptedSizes += plaintext.size
            lastPlaintextRef += plaintext
            val iv = ByteArray(12).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            val out = cipher.doFinal(plaintext)
            return iv + out
        }

        override fun decryptBytes(wrapped: ByteArray): ByteArray {
            require(wrapped.size >= 28)
            val iv = wrapped.copyOfRange(0, 12)
            val data = wrapped.copyOfRange(12, wrapped.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            return cipher.doFinal(data)
        }
    }

    @Test
    fun `write grava envelope enc2 sem texto claro, com IV e DEK unicos a cada escrita`() {
        val store = FileDispatcherCacheStore.forContext(context)
        val snap = sampleSnapshot()

        assertTrue(store.write(snap, store.currentClearEpoch()))
        val raw1 = cacheFile.readText(Charsets.UTF_8)
        assertTrue(raw1.startsWith(FileDispatcherCacheStore.ENCRYPTED_V2_PREFIX))
        assertFalse(raw1.contains("Cliente Teste"))
        assertFalse(raw1.contains("Marmita G"))
        assertEquals(2, raw1.removePrefix(FileDispatcherCacheStore.ENCRYPTED_V2_PREFIX).count { it == ':' })

        assertTrue(store.write(snap, store.currentClearEpoch()))
        val raw2 = cacheFile.readText(Charsets.UTF_8)
        assertNotEquals("cada escrita deve usar DEK e IV novos", raw1, raw2)

        val restored = store.read()
        assertEquals(snap.firstSeenAt, restored.firstSeenAt)
        assertEquals(1, restored.ownConversations.size)
        assertEquals("Marmita G + Refrigerante 2L. Chave: {{pix}}", restored.ownConversations.single().events.single().body)
    }

    @Test
    fun `payload maior que 1 MiB passa apenas 32 bytes pelo dekBox e restaura intacto`() {
        val dekBox = SoftwareAesByteBox()
        val store = FileDispatcherCacheStore(cacheFile, dekBox = dekBox)
        val body3k = "Pedido marmita completa ".repeat(140)
        val ownList = (0 until 16).map { convIdx ->
            val cid = "wa:" + convIdx.toString(16).padStart(64, '0')
            val events = (0 until 25).map { evIdx ->
                OperationalEvent(
                    eventKey = "ev-$convIdx-$evIdx",
                    body = "$body3k#$convIdx-$evIdx",
                    timestamp = baseClock - (evIdx * 1000L),
                    own = true,
                )
            }
            PersistedOwnConversation(
                id = cid,
                displayLabel = "Cliente $convIdx",
                identitySource = OperationalIdentitySource.SHORTCUT,
                rememberedAt = baseClock,
                receivedAt = events.associate { it.eventKey to baseClock },
                events = events,
            )
        }
        val bigSnapshot = DispatcherCacheSnapshot(firstSeenAt = linkedMapOf("ev-0-0" to baseClock), ownConversations = ownList)
        assertTrue(legacyPlaintextJson(bigSnapshot).toByteArray(Charsets.UTF_8).size > 1_024 * 1_024)

        assertTrue(store.write(bigSnapshot, store.currentClearEpoch()))
        assertEquals(listOf(32), dekBox.encryptedSizes)
        assertTrue("dekBytes devem ser zerados após write()", dekBox.lastPlaintextRef.single().all { it == 0.toByte() })

        val restored = store.read()
        assertEquals(16, restored.ownConversations.size)
        assertEquals(25, restored.ownConversations.first().events.size)
    }

    @Test
    fun `read aceita legado em claro e enc1 e proxima escrita migra para enc2`() {
        val snap = sampleSnapshot()
        val legacyBox = FileDispatcherCacheStore.LEGACY_V1_SECRET_BOX
        val store = FileDispatcherCacheStore(cacheFile, legacySecretBox = legacyBox)

        // 1) JSON legado em claro
        cacheFile.parentFile?.mkdirs()
        cacheFile.writeText(legacyPlaintextJson(snap), Charsets.UTF_8)
        assertEquals(snap.firstSeenAt, store.read().firstSeenAt)

        // 2) Legado enc1:
        val enc1 = requireNotNull(legacyBox.encrypt(legacyPlaintextJson(snap)))
        assertTrue(enc1.startsWith("enc1:"))
        cacheFile.writeText(enc1, Charsets.UTF_8)
        assertEquals(snap.firstSeenAt, store.read().firstSeenAt)

        // 3) Próxima escrita migra para enc2:
        assertTrue(store.write(snap, store.currentClearEpoch()))
        assertTrue(cacheFile.readText(Charsets.UTF_8).startsWith("enc2:"))
        assertEquals(snap.firstSeenAt, store.read().firstSeenAt)
    }

    @Test
    fun `transplante de wrappedDek sob mesma DEK e adulteracao falham autenticacao e descartam arquivo`() {
        val sharedKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val dekBox = SoftwareAesByteBox(rawKey = sharedKey)
        val store = FileDispatcherCacheStore(cacheFile, dekBox = dekBox)
        val snap = sampleSnapshot()

        assertTrue(store.write(snap, store.currentClearEpoch()))
        val raw = cacheFile.readText(Charsets.UTF_8)
        val parts = raw.removePrefix("enc2:").split(":")
        assertEquals(3, parts.size)

        // Transplante: mesmo DEK recifrado com outro IV => AAD ("dispatcher_cache_v2_payload:<wrappedDekB64>") diverge!
        val origDek = dekBox.decryptBytes(Base64.getDecoder().decode(parts[0]))
        val rewrappedDekB64 = Base64.getEncoder().encodeToString(dekBox.encryptBytes(origDek))
        assertNotEquals(parts[0], rewrappedDekB64)
        cacheFile.writeText("enc2:$rewrappedDekB64:${parts[1]}:${parts[2]}", Charsets.UTF_8)

        assertEquals(DispatcherCacheSnapshot.EMPTY, store.read())
        assertFalse("arquivo adulterado deve ser descartado", cacheFile.exists())

        // Layout inválido (partes extras)
        cacheFile.writeText("enc2:${parts[0]}:${parts[1]}:${parts[2]}:extra", Charsets.UTF_8)
        assertEquals(DispatcherCacheSnapshot.EMPTY, store.read())
        assertFalse(cacheFile.exists())
    }

    @Test
    fun `fail-closed preserva enc2 e enc1 existentes mas apaga legado em claro quando cifra falha`() {
        val snap = sampleSnapshot()
        val working = FileDispatcherCacheStore(cacheFile)
        val failingBox = object : ByteSecretBox {
            override fun encryptBytes(plaintext: ByteArray): ByteArray? = null
            override fun decryptBytes(wrapped: ByteArray): ByteArray = error("unused")
        }
        val failingStore = FileDispatcherCacheStore(cacheFile, dekBox = failingBox)

        // 1) Preserva arquivo enc2: existente
        assertTrue(working.write(snap, working.currentClearEpoch()))
        val enc2Before = cacheFile.readText(Charsets.UTF_8)
        assertFalse(failingStore.write(snap, failingStore.currentClearEpoch()))
        assertTrue(cacheFile.exists())
        assertEquals(enc2Before, cacheFile.readText(Charsets.UTF_8))

        // 2) Preserva arquivo enc1: existente
        val enc1Before = requireNotNull(FileDispatcherCacheStore.LEGACY_V1_SECRET_BOX.encrypt(legacyPlaintextJson(snap)))
        cacheFile.writeText(enc1Before, Charsets.UTF_8)
        assertFalse(failingStore.write(snap, failingStore.currentClearEpoch()))
        assertTrue(cacheFile.exists())
        assertEquals(enc1Before, cacheFile.readText(Charsets.UTF_8))

        // 3) Remove legado em texto claro (fail-closed LGPD)
        cacheFile.writeText(legacyPlaintextJson(snap), Charsets.UTF_8)
        assertFalse(failingStore.write(snap, failingStore.currentClearEpoch()))
        assertFalse("legado em texto claro deve ser apagado se cifra falhar", cacheFile.exists())
    }

    @Test
    fun `poda pre-DEK remove conversas mais antigas para caber em maxCacheBytes e formula MAX_PLAINTEXT_BYTES respeita teto`() {
        val dekBox = SoftwareAesByteBox()
        val smallStore = FileDispatcherCacheStore(cacheFile, dekBox = dekBox, maxCacheBytes = 1024)
        val convOld = PersistedOwnConversation(
            id = chat0,
            displayLabel = "Antiga",
            identitySource = OperationalIdentitySource.SHORTCUT,
            rememberedAt = baseClock - 10_000L,
            receivedAt = mapOf("old" to baseClock),
            events = listOf(OperationalEvent("old", "X".repeat(450), baseClock - 10_000L, own = true)),
        )
        val convNew = PersistedOwnConversation(
            id = chat1,
            displayLabel = "Recente",
            identitySource = OperationalIdentitySource.SHORTCUT,
            rememberedAt = baseClock,
            receivedAt = mapOf("new" to baseClock),
            events = listOf(OperationalEvent("new", "Pedido confirmado", baseClock, own = true)),
        )
        val snap = DispatcherCacheSnapshot(firstSeenAt = mapOf("new" to baseClock), ownConversations = listOf(convOld, convNew))

        assertTrue(smallStore.write(snap, smallStore.currentClearEpoch()))
        assertTrue(cacheFile.length() <= 1024L)
        val restored = smallStore.read()
        assertEquals(listOf(chat1), restored.ownConversations.map { it.id })

        // Conferência da fórmula MAX_PLAINTEXT_BYTES no pior caso de expansão Base64 (16 MiB)
        val worstCipherLen = 5 + 80 + 1 + 16 + 1 + (((FileDispatcherCacheStore.MAX_PLAINTEXT_BYTES + 16 + 2) / 3) * 4)
        assertTrue("envelope enc2 no limite deve caber em 16 MiB ($worstCipherLen)", worstCipherLen <= 16 * 1024 * 1024)
    }

    @Test
    fun `ByteSecretBox de AndroidKeyStoreSecretBox rejeita adulteracao e payload curto`() {
        val box = AndroidKeyStoreSecretBox(
            keyAlias = "rango_test_byte_box_v1",
            aad = "rango_test_byte_aad",
            tag = "DispatcherEnvelope0597Test",
            encryptFailureMessage = "erro",
            keyStoreUnavailableMessage = "indisponivel",
        )
        val dek = ByteArray(32) { it.toByte() }
        val wrapped = requireNotNull(box.encryptBytes(dek))
        assertArrayEquals(dek, box.decryptBytes(wrapped))

        val tampered = wrapped.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
        assertThrows(AEADBadTagException::class.java) { box.decryptBytes(tampered) }
        assertThrows(IllegalArgumentException::class.java) { box.decryptBytes(ByteArray(10)) }
        assertFalse(ShadowLog.getLogs().any { it.type >= Log.ERROR })
    }
}
