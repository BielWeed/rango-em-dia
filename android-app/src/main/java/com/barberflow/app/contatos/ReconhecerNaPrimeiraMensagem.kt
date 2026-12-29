package com.barberflow.app.contatos

import com.barberflow.app.clientesconversas.ehProvisorioDoRobo
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.AppDao
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import java.util.concurrent.CancellationException

private const val ROTULO_MAX = 120
private const val SEPARADOR_ORIGEM = '\u2063'
private const val PREFIXO_ORIGEM_CONTATOS = "contatos\u2063"
internal const val DEVOLVIDA_EVENT_PREFIX = "devolvida:"
internal const val SEPARADA_EVENT_PREFIX = "separada:"
internal const val SOLTA_EVENT_PREFIX = "solta:"
internal const val VARIOS_EVENT_PREFIX = "varios:"
internal const val MARCADO_EVENT_PREFIX = "marcado:"
internal const val JUNTO_EVENT_PREFIX = "junto:"
internal const val OUTRA_EVENT_PREFIX = "outra:"

/** Onde o reconhecimento lê a agenda do celular. Quem monta o app põe aqui; sem fonte, nunca se liga a cliente. */
internal object FonteDeContatos {
    @Volatile var atual: ContatosFonte? = null
}

/**
 * A conversa que o processador cria quando só a fala do dono chegou (pausada pela dona, sem cliente, nunca processada, sem
 * geração). Quando a pessoa responde, ela já existe e o `observe` não a trata como nova: por isso ela também é reconhecida.
 * Conversa que o dono desbloqueou, separou ou religou tem `automationSince` maior que zero e nunca é esta.
 */
internal fun ehConversaDaDonaSemCliente(b: MessagingBindingEntity): Boolean =
    b.clientId == null && !b.blocked && b.paused && b.pausedAt > 0 && b.automationSince == 0L && b.lastProcessedAt == 0L

/**
 * Marca gravada em `inbound_events` na mesma transação da volta ao robô ("Devolver" ou a volta sozinha depois de 1 hora) para
 * manter o reconhecimento de uma conversa que nasceu só pela fala da dona, amarrada à geração exata ([automationSince]) criada.
 * Vai na cópia de segurança (`LocalDataTransfer`, campo `ownerMarks`) para recriar a marca na geração nova ao restaurar.
 */
internal fun devolvidaEventKey(conversationId: String, automationSince: Long): String =
    "$DEVOLVIDA_EVENT_PREFIX$conversationId:$automationSince"

/**
 * Marca gravada em `inbound_events` na mesma transação do "Separar" (`ConversationBindings.separate`) para que uma conversa
 * separada não volte a ligar sozinha a um cliente dos contatos se a linha sem cliente for apagada depois de 7 dias
 * (`pruneUnknownBindings`): ela levaria o endereço salvo, os pedidos e a maioridade de uma pessoa a outra. Não impede o
 * bloqueio antes de escrever, e sai quando a dona liga a conversa de propósito (`ConversationBindings.relink`).
 *
 * A chave só leva o id da conversa (um resumo cifrado), sem nome nem telefone; o APAGAR não a remove e nada a poda por idade.
 * Vai na cópia de segurança (`LocalDataTransfer`, campo `ownerMarks`) com a hora original, sobrevivendo à restauração;
 * "Apagar todos os dados" continua apagando tudo.
 */
internal fun separadaEventKey(conversationId: String): String =
    "$SEPARADA_EVENT_PREFIX$conversationId"

/**
 * Marca gravada em `inbound_events` na mesma transação do desbloqueio à mão (`ConversationBindings.unblock`) para impedir
 * que um marcador de bloqueio de mesmo nome bloqueie esta conversa de novo ao mudar o rótulo (ou se a linha sem cliente for
 * removida após 7 dias em `pruneUnknownBindings` e recriada), sem gastar o marcador do outro número. É apagada ao bloquear
 * novamente (`ConversationBindings.block`), perde para um marcador pedido depois dela ([marcadoEventKey]) e vai na cópia de segurança (`LocalDataTransfer`, campo `ownerMarks`) com a hora original.
 */
internal fun soltaEventKey(conversationId: String): String =
    "$SOLTA_EVENT_PREFIX$conversationId"

/**
 * Marca gravada em `inbound_events` na mesma transação do marcador de bloqueio quando o contato tem mais de um número ainda
 * sem conversa alcançada: o marcador não é apagado ao virar conversa, continuando válido para os outros números. É apagada
 * junto com o marcador, acompanha a troca de id em `ContatosRenomeSync` e vai na cópia de segurança (`LocalDataTransfer`,
 * campo `ownerMarks`) junto do marcador.
 */
internal fun variosEventKey(marcadorId: String): String =
    "$VARIOS_EVENT_PREFIX$marcadorId"

/**
 * A hora em que o dono pediu o bloqueio que o marcador guarda. Entre ela e a de [soltaEventKey] vence a escolha mais nova:
 * sem a hora, um desbloqueio antigo valeria para sempre contra um bloqueio pedido depois. Marcador de versão antiga não tem.
 * Vai na cópia de segurança (`LocalDataTransfer`, campo `ownerMarks`) com a hora original junto do marcador.
 */
internal fun marcadoEventKey(marcadorId: String): String =
    "$MARCADO_EVENT_PREFIX$marcadorId"

/**
 * A importação bloqueou esta conversa e o marcador para o MESMO contato, que a agenda prova. Só a importação grava: conversa
 * bloqueada depois por um marcador casa só pelo nome. Sem esta marca, o marcador pode ser de um homônimo e fica ao desbloquear a
 * conversa à mão. É apagada com o marcador, acompanha a troca de id em `ContatosRenomeSync` e vai na cópia junto do marcador.
 */
