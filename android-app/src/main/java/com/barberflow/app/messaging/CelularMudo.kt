package com.barberflow.app.messaging

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager

/**
 * Se um toque do pedido neste [canal] sairia agora sem ninguém ouvir: "não perturbe" (a não ser que a dona tenha deixado o canal passar),
 * silencioso, volume das notificações no zero ou alguém falando numa ligação, quando o Android troca o toque por um bipe. Vibrar conta
 * como tocado. Erro ao ler conta como celular com som: pior é nunca tocar.
 */
internal fun celularMudo(context: Context, canal: String): Boolean = try {
    naoPerturbeCala(context, canal) || somDesligado(context)
} catch (_: RuntimeException) {
    false
}

private fun naoPerturbeCala(context: Context, canal: String): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    return when (manager.currentInterruptionFilter) {
        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> manager.getNotificationChannel(canal)?.canBypassDnd() != true
        NotificationManager.INTERRUPTION_FILTER_ALARMS, NotificationManager.INTERRUPTION_FILTER_NONE -> true
        else -> false
    }
}

private fun somDesligado(context: Context): Boolean {
    val som = context.getSystemService(AudioManager::class.java) ?: return false
    if (som.mode == AudioManager.MODE_IN_CALL || som.mode == AudioManager.MODE_IN_COMMUNICATION) return true
    return when (som.ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> true
        AudioManager.RINGER_MODE_VIBRATE -> false
        else -> som.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0
    }
}
