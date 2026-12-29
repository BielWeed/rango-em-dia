package com.barberflow.app.messaging

import android.app.Notification
import android.app.RemoteInput
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.RemoteException
import android.os.UserHandle
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.os.BundleCompat
import com.barberflow.app.contatos.contactDisplayName
import com.barberflow.app.contatos.isIgnoredNameProbeCodePoint
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import java.util.Locale

/** Corta [text] para no máximo [maxChars] unidades UTF-16 sem partir grafemas visíveis (emojis, ZWJ, bandeiras, acentos combinantes). */
internal fun safeTake(text: String, maxChars: Int): String {
    if (maxChars <= 0 || text.isEmpty()) return ""
    return text.substring(0, graphemeCutIndex(text, maxChars))
}

enum class OperationalIdentitySource { SHORTCUT, PERSON_KEY, PERSON_URI }
data class OperationalEvent(
    val eventKey: String,
    val body: String,
    val timestamp: Long,
    val own: Boolean,
    val media: Boolean = false,
    val mediaKind: MediaKind = if (media) MediaKind.OTHER else MediaKind.TEXT,
    /**
     * `true` quando [media] vem SÓ do texto (marcador do WhatsApp como "📍 Localização") e a notificação não trouxe
     * anexo (nem mime, nem uri). Texto assim pode ser o eco de uma resposta do robô que começa com o marcador; um anexo
     * de verdade (`false`, o padrão seguro) nunca é eco.
     */
    val mediaFromBodyOnly: Boolean = false,
) {
    init {
        require((mediaKind == MediaKind.TEXT) == !media)
        require(!mediaFromBodyOnly || media)
    }
}
data class OperationalBatch(
    val identityHash: String,
    val identitySource: OperationalIdentitySource,
    val displayLabel: String,
    val events: List<OperationalEvent>,
    val detectedPhone: String? = null,
)

/** Resultado da busca de ação de resposta separando ausência real de falha transitória de IPC. */
internal sealed interface OperationalReplyActionOutcome {
    data class Found(val action: Notification.Action, val remoteInput: RemoteInput) : OperationalReplyActionOutcome
    data object Missing : OperationalReplyActionOutcome
    data object TransientIpcFailure : OperationalReplyActionOutcome
}

object OperationalNotificationParser {
    private const val PACKAGE = "com.whatsapp.w4b"
    private const val MAX_EVENTS = 25
    private const val MAX_BODY = 4096
    internal const val MAX_IDENTITY = 1024
    private const val WHATSAPP_JID_SUFFIX = "@s.whatsapp.net"
    private const val TEL_URI_PREFIX = "tel:"

    internal data class SelfProfile(
        val keys: Set<String>,
        val uris: Set<String>,
        val displayName: String?,
    ) {
        val hasIdentity: Boolean get() = keys.isNotEmpty() || uris.isNotEmpty()
    }

    private data class ParsedMessage(
        val body: String,
        val timestamp: Long,
        val own: Boolean,
        val media: Boolean,
        val mediaKind: MediaKind,
        val mediaFromBodyOnly: Boolean,
    )

    private const val PREFIX_PHOTO = "\uD83D\uDCF7"    // 📷 Foto
    private const val PREFIX_VIDEO = "\uD83C\uDFA5"    // 🎥 Vídeo
    private const val PREFIX_CAMCORDER = "\uD83D\uDCF9" // 📹 Vídeo
    private const val PREFIX_GIF = "\uD83C\uDF9E"      // 🎞 GIF
    private const val PREFIX_GIF_ALIEN = "\uD83D\uDC7E" // 👾 GIF
    private const val PREFIX_VOICE = "\uD83C\uDFA4"    // 🎤 Mensagem de voz
    private const val PREFIX_AUDIO = "\uD83C\uDFB5"    // 🎵 Áudio
    private const val PREFIX_HEADPHONE = "\uD83C\uDFA7" // 🎧 Áudio
    private const val PREFIX_STICKER = "\uD83D\uDC9F"  // 💟 Figurinha
    private const val PREFIX_DOCUMENT = "\uD83D\uDCC4" // 📄 Documento
    private const val PREFIX_POLL = "\uD83D\uDCCA"     // 📊 Enquete
    private const val PREFIX_LOCATION = "\uD83D\uDCCD" // 📍 Localização
    private const val PREFIX_CONTACT = "\uD83D\uDC64"  // 👤 Contato
    private const val PREFIX_DELETED = "\uD83D\uDEAB"  // 🚫 Mensagem apagada

