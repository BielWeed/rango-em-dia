package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A última conferência antes de gravar, e o "Repetir o último". */
class ReconferirTest {
    private val almoco = listOf(Turno("a", "c", 5, 540, 660, 840))

    private fun marmitaCom(mistura: String = "Frango", c: CardapioDaCasa = marmita().comBebidas()) =
        Conversa(c).comeca().escolhe("Marmita").escolhe("M").escolhe(mistura).diz("1 2").pronto()
    private fun Conversa.bebida(nome: String, idade: String? = null): Conversa {
        escolhe("Pedir mais").escolhe("Bebidas").escolhe(nome)
        if (idade != null) diz(idade)
        return diz("1")
    }

    @Test fun nadaMudou() {
        val c = marmitaCom().bebida("Água"); val antes = c.carrinho
        c.confere(); assertEquals(emptyList<Mudanca>(), c.conferido.mudancas); assertEquals(antes, c.carrinho)
    }

    @Test fun oPrecoSubiu() {
        val c = marmitaCom().escolhe("Mudar").diz("3").muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_400) } }.confere()
        assertEquals(listOf(Mudanca.Preco("Marmita M", 2_200, 2_400)), c.conferido.mudancas); assertEquals(7_200, c.total)
        assertEquals("Marmita M mudou de R$ 22,00 para R$ 24,00.", texto(c.conferido.mudancas[0]))
        assertEquals("o segundo 1 fecha", emptyList<Mudanca>(), c.confere().conferido.mudancas)
    }

    @Test fun toleranciaDoTurno() {
        val c = marmitaCom(); c.turnos = almoco
        c.quando = "2026-12-25T14:10:00"; assertEquals(emptyList<Mudanca>(), c.confere().conferido.mudancas)
        c.quando = "2026-12-25T14:20:00"; c.confere()
        assertTrue(c.passo is Passo.NadaAVenda); assertEquals(listOf("Marmita M saiu do pedido: não está mais à venda agora."), (c.passo as Passo.NadaAVenda).avisos)
    }

    @Test fun depoisDaViradaAindaValeODiaDoTurno() {
        val c = Conversa(marmita(), quando = "2026-12-26T05:40:00", turnos = listOf(Turno("n", "c", 5, 1080, 1080, 1800))).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango").diz("1 2").pronto()
        c.muda { it.daCasa("feijao") { o -> o.copy(acabou = Acabou(SEXTA)) } }.quando = "2026-12-26T06:05:00"
        c.confere(); assertEquals("aco", c.m.etapaId); assertEquals("Marmita M: acabou Feijão.", c.avisos)
    }

    @Test fun tresMudancasNumConfirmarSo() {
        val c = marmitaCom("Bife").escolhe("Mudar").diz("3").bebida("Refrigerante").bebida("Água")
        c.muda { k -> k.acabou("bife").item("refri") { it.copy(acabou = Acabou(null)) }.item("agua") { it.copy(precoCents = 500) } }
        c.confere(); assertEquals("uma pergunta por vez", "mis", c.m.etapaId); assertEquals("Marmita M: acabou Bife acebolado.", c.avisos)
        c.escolhe("Frango")
        assertEquals(
            listOf(Mudanca.Acabou("Marmita M", listOf("Bife acebolado")), Mudanca.Saiu("Refrigerante lata"), Mudanca.Preco("Água", 400, 500)), c.conferido.mudancas,
        )
        assertEquals("a quantidade e a ordem ficam", listOf("marmita" to 3, "agua" to 1), c.carrinho.map { it.itemId to it.quantidade })
        assertEquals(6_600 + 500, c.total)
    }

    @Test fun menuNoMeioDaConferenciaDevolveOCarrinhoDeAntes() {
        val c = marmitaCom("Bife").bebida("Água"); val antes = c.carrinho
        c.muda { it.acabou("bife") }.confere().diz("0")
        assertTrue(c.passo is Passo.MenuPrincipal); assertEquals(antes, c.carrinho); assertNull(c.m.conferencia)
    }

    @Test fun audioNoMeioDaConferenciaRepeteAPergunta() {
        val c = marmitaCom("Bife").muda { it.acabou("bife") }.confere().deNovo()
        assertEquals("mis", c.m.etapaId); assertEquals(1, c.escolhe("Frango").conferido.mudancas.size)
    }

    @Test fun etapaDesligadaEEtapaQueFicouVazia() {
        fun pronta() = Conversa(pizza()).comeca().dizTudo("1", "2").escolhe("Calabresa").diz("1")
        val desligada = pronta().muda { it.etapa("bor") { e -> e.copy(ativa = false) } }.confere()
        val vazia = pronta().muda { it.acabou("cheddar") }.confere()
        for (c in listOf(desligada, vazia)) { assertEquals(listOf(Mudanca.Acabou("Pizza grande", listOf("Cheddar"))), c.conferido.mudancas); assertEquals(4_800, c.total) }
    }

    @Test fun aCasaNaoDeixaMaisTirarACebola() {
        val c = marmitaCom("Bife").escolhe("Tirar ingrediente").diz("1").muda { it.daCasa("bife") { o -> o.copy(retiraveis = emptyList()) } }.confere()
        assertEquals(listOf(Mudanca.NaoDaParaTirar("Marmita M", "Cebola")), c.conferido.mudancas); assertTrue(c.carrinho[0].sem.isEmpty())
    }

    @Test fun etapaNovaObrigatoriaPerguntaEPedeResumoNovo() {
        val ponto = hamburguer()
        val c = Conversa(ponto).comeca().escolhe("X-salada").escolhe("Quero assim").muda { it.etapa("ponto") { e -> e.copy(ativa = true) } }.confere()
        assertEquals("ponto", c.m.etapaId); assertEquals(listOf(Mudanca.Refeita("X-salada")), c.diz("1").conferido.mudancas)
    }

    @Test fun etapaNovaOpcionalNaoPerguntaNada() {
        val c = Conversa(pizza().etapa("bor") { it.copy(ativa = false) }).comeca().dizTudo("1", "2").escolhe("Calabresa").muda { it.etapa("bor") { e -> e.copy(ativa = true) } }.confere()
        assertEquals(emptyList<Mudanca>(), c.conferido.mudancas); assertEquals(4_800, c.total)
    }

    @Test fun virouAlcoolDepoisDeEntrarNoCarrinho() {
        fun c() = marmitaCom().bebida("Refrigerante").muda { it.item("refri") { i -> i.copy(alcool = true) } }.confere()
        assertEquals(Tela.IDADE, c().m.tela); assertEquals(emptyList<Mudanca>(), c().diz("1").conferido.mudancas)
        val menor = c().diz("2"); assertEquals(listOf(Mudanca.SoMaior("Refrigerante lata")), menor.conferido.mudancas); assertEquals(1, menor.carrinho.size)
    }

    @Test fun chopeRecusadoNaConferenciaPedeResumoNovo() {
        val semAlcool = hamburguer().daCasa("chope") { it.copy(alcool = false) }
        val c = Conversa(semAlcool).comeca().escolhe("X-salada").escolhe("Colocar bebida").escolhe("Chope").escolhe("Pronto").muda { hamburguer().acabou("suco") }.confere().diz("2")
        assertEquals(listOf(Mudanca.SoMaior("Chope")), c.conferido.mudancas); assertEquals(2_500, c.total)
    }

    @Test fun passouDaHoraDeVenderAlcool() {
        val c = marmitaCom().bebida("Cerveja", idade = "1"); c.vendeAlcool = false
        assertEquals(listOf(Mudanca.Saiu("Cerveja 600 ml")), c.confere().conferido.mudancas); assertEquals(1, c.carrinho.size)
        assertEquals(listOf("Água, R$ 4,00", "Refrigerante lata, R$ 6,00", "Ver carrinho", "Voltar"), c.comeca().escolhe("Pedir mais").escolhe("Bebidas").opcoes)
        val combo = Conversa(hamburguer()).comeca().escolhe("X-salada").escolhe("Colocar bebida"); assertEquals(4, combo.opcoes.size)
        combo.vendeAlcool = false; assertEquals(listOf("Suco, + R$ 7,00", "Sem bebida do combo", "Voltar"), combo.deNovo().opcoes)
    }

    // ---- Repetir o último

    @Test fun repetirComOsPrecosDeHoje() {
        val ultimo = marmitaCom().bebida("Água").carrinho
        val c = Conversa(marmita().comBebidas().opcao("tam.m") { it.copy(precoCents = 2_500) }.item("agua") { it.copy(ativo = false) }).repete(ultimo)
        assertTrue(c.conferido.repetindo); assertEquals(2_500, c.total)
        assertEquals(listOf(Mudanca.Preco("Marmita M", 2_200, 2_500), Mudanca.Saiu("Água")), c.conferido.mudancas)
    }

    @Test fun repetirComCervejaPerguntaAIdadeDeNovo() {
        val feito = marmitaCom().bebida("Cerveja", idade = "1")
        fun c() = Conversa(marmita().comBebidas()).also { it.m = Montagem(maiorDeIdade = true) }.repete(feito.carrinho)
        assertEquals("a resposta não passa de um pedido para o outro", Tela.IDADE, c().m.tela)
        assertEquals(3_800, c().diz("1").total)
        assertEquals(listOf("marmita"), c().diz("2").carrinho.map { it.itemId })
        val saiu = c().diz("0"); assertTrue("0 não deixa cerveja no carrinho", saiu.carrinho.isEmpty()); assertEquals("volta ao que era", true, saiu.m.maiorDeIdade)
    }

    @Test fun repetirSoCervejaEMenorVoltaAoCardapio() {
        val so = marmitaCom().bebida("Cerveja", idade = "1").carrinho.drop(1)
        val c = Conversa(marmita().comBebidas()).repete(so).diz("2")
        assertEquals(Tela.ITENS, c.m.tela); assertEquals("Cerveja 600 ml não pode entrar no pedido: é só para maiores de 18.", c.avisos)
    }

    /** Disse ter 18 no carrinho e "menos de 18" ao repetir: a cerveja que já estava lá não pode seguir. */
    @Test fun menosDeDezoitoAoRepetirValeParaOPedidoTodo() {
        val feito = marmitaCom().bebida("Cerveja", idade = "1"); val so = feito.carrinho.drop(1)
        val c = Conversa(marmita().comBebidas()).also { it.m = Montagem(maiorDeIdade = true, carrinho = feito.carrinho) }.repete(so).diz("2")
        assertEquals(false, c.m.maiorDeIdade)
        assertEquals("sai na hora, e não só ao fechar", listOf("marmita"), c.carrinho.map { it.itemId }); assertEquals("Cerveja 600 ml não pode entrar no pedido: é só para maiores de 18.", c.avisos)
        assertEquals("sem segunda chance com o carrinho vazio", false, Conversa(marmita().comBebidas()).repete(so).diz("2").m.maiorDeIdade)
    }

    @Test fun repetirDepoisDoTurnoEhItemNovo() {
        val c = Conversa(marmita(), quando = "2026-12-25T14:05:00", turnos = almoco).repete(marmitaCom().carrinho)
        assertTrue("não tem os 15 minutos", c.passo is Passo.NadaAVenda)
    }

    @Test fun linhaGravadaQueNaoAbreMaisEhDita() {
        val c = Conversa(marmita()).repete(marmitaCom().carrinho, perdidas = listOf("Pastel"))
        assertEquals(listOf(Mudanca.Saiu("Pastel")), c.conferido.mudancas); assertEquals(1, c.carrinho.size)
        val nenhuma = Conversa(marmita()).repete(emptyList(), perdidas = listOf("Pastel"))
        assertEquals(Tela.ITENS, nenhuma.m.tela); assertEquals("Pastel saiu do pedido: não está mais à venda agora.", nenhuma.avisos)
    }

    @Test fun perguntaQueVemDepoisDeUmNumeroPrecisaSerLida() {
        val idade = Conversa(marmita().comBebidas()).comeca().escolhe("Bebidas").escolhe("Cerveja")
        assertEquals(Tela.IDADE, idade.m.tela); assertTrue(idade.refeita); assertTrue(idade.deNovo().refeita)
        assertTrue(marmitaCom("Bife").muda { it.acabou("bife") }.confere().refeita)
    }

    @Test fun repetirTrocaOCarrinho() {
        val ultimo = marmitaCom().carrinho
        val c = marmitaCom().bebida("Água").repete(ultimo)
        assertEquals(1, c.carrinho.size)
    }
}
