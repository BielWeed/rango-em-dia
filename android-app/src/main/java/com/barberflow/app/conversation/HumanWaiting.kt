package com.barberflow.app.conversation

import com.barberflow.app.adega.conversation.parseMenuNumber
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.data.mayHaveArrived

/**
 * O cliente pediu uma pessoa da loja e a conversa está esperando (sessão em `HANDOFF` com o motivo `HUMAN` no vínculo:
 * ver `isWaitingForStore`). Decisão do dono (18/12/2026), a mesma do Barber Flow adaptada à adega.
 *
 * Duas mensagens do robô existem nesse estado, e SÓ elas saem enquanto a conversa espera a loja (qualquer outra linha da
 * fila segue barrada, em todas as camadas de envio):
 * - o aviso do pedido (`handoff:`), uma vez, na hora do pedido;
 * - o lembrete (`wait:`), no máximo a cada 10 minutos e 3 por espera.
 *
 * A fila (`outbox`) não tem coluna de hora e o esquema não muda: a hora vai DENTRO da chave de deduplicação,
 * `handoff:<conversa>:<epochMs>:<evento>` e `wait:<conversa>:<epochMs>:<evento>` (o evento garante chave única no mesmo
 * milissegundo). "Última mensagem do robô" é a maior hora entre essas linhas que contam. Nunca se usa o `updatedAt` da
 * sessão nem o `attentionAt` do vínculo: eles são o relógio do "Pediu há X" da tela Clientes.
 */
object HumanWaiting {
    /** O aviso do pedido de uma pessoa leva o nome da loja e o emoji do estilo escolhido; só o lembrete é texto fixo. */
    const val REMINDER = "A casa já foi avisada e vai te responder em breve. Para voltar ao atendimento automático, mande 0."

    const val REMINDER_INTERVAL_MS = 10 * 60_000L

    /** Sem mensagem do cliente por este tempo, a próxima dele volta ao robô: o "oi" do dia seguinte não é o recado de ontem. */
    const val ESPERA_ESQUECIDA_MS = 3 * 60 * 60_000L

    /** Teto de lembretes por espera: se a loja respondeu por onde o robô não vê, o robô não insiste para sempre. */
    const val MAX_REMINDERS_PER_WAIT = 3

    internal const val HANDOFF_PREFIX = "handoff:"
    internal const val WAIT_PREFIX = "wait:"

    fun handoffKey(conversationId: String, at: Long, eventKey: String) = "$HANDOFF_PREFIX$conversationId:$at:$eventKey"
    fun waitKey(conversationId: String, at: Long, eventKey: String) = "$WAIT_PREFIX$conversationId:$at:$eventKey"

    /** Linha da fila que pode sair enquanto a conversa espera a loja. */
    fun isNotice(deduplicationKey: String?): Boolean =
        deduplicationKey != null && (deduplicationKey.startsWith(HANDOFF_PREFIX) || deduplicationKey.startsWith(WAIT_PREFIX))

    /**
     * Confirmação de um pedido JÁ gravado (a chave leva o id do pedido: `confirm:<evento>|o:<pedido>`, ver
     * `OrderConversationCoordinator`). Quando o cliente grava o pedido e pede a loja (no mesmo lote ou no seguinte, com a
     * confirmação ainda na fila), ela NÃO sai como uma segunda resposta (depois da primeira a notificação muda e a segunda é
     * cancelada no aparelho): o despachante a junta ao aviso NA HORA DO ENVIO, numa mensagem só ([withOrderConfirmations]),
     * só com as confirmações que ainda estão de pé (o dono que cancela o pedido a cancela).
     */
    fun isCommittedOrderConfirmation(deduplicationKey: String?): Boolean =
        deduplicationKey != null && deduplicationKey.startsWith("confirm:") && deduplicationKey.substringAfter("|o:", "").isNotBlank()

    /** A confirmação do pedido, uma linha em branco e o aviso da loja: uma mensagem só. Não começa por marcador do WhatsApp. */
    fun withOrderConfirmations(confirmationTexts: List<String>, noticeText: String): String =
        Estilo.naSaida((confirmationTexts + noticeText).joinToString("\n\n"))

    /** Só o 0 sozinho devolve ao robô, escrito como for: "0", "0.", "0)", "*0*", "opção 0", "0️⃣". A mesma leitura do menu. */
    fun isReturnCommand(body: String): Boolean = parseMenuNumber(body) == 0

    /** Hora gravada numa chave `handoff:` desta conversa (`null` para `wait:`, comprovante ou outra conversa). */
    fun handoffTime(conversationId: String, key: String): Long? =
        if (key.startsWith(HANDOFF_PREFIX)) noticeTime(conversationId, key) else null

