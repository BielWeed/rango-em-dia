package com.barberflow.app.restaurante.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Contem
import com.barberflow.app.cardapio.Dias
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Ingrediente
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.PassoDaFicha
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.cardapio.passosDoItem
import com.barberflow.app.cardapio.textoDoPasso
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp-xhdpi")
class EditarProdutoTest : ClientesHarness() {
    private var rascunhoEstado by mutableStateOf(cardapioParmegiana())
    private var itemIdEstado by mutableStateOf("parmegiana")
    private var mudouEstado by mutableStateOf(false)
    private var ocupadoEstado by mutableStateOf(false)

    private val passosAbertos = mutableListOf<PassoDaFicha>()
    private var abriuCompletar = 0
    private var abriuPerguntas = 0
    private var copiou = 0
    private var apagou = 0
    private var salvou = 0
    private var voltou = 0
    private var proximoId = 0

    private fun abrirEditar(
        rascunho: CardapioDaCasa = cardapioParmegiana(),
        itemId: String = "parmegiana",
        mudou: Boolean = false,
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        rascunhoEstado = rascunho
        itemIdEstado = itemId
        mudouEstado = mudou
        ocupadoEstado = ocupado
        passosAbertos.clear()
        abriuCompletar = 0
        abriuPerguntas = 0
        copiou = 0
        apagou = 0
        salvou = 0
        voltou = 0
        mostrar(fontScale = escala) {
            EditarProduto(
                rascunho = rascunhoEstado,
                itemId = itemIdEstado,
                mudou = mudouEstado,
                ocupado = ocupadoEstado,
                onMudar = { novo ->
                    rascunhoEstado = novo
                    mudouEstado = true
                },
                onPasso = { passo -> passosAbertos += passo },
                onCompletar = { abriuCompletar++ },
                onPerguntas = { abriuPerguntas++ },
                onCopiar = { copiou++ },
                onApagar = { apagou++ },
                onSalvar = { salvou++ },
                onVoltar = { voltou++ },
            )
        }
    }

    private fun abrirCompletar(
        rascunho: CardapioDaCasa = cardapioParmegiana(),
        itemId: String = "parmegiana",
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        rascunhoEstado = rascunho
        itemIdEstado = itemId
        ocupadoEstado = ocupado
        salvou = 0
        voltou = 0
        proximoId = 0
        mostrar(fontScale = escala) {
            CompletarProduto(
                rascunho = rascunhoEstado,
                itemId = itemIdEstado,
                novoId = { "n-${++proximoId}" },
                ocupado = ocupadoEstado,
                onMudar = { novo -> rascunhoEstado = novo },
                onSalvar = { salvou++ },
                onVoltar = { voltou++ },
            )
        }
    }

    private fun rolarAte(alvo: String) {
        var tentativas = 0
        while (nodeWithTextOrNull(alvo) == null && nodeWithDescriptionOrNull(alvo) == null && tentativas++ < 12) {
            if (runCatching { rolarLista(450f) }.isFailure) return
        }
    }

