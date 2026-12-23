package com.barberflow.app

import com.barberflow.app.ui.FeedbackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regras puras do estado de execução que sobrevive ao giro no ViewModel da Activity. */
class OperationalExecutionStateTest {

    @Test fun `attach delivers directly to active tela and detach queues pending feedback once`() {
        val state = OperationalExecutionState()
        val tela1 = Any()
        val delivered = mutableListOf<Pair<String, FeedbackKind>>()

        state.attach(tela1) { message, kind -> delivered += message to kind }
        state.onBusyChange(true)
        state.deliverFeedback(tela1, "Produto salvo.", FeedbackKind.SUCCESS)
        state.onBusyChange(false)

        assertEquals(listOf("Produto salvo." to FeedbackKind.SUCCESS), delivered)
        assertNull(state.pendingFeedback)
        assertEquals(1, state.commitSeq)
        assertEquals(0, state.failureSeq)

        state.detach(tela1)
        state.onBusyChange(true)
        state.deliverFeedback(tela1, "Cliente salvo.", FeedbackKind.SUCCESS)
        state.onBusyChange(false)

        assertEquals(1, delivered.size)
        assertEquals("Cliente salvo." to FeedbackKind.SUCCESS, state.pendingFeedback)
        assertEquals("Cliente salvo." to FeedbackKind.SUCCESS, state.consumePendingFeedback())
        assertNull("pendente só pode ser consumido uma vez", state.consumePendingFeedback())
    }

    @Test fun `deliverFeedback queues pending feedback when a recreated tela already attached`() {
        val state = OperationalExecutionState()
        val telaAntiga = Any()
        val telaNova = Any()
        val deliveredNova = mutableListOf<Pair<String, FeedbackKind>>()

        state.attach(telaAntiga) { _, _ -> error("tela antiga não deve receber") }
        state.onBusyChange(true)
        state.detach(telaAntiga)
        state.attach(telaNova) { message, kind -> deliveredNova += message to kind }

        state.deliverFeedback(telaAntiga, "Pedido #1 aceito.", FeedbackKind.SUCCESS)
        state.onBusyChange(false)

        assertTrue("resultado da tela antiga passa pela fila pendente", deliveredNova.isEmpty())
        assertEquals("Pedido #1 aceito." to FeedbackKind.SUCCESS, state.consumePendingFeedback())
        assertNull(state.consumePendingFeedback())
    }

    @Test fun `claimFailure delivers once clears pending feedback and records claimedFailure`() {
        val state = OperationalExecutionState()
        val telaAntiga = Any()
        val errorText = "Não foi possível salvar. Seus dados anteriores foram preservados."

        state.onBusyChange(true)
        state.deliverFeedback(telaAntiga, errorText, FeedbackKind.ERROR)
        state.onBusyChange(false)

        assertEquals(1, state.failureSeq)
        assertEquals(0, state.commitSeq)
        assertEquals(errorText to FeedbackKind.ERROR, state.pendingFeedback)

        assertEquals(errorText, state.claimFailure())
        assertEquals(errorText, state.claimedFailure)
        assertNull("reivindicar a falha tira do aviso geral", state.pendingFeedback)
        assertNull("falha só pode ser reivindicada uma vez", state.claimFailure())
    }

    @Test fun `markCommitted keeps post-commit warning out of failureSeq and routes it to claimNotice`() {
        val state = OperationalExecutionState()
        val telaAntiga = Any()
        val guardNotice = "Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir."

        state.onBusyChange(true)
        state.markCommitted()
        state.deliverFeedback(telaAntiga, guardNotice, FeedbackKind.WARNING)
        state.onBusyChange(false)

        assertEquals("aviso pós-gravação não conta como falha", 0, state.failureSeq)
        assertEquals(1, state.commitSeq)
        assertNull("aviso pós-gravação não vai para claimFailure", state.claimFailure())
        assertEquals(guardNotice to FeedbackKind.WARNING, state.pendingFeedback)

        assertEquals(guardNotice, state.claimNotice())
        assertEquals(guardNotice, state.claimedNotice)
        assertNull("reivindicar o aviso interno tira do aviso geral", state.pendingFeedback)
        assertNull("aviso interno só pode ser reivindicado uma vez", state.claimNotice())
    }

    @Test fun `cancelling before commit increments failureSeq without leaving undelivered failure`() {
        val state = OperationalExecutionState()

        state.onBusyChange(true)
        assertTrue(state.busy)
        state.onBusyChange(false)

        assertFalse(state.busy)
        assertEquals(1, state.failureSeq)
        assertEquals(0, state.commitSeq)
        assertNull(state.pendingFeedback)
        assertNull(state.claimFailure())
    }

    @Test fun `starting a new run clears previous claimed states`() {
        val state = OperationalExecutionState()
        val tela = Any()

        state.onBusyChange(true)
        state.deliverFeedback(tela, "Erro anterior.", FeedbackKind.ERROR)
        state.onBusyChange(false)
        assertEquals("Erro anterior.", state.claimFailure())
        assertEquals("Erro anterior.", state.claimedFailure)

        state.onBusyChange(true)
        assertNull(state.claimedFailure)
        assertNull(state.claimedNotice)
        assertNull(state.claimFailure())
        assertNull(state.claimNotice())
    }
}
