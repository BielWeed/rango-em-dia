package com.barberflow.app

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.barberflow.app.data.withContextExactVm
import com.barberflow.app.instalacao.GuiaPrimaryStepButton
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RobotWatchState
import com.barberflow.app.messaging.clearLocalDataAndStopRobotExtras
import com.barberflow.app.ui.DialogoConfirmarApagar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

internal const val TITULO_DADOS_DANIFICADOS = "Os dados do aplicativo se danificaram"
internal const val MENSAGEM_FALHA_CONCLUIR = "Não deu para concluir. Tente de novo."
internal const val TEXTO_LIMPEZA_PENDENTE_RESTAURACAO =
    "A cópia foi restaurada; o que mudou depois dela se perdeu. Antes de ligar o robô, confira Ajustes › Não está respondendo?."
internal const val TEXTO_LIMPEZA_PENDENTE_ZERAR =
    "O aplicativo começou vazio. Antes de ligar o robô, confira Ajustes › Não está respondendo?."

private val reconciliacaoDanoMutex = Mutex()

private data class ResultadoTrabalhoDano(
    val completion: RestoreCompletion,
    val origemReal: Boolean,
    val codigoSabor: Long,
    val cutoffOk: Boolean,
    val robotPrefsOk: Boolean,
)

private fun codigoCopiaLimpezaDeSentinela(codigo: Long): Long = when (codigo) {
    BancoDanificado.SENTINELA_ERASE -> CopiaLimpezaPendente.SENTINELA_ERASE
    else -> CopiaLimpezaPendente.SENTINELA_RESTORE
}

private fun mensagemFalhaAoTirar(ehErase: Boolean): String = if (ehErase) {
    "Os dados foram apagados, mas não deu para tirar este aviso do celular. Tente de novo."
} else {
    "Os dados foram restaurados, mas não deu para tirar este aviso do celular. Tente de novo."
}

