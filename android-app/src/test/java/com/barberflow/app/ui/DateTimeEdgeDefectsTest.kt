package com.barberflow.app.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.TimeZone

/**
 * Testes de regressão em Robolectric/Compose para datas e horas nas bordas (caça 23: H3, H4 e H5):
 * - H3: HealthPanel formata avisos no fuso horário da barbearia (não no fuso do aparelho).
 * - H4: TeamSchedulePanel, NovoAgendamentoScreen e RemarcarSheet acompanham a virada da meia-noite.
 * - H5: NovoAgendamentoScreen e RemarcarSheet recusam encaixe em horário inexistente no horário de verão.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class DateTimeEdgeDefectsTest : ShellHarness() {

    private fun awaitCondition(message: String, condition: () -> Boolean) {
        var tries = 0
        while (!condition() && tries++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertTrue(message, condition())
    }

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.topWindowTexts(): List<String> =
        roots(this).last().walk().toList()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun ShellTestActivity.isSelectedInTopWindow(label: String): Boolean =
        roots(this).last().walk().any { node ->
            node.config.getOrNull(SemanticsProperties.Selected) == true &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.isDisabled(label: String): Boolean {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        } ?: error("nenhum botão '$label' na tela; textos: ${texts(this)}")
        return node.config.contains(SemanticsProperties.Disabled)
    }

    private fun ShellTestActivity.clickPrefix(prefix: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.startsWith(prefix) }
                }
        } ?: error("nenhum botão começando com '$prefix' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$prefix' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.awaitDatePickerDay(dayOfMonth: Int, year: Int): SemanticsNode {
        val dayRegex = Regex("(?<!\\d)$dayOfMonth(?!\\d)")
        val yearText = year.toString()
        fun find(): SemanticsNode? {
            val dialogRoot = roots(this).lastOrNull() ?: return null
            return dialogRoot.walk().firstOrNull { node ->
                if (!node.config.contains(SemanticsProperties.Selected) || !node.config.contains(SemanticsActions.OnClick)) {
                    return@firstOrNull false
                }
                val labels = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                labels.any { label -> yearText in label && dayRegex.containsMatchIn(label) }
            }
        }
        var found = find()
        var tries = 0
        while (found == null && tries++ < 40) {
            Thread.sleep(25)
            settle()
            found = find()
        }
        return found ?: error("dia $dayOfMonth/$year não encontrado no DatePicker; textos: ${texts(this)}")
    }

    @Test
    fun `H3 HealthPanel formats dismissed confirmation warning in business timezone instead of device timezone`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val previousTimeZone = TimeZone.getDefault()
        val warning =
            "A resposta do pedido de João já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        // 2020-06-15T02:30:00Z:
        // - no fuso do aparelho (UTC): 15/06 às 02:30
        // - em America/Rio_Branco (UTC-5): 14/06 às 21:30
        // - em America/Noronha (UTC-2): 15/06 às 00:30
        val recordedAt = Instant.parse("2020-06-15T02:30:00Z").toEpochMilli()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            settings.clearLocalData()
            settings.recordDismissedConfirmationWarning(warning, recordedAt)
            runBlocking {
                db.dao().saveSettings(BotSettingsEntity(timezone = "America/Rio_Branco"))
            }

            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
            activity.shows("Último aviso do robô", "Atual: Acre", warning, "14/06 às 21:30")
            activity.doesNotShow("15/06 às 02:30")

            activity.click("Ferramentas de suporte")
            activity.shows("Saúde do sistema", "Estado atualizado localmente.")
            awaitCondition("esperava '14/06 às 21:30' no cartão de Funcionamento e no HealthPanel") {
                texts(activity).count { it == "14/06 às 21:30" } == 2
            }
            activity.doesNotShow("15/06 às 02:30")

            // Trocar o fuso da barbearia para Fernando de Noronha deve atualizar ambos juntos.
            activity.click("Fernando de Noronha")
            activity.click("Salvar horário")
            activity.shows("Atual: Fernando de Noronha")
            awaitCondition("esperava '15/06 às 00:30' em ambos os cartões após trocar o fuso") {
                texts(activity).count { it == "15/06 às 00:30" } == 2
            }
            activity.doesNotShow("15/06 às 02:30", "14/06 às 21:30")
        } finally {
            settings.clearLocalData()
            TimeZone.setDefault(previousTimeZone)
        }
    }

    @Test
    fun `Instalacao warns on Funcionamento for another Brazilian offset and stays quiet for Fortaleza or foreign zone`() {
        val previousTimeZone = TimeZone.getDefault()
        val mismatchText = "O celular e a adega estão em horários diferentes. Toque aqui para conferir."
        try {
            runBlocking {
                db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Sao_Paulo"))
            }

            // Celular em Manaus (UTC-4) com adega em São Paulo (UTC-3): acende Atenção e mostra o aviso.
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            val mismatchActivity = launch(AppNavigationState().navigate(Destination.Instalacao))
            mismatchActivity.shows("Funcionamento", "Atenção", mismatchText)
            mismatchActivity.doesNotShow("Diagnóstico e fuso horário")

            // Controle São Paulo x Fortaleza (mesmo horário agora, UTC-3): não avisa.
            TimeZone.setDefault(TimeZone.getTimeZone("America/Fortaleza"))
            val fortalezaActivity = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            fortalezaActivity.shows("Funcionamento", "Diagnóstico e fuso horário")
            fortalezaActivity.doesNotShow(mismatchText)

            // Controle celular fora do Brasil (Nova York): não avisa.
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val foreignActivity = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            foreignActivity.shows("Funcionamento", "Diagnóstico e fuso horário")
            foreignActivity.doesNotShow(mismatchText)
        } finally {
            TimeZone.setDefault(previousTimeZone)
        }
    }

}