    // Logradouro, "nome, número" ou link do mapa: distingue endereço digitado pelo cliente com emoji 📍 do marcador de pino do WhatsApp.
    private val TYPED_LOCATION_ADDRESS = Regex(
        """(?:^|[\s,(])(?:rua|r|av|avenida|travessa|tv|alameda|al|pra[cç]a|rodovia|rod|estrada|viela|beco|condom[ií]nio|cond|residencial|quadra|qd|lote|lt|bloco|bl)[.:]?\s+[\p{L}\p{N}]|\p{L},\s*(?:n[.ºo°]*\s*)?[0-9]|https?://\S""",
        RegexOption.IGNORE_CASE,
    )

    private val NON_TEXT_PREFIXES = listOf(
        PREFIX_PHOTO,
        PREFIX_VIDEO,
        PREFIX_CAMCORDER,
        PREFIX_GIF,
        PREFIX_GIF_ALIEN,
        PREFIX_VOICE,
        PREFIX_AUDIO,
        PREFIX_HEADPHONE,
        PREFIX_STICKER,
        PREFIX_DOCUMENT,
        PREFIX_POLL,
        PREFIX_LOCATION,
        PREFIX_CONTACT,
        PREFIX_DELETED,
    )

    private val DELETED_EXACT_BODIES = setOf(
        "mensagem apagada",
        "esta mensagem foi apagada",
        "você apagou esta mensagem",
        "voce apagou esta mensagem",
        "this message was deleted",
        "you deleted this message",
        "se eliminó este mensaje",
        "eliminaste este mensaje",
        "mensaje eliminado",
        "esta mensagem foi eliminada",
        "eliminaste esta mensagem",
        "apagou esta mensagem",
    )

    // O WhatsApp varia a frase ("apagada pelo admin Bia", "Bia apagou esta mensagem"), então basta falar de apagar e de mensagem.
    // Só o verbo não basta: "a moça apagou minha alergia" é do cliente.
    private val SPEAKS_OF_DELETING = Regex("""\b(?:apagad\w*|apagou|deleted|eliminad\w*|eliminaste|eliminó)""")
    private val SPEAKS_OF_MESSAGE = Regex("""\b(?:mensage\w*|message|mensaje)""")

    private val NON_TEXT_EXACT_BODIES = DELETED_EXACT_BODIES + setOf(
        "gif",
        "\uD83D\uDC7E gif", // 👾 GIF
    )

    private val REACTION_MEDIA_PT = "(?:(?:uma?|sua|seu)\\s+)?(?:foto|imagem|v[ií]deo|mensagem\\s+de\\s+voz|[aá]udio|figurinha|sticker|gif|documento|arquivo|localiza[cç][aã]o(?:\\s+em\\s+tempo\\s+real)?|contato|enquete|mensagem)"
    private val REACTION_MEDIA_EN = "(?:(?:an?|your|the)\\s+)?(?:photo|image|video|voice\\s+message|audio|sticker|gif|document|file|(?:live\\s+)?location|contact|poll|message)"
    private val REACTION_MEDIA_ES = "(?:(?:una?|tu)\\s+)?(?:foto|imagen|v[ií]deo|mensaje\\s+de\\s+voz|audio|sticker|gif|documento|archivo|ubicaci[oó]n(?:\\s+en\\s+tiempo\\s+real)?|contacto|encuesta|mensaje)"

