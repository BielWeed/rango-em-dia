package com.barberflow.app.adega.ui

import com.barberflow.app.adega.conversation.PedidoCodec
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.adega.domain.formasDivididas
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.faixa
import com.barberflow.app.cardapio.hora
import com.barberflow.app.cardapio.preparoDaLinha
import java.time.Instant
import java.time.ZoneId

/**
 * Textos exatos do roteiro (§4.2 "Compartilhar com o entregador" e §5 "Avisar cliente") e
 * normalização de telefone para links `wa.me`.
 */
internal object OrderMessages {
    /** Todo espaço, também os que quebram linha sem ser o Enter comum: uma linha a mais na folha pareceria escrita pela casa. */
    private val WHITESPACE = Regex("[\\s\\p{Z}\\u0085]+")

    /** Para o entregador. Quanto cobrar é a casa quem diz: a observação é o que o cliente escreveu, e "PAGO, NÃO COBRAR" também cabe nela. */
    const val PAGAMENTO_DIVIDIDO = "PAGAMENTO DIVIDIDO. Confirme com a casa quanto cobrar."

    /** O pedido para quem prepara: o que fazer, cada troca numa linha e a observação. Sem nome, telefone, endereço nem preço. */
    fun kitchenText(order: OrderWithItems, zone: ZoneId): String {
        val o = order.order
        val header = "*PEDIDO ${o.orderNumber}, ${if (o.isPickup) "RETIRADA" else "ENTREGA"}, ${formatClockTime(o.createdAt, zone).replace(':', 'h')}*"
        val para = o.previsaoAte?.let { prometido(o.previsaoDe, it, zone) }?.let { (de, ate) -> "*PARA ${if (de == null) ate else "$de A $ate"}*" }
        val items = order.items.map { item ->
            val linha = PedidoCodec.decodeLinha(item.detailsJson)
            val detalhes = linha?.let { l -> preparoDaLinha(l).map { if (it.troca) "*${it.texto}*" else it.texto } } ?: listOf(plain(item.variantLabelSnapshot)).filter { it.isNotEmpty() }
            (listOf("*${item.quantity}x ${plain(nomeEscrito(item))}*") + detalhes).joinToString("\n")
        }
        // Lista de nomes escrita em partes: uma por linha, para a cozinha montar marmita por marmita. Com "• " na frente, "2x Marmita M" escrito
        // pelo cliente não parece um item do pedido.
        val partes = o.observacao.split("; ").mapNotNull(::noteOf)
        val note = if (partes.size >= 3) "*OBS DO CLIENTE:*\n" + partes.joinToString("\n") { "• *$it*" } else noteOf(o.observacao)?.let { "*OBS DO CLIENTE: $it*" }
        return (listOf(listOfNotNull(header, para).joinToString("\n")) + items + listOfNotNull(note)).joinToString("\n\n")
    }

    /** O começo e o fim do que o robô prometeu, iguais para a cozinha e para o entregador. Sem começo: a promessa é uma hora só. */
    private fun prometido(de: Long?, ate: Long, zone: ZoneId): Pair<String?, String> {
        val fim = hora(Instant.ofEpochMilli(ate), zone)
        return de?.let { hora(Instant.ofEpochMilli(it), zone) }?.takeIf { it != fim } to fim
    }

    /** "+55 34 99999-0000". `null`: o WhatsApp não mostrou o número. */
    internal fun phoneForCourier(raw: String): String? {
        val d = waMeDigits(raw) ?: return null
        if (!d.startsWith("55") || d.length !in 12..13) return "+$d"
        val local = d.drop(4)
        return "+55 ${d.substring(2, 4)} ${local.dropLast(4)}-${local.takeLast(4)}"
    }

    /** Asterisco do cliente ou do cardápio quebraria o negrito da mensagem; quebra de linha também. */
    private fun plain(text: String): String = text.replace("*", "").replace(WHITESPACE, " ").trim()

    private fun noteOf(text: String): String? = plain(text).ifEmpty { null }