private fun lerSentinelaRecuperacao(db: AppDatabase, chave: String): Long? = try {
    db.openHelper.readableDatabase.query(
        "SELECT receivedAt FROM inbound_events WHERE eventKey = ?",
        arrayOf<Any>(chave),
    ).use { cursor ->
        if (cursor.moveToFirst()) cursor.getLong(0) else null
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (vm: VirtualMachineError) {
    throw vm
} catch (_: Throwable) {
    null
}

private fun apagarSentinelaRecuperacao(db: AppDatabase, chave: String) {
    try {
        db.openHelper.writableDatabase.execSQL(
            "DELETE FROM inbound_events WHERE eventKey = ?",
            arrayOf<Any>(chave),
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (vm: VirtualMachineError) {
        throw vm
    } catch (error: Throwable) {
        Log.w("DadosDanificadosTela", "apagarSentinelaRecuperacao falhou: ${error.javaClass.simpleName.ifBlank { "Throwable" }}")
    }
}

/**
 * Grava de forma atômica apenas as chaves granulares `copia_limpeza:*` que falharam (sem `CHAVE_DANIFICADOS`,
 * preservando `manterGuardados = true`). Em `reconciliarRecuperacaoConcluida`, também apaga chaves antigas
 * cujos passos agora tiveram sucesso. Devolve `false` se havia pendência nova e a gravação no banco falhou.
 */
private fun sincronizarPendenciasCopia(
    db: AppDatabase,
    codigoSabor: Long,
    cutoffOk: Boolean,
    robotPrefsOk: Boolean,
    limparSucessos: Boolean,
): Boolean {
    val temPendencia = !cutoffOk || !robotPrefsOk
    if (!temPendencia && !limparSucessos) return true
    val sabor = if (codigoSabor == CopiaLimpezaPendente.SENTINELA_ERASE) {
        CopiaLimpezaPendente.SENTINELA_ERASE
    } else {
        CopiaLimpezaPendente.SENTINELA_RESTORE
    }
    return try {
        val writable = db.openHelper.writableDatabase
        writable.beginTransaction()
        try {
            if (!cutoffOk) {
                writable.execSQL(
                    "INSERT OR REPLACE INTO inbound_events(eventKey, receivedAt) VALUES (?, ?)",
                    arrayOf<Any>(CopiaLimpezaPendente.CHAVE_CUTOFF, sabor),
                )
            } else if (limparSucessos) {
                writable.execSQL(
                    "DELETE FROM inbound_events WHERE eventKey = ?",
                    arrayOf<Any>(CopiaLimpezaPendente.CHAVE_CUTOFF),
                )
            }
            if (!robotPrefsOk) {
                writable.execSQL(
                    "INSERT OR REPLACE INTO inbound_events(eventKey, receivedAt) VALUES (?, ?)",
                    arrayOf<Any>(CopiaLimpezaPendente.CHAVE_ROBO, sabor),
                )
            } else if (limparSucessos) {
                writable.execSQL(
                    "DELETE FROM inbound_events WHERE eventKey = ?",
                    arrayOf<Any>(CopiaLimpezaPendente.CHAVE_ROBO),
                )
            }
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (vm: VirtualMachineError) {
        throw vm
    } catch (error: Throwable) {
        Log.w("DadosDanificadosTela", "sincronizarPendenciasCopia falhou: ${error.javaClass.simpleName.ifBlank { "Throwable" }}")
        !temPendencia
    }
}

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

    suspend fun aviso(context: Context, db: AppDatabase): String? = withContextExactVm(Dispatchers.IO) {
        if (!guardada(context).getBoolean("conferir", false)) return@withContextExactVm null
        try {
            avisoDaChaveRestaurada(db.store().settings()?.pixKey).also { guardada(context).edit().remove("conferir").commit() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (vm: VirtualMachineError) {
            throw vm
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
    restaurar: (suspend (Context, Uri) -> RestoreCompletion)? = null,
    zerar: (suspend (Context) -> RestoreCompletion)? = null,
) {
    val context = LocalContext.current.let { it.applicationContext ?: it }
    val scope = rememberCoroutineScope()
    val ocupado = EstadoSaidaDoDano.emCurso
    BackHandler(enabled = ocupado) {}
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

    LaunchedEffect(dano) {
        if (EstadoSaidaDoDano.emCurso || !BancoDanificado.temRecuperacaoEmCurso(context, dano)) {
            return@LaunchedEffect
        }
        try {
            val erroAoTirar = withContextExactVm(NonCancellable + Dispatchers.IO) {
                reconciliarRecuperacaoConcluida(context, db, dano)
            }
            if (erroAoTirar != null && BancoDanificado.observar(context).value == dano) {
                EstadoSaidaDoDano.falha = dano to erroAoTirar
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (vm: VirtualMachineError) {
            throw vm
        } catch (_: Throwable) {
            if (BancoDanificado.observar(context).value == dano) {
                EstadoSaidaDoDano.falha = dano to MENSAGEM_FALHA_CONCLUIR
            }
        }
    }

    fun concluirSaida(vista: DanoNoBanco) {
        if (EstadoSaidaDoDano.emCurso) return
        EstadoSaidaDoDano.emCurso = true
        EstadoSaidaDoDano.falha = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContextExactVm(NonCancellable + Dispatchers.IO) {
                try {
                    val chave = BancoDanificado.chaveSentinelaRecuperacao(vista)
                    when (BancoDanificado.tirar(context, vista, aposLimpar = { apagarSentinelaRecuperacao(db, chave) })) {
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
                } catch (vm: VirtualMachineError) {
                    throw vm
                } catch (_: Throwable) {
                    EstadoSaidaDoDano.falha = vista to MENSAGEM_FALHA_CONCLUIR
                } finally {
                    EstadoSaidaDoDano.emCurso = false
                }
            }
        }
    }

    // [trabalho] devolve o resultado detalhado; a marca só sai se ainda for a que estava na tela.
    fun sair(
        trabalho: suspend (DanoNoBanco) -> ResultadoTrabalhoDano,
        avisoLimpezaPendente: String,
        tituloLimpeza: String,
        textoLimpeza: String,
        falha: (Throwable?) -> String,
        falhaAoTirarMarca: String,
    ) {
        if (EstadoSaidaDoDano.emCurso) return
        EstadoSaidaDoDano.emCurso = true
        EstadoSaidaDoDano.falha = null
        val vista = dano
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContextExactVm(NonCancellable + Dispatchers.IO) {
                    val vistaAtual = BancoDanificado.prepararRecuperacao(context, db, vista)
                    if (!BancoDanificado.marcarRecuperacaoEmCurso(context, vistaAtual)) {
                        if (BancoDanificado.observar(context).value == vistaAtual) {
                            EstadoSaidaDoDano.falha = vistaAtual to falha(null)
                        }
                        return@withContextExactVm
                    }
                    try {
                        val resultadoTrabalho = trabalho(vistaAtual)
                        val temPendencia = resultadoTrabalho.completion == RestoreCompletion.PREFERENCES_CLEANUP_PENDING
                        val aindaEmRecuperacao = BancoDanificado.temRecuperacaoEmCurso(context, vistaAtual)
                        val pendenciasPersistidas = if (temPendencia && resultadoTrabalho.origemReal && aindaEmRecuperacao) {
                            sincronizarPendenciasCopia(
                                db = db,
                                codigoSabor = resultadoTrabalho.codigoSabor,
                                cutoffOk = resultadoTrabalho.cutoffOk,
                                robotPrefsOk = resultadoTrabalho.robotPrefsOk,
                                limparSucessos = false,
                            )
                        } else {
                            true
                        }
                        val avisoPersistido = if (temPendencia) {
                            AvisoLimpezaPosDano.guardar(context, avisoLimpezaPendente)
                        } else {
                            AvisoLimpezaPosDano.limpar(context)
                        }
                        val precisaReabrir = BancoDanificado.precisaReabrirAoTirar()
                        if (!pendenciasPersistidas || (precisaReabrir && temPendencia && !avisoPersistido)) {
                            if (BancoDanificado.observar(context).value == vistaAtual) {
                                EstadoSaidaDoDano.falha = vistaAtual to falhaAoTirarMarca
                            }
                            return@withContextExactVm
                        }
                        if (avisoPersistido) {
                            BancoDanificado.marcarPosTrabalhoConcluido(context, vistaAtual)
                        }
                        if (temPendencia) {
                            if (BancoDanificado.aindaNaMesmaMarca(context, vistaAtual)) {
                                EstadoSaidaDoDano.limpezaPendente = LimpezaPendenteDoDano(vistaAtual, tituloLimpeza, textoLimpeza)
                            }
                        } else {
                            val chave = BancoDanificado.chaveSentinelaRecuperacao(vistaAtual)
                            when (BancoDanificado.tirar(context, vistaAtual, aposLimpar = { apagarSentinelaRecuperacao(db, chave) })) {
                                SaidaDoDano.LIBERADO -> {
                                    EstadoSaidaDoDano.falha = null
                                    EstadoSaidaDoDano.limpezaPendente = null
                                }
                                SaidaDoDano.MARCA_MANTIDA -> {
                                    if (BancoDanificado.aindaNaMesmaMarca(context, vistaAtual)) {
                                        EstadoSaidaDoDano.falha = vistaAtual to MENSAGEM_FALHA_CONCLUIR
                                    }
                                }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (vm: VirtualMachineError) {
                        throw vm
                    } catch (erro: Throwable) {
                        val chave = BancoDanificado.chaveSentinelaRecuperacao(vistaAtual)
                        if (lerSentinelaRecuperacao(db, chave) == null) {
                            BancoDanificado.limparRecuperacaoEmCurso(context, vistaAtual)
                        }
                        EstadoSaidaDoDano.falha = vistaAtual to falha(erro)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (vm: VirtualMachineError) {
                throw vm
            } catch (erro: Throwable) {
                EstadoSaidaDoDano.falha = vista to falha(erro)
            } finally {
                EstadoSaidaDoDano.emCurso = false
            }
        }
    }

    val escolherCopia = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            sair(
                trabalho = { vistaAtual ->
                    if (restaurar != null) {
                        ResultadoTrabalhoDano(
                            completion = restaurar(context, uri),
                            origemReal = false,
                            codigoSabor = CopiaLimpezaPendente.SENTINELA_RESTORE,
                            cutoffOk = true,
                            robotPrefsOk = true,
                        )
                    } else {
                        restaurarCopia(context, db, uri, vistaAtual)
                    }
                },
                avisoLimpezaPendente = RESTORE_PREFERENCES_CLEANUP_NOTICE,
                tituloLimpeza = "Dados restaurados",
                textoLimpeza = TEXTO_LIMPEZA_PENDENTE_RESTAURACAO,
                falha = ::falhaAoRestaurar,
                falhaAoTirarMarca = mensagemFalhaAoTirar(ehErase = false),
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
                        "Se não tem, toque em Começar do zero. Depois ligue o robô de novo em Ajustes."
                } else {
                    "O robô foi desligado e nada foi apagado. O celular pode estar sem espaço: libere espaço antes de continuar.\n\n" +
                        "Se você tem uma cópia salva, toque em Restaurar uma cópia: o que mudou depois dela se perde. " +
                        "Se não tem, toque em Começar do zero. Depois ligue o robô de novo em Ajustes."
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
        DialogoConfirmarApagar(
            titulo = "Começar do zero?",
            texto = textoConfirmacao,
            botao = "Sim, começar do zero",
            habilitado = !ocupado,
            onCancelar = { confirmar = false },
            onConfirmar = {
                confirmar = false
                sair(
                    trabalho = { vistaAtual ->
                        if (zerar != null) {
                            ResultadoTrabalhoDano(
                                completion = zerar(context),
                                origemReal = false,
                                codigoSabor = CopiaLimpezaPendente.SENTINELA_ERASE,
                                cutoffOk = true,
                                robotPrefsOk = true,
                            )
                        } else {
                            comecarDoZeroDetalhado(context, db, vistaAtual)
                        }
                    },
                    avisoLimpezaPendente = ERASE_PREFERENCES_CLEANUP_NOTICE,
                    tituloLimpeza = "Dados apagados",
                    textoLimpeza = TEXTO_LIMPEZA_PENDENTE_ZERAR,
                    falha = { "Não deu para começar do zero. Tente de novo." },
                    falhaAoTirarMarca = mensagemFalhaAoTirar(ehErase = true),
                )
            },
            cancelar = "Voltar",
        )
    }
}

/** Sem falar em dados preservados (não há o que preservar aqui) nem em termo técnico. */
private fun falhaAoRestaurar(erro: Throwable?): String =
    (erro as? BackupValidationException)?.takeIf { it.error != BackupValidationError.CORRUPTED_DATA }?.userMessage
        ?.replace(" Nada foi alterado.", "")
        ?: "Não deu para restaurar essa cópia. Tente de novo ou escolha outra."

internal suspend fun reconciliarRecuperacaoConcluida(
    context: Context,
    db: AppDatabase,
    dano: DanoNoBanco,
): String? = reconciliacaoDanoMutex.withLock {
    val appContext = context.applicationContext ?: context
    if (!BancoDanificado.temRecuperacaoEmCurso(appContext, dano)) return@withLock null
    val chave = BancoDanificado.chaveSentinelaRecuperacao(dano)
    val codigo = lerSentinelaRecuperacao(db, chave) ?: run {
        BancoDanificado.limparRecuperacaoEmCurso(appContext, dano)
        return@withLock null
    }
    val ehErase = codigo == BancoDanificado.SENTINELA_ERASE
    if (!BancoDanificado.posTrabalhoConcluido(appContext, dano)) {
        val cutoffOk = try {
            RobotWatchState(appContext).recordOwnSpeechCutoff(System.currentTimeMillis().coerceAtLeast(0L))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (vm: VirtualMachineError) {
            throw vm
        } catch (_: Throwable) {
            false
        }
        val robotPrefsOk = try {
            clearLocalDataAndStopRobotExtras(appContext) { MessagingSettings(appContext).clearLocalData() }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (vm: VirtualMachineError) {
            throw vm
        } catch (_: Throwable) {
            false
        }
        if (ehErase) {
            try {
                initializeStoreTimezoneIfEmpty(db)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (vm: VirtualMachineError) {
                throw vm
            } catch (_: Exception) {
                // Melhor esforço: o banco já está vazio.
            }
        }
        if (!BancoDanificado.temRecuperacaoEmCurso(appContext, dano)) return@withLock null
        val temPendencia = !(cutoffOk && robotPrefsOk)
        val pendenciasPersistidas = sincronizarPendenciasCopia(
            db = db,
            codigoSabor = codigoCopiaLimpezaDeSentinela(codigo),
            cutoffOk = cutoffOk,
            robotPrefsOk = robotPrefsOk,
            limparSucessos = true,
        )
        val avisoPendente = if (ehErase) ERASE_PREFERENCES_CLEANUP_NOTICE else RESTORE_PREFERENCES_CLEANUP_NOTICE
        val avisoPersistido = if (!temPendencia) {
            AvisoLimpezaPosDano.limpar(appContext)
        } else {
            AvisoLimpezaPosDano.guardar(appContext, avisoPendente)
        }
        val precisaReabrir = BancoDanificado.precisaReabrirAoTirar()
        if (!pendenciasPersistidas || (precisaReabrir && temPendencia && !avisoPersistido)) {
            return@withLock if (BancoDanificado.observar(appContext).value == dano) {
                mensagemFalhaAoTirar(ehErase)
            } else {
                null
            }
        }
        if (avisoPersistido) {
            BancoDanificado.marcarPosTrabalhoConcluido(appContext, dano)
        }
    }
    val tirou = BancoDanificado.tirar(appContext, dano, aposLimpar = {
        apagarSentinelaRecuperacao(db, chave)
    }) == SaidaDoDano.LIBERADO
    if (tirou) {
        null
    } else if (BancoDanificado.observar(appContext).value == dano) {
        mensagemFalhaAoTirar(ehErase)
    } else {
        null
    }
}

private suspend fun restaurarCopia(
    context: Context,
    db: AppDatabase,
    uri: Uri,
    vistaAtual: DanoNoBanco,
): ResultadoTrabalhoDano {
    val cutoffOk = AtomicBoolean(true)
    val robotPrefsOk = AtomicBoolean(true)
    val completion = restoreBackupFromUri(
        context = context,
        db = db,
        uri = uri,
        restoreValidated = { validated ->
            LocalDataTransfer(db, context = context.applicationContext ?: context).restoreValidated(
                validated = validated,
                beforeTransactionCommit = {
                    BancoDanificado.gravarSentinelaSeRecuperando(
                        context = context,
                        db = db,
                        vista = vistaAtual,
                        codigo = BancoDanificado.SENTINELA_RESTORE,
                    )
                },
                onCleanupOutcome = { cutoff ->
                    cutoffOk.set(cutoff)
                },
            )
        },
        clearPreferences = {
            try {
                clearLocalDataAndStopRobotExtras(context) { MessagingSettings(context).clearLocalData() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                robotPrefsOk.set(false)
                throw error
            }
        },
    ).also { ChaveRestaurada.lembrar(context) }
    return ResultadoTrabalhoDano(
        completion = completion,
        origemReal = true,
        codigoSabor = CopiaLimpezaPendente.SENTINELA_RESTORE,
        cutoffOk = cutoffOk.get(),
        robotPrefsOk = robotPrefsOk.get(),
    )
}

internal suspend fun comecarDoZero(context: Context, db: AppDatabase, vista: DanoNoBanco): RestoreCompletion =
    comecarDoZeroDetalhado(context, db, vista).completion

private suspend fun comecarDoZeroDetalhado(
    context: Context,
    db: AppDatabase,
    vista: DanoNoBanco,
): ResultadoTrabalhoDano {
    var apagou = false
    val cutoffOk = AtomicBoolean(true)
    val robotPrefsOk = AtomicBoolean(true)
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
            erase = {
                LocalDataTransfer(db, context = context).erase(
                    context = context,
                    manterGuardados = true,
                    beforeTransactionCommit = {
                        BancoDanificado.gravarSentinelaSeRecuperando(
                            context = context,
                            db = db,
                            vista = vista,
                            codigo = BancoDanificado.SENTINELA_ERASE,
                        )
                    },
                    onCleanupOutcome = { cutoff ->
                        cutoffOk.set(cutoff)
                    },
                )
            },
            clearPreferences = {
                try {
                    clearLocalDataAndStopRobotExtras(context) { robo.clearLocalData() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    robotPrefsOk.set(false)
                    throw error
                }
            },
        ).also { apagou = true }
    }
    // Vazio, comporta-se como aparelho novo. Fora da trava, que a adoção do fuso exige livre, e sem nunca virar falha.
    if (apagou) {
        try {
            initializeStoreTimezoneIfEmpty(db)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (vm: VirtualMachineError) {
            throw vm
        } catch (_: Exception) {
        }
    }
    return ResultadoTrabalhoDano(
        completion = saida,
        origemReal = true,
        codigoSabor = CopiaLimpezaPendente.SENTINELA_ERASE,
        cutoffOk = cutoffOk.get(),
        robotPrefsOk = robotPrefsOk.get(),
    )
}
