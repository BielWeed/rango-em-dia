package com.barberflow.app.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.room.withTransaction
import com.barberflow.app.AppStartup
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.LocalStoreZoneLoaded
import com.barberflow.app.clientes.nameInitials
import com.barberflow.app.clientes.neighborhoodLabelsById
import com.barberflow.app.clientes.normalizeSearchText
import com.barberflow.app.clientes.trimUnicodeSpaces
import com.barberflow.app.clientesconversas.CartaoPessoasSemCadastro
import com.barberflow.app.clientesconversas.ClienteDetalheSheet
import com.barberflow.app.clientesconversas.ClienteEditarSheet
import com.barberflow.app.clientesconversas.ClienteLinha
import com.barberflow.app.clientesconversas.ClienteLinhaModelo
import com.barberflow.app.clientesconversas.ClientesAcoes
import com.barberflow.app.clientesconversas.ClientesErro
import com.barberflow.app.clientesconversas.ClientesFiltros
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.clientesconversas.ClientesVazioBloqueados
import com.barberflow.app.clientesconversas.ClientesVazioComVoce
import com.barberflow.app.clientesconversas.ClientesVazioTodos
import com.barberflow.app.clientesconversas.ConfirmacaoPilula
import com.barberflow.app.clientesconversas.FabOuAvisoDesfazer
import com.barberflow.app.clientesconversas.FiltroClientes
import com.barberflow.app.clientesconversas.FotoBloqueio
import com.barberflow.app.clientesconversas.IndiceClientes
import com.barberflow.app.clientesconversas.PessoasSemCadastroPagina
import com.barberflow.app.clientesconversas.PodeRemover
import com.barberflow.app.clientesconversas.RoboAgora
import com.barberflow.app.clientesconversas.RoboGeralCard
import com.barberflow.app.clientesconversas.VazioClientes
import com.barberflow.app.clientesconversas.agora
import com.barberflow.app.clientesconversas.candidatosDeCliente
import com.barberflow.app.clientesconversas.conversasParaBloquear
import com.barberflow.app.clientesconversas.montarDetalhe
import com.barberflow.app.clientesconversas.nomeNoWhatsAppDe
import com.barberflow.app.clientesconversas.prepararIndiceClientes
import com.barberflow.app.clientesconversas.remocaoAoVivo
import com.barberflow.app.clientesconversas.roboGeralEstado
import com.barberflow.app.contatos.AndroidContatosFonte
import com.barberflow.app.contatos.ContatosCaminho
import com.barberflow.app.contatos.ContatosFluxoTela
import com.barberflow.app.contatos.ContatosFonte
import com.barberflow.app.contatos.ContatosImportacao
import com.barberflow.app.contatos.EtapaContatos
import com.barberflow.app.contatos.SincronizarNomesAoEntrar
import com.barberflow.app.contatos.activityEstaGirando
import com.barberflow.app.contatos.importacaoDosContatos
import com.barberflow.app.contatos.rememberContatosFluxo
import com.barberflow.app.contatos.temPermissaoDeContatos
import com.barberflow.app.conversas.BLOCK_CONFIRMATION_MESSAGE
import com.barberflow.app.conversas.WaitingForStore
import com.barberflow.app.conversas.blockConfirmationTitle
import com.barberflow.app.conversas.formatAskedAgo
import com.barberflow.app.conversas.waitingForStore
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.CLIENT_LINKED_ELSEWHERE_MESSAGE
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.ErroNaConversa
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.ReturnToRobotResult
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.app.messaging.recordUnsentConfirmationWarning
import com.barberflow.app.messaging.rememberRobotStatus
import com.barberflow.app.safeDatabaseFlow
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.DicaDaBusca
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.LocalFeedbackBottomReserve
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.rememberLugarDaLinha
import com.barberflow.app.ui.updateScreenAfterSave
import com.barberflow.app.ui.shell.TabHeader
import com.barberflow.app.ui.theme.BarberColors
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val CLOCK_REFRESH_MS = 30_000L
private const val MIN_EXPIRY_REFRESH_DELAY_MS = 1_000L

internal fun calcularDelayProximoTick(
    agoraMs: Long,
    proximoFimDePausaMs: Long?,
    padraoMs: Long = CLOCK_REFRESH_MS,
): Long {
    if (proximoFimDePausaMs == null || proximoFimDePausaMs <= agoraMs) return padraoMs
    val restante = if (agoraMs < 0L && proximoFimDePausaMs > Long.MAX_VALUE + agoraMs) {
        padraoMs
    } else {
        proximoFimDePausaMs - agoraMs
    }
    return if (restante >= padraoMs) padraoMs else restante.coerceAtLeast(MIN_EXPIRY_REFRESH_DELAY_MS)
}
private val CLIENTS_LIST_HORIZONTAL_PADDING = 24.dp
private val CLIENTS_CARD_CORNER_RADIUS = 16.dp
private val CLIENTS_CARD_SHAPE_SINGLE = RoundedCornerShape(CLIENTS_CARD_CORNER_RADIUS)
private val CLIENTS_CARD_SHAPE_TOP = RoundedCornerShape(
    topStart = CLIENTS_CARD_CORNER_RADIUS,
    topEnd = CLIENTS_CARD_CORNER_RADIUS,
)
private val CLIENTS_CARD_SHAPE_BOTTOM = RoundedCornerShape(
    bottomStart = CLIENTS_CARD_CORNER_RADIUS,
    bottomEnd = CLIENTS_CARD_CORNER_RADIUS,
)

/** Folga no fim da lista: o botão flutuante (56 dp) mais a margem de baixo (16 dp) mais um respiro (16 dp). */
private val CLIENTS_LIST_BOTTOM_PADDING = 88.dp

@Volatile
internal var clientesNowEpochMs: () -> Long = System::currentTimeMillis

internal const val ANONYMIZED_CLIENT_EDIT_REFUSED_MESSAGE =
    "Este cliente teve os dados apagados e não pode ser editado."
internal const val MISSING_CLIENT_EDIT_REFUSED_MESSAGE =
    "Este cliente não está mais cadastrado."
internal const val CLIENT_ERASE_DIALOG_BODY =
    "Nome, telefone e endereço somem do cadastro. Os pedidos ficam no histórico sem identificar a pessoa, e o número não volta a ser reconhecido. Se houver pedido em andamento, a entrega segue e os dados somem ao finalizar."
internal const val CLIENT_ERASE_CONFIRM_LABEL = "Confirmar exclusão"

internal fun canDismissClientesSheet(busy: Boolean): Boolean = !busy

internal fun resolveSavedClientNameConfirmed(existing: ClientEntity?, submittedName: String): Boolean {
    if (existing == null) return true
    return if (submittedName.trimUnicodeSpaces() == existing.name.trimUnicodeSpaces()) existing.nameConfirmed else true
}

