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
        "valor total conta pedido marmita marmitas pode posso tudo usar uso tenho tem temos precisa preciso maquininha maquina consigo der da dar cair aceito aceita aceitam " +
        "real reais conto contos pessoa pessoas marmitex quentinha quentinhas almoco almocos prato pratos deles delas",
)
private val TROCOU_POR = setOf("pra", "pro", "para", "por")
private val PARTE_DA_CONTA = setOf("metade", "resto", "restante", "parte", "faltar", "cadaum")
/** "Não tenho dinheiro", "se não der no pix": a forma foi citada, e não é com ela que ele paga. */
private val NAO_E_COM_ELA = setOf("nao", "nem", "sem", "era", "se", "senao", "caso", "quando")
/** "Troco no pix", "devolve em dinheiro", "escreve no cartão". */
private val E_OUTRA_COISA = setOf("troco", "trocos", "devolve", "devolver", "devolva", "devolvam", "estorna", "estornar", "escreve", "escrever", "escreva", "escrito")
/** "Devolve meu dinheiro", "reembolso do pix", "quero o dinheiro de volta": é o que ele já pagou voltando, e não como paga este. */
private val DEVOLVE = Regex("devol[vu]\\w*|reembols\\w*|ressarc\\w*|estorn\\w*")
private val ENTRE_DEVOLVE_E_A_FORMA = palavrasDe("me o a os as meu minha nosso do da de no em pelo por via pra mim todo tudo valor dinheiro pix grana que eu paguei reais")
private fun eDevolucao(palavras: List<String>, i: Int): Boolean {
    var j = i - 1
    while (j >= 0 && j >= i - 8 && (palavras[j] in ENTRE_DEVOLVE_E_A_FORMA || palavras[j].all(Char::isDigit))) j--
    val antes = palavras.getOrNull(j).orEmpty()
    if (DEVOLVE.matches(antes) || (antes == "volta" && palavras.getOrNull(j - 1) == "de")) return true
    // Colado na forma: em "20 em dinheiro e quero o troco de volta", ele paga com ela.
    var k = i + 1
    while (k <= i + 3 && palavras.getOrNull(k) in ENTRE_A_FORMA_E_DE_VOLTA) k++
    if (palavras.getOrNull(k) != "de" || palavras.getOrNull(k + 1) != "volta") return false
    // "A chave pix de volta que eu pago metade" é pagar com ela.
    if (palavras.any { it in PAGA_AGORA } && palavras.any { it in PARTE_DA_CONTA }) return false
    // "Coloca no pix de volta" também. "Quero os 20 no cartão de volta" pede o que é dele: diz quanto, ou não diz que vai pagar.
    val ate = palavras.subList(maxOf(0, i - 12), i)
    return palavras.getOrNull(i - 1) !in VOLTA_PARA_ELA || ate.none { it in POE_NELA } || ate.any { it in E_DELE || it.all(Char::isDigit) }
}
private val POE_NELA = palavrasDe("pago paga pagar pagamento passo passa passar poe por ponha coloca colocar coloque bota botar bote muda mudar mude troca trocar troque deixa deixar volto voltar")
private val E_DELE = palavrasDe("meu meus minha minhas nosso nossa")
private val VOLTA_PARA_ELA = palavrasDe("em no na com pra pro para")
private val PAGA_AGORA = palavrasDe("pago paga pagar")
private val ENTRE_A_FORMA_E_DE_VOLTA = palavrasDe("todo tudo inteiro do pix no na em cartao")
private val PIX_QUE_FALHOU = palavrasDe("funciona funcionou caiu cai deu passa passou foi abre abriu entra entrou")
private val CARTAO_DE_PAPEL_PALAVRAS = palavrasDe("aniversario visita presente natal fidelidade felicitacoes parabens recado mensagem bilhete")
private val LIGACAO_DO_CARTAO = palavrasDe("de do da pro pra para com")
private val ANTES_DE_ESCREVER_CARTAO = palavrasDe("um uma o a no em")
private val ESCREVE_CARTAO = palavrasDe("escreve escreva escrever escrevam escrevendo escrito escrita")
/** "Cartão de feliz aniversário", "cartão de presente", "escreve um cartão": é papel, não maquininha. Compartilhada com [Fechamento.kt]. */
internal val CARTAO_DE_PAPEL_REGEX = Regex(
    "\\b(?:escrev(?:e|a|er|am|endo)|escrit[oa]) (?:(?:um|uma|o|a|no|em) ){0,2}cart(?:ao|oes)\\b" +
        "|\\bcart(?:ao|oes) (?:(?:de|do|da|pro|pra|para|com) ){0,2}(?:feliz )?(?:aniversario|visita|presente|natal|fidelidade|felicitacoes|parabens|recado|mensagem|bilhete)\\b",
)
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

