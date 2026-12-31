package com.barberflow.app.restaurante.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.GrupoDePreco
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.ResultadoDaFicha
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.aplicarPrecos
import com.barberflow.app.cardapio.precosDoItem
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1200dp-xhdpi")
class MudancasRapidasTest : ClientesHarness() {
    private val sexta: LocalDate = LocalDate.of(2026, 12, 25)

    private var cardapioEstado by mutableStateOf(cardapioMarmita())
    private var itemIdEstado by mutableStateOf("marmita")
    private var ocupadoEstado by mutableStateOf(false)

    private val gruposSalvos = mutableListOf<List<GrupoDePreco>>()
    private val toquesOpcao = mutableListOf<Pair<String, Boolean>>()
    private var voltou = 0
    private var acabouTudo = 0
    private var prontos = 0

    private fun abrirMudarPreco(
        cardapio: CardapioDaCasa = cardapioMarmita(),
        itemId: String = "marmita",
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        cardapioEstado = cardapio
        itemIdEstado = itemId
        ocupadoEstado = ocupado
        gruposSalvos.clear()
        voltou = 0
        mostrar(fontScale = escala) {
            MudarPreco(
                cardapio = cardapioEstado,
                itemId = itemIdEstado,
                ocupado = ocupadoEstado,
                onSalvar = { grupos -> gruposSalvos += grupos },
                onVoltar = { voltou++ },
            )
        }
    }

    private fun abrirOQueAcabou(
        cardapio: CardapioDaCasa = cardapioMarmita(),
        itemId: String = "marmita",
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        cardapioEstado = cardapio
        itemIdEstado = itemId
        ocupadoEstado = ocupado
        toquesOpcao.clear()
        acabouTudo = 0
        prontos = 0
        mostrar(fontScale = escala) {
            OQueAcabou(
                cardapio = cardapioEstado,
                itemId = itemIdEstado,
                dia = sexta,
                ocupado = ocupadoEstado,
                onOpcao = { opcaoId, acabou -> toquesOpcao += opcaoId to acabou },
                onTudo = { acabouTudo++ },
                onPronto = { prontos++ },
            )
        }
    }

    private fun rolarAte(alvo: String) {
        var tentativas = 0
        while (nodeWithTextOrNull(alvo) == null && nodeWithDescriptionOrNull(alvo) == null && tentativas++ < 10) {
            if (runCatching { rolarLista(400f) }.isFailure) return
        }
    }

