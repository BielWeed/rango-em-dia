package com.barberflow.app.clientesconversas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.LocalStoreZoneLoaded
import com.barberflow.app.adega.data.PedidosAoApagar
import com.barberflow.app.adega.data.PedidosMudaram
import com.barberflow.app.adega.data.pedidosAoApagar
import com.barberflow.app.clientes.clientPhoneErrorText
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.clientes.findDuplicateClientByPhone
import com.barberflow.app.clientes.formatClientSavedAddress
import com.barberflow.app.clientes.formatLastOrderLabel
import com.barberflow.app.clientes.formatDuplicatePhoneWarning
import com.barberflow.app.clientes.isValidClientPhone
import com.barberflow.app.clientes.trimUnicodeSpaces
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.messaging.OwnerNotice
import com.barberflow.app.messaging.OwnerNoticeDelivery
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.app.ui.theme.BarberColors
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.screens.canDismissClientesSheet
import com.barberflow.app.screens.clientesNowEpochMs
import com.barberflow.app.screens.saveAdegaClient
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.FolhaSemVoltarProprio
import com.barberflow.app.ui.VoltarDaFolha
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.rememberFechamentoDaFolha
import com.barberflow.app.ui.runInsideOverlay
import com.barberflow.app.ui.topoLivreDaFolha
import com.barberflow.app.ui.updateScreenAfterSave
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException

/** O que a folha de editar diz no lugar do link "Remover cliente" quando não dá para remover. Nulo: pode remover. */
internal fun textoRemocaoRecusada(motivo: PodeRemover): String? = when (motivo) {
    PodeRemover.Pode -> null
    PodeRemover.TemPedidos -> ClientesTextos.REMOVER_RECUSADO_PEDIDOS
    PodeRemover.NaoExiste -> ClientesTextos.CLIENTE_APAGADO
}

