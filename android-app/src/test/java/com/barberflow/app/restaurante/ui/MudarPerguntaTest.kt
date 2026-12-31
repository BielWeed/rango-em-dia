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
import com.barberflow.app.cardapio.Cents
import com.barberflow.app.cardapio.Defeito
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.Problema
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1000dp-xhdpi")
class MudarPerguntaTest : ClientesHarness() {
    private var rascunhoEstado by mutableStateOf(cardapioPizza())
    private var etapaIdEstado by mutableStateOf("et-p-sab")
    private var ocupadoEstado by mutableStateOf(false)
    private var prontos = 0
    private var proximoId = 0
    private val mudancas = mutableListOf<CardapioDaCasa>()

    private fun abrir(
        rascunho: CardapioDaCasa = cardapioPizza(),
        etapaId: String = "et-p-sab",
        ocupado: Boolean = false,
        escala: Float? = null,
    ) {
        rascunhoEstado = rascunho
        etapaIdEstado = etapaId
        ocupadoEstado = ocupado
        prontos = 0
        proximoId = 0
        mudancas.clear()
        mostrar(fontScale = escala) {
            MudarPergunta(
                rascunho = rascunhoEstado,
                etapaId = etapaIdEstado,
                ocupado = ocupadoEstado,
                novoId = { "novo-${++proximoId}" },
                onMudar = { atualizado ->
                    val graves = conferir(atualizado).filter {
                        it.defeito == Defeito.REFERENCIA_QUEBRADA || it.defeito == Defeito.PRECO_EM_DOIS_LUGARES
                    }
                    assertEquals("mudança gerou problema grave: $graves", emptyList<Problema>(), graves)
                    rascunhoEstado = atualizado
                    mudancas += atualizado
                },
                onPronto = { prontos++ },
            )
        }
    }

    private fun rolarAteTexto(texto: String) {
        var tentativas = 0
        while (nodeWithTextOrNull(texto) == null && tentativas++ < 10) {
            rolarLista(500f)
        }
    }

    private fun rolarAteDescricao(descricao: String) {
        var tentativas = 0
        while (nodeWithDescriptionOrNull(descricao) == null && tentativas++ < 10) {
            rolarLista(500f)
        }
    }

    private fun campoPorRotulo(rotulo: String): SemanticsNode {
        if (nodeWithTextOrNull(rotulo) == null) rolarAteTexto(rotulo)
        return roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.contains(SemanticsActions.SetText) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("nenhum campo '$rotulo' na tela; textos: ${texts()}")
    }