internal fun juntoEventKey(marcadorId: String, conversationId: String): String =
    "${juntoPrefixo(marcadorId)}$conversationId"

private fun juntoPrefixo(marcadorId: String): String = "$JUNTO_EVENT_PREFIX$marcadorId:"

private suspend fun chavesJunto(dao: AppDao, marcadorId: String): List<String> =
    juntoPrefixo(marcadorId).let { dao.chavesDeEventos(it, it.dropLast(1) + ";") }

/**
 * A agenda provou que o marcador é de outra pessoa com o mesmo nome, não desta conversa. Guarda a hora do pedido
 * ([marcadoEventKey]) provado: a conversa segue livre desse marcador em toda mensagem seguinte (sem derrubar bloqueios de
 * outros nomes da própria pessoa) e o bloqueio volta a valer se a dona pedir de novo depois. É apagada com o marcador,
 * acompanha a troca de id em `ContatosRenomeSync` e vai na cópia de segurança junto do marcador.
 */
internal fun outraEventKey(marcadorId: String, conversationId: String): String =
    "${outraPrefixo(marcadorId)}$conversationId"

private fun outraPrefixo(marcadorId: String): String = "$OUTRA_EVENT_PREFIX$marcadorId:"

private suspend fun chavesOutra(dao: AppDao, marcadorId: String): List<String> =
    outraPrefixo(marcadorId).let { dao.chavesDeEventos(it, it.dropLast(1) + ";") }

/** A outra ponta de cada ligação `junto:` que toca alguma das linhas [ids]: a conversa de um marcador, ou o marcador de uma conversa. */
internal suspend fun outrasPontasJunto(dao: AppDao, ids: List<String>): List<String> =
    dao.chavesDeEventos(JUNTO_EVENT_PREFIX, JUNTO_EVENT_PREFIX.dropLast(1) + ";").flatMap { chave ->
        ids.mapNotNull { id ->
            when {
                chave.startsWith(juntoPrefixo(id)) -> chave.removePrefix(juntoPrefixo(id))
                chave.endsWith(":$id") -> chave.removePrefix(JUNTO_EVENT_PREFIX).removeSuffix(":$id")
                else -> null
            }
        }
    }

/** Grava a marca com esta hora mesmo se ela já existir (`insertEvent` sozinho manteria a hora velha). */
internal suspend fun gravarMarcaComHora(dao: AppDao, eventKey: String, hora: Long) {
    dao.deleteInboundEvent(eventKey)
    dao.insertEvent(InboundEventEntity(eventKey, hora))
}

/**
 * Grava uma escolha do dono (desbloquear à mão, bloquear antes de escrever) com hora sempre maior que a de qualquer outra já
 * guardada. Só a ordem importa: se o relógio do celular estava adiantado e foi acertado, a escolha de agora continua a mais nova.
 */
internal suspend fun gravarEscolhaDoDono(dao: AppDao, eventKey: String, agora: Long) {
    // ';' vem logo depois de ':' na tabela de caracteres: o intervalo pega todas as chaves com o prefixo.
    val ultima = listOf(SOLTA_EVENT_PREFIX, MARCADO_EVENT_PREFIX, OUTRA_EVENT_PREFIX)
        .mapNotNull { dao.ultimaHoraDeEventos(it, it.dropLast(1) + ";") }
        .maxOrNull()
    gravarMarcaComHora(dao, eventKey, if (ultima == null) agora else maxOf(agora, ultima + 1))
}

/**
 * A agenda provou que cada marcador em [deOutraPessoa] não é desta conversa: guarda a resposta por par (marcador, conversa)
 * com a hora do pedido dele, sem tocar em `solta:` (que vale só para o desbloqueio à mão) nem derrubar bloqueios de outros
 * nomes da própria pessoa. Nunca volta uma prova posterior do mesmo par.
 */
private suspend fun soltarDosPedidos(dao: AppDao, conversationId: String, deOutraPessoa: List<MessagingBindingEntity>) {
    for (marcador in deOutraPessoa) {
        val pedido = dao.inboundEventAt(marcadoEventKey(marcador.conversationId)) ?: 0L
        val chave = outraEventKey(marcador.conversationId, conversationId)
        gravarMarcaComHora(dao, chave, maxOf(pedido, dao.inboundEventAt(chave) ?: 0L))
    }
}

/** O marcador foi apagado: as marcas dele saem junto. */
internal suspend fun apagarMarcasDoMarcador(dao: AppDao, marcadorId: String) {
    dao.deleteInboundEvent(variosEventKey(marcadorId))
    dao.deleteInboundEvent(marcadoEventKey(marcadorId))
    chavesJunto(dao, marcadorId).forEach { dao.deleteInboundEvent(it) }
    chavesOutra(dao, marcadorId).forEach { dao.deleteInboundEvent(it) }
}

/** O marcador trocou de id: as marcas por conversa dele (`junto:` e `outra:`) acompanham. */
internal suspend fun levarJunto(dao: AppDao, de: String, para: String) {
    if (de == para) return
    for (chave in chavesJunto(dao, de)) {
        val nova = juntoEventKey(para, chave.removePrefix(juntoPrefixo(de)))
        dao.inboundEventAt(chave)?.let { dao.insertEvent(InboundEventEntity(nova, it)) }
        dao.deleteInboundEvent(chave)
    }
    for (chave in chavesOutra(dao, de)) {
        val nova = outraEventKey(para, chave.removePrefix(outraPrefixo(de)))
        dao.inboundEventAt(chave)?.let { hora ->
            // Na fusão de dois marcadores, preserva a hora mais nova para acompanhar o `marcado:` sobrevivente.
            gravarMarcaComHora(dao, nova, maxOf(hora, dao.inboundEventAt(nova) ?: hora))
        }
        dao.deleteInboundEvent(chave)
    }
}

