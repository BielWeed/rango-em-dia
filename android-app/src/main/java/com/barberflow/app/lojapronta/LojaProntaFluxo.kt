package com.barberflow.app.lojapronta

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.barberflow.app.BackupValidationError
import com.barberflow.app.BackupValidationException
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.OperationalExecutionState
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BancoDanificado
import com.barberflow.app.restoreBackupFromCopia
import com.barberflow.app.ui.FeedbackKind
import com.barberflow.app.ui.feedbackErrorMessage
import com.barberflow.app.ui.finishDespiteRotation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface TelaDaLoja {
    data object Carregando : TelaDaLoja
    data object Comeco : TelaDaLoja
    data object ComoAbrir : TelaDaLoja
    data class Resumo(val resumo: ResumoDaLoja) : TelaDaLoja
    data class NaoAbriu(val texto: String) : TelaDaLoja
    data object JaTemLoja : TelaDaLoja
    data class Conferir(val passo: PassoDaConferencia) : TelaDaLoja
    data class Sair(val para: Saida) : TelaDaLoja
}

internal enum class Saida { CARDAPIO, ATIVACAO, ROBO, APP }

private class CelularEmUso : Exception()

internal const val ARQUIVO_NAO_ABRIU = "Pode ser o arquivo errado ou ter chegado com defeito. Nada mudou no aplicativo."
internal const val NAO_GRAVOU = "Não deu para salvar. Nada mudou no aplicativo. Tente de novo."

/** A mensagem própria, quando ela diz mais do que "não abriu". */
internal fun textoDoErro(erro: BackupValidationError): String = when (erro) {
    BackupValidationError.NEWER_APP_VERSION ->
        "Este arquivo foi feito numa versão mais nova. Atualize o Rango em Dia e abra de novo. Nada mudou no aplicativo."
    BackupValidationError.OUT_OF_MEMORY ->
        "Faltou memória no celular. Feche outros aplicativos e tente de novo. Nada mudou no aplicativo."
    else -> ARQUIVO_NAO_ABRIU
}

/** Receber a loja pronta: abrir, mostrar, gravar só no "Sim" e conferir. Sobrevive ao giro da tela. */
internal class LojaProntaFluxo(private val app: Context, val db: AppDatabase) : ViewModel() {
    private val conferencia = ConferenciaDaLoja(app)
    private val recebido = ArquivoRecebido(app, RECEBIDA)
    private var iniciado = false

    /** O arquivo que chegou com outro ainda abrindo: vale o último, assim que o de agora terminar. */
    private var depois: (() -> Unit)? = null

    /** Quem conta à folha refeita pelo giro se a gravação que ela pediu deu certo. */
    val execucao = OperationalExecutionState()

    var tela by mutableStateOf<TelaDaLoja>(TelaDaLoja.Carregando)
        private set
    var ocupado by mutableStateOf(false)
        private set
    var aviso by mutableStateOf("")

    /** A folha de edição aberta sobre o passo. Mora aqui: girar a tela enquanto grava não pode deixá-la aberta como se não tivesse salvo. */
    var editando by mutableStateOf("")
        private set

    fun editar(qual: String) {
        aviso = ""
        editando = qual
    }

    /** [recriada]: a mesma tela que o Android refez; o arquivo do intent já foi tratado e o que vale é a conferência que ficou. */
    fun iniciar(intent: Intent?, recriada: Boolean) {
        if (iniciado) return
        iniciado = true
        receber(intent, recriada)
    }

