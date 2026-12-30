package com.barberflow.app.restaurante.ui

import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Dias
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1000dp-xhdpi")
class CardapioDaCasaTelaTest : ClientesHarness() {
    private val fuso: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val sexta: LocalDate = LocalDate.of(2026, 12, 25)
    private val sextaMeioDia: Instant = hora("2026-12-25T12:00:00")
    private val sextaQuatroDaTarde: Instant = hora("2026-12-25T16:00:00")
    private val sextaOitoDaNoite: Instant = hora("2026-12-25T20:00:00")
    private val sabadoDuasDaManha: Instant = hora("2026-12-26T02:00:00")

    private var cardapioAtual by mutableStateOf(cardapioDeExemplo())
    private var turnosAtuais by mutableStateOf(turnosDeExemplo())
    private var casaAtual by mutableStateOf(CasaAgora())
    private var agoraAtual by mutableStateOf(sextaMeioDia)
    private var ocupadoAtual by mutableStateOf(false)
    private var mostrarCardapioIdAtual by mutableStateOf<String?>(null)

    private var toquesInstalacao = 0
    private var toquesHorarios = 0
    private var toquesAdicionarCardapio = 0
    private var toquesMostrado = 0
    private val itensEditados = mutableListOf<String>()
    private val precosAbertos = mutableListOf<String>()
    private val oQueAcabouAbertos = mutableListOf<String>()
    private val novosItens = mutableListOf<String>()
    private val acabouItens = mutableListOf<Pair<String, Acabou?>>()
    private val acabouOpcoes = mutableListOf<Pair<String, Acabou?>>()
    private val acabouTambem = mutableListOf<Triple<Set<String>, Set<String>, Acabou?>>()
    private val venderHoje = mutableListOf<Pair<String, Boolean>>()
    private val nomesMudados = mutableListOf<Pair<String, String>>()
    private val tiposMudados = mutableListOf<Pair<String, TipoCardapio>>()
    private val cardapiosApagados = mutableListOf<String>()

    private fun hora(iso: String): Instant = LocalDateTime.parse(iso).atZone(fuso).toInstant()

    private fun abrir(
        cardapio: CardapioDaCasa = cardapioDeExemplo(),
        turnos: List<Turno> = turnosDeExemplo(),
        casa: CasaAgora = CasaAgora(),
        agora: Instant = sextaMeioDia,
        ocupado: Boolean = false,
        mostrarCardapioId: String? = null,
        escala: Float? = null,
    ) {
        cardapioAtual = cardapio
        turnosAtuais = turnos
        casaAtual = casa
        agoraAtual = agora
        ocupadoAtual = ocupado
        mostrarCardapioIdAtual = mostrarCardapioId
        toquesInstalacao = 0
        toquesHorarios = 0
        toquesAdicionarCardapio = 0
        toquesMostrado = 0
        itensEditados.clear()
        precosAbertos.clear()
        oQueAcabouAbertos.clear()
        novosItens.clear()
        acabouItens.clear()
        acabouOpcoes.clear()
        acabouTambem.clear()
        venderHoje.clear()
        nomesMudados.clear()
        tiposMudados.clear()
        cardapiosApagados.clear()
        mostrar(fontScale = escala) {
            CardapioDaCasaTela(
                cardapio = cardapioAtual,
                turnos = turnosAtuais,
                casa = casaAtual,
                agora = agoraAtual,
                fuso = fuso,
                ocupado = ocupadoAtual,
                onInstalacao = { toquesInstalacao++ },
                onHorarios = { toquesHorarios++ },
                onEditar = { itensEditados += it },
                onMudarPreco = { precosAbertos += it },
                onOQueAcabou = { oQueAcabouAbertos += it },
                onNovoItem = { novosItens += it },
                onAcabouItem = { id, acabou -> acabouItens += id to acabou },
                onAcabouOpcao = { id, acabou -> acabouOpcoes += id to acabou },
                onAdicionarCardapio = { toquesAdicionarCardapio++ },
                onMudarNome = { id, nome -> nomesMudados += id to nome },
                onApagarCardapio = { cardapiosApagados += it },
                onMudarTipo = { id, tipo -> tiposMudados += id to tipo },
                onAcabouTambem = { itens, opcoes, acabou -> acabouTambem += Triple(itens, opcoes, acabou) },
                onVenderHoje = { id, vende -> venderHoje += id to vende },
                mostrarCardapioId = mostrarCardapioIdAtual,
                onMostrado = {
                    toquesMostrado++
                    mostrarCardapioIdAtual = null
                },
            )
        }
    }

