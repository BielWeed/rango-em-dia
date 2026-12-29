package com.barberflow.app.messaging

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.BackendBusyException
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.util.Log
import androidx.annotation.RequiresApi
import com.barberflow.app.adega.conversation.OrderConversationCoordinator
import com.barberflow.app.contatos.contactDisplayName
import com.barberflow.app.contatos.isReadableDisplayName
import com.barberflow.app.contatos.stripIgnoredNameProbeCodePoints
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.security.InvalidKeyException
import java.security.Key
import java.security.KeyStore
import java.security.ProviderException
import java.security.SecureRandom
import java.security.UnrecoverableEntryException
import java.security.UnrecoverableKeyException
import java.text.Normalizer
import java.util.Base64
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.IllegalBlockSizeException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.ShortBufferException
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra valores sensíveis curtos em repouso (ex.: avisos de confirmação com nome de cliente e chaves DEK).
 * Em aparelhos Android reais usa AES-256-GCM com chave não-exportável no `AndroidKeyStore`.
 */
internal interface SecretBox {
    /** Devolve o texto cifrado prefixado com `enc1:`, ou `null` quando a cifra não está disponível. */
    fun encrypt(plaintext: String): String?

    /** Decifra um texto produzido por [encrypt]; lança exceção em formato inválido, adulteração ou chave ausente. */
    fun decrypt(ciphertext: String): String
}

/**
 * Cifra blocos binários curtos em repouso (ex.: DEK de 32 bytes para envelope encryption).
 * Em aparelhos Android reais usa AES-256-GCM com chave não-exportável no `AndroidKeyStore`.
 */
internal interface ByteSecretBox {
    /** Devolve `iv (12 B) || ciphertext+tag`, ou `null` quando a cifra não está disponível. */
    fun encryptBytes(plaintext: ByteArray): ByteArray?

    /** Decifra um bloco produzido por [encryptBytes]; lança exceção em formato inválido, adulteração ou chave ausente. */
    fun decryptBytes(wrapped: ByteArray): ByteArray
}

internal interface KeyStoreHandle {
    fun getKey(alias: String): Key?
    fun containsAlias(alias: String): Boolean
    fun deleteEntry(alias: String)
}

internal interface AndroidKeyStoreBridge {
    fun openKeyStore(): KeyStoreHandle
    fun generateKey(alias: String): SecretKey
    fun createCipher(): Cipher
}

@RequiresApi(Build.VERSION_CODES.S)
private object Api31KeyStoreFailureInspector {
    fun isNodeBackendBusy(error: Throwable): Boolean = error is BackendBusyException
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object Api33KeyStoreFailureInspector {
    fun isNodeTransientOrUserAuth(error: Throwable): Boolean =
        error is android.security.KeyStoreException &&
            (error.isTransientFailure || error.requiresUserAuthentication())
}

internal class AndroidKeyStoreSecretBox(
    private val keyAlias: String,
    aad: String,
    private val tag: String,
    private val encryptFailureMessage: String,
    private val keyStoreUnavailableMessage: String,
    private val prefix: String = MessagingSettings.DISMISSED_ENCRYPTED_PREFIX,
    private val keyStoreBridge: AndroidKeyStoreBridge = SystemAndroidKeyStoreBridge,
    private val useTestEphemeralFallback: Boolean = isRobolectricTestRuntime,
) : SecretBox, ByteSecretBox {
    private val aadBytes = aad.toByteArray(Charsets.UTF_8)
    @Volatile private var testOnlyEphemeralKey: SecretKey? = null

    private data class ResolvedEncryptKey(
        val keyStore: KeyStoreHandle?,
        val key: SecretKey,
        val useExplicitIv: Boolean,
        val freshlyCreated: Boolean,
    )

    override fun encrypt(plaintext: String): String? {
        return try {
            val (iv, encrypted) = encryptRaw(plaintext.toByteArray(Charsets.UTF_8)) ?: return null
            val encoder = Base64.getEncoder()
            "${prefix}${encoder.encodeToString(iv)}:${encoder.encodeToString(encrypted)}"
        } catch (error: Exception) {
            Log.w(tag, "$encryptFailureMessage: ${safeErrorName(error)}")
            null
        }
    }

    override fun decrypt(ciphertext: String): String {
        require(ciphertext.startsWith(prefix)) { "Prefixo inválido." }
        val body = ciphertext.removePrefix(prefix)
        val separator = body.indexOf(':')
        require(separator > 0 && separator < body.lastIndex && body.indexOf(':', separator + 1) == -1) {
            "Formato inválido."
        }
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(body.substring(0, separator))
        require(iv.size == GCM_IV_BYTES) { "IV inválido." }
        val encrypted = decoder.decode(body.substring(separator + 1))
        require(encrypted.size >= GCM_TAG_BYTES) { "Dados cifrados inválidos." }
        return String(decryptRaw(iv, encrypted), Charsets.UTF_8)
    }

    override fun encryptBytes(plaintext: ByteArray): ByteArray? {
        return try {
            val (iv, encrypted) = encryptRaw(plaintext) ?: return null
            val wrapped = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, wrapped, 0, iv.size)
            System.arraycopy(encrypted, 0, wrapped, iv.size, encrypted.size)
            wrapped
        } catch (error: Exception) {
            Log.w(tag, "$encryptFailureMessage: ${safeErrorName(error)}")
            null
        }
    }

    override fun decryptBytes(wrapped: ByteArray): ByteArray {
        require(wrapped.size >= GCM_IV_BYTES + GCM_TAG_BYTES) { "Envelope inválido." }
        val iv = wrapped.copyOfRange(0, GCM_IV_BYTES)
        val encrypted = wrapped.copyOfRange(GCM_IV_BYTES, wrapped.size)
        return decryptRaw(iv, encrypted)
    }

    private fun encryptRaw(plaintext: ByteArray): Pair<ByteArray, ByteArray>? {
        var unavailableError: Throwable? = null
        val deleteErrors = ArrayList<Throwable>(2)
        val result = try {
            synchronized(keyLock) {
                val resolved = resolveKeyForEncryptLocked(
                    deleteErrors = deleteErrors,
                    onUnavailable = { unavailableError = it },
                ) ?: return@synchronized null
                try {
                    performEncrypt(resolved.key, resolved.useExplicitIv, plaintext)
                } catch (error: Exception) {
                    if (resolved.useExplicitIv ||
                        resolved.freshlyCreated ||
                        resolved.keyStore == null ||
                        !isRecoverableEncryptKeyFailure(error)
                    ) {
                        throw error
                    }
                    deleteAliasQuietly(resolved.keyStore, deleteErrors)
                    val regenerated = try {
                        ResolvedEncryptKey(
                            keyStore = resolved.keyStore,
                            key = keyStoreBridge.generateKey(keyAlias),
                            useExplicitIv = false,
                            freshlyCreated = true,
                        )
                    } catch (generateError: Exception) {
                        fallbackOrUnavailable(generateError) { unavailableError = it } ?: return@synchronized null
                    }
                    performEncrypt(regenerated.key, regenerated.useExplicitIv, plaintext)
                }
            }
        } finally {
            deleteErrors.forEach { error ->
                Log.w(tag, "falha ao remover alias do AndroidKeyStore: ${safeErrorName(error)}")
            }
        }
        unavailableError?.let { error ->
            Log.w(tag, "$keyStoreUnavailableMessage: ${safeErrorName(error)}")
        }
        return result
    }

    private fun performEncrypt(
        key: SecretKey,
        useExplicitIv: Boolean,
        plaintext: ByteArray,
    ): Pair<ByteArray, ByteArray> {
        val cipher = keyStoreBridge.createCipher()
        if (useExplicitIv) {
            val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        } else {
            cipher.init(Cipher.ENCRYPT_MODE, key)
        }
        cipher.updateAAD(aadBytes)
        val iv = cipher.iv
        check(iv != null && iv.size == GCM_IV_BYTES)
        val encrypted = cipher.doFinal(plaintext)
        return iv to encrypted
    }

