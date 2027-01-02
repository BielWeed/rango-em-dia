package com.barberflow.app.cardapio

import java.time.Duration
import java.time.Instant

enum class Recebimento { ENTREGA, RETIRADA }

enum class Pagamento { PIX, CARTAO, DINHEIRO }

/** "Outro bairro", quando a casa entrega na cidade toda, é um destes, no fim da lista. */
data class Bairro(val id: String, val nome: String, val taxaCents: Long)

data class Prazo(val minMin: Int, val maxMin: Int) {
    /** A cozinha apertou: os dois lados andam juntos. */
    fun comAtraso(minutos: Int) = Prazo(minMin + minutos, maxMin + minutos)
}

/** A casa no instante do turno: o que o fechamento precisa saber de fora. [entrega] e [retirada] `null` = a casa não faz. */
data class LojaNoTurno(
    val casa: CasaNoTurno,
    val agora: Instant,
    /** Quando a casa volta a aceitar pedido, para o aviso de pausa. `null` = ninguém sabe. */
    val voltaAs: Instant? = null,
    val nome: String = "",
    val entrega: Prazo? = null,
    val retirada: Prazo? = null,
    val enderecoDaCasa: String = "",
    val bairros: List<Bairro> = emptyList(),
    val minimoCents: Long = 0L,
    val pagamentos: Set<Pagamento> = emptySet(),
    val pixChave: String = "",
    val pixTitular: String = "",
)

/** Como o cliente recebeu e pagou da última vez. */
data class Habitual(
    val recebimento: Recebimento,
    val pagamento: Pagamento,
    val comTroco: Boolean = false,
    val bairroId: String? = null,
    val endereco: String? = null,
)

enum class Parte { MONTANDO, IGUAL, RECEBER, BAIRRO, ENDERECO, CONFERE_ENDERECO, PAGAMENTO, TROCO, RESUMO, OBSERVACAO, MUDAR }

/** O pedido inteiro em andamento: o que o aplicativo grava entre uma mensagem e outra. */
data class Pedido(
    val montagem: Montagem = Montagem(),
    val parte: Parte = Parte.MONTANDO,
    val mostrados: List<String> = emptyList(),
    val pagina: Int = 0,
    val recebimento: Recebimento? = null,
    val bairroId: String? = null,
    val endereco: String? = null,
    /** O cliente leu o endereço que digitou e disse que está certo (pedido do dono, 22/12/2026). */
    val enderecoConferido: Boolean = false,
    val temLocalizacao: Boolean = false,
    val pagamento: Pagamento? = null,
    val comTroco: Boolean = false,
    val trocoCents: Long? = null,
    val observacao: String = "",
    /** Já respondeu "Igual à última vez?" neste pedido. */
    val igualRespondido: Boolean = false,
    /** Taxa e total que o último resumo mostrou. O "1" só fecha se ainda forem os mesmos. */
    val visto: Visto? = null,
    /** A frase do começo, quando pedia algo especial ("sem cebola"): só volta para o cliente, no resumo. Nunca vai para a casa. */
    val fraseDoComeco: String = "",
    /**
     * O que [observacao] virou em "Repetir o último": a do pedido passado, ou a que ele já tinha escrito no carrinho que saiu. Enquanto as duas
     * forem iguais, o resumo avisa que ela veio junto; ele mexeu no recado, por qualquer caminho, e o aviso acaba.
     */
    val observacaoTrazida: String = "",
    val comoVeio: ComoVeio = ComoVeio.DO_ULTIMO,
    /** Veio direto de "Repetir o último", sem passar pelo carrinho: a primeira pergunta diz a comida, e a marca sai quando ele responde a ela. */
    val veioDoRepetir: Boolean = false,
)

/** De onde veio a [Pedido.observacaoTrazida]: do último pedido, dele sem caber tudo, ou só desta conversa. */
enum class ComoVeio {
    DO_ULTIMO, DO_ULTIMO_CORTADA, DESTA_CONVERSA,
    /** Veio do último e ele já escreveu junto: continua cabendo até [MAX_SAUDE], porque o aviso mandou completar. */
    COMPLETADA,
}

data class Visto(val taxaCents: Long, val totalCents: Long)

/** O pedido confirmado pelo cliente, com tudo congelado. */
data class PedidoFechado(
    val linhas: List<LinhaDoCarrinho>,
    val subtotalCents: Long,
    val taxaCents: Long,
    val totalCents: Long,
    val recebimento: Recebimento,
    val bairro: Bairro?,
    val endereco: String?,
    val temLocalizacao: Boolean,
    val pagamento: Pagamento,
    val trocoCents: Long?,
    val observacao: String,
    /** Tem bebida alcoólica: a casa confere o documento na entrega ou na retirada. */
    val conferirIdade: Boolean,
    val previsaoDe: Instant,
    val previsaoAte: Instant,
    /** "40 a 60 min" ou "a partir das 11h30", contado da hora em que confirmou. */
    val previsao: String,
)

sealed interface Andamento {
    val pedido: Pedido

    /**
     * [refeita]: como em [Passo.Mostrar]. [entendeu] `false` conta para chamar uma pessoa da casa. [duvida]: ele perguntou de uma opção;
     * nada foi escolhido, e conta no teto das dúvidas.
     */
    data class Falar(
        override val pedido: Pedido, val fala: Fala, val refeita: Boolean = false, val entendeu: Boolean = true, val duvida: Boolean = false,
    ) : Andamento
    data class Menu(override val pedido: Pedido) : Andamento
    data class NadaAVenda(override val pedido: Pedido, val avisos: List<String> = emptyList()) : Andamento
    data class Parada(override val pedido: Pedido, val voltaAs: Instant?) : Andamento
    /** A casa não tem como receber ou cobrar agora: só uma pessoa resolve. */
    data class ChamarPessoa(override val pedido: Pedido) : Andamento
    data class Confirmado(override val pedido: Pedido, val fechado: PedidoFechado) : Andamento
}

fun fazerPedido(p: Pedido, habitual: Habitual?, loja: LojaNoTurno): Andamento = Fechador(loja, habitual).fazerPedido(p)

/** [perdidas]: nomes das linhas gravadas que não abriram mais. [observacao]: a do último pedido, que vem inteira para este. */
fun repetirUltimo(linhas: List<LinhaDoCarrinho>, perdidas: List<String>, p: Pedido, habitual: Habitual?, loja: LojaNoTurno, observacao: String = ""): Andamento =
    Fechador(loja, habitual).repetirUltimo(linhas, perdidas, p, observacao)

fun responder(p: Pedido, baloes: List<String>, habitual: Habitual?, loja: LojaNoTurno): Andamento = Fechador(loja, habitual).responder(p, baloes)

fun reexibir(p: Pedido, habitual: Habitual?, loja: LojaNoTurno): Andamento = Fechador(loja, habitual).reexibir(p)

/**
 * Procura no cardápio o que ele escreveu, aceitando erro de escrita. Só onde ele está procurando: no menu ([noMenu]) e nas listas.
 * Quantidade, receber, endereço, pagamento, troco e confirmar são decisão, e ali a semelhança nunca é consultada: sempre `null`.
 */
fun procurarNoCardapio(p: Pedido, escrito: String, habitual: Habitual?, loja: LojaNoTurno, noMenu: Boolean = false): Andamento? =
    if (noMenu || estaProcurando(p)) Fechador(loja, habitual).procurar(p, escrito)
    else if (p.parte == Parte.MONTANDO && p.montagem.conferencia == null && confirmandoOAchado(p.montagem)) Fechador(loja, habitual).procurar(p, escrito)?.takeIf { achouOutro(p, it) }
    else null

/** Em "É esse?", outro prato escrito troca a procura. O mesmo nome de novo não: ali ele precisa responder. */
private fun achouOutro(p: Pedido, a: Andamento): Boolean = (a as? Andamento.Falar)?.pedido?.montagem.let {
    it?.tela == Tela.BUSCA && it.tipoDeAchado != TipoDeAchado.TALVEZ && it.achados != p.montagem.achados
}

/**
 * "Quero uma feijoada" e logo "e uma coca", antes de a primeira resposta sair: ele nunca viu a feijoada, então a tela traz os pratos das duas
 * mensagens. O que a segunda não achou é dito em cima dos pratos da primeira. Só mostra: nada vai ao carrinho.
 * Se a primeira já entrou no pedido, a tela que contaria isso também não saiu: a de agora conta, para ele não pedir de novo.
 */
fun juntarAchados(antes: Pedido, agora: Andamento, habitual: Habitual?, loja: LojaNoTurno): Andamento {
    val junta = juntarPratos(antes, agora, habitual, loja)
    val noPedido = antes.montagem.carrinho
    if (junta !is Andamento.Falar || junta.pedido.parte != Parte.MONTANDO || junta.pedido.montagem.tela == Tela.CARRINHO || noPedido.isEmpty()) return junta
    return junta.copy(fala = junta.fala.copy(topo = listOfNotNull(junta.fala.topo, jaNoPedido(noPedido)).joinToString("\n")))
}

private fun juntarPratos(antes: Pedido, agora: Andamento, habitual: Habitual?, loja: LojaNoTurno): Andamento {
    val a = antes.montagem
    // "É um desses?" é palpite: não vale segurar.
    if (agora !is Andamento.Falar || antes.parte != Parte.MONTANDO || a.tela != Tela.BUSCA || a.achados.isEmpty() || a.tipoDeAchado == TipoDeAchado.TALVEZ) return agora
    val n = agora.pedido.montagem
    val achou = n.tela == Tela.BUSCA
    // O que acabou entre uma mensagem e a outra é dito: senão o prato só sumiria da tela.
    val listas = Listas(loja.casa)
    val aVenda = listas.itensAVenda(a).map { it.item.id }.toSet()
    fun prato(token: String) = parseSabor(token)?.first ?: token.removePrefix("item:")
    val (ficam, acabaram) = a.achados.filter { it !in n.achados }.partition { prato(it) in aVenda }
    val acabou = acabaram.map { listas.nomeDoItem(prato(it)) }.distinct().takeIf { it.isNotEmpty() }?.let { listOf(Avisos.acabou(it)) }.orEmpty()
    // Sem corte: a tela tem "Ver mais", e os da primeira mensagem vêm na frente.
    val todos = if (achou) ficam + n.achados else ficam
    if (ficam.isEmpty()) return agora.copy(fala = agora.fala.copy(avisos = acabou + agora.fala.avisos))
    val noLugar = a.tipoDeAchado == TipoDeAchado.NO_LUGAR
    val tipo = when {
        !achou -> a.tipoDeAchado
        n.tipoDeAchado == TipoDeAchado.TALVEZ -> TipoDeAchado.TALVEZ
        // O que veio no lugar do que ele queria não pode parecer que serve.
        noLugar || n.tipoDeAchado == TipoDeAchado.NO_LUGAR -> TipoDeAchado.NO_LUGAR
        else -> TipoDeAchado.VARIOS
    }
    // O cuidado com alergia e dieta vale se qualquer uma das duas perguntou por isso.
    val procurado = if (!achou || ehBuscaAlimentar(a.procurado)) a.procurado else n.procurado
    val junta = a.copy(achados = todos, tipoDeAchado = tipo, procurado = procurado, pagina = 0)
    val tela = Fechador(loja, habitual).reexibir(antes.copy(montagem = junta)) as? Andamento.Falar ?: return agora
    if (tela.pedido.montagem.tela != Tela.BUSCA) return agora
    // O que a primeira disse em cima da tela dela ("não achei", "acabou", "se for alergia") vem pelo aviso guardado de quem chamou.
    val avisos = acabou + agora.fala.avisos.map { it.replace(TextosDaCasa.VEJA_O_QUE_TEMOS, "") }
    return tela.copy(fala = tela.fala.copy(avisos = avisos), refeita = true, entendeu = agora.entendeu)
}

private val TELAS_DE_PROCURA = setOf(Tela.INICIO, Tela.CATEGORIAS, Tela.ITENS, Tela.VARIOS)

fun estaProcurando(p: Pedido): Boolean = p.parte == Parte.MONTANDO && p.montagem.conferencia == null &&
    (p.montagem.tela in TELAS_DE_PROCURA || (p.montagem.tela == Tela.BUSCA && !confirmandoOAchado(p.montagem)))

/** "Você quis dizer?" e "É esse?" pedem um sim: só o número, um sim claro ([isClearYes]), "não" ou o nome inteiro respondem. */
private fun confirmandoOAchado(m: Montagem): Boolean = m.tela == Tela.BUSCA && m.tipoDeAchado in setOf(TipoDeAchado.EXATO, TipoDeAchado.QUIS_DIZER, TipoDeAchado.TALVEZ)

/** O número da linha que ele copiou da tela de agora ([numeroDaCopia]). `null`: não é cópia, e a mensagem segue como veio. */
fun copiaDaTela(p: Pedido, escrito: String, habitual: Habitual?, loja: LojaNoTurno): Int? = Fechador(loja, habitual).copiaDaTela(p, escrito)

/**
 * A frase que nenhuma pergunta entendeu vai no recado do pedido, e o cliente lê isso na hora e de novo no resumo: o robô não precisa conhecer a doença
 * para a cozinha saber dela (decisão da caça 68). [a] é o que [responder] devolveu para [antes]. Só entra no lugar da linha que manda falar com a
 * casa: o aviso que ensina outra coisa continua como está, e a frase continua contando como não entendida.
 */
fun guardarAFrase(antes: Pedido, a: Andamento.Falar, ditos: List<String>, habitual: Habitual?, loja: LojaNoTurno, naoAnotei: String? = TextosDaCasa.NAO_ANOTEI): Andamento.Falar =
    Fechador(loja, habitual).guardarAFrase(antes, a, ditos, naoAnotei)

/** O mesmo no menu, antes de ele abrir a lista: o pedido com o recado e o que ele lê. `null`: não é recado. */
/** "Uma pequena de bife pra minha vó que tem gastrite": além da comida, a frase conta alguma coisa. */
fun pedidoComRecado(escrito: String, loja: LojaNoTurno): Boolean = Fechador(loja, null).pedidoComRecado(escrito)
fun contaAlgoAlem(escrito: String, loja: LojaNoTurno): Boolean = Fechador(loja, null).contaAlgoAlem(escrito)
fun recadoDoMenu(p: Pedido, escrito: String, loja: LojaNoTurno): Pair<Pedido, String>? = Fechador(loja, null).recadoDoMenu(p, escrito)

/** O cliente mandou a localização pelo WhatsApp, em qualquer momento. */
fun localizacao(p: Pedido, habitual: Habitual?, loja: LojaNoTurno): Andamento = Fechador(loja, habitual).localizacao(p)

/** A última conferência, dentro da gravação. `null` = algo mudou desde o resumo que o cliente viu. */
fun conferirParaGravar(p: Pedido, loja: LojaNoTurno): PedidoFechado? = (Fechador(loja, null).confirmar(p) as? Andamento.Confirmado)?.fechado

/** O texto pode responder à tela de agora? Pergunta de idade, endereço para conferir e resumo só depois de lidos: ali nada mandado antes vale. */
fun entende(p: Pedido, texto: String, loja: LojaNoTurno? = null): Boolean {
    val m = p.montagem
    // "Arroz" e logo "feijão": o segundo também escolhe, como "1" e logo "2" escolheriam. "Centroo" e logo "Centro": a correção vale.
    if (loja != null && p.parte != Parte.IGUAL) Fechador(loja, null).let { f ->
        if (p.parte == Parte.BAIRRO && f.respondeOBairro(texto)) return true
        if (p.parte == Parte.PAGAMENTO && f.trocoNoPagamento(p, texto) != null) return true
        f.peloNome(p, listOf(texto)).let { if (it != listOf(texto)) return entende(p, it.single()) }
    }
    val lida = when {
        p.parte == Parte.RESUMO || p.parte == Parte.CONFERE_ENDERECO || (p.parte == Parte.MONTANDO && m.tela == Tela.IDADE) -> return false
        p.parte == Parte.ENDERECO || p.parte == Parte.OBSERVACAO || p.parte == Parte.TROCO -> return texto.any { it.isLetterOrDigit() }
        p.parte != Parte.MONTANDO -> {
            if (VOLTAR in p.mostrados && nomeSimples(texto) in VOLTA_A_LISTA) return true
            lerEscolhas(listOf(texto), p.mostrados.size, Limite(1, 1))
        }
        pediuVoltar(listOf(texto)) -> return true
        m.tela == Tela.QUANTAS || m.tela == Tela.QUANTIDADE -> lerQuantidadeDaTela(m, listOf(texto), contaPecas(m, loja?.casa?.cardapio)).resposta
        saidaSozinha(m, listOf(texto), VOLTAR) -> return true
        aceitaVarias(m) && saidaSozinha(m, listOf(texto), DE_NOVO) -> return true
        aceitaVarias(m) -> lerVarias(m, listOf(texto))
        else -> lerEscolhas(listOf(texto), opcoesParaLer(m), m.limite)
    }
    return lida !is Resposta.Ruim
}

internal class Fechador(private val loja: LojaNoTurno, private val habitual: Habitual?) {
    private val telas = TelasDoFechamento(loja)

    // ---- A montagem por dentro do pedido

    fun fazerPedido(p: Pedido): Andamento = semVenda(p, daMontagem(p, comecar(p.montagem, loja.casa)))

    fun procurar(p: Pedido, escrito: String): Andamento? = buscar(p.montagem, escrito, loja.casa)?.let { semVenda(p, daMontagem(p, it)) }

    fun repetirUltimo(linhas: List<LinhaDoCarrinho>, perdidas: List<String>, p: Pedido, observacao: String): Andamento =
        semVenda(p, daMontagem(p, repetir(linhas, p.montagem, loja.casa, perdidas, observacao)))

    /** Casa aberta, com algo à venda, sem entrega/retirada ou sem pagamento: chama uma pessoa antes de abrir a lista. Carrinho começado segue como hoje. */
    private fun semVenda(antes: Pedido, a: Andamento): Andamento =
        if (antes.montagem.semPendencia().carrinho.isEmpty() && (jeitos.isEmpty() || loja.pagamentos.isEmpty()) && loja.recebendo && (a is Andamento.Falar || a is Andamento.ChamarPessoa)) {
            Andamento.ChamarPessoa(antes.copy(montagem = antes.montagem.semPendencia(), parte = Parte.MONTANDO, mostrados = emptyList(), pagina = 0, veioDoRepetir = false))
        } else a

    fun daMontagem(p: Pedido, passo: Passo): Andamento {
        val novo = p.copy(montagem = passo.montagem, parte = Parte.MONTANDO, mostrados = emptyList(), pagina = 0, veioDoRepetir = false)
        return when (passo) {
            is Passo.Mostrar -> Andamento.Falar(novo, passo.fala, passo.refeita)
            is Passo.NaoEntendi -> Andamento.Falar(novo, passo.fala, passo.refeita, entendeu = false)
            is Passo.Fechar -> fecharCarrinho(novo)
            is Passo.MenuPrincipal -> Andamento.Menu(novo)
            is Passo.NadaAVenda -> Andamento.NadaAVenda(novo, passo.avisos)
            is Passo.CasaParada -> Andamento.Parada(novo, loja.voltaAs)
            is Passo.Conferido -> {
                val mudou = passo.mudancas.map(Avisos::mudanca)
                // Só agora o repetido toma o lugar do pedido que estava começado: desistir no meio não perde nada.
                // O que ele escreveu nesta conversa é dele, e não do carrinho que saiu: fica inteiro, à vista no resumo, reconheça o robô uma
                // alergia ali ou não. O recado do último pedido soma com ele. A frase do começo também fica: o resumo lembra dela.
                val limpo = if (passo.repetindo) {
                    Pedido(
                        novo.montagem, temLocalizacao = novo.semEndereco().temLocalizacao, observacao = novo.observacao, fraseDoComeco = novo.fraseDoComeco,
                        observacaoTrazida = novo.observacaoTrazida, comoVeio = novo.comoVeio,
                    ).comADoUltimo(passo.observacao)
                } else novo
                // No pedido repetido, o cliente precisa ver o carrinho que mudou antes de seguir. Na conferência do resumo, vê o resumo.
                if (passo.repetindo && mudou.isNotEmpty()) carrinho(limpo, mudou) else seguir(limpo.copy(veioDoRepetir = passo.repetindo), mudou, refeita = true, conferido = true)
            }
        }
    }

    /**
     * Mínimo, troco e endereço só com o preço de agora: com o de antes, o robô recusava quem já chegou no mínimo, e quem pediu o que
     * acabou só descobria no resumo, depois de escrever tudo. Pausa não para ninguém aqui: ele recebe o aviso ao confirmar (§4.5, regra 9).
     */
    private fun fecharCarrinho(p: Pedido): Andamento = when (val passo = reconferir(p.montagem, loja.casa.copy(parada = loja.casa.momento.estado == EstadoDaCasa.FECHADA_PELA_CASA))) {
        is Passo.Conferido -> seguir(p.copy(montagem = passo.montagem), passo.mudancas.map(Avisos::mudanca), refeita = passo.mudancas.isNotEmpty(), conferido = true)
        else -> daMontagem(p, passo)
    }

    private fun carrinho(p: Pedido, avisos: List<String>): Andamento = daMontagem(p, mostrarCarrinho(p.montagem, loja.casa, avisos))

    // ---- O que falta perguntar

    private val jeitos: List<Recebimento> = listOfNotNull(
        Recebimento.ENTREGA.takeIf { loja.temEntrega },
        Recebimento.RETIRADA.takeIf { loja.retirada != null },
    )

    private fun bairro(p: Pedido): Bairro? = loja.bairros.firstOrNull { it.id == p.bairroId }

    /** Tira o que não vale mais e vai para a primeira pergunta sem resposta, ou para o resumo. */
    private fun seguir(p: Pedido, avisos: List<String> = emptyList(), refeita: Boolean = false, conferido: Boolean = false): Andamento {
        if (p.montagem.carrinho.isEmpty()) return daMontagem(p, comecar(p.montagem, loja.casa))
        if (jeitos.isEmpty() || loja.pagamentos.isEmpty()) return Andamento.ChamarPessoa(p)
        val subtotal = subtotal(p.montagem.carrinho) ?: return carrinho(p, avisos + Avisos.CHEIO)
        // O mínimo é da entrega: quem vem buscar pode levar um salgado só.
        val abaixo = subtotal < loja.minimoCents
        val ditos = avisos.toMutableList()
        var q = p
        // Antes da conta do mínimo: quem perdeu a retirada precisa ler por que o mínimo passou a valer.
        if (q.recebimento != null && q.recebimento !in jeitos) {
            ditos += telas.naoFazMais(q.recebimento!!)
            q = q.semEndereco().copy(recebimento = null)
        }
        if (abaixo && jeitos == listOf(Recebimento.ENTREGA)) return carrinho(q, ditos + telas.faltaParaOMinimo(subtotal, retira = false))
        // Quem voltou ao carrinho está sem "entregar" escolhido, mas com o bairro guardado: se a entrega virou o único jeito, confere também.
        val vaiDeEntrega = q.recebimento == Recebimento.ENTREGA || (q.recebimento == null && jeitos == listOf(Recebimento.ENTREGA))
        if (vaiDeEntrega && q.bairroId != null && bairro(q) == null) {
            ditos += TelasDoFechamento.SEM_BAIRRO
            q = q.semEndereco()
        }
        if (q.pagamento != null && q.pagamento !in loja.pagamentos) {
            ditos += telas.naoAceitaMais(q.pagamento!!)
            q = q.copy(pagamento = null, comTroco = false, trocoCents = null)
        }

        // Saiu uma opção: a lista nova tem outros números, e nada mandado antes de ela chegar escolhe nela.
        fun pergunta(x: Pedido): Andamento = mostrar(x, ditos, refeita || ditos.size > avisos.size)
        val primeiraVez = q.recebimento == null && q.pagamento == null && !q.igualRespondido && !q.temLocalizacao
        if (primeiraVez && habitualVale()) return pergunta(q.copy(parte = Parte.IGUAL))
        if (q.recebimento == null) {
            if (jeitos.size > 1) return pergunta(q.copy(parte = Parte.RECEBER))
            q = q.copy(recebimento = jeitos.single())
        }
        // Volta sem o "entregar" escolhido: ao fechar de novo, ele pode pedir mais ou trocar para retirada.
        if (abaixo && q.recebimento == Recebimento.ENTREGA) return carrinho(voltaParaOCarrinho(q), ditos + telas.faltaParaOMinimo(subtotal, retira = true))
        if (q.recebimento == Recebimento.ENTREGA) {
            if (q.bairroId == null) return pergunta(q.copy(parte = Parte.BAIRRO))
            if (q.endereco == null) return pergunta(q.copy(parte = Parte.ENDERECO))
            if (!q.enderecoConferido) return pergunta(q.copy(parte = Parte.CONFERE_ENDERECO))
        }
        val taxa = if (q.recebimento == Recebimento.ENTREGA) bairro(q)!!.taxaCents else 0L
        val total = Cents.plus(subtotal, taxa)
        if (!Cents.isValid(total)) return carrinho(q, ditos + Avisos.CHEIO)
        if (q.pagamento == null) {
            val unico = loja.pagamentos.singleOrNull()?.takeIf { it != Pagamento.DINHEIRO } ?: return pergunta(q.copy(parte = Parte.PAGAMENTO))
            q = q.copy(pagamento = unico, comTroco = false, trocoCents = null)
        }
        if (!conferido) {
            val passo = reconferir(q.montagem, loja.casa.copy(parada = loja.casa.momento.estado == EstadoDaCasa.FECHADA_PELA_CASA))
            if (passo !is Passo.Conferido) return daMontagem(p, passo).lida()
            if (passo.mudancas.isNotEmpty() || passo.montagem.carrinho != q.montagem.carrinho) {
                return seguir(p.copy(montagem = passo.montagem), avisos + passo.mudancas.map(Avisos::mudanca), refeita = refeita || passo.mudancas.isNotEmpty(), conferido = true)
            }
        }
        // Troco só existe em dinheiro, e só quando sobra.
        if (q.pagamento != Pagamento.DINHEIRO || q.trocoCents == total) q = q.copy(comTroco = false, trocoCents = null)
        if (q.comTroco && !divideAConta(q)) {
            val troco = q.trocoCents
            if (troco != null && troco <= total) ditos += telas.trocoNaoCobre(troco, total)
            // Tirou itens depois de dizer o troco: a sobra cresceu, e a conferência vale de novo.
            if (troco != null && trocoAlto(troco, total)) ditos += telas.trocoAlto(troco, total)
            if (troco == null || troco <= total || trocoAlto(troco, total)) return pergunta(q.copy(parte = Parte.TROCO, trocoCents = null))
        }
        val antes = q.visto
        if (antes != null && antes.taxaCents != taxa) ditos += telas.taxaMudou(bairro(q), taxa)
        return pergunta(q.copy(parte = Parte.RESUMO, visto = Visto(taxa, total)))
    }

    /** Quem disse "igual à última vez" e ficou abaixo do mínimo ouve a mesma pergunta quando completar, em vez de escrever o endereço de novo. */
    private fun voltaParaOCarrinho(p: Pedido): Pedido {
        val h = habitual
        val igual = p.igualRespondido && h != null && h.endereco != null && p.endereco == h.endereco && p.bairroId == h.bairroId
        if (!igual) return p.copy(recebimento = null)
        return p.semEndereco().copy(recebimento = null, pagamento = null, comTroco = false, trocoCents = null, igualRespondido = false)
    }

    /** "Igual à última vez?" só aparece se tudo dela ainda vale agora. */
    private fun habitualVale(): Boolean {
        val h = habitual ?: return false
        val entregaVale = h.recebimento == Recebimento.RETIRADA || (loja.bairros.any { it.id == h.bairroId } && !h.endereco.isNullOrBlank())
        return h.recebimento in jeitos && entregaVale && h.pagamento in loja.pagamentos
    }

    private fun mostrar(p: Pedido, avisos: List<String> = emptyList(), refeita: Boolean = false, entendeu: Boolean = true): Andamento {
        val pagina = p.pagina.takeIf { p.parte == Parte.BAIRRO } ?: 0
        val d = telas.desenhar(p.copy(pagina = pagina), habitual)
        return Andamento.Falar(p.copy(mostrados = d.opcoes.map { it.token }, pagina = d.pagina), d.fala(avisos), refeita, entendeu)
    }

