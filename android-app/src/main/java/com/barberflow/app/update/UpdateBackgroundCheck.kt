package com.barberflow.app.update

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.barberflow.app.BuildConfig
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

/**
 * Checagem de nova versão em segundo plano pegando carona no alarme do vigia do robô (`RobotWatchdog`).
 *
 * Estratégia de tempo dentro do `goAsync()` do receptor do vigia (~10 s de orçamento no Android):
 * - Roda de forma síncrona na thread de fundo do vigia (mantendo o processo vivo durante o `goAsync()`,
 *   sem disparar alarme novo nem deixar thread solta sujeita ao congelamento do Android após `pending.finish()`).
 * - Usa [UpdateClient] com timeouts curtos (3 s conexão, 3 s leitura, 5 s teto HTTP) somados a um teto
 *   rígido de 6 s via executor daemon limitado ([networkExecutor] + `Future.get`), protegendo o orçamento
 *   de ~10 s do `goAsync()` mesmo se o DNS travar ignorando o `connectTimeout`.
 * - Frequência máxima de 1 vez a cada 1 h em carimbo próprio (`last_background_check_ms`); uma checagem
 *   recente ao abrir o app (`last_auto_check_ms`) também conta como checado sem misturar os dois carimbos.
 * - Canal não configurado, rede fora, 404 (ex.: repositório ainda sem canal), assinatura inválida ou
 *   timeout falham em silêncio: sem notificação, sem erro na tela e sem jamais quebrar o vigia.
 * - Nunca baixa nem instala sozinha.
 */
internal object UpdateBackgroundCheck {
    private const val TAG = "UpdateBackgroundCheck"

    const val ACTION_CHECK: String = "com.robopedidos.app.UPDATE_CHECK_TICK"
    const val INTERVAL_MS: Long = 1L * 60L * 60L * 1000L
    const val ALARM_INTERVAL_MS: Long = 4L * 60L * 60L * 1000L
    const val CONNECT_TIMEOUT_MS: Int = 3_000
    const val READ_TIMEOUT_MS: Int = 3_000
    const val HTTP_DEADLINE_NANOS: Long = 5_000_000_000L
    const val HARD_TIMEOUT_MS: Long = 6_000L
    /** Orçamento seguro dentro do teto de ~10 s do `goAsync()` de [UpdateCheckReceiver]. */
    internal const val SAFE_RECEIVER_BUDGET_MS: Long = 7_500L
    /** Margem mínima restante (ms) para admitir, publicar ou notificar sem estourar o orçamento do receptor. */
    internal const val MIN_PUBLISH_BUDGET_MS: Long = 250L
    private const val ALARM_REQUEST_CODE: Int = 7107

    /** Costura de teste: relógio monotônico usado para controlar o orçamento do receptor. */
    @Volatile
    internal var elapsedClock: () -> Long = SystemClock::elapsedRealtime

    private val inFlight = AtomicBoolean(false)