/**
 * Cadastrar ([cliente] nulo) ou editar um cliente (04g a 04i). É o formulário que morava na tela Clientes, agora numa folha
 * própria, com o "Remover cliente" no pé.
 *
 * [remocao] é a regra de remover lida dos pedidos que a tela já carregou ([podeRemoverDe]): serve só para mostrar o link
 * ou a recusa. Quem decide mesmo é o [acoes] dentro de uma transação, e a recusa de lá também chega aqui (um pedido que
 * entrou depois de a folha abrir não deixa remover).
 * [nomesDosBairros]: o nome de cada bairro pelo id, só para escrever o endereço salvo do cliente no resumo do cadastro.
 *
 * Esta folha NUNCA grava idade nem aviso LGPD: salvar guarda só nome e telefone ([saveAdegaClient] preserva o resto). "Apagar dados"
 * é o direito de apagamento (LGPD) que a tela de sempre já tinha, e fica ao lado de "Remover cliente": remover só vale com zero pedidos
 * e some com o cadastro; apagar dados guarda os pedidos no histórico, sem identificar a pessoa.
 * [nomeNoWhatsApp]: o nome que o WhatsApp mostra, para o aviso "No WhatsApp aparece como…"; nulo: sem aviso.
 * [onUsarCliente]: o dono viu que o telefone já era de outro cliente e quer ir para ele (a tela filtra a lista por esse nome).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClienteEditarSheet(
    cliente: ClientEntity?,
    clientes: List<ClientEntity>,
    nomeNoWhatsApp: String?,
    conversasDoCliente: List<MessagingBindingEntity>,
    remocao: PodeRemover,
    zone: ZoneId,
    nomesDosBairros: Map<String, String>,
    db: AppDatabase,
    acoes: ClientesAcoes,
    host: ScreenHost,
    onFechar: () -> Unit,
    onUsarCliente: (String) -> Unit,
    onErroMudou: (String?) -> Unit = {},
    clientsLoaded: Boolean = true,
    remocaoCarregada: Boolean = true,
) {
    val contexto = LocalContext.current.let { it.applicationContext ?: it }
    val ocupadoAgora by rememberUpdatedState(host.busy)
    val clientsLoadedAgora by rememberUpdatedState(clientsLoaded)
    val remocaoCarregadaAgora by rememberUpdatedState(remocaoCarregada)
    val onErroMudouAgora by rememberUpdatedState(onErroMudou)
    val storeZoneLoaded = LocalStoreZoneLoaded.current
    val sheetMounted = remember { AtomicBoolean(true) }
    DisposableEffect(sheetMounted) {
        sheetMounted.set(true)
        onDispose { sheetMounted.set(false) }
    }
    val executionState = LocalOperationalExecutionState.current
    val currentExecutionState by rememberUpdatedState(executionState)
    val hostOrExecBusy = host.busy || executionState?.busy == true
    fun isBusyNow(): Boolean = ocupadoAgora ||
        currentExecutionState?.busy == true ||
        currentExecutionState?.inFlight?.get() == true
    val executionFailureSeq = executionState?.failureSeq ?: 0
    val executionCommitSeq = executionState?.commitSeq ?: 0
    // O nome de quando a folha abriu: se o robô renomear o cliente enquanto a folha está aberta, salvar só o telefone não pode
    // desfazer o nome novo (saveAdegaClient compara o nome enviado com ESTE, não com o que o banco tem agora).
    val nomeInicial = rememberSaveable(cliente?.id) { cliente?.name.orEmpty() }
    var nome by rememberSaveable { mutableStateOf(nomeInicial) }
    var telefone by rememberSaveable { mutableStateOf(cliente?.phone.orEmpty()) }
    var erroNome by rememberSaveable { mutableStateOf(false) }
    var erroTelefone by rememberSaveable { mutableStateOf(false) }
    var erro by rememberSaveable { mutableStateOf<String?>(null) }
    var duplicadoId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmandoRemocao by rememberSaveable { mutableStateOf(false) }
    var confirmandoApagar by rememberSaveable { mutableStateOf(false) }
    // O id do cliente novo nasce junto com a folha: tocar duas vezes em Adicionar grava o MESMO cliente, não dois.
    val idNovo = rememberSaveable { UUID.randomUUID().toString() }
    val editando = cliente != null
    val duplicado = duplicadoId?.let { id -> clientes.firstOrNull { it.id == id } }
    val duplicadoAguardandoCarga = duplicadoId != null && !clientsLoaded
    // A recusa de agora (dentro da transação) vale mais que a que a folha calculou ao abrir.
    var recusaAgora by rememberSaveable { mutableStateOf<String?>(null) }
    val recusa = recusaAgora ?: textoRemocaoRecusada(remocao)
    // Ação iniciada por esta folha: após giro, fecha quando gravar ou traz a falha/recusa para dentro dela.
    var salvandoAcao by rememberSaveable { mutableStateOf<String?>(null) }
    var salvandoAlvoId by rememberSaveable { mutableStateOf<String?>(null) }
    var salvandoNome by rememberSaveable { mutableStateOf("") }
    var salvandoTelefone by rememberSaveable { mutableStateOf("") }
    var salvandoSemMudanca by rememberSaveable { mutableStateOf(false) }
    var falhaSeqAoIniciar by rememberSaveable { mutableIntStateOf(0) }
    var commitSeqAoIniciar by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(executionState, host.busy, executionState?.busy, salvandoAcao, falhaSeqAoIniciar, executionFailureSeq) {
        val acao = salvandoAcao ?: return@LaunchedEffect
        val state = executionState ?: return@LaunchedEffect
        if (host.busy || state.busy || state.inFlight.get()) return@LaunchedEffect
        if (executionFailureSeq < falhaSeqAoIniciar) {
            // O Android matou o app e o contador recomeçou: ainda não se sabe se gravou, quem responde é o banco.
            falhaSeqAoIniciar = executionFailureSeq
        } else if (executionFailureSeq != falhaSeqAoIniciar) {
            salvandoAcao = null
            salvandoAlvoId = null
            state.claimFailure()?.let { mensagem ->
                // Recusa de remoção volta para a faixa própria na folha (não duplica em ErroDaFolha).
                if (acao == "remover" &&
                    (mensagem == ClientesTextos.REMOVER_RECUSADO_PEDIDOS || mensagem == ClientesTextos.CLIENTE_APAGADO)
                ) {
                    recusaAgora = mensagem
                    onErroMudouAgora(mensagem.takeIf { it == ClientesTextos.CLIENTE_APAGADO })
                } else {
                    erro = mensagem
                    onErroMudouAgora(mensagem)
                }
            }
        }
    }
    LaunchedEffect(
        executionState,
        host.busy,
        executionState?.busy,
        clientsLoaded,
        salvandoAcao,
        salvandoAlvoId,
        clientes,
        cliente,
        falhaSeqAoIniciar,
        executionFailureSeq,
        commitSeqAoIniciar,
        executionCommitSeq,
    ) {
        val acao = salvandoAcao ?: return@LaunchedEffect
        val alvoId = salvandoAlvoId ?: return@LaunchedEffect
        val state = executionState ?: return@LaunchedEffect
        if (host.busy || state.busy || state.inFlight.get() || !clientsLoaded || executionFailureSeq != falhaSeqAoIniciar) {
            return@LaunchedEffect
        }
        if (executionCommitSeq < commitSeqAoIniciar) {
            commitSeqAoIniciar = executionCommitSeq
        }
        val concluidaNoBanco = when (acao) {
            "novo" -> clientes.any { it.id == alvoId }
            "editar" -> {
                val atual = cliente?.takeIf { it.id == alvoId } ?: clientes.firstOrNull { it.id == alvoId }
                atual != null && (
                    salvandoSemMudanca || (
                        atual.phone == salvandoTelefone &&
                            (salvandoNome == nomeInicial.trimUnicodeSpaces() || atual.name == salvandoNome)
                        )
                    )
            }
            "remover" -> clientes.none { it.id == alvoId }
            "apagar" -> clientes.none { it.id == alvoId && it.anonymizedAt == null }
            else -> false
        }
        if (executionCommitSeq != commitSeqAoIniciar || concluidaNoBanco) {
            salvandoAcao = null
            salvandoAlvoId = null
            onFechar()
        }
    }

    fun salvar() {
        if (isBusyNow() || !clientsLoadedAgora) return
        val nomeLimpo = nome.trimUnicodeSpaces()
        val telefoneLimpo = telefone.trimUnicodeSpaces()
        val nomeOk = nomeLimpo.isNotEmpty()
        val telefoneOk = isValidClientPhone(telefoneLimpo)
        erroNome = !nomeOk
        erroTelefone = !telefoneOk
        erro = null
        onErroMudouAgora(null)
        if (!nomeOk || !telefoneOk) return
        val existenteId = cliente?.id
        val alvoId = existenteId ?: idNovo
        falhaSeqAoIniciar = executionState?.failureSeq ?: 0
        commitSeqAoIniciar = executionState?.commitSeq ?: 0
        salvandoAcao = if (existenteId == null) "novo" else "editar"
        salvandoAlvoId = alvoId
        salvandoNome = nomeLimpo
        salvandoTelefone = telefoneLimpo
        salvandoSemMudanca = cliente != null && cliente.name == nomeLimpo && cliente.phone == telefoneLimpo
        host.execute {
            runInsideOverlay(
                onError = {
                    salvandoAcao = null
                    salvandoAlvoId = null
                    erro = it
                    onErroMudouAgora(it)
                },
                isActive = sheetMounted::get,
            ) {
                finishDespiteRotation {
                    // Cliente apagado ou anonimizado enquanto a folha estava aberta: saveAdegaClient recusa, na própria transação.
                    saveAdegaClient(
                        db = db,
                        editingClientId = existenteId,
                        name = nomeLimpo,
                        phone = telefoneLimpo,
                        nowEpochMs = clientesNowEpochMs(),
                        newClientId = alvoId,
                        initialName = if (existenteId != null) nomeInicial else null,
                    )
                }
                executionState?.markCommitted()
                updateScreenAfterSave(isActive = sheetMounted::get) {
                    salvandoAcao = null
                    salvandoAlvoId = null
                    onErroMudouAgora(null)
                    onFechar()
                }
                ClientesTextos.CLIENTE_SALVO
            }
        }
    }

    fun salvarConferindoTelefone() {
        if (isBusyNow() || !clientsLoadedAgora) return
        val nomeLimpo = nome.trimUnicodeSpaces()
        val telefoneLimpo = telefone.trimUnicodeSpaces()
        val nomeOk = nomeLimpo.isNotEmpty()
        val telefoneOk = isValidClientPhone(telefoneLimpo)
        erroNome = !nomeOk
        erroTelefone = !telefoneOk
        erro = null
        onErroMudouAgora(null)
        if (!nomeOk || !telefoneOk) return
        val outro = findDuplicateClientByPhone(
            phone = telefoneLimpo,
            clients = clientes,
            excludeClientId = cliente?.id,
            originalPhone = cliente?.phone,
        )
        if (outro != null) duplicadoId = outro.id else salvar()
    }

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { alvo -> alvo != SheetValue.Hidden || canDismissClientesSheet(isBusyNow()) },
    )
    val fechamento = rememberFechamentoDaFolha(
        sheetState = sheetState,
        podeFechar = canDismissClientesSheet(host.busy || currentExecutionState?.busy == true),
        onFechar = { if (canDismissClientesSheet(isBusyNow())) onFechar() },
        podeFecharAoVivo = { canDismissClientesSheet(isBusyNow()) },
    )
    ModalBottomSheet(
        onDismissRequest = fechamento.aoDispensar,
        modifier = Modifier.topoLivreDaFolha(),
        sheetState = sheetState,
        properties = FolhaSemVoltarProprio,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        VoltarDaFolha(fechamento)
        val cores = MaterialTheme.colorScheme
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = if (editando) ClientesTextos.EDITAR_TITULO else ClientesTextos.BOTAO_NOVO_CLIENTE,
                style = MaterialTheme.typography.headlineSmall,
                color = cores.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            OutlinedTextField(
                value = nome,
                onValueChange = {
                    if (isBusyNow()) return@OutlinedTextField
                    salvandoAcao = null
                    salvandoAlvoId = null
                    nome = it
                    if (erroNome && it.isNotBlank()) erroNome = false
                    erro = null
                    onErroMudouAgora(null)
                },
                label = { Text(ClientesTextos.CAMPO_NOME) },
                // Não aceita edição enquanto a gravação está em curso (evita limpar o controle de gravação e editar por cima).
                readOnly = hostOrExecBusy,
                singleLine = true,
                isError = erroNome,
                supportingText = if (erroNome) {
                    { Text(ClientesTextos.INFORME_NOME, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = telefone,
                onValueChange = {
                    if (isBusyNow()) return@OutlinedTextField
                    salvandoAcao = null
                    salvandoAlvoId = null
                    telefone = it
                    duplicadoId = null
                    if (erroTelefone && isValidClientPhone(it)) erroTelefone = false
                    erro = null
                    onErroMudouAgora(null)
                },
                label = { Text(ClientesTextos.CAMPO_TELEFONE) },
                // Na edição, telefone vazio mostra "Sem telefone" já no campo (04g). O texto vem de uma transformação visual, e
                // não de um placeholder, porque o placeholder só aparece com o campo em foco e com a etiqueta levantada.
                placeholder = if (editando) null else ({ Text(ClientesTextos.TELEFONE_EXEMPLO) }),
                visualTransformation = if (editando) SemTelefone(cores.outline) else VisualTransformation.None,
                // Não aceita edição enquanto a gravação está em curso (evita limpar o controle de gravação e editar por cima).
                readOnly = hostOrExecBusy,
                singleLine = true,
                isError = erroTelefone,
                supportingText = if (erroTelefone) {
                    { Text(clientPhoneErrorText(telefone), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
            if (editando && nomeNoWhatsApp != null) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = cores.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = ClientesTextos.noWhatsAppApareceComo(nomeNoWhatsApp),
                        style = MaterialTheme.typography.bodySmall,
                        color = cores.onSurfaceVariant,
                    )
                }
            }
            ErroDaFolha(erro)
            if (cliente != null) ResumoDoCadastro(cliente, zone, nomesDosBairros, storeZoneLoaded = storeZoneLoaded)

            if (duplicado != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    shape = MaterialTheme.shapes.medium,
                    color = cores.primaryContainer,
                    border = BorderStroke(1.dp, cores.primary),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = formatDuplicatePhoneWarning(duplicado.name),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cores.onPrimaryContainer,
                        )
                        Button(
                            enabled = !hostOrExecBusy && clientsLoaded,
                            onClick = { if (!isBusyNow() && clientsLoadedAgora) onUsarCliente(duplicado.name) },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(ClientesTextos.USAR_ESSE_CLIENTE, style = MaterialTheme.typography.labelLarge) }
                        OutlinedButton(
                            enabled = !hostOrExecBusy && clientsLoaded,
                            onClick = { salvar() },
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, cores.primary),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.onPrimaryContainer),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(ClientesTextos.SALVAR_MESMO_ASSIM, style = MaterialTheme.typography.labelLarge) }
                    }
                }
            } else {
                if (duplicadoAguardandoCarga) {
                    Text(
                        text = "Carregando…",
                        style = MaterialTheme.typography.bodySmall,
                        color = cores.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                Button(
                    enabled = !hostOrExecBusy && clientsLoaded && !duplicadoAguardandoCarga,
                    onClick = { salvarConferindoTelefone() },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Text(
                        text = if (editando) ClientesTextos.SALVAR_CLIENTE else ClientesTextos.ADICIONAR_CLIENTE,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            if (editando) {
                if (recusa == null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            enabled = !hostOrExecBusy && remocaoCarregada,
                            onClick = { if (!isBusyNow() && remocaoCarregadaAgora) confirmandoRemocao = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(ClientesTextos.REMOVER_CLIENTE, style = MaterialTheme.typography.labelLarge, color = cores.error)
                        }
                        Text(
                            text = if (remocaoCarregada) ClientesTextos.REMOVER_AVISO else "Carregando…",
                            style = MaterialTheme.typography.bodySmall,
                            color = cores.onSurfaceVariant,
                            modifier = if (!remocaoCarregada) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                        )
                    }
                } else {
                    // A recusa fica escrita na folha (não some em segundos como um aviso): é a razão de não haver o link.
                    Surface(
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        shape = RoundedCornerShape(12.dp),
                        color = cores.secondary,
                        contentColor = cores.onSecondary,
                    ) {
                        Text(text = recusa, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
                    }
                }
            }

            if (editando) {
                OutlinedButton(
                    enabled = !hostOrExecBusy,
                    onClick = { if (!isBusyNow()) confirmandoApagar = true },
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cores.error),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(ClientesTextos.APAGAR_DADOS, style = MaterialTheme.typography.labelLarge) }
            }

            TextButton(
                enabled = canDismissClientesSheet(hostOrExecBusy),
                onClick = { if (canDismissClientesSheet(isBusyNow())) onFechar() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(ClientesTextos.CANCELAR, style = MaterialTheme.typography.labelLarge) }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (confirmandoApagar && cliente != null) {
        // Sem saber, a pergunta não fala deles, e a exclusão confere de novo antes de gravar.
        val pedidos = pedidosNaConfirmacao(db, cliente.id) ?: PedidosAoApagar()
        ConfirmacaoPilula(
            titulo = ClientesTextos.apagarDadosTitulo(cliente.name),
            mensagem = ClientesTextos.apagarDadosMensagem(
                bloqueadoAntes = conversasDoCliente.any { isContactPreBlock(it) },
                pedidos = listOfNotNull(
                    ClientesTextos.apagarDadosPedidosFora(pedidos.fora, cliente.name.trim(), podeRemover = recusa == null),
                    ClientesTextos.apagarDadosPedidosDeOutros(pedidos),
                ),
            ),
            confirmar = ClientesTextos.APAGAR_DADOS_CONFIRMAR,
            destrutiva = true,
            ocupado = hostOrExecBusy,
            onCancelar = { if (!isBusyNow()) confirmandoApagar = false },
            onConfirmar = {
                if (isBusyNow()) return@ConfirmacaoPilula
                confirmandoApagar = false
                val vistos = pedidos
                erro = null
                onErroMudouAgora(null)
                falhaSeqAoIniciar = executionState?.failureSeq ?: 0
                commitSeqAoIniciar = executionState?.commitSeq ?: 0
                salvandoAcao = "apagar"
                salvandoAlvoId = cliente.id
                host.execute {
                    runInsideOverlay(
                        onError = {
                            salvandoAcao = null
                            salvandoAlvoId = null
                            erro = it
                            onErroMudouAgora(it)
                        },
                        isActive = sheetMounted::get,
                    ) {
                        val resultado = finishDespiteRotation {
                            val atual = db.adegaCustomers().client(cliente.id)
                                ?: throw FeedbackNotice(ClientesTextos.CLIENTE_APAGADO)
                            if (atual.anonymizedAt != null) {
                                null
                            } else {
                                val ligadas = db.clientesDao().bindingsOfClientAll(cliente.id)
                                val nomes = listOf(atual.name) + ligadas.map { it.displayLabel }
                                val apagado = try {
                                    RoomCustomerRepository(db).eraseClientByOwner(cliente.id, clientesNowEpochMs(), vistos)
                                } catch (_: PedidosMudaram) {
                                    throw FeedbackNotice(ClientesTextos.APAGAR_PEDIDOS_MUDARAM)
                                }
                                apagado.also { apagou ->
                                    if (apagou is EraseResult.Erased) {
                                        // O aviso na bandeja leva o nome que acabou de ser apagado. Aqui dentro para o giro da tela não o deixar para trás.
                                        for (conversa in ligadas.map { it.conversationId }) {
                                            StoreRequestAlerts(contexto).ownerReturned(conversa)
                                            OwnerNoticeDelivery.deliver(contexto, db, OwnerNotice.DadosApagados(conversa, nomes))
                                        }
                                    }
                                }
                            }
                        }
                        when (resultado) {
                            null -> {
                                executionState?.markCommitted()
                                updateScreenAfterSave(isActive = sheetMounted::get) {
                                    salvandoAcao = null
                                    salvandoAlvoId = null
                                    onErroMudouAgora(null)
                                    onFechar()
                                }
                                ClientesTextos.DADOS_JA_APAGADOS
                            }
                            is EraseResult.Erased -> {
                                executionState?.markCommitted()
                                updateScreenAfterSave(isActive = sheetMounted::get) {
                                    salvandoAcao = null
                                    salvandoAlvoId = null
                                    onErroMudouAgora(null)
                                    onFechar()
                                }
                                if (resultado.openOrdersKept > 0) ClientesTextos.DADOS_APAGADOS_PEDIDO_ABERTO else ClientesTextos.DADOS_APAGADOS
                            }
                            EraseResult.NotFound -> throw FeedbackNotice(ClientesTextos.CLIENTE_APAGADO)
                        }
                    }
                }
            },
        )
    }

    if (confirmandoRemocao && cliente != null) {
        val fora = pedidosNaConfirmacao(db, cliente.id, aoFalhar = {
            confirmandoRemocao = false
            erro = ClientesTextos.REMOVER_NAO_CONFERIDO
            onErroMudouAgora(ClientesTextos.REMOVER_NAO_CONFERIDO)
        })?.fora
        ConfirmacaoPilula(
            titulo = ClientesTextos.removerTitulo(cliente.name),
            mensagem = ClientesTextos.removerMensagem(
                temBloqueada = conversasDoCliente.any { it.blocked },
                temAtiva = conversasDoCliente.any { !it.blocked },
            ) + fora?.let(ClientesTextos::removerPedidosFora)?.let { " $it" }.orEmpty(),
            podeConfirmar = fora != null,
            confirmar = ClientesTextos.REMOVER_CONFIRMAR,
            destrutiva = true,
            ocupado = hostOrExecBusy,
            confirmarHabilitado = !hostOrExecBusy && fora != null && remocaoCarregada,
            onCancelar = { if (!isBusyNow()) confirmandoRemocao = false },
            onConfirmar = {
                if (isBusyNow() || !remocaoCarregadaAgora) return@ConfirmacaoPilula
                confirmandoRemocao = false
                erro = null
                onErroMudouAgora(null)
                falhaSeqAoIniciar = executionState?.failureSeq ?: 0
                commitSeqAoIniciar = executionState?.commitSeq ?: 0
                salvandoAcao = "remover"
                salvandoAlvoId = cliente.id
                host.execute {
                    runInsideOverlay(
                        onError = {
                            salvandoAcao = null
                            salvandoAlvoId = null
                            erro = it
                            onErroMudouAgora(it)
                        },
                        isActive = sheetMounted::get,
                    ) {
                        when (val r = finishDespiteRotation { acoes.removerCliente(cliente.id, clientesNowEpochMs()) }) {
                            ResultadoRemocao.Removido -> {
                                executionState?.markCommitted()
                                updateScreenAfterSave(isActive = sheetMounted::get) {
                                    salvandoAcao = null
                                    salvandoAlvoId = null
                                    onErroMudouAgora(null)
                                    onFechar()
                                }
                                ClientesTextos.CLIENTE_REMOVIDO
                            }
                            is ResultadoRemocao.Recusado -> {
                                val texto = textoRemocaoRecusada(r.motivo)
                                val atualizou = updateScreenAfterSave(isActive = sheetMounted::get) {
                                    salvandoAcao = null
                                    salvandoAlvoId = null
                                    recusaAgora = texto
                                    onErroMudouAgora(texto?.takeIf { it == ClientesTextos.CLIENTE_APAGADO })
                                }
                                if (!atualizou && !texto.isNullOrBlank()) throw FeedbackNotice(texto)
                                ""
                            }
                        }
                    }
                }
            },
        )
    }
}

/** Os pedidos que a confirmação precisa citar. Lidos cada vez que ela abre; nulo até chegarem. */
@Composable
private fun pedidosNaConfirmacao(db: AppDatabase, clientId: String, aoFalhar: () -> Unit = {}): PedidosAoApagar? {
    var pedidos by remember(clientId) { mutableStateOf<PedidosAoApagar?>(null) }
    val falhou by rememberUpdatedState(aoFalhar)
    LaunchedEffect(clientId) {
        try {
            pedidos = pedidosAoApagar(db, clientId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            falhou()
        }
    }
    return pedidos
}

/**
 * O que a dona vê do cadastro ao editar: último pedido, endereço salvo e o selo "18+ confirmado". Só mostra, nunca grava: idade e
 * endereço são do robô de pedidos. Cliente anonimizado não chega aqui (a lista não o mostra).
 */
@Composable
private fun ResumoDoCadastro(
    cliente: ClientEntity,
    zone: ZoneId,
    nomesDosBairros: Map<String, String>,
    storeZoneLoaded: Boolean = true,
) {
    if (cliente.anonymizedAt != null) return
    val endereco = formatClientSavedAddress(
        savedAddress = cliente.savedAddress,
        savedReference = cliente.savedReference,
        neighborhoodName = cliente.savedNeighborhoodId?.let { nomesDosBairros[it] },
    )
    if (cliente.lastOrderAt == null && endereco == null && cliente.age18ConfirmedAt == null) return
    val cores = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = cores.surfaceVariant) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (cliente.lastOrderAt != null && !storeZoneLoaded) "Carregando…" else formatLastOrderLabel(cliente.lastOrderAt, zone),
                style = MaterialTheme.typography.bodySmall,
                color = cores.onSurfaceVariant,
            )
            if (endereco != null) {
                Text(
                    text = ClientesTextos.enderecoSalvo(endereco),
                    style = MaterialTheme.typography.bodySmall,
                    color = cores.onSurface,
                )
            }
            if (cliente.age18ConfirmedAt != null) {
                Surface(shape = CircleShape, color = cores.tertiaryContainer, modifier = Modifier.padding(top = 2.dp)) {
                    Text(
                        text = ClientesTextos.SELO_18_CONFIRMADO,
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold),
                        color = BarberColors.OkText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

/**
 * Mostra "Sem telefone" no campo vazio (04g) sem mudar o que o campo guarda. Com a etiqueta levantada pelo texto
 * "transformado" o campo parece preenchido, mas quem digita começa do zero: o mapa de posições manda o cursor para 0.
 */
private class SemTelefone(private val cor: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (text.isNotEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val aviso = AnnotatedString(ClientesTextos.SEM_TELEFONE, SpanStyle(color = cor))
        return TransformedText(
            aviso,
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = 0
                override fun transformedToOriginal(offset: Int) = 0
            },
        )
    }
}