    private fun decryptRaw(iv: ByteArray, encrypted: ByteArray): ByteArray {
        require(iv.size == GCM_IV_BYTES) { "IV inválido." }
        require(encrypted.size >= GCM_TAG_BYTES) { "Dados cifrados inválidos." }
        return synchronized(keyLock) {
            val key = resolveKeyForDecryptLocked() ?: throw KeyUnavailableException("Chave indisponível.")
            val cipher = keyStoreBridge.createCipher()
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aadBytes)
            cipher.doFinal(encrypted)
        }
    }

    private fun resolveKeyForEncryptLocked(
        deleteErrors: MutableList<Throwable>,
        onUnavailable: (Throwable) -> Unit,
    ): ResolvedEncryptKey? {
        val keyStore = try {
            keyStoreBridge.openKeyStore()
        } catch (error: Exception) {
            return fallbackOrUnavailable(error, onUnavailable)
        }
        val needsDeleteBeforeCreate = try {
            val existing = keyStore.getKey(keyAlias)
            when {
                existing is SecretKey -> return ResolvedEncryptKey(
                    keyStore = keyStore,
                    key = existing,
                    useExplicitIv = false,
                    freshlyCreated = false,
                )
                existing == null -> keyStore.containsAlias(keyAlias)
                else -> true
            }
        } catch (error: Exception) {
            if (!isRecoverableGetKeyFailure(error)) {
                return fallbackOrUnavailable(error, onUnavailable)
            }
            true
        }
        if (needsDeleteBeforeCreate) {
            deleteAliasQuietly(keyStore, deleteErrors)
        }
        val created = try {
            keyStoreBridge.generateKey(keyAlias)
        } catch (error: Exception) {
            return fallbackOrUnavailable(error, onUnavailable)
        }
        return ResolvedEncryptKey(
            keyStore = keyStore,
            key = created,
            useExplicitIv = false,
            freshlyCreated = true,
        )
    }

    private fun fallbackOrUnavailable(
        error: Throwable,
        onUnavailable: (Throwable) -> Unit,
    ): ResolvedEncryptKey? {
        if (useTestEphemeralFallback) {
            return ResolvedEncryptKey(
                keyStore = null,
                key = getOrCreateTestOnlyKey(),
                useExplicitIv = true,
                freshlyCreated = true,
            )
        }
        onUnavailable(error)
        return null
    }

    private fun resolveKeyForDecryptLocked(): SecretKey? = try {
        val keyStore = keyStoreBridge.openKeyStore()
        keyStore.getKey(keyAlias) as? SecretKey
    } catch (error: Exception) {
        if (useTestEphemeralFallback) {
            testOnlyEphemeralKey
        } else {
            throw error
        }
    }

    private fun deleteAliasQuietly(
        keyStore: KeyStoreHandle,
        deleteErrors: MutableList<Throwable>,
    ) {
        try {
            keyStore.deleteEntry(keyAlias)
        } catch (error: Exception) {
            deleteErrors.add(error)
        }
    }

    private fun isRecoverableGetKeyFailure(error: Throwable): Boolean {
        if (isTransientOrUserAuthFailure(error)) return false
        return error is UnrecoverableKeyException ||
            error is UnrecoverableEntryException ||
            error is java.security.KeyStoreException ||
            error is InvalidKeyException ||
            error is ProviderException
    }

    private fun isRecoverableEncryptKeyFailure(error: Throwable): Boolean {
        if (error is AEADBadTagException ||
            error is IllegalStateException ||
            error is IllegalArgumentException ||
            error is BadPaddingException ||
            error is IllegalBlockSizeException ||
            error is ShortBufferException
        ) {
            return false
        }
        if (isTransientOrUserAuthFailure(error)) return false
        return error is KeyPermanentlyInvalidatedException ||
            error is InvalidKeyException ||
            error is UnrecoverableKeyException ||
            error is UnrecoverableEntryException ||
            error is ProviderException ||
            error is java.security.KeyStoreException
    }

    private fun getOrCreateTestOnlyKey(): SecretKey {
        testOnlyEphemeralKey?.let { return it }
        return KeyGenerator.getInstance("AES").apply { init(256, secureRandom) }.generateKey()
            .also { testOnlyEphemeralKey = it }
    }

    private object SystemAndroidKeyStoreBridge : AndroidKeyStoreBridge {
        override fun openKeyStore(): KeyStoreHandle {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            return object : KeyStoreHandle {
                override fun getKey(alias: String): Key? = keyStore.getKey(alias, null)
                override fun containsAlias(alias: String): Boolean = keyStore.containsAlias(alias)
                override fun deleteEntry(alias: String) {
                    keyStore.deleteEntry(alias)
                }
            }
        }

        override fun generateKey(alias: String): SecretKey {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            return generator.generateKey()
        }

        override fun createCipher(): Cipher = Cipher.getInstance(TRANSFORMATION)
    }

    internal class KeyUnavailableException(message: String) : IllegalStateException(message)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16
        private const val GCM_IV_BYTES = 12
        private const val MAX_CAUSE_CHAIN_DEPTH = 8
        private val keyLock = Any()
        private val secureRandom = SecureRandom()

        internal fun isTransientOrUserAuthFailure(error: Throwable): Boolean {
            var current: Throwable? = error
            var depth = 0
            val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
            while (current != null && depth < MAX_CAUSE_CHAIN_DEPTH && visited.add(current)) {
                if (current is UserNotAuthenticatedException) return true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    Api31KeyStoreFailureInspector.isNodeBackendBusy(current)
                ) {
                    return true
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    Api33KeyStoreFailureInspector.isNodeTransientOrUserAuth(current)
                ) {
                    return true
                }
                current = current.cause
                depth += 1
            }
            return false
        }

        private fun safeErrorName(error: Throwable): String =
            error.javaClass.simpleName.ifBlank { "Exception" }

        // Robolectric 4.14 não inclui provedor AndroidKeyStore (chegou no 4.19); em testes JVM usa chave AES-256-GCM
        // efêmera em memória (nunca texto claro em disco). Em APK de produção a classe RuntimeEnvironment não existe.
        private val isRobolectricTestRuntime: Boolean by lazy {
            Build.FINGERPRINT == "robolectric" && try {
                Class.forName("org.robolectric.RuntimeEnvironment")
                true
            } catch (_: Throwable) {
                false
            }
        }
    }
}

private const val MAX_OWNER_DISPLAY_NAME_CHARS = 120

/**
 * Sanitiza um nome de cliente para exibição ao dono (notificações e painel de saúde): remove marcas
 * invisíveis/bidi e controles C0/DEL/C1, normaliza espaços/quebras de linha (inclusive `\u0085`),
 * valida via [isReadableDisplayName] (rejeita vazios, textos sem conteúdo visível como ZWJ, seletores
 * de variação ou fillers invisíveis e códigos técnicos `wa:...`, inclusive mascarados) e limita a
 * 120 chars sem partir emoji.
 */
internal fun sanitizeClientDisplayNameOrNull(raw: String?): String? {
    if (raw == null) return null
    val cleaned = contactDisplayName(raw)
    if (!isReadableDisplayName(cleaned)) return null
    val truncated = safeTake(cleaned, MAX_OWNER_DISPLAY_NAME_CHARS)
        .trimEnd { it.isWhitespace() || Character.isSpaceChar(it) }
    return truncated.takeIf(::isReadableDisplayName)
}

private const val COMECO_RESPOSTA_NAO_ENVIADA = "A resposta do pedido de "

/** [nome] nulo, vazio ou apenas invisíveis/controles: cliente sem nome, ou que apagou os dados. */
internal fun respostaNaoEnviada(nome: String?): String {
    val resolved = sanitizeClientDisplayNameOrNull(nome) ?: "cliente"
    return "$COMECO_RESPOSTA_NAO_ENVIADA$resolved já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
}

data class DismissedConfirmationWarning(
    val message: String,
    val recordedAt: Long,
    /** De quem é: duas Marias têm a mesma frase, e o aviso de uma não pode apagar o da outra. */
    val clientId: String? = null,
)

/** Sinal gravado dentro da trava de segurança e entregue FORA dela (ver [RobotAlerts.drain]). */
internal sealed interface AlertSignal {
    data object Clear : AlertSignal
    data object Failures : AlertSignal
    data class HourlyPause(val resumeAt: Long) : AlertSignal
}

internal enum class OperationalQuotaResult {
    ALLOWED,
    CONVERSATION_MINUTE_LIMIT,
    CONVERSATION_HOURLY_LIMIT,
    GLOBAL_HOURLY_LIMIT,
    REJECTED,
}

