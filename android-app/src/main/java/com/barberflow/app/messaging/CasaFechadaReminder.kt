package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.adega.data.CardapioCodec
import com.barberflow.app.adega.data.DEFAULT_STORE_ZONE
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.cardapio.hora
import com.barberflow.app.cardapio.momento
import com.barberflow.app.ui.shell.MainTab
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Lembrete de casa esquecida fechada ("Até eu abrir"): avisa até 1x por dia de turno e 2x por fechamento quando
 * algum cardápio principal ativo está no horário há >= 10 min. Só marca depois de entregar; nunca lança.
 */
internal class CasaFechadaReminder(
    context: Context,
    private val zone: () -> ZoneId = { DEFAULT_STORE_ZONE },
    private val notifier: ((Int, Notification) -> Unit)? = null,
) {
    private val context: Context = context.applicationContext ?: context
    private fun prefs() = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /** `true` só quando o aviso foi entregue de verdade agora. */
    fun notifyIfDue(casa: RestauranteEntity?, now: Instant): Boolean = synchronized(LOCK) {
        try {
            if (casa == null || casa.fechadaPelaCasa != RestauranteEntity.SEMPRE) {
                // Aberta ou com volta marcada ("reabre sozinha"): zera o ciclo e tira eventual aviso da bandeja.
                resetLocked(deleteFile = false)
                return@synchronized false
            }
            val prefs = prefs()
            val avisos = prefs.getInt(KEY_AVISOS, 0)
            if (avisos >= MAX_AVISOS) return@synchronized false
            val (cardapio, turnos) = CardapioCodec.decode(casa.cardapioJson) ?: return@synchronized false
            val nowMs = now.toEpochMilli()
            val anotada = prefs.getLong(KEY_VISTA_FECHADA_EM, SEM_MARCA)
            // Primeira rodada vendo fechada assim (ou relógio que voltou): quem fechou no meio do turno não leva aviso nele.
            val vistaFechadaMs = if (anotada == SEM_MARCA || anotada > nowMs) {
                prefs.edit().putLong(KEY_VISTA_FECHADA_EM, nowMs).commit(); nowMs
            } else anotada
            val fuso = zone()
            // Reusa o cálculo de turnos do cardapio-core ignorando só o fechamento na mão (mantém pausa e cardápios).
            val vistaFechada = Instant.ofEpochMilli(vistaFechadaMs)
            val janela = momento(cardapio.cardapios, turnos, casa.casaAgora().copy(fechada = null), now, fuso)
                .valendo
                .firstOrNull { it.aceitaDe.isAfter(vistaFechada) && !now.isBefore(it.aceitaDe.plus(ATRASO_MINIMO)) }
                ?: return@synchronized false
            val diaDoTurno = janela.dia.toString()
            if (prefs.getString(KEY_ULTIMO_DIA, null) == diaDoTurno) return@synchronized false
            if (!RobotAlerts.canPost(context)) return@synchronized false
            RobotAlerts(context).ensureChannels()
            if (RobotAlerts.isChannelBlocked(context, RobotAlerts.CHANNEL_PARADO)) return@synchronized false
            // Calado porque um pedido toca: não gasta a vez, a próxima rodada tenta de novo.
            if (!deliver(build(janela.aceitaDe, fuso, Duration.between(now, janela.aceitaAte)))) return@synchronized false
            // Só grava depois de entregar: sem permissão, canal desligado ou erro do sistema não gastam o aviso.
            prefs.edit().putInt(KEY_AVISOS, avisos + 1).putString(KEY_ULTIMO_DIA, diaDoTurno).commit()
            true
        } catch (error: Exception) {
            Log.w(TAG, "lembrete de casa fechada não saiu: ${error.javaClass.simpleName}")
            false
        }
    }

    /** Tira o aviso da bandeja e zera a conta do fechamento; com [deleteFile] apaga o arquivo de preferências. Nunca lança. */
    fun cancel(deleteFile: Boolean = false) = synchronized(LOCK) {
        try { resetLocked(deleteFile) } catch (error: Exception) {
            Log.w(TAG, "não consegui limpar o lembrete de casa fechada: ${error.javaClass.simpleName}")
        }
    }

    private fun resetLocked(deleteFile: Boolean) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        val prefs = prefs()
        if (prefs.all.isNotEmpty()) prefs.edit().clear().commit()
        if (deleteFile) context.deleteSharedPreferences(PREFS_FILE)
    }

    private fun deliver(notification: Notification): Boolean {
        val send = notifier
        if (send != null) {
            send(NOTIFICATION_ID, notification)
            return true
        }
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: throw IllegalStateException("sem NotificationManager")
        return postarDoRango(context, manager, null, NOTIFICATION_ID, notification)
    }

    private fun build(comecouEm: Instant, fuso: ZoneId, resta: Duration): Notification {
        val body = text(comecouEm, fuso)
        val open = PendingIntent.getActivity(
            context, REQUEST_OPEN_PEDIDOS, MainActivity.openTabIntent(context, MainTab.PEDIDOS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Sem setOnlyAlertOnce: no 2º dia precisa tocar de novo mesmo com o aviso do 1º dia ainda na bandeja.
        return avisoDoRango(context, RobotAlerts.CHANNEL_PARADO, NotificationCompat.CATEGORY_STATUS)
            .setSmallIcon(R.drawable.ic_stat_robo)
            .setContentTitle(TITLE).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Acabou o turno, "o horário de hoje começou" deixa de ser verdade: o aviso sai sozinho.
            .setTimeoutAfter(resta.toMillis().coerceAtLeast(1L))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
    }

    companion object {
        private const val TAG = "CasaFechadaReminder"
        private val LOCK = Any()
        private const val SEM_MARCA = Long.MIN_VALUE
        /** Livre: 7101..7115 e 7120..7123 já estão em uso por outros avisos e alarmes do robô. */
        const val NOTIFICATION_ID = 7124
        private const val REQUEST_OPEN_PEDIDOS = 7124
        internal const val PREFS_FILE = "casa_fechada_reminder"
        private const val KEY_VISTA_FECHADA_EM = "vista_fechada_em"
        private const val KEY_AVISOS = "avisos"
        private const val KEY_ULTIMO_DIA = "ultimo_dia"
        const val MAX_AVISOS = 2
        val ATRASO_MINIMO: Duration = Duration.ofMinutes(10)
        const val TITLE = "A casa está fechada"

        fun text(comecouEm: Instant, fuso: ZoneId): String =
            "O horário de hoje começou às ${hora(comecouEm, fuso)} e o robô não está recebendo pedidos. Toque para abrir a casa."

        /** Apagar tudo ou restaurar cópia: tira o aviso e remove o arquivo de preferências. Nunca lança. */
        fun clear(context: Context) = CasaFechadaReminder(context).cancel(deleteFile = true)
    }
}
