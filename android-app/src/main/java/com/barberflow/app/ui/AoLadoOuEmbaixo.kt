package com.barberflow.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

/**
 * [principal] à esquerda e [lateral] à direita, centrados na altura, como uma Row em que o principal tem o peso. Quando o que
 * sobra ao lado obrigaria o principal a partir uma palavra (ou ficar mais estreito que [larguraMinima], em pixels), o
 * [lateral] desce para a linha de baixo. Cada um tem um nó raiz; o [lateral] pode não ter nenhum.
 * Com [soLarguraMinima] só ela decide: um principal com BoxWithConstraints dentro não aceita a pergunta da palavra e fecharia o app.
 */
@Composable
internal fun AoLadoOuEmbaixo(
    principal: @Composable () -> Unit,
    lateral: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    larguraMinima: Int = 0,
    soLarguraMinima: Boolean = false,
    sempreAoLado: Boolean = false,
    recuoEmbaixo: Dp = 0.dp,
    vaoEmbaixo: Dp = 0.dp,
) {
    Layout(contents = listOf(principal, lateral), modifier = modifier) { (principais, laterais), limites ->
        val solto = limites.copy(minWidth = 0, minHeight = 0)
        val lado = laterais.firstOrNull()?.measure(solto)
        val meio = principais.first()
        val largura = limites.maxWidth
        val sobra = (largura - (lado?.width ?: 0)).coerceAtLeast(0)
        val precisa = { if (soLarguraMinima) larguraMinima else maxOf(meio.minIntrinsicWidth(Constraints.Infinity), larguraMinima) }
        if (lado == null || sempreAoLado || precisa() <= sobra) {
            val corpo = meio.measure(solto.copy(minWidth = sobra, maxWidth = sobra))
            val altura = maxOf(corpo.height, lado?.height ?: 0)
                .coerceIn(limites.minHeight, limites.maxHeight)
            layout(largura, altura) {
                corpo.placeRelative(0, (altura - corpo.height) / 2)
                lado?.placeRelative(sobra, (altura - lado.height) / 2)
            }
        } else {
            val corpo = meio.measure(solto.copy(minWidth = largura, maxWidth = largura))
            val vao = vaoEmbaixo.roundToPx()
            val altura = (corpo.height + vao + lado.height)
                .coerceIn(limites.minHeight, limites.maxHeight)
            layout(largura, altura) {
                corpo.placeRelative(0, 0)
                lado.placeRelative(recuoEmbaixo.roundToPx(), corpo.height + vao)
            }
        }
    }
}

private fun palavrasDe(texto: String): List<String> =
    texto.split(' ', '\n', '\r', '\t').filter { it.isNotEmpty() }

/**
 * Reduz o tamanho da fonte de [estilo] só quando alguma palavra de [texto] não cabe inteira em [larguraPx],
 * conferindo a medição real com [medidor] após cada passo para compensar arredondamento de fonte.
 */
internal fun estiloSemPartirPalavra(
    texto: String,
    estilo: TextStyle,
    larguraPx: Int,
    medidor: TextMeasurer,
): TextStyle {
    if (larguraPx <= 0 || larguraPx == Constraints.Infinity || !estilo.fontSize.isSpecified) return estilo
    val palavras = palavrasDe(texto)
    if (palavras.isEmpty()) return estilo
    val limites = Constraints(maxWidth = larguraPx)
    fun cabe(candidato: TextStyle): Boolean =
        palavras.all {
            val medido = medidor.measure(it, candidato, constraints = limites)
            medido.lineCount <= 1 && !medido.didOverflowWidth && medido.size.width <= larguraPx
        }
    if (cabe(estilo)) return estilo
    val maiorPx = palavras.maxOf { medidor.measure(it, estilo, softWrap = false, maxLines = 1).size.width }
    if (maiorPx <= 0) return estilo
    fun escalaEstilo(fator: Float): TextStyle = estilo.copy(
        fontSize = estilo.fontSize * fator,
        lineHeight = if (estilo.lineHeight.isSpecified) estilo.lineHeight * fator else estilo.lineHeight,
    )
    var escala = ((larguraPx.toFloat() / maiorPx.toFloat()) * 0.98f).coerceIn(0.35f, 0.98f)
    var candidato = escalaEstilo(escala)
    var passos = 0
    while (passos++ < 12 && escala > 0.35f && !cabe(candidato)) {
        escala *= 0.96f
        candidato = escalaEstilo(escala)
    }
    return candidato
}