/**
 * Grava cliente novo ou atualiza um cliente existente preservando todos os campos da adega e LGPD
 * (`savedAddress`, `savedReference`, `savedNeighborhoodId`, `age18ConfirmedAt`, `lgpdNoticeShownAt`,
 * `createdAt`, `lastOrderAt`, `source`). Recusa editar cliente anonimizado ou removido.
 *
 * [newClientId]: o id do cliente NOVO (a folha de editar o gera uma vez, junto com a folha: tocar duas vezes em "Adicionar" grava
 * o MESMO cliente). [initialName]: o nome de quando a folha abriu; se o robô renomeou o cliente enquanto ela estava aberta, salvar
 * só o telefone não pode desfazer o nome novo, então nome igual ao inicial mantém o nome (e o `nameConfirmed`) que o banco tem agora.
 */
internal suspend fun saveAdegaClient(
    db: AppDatabase,
    editingClientId: String?,
    name: String,
    phone: String,
    nowEpochMs: Long = clientesNowEpochMs(),
    newClientId: String = UUID.randomUUID().toString(),
    initialName: String? = null,
): ClientEntity = db.withTransaction {
    val trimmedName = name.trimUnicodeSpaces()
    val trimmedPhone = phone.trimUnicodeSpaces()
    val dao = db.dao()
    if (editingClientId != null) {
        val existing = db.adegaCustomers().client(editingClientId)
            ?: throw FeedbackNotice(MISSING_CLIENT_EDIT_REFUSED_MESSAGE)
        if (existing.anonymizedAt != null) {
            throw FeedbackNotice(ANONYMIZED_CLIENT_EDIT_REFUSED_MESSAGE)
        }
        val nameUnchanged = initialName != null && trimmedName == initialName.trimUnicodeSpaces()
        val updated = existing.copy(
            name = if (nameUnchanged) existing.name else trimmedName,
            phone = trimmedPhone,
            nameConfirmed = if (nameUnchanged) existing.nameConfirmed else resolveSavedClientNameConfirmed(existing, trimmedName),
        )
        dao.saveClient(updated)
        updated
    } else {
        val created = ClientEntity(
            id = newClientId,
            name = trimmedName,
            phone = trimmedPhone,
            source = null,
            nameConfirmed = true,
            createdAt = nowEpochMs,
        )
        dao.saveClient(created)
        created
    }
}

/**
 * Clientes: o robô geral, a busca, os três filtros, a lista de pessoas e as folhas (desenho de 20/12/2026, telas 01 a 06c).
 * Assinatura congelada: o banco, os dados e o host, mais o pedido opcional de abrir já em "Com você" (a navegação o guarda, [AppNavigationState.clientesComVoce]). O estado do robô é lido aqui mesmo
 * ([rememberRobotStatus]) e a tela de verdade está em [ClientesTela], que recebe o estado pronto (é o que os testes usam).
 */
@Composable
internal fun ClientesScreen(
    db: AppDatabase,
    data: AppData,
    host: ScreenHost,
    // Quem navega pode pedir a lista já em "Com você" (a Adega não tem hoje nenhuma tela que peça); o app apaga o pedido assim que a tela o atende.
    abrirComVoce: Boolean = false,
    onComVoceAtendido: () -> Unit = {},
    // O "Tentar de novo" da 02d: o app relê tudo (o mesmo `dbRetry` da tela de erro de leitura).
    onTentarDeNovo: () -> Unit = {},
    dismissOverlaysSeq: Int = 0,
) {
    val robot by rememberRobotStatus(db)
    ClientesTela(
        db = db, data = data, host = host, robot = robot,
        abrirComVoce = abrirComVoce, onComVoceAtendido = onComVoceAtendido, onTentarDeNovo = onTentarDeNovo,
        dismissOverlaysSeq = dismissOverlaysSeq,
    )
}

/**
 * A tela inteira, dado o estado do robô ([robot] nulo: ainda conferindo). Só ORQUESTRA: o que a lista mostra sai de
 * [prepararIndiceClientes], o que cada folha oferece sai de [montarDetalhe], e toda gravação passa por [ClientesAcoes] ou por
 * [ConversationBindings] (nenhum SQL novo aqui).
 */
@Composable
internal fun ClientesTela(
    db: AppDatabase,
    data: AppData,
    host: ScreenHost,
    robot: RobotStatus?,
    // O relógio da faixa Desfazer (só o teste troca; o padrão é o delay de verdade).
    esperarAviso: suspend (Long) -> Unit = { withContext(Dispatchers.Main.immediate) { delay(it) } },
    // [abrirComVoce]: pedido de quem navegou para cá. Vence o filtro e a busca que a aba guardava de antes e é atendido UMA vez:
    // [onComVoceAtendido] manda o app apagá-lo, senão girar a tela devolveria o filtro que a pessoa já tinha trocado.
    abrirComVoce: Boolean = false,
    onComVoceAtendido: () -> Unit = {},
    // A agenda do celular: só o teste troca (nulo = a de verdade, que lê com a permissão que a dona deu).
    fonteDeContatos: ContatosFonte? = null,
    // O "Tentar de novo" da 02d (leitura das conversas falhou): o app relê tudo.
    onTentarDeNovo: () -> Unit = {},
    dismissOverlaysSeq: Int = 0,
) {
    ClientesTelaContent(
        db = db,
        data = data,
        host = host,
        robot = robot,
        esperarAviso = esperarAviso,
        abrirComVoce = abrirComVoce,
        onComVoceAtendido = onComVoceAtendido,
        fonteDeContatos = fonteDeContatos,
        onTentarDeNovo = onTentarDeNovo,
        dismissOverlaysSeq = dismissOverlaysSeq,
    )
}