// ---- Outra forma que não a escolhida. Como as pessoas falam não cabe em lista: cita outra forma, divide. A lista é só a do que claramente não divide.

/** Só para isto: "leva a maquininha" num pedido em dinheiro também é outra forma. */
private val OUTRA_PALAVRA_DE_PAGAR = mapOf(
    "maquininha" to Pagamento.CARTAO, "pics" to Pagamento.PIX, "picpay" to Pagamento.PIX, "transferencia" to Pagamento.PIX, "transferir" to Pagamento.PIX, "transfere" to Pagamento.PIX,
    "transfiro" to Pagamento.PIX, "grana" to Pagamento.DINHEIRO, "cash" to Pagamento.DINHEIRO,
)
/** "Não vou pagar em dinheiro", "não precisa de maquininha". Fora disto no meio, o "não" é de outra coisa. */
private val ENTRE_NAO_E_A_FORMA = palavrasDe("vou vai vamos quero queremos tenho tem temos posso consigo consegui achei e ser pagar pago fazer usar uso preciso precisa mais em no na com de o a um uma meu minha")
private val DEPENDE = setOf("se", "caso", "quando", "senao")
private val ENTRE_VEZ_E_A_FORMA = palavrasDe("de do da o a pagar em no na ser")
/** "Em vez de pix", "no lugar do cartão". "Dessa vez em dinheiro" e "uma vez no cartão" são pagar com ela. */
private fun emVezDe(palavras: List<String>, i: Int): Boolean =
    palavras.getOrNull(i) in setOf("vez", "inves", "lugar") && palavras.getOrNull(i - 1) in setOf("em", "ao", "no") && palavras.getOrNull(i + 1) in setOf("de", "do", "da")
/** "O troco pode mandar no pix". Em "sem troco eu pago no pix", quem vai no Pix é o pagamento. */
private val ENTRE_O_TROCO_E_A_FORMA = palavrasDe("pode podem me o a manda mandar mandem devolve devolver faz fazer ser vai via pelo por em no na de")
/** "Pix ou dinheiro", "pode ser no pix ou no cartão", com a escolhida entre elas: a frase inteira é a dúvida. "A Maria paga no pix ou cartão" não é. */
private val SO_A_DUVIDA = palavrasDe("ou pode ser vou pagar pago eu quero no na em com de o a tanto faz pelo por sim cartao")

/** "Com nota de 50". */
private fun ehUmaNota(palavras: List<String>, i: Int): Boolean = palavras[i] == "nota" && palavras.getOrNull(i + 1) == "de" && palavras.getOrNull(i + 2).orEmpty().firstOrNull()?.isDigit() == true
/** "Alergia a uma espécie de camarão" não é dinheiro: só "em espécie". */
private fun formaEm(palavras: List<String>, i: Int): Pagamento? = PALAVRA_DE_PAGAR[palavras[i]].takeIf { palavras[i] != "especie" || palavras.getOrNull(i - 1).let { it == "em" || it == "com" } }

/** As formas que não são a [escolhido] e que o recado cita, fora o que claramente não é pagar com elas. */
private fun outrasFormas(trechos: List<List<String>>, escolhido: Pagamento): Set<Pagamento> = temParteDaConta(trechos).let { temParte -> trechos.flatMap { palavras ->
    val duvida = "ou" in palavras && palavras.all { it in SO_A_DUVIDA || it in PALAVRA_DE_PAGAR } && palavras.indices.any { formaEm(palavras, it) == escolhido }
    if (duvida) emptyList() else palavras.indices.mapNotNull { i -> (formaEm(palavras, i) ?: OUTRA_PALAVRA_DE_PAGAR[palavras[i]] ?: Pagamento.DINHEIRO.takeIf { ehUmaNota(palavras, i) })?.takeIf { it != escolhido && !claramenteNao(palavras, i, temParte) } }
} }.toSet()

