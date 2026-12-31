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
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.Quadro
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class CadastroSimplesTest : ClientesHarness() {
    private var rascunhoEstado by mutableStateOf(cardapioComItem("Novo item"))
    private var ocupadoEstado by mutableStateOf(false)
    private var salvou = 0
    private var voltou = 0

    private fun abrir(
        quadro: Quadro,
        rascunho: CardapioDaCasa = cardapioComItem("Novo item"),
        itemId: String = "it-1",
        vaiPara: String? = null,
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        rascunhoEstado = rascunho
        ocupadoEstado = ocupado
        salvou = 0
        voltou = 0
        mostrar(fontScale = escala) {
            CadastroSimples(
                rascunho = rascunhoEstado,
                itemId = itemId,
                quadro = quadro,
                vaiPara = vaiPara,
                ocupado = ocupadoEstado,
                onMudar = { rascunhoEstado = it },
                onSalvar = { salvou++ },
                onVoltar = { voltou++ },
            )
        }
    }

    private fun campo(rotulo: String): SemanticsNode {
        var tentativas = 0
        while (nodeWithTextOrNull(rotulo) == null && tentativas++ < 8) rolarLista(400f)
        return roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.contains(SemanticsActions.SetText) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("nenhum campo '$rotulo' na tela; textos: ${texts()}")
    }

    private fun digitar(rotulo: String, valor: String) {
        check(campo(rotulo).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo '$rotulo' recusou '$valor'"
        }
        settle()
    }

    private fun focar(rotulo: String) {
        val no = campo(rotulo)
        val acao = no.config.getOrNull(SemanticsActions.RequestFocus)?.action
            ?: no.config.getOrNull(SemanticsActions.OnClick)?.action
            ?: error("campo '$rotulo' não aceita foco")
        acao.invoke()
        settle()
    }

    private fun valorDoCampo(rotulo: String): String =
        campo(rotulo).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun itemAtual(): Item = rascunhoEstado.itens.single()

    @Test
    fun `mostra o titulo certo para cada quadro simples`() {
        val esperados = listOf(
            Quadro.PRATO to "Cadastrar prato",
            Quadro.BEBIDA to "Cadastrar bebida",
            Quadro.LANCHE to "Cadastrar lanche",
            Quadro.PORCAO to "Cadastrar porção",
            Quadro.SOBREMESA to "Cadastrar sobremesa",
            Quadro.COMBO to "Cadastrar combo",
        )
        for ((quadro, titulo) in esperados) {
            abrir(quadro = quadro)
            mostra(titulo)
            fechaHarness()
        }
    }

    @Test
    fun `prato nasce com nome vazio mesmo com Novo item e valida nome e preco ao salvar`() {
        abrir(quadro = Quadro.PRATO)

        mostra("Cadastrar prato", "Nome", "Preço", "O que vem nele (se quiser)", "Salvar")
        focar("Preço")
        mostra("ex.: 32,00")
        naoMostra("É bebida alcoólica", "O que vem no combo")
        assertEquals("nome nasce vazio mesmo com Novo item no rascunho", "", valorDoCampo("Nome"))

        // Tocar Salvar sem nome e sem preço mostra os dois erros e não salva.
        clicar("Salvar")
        mostra("Escreva o nome.", "Escreva o preço.")
        assertEquals(0, salvou)

        // Preço zero também recusa salvar.
        digitar("Nome", "Filé de frango")
        naoMostra("Escreva o nome.")
        digitar("Preço", "0,00")
        clicar("Salvar")
        mostra("Escreva o preço.")
        assertEquals(0, salvou)

        // Com nome e preço válidos, atualiza o rascunho e chama onSalvar.
        digitar("Preço", "32,00")
        naoMostra("Escreva o preço.")
        digitar("O que vem nele (se quiser)", "Arroz, feijão e batata frita")
        clicar("Salvar")

        assertEquals(1, salvou)
        assertEquals("Filé de frango", itemAtual().nome)
        assertEquals(3_200L, itemAtual().precoCents)
        assertEquals("Arroz, feijão e batata frita", itemAtual().descricao)
        assertEquals(emptyList<Any>(), conferir(rascunhoEstado))
    }

    @Test
    fun `bebida mostra destino quando vaiPara existe, esconde descricao e controla alcool`() {
        abrir(quadro = Quadro.BEBIDA, vaiPara = "Bebidas")

        mostra(
            "Cadastrar bebida",
            "Vai entrar no cardápio Bebidas",
            "É bebida alcoólica",
            "O robô confirma se o cliente tem 18 anos",
        )
        naoMostra("O que vem nele (se quiser)", "O que vem no combo")

        val chave = clickableWithText("É bebida alcoólica")
        assertEquals(Role.Switch, chave.role())
        assertEquals(ToggleableState.Off, chave.config.getOrNull(SemanticsProperties.ToggleableState))

        // Nome de bebida alcoólica liga a chave automaticamente, e a dona pode desligar.
        digitar("Nome", "Cerveja lata")
        assertTrue(itemAtual().alcool)
        assertEquals(ToggleableState.On, clickableWithText("É bebida alcoólica").config.getOrNull(SemanticsProperties.ToggleableState))

        clicar("É bebida alcoólica")
        assertFalse(itemAtual().alcool)

        clicar("É bebida alcoólica")
        assertTrue(itemAtual().alcool)
        fechaHarness()

        // Sem vaiPara não mostra a faixa de destino.
        abrir(quadro = Quadro.BEBIDA, vaiPara = null)
        naoMostra("Vai entrar no cardápio Bebidas")
    }

    @Test
    fun `combo junta itens em lista, tira com desfazer e acrescenta outra coisa`() {
        abrir(quadro = Quadro.COMBO, escala = 1.3f)

        mostra("Cadastrar combo", "O que vem no combo", "+ Outra coisa")
        naoMostra("O que vem nele (se quiser)", "É bebida alcoólica")

        digitar("Item 1", "X-salada")
        digitar("Item 2", "Batata frita")
        assertEquals("X-salada e Batata frita", itemAtual().descricao)

        rolarLista(400f)
        clicar("+ Outra coisa")
        digitar("Item 3", "Refrigerante")
        assertEquals("X-salada, Batata frita e Refrigerante", itemAtual().descricao)

        // Tirar remove na hora e mostra a faixa com Desfazer; leitor de tela sabe de quem é o botão.
        val tirarBatata = nodeWithDescription("Tirar Batata frita")
        assertTrue("botão Tirar >= 48 dp", tirarBatata.heightDp() >= 47.5f && tirarBatata.widthDp() >= 47.5f)
        tocar(tirarBatata, "Tirar Batata frita")

        assertEquals("X-salada e Refrigerante", itemAtual().descricao)
        rolarLista(400f)
        mostra("Você tirou Batata frita.", "Desfazer")

        clicar("Desfazer")
        assertEquals("X-salada, Batata frita e Refrigerante", itemAtual().descricao)
        naoMostra("Você tirou Batata frita.")
    }

    @Test
    fun `voltar sai direto sem mudanca e pergunta quando ja digitou`() {
        abrir(quadro = Quadro.LANCHE)

        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        naoMostra("Sair sem salvar?")

        digitar("Nome", "X-bacon")
        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Sair sem salvar?", "Continuar", "Sair")
        assertEquals(1, voltou)

        clicar("Continuar")
        naoMostra("Sair sem salvar?")
        assertEquals(1, voltou)

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        mostra("Sair sem salvar?")
        clicar("Sair")
        assertEquals(2, voltou)
    }

    @Test
    fun `rotacao preserva texto, ocupado trava tela e item ausente volta uma vez`() {
        abrir(quadro = Quadro.SOBREMESA)
        digitar("Nome", "Pudim")
        digitar("Preço", "12,50")
        digitar("O que vem nele (se quiser)", "Calda de caramelo")

        girar()
        assertEquals("Pudim", valorDoCampo("Nome"))
        assertEquals("12,50", valorDoCampo("Preço"))
        assertEquals("Calda de caramelo", valorDoCampo("O que vem nele (se quiser)"))

        ocupadoEstado = true
        settle()
        assertFalse(nodeWithText("Salvar").isEnabled())
        assertFalse(nodeWithDescription("Voltar").isEnabled())
        fechaHarness()

        abrir(quadro = Quadro.PRATO, itemId = "nao-existe")
        assertEquals(1, voltou)
    }

    @Test
    fun `digitar letra a letra nao trava alcool em Rump steak, liga em Cerveja e respeita chave tocada`() {
        fun digitarNomeLetraALetra(texto: String) {
            for (i in 1..texto.length) {
                digitar("Nome", texto.take(i))
            }
        }

        // "Rump steak" passa por "Rum" e volta a desligar.
        abrir(quadro = Quadro.BEBIDA)
        digitarNomeLetraALetra("Rum")
        assertTrue("ao passar por Rum, marca +18 temporariamente", itemAtual().alcool)
        for (i in 4.."Rump steak".length) {
            digitar("Nome", "Rump steak".take(i))
        }
        assertFalse("Rump steak termina desligado", itemAtual().alcool)
        assertEquals(ToggleableState.Off, clickableWithText("É bebida alcoólica").config.getOrNull(SemanticsProperties.ToggleableState))
        fechaHarness()

        // "Cerveja lata" letra a letra termina ligado; tocar a chave trava a escolha da pessoa.
        abrir(quadro = Quadro.BEBIDA)
        digitarNomeLetraALetra("Cerveja")
        assertTrue("Cerveja liga +18", itemAtual().alcool)
        clicar("É bebida alcoólica")
        assertFalse("pessoa desligou +18", itemAtual().alcool)
        for (i in "Cerveja".length + 1.."Cerveja lata".length) {
            digitar("Nome", "Cerveja lata".take(i))
        }
        assertFalse("digitar depois de tocar a chave não religa +18", itemAtual().alcool)
        digitar("Preço", "8,00")
        clicar("Salvar")
        assertEquals(1, salvou)
        assertFalse("salvar respeita a chave tocada", itemAtual().alcool)
        fechaHarness()

        // "Cerveja lata" sem tocar a chave termina ligado.
        abrir(quadro = Quadro.BEBIDA)
        digitarNomeLetraALetra("Cerveja lata")
        assertTrue("Cerveja lata letra a letra termina +18", itemAtual().alcool)
        assertEquals(ToggleableState.On, clickableWithText("É bebida alcoólica").config.getOrNull(SemanticsProperties.ToggleableState))
        fechaHarness()

        // Tocar a chave para ligar antes de digitar um nome sem álcool também é respeitado.
        abrir(quadro = Quadro.BEBIDA)
        clicar("É bebida alcoólica")
        assertTrue(itemAtual().alcool)
        digitarNomeLetraALetra("Suco de laranja")
        assertTrue("chave ligada pela pessoa não desliga ao digitar", itemAtual().alcool)
        fechaHarness()

        // Item que já era +18 ao abrir continua +18 ao trocar o nome.
        val jaAlcoolico = cardapioComItem("Licor").let { c ->
            c.copy(itens = c.itens.map { it.copy(alcool = true) })
        }
        abrir(quadro = Quadro.BEBIDA, rascunho = jaAlcoolico)
        digitarNomeLetraALetra("Água com gás")
        assertTrue("item que já era +18 ao abrir continua +18", itemAtual().alcool)
    }

    private fun cardapioComItem(nome: String): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("almoco", "Almoço", TipoCardapio.PRINCIPAL)),
        categorias = listOf(Categoria("cat", "almoco", "Pratos")),
        itens = listOf(Item(id = "it-1", categoriaId = "cat", nome = nome, ondeFicaOPreco = OndeFicaOPreco.ITEM, precoCents = null)),
    )
}