// Corpo separado do ponto de entrada de propósito: sem parâmetros padrão ($default) aqui, evitamos o bug do D8
// em métodos gigantes (>255 registradores) que causava VerifyError ao abrir a aba. O ponto de entrada acima
// é minúsculo e guarda os valores padrão.
@Composable
private fun ClientesTelaContent(
    db: AppDatabase,
    data: AppData,
    host: ScreenHost,
    robot: RobotStatus?,
    esperarAviso: suspend (Long) -> Unit,
    abrirComVoce: Boolean,
    onComVoceAtendido: () -> Unit,
    fonteDeContatos: ContatosFonte?,
    onTentarDeNovo: () -> Unit,
    dismissOverlaysSeq: Int,
) {
    val executionState = LocalOperationalExecutionState.current
    val currentExecutionState by rememberUpdatedState(executionState)
    val busyNow by rememberUpdatedState(host.busy)
    fun isBusyNow(): Boolean = busyNow ||
        currentExecutionState?.busy == true ||
        currentExecutionState?.inFlight?.get() == true
    val executionBusy = executionState?.busy == true
    val hostOrExecBusy = host.busy || executionBusy
    var filtro by rememberSaveable { mutableStateOf(FiltroClientes.TODOS) }
    var query by rememberSaveable { mutableStateOf("") }
    var detalheChave by rememberSaveable { mutableStateOf<String?>(null) }
    var editarAberto by rememberSaveable { mutableStateOf(false) }
    var editarClienteId by rememberSaveable { mutableStateOf<String?>(null) }
    var erroNaFolhaDetalhe by rememberSaveable { mutableStateOf<String?>(null) }
    var erroNaFolhaEditar by rememberSaveable { mutableStateOf<String?>(null) }
    var erroPendenteAoFechar by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(erroPendenteAoFechar, host.busy, executionBusy) {
        val mensagem = erroPendenteAoFechar ?: return@LaunchedEffect
        val emExecucao = host.busy ||
            currentExecutionState?.busy == true ||
            currentExecutionState?.inFlight?.get() == true
        if (emExecucao) return@LaunchedEffect
        erroPendenteAoFechar = null
        host.execute { throw FeedbackNotice(mensagem) }
    }
    // A página "Pessoas sem cadastro" (aberta pelo cartão de Todos) e a pessoa dela que espera a confirmação do Bloquear.
    var semCadastroAberto by rememberSaveable { mutableStateOf(false) }
    var bloquearChave by rememberSaveable { mutableStateOf<String?>(null) }
    // A aba guarda o estado (SaveableStateProvider): um simples valor inicial não venceria o filtro de antes, por isso o efeito.
    LaunchedEffect(abrirComVoce) {
        if (abrirComVoce) {
            filtro = FiltroClientes.COM_VOCE
            query = ""
            semCadastroAberto = false
            bloquearChave = null
            // Uma folha (detalhe ou edição) deixada aberta na aba reabriria por cima da lista que o pedido veio mostrar.
            detalheChave = null
            editarAberto = false
            editarClienteId = null
            erroNaFolhaDetalhe = null
            erroNaFolhaEditar = null
            erroPendenteAoFechar = null
            onComVoceAtendido()
        }
    }
    // O desfazer vive só na memória (ver FotoBloqueio): quem gira a tela ou fecha o app perde a faixa, e isso é o certo.
    var aviso by remember { mutableStateOf<String?>(null) }
    var fotos by remember { mutableStateOf<List<FotoBloqueio>>(emptyList()) }
    // Muda a cada bloqueio: dois bloqueios com o MESMO texto ("Bruno Lima bloqueado.") são dois avisos, cada um com os seus 10 s.
    var avisoId by remember { mutableIntStateOf(0) }
    var reabilitarDesfazer by remember { mutableIntStateOf(0) }
    // Trocar de aba no meio da gravação desmonta esta tela sem cancelar a gravação: aí não há faixa para mostrar.
    val telaMontada = remember { AtomicBoolean(true) }
    DisposableEffect(telaMontada) {
        telaMontada.set(true)
        onDispose { telaMontada.set(false) }
    }

    val indiceClientesRef = remember { arrayOfNulls<IndiceClientes>(1) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowEpochMs by remember { mutableLongStateOf(clientesNowEpochMs()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withContext(Dispatchers.Main.immediate) {
                var relogioCongelado = false
                while (true) {
                    val antes = clientesNowEpochMs()
                    nowEpochMs = antes
                    val proximoFim = if (relogioCongelado) null else indiceClientesRef[0]?.proximoFimDePausaMs(antes)
                    val delayMs = calcularDelayProximoTick(antes, proximoFim, CLOCK_REFRESH_MS)
                    delay(delayMs)
                    val depois = clientesNowEpochMs()
                    relogioCongelado = depois <= antes && delayMs < CLOCK_REFRESH_MS
                }
            }
        }
    }

    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    // O ouvinte de notificações pode ter caído com a permissão ainda dada: ao abrir Clientes e ao voltar ao primeiro plano, uma vez por
    // entrada, religa fora da thread principal (era feito pelo painel de Conversas). Espera a primeira leitura do estado do robô.
    val robotAgora by rememberUpdatedState(robot)
    LaunchedEffect(lifecycleOwner, appContext) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val lido = snapshotFlow { robotAgora }.filterNotNull().first()
            if (lido.notificationPermission && !lido.listenerConnected) {
                withContext(Dispatchers.IO) {
                    try {
                        AppStartup.rebindListenerIfDisconnected(appContext)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Melhor esforço: a tela segue mostrando o estado do robô.
                    }
                }
            }
        }
    }
    // O MESMO caminho seguro do botão da notificação; devolver também tira o aviso desta conversa do celular.
    val alerts = remember(appContext) { StoreRequestAlerts(appContext) }
    val settings = remember(appContext) { MessagingSettings(appContext) }
    val onCancelledConfirmations: suspend (String?, List<OutboxEntity>) -> Unit = remember(db, settings) {
        { clientId, confirmations -> recordUnsentConfirmationWarning(db, settings, clientId, confirmations) }
    }
    val returnBindings = remember(db, alerts, onCancelledConfirmations) {
        ConversationBindings(
            db,
            onLeftWaiting = { alerts.ownerReturned(it) },
            onLabelBlockedConfirmations = onCancelledConfirmations,
        )
    }
    val acoes = remember(db, alerts, onCancelledConfirmations) {
        ClientesAcoes(
            db,
            onLeftWaiting = { alerts.ownerReturned(it) },
            onCancelledConfirmations = onCancelledConfirmations,
        )
    }

    // O caminho "Trazer dos contatos" / "Bloquear dos contatos" (07 a 10b). O recibo da importação fica FORA da composição (num
    // ViewModel da Activity): girar a tela não o perde. Sair da tela de verdade (trocar de aba) encerra o caminho e o Desfazer.
    val fluxoContatos = rememberContatosFluxo()
    val agendaDoCelular = remember(fonteDeContatos, appContext) { fonteDeContatos ?: AndroidContatosFonte(appContext.contentResolver) }
    DisposableEffect(fluxoContatos) {
        onDispose { if (!context.activityEstaGirando()) fluxoContatos.aoSairDaTela() }
    }
    // T14: ao entrar na tela, o app relê os contatos e aprende o nome novo de quem foi renomeado (só com a permissão já dada).
    SincronizarNomesAoEntrar(db = db, fonte = fonteDeContatos, fluxo = fluxoContatos)

    val storeZoneLoaded = LocalStoreZoneLoaded.current
    val carregando = !(data.clientsLoaded && data.messagingBindingsLoaded && storeZoneLoaded)
    // Conversas e clientes são lidos à parte: sem os dois, um cliente de verdade pareceria sem cadastro por um instante.
    // O fuso não entra: sem ele a página só deixa de dizer a hora.
    val semCadastroConhecido = data.clientsLoaded && data.messagingBindingsLoaded
    // 02d: se a leitura das conversas falhou, o cartão de erro fica no alto e a lista continua, sem afirmar nada que venha delas.
    val indiceClientes = remember(data.clients, data.messagingBindings, data.conversations, data.zone, data.conversationsFailed, storeZoneLoaded) {
        prepararIndiceClientes(
            clients = data.clients,
            bindings = data.messagingBindings,
            sessions = data.conversations,
            zone = data.zone,
            erro = data.conversationsFailed,
            storeZoneLoaded = storeZoneLoaded,
        )
    }
    SideEffect { indiceClientesRef[0] = indiceClientes }
    val baseClientes = remember(indiceClientes, nowEpochMs) {
        indiceClientes.paraInstante(nowEpochMs)
    }
    val modelo = remember(baseClientes, filtro, query) {
        baseClientes.montar(filtro = filtro, busca = query)
    }
    // Sem nenhum cadastrado, bloqueado nem alguém esperando os filtros somem (só há "Nenhum cliente ainda"): quem estava num filtro quando isso
    // aconteceu (desbloqueou o último bloqueado) voltaria a ver uma lista vazia sem chips para sair dela. Só depois de os
    // dados chegarem: ao girar a tela eles vêm vazios por um instante e isto apagaria o filtro escolhido.
    // Quem pediu atendimento só se sabe pelas conversas, que são lidas à parte.
    val conversasDecididas = data.conversationsLoaded || data.conversationsFailed
    LaunchedEffect(carregando, conversasDecididas, modelo.mostraFiltros, filtro) {
        if (!carregando && conversasDecididas && !modelo.mostraFiltros && filtro != FiltroClientes.TODOS) {
            filtro = FiltroClientes.TODOS
        }
    }
    val buscando = normalizeSearchText(query).isNotEmpty()
    val paginaAberta = semCadastroAberto && filtro == FiltroClientes.TODOS && !buscando
    val linhaParaBloquear = bloquearChave?.takeIf { paginaAberta }?.let { chave -> modelo.queEscreveram.firstOrNull { it.chave == chave } }
    LaunchedEffect(carregando, bloquearChave, linhaParaBloquear == null) {
        // Virou cliente ou foi bloqueada por outro caminho com a pergunta aberta: a pergunta sai junto com a linha.
        if (!carregando && bloquearChave != null && linhaParaBloquear == null) bloquearChave = null
    }
    fun mostrarBloqueio(texto: String, bloqueadas: List<FotoBloqueio>) {
        aviso = texto
        fotos = bloqueadas
        avisoId++
    }
    // Quem pediu atendimento da loja e está parado esperando: cartão no topo. Um cliente pode ter mais de uma conversa.
    val waiting = remember(data.messagingBindings, data.conversations, data.clients, nowEpochMs, data.conversationsFailed) {
        // Com a leitura falhada, o que sobrou na memória é velho: o cartão não se sustenta.
        if (data.conversationsFailed) emptyList() else waitingForStore(data.messagingBindings, data.conversations, data.clients, nowEpochMs)
    }

    val roboEstado = remember(robot, modelo.atendendoAgora, data.zone, nowEpochMs) {
        roboGeralEstado(robot, modelo.atendendoAgora, data.zone, nowEpochMs)
    }
    // O mesmo estado do cartão do topo manda no texto da ficha e da aba vazia: os três nunca se contradizem.
    val roboAgora = roboEstado.agora()

    // A linha da pessoa do detalhe. Se ela saiu do filtro atual (bloqueou em Com você), acha nos outros dois.
    val linhaDoDetalhe = remember(detalheChave, modelo, baseClientes) {
        detalheChave?.let { chave ->
            (modelo.linhas + modelo.queEscreveram).firstOrNull { it.chave == chave }
                ?: FiltroClientes.entries.firstNotNullOfOrNull { outro ->
                    val m = baseClientes.montar(filtro = outro)
                    (m.linhas + m.queEscreveram).firstOrNull { it.chave == chave }
                }
        }
    }
    LaunchedEffect(carregando, detalheChave, linhaDoDetalhe == null) {
        // A pessoa sumiu (outra tela mexeu, ou o robô apagou o cadastro provisório): a folha fecha em vez de mostrar fantasma.
        if (!carregando && detalheChave != null && linhaDoDetalhe == null) {
            erroNaFolhaDetalhe?.takeIf { it.isNotBlank() }?.let { erroPendenteAoFechar = it }
            erroNaFolhaDetalhe = null
            detalheChave = null
        }
    }
    val clienteEmEdicao = remember(editarClienteId, data.clients) {
        editarClienteId?.let { id -> data.clients.firstOrNull { it.id == id } }
    }
    // "Remover cliente" ou "Tem pedidos": lido AO VIVO só do cliente da folha aberta (a Adega não carrega todos os pedidos aqui). Cliente novo
    // não tem pedido e abre na hora; o existente espera a primeira leitura (uma contagem, instantânea) para a folha nascer com a resposta certa.
    val remocaoEmEdicao by remember(db, editarAberto, editarClienteId) {
        val id = editarClienteId
        if (editarAberto && id != null) remocaoAoVivo(db, id) else emptyFlow()
    }.collectAsState(initial = null)
    // Nomes dos bairros só para o resumo do cadastro (endereço salvo) na folha de editar.
    val bairros by remember(db) { safeDatabaseFlow({ db.store().neighborhoodsFlow() }) }.collectAsState(initial = emptyList())
    val nomesDosBairros = remember(bairros) { neighborhoodLabelsById(bairros) }
    // Lido com a tela, e não ao abrir a folha: ela não pode nascer prometendo uma volta que não vai acontecer.
    val marcasDeErro by remember(db) {
        safeDatabaseFlow({ db.dao().marcasEntre(ErroNaConversa.PREFIXO_DE_NOVO, ErroNaConversa.DEPOIS_DO_PREFIXO_DE_NOVO) })
    }.collectAsState(initial = emptyList())
    LaunchedEffect(carregando, editarAberto, editarClienteId, clienteEmEdicao == null) {
        if (!carregando && editarAberto && editarClienteId != null && clienteEmEdicao == null) {
            erroNaFolhaEditar?.takeIf { it.isNotBlank() }?.let { erroPendenteAoFechar = it }
            erroNaFolhaEditar = null
            editarAberto = false
            editarClienteId = null
        }
    }

    // Os dois atalhos dos contatos do celular abrem o mesmo caminho; muda só a explicação da permissão (07 ou 07b). Com a
    // permissão já dada a lista abre direto.
    val trazerDosContatos: () -> Unit = {
        if (!isBusyNow()) fluxoContatos.abrir(ContatosCaminho.TRAZER, temPermissaoDeContatos(appContext))
    }
    val bloquearDosContatos: () -> Unit = {
        if (!isBusyNow()) fluxoContatos.abrir(ContatosCaminho.BLOQUEAR, temPermissaoDeContatos(appContext))
    }
    val novoCliente: () -> Unit = {
        if (!isBusyNow()) {
            erroNaFolhaEditar = null
            editarClienteId = null
            editarAberto = true
        }
    }

    // O aviso geral do host (FeedbackBanner) sobe acima da faixa Desfazer em vez de cobri-la: a tela diz quanto ocupa no pé.
    val reservaDoPe = LocalFeedbackBottomReserve.current
    val densidade = LocalDensity.current
    var alturaDoPePx by remember { mutableIntStateOf(0) }
    // Lido AQUI (e não dentro do SideEffect) para a tela recompor quando a faixa entra, sai ou muda de altura.
    val reservaAgora = if (aviso != null) with(densidade) { alturaDoPePx.toDp() } + 8.dp else 0.dp
    SideEffect { reservaDoPe?.value = reservaAgora }
    DisposableEffect(reservaDoPe) { onDispose { reservaDoPe?.value = 0.dp } }

    var handledDismissOverlaysSeq by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(dismissOverlaysSeq) {
        if (dismissOverlaysSeq > handledDismissOverlaysSeq) {
            handledDismissOverlaysSeq = dismissOverlaysSeq
            detalheChave = null
            editarAberto = false
            editarClienteId = null
            erroNaFolhaDetalhe = null
            erroNaFolhaEditar = null
            erroPendenteAoFechar = null
            semCadastroAberto = false
            bloquearChave = null
            fluxoContatos.fecharParaNotificacao()
        }
    }
    val janela = rememberLugarDaLinha(
        when {
            detalheChave != null || bloquearChave != null || editarAberto || fluxoContatos.etapa != EtapaContatos.FECHADO -> 1
            paginaAberta -> 2
            else -> 0
        },
    )

    val fontScale = LocalDensity.current.fontScale
    val cardBackgroundColor = MaterialTheme.colorScheme.surface
    val cardBorderColor = MaterialTheme.colorScheme.outlineVariant
    // Com a leitura das conversas falhada (02d) a lista só aparece se há quem mostrar; vazio ali não se afirma.
    val mostraLista = modelo.vazio == null ||
        (modelo.vazio == VazioClientes.ERRO && (modelo.linhas.isNotEmpty() || (buscando && modelo.queEscreveram.isNotEmpty())))
    // Fora do `if` da página: ao voltar dela a lista está onde a pessoa deixou.
    val estadoDaLista = rememberLazyListState()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rowWidth = (maxWidth - CLIENTS_LIST_HORIZONTAL_PADDING * 2 - 32.dp).coerceAtLeast(0.dp)
        // Cartão "Esperando atendimento": avatar 40 + vãos 24 + respiro do botão 48 ≈ 112dp fixos; o texto do botão
        // (~120dp) e um mínimo legível para o nome (~110dp) crescem com a fonte. Sem esse espaço, o botão desce para
        // baixo do nome — senão, num celular de 360dp, o nome virava "…" e não dava para saber de quem é cada botão.
        val stackWaitingButton = rowWidth.value < 112f + 230f * fontScale.coerceAtLeast(1f)
        // No celular deitado ou de tela baixa o botão flutuante cobriria a seta do cartão "Pessoas sem cadastro": ele sobe para o cabeçalho.
        val fabNoTopo = maxHeight < 560.dp || (maxWidth > maxHeight && maxHeight < 640.dp)
        val mostrarFabFlutuante = !fabNoTopo && !paginaAberta && modelo.vazio != VazioClientes.TODOS

        val lateral = Modifier.padding(horizontal = CLIENTS_LIST_HORIZONTAL_PADDING)
        val alturaPeEfetiva = if (mostrarFabFlutuante || aviso != null) with(densidade) { alturaDoPePx.toDp() } else 0.dp
        val espacoNoPe = PaddingValues(
            top = 8.dp,
            bottom = maxOf(
                CLIENTS_LIST_BOTTOM_PADDING,
                alturaPeEfetiva + if (aviso != null) 32.dp else 16.dp,
            ),
        )
        val abrirPessoa: (ClienteLinhaModelo) -> Unit = { linha ->
            if (!isBusyNow()) {
                erroNaFolhaDetalhe = null
                detalheChave = linha.chave
            }
        }
        if (paginaAberta) PessoasSemCadastroPagina(
            linhas = if (semCadastroConhecido) modelo.queEscreveram else emptyList(),
            // Sem as conversas lidas ainda não se sabe quem pediu atendimento: a frase não pode dizer que o robô responde todas.
            // Se a leitura falhou, cada pessoa já vem "não conferida" e a página usa a frase neutra.
            robo = if (roboAgora == RoboAgora.RESPONDE && !conversasDecididas) RoboAgora.CONFERINDO else roboAgora,
            carregando = carregando,
            ocupado = hostOrExecBusy,
            onVoltar = { semCadastroAberto = false },
            // O segundo toque de um toque duplo no cartão não pode abrir a pessoa que apareceu embaixo do dedo.
            onAbrir = { linha -> janela.aoTocar { abrirPessoa(linha) } },
            onBloquear = { linha -> janela.aoTocar { if (!isBusyNow()) bloquearChave = linha.chave } },
            espacoNoPe = espacoNoPe,
            erro = if (!data.conversationsFailed) null else ({ ClientesErro(onTentarDeNovo = onTentarDeNovo, tentando = data.conversationsRetrying) }),
        ) else LazyColumn(
            modifier = Modifier.fillMaxSize().imePadding(),
            state = estadoDaLista,
            contentPadding = espacoNoPe,
        ) {
            item(key = "header") {
                if (fabNoTopo && modelo.vazio != VazioClientes.TODOS && aviso == null) {
                    AoLadoOuEmbaixo(
                        principal = {
                            TabHeader(
                                overline = if (carregando) "" else modelo.cadastradosTexto,
                                title = "Clientes",
                                modifier = Modifier.padding(end = 12.dp),
                            )
                        },
                        lateral = {
                            BotaoNovoClienteNoTopo(
                                onClick = novoCliente,
                                enabled = !hostOrExecBusy,
                            )
                        },
                        modifier = lateral.fillMaxWidth(),
                        vaoEmbaixo = 4.dp,
                    )
                } else {
                    Box(lateral) {
                        TabHeader(
                            overline = if (carregando) "" else modelo.cadastradosTexto,
                            title = "Clientes",
                        )
                    }
                }
            }
            item(key = "robo-geral", contentType = "robo") {
                RoboGeralCard(
                    estado = roboEstado,
                    onAbrir = { destination -> if (!isBusyNow()) host.navigate(destination) },
                    busy = hostOrExecBusy,
                    modifier = lateral.padding(top = 4.dp),
                )
            }
            if (waiting.isNotEmpty()) {
                item(key = "waiting-for-store", contentType = "waiting") {
                    WaitingForStoreCard(
                        waiting = waiting,
                        nowEpochMs = nowEpochMs,
                        busy = hostOrExecBusy,
                        stackButton = stackWaitingButton,
                        onReturn = { request ->
                            if (isBusyNow()) return@WaitingForStoreCard
                            host.execute {
                                when (finishDespiteRotation { returnBindings.returnToRobot(request.conversationId, requireWaitingForStore = true) }) {
                                    ReturnToRobotResult.RETURNED -> ClientesTextos.DEVOLVIDA
                                    ReturnToRobotResult.CLIENT_LINKED_ELSEWHERE -> throw FeedbackNotice(CLIENT_LINKED_ELSEWHERE_MESSAGE)
                                    ReturnToRobotResult.NOT_WAITING -> throw FeedbackNotice(ClientesTextos.ESPERANDO_JA_NAO)
                                    ReturnToRobotResult.MAINTENANCE -> throw FeedbackNotice(ClientesTextos.AGUARDE_COPIA)
                                    ReturnToRobotResult.FAILED -> throw FeedbackNotice(ClientesTextos.DEVOLVER_FALHOU)
                                }
                            }
                        },
                        modifier = lateral.padding(top = 12.dp),
                    )
                }
            }
            if (modelo.vazio != VazioClientes.TODOS || modelo.queEscreveram.isNotEmpty()) {
                item(key = "search") {
                    ClientSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = when (filtro) {
                            FiltroClientes.TODOS -> ClientesTextos.BUSCA_TODOS
                            FiltroClientes.COM_VOCE -> ClientesTextos.BUSCA_COM_VOCE
                            FiltroClientes.BLOQUEADOS -> ClientesTextos.BUSCA_BLOQUEADOS
                        },
                        modifier = lateral.padding(top = 12.dp),
                    )
                }
            }
            if (modelo.mostraFiltros) {
                item(key = "filtros", contentType = "filtros") {
                    ClientesFiltros(
                        filtro = filtro,
                        comVoce = modelo.comVoce,
                        bloqueados = modelo.bloqueados,
                        onFiltro = { escolhido ->
                            filtro = escolhido
                        },
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            val legenda = modelo.resultados
                ?: ClientesTextos.BLOQUEADOS_LEGENDA.takeIf { filtro == FiltroClientes.BLOQUEADOS && mostraLista }
            if (legenda != null) {
                item(key = "legenda") {
                    Text(
                        text = legenda,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = lateral.padding(top = 6.dp),
                    )
                }
            }
            // Com a leitura falhada o cartão do erro continua no alto, antes deste.
            val cartaoSemCadastro = semCadastroConhecido && filtro == FiltroClientes.TODOS && !buscando && modelo.queEscreveram.isNotEmpty()
            fun LazyListScope.semCadastro() {
                if (cartaoSemCadastro) item(key = "sem-cadastro") {
                    CartaoPessoasSemCadastro(
                        quantas = modelo.queEscreveram.size,
                        onClick = { if (!isBusyNow()) semCadastroAberto = true },
                        modifier = lateral.padding(top = 12.dp),
                        enabled = !hostOrExecBusy,
                    )
                }
            }
            if (modelo.vazio != VazioClientes.ERRO) semCadastro()
            if (modelo.vazio != null && !carregando) {
                item(key = "vazio-${modelo.vazio}") {
                    when (modelo.vazio) {
                        VazioClientes.TODOS -> ClientesVazioTodos(
                            texto = if (modelo.queEscreveram.isEmpty()) ClientesTextos.VAZIO_TODOS_TEXTO else ClientesTextos.VAZIO_TODOS_TEXTO_COM_SEM_CADASTRO,
                            onTrazerDosContatos = trazerDosContatos,
                            onCadastrarAMao = novoCliente,
                            onBloquearDosContatos = bloquearDosContatos,
                            modifier = lateral,
                            enabled = !hostOrExecBusy,
                        )
                        VazioClientes.COM_VOCE -> ClientesVazioComVoce(
                            modifier = lateral,
                            robo = roboAgora,
                        )
                        VazioClientes.BLOQUEADOS -> ClientesVazioBloqueados(
                            onBloquearDosContatos = bloquearDosContatos,
                            modifier = lateral,
                            enabled = !hostOrExecBusy,
                        )
                        VazioClientes.SEM_RESULTADO -> EmptyClientsCard(
                            title = ClientesTextos.SEM_RESULTADO_TITULO,
                            detail = ClientesTextos.SEM_RESULTADO_TEXTO,
                            actionLabel = ClientesTextos.LIMPAR_BUSCA,
                            onAction = { query = "" },
                            modifier = lateral.padding(top = 12.dp),
                        )
                        // As outras leituras que falham derrubam o app numa tela própria (OperationalApp); esta (as conversas) fica aqui.
                        VazioClientes.ERRO -> ClientesErro(
                            onTentarDeNovo = onTentarDeNovo,
                            tentando = data.conversationsRetrying,
                            modifier = lateral.padding(top = 12.dp),
                        )
                    }
                }
            }
            if (modelo.vazio == VazioClientes.ERRO) semCadastro()
            if (filtro == FiltroClientes.TODOS && mostraLista) {
                item(key = "trazer-dos-contatos") {
                    Box(lateral.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        LinkContatos(
                            texto = ClientesTextos.LINK_TRAZER_DOS_CONTATOS,
                            onClick = trazerDosContatos,
                            enabled = !hostOrExecBusy,
                        )
                    }
                }
            }

            if (mostraLista) {
                fun LazyListScope.cartaoDePessoas(linhas: List<ClienteLinhaModelo>) = itemsIndexed(
                    items = linhas,
                    key = { _, linha -> linha.chave },
                    contentType = { _, _ -> "pessoa" },
                ) { index, linha ->
                    val isFirst = index == 0
                    Column(
                        modifier = lateral
                            .fillMaxWidth()
                            .then(if (isFirst) Modifier.padding(top = 12.dp) else Modifier)
                            .groupedClientsCardItem(
                                isFirst = isFirst,
                                isLast = index == linhas.lastIndex,
                                backgroundColor = cardBackgroundColor,
                                borderColor = cardBorderColor,
                            ),
                    ) {
                        ClienteLinha(
                            linha = linha,
                            onClick = { abrirPessoa(linha) },
                            comDivisoria = !isFirst,
                            enabled = !hostOrExecBusy,
                        )
                    }
                }
                cartaoDePessoas(modelo.linhas)
                // Buscando, quem não tem cadastro aparece aqui sob o próprio título (o contador "N resultados" inclui os dois).
                if (semCadastroConhecido && buscando && modelo.queEscreveram.isNotEmpty()) {
                    item(key = "titulo-sem-cadastro") {
                        Text(
                            text = ClientesTextos.SEM_CADASTRO_TITULO,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = lateral.padding(top = 20.dp).semantics { heading() },
                        )
                    }
                    cartaoDePessoas(modelo.queEscreveram)
                }
                if (filtro == FiltroClientes.BLOQUEADOS) {
                    item(key = "bloquear-dos-contatos") {
                        Box(lateral.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.CenterEnd) {
                            LinkContatos(
                                texto = ClientesTextos.LINK_BLOQUEAR_DOS_CONTATOS,
                                onClick = bloquearDosContatos,
                                enabled = !hostOrExecBusy,
                            )
                        }
                    }
                }
            }
        }

        // O botão flutuante some na tela de "Nenhum cliente ainda" (o "Cadastrar à mão" já está no meio) e dá lugar à faixa
        // Desfazer. No celular deitado ou baixo ele mora no cabeçalho para não cobrir a seta de "Pessoas sem cadastro".
        // O botão compartilhado já traz 24 dp à direita e 16 embaixo; o offset devolve isso para a faixa caber
        // com a mesma margem dos dois lados.
        if (mostrarFabFlutuante || aviso != null) {
            FabOuAvisoDesfazer(
                aviso = aviso,
                avisoId = avisoId,
                ocupado = hostOrExecBusy,
                reabilitarDesfazer = reabilitarDesfazer,
                esperar = esperarAviso,
                onDesfazer = {
                    if (isBusyNow()) {
                        reabilitarDesfazer++
                        return@FabOuAvisoDesfazer
                    }
                    val paraDesfazer = fotos
                    if (aviso == null || paraDesfazer.isEmpty()) return@FabOuAvisoDesfazer
                    // A faixa só sai quando o host de fato RODA o bloco e a escrita termina sem exceção: se havia outra gravação
                    // em andamento ou o banco falhou, apagar a faixa antes deixaria a pessoa bloqueada sem aviso e sem como desfazer.
                    host.execute {
                        val desfez = try {
                            finishDespiteRotation { acoes.desfazerBloqueios(paraDesfazer, clientesNowEpochMs()) }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (erro: Exception) {
                            reabilitarDesfazer++
                            throw erro
                        }
                        updateScreenAfterSave {
                            if (fotos === paraDesfazer) {
                                aviso = null
                                fotos = emptyList()
                            }
                        }
                        if (desfez) {
                            ClientesTextos.BLOQUEIO_DESFEITO
                        } else {
                            throw FeedbackNotice(ClientesTextos.DESFAZER_RECUSADO)
                        }
                    }
                },
                onSumir = {
                    aviso = null
                    fotos = emptyList()
                },
                fab = {
                    if (mostrarFabFlutuante) LabeledFab(
                        label = ClientesTextos.BOTAO_NOVO_CLIENTE,
                        icon = Icons.Filled.Add,
                        onClick = novoCliente,
                        modifier = Modifier.offset(x = 24.dp, y = 16.dp),
                    )
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = CLIENTS_LIST_HORIZONTAL_PADDING, end = CLIENTS_LIST_HORIZONTAL_PADDING, bottom = 16.dp)
                    .onSizeChanged { alturaDoPePx = it.height },
            )
        }
    }

    if (detalheChave != null && linhaDoDetalhe != null) {
        val linha = linhaDoDetalhe
        val detalhe = remember(
            linha, data.clients, data.messagingBindings, data.conversations, nowEpochMs, roboAgora, data.conversationsFailed, marcasDeErro, storeZoneLoaded,
        ) {
            montarDetalhe(
                linha = linha,
                clients = data.clients,
                bindings = data.messagingBindings,
                sessions = data.conversations,
                now = nowEpochMs,
                zone = data.zone,
                robo = roboAgora,
                conversasLidas = !data.conversationsFailed,
                soADonaDevolve = ErroNaConversa.conversasQueSoADonaDevolve(marcasDeErro, data.messagingBindings, nowEpochMs),
                storeZoneLoaded = storeZoneLoaded,
            )
        }
        val candidatos = remember(data.clients, data.messagingBindings) { candidatosDeCliente(data.clients, data.messagingBindings) }
        // Uma folha por pessoa: a ação guardada no giro para uma que sumiu da lista não pode fechar a ficha de outra.
        key(detalheChave) {
            ClienteDetalheSheet(
                detalhe = detalhe,
                candidatos = candidatos,
                acoes = acoes,
                bindings = returnBindings,
                host = host,
                onFechar = {
                    erroNaFolhaDetalhe = null
                    detalheChave = null
                },
                onEditar = {
                    erroNaFolhaDetalhe = null
                    erroNaFolhaEditar = null
                    editarClienteId = detalhe.clientId
                    editarAberto = true
                    detalheChave = null
                },
                onBloqueou = { texto, bloqueadas ->
                    mostrarBloqueio(texto, bloqueadas)
                },
                onBloquearAntes = { clientId, nomeNoWhatsApp ->
                    host.execute {
                        if (!finishDespiteRotation { acoes.preBloquearCliente(clientId, nomeNoWhatsApp) }) {
                            throw FeedbackNotice(ClientesTextos.CONVERSA_NAO_ENCONTRADA)
                        }
                        updateScreenAfterSave { detalheChave = null }
                        ClientesTextos.bloqueadoAntes(detalhe.nome)
                    }
                },
                dadosCarregados = data.clientsLoaded && data.messagingBindingsLoaded,
                sessoesCarregadas = data.conversationsLoaded && !data.conversationsFailed,
                onErroMudou = { erroNaFolhaDetalhe = it },
            )
        }
    }

    if (linhaParaBloquear != null) {
        // A MESMA pergunta, as mesmas conversas e a mesma gravação do Bloquear da ficha; só não há folha para fechar.
        ConfirmacaoPilula(
            titulo = blockConfirmationTitle(linhaParaBloquear.nome),
            mensagem = BLOCK_CONFIRMATION_MESSAGE,
            confirmar = ClientesTextos.BOTAO_BLOQUEAR,
            destrutiva = true,
            ocupado = hostOrExecBusy,
            podeConfirmar = data.messagingBindingsLoaded,
            onConfirmar = {
                if (isBusyNow()) return@ConfirmacaoPilula
                bloquearChave = null
                val ids = conversasParaBloquear(linhaParaBloquear, data.messagingBindings)
                val nome = linhaParaBloquear.nome
                host.execute {
                    val bloqueadas = finishDespiteRotation { acoes.bloquearComFotos(ids) }
                    if (bloqueadas.isEmpty()) throw FeedbackNotice(ClientesTextos.CONVERSA_NAO_ENCONTRADA)
                    executionState?.markCommitted()
                    // Se a tela girou ou saiu no meio, a faixa Desfazer não existe mais: o aviso do topo diz como desbloquear.
                    val mostrouFaixa = updateScreenAfterSave(isActive = telaMontada::get) {
                        mostrarBloqueio(ClientesTextos.bloqueadoAviso(nome), bloqueadas)
                    }
                    if (mostrouFaixa) "" else ClientesTextos.bloqueadoSemDesfazerAviso(nome)
                }
            },
            onCancelar = { if (!isBusyNow()) bloquearChave = null },
        )
    }

    if (editarAberto && (editarClienteId == null || (clienteEmEdicao != null && remocaoEmEdicao != null))) {
        // Uma folha por cliente (ou a de "novo"): o rascunho digitado numa não pode aparecer na outra.
        key(editarClienteId ?: "novo") {
            val nomeNoWhatsApp = remember(clienteEmEdicao, data.messagingBindings) {
                clienteEmEdicao?.let { nomeNoWhatsAppDe(it, data.messagingBindings) }
            }
            val conversasDoCliente = remember(data.messagingBindings, editarClienteId) {
                data.messagingBindings.filter { it.clientId != null && it.clientId == editarClienteId }
            }
            ClienteEditarSheet(
                cliente = clienteEmEdicao,
                clientes = data.clients,
                nomeNoWhatsApp = nomeNoWhatsApp,
                conversasDoCliente = conversasDoCliente,
                remocao = if (clienteEmEdicao == null) PodeRemover.Pode else remocaoEmEdicao ?: PodeRemover.Pode,
                zone = data.zone,
                nomesDosBairros = nomesDosBairros,
                db = db,
                acoes = acoes,
                host = host,
                onFechar = {
                    erroNaFolhaEditar = null
                    editarAberto = false
                    editarClienteId = null
                },
                onUsarCliente = { nome ->
                    erroNaFolhaEditar = null
                    query = nome
                    semCadastroAberto = false
                    filtro = FiltroClientes.TODOS
                    editarAberto = false
                    editarClienteId = null
                },
                onErroMudou = { erroNaFolhaEditar = it },
                clientsLoaded = data.clientsLoaded,
                remocaoCarregada = data.messagingBindingsLoaded && storeZoneLoaded,
            )
        }
    }

    ContatosFluxoTela(
        fluxo = fluxoContatos,
        db = db,
        fonte = agendaDoCelular,
        clientes = data.clients,
        conversas = data.messagingBindings,
        // O MESMO aviso do celular que a tela usa nas outras ações (ClientesAcoes): quem deixa de esperar sai da bandeja.
        criarImportacao = {
            val aviso: (String) -> Unit = { alerts.ownerReturned(it) }
            if (fonteDeContatos == null) {
                importacaoDosContatos(appContext, db, onLeftWaiting = aviso, onCancelledConfirmations = onCancelledConfirmations)
            } else {
                ContatosImportacao(db, fonteDeContatos, onLeftWaiting = aviso, onCancelledConfirmations = onCancelledConfirmations)
            }
        },
        bancoCarregado = data.clientsLoaded && data.messagingBindingsLoaded,
    )
}

/** No celular deitado ou de tela baixa o "Novo cliente" sobe para o cabeçalho, para nunca cobrir a seta de "Pessoas sem cadastro". */
@Composable
private fun BotaoNovoClienteNoTopo(
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(ClientesTextos.BOTAO_NOVO_CLIENTE, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** "Trazer dos contatos" e "Bloquear dos contatos": o texto em cobre com o ícone da agenda, no canto direito. */
@Composable
private fun LinkContatos(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val cores = MaterialTheme.colorScheme
    val tom = if (enabled) cores.primary else cores.onSurfaceVariant
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = { if (enabled) onClick() })
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Contacts, contentDescription = null, tint = tom, modifier = Modifier.size(20.dp))
        Text(
            text = texto,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
            color = tom,
        )
    }
}

