package com.barberflow.app.restaurante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.estiloSemPartirPalavra
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding

private val MargemLateral = 24.dp
private val FormaCampo = RoundedCornerShape(12.dp)
private val FormaCartao = RoundedCornerShape(16.dp)

@Composable
private fun coresDoCampo() = MaterialTheme.colorScheme.let { cores ->
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = cores.surface,
        unfocusedContainerColor = cores.surface,
        disabledContainerColor = cores.surface,
        errorContainerColor = cores.surface,
        focusedBorderColor = cores.primary,
        unfocusedBorderColor = cores.outline,
        disabledBorderColor = cores.outlineVariant,
        errorBorderColor = cores.error,
    )
}

@Composable
internal fun estiloRotuloCampo() = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)

@Composable
internal fun CampoDeTexto(
    rotulo: String,
    valor: String,
    onMudar: (String) -> Unit,
    habilitado: Boolean,
    modifier: Modifier = Modifier,
    dica: String? = null,
    erro: String? = null,
    maximo: Int = 60,
    linhas: Int = 1,
    maxLinhas: Int = if (linhas <= 1) 1 else maxOf(linhas, 4),
    mostrarRotulo: Boolean = true,
) {
    val cores = MaterialTheme.colorScheme
    val permiteQuebra = linhas > 1
    val limiteLinhas = maxOf(linhas.coerceAtLeast(1), maxLinhas)
    OutlinedTextField(
        value = valor,
        onValueChange = { digitado ->
            if (!habilitado) return@OutlinedTextField
            val semQuebra = if (!permiteQuebra) digitado.replace('\n', ' ').replace('\r', ' ') else digitado
            onMudar(safeTake(semQuebra, maximo))
        },
        label = if (mostrarRotulo && rotulo.isNotEmpty()) {
            { Text(rotulo) }
        } else {
            null
        },
        placeholder = dica?.takeIf { it.isNotEmpty() }?.let { texto ->
            { Text(texto, color = cores.onSurfaceVariant) }
        },
        singleLine = limiteLinhas <= 1,
        minLines = linhas.coerceAtLeast(1),
        maxLines = limiteLinhas,
        enabled = habilitado,
        isError = erro != null,
        supportingText = erro?.let { msg ->
            {
                Text(
                    text = msg,
                    color = cores.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }
        },
        shape = FormaCampo,
        colors = coresDoCampo(),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (!permiteQuebra) ImeAction.Next else ImeAction.Default,
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (!mostrarRotulo && rotulo.isNotEmpty()) {
                    Modifier.semantics { text = AnnotatedString(rotulo) }
                } else {
                    Modifier
                },
            ),
    )
}

