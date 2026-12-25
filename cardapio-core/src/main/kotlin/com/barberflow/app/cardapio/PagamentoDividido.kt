package com.barberflow.app.cardapio

private val PALAVRA_DE_PAGAR = mapOf(
    "pix" to Pagamento.PIX, "dinheiro" to Pagamento.DINHEIRO, "especie" to Pagamento.DINHEIRO,
    "cartao" to Pagamento.CARTAO, "cartoes" to Pagamento.CARTAO, "credito" to Pagamento.CARTAO, "debito" to Pagamento.CARTAO,
)

private fun palavrasDe(frase: String): Set<String> = frase.split(' ').toSet()

/** O que pode ficar entre "metade", "não" ou "João" e a forma de pagar, sem mudar o sentido: "metade eu quero pagar no pix". */
private val LIGA = palavrasDe(
    "no na nos nas em com de do da dos das o a os as pelo pela via por pra pro para ser vai vao vou sera seria fica ficam quero queremos queria prefiro " +
        "paga pagam pagar pago pagamos pagou manda mandar passa passam passar passo leva levar levem traz trazer acerta acertar agora hoje so eu seu sua dele dela " +
        "valor total conta pedido marmita marmitas pode posso tudo usar uso tenho tem temos precisa preciso maquininha maquina consigo der da dar cair aceito aceita aceitam",
)
private val TROCOU_POR = setOf("pra", "pro", "para", "por")
private val PARTE_DA_CONTA = setOf("metade", "resto", "restante", "parte", "cadaum")
/** "Não tenho dinheiro", "em vez de pix", "se não der no pix": a forma foi citada, e não é com ela que ele paga. */
private val NAO_E_COM_ELA = setOf("nao", "nem", "sem", "vez", "inves", "lugar", "era", "se", "senao", "caso", "quando")
/** "Troco no pix", "devolve em dinheiro", "escreve no cartão". */
private val E_OUTRA_COISA = setOf("troco", "trocos", "devolve", "devolver", "devolva", "devolvam", "estorna", "estornar", "escreve", "escrever", "escreva", "escrito")
private val PIX_QUE_FALHOU = palavrasDe("funciona funcionou caiu cai deu passa passou foi abre abriu entra entrou")
private val CARTAO_DE_PAPEL = palavrasDe("aniversario visita presente natal fidelidade felicitacoes parabens")
private val NUMERO_DITO = Regex("[0-9]{1,5}|uma?|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez")
private val CADA_UM = Regex("\\bcada (um|uma|qual|pessoa)\\b")
private val CENTAVOS = Regex("([0-9])[.,][0-9]{2}\\b")
private val FIM_DO_TRECHO = Regex("[,.;:!?\\n()]")
private val ENTRE_PALAVRAS = Regex("[^a-z0-9]+")

/** Quem não é uma das pessoas do pedido: "a gente precisa de troco" é o troco do pedido inteiro. */
private val NAO_E_ALGUEM = palavrasDe(
    "eu nos gente nao sem com aqui la sim ok tambem ainda vou vai por favor que porque pois mais ja ai entao obs minha meu nossa nosso ela ele elas eles alguem cliente " +
        "pessoal obrigado obrigada ok bom boa dia tarde noite almoco casa entregador motoboy motoqueiro boy moto moco moca talher pedido entrega conta valor total mim voce voces vcs facilitar amanha hoje",
)
private val NO_MEIO_DO_NOME = palavrasDe("a o de da do dos das")
private val PRECISA = palavrasDe("precisa precisam precisar quer querem querer pede pediu pediram")
private val ANTES_DO_TROCO = palavrasDe("de do um o vai vao")

/** O que um recado diz do pagamento. [comParte]: disse que é uma parte ("metade no pix"), e não só o nome de duas formas. */
internal class FormasDitas(val formas: Set<Pagamento>, val comParte: Boolean)

/**
 * As formas de pagar quando o recado divide a conta: "2 no pix e 2 em dinheiro, troco pra 100". Vazio: o pedido é pago de um jeito só. O robô
 * não faz a conta de quem paga quanto: quem lê o recado é a casa. Vale duas formas juntas, uma forma com "metade", "o resto" ou "cada um", o
 * troco de uma pessoa ("João precisa de troco") e uma quantidade noutra forma que não a [escolhido]. "Pix ou dinheiro" é dúvida, e não divide.
 */
fun pagamentoDividido(recado: String, escolhido: Pagamento?): Set<Pagamento> = formasDitas(recado, escolhido).formas

/** "Metade no pix": diz que é uma parte, e não só o nome de duas formas ("aceita pix e cartão?"). */
fun repartePagamento(escrito: String): Boolean = formasDitas(escrito, null).comParte

/** Com o que [escrito] acrescenta ao recado, a conta fica dividida? Aí o troco dito ali é de uma parte, e não do pedido. */
fun divideAConta(p: Pedido, escrito: String = ""): Boolean = pagamentoDividido("${p.observacao}; $escrito", p.pagamento).isNotEmpty()

