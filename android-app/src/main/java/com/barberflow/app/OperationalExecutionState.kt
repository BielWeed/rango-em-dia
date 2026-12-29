package com.barberflow.app

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.barberflow.app.ui.FeedbackKind
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Estado da gravação em andamento no host (`busy`, `inFlight` e aviso/erro entregue após descarte da tela).
 * Vive num [ViewModel] da [ComponentActivity] para sobreviver ao giro e morrer com a Activity de verdade.
 */
internal class OperationalExecutionState {
    val inFlight: AtomicBoolean = AtomicBoolean(false)
    var busy: Boolean by mutableStateOf(false)
        private set
    var pendingFeedback: Pair<String, FeedbackKind>? by mutableStateOf(null)
        private set

    /** Sobe quando uma gravação falha ou cancela antes de gravar, sem confundir com atraso do Flow após sucesso. */
    var failureSeq: Int by mutableIntStateOf(0)
        private set

    /** Sobe quando a gravação conclui no banco, permitindo à folha recriada fechar ou mostrar o aviso interno. */
    var commitSeq: Int by mutableIntStateOf(0)
        private set

    /** Erro que a folha ou o diálogo aberto assumiu: o aviso geral fica atrás dele e não deve repeti-lo. */
    var claimedFailure: String? by mutableStateOf(null)
        private set

    /** Aviso pós-gravação que uma folha que permanece aberta assumiu: o aviso geral não deve repeti-lo. */
    var claimedNotice: String? by mutableStateOf(null)
        private set

    /** Falha da última gravação que não achou a tela que a pediu (giro no meio); ver [claimFailure]. */
    private var lastUndeliveredFailure: String? = null

    /** Aviso pós-gravação que não achou a tela que o pediu (giro no meio); ver [claimNotice]. */
    private var lastUndeliveredNotice: String? = null
    private var currentRunCommitted = false
    private var currentRunFailed = false
    private val lock = Any()
    private var activeTelaId: Any? = null
    private var activeFeedbackSink: ((String, FeedbackKind) -> Unit)? = null

    fun attach(telaId: Any, onFeedback: (String, FeedbackKind) -> Unit) {
        synchronized(lock) {
            activeTelaId = telaId
            activeFeedbackSink = onFeedback
        }
    }

    fun detach(telaId: Any) {
        synchronized(lock) {
            if (activeTelaId === telaId) {
                activeTelaId = null
                activeFeedbackSink = null
            }
        }
    }

    fun onBusyChange(active: Boolean) {
        synchronized(lock) {
            if (active) {
                currentRunCommitted = false
                currentRunFailed = false
                lastUndeliveredFailure = null
                lastUndeliveredNotice = null
                claimedFailure = null
                claimedNotice = null
                busy = true
            } else {
                if (!currentRunCommitted && !currentRunFailed) {
                    // Cancelada antes de gravar no banco: solta marcadores armados sem acusar erro.
                    failureSeq += 1
                }
                busy = false
            }
        }
    }

    /** Marca que a gravação já concluiu no banco, para o giro não confundir ressalva pós-gravação com falha nem atrasar o fechamento. */
    fun markCommitted() {
        synchronized(lock) {
            if (!currentRunCommitted) {
                currentRunCommitted = true
                commitSeq += 1
            }
        }
    }

    fun deliverFeedback(originTelaId: Any, message: String, kind: FeedbackKind) {
        val sink = synchronized(lock) {
            val isFailure = kind == FeedbackKind.ERROR || (kind == FeedbackKind.WARNING && !currentRunCommitted)
            if (isFailure) {
                if (!currentRunFailed) {
                    currentRunFailed = true
                    failureSeq += 1
                }
            } else if (!currentRunCommitted) {
                currentRunCommitted = true
                if (message.isNotEmpty()) commitSeq += 1
            }
            val currentSink = if (activeTelaId === originTelaId) activeFeedbackSink else null
            if (currentSink == null) {
                // Sucesso ou ressalva também espera a tela voltar: confirma o que foi feito e tira da frente um erro antigo (vazio só limpa).
                pendingFeedback = message to kind
                if (isFailure) {
                    lastUndeliveredFailure = message.ifEmpty { null }
                } else {
                    lastUndeliveredNotice = message.ifEmpty { null }
                }
            }
            currentSink
        }
        sink?.invoke(message, kind)
    }

    /**
     * A folha ou o diálogo que pediu a gravação foi recriado pelo giro e ela falhou: devolve a mensagem para aparecer dentro
     * dele e a tira do aviso geral, que ficaria escondido atrás. Uma vez só; nulo quando não há falha a mostrar.
     */
    fun claimFailure(): String? = synchronized(lock) {
        val message = lastUndeliveredFailure ?: return null
        lastUndeliveredFailure = null
        pendingFeedback = null
        claimedFailure = message
        message
    }

    /**
     * A folha que continua aberta após gravar foi recriada pelo giro: devolve o aviso pós-gravação para aparecer dentro dela
     * e o tira do aviso geral, que ficaria escondido atrás. Uma vez só; nulo quando não há aviso a mostrar.
     */
    fun claimNotice(): String? = synchronized(lock) {
        val message = lastUndeliveredNotice ?: return null
        lastUndeliveredNotice = null
        pendingFeedback = null
        claimedNotice = message
        message
    }

    fun consumePendingFeedback(): Pair<String, FeedbackKind>? = synchronized(lock) {
        val pending = pendingFeedback ?: return null
        pendingFeedback = null
        pending
    }

    fun clearPendingFeedback() {
        synchronized(lock) {
            pendingFeedback = null
        }
    }
}

internal class OperationalExecutionViewModel : ViewModel() {
    val state: OperationalExecutionState = OperationalExecutionState()
}

private val operationalExecutionViewModelFactory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass == OperationalExecutionViewModel::class.java) {
            return OperationalExecutionViewModel() as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: $modelClass")
    }
}

private fun Context.findComponentActivity(): ComponentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is ComponentActivity) return current
        val base = current.baseContext
        if (base === current) break
        current = base
    }
    return current as? ComponentActivity
}

@Composable
internal fun rememberOperationalExecutionState(): OperationalExecutionState {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    return remember(activity) {
        if (activity != null) {
            ViewModelProvider(activity, operationalExecutionViewModelFactory)[OperationalExecutionViewModel::class.java].state
        } else {
            OperationalExecutionState()
        }
    }
}

internal val LocalOperationalExecutionState = staticCompositionLocalOf<OperationalExecutionState?> { null }

/** `false` apenas no host antes de o Flow de configurações (`bot_settings`) emitir o fuso da loja pela primeira vez. */
internal val LocalStoreZoneLoaded = compositionLocalOf { true }