    fun reexibir(p: Pedido): Andamento {
        if (p.parte == Parte.MONTANDO) return daMontagem(p, reexibir(p.montagem, loja.casa))
        // MUDAR e OBSERVACAO são telas que o cliente pediu: não estão entre as que faltam.
        if (p.parte == Parte.MUDAR || p.parte == Parte.OBSERVACAO) return mostrar(p)
        val novo = if (p.parte == Parte.IGUAL && !habitualVale()) seguir(p.copy(igualRespondido = true)) else seguir(p)
        return if (novo is Andamento.Falar) novo.copy(refeita = novo.refeita || novo.pedido.parte != p.parte || novo.pedido.mostrados != p.mostrados || novo.pedido.visto != p.visto) else novo
    }

    private fun naoEntendi(p: Pedido, aviso: String?, duvida: Boolean = false): Andamento {
        val novo = reexibir(p)
        return if (novo is Andamento.Falar) novo.copy(fala = novo.fala.copy(avisos = novo.fala.avisos + listOfNotNull(aviso)), entendeu = false, duvida = duvida) else novo
    }

    fun localizacao(p: Pedido): Andamento = soNaPrimeira(p, ::comOPino)

    /** A comida do Repetir vem na primeira tela, toda vez que ela volta. Na seguinte, ou na outra página, ele já leu. Vale a marca de antes da resposta: a que nasce agora, depois da idade, é da tela que ele ainda vai ler. */
    private fun soNaPrimeira(p: Pedido, vai: (Pedido) -> Andamento): Andamento {
        val a = vai(p)
        val outra = a.pedido.parte != p.parte || a.pedido.pagina != p.pagina
        if (!outra || !p.veioDoRepetir || !a.pedido.veioDoRepetir || a !is Andamento.Falar) return a
        // O que o resumo traz em cima é o aviso da observação, e não a comida.
        return a.copy(pedido = a.pedido.copy(veioDoRepetir = false), fala = if (a.pedido.parte == Parte.RESUMO) a.fala else a.fala.copy(topo = null))
    }

    private fun comOPino(p: Pedido): Andamento {
        // Pedido de retirada não usa pino de entrega: avisa sem gravar a localização.
        if (p.recebimento == Recebimento.RETIRADA) {
            val novo = reexibir(p)
            return if (novo is Andamento.Falar) novo.copy(fala = novo.fala.copy(avisos = listOf(TelasDoFechamento.LOCALIZACAO_RETIRADA) + novo.fala.avisos)) else novo
        }
        // Entrega com endereço já conferido: volta a conferir para não juntar texto de um lugar com pino de outro, sem perder pagamento nem troco.
        val conferirDeNovo = p.recebimento == Recebimento.ENTREGA && p.endereco != null && p.enderecoConferido &&
            (p.parte == Parte.PAGAMENTO || p.parte == Parte.TROCO || p.parte == Parte.RESUMO)
        val atualizado = if (conferirDeNovo) p.copy(temLocalizacao = true, enderecoConferido = false, visto = null) else p.copy(temLocalizacao = true)
        val novo = reexibir(atualizado)
        return if (novo is Andamento.Falar) novo.copy(fala = novo.fala.copy(avisos = listOf(TelasDoFechamento.LOCALIZACAO) + novo.fala.avisos)) else novo
    }

    // ---- Resposta do cliente

    fun responder(p: Pedido, ditos: List<String>): Andamento = soNaPrimeira(p) { ler(it, ditos) }

    private fun ler(p: Pedido, ditos: List<String>): Andamento {
        val escritoNaLista = ditos.joinToString(" ")
        if (p.parte == Parte.BAIRRO && escritoNaLista.any { it.isLetter() }) bairroPeloNome(escritoNaLista)?.let { return escolher(p, "bairro:${it.id}") }
        // Escolheu "Entregar" sem querer: na lista de bairros, "vou buscar" ainda troca.
        if (p.parte == Parte.BAIRRO && querRetirar(escritoNaLista)) return retirar(p)
        if (p.parte in PARTES_QUE_OUVEM_A_RETIRADA && retiradaComItem(escritoNaLista)) return retirarSemMudarOsItens(p)
        if (p.parte == Parte.MONTANDO) perguntaDeOpcao(p, ditos)?.let { return it }
        val baloes = peloNome(p, ditos)
        if (p.parte == Parte.MONTANDO && baloes == ditos) nomeDeMaisDeUma(p, ditos)?.let { return naoEntendi(p, it, duvida = true) }
        if (p.parte == Parte.MONTANDO) return ensinaACasa(daMontagem(p, responder(p.montagem, baloes, loja.casa)), ditos)
        if (lerEscolhas(baloes, 1, Limite(1, 1)) == Resposta.Menu) return daMontagem(p, Passo.MenuPrincipal(p.montagem.semPendencia()))
        val escrito = baloes.joinToString(" ").replace(ESPACOS, " ").trim()
        // "Pix" e logo "dinheiro" é correção, e "aceita pix e cartão?" é pergunta: só vale a frase que divide mesmo.
        val divisao = formasDitas(escrito, null).takeIf { it.comParte || (it.formas.isNotEmpty() && baloes.size == 1 && !terminaEmPergunta(escrito)) }
        if (p.parte == Parte.PAGAMENTO && divisao != null) return naoEntendi(p, TextosDaCasa.paraDividir(Pagamento.PIX in divisao.formas && Pagamento.PIX in loja.pagamentos))
        if (p.parte == Parte.PAGAMENTO && baloes.size == 1 && !riscado(escrito) && !terminaEmPergunta(escrito) && !divideAConta(p, escrito))
            trocoNoPagamento(p, escrito)?.let { return if (Pagamento.DINHEIRO !in loja.pagamentos) escolher(p, "pagar:DINHEIRO+troco") else troco(p.copy(pagamento = Pagamento.DINHEIRO, comTroco = true, trocoCents = null), it) }
        return when (p.parte) {
            Parte.ENDERECO -> when {
                querRetirar(escrito) -> retirar(p)
                // Apertou o bairro errado: "voltar" não é nome de rua.
                nomeSimples(escrito) in QUER_VOLTAR -> if (loja.bairros.size > 1) seguir(p.copy(bairroId = null), refeita = true) else seguir(p.copy(recebimento = null, bairroId = null, igualRespondido = true), refeita = true)
                else -> endereco(p, escrito)
            }
            Parte.TROCO -> troco(p, escrito)
            Parte.OBSERVACAO -> {
                // Cada linha é um recado: "sem cebola" e, na de baixo, "troco pra 100".
                fun emLinhas(falas: List<String>) = falas.joinToString(" ").replace(LINHAS, "; ").replace(ESPACOS, " ").trim()
                // "Sem cebola" e logo "vou buscar": o segundo balão é ordem, e o primeiro continua sendo recado.
                if (baloes.size > 1 && p.recebimento == Recebimento.ENTREGA && querRetirar(baloes.last())) {
                    val antes = observacao(p, emLinhas(baloes.dropLast(1)))
                    retirar(((antes as? Andamento.Falar)?.pedido ?: p).copy(parte = Parte.OBSERVACAO))
                } else observacao(p, emLinhas(baloes))
            }
            // Confira o endereço e o resumo não têm "Voltar" numerado, mas aceitam a palavra escrita para desfazer o passo.
            else -> ensinaACasa(ditos = ditos, a = if ((VOLTAR in p.mostrados || p.parte in FECHAMENTO_COM_VOLTA_ESCRITA) && nomeSimples(escrito) in VOLTA_A_LISTA) {
                escolher(p, VOLTAR)
            } else if (p.parte == Parte.IGUAL && !riscado(escrito) && nomeSimples(escrito) in NAO) {
                if (!p.veioDoRepetir && VOLTAR in p.mostrados) escolher(p, VOLTAR) else naoEntendi(p, telas.paraMudarNoIgual(p.mostrados), duvida = true)
            } else when (val lida = lerEscolhas(if (p.parte == Parte.CONFERE_ENDERECO || p.parte == Parte.RESUMO) listOf(simOuNao(escrito, p)) else baloes, p.mostrados.size, Limite(1, 1))) {
                is Resposta.Numeros -> escolher(p, p.mostrados[lida.valores.single() - 1])
                is Resposta.Ruim -> {
                    val dito = nomeSimples(escrito)
                    val bairro = p.parte == Parte.BAIRRO && escrito.any { it.isLetter() }
                    val fora = if (loja.bairros.any { it.id == OUTRO_BAIRRO }) TelasDoFechamento.BAIRRO_NA_LISTA else TelasDoFechamento.BAIRRO_FORA
                    val semTroco = p.mostrados.indexOf("pagar:DINHEIRO") + 1; val comTroco = p.mostrados.indexOf("pagar:DINHEIRO+troco") + 1
                    val dinheiro = p.parte == Parte.PAGAMENTO && semTroco > 0 && comTroco > 0 && ("dinheiro" in dito || "troco" in dito)
                    val recado = p.parte == Parte.RESUMO && (pareceRecado(escrito) || (divisao != null && !terminaEmPergunta(escrito)))
                    val mudar = p.parte == Parte.RESUMO && mudaOPedido(dito, loja.casa.cardapio, p.montagem.carrinho)
                    val mudarDados = p.parte == Parte.RESUMO && (MUDA_ENDERECO_OU_PAGAMENTO.containsMatchIn(dito) || VOU_PAGAR_COM.matches(dito)) &&
                        !pedeCuidado(dito) && !citaAlimento(dito) && !citaComida(dito, loja) && !contaDeAlguem(escrito) && !ALGUEM_TEM.containsMatchIn(dito) && divisao == null
                    val fechar = p.parte == Parte.RESUMO && achaQueFechou(dito)
                    val semRecadoNaConf = p.parte == Parte.CONFERE_ENDERECO && !pedeCuidado(dito) && !citaAlimento(dito) && !citaComida(dito, loja) && !contaDeAlguem(escrito) && !ALGUEM_TEM.containsMatchIn(dito) && divisao == null
                    val trocoNaConf = semRecadoNaConf && (trocoSemEndereco(escrito) || mencionaTrocoNoEndereco(escrito) || dito.removePrefix("e ") in SEM_TROCO_ESCRITO || PAGO_COM.matches(semPontoFinal(escrito)) || SO_TROCO.matches(semPontoFinal(escrito)))
                    val pagarNaConf = semRecadoNaConf && (VOU_PAGAR_COM.matches(dito) || (MUDA_ENDERECO_OU_PAGAMENTO.containsMatchIn(dito) && MUDA_O_PAGAMENTO.containsMatchIn(dito)))
                    naoEntendi(p, if (mudar) TelasDoFechamento.paraMudarOPedido(p.mostrados.indexOf("itens") + 1).comAlergia(escrito)
                        else if (fechar) TelasDoFechamento.paraConfirmar(p.mostrados.indexOf("confirmar") + 1) else if (mudarDados) telas.paraMudar(p.mostrados)
                        else if (trocoNaConf) TelasDoFechamento.TROCO_NAO_ANOTADO
                        else if (pagarNaConf) if (p.pagamento == null) TelasDoFechamento.PAGAMENTO_DEPOIS_DO_ENDERECO else TelasDoFechamento.MUDE_PAGAMENTO_NO_RESUMO
                        else if (recado) TelasDoFechamento.paraMandarRecado(p.mostrados.indexOf("observacao") + 1).comAlergia(escrito) else if (bairro && perguntaNaListaDeBairros(escrito)) TextosDaCasa.NAO_SEI else if (bairro) fora.comAlergia(escrito).takeIf { bairroDoComeco(escrito) == null } else if (dinheiro) "Em dinheiro: mande $semTroco para sem troco ou $comTroco para com troco." else Avisos.motivo(lida.motivo, Limite(1, 1), ""),
                        duvida = !mudar && (fechar || mudarDados || trocoNaConf || pagarNaConf))
                }
                else -> naoEntendi(p, Avisos.motivo(MotivoRuim.NAO_ENTENDI, Limite(1, 1), ""))
            })
        }
    }

    /** No lugar do "Não entendi": a pergunta que o robô não sabe, o item fora da lista e a frase que ele não leu. Pergunta pura não conta erro enquanto houver folga. */
    private fun ensinaACasa(a: Andamento, ditos: List<String>): Andamento {
        if (a !is Andamento.Falar || a.entendeu) return a
        val naoEntendi = Avisos.motivo(MotivoRuim.NAO_ENTENDI, Limite(1, 1), "")
        if (naoEntendi !in a.fala.avisos) return a
        val dito = ditos.joinToString(" ")
        if (a.pedido.parte == Parte.MONTANDO && (terminaEmPergunta(dito) || ehPergunta(nomeSimples(dito)))) {
            respostaDePrecoOuTem(a.pedido, dito)?.let { resposta ->
                return a.copy(fala = a.fala.copy(avisos = a.fala.avisos.map { if (it == naoEntendi) resposta else it }), entendeu = true, duvida = true)
            }
        }
        val pergunta = perguntaSemResposta(dito)
        val ensina = when {
            pergunta -> TextosDaCasa.NAO_SEI
            a.pedido.parte == Parte.MONTANDO && a.pedido.montagem.tela !in NAO_E_LISTA_NA_MONTAGEM && !soComida(dito) && soItemForaDaLista(a.pedido, dito) -> if (MEIO_A_MEIO.containsMatchIn(nomeSimples(dito))) MEIO_FORA_DA_LISTA else NAO_ESTA_NA_LISTA
            ehFrase(dito) -> TextosDaCasa.RECADO_OU_ALERGIA
            else -> return a
        }
        return a.copy(fala = a.fala.copy(avisos = a.fala.avisos.map { if (it == naoEntendi) ensina else it }), duvida = a.duvida || (pergunta && !afirmaEPergunta(dito)))
    }

    /**
     * Com "?" o nome de uma opção não marca nem soma: categoria e item com perguntas abrem, e o resto só diz qual é o número. "Tem
     * cheddar?" e "tem borda de cheddar?" valem o mesmo. `null`: não é nome de opção, e a mensagem segue como veio.
     */
    private fun perguntaDeOpcao(p: Pedido, ditos: List<String>): Andamento? {
        val balao = ditos.singleOrNull()?.trim()?.takeIf(::terminaEmPergunta) ?: return null
        val numero = (doNome(p, balao) ?: semOTem(p, balao)?.let { doNome(p, it) })?.toIntOrNull() ?: return null
        val token = p.montagem.mostrados.getOrNull(numero - 1) ?: return null
        val abre = { responder(p.montagem, listOf("$numero"), loja.casa) }
        when (token.substringBefore(':')) {
            "categoria", "cardapio" -> return daMontagem(p, abre())
            // Item sem pergunta nenhuma iria direto ao carrinho, à quantidade ou à pergunta de idade: isso já é escolher.
            "item" -> abre().let { if (it.montagem.tela !in JA_E_ESCOLHER) return daMontagem(p, it) }
            // Na lista de linhas, o número tira o item: o nome com "?" também só aponta.
            "opcao", "tirar", "linha" -> Unit
            else -> return null
        }
        val agora = reexibir(p) as? Andamento.Falar ?: return null
        val nome = agora.fala.opcoes.getOrNull(numero - 1)?.texto?.lineSequence()?.first()
            ?.substringBefore(", R$")?.substringBefore(", + R$")?.removeSuffix(" ✓")?.removeSuffix(SO_SOZINHO) ?: return null
        return agora.copy(fala = agora.fala.copy(avisos = agora.fala.avisos + Avisos.qualNumero(nome, numero)), duvida = true)
    }

    /** "Tem borda de cheddar?" sem o "tem" e sem o nome da pergunta da tela. */
    private fun semOTem(p: Pedido, balao: String): String? {
        val dito = nomeSimples(balao).takeIf { it.startsWith("tem ") }?.removePrefix("tem ") ?: return null
        val etapa = loja.casa.cardapio.etapas.firstOrNull { it.id == p.montagem.etapaId }?.let { nomeSimples(it.nome) } ?: return dito
        val comoChamam = listOf(etapa, etapa.removeSuffix("s"), etapa.removeSuffix("es"))
        return comoChamam.firstOrNull { dito.startsWith("$it de ") }?.let { dito.removePrefix("$it de ") } ?: dito
    }

    /** Responde preço de um item à venda agora ou confirma opção de pergunta futura do mesmo item, sem contar erro nem alterar o pedido. */
    private fun respostaDePrecoOuTem(p: Pedido, escrito: String): String? {
        val simples = nomeSimples(escrito)
        if (respostaDaCasa(simples, loja, p.recebimento) != null || falaDeOutraHora(simples, loja) || pedeGente(simples) ||
            falaDeRestricao(simples, loja.casa.cardapio) || pedeCuidado(simples) || ALGUEM_TEM.containsMatchIn(simples) ||
            afirmaEPergunta(escrito) || passouMal(escrito) || perguntaOValor(simples) || contestaOValor(simples) ||
            PEDE_NA_PERGUNTA.containsMatchIn(simples) || DO_TOTAL.containsMatchIn(simples)
        ) return null
        val (ehPreco, alvo) = extrairAlvo(escrito) ?: return null
        val listas = Listas(loja.casa)
        if (!ehPreco) temNaProximaPergunta(p.montagem, listas, alvo)?.let { return it }
        if (casaComOpcaoDoItem(p.montagem, alvo)) return null
        val todosItens = loja.casa.cardapio.itens.map { textoSimples(it.nome) }.toSet()
        val aVenda = listas.itensAVenda(p.montagem).filter { p.montagem.maiorDeIdade != false || !it.item.alcool }
        val item = acharUnico(alvo, aVenda, { it.item.nome }, todosItens).singleOrNull() ?: return null
        val nome = listas.categoriaADizer(item.item)?.let { "${limpo(item.item.nome)} ($it)" } ?: limpo(item.item.nome)
        return listas.precoDe(p.montagem, item)?.let { "$nome: $it." }
    }

    /** Alvo que casa largamente com qualquer opção ligada do item em montagem (inclusive acabada): na dúvida, cala o preço de outro item. */
    private fun casaComOpcaoDoItem(m: Montagem, alvo: String): Boolean {
        val itemId = m.rascunho?.itemId ?: return false
        val c = loja.casa.cardapio
        val etapas = c.etapas.filter { it.itemId == itemId && it.ativa }.associateBy { it.id }
        if (etapas.isEmpty()) return false
        val daCasa = c.lista.associateBy { it.id }
        fun semS(s: String) = s.removeSuffix("s").takeIf { it.length >= 3 } ?: s
        return c.opcoes.any { op ->
            val etapa = (if (op.ativa) etapas[op.etapaId] else null) ?: return@any false
            val nome = daCasa[op.opcaoDaCasaId]?.nome?.let(::textoSimples)?.takeIf { it.length >= 3 } ?: return@any false
            listOfNotNull(alvo, semPrefixoDeEtapa(alvo, etapa.nome)).any { a ->
                listOfNotNull(nome, semPrefixoDeEtapa(nome, etapa.nome)).any { n ->
                    val junto = n.replace(" ", "")
                    semS(a) == semS(n) || n.startsWith("$a ") || n.startsWith("${semS(a)} ") || (junto.length >= 4 && semS(a) == semS(junto))
                }
            }
        }
    }

    /** A opção perguntada em "tem X?" está numa pergunta mais à frente do mesmo item em montagem, com certeza de aparecer. */
    private fun temNaProximaPergunta(m: Montagem, listas: Listas, alvo: String): String? {
        if (m.tela != Tela.ETAPA) return null
        val r = m.rascunho ?: return null
        val item = listas.itemDe(m, r) ?: return null
        val atual = item.etapas.indexOfFirst { it.etapa.id == m.etapaId }.takeIf { it >= 0 } ?: return null
        val tamanhoId = listas.tamanhoDe(item, r.escolhas)
        val tamanhos: List<String?> = if (tamanhoId != null) listOf(tamanhoId) else item.tamanho?.let { listas.possiveis(m, it, null).map { t -> t.id } } ?: listOf(null)
        val pronto = listas.perguntaComoQuer(m, r, item)
        val futuras = item.etapas.drop(atual + 1).mapNotNull { e ->
            if (pronto && listas.adicional(e)) return@mapNotNull null
            val pedidas = r.escolhas.porEtapa[e.etapa.id]
            val porTamanho = tamanhos.map { t ->
                val ps = listas.possiveis(m, e, t)
                val lim = listas.limite(e, t, ps)
                if (pedidas == null && m.conferencia != null && e.etapa.id !in r.refazer && lim.min == 0) return@mapNotNull null
                if (pedidas != null && listas.serve(pedidas, ps, lim)) return@mapNotNull null
                if (ps.size < lim.min) return@mapNotNull null
                ps
            }
            porTamanho.firstOrNull().orEmpty().filter { op -> porTamanho.all { ps -> ps.any { it.casa.id == op.casa.id } } }.takeIf { it.isNotEmpty() }?.let { e to it }
        }
        if (futuras.isEmpty()) return null
        val c = loja.casa.cardapio
        val daCasa = c.lista.associateBy { it.id }
        fun todos(etapas: List<EtapaAVenda>): Set<String> = etapas.map { it.etapa.id }.toSet().let { ids ->
            c.opcoes.filter { it.etapaId in ids }.mapNotNull { daCasa[it.opcaoDaCasaId]?.nome?.let(::textoSimples) }.toSet()
        }
        val direto = acharUnico(alvo, futuras.flatMap { it.second }, { it.nome }, todos(futuras.map { it.first })).distinctBy { it.casa.id }
        if (direto.isNotEmpty()) return direto.singleOrNull()?.let { respostaTemMaisAFrente(it.nome, casaExato(alvo, it.nome)) }
        val achadas = futuras.mapNotNull { (e, ops) -> semPrefixoDeEtapa(alvo, e.etapa.nome)?.let { Triple(e, ops, it) } }
            .flatMap { (e, ops, resto) ->
                val todosDaEtapa = todos(listOf(e)).flatMap { n -> listOfNotNull(n, semPrefixoDeEtapa(n, e.etapa.nome)) }.toSet()
                acharUnico(resto, ops, { semPrefixoDeEtapa(textoSimples(it.nome), e.etapa.nome) ?: it.nome }, todosDaEtapa)
                    .map { op -> Triple(op, resto, semPrefixoDeEtapa(textoSimples(op.nome), e.etapa.nome) ?: op.nome) }
            }.groupBy { it.first.casa.id }
        return achadas.values.singleOrNull()?.let { matches ->
            val op = matches.first().first
            respostaTemMaisAFrente(op.nome, matches.any { (_, resto, nomeNorm) -> casaExato(resto, nomeNorm) })
        }
    }

    /** O nome de um bairro, ou "vou buscar" onde dá para retirar. */
    fun respondeOBairro(escrito: String): Boolean =
        escrito.any { it.isLetter() } && (bairroPeloNome(escrito) != null || querRetirar(escrito))

    /** "Troco pra 50" ou "dinheiro, troco para 100" na tela de pagamento: devolve o texto do valor quando há um valor só. */
    fun trocoNoPagamento(p: Pedido, escrito: String): String? =
        if ("pagar:DINHEIRO+troco" !in p.mostrados) null
        else TROCO_NO_PAGAMENTO.matchEntire(escrito.trim())?.groupValues?.get(1)?.takeIf { lerDinheiro(it) != null }

    /** "Vou buscar" no lugar do bairro ou da rua. Numa casa sem retirada também não é nem um nem outro. */
    private fun querRetirar(escrito: String) = loja.falaDeRetirar(nomeSimples(escrito))

    private fun retirar(p: Pedido): Andamento =
        if (Recebimento.RETIRADA in jeitos) escolher(p, "receber:${Recebimento.RETIRADA.name}") else naoEntendi(p, TextosDaCasa.SEM_RETIRADA)

    /** [naoAnotei]: o que dizer a quem escreveu a comida em vez de escolher. `null`: há um pedido na casa, e a frase pode ser dele. */
    fun guardarAFrase(antes: Pedido, a: Andamento.Falar, ditos: List<String>, naoAnotei: String?): Andamento.Falar {
        val p = a.pedido
        if (a.entendeu) return if (antes.parte == Parte.ENDERECO && p.parte == Parte.CONFERE_ENDERECO && ditos.none(::pareceLinhaDeOpcao)) enderecoQueEraRecado(a) else a
        if (a.duvida) return a
        val aviso = a.fala.avisos.lastOrNull()
        val semResposta = aviso != null && (aviso in SO_FALANDO_COM_A_CASA || aviso.endsWith(TextosDaCasa.SE_FOR_ALERGIA))
        if (p.parte == Parte.TROCO) trocoComRecado(p, ditos.emUmaLinha())?.let { return it }
        if (!semResposta && !temParaOPapel(ditos.emUmaLinha(), loja)) return a
        // "Tenho gastrite" e logo "1": o número não é do recado, e também não escolhe nada antes de ele ler a tela nova.
        val comLetra = ditos.filter { balao -> balao.any { it.isLetter() } }; val escrito = comLetra.emUmaLinha()
        if (p.parte == Parte.ENDERECO && TelasDoFechamento.pareceEndereco(escrito)) return a
        if (naoAnotei != null && !terminaEmPergunta(escrito) && soPedeComida(p, escrito)) return a.copy(fala = a.fala.copy(avisos = a.fala.avisos.dropLast(1) + naoAnotei))
        val (novo, lido) = (if (terminaEmPergunta(escrito)) null else ensinaOCaminho(p, escrito)?.let { p to it }) ?: guardando(p, comLetra.filterNot(::pareceLinhaDeOpcao).emUmaLinha())
            ?: ensinaATrocar(p, escrito).takeUnless { terminaEmPergunta(escrito) }?.let { p to it } ?: return a
        if (!semResposta && novo.observacao == p.observacao) return a
        // "Vou pagar em dinheiro, nada de porco": o recado vai, e ele continua lendo como escolher o dinheiro.
        val texto = if (semResposta || aviso == null) lido else "$lido\n$aviso"
        if (novo.parte == Parte.MONTANDO) return a.copy(pedido = novo, fala = a.fala.copy(avisos = a.fala.avisos.dropLast(1) + texto))
        return naoEntendi(novo, texto) as? Andamento.Falar ?: a
    }

    fun recadoDoMenu(p: Pedido, escrito: String): Pair<Pedido, String>? = if (!terminaEmPergunta(escrito) && soPedeComida(p, escrito)) p to TextosDaCasa.NAO_ANOTEI else if (pareceLinhaDeOpcao(escrito) || ensinaOCaminho(p, escrito) != null) null else guardando(p, escrito)
    private fun List<String>.emUmaLinha() = joinToString(" ").replace(ESPACOS, " ").trim()

    /**
     * No endereço a frase nunca é recusada: fica guardada, e a conferência aparece do mesmo jeito. Aperte ele 1, 2 ou nada, ela está no recado. Com
     * número pode ser rua ("Tiradentes 450"): só entra se ele fala de si ou nega alguma coisa.
     */
    private fun enderecoQueEraRecado(a: Andamento.Falar): Andamento.Falar {
        val p = a.pedido; val frase = p.endereco ?: return a
        if (!(pedeComida(nomeSimples(frase), loja) && contaAlgoAlem(frase)) && TelasDoFechamento.pareceEndereco(frase)) return a
        if (ensinaOCaminho(p, frase) != null || !guardavel(p, frase)) return a
        val recado = p.somado(paraOPapel(frase)) ?: return a
        val avisos = if (HORA_DE_ENTREGA.containsMatchIn(nomeSimples(frase)) && falaDeHora(frase, loja) && TextosDaCasa.ANOTEI_SEM_HORA !in a.fala.avisos) a.fala.avisos + TextosDaCasa.ANOTEI_SEM_HORA else a.fala.avisos
        return mostrar(p.comMaisUm(recado), avisos, a.refeita) as? Andamento.Falar ?: a
    }