    fun receber(intent: Intent?, recriada: Boolean = false) {
        if (ocupado) {
            depois = { receber(intent, recriada) }
            return
        }
        // Reaberto pela lista de aplicativos recentes, o Android repete o toque antigo no arquivo: ele já foi tratado.
        val repetido = ((intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        val novo = intent.takeUnless { repetido && !recriada }
        val uri = arquivoDoIntent(novo)
        val veioDeFora = novo?.action == Intent.ACTION_VIEW || novo?.action == Intent.ACTION_SEND
        trabalhar {
            withContext(Dispatchers.IO) {
                limparSobrasDaLoja(app)
                esquecerConferenciaSemLoja(app, db)
            }
            val vazia = vazia()
            val pendente = conferencia.pendente()
            when {
                danificado() -> tela = TelaDaLoja.Sair(Saida.APP)
                uri != null && !(recriada && pendente) -> abrirAgora(uri)
                pendente -> tela = TelaDaLoja.Conferir(conferencia.faltam().first())
                vazia -> tela = if (veioDeFora) TelaDaLoja.NaoAbriu(ARQUIVO_NAO_ABRIU) else TelaDaLoja.Comeco
                else -> tela = TelaDaLoja.Sair(Saida.APP)
            }
        }
    }

    fun abrir(uri: Uri) {
        if (ocupado) depois = { abrir(uri) } else trabalhar { abrirAgora(uri) }
    }

    private suspend fun abrirAgora(uri: Uri) {
        tela = TelaDaLoja.Carregando
        // Antes de ler: numa casa em uso o arquivo nem é copiado.
        if (!vazia()) {
            tela = TelaDaLoja.JaTemLoja
            return
        }
        var abriu = false
        tela = try {
            recebido.guardar(uri)
            val resumo = withContext(Dispatchers.IO) {
                resumoDaLoja(recebido.arquivo.inputStream().use { LocalDataTransfer(db, context = app).validateBackupStream(it) })
            }
            abriu = resumo != null
            resumo?.let { TelaDaLoja.Resumo(it) } ?: TelaDaLoja.NaoAbriu(ARQUIVO_NAO_ABRIU)
        } catch (erro: BackupValidationException) {
            TelaDaLoja.NaoAbriu(textoDoErro(erro.error))
        } finally {
            if (!abriu) recebido.apagar()
        }
    }

    fun eOMeu() = trabalhar {
        try {
            restoreBackupFromCopia(
                context = app,
                db = db,
                uri = Uri.EMPTY,
                openInputStream = { _, _ -> recebido.arquivo.inputStream() },
                exigirConferencia = true,
                // De novo, já com o robô parado: um cliente pode ter chegado enquanto a dona lia o resumo.
                antesDeTrocar = { if (!vazia()) throw CelularEmUso() },
            )
            recebido.apagar()
            tela = TelaDaLoja.Conferir(PassoDaConferencia.HORARIO)
        } catch (_: CelularEmUso) {
            recebido.apagar()
            tela = TelaDaLoja.JaTemLoja
        } catch (erro: BackupValidationException) {
            recebido.apagar()
            tela = TelaDaLoja.NaoAbriu(textoDoErro(erro.error))
        }
    }

    fun naoEOMeu() {
        if (ocupado) return
        recebido.apagar()
        mostrar(TelaDaLoja.ComoAbrir)
    }

    fun mostrar(nova: TelaDaLoja) {
        if (ocupado) return
        editar("")
        tela = nova
    }

    /** O banco não se deixa ler: quem trata disso é a tela principal. */
    fun bancoFalhou() {
        tela = TelaDaLoja.Sair(Saida.APP)
    }

    /** Fechou de vez: a cópia recebida pode levar clientes e não fica no celular. */
    override fun onCleared() = recebido.apagar()

    fun vouCadastrar() {
        if (ocupado) return
        recebido.apagar()
        conferencia.vaiCadastrar = true
        mostrar(TelaDaLoja.Sair(Saida.CARDAPIO))
    }

    fun confirmar(passo: PassoDaConferencia, antes: suspend () -> Unit = {}) = trabalhar {
        antes()
        withContext(Dispatchers.IO) { conferencia.confirmar(passo) }
        // Quem voltou um passo e confirmou de novo segue na ordem.
        val seguinte = PassoDaConferencia.entries.getOrNull(passo.ordinal + 1)
        tela = when {
            seguinte != null -> TelaDaLoja.Conferir(seguinte)
            conferencia.pendente() -> TelaDaLoja.Conferir(conferencia.faltam().first())
            else -> TelaDaLoja.Sair(if (ativado()) Saida.ROBO else Saida.ATIVACAO)
        }
    }

    /** Grava o que mudou numa tela de edição. O erro volta para a folha, que continua aberta com o que foi digitado. */
    fun salvar(aoFalhar: (String) -> Unit = { aviso = it }, aoGravar: () -> Unit = {}, gravar: suspend () -> Unit) {
        if (ocupado) return
        ocupado = true
        execucao.onBusyChange(true)
        aviso = ""
        viewModelScope.launch {
            val falha = try {
                finishDespiteRotation { gravar() }
                null
            } catch (cancelado: CancellationException) {
                throw cancelado
            } catch (erro: Exception) {
                feedbackErrorMessage(erro)
            } finally {
                ocupado = false
            }
            // Primeiro a folha que pediu; se o giro a refez, é a nova que lê o resultado em [execucao].
            if (falha == null) {
                execucao.markCommitted()
                aoGravar()
            } else {
                execucao.deliverFeedback(this@LojaProntaFluxo, falha, FeedbackKind.ERROR)
                aoFalhar(falha)
            }
            execucao.onBusyChange(false)
            seguir()
        }
    }

    private fun trabalhar(bloco: suspend () -> Unit) {
        if (ocupado) return
        ocupado = true
        aviso = ""
        viewModelScope.launch {
            try {
                bloco()
            } catch (cancelado: CancellationException) {
                throw cancelado
            } catch (erro: Exception) {
                Log.w("LojaPronta", "falhou: ${erro.javaClass.simpleName}")
                if (tela == TelaDaLoja.Carregando) tela = TelaDaLoja.NaoAbriu(ARQUIVO_NAO_ABRIU) else aviso = NAO_GRAVOU
            } finally {
                ocupado = false
            }
            seguir()
        }
    }

    private fun seguir() {
        val proximo = depois ?: return
        depois = null
        proximo()
    }

    private suspend fun vazia() = withContext(Dispatchers.IO) { casaVazia(app, db) }

    /** Lido depois de abrir o banco: é a abertura que descobre o dano. */
    private fun danificado() = BancoDanificado.observar(app).value != null

    private suspend fun ativado(): Boolean = withContext(Dispatchers.IO) {
        try {
            ActivationRuntime.get(app).also { it.initialize() }.view().automationAllowed
        } catch (cancelado: CancellationException) {
            throw cancelado
        } catch (_: Exception) {
            false
        }
    }
}
