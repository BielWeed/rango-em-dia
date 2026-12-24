package com.barberflow.app.cardapio

/** Uma opção do menu pedida em palavras. Montar o pedido continua sendo por número: isto só abre a porta certa. */
enum class EmPalavras { PEDIR, REPETIR, PESSOA, RECADO }

private const val BAIRROS_NA_RESPOSTA = 8
private val PEDIR_CLARO = Regex("\\b(cardapio|(fazer|faco) (um |o |meu )?(outro |novo )?pedido|(quero|queria) (um )?(outro|novo) pedido|(quero|queria|gostaria de|posso|vou|vim) (pedir|comprar))\\b")
private val PEDIR_TALVEZ = Regex("\\b(quero|queria|gostaria|pedir|pedido|comprar|encomendar|tem|preco|precos|valor|valores|quanto|qual|quais|sabores|fome|manda|me ve)\\b")
private val MUDANCA = Regex("\\b(tir(a|ar|arem|em|e)|troc(a|ar|arem|quem|que)|mud(a|ar|arem|em|e)|alter(a|ar|arem|em|e)|sem)\\b")
/** Correção de número ou endereço passado no pedido: "errei o número, é 125", "o endereço certo é Rua Nova, 45". */
private val CORRECAO = Regex("\\b(err(ei|amos) (o |a |no |na |meu |minha )?(numero|endereco|rua|casa|bairro|bloco|ap\\w*|cep|complemento|referencia)|endereco (certo|errado|novo))\\b")
private val ACRESCENTA = Regex("\\b(esqueci|esquecemos|acrescent\\w*|adicion\\w*|incluir|inclua|coloc\\w*|poe|bota|junta)\\b")
/** "Quero pedir pra tirar a cebola" é do pedido que já existe, e não outro. */
private val PEDE_PARA = Regex(
    "\\b(quero|queria|gostaria de|posso|vou|vim) pedir (pra|para|que) (voces |vcs )?(tir|troc|mud|alter|coloc|retir|acrescent|adicion|inclu|deix|entreg)\\w*",
)
private val RETIRAR_ALGO = Regex("\\bretirar? (a|o|as|os) ([a-z]+)")
private val O_PEDIDO = setOf(
    "pedido", "encomenda", "comida", "compra", "lanche", "marmita", "quentinha", "pizza", "almoco", "janta", "jantar", "produtos", "coisas", "meu", "minha",
    "partir", "noite", "tarde", "que", "quanto", // "retirar a partir das 19h", "retirar à noite"
)
private val MANDA = Regex("\\b(manda|mandar|mandem|leva|levar|levem|traz|traga|tragam)\\b")
/** "Leva troco pra 100", "vou pagar no cartão": é um aviso, e não a pergunta "vocês aceitam cartão?". */
private val AVISA_PAGAMENTO = Regex("\\b(lev(a|ar|em|e)|traz|tragam?|mand(a|ar|em)) .*\\b(troco|maquininha|maquina)\\b|\\btroco (pra|para)\\b|\\bvou (querer )?pagar\\b|\\bvai ser (no|em|com)\\b|\\bpago (no|em|com)\\b")
private val PERGUNTA_PAGAMENTO = Regex("\\b(aceita\\w*|tem|posso|qual|quais|como|da (pra|para)|precisa)\\b")
private val SO_PERGUNTA = Regex("\\besquec\\w+ (de )?(perguntar|saber)\\b")
/** O que se diz a quem entrega. "Entrega na portaria" não é pergunta de taxa. */
private val AO_ENTREGAR = Regex("\\b(portaria|porteir[oa]|campainha|interfone|portao)\\b")
private val PEDE_REPETIR = Regex("\\b(repet\\w*|de sempre|o mesmo|a mesma|igual (a|o) (ultim[ao]|outr[ao]))\\b")
private val PESSOA = Regex("\\b(falar com|atendente|alguem (ai|pode|me)|humano|gerente)\\b")
/** Contratação, fiscal e comercial vão para a casa mesmo com "tem", "qual" ou "manda" na frase. "Trabalham com" fica de fora, e "marmita pro meu trabalho" é pedido. */
private val ASSUNTO_DA_CASA = Regex(
    "\\b(vagas? (de|para|pra|na) (emprego|trabalho|trabalhar|motoboy|entregador\\w*|cozinheir\\w*|cozinha|atendente|garco\\w*|caixa|auxiliar|ajudante|chapeiro|balconista|freela\\w*|diarista)|" +
        "empregos?|curriculos?|contrat(ando|am|ar|acao)|precis(a|am|ando) de (um |uma )?(motoboy|entregador\\w*|cozinheir\\w*|garco\\w*|ajudante|atendente)|(quero|queria|gostaria de|posso|para|pra) trabalhar (ai|aqui|com voces|com vcs|de|como|na|no)|(procur\\w+|precis\\w+ de) (um )?trabalho|notas? fisca(l|is)|boletos?|fornecedor(es|as?)?|representantes?)\\b",
)
private val NEGA = Regex("\\b(nao|cancel\\w*|desist\\w*|reclam\\w*|problema)\\b")

