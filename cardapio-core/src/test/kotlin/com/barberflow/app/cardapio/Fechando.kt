package com.barberflow.app.cardapio

/** Uma conversa de teste do pedido inteiro. A casa e o cardápio mudam entre uma mensagem e outra. */
internal class Fechando(var cardapio: CardapioDaCasa, var quando: String = "2026-12-25T12:00:00", var turnos: List<Turno> = oDiaTodo(cardapio)) {
    var casaAgora = CasaAgora()
    var vendeAlcool = true
    var habitual: Habitual? = null
    var base = LojaNoTurno(
        casa = casaNoTurno(cardapio, turnos, casaAgora, hora(quando), SP), agora = hora(quando), nome = "Cantina da Vila",
        entrega = Prazo(40, 60), retirada = Prazo(20, 30), enderecoDaCasa = "Rua do Mercado, 10",
        bairros = listOf(Bairro("centro", "Centro", 500), Bairro("jardim", "Jardim América", 600), Bairro("outro", "Outro bairro", 900)),
        pagamentos = Pagamento.entries.toSet(), pixChave = "pix@cantinadavila.exemplo",
    )
    val loja: LojaNoTurno get() = base.copy(casa = casaNoTurno(cardapio, turnos, casaAgora, hora(quando), SP, vendeAlcool), agora = hora(quando))
    var p = Pedido()
    lateinit var a: Andamento

    private fun vai(x: Andamento): Fechando { a = x; p = x.pedido; return this }

    fun comeca() = vai(fazerPedido(p, habitual, loja))
    fun repete(linhas: List<LinhaDoCarrinho>, perdidas: List<String> = emptyList(), recado: String = "") = vai(repetirUltimo(linhas, perdidas, p, habitual, loja, recado))
    fun diz(vararg baloes: String) = vai(responder(p, baloes.toList(), habitual, loja))
    fun deNovo() = vai(reexibir(p, habitual, loja))
    fun localiza() = vai(localizacao(p, habitual, loja))
    fun muda(f: (CardapioDaCasa) -> CardapioDaCasa): Fechando { cardapio = f(cardapio); return this }
    fun casa(f: (LojaNoTurno) -> LojaNoTurno): Fechando { base = f(base); return this }

    /** Uma resposta por turno: o começo do texto da opção ou, se nenhuma começar assim, o próprio texto digitado. */
    fun faz(vararg respostas: String): Fechando {
        for (r in respostas) {
            val antes = p.montagem; val i = opcoes.indexOfFirst { it.startsWith(r) }; diz(if (i >= 0) "${i + 1}" else r)
            // Escolheu o que queria: termina a pergunta que aceita mais de um.
            if (parte == Parte.MONTANDO && p.montagem.tela == antes.tela && p.montagem.etapaId == antes.etapaId && PRONTO in p.montagem.mostrados) diz("${opcoes.indexOfFirst { it.startsWith("Pronto") } + 1}")
        }
        return this
    }

    val falar: Andamento.Falar get() = a as? Andamento.Falar ?: error("sem fala: $a")
    val texto: String get() = texto(falar.fala)
    val avisos: String get() = falar.fala.avisos.joinToString(" ")
    val opcoes: List<String> get() = falar.fala.opcoes.map { it.texto }
    val parte: Parte get() = p.parte
    val fechado: PedidoFechado get() = (a as? Andamento.Confirmado ?: error("não confirmou: $a")).fechado
}

/** Marmita M com frango, arroz, feijão e salada no carrinho. R$ 22,00. */
internal fun marmitaPronta(c: CardapioDaCasa = marmita()) = Fechando(c).comeca().faz("Marmita", "M,", "Frango", "1 2 4")

/** Até o resumo: entrega no Centro, no Pix. R$ 27,00. */
internal fun noResumo(c: CardapioDaCasa = marmita()) = marmitaPronta(c).faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120, portão azul", "Está certo", "Pix")

/** As linhas do resumo e do carrinho sem o enfeite, que quem põe é o [Estilo]. */
internal fun resumoSimples(linhas: List<LinhaDoCarrinho>) = linhasDoResumo(linhas).map { it.simples }
internal fun resumoSimples(linhas: List<LinhaDoCarrinho>, teto: Int) = linhasDoResumo(linhas, teto).map { it.simples }
internal fun carrinhoSimples(linhas: List<LinhaDoCarrinho>) = linhasDoCarrinho(linhas).map { it.simples }
