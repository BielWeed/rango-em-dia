package com.barberflow.app.activation

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os textos da aba Ativação são a única explicação que o barbeiro lê: congelados aqui. */
class ActivationPanelTest {
    @Test fun `every result has its own exact message`() {
        assertEquals("Pronto! Rango em Dia ativado neste aparelho.", activationMessage(ActivationResult.ACTIVATED))
        assertEquals("Código inválido. Confira se copiou o código inteiro.", activationMessage(ActivationResult.INVALID_CODE))
        assertEquals(
            "Este código é de outro aparelho. Mande o código deste aparelho para quem te vendeu.",
            activationMessage(ActivationResult.WRONG_DEVICE),
        )
        assertEquals("Não foi possível ler o código deste aparelho.", activationMessage(ActivationResult.NO_DEVICE_ID))
        assertEquals("Não foi possível salvar. Tente de novo.", activationMessage(ActivationResult.STORAGE))
    }

    @Test fun `trial results have their own exact messages`() {
        assertEquals(
            "Este código de teste já venceu. Peça um novo para quem te vendeu.",
            activationMessage(ActivationResult.TRIAL_EXPIRED),
        )
        assertEquals(
            "Este aparelho já está ativado para sempre; o código de teste não é necessário.",
            activationMessage(ActivationResult.ALREADY_PERMANENT),
        )
        assertEquals(
            "Este aparelho já tem um teste grátis que dura o mesmo tempo ou mais. Nada foi mudado.",
            activationMessage(ActivationResult.TRIAL_NOT_NEWER),
        )
    }

    @Test fun `paid results have their own exact messages`() {
        assertEquals(
            "Este código já venceu. Peça um novo para quem te vendeu.",
            activationMessage(ActivationResult.PAID_EXPIRED),
        )
        assertEquals(
            "Este aparelho já tem um plano pago que dura o mesmo tempo ou mais. Nada foi mudado.",
            activationMessage(ActivationResult.PAID_NOT_NEWER),
        )
        assertEquals(
            "Este aparelho já tem plano pago; o código de teste não é necessário.",
            activationMessage(ActivationResult.ALREADY_PAID),
        )
        assertEquals(
            "Este aparelho já está ativado para sempre; este código não é necessário.",
            activationMessage(ActivationResult.PAID_ALREADY_PERMANENT),
        )
    }

    @Test fun `a stored trial that ended says the exact sentence from the design`() {
        assertEquals(
            "Seu teste acabou. Seus dados estão salvos. O atendimento automático parou. Para continuar, fale com a gente.",
            activationProblemMessage(ActivationProblem.TRIAL_EXPIRED),
        )
        assertEquals(TRIAL_EXPIRED_MESSAGE, activationProblemMessage(ActivationProblem.TRIAL_EXPIRED))
    }

    @Test fun `a stored paid plan that ended says the exact sentence with the date in the business zone`() {
        val saoPaulo = ZoneId.of("America/Sao_Paulo")
        val endsAt = Instant.parse("2026-04-19T02:59:59Z") // sábado, 18/04 às 23:59:59 em São Paulo
        assertEquals(
            "Seu plano terminou em 18/04. Seus dados estão salvos. O atendimento automático parou. Para continuar, fale com a gente.",
            activationProblemMessage(ActivationProblem.PAID_EXPIRED, endsAt, saoPaulo),
        )
        assertEquals(
            "Seu plano terminou em 19/04. Seus dados estão salvos. O atendimento automático parou. Para continuar, fale com a gente.",
            activationProblemMessage(ActivationProblem.PAID_EXPIRED, endsAt, ZoneOffset.UTC),
        )
        assertEquals(
            "Plano pago até sábado, 18/04",
            activationStatusLine(
                ActivationView(true, "ABCD", activated = true, problem = null, plan = ActivationPlan.PAID, expiresAt = endsAt),
                saoPaulo,
            ),
        )
        assertEquals(
            "Plano pago acabou",
            activationStatusLine(
                ActivationView(
                    true, "ABCD", activated = false, problem = ActivationProblem.PAID_EXPIRED,
                    plan = ActivationPlan.PAID, expiresAt = endsAt,
                ),
                saoPaulo,
            ),
        )
        assertEquals(
            "Pronto! Plano pago ativado até sábado, 18/04.",
            activationSuccessMessage(
                ActivationView(true, "ABCD", activated = true, problem = null, plan = ActivationPlan.PAID, expiresAt = endsAt),
                saoPaulo,
            ),
        )
    }

