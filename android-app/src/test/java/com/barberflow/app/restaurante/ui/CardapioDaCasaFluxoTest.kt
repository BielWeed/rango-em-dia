package com.barberflow.app.restaurante.ui

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.CardapioCodec
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.comNomeDaOpcao
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Defeito
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.Problema
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoDeProduto
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.comCopiaDoItem
import com.barberflow.app.cardapio.comOpcao
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.cardapio.montar
import com.barberflow.app.cardapio.novoProduto
import com.barberflow.app.cardapio.semCardapio
import com.barberflow.app.cardapio.semCardapio
import com.barberflow.app.cardapio.semOpcao
import com.barberflow.app.cardapio.semOpcaoDaCasa
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.operationalExecute
import com.barberflow.app.ui.shell.Destination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1000dp-xhdpi")
class CardapioDaCasaFluxoTest : ClientesHarness() {
    private val fuso: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val sextaMeioDia: Instant = LocalDateTime.parse("2026-12-25T12:00:00").atZone(fuso).toInstant()
    private val sexta: LocalDate = LocalDate.of(2026, 12, 25)

    private lateinit var db: AppDatabase
    private lateinit var repo: RoomCasaRepository
    private val destinos = mutableListOf<Destination>()
    private var proximoId = 0
    private var simularRascunhoEstragado = false

