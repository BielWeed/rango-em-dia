package com.barberflow.app.cardapio

import java.time.Instant

/** Uma tela como o cliente a recebe. [opcoes]: as linhas dela sem enfeite. [pedido]: onde ele está, para responder a ela. */
internal class TelaDoCliente(val texto: String, val opcoes: List<String> = emptyList(), val pedido: Fechando? = null, val estado: Pedido? = null, val habitual: Habitual? = null)

/**
 * Toda tela do pedido, dos 15 modelos e das casas de teste, do "O que vai ser hoje?" ao "Recebemos seu pedido", e as mensagens de fora dele.
 * O caminho é sempre o mesmo, para comparar a mesma tela entre uma versão e outra.
 */
internal fun telasDoCliente(): Map<String, TelaDoCliente> {
    val telas = LinkedHashMap<String, TelaDoCliente>()
    fun guarda(nome: String, t: TelaDoCliente) { var n = 1; while ("$nome $n" in telas) n++; telas["$nome $n"] = t }
    val casas = MODELOS.associate { m -> var n = 0; m.id to montar(setOf(m.id)) { "id${n++}" }.comTodosOsPrecos() }.filterValues { it.itens.isNotEmpty() } +
        mapOf("casa marmita" to marmita().comBebidas(), "casa pizza" to pizza().comBebidas(), "casa hamburguer" to hamburguer().comBebidas())
    for ((casa, cardapio) in casas) {
        val c = Fechando(cardapio)
        fun viu() { if (c.a is Andamento.Falar) guarda("$casa ${if (c.parte == Parte.MONTANDO) c.p.montagem.tela.name else c.parte.name}", TelaDoCliente(c.texto, c.opcoes, c, c.p, c.habitual)) }
        fun manda(s: String) { c.diz(s); viu() }
        fun opcao(comeco: String) = c.opcoes.indexOfFirst { it.startsWith(comeco) }.let { if (it < 0) null else "${it + 1}" }
        /** Um item inteiro, pela categoria [qual]. */
        fun compra(qual: Int) {
            var voltas = 0
            while (c.a is Andamento.Falar && c.p.montagem.tela != Tela.CARRINHO && voltas++ < 30) when (c.p.montagem.tela) {
                Tela.INICIO, Tela.CATEGORIAS -> manda("${minOf(qual, c.p.montagem.mostrados.count { ':' in it })}")
                Tela.QUANTAS, Tela.QUANTIDADE -> manda("2")
                Tela.COMO_QUER -> manda(if (voltas < 12) opcao("Colocar") ?: opcao("Tirar") ?: "1" else "1")
                Tela.ETAPA -> { manda((1..maxOf(1, c.p.montagem.limite.min)).joinToString(" ")); opcao("Pronto")?.let(::manda) }
                Tela.INGREDIENTES -> { manda("1"); opcao("Pronto")?.let(::manda) }
                else -> manda("1")
            }
        }
        c.comeca(); viu(); compra(1)
        opcao("Pedir mais")?.let(::manda); compra(9)
        opcao("Mudar quantidade")?.let(::manda); compra(1)
        opcao("Tirar um item")?.let(::manda); opcao("Voltar")?.let(::manda)
        opcao("Tirar ingrediente")?.let(::manda); compra(1); opcao("Repetir com mudança")?.let(::manda); compra(1)
        manda("não sei o que é isso"); opcao("Finalizar")?.let(::manda)
        opcao("Entregar")?.let(::manda); manda("1"); manda("Rua das Flores, 120, portão azul"); manda("1")
        manda(opcao("Dinheiro, com") ?: "1"); manda("2"); Regex("Exemplo: (\\d+)").find(c.texto)?.let { manda(it.groupValues[1]) }
        manda("2"); manda("mandar talher")
        // O resumo com um recado em cima: a frase do começo, e a observação que veio do último pedido.
        val resumo = c.p; val frase = "2 marmitas sem cebola"
        for (p in listOf(resumo.copy(observacao = "", fraseDoComeco = frase), resumo.copy(observacao = frase, observacaoTrazida = frase))) { c.p = p; c.deNovo(); viu() }
        c.p = resumo; c.deNovo(); manda("4"); opcao("Voltar")?.let(::manda); c.diz("1")
        (c.a as? Andamento.Confirmado)?.let {
            guarda("$casa recebido", TelaDoCliente(textoRecebido(20, it.fechado, c.loja)))
            guarda("$casa recebido no Pix", TelaDoCliente(textoRecebido(20, it.fechado.copy(pagamento = Pagamento.PIX), c.loja)))
        }
        c.habitual = Habitual(Recebimento.ENTREGA, Pagamento.PIX, comTroco = false, bairroId = "centro", endereco = "Rua Ipê, 45"); val linhas = c.p.montagem.carrinho
        c.p = Pedido(); if (linhas.isNotEmpty()) { c.repete(linhas); viu() }
    }
    val loja = Fechando(marmita().comBebidas()).loja; val menu = listOf("Fazer pedido", "Repetir o último", "Meu pedido", "Falar com a casa", "Apagar meus dados")
    val t = TextosDaCasa
    guarda("boas-vindas", TelaDoCliente(t.boasVindas("Cantina da Vila"))); guarda("boas-vindas com dúvida", TelaDoCliente(t.boasVindas("Zé & Cia", respostaDaCasa("aceita pix?", loja), temEntrega = false)))
    guarda("menu", TelaDoCliente(t.menu("Ana"), menu)); guarda("menu guardado", TelaDoCliente(t.menu("Ana", guardado = true), menu)); guarda("menu com aviso", TelaDoCliente(t.menu("Ana", listOf(t.SEM_PEDIDO)), menu))
    guarda("menu guardado com aviso", TelaDoCliente(t.menu("Ana", listOf(t.SEM_PEDIDO), guardado = true), menu)); guarda("apagar", TelaDoCliente(t.APAGAR, listOf("Sim, apagar", "Não")))
    for (hora in listOf("2026-12-25T02:00:00", "2026-12-25T12:00:00")) for (parada in listOf(false, true)) for (nome in listOf(null, t.prazer("Ana"))) for (guardado in listOf(false, true)) for (naCasa in listOf(false, true)) {
        val l = Fechando(marmita(), hora, listOf(Turno("t", marmita().cardapios.single().id, 5, 480, 690, 900))).loja
        guarda("fechada", TelaDoCliente(t.fechada(if (parada) l.copy(casa = l.casa.copy(parada = true), voltaAs = Instant.parse("2026-12-25T21:00:00Z")) else l, guardado, nome, naCasa)))
    }
    guarda("pix", TelaDoCliente(t.valorDoPix(5, 2_700, loja))); guarda("chave", TelaDoCliente(t.chaveDoPedido(listOf(5), loja.pixChave))); guarda("chaves", TelaDoCliente(t.chaveDoPedido(listOf(5, 6), loja.pixChave)))
    guarda("chave com outro", TelaDoCliente(t.chaveComOutroGuardado(listOf(5), loja.pixChave))); guarda("chave com outros", TelaDoCliente(t.chaveComOutroGuardado(listOf(5, 6), loja.pixChave)))
    for (d in listOf("aceita pix?", "entrega no centro?", "quanto tempo demora?", "onde fica?", "que horas fecha?", "aceita cartao? entrega? onde fica? que horas fecha?")) respostaDaCasa(d, loja)?.let { guarda("dúvida $d", TelaDoCliente(it)) }
    return telas
}