    private fun campoPor(alvo: String): SemanticsNode {
        rolarAte(alvo)
        val nos = roots().asReversed().flatMap { it.walk().toList() }
        val editaveis = nos.filter { it.config.contains(SemanticsActions.SetText) }
        editaveis.firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == alvo } ||
                no.walk().any { f -> f.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == alvo } }
        }?.let { return it }
        editaveis.firstOrNull { no ->
            no.walk().any { f -> f.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == alvo } }
        }?.let { return it }
        val rotulo = nos.firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == alvo }
        }
        if (rotulo != null) {
            editaveis
                .filter { it.boundsInRoot.top >= rotulo.boundsInRoot.top - 2f }
                .minByOrNull { it.boundsInRoot.top }
                ?.let { return it }
        }
        nodeWithDescriptionOrNull(alvo)?.walk()?.firstOrNull { it.config.contains(SemanticsActions.SetText) }
            ?.let { return it }
        error("nenhum campo '$alvo' na tela; textos=${texts()}; descricoes=${descriptions()}")
    }

    private fun digitar(alvo: String, valor: String) {
        check(campoPor(alvo).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo '$alvo' recusou '$valor'"
        }
        settle()
    }

    @Test
    fun `mudar preco da marmita mostra titulo em minuscula, tamanhos, valor a mais e devolve grupos alterados`() {
        val base = cardapioMarmita()
        val gruposEsperados = precosDoItem(base, "marmita")
        abrirMudarPreco(cardapio = base, itemId = "marmita")

        mostra("Preço da marmita", "P", "M", "G", "Frango", "Bife", "Salvar")
        gruposEsperados.mapNotNull { it.titulo?.takeIf(String::isNotBlank) }.forEach { titulo ->
            mostra(titulo)
        }

        digitar("M", "25,00")
        digitar("Bife", "5,00")
        clicar("Salvar")

        assertEquals(1, gruposSalvos.size)
        val aplicados = aplicarPrecos(base, "marmita", gruposSalvos.single())
        assertTrue("preços salvos precisam ser válidos: $aplicados", aplicados is ResultadoDaFicha.Pronto)
        val atualizado = (aplicados as ResultadoDaFicha.Pronto).cardapio
        assertEquals(2_500L, atualizado.opcoes.first { it.id == "op-m" }.precoCents)
        assertEquals(500L, atualizado.opcoes.first { it.id == "op-bife" }.precoCents)
    }

    @Test
    fun `mudar preco de produto simples mostra um campo so e devolve novo valor`() {
        val base = cardapioParmegiana()
        abrirMudarPreco(cardapio = base, itemId = "parmegiana")

        mostra("Preço da parmegiana", "Preço", "Salvar")
        digitar("Preço", "36,50")
        clicar("Salvar")

        assertEquals(1, gruposSalvos.size)
        val aplicados = aplicarPrecos(base, "parmegiana", gruposSalvos.single())
        assertTrue(aplicados is ResultadoDaFicha.Pronto)
        assertEquals(3_650L, (aplicados as ResultadoDaFicha.Pronto).cardapio.itens.single().precoCents)
    }

    @Test
    fun `mudar preco com valor principal faltando mostra erro e nao salva`() {
        val base = cardapioMarmita()
        abrirMudarPreco(cardapio = base, itemId = "marmita")

        digitar("M", "")
        clicar("Salvar")

        assertEquals("preço faltando não chama onSalvar", 0, gruposSalvos.size)
        val comMBranco = precosDoItem(base, "marmita").map { g ->
            g.copy(linhas = g.linhas.map { l -> if (l.nome == "M") l.copy(precos = mapOf("" to null)) else l })
        }
        val falta = aplicarPrecos(base, "marmita", comMBranco) as? ResultadoDaFicha.Falta
        assertNotNull("núcleo precisa acusar falta no M", falta)
        mostra(falta!!.mensagem)
    }

    @Test
    fun `mudar preco pergunta sair sem salvar so quando houve mudanca`() {
        abrirMudarPreco()

        // Sem mudança, volta direto.
        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        naoMostra("Sair sem salvar?")

        // Com mudança, pergunta tanto na seta quanto no voltar do Android.
        digitar("P", "20,00")
        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Sair sem salvar?", "Continuar editando", "Sair")
        assertEquals(1, voltou)

        clicar("Continuar editando")
        naoMostra("Sair sem salvar?")
        assertEquals(1, voltou)

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        mostra("Sair sem salvar?")
        clicar("Sair")
        assertEquals(2, voltou)
    }

    @Test
    fun `mudar preco preserva o valor digitado ao girar o celular`() {
        val base = cardapioMarmita()
        abrirMudarPreco(cardapio = base, itemId = "marmita")

        digitar("G", "31,00")
        girar()

        clicar("Salvar")
        assertEquals(1, gruposSalvos.size)
        val atualizado = (aplicarPrecos(base, "marmita", gruposSalvos.single()) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(3_100L, atualizado.opcoes.first { it.id == "op-g" }.precoCents)
    }

    @Test
    fun `mudar preco de pizza por sabor e tamanho altera apenas o tamanho escolhido`() {
        val base = cardapioPizza()
        abrirMudarPreco(cardapio = base, itemId = "pizza")

        mostra("Preço da pizza", "Calabresa", "Muçarela")
        digitar("Calabresa, Grande", "55,00")
        clicar("Salvar")

        assertEquals(1, gruposSalvos.size)
        val atualizado = (aplicarPrecos(base, "pizza", gruposSalvos.single()) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(5_500L, atualizado.opcoes.first { it.id == "sab-cal" }.precoPorTamanho["tam-g"])
        assertEquals(3_000L, atualizado.opcoes.first { it.id == "sab-cal" }.precoPorTamanho["tam-p"])
        assertEquals(4_800L, atualizado.opcoes.first { it.id == "sab-muc" }.precoPorTamanho["tam-g"])
    }

    @Test
    fun `mudar preco bloqueia quando ocupado e volta quando item nao existe`() {
        abrirMudarPreco(itemId = "nao-existe")
        assertEquals(1, voltou)
        fechaHarness()

        abrirMudarPreco(ocupado = true)
        assertFalse(nodeWithDescription("Voltar").isEnabled())
        assertFalse(nodeWithText("Salvar").isEnabled())
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(0, voltou)
        assertEquals(0, gruposSalvos.size)
    }

    @Test
    fun `o que acabou hoje mostra aviso da virada, opcoes, estados hoje e ate voce voltar e acoes`() {
        val base = cardapioMarmita().let { c ->
            c.copy(
                lista = c.lista.map { op ->
                    when (op.id) {
                        "c-bife" -> op.copy(acabou = Acabou(sexta))
                        "c-feijao" -> op.copy(acabou = Acabou(null))
                        else -> op
                    }
                },
            )
        }
        abrirOQueAcabou(cardapio = base, itemId = "marmita")

        mostra(
            "O que acabou hoje?",
            "Amanhã às 6h tudo volta a vender sozinho.",
            "Frango",
            "Bife",
            "Arroz",
            "Feijão",
            "Acabou hoje",
            "Acabou até você voltar",
            "Acabou a marmita toda",
            "Pronto",
        )
        naoMostra("P", "M", "G")

        tocar(nodeWithDescription("Acabou Frango"), "Acabou Frango")
        tocar(nodeWithDescription("Voltou Bife"), "Voltou Bife")
        tocar(nodeWithDescription("Voltou Feijão"), "Voltou Feijão")
        assertEquals(
            listOf("c-frango" to true, "c-bife" to false, "c-feijao" to false),
            toquesOpcao,
        )

        clicar("Acabou a marmita toda")
        assertEquals(1, acabouTudo)

        clicar("Pronto")
        assertEquals(1, prontos)
    }

    @Test
    fun `o que acabou bloqueia quando ocupado e volta quando item some`() {
        abrirOQueAcabou(itemId = "nao-existe")
        assertEquals(1, prontos)
        fechaHarness()

        abrirOQueAcabou(ocupado = true)
        assertFalse(nodeWithDescription("Acabou Frango").isEnabled())
        assertFalse(nodeWithText("Acabou a marmita toda").isEnabled())
        assertFalse(nodeWithText("Pronto").isEnabled())
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(0, prontos)
        assertEquals(0, acabouTudo)
        assertTrue(toquesOpcao.isEmpty())
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun `o que acabou em 360x640 com letra 1_3 mantem areas de toque de 48 dp`() {
        abrirOQueAcabou(escala = 1.3f)

        val btnFrango = nodeWithDescription("Acabou Frango")
        assertTrue("botão Acabou Frango >= 48 dp; veio ${btnFrango.heightDp()}", btnFrango.heightDp() >= 47.5f)
        assertTrue("botão Acabou Frango largura >= 48 dp; veio ${btnFrango.widthDp()}", btnFrango.widthDp() >= 47.5f)

        val btnPronto = clickableWithText("Pronto")
        assertTrue("botão Pronto >= 48 dp; veio ${btnPronto.heightDp()}", btnPronto.heightDp() >= 47.5f)
    }

    @Test
    fun `mudar preco avisa opcao antiga sem preco em pergunta nao paga e some ao escrever zero`() {
        val aviso = "Sem preço: o cliente não vê. Escreva 0 se não cobra a mais."
        val base = cardapioMarmita().let { c ->
            c.copy(
                opcoes = c.opcoes.map { op ->
                    if (op.id == "op-frango") op.copy(precoCents = null, precoPorTamanho = emptyMap()) else op
                } + OpcaoDaEtapa("op-moida", "et-carne", "c-moida", precoCents = 0L, ordem = 2),
                lista = c.lista + OpcaoDaCasa("c-moida", "Carne moída"),
            )
        }
        abrirMudarPreco(cardapio = base, itemId = "marmita")

        mostra(aviso)
        assertEquals("aviso aparece só na opção sem preço, não na com 0 gravado", 1, texts().count { it == aviso })
        val campoFrango = campoPor("Frango")
        val campoMoida = campoPor("Carne moída")
        assertTrue(
            "aviso pertence ao campo Frango",
            campoFrango.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == aviso },
        )
        assertFalse(
            "opção com 0 gravado não mostra aviso",
            campoMoida.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == aviso },
        )
        val avisoNo = textoSolto(aviso)
        assertTrue("aviso fica abaixo do topo do campo Frango", avisoNo.positionInRoot.y > campoFrango.positionInRoot.y)
        assertTrue("aviso fica acima do campo Carne moída", avisoNo.positionInRoot.y < campoMoida.positionInRoot.y)

        // Salvar sem mexer mantém null.
        clicar("Salvar")
        assertEquals(1, gruposSalvos.size)
        val semMexer = (aplicarPrecos(base, "marmita", gruposSalvos.single()) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(base, semMexer)
        assertNull(semMexer.opcoes.first { it.id == "op-frango" }.precoCents)
        fechaHarness()

        // Escrever 0 remove o aviso e grava 0L.
        abrirMudarPreco(cardapio = base, itemId = "marmita")
        digitar("Frango", "0")
        naoMostra(aviso)
        clicar("Salvar")
        assertEquals(1, gruposSalvos.size)
        val comZero = (aplicarPrecos(base, "marmita", gruposSalvos.single()) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(0L, comZero.opcoes.first { it.id == "op-frango" }.precoCents)
        fechaHarness()

        // Por tamanho em pergunta não paga: mostra o aviso nos tamanhos sem preço e some ao escrever 0.
        val porTamanho = base.copy(
            opcoes = base.opcoes.filterNot { it.id == "op-m" }.map { op ->
                if (op.id == "op-bife") {
                    op.copy(precoCents = null, precoPorTamanho = mapOf("op-p" to 500L, "op-g" to 800L))
                } else {
                    op
                }
            },
        )
        abrirMudarPreco(cardapio = porTamanho, itemId = "marmita")
        assertEquals("aviso aparece em P e G do Frango sem preço", 2, texts().count { it == aviso })
        digitar("Frango, P", "0")
        assertEquals("ainda falta o G do Frango", 1, texts().count { it == aviso })
        digitar("Frango, G", "0")
        naoMostra(aviso)
        clicar("Salvar")
        assertEquals(1, gruposSalvos.size)
        val porTamSalvo = (aplicarPrecos(porTamanho, "marmita", gruposSalvos.single()) as ResultadoDaFicha.Pronto).cardapio
        assertEquals(mapOf("op-p" to 0L, "op-g" to 0L), porTamSalvo.opcoes.first { it.id == "op-frango" }.precoPorTamanho)
    }

    private fun cardapioMarmita(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("almoco", "Almoço", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat-mar", "almoco", "Marmitas", ordem = 0)),
        itens = listOf(Item("marmita", "cat-mar", "Marmita", ondeFicaOPreco = OndeFicaOPreco.TAMANHO, ordem = 0)),
        etapas = listOf(
            Etapa("et-tam", "marmita", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("et-carne", "marmita", TipoEtapa.ESCOLHA, "carne", Limite(1, 1), ordem = 1),
            Etapa("et-acomp", "marmita", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 2), ordem = 2),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-p", "et-tam", "c-p", precoCents = 1_800L, ordem = 0),
            OpcaoDaEtapa("op-m", "et-tam", "c-m", precoCents = 2_200L, ordem = 1),
            OpcaoDaEtapa("op-g", "et-tam", "c-g", precoCents = 2_600L, ordem = 2),
            OpcaoDaEtapa("op-frango", "et-carne", "c-frango", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-bife", "et-carne", "c-bife", precoCents = 400L, ordem = 1),
            OpcaoDaEtapa("op-arroz", "et-acomp", "c-arroz", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-feijao", "et-acomp", "c-feijao", precoCents = 0L, ordem = 1),
        ),
        lista = listOf(
            OpcaoDaCasa("c-p", "P"),
            OpcaoDaCasa("c-m", "M"),
            OpcaoDaCasa("c-g", "G"),
            OpcaoDaCasa("c-frango", "Frango"),
            OpcaoDaCasa("c-bife", "Bife"),
            OpcaoDaCasa("c-arroz", "Arroz"),
            OpcaoDaCasa("c-feijao", "Feijão"),
        ),
    )

    private fun cardapioParmegiana(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("pratos", "Pratos", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat-pratos", "pratos", "Pratos", ordem = 0)),
        itens = listOf(
            Item(
                id = "parmegiana",
                categoriaId = "cat-pratos",
                nome = "Parmegiana",
                descricao = "Arroz, fritas e salada",
                ondeFicaOPreco = OndeFicaOPreco.ITEM,
                precoCents = 3_200L,
                ordem = 0,
            ),
        ),
    )

    private fun cardapioPizza(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("pizzas", "Pizzas", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat-pizzas", "pizzas", "Pizzas", ordem = 0)),
        itens = listOf(Item("pizza", "cat-pizzas", "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES, ordem = 0)),
        etapas = listOf(
            Etapa("et-tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("et-sab", "pizza", TipoEtapa.SABORES, "sabores", Limite(1, 2), ordem = 1),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("tam-p", "et-tam", "c-broto", ordem = 0),
            OpcaoDaEtapa("tam-g", "et-tam", "c-grande", ordem = 1),
            OpcaoDaEtapa("sab-cal", "et-sab", "c-cal", precoPorTamanho = mapOf("tam-p" to 3_000L, "tam-g" to 5_000L), ordem = 0),
            OpcaoDaEtapa("sab-muc", "et-sab", "c-muc", precoPorTamanho = mapOf("tam-p" to 2_800L, "tam-g" to 4_800L), ordem = 1),
        ),
        lista = listOf(
            OpcaoDaCasa("c-broto", "Broto"),
            OpcaoDaCasa("c-grande", "Grande"),
            OpcaoDaCasa("c-cal", "Calabresa"),
            OpcaoDaCasa("c-muc", "Muçarela"),
        ),
    )
}
