package com.barberflow.app.adega.ui

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.barberflow.app.messaging.CartoesAVista
import com.barberflow.app.ui.LocalPeCoberto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.ceil

/** Onde um cartão está na lista e a altura dele, nas medidas da própria lista. */
internal class CartaoNaLista(val id: String, val topo: Int, val altura: Int)

/**
 * Dos cartões na tela, os que mostram o título inteiro: o número do pedido e o nome. Só uma ponta à vista não é ver. [tituloDe] e [tituloAte]
 * contam do topo do cartão.
 */
internal fun comTituloAVista(cartoes: List<CartaoNaLista>, inicio: Int, fim: Int, tituloDe: Int, tituloAte: Int): Set<String> =
    cartoes.filter { it.topo + tituloDe >= inicio }.filter { it.topo + minOf(tituloAte, it.altura) <= fim }.mapTo(HashSet()) { it.id }

/**
 * Do topo do NewOrderCard ao fim do nome do cliente, com a letra que a casa escolheu. Cópia das alturas de lá: a margem, a linha do número
 * (que abaixo de [ESCALA_EMPILHAR_PEDIDO_NOVO] cresce com a etiqueta de cliente novo; a partir daí ela desce para as etiquetas de baixo), o
 * espaço e o nome. O Compose estica a linha na proporção da letra dela, e o Android 14 aumenta menos a letra que já é grande: por isso a altura
 * sai da letra.
 */
internal fun Density.fimDoTitulo(): Int {
    fun linha(letra: Int, altura: Int) = ceil(letra.sp.toPx() * altura / letra).toInt()
    val topo = if (fontScale >= ESCALA_EMPILHAR_PEDIDO_NOVO) linha(13, 18) else maxOf(linha(13, 18), 8.dp.roundToPx() + linha(11, 16))
    return 24.dp.roundToPx() + topo + linha(16, 22)
}

/**
 * Conta há quanto tempo cada pedido de [novos] está à vista em [lista], para o próximo encosto dizer quais foram vistos. Com a tela apagada,
 * outro aplicativo, folha, diálogo ou cortina por cima, a conta recomeça. O que está atrás do aviso do próprio app não está à vista.
 */
@Composable
internal fun ContarCartoesAVista(lista: LazyListState, novos: Set<String>) {
    val context = LocalContext.current
    val dono = LocalLifecycleOwner.current
    val comFoco = LocalWindowInfo.current.isWindowFocused
    val peCoberto = LocalPeCoberto.current
    val novosAgora by rememberUpdatedState(novos)
    val medida = LocalDensity.current
    val tituloDe = with(medida) { 16.dp.roundToPx() }
    val tituloAte = medida.fimDoTitulo()
    val tela = remember { CartoesAVista() }
    LaunchedEffect(lista, dono, comFoco, tituloAte) {
        if (!comFoco) return@LaunchedEffect
        dono.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            CartoesAVista.naFrente = tela
            try {
                // Na linha principal, e não na do Compose: é dela o relógio que espera sem depender de outra linha.
                launch(Dispatchers.Main) {
                    CartoesAVista.lembreteTocadoEm.collectLatest { em ->
                        if (em == null) return@collectLatest
                        delay((em + CartoesAVista.TEMPO_DE_LER_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                        // Num celular lento os cartões demoram a aparecer.
                        while (tela.lidos().isEmpty()) {
                            if (SystemClock.elapsedRealtime() - em > CartoesAVista.ABRIR_MS) break
                            delay(200)
                        }
                        if (SystemClock.elapsedRealtime() - em <= CartoesAVista.ABRIR_MS + 1_000L) CartoesAVista.encostou(context)
                        CartoesAVista.lembreteTocadoEm.value = null
                    }
                }
                snapshotFlow {
                    val naTela = lista.layoutInfo
                    val cartoes = naTela.visibleItemsInfo.filter { it.key in novosAgora }.map { CartaoNaLista(it.key as String, it.offset, it.size) }
                    comTituloAVista(cartoes, naTela.viewportStartOffset, naTela.viewportEndOffset - peCoberto.intValue, tituloDe, tituloAte)
                }.collect { tela.estao(it) }
            } finally {
                tela.estao(emptySet())
                if (CartoesAVista.naFrente === tela) CartoesAVista.naFrente = null
            }
        }
    }
}
