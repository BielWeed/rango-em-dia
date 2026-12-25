package com.barberflow.app.adega.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import com.barberflow.app.adega.data.resolveStoreTimeZone
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.clientes.phonesMatchForComparison
import com.barberflow.app.conversation.ConversationStyles
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.ManualNotifyEcho
import com.barberflow.app.messaging.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

internal const val ECHO_RECORD_FAILED_WARNING =
    "Não deu para avisar o robô: ele vai pausar esta conversa quando você mandar."
internal const val WHATSAPP_BUSINESS_MISSING_MESSAGE =
    "WhatsApp Business não encontrado neste celular."

internal enum class NotifyOutcome {
    OPENED_CHAT,
    OPENED_SHARE,
    WHATSAPP_MISSING,
}

internal data class NotifyCustomerResult(
    val outcome: NotifyOutcome,
    val echoRecordFailed: Boolean,
)

/**
 * Lê o estilo configurado para a adega (`conversation_preferences.stylePresetId`) para decidir
 * se as mensagens manuais de pedido levam emojis decorativos. Padrão sem linha gravada: com emojis.
 */
internal suspend fun readOrderMessagesUseEmojis(db: AppDatabase): Boolean {
    val prefs = db.dao().conversationPreferences()
    return prefs?.let { ConversationStyles.usesDecorativeEmojis(it.stylePresetId) } ?: true
}

/**
 * Grava o eco `MANUAL_NOTIFY` (quando há conversa vinculada) com o MESMO texto pré-preenchido e
 * abre o WhatsApp Business (`com.whatsapp.w4b`) em conversa direta (`wa.me`) ou compartilhamento.
 */
internal suspend fun notifyCustomer(
    context: Context,
    db: AppDatabase,
    order: OrderWithItems,
    withEmojis: Boolean,
): NotifyOutcome = notifyCustomerDetailed(context, db, order, withEmojis).outcome

internal suspend fun notifyCustomerDetailed(
    context: Context,
    db: AppDatabase,
    order: OrderWithItems,
    withEmojis: Boolean,
): NotifyCustomerResult = notifyCustomerDetailed(
    context,
    db,
    order,
    if (order.order.status == OrderStatus.ACCEPTED) OrderMessages.customerAcceptedText(order, resolveStoreTimeZone(db), pedidosNowEpochMs(), withEmojis)
    else OrderMessages.customerDispatchText(order, withEmojis = withEmojis, enderecoDaCasa = db.restaurante().casa()?.enderecoDaCasa.orEmpty()),
)

/** [recusa]: o texto é o recado de pedido cancelado, que devolve ao robô a conversa que esperava a casa. */
internal suspend fun notifyCustomerDetailed(context: Context, db: AppDatabase, order: OrderWithItems, text: String, recusa: Boolean = false): NotifyCustomerResult {
    var echoRecordFailed = false
    // Cliente que pediu APAGAR (ou que não existe mais): nada de texto dele guardado nem número usado.
    // O aviso vai pelo compartilhar comum; o pedido em andamento ainda tem a conversa, mas o eco ficaria para sempre.
    val erased = isClientErased(db, order.order.clientId)
    val conversationId = order.order.conversationId.takeUnless { erased }
    if (conversationId != null) {
        try {
            finishDespiteRotation { ManualNotifyEcho.record(db, conversationId, text, refusal = recusa) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            echoRecordFailed = true
        }
    }

    val digits = if (erased) null else telefoneDoCliente(db, order.order)
    val outcome = withContext(Dispatchers.Main.immediate) {
        openWhatsAppBusiness(context, digits, text)
    }
    return NotifyCustomerResult(
        outcome = outcome,
        echoRecordFailed = echoRecordFailed,
    )
}

/** Abre a conversa do cliente em branco, para a casa escrever. `false`: não há número de telefone para abrir (ou o cliente apagou os dados). */
internal suspend fun abrirConversaDoCliente(context: Context, db: AppDatabase, order: Order): Boolean {
    val digits = if (isClientErased(db, order.clientId)) null else telefoneDoCliente(db, order)
    if (digits == null) return false
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).apply { setPackage(WHATSAPP_BUSINESS_PACKAGE) }
    val abriu = withContext(Dispatchers.Main.immediate) { startActivitySafely(context, intent) }
    if (!abriu) throw FeedbackNotice(WHATSAPP_BUSINESS_MISSING_MESSAGE)
    return true
}