@Composable
private fun ClientSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = ClientesTextos.DESCRICAO_BUSCA },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        interactionSource = interactionSource,
        decorationBox = { innerTextField ->
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(start = 16.dp, end = if (query.isNotEmpty()) 4.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            DicaDaBusca(placeholder, curta = ClientesTextos.BUSCA_CURTA)
                        }
                        innerTextField()
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = ClientesTextos.LIMPAR_BUSCA,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
    )
}

internal fun Modifier.groupedClientsCardItem(
    isFirst: Boolean,
    isLast: Boolean,
    backgroundColor: Color,
    borderColor: Color,
    borderWidth: Dp = 1.dp,
): Modifier {
    val shape = when {
        isFirst && isLast -> CLIENTS_CARD_SHAPE_SINGLE
        isFirst -> CLIENTS_CARD_SHAPE_TOP
        isLast -> CLIENTS_CARD_SHAPE_BOTTOM
        else -> RectangleShape
    }
    return this
        .clip(shape)
        .background(backgroundColor, shape)
        .drawWithCache {
            val stroke = borderWidth.toPx()
            val half = stroke / 2f
            val w = size.width
            val h = size.height
            val maxR = minOf(CLIENTS_CARD_CORNER_RADIUS.toPx(), w / 2f, h / 2f)
            val r = (maxR - half).coerceAtLeast(0f)
            val path = when {
                w <= stroke || h <= 0f -> null
                isFirst && isLast -> null
                isFirst -> Path().apply {
                    moveTo(half, h)
                    lineTo(half, half + r)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(half, half, half + 2f * r, half + 2f * r),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - half - r, half)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(w - half - 2f * r, half, w - half, half + 2f * r),
                            startAngleDegrees = 270f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - half, h)
                }
                isLast -> Path().apply {
                    moveTo(half, 0f)
                    lineTo(half, h - half - r)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(half, h - half - 2f * r, half + 2f * r, h - half),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = -90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - half - r, h - half)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(w - half - 2f * r, h - half - 2f * r, w - half, h - half),
                            startAngleDegrees = 90f,
                            sweepAngleDegrees = -90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - half, 0f)
                }
                else -> null
            }
            val strokeStyle = Stroke(width = stroke)
            onDrawWithContent {
                drawContent()
                if (w <= stroke || h <= 0f) return@onDrawWithContent
                when {
                    isFirst && isLast -> {
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(half, half),
                            size = Size(w - stroke, (h - stroke).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(r, r),
                            style = strokeStyle,
                        )
                    }
                    path != null -> {
                        drawPath(path = path, color = borderColor, style = strokeStyle)
                    }
                    else -> {
                        drawLine(
                            color = borderColor,
                            start = Offset(half, 0f),
                            end = Offset(half, h),
                            strokeWidth = stroke,
                        )
                        drawLine(
                            color = borderColor,
                            start = Offset(w - half, 0f),
                            end = Offset(w - half, h),
                            strokeWidth = stroke,
                        )
                    }
                }
            }
        }
}