    /**
     * Pede comida, e todas as palavras são de comida, quantidade, tamanho, dinheiro ou gentileza. Uma palavra desconhecida ("pra minha vó que tem
     * gastrite") conta alguma coisa: a frase vai ao papel, e ele lê que falta pedir a comida.
     */
    private fun soComida(escrito: String): Boolean = pedeComida(nomeSimples(escrito), loja) && todasConhecidas(escrito)
    /** Sem contar as de pagamento, quando fala de dinheiro: aí, "bem passado" e "não quero cebola" já são da cozinha. */
    fun todasConhecidas(escrito: String): Boolean {
        val nomes = doCardapio()
        // "João: frango" e "rua das flores 120" não contam nada à cozinha.
        val semOLugar = NOME_DA_LISTA.replace(escrito, " ").split(PONTUACAO).filterNot { ehFrase(it) && TelasDoFechamento.pareceEndereco(it) && !FALA_DE_SI.containsMatchIn(nomeSimples(it)) && !pedeComida(nomeSimples(it), loja) }.joinToString(" ")
        val dito = nomeSimples(escrito); val paga = falaSoDeDinheiro(escrito, dito); val soPaga = paga && !pedeComida(dito, loja)
        // "Já paguei, deixa na porta", "estou na porta", "manda pouco": as palavras são de pagamento/escolha, mas o recado é operacional/cozinha.
        if (paga && (DEIXA_EM.containsMatchIn(dito) || MANDA_POUCO.containsMatchIn(dito) || NA_PORTA_OPERACIONAL.containsMatchIn(dito))) return false
        return palavras(semOQueNaoESaude(nomeSimples(SOU_FULANO.replace(semOLugar, " "))).let { if (paga) semOPagamento(it) else it }).all {
            it.length <= 1 || it in SO_ESCOLHA || it.all(Char::isDigit) || (paga && it in DE_PAGAR) || (!soPaga && (it in DA_TROCA || it in DE_QUEM_PEDE || it in nomes || citaComida(it, loja) || citaAlimento(it)))
        }
    }

    /** Fora do pedido escrito: um trecho separado por vírgula que não é de comida nem de dinheiro ("..., uma é de quem tem gota"). */
    fun contaAlgoAlem(escrito: String): Boolean = contaRestricao(nomeSimples(escrito)) || (if (!pedeComida(nomeSimples(escrito), loja)) pedeCuidado(nomeSimples(escrito)) || (ALGUEM_TEM.containsMatchIn(nomeSimples(escrito)) && !todasConhecidas(escrito)) else
        escrito.split(PONTUACAO).any { ehFrase(it) && it.trim().split(' ').size >= 3 && !todasConhecidas(it) })

    /** O pedido escrito traz mais do que comida e "sem cebola", que ele já lê de novo no resumo. */
    fun pedidoComRecado(escrito: String): Boolean = contaRestricao(nomeSimples(escrito)) || !todasConhecidas(TIRA_ESCRITO.replace(escrito, " "))

    /** Sem restrição nem saúde. Com item no carrinho, "mais uma coca" já tem o caminho certo para ler: o de mudar o pedido. */
    private fun soPedeComida(p: Pedido, escrito: String): Boolean = nomeSimples(escrito).let {
        !pedeCuidado(it) && (p.montagem.carrinho.isEmpty() || !trocaItem(it, p)) && (soComida(escrito) || (p.montagem.carrinho.isEmpty() && OUTRA_IGUAL.containsMatchIn(it)))
    }

    /** "Sem cebola, troco pra 100": o recado vai ao papel, e o troco responde a pergunta. Se não cobre a conta, ele lê o aviso de sempre. */
    private fun trocoComRecado(p: Pedido, escrito: String): Andamento.Falar? {
        if (divideAConta(p, escrito)) return null
        val (valor, resto) = separaTroco(escrito) ?: return null
        val total = totalDe(p) ?: return null
        if (resto.isEmpty() || !(pedeCuidado(nomeSimples(resto)) || guardavel(p, resto))) return null
        val vai = TextosDaCasa.vaiComoRecado(paraOPapel(resto))
        val q = p.comMaisUm(p.somado(paraOPapel(resto)) ?: return null)
        val ruim = if (valor == null) null else if (valor < total) telas.trocoNaoCobre(valor, total) else if (trocoAlto(valor, total)) telas.trocoAlto(valor, total) else null
        if (ruim != null) return naoEntendi(q, "$vai\n$ruim") as? Andamento.Falar
        val troca = valor != null && valor != total
        return (seguir(q.copy(comTroco = troca, trocoCents = valor.takeIf { troca })) as? Andamento.Falar)?.let { it.copy(fala = it.fala.copy(avisos = it.fala.avisos + vai)) }
    }

    private fun guardando(p: Pedido, escrito: String): Pair<Pedido, String>? {
        if (!guardavel(p, escrito)) return null
        val recado = p.somado(paraOPapel(escrito)) ?: return p to TextosDaCasa.RECADO_CHEIO
        // "Muda pra G, sem leite": o recado vai, e o tamanho ainda depende dele.
        val troca = if (p.montagem.carrinho.isNotEmpty() && trocaItem(nomeSimples(escrito), p)) "\n" + ondeMudar(p, nomeSimples(escrito))
            else if (pedeComida(nomeSimples(escrito), loja)) "\n" + TextosDaCasa.FALTA_PEDIR else ""
        return p.comMaisUm(recado) to TextosDaCasa.vaiComoRecado(paraOPapel(escrito)) + troca
    }

    /** O que veio de "Repetir" continua avisado no resumo: aqui ele só leu a frase de agora. */
    private fun Pedido.comMaisUm(recado: String) =
        if (observacao.isNotEmpty() && observacao == observacaoTrazida) copy(observacao = recado, observacaoTrazida = recado) else comRecado(recado)

    /**
     * Trocar item e cancelar não viram recado: o papel diria "tira a coca", e a conta cobraria a coca. Só quando a frase inteira é isso: com qualquer
     * outra coisa junto ("troca o suco por água, minha tia é hipertensa") ela vai ao papel, e ele lê também por onde trocar.
     */
    private fun ensinaOCaminho(p: Pedido, escrito: String): String? {
        val dito = nomeSimples(escrito)
        if (pedeCuidado(dito)) return null
        if (trocaItem(dito, p)) return if (soTroca(dito)) ensinaATrocar(p, escrito) else null
        // "Deixa quieto" logo depois da rua não é recado para a cozinha.
        if ((p.parte == Parte.ENDERECO || p.parte == Parte.CONFERE_ENDERECO) && LARGOU_O_PEDIDO.matches(dito)) return TextosDaCasa.PARA_CANCELAR
        return TextosDaCasa.PARA_CANCELAR.takeIf { QUER_PARAR.containsMatchIn(dito) && !citaAlimento(dito) }
    }

    private fun ensinaATrocar(p: Pedido, escrito: String): String? = nomeSimples(escrito).let { if (trocaItem(it, p)) "${ondeMudar(p, it)} ${TextosDaCasa.SE_FOR_ALERGIA}" else null }

    /** Nada na frase além da troca, do que se troca e de gentileza. */
    private fun soTroca(dito: String): Boolean = doCardapio().let { nomes -> palavras(dito).all { it in SO_ESCOLHA || it in DA_TROCA || it in nomes || it.all(Char::isDigit) || citaComida(it, loja) || citaAlimento(it) } }
    private fun doCardapio(): Set<String> =
        loja.casa.cardapio.let { c -> (c.itens.map { it.nome } + c.categorias.map { it.nome } + c.lista.map { it.nome } + SEMPRE_ITEM).flatMap { palavras(nomeSimples(it)) } }.toSet() - NEGA

    private fun trocaItem(dito: String, p: Pedido): Boolean {
        if (mudaOPedido(dito, loja.casa.cardapio, p.montagem.carrinho)) return true
        // "Coloca o arroz separado", "manda 2 garfos": o jeito de preparar e o talher são da cozinha. "Troca o bife bem passado por frango" é troca.
        val preparo = DO_PREPARO.containsMatchIn(dito)
        fun qual(resto: String) = citaPrato(resto, loja) || TAMANHO_OU_ORDEM.containsMatchIn(resto)
        fun sabor(resto: String) = qual(resto) || citaComida(resto, loja)
        val poe = !preparo && PEDE_MAIS_UM.findAll(dito).any { m -> dito.substring(m.range.last + 1).split(' ').take(3).joinToString(" ").let { sabor(it) && !MEDIDA_DE_COZINHA.containsMatchIn(it) } }
        val tira = TIRA_UM.findAll(dito).any { m -> qual(dito.substring(m.range.last + 1).split(' ').take(3).joinToString(" ")) }
        // Mudar ou acrescentar, com o tamanho, a quantidade ou o item: "muda pra G", "na verdade são três", "aumenta pra 3". "Aumenta o molho" é da cozinha.
        val mudaQuanto = !preparo && MUDA_O_TANTO.findAll(dito).any { m ->
            val depois = dito.substring(m.range.last + 1).split(' ').take(4).joinToString(" ")
            !MEDIDA_DE_COZINHA.containsMatchIn(depois) && (qual(depois) || ((qual(dito) || TAMANHO_DITO.containsMatchIn(dito) || UMAS_QUANTAS.containsMatchIn(dito)) && !MEDIDA_DE_COZINHA.containsMatchIn(dito)))
        }
        return poe || tira || OUTRA_IGUAL.containsMatchIn(dito) || mudaQuanto || (TROCA_UM.containsMatchIn(dito) && (sabor(dito) || citaAlimento(dito) || UMAS_QUANTAS.containsMatchIn(dito)))
    }

    /** No resumo e no carrinho há um número para isso. Nas outras perguntas, o resumo é o lugar. */
    private fun ondeMudar(p: Pedido, dito: String): String {
        val n = when {
            p.parte == Parte.RESUMO -> p.mostrados.indexOf("itens") + 1
            p.parte == Parte.MONTANDO && p.montagem.tela == Tela.CARRINHO -> p.montagem.mostrados.indexOf(if (TIRA_UM.containsMatchIn(dito) || TROCA_UM.containsMatchIn(dito)) TIRAR else PEDIR) + 1
            else -> 0
        }
        return if (n > 0) TelasDoFechamento.paraMudarOPedido(n) else TelasDoFechamento.MUDE_NO_RESUMO
    }

    /** Frase com conteúdo, e nada do que tem outro caminho: pergunta pura, dinheiro, outro dia, escolha mal digitada, nome de item. */
    private fun guardavel(p: Pedido, escrito: String): Boolean {
        val dito = nomeSimples(escrito); val dinheiro = falaSoDeDinheiro(escrito, dito)
        if (dinheiro && !temParaOPapel(escrito, loja)) return false
        val cuidado = pedeCuidado(dito)
        val saudeNum = p.parte == Parte.CONFERE_ENDERECO && falaDeSaudeComNumero(escrito)
        val restricaoNoEndereco = ((p.parte == Parte.ENDERECO && perguntaDeRestricaoNoEndereco(escrito)) ||
            (p.parte == Parte.CONFERE_ENDERECO && PEDE_SEM_OU_TIRAR.containsMatchIn(dito))) && !trocaItem(dito, p)
        if ((!ehFrase(escrito) && !saudeNum) || !(pareceRecado(escrito) || saudeNum || restricaoNoEndereco || afirmaEPergunta(escrito) || ((cuidado || dinheiro) && !perguntaSemResposta(escrito) && !COMECA_PERGUNTANDO.containsMatchIn(dito)))) return false
        // Papel sujo é melhor que restrição perdida.
        if (!cuidado && !restricaoNoEndereco && (pedeParaOutroDia(escrito) || achaQueFechou(dito) || SO_O_SABOR.matches(dito))) return false
        if (!cuidado && !restricaoNoEndereco && soComida(escrito)) return false
        if (!cuidado && p.parte == Parte.MONTANDO && soItemForaDaLista(p, escrito)) return false
        val doCardapio = doCardapio()
        if (palavras(dito).all { it in SO_ESCOLHA || it in doCardapio || it.all(Char::isDigit) }) return false
        return when (p.parte) {
            // "Santa Mônica" é o bairro que ele não achou na lista, e "tá errado o número" é da conferência.
            Parte.BAIRRO -> cuidado || pedeComida(dito, loja) || contaDeAlguem(escrito) || (dito.split(' ').size >= 4 && !daUmLugar(escrito) && !DIZ_ONDE.containsMatchIn(dito))
            Parte.CONFERE_ENDERECO -> cuidado || restricaoNoEndereco || pedeComida(dito, loja) || contaDeAlguem(escrito) || recadoDeEntregaOuMesa(escrito) || (!daUmLugar(escrito) && !DIZ_ONDE.containsMatchIn(dito))
            Parte.RECEBER -> cuidado || contaDeAlguem(escrito) || !DIZ_ONDE.containsMatchIn(dito)
            // "Vou dar uma de 100" responde a pergunta do troco, mesmo que o robô não tenha lido o valor.
            Parte.TROCO -> cuidado || pedeComida(dito, loja) || (dito.none(Char::isDigit) && !VALOR_POR_EXTENSO.containsMatchIn(dito))
            else -> true
        }
    }

    /** Na montagem, frase feita só de comida, bebida, embalagem, tamanho e escolha não vira recado no papel. Na dúvida, vai. */
    private fun soItemForaDaLista(p: Pedido, escrito: String): Boolean {
        val dito = nomeSimples(escrito)
        if (!ehFrase(escrito) || perguntaSemResposta(escrito) || pedeCuidado(dito) || contaDeAlguem(escrito) || ALGUEM_TEM.containsMatchIn(dito)) return false
        if (DO_PREPARO.containsMatchIn(dito) || PREPARO_OU_ENTREGA.containsMatchIn(dito) || DEIXA_EM.containsMatchIn(dito) || falaSoDeDinheiro(escrito, dito)) return false
        if (p.montagem.carrinho.isNotEmpty() && trocaItem(dito, p)) return false
        val tokens = AGUA_COM_GAS.replace(X_LANCHE.replace(BEBIDA_ZERO.replace(comoSeDiz(escrito), "coca"), "lanche"), "agua").split(NAO_E_PALAVRA).filter(String::isNotEmpty)
        val doCardapio = doCardapio()
        val ehComida = { t: String -> t != "sal" && (t in doCardapio || t.removeSuffix("s") in doCardapio || t in COMIDA_OU_SABOR || t.removeSuffix("s") in COMIDA_OU_SABOR || citaComida(t, loja)) }
        return tokens.any(ehComida) && tokens.all { ehComida(it) || it in SO_ESCOLHA_FORA || it.removeSuffix("s") in SO_ESCOLHA_FORA || MEDIDA_ITEM.matches(it) }
    }

    /** "Vou buscar, 2 marmitas": o primeiro trecho é a retirada e o resto é só quantidade e item. */
    private fun retiradaComItem(escrito: String): Boolean = nomeSimples(escrito).let { dito ->
        FIM_DE_TRECHO.findAll(dito).any { loja.falaDeRetirar(dito.substring(0, it.range.first)) && soQuantidadeEItem(dito.substring(it.range.last + 1), loja.casa.cardapio) }
    }

    fun falaDeRetirada(escrito: String): Boolean = querRetirar(escrito) || retiradaComItem(escrito)

    /** Troca para retirada, mas nada entra no carrinho sozinho: diz por onde mudar o pedido. Casa sem retirada só explica. */
    private fun retirarSemMudarOsItens(p: Pedido): Andamento {
        if (Recebimento.RETIRADA !in jeitos) return retirar(p)
        val a = if (p.recebimento == Recebimento.RETIRADA) mostrar(p) else retirar(p)
        if (a !is Andamento.Falar) return a
        val como = if (a.pedido.parte == Parte.RESUMO) TelasDoFechamento.paraMudarOPedido(a.pedido.mostrados.indexOf("itens") + 1) else TelasDoFechamento.MUDE_NO_RESUMO
        return a.copy(fala = a.fala.copy(avisos = listOf("${TelasDoFechamento.ITENS_IGUAIS} $como") + a.fala.avisos))
    }

    fun copiaDaTela(p: Pedido, escrito: String): Int? {
        // Idade e "10 vezes mesmo?" vêm sempre como refeitas, para ninguém responder sem ler. Quem copiou a linha leu.
        val (tokens, fala) = telaDeAgora(p, valeRefeita = true) ?: return null
        // "2 bebidas" com Bebidas no 2: na montagem, toda linha com nome do cardápio (item, opção, categoria, cardápio, etapa) pode ser quantidade.
        val escritas by lazy(LazyThreadSafetyMode.NONE) { linhasEscritas(fala) }
        return numeroDaCopia(escrito, fala.opcoes.map { it.texto }) { i -> if (p.parte == Parte.MONTANDO && ':' in tokens[i]) escritas[i + 1].orEmpty() else null }
    }

    /** O que ele tem na frente. `null`: a casa mudou, e a lista de agora não é a que ele leu. */
    private fun telaDeAgora(p: Pedido, valeRefeita: Boolean = false): Pair<List<String>, Fala>? {
        // Mudar o preço do bife não atrapalha quem escreveu "frango". Se mudou o que ele escolheu, quem avisa é a resposta pelo número.
        val agora = reexibir(p.copy(montagem = p.montagem.copy(lidos = emptyList()))) as? Andamento.Falar ?: return null
        val mesmaLista = agora.pedido.parte == p.parte && agora.pedido.mostrados == p.mostrados && agora.pedido.montagem.mostrados == p.montagem.mostrados
        return if ((agora.refeita && !valeRefeita) || !mesmaLista) null else (if (p.parte == Parte.MONTANDO) p.montagem.mostrados else p.mostrados) to agora.fala
    }

    /**
     * Quem escreve "calabresa", "pix" ou "pronto" escolheu o que está na lista que acabou de ler. Vale o nome inteiro, ou o começo dele, e só
     * quando uma opção só combina: na dúvida, a mensagem segue como veio e o robô pede o número. Idade, endereço e resumo ficam de fora.
     * Bairro só pelo nome inteiro ("São José" não é "São José Operário", e a taxa muda), e lista com mais de uma página também: o outro pode
     * estar na página que ele não viu.
     */
    fun peloNome(p: Pedido, baloes: List<String>): List<String> {
        val balao = baloes.singleOrNull() ?: return baloes
        if (confirmandoOAchado(p.montagem) && p.parte == Parte.MONTANDO && p.montagem.achados.size == 1 && isClearYes(balao) && telaDeAgora(p) != null) return listOf("1")
        if (balao.none(Char::isLetter) || riscado(balao) || p.parte in SO_NUMERO || (p.parte == Parte.MONTANDO && p.montagem.tela == Tela.IDADE)) return baloes
        val tela = telaDeAgora(p) ?: return baloes
        doNome(p, balao, tela)?.let { return listOf(it) }
        if (p.parte != Parte.MONTANDO || p.montagem.limite.max <= 1 || terminaEmPergunta(balao)) return baloes
        val partes = balao.trim().split(SEPARA_NOMES).map(String::trim)
        if (partes.size < 2 || partes.any { it.isEmpty() || temNegacaoNoPedaco(it, p.montagem.tela == Tela.INGREDIENTES) }) return baloes
        val numeros = partes.map { doNome(p, it, tela)?.toIntOrNull() ?: return baloes }
        if (numeros.distinct().size != numeros.size || numeros.any { p.montagem.mostrados.getOrNull(it - 1)?.contains(':') != true }) return baloes
        return listOf(numeros.joinToString(" "))
    }

    /**
     * "Portuguesa" onde só há a especial e a paulista: mostra as duas com o preço e o número, e nada é marcado. Se são mais nomes
     * do que cabem, diz quantos cabem. `null`: algum pedaço não é nome desta pergunta, e a mensagem segue como veio. Só o que [peloNome] não escolheu chega aqui.
     */
    private fun nomeDeMaisDeUma(p: Pedido, ditos: List<String>): String? {
        val m = p.montagem
        val balao = ditos.singleOrNull()?.trim() ?: return null
        if (m.tela != Tela.ETAPA || balao.none(Char::isLetter) || riscado(balao) || terminaEmPergunta(balao) || MAIS in m.mostrados || ANTES in m.mostrados) return null
        val tela = telaDeAgora(p) ?: return null
        val nomes = nomesDaLista(tela.second)
        fun opcao(i: Int) = tela.first.getOrNull(i)?.startsWith("opcao:") == true
        /** O nome dito e as opções que começam por ele. */
        fun parecidas(pedaco: String): Pair<String, List<Int>>? {
            val semVerbo = nomeSimples(pedaco).replace(QUERO, "")
            return listOf(nomeSimples(pedaco), semVerbo, semVerbo.replace(ARTIGO, "")).map(::comoSeDiz).distinct().filter { it.length >= 3 }
                .firstNotNullOfOrNull { dito -> nomes.indices.filter { opcao(it) && (nomes[it] == dito || nomes[it].startsWith("$dito ")) }.takeIf { it.size > 1 }?.let { dito to it } }
        }
        val partes = if (parecidas(balao) != null) listOf(balao) else balao.split(SEPARA_NOMES).map(String::trim)
        val certas = mutableListOf<Int>(); val duvidas = mutableListOf<Pair<String, List<Int>>>()
        for (parte in partes) {
            if (parte.isEmpty() || temNegacaoNoPedaco(parte, naRetirada = false)) return null
            val certa = doNome(p, parte, tela)?.toIntOrNull()?.minus(1)
            if (certa != null) { if (!opcao(certa)) return null; certas += certa } else duvidas += parecidas(parte) ?: return null
        }
        if (certas.distinct().size != certas.size || duvidas.distinct().size != duvidas.size) return null
        // Mais nomes do que cabem ("calabresa e portuguesa" na broto): eles estão na lista, e o que falta dizer é quantos dá para escolher.
        val novas = certas.count { tela.first[it].substringAfter(':') !in m.marcados } + duvidas.size
        if (partes.size > 1 && novas + m.marcados.size > m.limite.max) return Avisos.motivo(MotivoRuim.PASSOU, m.limite, "")
        if (duvidas.isEmpty()) return null
        fun linha(i: Int) = "${Estilo.comPreco(tela.second.opcoes[i].texto.lineSequence().first().removeSuffix(" ✓"))}: número ${i + 1}"
        return Avisos.maisDeUma(duvidas.map { (dito, quais) -> dito to quais.map(::linha) }, certas.map(::linha))
    }

    /**
     * O nome que a casa cadastrou vale inteiro: "calabresa" não é a "Calabresa, cebola e azeitona". Só onde o robô acrescenta algo depois
     * do nome ("G, até 2 misturas", bairro e taxa, "Dinheiro, sem troco") ele acaba na vírgula.
     */
    private fun nomesDaLista(fala: Fala): List<String> = fala.opcoes.map { comoSeDiz(it.nome ?: it.texto.substringBefore(", ").removeSuffix(SO_SOZINHO).removeSuffix(" ✓")) }

    private fun doNome(p: Pedido, balao: String, telaAtual: Pair<List<String>, Fala>? = null): String? {
        val escrito = nomeSimples(balao)
        if (escrito.none { it.isLetter() } || riscado(balao) || p.parte in SO_NUMERO || (p.parte == Parte.MONTANDO && p.montagem.tela == Tela.IDADE)) return null
        val (_, fala) = telaAtual ?: telaDeAgora(p) ?: return null
        val nomes = nomesDaLista(fala)
        val temOutraPagina = (if (p.parte == Parte.MONTANDO) p.montagem.mostrados else p.mostrados).any { it == MAIS || it == ANTES }
        if (p.parte == Parte.MONTANDO && confirmandoOAchado(p.montagem)) return when (escrito) {
            "nao" -> p.montagem.mostrados.indexOf(VOLTAR).takeIf { it >= 0 }?.let { "${it + 1}" }
            else -> nomes.indices.filter { nomes[it] == comoSeDiz(escrito) }.singleOrNull()?.let { "${it + 1}" }
        }
        // "Abertas" sozinho, na lista de categorias, é "Esfirras abertas". Com "?" é pergunta de horário.
        if (p.parte == Parte.MONTANDO && escrito in ABERTA_OU_FECHADA && '?' !in balao) {
            val fim = " " + escrito.removeSuffix("s")
            p.montagem.mostrados.indices.filter { p.montagem.mostrados[it].startsWith("categoria:") && nomes[it].removeSuffix("s").endsWith(fim) }
                .singleOrNull()?.let { return "${it + 1}" }
        }
        // Só o preço sai: "Dinheiro, sem troco" e "Cebola, na calabresa" perdem o sentido cortados na vírgula.
        val cheios = fala.opcoes.map { o -> comoSeDiz(o.texto.lineSequence().first().substringBefore(", R$").substringBefore(", + R$").removeSuffix(" ✓")) }
        cheios.indices.filter { cheios[it] == comoSeDiz(escrito) }.singleOrNull()?.let { return "${it + 1}" }
        if (p.parte == Parte.MONTANDO || !terminaEmPergunta(balao)) jeitoDeDizer(p.parte, escrito)?.let { comeco -> cheios.indices.filter { cheios[it].startsWith(comeco) }.singleOrNull()?.let { return "${it + 1}" } }
        if (p.parte == Parte.MONTANDO) simOuNaoNaMontagem(p.montagem.mostrados, fala.titulo.orEmpty(), escrito)?.let { return it }
        // "Quero calabresa", "me vê a grande": o que vale é o nome. Primeiro como veio, porque "A moda da casa" também começa com "a".
        // Na lista do que tirar, "quero cebola" é o contrário de escolher a cebola; "sem cebola" e "tira a cebola" escolhem.
        val semVerbo = when {
            p.parte == Parte.MONTANDO && p.montagem.tela == Tela.INGREDIENTES -> escrito.replace(TIRAR_PREFIXO, "")
            p.parte == Parte.MONTANDO && p.montagem.acao != null -> escrito
            else -> escrito.replace(QUERO, "")
        }
        val ditos = listOf(escrito, semVerbo, semVerbo.replace(ARTIGO, "")).map(::comoSeDiz).distinct()
        if (p.parte == Parte.MONTANDO && p.montagem.tela == Tela.INGREDIENTES) {
            for (nome in ditos) cheios.indices.filter { cheios[it] == nome }.singleOrNull()?.let { return "${it + 1}" }
        }
        for (nome in ditos) {
            val soInteiro = nome.length < 3 || p.parte == Parte.BAIRRO || temOutraPagina
            val achados = nomes.indices.filter { nomes[it] == nome }.ifEmpty { if (soInteiro) emptyList() else nomes.indices.filter { nomes[it].startsWith("$nome ") } }
            if (achados.isNotEmpty()) return achados.singleOrNull()?.let { "${it + 1}" }
        }
        // Escrito junto, "xtudo" ou "500ml": quatro letras ou dígito com letra, e uma única opção igual.
        for (junto in ditos.map { it.replace(" ", "") }.filter { d -> d.count { it.isLetter() } >= 4 || (d.any(Char::isDigit) && d.any(Char::isLetter)) }) {
            nomes.indices.filter { nomes[it].replace(" ", "") == junto }.singleOrNull()?.let { return "${it + 1}" }
        }
        // Tamanho cadastrado só pela letra (P, M, G): "pequena", "média", "grande" (e masculino) casam quando a opção é exatamente a letra.
        if (p.parte == Parte.MONTANDO) {
            for (nome in ditos) TAMANHO_LETRA[nome]?.let { letra -> nomes.indices.filter { nomes[it] == letra }.singleOrNull()?.let { return "${it + 1}" } }
        }
        return null
    }

    /** "Quer borda?" pede um "não", e "Está certo assim?", um "sim". Só onde a lista tem uma saída com esse sentido. */
    private fun simOuNaoNaMontagem(mostrados: List<String>, titulo: String, escrito: String): String? {
        val certoAssim = titulo.startsWith("Está certo assim")
        val saida = when {
            escrito in SIM -> PRONTO.takeIf { certoAssim }
            escrito !in NAO || certoAssim -> null
            NENHUM in mostrados -> NENHUM
            PRONTO in mostrados -> PRONTO
            // "Como você quer?" não se responde com "não"; "Quer mudar mais alguma coisa?", sim.
            else -> ASSIM.takeIf { titulo.startsWith("Ficou ") }
        }
        return saida?.let(mostrados::indexOf)?.takeIf { it >= 0 }?.let { "${it + 1}" }
    }

    /** O nome inteiro do bairro vale mesmo se ele está em outra página da lista. */
    private fun bairroPeloNome(escrito: String): Bairro? = nomeSimples(escrito).let { dito ->
        loja.bairros.filter { nomeSimples(it.nome) == dito }.ifEmpty { loja.bairros.filter { nomeSimples(it.nome) == dito.replace(NO_BAIRRO, "") } }
            .ifEmpty { listOfNotNull(bairroNoComeco(escrito)) }.singleOrNull()
    }