@Composable
internal fun CampoDePreco(
    chave: String,
    rotulo: String,
    valorCents: Long?,
    onCentavosChange: (Long?) -> Unit,
    habilitado: Boolean,
    modifier: Modifier = Modifier,
    dica: String? = null,
    erro: String? = null,
    aviso: String? = null,
    mostrarRotulo: Boolean = true,
) {
    val cores = MaterialTheme.colorScheme
    var campo by rememberSaveable(chave, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(
            valorCents?.let { cents ->
                val formatado = textoParaCampo(cents)
                TextFieldValue(formatado, TextRange(formatado.length))
            } ?: TextFieldValue(""),
        )
    }

    // Acompanha mudanças externas sem mover o cursor enquanto a dona digita.
    LaunchedEffect(chave, valorCents) {
        val noCampo = if (campo.text.isEmpty()) null else parseDinheiroEmCentavos(campo.text)
        if (noCampo != valorCents) {
            val novoTexto = valorCents?.let(::textoParaCampo).orEmpty()
            campo = TextFieldValue(novoTexto, TextRange(novoTexto.length))
        }
    }

    val campoOutlined: @Composable (Modifier) -> Unit = { mod ->
        OutlinedTextField(
            value = campo,
            onValueChange = { novo ->
                if (!habilitado) return@OutlinedTextField
                if (novo.text == campo.text) {
                    campo = novo
                    return@OutlinedTextField
                }
                if (novo.text.isEmpty()) {
                    campo = novo
                    if (valorCents != null) onCentavosChange(null)
                    return@OutlinedTextField
                }
                val limpo = limparTextoDinheiro(novo.text)
                if (limpo.isEmpty()) {
                    campo = TextFieldValue("")
                    if (valorCents != null) onCentavosChange(null)
                    return@OutlinedTextField
                }
                // Vírgula ou ponto no começo vira "0,": recusar a tecla faria ",50" virar R$ 50,00.
                val texto = if (limpo[0] in ",.") "0," + limpo.drop(1) else limpo
                val cents = parseDinheiroEmCentavos(texto) ?: return@OutlinedTextField
                campo = if (texto == novo.text) novo else TextFieldValue(texto, TextRange(texto.length))
                if (cents != valorCents) onCentavosChange(cents)
            },
            label = null,
            // Mantém o slot fixo e só desenha "R$ " quando há dígito, para a dica aparecer limpa.
            prefix = { if (campo.text.isNotEmpty()) Text("R$ ") },
            placeholder = dica?.takeIf { it.isNotEmpty() }?.let { texto ->
                {
                    Text(
                        text = texto,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            singleLine = true,
            enabled = habilitado,
            isError = erro != null,
            supportingText = (erro ?: aviso)?.let { msg ->
                {
                    Text(
                        text = msg,
                        color = if (erro != null) cores.error else cores.onSurfaceVariant,
                        modifier = if (erro != null) Modifier.semantics { liveRegion = LiveRegionMode.Assertive } else Modifier,
                    )
                }
            },
            shape = FormaCampo,
            colors = coresDoCampo(),
            visualTransformation = TransformacaoMilhar,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
            ),
            modifier = mod
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .then(
                    if (rotulo.isNotEmpty()) {
                        Modifier.semantics { text = AnnotatedString(rotulo) }
                    } else {
                        Modifier
                    },
                ),
        )
    }

    if (mostrarRotulo && rotulo.isNotEmpty()) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = rotulo,
                style = estiloRotuloCampo(),
                color = if (erro != null) cores.error else cores.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
            campoOutlined(Modifier)
        }
    } else {
        campoOutlined(modifier)
    }
}

@Composable
internal fun BotaoAdicionar(
    texto: String,
    habilitado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        enabled = habilitado,
        shape = FormaCartao,
        colors = ButtonDefaults.textButtonColors(
            contentColor = cores.primary,
            disabledContentColor = cores.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
    ) {
        Text(
            text = texto,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.Start,
        )
    }
}