private fun chegaOuRecebe(palavra: String?): Boolean = palavra.orEmpty().let { it.startsWith("cheg") || it.startsWith("receb") || it.startsWith("entreg") }
/** Começa em [i] o "na porta", "no portão", "ao receber", "na hora da entrega", "assim que o motoboy chegar", "pro motoboy" ou "com o motoboy". "Na hora" só no fim: "na hora do almoço" é outra coisa. */
private fun ehComOEntregador(palavras: List<String>, i: Int): Boolean {
    val depois = palavras.getOrNull(i + 1)
    val quem = if (palavras[i] == "com") palavras.getOrNull(if (depois == "o") i + 2 else i + 1) else if (depois == "o" && palavras[i] in TROCOU_POR) palavras.getOrNull(i + 2) else depois.takeIf { palavras[i] == "pro" || palavras[i] == "ao" }
    val naHora = depois == "hora" && (i + 1 == palavras.lastIndex || chegaOuRecebe(palavras.getOrNull(i + 3)))
    return (palavras[i] == "na" && (depois in NA_PORTA || naHora)) || (palavras[i] == "no" && (depois == "portao" || depois == "ato")) ||
        (palavras[i] == "assim" && depois == "que" && (i + 2..i + 5).any { chegaOuRecebe(palavras.getOrNull(it)) }) || (palavras[i] == "ao" && chegaOuRecebe(depois)) || quem in ENTREGADOR
}
private val ENTREGADOR = setOf("motoboy", "entregador", "motoqueiro", "boy")
private val NA_PORTA = setOf("porta", "portaria", "chegada")
private val COBRA = setOf("cobra", "cobrar", "cobre", "cobrem")
private val JA_FEZ = setOf("ja", "fiz", "fizemos", "feito", "foi")

/** "Metade da salada", "na parte de cima". Em "a parte da Maria", a parte é da conta. */
private val COMIDA_OU_LUGAR = palavrasDe("comida salada arroz feijao carne frango cima baixo frente tras fora dentro")
private fun ehDaComida(palavras: List<String>, i: Int): Boolean = palavras.getOrNull(i + 1) in setOf("de", "da", "do") && palavras.getOrNull(i + 2) in COMIDA_OU_LUGAR

private fun temParteDaConta(trechos: List<List<String>>): Boolean = trechos.any { t -> t.indices.any { t[it] in PARTE_DA_CONTA && !ehDaComida(t, it) } }

/** "Já fiz o pagamento", "pagamento feito". "O pagamento da Maria não foi" ainda falta, e em "já fiz o meu e o pagamento da Maria é na entrega" o "fiz" é do outro. */
private fun pagamentoFeito(palavras: List<String>, i: Int): Boolean = (i - 3..i + 3).any { palavras.getOrNull(it) in JA_FEZ } && "nao" !in palavras

/** "O pagamento ainda não foi feito, vai ser na entrega", "não consegui fazer o pix, vai ser na entrega": a vírgula separa quem falta pagar do lugar. */
private fun faltaPagarNaPorta(trechos: List<List<String>>): Boolean = trechos.any { t -> ("pagamento" in t && "nao" in t) || pixPorFazer(t) || naoConseguiuPagar(t) } &&
    trechos.any { t -> t.indices.any { ehNaPorta(t, it) || ehComOEntregador(t, it) } }

/** "Não consegui pagar", "não estou conseguindo fazer o pix". */
private fun naoConseguiuPagar(palavras: List<String>): Boolean {
    val consegui = palavras.indexOfFirst { it.startsWith("conseg") }
    return consegui > 0 && (consegui - 3 until consegui).any { palavras.getOrNull(it) == "nao" } && palavras.drop(consegui).any { it == "pagar" || it == "pix" }
}

