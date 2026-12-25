package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager

/** A bandeja do Robolectric não diz se houve som. O aparelho disse (24/12): só tirar e pôr toca; postar por cima, não. */
@Implements(NotificationManager::class)
class BandejaQueAnota : ShadowNotificationManager() {
    @Implementation
    public override fun notify(tag: String?, id: Int, notification: Notification) {
        val tocaSemParar = notification.flags and Notification.FLAG_INSISTENT != 0
        val calado = NotificationCompat.getGroupAlertBehavior(notification) == NotificationCompat.GROUP_ALERT_SUMMARY
        synchronized(anotado) { anotado += (if (calado) "cala " else if (tocaSemParar) "toca " else "avisa ") + tag }
        super.notify(tag, id, notification)
        aoPostar(tag)
    }

    @Implementation
    public override fun cancel(tag: String?, id: Int) {
        synchronized(anotado) { anotado += "tira $tag" }
        super.cancel(tag, id)
    }

    companion object {
        val anotado = mutableListOf<String>()
        /** O que acontece no instante em que o aviso entra na bandeja. */
        @Volatile var aoPostar: (String?) -> Unit = {}
        fun desdeAUltima(): List<String> = synchronized(anotado) { anotado.toList().also { anotado.clear() } }
    }
}
