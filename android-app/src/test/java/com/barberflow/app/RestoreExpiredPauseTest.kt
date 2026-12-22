package com.barberflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pausa de conversa que já tinha vencido quando a cópia foi feita não pode ressuscitar ao restaurar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RestoreExpiredPauseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try { block(db) } finally { db.close() }
    }

    private suspend fun seed(db: AppDatabase) {
        db.dao().saveClient(ClientEntity("client", "Pessoa fictícia", "+5511999999999"))
        db.dao().saveClient(ClientEntity("c2", "Carlos", ""))
        db.dao().saveSettings(BotSettingsEntity())
    }

    @Test fun `restore does not revive a conversation pause that had already expired when the copy was made`() = withDatabase { db ->
        seed(db)
        val hour = 3_600_000L
        val t0 = 1_700_000_000_000L
        val exportNow = t0 + 2 * hour
        val restoreNow = exportNow + 60_000L
        val expiredChat = "wa:" + "1".repeat(64)
        val freshChat = "wa:" + "2".repeat(64)
        val expiredUnlinked = "wa:" + "3".repeat(64)
        db.dao().saveMessagingBinding(MessagingBindingEntity(expiredChat, "Antiga", "client", paused = true, lastSeenAt = t0, pausedAt = t0))
        db.dao().saveMessagingBinding(MessagingBindingEntity(freshChat, "Recente", "c2", paused = true, lastSeenAt = exportNow, pausedAt = exportNow - 10 * 60_000L))
        db.dao().saveMessagingBinding(MessagingBindingEntity(expiredUnlinked, "Sem cliente", null, paused = true, lastSeenAt = t0, pausedAt = t0))

        val exported = LocalDataTransfer(db, now = { exportNow }).exportJson()
        LocalDataTransfer(db, now = { restoreNow }).restoreJson(exported)

        val expired = requireNotNull(db.dao().messagingBinding(expiredChat))
        assertFalse("pausa de 2 horas atrás já tinha voltado ao robô na tela; a cópia não pode pausar de novo", expired.paused)
        assertEquals(0L, expired.pausedAt)
        val fresh = requireNotNull(db.dao().messagingBinding(freshChat))
        assertTrue("pausa de 10 minutos atrás continua valendo", fresh.paused)
        assertEquals(restoreNow, fresh.pausedAt)
        assertNull("conversa sem cliente cuja pausa venceu não precisa ser guardada", db.dao().messagingBinding(expiredUnlinked))
    }

    @Test fun `restore keeps a blocked or permanent pause no matter how old`() = withDatabase { db ->
        seed(db)
        val t0 = 1_700_000_000_000L
        val exportNow = t0 + 48 * 3_600_000L
        val blockedChat = "wa:" + "4".repeat(64)
        val permanentChat = "wa:" + "5".repeat(64)
        db.dao().saveMessagingBinding(MessagingBindingEntity(blockedChat, "Bloqueada", "client", paused = true, lastSeenAt = t0, blocked = true, pausedAt = 0L))
        db.dao().saveMessagingBinding(MessagingBindingEntity(permanentChat, "Permanente", "c2", paused = true, lastSeenAt = t0, pausedAt = 0L))
        val exported = LocalDataTransfer(db, now = { exportNow }).exportJson()
        LocalDataTransfer(db, now = { exportNow + 1_000L }).restoreJson(exported)
        assertTrue(requireNotNull(db.dao().messagingBinding(blockedChat)).blocked)
        assertTrue(requireNotNull(db.dao().messagingBinding(permanentChat)).paused)
    }

    /**
     * Ao vivo: a loja respondeu (pausa com prazo) e o prazo venceu, então a próxima mensagem do cliente chama
     * `autoResumeIfExpired`, que apaga a sessão `HANDOFF` e zera a atenção: o robô volta. Restaurar uma cópia feita nesse
     * estado tem de dar o mesmo resultado, e não deixar o cliente sem resposta até a dona tocar "Devolver".
     * Já o pedido que a loja ainda NÃO respondeu (vínculo sem pausa) continua parado, sem prazo.
     */
    @Test fun `a store request whose answered pause had expired goes back to the robot and one still waiting stays paused`() = withDatabase { db ->
        seed(db)
        db.dao().saveClient(ClientEntity("c3", "Dani", ""))
        val hour = 3_600_000L
        val t0 = 1_700_000_000_000L
        val exportNow = t0 + 5 * hour
        val answeredChat = "wa:" + "6".repeat(64)
        val waitingChat = "wa:" + "a".repeat(64)
        val freshAnsweredChat = "wa:" + "b".repeat(64)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(answeredChat, "Respondida", "client", paused = true, lastSeenAt = t0, pausedAt = t0, attentionReason = "HUMAN", attentionAt = t0),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(waitingChat, "Esperando", "c2", paused = false, lastSeenAt = t0, attentionReason = "HUMAN", attentionAt = t0),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(freshAnsweredChat, "Recente", "c3", paused = true, lastSeenAt = exportNow, pausedAt = exportNow - 10 * 60_000L, attentionReason = "HUMAN", attentionAt = t0),
        )
        val exported = LocalDataTransfer(db, now = { exportNow }).exportJson()
        val restoreNow = exportNow + 1_000L
        LocalDataTransfer(db, now = { restoreNow }).restoreJson(exported)

        val answered = requireNotNull(db.dao().messagingBinding(answeredChat))
        assertFalse("a pausa da loja já tinha vencido: ao vivo a próxima mensagem devolvia ao robô", answered.paused)
        assertEquals(0L, answered.pausedAt)
        assertNull("igual ao celular de origem, a atenção some junto", answered.attentionReason)
        assertNull(answered.attentionAt)
        val waiting = requireNotNull(db.dao().messagingBinding(waitingChat))
        assertTrue("a loja ainda não respondeu: o pedido continua esperando", waiting.paused)
        assertEquals("sem prazo: só o Devolver tira", 0L, waiting.pausedAt)
        assertEquals("HUMAN", waiting.attentionReason)
        val fresh = requireNotNull(db.dao().messagingBinding(freshAnsweredChat))
        assertTrue("pausa da loja de 10 minutos continua valendo", fresh.paused)
        assertEquals("o prazo recomeça na restauração", restoreNow, fresh.pausedAt)

        // Uma segunda restauração, da cópia feita depois, não pausa de novo a conversa que voltou ao robô.
        val exportedAgain = LocalDataTransfer(db, now = { restoreNow + 1_000L }).exportJson()
        LocalDataTransfer(db, now = { restoreNow + 2_000L }).restoreJson(exportedAgain)
        assertFalse(requireNotNull(db.dao().messagingBinding(answeredChat)).paused)
    }

    /**
     * `loopBreaker` leva a sessão a HANDOFF com atenção LOOP e NÃO pausa o vínculo: quem segura o robô é só a sessão, e
     * a sessão não vai na cópia. Sem a pausa o robô falaria por cima de quem já ouviu "Já avisei a loja".
     */
    @Test fun `conversa em laco (LOOP) continua pausada sem prazo depois de restaurar`() = withDatabase { db ->
        seed(db)
        db.dao().saveClient(ClientEntity("c3", "Dani", ""))
        val hour = 3_600_000L
        val t0 = 1_700_000_000_000L
        val exportNow = t0 + 5 * hour
        val loopChat = "wa:" + "7".repeat(64)
        val loopOldPauseChat = "wa:" + "8".repeat(64)
        val mediaChat = "wa:" + "9".repeat(64)
        // Laço: vínculo NÃO pausado, motivo LOOP. Outro laço que a dona respondeu e cuja pausa já venceu. E um aviso de mídia.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(loopChat, "Laço", "client", paused = false, lastSeenAt = t0, attentionReason = "LOOP", attentionAt = t0),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(loopOldPauseChat, "Laço antigo", "c2", paused = true, lastSeenAt = t0, pausedAt = t0, attentionReason = "LOOP", attentionAt = t0),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(mediaChat, "Mídia", "c3", paused = false, lastSeenAt = t0, attentionReason = "MEDIA", attentionAt = t0),
        )
        val exported = LocalDataTransfer(db, now = { exportNow }).exportJson()
        LocalDataTransfer(db, now = { exportNow + 1_000L }).restoreJson(exported)

        val loop = requireNotNull(db.dao().messagingBinding(loopChat))
        assertTrue("o laço não volta ao robô: a sessão que o segurava não vai na cópia", loop.paused)
        assertEquals("sem prazo: só o Devolver tira", 0L, loop.pausedAt)
        assertEquals("LOOP", loop.attentionReason)
        val loopOld = requireNotNull(db.dao().messagingBinding(loopOldPauseChat))
        assertFalse("a dona respondeu e a pausa venceu: ao vivo a próxima mensagem devolvia ao robô", loopOld.paused)
        assertEquals(0L, loopOld.pausedAt)
        assertNull(loopOld.attentionReason)
        assertFalse("aviso de mídia não segura o robô", requireNotNull(db.dao().messagingBinding(mediaChat)).paused)
    }
}