/**
 * Os [marcadores] que valem para esta conversa. Ficam de fora os anteriores a um desbloqueio à mão ([soltaEventKey]) e os
 * que a agenda já provou serem de outra pessoa para esta conversa ([outraEventKey]), salvo se a dona pediu esse bloqueio de
 * novo depois. O marcador descartado continua guardado para o outro número (ou para o homônimo) e não pode ser gasto aqui.
 */
private suspend fun marcadoresQueValem(
    dao: AppDao,
    conversationId: String,
    marcadores: List<MessagingBindingEntity>,
): List<MessagingBindingEntity> {
    val solta = dao.inboundEventAt(soltaEventKey(conversationId))
    return marcadores.filter { marcador ->
        val outra = dao.inboundEventAt(outraEventKey(marcador.conversationId, conversationId))
        if (solta == null && outra == null) return@filter true
        val pedido = dao.inboundEventAt(marcadoEventKey(marcador.conversationId)) ?: 0L
        (solta == null || pedido > solta) && (outra == null || pedido > outra)
    }
}

/**
 * Marcador de um cliente gravado por versão que não guardava a hora do pedido, contra uma conversa que a dona soltou: não dá para
 * saber qual escolha é a mais nova. Se a agenda mostra outra pessoa com este nome, a conversa segue solta; sem essa prova ele
 * ainda bloqueia (e quem chama não entrega o cadastro dele à conversa).
 */
private suspend fun marcadoresDeClienteSemHora(
    dao: AppDao,
    conversationId: String,
    marcadores: List<MessagingBindingEntity>,
    agenda: LeituraContatos?,
    chave: String,
): List<MessagingBindingEntity> {
    val semHora = marcadores.filter { marcador ->
        marcador.clientId?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null } != null &&
            dao.inboundEventAt(marcadoEventKey(marcador.conversationId)) == null &&
            dao.inboundEventAt(outraEventKey(marcador.conversationId, conversationId)) == null
    }
    if (semHora.isEmpty()) return semHora
    val marcado = marcadores.map { it.clientId }.distinct().singleOrNull()?.let { dao.client(it) }
    return if (agendaMostraOutraPessoa(agenda, chave, marcado?.phone)) emptyList() else semHora
}

/**
 * Forma da conversa que a marca `devolvida:` mantém reconhecível (sem cliente, não bloqueada, nunca processada e com
 * geração positiva). Usada por [ehConversaReconhecivel] e pela restauração de cópia (`LocalDataTransfer`).
 */
internal fun ehConversaDevolvidaReconhecivel(b: MessagingBindingEntity): Boolean =
    b.clientId == null && !b.blocked && b.lastProcessedAt == 0L && b.automationSince > 0L

/**
 * Conversa ainda elegível para o reconhecimento na primeira mensagem: a forma atual ([ehConversaDaDonaSemCliente]) OU uma
 * devolvida ao robô a partir dela que segue na geração marcada em `inbound_events` (sem cliente, não bloqueada, nunca
 * processada, `automationSince > 0`). Só consulta o banco quando a forma barata já bate.
 */
internal suspend fun ehConversaReconhecivel(db: AppDatabase, b: MessagingBindingEntity): Boolean {
    if (ehConversaDaDonaSemCliente(b)) return true
    if (!ehConversaDevolvidaReconhecivel(b)) return false
    return db.dao().inboundEventCount(devolvidaEventKey(b.conversationId, b.automationSince)) > 0
}

/**
 * O robô reconhece quem o dono já trouxe dos contatos na PRIMEIRA mensagem (ver `ConversationBindings.observe`).
 *
 * Roda para uma conversa que o app ainda não conhece ([atual] nulo) ou para uma ainda reconhecível ([ehConversaReconhecivel]:
 * a que a fala do dono criou sozinha ou a devolvida ao robô a partir dela). O WhatsApp mostra ao robô apenas o NOME (o número
 * nunca chega), e para contato salvo esse nome é o dos contatos do celular. Por isso só reconhece com a chave de nome
 * ([contactNameKey]), nunca com número, e nunca com rótulo que não serve ([isMatchableLabel]: vazio, "Conversa", "~nome", número).
 *
 * Na ordem, a primeira que valer:
 *  1. Há marcador de "bloquear antes de escrever" com a mesma chave de nome: a conversa NASCE bloqueada (mantém o cliente do
 *     marcador) e o marcador é apagado. Bloqueio vem primeiro e vale também para homônimo: é o lado seguro. Quando [atual] já
 *     existe (conversa reconhecível), marcador sem cliente que a [agenda] prova ser de OUTRA pessoa ([marcadoresSemOutraPessoa])
 *     é descartado sem ser gasto e fica gravado em [outraEventKey]; se todos saírem, segue para o passo 2; na dúvida, bloqueia.
 *     Nascem bloqueadas SEM cliente, e o marcador que é de um cliente fica: a conversa que a dona separou ([separadaEventKey]), a de
 *     um nome que a agenda mostra ser também de outra pessoa ([agendaMostraOutraPessoa]) e a que a dona soltou, sem prova de que é ele.
 *  2. Há UM cliente trazido dos contatos cujo nome no WhatsApp ou apelido tem a mesma chave, sem conversa nenhuma, a conversa
 *     não foi separada pela dona, E a agenda
 *     do celular ([agenda], lida ANTES, fora da transação) confirma: tem um contato com esse nome cujo telefone é o do cliente
 *     (ou mais de um contato com esse nome onde todos têm exatamente um número e ele é o telefone do cliente em todos). Aí a
 *     conversa fica ligada a ele (com o robô ligado, ou com a pausa da dona se foi ela quem escreveu primeiro) e o nome pendente
 *     do cliente some (o apelido fica).
 *  3. Nada disso: devolve falso e quem chamou faz o que sempre fez (conversa sem cliente; o robô cadastra o cliente).
 *
 * Sem permissão, leitura que falhou, nenhum contato confirmado ou dois ou mais com o nome que não sejam o mesmo número único:
 * não liga. Foi o que fechou o risco de um estranho com o mesmo nome (outra "Maria") virar o cliente.
 *
 * PRECISA rodar dentro da transação de quem chama: a conversa e a baixa do marcador/nome pendente são um passo só.
 * Devolve verdadeiro quando já gravou a conversa [id] (quem chamou não grava mais nada).
 */
