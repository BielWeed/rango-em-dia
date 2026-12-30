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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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

        mostra("Vem tudo", "Cliente escolhe", "Valor a mais")
        naoMostra("Quantos o cliente pode escolher?")
        assertTrue(rascunhoEstado.etapas.first { it.id == "et-acomp" }.vemTudo)

        clicar("Cliente escolhe")
        val etapaEscolhe = rascunhoEstado.etapas.first { it.id == "et-acomp" }
        assertFalse("Cliente escolhe desliga vemTudo", etapaEscolhe.vemTudo)
        assertTrue("Cliente escolhe liga etapa ativa", etapaEscolhe.ativa)
        mostra("Quantos o cliente pode escolher?")

        // Diminui o limite máximo pelo contador e confere no rascunho.
        val maxAntes = rascunhoEstado.etapas.first { it.id == "et-acomp" }.limite.max
        clicarContador("acompanhamentos", aumentar = false)
        assertEquals(maxAntes - 1, rascunhoEstado.etapas.first { it.id == "et-acomp" }.limite.max)

        // Voltar para "Vem tudo" esconde o contador de novo.
        clicar("Vem tudo")
        assertTrue(rascunhoEstado.etapas.first { it.id == "et-acomp" }.vemTudo)
        naoMostra("Quantos o cliente pode escolher?")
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
    fun pizzaMostraContadorNosTamanhosEAvisoDaMediaSoQuandoAceitaDoisSabores() {
        val passoTamanhos = PassoDaFicha.Tamanhos(etapaId = "et-tam", comPreco = false, saboresId = "et-sab")
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = passoTamanhos)

        mostra("1 sabor", "até 2 sabores", "Salvar")
        clicarContador("Pequena", aumentar = true)
        mostra("até 2 sabores")
        clicar("Salvar")
        assertEquals(1, salvou)
        val etapaSab = rascunhoEstado.etapas.first { it.id == "et-sab" }
        assertEquals(2, (etapaSab.limitePorTamanho["op-peq"] ?: etapaSab.limite).max)
        fechaHarness()

        // Sabores com tamanho aceitando 2+: mostra o aviso da média e um campo por tamanho.
        val aviso = "Metade de cada: o robô cobra a média. Uma de R$ 50 com uma de R$ 54 sai R$ 52."
        val passoSabores = PassoDaFicha.Sabores(etapaId = "et-sab", comPreco = true)
        abrir(rascunho = cardapioPizza(), itemId = "pizza", soUm = passoSabores)
        mostra(aviso, "Pequena", "Grande")
        fechaHarness()

        // Quando todos os tamanhos aceitam só 1 sabor, o aviso não aparece.
        val pizzaUmSabor = cardapioPizza().copy(
            etapas = cardapioPizza().etapas.map { e ->
                if (e.id == "et-sab") e.copy(limite = Limite(1, 1), limitePorTamanho = mapOf("op-peq" to Limite(1, 1), "op-grd" to Limite(1, 1)))
                else e
            },
        )
        abrir(rascunho = pizzaUmSabor, itemId = "pizza", soUm = passoSabores)
        naoMostra(aviso)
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