/**
 * Para onde vai o aviso: a conversa que fez o pedido. Quem tem dois números na agenda da casa pode ter pedido do outro, e o número
 * do cadastro abriria outra conversa, às vezes de outra pessoa. Sem número brasileiro completo na conversa, vale o do cadastro, que a
 * casa pode ter corrigido depois do pedido.
 */
internal suspend fun telefoneDoCliente(db: AppDatabase, order: Order): String? {
    val cadastro = telefoneDoCadastro(db, order)
    val daConversa = order.conversationId?.let { db.dao().messagingBinding(it)?.detectedPhone }?.filter { it in '0'..'9' }
        ?.takeIf { it.startsWith("55") && it.length in 12..13 && OrderMessages.waMeDigits(it) == it }
    return daConversa?.takeUnless { phonesMatchForComparison(cadastro, it) } ?: OrderMessages.waMeDigits(cadastro) ?: daConversa
}

private suspend fun telefoneDoCadastro(db: AppDatabase, order: Order): String =
    order.clientId?.let { db.dao().client(it) }?.phone?.takeIf { OrderMessages.waMeDigits(it) != null } ?: order.customerPhoneSnapshot

/** O entregador recebe o mesmo número escolhido para avisar o cliente: o da conversa do pedido e, sem ele, o do cadastro. */
internal suspend fun comTelefoneDeAgora(db: AppDatabase, order: Order): Order {
    val escolhido = telefoneDoCliente(db, order) ?: return order
    return order.copy(customerPhoneSnapshot = escolhido)
}

internal suspend fun isClientErased(db: AppDatabase, clientId: String?): Boolean {
    if (clientId == null) return true
    val client = try {
        db.dao().client(clientId)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null // sem conseguir ler, o caminho seguro é não guardar texto nem usar o número
    } ?: return true
    return client.anonymizedAt != null
}

/** Abre o seletor de compartilhamento do Android com o texto pronto para o entregador (sem pacote fixo). */
internal fun shareWithCourier(context: Context, text: String) {
    shareText(context, text, "Mandar ao entregador")
}

internal fun shareWithKitchen(context: Context, text: String) = shareText(context, text, "Mandar para a cozinha")

/**
 * Lê o pedido de novo: a cozinha recebe o que está gravado, não o que a tela tinha. Com o telefone da cozinha guardado, abre direto
 * a conversa dela; sem ele (ou para um grupo), a casa escolhe para quem mandar.
 */
internal suspend fun mandarParaCozinha(context: Context, db: AppDatabase, store: OrderStore, orderId: String, zone: ZoneId) {
    val full = store.order(orderId) ?: throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
    val text = OrderMessages.kitchenText(full, zone)
    val digits = db.restaurante().casa()?.telefoneDaCozinha?.let(OrderMessages::waMeDigits)
    withContext(Dispatchers.Main.immediate) {
        if (digits == null) shareWithKitchen(context, text)
        else if (openWhatsAppBusiness(context, digits, text) == NotifyOutcome.WHATSAPP_MISSING) throw FeedbackNotice(WHATSAPP_BUSINESS_MISSING_MESSAGE)
    }
}

private fun shareText(context: Context, text: String, title: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    startActivitySafely(context, Intent.createChooser(sendIntent, title))
}

private const val MAX_TEXTO_NO_ENDERECO = 2_000

private fun openWhatsAppBusiness(
    context: Context,
    digits: String?,
    text: String,
): NotifyOutcome {
    // Pedido enorme não cabe num endereço de internet: vai pelo compartilhar, inteiro, e a casa escolhe o contato.
    if (digits != null && text.length <= MAX_TEXTO_NO_ENDERECO) {
        val chatIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://wa.me/$digits?text=${Uri.encode(text)}"),
        ).apply {
            setPackage(WHATSAPP_BUSINESS_PACKAGE)
        }
        if (startActivitySafely(context, chatIntent)) {
            return NotifyOutcome.OPENED_CHAT
        }
    }

    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        setPackage(WHATSAPP_BUSINESS_PACKAGE)
    }
    return if (startActivitySafely(context, shareIntent)) {
        NotifyOutcome.OPENED_SHARE
    } else {
        NotifyOutcome.WHATSAPP_MISSING
    }
}

private fun startActivitySafely(context: Context, intent: Intent): Boolean {
    if (context.findActivity() == null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