/** "Não consegui mandar o pix", "o pix não deu certo", "o pix ainda não foi", "o pix deu erro". Em "paguei no pix não toca o interfone", o "não" é de outra coisa. */
private fun pixPorFazer(palavras: List<String>): Boolean = palavras.indices.any { i ->
    if (palavras[i] != "pix") return@any false
    var j = i - 1
    while (j >= 0 && palavras[j] in ENTRE_NAO_E_O_PIX) j--
    val depois = palavras.subList(i + 1, minOf(i + 5, palavras.size)).filter { it != "ainda" }
    palavras.getOrNull(j) == "nao" || (depois.firstOrNull() == "nao" && depois.getOrNull(1) in PIX_QUE_FALHOU) || depois.take(3).any { it in DEU_ERRO }
}
private val DEU_ERRO = setOf("erro", "problema", "falhou", "recusou", "travou")
private val ENTRE_NAO_E_O_PIX = ENTRE_NAO_E_A_FORMA + palavrasDe("mandar mandei enviar enviei transferir passar passei fiz fizemos deu pra para")

/** Quem ainda vai pagar. "Paguei" e "já fiz o pagamento" não são; "o pagamento é na entrega" e "paguei a minha" são. */
private fun aindaVaiPagar(palavras: List<String>, i: Int): Boolean = palavras[i] in COBRA ||
    dizQuandoPaga(palavras, i) && (palavras[i] != "paguei" || (1..2).any { palavras.getOrNull(i + it).let { p -> p == "minha" || p == "meu" } }) && (palavras[i] != "pagamento" || !pagamentoFeito(palavras, i))

private val DINHEIRO_DITO = Regex(
    "[0-9]{1,5}(reais)?|dez|onze|doze|treze|quatorze|catorze|quinze|dez[ea]sseis|dez[ea]ssete|dezoito|dez[ea]nove|vinte|trinta|quarenta|cinquenta|sessenta|setenta|oitenta|noventa|" +
        "cem|cento|duzentos|trezentos|quatrocentos|quinhentos|seiscentos|setecentos|oitocentos|novecentos",
)
/** Só com "e" antes ou "reais" depois: "vinte e cinco", "cinco reais". "Deixa um na portaria" não é valor. */
private val UNIDADE = palavrasDe("um dois tres quatro cinco seis sete oito nove")
private val REAIS = setOf("reais", "real", "conto", "contos")
/** "Apto 20 na entrega principal", "às 12 na portaria". */
private val NUMERO_DE_OUTRA_COISA = setOf("apto", "ap", "apartamento", "casa", "bloco", "numero", "sala", "torre", "as")

/** "20 na entrega", "falta 20 reais na entrega": o valor logo antes do lugar. */
private fun valorAntes(palavras: List<String>, i: Int): Boolean {
    val emReais = palavras.getOrNull(i - 1) in REAIS
    var n = if (emReais) i - 2 else i - 1
    val unidade = palavras.getOrNull(n) in UNIDADE && (emReais || palavras.getOrNull(n - 1) == "e")
    if (!unidade && !DINHEIRO_DITO.matches(palavras.getOrNull(n).orEmpty())) return false
    // "Apto cento e vinte e cinco": quem diz o que é o número vem antes dele todo.
    while (palavras.getOrNull(n - 1) == "e" && DINHEIRO_DITO.matches(palavras.getOrNull(n - 2).orEmpty())) n -= 2
    return palavras.getOrNull(n - 1) !in NUMERO_DE_OUTRA_COISA
}

/**
 * "A Maria paga na entrega", "o resto na entrega", "20 na entrega": quem escolheu Pix paga antes, e aqui alguém paga na porta. "Posso pagar na entrega?" é
 * pergunta, "pago no pix e me liga quando chegar" diz como ele paga, e em "metade da salada na entrega" a metade é da comida.
 */
private fun alguemPagaNaPorta(palavras: List<String>): Boolean {
    val alguemPaga by lazy { "posso" !in palavras && "podemos" !in palavras && palavras.indices.any { aindaVaiPagar(palavras, it) } }
    return palavras.indices.any { i -> comEleSePaga(palavras, i) { alguemPaga } }
}

