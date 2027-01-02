package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.formasDivididas
import com.barberflow.app.adega.domain.pagamento
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.TipoDeAchado
import com.barberflow.app.cardapio.comoEscreveu
import com.barberflow.app.cardapio.estaProcurando
import com.barberflow.app.cardapio.oQueProcura
import com.barberflow.app.cardapio.perguntaAlemDoPrato
import com.barberflow.app.cardapio.podeProcurar
import com.barberflow.app.cardapio.dizQuantas
import com.barberflow.app.cardapio.isVagueYes
import com.barberflow.app.cardapio.juntarAchados
import com.barberflow.app.cardapio.simQueTambemEEntendi
import com.barberflow.app.cardapio.contaAlemDoPrato
import com.barberflow.app.cardapio.dizMaisQueOPrato
import com.barberflow.app.cardapio.pedeEscrito
import com.barberflow.app.cardapio.procuraCaracteristica
import com.barberflow.app.cardapio.naoTemAssim
import com.barberflow.app.cardapio.achaPrato
import com.barberflow.app.cardapio.avisoDeOpcaoSemLer
import com.barberflow.app.cardapio.avisoDeOutroPrato
import com.barberflow.app.cardapio.soPedeOPrato
import com.barberflow.app.cardapio.pratoDaPergunta
import com.barberflow.app.cardapio.procurarNoCardapio
import com.barberflow.app.cardapio.restricaoSemRegistro
import com.barberflow.app.cardapio.semModoDePreparo
import com.barberflow.app.cardapio.soElogiaAComida
import com.barberflow.app.cardapio.temOQueProcurar
import com.barberflow.app.cardapio.DEVOLVEU_O_QUE_COMEU
import com.barberflow.app.cardapio.EmPalavras
import com.barberflow.app.cardapio.PALAVRA_DE_DINHEIRO
import com.barberflow.app.cardapio.assuntoDaCasa
import com.barberflow.app.cardapio.chavePix
import com.barberflow.app.cardapio.confirmaOResumo
import com.barberflow.app.cardapio.contestaOValor
import com.barberflow.app.cardapio.corrigeOPrato
import com.barberflow.app.cardapio.MAX_TEXTO
import com.barberflow.app.cardapio.respostaAberta
import com.barberflow.app.cardapio.dizAlgoDoMenu
import com.barberflow.app.cardapio.ehFrase
import com.barberflow.app.cardapio.falaDeVale
import com.barberflow.app.cardapio.dizChavePix
import com.barberflow.app.cardapio.colouALista
import com.barberflow.app.cardapio.contaOCostume
import com.barberflow.app.cardapio.contaAlgoAlem
import com.barberflow.app.cardapio.contaSaudeOuRestricao
import com.barberflow.app.cardapio.contaOQueFazMal
import com.barberflow.app.cardapio.escreveOPedido
import com.barberflow.app.cardapio.falaDeMudanca
import com.barberflow.app.cardapio.ALERGIA_DITA
import com.barberflow.app.cardapio.citaAlimento
import com.barberflow.app.cardapio.MAX_SAUDE
import com.barberflow.app.cardapio.ALERGIA_INCOMPLETA
import com.barberflow.app.cardapio.Corte
import com.barberflow.app.cardapio.citaTroco
import com.barberflow.app.cardapio.observacaoCom
import com.barberflow.app.cardapio.comAlergia
import com.barberflow.app.cardapio.trocoJuntoDe
import com.barberflow.app.cardapio.falaDeEncomenda
import com.barberflow.app.cardapio.falaDeHora
import com.barberflow.app.cardapio.falaDeOutraHora
import com.barberflow.app.cardapio.ehNomeDoCardapio
import com.barberflow.app.cardapio.ehPedidoNoLugarDoNome
import com.barberflow.app.cardapio.falaDeOutroDia
import com.barberflow.app.cardapio.falaDePagarDepois
import com.barberflow.app.cardapio.falaDePromocao
import com.barberflow.app.cardapio.fraseLimpa
import com.barberflow.app.cardapio.pedidosEspeciais
import com.barberflow.app.cardapio.falaDeRestricao
import com.barberflow.app.cardapio.PAGAMENTO_A_CONFERIR
import com.barberflow.app.cardapio.paraOPapel
import com.barberflow.app.cardapio.pedeCuidado
import com.barberflow.app.cardapio.pedidoComRecado
import com.barberflow.app.cardapio.horarioDaCasa
import com.barberflow.app.cardapio.menuEmPalavras
import com.barberflow.app.cardapio.daUmLugar
import com.barberflow.app.cardapio.daUmaOrdem
import com.barberflow.app.cardapio.mexeNoPedido
import com.barberflow.app.cardapio.mudaOPedidoFeito
import com.barberflow.app.cardapio.pedeAChavePix
import com.barberflow.app.cardapio.pedeGente
import com.barberflow.app.cardapio.semPedirGente
import com.barberflow.app.cardapio.tiraPorAzia
import com.barberflow.app.cardapio.pedeSocorro
import com.barberflow.app.cardapio.pedeGenteComTodasAsLetras
import com.barberflow.app.cardapio.pagouEQuerOutro
import com.barberflow.app.cardapio.pedeParaMandar
import com.barberflow.app.cardapio.pedidoEmFrase
import com.barberflow.app.cardapio.perguntaDeHorario
import com.barberflow.app.cardapio.perguntaDeRestricaoNoEndereco
import com.barberflow.app.cardapio.poeParteNoPix
import com.barberflow.app.cardapio.recadoDoMenu
import com.barberflow.app.cardapio.recadoDoPedido
import com.barberflow.app.cardapio.recebimentoFalado
import com.barberflow.app.cardapio.respostaDaCasa
import com.barberflow.app.cardapio.Andamento
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.OutroPedido
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.pagamentoDividido
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.naoEraPedacoDaRua
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.acabou
import com.barberflow.app.cardapio.aindaFecha
import com.barberflow.app.cardapio.fazerPedido
import com.barberflow.app.cardapio.faixa
import com.barberflow.app.cardapio.guardarAFrase
import com.barberflow.app.cardapio.localizacao
import com.barberflow.app.cardapio.reais
import com.barberflow.app.cardapio.recebendo
import com.barberflow.app.cardapio.reexibir
import com.barberflow.app.cardapio.querFalarComGente
import com.barberflow.app.cardapio.repetirUltimo
import com.barberflow.app.cardapio.passouMal
import com.barberflow.app.cardapio.reageSempre
import com.barberflow.app.cardapio.passouMalNaEspera
import com.barberflow.app.cardapio.responder
import com.barberflow.app.cardapio.semPendencia
import com.barberflow.app.cardapio.soVaiBuscar
import com.barberflow.app.cardapio.temEntrega
import com.barberflow.app.cardapio.texto
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.copiaDaTela
import com.barberflow.app.cardapio.divideAConta
import com.barberflow.app.cardapio.divideEstePedido
import com.barberflow.app.cardapio.repartePagamento
import com.barberflow.app.cardapio.textoRecebido
import com.barberflow.app.cardapio.PALAVRAS_DE_LIGACAO
import com.barberflow.app.cardapio.citaComida
import com.barberflow.app.cardapio.citaPratoDaCasa
import com.barberflow.app.cardapio.barrigaDeQuemGostou
import com.barberflow.app.cardapio.chaveQueFalhou
import com.barberflow.app.cardapio.citaOCorpo
import com.barberflow.app.cardapio.pedeComida
import com.barberflow.app.cardapio.soFalaDoQueVeio
import com.barberflow.app.cardapio.temParaOPapel
import com.barberflow.app.cardapio.temRestricaoNaObservacao
import com.barberflow.app.cardapio.esperaPronto
import com.barberflow.app.cardapio.comoMarmita
import com.barberflow.app.cardapio.dizQuePagou
import com.barberflow.app.cardapio.falaEmPagar
import com.barberflow.app.cardapio.compraClara
import com.barberflow.app.cardapio.compraInteira
import com.barberflow.app.cardapio.pedeOCardapio
import com.barberflow.app.cardapio.pedeOutroPedido
import com.barberflow.app.cardapio.perguntaOValor
import com.barberflow.app.cardapio.outroPedidoComRecado
import com.barberflow.app.cardapio.respondidaPorInteiro
import com.barberflow.app.cardapio.semMarcaNasPontas
import com.barberflow.app.cardapio.soDizQuePagou
import com.barberflow.app.cardapio.soComAAlergia
import com.barberflow.app.cardapio.soSobreACasa
import com.barberflow.app.messaging.FUTURE_GENERATION_TOLERANCE_MS
import com.barberflow.app.messaging.MediaKind
import java.text.Normalizer
import java.time.Instant
import java.util.Locale

/**
 * A conversa do restaurante, do "oi" ao pedido gravado. Pura: não toca banco nem relógio. O pedido em si (item, preço, idade, entrega,
 * pagamento) é todo do motor em `:cardapio-core`; aqui ficam nome, menu, casa fechada, "Meu pedido", comprovante, apagar dados, pessoa
 * da casa e mídia. Usa só os passos START, ASK_NAME, MAIN_MENU, PEDIDO, COMPLETE, LGPD_CONFIRM e HANDOFF.
 */
internal class ConversaDoRestaurante(private val novaChave: () -> String) {

    fun responder(antes: OrderConversationState, input: OrderInput, ctx: OrderTurnContext): OrderDecision {
        return when (val d = avisoCurtoNoNome(turno(antes, input, ctx)).let { comAEscolhaAberta(antes, it, ctx) }.let { if (it is OrderDecision.Reply) contandoParada(antes, it, input, ctx.timedOut) else it }) {
            is OrderDecision.Reply -> comANoticia(antes, comOSamu(d, input), input, ctx).let { it.copy(next = naConta(it.next, ctx).copy(convidouPix = convidouPix(it, input))) }
            is OrderDecision.GravarPedido -> d.copy(state = d.state.copy(convidouPix = false))
            else -> d
        }
    }

    /**
     * Frase escrita que deixa o pedido onde estava ("fechar" abaixo do mínimo, "tem parmegiana?" e "tem feijoada?" sem escolher) é entendida e não conta
     * erro: dois robôs ficariam nisso até o teto da hora. O número, ou qualquer passo dado, zera a conta.
     */
    private fun contandoParada(antes: OrderConversationState, d: OrderDecision.Reply, input: OrderInput, depoisDeHoras: Boolean): OrderDecision.Reply {
        // Quem volta horas depois começa do zero.
        val jaParadas = if (depoisDeHoras) 0 else antes.paradas
        // Quem pede a chave Pix recebe a chave: não anda no pedido, mas também não está preso nele.
        if (d.reply == null || (input.mediaKind == MediaKind.TEXT && pedeAChavePix(normalizeCommand(input.text)))) return d.copy(next = d.next.copy(paradas = if (d.next.step == OrderStep.PEDIDO) jaParadas else 0))
        val agora = d.next.pedido
        val naBusca = agora.montagem.tela == Tela.BUSCA && antes.pedido.montagem.tela in TELAS_SEM_ITEM && agora.montagem.carrinho == antes.pedido.montagem.carrinho
        val parou = input.mediaKind == MediaKind.TEXT && input.text.any(Char::isLetter) && antes.step == OrderStep.PEDIDO && d.next.step == OrderStep.PEDIDO &&
            agora.parte == antes.pedido.parte && (agora == antes.pedido || naBusca)
        if (!parou) return d.copy(next = d.next.copy(paradas = 0))
        if (jaParadas + 1 >= MAX_PARADAS) return pessoa(antes.copy(pedido = agora, paradas = 0), TextosDaCasa.DESISTI)
        return d.copy(next = d.next.copy(paradas = jaParadas + 1))
    }

    /** Calado, ou respondendo só a chave da casa e o valor do outro pedido, o robô não tirou o convite da conversa: ele continua valendo. O número que não valeu também não o tira, nem abrir a lista. */
    private fun convidouPix(d: OrderDecision.Reply, input: OrderInput): Boolean =
        if (TextosDaCasa.PIX_A_DEVOLVER in (d.reply as? OrderReply.Texto)?.corpo.orEmpty()) true
        else if (d.reply == null || d.antesDoMenu || semItemAinda(d.next) || (input.mediaKind == MediaKind.TEXT && (pedeAChavePix(input.text) || perguntaOValor(normalizeCommand(input.text))) && d.next.convidouPix)) d.next.convidouPix
        else false

    /**
     * A casa foi chamada por outra regra, e a frase cita o corpo: "ele não segura nada no estômago" entra como queixa da entrega. O aviso da casa já diz
     * "passou mal" ([assuntosGraves] olha só a palavra); quem escreveu precisa ler do SAMU também. O costume com a comida continua com o texto da alergia.
     */
    private fun comOSamu(d: OrderDecision.Reply, input: OrderInput): OrderDecision.Reply {
        val texto = d.reply as? OrderReply.Texto ?: return d
        if (d.next.step != OrderStep.HANDOFF || input.mediaKind != MediaKind.TEXT || !citaOCorpo(input.text) || contaOCostume(input.text) || barrigaDeQuemGostou(input.text)) return d
        val corpo = when {
            texto.corpo == TextosDaCasa.PESSOA || texto.corpo.startsWith(TextosDaCasa.recado(null).substringBefore('.')) -> TextosDaCasa.PASSOU_MAL
            else -> texto.corpo.replace(TextosDaCasa.PESSOA.removePrefix("Certo! "), TextosDaCasa.PASSOU_MAL)
        }
        return if (corpo == texto.corpo) d else d.copy(reply = texto.copy(corpo = corpo))
    }

    /**
     * Quem só diz "oi" não sabe que a casa cancelou: o recado sai pelo aplicativo, e quem envia é ela. A notícia vai uma vez, em cima da primeira
     * resposta. Fica para a próxima quando a mensagem chamou a casa ou fala de saúde, quando a tela é a de apagar os dados e quando a chave vai
     * sozinha para copiar.
     */
    private fun comANoticia(antes: OrderConversationState, d: OrderDecision.Reply, input: OrderInput, ctx: OrderTurnContext): OrderDecision.Reply {
        val texto = d.reply as? OrderReply.Texto ?: return d
        val corpo = texto.corpo
        val chamou = d.next.step == OrderStep.HANDOFF
        val chavePix = ctx.loja?.pixChave?.let(::sanitizePixKeyForMessage)?.takeIf { it.isNotEmpty() }
        if (ctx.porContar.isEmpty() || antes.step == OrderStep.HANDOFF || d.next.step == OrderStep.LGPD_CONFIRM || OrderEffect.EraseCustomer in d.effects || (chavePix != null && corpo == chavePix)) return d
        if (falaDeAlergiaOuDoenca(input, ctx)) return d
        if (chamou && !(input.mediaKind == MediaKind.TEXT && DIZ_QUE_ESPERA.containsMatchIn(normalizeCommand(input.text)))) return d
        val noticia = noticia(ctx, corpo, comDevolucao = !chamou) ?: return d
        return d.copy(reply = texto.copy(corpo = "$noticia\n\n${TextosDaCasa.semOla(corpo, ctx.customer.name)}"))
    }

    /** Alergia, "passei mal", ou comida com bicho: nada vai em cima da resposta. Toda fala de saúde nova entra aqui. */
    private fun falaDeAlergiaOuDoenca(input: OrderInput, ctx: OrderTurnContext): Boolean {
        val dito = normalizeCommand(semMarcaDeFoto(input.text))
        val cardapio = ctx.loja?.casa?.cardapio
        return falaDeAlergia(dito, cardapio) || adoeceu(dito, cardapio) || comidaFezMal(dito, cardapio)
    }

    /** `null`: [corpo] já conta todos. */
    private fun noticia(ctx: OrderTurnContext, corpo: String = "", comDevolucao: Boolean = true): String? {
        val faltam = ctx.porContar.filterNot { TextosDaCasa.contaOCancelado(corpo, it.orderNumber) }.ifEmpty { return null }
        val continuam = emAndamento(ctx).filterNot { TextosDaCasa.citaOPedido(corpo, it.orderNumber) }.sortedBy { it.orderNumber }
            .joinToString("") { " " + TextosDaCasa.outroContinua(it.orderNumber, comACasa = it.status != OrderStatus.OUT_FOR_DELIVERY) }
        return faltam.sortedBy { it.orderNumber }.joinToString("\n\n") { o ->
            listOfNotNull(TextosDaCasa.cancelado(o.orderNumber) + continuam.takeIf { o == faltam.maxBy { f -> f.orderNumber } }.orEmpty(), TextosDaCasa.PIX_A_DEVOLVER.takeIf { comDevolucao && o.temParteNoPix }).joinToString("\n")
        }
    }

    /** A conversa entra na conta quando o robô chega a oferecer o pedido: casa recebendo e nenhum pedido em andamento. */
    private fun naConta(s: OrderConversationState, ctx: OrderTurnContext): OrderConversationState {
        val oferecendo = s.step == OrderStep.ASK_NAME || s.step == OrderStep.MAIN_MENU || s.step == OrderStep.PEDIDO
        return if (!s.naConta && oferecendo && emAndamento(ctx).isEmpty() && atende(s, requireNotNull(ctx.loja))) s.copy(naConta = true) else s
    }

    /**
     * "1", "sem gelo" e logo "3" na lista que aceita vários: o recado no meio não fecha a escolha, e o "3" ainda se junta ao "1". O recado vai junto
     * para o pedido de antes da escolha, que é de onde ela é refeita.
     */
    private fun comAEscolhaAberta(antes: OrderConversationState, d: OrderDecision, ctx: OrderTurnContext): OrderDecision {
        val balao = antes.balao ?: return d
        if (!ctx.screenUndelivered || ctx.timedOut || d !is OrderDecision.Reply || d.next.step != OrderStep.PEDIDO || d.next.balao != null || balao.pedido.parte != Parte.MONTANDO) return d
        fun Pedido.comORecado(de: Pedido) = copy(observacao = de.observacao, observacaoTrazida = de.observacaoTrazida, comoVeio = de.comoVeio)
        val agora = d.next.pedido
        return if (antes.pedido.comORecado(agora) == agora) d.copy(next = d.next.copy(balao = balao.copy(pedido = balao.pedido.comORecado(agora)))) else d
    }

    /** Quem copia a linha da opção e manda de volta escolheu aquela opção: daqui em diante vale o número. */
    private fun semCopia(s: OrderConversationState, input: OrderInput, ctx: OrderTurnContext, loja: LojaNoTurno): OrderInput {
        // Só o que tem letra e cabe numa opção: o número sozinho segue como sempre. Dois balões não são uma linha copiada.
        if (input.mediaKind != MediaKind.TEXT || input.baloes.size > 1 || ctx.timedOut || ctx.screenUndelivered || input.text.length > MAX_COPIA || input.text.none { it.isLetter() }) return input
        val numero = when (s.step) {
            OrderStep.MAIN_MENU -> TextosDaCasa.copiaDoMenu(input.text)
            OrderStep.LGPD_CONFIRM -> TextosDaCasa.copiaDeApagar(input.text)
            OrderStep.PEDIDO -> copiaDaTela(s.pedido, input.text, ctx.habitual, loja)
            else -> null
        } ?: return input
        return input.copy(text = "$numero", baloes = listOf("$numero"))
    }

    /**
     * A procura do prato só acrescenta: o que a casa receberia sem ela, a casa recebe com ela. A mesma frase é respondida das duas formas, e o
     * recado e o chamado são sempre os da de sempre: a procura não anota nada por conta própria. Um ponto só e sem exceção: toda exceção por palavra
     * calou algum recado (30/12/2026).
     */
    private fun turno(antes: OrderConversationState, recebido: OrderInput, ctx: OrderTurnContext): OrderDecision {
        var buscou = false
        val com = turnoInteiro(antes, recebido, ctx.copy(aoBuscar = { buscou = true }))
        val loja = ctx.loja
        // Só quando a procura respondeu: ler duas vezes um texto enorme prenderia o robô.
        if (loja == null || com !is OrderDecision.Reply) return com
        if (!buscou) return semSilencio(antes, recebido, com, ctx, loja)
        val sem = semAProcura(antes, recebido, ctx.copy(semBusca = true), loja) ?: return com
        val chamou = sem.next.step == OrderStep.HANDOFF || sem.effects.any { it is OrderEffect.MarkAttention }
        val chamouTambem = com.next.step == OrderStep.HANDOFF || com.effects.any { it is OrderEffect.MarkAttention }
        if (chamou && !chamouTambem) return sem
        val recado = sem.next.pedido.observacao
        if (recado == antes.pedido.observacao && sem.aviso != TextosDaCasa.RECADO_CHEIO) return com
        val comRecado = com.next.copy(softErrorCount = sem.next.softErrorCount, pedido = com.next.pedido.copy(observacao = recado, observacaoTrazida = sem.next.pedido.observacaoTrazida, comoVeio = sem.next.pedido.comoVeio))
        if (chamouTambem) return com.copy(next = comRecado)
        val vai = sem.aviso ?: return sem
        val texto = com.reply as? OrderReply.Texto ?: return sem
        val corpo = when {
            TextosDaCasa.NAO_ANOTEI in texto.corpo -> texto.corpo.replace(TextosDaCasa.NAO_ANOTEI, vai)
            texto.corpo.startsWith(TextosDaCasa.QUE_BOM) -> texto.corpo.replaceFirst("\n\n", "\n$vai\n\n")
            texto.corpo.startsWith("Não achei") -> texto.corpo.replaceFirst("\n\n", "\n$vai\n\n")
            else -> "$vai\n\n${texto.corpo}"
        }
        val aviso = com.aviso?.replace(TextosDaCasa.NAO_ANOTEI, vai)?.let { if (vai in it) it else "$it\n$vai" } ?: vai
        return com.copy(next = comRecado, reply = texto.copy(corpo = corpo), aviso = aviso)
    }

    /**
     * Quem já chega escrevendo o pedido lê "ainda não anotei" nas boas-vindas: ali cabe uma linha, junto da pergunta do nome. O que ele pediu no
     * lugar do nome só vale enquanto o nome não vem.
     */
    private fun avisoCurtoNoNome(d: OrderDecision): OrderDecision {
        if (d !is OrderDecision.Reply) return d
        if (d.next.step != OrderStep.ASK_NAME) return if (d.next.frasesAntesDoNome.isEmpty()) d else d.copy(next = d.next.copy(frasesAntesDoNome = emptyList()))
        val texto = d.reply as? OrderReply.Texto ?: return d
        if (TextosDaCasa.NAO_ANOTEI !in texto.corpo) return d
        val longo = "${TextosDaCasa.NAO_ANOTEI}\n${TextosDaCasa.SE_FOR_ALERGIA}".takeIf { it in texto.corpo } ?: TextosDaCasa.NAO_ANOTEI
        val resto = texto.corpo.replace("$longo\n\n", "").replace(longo, "").trim()
        val curto = TextosDaCasa.NAO_ANOTEI_CURTO
        val corpo = if (resto.endsWith(TextosDaCasa.QUAL_NOME)) resto.removeSuffix(TextosDaCasa.QUAL_NOME) + "$curto ${TextosDaCasa.QUAL_NOME}" else "$curto\n$resto"
        return d.copy(reply = texto.copy(corpo = corpo), aviso = d.aviso?.replace(longo, curto))
    }

    /**
     * "Tive pancreatite, consegue mandar o bife sem óleo?" no menu só abria a lista: ele achava que tinha avisado.
     * Fala da comida, conta mais alguma coisa e nada foi anotado nem dito: ele lê que não foi, e como avisar a casa. "Manter sempre a mesma
     * quantidade" soa como repetir, e ouvir que não há pedido para repetir não diz que o resto ficou de fora. "Pizza grande" e "vi no insta, tem
     * marmita?" são curtas demais para contar algo: quem decide é o tamanho, e não uma lista de palavras.
     */
    private fun semSilencio(antes: OrderConversationState, recebido: OrderInput, com: OrderDecision.Reply, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        if (recebido.mediaKind != MediaKind.TEXT || (antes.step != OrderStep.START && antes.step != OrderStep.MAIN_MENU) || (com.aviso != null && com.aviso != TextosDaCasa.SEM_ULTIMO) || com.next.pedido.observacao != antes.pedido.observacao) return com
        val segue = com.next.step in ANTES_DA_LISTA || com.next.step == OrderStep.PEDIDO
        val palavras = recebido.text.split(ESPACOS_DO_TEXTO).count { p -> p.any(Char::isLetter) }
        if (palavras < (if (ehPergunta(recebido.text) || com.aviso != null) 7 else 4)) return com
        val texto = com.reply as? OrderReply.Texto ?: return com
        if (!segue || !loja.recebendo || !semOutroPedido(antes, ctx) || "mande *falar com a casa*" in texto.corpo || com.effects.any { it is OrderEffect.MarkAttention }) return com
        if (!contaAlemDoPrato(recebido.text, loja) || !(citaComida(normalizeCommand(recebido.text), loja) || citaPratoDaCasa(recebido.text, loja.casa.cardapio))) return com
        val aviso = TextosDaCasa.NAO_ANOTEI + "\n" + TextosDaCasa.SE_FOR_ALERGIA
        return com.copy(reply = texto.copy(corpo = "$aviso\n\n" + texto.corpo.replace(TextosDaCasa.NAO_ANOTEI + "\n\n", "")), aviso = aviso)
    }

    /**
     * No menu, a regra de sempre só abria a lista, e "me vê uma parmegiana, meu marido é renal crônico" não ia para ninguém. Com a lista aberta ela
     * anota esta mesma frase: vale o que ela diria ali. Só acrescenta recado, nunca tira.
     */
    private fun semAProcura(antes: OrderConversationState, recebido: OrderInput, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply? {
        val sem = turnoInteiro(antes, recebido, ctx) as? OrderDecision.Reply ?: return null
        if (antes.step == OrderStep.PEDIDO || sem.next.step != OrderStep.PEDIDO || sem.next.pedido.observacao != antes.pedido.observacao) return sem
        if (perguntaAlemDoPrato(recebido.text, loja) || !contaAlemDoPrato(naoTemAssim(recebido.text, loja.casa.cardapio)?.resto ?: recebido.text, loja)) return sem
        val naLista = turnoInteiro(sem.next, recebido, ctx) as? OrderDecision.Reply ?: return sem
        return naLista.takeIf { it.next.step == OrderStep.PEDIDO && it.next.pedido.observacao != antes.pedido.observacao } ?: sem
    }

    private fun turnoInteiro(antes: OrderConversationState, recebido: OrderInput, ctx: OrderTurnContext): OrderDecision {
        val semMarca = if (recebido.mediaKind != MediaKind.TEXT) recebido else recebido.copy(text = semMarcaNasPontas(recebido.text), baloes = recebido.baloes.map(::semMarcaNasPontas))
        val input = semCopia(antes, semMarca, ctx, requireNotNull(ctx.loja) { "conversa do restaurante sem a casa" }).let { i -> i.copy(text = zeroPorExtenso(i.text), baloes = i.baloes.map(::zeroPorExtenso)) }
        val loja = requireNotNull(ctx.loja) { "conversa do restaurante sem a casa" }
        if (antes.step == OrderStep.HANDOFF) return OrderDecision.Reply(antes, reply = null)
        if (input.mediaKind == MediaKind.DELETED || input.mediaKind == MediaKind.REACTION) return OrderDecision.Reply(antes, reply = null)

        // 2 horas parado: começa do zero, antes de qualquer comando. Casa aberta encerra o silêncio do aviso de casa fechada.
        val atual = if (ctx.timedOut) OrderConversationState(orderKey = novaChave()).comAvisoDe(antes) else antes.copy(balao = null)
        // Vale também para quem ainda fecha o pedido nos 15 minutos: se o robô voltou a falar com ele, o fim precisa ser dito.
        val aberta = if (atende(atual, loja)) atual.copy(closedNoticeUntil = null, closedNoticeOutboxId = null) else atual
        // A chave do pedido gravado nunca segue adiante: com ela, o próximo pedido seria tomado por repetição deste e se perderia.
        val aoChegar = if (aberta.step == OrderStep.COMPLETE) aberta.copy(orderKey = novaChave(), pedido = Pedido(temLocalizacao = aberta.pedido.temLocalizacao)) else aberta
        // A legenda é texto do cliente: a alergia escrita nela vale como a escrita na conversa.
        val lida = legendaDeSaude(input.text, input.mediaKind)
        if (lida != null) {
            val legenda = semMarcaDeFoto(input.text)
            val daLegenda = normalizeCommand(lida)
            // Alergia primeiro porque é ela que grava. Quem já passa mal lê do SAMU nos dois caminhos ([falaDeSaude]).
            val deAlergia = falaDeAlergia(daLegenda, loja.casa.cardapio)
            if (deAlergia || adoeceu(daLegenda, loja.casa.cardapio)) {
                val r = if (deAlergia) alergia(aoChegar, legenda, ctx, loja) else doente(aoChegar, legenda, loja)
                // Continua podendo ser o comprovante: quem confere o Pix precisa saber que chegou foto.
                return if (input.mediaKind in COMPROVANTES && pixDoComprovante(aoChegar, ctx) != null) r.somando(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT))) else r.comOPixDoOutro(legenda, ctx)
            }
            // A foto é da tela de erro do banco, e não um comprovante.
            if (input.mediaKind == MediaKind.IMAGE_WITH_CAPTION && chaveComErro(daLegenda) && outroPix(ctx)) return pessoa(aoChegar, recadoDoPix(ctx))
        }
        if (input.mediaKind != MediaKind.TEXT) return midia(aoChegar, input, ctx, loja)

        val lido = normalizeCommand(input.text)
        val votos = soVotos(lido)
        // "Feliz natal, cadê meu pedido?" vale pelo que vem depois do voto.
        val dito = if (votos) lido else semVotos(lido)
        val s = comAFraseDoComeco(aoChegar, input.text, dito, ctx, loja)
        val noMenu = s.step == OrderStep.MAIN_MENU
        val aberto = emAndamento(ctx).firstOrNull()
        // Primeiro a resposta ao "responda aqui para a casa devolver": o "sim" ou a chave dele, em qualquer tela e com outro pedido aberto.
        // Menos de quem está passando mal: o telefone que ele manda junto tem cara de chave, e o que ele precisa ler é o 192.
        val passaMal = !escreveOLugar(s) && adoeceu(dito, loja.casa.cardapio)
        if (!passaMal && convidado(s, ctx) && respondeAoConvite(s, dito, loja)) return avisaDoPixADevolver(s, ctx)
        // Com um Pix a devolver, "pode mandar o pix" é ele pedindo o dinheiro dele. Só quem diz "chave" quer a da casa.
        if (!passaMal && ctx.pixCancelado != null && pedeAChavePix(dito) && !dizChavePix(dito)) return avisaDoPixADevolver(s, ctx)
        if (outroPix(ctx)) {
            // Dentro da mensagem do pedido o celular não copia só a chave: aqui ela vai sozinha, e a conversa fica onde estava. Com outro pedido
            // por confirmar, quem responde é ele ([noPedido]): a chave na mão faria o cliente pagar um pedido que ninguém gravou.
            val chavePix = sanitizePixKeyForMessage(loja.pixChave)
            if (chavePix.isNotEmpty() && pedeAChavePix(dito) && (!faltaSoConfirmar(s) || loja.acabou(s.pedido)))
                return if (guardouNoPix(s)) chaveComOutroGuardado(s, ctx, loja) else OrderDecision.Reply(s, OrderReply.Texto(chavePix))
            if (chaveComErro(dito) && !falaDeAlergia(dito, loja.casa.cardapio)) return pessoa(s, recadoDoPix(ctx))
        }
        // "Obrigada!" depois do pedido não pede resposta: mandar o menu de novo só atrapalha.
        // O "sim" repetido da confirmação também não. Passado um minuto, "sim" responde a um recado da casa ("se já fez o Pix, responda
        // aqui para a casa devolver") e precisa chegar lá, mesmo com outro pedido aberto.
        val acabouDeConfirmar = ctx.cancelado == null && emAndamento(ctx).any { ctx.now - it.createdAt < SIM_REPETIDO_MS }
        val parado = s.step == OrderStep.START || noMenu || s.step == OrderStep.COMPLETE
        val cardapio = loja.casa.cardapio
        val pixADevolver = pixPorResponder(s, ctx)
        // "Aguardo" de quem não sabe do cancelamento: ele espera uma comida que não vem. Com Pix a devolver, a casa também lê, como abaixo.
        if (ctx.porContar.isNotEmpty() && pixADevolver == null && parado && s.pedido.montagem.carrinho.isEmpty() && soEspera(dito) && emAndamento(ctx).none { atrasado(it, loja) }) return menu(s, ctx, loja)
        if (cala(antes, s, input.text, dito, votos, acabouDeConfirmar, ctx, loja)) return OrderDecision.Reply(if (s.step == OrderStep.START) s else antes, reply = null)
        if (pixADevolver != null && (ehCortesia(dito, comSim = true) || DIZ_QUE_FEZ.matches(dito) || VOU_AGUARDAR.matches(dito))) return avisaDoPixADevolver(s, ctx)
        // "1" e logo "confirmar": é a mesma confirmação, e não um recado sobre o pedido.
        if (acabouDeConfirmar && antes.step == OrderStep.COMPLETE && dito.any { it.isLetter() } && confirmaOResumo(dito)) return OrderDecision.Reply(antes, reply = null)
        // "120" ou "nº 120" depois de confirmar completa o endereço, e não escolhe nada: a casa precisa ler antes de o entregador sair.
        if (parado && aberto != null && !(s.step == OrderStep.START && esquecido(ctx, loja)) && s.pedido.montagem.carrinho.isEmpty() && numeroQueNaoEOpcao(input.text, noMenu)) return recado(s, ctx)
        if (parado && s.pedido.montagem.carrinho.isEmpty() && pagouEAbreOutro(s, dito, ctx, loja)) return outroDepoisDePagar(antes, ctx)
        // Fora de uma pergunta, quem já pediu e escreve com palavras está falando do pedido dele.
        if (s.step == OrderStep.COMPLETE || noMenu || s.step == OrderStep.START) sobreOPedido(s, dito, aberto, ctx, loja, input.text)?.let { return it }
        gentileza(s, input.text, dito, ctx, loja)?.let { return it }
        return when {
            isApagarCommand(dito) || (noMenu && dito == "5") -> s.vai(OrderStep.LGPD_CONFIRM).diz(TextosDaCasa.APAGAR, segura = true)
            !soAzia(s, dito, cardapio) && falaDeAlergia(dito, cardapio) -> alergia(s, input.text, ctx, loja).comOPixDoOutro(input.text, ctx)
            // Na observação o recado também fica no pedido, e quem cuida é [noPedido]. No endereço, "tô na UPA 24h" é o lugar da entrega.
            !soAzia(s, dito, cardapio) && adoeceu(if (escreveOLugar(s)) "entregar $dito" else dito, cardapio) -> if (naObservacao(s)) noPedido(s, input, ctx, loja) else doente(s, input.text, loja).comOPixDoOutro(input.text, ctx)
            // Em qualquer passo e com qualquer pedido: quem já fez outro pedido depois do cancelado continua tendo o Pix a receber.
            // "Ele não trouxe troco ontem, manda troco pra 50": a casa é chamada, e ele sabe que o "pra 50" não ficou no pedido.
            // Na observação, o "sem cebola" que veio junto não ficou no pedido, e ele precisa saber.
            cobraDinheiro(dito) -> if (naObservacao(s) && !TROCO_PRA_QUANTO.containsMatchIn(dito)) pessoaSemAnotar(s, input.text) else pessoa(s, listOfNotNull(TROCO_NAO_ANOTADO.takeIf { s.pedido.montagem.carrinho.isNotEmpty() && TROCO_PRA_QUANTO.containsMatchIn(dito) }, TextosDaCasa.PESSOA).joinToString("\n\n"))
            // Bicho, cabelo, comida estragada: não depende de haver pedido no robô.
            !escreveLivre(s, dito) && comidaFezMal(dito, cardapio) -> pessoa(s, TextosDaCasa.PESSOA)
            isStatusRequest(dito, noMenu) -> meuPedido(s, ctx, loja)
            isHumanRequest(dito, noMenu) || pedeCasa(dito) -> pessoa(s, TextosDaCasa.PESSOA)
            querGente(s, input.text, dito, loja) && !soEstaoAiNoComeco(s, dito, ctx, loja) -> chamaGente(s, input.text, ctx, loja)
            // Vaga, nota fiscal, fornecedor: já na primeira mensagem e com a casa fechada, porque quem escreve isso não quer cardápio.
            s.step != OrderStep.PEDIDO && s.step != OrderStep.LGPD_CONFIRM && assuntoDaCasa(dito, loja) -> pessoa(s, TextosDaCasa.PESSOA)
            isMenuCommand(dito) -> menu(s.copy(pedido = s.pedido.deVoltaAoMenu()), ctx, loja)
            // O pedido que ele quer cancelar é o que já está com a casa: o que está montando espera por ele.
            s.step == OrderStep.PEDIDO && aberto != null && cancelaOFeito(dito) -> pessoa(s, TextosDaCasa.pediuParaCancelar(qualCancela(dito, emAndamento(ctx)), montando = s.pedido.montagem.carrinho.isNotEmpty()))
            ((s.step == OrderStep.PEDIDO && cancelaEContaMais(dito)) || ((s.step == OrderStep.PEDIDO || noMenu) && naoQuerEJaPagou(dito))) -> (if (naObservacao(s)) pessoaSemAnotar(s, input.text) else pessoa(s, TextosDaCasa.PESSOA)).comOPixDoOutro(input.text, ctx)
            // Antes de confirmar nada foi enviado: desistir só esvazia o carrinho. A alergia dita fica para o próximo pedido.
            // No menu também: ele acabou de ler que os itens estão guardados. Com pedido na casa, "cancelar" é sobre aquele.
            (s.step == OrderStep.PEDIDO || (s.step == OrderStep.MAIN_MENU && aberto == null && s.pedido.montagem.carrinho.isNotEmpty())) && desiste(dito) -> menu(s.copy(pedido = s.pedido.soComAAlergia()), ctx, loja, listOf(TextosDaCasa.esvaziei(aberto?.orderNumber)))
            s.step == OrderStep.LGPD_CONFIRM -> pagouOOutro(s, dito, ctx, loja) ?: apagar(s, dito, ctx, loja)
            s.step == OrderStep.ASK_NAME -> pagouOOutro(s, dito, ctx, loja) ?: nome(s, input.text, ctx, loja)
            s.step == OrderStep.PEDIDO -> noPedido(s, input, ctx, loja)
            s.step == OrderStep.MAIN_MENU -> noMenu(s, input.text, dito, ctx, loja)
            soPodeSerAResposta(s, input.text, dito, ctx, loja) -> avisaDoPixADevolver(s, ctx)
            // Quem já chega escrevendo o pedido vai direto à lista, sabendo que nada foi anotado.
            ctx.customer.nameConfirmed && naoAnotado(s, input.text, dito, ctx, loja) != null -> noMenu(s, input.text, dito, ctx, loja, ola = TextosDaCasa.ola(ctx.customer.name))
            ctx.customer.nameConfirmed && atende(s, loja) -> duvida(s, input.text, dito, loja)?.let { menu(s, ctx, loja, listOf(it)).contandoDuvida(s) } ?: inicio(s, ctx, loja)
            ctx.customer.nameConfirmed -> duvida(s, input.text, dito, loja)?.let { duvidaFechada(s, it, ctx, loja) } ?: inicio(s, ctx, loja)
            else -> naoAnotado(s, input.text, dito, ctx, loja).let { aviso ->
                duvida(s, input.text, dito, loja)?.let { duvidaSemNome(s, listOfNotNull(it, aviso).joinToString("\n"), ctx, loja, boasVindas = true) }
                    ?: horaSemNome(s, input.text, dito, ctx, loja, boasVindas = true) ?: pergunta(comOPedidoDaChegada(s, input.text, dito, ctx, loja), ctx, aviso)
            }
        }
    }

    /**
     * "Opa", "e aí", "tem alguém aí?", "tchau": responde e mostra a pergunta de agora de novo. Não vira busca, nome, endereço nem erro, e nada
     * muda no pedido. Prato com esse nome ganha. Tem o teto das dúvidas, para outro robô educado não virar laço.
     */
    private fun gentileza(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply? {
        val tipo = conversaCurta(escrito) ?: return null
        if ((s.softErrorCount >= MAX_DUVIDAS && tipo != ConversaCurta.PRESENCA) || (ondeSeEscolhePrato(s) && soNomeDoCardapio(dito, loja))) return null
        if (s.step != OrderStep.ASK_NAME && s.step != OrderStep.MAIN_MENU && s.step != OrderStep.PEDIDO) return null
        // O menu já abre com "Olá, Ana!", conta o cancelamento e lê os balões juntos: quem cuida é [noMenu].
        if (tipo != ConversaCurta.PRESENCA && s.step == OrderStep.MAIN_MENU) return null
        if (s.step == OrderStep.MAIN_MENU && !atende(s, loja)) return null
        // Quem chama de novo não quer o robô: aí é gente que responde. A chamada conta por duas no teto, para "opa" e "tá aí?" ainda serem
        // respondidos e o segundo "tá aí?" não. Com um pedido na casa, o primeiro pode ser sobre ele, e segue o caminho de sempre.
        if (tipo == ConversaCurta.PRESENCA && s.softErrorCount >= 2) return if (querGente(s, escrito, dito, loja)) null else pessoa(s, TextosDaCasa.PESSOA)
        if (tipo == ConversaCurta.PRESENCA && emAndamento(ctx).isNotEmpty() && (s.step == OrderStep.MAIN_MENU || querGente(s, escrito, dito, loja))) return null
        if (tipo == ConversaCurta.OBRIGADO && s.step != OrderStep.ASK_NAME && soAgradece(dito)) return null
        val oi = when (tipo) {
            ConversaCurta.CUMPRIMENTO -> "Oi! 👋"
            ConversaCurta.PRESENCA -> "Oi! 👋 Estou aqui, sou o atendimento automático. Para falar com uma pessoa, mande *falar com a casa*."
            ConversaCurta.OBRIGADO -> "Por nada! 😊"
            ConversaCurta.TCHAU -> "Até mais! 👋"
        }
        val respondeu = when (s.step) {
            OrderStep.ASK_NAME -> s.diz("$oi\n\n${TextosDaCasa.QUAL_NOME}").contandoDuvida(s)
            OrderStep.MAIN_MENU -> menu(s, ctx, loja, listOf(oi)).contandoDuvida(s)
            // Tela que não saiu e casa que fechou têm resposta própria.
            OrderStep.PEDIDO -> if (ctx.screenUndelivered || loja.acabou(s.pedido)) null else {
                val tela = reexibir(s.pedido, ctx.habitual, loja)
                val falta = faltaNoResumo(tela, ctx, lembra = tipo != ConversaCurta.CUMPRIMENTO)
                aplicar(s, tela.avisando(listOfNotNull(oi, falta).joinToString("\n")), ctx, loja).contandoDuvida(s)
            }
            else -> null
        }
        return if (tipo == ConversaCurta.PRESENCA) respondeu?.let { it.contandoDuvida(it.next) } else respondeu
    }

    /** No resumo, o que ainda falta: a mudança que ele pediu e não fez (sem isto o "ok" seguinte fecharia com o endereço velho) ou só confirmar. */
    private fun faltaNoResumo(tela: Andamento, ctx: OrderTurnContext, lembra: Boolean): String? {
        if (tela !is Andamento.Falar || tela.pedido.parte != Parte.RESUMO) return null
        return if (ctx.mudancaPorFazer) TextosDaCasa.nadaMudou(tela.pedido.mostrados.mapIndexedNotNull { i, t -> (i + 1).takeIf { t == "itens" || t.startsWith("mudar") } }) else FALTA_CONFIRMAR.takeIf { lembra }
    }

    /** Sem nada aberto, no começo ou em "pedido confirmado", ele responde ao recado do cancelamento que acabou de ler. */
    private fun respondeAoRecado(s: OrderConversationState, ctx: OrderTurnContext): Boolean =
        (s.step == OrderStep.START || s.step == OrderStep.COMPLETE) && emAndamento(ctx).isEmpty() && ctx.cancelado?.let { canceladoHaPouco(it, ctx.now) } == true

    /** O Pix de cujo recado ele pode estar falando: não há outro pedido, ou o recado veio depois de todos os que há. */
    private fun pixPorResponder(s: OrderConversationState, ctx: OrderTurnContext): Order? = ctx.pixCancelado?.takeIf { pix ->
        val abertos = emAndamento(ctx)
        canceladoHaPouco(pix, ctx.now) && (respondeAoRecado(s, ctx) || (s.step == OrderStep.START || s.step == OrderStep.COMPLETE) &&
            abertos.isNotEmpty() && abertos.all { (pix.cancelledAt ?: 0L) > it.createdAt })
    }

    /** A mensagem não pede resposta, e mandar o menu de novo só atrapalharia. */
    private fun cala(antes: OrderConversationState, s: OrderConversationState, escrito: String, dito: String, votos: Boolean, acabouDeConfirmar: Boolean, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean {
        val aberto = emAndamento(ctx).firstOrNull()
        val parado = s.step == OrderStep.START || s.step == OrderStep.MAIN_MENU || s.step == OrderStep.COMPLETE
        val semCarrinho = s.pedido.montagem.carrinho.isEmpty()
        val cortesia = votos || (ehCortesia(dito, comSim = acabouDeConfirmar) && !soEmojiDeQueixa(dito))
        // Pronto para retirar, "obrigado, já tô aqui" é de quem está no balcão.
        val elogio = agradeceOuElogia(escrito, dito, loja.casa.cardapio) && !(prontoParaRetirar(ctx) != null && juntasDizemAlgo(dito))
        val festa = '?' !in escrito && FESTA.matches(dito)
        // "Já peguei" de quem ia buscar a casa precisa saber. Na entrega, é só a notícia de que chegou.
        fun jaEstaComigo(pedidos: List<Order>) = JA_ESTA_COMIGO.matches(dito) && pedidos.all { it.recebimento == Recebimento.ENTREGA }
        return when {
            // "Estou aguardando" no prazo é cortesia. Passada a hora prometida, é cobrança: calar deixaria o cliente esperando sozinho.
            ((AGUARDA.containsMatchIn(dito) || SO_NADA.containsMatchIn(dito)) && emAndamento(ctx).any { atrasado(it, loja) }) || cobraComUmaPalavra(s, dito, ctx, loja) -> false
            // O recado do Pix pede "responda aqui para a casa devolver": fora o obrigado, qualquer "ok, aguardo" pode ser de quem pagou.
            pixPorResponder(s, ctx) != null -> votos || soObrigado(dito)
            respondeAoRecado(s, ctx) && soObrigado(dito) -> true
            // Depois da entrega (até 4 horas) e sem montar outro pedido: agradecimento e elogio curto não trazem o menu de volta. A lista aqui é
            // mais curta que a da cortesia: a casa pode ter marcado "Entregue" por engano, e "estou aguardando" ou "👎" precisam de resposta.
            parado && entregueSemOutro(s, ctx) != null -> votos || elogio || festa || jaEstaComigo(listOfNotNull(entregueSemOutro(s, ctx)))
            // "Vou aguardar" depois de "foi cancelado" é de quem não entendeu: esse a casa lê.
            respondeAoRecado(s, ctx) -> cortesia
            // Com o entregador na rua, o elogio de quem acabou de receber também não pede resposta.
            parado && semCarrinho && aberto?.status == OrderStatus.OUT_FOR_DELIVERY && elogio -> true
            parado && semCarrinho && aberto != null && emAndamento(ctx).all { it.status == OrderStatus.OUT_FOR_DELIVERY } && jaEstaComigo(emAndamento(ctx)) -> true
            else -> (cortesia || festa || VOU_AGUARDAR.matches(dito) || (NADA_MAIS.matches(dito) && semCarrinho)) && (antes.step == OrderStep.COMPLETE || (parado && aberto != null))
        }
    }

    private fun pagouEAbreOutro(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean =
        ctx.pixCancelado == null && emAndamento(ctx).isNotEmpty() && !cobraDinheiro(dito) && !PROBLEMA.containsMatchIn(dito) &&
            !falaDeAlergia(dito, loja.casa.cardapio) && pagouEQuerOutro(dito, loja, naTelaDoPedido = s.step == OrderStep.COMPLETE)

    /** "Já paguei, quero fazer outro pedido": a casa confere o Pix sem que a conversa emudeça, e a compra abre como se ele só tivesse pedido. */
    private fun outroDepoisDePagar(antes: OrderConversationState, ctx: OrderTurnContext): OrderDecision {
        val compra = "quero fazer outro pedido"
        return if (!outroPix(ctx)) turno(antes, OrderInput(compra), ctx) else abreAvisando(antes, compra, ctx, TextosDaCasa.CASA_CONFERE_O_PIX, AttentionReason.PIX_RECEIPT)
    }

    /** Responde à [compra] como se ele só tivesse dito isso, com [avisei] na frente, e avisa a casa. A conversa não para. */
    private fun abreAvisando(s: OrderConversationState, compra: String, ctx: OrderTurnContext, avisei: String, motivo: AttentionReason): OrderDecision.Reply {
        val r = turno(s, OrderInput(compra), ctx) as OrderDecision.Reply
        val fala = r.reply as OrderReply.Texto?
        val comAviso = listOfNotNull(avisei, fala?.corpo).joinToString("\n\n")
        return r.copy(reply = fala?.copy(corpo = comAviso) ?: OrderReply.Texto(comAviso), mesmaTela = false, aviso = listOfNotNull(avisei, r.aviso).joinToString("\n"))
            .somando(listOf(OrderEffect.MarkAttention(motivo)))
    }

    /** O que veio junto da compra a casa não precisa ler: cortesia, voto, elogio, ou pergunta que o cadastro responde. */
    private fun semRecado(outro: OutroPedido, loja: LojaNoTurno): Boolean = outro.sobrou.all { CORTESIA.matches(it) || RISADA.matches(it) || SO_AGRADECE.matches(it) } ||
        respondidaPorInteiro(outro.recado, loja) || soVotos(outro.recado) || agradeceOuElogia(outro.recado, outro.recado, loja.casa.cardapio) || pedeOCardapio(outro.recado)

    /** Na observação, o que ele escreve já vai para a casa. No endereço, com número, "tem bicho solto no quintal" é a rua dele. */
    private fun escreveLivre(s: OrderConversationState, dito: String): Boolean = naObservacao(s) || (escreveOLugar(s) && dito.any { it.isDigit() })
    /** Na observação, "tira a cebola que me dá azia" vai para o papel e o pedido segue. Com alergia ou bicho na frase, a casa é chamada. */
    private fun soAzia(s: OrderConversationState, dito: String, cardapio: CardapioDaCasa): Boolean =
        naObservacao(s) && tiraPorAzia(dito) && !ALERGIA_DITA.containsMatchIn(dito) && !falaDeRestricao(dito, cardapio) && !comidaFezMal(dito, cardapio)
    private fun naObservacao(s: OrderConversationState) = s.step == OrderStep.PEDIDO && s.pedido.parte == Parte.OBSERVACAO
    private fun escreveOLugar(s: OrderConversationState) = s.step == OrderStep.PEDIDO && (s.pedido.parte == Parte.ENDERECO || s.pedido.parte == Parte.BAIRRO)

    /**
     * O aviso para quem escreveu o pedido numa frase. Com pedido na casa a frase pode ser recado sobre ele, e casa fechada tem o aviso dela.
     * Entregue há pouco, "marmita sem salada" pode ser queixa: fora da lista, só com verbo de pedir.
     */
    private fun naoAnotado(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): String? = TextosDaCasa.NAO_ANOTEI.takeIf {
        emAndamento(ctx).isEmpty() && (s.step == OrderStep.PEDIDO || entregueSemOutro(s, ctx) == null || PEDE_ALGO.containsMatchIn(dito)) && atende(s, loja) &&
            ((escreveOPedido(dito, loja) && menuEmPalavras(dito, loja) == EmPalavras.PEDIR) || colouALista(escrito, loja))
    }

    /**
     * Pedido escrito numa frase antes de haver item no carrinho: a conversa conta como começada assim. Se ela pede algo especial ("sem
     * cebola"), a primeira fica guardada para o resumo lembrar a quem a escreveu. Nunca vai para a casa.
     */
    private fun comAFraseDoComeco(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderConversationState {
        if (s.pedido.montagem.carrinho.isNotEmpty() || naoAnotado(s, escrito, dito, ctx, loja) == null) return s
        val contada = s.copy(naConta = true, comecouComFrase = true)
        if (s.pedido.fraseDoComeco.isNotEmpty()) return contada
        val frase = fraseLimpa(escrito)
        return if (pedidosEspeciais(frase).isEmpty()) contada else contada.copy(pedido = s.pedido.copy(fraseDoComeco = frase))
    }

    /** Resposta pronta não conta como erro, mas tem teto e só vale para mensagem curta: outro robô falando de "horário" e "entrega" não puxa resposta nem vira laço. */
    private fun duvida(s: OrderConversationState, original: String, dito: String, loja: LojaNoTurno, soCurta: Boolean = true): String? {
        if (s.softErrorCount >= MAX_DUVIDAS) return null
        // [soCurta] = false no meio do pedido: ali, pergunta não reconhecida viraria a rua ou a observação.
        val linhas = original.lines().filter { it.isNotBlank() }
        if (soCurta && (original.trim().length > MAX_DUVIDA_CARACTERES || linhas.size > MAX_DUVIDA_LINHAS)) return null
        // Quem abre a conversa já pedindo ("quero 2 marmitas, rua tal, pix") não perguntou nada: recebe o começo de sempre.
        // No bairro e no endereço, pergunta só de desconto fica com o fechamento, que diz como falar com a casa.
        val escolhendoOnde = s.step == OrderStep.PEDIDO && (s.pedido.parte == Parte.BAIRRO || s.pedido.parte == Parte.ENDERECO)
        val pronta = if (s.step == OrderStep.START && pedidoEmFrase(dito, loja)) TextosDaCasa.PROMOCAO.takeIf { falaDePromocao(dito, loja) }
            else respostaDaCasa(dito, loja, s.pedido.recebimento)?.takeUnless { escolhendoOnde && it == TextosDaCasa.PROMOCAO }
        return listOfNotNull(pronta, TextosDaCasa.PAGAR_DEPOIS.takeIf { falaDePagarDepois(dito) && it !in pronta.orEmpty() }, TextosDaCasa.OUTRA_HORA.takeIf { falaDeOutraHora(dito, loja) }).ifEmpty { null }?.joinToString("\n")
    }
    private fun OrderDecision.Reply.contandoDuvida(s: OrderConversationState) = copy(next = next.copy(softErrorCount = s.softErrorCount + 1, invalidCount = s.invalidCount))

    /**
     * Reclamação ou cancelamento é com a casa; "cadê?" recebe a situação. Qualquer outro recado logo depois de confirmar ("esqueci: sem
     * cebola") também: o robô não muda pedido gravado, e responder com o menu faria o cliente achar que mudou. Pedido que a casa cancelou
     * ainda é assunto: o recado do cancelamento manda responder aqui para receber o Pix de volta. Entregue há pouco também: a casa pode ter
     * tocado em "Entregue" sem a comida chegar, ou ter chegado coisa errada.
     */
    private fun sobreOPedido(s: OrderConversationState, dito: String, aberto: Order?, ctx: OrderTurnContext, loja: LojaNoTurno, escrito: String = dito): OrderDecision.Reply? {
        val entregue = entregueSemOutro(s, ctx)
        val pronto = prontoParaRetirar(ctx)
        val paraBuscar = emAndamento(ctx).firstOrNull { it.recebimento == Recebimento.RETIRADA }
        val passou = emAndamento(ctx).any { atrasado(it, loja) }
        val semCarrinho = s.pedido.montagem.carrinho.isEmpty()
        val noPix = outroPix(ctx)
        val falaDePagar = falaEmPagar(dito) || dizQuePagou(dito)
        val falaDoPix = noPix && falaEmPagar(dito)
        // As regras de cobrança e de compra falam de marmita: aqui o pastel, a esfirra e o açaí da casa viram uma. O resto lê como ele escreveu.
        val prato = comoMarmita(dito, loja)
        val outro = if (aberto != null && semCarrinho) outroPedidoComRecado(dito, loja, naTelaDoPedido = s.step == OrderStep.COMPLETE) else null
        return when {
            aberto == null && entregue == null && ctx.ultimo == null && ctx.cancelado == null && ctx.pixCancelado == null -> null
            // Saúde vem antes de cancelamento e de dinheiro.
            !falaDeAlergia(dito, loja.casa.cardapio) && adoeceu(dito, loja.casa.cardapio) -> doente(s, escrito, loja).comOPixDoOutro(escrito, ctx)
            // Dinheiro a receber de volta é sempre com a casa, mesmo dito como pergunta ("qual o prazo pra cair meu pix?") e mesmo com pedido novo.
            // Com outro Pix em andamento, "já paguei" pode ser de qualquer um dos dois: o robô não diz de qual é.
            ctx.pixCancelado != null && (PIX_DE_VOLTA.containsMatchIn(dito) || PAGOU.containsMatchIn(dito) || dizQuePagou(dito) || dinheiroQueSaiu(dito, loja)) ->
                avisaDoPixADevolver(s, ctx)
            // Antes do "Meu pedido": "cadê meu pedido?" de um entregue não é consulta, é quem não recebeu.
            entregue != null && (naoChegou(prato) || aindaEspera(prato) || perguntaChegadaDoEntregue(prato, dito) || (ESPERA_O_PRATO.containsMatchIn(prato) && !FALA_DE_COMPRA.containsMatchIn(dito))) && !cobraDinheiro(dito) && !falaDeAlergia(dito, loja.casa.cardapio) -> pessoa(s, TextosDaCasa.entregueNaoChegou(entregue.orderNumber))
            isApagarCommand(dito) || falaDeAlergia(dito, loja.casa.cardapio) || isStatusRequest(dito, false) || isHumanRequest(dito, false) || pedeCasa(dito) || isMenuCommand(dito) -> null
            aberto != null && pedeCancelar(s, prato) -> pessoa(s, TextosDaCasa.pediuParaCancelar(emAndamento(ctx).singleOrNull()?.orderNumber, montando = s.pedido.montagem.carrinho.isNotEmpty()))
            // "Passei o endereço errado" com pedido aberto segue como recado do pedido, se a regra de mudança (abaixo) for pegá-lo; reclamação do que chegou ("veio errado") continua PESSOA.
            (PROBLEMA.containsMatchIn(dito) && !(aberto != null && !JA_CHEGOU.containsMatchIn(dito) && ENDERECO_ERRADO.containsMatchIn(dito) && mudaOPedidoFeito(dito, loja))) ||
                cobraDinheiro(dito) || (aberto != null && CANCELAR.containsMatchIn(dito)) -> pessoa(s, TextosDaCasa.PESSOA)
            // Queixa do que chegou vence o nome do prato: "tinha um cabelo na marmita" não é outra marmita.
            (entregue != null || aberto != null) && queixaDoQueChegou(dito, loja.casa.cardapio) -> pessoa(s, TextosDaCasa.PESSOA)
            // "Murcho", "fria" e mais nada: com a comida já entregue, é dela.
            entregue != null && SO_O_DEFEITO.matches(dito) -> pessoa(s, TextosDaCasa.PESSOA)
            entregue != null && corrigeOPrato(dito, loja) -> pessoa(s, TextosDaCasa.PESSOA)
            // "O entregador foi grosso" tem "entreg", mas não pergunta taxa.
            entregue != null && (queixaDoEntregador(dito) || naoQuerEJaPagou(dito)) -> pessoa(s, TextosDaCasa.PESSOA)
            // Ele ainda espera a comida: saber que foi cancelado vale mais do que "não entendi", a taxa ou o cardápio.
            aberto == null && ctx.cancelado != null && canceladoHaPouco(ctx.cancelado, ctx.now) && soPerguntaDoCancelado(dito) -> meuPedido(s, ctx, loja)
            aberto == null && ctx.cancelado != null && respondeAoCancelamento(s, dito, ctx.cancelado, ctx.now, loja) -> pessoa(s, TextosDaCasa.recado(ctx.cancelado.orderNumber))
            aberto == null -> when {
                entregue == null -> null
                ERA_OUTRA_CONTA.matches(dito) -> pessoa(s, TextosDaCasa.PESSOA)
                !recadoDepoisDaEntrega(dito, loja) -> null
                // Quem já recebeu a comida e conta algo é da casa, reconheça o robô ou não do que ele fala.
                !temMotivoProprio(s, dito, ctx, loja) && soParaABandeja(escrito, dito, ctx, loja) && (soElogia(dito) || dito.split(CADA_FRASE).none { contaOQueHouve(comoMarmita(it, loja)) }) -> naBandeja(s)
                else -> pessoa(s, TextosDaCasa.PESSOA)
            }
            // Num pedido no Pix, quem confere o dinheiro é a casa. O robô diz a situação do pedido, e nunca que o pagamento caiu.
            // Só isso, e no prazo, a conversa segue, como na foto do comprovante. Repetir sem fim é com uma pessoa.
            noPix && !passou && soDizQuePagou(dito) && s.softErrorCount < MAX_DUVIDAS -> situacaoEPix(s, ctx, loja)
            noPix && dizQuePagou(dito) && !naoQuerComMaisCoisa(dito) -> situacaoEAviso(s, ctx, loja, doPix = true)
            // "É apto 32, quero fazer outro pedido": a casa lê o recado, e a compra abre. Saúde, queixa e cobrança já pararam a conversa acima.
            outro != null && !semRecado(outro, loja) -> abreAvisando(s, outro.compra, ctx, TextosDaCasa.avisei(emAndamento(ctx).singleOrNull()?.orderNumber), AttentionReason.HUMAN)
            // Antes de "vai demorar?": responder a situação e engolir "troca o endereço" faria a entrega ir para a rua errada.
            mudaOPedidoFeito(dito, loja) -> if (semCarrinho && SITUACAO.containsMatchIn(prato)) situacaoEAviso(s, ctx, loja, falaDePagar) else recado(s, ctx)
            semCarrinho && contestaOValor(dito) -> recado(s, ctx)
            // "E minha marmita?" sozinho pergunta do pedido: segue até a situação, abaixo.
            !soPerguntaDoPedido(prato) && corrigeOPrato(dito, loja) -> recado(s, ctx)
            (if (semCarrinho) outro != null || pedeOutroPedido(dito, loja, naTelaDoPedido = s.step == OrderStep.COMPLETE) || pedeOCardapio(dito) else PEDIR.containsMatchIn(dito)) -> null
            // Com o motivo junto ("pq ta demorando") ou dizendo o prato ("a pizza calabresa"): a frase curta já chamou a casa acima.
            semCarrinho && naoQuerComMaisCoisa(dito) -> recado(s, ctx)
            // Nenhum pedido aberto é do jeito que ele falou: a casa precisa saber antes de o entregador sair, ou de ele esperar em casa.
            jeitoFalado(s, dito, loja).any { jeito -> emAndamento(ctx).none { it.recebimento == jeito } } -> recado(s, ctx)
            jeitoFalado(s, dito, loja) == setOf(Recebimento.RETIRADA) && soVaiBuscar(dito) -> meuPedido(s, ctx, loja)
            // "Que horas vocês fecham?" pergunta da casa, e não do pedido, se nada mais na frase perguntar dele.
            HORA_DA_CASA.containsMatchIn(dito) && !perguntaDoPedido(HORA_DA_CASA.replace(prato, " ")) && (!semCarrinho || soSobreACasa(dito, loja)) -> when {
                passou && !FALA_DE_COMPRA.containsMatchIn(dito) -> horarioComAtraso(s, dito, ctx, loja)
                // Fechada sem horário hoje não tem resposta pronta: o aviso diz quando abre, mesmo que já tenha saído há pouco.
                !atende(s, loja) && respostaDaCasa(dito, loja) == null -> fechada(s.copy(closedNoticeUntil = null), ctx, loja)
                else -> null
            }
            // Vai buscar e pergunta do entregador: está esperando em casa.
            paraBuscar != null && emAndamento(ctx).all { it.recebimento == Recebimento.RETIRADA } && soPerguntaDoPedido(prato) && ESPERA_EM_CASA.containsMatchIn(dito) ->
                pessoa(s, TextosDaCasa.atrasado(situacao(paraBuscar, loja)))
            // O robô diz que está pronto e ele continua esperando, ou "tô aqui esperando": pode estar no balcão.
            soPerguntaDoPedido(prato) && AINDA_SEM_NADA.containsMatchIn(dito) && (pronto != null || (paraBuscar != null && AQUI.containsMatchIn(dito))) ->
                pessoa(s, TextosDaCasa.atrasado(situacao(pronto ?: requireNotNull(paraBuscar), loja)))
            // "Vou fazer o pix agora": o que falta a ele é a chave e o valor. Com um Pix a devolver, a frase pode ser daquele dinheiro.
            semCarrinho && (perguntaOValor(dito) || (noPix && ctx.pixCancelado == null && VAI_FAZER_O_PIX.matches(dito))) -> valorDoPedido(s, dito, ctx, loja)
            // Antes do cadastro: a lista de bairros não responde quando a comida dele chega.
            semCarrinho && QUANDO_ENTREGA.matches(prato) -> meuPedido(s, ctx, loja)
            // "Já saiu? é apto 32": a situação responde a primeira parte, e a outra só a casa pode ler.
            SITUACAO.containsMatchIn(prato) || soPerguntaDoPedido(prato) -> if (falaDoPix || (semCarrinho && trazOutroAssunto(prato))) situacaoEAviso(s, ctx, loja, falaDePagar) else meuPedido(s, ctx, loja, falaDePagar)
            // "E a entrega?", "vão entregar hoje?", "pedido 12?": a mensagem inteira pergunta do pedido, no prazo ou não.
            (passou && cobraNoAtraso(dito, prato, loja)) || (semCarrinho && COBRA_CURTA.matches(dito)) -> meuPedido(s, ctx, loja)
            cobraComUmaPalavra(s, dito, ctx, loja) -> meuPedido(s, ctx, loja)
            // "Já posso ir?" é de quem vai buscar: com o pedido de entrega, ele se enganou no jeito, e a casa precisa saber.
            semCarrinho && JA_POSSO_IR.matches(dito) -> if (paraBuscar != null) meuPedido(s, ctx, loja) else recado(s, ctx)
            // Com outro pedido começado, a frase pode ser dele. E o pedido que a casa esqueceu de marcar "Entregue" não pode calar quem volta à
            // noite para comprar. Nos dois casos, só o que é claramente recado.
            !semCarrinho || (s.step != OrderStep.COMPLETE && esquecido(ctx, loja)) -> when {
                // No começo ninguém mais pergunta: a conversa mostraria o menu por cima da resposta dele.
                s.step == OrderStep.START && !eOutraCoisa(s, escrito, dito, ctx, loja) && soPodeSerAResposta(s, escrito, dito, ctx, loja) -> avisaDoPixADevolver(s, ctx)
                recadoClaro(s, dito, aberto, loja) -> recado(s, ctx)
                else -> null
            }
            // Daqui em diante o robô não respondeu: ou é claramente outra coisa, ou a casa lê.
            // "Estão abertos?" com a casa fechada: quem responde é o aviso, mesmo que já tenha saído há pouco.
            eOutraCoisa(s, escrito, dito, ctx, loja) ->
                if (!atende(s, loja) && perguntaDeHorario(dito, loja) && respostaDaCasa(dito, loja) == null) fechada(s.copy(closedNoticeUntil = null), ctx, loja) else null
            podeSerAResposta(s, dito, ctx, loja) -> avisaDoPixADevolver(s, ctx)
            // A bandeja é a última parada: só o que agrada sem marca de recado fica sem som; o resto toca.
            passou || temMotivoProprio(s, dito, ctx, loja) -> recado(s, ctx)
            soParaABandeja(escrito, dito, ctx, loja) -> naBandeja(s)
            else -> recado(s, ctx)
        }
    }

    /**
     * Uma das leituras que já existem manda isto à casa por um motivo dela: pede socorro ou uma pessoa, se queixa, fala do dinheiro ou de um
     * alimento, corrige a quantidade, diz onde ou quando, ou responde. "Sim" sem pergunta do robô responde a quem perguntou: a casa. Com um pedido
     * cancelado há pouco ou um Pix a devolver, tudo pode ser disso.
     */
    private fun temMotivoProprio(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean =
        ctx.pixCancelado != null || ctx.cancelado?.let { canceladoHaPouco(it, ctx.now) } == true || DIZ_QUE_FEZ.matches(dito) ||
            pedeGente(dito) || queixaOuPagamento(comoMarmita(dito, loja)) || DEFEITO.containsMatchIn(dito) || citaAlimento(dito) ||
            juntasDizemAlgo(dito) || corrigeAQuantidade(s, dito) || dito.split(CADA_FRASE).any { corrigeAQuantidade(s, it.trim()) }

    /** "Só uma", "é essa", "é pro moço": a frase inteira é do pedido feito. */
    private fun corrigeAQuantidade(s: OrderConversationState, dito: String): Boolean {
        val semSaudar = COMECA_SAUDANDO.replace(dito, ""); val semOi = VOCATIVO.replace(semSaudar, " ").trim()
        return SO_A_QUANTIDADE.matches(semOi) || (s.step == OrderStep.COMPLETE && UMA.matches(semOi)) || E_PARA_ALGUEM.matches(semSaudar)
    }

    /**
     * O robô não reconheceu nada na mensagem. Só vai para a bandeja sem som o que agrada sem marca de recado ([soAgrada]); o resto toca. Quem leu
     * isso há pouco e escreve de novo está insistindo, e aí toca. Com o pedido atrasado, quem chama nem pergunta aqui.
     */
    private fun soParaABandeja(escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean =
        !ctx.leuQueDeixei && soAgrada(escrito, dito, loja.casa.cardapio)
    private fun naBandeja(s: OrderConversationState): OrderDecision.Reply = s.diz(TextosDaCasa.DEIXEI, listOf(OrderEffect.DeixaNaBandeja))

    /** Todo pedido aberto passou da hora há mais de [RECADO_NO_ATRASO_MS]: a casa deve ter esquecido de marcar "Entregue". */
    private fun esquecido(ctx: OrderTurnContext, loja: LojaNoTurno): Boolean = emAndamento(ctx).all { atrasado(it, loja) && !atrasado(it, loja, ateHaPouco = true) }

    /** Chama a casa para ler o recado. Com mais de um pedido aberto, o robô não sabe de qual ele fala, e não diz. */
    private fun recado(s: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply = pessoa(s, TextosDaCasa.recado(emAndamento(ctx).singleOrNull()?.orderNumber))

    private fun situacaoEAviso(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno, doPix: Boolean = false): OrderDecision.Reply =
        pessoa(s, TextosDaCasa.atrasado(situacoes(emAndamento(ctx), loja, doPix).joinToString("\n\n")))

    /** Leva a marca do comprovante: o recado que chega com esta resposta ainda na fila passa na frente dela. */
    private fun situacaoEPix(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply = OrderDecision.Reply(
        s.semErros().copy(softErrorCount = s.softErrorCount + 1),
        OrderReply.Texto((situacoes(emAndamento(ctx), loja, true) + TextosDaCasa.avisouDoPix(pixDeQueFala(ctx)?.orderNumber, naObservacao = false)).joinToString("\n\n"), comprovanteDe = abertosNoPix(ctx).first().orderNumber),
        listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)),
    )

    /** Com um só Pix aberto, a chave e o valor. Quem escolheu dinheiro e pergunta só "quanto deu?" lê o total: a chave o chamaria para o Pix. Dois, ou a pergunta do Pix num pedido em dinheiro ou cartão: quem responde é a casa. */
    private fun valorDoPedido(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        val falaDoPix = FALA_O_PIX.containsMatchIn(dito)
        val noPix = abertosNoPix(ctx)
        val dele = noPix.singleOrNull()?.takeIf { (falaDoPix || (emAndamento(ctx).size == 1 && it.paymentMethod == PaymentMethod.PIX)) && sanitizePixKeyForMessage(loja.pixChave).isNotEmpty() }
        return when {
            dele != null -> s.semErros().diz(TextosDaCasa.valorDoPix(dele.orderNumber, dele.totalCents, loja, dele.formasDivididas.isNotEmpty()))
            falaDoPix -> recado(s, ctx)
            else -> meuPedido(s, ctx, loja, falaEmPagar(dito))
        }
    }

    /**
     * O que, com pedido aberto, o robô sabe que não é recado: cumprimento, agradecimento, opção do menu, pergunta que o cadastro responde
     * inteira e compra clara de quem pode fazer outro pedido. É esta lista que cresce; a de recados não existe.
     */
    private fun eOutraCoisa(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean {
        val semOi = VOCATIVO.replace(COMECA_SAUDANDO.replace(dito, ""), " ").trim()
        return when {
            corrigeAQuantidade(s, dito) -> false
            // "Só isso?" estranha o que pediu.
            '?' in dito && SEM_RECADO.matches(semOi) -> false
            // O 5 só é opção com o menu na tela.
            s.step != OrderStep.MAIN_MENU && '5' in dito && SO_A_OPCAO.matches(semOi) -> false
            // Antes do elogio: "ok, de noite" também passa por ele.
            juntasDizemAlgo(dito) -> false
            soLigamOuAgradecem(semOi) -> !soEmojiDeQueixa(semOi)
            // "Pedi 2, chegaram 2" na tela do pedido que ainda não saiu: a casa precisa saber que ele diz que chegou.
            agradeceOuElogia(escrito, dito, loja.casa.cardapio) -> s.step != OrderStep.COMPLETE || contaCerta(dito) == null
            SO_A_OPCAO.matches(semOi) || (s.step != OrderStep.COMPLETE && SO_A_OPCAO_COM_N.matches(semOi)) || NAO_OBRIGADO.matches(semOi) || SEM_RECADO.matches(semOi) || soSeApresenta(dito) -> true
            respondidaPorInteiro(dito, loja) || pedeOCardapio(dito) -> true
            // Na tela do pedido feito, "quero mais uma marmita" é para somar neste. Quem não pode ter dois também só pode querer isso.
            else -> s.step != OrderStep.COMPLETE && limite(ctx) == null && compraClara(dito, loja)
        }
    }

    /** As regras estreitas, para quando a frase pode ser de outro pedido. */
    private fun recadoClaro(s: OrderConversationState, dito: String, aberto: Order, loja: LojaNoTurno): Boolean = when {
        // É a opção 1 do menu dele, e não recado do outro pedido.
        CONTINUAR.matches(dito) && s.pedido.montagem.carrinho.isNotEmpty() -> false
        // "Chegou a marmita de outra pessoa" com o entregador na rua: o nome do prato não faz disso um pedido novo.
        aberto.status == OrderStatus.OUT_FOR_DELIVERY && CHEGOU.containsMatchIn(dito) && ehRecado(dito) && respostaDaCasa(dito, loja, comPromocao = false) == null &&
            !querComprar(comoMarmita(dito, loja)) && !QUER.containsMatchIn(dito) -> true
        s.step == OrderStep.START -> ehRecado(dito) && if (atende(s, loja)) pedeParaMandar(dito, loja) else recadoDoPedido(dito, loja)
        else -> s.step == OrderStep.MAIN_MENU && s.pedido.montagem.carrinho.isEmpty() && ehRecado(dito) && !RESPONDE_AO_MENU.containsMatchIn(dito) && recadoDoPedido(dito, loja) &&
            menuEmPalavras(dito, loja, temPedido = false, soCompra = false) == null
    }

    /** "Absurdo", "???", "alô": curto demais para valer no prazo, ou depois de [RECADO_NO_ATRASO_MS], quando ele pode ter voltado para comprar. */
    private fun cobraComUmaPalavra(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean =
        s.pedido.montagem.carrinho.isEmpty() && UMA_PALAVRA_DE_COBRANCA.matches(dito) && emAndamento(ctx).any { atrasado(it, loja, ateHaPouco = true) }

    /** Cobra pelo nome: "passou da hora", "pedi e nada", "status do pedido", "tem alguém aí?". */
    private fun cobraNoAtraso(dito: String, prato: String, loja: LojaNoTurno): Boolean = when {
        CHAMA_ALGUEM.containsMatchIn(dito) || SO_NADA.containsMatchIn(dito) || COBRA_CURTA.matches(dito) -> true
        // Com o nome de um prato junto, "meu pedido é uma marmita" ainda é compra.
        dito.length <= MAIOR_COBRANCA && DO_PEDIDO_DELE.containsMatchIn(dito) && menuEmPalavras(QUER_SABER_DO_PEDIDO.replace(dito, " "), loja, temPedido = false, soCompra = false) == null -> true
        else -> COBRA_NO_ATRASO.containsMatchIn(prato) && !FALA_DE_COMPRA.containsMatchIn(dito)
    }

    /** "Oi, é a Joana", "aqui é o Pedro", "bom dia flor do dia". "Oi, e a coca" não: sem acento, "é" e "e" são iguais, e a palavra decide. */
    private fun soSeApresenta(dito: String): Boolean {
        if (BOM_DIA_FLOR.matches(dito)) return true
        val resto = COMECA_SAUDANDO.replace(dito, "")
        val nome = DIZ_O_NOME.matchEntire(resto)?.groupValues?.last() ?: return false
        // Sem cumprimento nem "aqui" ou "sou", "é a Joana" e "e a conta" não se distinguem: na dúvida, a casa lê.
        val soTemE = resto.startsWith("e ")
        return !(soTemE && resto == dito) && !COISA_DO_PEDIDO.matches(nome) && !NOME_DE_COMIDA.matches(nome)
    }

    /** O número que ele disse, se está aberto; sem número, o único aberto. Na dúvida, nenhum: a casa lê a conversa. */
    private fun qualCancela(dito: String, abertos: List<Order>): Int? {
        val numero = CANCELA_O_FEITO.matchEntire(dito)?.groupValues?.get(1).orEmpty().filter { it.isDigit() }.toIntOrNull()
        return if (numero == null) abertos.singleOrNull()?.orderNumber else numero.takeIf { n -> abertos.any { it.orderNumber == n } }
    }

    /** "Não quero mais a marmita" só vale como cancelar sem outro pedido começado: nele, ele só não quer aquilo. */
    private fun pedeCancelar(s: OrderConversationState, dito: String): Boolean =
        (PEDE_CANCELAR.containsMatchIn(dito) && !NAO_CANCELA.containsMatchIn(dito) && !CANCELA_OUTRA_COISA.containsMatchIn(dito)) ||
            (s.pedido.montagem.carrinho.isEmpty() && naoQuerMais(dito))

    /**
     * Depois da entrega, o que não é conversa de quem vai comprar é com a casa. Saudação, cortesia, opção do menu, pergunta que o cadastro
     * dela já responde e pedido novo seguem com o robô. Ter "entrega", "pix" ou o nome do prato não basta: quem conta o que houve ("o rapaz
     * da entrega deixou no vizinho") precisa da casa, a não ser que o resto da mensagem compre ou pergunte.
     */
    private fun recadoDepoisDaEntrega(dito: String, loja: LojaNoTurno): Boolean {
        if (falaDoTroco(dito) && !compraFalandoDoTroco(dito, loja)) return true
        if (!ehRecado(VOCATIVO.replace(COMECA_SAUDANDO.replace(dito, ""), " ").trim()) || SO_A_OPCAO.matches(dito) || NAO_OBRIGADO.matches(dito) || SEM_RECADO.matches(dito)) return false
        if (!deQuemVaiComprar(dito, loja) || soPedeTalher(dito, loja)) return true
        val soElogia = !elogiaEContaMais(comoMarmita(dito, loja))
        val (relato, resto) = dito.split(CADA_FRASE).partition { contaOQueHouve(comoMarmita(it, loja), soElogia) }
        return relato.isNotEmpty() && resto.none { deQuemVaiComprar(it, loja) && (!MOTIVO_FRACO.containsMatchIn(it) || '?' in it || FALA_DO_QUE_VENDE.containsMatchIn(comoMarmita(it, loja))) }
    }

    /** Com a casa já chamada: quem recebeu a comida e conta algo toca de novo, reconhecida a queixa ou não. Elogio sozinho não. */
    internal fun relatoDoEntregue(dito: String, loja: LojaNoTurno): Boolean = !ehComando(dito) && recadoDepoisDaEntrega(dito, loja) && !soElogia(dito) &&
        !soObrigado(dito) && !soVotos(dito) && !agradeceOuElogia(dito, dito, loja.casa.cardapio) && !NADA_A_CONTAR.matches(dito)
    private fun ehComando(dito: String): Boolean = isApagarCommand(dito) || isStatusRequest(dito, false) || isHumanRequest(dito, false) || pedeCasa(dito) || isMenuCommand(dito)

    /** "Quero uma marmita, não precisa de troco" é pedido novo. Se ainda sobra troco na mensagem, é o que faltou, e a compra junto não cala isso. */
    private fun compraFalandoDoTroco(dito: String, loja: LojaNoTurno): Boolean {
        val semOTroco = TROCO_DITO_NO_PEDIDO.replace(dito, " ")
        return !TROCO.containsMatchIn(semOTroco) &&
            comoMarmita(semOTroco, loja).split(CADA_FRASE).any { PEDIDO_NOVO.containsMatchIn(it) && !JA_COMPROU.containsMatchIn(it) && !contaOQueHouve(it) }
    }

    /** "Manda 2 talher" é o que faltou na entrega. "Manda mais duas com talher" é compra. */
    private fun soPedeTalher(dito: String, loja: LojaNoTurno): Boolean {
        val semTalher = COISA_DA_MESA.replace(comoMarmita(dito, loja), " ")
        return pedeParaMandar(dito, loja) && COISA_DA_MESA.containsMatchIn(dito) && listOf(PEDIDO_NOVO, COMPRA_DE_NOVO, FALA_DO_QUE_VENDE).none { it.containsMatchIn(semTalher) }
    }

    private fun deQuemVaiComprar(dito: String, loja: LojaNoTurno): Boolean =
        respostaDaCasa(dito, loja, comPromocao = false) != null || perguntaDeHorario(dito, loja) || pedidoNovo(dito, loja)

    private fun querComprar(dito: String): Boolean = PEDIR.containsMatchIn(dito) || PEDIDO_NOVO.containsMatchIn(dito) || PERGUNTA_DE_VENDA.containsMatchIn(dito) ||
        PERGUNTA_DO_DIA.containsMatchIn(dito) || SO_QUANTIDADE.matches(dito)

    private fun pedidoNovo(dito: String, loja: LojaNoTurno): Boolean {
        if (querComprar(comoMarmita(dito, loja))) return true
        val palavras = menuEmPalavras(dito, loja, soCompra = false)
        // "O pedido sumiu" e "cobraram a marmita sem o desconto" falam do que já foi feito, e não de outro.
        return palavras == EmPalavras.REPETIR || (palavras == EmPalavras.PEDIR && !falaDePromocao(dito, loja) && (QUER.containsMatchIn(dito) || !O_PEDIDO_FEITO.containsMatchIn(dito)))
    }

    /** Com um pedido novo em montagem, "vou buscar" é sobre ele, e não sobre o que a casa já tem. */
    private fun jeitoFalado(s: OrderConversationState, dito: String, loja: LojaNoTurno): Set<Recebimento> =
        if (s.pedido.montagem.carrinho.isEmpty()) recebimentoFalado(dito, loja) else emptySet()

    /**
     * Falar do Pix de um pedido cancelado vale por um dia. Outro recado, só como resposta ao cancelamento: logo depois, e antes do menu. No menu,
     * só o que fala de comida sem ser uma compra.
     */
    private fun respondeAoCancelamento(s: OrderConversationState, dito: String, cancelado: Order, agora: Long, loja: LojaNoTurno): Boolean {
        val recente = canceladoHaPouco(cancelado, agora)
        // "Por que cancelou?" vale também no menu, que é onde a conversa fica depois de o robô contar. "Qual o motivo?" não pergunta do cardápio.
        // Quem diz "cancelamento" fala dele também horas depois; "por quê?" sozinho, só logo em seguida.
        if ((recente || "cancel" in dito) && CONTESTA_CANCELAMENTO.containsMatchIn(dito)) return true
        // Pedir de novo ou perguntar do cardápio é com o robô, mesmo citando o Pix.
        if (PEDIR.containsMatchIn(dito) || PERGUNTA_DE_VENDA.containsMatchIn(dito)) return false
        if (cancelado.temParteNoPix && FALA_DE_PIX.containsMatchIn(dito)) return true
        if (compraDeNovo(dito, loja)) return false
        // Só números, do tamanho de um CPF ou celular, é a chave dele para receber o Pix de volta.
        val chave = cancelado.temParteNoPix && dito.count { it.isDigit() } >= 10
        if (s.step == OrderStep.MAIN_MENU) return recente && s.pedido.montagem.carrinho.isEmpty() && falaDaComidaRecusada(dito, loja)
        return recente && (chave || dito.any { it.isLetter() } || soEmojiDeQueixa(dito)) && !soSaudacao(dito)
    }

    /**
     * "Quero as 2 marmitas ou os 40 reais" no menu, logo depois de ele ler que foi recusado. Quem chama já separou a compra inteira e a pergunta de
     * venda. "Marmita" sozinho escolhe da lista, e "que horas sai a marmita?" e "quanto tá a marmita?" têm resposta.
     */
    private fun falaDaComidaRecusada(dito: String, loja: LojaNoTurno): Boolean = citaComida(dito, loja) &&
        !(dito.none { it.isDigit() } && soNomeDoCardapio(QUANTO_TA.replace(dito, ""), loja)) && !('?' in dito && perguntaDeHorario(dito, loja))

    /**
     * "Quero uma marmita" logo depois de recusado é outra compra, e a lista responde. Só a frase que é a compra inteira: "quero as 2 marmitas ou
     * os 40 reais" e "quero 2 marmitas, vocês me devem" são do cancelado, e quem lê é a casa.
     */
    private fun compraDeNovo(dito: String, loja: LojaNoTurno): Boolean = compraInteira(dito, loja) && menuEmPalavras(dito, loja) == EmPalavras.PEDIR

    /**
     * O robô acabou de pedir "responda aqui para a casa devolver". No começo da conversa, com outro pedido aberto, quem pediu foi o recado do
     * cancelamento, que sai pelo aplicativo.
     */
    private fun convidado(s: OrderConversationState, ctx: OrderTurnContext): Boolean =
        s.convidouPix || (s.step == OrderStep.START && emAndamento(ctx).isNotEmpty() && ctx.pixCancelado?.let { canceladoHaPouco(it, ctx.now) } == true)

    /** Dinheiro do Pix cancelado: quem vê é a casa. Com outro no Pix, o robô não diz de qual é. Com itens no carrinho, ele não pode sair achando que pediu. */
    private fun avisaDoPixADevolver(s: OrderConversationState, ctx: OrderTurnContext, doCancelado: (Int) -> String = { TextosDaCasa.recado(it) }): OrderDecision.Reply {
        val fala = pixDeQueFala(ctx)?.let { doCancelado(it.orderNumber) } ?: TextosDaCasa.PESSOA
        return pessoa(s, if (s.pedido.montagem.carrinho.isEmpty()) fala else TextosDaCasa.comOMontando(fala))
    }

    /** Fora de uma pergunta, "sim", "já", "fiz" ou a chave. No meio de outro pedido, só a chave sozinha: "sim" pode ser da pergunta de agora. */
    private fun respondeAoConvite(s: OrderConversationState, dito: String, loja: LojaNoTurno): Boolean = when {
        s.step == OrderStep.START || s.step == OrderStep.MAIN_MENU || s.step == OrderStep.COMPLETE ->
            // "Já, manda a chave" tem cara de compra ("manda a..."), mas a frase inteira é a resposta.
            simEPedeAChave(dito) || pedeDevolver(dito) || VOU_AGUARDAR.matches(dito) || dinheiroQueSaiu(dito, loja) ||
                ((DIZ_QUE_FEZ.matches(dito) || dito.count { it.isDigit() } >= 8 || CHAVE_EM_TEXTO.containsMatchIn(dito)) && !pedidoNovo(dito, loja))
        SO_A_CHAVE.matches(dito) -> true
        // Ali o "sim" gravaria o pedido novo, ou iria para o papel da cozinha: na dúvida quem lê é a casa, e o carrinho espera. O "1" confirma.
        // Sem nada no carrinho ele não escolhe item nenhum: só pode ser a resposta ao convite.
        s.step == OrderStep.PEDIDO && (s.pedido.parte == Parte.RESUMO || s.pedido.parte == Parte.OBSERVACAO || semItemAinda(s)) ->
            DIZ_QUE_FEZ.matches(dito) || ESTA_CERTO.matches(dito) || (s.pedido.parte != Parte.MONTANDO && isVagueYes(dito)) ||
                simEPedeAChave(dito) || pedeDevolver(dito) || dinheiroQueSaiu(dito, loja)
        else -> false
    }

    /** Escolhendo o primeiro item: na lista ou no tamanho dele. Na idade, na quantidade e onde há "Pronto, pode seguir", "sim" responde à tela. */
    private fun semItemAinda(s: OrderConversationState): Boolean = s.step == OrderStep.PEDIDO && s.pedido.parte == Parte.MONTANDO &&
        s.pedido.montagem.let { it.carrinho.isEmpty() && it.tela !in TELAS_DE_SIM && !it.esperaPronto }

    /**
     * O dinheiro que saiu avisa sempre, mesmo com uma compra na frase. "Já passei aí" e "meus 30 reais" podem ser de quem só quer comprar, e aí
     * a compra precisa estar dita: "qual", "tem" e "outro pedido" soltos também são de quem cobra o dinheiro dele.
     */
    private fun dinheiroQueSaiu(dito: String, loja: LojaNoTurno): Boolean =
        DINHEIRO_QUE_SAIU.containsMatchIn(dito) || (DINHEIRO_TALVEZ.containsMatchIn(dito) && !dizACompra(comoMarmita(dito, loja)))

    private fun dizACompra(dito: String): Boolean =
        PEDIDO_NOVO.containsMatchIn(dito) || SO_QUANTIDADE.matches(dito) || QUER_PEDIR.containsMatchIn(dito) || DINHEIRO_PARA_GASTAR.containsMatchIn(dito)

    /**
     * Fora de uma pergunta, logo depois do convite, o que o robô não entende é a resposta que ele pediu: "acabei de fazer", "deu certo aqui".
     * Número solto é opção do menu, "ok" não responde nada, e o nome do prato é de quem quer comer.
     */
    private fun podeSerAResposta(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean =
        convidado(s, ctx) && dito.any { it.isLetter() } && !(CONTINUAR.matches(dito) && s.pedido.montagem.carrinho.isNotEmpty()) && !soSaudacao(dito) && !ehCortesia(dito) && !soObrigado(dito) && !soVotos(dito) && !soNomeDoCardapio(dito, loja)

    /** O mesmo onde o "não entendi" não chega a sair: com a casa fechada, ou no começo da conversa. Dúvida e compra seguem com o robô. */
    private fun soPodeSerAResposta(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean =
        podeSerAResposta(s, dito, ctx, loja) && menuEmPalavras(dito, loja, temPedido = false, soCompra = false) == null && !querComprar(comoMarmita(dito, loja)) && !perguntaDeHorario(dito, loja) &&
            duvida(s, escrito, dito, loja) == null

    /** Na quantidade, no pagamento e no resumo, "opa" é cumprimento até na casa do "Opa Burguer". */
    private fun ondeSeEscolhePrato(s: OrderConversationState) = s.step != OrderStep.PEDIDO || (s.pedido.parte == Parte.MONTANDO && s.pedido.montagem.tela in TELAS_SEM_ITEM)

    private fun soNomeDoCardapio(dito: String, loja: LojaNoTurno): Boolean {
        val c = loja.casa.cardapio
        val doCardapio = (c.itens.map { it.nome } + c.categorias.map { it.nome } + c.lista.map { it.nome }).flatMap { normalizeCommand(it).split(NAO_E_LETRA) }.toSet()
        val palavras = dito.split(NAO_E_LETRA).filter { it.isNotEmpty() }
        // "Opa" sozinho só liga palavras, menos na casa que vende o "Opa Burguer".
        // "Bom dia" só é prato se as duas palavras estão no mesmo nome: "Prato do Dia" e "Bom Bocado" não fazem um.
        if (conversaCurta(dito) != null) return palavras.isNotEmpty() && c.itens.any { i -> normalizeCommand(i.nome).split(NAO_E_LETRA).containsAll(palavras) }
        return palavras.filter { it !in PALAVRAS_DE_LIGACAO }.let { p -> p.isNotEmpty() && p.all { it in doCardapio } }
    }

    /** "Sim, manda o pix": a frente responde ao convite, e o resto pede o dinheiro dele. */
    private fun simEPedeAChave(dito: String): Boolean = COMECA_COM_SIM.replace(dito, "").let { it != dito && pedeAChavePix(it) }

    /** "Sim, pode me devolver o valor", a frase inteira: "pode devolver o troco em moeda" é recado da entrega. */
    private fun pedeDevolver(dito: String): Boolean = PEDE_DEVOLVER.matches(COMECA_COM_SIM.replace(dito, ""))

    private fun canceladoHaPouco(cancelado: Order, agora: Long): Boolean = cancelado.cancelledAt?.let { agora - it < RESPOSTA_AO_CANCELAMENTO_MS } == true

    /** O pedido foi gravado (agora ou na confirmação repetida), ou a última conferência achou diferença. */
    fun depoisDeGravar(s: OrderConversationState, r: ResultadoDaGravacao, ctx: OrderTurnContext): OrderDecision.Reply {
        val loja = requireNotNull(ctx.loja)
        return when (r) {
            is ResultadoDaGravacao.Gravado -> OrderDecision.Reply(
                next = OrderConversationState(step = OrderStep.COMPLETE, orderKey = r.pedido.id),
                reply = OrderReply.Texto(recebido(r.pedido, loja)),
                isConfirmation = true,
                orderId = r.pedido.id,
            )
            is ResultadoDaGravacao.LimiteDeAbertos -> s.copy(pedido = s.pedido.guardado()).vai(OrderStep.MAIN_MENU)
                .diz(TextosDaCasa.menu(ctx.customer.name, listOf(TextosDaCasa.limite(r.numero))))
            ResultadoDaGravacao.ChaveUsada -> resumoNovo(s.copy(orderKey = novaChave()), ctx, loja)
            ResultadoDaGravacao.Mudou -> resumoNovo(s, ctx, loja)
            ResultadoDaGravacao.SemCliente -> pergunta(s, ctx)
        }
    }

    /** O "1" que não gravou: responde de novo com a casa de agora. Se por acaso tudo voltou a bater, mostra o resumo e espera outro "1". */
    private fun resumoNovo(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        val a = responder(s.pedido, listOf("1"), ctx.habitual, loja)
        return aplicar(s, if (a is Andamento.Confirmado) reexibir(s.pedido, ctx.habitual, loja) else a, ctx, loja, chegou = true)
    }

    private fun recebido(o: Order, loja: LojaNoTurno): String = textoRecebido(
        o.orderNumber, o.containsAlcohol, o.recebimento, o.pagamento, o.totalCents, o.previsaoDe?.let(Instant::ofEpochMilli), o.previsaoAte?.let(Instant::ofEpochMilli), loja,
        dividido = o.formasDivididas.isNotEmpty(), parteNoPix = poeParteNoPix(o.observacao, o.pagamento),
    )

    // ---- Começo, nome e menu

    private fun inicio(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply = when {
        !ctx.customer.nameConfirmed -> pergunta(s, ctx)
        !atende(s, loja) -> fechada(s, ctx, loja)
        else -> s.vai(OrderStep.MAIN_MENU).diz(TextosDaCasa.menu(ctx.customer.name, guardado = temGuardado(s, ctx), procura = convida(s, ctx, loja)))
    }

    private fun pergunta(s: OrderConversationState, ctx: OrderTurnContext, resposta: String? = null): OrderDecision.Reply =
        s.vai(OrderStep.ASK_NAME).diz(requireNotNull(ctx.loja).let { TextosDaCasa.boasVindas(ctx.settings.storeName, resposta, it.temEntrega, it.retirada != null) }, listOf(OrderEffect.MarkLgpdNoticeShown))

    private fun menu(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno, avisos: List<String> = emptyList()): OrderDecision.Reply = when {
        // "Não consigo ouvir áudio" vai junto das boas-vindas: sem isso, quem ditou o pedido acha que o robô ouviu.
        !ctx.customer.nameConfirmed -> pergunta(s, ctx, avisos.joinToString("\n").ifEmpty { null })
        !atende(s, loja) -> fechada(s, ctx, loja)
        else -> s.vai(OrderStep.MAIN_MENU).diz(TextosDaCasa.menu(ctx.customer.name, avisos, temGuardado(s, ctx), procura = convida(s, ctx, loja))).copy(aviso = avisos.joinToString("\n").ifEmpty { null })
    }

    /** Quem volta ao menu com itens escolhidos acha que perdeu tudo. Sem poder abrir outro pedido agora, "mande 1" seria promessa falsa. */
    private fun temGuardado(s: OrderConversationState, ctx: OrderTurnContext) = s.pedido.montagem.carrinho.isNotEmpty() && limite(ctx) == null

    private fun nome(s: OrderConversationState, escrito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        if (ctx.customer.nameConfirmed) return inicio(s, ctx, loja)
        val dito = normalizeCommand(escrito)
        // Voto ("Feliz ano novo!") repete a pergunta sem contar erro, mas nunca vira nome.
        if (soVotos(dito)) return if (s.softErrorCount < MAX_DUVIDAS) s.diz(TextosDaCasa.QUAL_NOME).contandoDuvida(s) else naoEntendeu(s, ctx) { it.diz(TextosDaCasa.NOME_RUIM) }
        val atende = loja.recebendo && limite(ctx) == null
        // "Ta aberto? Manda um strogonoff": quem pede o prato espera inteiro, e o menu responde as duas coisas.
        val pedePrato = atende && s.invalidCount == 0 && pedeEscrito(escrito) && citaPratoDaCasa(escrito, loja.casa.cardapio)
        // Antes do nome: "onde fica" sem interrogação passaria por nome de gente.
        if (!pedePrato) duvida(s, escrito, dito, loja)?.let { return duvidaSemNome(s, it, ctx, loja, boasVindas = false) }
        if (!pedePrato) horaSemNome(s, escrito, dito, ctx, loja, boasVindas = false)?.let { return it }
        if (s.frasesAntesDoNome.isNotEmpty() && desiste(dito)) return s.copy(frasesAntesDoNome = emptyList()).diz(TextosDaCasa.QUAL_NOME)
        // "Parmegiana" antes do nome só adianta as telas: guarda a frase, pede o nome e responde como se ele a escrevesse no menu.
        val guardada = if (atende) comAFraseGuardada(s, escrito) else s
        // Também quando ela já esperava desde a chegada: quem repete o pedido ao ouvir "qual é o seu nome?" não se chama "Parmejiana".
        val espera = atende && guardada.frasesAntesDoNome.any { normalizeCommand(it) == dito }
        if (espera && s.invalidCount == 0) procuradoNoLugarDoNome(s, escrito, ctx, loja)?.let { fala -> return naoEntendeu(guardada, ctx) { it.diz(fala) } }
        // "Bora de parmegiana" não é nome: o prato vem no meio da frase. Quem se chama assim repete, e é aceito.
        if (espera && s.invalidCount == 0 && ' ' in escrito.trim() && parseOrderClientName(escrito)?.let { !ehNomeDoCardapio(it, loja) } == true && citaPratoDaCasa(escrito.trim().substringAfter(' '), loja.casa.cardapio))
            return naoEntendeu(guardada, ctx) { it.diz(TextosDaCasa.nomePrimeiro(comoEscreveu(escrito), podeSerNome = true)) }
        // O prato com nome de gente só é recusado na primeira vez: quem repete se chama assim mesmo.
        val nome = parseOrderClientName(escrito)?.takeUnless { ehPedidoNoLugarDoNome(it) || (s.invalidCount == 0 && (ehNomeDoCardapio(it, loja) || soConcorda(escrito) || ehCortesia(dito))) }
            ?: return if (!atende || !falaDaComidaOuDaSaude(escrito, dito, loja)) naoEntendeu(s, ctx) { it.diz(TextosDaCasa.NOME_RUIM) }
            // Repetida, continua guardada; a que não coube nunca some calada.
            else naoEntendeu(guardada, ctx) { it.diz(if (guardada.frasesAntesDoNome.any { f -> normalizeCommand(f) == dito }) TextosDaCasa.JA_VEJO else "${TextosDaCasa.NAO_ANOTEI_CURTO} ${TextosDaCasa.QUAL_NOME}") }
        val gravar = listOf(OrderEffect.ConfirmName(nome))
        // O nome só é gravado depois deste turno, mas já vale nele: senão a conversa pergunta de novo.
        val conhecido = ctx.copy(customer = ctx.customer.copy(name = nome, nameConfirmed = true))
        val bloqueado = limite(ctx)
        return when {
            !loja.recebendo -> fechada(s, ctx, loja, TextosDaCasa.prazer(nome)).copy(effects = gravar)
            bloqueado != null -> s.vai(OrderStep.MAIN_MENU).diz(TextosDaCasa.menu(nome, listOf(TextosDaCasa.limite(bloqueado.orderNumber))), gravar)
            // "Dona Maria" repetida é o nome dela, e não o prato.
            else -> comoNoMenu(s, s.frasesAntesDoNome.filter { normalizeCommand(it) != dito }, nome, gravar, conhecido) ?: aplicar(s, fazerPedido(s.pedido, ctx.habitual, loja).saudando(TextosDaCasa.prazer(nome)), conhecido, loja, chegou = true, efeitos = gravar)
        }
    }

    /** "Ou só escreva o que você quer" só onde escrever procura mesmo. */
    private fun convida(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno) = semOutroPedido(s, ctx) && limite(ctx) == null && temOQueProcurar(loja)

    /** A mesma frase duas vezes é uma só, e um texto sem fim não é guardado. */
    private fun comAFraseGuardada(s: OrderConversationState, escrito: String): OrderConversationState =
        if (s.frasesAntesDoNome.any { normalizeCommand(it) == normalizeCommand(escrito) } || s.frasesAntesDoNome.sumOf { it.length } + escrito.length > MAX_ANTES_DO_NOME) s
        else s.copy(frasesAntesDoNome = s.frasesAntesDoNome + escrito)

    /**
     * "Oi, quero um pastel de carne" já na primeira mensagem: o nome vem antes, e o pastel espera por ele como o que é escrito no lugar do nome.
     * Só o que a procura do menu responderia com o cardápio aberto. Pergunta, cumprimento e elogio seguem como sempre, e nada vai ao carrinho.
     */
    private fun comOPedidoDaChegada(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderConversationState {
        if (escrito.length > MAX_ANTES_DO_NOME || !loja.recebendo || limite(ctx) != null || ehPergunta(escrito)) return s
        // "Oi, aqui é a Maria" na casa da pizza "Dona Maria" é gente se apresentando.
        if (naoAnotado(s, escrito, dito, ctx, loja) == null && !pedeEscrito(escrito) && (CHEGA_SE_APRESENTANDO.containsMatchIn(dito) || procuradoNoLugarDoNome(s, escrito, ctx, loja) == null)) return s
        val comNome = ctx.copy(customer = ctx.customer.copy(nameConfirmed = true), aoBuscar = {})
        val achou = procura(s.vai(OrderStep.MAIN_MENU), escrito, dito, comNome, loja, noMenu = true) ?: return s
        return if (achou.next.step == OrderStep.PEDIDO) comAFraseGuardada(s, escrito) else s
    }

    private fun falaDaComidaOuDaSaude(escrito: String, dito: String, loja: LojaNoTurno): Boolean =
        citaComida(dito, loja) || citaPratoDaCasa(escrito, loja.casa.cardapio) || contaSaudeOuRestricao(dito)

    /**
     * O que ele escreveu antes do nome entra pela porta do menu, e só adianta as telas: nunca vira recado para a cozinha (decisão do
     * Gabriel, 30/12/2026). O que o menu anotaria vira o aviso de que não foi anotado. O que já estava no pedido fica. `null`: não escreveu nada.
     */
    private fun comoNoMenu(s: OrderConversationState, frases: List<String>, nome: String, gravar: List<OrderEffect>, ctx: OrderTurnContext): OrderDecision.Reply? {
        if (frases.isEmpty()) return null
        val noMenu = s.copy(frasesAntesDoNome = emptyList()).vai(OrderStep.MAIN_MENU)
        val r = turno(noMenu, OrderInput(frases.joinToString("\n"), MediaKind.TEXT, frases), ctx.copy(screenUndelivered = false, menuPorLer = false)).let { it as? OrderDecision.Reply }?.let { semRecado(s.pedido, it) } ?: return null
        // Sem texto ainda pode haver chamado: ele não se perde.
        val texto = r.reply as? OrderReply.Texto ?: return r.somando(gravar)
        return r.copy(reply = texto.copy(corpo = "${TextosDaCasa.prazer(nome)}\n\n${TextosDaCasa.semOla(texto.corpo, nome)}")).somando(gravar)
    }

    private fun semRecado(antes: Pedido, r: OrderDecision.Reply): OrderDecision.Reply {
        if (r.next.pedido.observacao == antes.observacao) return r
        val pedido = r.next.pedido.copy(observacao = antes.observacao, observacaoTrazida = antes.observacaoTrazida, comoVeio = antes.comoVeio)
        val texto = r.reply as? OrderReply.Texto
        return r.copy(next = r.next.copy(pedido = pedido), reply = texto?.copy(corpo = TextosDaCasa.semPrometerRecado(texto.corpo)) ?: r.reply, aviso = r.aviso?.let(TextosDaCasa::semPrometerRecado))
    }

    /** "Já procuro *parmegiana*": só o texto. `null`: não é prato, ou pode ser o nome dele. */
    private fun procuradoNoLugarDoNome(s: OrderConversationState, escrito: String, ctx: OrderTurnContext, loja: LojaNoTurno): String? {
        if (!podeProcurar(escrito, loja)) return null
        val m = (procurarNoCardapio(s.pedido, escrito, ctx.habitual, loja, noMenu = true) as? Andamento.Falar ?: return null).pedido.montagem
        val procurado = oQueProcura(escrito)
        // "Bia" não é "Bife": no lugar do nome, só o certo ou o erro de uma palavra comprida.
        if (m.achados.isEmpty() || m.tipoDeAchado == TipoDeAchado.TALVEZ || (m.tipoDeAchado == TipoDeAchado.QUIS_DIZER && procurado.length < 6)) return null
        // "Maria" numa casa que vende "Dona Maria" é o nome dela, e não o prato.
        val nome = parseOrderClientName(escrito)
        if (nome != null && ' ' in procurado && !pedeEscrito(escrito) && !ehNomeDoCardapio(nome, loja)) return null
        if (nome != null && !ehNomeDoCardapio(nome, loja) && m.tipoDeAchado != TipoDeAchado.QUIS_DIZER) return null
        return TextosDaCasa.nomePrimeiro(comoEscreveu(escrito), podeSerNome = nome != null)
    }

    /** Ele pediu uma restrição que a casa não escreveu no prato que vai aparecer. Vale em todo caminho que mostra prato: pode envolver alergia. */
    private fun semRegistro(escrito: String, mostrados: List<String>, loja: LojaNoTurno): String? {
        val falta = naoTemAssim(escrito, loja.casa.cardapio)
        return (if (falta == null) TextosDaCasa.CARDAPIO_NAO_DIZ else TextosDaCasa.O_RESTO_TAMBEM_NAO).takeIf { mostrados.isNotEmpty() && restricaoSemRegistro(falta?.resto ?: escrito, mostrados, loja.casa.cardapio) }
    }

    /** A lista que sairia agora já traz este prato pelo nome: não há o que procurar. */
    private fun aListaJaMostra(s: OrderConversationState, prato: String, ctx: OrderTurnContext, loja: LojaNoTurno, noMenu: Boolean): Boolean {
        val nome = pratoDaPergunta(prato, loja.casa.cardapio) ?: return false
        val lista = if (noMenu) fazerPedido(s.pedido, ctx.habitual, loja) else reexibir(s.pedido, ctx.habitual, loja)
        return (aplicar(s, lista, ctx, loja, chegou = true).reply as? OrderReply.Texto)?.corpo.orEmpty().lines().any { it.startsWith("*") && it.substringAfter("*  ", "").trim() == nome }
    }

    /** O que ele escreveu, procurado no cardápio. Comida que a casa não tem também é respondida. `null`: não é busca. */
    private fun procura(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno, noMenu: Boolean): OrderDecision.Reply? =
        if (ctx.semBusca) null else procuraOPrato(s, escrito, dito, ctx, loja, noMenu)?.also { ctx.aoBuscar() }

    private fun procuraOPrato(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno, noMenu: Boolean): OrderDecision.Reply? {
        // "Opa véio, feijoada" chama a casa de véio, e "feijoada e mais nada" fecha a lista: nenhum dos dois é queixa nem recusa.
        SO_FALA.replace(escrito, " ").trim().takeIf { it != escrito.trim() && it.any(Char::isLetter) }?.let { return procura(s, it, normalizeCommand(it), ctx, loja, noMenu) }
        // "A feijoada veio fria" fala do que já chegou, e não do que ele quer.
        // "Troca a feijoada pela parmegiana" muda o pedido que ele já tem: mostrar o prato faria os dois irem.
        if (s.pedido.montagem.carrinho.isNotEmpty() && TROCA_DE_ITEM.containsMatchIn(dito)) return null
        // "Amei o strogonoff de sexta" não é pedido: agradece, e o cardápio fica para quando ele quiser.
        // "Nota dez" não é nota de dinheiro.
        if (soElogiaAComida(escrito, loja.casa.cardapio) && (noMenu || !GOSTEI_DA.matches(dito)) && podeProcurar(NOTA_MAXIMA.replace(dito, "excelente"), loja) && !reclama(dito) && !queixaDoQueChegou(dito, loja.casa.cardapio) && s.softErrorCount < MAX_DUVIDAS) return (
            if (noMenu) menu(s, ctx, loja, listOf(TextosDaCasa.QUE_BOM)) else aplicar(s, reexibir(s.pedido, ctx.habitual, loja).avisando(TextosDaCasa.QUE_BOM), ctx, loja, chegou = true)
        ).contandoDuvida(s)
        // "X-salada sem tomate" é pedido: mostra o x-salada, e o "sem tomate" segue como recado.
        if ('?' !in escrito && !falaDeAlergia(dito, loja.casa.cardapio) && !queixaDoQueChegou(dito, loja.casa.cardapio)) semModoDePreparo(escrito, loja.casa.cardapio)?.takeIf { podeProcurar(it, loja) }?.let { prato ->
            // "Quero 2 marmitas sem cebola" é o pedido inteiro: no papel, a casa leria 2 com 1 no carrinho. Só avisa, e o resumo lembra a frase.
            val pedidoInteiro = naoAnotado(s, escrito, dito, ctx, loja) != null
            val falta = naoTemAssim(prato, loja.casa.cardapio)
            val contaMais = contaAlemDoPrato(falta?.resto ?: prato, loja)
            if (pedidoInteiro && !contaMais && aListaJaMostra(s, prato, ctx, loja, noMenu)) return null
            procurarNoCardapio(s.pedido, prato, ctx.habitual, loja, noMenu)?.let { achado ->
                val aviso = listOfNotNull(semRegistro(prato, achado.pedido.montagem.achados, loja), TextosDaCasa.NAO_ANOTEI).joinToString("\n")
                val insiste = !noMenu && s.pedido.montagem.achados.isNotEmpty() && s.pedido.montagem.achados == achado.pedido.montagem.achados
                val fala = (if (falta != null && achado is Andamento.Falar) achado.copy(fala = achado.fala.copy(avisos = achado.fala.avisos + aviso)) else achado.avisando(aviso)).let { if (insiste && it is Andamento.Falar) it.copy(entendeu = false) else it }
                val tela = comOsDeAntes(s, fala, ctx, loja)
                val saida = aplicar(s, tela, ctx, loja, chegou = true)
                if (saida.next.step == OrderStep.HANDOFF) return saida
                return (if (!insiste) saida.contandoDuvida(s) else saida).guardando(tela)
            }
        }
        // "Dá pra tirar o tomate do x-salada?", "o pudim é zero açúcar?": mostra o prato e diz que não sabe. Quem conta da própria saúde segue para a casa.
        if ('?' in escrito && !podeProcurar(escrito, loja) && perguntaAlemDoPrato(escrito, loja) && !falaDePromocao(dito, loja) && !FALA_DE_SI.containsMatchIn(dito) && !falaDeAlergia(dito, loja.casa.cardapio) && !reclama(dito) && !queixaDoQueChegou(dito, loja.casa.cardapio))
            pratoDaPergunta(escrito, loja.casa.cardapio)?.let { prato ->
                procurarNoCardapio(s.pedido, prato, ctx.habitual, loja, noMenu)?.let { achado -> comOsDeAntes(s, achado.avisando(TextosDaCasa.NAO_SEI), ctx, loja).let { return aplicar(s, it, ctx, loja, chegou = true).guardando(it) } }
            }
        if (!podeProcurar(escrito, loja) || reclama(dito) || queixaDoQueChegou(dito, loja.casa.cardapio)) return null
        val procurado = oQueProcura(escrito)
        val falta = naoTemAssim(escrito, loja.casa.cardapio)
        val achou = procurarNoCardapio(s.pedido, escrito, ctx.habitual, loja, noMenu)
        // Em "É esse?" só vale outro prato achado: o resto segue como resposta não entendida.
        if (achou == null && !noMenu && !estaProcurando(s.pedido)) return null
        val tipo = (achou as? Andamento.Falar)?.pedido?.montagem?.tipoDeAchado
        // "Arroz bem soltinho" é recado, e não um prato que falta: só o que casou de verdade passa na frente dele.
        if ((achou == null || tipo == TipoDeAchado.TALVEZ) && ' ' in procurado && !procuraCaracteristica(escrito) && !ehPergunta(escrito) &&
            recadoDoMenu(s.pedido, escrito, loja)?.let { it.first != s.pedido } == true) return null
        if (achou != null) {
            // "Uma pequena de bife" acha a marmita, mas o tamanho e a mistura ele ainda vai escolher: sem o aviso, acharia que pediu.
            val detalhou = ' ' in procurado && (tipo == TipoDeAchado.VARIOS || tipo == TipoDeAchado.TALVEZ) && !ehPergunta(escrito) && pedeComida(dito, loja)
            // "O strogonoff leva leite?": mostra o prato, e diz que isso só a casa responde.
            val mostrados = achou.pedido.montagem.achados
            val semRegistro = semRegistro(escrito, mostrados, loja).takeIf { falta != null || !('?' in escrito && perguntaAlemDoPrato(escrito, loja)) }
            val aviso = semRegistro ?: if (perguntaAlemDoPrato(escrito, loja)) TextosDaCasa.NAO_SEI else TextosDaCasa.NAO_ANOTEI.takeIf { if (falta != null) contaAlemDoPrato(falta.resto, loja) else detalhou || dizQuantas(escrito) || dizMaisQueOPrato(escrito, loja) }
            // Mandou de novo o que esta mesma tela já não anotou: conta como não entendido, para a casa ser chamada se ele insistir.
            val insiste = aviso != null && !noMenu && s.pedido.montagem.achados.isNotEmpty() && s.pedido.montagem.achados == achou.pedido.montagem.achados
            // O que a casa não tem vem antes de qualquer outro aviso.
            val fala = (if (falta != null && aviso != null && achou is Andamento.Falar) achou.copy(fala = achou.fala.copy(avisos = achou.fala.avisos + aviso)) else achou.avisando(aviso)).let { if (insiste && it is Andamento.Falar) it.copy(entendeu = false) else it }
            val naoAnotou = aviso == TextosDaCasa.NAO_ANOTEI && !insiste
            val tela = comOsDeAntes(s, fala, ctx, loja)
            return aplicar(s, tela, ctx, loja, chegou = true).let { if (naoAnotou && it.next.step != OrderStep.HANDOFF) it.contandoDuvida(s) else it }.guardando(tela)
        }
        val comida = procuraCaracteristica(escrito) || pedeComida(dito, loja) || citaComida(dito, loja)
        if (procurado.isEmpty() || procurado.split(' ').size > 2 || !comida) return null
        // "Mais uma feijoada" logo depois de a feijoada entrar: a casa tem, e "não achei" em cima do pedido seria falso.
        // "Tem feijoada vegana?" não: a vegana ela não escreveu, e isso ele precisa ler.
        if (ctx.screenUndelivered && !procuraCaracteristica(escrito) && citaPratoDaCasa(escrito, loja.casa.cardapio)) return null
        val lista = if (noMenu) fazerPedido(s.pedido, ctx.habitual, loja) else reexibir(s.pedido, ctx.habitual, loja)
        val aviso = TextosDaCasa.naoAchei(comoEscreveu(escrito)) + if (procuraCaracteristica(escrito)) " " + TextosDaCasa.SE_FOR_ALERGIA else ""
        val tela = comOsDeAntes(s, lista.avisando(aviso), ctx, loja)
        return aplicar(s, tela, ctx, loja, chegou = true).contandoDuvida(s).guardando(tela)
    }

    /** Tudo o que a procura disse em cima da tela segue com a resposta seguinte, se ele escrever antes de esta sair: "acabou" e "se for alergia" ele precisa ler. */
    private fun OrderDecision.Reply.guardando(tela: Andamento): OrderDecision.Reply {
        val ditos = (tela as? Andamento.Falar)?.fala?.avisos.orEmpty().joinToString("\n") { it.replace(TextosDaCasa.VEJA_O_QUE_TEMOS, "") }
        return if (ditos.isBlank() || next.step == OrderStep.HANDOFF) this else copy(aviso = ditos)
    }

    /** O prato da mensagem anterior, que ele ainda não viu, continua na tela junto do de agora. */
    private fun comOsDeAntes(s: OrderConversationState, agora: Andamento, ctx: OrderTurnContext, loja: LojaNoTurno): Andamento =
        if (ctx.screenUndelivered && s.step == OrderStep.PEDIDO) juntarAchados(s.pedido, agora, ctx.habitual, loja) else agora

    private fun noMenu(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno, ola: String? = null): OrderDecision.Reply {
        if (!atende(s, loja) && soPodeSerAResposta(s, escrito, dito, ctx, loja)) return avisaDoPixADevolver(s, ctx)
        if (!atende(s, loja)) return duvida(s, escrito, dito, loja)?.let { duvidaFechada(s, it, ctx, loja) } ?: fechada(s, ctx, loja)
        // "Boa tarde" ou "obrigada" com o menu já na tela não é erro: mostra o menu de novo, com o mesmo teto das dúvidas.
        // Prato que se chama "Opa" ou "Salve" ganha do cumprimento.
        if ((soSaudacao(dito) || soAgradece(dito) || soCumprimenta(dito) || conversaCurta(escrito).let { it != null && it != ConversaCurta.PRESENCA }) && s.softErrorCount < MAX_DUVIDAS)
            return (if (soNomeDoCardapio(dito, loja) && semOutroPedido(s, ctx)) procura(s, escrito, dito, ctx, loja, noMenu = true) else null) ?: menu(s, ctx, loja).contandoDuvida(s)
        val emAndamento = OpenOrderPolicy.latestCounting(ctx.openOrders, ctx.now)
        // "Quero fazer mais um pedido" com o menu na tela é a opção 1, e não recado.
        val continua = s.pedido.montagem.carrinho.isNotEmpty() && CONTINUAR.matches(dito)
        val palavras = if (continua) EmPalavras.PEDIR else menuEmPalavras(dito, loja, temPedido = emAndamento != null)?.let { if (it == EmPalavras.RECADO && pedeOutroPedido(dito, loja)) EmPalavras.PEDIR else it }
            ?: EmPalavras.PEDIR.takeIf { (emAndamento == null && colouALista(escrito, loja)) || SO_QUANTIDADE.matches(comoMarmita(dito, loja)) || (emAndamento != null && compraClara(dito, loja)) }
        if (palavras == EmPalavras.RECADO && emAndamento != null) return recado(s, ctx)
        if (palavras == EmPalavras.PESSOA) return pessoa(s, TextosDaCasa.PESSOA)
        val escolha = when (palavras) { EmPalavras.PEDIR -> 1; EmPalavras.REPETIR -> 2; else -> parseMenuNumber(dito) }
        // "Pago no pix, minha sogra tem crohn": a resposta do pagamento não cala o resto.
        val sozinho = semOutroPedido(s, ctx)
        if (escolha != 1 && escolha != 2 && sozinho) pagouEContaRestricao(s, escrito, dito, ctx, loja)?.let { return it }
        if (escolha != 1 && escolha != 2 && sozinho && !ehPergunta(escrito) && temParaOPapel(escrito, loja)) recadoDoMenu(s.pedido, escrito, loja)?.takeIf { it.first != s.pedido }?.let { (pedido, vai) ->
            duvida(s, escrito, dito, loja)?.let { return menu(s.copy(pedido = pedido), ctx, loja, listOf(it, vai)).contandoDuvida(s).copy(aviso = vai) }
        }
        if (escolha != 1 && escolha != 2) duvida(s, escrito, dito, loja)?.let { return menu(s, ctx, loja, listOf(it)).contandoDuvida(s) }
        if (escolha != 1 && escolha != 2 && podeSerAResposta(s, dito, ctx, loja)) return avisaDoPixADevolver(s, ctx)
        // Só o número é do menu: o nome do prato procura. Com outro pedido na casa a frase pode ser dele, e segue como sempre.
        if (sozinho && !continua && s.softErrorCount < MAX_DUVIDAS && dito.any(Char::isLetter) && (palavras == null || palavras == EmPalavras.PEDIR))
            procura(s, escrito, dito, ctx, loja, noMenu = true)?.let { return it }
        if (escolha != 1 && escolha != 2) {
            // Com um pedido na casa, entregue ou cancelado há pouco, a frase pode ser dele, e não do que ele ainda vai montar.
            // "Não mandaram o talher" sem nada no carrinho é de um pedido que já acabou. A restrição dita junto continua valendo para o próximo.
            val deOutro = s.pedido.montagem.carrinho.isEmpty() && soFalaDoQueVeio(escrito, loja) { queixaDoQueChegou(normalizeCommand(it), loja.casa.cardapio) }
            val guardou = if (sozinho && !soCumprimenta(dito) && !deOutro) recadoDoMenu(s.pedido, escrito, loja) else null
            val texto = guardou?.second ?: if (ehFrase(escrito)) TextosDaCasa.RECADO_OU_ALERGIA else NAO_ENTENDI_O_MENU
            return naoEntendeu(if (guardou == null) s else s.copy(pedido = guardou.first), ctx) { it.diz(TextosDaCasa.menu(ctx.customer.name, listOf(texto), procura = convida(s, ctx, loja))).copy(aviso = guardou?.second) }
        }
        // Número novo com pedido em andamento não monta outro. Quem é conhecido pode, e fica sabendo que são dois.
        limite(ctx)?.let { return menu(s, ctx, loja, listOf(TextosDaCasa.limite(it.orderNumber))) }
        // Só o número é ambíguo: quem escreve "repetir o último" é atendido na hora. A frase é só deste menu, e não acompanha a resposta seguinte.
        if (escolha == 2 && palavras == null && ctx.menuPorLer) return menu(s, ctx, loja, listOf(TextosDaCasa.ainda(temAlgo = emAndamento != null || temGuardado(s, ctx)))).copy(aviso = null, antesDoMenu = true)
        val outro = emAndamento?.let { TextosDaCasa.outroAberto(emAndamento(ctx).singleOrNull()?.orderNumber) }
        val outraHora = TextosDaCasa.OUTRA_HORA.takeIf { falaDeOutraHora(dito, loja) }
        val depois = TextosDaCasa.PAGAR_DEPOIS.takeIf { falaDePagarDepois(dito) }
        val promocao = TextosDaCasa.PROMOCAO.takeIf { emAndamento == null && palavras == EmPalavras.PEDIR && falaDePromocao(dito, loja) }
        // "Quero uma marmita, tenho crohn": a restrição vai ao papel desde já, e ele lê que a comida ainda não foi anotada.
        val livre = emAndamento(ctx).isEmpty() && entregueSemOutro(s, ctx) == null
        val escreveu = naoAnotado(s, escrito, dito, ctx, loja) ?: TextosDaCasa.NAO_ANOTEI.takeIf { livre && palavras == EmPalavras.PEDIR && !ehPergunta(escrito) && pedeComida(dito, loja) }
        val guardado = if (livre && escolha == 1 && palavras != null && !ehPergunta(escrito) && (if (escreveu != null) pedidoComRecado(escrito, loja) else contaAlgoAlem(escrito, loja))) recadoDoMenu(s.pedido, escrito, loja)?.takeIf { it.first != s.pedido } else null
        val naoAnotei = guardado?.second ?: escreveu
        if (escolha == 1) return aplicar(s, fazerPedido(guardado?.first ?: s.pedido, ctx.habitual, loja).avisando(outro).avisando(outraHora).avisando(depois).avisando(promocao).avisando(naoAnotei).let { if (ola == null) it else it.saudando(ola) }, ctx, loja, chegou = true)
            .let { r -> if (r.next.step == OrderStep.HANDOFF) r else r.copy(aviso = listOfNotNull(outro, outraHora, depois, promocao, naoAnotei).joinToString("\n").ifEmpty { r.aviso }) }
        val ultimo = ctx.ultimo ?: return menu(s, ctx, loja, listOf(TextosDaCasa.SEM_ULTIMO))
        val saude = if (livre && palavras == EmPalavras.REPETIR && !ehPergunta(escrito) && contaSaudeOuRestricao(dito)) recadoDoMenu(s.pedido, escrito, loja)?.takeIf { it.first != s.pedido } else null
        val repetido = repetirUltimo(ultimo.linhas, ultimo.perdidas, saude?.first ?: s.pedido, ctx.habitual, loja, ultimo.observacao)
        val aviso = saude?.second ?: TextosDaCasa.REPETIR_SEM_MUDANCA.takeIf {
            palavras == EmPalavras.REPETIR && REPETIR_COM_MUDANCA.containsMatchIn(dito) && repetido is Andamento.Falar && repetido.pedido.parte == Parte.IGUAL
        }
        // "Mudou de preço" e "saiu do pedido" só são ditos aqui: se ele escrever antes de ler, a resposta seguinte leva isso junto.
        val mudou = (repetido as? Andamento.Falar)?.takeIf { it.pedido.parte == Parte.MONTANDO }?.fala?.avisos.orEmpty().mapNotNull(::foraDestaTela)
        val levar = (mudou + listOfNotNull(outro, aviso)).joinToString("\n").ifEmpty { null }
        return aplicar(s, repetido.avisando(aviso).avisando(outro), ctx, loja, chegou = true).let { r -> if (r.next.step == OrderStep.HANDOFF) r else r.copy(aviso = levar ?: r.aviso) }
    }

    /** Primeira mensagem limpa da conversa: "Oi, vocês estão aí?" abre as boas-vindas ou o menu em vez de chamar a casa. */
    private fun soEstaoAiNoComeco(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean =
        s.step == OrderStep.START && atende(s, loja) && s.pedido.montagem.carrinho.isEmpty() && emAndamento(ctx).isEmpty() &&
            entregueSemOutro(s, ctx) == null && listOfNotNull(ctx.cancelado, ctx.ultimoCancelado, ctx.pixCancelado).none { canceladoHaPouco(it, ctx.now) } &&
            SO_ESTAO_AI.matches(dito.trim())

    private fun abertosNoPix(ctx: OrderTurnContext) = emAndamento(ctx).filter { it.temParteNoPix }
    private fun outroPix(ctx: OrderTurnContext) = abertosNoPix(ctx).isNotEmpty()

    /** De qual pedido é o pagamento: do único no Pix, contado o cancelado que pode ter dinheiro a devolver. Com dois, o robô não diz. */
    private fun pixDeQueFala(ctx: OrderTurnContext): Order? = (abertosNoPix(ctx) + listOfNotNull(ctx.pixCancelado)).singleOrNull()

    private fun limite(ctx: OrderTurnContext): Order? =
        OpenOrderPolicy.countingOpenOrders(ctx.openOrders, ctx.now).takeIf { OpenOrderPolicy.blocksNewOrder(ctx.isNewCustomer, it.size) }?.first()

    // ---- O pedido

    private fun noPedido(s: OrderConversationState, input: OrderInput, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision {
        val escrito = input.text
        // Na observação, quem conta que passou mal ou que achou um bicho também chama a casa, e o que escreveu fica no recado: "sem cebola, da última vez me fez mal".
        if (naObservacao(s)) {
            val dito = normalizeCommand(escrito); val doente = !soAzia(s, dito, loja.casa.cardapio) && adoeceu(dito, loja.casa.cardapio)
            if (doente || comidaFezMal(dito, loja.casa.cardapio)) {
                val fala = if (doente) falaDeSaude(escrito, loja) else TextosDaCasa.PESSOA
                // "Já paguei, e a de ontem me fez mal": a cozinha não tem o que fazer com ela, e leria que este já está pago. Citando comida, vai inteira.
                val papel = citaComida(dito) || !falaDeDinheiro(s, escrito, loja)
                return (if (papel) passouMalNaObservacao(s, escrito, loja, fala) else pessoaSemAnotar(s, escrito, fala)).comOPixDoOutro(escrito, ctx)
            }
        }
        // Antes de tudo: "manda a chave" iria para o papel da cozinha, e "a chave não chegou" pareceria queixa de outro pedido.
        if (ouveAChave(s) && !loja.acabou(s.pedido) && pedeAChavePix(escrito)) {
            val doAberto = chaveDoPedidoAberto(s, ctx, loja)
            // No troco, sem outro pedido no Pix, a frase segue como sempre: ele acabou de escolher dinheiro.
            if (doAberto != null || s.pedido.parte != Parte.TROCO) return chaveVemDepois(s, doAberto, ctx, loja)
        }
        // "Meu pedido de ontem veio errado" no lugar do endereço não é rua. Vem antes de tudo: não escolhe nada, e o carrinho espera por ele.
        if (s.pedido.parte != Parte.OBSERVACAO && queixaDeOutroPedido(normalizeCommand(escrito))) return pessoa(s, TextosDaCasa.PESSOA).comOPixDoOutro(escrito, ctx)
        // Na observação, a queixa vai para a casa no papel do pedido. Quando a frase não vai ser anotada (fala de outro dia, a tela não saiu,
        // a casa fechou), a casa é chamada: "o pedido é para hoje" não responde a quem reclama.
        val queixa = s.pedido.parte == Parte.OBSERVACAO && queixaDeOutroPedido(normalizeCommand(escrito))
        if (queixa && (falaDeOutroDia(escrito) || ctx.screenUndelivered || loja.acabou(s.pedido))) return pessoaSemAnotar(s, escrito).comOPixDoOutro(escrito, ctx)
        // "Já mandei, manda a chave de novo", "a chave deu erro": o dinheiro saiu, ou não conseguiu sair, e só a casa resolve.
        if (chaveQueFalhou(escrito)) {
            val r = if (pedeCuidado(normalizeCommand(escrito))) passouMalNaObservacao(s, escrito, loja, TextosDaCasa.PESSOA) else if (naObservacao(s)) pessoaSemAnotar(s, escrito) else pessoa(s, TextosDaCasa.PESSOA)
            return r.comOPixDoOutro(escrito, ctx)
        }
        if (s.pedido.parte != Parte.OBSERVACAO && !(escreveOLugar(s) && escrito.any { it.isDigit() })) pagouEContaRestricao(s, escrito, normalizeCommand(escrito), ctx, loja)?.let { return it }
        // Este pedido ainda não foi confirmado: quem já pagou está falando do Pix que a casa cancelou.
        if (ctx.pixCancelado != null && normalizeCommand(escrito).let { PAGOU.containsMatchIn(it) || avisaQuePagou(it) || DINHEIRO_QUE_SAIU.containsMatchIn(it) }) return avisaDoPixADevolver(s, ctx)
        pagouOOutro(s, normalizeCommand(escrito), ctx, loja, input)?.let { return it }
        // "Já fiz o pix, sou a Ana": quem confere é a casa.
        if (s.pedido.parte != Parte.OBSERVACAO && !escreveOLugar(s) && avisaQuePagou(normalizeCommand(escrito)) && SE_APRESENTA.containsMatchIn(normalizeCommand(escrito))) return pessoa(s, TextosDaCasa.PESSOA)
        // A mensagem que ele deveria ter lido não saiu: o que digitou responde à tela velha. Manda de novo a de agora.
        // "Aceita cartão?" logo depois do endereço também é respondida: a conferência ainda não saiu, e as duas vão juntas.
        if (ctx.screenUndelivered) {
            val dito = normalizeCommand(escrito)
            val resposta = if (ehPergunta(escrito) && escrito.none { it.isDigit() } && !mexeNoPedido(dito, loja)) duvida(s, escrito, dito, loja, soCurta = false) else null
            // "1" e logo "tem parmegiana?": o prato que ele diz é respondido. Ele não viu a lista, então o robô mostra o achado e pergunta: nada vai ao carrinho.
            val escolhendo = s.pedido.parte == Parte.MONTANDO && (s.pedido.montagem.tela in TELAS_SEM_ITEM || s.pedido.montagem.tela == Tela.CARRINHO)
            val falaDeComida = resposta == null && escolhendo && s.softErrorCount < MAX_DUVIDAS && dito.any(Char::isLetter) && parseMenuNumber(dito) == null && conversaCurta(escrito) == null
            if (falaDeComida && semOutroPedido(s, ctx)) procura(s, escrito, dito, ctx, loja, noMenu = true)?.let { return it }
            if (resposta == null) naPressa(s, input, dito, ctx, loja)?.let { return it }
            val diz = resposta ?: TextosDaCasa.NAO_SEI.takeIf { falaDeComida && ehPergunta(escrito) && podeProcurar(escrito, loja) }
            val tela = aplicar(s, reexibir(s.pedido, ctx.habitual, loja).avisando(diz), ctx, loja, chegou = true)
            return if (diz == null) tela else tela.contandoDuvida(s).copy(aviso = diz)
        }
        // Passou dos 15 minutos, ou a casa fechou na mão: não faz ele responder o resto para nada.
        if (loja.acabou(s.pedido)) return fechada(s, ctx, loja)
        val parte = s.pedido.parte
        val dito = normalizeCommand(escrito)
        val pergunta = ehPergunta(escrito)
        // "Dinheiro" na hora de pagar, "muda pra pix" no resumo e pedido inteiro na montagem não são dúvidas: o que falta é ensinar o número.
        // "Para as 19h" não responde nenhuma das duas, e calar seria deixar o cliente esperando para as 19h.
        // "Cartão alelo" e "pago sexta" na hora de pagar também não: não são a opção Cartão nem Dinheiro, e quem sabe é a casa.
        val vale = (falaDeVale(dito) || falaDePagarDepois(dito)) && parte != Parte.MONTANDO
        val respondendo = !pergunta && !vale && (parte == Parte.PAGAMENTO || parte == Parte.RESUMO || (parte == Parte.MONTANDO && s.pedido.montagem.tela !in NAO_E_LISTA && (pedidoEmFrase(dito, loja) || naoAnotado(s, escrito, dito, ctx, loja) != null)))
        val resposta = if ((parte == Parte.TROCO && !vale) || (respondendo && !falaDeOutraHora(dito, loja) && !falaDeOutroDia(escrito) && !(parte == Parte.MONTANDO && falaDePromocao(dito, loja)))) null
            else duvida(s, escrito, dito, loja, soCurta = false).let { d ->
                // "Entregar na sexta" já no resumo: só a lista de bairros calaria sobre o dia.
                val outroDia = parte == Parte.RESUMO && s.softErrorCount < MAX_DUVIDAS && falaDeOutroDia(escrito) && TextosDaCasa.OUTRA_HORA !in d.orEmpty()
                if (outroDia) listOfNotNull(d, TextosDaCasa.OUTRA_HORA).joinToString("\n") else d
            }?.let { if (parte == Parte.RESUMO) it + CONTINUA_NO_RESUMO else it }
        fun responde(r: String) = aplicar(s, reexibir(s.pedido, ctx.habitual, loja).avisando(r), ctx, loja).contandoDuvida(s).copy(aviso = r.removeSuffix(CONTINUA_NO_RESUMO))
        // "Obrigada" depois de escolher o bairro não é a rua: a pergunta volta, com o mesmo teto das dúvidas.
        if (parte == Parte.ENDERECO && (ehCortesia(dito) || soConcorda(escrito)) && !soEmojiDeQueixa(dito) && s.softErrorCount < MAX_DUVIDAS) return aplicar(s, reexibir(s.pedido, ctx.habitual, loja), ctx, loja).contandoDuvida(s)
        // "Entregar amanhã às 19h" na observação: a cozinha prepararia hoje. A hora de hoje o motor anota, e avisa que não marca. Com restrição junto, o motor guarda a restrição e avisa.
        if (parte == Parte.OBSERVACAO && s.softErrorCount < MAX_DUVIDAS && falaDeOutroDia(escrito, loja) && !temRestricaoNaObservacao(escrito)) return responde("$RECADO_NAO_ANOTADO ${TextosDaCasa.OUTRA_HORA}")
        // "Aceita cartão?" não pode virar a rua da entrega; "Rua X, 120, ok?" pode.
        // "Pode entregar na portaria?" e "pode ser metade no pix e metade em dinheiro?" na observação são o próprio recado.
        // "Pode vir sem pimenta?" e "pode entregar sem cebola?" no passo do endereço vão ao papel sem sair da pergunta do endereço.
        val restricaoNoEndereco = parte == Parte.ENDERECO && perguntaDeRestricaoNoEndereco(escrito)
        val recado = restricaoNoEndereco || (parte == Parte.OBSERVACAO && (mexeNoPedido(normalizeCommand(escrito), loja) || repartePagamento(escrito) || temRestricaoNaObservacao(escrito) || (falaDeOutraHora(dito, loja) && !falaDeOutroDia(escrito) && (falaDeHora(escrito) || falaDeEncomenda(escrito)))))
        if ((parte == Parte.ENDERECO || parte == Parte.OBSERVACAO) && !recado && pergunta && escrito.none { it.isDigit() } && resposta != null) return if (queixa) pessoaSemAnotar(s, escrito) else responde(resposta)
        // "Rua das Flores" é a rua; "e uma coca" não. E na quantidade, "e duas cocas" não são duas pizzas.
        val outroPrato = if (s.softErrorCount < MAX_DUVIDAS && !queixa && !(parte == Parte.MONTANDO && TROCA_DE_ITEM.containsMatchIn(dito))) avisoDeOutroPrato(escrito, s.pedido, loja) else null
        val a = responder(s.pedido, input.baloes, ctx.habitual, loja)
        // "Strogonoff bem passado" fala do prato e é recado: o que já ia para o papel da cozinha continua indo.
        val vaiAoPapel = outroPrato != null && !soPedeOPrato(escrito, loja) && a is Andamento.Falar && guardarAFrase(s.pedido, a, input.baloes, ctx.habitual, loja).pedido.observacao != s.pedido.observacao
        val textoLivre = if (parte == Parte.ENDERECO) a.pedido.parte == Parte.CONFERE_ENDERECO else parte == Parte.MONTANDO && (s.pedido.montagem.tela == Tela.QUANTAS || s.pedido.montagem.tela == Tela.QUANTIDADE)
        // "2 marmitas, pix" já tem resposta: ela vale mais que o aviso.
        if (outroPrato != null && !vaiAoPapel && resposta == null && !(a is Andamento.Falar && a.duvida) && (textoLivre || (a is Andamento.Falar && !a.entendeu))) return responde(outroPrato)
        // "Coca" com o carrinho na tela: mostra o prato e pergunta, como na lista. Só o que foi achado de verdade; o resto segue como sempre.
        if (parte == Parte.MONTANDO && s.pedido.montagem.tela == Tela.CARRINHO && s.pedido.montagem.conferencia == null && a is Andamento.Falar && !a.entendeu &&
            s.softErrorCount < MAX_DUVIDAS && semOutroPedido(s, ctx) && achaPrato(escrito, loja)) procura(s, escrito, dito, ctx, loja, noMenu = true)?.let { return it }
        if (a is Andamento.Confirmado && ctx.resumoParado) {
            // "1" de uma hora depois: ele leu uma previsão que já passou. O resumo de agora conta o tempo de novo, e o "1" seguinte fecha.
            val tela = reexibir(s.pedido, ctx.habitual, loja)
            val aviso = TextosDaCasa.AINDA_NAO_ENVIADO.takeIf { tela is Andamento.Falar && tela.pedido.parte == Parte.RESUMO }
            return aplicar(s, tela.avisando(aviso), ctx, loja, chegou = true).copy(aviso = aviso)
        }
        if (a is Andamento.Confirmado && ctx.mudancaPorFazer && simQueTambemEEntendi(escrito)) {
            // "Troca o endereço", "para mudar, mande 4", "ok": ele entendeu, e o pedido sairia para o endereço velho.
            val tela = reexibir(s.pedido, ctx.habitual, loja)
            val aviso = TextosDaCasa.VALE_O_RESUMO.takeIf { tela is Andamento.Falar && tela.pedido.parte == Parte.RESUMO }
            return aplicar(s, tela.avisando(aviso), ctx, loja, chegou = true).copy(aviso = aviso)
        }
        if (a is Andamento.Confirmado) return OrderDecision.GravarPedido(s.copy(pedido = a.pedido).semErros())
        // "Quero mais uma marmita, a de ontem me fez mal": o motor viu a ordem e não anotou. A queixa junto dela não pode sumir.
        if (queixa && a.pedido.observacao == s.pedido.observacao) return pessoaSemAnotar(s, escrito)
        // "Aceita cartão?" no meio do pedido: responde e repete a pergunta de agora.
        // "Vou buscar" numa casa sem retirada já vem explicado pelo motor, e conta como não entendido.
        val semRetirada = a is Andamento.Falar && TextosDaCasa.SEM_RETIRADA in a.fala.avisos
        // Na observação e na conferência do endereço, o aviso do motor já explica ("R$ 1,00 não cobre", troco/pagamento): a resposta pronta sobre pagamento não toma o lugar dele.
        val explicado = semRetirada ||
            (a is Andamento.Falar && !vale && TextosDaCasa.ensinaADividir(a.fala.avisos)) ||
            (parte == Parte.CONFERE_ENDERECO && a is Andamento.Falar && TextosDaCasa.avisoDaConferencia(a.fala.avisos)) ||
            (parte == Parte.OBSERVACAO && a is Andamento.Falar && a.fala.avisos.isNotEmpty())
        fun guardar(a: Andamento) = if (a is Andamento.Falar && parte != Parte.OBSERVACAO && !soCumprimenta(dito)) guardarAFrase(s.pedido, a, input.baloes, ctx.habitual, loja, TextosDaCasa.NAO_ANOTEI.takeIf { emAndamento(ctx).isEmpty() }) else a
        fun guardado(g: Andamento.Falar): OrderDecision {
            // O troco dito junto fica só no papel, e ele precisa saber. A frase guardada no endereço vem sem aviso nenhum.
            val semTroco = citaTroco(escrito) && parte != Parte.TROCO && g.pedido.observacao != s.pedido.observacao
            val fala = if (semTroco) g.copy(fala = g.fala.copy(avisos = g.fala.avisos.dropLast(1) + listOfNotNull(g.fala.avisos.lastOrNull(), TROCO_NAO_ANOTADO).joinToString("\n"))) else g
            return aplicar(s, fala, ctx, loja).let { if (fala.entendeu || it.next.step != OrderStep.PEDIDO) it else it.copy(aviso = fala.fala.avisos.lastOrNull()) }
        }
        // "Pago no pix, minha sogra tem crohn": a resposta do pagamento não cala o resto.
        if (a is Andamento.Falar && !a.entendeu && !a.duvida && !pergunta && resposta != null && temParaOPapel(escrito, loja))
            guardar(a).let { if (it is Andamento.Falar && it.pedido.observacao != s.pedido.observacao) return guardado(it.copy(fala = it.fala.copy(avisos = it.fala.avisos.dropLast(1) + listOfNotNull(resposta, it.fala.avisos.lastOrNull()).joinToString("\n")))) }
        if (a is Andamento.Falar && !a.entendeu && !a.duvida && restricaoNoEndereco)
            guardar(a).let { if (it is Andamento.Falar && it.pedido.observacao != s.pedido.observacao) return guardado(it) }
        if (a is Andamento.Falar && (!a.entendeu || a.duvida) && resposta != null && !explicado) return responde(resposta)
        // O nome não está nesta lista: procura no cardápio inteiro. Só nas listas; em decisão, nunca.
        // "Tem x-bacon aí?" também: antes de "essa eu não sei responder", olha se é um prato.
        if (a is Andamento.Falar && !a.entendeu && (!a.duvida || TextosDaCasa.NAO_SEI in a.fala.avisos) && s.softErrorCount < MAX_DUVIDAS && semOutroPedido(s, ctx))
            procura(s, escrito, dito, ctx, loja, noMenu = false)?.let { return it }
        // "Requeijão?" não escolhe: conta no teto das dúvidas, e passado o teto vale como não entendido.
        if (a is Andamento.Falar && a.duvida) {
            val dentro = s.softErrorCount < MAX_DUVIDAS
            val r = aplicar(s, a.copy(entendeu = dentro), ctx, loja)
            return if (dentro) r.contandoDuvida(s).copy(aviso = a.fala.avisos.lastOrNull()) else r
        }
        // "Obrigada" depois da dúvida respondida não é erro. A tela volta (calar no resumo faria parecer pedido feito), com o mesmo teto.
        if (a is Andamento.Falar && !a.entendeu && soAgradece(normalizeCommand(escrito)) && s.softErrorCount < MAX_DUVIDAS) {
            // "Certo, obrigada" no resumo é de quem acha que já pediu. Vale a tela que vai sair: se a casa desligou o Pix, o 1 é outra coisa.
            val tela = reexibir(s.pedido, ctx.habitual, loja)
            return aplicar(s, tela.avisando(faltaNoResumo(tela, ctx, lembra = true)), ctx, loja).contandoDuvida(s)
        }
        // Escreveu o pedido na lista aberta: diz que não anotou. A primeira vez não é erro; insistindo, conta como não entendido.
        val naoAnotei = if (a is Andamento.Falar && !a.entendeu && parte == Parte.MONTANDO && s.pedido.montagem.tela !in NAO_E_LISTA) naoAnotado(s, escrito, dito, ctx, loja) else null
        // Junto da comida ele contou alguma coisa ("pra minha vó que tem gastrite"): isso vai ao papel.
        if (naoAnotei != null && pedidoComRecado(escrito, loja)) guardar(a).let { if (it is Andamento.Falar && it.pedido.observacao != s.pedido.observacao) return guardado(it) }
        if (a is Andamento.Falar && naoAnotei != null) {
            val primeira = s.softErrorCount == 0
            val r = aplicar(s, a.copy(fala = a.fala.copy(avisos = a.fala.avisos.dropLast(1) + naoAnotei), entendeu = primeira), ctx, loja)
            return (if (primeira) r.contandoDuvida(s) else r).copy(aviso = naoAnotei)
        }
        // Ninguém entendeu a frase: ela vai no recado do pedido, e ele lê isso agora.
        val guardou = guardar(a)
        if (guardou is Andamento.Falar && guardou != a) return guardado(guardou)
        // "Marmita mudou de R$ 22,00 para R$ 25,00" sai em cima da tela nova: se ele escrever antes, a resposta seguinte leva isso junto.
        val r = aplicar(s, a, ctx, loja).let { r -> if (a is Andamento.Falar && a.entendeu && r.next.step == OrderStep.PEDIDO) r.copy(aviso = a.fala.avisos.mapNotNull(::foraDestaTela).joinToString("\n").ifEmpty { null }) else r }
        // "1" e logo "3", ou "Av 7" e logo "120": se o próximo balão chegar antes desta resposta sair, os dois são uma resposta só.
        val entendeu = a !is Andamento.Falar || a.entendeu
        // Pergunta, correção do pedido e "não quero mais" não são pedaço da rua: o balão seguinte não se junta a eles.
        val pergunteiDeVolta = a is Andamento.Falar && naoEraPedacoDaRua(a.fala.avisos)
        val continua = if (parte == Parte.ENDERECO) !entendeu && !semRetirada && !pergunteiDeVolta && escrito.length < MAX_TEXTO && normalizeCommand(escrito).let { !ehCortesia(it) && !soSaudacao(it) } && conversaCurta(escrito) == null
            // "Sem cebola" e logo "e manda talher": o resumo ainda está saindo, e o segundo é da mesma observação.
            // O troco escrito ali também: o recado ou correção de troco que vem no balão seguinte se junta a ele.
            else if (parte == Parte.OBSERVACAO) a.pedido.observacao.let { it.isNotEmpty() && it != s.pedido.observacao } || a.pedido.trocoCents != s.pedido.trocoCents ||
                (a is Andamento.Falar && a.entendeu && a.pedido.parte == Parte.RESUMO && s.pedido.pagamento == Pagamento.DINHEIRO && citaTroco(escrito) && a.fala.avisos.isEmpty())
            else respostaAberta(s.pedido, input.baloes, loja.casa.umPorVez, entendeu)
        return if (continua && r.next.step == OrderStep.PEDIDO) r.copy(next = r.next.copy(balao = BalaoAnterior(s.pedido, input.baloes, s.invalidCount))) else r
    }

    /**
     * A pergunta do prato ou do fechamento ainda não saiu, e ele escreveu outra coisa: vale a resposta que ele leria com calma, desde que ela não
     * escolha nada por ele. "Sem cebola" vai no recado, "e uma coca" ele lê que não foi anotada, e "frango" não marca o sabor que ele nem leu.
     * Nunca conta como erro. `null`: só a pergunta.
     */
    private fun naPressa(s: OrderConversationState, input: OrderInput, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply? {
        val p = s.pedido
        val lista = ondeSoORecadoVale(p)
        if (!(perguntaQueEsperaNumero(p) || lista) || dito.none(Char::isLetter) || parseMenuNumber(dito) != null || loja.acabou(p)) return null
        val calma = noPedido(s, input, ctx.copy(screenUndelivered = false), loja) as? OrderDecision.Reply ?: return null
        if (calma.next.step != OrderStep.PEDIDO) return null
        val soRecado = calma.next.pedido.copy(observacao = p.observacao, observacaoTrazida = p.observacaoTrazida, comoVeio = p.comoVeio) == p
        val aviso = if (soRecado) calma.aviso ?: TextosDaCasa.NAO_SEI.takeIf { ehPergunta(input.text) } else avisoDeOpcaoSemLer(input.text).takeIf { p.parte == Parte.MONTANDO && (soNomeDoCardapio(dito, loja) || citaComida(dito, loja)) }
        // Recado guardado nunca some, nem depois de muitas dúvidas. Na lista e no carrinho, só ele: o resto espera a tela, como sempre.
        val guardou = soRecado && calma.next.pedido.observacao != p.observacao
        // Repetiu o recado que o pedido já tem: ele lê que vai, como leria com calma.
        val jaTem = soRecado && input.text.trim().let { it.isNotEmpty() && it in p.observacao }
        if (aviso == null || (!guardou && (lista && !jaTem || s.softErrorCount >= MAX_DUVIDAS))) return null
        val pedido = if (soRecado) calma.next.pedido else p
        val r = aplicar(s.copy(pedido = pedido), reexibir(pedido, ctx.habitual, loja).avisando(aviso), ctx, loja, chegou = true, efeitos = if (soRecado) calma.effects else emptyList())
        return if (r.next.step == OrderStep.PEDIDO) r.contandoDuvida(s).copy(aviso = aviso) else r
    }

    /** Nenhum pedido na casa, entregue, cancelado ou com Pix a devolver: a frase só pode ser do próximo. */
    private fun semOutroPedido(s: OrderConversationState, ctx: OrderTurnContext) = emAndamento(ctx).isEmpty() && entregueSemOutro(s, ctx) == null && ctx.cancelado == null && ctx.pixCancelado == null

    /** "Sem cebola e já paguei": vai ao papel, e quem confere o dinheiro é a casa. */
    private fun pagouEContaRestricao(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply? {
        if (!avisaQuePagou(dito) || !pedeCuidado(dito)) return null
        return passouMalNaObservacao(s, escrito, loja, TextosDaCasa.PESSOA).comOPixDoOutro(escrito, ctx)
    }

    /** "Já paguei" com um pedido ainda por confirmar só pode ser do outro, que já está com a casa. Não é a rua, nem observação, nem o pagamento deste. */
    private fun pagouOOutro(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno, recado: OrderInput? = null): OrderDecision.Reply? {
        if (!outroPix(ctx) || !avisaQuePagou(dito)) return null
        // Cancelar, reclamar e mudar é com uma pessoa. Repetir a mesma frase também, para dois robôs não conversarem sem fim.
        val naObservacao = s.step == OrderStep.PEDIDO && s.pedido.parte == Parte.OBSERVACAO
        val numero = pixDeQueFala(ctx)?.orderNumber
        if (PEDE_CANCELAR.containsMatchIn(dito) || naoPodeSumir(dito) || (!naObservacao && falaDeMudanca(dito)) || s.softErrorCount >= MAX_DUVIDAS) {
            val fala = numero?.let(TextosDaCasa::recado) ?: TextosDaCasa.PESSOA
            return pessoa(s, if (s.pedido.montagem.carrinho.isEmpty()) fala else TextosDaCasa.comOMontando(fala)).somando(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)))
        }
        // "Já paguei metade, a Maria paga o resto na entrega" também diz como este se paga: fora do papel, quem entrega leria que não há o que cobrar.
        if (naObservacao && recado != null && !ctx.screenUndelivered && !loja.acabou(s.pedido) && !falaDeOutroDia(recado.text) && divideEstePedido(recado.text, s.pedido.pagamento)) {
            val aviso = TextosDaCasa.avisouDoPix(numero, naObservacao = false)
            return aplicar(s, responder(s.pedido, recado.baloes, ctx.habitual, loja).avisando(aviso), ctx, loja).copy(aviso = aviso).somando(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)))
        }
        val r = avisandoDoPix(s, TextosDaCasa.avisouDoPix(numero, naObservacao), ctx, loja)
        return r.copy(next = r.next.copy(softErrorCount = s.softErrorCount + 1, invalidCount = s.invalidCount))
    }

    private fun numerosNoPix(ctx: OrderTurnContext) = abertosNoPix(ctx).map { it.orderNumber }.sorted()

    /** Fora do pedido ele pode querer pagar o que já confirmou: a chave sai, com dono, e a tela de agora volta. Casa fechada não tem tela a repetir. */
    private fun chaveComOutroGuardado(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        val aviso = TextosDaCasa.chaveComOutroGuardado(numerosNoPix(ctx), sanitizePixKeyForMessage(loja.pixChave))
        if (s.step != OrderStep.LGPD_CONFIRM && !atende(s, loja)) return OrderDecision.Reply(s, OrderReply.Texto(aviso))
        val r = comAviso(s, aviso, ctx, loja) { reexibir(s.pedido, ctx.habitual, loja).avisando(aviso) }
        return r.copy(next = r.next.copy(softErrorCount = s.softErrorCount, invalidCount = s.invalidCount))
    }

    /**
     * Ele tem outro pedido, já gravado, no Pix. Se este não vai no Pix, a chave que ele pede só pode ser a do outro. Se vai, a resposta diz de
     * qual pedido é cada chave. `null`: não há outro no Pix.
     */
    private fun chaveDoPedidoAberto(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno): String? {
        val p = s.pedido
        val numeros = numerosNoPix(ctx).ifEmpty { return null }
        val vaiNoPix = Pagamento.PIX in loja.pagamentos && (p.parte == Parte.PAGAMENTO || (p.parte != Parte.TROCO && p.pagamento == Pagamento.PIX))
        val chavePix = sanitizePixKeyForMessage(loja.pixChave)
        return if (vaiNoPix) TextosDaCasa.chaveDoNovo(numeros) else if (chavePix.isEmpty()) null else TextosDaCasa.chaveDoPedido(numeros, chavePix)
    }

    /**
     * Diz quando a chave Pix vem, ou o que vale para o outro pedido ([doAberto]), e repete a pergunta de agora. Tem o teto das dúvidas, e passado o
     * teto conta como não entendido: nunca vira observação.
     */
    private fun chaveVemDepois(s: OrderConversationState, doAberto: String?, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        val a = chavePix(s.pedido, ctx.habitual, loja, doAberto)
        if (a !is Andamento.Falar) return aplicar(s, a, ctx, loja)
        val dentro = s.softErrorCount < MAX_DUVIDAS
        val r = aplicar(s, a.copy(entendeu = dentro), ctx, loja, chegou = ctx.screenUndelivered)
        // Se esta resposta não sair a tempo, o aviso vai na próxima, que pode ser outra tela: sem o número da opção.
        val levar = doAberto ?: a.fala.avisos.last().substringBefore(" Para ").takeIf { a.pedido.parte != Parte.RESUMO || a.pedido.pagamento == Pagamento.PIX || Pagamento.PIX !in loja.pagamentos }
        return if (dentro) r.contandoDuvida(s).copy(aviso = levar) else r
    }

    /**
     * A única tradução do que o motor respondeu. [chegou]: o cliente acaba de entrar no pedido, por um número ou pelo nome; o que ele
     * mandar antes de ver a lista não escolhe nada nela.
     */
    private fun aplicar(
        s: OrderConversationState, a: Andamento, ctx: OrderTurnContext, loja: LojaNoTurno, chegou: Boolean = false, efeitos: List<OrderEffect> = emptyList(),
    ): OrderDecision.Reply {
        // Esvaziou o carrinho: o que ele escreveu no começo era daquele pedido. Na conferência o carrinho fica vazio só por um instante.
        val esvaziou = s.pedido.montagem.carrinho.isNotEmpty() && a.pedido.montagem.carrinho.isEmpty() && a.pedido.montagem.conferencia == null
        val com = s.copy(pedido = if (esvaziou) a.pedido.copy(fraseDoComeco = "") else a.pedido)
        return when (a) {
            is Andamento.Falar -> {
                val idade = a.pedido.parte == Parte.MONTANDO && a.pedido.montagem.tela == Tela.IDADE
                // O resumo e o endereço para conferir também precisam ter saído: ninguém confirma o que não recebeu.
                // Pergunta nova também: o "1" repetido depois da cerveja não pode dizer "tenho 18 anos" a uma pergunta que ainda nem saiu.
                val segura = chegou || a.refeita || outraPergunta(s, a.pedido) || idade || a.pedido.parte == Parte.RESUMO || a.pedido.parte == Parte.CONFERE_ENDERECO
                // Tela repetida exatamente igual (sem mudar parte, tela, etapa nem opções, e fora dos passos que exigem leitura nova):
                // permite ao coordenador manter o screenOutboxId da original já enviada (SENT) sem reiniciar a espera de 2 s.
                val mesma = chegou && !a.refeita && s.step == OrderStep.PEDIDO && !idade &&
                    a.pedido.parte != Parte.RESUMO && a.pedido.parte != Parte.CONFERE_ENDERECO &&
                    a.pedido.parte == s.pedido.parte &&
                    a.pedido.montagem.tela == s.pedido.montagem.tela &&
                    a.pedido.montagem.etapaId == s.pedido.montagem.etapaId &&
                    a.pedido.mostrados == s.pedido.mostrados &&
                    a.pedido.montagem.mostrados == s.pedido.montagem.mostrados
                val fala = OrderReply.Texto(texto(a.fala))
                if (a.entendeu) OrderDecision.Reply(com.vai(OrderStep.PEDIDO), fala, efeitos, menuRebuilt = segura, mesmaTela = mesma)
                else naoEntendeu(com, ctx) { OrderDecision.Reply(it.copy(step = OrderStep.PEDIDO), fala, menuRebuilt = segura, mesmaTela = mesma) }
            }
            is Andamento.Menu -> menu(com.copy(pedido = com.pedido.deVoltaAoMenu()), ctx, loja).somando(efeitos)
            is Andamento.NadaAVenda ->
                (if (loja.recebendo) menu(com, ctx, loja, a.avisos + TextosDaCasa.nadaAVenda(loja)) else fechada(com, ctx, loja, a.avisos.joinToString(" ").ifEmpty { null })).somando(efeitos)
            is Andamento.Parada -> fechada(com, ctx, loja).somando(efeitos)
            is Andamento.ChamarPessoa -> pessoa(com, if (com.pedido.montagem.carrinho.isEmpty()) TextosDaCasa.PESSOA_ANOTA else TextosDaCasa.SO_PESSOA).somando(efeitos)
            is Andamento.Confirmado -> error("confirmação só sai de noPedido")
        }
    }

    /** Endereço e observação ficam de fora: quem manda a rua antes de o robô pedir escreveu a rua mesmo, e não um número de outra tela. */
    private fun outraPergunta(antes: OrderConversationState, agora: Pedido): Boolean = agora.parte != Parte.ENDERECO && agora.parte != Parte.OBSERVACAO &&
        antes.step == OrderStep.PEDIDO && antes.pedido.let { it.parte != agora.parte || it.montagem.tela != agora.montagem.tela || it.montagem.etapaId != agora.montagem.etapaId }

    // ---- Casa fechada ou em pausa

    /** Aberta, ou ele tem um carrinho que ainda cabe nos 15 minutos depois do fim do turno. */
    private fun atende(s: OrderConversationState, loja: LojaNoTurno) = loja.recebendo || loja.aindaFecha(s.pedido)

    private fun avisoFechadaCalado(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno): Boolean {
        val agora = loja.agora.toEpochMilli()
        val ate = s.closedNoticeUntil
        return ate != null && agora < ate && ate - agora <= JANELA_FECHADA_MS + FUTURE_GENERATION_TOLERANCE_MS && ctx.closedNoticeDelivered
    }

    private fun fimFechada(loja: LojaNoTurno): Long {
        val agora = loja.agora.toEpochMilli()
        val volta = (loja.voltaAs ?: loja.casa.momento.proxima?.aceitaDe)?.toEpochMilli()?.takeIf { it > agora }
        return minOf(agora + JANELA_FECHADA_MS, volta ?: Long.MAX_VALUE)
    }

    private fun OrderDecision.Reply.comAvisoDeFechada(loja: LojaNoTurno) = copy(
        next = next.copy(closedNoticeUntil = fimFechada(loja), closedNoticeOutboxId = null),
        closedNoticeIssued = true,
    )

    /** Dúvida com a casa fechada: manda resposta + aviso uma vez, e na segunda só a resposta (com teto). */
    private fun duvidaFechada(s: OrderConversationState, resposta: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply =
        if (avisoFechadaCalado(s, ctx, loja)) s.copy(pedido = s.pedido.guardado()).vai(OrderStep.START).diz(resposta).contandoDuvida(s)
        else fechada(s, ctx, loja, semHorario(resposta, loja)).contandoDuvida(s).copy(aviso = resposta)

    /** O aviso de fechada já diz quando abre: a mesma linha duas vezes na mesma mensagem parece defeito. */
    private fun semHorario(resposta: String, loja: LojaNoTurno): String? {
        val horario = (horarioDaCasa(loja)?.lines().orEmpty() + if (loja.casa.voltaMarcada) TextosDaCasa.fechada(loja, guardado = false).lines() else emptyList()).map(Estilo::semEnfeite).toSet()
        return resposta.lines().filterNot { Estilo.semEnfeite(it) in horario }.ifEmpty { null }?.joinToString("\n")
    }

    /** Dúvida antes do nome: com a casa fechada junta o aviso único de fechada e segue pedindo o nome. */
    private fun duvidaSemNome(s: OrderConversationState, resposta: String, ctx: OrderTurnContext, loja: LojaNoTurno, boasVindas: Boolean): OrderDecision.Reply {
        val avisarFechada = !atende(s, loja) && !avisoFechadaCalado(s, ctx, loja)
        val texto = if (avisarFechada) listOfNotNull(semHorario(resposta, loja), TextosDaCasa.fechada(loja, guardado = false)).joinToString("\n\n") else resposta
        val base = if (boasVindas) pergunta(s, ctx, texto).contandoDuvida(s)
            else s.diz("$texto\n\n${TextosDaCasa.QUAL_NOME}").contandoDuvida(s).copy(aviso = resposta)
        return if (avisarFechada) base.comAvisoDeFechada(loja) else base
    }

    /**
     * "Que horas abre?" antes do nome, com a casa fora do horário: não há resposta pronta, e a pergunta virava "Não entendi seu nome" até
     * chamar a casa fechada. Quem responde é o aviso de fechada, mesmo que já tenha saído, com o teto das dúvidas.
     */
    private fun horaSemNome(s: OrderConversationState, escrito: String, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno, boasVindas: Boolean): OrderDecision.Reply? {
        val longa = escrito.trim().length > MAX_DUVIDA_CARACTERES || escrito.lines().count { it.isNotBlank() } > MAX_DUVIDA_LINHAS
        if (atende(s, loja) || longa || s.softErrorCount >= MAX_DUVIDAS || !perguntaDeHorario(dito, loja)) return null
        val texto = TextosDaCasa.fechada(loja, guardado = false)
        val base = if (boasVindas) pergunta(s, ctx, texto) else s.diz("$texto\n\n${TextosDaCasa.QUAL_NOME}")
        return base.contandoDuvida(s).comAvisoDeFechada(loja)
    }

    /**
     * Uma vez por hora no máximo, e nunca de novo antes da reabertura: outro robô do outro lado não vira laço. Com [saudacao] é resposta
     * a algo que ele acabou de fazer e sai sempre. O pedido fica guardado.
     * Fim além da janela só existe com o relógio adiantado e depois corrigido: esse não cala.
     */
    private fun fechada(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno, saudacao: String? = null): OrderDecision.Reply {
        val parado = s.copy(pedido = s.pedido.guardado()).vai(OrderStep.START)
        // Mensagem calada não zera o teto das dúvidas: outro robô intercalando "oi" e "horário" não passa do limite.
        // A notícia de um pedido cancelado sai mesmo assim: é outra coisa, e vai uma vez só.
        if (saudacao == null && avisoFechadaCalado(s, ctx, loja)) return OrderDecision.Reply(parado.copy(softErrorCount = s.softErrorCount), reply = noticia(ctx)?.let { OrderReply.Texto(it) })
        return OrderDecision.Reply(
            next = parado,
            reply = OrderReply.Texto(TextosDaCasa.fechada(loja, guardado = parado.pedido.montagem.carrinho.isNotEmpty(), saudacao = saudacao, pedidoNaCasa = emAndamento(ctx).isNotEmpty(), emDia = emAndamento(ctx).none { atrasado(it, loja) })),
        ).comAvisoDeFechada(loja)
    }

    /** O entregue há pouco que ainda é o assunto: sem outro pedido aberto nem carrinho começado. */
    private fun entregueSemOutro(s: OrderConversationState, ctx: OrderTurnContext): Order? =
        ctx.lastOrder?.order?.takeIf { s.pedido.montagem.carrinho.isEmpty() && emAndamento(ctx).isEmpty() && entregueRecente(ctx) }

    /** Último pedido do cliente entregue há menos de 4 horas, sem cancelamento mais recente. */
    private fun entregueRecente(ctx: OrderTurnContext): Boolean {
        if (ctx.cancelado != null) return false
        return ctx.lastOrder?.order?.let { entregueHaPouco(it, ctx.now) } == true
    }

    // ---- Meu pedido, pessoa, apagar

    /** Do mais novo para o mais antigo. O que a casa esqueceu de encerrar ontem não é mais assunto: ninguém pergunta "cadê?" dele. */
    private fun emAndamento(ctx: OrderTurnContext): List<Order> = OpenOrderPolicy.countingOpenOrders(ctx.openOrders, ctx.now)

    private fun prontoParaRetirar(ctx: OrderTurnContext): Order? = emAndamento(ctx).firstOrNull { it.status == OrderStatus.OUT_FOR_DELIVERY && it.recebimento == Recebimento.RETIRADA }

    private fun meuPedido(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno, doPix: Boolean = false): OrderDecision.Reply {
        val abertos = emAndamento(ctx)
        val noMeio = s.step == OrderStep.PEDIDO || s.step == OrderStep.LGPD_CONFIRM || s.step == OrderStep.ASK_NAME
        val nada = entregueSemOutro(s, ctx)?.takeUnless { noMeio }?.let { TextosDaCasa.entregue(it.orderNumber) }
            ?: ctx.cancelado?.let(::foiCancelado) ?: TextosDaCasa.SEM_PEDIDO
        // Com dois pedidos e um cancelado há pouco, falar só do aberto deixaria ele esperando os dois.
        val cancelados = listOfNotNull(ctx.cancelado, ctx.ultimoCancelado, ctx.pixCancelado).filter { canceladoHaPouco(it, ctx.now) }.distinctBy { it.id }
        val situacoes = if (abertos.isEmpty()) listOf(nada) else situacoes(abertos, loja, doPix) + cancelados.map(::foiCancelado)
        val limpo = s.semErros()
        // Quem pergunta depois da hora prometida não recebe só a situação: a casa é chamada. No meio de outro pedido, quem decide é ele.
        val passou = abertos.any { atrasado(it, loja) }
        if (passou && !noMeio) return pessoa(s, TextosDaCasa.atrasado(situacoes.joinToString("\n\n")))
        val linhas = if (passou) situacoes + CHAMAR_A_CASA else situacoes
        return when (s.step) {
            // No meio de algo, a pergunta continua valendo: a conversa não anda.
            OrderStep.PEDIDO, OrderStep.LGPD_CONFIRM -> OrderDecision.Reply(limpo, OrderReply.Texto((linhas + CONTINUE).joinToString("\n\n")), aviso = linhas.joinToString("\n\n"))
            OrderStep.ASK_NAME -> OrderDecision.Reply(limpo, OrderReply.Texto((linhas + TextosDaCasa.QUAL_NOME).joinToString("\n\n")))
            else -> when {
                !ctx.customer.nameConfirmed -> pergunta(s, ctx)
                // "Estamos fechados" logo abaixo da situação faria parecer que o pedido dele também parou.
                !atende(s, loja) && abertos.isNotEmpty() -> s.copy(pedido = s.pedido.guardado()).vai(OrderStep.START)
                    .diz(linhas.joinToString("\n\n") + "\n\n" + TextosDaCasa.pedidoContinua(loja, paraRetirar = prontoParaRetirar(ctx) != null, guardado = s.pedido.montagem.carrinho.isNotEmpty()))
                    // Marca o aviso para o balão seguinte não sumir atrás dele. Não abre a hora de silêncio: aqui não vai quando a casa volta.
                    .copy(closedNoticeIssued = true)
                !atende(s, loja) -> fechada(s, ctx, loja, linhas.joinToString("\n\n"))
                else -> menu(limpo, ctx, loja, listOf(linhas.joinToString("\n\n")))
            }
        }
    }

    private fun foiCancelado(o: Order): String =
        listOfNotNull(TextosDaCasa.cancelado(o.orderNumber), TextosDaCasa.PIX_A_DEVOLVER.takeIf { o.temParteNoPix }).joinToString("\n")

    private fun situacoes(abertos: List<Order>, loja: LojaNoTurno, doPix: Boolean = false): List<String> = abertos.take(MAX_PEDIDOS).map { situacao(it, loja, doPix) } +
        (if (abertos.size > MAX_PEDIDOS) listOf("E mais ${abertos.size - MAX_PEDIDOS} em andamento.") else emptyList())

    /** "Que horas vocês fecham?" de quem espera um pedido atrasado: o horário, a situação e como chamar a casa. Sem calar o robô. */
    private fun horarioComAtraso(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        val resposta = respostaDaCasa(dito, loja)
        val doPedido = situacoes(emAndamento(ctx), loja) + CHAMAR_A_CASA
        if (atende(s, loja)) return menu(s, ctx, loja, listOf((listOfNotNull(resposta) + doPedido).joinToString("\n\n"))).contandoDuvida(s)
        val parado = s.copy(pedido = s.pedido.guardado()).vai(OrderStep.START)
        val aviso = TextosDaCasa.fechada(loja, guardado = parado.pedido.montagem.carrinho.isNotEmpty(), pedidoNaCasa = true, emDia = false)
        return parado.diz((listOfNotNull(resposta?.let { semHorario(it, loja) }, aviso) + doPedido).joinToString("\n\n")).comAvisoDeFechada(loja).contandoDuvida(s)
    }

    /** Quem já saiu para entregar e não chegou na hora também está atrasado. O que está pronto para retirar espera por ele, e não pela casa. */
    private fun aCasaDeve(o: Order): Boolean =
        o.status == OrderStatus.NEW || o.status == OrderStatus.ACCEPTED || (o.status == OrderStatus.OUT_FOR_DELIVERY && o.recebimento == Recebimento.ENTREGA)

    /** [ateHaPouco]: passou da hora prometida, mas não há mais de [RECADO_NO_ATRASO_MS]. */
    private fun atrasado(o: Order, loja: LojaNoTurno, ateHaPouco: Boolean = false): Boolean {
        val passouMs = loja.agora.toEpochMilli() - (o.previsaoAte ?: return false)
        return aCasaDeve(o) && passouMs > 0 && (!ateHaPouco || passouMs <= RECADO_NO_ATRASO_MS)
    }

    /** Num pedido no Pix, ou quando ele acabou de falar do pagamento ([doPix]), "Recebido" se leria como "Pix recebido". */
    private fun situacao(o: Order, loja: LojaNoTurno, doPix: Boolean = false): String {
        val onde = when (o.status) {
            OrderStatus.NEW -> if (doPix || o.temParteNoPix) "Seu pedido está com a casa." else "Recebido. A casa vai conferir."
            OrderStatus.ACCEPTED -> "Em preparo."
            OrderStatus.OUT_FOR_DELIVERY -> if (o.recebimento == Recebimento.RETIRADA) "Pronto para retirar." else "Saiu para entrega."
            OrderStatus.DELIVERED -> "Entregue."
            OrderStatus.CANCELLED -> "Cancelado."
        }
        val como = if (o.formasDivididas.isNotEmpty()) "pagamento dividido" else when (o.paymentMethod) { PaymentMethod.PIX -> "Pix"; PaymentMethod.CARD -> "cartão"; PaymentMethod.CASH -> "dinheiro" }
        val quando = when {
            atrasado(o, loja) -> "\nPassou da hora prevista."
            o.previsaoAte != null && aCasaDeve(o) -> "\n${Estilo.HORA} Previsão: ${faixa(o.previsaoDe?.let(Instant::ofEpochMilli), Instant.ofEpochMilli(o.previsaoAte), loja.casa.fuso)}."
            else -> ""
        }
        return Estilo.titulo("Pedido #${o.orderNumber}", Estilo.PEDIDO) + "\n$onde$quando\n*Total: ${reais(o.totalCents)}*, $como"
    }

    /** Sempre HUMAN, inclusive quando o robô desiste: é a espera que aceita o "0", lembra o cliente e acaba sozinha. */
    private fun pessoa(s: OrderConversationState, fala: String): OrderDecision.Reply =
        s.copy(pedido = s.pedido.guardado(), emMontagem = s.step == OrderStep.PEDIDO).vai(OrderStep.HANDOFF).diz(fala, listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)))

    /** O que lê quem fala de saúde: o SAMU é para o que aconteceu ou está acontecendo, e não para "castanha me dá coceira". */
    private fun falaDeSaude(escrito: String, loja: LojaNoTurno): String =
        if (adoeceu(normalizeCommand(escrito), loja.casa.cardapio) && !contaOCostume(escrito)) TextosDaCasa.PASSOU_MAL else TextosDaCasa.ALERGIA

    /**
     * Quem passou mal. Montando o pedido, o que chama a casa por saúde vai também ao papel, cite ou não a comida: "vovó engasga fácil" é da cozinha. Só a
     * frase de dinheiro sem comida fica de fora, e ele lê que não foi anotada.
     */
    private fun doente(s: OrderConversationState, escrito: String, loja: LojaNoTurno): OrderDecision.Reply {
        val fala = falaDeSaude(escrito, loja)
        if (s.step != OrderStep.PEDIDO) return pessoa(s, fala)
        return if (citaComida(normalizeCommand(escrito)) || !falaDeDinheiro(s, escrito, loja)) passouMalNaObservacao(s, escrito, loja, fala) else pessoaSemAnotar(s, escrito, fala)
    }

    /** A frase de saúde que cita comida nunca é cortada nem deixada de fora: perder a restrição é pior do que o papel falar de dinheiro. */
    private fun citaComida(dito: String): Boolean = citaAlimento(dito) || TIRA_DO_PRATO.containsMatchIn(dito)

    /** Diz que pagou, quer o dinheiro de volta ou cita outra forma de pagar que não a deste pedido. */
    private fun falaDeDinheiro(s: OrderConversationState, escrito: String, loja: LojaNoTurno): Boolean = normalizeCommand(escrito).let { dito ->
        avisaQuePagou(dito) || AssuntoGrave.DINHEIRO in assuntosGraves(dito, loja.casa.cardapio) || (s.pedido.pagamento?.let(::listOf) ?: Pagamento.entries).any { pagamentoDividido(escrito, it).isNotEmpty() }
    }

    /** Chama a pessoa e guarda a afirmação no recado do pedido que ele monta, ou do que vai montar ([alergiaNoPedido]). */
    private fun alergia(s: OrderConversationState, escrito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        val fala = falaDeSaude(escrito, loja); val dito = normalizeCommand(escrito); val cardapio = loja.casa.cardapio
        // "Quero mais uma marmita, ovo me dá bolinhas na pele": contada só pelo que faz e com uma ordem junto, a casa resolve.
        if (s.step == OrderStep.PEDIDO && !ALERGIA_DITA.containsMatchIn(dito) && !falaDeRestricao(dito, cardapio) && daUmaOrdem(s.pedido, escrito, cardapio)) return pessoaSemAnotar(s, escrito, fala)
        val (pedido, avisos) = alergiaNoPedido(s, escrito, loja, semPedidoNaCasa = emAndamento(ctx).isEmpty()) ?: return pessoa(s, fala)
        return pessoa(s.copy(pedido = pedido, alergiaEm = loja.agora.toEpochMilli()), (avisos + fala).joinToString("\n\n"))
    }

    /** Este pedido ainda não foi confirmado: quem já pagou fala do outro, no Pix aberto ou no que a casa cancelou. */
    private fun falaDoPixDeOutro(escrito: String, ctx: OrderTurnContext): Boolean = (ctx.pixCancelado != null || outroPix(ctx)) && avisaQuePagou(normalizeCommand(escrito))

    /** Alergia ou queixa junto de "já paguei o outro": a casa também confere o Pix. */
    private fun OrderDecision.Reply.comOPixDoOutro(escrito: String, ctx: OrderTurnContext): OrderDecision.Reply =
        if (outroPix(ctx) && avisaQuePagou(normalizeCommand(escrito))) somando(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT))) else this

    /** Chama a casa e diz que a frase da observação não ficou no pedido: o "sem camarão" que veio nela sumiria sem ninguém contar. */
    private fun pessoaSemAnotar(s: OrderConversationState, escrito: String, fala: String = TextosDaCasa.PESSOA): OrderDecision.Reply =
        pessoa(s, if (escrito.trim() in s.pedido.observacao) fala else "$RECADO_NAO_ANOTADO ${fala.removePrefix("Certo! ")}" + (if (fala == TextosDaCasa.PASSOU_MAL || fala == TextosDaCasa.ALERGIA) "\n\n$COMO_DIZER_A_RESTRICAO" else ""))

    /**
     * Ele escreveu que quer uma pessoa. No endereço, frase que dá um lugar é o endereço ("clínica Sorriso, falar com a gerente"), menos com
     * "quero falar com um atendente, não acho o bairro". E pergunta que o robô sabe responder ("moça me responde,
     * vocês aceitam cartão?") tem a resposta, se ele não pediu a pessoa com todas as letras.
     */
    private fun querGente(s: OrderConversationState, escrito: String, dito: String, loja: LojaNoTurno): Boolean = pedeGente(dito) && if (pedeSocorro(dito)) !socorroENome(s, dito, loja) else
        !(s.step == OrderStep.PEDIDO && s.pedido.parte == Parte.ENDERECO && !querFalarComGente(dito) && daUmLugar(dito.replace("da casa", " "))) &&
        (pedeGenteComTodasAsLetras(dito) || !ehPergunta(escrito) || respostaDaCasa(dito, loja) == null)

    /** "Socorro" é nome de gente e de bairro: quando o robô acabou de perguntar isso, é a resposta. */
    private fun socorroENome(s: OrderConversationState, dito: String, loja: LojaNoTurno): Boolean = when {
        s.step == OrderStep.ASK_NAME -> SOCORRO_DE_NOME.matches(dito)
        s.step == OrderStep.PEDIDO && s.pedido.parte == Parte.BAIRRO -> SOCORRO_DE_NOME.matches(dito) && loja.bairros.any { "socorro" in normalizeCommand(it.nome) }
        else -> false
    }

    /**
     * Na observação a frase também fica no papel: "sem cebola, e me liga por favor" traz um recado que a cozinha precisa ler. "Passei mal, quero
     * falar com alguém" chega aqui só na observação, e lê do SAMU como em qualquer passo.
     */
    private fun chamaGente(s: OrderConversationState, escrito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        // Montando, a restrição dita junto ("chama o gerente, tenho crohn") também vai ao papel.
        if (!naObservacao(s) && !((s.step == OrderStep.PEDIDO || ((s.step == OrderStep.MAIN_MENU || s.step == OrderStep.START) && semOutroPedido(s, ctx))) && pedeCuidado(normalizeCommand(escrito)))) return pessoa(s, TextosDaCasa.PESSOA)
        val fala = if (adoeceu(normalizeCommand(escrito), loja.casa.cardapio)) falaDeSaude(escrito, loja) else TextosDaCasa.PESSOA
        return if (falaDoPixDeOutro(escrito, ctx)) pessoaSemAnotar(s, escrito, fala).comOPixDoOutro(escrito, ctx) else passouMalNaObservacao(s, escrito, loja, fala)
    }

    /** Quem passou mal, ou achou um bicho na comida, com o pedido em montagem: chama a casa e guarda a frase no recado, como a alergia. Com uma ordem junto não guarda: a casa resolve. */
    private fun passouMalNaObservacao(s: OrderConversationState, escrito: String, loja: LojaNoTurno, fala: String): OrderDecision.Reply {
        val cardapio = loja.casa.cardapio
        if (daUmaOrdem(s.pedido, escrito, cardapio)) return pessoaSemAnotar(s, escrito, fala)
        val (pedido, avisos) = guardaSaude(s, escrito, loja, RECADO_CORTADO) { trecho -> normalizeCommand(trecho).let { adoeceu(it, cardapio) || comidaFezMal(it, cardapio) || falaDeAlergia(it, cardapio) } }
        return pessoa(s.copy(pedido = pedido), (avisos + fala).joinToString("\n\n"))
    }

    private fun apagar(s: OrderConversationState, dito: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply = when {
        // A pergunta não saiu: o "1" era para outra tela.
        ctx.screenUndelivered -> s.diz(TextosDaCasa.APAGAR, segura = true)
        dito == "1" -> OrderDecision.Reply(
            next = OrderConversationState(orderKey = novaChave()),
            reply = OrderReply.LgpdDeleted(openOrderNumber = latestOpenOrder(ctx.openOrders)?.orderNumber, falarComACasa = true),
            effects = listOf(OrderEffect.EraseCustomer),
        )
        dito == "2" ->
            if (ctx.customer.nameConfirmed && !atende(s, loja)) fechada(s, ctx, loja, TextosDaCasa.NAO_APAGUEI)
            // O "2" tocado duas vezes não pode pedir "Repetir o último" num menu que ele ainda não viu.
            else menu(s, ctx, loja, listOf(TextosDaCasa.NAO_APAGUEI)).copy(menuRebuilt = true)
        else -> naoEntendeu(s, ctx) { it.diz(TextosDaCasa.APAGAR, segura = true) }
    }

    // ---- Áudio, foto e localização

    private fun midia(s: OrderConversationState, input: OrderInput, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        val tipo = input.mediaKind
        if (tipo == MediaKind.LOCATION) return local(s, ctx, loja)
        if (tipo == MediaKind.STICKER) return figurinha(s, ctx, loja)
        val parado = s.step == OrderStep.START || s.step == OrderStep.MAIN_MENU || s.step == OrderStep.COMPLETE
        val pix = if (tipo in COMPROVANTES) pixDoComprovante(s, ctx) else null
        if (parado && tipo in COMPROVANTES) {
            // O robô não vê a foto, mas lê a legenda: "olha como chegou fria", "comprovante, e sem cebola por favor".
            val legenda = normalizeCommand(input.text)
            val recado = if (tipo == MediaKind.IMAGE_WITH_CAPTION && querMexerNoPedido(legenda)) sobreOPedido(s, legenda, emAndamento(ctx).firstOrNull(), ctx, loja) else null
            // O recado veio com uma compra: a foto e ele vão juntos para uma pessoa. Abrir a compra aqui deixaria um dos dois sem aviso.
            if (pix != null && recado != null && recado.next.step != OrderStep.HANDOFF && OrderEffect.MarkAttention(AttentionReason.HUMAN) in recado.effects)
                return recado(s, ctx).somando(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)))
            if (recado?.next?.step == OrderStep.HANDOFF) return if (pix == null) recado else recado.somando(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)))
            if (pix != null) return OrderDecision.Reply(
                s.semErros(), OrderReply.Texto(reciboDoPix(pix, tipo, ctx), comprovanteDe = pix.orderNumber), listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)),
            )
        }
        // "O pix, e tira a cebola": o robô não leu a legenda, e dizer só "recebi" faria o cliente achar que valeu. Segue como toda foto.
        if (pix != null) normalizeCommand(input.text).let { if (queixaDeOutroPedido(it) || !querMexerNoPedido(it)) return pixNoMeioDoPedido(s, it, tipo, pix, ctx, loja) }
        // O comprovante de um pedido que a casa cancelou é dinheiro a devolver: quem vê é uma pessoa.
        // Vale também montando outro pedido, que ainda não tem o que pagar.
        // Com outro Pix aberto a foto pode ser dele, e a casa procura o comprovante no cartão do pedido.
        if (tipo in COMPROVANTES && ctx.pixCancelado != null)
            return avisaDoPixADevolver(s, ctx, TextosDaCasa::imagemDoCancelado).somando(if (outroPix(ctx)) listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)) else emptyList())
        val avisa = listOf(OrderEffect.MarkAttention(if (pix != null) AttentionReason.PIX_RECEIPT else AttentionReason.MEDIA))
        // Casa fechada: vale o aviso único, e áudio não conta como erro. A casa fica sabendo que chegou.
        if (parado && ctx.customer.nameConfirmed && !atende(s, loja)) return fechada(s, ctx, loja).somando(avisa)
        // O primeiro áudio não conta no limite anti-laço: só do segundo em diante o silêncio viria, e a desistência entra no lugar dele.
        if ((ctx.ultimoErro && s.mediaCount >= 1) || s.invalidCount + 1 >= MAX_ERROS) return pessoa(s, TextosDaCasa.DESISTI)
        val r = comAviso(s, TextosDaCasa.MIDIA, ctx, loja) { reexibir(s.pedido, ctx.habitual, loja).avisando(TextosDaCasa.MIDIA) }
        return r.somando(avisa).copy(
            next = r.next.copy(invalidCount = s.invalidCount + 1, mediaCount = s.mediaCount + 1),
            unrecognizedInput = s.mediaCount >= 1,
            aviso = TextosDaCasa.MIDIA,
        )
    }

    /**
     * O pedido Pix aberto de que a foto deve ser o comprovante: antes o que a casa ainda não mandou. Quem tem um Pix cancelado a receber
     * de volta pode estar falando dele: com o pedido na rua, ou com outro começado, quem decide é uma pessoa.
     */
    private fun pixDoComprovante(s: OrderConversationState, ctx: OrderTurnContext): Order? {
        val (daRua, daCasa) = abertosNoPix(ctx).partition { it.status == OrderStatus.OUT_FOR_DELIVERY }
        val parado = s.step == OrderStep.START || s.step == OrderStep.MAIN_MENU || s.step == OrderStep.COMPLETE
        // A foto que responde ao "se você já fez o Pix, responda aqui" é do cancelado, e não do que está aberto.
        return if (ctx.pixCancelado != null) daCasa.firstOrNull().takeIf { parado && s.pedido.montagem.carrinho.isEmpty() && !convidado(s, ctx) } else daCasa.firstOrNull() ?: daRua.firstOrNull()
    }

    /** Com o pedido na rua, a foto sem legenda pode ser da comida que chegou. */
    private fun reciboDoPix(o: Order, tipo: MediaKind, ctx: OrderTurnContext): String {
        val numero = pixDeQueFala(ctx)?.orderNumber
        return if (o.status == OrderStatus.OUT_FOR_DELIVERY) TextosDaCasa.comprovanteDoQueSaiu(numero, podeSerOutraCoisa = tipo == MediaKind.IMAGE) else TextosDaCasa.comprovante(numero)
    }

    /** A chave que deu erro é a da casa, e ninguém paga pedido cancelado: aqui ele não conta. */
    private fun recadoDoPix(ctx: OrderTurnContext) =
        abertosNoPix(ctx).singleOrNull()?.let { TextosDaCasa.recado(it.orderNumber) } ?: TextosDaCasa.PESSOA

    /** A foto do Pix com outro pedido em montagem: a pergunta de agora volta embaixo, e nada do que ele escolheu muda. */
    private fun pixNoMeioDoPedido(s: OrderConversationState, legenda: String, tipo: MediaKind, pix: Order, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        if (queixaDeOutroPedido(legenda)) return pessoa(s, TextosDaCasa.PESSOA).somando(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)))
        return avisandoDoPix(s, reciboDoPix(pix, tipo, ctx), ctx, loja)
    }

    /** Avisa a casa do Pix, diz [recibo] e repete a pergunta de agora. */
    private fun avisandoDoPix(s: OrderConversationState, recibo: String, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        // A casa fechou no meio: não há pergunta a repetir, e o aviso de fechada, se ainda não foi dado, vai embaixo do recibo.
        val r = if (s.step == OrderStep.PEDIDO && loja.acabou(s.pedido)) fechada(s, ctx, loja) else comAviso(s, recibo, ctx, loja) { reexibir(s.pedido, ctx.habitual, loja).avisando(recibo) }
        val fala = (r.reply as? OrderReply.Texto)?.corpo
        val comRecibo = when { fala == null -> recibo; recibo in fala -> fala; else -> "$recibo\n\n$fala" }
        return r.copy(reply = OrderReply.Texto(comRecibo), aviso = recibo).somando(listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)))
    }

    /** Figurinha quase sempre é um "obrigado": não toca o celular da casa, e fora de uma pergunta nem pede resposta. */
    private fun figurinha(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        val posEntrega = (s.step == OrderStep.START || s.step == OrderStep.MAIN_MENU || s.step == OrderStep.COMPLETE) && entregueSemOutro(s, ctx) != null
        if (s.step == OrderStep.COMPLETE || (s.step == OrderStep.MAIN_MENU && emAndamento(ctx).isNotEmpty()) || posEntrega) return OrderDecision.Reply(s, reply = null)
        if (s.step == OrderStep.START) return inicio(s, ctx, loja)
        if (s.invalidCount + 1 >= MAX_ERROS) return pessoa(s, TextosDaCasa.DESISTI)
        val r = comAviso(s, TextosDaCasa.FIGURINHA, ctx, loja) { reexibir(s.pedido, ctx.habitual, loja).avisando(TextosDaCasa.FIGURINHA) }
        return r.copy(next = r.next.copy(invalidCount = s.invalidCount + 1))
    }

    private fun local(s: OrderConversationState, ctx: OrderTurnContext, loja: LojaNoTurno): OrderDecision.Reply {
        // Logo depois de confirmar, o cliente costuma mandar o pino para a entrega: avisa a casa sem criar outro pedido nem mudar o endereço.
        // Vale também mais tarde, no menu ou no começo da conversa: sem outro carrinho começado, o pino é do pedido que já existe.
        if (s.step == OrderStep.COMPLETE || ((s.step == OrderStep.MAIN_MENU || s.step == OrderStep.START) && s.pedido.montagem.carrinho.isEmpty())) {
            val aberto = emAndamento(ctx).firstOrNull()
            if (aberto != null) return OrderDecision.Reply(
                next = s.semErros(),
                reply = OrderReply.Texto(TextosDaCasa.localizacaoDoPedido(aberto.orderNumber)),
                effects = buildList {
                    add(OrderEffect.MarkAttention(AttentionReason.MEDIA))
                    // Só pedido de entrega aberto recebe a marca do pino para o texto do entregador; retirada nunca.
                    if (aberto.recebimento == Recebimento.ENTREGA) add(OrderEffect.MarkOrderLocationPin(aberto.id))
                },
            )
        }
        val retirada = s.step == OrderStep.PEDIDO && s.pedido.recebimento == Recebimento.RETIRADA
        val aviso = if (retirada) LOCAL_RETIRADA else LOCAL
        val com = (if (retirada) s else s.copy(pedido = s.pedido.copy(temLocalizacao = true))).semErros()
        return comAviso(com, aviso, ctx, loja) { localizacao(s.pedido, ctx.habitual, loja) }.copy(aviso = aviso)
    }

    /** Repete a pergunta de agora com um aviso em cima. No pedido, quem repete é o motor, com o que está à venda agora. */
    private fun comAviso(s: OrderConversationState, aviso: String, ctx: OrderTurnContext, loja: LojaNoTurno, pedido: () -> Andamento): OrderDecision.Reply = when (s.step) {
        OrderStep.PEDIDO -> aplicar(s, pedido(), ctx, loja, chegou = ctx.screenUndelivered)
        OrderStep.LGPD_CONFIRM -> s.diz("$aviso\n\n${TextosDaCasa.APAGAR}", segura = ctx.screenUndelivered)
        OrderStep.ASK_NAME -> s.diz("$aviso\n\n${TextosDaCasa.QUAL_NOME}")
        else -> menu(s, ctx, loja, listOf(aviso))
    }

    // ---- Miudezas

    private fun naoEntendeu(s: OrderConversationState, ctx: OrderTurnContext, fala: (OrderConversationState) -> OrderDecision.Reply): OrderDecision.Reply {
        val erros = s.invalidCount + 1
        // No último erro antes do limite anti-laço, já desiste avisando a casa em vez de mandar resposta que seria calada.
        if (ctx.ultimoErro || erros >= MAX_ERROS) return pessoa(s, TextosDaCasa.DESISTI)
        return fala(s).let { it.copy(next = it.next.copy(invalidCount = erros), unrecognizedInput = true) }
    }

    private fun OrderConversationState.semErros() = copy(invalidCount = 0, mediaCount = 0, softErrorCount = 0)
    private fun OrderConversationState.vai(passo: OrderStep) = semErros().copy(step = passo)
    private fun OrderConversationState.comAvisoDe(s: OrderConversationState) = copy(closedNoticeUntil = s.closedNoticeUntil, closedNoticeOutboxId = s.closedNoticeOutboxId)
    private fun OrderConversationState.diz(fala: String, efeitos: List<OrderEffect> = emptyList(), segura: Boolean = false) =
        OrderDecision.Reply(this, OrderReply.Texto(fala), efeitos, menuRebuilt = segura)
    private fun OrderDecision.Reply.somando(efeitos: List<OrderEffect>) = copy(effects = efeitos + effects)

    private fun Andamento.avisando(aviso: String?): Andamento = when {
        aviso == null -> this
        this is Andamento.Falar -> copy(fala = fala.copy(avisos = listOf(aviso) + fala.avisos))
        this is Andamento.NadaAVenda -> copy(avisos = listOf(aviso) + avisos)
        else -> this
    }
    private fun Andamento.saudando(ola: String): Andamento = if (this is Andamento.Falar) copy(fala = fala.copy(saudacao = ola)) else avisando(ola)

    private companion object {
        const val JANELA_FECHADA_MS = 60L * 60_000L
        const val MAX_ERROS = 3
        const val MAX_PEDIDOS = 5
        const val MAX_DUVIDAS = 5
        const val MAX_DUVIDA_CARACTERES = 160
        const val MAX_DUVIDA_LINHAS = 6
        const val MAX_COPIA = 400
        private val CHEGA_SE_APRESENTANDO = Regex("\\b(?:aqui (?:e|eh)|quem fala|me chamo|meu nome|sou (?:a|o|eu))\\b")
        const val MAX_ANTES_DO_NOME = 4_000
        const val NAO_ENTENDI_O_MENU = "Não entendi. Responda só com o número."
        const val CONTINUE = "Para continuar, responda à última pergunta."
        const val FALTA_CONFIRMAR = "Falta confirmar o pedido: mande 1."
        const val CONTINUA_NO_RESUMO = "\nSeu pedido continua como está no resumo."
        const val LOCAL = "Recebi sua localização. Ela vai junto com o endereço."
        const val LOCAL_RETIRADA = "Este pedido é para retirar no local."
        /** Nestas telas a frase responde quantos são ou a idade, e o aviso da lista não cabe. */
        val NAO_E_LISTA = setOf(Tela.QUANTIDADE, Tela.QUANTAS, Tela.IDADE)
        val COMPROVANTES = setOf(MediaKind.IMAGE, MediaKind.IMAGE_WITH_CAPTION, MediaKind.DOCUMENT)
    }
}

/**
 * A conversa já falou em pagar este pedido: "manda a chave" pode ser a dele. Quem escolheu Pix e voltou do resumo para mudar o endereço ou um
 * item continua com o Pix escolhido, em qualquer tela, e o pedido continua sem estar gravado.
 */
internal fun faltaSoConfirmar(s: OrderConversationState): Boolean =
    s.step == OrderStep.PEDIDO && (s.pedido.parte in FALTA_SO_CONFIRMAR || s.pedido.pagamento == Pagamento.PIX)
/** No endereço também: "manda a chave" nunca é a rua, mesmo antes de escolher como pagar. */
internal fun ouveAChave(s: OrderConversationState): Boolean =
    faltaSoConfirmar(s) || (s.step == OrderStep.PEDIDO && (s.pedido.parte == Parte.ENDERECO || s.pedido.parte == Parte.CONFERE_ENDERECO))
/**
 * Tem itens escolhidos para pagar no Pix, ou está em "Como vai pagar?". Fora do pedido (no menu, com a casa fechada), estão guardados e não
 * foram enviados: sem pagamento escolhido, ele ainda pode achar que a chave é a deles. No troco ele já escolheu dinheiro: só pode ser a do outro.
 */
internal fun guardouNoPix(s: OrderConversationState): Boolean = s.pedido.montagem.carrinho.isNotEmpty() &&
    (s.pedido.pagamento == Pagamento.PIX || (s.pedido.pagamento == null && (s.step != OrderStep.PEDIDO || s.pedido.parte == Parte.PAGAMENTO)))

private val ESPACOS_DO_TEXTO = Regex("\\s+")

/** Onde a comida ainda não está na tela. */
private val ANTES_DA_LISTA = setOf(OrderStep.START, OrderStep.ASK_NAME, OrderStep.MAIN_MENU)

private val FALTA_SO_CONFIRMAR = setOf(Parte.PAGAMENTO, Parte.TROCO, Parte.RESUMO, Parte.OBSERVACAO)

/**
 * Sai da pergunta pela metade; carrinho, endereço, pagamento e observação ficam. "Entregar" sem bairro e "com troco" sem o valor são escolhas
 * que não chegaram ao fim: quem voltou por ter apertado errado precisa poder escolher de novo.
 */
internal fun Pedido.guardado(): Pedido {
    val semBairro = recebimento == Recebimento.ENTREGA && bairroId == null
    val semValor = comTroco && trocoCents == null
    return copy(
        montagem = montagem.semPendencia(), parte = Parte.MONTANDO, mostrados = emptyList(), pagina = 0,
        recebimento = if (semBairro) null else recebimento, pagamento = if (semValor) null else pagamento, comTroco = comTroco && !semValor,
    )
}

/** Saiu com 0 na pergunta do endereço: pode ter apertado o bairro errado, ou preferir buscar. Volta a poder escolher os dois. */
internal fun Pedido.deVoltaAoMenu(): Pedido = guardado().let { if (it.recebimento == Recebimento.ENTREGA && it.endereco == null) it.copy(recebimento = null, bairroId = null) else it }

/** "Não quero mais" fica de fora: na observação, no troco e na lista de adicionais ele só não quer aquilo, e o pedido inteiro sumiria. */
private const val COMECA_A_CANCELAR =
    "\\W*(?:(?:oi+|ola|opa|bom dia|boa tarde|boa noite|moc[oa]|gente|desculpa|desculpe|entao|ah|olha|melhor|na verdade|por favor|pf|pfv|eu|voces|vcs|nao(?=[,.;!]))\\W+)*" +
        "(?:(?:quero|queria|gostaria de|preciso|prefiro|vou|vamos|posso|pode|podem|poderia|tem como|da pra|da para) )?" +
        "(?:cancel(?:a|ar|e|em)|desist(?:o|i|ir))"
private const val TERMINA_DE_CANCELAR =
    "(?:\\W+(?:por favor|pf|pfv|favor|obrigad[oa]|viu|ai|ja|agora|logo|entao|mesmo|moc[oa]|(?:pra|para) mim))*" +
        // O motivo não muda o que ele quer.
        "(?:\\W+(?:porque|pq|pois) .+)?\\W*"
private val DESISTE = Regex(
    COMECA_A_CANCELAR +
        "(?: (?:d?[oe] |d?ess[ea] |d?est[ea] )?(?:meu )?(?:pedido|tudo)(?: (?:que (?:eu )?(?:fiz|pedi|mandei)|anterior|antigo|passado|atual|inteiro|todo|(?:numero |n |#)?\\d{1,4}))?)?" +
        TERMINA_DE_CANCELAR,
)
private const val O_JA_FEITO = "que (?:eu )?(?:ja )?(?:fiz|pedi|mandei)(?: (?:hoje|ontem|antes|mais cedo))?|anterior|antigo|passado"
/** "O pedido 14", "o anterior", "o que eu fiz": com outro em montagem, é o que já está com a casa. O grupo traz o número, se ele disse. */
private val CANCELA_O_FEITO = Regex(
    "$COMECA_A_CANCELAR (?:d?[oe] |d?ess[ea] |d?est[ea] )?(?:meu )?" +
        "((?:pedido )?(?:$O_JA_FEITO|#\\d{1,4})|pedido (?:numero |n[º°o.]? ?)?\\d{1,4}|outro(?: pedido)?|(?:d?aquele|ultimo|primeiro) pedido)$TERMINA_DE_CANCELAR",
)
internal fun cancelaOFeito(normalizado: String): Boolean = CANCELA_O_FEITO.matches(normalizado)

/**
 * Cancelar o pedido inteiro, na frase toda e em qualquer pergunta do pedido: nunca é endereço, nome nem observação. "Cancela a coca" fica de
 * fora, e "cancela porque o de ontem veio errado" ou "porque já paguei" também: esvaziar o carrinho engoliria o que a casa precisa ler.
 */
internal fun desiste(normalizado: String): Boolean =
    DESISTE.matches(normalizado) && !reclama(normalizado) && !queixaDoQueChegou(normalizado) && !cobraDinheiro(normalizado) && !PAGOU.containsMatchIn(normalizado)
private val CORTESIA = Regex("(ok|okay|obrigad[oa]|muito|obg|brigad[oa]|valeu|vlw|blz|beleza|perfeito|otimo|certo|ta|bom|bem|show|joia|maravilha|top|de|nada|amem|tchau|ate|mais|combinado|isso|deus|abencoe|entao|aguardo|aguardando|no|to|estou|fico)")
private val AGRADECE = Regex("\\b(obrigad[oa]|brigad[oa]|obg|valeu|vlw)\\b")
/** Cortesia com agradecimento de verdade: "ok" e "certo" sozinhos podem ser resposta à pergunta da tela. */
internal fun soAgradece(normalizado: String): Boolean = ehCortesia(normalizado) && AGRADECE.containsMatchIn(normalizado)
/** Só o obrigado, com ou sem despedida. "Ok, obrigada" fica de fora: o "ok" pode ser a resposta. */
private val SO_OBRIGADO = Regex(
    "(?:(?:muito|obrigad[oa]|brigad[oa]|obg|valeu|vlw|tchau|ate (?:mais|logo)|bom dia|boa (?:tarde|noite)|(?:que )?deus (?:te |os |vos )?abencoe|amem|moc[oa]|gente|pessoal|viu|igualmente)" +
        "[\\s.,;!🙏❤🥰😊😘🏻-🏿]*)+",
)
/** "Muito obrigado pela atenção", "pode deixar", "sem problema": a mensagem inteira só encerra. "Pode deixar na portaria" é recado. */
private val NADA_A_CONTAR = Regex(
    "\\W*(?:(?:ok|okay|ta|bom|bem|certo|entao|muito|obrigad[oa]|brigad[oa]|obg|valeu|vlw|imagina|nao tem problema|(?:sem|nenhum) problemas?|(?:pode|podem) deixar|de nada|tranquilo|tudo|viu|moc[oa]|gente|por|ai|mesmo|" +
        "pel[ao] (?:atencao|ajuda|retorno|aviso|resposta|carinho))\\b\\W*)+",
)
private fun soObrigado(normalizado: String): Boolean = SO_OBRIGADO.matches(normalizado) && AGRADECE.containsMatchIn(normalizado)
private val CANCELAR = Regex("\\b(cancel\\w*|desist\\w*)\\b")
private val PEDIR = Regex("\\b(outro pedido|novo pedido|(fazer|faco) (um )?pedido|quero pedir)\\b")

/** Cancelar dito como pedido. "Cancelou?", "foi cancelado" e "não cancela" chamam a casa, mas sem dizer que ele quer cancelar. */
private val PEDE_CANCELAR = Regex("\\b(cancel(a|ar|e|em|o|amos|ando|amento)|desist(o|i|ir|imos|indo))\\b")
private val NAO_CANCELA = Regex("\\bnao (\\w+ ){0,3}(cancel|desist)")
private const val PRATO_PEDIDO = "marmitas?|quentinhas?|comida|pizzas?|lanches?"
/** Depois do prato, o que não diz qual deles é: "cancela a marmita por favor" ainda é o pedido, e "cancela a marmita de frango" é um dos pratos. */
private const val NAO_ESCOLHE = "por|pf|pfv|favor|que|pra|para|vai|ta|esta|demor\\w*|atras\\w*|ai|aqui|ja|agora|hoje|logo|entao|mesmo|porque|pq|pois|se|viu|ne|nao|eu|obrigad[oa]|" +
    "moc[oa]|gente|desculp\\w*|desist\\w*|toda|inteira|d[aeo] (?:hoje|ontem|agora|almoco|janta)"
/** "Cancela a coca", "cancela só a segunda marmita" e "cancela a marmita de frango" tiram um item, e não o pedido. */
private val CANCELA_OUTRA_COISA = Regex(
    "\\b(cancel\\w* (o|a|os|as|um|uma)|desist\\w* d[aoe]s?) (?!((meu|minha|esse|essa|este|esta) )?(pedido|$PRATO_PEDIDO|encomenda|compra|tudo)\\b)\\w+" +
        "|\\bcancel\\w* (so|somente|apenas) (?!((o|a) )?((meu|minha|esse|essa|este|esta) )?(pedido|encomenda|compra|tudo|por)\\b)\\w+" +
        "|\\bcancel\\w* (uma?|dois|duas|tres|\\d{1,2}) (?!pedidos?\\b)\\w+" +
        "|\\b(cancel\\w*( (o|a|os|as))?|desist\\w* d[aoe]s?)( (meu|minha|esse|essa|este|esta))? ($PRATO_PEDIDO) (?!($NAO_ESCOLHE)\\b)\\w+" +
        "|\\bcancel\\w* ($BEBIDAS)\\b",
)
/** Só no começo da frase e sem nada depois que troque o sentido: "não quero mais cebola" e "não esquece o pedido" ficam de fora. */
private val NAO_QUERO_MAIS = Regex(
    "(^|[.,!?;] ?)((oi|ola|olha|moca|moco|entao|gente|bom dia|boa tarde|boa noite|desculpa|desculpe|ah|ai|eu)[,]? )*" +
        "((nao (vou querer mais|vou mais querer|quero mais|preciso mais|precisa mais))( (o|a|os|as))?( (meu|minha|esse|essa|este|esta))?( (pedido|marmitas?|quentinhas?|comida|pizzas?|lanches?|encomenda))?" +
        "|(pode )?(esquece|esquecer|esqueca) (o |esse |meu )?pedido|(pode )?deixar? (pra|para) la (o |esse |meu )?pedido|(pode )?deixar? (o |esse |meu )?pedido (pra|para) la)" +
        "( (nao|viu|mesmo|entao|obrigad[oa]|por favor|pf|pfv|ta))*(?=$| ?[.,!?;])",
)
private val TROCA_POR_OUTRO = Regex("\\b(quero|queria|prefiro|troca\\w*|muda\\w*|manda|mandem)\\b")
private fun naoQuerMais(normalizado: String): Boolean =
    NAO_QUERO_MAIS.find(normalizado).let { it != null && !TROCA_POR_OUTRO.containsMatchIn(normalizado.substring(it.range.last + 1)) }
/** "Não quero mais" em qualquer lugar da frase. Só decide com o pedido na casa e nada em montagem. */
private val NAO_QUER = Regex("\\b(nao|n) (quero mais|vou querer mais|vou mais querer|precisa mais|preciso mais)\\b")
private fun naoQuerComMaisCoisa(normalizado: String): Boolean =
    NAO_QUER.find(normalizado).let { it != null && !TROCA_POR_OUTRO.containsMatchIn(normalizado.substring(it.range.last + 1)) }

/** Só vale com pedido "Entregue": quem não recebeu. "Quanto tempo demora?" é de quem vai comprar. */
private val NAO_CHEGOU = Regex(
    // "Não chegou ainda" é o pedido inteiro; "não chegou a coca" é a falta de um item, e recebe o texto geral.
    "^\\W*((oi|ola|opa|moca|moco|gente|bom dia|boa tarde|boa noite|mas|e|o|a|meu|minha|pedido|comida|entrega|ainda|aqui|ate agora)\\W+)*nao chegou" +
        "(\\W+(o|a|meu|minha|pedido|comida|entrega|ainda|nada|aqui|ate agora))*\\W*$|" +
    "\\b(cade|kd)\\b" +
        "|\\bmeu pedido (e |eh |ta |esta |ficou )?(pra|para) que horas\\b|\\b(pra|para) que horas (e |eh |ta |esta |ficou )?(o )?meu pedido\\b" +
        "|\\bpedido (ta |esta )?(muito |bem )?atras(ad[oa]|ou)\\b" +
        "|\\bninguem (apareceu|chegou|veio|bateu|tocou|entregou)\\b|\\bnao (me )?(entregaram|entregou|achou|encontrou)\\b" +
        "|\\bnao (achou|acharam|encontrou|encontraram) (a |o )?(minha |meu )?(casa|endereco|rua|portao|predio|apartamento)\\b" +
        "|\\b(ta|esta|tava|estava) (muito |bem |meio )?(demorando|demorad[oa]|atrasad[oa])\\b|\\bdemorando (muito|demais)\\b|\\bja saiu\\b",
)
private val PERGUNTA_DE_QUEM_VAI_COMPRAR = Regex("\\b(cardapio|menu)\\b|\\bse (eu |a gente )?(pedir|pedirmos|fizer|comprar)\\b|\\bpedindo\\b|\\bquanto( tempo)? (ta|esta) demorando\\b|\\bdemorando quanto\\b")
/** "Já saiu o almoço de hoje?" e "cadê a promoção?" perguntam do cardápio. "Meu almoço de hoje" é o pedido. */
private val PERGUNTA_DO_DIA = Regex("\\bpromocao\\b|\\b(?<!meu )(?<!minha )(almoco|janta|jantar|prato) (de|do) (hoje|dia)\\b")
/** "Que horas chega?" depois de "Entregue" é de quem não recebeu. Junto de uma compra nova, é o prazo do próximo. */
private val HORA_QUE_CHEGA = Regex("\\b(que horas|quando) (que )?((o |a |o meu |a minha |meu |minha )?(pedido|comida|marmita|entrega) )?(vai chegar|(ta |esta )?chegando|chegam?)\\b(?! (a entrega |ai |aqui )?(no|na|em|pra|pro|para)\\b(?! (minha )?casa\\b))|\\bchegam? (ai |aqui )?que horas\\b")
private val COMPRA_DE_NOVO = Regex(
    "(?<!\\bmeu )(?<!\\bminha )(?<!\\bpedi )\\boutr[oa]s?\\b|(?<!\\bpedi )\\bmais (uma?|dois|duas|tres|\\d+)\\b(?! vez)|\\b(novo|proximo) pedido\\b|\\bfazendo (o |um |outro )?(pedido|agora)\\b|\\bcomprando\\b|" +
        "\\bque(ro|ria)\\b(?! (saber|ver|entender|receber|comer|(o |a )?(meu|minha)))|\\bvou (querer|pedir|comprar|fazer)\\b|\\b(peca|peco|pedir|pedisse|quiser|quisesse|comprar|amanha)\\b",
)
private fun naoChegou(normalizado: String): Boolean =
    (NAO_CHEGOU.containsMatchIn(normalizado) || (HORA_QUE_CHEGA.containsMatchIn(normalizado) && !COMPRA_DE_NOVO.containsMatchIn(normalizado))) &&
    !PERGUNTA_DE_QUEM_VAI_COMPRAR.containsMatchIn(normalizado) && !PERGUNTA_DO_DIA.containsMatchIn(normalizado)
/** Só depois de "Entregue": antes disso, "estou aguardando" é cortesia. */
private val AINDA_ESPERA = Regex("\\b(estou|to|tou|estamos|continuo|ainda) (ainda )?(aqui )?(esperando|aguardando)\\b")
private fun aindaEspera(normalizado: String): Boolean = AINDA_ESPERA.containsMatchIn(normalizado) &&
    !PERGUNTA_DE_QUEM_VAI_COMPRAR.containsMatchIn(normalizado) && !PERGUNTA_DO_DIA.containsMatchIn(normalizado)
/**
 * Pergunta curta sobre a chegada/demora do pedido que a casa marcou "Entregue": "vai demorar?", "demora muito?", "tá chegando?", "vai chegar?".
 * Só vale como mensagem inteira (com cortesia/vocativo e o prato), sem compra nova nem "quanto tempo demora?".
 */
private val PERGUNTA_CHEGADA_ENTREGUE = Regex(
    "\\b(?:(?:ainda )?(?:vai |vao )?demorar?(?: (?:muito|demais|ainda|logo)){0,3}" +
        "|(?:(?:ja )?(?:ta|tao|esta|estao|vai|vao) )?chegando(?: (?:logo|ja|ainda))?" +
        "|(?:vai|vao) chegar(?: (?:logo|hoje|ainda))?" +
        "|chega (?:logo|hoje|ainda hoje|ainda))\\b",
)
/** Com "?" depois de "Entregue": "chegou?", "já chegou?", "pronto?". Sem "?" é afirmação ("chegou!", "pronto"). */
private val PERGUNTA_CHEGOU_OU_PRONTO = Regex("\\b(?:(?:ja )?chegou|pront[oa]s?)\\b")
private fun soCompanhiaDaEspera(resto: String): Boolean =
    DIZ_A_HORA.replace(resto, " ").split(NAO_E_LETRA).all { it.isEmpty() || it in COMPANHIA_DO_CADE || CORTESIA.matches(it) }
private fun perguntaChegadaDoEntregue(prato: String, dito: String): Boolean {
    if (PERGUNTA_DE_QUEM_VAI_COMPRAR.containsMatchIn(dito) || PERGUNTA_DO_DIA.containsMatchIn(dito) || COMPRA_DE_NOVO.containsMatchIn(dito)) return false
    if (soPerguntaDoPedido(prato)) return true
    if (PERGUNTA_CHEGADA_ENTREGUE.containsMatchIn(prato) && soCompanhiaDaEspera(PERGUNTA_CHEGADA_ENTREGUE.replace(prato, " "))) return true
    return '?' in dito && PERGUNTA_CHEGOU_OU_PRONTO.containsMatchIn(prato) && soCompanhiaDaEspera(PERGUNTA_CHEGOU_OU_PRONTO.replace(prato, " "))
}
private val QUEIXA_DO_ENTREGADOR = Regex(
    "\\b(entregador|entregadora|motoboy|moto boy) (\\w+ ){0,3}(foi|estava|tava|era|deixou|largou|jogou|tratou|xingou|levou|esqueceu|entregou|nao|esta|ta)\\b",
)
private fun queixaDoEntregador(normalizado: String): Boolean = QUEIXA_DO_ENTREGADOR.containsMatchIn(normalizado)
/** "Mais duas cocas": a mensagem é só a quantidade e o que é. "As duas cocas estavam quentes" não entra. */
private val SO_QUANTIDADE = Regex(
    "\\W*((oi|ola|e|manda|me ve|mais)\\W+)*(dois|duas|tres|\\d{1,2}) " +
        "(cocas?|refris?|refrigerantes?|sucos?|guaranas?|aguas?|cervejas?|marmitas?|quentinhas?|pizzas?|lanches?)( (por favor|pf|pfv))?\\W*",
)
/** "Só isso" e "depois eu peço" não são recado para a casa. */
/** "Era só isso, obrigada", com o pedido em andamento: não falta responder nada. Com "?" ou depois da entrega pode ser queixa. */
private val NADA_MAIS = Regex("\\W*(((era|e|eh|foi) )?so|era|foi) isso( mesmo)?(\\W+(obrigad[oa]|vlw|valeu|viu))?[.! ]*")
/** Aceita esperar. "Estou aguardando", passada a hora, cobra; "vou aguardar no portão" é recado. */
private val VOU_AGUARDAR = Regex("\\W*((ok|ta|bom|certo|beleza|blz|entao|obrigad[oa])\\W+)*(eu )?(vou (ficar )?|fico |ficarei )(aguardar|esperar|aguardando|esperando|no aguardo)(\\W+(entao|obrigad[oa]|vlw|valeu))*[.! ]*")
/** Depois da entrega, "era só uma" e "eram duas" dizem que veio a quantidade errada. */
private val ERA_OUTRA_CONTA = Regex("\\W*((mas|na verdade|oi|ola)\\W+)*(era|eram|foi|foram) (pra ser )?(so |somente |apenas )?(uma?|dois|duas|tres|\\d+)\\b.*")
private val SEM_RECADO = Regex("\\W*((era )?so isso( mesmo)?|(depois|mais tarde) (eu )?(peco|vejo|falo|faco (o |um )?pedido))( (obrigad[oa]|vlw|valeu|viu))?\\W*")

/** O que tem "veio", "achei" ou "tinha" e não é queixa: elogio, preço, troco. Sai da frase antes de procurar a queixa. */
private val NAO_E_QUEIXA = Regex(
    "\\b(veio|vieram|tinha|achei)( (o|a|os|as|um|uma|tudo|todo|toda|que|comida|marmitas?|pedido|quentinha|pizza|tava|estava|muito|muita|bem|super|tao|mais))*" +
        " (bo[ma]s?|otim[oa]s?|delicia|delicios[oa]s?|gostos[oa]s?|saboros[oa]s?|maravilh\\w+|perfeit[oa]s?|certinh[oa]s?|cert[oa]|com (muito |todo )?(carinho|amor|capricho)|excelente|quentinh[oa]s?|show|top|caprichad[oa]s?|servid[oa]s?|rapid\\w+|legal|sensacional|incrivel)\\b" +
        "|\\bachei( (que|o|a|frete|taxa|preco|valor|de|entrega|ficou|ta|esta|muito|meio|um|pouco|bem))* (car[oa]s?|barat[oa]s?)\\b" +
        "|\\b(dinheiro|troco|nota|valor)( ja)? (ta|esta|tava) trocad[oa]\\b|\\btinha (como|que)\\b|\\bachei melhor\\b|\\bveio buscar\\b" +
        // Pedido novo contado com "tinha" ou "achei": o que ele achou foi a casa, e o que tinha era do cardápio.
        "|\\bachei( (o|a|os|as|um|uma))? (cardapio|menu|numero|contato|telefone|whats\\w*|zap|insta\\w*|site|perfil|voces|vcs)\\b" +
        "|\\btinha (esquecido|pedido (hoje|ontem|antes|mais cedo)|falado|perguntado|pensado|lembrado|visto|dito)\\b|\\btinha (uma |um |a )?(promocao|oferta|combo|desconto)\\b" +
        "|\\b(ontem|anteontem|antes|outro dia|semana passada|aquele dia|domingo|sabado) tinha\\b(?! (um |uma )?(cabelo|bicho|inseto|mosca|barata|plastico|pedra|vidro|osso|formiga|larva))" +
        "|\\ba menos de (r\\$ ?)?\\d+",
)
private val QUEIXA = Regex(
    "\\b(veio|vieram|tinha|achei|esqueceram|trocaram)\\b|\\btem (um |uma )?(cabelo|bicho|inseto|mosca|barata|plastico)\\b" +
        "|\\b(estava|estavam|tava|tavam|ta|esta|ficou|foi|chegou) (muito |bem |meio |toda |tudo |um pouco )?" +
        "(ruim|pessim[oa]|horrivel|vazando|vazad[oa]|derramad[oa]|revirad[oa]|trocad[oa]|dur[oa]|murch[oa]|passad[oa]|salgad[oa])\\b" +
        "|\\b(so|apenas|somente) (veio|vieram|chegou|chegaram|mandaram|trouxeram)\\b|\\b(veio|vieram|chegou|chegaram|mandaram|trouxeram) (so|apenas|somente)\\b" +
        "|\\ba menos\\b(?! que)|\\bnao (e|era) (o |a )?(meu|minha)\\b",
)
private const val COMIDA = "marmitas?|quentinhas?|comida|pizzas?|lanches?|almoco|janta|arroz|feijao|carne|frango|bife|peixe|salada|batata|ovos?|macarrao|macarronada|linguicas?|mistura|pure|farofa"
private const val BEBIDAS = "bebidas?|aguas?|sucos?|refris?|refrigerantes?|cocas?|guaranas?|cervejas?|cha|limonadas?|acai|sorvetes?|vitaminas?|milk ?shakes?"
private val BEBIDA = Regex("\\b($BEBIDAS|gelad\\w+)\\b")
private const val N_ITENS = "\\d+|uma?|dois|duas|tres|quatro|cinco"

/*
 * Queixa é a comida, ou o que ele recebeu, com defeito. A frase é lida em trechos, separados por vírgula ou pelo "quero", para o defeito não
 * passar da geladeira dele para a marmita que ele pede. Quem pede ou pergunta para comprar só se queixa se também contar o que recebeu.
 */
private val TRECHO = Regex("[,.;!?\\n]+|\\b(?=(quero|queria|manda|mande|mandem|me ve|mas) )")
private val PEDE_ITEM = Regex(
    "\\b(quero|queria|querer|gostaria|quer(emos|iamos)|preciso|manda|mande|mandem|mandar|me ve|ve pra mim|faz|faca|separa|traz|traga|anota|pedir|peco|encomendar) " +
        "(\\w+ ){0,3}(\\d+|dois|duas|tres|quatro|cinco|algo|outr[oa]s?|$COMIDA|$BEBIDAS)\\b|\\b(quero|queria|manda|me ve) (mais )?uma?\\W*$",
)
/** "Tem coxinha crua?", "vende carne crua?", "marmita fria pra congelar". "Tem um cabelo na marmita" não pergunta da venda. */
private val PERGUNTA_PARA_COMPRAR = Regex(
    "\\b(tem|teria|vende\\w*|fazem|faz|servem|trabalham com) ((ainda|hoje|ai|alguma?|uma?|mais|a|o|d[ao]) )*($COMIDA|$BEBIDAS)\\b|\\bvem com\\b" +
        "|\\b(pra|para) (congelar|fritar|assar|esquentar|preparar|levar|viagem)\\b",
)
private val DEFEITO_GRAVE = Regex("\\b(bich(o|inho)s?|cabelos?|insetos?|larvas?|moscas?|estragad[oa]s?)\\b")
private const val DEFEITUOSA = "fri[oa]s?|azed[oa]s?|cru[as]?|queimad[oa]s?|murch[oa]s?|amassad[oa]s?|dur[oa]s?|ruim|ruins|vazi[oa]s?|revirad[oa]s?|vaz(ou|aram|ando|ad[oa]s?)|derramad[oa]s?"
private val SO_O_DEFEITO = Regex("\\W*(?:(?:muito|bem|meio|tod[oa]|tudo) )?(?:$DEFEITUOSA)(?: demais)?\\W*")
private const val HORRIVEL = "horrivel|horriveis|pessim[oa]s?|nojent[oa]s?"
private val DEFEITO = Regex("${DEFEITO_GRAVE.pattern}|\\b($DEFEITUOSA|$HORRIVEL)\\b")
/** O defeito dito sem "veio" nem "estava": "marmita azeda", "marmita sem gosto", "a marmita abriu na sacola", "muito ruim". */
private val COMIDA_COM_DEFEITO = Regex(
    "\\b($COMIDA) (de )?(\\w+ )?($DEFEITUOSA)\\b|\\b($COMIDA) (\\w+ )?sem (gosto|sabor)\\b" +
        "|\\b($COMIDA) (\\w+ )?abri(u|ram) (toda |tudo )?(na|no|dentro) \\w+|\\b(muito|bem|tao|super) rui(m|ns)\\b|\\bruim demais\\b|\\b($HORRIVEL)\\b",
)
/** "Chegou uma marmita só", "mandaram 2, pedi 3": veio diferente do que ele pediu. "Recebi um cupom só hoje" não. */
private val VEIO_MENOS = Regex(
    "\\b(chegou|chegaram|veio|vieram|mandaram|trouxeram|recebi) ($N_ITENS) (($COMIDA|$BEBIDAS) )?(\\w+ )?(so|somente|apenas)\\b(?! (hoje|ontem|agora))" +
        "|\\b(chegou|chegaram|veio|vieram|mandaram|trouxeram|entregaram)\\b.*\\b(pedi|pedimos) ($N_ITENS)\\b|\\brecebi (so )?($N_ITENS)\\b.*\\b(pedi|pedimos) ($N_ITENS)\\b" +
        "|\\b(pedi|pedimos) ($N_ITENS)\\b.*\\b(chegou|chegaram|mandaram|trouxeram|entregaram|recebi) (so )?($N_ITENS)\\b(?! (hora|minuto))",
)
private val QUANTOS = Regex("\\b(?:$N_ITENS)\\b")
private fun quantos(trecho: String): List<Int?> =
    QUANTOS.findAll(trecho).map { n -> when (val dito = n.value) { "um", "uma" -> 1; "dois", "duas" -> 2; "tres" -> 3; "quatro" -> 4; "cinco" -> 5; else -> dito.toIntOrNull() } }.toList()

private const val PEDI_N = "(?:pedi|pedimos) ($N_ITENS)(?: ($COMIDA|$BEBIDAS))?"
private const val CHEGOU_N = "(?:chegou|chegaram|veio|vieram|mandaram|trouxeram|entregaram|recebi) (?:as |os )?($N_ITENS)(?: ($COMIDA|$BEBIDAS))?"
private val CONTA = Regex("\\b$PEDI_N\\b\\W+(?:(?:e|ja) )?$CHEGOU_N\\b|\\b$CHEGOU_N\\b\\W+(?:e )?$PEDI_N\\b")
/** "Pedi 2, chegaram 2, obrigado": a conta bate e o resto é só agradecimento. Volta a frase com "certo" no lugar da conta; `null` = não é isso. */
private fun contaCerta(normalizado: String): String? {
    val conta = CONTA.find(normalizado) ?: return null
    val (um, outro) = conta.groupValues.drop(1).chunked(2).filter { it[0].isNotEmpty() }
    if (quantos(um[0]) != quantos(outro[0])) return null
    // "Pedi uma coca, veio um guaraná": o número bate, e a comida não.
    if (um[1].isNotEmpty() && outro[1].isNotEmpty() && um[1].removeSuffix("s") != outro[1].removeSuffix("s")) return null
    val resto = normalizado.replaceRange(conta.range, "certo")
    val palavras = resto.split(NAO_E_LETRA).filter { it.isNotEmpty() }
    return resto.takeIf { palavras.all { it in ELOGIO_APOIO || ELOGIO_NUCLEO.matches(it) || CORTESIA.matches(it) } }
}
private val RECEBEU = Regex("\\b(veio|vieram|chegou|chegaram|recebi|recebemos|mandaram|trouxeram|entregaram|achei|encontrei|encontramos|tinha|havia|de ontem)\\b")
private val ESTAVA = Regex("\\b(estava|estavam|tava|tavam)\\b")
private val ESTAVA_COM_DEFEITO = Regex("\\b(estava|estavam|tava|tavam) ((muito|bem|meio|toda|tudo|com|um|uma|uns) )*(${DEFEITO.pattern})")
private val QUERO_OUTRA = Regex("\\boutr[oa]s?\\b")
private val NAO_E_RUIM = Regex("\\b(de|com) frios\\b|\\bnao (e|era|foi|ta|esta|tava|estava|achei) (nada |muito |tao )?(ruim|horrivel|pessim[oa])\\b|\\b(fome|chuva|transito|tempo|calor|dia|sinal|internet) (\\w+ )?(horrivel|pessim[oa]|(muito |bem )?ruim)\\b" +
    // Ovo duro é ovo cozido. "Frio ou quente?" e "sem peixe cru" perguntam do prato.
    "|(?<=\\bovo |\\bovos )dur[oa]s?\\b|\\b(fri[oa]s?|cru[as]?) ou (quente|morn|gelad|assad|frit|cozid|grelhad)\\w*|\\b(quente|morn|gelad|assad|frit|cozid|grelhad)\\w* ou (fri[oa]s?|cru[as]?)\\b" +
    "|\\bsem (($COMIDA) )?cru[as]?\\b")
/** "A pizza chega fria?" quer saber antes de pedir. "Por que sempre chega fria?" se queixa. */
private const val CHEGA_RUIM = "\\bchegam? ((muito|bem|meio) )?($DEFEITUOSA)\\b"
private val CHEGA_ASSIM = Regex(CHEGA_RUIM); private val CHEGA_ASSIM_PERGUNTANDO = Regex("$CHEGA_RUIM(?=[^.,;!]*\\?)")
private val TODA_VEZ = Regex("\\b(sempre|por ?que|pq|toda vez|de novo)\\b")
/** Cabelo de anjo e bolo com bichinhos se comem. */
private val NAO_E_BICHO = Regex("\\bcabelos? (de )?(anjo|milho)\\b|\\bbichos? (de|do) pe\\b|\\b(bolos?|doces?|docinhos?|cupcakes?|biscoitos?|brigadeiros?) (\\w+ ){0,2}bichinhos?\\b")
private val E_COMIDA = Regex("\\b($COMIDA|$BEBIDAS)\\b")

/** O nome de um prato, categoria ou opção que cai na [regra] é o que a casa vende, e não queixa. */
private fun semPratos(normalizado: String, cardapio: CardapioDaCasa?, regra: Regex): String {
    val c = cardapio ?: return normalizado
    if (!regra.containsMatchIn(normalizado)) return normalizado
    return (c.itens.map { it.nome } + c.categorias.map { it.nome } + c.lista.map { it.nome }).map(::normalizeCommand).filter(regra::containsMatchIn)
        .sortedByDescending { it.length }.fold(normalizado) { resto, nome -> resto.replace(Regex("\\b${Regex.escape(nome)}\\b"), " ") }
}

/** "X-bacon frio" é queixa como "marmita fria". Bebida guarda o nome: "uma água bem fria" é pedido. */
private fun comoComida(normalizado: String, cardapio: CardapioDaCasa?): String {
    val c = cardapio ?: return normalizado
    fun simples(s: String) = normalizeCommand(s).replace('-', ' ')
    return (c.itens.map { it.nome } + c.categorias.map { it.nome }).map(::simples).filter { it.length >= 3 }.filterNot(BEBIDA::containsMatchIn)
        // "Temaki" é o "Temaki de salmão" desta casa.
        .flatMap { listOf(it, it.substringBefore(' ')) }.filter { it.length >= 3 }.flatMap { listOf(it, it.removeSuffix("s"), it + "s") }.distinct().sortedByDescending { it.length }
        .fold(simples(normalizado)) { resto, nome -> resto.replace(Regex("\\b${Regex.escape(nome)}\\b"), "comida") }
}

/** O trecho conta que a comida, ou o que chegou, veio com o [defeito]. [pede] = a frase também pede: a comida com defeito pode ser a dele, em casa. */
private fun chegouComDefeito(trecho: String, defeito: Regex, pede: Boolean, querOutra: Boolean): Boolean = defeito.containsMatchIn(trecho) && E_COMIDA.containsMatchIn(trecho).let { comida ->
    RECEBEU.containsMatchIn(trecho) || ESTAVA_COM_DEFEITO.containsMatchIn(trecho) || (comida && (ESTAVA.containsMatchIn(trecho) || !pede || querOutra))
}

/*
 * Queixa da entrega dita sem "veio" nem "estava": "a sacola rasgou no caminho", "tá sem o talher", "tudo gelado". O que só conta um estado ("tá sem",
 * "tudo misturado", "só tem arroz") também se diz pedindo ou perguntando, e aí não vale.
 */
private const val TALHERES = "talher(?:es)?|garfos?|facas?|colher(?:es)?|canudos?|guardanapos?"
private const val QUE_VEM = "$COMIDA|$BEBIDAS|pedidos?|marmitex|molhos?|caldos?|sopas?|sobremesas?|feijoada|embalage(?:m|ns)|sacolas?|sacos?|tampas?|potes?|potinhos?|caixas?|caixinhas?|copos?|garrafas?|lacres?"
private const val DE_QUE = "(?: d[aeo]s? \\w+)?"
private const val FICOU = "(?:ta|tao|tava|tavam|esta|estao|estava|estavam|chegou|chegaram|veio|vieram|ficou|ficaram) (?:(?:muito|bem|meio|tod[oa]s?|tudo|super|um pouco) )*"
private const val ESTRAGO = "rasgad|furad|quebrad|solt|virad|revirad|misturad|grudad|empapad|congelad|desmontad|desmanchad|melad|molhad|encharcad|entornad|estourad|derramad"
private val ESTRAGOU_NA_ENTREGA = Regex(
    "\\b(?:$QUE_VEM)$DE_QUE (?:\\w+ )?(?:(?:rasg|fur|vaz|entorn|derram|grud|solt|desmont|desmanch|amass|estour)(?:ou|aram)|escorr(?:eu|eram)|derret(?:eu|eram))\\b" +
        // "O suco virou o preferido da casa", "quebrou a dieta", "abriu meu apetite" são outra coisa.
        "|\\b(?:$QUE_VEM)$DE_QUE (?:\\w+ )?(?:vir(?:ou|aram)|quebr(?:ou|aram)|abri(?:u|ram))\\b(?! (?:os?|as?|uma?|meu|minha|nosso|nossa)\\b)" +
        "|\\b(?:$QUE_VEM)$DE_QUE $FICOU(?:$ESTRAGO|sec)[oa]s?\\b" +
        "|\\b(?!saladas?\\b)(?:$COMIDA|caldos?|sopas?|feijoada)$DE_QUE ${FICOU}gelad[oa]s?\\b|\\b(?!cha\\b)(?:$BEBIDAS)$DE_QUE ${FICOU}quentes?\\b" +
        "|\\b(?:embalage(?:m|ns)|sacolas?|tampas?|potes?|potinhos?|copos?|garrafas?|caixas?|marmit(?:as?|ex)|quentinhas?)$DE_QUE (?:tava|tavam|estava|estavam|chegou|chegaram) (?:tod[oa]s? |meio )?abert[oa]s?\\b" +
        "|\\b(?:nao|nem) (?:me )?(?:mand(?:ou|aram)|coloc(?:ou|aram)|puseram|bot(?:ou|aram)|troux(?:e|eram)|envi(?:ou|aram))(?: \\w+){0,4}? (?:$TALHERES|$QUE_VEM)\\b" +
        "|\\b(?:mandaram|trouxeram|colocaram|chegou) (?!certin|rapid|direit|tudo)(?:\\w+ ){1,4}?(?:e|mas|so que|sendo que) (?:eu )?(?:tinha )?(?:pedi|pedido|pedimos)\\b(?! (?:outr|mais|de novo|hoje|ontem|pra|para))" +
        "|\\b(?:pedi|pedimos) (?!ontem|hoje|outr)(?:\\w+ ){1,4}?(?:e|mas) (?:me )?(?:mandaram|trouxeram|colocaram) (?!certin|rapid|direit|tudo|bem)" +
        "|\\b(?:amass|rasg|fur|derram|entorn)(?:ou|aram) (?:(?:tod[oa]|os?|as?|meus?|minhas?) )*(?:$QUE_VEM)\\b|\\besquec(?:eu|eram) (?:de (?:mandar|colocar|por) )?(?:(?:d?[oa]s?|meus?|minhas?) )*(?:$TALHERES|$QUE_VEM)\\b" +
        "|\\bpedi sem (\\w+)\\b.{0,25}\\b(?:veio|vieram|mandaram|colocaram) (?:com )?\\1\\b|\\b(?:$BEBIDAS) (?:chegou|veio|ta|tava|esta|estava) (?:\\w+ )?sem gas\\b" +
        "|(?<!me )\\bderrub(?:ou|aram)(?: \\w+){0,2} (?:$QUE_VEM|tudo)\\b|\\bdeix(?:ou|aram) cair\\b" +
        "|\\bsem (?:sal|tempero|gosto|sabor) nenhum\\b|\\b(?:$COMIDA) (?:\\w+ )?sem graca\\b|\\b(?:$COMIDA) (?:\\w+ )?(?:sec|salgad)[oa]s? demais\\b|\\bpouc[oa]s? (?:$COMIDA) .{0,20}\\b(?:dessa vez|hein|veio|mandaram)\\b" +
        "|\\bnunca mais (?:eu )?(?:vou )?(?:compro|comprar|peco|pedir|piso|volto|voltar)\\b(?!.{0,40}\\boutr[oa]s? )" +
        "|\\bnojeira\\b|\\b(?:um|que) nojo\\b|\\b(?:porcaria|descaso|palhacada|falta de respeito|decepcao)\\b|\\bdecepcion\\w+|\\b(?:um|que) absurdo\\b(?! de)|\\b(?:foi|e) uma vergonha\\b",
)
private val ESTADO_DA_ENTREGA = Regex(
    "\\b(?:ta|tao|tava|esta|estava) (?:tudo )?sem (?:(?:os?|as?|meu|minha|nenhuma?) )?(?:$TALHERES|$QUE_VEM|sal|tempero|gosto|sabor|graca)\\b" +
        "|\\b(?:ta|tava|esta|estava|veio|chegou|ficou) tudo (?:$ESTRAGO|gelad)[oa]s?\\b|^\\W*(?:moc[oa]\\W+)?tudo (?:$ESTRAGO|gelad|fri)[oa]s?\\W*$" +
        "|\\b(?:so|somente|apenas) (?:tem|tinha) (?:\\w+ )?(?:arroz|feijao|macarrao|salada|farofa|batata|pure|osso|gordura)\\b",
)
private val PEDE_OU_PERGUNTA_ASSIM = Regex("\\b(?:pode|podem|poderia|se|pra|para|quero|queria|prefiro|gosto|manda|mande|mandem|voces?|vcs?|hoje|em casa|minha casa)\\b")
/** "Que absurdo" sozinho não diz do que fala: no atraso quem responde é [UMA_PALAVRA_DE_COBRANCA]. */
private fun queixaDaEntrega(frase: String): Boolean = (ESTRAGOU_NA_ENTREGA.containsMatchIn(frase) && !UMA_PALAVRA_DE_COBRANCA.matches(frase)) ||
    ('?' !in frase && frase.split(TRECHO).any { ESTADO_DA_ENTREGA.containsMatchIn(it) && !PEDE_OU_PERGUNTA_ASSIM.containsMatchIn(it) })

/** Bicho, cabelo ou comida estragada. Quem passou mal é com [adoeceu]. É com a casa em qualquer momento, com pedido no robô ou não. */
internal fun comidaFezMal(normalizado: String, cardapio: CardapioDaCasa? = null): Boolean {
    val semNomes = NAO_E_BICHO.replace(semPratos(normalizado, cardapio, DEFEITO_GRAVE), " ")
    if (!DEFEITO_GRAVE.containsMatchIn(semNomes)) return false
    val frase = comoComida(semNomes, cardapio)
    val pede = PEDE_ITEM.containsMatchIn(frase); val querOutra = QUERO_OUTRA.containsMatchIn(frase)
    return frase.split(TRECHO).any { chegouComDefeito(it, DEFEITO_GRAVE, pede, querOutra) }
}

/** [passouMal] com os pratos desta casa: "o temaki me deu enjoo" põe a culpa na comida daqui. */
internal fun adoeceu(normalizado: String, cardapio: CardapioDaCasa? = null): Boolean = passouMal(comoComida(normalizado, cardapio))

/** Para quem já tem pedido: o começo de uma queixa do que chegou ("veio…", "achei…", "passei mal"), ou a comida que não prestou ("marmita azeda"). */
internal fun queixaDoQueChegou(normalizado: String, cardapio: CardapioDaCasa? = null): Boolean {
    if (contaCerta(normalizado) != null) return false
    if (QUEIXA.containsMatchIn(NAO_E_QUEIXA.replace(normalizado, " ")) || comidaFezMal(normalizado, cardapio) || adoeceu(normalizado, cardapio) || queixaDaEntrega(comoComida(normalizado, cardapio))) return true
    val doPrato = NAO_E_RUIM.replace(comoComida(NAO_E_BICHO.replace(semPratos(normalizado, cardapio, DEFEITO), " "), cardapio), " ")
    if (CHEGA_ASSIM.containsMatchIn(doPrato) && TODA_VEZ.containsMatchIn(doPrato)) return true
    val frase = CHEGA_ASSIM_PERGUNTANDO.replace(doPrato, " ")
    if (VEIO_MENOS.containsMatchIn(frase)) return true
    val querOutra = QUERO_OUTRA.containsMatchIn(frase)
    return if (PEDE_ITEM.containsMatchIn(frase) || PERGUNTA_PARA_COMPRAR.containsMatchIn(frase)) frase.split(TRECHO).any { chegouComDefeito(it, DEFEITO, true, querOutra) }
        else COMIDA_COM_DEFEITO.containsMatchIn(frase) || DEFEITO_GRAVE.containsMatchIn(frase)
}

private val PEDIDO_NOVO = Regex(
    "\\b(vou querer|(quero|queria) (mais|outr[oa])|outr[oa] (igual|dess[ea]s?)|mais uma?(?! vez)|(uma?|dois|duas|tres|\\d+) (marmitas?|quentinhas?|pizzas?|lanches?)|atendendo)\\b",
)
private val PEDE_ALGO = Regex("\\b(quero|queria|querer|gostaria|quer(emos|iamos)|preciso|manda|mande|mandem|mandar|me ve|ve pra mim|faz|faca|fazer|faco|separa|traz|traga|anota|pedir|peco|encomendar)\\b")
private val QUER = Regex("\\b(quero|queria|vou querer|fazer|faco|pedir)\\b")
private val O_PEDIDO_FEITO = Regex("\\b(meu|o|esse|este|do|no) pedido\\b")
private val CHEGOU = Regex("\\b(chegou|chegaram|recebi|recebemos)\\b")
private val COMECA_SAUDANDO = Regex("^\\W*((oi+|ola|opa|bom dia|boa tarde|boa noite|e ai|(tudo|td) (bem|bom|certo)|como vai)\\b\\W*)+")
/** Cada frase da mensagem, com o "?" dela. "Meu filho gostou quero mais uma" são duas. */
private val CADA_FRASE = Regex("(?<=[,.;!?\\n])|\\b(?=(?:quero|queria|manda|mande|mandem|me ve|mas) )")
/** Com a quantidade e o "da marmita": tirado da frase, sobra só o que ele compra. */
private val COISA_DA_MESA = Regex(
    "\\b((mais|outr[oa]s?|uns|umas|uma?|dois|duas|tres|\\d+|par de|jogos? de) ){0,3}(talher(es)?|guardanapos?|garfos?|colher(es)?|canudos?|descartave(l|is)|sach(e|es)( de \\w+)?|hashis?|sacolas?|sacolinhas?)\\b" +
        "( (da|das|na|nas|pra|para) ((a|as|minhas?) )?(marmitas?|comida))?",
)
/** Alguém fez alguma coisa: "deixou", "ligou e caiu", "esqueceram". Pela forma do verbo, e não por uma lista de queixas. */
private val ALGUEM_FEZ = Regex(
    "\\b(?!(?:vou|sou|dou|tou|estou|show|meu|seu|teu|ceu|valeu|romeu|viu|riu|tiram|param|(?:pre|se|com)param|esperam|operam|liberam)\\b)[a-z]+(ou|aram|eram|iram|eu|iu)\\b" +
        "|\\bfoi (pr[ao]|para|parar|embora)\\b|\\b(fez|trouxe|disse)\\b",
)
/** "A marmita dela tá com bacon": como está o que é dele, ou de quem come com ele. */
private val COMO_ESTA_O_DELE = Regex("\\b(meus?|minhas?|del[ea]s?)(?! (bairro|cidade|dinheiro|cartao|pix)\\b)( \\w+){0,2} (ta|tao|esta|estao|tava|estava|ficou|ficaram)\\b")
private val HORAS_E_NADA = Regex("\\b$HA_TEMPO e nada\\b")
/** Chegou bem, ou agradou: não falta a casa fazer nada. */
private val DEU_CERTO = Regex("\\b(cheg(ou|aram)|receb(eu|eram)|ador(ou|aram)|am(ou|aram)|gost(ou|aram)|aprov(ou|aram)|elogi(ou|aram)|salvou|cert[oa]|certinh[oa]|direitinho|rapid\\w+|bo[am]s?|bem|otim[oa]s?|delici\\w+|gostos\\w+|maravilh\\w+|educad\\w+|atencios\\w+)\\b")
private const val QUEM_COMEU = "\\b(?:meus?|minhas?) (?:filh\\w+|marido|mulher|espos\\w+|mae|pais?|irma\\w*|sogr\\w+|net\\w+|avos?|sobrinh\\w+|prim\\w+|ti[oa]s?|cunhad\\w+|namorad\\w+|noiv\\w+|famil\\w+|amig\\w+|colegas?|crianc\\w+|menin\\w+)\\b" +
    "|\\b(?:a gente|todo mundo|(?:o )?pessoal|a galera|a turma|a familia|as? criancas?|os meninos|nos)\\b"
/** O elogio contado: "meu filho comeu a marmita toda", "matou a fome". Quem comeu tem de ser da casa dele: "o cachorro comeu a marmita" é relato. */
private val ELOGIO_CONTADO = Regex(
    "($QUEM_COMEU)( \\w+){0,3} ((devor|rasp)(ou|aram)|repet(iu|iram)|lamb(eu|eram)|vici(ou|aram)|com(eu|eram) (tudo|tod[oa]s?|duas|dois|((a|as|o|os) )?\\w+ (tod[oa]s?|inteir[oa]s?)))\\b" +
        "|\\b((surpreend|rend)(eu|eram)|(arras|conquist)(ou|aram)|caprich(ou|aram)|matou (a |minha |nossa |aquela )?fome|deu (pra|para) (dois|duas|tres|quatro|todos?|todo mundo|a familia|\\d+)|acab(ou|aram) em \\w+ minutos?|melhor d[ao])\\b",
)
/** "Comeu tudo, mas veio fria", "rendeu e o entregador quebrou o vaso": o elogio não esconde o resto da mensagem. */
private val ELOGIO_E_MAIS = Regex("\\b(mas|so que|porem|pedi|entregador\\w*|motoboy)\\b")
private fun elogiaEContaMais(mensagem: String): Boolean =
    ELOGIO_CONTADO.find(mensagem)?.let { ELOGIO_E_MAIS.containsMatchIn(mensagem) || " e " in mensagem.substring(it.range.last + 1) } == true
private val PALAVRA_DE_ELOGIO = Regex(
    "\\b(ador|am|gost|aprov|elogi)(ei|amos|ou|aram|ando)\\b|\\b(otim[oa]s?|excelentes?|perfeit[oa]s?|sensaciona\\w+|divin[oa]s?|incrive\\w+|top|show|arrasou|arrasaram|parabens|caprichad\\w+|carinho|quentinh[oa]s?|certinh[oa]s?|direitinho|" +
        "delici\\w+|gostos\\w+|saboros\\w+|maravilh\\w+|bo[ma]s?(?! (dia|tarde|noite)\\b)|nota (10|dez|mil)|sao demais)\\b",
)
/** O que cabe num elogio sem ser relato: "chegou certinho", "a comida estava ótima", "ficou bom". */
private val DO_ELOGIO = Regex("\\b(cheg(ou|aram)|veio|vieram|receb(i|emos)|ficou|ficaram|foi|estava|tava|comeu|comi|comemos|valeu)\\b")
/** Junto de um elogio, qualquer destas traz outro assunto. */
private val MAIS_QUE_ELOGIO = Regex("\\b(nao|nem|nunca|mas|so que|porem|sem|falt\\w*|quer\\w*|precis\\w*|mand[ae]\\w*|lig(a|ar|uem|ou)|pedi|entregador\\w*|motoboy|cade|nada|so)\\b|\\?")
private fun soElogia(dito: String): Boolean {
    if (MAIS_QUE_ELOGIO.containsMatchIn(dito) || !(PALAVRA_DE_ELOGIO.containsMatchIn(dito) || ELOGIO_CONTADO.containsMatchIn(dito)) || elogiaEContaMais(dito)) return false
    val resto = listOf(ELOGIO_CONTADO, PALAVRA_DE_ELOGIO, DO_ELOGIO).fold(dito) { frase, regra -> regra.replace(frase, " ") }
    return listOf(ALGUEM_FEZ, COMO_ESTA_O_DELE, HORAS_E_NADA).none { it.containsMatchIn(resto) }
}
/** Quem escolhe, indica ou pergunta ainda vai comprar. Se foi o entregador, é relato. */
private val ESCOLHE_OU_INDICA = Regex("\\b((prefer|suger)(iu|iram)|escolh(eu|eram)|resolv(eu|eram)|(indic|recomend|pergunt|lembr)(ou|aram)|fal(ou|aram) (d[aeo]s?|que (voces|vcs)))\\b")
private val QUEM_ENTREGA = Regex("\\b(entregador\\w*|motoboy|motoqueiro|rapaz|moc[oa]|menin[oa] da entrega|porteir[oa])\\b")
private val DIZ_NAO = Regex("\\b(nao|nem|nunca)\\b")
/** O que a casa vende e quando: "já acabou a marmita", "a taxa mudou", "a cozinha fechou". Sem o "?", ainda é pergunta de quem vai comprar. */
private val MUDOU_NA_CASA = Regex("\\b(acab|sobr|abr|fech|comec|volt|lanc|mud|aument|abaix|baix)(ou|aram|iu|iram)\\b")
private val AINDA_COMPRA = Regex(
    "\\b(mais (uma?|dois|duas|tres|\\d+)(?! (vez|minuto|hora|dia))|outr[oa]s? (igual|marmitas?|pedido)|quer|querem|querendo|quiser|pedindo|vontade|afim|compr\\w+|cardapio|menu|com (muita )?fome|(pra|para) comer|aceita\\w*|qua(l|is)|quanto|que horas|vende\\w*|entregam|fazem|trabalham)\\b|\\b(posso|pode|podem|da pra|da para) (pag|ped|entreg|retir|busc|faz)\\w*" +
        "|\\b(deu|bateu|apertou) (\\w+ )?(fome|saudades?)\\b|\\bped(iu|iram) (uma?|dois|duas|tres|\\d+|mais|outr[oa]s?)\\b",
)
/** Conta o que houve, sem perguntar nem comprar na mesma frase. [soElogia]: a mensagem inteira não traz nada além do elogio. */
private fun contaOQueHouve(frase: String, soElogia: Boolean = true): Boolean = listOf(ALGUEM_FEZ, COMO_ESTA_O_DELE, HORAS_E_NADA).any { it.containsMatchIn(frase) } && '?' !in frase && !ehPergunta(frase) &&
    (DIZ_NAO.containsMatchIn(frase) || (!DEU_CERTO.containsMatchIn(frase) && !(soElogia && ELOGIO_CONTADO.containsMatchIn(frase)))) &&
    (QUEM_ENTREGA.containsMatchIn(frase) || !ESCOLHE_OU_INDICA.containsMatchIn(frase)) && listOf(MUDOU_NA_CASA, AINDA_COMPRA, QUER, PEDIR).none { it.containsMatchIn(frase) }
private val VOCATIVO = Regex("\\b(com (voces|vcs)|pessoal|gente|galera|moca|moco)\\b")
/** Nenhuma palavra traz assunto sozinha. Juntas podem trazer: ver [juntasDizemAlgo]. */
private fun soLigamOuAgradecem(semOi: String): Boolean =
    semOi.split(NAO_E_LETRA).all { it.isEmpty() || it in PALAVRAS_DE_LIGACAO || RISADA.matches(it) || SO_AGRADECE.matches(it) } || ehCortesia(semOi)
/**
 * "Tô aqui", "é pra noite", "já foi?", "ok, de noite": só palavras que ligam ou agradecem, e a frase diz onde, quando ou que algo aconteceu.
 * Para não ser recado ela tem de ter cortesia e, tirada a cortesia, não sobrar nada fora de [SEM_ASSUNTO]. Na dúvida, a casa lê.
 */
internal fun juntasDizemAlgo(dito: String): Boolean {
    val semOi = VOCATIVO.replace(COMECA_SAUDANDO.replace(dito, ""), " ").trim()
    if (semOi.none { it.isLetterOrDigit() } || !soLigamOuAgradecem(semOi) || SEM_RECADO.matches(semOi)) return false
    val frase = dito.split(NAO_E_LETRA).filter { it.isNotEmpty() }.joinToString(" ")
    val resto = UMA_CORTESIA.replace(frase, " ")
    return (resto == frase && frase != "ta") || resto.split(' ').any { it.isNotEmpty() && it !in SEM_ASSUNTO }
}
private val UMA_CORTESIA = Regex(
    "\\b(?:(?:muito )?(?:obrigad[oa]|brigad[oa]|obg)|agradec(?:o|emos)|valeu|vlw|por favor|favor|pfv?|(?:de |por |mais )?nada(?: mais)?|k{2,}|(?:rs)+|(?:ha){2,}h?|(?:he){2,}h?|" +
        "oi+|oie|ola|opa|ei|alo|bom dia|boa tarde|boa noite|e ai|como vai|" +
        "(?:(?:tudo|td|ta|esta|to|estou|fico|que|muito) )?(?:bem|bom|boa|certo|ok|okay|blz|beleza|perfeito|otimo|joia|show(?: de bola)?|legal|maravilha|top|combinado)|" +
        "(?:(?:ja|agora) )?entendi(?:do)?|isso|amem|tchau|ate mais|deus|abencoe|(?:(?:to|estou|fico) )?(?:no )?(?:aguardo|aguardando)|amig[oa]|moc[oa]" +
        ")(?: ai)?(?: por (?:tudo|isso|hoje))?(?: (?:(?:pra|para|a|com) )?(?:voces?|vcs?))?\\b",
)
private val SEM_ASSUNTO = setOf("a", "o", "e", "eh", "de", "ta", "eu", "voce", "voces", "vc", "vcs", "ces", "tambem", "ne", "hein", "so", "entao", "muito", "gente", "pessoal")
private val SO_A_OPCAO = Regex("((pode ser|e|a|o|opcao|numero) )*[1-5]( por favor| pf| pfv)?\\W*")
/** "Era só uma", "é uma só": corrige quantas ele pediu. */
private const val DEPOIS_DA_QUANTIDADE = "(\\W+((ja )?(ta|esta) (bom|otimo|certo)|so|mesmo|ne|viu|ta|hein|tambem|por favor|pfv?|obrigad[oa]))*\\W*"
private val UMA = Regex("\\W*(uma?|ess[ea])$DEPOIS_DA_QUANTIDADE")
private val SO_A_QUANTIDADE = Regex("\\W*((mas|na verdade|e|eh|era|eram|foi|foram|sao|seria|sera|ser|pra|para|mim|so|somente|apenas)\\W+)+(uma?|ess[ea])$DEPOIS_DA_QUANTIDADE|\\W*uma? so$DEPOIS_DA_QUANTIDADE")
/** "Pra uma amiga": aqui "amiga" não é jeito de chamar a casa. */
private val E_PARA_ALGUEM = Regex("\\W*((e|eh|era|mas|so) )*(pra|para|pro) (um |uma |o |a )?(amig|moc)[oa]$DEPOIS_DA_QUANTIDADE")
private val NAO_OBRIGADO = Regex("\\W*nao\\W+(muito )?(obrigad[oa]|valeu)\\W*")
/** Depois de o robô contar o cancelamento. "Por que?" sozinho vale; "por que demora?" é outra pergunta. */
private val CONTESTA_CANCELAMENTO = Regex(
    "^\\W*((oi|ola|ue|ne|mas|nossa|moca|moco|gente|entao|ah|e)\\W+)*(((por ?que|porque|pq)( (isso|foi|mesmo))?\\W*$)|como assim\\b|(por ?que|porque|pq) (\\w+ ){0,3}cancel)" +
        "|\\bnao (pedi|mandei) ((pra|para|que) )?(\\w+ )?cancel|\\bnao cancelei\\b|\\bcancel(ou|aram|ad[oa]s?)\\W+(\\w+\\W+){0,3}(por ?que|porque|pq)\\b" +
        "|\\b(motivo|razao|expli\\w+|justific\\w+|entender|saber)\\b.*\\bcancel|\\bcancel\\w*\\b.*\\b(motivo|razao)\\b|\\bqual (foi |e |era |seria )?(o |a )?(motivo|razao)\\b",
)
private val PROBLEMA = Regex("\\b(reclam\\w*|errad[oa]s?|falt(ou|ando|aram)|nao (chegou|veio|recebi)|(veio|vieram|chegou|chegaram) (tudo |toda |todo |bem |muito )?sem|(veio|vieram|chegou|chegaram|esta|estava|ta|tava) (tudo |toda |todo |bem |muito )?(fri[oa]s?|cru[as]?|queimad[oa]s?|amassad[oa]s?|estragad[oa]s?|azed[oa]s?)|estorn\\w*|reembols\\w*|devolv\\w*)\\b")
private val JA_CHEGOU = Regex("\\b(veio|vieram|chegou|chegaram|recebi|ontem|reclam\\w*|estorn\\w*|reembols\\w*)\\b")
private val ENDERECO_ERRADO = Regex("\\bendereco errado\\b")
/** "Bom dia pessoal" e "1 por favor" falam com o menu, e não do pedido que já existe. */
private val RESPONDE_AO_MENU = Regex("^(oi+|ola|opa|bom dia|boa tarde|boa noite|e ai)\\b|\\b[1-5]\\b")
private val SITUACAO = Regex(
    "\\b(cade|demor\\w*|atrasad[oa]s?|atraso|atrasou|atrasando|ja saiu|saiu (ja|para entrega)|((ta|esta|vem) )chegando|vai chegar|quando chega|chega (hoje|logo|que horas)|" +
        "previsao|quanto tempo|que horas|(ta|esta|ficou|fica) pronto|paguei|(ta|esta|foi) pago|comprovante)\\b",
)
/** "Que horas vocês fecham?", "até que horas ficam abertos?". "Que horas vocês entregam?" com pedido aberto continua sendo do pedido. */
private val HORA_DA_CASA = Regex(
    "\\b(ate )?(a |as )?que horas (que )?(\\w+ ){0,3}(fech(a|am|ar|ando)|abr(e|em|ir)|funciona\\w*|abert[oa]s?)\\b|\\b(fecha|fecham|abre|abrem|funciona|funcionam|abert[oa]s?) (ai )?(ate )?(a |as )?que horas\\b",
)
private const val HA_TEMPO = "(?:mais de |quase |umas? |uns )?(?:\\d{1,3} ?(?:h|hs|hrs?|horas?|m|min|mins|minutos?)(?: ?(?:e )?\\d{1,2})?(?: ?(?:min|minutos))?|" +
    "(?:uma?|duas|tres|meia|dez|quinze|vinte|trinta|quarenta|cinquenta)(?: e (?:cinco|quinze|vinte|trinta))? (?:horas?|min|minutos?)(?: e (?:meia|pouco))?|horas|(?:muito |um |bastante )?(?:tempo|tempao))"
/**
 * O "cadê?" dito de outro jeito. São palavras comuns ("saiu", "esperando"), e por isso só valem quando a mensagem é só isso: "estou esperando
 * na esquina" e "falta muito tempero" são recados, e quem lê é a casa.
 */
private val PERGUNTA_CURTA = Regex(
    "\\b(?:falta (?:muito|pouco|quanto)|quanto falta|kd|(?:ta|tao|esta|estao|ja|vem) (?:ja )?(?:vindo|saindo|a caminho|quase)|ja vem|vem (?:hoje|logo)|" +
        "saiu(?: (?:pra|para) (?:a )?entreg(?:a|ar))?|(?:ta|tao|esta|estao|ficou|ficaram|fica|ficam|ja) (?:ja |quase |tudo )*pront[oa]s?|" +
        "(?:foi|ta|esta|ja) (?:aceito|confirmado)|aceitaram|(?:esperando|aguardando)(?: (?:ja )?(?:(?:ha|a|faz|tem) )?$HA_TEMPO)?|no aguardo|" +
        "nada ainda|ainda nada|e nada|ate agora nada|nada ate agora|nada do (?:meu )?pedido|e (?:o )?(?:meu )?pedido|e (?:a )?minha (?:marmita|quentinha|comida|pizza|entrega)|e (?:o )?meu lanche|" +
        "(?:faz|fazem|ha|tem) $HA_TEMPO que (?:eu |a gente |nos )?(?:pedi|pedimos|fiz (?:o |meu )?pedido|espero|estou esperando|to esperando)|faz $HA_TEMPO|" +
        "(?:pedi|pedimos) (?:ja )?(?:ha|faz|tem) $HA_TEMPO)\\b",
)
/** "Pedi 12h", "já são 14h": só acompanham o "até agora nada". Sozinhos podem ser a hora que ele quer. */
private val DIZ_A_HORA = Regex("\\b(?:pedi|pedimos|sao) (?:as |ja |era |eram )*\\d{1,2}(?:(?:h|:)\\d{0,2}|hs| horas)|\\bsera que\\b")
private val COMPANHIA_DO_CADE = (
    "oi ola opa ei boa dia tarde noite moca moco amigo amiga gente pessoal ne hein em ai aqui la ja ainda agora hoje mas e o a os as meu minha meus minhas " +
        "pedido pedidos comida marmita marmitas quentinha quentinhas pizza pizzas lanche lanches entrega entregador motoboy por favor pf pfv eu tou esta estamos continuo voces vcs"
    ).split(' ').toSet()
private val NAO_E_LETRA = Regex("[^a-z0-9]+")
/** Sobrou, na frase, alguma pergunta ou cobrança do pedido feito? */
private fun perguntaDoPedido(normalizado: String): Boolean = SITUACAO.containsMatchIn(normalizado) || PERGUNTA_CURTA.containsMatchIn(normalizado) ||
    NAO_CHEGOU.containsMatchIn(normalizado) || HORA_QUE_CHEGA.containsMatchIn(normalizado) || COBRA_NO_ATRASO.containsMatchIn(normalizado)
private val TEMPO_DITO = Regex("\\b$HA_TEMPO\\b")
/** "Nada?" sozinho, ou "e aí, nada?": com a hora passada não é o "de nada" da cortesia. */
private val SO_NADA = Regex("^\\W*((oi|ola|opa|e ai|e|ainda|ate agora|gente|moca|moco)\\W+)*nada\\s*\\?")
private const val NADA_DO_PRATO = "\\bnada d[aeo] (?:entregador\\w*|motoboy|entrega|comida|marmita|quentinha|pizza|lanche|almoco|janta|chegar)\\b"
private const val ESPERANDO_O_PRATO = "\\b(?:esperando|aguardando) (?:pelo |pela |o |a )?(?:meu |minha )?(?:almoco|janta|jantar|cafe|pedido|comida|marmita|quentinha|pizza|lanche)\\b"
/** Depois de "Entregue", é de quem não recebeu. */
private val ESPERA_O_PRATO = Regex("$NADA_DO_PRATO|$ESPERANDO_O_PRATO")
/** Só com o pedido atrasado. No prazo, seguem como recado ou menu. */
private val COBRA_NO_ATRASO = Regex(
    "\\bpassou (muito )?d(a hora|o horario|as \\d)|\\b(era|deveria|devia|ficou de) ((pra|para) )?(ter |ja ter )?cheg(ado|ar)\\b|$NADA_DO_PRATO|" +
        "\\b(ja )?(tem|faz) $HA_TEMPO\\b|\\b$HA_TEMPO (e nada|(ja )?(esperando|aguardando))\\b|\\bmais de (uma|\\d+) horas?\\b|\\bcomo (esta|ta|anda) o pedido\\b|\\bfalta muito (tempo|pra|para)\\b|\\bfiz (o |um |meu )?pedido .*\\be nada\\b|$ESPERANDO_O_PRATO|" +
        "\\b(pedi|pedido|paguei) e nada\\b|\\b(q|que|qual) (o )?(h|hs|hrs?|hora|horas|horario) (que )?(vai )?cheg|\\bninguem (apareceu|veio|chegou)\\b",
)
private const val MAIOR_COBRANCA = 600
private const val RECADO_NO_ATRASO_MS = 3 * 60 * 60 * 1000L
/** "Vai entregar?", "e a entrega?", "pedido 12?": a mensagem inteira. "Vocês entregam no Centro?" continua sendo dúvida. */
private val COBRA_CURTA = Regex(
    "\\W*((oi|ola|opa|e ai|e|mas|gente|moca|moco|bom dia|boa tarde|boa noite)\\W+)*(((voces|vcs|ces) )?(nao )?(vai|vao) (me )?(entregar|mandar)( (o )?meu pedido)?( hoje| logo| ainda)?|" +
        "((voces|vcs|ces) )?(ja )?(entregaram|entregou|mandaram)( (o )?meu pedido)?|a (minha )?entrega|(o )?pedido( (numero |n |#)?\\d+)?(?=\\W*\\?))\\W*",
)
private const val O_PEDIDO_DELE = "(?: (?:o |a |os |as )?(?:meus? |minhas? )?(?:pedidos?|encomenda|comida|entrega|marmitas?|lanches?))?"
private const val ENTREGAR = "(?:entregar|mandar|trazer|ser entregue)"
/** "Quando vão entregar?", "vocês vão entregar hoje ainda?", com o prato já como marmita. Com bairro ou lugar junto não é a mensagem inteira. */
private val QUANDO_ENTREGA = Regex(
    "\\W*(?:(?:oi|ola|opa|e ai|e|mas|gente|moca|moco|entao|bom dia|boa tarde|boa noite)\\W+)*(?:" +
        "(?:quando|(?:a )?que horas?) (?:e )?(?:que )?(?:(?:voces|vcs|vc|ces) )?(?:ainda )?(?:(?:vao|vai) (?:me )?(?:$ENTREGAR|sair)|entregam?|sai)(?: (?:pra|para) entrega)?$O_PEDIDO_DELE" +
        "|(?:(?:voces|vcs|vc|ces) )?(?:(?:vao|vai) (?:me )?$ENTREGAR|entregam?)$O_PEDIDO_DELE (?:quando|(?:a )?que horas?)" +
        "|(?:(?:voces|vcs|vc|ces) )?(?:ainda )?(?:nao )?(?:vao|vai) (?:ainda )?(?:me )?$ENTREGAR$O_PEDIDO_DELE" +
        "|(?:(?:voces|vcs|vc|ces) )?ainda entregam?$O_PEDIDO_DELE)(?: (?:hoje|ainda|logo|agora|amanha|mesmo|ne|aqui|(?:em|na minha) casa|por favor|pfv?))*\\W*",
)
/** "Ok, aguardo" aceita esperar, e fica de fora. */
private val UMA_PALAVRA_DE_COBRANCA = Regex("\\W*((oi|ola|opa|e ai|gente|moca|moco|bom dia|boa tarde|boa noite)\\W+)*(aguardo|((isso|e|que|um)\\W+)*absurdo|alo+)\\W*|\\?[\\s?!]*")
private val BOM_DIA_FLOR = Regex("\\W*bom dia,? flor( do dia)?\\W*")
/** O nome é uma palavra só, e nada vem depois. Com "?" é pergunta. */
private val DIZ_O_NOME = Regex("(?:aqui )?(?:e|eh|(?:eu )?sou) [oa] (\\w+)[^\\w?]*")
private val COISA_DO_PEDIDO = Regex(
    "moto\\w*|boy|rapaz|moc[oa]|menino|entreg\\w*|pedidos?|comida|almoco|janta|jantar|cafe|troco|talher(es)?|guardanapos?|sache|ketchup|maionese|gelo|nota|conta|valor|dinheiro|pix|cartao|maquin\\w*|endereco|brinde",
)
private val CHAMA_ALGUEM = Regex("^\\W*((oi|ola|opa|e ai|alo|gente|bom dia|boa tarde|boa noite)\\W+)*(tem )?alguem (ai|ae|me responde|responde)\\b")
private val NOME_DE_COMIDA = Regex(
    "(marmit\\w*|quentinhas?|pizzas?|lanches?|(x|cheese)?-?(burg\\w*|salada|bacon|tudo|egg)|hambur\\w*|acai|cocas?|guarana|fanta|refri\\w*|cervejas?|heineken|chop\\w*|suco|agua|past(el|eis)|coxinhas?|esfi\\w*|salgad\\w*|kibes?|" +
        "bolos?|doces?|combos?|porc(ao|oes)|bebidas?|sobremesas?|feijoada|frango|carne|bife|peixe|file|picanha|costela|linguica|calabresa|arroz|feijao|macarrao|batatas?|temaki|sushi|cachorro|salada|bacon|queijo|molho)",
)
/** Ao lado de um relato, "quero uma solução", "tem gente na porta" e "tô com fome" não são compra; com o prato ou o "?", são. */
private val MOTIVO_FRACO = Regex("\\bfome\\b|^\\W*((e|que|ai|aqui|eu|so|agora) )*(tem|quero|queria)\\b")
private val FALA_DO_QUE_VENDE = Regex("\\b(cardapio|menu|outro pedido|novo pedido|fazer (um )?pedido|pedir|comprar)\\b|\\b${NOME_DE_COMIDA.pattern}")
private val FALA_DE_COMPRA = Regex(
    "\\b(quero|queria|gostaria|quer|querer|pedir|comprar|encomendar|me ve|cardapio|menu|sabor(es)?|opc(ao|oes)|promoc(ao|oes)|desconto|preco|valor|quanto|custa|vendem?|fazem|servem|trabalham|aceitam?|teria|quais|" +
        "tem(?! (hora|$HA_TEMPO))|qual(?! (o |e o )?(horario|hora|previsao))|o que (tem|vem|vai|sai|voces|vcs)|dia de hoje|prato|serve|talher(es)?|" +
        "quant[oa]s(?! (minutos|horas|tempo))|descont\\w*|barato|ifood|instagram|moro|da (pra|para) comer|vi no status)\\b",
)
/** "Quero fazer meu pedido" e "anota meu pedido" ainda vão pedir. */
private val DO_PEDIDO_DELE = Regex("^(?!.*\\b(fazer|faz|faca|faco|fazendo|anot\\w*|pedir|mandar|novo|outro|proximo|repet\\w*|pix|pag\\w*|cartao|troco)\\b).*\\b(meu|do) pedido\\b")
private val QUER_SABER_DO_PEDIDO = Regex("\\b(pedido|quero|queria|gostaria|tem|qual)\\b")
internal fun soPerguntaDoPedido(normalizado: String): Boolean = PERGUNTA_CURTA.containsMatchIn(normalizado) && !PERGUNTA_DO_DIA.containsMatchIn(normalizado) &&
    DIZ_A_HORA.replace(PERGUNTA_CURTA.replace(normalizado, " "), " ").split(NAO_E_LETRA).all { it.isEmpty() || it in COMPANHIA_DO_CADE || CORTESIA.matches(it) }
/** "Cadê?", "vai demorar?", "já saiu?", "foi cancelado?": o que pergunta quem teve o pedido cancelado. */
private val PERGUNTA_DO_CANCELADO = Regex(
    "\\b(?:cade|onde (?:ta|esta)|(?:vai|vao|ainda|ta|tao|esta|estao) (?:muito |ainda )?(?:demor|atras)\\w*|(?:que horas|quando) (?:que )?(?:vai )?(?:cheg\\w+|sai)|" +
        "(?:vai|ta|esta) cheg\\w+|(?:foi|foram|ta|tao|esta|estao|ficou) (?:mesmo )?cancelad[oa]s?(?: mesmo)?|cancelou|cancelaram)\\b",
)
/** A mensagem é só isso. Com o motivo, o dinheiro ou uma queixa junto sobra palavra, e quem lê é a casa. */
private fun soPerguntaDoCancelado(normalizado: String): Boolean = PERGUNTA_DO_CANCELADO.replace(normalizado, " ").let { resto ->
    (resto != normalizado || PERGUNTA_CURTA.containsMatchIn(normalizado)) &&
        DIZ_A_HORA.replace(PERGUNTA_CURTA.replace(resto, " "), " ").split(NAO_E_LETRA).all { it.isEmpty() || it in COMPANHIA_DO_CADE || CORTESIA.matches(it) }
}
/** O que a cortesia cala no prazo, e que depois da hora prometida cobra. "Ok, aguardo" aceita esperar. */
private val AGUARDA = Regex("\\b(esperando|aguardando|no aguardo)\\b")
private val DIZ_QUE_ESPERA = Regex("\\b(esperando|aguardando|aguardo|aguardar|esperar)\\b")
private val SO_ESPERA = Regex("\\W*(eu )?(ainda )?(to|tou|estou|fico|sigo) (aqui )?(ainda )?(esperando|aguardando|no aguardo)( (aqui|ainda))?\\W*")
private fun soEspera(dito: String): Boolean = SO_ESPERA.matches(dito) || VOU_AGUARDAR.matches(dito) || (ehCortesia(dito) && DIZ_QUE_ESPERA.containsMatchIn(dito))
private val FALA_O_PIX = Regex("\\bpix\\b")
/** O que acompanha "já paguei", "vai demorar?" e "que horas chega?" sem trazer outro assunto. Sobrou outra palavra: a casa também lê. */
private val DA_SITUACAO = (
    "cade kd chega chegam chegar chegando chegue chegou saiu sair saindo vem vindo vir vai vao caminho rota demora demorar demorando demorado demorada demorou falta faltam muito muita pouco mais menos " +
        "minuto minutos min mins hora horas tempo quanto quantos quantas pronto pronta prontos prontas preparo preparando fazendo aceito aceitaram confirmado confirmada confirmaram confirmou recebeu receberam recebido viram viu " +
        "paguei pagou pago paga pagar pagamento pix comprovante transferi transferencia depositei deposito acabei mandei enviei envio mando segue anexo fiz feito cai caiu valor pedi pedimos encomendei previsao entrega entregar entregam entregue entregaram retirar buscar " +
        "sabe saber queria quero gostaria consegue conseguem dizer falar fala diz informar informacao ver verificar pode podem me mim eu nos nossa nosso nao nada fome esperando espero aguardando desde almoco janta jantar atraso atrasado atrasada normal " +
        "assim entao porque pq por pois mesmo vez favor gentileza alguem noticia noticias status situacao andamento quando logo qual tem alguma horario chegada dai"
    ).split(' ').toSet()
/** Além da pergunta da situação, a frase diz outra coisa? [prato] já vem com o prato da casa como marmita. */
private fun trazOutroAssunto(prato: String): Boolean =
    listOf(HORA_DA_CASA, SITUACAO, PERGUNTA_CURTA, HORA_QUE_CHEGA, COBRA_NO_ATRASO, DIZ_A_HORA, TEMPO_DITO).fold(prato) { resto, regra -> regra.replace(resto, " ") }
        .split(NAO_E_LETRA).any { it.isNotEmpty() && it !in COMPANHIA_DO_CADE && it !in PALAVRAS_DE_LIGACAO && it !in DA_SITUACAO && !CORTESIA.matches(it) && !RISADA.matches(it) }
/** "Já paguei", "segue o comprovante", "fiz o pix agora": nada além do pagamento. */
internal fun soFalaDoPagamento(normalizado: String): Boolean = FALA_DE_PIX.containsMatchIn(normalizado) && !trazOutroAssunto(normalizado)
private val AINDA_SEM_NADA = Regex("\\b(esperando|aguardando|no aguardo|nada|pedi|pedimos|fiz|espero)\\b")
private val AQUI = Regex("\\baqui\\b")
private val ESPERA_EM_CASA = Regex("\\b(vindo|a caminho|vem|entrega|entregar|entregador|motoboy)\\b")
private val JA_POSSO_IR = Regex("\\W*((oi|ola|opa|bom dia|boa tarde|boa noite|moca|moco|e|entao)\\W+)*(ja )?(posso|podemos|da pra|da para) (ja )?(ir|passar)( (ai|la|agora|ja|hoje))*\\W*")
private val PERGUNTA_DE_VENDA = Regex("^(voces |vcs |vc )?(tem|teria|vendem?|aceita\\w*|qual|quais|quanto (custa|e|fica))\\b")
/** "Quanto tá a marmita?" é preço. "Quanto tá demorando a marmita" sobra "demorando", e não é. */
private val QUANTO_TA = Regex("^\\W*quanto (?:ta|esta) (?:saindo )?(?:[ao]s? )?")
private val DINHEIRO_DE_VOLTA = Regex(
    "\\b(pix|dinheiro|valor)\\b.*\\b(de volta|cai|cair|caiu)\\b|\\b(de volta|cai|cair|caiu)\\b.*\\b(pix|dinheiro|valor)\\b|\\bcade (o )?meu (pix|dinheiro|valor)\\b",
)

/** "Ele levou meu troco", "não me deu o troco", "ficou me devendo 5 reais". "Leva troco pra 100" e "levou troco?" são do pedido. */
private val TROCO_QUE_NAO_VOLTOU = Regex(
    "\\b((lev|roub|embols|guard|peg)(ou|aram)|(fic|sum)(ou|aram|iu|iram) com)( (meu|o meu|o)(?! troco\\W*\\?)|(?<=com)| (meu|o meu)) troco\\b(?! (pra|para|de)\\b)" +
        "|\\bnao (\\w+ )?(deu|deram|devolv(eu|eram)|troux(e|eram)|mand(ou|aram)|deix(ou|aram)|entreg(ou|aram)|volt(ou|aram)|veio)( com)?( (o|meu|o meu))? troco\\b(?! (pra|para)\\b)" +
        "|\\b(me|nos) (devendo|devem?|deveu) ((o |um |uns |uma )?(troco|dinheiro|valor)|(r\\$ ?)?\\d)",
)
/** "Quero meu troco" cobra. "Deixa meu troco com o porteiro", "traz meu troco" e "quanto é meu troco?" ainda são do pedido. */
private val COBRA_O_TROCO = Regex("(?<!nao )\\b(cade|kd|quero|queria|preciso d[eo]|falt\\w+|sem|devolv\\w+|mand\\w+)( o)? meu troco\\b")
/** Com um pedido em montagem, isto é quem está comprando corrigindo o troco. Só é cobrança se contar de outra vez. */
private val TROCO_TALVEZ = Regex("\\b(falt(ou|ando|aram)|cade|kd|esquec(eu|eram)( d[eo])?)( o)? troco\\b|\\btroco (\\w+ )?(\\w+ )?(errado|a menos|faltando|incompleto)\\b")
private val DE_OUTRA_VEZ = Regex("\\b(ontem|anteontem|outra vez|ultima vez|outro dia|semana passada|mes passado|veio|vieram)\\b")
private const val VALOR_DITO = "(?:r\\$ ?)?(?:\\d{1,4}(?![\\d-])|dez|vinte|trinta|quarenta|cinquenta|sessenta|setenta|oitenta|noventa|cem|cento|duzentos|quinhentos|mil|(?:uma )?nota)"
/** "Troco pra 100", "troco errado, é pra 50": o valor que ele vai dar ao entregador. */
private val TROCO_PRA_QUANTO = Regex("\\btroco\\b[^.!?]{0,30}?\\b(?:pra|para|p)\\b/? ?$VALOR_DITO")
/** "Tem troco?", "vocês levam troco": ainda vai comprar. "Traz o troco" é o que ficou para voltar. */
private val TROCO_DE_QUEM_COMPRA = Regex("(?<!nao )\\b(tem|lev(a|am|ar|e|em)|tra(z|zem|ga|gam))( (um|algum))? troco\\b")
/** "Sem troco" que se pede. "Fiquei sem troco" e "sem troco de novo" é o que faltou. */
private val TROCO_DITO_NO_PEDIDO = Regex("(?<!\\b(?:fiquei|ficamos|ficou|saiu|foi|veio|chegou|dar) )\\b(sem|com|(nao )?precis(o|a) de|nao quero) troco\\b(?! de novo\\b)")
private val JA_COMPROU = Regex("\\b(paguei|pagamos|dei|comprei|compramos|pedi|pedimos|recebi|recebemos|cheg(ou|aram)|veio|vieram|entreg(ou|aram)|comi|comemos)\\b")
/** Só depois da entrega: aí o troco sem valor já é o que não voltou. */
internal fun falaDoTroco(normalizado: String): Boolean = TROCO.containsMatchIn(normalizado) && listOf(TROCO_PRA_QUANTO, TROCO_DE_QUEM_COMPRA).none { it.containsMatchIn(normalizado) }
private val TROCO = Regex("\\btroco\\b")

/** "Quero meu dinheiro", "paguei dobrado", "tão me cobrando de novo", "isso é golpe". "Já paguei" e "paguei em 2x" não entram. */
private val COBRANCA_ERRADA = Regex(
    "\\bquero (o )?meu (dinheiro|pix)\\b(?! (trocado|copia|chave|pra pagar|para pagar))" +
        "|\\b(paguei|pagamos)( (o|no|pix|pedido|cartao|isso|ja|sem|querer))* (duas vezes|2 vezes|2 ?x|a mais|em dobro)\\b" +
        "|\\b(mandei|mandamos|fiz|fizemos|enviei|transferi)( (o|um|esse|meu))? (pix|dinheiro|pagamento)( sem querer)? (duas vezes|2 vezes|2 ?x|em dobro|a mais)\\b" +
        "|\\b(cobraram|cobrou|cobrado|descontaram|descontou)( (me|a gente|no|o|meu|cartao|pix|a taxa|a entrega))* (a mais|duas vezes|2 vezes|2 ?x|errado|em dobro)\\b" +
        "|\\b(paguei|pagamos)( (o|no|em|pix|pedido|cartao|isso|tudo|ja))* ($DOBRADO)\\b" +
        "|\\bcobr(aram|ou|ando|ado|ar)( \\w+){0,3} (duas vezes|2 vezes|2 ?x|$DOBRADO)\\b|\\bcobranca (a mais|errada|$DOBRADO)\\b" +
        "|\\b(me|nos) cobrando\\b|\\bcobr(ou|aram|ando|ar)\\b.*\\bja (paguei|pagamos)\\b|\\bja (paguei|pagamos)\\b.*\\bcobr(ou|aram|ando)\\b" +
        "|\\b(debitou|debitaram|(passou|passaram) (o |no )?(meu )?cartao)( (o|no|do|meu|pix|cartao|valor))* (duas vezes|2 vezes|2 ?x|$DOBRADO)\\b" +
        "|\\b(pix|dinheiro|valor|pagamento|cartao),? (e )?(ja )?(saiu|foi|passou|entrou|debitou) ((descont|debit|cobr|pass)ad[oa] )?(duas vezes|2 vezes|em dobro|dobrado|duplicado|repetido)\\b" +
        "|\\b(ter que|tenho que|preciso|que eu) pag(ar|ue) (\\w+ )?($DOBRADO)\\b|\\b(golpe|golpistas?|fraude)\\b",
)
private const val DOBRADO = "dobrad[oa]|duplicad[oa]|(em |o )?dobro|em duplicidade|indevid[oa]|repetid[oa]|de novo|outra vez|novamente"

/** "Cadê meu Pix de volta?", "o Pix caiu?": só a casa olha o banco. Passa na frente de qualquer pergunta, como a alergia. */
internal fun cobraDinheiro(normalizado: String): Boolean = listOf(DINHEIRO_DE_VOLTA, COBRANCA_ERRADA, TROCO_QUE_NAO_VOLTOU).any { it.containsMatchIn(normalizado) } ||
    (COBRA_O_TROCO.containsMatchIn(normalizado) && !TROCO_PRA_QUANTO.containsMatchIn(normalizado)) || (TROCO_TALVEZ.containsMatchIn(normalizado) && DE_OUTRA_VEZ.containsMatchIn(normalizado))

private val DEVOLVEU_TUDO = Regex(DEVOLVEU_O_QUE_COMEU)
private val FALA_DE_DINHEIRO = Regex(PALAVRA_DE_DINHEIRO)
private val DEVOLVER = Regex("\\b(estorn|reembols|devolv)\\w*")

/** Entregue há menos de 4 horas: a comida ainda é o assunto. */
internal fun entregueHaPouco(o: Order, agora: Long): Boolean = o.status == OrderStatus.DELIVERED && o.deliveredAt?.let { agora - it in 0L until ENTREGUE_RECENTE_MS } == true
private const val ENTREGUE_RECENTE_MS = 4 * 3_600_000L

/**
 * Do que fala quem já está esperando a casa. Só estes assuntos, e o recado de quem já recebeu a comida, tocam de novo: na dúvida entre eles e o silêncio, toca. Quem passou mal
 * por causa da comida fala de uma coisa só, e não também de queixa. [entregue]: com a comida já na mão dele, "e o troco?" é dinheiro que faltou.
 */
internal fun assuntosGraves(normalizado: String, cardapio: CardapioDaCasa? = null, entregue: Boolean = false): List<AssuntoGrave> = buildList {
    val passouMal = passouMalNaEspera(normalizado)
    // "Castanha me dá coceira" é um assunto só, a alergia: dois avisos da mesma frase ensinam a casa a não olhar.
    val costume = passouMal && contaOCostume(normalizado)
    if (costume || falaDeAlergia(normalizado, cardapio)) add(AssuntoGrave.ALERGIA)
    if (passouMal && !costume) add(AssuntoGrave.PASSOU_MAL)
    if ((PEDE_CANCELAR.containsMatchIn(normalizado) && !NAO_CANCELA.containsMatchIn(normalizado)) || naoQuerMais(normalizado) || naoQuerComMaisCoisa(normalizado)) add(AssuntoGrave.CANCELAR)
    // "Devolve meu dinheiro" é dinheiro, e não queixa do pedido.
    val semDevolver = DEVOLVER.replace(normalizado, " ")
    val naoRecebeu = NAO_CHEGOU.containsMatchIn(normalizado) && !PERGUNTA_DE_QUEM_VAI_COMPRAR.containsMatchIn(normalizado) && !PERGUNTA_DO_DIA.containsMatchIn(normalizado)
    val deDinheiro = cobraDinheiro(normalizado)
    if (!passouMal && (reclama(semDevolver) || queixaDoQueChegou(normalizado, cardapio) || (naoRecebeu && !deDinheiro) || queixaDoEntregador(normalizado))) add(AssuntoGrave.QUEIXA)
    if (deDinheiro || (DEVOLVER.containsMatchIn(normalizado) && !(passouMal && DEVOLVEU_TUDO.containsMatchIn(normalizado) && !FALA_DE_DINHEIRO.containsMatchIn(normalizado))) || PAGOU.containsMatchIn(normalizado) || (entregue && falaDoTroco(normalizado))) add(AssuntoGrave.DINHEIRO)
}

/** "Veio errado", "faltou a bebida": a casa precisa saber, qualquer que seja a mensagem esperando para sair. */
internal fun reclama(normalizado: String): Boolean = PROBLEMA.containsMatchIn(normalizado)

/** Cancelar, reclamar ou mudar: mesmo com outra resposta ainda saindo, isto não pode ser engolido. */
internal fun querMexerNoPedido(normalizado: String): Boolean =
    reclama(normalizado) || CANCELAR.containsMatchIn(normalizado) || falaDeMudanca(normalizado) || naoQuerMais(normalizado) || naoQuerComMaisCoisa(normalizado) ||
        queixaDoQueChegou(normalizado)

/** "A chave tá dando erro", "essa chave pix não funciona". "A chave do portão não abre" é outra. */
internal fun chaveComErro(normalizado: String): Boolean = CHAVE_COM_ERRO.containsMatchIn(normalizado)
private val CHAVE_COM_ERRO = Regex(
    "^((oi|ola|opa|moca|moco|gente|olha|entao|mas|bom dia|boa tarde|boa noite)\\W+)*((a|as|essa|esta|sua) )?(chave|qr ?code)( (do )?pix)?( que \\w+ \\w+)? (?!d[aeo] )" +
        ".*\\b(erro|errad[ao]|invalid[ao]|nao (funciona|funcionou|existe|deu|da|vai|foi|aceita|aceitou|encontra|encontrou|acha|achou|passa|passou|entra|entrou|pega|pegou))\\b",
)

/**
 * No meio de um pedido novo, só a queixa do que já chegou: "endereço errado" e "escolhi errado" são do pedido de agora. Com número pode ser rua, a
 * não ser que ele diga o que o número é: "o pedido 12 veio errado", "veio 1 marmita errada".
 */
internal fun queixaDeOutroPedido(normalizado: String): Boolean = reclama(normalizado) && JA_CHEGOU.containsMatchIn(normalizado) &&
    (normalizado.none { it.isDigit() } || (NUMERO_DO_PEDIDO.containsMatchIn(normalizado) && !COMECA_COM_RUA.containsMatchIn(normalizado)))
private val NUMERO_DO_PEDIDO = Regex("\\bpedido\\W+(numero |n[º°o.]? ?)?#?\\d{1,4}\\b|#\\d{1,4}\\b|\\b\\d{1,2} ($COMIDA|$BEBIDAS)\\b")

/** Cancelar o pedido, de qualquer jeito que se diga. "Cancela a coca" muda um item, e "não cancela" é o contrário. */
internal fun cancelaOPedido(normalizado: String): Boolean =
    PEDE_CANCELAR.containsMatchIn(normalizado) && !NAO_CANCELA.containsMatchIn(normalizado) && !CANCELA_OUTRA_COISA.containsMatchIn(normalizado)

/** "Cancela porque já paguei", "cancela, o de ontem veio errado": esvaziar o carrinho engoliria o que a casa precisa ler ([desiste]). */
private fun cancelaEContaMais(normalizado: String): Boolean = cancelaOPedido(normalizado) &&
    (PAGOU.containsMatchIn(normalizado) || avisaQuePagou(normalizado) || cobraDinheiro(normalizado) || (reclama(normalizado) && JA_CHEGOU.containsMatchIn(normalizado)))

/** "Não quero mais, já paguei": o dinheiro que saiu só a casa vê, no menu ou montando. "Não quero mais" sozinho segue com o robô. */
private fun naoQuerEJaPagou(normalizado: String): Boolean =
    (cancelaOPedido(normalizado) || naoQuerMais(normalizado) || naoQuerComMaisCoisa(normalizado)) && avisaQuePagou(normalizado)

/** No menu, palavras que o robô sabe responder ou passar para a casa. O segundo balão ("oi" e logo "entregam no Centro?") não pode sumir. */
internal fun temAssunto(normalizado: String): Boolean =
    dizAlgoDoMenu(normalizado) || reclama(normalizado) || CANCELAR.containsMatchIn(normalizado) || SITUACAO.containsMatchIn(normalizado) ||
        soPerguntaDoPedido(normalizado) || COBRA_NO_ATRASO.containsMatchIn(normalizado) || naoChegou(normalizado) || naoQuerMais(normalizado) || naoQuerComMaisCoisa(normalizado) || queixaDoQueChegou(normalizado) ||
        aindaEspera(normalizado) || queixaDoEntregador(normalizado)

/** Com o menu e um aviso ainda na fila: o que a casa precisa saber não pode ser engolido pelo balão seguinte. */
internal fun naoPodeSumir(normalizado: String): Boolean = reclama(normalizado) || queixaDoQueChegou(normalizado) || naoQuerMais(normalizado) ||
    naoQuerComMaisCoisa(normalizado) || naoChegou(normalizado) || aindaEspera(normalizado) || queixaDoEntregador(normalizado)
/** Diz que pagou, e não está escrevendo o endereço ("Rua Pix Feito, 12") nem respondendo como vai pagar ("pago dinheiro", "pix ok"). */
internal fun avisaQuePagou(normalizado: String): Boolean =
    dizQuePagou(NAO_E_O_PAGAMENTO.replace(normalizado, " ")) && !COMECA_COM_RUA.containsMatchIn(normalizado) && !COMO_VAI_PAGAR.matches(normalizado)
/** "Quem paga é minha mãe", "em frente ao depósito que foi do João". "A conta tá paga" e "fiz o depósito" são. */
private val NAO_E_O_PAGAMENTO = Regex("(?<!\\b(?:ta|esta|foi|ja) )\\bpaga\\b|\\b(?:ao|do|no|pelo) deposito\\b")
private val COMO_VAI_PAGAR = Regex(
    "\\W*(?:(?:eu|entao|ok|sim|vai ser|vou de|pode ser)\\W+)*(?:pago\\b\\W*)?(?:(?:pix|cartao|dinheiro|credito|debito|especie|maquininha|no|na|em|com|de|a|o|via|por)\\b\\W*)*" +
        "(?:(?:ok|certo|pronto|mesmo|sim|por favor|pfv?|obrigad[oa])\\b\\W*)*",
)
private val COMECA_COM_RUA = Regex("^\\W*(rua|r|av|avenida|travessa|tv|alameda|praca|rodovia|estrada|beco|viela|vila|quadra|qd|lote|condominio|conjunto|residencial|edificio|predio|bloco|sitio|chacara|fazenda)\\b")
/** O recado do Pix recusado pede resposta: fora o obrigado e o voto, qualquer "ok, aguardo" pode ser de quem pagou. */
internal fun podeSerDoPixRecusado(normalizado: String, pix: Order?, agora: Long): Boolean =
    pix?.cancelledAt?.let { agora - it < RESPOSTA_AO_CANCELAMENTO_MS } == true && !soObrigado(normalizado) && !soVotos(normalizado)
private val PIX_DE_VOLTA = Regex("\\b(de volta|meu (pix|dinheiro|valor|reembolso)|cair|caiu|ja (fiz|paguei|mandei|transferi)$O_QUE_NAO_E_DINHEIRO)\\b|\\b(previsao|prazo)\\b.*\\b(pix|dinheiro|meu valor)\\b|\\b(devolucao|reembolso|estorno)\\b")
/** "Já mandei a localização" não é pagamento; "já fiz o pix desse pedido" é, mesmo citando o pedido. */
private val PAGOU = Regex(
    "\\b((ja )?(transferi|depositei)|(ja )?(fiz|mandei|feito)\\b.*\\b(pix|dinheiro|valor|transferencia|deposito)" +
        "|ja (fiz|mandei)$O_QUE_NAO_E_DINHEIRO|paguei|comprovante)\\b",
)
private val FALA_DE_PIX = Regex("\\b(pix|pag(uei|o|amento)|comprovante|dinheiro|transfer\\w*|fiz)\\b")
/** Pagar em qualquer forma: "tá pago", "acabei de pagar", "pagamos", "o depósito". */
private val PAGAR = Regex("\\bpag(?!in|od)\\w+|\\bdeposit\\w+")
private val QUER_PEDIR = Regex("\\b(?:quero|queria|vou) (?:pedir|(?:fazer )?(?:um |uma )?(?:outro |novo )?pedido)\\b")
private val DINHEIRO_PARA_GASTAR = Regex("\\bgast(?:ar|o)\\b|\\bo que (?:(?:voces|vcs|ces) )?(?:tem|vendem?)(?: (?:hoje|ai|agora|de bom|(?:pra|para) comer))*\\W*$")
/** O menu com itens guardados diz "mande 1 para continuar". */
private val CONTINUAR = Regex("\\W*(?:(?:quero|vou|vamos|pode|sim|pra|para)\\W+)*continua(?:r|mos)?\\W*")
private const val QUANTIA = "(?:valor|quantia|grana|reais|r\\$ ?\\d+|\\d+,\\d\\d)"
/** Logo depois de "já mandei". "Foto" fica de fora: pode ser o comprovante. */
private const val O_QUE_NAO_E_DINHEIRO = "(?! (?:(?:o|a|os|as|um|uma|meus?|minhas?|ess[ea]|est[ea]|outr[oa]|nov[oa]|ai|aqui|pra|para|voces?|vcs) ){0,3}" +
    "(?:localizacao|endereco|pedidos?|mensagem|mensagens|msgs?|cep|bairro|complemento|nome|rua|numero)\\b)"
/** O dinheiro que já saiu, dito sem "pix" nem "paguei": "enviei os 40 reais", "o valor saiu da conta", "e meus 40 reais?", "tá quitado". */
private val DINHEIRO_QUE_SAIU = Regex(
    "\\b(?:envi(?:ei|amos)|mand(?:ei|amos)|pass(?:ei|amos)) (?:\\S+ ){0,3}$QUANTIA\\b" +
        "|\\bja (?:envi(?:ei|amos)|mand(?:ei|amos))\\b$O_QUE_NAO_E_DINHEIRO" +
        "|\\b$QUANTIA\\b.*\\b(?:envi(?:ei|amos|ad[oa]s?)|mand(?:ei|amos|ad[oa]s?)|sa(?:iu|iram)|ja (?:foi|foram))\\b|\\benviad[oa]s? (?:o|a|os|as) $QUANTIA\\b" +
        "|\\b(?:sa(?:iu|iram)|descont(?:ou|aram|ado))\\b.*\\bconta\\b|\\bdebit(?:ou|aram|ad[oa]s?)\\b|\\bquit(?:ei|amos|ou|ad[oa]s?)\\b",
)
/** Pode ser o dinheiro que saiu, ou de quem passou na porta e quer gastar: "já passei", "meus 40 reais", "meu valor". */
private val DINHEIRO_TALVEZ = Regex("\\bja pass(?:ei|amos)\\b$O_QUE_NAO_E_DINHEIRO|\\bmeus? (?:valor\\b|(?:r\\$ ?)?\\d+(?:,\\d\\d| reais)\\b|r\\$ ?\\d+)")
/**
 * Dito perto do recado de cancelamento, a casa ainda precisa ler: queixa, ou dinheiro que pode ter saído da conta dele. Mais larga que [PAGOU]
 * de propósito: aqui um aviso a mais custa pouco, e um a menos custa o dinheiro do cliente.
 */
internal fun queixaOuPagamento(normalizado: String): Boolean = naoPodeSumir(normalizado) || cobraDinheiro(normalizado) ||
    PAGOU.containsMatchIn(normalizado) || FALA_DE_PIX.containsMatchIn(normalizado) || PAGAR.containsMatchIn(normalizado) || DINHEIRO_QUE_SAIU.containsMatchIn(normalizado) || DINHEIRO_TALVEZ.containsMatchIn(normalizado)
private val TELAS_DE_SIM = setOf(Tela.IDADE, Tela.QUANTAS, Tela.QUANTIDADE)
/** "Sim", "já", "já tinha feito", "fiz sim, moça", "ok, aguardo": a frase inteira, para não tomar o lugar de um pedido novo. */
private val DIZ_QUE_FEZ = Regex(
    "\\W*(?:(?:oi+|ola|moc[oa]|gente|eu|entao|ah|ok|olha|certo|ta bom|beleza|blz|obrigad[oa])\\W+)*(?:s|ss+|sim+|ja|fiz|isso|aham|uhum|claro|com certeza|pode devolver|devolv\\w+" +
        "|(?:tinha )?feito|pronto|(?:(?:estou|to|tou|fico|estamos|ficamos) )?(?:no aguardo|aguardando)|aguardo)" +
        "(?:\\W+(?:aguardo|aguardando|no aguardo|estou|to|fico|pronto|ok|certo|sim|ja|fiz|eu|o|pix|isso|mesmo|claro|por favor|pf|pfv|favor|obrigad[oa]|moc[oa]|viu|foi|tinha|feito|hoje|ontem|agora|e|meu|dinheiro|valor))*\\W*",
)
private val ESTA_CERTO = Regex("\\W*(?:esta |ta )?certo\\W*")
/** "Já manda a chave" tem pressa, e não responde a nada: ali o "já" só vale com a vírgula. */
private val COMECA_COM_SIM = Regex("^\\W*(?:(?:(?:ok\\W+)?sim+|isso|fiz|claro|aham|uhum|ja(?!\\s+\\w.*\\b(?:chaves?|qr|qrcode|copia)\\b))\\W+)+")
/** E-mail e chave aleatória, lidos de uma vez (`?>`): um texto cheio de "@" e pontos não pode prender o robô tentando cada divisão. */
private const val CHAVE_ESCRITA = "(?>[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+|[0-9a-f]{8}-?(?:[0-9a-f]{4}-?){3}[0-9a-f]{12})"
/** Celular, CPF e CNPJ, com ou sem pontos. Um número comprido demais não é chave, e não se tenta dividir em vários. */
private const val CHAVE_EM_NUMEROS = "(?:\\d[ .()/-]{0,2}){10,14}(?!\\W*\\d)"
private const val JUNTO_DE_DEVOLVER = "(?:\\W+(?:o|a|e|eh|meu|minha|pix|dinheiro|valor|tudo|isso|por|favor|pf|pfv|para|pra|mim|me|em|na|no|nessa|nesse|conta|mesm[oa]|chave|cpf|celular|numero|agora|hoje|ja|sim|entao|ai|de|volta|obrigad[oa]|moc[oa]|viu))*"
private val CHAVE_EM_TEXTO = Regex(CHAVE_ESCRITA)
private val PEDE_DEVOLVER = Regex(
    "\\W*(?:(?:pode[mr]?|quero|queria|gostaria|que|voces?|vcs?|a|casa|me|eu|moc[oa]|entao|ai|e|por|favor|pf|pfv)\\W+)*devolv\\w+" +
        "$JUNTO_DE_DEVOLVER(?:\\W+(?:$CHAVE_EM_NUMEROS|$CHAVE_ESCRITA)$JUNTO_DE_DEVOLVER)?\\W*",
)
/** "Minha chave é 34 99999-0000, Ana". O CEP com a rua não entra: são menos de 10 números seguidos. */
private val SO_A_CHAVE = Regex(
    "\\W*(?:(?:a|o|e|eh|minha|meu|chave|pix|cpf|cnpj|celular|cel|telefone|tel|numero|zap|whats\\w*|e-?mail|aleatoria|segue|sim|ja|fiz)\\W+)*" +
        "(?:(?:\\d[ .()/-]{0,2}){10,14}|$CHAVE_ESCRITA)(?:\\W.*)?",
)
private const val SIM_REPETIDO_MS = 60_000L
private const val RESPOSTA_AO_CANCELAMENTO_MS = 2 * 3_600_000L
private const val PARTE_DO_ENDERECO = "(?:n|n[º°o]|num|numero|casa|ap|apt|apto|apartamento|bloco|bl)[ .:]*\\d{1,5} ?[a-z]?"
private val COMPLETA_O_ENDERECO = Regex("\\W*(?:(?:e|eh|o|a|meu|minha) )*$PARTE_DO_ENDERECO(?:[ ,.e-]+$PARTE_DO_ENDERECO)*\\W*")
/** "Nº 2" com o menu na tela é a opção 2, e não a casa 2. */
private val SO_A_OPCAO_COM_N = Regex("\\W*(?:n|n[º°o]|num|numero)[ .:]*[1-5]\\W*")
/**
 * "O número é 3", "é o 3": fora do menu não há opção na tela, e isso é a casa dele. "3" e "opção 3" seguem como opção.
 * O "º" de "nº 2" conta como sinal: com `n[º°o]` ao lado de `n` e de `no`, cada "no" repetido dobrava o trabalho e o robô parava.
 */
private val NUMERO_DITO = Regex("\\W*(?:(?:oi|ola|na verdade|o certo|o|a|meu|minha|e|eh|n|num|numero|casa|da|no|na)\\W+)+[1-5]\\W*")
private val NUMERO_SOLTO = Regex("(?:r\\$ ?)?(\\d+)(?:[.,]\\d+)*(?: ?[a-z])?\\W*")
/**
 * Com pedido na casa: "120", "120b", "casa 3 bloco 5" e o valor do troco; "nº 2" também, fora do menu. O texto vai como ele escreveu, porque
 * "nº 2" já lido vira a opção 2. Do 5 para cima não é opção de tela nenhuma, menos o próprio 5 no menu.
 */
private fun numeroQueNaoEOpcao(escrito: String, noMenu: Boolean): Boolean {
    val dito = Normalizer.normalize(escrito.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
    if (noMenu && SO_A_OPCAO_COM_N.matches(dito)) return false
    if (COMPLETA_O_ENDERECO.matches(dito) || (!noMenu && NUMERO_DITO.matches(dito))) return true
    // "O 120" e "é 120" também não são opção: o que decide é o número, e não a palavra antes dele.
    if (parseMenuNumber(escrito)?.let { it > 5 || (it == 5 && !noMenu) } == true) return true
    val numero = NUMERO_SOLTO.matchEntire(dito)?.groupValues?.get(1)?.trimStart('0') ?: return false
    return numero.length > 1 || numero.singleOrNull()?.let { it > '5' || (it == '5' && !noMenu) } == true
}
private const val CHAMAR_A_CASA = "Para chamar a casa, mande *falar com a casa*."
private const val MAX_PARADAS = 10
/** As perguntas em que ele responde pelo número. Rua e observação já são texto livre, e a idade só vale depois de lida. */
internal fun perguntaQueEsperaNumero(p: Pedido): Boolean = when (p.parte) {
    Parte.MONTANDO -> p.montagem.tela !in TELAS_SEM_ITEM && p.montagem.tela != Tela.CARRINHO && p.montagem.tela != Tela.IDADE
    Parte.RECEBER, Parte.BAIRRO, Parte.CONFERE_ENDERECO, Parte.PAGAMENTO, Parte.TROCO, Parte.RESUMO -> true
    else -> false
}

/** As listas e o carrinho. Ali o prato escrito na pressa já é procurado; o recado ("sem cebola" logo que o prato entrou) também não pode sumir. */
internal fun ondeSoORecadoVale(p: Pedido): Boolean = p.parte == Parte.MONTANDO && (p.montagem.tela in TELAS_SEM_ITEM || p.montagem.tela == Tela.CARRINHO)

internal val TELAS_SEM_ITEM = setOf(Tela.INICIO, Tela.CATEGORIAS, Tela.ITENS, Tela.VARIOS, Tela.BUSCA)
private val TROCA_DE_ITEM = Regex("\\btro(?:car?|cando|que)\\b|\\bem vez d|\\bno lugar d|\\b(?:muda|mudar|mude|substitu\\w+) .*\\b(?:por|pel[oa]s?|pra|para)\\b")
/** Mensagem enorme não é saudação: "oi oi oi..." com milhares de letras estourava a pilha desta regra. */
private fun soSaudacao(dito: String): Boolean = dito.length <= MAX_LETRAS && SAUDACAO.matches(dito)
private val SAUDACAO = Regex("\\W*((oi+|ola|opa|bom dia|boa tarde|boa noite|e ai|(tudo|td) (bem|bom|certo)|como vai)\\W*)+")

/** Duas palavras ou mais que não são saudação nem agradecimento: ele quer dizer alguma coisa. */
internal fun ehRecado(normalizado: String): Boolean =
    normalizado.split(' ').count { p -> p.any { it.isLetter() } } >= 2 && !soSaudacao(normalizado) && !ehCortesia(normalizado, comSim = true)

/** No WhatsApp quase ninguém põe o "?": "vcs aceitam cartao" também é pergunta. Só começos que nunca são rua nem recado. */
internal fun ehPergunta(escrito: String): Boolean =
    escrito.trim().endsWith('?') || com.barberflow.app.cardapio.ehPergunta(normalizeCommand(escrito))

/** Só agradecimento, "ok" ou figurinha digitada (👍). [normalizado] já vem minúsculo e sem acento. */
internal fun ehCortesia(normalizado: String, comSim: Boolean = false): Boolean {
    if (normalizado.none { it.isLetterOrDigit() }) return normalizado.any { !it.isWhitespace() && it != '?' }
    val palavras = normalizado.split(' ').map { p -> p.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
    return palavras.size <= 6 && palavras.all { CORTESIA.matches(it) || (comSim && it == "sim") }
}

/** "Feliz natal", "boas festas", "bom fim de semana". O nome da data sem o voto ("abrem no natal?") é pergunta. */
private val VOTO = Regex(
    "\\b((um|uma|tenham?|desejo|desejamos) )*(feliz|bom|boas?|otim[oa]s?|excelente|prosper[oa]|abencoad[oa]|maravilhos[oa]) (e (feliz|prosper[oa]|abencoad[oa]) )?" +
        "(natal|ano novo|ano|reveillon|pascoa|festas|entradas|aniversario|passagem( d[eo] ano)?|(fim|final) de (semana|ano)|fds|feriad(o|ao)|semana|virada( d[eo] ano)?|carnaval|domingo|sabado|segunda|terca|quarta|quinta|sexta|20\\d\\d|dia d[ao]s? (maes?|pais?|namorados|criancas))\\b|\\b(tenham? (um |uma )?|um |uma )(bom|boa|otim[oa]|excelente|abencoad[oa]) (dia|tarde|noite)\\b",
)
/** "Bom apetite", "obrigada, bom almoço": a mensagem inteira. "Quero um bom almoço" compra. */
private val BOA_REFEICAO = Regex("\\W*(((ok|ta|bom|certo|muito|obrigad[oa]|valeu|vlw)\\W+)*(bom|boa|otim[oa]) (apetite|almoco|jantar|janta|lanche|descanso)|bom trabalho)( (pra|para|a) (voces?|vcs?|todos))?( tambem)?(\\W+(obrigad[oa]|valeu|vlw))?[.! ]*")
/** O que se deseja junto do voto: "que deus abençoe", "muita saúde", "obrigada pela atenção", "vocês são demais". */
private val JUNTO_DO_VOTO = (
    "que te lhe abencoem proteja ilumine guarde senhor jesus cristo ceu muita muitas saude paz amor alegria alegrias luz sucesso prosperidade felicidade felicidades bencaos realizacoes cheio cheia tudo " +
        "sua seu suas seus vida lar pela pelo atencao atendimento carinho parceria sempre sao demais queridos querida querido"
    ).split(' ').toSet()
private val RETRIBUI = Regex("\\bigualmente\\b|\\b(pra|para) (voces?|vcs?) tambem\\b")
private val A_QUEM = Regex("(,|\\be\\b|\\b(pra|para|a) (voces?|vcs?|todos|todas)( tambem)?\\b|\\b(voces?|vcs?)\\b|\\b((a|pra|para|toda|sua|da) )*(familia|equipe)( toda)?\\b|\\btodos\\b)")
/** O voto e as pessoas a quem ele vai: "feliz natal pra vocês e toda a família". */
private val VOTO_A_ALGUEM = Regex("(${VOTO.pattern})(\\W*${A_QUEM.pattern})*")
internal fun semVotos(normalizado: String): String {
    if (!VOTO.containsMatchIn(normalizado)) return normalizado
    val resto = VOTO_A_ALGUEM.replace(normalizado, " ").replace(Regex("\\s+"), " ").trim().trimStart { !it.isLetterOrDigit() }
    return resto.ifEmpty { normalizado }
}
/** Só votos, com ou sem agradecimento junto. */
internal fun soVotos(normalizado: String): Boolean {
    if (BOA_REFEICAO.matches(normalizado)) return true
    if ('?' in normalizado || !(VOTO.containsMatchIn(normalizado) || RETRIBUI.containsMatchIn(normalizado))) return false
    val resto = A_QUEM.replace(RETRIBUI.replace(VOTO.replace(normalizado, " "), " "), " ").replace(Regex("\\s+"), " ").trim()
    return resto.none { it.isLetterOrDigit() } || ehCortesia(resto) || resto.split(NAO_E_LETRA).all { it.isEmpty() || it in JUNTO_DO_VOTO || CORTESIA.matches(it) }
}

private val UM_OI = Regex("\\b(oi+|ola|opa|e ai|(bom|boa) (dia|tarde|noite)|(tudo|td) (bem|bom|certo|joia)|como (vai|vao|esta|estao))\\b")
/** A quem ele fala, e o que se diz só para ser gentil. */
private val CHAMA_POR = (
    "moca moco gente pessoal povo galera turma amigo amiga amigos amigas querido querida queridos lindo linda amor bem flor chefe chefia patrao patroa irmao mano mana vizinho vizinha sumido sumida rapaz menino menina " +
        "senhor senhora senhores dona seu meu minha meus minhas voce voces vc vcs ai aqui por ne viu hein hoje novo nova e a o as os da do"
    ).split(' ').toSet()

/**
 * A frase inteira é cumprimento, voto de festa ou agradecimento, a quem ele fala e gentileza: "boa noite, minha querida", "feliz natal aí pra vocês",
 * "obrigado, chefe". Uma palavra que não seja disso ("boa noite, sou celíaca") já conta alguma coisa.
 */
internal fun soCumprimenta(normalizado: String): Boolean {
    if (listOf(UM_OI, VOTO, RETRIBUI, AGRADECE).none { it.containsMatchIn(normalizado) } || pedeGente(normalizado)) return false
    return listOf(RETRIBUI, VOTO, UM_OI, A_QUEM).fold(normalizado) { resto, regra -> regra.replace(resto, " ") }.split(NAO_E_LETRA)
        .all { it.isEmpty() || it in CHAMA_POR || it in JUNTO_DO_VOTO || CORTESIA.matches(it) || RISADA.matches(it) }
}

private const val MAX_PALAVRAS_ELOGIO = 8
private val ELOGIO_NUCLEO = Regex(
    "(chegou|chegaram|recebi|recebemos|delicia|delicios[oa]s?|gostos[oa]s?|saboros[oa]s?|maravilhos[oa]s?|excelente|sensacional|caprichad[oa]s?|certinh[oa]|certo|obrigad[oa]|brigad[oa]|obg|valeu|vlw|agradec(o|emos)|ok|okay|blz|beleza|joia|combinado|tchau|amem|adorei|adoramos|amei|amamos|gostei|gostamos|parabens|aprovad[oa]|espetacular|incrivel|divin[oa]|servid[oa]|bom|boa|otim[oa]|perfeit[oa]|maravilha|show|top)",
)
private val GOSTOU = Regex("\\b(delicia|delicios[oa]s?|gostos[oa]s?|maravilhos[oa]s?|excelente|otim[oa]|perfeit[oa]|adorei|adoramos|amei|amamos|gostei|gostamos|parabens)\\b")
private val ELOGIO_APOIO = setOf(
    "o", "a", "os", "as", "um", "uma", "e", "de", "do", "da", "que", "ja", "aqui", "tudo", "todo", "toda",
    "bem", "muito", "super", "demais", "bastante", "ta", "esta", "tava", "estava", "ficou", "veio", "foi",
    "mesmo", "viu", "pessoal", "galera", "gente", "comida", "pedido", "entrega", "rapido", "rapida", "rapidinho",
    "certa", "quentinha", "quentinho", "pelo", "pela", "atendimento", "voces", "vcs", "deus", "abencoe", "dia", "tarde", "noite", "trabalho",
)
private val RISADA = Regex("k{2,}|(rs)+|(ha){2,}h?|(he){2,}h?")
/** "Uma quentinha, obrigada" é compra, e "ok, e o pedido" é cobrança: com estas palavras, só agradecer não basta para calar. */
private val COISA_PEDIDA = Regex("(pedido|entrega|comida|quentinh[oa])")
private val PEDE_OU_COBRA = Regex("\\b(uma?|e o|e a) (pedido|entrega|comida|quentinh[oa])\\b")
private val OBRIGADO_POR = Regex("\\bpel[oa] (pedido|entrega|comida|quentinh[oa])\\b")
private val SO_AGRADECE = Regex("(certo|obrigad[oa]|brigad[oa]|obg|valeu|vlw|agradec(o|emos)|ok|okay|blz|beleza|joia|combinado|tchau|amem)")
private val CARINHA_RUIM = Regex("[:=;][-']?[(/|\\[\\\\]")
private val PARTE_DO_DIA = setOf("dia", "tarde", "noite")
/** Emoji que não está aqui (👎, 😡, 😢) pode ser reclamação: nunca é calado. */
private val EMOJI_DE_AGRADO = setOf(
    0x1F44D, 0x1F64F, 0x2764, 0x2763, 0x1F60D, 0x1F60B, 0x1F44F, 0x1F64C, 0x1F60A, 0x1F601, 0x1F603, 0x1F604, 0x1F600, 0x1F970, 0x1F618,
    0x1F4AF, 0x1F525, 0x2705, 0x1F44C, 0x1F91D, 0x1F929, 0x1F924, 0x1F496, 0x1F495, 0x1F9E1, 0x1F49A, 0x1F499, 0x1F49C, 0x2B50, 0x1F389, 0x263A, 0x1F917,
)
/** Sozinhos são queixa, e nunca "ok": 👎 😡 😠 🤬 🤢 🤮 😤 😢 😞 😒 🙄 💩. O 😭 fica de fora, porque também é riso. */
internal val EMOJI_DE_QUEIXA = setOf(0x1F44E, 0x1F621, 0x1F620, 0x1F92C, 0x1F922, 0x1F92E, 0x1F624, 0x1F622, 0x1F61E, 0x1F612, 0x1F644, 0x1F4A9)
private fun soEmojiDeQueixa(dito: String): Boolean = dito.none { it.isLetterOrDigit() } && dito.codePoints().anyMatch { it in EMOJI_DE_QUEIXA }
private const val QUEM_GOSTOU = "((minha|meu) (mae|pai|filh[oa]|marido|esposa|mulher|namorad[oa]|familia|vo|avo)|a familia|todo mundo)"
private const val FIM_DA_FESTA = "([\\s.,!]+(k{2,}|obrigad[oa]|obg|valeu|parabens))*[\\s.,!]*"
/**
 * Festa e elogio que não pedem resposta, só como a mensagem inteira. A lista não cresce: agrado fora dela vai para a bandeja sem som
 * ([soAgrada]) e o que não se reconhece toca.
 */
private val FESTA = Regex(
    "[\\s.,!]*(eba+|oba+|uhu+l*|a+e{2,}|bjs?|beijos?( no coracao)?|tmj|tamo junto|gratidao|brigadao|fica com deus|sucesso (pra|para) (voces|vcs)|" +
        "$QUEM_GOSTOU (amou|adorou|gostou)( muito| demais)?|gostei muito d[oa] (tempero|comida|feijao)|que capricho|(voces|vcs) (capricharam|arrasaram|sao demais)|" +
        "melhor (marmita|comida|quentinha|feijao) (da cidade|que ja comi)|amo a comida de (voces|vcs)|lambi os dedos|igual comida de (mae|vo)|a (farofa|carne|comida) (e|tava|estava) (viciante|macia)|" +
        "veio bem quentinh[oa]|vou indicar (pra|para) todo mundo|obg meu anjo|vlw irmao|valeu motoboy|(nossa )?que (cheiro bom|marmita linda)|nota (10|dez) pro atendimento)" + FIM_DA_FESTA,
)
private val JA_ESTA_COMIGO = Regex("[\\s.,!]*((ja )?recebid[oa]|recebi sim|chegou (sim|agorinha)|(ja )?peguei( aqui)?|(ja )?ta (na mao|comigo))" + FIM_DA_FESTA)
/** A mensagem inteira, e para agora. "Vou fazer o pix amanhã" e "da metade" são com a casa. */
private val VAI_FAZER_O_PIX = Regex("[\\s.,!]*((ok|ta|certo|beleza|blz)[\\s.,!]+)*((ja ja|ja|agora) )?((vou|to|estou) )?(fazer|fazendo|faco|mandar|mandando) o pix( agora| aqui| ja ja| ja)?[\\s.,!]*")
/** Tom de pele, variação e junção: só acompanham o emoji. */
private fun acompanhaEmoji(cp: Int) = cp == 0xFE0F || cp == 0x200D || cp in 0x1F3FB..0x1F3FF

/** Ele conta da própria saúde ou de alguém dele: segue para a casa, e não para a busca. */
private val FALA_DE_SI = Regex("\\b(?:sou|somos|tenho|temos|estou|to|tou|posso|podemos|pode comer|meus?|minhas?|filh[oa]s?|marido|esposa|mae|pai|gravida|bebe)\\b")
/** "0% lactose" e "0 açúcar" valem como "zero lactose": sem isso o número escondia a restrição. */
private val ZERO_EM_NUMERO = Regex("(?<![\\p{L}\\d.,@_-])0\\s*%?\\s*(?=(?:de )?(?:a[çc][uú]car|lactose|gl[uú]ten|[aá]lcool|gordura|leite|s[oó]dio|carne)(?![\\p{L}@]))", RegexOption.IGNORE_CASE)
private fun zeroPorExtenso(texto: String): String = SEM_ABREVIADO.replace(ZERO_EM_NUMERO.replace(texto, "zero "), "sem ")
/** "S/ açúcar" é "sem açúcar". "S/n" do endereço fica. */
private val SEM_ABREVIADO = Regex("(?<![\\p{L}\\d/])s/\\s*(?=\\p{L}{3})", RegexOption.IGNORE_CASE)
/** Com a lista aberta, "gostei da parmegiana" pode ser a escolha dele. Na dúvida é pedido. */
private val GOSTEI_DA = Regex("(?:eu )?gostei d(?:a|o|as|os|esse|essa|este|esta)(?: [^ ]+){1,3}")

/** O "véio" de quem chama (com acento, ou logo depois do cumprimento e antes da vírgula), e o "e mais nada" do fim. "Veio frio" fica. */
private val SO_FALA = Regex("(?<![\\p{L}\\d])véi(?:o|a)?(?![\\p{L}\\d])|(?<=\\b(?:opa|fala|salve|oi) )vei(?:o|a)?(?=\\s*[,!.])|,?\\s+(?:e\\s+)?(?:mais nada|nada mais|s[óo] isso(?: mesmo)?)\\s*[.!]*$", RegexOption.IGNORE_CASE)

/** O único número que é elogio. "Nota 2" e "chegou 1" continuam com resposta. */
private val NOTA_MAXIMA = Regex("\\bnota (10|dez|mil|1000)\\b(?![.,]\\d)")

/** "Demorou mas chegou", "demorou, chegou, obrigada": conta que chegou. "Chegou, mas demorou" termina na queixa, e "demorou e chegou frio" e "chegou tarde" têm outra. */
private val DEMOROU_MAS_CHEGOU = Regex("\\b(?:demorou|atrasou)(?: (?:um )?(?:pouco|pouquinho|tanto|muito|demais|bastante))?\\b(?=(.*?)\\b(?:chegou|chegaram|recebi|recebemos)\\b(.*))")
private val DEMORA_OU_MAS = Regex("\\b(demor\\w*|atras\\w*|mas|(?<!boa )tarde)\\b")
private val LIGA_A_CHEGADA = Regex("\\b(mas|agora|finalmente|enfim)\\b")
private fun semADemora(normalizado: String): String {
    val achado = DEMOROU_MAS_CHEGOU.find(normalizado) ?: return normalizado
    val depois = achado.groupValues[2]
    val aceita = "mas" in achado.groupValues[1].split(NAO_E_LETRA) || AGRADECE.containsMatchIn(depois) || GOSTOU.containsMatchIn(depois)
    if (!aceita || DEMORA_OU_MAS.containsMatchIn(depois)) return normalizado
    return normalizado.replaceRange(achado.range, " ").replace(LIGA_A_CHEGADA, " ").trim()
}

/** "Obrigada", "👍" ou elogio curto depois da entrega, de lista fechada: reclamação, pergunta, número e o que não se reconhece vencem. */
internal fun agradeceOuElogia(original: String, normalizado: String, cardapio: CardapioDaCasa? = null): Boolean {
    contaCerta(normalizado)?.let { return agradeceOuElogia(original, it, cardapio) }
    val semNota = NOTA_MAXIMA.replace(semADemora(normalizado), "excelente")
    if ('?' in original || CARINHA_RUIM.containsMatchIn(original) || semNota.any { it.isDigit() }) return false
    if (soSaudacao(normalizado) || reclama(normalizado) || cobraDinheiro(normalizado) || falaDeAlergia(normalizado, cardapio)) return false
    val emojis = original.codePoints().toArray().filter { it >= 0x2100 && !Character.isLetterOrDigit(it) && !acompanhaEmoji(it) }
    if (emojis.any { it !in EMOJI_DE_AGRADO }) return false
    val palavras = semNota.split(Regex("\\s+")).map { p -> p.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() && !RISADA.matches(it) }
    if (palavras.isEmpty()) return emojis.isNotEmpty()
    // "Boa noite pessoal" é começo de conversa, e não "boa" de elogio.
    val saudacao = palavras.any { it in PARTE_DO_DIA }
    val nucleo = palavras.filter { ELOGIO_NUCLEO.matches(it) && !(saudacao && (it == "bom" || it == "boa")) }
    val frase = palavras.joinToString(" ")
    if (PEDE_OU_COBRA.containsMatchIn(frase)) return false
    if (palavras.any { COISA_PEDIDA.matches(it) } && !OBRIGADO_POR.containsMatchIn(frase) && nucleo.all { SO_AGRADECE.matches(it) }) return false
    return palavras.size <= MAX_PALAVRAS_ELOGIO && nucleo.isNotEmpty() && palavras.all { ELOGIO_NUCLEO.matches(it) || it in ELOGIO_APOIO }
}

internal const val FALAR_COM_A_CASA = "falar com a casa"
internal fun pedeCasa(normalizado: String): Boolean = normalizado.trim { !it.isLetterOrDigit() } == FALAR_COM_A_CASA

private val SE_APRESENTA = Regex("\\b(?:sou|aqui (?:e|eh)|meu nome|tenho o comprovante|nao posso esperar)\\b")
private const val TROCO_NAO_ANOTADO = "O troco não ficou anotado: confira antes de confirmar o pedido."

/** A notificação traz a legenda com o ícone de foto na frente. */
internal fun semMarcaDeFoto(texto: String): String = texto.trim().trimStart { !it.isLetterOrDigit() }

private val NOME_DE_ARQUIVO = Regex("[^\\s,;:]+\\.(pdf|docx?|xlsx?|pptx?|odt|rtf|txt|csv|html?|xml|zip|rar|jpe?g|png|webp|heic|gif|mp4|mov|3gp|avi|mkv|webm)\\b", RegexOption.IGNORE_CASE)

/**
 * O que se lê da legenda para saber se ela fala de saúde: a da foto, a do documento e a do vídeo. No documento e no vídeo nada além da saúde é
 * lido. Do nome do arquivo sai só a palavra colada na extensão ("alergia.pdf"): em "tenho alergia, veja laudo.pdf" o resto é fala. Serve só para
 * decidir: no papel vai a legenda inteira ([semMarcaDeFoto]). Enquete e contato, que chegam no mesmo tipo do vídeo, não têm legenda.
 */
internal fun legendaDeSaude(texto: String, tipo: MediaKind): String? = when (tipo) {
    MediaKind.IMAGE_WITH_CAPTION -> semMarcaDeFoto(texto)
    MediaKind.DOCUMENT, MediaKind.OTHER -> texto.takeUnless { t -> t.takeWhile { !it.isLetterOrDigit() }.let { "\uD83D\uDC64" in it || "\uD83D\uDCCA" in it } }
        ?.let { semMarcaDeFoto(NOME_DE_ARQUIVO.replace(it, " ")) }
    else -> null
}

/**
 * A regra única da alergia: afirmação dita com o pedido em montagem entra no recado dele, que a cozinha e o entregador leem. Quem volta
 * pelo "0" e confirma sozinho não pode mandar um pedido sem ela. Antes do primeiro item ela espera o pedido que ele montar em seguida, menos
 * quando a casa já tem um pedido dele aberto ([semPedidoNaCasa] falso): aí é sobre aquele. A pergunta pura, sem ninguém dito ("tem glúten?"),
 * nunca grava.
 * O troco da mesma frase vale quando dá para separar com certeza. O resto vai inteiro, também o "já paguei o outro":
 * cortar levaria junto o "e a amendoim também". `null`: nada a gravar; senão, o pedido e o que o cliente precisa saber.
 */
internal fun alergiaNoPedido(s: OrderConversationState, escrito: String, loja: LojaNoTurno, semPedidoNaCasa: Boolean): Pair<Pedido, List<String>>? {
    if (s.step == OrderStep.COMPLETE && !semPedidoNaCasa) return null
    val cardapio = loja.casa.cardapio
    val dito = normalizeCommand(escrito)
    val temPedido = semPedidoNaCasa || s.step == OrderStep.PEDIDO || (s.step == OrderStep.HANDOFF && s.emMontagem) ||
        s.pedido.montagem.carrinho.isNotEmpty() || s.pedido.observacao.isNotEmpty()
    // Alergia dita, ou contada pelo que a comida causa, grava com ou sem "?": perguntar e afirmar só se separa em glúten, lactose e parecidos.
    if (!temPedido || !falaDeAlergia(dito, cardapio) || (!ALERGIA_DITA.containsMatchIn(dito) && !contaOQueFazMal(dito, cardapio) && perguntaDeSaude(escrito, dito))) return null
    return guardaSaude(s, escrito, loja, ALERGIA_CORTADA) { falaDeAlergia(normalizeCommand(it), cardapio) }
}


/** A frase de saúde entra no recado do pedido, com o troco da mesma frase quando dá para separar. [naoCoube]: o aviso quando ela mesma foi cortada. */
private fun guardaSaude(s: OrderConversationState, escrito: String, loja: LojaNoTurno, naoCoube: String, ehDeSaude: (String) -> Boolean): Pair<Pedido, List<String>> {
    val troco = if (citaTroco(escrito)) trocoJuntoDe(s.pedido, escrito, loja) else null
    val (pedido, corte) = comAlergia(troco?.first ?: s.pedido, (troco?.second ?: escrito).let { if (s.step == OrderStep.PEDIDO && s.pedido.parte == Parte.OBSERVACAO) it else paraOPapel(it) }, ehDeSaude)
    val cortado = when (corte) { Corte.NADA -> null; Corte.RECADO -> RECADO_CORTADO; Corte.ALERGIA -> naoCoube }
    return pedido to listOfNotNull(cortado, TROCO_NAO_ANOTADO.takeIf { citaTroco(escrito) && troco == null && !divideAConta(s.pedido, escrito) })
}

/**
 * "Tenho alergia", "camarão", "amendoim": com a pessoa já chamada por saúde e a afirmação gravada, o que chega em até 2 minutos da
 * primeira completa o recado. Perder alergia é caro e sujar o recado é barato: na dúvida, anota. `null`: não é complemento (passou o
 * prazo, só número, comando, endereço, risada, agradecimento ou pedido de comida).
 */
internal fun complementoDeAlergia(s: OrderConversationState, escrito: String, agora: Long): Pair<Pedido, Corte>? {
    val desde = s.alergiaEm ?: return null
    if (s.step != OrderStep.HANDOFF || agora - desde !in 0..COMPLEMENTO_DA_ALERGIA_MS) return null
    val dito = normalizeCommand(escrito)
    if (dito.none { it.isLetter() }) return null
    val saude = { trecho: String -> falaDeAlergia(normalizeCommand(trecho)) }
    // Todo alimento escrito chega ao pedido: pedido novo só é o verbo seguido de um item ("quero 2 marmitas"), sem tirar nada.
    // Sem nada no carrinho ele está começando o pedido, e "quero 1 marmita de frango" na observação seria outra comida para a cozinha.
    val comecando = s.pedido.montagem.carrinho.isEmpty() && PEDE_QUANTIDADE.containsMatchIn(dito)
    val pedindo = (PEDE_DO_CARDAPIO.containsMatchIn(dito) && !citaAlimento(dito) || comecando) && !TIRA_ALGO.containsMatchIn(dito)
    val outraCoisa = ehCortesia(dito, comSim = true) || isMenuCommand(dito) || pedindo
    // Endereço, cancelamento, hora marcada e chamado só deixam de fora quem não cita comida: "leite, casa 2" é alergia.
    val outroAssunto = !comecaPorOutraCoisa(dito)
    val semComida = !citaAlimento(dito) && ((outroAssunto && dito.length <= CURTA && ((falaDeOutraHora(dito) && soMarcaHora(dito)) || falaDePagarDepois(dito) || (observacaoCom("x", escrito) == null && !(falaDeOutroDia(escrito) && !soMarcaHora(dito))))) || desiste(dito) || isApagarCommand(dito) ||
        isStatusRequest(dito, false) || isHumanRequest(dito, false) || pedeCasa(dito) || (outroAssunto && NAO_COMPLETA.containsMatchIn(dito)))
    if ((outraCoisa || semComida) && !ENTRA_MESMO_ASSIM.containsMatchIn(dito) && !saude(escrito)) return null
    // Junta ao último trecho de saúde. Recado já cortado, ou sem lugar: entra como trecho próprio, na frente.
    val antes = s.pedido.observacao
    val trechos = antes.split("; ")
    val i = trechos.indexOfLast(saude)
    if (ALERGIA_INCOMPLETA !in antes && i >= 0 && escrito.trim().length <= MAX_TEXTO) {
        // A marca do pagamento fica no fim do trecho.
        val ligado = "${trechos[i].replace(" $PAGAMENTO_A_CONFERIR", "")}${if (LIGA_AO_ANTERIOR.containsMatchIn(dito)) " " else ", "}${escrito.trim()}".let { if (PAGAMENTO_A_CONFERIR in trechos[i]) "$it $PAGAMENTO_A_CONFERIR" else paraOPapel(it) }
        val junto = trechos.mapIndexed { n, t -> if (n == i) ligado else t }.joinToString("; ")
        if (junto.length <= MAX_SAUDE) return s.pedido.copy(observacao = junto) to Corte.NADA
    }
    return comAlergia(s.pedido, paraOPapel(escrito), saude, complemento = true)
}

/**
 * "Bacon, pago amanhã", "quiabo, rua A 10": o que vem antes da vírgula não é hora, pagamento, rua nem gentileza, então pode ser o alimento que falta, e a
 * frase inteira vai ao papel. Cancelamento fica de fora: "moça, cancela o pedido" tem de cancelar.
 */
private fun comecaPorOutraCoisa(dito: String): Boolean = dito.substringBefore(',', "").trim().let {
    it.any(Char::isLetter) && "cancel" !in dito && !soMarcaHora(it) && !falaDePagarDepois(it) && !NAO_COMPLETA.containsMatchIn(it) && !ehCortesia(it, comSim = true)
}

/** "Entrega amanhã às 19h", "é pra ceia": só o dia e a hora. Sobrou palavra ("jiló, é pra ceia"), pode ser o alimento, e ela vai ao papel. */
private fun soMarcaHora(dito: String): Boolean = dito.split(NAO_E_LETRA).filter { it.isNotEmpty() }.all { it in MARCA_HORA || it[0].isDigit() }
private val MARCA_HORA = (
    "a o as os e eh de do da das no na em pra pro pras para por ate la pelas depois antes hoje amanha mais cedo tarde manha noite meia meio dia hora horas h hs hr hrs min " +
        "ceia natal reveillon virada ano novo semana que vem proxima proximo segunda terca quarta quinta sexta feira sabado domingo " +
        "eu vou quero queria pode podem ser entrega entregar entreguem entregam entregue manda mandar mandem busco buscar passo pego pegar encomenda encomendar agendar agendado agendada marcar favor ok obrigado obrigada"
    ).split(' ').toSet()

/**
 * "Me liga", "oi, quero falar com o dono, por favor", com a casa já chamada: não traz nada novo. Cada pedaço da frase tem de ser pedido de gente,
 * cortesia ou saudação. O que sobra é relato ("me ajuda, a menina tá estranha"), e "socorro" nunca é só um pedido.
 */
internal fun soPedeGente(dito: String): Boolean = pedeGente(dito) && !SOCORRO.containsMatchIn(dito) && dito.split(CADA_FRASE).flatMap { it.split(O_MOTIVO) }.all { trecho ->
    val resto = VOCATIVO.replace(POR_FAVOR.replace(trecho, " "), " ").trim()
    !contaOQueHouve(trecho) && (PALAVRA_SOLTA.matches(resto) || (pedeGente(trecho) && soSobraQuemPede(trecho)) || ehCortesia(resto) || soSaudacao(resto))
}
/** "Quero falar com o dono isso é um absurdo": sem vírgula, o motivo vem colado no pedido de gente. O que não é de quem só chama é relato. */
private fun soSobraQuemPede(trecho: String): Boolean = semPedirGente(trecho).split(NAO_E_LETRA).all { it.isEmpty() || it in DE_QUEM_CHAMA || CORTESIA.matches(it) }
private val DE_QUEM_CHAMA = (
    "a o as os um uma com de do da dos das pra para pro por e eu me que so nao mas ou se favor pf pfv pfvr urgente urgencia logo agora ja hoje aqui ai la rapido rapidinho direto mesmo primeiro antes quero queria preciso posso pode " +
        "poderia consegue alguem pessoa pessoas gente atendente humano dono dona gerente responsavel vendedor funcionario funcionaria atendimento moca moco pessoal povo loja restaurante casa voce voces vc vcs falar conversar ligar liga " +
        "resolver chamar chama chame chamem passa passar passe transfere transferir coloca manda fala fale atender ajudar responder ajuda telefone celular numero whatsapp zap robo maquina verdade vivo algum alguma oi ola dia tarde noite boa possivel puder quando minuto minutinho seu senhor senhora ver vez tem"
    ).split(' ').toSet()
/** O que sobra do corte antes de "quero": "não quero falar com robô". */
private val PALAVRA_SOLTA = Regex("(?:\\b(?:nao|eu|e|mas|so)\\b|\\W)*")
private val SOCORRO = Regex("\\bsocorro\\b")
/** "Socorro", "Socorro Lima", sem ponto nem pedido junto. */
private val SOCORRO_DE_NOME = Regex("socorro( (?!(me|moc[oa]|gente|pessoal|alguem|por|pelo|aqui|meu|minha|ele|ela|urgente|rapido|agora)\\b|ajud|acod)[a-z]+){0,3}")
private val POR_FAVOR = Regex("\\b(por favor|favor|pfv?r?|urgente|urgencia)\\b")
/** "Me liga porque tá um nojo": sem vírgula, o motivo também é outro pedaço. */
private val O_MOTIVO = Regex("\\b(?=(?:porque|pq|pois)\\b)")

/** "E amendoim também", logo depois de "sou alérgica a camarão": é a mesma alergia, e não queixa do pedido que ele já recebeu. */
internal fun soContinuaAAlergia(s: OrderConversationState, escrito: String, agora: Long): Boolean =
    complementoDeAlergia(s, escrito, agora) != null && normalizeCommand(escrito).let { citaAlimento(it) && !contaOQueHouve(it) }

internal const val COMPLEMENTO_DA_ALERGIA_MS = 2 * 60_000L
private const val CURTA = 40
private val LIGA_AO_ANTERIOR = Regex("^(e|a|ao|aos|de|tambem|nem) ")
private val ENTRA_MESMO_ASSIM = Regex("^(e|tambem|nem) ")
/** Endereço, risada, agradecimento e cancelamento. */
private val NAO_COMPLETA = Regex(
    "\\b(rua|avenida|av|travessa|alameda|praca|estrada|rodovia)\\b|\\b(casa|numero|apto|apartamento|bloco)\\s*\\d" +
        "|^(k{2,}|(rs)+|(ha){2,}h?|(he){2,}|de nada)\\W*$|\\bcancel\\w*",
)
private val TIRA_ALGO = Regex("\\b(sem|nao|nada|nem|tira|tire|tirar|retira|evita)\\b")
/** O verbo, quantidade ou artigo e um item de cardápio logo depois. */
private val PEDE_DO_CARDAPIO = Regex(
    "^(oi )?(eu )?(quero|queria|vou querer|gostaria( de)?|manda|mandem|mandar|traz|trazer|me ve) ((mais|so|\\d{1,2}|uma?|o|a|os|as|dois|duas|tres|quatro|cinco) )*" +
        "(marmit\\w*|pizzas?|cocas?|refri\\w*|sucos?|lanches?|hamburguer\\w*|aguas?|cervejas?|porc\\w*|combos?|prato\\w*|pedido)\\b",
)

/** O verbo de pedir, a quantidade e a comida. "Quero um cuidado com leite" não pede nada. */
private val PEDE_QUANTIDADE = Regex(
    "^(oi )?(eu )?(quero|queria|vou querer|gostaria( de)?|manda|mandem|mandar|traz|trazer|me ve) ((mais|so) )?(\\d{1,2}x?|uma?|dois|duas|tres|quatro|cinco|seis|meia) " +
        "(?!.*\\b(cuidado|atencao|favor|coisa|pessoa|atendente|resposta|informacao|evit\\w*|tambem|proibid\\w*|longe|livre|menos)\\b)\\w",
)

private const val ALERGIA_CORTADA = "A alergia não coube inteira na observação do pedido. Confirme com a casa o que ficou de fora antes de confirmar."

private const val RECADO_NAO_ANOTADO = "Não anotei esse recado."
/** Escrito assim, na espera, vai para o papel do pedido. "Sem camarão" não iria. */
private const val COMO_DIZER_A_RESTRICAO = "Se tem algo que você não pode comer, escreva assim: *não posso comer camarão*."
/** "Sem bacon", "tira o jiló", "não põe shoyu": manda tirar o que [citaAlimento] não conhece. "Sem troco", "não tenho dinheiro trocado" e "sem dormir" não. */
private val TIRA_DO_PRATO = Regex("\\b(sem (?!(troco|dinheiro|grana|pix|cartao|resposta|\\w+[aei]r)\\b)|(re)?tir(a|e|em|ar) (?!((o|a|uma?|meu) )?(dinheiro|duvida)s?\\b)|evita(r)? |nao (poe|ponha|ponham|coloca|coloque|coloquem|bota|bote|botem) )\\w")

private const val RECADO_CORTADO = "A observação passou do limite de letras e o fim foi cortado. Confira antes de confirmar."

/** Quem fala de si ou de quem vai comer está afirmando, mesmo que pergunte algo na mesma frase. */
private val AFIRMA_DE_QUEM = Regex("\\b(sou|somos|tenho|temos|estou|nao (posso|pode|podemos) (comer|consumir)|(meu|minha) \\w+( \\w+)? (e|eh|tem|nao pode))\\b")
/** "Tem glúten", "esse vai lactose", "a pizza tem glúten": sem "?", o começo diz que é pergunta. */
private val PERGUNTA_DE_SAUDE = Regex("^\\W*((oi|ola|bom dia|boa tarde|boa noite|moco|moca|e|mas)\\W+)*(tem|vai|leva|contem|vem|esse|essa|este|esta|isso|qual|quais|algum|alguma|o que|voces|voce|vcs|vc|a|o|as|os)\\b")

/** Sem "?", "o bebê não pode glúten" e "a marmita sem lactose por favor" afirmam, mesmo começando por artigo. */
private val AFIRMA_RESTRICAO = Regex("\\bnao (posso|pode|podemos)\\b|\\btem que ser\\b|\\bsem (gluten|glutem|lactose)\\b")
private val COMECA_PERGUNTANDO = Regex(
    "^\\W*((oi|ola|bom dia|boa tarde|boa noite|moco|moca|e|mas)\\W+)*(tem(?! que\\b)|vai|leva|contem|vem|esse|essa|este|esta|isso|qual|quais|algum|alguma|o que|voces|voce|vcs|vc)\\b",
)

/** Alguém dito na pergunta: "tem glúten? é pra minha filha", "eu não como lactose, esse tem?". */
private val GENTE_DITA = Regex(
    "\\b(meus?|minhas?|noss[oa]s?|o|a|os|as|um|uma|pra|pro|para|do|da) (filh[oa]s?|filhinh[oa]s?|menin[oa]s?|bebes?|nenem|net[oa]s?|marido|espos[oa]|mulher|mae|pai|vo|avo|vovo|irma|irmao|sobrinh[oa]s?|namorad[oa]|sogr[oa]|" +
        "cunhad[oa]s?|ti[oa]s?|prim[oa]s?|afilhad[oa]s?|nora|genro|amig[oa]s?|criancas?|gravida|gestante|pessoa)\\b" +
        "|\\b(pra|para) (mim|ele|ela|eles|elas)\\b|\\bnao (posso|podemos|como)\\b|\\b(ele|ela|eles|elas) (nao )?(podem?|comem?)\\b",
)

private fun perguntaDeSaude(escrito: String, dito: String): Boolean = !AFIRMA_DE_QUEM.containsMatchIn(dito) && !GENTE_DITA.containsMatchIn(dito) &&
    (ehPergunta(escrito) || (PERGUNTA_DE_SAUDE.containsMatchIn(dito) && !(AFIRMA_RESTRICAO.containsMatchIn(dito) && !COMECA_PERGUNTANDO.containsMatchIn(dito))))

/**
 * Alergia e restrição alimentar. [normalizado] já vem sem acento. Vale em qualquer passo, inclusive no meio do endereço e da observação
 * (§5.5). Alergia, intolerância e celíaco não têm exceção; glúten e lactose podem ser o nome de um prato de [cardapio]. "Ovo me dá bolinhas na
 * pele" também é alergia, e vai para o papel como as outras.
 */
internal fun falaDeAlergia(normalizado: String, cardapio: CardapioDaCasa? = null): Boolean = !NEGA_ALERGIA.matches(normalizado) &&
    (ALERGIA_DITA.containsMatchIn(normalizado) || falaDeRestricao(normalizado, cardapio) || reageSempre(normalizado))
/** Só a negação inteira: "não tenho alergia a nada, só a camarão" e "não tenho alergia mas meu filho tem" chamam. "Sem alergia" pode ser pedido. */
private val NEGA_ALERGIA = Regex("[\\s.,!]*(eu |a gente |aqui )?(nao (tenho|temos)|ninguem (aqui )?tem) (nenhuma )?alergias?( a nada| alimentar| nenhuma| de nada)?([\\s.,!]+obrigad[oa])*[\\s.,!]*")

/** Saudação mais "vocês estão aí?" / "tem alguém aí?" como frase inteira. */
private val SO_ESTAO_AI = Regex("^(?:(?:oi|oii|oiii|oie|ola|opa|ei|alo|bom dia|boa tarde|boa noite|e ai|tudo bem|td bem|tudo bom|tudo certo|td certo|moc[ao]|pessoal|gente)[,.;!?]? ){0,3}(?:(?:vcs|voces) (?:tao|estao)|(?:tem )?alguem) ai[?!. ]*$")
/** No menu, pedido de repetir que já traz uma mudança ("mas", "só que", "sem X", "tira X", "pra retirar", "troca"). */
private val REPETIR_COM_MUDANCA = Regex("\\b(?:mas|so que|sem (?!(?:pressa|problemas?|duvidas?)\\b)[a-z]+|tir(?:a|ar|e) [a-z]+|(?:pra|para|p/) retirar|retirada|vou buscar|troc(?:a|ar|ue)|mud(?:a|ar|e))\\b")

/** O que, num aviso, só vale com a tela em que ele saiu: "Para mudar o pedido, mande 3." sai, e "Não anotei esse recado." fica. */
private fun foraDestaTela(aviso: String): String? =
    COM_NUMERO.replace(aviso, "").trim().takeUnless { it.isEmpty() || SO_DESTA_TELA.containsMatchIn(it) }
private val COM_NUMERO = Regex("(?:^|(?<=[.!?])\\s+)(?:Para|Se) [^.!?]*\\b[Mm]ande \\*?\\d[^.!?]*[.!?]")
private val SO_DESTA_TELA = Regex("\\b[Mm]and(?:e|ar) \\*?\\d|^Faltam |^Já está na lista|^Os itens não mudaram")
