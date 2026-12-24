package com.barberflow.app.restaurante.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.conferirTurnos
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
class HorariosTest : ClientesHarness() {
    private val marmitas = CardapioNaTela(
        id = "marmita",
        nome = "Marmitas",
        acompanhante = false,
        selo = "Valendo agora",
        valendo = true,
        fechado = null,
    )
    private val pizzas = CardapioNaTela(
        id = "pizza",
        nome = "Pizzas",
        acompanhante = false,
        selo = "Abre às 18h",
        valendo = false,
        fechado = null,
    )
    private val bebidas = CardapioNaTela(
        id = "bebidas",
        nome = "Bebidas",
        acompanhante = true,
        selo = "Com o aberto",
        valendo = true,
        fechado = null,
    )

    private val turnosIniciais = (1..6).map { dia ->
        Turno("m$dia", "marmita", dia, 600, 660, 840)
    } + listOf(2, 3, 4, 7).map { dia ->
        Turno("p$dia", "pizza", dia, 1080, 1110, 1380)
    } + listOf(5, 6).map { dia ->
        Turno("p$dia", "pizza", dia, 1080, 1110, 1470)
    }

    private var cardapiosEstado by mutableStateOf(listOf(marmitas, pizzas, bebidas))
    private var turnosEstado by mutableStateOf(turnosIniciais)
    private var casaFechadaEstado by mutableStateOf<Acabou?>(null)
    private var ocupadoEstado by mutableStateOf(false)

    private val salvos = mutableListOf<List<Turno>>()
    private val fechouCasa = mutableListOf<Boolean>()
    private val fechouCasaComVolta = mutableListOf<LocalDate>()
    private var abriuCasa = 0
    private val fechouCardapio = mutableListOf<Pair<String, Boolean>>()
    private val abriuCardapio = mutableListOf<String>()
    private var voltou = 0
    private var proximoId = 0
    private var aoSalvarExtra: () -> Unit = {}

    private fun abrir(
        cardapios: List<CardapioNaTela> = listOf(marmitas, pizzas, bebidas),
        turnos: List<Turno> = turnosIniciais,
        casaFechada: Acabou? = null,
        hoje: LocalDate = LocalDate.of(2026, 12, 25),
        escala: Float? = null,
    ) {
        cardapiosEstado = cardapios
        turnosEstado = turnos
        casaFechadaEstado = casaFechada
        ocupadoEstado = false
        aoSalvarExtra = {}
        mostrar(fontScale = escala) {
            Horarios(
                cardapios = cardapiosEstado,
                turnos = turnosEstado,
                casaFechada = casaFechadaEstado,
                hoje = hoje,
                ocupado = ocupadoEstado,
                novoId = { "novo-${++proximoId}" },
                onSalvar = {
                    salvos += it
                    aoSalvarExtra()
                },
                onFecharCasa = { fechouCasa += it },
                onFecharCasaComVolta = { fechouCasaComVolta += it },
                onAbrirCasa = { abriuCasa++ },
                onFecharCardapio = { id, soHoje -> fechouCardapio += id to soHoje },
                onAbrirCardapio = { abriuCardapio += it },
                onVoltar = { voltou++ },
            )
        }
    }