class MessagingSettings internal constructor(
    context: Context,
    private val now: () -> Long,
    private val secretBox: SecretBox,
) {
    constructor(
        context: Context,
        now: () -> Long = System::currentTimeMillis,
    ) : this(context, now, DEFAULT_SECRET_BOX)
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
    var paused: Boolean
        get() = synchronized(operationalLock) {
            releaseExpiredHourlyLimitPauseIfNeeded()
            preferences.getBoolean("paused", true)
        }
        set(value) = writePaused(value, clearFullHourlyLimit = false)

    /** Ligado ou pausado pela mão da dona: se ela liga com a cota da hora cheia, zera a janela para não parar na 1ª mensagem. */
    internal fun setPausedFromOwner(value: Boolean) =
        writePaused(value, clearFullHourlyLimit = !value, ownerOffAt = now().takeIf { value })

    /** Quando a dona desligou o robô; `null` se quem gravou `paused` por último foi outra coisa. */
    internal val ownerTurnedOffAt: Long?
        get() = if (preferences.contains(KEY_OWNER_OFF_AT)) preferences.getLong(KEY_OWNER_OFF_AT, 0L) else null

    /**
     * Indica se o robô já foi ligado ao menos uma vez desde a instalação ou limpeza, sem criar gravação nova:
     * ligar grava `paused = false` e `op_failures = 0`; desligar pela dona grava `KEY_OWNER_OFF_AT`; pausas
     * automáticas gravam `KEY_FAILURE_PAUSED` ou `KEY_HOURLY_LIMIT_PAUSED`.
     */
    internal val wasEverTurnedOn: Boolean
        get() = synchronized(operationalLock) {
            !preferences.getBoolean("paused", true) ||
                ownerTurnedOffAt != null ||
                isPausedForFailures() ||
                isPausedForGlobalHourlyLimit() ||
                preferences.contains("op_failures")
        }

    private fun writePaused(
        value: Boolean,
        clearFullHourlyLimit: Boolean,
        ownerOffAt: Long? = null,
        clearFailureState: Boolean = true,
        /** O que mais tem de gravar junto com `paused`, na mesma edição. */
        juntoComAPausa: SharedPreferences.Editor.() -> Unit = {},
    ) = synchronized(operationalLock) {
        val wasPaused = preferences.getBoolean("paused", true)
        val editor = preferences.edit()
            .putBoolean("paused", value)
            .putBoolean(KEY_HOURLY_LIMIT_PAUSED, false)
            .remove(KEY_HOURLY_LIMIT_RESUME_AT)
            // O setter puro nunca GRAVA sinal de aviso; so descarta o que ficou velho (quem pausou ou religou decidiu).
            .remove(KEY_ALERT_SIGNAL)
            // Quem pausa ou religa (a dona, uma parada de seguranca) assume o estado: a pausa da manutencao deixa de valer.
            .remove(KEY_MAINTENANCE_PAUSE)
            .remove(KEY_OWNER_OFF_AT)
        // Só o desligar da dona traz a hora, e na mesma edição de `paused`: ou gravam as duas ou nenhuma.
        if (ownerOffAt != null) editor.putLong(KEY_OWNER_OFF_AT, ownerOffAt)
        // Religar ou pausar manualmente encerra o estado de parada por falhas: sem zerar, a 1a falha depois de
        // religar ja pausava de novo (3 + 1 -> 3) e desligar apos 3 falhas/pauseForSafety mantinha FALHAS ativo.
        if (clearFailureState) editor.remove(KEY_FAILURE_PAUSED).putInt("op_failures", 0)
        editor.juntoComAPausa()
        // Olha a conta (não a marca da pausa): desligar e ligar de novo apaga a marca, mas a janela cheia ainda travaria.
        if (clearFullHourlyLimit && preferences.getInt(KEY_HOUR_COUNT, 0) >= MAX_HOURLY_REPLIES) {
            editor.remove(KEY_HOUR_COUNT).remove(KEY_HOUR_WINDOW)
        }
        // Transição pausado -> ligado: grava sinal de vida (se já houve algum) para que uma reconexão posterior
        // nunca abra janela de cegueira cobrindo o período em que o robô estava pausado. A janela de uma queda
        // ANTERIOR à pausa também some: se ficasse, a próxima reconexão (dentro de 60 min dela) a juntaria com a nova e
        // o início voltaria por cima da pausa, respondendo o que chegou enquanto a dona tinha o robô parado.
        // (O desfazer da pausa de manutenção NÃO entra aqui: ver restoreAfterFailedMaintenance.)
        // Vai ANTES de `paused = false` e num commit, como na liberação do limite por hora: o processo que morre entre as duas deixa o
        // robô pausado. Sem gravar isto não se liga o robô: falha como falha a gravação de `paused`.
        if (wasPaused && !value && preferences.getBoolean("operational", false)) {
            check(RobotWatchState(appContext, now = now).markOwnerResumed(now()))
        }
        check(editor.commit())
        // Pelo mesmo motivo do `op_failures`, as conversas que erraram antes de religar não contam mais.
        if (!value) ErrosSeguidos.zerar()
    }
    /**
     * `paused` como está gravado, SEM soltar uma pausa por limite vencida e sem a trava: não grava nada, então serve para o primeiro
     * quadro de uma tela na thread principal (a leitura de verdade, `paused`, vem depois fora dela). Pode estar atrasado no máximo até
     * a próxima leitura de `paused`.
     */
    internal val pausedAsStored: Boolean get() = preferences.getBoolean("paused", true)

    /** Indica se há pausa de manutenção gravada no disco, sem pegar [operationalLock] nem gravar nada. */
    internal val hasMaintenancePauseMarker: Boolean get() = preferences.getBoolean(KEY_MAINTENANCE_PAUSE, false)

    var testRepliesEnabled: Boolean
        get() = preferences.getBoolean("test_replies", false)
        set(value) = synchronized(operationalLock) {
            val editor = preferences.edit().putBoolean("test_replies", value)
            if (value) {
                if (operationalEnabled) {
                    editor.putBoolean("paused", true)
                        .remove(KEY_MAINTENANCE_PAUSE)
                        .remove(KEY_OWNER_OFF_AT)
                        .putBoolean(KEY_HOURLY_LIMIT_PAUSED, false)
                        .remove(KEY_HOURLY_LIMIT_RESUME_AT)
                }
                editor.putBoolean("operational", false)
            }
            check(editor.commit())
        }
    var operationalEnabled: Boolean
        get() = preferences.getBoolean("operational", false)
        set(value) = synchronized(operationalLock) {
            val editor = preferences.edit()
                .putBoolean("operational", value)
                .putBoolean("paused", true)
                .remove(KEY_MAINTENANCE_PAUSE)
                .remove(KEY_OWNER_OFF_AT)
                .putBoolean(KEY_HOURLY_LIMIT_PAUSED, false)
                .remove(KEY_HOURLY_LIMIT_RESUME_AT)
                .remove(KEY_ALERT_SIGNAL)
            if (value) editor.putBoolean("test_replies", false)
            check(editor.commit())
        }
    val listenerConnected: Boolean get() = connected
    val lastDiagnostic: String get() = preferences.getString("diagnostic", "Nenhum evento") ?: "Nenhum evento"
    val lastDiagnosticAt: Long get() = preferences.getLong("diagnostic_at", 0)
    val dismissedConfirmationWarnings: List<DismissedConfirmationWarning>
        get() = synchronized(operationalLock) { readDismissedConfirmationWarnings() }
    val lastNotificationObservation: String get() = preferences.getString("notification_observation", "Nenhuma notificação individual observada nesta versão.") ?: ""
    val lastNotificationObservedAt: Long get() = preferences.getLong("notification_observed_at", 0)

    internal fun recordNotificationObservation(value: String) {
        check(preferences.edit().putString("notification_observation", value)
            .putLong("notification_observed_at", now()).commit())
    }

    internal fun setListenerConnected(value: Boolean) {
        connected = value
        // A marca "estava conectado" sobrevive a processo morto: e o que o contador "parou sem avisar" le na proxima abertura.
        RobotWatchState(appContext).lastKnownConnected = value
    }

    internal fun activeOwnSpeechCutoff(at: Long): Long =
        RobotWatchState(appContext, now = now).activeOwnSpeechCutoff(at)

    /**
     * Entrega UMA vez o sinal de aviso que a trava gravou junto com a pausa (falhas, pausa da hora) ou com o fim dela.
     * Devolve `null` se nao ha sinal ou se ele ja ficou velho (a dona religou, a hora de voltar passou). Quem chama
     * posta/limpa a notificacao FORA da trava ([RobotAlerts.drain]); a trava so registra, nunca fala com o sistema.
     */
    internal fun takeAlertSignal(): AlertSignal? = synchronized(operationalLock) {
        val raw = preferences.getString(KEY_ALERT_SIGNAL, null) ?: return@synchronized null
        check(preferences.edit().remove(KEY_ALERT_SIGNAL).commit())
        val paused = preferences.getBoolean("paused", true)
        when {
            raw == SIGNAL_CLEAR -> AlertSignal.Clear
            raw == SIGNAL_FAILURES ->
                if (paused && isPausedForFailures()) AlertSignal.Failures else null
            raw.startsWith(SIGNAL_HOURLY_PREFIX) -> {
                val resumeAt = raw.removePrefix(SIGNAL_HOURLY_PREFIX).toLongOrNull() ?: return@synchronized null
                val stillThatPause = paused && preferences.getBoolean(KEY_HOURLY_LIMIT_PAUSED, false) &&
                    preferences.getLong(KEY_HOURLY_LIMIT_RESUME_AT, -1L) == resumeAt
                if (stillThatPause && resumeAt > now()) AlertSignal.HourlyPause(resumeAt) else null
            }
            else -> null
        }
    }

    /**
     * The last status line shown on the setup screen. Written with apply(): it is informational, may be
     * called on the main thread, and a blocking commit() here held the processing lock while waiting on
     * disk (it hung the whole test JVM on CI twice on 16/12/2026). Safety state (claims, pause) still commits.
     */
    internal fun diagnostic(value: String) {
        if (isPausedForGlobalHourlyLimit() || isPausedForFailures()) return
        preferences.edit().putString("diagnostic", value).putLong("diagnostic_at", now()).apply()
    }

    /** Vai para o diário, e não para a linha [diagnostic]: ela é trocada assim que a resposta sai. Sem texto, nome nem telefone do cliente. */
    internal fun recordTurnError(tipo: String, ponto: String, etapa: String) =
        RobotDiary(appContext, now).recordTurnError(tipo, ponto, etapa)

    internal fun recordDismissedConfirmationWarning(
        message: String,
        atEpochMs: Long = now(),
        warnedOutboxIds: Collection<String> = emptyList(),
        clientId: String? = null,
    ): Boolean = synchronized(operationalLock) {
        storeDismissedConfirmationWarningLocked(message, atEpochMs, warnedOutboxIds, clientId)
    }

    private sealed interface DismissedReadResult {
        data class Loaded(val items: List<DismissedConfirmationWarning>) : DismissedReadResult
        data object Corrupted : DismissedReadResult
        data object TemporarilyUnavailable : DismissedReadResult
    }

    private fun storeDismissedConfirmationWarningLocked(
        message: String,
        atEpochMs: Long,
        warnedOutboxIds: Collection<String>,
        clientId: String?,
    ): Boolean {
        val clean = message.trim()
        if (clean.isEmpty()) return false
        val timestamp = if (atEpochMs > 0L) atEpochMs else now()
        // Aviso sem dono marcado (gravado pela versão anterior) com a mesma frase é o mesmo aviso.
        val existing = when (val readResult = readDismissedConfirmationWarningsResult()) {
            is DismissedReadResult.Loaded -> readResult.items
            DismissedReadResult.Corrupted -> emptyList()
            DismissedReadResult.TemporarilyUnavailable -> {
                Log.w(TAG, "aviso de confirmação não gravado: avisos anteriores temporariamente indisponíveis")
                return false
            }
        }.filterNot { it.message == clean && (it.clientId == clientId || it.clientId == null) }
        val updated = (listOf(DismissedConfirmationWarning(clean, timestamp, clientId)) + existing)
            .take(MAX_DISMISSED_CONFIRMATION_WARNINGS)
        val array = JSONArray()
        for (item in updated) array.put(item.json())
        val encrypted = secretBox.encrypt(array.toString())
        if (encrypted == null) {
            Log.w(TAG, "aviso de confirmação não gravado: falha ao cifrar")
            return false
        }
        val editor = preferences.edit().putString(KEY_DISMISSED_CONFIRMATIONS, encrypted)
        val newIds = warnedOutboxIds.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
        if (newIds.isNotEmpty()) {
            val previousIds = readWarnedConfirmationOutboxIds().filterNot { it in newIds }
            val mergedIds = (newIds + previousIds).take(MAX_WARNED_CONFIRMATION_OUTBOX_IDS)
            val idsArray = JSONArray()
            for (id in mergedIds) idsArray.put(id)
            editor.putString(KEY_WARNED_CONFIRMATION_OUTBOX_IDS, idsArray.toString())
        }
        check(editor.commit())
        return true
    }

    internal fun isConfirmationWarningRecorded(outboxId: String): Boolean = synchronized(operationalLock) {
        val clean = outboxId.trim()
        clean.isNotEmpty() && clean in readWarnedConfirmationOutboxIds()
    }

    /** IDs da outbox ligados a avisos de confirmação ainda mostrados à dona (enquanto ela não tocou "Já conferi"). */
    internal fun activeWarnedConfirmationOutboxIds(): Set<String> = synchronized(operationalLock) {
        if (readDismissedConfirmationWarnings().isEmpty()) emptySet()
        else readWarnedConfirmationOutboxIds().toSet()
    }

    /**
     * O cliente apagou os dados: o nome dele sai dos avisos guardados. O aviso fica, sem nome, porque a casa ainda precisa conferir a conversa.
     */
    internal fun esquecerNomes(nomes: Collection<String>) = synchronized(operationalLock) {
        val limpos = nomes.mapNotNull(::sanitizeClientDisplayNameOrNull).distinct()
        val crus = nomes.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (limpos.isEmpty() && crus.isEmpty()) return@synchronized
        val mensagensAlvo = buildSet {
            limpos.forEach { add(respostaNaoEnviada(it)) }
            crus.forEach { add("A resposta do pedido de $it já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp.") }
        }
        val avisos = when (val readResult = readDismissedConfirmationWarningsResult()) {
            is DismissedReadResult.Loaded -> readResult.items
            DismissedReadResult.Corrupted -> emptyList()
            DismissedReadResult.TemporarilyUnavailable -> {
                Log.w(TAG, "esquecerNomes adiado: avisos de confirmação temporariamente indisponíveis")
                return@synchronized
            }
        }
        val sem = avisos.map { a -> if (a.message in mensagensAlvo) a.copy(message = respostaNaoEnviada(null)) else a }.distinctBy { it.message to it.clientId }
        val editor = preferences.edit()
        if (sem != avisos) {
            val array = JSONArray()
            for (item in sem) array.put(item.json())
            val encrypted = secretBox.encrypt(array.toString())
            if (encrypted != null) {
                editor.putString(KEY_DISMISSED_CONFIRMATIONS, encrypted)
            } else {
                Log.w(TAG, "aviso de confirmação removido após falha ao recifrar")
                editor.remove(KEY_DISMISSED_CONFIRMATIONS)
            }
        }
        val diagnostico = preferences.getString("diagnostic", null).orEmpty()
        val citado = (limpos + crus).distinct().firstOrNull { diagnostico.endsWith(" ($it)") }
        when {
            diagnostico in mensagensAlvo -> editor.putString("diagnostic", respostaNaoEnviada(null))
            citado != null -> editor.putString("diagnostic", diagnostico.removeSuffix(" ($citado)"))
        }
        check(editor.commit())
    }

    /**
     * A linha do diagnóstico é trocada pela próxima resposta que sai, e o aviso sumiria. Sem lista guardada (nada a perder), ele fica nela em
     * texto claro: não tem nome nem código do cliente. A próxima gravação que a cifra aceitar volta a cifrar tudo.
     */
    private fun guardarAvisoSemNomeLocked(atEpochMs: Long, outboxIds: List<String>): Boolean {
        val semNome = DismissedConfirmationWarning(respostaNaoEnviada(null), if (atEpochMs > 0L) atEpochMs else now(), null)
        val guardado = preferences.getString(KEY_DISMISSED_CONFIRMATIONS, null).orEmpty()
        val soSemNome = guardado.isBlank() || !guardado.startsWith(DISMISSED_ENCRYPTED_PREFIX) &&
            readDismissedConfirmationWarnings().let { lidos -> lidos.isNotEmpty() && lidos.all { it.message == semNome.message && it.clientId == null } }
        if (!soSemNome) return false
        val ids = (outboxIds + readWarnedConfirmationOutboxIds()).distinct().take(MAX_WARNED_CONFIRMATION_OUTBOX_IDS)
        check(
            preferences.edit().putString(KEY_DISMISSED_CONFIRMATIONS, JSONArray().put(semNome.json()).toString())
                .putString(KEY_WARNED_CONFIRMATION_OUTBOX_IDS, JSONArray(ids).toString()).commit(),
        )
        return true
    }

    /** Registra o aviso de confirmação não enviada se ao menos um `outboxId` ainda não foi avisado (checagem e gravação sob a mesma trava). */
    internal fun recordUnsentConfirmationWarningIfNew(
        clientName: String?,
        warnedOutboxIds: Collection<String>,
        atEpochMs: Long = now(),
        clientId: String? = null,
    ): Boolean = synchronized(operationalLock) {
        val cleanIds = warnedOutboxIds.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
        if (cleanIds.isEmpty()) return@synchronized false
        val recorded = readWarnedConfirmationOutboxIds().toHashSet()
        val unwarned = cleanIds.filter { it !in recorded }
        if (unwarned.isEmpty()) return@synchronized false
        val message = respostaNaoEnviada(clientName)
        if (!storeDismissedConfirmationWarningLocked(message, atEpochMs, unwarned, clientId)) {
            // A cifra do celular falhou e o nome não pode ir em texto claro: a casa fica sabendo sem ele. Um aviso destes que já esteja
            // na tela (com nome, talvez) continua.
            if (!preferences.getString("diagnostic", null).orEmpty().startsWith(COMECO_RESPOSTA_NAO_ENVIADA)) diagnostic(respostaNaoEnviada(null))
            return@synchronized guardarAvisoSemNomeLocked(atEpochMs, unwarned)
        }
        diagnostic(message)
        true
    }

    fun clearDismissedConfirmationWarnings(): Int = synchronized(operationalLock) {
        val existing = when (val readResult = readDismissedConfirmationWarningsResult()) {
            is DismissedReadResult.Loaded -> readResult.items
            DismissedReadResult.Corrupted -> emptyList()
            DismissedReadResult.TemporarilyUnavailable -> return@synchronized 0
        }
        if (existing.isEmpty() && !preferences.contains(KEY_DISMISSED_CONFIRMATIONS)) {
            return@synchronized 0
        }
        val editor = preferences.edit().remove(KEY_DISMISSED_CONFIRMATIONS)
        val currentDiagnostic = preferences.getString("diagnostic", null)?.trim()
        if (currentDiagnostic != null && existing.any { it.message == currentDiagnostic }) {
            editor.remove("diagnostic").remove("diagnostic_at")
        }
        check(editor.commit())
        existing.size
    }

    /** Claim before dispatch. An uncertain send is never retried: RemoteInput has no delivery receipt. */
    internal fun claim(message: IncomingMessage, now: Long): Boolean = synchronized(operationalLock) {
        val eventKey = "event_${NotificationParser.digest(message.eventKey)}"
        if (preferences.contains(eventKey)) return@synchronized false
        val chatKey = "chat_${NotificationParser.digest(message.conversationId)}"
        val previous = preferences.getLong(chatKey, Long.MIN_VALUE)
        if (previous != Long.MIN_VALUE && now >= previous && now - previous < 60_000) return@synchronized false
        val entries = preferences.all.filterKeys { it.startsWith("event_") || it.startsWith("chat_") }
        val retained = entries.filterValues { it is Long && now >= it && now - it <= 600_000 }
        if (retained.size >= 2048) return@synchronized false
        val editor = preferences.edit()
        (entries.keys - retained.keys).forEach { editor.remove(it) }
        editor.putLong(eventKey, now).putLong(chatKey, now).commit()
    }

    internal fun recordResult(result: SendResult) {
        val failures = if (result == SendResult.Sent) 0 else preferences.getInt("failures", 0) + 1
        val editor = preferences.edit().putInt("failures", failures)
        if (failures >= 3) editor.putBoolean("paused", true).remove(KEY_MAINTENANCE_PAUSE).remove(KEY_OWNER_OFF_AT)
        check(editor.commit())
        diagnostic(when {
            failures >= 3 -> "Pausado após três falhas; confira permissões e notificações."
            result == SendResult.Sent -> "Resposta de teste entregue à ação Android; recebimento não confirmado."
            result is SendResult.Unavailable -> "Evento sem ação de resposta disponível."
            else -> "Falha ao acionar resposta; não será repetida automaticamente."
        })
    }

    fun clearLocalData() = synchronized(operationalLock) { check(preferences.edit().clear().commit()) }

    fun conversationPauseReason(conversationId: String): String? = synchronized(operationalLock) {
        preferences.getString("$KEY_CHAT_PAUSE_REASON_PREFIX${NotificationParser.digest(conversationId)}", null)
    }

    /** Pure quota check used before mutating conversation or booking state. */
    internal fun checkOperationalQuota(
        conversationId: String,
        now: Long,
        generation: Long? = null,
    ): OperationalQuotaResult = synchronized(operationalLock) {
        evaluateOperationalQuota(conversationId, now, generation).result
    }

    /**
     * Consulta só de leitura (sem consumir): a próxima resposta cabe e é a ÚLTIMA vaga desta conversa
     * (por minuto ou por hora)? Devolve o teto que vai fechar, ou null se ainda há folga ou já fechou.
     */
    internal fun lastConversationQuotaReason(
        conversationId: String,
        now: Long,
        generation: Long? = null,
    ): OperationalQuotaResult? = synchronized(operationalLock) {
        val evaluated = evaluateOperationalQuota(conversationId, now, generation)
        if (evaluated.result != OperationalQuotaResult.ALLOWED) return@synchronized null
        when {
            evaluated.inMinWindow && evaluated.minCount == MAX_CONVERSATION_MINUTE_REPLIES - 1 ->
                OperationalQuotaResult.CONVERSATION_MINUTE_LIMIT
            evaluated.inChatHourWindow && evaluated.chatHourCount == MAX_CONVERSATION_HOURLY_REPLIES - 1 ->
                OperationalQuotaResult.CONVERSATION_HOURLY_LIMIT
            else -> null
        }
    }

    internal fun claimOperationalReply(
        conversationId: String,
        now: Long,
        generation: Long? = null,
    ): Boolean = claimOperationalReplyOutcome(conversationId, now, generation) == OperationalQuotaResult.ALLOWED

    internal fun claimOperationalReplyOutcome(
        conversationId: String,
        now: Long,
        generation: Long? = null,
    ): OperationalQuotaResult = synchronized(operationalLock) {
        checkNotNull(claimOperationalReplyOutcomeLocked(conversationId, now, generation, requireActive = false))
    }

    /**
     * Como [claimOperationalReplyOutcome], mas confere `operational`, `paused` (gravado, sem liberar pausa horária)
     * e `connected` sob [operationalLock] antes de avaliar ou commitar cota. Devolve `null` sem `.commit()` se inativo.
     */
    internal fun claimOperationalReplyOutcomeIfActive(
        conversationId: String,
        now: Long,
        generation: Long? = null,
    ): OperationalQuotaResult? = synchronized(operationalLock) {
        claimOperationalReplyOutcomeLocked(conversationId, now, generation, requireActive = true)
    }

    private fun claimOperationalReplyOutcomeLocked(
        conversationId: String,
        now: Long,
        generation: Long?,
        requireActive: Boolean,
    ): OperationalQuotaResult? {
        if (requireActive && (!preferences.getBoolean("operational", false) || preferences.getBoolean("paused", true) || !connected)) {
            return null
        }
        val evaluated = evaluateOperationalQuota(conversationId, now, generation)
        when (evaluated.result) {
            OperationalQuotaResult.GLOBAL_HOURLY_LIMIT -> {
                if (isPausedByOtherReason()) return OperationalQuotaResult.GLOBAL_HOURLY_LIMIT
                val currentTime = this.now()
                val resumeAt = computeHourlyLimitResumeAt(clockNow = currentTime, claimNow = now)
                check(
                    preferences.edit()
                        .putBoolean("paused", true)
                        .remove(KEY_MAINTENANCE_PAUSE)
                        .remove(KEY_OWNER_OFF_AT)
                        .putBoolean(KEY_HOURLY_LIMIT_PAUSED, true)
                        .putLong(KEY_HOURLY_LIMIT_RESUME_AT, resumeAt)
                        .putString("diagnostic", HOURLY_LIMIT_DIAGNOSTIC)
                        .putLong("diagnostic_at", currentTime)
                        .putString(KEY_ALERT_SIGNAL, "$SIGNAL_HOURLY_PREFIX$resumeAt")
                        .commit(),
                )
                return OperationalQuotaResult.GLOBAL_HOURLY_LIMIT
            }
            OperationalQuotaResult.CONVERSATION_MINUTE_LIMIT,
            OperationalQuotaResult.CONVERSATION_HOURLY_LIMIT -> {
                writeConversationPauseReason(conversationId, evaluated.result, generation)
                return evaluated.result
            }
            OperationalQuotaResult.REJECTED -> return OperationalQuotaResult.REJECTED
            OperationalQuotaResult.ALLOWED -> Unit
        }
        val editor = preferences.edit()
        val all = preferences.all
        val minuteWindows = all.filterKeys { it.startsWith(KEY_CHAT_MIN_WINDOW_PREFIX) }
        val expiredMinute = minuteWindows.filterValues { it is Long && now >= it && now - it >= 600_000L }.keys
        expiredMinute.forEach {
            editor.remove(it).remove(it.replace(KEY_CHAT_MIN_WINDOW_PREFIX, KEY_CHAT_MIN_COUNT_PREFIX))
        }
        if (!preferences.contains(evaluated.minKey) && minuteWindows.size - expiredMinute.size >= 2048) {
            return OperationalQuotaResult.REJECTED
        }
        val chatHourWindows = all.filterKeys { it.startsWith(KEY_CHAT_HOUR_WINDOW_PREFIX) }
        val expiredChatHour = chatHourWindows.filterValues { it is Long && now >= it && now - it >= HOUR_WINDOW_MS }.keys
        expiredChatHour.forEach { key ->
            val digest = key.removePrefix(KEY_CHAT_HOUR_WINDOW_PREFIX)
            editor.remove(key).remove("$KEY_CHAT_HOUR_COUNT_PREFIX$digest").remove("$KEY_CHAT_GEN_PREFIX$digest")
        }
        if (!preferences.contains(evaluated.chatHourKey) && chatHourWindows.size - expiredChatHour.size >= 2048) {
            return OperationalQuotaResult.REJECTED
        }
        val activeChatDigests = buildSet {
            for (key in minuteWindows.keys) {
                if (key !in expiredMinute) add(key.removePrefix(KEY_CHAT_MIN_WINDOW_PREFIX))
            }
            for (key in chatHourWindows.keys) {
                if (key !in expiredChatHour) add(key.removePrefix(KEY_CHAT_HOUR_WINDOW_PREFIX))
            }
        }
        for (key in all.keys) {
            if (key.startsWith(KEY_CHAT_PAUSE_REASON_PREFIX) &&
                key.removePrefix(KEY_CHAT_PAUSE_REASON_PREFIX) !in activeChatDigests
            ) {
                editor.remove(key)
            }
        }
        editor.putLong(evaluated.minKey, if (evaluated.inMinWindow) evaluated.minStart else now)
            .putInt(evaluated.minCountKey, evaluated.minCount + 1)
            .putLong(evaluated.chatHourKey, if (evaluated.inChatHourWindow) evaluated.chatHourStart else now)
            .putInt(evaluated.chatHourCountKey, evaluated.chatHourCount + 1)
            .putLong(KEY_HOUR_WINDOW, if (evaluated.inGlobalHourWindow) evaluated.globalHourStart else now)
            .putInt(KEY_HOUR_COUNT, evaluated.globalHourCount + 1)
            .remove(evaluated.pauseReasonKey)
        if (generation != null) editor.putLong(evaluated.genKey, generation)
        check(editor.commit())
        return OperationalQuotaResult.ALLOWED
    }

    /**
     * O aviso `kind` ainda faz sentido AGORA? É conferido por quem vai postar, já dentro da trava do aviso
     * ([RobotAlerts]) e logo antes de falar com o sistema: entre gravar o sinal e entregá-lo a dona pode ter pausado,
     * religado ou apagado tudo, e um aviso velho tocando com o robô já em outro estado é pior que nenhum.
     * Só lê; ordem de travas fixa: a do aviso, depois esta (nada aqui dentro chama [RobotAlerts]).
     */
    internal fun alertStillApplies(kind: RobotAlertKind, resumeAt: Long? = null): Boolean = synchronized(operationalLock) {
        if (!preferences.getBoolean("operational", false)) return@synchronized false
        when (kind) {
            // Parada por segurança (falhas, erro fatal, fila indisponível): só vale se continua parado por segurança.
            RobotAlertKind.FALHAS -> isPausedForFailures()
            RobotAlertKind.PAUSA_HORA -> {
                val expected = resumeAt ?: return@synchronized false
                preferences.getBoolean("paused", true) &&
                    preferences.getBoolean(KEY_HOURLY_LIMIT_PAUSED, false) &&
                    preferences.getLong(KEY_HOURLY_LIMIT_RESUME_AT, -1L) == expected &&
                    expected > now()
            }
            // Robô ligado que perdeu a conexão ou a permissão: só vale se ele ainda está ligado (não pausado, ou na pausa da
            // hora, que volta sozinha) E o ouvinte continua desconectado: quem decidiu avisar pode ter perdido a corrida
            // para `onListenerConnected`.
            RobotAlertKind.DESCONECTADO, RobotAlertKind.PERMISSAO ->
                (!paused || isPausedForGlobalHourlyLimit()) && !listenerConnected
            RobotAlertKind.ATIVACAO, RobotAlertKind.TESTE_VENCIDO, RobotAlertKind.PLANO_VENCIDO -> true
        }
    }

    /**
     * Pausa de segurança que a dona não pediu. Devolve `true` se o robô "estava rodando" para efeito de aviso: ligado,
     * OU em pausa da hora (que volta sozinha; trocá-la por uma pausa permanente é novidade que a dona precisa saber).
     * Lê e grava na mesma trava, para não haver janela entre uma coisa e outra.
     *
     * Se estava rodando, marca a parada como falha na mesma edição de `paused`: é a marca que faz Pedidos dizer "parou por
     * segurança" e o vigia repor o aviso. Robô que a dona já tinha parado continua sendo parada dela.
     * [diagnostico] vai junto porque, com a marca gravada (ou na pausa da hora), [diagnostic] não grava mais nada.
     */
    internal fun pauseForSafety(diagnostico: String? = null): Boolean = synchronized(operationalLock) {
        val wasRunning = !paused || isPausedForGlobalHourlyLimit()
        // Parada por falha anterior: o primeiro motivo é o que fica.
        val anotar = diagnostico.takeUnless { isPausedForFailures() }
        writePaused(true, clearFullHourlyLimit = false, clearFailureState = false) {
            if (wasRunning) putBoolean(KEY_FAILURE_PAUSED, true)
            if (anotar != null) putString("diagnostic", anotar).putLong("diagnostic_at", now())
        }
        wasRunning
    }

    /**
     * Pausa o robô enquanto a cópia é restaurada ou os dados são apagados e devolve o "desfazer": se a troca falhar ANTES
     * de gravar (o banco volta atrás e a tela diz "Nada foi alterado"), quem chamou desfaz e o robô fica como estava:
     * ligado, ou na pausa da hora que volta sozinha (com a marca de volta e o aviso), ou pausado pelo dono.
     * Só vale dentro da trava de manutenção, que impede o robô de mexer nestas chaves enquanto isso.
     */
    internal fun pauseForMaintenance(): () -> Unit = synchronized(operationalLock) {
        // Lê as chaves cruas: o getter de `paused` pode soltar uma pausa da hora vencida e mexer no que se quer guardar.
        val before = MaintenanceSnapshot(
            paused = preferences.getBoolean("paused", true),
            // Ausente é diferente de falso: instalação anterior à 0.5.2 só tem o texto do diagnóstico (ver isPausedForGlobalHourlyLimit).
            hourlyPaused = if (preferences.contains(KEY_HOURLY_LIMIT_PAUSED)) preferences.getBoolean(KEY_HOURLY_LIMIT_PAUSED, false) else null,
            hourlyResumeAt = if (preferences.contains(KEY_HOURLY_LIMIT_RESUME_AT)) preferences.getLong(KEY_HOURLY_LIMIT_RESUME_AT, -1L) else null,
            alertSignal = preferences.getString(KEY_ALERT_SIGNAL, null),
            failurePaused = preferences.getBoolean(KEY_FAILURE_PAUSED, false),
            failures = if (preferences.contains("op_failures")) preferences.getInt("op_failures", 0) else null,
            ownerOffAt = ownerTurnedOffAt,
        )
        try {
            paused = true
            // Depois do setter (que apaga a marca): a pausa agora e a da manutencao e so ela pode ser desfeita.
            check(preferences.edit().putBoolean(KEY_MAINTENANCE_PAUSE, true).commit())
        } catch (failure: Throwable) {
            // A pausa falhou no MEIO (o robo ja pode estar pausado, sem a marca): ninguem recebe o "desfazer", entao devolve aqui,
            // sem depender da marca. Estamos dentro da trava de manutencao, ninguem mais mexe nestas chaves.
            try {
                applyMaintenanceSnapshot(before)
            } catch (undoFailure: Throwable) {
                failure.addSuppressed(undoFailure)
            }
            throw failure
        }
        return@synchronized { synchronized(operationalLock) { restoreAfterFailedMaintenance(before) } }
    }

    private class MaintenanceSnapshot(
        val paused: Boolean,
        val hourlyPaused: Boolean?,
        val hourlyResumeAt: Long?,
        val alertSignal: String?,
        val failurePaused: Boolean,
        val failures: Int?,
        val ownerOffAt: Long?,
    )

    private fun restoreAfterFailedMaintenance(before: MaintenanceSnapshot) {
        // A foto foi tirada ANTES da manutencao. Se a dona pausou/religou, ou uma parada de seguranca agiu, no meio do
        // caminho, a marca sumiu e o estado de agora vale mais que a foto: nada a devolver. Nao se compara o valor de
        // `paused`: a pausa da dona tambem grava `true`.
        if (!preferences.getBoolean(KEY_MAINTENANCE_PAUSE, false)) return
        applyMaintenanceSnapshot(before)
    }

    /** Devolve as chaves da pausa ao que a foto guardou, sem olhar a marca (quem chama decide se ainda vale devolver). */
    private fun applyMaintenanceSnapshot(before: MaintenanceSnapshot) {
        val editor = preferences.edit()
            .remove(KEY_MAINTENANCE_PAUSE)
            .putBoolean("paused", before.paused)
        if (before.failures != null) editor.putInt("op_failures", before.failures) else editor.remove("op_failures")
        if (before.hourlyPaused != null) editor.putBoolean(KEY_HOURLY_LIMIT_PAUSED, before.hourlyPaused) else editor.remove(KEY_HOURLY_LIMIT_PAUSED)
        if (before.hourlyResumeAt != null) editor.putLong(KEY_HOURLY_LIMIT_RESUME_AT, before.hourlyResumeAt) else editor.remove(KEY_HOURLY_LIMIT_RESUME_AT)
        if (before.alertSignal != null) editor.putString(KEY_ALERT_SIGNAL, before.alertSignal) else editor.remove(KEY_ALERT_SIGNAL)
        if (before.failurePaused) editor.putBoolean(KEY_FAILURE_PAUSED, true) else editor.remove(KEY_FAILURE_PAUSED)
        if (before.ownerOffAt != null) editor.putLong(KEY_OWNER_OFF_AT, before.ownerOffAt) else editor.remove(KEY_OWNER_OFF_AT)
        check(editor.commit())
        // Mesma regra do despausar manual para o sinal de vida: a janela de cegueira nunca cobre o tempo em que o robô ficou
        // pausado aqui. A janela de uma queda anterior NÃO se zera: a manutenção durou segundos, segurou a trava de
        // processamento (nada foi consumido) e falhou antes de gravar, então a memória do robô segue valendo
        // (ver DataMaintenanceLock.markDatabaseUntouched). Zerar a janela da dona (setter de `paused`) é outro caso.
        if (!before.paused && preferences.getBoolean("operational", false)) {
            try {
                val watch = RobotWatchState(appContext, now = now)
                if (watch.lastAliveAt > 0L) watch.recordAlive(now(), force = true)
            } catch (_: RuntimeException) { }
        }
    }

    /** Segura a trava das pausas (reentrante): o que decide a partir de `paused` e grava junto não é interrompido por uma pausa nem por uma liberação. */
    internal fun <T> underOperationalLock(block: () -> T): T = synchronized(operationalLock) { block() }

    /** Em pausa só pelo limite da hora, que volta sozinha: para efeito de aviso, o robô conta como ligado. */
    internal fun pausedOnlyForHourlyLimit(): Boolean = synchronized(operationalLock) { isPausedForGlobalHourlyLimit() }

    /** Hora em que a pausa por limite de mensagens acaba sozinha, ou `null` fora dela (ou depois da hora). */
    internal fun hourlyLimitResumeAt(): Long? = synchronized(operationalLock) {
        releaseExpiredHourlyLimitPauseIfNeeded()
        if (!preferences.getBoolean("paused", false) || !preferences.getBoolean(KEY_HOURLY_LIMIT_PAUSED, false)) {
            return@synchronized null
        }
        if (isPausedForFailures()) return@synchronized null
        val stored = preferences.getLong(KEY_HOURLY_LIMIT_RESUME_AT, -1L)
        val windowStart = preferences.getLong(KEY_HOUR_WINDOW, -1L)
        val resumeAt = when {
            stored >= 0L -> stored
            windowStart >= 0L -> addClamped(windowStart, HOUR_WINDOW_MS)
            else -> return@synchronized null
        }
        resumeAt.takeIf { it > now() }
    }

    /** Parado por falha, e ainda pausado: 3 envios que não saíram ou [pauseForSafety]. */
    internal fun pausedForFailures(): Boolean = synchronized(operationalLock) { isPausedForFailures() }

    internal fun pauseForGlobalHourlyLimit() = synchronized(operationalLock) {
        if (isPausedByOtherReason()) return@synchronized
        val currentTime = now()
        val resumeAt = computeHourlyLimitResumeAt(clockNow = currentTime)
        val editor = preferences.edit()
            .putBoolean("paused", true)
            .remove(KEY_MAINTENANCE_PAUSE)
            .remove(KEY_OWNER_OFF_AT)
            .putBoolean(KEY_HOURLY_LIMIT_PAUSED, true)
            .putLong(KEY_HOURLY_LIMIT_RESUME_AT, resumeAt)
            .putString("diagnostic", HOURLY_LIMIT_DIAGNOSTIC)
            .putLong("diagnostic_at", currentTime)
            .putString(KEY_ALERT_SIGNAL, "$SIGNAL_HOURLY_PREFIX$resumeAt")
        if (preferences.getLong(KEY_HOUR_WINDOW, -1L) < 0L) {
            editor.putLong(KEY_HOUR_WINDOW, currentTime)
        }
        check(editor.commit())
    }

    internal fun recordConversationQuotaPause(
        conversationId: String,
        reason: OperationalQuotaResult,
        generation: Long? = null,
    ) = synchronized(operationalLock) {
        writeConversationPauseReason(conversationId, reason, generation)
    }

    internal fun recordOperationalResult(result: SendResult) = synchronized(operationalLock) {
        if (result is SendResult.Unavailable && (isPausedForGlobalHourlyLimit() || isPausedForFailures())) {
            return@synchronized
        }
        // Per-conversation or global rate-limit refusals are safety throttles, never device failures.
        if (isQuotaUnavailable(result)) {
            return@synchronized
        }
        // Normal notification races (dismissed, replaced, updated, expired, binding/pause changed)
        // never count toward the global failure circuit breaker or reset an existing failure streak.
        if (isRaceUnavailable(result)) {
            diagnostic("Resposta não concluída; confira a conversa. Nenhum reenvio incerto será feito.")
            return@synchronized
        }
        val failures = if (result == SendResult.Sent) 0 else (preferences.getInt("op_failures", 0) + 1).coerceAtMost(3)
        val editor = preferences.edit().putInt("op_failures", failures)
        if (failures >= 3) {
            // So avisa a dona se o robo estava LIGADO: se ela ja o tinha pausado (ou ja estava parado), nao ha novidade.
            // A pausa da hora conta como "ligado": a 3a falha a troca por uma pausa que NAO volta sozinha, e o aviso
            // quieto "volta sozinho as HH:mm" ficaria na bandeja mentindo. Le a marca da hora ANTES de apaga-la abaixo.
            val wasRunningOrHourly = !preferences.getBoolean("paused", true) || isPausedForGlobalHourlyLimit()
            if (wasRunningOrHourly) editor.putString(KEY_ALERT_SIGNAL, SIGNAL_FAILURES)
            editor.putBoolean("paused", true)
            editor.remove(KEY_MAINTENANCE_PAUSE)
            editor.remove(KEY_OWNER_OFF_AT)
            editor.putBoolean(KEY_FAILURE_PAUSED, true)
            editor.putBoolean(KEY_HOURLY_LIMIT_PAUSED, false)
            editor.remove(KEY_HOURLY_LIMIT_RESUME_AT)
        } else if (result == SendResult.Sent) {
            editor.remove(KEY_FAILURE_PAUSED)
        }
        check(editor.putString("diagnostic", when {
            failures >= 3 -> FAILURE_PAUSE_DIAGNOSTIC
            result == SendResult.Sent -> "Resposta encaminhada à ação Android; entrega não confirmada."
            else -> "Resposta não concluída; confira a conversa. Nenhum reenvio incerto será feito."
        }).putLong("diagnostic_at", now()).commit())
    }

    private data class QuotaEvaluation(
        val result: OperationalQuotaResult,
        val minKey: String = "",
        val minCountKey: String = "",
        val minStart: Long = -1L,
        val inMinWindow: Boolean = false,
        val minCount: Int = 0,
        val chatHourKey: String = "",
        val chatHourCountKey: String = "",
        val chatHourStart: Long = -1L,
        val inChatHourWindow: Boolean = false,
        val chatHourCount: Int = 0,
        val globalHourStart: Long = -1L,
        val inGlobalHourWindow: Boolean = false,
        val globalHourCount: Int = 0,
        val genKey: String = "",
        val pauseReasonKey: String = "",
    )

    private fun evaluateOperationalQuota(
        conversationId: String,
        now: Long,
        generation: Long?,
    ): QuotaEvaluation {
        if (now < 0) return QuotaEvaluation(OperationalQuotaResult.REJECTED)
        val digest = NotificationParser.digest(conversationId)
        val minKey = "$KEY_CHAT_MIN_WINDOW_PREFIX$digest"
        val minCountKey = "$KEY_CHAT_MIN_COUNT_PREFIX$digest"
        val chatHourKey = "$KEY_CHAT_HOUR_WINDOW_PREFIX$digest"
        val chatHourCountKey = "$KEY_CHAT_HOUR_COUNT_PREFIX$digest"
        val genKey = "$KEY_CHAT_GEN_PREFIX$digest"
        val pauseReasonKey = "$KEY_CHAT_PAUSE_REASON_PREFIX$digest"

        val storedGen = preferences.getLong(genKey, -1L)
        // Explicit operator resume/relink/unblock changes automationSince and clears per-conversation quota.
        val resetForGeneration = generation != null && storedGen >= 0L && generation != storedGen

        val minStart = if (resetForGeneration) -1L else preferences.getLong(minKey, -1L)
        if (!resetForGeneration && minStart >= 0 && now < minStart && minStart - now <= FUTURE_GENERATION_TOLERANCE_MS) {
            return QuotaEvaluation(OperationalQuotaResult.REJECTED)
        }
        val inMinWindow = !resetForGeneration && minStart >= 0 && now >= minStart && now - minStart < MINUTE_WINDOW_MS
        val minCount = if (inMinWindow) preferences.getInt(minCountKey, 0) else 0
        if (minCount >= MAX_CONVERSATION_MINUTE_REPLIES) {
            return QuotaEvaluation(OperationalQuotaResult.CONVERSATION_MINUTE_LIMIT)
        }

        val chatHourStart = if (resetForGeneration) -1L else preferences.getLong(chatHourKey, -1L)
        val inChatHourWindow = !resetForGeneration && chatHourStart >= 0 && now >= chatHourStart && now - chatHourStart < HOUR_WINDOW_MS
        val chatHourCount = if (inChatHourWindow) preferences.getInt(chatHourCountKey, 0) else 0
        if (chatHourCount >= MAX_CONVERSATION_HOURLY_REPLIES) {
            return QuotaEvaluation(OperationalQuotaResult.CONVERSATION_HOURLY_LIMIT)
        }

        val globalHourStart = preferences.getLong(KEY_HOUR_WINDOW, -1L)
        val inGlobalHourWindow = globalHourStart >= 0 && now >= globalHourStart && now - globalHourStart < HOUR_WINDOW_MS
        val globalHourCount = if (inGlobalHourWindow) preferences.getInt(KEY_HOUR_COUNT, 0) else 0
        if (globalHourCount >= MAX_HOURLY_REPLIES) {
            return QuotaEvaluation(OperationalQuotaResult.GLOBAL_HOURLY_LIMIT)
        }

        return QuotaEvaluation(
            result = OperationalQuotaResult.ALLOWED,
            minKey = minKey,
            minCountKey = minCountKey,
            minStart = minStart,
            inMinWindow = inMinWindow,
            minCount = minCount,
            chatHourKey = chatHourKey,
            chatHourCountKey = chatHourCountKey,
            chatHourStart = chatHourStart,
            inChatHourWindow = inChatHourWindow,
            chatHourCount = chatHourCount,
            globalHourStart = globalHourStart,
            inGlobalHourWindow = inGlobalHourWindow,
            globalHourCount = globalHourCount,
            genKey = genKey,
            pauseReasonKey = pauseReasonKey,
        )
    }

    private fun writeConversationPauseReason(
        conversationId: String,
        reason: OperationalQuotaResult,
        generation: Long?,
    ) {
        val text = when (reason) {
            OperationalQuotaResult.CONVERSATION_MINUTE_LIMIT -> CONVERSATION_MINUTE_PAUSE_REASON
            OperationalQuotaResult.CONVERSATION_HOURLY_LIMIT -> CONVERSATION_HOURLY_PAUSE_REASON
            else -> return
        }
        val digest = NotificationParser.digest(conversationId)
        val editor = preferences.edit().putString("$KEY_CHAT_PAUSE_REASON_PREFIX$digest", text)
        if (generation != null) editor.putLong("$KEY_CHAT_GEN_PREFIX$digest", generation)
        if (!isPausedForGlobalHourlyLimit() && !isPausedForFailures()) {
            editor.putString("diagnostic", text).putLong("diagnostic_at", now())
        }
        check(editor.commit())
    }

    private fun DismissedConfirmationWarning.json() =
        JSONObject().put("message", message).put("recordedAt", recordedAt).also { if (clientId != null) it.put("clientId", clientId) }

    private fun readDismissedConfirmationWarnings(): List<DismissedConfirmationWarning> =
        when (val result = readDismissedConfirmationWarningsResult()) {
            is DismissedReadResult.Loaded -> result.items
            DismissedReadResult.Corrupted,
            DismissedReadResult.TemporarilyUnavailable -> emptyList()
        }

    private fun readDismissedConfirmationWarningsResult(): DismissedReadResult {
        val raw = preferences.getString(KEY_DISMISSED_CONFIRMATIONS, null)
            ?: return DismissedReadResult.Loaded(emptyList())
        if (raw.isBlank()) return DismissedReadResult.Loaded(emptyList())
        val jsonText = if (raw.startsWith(DISMISSED_ENCRYPTED_PREFIX)) {
            try {
                secretBox.decrypt(raw)
            } catch (error: Exception) {
                val errorName = error.javaClass.simpleName.ifBlank { "Exception" }
                if (AndroidKeyStoreSecretBox.isTransientOrUserAuthFailure(error)) {
                    Log.w(TAG, "avisos de confirmação temporariamente indisponíveis: $errorName")
                    return DismissedReadResult.TemporarilyUnavailable
                }
                Log.w(TAG, "não consegui decifrar avisos de confirmação: $errorName")
                return DismissedReadResult.Corrupted
            }
        } else {
            // Legado em texto claro: leitura transparente para migração; a próxima escrita regrava cifrado.
            raw
        }
        return try {
            val array = JSONArray(jsonText)
            val items = buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val message = obj.optString("message", "").trim()
                    val recordedAt = obj.optLong("recordedAt", 0L)
                    if (message.isNotEmpty()) {
                        add(DismissedConfirmationWarning(message, recordedAt, obj.optString("clientId", "").ifEmpty { null }))
                    }
                }
            }
            DismissedReadResult.Loaded(items)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui ler avisos de confirmação: ${error.javaClass.simpleName.ifBlank { "Exception" }}")
            DismissedReadResult.Corrupted
        }
    }

    private fun readWarnedConfirmationOutboxIds(): List<String> {
        val raw = preferences.getString(KEY_WARNED_CONFIRMATION_OUTBOX_IDS, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val id = array.optString(i, "").trim()
                    if (id.isNotEmpty()) add(id)
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui ler ids de avisos de confirmação: ${error.javaClass.simpleName.ifBlank { "Exception" }}")
            emptyList()
        }
    }

    // A pause the owner (or a safety stop) already set must never be turned into one that resumes by itself:
    // `paused` is read outside this lock before the claim, so the 301st claim can land right after "Pausar".
    private fun isPausedByOtherReason(): Boolean =
        preferences.getBoolean("paused", false) && !preferences.getBoolean(KEY_HOURLY_LIMIT_PAUSED, false)

    private fun releaseExpiredHourlyLimitPauseIfNeeded() {
        // Only a pause this version marked as hourly-limit is released by itself. A 0.5.x install paused with
        // just the diagnostic text may be a manual or safety pause the owner made afterwards (Opus review 17/12).
        if (!preferences.getBoolean("paused", false) || !preferences.getBoolean(KEY_HOURLY_LIMIT_PAUSED, false)) return
        if (isPausedForFailures()) return
        val currentTime = now()
        val storedResumeAt = preferences.getLong(KEY_HOURLY_LIMIT_RESUME_AT, -1L)
        val windowStart = preferences.getLong(KEY_HOUR_WINDOW, -1L)
        val resumeAt = when {
            storedResumeAt >= 0L -> storedResumeAt
            windowStart >= 0L -> addClamped(windowStart, HOUR_WINDOW_MS)
            else -> return
        }
        // Relógio que andou para trás (data adiantada acertada pela rede): uma pausa que foi marcada com o relógio
        // adiantado ficaria presa pelo tamanho inteiro do recuo, horas ou dias, depois de o aviso já ter sumido. Nunca
        // se marca "volta em" mais longe que a janela de 1 h; mais que isso (com folga para ajuste pequeno) só vem de recuo.
        val clockWentBack = resumeAt - currentTime > HOUR_WINDOW_MS + CLOCK_BACK_SLACK_MS
        if (currentTime < resumeAt && !clockWentBack) return
        // Mesma regra do despausar manual: a janela de cegueira nunca cobre o tempo em que o limite por hora pausava. (Esta liberação
        // grava as preferências direto, sem passar pelo setter de `paused`, que é quem limpa a janela quando a dona despausa.)
        // A barreira e o sinal de vida vão ANTES de `paused = false`, num commit só (caça K2b): um processo que morre entre as duas
        // gravações deixa o robô pausado e a liberação roda de novo, sem mudar nada que já gravou. Na ordem inversa o `paused = false`
        // chegava ao disco sozinho e o processo novo nunca mais liberava: a janela abria do sinal de vida antigo, DENTRO da pausa.
        // Sem gravar a barreira não se solta o robô (o disco que recusa aqui recusaria `paused` também): tenta de novo na próxima leitura.
        // Com o relógio recuado, resumeAt está no futuro distante: gravar isso como "vivo até lá" cobriria dias de cegueira.
        val releasedAt = if (clockWentBack) currentTime else resumeAt
        // A janela de uma queda ANTERIOR à pausa NÃO se apaga aqui (ela pode estar sendo atendida, com o ouvinte conectado: uma
        // pausa de 2 min não pode recusar por idade os chats dela, mesmo erro do desfazer da manutenção). O que se impede é uma
        // queda POSTERIOR juntar-se a ela por cima do tempo pausado: ela fica intacta até lá e, se uma queda nova vier, é
        // substituída (ver markPauseReleased).
        val watchSaved = try {
            RobotWatchState(appContext, now = now).markPauseReleasedAndAlive(releasedAt, clockNow = currentTime)
        } catch (_: RuntimeException) {
            false
        }
        if (!watchSaved) return
        check(
            preferences.edit()
                .putBoolean("paused", false)
                .remove(KEY_OWNER_OFF_AT)
                .remove(KEY_HOURLY_LIMIT_PAUSED)
                .remove(KEY_HOURLY_LIMIT_RESUME_AT)
                .remove(KEY_HOUR_COUNT)
                .remove(KEY_HOUR_WINDOW)
                .putString("diagnostic", HOURLY_LIMIT_RECOVERED_DIAGNOSTIC)
                .putLong("diagnostic_at", currentTime)
                .putString(KEY_ALERT_SIGNAL, SIGNAL_CLEAR)
                .commit(),
        )
    }

    private fun computeHourlyLimitResumeAt(clockNow: Long, claimNow: Long? = null): Long {
        val windowStart = preferences.getLong(KEY_HOUR_WINDOW, -1L)
        if (windowStart >= 0L && clockNow >= windowStart && clockNow - windowStart < HOUR_WINDOW_MS) {
            return addClamped(windowStart, HOUR_WINDOW_MS)
        }
        if (claimNow != null && windowStart >= 0L && claimNow >= windowStart && claimNow - windowStart < HOUR_WINDOW_MS) {
            val remainingMs = HOUR_WINDOW_MS - (claimNow - windowStart)
            return addClamped(clockNow, remainingMs)
        }
        return addClamped(clockNow, HOUR_WINDOW_MS)
    }

    private fun addClamped(base: Long, delta: Long): Long =
        if (base > Long.MAX_VALUE - delta) Long.MAX_VALUE else base + delta

    private fun isPausedForGlobalHourlyLimit(): Boolean =
        preferences.getBoolean("paused", false) &&
            (preferences.getBoolean(KEY_HOURLY_LIMIT_PAUSED, false) ||
                // Installs paused by the hourly limit before 0.5.2 have only the diagnostic text.
                (!preferences.contains(KEY_HOURLY_LIMIT_PAUSED) &&
                    preferences.getString("diagnostic", null) == HOURLY_LIMIT_DIAGNOSTIC))

    private fun isPausedForFailures(): Boolean =
        preferences.getBoolean("paused", false) &&
            (preferences.getBoolean(KEY_FAILURE_PAUSED, false) ||
                preferences.getInt("op_failures", 0) >= 3)

    companion object {
        private const val TAG = "MessagingSettings"
        @Volatile private var connected = false
        private val operationalLock = Any()
        private const val KEY_HOURLY_LIMIT_PAUSED = "op_hourly_limit_paused"
        private const val KEY_HOURLY_LIMIT_RESUME_AT = "op_hourly_limit_resume_at"
        private const val KEY_FAILURE_PAUSED = "op_failure_paused"
        private const val KEY_ALERT_SIGNAL = "op_alert_signal"
        /** Marca "esta pausa e a da manutencao" (restaurar/apagar): qualquer outra escrita de `paused` a apaga. */
        private const val KEY_MAINTENANCE_PAUSE = "op_maintenance_pause"
        private const val KEY_OWNER_OFF_AT = "op_owner_off_at"
        private const val SIGNAL_CLEAR = "clear"
        private const val SIGNAL_FAILURES = "failures"
        private const val SIGNAL_HOURLY_PREFIX = "hourly:"
        private const val KEY_DISMISSED_CONFIRMATIONS = "op_dismissed_confirmations"
        internal const val DISMISSED_ENCRYPTED_PREFIX = "enc1:"
        private val DEFAULT_SECRET_BOX = AndroidKeyStoreSecretBox(
            keyAlias = "rango_dismissed_confirmations_v1",
            aad = "op_dismissed_confirmations",
            tag = TAG,
            encryptFailureMessage = "não consegui cifrar avisos de confirmação",
            keyStoreUnavailableMessage = "AndroidKeyStore indisponível ao cifrar avisos",
        )
        private const val KEY_WARNED_CONFIRMATION_OUTBOX_IDS = "op_warned_confirmation_outbox_ids"
        internal const val MAX_DISMISSED_CONFIRMATION_WARNINGS = 5
        private const val MAX_WARNED_CONFIRMATION_OUTBOX_IDS = 64
        internal const val FAILURE_PAUSE_DIAGNOSTIC =
            "Automação pausada após três falhas. Confira notificações e conversas."
        private const val KEY_HOUR_WINDOW = "op_hour_window"
        private const val KEY_HOUR_COUNT = "op_hour_count"
        private const val KEY_CHAT_MIN_WINDOW_PREFIX = "op_window_"
        private const val KEY_CHAT_MIN_COUNT_PREFIX = "op_count_"
        private const val KEY_CHAT_HOUR_WINDOW_PREFIX = "op_chat_hour_window_"
        private const val KEY_CHAT_HOUR_COUNT_PREFIX = "op_chat_hour_count_"
        private const val KEY_CHAT_GEN_PREFIX = "op_chat_gen_"
        private const val KEY_CHAT_PAUSE_REASON_PREFIX = "op_chat_pause_reason_"
        // Quando bate, o robô para para TODOS os clientes: só pode barrar defeito, nunca uma sexta cheia. Medido em ClienteAutomaticoTest
        // (respostas por pedido) contra 30 a 40 pedidos na hora do pico, mais quem só pergunta. O robô responde; nunca puxa conversa.
        internal const val MAX_HOURLY_REPLIES = 900
        // Por conversa: um pedido de adega (cardápio, carrinho, bairro, endereço, pagamento, resumo) passa de
        // 12 respostas num minuto e de 30 na hora; o espaçamento de 2,5 a 6 s já limita a ~24/min, então estes
        // tetos só barram rajada anormal. Laço robô-robô não é daqui: o loop-breaker e o eco cuidam do que o robô
        // não entende, e a "loja fechada" tem trava própria (avisa uma vez por conversa, em OrderStateMachine),
        // porque essa resposta não conta como "não entendi" e zerava o loop-breaker.
        internal const val MAX_CONVERSATION_MINUTE_REPLIES = 20
        // Restaurante, um número por vez: pedido grande (12 marmitas, 10 macarrões ou 11 açaís completos) passa de 120 e fica abaixo de 239 (medido em UltimaRespostaAvisaTest); 240 cobre sem deixar uma conversa comer o teto geral.
        internal const val MAX_CONVERSATION_HOURLY_REPLIES = 240
        internal const val MINUTE_WINDOW_MS = 60_000L
        internal const val HOUR_WINDOW_MS = 3_600_000L
        /** Folga para ajuste pequeno do relógio (rede) antes de tratar o recuo como "data errada acertada". */
        private const val CLOCK_BACK_SLACK_MS = 10 * 60_000L
        internal const val HOURLY_LIMIT_DIAGNOSTIC = "Muitas respostas em pouco tempo; robô pausado por segurança."
        internal const val HOURLY_LIMIT_RECOVERED_DIAGNOSTIC = "Limite da hora terminou; robô voltou a responder."
        internal const val CONVERSATION_MINUTE_PAUSE_REASON =
            "Conversa pausada por excesso de mensagens em 1 minuto; demais clientes seguem normalmente."
        internal const val CONVERSATION_HOURLY_PAUSE_REASON =
            "Conversa pausada por excesso de respostas na última hora; demais clientes seguem normalmente."
        internal const val RATE_LIMIT_UNAVAILABLE_REASON = "Limite de envio atingido nesta conversa."

        internal fun isQuotaUnavailable(result: SendResult): Boolean =
            result is SendResult.Unavailable && result.reason in QUOTA_UNAVAILABLE_REASONS

        internal fun isRaceUnavailable(result: SendResult): Boolean =
            result is SendResult.Unavailable && result.reason in RACE_UNAVAILABLE_REASONS

        private val QUOTA_UNAVAILABLE_REASONS = setOf(
            HOURLY_LIMIT_DIAGNOSTIC,
            CONVERSATION_MINUTE_PAUSE_REASON,
            CONVERSATION_HOURLY_PAUSE_REASON,
            RATE_LIMIT_UNAVAILABLE_REASON,
        )

        private val RACE_UNAVAILABLE_REASONS = setOf(
            "Notificação substituída",
            "Notificação atualizada",
            "Notificação indisponível",
            "Evento fora do prazo",
            "Evento indisponível",
            "Automação pausada",
            "Vínculo ou autorização alterados",
            "Conversa não vinculada",
        )
    }
}