    private fun rolarAte(texto: String) {
        var tentativas = 0
        while (nodeWithTextOrNull(texto) == null && tentativas++ < 8) {
            rolarLista(400f)
        }
    }

    private fun digitar(rotulo: String, valor: String) {
        val campo = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.contains(SemanticsActions.SetText) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("nenhum campo '$rotulo'; textos: ${texts()}")
        check(campo.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo '$rotulo' recusou '$valor'"
        }
        settle()
    }

    @Test
    fun `mostra cabecalho, chips, horario, cartoes de produto e botao fixo`() {
        abrir()

        mostra(
            "3 CARDÁPIOS",
            "Cardápio",
            "Instalação",
            "Marmitas",
            "Pizzas",
            "Bebidas",
            "+ Novo cardápio",
            "Vende das 10h às 14h",
            "Mudar horário",
            "Hoje não vou vender",
            "Marmita do dia",
            "Editar ›",
            "P 18 · M 22 · G 27",
            "Mudar preço",
            "O que acabou?",
            "+ Cadastrar comida ou bebida",
        )
        naoMostra("O que tem hoje", "Farofa", "Tamanho, mistura, acompanhamentos")
        assertTrue(
            "título Cardápio precisa ser heading",
            nodeWithText("Cardápio").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertEquals(true, clickableWithText("Marmitas").config.getOrNull(SemanticsProperties.Selected))
        assertEquals(false, clickableWithText("Pizzas").config.getOrNull(SemanticsProperties.Selected))

        for (rotulo in listOf("Marmitas", "Pizzas", "Bebidas", "+ Novo cardápio", "Mudar horário", "Hoje não vou vender")) {
            val no = clickableWithText(rotulo)
            assertTrue("$rotulo precisa de 48 dp de altura; veio ${no.heightDp()}", no.heightDp() >= 47.5f)
        }
        assertTrue(
            "botão cadastrar precisa de 52 dp de altura",
            clickableWithText("+ Cadastrar comida ou bebida").heightDp() >= 51.5f,
        )

        // Com uma só categoria, o nome dela não aparece como título extra (só o chip).
        assertEquals(1, texts().count { it == "Marmitas" })

        clicar("Instalação")
        clicar("Mudar horário")
        clicar("+ Novo cardápio")
        assertEquals(1, toquesInstalacao)
        assertEquals(1, toquesHorarios)
        assertEquals(1, toquesAdicionarCardapio)
    }

    @Test
    fun `chips trocam itens, categorias e botoes conforme o produto tem opcoes`() {
        abrir()

        mostra("Marmita do dia", "O que acabou?")
        naoMostra("Pizza", "Coca-Cola lata")

        clicar("Pizzas")
        assertEquals(true, clickableWithText("Pizzas").config.getOrNull(SemanticsProperties.Selected))
        mostra(
            "Fechado agora. Hoje: pedidos a partir das 18h",
            "Pizza",
            "de R$ 28 a R$ 56",
            "O que acabou?",
        )
        naoMostra("Marmita do dia")

        clicar("Bebidas")
        assertEquals(true, clickableWithText("Bebidas").config.getOrNull(SemanticsProperties.Selected))
        mostra(
            "Valendo agora. Sem horário: acompanha o que estiver aberto",
            "Refrigerantes",
            "Coca-Cola lata",
            "R$ 6,00",
            "Sucos",
            "Suco de laranja",
            "R$ 9,00",
            "Acabou",
        )
        assertTrue(
            "Refrigerantes precisa ser heading quando há mais de uma categoria",
            nodeWithText("Refrigerantes").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertTrue(
            "Sucos precisa ser heading quando há mais de uma categoria",
            nodeWithText("Sucos").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertTrue(nodeWithDescriptionOrNull("Acabou Coca-Cola lata") != null)
        assertTrue(nodeWithDescriptionOrNull("Acabou Suco de laranja") != null)
        naoMostra("O que tem hoje", "Pizza", "O que acabou?")
    }

    @Test
    fun `abre no primeiro cardapio aberto agora e volta ao primeiro se o escolhido sumir`() {
        abrir(agora = sextaOitoDaNoite)

        assertEquals(true, clickableWithText("Pizzas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Vende das 18h às 0h30", "Pizza")
        naoMostra("Marmita do dia")

        // Se o cardápio escolhido sumir, volta para o primeiro ativo.
        cardapioAtual = cardapioAtual.copy(cardapios = cardapioAtual.cardapios.filterNot { it.id == "pizzas" })
        settle()

        assertEquals(true, clickableWithText("Marmitas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Marmita do dia")
        naoMostra("Pizza")
    }

    @Test
    fun `abre no primeiro cardapio quando nenhum esta aberto`() {
        abrir(agora = sextaQuatroDaTarde)

        assertEquals(true, clickableWithText("Marmitas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Marmita do dia")
        assertTrue(texts().any { it.startsWith("Fechado agora.") })
    }

    @Test
    fun `mostrarCardapioId troca o chip escolhido e chama onMostrado`() {
        abrir()

        assertEquals(true, clickableWithText("Marmitas").config.getOrNull(SemanticsProperties.Selected))

        mostrarCardapioIdAtual = "bebidas"
        settle()

        assertEquals(true, clickableWithText("Bebidas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Coca-Cola lata")
        assertEquals(1, toquesMostrado)
    }

    @Test
    fun `acabou em produto simples pergunta e devolve diaDaCasa inclusive as 2h da madrugada`() {
        abrir(agora = sextaMeioDia)
        clicar("Bebidas")

        tocar(nodeWithDescription("Acabou Coca-Cola lata"), "Acabou Coca-Cola lata")
        mostra("Acabou Coca-Cola lata?", "O robô para de oferecer.", "Só hoje, volta às 6h", "Até eu religar", "Cancelar")
        clicar("Só hoje, volta às 6h")

        assertEquals(listOf("coca" to Acabou(sexta)), acabouItens)
        naoMostra("Acabou Coca-Cola lata?")
        fechaHarness()

        // Às 2h da manhã de sábado (26/12), o dia da casa ainda é sexta (25/12).
        abrir(agora = sabadoDuasDaManha)
        clicar("Bebidas")
        tocar(nodeWithDescription("Acabou Coca-Cola lata"), "Acabou Coca-Cola lata")
        mostra("Acabou Coca-Cola lata?", "O robô para de oferecer.")
        clicar("Só hoje, volta às 6h")

        assertEquals(listOf("coca" to Acabou(sexta)), acabouItens)
    }

    @Test
    fun `acabou com ate eu religar devolve Acabou null`() {
        abrir()
        clicar("Bebidas")

        tocar(nodeWithDescription("Acabou Coca-Cola lata"), "Acabou Coca-Cola lata")
        clicar("Até eu religar")

        assertEquals(listOf("coca" to Acabou(null)), acabouItens)
    }

    @Test
    fun `produto acabado mostra aviso certo e Voltou chama callback direto sem dialogo`() {
        val base = cardapioDeExemplo()
        val comAcabados = base.copy(
            itens = base.itens.map {
                when (it.id) {
                    "marmita-dia" -> it.copy(acabou = Acabou(sexta))
                    "coca" -> it.copy(acabou = Acabou(null))
                    else -> it
                }
            },
        )
        abrir(cardapio = comAcabados, agora = sextaMeioDia)

        mostra("3 CARDÁPIOS · 2 ITENS ACABARAM", "Acabou. Volta amanhã às 6h")
        naoMostra("P 18 · M 22 · G 27", "O que acabou?")

        tocar(nodeWithDescription("Voltou Marmita do dia"), "Voltou Marmita do dia")
        naoMostra("Acabou Marmita do dia?")
        assertEquals(listOf("marmita-dia" to null), acabouItens)

        clicar("Bebidas")
        mostra("Acabou até você tocar em Voltou")
        tocar(nodeWithDescription("Voltou Coca-Cola lata"), "Voltou Coca-Cola lata")
        naoMostra("Acabou Coca-Cola lata?")
        assertEquals(listOf("marmita-dia" to null, "coca" to null), acabouItens)
        fechaHarness()

        // De madrugada (2h de sábado), o dia da casa ainda é sexta: volta hoje às 6h.
        abrir(cardapio = comAcabados, agora = sabadoDuasDaManha)
        mostra("Acabou. Volta hoje às 6h")
    }

    @Test
    fun `cancelar ou voltar no dialogo de acabou nao chama nada e mantem botao Acabou`() {
        abrir()
        clicar("Bebidas")

        tocar(nodeWithDescription("Acabou Coca-Cola lata"), "Acabou Coca-Cola lata")
        mostra("Acabou Coca-Cola lata?")
        clicar("Cancelar")
        naoMostra("Acabou Coca-Cola lata?")
        assertEquals(emptyList<Pair<String, Acabou?>>(), acabouItens)
        assertTrue(nodeWithDescriptionOrNull("Acabou Coca-Cola lata") != null)

        // Fechar o diálogo pelo voltar do sistema também não chama nada.
        tocar(nodeWithDescription("Acabou Coca-Cola lata"), "Acabou Coca-Cola lata")
        mostra("Acabou Coca-Cola lata?")
        val janela = ShadowDialog.getShownDialogs().last { it.isShowing } as ComponentDialog
        janela.onBackPressedDispatcher.onBackPressed()
        settle()

        naoMostra("Acabou Coca-Cola lata?")
        assertEquals(emptyList<Pair<String, Acabou?>>(), acabouItens)
        assertTrue(nodeWithDescriptionOrNull("Acabou Coca-Cola lata") != null)
    }

    @Test
    fun `toque duplo no dialogo de acabou chama callback uma vez`() {
        abrir()
        clicar("Bebidas")

        tocar(nodeWithDescription("Acabou Coca-Cola lata"), "Acabou Coca-Cola lata")
        val botao = clickableWithText("Só hoje, volta às 6h")
        val acao = botao.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        runCatching { acao.invoke() }
        settle()

        assertEquals(listOf("coca" to Acabou(sexta)), acabouItens)
    }

    @Test
    fun `mesmo nome em outro lugar pergunta na lista ao desligar e ao religar`() {
        abrir(cardapio = cardapioComMesmoNome(), turnos = turnosLanches())
        clicar("Bebidas")

        tocar(nodeWithDescription("Acabou Refrigerante lata"), "Acabou Refrigerante lata")
        clicar("Só hoje, volta às 6h")
        assertEquals(listOf("item-refri" to Acabou(sexta)), acabouItens)

        // Só pergunta depois que a primeira mudança entra no cardápio gravado.
        cardapioAtual = cardapioAtual.copy(
            itens = cardapioAtual.itens.map { if (it.id == "item-refri") it.copy(acabou = Acabou(sexta)) else it },
        )
        settle()

        mostra(
            "Refrigerante lata acabou em Combo também?",
            "Lá continua ligado, e o robô segue vendendo.",
            "Sim, desligar lá também",
            "Não, só aqui",
        )
        clicar("Sim, desligar lá também")
        assertEquals(listOf(Triple(emptySet<String>(), setOf("casa-refri"), Acabou(sexta))), acabouTambem)
        naoMostra("Refrigerante lata acabou em Combo também?")

        cardapioAtual = cardapioAtual.copy(
            lista = cardapioAtual.lista.map { if (it.id == "casa-refri") it.copy(acabou = Acabou(sexta)) else it },
        )
        settle()

        tocar(nodeWithDescription("Voltou Refrigerante lata"), "Voltou Refrigerante lata")
        cardapioAtual = cardapioAtual.copy(
            itens = cardapioAtual.itens.map { if (it.id == "item-refri") it.copy(acabou = null) else it },
        )
        settle()

        mostra(
            "Refrigerante lata voltou em Combo também?",
            "Lá continua desligado.",
            "Sim, ligar lá também",
            "Não, só aqui",
        )
        clicar("Não, só aqui")
        naoMostra("Refrigerante lata voltou em Combo também?")
        assertEquals(1, acabouTambem.size)
    }

    @Test
    fun `mostra alerta de preco faltando e so mostra detalhe quando nao vende todo dia`() {
        val base = cardapioDeExemplo()
        val alterado = base.copy(
            itens = base.itens.map { if (it.id == "marmita-dia") it.copy(dias = Dias(setOf(5))) else it },
            opcoes = base.opcoes.map { if (it.id == "op-tam-p") it.copy(precoCents = null) else it },
        )
        abrir(cardapio = alterado)

        mostra("Marmita do dia", "P sem preço · M 22 · G 27", "Não aparece: falta o preço", "Só sexta.")
    }

    @Test
    fun `toques no cartao chamam onEditar, onMudarPreco, onOQueAcabou e onAcabou sem misturar`() {
        abrir()

        clicar("Marmita do dia")
        assertEquals(listOf("marmita-dia"), itensEditados)
        assertTrue(precosAbertos.isEmpty())
        assertTrue(oQueAcabouAbertos.isEmpty())

        tocar(nodeWithDescription("Mudar preço de Marmita do dia"), "Mudar preço")
        assertEquals(listOf("marmita-dia"), precosAbertos)
        assertEquals(listOf("marmita-dia"), itensEditados)

        tocar(nodeWithDescription("O que acabou? Marmita do dia"), "O que acabou?")
        assertEquals(listOf("marmita-dia"), oQueAcabouAbertos)
        naoMostra("Acabou Marmita do dia?")

        clicar("Bebidas")
        tocar(nodeWithDescription("Acabou Coca-Cola lata"), "Acabou Coca-Cola lata")
        mostra("Acabou Coca-Cola lata?")
        assertEquals("tocar em Acabou não chama onEditar nem onOQueAcabou", listOf("marmita-dia"), itensEditados)
        assertEquals(listOf("marmita-dia"), oQueAcabouAbertos)
    }

    @Test
    fun `botao cadastrar envia o cardapio escolhido e cardapio vazio mostra aviso`() {
        val base = cardapioDeExemplo()
        val bebidasSemItens = base.copy(
            itens = base.itens.filterNot { it.categoriaId == "cat-refri" || it.categoriaId == "cat-sucos" },
        )
        abrir(cardapio = bebidasSemItens)

        clicar("+ Cadastrar comida ou bebida")
        clicar("Pizzas")
        clicar("+ Cadastrar comida ou bebida")
        clicar("Bebidas")
        mostra("Este cardápio está vazio", "Toque em + Cadastrar comida ou bebida.")
        clicar("+ Cadastrar comida ou bebida")

        assertEquals(listOf("marmitas", "pizzas", "bebidas"), novosItens)
    }

    @Test
    fun `hoje nao vou vender pergunta, voltar a vender chama direto e casa fechada esconde botao`() {
        abrir()

        clicar("Hoje não vou vender")
        mostra("Não vender Marmitas hoje?", "O robô para de oferecer Marmitas. Amanhã volta sozinho.")
        clicar("Cancelar")
        naoMostra("Não vender Marmitas hoje?")
        assertTrue(venderHoje.isEmpty())

        clicar("Hoje não vou vender")
        clicar("Hoje não vou vender")
        assertEquals(listOf("marmitas" to false), venderHoje)
        naoMostra("Não vender Marmitas hoje?")

        // Com o cardápio fechado hoje, mostra Voltar a vender e chama direto sem diálogo.
        cardapioAtual = cardapioAtual.copy(
            cardapios = cardapioAtual.cardapios.map { if (it.id == "marmitas") it.copy(fechado = Acabou(sexta)) else it },
        )
        settle()
        mostra("Fechado por você. Só hoje, volta às 6h", "Voltar a vender")
        clicar("Voltar a vender")
        assertEquals(listOf("marmitas" to false, "marmitas" to true), venderHoje)
        naoMostra("Não vender Marmitas hoje?")

        // Com a casa inteira fechada, o botão por cardápio some.
        casaAtual = CasaAgora(fechada = Acabou(sexta))
        settle()
        naoMostra("Hoje não vou vender", "Voltar a vender")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h1600dp-xhdpi")
    fun `cuidar do cardapio permite mudar nome, vender junto, dar horario proprio e apagar`() {
        abrir()

        rolarAte("Mudar o nome de Marmitas")
        clicar("Mudar o nome de Marmitas")
        mostra("Nome do cardápio")
        digitar("Nome", "   ")
        mostra("Coloque um nome.")
        assertFalse(clickableWithText("Salvar").isEnabled())
        digitar("Nome", "  Almoço da Lu ")
        clicar("Salvar")
        assertEquals(listOf("marmitas" to "Almoço da Lu"), nomesMudados)

        clicar("Pizzas")
        rolarAte("Vender Pizzas junto com os outros")
        clicar("Vender Pizzas junto com os outros")
        mostra("Vender Pizzas junto?")
        clicar("Vender junto")
        assertEquals(listOf("pizzas" to TipoCardapio.ACOMPANHANTE), tiposMudados)

        clicar("Bebidas")
        rolarAte("Dar horário próprio a Bebidas")
        clicar("Dar horário próprio a Bebidas")
        mostra("Dar horário próprio a Bebidas?")
        clicar("Dar horário próprio")
        assertEquals(listOf("pizzas" to TipoCardapio.ACOMPANHANTE, "bebidas" to TipoCardapio.PRINCIPAL), tiposMudados)

        rolarAte("Apagar Bebidas")
        clicar("Apagar Bebidas")
        mostra("Apagar Bebidas?", "Os 2 itens e os horários dele saem junto. Não dá para desfazer.")
        clicar("Cancelar")
        assertTrue(cardapiosApagados.isEmpty())

        clicar("Apagar Bebidas")
        clicar("Apagar")
        assertEquals(listOf("bebidas"), cardapiosApagados)

        // Com um único cardápio ativo, não oferece apagar.
        cardapioAtual = cardapioAtual.copy(cardapios = listOf(cardapioAtual.cardapios.first()))
        settle()
        naoMostra("Apagar Marmitas")
    }

    @Test
    fun `girar o celular mantem o chip escolhido`() {
        abrir()

        clicar("Pizzas")
        mostra("Pizza")

        girar()

        assertEquals(true, clickableWithText("Pizzas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Pizza")
        naoMostra("Marmita do dia")
        clicar("+ Cadastrar comida ou bebida")
        assertEquals(listOf("pizzas"), novosItens)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h1600dp-xhdpi")
    fun `ocupado desabilita controles e ignora cliques`() {
        abrir(ocupado = true)

        assertFalse(nodeWithText("Pizzas").isEnabled())
        assertFalse(nodeWithText("+ Novo cardápio").isEnabled())
        assertFalse(nodeWithText("Mudar horário").isEnabled())
        assertFalse(nodeWithText("Hoje não vou vender").isEnabled())
        assertFalse(nodeWithText("Marmita do dia").isEnabled())
        assertFalse(nodeWithDescription("Mudar preço de Marmita do dia").isEnabled())
        assertFalse(nodeWithDescription("O que acabou? Marmita do dia").isEnabled())
        assertFalse(nodeWithText("+ Cadastrar comida ou bebida").isEnabled())
        rolarAte("Apagar Marmitas")
        assertFalse(nodeWithText("Mudar o nome de Marmitas").isEnabled())
        assertFalse(nodeWithText("Vender Marmitas junto com os outros").isEnabled())
        assertFalse(nodeWithText("Apagar Marmitas").isEnabled())

        for (no in listOf(
            nodeWithText("Pizzas"),
            nodeWithText("+ Novo cardápio"),
            nodeWithText("Mudar horário"),
            nodeWithText("Hoje não vou vender"),
            nodeWithText("Marmita do dia"),
            nodeWithDescription("Mudar preço de Marmita do dia"),
            nodeWithDescription("O que acabou? Marmita do dia"),
            nodeWithText("+ Cadastrar comida ou bebida"),
            nodeWithText("Mudar o nome de Marmitas"),
            nodeWithText("Vender Marmitas junto com os outros"),
            nodeWithText("Apagar Marmitas"),
            clickableWithText("Instalação"),
        )) {
            no.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        }
        settle()

        assertEquals(0, toquesInstalacao)
        assertEquals(0, toquesHorarios)
        assertEquals(0, toquesAdicionarCardapio)
        assertTrue(itensEditados.isEmpty())
        assertTrue(precosAbertos.isEmpty())
        assertTrue(oQueAcabouAbertos.isEmpty())
        assertTrue(novosItens.isEmpty())
        assertTrue(acabouItens.isEmpty())
        assertTrue(acabouOpcoes.isEmpty())
        assertTrue(venderHoje.isEmpty())
        assertTrue(nomesMudados.isEmpty())
        assertTrue(tiposMudados.isEmpty())
        assertTrue(cardapiosApagados.isEmpty())
        naoMostra("Não vender Marmitas hoje?", "Nome do cardápio", "Apagar Marmitas?")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun `letra grande em 360x640 mantem botoes do cartao e cadastrar dentro da tela com toque de 48 dp`() {
        abrir(escala = 1.3f)

        val limiteDireito = 360f * density + 2f
        for (no in listOf(
            clickableWithText("Marmita do dia"),
            nodeWithDescription("Mudar preço de Marmita do dia"),
            nodeWithDescription("O que acabou? Marmita do dia"),
            clickableWithText("+ Cadastrar comida ou bebida"),
        )) {
            assertTrue("área de toque >= 48 dp; veio ${no.heightDp()}", no.heightDp() >= 47.5f)
            assertTrue("botão não pode sair da tela; right=${no.boundsInRoot.right}", no.boundsInRoot.right <= limiteDireito)
        }
    }

    private fun turnosDeExemplo(): List<Turno> =
        (1..7).map { Turno("tm-$it", "marmitas", it, aceitaDe = 600, entregaDe = 660, aceitaAte = 840) } +
            listOf(
                Turno("tp-5", "pizzas", diaIso = 5, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1470),
                Turno("tp-6", "pizzas", diaIso = 6, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1470),
            )

    private fun turnosLanches(): List<Turno> =
        (1..7).map { Turno("tl-$it", "lanches", it, aceitaDe = 600, entregaDe = 660, aceitaAte = 1320) }

    private fun cardapioComMesmoNome(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(
            Cardapio("lanches", "Lanches", TipoCardapio.PRINCIPAL, ordem = 0),
            Cardapio("bebidas", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 1),
        ),
        categorias = listOf(
            Categoria("cat-lanches", "lanches", "Lanches", ordem = 0),
            Categoria("cat-bebidas", "bebidas", "Bebidas", variosDeUmaVez = true, ordem = 0),
        ),
        itens = listOf(
            Item("combo", "cat-lanches", "Combo", precoCents = 2_500L, ordem = 0),
            Item("item-refri", "cat-bebidas", "Refrigerante lata", precoCents = 600L, ordem = 0),
        ),
        etapas = listOf(
            Etapa("et-beb", "combo", TipoEtapa.ESCOLHA, "bebida", Limite(1, 1), ordem = 0),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-refri", "et-beb", "casa-refri", precoCents = 0L, ordem = 0),
        ),
        lista = listOf(
            OpcaoDaCasa("casa-refri", "Refrigerante lata"),
        ),
    )

    private fun cardapioDeExemplo(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(
            Cardapio("marmitas", "Marmitas", TipoCardapio.PRINCIPAL, ordem = 0),
            Cardapio("pizzas", "Pizzas", TipoCardapio.PRINCIPAL, ordem = 1),
            Cardapio("bebidas", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 2),
        ),
        categorias = listOf(
            Categoria("cat-marmitas", "marmitas", "Marmitas", ordem = 0),
            Categoria("cat-pizzas", "pizzas", "Pizzas", ordem = 0),
            Categoria("cat-refri", "bebidas", "Refrigerantes", variosDeUmaVez = true, ordem = 0),
            Categoria("cat-sucos", "bebidas", "Sucos", variosDeUmaVez = true, ordem = 1),
        ),
        itens = listOf(
            Item("marmita-dia", "cat-marmitas", "Marmita do dia", ondeFicaOPreco = OndeFicaOPreco.TAMANHO, ordem = 0),
            Item("pizza", "cat-pizzas", "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES, ordem = 0),
            Item("coca", "cat-refri", "Coca-Cola lata", precoCents = 600, ordem = 0),
            Item("suco-laranja", "cat-sucos", "Suco de laranja", precoCents = 900, ordem = 0),
        ),
        etapas = listOf(
            Etapa("et-m-tam", "marmita-dia", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("et-m-mis", "marmita-dia", TipoEtapa.ESCOLHA, "mistura", Limite(1, 1), ordem = 1),
            Etapa("et-m-aco", "marmita-dia", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ordem = 2),
            Etapa("et-p-tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("et-p-sab", "pizza", TipoEtapa.SABORES, "sabores", Limite(1, 1), mapOf("op-p-grande" to Limite(1, 2)), ordem = 1),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-tam-p", "et-m-tam", "tam-p", precoCents = 1_800, ordem = 0),
            OpcaoDaEtapa("op-tam-m", "et-m-tam", "tam-m", precoCents = 2_200, ordem = 1),
            OpcaoDaEtapa("op-tam-g", "et-m-tam", "tam-g", precoCents = 2_700, ordem = 2),
            OpcaoDaEtapa("op-mis-frango", "et-m-mis", "frango", precoCents = 0, ordem = 0),
            OpcaoDaEtapa("op-aco-arroz", "et-m-aco", "arroz", precoCents = 0, ordem = 0),
            OpcaoDaEtapa("op-aco-farofa", "et-m-aco", "farofa", precoCents = 0, ordem = 1),
            OpcaoDaEtapa("op-p-broto", "et-p-tam", "broto", ordem = 0),
            OpcaoDaEtapa("op-p-grande", "et-p-tam", "grande", ordem = 1),
            OpcaoDaEtapa("op-p-calabresa", "et-p-sab", "calabresa", precoPorTamanho = mapOf("op-p-broto" to 2_800L, "op-p-grande" to 4_800L), ordem = 0),
            OpcaoDaEtapa("op-p-portuguesa", "et-p-sab", "portuguesa", precoPorTamanho = mapOf("op-p-broto" to 3_200L, "op-p-grande" to 5_600L), ordem = 1),
        ),
        lista = listOf(
            OpcaoDaCasa("tam-p", "P"),
            OpcaoDaCasa("tam-m", "M"),
            OpcaoDaCasa("tam-g", "G"),
            OpcaoDaCasa("frango", "Frango grelhado"),
            OpcaoDaCasa("arroz", "Arroz"),
            OpcaoDaCasa("farofa", "Farofa"),
            OpcaoDaCasa("broto", "Broto"),
            OpcaoDaCasa("grande", "Grande"),
            OpcaoDaCasa("calabresa", "Calabresa"),
            OpcaoDaCasa("portuguesa", "Portuguesa"),
        ),
    )
}
