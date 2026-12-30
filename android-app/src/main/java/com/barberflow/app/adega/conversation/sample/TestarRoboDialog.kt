package com.barberflow.app.adega.conversation.sample

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.adega.data.CasaParaTestar
import com.barberflow.app.cardapio.MODELOS
import com.barberflow.app.instalacao.GuiaButtonShape
import com.barberflow.app.mensagens.parseWhatsAppMarkdown
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.TelaCheiaDialog
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.util.Locale

private val SimulatorHeaderGreen = Color(0xFF075E54)
private val SimulatorAvatarBackground = Color(0xFF128C7E)
private val SimulatorHeaderSubtitle = Color(0xFFD7EBE8)
private val SimulatorChatWallpaper = Color(0xFFECE5DD)
private val SimulatorClientBubbleColor = Color(0xFFDCF8C6)
private val SimulatorClientBubbleBorder = Color(0xFFC5E5AD)
private val SimulatorBotBubbleColor = Color.White
private val SimulatorBotBubbleBorder = Color(0xFFE0D9CE)
private val SimulatorHandoffBubbleColor = Color(0xFFE5DFD5)
private val SimulatorHandoffBubbleBorder = Color(0xFFD0C8BC)
private val SimulatorBubbleTextColor = Color(0xFF111B21)
private val SimulatorNoticeBackground = Color(0xFFFFF5C4)
private val SimulatorNoticeText = Color(0xFF54656F)

private val SimulatorClientBubbleShape = RoundedCornerShape(
    topStart = 14.dp,
    topEnd = 4.dp,
    bottomEnd = 14.dp,
    bottomStart = 14.dp,
)

private val SimulatorBotBubbleShape = RoundedCornerShape(
    topStart = 4.dp,
    topEnd = 14.dp,
    bottomEnd = 14.dp,
    bottomStart = 14.dp,
)

private val PT_BR: Locale = Locale.forLanguageTag("pt-BR")
private val PREPOSICOES_INICIAIS = setOf("de", "da", "do", "das", "dos", "e")

private const val TEST_NOTICE_TEXT =
    "Conversa de teste com o cardápio de exemplo. Nada aqui vira pedido de verdade."
private const val HOUSE_TEST_NOTICE_TEXT =
    "Conversa de teste com o seu cardápio. Nada aqui vira pedido de verdade."

internal fun iniciaisDaCasa(nome: String): String {
    val palavras = nome.trim()
        .split(Regex("\\s+"))
        .map { it.filter(Char::isLetter) }
        .filter { it.isNotEmpty() }
    if (palavras.isEmpty()) return "SC"
    val fortes = palavras.filter { it.lowercase(PT_BR) !in PREPOSICOES_INICIAIS }
    val escolhidas = if (fortes.size >= 2) fortes else palavras
    return escolhidas.take(2).joinToString("") { it.first().uppercase(PT_BR) }
}

private fun nomeDiaSemana(dia: DayOfWeek): String = when (dia) {
    DayOfWeek.MONDAY -> "segunda"
    DayOfWeek.TUESDAY -> "terça"
    DayOfWeek.WEDNESDAY -> "quarta"
    DayOfWeek.THURSDAY -> "quinta"
    DayOfWeek.FRIDAY -> "sexta"
    DayOfWeek.SATURDAY -> "sábado"
    DayOfWeek.SUNDAY -> "domingo"
}

private fun avisoDoTeste(casa: CasaParaTestar?): String {
    if (casa == null) return TEST_NOTICE_TEXT
    val falta = when {
        casa.semHorario.isEmpty() -> ""
        else -> " Falta colocar o horário de ${casa.semHorario.joinToString(" e ")}: no teste fica aberto o dia todo."
    } + when {
        casa.nome.isBlank() -> " Falta o nome da casa: sem ele, o robô não responde no WhatsApp."
        else -> ""
    } + when {
        casa.fechadoNaMao.isEmpty() -> if (casa.pausada) " Os pedidos estão pausados: no teste o robô vende assim mesmo." else ""
        else -> " Você fechou ${casa.fechadoNaMao.joinToString(" e ")}: no teste o robô vende assim mesmo."
    } + when {
        casa.faltaLigar.isEmpty() -> ""
        else -> " Falta ligar ${casa.faltaLigar.joinToString(" e ")} em Ajustes: no WhatsApp o robô chama você para anotar o pedido. No teste ele vende assim mesmo."
    }
    val fingida = casa.fingeQueE ?: return HOUSE_TEST_NOTICE_TEXT + falta
    val local = fingida.atZone(casa.fuso)
    val hora = "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
    return "$HOUSE_TEST_NOTICE_TEXT Está fora do horário agora: o teste finge que é ${nomeDiaSemana(local.dayOfWeek)}, $hora.$falta"
}

