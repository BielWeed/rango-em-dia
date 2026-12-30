package com.barberflow.app.cardapio

import java.time.Instant

/** O texto e as opções de cada tela do fechamento, iguais às telas aprovadas 06 e 07. Não decide nada. */
internal class TelasDoFechamento(private val loja: LojaNoTurno) {
    /** "Igual à última vez?" e o resumo já dizem os itens. Nas outras perguntas, quem vem do Repetir os lê em cima. */
    fun desenhar(p: Pedido, habitual: Habitual?): Desenho = tela(p, habitual).copy(emoji = EMOJI_DA_PARTE[p.parte]).let {
        if (!p.veioDoRepetir || p.parte == Parte.IGUAL || p.parte == Parte.RESUMO) it
        else it.copy(topo = (listOf(Estilo.titulo("Repetindo seu último pedido:", Estilo.DE_NOVO), "") + linhasDoRepetido(p.montagem.carrinho)).joinToString("\n"))
    }

    private fun tela(p: Pedido, habitual: Habitual?): Desenho = when (p.parte) {
        Parte.MONTANDO -> error("a montagem tem as telas dela")
        Parte.IGUAL -> igual(p, habitual!!)
        Parte.RECEBER -> Desenho(listOf(Opcao("receber:ENTREGA", "Entregar"), Opcao("receber:RETIRADA", "Retirar no local"), Opcao(VOLTAR, "Voltar")), titulo = "Como quer receber?")
        Parte.BAIRRO -> paginado(p.pagina, loja.bairros.map { Opcao("bairro:${it.id}", "${limpo(it.nome)}, ${taxa(it.taxaCents)}") }, listOf(Opcao(VOLTAR, "Voltar"))).copy(titulo = "Qual é o seu bairro?")
        Parte.ENDERECO -> (p.bairroId == OUTRO_BAIRRO).let { fora ->
            // "Outro bairro" não diz ao entregador qual é: só o cliente sabe o nome. Sem lista numerada, ensina "voltar".
            Desenho(
                titulo = if (p.temLocalizacao) (if (fora) "Qual é o bairro, o número e um ponto de referência?" else "Qual é o número e um ponto de referência?")
                else if (fora) "Rua, número, bairro e um ponto de referência?" else "Rua, número e um ponto de referência?",
                corpo = listOf("Ou mande *voltar*."),
                rodape = false,
            )
        }
        Parte.CONFERE_ENDERECO -> Desenho(
            listOf(Opcao("endereco:certo", "Está certo"), Opcao("endereco:corrigir", "Corrigir o endereço")) +
                (if (loja.bairros.size > 1) listOf(Opcao("endereco:bairro", "Mudar o bairro")) else emptyList()),
            titulo = "Confira o endereço. Está certo?",
            corpo = listOf(limpo(p.endereco!!), bairro(p.bairroId)!!.let { Estilo.comPreco("${limpo(it.nome)}, ${taxa(it.taxaCents)}") }) +
                duvidaDoEndereco(p) + "",
        )
        Parte.PAGAMENTO -> pagamento(p)
        // A resposta é digitada: ensina a palavra que volta às formas de pagamento.
        Parte.TROCO -> Desenho(titulo = "Troco para quanto?", corpo = total(p).let { if (it.isEmpty()) it else it + "" } + "Exemplo: ${notaAcima(p)}. Ou mande *voltar*.", rodape = false)
        Parte.OBSERVACAO -> Desenho(
            titulo = "Escreva sua observação.",
            corpo = listOf("Ela não muda o preço. Mudou de ideia? Mande *voltar*.") + (if (p.observacao.isEmpty()) emptyList() else listOf("Recado de agora: \"${limpo(p.observacao)}\". O que você escrever entra junto. Para apagar, mande 1.")),
            rodape = false,
        )
        Parte.MUDAR -> Desenho(listOf(Opcao("mudar:entrega", "Entrega ou retirada"), Opcao("mudar:pagamento", "Pagamento"), Opcao(VOLTAR, "Voltar")), titulo = "O que quer mudar?")
        Parte.RESUMO -> resumo(p)
    }

    private fun taxa(cents: Long) = if (cents == 0L) "entrega grátis" else reais(cents)
    private fun bairro(id: String?) = loja.bairros.firstOrNull { it.id == id }

    /** Só há um jeito de receber, sem endereço para trocar: "Mudar entrega" devolveria a mesma tela. */
    val soRetira: Boolean = loja.retirada != null && (loja.entrega == null || loja.bairros.isEmpty())