private val PAGAMENTO = Regex("\\b(cartao|cartoes|credito|debito|pix|dinheiro|troco|pagamentos?|como (eu )?pag\\w+|posso pagar)\\b")
private val ENTREGA = Regex("\\b(taxas?|frete|entreg\\w+|bairros?|(pedido|valor) minimo|quanto tempo|demora\\w*)\\b")
private val ONDE = Regex("\\b(onde (voces |vcs |vc |que )?(fica\\w*|e|sao)|(qual|passa) (e )?o endereco|endereco de voces|retira\\w*|buscar)\\b")
private val HORARIO = Regex("\\b(que horas|horarios?|abert[oa]s?|fecham|fechad[oa]s|abre|abrem|(vao|vai|vamos|vcs|voces|ces|cs) (\\w+ )?abrir(?! (o |a )?port)|funciona\\w*)\\b")
/** Feriados, datas e dias futuros: o robô nunca responde sim nem não sobre outro dia. */
private val OUTRO_DIA = Regex("\\b(amanha|natal|ano[ -]novo|feriados?|vespera|dia (0?[1-9]|[12][0-9]|3[01]))\\b")
private val DIA_DA_SEMANA = Regex("\\b(segundas?|tercas?|quartas?|quintas?|sextas?|sabados?|domingos?)\\b")

private val OUTRA_HORA = Regex(
    "\\b(meio dia|meio-dia|mais tarde|amanha|depois de amanha|encomend\\w*|agendar|agendad[oa]|(para|pra|pras|as|la pelas) (as )?[0-9]{1,2} ?(h|hs|hr|hrs|horas)|[0-9]{1,2}(h|:)[0-9]{2})\\b",
)
private val COMECO_DE_PERGUNTA = Regex(
    "^(oi |ola |e )?((voces|voce|vcs|vc|ces) )?(aceitam?|trabalham? com|entregam|fazem entrega|qual (e )?(o |a )?(valor|taxa|preco|frete|horario)|quanto (e|fica|custa|ta)|(ate )?que horas|tem (taxa|maquininha))\\b",
)

/** No WhatsApp quase ninguém põe o "?": "vcs aceitam cartao" também é pergunta. [dito] já vem minúsculo e sem acento. */
fun ehPergunta(dito: String): Boolean = dito.trim().endsWith('?') || COMECO_DE_PERGUNTA.containsMatchIn(dito)

/** "Quero saber a taxa da pizza" pede uma resposta, e não a pizza: na dúvida, vale a resposta pronta. */
private val QUER_SABER = Regex("\\b(saber|ver|quanto|aceita\\w*|tem|posso|qual|quais|como|da (pra|para)|taxas?|frete|valor(es)?|precos?|chave)\\b")

