package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P79 item 1: casa aberta, mas sem jeito de receber ou sem pagamento, chama uma pessoa antes de abrir a lista. */
class P79CasaSemVendaFechamentoTest {

    @Test fun fazerPedidoSemBairroNemRetiradaChamaPessoaComCarrinhoVazio() {
        val c = Fechando(marmita()).casa { it.copy(bairros = emptyList(), retirada = null) }.comeca()
        assertTrue(c.a is Andamento.ChamarPessoa)
        assertTrue(c.p.montagem.carrinho.isEmpty())
    }

    @Test fun fazerPedidoSemPagamentoChamaPessoaComCarrinhoVazio() {
        val c = Fechando(marmita()).casa { it.copy(pagamentos = emptySet()) }.comeca()
        assertTrue(c.a is Andamento.ChamarPessoa)
        assertTrue(c.p.montagem.carrinho.isEmpty())
    }

    @Test fun repetirUltimoSemPagamentoChamaPessoaComCarrinhoVazio() {
        val linhas = marmitaPronta().p.montagem.carrinho
        val intacto = Fechando(marmita()).casa { it.copy(pagamentos = emptySet()) }.repete(linhas)
        assertTrue(intacto.a is Andamento.ChamarPessoa)
        assertTrue(intacto.p.montagem.carrinho.isEmpty())

        val mudou = Fechando(marmita().copy(opcoes = marmita().opcoes.map { it.copy(precoCents = it.precoCents?.plus(100)) }))
            .casa { it.copy(pagamentos = emptySet()) }
            .repete(linhas)
        assertTrue(mudou.a is Andamento.ChamarPessoa)
        assertTrue(mudou.p.montagem.carrinho.isEmpty())
    }

    @Test fun pausaNaoViraChamarPessoaNoMotor() {
        val c = Fechando(marmita()).apply { casaAgora = CasaAgora(pausa = Pausa.AteEuVoltar) }
            .casa { it.copy(bairros = emptyList(), retirada = null) }
            .comeca()
        assertTrue(c.a !is Andamento.ChamarPessoa)
    }

    @Test fun nadaAVendaContinuaVencendoSemVenda() {
        val semItens = marmita().copy(itens = marmita().itens.map { it.copy(ativo = false) })
        val c = Fechando(semItens).casa { it.copy(bairros = emptyList(), retirada = null, pagamentos = emptySet()) }.comeca()
        assertTrue(c.a is Andamento.NadaAVenda)

        val linhas = marmitaPronta().p.montagem.carrinho
        val repetido = Fechando(semItens).casa { it.copy(pagamentos = emptySet()) }.repete(linhas)
        assertTrue(repetido.a is Andamento.NadaAVenda)
    }

    @Test fun soRetiradaLigadaComPagamentoVendeNormalmente() {
        val c = Fechando(marmita()).casa { it.copy(entrega = null, bairros = emptyList(), retirada = Prazo(20, 30), pagamentos = setOf(Pagamento.PIX)) }.comeca()
        assertTrue(c.a is Andamento.Falar)
        assertTrue(c.texto, "Marmita" in c.texto)
    }

    @Test fun carrinhoJaComecadoMantemCarrinhoAteFechar() {
        val c = marmitaPronta().casa { it.copy(bairros = emptyList(), retirada = null) }
        val voltou = c.comeca()
        assertTrue(voltou.a is Andamento.Falar)
        assertEquals(1, voltou.p.montagem.carrinho.size)
        val aoFechar = voltou.faz("Finalizar")
        assertTrue(aoFechar.a is Andamento.ChamarPessoa)
        assertEquals(1, aoFechar.p.montagem.carrinho.size)
    }
}