    /** Um jeito só de pagar, e sem troco para escolher. */
    val soUmPagamento: Boolean = loja.pagamentos.singleOrNull().let { it != null && it != Pagamento.DINHEIRO }

    /** Quem veio de "Repetir o último" ainda não leu a comida: sem ela, o "sim" é às cegas, e a saída para o carrinho precisa ter nome. */
    private fun igual(p: Pedido, h: Habitual): Desenho {
        val onde = if (h.recebimento == Recebimento.RETIRADA) "Retirar no local" else bairro(h.bairroId)!!.let { Estilo.comPreco("Entregar: ${limpo(h.endereco!!)}, ${limpo(it.nome)}, ${taxa(it.taxaCents)}") }
        val como = when (h.pagamento) {
            Pagamento.PIX -> "Pix"
            Pagamento.CARTAO -> "cartão"
            Pagamento.DINHEIRO -> if (h.comTroco) "dinheiro, com troco" else "dinheiro, sem troco"
        }
        return Desenho(
            listOfNotNull(Opcao("igual:sim", "Sim"), Opcao("igual:entrega", "Mudar entrega").takeUnless { soRetira }, Opcao("igual:pagamento", "Mudar pagamento").takeUnless { soUmPagamento }, Opcao(VOLTAR, if (p.veioDoRepetir) "Mudar o pedido" else "Voltar")),
            titulo = "Igual à última vez?", corpo = (if (p.veioDoRepetir) linhasDoRepetido(p.montagem.carrinho) + "" else emptyList()) +
                listOf(Estilo.comEmoji(Estilo.LUGAR, onde), Estilo.comEmoji(emojiDe(h.pagamento), "Pagar: $como")),
        )
    }

    private fun pagamento(p: Pedido): Desenho {
        val onde = if (p.recebimento == Recebimento.RETIRADA) "na retirada" else "na entrega"
        val opcoes = Pagamento.entries.filter { it in loja.pagamentos }.flatMap {
            when (it) {
                Pagamento.PIX -> listOf(Opcao("pagar:PIX", "Pix"))
                Pagamento.CARTAO -> listOf(Opcao("pagar:CARTAO", "Cartão $onde"))
                Pagamento.DINHEIRO -> listOf(Opcao("pagar:DINHEIRO", "Dinheiro, sem troco"), Opcao("pagar:DINHEIRO+troco", "Dinheiro, com troco"))
            }
        }
        return Desenho(opcoes + Opcao(VOLTAR, "Voltar"), titulo = "Como vai pagar?", corpo = total(p).let { if (it.isEmpty()) it else it + "" })
    }

    /** O exemplo tem de cobrir o total logo acima: quem copia "100" num pedido de R$ 150,00 receberia "não cobre". */
    private fun notaAcima(p: Pedido): Long =
        (((subtotal(p.montagem.carrinho) ?: 0L) + (if (p.recebimento == Recebimento.ENTREGA) bairro(p.bairroId)?.taxaCents ?: 0L else 0L)) / 10_000L + 1) * 100

    /** Quem paga em dinheiro precisa do valor antes de dizer se quer troco, e a taxa ficou lá atrás, na lista de bairros. */
    private fun total(p: Pedido): List<String> {
        val itens = subtotal(p.montagem.carrinho) ?: return emptyList()
        if (p.recebimento != Recebimento.ENTREGA) return Estilo.total("Total", itens)
        val taxa = bairro(p.bairroId)?.taxaCents ?: return emptyList()
        return Estilo.total("Total", itens + taxa, if (taxa == 0L) "com entrega grátis" else "com a entrega")
    }

