package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.barberflow.app.cardapio.Cents
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class PecasDoCadastroTest : ClientesHarness() {
    private fun campoPorRotulo(rotulo: String): SemanticsNode =
        roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.contains(SemanticsActions.SetText) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("nenhum campo '$rotulo' na tela; textos: ${texts()}")

    private fun digitar(rotulo: String, valor: String) {
        check(campoPorRotulo(rotulo).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo '$rotulo' recusou '$valor'"
        }
        settle()
    }

    private fun teclar(rotulo: String, teclas: String) {
        for (tecla in teclas) {
            check(campoPorRotulo(rotulo).config[SemanticsActions.InsertTextAtCursor].action!!.invoke(AnnotatedString(tecla.toString()))) {
                "o campo '$rotulo' recusou a tecla '$tecla'"
            }
            settle()
        }
    }

    private fun focar(rotulo: String) {
        val no = campoPorRotulo(rotulo)
        val acao = no.config.getOrNull(SemanticsActions.RequestFocus)?.action
            ?: no.config.getOrNull(SemanticsActions.OnClick)?.action
            ?: error("campo '$rotulo' não aceita foco")
        acao.invoke()
        settle()
    }

    private fun valorDoCampo(rotulo: String): String =
        campoPorRotulo(rotulo).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    @Test
    fun `campo de texto limita tamanho sem partir emoji, remove quebra e mostra erro`() {
        var texto by mutableStateOf("")
        var erro by mutableStateOf<String?>(null)

        mostrar {
            Column(Modifier.padding(24.dp)) {
                CampoDeTexto(
                    rotulo = "Nome",
                    valor = texto,
                    onMudar = { texto = it },
                    habilitado = true,
                    dica = "ex.: Filé de frango",
                    erro = erro,
                    maximo = 10,
                )
            }
        }

        assertTrue("campo precisa de altura mínima 56 dp", campoPorRotulo("Nome").heightDp() >= 55.5f)
        focar("Nome")
        mostra("ex.: Filé de frango")

        digitar("Nome", "Prato\nnovo")
        assertEquals("Prato novo", texto)

        // 9 letras + emoji de 2 unidades = 11: corta sem deixar meio emoji.
        digitar("Nome", "123456789\uD83C\uDF55")
        assertEquals("123456789", texto)

        erro = "Escreva o nome."
        settle()
        mostra("Escreva o nome.")
    }

    @Test
    fun `campo de preco trata virgula, ponto, milhar, teto, limpeza e rotacao`() {
        var cents by mutableStateOf<Long?>(null)
        var erro by mutableStateOf<String?>(null)

        mostrar {
            Column(Modifier.padding(24.dp)) {
                CampoDePreco(
                    chave = "preco-teste",
                    rotulo = "Preço",
                    valorCents = cents,
                    onCentavosChange = { cents = it },
                    habilitado = true,
                    dica = "ex.: 22,00",
                    erro = erro,
                )
            }
        }

        assertTrue("campo de preço precisa de altura mínima 56 dp", campoPorRotulo("Preço").heightDp() >= 55.5f)
        mostra("ex.: 22,00")
        assertNull("dica cinza nunca é salva como preço", cents)
        focar("Preço")
        mostra("ex.: 22,00")

        val casos = listOf(
            "0,50" to ("0,50" to 50L),
            ",50" to ("0,50" to 50L),
            ".50" to ("0,50" to 50L),
            "18" to ("18" to 1_800L),
            "18,5" to ("18,5" to 1_850L),
            "18.00" to ("18.00" to 1_800L),
            "1.800" to ("1.800" to 180_000L),
            "1800" to ("1.800" to 180_000L),
            "1.800,5" to ("1.800,5" to 180_050L),
            "R$ 32" to ("32" to 3_200L),
        )
        for ((digitado, esperado) in casos) {
            digitar("Preço", "")
            teclar("Preço", digitado)
            assertEquals("texto para '$digitado'", esperado.first, valorDoCampo("Preço"))
            assertEquals("centavos para '$digitado'", esperado.second, cents)
        }

        // Acima de Cents.MAX é recusado; exatamente no teto é aceito.
        digitar("Preço", "32,00")
        digitar("Preço", "1000000,01")
        assertEquals(3_200L, cents)
        assertEquals("32,00", valorDoCampo("Preço"))

        digitar("Preço", "1000000,00")
        assertEquals(Cents.MAX, cents)

        // Apagar tudo devolve null.
        digitar("Preço", "")
        assertNull(cents)

        // Texto intermediário sobrevive à rotação.
        digitar("Preço", "30,")
        girar()
        assertEquals("30,", valorDoCampo("Preço"))

        erro = "Escreva o preço."
        settle()
        mostra("Escreva o preço.")
    }

    @Test
    fun `campo de preco vazio com dica nada mostra dica sem foco e aceita 0_50 tecla a tecla`() {
        var cents by mutableStateOf<Long?>(null)

        mostrar {
            Column(Modifier.padding(24.dp)) {
                CampoDePreco(
                    chave = "preco-acrescimo",
                    rotulo = "Valor a mais",
                    valorCents = cents,
                    onCentavosChange = { cents = it },
                    habilitado = true,
                    dica = "nada",
                )
            }
        }

        mostra("Valor a mais", "nada")
        assertEquals("", valorDoCampo("Valor a mais"))
        assertNull(cents)

        teclar("Valor a mais", "0,50")
        assertEquals("0,50", valorDoCampo("Valor a mais"))
        assertEquals(50L, cents)
    }

    @Test
    fun `botao tirar e faixa desfazer anunciam de quem e e executam acao`() {
        var tirou = 0
        var desfez = 0
        var habilitado by mutableStateOf(true)

        mostrar {
            Column(Modifier.padding(24.dp)) {
                BotaoTirar(nome = "Frango", habilitado = habilitado, onClick = { tirou++ })
                FaixaDesfazer(nome = "Frango", onDesfazer = { desfez++ })
            }
        }

        val botaoTirar = nodeWithDescription("Tirar Frango")
        assertTrue("Tirar precisa de 48 dp de altura", botaoTirar.heightDp() >= 47.5f)
        assertTrue("Tirar precisa de 48 dp de largura", botaoTirar.widthDp() >= 47.5f)
        tocar(botaoTirar, "Tirar Frango")
        assertEquals(1, tirou)

        habilitado = false
        settle()
        assertFalse(nodeWithDescription("Tirar Frango").isEnabled())

        mostra("Você tirou Frango.", "Desfazer")
        val botaoDesfazer = clickableWithText("Desfazer")
        assertTrue("Desfazer precisa de 48 dp", botaoDesfazer.heightDp() >= 47.5f)
        clicar("Desfazer")
        assertEquals(1, desfez)
    }

    @Test
    fun `contador respeita minimo e maximo e anuncia o alvo no leitor de tela`() {
        var valor by mutableIntStateOf(2)

        mostrar {
            Column(Modifier.padding(24.dp)) {
                Contador(
                    nome = "Grande",
                    valor = valor,
                    texto = "até $valor sabores",
                    minimo = 1,
                    maximo = 3,
                    habilitado = true,
                    onMudar = { valor = it },
                )
            }
        }

        mostra("Grande", "até 2 sabores")
        naoMostra("2")
        assertEquals("nome aparece uma vez só", 1, texts().count { it == "Grande" })
        val mais = nodeWithDescription("Aumentar Grande")
        val menos = nodeWithDescription("Diminuir Grande")
        assertTrue("botão + >= 48 dp", mais.widthDp() >= 47.5f && mais.heightDp() >= 47.5f)
        assertTrue("botão − >= 48 dp", menos.widthDp() >= 47.5f && menos.heightDp() >= 47.5f)

        tocar(mais, "+")
        assertEquals(3, valor)
        mostra("até 3 sabores")
        assertFalse("no máximo o + desliga", nodeWithDescription("Aumentar Grande").isEnabled())

        tocar(nodeWithDescription("Diminuir Grande"), "−")
        tocar(nodeWithDescription("Diminuir Grande"), "−")
        assertEquals(1, valor)
        assertFalse("no mínimo o − desliga", nodeWithDescription("Diminuir Grande").isEnabled())
    }

    @Test
    fun `contador nao parte palavra comprida em celular estreito com letra grande`() {
        mostrar(fontScale = 1.3f) {
            Column(Modifier.width(230.dp)) {
                Contador(
                    nome = "300 ml",
                    valor = 3,
                    texto = "3 acompanhamentos",
                    minimo = 1,
                    maximo = 5,
                    habilitado = true,
                    onMudar = {},
                )
            }
        }
        val no = textoSolto("3 acompanhamentos")
        val medidas = mutableListOf<TextLayoutResult>()
        no.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(medidas)
        val texto = medidas.single()
        val palavra = "3 ".length until "3 acompanhamentos".length
        assertEquals("a palavra fica numa linha só", texto.getLineForOffset(palavra.first), texto.getLineForOffset(palavra.last))
    }

    @Test
    fun `contador sem nome visivel preserva descricao e desce botoes quando nao cabe`() {
        var valor by mutableIntStateOf(1)

        mostrar(fontScale = 1f) {
            Column(Modifier.padding(24.dp)) {
                Contador(
                    nome = "sabores de Pequena",
                    valor = valor,
                    texto = if (valor == 1) "1 sabor" else "até $valor sabores",
                    minimo = 1,
                    maximo = 3,
                    habilitado = true,
                    onMudar = { valor = it },
                    comCartao = false,
                    mostrarNome = false,
                )
            }
        }

        mostra("1 sabor")
        naoMostra("sabores de Pequena", "1")
        tocar(nodeWithDescription("Aumentar sabores de Pequena"), "+")
        assertEquals(2, valor)
        mostra("até 2 sabores")
        assertTrue(nodeWithDescription("Diminuir sabores de Pequena").isEnabled())
        fechaHarness()

        // Nome comprido em letra grande: os botões descem para baixo do nome sem cortar.
        mostrar(fontScale = 1.3f) {
            Column(Modifier.padding(24.dp)) {
                Contador(
                    nome = "Tamanho superespecial",
                    valor = 2,
                    texto = "2 carnes",
                    minimo = 1,
                    maximo = 3,
                    habilitado = true,
                    onMudar = {},
                )
            }
        }

        val nomeNo = textoSolto("Tamanho superespecial")
        val menos = nodeWithDescription("Diminuir Tamanho superespecial")
        assertTrue(
            "quando não cabe ao lado, os botões descem para baixo do nome",
            menos.positionInRoot.y >= nomeNo.positionInRoot.y + nomeNo.size.height - 1f,
        )
        confereInteiro(nomeNo, "nome do contador em 1,3x")
    }

    /** Letra medida de verdade: sem isto o Robolectric conta cada letra estreita demais, e tudo cabe. */
    @Test
    fun `dois botoes marcam escolha e empilham quando nao cabem lado a lado`() {
        var escolhido by mutableStateOf<Int?>(null)

        mostrar(fontScale = 1f) {
            Column(Modifier.padding(24.dp)) {
                DoisBotoes(
                    primeiro = "Tenho",
                    segundo = "Não tenho",
                    escolhido = escolhido,
                    habilitado = true,
                    onEscolher = { escolhido = it },
                )
            }
        }

        val b0 = clickableWithText("Tenho")
        val b1 = clickableWithText("Não tenho")
        assertEquals("textos curtos em 1x ficam lado a lado", b0.boundsInRoot.top, b1.boundsInRoot.top, 2f)
        assertEquals("mesma largura lado a lado", b0.widthDp(), b1.widthDp(), 2f)
        assertTrue("altura >= 52 dp", b0.heightDp() >= 51.5f)

        clicar("Não tenho")
        assertEquals(1, escolhido)
        assertEquals(true, clickableWithText("Não tenho").config.getOrNull(SemanticsProperties.Selected))
        assertEquals(false, clickableWithText("Tenho").config.getOrNull(SemanticsProperties.Selected))

        clicar("Tenho")
        assertEquals(0, escolhido)
        fechaHarness()

        // Textos compridos com letra grande (1,3x em 360 dp): empilha sem cortar nem sobrepor.
        mostrar(fontScale = 1.3f) {
            Column(Modifier.padding(24.dp)) {
                DoisBotoes(
                    primeiro = "Cliente escolhe os itens",
                    segundo = "Já vem tudo montado",
                    escolhido = 0,
                    habilitado = true,
                    onEscolher = { escolhido = it },
                )
            }
        }

        val g0 = clickableWithText("Cliente escolhe os itens")
        val g1 = clickableWithText("Já vem tudo montado")
        assertTrue(
            "quando não cabe lado a lado, o segundo desce para baixo do primeiro",
            g1.boundsInRoot.top >= g0.boundsInRoot.bottom - 1f,
        )
    }

    @Test
    fun `tela de cadastro fixa topo e barra verde e bloqueia enquanto ocupado`() {
        var voltou = 0
        var salvou = 0
        var ocupado by mutableStateOf(false)

        mostrar(fontScale = 1.3f) {
            TelaDeCadastro(
                titulo = "Cadastrar prato",
                onVoltar = { voltou++ },
                botao = "Salvar",
                ocupado = ocupado,
                onBotao = { salvou++ },
            ) {
                repeat(20) { i -> Text("Linha $i") }
            }
        }

        assertTrue("título é heading", nodeWithText("Cadastrar prato").config.getOrNull(SemanticsProperties.Heading) != null)
        val topoAntes = nodeWithText("Cadastrar prato").boundsInRoot
        val botaoAntes = clickableWithText("Salvar").boundsInRoot
        assertTrue("botão verde >= 52 dp", clickableWithText("Salvar").heightDp() >= 51.5f)
        assertTrue("voltar >= 48 dp", nodeWithDescription("Voltar").heightDp() >= 47.5f)

        rolarLista(5_000f)
        assertEquals("topo fica parado ao rolar", topoAntes, nodeWithText("Cadastrar prato").boundsInRoot)
        assertEquals("barra verde fica parada ao rolar", botaoAntes, clickableWithText("Salvar").boundsInRoot)

        clicar("Salvar")
        assertEquals(1, salvou)
        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(2, voltou)

        ocupado = true
        settle()
        assertFalse(nodeWithText("Salvar").isEnabled())
        assertFalse(nodeWithDescription("Voltar").isEnabled())
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals("ocupado bloqueia voltar do Android", 2, voltou)
    }
}
