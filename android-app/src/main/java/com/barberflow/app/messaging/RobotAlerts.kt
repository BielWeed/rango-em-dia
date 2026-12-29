package com.barberflow.app.messaging

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.activation.clockDoubtText
import com.barberflow.app.adega.data.DEFAULT_STORE_ZONE
import com.barberflow.app.cardapio.hora
import java.time.Instant
import java.time.ZoneId

/** Por que o robô parou (spec A). Todos tocam no canal principal, respeitando a guarda de 30 minutos. */
enum class RobotAlertKind { FALHAS, DESCONECTADO, PERMISSAO, PAUSA_HORA, ATIVACAO, TESTE_VENCIDO, PLANO_VENCIDO }

/** Estado dos avisos no celular: tudo ligado, nenhum aparece, ou só canais específicos desligados. */
sealed interface RobotAlertsState {
    /** Todos os avisos acompanhados podem aparecer normalmente. */
    data object Enabled : RobotAlertsState

    /** Sem permissão ou com as notificações do app desligadas: nenhum aviso aparece, nem o de pedido novo nem o de robô parado. */
    data object StopAlertsOff : RobotAlertsState

    /**
     * O app pode avisar, mas a dona desligou (ou deixou sem som) estes canais nas configurações do celular. Só com
     * [OrderAlerts.CHANNEL_NAME] na lista é que o pedido novo não toca.
     */
    data class ChannelsOff(val channelNames: List<String>) : RobotAlertsState
}

/** O pedido novo toca neste celular? Só não toca quando nada aparece ou quando o canal dos pedidos está desligado ou sem som. */
internal val RobotAlertsState.newOrderRings: Boolean
    get() = when (this) {
        RobotAlertsState.Enabled -> true
        RobotAlertsState.StopAlertsOff -> false
        is RobotAlertsState.ChannelsOff -> OrderAlerts.CHANNEL_NAME !in channelNames
    }

/**
 * O aviso à dona, no celular, quando o robô para (spec aprovada 17/12/2026).
 *
 * Regras que esta classe garante:
 * - UMA notificação (mesmo id): um aviso novo substitui o anterior.
 * - Toca UMA vez por parada: o mesmo aviso ativo nunca é repostado, nem por vigia, nem por abertura do app.
 * - Se o último aviso COM som foi há menos de 30 minutos, o novo sai no canal silencioso.
 * - Sem permissão, sem notificações ligadas ou com erro do sistema: não posta nada e NÃO quebra nada.
 * - Nunca aparece nome de cliente: os textos são fixos.
 *
 * Nada aqui roda dentro da trava de segurança do robô: quem chama entrega o sinal fora dela (ver [drain]).
 */
