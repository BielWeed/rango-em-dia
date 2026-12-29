package com.barberflow.app.restaurante.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.cardapio.Acabou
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
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.cardapio.semItem
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1000dp-xhdpi")
class MontarItemTest : ClientesHarness() {
    private val sexta: LocalDate = LocalDate.of(2026, 12, 25)

    private var rascunhoEstado by mutableStateOf(pizzaDaImagem())
    private var itemIdEstado by mutableStateOf("pizza")
    private var mudouEstado by mutableStateOf(false)
    private var ocupadoEstado by mutableStateOf(false)

    private val eventos = mutableListOf<String>()
    private val perguntasAbertas = mutableListOf<String>()
    private var testou = 0
    private var salvou = 0
    private var apagou = 0
    private var voltou = 0
    private var proximoId = 0
    private var aoSalvarExtra: () -> Unit = {}

    private fun abrir(
        rascunho: CardapioDaCasa = pizzaDaImagem(),
        itemId: String = "pizza",
        mudou: Boolean = false,
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        rascunhoEstado = rascunho
        itemIdEstado = itemId
        mudouEstado = mudou
        ocupadoEstado = ocupado
        eventos.clear()
        perguntasAbertas.clear()
        testou = 0
        salvou = 0
        apagou = 0
        voltou = 0
        proximoId = 0
        aoSalvarExtra = {}
        mostrar(fontScale = escala) {
            MontarItem(
                rascunho = rascunhoEstado,
                itemId = itemIdEstado,
                dia = sexta,
                mudou = mudouEstado,
                ocupado = ocupadoEstado,
                novoId = { "n-${++proximoId}" },
                onMudar = { novo ->
                    eventos += "mudar"
                    rascunhoEstado = novo
                    mudouEstado = true
                },
                onPergunta = { id ->
                    eventos += "pergunta:$id"
                    perguntasAbertas += id
                },
                onTestar = { testou++ },
                onSalvar = {
                    salvou++
                    aoSalvarExtra()
                },
                onApagar = { apagou++ },
                onVoltar = { voltou++ },
            )
        }
    }

    private fun campo(rotulo: String) =
        roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.contains(SemanticsActions.SetText) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("nenhum campo '$rotulo' na tela; tem: ${texts()}")

    private fun digitar(rotulo: String, valor: String) {
        check(campo(rotulo).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo '$rotulo' recusou o texto"
        }
        settle()
    }