/** "Quero pagar a marmita no pix" pergunta como paga; "quero 2 marmitas pra pagar no pix" já disse quantas quer, e é pedido. */
private val QUER_PAGAR = Regex("\\b(quero|queria|pra|para) (eu )?pagar\\b")
private val QUANTAS = Regex("\\b(\\d+|uma?|dois|duas|tres|meia)\\b")

/** Quantidade E prato antes do "pagar": em "manda um pix pra eu pagar a marmita", o "um" é do pix. */
private fun quantasEPagar(dito: String, loja: LojaNoTurno): Boolean =
    dito.substringBefore("pagar").let { antes -> QUANTAS.containsMatchIn(antes) && citaOCardapio(antes, loja) }

/** Frase que afirma um pedido do cardápio (não é pergunta, pede e cita o cardápio): vence palavra solta de dúvida como "pix". */
fun pedidoEmFrase(dito: String, loja: LojaNoTurno): Boolean =
    '?' !in dito && !ehPergunta(dito) && !QUER_SABER.containsMatchIn(dito) &&
        (!QUER_PAGAR.containsMatchIn(dito) || quantasEPagar(dito, loja)) && !HORARIO.containsMatchIn(dito) && PEDIR_TALVEZ.containsMatchIn(dito) && citaOCardapio(dito, loja)

/** Falou de hora ou de outro dia ao pedir. "Troco para 100" e "Rua 12, 340" não são hora. */
fun falaDeOutraHora(dito: String): Boolean = OUTRA_HORA.containsMatchIn(dito) && !HORARIO.containsMatchIn(dito)

/**
 * [dito] sem acento e em minúsculas. `null`: não dá para ter certeza, e o robô segue pedindo o número. [temPedido]: já há um pedido com a
 * casa, então "manda talher" ou "quero sem cebola" é [EmPalavras.RECADO] para ela, e não um segundo pedido.
 */
fun menuEmPalavras(dito: String, loja: LojaNoTurno, temPedido: Boolean = false): EmPalavras? = when {
    // "Não é na Rua Ipê, muda para a Rua Nova" e "esqueci uma coca" mexem no pedido que a casa já tem.
    temPedido && mudaOPedidoFeito(dito, loja) -> EmPalavras.RECADO
    assuntoDaCasa(dito, loja) -> EmPalavras.PESSOA
    NEGA.containsMatchIn(dito) -> null
    PESSOA.containsMatchIn(dito) -> EmPalavras.PESSOA
    PEDE_REPETIR.containsMatchIn(dito) -> EmPalavras.REPETIR
    PEDIR_CLARO.containsMatchIn(dito) -> EmPalavras.PEDIR
    // Pedido inteiro numa mensagem ("quero 2 marmitas..., pix") abre o cardápio em vez de responder dúvida de pagamento.
    pedidoEmFrase(dito, loja) -> EmPalavras.PEDIR
    respostaDaCasa(dito, loja) != null -> null
    citaOCardapio(dito, loja) -> EmPalavras.PEDIR
    PEDIR_TALVEZ.containsMatchIn(dito) -> if (temPedido) EmPalavras.RECADO else EmPalavras.PEDIR
    else -> null
}

/**
 * "Esqueci de perguntar, aceita cartão?" tem resposta pronta. "Pode trocar o pagamento pra cartão?" não: responder "aceitamos cartão" soaria
 * como um sim, e a casa ficaria sem saber.
 */
fun mexeNoPedido(dito: String, loja: LojaNoTurno): Boolean = when {
    MUDANCA.containsMatchIn(dito) || CORRECAO.containsMatchIn(dito) || pedeParaRetirar(dito, loja) || AO_ENTREGAR.containsMatchIn(dito) -> true
    ACRESCENTA.containsMatchIn(dito) -> !(SO_PERGUNTA.containsMatchIn(dito) && respostaDaCasa(dito, loja) != null)
    else -> false
}