    private fun campoPor(alvo: String, indice: Int = 0): SemanticsNode {
        rolarAte(alvo)
        val nos = roots().asReversed().flatMap { it.walk().toList() }
        val editaveis = nos.filter { it.config.contains(SemanticsActions.SetText) }
        val porDesc = editaveis.filter { no ->
            no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == alvo } ||
                no.walk().any { f -> f.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == alvo } }
        }
        if (porDesc.size > indice) return porDesc[indice]

        val porLabel = editaveis.filter { no ->
            no.walk().any { f -> f.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == alvo } }
        }
        if (porLabel.size > indice) return porLabel[indice]

        val rotulos = nos.filter { no ->
            no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == alvo }
        }
        if (rotulos.size > indice) {
            val rotulo = rotulos[indice]
            editaveis
                .filter { it.boundsInRoot.top >= rotulo.boundsInRoot.top - 2f }
                .minByOrNull { it.boundsInRoot.top }
                ?.let { return it }
        }

        val descPais = nos.filter { no ->
            no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == alvo }
        }.mapNotNull { pai -> pai.walk().firstOrNull { it.config.contains(SemanticsActions.SetText) } }
        if (descPais.size > indice) return descPais[indice]

        error("nenhum campo '$alvo' (indice=$indice) na tela; textos=${texts()}; descricoes=${descriptions()}")
    }

    private fun digitar(alvo: String, valor: String, indice: Int = 0) {
        check(campoPor(alvo, indice).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo '$alvo' recusou '$valor'"
        }
        settle()
    }

    private fun tocarTirar(nome: String) {
        val desc = "Tirar $nome"
        rolarAte(desc)
        val no = nodeWithDescriptionOrNull(desc) ?: clickableWithText("Tirar")
        tocar(no, desc)
    }

    // ---- EditarProduto

    @Test
    fun `editar parmegiana mostra titulo, nome, preco, descricao, acoes e salva mudancas`() {
        abrirEditar()

        mostra(
            "Editar parmegiana",
            "Nome",
            "Preço",
            "O que vem nele (se quiser)",
            "Alergia, dias e adicionais pagos",
            "Perguntas ao cliente",
            "Ordem, grupos e outras regras",
            "Criar outro parecido",
            "Copia este para você mudar",
            "Apagar de vez",
            "Pergunta antes de apagar",
            "Salvar",
        )

        digitar("Nome", "Parmegiana de frango")
        digitar("Preço", "35,00")
        digitar("O que vem nele (se quiser)", "Arroz, fritas e molho de tomate")
        clicar("Salvar")

        val item = rascunhoEstado.itens.single()
        assertEquals("Parmegiana de frango", item.nome)
        assertEquals(3_500L, item.precoCents)
        assertEquals("Arroz, fritas e molho de tomate", item.descricao)
        assertEquals(1, salvou)
    }

    @Test
    fun `editar marmita esconde preco do item e abre passo tocado`() {
        val base = cardapioMarmita()
        val passos = passosDoItem(base, "marmita")
        assertTrue("marmita precisa ter passos na ficha", passos.isNotEmpty())

        abrirEditar(rascunho = base, itemId = "marmita")

        mostra("Editar marmita", "Nome", "Salvar")
        naoMostra("O que vem nele (se quiser)")
        for (passo in passos) {
            mostra(textoDoPasso(base, passo).linhaNoEditar)
        }

        val primeiroTitulo = textoDoPasso(base, passos.first()).linhaNoEditar
        clicar(primeiroTitulo)
        assertEquals(listOf(passos.first()), passosAbertos)
    }

    @Test
    fun `editar produto recusa salvar com nome vazio ou preco faltando`() {
        abrirEditar()

        digitar("Nome", "   ")
        clicar("Salvar")
        assertEquals(0, salvou)
        mostra("Coloque um nome.")

        digitar("Nome", "Parmegiana")
        digitar("Preço", "")
        clicar("Salvar")
        assertEquals(0, salvou)
        mostra("Falta o preço.")

        digitar("Preço", "29,90")
        clicar("Salvar")
        assertEquals(1, salvou)
    }

    @Test
    fun `editar produto pergunta antes de apagar com Apagar e Nao apagar`() {
        abrirEditar()

        rolarAte("Apagar de vez")
        clicar("Apagar de vez")
        mostra("Apagar Parmegiana?", "Apagar", "Não apagar")
        assertEquals(0, apagou)

        clicar("Não apagar")
        naoMostra("Apagar Parmegiana?")
        assertEquals(0, apagou)

        clicar("Apagar de vez")
        clicar("Apagar")
        assertEquals(1, apagou)
        naoMostra("Apagar Parmegiana?")
    }

    @Test
    fun `editar produto pergunta sair sem salvar quando mudou`() {
        abrirEditar(mudou = false)

        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        naoMostra("Sair sem salvar?")

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(2, voltou)

        mudouEstado = true
        settle()

        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Sair sem salvar?", "Continuar editando", "Sair")
        assertEquals(2, voltou)

        clicar("Continuar editando")
        naoMostra("Sair sem salvar?")
        assertEquals(2, voltou)

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        mostra("Sair sem salvar?")
        clicar("Sair")
        assertEquals(3, voltou)
    }

    @Test
    fun `editar produto aciona completar, perguntas, copiar e respeita ocupado`() {
        abrirEditar()

        clicar("Alergia, dias e adicionais pagos")
        assertEquals(1, abriuCompletar)

        clicar("Perguntas ao cliente")
        assertEquals(1, abriuPerguntas)

        clicar("Criar outro parecido")
        assertEquals(1, copiou)

        ocupadoEstado = true
        settle()
        assertFalse(nodeWithDescription("Voltar").isEnabled())
        assertFalse(nodeWithText("Salvar").isEnabled())
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(0, voltou)
        fechaHarness()

        abrirEditar(itemId = "nao-existe")
        assertEquals(1, voltou)
    }

    @Test
    fun `editar produto mostra ainda nao preencheu ou resumo curto na linha completar`() {
        abrirEditar()
        mostra("Alergia, dias e adicionais pagos", "Ainda não preencheu")
        fechaHarness()

        val preenchido = cardapioParmegiana().let { base ->
            base.copy(
                itens = base.itens.map {
                    it.copy(
                        contem = setOf(Contem.GLUTEN),
                        dias = Dias((1..5).toSet()),
                        retiraveis = listOf(Ingrediente("ing-1", "Cebola")),
                    )
                },
                etapas = listOf(Etapa("et-adic", "parmegiana", TipoEtapa.ESCOLHA, "adicionais", Limite(0, 3), ordem = 0)),
                opcoes = listOf(OpcaoDaEtapa("op-bacon", "et-adic", "c-bacon", precoCents = 500L, ordem = 0)),
                lista = listOf(OpcaoDaCasa("c-bacon", "Bacon")),
            )
        }
        abrirEditar(rascunho = preenchido)
        naoMostra("Ainda não preencheu")
        mostra("Contém glúten · Segunda a sexta · 1 adicional · Pode tirar Cebola")
    }

    // ---- CompletarProduto

    /** Ninguém respondeu ainda: "Não" marcado diria que a comida não tem nada que dá alergia. */
    @Test
    fun `alergia nao vem respondida`() {
        abrirCompletar()
        fun marcado(texto: String) = clickableWithText(texto).config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Selected)
        assertEquals(false, marcado("Não")); assertEquals(false, marcado("Sim"))
        clicar("Não")
        assertEquals(true, marcado("Não")); assertEquals(false, marcado("Sim"))
    }

    @Test
    fun `completar produto abre alergia com todos os Contem e grava os marcados`() {
        abrirCompletar()

        mostra("Completar parmegiana", "Tem algo que dá alergia?")
        naoMostra("Glúten", "Crustáceos")

        clicar("Sim")
        mostra("Glúten", "Leite", "Ovo", "Amendoim", "Castanhas", "Soja", "Peixe", "Crustáceos")

        clicar("Glúten")
        clicar("Leite")
        clicar("Salvar")

        assertEquals(1, salvou)
        assertEquals(setOf(Contem.GLUTEN, Contem.LEITE), rascunhoEstado.itens.single().contem)
        fechaHarness()

        // Reabrir com alergias já mostra a lista aberta; marcar Não limpa tudo.
        abrirCompletar(rascunho = rascunhoEstado)
        mostra("Glúten", "Leite")
        clicar("Não")
        naoMostra("Glúten")
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(emptySet<Contem>(), rascunhoEstado.itens.single().contem)
    }

    @Test
    fun `completar produto gerencia adicionais pagos com tirar, desfazer e recusa sem preco`() {
        abrirCompletar()

        rolarAte("+ Novo adicional")
        clicar("+ Novo adicional")

        digitar("Nome", "Bacon")
        clicar("Salvar")
        assertEquals("adicional novo sem preço não pode salvar", 0, salvou)

        digitar("Preço de Bacon", "5,00")
        tocarTirar("Bacon")
        assertTrue(
            "linha de Bacon precisa sumir após Tirar",
            allNodes().none { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "Bacon" },
        )
        clicar("Desfazer")
        assertTrue(
            "linha de Bacon precisa voltar após Desfazer",
            allNodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "Bacon" },
        )

        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(emptyList<Any>(), conferir(rascunhoEstado))

        val etapa = rascunhoEstado.etapas.single { it.itemId == "parmegiana" && it.tipo == TipoEtapa.ESCOLHA }
        val op = rascunhoEstado.opcoes.single { it.etapaId == etapa.id }
        assertEquals(500L, op.precoCents)
        assertEquals("Bacon", rascunhoEstado.lista.first { it.id == op.opcaoDaCasaId }.nome)
    }

    @Test
    fun `completar produto gerencia ingredientes que o cliente pode pedir sem com tirar e desfazer`() {
        val base = cardapioParmegiana().let { c ->
            c.copy(itens = c.itens.map { it.copy(retiraveis = listOf(Ingrediente("ing-cebola", "Cebola"))) })
        }
        abrirCompletar(rascunho = base)

        mostra("O cliente pode pedir sem")
        tocarTirar("Cebola")
        clicar("Desfazer")

        rolarAte("+ Novo ingrediente")
        clicar("+ Novo ingrediente")
        digitar("Ingrediente", "Tomate", indice = 1)
        clicar("Salvar")

        assertEquals(1, salvou)
        assertEquals(listOf("Cebola", "Tomate"), rascunhoEstado.itens.single().retiraveis.map { it.nome })
    }

    @Test
    fun `completar produto mostra sete bolinhas de dias, nunca fica sem dia e alterna alcool`() {
        abrirCompletar()

        rolarAte("Dias em que vende")
        mostra("Dias em que vende", "Todos os dias", "S", "T", "Q", "D")

        for (dia in listOf("Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")) {
            tocar(nodeWithDescription(dia), dia)
        }
        mostra("Segunda")
        assertEquals(
            ToggleableState.On,
            nodeWithDescription("Segunda").config.getOrNull(SemanticsProperties.ToggleableState),
        )

        // Tentar desmarcar o último dia mantém ele ligado e avisa.
        tocar(nodeWithDescription("Segunda"), "Segunda")
        assertEquals(
            ToggleableState.On,
            nodeWithDescription("Segunda").config.getOrNull(SemanticsProperties.ToggleableState),
        )
        mostra("Pelo menos um dia precisa ficar marcado.")

        rolarAte("É bebida alcoólica")
        val chaveAlcool = clickableWithText("É bebida alcoólica")
        assertEquals(Role.Switch, chaveAlcool.role())
        assertEquals(ToggleableState.Off, chaveAlcool.config.getOrNull(SemanticsProperties.ToggleableState))
        tocar(chaveAlcool, "É bebida alcoólica")
        assertEquals(
            ToggleableState.On,
            clickableWithText("É bebida alcoólica").config.getOrNull(SemanticsProperties.ToggleableState),
        )

        clicar("Salvar")
        assertEquals(1, salvou)
        val item = rascunhoEstado.itens.single()
        assertEquals(Dias(setOf(1)), item.dias)
        assertTrue(item.alcool)
    }

    @Test
    fun `completar produto esconde adicionais pagos em categoria de varios de uma vez`() {
        val bebida = CardapioDaCasa(
            cardapios = listOf(Cardapio("bebidas", "Bebidas", TipoCardapio.PRINCIPAL, ordem = 0)),
            categorias = listOf(Categoria("cat-beb", "bebidas", "Bebidas", variosDeUmaVez = true, ordem = 0)),
            itens = listOf(Item("coca", "cat-beb", "Coca lata", precoCents = 600L, ordem = 0)),
        )
        abrirCompletar(rascunho = bebida, itemId = "coca")

        mostra("Completar coca lata", "Tem algo que dá alergia?", "Dias em que vende", "É bebida alcoólica")
        naoMostra("Adicionais pagos", "+ Novo adicional")
    }

    @Test
    fun `completar produto preserva edicoes ao girar e pergunta sair sem salvar quando mudou`() {
        abrirCompletar()

        // Sem mudança, volta direto.
        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        naoMostra("Sair sem salvar?")

        clicar("Sim")
        clicar("Ovo")
        girar()

        mostra("Ovo")
        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Sair sem salvar?", "Continuar editando", "Sair")
        assertEquals(1, voltou)

        clicar("Sair")
        assertEquals(2, voltou)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun `completar produto em 360x640 com letra 1_3 mantem sete bolinhas com toque de 48 dp`() {
        abrirCompletar(escala = 1.3f)

        rolarAte("Dias em que vende")
        val larguraTelaPx = 360f * density + 2f
        for (dia in listOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")) {
            rolarAte(dia)
            val bolinha = nodeWithDescription(dia)
            assertTrue("$dia precisa >= 48 dp largura; veio ${bolinha.widthDp()}", bolinha.widthDp() >= 47.5f)
            assertTrue("$dia precisa >= 48 dp altura; veio ${bolinha.heightDp()}", bolinha.heightDp() >= 47.5f)
            assertTrue("$dia não pode passar da tela; right=${bolinha.boundsInRoot.right}", bolinha.boundsInRoot.right <= larguraTelaPx)
        }
    }

    @Test
    fun `completar produto em 360dp com letra normal mostra sete dias na mesma linha`() {
        abrirCompletar(escala = 1f)

        rolarAte("Dias em que vende")
        val larguraTelaPx = 360f * density + 2f
        val nomes = listOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")
        val bolinhas = nomes.map { nodeWithDescription(it) }
        val yPrimeira = bolinhas.first().positionInRoot.y
        bolinhas.forEachIndexed { i, bolinha ->
            assertEquals("${nomes[i]} precisa ficar na mesma linha", yPrimeira, bolinha.positionInRoot.y, 2f)
            assertTrue("${nomes[i]} precisa >= 48 dp altura; veio ${bolinha.heightDp()}", bolinha.heightDp() >= 47.5f)
            if (i > 0) {
                val anterior = bolinhas[i - 1]
                assertTrue(
                    "${nomes[i]} fica à direita de ${nomes[i - 1]}",
                    bolinha.positionInRoot.x >= anterior.positionInRoot.x + anterior.size.width - 1f,
                )
            }
        }
        val ultima = bolinhas.last()
        assertTrue(
            "Domingo não pode passar da tela; right=${ultima.positionInRoot.x + ultima.size.width}",
            ultima.positionInRoot.x + ultima.size.width <= larguraTelaPx,
        )
    }

    @Test
    fun `editar produto aceita preco zero quando escolha obrigatoria sempre cobra e recusa sem ela`() {
        val comObrigatoriaPaga = CardapioDaCasa(
            cardapios = listOf(Cardapio("acais", "Açaís", TipoCardapio.PRINCIPAL, ordem = 0)),
            categorias = listOf(Categoria("cat-acai", "acais", "Açaís", ordem = 0)),
            itens = listOf(
                Item(
                    id = "acai",
                    categoriaId = "cat-acai",
                    nome = "Monte seu açaí",
                    ondeFicaOPreco = OndeFicaOPreco.ITEM,
                    precoCents = 0L,
                    ordem = 0,
                ),
            ),
            etapas = listOf(Etapa("et-copo", "acai", TipoEtapa.ESCOLHA, "copo", Limite(1, 1), ordem = 0)),
            opcoes = listOf(
                OpcaoDaEtapa("op-300", "et-copo", "c-300", precoCents = 1_200L, ordem = 0),
                OpcaoDaEtapa("op-500", "et-copo", "c-500", precoCents = 1_600L, ordem = 1),
            ),
            lista = listOf(OpcaoDaCasa("c-300", "300 ml"), OpcaoDaCasa("c-500", "500 ml")),
        )
        abrirEditar(rascunho = comObrigatoriaPaga, itemId = "acai")
        clicar("Salvar")
        assertEquals("item a 0 com escolha obrigatória paga deve salvar", 1, salvou)
        naoMostra("Falta o preço.")
        fechaHarness()

        val parmegianaZero = cardapioParmegiana().let { c ->
            c.copy(itens = c.itens.map { it.copy(precoCents = 0L) })
        }
        abrirEditar(rascunho = parmegianaZero, itemId = "parmegiana")
        clicar("Salvar")
        assertEquals("item a 0 sem escolha obrigatória paga continua recusado", 0, salvou)
        mostra("Falta o preço.")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun `completar produto recusa alergia marcada como sim sem nada escolhido e rola ate a pergunta`() {
        // Quem não respondeu continua podendo salvar como não informado.
        abrirCompletar()
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(emptySet<Contem>(), rascunhoEstado.itens.single().contem)
        fechaHarness()

        // "Sim" sem nada marcado recusa, mostra "Marque o que tem." embaixo da pergunta e rola até lá.
        abrirCompletar()
        clicar("Sim")
        repeat(3) { runCatching { rolarLista(600f) } }
        val scrollAntes = allNodes()
            .first { it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
            .config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue("tela precisa estar rolada antes de salvar", scrollAntes > 0f)

        clicar("Salvar")
        settle()
        assertEquals("Sim sem nada marcado não pode salvar", 0, salvou)
        mostra("Marque o que tem.")
        val scrollDepois = allNodes()
            .first { it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
            .config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue("tela precisa rolar de volta até a pergunta ($scrollDepois < $scrollAntes)", scrollDepois < scrollAntes)

        val pergunta = textoSolto("Tem algo que dá alergia?")
        val aviso = textoSolto("Marque o que tem.")
        assertTrue("pergunta voltou à vista", pergunta.positionInRoot.y >= 0f)
        assertTrue(
            "aviso fica embaixo da pergunta",
            aviso.positionInRoot.y >= pergunta.positionInRoot.y + pergunta.size.height - 1f,
        )

        // Marcar uma alergia limpa o aviso e permite salvar.
        clicar("Ovo")
        naoMostra("Marque o que tem.")
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(setOf(Contem.OVO), rascunhoEstado.itens.single().contem)
        fechaHarness()

        // Trocar para "Não" também limpa o aviso e salva sem alergia.
        abrirCompletar()
        clicar("Sim")
        clicar("Salvar")
        assertEquals(0, salvou)
        mostra("Marque o que tem.")
        clicar("Não")
        naoMostra("Marque o que tem.")
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(emptySet<Contem>(), rascunhoEstado.itens.single().contem)
    }

    @Test
    fun `editar produto recalcula alcool a partir da abertura ao digitar letra a letra`() {
        fun digitarNomeLetraALetra(texto: String) {
            for (i in 1..texto.length) {
                digitar("Nome", texto.take(i))
            }
        }

        abrirEditar()
        digitarNomeLetraALetra("Rum")
        assertTrue("ao passar por Rum, marca temporariamente +18", rascunhoEstado.itens.single().alcool)
        for (i in 4.."Rump steak".length) {
            digitar("Nome", "Rump steak".take(i))
        }
        assertFalse("Rump steak volta a desligar +18", rascunhoEstado.itens.single().alcool)

        digitarNomeLetraALetra("Cerveja lata")
        assertTrue("Cerveja lata letra a letra termina +18", rascunhoEstado.itens.single().alcool)
        fechaHarness()

        val jaAlcoolico = cardapioParmegiana().let { c ->
            c.copy(itens = c.itens.map { it.copy(nome = "Licor", alcool = true) })
        }
        abrirEditar(rascunho = jaAlcoolico, itemId = "parmegiana")
        digitarNomeLetraALetra("Suco de uva")
        assertTrue("item que já era +18 ao abrir continua +18", rascunhoEstado.itens.single().alcool)
    }

    private fun cardapioParmegiana(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("pratos", "Pratos", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat-pratos", "pratos", "Pratos", ordem = 0)),
        itens = listOf(
            Item(
                id = "parmegiana",
                categoriaId = "cat-pratos",
                nome = "Parmegiana",
                descricao = "Arroz e fritas",
                ondeFicaOPreco = OndeFicaOPreco.ITEM,
                precoCents = 3_200L,
                ordem = 0,
            ),
        ),
    )

    private fun cardapioMarmita(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("almoco", "Almoço", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat-mar", "almoco", "Marmitas", ordem = 0)),
        itens = listOf(Item("marmita", "cat-mar", "Marmita", ondeFicaOPreco = OndeFicaOPreco.TAMANHO, ordem = 0)),
        etapas = listOf(
            Etapa("et-tam", "marmita", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("et-carne", "marmita", TipoEtapa.ESCOLHA, "carne", Limite(1, 1), ordem = 1),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-p", "et-tam", "c-p", precoCents = 1_800L, ordem = 0),
            OpcaoDaEtapa("op-m", "et-tam", "c-m", precoCents = 2_200L, ordem = 1),
            OpcaoDaEtapa("op-g", "et-tam", "c-g", precoCents = 2_600L, ordem = 2),
            OpcaoDaEtapa("op-frango", "et-carne", "c-frango", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-bife", "et-carne", "c-bife", precoCents = 400L, ordem = 1),
        ),
        lista = listOf(
            OpcaoDaCasa("c-p", "P"),
            OpcaoDaCasa("c-m", "M"),
            OpcaoDaCasa("c-g", "G"),
            OpcaoDaCasa("c-frango", "Frango"),
            OpcaoDaCasa("c-bife", "Bife"),
        ),
    )
}
