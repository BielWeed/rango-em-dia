package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val STANDARD_MINUTES = listOf(0, 15, 30, 45)
private val TILE_SHAPE = RoundedCornerShape(20.dp)
private val HOUR_CELL_SHAPE = RoundedCornerShape(12.dp)
private val MINUTE_CONTAINER_SHAPE = RoundedCornerShape(14.dp)
private val MINUTE_SEGMENT_SHAPE = RoundedCornerShape(10.dp)
private const val EMPTY_CLOCK_TEXT = "--:--"
private const val EMPTY_TILE_HINT = "toque para escolher"

internal fun formatClockMinute(minute: Int): String {
    val clamped = minute.coerceIn(0, 1439)
    val hour = (clamped / 60).toString().padStart(2, '0')
    val mins = (clamped % 60).toString().padStart(2, '0')
    return "$hour:$mins"
}

@Composable
internal fun ClockTilePair(
    firstLabel: String,
    firstMinute: Int?,
    secondLabel: String,
    secondMinute: Int?,
    secondHint: String?,
    activeIndex: Int,
    enabled: Boolean,
    onSelectTile: (Int) -> Unit,
) {
    val primeiro: @Composable (Modifier) -> Unit = { tamanho ->
        ClockTile(
            label = firstLabel,
            minute = firstMinute,
            hint = if (firstMinute == null) EMPTY_TILE_HINT else null,
            hintHighlighted = false,
            selected = activeIndex == 0,
            enabled = enabled,
            onClick = { onSelectTile(0) },
            modifier = tamanho,
        )
    }
    val segundo: @Composable (Modifier) -> Unit = { tamanho ->
        ClockTile(
            label = secondLabel,
            minute = secondMinute,
            hint = if (secondMinute == null) EMPTY_TILE_HINT else secondHint,
            hintHighlighted = secondMinute != null && !secondHint.isNullOrBlank(),
            selected = activeIndex == 1,
            enabled = enabled,
            onClick = { onSelectTile(1) },
            modifier = tamanho,
        )
    }
    // Lado a lado, com a letra do celular no máximo, os minutos ficavam cortados.
    if (letraGrande()) {
        Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            primeiro(Modifier.fillMaxWidth())
            segundo(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            primeiro(Modifier.weight(1f).fillMaxHeight())
            segundo(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun letraGrande(): Boolean = LocalDensity.current.fontScale > 1.5f

@Composable
private fun ClockTile(
    label: String,
    minute: Int?,
    hint: String?,
    hintHighlighted: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = selected && enabled
    val backgroundColor = when {
        active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
        enabled -> MaterialTheme.colorScheme.surface
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val border = if (active) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    val labelColor = when {
        active -> MaterialTheme.colorScheme.primary
        enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    }
    val timeColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        minute == null -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    val hintColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        hintHighlighted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = TILE_SHAPE,
        color = backgroundColor,
        border = border,
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(TILE_SHAPE)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.Tab,
                onClick = onClick,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                ),
                color = labelColor,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = minute?.let(::formatClockMinute) ?: EMPTY_CLOCK_TEXT,
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = timeColor,
                maxLines = 1,
                softWrap = false,
            )
            if (!hint.isNullOrBlank()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = if (hintHighlighted) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = hintColor,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
internal fun ClockPicker(
    title: String,
    selectedMinute: Int?,
    enabled: Boolean,
    onChange: (Int) -> Unit,
) {
    val horasPorLinha = if (letraGrande()) 4 else 6
    val clampedMinute = selectedMinute?.coerceIn(0, 1439)
    val selectedHour = clampedMinute?.div(60)
    val currentMinute = clampedMinute?.rem(60)
    // Minutos ficam desabilitados até uma hora ser escolhida: evita estado invisível enquanto o cartão mostra "--:--".
    val minutesEnabled = enabled && selectedHour != null
    val minuteOptions = if (currentMinute != null && currentMinute !in STANDARD_MINUTES) {
        (STANDARD_MINUTES + currentMinute).sorted()
    } else {
        STANDARD_MINUTES
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (row in 0 until 24 / horasPorLinha) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (col in 0 until horasPorLinha) {
                            val hour = row * horasPorLinha + col
                            val selected = selectedHour == hour
                            val hourDescription = if (hour == 1) "1 hora" else "$hour horas"
                            val cellColor = when {
                                selected && enabled -> MaterialTheme.colorScheme.primary
                                selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                enabled -> MaterialTheme.colorScheme.surface
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            }
                            val cellTextColor = when {
                                selected -> Color.White
                                enabled -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            }
                            Surface(
                                shape = HOUR_CELL_SHAPE,
                                color = cellColor,
                                border = if (selected) {
                                    null
                                } else {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .clip(HOUR_CELL_SHAPE)
                                    .semantics { contentDescription = hourDescription }
                                    .selectable(
                                        selected = selected,
                                        enabled = enabled,
                                        role = Role.RadioButton,
                                        onClick = { onChange(hour * 60 + (currentMinute ?: 0)) },
                                    ),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = hour.toString().padStart(2, '0'),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = cellTextColor,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Minutos",
                style = MaterialTheme.typography.labelLarge,
                color = if (minutesEnabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                },
            )

            Surface(
                shape = MINUTE_CONTAINER_SHAPE,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp)
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val porLinha = if (letraGrande()) 3 else minuteOptions.size
                    minuteOptions.chunked(porLinha).forEach { linha -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { linha.forEach { minute ->
                        val selected = currentMinute == minute
                        val minuteDescription = if (minute == 1) "1 minuto" else "$minute minutos"
                        val segmentColor = when {
                            selected && minutesEnabled -> MaterialTheme.colorScheme.surface
                            selected -> MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                            else -> Color.Transparent
                        }
                        val segmentTextColor = when {
                            selected && minutesEnabled -> MaterialTheme.colorScheme.onSurface
                            selected -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            minutesEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        }
                        Surface(
                            shape = MINUTE_SEGMENT_SHAPE,
                            color = segmentColor,
                            shadowElevation = if (selected && minutesEnabled) 1.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .clip(MINUTE_SEGMENT_SHAPE)
                                .semantics { contentDescription = minuteDescription }
                                .selectable(
                                    selected = selected,
                                    enabled = minutesEnabled,
                                    role = Role.RadioButton,
                                    onClick = {
                                        if (selectedHour != null) {
                                            onChange(selectedHour * 60 + minute)
                                        }
                                    },
                                ),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = ":${minute.toString().padStart(2, '0')}",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = segmentTextColor,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                        repeat(porLinha - linha.size) { Spacer(Modifier.weight(1f)) }
                    } }
                }
            }
        }
    }
}