    @Before
    fun abreBanco() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.openHelper.writableDatabase
        repo = RoomCasaRepository(db)
        destinos.clear()
        proximoId = 0
        simularRascunhoEstragado = false
    }

    @After
    fun fechaBanco() {
        fechaHarness()
        db.close()
    }

    private fun gerarId(): String = "id-${++proximoId}"

    private fun abrirFluxo(letra: Float? = null) {
        mostrar(fontScale = letra) {
            var busy by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val inFlight = remember { AtomicBoolean(false) }
            val execute = remember(scope) {
                operationalExecute(
                    scope = scope,
                    dispatcher = Dispatchers.IO,
                    onBusyChange = { busy = it },
                    onFeedback = { _, _ -> },
                    inFlight = inFlight,
                )
            }
            val host = ScreenHost(
                busy = busy,
                execute = execute,
                navigate = { destinos += it },
            )
            CardapioDaCasaFluxo(
                db = db,
                host = host,
                agora = { sextaMeioDia },
                novoId = ::gerarId,
                decodificarRascunho = { texto ->
                    if (simularRascunhoEstragado) null else CardapioCodec.decode(texto)
                },
            )
        }
    }

    private fun esperar(motivo: String, condicao: () -> Boolean) {
        var tentativas = 0
        settle()
        while (!condicao() && tentativas++ < 80) {
            Thread.sleep(25)
            settle()
        }
        assertTrue("$motivo; textos na tela: ${texts()}", condicao())
    }

    private fun textosDaJanelaDoTopo(): List<String> =
        roots().last().walk()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }
            .toList()

    private fun voltarAndroid() {
        val dialogo = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing } as? ComponentDialog
        if (dialogo != null) {
            dialogo.onBackPressedDispatcher.onBackPressed()
        } else {
            activity.onBackPressedDispatcher.onBackPressed()
        }
        settle()
    }

    private fun digitar(rotulo: String, valor: String) {
        val campo = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.contains(SemanticsActions.SetText) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("nenhum campo '$rotulo'; textos: ${texts()}")
        check(campo.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo '$rotulo' recusou o texto"
        }
        settle()
    }

    private fun semear(vararg modelos: String, comTurnos: Boolean = true): Guardado.Pronto = runBlocking {
        val res = repo.mudar { _, _ ->
            val cardapio = montar(modelos.toSet(), ::gerarId)
            val turnos = if (comTurnos) {
                cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c ->
                    (1..6).map { diaIso -> Turno(gerarId(), c.id, diaIso, 600, 660, 840) }
                }
            } else {
                emptyList()
            }
            cardapio to turnos
        }
        assertEquals(ResultadoDaMudanca.Gravada, res)
        repo.cardapio() as Guardado.Pronto
    }

    private fun prontoDoBanco(): Guardado.Pronto = runBlocking { repo.cardapio() as Guardado.Pronto }

    // ---- Cuidar do cardápio

    @Test
    @Config(qualifiers = "w360dp-h4000dp-xhdpi")
    fun apagarOCardapioErradoLevaItensEHorariosEPoupaOOutro() {
        val antes = semear("marmita", "pizza")
        val (fica, sai) = antes.cardapio.cardapios.filter { it.ativo }.sortedBy { it.ordem }.let { it[0] to it[1] }
        abrirFluxo()
        esperar("abre") { texts().any { sai.nome in it } }
        clicar(sai.nome); settle()
        clicar("Apagar ${sai.nome}")
        assertTrue(textosDaJanelaDoTopo().toString(), "Apagar ${sai.nome}?" in textosDaJanelaDoTopo())
        clicar("Cancelar"); settle()
        assertEquals("cancelar não apaga", antes, prontoDoBanco())
        clicar("Apagar ${sai.nome}"); clicar("Apagar")
        esperar("apagou") { prontoDoBanco().cardapio.cardapios.none { it.id == sai.id } }
        val depois = prontoDoBanco()
        assertTrue(depois.turnos.isNotEmpty()); assertTrue(depois.turnos.all { it.cardapioId == fica.id })
        assertEquals(antes.cardapio.semCardapio(sai.id), depois.cardapio)
        esperar("com um só não oferece apagar") { texts().none { it == "Apagar ${fica.nome}" } }
    }

    /** O dono, 29/12/2026: o topo sumia quando a lista descia. A seta e o título ficam parados nas cinco telas do cardápio. */
    @Test
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    fun aSetaEOTituloNaoSomemAoRolar() {
        semear("marmita", "pizza")
        abrirFluxo()
        fun rola(dy: Float): Float {
            val lista = roots().last().walk().first { it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
            lista.config[SemanticsActions.ScrollBy].action!!.invoke(0f, dy); settle()
            return lista.config[SemanticsProperties.VerticalScrollAxisRange].value()
        }
        fun entra(texto: String) {
            esperar("achou $texto") { if (texto in textosDaJanelaDoTopo()) true else { rola(300f); false } }
            clicar(texto)
        }
        fun topo(titulo: String) = roots().last().walk().toList().let { nos ->
            listOf(
                nos.first { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("Voltar") }.boundsInRoot,
                nos.first { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == titulo } }.boundsInRoot,
            )
        }
        fun parado(titulo: String) {
            esperar("abriu $titulo") { titulo in textosDaJanelaDoTopo() }
            val antes = topo(titulo)
            assertTrue("$titulo: a lista rola", rola(100_000f) > 0f)
            assertEquals("$titulo: o topo fica parado", antes, topo(titulo))
            assertTrue("$titulo: a seta aparece inteira", antes[0].top >= 0f && antes[0].height >= 47 * density)
        }

        esperar("abre") { "+ Adicionar" in texts() }
        clicar("+ Adicionar"); parado("O que mais sua casa vende?"); voltarAndroid()
        entra("Horários"); esperar("abriu") { "Cada cardápio abre e fecha sozinho" in texts() }; parado("Horários"); voltarAndroid()
        entra("+ Item"); parado("O que vai cadastrar?"); rola(-100_000f)
        clicar("Marmita"); esperar("abriu") { "O que o robô pergunta" in texts() }; parado("Marmita"); rola(-100_000f)
        clicar("Tamanho"); esperar("abriu") { "Pronto" in textosDaJanelaDoTopo() }; parado("Tamanho")
    }

    /** Deitado e com a letra no máximo, os dois botões empilhados mais o topo parado quase tiravam a lista do item da tela. */
    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun comOCelularDeitadoELetraGrandeAListaDoItemContinuaNaTela() {
        semear("marmita")
        abrirFluxo(letra = 2f)
        fun lista() = roots().last().walk().first { it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
        esperar("achou + Item") {
            if ("+ Item" in textosDaJanelaDoTopo()) true else { lista().config[SemanticsActions.ScrollBy].action!!.invoke(0f, 100f); settle(); false }
        }
        clicar("+ Item"); esperar("tipos") { "O que vai cadastrar?" in textosDaJanelaDoTopo() }
        clicar("Marmita"); esperar("abriu o item") { "O que o robô pergunta" in texts() }

        fun botao(texto: String) = nodeWithText(texto).boundsInRoot
        assertTrue("os dois botões ficam lado a lado", botao("Salvar").left >= botao("Testar conversa").right)
        assertTrue("sobra lista na tela: ${lista().boundsInRoot}", lista().boundsInRoot.height >= 100 * density)
    }

    /** Sobremesa que só sai com a comida: a casa junta ao cardápio aberto, e pode voltar atrás. */
    @Test
    @Config(qualifiers = "w360dp-h4000dp-xhdpi")
    fun umCardapioPassaAVenderJuntoComOsOutrosEVolta() {
        val antes = semear("marmita", "pizza")
        val (fica, junta) = antes.cardapio.cardapios.filter { it.ativo }.sortedBy { it.ordem }.let { it[0] to it[1] }
        abrirFluxo()
        esperar("abre") { texts().any { junta.nome in it } }
        clicar(junta.nome); settle()
        clicar("Vender ${junta.nome} junto com os outros"); clicar("Vender junto")
        esperar("juntou") { prontoDoBanco().cardapio.cardapios.first { it.id == junta.id }.tipo == TipoCardapio.ACOMPANHANTE }
        assertTrue("sem horário próprio", prontoDoBanco().turnos.all { it.cardapioId == fica.id }); assertEquals(antes.cardapio.itens, prontoDoBanco().cardapio.itens)
        esperar("oferece voltar") { texts().any { it == "Dar horário próprio a ${junta.nome}" } }
        clicar(fica.nome); settle()
        assertTrue("a casa não fica sem cardápio com horário", texts().none { it.startsWith("Vender ${fica.nome} junto") })
        clicar(junta.nome); settle(); clicar("Dar horário próprio a ${junta.nome}")
        assertEquals("um toque só não tira do ar", TipoCardapio.ACOMPANHANTE, prontoDoBanco().cardapio.cardapios.first { it.id == junta.id }.tipo)
        clicar("Dar horário próprio")
        esperar("voltou") { prontoDoBanco().cardapio.cardapios.first { it.id == junta.id }.tipo == TipoCardapio.PRINCIPAL }
    }

    /** Desligou o refrigerante em Bebidas, e o combo continuava vendendo. */
    @Test
    @Config(qualifiers = "w360dp-h4000dp-xhdpi")
    fun oMesmoProdutoEmOutroLugarEhPerguntado() {
        semear("hamburguer", "bebidas")
        runBlocking { repo.mudar { atual, turnos -> novoProduto(atual, atual.cardapios.first { it.nome == "Lanches" }.id, TipoDeProduto.COMBO, ::gerarId).first to turnos } }
        fun item() = prontoDoBanco().cardapio.itens.first { it.nome == "Refrigerante lata" }.acabou
        fun opcao() = prontoDoBanco().cardapio.lista.first { it.nome == "Refrigerante lata" }.acabou
        abrirFluxo()
        esperar("abre") { texts().any { "Bebidas" in it } }
        clicar("Bebidas"); settle()
        tocar(nodeWithDescription("Refrigerante lata, tem hoje"), "chave do refrigerante"); clicar("Só hoje, volta às 6h")
        esperar("pergunta do combo") { "Refrigerante lata acabou em Combo também?" in texts() }
        assertEquals("só pergunta", null, opcao())
        clicar("Sim, desligar lá também"); esperar("os dois") { item() != null && opcao() == item() }
        esperar("fechou") { texts().none { "também?" in it } }
        tocar(nodeWithDescription("Refrigerante lata, acabou"), "chave do refrigerante")
        esperar("pergunta da volta") { "Refrigerante lata voltou em Combo também?" in texts() }
        clicar("Não, só aqui"); settle(); assertEquals(null, item()); assertTrue(opcao() != null)
    }

    @Test
    @Config(qualifiers = "w360dp-h4000dp-xhdpi")
    fun mudarONomeDoCardapio() {
        val antes = semear("marmita"); val alvo = antes.cardapio.cardapios.single()
        abrirFluxo()
        esperar("abre") { texts().any { it == "Mudar o nome de ${alvo.nome}" } }
        clicar("Mudar o nome de ${alvo.nome}")
        digitar("Nome", "  Almoço da Lu "); clicar("Salvar")
        esperar("gravou") { prontoDoBanco().cardapio.cardapios.single().nome == "Almoço da Lu" }
        assertEquals("só o nome muda", antes.cardapio.itens, prontoDoBanco().cardapio.itens)
    }

    // ---- Fluxo com banco real em memória ----------------------------------------------------------------------------

    @Test
    fun `first time selects Marmita and Pizza and opens cardapio with both`() {
        abrirFluxo()
        esperar("primeira vez abre O que sua casa vende") { texts().contains("O que sua casa vende?") }
        clicar("Marmita")
        clicar("Pizza")
        clicar("Montar com 2 marcados")

        esperar("tela do cardápio abriu com os dois cardápios") {
            val t = texts()
            t.contains("Cardápio") && t.contains("Marmitas") && t.contains("Pizzas")
        }
        val salvo = prontoDoBanco()
        assertEquals(listOf("Marmitas", "Pizzas"), salvo.cardapio.cardapios.map { it.nome })
        assertEquals(emptyList<Problema>(), conferir(salvo.cardapio))
    }

    @Test
    fun `marking item acabou saves and preserves concurrent external change`() {
        semear("prato")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Filé de frango com fritas") }

        // Abre a pergunta "Acabou?" e, enquanto ela está aberta, outra escrita altera outro item e o preço deste.
        tocar(nodeWithDescription("Filé de frango com fritas, tem hoje"), "Chave do filé")
        esperar("diálogo Acabou abriu") { texts().contains("Acabou Filé de frango com fritas?") }

        runBlocking {
            val externa = repo.mudar { atual, turnos ->
                atual.copy(
                    itens = atual.itens.map { item ->
                        when (item.nome) {
                            "Filé de frango com fritas" -> item.copy(precoCents = 2_600L)
                            "Parmegiana de frango" -> item.copy(nome = "Parmegiana da casa", precoCents = 3_400L)
                            else -> item
                        }
                    },
                ) to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, externa)
        }

        clicar("Só hoje, volta às 6h")
        esperar("acabou foi gravado") {
            prontoDoBanco().cardapio.itens.first { it.nome == "Filé de frango com fritas" }.acabou == Acabou(sexta)
        }

        val depois = prontoDoBanco().cardapio
        val file = depois.itens.first { it.nome == "Filé de frango com fritas" }
        val parmegiana = depois.itens.first { it.nome == "Parmegiana da casa" }
        assertEquals(Acabou(sexta), file.acabou)
        assertEquals("preço alterado por fora no mesmo item não se perde", 2_600L, file.precoCents)
        assertEquals("outro item alterado por fora não se perde", 3_400L, parmegiana.precoCents)
    }

    @Test
    fun `saving an item does not undo external changes made to another item`() {
        semear("prato")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Filé de frango com fritas") }

        clicar("Filé de frango com fritas")
        esperar("MontarItem abriu") { texts().contains("O que o robô pergunta") }

        // Edita o nome do primeiro item no rascunho.
        clicar("Filé de frango com fritas")
        esperar("diálogo de nome abriu") { texts().contains("Nome e descrição") }
        digitar("Nome", "Filé grelhado")
        clicar("Pronto")
        esperar("rascunho atualizado na tela") { texts().contains("Filé grelhado") }

        // Por fora, outro item ganha nome e preço novos no banco.
        runBlocking {
            val externa = repo.mudar { atual, turnos ->
                atual.copy(
                    itens = atual.itens.map { item ->
                        if (item.nome == "Parmegiana de frango") item.copy(nome = "Parmegiana suprema", precoCents = 3_900L)
                        else item
                    },
                ) to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, externa)
        }

        clicar("Salvar")
        esperar("voltou para o cardápio após salvar") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && t.contains("Cardápio") && t.contains("Filé grelhado") && t.contains("Parmegiana suprema")
        }

        val depois = prontoDoBanco().cardapio
        assertTrue(depois.itens.any { it.nome == "Filé grelhado" })
        val outro = depois.itens.first { it.nome == "Parmegiana suprema" }
        assertEquals(3_900L, outro.precoCents)
    }

    @Test
    fun `new item asks its type first and pasta is born with its own questions`() {
        semear("esfirra", "bebidas")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("+ Item") }
        clicar("+ Item")
        esperar("pergunta o tipo antes de abrir o item") { texts().contains("O que vai cadastrar?") }
        mostra("ESFIRRAS", "Só nome e preço", "Com adicional e retirada", "Marmita", "Macarrão", "Pizza", "Combo")

        voltarAndroid()
        esperar("voltar não cria nada") { roots().size == 1 }
        val antes = prontoDoBanco().cardapio
        clicar("+ Item")
        esperar("abriu de novo") { texts().contains("O que vai cadastrar?") }
        clicar("Macarrão")
        esperar("o item abriu com as perguntas do macarrão") {
            val t = texts(); t.contains("O que o robô pergunta") && t.contains("Massa") && t.contains("Molho")
        }
        assertEquals("nada gravado antes de Salvar", antes, prontoDoBanco().cardapio)

        clicar("Salvar")
        esperar("macarrão gravado") { prontoDoBanco().cardapio.itens.any { it.nome == "Macarrão" } }
        val depois = prontoDoBanco().cardapio
        val categoria = depois.categorias.first { it.id == depois.itens.first { i -> i.nome == "Macarrão" }.categoriaId }
        assertEquals("esfirra é lista de vários: o macarrão ganha a categoria dele", "Macarrão", categoria.nome)
        assertEquals(antes.itens.size + 1, depois.itens.size); assertEquals(emptyList<Problema>(), conferir(depois))
    }

    @Test
    fun `refused save keeps draft on screen and shows problem message`() {
        val inicial = semear("prato", "marmita")
        val cardapioPratosId = inicial.cardapio.cardapios.first { it.nome == "Pratos" }.id

        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Pratos") }
        clicar("Pratos")
        esperar("mostrou os pratos") { texts().contains("Filé de frango com fritas") }

        clicar("Filé de frango com fritas")
        esperar("MontarItem abriu") { texts().contains("O que o robô pergunta") }

        clicar("Filé de frango com fritas")
        esperar("diálogo de nome abriu") { texts().contains("Nome e descrição") }
        digitar("Nome", "Filé especial")
        clicar("Pronto")
        esperar("rascunho com nome novo") { texts().contains("Filé especial") }

        // Outra tela apaga o cardápio Pratos (e sua categoria): salvar o rascunho gera REFERENCIA_QUEBRADA e é recusado.
        runBlocking {
            assertEquals(
                ResultadoDaMudanca.Gravada,
                repo.mudar { atual, turnos -> atual.semCardapio(cardapioPratosId) to turnos },
            )
        }

        clicar("Salvar")

        val fraseEsperada = "Algo ficou fora do lugar em Filé especial. Refaça a última mudança."
        esperar("frase da recusa apareceu") { texts().contains(fraseEsperada) }
        mostra("Filé especial", "Salvar", "O que o robô pergunta")
        assertTrue("nada foi gravado por cima", prontoDoBanco().cardapio.itens.none { it.nome == "Filé especial" })
    }

    @Test
    fun `database write failure shows fallback message and keeps draft`() {
        semear("prato")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Filé de frango com fritas") }

        clicar("Filé de frango com fritas")
        esperar("MontarItem abriu") { texts().contains("O que o robô pergunta") }

        clicar("Filé de frango com fritas")
        digitar("Nome", "Filé com fritas da casa")
        clicar("Pronto")
        esperar("rascunho atualizado") { texts().contains("Filé com fritas da casa") }

        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER falha_restaurante BEFORE UPDATE ON restaurante BEGIN SELECT RAISE(ABORT, 'erro de teste'); END",
        )
        try {
            clicar("Salvar")
            esperar("aviso de falha do banco apareceu") { texts().contains("Não consegui guardar. Tente de novo.") }
            mostra("Filé com fritas da casa", "Salvar")
        } finally {
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER falha_restaurante")
        }
    }

    @Test
    fun `corrupted cardapio shows message without any write button and writes nothing`() {
        runBlocking {
            db.restaurante().salvar(RestauranteEntity(cardapioJson = "{estragado"))
        }

        abrirFluxo()
        esperar("aviso de cardápio estragado abriu") { texts().contains("O cardápio não abriu") }

        mostra(
            "O cardápio não abriu",
            "Nada foi apagado. Restaure uma cópia de segurança, ou fale com quem instalou o aplicativo.",
        )
        assertEquals("nenhum botão que grave", emptyList<Any>(), tocaveis())
        assertEquals("{estragado", runBlocking { db.restaurante().casa()?.cardapioJson })
    }

    @Test
    fun `android back walks one screen at a time from pergunta to item to cardapio`() {
        semear("marmita")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Marmita") }

        clicar("Marmita")
        esperar("MontarItem abriu") { texts().contains("O que o robô pergunta") }

        clicar("Tamanho")
        esperar("MudarPergunta abriu") {
            val t = textosDaJanelaDoTopo()
            t.contains("Opções") && t.contains("Pronto")
        }

        // 1º voltar: pergunta -> item
        voltarAndroid()
        esperar("voltou para o item") {
            val t = textosDaJanelaDoTopo()
            t.contains("O que o robô pergunta") && !t.contains("Pronto")
        }

        // 2º voltar: item -> cardápio
        voltarAndroid()
        esperar("voltou para o cardápio") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && t.contains("Cardápio") && t.contains("+ Item")
        }
        naoMostra("O que o robô pergunta")
    }

    @Test
    fun `draft and open screen survive rotation and unreadable draft returns to cardapio with notice`() {
        semear("marmita")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Marmita") }

        clicar("Marmita")
        esperar("MontarItem abriu") { texts().contains("O que o robô pergunta") }

        clicar("Marmita")
        digitar("Nome", "Marmita da casa")
        clicar("Pronto")
        esperar("nome alterado no rascunho") { texts().contains("Marmita da casa") }

        girar()
        esperar("rascunho sobreviveu à rotação") { texts().contains("Marmita da casa") && texts().contains("O que o robô pergunta") }

        // Quando o rascunho salvo não abre ao restaurar, volta ao cardápio com o aviso.
        simularRascunhoEstragado = true
        girar()
        esperar("voltou ao cardápio com aviso de rascunho perdido") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && t.contains("Cardápio") && t.contains("Suas mudanças não foram guardadas.")
        }
    }

    @Test
    fun `testar conversa opens TestarRoboDialog directly with unsaved draft and writes nothing`() {
        semear("prato")
        runBlocking {
            val res = repo.mudar { atual, turnos ->
                atual.copy(
                    itens = atual.itens.map {
                        if (it.nome == "Filé de frango com fritas") it.copy(precoCents = 2_500L) else it
                    },
                ) to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, res)
            RoomStoreRepository(db).saveSettings(StoreSettings(storeName = "Sabor da Vila"))
        }

        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Filé de frango com fritas") }

        clicar("Filé de frango com fritas")
        esperar("MontarItem abriu") { texts().contains("Testar conversa") }

        // Edita só no rascunho, sem salvar.
        clicar("Filé de frango com fritas")
        esperar("diálogo de nome abriu") { texts().contains("Nome e descrição") }
        digitar("Nome", "Filé do teste")
        clicar("Pronto")
        esperar("rascunho atualizado na tela") { texts().contains("Filé do teste") }

        // Toque duplo abre um só diálogo, direto no modo casa e sem o aviso de exemplo antigo.
        val botaoTestar = clickableWithText("Testar conversa")
        val acao = botaoTestar.config[SemanticsActions.OnClick].action!!
        assertTrue("botão Testar conversa aceitou o toque", acao.invoke())
        acao.invoke()
        settle()

        esperar("TestarRoboDialog abriu direto com a casa") {
            val t = textosDaJanelaDoTopo()
            t.contains("Testar o robô") && t.contains("Sabor da Vila · teste")
        }
        assertEquals("só um diálogo de teste aberto em cima do item", 3, roots().size)
        val textosTopo = textosDaJanelaDoTopo()
        assertTrue(
            "aviso do cardápio da casa apareceu; textos: $textosTopo",
            textosTopo.any { it.startsWith("Conversa de teste com o seu cardápio. Nada aqui vira pedido de verdade.") && it.contains("Falta ligar a entrega ou a retirada em Ajustes") },
        )
        assertFalse("aviso antigo de exemplo não aparece", texts().contains("O teste ainda usa o cardápio de exemplo."))
        assertFalse("modelos de exemplo não aparecem no modo casa", textosTopo.contains("Marmita"))

        fun enviarNoTeste(mensagem: String) {
            val campo = roots().last().walk().first { it.config.contains(SemanticsActions.SetText) }
            check(campo.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(mensagem)))
            settle()
            clicar("Enviar")
        }

        enviarNoTeste("Oi")
        esperar("robô cumprimentou usando o nome da casa") {
            textosDaJanelaDoTopo().any { it.contains("Sabor da Vila") && it.contains("nome") }
        }
        enviarNoTeste("Bia")
        esperar("robô mostrou o item do rascunho") {
            textosDaJanelaDoTopo().any { it.contains("Filé do teste") && it.contains("R$ 25,00") }
        }

        clicar("Fechar")
        esperar("voltou para o rascunho no MontarItem") {
            val t = textosDaJanelaDoTopo()
            roots().size == 2 && t.contains("Filé do teste") && t.contains("Salvar")
        }
        assertTrue("rascunho não foi gravado no banco", prontoDoBanco().cardapio.itens.none { it.nome == "Filé do teste" })
        runBlocking {
            assertTrue("nenhum pedido gravado", db.orders().ordersBetween(0L, Long.MAX_VALUE).isEmpty())
            assertTrue("nenhum cliente gravado", db.dao().clients().first().isEmpty())
            assertTrue("nenhuma sessão gravada", db.dao().conversations().first().isEmpty())
        }
    }

    @Test
    fun `saving horarios replaces only changed cardapio shifts without touching other cardapio`() {
        val inicial = runBlocking {
            val res = repo.mudar { _, _ ->
                val cardapio = montar(setOf("marmita", "pizza"), ::gerarId)
                val marmitaId = cardapio.cardapios.first { it.nome == "Marmitas" }.id
                val pizzaId = cardapio.cardapios.first { it.nome == "Pizzas" }.id
                val turnos = (1..6).map { diaIso -> Turno(gerarId(), marmitaId, diaIso, 600, 660, 840) } +
                    (2..7).map { diaIso -> Turno(gerarId(), pizzaId, diaIso, 1080, 1110, 1380) }
                cardapio to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, res)
            repo.cardapio() as Guardado.Pronto
        }
        val marmitaId = inicial.cardapio.cardapios.first { it.nome == "Marmitas" }.id
        val pizzaId = inicial.cardapio.cardapios.first { it.nome == "Pizzas" }.id

        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Horários") }

        clicar("Horários")
        esperar("tela de horários abriu") { textosDaJanelaDoTopo().contains("Cada cardápio abre e fecha sozinho") }

        // Altera o horário de fim de Marmitas (14:00 -> 15:00).
        tocar(nodeWithDescription("Pedidos até, 14:00"), "Pedidos até 14:00")
        clicar("15")
        clicar(":00")
        clicar("Pronto")

        // Enquanto isso, outra tela altera os horários de Pizzas no banco.
        runBlocking {
            val externa = repo.mudar { atual, turnos ->
                val dePizza = listOf(Turno("p-externo", pizzaId, 5, 1080, 1110, 1440))
                atual to (turnos.filterNot { it.cardapioId == pizzaId } + dePizza)
            }
            assertEquals(ResultadoDaMudanca.Gravada, externa)
        }

        clicar("Salvar horários")
        esperar("voltou ao cardápio") {
            roots().size == 1 && textosDaJanelaDoTopo().contains("Cardápio")
        }

        val turnosDepois = prontoDoBanco().turnos
        val deMarmita = turnosDepois.filter { it.cardapioId == marmitaId }
        val dePizza = turnosDepois.filter { it.cardapioId == pizzaId }
        assertTrue("turnos de Marmitas salvos com 15h", deMarmita.isNotEmpty() && deMarmita.all { it.aceitaAte == 900 })
        assertEquals("turnos de Pizzas alterados por fora foram preservados", listOf("p-externo"), dePizza.map { it.id })
    }

    @Test
    fun `closing house with return day from horarios saves last closed day and shows notice`() {
        // Semeia marmitas de segunda a sábado em sexta 25/12: depois de amanhã é domingo (sem horário), então começa na segunda 28/12.
        semear("marmita")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Horários") }

        clicar("Horários")
        esperar("tela de horários abriu") { textosDaJanelaDoTopo().contains("Escolher o dia da volta") }

        clicar("Escolher o dia da volta")
        esperar("lista de volta abriu") { textosDaJanelaDoTopo().contains("Quando a casa volta?") }
        assertTrue(textosDaJanelaDoTopo().contains("segunda, 28/12"))
        assertFalse(textosDaJanelaDoTopo().contains("domingo, 27/12"))

        clicar("segunda, 28/12")
        esperar("gravou o último dia fechado") {
            runBlocking { db.restaurante().casa()?.fechadaPelaCasa } == "2026-12-27"
        }
        esperar("mostrou recado e cartão com data da volta") {
            val t = textosDaJanelaDoTopo()
            t.contains("Casa fechada. Volta segunda, 28/12.") && t.contains("Fechada, volta segunda, 28/12")
        }
    }

    // ---- Funções puras: comItemDe, mensagemDeRecusa e limite do Bundle ----------------------------------------------

    @Test
    fun `comItemDe replaces only target item stages and options without touching another item`() {
        val base = cardapioComDoisItens()
        val atual = base.copy(
            itens = base.itens.map { if (it.id == "it-2") it.copy(nome = "Bife da casa", precoCents = 3_500L) else it },
        )
        val rascunho = base.copy(
            itens = base.itens.map { if (it.id == "it-1") it.copy(nome = "Marmita executiva") else it },
            etapas = base.etapas.map { if (it.id == "et-1") it.copy(nome = "mistura do dia") else it },
            opcoes = base.opcoes.map { if (it.id == "op-1") it.copy(precoCents = 2_400L) else it },
        )

        val resultado = atual.comItemDe(rascunho, "it-1")

        assertEquals("Marmita executiva", resultado.itens.first { it.id == "it-1" }.nome)
        assertEquals("Bife da casa", resultado.itens.first { it.id == "it-2" }.nome)
        assertEquals(3_500L, resultado.itens.first { it.id == "it-2" }.precoCents)
        assertEquals("mistura do dia", resultado.etapas.first { it.id == "et-1" }.nome)
        assertEquals(2_400L, resultado.opcoes.first { it.id == "op-1" }.precoCents)
        assertEquals(emptyList<Problema>(), conferir(resultado))
    }

    @Test
    fun `renaming an option and creating another with the old name saves both`() {
        val base = montar(setOf("hamburguer"), ::gerarId)
        val op = base.opcoes.first { o -> base.lista.first { it.id == o.opcaoDaCasaId }.nome == "Bacon" }
        val etapa = base.etapas.first { it.id == op.etapaId }
        // A opção precisa ser só deste item, senão o nome novo vira uma cópia.
        val so = base.copy(opcoes = base.opcoes.filterNot { it.opcaoDaCasaId == op.opcaoDaCasaId && it.id != op.id })
        val rascunho = so.comNomeDaOpcao(op.id, "Bacon crocante", ::gerarId).comOpcao(etapa.id, "Bacon", ::gerarId)
        val salvo = so.comItemDe(rascunho, etapa.itemId)
        assertEquals(emptyList<Any>(), conferir(salvo).filter { it.defeito == Defeito.REFERENCIA_QUEBRADA })
        val nomes = salvo.opcoes.filter { it.etapaId == etapa.id }.map { o -> salvo.lista.first { it.id == o.opcaoDaCasaId }.nome }
        assertTrue(nomes.toString(), "Bacon" in nomes && "Bacon crocante" in nomes)
    }

    @Test
    fun `comItemDe keeps the 18 plus mark changed in the draft`() {
        val base = montar(setOf("hamburguer"), ::gerarId)
        val item = base.itens.first { i -> base.etapas.any { it.itemId == i.id && base.opcoes.any { o -> o.etapaId == it.id } } }
        val opcao = base.opcoes.first { o -> base.etapas.any { it.id == o.etapaId && it.itemId == item.id } }.opcaoDaCasaId
        val marcado = base.copy(lista = base.lista.map { if (it.id == opcao) it.copy(alcool = true) else it })
        assertTrue(base.comItemDe(marcado, item.id).lista.first { it.id == opcao }.alcool)
        assertTrue("desmarcar também vale", !marcado.comItemDe(base, item.id).lista.first { it.id == opcao }.alcool)
        val soQuarta = base.copy(lista = base.lista.map { if (it.id == opcao) it.copy(dias = com.barberflow.app.cardapio.Dias(setOf(3))) else it })
        assertEquals("os dias da mistura também", setOf(3), base.comItemDe(soQuarta, item.id).lista.first { it.id == opcao }.dias.iso)
        val dia = LocalDate.of(2026, 12, 24)
        assertEquals("só hoje é o dia do toque", Acabou(sexta), noDiaDeAgora(Acabou(dia), sextaMeioDia, fuso)); assertEquals(Acabou(null), noDiaDeAgora(Acabou(null), sextaMeioDia, fuso))
    }

    @Test
    fun `comItemDe adds new house options from draft and never deletes unused house options`() {
        val base = cardapioComDoisItens()
        var n = 0
        val rascunho = base
            .semOpcao("op-2")
            .comOpcao("et-1", "Costela") { "novo-${++n}" }

        val resultado = base.comItemDe(rascunho, "it-1")

        assertTrue("nova opção da casa entrou", resultado.lista.any { it.nome == "Costela" })
        assertTrue("opção removida da etapa continua na lista da casa", resultado.lista.any { it.id == "casa-feijao" })
        assertFalse("opção removida da etapa saiu da etapa", resultado.opcoes.any { it.id == "op-2" })
        assertEquals(emptyList<Problema>(), conferir(resultado))
    }

    @Test
    fun `comItemDe restores house option deleted externally when item still uses it`() {
        val base = cardapioComDoisItens()
        // Outra tela apagou "casa-arroz" da lista da casa enquanto o rascunho editava it-1 (que ainda usa casa-arroz).
        val atual = base.semOpcaoDaCasa("casa-arroz")
        val rascunho = base.copy(
            itens = base.itens.map { if (it.id == "it-1") it.copy(nome = "Marmita especial") else it },
        )

        val resultado = atual.comItemDe(rascunho, "it-1")

        assertTrue("opção apagada por fora voltou porque o item a usa", resultado.lista.any { it.id == "casa-arroz" })
        assertTrue(resultado.opcoes.any { it.etapaId == "et-1" && it.opcaoDaCasaId == "casa-arroz" })
        assertEquals(emptyList<Problema>(), conferir(resultado))
    }

    @Test
    fun `comItemDe reuses house option from atual when both sides created same name`() {
        val base = cardapioComDoisItens()
        val atual = base.copy(
            lista = base.lista + OpcaoDaCasa(id = "casa-atual-bacon", nome = "Bacon"),
            itens = base.itens + base.itens.first().copy(id = "it-xis", nome = "Xis"),
            etapas = base.etapas + base.etapas.first { it.id == "et-1" }.copy(id = "et-xis", itemId = "it-xis"),
            opcoes = base.opcoes + OpcaoDaEtapa(id = "op-xis", etapaId = "et-xis", opcaoDaCasaId = "casa-atual-bacon", precoCents = 400L),
        )
        val rascunho = base.copy(
            lista = base.lista + OpcaoDaCasa(id = "casa-rascunho-bacon", nome = "  bacon "),
            opcoes = base.opcoes + OpcaoDaEtapa(
                id = "op-bacon",
                etapaId = "et-1",
                opcaoDaCasaId = "casa-rascunho-bacon",
                precoCents = 400L,
                ordem = 5,
            ),
        )

        val resultado = atual.comItemDe(rascunho, "it-1")

        assertEquals(1, resultado.lista.count { it.nome.trim().equals("bacon", ignoreCase = true) })
        assertEquals("casa-atual-bacon", resultado.opcoes.first { it.id == "op-bacon" }.opcaoDaCasaId)
        assertEquals(emptyList<Problema>(), conferir(resultado))
    }

    /** Apagar "Salada" e escrever de novo é começar limpo, também no que vai para o banco. */
    @Test
    fun `comItemDe does not bring back the option the house erased`() {
        var n = 0
        val base = cardapioComDoisItens().comOpcao("et-1", "Salada") { "a-${++n}" }.let { c ->
            c.copy(lista = c.lista.map { if (it.nome == "Salada") it.copy(acabou = Acabou(null), alcool = true) else it }, opcoes = c.opcoes.map { it.copy(precoCents = it.precoCents ?: 0L) })
        }
        val velha = base.opcoes.last()
        val rascunho = base.semOpcao(velha.id).comOpcao("et-1", "Salada") { "b-${++n}" }
        for (atual in listOf(base, base.semOpcao(velha.id))) {
            val salvo = atual.comItemDe(rascunho, "it-1"); val op = salvo.opcoes.single { it.id == rascunho.opcoes.last().id }
            val daCasa = salvo.lista.first { it.id == op.opcaoDaCasaId }
            assertEquals("Salada", daCasa.nome); assertNull(daCasa.acabou); assertFalse(daCasa.alcool)
        }
    }

    @Test
    fun `comItemDe preserves external acabou on existing house option`() {
        val base = cardapioComDoisItens()
        val atual = base.copy(
            lista = base.lista.map { if (it.id == "casa-feijao") it.copy(acabou = Acabou(sexta)) else it },
        )
        val rascunho = base.copy(
            itens = base.itens.map { if (it.id == "it-1") it.copy(nome = "Marmita nova") else it },
        )

        val resultado = atual.comItemDe(rascunho, "it-1")

        assertEquals(Acabou(sexta), resultado.lista.first { it.id == "casa-feijao" }.acabou)
    }

    @Test
    fun `comItemDe also saves new items created by copying in the draft`() {
        val base = cardapioComDoisItens()
        var n = 0
        val rascunho = base
            .comOpcao("et-1", "Farofa") { "novo-${++n}" }
            .comCopiaDoItem("it-1", "Marmita 2") { "copia-${++n}" }
        val atual = base.copy(
            itens = base.itens.map { if (it.id == "it-2") it.copy(precoCents = 4_100L) else it },
        )

        val resultado = atual.comItemDe(rascunho, "it-1")

        val copia = resultado.itens.firstOrNull { it.nome == "Marmita 2" }
        assertNotNull("item copiado no rascunho foi salvo", copia)
        assertEquals(1, resultado.etapas.count { it.itemId == copia!!.id })
        assertEquals(4_100L, resultado.itens.first { it.id == "it-2" }.precoCents)
        assertTrue(resultado.lista.any { it.nome == "Farofa" })
        assertEquals(emptyList<Problema>(), conferir(resultado))
    }

    @Test
    fun `comItemDe adds brand new item absent from atual`() {
        val base = cardapioComDoisItens()
        val itemNovo = Item(id = "it-novo", categoriaId = "cat-1", nome = "Lasanha", precoCents = 2_900L, ordem = 2)
        val rascunho = base.copy(itens = base.itens + itemNovo)

        val resultado = base.comItemDe(rascunho, "it-novo")

        assertEquals(3, resultado.itens.size)
        assertEquals("Lasanha", resultado.itens.last().nome)
        assertEquals(emptyList<Problema>(), conferir(resultado))
    }

    @Test
    fun `mensagemDeRecusa covers problem, shift and empty fallback`() {
        val porProblema = ResultadoDaMudanca.Recusada(
            problemas = listOf(Problema(Defeito.SEM_PRINCIPAL, "")),
            turnos = listOf("t1"),
        )
        assertEquals("Ligue pelo menos um cardápio principal com horário.", mensagemDeRecusa(porProblema))

        val porTurno = ResultadoDaMudanca.Recusada(
            problemas = emptyList(),
            turnos = listOf("t1"),
        )
        assertEquals("Não consegui guardar. Confira os horários.", mensagemDeRecusa(porTurno))

        val vazia = ResultadoDaMudanca.Recusada(emptyList(), emptyList())
        assertEquals("Não consegui guardar. Confira os preços.", mensagemDeRecusa(vazia))
    }

    @Test
    fun `a very large menu draft still fits when the phone rotates`() {
        val pequeno = cardapioComDoisItens()
        val jsonPequeno = codificarRascunhoParaBundle(pequeno)
        assertNotNull(jsonPequeno)
        assertEquals(pequeno, CardapioCodec.decode(jsonDoRascunhoSalvo(jsonPequeno!!))?.first)
        assertNull("nem comprimido cabe", codificarRascunhoParaBundle(pequeno, limite = 50))
        assertNull("texto estragado não derruba a tela", jsonDoRascunhoSalvo("gz:isto não é um rascunho"))

        val grande = pequeno.copy(
            itens = List(1_500) { i ->
                Item(
                    id = UUID.randomUUID().toString(),
                    categoriaId = "cat-1",
                    nome = "Item número $i com nome comprido para encher o rascunho",
                    descricao = "Descrição longa do item $i para ultrapassar o limite de duzentos mil caracteres no Bundle do Android.",
                    precoCents = 2_000L,
                    ordem = i,
                )
            },
        )
        assertTrue(CardapioCodec.encode(grande, emptyList()).length > LIMITE_RASCUNHO_SALVO)
        val salvo = codificarRascunhoParaBundle(grande)
        assertNotNull("1.500 itens cabem comprimidos", salvo)
        assertEquals(grande, CardapioCodec.decode(jsonDoRascunhoSalvo(salvo!!))?.first)
    }

    private fun cardapioComDoisItens(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("c-1", "Marmitas")),
        categorias = listOf(Categoria("cat-1", "c-1", "Marmitas")),
        itens = listOf(
            Item("it-1", "cat-1", "Marmita", ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = 2_000L, ordem = 0),
            Item("it-2", "cat-1", "Bife", ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = 3_000L, ordem = 1),
        ),
        etapas = listOf(
            Etapa("et-1", "it-1", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 2), ordem = 0),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-1", "et-1", "casa-arroz", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-2", "et-1", "casa-feijao", precoCents = 0L, ordem = 1),
        ),
        lista = listOf(
            OpcaoDaCasa("casa-arroz", "Arroz"),
            OpcaoDaCasa("casa-feijao", "Feijão"),
        ),
    )
}
