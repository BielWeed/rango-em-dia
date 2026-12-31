package com.barberflow.app.restaurante.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.PassoDaFicha
import com.barberflow.app.cardapio.Quadro
import com.barberflow.app.cardapio.ResultadoDaFicha
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.aplicarLinhas
import com.barberflow.app.cardapio.comVemTudo
import com.barberflow.app.cardapio.linhasDaFicha
import com.barberflow.app.cardapio.novoDoQuadro
import com.barberflow.app.cardapio.passosDoItem
import com.barberflow.app.cardapio.textoDoPasso
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1000dp-xhdpi")
class PassosDoProdutoTest : ClientesHarness() {
    private var rascunhoEstado by mutableStateOf(cardapioMarmita())
    private var itemIdEstado by mutableStateOf("marmita")
    private var soUmEstado by mutableStateOf<PassoDaFicha?>(null)
    private var mudouEstado by mutableStateOf(false)
    private var ocupadoEstado by mutableStateOf(false)

    private var salvou = 0
    private var voltou = 0
    private var proximoId = 0
    private val mudancas = mutableListOf<CardapioDaCasa>()

    private fun abrir(
        rascunho: CardapioDaCasa = cardapioMarmita(),
        itemId: String = "marmita",
        soUm: PassoDaFicha? = null,
        mudou: Boolean = false,
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        rascunhoEstado = rascunho
        itemIdEstado = itemId
        soUmEstado = soUm
        mudouEstado = mudou
        ocupadoEstado = ocupado
        salvou = 0
        voltou = 0
        proximoId = 0
        mudancas.clear()
        mostrar(fontScale = escala) {
            PassosDoProduto(
                rascunho = rascunhoEstado,
                itemId = itemIdEstado,
                soUm = soUmEstado,
                mudou = mudouEstado,
                ocupado = ocupadoEstado,
                novoId = { "n-${++proximoId}" },
                onMudar = { atualizado ->
                    rascunhoEstado = atualizado
                    mudancas += atualizado
                },
                onSalvar = { salvou++ },
                onVoltar = { voltou++ },
            )
        }
    }

    private fun todosOsCamposEditaveis(): List<SemanticsNode> =
        roots().asReversed()
            .flatMap { it.walk().toList() }
            .filter { it.config.contains(SemanticsActions.SetText) }
            .sortedWith(compareBy<SemanticsNode> { it.positionInRoot.y }.thenBy { it.positionInRoot.x })