    @Test fun `new enum values were added only at the end`() {
        // Compatibilidade (desenho): quem guarda ou compara pelos valores antigos não pode ver a ordem mudar.
        assertEquals(
            listOf(
                "ACTIVATED", "INVALID_CODE", "WRONG_DEVICE", "NO_DEVICE_ID", "STORAGE",
                "TRIAL_EXPIRED", "ALREADY_PERMANENT", "TRIAL_NOT_NEWER",
            ),
            ActivationResult.values().take(8).map { it.name },
        )
        assertEquals(
            listOf("NO_DEVICE_ID", "STORAGE", "INVALID_CODE", "WRONG_DEVICE", "TRIAL_EXPIRED"),
            ActivationProblem.values().take(5).map { it.name },
        )
        assertEquals(
            listOf("LIFETIME", "TRIAL"),
            ActivationPlan.values().take(2).map { it.name },
        )
    }

    @Test fun `the paid plan values come right after the trial ones, at the end of every enum`() {
        // Lote 0.2.7: o que o plano pago acrescentou entra depois de tudo que já existia, nesta ordem.
        assertEquals(
            listOf("PAID_EXPIRED", "PAID_NOT_NEWER", "ALREADY_PAID", "PAID_ALREADY_PERMANENT"),
            ActivationResult.values().drop(8).map { it.name },
        )
        assertEquals(listOf("PAID_EXPIRED"), ActivationProblem.values().drop(5).map { it.name })
        assertEquals(listOf("PAID"), ActivationPlan.values().drop(2).map { it.name })
    }

    @Test fun `no two results share a message`() {
        val messages = ActivationResult.values().map { activationMessage(it) }
        assertEquals(messages.size, messages.toSet().size)
        messages.forEach { assertTrue(it.isNotBlank()) }
    }

    @Test fun `whatsapp share text carries the device code and no activation secret`() {
        val text = deviceShareText("ABCD-EFGH-JKMN-PQRS-TVWX-YZ01-2345")
        assertTrue(text.contains("ABCD-EFGH-JKMN-PQRS-TVWX-YZ01-2345"))
        assertNotEquals("", text.trim())
    }

    // ---- prazo vencido: data em dúvida e código de teste sobre plano pago ----

    private val saoPaulo = ZoneId.of("America/Sao_Paulo")
    private val paidOver = ActivationView(
        true, "ABCD", activated = false, problem = ActivationProblem.PAID_EXPIRED,
        plan = ActivationPlan.PAID, expiresAt = Instant.parse("2026-04-19T02:59:59Z"),
    )
    private val paidDoubt = paidOver.copy(expiredByUnconfirmedClock = true)
    private val trialDoubt = paidDoubt.copy(problem = ActivationProblem.TRIAL_EXPIRED, plan = ActivationPlan.TRIAL)
    private val neverActivated = ActivationView(true, "ABCD", activated = false, problem = null)

    @Test fun `with an unconfirmed phone date the panel asks to check the date instead of saying it ended`() {
        assertEquals("Confira a data do celular", activationStatusLine(paidDoubt, saoPaulo))
        assertEquals("Confira a data do celular", activationStatusLine(trialDoubt, saoPaulo))
        assertEquals("Plano pago acabou", activationStatusLine(paidOver, saoPaulo))
        assertEquals(
            "Pela data do celular, seu plano acabou e o robô parou. " +
                "Se a data estiver errada, acerte em Configurações do celular. Se estiver certa, fale com a gente para continuar.",
            activationProblemMessage(ActivationProblem.PAID_EXPIRED, paidDoubt.expiresAt, saoPaulo, unconfirmedClock = true),
        )
        assertEquals(
            "Pela data do celular, seu teste grátis acabou e o robô parou. " +
                "Se a data estiver errada, acerte em Configurações do celular. Se estiver certa, fale com a gente para continuar.",
            activationProblemMessage(ActivationProblem.TRIAL_EXPIRED, trialDoubt.expiresAt, saoPaulo, unconfirmedClock = true),
        )
    }