private fun comEleSePaga(palavras: List<String>, i: Int, alguemPaga: () -> Boolean): Boolean {
    if (!ehNaPorta(palavras, i) && !ehComOEntregador(palavras, i)) return false
    var j = i - 1
    while (j >= 0 && (palavras[j] in LIGA || palavras[j] == "e")) j--
    // "O resto eu dou na entrega", "a parte da Maria na entrega": perto basta. Na dúvida divide.
    return palavras.getOrNull(j) in PARTE_DA_CONTA || (1..3).any { palavras.getOrNull(i - it) in PARTE_DA_CONTA && !ehDaComida(palavras, i - it) } || valorAntes(palavras, i) || alguemPaga()
}

/** "Já fiz o pix do outro": é de outro pedido. "Do outro lado", "da outra metade" e o que mais vier depois continuam dividindo. */
private fun ehDoOutroPedido(palavras: List<String>, i: Int): Boolean = palavras.getOrNull(i + 1) == "do" && palavras.getOrNull(i + 2) == "outro" &&
    (i - 3 until i).any { palavras.getOrNull(it) in FIZ_O_PIX } && palavras.getOrNull(i + 3).let { it == null || it in DEPOIS_DO_OUTRO }
private val FIZ_O_PIX = palavrasDe("ja fiz fizemos mandei paguei pagamos transferi enviei passei")
private val DEPOIS_DO_OUTRO = palavrasDe("pedido e eu sou tenho to estou sem")

/** [temParte]: em "paguei o pix do outro, o resto na entrega", o outro é a outra pessoa, e a conta é deste. */
private fun claramenteNao(palavras: List<String>, i: Int, temParte: Boolean): Boolean {
    fun antesDe(pula: Set<String>): Int { var j = i - 1; while (j >= 0 && palavras[j] in pula) j--; return j }
    val nao = antesDe(ENTRE_NAO_E_A_FORMA)
    val troco = antesDe(ENTRE_O_TROCO_E_A_FORMA)
    return naoEDoPagamento(palavras, i) || eDevolucao(palavras, i) || (!temParte && ehDoOutroPedido(palavras, i)) || palavras.getOrNull(i - 1) == "sem" ||
        ((palavras.getOrNull(nao) == "nao" || palavras.getOrNull(nao) == "nem") && palavras.getOrNull(nao - 1) !in DEPENDE) ||
        emVezDe(palavras, antesDe(ENTRE_VEZ_E_A_FORMA)) ||
        (palavras.getOrNull(troco) in E_OUTRA_COISA && palavras.getOrNull(troco - 1) != "sem")
}

/**
 * As formas de pagar quando o recado divide a conta: "2 no pix e 2 em dinheiro, troco pra 100". Vazio: o pedido é pago de um jeito só. O robô
 * não faz a conta de quem paga quanto: quem lê o recado é a casa. Vale duas formas juntas, uma forma com "metade", "o resto" ou "cada um", o
 * troco de uma pessoa ("João precisa de troco") e qualquer outra forma que não a [escolhido] ("a Maria paga em dinheiro" num pedido no Pix):
 * na dúvida divide, porque isso custa uma ligação, e o contrário custa dinheiro. "Pix ou dinheiro" é só dúvida, e não divide.
 */
fun pagamentoDividido(recado: String, escolhido: Pagamento?): Set<Pagamento> {
    val ditas = formasDitas(recado, escolhido).formas
    if (escolhido == null) return ditas
    // O vale passa na maquininha: só para quem escolheu cartão ele não é outra forma.
    val vale = if (escolhido != Pagamento.CARTAO && falaDeVale(nomeSimples(semOQueACasaConfere(recado, escolhido)))) setOf(Pagamento.CARTAO) else emptySet()
    val trechos = trechosDoPagamento(recado, escolhido)
    val outras = outrasFormas(trechos, escolhido) + vale
    // A escolhida entra sempre: quem escolheu Pix já recebeu a chave, e o banco precisa ser conferido.
    return if (ditas.isEmpty() && outras.isEmpty() && !naPorta(trechos, escolhido)) emptySet() else ditas + outras + escolhido
}

/** Só quem escolheu Pix paga antes: aí, pagar na porta já é outra forma. */
private fun naPorta(trechos: List<List<String>>, escolhido: Pagamento): Boolean = escolhido == Pagamento.PIX && (trechos.any(::alguemPagaNaPorta) || faltaPagarNaPorta(trechos))