    private fun campoPorDescricao(descricao: String): SemanticsNode {
        if (nodeWithDescriptionOrNull(descricao) == null) rolarAteDescricao(descricao)
        return roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { no ->
            no.config.contains(SemanticsActions.SetText) && (
                no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == descricao } ||
                    no.walk().any { f -> f.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == descricao } }
                )
        } ?: nodeWithDescription(descricao).walk().firstOrNull { it.config.contains(SemanticsActions.SetText) }
            ?: error("nenhum campo com descrição '$descricao'; descrições: ${descriptions()}")
    }

    private fun digitarPorRotulo(rotulo: String, valor: String) {
        check(campoPorRotulo(rotulo).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "campo '$rotulo' recusou '$valor'"
        }
        settle()
    }

    private fun digitarPorDescricao(descricao: String, valor: String) {
        check(campoPorDescricao(descricao).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) {
            "campo '$descricao' recusou '$valor'"
        }
        settle()
    }

    private fun valorDoCampoPorDescricao(descricao: String): String =
        campoPorDescricao(descricao).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun opcaoAtual(id: String): OpcaoDaEtapa =
        rascunhoEstado.opcoes.first { it.id == id }

    private fun etapaAtual(id: String): Etapa =
        rascunhoEstado.etapas.first { it.id == id }

    @Test
    fun `flavor price by size writes only to that option and size and rejects value above Cents MAX`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")

        mostra("Sabores", "Pizza", "Quantas o cliente escolhe", "Opções", "Calabresa", "Portuguesa", "Pronto")
        assertTrue(
            "título precisa ser heading",
            nodeWithText("Sabores").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertTrue(
            "Opções precisa ser heading",
            nodeWithText("Opções").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertTrue("voltar >= 48 dp", nodeWithDescription("Voltar").heightDp() >= 47.5f)
        assertTrue("pronto >= 56 dp", clickableWithText("Pronto").heightDp() >= 55.5f)
        assertTrue("menu mais >= 48 dp", nodeWithDescription("Mais opções de Calabresa").heightDp() >= 47.5f)

        // Altera apenas Calabresa Grande.
        digitarPorDescricao("Preço de Calabresa, Grande", "52,50")

        val calabresa = opcaoAtual("op-p-calabresa")
        val portuguesa = opcaoAtual("op-p-portuguesa")
        assertEquals(5_250L, calabresa.precoPorTamanho["op-p-grande"])
        assertEquals(2_800L, calabresa.precoPorTamanho["op-p-broto"])
        assertNull("sabor com tamanho nunca grava precoCents geral", calabresa.precoCents)
        assertEquals(
            "digitar numa opção não mexe em outra",
            mapOf("op-p-broto" to 3_200L, "op-p-grande" to 5_600L),
            portuguesa.precoPorTamanho,
        )

        // Acima de Cents.MAX não é aceito no campo nem gravado.
        val mudancasAntes = mudancas.size
        digitarPorDescricao("Preço de Calabresa, Grande", "1000000,01")
        assertEquals(mudancasAntes, mudancas.size)
        assertEquals(5_250L, opcaoAtual("op-p-calabresa").precoPorTamanho["op-p-grande"])
        assertEquals("52,50", valorDoCampoPorDescricao("Preço de Calabresa, Grande"))

        // Valor exatamente no teto (Cents.MAX) é aceito.
        digitarPorDescricao("Preço de Calabresa, Grande", "1000000,00")
        assertEquals(Cents.MAX, opcaoAtual("op-p-calabresa").precoPorTamanho["op-p-grande"])
    }

    /** Uma tecla por vez, no cursor, como o teclado do celular. */
    private fun teclar(descricao: String, teclas: String) {
        for (tecla in teclas) {
            check(campoPorDescricao(descricao).config[SemanticsActions.InsertTextAtCursor].action!!.invoke(AnnotatedString(tecla.toString()))) {
                "campo '$descricao' recusou a tecla '$tecla'"
            }
            settle()
        }
    }

    @Test
    fun `typing key by key records what the field shows`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")
        val campo = "Preço de Calabresa, Grande"
        // digitado -> (o que o campo mostra, o que grava)
        val casos = listOf(
            ",50" to ("0,50" to 50L),
            ".50" to ("0,50" to 50L),
            "0,5" to ("0,5" to 50L),
            "18" to ("18" to 1_800L),
            "18,5" to ("18,5" to 1_850L),
            "18.00" to ("18.00" to 1_800L),
            "1.80" to ("1.80" to 180L),
            "1.800" to ("1.800" to 180_000L),
            "1800" to ("1.800" to 180_000L),
            "1.800,5" to ("1.800,5" to 180_050L),
            "18,000" to ("18,00" to 1_800L),
            "R$ 18" to ("18" to 1_800L),
        )
        for ((digitado, esperado) in casos) {
            digitarPorDescricao(campo, "")
            teclar(campo, digitado)
            assertEquals("campo depois de '$digitado'", esperado.first, valorDoCampoPorDescricao(campo))
            assertEquals("gravado depois de '$digitado'", esperado.second, opcaoAtual("op-p-calabresa").precoPorTamanho["op-p-grande"])
        }

        for ((colado, centavos) in listOf(",50" to 50L, ".50" to 50L, "R$ 1.800" to 180_000L)) {
            digitarPorDescricao(campo, "")
            digitarPorDescricao(campo, colado)
            assertEquals("gravado depois de colar '$colado'", centavos, opcaoAtual("op-p-calabresa").precoPorTamanho["op-p-grande"])
        }
    }

    @Test
    fun `renaming an option keeps its prices and refuses a repeated name`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")
        val antes = opcaoAtual("op-p-calabresa")
        tocar(nodeWithDescription("Mais opções de Calabresa"), "menu")
        clicar("Mudar nome")
        digitarPorRotulo("Nome", "portuguesa")
        clicar("Salvar")
        mostra("Já existe nesta pergunta.")
        digitarPorRotulo("Nome", "Calabresa da casa")
        clicar("Salvar")
        mostra("Calabresa da casa")
        assertEquals(antes, opcaoAtual("op-p-calabresa"))
    }

    @Test
    fun `what the client can take out of a flavor is edited on the option`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")
        tocar(nodeWithDescription("Mais opções de Calabresa"), "menu")
        clicar("O cliente pode tirar")
        digitarPorRotulo("Novo ingrediente", "Azeitona")
        clicar("Pronto")
        val daCasa = opcaoAtual("op-p-calabresa").opcaoDaCasaId
        assertTrue("Pronto não perde o que foi digitado", rascunhoEstado.lista.first { it.id == daCasa }.retiraveis.any { it.nome == "Azeitona" })
        assertEquals("a pergunta segue aberta", 0, prontos)
    }

    /** Marmita: a mistura de segunda não é a de quarta. */
    @Test
    fun `an option can be offered only on some days`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")
        tocar(nodeWithDescription("Mais opções de Calabresa"), "menu")
        clicar("Dias em que tem")
        for (dia in listOf("Terça", "Quinta", "Sexta", "Sábado", "Domingo")) clicar(dia)
        clicar("Pronto")
        val daCasa = opcaoAtual("op-p-calabresa").opcaoDaCasaId
        assertEquals(setOf(1, 3), rascunhoEstado.lista.first { it.id == daCasa }.dias.iso)
        mostra("Só segunda e quarta")
        assertEquals("a pergunta segue aberta", 0, prontos)
    }

    @Test
    fun `a flavor goes to a group and leaves it`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")
        for ((escrito, esperado) in listOf(" Doces " to "Doces", " " to null)) {
            tocar(nodeWithDescription("Mais opções de Calabresa"), "menu")
            clicar("Grupo")
            digitarPorRotulo("Nome", escrito)
            clicar("Salvar")
            assertEquals(esperado, opcaoAtual("op-p-calabresa").grupo)
        }
    }

    @Test
    fun `optional question can be turned off and on again`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-borda")
        rolarAteTexto("Desligar pergunta")
        clicar("Desligar pergunta")
        assertFalse(etapaAtual("et-p-borda").ativa)
        rolarLista(-5000f)
        clicar("Ligar pergunta")
        assertTrue(etapaAtual("et-p-borda").ativa)
    }

    @Test
    fun `alcohol mark on an option is saved and typed option is not lost on pronto`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-borda")
        tocar(nodeWithDescription("Mais opções de Borda de requeijão"), "menu")
        clicar("Tem álcool (+18)")
        val daCasa = opcaoAtual("op-p-requeijao").opcaoDaCasaId
        assertTrue(rascunhoEstado.lista.first { it.id == daCasa }.alcool)
        digitarPorRotulo("Nova opção", "Borda de alho")
        clicar("Pronto")
        assertEquals("fica na tela: falta o preço", 0, prontos)
        assertTrue(rascunhoEstado.lista.any { it.nome == "Borda de alho" })
        clicar("Pronto")
        assertEquals(1, prontos)
    }

    @Test
    fun `clearing price field writes null and shows missing price warning`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")

        digitarPorDescricao("Preço de Calabresa, Grande", "")

        val calabresa = opcaoAtual("op-p-calabresa")
        assertNull("campo limpo grava null, nunca zero", calabresa.precoPorTamanho["op-p-grande"])
        assertEquals(2_800L, calabresa.precoPorTamanho["op-p-broto"])
        mostra("Falta o preço")
    }

    @Test
    fun `sem custo writes zero and clearing choice price shows warning again`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-borda")

        mostra("Borda", "Sem preço, não aparece")
        tocar(nodeWithDescription("Sem custo para Borda de requeijão"), "Sem custo para Borda de requeijão")

        assertEquals(0L, opcaoAtual("op-p-requeijao").precoCents)
        assertNull("outra borda continua vazia", opcaoAtual("op-p-cheddar").precoCents)
        assertEquals("0,00", valorDoCampoPorDescricao("Acréscimo de Borda de requeijão"))
        mostra("Sem custo")
        assertNull(
            "botão Sem custo some quando preenchido",
            nodeWithDescriptionOrNull("Sem custo para Borda de requeijão"),
        )

        // Limpar volta para null e reexibe o botão Sem custo.
        digitarPorDescricao("Acréscimo de Borda de requeijão", "")
        assertNull(opcaoAtual("op-p-requeijao").precoCents)
        nodeWithDescription("Sem custo para Borda de requeijão")
    }

    @Test
    fun `choice surcharge by size turns on and off cleanly`() {
        val base = cardapioPizza()
        val comGeral = base.copy(
            opcoes = base.opcoes.map { if (it.id == "op-p-requeijao") it.copy(precoCents = 800L) else it },
        )
        abrir(rascunho = comGeral, etapaId = "et-p-borda")

        val chave = clickableWithText("Acréscimo muda com o tamanho")
        assertEquals(Role.Switch, chave.role())
        assertEquals(ToggleableState.Off, chave.config.getOrNull(SemanticsProperties.ToggleableState))

        // Liga: o preço que já existia vai para cada tamanho, e abre um campo por tamanho.
        clicar("Acréscimo muda com o tamanho")
        assertEquals(
            ToggleableState.On,
            clickableWithText("Acréscimo muda com o tamanho").config.getOrNull(SemanticsProperties.ToggleableState),
        )
        assertNull("ligar por tamanho limpa o geral", opcaoAtual("op-p-requeijao").precoCents)
        assertEquals(mapOf("op-p-broto" to 800L, "op-p-grande" to 800L), opcaoAtual("op-p-requeijao").precoPorTamanho)

        digitarPorDescricao("Acréscimo de Borda de requeijão, Broto", "6,00")
        digitarPorDescricao("Acréscimo de Borda de requeijão, Grande", "10,00")
        assertEquals(
            mapOf("op-p-broto" to 600L, "op-p-grande" to 1_000L),
            opcaoAtual("op-p-requeijao").precoPorTamanho,
        )
        assertNull(opcaoAtual("op-p-requeijao").precoCents)

        // Desliga com preços diferentes: pergunta antes, porque um deles some. Só então volta ao campo único, vazio.
        clicar("Acréscimo muda com o tamanho")
        mostra("Usar um acréscimo só?")
        assertEquals("nada muda antes do sim", 2, opcaoAtual("op-p-requeijao").precoPorTamanho.size)
        clicar("Usar um só")
        assertEquals(
            ToggleableState.Off,
            clickableWithText("Acréscimo muda com o tamanho").config.getOrNull(SemanticsProperties.ToggleableState),
        )
        assertNull(opcaoAtual("op-p-requeijao").precoCents)
        assertEquals(emptyMap<String, Long>(), opcaoAtual("op-p-requeijao").precoPorTamanho)
        assertEquals("", valorDoCampoPorDescricao("Acréscimo de Borda de requeijão"))
    }

    @Test
    fun `plus and minus respect one and option count and minimum never exceeds maximum`() {
        val base = cardapioMarmita()
        val comMinAlto = base.copy(
            etapas = base.etapas.map {
                if (it.id == "et-m-aco") it.copy(limite = Limite(2, 2)) else it
            },
        )
        abrir(rascunho = comMinAlto, etapaId = "et-m-aco")

        // Acompanhamentos tem 3 opções (Arroz, Feijão, Farofa), começa em 2.
        val mais = nodeWithDescription("Aumentar até quantas")
        val menos = nodeWithDescription("Diminuir até quantas")
        assertTrue("botão + >= 48 dp", mais.heightDp() >= 47.5f && mais.widthDp() >= 47.5f)
        assertTrue("botão - >= 48 dp", menos.heightDp() >= 47.5f && menos.widthDp() >= 47.5f)

        tocar(mais, "+")
        assertEquals(Limite(2, 3), etapaAtual("et-m-aco").limite)
        assertFalse("no total de opções, + fica desligado", nodeWithDescription("Aumentar até quantas").isEnabled())

        tocar(nodeWithDescription("Diminuir até quantas"), "-")
        assertEquals(Limite(2, 2), etapaAtual("et-m-aco").limite)

        tocar(nodeWithDescription("Diminuir até quantas"), "-")
        assertEquals("mínimo nunca passa do máximo", Limite(1, 1), etapaAtual("et-m-aco").limite)
        assertFalse("no 1, - fica desligado", nodeWithDescription("Diminuir até quantas").isEnabled())
    }

    @Test
    fun `required switch toggles minimum between zero and one on choice and hides on flavors`() {
        abrir(rascunho = cardapioMarmita(), etapaId = "et-m-aco")

        val obrigatoria = clickableWithText("Obrigatória")
        assertEquals(Role.Switch, obrigatoria.role())
        assertEquals(ToggleableState.Off, obrigatoria.config.getOrNull(SemanticsProperties.ToggleableState))

        clicar("Obrigatória")
        assertEquals(1, etapaAtual("et-m-aco").limite.min)
        assertEquals(
            ToggleableState.On,
            clickableWithText("Obrigatória").config.getOrNull(SemanticsProperties.ToggleableState),
        )

        clicar("Obrigatória")
        assertEquals(0, etapaAtual("et-m-aco").limite.min)
        fechaHarness()

        // Em Sabores não aparece a chave Obrigatória.
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")
        naoMostra("Obrigatória")
    }

    @Test
    fun `limit by size writes limitePorTamanho and turning off clears the map`() {
        abrir(rascunho = cardapioMarmita(), etapaId = "et-m-aco")

        assertEquals(emptyMap<String, Limite>(), etapaAtual("et-m-aco").limitePorTamanho)
        clicar("Muda com o tamanho")

        val etapaLigada = etapaAtual("et-m-aco")
        assertEquals(setOf("op-m-p", "op-m-g"), etapaLigada.limitePorTamanho.keys)
        mostra("Até quantas em P", "Até quantas em G")

        tocar(nodeWithDescription("Diminuir até quantas em P"), "Diminuir P")
        assertEquals(2, etapaAtual("et-m-aco").limitePorTamanho["op-m-p"]?.max)
        assertEquals(3, etapaAtual("et-m-aco").limitePorTamanho["op-m-g"]?.max)

        clicar("Muda com o tamanho")
        assertEquals(emptyMap<String, Limite>(), etapaAtual("et-m-aco").limitePorTamanho)
        naoMostra("Até quantas em P", "Até quantas em G")
    }

    @Test
    fun `adding reuses house list via suggestions and refuses duplicates`() {
        val base = cardapioMarmita()
        val outro = base.itens.first().copy(id = "it-outro", nome = "Prato do dia")
        val etapaDoOutro = base.etapas.first { it.id == "et-m-aco" }.copy(id = "et-outro", itemId = "it-outro")
        val doOutro = listOf("c-salada", "c-sopa", "c-suco", "c-sorvete", "c-salsicha").map { OpcaoDaEtapa("op-$it", "et-outro", it, precoCents = 0L) }
        // A sugestão é do que a casa usa em outro produto: o que foi apagado de todos não volta.
        val comMaisNaLista = base.copy(
            itens = base.itens + outro, etapas = base.etapas + etapaDoOutro, opcoes = base.opcoes + doOutro,
            lista = base.lista + listOf(
                OpcaoDaCasa("c-salada", "Salada"),
                OpcaoDaCasa("c-sopa", "Sopa"),
                OpcaoDaCasa("c-suco", "Suco"),
                OpcaoDaCasa("c-sorvete", "Sorvete"),
                OpcaoDaCasa("c-salsicha", "Salsicha"),
            ),
        )
        abrir(rascunho = comMaisNaLista, etapaId = "et-m-aco")

        rolarAteTexto("Nova opção")
        digitarPorRotulo("Nova opção", "s")

        // No máximo 4 sugestões e nunca uma opção que já está na pergunta.
        val possiveis = listOf("Salada", "Salsicha", "Sopa", "Sorvete", "Suco")
        val visiveis = possiveis.filter { nodeWithTextOrNull(it) != null }
        assertEquals("máximo 4 chips de sugestão; veio $visiveis", 4, visiveis.size)

        // Tocar na sugestão reaproveita o id da lista da casa sem duplicar.
        val tamanhoListaAntes = rascunhoEstado.lista.size
        clicar("Salada")
        assertEquals(tamanhoListaAntes, rascunhoEstado.lista.size)
        assertTrue(rascunhoEstado.opcoes.any { it.etapaId == "et-m-aco" && it.opcaoDaCasaId == "c-salada" })
        assertEquals("", campoPorRotulo("Nova opção").config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty())

        // Tentar adicionar repetida (sem ligar para maiúscula) recusa e avisa.
        val opcoesAntes = rascunhoEstado.opcoes.size
        digitarPorRotulo("Nova opção", "salada")
        clicar("Adicionar")
        mostra("Já existe nesta pergunta.")
        assertEquals(opcoesAntes, rascunhoEstado.opcoes.size)
    }

    @Test
    fun `deleting a size asks confirmation and removes its keys everywhere`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-tam")

        // Tamanho não mostra cartão de quantas nem subir/descer pergunta; preço fica nos sabores.
        naoMostra("Quantas o cliente escolhe", "Subir pergunta", "Descer pergunta")
        mostra("O preço fica nos sabores.")

        tocar(nodeWithDescription("Mais opções de Grande"), "Mais opções de Grande")
        clicar("Apagar")
        mostra("Apagar Grande?", "Os preços deste tamanho somem.")
        assertTrue("antes de confirmar, Grande ainda existe", rascunhoEstado.opcoes.any { it.id == "op-p-grande" })

        clicar("Cancelar")
        naoMostra("Apagar Grande?")
        assertTrue(rascunhoEstado.opcoes.any { it.id == "op-p-grande" })

        tocar(nodeWithDescription("Mais opções de Grande"), "Mais opções de Grande")
        clicar("Apagar")
        clicar("Apagar")

        assertFalse(rascunhoEstado.opcoes.any { it.id == "op-p-grande" })
        assertFalse(
            "chaves de limitePorTamanho da Grande precisam sumir",
            etapaAtual("et-p-sab").limitePorTamanho.containsKey("op-p-grande"),
        )
        assertFalse(
            "chaves de precoPorTamanho da Grande precisam sumir",
            opcaoAtual("op-p-calabresa").precoPorTamanho.containsKey("op-p-grande"),
        )
    }

    @Test
    fun `deleting price stage moves price to item and calls onPronto once`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")

        rolarAteTexto("Apagar pergunta")
        clicar("Apagar pergunta")
        mostra("Apagar Sabores?", "O preço passa a ficar no item.")

        clicar("Apagar")

        assertFalse(rascunhoEstado.etapas.any { it.id == "et-p-sab" })
        assertEquals(OndeFicaOPreco.ITEM, rascunhoEstado.itens.first { it.id == "pizza" }.ondeFicaOPreco)
        assertEquals(1, prontos)
    }

    @Test
    fun `nao mistura toggles on flavors and option ordering and enable disable work`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab")

        // Não mistura em Sabores.
        tocar(nodeWithDescription("Mais opções de Calabresa"), "Mais opções de Calabresa")
        assertFalse("primeira opção não pode subir", clickableWithText("Subir").isEnabled())
        assertTrue("primeira opção pode descer", clickableWithText("Descer").isEnabled())
        clicar("Não mistura com outro")

        assertTrue(opcaoAtual("op-p-calabresa").naoMistura)
        mostra("Não mistura com outro")

        // Descer primeira opção inverte a ordem.
        tocar(nodeWithDescription("Mais opções de Calabresa"), "Mais opções de Calabresa")
        clicar("Descer")
        assertTrue(opcaoAtual("op-p-portuguesa").ordem < opcaoAtual("op-p-calabresa").ordem)

        // Subir de volta restaura a ordem.
        tocar(nodeWithDescription("Mais opções de Calabresa"), "Mais opções de Calabresa")
        clicar("Subir")
        assertTrue(opcaoAtual("op-p-calabresa").ordem < opcaoAtual("op-p-portuguesa").ordem)

        // Desligar e ligar opção.
        tocar(nodeWithDescription("Mais opções de Portuguesa"), "Mais opções de Portuguesa")
        mostra("Acabou só hoje? Marque em \"O que tem hoje\".")
        clicar("Desligar")
        assertFalse(opcaoAtual("op-p-portuguesa").ativa)
        mostra("Desligada até você ligar")

        tocar(nodeWithDescription("Mais opções de Portuguesa"), "Mais opções de Portuguesa")
        clicar("Ligar")
        assertTrue(opcaoAtual("op-p-portuguesa").ativa)
        naoMostra("Desligada até você ligar")

        // Sabor com preço digitado pergunta antes: "Apagar" fica ao lado de "Cancelar".
        tocar(nodeWithDescription("Mais opções de Portuguesa"), "Mais opções de Portuguesa")
        clicar("Apagar")
        mostra("Apagar Portuguesa?")
        assertTrue(rascunhoEstado.opcoes.any { it.id == "op-p-portuguesa" })
        clicar("Apagar")
        assertFalse(rascunhoEstado.opcoes.any { it.id == "op-p-portuguesa" })
    }

    @Test
    fun `moving question up and down and renaming question work`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-borda")

        // Renomear tocando no título (recusa vazio).
        clicar("Borda")
        mostra("Nome da pergunta")
        digitarPorRotulo("Nome", "   ")
        clicar("Salvar")
        mostra("Coloque um nome para a pergunta.")
        assertEquals("borda", etapaAtual("et-p-borda").nome)

        digitarPorRotulo("Nome", "Borda recheada")
        clicar("Salvar")
        assertEquals("Borda recheada", etapaAtual("et-p-borda").nome)
        mostra("Borda recheada")

        // Subir e descer pergunta.
        rolarAteTexto("Subir pergunta")
        assertTrue(clickableWithText("Subir pergunta").isEnabled())
        assertFalse("última pergunta não desce", clickableWithText("Descer pergunta").isEnabled())
        clicar("Subir pergunta")
        assertTrue(etapaAtual("et-p-borda").ordem < etapaAtual("et-p-sab").ordem)

        clicar("Descer pergunta")
        assertTrue(etapaAtual("et-p-borda").ordem > etapaAtual("et-p-sab").ordem)
    }

    @Test
    fun `missing stage calls onPronto once and busy disables interactions`() {
        abrir(rascunho = cardapioPizza(), etapaId = "etapa-que-nao-existe")
        assertEquals(1, prontos)
        fechaHarness()

        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab", ocupado = true)
        assertFalse(nodeWithDescription("Voltar").isEnabled())
        assertFalse(nodeWithText("Pronto").isEnabled())
        assertFalse(nodeWithDescription("Mais opções de Calabresa").isEnabled())
        assertFalse(nodeWithDescription("Aumentar até quantas em Grande").isEnabled())

        nodeWithText("Pronto").config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        nodeWithDescription("Voltar").config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(0, prontos)
        assertEquals(emptyList<CardapioDaCasa>(), mudancas)
    }

    @Test
    fun `rotation keeps open dialog and typed text and large font stacks fields`() {
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab", escala = 1f)

        val brotoNormal = campoPorDescricao("Preço de Calabresa, Broto")
        val grandeNormal = campoPorDescricao("Preço de Calabresa, Grande")
        assertEquals("em escala normal os tamanhos ficam lado a lado", brotoNormal.boundsInRoot.top, grandeNormal.boundsInRoot.top, 2f)

        // Digita texto intermediário no preço, abre diálogo de nome, digita e gira.
        digitarPorDescricao("Preço de Calabresa, Broto", "30,")
        clicar("Sabores")
        digitarPorRotulo("Nome", "Sabores da casa")
        girar()
        mostra("Nome da pergunta")
        assertEquals("Sabores da casa", campoPorRotulo("Nome").config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty())
        clicar("Cancelar")
        assertEquals("30,", valorDoCampoPorDescricao("Preço de Calabresa, Broto"))
        fechaHarness()

        // Acima de 1.5x os campos empilham um embaixo do outro.
        abrir(rascunho = cardapioPizza(), etapaId = "et-p-sab", escala = 1.6f)
        val brotoGrande = campoPorDescricao("Preço de Calabresa, Broto")
        val grandeGrande = campoPorDescricao("Preço de Calabresa, Grande")
        assertTrue(
            "acima de 1,5x Grande fica embaixo de Broto",
            grandeGrande.boundsInRoot.top >= brotoGrande.boundsInRoot.bottom - 1f,
        )
    }

    @Test
    fun `etapa desligada com vem tudo mostra aviso certo e ligar tira vem tudo`() {
        val comVemTudo = cardapioMarmita().let { c ->
            c.copy(
                etapas = c.etapas.map { if (it.id == "et-m-aco") it.copy(ativa = false, vemTudo = true) else it },
            )
        }
        abrir(rascunho = comVemTudo, etapaId = "et-m-aco")

        mostra("Vem tudo: o cliente recebe sem escolher.", "Ligar pergunta")
        naoMostra("Pergunta desligada. O cliente não vê.")

        clicar("Ligar pergunta")
        val ligada = rascunhoEstado.etapas.first { it.id == "et-m-aco" }
        assertTrue("ligar ativa a etapa", ligada.ativa)
        assertFalse("ligar tira vemTudo", ligada.vemTudo)
        naoMostra("Vem tudo: o cliente recebe sem escolher.", "Ligar pergunta")
        fechaHarness()

        val desligadaSemVemTudo = cardapioMarmita().let { c ->
            c.copy(
                etapas = c.etapas.map { if (it.id == "et-m-aco") it.copy(ativa = false, vemTudo = false) else it },
            )
        }
        abrir(rascunho = desligadaSemVemTudo, etapaId = "et-m-aco")
        mostra("Pergunta desligada. O cliente não vê.", "Ligar pergunta")
        naoMostra("Vem tudo: o cliente recebe sem escolher.")

        clicar("Ligar pergunta")
        val religada = rascunhoEstado.etapas.first { it.id == "et-m-aco" }
        assertTrue(religada.ativa)
        assertFalse(religada.vemTudo)
    }

    private fun cardapioPizza(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("pizzas", "Pizzas", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat-pizzas", "pizzas", "Pizzas", ordem = 0)),
        itens = listOf(Item("pizza", "cat-pizzas", "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES, ordem = 0)),
        etapas = listOf(
            Etapa("et-p-tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa(
                id = "et-p-sab",
                itemId = "pizza",
                tipo = TipoEtapa.SABORES,
                nome = "sabores",
                limite = Limite(1, 1),
                limitePorTamanho = mapOf("op-p-broto" to Limite(1, 1), "op-p-grande" to Limite(1, 2)),
                ordem = 1,
            ),
            Etapa("et-p-borda", "pizza", TipoEtapa.ESCOLHA, "borda", Limite(0, 1), ordem = 2),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-p-broto", "et-p-tam", "c-broto", ordem = 0),
            OpcaoDaEtapa("op-p-grande", "et-p-tam", "c-grande", ordem = 1),
            OpcaoDaEtapa(
                id = "op-p-calabresa",
                etapaId = "et-p-sab",
                opcaoDaCasaId = "c-calabresa",
                precoPorTamanho = mapOf("op-p-broto" to 2_800L, "op-p-grande" to 4_800L),
                ordem = 0,
            ),
            OpcaoDaEtapa(
                id = "op-p-portuguesa",
                etapaId = "et-p-sab",
                opcaoDaCasaId = "c-portuguesa",
                precoPorTamanho = mapOf("op-p-broto" to 3_200L, "op-p-grande" to 5_600L),
                ordem = 1,
            ),
            OpcaoDaEtapa("op-p-requeijao", "et-p-borda", "c-requeijao", precoCents = null, ordem = 0),
            OpcaoDaEtapa("op-p-cheddar", "et-p-borda", "c-cheddar", precoCents = null, ordem = 1),
        ),
        lista = listOf(
            OpcaoDaCasa("c-broto", "Broto"),
            OpcaoDaCasa("c-grande", "Grande"),
            OpcaoDaCasa("c-calabresa", "Calabresa"),
            OpcaoDaCasa("c-portuguesa", "Portuguesa"),
            OpcaoDaCasa("c-requeijao", "Borda de requeijão"),
            OpcaoDaCasa("c-cheddar", "Borda de cheddar"),
        ),
    )

    private fun cardapioMarmita(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("marmitas", "Marmitas", TipoCardapio.PRINCIPAL, ordem = 0)),
        categorias = listOf(Categoria("cat-marmitas", "marmitas", "Marmitas", ordem = 0)),
        itens = listOf(Item("marmita", "cat-marmitas", "Marmita", ondeFicaOPreco = OndeFicaOPreco.TAMANHO, ordem = 0)),
        etapas = listOf(
            Etapa("et-m-tam", "marmita", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("et-m-aco", "marmita", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ordem = 1),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-m-p", "et-m-tam", "c-p", precoCents = 1_800L, ordem = 0),
            OpcaoDaEtapa("op-m-g", "et-m-tam", "c-g", precoCents = 2_700L, ordem = 1),
            OpcaoDaEtapa("op-m-arroz", "et-m-aco", "c-arroz", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-m-feijao", "et-m-aco", "c-feijao", precoCents = 0L, ordem = 1),
            OpcaoDaEtapa("op-m-farofa", "et-m-aco", "c-farofa", precoCents = 0L, ordem = 2),
        ),
        lista = listOf(
            OpcaoDaCasa("c-p", "P"),
            OpcaoDaCasa("c-g", "G"),
            OpcaoDaCasa("c-arroz", "Arroz"),
            OpcaoDaCasa("c-feijao", "Feijão"),
            OpcaoDaCasa("c-farofa", "Farofa"),
        ),
    )
}