    /**
     * "Moro no Centro", "Centro, rua das Flores 120": o começo da frase é o nome inteiro de um bairro. O resto não vira endereço, que é a
     * próxima pergunta. Outro bairro na frase, ou de nome parecido ("Centro Norte"), pergunta e "vou buscar" não escolhem: a taxa seria outra.
     */
    private fun bairroNoComeco(escrito: String): Bairro? {
        val dito = nomeSimples(escrito)
        val partes = dito.split(',').map(String::trim)
        val resto = partes.drop(1)
        if ('?' in escrito || partes.any(::ehPergunta) || resto.any { DESDIZ.matches(it) || CORRIGE.containsMatchIn(it) || OUTRO_ASSUNTO.containsMatchIn(it) }) return null
        val achado = bairroDoComeco(escrito) ?: return null
        val nome = nomeSimples(achado.nome); val semEle = dito.replaceFirst(nome, " ")
        return achado.takeIf { loja.bairros.none { b -> b != achado && nomeSimples(b.nome).let { citado(semEle, it) || citado(it, nome) } } }
    }

    /** O bairro dito antes da primeira vírgula, mesmo que o resto da frase não deixe escolher: dele não se diz "não achei". */
    private fun bairroDoComeco(escrito: String): Bairro? {
        val comeco = nomeSimples(escrito).substringBefore(',').trim().replace(CORTESIA_NO_FIM, "").replace(MORO, "")
        return loja.bairros.filter { b -> nomeSimples(b.nome).let { it == comeco || it == comeco.replace(NO_BAIRRO, "") } }.singleOrNull()
    }

    /** "Está certo?" pede um "sim" escrito. Só a palavra sozinha: "sim, mas é casa 2" não confirma nada. No resumo, "não" não diz o que mudar.
     *  Com o robô pedindo para corrigir o endereço, "ok" e "blz" podem ser "tá, vou corrigir": não confirmam. */
    private fun simOuNao(escrito: String, p: Pedido): String = escrito.lowercase().trimEnd('.', '!').let { when {
        it in SIM || (isClearYes(escrito) && (p.parte == Parte.RESUMO || (p.parte == Parte.CONFERE_ENDERECO && telas.duvidaDoEndereco(p).isEmpty()))) || (p.parte == Parte.CONFERE_ENDERECO && it.replace('á', 'a') in CONFIRMA_ENDERECO && (it !in SO_CONCORDA || telas.duvidaDoEndereco(p).isEmpty())) -> "1"
        it == "não" || it == "nao" -> if (p.parte == Parte.CONFERE_ENDERECO) "2" else escrito
        else -> escrito
    } }

    private fun escolher(p: Pedido, token: String): Andamento {
        val id = token.substringAfter(':')
        val h = habitual
        return when (token.substringBefore(':')) {
            MAIS -> mostrar(p.copy(pagina = p.pagina + 1), refeita = true)
            ANTES -> mostrar(p.copy(pagina = p.pagina - 1), refeita = true)
            VOLTAR -> voltar(p)
            "igual" -> {
                val r = p.copy(igualRespondido = true)
                if (h == null || !habitualVale()) return seguir(r, refeita = true)
                // O endereço da última vez apareceu inteiro na pergunta que ele acabou de responder.
                val comEntrega = r.copy(recebimento = h.recebimento, bairroId = h.bairroId, endereco = h.endereco, enderecoConferido = true)
                val comPagamento = r.copy(pagamento = h.pagamento, comTroco = h.comTroco, trocoCents = null)
                seguir(when (id) {
                    "entrega" -> comPagamento
                    "pagamento" -> comEntrega
                    else -> comEntrega.copy(pagamento = h.pagamento, comTroco = h.comTroco, trocoCents = null)
                })
            }
            "receber" -> when (val r = Recebimento.valueOf(id)) {
                // O endereço já escrito neste pedido continua valendo; quem quer outro passa por "Mudar entrega", que apaga.
                Recebimento.ENTREGA -> seguir(p.copy(recebimento = r))
                Recebimento.RETIRADA -> seguir(p.semEndereco().copy(recebimento = r))
            }
            // Quem escreveu a rua para um bairro da lista não disse o nome do bairro: em "Outro bairro", a pergunta volta e pede.
            "bairro" -> seguir(p.copy(bairroId = id, endereco = p.endereco.takeIf { id != OUTRO_BAIRRO }, enderecoConferido = false))
            "endereco" -> when (id) {
                "certo" -> seguir(p.copy(enderecoConferido = true))
                "bairro" -> seguir(p.semPinoVelho().copy(bairroId = null), refeita = true)
                else -> seguir(p.semPinoVelho().copy(endereco = null), refeita = true)
            }
            "pagar" -> seguir(p.copy(pagamento = Pagamento.valueOf(id.substringBefore('+')), comTroco = id.endsWith("+troco"), trocoCents = null))
            "mudar" -> when (id) {
                "entrega" -> seguir(p.semEndereco().copy(recebimento = null, igualRespondido = true))
                else -> seguir(p.copy(pagamento = null, comTroco = false, trocoCents = null, igualRespondido = true))
            }.let { if (p.parte == Parte.RESUMO) it.lida() else it }
            "confirmar" -> confirmar(p)
            "observacao" -> mostrar(p.copy(parte = Parte.OBSERVACAO)).lida()
            "itens" -> daMontagem(p, comecar(p.montagem, loja.casa)).lida()
            else -> mostrar(p.copy(parte = Parte.MUDAR)).lida()
        }
    }

    /** Desfaz uma pergunta do fechamento, mantendo o carrinho e a observação intactos. */
    private fun voltar(p: Pedido): Andamento = when (p.parte) {
        Parte.IGUAL, Parte.RECEBER -> carrinho(p, emptyList())
        Parte.BAIRRO -> if (jeitos.size > 1) seguir(p.copy(recebimento = null, igualRespondido = true), refeita = true) else carrinho(p.copy(recebimento = null), emptyList())
        // Mesmo caminho de "Corrigir o endereço": limpa só a rua para digitar de novo, com `refeita = true`.
        Parte.CONFERE_ENDERECO -> seguir(p.semPinoVelho().copy(endereco = null), refeita = true)
        Parte.PAGAMENTO -> voltarAntesDoPagamento(p)
        // Com mais de um pagamento (ou dinheiro com troco), volta a "Como vai pagar?"; senão, à pergunta anterior que existir.
        Parte.RESUMO -> if (telas.soUmPagamento) voltarAntesDoPagamento(p) else seguir(p.copy(pagamento = null, comTroco = false, trocoCents = null, igualRespondido = true), refeita = true)
        Parte.MUDAR -> seguir(p, refeita = true)
        else -> reexibir(p)
    }

    /**
     * Já viu o resumo e voltou para trocar a rua ou o bairro: a localização era do endereço de antes, e com ela o entregador iria ao
     * lugar errado. O endereço sai junto ("120" sem o pino não diz a rua), e a pergunta volta inteira. Quem ainda não viu o resumo está
     * só acertando a digitação, e os dois ficam. O resumo de antes não vale mais: a localização mandada daqui para a frente é do endereço
     * novo, e a taxa do outro bairro ele leu na lista.
     */
    private fun Pedido.semPinoVelho() = if (visto == null) this else copy(endereco = endereco.takeIf { !temLocalizacao }, temLocalizacao = false, visto = null)

    /**
     * O endereço deixou de valer: sai tudo o que era dele. A localização mandada antes de escrever qualquer endereço fica, porque não era
     * de nenhum; a outra levaria o entregador ao lugar de antes.
     */
    private fun Pedido.semEndereco() = copy(bairroId = null, endereco = null, temLocalizacao = temLocalizacao && endereco == null, visto = null)

    /** A pergunta anterior ao pagamento: conferir o endereço (entrega), entregar/retirar, ou o carrinho. */
    private fun voltarAntesDoPagamento(p: Pedido): Andamento = when {
        p.recebimento == Recebimento.ENTREGA && p.endereco != null -> seguir(p.copy(enderecoConferido = false), refeita = true)
        jeitos.size > 1 -> seguir(p.semEndereco().copy(recebimento = null, igualRespondido = true), refeita = true)
        else -> carrinho(p.copy(recebimento = null), emptyList())
    }

    /** Veio do resumo: um número mandado em seguida, sem ler, não pode escolher nada na tela nova. */
    private fun Andamento.lida(): Andamento = if (this is Andamento.Falar) copy(refeita = true) else this

    private fun endereco(p: Pedido, escrito: String): Andamento {
        val curto = !p.temLocalizacao && (escrito.length < 5 || escrito.none { it.isLetter() })
        return when {
            perguntaNoEndereco(escrito) -> naoEntendi(p, TextosDaCasa.NAO_SEI_ENDERECO)
            naoEOLugar(p, escrito) != null -> naoEntendi(p, naoEOLugar(p, escrito))
            escrito.none { it.isLetterOrDigit() } || curto -> naoEntendi(p, TelasDoFechamento.ENDERECO_CURTO)
            escrito.length > MAX_TEXTO -> naoEntendi(p, TelasDoFechamento.TEXTO_LONGO)
            else -> seguir(p.copy(endereco = escrito, enderecoConferido = false))
        }
    }

    /**
     * "Na verdade são 2" e "não quero mais" na hora da rua: o entregador leria isso como endereço. Devolve o que ele lê no lugar. Só quando a
     * frase inteira é isso: qualquer palavra de lugar, ou desconhecida ("quero que deixe no Zé"), continua sendo o endereço dele.
     */
    private fun naoEOLugar(p: Pedido, escrito: String): String? {
        val dito = nomeSimples(escrito)
        if (LARGOU_O_PEDIDO.matches(dito)) return TextosDaCasa.PARA_CANCELAR
        val muda = "${TelasDoFechamento.MUDE_NO_RESUMO} ${TextosDaCasa.SE_FOR_ALERGIA}"
        // Antes do lugar: "são 2" tem a forma de "Tiradentes 2".
        if (SO_QUANTAS.matches(dito)) return muda
        // "São 2 marmitas": a quantidade, e depois só o prato da casa.
        val prato = SO_QUANTAS.matchAt(dito, 0)?.let { dito.substring(it.range.last + 1).trim() }.orEmpty()
        if (prato.none(Char::isDigit) && citaPrato(prato, loja) && soTroca(prato) && !pedeCuidado(dito)) return muda
        if (temIndicioDeEndereco(dito) || COMPLEMENTO_DE_ENDERECO.containsMatchIn(dito) || CORRIGE_O_LUGAR.containsMatchIn(dito) || pedeCuidado(dito)) return null
        // "Errei, é no 45", "muda pra 45 g" e "é a última" são a casa dele: sem comida nem tamanho na frase, vale o endereço.
        val comida = citaPrato(dito, loja) || citaComida(dito, loja) || citaAlimento(dito) || SO_TAMANHO.containsMatchIn(dito) || (dito.none(Char::isDigit) && TAMANHO_DITO.containsMatchIn(dito))
        return muda.takeIf { comida && soTroca(dito) && trocaItem(dito, p) }
    }

    private fun troco(p: Pedido, escrito: String): Andamento {
        val total = totalDe(p) ?: return seguir(p, refeita = true)
        if (nomeSimples(escrito) in VOLTA_A_LISTA) return seguir(p.copy(pagamento = null, comTroco = false, trocoCents = null, igualRespondido = true), refeita = true)
        if (escrito.lowercase().replace('ã', 'a').trimEnd('.', '!') in SEM_TROCO) return seguir(p.copy(comTroco = false, trocoCents = null))
        // "Uma nota grande" fala do troco, e basta o exemplo do número. Outra frase leva também a linha da alergia.
        val valor = lerDinheiro(escrito) ?: return naoEntendi(p, if (FALA_DE_NOTA.containsMatchIn(nomeSimples(escrito))) TelasDoFechamento.TROCO_RUIM else TelasDoFechamento.TROCO_RUIM.comAlergia(escrito))
        return when {
            valor < total -> naoEntendi(p, telas.trocoNaoCobre(valor, total))
            trocoAlto(valor, total) -> naoEntendi(p, telas.trocoAlto(valor, total))
            valor == total -> seguir(p.copy(comTroco = false, trocoCents = null))
            else -> seguir(p.copy(trocoCents = valor))
        }
    }

    private fun observacao(p: Pedido, escrito: String): Andamento = when {
        escrito.length > if (p.observacao.isEmpty()) limiteDoRecado(escrito) else MAX_SAUDE -> naoCoube(p, escrito)
        escrito == "1" && p.observacao.isNotEmpty() -> seguir(p.comRecado(""))
        nomeSimples(escrito) in SEM_RECADO -> seguir(p)
        // Só a frase que é só isso: "vou buscar meu filho, deixa na portaria" continua sendo recado.
        p.recebimento == Recebimento.ENTREGA && querRetirar(escrito) -> retirar(p)
        QUER_DESISTIR.matches(nomeSimples(escrito)) -> voltaAoResumo(p) { TelasDoFechamento.PARA_DESISTIR }
        VOU_PAGAR_COM.matches(nomeSimples(escrito)) -> pagarDeOutroJeito(p, nomeSimples(escrito))
        // "Muda o endereço, a de ontem veio fria": sem dizer que não anotou, a queixa sumia calada.
        // "Muda o pagamento: metade no pix e metade em dinheiro" não se resolve na tela dele, que só tem uma forma por vez.
        MUDA_ENDERECO_OU_PAGAMENTO.find(nomeSimples(escrito)).let { it != null && !(MUDA_O_PAGAMENTO.containsMatchIn(it.value) && dizComoDivide(p, escrito)) } -> voltaAoResumo(p) { "${TelasDoFechamento.NAO_ANOTEI_RECADO} ${telas.paraMudar(it)}" }
        // A frase do começo copiada aqui não muda o pedido: ele já foi montado, e o recado dela não pode se perder.
        nomeSimples(escrito) != nomeSimples(p.fraseDoComeco) && mudaOPedido(nomeSimples(escrito), loja.casa.cardapio, p.montagem.carrinho) -> voltaAoResumo(p) { "${TelasDoFechamento.NAO_ANOTEI_RECADO} ${TelasDoFechamento.paraMudarOPedido(it.indexOf("itens") + 1)}" }
        falaDeOutroDia(escrito, loja) -> if (temRestricaoNaObservacao(escrito)) {
            val papel = paraOPapel(escrito)
            p.somado(papel)?.let { salvo ->
                seguir(p.comRecado(salvo)).let { r ->
                    if (r is Andamento.Falar) r.copy(fala = r.fala.copy(avisos = r.fala.avisos + "Anotei sua observação, mas não marco outro dia. ${TextosDaCasa.OUTRA_HORA}")) else r
                }
            } ?: naoCoube(p, papel)
        } else naoEntendi(p, "${TelasDoFechamento.NAO_ANOTEI_RECADO} ${TextosDaCasa.OUTRA_HORA}")
        // "2 no pix e 2 em dinheiro, troco pra 100": o troco é de uma parte, e a conta sobre o total sairia errada. Vai tudo no recado.
        falaDeTroco(p, escrito) && !divideAConta(p, escrito) -> trocoNaObservacao(p, escrito)
        escrito.none { it.isLetter() } -> naoEntendi(p, TelasDoFechamento.OBSERVACAO_RUIM)
        else -> p.somado(escrito)?.let { seguir(p.comRecado(it)).avisandoAHora(escrito) } ?: naoCoube(p, escrito)
    }

    /** Também quando a próxima tela é a do troco: calar seria aceitar a hora. */
    private fun Andamento.avisandoAHora(escrito: String): Andamento =
        if (this is Andamento.Falar && falaDeHora(escrito, loja)) copy(fala = fala.copy(avisos = fala.avisos + TextosDaCasa.ANOTEI_SEM_HORA)) else this

    /** O número dito cabe exato: o robô põe "; " entre as partes, e isso já sai da conta. */
    private fun naoCoube(p: Pedido, escrito: String): Andamento = naoEntendi(p, if (p.observacao.isEmpty()) TelasDoFechamento.RECADO_LONGO else TelasDoFechamento.pedacoNaoCoube(p.cabemMais(escrito)))

    /** "Sem troco" e "vou pagar com 100" só são troco para quem paga em dinheiro. */
    private fun falaDeTroco(p: Pedido, escrito: String): Boolean = nomeSimples(escrito).let { dito ->
        val emDinheiro = p.pagamento == Pagamento.DINHEIRO
        when {
            dito.removePrefix("e ") in SEM_TROCO_ESCRITO -> emDinheiro
            emDinheiro && PAGO_COM.matches(semPontoFinal(escrito)) -> true
            // Fora do dinheiro, "sem troco" não pede nada: segue no recado.
            !emDinheiro && dito.none { it.isDigit() } && SEM_TROCO_NA_FRASE.containsMatchIn(dito) -> false
            else -> FALA_DE_TROCO.containsMatchIn(dito)
        }
    }

    /** Na observação em rajada: o segundo balão é ação própria (pedido, pagamento, desistência ou troco), e não continuação do texto do primeiro. */
    fun acaoNaObservacao(p: Pedido, escrito: String): Boolean {
        val dito = nomeSimples(escrito)
        if (dito.none(Char::isLetter)) return false
        return QUER_DESISTIR.matches(dito) ||
            VOU_PAGAR_COM.matches(dito) ||
            MUDA_ENDERECO_OU_PAGAMENTO.find(dito).let { it != null && !(MUDA_O_PAGAMENTO.containsMatchIn(it.value) && dizComoDivide(p, escrito)) } ||
            (dito != nomeSimples(p.fraseDoComeco) && mudaOPedido(dito, loja.casa.cardapio, p.montagem.carrinho)) ||
            (falaDeTroco(p, escrito) && !divideAConta(p, escrito))
    }

    /** Logo após um endereço completo com número: o segundo balão é claramente recado de cozinha, troco, pagamento ou item extra, e não complemento da rua. */
    fun foraDoEndereco(p: Pedido, escrito: String): Boolean {
        if (naoEOLugar(p, escrito) != null) return true
        val endereco = p.endereco ?: return false
        if (endereco.none(Char::isDigit) || !TelasDoFechamento.pareceEndereco(endereco)) return false
        val dito = nomeSimples(escrito)
        if (dito.none(Char::isLetter)) return false
        if (temIndicioDeEndereco(dito) || COMPLEMENTO_DE_ENDERECO.containsMatchIn(dito)) return false
        if (loja.bairros.any { nomeSimples(it.nome) == dito }) return false
        if (mudaOPedido(dito, loja.casa.cardapio, p.montagem.carrinho) || soOutroPrato(escrito, p, loja)) return true
        // "E um suco" e "tem coca?" falam de comida, e o entregador leria isso na rua.
        if (soComida(escrito) || (terminaEmPergunta(escrito) && citaComida(dito, loja))) return true
        if (VOU_PAGAR_COM.matches(dito) || MUDA_ENDERECO_OU_PAGAMENTO.containsMatchIn(dito) || QUER_DESISTIR.matches(dito)) return true
        if (trocoSemEndereco(escrito) || mencionaTrocoNoEndereco(escrito) || dito.removePrefix("e ") in SEM_TROCO_ESCRITO || PAGO_COM.matches(semPontoFinal(escrito)) || SO_TROCO.matches(semPontoFinal(escrito))) return true
        if (repartePagamento(escrito) || FALA_DO_DINHEIRO.containsMatchIn(dito) || falaDeVale(dito)) return true
        if (falaDeSaudeComNumero(escrito) || PEDIDO_DE_MESA.containsMatchIn(dito) || RECADO_DE_COZINHA.containsMatchIn(dito)) return true
        return ehFrase(escrito) && contaDeAlguem(escrito)
    }

    /** O troco dito junto de outra coisa. `null`: não dá para separar com certeza, ou o valor não cobre, ou o pedido não é em dinheiro. */
    fun trocoJunto(p: Pedido, escrito: String): Pair<Pedido, String>? {
        if (p.pagamento != Pagamento.DINHEIRO || divideAConta(p, escrito)) return null
        val (valor, resto) = separaTroco(escrito) ?: return null
        val total = totalDe(p) ?: return null
        if (valor != null && (valor < total || trocoAlto(valor, total))) return null
        val troca = valor != null && valor != total
        return p.copy(comTroco = troca, trocoCents = valor.takeIf { troca }) to resto
    }

    /**
     * Troco escrito na observação responde ao troco, com as mesmas regras da tela dele. Com recado junto, só quando dá para separar os dois
     * com certeza; senão nada é gravado, e o resumo diz por onde mudar.
     */
    private fun trocoNaObservacao(p: Pedido, escrito: String): Andamento {
        val restricao = temRestricaoNaObservacao(escrito)
        if (p.pagamento != Pagamento.DINHEIRO) {
            if (!restricao) return voltaAoResumo(p) { telas.naoTemTroco(p.pagamento, it) }
            val papel = paraOPapel(escrito)
            val salvo = p.somado(papel) ?: return naoCoube(p, papel)
            return voltaAoResumo(p.comRecado(salvo)) { telas.naoTemTrocoComRecado(p.pagamento, it) }
        }
        val (valor, resto) = separaTrocoOuSem(escrito) ?: return if (restricao) {
            val papel = paraOPapel(escrito)
            val salvo = p.somado(papel) ?: return naoCoube(p, papel)
            voltaAoResumo(p.comRecado(salvo)) { telas.paraOTrocoComRecado(it) }
        } else voltaAoResumo(p) { telas.paraOTroco(it) }
        val total = totalDe(p) ?: return seguir(p, refeita = true)
        if (valor != null && valor < total) {
            if (!restricao) return naoEntendi(p, telas.trocoNaoCobre(valor, total))
            val papel = paraOPapel(escrito)
            val salvo = p.somado(papel) ?: return naoCoube(p, papel)
            return naoEntendi(p.comRecado(salvo), "${telas.trocoNaoCobre(valor, total)} Anotei sua observação, mas o troco não foi anotado.")
        }
        if (resto.isNotEmpty() && nomeSimples(resto) !in SEM_RECADO && p.somado(resto) == null) return naoCoube(p, resto)
        // Troco alto demais também entra aqui: [seguir] mostra a conta e abre "Troco para quanto?", com o recado já guardado.
        val troca = valor != null && valor != total
        val q = p.copy(comTroco = troca, trocoCents = valor.takeIf { troca })
        return if (resto.isEmpty()) seguir(q) else observacao(q, resto)
    }

    /** "Vou pagar com pix": se já é o escolhido, nada muda; senão, diz por onde mudar. */
    private fun pagarDeOutroJeito(p: Pedido, dito: String): Andamento {
        val forma = when {
            "pix" in dito -> Pagamento.PIX
            "dinheiro" in dito || "especie" in dito -> Pagamento.DINHEIRO
            else -> Pagamento.CARTAO
        }
        return if (p.pagamento == forma) seguir(p) else voltaAoResumo(p) { telas.paraMudar(it) }
    }

    private fun voltaAoResumo(p: Pedido, aviso: (List<String>) -> String): Andamento {
        val r = seguir(p)
        return if (r is Andamento.Falar && r.pedido.parte == Parte.RESUMO) r.copy(fala = r.fala.copy(avisos = r.fala.avisos + aviso(r.pedido.mostrados))) else r
    }

    /** Da observação volta ao resumo, como em "vou pagar com pix": é nele que estão os números de que o aviso fala. */
    fun chavePix(p: Pedido, doAberto: String? = null): Andamento {
        val tela = if (p.parte == Parte.OBSERVACAO) seguir(p) else reexibir(p)
        if (tela !is Andamento.Falar) return tela
        val aviso = doAberto ?: telas.chavePix(tela.pedido)
        return tela.copy(fala = tela.fala.copy(avisos = tela.fala.avisos - aviso + aviso))
    }

    private fun totalDe(p: Pedido): Long? {
        val taxa = if (p.recebimento == Recebimento.ENTREGA) (bairro(p) ?: return null).taxaCents else 0L
        return subtotal(p.montagem.carrinho)?.let { Cents.plus(it, taxa) }?.takeIf(Cents::isValid)
    }

    // ---- Confirmar

    /** Confere tudo de novo. Se nada mudou desde o resumo que ele viu, fecha; se mudou, mostra o resumo novo e espera outro "1". */
    fun confirmar(p: Pedido): Andamento {
        val passo = reconferir(p.montagem, loja.casa)
        if (passo !is Passo.Conferido || passo.mudancas.isNotEmpty()) return daMontagem(p, passo).lida()
        val q = p.copy(montagem = passo.montagem)
        val depois = seguir(q, refeita = true, conferido = true)
        val igual = depois is Andamento.Falar && depois.pedido.parte == Parte.RESUMO && depois.pedido.visto == p.visto && depois.fala.avisos.isEmpty()
        return if (igual) Andamento.Confirmado(q, fechar(depois.pedido)) else depois
    }

    private fun fechar(p: Pedido): PedidoFechado {
        val carrinho = p.montagem.carrinho
        val visto = p.visto!!
        val entrega = p.recebimento == Recebimento.ENTREGA
        val (de, ate) = telas.previsaoDe(p)
        return PedidoFechado(
            linhas = carrinho,
            subtotalCents = subtotal(carrinho)!!,
            taxaCents = visto.taxaCents,
            totalCents = visto.totalCents,
            recebimento = p.recebimento!!,
            bairro = if (entrega) bairro(p) else null,
            endereco = if (entrega) p.endereco else null,
            temLocalizacao = entrega && p.temLocalizacao,
            pagamento = p.pagamento!!,
            trocoCents = p.trocoDoPedido,
            observacao = p.observacao,
            conferirIdade = carrinho.any { it.retrato.alcool },
            previsaoDe = de,
            previsaoAte = ate,
            previsao = telas.previsaoEmTexto(p),
        )
    }
}

/** Na hora do endereço, isto não é rua: volta aos bairros ou, se a casa tem retirada, troca para ela. */
fun ordemNoEndereco(escrito: String, loja: LojaNoTurno): Boolean =
    nomeSimples(escrito).let { it in QUER_VOLTAR || loja.falaDeRetirar(it) }

/** Na observação em rajada: o segundo balão é ação própria (pedido, pagamento, desistência ou troco), e não continuação do texto do primeiro. */
fun acaoNaObservacao(p: Pedido, escrito: String, loja: LojaNoTurno): Boolean = Fechador(loja, null).acaoNaObservacao(p, escrito)

/** O que ele escreveu na hora da rua foi pergunta, correção do pedido ou desistência: a rua que vier depois começa do zero. */
fun naoEraPedacoDaRua(avisos: List<String>): Boolean =
    avisos.any { it == TextosDaCasa.NAO_SEI_ENDERECO || it == TextosDaCasa.PARA_CANCELAR || it.startsWith(TelasDoFechamento.MUDE_NO_RESUMO) }

/** Em rajada logo após um endereço completo com número: o segundo balão é claramente recado de cozinha, troco, pagamento ou item extra, e não complemento da rua. */
fun foraDoEndereco(p: Pedido, escrito: String, loja: LojaNoTurno): Boolean = Fechador(loja, null).foraDoEndereco(p, escrito)

/** Na casa sem retirada, "Retiro" sozinho é nome de bairro. */
private fun LojaNoTurno.falaDeRetirar(nome: String): Boolean =
    PARA_RETIRAR.matches(nome) && (retirada != null || (temEntrega && SEM_O_OK.replace(nome, "") != "retiro"))

private val FALA_DE_PAGAR = Regex(
    "\\b(pix|cartao|cartoes|dinheiro|debito|credito|pag(o|a|ar|amento)|metade (?:d[ao] (?:conta|valor|total|pagamento)|agora|depois|n[ao] (?:entrega|porta|portao|ato|chegada|hora))|troco|trocado|notas?|real|reais)\\b",
)
private fun falaDePagar(dito: String): Boolean = FALA_DE_PAGAR.containsMatchIn(CARTAO_DE_PAPEL_REGEX.replace(dito, " "))
private val FALA_DE_NOTA = Regex("\\b(nota|notas|real|reais|troco|trocado|moedas?|centavos)\\b")

