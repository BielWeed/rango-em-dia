package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.cardapio.Pedido
import org.json.JSONArray
import org.json.JSONObject

/**
 * Serializa e desserializa [OrderConversationState] em JSON usando `org.json`.
 * [decode] nunca lança: entrada nula, malformada, de versão desconhecida ou com valor inválido inicia estado limpo.
 */
object OrderStateCodec {
    fun encode(state: OrderConversationState): String {
        val root = JSONObject()
            .put("version", state.version)
            .put("step", state.step.name)
            .put("orderKey", state.orderKey)
            .put("cart", JSONArray().also { array -> state.cart.forEach { array.put(encodeLine(it)) } })
            .put("menu", JSONArray().also { array -> state.menu.forEach { array.put(it) } })
            .put("page", state.page)
            .put("minorThisSession", state.minorThisSession)
            .put("hasLocationPin", state.hasLocationPin)
            .put("addressLocked", state.addressLocked)
            .put("invalidCount", state.invalidCount)
            .put("mediaCount", state.mediaCount)
            .put("softErrorCount", state.softErrorCount)
            .put("firstContact", state.firstContact)
            .put("priceUpdatePending", state.priceUpdatePending)
        state.categoryId?.let { root.put("categoryId", it) }
        state.customerBringsDeposit?.let { root.put("customerBringsDeposit", it) }
        state.neighborhoodId?.let { root.put("neighborhoodId", it) }
        state.address?.let { root.put("address", it) }
        state.paymentMethod?.let { root.put("paymentMethod", it.name) }
        state.cashChangeForCents?.let { root.put("cashChangeForCents", it) }
        state.reviewedTotalCents?.let { root.put("reviewedTotalCents", it) }
        state.handoffOutboxId?.let { root.put("handoffOutboxId", it) }
        state.addressPromptOutboxId?.let { root.put("addressPromptOutboxId", it) }
        state.reviewOutboxId?.let { root.put("reviewOutboxId", it) }
        state.closedNoticeUntil?.let { root.put("closedNoticeUntil", it) }
        state.closedNoticeOutboxId?.let { root.put("closedNoticeOutboxId", it) }
        state.screenOutboxId?.let { root.put("screenOutboxId", it) }
        state.avisoNaFila?.let { root.put("avisoNaFila", it) }
        state.avisoOutboxId?.let { root.put("avisoOutboxId", it) }
        state.selectedProductId?.let { root.put("selectedProductId", it) }
        state.selectedVariantId?.let { root.put("selectedVariantId", it) }
        state.selectedTemperature?.let { root.put("selectedTemperature", it.name) }
        if (state.pedido != Pedido()) root.put("pedido", PedidoCodec.encode(state.pedido))
        if (state.emMontagem) root.put("emMontagem", true)
        state.alergiaEm?.let { root.put("alergiaEm", it) }
        if (state.naConta) root.put("naConta", true)
        if (state.paradas > 0) root.put("paradas", state.paradas)
        if (state.comecouComFrase) root.put("comecouComFrase", true)
        if (state.convidouPix) root.put("convidouPix", true)
        if (state.frasesAntesDoNome.isNotEmpty()) root.put("frasesAntesDoNome", JSONArray(state.frasesAntesDoNome))
        state.balao?.let {
            root.put("balao", JSONObject().put("pedido", PedidoCodec.encode(it.pedido)).put("textos", JSONArray(it.textos)).put("erros", it.erros))
        }
        return root.toString()
    }

    fun decode(json: String?, newOrderKey: () -> String): OrderConversationState {
        if (json.isNullOrBlank()) return OrderConversationState(orderKey = newOrderKey())
        return try {
            decodeStrict(json)
        } catch (_: Exception) {
            OrderConversationState(orderKey = newOrderKey())
        }
    }

    private fun decodeStrict(json: String): OrderConversationState {
        val root = JSONObject(json)
        val version = root.requireInt("version")
        require(version == OrderConversationState.CURRENT_VERSION) { "versão não suportada: $version" }
        val step = OrderStep.valueOf(root.requireString("step"))
        val orderKey = root.requireString("orderKey")
        val cart = decodeCart(root.optionalArray("cart"))
        val menu = decodeMenu(root.optionalArray("menu"))
        val paymentMethod = root.optionalString("paymentMethod")?.let { PaymentMethod.valueOf(it) }
        val selectedTemperature = root.optionalString("selectedTemperature")?.let { Temperature.valueOf(it) }
        return OrderConversationState(
            step = step,
            orderKey = orderKey,
            cart = cart,
            menu = menu,
            page = root.optionalInt("page", 0),
            categoryId = root.optionalString("categoryId"),
            minorThisSession = root.optionalBoolean("minorThisSession", false),
            customerBringsDeposit = root.optionalNullableBoolean("customerBringsDeposit"),
            neighborhoodId = root.optionalString("neighborhoodId"),
            address = root.optionalString("address"),
            hasLocationPin = root.optionalBoolean("hasLocationPin", false),
            addressLocked = root.optionalBoolean("addressLocked", false),
            paymentMethod = paymentMethod,
            cashChangeForCents = root.optionalLong("cashChangeForCents"),
            reviewedTotalCents = root.optionalLong("reviewedTotalCents"),
            invalidCount = root.optionalInt("invalidCount", 0),
            mediaCount = root.optionalInt("mediaCount", 0),
            softErrorCount = root.optionalInt("softErrorCount", 0),
            firstContact = root.optionalBoolean("firstContact", false),
            handoffOutboxId = root.optionalString("handoffOutboxId"),
            addressPromptOutboxId = root.optionalString("addressPromptOutboxId"),
            reviewOutboxId = root.optionalString("reviewOutboxId"),
            priceUpdatePending = root.optionalBoolean("priceUpdatePending", false),
            closedNoticeUntil = root.optionalLong("closedNoticeUntil"),
            closedNoticeOutboxId = root.optionalString("closedNoticeOutboxId"),
            // "rebuiltOutboxId": nome do campo até a 0.4.4, quando só a lista refeita era acompanhada.
            screenOutboxId = root.optionalString("screenOutboxId") ?: root.optionalString("rebuiltOutboxId"),
            avisoNaFila = root.optionalString("avisoNaFila"),
            avisoOutboxId = root.optionalString("avisoOutboxId"),
            selectedProductId = root.optionalString("selectedProductId"),
            selectedVariantId = root.optionalString("selectedVariantId"),
            selectedTemperature = selectedTemperature,
            pedido = root.optJSONObject("pedido")?.let(PedidoCodec::decode) ?: Pedido().also { require(!root.has("pedido")) { "pedido inválido" } },
            emMontagem = root.optionalBoolean("emMontagem", false),
            alergiaEm = root.optionalLong("alergiaEm"),
            balao = root.optJSONObject("balao")?.let(::decodeBalao),
            naConta = root.optionalBoolean("naConta", false),
            paradas = root.optInt("paradas", 0).coerceIn(0, 100),
            comecouComFrase = root.optionalBoolean("comecouComFrase", false),
            convidouPix = root.optionalBoolean("convidouPix", false),
            frasesAntesDoNome = root.optJSONArray("frasesAntesDoNome")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            version = version,
        )
    }