internal suspend fun reconhecerNaPrimeiraMensagem(
    db: AppDatabase,
    id: String,
    label: String,
    now: Long,
    atual: MessagingBindingEntity?,
    agenda: LeituraContatos?,
): Boolean {
    if (atual != null && !ehConversaReconhecivel(db, atual)) return false
    if (!isMatchableLabel(label)) return false
    val chave = contactNameKey(label)
    val dao = db.dao()
    val clientes = db.clientesDao()
    val mostrado = label.take(ROTULO_MAX)

    val comEsteNome = clientes.contactPreBlocks().filter { contactNameKey(it.displayLabel) == chave }
    if (comEsteNome.isNotEmpty()) {
        // Conversa desbloqueada à mão pelo dono (e eventualmente podada após 7 dias): a escolha dele vence o marcador,
        // que fica intacto para o outro número. A menos que o bloqueio tenha sido pedido DEPOIS do desbloqueio.
        val jaSolta = dao.inboundEventCount(soltaEventKey(id)) > 0
        val separadaPelaDona = dao.inboundEventCount(separadaEventKey(id)) > 0
        val validos = marcadoresQueValem(dao, id, comEsteNome) +
            if (jaSolta && !separadaPelaDona) marcadoresDeClienteSemHora(dao, id, comEsteNome, agenda, chave) else emptyList()
        if (validos.isEmpty()) return false
        val marcadores = if (atual != null) {
            val clienteDaConversa = atual.clientId?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null }
            marcadoresSemOutraPessoa(validos, agenda, chave, atual, clienteDaConversa)
        } else {
            validos
        }
        // A agenda provou que esses pedidos são de outra pessoa. O telefone que provou isso some do rótulo agora, então a
        // resposta fica gravada por par: sem ela, a próxima mensagem bloquearia. Bloqueio mais novo desse marcador volta a valer.
        if (marcadores.size < validos.size) {
            val idsValidos = marcadores.mapTo(HashSet()) { it.conversationId }
            soltarDosPedidos(dao, id, validos.filter { it.conversationId !in idsValidos })
        }
        if (marcadores.isNotEmpty()) {
            dao.deleteInboundEvent(soltaEventKey(id))
            // Mais de um marcador com o mesmo nome (homônimos): não dá para saber de quem é; nasce bloqueada SEM cliente, e só um
            // marcador é consumido. Cliente apagado enquanto o marcador esperava também não vira vínculo.
            val marcado = marcadores.map { it.clientId }.distinct().singleOrNull()?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null }
            // Duas "Maria", e só uma foi bloqueada: ligar esta ao cadastro da outra mostraria a ela o endereço da outra no Desbloquear.
            // O telefone desta conversa, quando se sabe, prova que é a própria bloqueada, haja quantas Marias houver.
            val ehABloqueada = atual != null && marcado != null && temOTelefone(atual, marcado)
            val outraPessoa = !ehABloqueada && agendaMostraOutraPessoa(agenda, chave, marcado?.phone)
            // A dona já soltou esta conversa: só fica com o cadastro do marcador se a agenda (ou o telefone) provar que é a mesma pessoa.
            val soltaSemProva = jaSolta && !ehABloqueada && (marcado == null || !agendaConfirma(agenda, chave, marcado))
            // Conversa que a dona separou também nasce bloqueada SEM cliente: ligada ao do marcador, voltaria a ser dele no Desbloquear.
            val separada = separadaPelaDona || outraPessoa || soltaSemProva
            val dono = marcado?.id?.takeIf { !separada }
            // Todos apontam para o mesmo cliente que existe: são o mesmo bloqueio gravado por dois caminhos (contato e cliente), saem juntos.
            // Na separada, o marcador de um cliente fica: a conversa não é a dele, e ele segue bloqueado para quando escrever.
            val consumidos = when {
                dono != null -> marcadores
                separada -> marcadores.filter { it.clientId == null }.take(1)
                else -> marcadores.take(1)
            }
            for (marcador in consumidos) {
                if (dao.inboundEventCount(variosEventKey(marcador.conversationId)) == 0) {
                    clientes.deleteMessagingBinding(marcador.conversationId)
                    apagarMarcasDoMarcador(dao, marcador.conversationId)
                }
            }
            if (atual != null) {
                // Igual a bloquear a conversa (ConversationBindings.block): nada pendente, nenhuma sessão, nenhum menu.
                dao.cancelPendingOutbox(id)
                dao.deleteConversation(id)
                db.menus().delete(id)
            }
            val bloqueada = atual?.copy(
                displayLabel = mostrado,
                clientId = dono,
                paused = true,
                blocked = true,
                invalidStreak = 0,
                pausedAt = 0L,
                // Conversa de verdade sempre tem hora (hora zero é o que marca um marcador).
                lastSeenAt = now.coerceAtLeast(1L),
            ) ?: MessagingBindingEntity(
                conversationId = id,
                displayLabel = mostrado,
                clientId = dono,
                paused = true,
                lastSeenAt = now.coerceAtLeast(1L),
                automationSince = 0,
                lastProcessedAt = 0,
                blocked = true,
                invalidStreak = 0,
                pausedAt = 0,
            )
            dao.saveMessagingBinding(bloqueada)
            return true
        }
    }

    val (cliente, origem) = candidatoDosContatos(db, chave) ?: return false
    if (dao.inboundEventCount(separadaEventKey(id)) > 0) return false
    if (!agendaConfirma(agenda, chave, cliente)) return false

    // Só o nome pendente some: o apelido e a CHAVE do contato ficam (é por ela que a T14 aprende o nome novo), e o resto do
    // cliente (confirmação do nome, telefone...) não se toca. Montar um Contatos novo aqui perdia a chave.
    dao.saveClient(cliente.copy(source = encodeOrigem(origem.copy(nomeNoWhatsApp = null))))
    val ligada = atual?.copy(displayLabel = mostrado, clientId = cliente.id, lastSeenAt = now)
        ?: MessagingBindingEntity(
            conversationId = id,
            displayLabel = mostrado,
            clientId = cliente.id,
            paused = false,
            lastSeenAt = now,
            automationSince = 0,
            lastProcessedAt = 0,
            blocked = false,
            invalidStreak = 0,
            pausedAt = 0,
        )
    dao.saveMessagingBinding(ligada)
    return true
}

