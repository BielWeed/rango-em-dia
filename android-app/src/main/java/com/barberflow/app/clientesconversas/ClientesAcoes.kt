package com.barberflow.app.clientesconversas

import androidx.room.withTransaction
import com.barberflow.app.adega.data.PedidosAoSeparar
import com.barberflow.app.adega.data.PedidosMudaram
import com.barberflow.app.adega.data.acertarUltimaCompra
import com.barberflow.app.adega.data.emAndamento
import com.barberflow.app.adega.data.passarPedido
import com.barberflow.app.adega.data.pedidosAoSeparar
import com.barberflow.app.adega.data.pedidosComOrigem
import com.barberflow.app.contatos.apagarMarcasDoMarcador
import com.barberflow.app.contatos.contactDisplayName
import com.barberflow.app.contatos.contactNameKey
import com.barberflow.app.contatos.gravarEscolhaDoDono
import com.barberflow.app.contatos.gravarMarcaComHora
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.contatos.isMatchableLabel
import com.barberflow.app.contatos.marcadoEventKey
import com.barberflow.app.contatos.preBlockId
import com.barberflow.app.contatos.soltaEventKey
import com.barberflow.app.contatos.juntoEventKey
import com.barberflow.app.contatos.outrasPontasJunto
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FUTURE_GENERATION_TOLERANCE_MS
import com.barberflow.app.messaging.nextGeneration
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.finishDespiteRotation

/**
 * O que o dono tinha antes de bloquear, guardado SÓ em memória para "Desfazer" (a faixa de 03d some em segundos).
 * Nunca vai para o disco: quem fecha o app perde o desfazer, e isso é o certo.
 *
 * [menu] é o menu numerado que o robô tinha mandado ("1 = Remarcar..."): o bloqueio o apaga junto com a sessão, e sem ele o "1"
 * do cliente depois do Desfazer não teria a que se referir.
 */
internal class FotoBloqueio(
    val binding: MessagingBindingEntity,
    val session: ConversationSessionEntity?,
    val menu: ConversationMenuEntity? = null,
    /** O cliente da conversa JÁ estava apagado (LGPD) quando ela foi bloqueada: o desfazer só tira o bloqueio. */
    val donoJaApagado: Boolean = false,
    /** A hora em que a dona tinha desbloqueado esta conversa à mão, se tinha: o bloqueio apaga a marca e o desfazer a devolve. */
    val soltaEm: Long? = null,
)

/**
 * Por que um cliente pode ou não ser removido: só quem tem ZERO pedidos, de qualquer estado (aberto, entregue ou cancelado: a
 * linha do pedido continua no banco e ficaria sem dono). Para quem tem pedido, o caminho é "Apagar dados" (LGPD), que já existe.
 */
internal sealed interface PodeRemover {
    object Pode : PodeRemover

    /** Tem pedido, em qualquer estado. A linha continua no banco, então não dá para remover. */
    object TemPedidos : PodeRemover

    /** Já foi removido (outra tela, outro toque), nunca existiu, ou já foi apagado pela LGPD (anonimizado: sem nome, só o registro dos pedidos). */
    object NaoExiste : PodeRemover
}

internal sealed interface ResultadoRemocao {
    object Removido : ResultadoRemocao
    data class Recusado(val motivo: PodeRemover) : ResultadoRemocao
}

/**
 * A mesma regra de [ClientesAcoes.podeRemover], lida dos pedidos que a tela JÁ carregou (a folha de editar mostra a recusa sem
 * esperar o banco e se atualiza quando um pedido entra). [clientIdsComPedido] são os `clientId` das linhas de `orders` (qualquer
 * estado). Só informa; quem manda é [ClientesAcoes.removerCliente], que confere de novo dentro da transação. Não sabe se o
 * cliente existe: quem chama sabe.
 */
internal fun podeRemoverDe(clientId: String, clientIdsComPedido: Collection<String?>): PodeRemover =
    if (clientIdsComPedido.any { it == clientId }) PodeRemover.TemPedidos else PodeRemover.Pode