/**
 * "Já paguei metade, a Maria paga o resto na entrega", com outro pedido no Pix: além do que foi pago, diz como [escolhido], o de agora, se paga.
 * "Já paguei no pix o outro" só conta do outro: a divisão tem de vir de uma parte, da porta ou do que ele disse fora do "já paguei".
 */
fun divideEstePedido(escrito: String, escolhido: Pagamento?): Boolean {
    if (escolhido == null || pagamentoDividido(escrito, escolhido).isEmpty()) return false
    val trechos = trechosDoPagamento(escrito, escolhido)
    return temParteDaConta(trechos) || naPorta(trechos, escolhido) ||
        pagamentoDividido(trechos.filterNot { t -> t.any { it in FIZ_O_PIX } }.joinToString(", ") { it.joinToString(" ") }, escolhido).isNotEmpty()
}

/**
 * Quem escolheu dinheiro ou cartão põe mesmo uma parte no Pix: "metade no pix", "20 no pix", "o resto da Maria no pix". Só citar o Pix ("era pra ser no
 * pix mas vai em dinheiro") divide na dúvida, mas não basta para mandar a chave: ela chamaria para o Pix quem vai pagar em dinheiro. O que já foi pago,
 * o que volta para ele e o Pix que não foi também não: "ontem paguei 35 no pix", "levo 100, manda o resto no pix", "o pix de 40 não foi".
 */
fun poeParteNoPix(recado: String, escolhido: Pagamento): Boolean {
    if (escolhido == Pagamento.PIX || Pagamento.PIX !in pagamentoDividido(recado, escolhido) || !divideEstePedido(recado, escolhido)) return false
    val trechos = trechosDoPagamento(recado, escolhido)
    val temParte = temParteDaConta(trechos)
    return trechos.any { t ->
        t.none { it != "ja" && it in FIZ_O_PIX } && !NAO_VEM_POR_PIX.containsMatchIn(CARTAO_QUE_FALHOU.replace(t.joinToString(" "), " ")) && t.indices.any { i ->
            (formaEm(t, i) ?: OUTRA_PALAVRA_DE_PAGAR[t[i]]) == Pagamento.PIX && !claramenteNao(t, i, temParte) && (temParteDaConta(listOf(t)) || quantiaNoPix(t, i))
        }
    }
}

/** Quem manda é a casa ("no meu pix" é para receber), o Pix falhou ou foi em outro dia. "Me manda a chave" e "me passa o pix que eu pago metade" são ele querendo pagar. */
private val NAO_VEM_POR_PIX = Regex(
    "\\b(?:devolv\\w*|estorn\\w*|me (?:mand|pass)(?:a|am|e|em)(?! (?:[ao] )?(?:chave|qr|codigo|pix que (?:eu )?(?:pago|mando)))|mand(?:a|am|e|em) (?:o )?(?:resto|restante)" +
        "|(?:voces?|vcs?) (?:me )?(?:faz|fazem|mandam?|passam?)|nao (?:foi|deu|caiu|passou|funcionou|entrou|abriu|consegui\\w*(?! sacar(?! (?:nem|o pix))))|(?:deu )?erro|falhou|recusou|travou" +
        "|volta (?:o )?(?:resto|restante|\\d+)|[dn]a (?:ultima|outra) vez|(?:semana|mes) passad[ao]|(?:ante)?ontem|outro dia|(?:no|pro|(?:pra|para) o) meu pix)\\b",
)
/** "Metade no pix porque o cartão não passou": quem falhou foi o cartão, e o Pix está combinado. Em "40 no pix não passou vai no cartão" foi o Pix. */
private val CARTAO_QUE_FALHOU = Regex("\\bcartao (?:nao (?:passou|foi|deu|funcionou)|deu (?:erro|problema)|falhou|recusou)\\b|\\bnao (?:passou|consegui\\w*) (?:(?:no|o|na|meu|passar|usar|pagar|nenhum) ){0,3}cartao\\b")

