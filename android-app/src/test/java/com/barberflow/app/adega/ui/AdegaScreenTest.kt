package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class AdegaScreenTest : ShellHarness() {

    private fun launchAdega(): ShellTestActivity {
        return launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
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

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.clickByContentDescription(description: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
                }
        } ?: error("nenhum controle '$description' na tela; textos: ${texts(this)}")
        check(node.config[SemanticsActions.OnClick].action!!.invoke()) { "o controle '$description' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.toggleState(label: String): ToggleableState? =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.ToggleableState) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }?.config?.getOrNull(SemanticsProperties.ToggleableState)

    private fun ShellTestActivity.isSelected(label: String): Boolean =
        roots(this).asReversed().flatMap { it.walk().toList() }.any { node ->
            node.config.getOrNull(SemanticsProperties.Selected) == true &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.awaitEnabled(label: String) {
        var tries = 0
        while (tries++ < 40) {
            val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
                candidate.config.contains(SemanticsActions.OnClick) &&
                    candidate.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                    }
            }
            if (node != null && !node.config.contains(SemanticsProperties.Disabled)) return
            Thread.sleep(25)
            settle()
        }
    }

    @Test
    fun `shows png rows with stored values`() {
        val repo = RoomStoreRepository(db)
        runBlocking {
            repo.saveSettings(
                StoreSettings(
                    storeName = "Adega do Zé",
                    minOrderCents = 3000L,
                    estimatedDeliveryMinMinutes = 30,
                    estimatedDeliveryMaxMinutes = 45,
                    useSchedule = true,
                    alcoholCutoffEnabled = false,
                    acceptPix = true,
                    pixKey = "adega@exemplo.com",
                    acceptCardOnDelivery = true,
                    acceptCash = true,
                    newNumberPixFirst = false,
                ),
            )
            val fees = listOf(500L, 600L, 700L, 800L, 900L, 1000L, 1100L, 1200L)
            fees.forEachIndexed { index, fee ->
                repo.saveNeighborhood(
                    Neighborhood(
                        id = "b-${index + 1}",
                        name = "Bairro ${index + 1}",
                        deliveryFeeCents = fee,
                        sortOrder = index + 1,
                        active = true,
                    ),
                )
            }
            (1..7).forEach { day ->
                repo.saveHours(
                    StoreHours(
                        id = "h-$day",
                        dayOfWeek = day,
                        openMinute = 17 * 60,
                        closeMinute = 2 * 60,
                    ),
                )
            }
        }

        val activity = launchAdega()

        activity.shows(
            "ADEGA DO ZÉ",
            "Sua adega",
            "Instalação",
            "ENTREGA",
            "Bairros e taxas",
            "8 bairros · R$ 5 a 12",
            "Pedido mínimo",
            "R$ 30",
            "Tempo de entrega",
            "30 a 45 min",
            "PAGAMENTO",
            "Pix com a chave da loja",
            "Cartão na maquininha",
            "Dinheiro com troco",
            "HORÁRIO E SEGURANÇA",
            "Horário de funcionamento",
            "17h às 2h",
            "Parar álcool a partir de",
            "Desligado",
            "Cliente novo paga Pix antes",
            "LOJA E MENSAGENS",
            "Nome da adega",
            "Mensagens com emojis",
        )
        activity.doesNotShow("Cadastre a loja para o robô começar a responder")
    }

    @Test
    fun `test robot row opens the simulator`() {
        val activity = launchAdega()
        activity.shows("Testar o robô", "Conversa de mentira")
        activity.click("Conversa de mentira")
        activity.shows("Cantina da Vila · exemplo", "Fechar")
    }

    @Test
    fun `pix first cannot be turned on without key`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.shows("Cliente novo paga Pix antes")

        activity.click("Cliente novo paga Pix antes")

        activity.shows("Para exigir Pix antes, ligue o Pix e cadastre a chave.")
        assertEquals(ToggleableState.Off, activity.toggleState("Cliente novo paga Pix antes"))
        assertFalse(runBlocking { repo.settings().newNumberPixFirst })
    }

    @Test
    fun `turning pix off also turns pix first off`() {
        val repo = RoomStoreRepository(db)
        runBlocking {
            repo.saveSettings(
                StoreSettings(
                    acceptPix = true,
                    pixKey = "adega@exemplo.com",
                    newNumberPixFirst = true,
                ),
            )
        }

        val activity = launchAdega()
        activity.shows("Pix com a chave da loja", "Cliente novo paga Pix antes")

        activity.clickByContentDescription("Ativar Pix com a chave da loja")

        activity.shows("Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.")
        val saved = awaitDb({ repo.settings() }, { !it.acceptPix && !it.newNumberPixFirst })
        assertFalse(saved.acceptPix)
        assertFalse(saved.newNumberPixFirst)
    }

    @Test
    fun `pix key with holder is saved normalized`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.shows("Pix com a chave da loja")

        activity.click("Pix com a chave da loja")
        activity.shows("Chave Pix", "Nome do titular", "Salvar")

        activity.setText("Chave Pix", "chave-invalida")
        activity.click("Salvar")
        activity.shows("Chave Pix inválida.")
        assertEquals("", runBlocking { repo.settings().pixKey })

        activity.setText("Chave Pix", "(34) 99999-0000")
        activity.setText("Nome do titular", "José da Silva")
        activity.shows("Celular: +5534999990000")
        activity.click("Salvar")

        val saved = awaitDb({ repo.settings() }, { it.pixKey == "+5534999990000" })
        assertEquals("+5534999990000", saved.pixKey)
        assertEquals("José da Silva", saved.pixHolderName)
        assertTrue(saved.acceptPix)
    }

    @Test
    fun `emoji switch writes enxuto preset`() {
        val activity = launchAdega()
        activity.shows("Mensagens com emojis")

        activity.click("Mensagens com emojis")
        val disabled = awaitDb(
            { db.dao().conversationPreferences() },
            { it != null && it.stylePresetId == "ENXUTO" },
        )
        assertEquals("ENXUTO", disabled?.stylePresetId)

        activity.awaitEnabled("Mensagens com emojis")
        activity.click("Mensagens com emojis")
        val enabled = awaitDb(
            { db.dao().conversationPreferences() },
            { it != null && it.stylePresetId == "PADRAO" },
        )
        assertEquals("PADRAO", enabled?.stylePresetId)
    }

    @Test
    fun `overnight shift is saved`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.shows("Horário de funcionamento")

        activity.click("Horário de funcionamento")
        activity.shows("Seguir horário", "+ Turno")

        activity.click("+ Turno")
        activity.shows("Novo turno", "Dia", "ABRE", "FECHA", "Hora de abrir")

        activity.clickByContentDescription("Sexta")
        activity.click("17")
        activity.shows("Hora de fechar")
        assertTrue(activity.isSelected("FECHA"))
        activity.click("02")
        activity.shows("dia seguinte")
        activity.click("Salvar")

        val hours = awaitDb({ repo.hours() }, { it.size == 1 })
        assertEquals(1, hours.size)
        val shift = hours.single()
        assertEquals(5, shift.dayOfWeek)
        assertEquals(1020, shift.openMinute)
        assertEquals(120, shift.closeMinute)
        assertTrue(shift.crossesMidnight)
    }

    @Test
    fun `new shift without chosen hours shows error and does not save`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.shows("Horário de funcionamento")

        activity.click("Horário de funcionamento")
        activity.click("+ Turno")
        activity.shows("Novo turno", "--:--")

        activity.click("Salvar")
        activity.shows("Escolha o horário de abrir e o de fechar.")
        assertTrue(runBlocking { repo.hours() }.isEmpty())
    }

    @Test
    fun `shift picker applies selected minutes to opening time`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.shows("Horário de funcionamento")

        activity.click("Horário de funcionamento")
        activity.click("+ Turno")
        activity.shows("Novo turno", "Hora de abrir")

        activity.click("10")
        // Em turno novo, escolher a hora de abrir avança para FECHA; voltamos para ABRE para ajustar os minutos.
        activity.click("ABRE")
        activity.shows("Hora de abrir")
        activity.click(":30")
        activity.shows("10:30")
        activity.click("FECHA")
        activity.click("18")
        activity.click("Salvar")

        val hours = awaitDb({ repo.hours() }, { it.size == 1 })
        val shift = hours.single()
        assertEquals(630, shift.openMinute)
        assertEquals(1080, shift.closeMinute)
    }

    @Test
    fun `editing legacy shift with non-quarter minute keeps minute selected and preserves value`() {
        val repo = RoomStoreRepository(db)
        runBlocking {
            repo.saveHours(
                StoreHours(
                    id = "h-legacy",
                    dayOfWeek = 5,
                    openMinute = 17 * 60 + 20,
                    closeMinute = 2 * 60,
                ),
            )
        }

        val activity = launchAdega()
        activity.shows("Horário de funcionamento")

        activity.click("Horário de funcionamento")
        activity.shows("Sexta", "17:20 às 02:00")
        activity.click("Sexta")

        activity.shows("Editar turno", "17:20", ":20")
        assertTrue(activity.isSelected(":20"))
        assertTrue(activity.isSelected("17"))
        activity.click("Salvar")

        activity.shows("Seguir horário", "17:20 às 02:00")
        val saved = runBlocking { repo.hours() }.single()
        assertEquals("h-legacy", saved.id)
        assertEquals(5, saved.dayOfWeek)
        assertEquals(1040, saved.openMinute)
        assertEquals(120, saved.closeMinute)
    }

    @Test
    fun `clearing pix key turns pix first off and invalid min order is refused`() {
        val repo = RoomStoreRepository(db)
        runBlocking {
            repo.saveSettings(
                StoreSettings(
                    acceptPix = true,
                    pixKey = "adega@exemplo.com",
                    newNumberPixFirst = true,
                    minOrderCents = 2500L,
                ),
            )
        }

        val activity = launchAdega()
        activity.shows("R$ 25", "Pix com a chave da loja")

        activity.click("Pix com a chave da loja")
        activity.shows("Chave Pix", "Salvar")
        activity.setText("Chave Pix", "")
        activity.click("Salvar")

        activity.shows("Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.")
        val afterClear = awaitDb({ repo.settings() }, { it.pixKey.isEmpty() && !it.newNumberPixFirst })
        assertEquals("", afterClear.pixKey)
        assertFalse(afterClear.acceptPix)
        assertFalse(afterClear.newNumberPixFirst)

        activity.awaitEnabled("Pedido mínimo")
        activity.click("Pedido mínimo")
        activity.shows("Valor mínimo", "Salvar")
        activity.setText("Valor mínimo", "abc")
        activity.click("Salvar")
        activity.shows("Valor inválido. Ex.: 7,00")
        assertEquals(2500L, runBlocking { repo.settings().minOrderCents })

        activity.setText("Valor mínimo", "30,50")
        activity.click("Salvar")
        val afterMin = awaitDb({ repo.settings() }, { it.minOrderCents == 3050L })
        assertEquals(3050L, afterMin.minOrderCents)
        activity.shows("R$ 30,50")
    }

    @Test
    fun `schedule on without shifts warns the store looks closed`() {
        val repo = RoomStoreRepository(db)
        runBlocking { repo.saveSettings(StoreSettings(useSchedule = true)) }

        val activity = launchAdega()
        activity.shows("Fechada · sem turnos")
        activity.click("Horário de funcionamento")
        activity.shows("Sem turnos cadastrados: o robô vai dizer que a adega está fechada o tempo todo.")
    }

    @Test
    fun `alcohol cutoff saves stop as end and resume as start`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.shows("Parar álcool a partir de")

        activity.click("Parar álcool a partir de")
        activity.shows("Parar venda de álcool neste horário", "PARA ÀS", "VOLTA ÀS")
        if (activity.toggleState("Parar venda de álcool neste horário") != ToggleableState.On) {
            activity.click("Parar venda de álcool neste horário")
        }
        activity.shows("Hora de parar")
        activity.click("22")
        activity.click("VOLTA ÀS")
        activity.shows("Hora de voltar")
        activity.click("09")
        activity.shows("dia seguinte")
        activity.click("Salvar")

        val saved = awaitDb({ repo.settings() }, { it.alcoholCutoffEnabled })
        assertTrue(saved.alcoholCutoffEnabled)
        // Vende de 09:00 (início, incluso) até 22:00 (fim, excluso): parar = fim, voltar = início.
        // 09:00 e não 08:00: 480 é o padrão e não provaria que o campo "Voltar" foi gravado.
        assertEquals(540, saved.alcoholStartMinute)
        assertEquals(1320, saved.alcoholEndMinute)
    }

    @Test
    fun `neighborhood fee is saved in cents and garbage is refused`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.shows("Bairros e taxas")

        activity.click("Bairros e taxas")
        activity.click("+ Bairro")
        activity.shows("Novo bairro", "Nome do bairro", "Taxa de entrega")
        activity.setText("Nome do bairro", "Centro")
        activity.setText("Taxa de entrega", "abc")
        activity.click("Salvar")
        activity.shows("Valor inválido. Ex.: 7,00")
        assertTrue(runBlocking { repo.neighborhoods() }.isEmpty())

        activity.setText("Taxa de entrega", "7,50")
        activity.click("Salvar")
        val saved = awaitDb({ repo.neighborhoods() }, { it.size == 1 })
        assertEquals("Centro", saved.single().name)
        assertEquals(750L, saved.single().deliveryFeeCents)
    }

    @Test
    fun `delivery time with minimum above maximum is refused`() {
        val repo = RoomStoreRepository(db)
        val before = runBlocking { repo.settings() }
        val activity = launchAdega()
        activity.shows("Tempo de entrega")

        activity.click("Tempo de entrega")
        activity.setText("Mínimo (minutos)", "50")
        activity.setText("Máximo (minutos)", "40")
        activity.click("Salvar")
        activity.shows("O máximo precisa ser maior ou igual ao mínimo.")
        val after = runBlocking { repo.settings() }
        assertEquals(before.estimatedDeliveryMinMinutes, after.estimatedDeliveryMinMinutes)
        assertEquals(before.estimatedDeliveryMaxMinutes, after.estimatedDeliveryMaxMinutes)
    }

    @Test
    fun `unregistered store warning shows without store or name and disappears after saving`() {
        val warning = "Cadastre a loja para o robô começar a responder"
        val repo = RoomStoreRepository(db)

        // 1) Banco vazio (sem linha em store_settings): aviso aparece.
        val activity = launchAdega()
        activity.shows(warning, "Nome da adega")

        // 2) Linha gravada sem nome (ex.: chave "aberta") ou só com espaços: aviso continua visível.
        runBlocking { repo.setOpen(true) }
        settle()
        activity.shows(warning)

        runBlocking { repo.saveSettings(StoreSettings(storeName = "   ", isOpen = true)) }
        settle()
        activity.shows(warning)

        // 3) Salva o nome da adega na folha: aviso some.
        activity.click("Nome da adega")
        activity.shows("Salvar")
        activity.setText("Nome da adega", "Adega da Praça")
        activity.click("Salvar")

        val saved = awaitDb({ repo.settings() }, { it.storeName == "Adega da Praça" })
        assertEquals("Adega da Praça", saved.storeName)
        activity.shows("ADEGA DA PRAÇA")
        activity.doesNotShow(warning)
    }
}
