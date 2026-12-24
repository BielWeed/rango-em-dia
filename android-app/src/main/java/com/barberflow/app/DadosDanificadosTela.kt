package com.barberflow.app

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BancoDanificado
import com.barberflow.app.data.DanoNoBanco
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.SaidaDoDano
import com.barberflow.app.instalacao.GuiaPrimaryStepButton
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.clearLocalDataAndStopRobotExtras
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val TITULO_DADOS_DANIFICADOS = "Os dados do aplicativo se danificaram"
internal const val MENSAGEM_FALHA_CONCLUIR = "Não deu para concluir. Tente de novo."
internal const val TEXTO_LIMPEZA_PENDENTE_RESTAURACAO =
    "A cópia foi restaurada; o que mudou depois dela se perdeu. Antes de ligar o robô, confira Instalação › Ligar o robô."
internal const val TEXTO_LIMPEZA_PENDENTE_ZERAR =
    "O aplicativo começou vazio. Antes de ligar o robô, confira Instalação › Ligar o robô."

internal data class LimpezaPendenteDoDano(
    val dano: DanoNoBanco,
    val titulo: String,
    val texto: String,
)

/**
 * A cópia restaurada por aqui também pode trazer uma chave Pix antiga. O aviso é do app, que só volta depois desta tela, às vezes num processo
 * novo: a lembrança fica no aparelho até ele ser dado. Só a lembrança; a chave é lida dos dados na hora.
 */
internal object ChaveRestaurada {
    private fun guardada(context: Context) = context.getSharedPreferences("chave_restaurada", Context.MODE_PRIVATE)

    // commit, e não apply: o processo pode acabar logo em seguida.
    fun lembrar(context: Context) { guardada(context).edit().putBoolean("conferir", true).commit() }

