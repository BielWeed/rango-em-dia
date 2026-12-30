package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Correção estrutural de RECADO no passo do endereço (famílias A-D + horário) e falso positivo de "ele abre" em Duvidas.kt. */
class RecadoEnderecoEDuvidaHorarioTest {
    private val loja = Fechando(marmita()).loja

    private fun Fechando.guarda(vararg baloes: String): Fechando {
        val antes = p
        diz(*baloes)
        a = guardarAFrase(antes, falar, baloes.toList(), habitual, loja)
        p = a.pedido
        return this
    }

    private fun noEndereco() = marmitaPronta().faz("Finalizar", "Entregar", "Centro")

    // ---- 1. Duvidas.kt: falso positivo de "ele abre" / portão / porta / interfone / embalagem

    @Test fun portaoPortaEAparelhoNaoDisparamDuvidaDeHorario() {
        val naoHorario = listOf(
            "o portao automatico ta no manual hoje empurra devagar q ele abre",
            "o portao automatico ta no manual, nao abre sozinho",
            "o portao nao abre",
            "a porta abre pra dentro",
            "o portao abre pra fora",
            "empurra devagar q ele abre",
            "puxa forte que ela abre",
            "chama o porteiro que ele abre",
            "o portao fica aberto",
            "a porta ta aberta",
            "a campainha nao funciona",
            "o interfone nao ta funcionando",
            "o elevador nao funciona",
            "o portao automatico nao esta funcionando",
            "a embalagem nao abre",
            "a tampa do pote nao abre",
            "o link nao abre",
            "o app nao funciona",
        )
        for (fala in naoHorario) {
            assertFalse("perguntaDeHorario | $fala", perguntaDeHorario(fala, loja))
            assertFalse("falaDeHorarioDaCasa | $fala", falaDeHorarioDaCasa(fala, loja))
            assertNull("respostaDaCasa | $fala", respostaDaCasa(fala, loja))
        }
    }

    @Test fun perguntasReaisDeHorarioContinuamFuncionando() {
        val perguntas = listOf(
            "voces abrem que horas?",
            "ta aberto hoje?",
            "que horas abre?",
            "abre domingo?",
            "abre hoje?",
            "vai abrir amanha?",
            "a loja ta aberta?",
            "voces funcionam domingo?",
            "como funciona o horario de voces?",
            "funciona ate que horas?",
            "quando que abre?",
            "que dia que abre?",
            "ele abre domingo?",
            "ele abre hoje?",
            "o portao nao funciona, que horas voces abrem?",
            // Contraexemplos BLOQUEIA #2: pronomes soltos, 2 cláusulas (objeto + loja), app/site dizendo status
            "ela abre?",
            "eles abrem?",
            "eles tao funcionando?",
            "ele ta funcionando?",
            "eles funcionam?",
            "quando ela abre?",
            "quando eles abrem?",
            "sera que eles abrem?",
            "eles abrem de domingo?",
            "eles abrem a noite?",
            "ele abre pra almoco?",
            "a pizzaria, ela abre de noite?",
            "a porta ta fechada ta aberto?",
            "a porta ta fechada ainda ta aberto?",
            "o interfone nao funciona ta aberto?",
            "o telefone nao funciona tao abertos?",
            "no app diz que ta aberto?",
            "no site fala que tao fechados?",
            "no site fala que ta aberto?",
            "o portao automatico ta no manual, ta aberto?",
        )
        for (fala in perguntas) {
            assertTrue("perguntaDeHorario | $fala", perguntaDeHorario(fala, loja))
            assertNotNull("respostaDaCasa | $fala", respostaDaCasa(fala, loja))
        }
    }

    @Test fun portaoNoManualViraRecadoEmMontandoCarrinhoEEndereco() {
        val fala = "o portao automatico ta no manual hoje empurra devagar q ele abre"
        assertNull(respostaDaCasa(nomeSimples(fala), loja))

        val montando = Fechando(marmita()).comeca().faz("Marmita").guarda(fala)
        assertEquals(fala, montando.p.observacao)
        assertTrue(montando.avisos, "Vai como recado" in montando.avisos)

        val carrinho = marmitaPronta().guarda(fala)
        assertEquals(fala, carrinho.p.observacao)
        assertTrue(carrinho.avisos, "Vai como recado" in carrinho.avisos)

        val endereco = noEndereco().guarda(fala)
        assertEquals(Parte.CONFERE_ENDERECO, endereco.parte)
        assertEquals(fala, endereco.p.observacao)
        assertTrue(endereco.texto, TextosDaCasa.ERA_RECADO in endereco.texto)
        assertFalse(endereco.texto, TextosDaCasa.NAO_PARECE_ENDERECO in endereco.texto)
    }

