package com.barberflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.OrderStateCodec
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.clientesconversas.ConversaEstado
import com.barberflow.app.clientesconversas.estadoDaConversa
import com.barberflow.app.data.*
import com.barberflow.app.messaging.isWaitingForStore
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
     * estado tem de dar o mesmo resultado, sem ressuscitar sessão de espera.
     * Já o pedido que a loja ainda NÃO respondeu (vínculo sem pausa) volta com `paused = false` e sessão `HANDOFF` +
     * menu `ORDER_STATE` coerentes, esperando a loja de verdade.
     */
    @Test fun `a store request whose answered pause had expired goes back to the robot and one still waiting stays in handoff`() = withDatabase { db ->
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
        assertNull("pausa vencida não ressuscita sessão HANDOFF", db.dao().conversation(answeredChat))
        assertNull("pausa vencida não ressuscita menu ORDER_STATE", db.menus().get(answeredChat))

        val waiting = requireNotNull(db.dao().messagingBinding(waitingChat))
        val waitingSession = requireNotNull(db.dao().conversation(waitingChat))
        val waitingMenu = requireNotNull(db.menus().get(waitingChat))
        assertFalse("vínculo não pausado na origem volta sem pausa forçada; quem segura é o HANDOFF", waiting.paused)
        assertEquals("sem prazo: só o Devolver ou '0' tira", 0L, waiting.pausedAt)
        assertEquals("HUMAN", waiting.attentionReason)
        assertEquals(OrderStep.HANDOFF.name, waitingSession.step)
        assertEquals(RoomOrderSessionStore.MENU_KIND_ORDER_STATE, waitingMenu.kind)
        assertEquals(OrderStep.HANDOFF, OrderStateCodec.decode(waitingMenu.itemsJson) { "fallback" }.step)
        assertTrue(isWaitingForStore(waiting, waitingSession))

        val fresh = requireNotNull(db.dao().messagingBinding(freshAnsweredChat))
        val freshSession = requireNotNull(db.dao().conversation(freshAnsweredChat))
        assertTrue("pausa da loja de 10 minutos continua valendo", fresh.paused)
        assertEquals("o prazo recomeça na restauração", restoreNow, fresh.pausedAt)
        assertEquals(OrderStep.HANDOFF.name, freshSession.step)
        assertTrue(isWaitingForStore(fresh, freshSession))

        // Uma segunda restauração, da cópia feita depois, não pausa de novo a conversa que voltou ao robô.
        val exportedAgain = LocalDataTransfer(db, now = { restoreNow + 1_000L }).exportJson()
        LocalDataTransfer(db, now = { restoreNow + 2_000L }).restoreJson(exportedAgain)
        assertFalse(requireNotNull(db.dao().messagingBinding(answeredChat)).paused)
        assertNull(db.dao().conversation(answeredChat))
    }

    /**
     * `loopBreaker` leva a sessão a HANDOFF com atenção LOOP e NÃO pausa o vínculo: restaurar recria a sessão HANDOFF
     * e o menu ORDER_STATE mantendo `paused = false`, sem trocar o motivo para "Você corrigiu a conversa".
     */
    @Test fun `conversa em laco (LOOP) volta em HANDOFF sem pausa forcada depois de restaurar`() = withDatabase { db ->
        seed(db)
        db.dao().saveClient(ClientEntity("c3", "Dani", ""))
        val hour = 3_600_000L
        val t0 = 1_700_000_000_000L
        val exportNow = t0 + 5 * hour
        val restoreNow = exportNow + 1_000L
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
        LocalDataTransfer(db, now = { restoreNow }).restoreJson(exported)

        val loop = requireNotNull(db.dao().messagingBinding(loopChat))
        val loopSession = requireNotNull(db.dao().conversation(loopChat))
        val loopMenu = requireNotNull(db.menus().get(loopChat))
        assertFalse("o laço volta com paused = false; a sessão HANDOFF + menu ORDER_STATE mantêm o robô calado", loop.paused)
        assertEquals("sem pausa no vínculo: a hora vem de attentionAt", 0L, loop.pausedAt)
        assertEquals("LOOP", loop.attentionReason)
        assertEquals(OrderStep.HANDOFF.name, loopSession.step)
        assertEquals(RoomOrderSessionStore.MENU_KIND_ORDER_STATE, loopMenu.kind)
        assertEquals(OrderStep.HANDOFF, OrderStateCodec.decode(loopMenu.itemsJson) { "fallback" }.step)
        assertFalse("LOOP não aparece no cartão Esperando atendimento", isWaitingForStore(loop, loopSession))
        assertEquals(
            "t0 já tem mais de 5 horas: na tela o LOOP vencido já vale como robô ativo",
            ConversaEstado.RoboResponde,
            estadoDaConversa(loop, loopSession, emptySet(), restoreNow + 1_000L, roboGeralLigado = true),
        )
        val loopOld = requireNotNull(db.dao().messagingBinding(loopOldPauseChat))
        assertFalse("a dona respondeu e a pausa venceu: ao vivo a próxima mensagem devolvia ao robô", loopOld.paused)
        assertEquals(0L, loopOld.pausedAt)
        assertNull(loopOld.attentionReason)
        assertNull(db.dao().conversation(loopOldPauseChat))
        assertNull(db.menus().get(loopOldPauseChat))
        assertFalse("aviso de mídia não segura o robô", requireNotNull(db.dao().messagingBinding(mediaChat)).paused)
        assertNull(db.dao().conversation(mediaChat))
    }

    @Test fun `conversa em laco (LOOP) sem hora que valha conta 1 hora da restauracao`() = withDatabase { db ->
        seed(db)
        val hour = 3_600_000L
        val t0 = 1_700_000_000_000L
        val restoreNow = t0 + 60_000L
        val loopChat = "wa:" + "d".repeat(64)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(loopChat, "Marina", "client", paused = false, lastSeenAt = t0, attentionReason = "LOOP", attentionAt = t0 + 48 * hour),
        )
        val exported = LocalDataTransfer(db, now = { t0 }).exportJson()
        LocalDataTransfer(db, now = { restoreNow }).restoreJson(exported)

        val loop = requireNotNull(db.dao().messagingBinding(loopChat))
        assertEquals(restoreNow, loop.attentionAt)
        assertEquals(
            ConversaEstado.NaoEntendeu(restoreNow + hour),
            estadoDaConversa(loop, db.dao().conversation(loopChat), emptySet(), restoreNow, roboGeralLigado = true),
        )
    }

    @Test fun `conversa em laco (LOOP) recente restaurada mostra hora da volta e volta ao robo apos 1 hora`() = withDatabase { db ->
        seed(db)
        val hour = 3_600_000L
        val t0 = 1_700_000_000_000L
        val exportNow = t0 + 10 * 60_000L
        val restoreNow = exportNow + 1_000L
        val recentLoopChat = "wa:" + "c".repeat(64)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(recentLoopChat, "Marina", "client", paused = false, lastSeenAt = t0, attentionReason = "LOOP", attentionAt = t0),
        )
        val exported = LocalDataTransfer(db, now = { exportNow }).exportJson()
        LocalDataTransfer(db, now = { restoreNow }).restoreJson(exported)

        val loop = requireNotNull(db.dao().messagingBinding(recentLoopChat))
        val loopSession = requireNotNull(db.dao().conversation(recentLoopChat))
        assertFalse(loop.paused)
        assertEquals(0L, loop.pausedAt)
        assertEquals("LOOP", loop.attentionReason)
        assertEquals(t0, loop.attentionAt)
        assertEquals(
            ConversaEstado.NaoEntendeu(t0 + hour),
            estadoDaConversa(loop, loopSession, emptySet(), restoreNow + 1_000L, roboGeralLigado = true),
        )
        assertEquals(
            ConversaEstado.RoboResponde,
            estadoDaConversa(loop, loopSession, emptySet(), t0 + hour, roboGeralLigado = true),
        )
    }
}