/** "20 reais no pix", "2 no pix", "pix 20". Em "troco de 20 no pix" o número é o troco, e em "minha chave pix 34 99999" é a chave dele. */
private fun quantiaNoPix(palavras: List<String>, i: Int): Boolean {
    fun quantia(j: Int) = palavras.getOrNull(j).orEmpty().let { DINHEIRO_DITO.matches(it) || NUMERO_DITO.matches(it) }
    var antes = i - 1
    while (antes >= 0 && palavras[antes] in LIGA) antes--
    var depois = i + 1
    while (palavras.getOrNull(depois) == "de") depois++
    return (quantia(antes) && !eNota(palavras, antes)) || (palavras.getOrNull(i - 1) != "chave" && quantia(depois) && palavras.getOrNull(depois + 1)?.firstOrNull()?.isDigit() != true)
}

/** "Metade no pix": diz que é uma parte, e não só o nome de duas formas ("aceita pix e cartão?"). */
fun repartePagamento(escrito: String): Boolean = formasDitas(escrito, null).comParte

/** Diz ele mesmo como divide? "Muda o pagamento pra dinheiro" cita outra forma, mas quer trocar a do pedido inteiro. */
internal fun dizComoDivide(p: Pedido, escrito: String): Boolean = formasDitas("${p.observacao}; $escrito", p.pagamento).formas.isNotEmpty()

/** Com o que [escrito] acrescenta ao recado, a conta fica dividida? Aí o troco dito ali é de uma parte, e não do pedido. */
fun divideAConta(p: Pedido, escrito: String = ""): Boolean = pagamentoDividido("${p.observacao}; $escrito", p.pagamento).isNotEmpty()

/** O troco que vale para o pedido inteiro. Com a conta dividida, ele espera guardado: apagar o recado o devolve. */
val Pedido.trocoDoPedido: Long? get() = trocoCents.takeIf { !divideAConta(this) }

/** "A Maria paga no cartão": quem paga é outra pessoa, e o entregador precisa da maquininha. "A gente paga", "já está paga" e "sem cebola paga no cartão" não. */
private val OUTRO_PAGA = Regex("(?<!\\bsem )\\b(?!(?:eu|nos|gente|quem|que|como|onde|quando|quanto|so|se|ja|nao|esta|ta|tava|e|eh|foi|fica|voces?|vcs?|conta|casa|loja|pedido|marmitas?|marmitex|quentinhas?|" +
    "almoco|janta|jantar|lanche|pizzas?|arroz|batata|salada|bacon|vegan[oa]|vegetarian[oa]|taxa|frete|entrega|valor|total|hoje|amanha|agora|depois|sempre|aqui|la|ai|tambem|entao|tudo) )([a-z]+) (?:tambem )?(?:paga|pagam|vai pagar|vao pagar)\\b")
private fun outroPaga(trecho: String): Boolean = OUTRO_PAGA.findAll(nomeSimples(trecho)).any { !citaAlimento(it.groupValues[1]) }
/** "10 em dinheiro e o resto na maquininha". Em "metade sem cebola, traz a maquininha" a metade é da comida. */
private fun restoNaMaquininha(trecho: String): Boolean = trechosDoPagamento(trecho, null).any { t -> t.indices.any { i ->
    t[i] in OUTRA_PALAVRA_DE_PAGAR && (i - 1 downTo 0).firstOrNull { t[it] !in LIGA }.let { it != null && t[it] in PARTE_DA_CONTA && !ehDaComida(t, it) }
} }
// Mantem esta regex separada de Saude.kt: passouMal() aplica DERRUBA/ELOGIO para evitar alarme 192 falso,
// o que calaria casos reais como "passei mal de comer camarao" ou "passei mal com a maionese deliciosa".
private val PASSOU_MAL = Regex("\\b(?:pass(?:ei|ou|amos|aram)(?: (?:muito|bem))? mal|(?:fez|fizeram)(?: (?:muito|bem))? mal)\\b")
/** Com alergia ou mal-estar na frase a casa já é chamada: dividir na dúvida não custa outra ligação, e não dividir pode cobrar errado. */
private fun chamaPelaSaude(trecho: String): Boolean = falaDeSaude(trecho) || PASSOU_MAL.containsMatchIn(nomeSimples(trecho)) || passouMal(trecho)
/** O trecho com a marca não muda como se paga, a não ser que ele mesmo diga como divide, que outra pessoa paga ou que fale de saúde. */
private fun semOQueACasaConfere(recado: String, escolhido: Pagamento?): String = if (!MARCA_DO_PAGAMENTO.containsMatchIn(recado)) recado else
    recado.split("; ").mapNotNull { t -> MARCA_DO_PAGAMENTO.replace(t, "").takeIf { it == t || formasDitas(it, escolhido).formas.isNotEmpty() || (escolhido == Pagamento.PIX && parteNaPorta(it)) || restoNaMaquininha(it) || ("a casa confere" in t && (chamaPelaSaude(it) || outroPaga(it))) } }.joinToString("; ")