/**
 * Uma linha curta com o problema mais grave quando o teclado está aberto; `null` quando não falta nada
 * (ou no cardápio de exemplo), caso em que a faixa continua escondida. Ordem: nome, horário, entrega ou pagamento, pausa, fechada.
 */
internal fun avisoCurtoDoTeste(casa: CasaParaTestar?): String? {
    if (casa == null) return null
    return when {
        casa.nome.isBlank() -> "Falta o nome da casa"
        casa.semHorario.isNotEmpty() -> "Falta colocar o horário"
        casa.faltaLigar.isNotEmpty() -> "Falta ligar ${casa.faltaLigar.first()}"
        casa.pausada -> "No WhatsApp os pedidos estão pausados"
        casa.fechadoNaMao.isNotEmpty() -> "No WhatsApp a casa está fechada"
        else -> null
    }
}

/**
 * Tela cheia "Testar o robô" em estilo WhatsApp, ligada ao [RobotSimulator] em memória
 * com o cardápio da casa ([casa]) ou com os cardápios de exemplo da Cantina da Vila.
 * Nunca grava no banco nem envia mensagens reais.
 */
@Composable
fun TestarRoboDialog(
    casa: CasaParaTestar? = null,
    onDismiss: () -> Unit,
) = TestarRoboDialogComRelogio(
    casa = casa,
    clock = System::currentTimeMillis,
    onDismiss = onDismiss,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TestarRoboDialogComRelogio(
    casa: CasaParaTestar? = null,
    clock: () -> Long = System::currentTimeMillis,
    tecladoAberto: Boolean? = null,
    onDismiss: () -> Unit,
) {
    val simulator = remember(casa) { RobotSimulator(clock = clock, casa = casa) }
    val scope = rememberCoroutineScope()
    val bubbles by simulator.bubbles.collectAsState()
    var modeloId by remember(casa) { mutableStateOf(simulator.modeloId) }
    var inputText by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()
    val avatarTexto = remember(casa?.nome) {
        if (casa == null) "CV" else iniciaisDaCasa(casa.nome)
    }
    val subtitulo = remember(casa?.nome) {
        if (casa == null) {
            "${SampleRestaurante.NOME} · exemplo"
        } else {
            val nome = casa.nome.trim().ifEmpty { "Sua casa" }
            "$nome · teste"
        }
    }
    val avisoTexto = remember(casa) {
        avisoDoTeste(casa)
    }
    val avisoCurto = remember(casa) {
        avisoCurtoDoTeste(casa)
    }

    LaunchedEffect(bubbles.size, scrollState.maxValue) {
        if (bubbles.isEmpty()) {
            scrollState.scrollTo(0)
        } else {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    fun submitDraft() {
        val text = inputText.trim()
        if (text.isEmpty()) return
        inputText = ""
        scope.launch { simulator.send(text) }
    }

    // O cabeçalho verde fica por trás da barra de status: ícones claros nela.
    TelaCheiaDialog(
        onDismissRequest = onDismiss,
        iconesEscurosNaBarraDeStatus = false,
    ) {
        // Com o teclado aberto só ficam o cabeçalho, a conversa e o campo (mais 1 linha curta se faltar algo na casa).
        val teclado = WindowInsets.ime
        val densidade = LocalDensity.current
        val digitando by remember(teclado, densidade, tecladoAberto) {
            derivedStateOf { tecladoAberto ?: (teclado.getBottom(densidade) > 0) }
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = SimulatorChatWallpaper,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Cabeçalho estilo WhatsApp
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = SimulatorHeaderGreen,
                    shadowElevation = 2.dp,
                ) {
                    AoLadoOuEmbaixo(
                        principal = {
                            Row(
                                modifier = Modifier.padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                        .clip(CircleShape)
                                        .background(SimulatorAvatarBackground)
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = avatarTexto,
                                        color = Color.White,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = "Testar o robô",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 16.sp,
                                            lineHeight = 20.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = Color.White,
                                        modifier = Modifier.semantics { heading() },
                                    )
                                    Text(
                                        text = subtitulo,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp,
                                        ),
                                        color = SimulatorHeaderSubtitle,
                                    )
                                }
                            }
                        },
                        lateral = {
                            TextButton(
                                onClick = onDismiss,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = "Fechar",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .ladosLivres()
                            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        vaoEmbaixo = 4.dp,
                    )
                }

                val faixaAviso = if (digitando) avisoCurto else avisoTexto
                if (faixaAviso != null) {
                    // Aviso fixo no topo da conversa de teste (com o teclado aberto, só 1 linha curta quando falta algo)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = SimulatorNoticeBackground,
                        shadowElevation = 0.5.dp,
                    ) {
                        Text(
                            text = faixaAviso,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = SimulatorNoticeText,
                            textAlign = TextAlign.Center,
                            maxLines = if (digitando) 1 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .ladosLivres()
                                .padding(horizontal = 14.dp, vertical = if (digitando) 6.dp else 8.dp),
                        )
                    }
                }

                if (!digitando && casa == null) {
                    // Qual dos 15 cardápios de exemplo está em teste
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .ladosLivres()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MODELOS.forEach { modelo ->
                            FilterChip(
                                selected = modelo.id == modeloId,
                                onClick = {
                                    if (modelo.id != modeloId) {
                                        modeloId = modelo.id
                                        simulator.trocarModelo(modelo.id)
                                    }
                                },
                                label = { Text(modelo.nome, maxLines = 1, softWrap = false) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }

                // Lista rolável de bolhas (cliente à direita, robô à esquerda)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(SimulatorChatWallpaper)
                        .ladosLivres()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (bubbles.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.White.copy(alpha = 0.85f),
                                border = BorderStroke(0.5.dp, SimulatorBotBubbleBorder),
                            ) {
                                Text(
                                    text = "Digite \"Oi\" abaixo para começar a conversa de teste.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SimulatorNoticeText,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                )
                            }
                        }
                    } else {
                        bubbles.forEach { bubble ->
                            SimulatorChatBubble(bubble = bubble)
                        }
                    }
                }

                // Painel inferior: emojis, recomeçar, mídia e envio de texto
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 4.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .ladosLivres()
                            .safeBottomBarPadding()
                            .imePadding(),
                    ) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!digitando) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = if (casa == null) Arrangement.SpaceBetween else Arrangement.End,
                                ) {
                                    if (casa == null) {
                                        Text(
                                            text = "Teste cada tipo de cardápio",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            simulator.restart()
                                            inputText = ""
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    ) {
                                        Text(
                                            text = "Recomeçar",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SimulatorMediaButton(
                                        label = "📍 Localização",
                                        onClick = { scope.launch { simulator.sendLocation() } },
                                    )
                                    SimulatorMediaButton(
                                        label = "🎤 Áudio",
                                        onClick = { scope.launch { simulator.sendAudio() } },
                                    )
                                    SimulatorMediaButton(
                                        label = "📷 Foto",
                                        onClick = { scope.launch { simulator.sendPhoto() } },
                                    )
                                }
                            }

                            AoLadoOuEmbaixo(
                                principal = {
                                    OutlinedTextField(
                                        value = inputText,
                                        onValueChange = { inputText = it },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(end = 8.dp)
                                            .heightIn(min = 48.dp),
                                        placeholder = {
                                            Text(text = "Digite sua mensagem")
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(onSend = { submitDraft() }),
                                    )
                                },
                                lateral = {
                                    Button(
                                        onClick = { submitDraft() },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = GuiaButtonShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Text(
                                            text = "Enviar",
                                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                sempreAoLado = densidade.fontScale <= 1f,
                                vaoEmbaixo = 8.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SimulatorMediaButton(
    label: String,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun SimulatorChatBubble(bubble: SimBubble) {
    val isClient = bubble.fromClient
    val isHandoffNote = !isClient && bubble.text == RobotSimulator.HANDOFF_NOTE
    val formattedBotText = remember(bubble.text, isClient) {
        if (isClient) null else parseWhatsAppMarkdown(bubble.text)
    }

    val backgroundColor = when {
        isClient -> SimulatorClientBubbleColor
        isHandoffNote -> SimulatorHandoffBubbleColor
        else -> SimulatorBotBubbleColor
    }
    val borderColor = when {
        isClient -> SimulatorClientBubbleBorder
        isHandoffNote -> SimulatorHandoffBubbleBorder
        else -> SimulatorBotBubbleBorder
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (isClient) 44.dp else 0.dp,
                end = if (isClient) 0.dp else 44.dp,
            ),
        contentAlignment = if (isClient) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            modifier = Modifier.widthIn(min = 76.dp),
            shape = if (isClient) SimulatorClientBubbleShape else SimulatorBotBubbleShape,
            color = backgroundColor,
            border = BorderStroke(width = 0.5.dp, color = borderColor),
            shadowElevation = 0.5.dp,
        ) {
            val textModifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
            val textStyle = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                fontStyle = if (isHandoffNote) FontStyle.Italic else FontStyle.Normal,
            )
            val textColor = if (isHandoffNote) SimulatorNoticeText else SimulatorBubbleTextColor

            if (formattedBotText != null) {
                Text(
                    text = formattedBotText,
                    style = textStyle,
                    color = textColor,
                    modifier = textModifier,
                )
            } else {
                Text(
                    text = bubble.text,
                    style = textStyle,
                    color = textColor,
                    modifier = textModifier,
                )
            }
        }
    }
}
