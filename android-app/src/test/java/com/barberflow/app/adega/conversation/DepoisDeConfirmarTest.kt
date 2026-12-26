package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.UltimoPedido
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Com o pedido na casa, o que o robô não respondeu por inteiro chega a ela. A prova é de classe: toda frase, em todo lugar da conversa, com
 * o pedido em todo estado. Frase nova que a casa precisa ler entra em [recados] sem mudar o código; se cair, a regra é que está errada.
 */
class DepoisDeConfirmarTest {

    /** Só palavras de ligação, e juntas dizem onde ele está, para quando é ou que algo aconteceu. */
    private val ondeEQuando = listOf(
        "tô aqui", "já tô aqui", "estou aí", "estou aqui já", "já era pra tá aqui", "é pra noite", "pra hoje à tarde", "só pra noite", "é pra hoje", "já foi?", "ainda não", "era pra já", "é aqui", "tá aí?", "é essa", "que isso?",
    )

    private val recados = ondeEQuando + listOf(
        // Quem pergunta se dá quer mudar o dele: "aceitamos cartão" se leria como um sim.
        "tem como pagar no cartão?", "dá pra pagar no cartão?", "dá pra pagar no dinheiro?", "teria como pagar no débito?", "tem como entregar amanhã?", "teria como entregar no centro?", "no cartão tem como?",
        // Endereço e quem recebe
        "o número é 120", "o número é 120, não 12", "o 120", "é 120", "120", "é apto 32", "apto 32", "apto 32 bloco b", "é no fundo", "a casa é de portão verde", "o interfone tá quebrado", "minha mãe vai receber",
        "mudei, entrega no meu trabalho, Rua Nova, 500", "pode entregar no meu trabalho?", "entrega no trabalho da minha mãe", "estou na casa da vizinha", "pode deixar com o porteiro", "liga quando chegar", "meu telefone mudou, é 34 99999-0000",
        // Acrescentar, tirar, trocar
        "põe mais uma coca", "faltou o guaraná", "esqueci a borda", "dá pra colocar mais uma marmita?", "se der, manda mais uma coca", "troca a coca por guaraná", "tira a cebola", "era sem ovo", "pedi grande, quero pequena", "quero pequena",
        "manda outra", "mais uma", "tem como mandar mais molho?", "talher", "vem talher?", "pode caprichar",
        // Pagamento
        "quero pagar no pix", "posso pagar no cartão?", "preciso de troco pra 100", "leva a maquininha", "tem troco?", "aceita vale refeição?", "paguei pelo pix do meu marido, está no nome do Carlos", "a chave pix tá dando erro",
        // A situação e mais alguma coisa
        "já paguei, o número é 120 e não 12", "já saiu? é apto 32", "já saiu? se der, manda mais uma coca", "vai demorar? estou no portão dos fundos",
        // Pergunta que o cadastro não responde
        "qual o nome do entregador?", "o entregador tem troco?", "chegou outro pedido aqui", "vou pedir pro meu marido receber", "vocês entregam na praça do coreto?", "tem promoção?", "que horas fecham? é apto 32", "aceita cartão? o interfone não funciona", "obrigado, e é apto 32", "boa noite, apto 32",
        // Daqui para baixo, escritas depois da regra pronta, para medir o que ela pega sem ter visto
        "o portão é o azul", "meu prédio não tem elevador", "to sem sinal, me liga", "não buzina que o bebê tá dormindo", "manda bastante guardanapo", "pode ser sem salada?", "capricha no feijão", "vou atrasar uns 10 minutos", "meu marido vai descer", "o pix foi no nome da minha mãe", "vou pagar com nota de 200", "eu queria a grande", "a coca é zero", "zero açúcar", "manda a conta", "número errado, é 45", "é a rua de trás", "perto do mercado", "do lado da farmácia", "quadra 5 lote 8", "cep 38400-000", "torre 2", "segundo andar", "quero outra coisa", "mudei de ideia", "posso trocar?", "tem como cancelar só a coca?", "me passa o número do motoboy", "qual o telefone de vocês?", "quem vai trazer?", "aceita cheque?", "parcela?", "vocês entregam na cidade vizinha?", "entrega no meu serviço?", "tem estacionamento?", "põe no nome da Ana", "é presente", "esqueci de falar", "preciso falar uma coisa", "hoje é aniversário do meu filho", "vai demorar? o portão tá aberto", "já fiz o pix, pode mandar mais arroz", "é pra 3 pessoas", "bloco c", "casa dos fundos", "a marmita é pra minha avó, sem sal", "faz a pizza meio a meio", "e uma coca", "leva a coca gelada", "vai no dinheiro", "é no débito", "não tenho trocado", "pago na entrega?",
        "chama o Seu Zé na portaria", "a campainha não funciona", "tem cachorro bravo no quintal", "minha filha tá em casa pra pegar", "vou sair, deixa na vizinha do 32", "a rua tá interditada, entra pela outra", "eu pedi sem alface né?", "sem salada por favor", "dá pra vir bem quentinho?", "quero trocar de bairro", "o valor tá diferente do cardápio", "cobraram a taxa errada", "tô em reunião, manda mensagem", "o motoboy passou direto", "vi ele passando aqui", "volta aqui moço", "vocês tem o cpf na nota?", "me manda a nota", "aceita ticket?", "pix cnpj ou celular?", "manda foto do prato", "separa o molho", "corta a pizza em 12", "3 garfos", "ketchup", "gelo", "azeitona não", "quero falar uma coisa", "tenho uma dúvida", "podem adiantar?", "posso pagar metade no pix e metade em dinheiro?", "vocês entregam até que rua?", "entrega no hospital municipal?", "é sábado que vem", "só depois das 19h", "não precisa correr", "me esqueci do refri", "aumenta pra 2 marmitas", "são 2 marmitas, não 1", "manda junto a sobremesa",
    )

    private val outraCoisa = listOf(
        "isso aí", "tá bom", "é isso", "é só isso", "isso", "tá", "boa noite pessoal", "oi tudo bem", "tudo bem com você?", "e aí, tudo certo com vocês?", "tá bom, obrigado", "valeu aí", "boa noite pra vocês também", "agora entendi, obrigada", "que bom", "como vai você?", "ok, tá certo então", "obrigada por tudo",
        "oi", "boa tarde", "bom dia, tudo bem?", "oi, é a Joana", "obrigado", "muito obrigada!", "ok", "👍", "kkkk", "valeu, boa noite", "só isso",
        "vocês aceitam cartão?", "aceita pix?", "quais as formas de pagamento?", "entrega no Centro?", "vocês entregam no Jardim América?", "qual a taxa?", "quanto é a taxa de entrega?", "quanto custa a entrega no centro?",
        "que horas fecham?", "até que horas vocês ficam abertos?", "vocês abrem amanhã?", "onde vocês ficam?", "qual o endereço de vocês?", "alô",
        "1", "2", "3", "opção 1", "menu", "0", "cadê meu pedido?", "já saiu?", "já paguei", "quanto tempo demora?", "meu pedido", "quanto deu?", "qual o total?", "quero fazer outro pedido", "cardápio",
        "opa", "boa noite, tudo certo?", "oi gente", "valeu demais", "muito bom", "blz", "qual o horário de vocês?", "que horas abre amanhã?", "estão abertos?", "aceita débito?", "qual o valor da entrega?", "entregam no centro?", "fazem entrega?", "quais bairros vocês entregam?", "onde fica o restaurante?", "me manda o cardápio", "cadê?", "falta muito?", "já tá pronto?", "meu pedido já saiu?", "paguei agora", "segue o comprovante", "kkk obrigada", "opção 2", "que horas chega?", "vocês funcionam domingo?", "quanto é a taxa pro Centro?", "e aí, já saiu meu pedido?", "oii, boa tarde", "ok, obrigado", "vai demorar muito ainda?", "quanto ficou meu pedido?",
        "olá, boa noite", "tudo bem?", "show de bola", "perfeito, obrigada", "ok entendi", "tá certo", "quanto custa a entrega?", "aceitam pix?", "qual a forma de pagamento?", "vocês fecham que horas?", "até que horas entregam?", "vocês estão funcionando hoje?", "tem entrega?", "qual o endereço?", "tá vindo?", "saiu pra entrega?", "tá demorando", "quanto falta?", "comprovante do pix", "status", "quero ver o cardápio", "quero fazer um novo pedido", "o mesmo de sempre", "2️⃣",
    )