/**
 * Conversa já conhecida e não bloqueada cujo rótulo MUDA de chave ([contactNameKey]) para um nome que serve
 * ([isMatchableLabel]) e que tem marcador de "bloquear antes de escrever" (por exemplo: um número não salvo escreveu,
 * foi salvo e bloqueado, ou o contato foi renomeado e bloqueado antes da próxima mensagem).
 *
 * Aplica o bloqueio na mesma transação do chamador com a mesma limpeza de `ConversationBindings.block` (fila de saída,
 * sessão, menu). A conversa mantém o próprio `clientId`, seja qual for (nunca pega o do marcador). Um marcador sem
 * cliente que a [agenda] (lida fora da transação) prova ser de OUTRA pessoa ([marcadoresSemOutraPessoa]) não bloqueia
 * nem é gasto; na dúvida, vale e bloqueia. Só UM marcador sem cliente
 * válido ou do mesmo cliente da conversa é consumido; marcador de outro cliente fica, e não bloqueia a conversa de um
 * cliente confirmado (a dona bloqueou outro cadastro com o mesmo nome), salvo quando o telefone do cliente do marcador
 * é o mesmo do rótulo antigo (quando é telefone) ou do cliente da conversa com DDD dos dois lados
 * ([mesmoTelefoneSemDuvidaDeDdd]): aí são dois cadastros da mesma pessoa e a conversa bloqueia mantendo o próprio
 * `clientId` e o marcador do outro. Só age na MUDANÇA da chave: com o rótulo igual nada roda, senão desbloquear pela
 * tela seria desfeito na próxima mensagem.
 */
internal suspend fun bloquearAoMudarRotulo(
    db: AppDatabase,
    atual: MessagingBindingEntity,
    novoRotulo: String,
    now: Long,
    agenda: LeituraContatos? = null,
    onPendingConfirmations: (clientId: String?, confirmations: List<OutboxEntity>) -> Unit = { _, _ -> },
): Boolean {
    if (atual.blocked) return false
    val mostrado = novoRotulo.take(ROTULO_MAX)
    if (!isMatchableLabel(mostrado)) return false
    val keyNova = contactNameKey(mostrado)
    if (keyNova == contactNameKey(atual.displayLabel)) return false
    val clientes = db.clientesDao()
    val comEsteNome = clientes.contactPreBlocks().filter { contactNameKey(it.displayLabel) == keyNova }
    if (comEsteNome.isEmpty()) return false
    val dao = db.dao()
    // Conversa desbloqueada à mão pelo dono depois deste bloqueio: não bloqueia de novo e não gasta o marcador do outro número.
    val marcadores = marcadoresQueValem(dao, atual.conversationId, comEsteNome)
    if (marcadores.isEmpty()) return false
    val clienteDaConversa = atual.clientId?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null }
    val validos = marcadoresSemOutraPessoa(marcadores, agenda, keyNova, atual, clienteDaConversa)
    // A agenda provou que esses pedidos são de outra pessoa e o telefone vai sumir do rótulo; guarda a resposta por par.
    if (validos.size < marcadores.size && agenda is LeituraContatos.Lidos) {
        val idsValidos = validos.mapTo(HashSet()) { it.conversationId }
        soltarDosPedidos(dao, atual.conversationId, marcadores.filter { it.conversationId !in idsValidos })
    }
    if (validos.isEmpty()) return false
    val consumido = validos.firstOrNull { atual.clientId != null && it.clientId == atual.clientId }
        ?: validos.firstOrNull { it.clientId == null }
    if (consumido != null) {
        if (dao.inboundEventCount(variosEventKey(consumido.conversationId)) == 0) {
            clientes.deleteMessagingBinding(consumido.conversationId)
            apagarMarcasDoMarcador(dao, consumido.conversationId)
        }
    } else {
        // Cliente apagado (LGPD) não é cadastro de ninguém: a conversa dele é bloqueada como a de quem não tem cliente.
        if (clienteDaConversa != null && !clienteDaConversa.ehProvisorioDoRobo() &&
            !mesmoTelefoneDeOutroMarcador(db, atual, clienteDaConversa, validos)
        ) {
            // Só há marcador de OUTRO cliente e esta conversa já é de um cliente confirmado: são dois cadastros, só o nome é igual.
            return false
        }
    }
    val id = atual.conversationId
    // Lê as confirmações PENDING e o cliente ANTES de cancelar a fila e apagar a sessão, na mesma transação.
    val pendingConfirmations = dao.pendingConfirmations(id)
    val clientId = atual.clientId ?: dao.conversation(id)?.clientId
    dao.deleteInboundEvent(soltaEventKey(id))
    dao.cancelPendingOutbox(id)
    dao.deleteConversation(id)
    db.menus().delete(id)
    dao.saveMessagingBinding(
        atual.copy(
            displayLabel = mostrado,
            paused = true,
            blocked = true,
            invalidStreak = 0,
            pausedAt = 0L,
            // Conversa de verdade sempre tem hora (hora zero é o que marca um marcador).
            lastSeenAt = now.coerceAtLeast(1L),
        ),
    )
    if (pendingConfirmations.isNotEmpty()) {
        onPendingConfirmations(clientId, pendingConfirmations)
    }
    return true
}