    private val alarmWorker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "atualizacao-alarme").apply { isDaemon = true }
    }

    /** Costura de teste: roda na hora. Por padrão, thread própria fora da thread principal. */
    @Volatile
    internal var alarmBackground: (Runnable) -> Unit = { task -> alarmWorker.execute(task) }

    private val networkExecutor = ThreadPoolExecutor(
        0,
        2,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
    ) { task ->
        Thread(task, "atualizacao-vigia").apply { isDaemon = true }
    }

    /** Costura de teste: abertura da conexão HTTPS usada pelo [UpdateClient]. */
    @Volatile
    internal var connectionOpener: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }

    /** Costura de teste opcional: substitui a chamada completa ao [UpdateClient] quando definida. */
    @Volatile
    internal var manifestFetcher: ((UpdateConfiguration, Int, () -> Long) -> VerifiedUpdate?)? = null

    /**
     * Costura de teste, como [manifestFetcher], mas devolve também o `issuedAt` do manifesto lido (a leitura de um manifesto do canal
     * sempre o tem, com ou sem versão nova). Vale antes de [manifestFetcher]; sem ela, a leitura da costura antiga não tem carimbo.
     */
    @Volatile
    internal var manifestReader: ((UpdateConfiguration, Int, () -> Long) -> ManifestReading)? = null

    /** Costura de teste: teto rígido de espera (ms) para a consulta de rede em segundo plano. */
    @Volatile
    internal var fetchTimeoutMs: Long = HARD_TIMEOUT_MS

    /** Costura de teste: substitui a entrega ao `NotificationManager` no [UpdateNotification]. */
    @Volatile
    internal var notificationNotifier: ((Int, Notification) -> Unit)? = null

    private fun alarmPendingIntent(context: Context, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            Intent(context, UpdateCheckReceiver::class.java).setAction(ACTION_CHECK),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * Agenda o alarme inexato próprio de checagem de nova versão (~4 h), independente do robô e sem pedir
     * permissão de alarme exato. Não faz nada quando o canal de atualização não está configurado.
     */
    fun armAlarm(context: Context) {
        if (!UpdateRuntime.selfUpdateEnabled()) return
        armAlarmAt(context.applicationContext ?: context, SystemClock.elapsedRealtime() + ALARM_INTERVAL_MS)
    }

    private fun armAlarmAt(app: Context, at: Long) {
        if (UpdateRuntime.configProvider() == null) return
        try {
            val alarms = app.getSystemService(AlarmManager::class.java) ?: return
            val pending = alarmPendingIntent(app, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
            alarms.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                at,
                ALARM_INTERVAL_MS,
                pending,
            )
            SharedPrefsUpdateCheckStore(app).writeNextAlarmAt(at)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui armar o alarme de atualização: ${error.javaClass.simpleName}")
        }
    }

    /**
     * Garante o alarme de atualização armado sem empurrar um alarme já agendado para depois: marca de novo na hora guardada, o
     * que troca o alarme por ele mesmo ou repõe o que sumiu. Não pergunta ao Android se ele existe: até o 14, "forçar parada"
     * apaga o alarme e deixa o PendingIntent. Hora que já passou sem o alarme chegar sai assim que o Android puder.
     */
    fun ensureAlarmArmed(context: Context) {
        if (!UpdateRuntime.selfUpdateEnabled()) return
        val app = context.applicationContext ?: context
        try {
            val full = SystemClock.elapsedRealtime() + ALARM_INTERVAL_MS
            // Mais longe que um intervalo é hora de antes de o celular reiniciar.
            armAlarmAt(app, SharedPrefsUpdateCheckStore(app).readNextAlarmAt().takeIf { it in 1..full } ?: full)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir o alarme de atualização: ${error.javaClass.simpleName}")
        }
    }

    /** O alarme chegou: a hora guardada passa a ser a da próxima repetição. */
    fun alarmFired(context: Context) {
        val store = SharedPrefsUpdateCheckStore(context)
        val now = SystemClock.elapsedRealtime()
        val due = store.readNextAlarmAt()
        if (due in 1..now) store.writeNextAlarmAt(due + ((now - due) / ALARM_INTERVAL_MS + 1) * ALARM_INTERVAL_MS)
    }

    fun cancelAlarm(context: Context) {
        val app = context.applicationContext ?: context
        try {
            val pending = alarmPendingIntent(app, PendingIntent.FLAG_NO_CREATE)
            if (pending != null) {
                app.getSystemService(AlarmManager::class.java)?.cancel(pending)
                pending.cancel()
            }
            SharedPrefsUpdateCheckStore(app).writeNextAlarmAt(0L)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui cancelar o alarme de atualização: ${error.javaClass.simpleName}")
        }
    }

    /**
     * Executa a limpeza de notificação já instalada e, se o canal estiver configurado e o intervalo de 1 h
     * tiver vencido, consulta o manifesto assinado e avisa no celular caso haja versão mais nova.
     *
     * Nunca lança e nunca adquire travas do robô. Devolve `true` apenas quando uma notificação foi postada.
     */
    fun runIfDue(context: Context, maxTimeoutMs: Long = HARD_TIMEOUT_MS): Boolean {
        return try {
            val appContext = context.applicationContext ?: context
            val installedVersion = UpdateRuntime.installedVersionCodeProvider()
            val notifications = UpdateNotification(appContext, notifier = notificationNotifier)
            // Mesmo dentro da janela de 1 h ou com canal desligado, limpa notificação de versão já instalada.
            notifications.clearIfInstalled(installedVersion)

            if (!UpdateRuntime.selfUpdateEnabled()) return false
            val activeConfig = UpdateRuntime.configProvider() ?: return false
            if (!inFlight.compareAndSet(false, true)) return false
            try {
                val clock = UpdateRuntime.clockMillis
                val store = SharedPrefsUpdateCheckStore(appContext)
                val backgroundStore = BackgroundCheckTimestampStore(store, clock)
                var fetchSucceeded = false
                // O que esta consulta leu do canal (inclusive o carimbo do manifesto quando não há versão nova).
                var reading: ManifestReading? = null
                val effectiveTimeoutMs = minOf(fetchTimeoutMs, maxTimeoutMs).coerceAtLeast(0L)
                val checker = UpdateAutoChecker(
                    manifestUrl = activeConfig.manifestUrl,
                    publicKey = activeConfig.publicKey,
                    store = backgroundStore,
                    now = clock,
                    intervalMs = INTERVAL_MS,
                    fetcher = { config ->
                        val fetched = try {
                            fetchWithTimeout(config, installedVersion, clock, effectiveTimeoutMs)
                        } catch (error: Exception) {
                            val code = diagnosticCodeFor(error)
                            Log.w(TAG, "checagem em segundo plano falhou ($code): ${error.javaClass.simpleName}")
                            runCatching { store.writeLastBackgroundDiagnostic(code) }
                            throw error
                        }
                        if (!UpdateRuntime.admitReading(appContext, fetched.issuedAt)) {
                            runCatching { store.writeLastBackgroundDiagnostic("stale_manifest") }
                            throw StaleManifestReadingException()
                        }
                        reading = fetched
                        fetchSucceeded = true
                        fetched.update
                    },
                )
                val candidate = checker.checkIfDue()
                if (!fetchSucceeded) return false

                val nowMs = clock()
                val validCandidate = candidate?.takeIf {
                    it.versionCode > installedVersion && !isUpdateExpired(it, nowMs)
                }
                if (validCandidate != null) {
                    // K4o: só uma oferta ACEITA vira aviso e diagnóstico; uma leitura atrasada que a K4d/K4j/K4l recusou não grava nada.
                    val accepted = UpdateRuntime.publishBackgroundUpdate(appContext, validCandidate, reading?.issuedAt ?: ManifestReading.UNKNOWN_ISSUED_AT)
                    if (accepted) {
                        runCatching { backgroundStore.commitSuccess(nowMs) }
                        runCatching { store.writeLastBackgroundDiagnostic("available:${validCandidate.versionCode}") }
                        notifications.notifyIfNew(validCandidate, installedVersion, reading?.issuedAt ?: ManifestReading.UNKNOWN_ISSUED_AT)
                    } else {
                        false
                    }
                } else {
                    // Versão retirada do canal: o aviso dela não pode ficar na bandeja, e a tela, o cache e o APK saem em
                    // `publishBackgroundNoUpdateWithNoticeSnapshot`. Só com prova de que o manifesto lido é da oferta ou posterior a ela: um CDN atrasado
                    // também responde "sem versão nova", com um manifesto mais velho (K3b).
                    val readingStamp = reading?.issuedAt ?: ManifestReading.UNKNOWN_ISSUED_AT
                    val noUpdateResult = UpdateRuntime.publishBackgroundNoUpdateWithNoticeSnapshot(appContext, readingStamp)
                    if (noUpdateResult.admitted) {
                        runCatching { backgroundStore.commitSuccess(nowMs) }
                        val noticeSnapshot = noUpdateResult.noticeSnapshot
                        if (noticeSnapshot != null) {
                            notifications.clearIfWithdrawn(
                                installedVersionCode = installedVersion,
                                readingIssuedAt = readingStamp,
                                expectedNotifiedVersionCode = noticeSnapshot.versionCode,
                                expectedNotifiedIssuedAt = noticeSnapshot.issuedAt,
                            )
                        }
                        runCatching { store.writeLastBackgroundDiagnostic("up_to_date") }
                    }
                    false
                }
            } finally {
                inFlight.set(false)
            }
        } catch (error: Exception) {
            Log.w(TAG, "checagem em segundo plano abortada: ${error.javaClass.simpleName}")
            false
        }
    }

    private fun fetchWithTimeout(
        config: UpdateConfiguration,
        installedVersion: Int,
        clock: () -> Long,
        timeoutMs: Long = fetchTimeoutMs,
    ): ManifestReading {
        val reader = manifestReader
        val custom = manifestFetcher
        val callable = Callable<ManifestReading> {
            if (reader != null) {
                reader(config, installedVersion, clock)
            } else if (custom != null) {
                ManifestReading.withoutStamp(custom(config, installedVersion, clock))
            } else {
                UpdateClient(
                    configuration = config,
                    connectTimeoutMs = CONNECT_TIMEOUT_MS,
                    readTimeoutMs = READ_TIMEOUT_MS,
                    deadlineNanos = HTTP_DEADLINE_NANOS,
                    open = connectionOpener,
                ).read(
                    packageName = BuildConfig.APPLICATION_ID,
                    currentVersion = installedVersion,
                    now = clock,
                )
            }
        }
        val future = networkExecutor.submit(callable)
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (timeout: TimeoutException) {
            future.cancel(true)
            throw timeout
        } catch (execution: ExecutionException) {
            val cause = execution.cause
            // Só a falta de memória/pilha da própria máquina virtual sobe. Qualquer outro `Error` da rede (já houve
            // `AssertionError` saindo do HttpsURLConnection da plataforma) vira falha comum: a checagem de versão é um
            // extra pendurado no vigia e nunca pode derrubar o processo do robô.
            if (cause is VirtualMachineError) throw cause
            throw (cause as? Exception) ?: RuntimeException(cause)
        } catch (interrupted: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            throw interrupted
        }
    }

    private fun diagnosticCodeFor(error: Throwable): String = when {
        error is TimeoutException -> "timeout"
        else -> when (classifyUpdateError(error)) {
            UpdateErrorKind.SECURITY_REJECTED -> "security"
            UpdateErrorKind.OUT_OF_VALIDITY -> "validity"
            UpdateErrorKind.EXPIRED -> "expired"
            UpdateErrorKind.NETWORK -> "network"
        }
    }

    internal fun resetForTest() {
        connectionOpener = { it.openConnection() as HttpsURLConnection }
        manifestFetcher = null
        manifestReader = null
        fetchTimeoutMs = HARD_TIMEOUT_MS
        elapsedClock = SystemClock::elapsedRealtime
        notificationNotifier = null
        alarmBackground = { task -> alarmWorker.execute(task) }
    }
}