    private fun valorDoCampo(rotulo: String): String =
        campo(rotulo).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    @Test
    fun `pizza from design shows three questions, account example, and merges step semantics`() {
        abrir()

        mostra(
            "Pizza salgada",
            "Cardápio Pizzas",
            "O que o robô pergunta",
            "Na ordem. Toque para mudar.",
            "Tamanho",
            "Broto e Grande",
            "Escolhe 1",
            "Sabores",
            "Calabresa e Frango",
            "Escolhe 1 · até 2 na grande · preço pela média",
            "Borda",
            "Cheddar, + R$ 8,00",
            "Opcional",
            "+ Outra pergunta",
            "Mais sobre o item",
            "Onde fica o preço",
            "Nos sabores, por tamanho",
            "O cliente pode tirar",
            "O que cada sabor permite",
            "Contém",
            "Não informado",
            "Dias",
            "Todos os dias",
            "Tem álcool (+18)",
            "Se ligar, o robô pergunta a idade",
            "Exemplo: metade calabresa, metade frango",
            "(48,00 + 54,00) ÷ 2 = R$ 51,00",
            "Copiar item",
            "Apagar item",
            "Testar conversa",
            "Salvar",
        )

        assertTrue(
            "nome do item precisa ser heading",
            nodeWithText("Pizza salgada").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertTrue(
            "título das perguntas precisa ser heading",
            nodeWithText("O que o robô pergunta").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        val btnVoltar = nodeWithDescription("Voltar")
        assertTrue("voltar precisa de 48 dp; veio ${btnVoltar.heightDp()}", btnVoltar.heightDp() >= 47.5f)
        assertFalse("sem mudança Salvar fica desligado", nodeWithText("Salvar").isEnabled())

        // Leitor de tela lê número, nome, opções e regra da pergunta juntos no mesmo nó.
        val cartaoTamanho = clickableWithText("Tamanho")
        assertEquals(
            listOf("1", "Tamanho", "Broto e Grande", "Escolhe 1"),
            cartaoTamanho.config.getOrNull(SemanticsProperties.Text)?.map { it.text },
        )
        val cartaoSabores = clickableWithText("Sabores")
        assertEquals(
            listOf("2", "Sabores", "Calabresa e Frango", "Escolhe 1 · até 2 na grande · preço pela média"),
            cartaoSabores.config.getOrNull(SemanticsProperties.Text)?.map { it.text },
        )

        clicar("Sabores")
        assertEquals(listOf("sab"), perguntasAbertas)

        clicar("Testar conversa")
        assertEquals(1, testou)
    }

    @Test
    fun `creating each question type calls onMudar then onPergunta and hides existing tamanho and sabores`() {
        abrir(rascunho = pratoSemPerguntas(), itemId = "prato")

        mostra("Nenhuma pergunta. O cliente só escolhe a quantidade.")

        // 1. Criar Tamanho (1 a 1).
        clicar("+ Outra pergunta")
        mostra(
            "O que o robô vai perguntar?",
            "Tamanho",
            "P, M e G",
            "Sabores",
            "Partes do mesmo item: metade e metade",
            "Escolha",
            "Mistura, acompanhamentos, borda, adicionais",
        )
        clicar("Tamanho")

        val etapaTam = rascunhoEstado.etapas.single { it.tipo == TipoEtapa.TAMANHO }
        assertEquals("Tamanho", etapaTam.nome)
        assertEquals(Limite(1, 1), etapaTam.limite)
        assertEquals(listOf("mudar", "pergunta:${etapaTam.id}"), eventos)

        // 2. Tamanho some da lista quando já existe; criar Sabores (1 a 2).
        eventos.clear()
        clicar("+ Outra pergunta")
        naoMostra("P, M e G")
        mostra("Sabores", "Escolha")
        clicar("Sabores")

        val etapaSab = rascunhoEstado.etapas.single { it.tipo == TipoEtapa.SABORES }
        assertEquals("Sabores", etapaSab.nome)
        assertEquals(Limite(1, 2), etapaSab.limite)
        assertEquals(listOf("mudar", "pergunta:${etapaSab.id}"), eventos)

        // 3. Tamanho e Sabores somem; Escolha pede nome e cria 0 a 1.
        eventos.clear()
        clicar("+ Outra pergunta")
        naoMostra("P, M e G", "Partes do mesmo item: metade e metade")
        clicar("Escolha")
        assertFalse("sem nome o Pronto fica desligado", nodeWithText("Pronto").isEnabled())

        digitar("Nome da pergunta", "Acompanhamentos")
        assertTrue(clickableWithText("Pronto").isEnabled())
        clicar("Pronto")

        val etapaEsc = rascunhoEstado.etapas.single { it.tipo == TipoEtapa.ESCOLHA }
        assertEquals("Acompanhamentos", etapaEsc.nome)
        assertEquals(Limite(0, 1), etapaEsc.limite)
        assertEquals(listOf("mudar", "pergunta:${etapaEsc.id}"), eventos)
        assertEquals(emptyList<Any>(), conferir(rascunhoEstado))
    }

    @Test
    fun `emoji no limite do nome sai inteiro e nunca fica pela metade`() {
        abrir()
        clicar("+ Outra pergunta")
        clicar("Escolha")

        // 59 letras + emoji de 2 unidades = 61, uma acima do limite de 60: cortar por unidade deixaria meio emoji.
        digitar("Nome da pergunta", "a".repeat(59) + "\uD83C\uDF55")
        assertEquals("a".repeat(59), valorDoCampo("Nome da pergunta"))

        digitar("Nome da pergunta", "a".repeat(58) + "\uD83C\uDF55")
        clicar("Pronto")
        assertEquals("a".repeat(58) + "\uD83C\uDF55", rascunhoEstado.etapas.single { it.tipo == TipoEtapa.ESCOLHA && it.nome.startsWith("aaa") }.nome)
    }

    @Test
    fun `tamanho disappears from dialog when item already has tamanho`() {
        abrir()

        clicar("+ Outra pergunta")
        val textosDoDialogo = roots().last().walk().flatMap {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text }
        }.toList()
        assertTrue("O que o robô vai perguntar?" in textosDoDialogo)
        assertTrue("Escolha" in textosDoDialogo)
        assertFalse("Tamanho não pode aparecer quando já existe", "Tamanho" in textosDoDialogo)
        assertFalse("Sabores não pode aparecer quando já existe", "Sabores" in textosDoDialogo)
        clicar("Cancelar")
    }

    @Test
    fun `varios de uma vez category hides add question button and shows message`() {
        abrir(rascunho = esfirraVarios(), itemId = "carne")

        mostra(
            "Nenhuma pergunta. O cliente só escolhe a quantidade.",
            "A categoria Esfirras vende vários de uma vez, sem perguntas. Para ter perguntas, mude a categoria do item logo abaixo.",
        )
        naoMostra("+ Outra pergunta")
    }

    @Test
    fun `changing price location warns before erasing old prices and keeps extras`() {
        abrir()

        clicar("Onde fica o preço")
        mostra("No item", "No tamanho", "Nos sabores")
        naoMostra("Os preços de agora serão apagados.")

        // Trocar para No tamanho avisa antes, mas ainda não apagou nada.
        clicar("No tamanho")
        mostra("Os preços de agora serão apagados.")
        assertEquals(OndeFicaOPreco.SABORES, rascunhoEstado.itens.single().ondeFicaOPreco)
        assertTrue(rascunhoEstado.opcoes.first { it.id == "sab.calabresa" }.precoPorTamanho.isNotEmpty())

        // Cancelar mantém tudo intacto.
        clicar("Cancelar")
        assertEquals(OndeFicaOPreco.SABORES, rascunhoEstado.itens.single().ondeFicaOPreco)
        assertTrue(rascunhoEstado.opcoes.first { it.id == "sab.calabresa" }.precoPorTamanho.isNotEmpty())

        // Confirmar troca para No item com preço digitado (mostrando formatado enquanto digita).
        clicar("Onde fica o preço")
        clicar("No item")
        mostra("Os preços de agora serão apagados.")
        digitar("Preço", "2200")
        mostra("R$ 2.200,00")
        digitar("Preço", ",50")
        mostra("R$ 0,50")
        naoMostra("Preço inválido. Ex.: 22,00")
        digitar("Preço", "39,90")
        mostra("R$ 39,90")
        clicar("Pronto")

        val item = rascunhoEstado.itens.single()
        assertEquals(OndeFicaOPreco.ITEM, item.ondeFicaOPreco)
        assertEquals(3_990L, item.precoCents)
        assertTrue(
            "preços antigos dos sabores foram apagados",
            rascunhoEstado.opcoes.filter { it.etapaId == "sab" }.all { it.precoCents == null && it.precoPorTamanho.isEmpty() },
        )
        assertEquals(
            "acréscimo de borda (ESCOLHA) continua intacto",
            800L,
            rascunhoEstado.opcoes.first { it.id == "bor.cheddar" }.precoCents,
        )
        mostra("No item, R$ 39,90")
        assertEquals(emptyList<Any>(), conferir(rascunhoEstado))
    }

    @Test
    fun `item moves to a new category and the category can be renamed`() {
        abrir(rascunho = esfirraVarios(), itemId = "carne")
        clicar("Categoria")
        mostra("Categoria do item", "+ Nova categoria", "Mudar o nome de Esfirras")
        clicar("+ Nova categoria")
        assertFalse("sem nome não cria", nodeWithText("Pronto").isEnabled())
        digitar("Nome", "Esfirras doces")
        clicar("Pronto")
        val nova = rascunhoEstado.categorias.last()
        assertEquals("Esfirras doces", nova.nome); assertEquals(nova.id, rascunhoEstado.itens.single().categoriaId)
        mostra("+ Outra pergunta")

        clicar("Categoria")
        clicar("Mudar o nome de Esfirras doces")
        digitar("Nome", "Doces")
        clicar("Pronto")
        assertEquals(listOf("Esfirras", "Doces"), rascunhoEstado.categorias.map { it.nome })
    }

    @Test
    fun `alcohol switch toggles item alcool`() {
        abrir()

        val chave = nodeWithDescription("Tem álcool (+18)")
        assertEquals(Role.Switch, chave.role())
        assertEquals(ToggleableState.Off, chave.config.getOrNull(SemanticsProperties.ToggleableState))
        assertFalse(rascunhoEstado.itens.single().alcool)

        tocar(chave, "Tem álcool (+18)")
        assertTrue(rascunhoEstado.itens.single().alcool)
        assertEquals(ToggleableState.On, nodeWithDescription("Tem álcool (+18)").config.getOrNull(SemanticsProperties.ToggleableState))
    }

    @Test
    fun `contem and dias save changes and dias requires at least one day`() {
        abrir()

        // Contém: os 8 itens e gravação.
        clicar("Contém")
        mostra("Glúten", "Leite", "Ovo", "Amendoim", "Castanhas", "Soja", "Peixe", "Crustáceos")
        clicar("Glúten")
        clicar("Leite")
        clicar("Pronto")

        assertEquals(setOf(Contem.GLUTEN, Contem.LEITE), rascunhoEstado.itens.single().contem)
        mostra("Glúten, leite")

        // Dias: desmarcar todos desabilita Pronto; marcar sexta e sábado grava.
        clicar("Dias")
        for (dia in listOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")) {
            clicar(dia)
        }
        mostra("Marque pelo menos um dia.")
        assertFalse("sem dia o Pronto fica desligado", nodeWithText("Pronto").isEnabled())

        clicar("Sexta")
        clicar("Sábado")
        assertTrue(clickableWithText("Pronto").isEnabled())
        clicar("Pronto")

        assertEquals(Dias(setOf(5, 6)), rascunhoEstado.itens.single().dias)
        mostra("Sexta e sábado")
    }

    @Test
    fun `retiraveis dialog shows explanation, adds and removes item ingredients`() {
        abrir(rascunho = pratoSemPerguntas(), itemId = "prato")

        clicar("O cliente pode tirar")
        mostra("Do produto inteiro. O que é só de uma opção, como a cebola da calabresa, muda na própria opção.")
        digitar("Novo ingrediente", "Cebola")
        clicar("Adicionar")
        digitar("Novo ingrediente", "Tomate")
        clicar("Adicionar")
        tocar(nodeWithDescription("Apagar Cebola"), "Apagar Cebola")
        clicar("Pronto")

        assertEquals(listOf("Tomate"), rascunhoEstado.itens.single().retiraveis.map { it.nome })
        mostra("Tomate")
    }

    @Test
    fun `editing name and description survives rotation`() {
        abrir()

        clicar("Pizza salgada")
        mostra("Nome e descrição")
        digitar("Nome", "Pizza da casa")
        digitar("Descrição", "Massa fina assada no forno a lenha")

        girar()

        mostra("Nome e descrição")
        assertEquals("Pizza da casa", valorDoCampo("Nome"))
        assertEquals("Massa fina assada no forno a lenha", valorDoCampo("Descrição"))
        clicar("Pronto")

        val item = rascunhoEstado.itens.single()
        assertEquals("Pizza da casa", item.nome)
        assertEquals("Massa fina assada no forno a lenha", item.descricao)
        mostra("Pizza da casa")
    }

    @Test
    fun `defect disables save and shows first problem message`() {
        val comDefeito = pizzaDaImagem().copy(
            itens = pizzaDaImagem().itens.map { it.copy(precoCents = 4_000L) },
        )
        abrir(rascunho = comDefeito, mudou = true)

        mostra("O preço está em dois lugares em Pizza salgada. Escolha um só.")
        assertFalse("com defeito o Salvar fica desligado", nodeWithText("Salvar").isEnabled())

        // Ao limpar o defeito, a frase some e o Salvar religa com proteção contra toque duplo.
        rascunhoEstado = pizzaDaImagem()
        settle()
        naoMostra("O preço está em dois lugares em Pizza salgada. Escolha um só.")
        val salvar = clickableWithText("Salvar")
        assertTrue(salvar.isEnabled())
        val acao = salvar.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        runCatching { acao.invoke() }
        settle()
        assertEquals(1, salvou)
    }

    @Test
    fun `missing price shows alert on step and fallback example line`() {
        val semPreco = pizzaDaImagem().copy(
            opcoes = pizzaDaImagem().opcoes.map { op ->
                if (op.id == "sab.frango") op.copy(precoPorTamanho = mapOf("tam.broto" to 3_000L)) else op
            },
        )
        abrir(rascunho = semPreco)

        mostra(
            "Falta o preço de Frango",
            "Falta preço para o item aparecer para o cliente.",
        )
        naoMostra("(48,00 + 54,00) ÷ 2 = R$ 51,00")
    }

    @Test
    fun `copy item duplicates with suffix 2 and shows notice`() {
        abrir()

        clicar("Copiar item")

        mostra("Cópia criada. Salve para guardar.")
        assertEquals(2, rascunhoEstado.itens.size)
        val copia = rascunhoEstado.itens.last()
        assertEquals("Pizza salgada 2", copia.nome)
        assertEquals(3, rascunhoEstado.etapas.count { it.itemId == copia.id })
        assertEquals(emptyList<Any>(), conferir(rascunhoEstado))
    }

    @Test
    fun `creating sizes warns before the flavor prices disappear`() {
        val base = pizzaDaImagem()
        val semTamanho = base.copy(
            etapas = base.etapas.filter { it.tipo != TipoEtapa.TAMANHO }.map { it.copy(limitePorTamanho = emptyMap()) },
            opcoes = base.opcoes.filter { it.etapaId != "tam" }.map { if (it.etapaId == "sab") it.copy(precoPorTamanho = emptyMap(), precoCents = 4_800L) else it },
        )
        abrir(rascunho = semTamanho)

        clicar("+ Outra pergunta")
        clicar("Tamanho")
        mostra("Criar tamanhos?", "Cancelar")
        clicar("Cancelar")
        assertEquals("cancelar não mexe em nada", semTamanho, rascunhoEstado)

        clicar("+ Outra pergunta")
        clicar("Tamanho")
        clicar("Criar tamanhos")
        assertEquals(1, rascunhoEstado.etapas.count { it.tipo == TipoEtapa.TAMANHO })
        assertTrue(rascunhoEstado.opcoes.filter { it.etapaId == "sab" }.all { it.precoCents == null })
        assertEquals("a borda continua com o preço", 800L, rascunhoEstado.opcoes.first { it.id == "bor.cheddar" }.precoCents)
    }

    @Test
    fun `delete item asks confirmation before calling onApagar`() {
        abrir()

        clicar("Apagar item")
        mostra("Apagar Pizza salgada?", "Apagar", "Cancelar")
        assertEquals(0, apagou)

        clicar("Cancelar")
        naoMostra("Apagar Pizza salgada?")
        assertEquals(0, apagou)

        clicar("Apagar item")
        clicar("Apagar")
        assertEquals(1, apagou)
        naoMostra("Apagar Pizza salgada?")
    }

    @Test
    fun `back with unsaved changes asks confirmation including android back`() {
        abrir(mudou = false)

        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        naoMostra("Sair sem salvar?")

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(2, voltou)

        // Com mudança, pergunta tanto na seta quanto no voltar do Android.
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
    fun `missing item calls onVoltar once`() {
        abrir(rascunho = pizzaDaImagem(), itemId = "nao-existe")
        assertEquals(1, voltou)

        // Também ao sumir depois de já aberta.
        fechaHarness()
        abrir(rascunho = pizzaDaImagem(), itemId = "pizza")
        assertEquals(0, voltou)
        rascunhoEstado = rascunhoEstado.semItem("pizza")
        settle()
        assertEquals(1, voltou)
        mudouEstado = true
        settle()
        assertEquals("não chama onVoltar duas vezes", 1, voltou)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h2200dp-xhdpi")
    fun `above 1_5 font scale stacks mudar, switch and bottom buttons`() {
        abrir(mudou = true, escala = 1.0f)

        val linhaPreco = clickableWithText("Onde fica o preço")
        val tituloPreco = unmergedTextInside("Onde fica o preço", linhaPreco.boundsInRoot)
        val mudarPreco = unmergedTextInside("Mudar", linhaPreco.boundsInRoot)
        assertTrue(
            "em 1x Mudar fica à direita do texto",
            mudarPreco.boundsInRoot.left >= tituloPreco.boundsInRoot.right - 1f,
        )

        val textoAlcool = nodeWithText("Tem álcool (+18)")
        val chaveAlcool = nodeWithDescription("Tem álcool (+18)")
        assertTrue(
            "em 1x a chave fica à direita do texto",
            chaveAlcool.boundsInRoot.left >= textoAlcool.boundsInRoot.right - 1f,
        )

        val testar = clickableWithText("Testar conversa")
        val salvar = clickableWithText("Salvar")
        assertEquals("botões na mesma linha em 1x", testar.boundsInRoot.top, salvar.boundsInRoot.top, 1f)
        assertEquals("botões da mesma largura em 1x", testar.widthDp(), salvar.widthDp(), 1.5f)
        fechaHarness()

        abrir(mudou = true, escala = 1.6f)

        val linhaPrecoG = clickableWithText("Onde fica o preço")
        val detalhePrecoG = unmergedTextInside("Nos sabores, por tamanho", linhaPrecoG.boundsInRoot)
        val mudarPrecoG = unmergedTextInside("Mudar", linhaPrecoG.boundsInRoot)
        assertTrue(
            "acima de 1,5x Mudar vai para baixo",
            mudarPrecoG.boundsInRoot.top >= detalhePrecoG.boundsInRoot.bottom - 1f,
        )

        val textoAlcoolG = nodeWithText("Tem álcool (+18)")
        val chaveAlcoolG = nodeWithDescription("Tem álcool (+18)")
        assertTrue(
            "acima de 1,5x a chave vai para baixo",
            chaveAlcoolG.boundsInRoot.top >= textoAlcoolG.boundsInRoot.bottom - 1f,
        )

        val testarG = clickableWithText("Testar conversa")
        val salvarG = clickableWithText("Salvar")
        assertTrue(
            "acima de 1,5x Salvar vai para baixo de Testar conversa",
            salvarG.boundsInRoot.top >= testarG.boundsInRoot.bottom - 1f,
        )
    }

    @Test
    fun `fast save failure under one frame does not lock save button and still guards double tap`() {
        abrir(mudou = true)
        aoSalvarExtra = {
            ocupadoEstado = true
            ocupadoEstado = false
        }

        val salvar = clickableWithText("Salvar")
        val acao = salvar.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        runCatching { acao.invoke() }
        settle()

        assertEquals("toque duplo no mesmo quadro chama onSalvar uma vez", 1, salvou)
        assertTrue("falha rápida não pode travar o Salvar", clickableWithText("Salvar").isEnabled())

        clicar("Salvar")
        assertEquals("permite tentar salvar de novo após falha rápida", 2, salvou)

        ocupadoEstado = true
        settle()
        assertFalse("enquanto ocupado o Salvar fica desligado", nodeWithText("Salvar").isEnabled())
        ocupadoEstado = false
        settle()
        assertTrue("quando ocupado volta a falso o Salvar religa", clickableWithText("Salvar").isEnabled())
    }

    @Test
    fun `example card shows real reason for missing options, acabou and disabled item`() {
        val semOpcao = pizzaDaImagem().copy(
            opcoes = pizzaDaImagem().opcoes.filterNot { it.etapaId == "sab" },
        )
        abrir(rascunho = semOpcao)
        mostra("Não aparece: faltam opções em sabores")
        naoMostra("Falta preço para o item aparecer para o cliente.")
        fechaHarness()

        val acabouHoje = pizzaDaImagem().copy(
            itens = pizzaDaImagem().itens.map { it.copy(acabou = Acabou(sexta)) },
        )
        abrir(rascunho = acabouHoje)
        mostra("ACABOU · só hoje, volta às 6h")
        naoMostra("Falta preço para o item aparecer para o cliente.")
        fechaHarness()

        val acabouSempre = pizzaDaImagem().copy(
            itens = pizzaDaImagem().itens.map { it.copy(acabou = Acabou(null)) },
        )
        abrir(rascunho = acabouSempre)
        mostra("ACABOU · até você religar")
        naoMostra("Falta preço para o item aparecer para o cliente.")
        fechaHarness()

        val desligado = pizzaDaImagem().copy(
            itens = pizzaDaImagem().itens.map { it.copy(ativo = false) },
        )
        abrir(rascunho = desligado)
        mostra("Não aparece: item desligado")
        naoMostra("Falta preço para o item aparecer para o cliente.")
    }

    @Test
    fun `retiraveis pronto includes typed ingredient and refuses duplicate without closing`() {
        abrir(rascunho = pratoSemPerguntas(), itemId = "prato")

        clicar("O cliente pode tirar")
        digitar("Novo ingrediente", "Cebola")
        clicar("Pronto")

        naoMostra("Novo ingrediente")
        assertEquals(listOf("Cebola"), rascunhoEstado.itens.single().retiraveis.map { it.nome })
        mostra("Cebola")

        // Ingrediente repetido ao tocar Pronto mostra erro e mantém o diálogo aberto.
        clicar("O cliente pode tirar")
        digitar("Novo ingrediente", "cebola")
        clicar("Pronto")

        mostra("Já está na lista.", "Novo ingrediente")
        assertEquals(listOf("Cebola"), rascunhoEstado.itens.single().retiraveis.map { it.nome })

        // Alterar o texto limpa o erro e Pronto inclui o novo ingrediente.
        digitar("Novo ingrediente", "Tomate")
        naoMostra("Já está na lista.")
        clicar("Pronto")

        naoMostra("Novo ingrediente")
        assertEquals(listOf("Cebola", "Tomate"), rascunhoEstado.itens.single().retiraveis.map { it.nome })
    }

    @Test
    fun `double tap on copy item creates only one copy and shows notice`() {
        abrir()

        val botao = clickableWithText("Copiar item")
        val acao = botao.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        runCatching { acao.invoke() }
        settle()

        mostra("Cópia criada. Salve para guardar.")
        assertEquals("toque duplo em Copiar item só cria uma cópia", 2, rascunhoEstado.itens.size)
        assertTrue("botão volta a ficar habilitado depois de mostrar o resultado", clickableWithText("Copiar item").isEnabled())
    }

    private fun pizzaDaImagem(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("pizzas", "Pizzas", TipoCardapio.PRINCIPAL)),
        categorias = listOf(Categoria("cat-pizzas", "pizzas", "Pizzas")),
        itens = listOf(
            Item(
                id = "pizza",
                categoriaId = "cat-pizzas",
                nome = "Pizza salgada",
                ondeFicaOPreco = OndeFicaOPreco.SABORES,
            ),
        ),
        etapas = listOf(
            Etapa("tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa(
                id = "sab",
                itemId = "pizza",
                tipo = TipoEtapa.SABORES,
                nome = "sabores",
                limite = Limite(1, 1),
                limitePorTamanho = mapOf("tam.grande" to Limite(1, 2)),
                ordem = 1,
            ),
            Etapa("bor", "pizza", TipoEtapa.ESCOLHA, "borda", Limite(0, 1), ordem = 2),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("tam.broto", "tam", "broto", ordem = 0),
            OpcaoDaEtapa("tam.grande", "tam", "grande", ordem = 1),
            OpcaoDaEtapa(
                id = "sab.calabresa",
                etapaId = "sab",
                opcaoDaCasaId = "calabresa",
                precoPorTamanho = mapOf("tam.broto" to 2_800L, "tam.grande" to 4_800L),
                ordem = 0,
            ),
            OpcaoDaEtapa(
                id = "sab.frango",
                etapaId = "sab",
                opcaoDaCasaId = "frango",
                precoPorTamanho = mapOf("tam.broto" to 3_000L, "tam.grande" to 5_400L),
                ordem = 1,
            ),
            OpcaoDaEtapa(
                id = "bor.cheddar",
                etapaId = "bor",
                opcaoDaCasaId = "cheddar",
                precoCents = 800L,
                ordem = 0,
            ),
        ),
        lista = listOf(
            OpcaoDaCasa("broto", "Broto"),
            OpcaoDaCasa("grande", "Grande"),
            OpcaoDaCasa("calabresa", "Calabresa", retiraveis = listOf(Ingrediente("cebola", "Cebola"))),
            OpcaoDaCasa("frango", "Frango"),
            OpcaoDaCasa("cheddar", "Cheddar"),
        ),
    )

    private fun pratoSemPerguntas(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("pratos", "Pratos", TipoCardapio.PRINCIPAL)),
        categorias = listOf(Categoria("cat-pratos", "pratos", "Pratos")),
        itens = listOf(
            Item(
                id = "prato",
                categoriaId = "cat-pratos",
                nome = "Prato feito",
                ondeFicaOPreco = OndeFicaOPreco.ITEM,
                precoCents = 2_400L,
            ),
        ),
    )

    private fun esfirraVarios(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("esfirras", "Esfirras", TipoCardapio.PRINCIPAL)),
        categorias = listOf(Categoria("cat-esfirras", "esfirras", "Esfirras", variosDeUmaVez = true)),
        itens = listOf(
            Item(
                id = "carne",
                categoriaId = "cat-esfirras",
                nome = "Carne",
                ondeFicaOPreco = OndeFicaOPreco.ITEM,
                precoCents = 700L,
            ),
        ),
    )
}