@Composable
internal fun BotaoTirar(
    nome: String,
    habilitado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val descricao = nome.trim().let { if (it.isEmpty()) "Tirar" else "Tirar $it" }
    TextButton(
        onClick = onClick,
        enabled = habilitado,
        shape = FormaCampo,
        colors = ButtonDefaults.textButtonColors(
            contentColor = cores.onSurfaceVariant,
            disabledContentColor = cores.onSurfaceVariant.copy(alpha = 0.5f),
        ),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { contentDescription = descricao },
    ) {
        Text(
            text = "Tirar",
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
internal fun FaixaDesfazer(
    nome: String,
    onDesfazer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val mensagem = nome.trim().let { if (it.isEmpty()) "Você tirou este item." else "Você tirou $it." }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = FormaCampo,
        color = cores.secondary,
        contentColor = cores.onSecondary,
        shadowElevation = 0.dp,
    ) {
        AoLadoOuEmbaixo(
            principal = {
                Text(
                    text = mensagem,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSecondary,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            },
            lateral = {
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(FormaCampo)
                        .clickable(role = Role.Button, onClick = onDesfazer)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Desfazer",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = cores.primaryContainer,
                    )
                }
            },
            vaoEmbaixo = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        )
    }
}

@Composable
internal fun Contador(
    nome: String,
    valor: Int,
    texto: String,
    minimo: Int,
    maximo: Int,
    habilitado: Boolean,
    onMudar: (Int) -> Unit,
    modifier: Modifier = Modifier,
    comCartao: Boolean = true,
    mostrarNome: Boolean = true,
) {
    val cores = MaterialTheme.colorScheme
    val teto = maxOf(minimo, maximo)
    val nomeLimpo = nome.trim()
    val textoLimpo = texto.trim()
    val alvo = nomeLimpo.ifEmpty { textoLimpo }
    val descricaoMenos = if (alvo.isNotEmpty()) "Diminuir $alvo" else "Diminuir"
    val descricaoMais = if (alvo.isNotEmpty()) "Aumentar $alvo" else "Aumentar"
    val rotuloCentro = textoLimpo.ifEmpty { valor.toString() }

    val controles: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BotaoDoContador(
                simbolo = "−",
                descricao = descricaoMenos,
                habilitado = habilitado && valor > minimo,
                onClick = { onMudar((valor - 1).coerceIn(minimo, teto)) },
            )
            BoxWithConstraints(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(min = 28.dp)
                    .padding(horizontal = 4.dp),
            ) {
                // "acompanhamentos" não cabe inteiro em celular estreito com letra grande: diminui em vez de partir.
                Text(
                    text = rotuloCentro,
                    style = estiloSemPartirPalavra(
                        texto = rotuloCentro,
                        estilo = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        larguraPx = constraints.maxWidth,
                        medidor = rememberTextMeasurer(),
                    ),
                    color = cores.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
            BotaoDoContador(
                simbolo = "+",
                descricao = descricaoMais,
                habilitado = habilitado && valor < teto,
                onClick = { onMudar((valor + 1).coerceIn(minimo, teto)) },
            )
        }
    }

    val conteudo: @Composable (Modifier) -> Unit = { mod ->
        if (mostrarNome && nomeLimpo.isNotEmpty()) {
            AoLadoOuEmbaixo(
                principal = {
                    Text(
                        text = nomeLimpo,
                        style = MaterialTheme.typography.titleMedium,
                        color = cores.onSurface,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
                lateral = controles,
                vaoEmbaixo = 10.dp,
                modifier = mod.fillMaxWidth(),
            )
        } else {
            Box(
                modifier = mod.fillMaxWidth(),
                contentAlignment = Alignment.CenterStart,
            ) {
                controles()
            }
        }
    }

    if (comCartao) {
        Surface(
            shape = FormaCartao,
            color = cores.surface,
            border = BorderStroke(1.dp, cores.outlineVariant),
            shadowElevation = 0.dp,
            modifier = modifier.fillMaxWidth(),
        ) {
            conteudo(Modifier.padding(16.dp))
        }
    } else {
        conteudo(modifier)
    }
}

@Composable
private fun BotaoDoContador(
    simbolo: String,
    descricao: String,
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FormaCampo,
        color = if (habilitado) cores.surfaceVariant else cores.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, if (habilitado) cores.outlineVariant else cores.outlineVariant.copy(alpha = 0.5f)),
        shadowElevation = 0.dp,
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { contentDescription = descricao },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = simbolo,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = if (habilitado) cores.onSurface else cores.onSurfaceVariant.copy(alpha = 0.5f),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun DoisBotoes(
    primeiro: String,
    segundo: String,
    escolhido: Int?,
    habilitado: Boolean,
    onEscolher: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vaoPx = with(LocalDensity.current) { 10.dp.roundToPx() }
    val minAlturaPx = with(LocalDensity.current) { 52.dp.roundToPx() }

    Layout(
        contents = listOf(
            {
                BotaoOpcaoEscolha(
                    texto = primeiro,
                    selecionado = escolhido == 0,
                    habilitado = habilitado,
                    onClick = { onEscolher(0) },
                )
            },
            {
                BotaoOpcaoEscolha(
                    texto = segundo,
                    selecionado = escolhido == 1,
                    habilitado = habilitado,
                    onClick = { onEscolher(1) },
                )
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
    ) { (primeiros, segundos), limites ->
        val b0 = primeiros.first()
        val b1 = segundos.first()
        val solto = Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = minAlturaPx, maxHeight = Constraints.Infinity)
        if (limites.maxWidth == Constraints.Infinity) {
            val m0 = b0.measure(solto)
            val m1 = b1.measure(solto)
            val altura = maxOf(m0.height, m1.height).coerceIn(limites.minHeight, limites.maxHeight)
            return@Layout layout(m0.width + vaoPx + m1.width, altura) {
                m0.placeRelative(0, (altura - m0.height) / 2)
                m1.placeRelative(m0.width + vaoPx, (altura - m1.height) / 2)
            }
        }
        val largura = limites.maxWidth
        val metade = ((largura - vaoPx) / 2).coerceAtLeast(0)
        // Só mantém lado a lado quando ambos cabem inteiros em uma linha; senão empilha para não cortar nem apertar.
        val cabeLadoALado = metade > 0 &&
            b0.maxIntrinsicWidth(Constraints.Infinity) <= metade &&
            b1.maxIntrinsicWidth(Constraints.Infinity) <= metade
        if (cabeLadoALado) {
            val altura = maxOf(b0.maxIntrinsicHeight(metade), b1.maxIntrinsicHeight(metade), minAlturaPx)
            val c = Constraints(minWidth = metade, maxWidth = metade, minHeight = altura, maxHeight = Constraints.Infinity)
            val m0 = b0.measure(c)
            val m1 = b1.measure(c)
            val totalAltura = maxOf(m0.height, m1.height).coerceIn(limites.minHeight, limites.maxHeight)
            layout(largura, totalAltura) {
                m0.placeRelative(0, 0)
                m1.placeRelative(metade + vaoPx, 0)
            }
        } else {
            val c = Constraints(minWidth = largura, maxWidth = largura, minHeight = minAlturaPx, maxHeight = Constraints.Infinity)
            val m0 = b0.measure(c)
            val m1 = b1.measure(c)
            val totalAltura = (m0.height + vaoPx + m1.height).coerceIn(limites.minHeight, limites.maxHeight)
            layout(largura, totalAltura) {
                m0.placeRelative(0, 0)
                m1.placeRelative(0, m0.height + vaoPx)
            }
        }
    }
}

@Composable
private fun BotaoOpcaoEscolha(
    texto: String,
    selecionado: Boolean,
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FormaCartao,
        color = when {
            selecionado && habilitado -> cores.primary
            selecionado -> cores.primary.copy(alpha = 0.5f)
            else -> cores.surface
        },
        border = if (selecionado) null else BorderStroke(1.dp, if (habilitado) cores.outline else cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier
            .heightIn(min = 52.dp)
            .clip(FormaCartao)
            .selectable(
                selected = selecionado,
                enabled = habilitado,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = texto,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (selecionado) FontWeight.Bold else FontWeight.Medium,
                ),
                color = when {
                    selecionado -> cores.onPrimary
                    !habilitado -> cores.onSurfaceVariant
                    else -> cores.onSurface
                },
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun BarraVerde(
    texto: String,
    habilitado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .ladosLivres()
            .safeBottomBarPadding()
            .padding(horizontal = MargemLateral, vertical = if (telaBaixa()) 8.dp else 16.dp),
    ) {
        Button(
            onClick = onClick,
            enabled = habilitado,
            shape = FormaCartao,
            colors = ButtonDefaults.buttonColors(
                containerColor = cores.primary,
                contentColor = cores.onPrimary,
                disabledContainerColor = cores.surfaceVariant,
                disabledContentColor = cores.onSurfaceVariant,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
        ) {
            Text(
                text = texto,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun TelaDeCadastro(
    titulo: String,
    onVoltar: () -> Unit,
    botao: String,
    ocupado: Boolean,
    onBotao: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    conteudo: @Composable ColumnScope.() -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val densidade = LocalDensity.current
    val teclado = WindowInsets.ime
    val tecladoAberto by remember(densidade, teclado) { derivedStateOf { teclado.getBottom(densidade) > 0 } }

    BackHandler(enabled = true) {
        if (!ocupado) onVoltar()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cores.background)
            .statusBarsPadding()
            .imePadding(),
    ) {
        if (!(telaBaixa() && tecladoAberto)) {
            TopoFixo(
                titulo = titulo,
                onVoltar = { if (!ocupado) onVoltar() },
                modifier = Modifier.ladosLivres(),
                voltarHabilitado = !ocupado,
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .ladosLivres()
                .verticalScroll(scrollState)
                .padding(start = MargemLateral, end = MargemLateral, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = conteudo,
        )
        BarraVerde(
            texto = botao,
            habilitado = !ocupado,
            onClick = { if (!ocupado) onBotao() },
        )
    }
}