/** Duas palavras ou mais, fora os números: é frase, e não uma escolha mal digitada. */
fun ehFrase(escrito: String): Boolean = nomeSimples(escrito).split(' ').count { palavra -> palavra.any { it.isLetter() } } >= 2
private val PALAVRA_DE_ENDERECO = Regex(
    "\\b(rua|r(?!\\$)|avenida|av|travessa|tv|praca|ladeira|estrada|casa|apto|ap|apt|apartamento|bloco|bl|quadra|qd|lote|lt|condominio|cond|residencial|predio|jardim|jd|vila|bairro|sitio|chacara" +
        "|fundos|esquina|portao|porta|perto|lado|frente|alameda|rodovia|beco|edificio|fazenda|conjunto|hospital|escola|salao|clinica)\\b",
)

/** Tem número ou palavra de endereço: "Getúlio Vargas 45", "clínica Sorriso, procurar a atendente". */
fun daUmLugar(escrito: String): Boolean = escrito.any { it.isDigit() } || PALAVRA_DE_ENDERECO.containsMatchIn(nomeSimples(escrito))

/** O nome da rua ("Rua do Peixe") e a casa de alguém da família ("casa da minha filha"): não contam nada de ninguém. */
private val NOME_DO_LUGAR = Regex(
    "\\b(rua|r(?!\\$)|avenida|av|travessa|tv|praca|ladeira|estrada|alameda|rodovia|beco|vila|bairro|jardim|jd|condominio|conjunto|edificio|residencial|sitio|chacara|fazenda|farmacia)[.]?( d[aeo]s?)?(?: (?:dr|dra|prof|pe|sao|santa|santo|dom|dona|pres|presidente)[.]?)?( (?!sem\\b|nao\\b|com\\b|tenho\\b|estou\\b|sou\\b|operei\\b|fiz\\b|fui\\b|foi\\b|proib(?:iu|e|em|id[oa]s?)\\b|liber(?:ou|a|am|ado|ada)\\b|mand(?:ou|a|am)\\b|pedi(?:u|ram)\\b|tirei\\b|alerg\\w*|intoleran\\w*|diabet\\w*|hipertens\\w*|infart\\w*|enfart\\w*|stent\\w*|gestant\\w*|bariatric\\w*|amamentand\\w*|celiac\\w*|crohn\\b|gastrite\\b|refluxo\\b|ulcera\\b|bebe\\b|pressao\\b|glic(?:ose|emia)\\b|dialise\\b|renal\\b|pastos\\w*|cort(?:ou|a|am)\\b|me\\b|meu\\b|minha\\b)[a-z]+){1,2}" +
        "|\\bcasa d[aeo] (minha|meu|nossa|nosso) \\w+",
)
/** Fala de uma pessoa, do corpo dela ou do que ela não come. "Fui eu que pedi", "sou o Beto" e "tenho portão branco" são de quem dá o endereço. */
private val CONTA_DE_ALGUEM = Regex(
    "\\b(tenho(?! (o |um |uma )?(portao|campainha|interfone|cachorr))|temos|tive|sou(?! (o|a|do|da|eu|vizinh[oa])\\b)|somos(?! (o|a|do|da|no|na)\\b)|estou(?! (no|na|em|perto|aqui)\\b)|to com|fiz(?! (o |um )?(pedido|ontem|hoje))" +
        "|fui(?! eu\\b)|foi(?! (eu|ontem|o mesmo)\\b)|saiu|sai (do|da) hospital|comer|come|comi|como(?! (chegar|referencia)\\b)|comida|nada de|nada cr\\w+|sem (?!(numero|saida|campainha|interfone|complemento|portao|porteiro|placa|cep|asfalto|elevador|nome)\\b)\\w{2,}" +
        "|nao (pode|podem|posso|podemos)(?! (entrar|parar|estacionar|subir|descer|passar|buzinar)\\b)|proibi\\w*|restric\\w*|evit\\w*|mata|morr(e|em|er|eu|eria|endo)|pele|corpo|garganta|glote|crise|choque|internad[oa]|gravid\\w*" +
        "|anos?|mes|meses|semanas?(?! (?:passada|atras d[ao]|depois d[ao]|antes d[ao]|perto d[ao]|proximo d[ao])\\b)|(?:faz|ha|por|durante|fico|fica|fiquei|ficou|depois de|apos|desde) (?:\\d{1,3}|uma?|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze|quinze|vinte|trinta|alguns|poucos|muitos|varios) dias?|(?:faz|ha|por|durante) dias?|(?:\\d{1,3}|uma?|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez) dias? (?:de|com) (?:soro|cama|hospital|dieta|repouso|febre|jejum|liquido|pastoso|antibiotico|remedio|recuperacao|internacao|vomito|diarreia|pos[- ]parto)" +
        "|vezes|\\d vez|(uma|duas) vez|gramas?|remedio|(?<!clinica )(?<!centro )(?<!posto )(?<!instituto )(?<!consultorio do )(?<!consultorio da )(?<!casa do )(?<!casa da )(?<!apto do )(?<!apto da )(?<!ap do )(?<!ap da )(?<!apt do )(?<!apt da )(?<!apartamento do )(?<!apartamento da )(?<!sala do )(?<!sala da )(?<!recepcao do )(?<!recepcao da )(?<!falar com o )(?<!falar com a )(?<!dr\\. )(?<!dra\\. )(?<!dr )(?<!dra )medic(?:[oa]s?|ament\\w*|ac\\w*)?(?! (?:de plantao)\\b)|doenca|bebe|crianca|filh[oa]s?(?! (\\w+ )?(mora|recebe|atende|vai (estar|receber|atender|descer|buscar|pegar))\\b)" +
        "|operei|operad[oa]s?|bariatric\\w*|pos[- ]operatori\\w*|(?:fiz|fez|faco|sai da|apos|pos|depois da) cirurgi\\w*|extrac(?:ao|oes) (?:de |do |da )?(?:\\d{1,2} |uma? |dois |duas )?(?:sisos?|dentes?|amigdalas?|vesicula|apendice)|tirei (?:a|o|um|uma|\\d{1,2}|dois|duas|tres|quatro) (?:vesicula|apendice|amigdalas?|sisos?|dentes?|utero|baco|pedras?|tumores?|cistos?|polipos?|nodulos?)|vesicula" +
        "|gestant\\w*|lactant\\w*|puerper\\w*|amamentand\\w*|pastos[oa]s?|(?<!loja )(?<!loja de )(?<!emporio )(?<!mercado )(?<!farmacia )(?<!casa da )(?<!casa do )(?<!casa de )dietas?" +
        "|hipertens\\w*|pressao (?:alta|baixa|\\d{1,2} ?(?:por|x|/) ?\\d{1,2})|diabet\\w*|colesterol|glic(?:emi\\w*|ose (?:alta|baixa|(?:de |em |a )?\\d{2,3}))|insulina|triglicerid\\w*|gastrite|ulcera|refluxo|crohn|celiac\\w*|intoleran\\w*|alerg\\w*" +
        "|(?<!clinica )(?<!centro )(?<!instituto )renal|(?<!clinica de )(?<!centro de )(?<!hospital de )(?<!instituto de )(?:hemo)?dialise|infart\\w*|enfart\\w*|avc|stent\\w*|angioplasti\\w*|cateterism\\w*|ponte de safena|marcapasso" +
        "|(?:doutor[a]?|dra?\\.?|medic[oa]s?|nutri(?:cionist[as]?)?|obstetr[as]?|cardiologist[as]?|pediatr[as]?|endocrinologist[as]?|gastro(?:enterologist[as]?)?|hospital|clinica) (?:\\w+ ){0,2}(?:liber(?:ou|a|am|ado|ada)|autoriz(?:ou|a|am)|permit(?:iu|e|em)|recomend(?:ou|a|am)|orient(?:ou|a|am)|receit(?:ou|a|am)|prescrev(?:eu|e|em)|restring(?:iu|e|em)|cort(?:ou|a|am)|tir(?:ou|a|am)|proib(?:iu|e|em)|(?:mand(?:ou|am)|pedi(?:u|ram)|fal(?:ou|am)|diss(?:e|eram))(?! (?:(?:pra|para) )?(?:entregar|deixar|trazer|mandar|levar|buzinar|tocar|ligar|passar|colocar na portaria|subir|descer)\\b))" +
        "|(?:(?:so|somente|apenas|ate|no maximo) )?(?:\\d{1,3}|uma?|dois|duas|tres|quatro|cinco|meia) (?:colher(?:zinha|inhas?|es)?|pitadas?)(?: rasas?)? de [a-z]{2,}" +
        "|(?:so|somente|apenas|ate|maximo|no maximo|liberou|libera|permitiu|limite de) (?:\\d{1,3}|uma?|dois|duas|tres|quatro|cinco|meia) xicaras? de [a-z]{2,}|meia xicara de [a-z]{2,}" +
        "|(?:(?:maximo|limite|so|somente|ate|menos de|no maximo) )?\\d{1,4}(?:[.,]\\d{1,2})? ?(?:mg|gr?|gramas?|ml|litros?|l) (?:de )?(?:sal|sodio|acucar|gordura|oleo|liquidos?|proteinas?|potassio|fosforo|carboidratos?)|(?:maximo|limite|so|somente|ate|menos de|no maximo) \\d{1,4}(?:[.,]\\d{1,2})? ?(?:ml|litros?|l) (?:de )?agua" +
        "|(?<!loja )(?<!loja de )(?<!emporio )(?<!mercado )(?<!farmacia )(?:pouco|pouca|menos|baixo|zero|nada de|maximo|limite) (?:o )?(?:sal|sodio)|(?:cort(?:ar|ou|ei|aram)|tir(?:ar|ou|ei|aram)|evitar|controlar|reduzir) (?:o )?(?:sal|sodio)|(?:sal|sodio) (?:por dia|no maximo|reduzido|light))\\b",
)

private val LUGAR_DE_ENDERECO = Regex("\\b(?:loteamento|setor|parque|torre|shopping|sala|loja|ed\\.?|km)\\b")
private val COMPLEMENTO_DE_ENDERECO = Regex(
    "\\b(?:cep|portaria|porteir[oa]|interfone|campainha|sobrado|terreo|andar|kitnet|kitinete|corredor|atras|proximo|proxima|referencia|igreja|padaria|farmacia|mercado|supermercado|posto|bar|garagem|guarita|subida|descida|morro|ponte|viaduto|trevo|rotatoria)\\b",
)
private val RECADO_DE_COZINHA = Regex(
    "\\b(?:garfos?|facas?|colher(?:es)?|talher(?:es)?|guardanapos?|canudos?|palitos?|hashis?|saches?|ketchup|catchup|maionese|mostarda|pimenta|shoyu|vinagrete|molhos?|farofa|salada|tempero|temperad[oa]s?" +
        "|bem passad[oa]s?|mal passad[oa]s?|ao ponto|bem frit[oa]s?|bem assad[oa]s?|bem quentes?|grelhad[oa]s?|picad[oa]s?|picadinh[oa]s?|desfiad[oa]s?|molho a parte|a parte|caprich\\w*)\\b",
)
private const val NAO_INICIO_ENDERECO =
    "esper(?:a|ar|e|em|ando)\\b|aguard(?:a|ar|e|em|ando)\\b|mand(?:a|ar|e|em)\\b|traz(?:er)?\\b|trag(?:a|am)\\b|coloc(?:a|ar|em)\\b|coloque\\b|poe\\b|ponha\\b|bot(?:a|ar|e|em)\\b|envi(?:a|ar|e|em)\\b|precis(?:o|a|amos)\\b|quer(?:o|ia|emos)\\b" +
        "|so\\b|somente\\b|depois\\b|apos\\b|antes\\b|ate\\b|a partir\\b|partir\\b|por volta\\b|la pel[ao]s\\b|cheg(?:o|a|amos|ar)\\b|sai(?:o|mos|r|am)\\b|volt(?:o|a|amos|ar)\\b|larg(?:o|a|amos|ar)\\b|entreg\\w*\\b|receb\\w*\\b" +
        "|troco\\b|dinheiro\\b|nota\\b|notas\\b|pagamento\\b|pag[oa]s?\\b|pagar\\b|leva\\w*\\b|tem\\b|nao\\b|nem\\b|nunca\\b|sem\\b|com\\b|mais\\b|menos\\b|muito\\b|pouco\\b|pouca\\b|bem\\b|mal\\b|o entregador\\b|entregador\\b|motoboy\\b|motoqueiro\\b|portaria\\b|porteir[oa]\\b|recepcao\\b" +
        "|sou\\b|estou\\b|to\\b|tou\\b|eu\\b|meu\\b|minha\\b|nosso\\b|nossa (?!senhora\\b)|ele\\b|ela\\b|eles\\b|elas\\b|vou\\b|vai\\b|vamos\\b|ja\\b|hoje\\b|agora\\b|ainda\\b|aqui\\b|ali\\b|la\\b" +
        "|oi\\b|ola\\b|opa\\b|entao\\b|bom dia\\b|boa (?:tarde|noite)\\b|por\\b|pf\\b|pfv\\b|pfvr\\b|desculp\\w*\\b|obrigad\\w*\\b|favor\\b|moc[oa]\\b|tudo\\b|me\\b|se\\b|quando\\b|onde\\b|como\\b|que\\b|q\\b|pode\\b|podem\\b|da pra\\b|tem como\\b" +
        "|deix(?:a|ar|e|em)\\b|sob(?:e|ir|a)\\b|desc(?:e|er|o)\\b|cham(?:a|ar|e)\\b|avis(?:a|ar|e)\\b|fala\\w*\\b|toc(?:a|ar|ue)\\b|bat(?:e|er|a)\\b|buzin(?:a|ar|e)\\b|lig(?:a|ar|ue)\\b|empurr(?:a|ar|e)\\b|pux(?:a|ar|e)\\b" +
        "|cort(?:a|ar|e|ad[oa]s?)\\b|divid(?:e|ir|a|id[oa]s?)\\b|separ(?:a|ar|e|ad[oa]s?)\\b|fati(?:a|ar|e)\\b|caprich\\w*\\b|cuidado\\b|atencao\\b|urgente\\b|na verdade\\b|e ai\\b" +
        "|glic(?:ose|emia)\\b|pressao\\b|dialise\\b|coloquei\\b|tirei\\b|extracao\\b|maximo\\b|baixo\\b|apto\\b|ap\\b|apt\\b|apartamento\\b|consultorio\\b|andar\\b|interfone\\b|campainha\\b|portao\\b|porta\\b" +
        "|pizza\\b|pizzas\\b|marmita\\b|marmitas\\b|lanche\\b|lanches\\b|bife\\b|bifes\\b" +
        "|o (?:portao|cachorro|interfone|elevador|bife|arroz|feijao|molho|lanche|refri|suco|pedido)\\b|a (?:pizza|marmita|comida|carne|batata|borda|porta|campainha|salada|farofa|frente|tampa|embalagem)\\b"
private const val NAO_TOKEN_LOGRADOURO =
    "troco|dinheiro|nota|notas|pagamento|pag[oa]s?|pagar|leva\\w*|tem|tinha|tenho|teve|" +
        "em|na|no|nos|nas|pra|pro|para|com|sem|que|q|e|ou|por|pelo|pela|ate|as|ao|aos|uns|umas|" +
        "cort\\w*|divid\\w*|partid\\w*|fati\\w*|separ\\w*|passad\\w*|assad\\w*|frit\\w*|cozid\\w*|grelhad\\w*|bem|mal|caprich\\w*|" +
        "deix\\w*|pode\\w*|fala\\w*|favor|precis\\w*|quer\\w*|mand\\w*|traz\\w*|trag\\w*|coloc\\w*|coloque|poe|ponha|bot\\w*|envi\\w*|" +
        "esper\\w*|aguard\\w*|cheg\\w*|sai\\w*|volt\\w*|entreg\\w*|receb\\w*|cham\\w*|avis\\w*|toc\\w*|bat\\w*|buzin\\w*|lig\\w*|empurr\\w*|pux\\w*|sob\\w*|desc\\w*|" +
        "interfone|campainha|portao|portoes|porta|portas|portaria|porteir[oa]|recepcao|apto|ap|apt|apartamento|consultorio|andar|muro|garagem|cachorr\\w*|" +
        "moc[oa]|tudo|oi|ola|opa|entao|pf|pfv|pfvr|obrigad\\w*|desculp\\w*|nao|nem|nunca|sou|estou|to|tou|eu|meu|minha|ele|ela|eles|elas|vou|vai|vamos|ja|so|somente|aqui|ali|la|hoje|agora|ainda|" +
        "depois|apos|antes|quando|onde|como|se|me|cuidado|atencao|urgente|glic\\w*|pressao|dialise|coloquei|tirei|extracao|maximo|baixo|" +
        "pizza|pizzas|marmita|marmitas|marmitex|quentinha|quentinhas|lanche|lanches|bife|bifes|coca|refri|refrigerante|suco|acai|esfirra|esfiha|pastel|burger|hamburguer|frango|carne|batata|arroz|feijao"
private const val NAO_UNIDADE_POS_NUM =
    "(?!\\s*(?:min|mins|minutos?|minutinhos?|seg|segs|segundos?|h|hs|hrs?|horas?|guardanapos?|garfos?|garfinhos?|facas?|faquinhas?|colher(?:es)?|talher(?:es)?|canudos?|saches?|copos?|copinhos?|pratinhos?|potinhos?|potes?|hashis?|sacolas?|sacolinhas?|palitos?|descartave(?:l|is)|pedacos?|fatias?|partes?|andar|andares|dias?|vezes?|mg|gr?|gramas?|ml|litros?)\\b)"
private val COMECA_COM_ENDERECO = Regex(
    "^\\s*(?:(?:loteamento|setor|parque|torre|shopping|sala|loja|ed\\.?|km)\\b" +
        "|(?!$NAO_INICIO_ENDERECO)(?:\\d{1,2} de [a-z]+|[a-z]+)(?: [a-z.]+){0,6},\\s*(?:n[°ºo.]?\\s*)?\\d+[a-z]?(?![a-z0-9:/])$NAO_UNIDADE_POS_NUM" +
        "|(?:\\d{1,2} de (?!(?:$NAO_TOKEN_LOGRADOURO)\\b)[a-z]+|(?!(?:$NAO_TOKEN_LOGRADOURO)\\b|bom dia\\b|boa (?:tarde|noite)\\b|nossa (?!senhora\\b))[a-z]+)(?: (?!(?:$NAO_TOKEN_LOGRADOURO)\\b)[a-z.]+){0,6}(?<!\\b(?:de|do|da|dos|das))\\s+(?:n[°ºo.]?\\s*)?\\d+[a-z]?(?![a-z0-9:/])$NAO_UNIDADE_POS_NUM)",
)
/** "Rua Regente Feijó, 45", "Paulista 900": com rua, complemento ou número, é o lugar, mesmo que a casa venda feijoada ou o sabor Paulista. */
internal fun podeSerORua(escrito: String): Boolean = nomeSimples(escrito).let { d -> QUANTOS_NA_FRENTE.replace(d, "").any(Char::isDigit) || temIndicioDeEndereco(d) || COMPLEMENTO_DE_ENDERECO.containsMatchIn(d) }

/** "2 cocas", "e mais 2 marmitas": o número conta o prato, e não a casa. */
private val QUANTOS_NA_FRENTE = Regex("^(?:e )?(?:mais )?\\d{1,2} (?=[a-z])")

internal fun temIndicioDeEndereco(dito: String): Boolean =
    PALAVRA_DE_ENDERECO.containsMatchIn(dito) || LUGAR_DE_ENDERECO.containsMatchIn(dito) || COMECA_COM_ENDERECO.containsMatchIn(dito)

/**
 * Logradouro, empreendimento ou imóvel numerado que caracteriza endereço real mesmo acompanhado de instrução
 * ("Rua das Flores, 120, deixar na portaria", "Travessa São João, 18, fundos", "Condomínio Solar, bloco 2, apto 402").
 * Palavras soltas de acesso ("portão", "porta", "fundos", "pela travessa pq...", "em casa") não blindam recados puros.
 */
private val LOGRADOURO_FORTE = Regex(
    "\\b(?:rua|r(?!\\$)|avenida|av|alameda|al\\.?|praca|pca\\.?|ladeira|estrada|estr\\.?|rodovia|rod\\.?|beco|viela|largo|servidao|tv" +
        "|travessa [a-z] (?:n[°ºo.]? )?\\d+[a-z]?" +
        "|travessa (?!pq\\b|porque\\b|pois\\b|que\\b|q\\b|mas\\b|entao\\b|e\\b|ou\\b|pra\\b|para\\b|ali\\b|aqui\\b|la\\b|atras\\b|dos fundos\\b|do fundo\\b|de tras\\b)(?:(?:d[aeo]s? )?(?!fundos?\\b|tras\\b|frente\\b|lado\\b)[a-z0-9]+)" +
        "|quadra|qd|lote|lt|condominio|cond|residencial|predio|edificio|ed\\.?|torre|loteamento|setor|jardim|jd|vila|parque|bairro|conjunto|sitio|chacara|fazenda|shopping|km" +
        "|hospital|escola|salao|clinica" +
        "|bloco [a-z0-9]+|bl [a-z0-9]+" +
        "|(?<!\\b(?:em|de|pra|para) )casa (?:n[°ºo.]? )?(?:\\d+[a-z]?|[a-z](?=$|[ ,.;!]))" +
        "|numero \\d+[a-z]?)\\b",
)
private fun temLogradouro(dito: String): Boolean =
    LOGRADOURO_FORTE.containsMatchIn(dito) || COMECA_COM_ENDERECO.containsMatchIn(dito)

private val HORA_DE_ENTREGA = Regex(
    "\\b(?:depois|apos|antes|ate|a partir|partir|la pel[ao]s|por volta|so|somente|cheg(?:o|a|amos|ar)|sai(?:o|mos|r|am)|volt(?:o|a|amos|ar)|larg(?:o|a|amos|ar)|entreg\\w*|receb\\w*|mand(?:a|ar|e|em)|traz(?:er)?|trag(?:a|am)|portaria)" +
        "(?: (?:a|as|da|das|de|do|dos|em|na|no|o|os|eu|ai|aqui|ate|so|somente|posso|pode|podem|sair|chegar|entregar|receber|casa|servico|trabalho|expediente|almoco|aula|faculdade|banho|reuniao|academia|plantao|turno|empresa|escritorio)){0,6}" +
        " (?:(?:[01]?\\d|2[0-3])(?: ?(?:h|hs|hrs?|horas?)|[:h][0-5]\\d))\\b",
)
private val ESPERA_DO_ENTREGADOR = Regex(
    "\\b(?:entregador|motoboy|motoqueiro|esper(?:a|ar|e|em|ando)|aguard(?:a|ar|e|em|ando)|vou descer|ja desco|desco|vou subir|subo|cheg(?:ar|ando|ada)|estiver|saindo|me avisa|avisa|me liga|manda um oi|manda zap|manda mensagem)\\b[^.,;\\n]{0,30}" +
        "\\b\\d{1,3} ?(?:min|mins|minutos?|minutinhos?|seg|segs|segundos?)\\b" +
        "|\\b\\d{1,3} ?(?:min|mins|minutos?|minutinhos?|seg|segs|segundos?)\\b[^.,;\\n]{0,30}" +
        "\\b(?:entregador|motoboy|motoqueiro|esper(?:a|ar|e|em|ando)|aguard(?:a|ar|e|em|ando)|descer|desco|subir|subo|cheg(?:ar|ando|ada)|portaria|porteir[oa]|portao|me liga|me avisa|manda um oi|manda zap)\\b",
)
private const val ITEM_DE_MESA =
    "talher(?:es)?|guardanapos?|guardanapinhos?|garfos?|garfinhos?|facas?|faquinhas?|colher(?:es)?(?! de )|colherzinhas?|colherinhas?|descartave(?:l|is)|canudos?|canudinhos?|saches?|hashis?|sacolas?|sacolinhas?|palitos?|palitinhos?|copos?(?! de )|copinhos?(?! de (?:suco|agua|refri|refrigerante|coca|guarana|cerveja|chopp?|vinho|vitamina|caldo|acai|sorvete|leite|cafe))|pratinhos?(?! de )|pratos? descartave(?:l|is)|potinhos?(?! de )|tampas?"
private const val CONDIMENTO_DE_MESA =
    "ketchup|catchup|maionese|mostarda|shoyu|shoyo|azeite|vinagrete|barbecue|tare|wasabi|gengibre|oregano|molhos?|molhinhos?|pimenta|limao|limoes"
private val PEDIDO_DE_MESA = Regex(
    "\\b(?:mand(?:a|ar|e|em)|traz(?:er)?|trag(?:a|am)|coloc(?:a|ar|em)|coloque|poe|ponha|bot(?:a|ar|e|em)|envi(?:a|ar|e|em)|precis(?:o|a|amos)(?: de)?|quer(?:o|ia|emos))" +
        " (?:mais |uns |umas |pelo menos |ai |bastante )?(?:(?:\\d{1,2}|um|uma|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez) )?" +
        "(?:$ITEM_DE_MESA|(?:saches?|potinhos?|pacotinhos?) de (?:$CONDIMENTO_DE_MESA)|(?:$CONDIMENTO_DE_MESA))\\b" +
        "|\\b(?:\\d{1,2}|um|uma|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez) " +
        "(?:talher(?:es)?|guardanapos?|guardanapinhos?|garfos?|garfinhos?|facas?|faquinhas?|descartave(?:l|is)|canudos?|saches?|hashis?|sacolinhas?|palitos?|copinhos?(?! de (?:suco|agua|refri|refrigerante|coca|guarana|cerveja|chopp?|vinho|vitamina|caldo|acai|sorvete|leite|cafe))|copos? descartave(?:l|is)|pratinhos?(?! de )|pratos? descartave(?:l|is)|potinhos?(?! de )|(?:saches?|potinhos?|pacotinhos?) de (?:$CONDIMENTO_DE_MESA))\\b",
)
private val RECADO_DE_PREPARO = Regex(
    "\\b(?:cort(?:a|ar|e|em|ad[oa]s?)|divid(?:e|ir|a|am|id[oa]s?)|fati(?:a|ar|e|ad[oa]s?)|separ(?:a|ar|e|em|ad[oa]s?))(?: [a-z]+){0,2} (?:em|no|na) (?:\\d{1,2}|meio|metade|dois|duas|tres|quatro|seis|oito|dez|doze|dezesseis)(?: (?:pedac(?:o|os|inhos?)|fatias?|partes?|potes?|potinhos?|embalagens?|bandejas?|marmitas?|caixas?|metades?))?\\b" +
        "|\\bpart(?:e|ir|a|id[oa]s?)(?: (?:(?:o|a|os|as|ela|ele|tudo) )?(?:[a-z]+ )?)?(?:(?:em|no|na) (?:\\d{1,2}|meio|metade|dois|duas|tres|quatro|seis|oito|dez|doze|dezesseis)|(?:\\d{1,2}|dois|duas|tres|quatro|seis|oito|dez|doze|dezesseis) (?:pedac(?:o|os|inhos?)|fatias?|metades?))\\b" +
        "|\\b(?:\\d{1,2}|dois|duas|tres|quatro|seis|oito|dez|doze|dezesseis) (?:pedac(?:o|os|inhos?)|fatias?)\\b" +
        "|\\b(?:bem|mal|mais|pouco|meio|super) (?:passad[oa]s?|assad[oa]s?|frit[oa]s?|fritinh[oa]s?|cozid[oa]s?|grelhad[oa]s?|molinh[oa]s?|crocantes?|quentes?|quentinh[oa]s?|gelad[oa]s?|geladinh[oa]s?|tostad[oa]s?|tostadinh[oa]s?|dourad[oa]s?|douradinh[oa]s?|sequinh[oa]s?|temperad[oa]s?|rechead[oa]s?|picad[oa]s?|picadinh[oa]s?|desfiad[oa]s?|derretid[oa]s?)\\b" +
        "|\\b(?:ao ponto|crocantes?|fritinh[oa]s?|molinh[oa]s?|tostadinh[oa]s?|douradinh[oa]s?|sequinh[oa]s?|caprich\\w*|molho a parte|(?<!\\b(?:entrada|portao|porta|acesso|corredor|garagem|escada) )a parte|borda (?:mais )?(?:crocante|recheada|grossa|fina|assada|tostada|queimada)|(?:sem|pouco|pouca|mais) (?:gelo|tempero|molho|borda|recheio|calda|farofa|vinagrete|salada))\\b",
)
private val INSTRUCAO_DE_ENTREGA = Regex(
    "\\b(?:se (?:eu )?nao atender|quando (?:estiver|chegar|tiver chegando)|antes de chegar|ao chegar|assim que chegar)\\b" +
        "|\\b(?:me (?:liga|ligue|chama|chame|avisa|avise|manda)|manda (?:um )?(?:oi|zap|whats|whatsapp|mensagem|msg)|da um (?:toque|oi|alo)|chama (?:no|pelo) (?:portao|muro|zap|whats|whatsapp|interfone|campainha|telefone)|bate (?:palma|no portao|na porta)|toca (?:a campainha|o interfone|o sino)|nao toca(?:r)? (?:a campainha|o interfone|no interfone)|nao buzina(?:r)?|(?:ja )?fico no portao)\\b" +
        "|\\b(?:cachorr[oa]s?|caes|cao|pitbull|rottweiler|dog|bicho)(?: [a-z]+){0,3} (?:solt[oa]s?|brav[oa]s?|morde\\w*|late\\w*|atac\\w*|pula\\w*|na garagem|no quintal|no portao|na porta)\\b" +
        "|\\bcuidado com (?:(?:o|a|os|as) )?(?:cachorr[oa]s?|caes|cao|pitbull|rottweiler|dog)\\b" +
        "|\\bnao entr(?:a|e|ar|em) (?:no portao|na garagem|no quintal)\\b" +
        "|\\b(?:portao|porta|campainha|interfone|fechadura|trinco|cancela)(?: [a-z0-9]+){0,3} (?:no manual|manual|quebrad[oa]|emperrad[oa]|travad[oa]|estragad[oa]|com defeito|nao (?:abre|funciona|ta funcionando|esta funcionando|toca|pega|bate)|sem pilha|desligad[oa])\\b" +
        "|\\b(?:empurr|pux|levant|destrav)(?:a|e|ar|em) (?:devagar|forte|firme|com forca|pra cima|pra dentro|pra fora)\\b" +
        "|^(?:(?:oi|ola|opa|entao|pf|pfv|por favor),? ){0,3}(?:pode(?:m)? (?:deixar|entregar|subir|descer|passar|chamar|bater|tocar|ligar|avisar|pendurar|colocar)|deix(?:a|e|ar|em) (?:na|no|com|la|aqui|pendurad[oa])|sob(?:e|ir|a) (?:ate|no|pro|para|o)|entreg(?:a|ue|ar) (?:na portaria|na recepcao|pro|para o|para a|com o|com a)|cham(?:a|e|ar) (?:no|na|pelo|pela)|avisa(?:r)? (?:na|no|que|q|o|a)|toc(?:a|ar|ue) (?:no|na|o|a)|bat(?:e|er|a) (?:no|na|palma)|nao (?:entra|entre|toca|toque|buzina|buzine))\\b" +
        "|\\b(?:deix(?:a|e|ar|em) (?:(?:pro|para o) (?:(?:apto|ap|apt|apartamento|sala) )?\\d+[a-z]? )?(?:na portaria|na recepcao|na porta|no portao|no muro|pendurad[oa] no (?:portao|muro)|com [oa] (?:porteir[oa]|recepcionista|vizinh[oa]|zelador[a]?)|com [oa] (?:seu|sr|dona|sra) )|sob(?:e|ir|a) ate o \\d{1,2}[°ºo]? andar|avisa(?:r)? (?:que|q) (?:e|eh) (?:pro|para o|para a|do|da) (?:apto|ap|apartamento|sala|consultorio|escritorio|andar))\\b",
)
private val TROCO_SEM_ENDERECO = Regex("\\btroco (?:para|pra|de|p/) ?(?:r\\$ ?)?\\d|\\bnota de (?:r\\$ ?)?\\d")
private val PEDIDO_DE_TROCO_NO_ENDERECO = Regex(
    "\\btroco (?:para|pra|de|p/) ?(?:r\\$ ?)?\\d" +
        "|(?<!\\bnao )(?<!\\bnem )(?<!\\bn )(?<!\\bnao precisa )(?<!\\bnao preciso )\\b(?:precis(?:o|a|ando|amos) de|lev(?:a|ar|e|em)|traz(?:er)?|trag(?:a|am)|mand(?:a|ar|e|em)|com) troco\\b",
)

