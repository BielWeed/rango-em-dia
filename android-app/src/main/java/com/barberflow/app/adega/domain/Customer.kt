package com.barberflow.app.adega.domain

/**
 * Cadastro do cliente visto pela adega (tabela `clients` + colunas da Fase 2). [age18ConfirmedAt] é a
 * data em que ele respondeu "tenho 18" (uma vez por cliente). Quem respondeu "não tenho" NÃO fica
 * marcado (§7-bis item 6): a restrição vale só na conversa. [anonymizedAt] != null = APAGAR já
 * rodou; o registro vira cliente desconhecido.
 */
data class CustomerProfile(
    val clientId: String,
    val name: String,
    val phone: String,
    val nameConfirmed: Boolean,
    val savedAddress: String?,
    val savedReference: String?,
    val savedNeighborhoodId: String?,
    val age18ConfirmedAt: Long?,
    val lgpdNoticeShownAt: Long?,
    val createdAt: Long,
    val lastOrderAt: Long?,
    val anonymizedAt: Long?,
)

/** Motivo do aviso ao dono gravado na conversa (`messaging_bindings.attentionReason`). */
enum class AttentionReason { MEDIA, PIX_RECEIPT, LOCATION, LOOP, HUMAN, QUOTA }