    private fun resumo(p: Pedido): Desenho {
        val visto = p.visto!!
        val b = bairro(p.bairroId)
        val onde = when (p.recebimento!!) {
            Recebimento.ENTREGA -> "Entrega: ${limpo(p.endereco!!)}, ${limpo(b!!.nome)}"
            Recebimento.RETIRADA -> if (loja.enderecoDaCasa.isBlank()) "Retirar no local" else "Retirar em: ${limpo(loja.enderecoDaCasa)}"
        }
        val como = if (divideAConta(p)) "Pagamento dividido, como está na observação." else when (p.pagamento!!) {
            Pagamento.PIX -> "Pix"
            Pagamento.CARTAO -> if (p.recebimento == Recebimento.RETIRADA) "Cartão na retirada" else "Cartão na entrega"
            Pagamento.DINHEIRO -> p.trocoCents?.let { "Dinheiro, troco para ${reais(it)}" } ?: "Dinheiro, sem troco"
        }
        val total = when {
            p.recebimento == Recebimento.RETIRADA -> ""
            visto.taxaCents == 0L -> "com entrega grátis"
            // O valor à vista: a taxa pode ter mudado depois de ele escolher o bairro.
            else -> "com a entrega de ${reais(visto.taxaCents)}"
        }
        val opcoes = listOfNotNull(
            Opcao("confirmar", "Confirmar pedido"), Opcao("observacao", "Escrever uma observação"), Opcao("itens", "Mudar o pedido"), when {
                soRetira && soUmPagamento -> null
                soRetira -> Opcao("mudar:pagamento", "Mudar pagamento")
                soUmPagamento -> Opcao("mudar:entrega", "Mudar entrega")
                else -> Opcao("mudar-entrega", "Mudar entrega ou pagamento")
            },
        )
        val numeroDoRecado = opcoes.indexOfFirst { it.token == "observacao" } + 1
        fun com(linhas: List<String>) = Desenho(
            opcoes = opcoes,
            titulo = CONFIRA_SEU_PEDIDO,
            topo = observacaoVeioJunto(p.comoVeio, numeroDoRecado).takeIf { p.observacao.isNotEmpty() && p.observacao == p.observacaoTrazida },
            lembrete = lembreteDaFrase(p, numeroDoRecado),
            corpo = linhas + "" + listOf(Estilo.comEmoji(Estilo.LUGAR, onde), Estilo.comEmoji(emojiDe(p.pagamento!!.takeUnless { divideAConta(p) }), como), Estilo.comEmoji(Estilo.HORA, "Previsão: ${previsaoEmTexto(p)}")) +
                (if (p.observacao.isEmpty()) emptyList() else listOf("Observação: ${limpo(p.observacao)}")) + "" + Estilo.total("Total", visto.totalCents, total),
        )
        val semLinhas = com(emptyList()); val linhas = linhasDoResumo(p.montagem.carrinho, tetoDasLinhas(semLinhas.fala(emptyList())))
        // O recado de cima já alonga a tela: com ele, só um item leva o detalhe na linha de baixo.
        val cabem = if (semLinhas.topo == null && semLinhas.lembrete == null) DETALHE_EMBAIXO else DETALHE_EMBAIXO - 1
        return com(escritas(linhas, embaixo = linhas.count { it.detalhe.isNotEmpty() } <= cabem))
    }

    fun previsaoDe(p: Pedido): Pair<Instant, Instant> {
        val prazo = (if (p.recebimento == Recebimento.RETIRADA) loja.retirada else loja.entrega) ?: Prazo(0, 0)
        val cardapios = p.montagem.carrinho.map { it.cardapioId }.toSet()
        val de = previsao(cardapios, loja.casa.momento, prazo.minMin, loja.agora)
        val ate = previsao(cardapios, loja.casa.momento, prazo.maxMin, loja.agora)
        // Pedido feito cedo: ninguém entrega todos no minuto em que a entrega começa. A promessa é uma faixa, nunca um instante.
        val folga = maxOf(FOLGA_DA_PRIMEIRA_ENTREGA, prazo.maxMin - prazo.minMin)
        return de to (if (de.isAfter(mais(loja.agora, prazo.minMin))) maxOf(ate, mais(de, folga)) else ate)
    }

    /** "40 a 60 min", ou a hora em que começa a sair, para quem pede a marmita às 9h. */
    fun previsaoEmTexto(p: Pedido): String {
        val prazo = (if (p.recebimento == Recebimento.RETIRADA) loja.retirada else loja.entrega) ?: Prazo(0, 0)
        val (de, ate) = previsaoDe(p)
        return when {
            de.isAfter(mais(loja.agora, prazo.minMin)) -> faixa(de, ate, loja.casa.fuso)
            prazo.minMin == prazo.maxMin -> "${prazo.minMin} min"
            else -> "${prazo.minMin} a ${prazo.maxMin} min"
        }
    }

    private fun emojiDe(p: Pagamento?): String = if (p == Pagamento.DINHEIRO) Estilo.DINHEIRO else Estilo.PAGAR

    // ---- Avisos