    private val lugares = listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU, OrderStep.START)
    private val estados = listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)
    private val casas = listOf("aberta" to Casa(), "fechada" to Casa(hora = "14:30"), "pausa" to Casa(agora = CasaAgora(pausa = Pausa.AteEuVoltar)))

    private data class Casa(val hora: String = "12:00", val agora: CasaAgora = CasaAgora(), val modelo: String = "marmita")

    private fun em(hora: String) = Instant.parse("2026-12-25T$hora:00-03:00")

    private fun pedido(casa: Casa, status: OrderStatus = OrderStatus.ACCEPTED, pagamento: PaymentMethod = PaymentMethod.CASH, numero: Int = 14, haMinutos: Long = 30): Order {
        val agora = em(casa.hora).toEpochMilli()
        return AdegaTestFixture.sampleOrder(id = "ord-$numero", orderNumber = numero, status = status, paymentMethod = pagamento, createdAt = agora - haMinutos * 60_000L)
            .copy(recebimento = Recebimento.ENTREGA, previsaoDe = agora, previsaoAte = agora + 40 * 60_000L)
    }

    private fun diz(fala: String, lugar: OrderStep, casa: Casa = Casa(), abertos: List<Order> = listOf(pedido(casa)), novo: Boolean = false, entregue: Order? = null, ultimo: UltimoPedido? = null, leu: Boolean = false) =
        diz(fala, OrderConversationState(step = lugar, orderKey = "k0"), casa, abertos, novo, entregue, ultimo, leu)

    private fun diz(fala: String, estado: OrderConversationState, casa: Casa = Casa(), abertos: List<Order> = listOf(pedido(casa)), novo: Boolean = false, entregue: Order? = null, ultimo: UltimoPedido? = null, leu: Boolean = false, cancelado: Order? = null, pixCancelado: Order? = null): OrderDecision.Reply {
        val cardapio = SampleRestaurante.cardapio(casa.modelo)
        val agora = em(casa.hora)
        val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 840) } }
        val loja = SampleRestaurante.loja(cardapio, agora).copy(casa = casaNoTurno(cardapio, turnos, casa.agora, agora, SampleRestaurante.FUSO))
        val ctx = AdegaTestFixture.context(openOrders = abertos, isNewCustomer = novo, now = agora.toEpochMilli(), lastOrder = entregue?.let { OrderWithItems(it, emptyList()) }).copy(loja = loja, ultimo = ultimo, leuQueDeixei = leu, cancelado = cancelado, pixCancelado = pixCancelado)
        return ConversaDoRestaurante { "k1" }.responder(estado, OrderInput(fala, MediaKind.TEXT), ctx) as OrderDecision.Reply
    }

    /** O primeiro item que se monta respondendo só números, para o "de sempre" ter o que repetir. */
    private fun umPedidoDe(modelo: String): UltimoPedido {
        var telas = listOf(diz("1", OrderStep.MAIN_MENU, Casa(modelo = modelo), emptyList()).next)
        repeat(8) {
            telas = telas.flatMap { tela -> listOf("1", "2", "3").map { diz(it, tela, Casa(modelo = modelo), emptyList()).next } }.distinctBy { it.pedido.montagem }
            telas.firstOrNull { it.pedido.montagem.carrinho.isNotEmpty() }?.let { return UltimoPedido(it.pedido.montagem.carrinho, emptyList(), null) }
        }
        error("$modelo: não montei nenhum item")
    }

    private val OrderDecision.Reply.fala get() = (reply as OrderReply.Texto?)?.corpo.orEmpty()
    private val OrderDecision.Reply.chamou get() = next.step == OrderStep.HANDOFF && effects.any { it == OrderEffect.MarkAttention(AttentionReason.HUMAN) }

    /** Junta tudo o que falhou: uma frase por vez esconderia o tamanho do buraco. */
    private fun todas(frases: List<String>, esperado: Boolean) {
        val erradas = mutableListOf<String>()
        for ((nome, casa) in casas) for (lugar in lugares) for (estado in estados) for (fala in frases) {
            val r = diz(fala, lugar, casa, listOf(pedido(casa, estado)))
            if (r.chamou != esperado) erradas += "$fala [$nome $lugar $estado] ${r.fala.take(60)}"
        }
        assertTrue("${erradas.size} de ${casas.size * lugares.size * estados.size * frases.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
    }

    /** O mesmo que [todas], nos quatro cardápios de exemplo e só nos [onde] pedidos. */
    private fun emTodoCardapio(frases: List<String>, esperado: Boolean, onde: List<OrderStep> = lugares, forma: PaymentMethod = PaymentMethod.CASH) {
        val erradas = mutableListOf<String>()
        for (modelo in modelos) for ((nome, base) in casas) for (lugar in onde) for (estado in estados) for (fala in frases) {
            val casa = base.copy(modelo = modelo)
            val r = diz(fala, lugar, casa, listOf(pedido(casa, estado, forma)))
            if (r.chamou != esperado) erradas += "$fala [$modelo $nome $lugar $estado] ${r.fala.take(60)}"
        }
        assertTrue("${erradas.size} de ${modelos.size * casas.size * onde.size * estados.size * frases.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
    }

    private val modelos = listOf("marmita", "pizza", "pastel", "japonesa")
    private val foraDoMenu = listOf(OrderStep.COMPLETE, OrderStep.START)

    @Test fun oQueORoboNaoRespondeuChegaACasa() = todas(recados, esperado = true)

    @Test fun oQueEClaramenteOutraCoisaNaoChamaACasa() = todas(outraCoisa, esperado = false)

    /** "Já saiu? é apto 32": a situação é respondida E a casa é avisada. */
    @Test fun aSituacaoComOutroAssuntoRespondeEAvisa() {
        for (lugar in lugares) for (fala in listOf("já paguei, o número é 120 e não 12", "já saiu? é apto 32", "já saiu? se der, manda mais uma coca")) {
            val r = diz(fala, lugar)
            assertTrue("$lugar $fala: ${r.fala}", r.fala.startsWith("📦 *Pedido #14*\n") && "Avisei a casa, e alguém vai responder por aqui." in r.fala && r.chamou)
        }
    }

    /** Quem ainda não pode ter dois pedidos: acrescentar chega à casa, e o "1" ensina o caminho. */
    @Test fun primeiroPedidoAbertoQueQuerMaisChegaACasa() {
        for (lugar in lugares) for (fala in listOf("quero mais uma marmita", "manda mais 2 marmitas", "me vê uma coca", "2 marmitas")) assertTrue("$lugar $fala", diz(fala, lugar, novo = true).chamou)
        val limite = "Seu pedido #14 ainda está em andamento. Como é o primeiro com a gente, o próximo fica liberado quando este terminar. Para acrescentar algo neste, mande *falar com a casa*."
        for (fala in listOf("1", "quero fazer outro pedido")) diz(fala, OrderStep.MAIN_MENU, novo = true).let { assertTrue("$fala: ${it.fala}", limite in it.fala && !it.chamou) }
    }

    @Test fun quemPodeFazerOutroSabeQueESeparadoEComoAcrescentar() {
        for (fala in listOf("1", "quero mais uma marmita")) {
            val r = diz(fala, OrderStep.MAIN_MENU)
            assertTrue(r.fala, "Você já tem o pedido #14 em andamento. Este será outro pedido, separado. Para acrescentar algo no #14, mande *falar com a casa*." in r.fala)
            assertEquals(OrderStep.PEDIDO, r.next.step); assertFalse("sem outra taxa" in r.fala)
        }
        val dois = diz("1", OrderStep.MAIN_MENU, abertos = listOf(pedido(Casa()), pedido(Casa(), numero = 15)))
        assertTrue(dois.fala, "Você já tem pedidos em andamento." in dois.fala && "#1" !in dois.fala)
    }

    /** Com dois pedidos na casa, o robô não sabe de qual é o recado, e não diz. */
    @Test fun comDoisPedidosORecadoNaoCitaNumero() {
        val dois = listOf(pedido(Casa()), pedido(Casa(), numero = 15))
        for (lugar in lugares) for (fala in listOf("tira a cebola", "o número é 120", "apto 32", "120", "talher")) {
            val r = diz(fala, lugar, abertos = dois)
            assertTrue("$lugar $fala", r.chamou); assertEquals("$lugar $fala", "Avisei a casa para ler sua mensagem.\n\nPara fazer outro pedido, mande 0.", r.fala)
            assertEquals(TextosDaCasa.recado(14), diz(fala, lugar).fala)
        }
    }

    /** O valor do Pix vem com a chave sozinha na linha. Sem certeza de qual é o pedido, quem responde é a casa. */
    @Test fun quemPerguntaOValorDoPixRecebeAChaveEOValor() {
        val pix = pedido(Casa(), pagamento = PaymentMethod.PIX).copy(subtotalCents = 3_000, totalCents = 3_500)
        val texto = "💳 *Pix do pedido #14*\n\npix@cantinadavila.exemplo\n\nCantina da Vila, R$ 35,00\nSe você já pagou, não precisa pagar de novo.\nMande o comprovante nesta conversa."
        for (lugar in lugares) for (fala in listOf("qual o valor do pix?", "quanto é o pix?", "quanto deu?", "qual o valor que tenho que pagar", "me fala o valor do pix")) {
            val r = diz(fala, lugar, abertos = listOf(pix)); assertEquals("$lugar $fala", texto, r.fala); assertFalse(r.chamou); assertEquals("a conversa fica onde estava", lugar, r.next.step)
        }
        for (lugar in lugares) {
            assertTrue(diz("qual o valor do pix?", lugar, abertos = listOf(pix, pix.copy(id = "b", orderNumber = 15))).chamou)
            assertTrue(diz("qual o valor do pix?", lugar).chamou)
            // Com outro pedido em dinheiro, o do Pix é um só.
            assertEquals(texto, diz("qual o valor do pix?", lugar, abertos = listOf(pix, pedido(Casa(), numero = 15))).fala)
            assertTrue("Total: " in diz("quanto deu?", lugar).fala)
            for (fala in listOf("quanto custa a marmita?", "quanto é a entrega?")) assertFalse(fala, "Pix do pedido" in diz(fala, lugar, abertos = listOf(pix)).fala)
        }
    }

    /** De todo jeito que se diz que pagou, com o substantivo antes e depois do verbo. */
    private val COM_A_CASA = "Seu pedido está com a casa."
    private val soPagou = listOf("pix" to "o", "pagamento" to "o", "transferência" to "a", "depósito" to "o", "comprovante" to "o").flatMap { (nome, o) ->
        listOf("fiz $o $nome", "já fiz $o $nome", "mandei $o $nome", "enviei $o $nome agora", "$o $nome já foi", "$nome feit$o", "$nome enviad$o", "$o $nome tá feit$o", "já foi feit$o $o $nome", "acabei de mandar $o $nome", "boa tarde, já mandei $o $nome, obrigada")
    } + listOf(
        "já paguei", "paguei", "paguei agora", "paguei no pix", "já paguei viu", "já paguei, tá?", "oi, tudo bem? já paguei, muito obrigada!", "tá pago", "já tá pago", "pago", "pago!", "pedido pago", "pix pago", "tudo pago", "já foi pago", "valor pago", "a gente já pagou",
        "transferi", "já transferi", "transferi o valor", "depositei", "já depositei agora", "acabei de pagar", "acabei de transferir", "acabei de fazer o pix", "consegui pagar", "comprovante", "segue o comprovante", "olha o comprovante", "segue o pix",
        "mandei o dinheiro", "mandei o valor", "mandei o pix pra vocês", "pix ok", "o pix foi",
    )
    private val pagouEMais = listOf("meu marido já pagou", "já paguei, vai demorar?", "já saiu? já paguei", "já paguei, põe mais uma coca", "fiz o pix, é apto 32")

    private val OrderDecision.Reply.avisouDoPix get() = next.step != OrderStep.HANDOFF && effects == listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT))

    /** No Pix, quem confere o dinheiro é a casa: ela é avisada, o cliente recebe a situação, e o robô não diz que o pagamento caiu. */
    @Test fun quemDizQuePagouNoPixAvisaACasa() {
        val erradas = mutableListOf<String>()
        for ((nome, casa) in casas) for (lugar in lugares) for (estado in estados) for (fala in soPagou + pagouEMais) {
            val r = diz(fala, lugar, casa, listOf(pedido(casa, estado, PaymentMethod.PIX)))
            // Só isso, e a conversa segue onde estava. Com mais alguma coisa, uma pessoa lê.
            val certo = r.fala.startsWith("📦 *Pedido #14*\n") &&
                if (fala in soPagou) r.avisouDoPix && r.next.step == lugar && r.fala.endsWith("\n\nAvisei a casa para conferir o Pix do pedido #14.") else r.chamou && "Avisei a casa, e alguém vai responder por aqui." in r.fala
            // "Recebido" logo depois de "já fiz o Pix" se lê como "Pix recebido".
            val promete = Regex("caiu|confirmad|pagamento|recebemos|recebid").containsMatchIn(r.fala.lowercase())
            val novo = estado != OrderStatus.NEW || r.fala.startsWith("📦 *Pedido #14*\n$COM_A_CASA\n")
            if (!certo || promete || !novo) erradas += "$fala [$nome $lugar $estado] ${r.fala.take(60)}"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        for (lugar in lugares) for (fala in listOf("já paguei", "já fiz o pix", "transferi")) {
            val comDinheiro = diz(fala, lugar, abertos = listOf(pedido(Casa()), pedido(Casa(), pagamento = PaymentMethod.PIX, numero = 15)))
            assertTrue(comDinheiro.fala, comDinheiro.avisouDoPix && comDinheiro.fala.endsWith("Avisei a casa para conferir o Pix do pedido #15."))
            // Dois no Pix: o robô não sabe qual ele pagou.
            val dois = diz(fala, lugar, abertos = listOf(pedido(Casa(), pagamento = PaymentMethod.PIX), pedido(Casa(), pagamento = PaymentMethod.PIX, numero = 15)))
            assertTrue(dois.fala, dois.avisouDoPix && dois.fala.endsWith("Avisei a casa para conferir o Pix."))
            // Atrasado, continua chamando.
            assertTrue(diz(fala, lugar, abertos = listOf(pedido(Casa(), pagamento = PaymentMethod.PIX).copy(previsaoAte = em("11:50").toEpochMilli()))).chamou)
        }
    }

    /** O robô calava por até 3 horas depois da frase mais comum do Pix. Repetida sem fim, vira uma pessoa: dois robôs não conversam para sempre. */
    @Test fun depoisDoJaPagueiORoboContinuaRespondendo() {
        val pix = listOf(pedido(Casa(), pagamento = PaymentMethod.PIX))
        for (lugar in lugares) {
            var r = diz("já paguei", lugar, abertos = pix); val saiu = diz("já saiu?", r.next, abertos = pix)
            assertTrue("$lugar: ${saiu.fala}", !saiu.chamou && "*Pedido #14*\nEm preparo." in saiu.fala)
            repeat(4) { r = diz("já paguei", r.next, abertos = pix); assertTrue("$lugar $it: ${r.fala}", r.avisouDoPix) }
            assertTrue(lugar.name, diz("já paguei", r.next, abertos = pix).chamou)
        }
    }

    /** Uma palavra que ninguém previu, e uma pessoa lê a frase inteira. */
    @Test fun quemPagouEDizMaisAlgumaCoisaFalaComUmaPessoa() {
        val mais = listOf(
            "já paguei, quero retirar", "já paguei, falta um", "já paguei, tô aqui", "já paguei, muda o endereço", "paguei a mais", "paguei e não caiu", "paguei 2 vezes", "paguei duas vezes", "paguei ontem", "já paguei?", "tá pago?", "o pix caiu?", "pix ok?",
            "paguei no cartão", "paguei em dinheiro", "paguei no dinheiro", "paguei aí", "paguei o da minha mãe", "paguei errado", "já paguei, é pra noite", "minha filha fez o pix", "paguei 35 reais", "já paguei, cadê?",
        )
        for (lugar in lugares) for (fala in mais) diz(fala, lugar, abertos = listOf(pedido(Casa(), pagamento = PaymentMethod.PIX))).let { assertTrue("$lugar $fala: ${it.fala}", it.chamou) }
    }

    /** O cumprimento não esconde o recado, antes nem depois dele. Pronto para retirar, "obrigado, já tô aqui" é de quem está no balcão. */
    @Test fun cortesiaJuntoDeOndeOuQuandoNaoEscondeORecado() {
        val cortesias = listOf("oi", "bom dia", "boa noite", "tudo bem?", "obrigado", "valeu", "por favor", "moça", "tá bom", "ok", "show")
        val frases = ondeEQuando.filter { it != "ainda não" }.flatMap { r -> cortesias.flatMap { c -> listOf("$c, $r", "$r, $c") } } + listOf("ok, de noite", "certo, de tarde")
        val erradas = mutableListOf<String>()
        for ((nome, casa) in casas) for (lugar in lugares) for (estado in estados) for (jeito in Recebimento.values()) for (fala in frases) {
            // Com o entregador na rua, "obrigado, já tá aqui" é de quem recebeu.
            if (estado == OrderStatus.OUT_FOR_DELIVERY && jeito == Recebimento.ENTREGA) continue
            val r = diz(fala, lugar, casa, listOf(pedido(casa, estado).copy(recebimento = jeito)))
            if (!r.chamou) erradas += "$fala [$nome $lugar $estado $jeito] ${r.fala.take(60)}"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
    }

    /** Quem ainda vai pagar, ou pergunta como, não recebe a resposta de quem pagou. Em dinheiro ou cartão, "já paguei" só recebe a situação. */
    @Test fun quemAindaVaiPagarNaoETratadoComoQuemPagou() {
        val aindaVai = listOf(
            "vou pagar na entrega", "pago no cartão", "pago na entrega", "como pago?", "como eu pago?", "onde eu pago?", "pago quando chegar", "eu pago em dinheiro", "posso pagar no pix?", "vou fazer o pix", "vou mandar o pix agora", "já vou pagar",
            "quero pagar no pix", "ainda não fiz o pix", "não consegui fazer o pix", "aceita pix?", "vocês aceitam cartão?", "qual o valor do pix?", "quanto foi o pix?", "qual foi o valor?", "quanto deu?", "me fala o valor", "obrigado", "cadê meu pedido?", "vai demorar?",
        )
        for (lugar in lugares) for (estado in estados) for (fala in aindaVai) {
            val r = diz(fala, lugar, abertos = listOf(pedido(Casa(), estado, PaymentMethod.PIX)))
            assertFalse("$lugar $estado $fala: ${r.fala}", TextosDaCasa.atrasado("").trim() in r.fala)
        }
        for (forma in listOf(PaymentMethod.CASH, PaymentMethod.CARD)) for (lugar in lugares) for (estado in estados) for (fala in listOf("já paguei", "paguei", "paguei agora", "tá pago", "segue o comprovante", "já paguei, vai demorar?")) {
            val r = diz(fala, lugar, abertos = listOf(pedido(Casa(), estado, forma)))
            assertTrue("$forma $lugar $estado $fala: ${r.fala}", !r.chamou && r.fala.startsWith("📦 *Pedido #14*\n") || lugar == OrderStep.MAIN_MENU && !r.chamou && "*Pedido #14*" in r.fala)
        }
    }

    /** Quem diz que chegou com o pedido ainda em preparo fala com a casa. Com o entregador na rua, a conta certa é só agradecimento. */
    @Test fun contaCertaAntesDeSairChamaACasa() {
        for (fala in listOf("pedi 2, chegaram 2, obrigado", "chegaram 3, pedi 3, obrigado", "pedi 2, chegaram 2")) {
            assertTrue(fala, diz(fala, OrderStep.COMPLETE).chamou)
            for (lugar in lugares) assertFalse(fala, diz(fala, lugar, abertos = listOf(pedido(Casa(), OrderStatus.OUT_FOR_DELIVERY))).chamou)
        }
        for (lugar in lugares) for (estado in estados) assertTrue(diz("pedi uma coca, veio um guaraná", lugar, abertos = listOf(pedido(Casa(), estado))).chamou)
    }

    /** Dois pedidos, um no Pix e outro não, e a pergunta da situação que cita o Pix: nenhuma resposta deste ramo se lê como "Pix recebido". */
    @Test fun quemFalaDoPixNuncaLeQueFoiRecebido() {
        for (lugar in lugares) for (um in estados) for (outro in estados) for (forma in PaymentMethod.values()) for (fala in listOf("já fiz o pix", "paguei", "já saiu? o pix tá no nome da minha mãe", "vai demorar? já mandei o comprovante")) {
            val r = diz(fala, lugar, abertos = listOf(pedido(Casa(), um, PaymentMethod.PIX), pedido(Casa(), outro, forma, numero = 15)))
            assertTrue("$lugar $um $outro $forma $fala: ${r.fala}", (r.chamou || r.avisouDoPix) && !Regex("caiu|confirmad|recebemos|recebid").containsMatchIn(r.fala.lowercase()))
        }
    }

    /** Depois do pedido feito, "o número é 3" é a casa dele. Só o número sozinho, ou "opção 3", escolhe no menu. */
    @Test fun oNumeroDaCasaDeUmACincoNaoEOpcao() {
        val numeros = (1..5).flatMap { n ->
            listOf("o número é $n", "é $n", "é o $n", "número é $n", "o número é o $n", "meu número é $n", "o meu número é o $n", "é número $n", "o nº é $n", "oi, é o $n", "o número da casa é $n", "a casa é $n", "é casa $n", "o $n", "é o $n!", "é no $n", "na verdade é $n", "o certo é $n")
        }
        emTodoCardapio(numeros + listOf("5 por favor", "pode ser 5"), esperado = true, onde = foraDoMenu)
        emTodoCardapio((1..3).flatMap { n -> listOf("$n", "opção $n", "$n por favor", "a opção $n", "*$n*", "$n.") }, esperado = false, onde = listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU))
    }

    /** O "no" e o "nº" repetidos paravam o robô no celular. Com um só, o número da casa continua chegando. */
    @Test fun oNumeroDitoComNoOuComONSinalChegaACasa() {
        emTodoCardapio(listOf("no 3", "casa no 4", "o número é 3", "n 3", "é nº 4"), esperado = true, onde = foraDoMenu)
        for (lugar in foraDoMenu) for (fala in listOf("no ", "nº ", "no nº ").map { it.repeat(60) + "x" }) assertTrue(diz(fala, lugar).chamou)
    }

    /** O endereço em que ele quer receber só a casa sabe se dá. O endereço da casa, os bairros e a taxa o cadastro responde. */
    @Test fun outroEnderecoEOEnderecoDaEntregaSaoComACasa() {
        val outroLugar = listOf("tem como", "dá pra", "teria como", "pode", "vocês podem", "").flatMap { pede ->
            listOf("entregar em outro endereço?", "entregar em outro bairro?", "entregar em outra rua?", "entregar em outro lugar?", "mandar em outro endereço?").map { "$pede $it".trim() }
        } + listOf("entrega em outro bairro?", "entregam em outro endereço?", "vocês entregam em outro bairro?", "a entrega pode ser em outro endereço?", "quanto fica a entrega em outro bairro?")
        val qualEndereco = listOf("qual", "qual é", "qual foi", "qual ficou", "me fala").flatMap { q -> listOf("o endereço da entrega?", "o endereço de entrega?", "o endereço que vão entregar?").map { "$q $it" } } + listOf("vão entregar em qual endereço?", "o endereço da entrega tá certo?", "que endereço vocês vão entregar?")
        emTodoCardapio(outroLugar + qualEndereco, esperado = true)
        emTodoCardapio(listOf(
            "qual o endereço de vocês?", "qual o endereço?", "qual o endereço do restaurante?", "qual o endereço da loja?", "me passa o endereço de vocês?", "me fala o valor da entrega", "me passa o horário?", "onde vocês ficam?", "entregam no Centro?", "vocês entregam no Centro?", "entrega no Jardim América?",
            "quanto é a entrega no Centro?", "quais bairros vocês entregam?", "vocês entregam? qual o endereço de vocês?", "fazem entrega?", "qual a taxa de entrega?",
        ), esperado = false)
    }

    /** "Era só uma" corrige a quantidade do pedido feito. */
    @Test fun aQuantidadeSozinhaCorrigeOPedido() {
        emTodoCardapio(listOf("só uma", "era só uma", "é só uma", "era uma só", "era só um", "é só um", "uma só", "só um", "foi só uma", "era uma", "é uma só", "ser só uma", "era pra ser só uma", "só uma tá", "oi, era só uma", "só uma, obrigada", "era só 1", "só duas", "eram duas", "era só duas", "só uma né", "era só essa", "era só uma marmita", "foi só uma marmita", "é só uma marmita", "pra uma amiga", "é pro moço"), esperado = true)
        val entregue = pedido(Casa(), OrderStatus.DELIVERED, haMinutos = 60).copy(deliveredAt = em("11:50").toEpochMilli())
        for (lugar in lugares) for (fala in listOf("era só uma", "era só uma marmita", "era só um pastel", "eram duas", "foi só uma coca")) assertTrue("$lugar $fala", diz(fala, lugar, abertos = emptyList(), entregue = entregue).chamou)
        emTodoCardapio(listOf("só isso", "era só isso", "é só isso", "só isso mesmo, obrigada", "uma boa noite", "um bom dia pra vocês", "obrigada, uma boa tarde"), esperado = false)
    }

    /** Do verbo de pedir não se sabe de qual pedido ele fala: o que decide é o resto da frase. */
    private val pedindo = listOf("posso pedir", "vou pedir", "queria pedir", "quero comprar", "quero pedir", "gostaria de pedir", "posso comprar")

    @Test fun quemPedeParaPorNoPedidoFeitoFalaComACasa() {
        val nesse = listOf("mais uma coca nesse?", "uma coca junto?", "uma coca nesse pedido?", "junto com esse?", "no mesmo pedido?", "mais uma nesse mesmo pedido?", "sem cebola?", "uma sem cebola", "sem salada, por favor", "mais molho", "talher também?", "pra tocar a campainha", "bem passado", "pra vir junto")
        emTodoCardapio(pedindo.flatMap { p -> nesse.map { "$p $it" } }, esperado = true)
    }

    /** Na tela do pedido feito, o prato citado também é para este pedido. No menu, é compra. */
    @Test fun oPratoCitadoNaTelaDoPedidoFeitoEParaEle() {
        for ((modelo, pratos) in listOf("marmita" to listOf("uma marmita", "duas marmitas"), "pizza" to listOf("uma pizza", "duas pizzas"), "pastel" to listOf("um pastel", "dois pastéis"), "japonesa" to listOf("um temaki", "dois temakis"))) {
            val casa = Casa(modelo = modelo)
            for (estado in estados) for (p in pedindo) for (prato in pratos + listOf("uma coca", "mais uma coca", "mais um refrigerante", "no cartão")) {
                val aberto = listOf(pedido(casa, estado))
                diz("$p $prato", OrderStep.COMPLETE, casa, aberto).let { assertTrue("$modelo $estado $p $prato: ${it.fala}", it.chamou) }
                diz("$p $prato", OrderStep.MAIN_MENU, casa, aberto).let { assertFalse("$modelo $estado $p $prato: ${it.fala}", it.chamou) }
            }
        }
    }

    @Test fun quemQuerOutroPedidoSegueLivre() = emTodoCardapio(
        listOf("quero", "queria", "posso", "vou", "gostaria de").flatMap { q -> listOf("fazer outro pedido", "fazer um novo pedido", "fazer mais um pedido", "fazer um pedido").map { "$q $it" } } +
            pedindo + listOf("quero outro pedido", "quero um novo pedido", "outro pedido", "novo pedido", "quero fazer outro pedido sem cebola", "quero fazer outro pedido pra amanhã", "oi, quero fazer outro pedido por favor", "quero pedir de novo", "quero pedir mais", "posso pedir agora?", "quero pedir pra viagem", "quero pedir pra hoje", "quero pedir nesse mesmo endereço", "quero o mesmo de sempre", "anota outro pedido"),
        esperado = false,
    )

    /** Quem estranha o valor não quer ler o valor de novo: a conta só a casa explica. */
    @Test fun quemContestaOValorFalaComACasa() {
        val contesta = listOf("valor", "preço", "total", "taxa", "frete").flatMap { v ->
            val o = if (v == "taxa") "a" else "o"; val e = if (v == "taxa") "a" else "e"
            listOf("por que deu ess$e $v?", "pq ess$e $v?", "por que $o $v é ess$e?", "que $v é ess$e?", "$o $v é ess$e mesmo?", "$o $v tá cert$o?", "ess$e $v tá cert$o?", "é ess$e $v mesmo?", "oi, por que $o $v ficou assim?", "$o $v tá errad$o", "ess$e $v tá alto", "nossa, que $v é ess$e")
        } + listOf("por que tem taxa?", "por que cobra taxa?", "por que cobraram taxa?", "por que tão caro?", "pq deu tudo isso?", "deu isso tudo?", "por que ficou esse valor?", "por que o pix é esse valor?", "porque deu esse valor?", "tudo isso de taxa?", "por que a taxa é essa?", "não era esse o valor")
        for (forma in listOf(PaymentMethod.PIX, PaymentMethod.CASH)) emTodoCardapio(contesta, esperado = true, forma = forma)
        val pergunta = listOf("qual o valor?", "qual o valor mesmo?", "quanto deu?", "quanto é mesmo?", "qual o total?", "quanto ficou meu pedido?", "qual o valor do pedido?", "me fala o valor", "qual a taxa?", "quanto é a taxa de entrega?", "qual o valor da entrega?", "tem taxa de entrega?", "qual o valor desse pedido?", "quanto deu tudo?", "qual é a taxa?")
        for (forma in listOf(PaymentMethod.PIX, PaymentMethod.CASH)) emTodoCardapio(pergunta, esperado = false, forma = forma)
    }

    /** Com pedido aberto, "quando vão entregar?" é do pedido dele. Com um lugar, um bairro ou o horário de sempre, é do cadastro. */
    @Test fun quandoVaoEntregarRespondeASituacao() {
        val quando = listOf("quando", "que horas", "a que horas").flatMap { q -> listOf("vão entregar?", "vocês vão entregar?", "vai entregar?", "vão entregar meu pedido?", "vai ser entregue?", "vão me entregar?").map { "$q $it" } } + listOf(
            "quando entrega?", "quando entregam?", "quando vocês entregam?", "quando vcs entregam meu pedido?", "oi, quando vão entregar?", "vão entregar quando?", "entrega quando?", "vocês vão entregar hoje ainda?", "vocês ainda vão entregar hoje?", "ainda vão entregar?", "vão entregar hoje?",
            "vocês vão entregar?", "ainda entregam hoje?", "vai entregar ainda hoje?", "vão entregar logo?", "quando vão mandar?", "quando sai pra entrega?", "quando vai sair?", "vão demorar pra entregar?", "e aí, vocês vão entregar hoje ainda?", "quando entrega em casa?", "vão entregar aqui em casa?", "vão entregar amanhã?",
        )
        val erradas = mutableListOf<String>()
        for (modelo in modelos) for ((nome, base) in casas) for (lugar in lugares) for (estado in estados) for (fala in quando) {
            val casa = base.copy(modelo = modelo)
            val r = diz(fala, lugar, casa, listOf(pedido(casa, estado)))
            if (r.chamou || "*Pedido #14*" !in r.fala || "Entregamos" in r.fala) erradas += "$fala [$modelo $nome $lugar $estado] ${r.fala.take(80)}"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        for (lugar in lugares) for (fala in listOf("vocês entregam no Centro?", "quais bairros vocês entregam?", "vocês entregam?", "tem entrega?")) diz(fala, lugar).let { assertFalse("$lugar $fala: ${it.fala}", it.chamou || "*Pedido #14*" in it.fala) }
    }

    /** Quem quer comprar de novo encontra a porta aberta, e não uma conversa muda. */
    @Test fun quemQuerComprarDeNovoAbreACompra() {
        val cardapio = listOf("quero ver", "manda", "me manda", "posso ver", "mostra", "me passa", "cadê").flatMap { v -> listOf("o cardápio de novo", "o cardápio novamente", "o cardápio outra vez", "de novo o cardápio").map { "$v $it" } }
        val quem = listOf("pra minha mãe", "pro meu marido", "pra outra pessoa", "para um amigo", "pra minha vizinha", "pra uma amiga", "pros meus filhos", "pra minha esposa")
        val paraAlguem = quem.flatMap { q -> listOf("agora quero pedir $q", "quero pedir $q", "quero pedir $q também", "queria pedir $q", "quero fazer um pedido $q") }
        emTodoCardapio(cardapio + paraAlguem, esperado = false)
        for (q in quem) for (fala in listOf("quero uma marmita $q", "queria 2 marmitas $q")) { assertFalse(fala, diz(fala, OrderStep.MAIN_MENU).chamou); assertTrue(fala, diz(fala, OrderStep.COMPLETE).chamou) }
        // Pedir um favor a alguém continua recado.
        emTodoCardapio(listOf("vou pedir pro meu marido receber", "vou pedir pra minha mãe descer", "quero pedir pra minha mãe receber", "vou pedir pro porteiro abrir", "quero pedir pra vocês não buzinarem", "queria pedir pra você caprichar", "queria pedir desculpas", "quero pedir um favor"), esperado = true)
    }

    /** "Já paguei, quero fazer outro pedido": a casa confere o Pix, e o menu abre na hora. A conversa não emudece. */
    @Test fun quemPagouEQuerOutroPedidoAvisaDoPixEAbreAcompra() {
        val erradas = mutableListOf<String>()
        val falas = listOf("já paguei", "paguei", "já fiz o pix", "pix feito", "tá pago", "mandei o comprovante", "transferi").flatMap { p -> listOf("quero fazer outro pedido", "quero ver o cardápio", "posso fazer um novo pedido?", "agora quero pedir pra minha mãe").flatMap { q -> listOf("$p, $q", "$p e $q", "oi, $p. $q") } }
        for (modelo in modelos) for ((nome, base) in casas) for (lugar in lugares) for (estado in estados) for (fala in falas) {
            val casa = base.copy(modelo = modelo)
            val aberto = listOf(pedido(casa, estado, PaymentMethod.PIX))
            val r = diz(fala, lugar, casa, aberto); val sem = diz("quero fazer outro pedido", lugar, casa, aberto)
            val avisou = r.effects.contains(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)) && !r.chamou && r.fala.startsWith("Avisei a casa. Quem confere o Pix é ela.\n\n")
            if (!avisou || r.next.step != sem.next.step || !r.fala.endsWith(sem.fala) || Regex("caiu|confirmad|recebemos|recebid").containsMatchIn(r.fala.lowercase())) erradas += "$fala [$modelo $nome $lugar $estado] ${r.next.step} ${r.fala.take(90)}"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        assertEquals(OrderStep.PEDIDO, diz("já paguei, quero fazer outro pedido", OrderStep.MAIN_MENU, abertos = listOf(pedido(Casa(), pagamento = PaymentMethod.PIX))).next.step)
        // Em dinheiro ou cartão não há Pix a conferir: só abre a compra.
        for (lugar in lugares) for (fala in listOf("já paguei, quero fazer outro pedido", "já paguei, quero ver o cardápio", "paguei, quero pedir mais")) diz(fala, lugar).let { assertTrue("$lugar $fala: ${it.fala}", it.effects.isEmpty() && !it.chamou && "conferir" !in it.fala && "Fazer pedido" in it.fala || it.next.step == OrderStep.PEDIDO) }
        // O que ainda é do pedido pago continua com a casa, com a situação junto.
        for (fala in listOf("já paguei, põe mais uma coca", "já paguei, posso pedir uma coca nesse?", "já paguei, posso pedir sem cebola?")) for (lugar in lugares) assertTrue(fala, diz(fala, lugar, abertos = listOf(pedido(Casa(), pagamento = PaymentMethod.PIX))).chamou)
    }

    /** Votos de festa são cortesia: com pedido na casa, nem ela é chamada nem o menu volta. */
    @Test fun votosDeFestaSaoCortesia() {
        val votos = listOf("feliz natal", "boas festas", "feliz ano novo", "bom fim de semana", "bom final de semana", "bom feriado", "feliz páscoa", "bom domingo", "ótimo fim de semana", "um feliz natal", "feliz natal e um próspero ano novo", "feliz 2027", "boa semana", "bom sábado", "tenha um bom dia", "tenham uma ótima noite", "uma boa noite")
        val falas = votos.flatMap { v -> listOf(v, "$v!", "$v pra vocês", "$v a todos", "$v pra você também", "obrigada, $v", "$v, obrigado", "ok, $v", "$v 🎄", "$v pra você e sua família") } + listOf("igualmente", "pra você também", "obrigada, igualmente") +
            listOf("feliz natal", "boas festas", "feliz ano novo").flatMap { v -> listOf(", que deus abençoe", " e obrigada pela atenção", "!!! vcs são demais", ", muita saúde e paz", " e tudo de bom", ", deus abençoe vocês e sua família", ". obrigado pelo carinho de sempre").map { "$v$it" } } +
            listOf("bom apetite", "bom almoço", "bom almoço pra vocês", "obrigada, bom almoço", "bom jantar", "bom descanso", "bom trabalho", "bom trabalho pra vocês!")
        val erradas = mutableListOf<String>()
        fun ve(fala: String, onde: String, r: OrderDecision.Reply) { if (r.reply != null || r.effects.isNotEmpty() || r.next.step == OrderStep.HANDOFF) erradas += "$fala [$onde] ${r.fala.take(60)}" }
        for ((nome, casa) in casas) for (lugar in lugares) for (fala in falas) {
            for (estado in estados) ve(fala, "$nome $lugar $estado", diz(fala, lugar, casa, listOf(pedido(casa, estado))))
            ve(fala, "$nome $lugar entregue", diz(fala, lugar, casa, emptyList(), entregue = pedido(casa, OrderStatus.DELIVERED, haMinutos = 60).copy(deliveredAt = em(casa.hora).toEpochMilli() - 600_000L)))
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        for (lugar in listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU)) for (fala in listOf("só isso", "era só isso", "era isso", "é só isso mesmo, obrigada", "vou aguardar", "ok, vou aguardar", "tá bom, vou esperar", "fico aguardando, obrigada")) assertTrue("$lugar $fala", diz(fala, lugar).let { it.reply == null && it.effects.isEmpty() })
        // O voto não esconde o que vem junto, nem responde por quem pergunta da data.
        for (lugar in lugares) {
            for (fala in listOf("feliz natal, o número é 120", "boas festas! tira a cebola", "bom fim de semana, minha mãe vai receber", "feliz natal, vocês são péssimos", "vou aguardar no portão", "vou esperar lá embaixo", "bom almoço, faltou a coca")) assertTrue(fala, diz(fala, lugar).chamou)
            for (fala in listOf("feliz natal, cadê meu pedido?", "feliz natal, vocês aceitam cartão?", "vocês abrem no natal?", "vão abrir no ano novo?", "feliz natal, quero fazer outro pedido")) diz(fala, lugar).let { assertTrue("$lugar $fala", !it.chamou && it.reply != null) }
            assertTrue("sem pedido nenhum, é começo de conversa", diz("feliz natal", lugar, abertos = emptyList()).reply != null || lugar == OrderStep.COMPLETE)
        }
    }

    private fun entregueHaPouco(casa: Casa = Casa(), recebimento: Recebimento = Recebimento.ENTREGA) =
        pedido(casa, OrderStatus.DELIVERED, haMinutos = 60).copy(deliveredAt = em(casa.hora).toEpochMilli() - 600_000L, recebimento = recebimento)
    private fun calou(r: OrderDecision.Reply) = r.reply == null && r.effects.isEmpty() && r.next.step != OrderStep.HANDOFF

    private fun atrasado(casa: Casa = Casa()) = pedido(casa).copy(previsaoAte = em(casa.hora).toEpochMilli() - 600_000L)
    private val semMarca = listOf("arrasou hein", "caraca que felicidade", "que Deus prospere o negócio de vocês", "partiu comer", "aí sim", "saudade de vocês", "que povo arretado de bom")
    private fun soNaBandeja(r: OrderDecision.Reply, lugar: OrderStep) = r.fala == TextosDaCasa.DEIXEI && r.effects == listOf(OrderEffect.DeixaNaBandeja) && r.next.step == lugar

    /** Nada reconhecido e nenhuma marca de recado: a casa lê quando puder, e o robô continua. Com o pedido atrasado, ou insistindo, chama. */
    @Test fun oQueNaoTemMarcaDeRecadoFicaNaBandejaEORoboContinua() {
        val erradas = mutableListOf<String>()
        for ((nome, casa) in casas) for (lugar in lugares) for (fala in semMarca) {
            for (estado in estados) {
                if (!soNaBandeja(diz(fala, lugar, casa, listOf(pedido(casa, estado))), lugar)) erradas += "$fala [$nome $lugar $estado]"
                if (!diz(fala, lugar, casa, listOf(pedido(casa, estado)), leu = true).chamou) erradas += "$fala [insistiu $nome $lugar $estado]"
            }
            if (!diz(fala, lugar, casa, listOf(atrasado(casa))).chamou) erradas += "$fala [atrasado $nome $lugar]"
        }
        for (lugar in lugares) {
            val r = diz("arrasou hein", lugar, abertos = emptyList(), entregue = entregueHaPouco()); if (!soNaBandeja(r, lugar)) erradas += "entregue $lugar ${r.fala}"
            if (!diz("arrasou hein", lugar, abertos = emptyList(), entregue = entregueHaPouco(), leu = true).chamou) erradas += "entregue, insistiu $lugar"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
    }

    /** O que o robô não reconhece e não traz marca de agrado chama a casa com som, nunca fica na bandeja sem som. */
    @Test fun oQueORoboNaoEntendeSemAgradoToca() {
        val serias = listOf(
            "kancela", "me arrependi", "paçei mau", "zonza", "taquicardia", "procurar Jurandir",
            "jurandir recebe", "oficina do beto", "vire à direita", "potao azul", "mofo", "amassou",
        )
        val erradas = mutableListOf<String>()
        for ((nome, casa) in casas) for (lugar in lugares) for (estado in estados) for (fala in serias) {
            val r = diz(fala, lugar, casa, listOf(pedido(casa, estado)))
            if (!r.chamou || OrderEffect.DeixaNaBandeja in r.effects) erradas += "$fala [$nome $lugar $estado] ${r.effects} ${r.fala.take(60)}"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
    }

    /** O que a casa precisa ler toca também com o pedido atrasado, e depois de entregue o relato não vai para a bandeja. */
    @Test fun oRecadoContinuaTocandoAtrasadoOuEntregue() {
        val erradas = mutableListOf<String>()
        for (lugar in lugares) for (fala in recados) diz(fala, lugar, abertos = listOf(atrasado())).let { if (!it.chamou) erradas += "$fala [$lugar] ${it.fala.take(60)}" }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        val serias = listOf("o número é 120", "sem cebola tá?", "o portão é o azul", "mudei de ideia", "fechado", "o motoboy passou direto", "bateria acabando", "alagou tudo", "👎", "😡", "arrasou hein 😡", "naaaaao", "https://maps.app.goo.gl/AbCdEf", "azia que tá queimando tudo")
        for (lugar in lugares) for (fala in serias) assertTrue("$lugar $fala", diz(fala, lugar).chamou)
        for (lugar in lugares) for (fala in listOf("a sacola rasgou no caminho", "o rapaz deixou no vizinho", "que dor de barriga", "falta de ar", "intoxicação braba", "ele surtou", "fulano estragou tudo"))
            assertTrue("entregue: $lugar $fala", diz(fala, lugar, abertos = emptyList(), entregue = entregueHaPouco()).chamou)
    }

    /** A bandeja é a última parada: o que outra leitura já manda à casa por um motivo dela toca, tenha ou não marca de recado. */
    @Test fun oQueTemMotivoProprioNuncaVaiParaABandeja() {
        val erradas = mutableListOf<String>()
        val motivos = listOf("me acode", "moça, me acuda", "égua, vocês são é o bicho", "murcho", "x-tudo amassado", "horrível", "sim", "sim, moça", "já fiz", "uhum", "camarão", "só uma", "tá bom, é essa", "é pro moço", "tô aqui")
        for ((nome, casa) in casas) for (lugar in lugares) for (estado in estados) for (fala in motivos) {
            diz(fala, lugar, casa, listOf(pedido(casa, estado))).let { if (!it.chamou) erradas += "$fala [$nome $lugar $estado] ${it.fala.take(60)}" }
        }
        for (lugar in lugares) for (fala in listOf("me acode", "x-tudo amassado", "murcho", "Fria!", "toda queimada", "duro demais", "égua, vocês são é o bicho")) diz(fala, lugar, abertos = emptyList(), entregue = entregueHaPouco()).let { if (!it.chamou) erradas += "$fala [entregue $lugar] ${it.fala.take(60)}" }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
    }

    /** A casa cancelou um pedido há pouco, ou tem um Pix a devolver, e há outro aberto: até a frase sem marca nenhuma pode ser do dinheiro dele. */
    @Test fun comPedidoCanceladoHaPoucoOuPixADevolverNadaVaiParaABandeja() {
        val recusado = pedido(Casa(), OrderStatus.CANCELLED, PaymentMethod.PIX, numero = 13).copy(cancelledAt = em("11:50").toEpochMilli())
        for (lugar in listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU)) for (fala in semMarca) {
            val s = OrderConversationState(step = lugar, orderKey = "k0")
            diz(fala, s, cancelado = recusado).let { assertTrue("cancelado: $lugar $fala ${it.fala}", it.chamou) }
            diz(fala, s, pixCancelado = recusado).let { assertTrue("Pix: $lugar $fala ${it.fala}", it.chamou) }
            diz(fala, s).let { assertTrue("sem nada a devolver: $lugar $fala ${it.fala}", soNaBandeja(it, lugar)) }
        }
    }

    /** Festa conhecida, só como a mensagem inteira. Atrasado também: quem elogia não está cobrando. */
    @Test fun festaDeQuemGostouNaoPedeResposta() {
        val festas = listOf("eba", "ebaaa!", "oba", "uhuul", "aeee", "bjs", "beijos", "beijo no coração", "tmj", "tamo junto", "gratidão", "brigadão", "fica com deus", "sucesso pra vocês", "minha filha amou", "meu marido adorou demais", "todo mundo gostou muito",
            "minha mãe amou, obrigada!", "gostei muito do tempero", "que capricho", "vocês arrasaram", "melhor marmita da cidade", "amo a comida de vocês", "lambi os dedos kkk", "a farofa tava viciante", "veio bem quentinha", "vou indicar pra todo mundo", "obg meu anjo", "valeu motoboy", "nossa que cheiro bom", "nota 10 pro atendimento")
        val erradas = mutableListOf<String>()
        for ((nome, casa) in casas) for (lugar in lugares) for (fala in festas) {
            for (estado in estados) if (!calou(diz(fala, lugar, casa, listOf(pedido(casa, estado))))) erradas += "$fala [$nome $lugar $estado]"
            if (!calou(diz(fala, lugar, casa, emptyList(), entregue = entregueHaPouco(casa)))) erradas += "$fala [$nome $lugar entregue]"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        for (fala in festas) assertTrue("atrasado: $fala", calou(diz(fala, OrderStep.COMPLETE, abertos = listOf(pedido(Casa()).copy(previsaoAte = em("11:50").toEpochMilli())))))
        for (lugar in lugares) for (fala in listOf("minha filha amou, mas veio frio", "beijos, tira a cebola", "vocês arrasaram, cadê a coca?", "fechado", "mandei errado", "foi meu filho que digitou", "era pra outra pessoa"))
            assertFalse("$lugar $fala", calou(diz(fala, lugar)))
    }

    /** "Recebido" só é notícia boa quando a comida já saiu para a casa dele. */
    @Test fun recebidoComAEntregaNaRuaNaoPedeResposta() {
        val falas = listOf("recebido", "já recebido", "recebi sim", "chegou sim", "chegou agorinha, obrigada", "já peguei", "peguei aqui", "tá na mão", "já tá comigo")
        fun retira(estado: OrderStatus) = pedido(Casa(), estado).copy(recebimento = Recebimento.RETIRADA)
        for (lugar in lugares) for (fala in falas) {
            assertTrue("$lugar $fala", calou(diz(fala, lugar, abertos = listOf(pedido(Casa(), OrderStatus.OUT_FOR_DELIVERY)))))
            assertTrue("$lugar entregue $fala", calou(diz(fala, lugar, abertos = emptyList(), entregue = entregueHaPouco())))
        }
        for (lugar in lugares) for (fala in listOf("já peguei", "tá na mão", "já tá comigo")) {
            assertFalse("na cozinha: $fala", calou(diz(fala, lugar, abertos = listOf(pedido(Casa(), OrderStatus.ACCEPTED)))))
            assertFalse("era para buscar: $fala", calou(diz(fala, lugar, abertos = listOf(retira(OrderStatus.OUT_FOR_DELIVERY)))))
            assertFalse("um saiu e o outro não: $fala", calou(diz(fala, lugar, abertos = listOf(pedido(Casa(), OrderStatus.OUT_FOR_DELIVERY), pedido(Casa(), numero = 15)))))
            assertFalse("com mais alguma coisa: $fala", calou(diz("$fala, faltou a coca", lugar, abertos = listOf(pedido(Casa(), OrderStatus.OUT_FOR_DELIVERY)))))
        }
    }

    /** "Vou fazer o pix agora" parava o robô, e o cliente ficava sem a chave que ia usar. */
    @Test fun quemVaiFazerOPixAgoraRecebeAChaveEOValor() {
        val pix = pedido(Casa(), pagamento = PaymentMethod.PIX)
        for (lugar in lugares) {
            for (fala in listOf("vou fazer o pix agora", "já já faço o pix", "tô fazendo o pix", "ok, vou fazer o pix", "vou mandar o pix", "agora faço o pix")) {
                val r = diz(fala, lugar, abertos = listOf(pix)); assertTrue("$lugar $fala: ${r.fala}", r.fala.startsWith("💳 *Pix do pedido #14*\n") && r.effects.isEmpty() && r.next.step == lugar)
                assertTrue("dois no Pix: $fala", diz(fala, lugar, abertos = listOf(pix, pix.copy(id = "b", orderNumber = 15))).chamou)
                assertTrue("sem Pix aberto: $fala", diz(fala, lugar).chamou)
            }
            for (fala in listOf("vou fazer o pix amanhã", "vou fazer o pix da metade", "vou fazer o pix no nome da minha mãe", "não consigo fazer o pix")) assertTrue("$lugar $fala", diz(fala, lugar, abertos = listOf(pix)).chamou)
            for (fala in listOf("prontinho, pix feito, obrigada", "prontinho, já paguei")) assertTrue("$lugar $fala", diz(fala, lugar, abertos = listOf(pix)).avisouDoPix)
        }
    }

    /** Cobrança em dobro ou suspeita de golpe: direto com a casa, sem a situação do pedido por cima. */
    @Test fun queixaDeCobrancaVaiDiretoParaACasa() {
        val dobrado = listOf("paguei", "já paguei", "pagamos", "eu paguei").flatMap { p -> listOf("dobrado", "em dobro", "duplicado", "duas vezes", "2x", "o pix duas vezes", "a mais", "o dobro").map { "$p $it" } }
        val deNovo = listOf("tão me cobrando", "estão me cobrando", "o motoboy cobrou", "o entregador tá cobrando", "o motoboy quer cobrar", "me cobraram", "vocês me cobraram", "cobraram o pix").flatMap { c -> listOf("de novo", "outra vez", "novamente", "duas vezes").map { "$c $it" } }
        val golpe = listOf("já paguei isso é golpe", "isso é golpe", "isso é golpe?", "paguei e é golpe", "caí num golpe", "isso é fraude", "já paguei e tão me cobrando", "o motoboy tá cobrando e eu já paguei", "cobrança em dobro", "veio cobrança duplicada", "cobrança indevida", "vou ter que pagar de novo?", "querem que eu pague de novo", "passou meu cartão duas vezes", "debitou duas vezes")
        val erradas = mutableListOf<String>()
        for ((nome, casa) in casas) for (lugar in lugares) for (forma in listOf(PaymentMethod.PIX, PaymentMethod.CARD, PaymentMethod.CASH)) for (fala in dobrado + deNovo + golpe) for (estado in estados) {
            val r = diz(fala, lugar, casa, listOf(pedido(casa, estado, forma)))
            if (!r.chamou || r.fala != TextosDaCasa.PESSOA) erradas += "$fala [$nome $lugar $forma $estado] ${r.fala.take(60)}"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        for (fala in listOf("já paguei", "paguei em 2x no cartão", "posso pagar em 2x?", "vocês cobram taxa?", "cobra entrega?", "quanto cobram a entrega?")) assertFalse(fala, diz(fala, OrderStep.COMPLETE, abertos = listOf(pedido(Casa(), pagamento = PaymentMethod.PIX))).fala == TextosDaCasa.PESSOA)
    }

    /** "Quando vai chegar?" pergunta só a situação. No prazo, o robô responde e a casa não é chamada; atrasado, ela é. */
    @Test fun quandoVaiChegarRecebeSoASituacao() {
        val falas = listOf(
            "quando vai chegar?", "quando vai chegar meu pedido?", "quando meu pedido vai chegar?", "meu pedido vai chegar quando?", "vai chegar quando?", "vai chegar logo?", "quando é que vai chegar?", "queria saber quando vai chegar",
            "boa tarde, quando vai chegar?", "por favor, quando vai chegar?", "tem previsão?", "qual a previsão?", "qual a previsão de entrega?", "alguma previsão?", "previsão de chegada?", "qual horário vai chegar?", "quando fica pronto?", "já saiu daí?",
        )
        emTodoCardapio(falas, esperado = false)
        emTodoCardapio(falas, esperado = false, forma = PaymentMethod.PIX)
        for (lugar in lugares) for (fala in falas) {
            diz(fala, lugar).let { assertTrue("$lugar $fala: ${it.fala}", "*Pedido #14*\nEm preparo." in it.fala && it.effects.isEmpty()) }
            assertTrue("$lugar $fala", diz(fala, lugar, abertos = listOf(pedido(Casa()).copy(previsaoAte = em("11:50").toEpochMilli()))).chamou)
        }
        for (lugar in lugares) for (fala in listOf("quando vai chegar? é apto 32", "tem previsão? tira a cebola", "vai chegar logo? o interfone tá quebrado")) assertTrue(fala, diz(fala, lugar).chamou)
    }

    /** Com o segundo pedido montado e ainda não confirmado, calar em "só isso" o faria achar que pediu. */
    @Test fun soIssoComItensGuardadosTemResposta() {
        var r = diz("menu", OrderStep.MAIN_MENU)
        for (fala in listOf("1", "2", "1", "1")) r = diz(fala, r.next)
        assertTrue(r.fala, r.next.pedido.montagem.carrinho.isNotEmpty())
        val menu = diz("menu", r.next)
        assertTrue(menu.fala, menu.next.step == OrderStep.MAIN_MENU && "guardados" in menu.fala)
        for (fala in listOf("só isso", "era só isso, obrigada", "é só isso mesmo")) diz(fala, menu.next).let {
            assertTrue("$fala: ${it.fala}", it.reply != null && !it.chamou && it.next.pedido.montagem.carrinho.isNotEmpty())
        }
        for (lugar in listOf(OrderStep.COMPLETE, OrderStep.MAIN_MENU)) { assertEquals(null, diz("só isso", lugar).reply); assertTrue("com o carrinho vazio, a pergunta é do pedido feito", diz("só isso?", lugar).chamou) }
    }

    /** Onde vão entregar, o endereço que está no pedido, a taxa que ele estranha e a quantidade: quem sabe é a casa. */
    @Test fun ondeVaoEntregarETaxaPorQueSaoComACasa() {
        val onde = listOf("onde vai entregar?", "onde vão entregar?", "vai entregar onde?", "onde vocês vão entregar?", "vocês vão entregar onde?", "vão me entregar onde?", "qual o endereço que tá aí?", "qual endereço tá aí?", "qual o endereço que eu passei?", "que endereço ficou aí?")
        val taxa = listOf("tem taxa por quê?", "vocês cobram taxa por quê?", "essa taxa por quê?", "cobraram taxa por quê?", "o valor mudou por quê?", "tá cobrando frete pq?")
        emTodoCardapio(onde + taxa, esperado = true)
        emTodoCardapio(listOf("uma só tá bom", "só uma tá bom", "uma só tá ótimo"), esperado = true, onde = listOf(OrderStep.COMPLETE))
        emTodoCardapio(listOf("onde vocês entregam?", "vocês entregam onde?", "qual o endereço de vocês?", "onde vocês ficam?", "qual o endereço que vocês ficam?", "tem taxa?", "vocês cobram taxa?", "qual a taxa?", "tá bom", "tá ótimo"), esperado = false)
    }

    /** "Recebido" num pedido no Pix se lê como "Pix recebido", em qualquer pergunta. A frase também não diz se o Pix já foi conferido. */
    @Test fun pedidoNovoNoPixNuncaDizRecebido() {
        for (modelo in modelos) for ((nome, base) in casas) for ((lugar, fala) in lugares.flatMap { l -> listOf("meu pedido", "cadê meu pedido?", "já saiu?", "quando vai chegar?").map { l to it } } + (OrderStep.MAIN_MENU to "3")) {
            val casa = base.copy(modelo = modelo)
            fun resposta(forma: PaymentMethod) = diz(fala, lugar, casa, listOf(pedido(casa, OrderStatus.NEW, forma))).fala
            resposta(PaymentMethod.PIX).let { assertTrue("$modelo $nome $lugar $fala: $it", "*Pedido #14*\n$COM_A_CASA\n" in it && "Recebido" !in it) }
            for (forma in listOf(PaymentMethod.CASH, PaymentMethod.CARD)) assertTrue("*Pedido #14*\nRecebido. A casa vai conferir.\n" in resposta(forma))
        }
        // Em dinheiro e cartão, só quando ele fala do pagamento.
        for (forma in listOf(PaymentMethod.CASH, PaymentMethod.CARD)) for (lugar in lugares) for (fala in listOf("já paguei", "tá pago", "segue o comprovante", "já paguei, vai demorar?", "já saiu? já paguei", "qual o valor que tenho que pagar?"))
            diz(fala, lugar, abertos = listOf(pedido(Casa(), OrderStatus.NEW, forma))).fala.let { assertTrue("$forma $lugar $fala: $it", "*Pedido #14*\n$COM_A_CASA\n" in it) }
    }

    /** "É apto 32, quero fazer outro pedido": a compra abre e o recado chega à casa, sem a conversa emudecer. */
    @Test fun recadoJuntoDeOutroPedidoAvisaACasaEAbreACompra() {
        val recados = listOf(
            "muda o endereço", "errei o endereço", "manda pra rua das flores", "o número é 120", "é apto 32", "o interfone tá quebrado",
            "tira a cebola", "o primeiro é sem cebola", "troca a coca por suco", "põe mais uma coca no outro",
            "vou buscar", "não vou estar em casa", "pode deixar na portaria", "minha mãe vai receber",
            "troco pra 100", "o motoboy foi grosso", "demorou", "cadê meu pedido?", "e o meu pedido?", "não tem campainha",
        )
        val compras = listOf("quero fazer outro pedido", "queria fazer um novo pedido", "quero outro pedido", "o mesmo de sempre", "quero o de sempre", "quero repetir o pedido")
        val erradas = mutableListOf<String>(); var vistas = 0
        for (modelo in modelos) for ((nome, base) in casas) for (lugar in lugares) for (estado in estados) for (forma in listOf(PaymentMethod.CASH, PaymentMethod.PIX)) for (compra in compras) {
            val casa = base.copy(modelo = modelo); val abertos = listOf(pedido(casa, estado, forma))
            val sem = diz(compra, lugar, casa, abertos)
            for (recado in recados) for (fala in listOf("$recado, $compra", "$compra, $recado", "oi, $recado. $compra")) {
                val r = diz(fala, lugar, casa, abertos); vistas++
                val certo = r.effects == listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)) && r.next.step == sem.next.step && r.next.step != OrderStep.HANDOFF && r.fala == listOf("Avisei a casa sobre o pedido #14.", sem.fala).filter { it.isNotEmpty() }.joinToString("\n\n")
                if (!certo) erradas += "$fala [$modelo $nome $lugar $estado $forma] ${r.next.step} ${r.effects} ${r.fala.take(90)}"
            }
        }
        assertTrue("${erradas.size} de $vistas:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        // O pedido 14 que ele não quer mais, ou não quer agora: a cozinha não pode fazer sem a casa saber.
        val desistencias = listOf("não quero mais", "não quero mais esse pedido", "não quero esse", "não manda esse", "não manda ainda", "pode mandar amanhã", "manda só amanhã")
        val caladas = mutableListOf<String>()
        for (modelo in modelos) for ((nome, base) in casas) for (lugar in lugares) for (estado in estados) for (compra in listOf("quero fazer outro pedido", "quero outro pedido")) {
            val casa = base.copy(modelo = modelo); val abertos = listOf(pedido(casa, estado))
            val sem = diz(compra, lugar, casa, abertos)
            for (d in desistencias) for (fala in listOf("$d, $compra", "$d $compra", "$compra, $d", "$compra $d")) {
                // "Não quero mais" fechando a frase já é pedido de cancelamento, e para a conversa.
                if (fala.startsWith("$compra, não quero mais")) continue
                val r = diz(fala, lugar, casa, abertos)
                if (r.effects != listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)) || r.next.step != sem.next.step || r.fala != listOf("Avisei a casa sobre o pedido #14.", sem.fala).filter { it.isNotEmpty() }.joinToString("\n\n")) caladas += "$fala [$modelo $nome $lugar $estado] ${r.next.step} ${r.effects} ${r.fala.take(90)}"
            }
        }
        for (lugar in lugares) for (fala in listOf("não quero outro pedido", "não quero fazer outro pedido")) diz(fala, lugar).let { assertTrue("$fala: ${it.fala}", "Avisei a casa" !in it.fala) }
        assertTrue("${caladas.size}:\n" + caladas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), caladas.isEmpty())
        emTodoCardapio(listOf("cancela esse, quero outro pedido", "cancela esse, quero fazer outro pedido", "quero fazer outro pedido, não quero mais", "quero fazer outro pedido, não quero mais esse pedido"), esperado = true)
        val dois = diz("é apto 32, quero fazer outro pedido", OrderStep.COMPLETE, abertos = listOf(pedido(Casa()), pedido(Casa(), numero = 15)))
        assertTrue(dois.fala, dois.fala.startsWith("Avisei a casa para ler sua mensagem.\n\n"))
        diz("é apto 32, quero fazer outro pedido", OrderStep.MAIN_MENU, novo = true).let { assertTrue(it.fala, "Avisei a casa sobre o pedido #14." in it.fala && "Como é o primeiro com a gente" in it.fala) }
    }

    /** "Não" colado no pedido de repetir recusa o de sempre: a lista abre e o carrinho fica vazio. Longe dele, é do pedido que a casa já tem. */
    @Test fun naoQueroODeSempreNaoRepeteOUltimo() {
        val erradas = mutableListOf<String>()
        // Queixa do que chegou, ou desistência do que ainda vai: a casa lê, e o carrinho não enche.
        val daCasa = listOf(
            "não é o mesmo de sempre", "não era o de sempre", "não foi o mesmo de sempre", "isso não era o de sempre", "a comida não foi a mesma de sempre", "a marmita não foi a mesma de sempre", "o lanche hoje não foi o mesmo de sempre",
            "não veio o mesmo de sempre", "não tava igual o de sempre", "não chegou o de sempre", "não pedi o de sempre", "por que não o mesmo de sempre?", "não quero mais o de sempre", "não quero mais o mesmo de sempre, quero outro prato",
            "não precisa mandar o mesmo de sempre", "não precisa mais o de sempre", "não vou querer mais o mesmo de sempre", "não manda mais o de sempre", "não manda ainda o de sempre", "não manda agora o de sempre",
            "não manda o mesmo de sempre", "não faz o de sempre", "não queria o de sempre", "não o mesmo de sempre", "não repete o pedido",
            "não quero o de sempre mais", "não vou querer o de sempre mais", "não quero repetir mais", "não quero o de sempre agora", "não quero o de sempre ainda",
        )
        val recusas = listOf("não quero o mesmo de sempre", "não quero o de sempre", "não quero repetir o pedido", "não quero repetir", "não vou querer o mesmo de sempre", "hoje não quero o de sempre", "n quero o de sempre", "não quero o de sempre, quero mais uma coca", "não quero o de sempre, agora quero pizza")
        for (modelo in modelos) for ((lugar, estado, ultimo) in umPedidoDe(modelo).let { u -> lugares.flatMap { l -> estados.map { Triple(l, it, u) } } }) {
            val casa = Casa(modelo = modelo); val abertos = listOf(pedido(casa, estado))
            fun carrinho(r: OrderDecision.Reply) = r.next.pedido.montagem.carrinho
            // Só o menu repete na hora; as outras telas mostram o menu antes.
            assertEquals("$modelo $lugar", lugar == OrderStep.MAIN_MENU, carrinho(diz("o mesmo de sempre", lugar, casa, abertos, ultimo = ultimo)).isNotEmpty())
            for (fala in recusas.flatMap { listOf(it, "$it, quero outro prato", "$it. quero ver o cardápio", "oi, $it") }) diz(fala, lugar, casa, abertos, ultimo = ultimo).let {
                if (carrinho(it).isNotEmpty() || it.effects.isNotEmpty()) erradas += "$fala [$modelo $lugar $estado] ${carrinho(it).size} ${it.effects} ${it.fala.take(80)}"
            }
            // O recado que vem junto da recusa não se perde, e o carrinho continua vazio.
            for (fala in recusas.map { "$it, é apto 32" } + daCasa.flatMap { listOf(it, "oi, $it") }) diz(fala, lugar, casa, abertos, ultimo = ultimo).let {
                if (carrinho(it).isNotEmpty() || it.effects != listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN))) erradas += "$fala [$modelo $lugar $estado] ${it.next.step} ${carrinho(it).size} ${it.effects} ${it.fala.take(80)}"
            }
            for (fala in listOf("não quero esse, o mesmo de sempre", "não quero esse, quero o de sempre", "não manda esse, manda o de sempre")) diz(fala, lugar, casa, abertos, ultimo = ultimo).let {
                if (carrinho(it).isEmpty() == (lugar == OrderStep.MAIN_MENU) || !it.fala.startsWith("Avisei a casa sobre o pedido #14.\n\n")) erradas += "$fala [$modelo $lugar $estado] ${carrinho(it).size} ${it.effects} ${it.fala.take(80)}"
            }
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
    }

    /** "Pode mandar" que só fecha a compra é dela. Com mais alguma coisa, pode ser do pedido que a casa já tem. */
    @Test fun podeMandarNoFimDaCompraNaoChamaACasa() {
        val erradas = mutableListOf<String>()
        val compras = listOf("o mesmo de sempre", "quero o mesmo de sempre", "quero fazer outro pedido", "quero outro pedido")
        val fecha = listOf("pode mandar", "manda aí", "manda logo", "pode mandar logo, por favor", "pode mandar pra mim", "manda")
        val avisa = listOf("pode mandar amanhã", "não manda", "não pode mandar", "manda separado", "manda depois", "depois manda", "amanhã manda", "esse pode mandar", "não quero esse, manda outro", "não quero esse, pode mandar", "é apto 32, pode mandar")
        for (modelo in modelos) for ((nome, base) in casas) for (lugar in lugares) for (estado in estados) for (compra in compras) {
            val casa = base.copy(modelo = modelo); val abertos = listOf(pedido(casa, estado))
            for ((fim, chama) in fecha.map { it to false } + avisa.map { it to true }) for (fala in listOf("$compra, $fim", "$compra $fim", "$compra. $fim!")) diz(fala, lugar, casa, abertos).let {
                if (it.effects != (if (chama) listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)) else emptyList())) erradas += "$fala [$modelo $nome $lugar $estado] ${it.effects} ${it.fala.take(80)}"
            }
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
    }

    /** Só a compra, com ou sem cortesia, não avisa ninguém. Saúde, queixa, cobrança e cancelamento continuam parando a conversa. */
    @Test fun aCompraSozinhaNaoAvisaEOQueParavaContinuaParando() {
        val compras = listOf("quero fazer outro pedido", "vou querer fazer outro pedido", "será que dá pra fazer outro pedido?", "tem como fazer outro pedido?", "como faço outro pedido?", "quero o mesmo de sempre", "o mesmo de sempre", "repete o último pedido", "quero o mesmo da última vez")
        val limpas = compras.flatMap { c -> listOf(c, "oi, $c", "boa tarde, tudo bem? $c", "$c, por favor", "obrigada! $c", "$c kkk", "feliz natal, $c") } +
            listOf("gostei muito, quero fazer outro pedido", "tava uma delícia, quero o mesmo de sempre", "quero fazer outro pedido pra minha mãe", "quero fazer outro pedido pra retirar", "quero fazer outro pedido no pix", "quero fazer outro pedido, pra retirar", "quero o mesmo de sempre, no cartão", "quero fazer outro pedido nesse mesmo endereço", "aceita cartão? quero fazer outro pedido", "quanto é a entrega? quero o mesmo de sempre", "quero fazer outro pedido, 2 marmitas", "manda o cardápio, quero fazer outro pedido", "me manda o cardápio de novo, quero fazer outro pedido", "pode mandar o cardápio? quero fazer outro pedido", "quero fazer outro pedido, manda o menu")
        val erradas = mutableListOf<String>()
        for (modelo in modelos) for ((nome, base) in casas) for (lugar in lugares) for (estado in estados) for (fala in limpas) {
            val casa = base.copy(modelo = modelo); val r = diz(fala, lugar, casa, listOf(pedido(casa, estado)))
            if (r.effects.isNotEmpty() || r.next.step == OrderStep.HANDOFF) erradas += "$fala [$modelo $nome $lugar $estado] ${r.effects} ${r.fala.take(80)}"
        }
        assertTrue("${erradas.size}:\n" + erradas.distinctBy { it.substringBefore(" [") }.joinToString("\n"), erradas.isEmpty())
        // Aqui ele compara, e não pede de novo.
        emTodoCardapio(listOf("o endereço é o mesmo de sempre"), esperado = true)
        val para = listOf("tenho alergia a camarão", "tinha um cabelo na comida", "veio errado", "me cobraram duas vezes", "cancela o pedido", "quero meu dinheiro de volta", "manda junto com esse")
        emTodoCardapio(para.flatMap { p -> listOf("$p, quero fazer outro pedido", "$p, o mesmo de sempre") }, esperado = true)
    }

    /** O prato de cada casa vale o mesmo que a marmita: mesma resposta, mesmo passo, mesmo aviso. */
    @Test fun oPratoDeCadaCasaValeOMesmoQueAMarmita() {
        fun frases(um: String, varios: String, homem: Boolean): List<String> {
            val meu = if (homem) "meu" else "minha"; val o = if (homem) "o" else "a"; val outro = if (homem) "outro" else "outra"; val umN = if (homem) "um" else "uma"
            return listOf(
                "cadê $meu $um?", "e $meu $um?", "$meu $um já saiu?", "vai demorar $meu $um?", "esperando $meu $um", "nada d$o $um", "não quero mais $o $um", "cancela $o $um", "mais 2 $varios", "2 $varios", "quero mais $umN $um",
                "quero $outro $um", "manda $meu $um aqui em casa", "posso buscar $meu $um?", "$o $um veio $o errad$o", "tem $um?", "quanto custa $o $um?", "$um", "manda $o $um logo",
            )
        }
        val marmita = frases("marmita", "marmitas", homem = false)
        val pratos = listOf(
            Triple("pastel", "pastel" to "pastéis", true), Triple("esfirra", "esfirra" to "esfirras", false), Triple("acai", "açaí" to "açaís", true), Triple("japonesa", "sushi" to "sushis", true),
            Triple("japonesa", "temaki" to "temakis", true), Triple("salgados", "coxinha" to "coxinhas", false), Triple("pizza", "pizza" to "pizzas", false), Triple("hamburguer", "hambúrguer" to "hambúrgueres", true),
            Triple("churrasco", "espetinho" to "espetinhos", true),
        )
        fun jeito(r: OrderDecision.Reply) = Triple(r.next.step, r.effects.map { it.toString() }, r.fala.lines().first().take(30))
        val erradas = mutableListOf<String>()
        for (lugar in lugares) for ((modelo, nome, homem) in pratos) for ((i, fala) in frases(nome.first, nome.second, homem).withIndex()) {
            val deles = Casa(modelo = modelo)
            for (atrasado in listOf(false, true)) {
                fun aberto(c: Casa) = listOf(pedido(c).let { if (atrasado) it.copy(previsaoAte = em("11:50").toEpochMilli()) else it })
                val certo = jeito(diz(marmita[i], lugar, abertos = aberto(Casa()))); val achado = jeito(diz(fala, lugar, deles, aberto(deles)))
                if (certo != achado) erradas += "$fala [$lugar atrasado=$atrasado] $achado, e a marmita: $certo"
            }
            val depois = Casa(); val entregue = { c: Casa -> pedido(c, OrderStatus.DELIVERED, haMinutos = 60).copy(deliveredAt = em("11:50").toEpochMilli()) }
            val certo = jeito(diz(marmita[i], lugar, depois, emptyList(), entregue = entregue(depois))); val achado = jeito(diz(fala, lugar, deles, emptyList(), entregue = entregue(deles)))
            if (certo != achado) erradas += "$fala [$lugar entregue] $achado, e a marmita: $certo"
        }
        assertTrue("${erradas.size}:\n" + erradas.joinToString("\n"), erradas.isEmpty())
    }
}