/**
 * Mudança no pedido que a casa já tem, mesmo junto de outra coisa: "já paguei, troca o endereço", "já saiu? leva troco pra 100".
 * "Quero fazer outro pedido sem cebola" e "o mesmo de sempre, sem cebola" são do próximo.
 */
fun mudaOPedidoFeito(dito: String, loja: LojaNoTurno): Boolean =
    (!PEDIR_CLARO.containsMatchIn(dito) || PEDE_PARA.containsMatchIn(dito)) && !PEDE_REPETIR.containsMatchIn(dito) &&
        (mexeNoPedido(dito, loja) || avisaPagamento(dito))

/**
 * "Manda talher, por favor" com a conversa no começo e um pedido aberto, talvez de horas atrás. Mais estreito que no menu: "gostaria de pedir",
 * "tem refrigerante?" e "manda uma marmita" abrem o menu.
 */
fun pedeParaMandar(dito: String, loja: LojaNoTurno): Boolean =
    MANDA.containsMatchIn(dito) && !PEDIR_CLARO.containsMatchIn(dito) && !PEDE_REPETIR.containsMatchIn(dito) && respostaDaCasa(dito, loja) == null && !citaOCardapio(dito, loja)

/** "Pode retirar a cebola?" é tirar da comida. "Posso retirar o pedido?" e "retirar a marmita" são buscar na casa. */
private fun pedeParaRetirar(dito: String, loja: LojaNoTurno): Boolean =
    RETIRAR_ALGO.findAll(dito).any { val oQue = it.groupValues[2]; oQue !in O_PEDIDO && !citaOCardapio(oQue, loja) }

private fun avisaPagamento(dito: String) =
    (PAGAMENTO.containsMatchIn(dito) || "maqui" in dito) && AVISA_PAGAMENTO.containsMatchIn(dito) && !PERGUNTA_PAGAMENTO.containsMatchIn(dito)

/**
 * Com a casa fechada e um pedido já feito: [dito] é sobre esse pedido? "Vocês abrem amanhã?" e "o mesmo de sempre" são do próximo, e
 * recebem o aviso de casa fechada, que diz quando ela volta.
 */
fun recadoDoPedido(dito: String, loja: LojaNoTurno): Boolean = when {
    mudaOPedidoFeito(dito, loja) -> true
    PEDIR_CLARO.containsMatchIn(dito) || PEDE_REPETIR.containsMatchIn(dito) -> false
    listOf(PAGAMENTO, ENTREGA, ONDE, HORARIO).any { it.containsMatchIn(dito) } -> false
    else -> !citaOCardapio(dito, loja)
}

/** Sem olhar o cardápio: parece mudança num pedido feito? Serve para não engolir a mensagem, e não para decidir a resposta. */
fun falaDeMudanca(dito: String): Boolean = listOf(MUDANCA, CORRECAO, ACRESCENTA, AO_ENTREGAR).any { it.containsMatchIn(dito) }

/** Vaga, nota fiscal, boleto, fornecedor: é com a casa. "Quero fazer um pedido com nota fiscal" continua sendo pedido. */
fun assuntoDaCasa(dito: String, loja: LojaNoTurno): Boolean =
    ASSUNTO_DA_CASA.containsMatchIn(dito) && !PEDIR_CLARO.containsMatchIn(dito) && !citaOCardapio(dito, loja)

/** Fala de pedir, pagar, entregar, horário ou de chamar alguém: vale responder mesmo com o menu ainda saindo. */
fun dizAlgoDoMenu(dito: String): Boolean =
    listOf(PEDIR_CLARO, PEDIR_TALVEZ, MUDANCA, CORRECAO, ACRESCENTA, AO_ENTREGAR, PEDE_REPETIR, PESSOA, ASSUNTO_DA_CASA, PAGAMENTO, ENTREGA, ONDE, HORARIO, OUTRA_HORA).any { it.containsMatchIn(dito) }

