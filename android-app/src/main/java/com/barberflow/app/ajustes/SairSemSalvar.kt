package com.barberflow.app.ajustes

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination

/** A página dos Ajustes aberta tem algo escrito e não salvo. Quem escreve aqui é a própria página. */
internal val LocalTemRascunho = staticCompositionLocalOf<MutableState<Boolean>?> { null }

/**
 * O "Ver" do pedido novo e a notificação tiram a pessoa da página sem passar pelo voltar. Com algo escrito, eles também perguntam antes.
 * As duas marcas são guardadas: girar a tela, ou o Android fechar o aplicativo no fundo, não pode engolir a pergunta nem o que foi escrito.
 */
internal class SaidaDosAjustes(val temRascunho: MutableState<Boolean>, private val querIr: MutableState<AppNavigationState?>) {
    /** Devolve `true` quando a pergunta vai aparecer, e aí ninguém sai do lugar ainda. */
    fun pergunta(aqui: Destination, para: AppNavigationState): Boolean {
        if (aqui !is Destination.Ajuste || !temRascunho.value) return false
        querIr.value = para
        return true
    }

    @Composable
    fun Pergunta(ir: (AppNavigationState) -> Unit) {
        val para = querIr.value ?: return
        PerguntaSairSemSalvar(aoFicar = { querIr.value = null }) {
            querIr.value = null
            temRascunho.value = false
            ir(para)
        }
    }
}

private val DESTINO_GUARDADO: Saver<AppNavigationState?, Any> = Saver(save = { it?.encode() }, restore = { AppNavigationState.decode(it as? List<*>) })

/** Guarda o valor, e não o objeto: ao refazer a tela o Android entrega o mesmo objeto à nova, e a antiga, ao sair, apagaria a marca das duas. */
private val MARCA_GUARDADA: Saver<MutableState<Boolean>, Boolean> = Saver(save = { it.value }, restore = { mutableStateOf(it) })

@Composable
internal fun rememberSaidaDosAjustes(): SaidaDosAjustes {
    val temRascunho = rememberSaveable(saver = MARCA_GUARDADA) { mutableStateOf(false) }
    val querIr = rememberSaveable(stateSaver = DESTINO_GUARDADO) { mutableStateOf<AppNavigationState?>(null) }
    return remember(temRascunho, querIr) { SaidaDosAjustes(temRascunho, querIr) }
}

@Composable
internal fun PerguntaSairSemSalvar(aoFicar: () -> Unit, aoSair: () -> Unit) {
    AlertDialog(
        onDismissRequest = aoFicar,
        title = { Text("Sair sem salvar?") },
        text = { Text("O que você mudou nesta tela se perde.") },
        confirmButton = { TextButton(onClick = aoFicar) { Text("Continuar aqui") } },
        dismissButton = { TextButton(onClick = aoSair) { Text("Sair sem salvar", color = MaterialTheme.colorScheme.error) } },
    )
}