    /** Monta a mensagem sem preços por item para enviar ao entregador (`roteiro-conversa.md` §4.2). */
    fun courierText(order: OrderWithItems, withEmojis: Boolean, zone: ZoneId, clienteApagado: Boolean = false): String {
        val o = order.order
        val createdTime = formatClockTime(o.createdAt, zone)
        val titulo = (if (withEmojis) "🛵 " else "") + "*ENTREGA — PEDIDO #${o.orderNumber}* (pedido às $createdTime)"
        val entregar = o.previsaoAte?.let { prometido(o.previsaoDe, it, zone) }?.let { (de, ate) -> "*Entregar:* ${if (de == null) "até $ate" else "$de a $ate"}" }
        val header = listOfNotNull(titulo, entregar).joinToString("\n")

        // Com a conta dividida, o que levar e conferir sai de cada forma citada no recado; quanto cobrar, só da casa.
        val divididas = o.formasDivididas
        val formas = divididas.ifEmpty { setOf(o.paymentMethod) }

        val bottleQty = bottleExchangeQty(order.items)
        val bottleWord = if (bottleQty == 1) "casco" else "cascos"

        val alerts = buildList {
            if (o.containsAlcohol) {
                add(
                    if (withEmojis) "⚠️ *CONFERIR DOCUMENTO (+18)*"
                    else "*ATENÇÃO: CONFERIR DOCUMENTO (+18)*",
                )
            }
            if (o.needsBottleExchange && bottleQty > 0) {
                add(
                    if (withEmojis) "🔄 *TROCAR CASCO:* recolher $bottleQty $bottleWord"
                    else "*TROCAR CASCO:* recolher $bottleQty $bottleWord",
                )
            }
            if (o.isNewCustomer) {
                add(if (withEmojis) "🆕 *CLIENTE NOVO*" else "*CLIENTE NOVO*")
            }
            if (PaymentMethod.PIX in formas) {
                add(
                    if (withEmojis) "🏦 *PIX — CONFERIR NO BANCO ANTES DE SAIR*"
                    else "*PIX — CONFERIR NO BANCO ANTES DE SAIR*",
                )
            }
            if (PaymentMethod.CARD in formas) {
                add(if (withEmojis) "💳 *LEVAR MAQUININHA*" else "*LEVAR MAQUININHA*")
            }
        }

        // Tudo que o cliente escreve sai limpo: uma quebra de linha e um asterisco no endereço fariam um segundo "Cobrar na entrega".
        val customerName = plain(o.customerNameSnapshot).ifEmpty { "Cliente" }
        val addressText = listOf(plain(o.deliveryAddress), plain(o.deliveryReference))
            .filter { it.isNotEmpty() }
            .joinToString(", ")
        val neighborhood = plain(o.neighborhoodName)

        val deliveryBlock = buildList {
            add("*Cliente:* $customerName")
            // Portão sem resposta: o entregador liga. Quem apagou os dados não tem o número passado adiante, e a frase é a mesma de quem nunca o deu.
            if (!o.isPickup) {
                val telefone = if (clienteApagado) null else phoneForCourier(o.customerPhoneSnapshot)
                add("*Telefone:* " + (telefone?.let { "$it (só para esta entrega)" } ?: "não temos. Se precisar, ligue para a casa."))
            }
            if (addressText.isNotEmpty()) add("*Endereço:* $addressText")
            // Ele não tem a conversa da casa: o ponto do mapa só chega se a casa encaminhar.
            if (o.hasLocationPin && !o.isPickup) {
                add((if (withEmojis) "📍 " else "") + "*O cliente mandou a localização. Se não chegou para você, peça à casa.*")
            }
            if (neighborhood.isNotEmpty()) add("*Bairro:* $neighborhood")
        }

        val itemsBlock = buildList {
            add("*Itens:*")
            for (item in order.items) {
                add(formatCourierItemLine(item))
            }
            // Negrito só no rótulo: "PAGO, NÃO COBRAR" escrito pelo cliente não pode parecer ordem da casa.
            noteOf(o.observacao)?.let { add("*O cliente escreveu:* $it") }
        }

        val total = AdegaMoney.format(o.totalCents)
        val changeFor = o.cashChangeForCents
        val changeDue = o.changeDueCents
        val collectLine = when (o.paymentMethod) {
            // O que o cliente escreveu pode falar de dinheiro de um jeito que [formasDivididas] não conhece: quem entrega lê antes de não cobrar.
            PaymentMethod.PIX -> "R$ 0,00 (Pix — confirmar com a casa se caiu no banco${if (noteOf(o.observacao) == null) "" else ", e ler o que o cliente escreveu"})"
            PaymentMethod.CARD -> "*$total* na *maquininha*"
            PaymentMethod.CASH -> if (changeFor != null) "*$total* em *dinheiro*" else "*$total* em *dinheiro* (sem troco)"
        }
        val paymentBlock = if (divididas.isNotEmpty()) listOf("*Cobrar na entrega:* $PAGAMENTO_DIVIDIDO", "*Total do pedido:* $total") else buildList {
            add("*Cobrar na entrega:* $collectLine")
            if (o.paymentMethod == PaymentMethod.CASH && changeFor != null && changeDue != null) {
                add(
                    "*Troco para:* ${AdegaMoney.format(changeFor)} (*levar ${AdegaMoney.format(changeDue)} de troco*)",
                )
            }
        }

        val blocks = buildList {
            add(header)
            if (alerts.isNotEmpty()) add(alerts.joinToString("\n"))
            add(deliveryBlock.joinToString("\n"))
            add(itemsBlock.joinToString("\n"))
            add(paymentBlock.joinToString("\n"))
        }
        return blocks.joinToString("\n\n")
    }