    // Reação a texto (com ":" ou aspas) ou a mídia; o token capturado ainda passa em isReactionEmoji.
    private val REACTION_PATTERN = Regex(
        "^(?:" +
            "reagiu\\s+com\\s+(\\S+)\\s+(?:[aà](?::|\\s+[\"\u201C\u00AB])|(?:[aà]|ao)\\s+$REACTION_MEDIA_PT(?=\\z|:|\\s*\\())|" +
            "reacted\\s+(\\S+)\\s+to(?::|\\s+[\"\u201C\u00AB]|\\s+$REACTION_MEDIA_EN(?=\\z|:|\\s*\\())|" +
            "reaccion[oó]\\s+con\\s+(\\S+)\\s+(?:a(?::|\\s+[\"\u201C\u00AB])|(?:a|al)\\s+$REACTION_MEDIA_ES(?=\\z|:|\\s*\\())" +
            ")",
    )

    private val IMAGE_DEFAULT_CAPTIONS = setOf("foto", "photo", "imagem", "image")

    /** Metadata identifies an app conversation, not an authenticated customer. A local binding is still required. */
    fun parse(packageName: String, profileSerial: Long, notification: Notification): OperationalBatch? {
        if (packageName != PACKAGE || profileSerial < 0 || notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        @Suppress("DEPRECATION")
        val rawMessages = notification.extras?.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (rawMessages != null && rawMessages.size > MAX_EVENTS) return null
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification) ?: return null
        if (style.isGroupConversation || style.conversationTitle != null) return null
        val messages = style.messages
        if (messages.isEmpty() || messages.size > MAX_EVENTS) return null
        val shortcut = notification.shortcutId
        if (shortcut != null && (shortcut.isBlank() || shortcut.length > MAX_IDENTITY || isNonPersonalJid(shortcut))) return null
        // Core 1.15's compat extractor restores only the display name for platform-built styles.
        val platformUser = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val extras = notification.extras
                if (extras != null && extras.containsKey(Notification.EXTRA_MESSAGING_PERSON)) {
                    @Suppress("DEPRECATION")
                    val rawUser = extras.get(Notification.EXTRA_MESSAGING_PERSON)
                    if (rawUser != null && rawUser !is android.app.Person) {
                        return null
                    }
                    BundleCompat.getParcelable(extras, Notification.EXTRA_MESSAGING_PERSON, android.app.Person::class.java)
                        ?.let {
                            Person.Builder().setName(it.name).setKey(it.key).setUri(it.uri).build()
                        }
                } else {
                    null
                }
            } catch (_: RuntimeException) {
                return null
            }
        } else {
            null
        }
        if (hasNonPersonalJid(style.user) || (platformUser != null && hasNonPersonalJid(platformUser))) return null
        val self = selfProfile(style, platformUser)
        val selfName = self.displayName
        val peers = mutableSetOf<Pair<OperationalIdentitySource, String>>()
        var label = "Conversa"
        var hasPeerMessage = false
        var peerUri: String? = null
        var peerName: String? = null
        val parsed = mutableListOf<ParsedMessage>()
        var anonymousName: String? = null
        val alignedRaw = rawMessages?.takeIf { it.size == messages.size }
        for ((index, message) in messages.withIndex()) {
            val rawBundle = alignedRaw?.get(index) as? Bundle
            val rawMime = rawBundle?.getString("type")
            @Suppress("DEPRECATION")
            val rawUri = rawBundle?.getParcelable<Uri>("uri")
            val mime = message.dataMimeType ?: rawMime
            val hasMediaData = mime != null || message.dataUri != null || rawUri != null
            if (message.timestamp <= 0) return null
            val person = message.person
            if (person != null && hasNonPersonalJid(person)) return null
            val identity = person?.let { personIdentity(it) }
            val senderName = person?.let { normalizedVisibleName(it.name) }
            val own = person == null || isOwnPerson(person, self)
            if (!own) {
                if (identity == null) {
                    // WhatsApp omits key/uri for a sender it has not linked to a phonebook contact (new chats),
                    // and may also omit key/uri on the self Person (leaving only its display name, e.g. "Você").
                    // The conversation shortcut still identifies the 1:1 chat while our own messages stay
                    // distinguishable through either a self identity or a non-empty self display name.
                    if (shortcut == null || (!self.hasIdentity && selfName.isNullOrEmpty())) return null
                    // One anonymous sender per batch, always named and never with our own name: anything else is ambiguous.
                    if (selfName.isNullOrEmpty() || senderName.isNullOrEmpty() || senderName == selfName) return null
                    if (anonymousName != null && anonymousName != senderName) return null
                    anonymousName = senderName
                } else {
                    peers += identity
                }
                if (peers.size > 1 || (anonymousName != null && peers.isNotEmpty())) return null
                person?.name?.toString()?.let { safeTake(it, 160) }?.takeIf(::hasVisibleBody)?.let { label = it }
                hasPeerMessage = true
                peerUri = person?.uri
                peerName = person?.name?.toString()
            }
            val fullBody = message.text?.toString()
            // Mensagem do cliente acima de MAX_BODY é ignorada sozinha, sem derrubar o lote nem as mensagens curtas dele.
            // Fala própria acima de MAX_BODY nunca é eco do robô (todo envio sai com no máximo MAX_OUTBOUND_BODY_LENGTH):
            // é o dono escrevendo. Ela segue cortada, para o robô reconhecer a fala do dono e se calar.
            if (fullBody != null && fullBody.length > MAX_BODY && !own) continue
            val rawBody = fullBody?.let { if (it.length > MAX_BODY) truncateWithEllipsis(it, MAX_BODY) else it }
            val body = rawBody?.takeIf(::hasVisibleBody)
                ?: if (hasMediaData) {
                    mime?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_BODY } ?: "media"
                } else if (!own) {
                    // Mensagem vazia/só espaços invisíveis do cliente (ou anexo sem mime/uri) é ignorada sozinha,
                    // sem derrubar o lote. Fala própria sem texto/mime falha fechado para não responder por cima do dono.
                    continue
                } else {
                    return null
                }
            val media = hasMediaData || isNonTextBody(body, own)
            val mediaKind = mediaKindOf(body, mime, rawBody, media, hasMediaData, own)
            // Anexo real = a notificação traz mime/uri (hasMediaData). Só o texto parecer mídia não conta como anexo.
            parsed += ParsedMessage(body, message.timestamp, own, media, mediaKind, mediaFromBodyOnly = media && !hasMediaData)
        }
        if (parsed.isEmpty()) return null
        val source = if (shortcut != null) OperationalIdentitySource.SHORTCUT else peers.singleOrNull()?.first ?: return null
        val value = shortcut ?: peers.single().second
        val conversation = "wa:" + digest(packageName, profileSerial.toString(), source.name, value)
        val events = parsed.sortedBy { it.timestamp }.map { (body, timestamp, own, media, mediaKind, mediaFromBodyOnly) ->
            OperationalEvent(
                digest(conversation, timestamp.toString(), own.toString(), body),
                body,
                timestamp,
                own,
                media,
                mediaKind,
                mediaFromBodyOnly,
            )
        }.groupBy { it.eventKey }.values.map { group ->
            val first = group.first()
            if (group.size == 1) {
                first
            } else {
                val mergedMedia = group.any { it.media }
                first.copy(
                    media = mergedMedia,
                    mediaFromBodyOnly = mergedMedia && group.all { it.mediaFromBodyOnly },
                )
            }
        }
        val phone = if (hasPeerMessage) detectedPhone(shortcut, peerUri, peerName) else null
        return OperationalBatch(conversation, source, label, events, phone)
    }

    /** Identificadores de grupo, lista de transmissão ou canal não podem ser tratados como conversa 1:1. */
    private val NON_PERSONAL_JID_MARKERS = listOf("@g.us", "@broadcast", "@newsletter")

    internal fun isNonPersonalJid(raw: String): Boolean {
        val normalized = stripOperationalProbeCodePoints(raw)
            .filterNot { it.isISOControl() }
            .trim { it.isWhitespace() || Character.isSpaceChar(it) || it <= '\u0020' }
            .lowercase(Locale.ROOT)
        return NON_PERSONAL_JID_MARKERS.any { normalized.contains(it) }
    }

    internal fun hasNonPersonalJid(person: Person): Boolean {
        val key = person.key
        val uri = person.uri
        return (key != null && isNonPersonalJid(key)) || (uri != null && isNonPersonalJid(uri))
    }

    private fun isBlankOrVariation(c: Char): Boolean =
        c.isISOControl() ||
            c.isWhitespace() ||
            Character.isSpaceChar(c) ||
            c == '\u00A0' || c == '\u2007' || c == '\u202F' || c == '\uFE0E' || c == '\uFE0F'

    /** Estende [isIgnoredNameProbeCodePoint] com seletores de variação suplementares VS17–VS256 (`Mn`, não `Cf`). */
    private fun isIgnoredOperationalProbeCodePoint(cp: Int): Boolean =
        cp in 0xE0100..0xE01EF || isIgnoredNameProbeCodePoint(cp)

    private fun stripOperationalProbeCodePoints(value: String, preserveKeycap: Boolean = false): String =
        buildString(value.length) {
            var i = 0
            while (i < value.length) {
                val cp = Character.codePointAt(value, i)
                val count = Character.charCount(cp)
                if ((preserveKeycap && cp == 0x20E3) || !isIgnoredOperationalProbeCodePoint(cp)) {
                    append(value, i, i + count)
                }
                i += count
            }
        }

    /**
     * Indica se [body] contém conteúdo visível após ignorar marcas invisíveis/bidi, ZWJ, seletores de variação
     * (incluindo VS17–VS256 `U+E0100..U+E01EF`), fillers invisíveis e tags Unicode (`Cf`) via
     * [isIgnoredOperationalProbeCodePoint] (preservados no `rawBody` original para não quebrar emojis ZWJ/bandeiras),
     * além de caracteres de controle (`\p{Cc}`) e espaços (incluindo NBSP, figure space e narrow NBSP).
     */
    internal fun hasVisibleBody(body: String): Boolean =
        stripOperationalProbeCodePoints(body).any { !isBlankOrVariation(it) }

    /**
     * Remove os code points ignorados de [isIgnoredOperationalProbeCodePoint] preservando `U+20E3` (keycap),
     * usado apenas na sondagem de não-texto sem alterar o `rawBody` devolvido no evento.
     */
    private fun stripNonTextProbeCodePoints(value: String): String =
        stripOperationalProbeCodePoints(value, preserveKeycap = true)

    private fun trimNonText(body: String): String = stripNonTextProbeCodePoints(body).trim(::isBlankOrVariation)

    private fun isReactionBody(normalized: String): Boolean {
        val match = REACTION_PATTERN.find(normalized) ?: return false
        val token = (1..3).firstNotNullOfOrNull { match.groups[it]?.value } ?: return false
        return isReactionEmoji(token)
    }

    /** Reação de verdade traz só emoji, nunca palavra nem número ("Reagiu com camarão a minha filha" continua texto). */
    private fun isReactionEmoji(token: String): Boolean {
        // U+20E3 é a moldura do emoji de número (1 dentro do quadrado), que traz o algarismo junto.
        return '\u20E3' in token || token.none { it.isLetterOrDigit() }
    }

    /** Cliente sem anexo real que começa o texto com 📍 seguido de endereço digitado escreveu texto, não enviou pino. */
    private fun isTypedLocationAddress(trimmed: String): Boolean {
        if (!trimmed.startsWith(PREFIX_LOCATION)) return false
        val rest = trimNonText(trimmed.removePrefix(PREFIX_LOCATION))
        return rest.isNotEmpty() && TYPED_LOCATION_ADDRESS.containsMatchIn(rest)
    }

    /** "🚫 sem camarão, tenho alergia" é do cliente. Só é mensagem apagada o 🚫 sozinho ou seguido de uma frase que fala de apagar. */
    private fun isTypedForbiddenSign(trimmed: String): Boolean {
        if (!trimmed.startsWith(PREFIX_DELETED)) return false
        val rest = trimNonText(trimmed.removePrefix(PREFIX_DELETED)).trimEnd('.').lowercase(Locale.ROOT)
        return rest.isNotEmpty() && rest !in DELETED_EXACT_BODIES && !(SPEAKS_OF_DELETING.containsMatchIn(rest) && SPEAKS_OF_MESSAGE.containsMatchIn(rest))
    }

    private fun isNonTextBody(body: String, own: Boolean): Boolean {
        val trimmed = trimNonText(body)
        if (trimmed.isEmpty()) return false
        // Nunca mexer na mensagem da própria casa (own), para preservar a detecção de eco do robô.
        if (!own && (isTypedLocationAddress(trimmed) || isTypedForbiddenSign(trimmed))) return false
        if (NON_TEXT_PREFIXES.any { trimmed.startsWith(it) }) return true
        val normalized = trimmed.trimEnd('.').lowercase(Locale.ROOT)
        return normalized in NON_TEXT_EXACT_BODIES || isReactionBody(normalized)
    }

    private fun mediaKindOf(body: String, mime: String?, rawText: String?, media: Boolean, hasMediaData: Boolean, own: Boolean): MediaKind {
        if (!media) return MediaKind.TEXT
        val trimmed = trimNonText(body)
        val normalizedExact = trimmed.trimEnd('.').lowercase(Locale.ROOT)
        if ((trimmed.startsWith(PREFIX_DELETED) && (own || !isTypedForbiddenSign(trimmed))) || normalizedExact in DELETED_EXACT_BODIES) {
            return MediaKind.DELETED
        }
        if (!hasMediaData && isReactionBody(normalizedExact)) {
            return MediaKind.REACTION
        }
        if (trimmed.startsWith(PREFIX_LOCATION) && (hasMediaData || own || !isTypedLocationAddress(trimmed))) {
            return MediaKind.LOCATION
        }
        val normalizedMime = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        if (trimmed.startsWith(PREFIX_VOICE) || trimmed.startsWith(PREFIX_AUDIO) || trimmed.startsWith(PREFIX_HEADPHONE) ||
            normalizedMime?.startsWith("audio/") == true
        ) {
            return MediaKind.AUDIO
        }
        if (trimmed.startsWith(PREFIX_STICKER) || normalizedMime == "image/webp") {
            return MediaKind.STICKER
        }
        if (trimmed.startsWith(PREFIX_PHOTO) || normalizedMime?.startsWith("image/") == true) {
            if (rawText.isNullOrBlank()) return MediaKind.IMAGE
            val caption = trimNonText(trimmed.removePrefix(PREFIX_PHOTO))
                .replace("\uFE0F", "")
                .trim()
                .lowercase(Locale.ROOT)
            val isSyntheticBody = (mime != null && trimmed.equals(mime.trim(), ignoreCase = true)) || trimmed == "media"
            return if (isSyntheticBody || caption.isEmpty() || caption in IMAGE_DEFAULT_CAPTIONS) {
                MediaKind.IMAGE
            } else {
                MediaKind.IMAGE_WITH_CAPTION
            }
        }
        if (trimmed.startsWith(PREFIX_DOCUMENT) || normalizedMime?.startsWith("application/") == true) {
            return MediaKind.DOCUMENT
        }
        return MediaKind.OTHER
    }

    // Best-effort wa.me phone extraction from notification metadata; never enters identityHash or eventKey.
    private fun detectedPhone(shortcut: String?, peerUri: String?, peerName: String?): String? {
        val trimmedShortcut = shortcut?.trim()
        if (trimmedShortcut != null && trimmedShortcut.endsWith(WHATSAPP_JID_SUFFIX, ignoreCase = true)) {
            // A JID user part is already the full international number (country code included, no '+').
            val jidUser = trimmedShortcut.dropLast(WHATSAPP_JID_SUFFIX.length)
            if (jidUser.length in 8..15 && jidUser.all { it in '0'..'9' }) return jidUser
        }
        val trimmedUri = peerUri?.trim()
        if (trimmedUri != null && trimmedUri.startsWith(TEL_URI_PREFIX, ignoreCase = true)) {
            normalizePhone(trimmedUri.substring(TEL_URI_PREFIX.length))?.let { return it }
        }
        if (peerName != null) {
            normalizeContactNamePhone(peerName)?.let { return it }
        }
        return null
    }

    private fun normalizeContactNamePhone(raw: String): String? {
        val cleaned = raw
            .filterNot { it == '\u200E' || it == '\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
            .trim { it.isWhitespace() || Character.isSpaceChar(it) }
        if (!cleaned.startsWith('+') || cleaned.indexOf('+', startIndex = 1) != -1) return null
        val remainder = cleaned.filterNot {
            it == '+' || it == '-' || it == '(' || it == ')' || it.isWhitespace() || Character.isSpaceChar(it)
        }
        if (remainder.length !in 12..13 || !remainder.startsWith("55")) return null
        if (!remainder.all { it in '0'..'9' }) return null
        return remainder
    }

    private fun normalizePhone(raw: String): String? {
        val cleaned = raw
            .filterNot { it == '\u200E' || it == '\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
            .trim { it.isWhitespace() || Character.isSpaceChar(it) }
        if (cleaned.isEmpty()) return null
        if (!cleaned.all {
                it in '0'..'9' || it.isWhitespace() || Character.isSpaceChar(it) ||
                    it == '+' || it == '(' || it == ')' || it == '-' || it == '.'
            }
        ) return null
        val hasPlus = cleaned.startsWith('+')
        if (cleaned.indexOf('+', startIndex = 1) != -1) return null
        val digits = cleaned.filter { it in '0'..'9' }
        return when {
            hasPlus -> digits.takeIf { it.length in 10..15 }
            digits.length in 10..11 -> "55$digits"
            digits.length in 12..13 && digits.startsWith("55") -> digits
            else -> null
        }
    }

    internal fun validIdentityKey(key: String?): String? =
        key?.takeIf { it.isNotBlank() && it.length <= MAX_IDENTITY && !isNonPersonalJid(it) }

    internal fun validIdentityUri(uri: String?): String? =
        uri?.takeIf {
            it.isNotBlank() &&
                it.length <= MAX_IDENTITY &&
                !it.startsWith("name:", ignoreCase = true) &&
                !isNonPersonalJid(it)
        }

    internal fun normalizedVisibleName(raw: CharSequence?): String? =
        raw?.toString()?.let(::contactDisplayName)?.takeIf(::hasVisibleBody)

    internal fun selfProfile(style: NotificationCompat.MessagingStyle, platformUser: Person?): SelfProfile {
        val compatUser = style.user
        val keys = setOfNotNull(
            validIdentityKey(platformUser?.key),
            validIdentityKey(compatUser.key),
        )
        val uris = setOfNotNull(
            validIdentityUri(platformUser?.uri),
            validIdentityUri(compatUser.uri),
        )
        val displayName = normalizedVisibleName(platformUser?.name) ?: normalizedVisibleName(compatUser.name)
        return SelfProfile(keys, uris, displayName)
    }

    internal fun isOwnPerson(person: Person, self: SelfProfile): Boolean {
        val key = person.key
        val uri = person.uri
        val validKey = validIdentityKey(key)
        val validUri = validIdentityUri(uri)
        if ((key != null && validKey == null) ||
            (uri != null && validUri == null && (uri.length > MAX_IDENTITY || !uri.startsWith("name:", ignoreCase = true)))
        ) {
            return false
        }
        if (validKey != null && self.keys.isNotEmpty() && validKey !in self.keys) return false
        if (validUri != null && self.uris.isNotEmpty() && validUri !in self.uris) return false
        if (validKey != null && validKey in self.keys) return true
        if (validUri != null && validUri in self.uris) return true
        if (validKey != null || validUri != null) return false
        val name = normalizedVisibleName(person.name)
        return self.displayName != null && name == self.displayName
    }

    internal fun personIdentity(person: Person): Pair<OperationalIdentitySource, String>? {
        // Do not synthesize Person's legacy name URI: display names are never stable identity.
        val key = person.key
        val uri = person.uri
        if ((key != null && (key.isBlank() || key.length > MAX_IDENTITY || isNonPersonalJid(key))) ||
            (uri != null && (uri.isBlank() || uri.length > MAX_IDENTITY || isNonPersonalJid(uri)))) return null
        return when {
            key != null -> OperationalIdentitySource.PERSON_KEY to key
            uri != null && !uri.startsWith("name:", ignoreCase = true) -> OperationalIdentitySource.PERSON_URI to uri
            else -> null
        }
    }

    private fun digest(vararg values: String): String {
        val encoded = values.joinToString("") { "${it.length}:$it" }
        return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun replyAction(
        packageName: String,
        profileSerial: Long,
        notification: Notification,
        profileSerialForUser: (UserHandle) -> Long,
    ): Pair<Notification.Action, RemoteInput>? =
        (replyActionOutcome(packageName, profileSerial, notification, profileSerialForUser) as? OperationalReplyActionOutcome.Found)
            ?.let { it.action to it.remoteInput }

    internal fun replyActionOutcome(
        packageName: String,
        profileSerial: Long,
        notification: Notification,
        profileSerialForUser: (UserHandle) -> Long,
    ): OperationalReplyActionOutcome {
        if (packageName != PACKAGE || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return OperationalReplyActionOutcome.Missing
        }
        if (profileSerial < 0L) return OperationalReplyActionOutcome.TransientIpcFailure
        var transientIpcFailure = false
        for (action in notification.actions.orEmpty().filterNotNull()) {
            if (action.semanticAction != Notification.Action.SEMANTIC_ACTION_REPLY) continue
            val pending = action.actionIntent ?: continue
            val creatorPackage = try {
                pending.creatorPackage
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RemoteException) {
                transientIpcFailure = true
                continue
            } catch (_: RuntimeException) {
                transientIpcFailure = true
                continue
            }
            if (creatorPackage != packageName) continue
            val creator = try {
                pending.creatorUserHandle
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RemoteException) {
                transientIpcFailure = true
                continue
            } catch (_: RuntimeException) {
                transientIpcFailure = true
                continue
            } ?: continue
            val serial = try {
                profileSerialForUser(creator)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RemoteException) {
                transientIpcFailure = true
                continue
            } catch (_: RuntimeException) {
                transientIpcFailure = true
                continue
            }
            if (serial < 0L) {
                transientIpcFailure = true
                continue
            }
            if (serial != profileSerial) continue
            val input = action.remoteInputs.orEmpty().filterNotNull()
                .firstOrNull { it.allowFreeFormInput && !it.resultKey.isNullOrBlank() } ?: continue
            return OperationalReplyActionOutcome.Found(action, input)
        }
        return if (transientIpcFailure) {
            OperationalReplyActionOutcome.TransientIpcFailure
        } else {
            OperationalReplyActionOutcome.Missing
        }
    }
}
