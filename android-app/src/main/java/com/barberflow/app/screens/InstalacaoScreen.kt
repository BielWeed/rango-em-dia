package com.barberflow.app.screens

import android.net.Uri
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.activation.ActivationPanel
import com.barberflow.app.activation.ActivationUiAttemptState
import com.barberflow.app.adega.ui.AdegaOnboarding
import com.barberflow.app.adega.ui.lembrarOQueFaltaNaCasa
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.ChecklistItemRow
import com.barberflow.app.instalacao.CopiaPanel
import com.barberflow.app.instalacao.EtapaInstalacao
import com.barberflow.app.instalacao.FuncionamentoPanel
import com.barberflow.app.instalacao.HoraDaCidadePanel
import com.barberflow.app.instalacao.GuiaPrimaryStepButton
import com.barberflow.app.instalacao.InstallStatus
import com.barberflow.app.instalacao.InstalacaoActionRow
import com.barberflow.app.instalacao.InstalacaoCard
import com.barberflow.app.instalacao.InstalacaoDivider
import com.barberflow.app.instalacao.InstalacaoSummaryCard
import com.barberflow.app.instalacao.InstallationHealth
import com.barberflow.app.instalacao.buildChecklistItems
import com.barberflow.app.instalacao.etapasPendentes
import com.barberflow.app.instalacao.funcionamentoStatusLabel
import com.barberflow.app.instalacao.readInstallationHealth
import com.barberflow.app.instalacao.rotuloBotao
import com.barberflow.app.instalacao.shouldShowSummaryCard
import com.barberflow.app.instalacao.summarizeInstallation
import com.barberflow.app.lojapronta.TrocaDaCopia
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.readRobotStatus
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.ScreenColumn
import com.barberflow.app.ui.shell.SubHeader
import com.barberflow.app.ui.theme.BarberColors
import com.barberflow.app.update.UpdatePanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

internal const val PRIVACY_POLICY_URL = "https://bielweed.github.io/privacidade/"
internal const val PRIVACY_POLICY_FALLBACK_MESSAGE = "Abra no navegador: bielweed.github.io/privacidade"

internal data class InstalacaoRobotStatusSample(
    val pollTick: Long = 0L,
    val status: RobotStatus? = null,
)

internal class InstalacaoRobotStatusPollState(
    val sample: State<InstalacaoRobotStatusSample>,
    private val startedSeq: AtomicLong,
) {
    fun currentStartedSeq(): Long = startedSeq.get()
}

@Composable
internal fun rememberInstalacaoRobotStatusSamples(db: AppDatabase): InstalacaoRobotStatusPollState {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val sample = remember(db) { mutableStateOf(InstalacaoRobotStatusSample()) }
    val startedSeq = remember(db) { AtomicLong(0L) }
    val pollState = remember(db) { InstalacaoRobotStatusPollState(sample = sample, startedSeq = startedSeq) }
    LaunchedEffect(db, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val seq = startedSeq.incrementAndGet()
                val read = try {
                    readRobotStatus(context, db)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                sample.value = InstalacaoRobotStatusSample(pollTick = seq, status = read)
                withContext(Dispatchers.Main.immediate) { delay(1_500L) }
            }
        }
    }
    return pollState
}

/**
 * O que a tela "Guardar ou mandar a loja" precisa do dono do banco (OperationalApp): ele guarda os seletores de arquivo
 * e a lógica de exportar, restaurar e apagar; aqui só ficam os botões e as confirmações de cada um.
 */
internal class CopiaActions(
    val restoreUri: Uri?,
    val onExport: () -> Unit,
    val onPickBackup: () -> Unit,
    val onRestoreDismiss: () -> Unit,
    val onRestoreConfirm: (Uri) -> Unit,
    val onEraseConfirmed: () -> Unit,
    val isFilePickerInFlight: () -> Boolean = { false },
    /** As contagens de hoje e da cópia escolhida; `null` enquanto a cópia é lida. */
    val troca: TrocaDaCopia? = null,
    val onMandarLoja: (comPix: Boolean) -> Unit = {},
    /** A chave da casa para mostrar antes de mandar; `null` = não há chave, e a opção nem aparece. */
    val chavePix: suspend () -> String? = { null },
)