    fun faltaParaOMinimo(subtotal: Long, retira: Boolean) =
        "Faltam ${reais(loja.minimoCents - subtotal)} para o pedido mínimo de ${reais(loja.minimoCents)}" + if (retira) " na entrega. Para retirar na casa, não tem mínimo." else "."
    fun naoFazMais(r: Recebimento) = if (r == Recebimento.ENTREGA) "A casa não está entregando agora." else "A casa não está com retirada agora."
    fun naoAceitaMais(p: Pagamento) = "A casa não está aceitando ${when (p) { Pagamento.PIX -> "Pix"; Pagamento.CARTAO -> "cartão"; Pagamento.DINHEIRO -> "dinheiro" }} agora."
    fun trocoAlto(valor: Long, total: Long) = "Para ${reais(valor)}, o troco seria de ${reais(valor - total)}. Confira o valor e mande de novo."
    fun trocoNaoCobre(valor: Long, total: Long) = "O total é ${reais(total)}, e ${reais(valor)} não cobre."
    /** O número da opção do resumo que muda endereço ou pagamento; a casa que só retira com um pagamento só não a tem. */
    fun paraMudar(mostrados: List<String>): String {
        val n = opcaoDeMudar(mostrados)
        return when (mostrados.getOrNull(n - 1)) {
            "mudar-entrega" -> "Para mudar o endereço ou o pagamento, mande $n no resumo."
            "mudar:entrega" -> "Para mudar o endereço, mande $n no resumo."
            "mudar:pagamento" -> "Para mudar o pagamento, mande $n no resumo."
            else -> "Neste pedido não há endereço nem pagamento para mudar."
        }
    }

    /** O que o robô estranhou no endereço e pede para corrigir. Vazio: nada. */
    fun duvidaDoEndereco(p: Pedido): List<String> = p.endereco.orEmpty().let { e ->
        (if (e.none { it.isDigit() } && !p.temLocalizacao) listOf("Não vi o número da casa. Mande 2 para corrigir.") else emptyList()) +
            (if (pareceEndereco(e)) (if (mencionaTrocoNoEndereco(e)) listOf(TROCO_NAO_ANOTADO) else emptyList()) else listOf(if (nomeSimples(e) in nomeSimples(p.observacao)) TextosDaCasa.ERA_RECADO else TextosDaCasa.NAO_PARECE_ENDERECO))
    }

    /** "Não" em "Igual à última vez?" quando a tela não tem "Voltar": aponta os números que mudam o pedido. */
    fun paraMudarNoIgual(mostrados: List<String>): String = mostrados.mapIndexedNotNull { i, t ->
        when (t) { "igual:entrega" -> "${i + 1} para entrega"; "igual:pagamento" -> "${i + 1} para pagamento"; VOLTAR -> "${i + 1} para o pedido"; else -> null }
    }.let { p ->
        when (p.size) { 0 -> "Para mudar, escolha pelo número."; 1 -> "Para mudar, mande ${p.single()}."; else -> "Para mudar, mande ${p.dropLast(1).joinToString(", ")} ou ${p.last()}." }
    }

    fun chavePix(p: Pedido): String {
        if (Pagamento.PIX !in loja.pagamentos) return naoAceitaMais(Pagamento.PIX)
        // Ainda no endereço, sem ter escolhido o Pix: a chave só vem se ele escolher.
        if ((p.parte == Parte.ENDERECO || p.parte == Parte.CONFERE_ENDERECO) && p.pagamento != Pagamento.PIX) return "Se você pagar no Pix, a chave vai assim que você confirmar o pedido."
        if (p.parte != Parte.RESUMO) return "A chave Pix vai na próxima mensagem, assim que você confirmar o pedido."
        val vemDepois = "A chave Pix vai na próxima mensagem, assim que você confirmar."
        if (p.pagamento == Pagamento.PIX) return "$vemDepois ${paraConfirmar(p.mostrados.indexOf("confirmar") + 1)}"
        val como = if (p.pagamento == Pagamento.CARTAO) "no cartão" else "em dinheiro"
        return "Este pedido está $como. Para pagar no Pix, mande ${opcaoDeMudar(p.mostrados)} e mude o pagamento. $vemDepois"
    }

    fun paraOTroco(mostrados: List<String>) = "Não anotei esse recado. Para o troco, mande ${opcaoDeMudar(mostrados)} no resumo."

    fun paraOTrocoComRecado(mostrados: List<String>) = "Anotei sua observação, mas o troco não foi anotado. Para o troco, mande ${opcaoDeMudar(mostrados)} no resumo."