    // ---- 2. Família A: preparo / corte / ponto / porção com número no passo do endereço

    @Test fun familiaAPreparoCorteEPontoNoEnderecoVaoAoPapel() {
        val frases = listOf(
            "a pizza bem assada com a borda mais crocante e cortada em 12 pedacos pfv",
            "corta a pizza em 8",
            "pizza cortada em 8",
            "marmita dividida em 2",
            "lanche partido em 2",
            "pizza grande cortada em 8, borda recheada",
            "bife bem passado e 1 ao ponto",
            "corta a pizza em 8 fatias por favor",
            "divide em 2 marmitas separadas",
            "manda 1 bife bem passado e 1 ao ponto",
            "batata bem fritinha e crocante, divide em 2 potes",
            "ovo bem molinho e arroz bem quentinho, separa em 2 embalagens",
            "capricha na farofa e corta em 4 partes",
            "refri bem geladinho, sem gelo, 2 copos descartaveis",
        )
        for (fala in frases) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertTrue("recadoDeEntregaOuMesa | $fala", recadoDeEntregaOuMesa(fala))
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

    // ---- 3. Família B: descartáveis / sachês / condimentos com número no passo do endereço

    @Test fun familiaBDescartaveisSachesECondimentosNoEnderecoVaoAoPapel() {
        val frases = listOf(
            "manda 2 copinhos descartaveis e 3 saches de azeite pro pessoal aqui da obra",
            "coloca 4 saches de ketchup e 3 de maionese pfv",
            "traz 3 saches de shoyu e 2 hashis",
            "manda 2 pratinhos descartaveis e 5 guardanapos",
            "manda 3 garfinhos e 3 faquinhas descartaveis",
            "coloca 2 potinhos de molho de pimenta e 2 de vinagrete",
            "manda 4 copos descartaveis e 2 canudos",
            "traz uns 3 saches de mostarda pro pessoal do escritorio",
        )
        for (fala in frases) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertTrue("recadoDeEntregaOuMesa | $fala", recadoDeEntregaOuMesa(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
        }
        assertFalse(recadoDeEntregaOuMesa("manda 2 copos de suco"))
        assertFalse(recadoDeEntregaOuMesa("manda 2 colheres de arroz"))
        // Contraexemplos BLOQUEIA #4: comida vendida em potinho/pratinho não é recado de descartável.
        assertFalse(recadoDeEntregaOuMesa("manda 3 potinhos de acai"))
        assertFalse(recadoDeEntregaOuMesa("quero 2 potinhos de sorvete"))
        assertFalse(recadoDeEntregaOuMesa("manda 2 pratinhos de feijoada"))
        // Mas potinhos de condimento seguem reconhecidos.
        assertTrue(recadoDeEntregaOuMesa("manda 2 potinhos de ketchup"))
        assertTrue(recadoDeEntregaOuMesa("manda 2 potinhos de azeite"))
    }

    @Test fun trocaDeItemComPoteOuDescartavelEmOutraClausulaContinuaEnsinandoAMudarOPedido() {
        for (fala in listOf(
            "manda mais 2 potes de acai",
            "coloca mais 1 pote de sorvete",
            "aumenta pra 2 marmitas e manda 2 copinhos descartaveis",
            "aumenta pra 2 marmitas e manda 2 garfinhos",
        )) {
            val r = noResumo().guarda(fala)
            assertTrue("deveria avisar para mudar o pedido: $fala | ${r.avisos}", "Para mudar o pedido, mande 3." in r.avisos)
        }
        // Recado puro de descartável sem aumentar item do pedido continua indo ao papel sem avisar de troca.
        val puro = noResumo().guarda("manda 2 copinhos descartaveis e 3 saches de azeite")
        assertEquals("manda 2 copinhos descartaveis e 3 saches de azeite", puro.p.observacao)
        assertFalse(puro.avisos, "Para mudar o pedido" in puro.avisos)
    }

    // ---- 4. Família C: chegada / contato / espera / portão / cachorro / travessa sem nome

    @Test fun familiaCInstrucaoDeChegadaPortaoECachorroNoEnderecoVaoAoPapel() {
        val frases = listOf(
            "se eu nao atender na hora me liga e espera uns 5 minutinhos q to saindo do banho",
            "quando estiver a uns 10 min de chegar manda um oi q eu ja fico no portao",
            "o cachorro fica solto na garagem entao nao entra no portao so chama pelo muro",
            "o portao automatico ta no manual hoje empurra devagar q ele abre",
            "chama no portao dos fundos pela travessa pq a frente da loja ja fechou",
            "me avisa uns 5 minutinhos antes de chegar que eu ja desco",
            "nao toca a campainha pq o bebe ta dormindo, manda um zap quando chegar",
            "o pitbull fica solto no quintal, nao entra no portao, bate palma",
            "a campainha ta quebrada, chama no portao ou manda um oi no whats",
            "o interfone nao funciona, me liga quando estiver chegando",
            "a porta abre pra dentro, empurra forte que ela abre",
            "nao buzina por favor, chama pelo muro",
            "toca no interfone 108 que eu ja desco",
            "interfone 402 nao funciona, me liga",
            "campainha 2 ta quebrada, chama no zap",
            "portao 2 ta no manual, empurra devagar",
            "cuidado com o cachorro na porta, ele pula",
        )
        for (fala in frases) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
        }
    }

    // ---- 5. Família D: instruções puras de portaria/consultório SEM logradouro

    @Test fun familiaDInstrucaoPuraDePortariaOuConsultorioSemLogradouroVaiAoPapel() {
        val frases = listOf(
            "pode deixar na portaria com o seu nilton e avisa q e pro apto 402",
            "sobe ate o 3 andar e deixa na porta do consultorio 304 to em atendimento",
            "pode deixar na portaria com o porteiro e avisar que e pro apto 105",
            "deixa na recepcao com a dona ana e avisa que e pra sala 208",
            "sobe ate o 2 andar e deixa na porta do escritorio 201",
            "deixa pendurado no portao que to em reuniao",
            "sou do 402, pode deixar no muro",
            "sou do 402, pode deixar com o vizinho",
            "fala que e pro apto 402, pode deixar na portaria",
            "favor deixar na portaria pro 402",
            "moco deixa na portaria pro 402",
            "tudo bem pode deixar pro 402 na portaria",
        )
        for (fala in frases) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertTrue("recadoDeEntregaOuMesa | $fala", recadoDeEntregaOuMesa(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
        }
    }

    @Test fun trocoENotaSemEnderecoNaoViramEnderecoValido() {
        val frases = listOf(
            "leva troco pra 50",
            "levar troco pra 100",
            "tem troco pra 50",
            "dinheiro troco pra 100",
            "pagamento em dinheiro troco pra 100",
            "pago em dinheiro troco pra 50",
            "nota de 50",
            "nota de 100, precisa de troco",
        )
        for (fala in frases) {
            assertTrue("trocoSemEndereco | $fala", trocoSemEndereco(fala))
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, "", c.p.observacao)
            assertTrue(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
            assertFalse(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
        }
    }

    // ---- 6. Horário marcado no passo do endereço (inclusive com "em casa" / "do serviço")

    @Test fun horarioMarcadoNoEnderecoVaiAoPapelComAvisoDeNaoMarcarHora() {
        val frases = listOf(
            "entrega so depois das 19h30 que nao tem ninguem em casa",
            "chego do servico as 12h15, entrega so depois",
            "chego do servico as 12h15",
            "chego em casa as 19h, so entrega depois",
            "chego em casa do servico as 19h, entrega so depois",
            "saio do trabalho as 18h30 pode entregar depois",
            "por volta das 20h por favor",
        )
        for (fala in frases) {
            assertFalse("pareceEndereco | $fala", TelasDoFechamento.pareceEndereco(fala))
            assertTrue("recadoDeEntregaOuMesa | $fala", recadoDeEntregaOuMesa(fala))
            val c = noEndereco().guarda(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue(c.texto, TextosDaCasa.ERA_RECADO in c.texto)
            assertTrue(c.avisos, TextosDaCasa.ANOTEI_SEM_HORA in c.avisos)
            assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
        }
    }

    // ---- 7. Bateria pesada de endereços reais brasileiros: ZERO falsos positivos

    @Test fun bateriaPesadaDeEnderecosReaisBrasileirosZeroFalsoPositivo() {
        val enderecos = listOf(
            "Rua das Flores, 120, portão azul",
            "Av. Brasil 450 apto 302 bloco B",
            "Travessa São João, 18, fundos",
            "Rua Paraná 88, casa do cachorro, perto da padaria",
            "Av. Paulista, 1000, consultório 304, 3º andar",
            "Condomínio Solar, bloco 2, apto 402, deixar na portaria",
            "Rua 15 de Novembro, 200, em frente à obra",
            "Rua das Flores, 120, pode deixar na portaria com o seu Nilton",
            "Av. Central 200, chama no portão dos fundos",
            "Rua das Palmeiras, 45, o portão tá no manual empurra devagar",
            "Rua São Pedro, 12, o cachorro fica solto na garagem",
            "Travessa das Acácias, 12, portão branco",
            "Travessa 7 de Setembro, 55, fundos",
            "Tv. do Comércio, 10, em frente ao salão",
            "Alameda Santos, 500, bloco A apto 12",
            "Praça da Matriz, 12, ao lado da padaria",
            "Estrada do Campo, km 12, casa 3",
            "Rodovia Fernão Dias, km 45, portaria 2",
            "Condomínio Residencial Parque das Flores, bloco 4, apto 12",
            "Conjunto Habitacional Esperança, quadra 3, lote 12",
            "Residencial Bela Vista, torre 2, apto 402, deixar na portaria",
            "Edifício Comercial Centro, 3º andar, consultório 304",
            "Quadra 12 Lote 5, Casa 2, portão preto",
            "Beco do Sossego, 12, fundos",
            "Viela São Lucas, 8, casa 1",
            "Largo do Machado, 120, sala 304",
            "Jardim Primavera, rua 12, casa 8, perto do salão",
            "Vila Madalena, rua Harmonia 120, em frente à obra",
            "Parque Industrial, galpão 12, portaria dos fundos",
            "Rua da Borda, 12",
            "Borda do Campo, 12",
            "Borda do Campo 12",
            "Bloco 2 apto 304",
            "apto 402",
            "Rua dos Descartáveis, 12, loja 3",
            "Rua 12 de Outubro, 12, salão da Ana",
            "Rua das Flores, 120, entrega só depois das 19h30",
            "Av. Brasil, 300, manda 2 copinhos descartáveis",
            // Contraexemplos BLOQUEIA #1 e #4: endereços sem vírgula, Boa/Bom, data de rua, nome longo, abreviações, Travessa letra, parte/a parte
            "Duque de Caxias 120, deixar na portaria",
            "Sete de Setembro 45, deixar na portaria",
            "Getulio Vargas 45, chama no portao",
            "Tiradentes 450, o portao ta no manual",
            "Dom Pedro II 300, espera 3 min na portaria",
            "Centro 200, entregar ate 19h",
            "Sete de Setembro 45 apto 201, deixar na portaria",
            "Boa Vista, 80, deixar na portaria",
            "Boa Esperança, 120, deixar na portaria",
            "Bom Retiro, 100, deixar na portaria",
            "15 de Novembro, 200, deixar na portaria",
            "15 de Novembro 200, deixar na portaria",
            "Nossa Senhora das Gracas do Carmo, 120, deixar na portaria",
            "Rod. Anhanguera 500, deixar na portaria",
            "Al. Santos 500, chama no portao",
            "Pca da Matriz 30, o portao ta no manual",
            "Estr. Velha 40, espera 2 min",
            "Travessa E 12, chama no portao",
            "Sete de Setembro 45, parte 2",
            "Duque de Caxias 120, entrada a parte",
        )
        for (rua in enderecos) {
            assertTrue("pareceEndereco | $rua", TelasDoFechamento.pareceEndereco(rua))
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

    // ---- 8. ReDoS / tempo < 50 ms em strings adversariais longas

    @Test(timeout = 5_000) fun regrasNovasNaoTravamEmStringsAdversariaisLongas() {
        val pedacos = listOf(
            "portao automatico ta no manual ",
            "empurra devagar q ele ",
            "cachorro fica solto ",
            "travessa da frente ",
            "cortada em 12 ",
            "manda 2 copinhos ",
            "pode deixar na portaria ",
            "chego do servico as ",
            "espera uns 5 ",
            "duque de caxias ",
            "nota de 50 ",
            "pizza cortada ",
        )
        for (pedaco in pedacos) {
            val texto = pedaco.repeat(200) + "#z"
            val inicio = System.nanoTime()
            falaDeHorarioDaCasa(texto, loja)
            TelasDoFechamento.pareceEndereco(texto)
            recadoDeEntregaOuMesa(texto)
            val ms = (System.nanoTime() - inicio) / 1_000_000
            assertTrue("lento ($ms ms) para '$pedaco'", ms < 50)
        }
    }
}
