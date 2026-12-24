package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.barberflow.app.R

/**
 * O único lugar que monta e posta aviso: decide o grupo, a categoria e o som (P49, medido em 24/12 no Android 16).
 *
 * No Android 16 o aviso solto que chega quando já há outro nosso na bandeja sai MUDO, mesmo sendo o pedido novo. Num grupo nosso o
 * som volta. O grupo vai SEM resumo: um resumo nosso sobraria na bandeja depois do último aviso e calaria o próximo. Antes do
 * Android 16 nada muda, nem na aparência.
 *
 * O Android tem um tocador só: o aviso de um toque corta o pedido que está tocando sem parar, e ele fica mudo até o lembrete. Enquanto
 * um pedido toca, os outros saem calados e visíveis ([postarDoRango]).
 *
 * Aviso só nasce e só é postado aqui; o AvisoNoGrupoTest falha se alguém montar ou postar um por fora.
 */
internal const val GRUPO_DOS_AVISOS = "rango.avisos"
/** Pedido que saiu tocando sem parar. */
internal const val MARCA_TOCANDO = "rango.tocando"
/** Aviso que perdeu o som porque um pedido estava tocando. */
private const val MARCA_CALADO = "rango.calado_pelo_pedido"

/**
 * Com [esperaACasa] (pedido novo e lembrete) o aviso sai como alarme no Android 15+: sem isso, o 2º aviso do app em menos de um
 * minuto toca baixo (o "descanso de notificações"). Ninguém mais vira alarme.
 */
internal fun avisoDoRango(context: Context, canal: String, categoria: String, esperaACasa: Boolean = false): NotificationCompat.Builder =
    NotificationCompat.Builder(context, canal)
        .setCategory(if (esperaACasa && podeSerAlarme(context)) NotificationCompat.CATEGORY_ALARM else categoria)
        .noGrupoDoRango()

/**
 * Alarme também fura o "não perturbe" que deixa passar alarmes: só com ele desligado, lido na hora de postar. Estado desconhecido ou
 * erro ao ler conta como ligado, e nada aqui pode derrubar o aviso do pedido.
 */
private fun podeSerAlarme(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 35 && naoPerturbeDesligado(context.getSystemService(NotificationManager::class.java))

private fun naoPerturbeDesligado(manager: NotificationManager?): Boolean = try {
    manager?.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
} catch (_: RuntimeException) {
    false
}

/**
 * Posta o aviso. Devolve `false` quando ele perdeu o som porque um pedido está tocando: quem chama não gasta limite de toque nem a vez.
 * [saindo] são as tags que o app acabou de tirar ou calar: o Android demora a tirá-las da lista, e elas não contam.
 */
internal fun postarDoRango(
    context: Context, manager: NotificationManager, tag: String?, id: Int, aviso: Notification, saindo: Set<String> = emptySet(),
): Boolean {
    // Pedido novo e lembrete, os que insistem, nunca são calados por outro.
    val pedido = aviso.flags and Notification.FLAG_INSISTENT != 0
    val bandeja = lerBandeja(manager).filterNot { it.tag in saindo }
    val antes = bandeja.firstOrNull { it.id == id && it.tag == tag }?.notification
    if (!pedido && bandeja.any { estaTocando(it.notification) }) {
        val perdeOSom = tocaria(manager, aviso, antes)
        val mudo = copiaCalada(context, aviso)
        if (perdeOSom) mudo.extras.putBoolean(MARCA_CALADO, true)
        manager.notify(tag, id, mudo)
        return !perdeOSom
    }
    // Trocar no lugar um aviso de "avisa uma vez só" não toca: o que o pedido calou sai antes.
    if (antes?.extras?.getBoolean(MARCA_CALADO) == true) manager.cancel(tag, id)
    // "Tocando" é insistir E ter saído com som. Sem certeza disso não cala ninguém: o erro possível é um som a mais.
    if (pedido && naoPerturbeDesligado(manager) && importanciaDoCanal(manager, aviso)?.let { it >= NotificationManager.IMPORTANCE_DEFAULT } == true) {
        aviso.extras.putBoolean(MARCA_TOCANDO, true)
    }
    manager.notify(tag, id, aviso)
    return true
}

/** O pedido calou o aviso [id] e já não há pedido tocando: quem só avisa uma vez pode avisar de novo. */
internal fun caladoQueJaPodeTocar(manager: NotificationManager?, id: Int): Boolean {
    val bandeja = lerBandeja(manager ?: return false)
    return bandeja.none { estaTocando(it.notification) } && bandeja.any { it.id == id && it.notification.extras.getBoolean(MARCA_CALADO) }
}

/**
 * Tira o toque de um aviso da bandeja e o deixa lá. Só tirar corta o som que já está tocando: trocar por um mudo no lugar deixa tocar.
 * Ele volta em seguida, sem som, sem insistir e sem contar como tocando.
 */
internal fun calarNaBandeja(context: Context, manager: NotificationManager, tag: String?, id: Int, tocando: Notification) {
    manager.cancel(tag, id)
    val mudo = copiaCalada(context, tocando)
    mudo.flags = mudo.flags and Notification.FLAG_INSISTENT.inv()
    mudo.extras.remove(MARCA_TOCANDO)
    manager.notify(tag, id, mudo)
}

private fun estaTocando(aviso: Notification): Boolean =
    aviso.flags and Notification.FLAG_INSISTENT != 0 && aviso.extras.getBoolean(MARCA_TOCANDO)

/** Não deu para ler a bandeja: vale como vazia, e o aviso sai com som. */
private fun lerBandeja(manager: NotificationManager): List<StatusBarNotification> = try {
    manager.activeNotifications.toList()
} catch (_: RuntimeException) {
    emptyList()
}

private fun importanciaDoCanal(manager: NotificationManager, aviso: Notification): Int? = try {
    manager.getNotificationChannel(aviso.channelId)?.importance
} catch (_: RuntimeException) {
    null
}

/** Este aviso faria som: canal que toca, não nasceu calado, e não é a troca que o "avisa uma vez só" já deixaria muda. */
private fun tocaria(manager: NotificationManager, aviso: Notification, antes: Notification?): Boolean =
    (importanciaDoCanal(manager, aviso) ?: NotificationManager.IMPORTANCE_DEFAULT) >= NotificationManager.IMPORTANCE_DEFAULT &&
        aviso.groupAlertBehavior != Notification.GROUP_ALERT_SUMMARY &&
        !(aviso.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 && antes != null && !antes.extras.getBoolean(MARCA_CALADO))

/** A versão da tela bloqueada: não é postada sozinha, então não leva grupo. */
internal fun versaoDaTelaBloqueada(context: Context, canal: String, titulo: CharSequence): Notification =
    NotificationCompat.Builder(context, canal).setSmallIcon(R.drawable.ic_stat_robo).setContentTitle(titulo).build()

/** A cópia muda de um aviso que já está na bandeja. Entra no grupo mesmo o que foi postado antes de o app agrupar. */
internal fun copiaCalada(context: Context, aviso: Notification): Notification =
    NotificationCompat.Builder(context, aviso).noGrupoDoRango().setSilent(true).build()

/**
 * Quem toca é o filho, declarado para não depender do padrão. No aviso calado o `setSilent(true)` do androidx passa por cima e põe
 * "só o resumo toca"; como não há resumo, ele segue mudo.
 */
private fun NotificationCompat.Builder.noGrupoDoRango(): NotificationCompat.Builder = apply {
    if (Build.VERSION.SDK_INT >= 36) setGroup(GRUPO_DOS_AVISOS).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
}