class TestReplyProcessor(
    private val settings: MessagingSettings,
    private val adapter: MessagingAdapter,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun process(message: IncomingMessage) {
        onBeforeLockForTest?.invoke()
        processing.withLock {
            if (settings.paused || !settings.testRepliesEnabled) {
                settings.diagnostic("Evento observado; respostas de teste desativadas.")
                return@withLock
            }
            val currentTime = now()
            if (currentTime < message.timestamp || currentTime - message.timestamp > 300_000) {
                settings.diagnostic("Evento antigo ou data inválida; resposta ignorada.")
                return@withLock
            }
            if (!isTestCommand(message.body)) {
                settings.diagnostic("Evento observado; não é o comando de teste.")
                return@withLock
            }
            if (!settings.claim(message, currentTime)) {
                settings.diagnostic("Evento duplicado ou limitado; nenhuma resposta enviada.")
                return@withLock
            }
            if (settings.paused || !settings.testRepliesEnabled) return@withLock
            settings.recordResult(adapter.send(message.conversationId, REPLY))
        }
    }
    companion object {
        private val processing = Mutex()
        /** Costura de teste: executada imediatamente antes de adquirir [processing]. */
        @Volatile internal var onBeforeLockForTest: (() -> Unit)? = null
        private val TEST_COMMANDS = setOf("teste adega flow")
        private val TEST_COMMAND_SPACES = Regex("[\\s\\u00A0\\u2007\\u202F]+")
        private const val TEST_COMMAND_EDGE_TRIM = "*_~`!?., "
        internal fun isTestCommand(value: CharSequence?): Boolean {
            if (value == null) return false
            val normalized = Normalizer.normalize(
                stripIgnoredNameProbeCodePoints(value.toString()),
                Normalizer.Form.NFC,
            )
                .replace(TEST_COMMAND_SPACES, " ")
                .trim { it in TEST_COMMAND_EDGE_TRIM }
                .lowercase(Locale.ROOT)
            return normalized in TEST_COMMANDS
        }
        const val REPLY = "Rango em Dia: resposta de teste recebida. Nenhum pedido foi criado."
    }
}