    fun naoTemTroco(pagamento: Pagamento?, mostrados: List<String>): String {
        val n = opcaoDeMudar(mostrados)
        val como = if (pagamento == Pagamento.PIX) "Pix" else "cartão"
        val mudar = if (mostrados.getOrNull(n - 1).let { it == "mudar-entrega" || it == "mudar:pagamento" }) " Para mudar o pagamento, mande $n no resumo." else ""
        return "O pagamento escolhido ($como) não tem troco, e o recado não foi anotado.$mudar"
    }

    fun naoTemTrocoComRecado(pagamento: Pagamento?, mostrados: List<String>): String {
        val n = opcaoDeMudar(mostrados)
        val como = if (pagamento == Pagamento.PIX) "Pix" else "cartão"
        val mudar = if (mostrados.getOrNull(n - 1).let { it == "mudar-entrega" || it == "mudar:pagamento" }) " Para mudar o pagamento, mande $n no resumo." else ""
        return "Anotei sua observação, mas o pagamento escolhido ($como) não tem troco.$mudar"
    }

    private fun opcaoDeMudar(mostrados: List<String>) = mostrados.indexOfFirst { it == "mudar-entrega" || it.startsWith("mudar:") } + 1

    fun taxaMudou(b: Bairro?, taxa: Long) = if (b == null) "" else "Entrega para ${limpo(b.nome)}: ${taxa(taxa)}."

    companion object {
        private val EMOJI_DA_PARTE = mapOf(
            Parte.IGUAL to Estilo.DE_NOVO, Parte.RECEBER to Estilo.ENTREGA, Parte.BAIRRO to Estilo.ONDE, Parte.ENDERECO to Estilo.ONDE, Parte.CONFERE_ENDERECO to Estilo.ONDE,
            Parte.PAGAMENTO to Estilo.PAGAR, Parte.TROCO to Estilo.DINHEIRO, Parte.OBSERVACAO to Estilo.ESCREVER, Parte.MUDAR to Estilo.DE_NOVO, Parte.RESUMO to Estilo.CONFIRA,
        )

        const val SEM_BAIRRO = "A casa não está mais entregando nesse bairro."
        const val BAIRRO_NA_LISTA = "Não achei esse bairro. Se ele não aparece na lista, escolha \"Outro bairro\"."
        const val BAIRRO_FORA = "Não achei esse bairro na lista. Se o seu não aparece, mande 0 e depois 4 para falar com a casa."
        const val LOCALIZACAO = "Recebi sua localização. Ela vai junto com o endereço."
        const val LOCALIZACAO_RETIRADA = "Este pedido é para retirar no local."
        const val ENDERECO_CURTO = "Preciso do endereço completo. Exemplo: Rua das Flores, 120, portão azul"
        fun observacaoVeioJunto(como: ComoVeio, numero: Int) = when (como) {
            ComoVeio.DO_ULTIMO -> "Trouxe também a observação do último pedido. Se mudou, mande *$numero* para completar ou apagar."
            ComoVeio.DO_ULTIMO_CORTADA -> "Trouxe também a observação do último pedido, mas não coube tudo. Confira e, se faltar algo, mande *$numero* para apagar e escrever de novo."
            ComoVeio.DESTA_CONVERSA, ComoVeio.COMPLETADA -> "Mantive a observação que você já tinha escrito. Se mudou, mande *$numero* para completar ou apagar."
        }
        const val TEXTO_LONGO = "Ficou longo demais. Escreva em até $MAX_TEXTO letras."
        const val RECADO_LONGO = "Ficou longo demais. Escreva em até $MAX_RECADO letras."
        /** Com menos de 10 letras não se escreve recado nenhum: quem resolve é a casa. */
        fun pedacoNaoCoube(cabem: Int) = if (cabem < 10) "O recado está cheio, e o que você já escreveu continua guardado. Para o resto, mande *falar com a casa*."
            else "Esse pedaço não coube. O que você já escreveu continua guardado, e cabem mais $cabem letras."
        const val OBSERVACAO_RUIM = "Escreva a observação com palavras. Exemplo: mandar talher"
        const val NAO_ANOTEI_RECADO = "Não anotei esse recado."
        const val ITENS_IGUAIS = "Os itens não mudaram."
        const val MUDE_NO_RESUMO = "Para mudar o pedido, faça isso no resumo."
        const val PARA_DESISTIR = "Para desistir, mande cancelar."
        fun paraMudarOPedido(numero: Int) = "Para mudar o pedido, mande $numero."
        fun paraConfirmar(numero: Int) = "Para confirmar, mande $numero."
        fun paraMandarRecado(numero: Int) = "Para mandar um recado para a casa, mande $numero e escreva."
        /** "Tenho crohn, já parei 2 vezes no hospital" no lugar do endereço: nunca é recusado, e a conferência ensina a falar com a casa. */
        fun pareceEndereco(escrito: String) = if (!ehFrase(escrito)) !falaDeSaudeComNumero(escrito)
            else daUmLugar(escrito) && !contaDeAlguem(escrito) && !recadoDeEntregaOuMesa(escrito) && !trocoSemEndereco(escrito)
        const val TROCO_NAO_ANOTADO = "O troco ainda não foi anotado: você escolhe na hora do pagamento."
        const val PAGAMENTO_DEPOIS_DO_ENDERECO = "Você escolhe o pagamento logo depois de confirmar o endereço."
        const val MUDE_PAGAMENTO_NO_RESUMO = "Para mudar o pagamento, faça isso no resumo."
        const val TROCO_RUIM = "Não entendi o valor. Mande só o número. Exemplo: 100"
    }
}

