package com.barberflow.app.messaging

import android.os.SystemClock

/**
 * Os toques de pedido que ainda podem ser cortados pelo som de outro aplicativo, e quantas vezes alguém já calou. Só na memória: se o app
 * morrer, o aviso continua na bandeja e o lembrete vem.
 */
internal class ToquesDePedido(private val hora: () -> Long = System::currentTimeMillis) {
    /** Etiqueta do aviso -> quando ele começou a tocar, no relógio que não volta. Do mais antigo para o mais novo. */
    private val inicios = LinkedHashMap<String, Long>()
    /** Hora do celular em que um aviso de pedido tocou por último: é nela que o Android diz quando o aviso de outro aplicativo fez som. */
    private var ultimoSom = 0L

    /** Muda toda vez que alguém encosta. Quem ia religar compara com a que tinha guardado: se mudou, desiste. */
    @Volatile var geracao = 0L
        private set

    @Volatile var tocando = false
        private set

    /** De quem é o som que está saindo, ou o último que saiu e ninguém calou: no Android cada toque corta o de antes. */
    @Volatile var soando: String? = null
        private set

    @Synchronized
    fun comecou(etiqueta: String) {
        val agora = SystemClock.elapsedRealtime()
        inicios.values.removeAll { agora - it > 2 * JANELA_MS }
        inicios.remove(etiqueta)
        inicios[etiqueta] = agora
        ultimoSom = hora()
        soando = etiqueta
        tocando = true
    }

    /** Tocou de novo pelo mesmo motivo: os 2 minutos continuam contando do começo, senão nunca acabariam. */
    @Synchronized
    fun religou(etiqueta: String) {
        ultimoSom = hora()
        soando = etiqueta
    }

    @Synchronized
    fun acabou(etiqueta: String) {
        inicios.remove(etiqueta)
        tocando = inicios.isNotEmpty()
    }

    @Synchronized
    fun calou() {
        inicios.clear()
        soando = null
        tocando = false
        geracao++
    }

    @Synchronized
    fun tem(etiqueta: String): Boolean = etiqueta in inicios

    /** Um pedido tocou depois deste som: quem está tocando é ele. */
    @Synchronized
    fun tocouDepoisDe(somMs: Long): Boolean = ultimoSom >= somMs

    /** Os toques com menos de 2 minutos que o som de [somMs] cortou, do mais novo para o mais antigo. [em] é a mesma hora no relógio que não volta. */
    @Synchronized
    fun cortadosPor(somMs: Long, em: Long): List<String> =
        if (tocouDepoisDe(somMs)) emptyList() else inicios.filterValues { em - it <= JANELA_MS }.keys.reversed()

    companion object {
        const val JANELA_MS = 2 * 60_000L
    }
}
