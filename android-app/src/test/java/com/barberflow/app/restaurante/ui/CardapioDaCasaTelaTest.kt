package com.barberflow.app.restaurante.ui

import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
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
import org.junit.Assert.assertNull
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
    private val sextaMeioDia: Instant = hora("2026-12-25T12:00:00")
    private val sextaQuatroDaTarde: Instant = hora("2026-12-25T16:00:00")
    private val sextaOitoDaNoite: Instant = hora("2026-12-25T20:00:00")
    private val sabadoDuasDaManha: Instant = hora("2026-12-26T02:00:00")

    private var cardapioAtual by mutableStateOf(cardapioDeExemplo())
    private var turnosAtuais by mutableStateOf(turnosDeExemplo())
    private var casaAtual by mutableStateOf(CasaAgora())
    private var agoraAtual by mutableStateOf(sextaMeioDia)
    private var ocupadoAtual by mutableStateOf(false)

    private var toquesInstalacao = 0
    private var toquesHorarios = 0
    private var toquesAdicionarCardapio = 0
    private val itensAbertos = mutableListOf<String>()
    private val novosItens = mutableListOf<String>()
    private val acabouItens = mutableListOf<Pair<String, Acabou?>>()
    private val acabouOpcoes = mutableListOf<Pair<String, Acabou?>>()

    private fun hora(iso: String): Instant = LocalDateTime.parse(iso).atZone(fuso).toInstant()

    private fun abrir(
        cardapio: CardapioDaCasa = cardapioDeExemplo(),
        turnos: List<Turno> = turnosDeExemplo(),
        casa: CasaAgora = CasaAgora(),
        agora: Instant = sextaMeioDia,
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        cardapioAtual = cardapio
        turnosAtuais = turnos
        casaAtual = casa
        agoraAtual = agora
        ocupadoAtual = ocupado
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
                onItem = { itensAbertos += it },
                onNovoItem = { novosItens += it },
                onAcabouItem = { id, acabou -> acabouItens += id to acabou },
                onAcabouOpcao = { id, acabou -> acabouOpcoes += id to acabou },
                onAdicionarCardapio = { toquesAdicionarCardapio++ },
                onMudarNome = { _, _ -> },
                onApagarCardapio = {},
            )
        }
    }

    @Test
    fun `shows header, chips, status card, item and o que tem hoje`() {
        abrir()

        mostra(
            "3 CARDÁPIOS",
            "Cardápio",
            "Instalação",
            "Marmitas",
            "Pizzas",
            "Bebidas",
            "+ Adicionar",
            "Valendo agora",
            "Hoje: pedidos das 10h às 14h",
            "Horários",
            "Marmita do dia",
            "P R$ 18 · M R$ 22 · G R$ 27",
            "Tamanho, mistura, acompanhamentos",
            "O que tem hoje",
            "Desligou aqui, sai de todos os itens que têm essa opção.",
            "Farofa",
            "Acompanhamentos",
            "+ Item",
        )
        assertTrue(
            "título Cardápio precisa ser heading",
            nodeWithText("Cardápio").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertTrue(
            "O que tem hoje precisa ser heading",
            nodeWithText("O que tem hoje").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertEquals(true, clickableWithText("Marmitas").config.getOrNull(SemanticsProperties.Selected))
        assertEquals(false, clickableWithText("Pizzas").config.getOrNull(SemanticsProperties.Selected))

        for (chip in listOf("Marmitas", "Pizzas", "Bebidas", "+ Adicionar")) {
            val no = clickableWithText(chip)
            assertTrue("$chip precisa de 48 dp de altura; veio ${no.heightDp()}", no.heightDp() >= 47.5f)
        }
        assertTrue("+ Item precisa de 56 dp de altura", clickableWithText("+ Item").heightDp() >= 55.5f)

        // Com uma só categoria, o nome dela não aparece como título extra (só o chip).
        assertEquals(1, texts().count { it == "Marmitas" })

        clicar("Instalação")
        clicar("Horários")
        clicar("+ Adicionar")
        assertEquals(1, toquesInstalacao)
        assertEquals(1, toquesHorarios)
        assertEquals(1, toquesAdicionarCardapio)
    }

    @Test
    fun `chips switch items, categories and hide o que tem hoje when empty`() {
        abrir()

        mostra("Marmita do dia", "O que tem hoje", "Farofa")
        naoMostra("Pizza", "Coca-Cola lata")

        clicar("Pizzas")
        assertEquals(true, clickableWithText("Pizzas").config.getOrNull(SemanticsProperties.Selected))
        mostra(
            "Fechado agora",
            "Hoje: pedidos a partir das 18h",
            "Pizza",
            "Broto R$ 28 a R$ 32 · Grande R$ 48 a R$ 56",
            "O que tem hoje",
            "Calabresa",
            "Sabores",
        )
        naoMostra("Marmita do dia", "Farofa")

        clicar("Bebidas")
        assertEquals(true, clickableWithText("Bebidas").config.getOrNull(SemanticsProperties.Selected))
        mostra(
            "Valendo agora",
            "Sem horário: acompanha o que estiver aberto",
            "Refrigerantes",
            "Coca-Cola lata",
            "R$ 6",
            "Sucos",
            "Suco de laranja",
            "R$ 9",
        )
        assertTrue(
            "Refrigerantes precisa ser heading quando há mais de uma categoria",
            nodeWithText("Refrigerantes").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertTrue(
            "Sucos precisa ser heading quando há mais de uma categoria",
            nodeWithText("Sucos").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        naoMostra("O que tem hoje", "Desligou aqui, sai de todos os itens que têm essa opção.", "Pizza")
    }

    @Test
    fun `starts on first menu currently open and falls back to first if selected disappears`() {
        abrir(agora = sextaOitoDaNoite)

        assertEquals(true, clickableWithText("Pizzas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Valendo agora", "Pizza")
        naoMostra("Marmita do dia")

        // Se o cardápio escolhido sumir, volta para o primeiro ativo.
        cardapioAtual = cardapioAtual.copy(cardapios = cardapioAtual.cardapios.filterNot { it.id == "pizzas" })
        settle()

        assertEquals(true, clickableWithText("Marmitas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Marmita do dia")
        naoMostra("Pizza")
    }

    @Test
    fun `starts on first menu when none is open`() {
        abrir(agora = sextaQuatroDaTarde)

        assertEquals(true, clickableWithText("Marmitas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Fechado agora", "Marmita do dia")
    }

    @Test
    fun `turning off asks and returns diaDaCasa including 2am previous day`() {
        abrir(agora = sextaMeioDia)

        val chaveFarofa = nodeWithDescription("Farofa, tem hoje")
        assertEquals(Role.Switch, chaveFarofa.role())
        assertEquals(ToggleableState.On, chaveFarofa.config.getOrNull(SemanticsProperties.ToggleableState))

        tocar(chaveFarofa, "Farofa")
        mostra("Acabou Farofa?", "O robô para de oferecer.", "Só hoje, volta às 6h", "Até eu religar", "Cancelar")
        clicar("Só hoje, volta às 6h")

        assertEquals(listOf("farofa" to Acabou(LocalDate.of(2026, 12, 25))), acabouOpcoes)
        naoMostra("Acabou Farofa?")
        fechaHarness()

        // Às 2h da manhã de sábado (26/12), o dia da casa ainda é sexta (25/12).
        abrir(agora = sabadoDuasDaManha)
        tocar(nodeWithDescription("Marmita do dia, tem hoje"), "Marmita do dia")
        mostra("Acabou Marmita do dia?", "O robô para de oferecer.")
        clicar("Só hoje, volta às 6h")

        assertEquals(listOf("marmita-dia" to Acabou(LocalDate.of(2026, 12, 25))), acabouItens)
    }

    @Test
    fun `turning off with ate eu religar returns Acabou null`() {
        abrir()

        tocar(nodeWithDescription("Farofa, tem hoje"), "Farofa")
        clicar("Até eu religar")
        assertEquals(listOf("farofa" to Acabou(null)), acabouOpcoes)

        tocar(nodeWithDescription("Marmita do dia, tem hoje"), "Marmita do dia")
        clicar("Até eu religar")
        assertEquals(listOf("marmita-dia" to Acabou(null)), acabouItens)
    }

    @Test
    fun `turning on calls callback directly with null without dialog`() {
        val sexta = LocalDate.of(2026, 12, 25)
        val base = cardapioDeExemplo()
        val comAcabados = base.copy(
            itens = base.itens.map { if (it.id == "marmita-dia") it.copy(acabou = Acabou(sexta)) else it },
            lista = base.lista.map { if (it.id == "farofa") it.copy(acabou = Acabou(null)) else it },
        )
        abrir(cardapio = comAcabados)

        mostra("3 CARDÁPIOS · 2 ITENS ACABARAM", "ACABOU · só hoje, volta às 6h", "ACABOU · até você religar")

        val chaveItem = nodeWithDescription("Marmita do dia, acabou")
        assertEquals(ToggleableState.Off, chaveItem.config.getOrNull(SemanticsProperties.ToggleableState))
        tocar(chaveItem, "Marmita do dia")
        naoMostra("Acabou Marmita do dia?")
        assertEquals(listOf("marmita-dia" to null), acabouItens)

        val chaveOpcao = nodeWithDescription("Farofa, acabou")
        assertEquals(ToggleableState.Off, chaveOpcao.config.getOrNull(SemanticsProperties.ToggleableState))
        tocar(chaveOpcao, "Farofa")
        naoMostra("Acabou Farofa?")
        assertEquals(listOf("farofa" to null), acabouOpcoes)
    }

    @Test
    fun `canceling or dismissing dialog calls nothing and keeps switch on`() {
        abrir()

        tocar(nodeWithDescription("Farofa, tem hoje"), "Farofa")
        mostra("Acabou Farofa?")
        clicar("Cancelar")
        naoMostra("Acabou Farofa?")
        assertEquals(emptyList<Pair<String, Acabou?>>(), acabouOpcoes)
        assertEquals(ToggleableState.On, nodeWithDescription("Farofa, tem hoje").config.getOrNull(SemanticsProperties.ToggleableState))

        // Fechar o diálogo pelo voltar do sistema também não chama nada.
        tocar(nodeWithDescription("Farofa, tem hoje"), "Farofa")
        mostra("Acabou Farofa?")
        val janela = ShadowDialog.getShownDialogs().last { it.isShowing } as ComponentDialog
        janela.onBackPressedDispatcher.onBackPressed()
        settle()

        naoMostra("Acabou Farofa?")
        assertEquals(emptyList<Pair<String, Acabou?>>(), acabouOpcoes)
        assertEquals(ToggleableState.On, nodeWithDescription("Farofa, tem hoje").config.getOrNull(SemanticsProperties.ToggleableState))
    }

    @Test
    fun `double tap on dialog option calls callback once`() {
        abrir()

        tocar(nodeWithDescription("Farofa, tem hoje"), "Farofa")
        val botao = clickableWithText("Só hoje, volta às 6h")
        val acao = botao.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        runCatching { acao.invoke() }
        settle()

        assertEquals(listOf("farofa" to Acabou(LocalDate.of(2026, 12, 25))), acabouOpcoes)
    }

    @Test
    fun `shows missing price alert in place of detail`() {
        val base = cardapioDeExemplo()
        val semPrecoNoP = base.copy(
            opcoes = base.opcoes.map { if (it.id == "op-tam-p") it.copy(precoCents = null) else it },
        )
        abrir(cardapio = semPrecoNoP)

        mostra("Marmita do dia", "P sem preço · M R$ 22 · G R$ 27", "Não aparece: falta o preço")
        naoMostra("Tamanho, mistura, acompanhamentos")
    }

    @Test
    fun `tapping item row calls onItem and tapping switch does not`() {
        abrir()

        val linhaItem = clickableWithText("Marmita do dia")
        assertNull(
            "a linha não repete a descrição da chave",
            linhaItem.config.getOrNull(SemanticsProperties.ContentDescription),
        )

        clicar("Marmita do dia")
        assertEquals(listOf("marmita-dia"), itensAbertos)
        naoMostra("Acabou Marmita do dia?")

        tocar(nodeWithDescription("Marmita do dia, tem hoje"), "Marmita do dia")
        mostra("Acabou Marmita do dia?")
        assertEquals("tocar na chave não chama onItem", listOf("marmita-dia"), itensAbertos)
    }

    @Test
    fun `fab sends selected cardapio id and empty menu shows empty state`() {
        val base = cardapioDeExemplo()
        val bebidasSemItens = base.copy(
            itens = base.itens.filterNot { it.categoriaId == "cat-refri" || it.categoriaId == "cat-sucos" },
        )
        abrir(cardapio = bebidasSemItens)

        clicar("+ Item")
        clicar("Pizzas")
        clicar("+ Item")
        clicar("Bebidas")
        mostra("Nenhum item neste cardápio", "Toque em + Item para criar o primeiro.")
        clicar("+ Item")

        assertEquals(listOf("marmitas", "pizzas", "bebidas"), novosItens)
    }

    @Test
    fun `rotation keeps selected chip`() {
        abrir()

        clicar("Pizzas")
        mostra("Pizza")

        girar()

        assertEquals(true, clickableWithText("Pizzas").config.getOrNull(SemanticsProperties.Selected))
        mostra("Pizza")
        naoMostra("Marmita do dia")
        clicar("+ Item")
        assertEquals(listOf("pizzas"), novosItens)
    }

    @Test
    fun `busy disables controls and ignores clicks`() {
        abrir(ocupado = true)

        assertFalse(nodeWithText("Pizzas").isEnabled())
        assertFalse(nodeWithText("+ Adicionar").isEnabled())
        assertFalse(nodeWithText("Valendo agora").isEnabled())
        assertFalse(nodeWithText("Marmita do dia").isEnabled())
        assertFalse(nodeWithDescription("Marmita do dia, tem hoje").isEnabled())
        assertFalse(nodeWithDescription("Farofa, tem hoje").isEnabled())
        assertFalse(nodeWithText("+ Item").isEnabled())

        for (no in listOf(
            nodeWithText("Pizzas"),
            nodeWithText("+ Adicionar"),
            nodeWithText("Valendo agora"),
            nodeWithText("Marmita do dia"),
            nodeWithDescription("Marmita do dia, tem hoje"),
            nodeWithDescription("Farofa, tem hoje"),
            nodeWithText("+ Item"),
            clickableWithText("Instalação"),
        )) {
            no.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        }
        settle()

        assertEquals(0, toquesInstalacao)
        assertEquals(0, toquesHorarios)
        assertEquals(0, toquesAdicionarCardapio)
        assertEquals(emptyList<String>(), itensAbertos)
        assertEquals(emptyList<String>(), novosItens)
        assertEquals(emptyList<Pair<String, Acabou?>>(), acabouItens)
        assertEquals(emptyList<Pair<String, Acabou?>>(), acabouOpcoes)
        naoMostra("Acabou Farofa?", "Acabou Marmita do dia?")
    }

    @Test
    fun `switch stays beside text up to 1_5 font scale and stacks below above 1_5`() {
        abrir(escala = 1.5f)
        val textoNormal = nodeWithText("Marmita do dia")
        val chaveNormal = nodeWithDescription("Marmita do dia, tem hoje")
        assertTrue(
            "em 1,5x a chave ainda fica à direita do texto",
            chaveNormal.boundsInRoot.left >= textoNormal.boundsInRoot.right - 1f,
        )
        fechaHarness()

        abrir(escala = 1.6f)
        val textoGrande = nodeWithText("Marmita do dia")
        val chaveGrande = nodeWithDescription("Marmita do dia, tem hoje")
        assertTrue(
            "acima de 1,5x a chave vai para baixo do texto",
            chaveGrande.boundsInRoot.top >= textoGrande.boundsInRoot.bottom - 1f,
        )
    }

    @Test
    fun `item and option with the same id coexist in the list`() {
        val base = cardapioDeExemplo()
        val mesmoId = base.copy(
            itens = base.itens + Item("farofa", "cat-marmitas", "Porção de farofa", precoCents = 800, ordem = 1),
        )
        abrir(cardapio = mesmoId)

        mostra("Porção de farofa", "R$ 8", "Farofa")
        assertEquals(ToggleableState.On, nodeWithDescription("Porção de farofa, tem hoje").config.getOrNull(SemanticsProperties.ToggleableState))
        assertEquals(ToggleableState.On, nodeWithDescription("Farofa, tem hoje").config.getOrNull(SemanticsProperties.ToggleableState))
    }

    private fun turnosDeExemplo(): List<Turno> =
        (1..7).map { Turno("tm-$it", "marmitas", it, aceitaDe = 600, entregaDe = 660, aceitaAte = 840) } +
            listOf(
                Turno("tp-5", "pizzas", diaIso = 5, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1470),
                Turno("tp-6", "pizzas", diaIso = 6, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1470),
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