    suspend fun aviso(context: Context, db: AppDatabase): String? = withContext(Dispatchers.IO) {
        if (!guardada(context).getBoolean("conferir", false)) return@withContext null
        try {
            avisoDaChaveRestaurada(db.store().settings()?.pixKey).also { guardada(context).edit().remove("conferir").commit() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
}

/** Vale para o processo, não para a tela: girar o celular no meio não pode liberar "Começar do zero" sobre a cópia que está entrando. */
internal object EstadoSaidaDoDano {
    var emCurso by mutableStateOf(false)
    var falha by mutableStateOf<Pair<DanoNoBanco, String>?>(null)
    var limpezaPendente by mutableStateOf<LimpezaPendenteDoDano?>(null)

    fun limpar() {
        emCurso = false
        falha = null
        limpezaPendente = null
    }
}

/** Toma o lugar do app enquanto a marca de dano existir: só sai restaurando uma cópia ou começando do zero. */
@Composable
internal fun DadosDanificadosTela(
    db: AppDatabase,
    dano: DanoNoBanco,
    restaurar: suspend (Context, Uri) -> RestoreCompletion = { context, uri -> restaurarCopia(context, db, uri) },
    zerar: suspend (Context) -> RestoreCompletion = { context -> comecarDoZero(context, db, dano) },
) {
    val context = LocalContext.current.let { it.applicationContext ?: it }
    val scope = rememberCoroutineScope()
    val ocupado = EstadoSaidaDoDano.emCurso
    val aviso = EstadoSaidaDoDano.falha?.takeIf { BancoDanificado.mesmaMarca(dano, it.first) }?.second.orEmpty()
    val limpeza = EstadoSaidaDoDano.limpezaPendente?.takeIf { BancoDanificado.mesmaMarca(dano, it.dano) }
    var confirmar by rememberSaveable { mutableStateOf(false) }
    var horaDoAviso by rememberSaveable { mutableStateOf(dano.hora) }

    LaunchedEffect(dano.hora) {
        if (dano.hora != horaDoAviso) {
            horaDoAviso = dano.hora
            confirmar = false
        }
    }

    fun concluirSaida(vista: DanoNoBanco) {
        if (EstadoSaidaDoDano.emCurso) return
        EstadoSaidaDoDano.emCurso = true
        EstadoSaidaDoDano.falha = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    when (BancoDanificado.tirar(context, vista)) {
                        SaidaDoDano.LIBERADO -> {
                            EstadoSaidaDoDano.limpezaPendente = null
                            EstadoSaidaDoDano.falha = null
                        }
                        SaidaDoDano.MARCA_MANTIDA -> {
                            if (BancoDanificado.aindaNaMesmaMarca(context, vista)) {
                                EstadoSaidaDoDano.falha = vista to MENSAGEM_FALHA_CONCLUIR
                            } else {
                                EstadoSaidaDoDano.limpezaPendente = null
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    EstadoSaidaDoDano.falha = vista to MENSAGEM_FALHA_CONCLUIR
                } finally {
                    EstadoSaidaDoDano.emCurso = false
                }
            }
        }
    }

    // [trabalho] devolve se terminou com limpeza completa ou pendente; a marca só sai se ainda for a que estava na tela.
    fun sair(
        trabalho: suspend () -> RestoreCompletion,
        tituloLimpeza: String,
        textoLimpeza: String,
        falha: (Throwable?) -> String,
    ) {
        if (EstadoSaidaDoDano.emCurso) return
        EstadoSaidaDoDano.emCurso = true
        EstadoSaidaDoDano.falha = null
        val vista = dano
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    when (trabalho()) {
                        RestoreCompletion.COMPLETE -> {
                            when (BancoDanificado.tirar(context, vista)) {
                                SaidaDoDano.LIBERADO -> {
                                    EstadoSaidaDoDano.falha = null
                                    EstadoSaidaDoDano.limpezaPendente = null
                                }
                                SaidaDoDano.MARCA_MANTIDA -> {
                                    if (BancoDanificado.aindaNaMesmaMarca(context, vista)) {
                                        EstadoSaidaDoDano.falha = vista to MENSAGEM_FALHA_CONCLUIR
                                    }
                                }
                            }
                        }
                        RestoreCompletion.PREFERENCES_CLEANUP_PENDING -> {
                            if (BancoDanificado.aindaNaMesmaMarca(context, vista)) {
                                EstadoSaidaDoDano.limpezaPendente = LimpezaPendenteDoDano(vista, tituloLimpeza, textoLimpeza)
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (erro: Throwable) {
                    EstadoSaidaDoDano.falha = vista to falha(erro)
                } finally {
                    EstadoSaidaDoDano.emCurso = false
                }
            }
        }
    }

    val escolherCopia = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            sair(
                trabalho = { restaurar(context, uri) },
                tituloLimpeza = "Dados restaurados",
                textoLimpeza = TEXTO_LIMPEZA_PENDENTE_RESTAURACAO,
                falha = ::falhaAoRestaurar,
            )
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (limpeza != null) {
                Text(
                    limpeza.titulo,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    limpeza.texto,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
                if (ocupado) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (aviso.isNotEmpty()) {
                    Text(
                        aviso,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
                GuiaPrimaryStepButton(
                    label = "Continuar",
                    onClick = { concluirSaida(dano) },
                    enabled = !ocupado,
                )
            } else {
                Text(
                    TITULO_DADOS_DANIFICADOS,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                val explicacao = if (dano.guardado) {
                    "O robô foi desligado para não responder sem o cardápio e os pedidos.\n\n" +
                        "Se você tem uma cópia salva, toque em Restaurar uma cópia: o que mudou depois dela se perde. " +
                        "Se não tem, toque em Começar do zero. Depois ligue o robô de novo em Instalação."
                } else {
                    "O robô foi desligado e nada foi apagado. O celular pode estar sem espaço: libere espaço antes de continuar.\n\n" +
                        "Se você tem uma cópia salva, toque em Restaurar uma cópia: o que mudou depois dela se perde. " +
                        "Se não tem, toque em Começar do zero. Depois ligue o robô de novo em Instalação."
                }
                Text(
                    explicacao,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                if (ocupado) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (aviso.isNotEmpty()) {
                    Text(
                        aviso,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
                GuiaPrimaryStepButton(
                    label = "Restaurar uma cópia",
                    onClick = { escolherCopia.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    enabled = !ocupado,
                )
                OutlinedButton(
                    onClick = { confirmar = true },
                    enabled = !ocupado,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) { Text("Começar do zero") }
            }
        }
    }

    if (confirmar && !ocupado && limpeza == null) {
        val textoConfirmacao = if (dano.guardado) {
            "Os pedidos, o cardápio, os clientes, as configurações da casa e os contatos bloqueados começam vazios. O arquivo danificado continua guardado por até 30 dias."
        } else {
            "Os pedidos, o cardápio, os clientes, as configurações da casa e os contatos bloqueados começam vazios. Se já houver espaço livre, o arquivo danificado será guardado antes."
        }
        AlertDialog(
            onDismissRequest = { if (!ocupado) confirmar = false },
            title = { Text("Começar do zero?") },
            text = { Text(textoConfirmacao) },
            confirmButton = {
                TextButton(
                    enabled = !ocupado,
                    onClick = {
                        confirmar = false
                        sair(
                            trabalho = { zerar(context) },
                            tituloLimpeza = "Dados apagados",
                            textoLimpeza = TEXTO_LIMPEZA_PENDENTE_ZERAR,
                            falha = { "Não deu para começar do zero. Tente de novo." },
                        )
                    },
                ) { Text("Sim, começar do zero") }
            },
            dismissButton = {
                TextButton(enabled = !ocupado, onClick = { confirmar = false }) { Text("Voltar") }
            },
        )
    }
}

/** Sem falar em dados preservados (não há o que preservar aqui) nem em termo técnico. */
private fun falhaAoRestaurar(erro: Throwable?): String =
    (erro as? BackupValidationException)?.takeIf { it.error != BackupValidationError.CORRUPTED_DATA }?.userMessage
        ?.replace(" Nada foi alterado.", "")
        ?: "Não deu para restaurar essa cópia. Tente de novo ou escolha outra."

private suspend fun restaurarCopia(context: Context, db: AppDatabase, uri: Uri): RestoreCompletion =
    restoreBackupFromUri(context, db, uri, clearPreferences = {
        clearLocalDataAndStopRobotExtras(context) { MessagingSettings(context).clearLocalData() }
    }).also { ChaveRestaurada.lembrar(context) }

internal suspend fun comecarDoZero(context: Context, db: AppDatabase, vista: DanoNoBanco): RestoreCompletion {
    var apagou = false
    val saida = DataMaintenanceLock.withMaintenance {
        if (!BancoDanificado.aindaNaMesmaMarca(context, vista)) {
            DataMaintenanceLock.markDatabaseUntouched()
            return@withMaintenance RestoreCompletion.COMPLETE
        }
        val robo = MessagingSettings(context)
        val pausa = MaintenancePause(robo)
        eraseAllLocalData(
            pauseBeforeWrite = pausa::pause,
            undoPauseOnFailure = pausa::undo,
            erase = { LocalDataTransfer(db, context = context).erase(context, manterGuardados = true) },
            clearPreferences = { clearLocalDataAndStopRobotExtras(context) { robo.clearLocalData() } },
        ).also { apagou = true }
    }
    // Vazio, comporta-se como aparelho novo. Fora da trava, que a adoção do fuso exige livre, e sem nunca virar falha.
    if (apagou) {
        try {
            initializeStoreTimezoneIfEmpty(db)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }
    return saida
}