/** O troco que vale para o pedido inteiro. Com a conta dividida, ele espera guardado: apagar o recado o devolve. */
val Pedido.trocoDoPedido: Long? get() = trocoCents.takeIf { !divideAConta(this) }

internal fun formasDitas(recado: String, escolhido: Pagamento?): FormasDitas {
    val citadas = mutableSetOf<Pagamento>()
    val pagas = mutableListOf<String>()
    var comParte = false
    var deAlguem = false
    val dito = CENTAVOS.replace(CADA_UM.replace(nomeSimples(recado), "cadaum"), "$1").replace("/", " ou ")
    for (trecho in dito.split(FIM_DO_TRECHO)) {
        val palavras = trecho.split(ENTRE_PALAVRAS).filter { it.isNotEmpty() }
        if (trocoDeAlguem(palavras)) deAlguem = true
        for ((i, palavra) in palavras.withIndex()) {
            val forma = PALAVRA_DE_PAGAR[palavra] ?: continue
            if (naoEDoPagamento(palavras, i)) continue
            var j = i - 1
            while (j >= 0 && palavras[j] in LIGA) j--
            val antes = palavras.getOrNull(j)
            if (antes in NAO_E_COM_ELA || antes in E_OUTRA_COISA) continue
            citadas += forma
            if (antes == "ou") continue
            // "Muda do pix pro dinheiro": sai uma e entra a outra.
            if (antes in PALAVRA_DE_PAGAR && (j + 1 until i).any { palavras[it] in TROCOU_POR }) pagas.removeLastOrNull()
            pagas += if (forma == Pagamento.CARTAO) palavra else forma.name
            val partida = antes in PARTE_DA_CONTA || (palavras.getOrNull(i + 1) in PARTE_DA_CONTA && palavras.getOrNull(i + 2).let { it == null || it == "e" })
            val umasNoutra = escolhido != null && forma != escolhido && antes != null && NUMERO_DITO.matches(antes) && !eNota(palavras, j)
            if (partida || umasNoutra) comParte = true
        }
    }
    // "Cartão de crédito" é uma forma só; "2 no crédito e 2 no débito" são duas passadas.
    val jeitos = pagas.toSet().let { p -> if ("credito" in p || "debito" in p) p - "cartao" - "cartoes" else p }
    if (jeitos.size < 2 && !comParte && !deAlguem) return FormasDitas(emptySet(), false)
    val todas = if (deAlguem) citadas + Pagamento.DINHEIRO else citadas
    return FormasDitas(if (todas.size < 2 && escolhido != null) todas + escolhido else todas, comParte)
}

private fun naoEDoPagamento(palavras: List<String>, i: Int): Boolean {
    val depois = palavras.drop(i + 1)
    return (depois.firstOrNull() == "nao" && depois.getOrNull(1) in PIX_QUE_FALHOU) || depois.firstOrNull { it != "de" && it != "do" } in CARTAO_DE_PAPEL
}

/** "Troco pra 100 em dinheiro", "nota de 50": o número é a nota, e não quantas marmitas. */
private fun eNota(palavras: List<String>, numero: Int): Boolean =
    (1..4).any { palavras.getOrNull(numero - it).let { p -> p == "troco" || p == "nota" || p == "levo" } }

/** "João precisa de troco pra 50", "troco pra 50 pro João": o troco é de uma pessoa, e não do pedido. */
private fun trocoDeAlguem(palavras: List<String>): Boolean {
    val t = palavras.indexOf("troco").takeIf { it >= 0 } ?: return false
    var i = t - 1
    while (i >= 0 && palavras[i] in ANTES_DO_TROCO) i--
    if (palavras.getOrNull(i) in PRECISA) {
        i--
        while (i >= 0 && palavras[i] in ANTES_DO_TROCO) i--
        val quem = palavras.take(i + 1).dropWhile { it == "o" || it == "a" || it == "so" }
        if (quem.size in 1..3 && quem.last() != "e" && quem.none { it.any(Char::isDigit) || it in NAO_E_ALGUEM || it in PALAVRA_DE_PAGAR || (it in LIGA && it !in NO_MEIO_DO_NOME) }) return true
    }
    // Só no fim do trecho: "troco pra 100 pra ficar fácil" não diz de quem é.
    val depois = palavras.drop(t + 1).dropWhile { it in TROCOU_POR || it == "de" || it == "r" || it.all(Char::isDigit) || it == "reais" }
    val temValor = palavras.drop(t + 1).any { it.all(Char::isDigit) }
    val para = palavras.getOrNull(palavras.size - depois.size - 1)
    return temValor && depois.isNotEmpty() && (para == "pro" || para == "para" || para == "pra") &&
        depois.dropWhile { it == "o" || it == "a" }.let { quem -> quem.size == 1 && quem.single() !in NAO_E_ALGUEM && (para == "pro" || quem.size < depois.size) }
}