/**
 * Recebe o alarme inexato próprio de checagem de nova versão e os avisos de boot/atualização do app.
 * Não exportado: só o alarme explícito do próprio app e o sistema entregam eventos aqui. Roda mesmo com o robô desligado.
 */
class UpdateCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!UpdateRuntime.selfUpdateEnabled()) return
        val appContext = context.applicationContext ?: context
        val work: (Long) -> Unit = when (intent.action) {
            UpdateBackgroundCheck.ACTION_CHECK -> {
                { startedElapsed ->
                    UpdateBackgroundCheck.alarmFired(appContext)
                    val waitedMs = (UpdateBackgroundCheck.elapsedClock() - startedElapsed).coerceAtLeast(0L)
                    val remainingBudgetMs = (UpdateBackgroundCheck.SAFE_RECEIVER_BUDGET_MS - waitedMs).coerceAtLeast(0L)
                    UpdateBackgroundCheck.runIfDue(
                        appContext,
                        maxTimeoutMs = remainingBudgetMs.coerceAtMost(UpdateBackgroundCheck.HARD_TIMEOUT_MS),
                    )
                }
            }
            Intent.ACTION_BOOT_COMPLETED -> {
                { _ ->
                    UpdateNotification.clearIfInstalled(appContext)
                    UpdateBackgroundCheck.armAlarm(appContext)
                }
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                { _ ->
                    UpdateNotification.clearIfInstalled(appContext)
                    UpdateRuntime.cleanOldUpdatesAfterPackageReplaced(appContext)
                    UpdateBackgroundCheck.armAlarm(appContext)
                }
            }
            else -> return
        }
        var pending: PendingResult? = null
        val finished = AtomicBoolean(false)
        try {
            pending = goAsync()
            val goAsyncStartedElapsed = UpdateBackgroundCheck.elapsedClock()
            val pendingResult = pending
            UpdateBackgroundCheck.alarmBackground(
                Runnable {
                    try {
                        work(goAsyncStartedElapsed)
                    } finally {
                        if (finished.compareAndSet(false, true)) pendingResult?.finish()
                    }
                },
            )
        } catch (error: Throwable) {
            if (finished.compareAndSet(false, true)) pending?.finish()
            throw error
        }
    }
}

