package com.barberflow.app.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserHandle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPendingIntent

/** Robolectric 4.14 does not shadow this Binder-backed PendingIntent method. */
@Implements(PendingIntent::class)
class OperationalPendingIntentShadow : ShadowPendingIntent() {
    @Implementation fun getCreatorUserHandle(): UserHandle = android.os.Process.myUserHandle()
    var suppliedContext: Context? = null
    @Implementation
    public override fun send(context: Context?, code: Int, intent: Intent?) {
        suppliedContext = checkNotNull(context)
        super.send(context, code, intent)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OperationalPendingIntentShadow::class])
class OperationalNotificationParserTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val self get() = person("Loja", "self")
    private val peer get() = person("Cliente", "peer")
    private fun person(name: String, key: String? = null, uri: String? = null): Person =
        Person.Builder().setName(name).setKey(key).setUri(uri).build()
    private fun message(body: String, at: Long, sender: Person? = peer) = Notification.MessagingStyle.Message(body, at, sender)
    private fun notification(
        messages: List<Notification.MessagingStyle.Message> = listOf(message("oi", 1000)),
        shortcut: String? = "chat", group: Boolean = false, user: Person = self,
    ): Notification {
        val style = Notification.MessagingStyle(user).setGroupConversation(group)
        messages.forEach { style.addMessage(it) }
        return Notification.Builder(context, "test").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId(shortcut).setStyle(style).build()
    }
    private fun parse(value: Notification, profile: Long = 7, pkg: String = "com.whatsapp.w4b") =
        OperationalNotificationParser.parse(pkg, profile, value)
    private fun requireBatch(value: Notification, profile: Long = 7): OperationalBatch {
        val parsed = parse(value, profile)
        assertNotNull("Expected eligible operational notification", parsed)
        return parsed!!
    }

    @Test fun `ordered batch includes own messages without treating them as inbound`() {
        val result = requireBatch(notification(listOf(message("terceiro", 3000), message("primeiro", 1000),
            message("resposta", 2000, null), message("manual", 2000, self))))
        assertEquals(listOf("primeiro", "resposta", "manual", "terceiro"), result.events.map { it.body })
        assertEquals(listOf(false, true, true, false), result.events.map { it.own })
        assertTrue(result.identityHash.matches(Regex("wa:[a-f0-9]{64}")))
        assertEquals(OperationalIdentitySource.SHORTCUT, result.identitySource)
    }

    @Test fun `display name changes do not change conversation or event identity`() {
        val first = requireBatch(notification())
        val renamed = requireBatch(notification(listOf(message("oi", 1000, person("Outro nome", "peer")))))
        assertEquals(first.identityHash, renamed.identityHash)
        assertEquals(first.events.single().eventKey, renamed.events.single().eventKey)
        assertEquals("Outro nome", renamed.displayLabel)
        assertNotEquals(first.identityHash, requireBatch(notification(), profile = 8).identityHash)
    }

    @Test fun `person key then uri are fallback identities but names never are`() {
        val byKey = requireBatch(notification(shortcut = null))
        assertEquals(OperationalIdentitySource.PERSON_KEY, byKey.identitySource)
        val byUri = requireBatch(notification(listOf(message("oi", 1000, person("Cliente", uri = "tel:+5511999999999"))), shortcut = null))
        assertEquals(OperationalIdentitySource.PERSON_URI, byUri.identitySource)
        assertNotEquals(byKey.identityHash, byUri.identityHash)
        assertNull(parse(notification(listOf(message("oi", 1000, person("Cliente"))), shortcut = null)))
    }

    @Test fun `same display name never merges peers and ambiguous batch is refused`() {
        val other = person("Cliente", "other")
        assertNotEquals(requireBatch(notification(shortcut = null)).identityHash,
            requireBatch(notification(listOf(message("oi", 1000, other)), shortcut = null)).identityHash)
        assertNull(parse(notification(listOf(message("oi", 1000), message("oi", 2000, other)))))
    }

    @Test fun `new contact without key or uri is accepted only through the chat shortcut`() {
        val anonymous = person("Joao Vitor")
        val batch = requireBatch(notification(listOf(message("Opa", 1000, anonymous)), shortcut = "90873639526453@lid"))
        assertEquals(OperationalIdentitySource.SHORTCUT, batch.identitySource)
        assertEquals("Joao Vitor", batch.displayLabel)
        assertEquals(listOf(false), batch.events.map { it.own })
        // Own messages keep being recognized through the self identity in the same chat.
        val mixed = requireBatch(notification(listOf(message("Opa", 1000, anonymous), message("resposta", 2000, self)),
            shortcut = "90873639526453@lid"))
        assertEquals(listOf(false, true), mixed.events.map { it.own })
        assertEquals(batch.identityHash, mixed.identityHash)
    }

    @Test fun `anonymous sender stays refused when the chat or our own messages cannot be told apart`() {
        val anonymous = person("Joao Vitor")
        assertNull(parse(notification(listOf(message("Opa", 1000, anonymous)), shortcut = null)))
        assertNull(parse(notification(listOf(message("Opa", 1000, anonymous), message("oi", 2000)), shortcut = "chat")))
        assertNull(parse(notification(listOf(message("Opa", 1000, anonymous), message("oi", 2000, person("Maria"))), shortcut = "chat")))
        assertNull(parse(notification(listOf(message("Opa", 1000, anonymous), message("Qual seu nome?", 2000, person("Você"))), shortcut = "chat")))
        assertNull(parse(notification(listOf(message("Opa", 1000, Person.Builder().build())), shortcut = "chat")))
        assertNull(parse(notification(listOf(message("Opa", 1000, person(" "))), shortcut = "chat")))
        val selfWithoutIdentityOrName = Notification.MessagingStyle(person(" ")).addMessage(message("Opa", 1000, anonymous))
        assertNull(parse(Notification.Builder(context, "test").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId("chat").setStyle(selfWithoutIdentityOrName).build()))
    }

    @Test fun `self without key or uri still accepts anonymous customer via shortcut`() {
        val selfNamedOnly = person("Você")
        val customer = person("+55 34 9999-0000")
        val batch = requireBatch(notification(
            messages = listOf(message("Opa", 1000, customer)),
            shortcut = "90873639526453@lid",
            user = selfNamedOnly,
        ))
        assertEquals(OperationalIdentitySource.SHORTCUT, batch.identitySource)
        assertEquals("+55 34 9999-0000", batch.displayLabel)
        assertEquals(listOf("Opa"), batch.events.map { it.body })
        assertEquals(listOf(false), batch.events.map { it.own })
    }

    @Test fun `self without key recognizes own reply matching self name alongside anonymous customer`() {
        val selfNamedOnly = person("Você")
        val customer = person("+55 34 9999-0000")
        val reply = person("Você")
        val batch = requireBatch(notification(
            messages = listOf(message("Opa", 1000, customer), message("Olá, tudo bem?", 2000, reply)),
            shortcut = "90873639526453@lid",
            user = selfNamedOnly,
        ))
        assertEquals(OperationalIdentitySource.SHORTCUT, batch.identitySource)
        assertEquals("+55 34 9999-0000", batch.displayLabel)
        assertEquals(listOf("Opa", "Olá, tudo bem?"), batch.events.map { it.body })
        assertEquals(listOf(false, true), batch.events.map { it.own })
    }

    @Test fun `self without key and without usable name refuses anonymous customer`() {
        val customer = person("+55 34 9999-0000")
        val blankSelf = notification(
            messages = listOf(message("Opa", 1000, customer)),
            shortcut = "90873639526453@lid",
            user = person(" "),
        )
        assertNull(parse(blankSelf))
        val namelessSelf = notification(
            messages = listOf(message("Opa", 1000, customer)),
            shortcut = "90873639526453@lid",
            user = person("Você"),
        ).apply {
            extras.putParcelable(Notification.EXTRA_MESSAGING_PERSON, Person.Builder().build())
            extras.remove(Notification.EXTRA_SELF_DISPLAY_NAME)
        }
        assertNull(parse(namelessSelf))
    }

    @Test fun `self without key recognizes own reply alongside saved contact with key`() {
        val selfNamedOnly = person("Você")
        val reply = person("Você")
        val batch = requireBatch(notification(
            messages = listOf(message("Oi", 1000, peer), message("Tudo certo", 2000, reply)),
            shortcut = "90873639526453@lid",
            user = selfNamedOnly,
        ))
        assertEquals(OperationalIdentitySource.SHORTCUT, batch.identitySource)
        assertEquals("Cliente", batch.displayLabel)
        assertEquals(listOf("Oi", "Tudo certo"), batch.events.map { it.body })
        assertEquals(listOf(false, true), batch.events.map { it.own })
        val withoutShortcut = requireBatch(notification(
            messages = listOf(message("Oi", 1000, peer), message("Tudo certo", 2000, reply)),
            shortcut = null,
            user = selfNamedOnly,
        ))
        assertEquals(OperationalIdentitySource.PERSON_KEY, withoutShortcut.identitySource)
        assertEquals(listOf(false, true), withoutShortcut.events.map { it.own })
    }

    @Test fun `anonymous sender named like self without key is treated as own with no customer message`() {
        val selfNamedOnly = person("Você")
        val sameNameSender = person("Você")
        val batch = requireBatch(notification(
            messages = listOf(message("Opa", 1000, sameNameSender)),
            shortcut = "90873639526453@lid",
            user = selfNamedOnly,
        ))
        assertEquals(OperationalIdentitySource.SHORTCUT, batch.identitySource)
        assertEquals("Conversa", batch.displayLabel)
        assertEquals(1, batch.events.size)
        assertTrue(batch.events.single().own)
        assertTrue(batch.events.none { !it.own })
        assertNull(parse(notification(
            messages = listOf(message("Opa", 1000, sameNameSender)),
            shortcut = null,
            user = selfNamedOnly,
        )))
    }

    @Test fun `self with key recognizes keyless reply named like self`() {
        val selfWithKey = person("Você", "self")
        val customer = person("Eu Msm", "peer")
        val reply = person("Você")
        val batch = requireBatch(notification(
            messages = listOf(message("Oi", 1000, customer), message("Tudo certo", 2000, reply)),
            shortcut = "90873639526453@lid",
            user = selfWithKey,
        ))
        assertEquals(OperationalIdentitySource.SHORTCUT, batch.identitySource)
        assertEquals("Eu Msm", batch.displayLabel)
        assertEquals(listOf("Oi", "Tudo certo"), batch.events.map { it.body })
        assertEquals(listOf(false, true), batch.events.map { it.own })
        val withoutShortcut = requireBatch(notification(
            messages = listOf(message("Oi", 1000, customer), message("Tudo certo", 2000, reply)),
            shortcut = null,
            user = selfWithKey,
        ))
        assertEquals(OperationalIdentitySource.PERSON_KEY, withoutShortcut.identitySource)
        assertEquals("Eu Msm", withoutShortcut.displayLabel)
        assertEquals(listOf(false, true), withoutShortcut.events.map { it.own })
        val ownOnly = requireBatch(notification(
            messages = listOf(message("Tudo certo", 2000, reply)),
            shortcut = "90873639526453@lid",
            user = selfWithKey,
        ))
        assertEquals(OperationalIdentitySource.SHORTCUT, ownOnly.identitySource)
        assertEquals("Conversa", ownOnly.displayLabel)
        assertEquals(listOf(true), ownOnly.events.map { it.own })
        assertNull(parse(notification(
            messages = listOf(message("Tudo certo", 2000, reply)),
            shortcut = null,
            user = selfWithKey,
        )))
    }

    @Test fun `self with key refuses anonymous sender without shortcut`() {
        val selfWithKey = person("Você", "self")
        val anonymous = person("Eu Msm")
        assertNull(parse(notification(
            messages = listOf(message("Oi", 1000, anonymous)),
            shortcut = null,
            user = selfWithKey,
        )))
    }

    @Test fun `unsafe envelope and malformed messages are rejected`() {
        assertNull(parse(notification(), pkg = "com.whatsapp"))
        assertNull(parse(notification(), profile = -1))
        assertNull(parse(notification(group = true)))
        assertNull(parse(notification().apply { flags = flags or Notification.FLAG_GROUP_SUMMARY }))
        assertNull(parse(Notification()))
        assertNull(parse(notification(listOf(message("oi", 0)))))
        assertNull(parse(notification(listOf(message(" ", 1000)))))
        assertNull(parse(notification(listOf(message("oi", 1000), message("bad", 2000, person("Unknown"))))))
    }

    @Test fun `oversized payload and batch are refused instead of truncated`() {
        assertNull(parse(notification(listOf(message("x".repeat(4097), 1000)))))
        // The Android builder may retain only 25. Exercise an oversized incoming extras payload directly.
        val oversized = notification((1..25).map { message("m$it", it.toLong()) })
        val payload = oversized.extras.getParcelableArray(Notification.EXTRA_MESSAGES)!!
        oversized.extras.putParcelableArray(Notification.EXTRA_MESSAGES, payload + payload.first())
        assertNull(parse(oversized))
        assertNull(parse(notification(shortcut = "x".repeat(1025))))
        assertNotNull(parse(notification((1..25).map { message("m$it", it.toLong()) })))
    }

    @Test fun `oversized own message is kept truncated as own speech and never drops the client message`() {
        val you = person("Você")
        val customer = person("+55 34 9999-0000")
        val own5000 = "R".repeat(5000)

        // Fala própria de 5000 sem chave + "1" do cliente: a fala do dono segue cortada (own) e o "1" segue do cliente.
        val keylessBatch = requireBatch(
            notification(
                messages = listOf(message(own5000, 1000, you), message("1", 2000, customer)),
                shortcut = "90873639526453@lid",
                user = you,
            ),
        )
        assertEquals("+55 34 9999-0000", keylessBatch.displayLabel)
        assertEquals(listOf(true, false), keylessBatch.events.map { it.own })
        assertEquals("1", keylessBatch.events.last().body)
        assertTrue(keylessBatch.events.first().body.length <= 4096)

        for (sender in listOf(self, null)) {
            val batch = requireBatch(notification(listOf(message(own5000, 1000, sender), message("1", 2000, peer))))
            assertEquals(listOf(true, false), batch.events.map { it.own })
            assertEquals("1", batch.events.last().body)
            assertTrue(batch.events.first().body.length <= 4096)
        }
    }

    @Test fun `oversized client message is skipped without dropping siblings and alone returns null without crashing`() {
        val client5000 = "C".repeat(5000)

        // Mensagem gigante do cliente sozinha não quebra e devolve null.
        assertNull(parse(notification(listOf(message(client5000, 1000, peer)))))

        // Mensagem gigante do cliente no meio do lote é descartada, mas as mensagens curtas do cliente ficam intactas.
        val mixed = requireBatch(
            notification(
                listOf(
                    message("oi", 1000, peer),
                    message(client5000, 2000, peer),
                    message("1", 3000, peer),
                ),
            ),
        )
        assertEquals(listOf("oi", "1"), mixed.events.map { it.body })
        assertEquals(listOf(false, false), mixed.events.map { it.own })

        // Segurança mantida: lote ambíguo com outro remetente continua recusado mesmo se a mensagem dele passar de 4096.
        val other = person("Outro", "other")
        assertNull(parse(notification(listOf(message(client5000, 1000, other), message("1", 2000, peer)))))
    }

    @Test fun `the 4096 limit is exact for the client and for the owner, and a skipped client message never changes who the batch belongs to`() {
        // Cliente: 4096 passa inteira; 4097 é pulada sozinha e a irmã curta segue.
        val atLimit = "a".repeat(4096)
        val keptAtLimit = requireBatch(notification(listOf(message(atLimit, 1000, peer), message("1", 2000, peer))))
        assertEquals(listOf(atLimit, "1"), keptAtLimit.events.map { it.body })
        val skippedOver = requireBatch(notification(listOf(message("a".repeat(4097), 1000, peer), message("1", 2000, peer))))
        assertEquals(listOf("1"), skippedOver.events.map { it.body })

        // Dono: 4096 passa inteira (sem reticências); 4097 vira 4096 terminando em "…" e continua sendo fala do dono.
        val ownAtLimit = requireBatch(notification(listOf(message(atLimit, 1000, self), message("1", 2000, peer))))
        assertEquals(atLimit, ownAtLimit.events.first().body)
        assertTrue(ownAtLimit.events.first().own)
        val ownOver = requireBatch(notification(listOf(message("a".repeat(4097), 1000, self), message("1", 2000, peer))))
        assertEquals(4096, ownOver.events.first().body.length)
        assertTrue(ownOver.events.first().body.endsWith("…"))
        assertTrue("fala do dono cortada continua sendo do dono", ownOver.events.first().own)
        assertFalse(ownOver.events.last().own)

        // A mensagem pulada continua contando para a identidade: com ela vinda de outro remetente, o lote segue ambíguo.
        val other = person("Outro", "other")
        assertNull(parse(notification(listOf(message("a".repeat(4097), 1000, other), message("1", 2000, peer)))))

        // Só fala do dono gigante, sem nenhuma do cliente e sem atalho: continua recusado (não há como saber de quem é a conversa).
        assertNull(parse(notification(listOf(message("a".repeat(5000), 1000, self)), shortcut = null)))
    }

    @Test fun `duplicate events collapse and own only batch requires shortcut`() {
        assertEquals(1, requireBatch(notification(listOf(message("oi", 1000), message("oi", 1000)))).events.size)
        assertTrue(requireBatch(notification(listOf(message("manual", 1000, null)))).events.single().own)
        assertNull(parse(notification(listOf(message("manual", 1000, null)), shortcut = null)))
    }

    private fun actionNotification(semantic: Int = Notification.Action.SEMANTIC_ACTION_REPLY,
        freeForm: Boolean = true, creator: String = "com.whatsapp.w4b"): Notification {
        val pending = PendingIntent.getBroadcast(context, semantic + creator.hashCode(),
            Intent("test.operational.$creator.$semantic"), PendingIntent.FLAG_UPDATE_CURRENT)
        shadowOf(pending).setCreatorPackage(creator)
        assertEquals(creator, pending.creatorPackage)
        val input = RemoteInput.Builder("reply").setAllowFreeFormInput(freeForm).setChoices(arrayOf("Sim")).build()
        val action = Notification.Action.Builder(null, "Responder", pending)
            .setSemanticAction(semantic).addRemoteInput(input).build()
        return Notification.Builder(context, "test").addAction(action).build()
    }

    @Test fun `reply requires semantic reply and matching creator profile and package`() {
        val value = actionNotification()
        assertNotNull(OperationalNotificationParser.replyAction("com.whatsapp.w4b", 7, value) { 7 })
        assertNull(OperationalNotificationParser.replyAction("com.whatsapp.w4b", 7, value) { 8 })
        assertNull(OperationalNotificationParser.replyAction("com.whatsapp.w4b", -1, value) { -1 })
        assertNull(OperationalNotificationParser.replyAction("com.whatsapp", 7, value) { 7 })
        assertNull(OperationalNotificationParser.replyAction("com.whatsapp.w4b", 7, actionNotification(creator = "other.app")) { 7 })
        assertNull(OperationalNotificationParser.replyAction("com.whatsapp.w4b", 7, actionNotification(semantic = 0)) { 7 })
        assertNull(OperationalNotificationParser.replyAction("com.whatsapp.w4b", 7, actionNotification(freeForm = false)) { 7 })
    }

    @Test fun `media attachments and whatsapp markers or deleted messages are flagged as non text`() {
        val withMime = Notification.MessagingStyle.Message("Olha esse corte", 1000, peer)
            .setData("image/jpeg", Uri.parse("content://com.whatsapp.w4b/media/1"))
        val emptyTextWithMime = Notification.MessagingStyle.Message("", 1001, peer)
            .setData("audio/ogg", Uri.parse("content://com.whatsapp.w4b/media/2"))
        val ownPhoto = Notification.MessagingStyle.Message("📷 Foto", 1002, self)
            .setData("image/jpeg", Uri.parse("content://com.whatsapp.w4b/media/3"))
        val mimeBatch = requireBatch(notification(listOf(withMime, emptyTextWithMime, ownPhoto)))
        assertEquals(3, mimeBatch.events.size)
        assertTrue(mimeBatch.events[0].media)
        assertFalse(mimeBatch.events[0].own)
        assertTrue(mimeBatch.events[1].media)
        assertTrue(mimeBatch.events[1].body.isNotBlank())
        assertTrue(mimeBatch.events[2].media)
        assertTrue(mimeBatch.events[2].own)

        val nonTextMarkers = listOf(
            "📷 Foto",
            "  \uFE0F📷 Foto",
            "📷\uFE0F Foto",
            "🎥 Vídeo",
            "🎤 Mensagem de voz",
            "🎵 Áudio",
            "💟 Figurinha",
            "📄 comprovante.pdf",
            "📍 Localização",
            "👤 Carlos",
            "GIF",
            "🚫 Mensagem apagada",
            "Esta mensagem foi apagada",
            "Você apagou esta mensagem",
        )
        nonTextMarkers.forEachIndexed { idx, marker ->
            val parsed = requireBatch(notification(listOf(message(marker, 2000L + idx))))
            assertTrue("Esperava media=true para marcador '$marker'", parsed.events.single().media)
            assertFalse(parsed.events.single().own)
        }

        val plainTexts = listOf("Oi", "Foto", "1", "👍", "😀✂️")
        plainTexts.forEachIndexed { idx, text ->
            val parsed = requireBatch(notification(listOf(message(text, 3000L + idx))))
            assertFalse("Texto comum '$text' não deve ser marcado como mídia", parsed.events.single().media)
        }
    }

    @Test fun `media from body only is set when the marker text has no attachment and never for a real attachment`() {
        val markerOnly = requireBatch(notification(listOf(message("📍 Localização", 1000, self)))).events.single()
        assertTrue(markerOnly.media)
        assertTrue("marcador sem anexo vem só do texto", markerOnly.mediaFromBodyOnly)

        val withMime = Notification.MessagingStyle.Message("📍 Localização", 1001, self)
            .setData("image/jpeg", Uri.parse("content://com.whatsapp.w4b/media/9"))
        val real = requireBatch(notification(listOf(withMime))).events.single()
        assertTrue(real.media)
        assertFalse("anexo de verdade nunca é só texto", real.mediaFromBodyOnly)

        val emptyTextMime = Notification.MessagingStyle.Message("", 1002, self)
            .setData("audio/ogg", Uri.parse("content://com.whatsapp.w4b/media/10"))
        assertFalse(requireBatch(notification(listOf(emptyTextMime))).events.single().mediaFromBodyOnly)

        val text = requireBatch(notification(listOf(message("Oi", 1003, self)))).events.single()
        assertFalse(text.media)
        assertFalse(text.mediaFromBodyOnly)
    }

    @Test @Config(sdk = [26]) fun `android without semantic reply metadata fails closed`() {
        val pending = PendingIntent.getBroadcast(context, 1, Intent("old.android"), PendingIntent.FLAG_UPDATE_CURRENT)
        val action = Notification.Action.Builder(null, "Responder", pending)
            .addRemoteInput(RemoteInput.Builder("reply").build()).build()
        val value = Notification.Builder(context, "test").addAction(action).build()
        assertNull(OperationalNotificationParser.replyAction("com.whatsapp.w4b", 7, value) { 7 })
    }

    @Test fun `media kind classifies every whatsapp marker`() {
        val cases = listOf(
            "📷 Foto" to MediaKind.IMAGE,
            "📷 Photo" to MediaKind.IMAGE,
            "📷 Imagem" to MediaKind.IMAGE,
            "📷 Image" to MediaKind.IMAGE,
            "📷\uFE0F Foto" to MediaKind.IMAGE,
            "📷 Olha a geladeira" to MediaKind.IMAGE_WITH_CAPTION,
            "🎤 Mensagem de voz" to MediaKind.AUDIO,
            "🎵 Áudio" to MediaKind.AUDIO,
            "💟 Figurinha" to MediaKind.STICKER,
            "📍 Localização" to MediaKind.LOCATION,
            "  \uFE0F📍 Localização" to MediaKind.LOCATION,
            "📄 comprovante.pdf" to MediaKind.DOCUMENT,
            "🎥 Vídeo" to MediaKind.OTHER,
            "GIF" to MediaKind.OTHER,
            "👤 Carlos" to MediaKind.OTHER,
            "🚫 Mensagem apagada" to MediaKind.DELETED,
            "Esta mensagem foi apagada" to MediaKind.DELETED,
            "Oi" to MediaKind.TEXT,
            "Foto" to MediaKind.TEXT,
            "1" to MediaKind.TEXT,
        )
        cases.forEachIndexed { idx, (marker, expected) ->
            val event = requireBatch(notification(listOf(message(marker, 1000L + idx)))).events.single()
            assertEquals("Expected $expected for '$marker'", expected, event.mediaKind)
        }
    }

    @Test fun `media kind reads attachment mime`() {
        val cases = listOf(
            Triple("image/jpeg", "Olha esse corte", MediaKind.IMAGE_WITH_CAPTION),
            Triple("image/jpeg", "", MediaKind.IMAGE),
            Triple("image/webp", "", MediaKind.STICKER),
            Triple("audio/ogg", "", MediaKind.AUDIO),
            Triple("application/pdf", "", MediaKind.DOCUMENT),
            Triple("video/mp4", "", MediaKind.OTHER),
        )
        cases.forEachIndexed { idx, (mime, text, expected) ->
            val attachment = message(text, 2000L + idx)
                .setData(mime, Uri.parse("content://com.whatsapp.w4b/media/${idx + 1}"))
            val event = requireBatch(notification(listOf(attachment))).events.single()
            assertTrue("Expected media=true for mime '$mime'", event.media)
            assertEquals("Expected $expected for mime '$mime' text '$text'", expected, event.mediaKind)
        }
    }

    @Test fun `media flag is unchanged and agrees with media kind`() {
        val markers = listOf(
            "📷 Foto",
            "📷 Photo",
            "📷 Olha a geladeira",
            "🎤 Mensagem de voz",
            "🎵 Áudio",
            "💟 Figurinha",
            "📍 Localização",
            "  \uFE0F📍 Localização",
            "📄 comprovante.pdf",
            "🎥 Vídeo",
            "GIF",
            "👤 Carlos",
            "🚫 Mensagem apagada",
            "Esta mensagem foi apagada",
            "Oi",
            "Foto",
            "1",
        )
        markers.forEachIndexed { idx, marker ->
            val ev = requireBatch(notification(listOf(message(marker, 3000L + idx)))).events.single()
            assertEquals("Invariant broken for '$marker'", ev.mediaKind != MediaKind.TEXT, ev.media)
        }

        val attachments = listOf(
            "image/jpeg" to "Olha esse corte",
            "image/jpeg" to "",
            "image/webp" to "",
            "audio/ogg" to "",
            "application/pdf" to "",
            "video/mp4" to "",
        )
        attachments.forEachIndexed { idx, (mime, text) ->
            val msg = message(text, 4000L + idx)
                .setData(mime, Uri.parse("content://com.whatsapp.w4b/media/${100 + idx}"))
            val ev = requireBatch(notification(listOf(msg))).events.single()
            assertEquals("Invariant broken for '$mime'/'$text'", ev.mediaKind != MediaKind.TEXT, ev.media)
        }

        assertEquals(MediaKind.TEXT, OperationalEvent("k1", "oi", 1000L, false).mediaKind)
        assertEquals(MediaKind.OTHER, OperationalEvent("k2", "x", 1000L, false, true).mediaKind)
        assertThrows(IllegalArgumentException::class.java) {
            OperationalEvent("k3", "oi", 1000L, false, media = false, mediaKind = MediaKind.IMAGE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OperationalEvent("k4", "x", 1000L, false, media = true, mediaKind = MediaKind.TEXT)
        }
    }

    @Test fun `event key does not depend on media kind`() {
        val plain = requireBatch(notification(listOf(message("Oi", 1000L)))).events.single()
        val repeated = requireBatch(notification(listOf(message("Oi", 1000L)))).events.single()
        assertEquals(plain.eventKey, repeated.eventKey)

        val textAsAttachment = requireBatch(
            notification(
                listOf(
                    message("Oi", 1000L).setData("video/mp4", Uri.parse("content://com.whatsapp.w4b/media/200")),
                ),
            ),
        ).events.single()
        assertEquals(MediaKind.TEXT, plain.mediaKind)
        assertEquals(MediaKind.OTHER, textAsAttachment.mediaKind)
        assertEquals(plain.eventKey, textAsAttachment.eventKey)

        val photoMarker = requireBatch(notification(listOf(message("📷 Foto", 1000L)))).events.single()
        val stickerWithPhotoText = requireBatch(
            notification(
                listOf(
                    message("📷 Foto", 1000L).setData("image/webp", Uri.parse("content://com.whatsapp.w4b/media/201")),
                ),
            ),
        ).events.single()
        assertEquals(MediaKind.IMAGE, photoMarker.mediaKind)
        assertEquals(MediaKind.STICKER, stickerWithPhotoText.mediaKind)
        assertEquals(photoMarker.eventKey, stickerWithPhotoText.eventKey)
    }

    @Test fun `detected phone comes from whatsapp jid shortcut`() {
        val jid = "5534999990000@s.whatsapp.net"
        val batch = requireBatch(notification(shortcut = jid))
        assertEquals("5534999990000", batch.detectedPhone)
        assertEquals(OperationalIdentitySource.SHORTCUT, batch.identitySource)

        val differentPeer = requireBatch(
            notification(
                listOf(message("oi", 1000L, person("+55 11 98888-7777", "peer", uri = "tel:+5521977776666"))),
                shortcut = jid,
            ),
        )
        assertEquals(batch.identityHash, differentPeer.identityHash)
        assertEquals("5534999990000", differentPeer.detectedPhone)
    }

    @Test fun `whatsapp jid is already international and never gains the brazil prefix`() {
        // A JID carries the full country code; a foreign customer must not be turned into a Brazilian number.
        mapOf(
            "14155551234@s.whatsapp.net" to "14155551234",   // EUA, 11 dígitos
            "351912345678@s.whatsapp.net" to "351912345678", // Portugal, 12 dígitos
            "5511988887777@s.whatsapp.net" to "5511988887777",
        ).forEach { (jid, expected) ->
            assertEquals("Expected $expected for $jid", expected, requireBatch(notification(shortcut = jid)).detectedPhone)
        }
        // Not a phone-shaped JID: falls through to the remaining sources (here none), never invents digits.
        listOf("abc@s.whatsapp.net", "123@s.whatsapp.net", "1234567890123456@s.whatsapp.net").forEach { jid ->
            assertNull("JID '$jid' must not yield a phone", requireBatch(notification(shortcut = jid)).detectedPhone)
        }
    }

    @Test fun `lid shortcut never yields a phone`() {
        val batch = requireBatch(
            notification(
                listOf(message("oi", 1000L, person("Joao Vitor", "peer"))),
                shortcut = "90873639526453@lid",
            ),
        )
        assertNull(batch.detectedPhone)
    }

    @Test fun `phone only name yields phone even with lid shortcut`() {
        val lid = "90873639526453@lid"
        val baseline = requireBatch(
            notification(listOf(message("oi", 1000L, person("Joao Vitor", "peer"))), shortcut = lid),
        )
        val cases = listOf(
            "+55 34 99999-0000" to "5534999990000",
            "\u202A+55 34 99999-0000\u202C" to "5534999990000",
            "+55 (34) 99999-0000" to "5534999990000",
            "+55 34 9999-0000" to "553499990000",
        )
        for ((name, expected) in cases) {
            val batch = requireBatch(
                notification(listOf(message("oi", 1000L, person(name, "peer"))), shortcut = lid),
            )
            assertEquals("Expected $expected for name '$name'", expected, batch.detectedPhone)
            assertEquals("Phone must not affect identityHash", baseline.identityHash, batch.identityHash)
        }
    }

    @Test fun contactNameWithOnlyDigitsIsNotAPhone() {
        val batch = requireBatch(
            notification(listOf(message("oi", 1000L, person("34999990000", "peer"))), shortcut = "90873639526453@lid"),
        )
        assertNull(batch.detectedPhone)
    }

    @Test fun contactNameInStrictE164FormatIsAPhone() {
        val batch = requireBatch(
            notification(listOf(message("oi", 1000L, person("+55 34 99999-0000", "peer"))), shortcut = "90873639526453@lid"),
        )
        assertEquals("5534999990000", batch.detectedPhone)
    }

    @Test fun `tel uri yields phone`() {
        val batch = requireBatch(
            notification(
                listOf(message("oi", 1000L, person("Cliente", "peer", uri = "tel:+5534999990000"))),
                shortcut = "chat",
            ),
        )
        assertEquals("5534999990000", batch.detectedPhone)

        val upperUri = requireBatch(
            notification(
                listOf(message("oi", 1000L, person("Cliente", "peer", uri = "TEL:+55 34 99999-0000"))),
                shortcut = "chat",
            ),
        )
        assertEquals("5534999990000", upperUri.detectedPhone)

        val localTelUri = requireBatch(
            notification(
                listOf(message("oi", 1000L, person("Cliente", "peer", uri = "tel:34999990000"))),
                shortcut = "chat",
            ),
        )
        assertEquals("5534999990000", localTelUri.detectedPhone)
    }

    @Test fun `names that are not phones yield null`() {
        val nonPhones = listOf(
            "Bar 3499",
            "190",
            "Joao",
            "+1 23",
            "123456789012",
            "34+999990000",
            "34999990000",
            "5534999990000",
            "(34) 99999-0000",
            "(34) 9999-0000",
            "55 34 99999-0000",
            "+1 415 555-1234",
            "+55 34 99999.0000",
        )
        for (name in nonPhones) {
            val batch = requireBatch(
                notification(listOf(message("oi", 1000L, person(name, "peer"))), shortcut = "chat"),
            )
            assertNull("Name '$name' must never yield a phone", batch.detectedPhone)
        }
    }

    @Test fun `own messages never yield a phone`() {
        val phoneSelf = person("+55 34 99999-0000", "self", uri = "tel:+5534999990000")
        val ownOnly = requireBatch(
            notification(
                listOf(message("Resposta", 1000L, phoneSelf)),
                shortcut = "chat",
                user = phoneSelf,
            ),
        )
        assertNull(ownOnly.detectedPhone)

        val ownWithJidShortcut = requireBatch(
            notification(
                listOf(message("Resposta", 1000L, phoneSelf)),
                shortcut = "5534999990000@s.whatsapp.net",
                user = phoneSelf,
            ),
        )
        assertNull(ownWithJidShortcut.detectedPhone)

        val mixed = requireBatch(
            notification(
                listOf(message("Oi", 1000L, person("Joao", "peer")), message("Resposta", 2000L, phoneSelf)),
                shortcut = "chat",
                user = phoneSelf,
            ),
        )
        assertNull(mixed.detectedPhone)
    }

    @Test fun `reactions in PT-BR EN and ES are flagged as non-text REACTION while normal text with reagiu stays text`() {
        val reactions = listOf(
            "Reagiu com 👍 a: \"Pedido #1 recebido\"",
            "Reagiu com ❤️ à \"Seu pedido está pronto\"",
            "Reagiu com 😂 a: \u201COi\u201D",
            "Reacted 👍 to \"Hi\"",
            "Reacted ❤️ to: \"Order confirmed\"",
            "Reaccionó con 👍 a \"Hola\"",
            "Reacciono con 😂 a «Gracias»",
        )
        reactions.forEachIndexed { idx, text ->
            val event = requireBatch(notification(listOf(message(text, 4000L + idx)))).events.single()
            assertTrue("Reação '$text' deve ser marcada como mídia", event.media)
            assertTrue("Reação sem anexo deve marcar mediaFromBodyOnly", event.mediaFromBodyOnly)
            assertEquals("Reação '$text' deve ser MediaKind.REACTION", MediaKind.REACTION, event.mediaKind)
        }

        val normalTexts = listOf(
            "Ele reagiu com 👍 a: \"oi\"",
            "Reagiu bem à entrega",
            "Reacted fast",
            "Reagiu com atraso",
        )
        normalTexts.forEachIndexed { idx, text ->
            val event = requireBatch(notification(listOf(message(text, 5000L + idx)))).events.single()
            assertFalse("Texto comum '$text' não pode virar mídia", event.media)
            assertEquals(MediaKind.TEXT, event.mediaKind)
        }
    }

    @Test fun `alien gif headphone audio poll and ES or PT-PT deleted messages are flagged as non-text`() {
        val alienGif = requireBatch(notification(listOf(message("👾 GIF animado", 6000L)))).events.single()
        assertTrue(alienGif.media)
        assertEquals(MediaKind.OTHER, alienGif.mediaKind)

        val headphone = requireBatch(notification(listOf(message("🎧 Áudio (0:12)", 6001L)))).events.single()
        assertTrue(headphone.media)
        assertEquals(MediaKind.AUDIO, headphone.mediaKind)

        val poll = requireBatch(notification(listOf(message("📊 Enquete: Qual cerveja?", 6002L)))).events.single()
        assertTrue(poll.media)
        assertEquals(MediaKind.OTHER, poll.mediaKind)

        val deletedBodies = listOf(
            "Se eliminó este mensaje",
            "Eliminaste este mensaje",
            "Mensaje eliminado",
            "Esta mensagem foi eliminada",
            "Eliminaste esta mensagem",
            "Apagou esta mensagem.",
        )
        deletedBodies.forEachIndexed { idx, body ->
            val event = requireBatch(notification(listOf(message(body, 6100L + idx)))).events.single()
            assertTrue("Mensagem apagada '$body' deve ser marcada como mídia", event.media)
            assertEquals("Mensagem apagada '$body' deve ser MediaKind.DELETED", MediaKind.DELETED, event.mediaKind)
        }
    }

    /** Quem começa o recado com 🚫 escreveu texto: antes a alergia sumia como mensagem apagada. */
    @Test fun `client text starting with the forbidden sign is TEXT while deleted markers and own messages stay DELETED`() {
        val typed = listOf("🚫 sem camarão, tenho alergia", "🚫\uFE0F sem camarão", "🚫camarão", "🚫 Não posso comer amendoim.", "🚫 1",
            "🚫 a moça apagou minha alergia, não posso comer camarão", "🚫 minha alergia foi apagada do pedido")
        typed.forEachIndexed { idx, text ->
            val event = requireBatch(notification(listOf(message(text, 6200L + idx)))).events.single()
            assertFalse("Recado '$text' não pode virar mídia", event.media)
            assertEquals("Recado '$text' deve ser TEXT", MediaKind.TEXT, event.mediaKind)
            assertEquals(text, event.body)
        }

        val deleted = listOf(
            "🚫", "🚫 ", "🚫 Mensagem apagada", "🚫 Esta mensagem foi apagada.", "🚫 Esta mensagem foi apagada pelo admin Bia", "🚫 Você apagou esta mensagem",
            "🚫 Você apagou esta mensagem para todos", "🚫 Bia apagou esta mensagem", "🚫 Mensaje eliminado por el admin Bia", "🚫 Bia eliminó este mensaje",
            "🚫 This message was deleted by admin Bia", "🚫 Se eliminó este mensaje", "🚫 Eliminaste este mensaje", "🚫 Esta mensagem foi eliminada pelo admin Bia",
        )
        deleted.forEachIndexed { idx, text ->
            val event = requireBatch(notification(listOf(message(text, 6300L + idx)))).events.single()
            assertTrue("'$text' deve continuar sendo mídia", event.media)
            assertEquals("'$text' deve continuar DELETED", MediaKind.DELETED, event.mediaKind)
        }

        val own = requireBatch(notification(listOf(message("🚫 sem camarão hoje", 6400L, self)))).events.single()
        assertTrue(own.own)
        assertEquals("mensagem da casa fica como estava", MediaKind.DELETED, own.mediaKind)

        val photo = message("🚫 sem camarão", 6500L).setData("image/jpeg", Uri.parse("content://com.whatsapp.w4b/media/300"))
        assertEquals("legenda de foto é legenda", MediaKind.IMAGE_WITH_CAPTION, requireBatch(notification(listOf(photo))).events.single().mediaKind)
    }

    @Test fun `blank or invisible-space client message is skipped without dropping siblings while blank own fails closed`() {
        // Mensagem só com espaço invisível do cliente sozinha devolve null (lote vazio).
        assertNull(parse(notification(listOf(message("\u3000", 1000, peer)))))
        assertNull(parse(notification(listOf(message("\u00A0  \t", 1000, peer)))))

        // No meio do lote, a mensagem vazia/invisível do cliente é pulada sem derrubar as mensagens válidas dele.
        val mixed = requireBatch(
            notification(
                listOf(
                    message("Oi", 1000, peer),
                    message("\u3000", 2000, peer),
                    message("1", 3000, peer),
                ),
            ),
        )
        assertEquals(listOf("Oi", "1"), mixed.events.map { it.body })
        assertEquals(listOf(false, false), mixed.events.map { it.own })

        // Fala própria vazia sem anexo continua falhando fechado para não responder por cima do dono.
        assertNull(parse(notification(listOf(message(" ", 1000, self), message("Oi", 2000, peer)))))
        assertNull(parse(notification(listOf(message("\u3000", 1000, null), message("Oi", 2000, peer)))))

        // Lote ambíguo com outro remetente mandando espaço invisível continua recusado.
        val other = person("Outro", "other")
        assertNull(parse(notification(listOf(message("\u3000", 1000, other), message("Oi", 2000, peer)))))
    }

    /** Reação a mídia vira REACTION; palavra ou número depois de "com" (como recado de alergia) continua TEXT. */
    @Test fun `media reactions in PT-BR EN and ES are REACTION while non-emoji words stay TEXT`() {
        val mediaReactions = listOf(
            "Reagiu com 👍 a uma foto",
            "Reagiu com ❤️ à sua foto",
            "Reagiu com 😂 ao vídeo",
            "Reagiu com 👍 a uma mensagem de voz",
            "Reacted 👍 to a photo",
            "Reacciono con 👍 a una foto",
            "Reaccionó con 😂 a un video",
            "Reagiu com 👍 à sua mensagem",
            "Reagiu com 👍 a sua mensagem",
            "Reagiu com 🙏 a uma mensagem",
            "Reagiu com 👍 à sua mensagem de voz",
            "Reagiu com 👍 à sua mensagem: \"Pedido confirmado\"",
            "Reagiu com ❤️ à sua localização em tempo real",
            "Reacted 👍 to your message",
            "Reacted 👍 to your live location",
            "Reaccionó con 👍 a tu mensaje",
            "Reaccionó con 👍 a tu mensaje de voz",
            "Reaccionó con 👍 a tu ubicación en tiempo real",
        )
        mediaReactions.forEachIndexed { idx, text ->
            val event = requireBatch(notification(listOf(message(text, 7000L + idx)))).events.single()
            assertTrue("Reação a mídia '$text' deve ser marcada como mídia", event.media)
            assertTrue("Reação a mídia sem anexo deve marcar mediaFromBodyOnly", event.mediaFromBodyOnly)
            assertEquals("Reação a mídia '$text' deve ser MediaKind.REACTION", MediaKind.REACTION, event.mediaKind)
        }

        val allergyAndNonEmojiTexts = listOf(
            "Reagiu com camarao a minha filha",
            "Reagiu com camarão a uma foto",
            "Reagiu com alergia à sua foto",
            "Reagiu com 2 a uma foto",
            "Reagiu com 👍 a minha filha",
            "Reagiu com camarão a sua mensagem",
            "Reagiu com 2 a sua mensagem",
            "Reagiu com alergia a uma localização em tempo real",
            "Reagiu com 👍 a sua mensagem de ontem",
            "Reacted badly to your message",
            "Reacciono con alergia a tu mensaje",
        )
        allergyAndNonEmojiTexts.forEachIndexed { idx, text ->
            val event = requireBatch(notification(listOf(message(text, 7100L + idx)))).events.single()
            assertFalse("Recado '$text' precisa continuar texto", event.media)
            assertEquals("Recado '$text' deve ser MediaKind.TEXT", MediaKind.TEXT, event.mediaKind)
        }
    }

    /** Endereço digitado pelo cliente com emoji 📍 (sem anexo) vira TEXT; pinos reais, lugares, eco da casa e anexos seguem LOCATION. */
    @Test fun `typed address with location emoji from client is TEXT while places, own echo and attachments stay LOCATION`() {
        val typedAddresses = listOf(
            "📍 Rua das Flores, 120",
            "📍 Av. Brasil, 500",
            "📍 Condomínio Sol, Bl 2",
            "📍 Flores, nº 120",
            "📍 Praça da Matriz, 10",
            "📍 https://maps.app.goo.gl/aB_cD",
            "📍https://maps.app.goo.gl/aB_cD",
            "📍 Minha casa https://maps.app.goo.gl/aB_cD",
        )
        typedAddresses.forEachIndexed { idx, text ->
            val event = requireBatch(notification(listOf(message(text, 7200L + idx, peer)))).events.single()
            assertFalse("Endereço digitado '$text' não pode virar mídia", event.media)
            assertFalse("Endereço digitado '$text' não pode marcar mediaFromBodyOnly", event.mediaFromBodyOnly)
            assertEquals("Endereço digitado '$text' deve ser TEXT", MediaKind.TEXT, event.mediaKind)
            assertEquals("Corpo inteiro com emoji deve ser preservado", text, event.body)
        }

        // Contraexemplos: marcador de localização real e nomes de lugar continuam LOCATION.
        val realLocationsAndPlaces = listOf(
            "📍 Localização",
            "📍 Localização em tempo real",
            "📍",
            "📍 Posto 7",
            "📍 Loja 24h",
            "📍 Padaria Central",
        )
        realLocationsAndPlaces.forEachIndexed { idx, text ->
            val event = requireBatch(notification(listOf(message(text, 7300L + idx, peer)))).events.single()
            assertTrue("'$text' deve continuar sendo mídia", event.media)
            assertEquals("'$text' deve continuar MediaKind.LOCATION", MediaKind.LOCATION, event.mediaKind)
        }

        // Contraexemplo: mensagem da própria casa (eco) nunca perde a classificação LOCATION.
        val ownEcho = requireBatch(notification(listOf(message("📍 Rua das Flores, 120", 7400L, self)))).events.single()
        assertTrue(ownEcho.own)
        assertTrue(ownEcho.media)
        assertEquals(MediaKind.LOCATION, ownEcho.mediaKind)
        assertEquals(MediaKind.LOCATION, requireBatch(notification(listOf(message("📍 https://maps.app.goo.gl/aB_cD", 7401L, self)))).events.single().mediaKind)

        // Contraexemplo: com mídia anexa real (mime/uri), nada muda.
        val withMedia = Notification.MessagingStyle.Message("📍 Rua das Flores, 120", 7500L, peer)
            .setData("image/jpeg", Uri.parse("content://com.whatsapp.w4b/media/7500"))
        val mediaEvent = requireBatch(notification(listOf(withMedia))).events.single()
        assertTrue(mediaEvent.media)
        assertFalse(mediaEvent.mediaFromBodyOnly)
        assertEquals(MediaKind.LOCATION, mediaEvent.mediaKind)
    }
}
