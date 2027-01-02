package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.ehPedidoNoLugarDoNome
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P76: cliente novo que responde "Qual é o seu nome?" com o que quer comer, frase de cliente antigo ou começo genérico
 * não vira cliente com esse nome. Casas de exemplo de marmita e de pizza de [SampleRestaurante].
 */
class PedidoNoLugarDoNomeTest {

    private class Papo(
        val cardapio: CardapioDaCasa,
        val cliente: CustomerProfile = AdegaTestFixture.newCustomer(),
    ) {
        private var chaves = 0
        private val conversa = ConversaDoRestaurante { "p76-${++chaves}" }
        var s: OrderConversationState = OrderConversationState(orderKey = "p76-0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as? OrderReply.Texto)?.corpo

        fun loja(): LojaNoTurno {
            val agora = Instant.parse("2026-12-25T12:00:00-03:00")
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
                .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 1_320) } }
            return SampleRestaurante.loja(cardapio, agora)
                .copy(casa = casaNoTurno(cardapio, turnos, CasaAgora(), agora, SampleRestaurante.FUSO))
        }

        private fun ctx(): OrderTurnContext {
            val loja = loja()
            return AdegaTestFixture.context(customer = cliente, now = loja.agora.toEpochMilli()).copy(loja = loja)
        }

        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                d = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx()) as OrderDecision.Reply
                s = d.next
            }
            return this
        }
    }

    private val marmita = SampleRestaurante.cardapio("marmita")
    private val pizza = SampleRestaurante.cardapio("pizza")
    private val casas = listOf("marmita" to marmita, "pizza" to pizza)

    private fun perguntaNome(cardapio: CardapioDaCasa): Papo = Papo(cardapio).diz("oi").also {
        assertEquals(OrderStep.ASK_NAME, it.s.step)
    }

    private fun assertRecusadoComoNome(rotulo: String, cardapio: CardapioDaCasa, frase: String) {
        val p = perguntaNome(cardapio).diz(frase)
        assertEquals("$rotulo / '$frase' segue em ASK_NAME", OrderStep.ASK_NAME, p.s.step)
        assertTrue("$rotulo / '$frase' não emite ConfirmName: ${p.d.effects}", p.d.effects.none { it is OrderEffect.ConfirmName })
        assertNomeDeNovo("$rotulo / '$frase'", p.fala, frase)
    }

    /** O que a casa vende é reconhecido, e o nome continua pedido; o resto lê que não deu para entender. */
    private fun assertNomeDeNovo(onde: String, dito: String?, frase: String = "") {
        val fala = dito
        if (fala == TextosDaCasa.JA_VEJO) return
        assertTrue("$onde pede o nome de novo: $fala", fala == TextosDaCasa.NOME_RUIM || fala == "Oi! 👋\n\n${TextosDaCasa.QUAL_NOME}" || fala == "Por nada! 😊\n\n${TextosDaCasa.QUAL_NOME}" || (fala.orEmpty().removePrefix("Vai como recado junto com o seu pedido: \"${frase.trim()}\"\n\n").startsWith("Já procuro *") && "Antes, qual é o seu nome?" in fala.orEmpty()))
    }

    private fun assertAceitoComoNome(rotulo: String, cardapio: CardapioDaCasa, frase: String, esperado: String? = null) {
        val p = perguntaNome(cardapio).diz(frase)
        val confirmado = p.d.effects.filterIsInstance<OrderEffect.ConfirmName>().singleOrNull()
        assertTrue("$rotulo / '$frase' deveria confirmar nome (fala=${p.fala})", confirmado != null)
        if (esperado != null) {
            assertEquals("$rotulo / '$frase'", esperado, confirmado!!.name)
        }
        assertTrue("$rotulo / '$frase' saiu de ASK_NAME", p.s.step != OrderStep.ASK_NAME)
    }

    private fun casaComNomesDeGente(): CardapioDaCasa {
        val cardapio = Cardapio("c1", "Pizzas e Pratos", TipoCardapio.PRINCIPAL)
        val categoria = Categoria("cat1", cardapio.id, "Especiais")
        val itemDonaMaria = Item("i-dm", categoria.id, "Dona Maria", precoCents = 2_500L)
        val itemDonaBenta = Item("i-db", categoria.id, "Dona Benta", precoCents = 2_600L)
        val itemRomeu = Item("i-rj", categoria.id, "Romeu e Julieta", precoCents = 3_200L)
        val itemEmpadao = Item("i-emp", categoria.id, "Empadão", precoCents = 2_000L)
        val pizzaItem = Item("i-pz", categoria.id, "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES)
        val opGrande = OpcaoDaCasa("o-g", "Grande")
        val opMargarida = OpcaoDaCasa("o-mg", "Margarida")
        val opCalabresa = OpcaoDaCasa("o-cb", "Calabresa")
        val opSertaneja = OpcaoDaCasa("o-st", "Sertaneja")
        val etapaTam = Etapa("e-tam", pizzaItem.id, TipoEtapa.TAMANHO, "tamanho", Limite(1, 1))
        val etapaSab = Etapa("e-sab", pizzaItem.id, TipoEtapa.SABORES, "sabores", Limite(1, 2))
        val tamGrande = OpcaoDaEtapa("oe-g", etapaTam.id, opGrande.id, precoCents = null)
        return CardapioDaCasa(
            cardapios = listOf(cardapio),
            categorias = listOf(categoria),
            itens = listOf(itemDonaMaria, itemDonaBenta, itemRomeu, itemEmpadao, pizzaItem),
            etapas = listOf(etapaTam, etapaSab),
            opcoes = listOf(
                tamGrande,
                OpcaoDaEtapa("oe-mg", etapaSab.id, opMargarida.id, precoPorTamanho = mapOf(tamGrande.id to 4_800L)),
                OpcaoDaEtapa("oe-cb", etapaSab.id, opCalabresa.id, precoPorTamanho = mapOf(tamGrande.id to 4_800L)),
                OpcaoDaEtapa("oe-st", etapaSab.id, opSertaneja.id, precoPorTamanho = mapOf(tamGrande.id to 4_800L), ativa = false),
            ),
            lista = listOf(opGrande, opMargarida, opCalabresa, opSertaneja),
        )
    }

    @Test
    fun frasesDoProblemaSaoRecusadasNaMarmitariaENaPizzaria() {
        val frases = listOf(
            "marmita",
            "pizza grande",
            "Uma pizza",
            "Duas marmitas",
            "Calabresa",
            "X-tudo",
            "Meia calabresa meia frango",
            "Frango com catupiry",
            "Sou cliente",
            "Já sou cliente",
            "Ja sou cliente",
            "É a marmita",
            "E a marmita",
        )
        for ((rotulo, cardapio) in casas) {
            for (frase in frases) {
                assertRecusadoComoNome(rotulo, cardapio, frase)
            }
        }
    }

    @Test
    fun comecoComQuantidadeOuArtigoDeCompraEhRecusado() {
        val frases = listOf(
            "Um pastel", "Uma pizza", "Uns salgados", "Umas esfirras",
            "Kibe", "Quibe", "Me vê uma pizza", "Vou querer uma pizza", "Por favor uma pizza", "Moça uma marmita", "Estou com fome", "Delivery", "Dois sucos", "Duas marmitas", "Três coxinhas", "Quatro queijos",
            "Cinco esfirras", "Seis brigadeiros", "Sete salgados", "Oito peças",
            "Nove esfirras", "Dez coxinhas", "Meia calabresa", "Mais uma",
            "Outro sabor", "Outra marmita",
            "Só calabresa", "Só marmita", "Só a marmita", "Só uma pizza", "Só frango com catupiry",
        )
        for ((rotulo, cardapio) in casas) {
            for (frase in frases) {
                assertRecusadoComoNome(rotulo, cardapio, frase)
            }
        }
    }

    @Test
    fun soAnaEAnaEApresentacoesSeguemComoNome() {
        val casos = listOf(
            "Só Ana" to "Só Ana",
            "So Ana" to "So Ana",
            "Só a Ana" to "Só A Ana",
            "É a Ana" to "Ana",
            "E a Ana" to "Ana",
            "E o João" to "João",
            "Me chamo Ana" to "Ana",
            "Meu nome é Ana" to "Ana",
            "Eu me chamo Ana" to "Ana",
            "Eu sou Ana" to "Ana",
            "Eu sou o Pedro" to "Pedro",
            "Pode me chamar de Lu" to "Lu",
        )
        for ((rotulo, cardapio) in casas) {
            for ((frase, esperado) in casos) {
                assertAceitoComoNome(rotulo, cardapio, frase, esperado)
            }
        }
    }

    @Test
    fun itemCategoriaSaborOuOpcaoAtivosDoCardapioSaoRecusados() {
        val naMarmita = listOf(
            "Marmitas", "Bebidas", "Frango grelhado", "Carne de panela", "Bife acebolado",
            "Arroz", "Feijão", "Macarrão", "Salada", "Farofa", "Água", "Suco natural", "Refrigerante lata",
            "Carne", "Portuguesa",
        )
        for (frase in naMarmita) assertRecusadoComoNome("marmita", marmita, frase)

        val naPizza = listOf(
            "Pizzas", "Bebidas", "Calabresa", "Muçarela", "Portuguesa", "Frango com requeijão",
            "Quatro queijos", "Borda de requeijão", "Borda de cheddar", "Broto", "Grande", "Água",
            "Carne",
        )
        for (frase in naPizza) assertRecusadoComoNome("pizza", pizza, frase)
    }

    @Test
    fun itemOuComidaSeguidoDeComSemDeEEOutraComidaEhRecusado() {
        val frases = listOf(
            "Frango com catupiry",
            "Calabresa sem cebola",
            "Calabresa com queijo",
            "Bife acebolado sem cebola",
            "Arroz e feijão",
            "Pastel de carne",
            "Marmita de frango",
            "Água com gás",
            "Calabresa e muçarela",
        )
        for ((rotulo, cardapio) in casas) {
            for (frase in frases) {
                assertRecusadoComoNome(rotulo, cardapio, frase)
            }
        }
        val custom = casaComNomesDeGente()
        assertRecusadoComoNome("custom", custom, "Empadão de frango")
        assertRecusadoComoNome("custom", custom, "Empadão sem azeitona")
        assertRecusadoComoNome("custom", custom, "Dona Maria com queijo")
    }

    @Test
    fun itemCategoriaOuSaborInativoNaoBarraNome() {
        val base = casaComNomesDeGente()
        val comDonaMariaDesligada = base.copy(
            itens = base.itens.map { if (it.nome == "Dona Maria") it.copy(ativo = false) else it },
        )
        // Item desligado ("Dona Maria") e sabor desligado ("Sertaneja") não barram nem na 1ª tentativa.
        assertAceitoComoNome("inativo", comDonaMariaDesligada, "Dona Maria", "Dona Maria")
        assertAceitoComoNome("inativo", base, "Sertaneja", "Sertaneja")
    }

    @Test
    fun frasesDeQuemJaEhClienteOuPedeODeSempreSaoRecusadas() {
        val frases = listOf(
            "Sou cliente",
            "Já sou cliente",
            "Ja sou cliente",
            "Sou cliente antigo",
            "Cliente",
            "Sou eu",
            "Eu mesmo",
            "O mesmo de sempre",
            "O de sempre",
        )
        for ((rotulo, cardapio) in casas) {
            for (frase in frases) {
                assertRecusadoComoNome(rotulo, cardapio, frase)
            }
        }
    }

    @Test
    fun comecosGenericosSaoRecusadosNaPerguntaDoNome() {
        val recusamDireto = listOf(
            "Eu", "Eu quero", "Já", "Pode", "Pode mandar", "Dá pra", "Dá para",
            "Hoje", "Agora",
            "Segunda-feira", "Terça-feira", "Quarta-feira", "Quinta-feira", "Sexta-feira",
            "Na segunda", "Na terça", "Na quarta", "Na quinta", "Na sexta", "No sábado", "No domingo",
            "De manhã", "À tarde", "Pela noite",
            "Quando", "Onde", "Que", "Como", "Aceita", "Preço", "Valor", "Endereço",
            "Fala aí", "Fala mano", "Fala irmão", "Fala chefe", "Fala parceiro", "Fala amigo", "Fala meu",
            "Salve", "Tudo", "Beleza", "Blz", "Vlw", "Oiii", "Ooi", "Oiee", "Kkk", "Tá",
        )
        for ((rotulo, cardapio) in casas) {
            for (frase in recusamDireto) {
                assertRecusadoComoNome(rotulo, cardapio, frase)
            }
            // "Amanhã" e "Mais tarde": reconhecidos por ehPedidoNoLugarDoNome e nunca cadastrados (nem antes nem depois do teto de dúvidas).
            for (falaDeHora in listOf("Amanhã", "Mais tarde")) {
                assertTrue("$rotulo / '$falaDeHora'", ehPedidoNoLugarDoNome(falaDeHora))
                val p = perguntaNome(cardapio)
                repeat(6) {
                    p.diz(falaDeHora)
                    assertEquals("$rotulo / '$falaDeHora' #$it", OrderStep.ASK_NAME, p.s.step)
                    assertTrue("$rotulo / '$falaDeHora' #$it não vira nome", p.d.effects.none { e -> e is OrderEffect.ConfirmName })
                }
                assertEquals("$rotulo / '$falaDeHora' após teto de dúvidas", TextosDaCasa.NOME_RUIM, p.fala)
            }
        }
    }

    @Test
    fun belezaESalveNoFimEPalavrasParecidasComComecosGenericosSeguemNome() {
        val nomes = listOf(
            "Maria Beleza",
            "João Salve",
            "Euclides",
            "Jair",
            "Taís",
            "Queiroz",
            "Valéria",
            "Salvador",
            "Domingos",
            "Kaká",
            "Maísa",
            "Umberto",
            "Meire",
        )
        for ((rotulo, cardapio) in casas) {
            for (nome in nomes) {
                assertAceitoComoNome(rotulo, cardapio, nome, nome)
            }
        }
    }

    @Test
    fun nomesDeGenteQueTambemSaoComidaOuLugarSeguemAceitosECarneEPortuguesaNao() {
        val nomesAceitos = listOf(
            "Margarida", "Romeu", "Jasmim", "Oliveira", "Pimenta", "Franco", "Leite",
            "Ana Oliveira", "Pedro Leite", "João Pimenta", "Dona Benta", "Maria das Neves",
        )
        for ((rotulo, cardapio) in casas) {
            for (nome in nomesAceitos) {
                assertAceitoComoNome(rotulo, cardapio, nome)
            }
            assertRecusadoComoNome(rotulo, cardapio, "Carne")
            assertRecusadoComoNome(rotulo, cardapio, "Portuguesa")
        }
    }

    @Test
    fun casaQueVendeDonaMariaOuRomeuEJulietaAceitaMariaERomeuNaPrimeira() {
        val custom = casaComNomesDeGente()
        assertAceitoComoNome("custom", custom, "Maria", "Maria")
        assertAceitoComoNome("custom", custom, "Romeu", "Romeu")
        // Dois itens começando com "Dona" ("Dona Maria" e "Dona Benta") não podem barrar "Dona Lu".
        assertAceitoComoNome("custom", custom, "Dona Lu", "Dona Lu")
    }

    @Test
    fun itemQuePareceNomeDeGenteEhAceitoQuandoPessoaRepeteAResposta() {
        val custom = casaComNomesDeGente()
        for (nome in listOf("Dona Maria", "Romeu e Julieta", "Margarida")) {
            val p = perguntaNome(custom).diz(nome)
            assertEquals("1ª vez '$nome' recusa", OrderStep.ASK_NAME, p.s.step)
            assertNomeDeNovo("1ª vez '$nome'", p.fala)
            assertTrue("$nome: ${p.fala}", "Se *$nome* é o seu nome, mande de novo." in p.fala.orEmpty())
            assertTrue("1ª vez '$nome' sem ConfirmName", p.d.effects.none { it is OrderEffect.ConfirmName })

            // Simula persistência entre turnos via codec.
            p.s = OrderStateCodec.decode(OrderStateCodec.encode(p.s)) { "novo" }
            p.diz(nome)
            val confirmado = p.d.effects.filterIsInstance<OrderEffect.ConfirmName>().singleOrNull()
            assertTrue("2ª vez '$nome' aceita (fala=${p.fala})", confirmado != null)
            assertTrue("2ª vez '$nome' saiu de ASK_NAME", p.s.step != OrderStep.ASK_NAME)
        }
    }

    @Test
    fun comidaClaraRepetidaNuncaViraNomeEDesisteNaTerceira() {
        for (frase in listOf("Calabresa", "X-tudo", "Uma pizza", "Sou cliente")) {
            val p = perguntaNome(pizza)
            p.diz(frase)
            assertNomeDeNovo("1ª '$frase'", p.fala)
            assertFalse("repetir não adianta, e ele não promete: ${p.fala}", "mande de novo" in p.fala.orEmpty())
            assertEquals("1ª '$frase'", OrderStep.ASK_NAME, p.s.step)
            p.diz(frase)
            assertTrue("2ª '$frase': ${p.fala}", p.fala == TextosDaCasa.NOME_RUIM || p.fala == TextosDaCasa.JA_VEJO)
            assertEquals("2ª '$frase'", OrderStep.ASK_NAME, p.s.step)
            p.diz(frase)
            assertEquals("3ª '$frase' chama a casa", OrderStep.HANDOFF, p.s.step)
            assertEquals("3ª '$frase' desiste", TextosDaCasa.DESISTI, p.fala)
            assertTrue("nunca confirma '$frase'", p.d.effects.none { it is OrderEffect.ConfirmName })
        }
    }

    @Test
    fun alergiaPassouMalEFalarComACasaContinuamChamandoACasaNaPerguntaDoNome() {
        val casos = listOf(
            "Tenho alergia a amendoim" to TextosDaCasa.ALERGIA,
            "Passei mal com a comida" to TextosDaCasa.PASSOU_MAL,
            "falar com a casa" to TextosDaCasa.PESSOA,
        )
        for ((rotulo, cardapio) in casas) {
            for ((frase, textoEsperado) in casos) {
                val p = perguntaNome(cardapio).diz(frase)
                assertEquals("$rotulo / '$frase' vai para HANDOFF", OrderStep.HANDOFF, p.s.step)
                assertTrue("$rotulo / '$frase' avisa a casa", OrderEffect.MarkAttention(AttentionReason.HUMAN) in p.d.effects)
                assertTrue("$rotulo / '$frase' não vira nome", p.d.effects.none { it is OrderEffect.ConfirmName })
                assertTrue("$rotulo / '$frase' texto certo: ${p.fala}", textoEsperado in p.fala.orEmpty())
            }
        }
    }

    @Test
    fun vinteECincoNomesBrasileirosDeVerdadeNuncaSaoBarrados() {
        val nomesReais = listOf(
            "Ana",
            "Ana Paula",
            "Maria Eduarda",
            "João Pedro",
            "José Carlos",
            "Fernanda Silva",
            "Camila Santos",
            "Gabriel Costa",
            "Rafael Souza",
            "Patrícia Almeida",
            "Marcos Vinícius",
            "Beatriz Rocha",
            "Thiago Ferreira",
            "Seu Zé",
            "Dona Lu",
            "Tia Neide",
            "Li",
            "Lu",
            "Zé",
            "Bia",
            "Duda",
            "Nena",
            "Tati",
            "Cacá",
            "D'ávila",
            "Jean-Luc",
            "Mel",
            "Stella",
        )
        assertTrue("mínimo de 25 nomes brasileiros", nomesReais.size >= 25)
        for ((rotulo, cardapio) in casas) {
            for (nome in nomesReais) {
                assertAceitoComoNome(rotulo, cardapio, nome)
            }
        }
    }

    /** "Certo" virava "Prazer, Certo!", e a casa ficava com o cliente "Na Verdade São Dois". Quem se chama Perfeito repete, e é aceito. */
    @Test fun concordarOuCorrigirOPedidoNaoViraNome() {
        for ((rotulo, casa) in casas) {
            for (frase in listOf("certo", "Perfeito", "ótimo", "combinado", "certo, obrigada")) {
                val p = perguntaNome(casa).diz(frase)
                assertTrue("$rotulo / '$frase': ${p.fala}", p.s.step == OrderStep.ASK_NAME && p.d.effects.none { it is OrderEffect.ConfirmName })
            }
            for (frase in listOf("na verdade são dois", "Na verdade é a grande", "são duas", "são dois", "era uma")) {
                val p = perguntaNome(casa)
                repeat(2) { vez ->
                    p.diz(frase)
                    assertTrue("$rotulo / '$frase', vez ${vez + 1}: ${p.fala}", p.s.step == OrderStep.ASK_NAME && p.d.effects.none { it is OrderEffect.ConfirmName })
                }
            }
            assertEquals("Perfeito", perguntaNome(casa).diz("Perfeito", "Perfeito").d.effects.filterIsInstance<OrderEffect.ConfirmName>().single().name)
            for (nome in listOf("São Pedro", "Ana Certo", "Vera", "Sara Duarte", "Era Maria", "Benta", "Maria Perfeito")) assertAceitoComoNome(rotulo, casa, nome)
        }
    }

    /** "Tem marmita" e "Vocês entregam" ainda recebem resposta quando o robô sabe; o que não pode é virar o nome. */
    @Test fun perguntaOuPedidoSemInterrogacaoNuncaViraNome() {
        for ((rotulo, casa) in casas) {
            for (frase in listOf(
                "Tem coxinha", "Tem marmita hoje", "Quanto custa", "Quanto ta a marmita", "Qual o valor", "Vocês entregam", "Vcs fazem entrega", "Fazem marmita fit",
                "Entregam no centro", "Traz uma pra mim", "Posso pagar no pix", "Dinheiro", "Cartão", "Buscar", "Ainda tem", "Alô", "Desculpa", "Alguém", "Abrem hoje", "Fica aonde",
            )) {
                val p = perguntaNome(casa).diz(frase)
                assertTrue("$rotulo / '$frase' virou nome: ${p.d.effects}", p.d.effects.none { it is OrderEffect.ConfirmName })
            }
            for (nome in listOf("Alonso", "Valéria", "Temístocles", "Avelino", "Bairon", "Fabrem", "Atenor")) assertAceitoComoNome(rotulo, casa, nome)
            for (nome in listOf("Ana D\u2019Ávila", "Ana D\u00B4Ávila", "Ana D'Ávila")) assertAceitoComoNome(rotulo, casa, nome, "Ana D'ávila")
            for (frase in listOf("Oie", "Valores")) assertTrue(frase, perguntaNome(casa).diz(frase).d.effects.none { it is OrderEffect.ConfirmName })
        }
    }

    @Test fun frasesDeSaudeERestricaoNuncaViramNomeNaPrimeiraMensagemNemEmAskName() {
        val alergiasOuCondicoes = listOf(
            "minha sogra tem crohn",
            "sou alergica a camarao",
            "minha esposa ta com gota",
            "minha esposa tem gota",
            "tenho gastrite",
            "tenho colesterol alto",
            "meu neto tem refluxo",
            "nao posso comer fermento",
        )
        val outrasSaude = listOf(
            "to no hospital, quero marmita sem sal",
            "to no hospital",
            "sou vegana",
            "minha mae ta com anemia",
            "sem fermento",
        )
        for ((rotulo, casa) in casas) {
            for (frase in alergiasOuCondicoes) {
                for ((onde, p) in listOf("1a msg" to Papo(casa).diz(frase), "ASK_NAME" to perguntaNome(casa).diz(frase))) {
                    assertEquals("$rotulo / $onde / '$frase' vai para HANDOFF", OrderStep.HANDOFF, p.s.step)
                    assertTrue("$rotulo / $onde / '$frase' não vira nome: ${p.d.effects}", p.d.effects.none { it is OrderEffect.ConfirmName })
                    assertTrue("$rotulo / $onde / '$frase' guarda na observacao: ${p.s.pedido.observacao}", frase in p.s.pedido.observacao)
                    assertTrue("$rotulo / $onde / '$frase' texto ALERGIA: ${p.fala}", TextosDaCasa.ALERGIA in p.fala.orEmpty())
                }
            }
            for (frase in outrasSaude) {
                for ((onde, p) in listOf("1a msg" to Papo(casa).diz(frase), "ASK_NAME" to perguntaNome(casa).diz(frase))) {
                    assertTrue("$rotulo / $onde / '$frase' não vira nome: ${p.d.effects}", p.d.effects.none { it is OrderEffect.ConfirmName })
                }
            }
            // Contraexemplo: pedido normal com fermento não vira alergia nem chama a casa.
            val normal = Papo(casa, cliente = AdegaTestFixture.confirmedCustomer()).diz("pao com fermento")
            assertTrue("$rotulo / pao com fermento não faz HANDOFF", normal.s.step != OrderStep.HANDOFF)
        }
    }
}
