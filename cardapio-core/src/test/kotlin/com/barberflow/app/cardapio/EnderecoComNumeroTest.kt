package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Saúde, prescrição e recados com número no passo do endereço não passam por rua, e endereços reais brasileiros ficam intactos. */
class EnderecoComNumeroTest {
    private fun Fechando.guarda(vararg baloes: String): Fechando {
        val antes = p; diz(*baloes); a = guardarAFrase(antes, falar, baloes.toList(), habitual, loja); p = a.pedido; return this
    }

    private fun noEndereco() = marmitaPronta().faz("Fechar", "Entregar", "Centro")

    @Test fun saudeComNumeroSemPronomeVaiAoPapel() {
        val frases = listOf(
            "o doutor liberou só 2 colher de sal por dia, capricha no sem",
            "operei faz 10 dias, so pastoso",
            "faz 1 semana q tirei a vesicula",
            "fiz cirurgia há 5 dias, sem fritura",
            "nutricionista liberou 3 colheres de arroz",
            "gestante de 30 semanas, pouco sal",
            "fiz bariátrica faz 2 meses",
            "a médica pediu pouco sal por causa da pressão alta",
            "tirei o siso faz 3 dias, dieta pastosa",
            "o cardiologista cortou o sal, nada de fritura",
            "ovo dá choque nele, já foi 3 vezes pro hospital",
            "saí da cirurgia ontem, dieta pastosa por 7 dias",
            "lúpus, 15 anos já, alho me ataca",
        )
        for (fala in frases) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertTrue("contaDeAlguem | $fala", contaDeAlguem(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(fala, c.falar.entendeu)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
            val corrigido = c.faz("Corrigir").guarda("Rua das Flores, 120")
            assertEquals(fala, "Rua das Flores, 120", corrigido.p.endereco)
            assertEquals(fala, fala, corrigido.p.observacao)
            assertEquals(fala, Parte.PAGAMENTO, corrigido.faz("Está certo").parte)
        }
    }

    @Test fun recadoDeHorarioEsperaEMesaComNumeroVaiAoPapel() {
        val horarios = listOf(
            "só sair depois das 19h",
            "chego depois das 20h",
            "entregar a partir das 18:30",
            "chego às 20h",
            "antes das 12h",
            "lá pelas 19h30",
            "entregar até as 19h",
        )
        for (fala in horarios) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertFalse("contaDeAlguem | $fala", contaDeAlguem(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(fala, c.falar.entendeu)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertTrue(c.avisos, TextosDaCasa.OUTRA_HORA in c.avisos)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
        }

        val esperaEMesa = listOf(
            "o entregador pode esperar 2 min q vou descer",
            "espera 5 minutos na portaria",
            "motoboy aguarda 3 min que eu desço",
            "2 min na portaria",
            "manda 4 guardanapo pelo menos",
            "manda 6 canudos",
            "traz 2 garfos",
            "coloque 3 colheres",
            "preciso de 4 copos descartaveis",
            "manda 2 saches",
        )
        for (fala in esperaEMesa) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertFalse("contaDeAlguem | $fala", contaDeAlguem(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(fala, c.falar.entendeu)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertFalse(c.avisos, TextosDaCasa.OUTRA_HORA in c.avisos)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
        }

        assertFalse(recadoDeEntregaOuMesa("manda 2 copos de suco"))
    }

    @Test fun trocoEMaquinaNaoVaoAoPapelMasAvisamNaConferencia() {
        for (fala in listOf("nao esquece o troco de 50", "troco pra 100", "traz a maquina de cartao")) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, "", c.p.observacao)
            assertTrue(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
            assertFalse(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
        }
    }

    @Test fun enderecosReaisBrasileirosNuncaViramRecado() {
        val enderecos = listOf(
            "Rua das Flores, 120",
            "Av. Brasil 1500 ap 201",
            "Rua 7 de Setembro, 45",
            "Quadra 10 Lote 2 Casa 3",
            "Rua do Doutor João, 88",
            "Rua Doutor João Dias, 120",
            "Rua Padre João Dias, 120",
            "Av. Poeta Gonçalves Dias, 120",
            "Rua Dona Maria do Carmo Dias, 100",
            "Rua Presidente Doutor João Liberato, 88",
            "Rua do Sal, 12",
            "Av. Antônio José do Sal, 12",
            "Travessa 1 de Maio, 100",
            "Alameda das Colheres, 5",
            "Estrada Velha km 12",
            "Rodovia BR 116 km 25",
            "Bloco 2 apto 304",
            "Avenida 15 de Novembro, 200",
            "Rua da Saúde, 55",
            "Condomínio Vila Verde casa 7",
            "Avenida Sem Nome, 40",
            "Rua das Flores, 120, casa do doutor",
            "Rua das Flores, 120, falar com a Dra. Ana",
            "Rua das Flores, 120, perto do mercado do Dias",
            "Rua das Flores, 120, só sair depois das 19h",
            "Rua das Flores, 120, espera 2 min que desço",
            "Rua das Flores, 120, manda 4 guardanapos",
            "Rua das Flores, 120, troco pra 50",
            "Rua do Troco, 50",
            "Rua dos Guardanapos, 4",
            "Boa Esperança, 120",
            "Estrada Boa Esperança km 2",
            "Tiradentes 10 H",
            "Tiradentes 450",
            "Sete de Setembro 12 h",
            "Minas Gerais 120",
            "Getúlio Vargas 45",
            "Rua do Hospital, 30, casa do médico",
            "Rua das Flores, 120, em frente à clínica de cirurgia",
            "hospital Santa Clara falar com o Rui",
            "Rua 24 de Maio, 10, portão branco",
            "Praça dos 3 Poderes, 1",
            "Rua 2 de Julho, 100, casa 1",
            "Loteamento Vila Nova, Q 4 L 8",
            "Setor Oeste, Rua 12, Casa 5",
        )
        for (rua in enderecos) {
            assertTrue("pareceEndereco | $rua", TelasDoFechamento.pareceEndereco(rua))
            assertFalse("contaDeAlguem | $rua", contaDeAlguem(rua))
            assertFalse("recadoDeEntregaOuMesa | $rua", recadoDeEntregaOuMesa(rua))
            val c = noEndereco().guarda(rua)
            assertEquals(rua, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(rua, rua, c.p.endereco)
            assertEquals(rua, "", c.p.observacao)
            assertFalse(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
            assertEquals(rua, Parte.PAGAMENTO, c.faz("Está certo").parte)
        }
    }

    @Test(timeout = 5_000) fun textoRepetidoNoEnderecoNaoPrendeORobo() {
        for (pedaco in listOf("doutor joao ", "espera ", "depois das ", "2 min ", "manda 4 ", "10 dias ")) {
            val texto = pedaco.repeat(200)
            TelasDoFechamento.pareceEndereco(texto)
            contaDeAlguem(texto)
            recadoDeEntregaOuMesa(texto)
        }
    }
}