/** "Uma marmita", "calabresa": nome que está no cardápio desta casa. */
private fun citaOCardapio(dito: String, loja: LojaNoTurno): Boolean {
    val c = loja.casa.cardapio
    val nomes = c.cardapios.filter { it.ativo }.map { it.nome } + c.categorias.map { it.nome } + c.itens.filter { it.ativo }.map { it.nome }
    return nomes.any { citado(dito, nomeSimples(it)) || citado(dito, nomeSimples(it).removeSuffix("s")) }
}

private fun citado(dito: String, nome: String) = nome.length >= 3 && Regex("\\b${Regex.escape(nome)}\\b").containsMatchIn(dito)

/**
 * As dúvidas que todo cliente tem antes de pedir, respondidas com o que a casa cadastrou: como paga, onde entrega e por quanto, onde
 * fica e até que horas. O que a casa não cadastrou não se inventa: `null`.
 */
fun respostaDaCasa(dito: String, loja: LojaNoTurno): String? = listOfNotNull(
    if (PAGAMENTO.containsMatchIn(dito)) pagamentos(loja) else null,
    if (ENTREGA.containsMatchIn(dito)) entrega(dito, loja) else null,
    if (ONDE.containsMatchIn(dito) && !pedeParaRetirar(dito, loja)) onde(loja) else null,
    if (HORARIO.containsMatchIn(dito)) respostaDeHorario(dito, loja) else null,
).ifEmpty { null }?.joinToString("\n")

private fun pagamentos(loja: LojaNoTurno): String? = loja.pagamentos.sorted()
    .map { when (it) { Pagamento.PIX -> "Pix"; Pagamento.CARTAO -> "cartão"; Pagamento.DINHEIRO -> "dinheiro" } }
    .ifEmpty { null }?.let { "Aceitamos ${emLista(it)}." }

private fun entrega(dito: String, loja: LojaNoTurno): String? {
    val prazo = loja.entrega ?: return if (loja.retirada != null) "Não fazemos entrega. Dá para retirar na casa." else null
    val outros = loja.bairros.firstOrNull { it.id == OUTRO_BAIRRO }
    val doNome = loja.bairros.filter { it.id != OUTRO_BAIRRO }
    if (loja.bairros.isEmpty()) return null
    // "São José Operário" também contém "São José": só descarta quando o outro nome é mais longo (nomes iguais não se anulam).
    val citados = doNome.filter { citado(dito, nomeSimples(it.nome)) }.let { c ->
        c.filter { b -> val nb = nomeSimples(b.nome); c.none { val ni = nomeSimples(it.nome); ni.length > nb.length && citado(ni, nb) } }
    }
    val lugares = when {
        citados.isNotEmpty() -> "Entregamos em ${emLista(citados.map(::comTaxa))}."
        doNome.isEmpty() -> "Entregamos na cidade toda, ${taxa(outros!!.taxaCents)}."
        doNome.size <= BAIRROS_NA_RESPOSTA -> "Entregamos em ${emLista(doNome.map(::comTaxa) + listOfNotNull(outros?.let { "outros bairros, ${taxa(it.taxaCents)}" }))}."
        else -> {
            val taxas = loja.bairros.map { it.taxaCents }
            val quanto = if (taxas.min() == taxas.max()) taxa(taxas.min()) else "com taxa de ${reais(taxas.min())} a ${reais(taxas.max())}"
            "Entregamos em ${doNome.size} bairros${if (outros != null) " e no resto da cidade" else ""}, $quanto. Você escolhe o seu ao fechar o pedido."
        }
    }
    val minimo = if (loja.minimoCents > 0) " Pedido mínimo para entrega: ${reais(loja.minimoCents)}." else ""
    // Casa sem receber não promete prazo de entrega.
    val leva = if (!loja.recebendo) "" else " " + (comeca(loja, prazo)?.let { "Hoje a entrega começa às $it." } ?: "Leva de ${prazo.minMin} a ${prazo.maxMin} min.")
    return "$lugares$leva$minimo"
}

