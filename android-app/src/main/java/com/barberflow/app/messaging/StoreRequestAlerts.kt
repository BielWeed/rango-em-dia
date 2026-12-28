package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors

/**
 * Aviso no celular quando um cliente pede para falar com a loja (plano 18/12/2026, adaptado do Barber Flow).
 *
 * Regras que esta classe garante:
 * - Uma notificação POR CONVERSA (`tag = conversationId`, id 7105): o mesmo pedido de novo substitui o primeiro.
 * - Nunca lança para dentro do robô: sem permissão, com notificações desligadas ou com erro do sistema, não posta e segue.
 * - Na tela bloqueada só aparece a versão genérica, sem o nome do cliente (`VISIBILITY_PRIVATE` + versão pública).
 * - Toque e "Ver em Clientes" abrem a tela Clientes (onde está o cartão "Esperando atendimento"); "Já atendi, devolver ao
 *   robô" vai para [ReturnToRobotReceiver].
 * - Cada conversa tem as próprias intenções (`data` única), explícitas e imutáveis: uma notificação nunca age sobre outra.
 */
internal class StoreRequestAlerts(
    context: Context,
    /** Costura de teste: troca a entrega ao sistema (para simular `SecurityException`). */
    private val notifier: ((String?, Int, Notification) -> Unit)? = null,
) {
    private val context: Context = context.applicationContext ?: context

    /**
     * Devolve `true` só se a notificação saiu de verdade. Nunca lança.
     * [pixCancelados]: pedidos no Pix cancelados há pouco. Quem pede a casa agora pode estar cobrando um Pix que nunca caiu.
     * [silent]: fica na bandeja (o dono sempre vê quem espera) mas sem som nem vibração, para o celular não tocar de novo.
     * [onPosted]: só dispara quando o aviso saiu com som (`!silent` e [RobotAlerts.isChannelAudible]), para canal silenciado
     * não queimar a guarda de som de 30 min.
     */
    fun raise(
        conversationId: String,
        displayName: String,
        silent: Boolean = false,
        pedido: Int? = null,
        pixCancelados: List<Int> = emptyList(),
        onPosted: () -> Unit = {},
    ): Boolean = try {
        if (!RobotAlerts.canPost(context)) {
            false
        } else {
            ensureChannel()
            // Canal desligado pelo dono: o Android descarta o aviso sem erro. Devolver `false` evita gastar a janela de 30 min
            // de toque com um aviso que nunca apareceu.
            if (RobotAlerts.isChannelBlocked(context, CHANNEL_ID)) {
                false
            } else {
                deliver(conversationId, build(conversationId, displayName, silent, pedido, pixCancelados))
                // Canal silenciado (IMPORTANCE_LOW/MIN) ou aviso silencioso: posta na bandeja, mas não queima a guarda de som.
                if (!silent && RobotAlerts.isChannelAudible(context, CHANNEL_ID)) {
                    onPosted()
                }
                true
            }
        }
    } catch (error: Exception) {
        Log.w(TAG, "aviso de pedido da loja não saiu: ${error.javaClass.simpleName}")
        false
    }

    /**
     * O robô errou nesta conversa. Ocupa o lugar do "quer falar com a casa": é a mesma espera, um aviso só por cliente, e sai junto com ela.
     * Para tocar, o anterior sai antes; [silencioso] só o atualiza na bandeja (ou o põe de volta). Nunca lança.
     * [onPosted] só dispara quando o aviso saiu com som (`!silencioso` e [RobotAlerts.isChannelAudible]).
     */
    fun raiseRoboParou(
        notice: OwnerNotice.RoboParou,
        displayName: String,
        silencioso: Boolean = false,
        onPosted: () -> Unit = {},
    ): Boolean = try {
        ensureChannel()
        if (!RobotAlerts.canPost(context) || RobotAlerts.isChannelBlocked(context, CHANNEL_ID)) {
            false
        } else {
            if (!silencioso) tirar(notice.conversationId, NOTIFICATION_ID)
            val titulo = ErroNaConversa.tituloDoAviso(displayName, notice.deNovo)
            val texto = ErroNaConversa.textoDoAviso(notice.deNovo, notice.comCarrinho)
            deliver(notice.conversationId, montar(notice.conversationId, titulo, texto, AvisoDeOlhar.TITULO_PUBLICO, silencioso))
            if (!silencioso && RobotAlerts.isChannelAudible(context, CHANNEL_ID)) {
                onPosted()
            }
            true
        }
    } catch (error: Exception) {
        Log.w(TAG, "aviso de erro na conversa não saiu: ${error.javaClass.simpleName}")
        false
    }

    /**
     * O DONO devolveu a conversa (botão da notificação, cartão da tela Clientes, tela Conversas): tira o aviso e zera o
     * limite de toque de 30 min dessa conversa, para um novo pedido do mesmo cliente tocar de novo. Não é o "0" do cliente
     * (ver [clienteVoltou]). Nunca lança.
     */
    fun ownerReturned(conversationId: String) {
        cancel(conversationId)
        try {
            StoreRequestThrottle(context).forget(conversationId)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui zerar o limite de avisos: ${error.javaClass.simpleName}")
        }
    }

    /** Tira os avisos desta conversa da bandeja. Nunca lança. */
    fun cancel(conversationId: String) = tirar(conversationId, NOTIFICATION_ID, AvisoDeOlhar.NOTIFICATION_ID, AvisoDeOlhar.RECADO_ID, AvisoDeOlhar.PIX_ID, AvisoDeOlhar.MENSAGEM_ID, *AvisoDeOlhar.ASSUNTO_IDS.toIntArray())

    /** A casa acabou de ser chamada por esta conversa, e o robô parou nela: "o robô continua atendendo" deixou de ser verdade. */
    fun tirarMensagem(conversationId: String) = tirar(conversationId, AvisoDeOlhar.MENSAGEM_ID)

    /** O CLIENTE voltou ao robô com "0": só o pedido de atendimento acabou. O comprovante que a casa ainda não viu continua na bandeja. */
    fun clienteVoltou(conversationId: String) = tirar(conversationId, NOTIFICATION_ID)

    private fun tirar(conversationId: String, vararg avisos: Int) {
        try {
            val manager = context.getSystemService(NotificationManager::class.java)
            for (id in avisos) manager?.cancel(conversationId, id)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui limpar o aviso de pedido da loja: ${error.javaClass.simpleName}")
        }
    }

    private fun deliver(conversationId: String, notification: Notification) {
        val send = notifier
        if (send != null) {
            send(conversationId, NOTIFICATION_ID, notification)
        } else {
            val manager = context.getSystemService(NotificationManager::class.java)
                ?: throw IllegalStateException("NotificationManager unavailable")
            manager.notify(conversationId, NOTIFICATION_ID, notification)
        }
    }

    private fun build(conversationId: String, displayName: String, silent: Boolean, pedido: Int?, pixCancelados: List<Int>): Notification {
        // Sem nome de verdade (rótulo que o próprio app inventa, controles/invisíveis ou vazio): título genérico e "essa pessoa".
        val safeName = sanitizeClientDisplayNameOrNull(displayName).orEmpty()
        val named = !isPlaceholderName(safeName)
        val title = if (named) title(safeName) else PUBLIC_TITLE
        // "Aceitar e mandar" sem ler o recado mandaria à cozinha o pedido sem a mudança: a casa precisa saber que é de um pedido.
        val text = antesDeDevolver(pixCancelados) + (if (pedido != null) "Tem o pedido #$pedido em andamento. " else "") + text(if (named) firstNameOf(safeName) else null)
        return montar(conversationId, title, text, PUBLIC_TITLE, silent)
    }

    private fun montar(conversationId: String, title: String, text: String, publicTitle: String, silent: Boolean): Notification {
        val data = dataFor(conversationId)
        val open = PendingIntent.getActivity(
            context,
            requestCode(conversationId),
            MainActivity.openTabIntent(context, MainTab.CLIENTES, data),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val giveBack = PendingIntent.getBroadcast(
            context,
            requestCode(conversationId),
            ReturnToRobotReceiver.intentFor(context, conversationId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val generic = versaoDaTelaBloqueada(context, CHANNEL_ID, publicTitle)
        return avisoDoRango(context, CHANNEL_ID, NotificationCompat.CATEGORY_MESSAGE)
            .setSmallIcon(R.drawable.ic_stat_robo)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .addAction(NotificationCompat.Action.Builder(0, ACTION_VIEW, open).build())
            // Desfaz o silêncio do robô naquela conversa: no Android 12+ pede o desbloqueio do celular antes.
            .addAction(NotificationCompat.Action.Builder(0, ACTION_GIVE_BACK, giveBack).setAuthenticationRequired(true).build())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(generic)
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .build()
    }

    internal fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // Criar um canal que já existe não muda nada: o que o dono ajustou nas configurações do celular vale.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                description = "Avisa quando um cliente pede para falar com a casa e o robô passa a só avisar que a casa vai responder."
                enableVibration(true)
            },
        )
    }

    companion object {
        private const val TAG = "StoreRequestAlerts"
        const val CHANNEL_ID = "pedido_loja"
        const val CHANNEL_NAME = "Cliente pediu a casa"
        const val NOTIFICATION_ID = 7105
        const val PUBLIC_TITLE = "Um cliente quer falar com a casa"
        const val ACTION_VIEW = "Ver em Clientes"
        const val ACTION_GIVE_BACK = "Já atendi, devolver ao robô"

        fun title(name: String): String = "$name quer falar com a casa"

        /**
         * Rótulos que o PRÓPRIO app põe no lugar de um nome que não veio: "Conversa" (o WhatsApp não mandou nome do contato:
         * `OperationalNotificationParser` e `OperationalMessageProcessor`), "Contato" (`safeConversationName`, sem rótulo
         * nenhum) e "Cliente WhatsApp" (o cadastro provisório do robô). Comparação pelo texto inteiro: um contato que se
         * chama "Conversa Fiada Adega" é um nome de verdade.
         */
        internal fun isPlaceholderName(name: String): Boolean =
            name.isBlank() || PLACEHOLDER_NAMES.any { it.equals(name.trim(), ignoreCase = true) }

        private val PLACEHOLDER_NAMES = listOf("Conversa", "Contato", "Cliente WhatsApp")

        /** O robô segue respondendo (aviso e lembrete), mas só isso: não é mais "parou de responder". */
        fun text(firstName: String?): String =
            "Até você devolver, o robô só avisa ${firstName ?: "essa pessoa"} que a casa vai responder. Responda no WhatsApp e, quando terminar, devolva ao robô na tela Clientes."

        /** Vem na frente de tudo: na bandeja recolhida só o começo aparece. */
        private fun antesDeDevolver(pixCancelados: List<Int>): String = when (pixCancelados.size) {
            0 -> ""
            1 -> "O pedido #${pixCancelados.single()} foi cancelado. Antes de devolver, veja no banco se o Pix caiu. "
            else -> "Há pedidos cancelados no Pix. Antes de devolver, veja no banco se caiu. "
        }

        /** `data` única por conversa: sem isso o Android trataria as intenções de duas conversas como a mesma. */
        internal fun dataFor(conversationId: String): Uri =
            Uri.Builder().scheme("rangoemdia").authority("pedido-loja").appendPath(conversationId).build()

        private fun requestCode(conversationId: String): Int = NOTIFICATION_ID * 31 + conversationId.hashCode()

        /** Primeiro nome para a frase ("Lucas Teste" vira "Lucas"); `null` se o nome não tem nada legível. */
        private fun firstNameOf(displayName: String): String? =
            displayName.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * O botão "Já atendi, devolver ao robô" da notificação. Não exportado: só recebe a intenção imutável que o próprio app
 * pôs na notificação. Valida a ação e o formato do id ANTES de abrir o banco e roda o MESMO caminho seguro do cartão
 * da tela Clientes ([ConversationBindings.returnToRobot] com `requireWaitingForStore`): nunca desbloqueia, nunca tira
 * a pausa geral do robô, não age durante restauração ou apagamento e, se não conseguir devolver, deixa o aviso lá.
 */
class ReturnToRobotReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RETURN_TO_ROBOT) return
        val conversationId = intent.getStringExtra(EXTRA_CONVERSATION_ID) ?: return
        if (!ID_REGEX.matches(conversationId)) return
        val app = context.applicationContext ?: context
        // goAsync mantém o receptor vivo enquanto o trabalho de fundo termina (limite curto: a devolução é uma gravação
        // pequena). Fora de uma entrega real do Android (chamada direta nos testes) ele devolve null.
        val pending = goAsync()
        background(
            Runnable {
                try {
                    runBlocking { withTimeout(TIMEOUT_MS) { handle(app, conversationId) } }
                } catch (cancelled: CancellationException) {
                    Log.w(TAG, "devolução ao robô demorou demais")
                } catch (error: Exception) {
                    Log.w(TAG, "devolução ao robô não concluída: ${error.javaClass.simpleName}")
                } finally {
                    pending?.finish()
                }
            },
        )
    }

    private suspend fun handle(context: Context, conversationId: String) {
        val db = databaseProvider(context)
        val alerts = StoreRequestAlerts(context)
        val settings = MessagingSettings(context)
        val bindings = ConversationBindings(
            db,
            onLeftWaiting = { alerts.ownerReturned(it) },
            onLabelBlockedConfirmations = { clientId, confirmations ->
                recordUnsentConfirmationWarning(db, settings, clientId, confirmations)
            },
        )
        when (bindings.returnToRobot(conversationId, requireWaitingForStore = true)) {
            // Devolveu: o próprio gancho já tirou o aviso.
            ReturnToRobotResult.RETURNED -> Unit
            // A conversa já não espera a loja (devolvida, bloqueada, apagada): o aviso ficou velho.
            ReturnToRobotResult.NOT_WAITING -> alerts.cancel(conversationId)
            // Cliente em duas conversas, manutenção ou falha: continua esperando, o aviso continua.
            ReturnToRobotResult.CLIENT_LINKED_ELSEWHERE, ReturnToRobotResult.MAINTENANCE, ReturnToRobotResult.FAILED -> Unit
        }
    }

    companion object {
        private const val TAG = "ReturnToRobotReceiver"
        const val ACTION_RETURN_TO_ROBOT = "com.robopedidos.app.action.RETURN_TO_ROBOT"
        const val EXTRA_CONVERSATION_ID = "com.robopedidos.app.extra.CONVERSATION_ID"
        private const val TIMEOUT_MS = 8_000L
        private val ID_REGEX = Regex("wa:[0-9a-f]{64}")
        private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "devolver-ao-robo").apply { isDaemon = true } }

        @Volatile internal var background: (Runnable) -> Unit = { task -> worker.execute(task) }
        @Volatile internal var databaseProvider: (Context) -> AppDatabase = { AppDatabase.open(it) }

        internal fun resetForTest() {
            background = { task -> worker.execute(task) }
            databaseProvider = { AppDatabase.open(it) }
        }

        /** Intenção explícita, com `data` única por conversa (o Android compara por ela e não pelos extras). */
        fun intentFor(context: Context, conversationId: String): Intent =
            Intent(context, ReturnToRobotReceiver::class.java)
                .setAction(ACTION_RETURN_TO_ROBOT)
                .setData(StoreRequestAlerts.dataFor(conversationId))
                .putExtra(EXTRA_CONVERSATION_ID, conversationId)
    }
}