/** Endereço real que também pede troco: avisa na conferência sem gravar troco na observação. "Rua do Troco, 50" não dispara. */
internal fun mencionaTrocoNoEndereco(escrito: String): Boolean = PEDIDO_DE_TROCO_NO_ENDERECO.containsMatchIn(nomeSimples(escrito))

/** Recado operacional, de preparo, mesa, espera ou hora no passo do endereço, só quando não há logradouro/imóvel de endereço real. */
internal fun recadoDeEntregaOuMesa(escrito: String): Boolean {
    val dito = nomeSimples(escrito)
    if (temLogradouro(dito)) return false
    val comNumero = dito.any(Char::isDigit)
    return (comNumero && (HORA_DE_ENTREGA.containsMatchIn(dito) || ESPERA_DO_ENTREGADOR.containsMatchIn(dito))) ||
        PEDIDO_DE_MESA.containsMatchIn(dito) || RECADO_DE_PREPARO.containsMatchIn(dito) || INSTRUCAO_DE_ENTREGA.containsMatchIn(dito)
}

/** Troco com número sem indício de endereço: avisa na conferência sem habilitar o papel (dinheiro segue barrado em [guardavel]). */
internal fun trocoSemEndereco(escrito: String): Boolean {
    val dito = nomeSimples(escrito)
    return dito.any(Char::isDigit) && !temIndicioDeEndereco(dito) && TROCO_SEM_ENDERECO.containsMatchIn(dito)
}

/** Saúde ou restrição com número, mesmo sem duas palavras com letra ("glicose 300", "pressao 16/10"). */
internal fun falaDeSaudeComNumero(escrito: String): Boolean =
    escrito.any(Char::isDigit) && CONTA_DE_ALGUEM.containsMatchIn(NOME_DO_LUGAR.replace(nomeSimples(escrito), " "))

/** Tem comida ou fala de alguém, mesmo com número ou lugar: "o hospital me proibiu de comer camarão", "meu filho de 5 anos não se dá com ovo". */
fun contaDeAlguem(escrito: String): Boolean = NOME_DO_LUGAR.replace(nomeSimples(escrito), " ").let { citaAlimento(it) || CONTA_DE_ALGUEM.containsMatchIn(it) }

private fun String.comAlergia(escrito: String) = if (ehFrase(escrito)) "$this ${TextosDaCasa.SE_FOR_ALERGIA}" else this

/** Na pergunta do endereço: quer a pergunta de antes. */
private val QUER_VOLTAR = setOf("voltar", "volta", "voltar para o bairro", "mudar o bairro", "mudar bairro", "bairro errado")

private val JA_E_ESCOLHER = setOf(Tela.CARRINHO, Tela.QUANTAS, Tela.IDADE)

private val ABERTA_OU_FECHADA = setOf("aberta", "abertas", "fechada", "fechadas")

/** "Frango?!", "frango? 🙏" e "frango?." também são pergunta: pontuação, espaço e desenho depois do "?" não contam. */
private fun terminaEmPergunta(escrito: String): Boolean = escrito.trimEnd { it != '?' && !it.isLetterOrDigit() }.endsWith('?')

/** Começos de pergunta que o robô não sabe responder. Lista própria: [ehPergunta] decide outras coisas. */
private val COMECO_SEM_RESPOSTA = Regex("^(serve|vem|leva|quantos|quantas|qual|quais|o que vem)\\b")
/** No endereço, "vem" e "leva" também começam nome de rua: sem "?", só com a segunda palavra de pergunta junto. */
private val PERGUNTA_CLARA = Regex("^(o que vem|(serve|vem|leva) (com|quant[oa]s?)|(quantos|quantas) [a-z]+|(qual|quais) (e|eh|sao|a|o|as|os))\\b")

/** "Alô?" chama, e não pergunta: segue contando como não entendido, e insistindo a casa é avisada. */
private val SO_CHAMA = Regex("^(?:alo+|oi+|ola|opa|ei+|e ai)[?!. ]*$")
private fun perguntaSemResposta(escrito: String): Boolean =
    escrito.any { it.isLetter() } && !SO_CHAMA.matches(nomeSimples(escrito)) && (terminaEmPergunta(escrito) || COMECO_SEM_RESPOSTA.containsMatchIn(nomeSimples(escrito)))

private val COMECO_TEM_OU_FAZ = Regex("^(tem como|tem|faz|fazem|a partir de quanto)\\b")
/** Com "tem" ou "faz" na frente, uma destas já diz que é pergunta, mesmo sem "?". */
private val PALAVRA_DE_VANTAGEM = Regex("\\b(promocao|promocoes|descontos?|combos?|gratis|cupom|cupons|mais barat[oa])\\b")

/** "Tem Tem" e "Vila Nova?" continuam sendo nome de bairro que não se achou. */
private fun perguntaNaListaDeBairros(escrito: String): Boolean = nomeSimples(escrito).let {
    COMECO_SEM_RESPOSTA.containsMatchIn(it) || PALAVRA_DE_VANTAGEM.containsMatchIn(it) || (COMECO_TEM_OU_FAZ.containsMatchIn(it) && terminaEmPergunta(escrito))
}

/** Com número é endereço: "Rua das Flores, sem número, ok?" e "Qual a Graça, 10" continuam sendo a rua. */
private fun perguntaNoEndereco(escrito: String): Boolean = escrito.none { it.isDigit() } && nomeSimples(escrito).let {
    COMECO_SEM_RESPOSTA.containsMatchIn(it) && (terminaEmPergunta(escrito) || PERGUNTA_CLARA.containsMatchIn(it)) ||
        COMECO_TEM_OU_FAZ.containsMatchIn(it) && (terminaEmPergunta(escrito) || PALAVRA_DE_VANTAGEM.containsMatchIn(it)) ||
        ehPerguntaSemInterrogacao(it) || (terminaEmPergunta(escrito) && !daUmLugar(escrito))
}

/** Palavras que não são ingrediente nem restrição alimentar: bloqueiam falsos positivos em "sem X" e "tirar/retirar X". */
private const val NAO_INGREDIENTE =
    "mais|problemas?|pressa|querer|duvidas?|falta|troco|juros|taxa|taxas|frete|entrega|entregas|retirada|retiradas|pedido|pedidos|" +
        "endereco|numero|chave|pix|cartao|cartoes|dinheiro|credito|debito|pagamento|valor|preco|desconto|promocao|cupom|" +
        "campainha|interfone|portao|porteiro|portaria|elevador|placa|complemento|cep|asfalto|nome|sinal|nota|recibo|comprovante|" +
        "ai|la|aqui|na|no|nas|nos|em|com|de|do|da|dos|das|pra|pro|para|hoje|agora|depois|antes|logo|ja|mesa|local|loja|casa|balcao|" +
        "os|as|um|uma|uns|umas|todo|toda|muito|muita|meus?|minhas?|ess[ea]s?|est[ea]s?"

/**
 * No passo do endereço, pergunta que pede para tirar/evitar ingrediente ou expressa restrição ("pode vir sem pimenta?",
 * "dá pra mandar sem cebola?", "pode tirar o alho?"): não pode cair no "não sei" e sumir. Perguntas sobre taxa, bairro,
 * retirada no local, dúvida ou cardápio ("tem alguma coisa sem molho?") ficam fora.
 */
private val PEDE_SEM_OU_TIRAR = Regex(
    "\\b(?:podem?|poderiam?|da (?:pra|para)|tem como|conseguem?|teria como) " +
        "(?:(?:me |nos )?(?:vir|mandar|fazer|preparar|ser|colocar|botar|por|entregar|enviar|trazer|deixar) )?" +
        "(?:sem (?:(?:o|a|os|as) )?(?!(?:$NAO_INGREDIENTE)\\b)[a-z]{2,}" +
        "|(?:(?:re)?tirar|nao (?:colocar|botar|por|mandar|usar)) (?:(?:o|a|os|as|um|uma|uns|umas|todo|toda|muito|muita|meus?|minhas?|ess[ea]s?|est[ea]s?) )?(?!(?:$NAO_INGREDIENTE)\\b)[a-z]{2,}" +
        "|(?:com )?pouc[oa] (?:sal|sodio|oleo|gordura|pimenta|tempero|alho|cebola|molho|acucar))" +
        "|\\bsem (?:(?:o|a|os|as) )?(?!(?:$NAO_INGREDIENTE)\\b)[a-z]{2,}(?: (?:e|ou) (?!(?:$NAO_INGREDIENTE)\\b)[a-z]{2,}){0,2} (?:pode|da|tem como)\\b",
)

fun perguntaDeRestricaoNoEndereco(escrito: String): Boolean {
    if (escrito.any(Char::isDigit) || TelasDoFechamento.pareceEndereco(escrito)) return false
    val dito = nomeSimples(escrito)
    return PEDE_SEM_OU_TIRAR.containsMatchIn(dito) || contaRestricao(dito) || ALGUEM_TEM.containsMatchIn(dito)
}

/** No resumo: palavras que não são resposta curta, pergunta, pagamento nem ordem sobre o pedido são um recado no lugar errado. */
private fun pareceRecado(escrito: String): Boolean {
    val dito = nomeSimples(escrito)
    return dito.any { it.isLetter() } && !terminaEmPergunta(escrito) && !perguntaSemResposta(escrito) && dito !in SEM_RECADO && dito !in NAO &&
        !dito.split(' ').all { it.trim(',', '.', '!') in SO_RESPOSTA } && !NAO_E_RECADO.containsMatchIn(dito) && !MUDA_ENDERECO_OU_PAGAMENTO.containsMatchIn(dito)
}

/** "Minha sogra não pode açúcar, qual não tem?": a pergunta fica sem resposta, mas a afirmação é da cozinha. "Tem glúten?" é pergunta pura. */
private fun afirmaEPergunta(escrito: String): Boolean = TRECHO_DITO.findAll(escrito).map { it.value.trim() }.any { ehFrase(it) && pareceRecado(it) && contaDeAlguem(it) }
private val TRECHO_DITO = Regex("[^?.!,;\\n]+\\??")

/** As linhas que hoje só mandam falar com a casa. */
private val SO_FALANDO_COM_A_CASA = setOf(TextosDaCasa.RECADO_OU_ALERGIA, TextosDaCasa.NAO_SEI, TextosDaCasa.NAO_SEI_ENDERECO, TelasDoFechamento.TEXTO_LONGO)

private val FALA_DE_SI = Regex("\\b(meus?|minhas?|tenho|sou|estou|to|nao|sem|nada)\\b")
private val SAUDE_DE_ALGUEM = Regex(
    "\\b(tenho(?! (que|de)\\b)|temos(?! que\\b)|sou|somos|tive|(nao|n) (pode|podem|posso|podemos)|por causa|medic[oa]s?|remedios?|doencas?|operad[oa]|operei|gravid\\w*|internad[oa]|alerg\\w*|(faz|fazem|fez) mal|hospital)\\b",
)
private val CUIDADO = Regex(
    "\\bsem (?!(?:mais|problemas?|pressa|querer|duvidas?|falta|troco|juros|taxa|fome|numero|chave|pix)\\b)\\w|\\b(?:bebes?|nenems?|criancas?|filh[oa]s?|net[oa]s?|idos[oa]s?|bichos?|insetos?|baratas?|moscas?|larvas?)\\b" +
        "|\\b(?:mastig|engol|engasg)\\w*|\\b(?:nao|n|so|ninguem) (?:(?:me|se) )?(?:come|comem|como|comemos|toma|tomam|tolera|digere|aguenta)\\b|\\b(?:evit|proib|vegan|vegetarian|cirurgi)\\w*|\\b(?:opera|operou|operar|dieta|pressao)\\b|\\bnada d[eao] (?!(?:mais|pix|troco|dinheiro|cartao|notas?)\\b)|\\bzero (?:acucar|lactose|gluten|sal)\\b",
)
/** Restrição, saúde, bicho, criança, "não posso" ou "sem": a frase vai ao papel mesmo que também cumprimente, pague ou troque um item. [dito] em [nomeSimples]. */
fun pedeCuidado(dito: String): Boolean = ALERGIA_DITA.containsMatchIn(dito) || falaDeRestricao(dito) || semOQueNaoESaude(if (falaSoDeDinheiro(dito, dito)) PARENTE.replace(dito, " ") else dito).let { SAUDE_DE_ALGUEM.containsMatchIn(it) || CUIDADO.containsMatchIn(it) }
/** "Meu filho já pagou", "minha filha leva a maquininha": só quando o parente é quem paga, e não quem come ou tem problema. */
private val PARENTE = Regex(
    "\\b(?:meus?|minhas?) (?:filh[oa]s?|net[oa]s?)(?= (?:(?:ja|vai|vao|esta|ta|que|tambem|so) ){0,2}(?:pag(?:ou|a|am|ar|ando)|fez|fizeram|faz(?:em)?|mand(?:ou|a|am)|envi(?:ou|a|am)|transferi(?:u|ram|r)?|pass(?:ou|a|am)|acert(?:ou|a|am)|lev(?:a|am|ou)|traz(?:em)?|trouxe|tem (?:pix|dinheiro|cartao|troco)))",
)
private fun semOQueNaoESaude(dito: String): String = NAO_E_SAUDE.replace(TEM_COMO_PAGAR.replace(dito, " "), " ")
/** "Sou a Ana", "tenho pressa", "não posso esperar", "veio sem talher", "pra minha filha" e mais nada: as mesmas palavras de uma restrição, sem nenhuma. */
private val NAO_E_SAUDE = Regex(
    "\\bsou (?=(?:o|a|eu|d[aeo]|aqui)\\b)|\\b(?:tenho|temos|tive) (?:(?:(?:o|os|um|uma|muita|so|mais) )*(?:fome|pressa|comprovantes?|duvidas?|pergunta|certeza|vontade|preferencia)\\b)" +
        "|\\b(?:nao|n) (?:posso|podemos|pode) (?:(?:esperar|sair|ir|demorar|atrasar|atender|descer|buscar|falar|receber|ficar)\\b)" +
        "|\\b(?:veio|vieram|chegou|chegaram|ta|tava|esta|estava|mandaram|entregaram)(?: \\w+){0,2} sem \\w+" +
        "|\\b(?:pra|para|pro|d[oa]) (?:(?:o|a|os|as) )?(?:meus?|minhas?|nossos?|nossas?) (?:filh[oa]s?|net[oa]s?)(?=\\W*$| ?[,.;!]| (?:veio|chegou|ta|esta|estava|nao veio|nao chegou)\\b)",
)
/** "Minha sogra tem crohn" e "minha esposa tá com gota" contam de alguém. Objetos/lugares comuns e "Tem marmita?" ficam fora. */
private val ALGUEM_TEM = Regex(
    "\\b(?:meus?|minhas?|noss[oa]s?) (?!(?:pedido|endereco|nome|numero|bairro|cartao|pix|" +
        "entrega|rua|avenida|casa|portao|porta|interfone|campainha|celular|telefone|" +
        "marmita|marmitex|comida|pizza|lanche|bebida|prato|troco|dinheiro|nota|pagamento|" +
        "maquininha|banco|app|aplicativo|internet|sinal|carro|moto|trabalho|servico|obra)s?\\b)\\w+ (?:\\w+ ){0,2}(?:tem|tinha|teve|(?:es)?ta(?:va)? com)\\b",
)
private val DEIXA_EM = Regex("\\bdeix(?:a|e|ar|em) (?:(?:la|ai) )?(?:n[ao]|com [oa]) (?!pix\\b|cartao|dinheiro|credito|debito|maquin|conta\\b)\\w+")
/** "Pago em dinheiro, manda pouco": instrução de quantidade para a cozinha, diferente de "espera um pouco" ou "pago um pouco no pix". */
private val MANDA_POUCO = Regex(
    "\\b(?:mand(?:a|ar|e|em)|coloc(?:a|ar|ue|uem)|po(?:e|r|nha|nham)|bot(?:a|ar|e|em)|traz(?:er)?|trag(?:a|am)) (?:um )?pou(?:co|ca|cos|cas|quinh[oa]s?)\\b",
)
/** "Já paguei, estou na porta", "espera na porta": aviso operacional na porta, diferente de "pago na porta". */
private val NA_PORTA_OPERACIONAL = Regex(
    "\\b(?:estou|to|tou|esper(?:a|ando|e|em)|aguard(?:o|ando|a|e|em)|cheguei|fica|fico|chama|toca) (?:(?:la|ai|aqui) )?na porta\\b",
)
/** "Chegou sem o refri" é [queixa] do que já veio, e não um jeito de preparar o próximo. Com outro trecho que ninguém entende ("minha vó tem refluxo"), a frase é da cozinha. */
fun soFalaDoQueVeio(escrito: String, loja: LojaNoTurno, queixa: (String) -> Boolean): Boolean {
    val doQueVeio = { trecho: String -> VEIO_SEM.containsMatchIn(nomeSimples(trecho)) || queixa(trecho) }
    return doQueVeio(escrito) && !pedeCuidado(nomeSimples(escrito)) && !ALGUEM_TEM.containsMatchIn(nomeSimples(escrito)) && escrito.split(PONTUACAO).none { !doQueVeio(it) && !Fechador(loja, null).todasConhecidas(it) }
}
private val VEIO_SEM = Regex("\\b(?:veio|vieram|chegou|chegaram|mandaram|entregaram)(?: \\w+){0,2} sem \\w+")
/** [SO_TIRA] no texto como ele escreveu, com acento e maiúscula. */
private val TIRA_ESCRITO = Regex("\\bsem \\p{L}+", RegexOption.IGNORE_CASE)
private val NOME_DA_LISTA = Regex("\\b\\p{Lu}\\p{L}*(?: \\d+)?:")
private val PONTUACAO = Regex("[.,;!\n]+")
/** Com maiúscula é nome: "sou a Ana". "Sou a hipertensa do 302" continua contando alguma coisa. */
private val SOU_FULANO = Regex("\\b[Ss]ou (?:o |a )?\\p{Lu}\\p{L}+")

/** No fim do trecho que também fala de dinheiro: a cozinha não conclui que está pago, e a casa sabe que tem de olhar. O texto dele nunca é cortado. */
const val PAGAMENTO_A_CONFERIR = "(pagamento: a casa confere)"
private const val PAGAMENTO_DO_OUTRO = "(pagamento: era do outro pedido)"
internal val MARCA_DO_PAGAMENTO = Regex(" ?\\((?:pagamento: a casa confere|pagamento: era do outro pedido)\\)")
/** A frase inteira, com a marca se fala de dinheiro. O "; " dele vira ", ": a marca vale para o trecho, e a frase é um só. */
fun paraOPapel(escrito: String): String =
    if (PAGAMENTO_A_CONFERIR in escrito || !falaSoDeDinheiro(escrito, nomeSimples(escrito))) escrito else "${escrito.replace(PONTO_E_VIRGULA, ", ")} $PAGAMENTO_A_CONFERIR"
private val PONTO_E_VIRGULA = Regex(" ?; ?")
/** Fala de dinheiro ou de restrição, e a cozinha precisa ler: a resposta pronta do pagamento não pode calar isso. */
fun temParaOPapel(escrito: String, loja: LojaNoTurno): Boolean = nomeSimples(escrito).let { pedeCuidado(it) || (falaSoDeDinheiro(escrito, it) && !Fechador(loja, null).todasConhecidas(escrito)) }
/** O que cabe junto de [ALERGIA_INCOMPLETA]. A marca do dinheiro nunca fica de fora: o recado cortado vira um trecho só, com ela no fim. */
private fun cortadoComMarca(tudo: String): String {
    val marca = if (PAGAMENTO_A_CONFERIR in tudo) " $PAGAMENTO_A_CONFERIR" else MARCA_DO_PAGAMENTO.find(tudo)?.value.orEmpty()
    val texto = if (marca.isEmpty()) tudo else MARCA_DO_PAGAMENTO.replace(tudo, "").replace("; ", ", ")
    return texto.take(MAX_SAUDE - ALERGIA_INCOMPLETA.length - 1 - marca.length).trimEnd(' ', ';', ',') + marca
}
/** Restrição ou saúde além de "sem cebola" e "sem salada", que quem pede por escrito já lê no resumo. */
fun contaRestricao(dito: String): Boolean = pedeCuidado(SO_TIRA.replace(dito, " "))
/** Restrição ou saúde contada de si ou de outra pessoa ("minha vó tem crohn"), fora "sem cebola". */
fun contaSaudeOuRestricao(dito: String): Boolean = contaRestricao(dito) || ALGUEM_TEM.containsMatchIn(dito)
/** Na observação, frase com restrição/saúde ou azia: nunca é descartada ao vir junto de troco ou outra data. */
fun temRestricaoNaObservacao(escrito: String): Boolean = nomeSimples(escrito).let { contaSaudeOuRestricao(it) || tiraPorAzia(it) }
private val SO_TIRA = Regex("\\bsem (?!(?:lactose|gluten|acucar|sal|leite|ovo|trigo|amendoim|camarao)\\b)\\w+")
/** "Tenho só dinheiro" e "não posso pagar no pix" não são da saúde de ninguém. */
private val TEM_COMO_PAGAR = Regex("\\b(?:tenho|temos|tive|sou|posso|pode|podem|podemos)(?: \\w+){0,2} (?:pix|dinheiro|cartao|troco|trocado|notas?|reais|pagar|parcelar|dividir|rachar|conta)\\b")
/** Reparte a conta, sem dizer a forma: "racha a conta", "parcela em 3x". Sem dizer que é a conta ("divide em duas embalagens"), é da cozinha. */
private val REPARTE_A_CONTA = Regex(
    "\\bparcel\\w*|\\b(?:divi[dr]\\w*|rach\\w*|part(?:e|ir|imos))(?: (?:em|no|na|o|a|os|as|pra|por|entre|meu|minha|nossa|tudo|isso|dois|duas|tres|\\d+))* (?:contas?|valor|total|pagamentos?|cartao|cartoes|pix)\\b" +
        "|\\b(?:com|sem) juros\\b",
)
/** Maquininha, devolução, cobrança e valor que não bateu: a cozinha não faz nada com isto, e no papel pareceria outra forma de pagar. */
private val FALA_DO_DINHEIRO = Regex(
    "\\b(?:maquininhas?|picpay|grana|estorn\\w*|reembols\\w*|ressarc\\w*|devolu\\w*|debit\\w*|cobr(?:a|ar|ou|aram|ando|ad[oa]|anca\\w*)|de volta)\\b" +
        "|\\bdevolv\\w*\\b(?! (?:[ao]s? |minhas? |meus? )?(?:vasilh|pote|marmit|travess|tupper|garraf|casco))|\\b(?:o|do|meu|pelo) banco\\b(?! d[aeo] )" +
        "|\\b(?:dei|deram|voltou|voltaram|passou|passaram|tiraram|tirou|sairam|saiu|era|eram|foi) (?:r\\$ ?)?\\d{2,}(?:[.,]\\d{2})?(?= (?:reais|real|contos?|pila|e|mas|d[ao])\\b|[ ,.;!]*$)",
)
/** "A chave tá dando erro", "mandei pra chave errada", "já mandei, manda a chave de novo": pagamento feito, ou que falhou. "A chave do portão" é da entrega. */
fun chaveQueFalhou(texto: String): Boolean = semOQueJaFez(texto).let {
    dizChavePix(texto) && !CHAVE_DE_ABRIR.containsMatchIn(it) && (FALHOU.containsMatchIn(it) || (PEDE_OUTRA.containsMatchIn(it) && (dizQuePagou(it) || JA_MANDOU.containsMatchIn(it))))
}
private val PEDE_OUTRA = Regex("\\b(?:manda|mande|mandar|passa|passe|passar|envia|envie|enviar|qual|cade|outra|sumiu|de novo|novamente)\\b")
private val CHAVE_DE_ABRIR = Regex("\\b(?:portao|porta|portaria|porteiro|vizinh[oa]|casa|predio|condominio|sindic[oa]|zelador\\w*|caixinha|cadeado|carro|moto|interfone)\\b")
private val FALHOU = Regex("\\b(?:erro|errad[oa]|errei|invalid[oa]|recusad[oa]|nao (?:\\w+ )?(?:funciona|funcionou|existe|deu|da|vai|foi|aceita|aceitou|encontra|encontrou|acha|achou|passa|passou|entra|entrou|pega|pegou|abre|abriu))\\b")
/** "Já mandei", sem dizer o quê: junto da chave, é o dinheiro. */
private val JA_MANDOU = Regex("\\bja (?:mandei|fiz|enviei|transferi|passei)\\b(?! (?:o|a|os|as|um|uma|meu|minha|tudo)\\b)")
private fun falaSoDeDinheiro(escrito: String, dito: String): Boolean = FALA_DO_DINHEIRO.containsMatchIn(dito) || chaveQueFalhou(escrito) || falaDePagar(dito) || falaEmPagar(dito) || dizQuePagou(dito) || citaTroco(escrito) ||
    pedeAChavePix(escrito) || repartePagamento(escrito) || REPARTE_A_CONTA.containsMatchIn(dito)
