package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomLojaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun `shows casa rows with stored values and hides legacy rows`() {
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
        }

        val activity = launchAdega()

        activity.shows(
            "ADEGA DO ZÉ",
            "Sua casa",
            "Instalação",
            "ENTREGA E RETIRADA",
            "Fazer entrega",
            "Bairros e taxas",
            "8 bairros · R$ 5 a 12",
            "Pedido mínimo",
            "R$ 30",
            "Tempo de entrega",
            "30 a 45 min",
            "Retirada na casa",
            "Tempo de retirada",
            "20 a 30 min",
            "Endereço da casa",
            "Não informado",
            "PAGAMENTO",
            "Pix com a chave da casa",
            "Cartão na maquininha",
            "Dinheiro",
            "BEBIDA ALCOÓLICA",
            "Parar álcool a partir de",
            "Desligado",
            "CASA E MENSAGENS",
            "Nome da casa",
            "Emojis nas mensagens",
        )
        assertEquals(ToggleableState.On, activity.toggleState("Fazer entrega"))
        assertEquals(ToggleableState.Off, activity.toggleState("Retirada na casa"))
        activity.doesNotShow(
            "Toque para colocar o nome da casa. Sem ele o robô não responde.",
            "HORÁRIO E SEGURANÇA",
            "Horário de funcionamento",
            "Cliente novo paga Pix antes",
        )
    }

    @Test
    fun `test robot row opens the simulator`() {
        val activity = launchAdega()
        activity.shows("Testar o robô", "Conversa de mentira")
        activity.click("Conversa de mentira")
        activity.shows("Cantina da Vila · exemplo", "Finalizar")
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
        activity.shows("Pix com a chave da casa")

        activity.clickByContentDescription("Ativar Pix com a chave da casa")

        activity.shows("Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.")
        val saved = awaitDb({ repo.settings() }, { !it.acceptPix && !it.newNumberPixFirst })
        assertFalse(saved.acceptPix)
        assertFalse(saved.newNumberPixFirst)
    }

    @Test
    fun `pix key with holder is saved normalized`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.shows("Pix com a chave da casa")

        activity.click("Pix com a chave da casa")
        activity.shows("Chave Pix", "Nome do titular", "Salvar")

        activity.setText("Chave Pix", "chave-invalida")
        activity.click("Salvar")
        activity.shows("Chave Pix inválida. Escreva o CPF com pontos ou o celular com (DDD).")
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
    fun `pix key without a holder is saved and says what is missing`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.click("Pix com a chave da casa")
        activity.shows("Nome do titular", "O nome que aparece no banco quando o cliente paga.")

        activity.setText("Chave Pix", "00000000000191")
        activity.click("Salvar")
        activity.shows("Escreva o CNPJ com pontos e barra: 00.000.000/0001-00.")
        activity.setText("Chave Pix", "(34) 99999-0000")
        activity.click("Salvar")

        awaitDb({ repo.settings() }, { it.pixKey == "+5534999990000" })
        activity.shows("Pix salvo. Falta o nome do titular: sem ele o cliente vê o nome da casa.")
    }

    /** O dono troca de conta às 19h, e quem pediu às 18h50 ainda vai pagar na chave que leu. */
    @Test
    fun `changing the key warns about the open pix orders that got the old one`() {
        val repo = RoomStoreRepository(db)
        val agora = System.currentTimeMillis()
        runBlocking {
            repo.saveSettings(repo.settings().copy(acceptPix = true, pixKey = "velha@exemplo.com", pixHolderName = "José da Silva"))
            fun pedido(numero: Int, status: String = "NEW", at: Long = agora) = com.barberflow.app.testOrderEntity("o-$numero", numero, status = status, createdAt = at)
            db.orders().insertOrder(pedido(12)); db.orders().insertOrder(pedido(14, "OUT_FOR_DELIVERY")); db.orders().insertOrder(pedido(13, "DELIVERED"))
            db.orders().insertOrder(pedido(15).copy(paymentMethod = "CASH")); db.orders().insertOrder(pedido(3, at = agora - 13 * 3_600_000L))
        }
        val activity = launchAdega()
        activity.click("Pix com a chave da casa")
        activity.setText("Chave Pix", "nova@exemplo.com")
        activity.click("Salvar")
        assertEquals("nova@exemplo.com", awaitDb({ repo.settings() }, { it.pixKey == "nova@exemplo.com" }).pixKey)
        activity.shows("Pix salvo. Os pedidos #12 e #14 receberam a chave antiga. Se ela não vale mais, avise os clientes.")
    }

    /** Tirar a chave também desliga o Pix: os dois avisos saem juntos. */
    @Test
    fun `removing the key warns about the open pix orders and still says pix was turned off`() {
        val repo = RoomStoreRepository(db)
        runBlocking {
            repo.saveSettings(repo.settings().copy(acceptPix = true, pixKey = "velha@exemplo.com", pixHolderName = "José da Silva", newNumberPixFirst = true))
            db.orders().insertOrder(com.barberflow.app.testOrderEntity("o-12", 12, createdAt = System.currentTimeMillis()))
        }
        val activity = launchAdega()
        activity.click("Pix com a chave da casa")
        activity.setText("Chave Pix", "")
        activity.click("Salvar")
        awaitDb({ repo.settings() }, { it.pixKey.isEmpty() })
        activity.shows("Chave Pix removida. O pedido #12 recebeu a chave que você tirou.")
        activity.shows("Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.")
    }

    @Test
    fun `old key warning speaks of one order, of many, and stays quiet when nothing changed`() {
        val antes = StoreSettings(pixKey = "velha@exemplo.com", pixHolderName = "José"); val nova = antes.copy(pixKey = "nova@exemplo.com")
        assertEquals("Pix salvo. O pedido #12 recebeu a chave antiga. Se ela não vale mais, avise o cliente.", ressalvaDoPix(antes, nova, listOf(12)))
        assertEquals(
            "Pix salvo. Os pedidos #1, #2, #3, #4, #5 e mais 2 receberam a chave antiga. Se ela não vale mais, avise os clientes. Falta o nome do titular: sem ele o cliente vê o nome da casa.",
            ressalvaDoPix(antes, nova.copy(pixHolderName = " "), listOf(7, 6, 5, 4, 3, 2, 1)),
        )
        for ((nome, r) in listOf("a mesma chave" to ressalvaDoPix(antes, antes.copy(pixHolderName = "Maria"), listOf(12)), "sem pedido" to ressalvaDoPix(antes, nova, emptyList()),
            "a primeira chave" to ressalvaDoPix(antes.copy(pixKey = ""), nova, listOf(12)), "removida sem pedido" to ressalvaDoPix(antes, antes.copy(pixKey = "", pixHolderName = ""), emptyList()))) assertEquals(nome, null, r)
        val sem = antes.copy(pixKey = "", pixHolderName = "")
        assertEquals("Chave Pix removida. O pedido #12 recebeu a chave que você tirou.", ressalvaDoPix(antes, sem, listOf(12)))
        assertEquals("Chave Pix removida. Os pedidos #12 e #14 receberam a chave que você tirou.", ressalvaDoPix(antes, sem, listOf(14, 12)))
    }

    @Test
    fun `opening hours are reachable from the house tab`() {
        val repo = com.barberflow.app.adega.data.RoomCasaRepository(db)
        val marmitaria = com.barberflow.app.adega.conversation.sample.SampleRestaurante.cardapio("marmita")
        val activity = launchAdega()
        activity.shows("Horários de atendimento", "Monte o cardápio primeiro")

        runBlocking { repo.mudar { _, _ -> marmitaria to emptyList() } }
        activity.shows("Falta colocar")
        activity.click("Horários de atendimento")
        activity.shows("Cada cardápio abre e fecha sozinho", "Pode passar da meia-noite", "Salvar horários", "Fechar agora")
    }

    @Test
    fun `hours summary never keeps a closing that already ended`() {
        val sabado = java.time.LocalDate.of(2026, 12, 26)
        val c = com.barberflow.app.adega.conversation.sample.SampleRestaurante.cardapio("marmita")
        val turnos = c.cardapios.map { com.barberflow.app.cardapio.Turno(it.id, it.id, 6, 600, 600, 840) }
        val pronto = com.barberflow.app.adega.data.Guardado.Pronto(c, turnos)
        fun casa(fechada: String?) = com.barberflow.app.adega.data.RestauranteEntity(fechadaPelaCasa = fechada)
        assertEquals("Ver e mudar", resumoDosHorarios(pronto, casa(null), sabado))
        assertEquals("Fechada por você", resumoDosHorarios(pronto, casa("2026-12-26"), sabado))
        assertEquals("o fechado de ontem já acabou", "Ver e mudar", resumoDosHorarios(pronto, casa("2026-12-25"), sabado))
        val todosFechados = c.copy(cardapios = c.cardapios.map { it.copy(fechado = com.barberflow.app.cardapio.Acabou(null)) })
        assertEquals("Fechada por você", resumoDosHorarios(pronto.copy(cardapio = todosFechados), casa(null), sabado))
        assertEquals("Falta colocar", resumoDosHorarios(pronto.copy(turnos = emptyList()), casa(null), sabado))
        assertEquals("O cardápio não abriu", resumoDosHorarios(com.barberflow.app.adega.data.Guardado.Estragado, casa(null), sabado))
    }

    @Test
    fun `owner chooses how the customer answers and the robot obeys`() {
        val activity = launchAdega()
        activity.shows("Como o cliente escolhe")
        activity.shows("Um por vez")

        activity.click("Como o cliente escolhe")
        activity.shows("Vale onde cabe mais de uma escolha: misturas, sabores e adicionais.")
        activity.click("Tudo junto")
        awaitDb({ db.restaurante().casa() }, { it?.umPorVez == false })
        val loja = runBlocking { com.barberflow.app.adega.data.RoomLojaRepository(db).loja("c", System.currentTimeMillis()) }
        assertEquals(false, loja.casa.umPorVez)
    }

    @Test
    fun `owner who cooks alone turns off sending to the kitchen`() {
        val activity = launchAdega()
        activity.shows("Mandar para a cozinha ao aceitar")
        activity.click("Mandar para a cozinha ao aceitar")
        assertEquals(false, awaitDb({ db.restaurante().casa() }, { it?.mandarParaCozinha == false })?.mandarParaCozinha)
    }

    @Test
    fun `kitchen phone is checked and saved`() {
        val activity = launchAdega()
        activity.shows("WhatsApp da cozinha", "Escolher a cada pedido")
        activity.click("Escolher a cada pedido")
        activity.setText("Telefone com DDD", "99999-0000")
        activity.click("Salvar")
        activity.shows("Escreva o telefone com DDD, sem o zero na frente.")
        assertEquals("", runBlocking { db.restaurante().casa() }?.telefoneDaCozinha.orEmpty())
        activity.setText("Telefone com DDD", "34 99999-0000")
        activity.click("Salvar")
        assertEquals("34 99999-0000", awaitDb({ db.restaurante().casa() }, { it?.telefoneDaCozinha == "34 99999-0000" })?.telefoneDaCozinha)
    }

    @Test
    fun `emoji switch writes enxuto preset`() {
        val activity = launchAdega()
        activity.shows("Emojis nas mensagens")

        activity.click("Emojis nas mensagens")
        val disabled = awaitDb(
            { db.dao().conversationPreferences() },
            { it != null && it.stylePresetId == "ENXUTO" },
        )
        assertEquals("ENXUTO", disabled?.stylePresetId)

        activity.awaitEnabled("Emojis nas mensagens")
        activity.click("Emojis nas mensagens")
        val enabled = awaitDb(
            { db.dao().conversationPreferences() },
            { it != null && it.stylePresetId == "PADRAO" },
        )
        assertEquals("PADRAO", enabled?.stylePresetId)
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
        activity.shows("R$ 25", "Pix com a chave da casa")

        activity.click("Pix com a chave da casa")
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
        activity.shows("Defina a taxa de cada bairro.")
        assertTrue(
            "não deve instruir cadastrar Retirar na loja",
            texts(activity).none { it.contains("Retirar na loja") },
        )
        activity.click("+ Bairro")
        activity.shows("Novo bairro", "Nome do bairro", "Taxa de entrega")
        assertTrue(
            "placeholder do bairro não deve citar Retirar na loja",
            texts(activity).none { it.contains("Retirar na loja") },
        )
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
    fun `neighborhood sheet refuses active duplicate name and allows editing self`() {
        val repo = RoomStoreRepository(db)
        runBlocking { repo.saveNeighborhood(Neighborhood("b-1", "São José", deliveryFeeCents = 600L, active = true)) }
        val activity = launchAdega()
        activity.click("Bairros e taxas")
        activity.shows("São José")

        // Novo bairro com nome equivalente a outro ativo (sem acento, minúsculo e com espaços extras) é recusado.
        activity.click("+ Bairro")
        activity.setText("Nome do bairro", "  sao  jose ")
        activity.setText("Taxa de entrega", "8,00")
        activity.click("Salvar")
        activity.shows("Já existe um bairro com esse nome.")
        assertEquals(1, runBlocking { repo.neighborhoods() }.size)

        // Contraexemplo: editar o próprio bairro continua permitido.
        activity.click("Voltar")
        activity.click("São José")
        activity.setText("Taxa de entrega", "7,00")
        activity.click("Salvar")
        val updated = awaitDb({ repo.neighborhoods() }, { it.single().deliveryFeeCents == 700L })
        assertEquals(1, updated.size)
        assertEquals(700L, updated.single().deliveryFeeCents)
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
        val warning = "Toque para colocar o nome da casa. Sem ele o robô não responde."
        val repo = RoomStoreRepository(db)

        // 1) Banco vazio (sem linha em store_settings): aviso aparece.
        val activity = launchAdega()
        activity.shows(warning, "Nome da casa")

        // 2) Linha gravada sem nome (ex.: chave "aberta") ou só com espaços: aviso continua visível.
        runBlocking { repo.setOpen(true) }
        settle()
        activity.shows(warning)

        runBlocking { repo.saveSettings(StoreSettings(storeName = "   ", isOpen = true)) }
        settle()
        activity.shows(warning)

        // 3) Salva o nome da adega na folha: aviso some.
        activity.click("Nome da casa")
        activity.shows("Salvar")
        activity.setText("Nome da casa", "Adega da Praça")
        activity.click("Salvar")

        val saved = awaitDb({ repo.settings() }, { it.storeName == "Adega da Praça" })
        assertEquals("Adega da Praça", saved.storeName)
        activity.shows("ADEGA DA PRAÇA")
        activity.doesNotShow(warning)
    }

    @Test
    fun `store name is asked for on the warning and never saved blank`() {
        val repo = RoomStoreRepository(db)
        val activity = launchAdega()
        activity.click("Toque para colocar o nome da casa. Sem ele o robô não responde.")
        activity.setText("Nome da casa", "   ")
        activity.click("Salvar")
        activity.shows("Coloque o nome da casa. Sem ele o robô não responde.")
        activity.setText("Nome da casa", "Cantina da Vila")
        activity.click("Salvar")
        awaitDb({ repo.settings() }, { it.storeName == "Cantina da Vila" })
    }

    @Test
    fun `turning off the last payment warns that no order can be closed`() {
        val repo = RoomStoreRepository(db)
        runBlocking { repo.saveSettings(StoreSettings(storeName = "Cantina da Vila", acceptCardOnDelivery = true, acceptCash = true)) }
        val activity = launchAdega()
        activity.click("Cartão na maquininha")
        activity.shows("Pagamento atualizado.")
        activity.awaitEnabled("Dinheiro")
        activity.click("Dinheiro")
        activity.shows("Sem nenhuma forma de pagamento, o robô não fecha pedido.")
    }

    @Test
    fun `erasing the address with pickup on warns who will pick up`() {
        val casa = com.barberflow.app.adega.data.RoomCasaRepository(db)
        runBlocking { casa.mudarCasa { it.copy(retiradaAtiva = true, enderecoDaCasa = "Rua Central, 10") } }
        val activity = launchAdega()
        activity.click("Endereço da casa")
        activity.setText("Endereço da casa", "")
        activity.click("Salvar")
        activity.shows("Coloque o endereço da casa para quem vai retirar.")
    }

    @Test
    fun `enabling pickup without address asks for address and activates both on save`() {
        val now = 1_797_540_000_000L
        val lojaRepo = RoomLojaRepository(db)
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })

        val activity = launchAdega()
        activity.shows("Retirada na casa")
        activity.click("Retirada na casa")

        activity.shows("O robô manda este endereço para quem escolher retirar na casa.")
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })

        activity.setText("Endereço da casa", "A".repeat(201))
        activity.click("Salvar")
        activity.shows("Use no máximo 200 caracteres.")
        assertEquals("", runBlocking { lojaRepo.loja("cli-1", now).enderecoDaCasa })
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })

        activity.setText("Endereço da casa", "Rua do Mercado, 120, Centro")
        activity.click("Salvar")
        val savedAddress = awaitDb(
            { lojaRepo.loja("cli-1", now).enderecoDaCasa },
            { it == "Rua do Mercado, 120, Centro" },
        )
        assertEquals("Rua do Mercado, 120, Centro", savedAddress)
        assertEquals(Prazo(20, 30), runBlocking { lojaRepo.loja("cli-1", now).retirada })
        activity.shows("Endereço salvo. Retirada na casa ativada.", "Rua do Mercado, 120, Centro")
    }

    @Test
    fun `disabling delivery removes entrega from RoomLojaRepository and warns when last option is off`() {
        val now = 1_797_540_000_000L
        val lojaRepo = RoomLojaRepository(db)
        assertNotNull(runBlocking { lojaRepo.loja("cli-1", now).entrega })

        val activity = launchAdega()
        activity.shows("Fazer entrega")
        activity.click("Fazer entrega")

        activity.shows("Sem entrega e sem retirada, o robô não fecha pedido.")
        val entrega = awaitDb({ lojaRepo.loja("cli-1", now).entrega }, { it == null })
        assertNull(entrega)
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })
    }

    @Test
    fun `pickup time saves valid range and refuses invalid range`() {
        val now = 1_797_540_000_000L
        val lojaRepo = RoomLojaRepository(db)
        runBlocking { RoomCasaRepository(db).mudarCasa { it.copy(retiradaAtiva = true) } }

        val activity = launchAdega()
        activity.shows("Tempo de retirada", "20 a 30 min")

        activity.click("Tempo de retirada")
        activity.setText("Mínimo (minutos)", "50")
        activity.setText("Máximo (minutos)", "20")
        activity.click("Salvar")
        activity.shows("O máximo precisa ser maior ou igual ao mínimo.")
        assertEquals(Prazo(20, 30), runBlocking { lojaRepo.loja("cli-1", now).retirada })

        activity.setText("Mínimo (minutos)", "0")
        activity.setText("Máximo (minutos)", "601")
        activity.click("Salvar")
        activity.shows("Informe um número entre 1 e 600.")
        assertEquals(Prazo(20, 30), runBlocking { lojaRepo.loja("cli-1", now).retirada })

        activity.setText("Mínimo (minutos)", "15")
        activity.setText("Máximo (minutos)", "25")
        activity.click("Salvar")
        val saved = awaitDb({ lojaRepo.loja("cli-1", now).retirada }, { it == Prazo(15, 25) })
        assertEquals(Prazo(15, 25), saved)
        activity.shows("15 a 25 min")
    }
}
