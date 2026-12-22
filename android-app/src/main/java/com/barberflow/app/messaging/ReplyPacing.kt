package com.barberflow.app.messaging

import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * Cadência humana antes de cada envio real do robô.
 *
 * Em produção aguarda uniformemente entre 2,5 s e 6 s antes do envio;
 * em testes usa [None] (0 ms) para evitar sleeps reais.
 */
fun interface ReplyPacing {
    suspend fun beforeSend()

    companion object {
        const val MIN_DELAY_MS: Long = 2_500L
        const val MAX_DELAY_MS: Long = 6_000L

        /** Sem espera (0 ms), usado nos testes para não adicionar atraso real. */
        val None: ReplyPacing = ReplyPacing {}

        /** Sorteia uniformemente um atraso inclusivo entre [MIN_DELAY_MS] e [MAX_DELAY_MS] (2,5 s a 6 s). */
        fun nextDelayMs(random: Random = Random.Default): Long =
            random.nextLong(MIN_DELAY_MS, MAX_DELAY_MS + 1L)

        /** Padrão de produção: espera aleatória uniforme entre 2,5 s e 6 s antes de cada resposta. */
        fun random(
            random: Random = Random.Default,
            sleeper: suspend (Long) -> Unit = { ms -> delay(ms) },
        ): ReplyPacing = ReplyPacing {
            sleeper(nextDelayMs(random))
        }

        /** Instância de produção usando [Random.Default] e `delay`. */
        val Default: ReplyPacing = random()
    }
}
