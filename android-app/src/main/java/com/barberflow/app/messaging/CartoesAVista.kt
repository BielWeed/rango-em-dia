package com.barberflow.app.messaging

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Há quanto tempo cada cartão de pedido novo está à vista na tela Pedidos. Encostar no celular só conta como ver o que já estava ali havia
 * [TEMPO_DE_LER_MS]: a aba aberta sozinha no balcão não viu nada. E o encosto que calou um toque só calou: não prova que alguém leu.
 */
internal class CartoesAVista {
    private val desde = HashMap<String, Long>()

    /** Só estes estão à vista agora. O que saiu da vista e voltou conta de novo. */
    fun estao(ids: Set<String>, agora: Long = SystemClock.elapsedRealtime()) {
        desde.keys.retainAll(ids)
        for (id in ids) desde.getOrPut(id) { agora }
    }

    fun lidos(agora: Long = SystemClock.elapsedRealtime()): Set<String> = desde.filterValues { agora - it >= TEMPO_DE_LER_MS }.keys

    private fun recomeca(agora: Long = SystemClock.elapsedRealtime()) = desde.entries.forEach { it.setValue(agora) }

    companion object {
        const val TEMPO_DE_LER_MS = 3_000L
        /** Quem tocou no lembrete e não chegou à tela Pedidos neste tempo não está olhando. */
        const val ABRIR_MS = 15_000L

        /** A tela Pedidos que está na frente, se estiver. Tudo aqui roda na linha da tela. */
        var naFrente: CartoesAVista? = null

        /** Quando tocaram no lembrete, enquanto a tela ainda não disse o que mostrou por causa dele. */
        val lembreteTocadoEm = MutableStateFlow<Long?>(null)

        /** Encostaram em qualquer ponto do app, a barra de baixo incluída, sem nada tocando. Folha e diálogo não chegam aqui: são outra janela. */
        fun encostou(context: Context) {
            naFrente?.lidos()?.forEach { PedidoVisto.ver(context, it) }
        }

        /** O encosto parou um toque: ninguém viu nada, os 3 segundos recomeçam, e o toque no lembrete que ainda esperava deixa de valer. */
        fun encostouParaCalar() {
            naFrente?.recomeca()
            lembreteTocadoEm.value = null
        }

        /** Tocar no lembrete já é encostar: o que ficar à vista depois de abrir conta sem outro toque. Aceita qualquer intenção. */
        fun tocouNoLembrete(intent: Intent?) {
            val endereco = intent?.data?.takeIf { it.scheme == "rangoemdia" && it.authority == "pedido" } ?: return
            // Reaberto pela lista de aplicativos recentes, o Android repete a intenção de antes: ninguém tocou no lembrete agora.
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
            if (endereco.lastPathSegment == PedidoEsperando.TAG_AVISO) lembreteTocadoEm.value = SystemClock.elapsedRealtime()
        }
    }
}