internal const val CONFIRA_SEU_PEDIDO = "Confira seu pedido"
private const val FOLGA_DA_PRIMEIRA_ENTREGA = 30

/** "entre 11h e 11h30"; sem o começo, "até 11h30". A mesma frase no resumo, na confirmação, em "Meu pedido" e na casa. */
fun faixa(de: Instant?, ate: Instant, fuso: java.time.ZoneId): String {
    val fim = hora(ate, fuso)
    val comeco = de?.let { hora(it, fuso) }
    return if (comeco == null || comeco == fim) "até $fim" else "entre $comeco e $fim"
}

/** O bairro que cobra a taxa do resto da cidade. Começa com `@` para nunca ser o id de um bairro cadastrado. */
const val OUTRO_BAIRRO: String = "@resto-da-cidade"

/** "Recebemos seu pedido #20!", com a chave Pix e o documento, quando for o caso. */
fun textoRecebido(numero: Int, f: PedidoFechado, loja: LojaNoTurno): String = textoRecebido(numero, f.conferirIdade, f.recebimento, f.pagamento, f.totalCents, f.previsaoDe, f.previsaoAte, loja, pagamentoDividido(f.observacao, f.pagamento).isNotEmpty(), poeParteNoPix(f.observacao, f.pagamento))

/** [parteNoPix]: escolheu dinheiro ou cartão e pôs uma parte no Pix ([poeParteNoPix]). Sem a chave aqui, ele teria de pedir. */
fun textoRecebido(numero: Int, conferirIdade: Boolean, recebimento: Recebimento, pagamento: Pagamento, totalCents: Long, previsaoDe: Instant?, previsaoAte: Instant?, loja: LojaNoTurno, dividido: Boolean = false, parteNoPix: Boolean = false): String = buildList<String> {
    add(Estilo.titulo("Recebemos seu pedido #$numero!", Estilo.FESTA))
    // Com o Pix ainda por pagar, "deu tudo certo" faria ele achar que acabou.
    val deuCerto = if (pagamento == Pagamento.PIX || parteNoPix) "" else "Deu tudo certo! "
    add("${deuCerto}A casa vai conferir. Para saber como está, mande *meu pedido*.")
    // A promessa gravada: se o prazo mudou depois do resumo, é aqui que o cliente fica sabendo.
    previsaoAte?.let { add(Estilo.comEmoji(Estilo.HORA, "Previsão: ${faixa(previsaoDe, it, loja.casa.fuso)}.")) }
    if (conferirIdade) add("Tenha um documento com foto na ${if (recebimento == Recebimento.ENTREGA) "entrega" else "retirada"}.")
    add("")
    val chavePix = TextosDaCasa.sanitizePixKeyForMessage(loja.pixChave)
    val soParte = parteNoPix && pagamento != Pagamento.PIX && Pagamento.PIX in loja.pagamentos && chavePix.isNotEmpty()
    if ((pagamento == Pagamento.PIX || soParte) && chavePix.isNotEmpty()) {
        addAll(listOf(Estilo.titulo("Chave Pix", Estilo.PAGAR), "", chavePix, "", "Para copiar só a chave, mande *chave*.", TextosDaCasa.titularEValor(totalCents.takeUnless { soParte }, loja, dividido || soParte), "Mande o comprovante nesta conversa.", ""))
    }
    add("NÃO É DOCUMENTO FISCAL")
}.joinToString("\n")