/**
 * O pedido ainda está em andamento? Cancelado ou já entregue não pede aviso à dona. A chave `confirm:<evento>|o:<pedido>`
 * aponta o pedido; sem o ponteiro não há como conferir e vale avisar.
 */
internal suspend fun savedOrderStillStands(db: AppDatabase, deduplicationKey: String): Boolean {
    val orderId = deduplicationKey.substringAfter(OrderConversationCoordinator.CONFIRMATION_ORDER_MARKER, "")
    if (orderId.isEmpty()) return true
    return db.orders().order(orderId)?.status.let { it != null && it != "CANCELLED" && it != "DELIVERED" }
}

internal suspend fun recordUnsentConfirmationWarning(
    db: AppDatabase,
    settings: MessagingSettings,
    clientId: String?,
    confirmations: List<OutboxEntity>,
) {
    if (confirmations.isEmpty()) return
    try {
        val standing = confirmations
            .distinctBy { it.id }
            .filter { !settings.isConfirmationWarningRecorded(it.id) && savedOrderStillStands(db, it.deduplicationKey) }
        if (standing.isEmpty()) return
        val ids = standing.map { it.id }
        val clientName = clientId?.takeIf { it.isNotBlank() }?.let { db.dao().client(it)?.name }
        settings.recordUnsentConfirmationWarningIfNew(clientName, ids, clientId = clientId)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        // A gravação no banco já valeu; falha ao registrar o aviso não pode fazer a ação parecer falhada.
        Log.w("MessagingSettings", "aviso de confirmação não registrado: ${error.javaClass.simpleName.ifBlank { "Exception" }}")
    }
}