/** Um pedido que segue a conversa. [origem]: o cadastro de onde ele já tinha vindo; nulo, ainda está onde nasceu. */
internal data class PedidoQuePassa(val id: String, val nome: String, val origem: String?)

/** O que ligar a conversa a outro cliente faz com os pedidos dela. [ficam] continuam com o cliente de agora, [ficamAbertos] deles em andamento. */
internal data class PedidosDaTroca(val passam: List<PedidoQuePassa> = emptyList(), val ficam: Int = 0, val ficamAbertos: Int = 0)

/**
 * As ações de dados da tela Clientes com conversas. Mesmo desenho do [ConversationBindings]: cada ação é UMA transação
 * e [onLeftWaiting] roda DEPOIS dela, para tirar do celular o aviso de "pediu atendimento" de quem deixou de esperar.
 *
 * Não cria tabela nem coluna e não mexe no robô: só chama o que o [ConversationBindings] já faz e escreve nas tabelas
 * que existem. Devolver e separar ficam de fora de propósito (já existem em [ConversationBindings]); bloquear e desbloquear
 * entram aqui só no que a tela Clientes precisa a mais (a foto do Desfazer na mesma transação, e o marcador que se apaga).
 */
class ClientesAcoes(
    private val db: AppDatabase,
    private val onLeftWaiting: (String) -> Unit = {},
    private val onCancelledConfirmations: suspend (clientId: String?, confirmations: List<OutboxEntity>) -> Unit = { _, _ -> },
) {
    private val dao get() = db.dao()
    private val clientes get() = db.clientesDao()

    /**
     * Bloqueia as conversas [ids] e fotografa cada uma NA MESMA transação (o que a tela usa). Fotografar numa transação e bloquear em outra deixava uma janela: uma mensagem do
     * cliente, ou o dono respondendo, entre as duas entrava no bloqueio e sumia no Desfazer. Aqui a foto é a linha que foi
     * bloqueada, nem uma mais velha.
     *
     * Quem já está bloqueado (inclusive o marcador de "bloquear antes de escrever"), não existe ou aparece repetido fica de
     * fora e não gera foto. Tudo ou nada: se um bloqueio falha, nenhum vale e a falha chega a quem chamou. O aviso do celular
     * ("pediu atendimento") sai só depois de gravar. Devolve as fotos de quem foi mesmo bloqueado (vazio: nada mudou).
     */
    internal suspend fun bloquearComFotos(ids: List<String>): List<FotoBloqueio> = finishDespiteRotation {
        val confirmacoesCanceladas = mutableListOf<Pair<String?, List<OutboxEntity>>>()
        val fotos = db.withTransaction {
            confirmacoesCanceladas.clear()
            val bloqueadas = mutableListOf<FotoBloqueio>()
            // O ConversationBindings interno só coleta confirmações na memória; os avisos externos saem depois da transação.
            val bindingsInterno = ConversationBindings(
                db,
                onLabelBlockedConfirmations = { clientId, confirmations ->
                    confirmacoesCanceladas += clientId to confirmations
                },
            )
            for (id in ids.distinct()) {
                val binding = dao.messagingBinding(id) ?: continue
                if (binding.blocked) continue
                val donoJaApagado = binding.clientId?.let { dao.client(it)?.anonymizedAt != null } == true
                val foto = FotoBloqueio(binding, dao.conversation(id), db.menus().get(id), donoJaApagado, dao.inboundEventAt(soltaEventKey(id)))
                if (bindingsInterno.block(id)) bloqueadas += foto
            }
            bloqueadas
        }
        fotos.forEach { onLeftWaiting(it.binding.conversationId) }
        confirmacoesCanceladas.forEach { (clientId, confirmations) ->
            onCancelledConfirmations(clientId, confirmations)
        }
        fotos
    }

    /** Desfaz UM bloqueio (ver [desfazerBloqueios]). */
    internal suspend fun desfazerBloqueio(foto: FotoBloqueio, now: Long): Boolean = desfazerBloqueios(listOf(foto), now)

    /**
     * Desfaz o bloqueio de um GRUPO de conversas (a pessoa com duas conversas é bloqueada nas duas), tudo ou nada. Só
     * volta se cada conversa continua exatamente como o bloqueio a deixou: ainda bloqueada, mesma geração de automação
     * (desbloquear e bloquear de novo mudam a geração), mesmo cliente, cliente ainda existe e ninguém FORA do grupo
     * ficou com ele. Qualquer dúvida em qualquer uma recusa o grupo todo e não muda nada: o dono pode desbloquear à mão.
     *
     * O que NÃO volta: o aviso do celular que o bloqueio tirou e as mensagens pendentes canceladas (eram
     * respostas a uma conversa que o dono acabou de cortar; mandá-las agora seria o robô falando fora de hora).
     * A pausa de 1 hora volta com a hora ORIGINAL: se já passou, o robô retoma sozinho na próxima mensagem.
     */
    internal suspend fun desfazerBloqueios(fotos: List<FotoBloqueio>, now: Long): Boolean = finishDespiteRotation {
        db.withTransaction {
            require(now >= 0)
            if (!grupoPodeVoltar(fotos)) return@withTransaction false
            for (foto in fotos) restaurar(foto, now)
            true
        }
    }

    /**
     * A pergunta de [desfazerBloqueios], sem mudar nada: este grupo voltaria agora? Quem mostra o que o desfazer VAI fazer (a
     * pergunta 10b da importação dos contatos) usa esta, para nunca anunciar o que o desfazer recusaria.
     */
    internal suspend fun podeDesfazerBloqueios(fotos: List<FotoBloqueio>): Boolean = db.withTransaction { grupoPodeVoltar(fotos) }

    private suspend fun grupoPodeVoltar(fotos: List<FotoBloqueio>): Boolean {
        if (fotos.isEmpty()) return false
        val grupo = fotos.mapTo(HashSet()) { it.binding.conversationId }
        // Foto repetida é pedido torto: restaurar duas vezes a mesma linha não faz sentido.
        if (grupo.size != fotos.size) return false
        return fotos.all { podeDesfazer(it, grupo) }
    }

    private suspend fun podeDesfazer(foto: FotoBloqueio, grupo: Set<String>): Boolean {
        val antes = foto.binding
        val atual = dao.messagingBinding(antes.conversationId) ?: return false
        if (!atual.blocked || atual.automationSince != antes.automationSince || atual.clientId != antes.clientId) return false
        val clientId = antes.clientId ?: return true
        val cliente = dao.client(clientId) ?: return false
        // Apagado (LGPD) DEPOIS do bloqueio não volta: a foto guarda a sessão com o endereço dele, e o apagar já a tinha tirado do
        // banco. Já apagado quando ela bloqueou: desfazer só tira o bloqueio (ver [restaurar]), e não há dono a disputar.
        if (cliente.anonymizedAt != null) return foto.donoJaApagado
        // Enquanto estava bloqueada, outra conversa pode ter ficado com o cliente (bloqueada não conta como dona).
        return dao.bindingsForClient(clientId).none { it.conversationId !in grupo }
    }

    private suspend fun restaurar(foto: FotoBloqueio, now: Long) {
        val antes = foto.binding
        val atual = requireNotNull(dao.messagingBinding(antes.conversationId))
        val futurePausedAt = antes.paused &&
            antes.pausedAt > 0L &&
            now <= Long.MAX_VALUE - FUTURE_GENERATION_TOLERANCE_MS &&
            antes.pausedAt > now + FUTURE_GENERATION_TOLERANCE_MS
        val restoredPausedAt = if (futurePausedAt) now.coerceAtLeast(1L) else antes.pausedAt
        val futureLoopAt = antes.attentionReason == AttentionReason.LOOP.name &&
            (antes.attentionAt ?: 0L) > 0L &&
            now <= Long.MAX_VALUE - FUTURE_GENERATION_TOLERANCE_MS &&
            (antes.attentionAt ?: 0L) > now + FUTURE_GENERATION_TOLERANCE_MS
        val restoredAttentionAt = if (futureLoopAt) now.coerceAtLeast(1L) else antes.attentionAt
        dao.saveMessagingBinding(
            atual.copy(
                blocked = false,
                paused = antes.paused,
                invalidStreak = antes.invalidStreak,
                pausedAt = restoredPausedAt,
                attentionAt = restoredAttentionAt,
                automationSince = nextGeneration(atual.automationSince, now),
                lastProcessedAt = atual.lastProcessedAt.coerceAtMost(now),
            ),
        )
        foto.soltaEm?.let { gravarMarcaComHora(dao, soltaEventKey(antes.conversationId), it) }
        val sessao = foto.session
        // Nunca grava a sessão nem o menu de cliente apagado (anonimizado): carregam o pedido e o endereço que a LGPD mandou sumir.
        val sessaoVale = sessao != null && dao.client(sessao.clientId).let { it != null && it.anonymizedAt == null }
        if (sessao != null && sessaoVale && dao.conversation(atual.conversationId) == null) dao.saveConversation(sessao)
        // O menu volta com a mesma regra da sessão (só se não existir) e só junto de uma sessão: menu sem sessão não tem a que servir.
        val menu = foto.menu
        if (menu != null && db.menus().get(atual.conversationId) == null && dao.conversation(atual.conversationId) != null) db.menus().save(menu)
    }

    /**
     * Desbloqueia as linhas [ids] de qualquer tipo, para o botão Desbloquear da tela: o marcador de "bloquear antes de
     * escrever" é APAGADO (virar linha ativa sem cliente faria o robô se calar para o cliente e contar "2 conversas"), a
     * conversa de verdade é desbloqueada como sempre ([ConversationBindings.unblock]). Linha que NÃO está bloqueada fica
     * como está: desbloquear de uma conversa ativa apagaria a pausa e a sessão de quem acabou de ser devolvido ou assumido.
     * Só as linhas pedidas são soltas. Se alguma delas tem ligação [juntoEventKey] com outra linha que continua bloqueada,
     * [aoSobrarLigado] avisa. Tudo numa transação; devolve quantas linhas foram desbloqueadas.
     */
    internal suspend fun desbloquear(ids: List<String>, now: Long, aoSobrarLigado: () -> Unit = {}): Int = finishDespiteRotation {
        val desbloqueadas = mutableListOf<String>()
        var sobrouLigado = false
        val feitos = db.withTransaction {
            desbloqueadas.clear()
            val unicos = ids.distinct()
            val linhas = unicos.mapNotNull { id -> dao.messagingBinding(id)?.takeIf { it.blocked } }
            val protegidos = if (unicos.size > 1 && linhas.any { isContactPreBlock(it) }) {
                marcadoresComOutroBloqueado(linhas, unicos.toHashSet()) + marcadoresTalvezDeOutraPessoa(linhas)
            } else {
                emptySet()
            }
            // Lidas antes de soltar: apagar o marcador apaga as marcas dele.
            val ligadas = outrasPontasJunto(dao, linhas.map { it.conversationId })
            var feitos = 0
            for (binding in linhas) {
                val id = binding.conversationId
                if (isContactPreBlock(binding)) {
                    if (id !in protegidos && clientes.deleteMessagingBinding(id) == 1) {
                        apagarMarcasDoMarcador(dao, id)
                        feitos++
                    }
                } else if (ConversationBindings(db).unblock(id, now)) {
                    desbloqueadas += id
                    feitos++
                }
            }
            sobrouLigado = ligadas.any { dao.messagingBinding(it)?.blocked == true }
            feitos
        }
        desbloqueadas.forEach(onLeftWaiting)
        if (sobrouLigado) aoSobrarLigado()
        feitos
    }

    /**
     * Ao desbloquear uma conversa real junto de um marcador sem cliente confirmado, protege o marcador se existir
     * outro vínculo bloqueado fora do pedido com a mesma chave de nome (possível homônimo).
     */
    private suspend fun marcadoresComOutroBloqueado(
        linhas: List<MessagingBindingEntity>,
        idsDoPedido: Set<String>,
    ): Set<String> {
        val candidatos = ArrayList<Pair<String, String>>()
        for (binding in linhas) {
            if (!isContactPreBlock(binding) || !isMatchableLabel(binding.displayLabel)) continue
            val dono = binding.clientId?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null }
            if (dono != null && !dono.ehProvisorioDoRobo()) continue
            candidatos += binding.conversationId to contactNameKey(binding.displayLabel)
        }
        if (candidatos.isEmpty()) return emptySet()
        val chavesOutrasBloqueadas = HashSet<String>()
        for (outra in clientes.blockedMessagingBindings()) {
            if (!outra.blocked || outra.conversationId in idsDoPedido || !isMatchableLabel(outra.displayLabel)) continue
            chavesOutrasBloqueadas += contactNameKey(outra.displayLabel)
        }
        return candidatos.mapNotNullTo(HashSet()) { (id, chave) -> id.takeIf { chave in chavesOutrasBloqueadas } }
    }

    /**
     * Desbloquear à mão uma conversa que divide a linha com um marcador só apaga o marcador quando a marca [juntoEventKey]
     * prova que os dois são da mesma pessoa (bloqueados juntos na importação). Sem ela, ninguém sabe se o bloqueio pedido pelos
     * contatos é desta pessoa ou de outra com o mesmo nome: ele fica (a conversa solta não volta a ser bloqueada por ele) e a
     * tela avisa ([marcadorQueFicou]).
     */
    private suspend fun marcadoresTalvezDeOutraPessoa(linhas: List<MessagingBindingEntity>): Set<String> {
        val chavesDasConversas = linhas.filter { !isContactPreBlock(it) && isMatchableLabel(it.displayLabel) }
            .mapTo(HashSet()) { contactNameKey(it.displayLabel) }
        val ficam = HashSet<String>()
        for (marcador in linhas) {
            if (!isContactPreBlock(marcador) || contactNameKey(marcador.displayLabel) !in chavesDasConversas) continue
            val dono = marcador.clientId?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null }
            if (dono != null && !dono.ehProvisorioDoRobo()) continue
            val daMesmaPessoa = linhas.any {
                !isContactPreBlock(it) && dao.inboundEventCount(juntoEventKey(marcador.conversationId, it.conversationId)) > 0
            }
            if (!daMesmaPessoa) ficam += marcador.conversationId
        }
        return ficam
    }

    /** Depois de [desbloquear] as linhas [ids]: algum marcador delas continua bloqueando quem ainda não escreveu? */
    internal suspend fun marcadorQueFicou(ids: List<String>): Boolean =
        ids.any { id -> dao.messagingBinding(id)?.let { isContactPreBlock(it) } == true }

    /** Pode remover? Leitura só; [removerCliente] confere de novo dentro da transação. */
    internal suspend fun podeRemover(clientId: String): PodeRemover = db.withTransaction { checar(clientId) }

    private suspend fun checar(clientId: String): PodeRemover {
        val cliente = dao.client(clientId)
        if (cliente == null || cliente.anonymizedAt != null) return PodeRemover.NaoExiste
        return if (clientes.orderRowCount(clientId) == 0) PodeRemover.Pode else PodeRemover.TemPedidos
    }

    /**
     * Remove o cliente que nunca teve pedido. As conversas dele viram "não é cliente" (como em Separar): o robô
     * pergunta o nome na próxima mensagem. Conversa bloqueada continua bloqueada, só perde o cliente. Tudo numa transação:
     * se a última escrita falhar, nada mudou. O pedido que aparecer entre a tela perguntar e o dono confirmar recusa.
     */
    internal suspend fun removerCliente(clientId: String, now: Long): ResultadoRemocao {
        require(now >= 0)
        return finishDespiteRotation {
            val liberadas = mutableListOf<String>()
            val resultado = db.withTransaction {
                liberadas.clear()
                val motivo = checar(clientId)
                if (motivo != PodeRemover.Pode) return@withTransaction ResultadoRemocao.Recusado(motivo)
                for (conversa in clientes.bindingsOfClientAll(clientId)) {
                    if (conversa.blocked) {
                        dao.saveMessagingBinding(conversa.copy(clientId = null))
                    } else {
                        val id = conversa.conversationId
                        dao.cancelPendingOutbox(id)
                        dao.deleteConversation(id)
                        db.menus().delete(id)
                        dao.saveMessagingBinding(
                            conversa.copy(
                                clientId = null,
                                paused = false,
                                invalidStreak = 0,
                                pausedAt = 0L,
                                automationSince = nextGeneration(conversa.automationSince, now),
                                lastProcessedAt = conversa.lastProcessedAt.coerceAtMost(now),
                                // Como em ConversationBindings.separate: a sessão (HANDOFF) foi apagada junto, e o aviso de "pediu
                                // atendimento"/"laço" que sobrasse seria herdado pelo cadastro novo que o robô vai criar.
                                attentionReason = null,
                                attentionAt = null,
                            ),
                        )
                        liberadas += id
                    }
                }
                clientes.deleteSessionsOfClient(clientId)
                check(clientes.deleteClient(clientId) == 1)
                ResultadoRemocao.Removido
            }
            if (resultado == ResultadoRemocao.Removido) liberadas.forEach(onLeftWaiting)
            resultado
        }
    }

    /**
     * "Bloquear antes de escrever": grava o marcador que o robô lê como bloqueado (id = hash do cliente, `lastSeenAt = 0`).
     * Recusa cliente que não existe e nome que o robô nunca reconheceria (telefone, "~", "Conversa", vazio).
     * Repetir é seguro: o mesmo id grava a mesma linha.
     */
    internal suspend fun preBloquearCliente(clientId: String, nomeWhatsApp: String, now: Long = System.currentTimeMillis()): Boolean {
        val rotulo = safeTake(contactDisplayName(nomeWhatsApp), 120)
        if (!isMatchableLabel(rotulo)) return false
        return finishDespiteRotation {
            db.withTransaction {
                if (dao.client(clientId).let { it == null || it.anonymizedAt != null }) return@withTransaction false
                val id = preBlockId("cliente:$clientId")
                val existente = dao.messagingBinding(id)
                if (existente != null && !isContactPreBlock(existente)) return@withTransaction false
                dao.saveMessagingBinding(
                    MessagingBindingEntity(
                        conversationId = id, displayLabel = rotulo, clientId = clientId, paused = true, lastSeenAt = 0L,
                        blocked = true, pausedAt = 0L,
                    ),
                )
                gravarEscolhaDoDono(dao, marcadoEventKey(id), now)
                true
            }
        }
    }

    /** Desfaz o marcador. Só apaga linha que É marcador; conversa de verdade (ou inexistente) volta falso e fica como está. */
    internal suspend fun desbloquearMarcador(id: String): Boolean = finishDespiteRotation {
        db.withTransaction {
            val binding = dao.messagingBinding(id) ?: return@withTransaction false
            if (!isContactPreBlock(binding)) return@withTransaction false
            if (clientes.deleteMessagingBinding(id) != 1) return@withTransaction false
            apagarMarcasDoMarcador(dao, id)
            true
        }
    }

    /**
     * "É um cliente que já tenho": liga a conversa ao cliente certo (o [ConversationBindings.relink] de sempre, com as
     * mesmas recusas) e, na MESMA transação, apaga o cliente provisório que o robô tinha criado e que sobrou sem nada:
     * só se foi o robô quem criou (`source = "whatsapp"`, nome não confirmado, sem telefone) e ninguém mais o usa (sem
     * pedido, sem conversa, bloqueada ou não, sem sessão). Cadastro do dono nunca é apagado.
     *
     * Os pedidos de [pedidosDaTroca] vão junto. O cadastro de onde saíram fica, mesmo vazio: escolher ele de novo desfaz a troca.
     * [vista] é o que a tela mostrou; se os pedidos já são outros, lança [PedidosMudaram] e nada muda.
     */
    internal suspend fun religarELimpar(id: String, clientId: String, now: Long = System.currentTimeMillis(), vista: PedidosDaTroca? = null): Boolean = finishDespiteRotation {
        val confirmacoesCanceladas = mutableListOf<Pair<String?, List<OutboxEntity>>>()
        val (religou, anterior) = db.withTransaction {
            confirmacoesCanceladas.clear()
            val anterior = dao.messagingBinding(id)?.clientId
            val troca = pedidosDaTroca(id)
            // O aviso do celular e o de confirmação cancelada são nossos (depois da transação); o ConversationBindings interno só coleta.
            val bindingsInterno = ConversationBindings(
                db,
                onLabelBlockedConfirmations = { oldClientId, confirmations ->
                    confirmacoesCanceladas += oldClientId to confirmations
                },
            )
            if (!bindingsInterno.relink(id, clientId, now)) return@withTransaction false to anterior
            if (anterior != null && anterior != clientId) {
                if (vista != null && vista != troca) throw PedidosMudaram()
                val pedidos = clientes.pedidosDaConversa(anterior, id).associateBy { it.id }
                val levados = troca.passam.map { requireNotNull(pedidos[it.id]) }
                for ((pedido, passa) in levados.zip(troca.passam)) passarPedido(db, pedido, anterior, clientId, passa.origem, id, now)
                acertarUltimaCompra(db, levados, anterior, clientId)
                val antigo = dao.client(anterior)
                if (antigo != null && levados.isEmpty() && orfaoProvisorio(antigo)) clientes.deleteClient(anterior)
            }
            true to anterior
        }
        if (religou && anterior != clientId) {
            onLeftWaiting(id)
            confirmacoesCanceladas.forEach { (oldClientId, confirmations) ->
                onCancelledConfirmations(oldClientId, confirmations)
            }
        }
        religou
    }

    /**
     * Quais pedidos seguem esta conversa se ela for ligada a outro cliente. Só os do cliente de agora, e só os feitos por ela:
     * - os que já tinham vindo de outro cadastro por ela (a marca de `PedidoMudouDeDono.kt`): a ligação de antes estava errada;
     * - se o cadastro é o que o robô criou pelo WhatsApp, todos: ele nasceu desta conversa.
     *
     * Cadastro da casa (feito à mão, dos contatos, com telefone, ou com o nome trocado depois do pedido) não perde pedido próprio, nem em
     * andamento: ninguém sabe se quem pediu foi a pessoa do cadastro, e juntar duas pessoas é pior que um cadastro repetido. A tela diz
     * que ficam. Quem teve os dados apagados não cede nada: os pedidos em andamento dele só se limpam ao encerrar por apontarem para ele.
     */
    internal suspend fun pedidosDaTroca(id: String): PedidosDaTroca = db.withTransaction {
        val dono = dao.messagingBinding(id)?.clientId?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null } ?: return@withTransaction PedidosDaTroca()
        val pedidos = pedidosComOrigem(db, dono.id, id)
        val proprios = pedidos.filter { (_, origem) -> origem == null }.map { it.first }
        val doRobo = dono.source == "whatsapp" && dono.phone.isBlank() && proprios.all { it.customerNameSnapshot == dono.name }
        PedidosDaTroca(
            passam = pedidos.filter { (_, origem) -> doRobo || origem != null }.map { (p, origem) -> PedidoQuePassa(p.id, p.customerNameSnapshot, origem) },
            ficam = if (doRobo) 0 else proprios.size,
            ficamAbertos = if (doRobo) 0 else proprios.count { it.emAndamento() },
        )
    }

    internal suspend fun pedidosAoSeparar(id: String): PedidosAoSeparar = pedidosAoSeparar(db, id)

    private suspend fun orfaoProvisorio(cliente: ClientEntity): Boolean {
        if (cliente.source != "whatsapp" || cliente.nameConfirmed || cliente.phone.isNotBlank()) return false
        return clientes.orderRowCount(cliente.id) == 0 &&
            clientes.bindingsOfClientAll(cliente.id).isEmpty() &&
            clientes.sessionCountOfClient(cliente.id) == 0
    }
}