/** "Não está respondendo?": o que falta para o robô atender, um passo por linha, e o diagnóstico. A chave do robô mora em Ajustes. */
@Composable
internal fun InstalacaoScreen(
    db: AppDatabase,
    data: AppData,
    host: ScreenHost,
    onBack: () -> Unit,
    onOpen: (InstallItem) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executionState = LocalOperationalExecutionState.current
    val currentExecutionState by rememberUpdatedState(executionState)
    val busyNow by rememberUpdatedState(host.busy)
    val hostOrExecBusy = host.busy || executionState?.busy == true
    fun isBusyNow(): Boolean = busyNow || currentExecutionState?.busy == true || currentExecutionState?.inFlight?.get() == true

    val leitura by rememberInstalacaoRobotStatusSamples(db).sample
    val robot = leitura.status

    var health by remember(db) { mutableStateOf(InstallationHealth()) }

    LaunchedEffect(db, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                health = try {
                    readInstallationHealth(context, db)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    InstallationHealth(outbox = null, batteryRestricted = null, failed = true)
                }
                withContext(Dispatchers.Main.immediate) { delay(3_000L) }
            }
        }
    }

    val faltaNaCasa = lembrarOQueFaltaNaCasa(db)
    val summary = remember(robot, health, faltaNaCasa) {
        summarizeInstallation(
            robot = robot,
            outbox = health.outbox,
            batteryRestricted = health.batteryRestricted,
            diagnosticFailed = health.failed,
            dismissedConfirmations = health.dismissedConfirmations,
            faltaNaCasa = faltaNaCasa,
        )
    }
    val checklist = remember(robot, health.batteryRestricted, health.batteryExtraStepsPending, health.failed, data.zone) {
        buildChecklistItems(
            robot = robot,
            batteryRestricted = health.batteryRestricted,
            diagnosticFailed = health.failed,
            zone = data.zone,
            batteryExtraStepsPending = health.batteryExtraStepsPending,
        )
    }
    val pendentes = remember(robot, health) {
        if (robot == null || (health.outbox == null && !health.failed)) {
            emptyList()
        } else {
            etapasPendentes(
                licensed = robot.licensed,
                roboPronto = robot.operationalConsent &&
                    robot.notificationPermission &&
                    robot.listenerConnected &&
                    robot.whatsappBusinessInstalled &&
                    robot.storeRegistered &&
                    robot.everTurnedOn,
                bateriaLivre = health.batteryRestricted?.not(),
                androidSuportado = robot.androidSupported,
                bateriaPassosExtrasPendentes = health.batteryExtraStepsPending,
            )
        }
    }
    val funcionamentoStatusColor = when (summary.status) {
        InstallStatus.OK -> BarberColors.OkText
        InstallStatus.ATTENTION -> BarberColors.WaitingTitle
        InstallStatus.CHECKING -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(Modifier.fillMaxSize()) {
        SubHeader("Não está respondendo?", { if (!isBusyNow()) onBack() }, backEnabled = !hostOrExecBusy) {
            OutlinedButton(
                onClick = { if (!isBusyNow()) onOpen(InstallItem.AJUDA) },
                enabled = !hostOrExecBusy,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = CircleShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            ) {
                Text(
                    text = InstallItem.AJUDA.label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        ScreenColumn {
            Text(
                text = "Toque no que estiver com aviso para resolver.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (pendentes.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GuiaPrimaryStepButton(
                        label = rotuloBotao(pendentes),
                        enabled = !hostOrExecBusy,
                        onClick = {
                            if (!isBusyNow()) {
                                when (pendentes.first()) {
                                    EtapaInstalacao.ATIVACAO -> onOpen(InstallItem.ATIVACAO)
                                    EtapaInstalacao.ROBO -> host.navigate(Destination.RoboGuia)
                                    EtapaInstalacao.BATERIA -> host.navigate(Destination.Bateria)
                                }
                            }
                        },
                    )
                    Text(
                        text = "3 passos simples: ativar, ligar o robô e liberar a bateria.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (shouldShowSummaryCard(summary)) {
                InstalacaoSummaryCard(
                    summary = summary,
                    onAction = { destination -> if (!isBusyNow()) host.navigate(destination) },
                    enabled = !hostOrExecBusy,
                )
            }

            InstalacaoCard {
                Text(
                    text = "Para o robô funcionar",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                        .semantics { heading() },
                )
                checklist.forEachIndexed { index, item ->
                    if (index > 0) InstalacaoDivider()
                    ChecklistItemRow(
                        item = item,
                        onClick = { if (!isBusyNow()) host.navigate(item.target) },
                        enabled = !hostOrExecBusy,
                    )
                }
                Spacer(Modifier.height(4.dp))
            }

            InstalacaoCard {
                InstalacaoActionRow(
                    icon = Icons.Outlined.HealthAndSafety,
                    title = InstallItem.FUNCIONAMENTO.label,
                    subtitle = "Diagnóstico deste celular",
                    trailingLabel = funcionamentoStatusLabel(summary),
                    trailingColor = funcionamentoStatusColor,
                    onClick = { if (!isBusyNow()) onOpen(InstallItem.FUNCIONAMENTO) },
                    enabled = !hostOrExecBusy,
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

internal fun isInstallItemBackBlocked(
    item: InstallItem,
    hostBusy: Boolean,
    backBlocked: Boolean,
    copiaFilePickerInFlight: Boolean = false,
    activationInFlight: Boolean = false,
): Boolean = backBlocked ||
    (item == InstallItem.COPIA && copiaFilePickerInFlight) ||
    (item == InstallItem.ATIVACAO && activationInFlight) ||
    (
        hostBusy && (
            item == InstallItem.COPIA ||
                item == InstallItem.FUNCIONAMENTO ||
                item == InstallItem.HORA
            )
        )

/** Um item da Instalação aberto: cabeçalho com a seta de voltar e o painel existente por baixo. */
@Composable
internal fun InstalacaoItemScreen(
    item: InstallItem,
    db: AppDatabase,
    data: AppData,
    host: ScreenHost,
    copia: CopiaActions,
    onBack: () -> Unit,
    etapasPendentes: List<EtapaInstalacao>? = emptyList(),
    onProximoEtapa: ((EtapaInstalacao) -> Unit)? = null,
    backBlocked: Boolean = false,
    onActivationBusyChange: (Boolean) -> Unit = {},
) {
    var activationBusy by remember(item) { mutableStateOf(false) }
    val executionState = LocalOperationalExecutionState.current
    val currentExecutionState by rememberUpdatedState(executionState)
    val busyNow by rememberUpdatedState(host.busy)
    val hostOrExecBusy = host.busy || executionState?.busy == true
    val blocksBackOnHostBusy = item == InstallItem.COPIA || item == InstallItem.FUNCIONAMENTO || item == InstallItem.HORA
    val effectiveBackBlocked = isInstallItemBackBlocked(
        item = item,
        hostBusy = hostOrExecBusy,
        backBlocked = backBlocked,
        copiaFilePickerInFlight = copia.isFilePickerInFlight(),
        activationInFlight = activationBusy || ActivationUiAttemptState.isInFlight,
    )
    val isBlockedNow: () -> Boolean = {
        effectiveBackBlocked ||
            (item == InstallItem.COPIA && copia.isFilePickerInFlight()) ||
            (item == InstallItem.ATIVACAO && (activationBusy || ActivationUiAttemptState.isInFlight)) ||
            (
                blocksBackOnHostBusy &&
                    (busyNow || currentExecutionState?.busy == true || currentExecutionState?.inFlight?.get() == true)
                )
    }
    val safeOnBack: () -> Unit = { if (!isBlockedNow()) onBack() }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val onHeaderBack: () -> Unit = {
        if (!isBlockedNow()) {
            if (backDispatcher?.hasEnabledCallbacks() == true) {
                backDispatcher.onBackPressed()
            } else {
                onBack()
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        SubHeader(item.label, onHeaderBack, backEnabled = !effectiveBackBlocked)
        key(item) {
            ScreenColumn {
                when (item) {
                    InstallItem.ATIVACAO -> ActivationPanel(
                        etapasPendentes = etapasPendentes,
                        onProximo = onProximoEtapa,
                        onVoltar = safeOnBack,
                        zone = data.zone,
                        onBusyChange = { busy ->
                            activationBusy = busy
                            onActivationBusyChange(busy)
                        },
                    )
                    InstallItem.FUNCIONAMENTO -> FuncionamentoPanel(
                        db = db,
                        zone = data.zone,
                        busy = hostOrExecBusy,
                        execute = host.execute,
                        zoneLoaded = data.botSettingsLoaded,
                    )
                    InstallItem.HORA -> HoraDaCidadePanel(
                        db = db,
                        zone = data.zone,
                        busy = hostOrExecBusy,
                        execute = host.execute,
                        zoneLoaded = data.botSettingsLoaded,
                    )
                    InstallItem.ATUALIZACOES -> UpdatePanel()
                    InstallItem.COPIA -> CopiaPanel(hostOrExecBusy, copia)
                    InstallItem.AJUDA -> AdegaOnboarding(
                        db = db,
                        onNavigate = host.navigate,
                    )
                }
            }
        }
    }
}