/**
 * Telefones conhecidos desta conversa com DDD: o rótulo antigo (quando é telefone), o telefone do cliente e o que o WhatsApp
 * informou na notificação ([MessagingBindingEntity.detectedPhone], onde o robô guarda o número: o cliente criado por ele nasce
 * sem telefone). Do detectado só vale número do Brasil com código do país e DDD (55 + 10 ou 11 dígitos): os dígitos de um
 * número de fora, sem o "+", passariam por um DDD daqui.
 */
internal fun telefonesComDddDaConversa(conversa: MessagingBindingEntity, clienteDaConversa: ClientEntity?): List<NumeroContato> {
    val telefones = ArrayList<NumeroContato>(3)
    val rotuloLimpo = contactDisplayName(conversa.displayLabel)
    if (pareceRotuloDeTelefone(rotuloLimpo)) {
        val numeroRotulo = NumeroContato(rotuloLimpo, null, 0, null)
        if (numeroRotulo.temDdd()) telefones += numeroRotulo
    }
    val telefoneCliente = clienteDaConversa?.phone?.let(::contactDisplayName).orEmpty()
    if (telefoneCliente.isNotEmpty()) {
        val numeroCliente = NumeroContato(telefoneCliente, null, 0, null)
        if (numeroCliente.temDdd()) telefones += numeroCliente
    }
    val detectado = conversa.detectedPhone.orEmpty()
    if (detectado.length in 12..13 && detectado.startsWith("55") && detectado.all { it in '0'..'9' }) {
        val numeroDetectado = NumeroContato("+$detectado", null, 0, null)
        if (numeroDetectado.temDdd()) telefones += numeroDetectado
    }
    return telefones
}

/** Algum telefone conhecido da [conversa] é o do [cliente], com DDD dos dois lados? */
private fun temOTelefone(conversa: MessagingBindingEntity, cliente: ClientEntity): Boolean {
    val telefone = contactDisplayName(cliente.phone)
    if (telefone.isEmpty()) return false
    val numero = NumeroContato(telefone, null, 0, null)
    return numero.temDdd() && telefonesComDddDaConversa(conversa, null).any { mesmoTelefoneSemDuvidaDeDdd(numero, it) }
}

/**
 * Retira os marcadores sem cliente que a agenda prova serem de outra pessoa: existe um contato com o nome novo e o telefone
 * desta conversa, e o contato do marcador (achado pelo `preBlockId(chave)`) tem só números com DDD, nenhum deles o desta
 * conversa. Só o telefone diferente não basta: o do cadastro pode estar velho ou errado. Em qualquer dúvida o marcador fica.
 */
private fun marcadoresSemOutraPessoa(
    marcadores: List<MessagingBindingEntity>,
    agenda: LeituraContatos?,
    keyNova: String,
    conversa: MessagingBindingEntity,
    clienteDaConversa: ClientEntity?,
): List<MessagingBindingEntity> {
    if (marcadores.none { it.clientId == null }) return marcadores
    val lidos = agenda as? LeituraContatos.Lidos ?: return marcadores
    val telefonesDaConversa = telefonesComDddDaConversa(conversa, clienteDaConversa)
    fun ehDestaConversa(contato: ContatoCelular) =
        contato.numeros.any { numero -> telefonesDaConversa.any { mesmoTelefoneSemDuvidaDeDdd(numero, it) } }
    if (lidos.contatos.none { contactNameKey(it.nome) == keyNova && ehDestaConversa(it) }) return marcadores
    // Normalmente já veio calculado de [lerAgendaParaReconhecer], fora da transação.
    val contatoDoMarcador = lidos.prepararMarcadores()
    return marcadores.filterNot { marcador ->
        if (marcador.clientId != null) return@filterNot false
        val contato = contatoDoMarcador[marcador.conversationId] ?: return@filterNot false
        contato.numeros.isNotEmpty() &&
            contato.numeros.all { it.temDdd() } &&
            !ehDestaConversa(contato)
    }
}

/**
 * O telefone do cliente de algum [marcadores] é o mesmo do rótulo antigo (quando é telefone) ou do [clienteDaConversa],
 * com DDD dos dois lados ([mesmoTelefoneSemDuvidaDeDdd])? Nesse caso são dois cadastros da mesma pessoa.
 */