internal class RobotAlerts(
    context: Context,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = { DEFAULT_STORE_ZONE },
    /** Costura de teste: troca a entrega ao sistema (para simular `SecurityException`). */
    private val notifier: ((Int, Notification) -> Unit)? = null,
) {
    private val context = context.applicationContext
    private val state = RobotWatchState(this.context, now)

    /** O sistema deixa avisar? (permissão do Android 13+, e notificações do app não desligadas.) */
    fun canPost(): Boolean = canPost(context)

    /** Há um aviso que já foi entregue e ainda não foi desfeito (pela volta do robô ou pela dona)? */
    fun hasActiveAlert(): Boolean = state.activeAlertKind != null

    /**
     * Posta o aviso. Devolve `true` só se saiu de verdade; `false` se já havia o mesmo aviso, se o robô nunca foi
     * configurado, se o celular não deixa ou se o sistema falhou. Nada disso lança.
     */
    fun raise(
        kind: RobotAlertKind,
        resumeAt: Long? = null,
        /** Teste ou plano vencido só por uma data não confirmada: outro texto, e o mesmo tipo volta quando ela se confirma. */
        unconfirmedClock: Boolean = false,
        stillValid: (() -> Boolean)? = null,
    ): Boolean {
        // O fuso vem do banco: lido ANTES da trava, porque um banco danificado pede esta mesma trava para limpar os avisos.
        val fuso = if (kind == RobotAlertKind.PAUSA_HORA) runCatching(zone).getOrNull() else null
        return post(kind, resumeAt, unconfirmedClock, fuso ?: DEFAULT_STORE_ZONE, stillValid)
    }

    private fun post(
        kind: RobotAlertKind,
        resumeAt: Long?,
        unconfirmedClock: Boolean,
        fuso: ZoneId,
        stillValid: (() -> Boolean)?,
    ): Boolean = synchronized(LOCK) {
        // `stillValid`: quem decidiu avisar pode ter ficado para trás (sinal retirado, dona pausou/religou). Conferido
        // aqui, dentro da trava do aviso e logo antes de notificar, nunca antes de pegá-la.
        // Trava própria do aviso (nunca a `operationalLock`): vigia, serviço e telas podem pedir o mesmo aviso ao mesmo
        // tempo e só um toca. Quem chama já está fora da trava de segurança.
        try {
            if (!MessagingSettings(context).operationalEnabled) return@synchronized false
            if (kind == RobotAlertKind.PAUSA_HORA && resumeAt == null) return@synchronized false
            if (!canPost()) return@synchronized false
            val current = now()
            if (kind == RobotAlertKind.PAUSA_HORA && resumeAt!! <= current) return@synchronized false
            val alreadyShown = state.activeAlertKind == kind.name &&
                state.activeAlertClockDoubt == unconfirmedClock &&
                (kind != RobotAlertKind.PAUSA_HORA || state.activeAlertResumeAt == resumeAt)
            if (alreadyShown) return@synchronized false

            // Avisos de licença (ATIVACAO, TESTE_VENCIDO, PLANO_VENCIDO) têm precedência sobre avisos operacionais
            // (ex.: PERMISSAO em onListenerDisconnected sem licença): se sobrescritos, clearIfRunning(..., licensed = false)
            // apagaria o aviso na volta do ouvinte e deixaria o robô sem licença e sem notificação.
            if (!isActivationKind(kind.name) && isActivationKind(state.activeAlertKind)) {
                return@synchronized false
            }

            if (stillValid != null && !stillValid()) return@synchronized false

            val wantsSound = kind != RobotAlertKind.PAUSA_HORA
            val lastSound = state.lastSoundAt
            // Relógio que voltou (ajuste manual, rede): "tocou no futuro" não é "tocou há pouco". Sem isto, tudo ficava mudo.
            val guarded = lastSound != 0L && current >= lastSound && current - lastSound < SOUND_GUARD_MS
            val withSound = wantsSound && !guarded
            var channel = if (withSound) CHANNEL_PARADO else CHANNEL_PAUSA
            var rings = withSound
            ensureChannels()
            // Aviso grave dentro da guarda de som, com o canal silencioso desligado pela dona e o que toca aberto: soltar o
            // aviso seria deixar a parada (e, em licença vencida, o vigia que se desliga logo depois) sem nenhum aviso.
            // Um toque a mais, uma vez, é melhor que nenhum.
            if (wantsSound && !withSound && isChannelBlocked(context, channel) && !isChannelBlocked(context, CHANNEL_PARADO)) {
                channel = CHANNEL_PARADO
                rings = true
            }
            // Canal desligado pelo dono nas configurações do celular: o Android descarta o aviso sem erro. Não é "avisei":
            // gravar o aviso ativo e a guarda de som aqui deixaria a mesma parada muda depois que ele religar o canal.
            if (isChannelBlocked(context, channel)) return@synchronized false
            val notification = build(kind, resumeAt, unconfirmedClock, fuso, current, channel)
            deliver(notification)
            // Só marca depois de entregar: uma falha do sistema não deixa estado preso nem gasta a guarda de som.
            state.activeAlertKind = kind.name
            state.activeAlertResumeAt = resumeAt ?: 0L
            state.activeAlertClockDoubt = unconfirmedClock
            if (rings && isChannelAudible(context, channel)) state.lastSoundAt = current
            true
        } catch (error: Exception) {
            Log.w(TAG, "aviso do robô não saiu: ${error.javaClass.simpleName}")
            false
        }
    }

    /**
     * O celular reiniciou ou o app foi atualizado: a bandeja foi esvaziada, então um aviso que o app lembra ter postado
     * já não existe. Esquece o "já avisei" SEM mexer na bandeja (um aviso postado agora, por este processo, continua lá) e sem mexer na guarda de
     * som de 30 min. Sem isto, o vigia achava que a dona já sabia e nunca mais avisava daquela parada.
     */
    fun forgetAfterReboot() = synchronized(LOCK) {
        state.activeAlertKind = null
        state.activeAlertResumeAt = 0L
    }

    /** Tira o aviso da tela e esquece que ele estava ativo (a próxima parada toca de novo). */
    fun clear() = synchronized(LOCK) { clearLocked() }

    /** Tira só a pausa da hora. O sinal de "a pausa da hora acabou" nunca pode apagar um aviso de OUTRO tipo (Gemini 1 e 2). */
    private fun clearHourlyPauseOnly() = synchronized(LOCK) {
        if (state.activeAlertKind == RobotAlertKind.PAUSA_HORA.name) clearLocked()
    }

    private fun clearLocked() {
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui limpar o aviso: ${error.javaClass.simpleName}")
        }
        state.activeAlertKind = null
        state.activeAlertResumeAt = 0L
    }

    /** Tira só o aviso de ativação, ou de teste vencido (quando o aparelho acabou de ser ativado). */
    fun clearActivationAlert() = synchronized(LOCK) {
        if (isActivationKind(state.activeAlertKind)) clearLocked()
    }

    /**
     * O robô voltou (ligado e conectado)? Então o aviso acabou. Pausado ou desconectado: o aviso continua. Exceção: na
     * pausa da hora (que volta sozinha) o aviso de QUEDA ou de PERMISSÃO também acaba quando o ouvinte volta; o aviso
     * quieto da própria pausa e os de outras pausas continuam.
     */
    fun clearIfRunning(settings: MessagingSettings, licensed: Boolean = false) = synchronized(LOCK) {
        // A condição é lida DENTRO da trava do aviso: um aviso de permissão ou de falha postado entre a leitura e o
        // cancelamento não pode ser apagado por uma leitura velha (a tela de Pedidos lê a cada 1,5 s).
        if (settings.operationalEnabled &&
            (!settings.paused || (isDownAlert(state.activeAlertKind) && settings.pausedOnlyForHourlyLimit())) &&
            settings.listenerConnected &&
            (licensed || !isActivationKind(state.activeAlertKind))
        ) {
            clearLocked()
        }
    }

    private fun isDownAlert(kindName: String?): Boolean =
        kindName == RobotAlertKind.DESCONECTADO.name || kindName == RobotAlertKind.PERMISSAO.name

    /**
     * Entrega o sinal que a trava de segurança gravou (ver [MessagingSettings.takeAlertSignal]). Tem de ser chamado
     * FORA de `operationalLock`: postar notificação dentro da trava seguraria todo o robô esperando o sistema.
     */
    fun drain(settings: MessagingSettings) {
        deliverSignal(settings, settings.takeAlertSignal() ?: return)
    }

    /** Entrega um sinal já retirado. Separado de [drain] para o teste reproduzir a janela entre retirar e entregar. */
    internal fun deliverSignal(settings: MessagingSettings, signal: AlertSignal) {
        when (signal) {
            AlertSignal.Clear -> clearHourlyPauseOnly()
            AlertSignal.Failures -> raise(RobotAlertKind.FALHAS) { settings.alertStillApplies(RobotAlertKind.FALHAS) }
            is AlertSignal.HourlyPause ->
                raise(RobotAlertKind.PAUSA_HORA, signal.resumeAt) { settings.alertStillApplies(RobotAlertKind.PAUSA_HORA, signal.resumeAt) }
        }
    }

    private fun deliver(notification: Notification) {
        val send = notifier
        if (send != null) {
            send(NOTIFICATION_ID, notification)
        } else {
            context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun build(
        kind: RobotAlertKind,
        resumeAt: Long?,
        unconfirmedClock: Boolean,
        fuso: ZoneId,
        current: Long,
        channel: String,
    ): Notification {
        val title: String
        val text: String
        when (kind) {
            RobotAlertKind.FALHAS -> { title = TITLE_STOPPED; text = TEXT_FALHAS }
            RobotAlertKind.DESCONECTADO -> { title = TITLE_STOPPED; text = TEXT_DESCONECTADO }
            RobotAlertKind.PERMISSAO -> { title = TITLE_STOPPED; text = TEXT_PERMISSAO }
            RobotAlertKind.ATIVACAO -> { title = TITLE_STOPPED; text = TEXT_ATIVACAO }
            RobotAlertKind.TESTE_VENCIDO -> {
                title = TITLE_STOPPED
                text = if (unconfirmedClock) clockDoubtText(trial = true) else TEXT_TESTE_VENCIDO
            }
            RobotAlertKind.PLANO_VENCIDO -> {
                title = TITLE_STOPPED
                text = if (unconfirmedClock) clockDoubtText(trial = false) else TEXT_PLANO_VENCIDO
            }
            RobotAlertKind.PAUSA_HORA -> {
                title = pauseTitle(resumeAt!!, fuso)
                text = pauseText(resumeAt, fuso)
            }
        }
        val (requestCode, contentIntent) = when (kind) {
            RobotAlertKind.ATIVACAO,
            RobotAlertKind.TESTE_VENCIDO,
            RobotAlertKind.PLANO_VENCIDO,
            -> REQUEST_OPEN_ACTIVATION to MainActivity.openActivationIntent(context)
            RobotAlertKind.DESCONECTADO,
            RobotAlertKind.PERMISSAO,
            -> REQUEST_OPEN_ROBO_GUIA to MainActivity.openRoboGuiaIntent(context)
            RobotAlertKind.FALHAS,
            RobotAlertKind.PAUSA_HORA,
            -> REQUEST_OPEN_APP to Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val open = PendingIntent.getActivity(
            context,
            requestCode,
            contentIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = avisoDoRango(context, channel, NotificationCompat.CATEGORY_STATUS)
            .setSmallIcon(R.drawable.ic_stat_robo)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(channel != CHANNEL_PARADO)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(if (channel == CHANNEL_PARADO) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_LOW)
        if (kind == RobotAlertKind.PAUSA_HORA) builder.setTimeoutAfter((resumeAt!! - current).coerceAtLeast(1L))
        return builder.build()
    }

    /**
     * O arquivo de dados se danificou e o robô foi desligado: avisa mesmo com o app fechado. Não passa por [raise], que só fala
     * com o robô ligado. Nunca lança.
     */
    fun raiseDataDamaged() {
        try {
            if (!canPost(context)) return
            ensureChannels()
            val open = PendingIntent.getActivity(
                context,
                DATA_DAMAGED_ID,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = avisoDoRango(context, CHANNEL_PARADO, NotificationCompat.CATEGORY_STATUS)
                .setSmallIcon(R.drawable.ic_stat_robo)
                .setContentTitle(TITLE_DATA_DAMAGED)
                .setContentText(TEXT_DATA_DAMAGED)
                .setStyle(NotificationCompat.BigTextStyle().bigText(TEXT_DATA_DAMAGED))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            context.getSystemService(NotificationManager::class.java)?.notify(DATA_DAMAGED_ID, notification)
        } catch (error: Exception) {
            Log.w(TAG, "aviso de dados danificados não saiu: ${error.javaClass.simpleName}")
        }
    }

    fun cancelDataDamaged() {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(DATA_DAMAGED_ID) }
    }

    /** Também usado pelo lembrete do teste grátis, que sai pelo mesmo canal que toca. */
    internal fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // Criar um canal que já existe não muda nada: o que a dona ajustou nas configurações do celular vale.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PARADO, CHANNEL_PARADO_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                description = "Avisa quando o robô para de responder no WhatsApp."
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PAUSA, CHANNEL_PAUSA_NAME, NotificationManager.IMPORTANCE_LOW).apply {
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                description = "Mostra, sem som, quando o robô fica em pausa por muitas mensagens."
            },
        )
    }

    companion object {
        private const val TAG = "RobotAlerts"

        /** Os avisos que dizem "falta licença": só a ativação de verdade os desfaz, nunca a volta do ouvinte. */
        internal fun isActivationKind(kindName: String?): Boolean =
            kindName == RobotAlertKind.ATIVACAO.name ||
                kindName == RobotAlertKind.TESTE_VENCIDO.name ||
                kindName == RobotAlertKind.PLANO_VENCIDO.name
        private val LOCK = Any()
        const val CHANNEL_PARADO = "robo_parado"
        const val CHANNEL_PAUSA = "robo_pausa"
        private const val CHANNEL_PARADO_NAME = "Robô parou"
        private const val CHANNEL_PAUSA_NAME = "Pausas do robô"
        const val NOTIFICATION_ID = 7101
        private const val REQUEST_OPEN_APP = 7101
        private const val REQUEST_OPEN_ACTIVATION = 7108
        private const val REQUEST_OPEN_ROBO_GUIA = 7111
        internal const val DATA_DAMAGED_ID = 7115
        const val SOUND_GUARD_MS = 30 * 60_000L

        const val TITLE_STOPPED = "O robô parou de responder no WhatsApp"
        const val TITLE_DATA_DAMAGED = "Os dados do aplicativo se danificaram"
        const val TEXT_DATA_DAMAGED =
            "O robô está desligado e não responde ninguém. Toque aqui para resolver."
        const val TEXT_FALHAS =
            "Algumas respostas não saíram e ele parou por segurança. Toque aqui, confira as conversas e ligue o robô de novo."
        const val TEXT_DESCONECTADO = "O celular desligou o robô. Toque aqui para ligar de novo."
        const val TEXT_PERMISSAO =
            "O celular tirou a permissão de ler as mensagens. Toque aqui e siga o passo a passo para liberar de novo."
        const val TEXT_ATIVACAO =
            "O Rango em Dia não está ativado neste aparelho; o robô parou. Toque para ativar."
        const val TEXT_TESTE_VENCIDO =
            "Seu teste grátis acabou; o atendimento automático parou. Toque aqui para continuar."
        const val TEXT_PLANO_VENCIDO =
            "Seu plano acabou; o atendimento automático parou. Toque aqui para continuar."

        fun pauseTitle(resumeAt: Long, zone: ZoneId): String =
            "Robô em pausa até ${hora(Instant.ofEpochMilli(resumeAt), zone)}"

        fun pauseText(resumeAt: Long, zone: ZoneId): String =
            "Chegaram muitas mensagens de uma vez. Ele volta sozinho às ${hora(Instant.ofEpochMilli(resumeAt), zone)}. " +
                "Até lá, responda no WhatsApp."

        /**
         * O dono desligou este canal nas configurações do celular (importância "nenhuma")? Canal que ainda não existe, ou
         * uma falha ao perguntar ao sistema, contam como NÃO bloqueado: na dúvida, avisa como sempre avisou.
         */
        internal fun isChannelBlocked(context: Context, channelId: String): Boolean = try {
            context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(channelId)?.importance ==
                NotificationManager.IMPORTANCE_NONE
        } catch (_: Exception) {
            false
        }

        /**
         * O canal ainda pode tocar som (`importance >= IMPORTANCE_DEFAULT`)? Canal que ainda não existe, ou uma falha ao
         * perguntar ao sistema, contam como audíveis: na dúvida, mantém a guarda de som como sempre manteve.
         */
        internal fun isChannelAudible(context: Context, channelId: String): Boolean = try {
            context.getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(channelId)
                ?.importance
                ?.let { it >= NotificationManager.IMPORTANCE_DEFAULT }
                ?: true
        } catch (_: Exception) {
            true
        }

        /** Desligado, ou ligado sem som ("Silencioso"): o aviso até aparece, mas ninguém na cozinha fica sabendo. */
        internal fun isChannelMute(context: Context, channelId: String): Boolean = try {
            context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(channelId)
                ?.let { it.importance < NotificationManager.IMPORTANCE_DEFAULT || it.sound == null } ?: false
        } catch (_: Exception) {
            false
        }

        internal fun canPost(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            return try {
                context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: false
            } catch (_: Exception) {
                false
            }
        }

        /**
         * Como estão os avisos no celular: tudo ligado, nada aparece (permissão ou app), ou só canais específicos
         * desligados pela dona, "Robô parou" entre eles: com só ele desligado, o pedido novo toca. Não conta para o robô
         * estar ativo.
         */
        fun alertsState(context: Context): RobotAlertsState {
            val app = context.applicationContext ?: context
            if (!canPost(app)) return RobotAlertsState.StopAlertsOff
            val blocked = ArrayList<String>(4)
            if (isChannelMute(app, CHANNEL_PARADO)) {
                blocked += CHANNEL_PARADO_NAME
            }
            if (isChannelMute(app, StoreRequestAlerts.CHANNEL_ID)) {
                blocked += StoreRequestAlerts.CHANNEL_NAME
            }
            if (isChannelMute(app, BlindWindowNotice.CHANNEL_ID)) {
                blocked += BlindWindowNotice.CHANNEL_NAME
            }
            if (isChannelMute(app, OrderAlerts.CHANNEL_ID)) {
                blocked += OrderAlerts.CHANNEL_NAME
            }
            return if (blocked.isEmpty()) {
                RobotAlertsState.Enabled
            } else {
                RobotAlertsState.ChannelsOff(blocked)
            }
        }

        /**
         * Os avisos vão chegar de verdade? Permissão do Android 13+, notificações do app ligadas e nenhum canal
         * acompanhado bloqueado pela dona (não conta para o robô estar ativo).
         */
        fun areAlertsEnabled(context: Context): Boolean = alertsState(context) == RobotAlertsState.Enabled
    }
}

/**
 * A dona ligou, pausou ou desligou o robô: o aviso de parada acabou de perder o sentido. O setter puro de `paused`
 * NUNCA faz isto, porque as pausas de segurança também passam por ele e não podem apagar o aviso que acabaram de pedir.
 */
internal fun MessagingSettings.setPausedByOwner(context: Context, value: Boolean) {
    setPausedFromOwner(value)
    RobotWatchState(context).disconnectedStrikes = 0
    RobotAlerts(context).clear()
}
