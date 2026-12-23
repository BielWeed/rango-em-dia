package com.barberflow.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.room.withTransaction
import com.barberflow.app.messaging.MessagingSettings
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking

/** Resultado de uma tentativa de poda do banco. */
internal data class DatabasePruneResult(
    val ran: Boolean,
    val deletedOutbox: Int = 0,
    val deletedInboundEvents: Int = 0,
)

/**
 * Poda diária de `outbox` e `inbound_events`, executada no vigia fora do caminho da resposta.
 * Guarda a marca do dia em `SharedPreferences` (não em coluna) e desiste na hora se houver
 * manutenção ou processamento de mensagem em andamento.
 */
internal object DatabasePruner {
    private const val TAG = "DatabasePruner"
    internal const val PREFS_NAME = "database_pruner"
    internal const val KEY_LAST_PRUNE_DAY = "last_prune_day"
    internal const val RETENTION_MS = 30L * 24L * 60L * 60L * 1000L

    /**
     * Linhas legadas da `outbox` (anteriores à v8) têm `createdAt = 0` ("não sei").
     * Só são podadas depois que existem ao menos 100 linhas mais novas na mesma conversa,
     * igual ao maior recorte por conversa lido pelo código (`OrderConversationCoordinator.OUTBOX_HISTORY_LIMIT`).
     */
    internal const val LEGACY_OUTBOX_MIN_NEWER = 100

    /** Costura de teste opcional para apontar um banco em memória quando chamado via `RobotWatchdog.run`. */
    @Volatile internal var databaseProvider: ((Context) -> AppDatabase?)? = null

    /**
     * Roda a poda se ainda não rodou hoje (no máximo 1 vez por dia).
     * Nunca lança e nunca segura o caminho de resposta do robô.
     */
    fun runIfDue(
        context: Context,
        now: () -> Long = System::currentTimeMillis,
        zone: () -> ZoneId = ZoneId::systemDefault,
    ): DatabasePruneResult {
        return try {
            val app = context.applicationContext ?: context
            val currentTime = now()
            if (currentTime <= RETENTION_MS || BancoDanificado.temDanoPendente(app)) {
                return DatabasePruneResult(ran = false)
            }
            val today = dayKey(currentTime, zone())
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_LAST_PRUNE_DAY, null) == today) {
                return DatabasePruneResult(ran = false)
            }
            val db = databaseProvider?.invoke(app) ?: run {
                if (!app.getDatabasePath(AppDatabase.DATABASE_NAME).exists()) {
                    return DatabasePruneResult(ran = false)
                }
                AppDatabase.open(app)
            }
            runBlocking {
                pruneIfIdle(app, db, currentTime, today, prefs)
            }
        } catch (error: Exception) {
            Log.w(TAG, "poda do banco falhou: ${error.javaClass.simpleName}")
            DatabasePruneResult(ran = false)
        }
    }

    /** Executa a poda diretamente sobre [db] (uso interno e testes). */
    internal suspend fun pruneNow(
        db: AppDatabase,
        nowMs: Long,
        protectedOutboxIds: Collection<String> = emptyList(),
    ): DatabasePruneResult {
        val cutoff = nowMs - RETENTION_MS
        if (cutoff <= 0L) return DatabasePruneResult(ran = false)
        val cleanProtected = protectedOutboxIds.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        val safeProtected = cleanProtected.ifEmpty { listOf("") }
        val hasProtected = if (cleanProtected.isEmpty()) 0 else 1
        return db.withTransaction {
            val dao = db.dao()
            // Tudo ficou "velho" de uma vez: é o relógio do celular adiantado, e não 30 dias de casa parada. Apagar agora levaria
            // as mensagens de hoje, e a fala do próprio robô passaria por fala da dona quando a hora fosse corrigida.
            if (!dao.hasMessagesSince(cutoff)) return@withTransaction DatabasePruneResult(ran = true)
            val deletedOutbox = dao.pruneOldOutbox(
                cutoff = cutoff,
                legacyMinNewer = LEGACY_OUTBOX_MIN_NEWER,
                hasProtectedIds = hasProtected,
                protectedIds = safeProtected,
            )
            val deletedInbound = dao.pruneOldInboundMessageEvents(cutoff = cutoff)
            DatabasePruneResult(
                ran = true,
                deletedOutbox = deletedOutbox,
                deletedInboundEvents = deletedInbound,
            )
        }
    }

    private suspend fun pruneIfIdle(
        app: Context,
        db: AppDatabase,
        nowMs: Long,
        today: String,
        prefs: SharedPreferences,
    ): DatabasePruneResult {
        if (DataMaintenanceLock.isMaintenanceActive) return DatabasePruneResult(ran = false)
        if (!DataMaintenanceLock.processingMutex.tryLock()) return DatabasePruneResult(ran = false)
        try {
            if (DataMaintenanceLock.isMaintenanceActive) return DatabasePruneResult(ran = false)
            if (prefs.getString(KEY_LAST_PRUNE_DAY, null) == today) return DatabasePruneResult(ran = false)
            val protectedIds = MessagingSettings(app).activeWarnedConfirmationOutboxIds()
            val outcome = pruneNow(db, nowMs, protectedIds)
            if (outcome.ran) {
                prefs.edit().putString(KEY_LAST_PRUNE_DAY, today).commit()
            }
            return outcome
        } finally {
            DataMaintenanceLock.processingMutex.unlock()
        }
    }

    internal fun dayKey(nowMs: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()

    internal fun resetForTest() {
        databaseProvider = null
    }
}
