package com.barberflow.app.diagnostics

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.*
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DiagnosticReportTest {
    private lateinit var db: AppDatabase
    private val safety = DiagnosticSafetySnapshot(true, false, false, true, true, false, 28, 1)
    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
    }
    @After fun teardown() { db.close() }

    @Test fun `allowlisted aggregate report excludes malicious personal and message fields`() = runBlocking {
        val secrets = listOf("Cliente Sigiloso", "+5511987654321", "token=private_bearer_value", "pessoa@example.invalid", "secret-id", "C:/private/secret.txt")
        db.dao().saveClient(ClientEntity(secrets[4], secrets[0], secrets[1]))
        db.orders().insertOrder(testOrderEntity("order-secret", 1, secrets[4], "NEW"))
        db.orders().insertOrder(testOrderEntity("cancelled-secret", 2, secrets[4], "CANCELLED"))
        listOf("PENDING", "SENT", "FAILED", "UNCERTAIN", "CANCELLED").forEachIndexed { index, state ->
            db.dao().enqueue(OutboxEntity("private-$index", "conversation-secret", secrets.joinToString(" "), "dedupe-private-$index", state))
        }
        db.dao().enqueue(OutboxEntity("evil", "conversation-secret", "body", "evil-key", "token=unknown_secret_state"))
        val report = DiagnosticReport.capture(db, safety)
        assertEquals(1L, report.totalClients)
        assertEquals(2L, report.totalOrders)
        assertEquals(DiagnosticOutboxCounts(1, 1, 1, 1, 1, 1), report.outbox)
        val json = report.toJson()
        (secrets + listOf("order-secret", "conversation-secret", "unknown_secret_state")).forEach {
            assertFalse("Sensitive seed must not appear", json.contains(it))
        }
        val parsed = JSONObject(json)
        assertEquals(2L, parsed.getJSONObject("totals").getLong("ordersIncludingCancelled"))
        assertEquals(1L, parsed.getJSONObject("outbox").getLong("unknown"))
        assertEquals(setOf("reportVersion", "appVersionCode", "androidApi", "schemaVersion", "safety", "totals", "outbox"), parsed.keys().asSequence().toSet())
    }

    @Test fun `empty database preserves zero counts and observed safety flags`() = runBlocking {
        val report = DiagnosticReport.capture(db, safety)
        assertEquals(db.openHelper.readableDatabase.version, report.schemaVersion)
        assertEquals(0L, report.totalClients)
        assertEquals(0L, report.totalOrders)
        assertEquals(DiagnosticOutboxCounts(0, 0, 0, 0, 0, 0), report.outbox)
        val json = JSONObject(report.toJson())
        assertEquals(28, json.getInt("androidApi"))
        assertEquals(1, json.getInt("appVersionCode"))
        assertTrue(json.getJSONObject("safety").getBoolean("paused"))
        assertTrue(json.getJSONObject("safety").getBoolean("listenerConnected"))
        assertFalse(json.getJSONObject("safety").getBoolean("licenseAllowed"))
    }

    @Test fun `unknown outbox states are counted without emitting their names`() = runBlocking {
        db.dao().enqueue(OutboxEntity("a", "a", "a", "a", "SENT\"},\"token\":\"injected"))
        db.dao().enqueue(OutboxEntity("b", "b", "b", "b", ""))
        val report = DiagnosticReport.capture(db, safety)
        assertEquals(2L, report.outbox.unknown)
        assertEquals(0L, report.outbox.sent)
        assertFalse(report.toJson().contains("injected"))
        assertEquals(2L, JSONObject(report.toJson()).getJSONObject("outbox").getLong("unknown"))
    }

    @Test fun `manual notify echo is a known outbox state and never raises attention`() = runBlocking {
        // "Avisar cliente" stores the owner's prepared text so its echo does not pause the robot; it is not an unknown row.
        com.barberflow.app.messaging.ManualNotifyEcho.record(db, "wa:" + "c".repeat(64), "Seu pedido saiu para entrega!")
        val report = DiagnosticReport.capture(db, safety)
        assertEquals(0L, report.outbox.unknown)
        assertEquals(0L, report.outbox.pending + report.outbox.sent + report.outbox.failed + report.outbox.uncertain + report.outbox.cancelled)
        assertFalse(report.toJson().contains("Seu pedido"))
    }

    @Test fun `invalid environment metadata is refused`() = runBlocking {
        for (invalid in listOf(safety.copy(androidApi = 25), safety.copy(appVersionCode = 0))) {
            try {
                DiagnosticReport.capture(db, invalid)
                fail("Expected invalid environment metadata to be refused")
            } catch (_: IllegalArgumentException) { }
        }
    }
}