private suspend fun mesmoTelefoneDeOutroMarcador(
    db: AppDatabase,
    conversa: MessagingBindingEntity,
    clienteDaConversa: ClientEntity,
    marcadores: List<MessagingBindingEntity>,
): Boolean {
    val telefonesDaConversa = telefonesComDddDaConversa(conversa, clienteDaConversa)
    if (telefonesDaConversa.isEmpty()) return false
    val dao = db.dao()
    for (marcador in marcadores) {
        val donoMarcador = marcador.clientId?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null } ?: continue
        val telefoneMarcador = contactDisplayName(donoMarcador.phone)
        if (telefoneMarcador.isEmpty()) continue
        val numeroMarcador = NumeroContato(telefoneMarcador, null, 0, null)
        if (numeroMarcador.temDdd() && telefonesDaConversa.any { mesmoTelefoneSemDuvidaDeDdd(numeroMarcador, it) }) {
            return true
        }
    }
    return false
}

/**
 * Confere se o `source` de `clients` (no formato `"contatos\u2063nome\u2063apelido\u2063hash"`) casa [chave] em
 * `nomeNoWhatsApp` (`partes[1]`) ou `apelido` (`partes[2]`), reproduzindo exatamente `split('\u2063', limit = 4)`
 * de [decodeOrigem] sem alocar lista intermediária.
 */
private fun sourceMatchesContactKey(source: String, chave: String): Boolean {
    if (!source.startsWith(PREFIXO_ORIGEM_CONTATOS)) return false
    val inicioNome = PREFIXO_ORIGEM_CONTATOS.length
    val sep2 = source.indexOf(SEPARADOR_ORIGEM, startIndex = inicioNome)
    val fimNome = if (sep2 < 0) source.length else sep2
    if (fimNome > inicioNome) {
        val nome = source.substring(inicioNome, fimNome)
        if (nome.isNotBlank() && contactNameKey(nome) == chave) return true
    }
    if (sep2 < 0) return false
    val inicioApelido = sep2 + 1
    val sep3 = source.indexOf(SEPARADOR_ORIGEM, startIndex = inicioApelido)
    val fimApelido = if (sep3 < 0) source.length else sep3
    if (fimApelido <= inicioApelido) return false
    val apelido = source.substring(inicioApelido, fimApelido)
    return apelido.isNotBlank() && contactNameKey(apelido) == chave
}

/**
 * O único cliente trazido dos contatos cujo nome no WhatsApp ou apelido tem a [chave], desde que ainda não tenha conversa
 * nenhuma (ativa, bloqueada ou marcador de bloqueio: quem já tem não é "primeira mensagem"). Dois clientes com o mesmo nome (ou o
 * nome de um igual ao apelido do outro): nenhum, porque ligar errado mostraria os pedidos de um ao outro.
 */
private suspend fun candidatoDosContatos(db: AppDatabase, chave: String): Pair<ClientEntity, OrigemCliente.Contatos>? {
    val clientes = db.clientesDao()
    var matchedSource: String? = null
    for (source in clientes.contactSourcesWithNames()) {
        if (!sourceMatchesContactKey(source, chave)) continue
        if (matchedSource != null) return null
        matchedSource = source
    }
    val source = matchedSource ?: return null
    val unico = clientes.clientsBySource(source).singleOrNull() ?: return null
    val origem = decodeOrigem(unico.source) as? OrigemCliente.Contatos ?: return null
    if (listOfNotNull(origem.nomeNoWhatsApp, origem.apelido).none { contactNameKey(it) == chave }) return null
    if (clientes.bindingsOfClientAll(unico.id).isNotEmpty()) return null
    return unico to origem
}

/**
 * A agenda do celular diz que é ele: leitura bem-sucedida, há contato com este nome de exibição, e o telefone dele é o do cliente.
 * Um contato: basta um dos números. Dois ou mais: só se TODOS têm um número só e ele é o telefone do cliente (a mesma pessoa salva mais
 * de uma vez). O estranho de mesmo nome (outra "Maria") deixa um contato com outro telefone, e recusa.
 *
 * Contato RENOMEADO que ainda chega com o nome antigo não é ligado, de propósito: com o nome antigo fora da agenda, nada prova quem
 * escreveu (pode ser um homônimo salvo só no WhatsApp), e ligar errado mostra os pedidos de um ao outro. Custa um cadastro a mais.
 */
private fun agendaConfirma(agenda: LeituraContatos?, chave: String, cliente: ClientEntity): Boolean {
    val lidos = agenda as? LeituraContatos.Lidos ?: return false
    return contatosConfirmamCliente(lidos.contatos.filter { contactNameKey(it.nome) == chave }, cliente.phone)
}

/**
 * A agenda foi lida e mostra, com este nome, alguém que não é o cliente bloqueado (o contato dele pode até já ter sido apagado).
 * Agenda sem o nome, sem permissão ou com leitura que falhou não prova nada: vale o marcador, como sempre.
 */
private fun agendaMostraOutraPessoa(agenda: LeituraContatos?, chave: String, telefone: String?): Boolean {
    val doNome = (agenda as? LeituraContatos.Lidos)?.contatos.orEmpty().filter { contactNameKey(it.nome) == chave }
    if (doNome.isEmpty()) return false
    return if (telefone.isNullOrBlank()) doNome.size > 1 && !saoMesmaPessoa(doNome) else !contatosConfirmamCliente(doNome, telefone)
}

private fun contatosConfirmamCliente(contatos: List<ContatoCelular>, telefoneCliente: String): Boolean {
    if (!saoMesmaPessoa(contatos)) return false
    return contatos.all { contatoTemOTelefone(it, telefoneCliente) }
}

private fun contatoTemOTelefone(contato: ContatoCelular, telefoneCliente: String): Boolean =
    contato.numeros.any { numeroConfirmaCliente(it, telefoneCliente) }

private fun numeroConfirmaCliente(numero: NumeroContato, telefoneCliente: String): Boolean =
    mesmoTelefone(numero, NumeroContato(telefoneCliente, null, 0, null))