/** Expressões fixas de pagamento ("manda a chave de novo", "cobraram a taxa e eu fui buscar", "vou pagar daqui a pouco") que não são recado. */
private val SEM_RECADO_NO_PAGAMENTO = Regex("\\b(?:de novo|fui buscar|daqui a pouco)\\b")
private fun semOPagamento(dito: String): String = listOf(FALA_DO_DINHEIRO, FALA_DE_PAGAR, REPARTE_A_CONTA, FALA_EM_PAGAR, VALOR_POR_EXTENSO, SEM_RECADO_NO_PAGAMENTO).fold(PARENTE.replace(dito, " ")) { resto, fala -> fala.replace(resto, " ") }
private const val QUANTAS_PEDE = "(?:uma?|dois|duas|tres|quatro|cinco|\\d{1,2}|outr[oa])"
/** A frase inteira só diz quantas: "são duas", "não, são 2", "me vê mais uma". */
private val SO_QUANTAS = Regex("(?:(?:nao|opa|alias|errei|na verdade)\\W+)*(?:sao|eram?|(?:eu )?(?:quero|queria)|me ve|manda|coloca|poe|bota|mais)(?: (?:mais|so))? (?:uma?|dois|duas|tres|quatro|cinco|seis)(?: (?:mais|por favor|pf|pfv))*|(?:(?:nao|opa|alias|errei|na verdade)\\W+)*(?:sao|eram|(?:eu )?(?:quero|queria)|me ve|mais)(?: (?:mais|so))? \\d(?!\\d)(?: (?:mais|por favor|pf|pfv))*")
/** "Troca o número pra 45", "na verdade é no segundo": na hora da rua, é o número ou o andar da casa. */
private val CORRIGE_O_LUGAR = Regex("\\bnumero\\b|\\b(?:n|nº|e|eh|era) (?:o )?\\d|\\bn[oa] (?:\\d|(?:primeir|segund|terceir|ultim)[oa]\\b)")
private val LARGOU_O_PEDIDO = Regex("(?:(?:ah|nao|entao|ok)\\W+)*(?:(?:nao|n) quero mais(?: nada| pedir| (?:o )?pedido)?|deixa (?:pra|para) la|deixa quieto|esquece(?: isso| tudo)?|(?:nao|n) vou querer mais)(?:\\W+(?:nao|por favor|obrigad[oa]))*")
private val UMAS_QUANTAS = Regex("\\b(?:dois|duas|tres|quatro|cinco|\\d{1,2})\\b")
private val TAMANHO_OU_ORDEM = Regex("\\b(grandes?|pequen[oa]s?|medi[oa]s?|primeir[oa]|segund[oa]|terceir[oa]|ultim[oa]|outr[oa])\\b")
private val PEDE_MAIS_UM = Regex("\\b(?:poe|ponha|bota|bote|coloca|coloque|acrescent\\w+|adicion\\w+|inclu\\w+|som[ae]|aument\\w+|mand[ae]|traz|traga|quero|queria|vou querer|mais|faltou)(?: (?:mais|tambem|ai))* $QUANTAS_PEDE (?:(?:mais|outr[oa]) )?")
private val SO_TAMANHO = Regex("\\b(?:grandes?|pequen[oa]s?|medi[oa]s?)\\b")
private val MEDIDA_DE_COZINHA = Regex("\\b(pouc[oa]|pouquinho|colher\\w*|pedac\\w*|fatia\\w*|pitada|sache\\w*|copos?|copinhos?|pratinhos?|guardanap\\w*|garfinhos?|faquinhas?|descartave(?:l|is)|talher\\w*)\\b")
private val TIRA_UM = Regex("\\b(?:(?:re)?tir(?:a|ar|e|em)|remov(?:e|er|a|am)|esquec(?:e|er|a)|cancel(?:a|ar|e|em)|apag(?:a|ar|ue)|exclu(?:i|ir|a)|nao quero(?: mais)?|menos|deixa so|fica so|so quero|quero so) (?:mais )?(?:os?|as?|uma?|ess[ae]s?|aquel[ae]s?|\\d{1,2}) ")
private val TROCA_UM = Regex("\\b(?:troc(?:a|ar|ando|aria|ue|uem)|substitu\\w+|mud(?:a|ar|e|em) (?:pra|para|por)|em vez d[eao]|ao inves d[eao]|no lugar d[eao]|na verdade (?:eu )?(?:quero|queria|era|e)|me enganei|errei|escolhi errado|era pra ser)\\b")
private val TAMANHO_DITO = Regex("\\btamanhos?\\b|\\b(?:pra|para|pro|o|a|os|as|e|eh|um|uma|duas|dois|tres|quatro|\\d+) (?:p|m|g|gg)\\b")
private val DO_PREPARO = Regex("\\b(?:pouc\\w*|pouquinh\\w*|bastante|separad\\w*|(?:por|em) cima|por baixo|a parte|bem|picad\\w*|picadinh\\w*|cortad\\w*|garfos?|facas?|colher(?:es)?|talher(?:es)?|guardanapos?|canudos?|palitos?)\\b")
private val MUDA_O_TANTO = Regex("\\b(?:mud(?:a|ar|e|em|ando|aria)|troc(?:a|ar|ando|aria|ue|uem)|alter(?:a|ar|e|em)|pass(?:a|ar|e) (?:pra|para|pro)|aument\\w+|diminu\\w+|acrescent\\w+|adicion\\w+|na verdade)\\b")
private val OUTRA_IGUAL = Regex("\\b(?:poe|ponha|bota|bote|coloca|coloque|mand[ae]|traz|traga|quero|queria|inclu\\w+|faz|faca|mais)(?: mais)? (?:outr[oa]s?|uma?|duas|dois|tres|\\d+) (?:igual|iguais|dess[ae]s?|dest[ae]s?|d[ao] mesm[ao]|repetid[ao]s?)\\b")
/** De quem escreve o pedido, sem contar nada à cozinha. No singular de [palavras], como [DA_TROCA]. */
private val DE_QUEM_PEDE = (
    "ve vejo ver meia uns umas duzia par lata garrafa litro galera turma pessoal familia nos viagem levar comer almoco almocar janta jantar lanche hoje agora cada completo completa normal inteira inteiro metade promocao desconto combo " +
        "borda maior menor fui nada ainda aqui ai vc vcs voce gente todo mundo casa marmitex marmita quentinha entrega entregar retirar buscar amanha cedo sempre favor somo"
    ).split(' ').toSet()
/** As palavras de quem troca, no singular de [palavras]. */
private val DA_TROCA = (
    "troca trocar troque trocando trocaria muda mudar mude mudando mudaria altera alterar altere substitui substituir passa passar passe aumenta aumentar aumente aumentando diminui diminuir diminua acrescenta acrescentar acrescente " +
        "adiciona adicionar adicione inclui incluir inclua coloca colocar coloque bota botar bote poe por ponha traz traga soma some tira tirar tire retira retirar retire remove remover esquece esquecer cancela cancelar apaga apagar exclui excluir deixa deixar " +
        "fica ficar faz faca vez inves lugar verdade era eram ser sao somos errei enganei escolhi errado pelo pela com tamanho igual iguais desse dessa deste desta essa passado passada mal assado assada frito frita grelhado grelhada repetida repetido ao aos no na em tambem eh gostaria unidade"
    ).split(' ').map { if (it.endsWith("oes")) it.dropLast(3) + "ao" else it.removeSuffix("s") }.toSet()
private val QUER_PARAR = Regex(
    "\\b(?:cancel|desist)\\w*|\\b(?:apag|esquec|limp|zer|exclu)\\w* (?:tudo|(?:o |meu )?(?:pedido|carrinho))\\b|^(?:nao|n) (?:quero|vou querer) mais(?: nada| pedir| (?:o )?pedido)?\\W*$|\\bcomecar (?:tudo )?de novo\\b",
)
/** "Quero pizza" e logo "de calabresa": é o resto da escolha, e não um recado. Sem "da", que pode ser "dá gastura". */
private val SO_O_SABOR = Regex("(de|do|dos|das) [^ ]+")
private val DIZ_ONDE = Regex("\\b(mor[aoe]\\w*|fic[ao]|ficamos|entreg\\w*|busc\\w*|retir\\w*|lev(?:a|ar|em)|bairro|endereco|numero|complemento|errad[oa]|cert[oa]|corrig\\w*|falt\\w*)\\b")
private val VALOR_POR_EXTENSO = Regex("\\b(cinco|dez|vinte|trinta|quarenta|cinquenta|cem|cento|duzentos|contos?|pilas?|exato|certinho)\\b")
private val NEGA = setOf("sem", "nao", "zero", "livre")
/** Palavras que só escolhem, cumprimentam ou respondem. Frase feita só delas não conta nada: "quero aquele", "pode ser esse mesmo", "só um minuto". */
private val SO_ESCOLHA = (
    "sim nao n s ok okay quero queria querer vou esse essa este esta isso isto aquele aquela aquilo ai la aqui de do da dos das o a os as um uma uns umas dois duas tres quatro cinco seis sete oito nove dez " +
        "primeiro primeira segundo segunda terceiro terceira ultimo ultima cima baixo meio mesmo mesma outro outra mais menos so pode podem ser pra para pro por favor pf pfv mim eu me e ou que q numero opcao item " +
        "entao ta to bom boa bem tudo td certo certa beleza blz oi oie ola opa dia tarde noite nada sei qual igual vez seguir segue continuar proximo proxima voltar volta sair menu pronto fechar fecha confirma confirmar " +
        "confirmo mandar manda enviar envia pedido meu minha finalizar finaliza obrigado obrigada valeu vlw ja agora calma espera perai pera moca moco viu ne gente amigo amiga p m g gg pequeno pequena medio media grande " +
        "minuto minutinho pouco pouquinho sempre ontem hoje kkk kkkk rs rsrs"
    ).split(' ').map { if (it.endsWith("oes")) it.dropLast(3) + "ao" else it.removeSuffix("s") }.toSet()
private val SO_RESPOSTA = setOf(
    "oi", "ola", "opa", "bom", "boa", "dia", "tarde", "noite", "ok", "okay", "obrigado", "obrigada", "obg", "brigado", "brigada", "valeu", "vlw", "blz",
    "beleza", "certo", "ta", "show", "joia", "pronto", "isso", "sim", "nao", "muito", "voltar", "volta",
)
private const val COMECO_DE_PERGUNTA = "^(quanto|qual|quais|que horas|onde|como|demora|vai demorar|cade|tem(?! (que|q|de) )|voces|vcs)\\b"
private val COMECA_PERGUNTANDO = Regex(COMECO_DE_PERGUNTA)
private val NAO_E_RECADO = Regex("\\b(cancel\\w*|desist\\w*|pix|dinheiro|cartao|credito|debito)\\b|$COMECO_DE_PERGUNTA")

/** "Quero mais uma coca" como recado não entra na conta: é a tela de mudar o pedido. Vale o que vem depois da quantidade. */
private val PEDE_MAIS = Regex(
    "^(?:(?:eu )?(?:quero|queria|vou querer|gostaria de|me ve|manda|mandem|traz|adiciona|adicionar|acrescenta|acrescentar|inclui|incluir|poe|bota|coloca)" +
        "(?: (?:adicionar|acrescentar|pedir))?(?: mais)?|mais) (?:uma?|dois|duas|tres|quatro|cinco|\\d{1,2}) ",
)
private val PEDE_PARA_TIRAR = Regex("^(?:tira|tirar|remove|remover|retira|retirar|cancela|cancelar) (?:a|o|uma?|essa|esse) ")
private val MEXE_NO_PEDIDO = Regex(
    "^((eu )?(quero|queria|preciso|posso|vou|gostaria de) )?(mudar|trocar|alterar|editar|adicionar|acrescentar|incluir)( (no|o|meu))* pedido\\b",
)
/** Comida que toda casa entende, além do que está no cardápio dela. */
private val SEMPRE_ITEM = listOf("marmita", "pizza", "coca", "refri", "refrigerante")
private val NAO_E_PALAVRA = Regex("[^a-z0-9]+")

/**
 * [dito] já em [nomeSimples]. "Manda um limão" e "tira o feijão" são recado. Para pôr, vale o que nomeia um item ou uma categoria desta casa
 * (o nome inteiro, no singular ou no plural) ou uma das comidas de [SEMPRE_ITEM]; para tirar, só o que já está no carrinho.
 */
private fun mudaOPedido(dito: String, cardapio: CardapioDaCasa, carrinho: List<LinhaDoCarrinho>): Boolean {
    val frase = dito.removePrefix("e ")
    if (MEXE_NO_PEDIDO.containsMatchIn(frase)) return true
    PEDE_MAIS.find(frase)?.let { achado ->
        val resto = palavras(frase.substring(achado.range.last + 1))
        return nomesDeItem(cardapio).any { resto.take(it.size) == it }
    }
    val achado = PEDE_PARA_TIRAR.find(frase) ?: return false
    val resto = palavras(frase.substring(achado.range.last + 1))
    val noCarrinho = carrinho.flatMap { linha ->
        val item = cardapio.itens.firstOrNull { it.id == linha.itemId }
        listOfNotNull(linha.retrato.nome, item?.nome, cardapio.categorias.firstOrNull { it.id == item?.categoriaId }?.nome)
    }.map { palavras(nomeSimples(it)) }.filter { it.isNotEmpty() }
    return noCarrinho.any { resto.take(it.size) == it } ||
        SEMPRE_ITEM.any { comida -> resto.firstOrNull() == comida && noCarrinho.any { nome -> nome.any { it.startsWith(comida) } } }
}

/** A frase dá uma ordem que o recado não cumpre: "quero mais uma marmita", "muda pra pix", "entregar amanhã". Guardada, a cozinha leria e ninguém cobraria. */
fun daUmaOrdem(p: Pedido, escrito: String, cardapio: CardapioDaCasa): Boolean = nomeSimples(escrito).let { dito ->
    MUDA_ENDERECO_OU_PAGAMENTO.containsMatchIn(dito) || pedeParaOutroDia(escrito) ||
        // A ordem pode vir depois: "a de ontem me fez mal, quero mais uma marmita".
        (dito != nomeSimples(p.fraseDoComeco) && dito.replace(" e ", ", ").split(FIM_DE_TRECHO).any { mudaOPedido(it.trim(), cardapio, p.montagem.carrinho) })
}

private fun palavras(texto: String): List<String> =
    texto.split(NAO_E_PALAVRA).filter { it.isNotEmpty() }.map { if (it.endsWith("oes")) it.dropLast(3) + "ao" else it.removeSuffix("s") }

private fun nomesDeItem(cardapio: CardapioDaCasa): List<List<String>> =
    (cardapio.itens.filter { it.ativo }.map { it.nome } + cardapio.categorias.filter { it.ativa }.map { it.nome } + SEMPRE_ITEM)
        .map { palavras(nomeSimples(it)) }.filter { it.isNotEmpty() }

private val QUANTIDADE_DITA = Regex("\\d{1,2}|um|uma|doi|dois|dua|duas|tre|tres|quatro|cinco")
private val FIM_DE_TRECHO = Regex("[,.;!\\n]+ *")

/** "2 marmitas", "uma marmita e 2 cocas": quantidade e nome de item, e mais nada. */
private fun soQuantidadeEItem(dito: String, cardapio: CardapioDaCasa): Boolean {
    val nomes = nomesDeItem(cardapio).sortedByDescending { it.size }
    var resto = palavras(dito)
    do {
        if (resto.firstOrNull()?.let { QUANTIDADE_DITA.matches(it) } != true) return false
        resto = resto.drop(1)
        val nome = nomes.firstOrNull { resto.take(it.size) == it } ?: return false
        resto = resto.drop(nome.size)
        if (resto.firstOrNull() == "e") resto = resto.drop(1)
    } while (resto.isNotEmpty())
    return true
}
private val QUER_FECHAR = Regex(
    "((sim|ok|entao|isso)[,.!]? )?(pode (mandar|fechar|enviar|confirmar|finalizar)|isso mesmo|isso ai|tudo certo|(ta|esta) tudo certo|perfeito|fechado|fechou|correto" +
        "|ok|blz|beleza|pode ser|certinho|(ta|esta) certo|pode fazer|manda ver|bora|e isso|show" +
        "|(confirma|finaliza|finalizar|manda)( ai)?)( (sim|por favor|pf))?",
)
private const val JUNTO_DE_FECHAR = "(?:sim|ok|okay|entao|isso|beleza|blz|certo|joia|ja|ai|agora|(?:o |meu |o meu )?pedido|por favor|pf|pfv|moc[ao]|obrigad[oa]|valeu|e)"
private val FECHOU_E_MAIS_NADA = Regex(
    "(?:$JUNTO_DE_FECHAR[ ,.!]+){0,4}(?:(?:${QUER_FECHAR.pattern}|confirmad[oa]|fechad[oa]|pode(?:m)? (?:ja )?(?:preparar|separar|liberar|seguir|despachar|entregar|trazer|mandar ver)|prepara)(?:[ ,.!]+$JUNTO_DE_FECHAR){0,4}[ ,.!]*){1,3}",
)
/** "Confirmado, pode fazer", "fechou então": a frase inteira é de quem acha que já confirmou. "Pode fazer sem cebola" traz um recado. [dito] em [nomeSimples]. */
private fun achaQueFechou(dito: String): Boolean = QUER_FECHAR.matches(dito) || (dito.length <= 80 && FECHOU_E_MAIS_NADA.matches(dito))

private val QUER_DESISTIR = Regex("(eu )?((quero|queria|vou|preciso|pode|podem|gostaria de) )?(cancelar|cancela|desistir|desisto|desisti)( (o |meu |do )?pedido| tudo)?( por favor| pf| pfv)?")
private val MUDA_ENDERECO_OU_PAGAMENTO = Regex(
    "\\b(err(ei|amos) (o |a |no |na |meu |minha )?(endereco|rua|bairro|numero)|endereco ((esta|ta|ficou|foi|saiu) )?(errado|novo e|novo eh|certo e)" +
        "|(muda|mudar|mude|troca|trocar|troque|alterar|altera|corrigir|corrige) (o |a |de |meu |minha )?(endereco|bairro|pagamento|forma de pagamento)" +
        "|(muda|mudar|troca|trocar) (o pagamento )?(pra|para|no|em) (o )?(pix|cartao|dinheiro))\\b",
)

private val MUDA_O_PAGAMENTO = Regex("pagamento|pix|cartao|dinheiro")
private val VOU_PAGAR_COM = Regex("(e )?(eu )?(vou pagar|quero pagar|vou passar|pago) (com |no |em )?(o )?(pix|cartao|credito|debito|dinheiro|especie)( por favor)?")
/** "Vou pagar com 100", "levo 100": só quando a frase é só isso. */
private val PAGO_COM = Regex(
    "(?:eu )?(?:vou pagar|vou levar|pago|levo) (?:com )?(?:uma )?(?:nota de )?((?:r\\$ ?)?[0-9](?:[0-9.,]*[0-9])?)(?: ?reais)?(?:,? (?:por favor|pf|pfv))?",
    RegexOption.IGNORE_CASE,
)
private fun semPontoFinal(escrito: String) = escrito.trim().trimEnd('.', '!', ' ')
private val FALA_DE_TROCO = Regex("\\btrocos?\\b|^nota de (r\\$ ?)?[0-9]")
private val SEM_TROCO_ESCRITO = setOf("sem troco", "nao precisa de troco", "nao preciso de troco", "nao quero troco")
/** "Troco pra 100", "preciso de troco para R$ 100,00", "nota de 50". */
private const val PEDIDO_DE_TROCO = "(?:(?:(?:é|e) )?(?:(?:preciso|precisa|vou precisar)(?: de)? |(?:manda|mandar|traz|trazer|leva|levar) )?(?:o )?troco (?:para|pra|p/) ?(?:uma )?(?:nota de )?|nota de )" +
    "((?:r\\$ ?)?[0-9](?:[0-9.,]*[0-9])?)(?: ?reais)?(?:,? (?:por favor|pf|pfv))?"
/**
 * Vírgula, ponto ou linha nova entre o recado e o troco. Cada letra só cabe numa das partes: quando a linha nova cabia em três, 800 linhas em
 * branco levavam 17 segundos. Os `(?<!` fazem uma fileira de espaços ou de "!!!!" contar uma vez, e não uma por letra.
 */
private const val ENTRE_TROCO_E_RECADO = "(?<!.\\s)(?:(?:\\s*(?<!.[,;.!])[,;.!](?:[,;.!\\n]*[,;.!])?\\s*|[^\\S\\n]*\\n\\s*)(?:e )?|\\s+e\\s+)"
private const val SEM_TROCO_DITO = "(?:sem troco|n[aã]o (?:precisa|preciso|quero) (?:de )?troco)"
private val SEM_TROCO_NA_FRASE = Regex(SEM_TROCO_DITO, RegexOption.IGNORE_CASE)
private val SO_TROCO = Regex(PEDIDO_DE_TROCO, RegexOption.IGNORE_CASE)
private val TROCO_NO_FIM = Regex("(.+?)$ENTRE_TROCO_E_RECADO(?:$PEDIDO_DE_TROCO|$SEM_TROCO_DITO)", RegexOption.IGNORE_CASE)
private val TROCO_NO_COMECO = Regex("(?:$PEDIDO_DE_TROCO|$SEM_TROCO_DITO)$ENTRE_TROCO_E_RECADO(.+)", RegexOption.IGNORE_CASE)

/** Entrou na observação e desistiu: "OBS: não" só confundiria a cozinha. */
private val SEM_RECADO = setOf("nao quero mais", "voltar", "volta", "nao", "nada", "nenhuma", "nenhum", "sem observacao", "nao quero", "nao precisa", "nao tenho", "deixa", "deixa pra la", "esquece",
    "nao obrigado", "nao obrigada", "nao, obrigado", "nao, obrigada", "so isso", "ok", "nada nao", "ta bom", "beleza", "sim", "pode ser")

fun citaTroco(texto: String): Boolean = FALA_DE_TROCO.containsMatchIn(nomeSimples(texto))

/** O troco dito na mesma frase de outra coisa, aplicado ao pedido, e o que sobra dela. `null`: não dá para ter certeza. */
fun trocoJuntoDe(p: Pedido, texto: String, loja: LojaNoTurno): Pair<Pedido, String>? =
    Fechador(loja, null).trocoJunto(p, texto.replace(ESPACOS, " ").trim())

/** O recado novo entra junto do que já havia, e o repetido não entra de novo. `null`: passaria do limite. */
private fun somaRecado(antes: String, novo: String, limite: Int = limiteDoRecado("$antes; $novo")): String? {
    // A marca de corte não é trecho do recado: sai antes de qualquer conta e volta uma vez, no fim.
    if (ALERGIA_INCOMPLETA in antes) return somaRecado(semMarca(antes), novo, MAX_SAUDE - ALERGIA_INCOMPLETA.length - 1)?.let { "$it $ALERGIA_INCOMPLETA" }
    val dito = nomeSimples(novo)
    return when {
        antes.isEmpty() -> novo.takeIf { it.length <= limite }
        nomeSimples(antes) == dito || antes.split("; ").any { nomeSimples(it) == dito } -> antes
        else -> "$antes; $novo".takeIf { it.length <= limite }
    }
}

/** O recado que o cliente escreveu ou apagou: deixa de ser o que veio junto. */
private fun Pedido.comRecado(recado: String) =
    copy(observacao = recado, observacaoTrazida = "", comoVeio = if (recado.isNotEmpty() && temMaisEspaco) ComoVeio.COMPLETADA else ComoVeio.DO_ULTIMO)
/** O que veio de "Repetir" ou de uma alergia já pode ter passado de [MAX_RECADO]: ali o limite é o maior. */
private val Pedido.temMaisEspaco get() = observacao.isNotEmpty() && (observacao == observacaoTrazida || comoVeio == ComoVeio.COMPLETADA || observacao.length > MAX_RECADO)

/** [observacao] com o que ele escreveu agora. O aviso do resumo manda completar a que veio junto, e ela pode já ter até [MAX_SAUDE] letras. */
private fun Pedido.somado(escrito: String): String? =
    if (temMaisEspaco) somaRecado(observacao, escrito, MAX_SAUDE) else somaRecado(observacao, escrito)

/** Quantas letras ainda cabem junto do que já está anotado. A conta é a mesma de [somaRecado]. */
private fun Pedido.cabemMais(escrito: String): Int = when {
    ALERGIA_INCOMPLETA in observacao -> MAX_SAUDE - ALERGIA_INCOMPLETA.length - 1 - semMarca(observacao).length
    temMaisEspaco -> MAX_SAUDE - observacao.length
    else -> limiteDoRecado("$observacao; $escrito") - observacao.length
} - "; ".length - (escrito.split("; ").size - 1) // Cada quebra de linha dele vira "; ": se mandar em linhas de novo, o número dito ainda cabe.

/** [escrito] entra no recado de [p] sem passar do limite? */
fun cabeNoRecado(p: Pedido, escrito: String): Boolean = p.somado(escrito) != null

/** Recado que fala de saúde tem mais espaço: cortar alergia é o erro que não se desfaz. */
private fun limiteDoRecado(texto: String): Int = if (falaDeSaude(texto)) MAX_SAUDE else MAX_RECADO

/** Alergia dita com todas as letras, ou com uma trocada ("alegia", "alerjia"). "Alegria" não é. O texto já vem sem acento. Frase assim é afirmação mesmo com "?". */
val ALERGIA_DITA = Regex("\\b(h?al(er|e|r|re|el|err)[gj][iu][aoc]\\w*|intoleran\\w*|[cs]eliac\\w*|anafila\\w*|aplv)\\b")

private fun semMarca(recado: String): String = recado.replace(ALERGIA_INCOMPLETA, "").trimEnd(' ', ';', ',')

internal fun falaDeSaude(trecho: String): Boolean = nomeSimples(semMarca(trecho)).let { ALERGIA_DITA.containsMatchIn(it) || falaDeRestricao(it) || reageSempre(it) }

/**
 * O pedido novo de quem cancelou: os recados saem, e a alergia fica para o próximo. O trecho que fala dela fica inteiro, com a continuação
 * curta ("tenho alergia; camarão; amendoim", mas não "metade no pix") e com a lista comprida de comidas, que entra antes dela. Recado que já foi cortado também:
 * nele não dá mais para saber o que era de quem.
 */
fun Pedido.soComAAlergia(): Pedido {
    if (ALERGIA_INCOMPLETA in observacao) return Pedido(observacao = observacao)
    val trechos = observacao.split("; ")
    if (trechos.none(::falaDeSaude)) return Pedido()
    var emSaude = false
    val fica = trechos.filter { trecho ->
        emSaude = falaDeSaude(trecho) || (trecho.length > MAX_TEXTO && citaAlimento(nomeSimples(trecho))) || (emSaude && continuaALista(trecho) && !falaDePagar(nomeSimples(trecho)))
        emSaude
    }
    return Pedido(observacao = fica.joinToString("; "))
}

/** Até três palavras logo depois é a lista continuando: "alérgica a camarão, amendoim, leite". */
private fun continuaALista(trecho: String): Boolean = CONTINUA.containsMatchIn(nomeSimples(trecho)) || trecho.split(" ").size <= 3

/** O que não coube na observação: nada, parte do recado comum ou parte da própria alergia. */
enum class Corte { NADA, RECADO, ALERGIA }

/** Vai no fim da observação cortada, para a cozinha e o entregador também saberem. */
const val ALERGIA_INCOMPLETA = "(ALERGIA CORTADA, CONFIRMAR)"

