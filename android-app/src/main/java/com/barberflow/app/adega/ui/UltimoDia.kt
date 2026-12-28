package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.barberflow.app.adega.domain.DiaDeVenda
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.taxasDeEntrega
import com.barberflow.app.clientesconversas.formatDiaMesCurto
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.ui.topoLivreDaFolha
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** O último dia em que a casa vendeu, antes de hoje: a linha no fim da aba Pedidos e o cabeçalho da folha que ela abre. */
internal data class UltimoDiaModel(
    val titulo: String,
    val resumo: String,
    val dia: String,
    val porPagamento: String,
    val taxas: String?,
    val periodo: String,
    val cancelados: String?,
)

internal fun ultimoDiaModel(venda: DiaDeVenda, nowEpochMs: Long, zone: ZoneId): UltimoDiaModel {
    val caixa = cashierCardModel(venda.resumo)
    // "Ontem" só o do calendário: às 2h de quarta o dia da casa ainda é terça, e o anterior é segunda.
    val ontem = Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate().minusDays(1)
    val semana = diaDaSemana(venda.dia)
    return UltimoDiaModel(
        titulo = if (venda.dia == ontem) "Ontem, $semana ${venda.dia.dayOfMonth}" else "${semana.replaceFirstChar { it.uppercase() }}, ${formatDiaMesCurto(venda.dia)}",
        resumo = (if (caixa.orderCount == 1) "1 pedido" else "${caixa.orderCount} pedidos") + " · ${caixa.totalText}",
        dia = formatTodayDateHeader(venda.dia).lowercase().replaceFirstChar { it.uppercase() },
        porPagamento = caixa.breakdown,
        taxas = textoDasTaxas(taxasDeEntrega(venda.pedidos, venda.dia, zone)),
        periodo = "Das 6h de $semana às 6h de ${diaDaSemana(venda.dia.plusDays(1))}.",
        cancelados = when (val quantos = venda.resumo.cancelledCount) {
            0 -> null
            1 -> "1 cancelado não entra na conta."
            else -> "$quantos cancelados não entram na conta."
        },
    )
}

private fun diaDaSemana(dia: LocalDate): String = formatTodayDateHeader(dia).substringBefore(",").lowercase()

@Composable
internal fun LinhaDoUltimoDia(model: UltimoDiaModel, onVer: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onVer)
                .heightIn(min = 56.dp)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(model.titulo, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                Text(model.resumo, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Ver", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolhaDoUltimoDia(model: UltimoDiaModel, pedidos: List<Order>, onFechar: () -> Unit, cartao: @Composable (Order) -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onFechar,
        modifier = Modifier.topoLivreDaFolha(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant) },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                // A folha é outra janela: encostar nela também cala o toque do pedido que acabou de chegar.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) OrderAlerts(context).calar() } }
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "dia") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(model.dia, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.semantics { heading() })
                    Text(model.resumo, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    Text(model.porPagamento, style = MaterialTheme.typography.bodyMedium)
                    model.taxas?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Text(model.periodo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    model.cancelados?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            items(items = pedidos, key = { it.id }) { cartao(it) }
            item(key = "fechar") {
                OutlinedButton(
                    onClick = onFechar,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Fechar", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface) }
            }
        }
    }
}