internal const val WAITING_RETURN_LABEL = ClientesTextos.BOTAO_DEVOLVER

/**
 * Cartão do topo da tela Clientes (desenho aprovado 18/12): quem pediu para falar com a loja e está esperando, cada um com o botão
 * "Devolver ao robô". Os botões têm no mínimo 48dp e descem para baixo do nome quando a letra está grande ou a tela estreita.
 * O texto de ajuda NÃO promete volta sozinha (D1): pedido sem resposta só volta quando o dono devolve.
 */
@Composable
private fun WaitingForStoreCard(
    waiting: List<WaitingForStore>,
    nowEpochMs: Long,
    busy: Boolean,
    stackButton: Boolean,
    onReturn: (WaitingForStore) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CLIENTS_CARD_SHAPE_SINGLE,
        color = BarberColors.WaitingCard,
        border = BorderStroke(1.dp, BarberColors.WaitingBorder),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = ClientesTextos.esperandoTitulo(waiting.size),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = BarberColors.WaitingTitle,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = ClientesTextos.ESPERANDO_AJUDA,
                    style = MaterialTheme.typography.bodyMedium,
                    color = BarberColors.WaitingHelp,
                )
            }
            waiting.forEachIndexed { index, request ->
                if (index > 0) HorizontalDivider(thickness = 1.dp, color = BarberColors.WaitingBorder.copy(alpha = 0.4f))
                WaitingForStoreRow(
                    request = request,
                    askedAgo = formatAskedAgo(request.requestedAt, nowEpochMs),
                    busy = busy,
                    stackButton = stackButton,
                    onReturn = { onReturn(request) },
                )
            }
        }
    }
}

@Composable
private fun WaitingForStoreRow(
    request: WaitingForStore,
    askedAgo: String,
    busy: Boolean,
    stackButton: Boolean,
    onReturn: () -> Unit,
) {
    val initials = remember(request.name) { nameInitials(request.name) }
    @Composable
    fun Identity(modifier: Modifier) {
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape).background(BarberColors.WaitingAvatar),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    color = BarberColors.WaitingTitle,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = request.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = askedAgo,
                    style = MaterialTheme.typography.bodyMedium,
                    color = BarberColors.WaitingHelp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    @Composable
    fun ReturnButton(modifier: Modifier) {
        Button(
            onClick = onReturn,
            enabled = !busy,
            modifier = modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "$WAITING_RETURN_LABEL: ${request.name}" },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = Color.White),
        ) {
            Text(WAITING_RETURN_LABEL, maxLines = 2, textAlign = TextAlign.Center)
        }
    }
    if (stackButton) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Identity(Modifier.fillMaxWidth())
            ReturnButton(Modifier.fillMaxWidth())
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Identity(Modifier.weight(1f))
            ReturnButton(Modifier)
        }
    }
}

@Composable
private fun EmptyClientsCard(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