    private fun camposPorRotulo(rotulo: String): List<SemanticsNode> {
        val diretos = todosOsCamposEditaveis().filter { no ->
            no.walk().any { filho ->
                filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo }
            } || no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.contains(rotulo) }
        }
        if (diretos.isNotEmpty()) return diretos
        // Caso o rótulo fique num Text irmão acima do campo.
        val rotulos = allNodes()
            .filter { no -> no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
            .sortedWith(compareBy<SemanticsNode> { it.positionInRoot.y }.thenBy { it.positionInRoot.x })
        val editaveis = todosOsCamposEditaveis()
        return rotulos.mapNotNull { r ->
            val irmao = r.parent?.walk()?.firstOrNull { it.config.contains(SemanticsActions.SetText) }
            irmao ?: editaveis.firstOrNull { it.positionInRoot.y >= r.positionInRoot.y - 2f }
        }.distinctBy { it.id }
    }

    private fun digitarNoCampo(campo: SemanticsNode, valor: String) {
        check(campo.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "o campo recusou o texto '$valor'"
        }
        settle()
    }

    private fun digitarPorRotulo(rotulo: String, valor: String, indice: Int = 0) {
        val lista = camposPorRotulo(rotulo)
        assertTrue("esperava ao menos ${indice + 1} campos '$rotulo'; achou ${lista.size}", lista.size > indice)
        digitarNoCampo(lista[indice], valor)
    }

    private fun teclarPorRotulo(rotulo: String, teclas: String, indice: Int = 0) {
        for (tecla in teclas) {
            val lista = camposPorRotulo(rotulo)
            assertTrue("esperava ao menos ${indice + 1} campos '$rotulo'; achou ${lista.size}", lista.size > indice)
            check(lista[indice].config[SemanticsActions.InsertTextAtCursor].action!!.invoke(AnnotatedString(tecla.toString()))) {
                "o campo '$rotulo' recusou a tecla '$tecla'"
            }
            settle()
        }
    }

    private fun valorDoCampo(campo: SemanticsNode): String =
        campo.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun clicarTirar(nome: String) {
        val alvo = allNodes().firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) && (
                no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    .any { it.contains("Tirar", ignoreCase = true) && it.contains(nome, ignoreCase = true) } ||
                    no.walk().any { f ->
                        f.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                            .any { it.contains("Tirar", ignoreCase = true) && it.contains(nome, ignoreCase = true) }
                    }
                )
        } ?: error("nenhum botão Tirar para '$nome'; descrições=${descriptions()}")
        tocar(alvo, "Tirar $nome")
    }

    private fun clicarContador(nome: String, aumentar: Boolean) {
        val palavras = if (aumentar) listOf("aumentar", "mais", "+") else listOf("diminuir", "menos", "−", "-")
        val simbolos = if (aumentar) setOf("+") else setOf("−", "-")
        val clicaveis = allNodes().filter { it.config.contains(SemanticsActions.OnClick) }
        val porDescricao = clicaveis.firstOrNull { no ->
            val descs = no.walk().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().asSequence() }.toList()
            descs.any { d ->
                " $d".contains(" $nome", ignoreCase = true) && palavras.any { p -> d.contains(p, ignoreCase = true) }
            }
        }
        val alvo = porDescricao ?: clicaveis.firstOrNull { no ->
            no.walk().any { f -> f.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text in simbolos } }
        } ?: error("nenhum botão de contador ($nome, aumentar=$aumentar); descrições=${descriptions()}; textos=${texts()}")
        tocar(alvo, "contador $nome")
    }

    private fun rolavel(): SemanticsNode =
        allNodes().first {
            it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
        }

    private fun posicaoRolagem(): Float =
        rolavel().config[SemanticsProperties.VerticalScrollAxisRange].value()

    @Test
    fun voltarUmPassoComTextoEscritoPerguntaAntesDePerder() {
        var seq = 0
        val (comMarmita, idMarmita) = novoDoQuadro(cardapioBase(), "c1", Quadro.MARMITA) { "q-${++seq}" }
        val passos = passosDoItem(comMarmita, idMarmita)
        assertTrue("marmita precisa ter mais de um passo", passos.size >= 2)

        abrir(rascunho = comMarmita, itemId = idMarmita)

        // Passo 1: contagem, Nome no cardápio, preços e botão Continuar.
        mostra("Passo 1 de ${passos.size}", "Nome no cardápio", "Continuar")
        mostra(textoDoPasso(rascunhoEstado, passos.first()).pergunta)
        digitarPorRotulo("Nome no cardápio", "Marmita")
        val totalPrecos = camposPorRotulo("Preço").size
        assertTrue("esperava campos de preço nos tamanhos", totalPrecos > 0)
        repeat(totalPrecos) { i -> digitarPorRotulo("Preço", "${18 + i * 4},00", i) }
        clicar("Continuar")

        mostra("Passo 2 de ${passos.size}")

        // Sem nada escrito, volta direto.
        tocar(nodeWithDescription("Voltar"), "Voltar")
        naoMostra("Voltar sem guardar?")
        mostra("Passo 1 de ${passos.size}")
        clicar("Continuar")

        // Escrito e não guardado: pergunta, e "Continuar editando" fica no passo.
        val campo = todosOsCamposEditaveis().first()
        digitarNoCampo(campo, "Carne de panela")
        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Voltar sem guardar?", "O que você escreveu nesta tela vai sumir.")
        clicar("Continuar editando")
        mostra("Passo 2 de ${passos.size}")
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        clicar("Voltar")
        mostra("Passo 1 de ${passos.size}")
        assertEquals(0, voltou)
    }

    @Test
    fun fluxoDeMarmitaPercorreTodosOsPassosESalvaNoFim() {
        var seq = 0
        val (comMarmita, idMarmita) = novoDoQuadro(cardapioBase(), "c1", Quadro.MARMITA) { "q-${++seq}" }
        val passos = passosDoItem(comMarmita, idMarmita)
        assertTrue("marmita precisa ter mais de um passo", passos.size >= 2)

        abrir(rascunho = comMarmita, itemId = idMarmita)

        // Passo 1: contagem, Nome no cardápio, preços e botão Continuar.
        mostra("Passo 1 de ${passos.size}", "Nome no cardápio", "Continuar")
        mostra(textoDoPasso(rascunhoEstado, passos.first()).pergunta)
        digitarPorRotulo("Nome no cardápio", "Marmita")
        val totalPrecos = camposPorRotulo("Preço").size
        assertTrue("esperava campos de preço nos tamanhos", totalPrecos > 0)
        repeat(totalPrecos) { i -> digitarPorRotulo("Preço", "${18 + i * 4},00", i) }
        clicar("Continuar")

        // Percorre os passos intermediários até chegar ao último.
        for (i in 1 until passos.size) {
            mostra("Passo ${i + 1} de ${passos.size}")
            naoMostra("Nome no cardápio")
            if (i < passos.lastIndex) {
                mostra("Continuar")
                clicar("Continuar")
            }
        }

        // Último passo: botão "Salvar marmita" conclui e chama onSalvar.
        mostra("Salvar marmita")
        assertEquals(0, salvou)
        clicar("Salvar marmita")
        assertEquals(1, salvou)
        assertTrue("mudanças foram enviadas por onMudar", mudancas.isNotEmpty())
    }

    @Test
    fun acompanhamentosAlternaEntreVemTudoEClienteEscolheComContador() {
        val passoAcomp = PassoDaFicha.Opcoes(
            etapaId = "et-acomp",
            pago = false,
            podeVirTudo = true,
            podeNaoTer = false,
        )
        abrir(rascunho = cardapioMarmita(), itemId = "marmita", soUm = passoAcomp)

        mostra("Vem tudo", "Cliente escolhe", "+ Outro")
        naoMostra("Valor a mais", "Quantos o cliente pode escolher?")
        assertTrue(rascunhoEstado.etapas.first { it.id == "et-acomp" }.vemTudo)
        assertEquals("botão + Outro não pode duplicar", 1, texts().count { it == "+ Outro" })

        val ultimaOpcao = camposPorRotulo(textoDoPasso(cardapioMarmita(), passoAcomp).coluna).last()
        val botaoMais = clickableWithText("+ Outro")
        val botaoVemTudo = clickableWithText("Vem tudo")
        assertTrue(
            "+ Outro fica abaixo da lista de opções",
            botaoMais.positionInRoot.y >= ultimaOpcao.positionInRoot.y + ultimaOpcao.size.height - 1f,
        )
        assertTrue(
            "Vem tudo / Cliente escolhe ficam abaixo da lista e do botão + Outro",
            botaoVemTudo.positionInRoot.y >= botaoMais.positionInRoot.y + botaoMais.size.height - 1f,
        )

        clicar("Cliente escolhe")
        val etapaEscolhe = rascunhoEstado.etapas.first { it.id == "et-acomp" }
        assertFalse("Cliente escolhe desliga vemTudo", etapaEscolhe.vemTudo)
        assertTrue("Cliente escolhe liga etapa ativa", etapaEscolhe.ativa)
        mostra("Valor a mais", "Quantos o cliente pode escolher?")
        val botaoClienteEscolhe = clickableWithText("Cliente escolhe")
        val tituloQuantos = textoSolto("Quantos o cliente pode escolher?")
        assertTrue(
            "contador de quantos fica abaixo de Cliente escolhe",
            tituloQuantos.positionInRoot.y >= botaoClienteEscolhe.positionInRoot.y + botaoClienteEscolhe.size.height - 1f,
        )

        // Diminui o limite máximo pelo contador e confere no rascunho.
        val maxAntes = rascunhoEstado.etapas.first { it.id == "et-acomp" }.limite.max
        clicarContador("acompanhamentos", aumentar = false)
        assertEquals(maxAntes - 1, rascunhoEstado.etapas.first { it.id == "et-acomp" }.limite.max)

        // Voltar para "Vem tudo" esconde o contador e o "Valor a mais" de novo.
        clicar("Vem tudo")
        assertTrue(rascunhoEstado.etapas.first { it.id == "et-acomp" }.vemTudo)
        naoMostra("Valor a mais", "Quantos o cliente pode escolher?")
    }

    @Test
    fun vemTudoNaoLigaEnquantoHaValorAMaisEMostraAvisoSemPerderValor() {
        val passoAcomp = PassoDaFicha.Opcoes(
            etapaId = "et-acomp",
            pago = false,
            podeVirTudo = true,
            podeNaoTer = false,
        )
        abrir(rascunho = cardapioMarmita(), itemId = "marmita", soUm = passoAcomp)

        clicar("Cliente escolhe")
        digitarPorRotulo("Valor a mais", "3,00", indice = 0)
        assertEquals("3,00", valorDoCampo(camposPorRotulo("Valor a mais").first()))

        clicar("Vem tudo")
        assertFalse(
            "não liga Vem tudo enquanto alguma linha tem valor maior que zero",
            rascunhoEstado.etapas.first { it.id == "et-acomp" }.vemTudo,
        )
        mostra("Tire o valor a mais para usar Vem tudo.", "Valor a mais")
        assertEquals(
            "valor digitado não se perde ao recusar Vem tudo",
            "3,00",
            valorDoCampo(camposPorRotulo("Valor a mais").first()),
        )
        val botaoVemTudo = clickableWithText("Vem tudo")
        val aviso = textoSolto("Tire o valor a mais para usar Vem tudo.")
        assertTrue(
            "aviso fica abaixo dos botões Vem tudo / Cliente escolhe",
            aviso.positionInRoot.y >= botaoVemTudo.positionInRoot.y + botaoVemTudo.size.height - 1f,
        )

        digitarPorRotulo("Valor a mais", "", indice = 0)
        naoMostra("Tire o valor a mais para usar Vem tudo.")
        clicar("Vem tudo")
        assertTrue(rascunhoEstado.etapas.first { it.id == "et-acomp" }.vemTudo)
        naoMostra("Valor a mais", "Quantos o cliente pode escolher?", "Tire o valor a mais para usar Vem tudo.")
    }

    @Test
    fun bordaComPodeNaoTerEscondeLinhasEmNaoTenhoELigaEmTenho() {
        val passoBorda = PassoDaFicha.Opcoes(
            etapaId = "et-borda",
            pago = true,
            podeVirTudo = false,
            podeNaoTer = true,
        )
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = passoBorda)

        mostra("Não tenho", "Tenho", "Salvar")
        naoMostra("Valor a mais")
        assertFalse(rascunhoEstado.etapas.first { it.id == "et-borda" }.ativa)

        // Em "Não tenho", salvar passa direto sem exigir preço na borda.
        clicar("Salvar")
        assertEquals(1, salvou)
        fechaHarness()

        // Ao escolher "Tenho", liga a etapa e mostra as opções; sem preço, aplicarLinhas bloqueia o salvar.
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = passoBorda)
        clicar("Tenho")
        assertTrue(rascunhoEstado.etapas.first { it.id == "et-borda" }.ativa)
        mostra("Valor a mais")

        val erroEsperado = (aplicarLinhas(
            rascunhoEstado,
            passoBorda,
            linhasDaFicha(rascunhoEstado, passoBorda),
            novoId = { "x" },
            exigePrecoDoPago = true,
        ) as? ResultadoDaFicha.Falta)?.mensagem

        clicar("Salvar")
        if (erroEsperado != null) {
            mostra(erroEsperado)
            assertEquals("sem preço na borda paga não salva", 0, salvou)
            digitarPorRotulo("Valor a mais", "8,00")
            clicar("Salvar")
        }
        assertEquals(1, salvou)
        assertEquals(800L, rascunhoEstado.opcoes.first { it.id == "op-catupiry" }.precoCents)
    }

    @Test
    fun quantasMostraUmContadorPorTamanhoEAtualizaLimite() {
        val passoQuantas = PassoDaFicha.Quantas(etapaId = "et-carne")
        abrir(rascunho = cardapioMarmita(), itemId = "marmita", soUm = passoQuantas)

        mostra("P", "M", "G", "1 carne", "2 carnes", "Salvar")

        clicarContador("M", aumentar = true)
        val etapa = rascunhoEstado.etapas.first { it.id == "et-carne" }
        assertEquals(2, (etapa.limitePorTamanho["op-m"] ?: etapa.limite).max)
        clicar("Salvar")
        assertEquals(1, salvou)
    }

    @Test
    fun quantasDaMarmitaMostraCarneSemRepetirTamanhoENemAlterarEtapaMistura() {
        var seq = 0
        val (comMarmita, idMarmita) = novoDoQuadro(cardapioBase(), "c1", Quadro.MARMITA) { "q-${++seq}" }
        val passoQuantas = passosDoItem(comMarmita, idMarmita).filterIsInstance<PassoDaFicha.Quantas>().single()
        assertEquals("mistura", comMarmita.etapas.first { it.id == passoQuantas.etapaId }.nome)

        abrir(rascunho = comMarmita, itemId = idMarmita, soUm = passoQuantas)

        mostra("Quantas carnes o cliente escolhe?", "P", "M", "G", "1 carne", "2 carnes", "Salvar")
        naoMostra("1 mistura", "2 misturas", "1", "2")
        assertEquals("nome P não repete no cartão", 1, texts().count { it == "P" })
        assertEquals("nome M não repete no cartão", 1, texts().count { it == "M" })
        assertEquals("nome G não repete no cartão", 1, texts().count { it == "G" })

        val rotuloP = textoSolto("P")
        val menosP = nodeWithDescription("Diminuir P")
        val maisP = nodeWithDescription("Aumentar P")
        assertTrue("menos fica à direita de P", menosP.positionInRoot.x >= rotuloP.positionInRoot.x + rotuloP.size.width - 1f)
        assertTrue("mais fica à direita de menos", maisP.positionInRoot.x > menosP.positionInRoot.x)
        assertEquals("botões na mesma linha", menosP.positionInRoot.y, maisP.positionInRoot.y, 2f)

        clicarContador("M", aumentar = true)
        clicar("Salvar")
        assertEquals(1, salvou)
        val etapaSalva = rascunhoEstado.etapas.first { it.id == passoQuantas.etapaId }
        assertEquals("nome da etapa gravado no banco não muda", "mistura", etapaSalva.nome)
    }

    @Test
    fun pizzaMostraContadorNosTamanhosEAvisoDaMediaSoQuandoAceitaDoisSabores() {
        val passoTamanhos = PassoDaFicha.Tamanhos(etapaId = "et-tam", comPreco = false, saboresId = "et-sab")
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = passoTamanhos)

        mostra("1 sabor", "até 2 sabores", "Salvar")
        naoMostra("sabores de Pequena", "sabores de Grande")
        val menosPeq = nodeWithDescription("Diminuir sabores de Pequena")
        val maisPeq = nodeWithDescription("Aumentar sabores de Pequena")
        val textoPeq = textoSolto("1 sabor")
        assertTrue("texto do contador fica entre − e +", textoPeq.positionInRoot.x >= menosPeq.positionInRoot.x + menosPeq.size.width - 1f)
        assertTrue("botão + fica à direita do texto", maisPeq.positionInRoot.x >= textoPeq.positionInRoot.x + textoPeq.size.width - 1f)
        nodeWithDescription("Diminuir sabores de Grande")
        nodeWithDescription("Aumentar sabores de Grande")

        clicarContador("Pequena", aumentar = true)
        mostra("até 2 sabores")
        clicar("Salvar")
        assertEquals(1, salvou)
        val etapaSab = rascunhoEstado.etapas.first { it.id == "et-sab" }
        assertEquals(2, (etapaSab.limitePorTamanho["op-peq"] ?: etapaSab.limite).max)
        fechaHarness()

        // Caixa de salgados (com preço + sabores): também esconde "sabores de X" e mantém contentDescription.
        var seq = 0
        val (comCaixa, idCaixa) = novoDoQuadro(cardapioBase(), "c1", Quadro.SALGADOS, caixa = true) { "cx-${++seq}" }
        val passoCaixa = passosDoItem(comCaixa, idCaixa).filterIsInstance<PassoDaFicha.Tamanhos>().single()
        abrir(rascunho = comCaixa, itemId = idCaixa, soUm = passoCaixa)
        mostra("até 2 sabores", "até 3 sabores", "até 4 sabores")
        naoMostra("sabores de 25 unidades", "sabores de 50 unidades", "sabores de 100 unidades")
        nodeWithDescription("Diminuir sabores de 25 unidades")
        nodeWithDescription("Aumentar sabores de 25 unidades")
        fechaHarness()

        // Sabores com tamanho aceitando 2+: mostra o aviso da média e um campo por tamanho.
        val aviso = "Metade de cada: o robô cobra a média. Uma de R$ 50 com uma de R$ 54 sai R$ 52."
        val passoSabores = PassoDaFicha.Sabores(etapaId = "et-sab", comPreco = true)
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = passoSabores)
        mostra(aviso, "Com mais de um sabor, cobrar", "A média", "O mais caro", "Pequena", "Grande")
        val precos = rascunhoEstado.opcoes
        clicar("O mais caro")
        assertTrue(rascunhoEstado.itens.first { it.id == "pizza" }.saborMaisCaro)
        assertEquals("escolher como cobrar não mexe nos preços", precos, rascunhoEstado.opcoes)
        mostra("Metade de cada: o robô cobra o sabor mais caro. Uma de R$ 50 com uma de R$ 54 sai R$ 54.")
        naoMostra(aviso)
        clicar("A média")
        assertFalse(rascunhoEstado.itens.first { it.id == "pizza" }.saborMaisCaro)
        mostra(aviso)
        fechaHarness()

        // Quando todos os tamanhos aceitam só 1 sabor, o aviso não aparece.
        val pizzaUmSabor = cardapioPizza().copy(
            etapas = cardapioPizza().etapas.map { e ->
                if (e.id == "et-sab") e.copy(limite = Limite(1, 1), limitePorTamanho = mapOf("op-peq" to Limite(1, 1), "op-grd" to Limite(1, 1)))
                else e
            },
        )
        abrir(rascunho = pizzaUmSabor, itemId = "pizza", soUm = passoSabores)
        naoMostra(aviso, "A média", "O mais caro")
        mostra("Pequena", "Grande")
    }

    @Test
    fun tirarRemoveNaHoraEDesfazerDevolveALinhaNoLugar() {
        val passoCarnes = PassoDaFicha.Opcoes(
            etapaId = "et-carne",
            pago = false,
            podeVirTudo = false,
            podeNaoTer = false,
        )
        val coluna = textoDoPasso(cardapioMarmita(), passoCarnes).coluna
        abrir(rascunho = cardapioMarmita(), itemId = "marmita", soUm = passoCarnes)

        assertEquals(listOf("Frango", "Carne moída", "Bife"), camposPorRotulo(coluna).map(::valorDoCampo))

        clicarTirar("Carne moída")
        assertEquals(listOf("Frango", "Bife"), camposPorRotulo(coluna).map(::valorDoCampo))
        mostra("Desfazer")

        clicar("Desfazer")
        assertEquals(listOf("Frango", "Carne moída", "Bife"), camposPorRotulo(coluna).map(::valorDoCampo))
        naoMostra("Desfazer")
    }

    @Test
    fun soUmEscondeContagemENomeDoItemEVoltarDoAndroidVoltaUmPasso() {
        val passoTamanhos = PassoDaFicha.Tamanhos(etapaId = "et-tam", comPreco = true, saboresId = null)
        abrir(rascunho = cardapioMarmita(), itemId = "marmita", soUm = passoTamanhos)

        naoMostra("Nome no cardápio")
        assertFalse("com soUm não mostra contagem de passos", texts().any { it.startsWith("Passo ") })
        mostra("Salvar")

        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        fechaHarness()

        // Fluxo completo: Voltar do Android volta do passo 2 para o passo 1, e no passo 1 chama onVoltar.
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = null)
        val passos = passosDoItem(rascunhoEstado, "pizza")
        mostra("Passo 1 de ${passos.size}", "Nome no cardápio")
        clicar("Continuar")
        mostra("Passo 2 de ${passos.size}")
        naoMostra("Nome no cardápio")

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        mostra("Passo 1 de ${passos.size}", "Nome no cardápio")
        assertEquals(0, voltou)

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(1, voltou)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h480dp-xhdpi")
    fun erroDeAplicarLinhasApareceNoCampoCertoERolaAteEle() {
        val comprida = cardapioTamanhosComprido()
        val passo = PassoDaFicha.Tamanhos(etapaId = "et-tam", comPreco = true, saboresId = null)
        val esperado = aplicarLinhas(comprida, passo, linhasDaFicha(comprida, passo), { "x" }) as ResultadoDaFicha.Falta

        abrir(rascunho = comprida, itemId = "prato", soUm = passo)

        // Rola até o fim para esconder o primeiro tamanho (que está sem preço).
        repeat(6) { rolarLista(400f) }
        val rolagemAntes = posicaoRolagem()
        assertTrue("lista comprida precisa estar rolada para baixo; scroll=$rolagemAntes", rolagemAntes > 0f)

        clicar("Salvar")
        settle()
        mostra(esperado.mensagem)
        assertEquals("com erro não salva", 0, salvou)
        val rolagemDepois = posicaoRolagem()
        assertTrue(
            "a tela precisa rolar para cima até o campo com erro: antes=$rolagemAntes, depois=$rolagemDepois",
            rolagemDepois < rolagemAntes,
        )
    }

    @Test
    fun nomeNoCardapioVazioImpedeAvancarNoPrimeiroPasso() {
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = null)
        digitarPorRotulo("Nome no cardápio", "   ")
        clicar("Continuar")
        mostra("Coloque um nome.", "Passo 1 de 3")
        assertTrue(mudancas.isEmpty())
    }

    @Test
    fun girarCelularNoPassoTresPreservaOQueFoiDigitadoAindaNaoAplicado() {
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = null)
        val passos = passosDoItem(rascunhoEstado, "pizza")
        assertTrue("pizza precisa ter ao menos 3 passos", passos.size >= 3)

        // Avança do passo 1 (Tamanhos) para o passo 2 (Sabores).
        clicar("Continuar")
        mostra("Passo 2 de ${passos.size}")

        // Preenche preços dos sabores e avança para o passo 3 (Borda).
        repeat(camposPorRotulo("Pequena").size) { i -> digitarPorRotulo("Pequena", "35,00", i) }
        repeat(camposPorRotulo("Grande").size) { i -> digitarPorRotulo("Grande", "52,00", i) }
        clicar("Continuar")
        mostra("Passo 3 de ${passos.size}")

        val textoPasso3 = textoDoPasso(rascunhoEstado, passos[2])
        if (nodeWithTextOrNull("Tenho") != null) clicar("Tenho")
        clicar(textoPasso3.mais)

        val nomesAntes = camposPorRotulo(textoPasso3.coluna)
        digitarNoCampo(nomesAntes.last(), "Cheddar cremoso")
        val precosAntes = camposPorRotulo("Valor a mais")
        digitarNoCampo(precosAntes.last(), "9,50")
        assertFalse(
            "texto ainda não foi aplicado no rascunho",
            rascunhoEstado.lista.any { it.nome == "Cheddar cremoso" },
        )

        girar()

        mostra("Passo 3 de ${passos.size}")
        val nomesDepois = camposPorRotulo(textoPasso3.coluna)
        assertEquals("Cheddar cremoso", valorDoCampo(nomesDepois.last()))
        assertTrue(
            "preço digitado continua no campo após girar",
            valorDoCampo(camposPorRotulo("Valor a mais").last()).contains("9,50"),
        )
        assertFalse(
            "girar não aplica sozinho antes do Salvar",
            rascunhoEstado.lista.any { it.nome == "Cheddar cremoso" },
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun letraGrandeEm360x640EmpilhaCamposERespeitaToqueMinimoDe48dp() {
        val passoTam = PassoDaFicha.Tamanhos(etapaId = "et-tam", comPreco = true, saboresId = null)
        val colunaTam = textoDoPasso(cardapioMarmita(), passoTam).coluna
        abrir(rascunho = cardapioMarmita(), itemId = "marmita", soUm = passoTam, escala = 1.3f)

        val campoNome = camposPorRotulo(colunaTam).first()
        val campoPreco = camposPorRotulo("Preço").first()
        assertTrue(
            "em fontScale 1,3 o preço empilha abaixo do nome",
            campoPreco.positionInRoot.y >= campoNome.positionInRoot.y + campoNome.size.height - 1f,
        )
        for (no in tocaveis()) {
            assertTrue(
                "área de toque mínima de 48 dp em ${no.config}: veio ${no.heightDp()} dp",
                no.heightDp() >= 47.5f,
            )
        }
        fechaHarness()

        // Em Sabores com letra 1,3, os preços dos tamanhos empilham um abaixo do outro.
        val passoSab = PassoDaFicha.Sabores(etapaId = "et-sab", comPreco = true)
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = passoSab, escala = 1.3f)
        val peq = camposPorRotulo("Pequena").first()
        val grd = camposPorRotulo("Grande").first()
        assertTrue(
            "em fontScale 1,3 Grande empilha abaixo de Pequena",
            grd.positionInRoot.y >= peq.positionInRoot.y + peq.size.height - 1f,
        )
    }

    @Test
    fun sairSemNadaEscritoSaiDiretoEComTextoEscritoOuMudouPerguntaAntes() {
        val passoTamanhos = PassoDaFicha.Tamanhos(etapaId = "et-tam", comPreco = true, saboresId = null)
        abrir(rascunho = cardapioMarmita(), itemId = "marmita", soUm = passoTamanhos, mudou = false)

        // Sem nada escrito nem mudança no rascunho, volta direto sem perguntar.
        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        naoMostra("Sair sem salvar?")

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(2, voltou)
        naoMostra("Sair sem salvar?")

        // Escrever num campo sem salvar faz perguntar antes de sair.
        digitarPorRotulo("Preço", "20,00", indice = 0)
        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Sair sem salvar?", "As mudanças ainda não foram salvas.", "Continuar editando", "Sair")
        assertEquals(2, voltou)

        clicar("Continuar editando")
        naoMostra("Sair sem salvar?")
        assertEquals(2, voltou)

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        mostra("Sair sem salvar?")
        clicar("Sair")
        assertEquals(3, voltou)
        naoMostra("Sair sem salvar?")
        fechaHarness()

        // Mesmo sem texto digitado nesta tela, `mudou = true` também pergunta.
        abrir(rascunho = cardapioMarmita(), itemId = "marmita", soUm = passoTamanhos, mudou = true)
        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Sair sem salvar?")
        assertEquals(0, voltou)
        clicar("Sair")
        assertEquals(1, voltou)
        fechaHarness()

        // No passo 1 completo, sem digitar sai direto e alterando o nome do produto pergunta.
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = null, mudou = false)
        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        naoMostra("Sair sem salvar?")

        digitarPorRotulo("Nome no cardápio", "Pizza da casa")
        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Sair sem salvar?")
        assertEquals(1, voltou)
        clicar("Sair")
        assertEquals(2, voltou)
    }

    @Test
    fun ocupadoDesligaAcoesEVoltar() {
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = null, ocupado = true)

        assertFalse(nodeWithDescription("Voltar").isEnabled())
        assertFalse(nodeWithText("Continuar").isEnabled())
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(0, voltou)
        assertEquals(0, salvou)
        assertTrue(mudancas.isEmpty())
    }

    @Test
    fun opcoesNaoPagasMostramNadaSemZeroEPrecoObrigatorioMostraExemploSemSalvar() {
        val passoCarnes = PassoDaFicha.Opcoes(
            etapaId = "et-carne",
            pago = false,
            podeVirTudo = false,
            podeNaoTer = false,
        )
        val inicial = cardapioMarmita()
        abrir(rascunho = inicial, itemId = "marmita", soUm = passoCarnes)

        assertEquals(listOf("", "", ""), camposPorRotulo("Valor a mais").map(::valorDoCampo))
        naoMostra("0,00")
        mostra("nada")

        // Salvar sem mexer devolve o cardápio igual, preservando os 0L gravados.
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(inicial, rascunhoEstado)
        fechaHarness()

        // Digitar "0,50" tecla a tecla funciona e preserva o 0L das outras opções.
        abrir(rascunho = inicial, itemId = "marmita", soUm = passoCarnes)
        teclarPorRotulo("Valor a mais", "0,50", indice = 0)
        assertEquals("0,50", valorDoCampo(camposPorRotulo("Valor a mais").first()))
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(50L, rascunhoEstado.opcoes.first { it.id == "op-frango" }.precoCents)
        assertEquals(0L, rascunhoEstado.opcoes.first { it.id == "op-moida" }.precoCents)
        assertEquals(0L, rascunhoEstado.opcoes.first { it.id == "op-bife" }.precoCents)
        fechaHarness()

        // Preços obrigatórios vazios mostram "ex.: 22,00" e nunca salvam a dica.
        var seq = 0
        val (comMarmita, idMarmita) = novoDoQuadro(cardapioBase(), "c1", Quadro.MARMITA) { "m-${++seq}" }
        val passoTam = passosDoItem(comMarmita, idMarmita).first()
        abrir(rascunho = comMarmita, itemId = idMarmita, soUm = passoTam)
        mostra("ex.: 22,00")
        assertTrue(camposPorRotulo("Preço").all { valorDoCampo(it).isEmpty() })
        clicar("Salvar")
        assertEquals("dica ex.: 22,00 nunca conta como preço preenchido", 0, salvou)
        assertTrue(rascunhoEstado.opcoes.none { it.precoCents == 2_200L })
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h1000dp-xhdpi")
    fun nomesCompridosDoAcaiNaoCortamEm360dpENaoAceitamEnter() {
        conferirNomesCompridosDoAcai("360dp")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h1000dp-xhdpi")
    fun nomesCompridosDoAcaiNaoCortamEm411dp() {
        conferirNomesCompridosDoAcai("411dp")
    }

    private fun conferirNomesCompridosDoAcai(largura: String) {
        var seq = 0
        val (comAcai, idAcai) = novoDoQuadro(cardapioBase(), "c1", Quadro.ACAI) { "ac-${++seq}" }
        val passosOpcoes = passosDoItem(comAcai, idAcai).filterIsInstance<PassoDaFicha.Opcoes>()
        val passoAcomp = passosOpcoes.first { !it.pago }
        val passoAdic = passosOpcoes.first { it.pago }

        // Acompanhamentos do Açaí: "Leite condensado" ao lado de "Valor a mais".
        val colAcomp = textoDoPasso(comAcai, passoAcomp).coluna
        abrir(rascunho = comAcai, itemId = idAcai, soUm = passoAcomp, escala = 1f)
        val nomesAcomp = camposPorRotulo(colAcomp)
        val precosAcomp = camposPorRotulo("Valor a mais")
        assertEquals(nomesAcomp.size, precosAcomp.size)
        val idxLeite = nomesAcomp.indexOfFirst { valorDoCampo(it) == "Leite condensado" }
        assertTrue("esperava 'Leite condensado'", idxLeite >= 0)
        val campoLeite = nomesAcomp[idxLeite]
        val precoLeite = precosAcomp[idxLeite]
        assertTrue(
            "$largura: nome precisa ser mais largo que preço (${campoLeite.size.width} vs ${precoLeite.size.width})",
            campoLeite.size.width.toFloat() / precoLeite.size.width.toFloat() >= 1.25f,
        )
        val layoutLeite = layoutMedido(campoLeite)
        assertEquals("Leite condensado", layoutLeite.layoutInput.text.text)
        assertTrue("$largura: 'Leite condensado' em até 2 linhas (veio ${layoutLeite.lineCount})", layoutLeite.lineCount <= 2)
        confereInteiro(campoLeite, "$largura Leite condensado")

        // Botão Tirar fica alinhado ao meio da altura do campo.
        val botaoTirar = nodeWithDescription("Tirar Leite condensado")
        val centroCampo = campoLeite.positionInRoot.y + campoLeite.size.height / 2f
        val centroTirar = botaoTirar.positionInRoot.y + botaoTirar.size.height / 2f
        assertEquals("$largura: Tirar alinhado ao meio do campo", centroCampo, centroTirar, 4f)

        // Enter não entra no texto: quebra vira espaço.
        digitarNoCampo(campoLeite, "Creme\nde\navelã")
        assertEquals("Creme de avelã", valorDoCampo(camposPorRotulo(colAcomp)[idxLeite]))
        fechaHarness()

        // Adicionais do Açaí: "Creme de avelã" e "Chocolate granulado" ao lado de "Valor a mais".
        val colAdic = textoDoPasso(comAcai, passoAdic).coluna
        abrir(rascunho = comAcai, itemId = idAcai, soUm = passoAdic, escala = 1f)
        val nomesAdic = camposPorRotulo(colAdic)
        for (esperado in listOf("Creme de avelã", "Chocolate granulado")) {
            val campo = nomesAdic.firstOrNull { valorDoCampo(it) == esperado }
                ?: error("esperava '$esperado' em ${nomesAdic.map(::valorDoCampo)}")
            val layout = layoutMedido(campo)
            assertEquals(esperado, layout.layoutInput.text.text)
            assertTrue("$largura: '$esperado' em até 2 linhas (veio ${layout.lineCount})", layout.lineCount <= 2)
            confereInteiro(campo, "$largura $esperado")
        }
    }

    @Test
    fun opcoesPorTamanhoCriaEditaValidaBordaEPreservaAoSalvarSemMexer() {
        val passoCarnes = PassoDaFicha.Opcoes(
            etapaId = "et-carne",
            pago = false,
            podeVirTudo = false,
            podeNaoTer = false,
        )

        // (d) Abrir e salvar sem mexer devolve o cardápio igual.
        val inicial = cardapioMarmitaPorTamanho()
        abrir(rascunho = inicial, itemId = "marmita", soUm = passoCarnes)
        mostra("Valor a mais", "P", "G", "nada")
        assertEquals("5,00", valorDoCampo(camposPorRotulo("P")[0]))
        assertEquals("8,00", valorDoCampo(camposPorRotulo("G")[0]))
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals("salvar sem mexer mantém o cardápio igual", inicial, rascunhoEstado)
        assertTrue(mudancas.isEmpty())
        fechaHarness()

        // (b) Picanha +5/+8 aparece preenchida; mudar P para 10,00 grava 10/8.
        abrir(rascunho = inicial, itemId = "marmita", soUm = passoCarnes)
        assertEquals("5,00", valorDoCampo(camposPorRotulo("P")[0]))
        assertEquals("8,00", valorDoCampo(camposPorRotulo("G")[0]))
        digitarPorRotulo("P", "10,00", indice = 0)
        clicar("Salvar")
        assertEquals(1, salvou)
        val picanhaSalva = rascunhoEstado.opcoes.first { it.id == "op-picanha" }
        assertNull(picanhaSalva.precoCents)
        assertEquals(mapOf("op-p" to 1_000L, "op-g" to 800L), picanhaSalva.precoPorTamanho)
        fechaHarness()

        // (a) Carne nova com 8,00 no P e 9,00 no G é gravada com esses valores; tirar a última antiga não troca o modo.
        val soPicanha = inicial.copy(opcoes = inicial.opcoes.filterNot { it.id == "op-frango" })
        abrir(rascunho = soPicanha, itemId = "marmita", soUm = passoCarnes)
        clicar("+ Outra carne")
        digitarPorRotulo("Carne", "Alcatra", indice = 1)
        digitarPorRotulo("P", "8,00", indice = 1)
        digitarPorRotulo("G", "9,00", indice = 1)
        clicarTirar("Picanha")
        assertEquals("8,00", valorDoCampo(camposPorRotulo("P").single()))
        assertEquals("9,00", valorDoCampo(camposPorRotulo("G").single()))
        clicar("Salvar")
        assertEquals(1, salvou)
        val opAlcatra = rascunhoEstado.opcoes.first { op ->
            op.etapaId == "et-carne" && rascunhoEstado.lista.first { it.id == op.opcaoDaCasaId }.nome == "Alcatra"
        }
        assertNull(opAlcatra.precoCents)
        assertEquals(mapOf("op-p" to 800L, "op-g" to 900L), opAlcatra.precoPorTamanho)
        fechaHarness()

        // (c) Borda paga por tamanho: borda nova sem valor de um tamanho mostra erro no campo certo, e preenchida salva.
        val pizzaBordaPorTam = cardapioPizza().let { p ->
            p.copy(
                etapas = p.etapas.map { if (it.id == "et-borda") it.copy(ativa = true) else it },
                opcoes = p.opcoes.map { op ->
                    if (op.id == "op-catupiry") {
                        op.copy(precoCents = null, precoPorTamanho = mapOf("op-peq" to 500L, "op-grd" to 800L))
                    } else {
                        op
                    }
                },
            )
        }
        val passoBorda = PassoDaFicha.Opcoes(
            etapaId = "et-borda",
            pago = true,
            podeVirTudo = false,
            podeNaoTer = true,
        )
        abrir(rascunho = pizzaBordaPorTam, itemId = "pizza", soUm = passoBorda)
        assertEquals("5,00", valorDoCampo(camposPorRotulo("Pequena")[0]))
        assertEquals("8,00", valorDoCampo(camposPorRotulo("Grande")[0]))
        clicar("+ Outra borda")
        mostra("ex.: 5,00")
        digitarPorRotulo("Borda", "Cheddar", indice = 1)
        digitarPorRotulo("Pequena", "6,00", indice = 1)
        clicar("Salvar")

        val msgErro = "Quanto você cobra a mais por Cheddar (Grande)? Se não cobra, escreva 0."
        assertEquals("sem o valor da Grande não salva", 0, salvou)
        mostra(msgErro)
        assertEquals("erro aparece só no campo certo, sem duplicar no aviso geral", 1, texts().count { it == msgErro })
        val campoPequenaNova = camposPorRotulo("Pequena")[1]
        val campoGrandeNova = camposPorRotulo("Grande")[1]
        assertTrue(
            "erro pertence ao campo Grande",
            campoGrandeNova.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == msgErro },
        )
        assertFalse(
            "erro não vai para o campo Pequena",
            campoPequenaNova.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == msgErro },
        )
        val erroNo = textoSolto(msgErro)
        assertTrue("erro fica abaixo do topo do campo Grande", erroNo.positionInRoot.y > campoGrandeNova.positionInRoot.y)
        assertTrue("erro fica na coluna do campo Grande", erroNo.positionInRoot.x >= campoGrandeNova.positionInRoot.x - 2f)

        digitarPorRotulo("Grande", "9,00", indice = 1)
        naoMostra(msgErro)
        clicar("Salvar")
        assertEquals(1, salvou)
        val opCheddar = rascunhoEstado.opcoes.first { op ->
            op.etapaId == "et-borda" && rascunhoEstado.lista.first { it.id == op.opcaoDaCasaId }.nome == "Cheddar"
        }
        assertNull(opCheddar.precoCents)
        assertEquals(mapOf("op-peq" to 600L, "op-grd" to 900L), opCheddar.precoPorTamanho)
    }

    @Test
    fun vemTudoRecusaQuandoHaValorPorTamanhoMaiorQueZeroELiberaAoLimpar() {
        val base = cardapioMarmitaPorTamanho().let { c ->
            c.copy(
                etapas = c.etapas + Etapa("et-acomp", "marmita", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 2), ordem = 2),
                opcoes = c.opcoes + listOf(
                    OpcaoDaEtapa("op-arroz", "et-acomp", "c-arroz", precoCents = 0L, ordem = 0),
                    OpcaoDaEtapa(
                        id = "op-ovo",
                        etapaId = "et-acomp",
                        opcaoDaCasaId = "c-ovo",
                        precoCents = null,
                        precoPorTamanho = mapOf("op-p" to 0L, "op-g" to 300L),
                        ordem = 1,
                    ),
                ),
                lista = c.lista + listOf(OpcaoDaCasa("c-arroz", "Arroz"), OpcaoDaCasa("c-ovo", "Ovo")),
            )
        }
        val passoAcomp = PassoDaFicha.Opcoes(
            etapaId = "et-acomp",
            pago = false,
            podeVirTudo = true,
            podeNaoTer = false,
        )
        abrir(rascunho = base, itemId = "marmita", soUm = passoAcomp)

        assertEquals("3,00", valorDoCampo(camposPorRotulo("G")[1]))
        clicar("Vem tudo")
        assertFalse("não liga Vem tudo com valor > 0 por tamanho", rascunhoEstado.etapas.first { it.id == "et-acomp" }.vemTudo)
        mostra("Tire o valor a mais para usar Vem tudo.")

        digitarPorRotulo("G", "", indice = 1)
        naoMostra("Tire o valor a mais para usar Vem tudo.")
        clicar("Vem tudo")
        assertTrue("sem valor > 0 por tamanho libera Vem tudo", rascunhoEstado.etapas.first { it.id == "et-acomp" }.vemTudo)
    }

    @Test
    fun tamanhosNaoCortaLimiteDeSaboresNaoTocadoEGravaSoTocadosENovos() {
        val pizzaTresSabores = cardapioPizza().let { p ->
            p.copy(
                itens = p.itens.map { it.copy(ondeFicaOPreco = OndeFicaOPreco.TAMANHO) },
                etapas = p.etapas.map { e ->
                    if (e.id == "et-sab") {
                        e.copy(limitePorTamanho = mapOf("op-peq" to Limite(1, 1), "op-grd" to Limite(1, 4)))
                    } else {
                        e
                    }
                },
                opcoes = p.opcoes.map { op ->
                    when (op.id) {
                        "op-peq" -> op.copy(precoCents = 3_000L)
                        "op-grd" -> op.copy(precoCents = 5_000L)
                        else -> op
                    }
                } + OpcaoDaEtapa("op-portuguesa", "et-sab", "c-portuguesa", ordem = 2),
                lista = p.lista + OpcaoDaCasa("c-portuguesa", "Portuguesa"),
            )
        }
        val passoTamanhos = PassoDaFicha.Tamanhos(etapaId = "et-tam", comPreco = true, saboresId = "et-sab")

        // Mudar só o preço da Pequena não corta o limite "até 4" da Grande para 3.
        abrir(rascunho = pizzaTresSabores, itemId = "pizza", soUm = passoTamanhos)
        digitarPorRotulo("Preço", "35,00", indice = 0)
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(3_500L, rascunhoEstado.opcoes.first { it.id == "op-peq" }.precoCents)
        val sabDepoisPreco = rascunhoEstado.etapas.first { it.id == "et-sab" }
        assertEquals("limite da Grande não tocado continua até 4", Limite(1, 4), sabDepoisPreco.limitePorTamanho["op-grd"])
        assertEquals("limite da Pequena não tocado continua 1", Limite(1, 1), sabDepoisPreco.limitePorTamanho["op-peq"])
        val aposPreco = rascunhoEstado
        fechaHarness()

        // Tocar o contador da Pequena e criar um tamanho novo grava os dois sem cortar a Grande.
        abrir(rascunho = aposPreco, itemId = "pizza", soUm = passoTamanhos)
        clicarContador("Pequena", aumentar = true)
        clicar("+ Outro tamanho")
        digitarPorRotulo("Tamanho", "Família", indice = 2)
        digitarPorRotulo("Preço", "65,00", indice = 2)
        clicar("Salvar")
        assertEquals(1, salvou)
        val sabFinal = rascunhoEstado.etapas.first { it.id == "et-sab" }
        assertEquals("Pequena tocada grava 2 sabores", Limite(1, 2), sabFinal.limitePorTamanho["op-peq"])
        assertEquals("Grande não tocada segue com 4 sabores", Limite(1, 4), sabFinal.limitePorTamanho["op-grd"])
        val idFamilia = rascunhoEstado.opcoes.first { op ->
            op.etapaId == "et-tam" && rascunhoEstado.lista.first { it.id == op.opcaoDaCasaId }.nome == "Família"
        }.id
        assertNotNull("tamanho novo recebe limite de sabores", sabFinal.limitePorTamanho[idFamilia])
        assertEquals(3, sabFinal.limitePorTamanho[idFamilia]?.max)
    }

    @Test
    fun opcaoAntigaSemPrecoEmPerguntaNaoPagaMostraAvisoESomeAoEscreverZero() {
        val aviso = "Sem preço: o cliente não vê. Escreva 0 se não cobra a mais."
        val passoCarnes = PassoDaFicha.Opcoes(
            etapaId = "et-carne",
            pago = false,
            podeVirTudo = false,
            podeNaoTer = false,
        )

        // Preço único: Frango sem preço (null) mostra o aviso; Carne moída e Bife com 0L não mostram.
        val comAntigaSemPreco = cardapioMarmita().let { c ->
            c.copy(
                opcoes = c.opcoes.map { if (it.id == "op-frango") it.copy(precoCents = null, precoPorTamanho = emptyMap()) else it },
            )
        }
        abrir(rascunho = comAntigaSemPreco, itemId = "marmita", soUm = passoCarnes)
        mostra(aviso)
        assertEquals("aviso aparece só na opção sem preço, nunca nas com 0 gravado", 1, texts().count { it == aviso })
        val precoFrango = camposPorRotulo("Valor a mais")[0]
        val nomeMoida = camposPorRotulo("Carne")[1]
        val avisoNo = textoSolto(aviso)
        assertTrue("aviso fica abaixo do campo do Frango", avisoNo.positionInRoot.y >= precoFrango.positionInRoot.y + precoFrango.size.height - 1f)
        assertTrue("aviso fica acima da próxima opção", avisoNo.positionInRoot.y < nomeMoida.positionInRoot.y)

        // Salvar sem mexer mantém null.
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(comAntigaSemPreco, rascunhoEstado)
        assertNull(rascunhoEstado.opcoes.first { it.id == "op-frango" }.precoCents)
        fechaHarness()

        // Escrever 0 remove o aviso e grava 0L.
        abrir(rascunho = comAntigaSemPreco, itemId = "marmita", soUm = passoCarnes)
        digitarPorRotulo("Valor a mais", "0", indice = 0)
        naoMostra(aviso)
        clicar("Salvar")
        assertEquals(1, salvou)
        assertEquals(0L, rascunhoEstado.opcoes.first { it.id == "op-frango" }.precoCents)
        fechaHarness()

        // Por tamanho: Frango sem preço mostra aviso nos tamanhos P e G; escrever 0 nos dois some o aviso e grava 0L.
        val porTamSemPreco = cardapioMarmitaPorTamanho().let { c ->
            c.copy(
                opcoes = c.opcoes.map { if (it.id == "op-frango") it.copy(precoCents = null, precoPorTamanho = emptyMap()) else it },
            )
        }
        abrir(rascunho = porTamSemPreco, itemId = "marmita", soUm = passoCarnes)
        assertEquals("aviso aparece em P e G do Frango", 2, texts().count { it == aviso })
        digitarPorRotulo("P", "0", indice = 1)
        assertEquals("ainda falta o G do Frango", 1, texts().count { it == aviso })
        digitarPorRotulo("G", "0", indice = 1)
        naoMostra(aviso)
        clicar("Salvar")
        assertEquals(1, salvou)
        val frangoSalvo = rascunhoEstado.opcoes.first { it.id == "op-frango" }
        assertEquals(mapOf("op-p" to 0L, "op-g" to 0L), frangoSalvo.precoPorTamanho)
    }

    private fun cardapioMarmitaPorTamanho(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("c1", "Marmitas", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat1", "c1", "Marmitas", ordem = 0)),
        itens = listOf(Item("marmita", "cat1", "Marmita", ondeFicaOPreco = OndeFicaOPreco.TAMANHO, ordem = 0)),
        etapas = listOf(
            Etapa("et-tam", "marmita", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("et-carne", "marmita", TipoEtapa.ESCOLHA, "carne", Limite(1, 1), ordem = 1),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-p", "et-tam", "c-p", precoCents = 1_800L, ordem = 0),
            OpcaoDaEtapa("op-g", "et-tam", "c-g", precoCents = 2_600L, ordem = 1),
            OpcaoDaEtapa(
                id = "op-picanha",
                etapaId = "et-carne",
                opcaoDaCasaId = "c-picanha",
                precoCents = null,
                precoPorTamanho = mapOf("op-p" to 500L, "op-g" to 800L),
                ordem = 0,
            ),
            OpcaoDaEtapa("op-frango", "et-carne", "c-frango", precoCents = 0L, ordem = 1),
        ),
        lista = listOf(
            OpcaoDaCasa("c-p", "P"),
            OpcaoDaCasa("c-g", "G"),
            OpcaoDaCasa("c-picanha", "Picanha"),
            OpcaoDaCasa("c-frango", "Frango"),
        ),
    )

    private fun cardapioBase(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("c1", "Almoço", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat1", "c1", "Pratos", ordem = 0)),
    )

    private fun cardapioMarmita(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("c1", "Marmitas", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat1", "c1", "Marmitas", ordem = 0)),
        itens = listOf(Item("marmita", "cat1", "Marmita", ondeFicaOPreco = OndeFicaOPreco.TAMANHO, ordem = 0)),
        etapas = listOf(
            Etapa("et-tam", "marmita", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa(
                id = "et-carne",
                itemId = "marmita",
                tipo = TipoEtapa.ESCOLHA,
                nome = "carne",
                limite = Limite(1, 1),
                limitePorTamanho = mapOf("op-g" to Limite(1, 2)),
                ordem = 1,
            ),
            Etapa("et-acomp", "marmita", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ordem = 2),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-p", "et-tam", "c-p", precoCents = 1_800L, ordem = 0),
            OpcaoDaEtapa("op-m", "et-tam", "c-m", precoCents = 2_200L, ordem = 1),
            OpcaoDaEtapa("op-g", "et-tam", "c-g", precoCents = 2_600L, ordem = 2),
            OpcaoDaEtapa("op-frango", "et-carne", "c-frango", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-moida", "et-carne", "c-moida", precoCents = 0L, ordem = 1),
            OpcaoDaEtapa("op-bife", "et-carne", "c-bife", precoCents = 0L, ordem = 2),
            OpcaoDaEtapa("op-arroz", "et-acomp", "c-arroz", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-feijao", "et-acomp", "c-feijao", precoCents = 0L, ordem = 1),
            OpcaoDaEtapa("op-salada", "et-acomp", "c-salada", precoCents = 0L, ordem = 2),
        ),
        lista = listOf(
            OpcaoDaCasa("c-p", "P"),
            OpcaoDaCasa("c-m", "M"),
            OpcaoDaCasa("c-g", "G"),
            OpcaoDaCasa("c-frango", "Frango"),
            OpcaoDaCasa("c-moida", "Carne moída"),
            OpcaoDaCasa("c-bife", "Bife"),
            OpcaoDaCasa("c-arroz", "Arroz"),
            OpcaoDaCasa("c-feijao", "Feijão"),
            OpcaoDaCasa("c-salada", "Salada"),
        ),
    ).comVemTudo("et-acomp", true)

    private fun cardapioPizza(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("c1", "Pizzas", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat1", "c1", "Pizzas", ordem = 0)),
        itens = listOf(Item("pizza", "cat1", "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES, ordem = 0)),
        etapas = listOf(
            Etapa("et-tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa(
                id = "et-sab",
                itemId = "pizza",
                tipo = TipoEtapa.SABORES,
                nome = "sabores",
                limite = Limite(1, 1),
                limitePorTamanho = mapOf("op-peq" to Limite(1, 1), "op-grd" to Limite(1, 2)),
                ordem = 1,
            ),
            Etapa("et-borda", "pizza", TipoEtapa.ESCOLHA, "borda", Limite(0, 1), ordem = 2, ativa = false),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-peq", "et-tam", "c-peq", ordem = 0),
            OpcaoDaEtapa("op-grd", "et-tam", "c-grd", ordem = 1),
            OpcaoDaEtapa("op-calabresa", "et-sab", "c-calabresa", ordem = 0),
            OpcaoDaEtapa("op-mucarela", "et-sab", "c-mucarela", ordem = 1),
            OpcaoDaEtapa("op-catupiry", "et-borda", "c-catupiry", precoCents = null, ordem = 0),
        ),
        lista = listOf(
            OpcaoDaCasa("c-peq", "Pequena"),
            OpcaoDaCasa("c-grd", "Grande"),
            OpcaoDaCasa("c-calabresa", "Calabresa"),
            OpcaoDaCasa("c-mucarela", "Muçarela"),
            OpcaoDaCasa("c-catupiry", "Catupiry"),
        ),
    )

    private fun cardapioTamanhosComprido(): CardapioDaCasa {
        val opcoes = (1..10).map { i ->
            OpcaoDaEtapa("op-t$i", "et-tam", "c-t$i", precoCents = if (i == 1) null else 2_000L, ordem = i - 1)
        }
        val lista = (1..10).map { i -> OpcaoDaCasa("c-t$i", "Tamanho $i") }
        return CardapioDaCasa(
            cardapios = listOf(Cardapio("c1", "Pratos", TipoCardapio.PRINCIPAL, ordem = 0)),
            categorias = listOf(Categoria("cat1", "c1", "Pratos", ordem = 0)),
            itens = listOf(Item("prato", "cat1", "Prato", ondeFicaOPreco = OndeFicaOPreco.TAMANHO, ordem = 0)),
            etapas = listOf(Etapa("et-tam", "prato", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0)),
            opcoes = opcoes,
            lista = lista,
        )
    }
}