/**
 * Adaptador de carimbo para [UpdateAutoChecker] na abertura do app: lê a mais recente entre a última checagem da
 * abertura (ou manual) e a última checagem do vigia que deu CERTO (`last_background_success_ms`), ignorando carimbos
 * no futuro (relógio que voltou), e grava só o carimbo da abertura. Sem a leitura do vigia, abrir o app logo depois
 * de o vigia consultar repetia a rede à toa; usando só o carimbo de sucesso, uma falha do vigia não impede a abertura
 * de consultar.
 */
internal class StartupCheckTimestampStore(
    private val store: SharedPrefsUpdateCheckStore,
    private val now: () -> Long,
) : UpdateCheckTimestampStore {
    private var pendingCheckMs: Long? = null

    override fun readLastCheckMs(): Long {
        val currentNow = now()
        val lastOpen = store.readLastCheckMs().takeIf { it in 1L..currentNow } ?: 0L
        val lastBackground = store.readLastBackgroundSuccessMs().takeIf { it in 1L..currentNow } ?: 0L
        return maxOf(lastOpen, lastBackground)
    }

    override fun writeLastCheckMs(timestampMs: Long) {
        // Só é persistido em [commitSuccess], depois de admitReading/acceptReadingOfferLocked sob scopeLock aceitar a leitura.
        pendingCheckMs = timestampMs
    }

    override fun readLastFailureMs(): Long {
        val currentNow = now()
        return store.readLastFailureMs().takeIf { it in 1L..currentNow } ?: 0L
    }

    override fun writeLastFailureMs(timestampMs: Long) {
        // Limpeza (<= 0L) fica adiada para [commitSuccess], que grava check e remove falha em um único commit().
        if (timestampMs > 0L) {
            store.writeLastFailureMs(timestampMs)
        }
    }

    fun commitSuccess(fallbackMs: Long) {
        runCatching {
            store.commitCheckDone(pendingCheckMs ?: fallbackMs)
        }
    }
}