    private fun noticeTime(conversationId: String, key: String): Long? {
        val rest = when {
            key.startsWith(HANDOFF_PREFIX) -> key.removePrefix(HANDOFF_PREFIX)
            key.startsWith(WAIT_PREFIX) -> key.removePrefix(WAIT_PREFIX)
            else -> return null
        }
        if (!rest.startsWith("$conversationId:")) return null
        return rest.removePrefix("$conversationId:").substringBefore(':').toLongOrNull()
    }

    /**
     * A mesma chave com a hora trocada por [at]: a hora da chave é a da MENSAGEM QUE SAIU, e um aviso/lembrete que ficou adiado
     * só sai depois (o despachante a regrava na hora em que reivindica a linha); sem isso a janela de 10 min contaria de um
     * momento em que nada foi dito. Devolve null se a chave não é de aviso desta conversa.
     */
    fun rekeyedAt(conversationId: String, key: String, at: Long): String? {
        val prefix = when {
            key.startsWith(HANDOFF_PREFIX) -> HANDOFF_PREFIX
            key.startsWith(WAIT_PREFIX) -> WAIT_PREFIX
            else -> return null
        }
        val rest = key.removePrefix(prefix)
        if (!rest.startsWith("$conversationId:")) return null
        val afterTime = rest.removePrefix("$conversationId:").substringAfter(':', "")
        if (afterTime.isEmpty()) return null
        return "$prefix$conversationId:$at:$afterTime"
    }

    /**
     * A linha saiu, ou pode ter saído: SENT, ou UNCERTAIN (reivindicada e em voo, sem resultado conhecido).
     *
     * CANCELLED com tentativa NÃO conta, e é seguro: nenhuma consulta da fila cancela uma linha `handoff:`/`wait:` que está em
     * voo (as de cancelar só tocam PENDING; a exceção é o "Apagar dados" da dona, que apaga a sessão junto e não deixa espera
     * para contar). Uma dessas linhas só chega a CANCELLED com tentativa gravada pelo próprio
     * despachante, ou ANTES de chamar o adaptador (a trava voltou a fechar depois da reivindicação), ou com `Unavailable`,
     * que por contrato garante nenhum efeito externo (cota, notificação indisponível). Se o envio estourou NO MEIO a linha
     * fica UNCERTAIN, e essa continua contando. Contar a recusada gastava um dos 3 lembretes e calava 10 min por uma
     * mensagem que nunca saiu.
     */
    private fun counts(row: OutboxEntity): Boolean =
        row.state == "PENDING" || row.mayHaveArrived()

    /**
     * @property carry aviso ou lembrete ainda PENDENTE (adiado por pacing ou notificação trocada): continua valendo, não se
     * cancela nem se conta como enviado, e é ele que sai em vez de um lembrete novo.
     * @property reminderDue já passaram 10 min da última mensagem do robô e o teto de lembretes não foi atingido.
     */
    data class Plan(val carry: OutboxEntity?, val reminderDue: Boolean)

    /** [rows]: linhas `handoff:`/`wait:` da conversa, da mais nova para a mais antiga. */
    fun plan(rows: List<OutboxEntity>, conversationId: String, now: Long): Plan {
        val carry = rows.firstOrNull { it.state == "PENDING" && it.attempts < 3 }
        // Só a espera ATUAL conta (da linha mais nova até o aviso `handoff:` que a abriu, inclusive): uma espera antiga, já
        // encerrada, gravada com o relógio adiantado não pode calar os lembretes da espera nova.
        var lastAt: Long? = null
        var remindersThisWait = 0
        for (row in rows) {
            if (counts(row)) noticeTime(conversationId, row.deduplicationKey)?.let { lastAt = maxOf(lastAt ?: it, it) }
            if (row.deduplicationKey.startsWith(HANDOFF_PREFIX)) break
            if (row.deduplicationKey.startsWith(WAIT_PREFIX) && counts(row)) remindersThisWait++
        }
        // Relógio recuado (última mensagem "no futuro"): na dúvida o robô não fala.
        val windowOpen = lastAt?.let { now - it >= REMINDER_INTERVAL_MS } ?: true
        return Plan(carry, carry == null && windowOpen && remindersThisWait < MAX_REMINDERS_PER_WAIT)
    }
}

/** Última resposta permitida antes de pausar uma conversa por cota: sai dentro do teto para não deixar o cliente no vácuo. */
object AvisoDeLimite {
    const val COM_CARRINHO =
        "Já avisei a casa para continuar seu pedido por aqui. O que está no carrinho está guardado, mas *o pedido ainda não foi confirmado*."
    const val SEM_CARRINHO = "Já avisei a casa para continuar por aqui."

    fun texto(temCarrinho: Boolean): String = if (temCarrinho) COM_CARRINHO else SEM_CARRINHO
}
