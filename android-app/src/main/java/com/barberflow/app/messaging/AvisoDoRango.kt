package com.barberflow.app.messaging

import android.app.Notification
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.barberflow.app.R

/**
 * O único lugar que monta aviso, e que decide o grupo e a categoria dele (P49, medido em 24/12 no Android 16).
 *
 * No Android 16 o aviso solto que chega quando já há outro nosso na bandeja sai MUDO, mesmo sendo o pedido novo. Num grupo nosso o
 * som volta. O grupo vai SEM resumo: um resumo nosso sobraria na bandeja depois do último aviso e calaria o próximo. Antes do
 * Android 16 nada muda, nem na aparência.
 *
 * Aviso que pode tocar só nasce aqui; o AvisoNoGrupoTest falha se alguém montar um por fora.
 */
internal const val GRUPO_DOS_AVISOS = "rango.avisos"

internal fun avisoDoRango(context: Context, canal: String, categoria: String): NotificationCompat.Builder =
    NotificationCompat.Builder(context, canal).setCategory(categoria).noGrupoDoRango()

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