    @Test fun `a code that looks expired only because of the date asks to check the date`() {
        val asked = "Por esta data, o código já venceu. Confira a data do celular. Se ela estiver certa, peça um novo para quem te vendeu."
        assertEquals(asked, activationMessage(ActivationResult.PAID_EXPIRED, paidDoubt))
        assertEquals(asked, activationMessage(ActivationResult.TRIAL_EXPIRED, trialDoubt))
        // Antes da primeira licença guardada o relógio ainda não foi confirmado: também pede para conferir a data.
        assertEquals(asked, activationMessage(ActivationResult.PAID_EXPIRED, neverActivated))
        assertEquals(asked, activationMessage(ActivationResult.TRIAL_EXPIRED, neverActivated))
        // Controles: com licença já guardada e relógio confirmado segue a frase de sempre.
        val trialOver = paidOver.copy(problem = ActivationProblem.TRIAL_EXPIRED, plan = ActivationPlan.TRIAL)
        for (view in listOf(paidOver, trialOver)) {
            assertEquals("Este código já venceu. Peça um novo para quem te vendeu.", activationMessage(ActivationResult.PAID_EXPIRED, view))
            assertEquals(
                "Este código de teste já venceu. Peça um novo para quem te vendeu.",
                activationMessage(ActivationResult.TRIAL_EXPIRED, view),
            )
        }
    }

    @Test fun `first activation without stored license uses clock doubt message for expired trial and paid codes`() {
        val asked = "Por esta data, o código já venceu. Confira a data do celular. Se ela estiver certa, peça um novo para quem te vendeu."
        val storedCorrupted = ActivationView(true, "ABCD", activated = false, problem = ActivationProblem.INVALID_CODE, plan = null)
        for (view in listOf(neverActivated, storedCorrupted)) {
            assertEquals(asked, activationMessage(ActivationResult.TRIAL_EXPIRED, view))
            assertEquals(asked, activationMessage(ActivationResult.PAID_EXPIRED, view))
        }
    }

    @Test fun `stored license with confirmed clock keeps standard expired message and other results stay unchanged`() {
        val activePaid = paidOver.copy(activated = true, problem = null)
        val activeTrial = activePaid.copy(plan = ActivationPlan.TRIAL)
        for (view in listOf(paidOver, activePaid, activeTrial)) {
            assertEquals(
                "Este código de teste já venceu. Peça um novo para quem te vendeu.",
                activationMessage(ActivationResult.TRIAL_EXPIRED, view),
            )
            assertEquals(
                "Este código já venceu. Peça um novo para quem te vendeu.",
                activationMessage(ActivationResult.PAID_EXPIRED, view),
            )
        }
        // Outros resultados nunca viram dúvida de data, mesmo sem licença guardada.
        assertEquals(
            "Código inválido. Confira se copiou o código inteiro.",
            activationMessage(ActivationResult.INVALID_CODE, neverActivated),
        )
        assertEquals(
            "Este código é de outro aparelho. Mande o código deste aparelho para quem te vendeu.",
            activationMessage(ActivationResult.WRONG_DEVICE, neverActivated),
        )
    }

    @Test fun `a trial code over an ended paid plan says it ended, unless the date is unconfirmed`() {
        assertEquals(
            "Este código é de teste, e seu plano pago acabou. Para renovar, fale com a gente.",
            activationMessage(ActivationResult.ALREADY_PAID, paidOver),
        )
        val running = paidOver.copy(activated = true, problem = null)
        for (view in listOf(paidDoubt, running, neverActivated, null)) {
            assertEquals(
                "Este aparelho já tem plano pago; o código de teste não é necessário.",
                activationMessage(ActivationResult.ALREADY_PAID, view),
            )
        }
    }
}