/**
 * Adaptador de carimbo para [UpdateAutoChecker] no modo segundo plano:
 * - leitura: considera tanto a última checagem com sucesso em segundo plano quanto uma checagem recente ao abrir o app
 *   (ignorando carimbos no futuro caso o relógio do aparelho tenha voltado);
 * - escrita: grava sucesso em `last_background_check_ms` e falha em `last_background_failure_ms`, preservando intacta
 *   a janela da abertura.
 */
private class BackgroundCheckTimestampStore(
    private val store: SharedPrefsUpdateCheckStore,
    private val now: () -> Long,
) : UpdateCheckTimestampStore {
    private var pendingCheckMs: Long? = null
    private var pendingFailureClear: Boolean = false

    override fun readLastCheckMs(): Long {
        val currentNow = now()
        val lastBackground = store.readLastBackgroundCheckMs().takeIf { it in 1L..currentNow } ?: 0L
        val lastOpen = store.readLastCheckMs().takeIf { it in 1L..currentNow } ?: 0L
        return maxOf(lastBackground, lastOpen)
    }

    override fun writeLastCheckMs(timestampMs: Long) {
        pendingCheckMs = timestampMs
    }

    override fun readLastFailureMs(): Long {
        val currentNow = now()
        return store.readLastBackgroundFailureMs().takeIf { it in 1L..currentNow } ?: 0L
    }

    override fun writeLastFailureMs(timestampMs: Long) {
        if (timestampMs <= 0L) {
            pendingFailureClear = true
        } else {
            store.writeLastBackgroundFailureMs(timestampMs)
        }
    }

    fun commitSuccess(successMs: Long) {
        store.commitBackgroundSuccess(
            checkMs = pendingCheckMs ?: successMs,
            successMs = successMs,
            clearFailure = pendingFailureClear,
        )
    }
}
