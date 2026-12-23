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
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.barberflow.app.clientes.clientPhoneErrorText
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.clientes.findDuplicateClientByPhone
import com.barberflow.app.clientes.formatClientSavedAddress
import com.barberflow.app.clientes.formatLastOrderLabel
import com.barberflow.app.clientes.formatDuplicatePhoneWarning
import com.barberflow.app.clientes.isValidClientPhone
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.OwnerNotice
import com.barberflow.app.messaging.OwnerNoticeDelivery
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.app.ui.theme.BarberColors
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.screens.canDismissClientesSheet
import com.barberflow.app.screens.clientesNowEpochMs
import com.barberflow.app.screens.saveAdegaClient
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.runInsideOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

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
    remocao: PodeRemover,
    zone: ZoneId,
    nomesDosBairros: Map<String, String>,
    db: AppDatabase,
    acoes: ClientesAcoes,
    host: ScreenHost,
    onFechar: () -> Unit,
    onUsarCliente: (String) -> Unit,
) {
    val contexto = LocalContext.current
    val ocupadoAgora by rememberUpdatedState(host.busy)
    // O nome de quando a folha abriu: se o robô renomear o cliente enquanto a folha está aberta, salvar só o telefone não pode
    // desfazer o nome novo (mergeEditedClient compara o nome enviado com ESTE, não com o que o banco tem agora).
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
    // A recusa de agora (dentro da transação) vale mais que a que a folha calculou ao abrir.
    var recusaAgora by rememberSaveable { mutableStateOf<String?>(null) }
    val recusa = recusaAgora ?: textoRemocaoRecusada(remocao)

    fun salvar() {
        val nomeLimpo = nome.trim()
        val telefoneLimpo = telefone.trim()
        val nomeOk = nomeLimpo.isNotEmpty()
        val telefoneOk = isValidClientPhone(telefoneLimpo)
        erroNome = !nomeOk
        erroTelefone = !telefoneOk
        erro = null
        if (!nomeOk || !telefoneOk) return
        val existenteId = cliente?.id
        val alvoId = existenteId ?: idNovo
        host.execute {
            runInsideOverlay(onError = { erro = it }) {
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
                withContext(Dispatchers.Main) { onFechar() }
                ClientesTextos.CLIENTE_SALVO
            }
        }
    }

    fun salvarConferindoTelefone() {
        val nomeLimpo = nome.trim()
        val telefoneLimpo = telefone.trim()
        val nomeOk = nomeLimpo.isNotEmpty()
        val telefoneOk = isValidClientPhone(telefoneLimpo)
        erroNome = !nomeOk
        erroTelefone = !telefoneOk
        erro = null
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
        confirmValueChange = { alvo -> alvo != SheetValue.Hidden || canDismissClientesSheet(ocupadoAgora) },
    )
    ModalBottomSheet(
        onDismissRequest = { if (canDismissClientesSheet(ocupadoAgora)) onFechar() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = canDismissClientesSheet(host.busy)),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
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
                    nome = it
                    if (erroNome && it.isNotBlank()) erroNome = false
                    erro = null
                },
                label = { Text(ClientesTextos.CAMPO_NOME) },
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
                    telefone = it
                    duplicadoId = null
                    if (erroTelefone && isValidClientPhone(it)) erroTelefone = false
                    erro = null
                },
                label = { Text(ClientesTextos.CAMPO_TELEFONE) },
                // Na edição, telefone vazio mostra "Sem telefone" já no campo (04g). O texto vem de uma transformação visual, e
                // não de um placeholder, porque o placeholder só aparece com o campo em foco e com a etiqueta levantada.
                placeholder = if (editando) null else ({ Text(ClientesTextos.TELEFONE_EXEMPLO) }),
                visualTransformation = if (editando) SemTelefone(cores.outline) else VisualTransformation.None,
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
            if (cliente != null) ResumoDoCadastro(cliente, zone, nomesDosBairros)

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
                            enabled = !host.busy,
                            onClick = { onUsarCliente(duplicado.name) },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(ClientesTextos.USAR_ESSE_CLIENTE, style = MaterialTheme.typography.labelLarge) }
                        OutlinedButton(
                            enabled = !host.busy,
                            onClick = { salvar() },
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, cores.primary),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.onPrimaryContainer),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(ClientesTextos.SALVAR_MESMO_ASSIM, style = MaterialTheme.typography.labelLarge) }
                    }
                }
            } else {
                Button(
                    enabled = !host.busy,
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
                            enabled = !host.busy,
                            onClick = { confirmandoRemocao = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(ClientesTextos.REMOVER_CLIENTE, style = MaterialTheme.typography.labelLarge, color = cores.error)
                        }
                        Text(
                            text = ClientesTextos.REMOVER_AVISO,
                            style = MaterialTheme.typography.bodySmall,
                            color = cores.onSurfaceVariant,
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
                    enabled = !host.busy,
                    onClick = { confirmandoApagar = true },
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cores.error),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(ClientesTextos.APAGAR_DADOS, style = MaterialTheme.typography.labelLarge) }
            }

            TextButton(
                enabled = canDismissClientesSheet(host.busy),
                onClick = { if (canDismissClientesSheet(ocupadoAgora)) onFechar() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(ClientesTextos.CANCELAR, style = MaterialTheme.typography.labelLarge) }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (confirmandoApagar && cliente != null) {
        ConfirmacaoPilula(
            titulo = ClientesTextos.apagarDadosTitulo(cliente.name),
            mensagem = ClientesTextos.APAGAR_DADOS_MENSAGEM,
            confirmar = ClientesTextos.APAGAR_DADOS_CONFIRMAR,
            destrutiva = true,
            ocupado = host.busy,
            onCancelar = { confirmandoApagar = false },
            onConfirmar = {
                confirmandoApagar = false
                erro = null
                host.execute {
                    runInsideOverlay(onError = { erro = it }) {
                        val atual = db.adegaCustomers().client(cliente.id) ?: throw FeedbackNotice(ClientesTextos.CLIENTE_APAGADO)
                        if (atual.anonymizedAt != null) {
                            withContext(Dispatchers.Main) { onFechar() }
                            return@runInsideOverlay ClientesTextos.DADOS_JA_APAGADOS
                        }
                        val ligadas = db.clientesDao().bindingsOfClientAll(cliente.id)
                        val conversas = ligadas.map { it.conversationId }
                        val nomes = listOf(atual.name) + ligadas.map { it.displayLabel }
                        when (val r = RoomCustomerRepository(db).eraseClient(cliente.id, clientesNowEpochMs())) {
                            is EraseResult.Erased -> {
                                // O aviso na bandeja leva o nome que acabou de ser apagado.
                                for (conversa in conversas) {
                                    StoreRequestAlerts(contexto).ownerReturned(conversa)
                                    OwnerNoticeDelivery.deliver(contexto, db, OwnerNotice.DadosApagados(conversa, nomes))
                                }
                                withContext(Dispatchers.Main) { onFechar() }
                                if (r.openOrdersKept > 0) ClientesTextos.DADOS_APAGADOS_PEDIDO_ABERTO else ClientesTextos.DADOS_APAGADOS
                            }
                            EraseResult.NotFound -> throw FeedbackNotice(ClientesTextos.CLIENTE_APAGADO)
                        }
                    }
                }
            },
        )
    }

    if (confirmandoRemocao && cliente != null) {
        ConfirmacaoPilula(
            titulo = ClientesTextos.removerTitulo(cliente.name),
            mensagem = ClientesTextos.REMOVER_MENSAGEM,
            confirmar = ClientesTextos.REMOVER_CONFIRMAR,
            destrutiva = true,
            ocupado = host.busy,
            onCancelar = { confirmandoRemocao = false },
            onConfirmar = {
                confirmandoRemocao = false
                erro = null
                host.execute {
                    runInsideOverlay(onError = { erro = it }) {
                        when (val r = acoes.removerCliente(cliente.id, clientesNowEpochMs())) {
                            ResultadoRemocao.Removido -> {
                                withContext(Dispatchers.Main) { onFechar() }
                                ClientesTextos.CLIENTE_REMOVIDO
                            }
                            is ResultadoRemocao.Recusado -> {
                                recusaAgora = textoRemocaoRecusada(r.motivo)
                                ""
                            }
                        }
                    }
                }
            },
        )
    }
}

/**
 * O que a dona vê do cadastro ao editar: último pedido, endereço salvo e o selo "18+ confirmado". Só mostra, nunca grava: idade e
 * endereço são do robô de pedidos. Cliente anonimizado não chega aqui (a lista não o mostra).
 */
@Composable
private fun ResumoDoCadastro(cliente: ClientEntity, zone: ZoneId, nomesDosBairros: Map<String, String>) {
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
                text = formatLastOrderLabel(cliente.lastOrderAt, zone),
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