/**
 * Alergia ou restrição dita com o pedido em montagem fica no recado, que a cozinha e o entregador leem. Até [MAX_SAUDE] letras nada é
 * cortado nem muda de lugar. Acima disso, o que fala de saúde ([ehDeSaude]) vai na frente, e qualquer corte fica marcado. Num recado já
 * cortado a ordem não se refaz: o que chega entra na frente. [complemento]: o texto todo é saúde, mesmo sem dizer ("e amendoim").
 * Complemento comprido entra depois da saúde já gravada, para o corte sair dele.
 */
fun comAlergia(p: Pedido, texto: String, ehDeSaude: (String) -> Boolean, complemento: Boolean = false): Pair<Pedido, Corte> {
    val novo = texto.replace(ESPACOS, " ").trim()
    val marcada = ALERGIA_INCOMPLETA in p.observacao
    val comprido = complemento && novo.length > MAX_TEXTO
    if (!(complemento && marcada && !comprido)) somaRecado(p.observacao, novo, MAX_SAUDE)?.let { return p.copy(observacao = it) to Corte.NADA }
    val antigos = semMarca(p.observacao).split("; ").filter { it.isNotEmpty() && nomeSimples(it) != nomeSimples(novo) }
    val doNovo = if (complemento) novo to "" else apartaSaude(novo, ehDeSaude)
    val gravados = antigos.map { apartaSaude(it, ehDeSaude) }
    val partes = if (comprido) gravados + doNovo else listOf(doNovo) + gravados
    val saude = partes.map { it.first }.filter { it.isNotEmpty() }.joinToString("; ")
    val emOrdem = when {
        marcada && comprido -> antigos + novo
        marcada -> listOf(doNovo.first) + antigos + doNovo.second
        comprido -> gravados.map { it.first } + novo + gravados.map { it.second }
        else -> listOf(saude) + partes.map { it.second }
    }
    val tudo = emOrdem.filter { it.isNotEmpty() }.joinToString("; ")
    if (!marcada && tudo.length <= MAX_SAUDE) return p.copy(observacao = tudo) to Corte.NADA
    val cabe = cortadoComMarca(tudo)
    return p.copy(observacao = "$cabe $ALERGIA_INCOMPLETA") to if (MARCA_DO_PAGAMENTO.replace(saude, "").length > MARCA_DO_PAGAMENTO.replace(cabe, "").length) Corte.ALERGIA else Corte.RECADO
}

/**
 * A observação do último pedido entra junto da desta conversa, sem repetir trecho. Ela vem inteira, e ninguém decide o que nela importa: quem
 * confere é o cliente, no resumo. Só quando as duas não cabem é que o que fala de saúde e o que ele escreveu agora vão na frente, com o corte
 * marcado; repetir de novo não refaz esse corte. Sem observação no último pedido, a desta conversa fica como está, e o resumo diz isso.
 */
private fun Pedido.comADoUltimo(doUltimo: String): Pedido {
    val antiga = doUltimo.replace(PAGAMENTO_A_CONFERIR, PAGAMENTO_DO_OUTRO)
    val veioJunto = observacao == observacaoTrazida
    if (antiga.isBlank()) return if (observacao.isBlank() || veioJunto) this else copy(observacaoTrazida = observacao, comoVeio = ComoVeio.DESTA_CONVERSA)
    if (observacao.isNotBlank() && veioJunto && comoVeio == ComoVeio.DO_ULTIMO_CORTADA) return this
    fun trechos(recado: String) = semMarca(recado).split("; ").filter { it.isNotBlank() }
    fun chave(trecho: String) = nomeSimples(MARCA_DO_PAGAMENTO.replace(trecho, "")).ifEmpty { trecho }
    val ditos = trechos(observacao).map(::chave).toSet()
    fun falta(recado: String) = trechos(recado).filter { chave(it) !in ditos }.joinToString("; ")
    fun juntos(vararg partes: String) = partes.map { it.trimEnd(' ', ';', ',') }.filter { it.isNotEmpty() }.joinToString("; ")
    val marca = if (ALERGIA_INCOMPLETA in antiga || ALERGIA_INCOMPLETA in observacao) " $ALERGIA_INCOMPLETA" else ""
    val tudo = if (observacao.isBlank()) antiga.trim() else listOf(semMarca(observacao), falta(antiga)).filter { it.isNotEmpty() }.joinToString("; ") + marca
    if (tudo == observacao) return this
    if (tudo.length <= MAX_SAUDE) return copy(observacao = tudo, observacaoTrazida = tudo, comoVeio = ComoVeio.DO_ULTIMO)
    val (saudeDeAgora, restoDeAgora) = apartaSaude(semMarca(observacao), ::falaDeSaude)
    val (saudeAntiga, restoAntigo) = apartaSaude(semMarca(antiga), ::falaDeSaude)
    val cabe = cortadoComMarca(juntos(saudeDeAgora, falta(saudeAntiga), restoDeAgora, falta(restoAntigo)))
    return copy(observacao = "$cabe $ALERGIA_INCOMPLETA", observacaoTrazida = "$cabe $ALERGIA_INCOMPLETA", comoVeio = ComoVeio.DO_ULTIMO_CORTADA)
}

/** Os trechos de um recado que falam de saúde (com a continuação deles, "e a amendoim") e os outros. */
private fun apartaSaude(texto: String, ehDeSaude: (String) -> Boolean): Pair<String, String> {
    val saude = mutableListOf<String>()
    val resto = mutableListOf<String>()
    var emSaude = false
    for (trecho in texto.split(DEPOIS_DA_PONTUACAO)) {
        emSaude = ehDeSaude(trecho) || (emSaude && continuaALista(trecho))
        if (!emSaude) { resto += trecho; continue }
        // Comprido e sem pontuação: começa três palavras antes de onde a saúde é dita.
        val palavras = trecho.split(" ")
        val comeco = if (trecho.length <= MAX_TEXTO) 0 else (palavras.indices.lastOrNull { ehDeSaude(palavras.drop(it).joinToString(" ")) } ?: 0) - 3
        if (comeco > 0) resto += palavras.take(comeco).joinToString(" ")
        saude += palavras.drop(comeco.coerceAtLeast(0)).joinToString(" ")
    }
    return saude.joinToString(" ") to resto.joinToString(" ").trimEnd(',', ';')
}

private val DEPOIS_DA_PONTUACAO = Regex("(?<=[.,;!?]) ")
private val CONTINUA = Regex("^(e|a|ao|de|tambem) ")

/** O valor do troco e o que sobra da frase. `null`: não dá para separar com certeza. */
private fun separaTroco(escrito: String): Pair<Long?, String>? {
    val frase = semPontoFinal(escrito)
    val (achado, resto) = (SO_TROCO.matchEntire(frase) ?: PAGO_COM.matchEntire(frase))?.let { it.groupValues[1] to "" }
        ?: TROCO_NO_FIM.matchEntire(frase)?.let { it.groupValues[2] to it.groupValues[1] }
        ?: TROCO_NO_COMECO.matchEntire(frase)?.let { it.groupValues[1] to it.groupValues[2] }
        ?: return null
    if (FALA_DE_TROCO.containsMatchIn(nomeSimples(resto))) return null
    // Sem valor é o "sem troco".
    if (achado.isEmpty()) return null to resto.trim()
    return lerDinheiro(achado)?.let { it to resto.trim() }
}

/** Como [separaTroco], aceitando também "sem troco" sozinho (ou com "e " na frente). */
private fun separaTrocoOuSem(escrito: String): Pair<Long?, String>? =
    if (nomeSimples(escrito).removePrefix("e ") in SEM_TROCO_ESCRITO) null to "" else separaTroco(escrito)

/** A observação com o balão seguinte. `null`: ele não é parte dela ("sim", "nada", só números, outro dia). */
fun observacaoCom(antes: String, pedaco: String): String? {
    val dito = pedaco.trim().trimEnd('?').trim()
    if (dito.none { it.isLetter() } || dito.lowercase().trimEnd('.', '!').let { it in SIM } || isClearYes(dito) || nomeSimples(dito) in SEM_RECADO) return null
    // Juntar "entregar amanhã" faria a observação inteira ser recusada, e "sem cebola" se perderia. A hora de hoje entra, com o aviso.
    if (falaDeOutroDia(dito)) return null
    // "Troco pra 100" e logo "troco pra 50" (ou "sem troco", ou vice-versa): o segundo substitui o troco anterior sem apagar o recado de comida.
    val trocoNovo = separaTrocoOuSem(dito)
    if (trocoNovo != null && trocoNovo.second.isEmpty()) {
        val trocoAntes = separaTrocoOuSem(antes)
        if (trocoAntes != null) {
            val trocoLimpo = if (dito.startsWith("e ", ignoreCase = true)) dito.drop(2).trimStart() else dito
            val novo = if (trocoAntes.second.isEmpty()) trocoLimpo else "${trocoAntes.second}, $trocoLimpo"
            return novo.takeIf { it.length <= limiteDoRecado(it) }
        }
    }
    return "$antes, $dito".takeIf { it.length <= limiteDoRecado(it) }
}

/** A maior nota é de R$ 200,00: quem recebesse isso ou mais de volta poderia dar uma nota a menos. É dedo a mais, ou golpe no troco. */
private const val TROCO_DEMAIS = 20_000L
private fun trocoAlto(valor: Long, total: Long) = valor - total >= TROCO_DEMAIS

/** Endereço. */
const val MAX_TEXTO: Int = 200
/** Observação: cabem uns 20 nomes. O que falta até [MAX_SAUDE] fica para uma alergia dita depois. */
const val MAX_RECADO: Int = 400
/** Observação que fala de alergia ou restrição. */
const val MAX_SAUDE: Int = 600
/** Sem acento, sem enfeite nas pontas e com um espaço só: "  Pão de Açúcar! " e "pao de acucar" são o mesmo nome. */
internal fun nomeSimples(texto: String): String = buildString {
    for (c in java.text.Normalizer.normalize(texto.lowercase(), java.text.Normalizer.Form.NFD)) {
        // Fora o acento e o que ninguém vê (U+200B, U+2060, U+FEFF); espaço especial (U+00A0, U+202F) é espaço.
        val tipo = Character.getType(c)
        if (tipo != Character.NON_SPACING_MARK.toInt() && tipo != Character.FORMAT.toInt()) append(if (Character.isSpaceChar(c)) ' ' else c)
    }
}.replace(ESPACOS, " ").trim { !it.isLetterOrDigit() }

private val HIFEN = Regex("[-\\u2010-\\u2015]")

/** Hífen vale espaço: "X-Tudo" e "x tudo" são o mesmo. */
internal fun semHifen(texto: String): String = texto.replace(HIFEN, " ").replace(ESPACOS, " ").trim()

/** Como se compara o nome de uma opção com o que ele escreveu: sem hífen, sem vírgula e com as grafias de mussarela iguais. */
private val MUSSARELA = Regex("\\bm[ou](?:ss|zz|c)arela\\b")
private fun comoSeDiz(texto: String) = semHifen(nomeSimples(texto)).replace(",", "").replace(MUSSARELA, "mussarela")
private const val TEM_MAIS_A_FRENTE = "Tem sim. Essa pergunta vem mais à frente."
private val PERGUNTA_DE_PRECO = Regex("^(?:por )?(?:quanto (?:e|eh|ta|esta|tao|estao|custa|custam|sai|saem|fica)|qual (?:(?:e|eh) )?(?:(?:o|a) )?(?:valor|preco))\\b")
private val PRECO_NO_FIM = Regex("\\b(?:(?:e|eh|ta|esta|tao|estao|custa|custam|sai|saem|fica) quanto|quanto (?:e|eh|ta|esta|tao|estao|custa|custam|sai|saem|fica))$")
private val PERGUNTA_DE_TEM = Regex("^(?:(?:ai|aqui|hoje|ainda) )?(?:(?:voces|voce|vcs|vc|ces) )?(?:ainda )?tem (?!como\\b|que\\b|q\\b|de\\b)(?:(?:ai|aqui|hoje|agora) )?")
private val PEDE_NA_PERGUNTA = Regex(
    "\\b(?:me ve|vou querer|quero(?! saber\\b)|queria(?! saber\\b)|gostaria(?! de saber\\b)|mand(?:a|ar|e|em)|traz(?:er)?|traga|bot(?:a|ar|e)|p(?:oe|onha)|coloc(?:a|ar|ue)|adicion(?!a(?:l|is)\\b)\\w*|acrescent\\w*|inclu\\w*|cancel\\w*)\\b",
)
private val DO_TOTAL = Regex("\\b(?:total|deu|ficou|pedido|conta|dando)\\b")
private val ANTES_PERGUNTA_PRECO = Regex("^(?:(?:oi|oie|ola|opa|bom dia|boa tarde|boa noite|e(?: ai)?|moca|moco|amigo|amiga|pessoal|gente|desculpa|desculpe|entao|por favor|pf|pfv) ){0,3}(?:(?:quero|queria|gostaria de) saber (?:se )?)?")
private val FIM_PERGUNTA_PRECO = Regex("(?: (?:ai|aqui|hoje|agora|por favor|pf|pfv|obrigado|obrigada|obg|valeu|vlw|moca|moco|amigo|amiga|pessoal|gente|viu|ne)){1,3}$")
private val ARTIGO_DO_ITEM = Regex("^(?:de (?:um|uma|o|a)|o|a|os|as|um|uma|de|do|da|dos|das) ")
internal fun textoSimples(texto: String): String = comoSeDiz(texto).replace(NAO_E_PALAVRA, " ").replace(ESPACOS, " ").trim()

private fun extrairAlvo(escrito: String): Pair<Boolean, String>? {
    val s = FIM_PERGUNTA_PRECO.replace(ANTES_PERGUNTA_PRECO.replace(textoSimples(escrito), ""), "").trim()
    val (ehPreco, bruto) = PERGUNTA_DE_PRECO.find(s)?.let { true to s.substring(it.range.last + 1) }
        ?: PRECO_NO_FIM.find(s)?.let { true to s.substring(0, it.range.first) }
        ?: PERGUNTA_DE_TEM.find(s)?.let { false to s.substring(it.range.last + 1) }
        ?: return null
    val alvo = ARTIGO_DO_ITEM.replace(bruto.trim(), "").trim()
    return if (alvo.length >= 3) ehPreco to alvo else null
}

private fun semPrefixoDeEtapa(alvo: String, nomeEtapa: String): String? =
    listOf(nomeEtapa, noNumero(nomeEtapa, 1), noNumero(nomeEtapa, 2)).map(::textoSimples).flatMap { listOf(it, it.substringBefore(' ')) }.filter { it.length >= 3 }.distinct()
        .firstOrNull { alvo.startsWith("$it ") }?.let { ARTIGO_DO_ITEM.replace(alvo.removePrefix("$it ").removePrefix("com "), "").trim() }?.takeIf { it.length >= 3 }

private fun casaExato(alvo: String, nome: String): Boolean {
    val n = textoSimples(nome)
    if (alvo.length < 3 || n.length < 3) return false
    val alvoSemS = alvo.removeSuffix("s")
    val junto = n.replace(" ", "")
    return alvo == n || alvoSemS == n || (junto.length >= 4 && (alvo == junto || alvoSemS == junto))
}

private fun respostaTemMaisAFrente(nome: String, exato: Boolean): String =
    if (exato) TEM_MAIS_A_FRENTE else "Tem sim (${limpo(nome)}). Essa pergunta vem mais à frente."

private fun <T> acharUnico(alvo: String, candidatos: List<T>, nome: (T) -> String, todosOsNomes: Set<String>): List<T> {
    if (alvo.length < 3 || candidatos.isEmpty()) return emptyList()
    val norm = candidatos.map { it to textoSimples(nome(it)) }.filter { it.second.length >= 3 }
    val alvoSemS = alvo.removeSuffix("s")
    val citados = norm.filter { (_, n) -> citado(alvo, n) || (alvoSemS.length >= 3 && citado(alvoSemS, n)) }
    if (citados.isNotEmpty()) {
        val maiores = citados.filter { (_, n) -> citados.none { (_, outro) -> outro.length > n.length && citado(outro, n) } }
        return maiores.filter { (_, n) ->
            val junto = n.replace(" ", "")
            alvo == n || alvoSemS == n || (junto.length >= 4 && (alvo == junto || alvoSemS == junto))
        }.map { it.first }
    }
    if (alvo in todosOsNomes || alvoSemS in todosOsNomes) return emptyList()
    return norm.filter { (_, n) -> n.startsWith("$alvo ") || (alvoSemS.length >= 3 && n.startsWith("$alvoSemS ")) }.map { it.first }
}
private val SEPARA_NOMES = Regex("\\s*(?:,\\s*(?:e\\s+)?|\\+)\\s*|\\s+e\\s+", RegexOption.IGNORE_CASE)
private val TIRAR_PREFIXO = Regex("^(?:sem|(?:pode )?(?:re)?tir(?:a|ar)) ")
private val TEM_NEGACAO = Regex("\\b(?:sem|nao)\\b")
private fun temNegacaoNoPedaco(pedaco: String, naRetirada: Boolean): Boolean =
    nomeSimples(pedaco).let { if (naRetirada) it.replace(TIRAR_PREFIXO, "") else it }.let(TEM_NEGACAO::containsMatchIn)
private val TAMANHO_LETRA = mapOf("pequena" to "p", "pequeno" to "p", "media" to "m", "medio" to "m", "grande" to "g")
private const val NAO_ESTA_NA_LISTA = "Isso não está nesta lista. Escolha pelo número."
/** Meio a meio que a casa não cadastrou: ela talvez faça, e só ela responde. */
private const val MEIO_FORA_DA_LISTA = "Isso não está nesta lista. Escolha pelo número ou mande *falar com a casa*."
private val MEIO_A_MEIO = Regex("\\b(?:mei[ao]|metade)\\b")
private val NAO_E_LISTA_NA_MONTAGEM = setOf(Tela.QUANTAS, Tela.QUANTIDADE, Tela.IDADE)
private val BEBIDA_ZERO = Regex("\\b(?:coca(?: cola)?|guarana|pepsi|fanta|sprite|refri\\w*|refrigerantes?|schweppes|tonica|suco|cha|cerveja|chopp?|h2oh?)(?: (?:lata|latinha|garrafa|pet))? zero\\b")
private val X_LANCHE = Regex("\\bx ?(?:salada|bacon|tudo|egg|frango|calabresa|burgu?er|picanha|file|alcatra)\\b")
private val AGUA_COM_GAS = Regex("\\bagua com gas\\b")
private val MEDIDA_ITEM = Regex("^\\d+(?:ml|mls|l|lt|lts|g|gr|kg)?$")
private val PREPARO_OU_ENTREGA = Regex(
    "\\b(?:passad[oa]s?|ponto|cru[oa]?s?|gelad[oa]s?|quentes?|fri[oa]s?|morn[oa]s?|caprich\\w*|gelo|saches?|ketchup|maionese|mostarda|pimenta|sal|temper\\w*|molhos?|" +
        "portaria|porteir[oa]|interfone|campainha|portao|lig(?:a|ar|ue)|entreg\\w*|toca|tocar|avisa|avisar|tira|tirar|retira|retirar|nao|sem)\\b",
)
private val SO_ESCOLHA_FORA = (
    "o a os as um uma uns umas de do da dos das e ou com quero queria vou querer pode ser me ve por favor pf pfv sabor sabores meio meia metade inteira inteiro " +
        "dois duas tres quatro cinco seis sete oito nove dez lata latinha garrafa pet long neck litro lt l ml g gr kg copo pote caixa combo porcao porcoes " +
        "broto brotinho pequena pequeno media medio grande gigante familia p m g gg mini normal tradicional dupla duplo triplo"
    ).split(' ').toSet()
private val COMIDA_OU_SABOR = (
    "mussarela calabresa portuguesa marguerita margherita napolitana pepperoni peperoni catupiry requeijao cheddar gorgonzola provolone parmesao presunto lombo lombinho " +
        "peru milho palmito azeitona rucula tomate atum sardinha camarao bacalhau picanha alcatra maminha costela cupim contrafile file mignon parmegiana strogonoff estrogonofe " +
        "tilapia salmao linguica toscana salsicha bisteca pernil tropeiro tutu farofa pure lasanha nhoque canelone panqueca omelete salada vinagrete mandioca aipim polenta " +
        "brocolis escarola champignon cogumelo abobrinha berinjela baiana mexicana brigadeiro beijinho prestigio nutella ninho leite condensado pacoca granola banana canela kiwi manga " +
        "uva laranja maracuja abacaxi acerola goiaba caju pessego melancia cupuacu tapioca borda calzone pudim mousse brownie churros pepsi sprite soda sukita schweppes tonica " +
        "heineken brahma skol antarctica budweiser stella corona amstel original bohemia itaipava spaten petra chopp chope vinho energetico milkshake shake cafe cappuccino kuat"
    ).split(' ').toSet()
private val NAO = setOf("nao", "nao quero", "nao precisa", "nao obrigado", "nao obrigada", "nao, obrigado", "nao, obrigada")
private val SIM = setOf("sim", "certo", "está certo", "esta certo", "isso")
private val SO_CONCORDA = setOf("ok", "blz", "beleza")
private val CONFIRMA_ENDERECO = setOf("ta certo", "tudo certo", "ta tudo certo", "esta tudo certo", "ok", "blz", "beleza", "isso mesmo", "certinho")

/** "Ok", "sim", "certo": um sim que também quer dizer "entendi". "1" e "confirmar" só querem dizer uma coisa. */
fun simQueTambemEEntendi(texto: String): Boolean = isVagueYes(texto) || texto.replace(ESPACOS, " ").trim().lowercase().trimEnd('.', '!') in SIM

/** O que fecha o pedido no resumo: "1" de qualquer jeito, "sim", "confirmar". Mandado duas vezes, o segundo não pode virar recado para a casa. */
fun confirmaOResumo(texto: String): Boolean =
    numeroSozinho(texto) == 1 || numeroDaCopia(texto, listOf("Confirmar")) == 1 || texto.replace(ESPACOS, " ").trim().lowercase().trimEnd('.', '!').let { it in SIM } || isClearYes(texto)

private val NO_BAIRRO = Regex("^(e )?((no|na|em) )?(o )?(bairro )?((do|da|de) )?")
/** Só antes de "no" ou "na": "perto do centro" não é o Centro. */
private val MORO = Regex("^(eu )?(moro|fica|e|eh) (?=(no|na|em) )")
private val CORTESIA_NO_FIM = Regex("( (muito|obrigad[oa]|obg|brigad[oa]|valeu|vlw|por favor|pf|pfv|ok|viu))+$")
private val DESDIZ = Regex("nao|(nao (e|eh|quero)|ou) .*")
/** "Centro, mas entrega na Vila Nova": o bairro que vale pode ser um que nem está na lista. Na dúvida, pergunta. */
private val CORRIGE = Regex("\\b(mas|na verdade|digo|quer dizer|errei|bairro)\\b")
private val OUTRO_ASSUNTO = Regex("\\b(buscar|busco|retirar|retiro|retirada|falar com|atendente)\\b")
private val QUERO = Regex("^(eu )?(quero|queria|vou querer|vou de|pode ser|me ve|manda|coloca|bota) ")
private val ARTIGO = Regex("^(o|a|os|as|um|uma|de) ")
private val PARA_ENTREGAR = Regex("(e |eh )?((para|pra) )?(entrega|entregar|entregue)")
/** "Ok, vou buscar" e "pode ser retirada": a concordância na frente não muda o pedido de retirada. */
private const val CONCORDA_ANTES = "(?:(?:ok|okay|ta|sim|entao|beleza|pode ser)[,.!]? )*"
private val SEM_O_OK = Regex("^$CONCORDA_ANTES")
internal val PARA_RETIRAR = Regex(
    "$CONCORDA_ANTES(eu )?((e|eh) )?((vou|quero|prefiro|posso|irei) )?(passar ((ai|la|na loja) )?)?((para|pra) )?(retirada|retirar|retiro|buscar|busco)( (o |meu )?pedido)?( (ai|la|aqui))?( (na casa|na loja|no local|no balcao))?" +
        // "Pegar" sozinho pode ser um item: só com o lugar ou o pedido junto.
        "|(eu )?(vou|quero|prefiro|posso|irei) (passar ((ai|la) )?((para|pra) )?)?pegar( (o |meu )?pedido| (ai|la|na loja|na casa|no local))+",
)

/** A frase inteira é "vou buscar". */
fun pedeParaBuscar(texto: String): Boolean = PARA_RETIRAR.matches(nomeSimples(texto))
private val NO_CARTAO = Regex("(vai ser |vou pagar )?((no|em|de|com) )?(cartao|credito|debito|(cartao|maquininha) (de|no) (credito|debito))")
private val NO_PIX = Regex("((vai ser|vou pagar|pago|quero pagar|pode ser) )?((no|por|pelo) )?pix")
private val TROCO_NO_PAGAMENTO = Regex("^(?:(?:em |no )?dinheiro(?:[,.:] ?| (?:e )?)(?:com )?)?troco (?:para|pra|p/) ?(.+)$", RegexOption.IGNORE_CASE)

/** "Entrega", "vou buscar", "no débito": a mesma opção com outra palavra. Pergunta ("tem entrega?") não entra aqui. */
private fun jeitoDeDizer(parte: Parte, escrito: String): String? = when {
    parte == Parte.MONTANDO && escrito in ACABOU -> "pronto"
    parte == Parte.RECEBER && PARA_ENTREGAR.matches(escrito) -> "entregar"
    parte == Parte.RECEBER && PARA_RETIRAR.matches(escrito) -> "retirar"
    parte == Parte.PAGAMENTO && NO_CARTAO.matches(escrito) -> "cartao"
    parte == Parte.PAGAMENTO && NO_PIX.matches(escrito) -> "pix"
    parte == Parte.PAGAMENTO && escrito in setOf("sem troco", "dinheiro trocado", "em dinheiro sem troco") -> "dinheiro sem troco"
    parte == Parte.PAGAMENTO && escrito in setOf("com troco", "em dinheiro com troco") -> "dinheiro com troco"
    else -> null
}

/** Na pergunta que aceita vários: terminou de escolher. Só vale onde a opção "Pronto" está na tela. */
private val ACABOU = setOf("nao quero mais", "nao quero mais nada", "so isso", "so isso mesmo", "e so isso", "mais nada", "pronto")
private val SO_NUMERO = setOf(Parte.ENDERECO, Parte.TROCO, Parte.OBSERVACAO, Parte.RESUMO, Parte.CONFERE_ENDERECO)
/** Telas do fechamento sem opção "Voltar" numerada que ainda aceitam "voltar" ou "volta" escrito. */
private val PARTES_QUE_OUVEM_A_RETIRADA = setOf(Parte.RECEBER, Parte.BAIRRO, Parte.ENDERECO, Parte.RESUMO, Parte.OBSERVACAO)
private val FECHAMENTO_COM_VOLTA_ESCRITA = setOf(Parte.CONFERE_ENDERECO, Parte.RESUMO)
private val SEM_TROCO = setOf("nao quero mais", "nao", "nao precisa", "nao preciso", "nao precisa de troco", "sem troco", "nao quero troco", "trocado", "valor exato", "exato", "certinho")
private val ESPACOS = Regex("\\s+")
private val LINHAS = Regex("\\s*\n\\s*")
private val DINHEIRO = Regex("(?:(?:troco )?(?:para|pra|p/) |nota de )?(?:r\\$ ?)?([0-9]{1,3}(?:\\.[0-9]{3})+|[0-9]{1,7})(?:[,.]([0-9]{2}))?(?: ?reais)?")

/** "100", "100,00", "R$ 1.200", "troco para 50". `null` = não dá para ter certeza do valor. */
internal fun lerDinheiro(escrito: String): Long? {
    val achado = DINHEIRO.matchEntire(escrito.lowercase().trim().trimEnd('.', '!')) ?: return null
    val inteiros = achado.groupValues[1].replace(".", "").toLongOrNull()?.takeIf { it <= Cents.MAX / 100 } ?: return null
    val centavos = achado.groupValues[2].ifEmpty { "0" }.toLong()
    return (inteiros * 100 + centavos).takeIf { it > 0 }?.takeIf(Cents::isValid)
}

internal fun mais(agora: Instant, minutos: Int): Instant = agora.plus(Duration.ofMinutes(minutos.toLong()))
