package com.barberflow.app.adega.conversation

/*
 * Os números da casa sobre o pedido escrito numa frase: quantas conversas em que dava para pedir, quantas começaram assim e quantas de cada
 * viraram pedido. Só sim e não: nem frase, nem nome.
 */

/** O que um turno soma à conta. */
data class ContagemDeConversas(
    val conversa: Boolean = false,
    val comFrase: Boolean = false,
    val virouPedido: Boolean = false,
    val pedidoDeFrase: Boolean = false,
)

/** [antes]: o estado guardado (`null` se não havia ou venceu). Cada conversa entra uma vez em cada número. `null`: nada a somar. */
internal fun somaDaContagem(antes: OrderConversationState?, depois: OrderConversationState, criouPedido: Boolean): ContagemDeConversas? = ContagemDeConversas(
    conversa = depois.naConta && antes?.naConta != true,
    comFrase = depois.comecouComFrase && antes?.comecouComFrase != true,
    virouPedido = criouPedido && antes?.naConta == true,
    pedidoDeFrase = criouPedido && antes?.comecouComFrase == true,
).takeIf { it != ContagemDeConversas() }
