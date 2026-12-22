package com.barberflow.app.diagnostics

import com.barberflow.app.data.AppDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import com.barberflow.app.messaging.ManualNotifyEcho

data class DiagnosticSafetySnapshot(
    val paused: Boolean,
    val operationalConsent: Boolean,
    val testConsent: Boolean,
    val listenerConnected: Boolean,
    val notificationPermission: Boolean,
    val licenseAllowed: Boolean,
    val androidApi: Int,
    val appVersionCode: Int,
)

data class DiagnosticOutboxCounts(
    val pending: Long, val sent: Long, val failed: Long,
    val uncertain: Long, val cancelled: Long, val unknown: Long,
)

data class DiagnosticSnapshot(
    val safety: DiagnosticSafetySnapshot,
    val schemaVersion: Int,
    val totalClients: Long,
    /** All stored orders, including cancelled orders. */
    val totalOrders: Long,
    val outbox: DiagnosticOutboxCounts,
) {
    /** Explicit allowlist: no record, label, ID, raw state, diagnostic text or account content is serialized. */
    fun toJson(): String = JSONObject()
        .put("reportVersion", 1)
        .put("appVersionCode", safety.appVersionCode)
        .put("androidApi", safety.androidApi)
        .put("schemaVersion", schemaVersion)
        .put("safety", JSONObject()
            .put("paused", safety.paused)
            .put("operationalConsent", safety.operationalConsent)
            .put("testConsent", safety.testConsent)
            .put("listenerConnected", safety.listenerConnected)
            .put("notificationPermission", safety.notificationPermission)
            .put("licenseAllowed", safety.licenseAllowed))
        .put("totals", JSONObject()
            .put("clients", totalClients)
            .put("ordersIncludingCancelled", totalOrders))
        .put("outbox", JSONObject()
            .put("pending", outbox.pending)
            .put("sent", outbox.sent)
            .put("failed", outbox.failed)
            .put("uncertain", outbox.uncertain)
            .put("cancelled", outbox.cancelled)
            .put("unknown", outbox.unknown))
        .toString(2)
}

object DiagnosticReport {
    /** Counts form one database snapshot; safety flags describe the caller's separately observed runtime state. */
    suspend fun capture(db: AppDatabase, safety: DiagnosticSafetySnapshot): DiagnosticSnapshot {
        require(safety.androidApi >= 26 && safety.appVersionCode >= 1) { "Invalid diagnostic environment" }
        return withContext(Dispatchers.IO) {
            db.withTransaction {
                val sqlite = db.openHelper.readableDatabase
                val clients = sqlite.query("SELECT COUNT(*) FROM clients").use { cursor ->
                    check(cursor.moveToFirst()); cursor.getLong(0)
                }
                val orders = sqlite.query("SELECT COUNT(*) FROM orders").use { cursor ->
                    check(cursor.moveToFirst()); cursor.getLong(0)
                }
                // Fixed SQL returns numbers only. Unexpected status values never cross this boundary.
                // MANUAL_NOTIFY rows are the owner's own "Avisar cliente" texts kept for echo recognition: known, never robot replies.
                val outbox = sqlite.query("""
                    SELECT
                        COALESCE(SUM(CASE WHEN state='PENDING' THEN 1 ELSE 0 END),0),
                        COALESCE(SUM(CASE WHEN state='SENT' THEN 1 ELSE 0 END),0),
                        COALESCE(SUM(CASE WHEN state='FAILED' THEN 1 ELSE 0 END),0),
                        COALESCE(SUM(CASE WHEN state='UNCERTAIN' THEN 1 ELSE 0 END),0),
                        COALESCE(SUM(CASE WHEN state='CANCELLED' THEN 1 ELSE 0 END),0),
                        COALESCE(SUM(CASE WHEN state NOT IN ('PENDING','SENT','FAILED','UNCERTAIN','CANCELLED','${ManualNotifyEcho.STATE}') THEN 1 ELSE 0 END),0)
                    FROM outbox
                """.trimIndent()).use { cursor ->
                    check(cursor.moveToFirst())
                    DiagnosticOutboxCounts(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2),
                        cursor.getLong(3), cursor.getLong(4), cursor.getLong(5))
                }
                DiagnosticSnapshot(safety, sqlite.version, clients, orders, outbox)
            }
        }
    }
}
