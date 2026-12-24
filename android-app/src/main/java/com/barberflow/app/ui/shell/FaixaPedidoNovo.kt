package com.barberflow.app.ui.shell

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.ui.toqueRepetido
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.theme.BarberColors

/**
 * Conta os pedidos ainda em NEW que chegaram depois da última vez que a aba Pedidos esteve na tela.
 * Igual ou anterior à última vista não entra: a casa que nunca usa "Aceitar" não pode ficar com a faixa acesa para sempre.
 */
internal fun contarPedidosNovosApos(
    pedidos: List<OrderEntity>,
    ultimaVistaEm: Long,
): Int = pedidos.count { it.status == OrderStatus.NEW.name && it.createdAt > ultimaVistaEm }

/** Texto da faixa fora da aba Pedidos, sem nome de cliente, ou `null` quando nada novo chegou. */
internal fun textoFaixaPedidoNovo(quantidade: Int): String? = when {
    quantidade <= 0 -> null
    quantidade == 1 -> "Chegou pedido novo"
    else -> "Chegaram $quantidade pedidos novos"
}

/**
 * Faixa de atenção no rodapé, logo acima da barra das abas, quando chega pedido novo fora de Pedidos.
 * Ignora toques nos primeiros 800 ms depois de aparecer para o dedo que já descia não trocar de aba sem querer.
 */
@Composable
internal fun FaixaPedidoNovo(
    quantidade: Int,
    onVer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val texto = textoFaixaPedidoNovo(quantidade) ?: return
    val apareceuEm = remember { SystemClock.elapsedRealtime() }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BarberColors.WaitingCard,
        border = BorderStroke(1.5.dp, BarberColors.WaitingBorder),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        AoLadoOuEmbaixo(
            principal = {
                Text(
                    text = texto,
                    style = MaterialTheme.typography.labelLarge,
                    color = BarberColors.WaitingTitle,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            },
            lateral = {
                TextButton(
                    onClick = {
                        // A faixa surge perto do polegar: ignora o toque acidental nos primeiros 800 ms.
                        if (!toqueRepetido(SystemClock.elapsedRealtime(), apareceuEm)) onVer()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = BarberColors.WaitingTitle),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 48.dp),
                ) {
                    Text(
                        text = "Ver",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
            },
            vaoEmbaixo = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        )
    }
}
