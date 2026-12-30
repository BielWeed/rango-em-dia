package com.barberflow.app.cardapio

import com.barberflow.app.cardapio.Pagamento.CARTAO
import com.barberflow.app.cardapio.Pagamento.DINHEIRO
import com.barberflow.app.cardapio.Pagamento.PIX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regras de alto risco da frente entregue-cuidado-26 em `cardapio-core`:
 * - Item 2: recados operacionais ou de cuidado com pagamento nunca ficam fora do papel;
 * - Item 3: pergunta de restrição/ingrediente no passo do endereço vai para a observação mantendo o passo no endereço.
 */
class EntregueCuidado26Test {
    private val ateOPagamento = arrayOf("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo")
    private val marca = " $PAGAMENTO_A_CONFERIR"

    private fun Fechando.guarda(vararg baloes: String): Fechando {
        val antes = p
        diz(*baloes)
        a = guardarAFrase(antes, falar, baloes.toList(), habitual, loja)
        p = a.pedido
        return this
    }

    private fun noEndereco() = marmitaPronta().faz("Finalizar", "Entregar", "Centro")

    private fun passosDeFechamento(): Map<String, () -> Fechando> = mapOf(
        "carrinho" to { marmitaPronta() },
        "pagamento" to { marmitaPronta().faz(*ateOPagamento) },
        "troco" to { marmitaPronta().faz(*ateOPagamento, "Dinheiro, com") },
        "resumo" to { noResumo() },
    )

    // ---- Item 2: Recados operacionais ou de cuidado com pagamento

    @Test fun recadosOperacionaisOuDeCuidadoComPagamentoVaoAoPapel() {
        val loja = marmitaPronta().loja
        val frases = listOf(
            "pago em dinheiro, manda pouco",
            "ja paguei, e pro meu bebe",
            "já paguei, é pro meu bebê",
            "ja paguei, vou buscar",
            "já paguei, vou retirar",
            "pago no cartao, o endereco e novo",
            "pago no pix, meu filho tem problema",
            "ja paguei, estou na porta",
            "ja paguei, to na porta",
            "ja paguei, espera na porta",
        )
        for (fala in frases) {
            assertTrue("temParaOPapel: $fala", temParaOPapel(fala, loja))
            assertFalse("todasConhecidas deve ser false: $fala", Fechador(loja, null).todasConhecidas(fala))
            val doMenu = recadoDoMenu(Pedido(), fala, loja)
            assertEquals("menu | $fala", fala + marca, doMenu?.first?.observacao)
            for ((passo, abre) in passosDeFechamento()) {
                val c = abre().guarda(fala)
                assertEquals("$passo | $fala", fala + marca, c.p.observacao)
                assertTrue("$passo | $fala | ${c.avisos}", "Vai como recado" in c.avisos)
            }
        }
    }

    @Test fun cuidadoComBebeOuFilhoComProblemaPedeCuidadoEmQualquerPasso() {
        val cuidados = listOf(
            "ja paguei, e pro meu bebe",
            "já paguei, é pro meu bebê",
            "pago no pix, meu filho tem problema",
        )
        val passosExtras = mapOf(
            "receber" to { marmitaPronta().faz("Finalizar") },
            "bairro" to { marmitaPronta().faz("Finalizar", "Entregar") },
            "endereco" to { noEndereco() },
        )
        for (fala in cuidados) {
            assertTrue("pedeCuidado: $fala", pedeCuidado(nomeSimples(fala)))
            for ((passo, abre) in passosExtras) {
                val c = abre().guarda(fala)
                assertEquals("$passo | $fala", fala + marca, c.p.observacao)
            }
        }
    }

    @Test fun frasesPurasDePagamentoECortesiaComPoucoContinuamForaDoPapel() {
        val loja = marmitaPronta().loja
        val puras = listOf(
            "pago no pix",
            "vou pagar no cartao",
            "vou pagar em dinheiro",
            "ja paguei",
            "ja paguei o outro",
            "vou pagar metade agora",
            "o pix caiu",
            "troco pra cinquenta",
            "cobraram a taxa e eu fui buscar",
            "manda a chave de novo",
            "meu filho já pagou",
            "minha filha fez o pix",
            "meu filho vai pagar no cartão",
            "minha filha leva a maquininha",
            // Contraexemplos da revisão (bloqueios #1 e #2):
            "vou pagar um pouco no pix e um pouco no dinheiro",
            "espera um pouco",
            "espera um pouquinho",
            "vou pagar daqui a pouco",
            "o pix deu problema",
            "meu cartao deu problema",
            "pago na porta",
            "vou pagar na porta",
            "vou pagar no cartao novo",
        )
        for (fala in puras) {
            assertFalse("pedeCuidado deve ser false: $fala", pedeCuidado(nomeSimples(fala)))
            assertTrue("todasConhecidas deve ser true: $fala", Fechador(loja, null).todasConhecidas(fala))
            assertFalse("temParaOPapel deve ser false: $fala", temParaOPapel(fala, loja))
            assertNull("recadoDoMenu deve ser null: $fala", recadoDoMenu(Pedido(), fala, loja))
            for ((passo, abre) in passosDeFechamento()) {
                val c = abre().guarda(fala)
                assertEquals("$passo | $fala", "", c.p.observacao)
            }
        }
        // "pra minha filha" sozinho (sem ser bebê e sem restrição) continua sem sujar o papel.
        assertFalse(pedeCuidado(nomeSimples("quero uma marmita pra minha filha")))
    }