/**
 * Lê a agenda do celular para o reconhecimento ou mudança de rótulo, ANTES e FORA da transação do Room (a leitura da
 * agenda pode demorar e ninguém segura o banco esperando). Só lê quando vai servir: há fonte, o rótulo serve, e um destes:
 *  - a conversa é nova/reconhecível, não foi separada, e há exatamente um cliente dos contatos para confirmar (sem marcador com
 *    este nome) OU um marcador de cliente (falta saber se há outra pessoa com o mesmo nome, ver [agendaMostraOutraPessoa]);
 *  - a conversa é conhecida (inclusive reconhecível), não bloqueada, e o rótulo muda de chave para um nome com marcador sem
 *    cliente válido, com telefone conhecido com DDD.
 * Marcador sem cliente numa conversa nova bloqueia sozinho, sem ler. Nada de contato é anotado em registro nenhum.
 * Devolve nulo quando não leu; leitura que falha ou lança vira [LeituraContatos.Falhou].
 */
internal suspend fun lerAgendaParaReconhecer(db: AppDatabase, id: String, label: String): LeituraContatos? {
    val fonte = FonteDeContatos.atual ?: return null
    val mostrado = label.take(ROTULO_MAX)
    if (!isMatchableLabel(mostrado)) return null
    val atual = db.dao().messagingBinding(id)
    val chave = contactNameKey(mostrado)
    var paraMarcadores = atual != null && precisaDaAgendaAoMudarRotulo(db, atual, chave)
    if (!paraMarcadores) {
        if (atual != null && !ehConversaReconhecivel(db, atual)) return null
        val marcadores = db.clientesDao().contactPreBlocks().filter { contactNameKey(it.displayLabel) == chave }
        // Marcador sem cliente bloqueia sozinho; o de um cliente ainda precisa saber se há outra pessoa com o mesmo nome.
        if (marcadores.isNotEmpty()) {
            if (marcadores.none { it.clientId != null }) return null
            paraMarcadores = atual != null && marcadores.any { it.clientId == null }
        } else {
            candidatoDosContatos(db, chave) ?: return null
        }
        if (db.dao().inboundEventCount(separadaEventKey(id)) > 0) return null
    }
    return try {
        val lida = fonte.ler()
        // O id de marcador de cada contato custa um SHA-256: calculado aqui, ninguém segura o banco esperando.
        if (paraMarcadores && lida is LeituraContatos.Lidos) lida.prepararMarcadores()
        lida
    } catch (cancelado: CancellationException) {
        throw cancelado
    } catch (_: Exception) {
        LeituraContatos.Falhou
    }
}

/**
 * Quem a agenda disse há pouco que NÃO é a cozinha: assim ela não é lida a cada mensagem de cliente. O "é a cozinha" nunca fica guardado,
 * porque cala: a dona salva outra pessoa com o mesmo nome, e a resposta velha deixaria essa cliente sem atendimento. Só na memória.
 */
private object NaoEhCozinha {
    private const val VALE_MS = 10L * 60_000L
    private var fonte: ContatosFonte? = null
    private val desde = mutableMapOf<Pair<String, String>, Long>()

    @Synchronized fun vale(de: ContatosFonte, chave: Pair<String, String>, agora: Long): Boolean =
        fonte === de && desde[chave]?.let { agora - it in 0L until VALE_MS } == true

    @Synchronized fun guardar(de: ContatosFonte, chave: Pair<String, String>, agora: Long) {
        if (fonte !== de || desde.size >= 500) desde.clear()
        fonte = de
        desde[chave] = agora
    }
}

/**
 * Notificação sem telefone (contato salvo com `@lid`): o nome corresponde a um único contato, e o telefone dele é o da cozinha? Sem
 * permissão, leitura falhada, rótulo que não serve ou nome repetido na agenda devolve falso, para nunca calar um cliente por engano.
 */
internal suspend fun ehCozinhaNosContatos(label: String, telefoneDaCozinha: String, agora: Long): Boolean {
    val fonte = FonteDeContatos.atual ?: return false
    if (!isMatchableLabel(label)) return false
    val chave = contactNameKey(label)
    if (NaoEhCozinha.vale(fonte, chave to telefoneDaCozinha, agora)) return false
    val leitura = try {
        fonte.ler()
    } catch (cancelado: CancellationException) {
        throw cancelado
    } catch (_: Exception) {
        return false
    }
    // Sem permissão ou com falha não fica guardado: a dona pode liberar os contatos daqui a pouco.
    val lidos = leitura as? LeituraContatos.Lidos ?: return false
    val ehCozinha = contatosConfirmamCliente(lidos.contatos.filter { contactNameKey(it.nome) == chave }, telefoneDaCozinha)
    if (!ehCozinha) NaoEhCozinha.guardar(fonte, chave to telefoneDaCozinha, agora)
    return ehCozinha
}

private suspend fun precisaDaAgendaAoMudarRotulo(
    db: AppDatabase,
    atual: MessagingBindingEntity,
    keyNova: String,
): Boolean {
    if (atual.blocked) return false
    if (keyNova == contactNameKey(atual.displayLabel)) return false
    val comEsteNome = db.clientesDao().contactPreBlocks().filter { contactNameKey(it.displayLabel) == keyNova }
    if (comEsteNome.none { it.clientId == null }) return false
    val dao = db.dao()
    val marcadores = marcadoresQueValem(dao, atual.conversationId, comEsteNome)
    if (marcadores.none { it.clientId == null }) return false
    if (atual.clientId != null && marcadores.any { it.clientId == atual.clientId }) return false
    val clienteDaConversa = atual.clientId?.let { dao.client(it) }?.takeIf { it.anonymizedAt == null }
    return telefonesComDddDaConversa(atual, clienteDaConversa).isNotEmpty()
}