    /** Só serve para juntar o balão seguinte: estragado, some, e a conversa continua. */
    private fun decodeBalao(json: JSONObject): BalaoAnterior? = runCatching {
        val textos = json.getJSONArray("textos")
        BalaoAnterior(PedidoCodec.decode(json.getJSONObject("pedido")), (0 until textos.length()).map(textos::getString), json.getInt("erros"))
    }.getOrNull()

    private fun encodeLine(line: CartLine): JSONObject = JSONObject()
        .put("productId", line.productId)
        .put("variantId", line.variantId)
        .put("temperature", line.temperature.name)
        .put("quantity", line.quantity)
        .put("unitPriceCents", line.unitPriceCents)
        .put("productName", line.productName)
        .put("variantLabel", line.variantLabel)
        .put("isAlcoholic", line.isAlcoholic)
        .put("hasReturnableDeposit", line.hasReturnableDeposit)
        .put("depositUnitCents", line.depositUnitCents)
        .put("priceUpdated", line.priceUpdated)

    private fun decodeCart(array: JSONArray?): List<CartLine> {
        if (array == null) return emptyList()
        require(array.length() <= OrderConversationState.MAX_CART_LINES) {
            "carrinho acima do limite de ${OrderConversationState.MAX_CART_LINES} linhas"
        }
        return (0 until array.length()).map { index ->
            val item = array.opt(index)
            if (item !is JSONObject) throw IllegalArgumentException("linha de carrinho inválida no índice $index")
            CartLine(
                productId = item.requireString("productId"),
                variantId = item.requireString("variantId"),
                temperature = Temperature.valueOf(item.requireString("temperature")),
                quantity = item.requireInt("quantity"),
                unitPriceCents = item.requireLong("unitPriceCents"),
                productName = item.requireString("productName"),
                variantLabel = item.requireString("variantLabel"),
                isAlcoholic = item.optionalBoolean("isAlcoholic", false),
                hasReturnableDeposit = item.optionalBoolean("hasReturnableDeposit", false),
                depositUnitCents = item.optionalLong("depositUnitCents") ?: 0L,
                priceUpdated = item.optionalBoolean("priceUpdated", false),
            )
        }
    }

    private fun decodeMenu(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { index ->
            val item = array.opt(index)
            if (item !is String) throw IllegalArgumentException("token de menu inválido no índice $index")
            item
        }
    }

    private fun JSONObject.requireString(key: String): String {
        val value = opt(key)
        if (value !is String) throw IllegalArgumentException("esperado texto em $key")
        return value
    }

    private fun JSONObject.optionalString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return requireString(key)
    }

    private fun JSONObject.requireInt(key: String): Int {
        val value = opt(key)
        return when (value) {
            is Int -> value
            is Long -> if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt()
            else throw IllegalArgumentException("inteiro fora de faixa em $key")
            else -> throw IllegalArgumentException("esperado inteiro em $key")
        }
    }

    private fun JSONObject.optionalInt(key: String, default: Int): Int {
        if (!has(key) || isNull(key)) return default
        return requireInt(key)
    }

    private fun JSONObject.requireLong(key: String): Long {
        val value = opt(key)
        return when (value) {
            is Int -> value.toLong()
            is Long -> value
            else -> throw IllegalArgumentException("esperado inteiro longo em $key")
        }
    }

    private fun JSONObject.optionalLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return requireLong(key)
    }

    private fun JSONObject.optionalBoolean(key: String, default: Boolean): Boolean {
        if (!has(key) || isNull(key)) return default
        val value = opt(key)
        if (value !is Boolean) throw IllegalArgumentException("esperado booleano em $key")
        return value
    }

    private fun JSONObject.optionalNullableBoolean(key: String): Boolean? {
        if (!has(key) || isNull(key)) return null
        val value = opt(key)
        if (value !is Boolean) throw IllegalArgumentException("esperado booleano em $key")
        return value
    }

    private fun JSONObject.optionalArray(key: String): JSONArray? {
        if (!has(key) || isNull(key)) return null
        val value = opt(key)
        if (value !is JSONArray) throw IllegalArgumentException("esperado lista em $key")
        return value
    }
}
