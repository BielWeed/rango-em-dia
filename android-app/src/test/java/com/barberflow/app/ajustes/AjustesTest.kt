package com.barberflow.app.ajustes

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomLojaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.GrupoDeDias
import com.barberflow.app.cardapio.HorarioDaTela
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** A aba Ajustes e as páginas dela, com o aplicativo inteiro: o que a tela mostra é o que está guardado, e salvar muda só o que ela mostra. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class AjustesTest : ShellHarness() {
    private val loja get() = RoomStoreRepository(db)
    private val casa get() = RoomCasaRepository(db)
    private val agora = 1_797_540_000_000L

    private val cadastro = StoreSettings(
        storeName = "Cantina da Vila", minOrderCents = 3_050L, estimatedDeliveryMinMinutes = 30, estimatedDeliveryMaxMinutes = 45,
        alcoholCutoffEnabled = true, alcoholStartMinute = 540, alcoholEndMinute = 1_320, acceptPix = true, pixKey = "+5534999990000",
        pixHolderName = "José da Silva", acceptCardOnDelivery = true, acceptCash = false, cityDeliveryFeeCents = 950L,
    )
    private val marmitas = SampleRestaurante.cardapio("marmita")
    private val turnos = marmitas.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
        .flatMap { c -> (1..5).map { dia -> Turno("${c.id}-$dia", c.id, dia, 615, 660, 845) } }

    private fun preencher() = runBlocking {
        loja.saveSettings(cadastro)
        loja.saveNeighborhood(Neighborhood("b-1", "Centro", 500L, sortOrder = 1))
        loja.saveNeighborhood(Neighborhood("b-2", "Santa Mônica", 725L, sortOrder = 2))
        casa.mudar { _, _ -> marmitas to turnos }
        casa.mudarCasa {
            it.copy(retiradaAtiva = true, enderecoDaCasa = "Rua do Mercado, 120", retiradaMinMinutes = 15, retiradaMaxMinutes = 25, telefoneDaCozinha = "34 99999-0000", umPorVez = false)
        }
    }

    /** Tudo que a dona preencheu, do jeito que está no banco. */
    private fun fotoDoBanco(): Map<String, String> {
        val banco = db.openHelper.readableDatabase
        fun linhas(sql: String) = banco.query(sql).use { c ->
            buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { "${c.getColumnName(it)}=${c.getString(it)}" }) }
        }.sorted().joinToString("\n")
        return mapOf(
            "loja" to linhas("SELECT * FROM store_settings"),
            "bairros" to linhas("SELECT * FROM neighborhoods"),
            "casa" to linhas("SELECT * FROM restaurante"),
        )
    }

    private fun aba() = launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))

    private fun pagina(item: AjusteItem) = launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)).navigate(Destination.Ajuste(item)))

    private fun <T> espera(ler: suspend () -> T, ok: (T) -> Boolean): T {
        var valor = runBlocking { ler() }
        var vezes = 0
        while (!ok(valor) && vezes++ < 80) { Thread.sleep(25); settle(); valor = runBlocking { ler() } }
        return valor
    }

    private fun ShellTestActivity.nos() = roots(this).asReversed().flatMap { it.walk().toList() }

    private fun ShellTestActivity.escreve(campo: String, valor: String) {
        shows(campo)
        val no = nos().firstOrNull { n ->
            n.config.contains(SemanticsActions.SetText) &&
                n.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == campo } }
        } ?: error("nenhum campo '$campo' na tela; textos: ${texts(this)}")
        check(no.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor)))
        settle()
    }

    private fun ShellTestActivity.chave(nome: String): ToggleableState? = nos().firstOrNull { n ->
        n.config.contains(SemanticsProperties.ToggleableState) &&
            n.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == nome } }
    }?.config?.getOrNull(SemanticsProperties.ToggleableState)

    /** Espera a gravação anterior soltar o botão antes de tocar. */
    private fun ShellTestActivity.toca(nome: String) {
        shows(nome)
        var vezes = 0
        while (vezes++ < 80) {
            val no = nos().firstOrNull { n ->
                n.config.contains(SemanticsActions.OnClick) &&
                    n.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == nome } }
            }
            if (no != null && !no.config.contains(SemanticsProperties.Disabled)) break
            Thread.sleep(25)
            settle()
        }
        click(nome)
    }

    private fun ShellTestActivity.escritos(): List<String> = nos().mapNotNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text }

    private fun ShellTestActivity.volta() { onBackPressedDispatcher.onBackPressed(); settle() }

    // ---- a frente ------------------------------------------------------------------------------------------------------

    @Test
    fun `front page says in words what is saved and nothing technical`() {
        preencher()
        val tela = aba()
        tela.shows(
            "Ajustes", "Robô responde os clientes", "Não está respondendo?", "Horário de venda", "Entrega e taxas", "Ligada · 2 bairros e os outros",
            "Retirada no local", "Ligada", "Formas de pagamento", "Cartão e Pix", "Mais ajustes",
        )
        tela.doesNotShow("Instalação", "Sua casa", "Colocar o nome", "Bairros e taxas", "Funcionamento")
    }

    @Test
    fun `without a name the front page asks for it, never saves it blank, and comes back`() {
        val tela = aba()
        tela.shows("Falta o nome do restaurante. Sem ele o robô não responde.")
        tela.toca("Colocar o nome")
        tela.escreve("Nome", "   ")
        tela.toca("Salvar")
        tela.shows("Coloque o nome. Sem ele o robô não responde.")
        tela.escreve("Nome", " Cantina da Vila ")
        tela.toca("Salvar")
        assertEquals("Cantina da Vila", espera({ loja.settings().storeName }) { it.isNotEmpty() })
        tela.shows("Robô responde os clientes", "Nome salvo.")
        tela.doesNotShow("Colocar o nome")
    }

    // ---- nada do que ja foi preenchido se perde --------------------------------------------------------------------------

    @Test
    fun `opening every page and leaving changes nothing in the database`() {
        preencher()
        val antes = fotoDoBanco()
        for (item in AjusteItem.entries) {
            controller?.let { runCatching { it.pause().stop().destroy() } }
            val tela = pagina(item)
            tela.shows(item.label)
            tela.volta()
            tela.shows("Robô responde os clientes")
        }
        assertEquals(antes, fotoDoBanco())
    }

    @Test
    fun `saving a page without touching anything keeps fees, neighborhoods, hours and pix exactly as they were`() {
        preencher()
        val antes = fotoDoBanco()
        for (item in listOf(AjusteItem.PAGAMENTO, AjusteItem.RETIRADA, AjusteItem.MINIMO, AjusteItem.BEBIDA, AjusteItem.NOME, AjusteItem.COZINHA)) {
            controller?.let { runCatching { it.pause().stop().destroy() } }
            val tela = pagina(item)
            tela.toca("Salvar")
            tela.shows("Robô responde os clientes")
            assertEquals("salvar ${item.name} sem mexer", antes, fotoDoBanco())
        }
    }

    @Test
    fun `each saved page changes only its own field`() {
        preencher()
        val antes = fotoDoBanco()
        val tela = pagina(AjusteItem.ENTREGA)
        tela.toca("Santa Mônica")
        tela.escreve("Taxa de entrega", "8,00")
        tela.toca("Salvar")
        assertEquals(800L, espera({ loja.neighborhoods().first { it.id == "b-2" }.deliveryFeeCents }) { it == 800L })
        tela.shows("Tempo de entrega", "R$ 8,00", "R$ 5,00", "R$ 9,50")
        val depois = fotoDoBanco()
        assertEquals(antes["loja"], depois["loja"])
        assertEquals(antes["casa"], depois["casa"])
        assertEquals(antes["bairros"]!!.lines().first { "b-1" in it }, depois["bairros"]!!.lines().first { "b-1" in it })
    }

    @Test
    fun `leaving with something written asks first`() {
        preencher()
        val tela = pagina(AjusteItem.MINIMO)
        tela.escreve("Valor mínimo", "99,00")
        tela.volta()
        tela.shows("Sair sem salvar?")
        tela.toca("Continuar aqui")
        tela.shows("Valor mínimo")
        tela.volta()
        tela.toca("Sair sem salvar")
        tela.shows("Robô responde os clientes")
        assertEquals(3_050L, runBlocking { loja.settings().minOrderCents })
    }

    private fun chegaPedido(tela: ShellTestActivity) {
        runBlocking { db.orders().insertOrder(testOrderEntity("o-1", 1, status = "NEW", createdAt = System.currentTimeMillis() + 60_000L)) }
        tela.shows("Chegou pedido novo")
        repeat(4) { settle() } // o "Ver" ignora toque nos primeiros 800 ms
    }

    @Test
    fun `Ver of a new order asks before throwing away what was written, even after rotation`() {
        preencher()
        val tela = pagina(AjusteItem.MINIMO)
        tela.escreve("Valor mínimo", "99,00")
        chegaPedido(tela)
        tela.click("Ver")
        tela.shows("Sair sem salvar?")
        tela.toca("Continuar aqui")
        tela.doesNotShow("Sair sem salvar?")
        assertTrue("o que ela escreveu continua lá", "99,00" in tela.escritos())
        tela.click("Ver")
        tela.shows("Sair sem salvar?")

        ShellTestActivity.initial = null
        requireNotNull(controller).recreate()
        settle()
        val girada = requireNotNull(controller).get()
        girada.shows("Sair sem salvar?")
        girada.toca("Sair sem salvar")
        girada.shows("Pedidos", "Clientes")
        girada.doesNotShow("Valor mínimo", "Sair sem salvar?")
        assertEquals(3_050L, runBlocking { loja.settings().minOrderCents })
    }

    @Test
    fun `with nothing written Ver goes straight to the orders`() {
        preencher()
        val tela = pagina(AjusteItem.MINIMO)
        tela.shows("Valor mínimo")
        chegaPedido(tela)
        tela.click("Ver")
        tela.shows("Pedidos", "Clientes")
        tela.doesNotShow("Valor mínimo", "Sair sem salvar?")
    }

    @Test
    fun `tapping a notification asks too, also when the screen is rebuilt with it already waiting`() {
        preencher()
        try {
            val tela = pagina(AjusteItem.MINIMO)
            tela.escreve("Valor mínimo", "99,00")
            ShellTestActivity.abaDoAviso = MainTab.PEDIDOS
            ShellTestActivity.avisoTocado = 1
            tela.shows("Sair sem salvar?")
            tela.toca("Continuar aqui")
            assertTrue("99,00" in tela.escritos())

            // O Android refez a tela, e a notificação chega antes de a página ler o banco.
            ShellTestActivity.initial = null
            ShellTestActivity.avisoTocado = 2
            requireNotNull(controller).recreate()
            settle()
            val refeita = requireNotNull(controller).get()
            refeita.shows("Sair sem salvar?", "Valor mínimo")
            assertTrue("99,00" in refeita.escritos())
            refeita.toca("Sair sem salvar")
            refeita.shows("Pedidos", "Clientes")
            refeita.doesNotShow("Valor mínimo")
        } finally {
            ShellTestActivity.avisoTocado = 0
            ShellTestActivity.abaDoAviso = null
        }
    }

    // ---- entrega -------------------------------------------------------------------------------------------------------

    @Test
    fun `new neighborhood starts without a fee, refuses garbage and repeated names, and is saved in cents`() {
        preencher()
        val tela = pagina(AjusteItem.ENTREGA)
        tela.toca("+ Outro bairro")
        tela.escreve("Bairro", "  santa  monica ")
        tela.toca("Salvar")
        tela.shows("Esse bairro já está na lista.", "Valor inválido. Ex.: 7,00")
        tela.escreve("Bairro", "Tibery")
        tela.escreve("Taxa de entrega", "abc")
        tela.toca("Salvar")
        tela.shows("Valor inválido. Ex.: 7,00")
        assertEquals(2, runBlocking { loja.neighborhoods() }.size)
        tela.escreve("Taxa de entrega", "7,50")
        tela.toca("Salvar")
        val novo = espera({ loja.neighborhoods() }) { it.size == 3 }.single { it.name == "Tibery" }
        assertEquals(750L, novo.deliveryFeeCents)
        assertEquals("entra no fim da lista", 3, novo.sortOrder)
        tela.shows("Tibery", "R$ 7,50")
    }

    @Test
    fun `removing a neighborhood stops the robot from delivering there and it can come back with the same fee`() {
        preencher()
        val tela = pagina(AjusteItem.ENTREGA)
        tela.toca("Centro")
        tela.escreve("Taxa de entrega", "99,00")
        tela.toca("Remover este bairro")
        val removido = espera({ loja.neighborhoods().first { it.id == "b-1" } }) { !it.active }
        assertFalse(removido.active)
        assertEquals("o que não foi salvo não entra junto", 500L, removido.deliveryFeeCents)
        assertTrue(runBlocking { RoomLojaRepository(db).loja("c", agora) }.bairros.none { it.nome == "Centro" })
        tela.shows("Não entrego")
        tela.toca("Centro")
        tela.toca("Voltar a entregar aqui")
        assertEquals(500L, espera({ loja.neighborhoods().first { it.id == "b-1" } }) { it.active }.deliveryFeeCents)
    }

    @Test
    fun `other neighborhoods have their own fee, free delivery is zero, and off means only the list`() {
        preencher()
        val tela = pagina(AjusteItem.ENTREGA)
        tela.toca("Outros bairros")
        tela.escreve("Taxa de entrega", "abc")
        tela.toca("Salvar")
        tela.shows("Valor inválido. Ex.: 7,00")
        assertEquals(950L, runBlocking { loja.settings().cityDeliveryFeeCents })
        tela.escreve("Taxa de entrega", "0")
        tela.toca("Salvar")
        assertEquals(0L, espera({ loja.settings().cityDeliveryFeeCents }) { it == 0L })
        tela.shows("Tempo de entrega", "Grátis")
        tela.toca("Outros bairros")
        tela.toca("Entrego nos outros bairros")
        tela.toca("Salvar")
        assertNull(espera({ loja.settings().cityDeliveryFeeCents }) { it == null })
        tela.shows("Não entrego")
    }

    @Test
    fun `delivery time is chosen in minutes and refuses an end before the start`() {
        preencher()
        val tela = pagina(AjusteItem.ENTREGA)
        tela.shows("30 a 45 minutos")
        tela.toca("Tempo de entrega")
        tela.escreve("De (minutos)", "50")
        tela.escreve("Até (minutos)", "40")
        tela.toca("Pronto")
        tela.shows("Tem de ser igual ou maior que o de cima.")
        tela.escreve("Até (minutos)", "601")
        tela.shows("De 1 a 600 minutos.")
        assertEquals(30, runBlocking { loja.settings().estimatedDeliveryMinMinutes })
        tela.escreve("Até (minutos)", "70")
        tela.toca("Pronto")
        val salvo = espera({ loja.settings() }) { it.estimatedDeliveryMaxMinutes == 70 }
        assertEquals(50 to 70, salvo.estimatedDeliveryMinMinutes to salvo.estimatedDeliveryMaxMinutes)
        tela.shows("50 a 70 minutos")
    }

    @Test
    fun `turning delivery off with no pickup warns that no order can be closed`() {
        val tela = pagina(AjusteItem.ENTREGA)
        tela.toca("Faço entrega")
        tela.shows("Sem entrega e sem retirada, o robô não fecha pedido.")
        assertNull(espera({ RoomLojaRepository(db).loja("c", agora).entrega }) { it == null })
    }

    // ---- retirada ------------------------------------------------------------------------------------------------------

    @Test
    fun `pickup is only turned on with an address, survives rotation, and is saved in a single write`() {
        val banco = db.openHelper.writableDatabase
        banco.execSQL("CREATE TABLE _gravacoes (n INTEGER)")
        banco.execSQL("CREATE TRIGGER _ins AFTER INSERT ON restaurante BEGIN INSERT INTO _gravacoes VALUES (1); END")
        banco.execSQL("CREATE TRIGGER _upd AFTER UPDATE ON restaurante BEGIN INSERT INTO _gravacoes VALUES (1); END")
        fun gravacoes() = banco.query("SELECT COUNT(*) FROM _gravacoes").use { it.moveToFirst(); it.getInt(0) }

        val tela = pagina(AjusteItem.RETIRADA)
        tela.toca("Ligar retirada")
        tela.shows("Escreva o endereço. O robô manda para quem vai buscar.")
        tela.escreve("Endereço para buscar", "A".repeat(201))
        tela.shows("Use no máximo 200 caracteres.")
        assertEquals("nada foi gravado ainda", 0, gravacoes())
        tela.escreve("Endereço para buscar", "Rua do Mercado, 120")

        ShellTestActivity.initial = null
        requireNotNull(controller).recreate()
        settle()
        val girada = requireNotNull(controller).get()
        girada.toca("Ligar retirada")
        val salva = espera({ db.restaurante().casa() }) { it?.retiradaAtiva == true }
        assertEquals("Rua do Mercado, 120", salva?.enderecoDaCasa)
        assertEquals("endereço e retirada na mesma gravação", 1, gravacoes())
        assertEquals(Prazo(20, 30), runBlocking { RoomLojaRepository(db).loja("c", agora).retirada })
    }

    @Test
    fun `pickup already on can change its time or be turned off keeping the address`() {
        preencher()
        val tela = pagina(AjusteItem.RETIRADA)
        tela.shows("Fica pronto em", "15 a 25 minutos", "Desligar retirada")
        tela.toca("Fica pronto em")
        tela.escreve("Até (minutos)", "40")
        tela.toca("Pronto")
        tela.shows("15 a 40 minutos")
        assertEquals("só grava no Salvar", 25, runBlocking { db.restaurante().casa() }?.retiradaMaxMinutes)
        tela.toca("Salvar")
        assertEquals(40, espera({ db.restaurante().casa() }) { it?.retiradaMaxMinutes == 40 }?.retiradaMaxMinutes)
        tela.shows("Robô responde os clientes")
        tela.toca("Retirada no local")
        tela.toca("Desligar retirada")
        val desligada = espera({ db.restaurante().casa() }) { it?.retiradaAtiva == false }
        assertEquals(false, desligada?.retiradaAtiva)
        assertEquals("Rua do Mercado, 120", desligada?.enderecoDaCasa)
    }

    @Test
    fun `the address is written, fixed and erased without turning pickup on`() {
        val naLoja = RoomLojaRepository(db)
        fun salvarSemLigar(texto: String) {
            val tela = pagina(AjusteItem.RETIRADA)
            tela.shows("Ligar retirada")
            tela.doesNotShow("Salvar sem ligar")
            tela.escreve("Endereço para buscar", texto)
            tela.toca("Salvar sem ligar")
            assertEquals(texto, espera({ naLoja.loja("c", agora).enderecoDaCasa }) { it == texto })
            tela.shows("Salvo. A retirada continua desligada.", "Robô responde os clientes")
            assertNull("a retirada não pode ligar junto", runBlocking { naLoja.loja("c", agora).retirada })
            requireNotNull(controller).pause().stop().destroy()
            controller = null
        }
        salvarSemLigar("Rua Central, 50")
        salvarSemLigar("Rua Central, 52")
        salvarSemLigar("")

        val tela = pagina(AjusteItem.RETIRADA)
        tela.escreve("Endereço para buscar", "A".repeat(201))
        tela.toca("Salvar sem ligar")
        tela.shows("Use no máximo 200 caracteres.")
        assertEquals("", runBlocking { naLoja.loja("c", agora).enderecoDaCasa })
        tela.escreve("Endereço para buscar", "")
        tela.toca("Ligar retirada")
        tela.shows("Escreva o endereço. O robô manda para quem vai buscar.")
        assertNull(runBlocking { naLoja.loja("c", agora).retirada })
    }

    // ---- pagamento -----------------------------------------------------------------------------------------------------

    @Test
    fun `pix is never on without a key and the key is checked and saved normalized`() {
        val tela = pagina(AjusteItem.PAGAMENTO)
        tela.shows("Dinheiro", "Cartão na maquininha", "Pix")
        tela.doesNotShow("Sua chave Pix")
        tela.toca("Pix")
        tela.shows("Sua chave Pix", "Nome que aparece no banco")
        tela.toca("Salvar")
        tela.shows("Escreva a sua chave Pix.")
        tela.escreve("Sua chave Pix", "chave-invalida")
        tela.shows("Chave Pix inválida. Escreva o CPF com pontos ou o celular com (DDD).")
        tela.escreve("Sua chave Pix", "00000000000191")
        tela.shows("Escreva o CNPJ com pontos e barra: 00.000.000/0001-00.")
        assertEquals("", runBlocking { loja.settings().pixKey })
        tela.escreve("Sua chave Pix", "(34) 99999-0000")
        tela.shows("Celular: +5534999990000")
        tela.escreve("Sua chave Pix", "loja@exemplo.com")
        tela.shows("E-mail")
        tela.doesNotShow("E-mail: loja@exemplo.com")
        tela.escreve("Sua chave Pix", "(34) 99999-0000")
        tela.toca("Salvar")
        val salvo = espera({ loja.settings() }) { it.pixKey.isNotEmpty() }
        assertEquals("+5534999990000", salvo.pixKey)
        assertTrue(salvo.acceptPix)
        tela.shows("Pix salvo. Falta o nome do titular: sem ele o cliente vê o nome da casa.")
    }

    @Test
    fun `turning pix off keeps the key and turning it on again needs nothing`() {
        preencher()
        runBlocking { loja.saveSettings(cadastro.copy(newNumberPixFirst = true)) }
        val tela = pagina(AjusteItem.PAGAMENTO)
        tela.toca("Pix")
        tela.shows("Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.")
        val desligado = espera({ loja.settings() }) { !it.acceptPix }
        assertFalse(desligado.newNumberPixFirst)
        assertEquals("+5534999990000", desligado.pixKey)
        tela.toca("Pix")
        assertTrue(espera({ loja.settings() }) { it.acceptPix }.acceptPix)
        assertEquals(ToggleableState.On, tela.chave("Pix"))
    }

    /** O dono troca de conta às 19h, e quem pediu às 18h50 ainda vai pagar na chave que leu. */
    @Test
    fun `changing the key warns about the open pix orders that got the old one`() {
        preencher()
        val ms = System.currentTimeMillis()
        runBlocking {
            fun pedido(numero: Int, status: String = "NEW", at: Long = ms) = testOrderEntity("o-$numero", numero, status = status, createdAt = at)
            db.orders().insertOrder(pedido(12)); db.orders().insertOrder(pedido(14, "OUT_FOR_DELIVERY")); db.orders().insertOrder(pedido(13, "DELIVERED"))
            db.orders().insertOrder(pedido(15).copy(paymentMethod = "CASH")); db.orders().insertOrder(pedido(3, at = ms - 13 * 3_600_000L))
        }
        val tela = pagina(AjusteItem.PAGAMENTO)
        tela.escreve("Sua chave Pix", "nova@exemplo.com")
        tela.toca("Salvar")
        assertEquals("nova@exemplo.com", espera({ loja.settings() }) { it.pixKey == "nova@exemplo.com" }.pixKey)
        tela.shows("Pix salvo. Os pedidos #12 e #14 receberam a chave antiga. Se ela não vale mais, avise os clientes.")
    }

    /** Tirar a chave também desliga o Pix: os dois avisos saem juntos. */
    @Test
    fun `removing the key warns about the open pix orders and still says pix was turned off`() {
        preencher()
        runBlocking {
            loja.saveSettings(cadastro.copy(newNumberPixFirst = true))
            db.orders().insertOrder(testOrderEntity("o-12", 12, createdAt = System.currentTimeMillis()))
        }
        val tela = pagina(AjusteItem.PAGAMENTO)
        tela.escreve("Sua chave Pix", "")
        tela.toca("Salvar")
        val salvo = espera({ loja.settings() }) { it.pixKey.isEmpty() }
        assertFalse(salvo.acceptPix)
        tela.shows("Chave Pix removida. O pedido #12 recebeu a chave que você tirou.")
        tela.shows("Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.")
    }

    @Test
    fun `old key warning speaks of one order, of many, and stays quiet when nothing changed`() {
        val antes = StoreSettings(pixKey = "velha@exemplo.com", pixHolderName = "José")
        val nova = antes.copy(pixKey = "nova@exemplo.com")
        assertEquals("Pix salvo. O pedido #12 recebeu a chave antiga. Se ela não vale mais, avise o cliente.", ressalvaDoPix(antes, nova, listOf(12)))
        assertEquals(
            "Pix salvo. Os pedidos #1, #2, #3, #4, #5 e mais 2 receberam a chave antiga. Se ela não vale mais, avise os clientes. Falta o nome do titular: sem ele o cliente vê o nome da casa.",
            ressalvaDoPix(antes, nova.copy(pixHolderName = " "), listOf(7, 6, 5, 4, 3, 2, 1)),
        )
        assertNull("a mesma chave", ressalvaDoPix(antes, antes.copy(pixHolderName = "Maria"), listOf(12)))
        assertNull("sem pedido", ressalvaDoPix(antes, nova, emptyList()))
        assertNull("a primeira chave", ressalvaDoPix(antes.copy(pixKey = ""), nova, listOf(12)))
        val sem = antes.copy(pixKey = "", pixHolderName = "")
        assertNull("removida sem pedido", ressalvaDoPix(antes, sem, emptyList()))
        assertEquals("Chave Pix removida. Os pedidos #12 e #14 receberam a chave que você tirou.", ressalvaDoPix(antes, sem, listOf(14, 12)))
    }

    @Test
    fun `turning off the last payment warns that no order can be closed`() {
        runBlocking { loja.saveSettings(StoreSettings(storeName = "Cantina da Vila", acceptCardOnDelivery = true, acceptCash = true)) }
        val tela = pagina(AjusteItem.PAGAMENTO)
        tela.toca("Cartão na maquininha")
        tela.shows("Cartão desligado.")
        tela.toca("Dinheiro")
        tela.shows("Sem nenhuma forma de pagamento, o robô não fecha pedido.")
    }

    // ---- horário -------------------------------------------------------------------------------------------------------

    @Test
    fun `sale hours show each menu in words and the drink cutoff`() {
        preencher()
        val tela = pagina(AjusteItem.HORARIO)
        tela.shows("Horário de venda", marmitas.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.nome, "Bebida alcoólica", "Não vende das 22h às 9h")
        tela.toca("Bebida alcoólica")
        tela.shows("Parar de vender mais cedo", "PARA ÀS", "VOLTA ÀS")
        tela.toca("Parar de vender mais cedo")
        tela.toca("Salvar")
        val salvo = espera({ loja.settings() }) { !it.alcoholCutoffEnabled }
        assertEquals("desligar não perde o horário", 540 to 1_320, salvo.alcoholStartMinute to salvo.alcoholEndMinute)
        tela.shows("Horário de venda", "Vende até você fechar")
    }

    private val principais get() = marmitas.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }

    /** Dois cardápios, cada um com o seu horário; o segundo tem almoço e janta e um domingo diferente. */
    private fun doisCardapios(): Pair<String, String> {
        val base = principais.first()
        val casaCheia = marmitas.copy(cardapios = marmitas.cardapios + base.copy(id = "pizzas", nome = "Pizzas", ordem = base.ordem + 1))
        val daPizza = (1..6).flatMap { listOf(Turno("p-$it-a", "pizzas", it, 660, 700, 840), Turno("p-$it-j", "pizzas", it, 1_080, 1_100, 1_470)) } +
            Turno("p-7", "pizzas", 7, 1_020, 1_050, 1_380)
        preencher()
        runBlocking { assertEquals(ResultadoDaMudanca.Gravada, casa.mudar { _, _ -> casaCheia to turnos + daPizza }) }
        return base.id to "pizzas"
    }

    private fun guardado() = runBlocking { casa.cardapio() } as Guardado.Pronto

    @Test
    fun `saving the hours of one menu leaves the other menus exactly as they were`() {
        val (marmita, pizza) = doisCardapios()
        val antes = guardado()
        val foto = fotoDoBanco()
        val tela = pagina(AjusteItem.HORARIO)
        tela.toca(principais.first().nome)
        tela.shows("Horário de ${principais.first().nome}", "Dias", "Segunda a sexta", "Aceita pedido a partir das", "10:15", "Entrega a partir das", "11:00", "Aceita pedido até as", "14:05")
        tela.doesNotShow("18:00", "Pizzas")
        tela.toca("Aceita pedido até as")
        tela.toca("15")
        tela.toca(":30")
        tela.toca("Pronto")
        tela.shows("15:30")
        assertEquals("só grava no Salvar", antes, guardado())
        tela.toca("Salvar")
        val depois = espera({ guardado() }) { it != antes }
        assertEquals((1..5).map { Triple(it, 615 to 660, 930) }, depois.turnos.filter { it.cardapioId == marmita }.map { Triple(it.diaIso, it.aceitaDe to it.entregaDe, it.aceitaAte) })
        assertEquals("a pizza nem muda de id", antes.turnos.filter { it.cardapioId == pizza }, depois.turnos.filter { it.cardapioId == pizza })
        assertEquals("nem itens, nem preços", antes.cardapio, depois.cardapio)
        assertEquals(foto["loja"], fotoDoBanco()["loja"])
        assertEquals(foto["bairros"], fotoDoBanco()["bairros"])
        tela.shows("Horário de venda", "10:15 às 15:30")
    }

    @Test
    fun `what another screen saved meanwhile is kept, for this menu's items and for the other menu`() {
        val (marmita, pizza) = doisCardapios()
        val tela = pagina(AjusteItem.HORARIO)
        tela.toca(principais.first().nome)
        tela.toca("+ Outro horário (almoço e janta)")
        tela.shows("PRIMEIRO HORÁRIO", "SEGUNDO HORÁRIO", "18:00", "23:00")
        runBlocking { casa.mudar { c, t -> c to t.map { if (it.id == "p-7") it.copy(aceitaAte = 1_400) else it } } }
        settle()
        tela.toca("Salvar")
        val depois = espera({ guardado() }) { g -> g.turnos.count { it.cardapioId == marmita } == 10 }
        assertEquals(1_400, depois.turnos.single { it.id == "p-7" }.aceitaAte)
        assertEquals(13, depois.turnos.count { it.cardapioId == pizza })
    }

    @Test
    fun `opening and saving without touching keeps every hour, even two shifts and different days`() {
        doisCardapios()
        val antes = fotoDoBanco()
        val tela = pagina(AjusteItem.HORARIO)
        tela.toca("Pizzas")
        tela.shows("Segunda a sábado", "Domingo", "00:30", "Tirar o segundo horário")
        tela.toca("Salvar")
        tela.shows("Bebida alcoólica")
        assertEquals(antes, fotoDoBanco())
    }

    @Test
    fun `wrong hours are not saved, leaving asks first and the draft survives rotation`() {
        doisCardapios()
        val antes = guardado()
        val tela = pagina(AjusteItem.HORARIO)
        tela.toca(principais.first().nome)
        tela.toca("Aceita pedido até as")
        tela.toca("09")
        tela.toca("Pronto")
        tela.shows("O fim precisa ser depois do começo.")
        tela.toca("Salvar")
        tela.shows("Confira o horário marcado em vermelho.")
        assertEquals(antes, guardado())
        ShellTestActivity.initial = null
        requireNotNull(controller).recreate()
        settle()
        val girada = requireNotNull(controller).get()
        girada.shows("Horário de ${principais.first().nome}", "09:05", "O fim precisa ser depois do começo.")
        girada.volta()
        girada.toca("Sair sem salvar")
        girada.shows("Bebida alcoólica")
        assertEquals(antes, guardado())
    }

    @Test
    fun `days are picked for this menu, other days get their own hours and a day never repeats`() {
        val (marmita, _) = doisCardapios()
        val tela = pagina(AjusteItem.HORARIO)
        tela.toca(principais.first().nome)
        tela.toca("+ Outros dias, com outro horário")
        tela.toca("Domingo")
        tela.toca("Sexta")
        tela.toca("Pronto")
        tela.shows("Segunda a quinta", "Sexta e sábado", "+ Outros dias, com outro horário")
        tela.toca("Salvar")
        val dele = espera({ guardado().turnos.filter { it.cardapioId == marmita } }) { t -> t.any { it.diaIso == 6 } }
        assertEquals(listOf(1, 2, 3, 4, 5, 6), dele.map { it.diaIso }.sorted())
        assertEquals("os dias que não mudaram ficam como estavam", (1..4).map { 615 }, dele.filter { it.diaIso < 5 }.map { it.aceitaDe })
    }

    @Test
    fun `not selling one menu today closes only it, only today, and can be undone`() {
        val (marmita, pizza) = doisCardapios()
        val antes = guardado()
        val nome = principais.first().nome
        val tela = pagina(AjusteItem.HORARIO)
        tela.toca(nome)
        tela.toca("Hoje não vou vender $nome")
        fun fechado(id: String) = guardado().cardapio.cardapios.single { it.id == id }.fechado
        val valor = espera({ fechado(marmita) }) { it != null }
        assertTrue("só hoje", valor?.soNoDia != null)
        assertNull(fechado(pizza))
        assertEquals("o horário não muda", antes.turnos, guardado().turnos)
        tela.shows("Você fechou só por hoje.")
        tela.toca("Voltar a vender $nome")
        assertNull(espera({ fechado(marmita) }) { it == null })
        assertEquals(antes, guardado())
    }

    @Test
    fun `the draft of the hours goes to text and back`() {
        val grupos = listOf(
            GrupoDeDias(setOf(1, 2, 6), listOf(HorarioDaTela(600, 660, 870), HorarioDaTela(1_080, 1_110, 1_800))),
            GrupoDeDias(setOf(7), listOf(HorarioDaTela(360, 360, 1_470))),
        )
        assertEquals(grupos, gruposDoTexto(gruposEmTexto(grupos)))
        assertEquals(emptyList<GrupoDeDias>(), gruposDoTexto(gruposEmTexto(emptyList())))
    }

    @Test
    fun `turning the drink cutoff on over a whole day suggests real hours and turning it off again changes nothing`() {
        runBlocking { loja.saveSettings(cadastro.copy(alcoholCutoffEnabled = false, alcoholStartMinute = 0, alcoholEndMinute = 1_439)) }
        val antes = fotoDoBanco()
        val tela = pagina(AjusteItem.BEBIDA)
        tela.toca("Parar de vender mais cedo")
        tela.shows("23:00", "08:00", "dia seguinte")
        tela.doesNotShow("23:59", "00:00")
        tela.toca("Parar de vender mais cedo")
        tela.toca("Salvar")
        tela.shows("Robô responde os clientes")
        assertEquals(antes, fotoDoBanco())
    }

    @Test
    fun `the keyboard shrinks the settings page instead of pushing the title under the clock`() {
        val tela = pagina(AjusteItem.NOME)
        fun modo() = tela.window.attributes.softInputMode and android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
        assertEquals(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, modo())
        tela.volta()
        assertEquals("as outras telas ficam como estavam", android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_UNSPECIFIED, modo())
    }

    @Test
    fun `alcohol cutoff saves stop as end and resume as start`() {
        val tela = pagina(AjusteItem.BEBIDA)
        tela.toca("Parar de vender mais cedo")
        tela.shows("Hora de parar")
        tela.toca("22")
        tela.toca("VOLTA ÀS")
        tela.shows("Hora de voltar")
        tela.toca("09")
        tela.shows("dia seguinte")
        tela.toca("Salvar")
        val salvo = espera({ loja.settings() }) { it.alcoholCutoffEnabled }
        // Vende de 09:00 até 22:00: parar = fim, voltar = início. 09:00 e não 08:00, que é o padrão e não provaria nada.
        assertEquals(540 to 1_320, salvo.alcoholStartMinute to salvo.alcoholEndMinute)
    }

    @Test
    fun `sale now says open, closed, paused and never keeps a closing that already ended`() {
        val fuso = ZoneId.of("America/Sao_Paulo")
        val segunda = LocalDate.of(2026, 12, 28)
        fun as_(hora: Int, dia: LocalDate = segunda) = LocalDateTime.of(dia, java.time.LocalTime.of(hora, 0)).atZone(fuso).toInstant()
        val pronto = Guardado.Pronto(marmitas, turnos)
        val livre = RestauranteEntity()
        assertEquals("Aberto agora, até 14:05", vendaAgora(pronto, livre, as_(12), fuso))
        assertEquals("Fechado agora, abre às 10:15", vendaAgora(pronto, livre, as_(8), fuso))
        assertEquals("sexta à noite só abre na segunda", "Fechado agora", vendaAgora(pronto, livre, as_(20, LocalDate.of(2027, 1, 1)), fuso))
        assertEquals("Fechado por você", vendaAgora(pronto, livre.copy(fechadaPelaCasa = "2026-12-28"), as_(12), fuso))
        assertEquals("o fechado de ontem já acabou", "Aberto agora, até 14:05", vendaAgora(pronto, livre.copy(fechadaPelaCasa = "2026-12-27"), as_(12), fuso))
        val todosFechados = marmitas.copy(cardapios = marmitas.cardapios.map { it.copy(fechado = Acabou(null)) })
        assertEquals("Fechado por você", vendaAgora(pronto.copy(cardapio = todosFechados), livre, as_(12), fuso))
        assertEquals("Falta colocar", vendaAgora(pronto.copy(turnos = emptyList()), livre, as_(12), fuso))
        assertEquals("O cardápio não abriu", vendaAgora(Guardado.Estragado, livre, as_(12), fuso))
        assertEquals("Monte o cardápio primeiro", vendaAgora(Guardado.Nenhum, livre, as_(12), fuso))
    }

    // ---- mais ajustes --------------------------------------------------------------------------------------------------

    @Test
    fun `kitchen phone is checked and saved and the sending switch is saved at once`() {
        val tela = pagina(AjusteItem.COZINHA)
        tela.escreve("Número", "99999-0000")
        tela.toca("Salvar")
        tela.shows("Escreva o telefone com DDD, sem o zero na frente.")
        tela.toca("Mandar quando eu aceitar")
        assertEquals(false, espera({ db.restaurante().casa() }) { it?.mandarParaCozinha == false }?.mandarParaCozinha)
        assertEquals("o número errado não foi junto", "", runBlocking { db.restaurante().casa() }?.telefoneDaCozinha)
        tela.escreve("Número", "34 99999-0000")
        tela.toca("Salvar")
        assertEquals("34 99999-0000", espera({ db.restaurante().casa() }) { it?.telefoneDaCozinha == "34 99999-0000" }?.telefoneDaCozinha)
    }

    @Test
    fun `emojis, how the customer chooses and the robot test are in more settings`() {
        val tela = pagina(AjusteItem.MAIS)
        tela.shows("Nome do restaurante", "Falta colocar", "Escolher a cada pedido", "Som de pedido novo", "Guardar ou mandar a loja", "Aplicativo e ajuda")
        tela.toca("Emojis nas mensagens")
        assertEquals("ENXUTO", espera({ db.dao().conversationPreferences() }) { it?.stylePresetId == "ENXUTO" }?.stylePresetId)
        tela.toca("Cliente que escolhe 2 itens")
        tela.shows("Quando ele pode escolher mais de uma coisa, como 2 misturas:")
        tela.toca("Tudo na mesma mensagem")
        assertEquals(false, espera({ db.restaurante().casa() }) { it?.umPorVez == false }?.umPorVez)
        assertEquals(false, runBlocking { RoomLojaRepository(db).loja("c", System.currentTimeMillis()) }.casa.umPorVez)
        tela.volta()
        tela.shows("Manda tudo na mesma mensagem")
        tela.toca("Testar o robô")
        tela.shows("Cantina da Vila · exemplo", "Fechar")
    }

    @Test
    fun `app and help keeps the erase behind a question`() {
        preencher()
        val tela = pagina(AjusteItem.APLICATIVO)
        tela.shows("Atualizar o aplicativo", "Código de ativação", "Hora da cidade", "Pedir ajuda pelo WhatsApp", "Política de privacidade")
        val antes = fotoDoBanco()
        tela.toca("Apagar dados do aplicativo")
        tela.shows("Apagar dados deste aparelho?")
        tela.toca("Cancelar")
        assertEquals(antes, fotoDoBanco())
        tela.toca("Hora da cidade")
        tela.shows("Salvar horário")
        tela.volta()
        tela.shows("Pedir ajuda pelo WhatsApp")
    }
}
