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

    /** "Na verdade são 2" aparecia em "Confira o endereço. Está certo?", e com "1" ia para o papel do entregador. */
    @Test fun correcaoDoPedidoEDesistenciaNuncaViramEndereco() {
        val correcoes = listOf("na verdade são dois", "na verdade são 2", "na verdade quero 3", "na verdade é a grande", "quero 2 marmitas", "não, são 2", "são 2", "coloca mais uma marmita", "troca a marmita por outra", "são 2 marmitas", "troca a coca por suco", "muda pra G")
        val quantas = listOf("são duas", "não, são dois", "me vê mais duas", "quero só uma", "são seis")
        for (fala in correcoes + quantas) {
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.ENDERECO, c.parte)
            assertEquals(fala, null, c.p.endereco)
            assertEquals(fala, 1, c.p.montagem.carrinho.sumOf { it.quantidade })
            // Só a quantidade, solta, ou vai à casa como recado ou ele lê onde mudar: nunca some calada.
            if (fala in quantas) assertTrue("$fala: ${c.avisos}", c.p.observacao == fala || TelasDoFechamento.MUDE_NO_RESUMO in c.avisos) else assertEquals(fala, "", c.p.observacao)
            if (fala in correcoes) assertTrue("$fala: ${c.avisos}", TelasDoFechamento.MUDE_NO_RESUMO in c.avisos || TextosDaCasa.NAO_ANOTEI in c.avisos)
            assertEquals(fala, "Rua das Flores, 120", c.guarda("Rua das Flores, 120").p.endereco)
        }
        for (fala in listOf("não quero mais", "não quero mais nada", "deixa pra lá", "esquece", "ah, esquece isso", "deixa quieto", "não quero mais, obrigada", "não vou querer mais")) {
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.ENDERECO, c.parte)
            assertEquals(fala, null, c.p.endereco)
            assertEquals(fala, TextosDaCasa.PARA_CANCELAR, c.avisos)
            assertEquals(fala, "", c.p.observacao)
        }
    }

    /** Lugar de verdade com palavra parecida continua sendo o endereço. */
    @Test fun lugarComPalavraDeCorrecaoContinuaSendoEndereco() {
        for (fala in listOf(
            "Rua Dois Irmãos, 30", "São João, 45", "São 2 Irmãos 30", "na verdade é Rua B, 30", "na verdade é 45", "na verdade o número é 45", "Rua do Cancelo, 45", "Perto da cancela, casa 3",
            "Cancela do seu Zé, depois da ponte", "Quero que entregue na Rua A, 10", "manda na casa 2", "Bar da Marmita, 450", "Chácara da Pizza, 45", "Deixa com o vizinho do 12", "esquece, é 45", "Mais Saúde, 300",
            "na verdade é no 45", "errei, é no 45", "me enganei, é no 45", "na verdade é na 45", "muda o número pra 45", "troca o número pra 45", "muda pra 45", "era pra ser no 45", "45 no lugar de 54",
            "me enganei no número, 45", "troca o último número por 5", "na verdade 45", "45, na verdade", "coloca 45", "põe 45", "coloca 5", "na verdade é no segundo", "errei, é no dois", "na verdade era 5", "era 5", "na verdade é a última", "errei, é a segunda", "na verdade 45 g", "muda pra 45 m",
            "são 2 casas depois da marmita", "Passa Quatro 45", "troca o número da casa pra 45", "Quero receber no Bar do Zé, 45", "Sete de Setembro 45",
        )) {
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.endereco)
        }
        // Logo depois da rua, o número certo continua chegando ao entregador; a correção do pedido, não.
        val conf = noEndereco().diz("Rua das Flores, 54")
        for (fala in listOf("na verdade é no 45", "errei, é no 45", "muda o número pra 45", "era pra ser no 45", "na verdade é no segundo", "põe 45", "na verdade era 5", "na verdade é a última", "muda pra 45 m")) assertFalse(fala, foraDoEndereco(conf.p, fala, conf.loja))
        for (fala in listOf("na verdade são 2", "são 2 marmitas", "deixa quieto", "não quero mais, obrigada")) assertTrue(fala, foraDoEndereco(conf.p, fala, conf.loja))
    }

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
            "maximo 2g de sodio",
            "baixo sodio, 500mg",
            "zero sodio",
            "so 2g de sal",
            "2g de sal",
            "0,5g de sal",
            "pressao 16 por 10",
            "pressao 18x12",
            "pressao 16/10",
            "glicose 300",
            "glicemia 250",
            "renal, so 500ml de liquido",
            "dialise 3x",
            "coloquei 3 stents",
            "extracao de 2 sisos",
            "tirei 2 dentes",
            "só 1 colherzinha de sal",
            "2 colheres rasas de arroz",
            "infartei semana passada",
            "tive infarto semana passada",
            "no máximo 1 xícara de arroz",
            "só meia xícara de café",
            // Regressoes pegas na revisao (sem virgula apos numero/logradouro) e ANOTADO 4:
            "Rua 7 leite mata",
            "Rua 7 1 grama mata",
            "Rua X 100 5 dias de soro",
            "Vila Nova 10 gluten zero",
            "Avenida 15 lactose 0",
            "Rua das Flores bebe 11 meses",
            "Rua X 10 porco nem pensar",
            "Rua X 120 bebe",
            "Rua X 120 amendoim",
            "Rua X 120 camarao",
            "Rua X 120 crohn",
            "Rua X 120 celiaca",
            "Rua X 120 gastrite",
            "Rua X 120 refluxo",
            "Rua X 120 ulcera",
            "Rua X 20 operada ontem",
            "R 100 glicose 300",
            "R 100 dialise 3x",
            "Rua das Flores 120 so pastoso",
            "Rua 10 zero sodio",
            "Rua X 10 2g de sal",
            "Av. Brasil 100 celiaca",
            "Bairro Centro bariatrica",
            "Av. Brasil 1000 amamentando",
            "Rua X pressao 16 por 10",
            "farmacia remedio pressao 16/10",
            "farmacia cortou o sal",
            "3 dias com febre",
            "2 dias com vomito",
            "4 dias com diarreia",
            "5 dias de pos parto",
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

        // Hora de cirurgia não é pedido de horário de entrega.
        val cirurgia = noEndereco().guarda("fiz cirurgia às 10h, dieta pastosa")
        assertFalse(TelasDoFechamento.pareceEndereco("fiz cirurgia às 10h, dieta pastosa"))
        assertTrue(contaDeAlguem("fiz cirurgia às 10h, dieta pastosa"))
        assertEquals("fiz cirurgia às 10h, dieta pastosa", cirurgia.p.observacao)
        assertFalse(cirurgia.avisos, TextosDaCasa.ANOTEI_SEM_HORA in cirurgia.avisos)
        assertFalse(cirurgia.avisos, TextosDaCasa.OUTRA_HORA in cirurgia.avisos)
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
            "portaria só recebe até as 19h",
            "na verdade, 19:30, só depois das 20h",
            "e ai, 19:00, só recebo depois das 19h",
        )
        for (fala in horarios) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertFalse("contaDeAlguem | $fala", contaDeAlguem(fala))
            assertTrue("recadoDeEntregaOuMesa | $fala", recadoDeEntregaOuMesa(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(fala, c.falar.entendeu)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertTrue(c.avisos, TextosDaCasa.ANOTEI_SEM_HORA in c.avisos)
            assertFalse(c.avisos, TextosDaCasa.OUTRA_HORA in c.avisos)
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
            "portaria aguarda 2 min",
            "porteiro espera 3 min que eu desço",
            "porteiro manda 2 guardanapos",
        )
        for (fala in esperaEMesa) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertFalse("contaDeAlguem | $fala", contaDeAlguem(fala))
            assertTrue("recadoDeEntregaOuMesa | $fala", recadoDeEntregaOuMesa(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(fala, c.falar.entendeu)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertFalse(c.avisos, TextosDaCasa.ANOTEI_SEM_HORA in c.avisos)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
        }

        // "R$" não pode ser confundido com abreviação de rua ("r").
        for (fala in listOf("manda 4 guardanapos, tenho R$ 50", "espera 2 min, vou pagar R$ 100", "só sair depois das 19h, pago R$ 50")) {
            assertTrue("recadoDeEntregaOuMesa | $fala", recadoDeEntregaOuMesa(fala))
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            val c = noEndereco().guarda(fala)
            assertTrue(fala, c.p.observacao.startsWith(fala))
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
        }

        assertFalse(recadoDeEntregaOuMesa("manda 2 copos de suco"))
        assertFalse(recadoDeEntregaOuMesa("manda 2 colheres de arroz"))
        assertFalse(contaDeAlguem("quero uma xicara de cafe"))
        // HH:MM depois de virgula nao e "<rua>, <numero>".
        assertFalse(temIndicioDeEndereco(nomeSimples("urgente, 19:30, entregar só depois")))
        assertFalse(recadoDeEntregaOuMesa("urgente, 19:30, entregar só depois"))
    }

    @Test fun trocoEMaquinaNaoVaoAoPapelMasAvisamNaConferencia() {
        for (fala in listOf("nao esquece o troco de 50", "troco pra 100", "troco pra R$ 100", "traz a maquina de cartao")) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertFalse("recadoDeEntregaOuMesa | $fala", recadoDeEntregaOuMesa(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, "", c.p.observacao)
            assertTrue(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
            assertFalse(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
        }
        assertTrue(trocoSemEndereco("nao esquece o troco de 50"))
        assertTrue(trocoSemEndereco("troco pra R$ 100"))
        assertFalse(trocoSemEndereco("Sete de Setembro, 45, troco pra 100"))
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
            // Contraexemplos 3a do revisor (endereços sem Rua/Av ou com portaria/setor/parque/shopping/sala/loja)
            "Centro, 200, espera 2 min na portaria",
            "Centro, 200, entregar até 19h",
            "Sete de Setembro, 45, só sair depois das 19h",
            "Sete de Setembro, 45, manda 2 guardanapos",
            "Sete de Setembro, 45, troco pra 100",
            "Dom Pedro II, 300, aguarda 3 min na portaria",
            "Loteamento Boa Esperança, 12, manda 2 guardanapos",
            "Setor Oeste, 12, só depois das 19h",
            "Setor Sul, 10, espera 2 min",
            "Parque das Nações, 50, espera 2 min",
            "Shopping Center, loja 12, entregar até as 20h",
            "São José, 10, sala 2, aguarda 2 min",
            "Getúlio Vargas, 45, recebo até 19h",
            "Presidente Vargas, 500, esperar 3 min",
            "Duque de Caxias, 50, manda 4 guardanapos",
            "Barra Funda, 50, mandar 2 guardanapos",
            "Moema, 300, traz 2 garfos",
            "Pinheiros, 100, preciso de 2 colheres",
            // Contraexemplos 3b do revisor (Dias, Médico/Médici, semanas atras, Dr./clínica entregando, loja Dieta/Baixo Sal)
            "Rua 10 Dias, 5",
            "Av. 15 Dias, 100",
            "Rua Dr. 10 Dias, 5",
            "Travessa 2 Dias, 3",
            "Rua 30 Dias, 8",
            "Sete Dias, 50",
            "Rua das Flores, 120, perto da praça 7 dias",
            "Rua do Hospital, 30, casa da médica",
            "Rua das Flores, 120, consultório do médico",
            "Av. Central, 50, centro médico",
            "Centro Médico Paulista, 100",
            "Ed. Centro Médico, 50, sala 3",
            "Av. Getúlio Vargas, 10, apto do médico",
            "Av. Brasil, 500, sala da médica",
            "Rua das Flores, 120, posto médico",
            "Av. Emílio Garrastazu Médici, 100",
            "Presidente Médici, 100",
            "R. Dr. Médico Silva, 10",
            "Av. Dra. Ana Médica, 50",
            "R. Dr. Marcos Médici, 40",
            "Jardim das Flores, casa 3, 2 semanas atras da escola",
            "Dr. José pediu pra entregar no portão, 88",
            "Rua das Flores, 120, clínica mandou deixar no portão",
            "Rua do Café, 10, loja Dieta Natural",
            "Rua 15 de Novembro, 200, atrás da loja de dieta",
            "Av. Paulista, 1000, loja Baixo Sal",
            "Rua das Flores, 120, falar com a médica",
            "Rua das Flores, 120, médico de plantão",
            "instituto médico, 100",
        )
        for (rua in enderecos) {
            assertTrue("pareceEndereco | $rua", TelasDoFechamento.pareceEndereco(rua))
            assertFalse("contaDeAlguem | $rua", contaDeAlguem(rua))
            assertFalse("recadoDeEntregaOuMesa | $rua", recadoDeEntregaOuMesa(rua))
            assertFalse("trocoSemEndereco | $rua", trocoSemEndereco(rua))
            val c = noEndereco().guarda(rua)
            assertEquals(rua, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(rua, rua, c.p.endereco)
            assertEquals(rua, "", c.p.observacao)
            assertFalse(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
            assertEquals(rua, Parte.PAGAMENTO, c.faz("Está certo").parte)
        }
        // Referências sem número continuam sem falso positivo de contaDeAlguem.
        for (ref in listOf("instituto médico", "falar com a médica", "médico de plantão")) {
            assertFalse("contaDeAlguem | $ref", contaDeAlguem(ref))
        }
        // Um token + número com nome de comida (sem contexto de saúde) ou palavra só continua endereço.
        for (curto in listOf("Centro", "Camarão", "Peixe 12", "Camarão 5")) {
            assertTrue("pareceEndereco | $curto", TelasDoFechamento.pareceEndereco(curto))
        }
    }

    @Test(timeout = 5_000) fun textoRepetidoNoEnderecoNaoPrendeORobo() {
        for (pedaco in listOf("doutor joao ", "espera ", "depois das ", "2 min ", "manda 4 ", "10 dias ", "rua a ")) {
            val texto = pedaco.repeat(200)
            TelasDoFechamento.pareceEndereco(texto)
            contaDeAlguem(texto)
            recadoDeEntregaOuMesa(texto)
            trocoSemEndereco(texto)
        }
    }
}