    /** "Avisar cliente" depois de aceitar: opcional, quando a casa quiser mandar aviso pelo WhatsApp. Hora que já passou não se promete: pede desculpa. */
    fun customerAcceptedText(order: OrderWithItems, zone: ZoneId, now: Long, withEmojis: Boolean = true): String {
        val o = order.order
        val nome = firstNameOf(o.customerNameSnapshot).let { if (it.isEmpty()) "" else ", $it" }
        if (o.previsaoAte != null && now > o.previsaoAte) return "*Seu pedido #${o.orderNumber} está em preparo$nome.*\n\nPassou da hora prevista. Desculpe a demora."
        val previsao = o.previsaoAte?.takeIf { it > now }?.let { "\n${if (withEmojis) "${Estilo.HORA} " else ""}${if (o.isPickup) "Pronto" else "Entrega"} ${faixa(o.previsaoDe?.let(Instant::ofEpochMilli), Instant.ofEpochMilli(it), zone)}." }.orEmpty()
        return "${if (withEmojis) "${Estilo.CERTO} " else ""}*Seu pedido #${o.orderNumber} foi aceito$nome!*\n\nJá está em preparo.$previsao"
    }

    /** Monta a mensagem de "Avisar cliente" (saiu para entrega, `roteiro-conversa.md` §5). */
    fun customerDispatchText(order: OrderWithItems, withEmojis: Boolean, enderecoDaCasa: String = ""): String {
        val o = order.order
        val firstName = firstNameOf(o.customerNameSnapshot)
        val namePart = if (firstName.isNotEmpty()) ", $firstName" else ""
        val header = if (o.isPickup) {
            "${if (withEmojis) "${Estilo.CERTO} " else ""}*Seu pedido #${o.orderNumber} está pronto para retirar$namePart!*"
        } else if (withEmojis) {
            "🛵 *Seu pedido #${o.orderNumber} saiu para entrega$namePart!*"
        } else {
            "*Seu pedido #${o.orderNumber} saiu para entrega$namePart!*"
        }

        val dividido = o.formasDivididas.isNotEmpty()
        val paymentShort = if (dividido) "pagamento dividido" else when (o.paymentMethod) {
            PaymentMethod.PIX -> "Pix"
            PaymentMethod.CARD -> if (o.isPickup) "cartão" else "cartão na entrega"
            PaymentMethod.CASH -> "dinheiro"
        }

        val bottleQty = bottleExchangeQty(order.items)
        val bottleWord = if (bottleQty == 1) "casco" else "cascos"

        val details = buildList {
            if (o.isPickup) plain(enderecoDaCasa).takeIf { it.isNotEmpty() }?.let { add("${if (withEmojis) "${Estilo.LUGAR} " else ""}*Retire em:* $it") }
            val comoPaga = if (!dividido && o.paymentMethod == PaymentMethod.CASH) Estilo.DINHEIRO else Estilo.PAGAR
            add("${if (withEmojis) "$comoPaga " else ""}*Total:* ${AdegaMoney.format(o.totalCents)} ($paymentShort)")
            val changeFor = o.cashChangeForCents
            val changeDue = o.changeDueCents
            if (!dividido && !o.isPickup && o.paymentMethod == PaymentMethod.CASH && changeFor != null && changeDue != null) {
                add("O entregador leva *${AdegaMoney.format(changeDue)}* de troco (para ${AdegaMoney.format(changeFor)}).")
            }
            if (o.needsBottleExchange && bottleQty > 0) {
                add(
                    if (withEmojis) "🔄 Deixe *$bottleQty $bottleWord* separado(s) para trocar na entrega."
                    else "Deixe *$bottleQty $bottleWord* separado(s) para trocar na entrega.",
                )
            }
            if (o.containsAlcohol) {
                add(
                    if (withEmojis) "⚠️ Tenha um *documento com foto* em mãos (bebida alcoólica)."
                    else "Tenha um *documento com foto* em mãos (bebida alcoólica).",
                )
            }
        }

        return "$header\n\n${details.joinToString("\n")}"
    }