/** "20 no pix e o resto na entrega": uma parte ou um valor fica para a porta. */
private fun parteNaPorta(trecho: String): Boolean = trechosDoPagamento(trecho, null).any { t -> t.indices.any { i -> comEleSePaga(t, i) { false } } }
private fun trechosDoPagamento(recado: String, escolhido: Pagamento?): List<List<String>> =
    CENTAVOS.replace(CADA_UM.replace(nomeSimples(semOQueACasaConfere(recado, escolhido)), "cadaum"), "$1").replace("/", " ou ").split(FIM_DO_TRECHO).map { t -> t.split(ENTRE_PALAVRAS).filter { it.isNotEmpty() } }

/** "Cada um paga a sua": sem dizer a forma, a conta já é de cada pessoa. */
private fun cadaUmPaga(palavras: List<String>): Boolean = palavras.indices.any { i -> palavras[i] == "cadaum" && (i + 1..i + 2).any { palavras.getOrNull(it).orEmpty().startsWith("pag") } }

internal fun formasDitas(recado: String, escolhido: Pagamento?): FormasDitas {
    val citadas = mutableSetOf<Pagamento>()
    val pagas = mutableListOf<String>()
    var comParte = false
    var deAlguem = false
    val trechos = trechosDoPagamento(recado, escolhido)
    val temParte = temParteDaConta(trechos)
    for (palavras in trechos) {
        if (trocoDeAlguem(palavras) || cadaUmPaga(palavras)) deAlguem = true
        for ((i, palavra) in palavras.withIndex()) {
            val forma = formaEm(palavras, i) ?: continue
            if (claramenteNao(palavras, i, temParte)) continue
            var j = i - 1
            while (j >= 0 && palavras[j] in LIGA) j--
            val antes = palavras.getOrNull(j)
            if (antes in NAO_E_COM_ELA || antes in E_OUTRA_COISA || emVezDe(palavras, j)) continue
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
    var j = i + 1
    while (palavras.getOrNull(j) in LIGACAO_DO_CARTAO) j++
    if (palavras.getOrNull(j) == "feliz") j++
    var k = i - 1
    var pulos = 0
    while (k >= 0 && pulos < 2 && palavras[k] in ANTES_DE_ESCREVER_CARTAO) { k--; pulos++ }
    val escreve = (palavras[i] == "cartao" || palavras[i] == "cartoes") && palavras.getOrNull(k) in ESCREVE_CARTAO
    return (palavras.getOrNull(i + 1) == "nao" && palavras.getOrNull(i + 2) in PIX_QUE_FALHOU) ||
        palavras.getOrNull(j) in CARTAO_DE_PAPEL_PALAVRAS || escreve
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
/** Frase só destas não diz nada à cozinha. No singular, como as de [soComida]. */
internal val DE_PAGAR: Set<String> = (PALAVRA_DE_PAGAR.keys + LIGA + PARTE_DA_CONTA + E_OUTRA_COISA + ENTRE_DEVOLVE_E_A_FORMA + POE_NELA + E_DELE + PIX_QUE_FALHOU + OUTRA_PALAVRA_DE_PAGAR.keys + ENTRE_NAO_E_A_FORMA + ENTREGADOR + NA_PORTA + JA_FEZ + DEU_ERRO + REAIS + FIZ_O_PIX +
    palavrasDe("chave novo errada dando vezes te dou levo fez agorinha esqueceu bloqueou veio taxa fui buscar endereco sem saber se aceita aceitam") - "portaria").map { it.removeSuffix("s") }.toSet()