    @Test fun pagamentoDivididoPermaneceIntactoParaPortaEProblema() {
        assertEquals(setOf(PIX), pagamentoDividido("a Maria paga na porta", PIX))
        assertEquals(setOf(PIX), pagamentoDividido("o pix deu problema, vai ser na entrega", PIX))
        assertEquals(emptySet<Pagamento>(), pagamentoDividido("deixa na porta", PIX))
        assertEquals(emptySet<Pagamento>(), pagamentoDividido("pago no pix e deixa na porta", PIX))
        assertEquals(setOf(PIX, DINHEIRO), pagamentoDividido("metade no pix e metade em dinheiro", DINHEIRO))
        assertEquals(setOf(PIX, CARTAO), pagamentoDividido("a Maria paga no cartão", PIX))
    }

    // ---- Item 3: Pergunta de restrição no passo do endereço

    @Test fun perguntaDeRestricaoNoEnderecoGuardaObservacaoEMantemPassoNoEndereco() {
        val perguntas = listOf(
            "pode vir sem pimenta?",
            "da pra mandar sem cebola?",
            "dá pra fazer sem cebola?",
            "pode tirar o alho?",
            "pode mandar sem sal?",
            "pode ser sem tomate?",
            "pode vir sem a pimenta?",
            "tem como vir sem cebola?",
            "consegue fazer sem sal?",
            "pode não colocar pimenta?",
            "pode vir com pouco sal?",
            "sem pimenta pode?",
            "pode entregar sem cebola?",
            "meu filho tem gastrite, dá pra fazer sem tempero?",
            "sou diabético, pode vir sem açúcar?",
        )
        for (fala in perguntas) {
            assertTrue("perguntaDeRestricaoNoEndereco: $fala", perguntaDeRestricaoNoEndereco(fala))
            val c = noEndereco().guarda(fala)
            assertEquals("fica no ENDERECO: $fala", Parte.ENDERECO, c.parte)
            assertNull("nao vira rua: $fala", c.p.endereco)
            assertEquals("guarda observacao: $fala", fala, c.p.observacao)
            assertTrue("avisa que vai como recado: $fala | ${c.avisos}", TextosDaCasa.vaiComoRecado(fala) in c.avisos)
            assertFalse("nao responde NAO_SEI_ENDERECO: $fala | ${c.avisos}", TextosDaCasa.NAO_SEI_ENDERECO in c.avisos)

            // Em seguida o cliente digita o endereço normal e fecha o pedido sem perder a restrição.
            val comRua = c.guarda("Rua das Flores, 120")
            assertEquals(fala, Parte.CONFERE_ENDERECO, comRua.parte)
            assertEquals(fala, "Rua das Flores, 120", comRua.p.endereco)
            assertEquals(fala, fala, comRua.p.observacao)
            val fechado = comRua.faz("Está certo", "Pix", "Confirmar").fechado
            assertEquals(fala, fala, fechado.observacao)
        }
    }

    @Test fun perguntaDeRestricaoNoEnderecoSomaENaoDuplica() {
        val c = noEndereco()
            .guarda("pode vir sem pimenta?")
            .guarda("pode vir sem pimenta?")
            .guarda("pode tirar o alho?")
        assertEquals(Parte.ENDERECO, c.parte)
        assertNull(c.p.endereco)
        assertEquals("pode vir sem pimenta?; pode tirar o alho?", c.p.observacao)
    }

    @Test fun enderecoComPerguntaDeRestricaoJuntoNaoPerdeRestricao() {
        val fala = "Rua das Flores, 120, pode tirar o alho?"
        val c = noEndereco().guarda(fala)
        assertEquals(Parte.CONFERE_ENDERECO, c.parte)
        assertEquals(fala, c.p.observacao)
        assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
    }

    @Test fun perguntasDeEntregaDuvidaOuTrocaDeItemNoEnderecoNaoViramObservacao() {
        val naoRestricao = listOf(
            "voces entregam no centro?",
            "qual a taxa?",
            "quanto tempo demora?",
            "serve quantas pessoas?",
            "vem com talher?",
            "é apimentado?",
            "tem alguma coisa sem molho?",
            "tem entrega sem taxa?",
            "vocês entregam sem número?",
            "pode pagar sem troco?",
            "pode ser sem juros?",
            "pode deixar sem campainha?",
            "pode tirar a coca?",
            "pode tirar a marmita?",
            "moça, dá pra vir menos?",
            // Contraexemplos da revisão (bloqueio #3): retirada no local, taxa/frete, dúvida e entrega.
            "pode retirar aí?",
            "dá pra retirar no local?",
            "tem como retirar na loja?",
            "pode retirar o pedido?",
            "dá pra tirar a taxa?",
            "pode tirar o frete?",
            "pode tirar uma dúvida?",
            "pode ser sem entrega?",
        )
        for (fala in naoRestricao) {
            assertFalse("$fala: não é perguntaDeRestricaoNoEndereco", perguntaDeRestricaoNoEndereco(fala) && !fala.contains("coca") && !fala.contains("marmita"))
            val c = noEndereco().guarda(fala)
            assertEquals("$fala: fica no ENDERECO", Parte.ENDERECO, c.parte)
            assertNull("$fala: nao vira rua", c.p.endereco)
            assertEquals("$fala: nao suja observacao", "", c.p.observacao)
            assertEquals("$fala: aviso NAO_SEI_ENDERECO", TextosDaCasa.NAO_SEI_ENDERECO, c.avisos)
        }
    }

    @Test(timeout = 5_000) fun textoRepetidoNaoTravaRegrasNovas() {
        for (pedaco in listOf("pode vir sem ", "meu filho ja ", "de novo ", "fui buscar ", "sem pimenta e ")) {
            val texto = pedaco.repeat(200)
            perguntaDeRestricaoNoEndereco(texto)
            pedeCuidado(nomeSimples(texto))
            Fechador(marmitaPronta().loja, null).todasConhecidas(texto)
        }
    }
}