    /**
     * Normaliza um telefone para os dígitos aceitos em `https://wa.me/<digits>`.
     * Recusa identificadores não telefônicos (ex.: `@lid`, letras), vazio e comprimentos fora de
     * 10..15 dígitos. Números nacionais sem DDI (10–11 dígitos) recebem prefixo `55`.
     */
    fun waMeDigits(phone: String): String? {
        val cleaned = phone
            .filterNot { it == '\u200E' || it == '\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
            .trim { it.isWhitespace() || Character.isSpaceChar(it) }
        if (cleaned.isEmpty()) return null
        if (!cleaned.all {
                it in '0'..'9' || it.isWhitespace() || Character.isSpaceChar(it) ||
                    it == '+' || it == '(' || it == ')' || it == '-' || it == '.'
            }
        ) {
            return null
        }
        if (cleaned.indexOf('+', startIndex = 1) != -1) return null
        val digits = cleaned.filter { it in '0'..'9' }
        // "034 99999-0000": o zero de discagem não existe no wa.me e viraria o número de outra pessoa.
        if (digits.startsWith('0')) return null
        // "+55 034 99999-0000", comum em agenda antiga: o cadastro aceita e mostra "(34) 99999-0000"; aqui sai o zero.
        if (digits.startsWith("550")) {
            val nacional = digits.drop(3)
            // DDD nunca tem zero: "+55 0800..." não é celular de cliente.
            return if (nacional.length in 10..11 && '0' !in nacional.take(2)) "55$nacional" else null
        }
        // "+55 99999-0000": Brasil sem DDD não é número de ninguém.
        if (cleaned.startsWith('+') && digits.startsWith("55") && digits.length < 12) return null
        return when (digits.length) {
            in 10..11 -> if (cleaned.startsWith('+')) digits else "55$digits"
            in 12..15 -> digits
            else -> null
        }
    }

    /** O WhatsApp conhece muito celular antigo sem o 9 da frente: no Brasil comparam-se o DDD e os 8 últimos números. */
    fun mesmoTelefone(um: String?, outro: String?): Boolean {
        fun chave(t: String?) = t?.let(::waMeDigits)?.let { if (it.startsWith("55") && it.length in 12..13) it.substring(2, 4) + it.takeLast(8) else it }
        return chave(um) != null && chave(um) == chave(outro)
    }

    private fun bottleExchangeQty(items: List<OrderItem>): Int =
        items.filter { it.hasReturnableDepositSnapshot && it.customerBringsDeposit == true }
            .sumOf { it.quantity }

    private fun firstNameOf(raw: String): String =
        raw.replace("*", "").trim().split(WHITESPACE, limit = 2).firstOrNull().orEmpty()

    private fun formatClockTime(epochMs: Long, zone: ZoneId): String {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(zone)
        val hour = zoned.hour.toString().padStart(2, '0')
        val minute = zoned.minute.toString().padStart(2, '0')
        return "$hour:$minute"
    }

    private fun formatCourierItemLine(item: OrderItem): String = buildString {
        val product = item.productNameSnapshot.trim()
        val variant = detalheEscrito(item)
        append("• ")
        append(item.quantity)
        append("x ")
        append(nomeEscrito(item))
        if (!isRedundantVariant(product, variant)) {
            append(" (")
            append(variant)
            append(')')
        }
        when (item.temperature) {
            Temperature.COLD -> append(" · gelada")
            Temperature.NATURAL -> append(" · natural")
            Temperature.NONE -> Unit
        }
    }

    private fun isRedundantVariant(productName: String, variantLabel: String): Boolean {
        if (variantLabel.isEmpty()) return true
        if (productName.equals(variantLabel, ignoreCase = true)) return true
        if (productName.startsWith("$variantLabel ", ignoreCase = true)) return true
        if (productName.endsWith(" $variantLabel", ignoreCase = true)) return true
        return false
    }
}
