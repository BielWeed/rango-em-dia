package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * Causa-raiz do silêncio de 18/12: fala própria marcada como mídia SÓ pelo texto (marcador do WhatsApp, sem anexo) tem de
 * passar pela conferência de eco antes de pausar a conversa. Se bate com algo que o robô enviou (SENT, UNCERTAIN ou
 * MANUAL_NOTIFY), é eco e não pausa. Anexo de verdade, ou marcador que o robô nunca enviou, continua pausando.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OwnMarkerTextEchoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private val chat = "wa:" + "b".repeat(64)
    private val clock = Instant.parse("2026-12-18T15:00:00Z").toEpochMilli()
    private val fake = FakeMessagingAdapter()
    private var outboxSeq = 0

    // Texto que o robô enviava ANTES da correção: começa com o marcador de localização do WhatsApp.
    private val neighborhoodList = "📍 *Qual é o seu bairro?*\n\n1️⃣ Centro — R$ 5,00\n2️⃣ Vila Nova — R$ 7,00"

    /** Fala própria lida SÓ pelo texto (o que o parser faz com um marcador sem anexo). */
    private fun markerText(id: String, body: String, time: Long = clock) =
        OperationalEvent(id, body, time, own = true, media = true, mediaKind = MediaKind.LOCATION, mediaFromBodyOnly = true)

    /** Anexo de verdade (mime/uri na notificação): nunca é eco. */
    private fun realAttachment(id: String, body: String, time: Long = clock) =
        OperationalEvent(id, body, time, own = true, media = true, mediaKind = MediaKind.IMAGE_WITH_CAPTION, mediaFromBodyOnly = false)

    private fun batch(vararg events: OperationalEvent) =
        OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "Cliente", events.toList())

    private fun processor(gate: suspend () -> Boolean = { true }) =
        OperationalMessageProcessor(db, fake, gate, now = { clock })

    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    private suspend fun outbox(state: String, body: String) {
        val id = "row-${++outboxSeq}"
        db.dao().enqueue(OutboxEntity(id, chat, body, id, state = state))
    }

    @Before fun setup() = runBlocking<Unit> {
        context.deleteDatabase(DB_NAME)
        db = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()
        bindings = ConversationBindings(db)
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
        db.dao().saveClient(ClientEntity("client", "Cliente", ""))
        bindings.observe(chat, "Cliente", clock)
        assertTrue(bindings.link(chat, "client"))
        assertTrue(bindings.resume(chat, 0))
    }

    @After fun teardown() {
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test fun `marker text that is the exact echo of a sent robot reply does not pause`() = runBlocking<Unit> {
        outbox("SENT", neighborhoodList)

        val result = processor().process(batch(markerText("echo-list", neighborhoodList)))

        assertNull(result)
        assertFalse("eco do robô não é o dono assumindo", bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("echo-list"))
    }

    @Test fun `marker text echo is recognized with whatsapp formatting stripped`() = runBlocking<Unit> {
        outbox("SENT", neighborhoodList)

        val stripped = neighborhoodList.replace("*", "")
        assertNull(processor().process(batch(markerText("echo-stripped", stripped))))

        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `marker text echo of an uncertain send does not pause`() = runBlocking<Unit> {
        outbox("UNCERTAIN", neighborhoodList)

        assertNull(processor().process(batch(markerText("echo-uncertain", neighborhoodList))))

        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `marker text echo of a manual notify does not pause`() = runBlocking<Unit> {
        val notice = "📍 *Seu pedido #12 saiu para entrega!*"
        ManualNotifyEcho.record(db, chat, notice)

        assertNull(processor().process(batch(markerText("echo-manual", notice))))

        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `owner sharing a real location with no matching robot message still pauses`() = runBlocking<Unit> {
        outbox("SENT", neighborhoodList)

        assertNull(processor().process(batch(markerText("owner-location", "📍 Localização"))))

        assertTrue(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("owner-location"))
    }

    @Test fun `marker text that only resembles a robot reply still pauses`() = runBlocking<Unit> {
        outbox("SENT", neighborhoodList)

        // Mesmo começo, texto diferente: não é eco exato.
        assertNull(processor().process(batch(markerText("owner-edited", "📍 *Qual é o seu bairro?*"))))

        assertTrue(bindings.get(chat)!!.paused)
    }

    @Test fun `marker text matching a row that was never sent does not count as echo`() = runBlocking<Unit> {
        outbox("PENDING", neighborhoodList)
        outbox("FAILED", neighborhoodList + " (falhou)")

        assertNull(processor().process(batch(markerText("not-sent-1", neighborhoodList))))
        assertTrue("PENDING ainda não foi enviado: não pode ser o eco", bindings.get(chat)!!.paused)
    }

    @Test fun `real attachment with the exact text of a sent reply still pauses`() = runBlocking<Unit> {
        outbox("SENT", neighborhoodList)

        assertNull(processor().process(batch(realAttachment("owner-photo", neighborhoodList))))

        assertTrue("anexo de verdade nunca é eco, nem com legenda igual à do robô", bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("owner-photo"))
    }

    @Test fun `event built without the new flag defaults to real media and pauses`() = runBlocking<Unit> {
        outbox("SENT", neighborhoodList)

        assertNull(
            processor().process(
                batch(OperationalEvent("legacy-media", neighborhoodList, clock, own = true, media = true)),
            ),
        )

        assertTrue("padrão seguro: sem saber a origem, mídia pausa", bindings.get(chat)!!.paused)
    }

    @Test fun `marker text echo mixed with a real owner message in one batch still pauses`() = runBlocking<Unit> {
        outbox("SENT", neighborhoodList)

        assertNull(
            processor().process(
                batch(
                    markerText("echo-mixed", neighborhoodList, time = clock - 2),
                    realAttachment("owner-mixed", "📷 Foto", time = clock - 1),
                ),
            ),
        )

        assertTrue(bindings.get(chat)!!.paused)
    }

    @Test fun `robot disabled path - marker text echo does not pause but a real location does`() = runBlocking<Unit> {
        outbox("SENT", neighborhoodList)

        // Robô desligado (gate false): o ramo que antes também pausava por qualquer mídia própria.
        assertNull(processor { false }.process(batch(markerText("echo-off", neighborhoodList))))
        assertFalse(bindings.get(chat)!!.paused)

        assertNull(processor { false }.process(batch(markerText("owner-location-off", "📍 Localização", time = clock - 1))))
        assertTrue(bindings.get(chat)!!.paused)
    }

    @Test fun `no binding yet - marker text echo creates no paused binding but a real location does`() = runBlocking<Unit> {
        val fresh = "wa:" + "d".repeat(64)
        val id = "row-fresh"
        db.dao().enqueue(OutboxEntity(id, fresh, neighborhoodList, id, state = "SENT"))
        fun freshBatch(e: OperationalEvent) = OperationalBatch(fresh, OperationalIdentitySource.SHORTCUT, "Novo", listOf(e))

        // Robô desligado e sem vínculo: o ramo que grava o vínculo já pausado quando o dono falou.
        assertNull(processor { false }.process(freshBatch(markerText("echo-fresh", neighborhoodList))))
        assertNull("eco do robô não cria vínculo pausado", bindings.get(fresh))

        assertNull(processor { false }.process(freshBatch(markerText("owner-fresh", "📍 Localização", time = clock - 1))))
        assertNotNull(bindings.get(fresh))
        assertEquals(true, bindings.get(fresh)!!.paused)
    }

    private companion object {
        const val DB_NAME = "own-marker-echo-test.db"
    }
}
