package com.barberflow.app.ajustes

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.lojapronta.Acao
import com.barberflow.app.lojapronta.TelaDaLojaPronta
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.LocalFeedbackBottomReserve
import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.theme.BarberColors

private val ALTURA_DO_RODAPE = 78.dp
private val FORMA_DO_CAMPO = RoundedCornerShape(12.dp)

/** O que toda página dos Ajustes usa. */
internal class NaPagina(
    val db: AppDatabase,
    val data: AppData,
    val host: ScreenHost,
    val dados: DadosDosAjustes,
    /** Volta um nível, como a seta. */
    val voltar: () -> Unit,
    /** Fecha depois de salvar: não apaga o aviso que a gravação ainda vai mostrar. */
    val fechar: () -> Unit,
) {
    val ocupado: Boolean get() = host.busy

    fun abrir(item: AjusteItem) = host.navigate(Destination.Ajuste(item))
}

/** A moldura de uma página: seta e título, o conteúdo rolando e um botão só, preso embaixo. Com [mudou], sair pergunta antes. */
@Composable
internal fun PaginaDeAjuste(
    titulo: String,
    ocupado: Boolean,
    aoVoltar: () -> Unit,
    mudou: Boolean = false,
    erro: String = "",
    salvar: Acao? = null,
    alternativa: Acao? = null,
    conteudo: @Composable ColumnScope.() -> Unit,
) {
    var perguntando by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = mudou && !ocupado) { perguntando = true }
    val voltarDoCelular = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val temRodape = salvar != null
    val reserva = LocalFeedbackBottomReserve.current
    DisposableEffect(reserva, temRodape) {
        if (temRodape) reserva?.value = ALTURA_DO_RODAPE
        onDispose { if (temRodape) reserva?.value = 0.dp }
    }
    TecladoNaoEmpurraATela()
    Box(Modifier.imePadding()) {
        TelaDaLojaPronta(
            titulo = titulo,
            onVoltar = { if (voltarDoCelular?.hasEnabledCallbacks() == true) voltarDoCelular.onBackPressed() else aoVoltar() },
            ocupado = ocupado,
            aviso = erro,
            principal = salvar,
            alternativa = alternativa,
            conteudo = conteudo,
        )
    }
    if (perguntando) {
        AlertDialog(
            onDismissRequest = { perguntando = false },
            title = { Text("Sair sem salvar?") },
            text = { Text("O que você mudou nesta tela se perde.") },
            confirmButton = { TextButton(onClick = { perguntando = false }) { Text("Continuar aqui") } },
            dismissButton = {
                TextButton(onClick = { perguntando = false; aoVoltar() }) { Text("Sair sem salvar", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}

/**
 * A página já encolhe com o teclado (`imePadding`). Sem isto, em tela baixa o Android também empurra a janela para cima
 * e o título fica por baixo do relógio do celular (visto no Android 14, 360 dp de largura e letra 1.5).
 */
@Composable
private fun TecladoNaoEmpurraATela() {
    val janela = LocalActivity.current?.window ?: return
    DisposableEffect(janela) {
        val antes = janela.attributes.softInputMode
        @Suppress("DEPRECATION")
        janela.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        // setSoftInputMode ignora o "não definido", que é o modo das outras telas.
        onDispose { janela.attributes = janela.attributes.apply { softInputMode = antes } }
    }
}

@Composable
internal fun Explicacao(texto: String) {
    Text(texto, fontSize = 15.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun LinhaDeChave(titulo: String, ligada: Boolean, habilitada: Boolean, texto: String = "", aoMudar: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = ligada, enabled = habilitada, role = Role.Switch, onValueChange = aoMudar)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NomeEEstado(titulo, texto, Modifier.weight(1f))
        Chave(ligada, habilitada)
    }
}

@Composable
internal fun NomeEEstado(titulo: String, texto: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(titulo, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
        if (texto.isNotEmpty()) Text(texto, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Chave(ligada: Boolean, habilitada: Boolean) {
    val apagada = Color(0xFFD6D0C6)
    Switch(
        checked = ligada,
        onCheckedChange = null,
        enabled = habilitada,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = BarberColors.Ok,
            checkedBorderColor = BarberColors.Ok,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = apagada,
            uncheckedBorderColor = apagada,
        ),
    )
}

/** Texto que se toca, alinhado com os campos. Reto de propósito: o canto redondo do botão comia a primeira letra quando o texto quebra em duas linhas. */
@Composable
internal fun BotaoDeTexto(texto: String, habilitado: Boolean, cor: Color = MaterialTheme.colorScheme.primary, aoTocar: () -> Unit) {
    TextButton(
        onClick = aoTocar,
        enabled = habilitado,
        shape = RectangleShape,
        contentPadding = PaddingValues(vertical = 8.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) { Text(texto, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = cor) }
}

@Composable
internal fun BotaoVermelho(texto: String, habilitado: Boolean, aoTocar: () -> Unit) {
    TextButton(onClick = aoTocar, enabled = habilitado, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(texto, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.error)
    }
}

/** Campo branco com o nome em cima. O texto de baixo é o erro, se houver, ou a ajuda. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Campo(
    rotulo: String,
    valor: String,
    aoMudar: (String) -> Unit,
    ocupado: Boolean,
    erro: String? = null,
    ajuda: String? = null,
    exemplo: String = "",
    prefixo: String? = null,
    umaLinha: Boolean = true,
    teclado: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
) {
    val embaixo = erro ?: ajuda
    val densidade = LocalDensity.current
    val naTela = remember { BringIntoViewRequester() }
    var escrevendo by remember { mutableStateOf(false) }
    var tamanho by remember { mutableStateOf(IntSize.Zero) }
    // O teclado sobe depois do toque e encolhe a página: sem isto, em tela baixa o campo fica atrás do botão Salvar.
    val teclas = WindowInsets.ime.getBottom(densidade)
    LaunchedEffect(escrevendo, teclas) {
        if (!escrevendo) return@LaunchedEffect
        withFrameNanos { }
        // Só a parte escrita: com letra grande, campo e explicação juntos não cabem acima do teclado.
        val escrita = with(densidade) { (60.dp * fontScale.coerceAtLeast(1f)).toPx() }
        naTela.bringIntoView(Rect(0f, 0f, tamanho.width.toFloat(), minOf(escrita, tamanho.height.toFloat())))
    }
    OutlinedTextField(
        value = valor,
        onValueChange = aoMudar,
        label = { Text(rotulo) },
        prefix = prefixo?.let { { Text(it) } },
        placeholder = { Text(exemplo) },
        singleLine = umaLinha,
        maxLines = if (umaLinha) 1 else 4,
        enabled = !ocupado,
        isError = erro != null,
        supportingText = embaixo?.let {
            { Text(it, modifier = if (erro != null) Modifier.semantics { liveRegion = LiveRegionMode.Assertive } else Modifier) }
        },
        keyboardOptions = teclado,
        shape = FORMA_DO_CAMPO,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            disabledContainerColor = MaterialTheme.colorScheme.surface,
            errorContainerColor = MaterialTheme.colorScheme.surface,
        ),
        // Com a letra grande o rótulo quebra em duas linhas e sobe para fora do campo.
        modifier = Modifier.fillMaxWidth().padding(top = if (densidade.fontScale >= 1.3f) 12.dp else 0.dp)
            .bringIntoViewRequester(naTela)
            .onSizeChanged { tamanho = it }
            .onFocusChanged { escrevendo = it.isFocused },
    )
}

/** Tem a cara de um campo preenchido, mas abre a escolha: "20 a 30 minutos" não se digita. */
@Composable
internal fun CampoQueAbre(rotulo: String, valor: String, ocupado: Boolean, aoTocar: () -> Unit) {
    Surface(
        shape = FORMA_DO_CAMPO,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .clickable(enabled = !ocupado, role = Role.Button, onClickLabel = "Mudar", onClick = aoTocar)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(rotulo, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valor, fontSize = 16.sp, lineHeight = 24.sp)
        }
    }
}

internal fun tempoEmTexto(de: Int, ate: Int): String = if (de == ate) "$de minutos" else "$de a $ate minutos"

/** O erro de cada campo, ou o par pronto. As mesmas regras de sempre: de 1 a 600 minutos, e o fim não vem antes do começo. */
internal data class TempoLido(val de: Int?, val ate: Int?, val erroDe: String?, val erroAte: String?)

internal fun lerTempo(textoDe: String, textoAte: String): TempoLido {
    val de = textoDe.trim().toIntOrNull()
    val ate = textoAte.trim().toIntOrNull()
    val fora = "De 1 a 600 minutos."
    return TempoLido(
        de = de,
        ate = ate,
        erroDe = fora.takeIf { de == null || de !in 1..600 },
        erroAte = when {
            ate == null || ate !in 1..600 -> fora
            de != null && ate < de -> "Tem de ser igual ou maior que o de cima."
            else -> null
        },
    )
}

@Composable
internal fun EscolherTempo(titulo: String, de: Int, ate: Int, ocupado: Boolean, aoFechar: () -> Unit, aoEscolher: (de: Int, ate: Int) -> Unit) {
    var textoDe by rememberSaveable { mutableStateOf(de.toString()) }
    var textoAte by rememberSaveable { mutableStateOf(ate.toString()) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val lido = lerTempo(textoDe, textoAte)
    val numeros = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
    AlertDialog(
        onDismissRequest = { if (!ocupado) aoFechar() },
        title = { Text(titulo) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Campo("De (minutos)", textoDe, { textoDe = it.take(4) }, ocupado, erro = lido.erroDe.takeIf { conferido }, teclado = numeros)
                Campo("Até (minutos)", textoAte, { textoAte = it.take(4) }, ocupado, erro = lido.erroAte.takeIf { conferido }, teclado = numeros)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !ocupado,
                onClick = {
                    conferido = true
                    if (lido.de != null && lido.ate != null && lido.erroDe == null && lido.erroAte == null) aoEscolher(lido.de, lido.ate)
                },
            ) { Text("Pronto") }
        },
        dismissButton = { TextButton(enabled = !ocupado, onClick = aoFechar) { Text("Cancelar") } },
    )
}
