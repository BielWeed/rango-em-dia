package com.barberflow.app.cardapio

/**
 * O prato que ele escreve enquanto o robô pergunta outra coisa ("e uma coca" na pergunta do tamanho, do bairro ou do pagamento). Ali nada é
 * escolhido nem guardado: ele lê que não foi anotado, com as palavras dele, e quando pedir. No carrinho, a procura mostra o prato e pergunta.
 */

/** Os pratos que a frase achou de verdade: palpite ("É um desses?"), característica, pergunta e recado não contam. */
private fun achadosDe(escrito: String, loja: LojaNoTurno): List<String> {
    if (escrito.none(Char::isLetter) || !podeProcurar(escrito, loja) || procuraCaracteristica(escrito)) return emptyList()
    // Num pedido vazio, para o que já está no carrinho não mudar o que se acha.
    val m = (procurarNoCardapio(Pedido(), escrito, null, loja, noMenu = true) as? Andamento.Falar)?.pedido?.montagem ?: return emptyList()
    return if (m.tela != Tela.BUSCA || m.tipoDeAchado == TipoDeAchado.TALVEZ) emptyList() else m.achados.map { parseSabor(it)?.first ?: it.removePrefix("item:") }
}

/** "Coca", "e uma coca", "quero uma feijoada também": a frase acha um prato. "Capricha no feijão", "troca a coca" e "tem coca?" não. */
fun achaPrato(escrito: String, loja: LojaNoTurno): Boolean = '?' !in escrito && achadosDe(escrito, loja).isNotEmpty()

/** A frase inteira é só prato, e nenhum deles é o que está sendo montado ([p]). "Uma coca pra minha vó que tem gastrite" conta outra coisa. */
fun soOutroPrato(escrito: String, p: Pedido, loja: LojaNoTurno): Boolean {
    if ('?' in escrito || !Fechador(loja, null).todasConhecidas(escrito)) return false
    val achados = achadosDe(escrito, loja)
    val deste = p.montagem.rascunho?.itemId ?: p.montagem.linha?.let { p.montagem.carrinho.getOrNull(it) }?.itemId
    return achados.isNotEmpty() && (p.parte != Parte.MONTANDO || (deste !in achados && p.montagem.escolhidos.none { it.removePrefix("item:") in achados }))
}

/**
 * "Coca também", "traz a coca": o prato e o pedido dele, sem mais nada. Qualquer outra palavra ("feijoada com pouco arroz", "strogonoff bem
 * passado") é recado, e o que já ia para a cozinha continua indo. A lista é só a das palavras de pedir: na dúvida, a cozinha lê.
 */
fun soPedeOPrato(escrito: String, loja: LojaNoTurno): Boolean {
    val achados = achadosDe(escrito, loja).toSet()
    val doPrato = loja.casa.cardapio.itens.filter { it.id in achados }.flatMap { PALAVRA.findAll(nomeSimples(it.nome)).map { p -> p.value.removeSuffix("s") } }.toSet()
    return doPrato.isNotEmpty() && PALAVRA.findAll(nomeSimples(escrito)).map { it.value }.all { it.length <= 1 || it.all(Char::isDigit) || it in DE_PEDIR || it.removeSuffix("s") in doPrato }
}

private val PALAVRA = Regex("[a-z0-9]+")
private val DE_PEDIR = (
    "um uma uns umas dois duas tres quatro cinco seis mais tambem outro outra so de da do das dos os as com quero queria quer vou querer me ve ver " +
        "manda mandar mande traz traga trazer bota botar bote poe por ponha coloca colocar coloque adiciona adicionar acrescenta acrescentar inclui incluir pega " +
        "favor pf pfv pra para mim ai la"
    ).split(' ').toSet()

private val DO_ITEM = setOf(Tela.QUANTAS, Tela.COMO_QUER, Tela.ETAPA, Tela.QUANTIDADE, Tela.INGREDIENTES, Tela.QUAL_ETAPA)
private val DO_FECHAMENTO = setOf(Parte.RECEBER, Parte.BAIRRO, Parte.ENDERECO, Parte.CONFERE_ENDERECO, Parte.PAGAMENTO, Parte.TROCO, Parte.RESUMO)

/** O que ele lê sobre o outro prato, na pergunta de agora. `null`: nesta tela a frase segue como sempre. */
fun avisoDeOutroPrato(escrito: String, p: Pedido, loja: LojaNoTurno): String? {
    val naoAnotei = "$AINDA_NAO_ANOTEI\"${fraseLimpa(escrito, NAS_ASPAS)}\"."
    return when {
        p.parte == Parte.MONTANDO && p.montagem.tela !in DO_ITEM -> null
        p.parte != Parte.MONTANDO && p.parte !in DO_FECHAMENTO -> null
        // "Vou buscar, 2 marmitas" muda a entrega para retirada.
        Fechador(loja, null).falaDeRetirada(escrito) || (p.parte == Parte.ENDERECO && podeSerORua(escrito)) -> null
        !soOutroPrato(escrito, p, loja) -> null
        p.parte == Parte.MONTANDO -> "$naoAnotei Termine este item primeiro e depois escreva de novo, que eu procuro."
        p.parte == Parte.RESUMO && "itens" in p.mostrados -> "$naoAnotei ${TelasDoFechamento.paraMudarOPedido(p.mostrados.indexOf("itens") + 1)}"
        else -> "$naoAnotei ${TelasDoFechamento.MUDE_NO_RESUMO}"
    }
}

/** A opção que ele escreveu antes de ler a pergunta: nada foi marcado. */
fun avisoDeOpcaoSemLer(escrito: String): String = "$AINDA_NAO_MARQUEI\"${fraseLimpa(escrito, NAS_ASPAS)}\". Escolha pelo número:"

/** Em outra tela o número e o "termine este item" já não valem: fica só o que não foi anotado. */
internal fun soOQueNaoAnotou(linha: String): String = NAO_ANOTADO.find(linha)?.value ?: linha

private const val AINDA_NAO_ANOTEI = "Ainda não anotei "
private const val AINDA_NAO_MARQUEI = "Ainda não marquei "
private const val NAS_ASPAS = 60
private val NAO_ANOTADO = Regex("^Ainda não (?:anotei|marquei) \"[^\"]*\"\\.")