    @Test
    fun `shows texts for marmitas pizzas bebidas and close card`() {
        abrir()

        mostra(
            "Horários",
            "Cada cardápio abre e fecha sozinho",
            "Marmitas",
            "Valendo agora",
            "Segunda a sábado",
            "Pedidos desde",
            "Entrega desde",
            "Pedidos até",
            "10:00",
            "11:00",
            "14:00",
            "Pizzas",
            "Abre às 18h",
            "Terça a quinta e domingo",
            "18:00",
            "18:30",
            "23:00",
            "Sexta e sábado",
            "00:30",
            "Bebidas",
            "Sem horário: acompanha o que estiver aberto",
            "Fechar agora",
            "A casa toda. Para fechar um só, toque nele.",
            "Só hoje, até as 6h",
            "Até eu abrir",
            "Salvar horários",
        )
        naoMostra("Só hoje")
        assertTrue(
            "o título precisa estar marcado como heading",
            nodeWithText("Horários").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        val btnVoltar = nodeWithDescription("Voltar")
        assertTrue("voltar precisa de 48 dp; veio ${btnVoltar.heightDp()}", btnVoltar.heightDp() >= 47.5f)
        assertTrue("nome do cardápio precisa de 48 dp", clickableWithText("Marmitas").heightDp() >= 47.5f)

        // Leitor de tela anuncia rótulo e hora juntos.
        nodeWithDescription("Pedidos desde, 10:00")
        nodeWithDescription("Entrega desde, 11:00")
        nodeWithDescription("Pedidos até, 14:00")
        nodeWithDescription("Pedidos até, 00:30")

        val salvar = nodeWithText("Salvar horários")
        assertFalse("sem mudança o salvar fica desligado", salvar.isEnabled())
        assertTrue("botão salvar precisa de 56 dp; veio ${salvar.heightDp()}", salvar.heightDp() >= 55.5f)
    }

    @Test
    fun `changing an hour and saving returns updated turnos and guards double tap`() {
        abrir()

        tocar(nodeWithDescription("Pedidos até, 14:00"), "Pedidos até, 14:00")
        clicar("15")
        clicar(":00")
        clicar("Pronto")

        mostra("15:00")
        val botao = clickableWithText("Salvar horários")
        assertTrue(botao.isEnabled())
        val acao = botao.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        runCatching { acao.invoke() }
        settle()

        assertEquals(1, salvos.size)
        val resultado = salvos.single()
        assertEquals(emptyList<String>(), conferirTurnos(resultado))
        val deMarmita = resultado.filter { it.cardapioId == "marmita" }
        assertEquals((1..6).toList(), deMarmita.map { it.diaIso }.sorted())
        assertTrue(deMarmita.all { it.aceitaDe == 600 && it.entregaDe == 660 && it.aceitaAte == 900 })
        // Pizzas ficaram intactas, com os mesmos ids originais.
        assertEquals(
            turnosIniciais.filter { it.cardapioId == "pizza" },
            resultado.filter { it.cardapioId == "pizza" },
        )
    }

    @Test
    fun `choosing 00_30 as end hour saves 1470`() {
        abrir()

        tocar(nodeWithDescription("Pedidos até, 23:00"), "Pedidos até, 23:00")
        clicar("00")
        clicar(":30")
        clicar("Pronto")

        clicar("Salvar horários")
        assertEquals(1, salvos.size)
        val dePizza = salvos.single().filter { it.cardapioId == "pizza" && it.diaIso in setOf(2, 3, 4, 7) }
        assertEquals(4, dePizza.size)
        assertTrue("00:30 no fim do turno precisa virar 1470; veio $dePizza", dePizza.all { it.aceitaAte == 1470 })
    }

    @Test
    fun `errors appear below the block and disable save`() {
        abrir()

        // Fim antes do começo (10:00 até 09:00).
        tocar(nodeWithDescription("Pedidos até, 14:00"), "Pedidos até, 14:00")
        clicar("09")
        clicar(":00")
        clicar("Pronto")

        mostra("O fim precisa ser depois do começo.")
        assertFalse(nodeWithText("Salvar horários").isEnabled())

        // Corrige o fim para 15:00 -> volta a permitir salvar.
        tocar(nodeWithDescription("Pedidos até, 09:00"), "Pedidos até, 09:00")
        clicar("15")
        clicar(":00")
        clicar("Pronto")

        naoMostra("O fim precisa ser depois do começo.")
        assertTrue(clickableWithText("Salvar horários").isEnabled())

        // Entrega antes dos pedidos (entrega às 09:00 com pedidos desde 10:00).
        tocar(nodeWithDescription("Entrega desde, 11:00"), "Entrega desde, 11:00")
        clicar("09")
        clicar(":00")
        clicar("Pronto")

        mostra("A entrega não pode começar antes dos pedidos.")
        assertFalse(nodeWithText("Salvar horários").isEnabled())
    }

    @Test
    fun `changing days takes them from the other group and deletes group when requested`() {
        abrir()

        clicar("Terça a quinta e domingo")
        for (dia in listOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")) {
            assertEquals(Role.Checkbox, clickableWithText(dia).role())
        }
        assertEquals(ToggleableState.Off, clickableWithText("Sexta").config.getOrNull(SemanticsProperties.ToggleableState))
        mostra("Apagar este horário")

        clicar("Sexta")
        clicar("Pronto")

        mostra("Terça a sexta e domingo", "Sábado")
        naoMostra("Sexta e sábado")

        // Apagar o grupo restante de sábado.
        clicar("Sábado")
        clicar("Apagar este horário")
        naoMostra("Sábado")
    }

    @Test
    fun `outro horario uses free days and disappears when all seven are taken`() {
        abrir(
            cardapios = listOf(marmitas),
            turnos = turnosIniciais.filter { it.cardapioId == "marmita" },
        )

        clicar("+ Outro horário")
        assertEquals(ToggleableState.On, clickableWithText("Domingo").config.getOrNull(SemanticsProperties.ToggleableState))
        assertEquals(ToggleableState.Off, clickableWithText("Segunda").config.getOrNull(SemanticsProperties.ToggleableState))
        clicar("Pronto")

        // O horário novo já nasce igual ao que a casa usa nos outros dias.
        mostra("Domingo", "10:00", "11:00", "14:00")
        naoMostra("+ Outro horário")
        clicar("Salvar horários")
        assertEquals(Triple(600, 660, 840), salvos.single().single { it.cardapioId == "marmita" && it.diaIso == 7 }.let { Triple(it.aceitaDe, it.entregaDe, it.aceitaAte) })
    }

    /** Almoço e janta de segunda a sábado, com o domingo fechado. */
    @Test
    fun `second shift works with a closed day and can be removed`() {
        abrir(
            cardapios = listOf(marmitas),
            turnos = turnosIniciais.filter { it.cardapioId == "marmita" },
        )

        clicar("+ Segundo horário")
        mostra("+ Outro horário", "Tirar o segundo horário")
        clicar("Tirar o segundo horário")
        assertFalse(nodeWithText("Salvar horários").isEnabled())

        clicar("+ Segundo horário")
        clicar("Salvar horários")
        val marmita = salvos.single().filter { it.cardapioId == "marmita" }
        assertEquals((1..6).associateWith { 2 }, marmita.groupingBy { it.diaIso }.eachCount().toSortedMap().toMap())
    }

    @Test
    fun `closing house and closing or opening a cardapio call the right callbacks`() {
        abrir()

        clicar("Só hoje, até as 6h")
        clicar("Até eu abrir")
        assertEquals(listOf(true, false), fechouCasa)

        casaFechadaEstado = Acabou(LocalDate.of(2026, 12, 25))
        settle()
        mostra("Casa fechada", "Só hoje, volta às 6h", "Abrir a casa")
        clicar("Abrir a casa")
        assertEquals(1, abriuCasa)

        casaFechadaEstado = Acabou(null)
        settle()
        mostra("Casa fechada", "Até você abrir")

        // Fechar um cardápio específico.
        clicar("Marmitas")
        mostra("Fechar Marmitas agora?", "Só hoje, até as 6h", "Cancelar")
        naoMostra("Só hoje")
        clicar("Só hoje, até as 6h")
        assertEquals(listOf("marmita" to true), fechouCardapio)

        clicar("Marmitas")
        clicar("Até eu abrir")
        assertEquals(listOf("marmita" to true, "marmita" to false), fechouCardapio)

        // Abrir cardápio já fechado: tocar no título ou no selo "Fechado por você" abre o diálogo.
        cardapiosEstado = listOf(marmitas.copy(fechado = Acabou(null), valendo = false, selo = "Fechado por você"), pizzas, bebidas)
        settle()
        clicar("Fechado por você")
        mostra("Abrir Marmitas")
        clicar("Cancelar")
        clicar("Marmitas")
        mostra("Abrir Marmitas")
        clicar("Abrir Marmitas")
        assertEquals(listOf("marmita"), abriuCardapio)
    }

    @Test
    fun `back with unsaved changes asks confirmation including android back`() {
        abrir()

        // Sem mudança sai direto pela seta e pelo voltar do Android.
        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        naoMostra("Sair sem salvar?")

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(2, voltou)

        // Com mudança pergunta antes de sair.
        tocar(nodeWithDescription("Pedidos até, 14:00"), "Pedidos até, 14:00")
        clicar("15")
        clicar(":00")
        clicar("Pronto")

        tocar(nodeWithDescription("Voltar"), "Voltar")
        mostra("Sair sem salvar?", "Continuar editando", "Sair")
        assertEquals(2, voltou)

        clicar("Continuar editando")
        naoMostra("Sair sem salvar?")
        assertEquals(2, voltou)

        // Voltar do Android também pergunta.
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        mostra("Sair sem salvar?")
        clicar("Sair")
        assertEquals(3, voltou)
    }

    @Test
    fun `rotation keeps draft and external turnos sync only without local changes`() {
        abrir()

        // Sem edição local, a tela acompanha mudança externa de turnos.
        turnosEstado = turnosIniciais.map { t ->
            if (t.cardapioId == "marmita") t.copy(aceitaAte = 900) else t
        }
        settle()
        mostra("15:00")
        assertFalse(nodeWithText("Salvar horários").isEnabled())

        // Com edição local, mudança externa não sobrescreve e girar mantém o rascunho.
        tocar(nodeWithDescription("Pedidos até, 15:00"), "Pedidos até, 15:00")
        clicar("16")
        clicar(":00")
        clicar("Pronto")
        mostra("16:00")

        turnosEstado = turnosIniciais.map { t ->
            if (t.cardapioId == "marmita") t.copy(aceitaAte = 780) else t
        }
        settle()
        mostra("16:00")

        girar()

        mostra("16:00")
        assertTrue(clickableWithText("Salvar horários").isEnabled())
        clicar("Salvar horários")
        assertEquals(1, salvos.size)
        assertTrue(salvos.single().filter { it.cardapioId == "marmita" }.all { it.aceitaAte == 960 })
    }

    @Test
    fun `empty cardapio message and stacked hour boxes above 1_5 font scale`() {
        abrir(
            cardapios = listOf(marmitas, pizzas),
            turnos = turnosIniciais.filter { it.cardapioId == "marmita" },
            escala = 1f,
        )
        mostra("Sem horário. O robô não vende este cardápio.")
        val de = nodeWithDescription("Pedidos desde, 10:00")
        val entrega = nodeWithDescription("Entrega desde, 11:00")
        val ate = nodeWithDescription("Pedidos até, 14:00")
        assertEquals("mesma linha em escala normal", de.boundsInRoot.top, entrega.boundsInRoot.top, 1f)
        assertEquals("mesma linha em escala normal", entrega.boundsInRoot.top, ate.boundsInRoot.top, 1f)
        assertEquals("mesma largura", de.widthDp(), entrega.widthDp(), 1.5f)
        assertEquals("mesma largura", entrega.widthDp(), ate.widthDp(), 1.5f)
        fechaHarness()

        abrir(
            cardapios = listOf(marmitas),
            turnos = turnosIniciais.filter { it.cardapioId == "marmita" },
            escala = 1.6f,
        )
        val deGrande = nodeWithDescription("Pedidos desde, 10:00")
        val entregaGrande = nodeWithDescription("Entrega desde, 11:00")
        val ateGrande = nodeWithDescription("Pedidos até, 14:00")
        assertTrue("entrega embaixo de pedidos acima de 1,5x", entregaGrande.boundsInRoot.top >= deGrande.boundsInRoot.bottom - 1f)
        assertTrue("até embaixo de entrega acima de 1,5x", ateGrande.boundsInRoot.top >= entregaGrande.boundsInRoot.bottom - 1f)
        mostra("Só hoje, até as 6h")
        naoMostra("Só hoje")
    }

    @Test
    fun `fast save failure under one frame does not lock save button and allows retry`() {
        abrir()
        aoSalvarExtra = {
            ocupadoEstado = true
            ocupadoEstado = false
        }

        tocar(nodeWithDescription("Pedidos até, 14:00"), "Pedidos até, 14:00")
        clicar("15")
        clicar(":00")
        clicar("Pronto")

        val botao = clickableWithText("Salvar horários")
        val acao = botao.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        runCatching { acao.invoke() }
        settle()

        assertEquals("toque duplo no mesmo quadro chama onSalvar uma vez", 1, salvos.size)
        assertTrue("falha rápida não pode travar o Salvar horários", clickableWithText("Salvar horários").isEnabled())

        clicar("Salvar horários")
        assertEquals("permite tentar salvar de novo após falha rápida", 2, salvos.size)

        ocupadoEstado = true
        settle()
        assertFalse(nodeWithText("Salvar horários").isEnabled())
        ocupadoEstado = false
        settle()
        assertTrue(clickableWithText("Salvar horários").isEnabled())
    }

    @Test
    fun `external change in untouched cardapio stays live and is not overwritten on save`() {
        abrir()

        // Dono edita apenas Marmitas (14:00 -> 15:00).
        tocar(nodeWithDescription("Pedidos até, 14:00"), "Pedidos até, 14:00")
        clicar("15")
        clicar(":00")
        clicar("Pronto")
        mostra("15:00")

        // Enquanto isso, Pizzas muda por fora (23:00 -> 22:00).
        val turnosComPizzasAtualizadas = turnosIniciais.map { t ->
            if (t.cardapioId == "pizza" && t.diaIso in setOf(2, 3, 4, 7)) t.copy(aceitaAte = 1320) else t
        }
        turnosEstado = turnosComPizzasAtualizadas
        settle()

        mostra("15:00", "22:00")
        naoMostra("23:00")

        clicar("Salvar horários")
        assertEquals(1, salvos.size)
        val resultado = salvos.single()
        assertTrue(resultado.filter { it.cardapioId == "marmita" }.all { it.aceitaAte == 900 })
        assertEquals(
            "cardápio não editado mantém o estado atual sem ser sobrescrito",
            turnosComPizzasAtualizadas.filter { it.cardapioId == "pizza" },
            resultado.filter { it.cardapioId == "pizza" },
        )
    }

    @Test
    fun `existing schedule days dialog has cancel button and discards changes`() {
        abrir()

        clicar("Terça a quinta e domingo")
        mostra("Apagar este horário", "Cancelar")
        clicar("Sexta")
        clicar("Cancelar")

        naoMostra("Apagar este horário")
        mostra("Terça a quinta e domingo", "Sexta e sábado")
        assertFalse("cancelar não marca mudança para salvar", nodeWithText("Salvar horários").isEnabled())
    }

    /** Letra do celular no máximo: "23" e ":45" cortados faziam a casa marcar a hora errada. */
    @Test
    @Config(qualifiers = "w320dp-h1400dp-xhdpi")
    fun `clock grows its cells and stacks its buttons with the largest font`() {
        abrir(escala = 2f)
        tocar(nodeWithDescription("Pedidos até, 14:00"), "Pedidos até, 14:00")

        val quatro = nodeWithDescription("4 horas").boundsInRoot
        assertTrue("quatro horas por linha", quatro.top >= nodeWithDescription("3 horas").boundsInRoot.bottom - 1f)
        assertTrue("cabem os dois algarismos", quatro.width / 2 >= 48f)
        assertTrue("minutos em duas linhas", nodeWithDescription("45 minutos").boundsInRoot.top >= nodeWithDescription("0 minutos").boundsInRoot.bottom - 1f)
        assertTrue("botões um embaixo do outro", nodeWithText("Cancelar").boundsInRoot.top >= nodeWithText("Pronto").boundsInRoot.bottom - 1f)
    }

    @Test
    fun `clock picker cells expose hour and minute content descriptions`() {
        abrir()

        tocar(nodeWithDescription("Pedidos até, 14:00"), "Pedidos até, 14:00")
        nodeWithDescription("0 horas")
        nodeWithDescription("1 hora")
        nodeWithDescription("18 horas")
        nodeWithDescription("0 minutos")
        nodeWithDescription("30 minutos")

        tocar(nodeWithDescription("18 horas"), "18 horas")
        tocar(nodeWithDescription("30 minutos"), "30 minutos")
        clicar("Pronto")

        mostra("18:30")
    }

    @Test
    fun `escolher dia da volta pula dias sem horario e fecha com um toque`() {
        // Só marmitas (segunda a sábado): domingo não tem horário e deve ficar fora da lista.
        abrir(
            cardapios = listOf(marmitas),
            turnos = turnosIniciais.filter { it.cardapioId == "marmita" },
            hoje = LocalDate.of(2026, 12, 24),
        )

        clicar("Escolher o dia da volta")
        mostra("Quando a casa volta?", "sábado, 26/12", "segunda, 28/12", "Cancelar")
        naoMostra("quinta, 24/12", "sexta, 25/12", "domingo, 27/12")

        val minAlturaPx = activity.resources.displayMetrics.density * 48f
        assertTrue(
            "linha do dia deve ter no mínimo 48dp",
            clickableWithText("sábado, 26/12").boundsInRoot.height >= minAlturaPx - 1f,
        )

        // Um toque já fecha sem janela de confirmação.
        clicar("sábado, 26/12")
        assertEquals(listOf(LocalDate.of(2026, 12, 26)), fechouCasaComVolta)
        naoMostra("Quando a casa volta?")

        // Cartão fechado com volta além de hoje mostra a data da volta.
        casaFechadaEstado = Acabou(LocalDate.of(2026, 12, 25))
        settle()
        mostra("Casa fechada", "Fechada, volta sábado, 26/12", "Abrir a casa")
    }

    @Test
    @Config(qualifiers = "w320dp-h1400dp-xhdpi")
    fun `return day dialog works with large font and keeps rows at least 48dp`() {
        abrir(
            cardapios = listOf(marmitas),
            turnos = turnosIniciais.filter { it.cardapioId == "marmita" },
            hoje = LocalDate.of(2026, 12, 24),
            escala = 2f,
        )

        clicar("Escolher o dia da volta")
        mostra("Quando a casa volta?", "sábado, 26/12", "Cancelar")
        val minAlturaPx = activity.resources.displayMetrics.density * 48f
        val botaoDia = clickableWithText("sábado, 26/12").boundsInRoot
        val botaoCancelar = clickableWithText("Cancelar").boundsInRoot
        assertTrue("linha do dia >= 48dp com letra grande", botaoDia.height >= minAlturaPx - 1f)
        assertTrue("botão Cancelar >= 48dp com letra grande", botaoCancelar.height >= minAlturaPx - 1f)
        assertTrue("Cancelar fica abaixo da lista", botaoCancelar.top >= botaoDia.bottom - 1f)
    }
}
