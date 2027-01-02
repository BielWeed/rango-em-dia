package com.barberflow.app.restaurante.ui

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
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
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Defeito
import com.barberflow.app.cardapio.Dias
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.Problema
import com.barberflow.app.cardapio.Quadro
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoDeProduto
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.comCopiaDoItem
import com.barberflow.app.cardapio.comNomeDaOpcao
import com.barberflow.app.cardapio.comOpcao
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.cardapio.montar
import com.barberflow.app.cardapio.novoDoQuadro
import com.barberflow.app.cardapio.novoProduto
import com.barberflow.app.cardapio.semCardapio
import com.barberflow.app.cardapio.semItem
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
    private var relogio: Instant = sextaMeioDia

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
                agora = { relogio },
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

    private fun noDoTopoPorDescricao(descricao: String): SemanticsNode =
        roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == descricao }
        } ?: error("nenhum nó '$descricao'; descrições: ${descriptions()}")

    private fun voltarAndroid() {
        val dialogo = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing } as? ComponentDialog
        if (dialogo != null) {
            dialogo.onBackPressedDispatcher.onBackPressed()
        } else {
            activity.onBackPressedDispatcher.onBackPressed()
        }
        settle()
    }

    private fun camposNoTopoPorRotulo(rotulo: String): List<SemanticsNode> =
        roots().last().walk()
            .filter { no ->
                no.config.contains(SemanticsActions.SetText) &&
                    no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
            }
            .sortedWith(compareBy<SemanticsNode> { it.boundsInRoot.top }.thenBy { it.boundsInRoot.left })
            .toList()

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

    private fun digitarNoIndice(rotulo: String, valor: String, indice: Int) {
        val campos = camposNoTopoPorRotulo(rotulo)
        assertTrue("esperava ao menos ${indice + 1} campos '$rotulo'; achou ${campos.size}", campos.size > indice)
        check(campos[indice].config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo '$rotulo'[$indice] recusou o texto '$valor'"
        }
        settle()
    }

    private fun valorDoCampoNoTopo(rotulo: String): String =
        camposNoTopoPorRotulo(rotulo).first().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun rolarAteNoTopo(texto: String) {
        var tentativas = 0
        while (texto !in textosDaJanelaDoTopo() && tentativas++ < 15) {
            val lista = roots().last().walk().firstOrNull {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            } ?: break
            lista.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 350f)
            settle()
        }
    }

    private fun preencherPrecos(c: CardapioDaCasa, precoItem: Long = 2_500L): CardapioDaCasa {
        val etapasPorId = c.etapas.associateBy { it.id }
        val itensPorId = c.itens.associateBy { it.id }
        val tamanhosPorItem = c.etapas.filter { it.tipo == TipoEtapa.TAMANHO }
            .associate { e -> e.itemId to c.opcoes.filter { it.etapaId == e.id }.map { it.id } }
        return c.copy(
            itens = c.itens.map { item ->
                if (item.ondeFicaOPreco == OndeFicaOPreco.ITEM && item.precoCents == null) item.copy(precoCents = precoItem) else item
            },
            opcoes = c.opcoes.map { op ->
                val etapa = etapasPorId[op.etapaId]
                val item = etapa?.let { itensPorId[it.itemId] }
                when {
                    etapa?.tipo == TipoEtapa.TAMANHO && item?.ondeFicaOPreco == OndeFicaOPreco.TAMANHO && op.precoCents == null ->
                        op.copy(precoCents = 1_800L + op.ordem * 400L)
                    etapa?.tipo == TipoEtapa.SABORES && item?.ondeFicaOPreco == OndeFicaOPreco.SABORES && op.precoPorTamanho.isEmpty() -> {
                        val tams = tamanhosPorItem[item.id].orEmpty()
                        op.copy(precoPorTamanho = tams.withIndex().associate { (i, id) -> id to (3_000L + i * 2_000L) })
                    }
                    else -> op
                }
            },
        )
    }

    private fun semear(vararg modelos: String, comTurnos: Boolean = true, comPrecos: Boolean = false): Guardado.Pronto = runBlocking {
        val res = repo.mudar { _, _ ->
            val bruto = montar(modelos.toSet(), ::gerarId)
            val cardapio = if (comPrecos) preencherPrecos(bruto) else bruto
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

    /** O dono, 29/12/2026: o topo sumia quando a lista descia. A seta e o título ficam parados nas telas do cardápio. */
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

        esperar("abre") { "+ Novo cardápio" in texts() }
        clicar("+ Novo cardápio"); parado("O que mais sua casa vende?"); voltarAndroid()
        entra("Mudar horário"); esperar("abriu") { "Cada cardápio abre e fecha sozinho" in texts() }; parado("Horários"); voltarAndroid()
        clicar("+ Cadastrar comida ou bebida"); parado("O que vai cadastrar?"); voltarAndroid()
        entra("Marmita"); parado("Editar marmita"); rola(-100_000f)
        entra("Perguntas ao cliente"); esperar("abriu") { "O que o robô pergunta" in texts() }; parado("Marmita"); rola(-100_000f)
        clicar("Tamanho"); esperar("abriu") { "Pronto" in textosDaJanelaDoTopo() }; parado("Tamanho")
    }

    /** Deitado e com a letra no máximo, os dois botões empilhados mais o topo parado quase tiravam a lista do item da tela. */
    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun comOCelularDeitadoELetraGrandeAListaDoItemContinuaNaTela() {
        semear("marmita")
        abrirFluxo(letra = 2f)
        fun lista() = roots().last().walk().first { it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
        esperar("achou Marmita") {
            if ("Marmita" in textosDaJanelaDoTopo()) true else { lista().config[SemanticsActions.ScrollBy].action!!.invoke(0f, 150f); settle(); false }
        }
        clicar("Marmita"); esperar("abriu editar") { "Editar marmita" in textosDaJanelaDoTopo() }
        esperar("achou Perguntas ao cliente") {
            if ("Perguntas ao cliente" in textosDaJanelaDoTopo()) true else { lista().config[SemanticsActions.ScrollBy].action!!.invoke(0f, 150f); settle(); false }
        }
        clicar("Perguntas ao cliente"); esperar("abriu o item") { "O que o robô pergunta" in texts() }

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

    /** Às 2h de sábado o dia da casa ainda é sexta, e tudo volta às 6h do próprio sábado: "amanhã" faria a casa contar com o domingo. */
    @Test
    fun deMadrugadaOsAvisosDizemQueVoltaHoje() {
        relogio = LocalDateTime.parse("2026-12-26T02:00:00").atZone(fuso).toInstant()
        semear("marmita")
        abrirFluxo()
        esperar("cardápio carregou") { "Hoje não vou vender" in texts() }

        clicar("Hoje não vou vender")
        esperar("diálogo abriu") { "Não vender Marmitas hoje?" in textosDaJanelaDoTopo() }
        assertTrue(textosDaJanelaDoTopo().toString(), "O robô para de oferecer Marmitas. Hoje às 6h volta sozinho." in textosDaJanelaDoTopo())
        clicar("Cancelar")
        esperar("diálogo fechou") { "Não vender Marmitas hoje?" !in texts() }

        tocar(nodeWithDescription("O que acabou? Marmita"), "O que acabou? Marmita")
        esperar("abriu o que acabou") { "O que acabou hoje?" in textosDaJanelaDoTopo() }
        assertTrue(textosDaJanelaDoTopo().toString(), "Hoje às 6h tudo volta a vender sozinho." in textosDaJanelaDoTopo())
    }

    /** Desligou o refrigerante em Bebidas ou no Combo, e o mesmo nome no outro lugar é perguntado. */
    @Test
    @Config(qualifiers = "w360dp-h4000dp-xhdpi")
    fun oMesmoProdutoEmOutroLugarEhPerguntadoNaListaENoOQueAcabou() {
        semear("hamburguer", "bebidas")
        runBlocking { repo.mudar { atual, turnos -> novoProduto(atual, atual.cardapios.first { it.nome == "Lanches" }.id, TipoDeProduto.COMBO, ::gerarId).first to turnos } }
        fun item() = prontoDoBanco().cardapio.itens.first { it.nome == "Refrigerante lata" }.acabou
        fun opcao() = prontoDoBanco().cardapio.lista.first { it.nome == "Refrigerante lata" }.acabou
        abrirFluxo()
        esperar("abre") { texts().any { "Bebidas" in it } }
        clicar("Bebidas"); settle()
        tocar(nodeWithDescription("Acabou Refrigerante lata"), "Acabou Refrigerante lata"); clicar("Só hoje, volta às 6h")
        esperar("pergunta do combo") { "Refrigerante lata acabou em Combo também?" in texts() }
        assertEquals("só pergunta", null, opcao())
        clicar("Sim, desligar lá também"); esperar("os dois") { item() != null && opcao() == item() }
        esperar("fechou") { texts().none { "também?" in it } && "Voltou Refrigerante lata" in descriptions() }
        tocar(nodeWithDescription("Voltou Refrigerante lata"), "Voltou Refrigerante lata")
        esperar("pergunta da volta") { "Refrigerante lata voltou em Combo também?" in texts() }
        clicar("Não, só aqui"); settle(); assertEquals(null, item()); assertTrue(opcao() != null)

        // Agora pelo caminho de "O que acabou?" dentro do Combo (substituiu "O que tem hoje").
        clicar("Lanches"); settle()
        tocar(nodeWithDescription("O que acabou? Combo"), "O que acabou? Combo")
        esperar("abriu o que acabou do combo") { "O que acabou hoje?" in textosDaJanelaDoTopo() }
        tocar(noDoTopoPorDescricao("Voltou Refrigerante lata"), "Voltou Refrigerante lata")
        esperar("opção religada na tela") { opcao() == null && "Acabou Refrigerante lata" in descriptions() }

        tocar(noDoTopoPorDescricao("Acabou Refrigerante lata"), "Acabou Refrigerante lata")
        clicar("Só hoje, volta às 6h")
        esperar("pergunta de Bebidas abriu") { "Refrigerante lata acabou em Bebidas também?" in textosDaJanelaDoTopo() }
        assertNull("só pergunta", item())
        clicar("Sim, desligar lá também")
        esperar("os dois acabaram") { opcao() != null && item() == opcao() }
        esperar("diálogo fechou") { textosDaJanelaDoTopo().none { "também?" in it } && "Voltou Refrigerante lata" in descriptions() }

        tocar(noDoTopoPorDescricao("Voltou Refrigerante lata"), "Voltou Refrigerante lata")
        esperar("pergunta da volta em Bebidas") { "Refrigerante lata voltou em Bebidas também?" in textosDaJanelaDoTopo() }
        clicar("Sim, ligar lá também")
        esperar("os dois voltaram") { opcao() == null && item() == null }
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
    fun primeiraVezEscolheMarmitaEPizzaEAbreCardapioComOsDois() {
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
    fun marcarAcabouNoProdutoSalvaEPreservaMudancaExternaConcorrente() {
        semear("prato")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Filé de frango com fritas") }

        // Abre a pergunta "Acabou?" e, enquanto ela está aberta, outra escrita altera outro item e o preço deste.
        tocar(nodeWithDescription("Acabou Filé de frango com fritas"), "Acabou Filé de frango com fritas")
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
    fun salvarNoEditarNaoDesfazMudancaExternaENemDevolveItemApagadoPorFora() {
        val inicial = semear("prato", comPrecos = true)
        val bifeId = inicial.cardapio.itens.first { it.nome.startsWith("Bife acebolado") }.id
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Filé de frango com fritas") }

        clicar("Filé de frango com fritas")
        esperar("Editar abriu") { "Editar filé de frango com fritas" in textosDaJanelaDoTopo() }

        // Edita o nome do primeiro item no rascunho.
        digitar("Nome", "Filé grelhado")
        esperar("rascunho atualizado na tela") { "Editar filé grelhado" in textosDaJanelaDoTopo() }

        // Por fora, um item é apagado e outro ganha nome e preço novos no banco.
        runBlocking {
            val externa = repo.mudar { atual, turnos ->
                val semBife = atual.semItem(bifeId)
                semBife.copy(
                    itens = semBife.itens.map { item ->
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
        assertTrue("item apagado por fora não volta", depois.itens.none { it.id == bifeId })
        val outro = depois.itens.first { it.nome == "Parmegiana suprema" }
        assertEquals(3_900L, outro.precoCents)
    }

    @Test
    fun salvarRecusadoMantemRascunhoNaTelaEMostraMensagemDoProblema() {
        val inicial = semear("prato", "marmita", comPrecos = true)
        val cardapioPratosId = inicial.cardapio.cardapios.first { it.nome == "Pratos" }.id

        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Pratos") }
        clicar("Pratos")
        esperar("mostrou os pratos") { texts().contains("Filé de frango com fritas") }

        clicar("Filé de frango com fritas")
        esperar("Editar abriu") { "Editar filé de frango com fritas" in textosDaJanelaDoTopo() }

        digitar("Nome", "Filé especial")
        esperar("rascunho com nome novo") { "Editar filé especial" in textosDaJanelaDoTopo() }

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
        mostra("Editar filé especial", "Salvar")
        assertTrue("nada foi gravado por cima", prontoDoBanco().cardapio.itens.none { it.nome == "Filé especial" })
    }

    @Test
    fun falhaAoGravarNoBancoMostraAvisoEMantemRascunho() {
        semear("prato", comPrecos = true)
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Filé de frango com fritas") }

        clicar("Filé de frango com fritas")
        esperar("Editar abriu") { "Editar filé de frango com fritas" in textosDaJanelaDoTopo() }

        digitar("Nome", "Filé com fritas da casa")
        esperar("rascunho atualizado") { "Editar filé com fritas da casa" in textosDaJanelaDoTopo() }

        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER falha_restaurante BEFORE UPDATE ON restaurante BEGIN SELECT RAISE(ABORT, 'erro de teste'); END",
        )
        try {
            clicar("Salvar")
            esperar("aviso de falha do banco apareceu") { texts().contains("Não consegui guardar. Tente de novo.") }
            mostra("Editar filé com fritas da casa", "Salvar")
        } finally {
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER falha_restaurante")
        }
    }

    @Test
    fun cardapioEstragadoMostraAvisoSemBotaoENaoGravaNada() {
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
    fun voltarDoAndroidCaminhaUmaTelaPorVezDePerguntaAteCardapio() {
        semear("marmita")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Marmita") }

        clicar("Marmita")
        esperar("Editar abriu") { "Editar marmita" in textosDaJanelaDoTopo() }

        rolarAteNoTopo("Perguntas ao cliente")
        clicar("Perguntas ao cliente")
        esperar("MontarItem abriu") { texts().contains("O que o robô pergunta") }

        clicar("Tamanho")
        esperar("MudarPergunta abriu") {
            val t = textosDaJanelaDoTopo()
            t.contains("Opções") && t.contains("Pronto")
        }

        // 1º voltar: pergunta -> MontarItem
        voltarAndroid()
        esperar("voltou para MontarItem") {
            val t = textosDaJanelaDoTopo()
            t.contains("O que o robô pergunta") && !t.contains("Pronto")
        }

        // 2º voltar: MontarItem -> Editar
        voltarAndroid()
        esperar("voltou para Editar") {
            val t = textosDaJanelaDoTopo()
            t.contains("Editar marmita") && !t.contains("O que o robô pergunta")
        }

        // 3º voltar: Editar -> cardápio
        voltarAndroid()
        esperar("voltou para o cardápio") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && t.contains("Cardápio") && t.contains("+ Cadastrar comida ou bebida")
        }
        naoMostra("Editar marmita")
    }

    @Test
    fun rascunhoETelaAbertaSobrevivemAoGirarERascunhoEstragadoVoltaAoCardapioComAviso() {
        semear("marmita")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Marmita") }

        clicar("Marmita")
        esperar("Editar abriu") { "Editar marmita" in textosDaJanelaDoTopo() }

        digitar("Nome", "Marmita da casa")
        esperar("nome alterado no rascunho") { "Editar marmita da casa" in textosDaJanelaDoTopo() }

        girar()
        esperar("rascunho sobreviveu à rotação") {
            val t = textosDaJanelaDoTopo()
            t.contains("Editar marmita da casa") && t.contains("Perguntas ao cliente")
        }
        assertEquals("Marmita da casa", valorDoCampoNoTopo("Nome"))

        // Quando o rascunho salvo não abre ao restaurar, volta ao cardápio com o aviso.
        simularRascunhoEstragado = true
        girar()
        esperar("voltou ao cardápio com aviso de rascunho perdido") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && t.contains("Cardápio") && t.contains("Suas mudanças não foram guardadas.")
        }
    }

    @Test
    fun testarConversaAbrePorPerguntasAoClienteComRascunhoSemGravarNada() {
        semear("prato", comPrecos = true)
        runBlocking {
            RoomStoreRepository(db).saveSettings(StoreSettings(storeName = "Sabor da Vila"))
        }

        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Filé de frango com fritas") }

        clicar("Filé de frango com fritas")
        esperar("Editar abriu") { "Editar filé de frango com fritas" in textosDaJanelaDoTopo() }

        // Edita só no rascunho, sem salvar, e abre a tela avançada por "Perguntas ao cliente".
        digitar("Nome", "Filé do teste")
        esperar("rascunho atualizado na tela") { "Editar filé do teste" in textosDaJanelaDoTopo() }

        rolarAteNoTopo("Perguntas ao cliente")
        clicar("Perguntas ao cliente")
        esperar("MontarItem abriu") { texts().contains("Testar conversa") }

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
    fun salvarHorariosTrocaApenasTurnosDoCardapioAlteradoSemMexerNoOutro() {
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
        esperar("cardápio carregou") { texts().contains("Mudar horário") }

        clicar("Mudar horário")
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
    fun fecharCasaComDiaDaVoltaPelosHorariosGravaUltimoDiaFechadoEMostraAviso() {
        // Semeia marmitas de segunda a sábado em sexta 25/12: depois de amanhã é domingo (sem horário), então começa na segunda 28/12.
        semear("marmita")
        abrirFluxo()
        esperar("cardápio carregou") { texts().contains("Mudar horário") }

        clicar("Mudar horário")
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

    // ---- Novos fluxos do cadastro simples ---------------------------------------------------------------------------

    @Test
    fun cadastrarPratoPassaPeloQuadroSalvaMostraConfirmacaoEAbreNoCardapio() {
        val antes = semear("prato").cardapio
        abrirFluxo()
        esperar("cardápio carregou") { "+ Cadastrar comida ou bebida" in texts() }

        clicar("+ Cadastrar comida ou bebida")
        esperar("quadros abriram") { "O que vai cadastrar?" in textosDaJanelaDoTopo() }
        voltarAndroid()
        esperar("voltar dos quadros não cria nada") { roots().size == 1 }
        assertEquals(antes, prontoDoBanco().cardapio)

        clicar("+ Cadastrar comida ou bebida")
        esperar("quadros abriram de novo") { "O que vai cadastrar?" in textosDaJanelaDoTopo() }
        clicar("Prato")
        esperar("cadastro de prato abriu") { "Cadastrar prato" in textosDaJanelaDoTopo() }
        assertEquals("nada gravado antes de Salvar", antes, prontoDoBanco().cardapio)

        digitar("Nome", "Estrogonofe de frango")
        digitar("Preço", "32,00")
        digitar("O que vem nele (se quiser)", "Arroz e batata palha")
        clicar("Salvar")

        esperar("tela de produto salvo abriu") {
            val t = textosDaJanelaDoTopo()
            "Estrogonofe de frango" in t && "já está no cardápio Pratos" in t && "Ver o cardápio" in t
        }
        assertTrue("resumo mostra preço e descrição", "R$ 32,00 · Arroz e batata palha" in textosDaJanelaDoTopo())

        val depois = prontoDoBanco().cardapio
        val item = depois.itens.firstOrNull { it.nome == "Estrogonofe de frango" }
        assertNotNull("item gravado no banco", item)
        assertEquals(3_200L, item!!.precoCents)
        assertEquals("Arroz e batata palha", item.descricao)
        assertEquals(emptyList<Problema>(), conferir(depois))

        clicar("Ver o cardápio")
        esperar("voltou para o cardápio com o prato") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && "Estrogonofe de frango" in t && "R$ 32,00" in t
        }
    }

    @Test
    fun cadastrarBebidaEmCasaSemBebidasCriaCardapioBebidasEAbreNele() {
        val antes = semear("marmita").cardapio
        assertTrue(antes.cardapios.none { it.nome == "Bebidas" })
        abrirFluxo()
        esperar("cardápio carregou") { "Marmitas" in texts() }

        clicar("+ Cadastrar comida ou bebida")
        esperar("quadros abriram") { "O que vai cadastrar?" in textosDaJanelaDoTopo() }
        rolarAteNoTopo("Bebida")
        clicar("Bebida")
        esperar("cadastro de bebida abriu") {
            val t = textosDaJanelaDoTopo()
            "Cadastrar bebida" in t && "Vai entrar no cardápio Bebidas" in t
        }
        assertTrue("cardápio Bebidas ainda não nasceu no banco", prontoDoBanco().cardapio.cardapios.none { it.nome == "Bebidas" })

        digitar("Nome", "Guaraná lata")
        digitar("Preço", "6,50")
        clicar("Salvar")

        esperar("tela de produto salvo abriu") {
            val t = textosDaJanelaDoTopo()
            "Guaraná lata" in t && "já está no cardápio Bebidas" in t
        }

        val depois = prontoDoBanco().cardapio
        val cardapioBebidas = depois.cardapios.firstOrNull { it.nome == "Bebidas" }
        assertNotNull("cardápio Bebidas nasceu no banco", cardapioBebidas)
        assertEquals(TipoCardapio.ACOMPANHANTE, cardapioBebidas!!.tipo)
        val bebida = depois.itens.firstOrNull { it.nome == "Guaraná lata" }
        assertNotNull(bebida)
        assertEquals(650L, bebida!!.precoCents)
        assertEquals(cardapioBebidas.id, depois.categorias.first { it.id == bebida.categoriaId }.cardapioId)
        assertEquals(emptyList<Problema>(), conferir(depois))

        clicar("Ver o cardápio")
        esperar("lista abriu no cardápio Bebidas com o item") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && "Guaraná lata" in t && "R$ 6,50" in t
        }
        assertEquals(true, clickableWithText("Bebidas").config.getOrNull(SemanticsProperties.Selected))
        assertEquals(false, clickableWithText("Marmitas").config.getOrNull(SemanticsProperties.Selected))
    }

    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun cadastrarMarmitaPelosQuatroPassosBloqueiaComPrecoFaltandoEDepoisSalva() {
        val antes = semear("prato").cardapio
        abrirFluxo()
        esperar("cardápio carregou") { "+ Cadastrar comida ou bebida" in texts() }

        clicar("+ Cadastrar comida ou bebida")
        esperar("quadros abriram") { "O que vai cadastrar?" in textosDaJanelaDoTopo() }
        clicar("Marmita")
        esperar("passo 1 abriu") { "Passo 1 de 4" in textosDaJanelaDoTopo() && "Tamanhos e preços" in textosDaJanelaDoTopo() }

        // Deixa o preço de M faltando: não avança e diz qual faltou.
        digitarNoIndice("Preço", "18,00", 0)
        digitarNoIndice("Preço", "26,00", 2)
        clicar("Continuar")

        assertTrue("continua no passo 1", "Passo 1 de 4" in textosDaJanelaDoTopo())
        assertTrue("avisa que falta M", "Falta o preço de M. Escreva ou toque em Tirar." in textosDaJanelaDoTopo())
        assertEquals("nada gravado no banco", antes, prontoDoBanco().cardapio)

        // Completa o preço de M e percorre os 4 passos até salvar.
        digitarNoIndice("Preço", "22,00", 1)
        clicar("Continuar")
        esperar("passo 2 abriu") { "Passo 2 de 4" in textosDaJanelaDoTopo() && "Quais carnes você tem?" in textosDaJanelaDoTopo() }

        clicar("Continuar")
        esperar("passo 3 abriu") { "Passo 3 de 4" in textosDaJanelaDoTopo() && "Quantas carnes o cliente escolhe?" in textosDaJanelaDoTopo() }

        clicar("Continuar")
        esperar("passo 4 abriu") {
            val t = textosDaJanelaDoTopo()
            "Passo 4 de 4" in t && "O que mais vem na marmita?" in t && "Salvar marmita" in t
        }
        assertEquals("nada gravado antes de Salvar marmita", antes, prontoDoBanco().cardapio)

        clicar("Salvar marmita")
        esperar("tela de produto salvo abriu") {
            val t = textosDaJanelaDoTopo()
            "Marmita" in t && "já está no cardápio Pratos" in t && "P 18 · M 22 · G 26" in t
        }

        val depois = prontoDoBanco().cardapio
        val marmita = depois.itens.firstOrNull { it.nome == "Marmita" }
        assertNotNull(marmita)
        val etTam = depois.etapas.single { it.itemId == marmita!!.id && it.tipo == TipoEtapa.TAMANHO }
        val precosTam = depois.opcoes.filter { it.etapaId == etTam.id }
            .associate { op -> depois.lista.first { it.id == op.opcaoDaCasaId }.nome to op.precoCents }
        assertEquals(mapOf("P" to 1_800L, "M" to 2_200L, "G" to 2_600L), precosTam)
        assertTrue(depois.etapas.any { it.itemId == marmita!!.id && it.vemTudo && !it.ativa })
        assertEquals(emptyList<Problema>(), conferir(depois))

        clicar("Ver o cardápio")
        esperar("voltou para a lista com a marmita") {
            roots().size == 1 && "Marmita" in textosDaJanelaDoTopo() && "P 18 · M 22 · G 26" in textosDaJanelaDoTopo()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h4000dp-xhdpi")
    fun editarTamanhosComTamanhoNovoDePizzaLevaAosSaboresENaoGravaAteTerPrecos() {
        val antes = semear("pizza", comPrecos = true).cardapio
        abrirFluxo()
        esperar("cardápio carregou") { "Pizza" in texts() }

        clicar("Pizza")
        esperar("Editar abriu") { "Editar pizza" in textosDaJanelaDoTopo() }

        clicar("Tamanhos")
        esperar("Tamanhos abriu") { "Tamanhos da pizza" in textosDaJanelaDoTopo() }

        clicar("+ Outro tamanho")
        val camposTamanho = camposNoTopoPorRotulo("Tamanho")
        assertEquals(3, camposTamanho.size)
        digitarNoIndice("Tamanho", "Família", 2)
        clicar("Salvar")

        esperar("levou aos sabores com aviso do tamanho novo") {
            val t = textosDaJanelaDoTopo()
            "Sabores e preços" in t && "Falta o preço dos sabores no tamanho novo." in t
        }
        assertEquals("nada gravado no banco antes dos preços", antes, prontoDoBanco().cardapio)

        // Sem preencher os preços no tamanho novo, tocar em Salvar não grava.
        clicar("Salvar")
        assertTrue(
            "acusa preço faltando no tamanho novo",
            "Falta o preço de Calabresa (Família). Escreva ou toque em Tirar." in textosDaJanelaDoTopo(),
        )
        assertEquals("ainda nada gravado sem os preços", antes, prontoDoBanco().cardapio)

        val camposFamilia = camposNoTopoPorRotulo("Família")
        assertEquals(5, camposFamilia.size)
        repeat(camposFamilia.size) { i -> digitarNoIndice("Família", "68,00", i) }
        clicar("Salvar")

        esperar("gravou e voltou para Editar") { "Editar pizza" in textosDaJanelaDoTopo() }
        val depois = prontoDoBanco().cardapio
        val opFamilia = depois.opcoes.firstOrNull { op ->
            depois.lista.firstOrNull { it.id == op.opcaoDaCasaId }?.nome == "Família"
        }
        assertNotNull("tamanho Família foi gravado", opFamilia)
        val etapaSab = depois.etapas.single { it.tipo == TipoEtapa.SABORES }
        val sabores = depois.opcoes.filter { it.etapaId == etapaSab.id && it.ativa }
        assertEquals(5, sabores.size)
        assertTrue("todos os sabores ganharam o preço de Família", sabores.all { it.precoPorTamanho[opFamilia!!.id] == 6_800L })
        assertEquals(emptyList<Problema>(), conferir(depois))
    }

    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun editarMudaNomeAbrePassoMudaEVoltaSemSalvarMantendoNomeEDesfazendoPasso() {
        semear("marmita", comPrecos = true)
        abrirFluxo()
        esperar("cardápio carregou") { "Marmita" in texts() }

        clicar("Marmita")
        esperar("Editar abriu") { "Editar marmita" in textosDaJanelaDoTopo() }

        digitar("Nome", "Marmita executiva")
        esperar("nome mudou em Editar") { "Editar marmita executiva" in textosDaJanelaDoTopo() }

        // 1. Passo com texto local (Carnes): altera, volta sem salvar -> nome continua, carnes voltam como eram.
        clicar("Carnes")
        esperar("Carnes abriu") { "Quais carnes você tem?" in textosDaJanelaDoTopo() }
        digitarNoIndice("Carne", "Frango assado", 0)
        voltarAndroid()
        esperar("perguntou sair sem salvar") { "Sair sem salvar?" in textosDaJanelaDoTopo() }
        clicar("Sair")

        esperar("voltou para Editar com nome mantido") { "Editar marmita executiva" in textosDaJanelaDoTopo() }
        assertEquals("Marmita executiva", valorDoCampoNoTopo("Nome"))
        assertTrue("Carnes voltou como era", "Frango grelhado, Carne de panela, Bife acebolado" in textosDaJanelaDoTopo())

        // 2. Passo que atualiza o rascunho na hora (Quantas carnes): altera, volta sem salvar -> desfaz só o passo.
        clicar("Quantas carnes")
        esperar("Quantas carnes abriu") { "Quantas carnes o cliente escolhe?" in textosDaJanelaDoTopo() }
        tocar(noDoTopoPorDescricao("Aumentar P"), "Aumentar P")
        voltarAndroid()
        esperar("perguntou sair sem salvar") { "Sair sem salvar?" in textosDaJanelaDoTopo() }
        clicar("Sair")

        esperar("voltou para Editar com nome mantido e passo desfeito") {
            val t = textosDaJanelaDoTopo()
            "Editar marmita executiva" in t && "P: até 1 · M: até 1 · G: até 2" in t
        }
        assertEquals("Marmita executiva", valorDoCampoNoTopo("Nome"))

        clicar("Salvar")
        esperar("salvou só o nome") { roots().size == 1 && "Marmita executiva" in textosDaJanelaDoTopo() }
        val depois = prontoDoBanco().cardapio
        val marmita = depois.itens.single()
        assertEquals("Marmita executiva", marmita.nome)
        assertTrue("carne não mudou", depois.lista.any { it.nome == "Frango grelhado" } && depois.lista.none { it.nome == "Frango assado" })
        val etTam = depois.etapas.single { it.tipo == TipoEtapa.TAMANHO }
        val opP = depois.opcoes.first { it.etapaId == etTam.id && depois.lista.first { l -> l.id == it.opcaoDaCasaId }.nome == "P" }
        val etMis = depois.etapas.single { it.nome == "mistura" }
        assertEquals("limite de P continuou 1", 1, (etMis.limitePorTamanho[opP.id] ?: etMis.limite).max)
    }

    @Test
    fun mudarPrecoGravaSoOPrecoEPreservaAcabouMudadoPorFora() {
        semear("prato", comPrecos = true)
        abrirFluxo()
        esperar("cardápio carregou") { "Filé de frango com fritas" in texts() }

        tocar(nodeWithDescription("Mudar preço de Filé de frango com fritas"), "Mudar preço")
        esperar("Mudar preço abriu") { "Preço do filé de frango com fritas" in textosDaJanelaDoTopo() }

        digitar("Preço", "29,50")

        // Enquanto a tela de preço está aberta, outra escrita marca o item como acabado e altera outro item.
        runBlocking {
            val externa = repo.mudar { atual, turnos ->
                atual.copy(
                    itens = atual.itens.map { item ->
                        when (item.nome) {
                            "Filé de frango com fritas" -> item.copy(acabou = Acabou(sexta))
                            "Parmegiana de frango" -> item.copy(nome = "Parmegiana da casa")
                            else -> item
                        }
                    },
                ) to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, externa)
        }

        clicar("Salvar")
        esperar("voltou para o cardápio") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && "Cardápio" in t && "Parmegiana da casa" in t
        }

        val depois = prontoDoBanco().cardapio
        val file = depois.itens.first { it.nome == "Filé de frango com fritas" }
        assertEquals("preço novo foi gravado", 2_950L, file.precoCents)
        assertEquals("acabou mudado por fora continuou", Acabou(sexta), file.acabou)
        assertTrue("outro item preservado", depois.itens.any { it.nome == "Parmegiana da casa" })
    }

    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun oQueAcabouGravaCarneSoHojeComODiaEVoltouLimpa() {
        semear("marmita", comPrecos = true)
        fun acabouOpcao(nome: String) = prontoDoBanco().cardapio.lista.first { it.nome == nome }.acabou
        abrirFluxo()
        esperar("cardápio carregou") { "Marmita" in texts() }

        tocar(nodeWithDescription("O que acabou? Marmita"), "O que acabou? Marmita")
        esperar("O que acabou abriu") { "O que acabou hoje?" in textosDaJanelaDoTopo() }

        tocar(noDoTopoPorDescricao("Acabou Frango grelhado"), "Acabou Frango grelhado")
        esperar("pergunta de acabou abriu") { "Acabou Frango grelhado?" in textosDaJanelaDoTopo() }
        clicar("Só hoje, volta às 6h")
        esperar("gravou carne com o dia") { acabouOpcao("Frango grelhado") == Acabou(sexta) }
        esperar("mostra Acabou hoje") { "Acabou hoje" in textosDaJanelaDoTopo() }

        tocar(noDoTopoPorDescricao("Voltou Frango grelhado"), "Voltou Frango grelhado")
        esperar("Voltou limpou no banco") { acabouOpcao("Frango grelhado") == null }
        esperar("sumiu Acabou hoje") { "Acabou hoje" !in textosDaJanelaDoTopo() }

        // "Até eu religar" também funciona e "Voltou" limpa.
        tocar(noDoTopoPorDescricao("Acabou Carne de panela"), "Acabou Carne de panela")
        clicar("Até eu religar")
        esperar("gravou até religar") { acabouOpcao("Carne de panela") == Acabou(null) }
        esperar("mostra até voltar") { "Acabou até você voltar" in textosDaJanelaDoTopo() }
        tocar(noDoTopoPorDescricao("Voltou Carne de panela"), "Voltou Carne de panela")
        esperar("Voltou limpou até religar") { acabouOpcao("Carne de panela") == null && "Acabou até você voltar" !in textosDaJanelaDoTopo() }

        // "Acabou a marmita toda" marca o item inteiro.
        clicar("Acabou a marmita toda")
        esperar("pergunta da marmita toda") { "Acabou Marmita?" in textosDaJanelaDoTopo() }
        clicar("Só hoje, volta às 6h")
        esperar("item inteiro marcado") {
            prontoDoBanco().cardapio.itens.single().acabou == Acabou(sexta) && "Marmita: Acabou hoje" in textosDaJanelaDoTopo()
        }

        clicar("Pronto")
        esperar("voltou para a lista") { roots().size == 1 && "Voltou" in textosDaJanelaDoTopo() }
    }

    @Test
    fun hojeNaoVouVenderPerguntaGravaFechadoDoDiaEVoltarAVenderLimpa() {
        semear("marmita")
        fun fechado() = prontoDoBanco().cardapio.cardapios.single().fechado
        abrirFluxo()
        esperar("cardápio carregou") { "Hoje não vou vender" in texts() }

        clicar("Hoje não vou vender")
        esperar("diálogo abriu") {
            val t = textosDaJanelaDoTopo()
            "Não vender Marmitas hoje?" in t && "O robô para de oferecer Marmitas. Amanhã volta sozinho." in t
        }
        assertNull("só pergunta, ainda não gravou", fechado())

        clicar("Cancelar")
        esperar("diálogo fechou sem gravar") { "Não vender Marmitas hoje?" !in texts() }
        assertNull(fechado())

        clicar("Hoje não vou vender")
        esperar("diálogo abriu de novo") { "Não vender Marmitas hoje?" in textosDaJanelaDoTopo() }
        clicar("Hoje não vou vender")
        esperar("gravou fechado do dia") { fechado() == Acabou(sexta) }
        esperar("mostra fechado e Voltar a vender") {
            val t = texts()
            "Fechado por você. Só hoje, volta às 6h" in t && "Voltar a vender" in t
        }

        clicar("Voltar a vender")
        esperar("limpou fechado no banco") { fechado() == null }
        esperar("voltou ao horário normal") {
            val t = texts()
            "Vende das 10h às 14h" in t && "Hoje não vou vender" in t
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun criarOutroParecidoComMudancaPendenteAvisaENaoCopiaESemMudancaCopiaESalvaOsDois() {
        val antes = semear("prato", comPrecos = true).cardapio
        abrirFluxo()
        esperar("cardápio carregou") { "Filé de frango com fritas" in texts() }

        // Com mudança pendente: avisa e não copia.
        clicar("Filé de frango com fritas")
        esperar("Editar abriu") { "Editar filé de frango com fritas" in textosDaJanelaDoTopo() }
        digitar("Nome", "Filé especial")
        clicar("Criar outro parecido")
        esperar("aviso de salvar antes apareceu") {
            "Salve este produto antes de criar outro parecido." in textosDaJanelaDoTopo()
        }
        assertTrue("continuou no mesmo item", "Editar filé especial" in textosDaJanelaDoTopo())
        assertEquals("nada copiado no banco", antes.itens.size, prontoDoBanco().cardapio.itens.size)

        // Sai sem salvar e reabre sem mudança: copia e salva os dois.
        voltarAndroid()
        esperar("perguntou sair sem salvar") { "Sair sem salvar?" in textosDaJanelaDoTopo() }
        clicar("Sair")
        esperar("voltou para o cardápio") { roots().size == 1 && "Filé de frango com fritas" in textosDaJanelaDoTopo() }

        clicar("Filé de frango com fritas")
        esperar("Editar abriu sem mudança") { "Editar filé de frango com fritas" in textosDaJanelaDoTopo() }
        clicar("Criar outro parecido")
        esperar("abriu a cópia com aviso") {
            val t = textosDaJanelaDoTopo()
            "Editar filé de frango com fritas 2" in t && "Este é o novo. Mude o que quiser e toque em Salvar." in t
        }

        digitar("Nome", "Filé de tilápia com fritas")
        clicar("Salvar")
        esperar("voltou para o cardápio com os dois") {
            val t = textosDaJanelaDoTopo()
            roots().size == 1 && "Filé de frango com fritas" in t && "Filé de tilápia com fritas" in t
        }

        val depois = prontoDoBanco().cardapio
        assertEquals(antes.itens.size + 1, depois.itens.size)
        assertTrue(depois.itens.any { it.nome == "Filé de frango com fritas" && it.precoCents == 2_500L })
        assertTrue(depois.itens.any { it.nome == "Filé de tilápia com fritas" && it.precoCents == 2_500L })
        assertEquals(emptyList<Problema>(), conferir(depois))
    }

    // ---- Funções puras: comItemDe, mensagemDeRecusa e limite do Bundle ----------------------------------------------

    @Test
    fun comItemDeComCardapiosNovosTrazCardapioNovoENaoDevolveCardapioApagadoPorFora() {
        val base = cardapioComDoisItens()
        var n = 0
        val (comBebida, itemBebidaId) = novoDoQuadro(base, "c-1", Quadro.BEBIDA) { "b-${++n}" }
        val rascunhoBebida = comBebida.copy(
            itens = comBebida.itens.map { if (it.id == itemBebidaId) it.copy(nome = "Água", precoCents = 400L) else it },
        )
        val bebCardapioId = (rascunhoBebida.cardapios.map { it.id } - base.cardapios.map { it.id }.toSet()).single()

        val comNovo = base.comItemDe(rascunhoBebida, itemBebidaId, cardapiosNovos = setOf(bebCardapioId))
        assertTrue(comNovo.cardapios.any { it.id == bebCardapioId && it.nome == "Bebidas" && it.tipo == TipoCardapio.ACOMPANHANTE })
        assertTrue(comNovo.itens.any { it.id == itemBebidaId && it.nome == "Água" && it.precoCents == 400L })
        assertEquals(base.itens.size + 1, comNovo.itens.size)
        assertEquals(emptyList<Problema>(), conferir(comNovo))

        // Cardápio apagado por fora e fora de cardapiosNovos não volta.
        val comDois = base.copy(
            cardapios = base.cardapios + Cardapio("c-2", "Pratos", ordem = 1),
            categorias = base.categorias + Categoria("cat-2", "c-2", "Pratos", ordem = 1),
            itens = base.itens + Item("it-prato", "cat-2", "Prato feito", precoCents = 2_400L, ordem = 0),
        )
        val atualSemC2 = comDois.semCardapio("c-2")
        val rascunhoPrato = comDois.copy(
            itens = comDois.itens.map { if (it.id == "it-prato") it.copy(nome = "Prato especial") else it },
        )

        val semVoltar = atualSemC2.comItemDe(rascunhoPrato, "it-prato", cardapiosNovos = setOf("outro-id"))
        assertTrue("cardápio apagado por fora não volta", semVoltar.cardapios.none { it.id == "c-2" })
        assertTrue("categoria do cardápio apagado não volta", semVoltar.categorias.none { it.id == "cat-2" })
        assertTrue("conferir acusa referência quebrada", conferir(semVoltar).any { it.defeito == Defeito.REFERENCIA_QUEBRADA })
    }

    @Test
    fun comItemDeSubstituiSoItemAlvoSemMexerEmOutroItem() {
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
    fun renomearOpcaoECriarOutraComNomeAntigoSalvaAsDuas() {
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
    fun comItemDeMantemMarca18MaisEDiasMudadosNoRascunhoENoDiaDeAgora() {
        val base = montar(setOf("hamburguer"), ::gerarId)
        val item = base.itens.first { i -> base.etapas.any { it.itemId == i.id && base.opcoes.any { o -> o.etapaId == it.id } } }
        val opcao = base.opcoes.first { o -> base.etapas.any { it.id == o.etapaId && it.itemId == item.id } }.opcaoDaCasaId
        val marcado = base.copy(lista = base.lista.map { if (it.id == opcao) it.copy(alcool = true) else it })
        assertTrue(base.comItemDe(marcado, item.id).lista.first { it.id == opcao }.alcool)
        assertTrue("desmarcar também vale", !marcado.comItemDe(base, item.id).lista.first { it.id == opcao }.alcool)
        val soQuarta = base.copy(lista = base.lista.map { if (it.id == opcao) it.copy(dias = Dias(setOf(3))) else it })
        assertEquals("os dias da mistura também", setOf(3), base.comItemDe(soQuarta, item.id).lista.first { it.id == opcao }.dias.iso)
        val dia = LocalDate.of(2026, 12, 24)
        assertEquals("só hoje é o dia do toque", Acabou(sexta), noDiaDeAgora(Acabou(dia), sextaMeioDia, fuso))
        assertEquals(Acabou(null), noDiaDeAgora(Acabou(null), sextaMeioDia, fuso))
    }

    @Test
    fun comItemDeAdicionaNovaOpcaoDaCasaENuncaApagaOpcaoNaoUsada() {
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
    fun comItemDeRestauraOpcaoDaCasaApagadaPorForaQuandoItemAindaUsa() {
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
    fun comItemDeReaproveitaOpcaoDaCasaDoAtualQuandoOsDoisLadosCriaramMesmoNome() {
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
    fun comItemDeNaoTrazDeVoltaOpcaoQueACasaApagou() {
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
    fun comItemDePreservaAcabouExternoEmOpcaoDaCasaExistente() {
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
    fun comItemDePreservaAcabouExternoDoProprioProduto() {
        val base = cardapioComDoisItens()
        val atual = base.copy(itens = base.itens.map { if (it.id == "it-1") it.copy(acabou = Acabou(sexta)) else it })
        val rascunho = base.copy(itens = base.itens.map { if (it.id == "it-1") it.copy(nome = "Marmita nova") else it })

        val salvo = atual.comItemDe(rascunho, "it-1").itens.first { it.id == "it-1" }

        assertEquals("Marmita nova", salvo.nome)
        assertEquals(Acabou(sexta), salvo.acabou)
    }

    @Test
    fun comItemDeTambemSalvaItensNovosCriadosPorCopiaNoRascunho() {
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
    fun comItemDeAdicionaItemNovoAusenteNoAtual() {
        val base = cardapioComDoisItens()
        val itemNovo = Item(id = "it-novo", categoriaId = "cat-1", nome = "Lasanha", precoCents = 2_900L, ordem = 2)
        val rascunho = base.copy(itens = base.itens + itemNovo)

        val resultado = base.comItemDe(rascunho, "it-novo")

        assertEquals(3, resultado.itens.size)
        assertEquals("Lasanha", resultado.itens.last().nome)
        assertEquals(emptyList<Problema>(), conferir(resultado))
    }

    @Test
    fun mensagemDeRecusaCobreProblemaTurnoEFallback() {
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
    fun rascunhoMuitoGrandeAindaCabeComprimidoAoGirar() {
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
                    descricao = "Descrição longa do item $i para ultrapassar o limite de cento e vinte mil caracteres no Bundle do Android.",
                    precoCents = 2_000L,
                    ordem = i,
                )
            },
        )
        assertEquals(120_000, LIMITE_RASCUNHO_SALVO)
        assertTrue(CardapioCodec.encode(grande, emptyList()).length > LIMITE_RASCUNHO_SALVO)
        val salvo = codificarRascunhoParaBundle(grande)
        assertNotNull("1.500 itens cabem comprimidos", salvo)
        assertTrue("rascunho comprimido respeita o limite de 120.000", salvo!!.length <= LIMITE_RASCUNHO_SALVO)
        assertEquals(grande, CardapioCodec.decode(jsonDoRascunhoSalvo(salvo))?.first)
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