/** A casa já aceita pedido, mas ainda não entrega: "40 a 60 min" seria promessa falsa. `null`: o prazo normal vale. */
private fun comeca(loja: LojaNoTurno, prazo: Prazo): String? = loja.casa.momento.valendo.minOfOrNull { it.entregaDe }
    ?.takeIf { it.isAfter(loja.agora.plusSeconds(prazo.minMin * 60L)) }?.let { hora(it, loja.casa.fuso) }

private fun comTaxa(b: Bairro) = "${limpo(b.nome)} (${taxa(b.taxaCents).removePrefix("com taxa de ")})"
private fun taxa(cents: Long) = if (cents == 0L) "sem taxa" else "com taxa de ${reais(cents)}"

private fun onde(loja: LojaNoTurno): String? {
    val lugar = limpo(loja.enderecoDaCasa).takeIf { it.isNotEmpty() }?.let { "Ficamos em $it." }
    // Casa sem receber não promete prazo de retirada.
    val retirada = loja.retirada?.let { r ->
        if (!loja.recebendo) "Dá para retirar na casa."
        else comeca(loja, r)?.let { "Para retirar, hoje fica pronto a partir das $it." } ?: "Para retirar, fica pronto em ${r.minMin} a ${r.maxMin} min."
    }
    return listOfNotNull(lugar, retirada).ifEmpty { null }?.joinToString(" ")
}

fun horarioDaCasa(loja: LojaNoTurno): String? {
    // O [Momento] do turno não conta a pausa: quem está no meio do pedido termina. Quem pergunta "estão abertos?" precisa saber dela.
    if (loja.casa.parada) return "Agora não estamos recebendo pedidos."
    return horarioDeHoje(loja)
}

private fun respostaDeHorario(dito: String, loja: LojaNoTurno): String? {
    if (!falaDeOutroDia(dito, loja)) return horarioDaCasa(loja)
    // Só antecipa o horário de hoje se a casa está aberta ou abre ainda hoje; parada ou fechada não promete hoje nem outro dia.
    val hoje = if (loja.casa.parada) null else horarioDeHoje(loja)
    return listOfNotNull(hoje, TextosDaCasa.OUTRO_DIA).joinToString("\n")
}

private fun horarioDeHoje(loja: LojaNoTurno): String? {
    val m = loja.casa.momento
    fun nome(j: Janela) = limpo(loja.casa.cardapio.cardapios.firstOrNull { it.id == j.cardapioId }?.nome.orEmpty())
    // Reusa Listas.aindaHoje para manter a mesma regra da madrugada ("amanhã") e só anunciar cardápio com item à venda.
    return (m.valendo.map { "${nome(it)}: agora, até as ${hora(it.aceitaAte, loja.casa.fuso)}." } +
        Listas(loja.casa).aindaHoje().map { "$it." }).ifEmpty { null }?.joinToString("\n")
}

private fun falaDeOutroDia(dito: String, loja: LojaNoTurno): Boolean {
    if (OUTRO_DIA.containsMatchIn(dito)) return true
    if (!DIA_DA_SEMANA.containsMatchIn(dito)) return false
    // Um dia da semana que faz parte do nome de um item do cardápio não conta como pergunta sobre outro dia.
    val semItens = loja.casa.cardapio.itens.asSequence()
        .filter { it.ativo }
        .map { nomeSimples(it.nome) }
        .filter { it.length >= 3 }
        .sortedByDescending { it.length }
        .fold(dito) { texto, nome -> texto.replace(Regex("\\b${Regex.escape(nome)}\\b"), " ") }
    return DIA_DA_SEMANA.containsMatchIn(semItens)
}
