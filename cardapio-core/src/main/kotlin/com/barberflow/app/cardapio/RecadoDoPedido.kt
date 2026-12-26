package com.barberflow.app.cardapio

/*
 * Com um pedido já na casa, o que o cliente escreve é recado para ela, menos o que é claramente outra coisa. As perguntas daqui dizem o
 * que é outra coisa, e funcionam do mesmo jeito: tira da frase o que o robô sabe responder e olha o que SOBROU. Sobrou alguma
 * palavra que ninguém previu? Não é claro, e quem lê é a casa. Por isso a lista que cresce é a do que o robô entende, e nunca a de recados.
 */

private fun palavras(texto: String) = texto.split(' ').filter { it.isNotEmpty() }.toSet()
private val SEPARA = Regex("[^a-z0-9]+")

/** Palavras que ligam a frase e não trazem assunto. "Sem", "não", "meu", "quero", "pode" e "posso" ficam de fora de propósito: trazem. */
val PALAVRAS_DE_LIGACAO: Set<String> = palavras(
    "a o as os um uma uns umas de do da dos das no na nos nas em e ou que q para pra pro pras pros por pelo pela ao com ate se eu " +
        "voces voce vcs vc ces ai aqui la ja ainda hoje agora so tambem isso esse essa este esta ta tao estao estou to sao eh ser sera era seria foi ne hein " +
        "oi oie ola opa ei alo bom boa dia tarde noite tudo bem moca moco amigo amiga gente pessoal favor pf pfv obrigado obrigada obg valeu vlw entendi entendido legal show bola",
)

private val PERGUNTA_DITA = Regex("\\b(q|que|qual|quais|quanto|quanta|quantos|quantas|como|quando|onde|aonde|voces|voce|vcs|vc|ces|tem|aceita\\w*|sera)\\b")
/** O que a casa cadastrou: pagamento, entrega, lugar e horário. "Entregador", "troco" e "maquininha" não: disso o robô não sabe. */
private val DO_CADASTRO = palavras(
    "qual quais quanto quanta quantos quantas como onde aonde quando tem ter teria tempo hora horas horario horarios " +
        "aceita aceitam aceitando trabalha trabalham pagamento pagamentos forma formas pagar paga cartao cartoes credito debito pix dinheiro " +
        "entrega entregas entregam entregar entregando faz fazem taxa taxas frete bairro bairros valor valores preco custa cobra cobram minimo leva cidade regiao " +
        "fica ficam endereco restaurante loja casa retirada retiram funciona funcionam funcionando aberto aberta abertos abertas fechado fechados fecha fecham fechar abre abrem abrir vao vai " +
        "amanha natal ano novo feriado feriados vespera cozinha segunda terca quarta quinta sexta sabado domingo feira domingos sabados",
)

private fun sobra(texto: String, conhecidas: Set<String>): List<String> = texto.split(SEPARA).filter { it.isNotEmpty() && it !in PALAVRAS_DE_LIGACAO && it !in conhecidas }

/** "Vocês aceitam cartão?", "entrega no Centro?": pergunta que o cadastro da casa responde inteira. "Entrega no meu trabalho?" sobra, e não é. */
fun respondidaPorInteiro(dito: String, loja: LojaNoTurno): Boolean {
    // Do vale-refeição e do fiado o cadastro não sabe: com o pedido já na casa, ela responde.
    if (falaDeVale(dito) || falaDePagarDepois(dito)) return false
    val pergunta = ME_DIZ.replace(dito, "")
    if ('?' !in dito && pergunta == dito && !PERGUNTA_DITA.containsMatchIn(dito)) return false
    return (respostaDaCasa(dito, loja, comPromocao = false) != null || perguntaDeHorario(dito, loja)) && !PEDE_O_PIX.containsMatchIn(dito) && !PERGUNTA_SE_DA.containsMatchIn(dito) && soSobreACasa(pergunta, loja)
}
/** "Tem como pagar no cartão?" quer mudar o pedido dele: "aceitamos cartão" se leria como um sim. */
private val PERGUNTA_SE_DA = Regex("\\b(?:(?:tem|teria) como|(?:da|daria) (?:pra|para))\\b")
/** "Me passa o endereço de vocês", "fala o horário". */
private val ME_DIZ = Regex("\\b(me )?(fala|diz|informa|passa|manda) (?=((o|a|os|as|qual) )*(endereco|horarios?|taxas?|frete|bairros?|valor d[ao] (entrega|frete|taxa))\\b)")

/** Nada na frase além do que a casa cadastrou: pagamento, bairro, taxa, endereço e horário. */
fun soSobreACasa(dito: String, loja: LojaNoTurno): Boolean {
    val semLugares = semNomes(dito, loja.bairros.filter { it.id != OUTRO_BAIRRO }.map { it.nome }.filterNot { nomeSimples(it).startsWith("outr") })
    if (ENDERECO_DA_ENTREGA.containsMatchIn(dito) && !ENDERECO_DA_CASA.containsMatchIn(dito)) return false
    // "Fecham às 22h?" é do horário. Número solto pode ser a casa dele, ou o troco.
    return sobra(semLugares, DO_CADASTRO).all { falaDeHorarioDaCasa(dito, loja) && HORA_ESCRITA.matches(it) }
}
/** "Qual o endereço da entrega?" e "onde vão entregar?" são sobre o pedido dele, e não o da casa. */
private val ENDERECO_DA_ENTREGA = Regex(
    "\\bendereco\\b.*\\bentreg|\\bentreg\\w*\\b.*\\bendereco\\b|\\bonde\\b.*\\b(vai|vao) (me )?entregar\\b|\\b(vai|vao) (me )?entregar\\b.*\\bonde\\b" +
        "|\\bendereco (que )?((ta|esta|tem|ficou|foi|consta)\\b(?! (aberto|fechado|certo|errado))|(eu )?(passei|mandei|coloquei|dei|botei)\\b)",
)
private val ENDERECO_DA_CASA = Regex("\\bendereco (de voces|de vcs|d[ao] (loja|casa|restaurante))\\b")
/** "Qual o pix?" quer a chave, e "aceitamos Pix" não responde. */
private val PEDE_O_PIX = Regex("\\b(qual|cade|passa|manda)\\b.*\\bpix\\b(?!.*\\baceita)")
private val HORA_ESCRITA = Regex("\\d{1,2}(h|hs|hrs|h\\d{2})")

/** Comida e bebida que qualquer casa pode vender. O cardápio dela soma os nomes dela a isto. */
private const val COMIDA_DE_TODA_CASA = "marmit\\w*|quentinhas?|pizzas?|lanches?|hambur\\w*|burger\\w*|past(?:el|eis)|esfi(?:rr|h)as?|acais?|sushis?|temakis?|coxinhas?|salgad(?:o|os|inhos?)|espet\\w*|bolos?|doces?|sorvetes?|" +
    "porc(?:ao|oes)|combos?|macarr\\w*|feijoadas?|churrascos?|hot dogs?|cachorros? quentes?|kibes?|quibes?|yakisobas?|pratos?(?! d[oe] (?:dia|hoje))|comidas?"
private val COMIDA_CITADA = Regex("\\b(?:$COMIDA_DE_TODA_CASA|sobremesas?|bebidas?|refri\\w*|cocas?(?: cola)?|guaranas?|fantas?|sucos?|aguas?|cervejas?|x (?:salada|bacon|burger|tudo|egg))\\b")
/** Sozinhos ("uma calabresa") podem corrigir o que ele já pediu. Junto do prato, só dizem como ele quer. */
private val SABOR_CITADO = Regex("\\b(?:frango|carne|bife|peixe|calabresa|queijo|bacon|batatas?|feijao|arroz|sal|chocolate|morango)\\b")
private val BEBE_SE = Regex("\\b(bebidas?|aguas?|sucos?|refri\\w*|cocas?|guaranas?|fantas?|cervejas?|cha|limonadas?|vitaminas?)\\b")
private val NAO_E_NOME = PALAVRAS_DE_LIGACAO + DO_CADASTRO + palavras("outro outros dois duas tres quatro cinco seis sete oito nove dez doze vinte trinta cento meia meio mini mais menos sem nao quero queria pode posso manda pedido pedidos hoje promocao combinado certo")

private fun formas(nome: String): List<String> = listOf(nome, nome.removeSuffix("s"), nome.removeSuffix("es"), nome + "s", nome + "es") +
    listOfNotNull(if (nome.endsWith("eis")) nome.dropLast(3) + "el" else null, if (nome.endsWith("el")) nome.dropLast(2) + "eis" else null,
        if (nome.endsWith("oes")) nome.dropLast(3) + "ao" else null, if (nome.endsWith("ao")) nome.dropLast(2) + "oes" else null)

private val SO_COMIDA = Regex(COMIDA_DE_TODA_CASA)
private fun nomesAVenda(loja: LojaNoTurno): List<String> = loja.casa.cardapio.let { c ->
    (c.itens.filter { it.ativo }.map { it.nome } + c.categorias.filter { it.ativa }.map { it.nome }).map { semHifen(nomeSimples(it)).trim() }
}
private fun emTodasAsFormas(nomes: Collection<String>): Set<String> = nomes.filter { it.length >= 3 && it !in NAO_E_NOME }.flatMap(::formas).filter { it.length >= 3 && it !in NAO_E_NOME }.toSet()

/** "Pastel", "esfirra", "temaki": a casa escreve "Pastel de carne", e o cliente pede só pelo começo. Vale o começo que é comida ou que se repete. */
internal fun familiasDePrato(loja: LojaNoTurno): Set<String> = nomesAVenda(loja).map { it.split(SEPARA).first() }.groupingBy { it }.eachCount()
    .filter { (nome, vezes) -> vezes >= 2 || SO_COMIDA.matches(nome) }.keys.let(::emTodasAsFormas)

/** Pratos e categorias à venda, inteiros e pela família. */
private fun pratosDaCasa(loja: LojaNoTurno): Set<String> = emTodasAsFormas(nomesAVenda(loja)) + familiasDePrato(loja)

private fun umDestes(nomes: Collection<String>) = nomes.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

/**
 * As regras da conversa falam de marmita e de lanche. Aqui o prato de cada casa vira um deles, para "cadê meu pastel?", "mais 2 esfirras" e
 * "não quero mais o sushi" valerem o mesmo que "cadê minha marmita?". Bebida guarda o nome: "cancela a coca" tira um item, e não o pedido.
 */
fun comoMarmita(dito: String, loja: LojaNoTurno): String {
    val nomes = pratosDaCasa(loja).filterNot(BEBE_SE::containsMatchIn)
    val prato = Regex("\\b(?:(meus?|os?|uns?|dois|nos?|dos?|aos?|esses?|estes?|outros?|novos?|algum) )?(?:${umDestes(nomes).ifEmpty { "marmita" }}|$COMIDA_DE_TODA_CASA)\\b")
    return prato.replace(semHifen(dito)) { achado ->
        val antes = achado.groupValues[1]
        val nome = achado.value.removePrefix(antes).trim()
        when {
            nome == "comida" || nome == "comidas" -> achado.value
            antes.isEmpty() -> if (nome.endsWith("s")) "marmitas" else "marmita"
            else -> "$antes ${if (nome.endsWith("s")) "lanches" else "lanche"}"
        }
    }
}

private const val QUERO_COMPRAR = "(?:quero|queria|vou querer|gostaria de|preciso de|(?:quero|queria|gostaria de|vou) (?:pedir|comprar|encomendar)|(?:me )?(?:ve|manda|mande|faz|faca|separa|anota))"
private const val TANTAS = "(?:uma?|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez|\\d{1,2}(?: ?x)?)"
private const val TAMANHO_SO = "pp?|m|gg?|grandes?|medi[ao]s?|pequen[ao]s?"
/** Só no fim da compra. "Já" e "agora" não: também são de quem cobra a que foi recusada. */
private const val FIM_DA_COMPRA = "(?:,? (?:ai|(?:pra|para) (?:hoje|viagem|entrega|entregar|retirada|retirar)))?"
/** Compra inteira cabe numa linha. O que passa disto conta alguma coisa, e quem lê é a casa. */
private const val COMPRA_MAIS_LONGA = 160

/**
 * "Quero uma marmita", "me vê 2 marmitas de frango sem cebola, por favor": a frase INTEIRA é a compra, com quantas e o quê, e nada além do que
 * está no cardápio. Sobrou qualquer palavra ("quero as 2 marmitas ou os 40 reais", "quero minhas 2 marmitas"), não é.
 */
fun compraInteira(dito: String, loja: LojaNoTurno): Boolean {
    val frase = semEducacao(semHifen(dito)).trim()
    if (frase.length > COMPRA_MAIS_LONGA) return false
    val pratos = "(?:${umDestes(pratosDaCasa(loja)).ifEmpty { "marmita" }}|${COMIDA_CITADA.pattern})(?![a-z0-9])"
    val doPrato = umDestes(emTodasAsFormas(loja.casa.cardapio.lista.map { semHifen(nomeSimples(it.nome)) }) + INGREDIENTES)
    // `?>`: cada pedaço é lido de um jeito só, e uma frase que não fecha não prende o robô.
    val mais = "(?>(?: e |, ?e |, ?| )(?:(?:de|com|sem) )?(?:$TANTAS (?:de )?)?(?:$pratos|(?:$doPrato|${SABOR_CITADO.pattern}|$TAMANHO_SO)(?![a-z0-9])))*"
    val compra = Regex("(?:(?:eu )?$QUERO_COMPRAR )?$TANTAS (?>$pratos)$mais$FIM_DA_COMPRA[ .,!]*")
    return compra.matches(frase)
}

private const val QUANTAS_COMIDAS = "(?:$TANTAS|\\d+|(?:meia |uma )?duzias?|(?:um )?par|mais)"
/** "As 2 marmitas são pro vizinho" e "uma marmita vai pra portaria" contam o que fazer com a que já está pedida. */
private val JA_PEDIDA = Regex("\\b(?:sao|vai|vao|ficam?|estao|vem|precisa\\w*|d?el[ae]s?|e (?:pra|pro|para|do|da))\\b")
/** O jeito de preparar e o que vai na mesa são da cozinha: "um pouco de arroz", "o bife bem passado", "corta em 4 pedaços". */
private val DA_COZINHA = Regex("\\b(?:pouc\\w*|pouquinh\\w*|separad\\w*|(?:por|em) cima|por baixo|a parte|picad\\w*|cortad\\w*|cort[ae]|divid\\w+|pedac\\w*|garfos?|facas?|colher\\w*|talher\\w*|guardanapos?|copos?|pot(?:e|inho)s?)\\b")

/**
 * Pede comida, com quantas, o tamanho ou "quero" antes dela, ou começando pelo prato: "meia dúzia de x burguer pra galera", "uma pequena de bife",
 * "marmita grande de bife". No papel ela apareceria sem a conta cobrar. "Capricha no feijão" e "manda bastante farofa" não pedem outra comida.
 */
fun pedeComida(dito: String, loja: LojaNoTurno): Boolean {
    val frase = semEducacao(semHifen(dito)).trim(' ', '.', '!')
    val quer = PEDE_COMPRANDO.containsMatchIn(frase)
    if (frase.length > COMPRA_MAIS_LONGA || DA_COZINHA.containsMatchIn(frase) || (!quer && JA_PEDIDA.containsMatchIn(frase))) return false
    val prato = "(?:${umDestes(pratosDaCasa(loja)).ifEmpty { "marmita" }}|${COMIDA_CITADA.pattern}|x ?burg\\w*)(?![a-z0-9])"
    val comida = "(?:$prato|(?:${umDestes(emTodasAsFormas(loja.casa.cardapio.lista.map { semHifen(nomeSimples(it.nome)) }) + INGREDIENTES)}|${SABOR_CITADO.pattern})(?![a-z0-9]))"
    val tamanho = "(?:$TAMANHO_SO)(?![a-z0-9])"
    return Regex("(?<!\\b(?:as|os|das|dos|nas|nos|essas|esses|minhas|meus) )\\b$QUANTAS_COMIDAS (?:de )?(?:$tamanho|(?:lata|garrafa)s?(?: de)?|(?:$tamanho )?$comida|de cada)").containsMatchIn(frase) ||
        Regex("\\b$QUERO_COMPRAR (?:(?:so|ai|mais) )*(?:(?:a|o) )?(?:$tamanho (?:de |com |meio |e )?|(?:$tamanho )?$prato)").containsMatchIn(frase) ||
        Regex("^(?:$prato (?:$tamanho|de |com |mei[ao] |\\d|$comida)|$tamanho (?:de |com )$comida)").containsMatchIn(frase)
}

/** Fala de prato, bebida ou sabor, comprando ou não. */
fun citaComida(dito: String, loja: LojaNoTurno): Boolean = semHifen(dito).let {
    COMIDA_CITADA.containsMatchIn(it) || SABOR_CITADO.containsMatchIn(it) || semUmDestes(it, pratosDaCasa(loja)) != it
}

/** Nome de prato, bebida ou categoria da casa. O sabor sozinho ("o feijão") fica de fora: tirar o feijão é recado, e tirar a coca não é. */
internal fun citaPrato(dito: String, loja: LojaNoTurno): Boolean = semHifen(dito).let { COMIDA_CITADA.containsMatchIn(it) || semUmDestes(it, pratosDaCasa(loja)) != it }

private val DE_COMPRA = palavras(
    "tem teria vende vendem vendendo fazem faz serve servem trabalham custa custam preco precos valor valores quanto quantas quantos quais qual como sabor sabores tamanho tamanhos opcao opcoes " +
        "cardapio menu comer comprar pedir encomendar quero queria gostaria querer mais outra outro outras outros me ve manda mande mandem mandar anota anotar separa vem vou vao vai dar da pessoa pessoas " +
        "grande grandes pequena pequeno pequenas pequenos media medio medias medios inteira meia mini p m g gg x ver olhar saber mostra mostrar passa passar envia enviar link lata litro litros gelada gelado mini buscar retirar levar viagem desconto promocao barato barata dois duas tres quatro cinco seis dez",
)
private val PERGUNTA_DA_VENDA = Regex("\\b(tem(?! (como|jeito|que))|teria|vendem?|fazem|servem?|trabalham com|quanto custa|quais|o que (vem|tem|vai)|qual (e )?(o |a )?(valor|preco|sabor|cardapio))\\b")
private val COISA_DE_COMPRA = Regex("\\b(cardapio|menu|sabor|sabores|precos?|opcao|opcoes|tamanhos?|comer|serve quantas|tem hoje|tem pra hoje)\\b|\\b(valor|preco|custa|quanto e) (d?[ao]s? )?(p|m|g|grande|pequen[oa]|medi[oa]|inteira|meia)\\b")
/** "Manda a marmita", "as 2 marmitas": com artigo, é a que ele já pediu. "E uma coca" continua aquele pedido. */
private val A_QUE_JA_PEDIU = Regex("^(?:(?:e |(?:manda|mande|mandem|traz|traga) )?(?:o(?! que\\b)|a|os|as|meus?|minhas?)|e (?:mais )?(?:uma?|dois|duas|\\d+)) ")

/** "Era só uma marmita" corrige o que ele pediu. "Opção três" escreve por extenso uma opção que o robô não leu. */
private val CORRIGE_QUANTAS = Regex("^\\W*((mas|na verdade|e|eh|oi|ola)\\W+)*(era|eram|foi|foram|sao|so|somente|apenas)\\b|^\\W*((a|na) )?opcao (uma?|dois|duas|tres|quatro|cinco)\\W*$")
private val PEDE_COMPRANDO = Regex("\\b(quero|queria|gostaria|manda|mande|mandem|me ve|vou querer|preciso)\\b")
private fun semUmDestes(frase: String, nomes: Set<String>): String = if (nomes.isEmpty()) frase else Regex("\\b(?:${umDestes(nomes)})\\b").replace(frase, " ")

/** Quer comprar mais, e a frase não diz outra coisa. "Quero pequena" e "manda outra" não citam prato, e podem ser do pedido que já existe. */
fun compraClara(dito: String, loja: LojaNoTurno): Boolean {
    if (NESTE_PEDIDO.containsMatchIn(dito)) return false
    if (pedeOutroPedido(dito, loja)) return true
    // "Quero uma marmita pra minha mãe": para quem é não muda a compra.
    val frase = semHifen(if (QUERO.containsMatchIn(dito)) PARA_ALGUEM.replace(dito, " ").trim() else dito)
    if (CORRIGE_QUANTAS.containsMatchIn(frase) && !PEDE_COMPRANDO.containsMatchIn(frase)) return false
    val c = loja.casa.cardapio
    val semPratos = COMIDA_CITADA.replace(semUmDestes(frase, pratosDaCasa(loja)), " ")
    val citaPrato = semPratos != frase
    val semSabores = SABOR_CITADO.replace(semUmDestes(semPratos, emTodasAsFormas(c.lista.map { semHifen(nomeSimples(it.nome)) })), " ")
    if (!citaPrato && !COISA_DE_COMPRA.containsMatchIn(frase)) return false
    val pergunta = PERGUNTA_DA_VENDA.containsMatchIn(frase)
    if (A_QUE_JA_PEDIU.containsMatchIn(semEducacao(frase)) && !pergunta) return false
    // "Quero 2 marmitas de frango, pix, Rua Nova, 12": pedido inteiro numa frase, com quantidade e verbo.
    if (PEDE_COMPRANDO.containsMatchIn(frase) && pedidoEmFrase(dito, loja) && dizQuantos(dito, loja)) return true
    val resto = sobra(semSabores, DE_COMPRA).filterNot { it.length <= 2 && it.all(Char::isDigit) }
    // "Vocês fazem marmita fitness?" continua sendo da venda. Talher e troco são do pedido dele.
    return resto.isEmpty() || (pergunta && citaPrato && resto.size == 1 && resto.single() !in COISA_DA_MESA)
}

/**
 * "Quero fazer outro pedido", "o mesmo de sempre". "Vou pedir pro meu marido receber" não. "Posso pedir" sozinho não diz de qual pedido fala:
 * tira a compra da frase, e o que sobra ("sem cebola", "mais molho") é do que já existe. [naTelaDoPedido]: ele acabou de confirmar, e o
 * prato citado também é para aquele.
 */
fun pedeOutroPedido(escrito: String, loja: LojaNoTurno, naTelaDoPedido: Boolean = false): Boolean {
    // "Quero pedir pra minha mãe" compra para ela. "Vou pedir pra minha mãe" fala com ela, e "...pra minha mãe receber" ainda sobra.
    val dito = if (QUER_PEDIR.containsMatchIn(escrito)) PARA_ALGUEM.replace(escrito, " ").trim() else escrito
    if (mudaOPedidoFeito(dito, loja) || PEDE_UM_FAVOR.containsMatchIn(dito) || NESTE_PEDIDO.containsMatchIn(dito)) return false
    if (OUTRO_PEDIDO.containsMatchIn(dito) || pedeRepetir(dito, loja) || ANOTA_O_PEDIDO.containsMatchIn(dito)) return true
    if (dito.trim() == "pedido" || sobra(dito, emptySet()).toSet() in PEDIDO_E_SO) return true
    return PEDIR_CLARO.findAll(dito).any { it.value != "cardapio" } && sobraSoCompra(dito, loja, naTelaDoPedido)
}
private fun sobraSoCompra(dito: String, loja: LojaNoTurno, semPrato: Boolean): Boolean {
    val resto = semHifen(PEDIR_CLARO.replace(OUTRO_PEDIDO.replace(dito, " "), " "))
    val semPratos = SABOR_CITADO.replace(COMIDA_CITADA.replace(semUmDestes(resto, pratosDaCasa(loja)), " "), " ")
    if (semPrato && (semPratos != resto || QUANTIA.containsMatchIn(resto) || COMO_RECEBE_E_PAGA.containsMatchIn(resto))) return false
    val semOpcoes = semUmDestes(semPratos, emTodasAsFormas(loja.casa.cardapio.lista.map { semHifen(nomeSimples(it.nome)) }))
    return sobra(semOpcoes, DE_COMPRA + DO_CADASTRO + DO_PROXIMO).none { it.length > 2 || !it.all(Char::isDigit) }
}
private val QUER_PEDIR = Regex("\\b(quero|queria|gostaria de|posso|vim) (pedir|comprar|fazer)\\b")
private val PARA_ALGUEM = Regex(
    "\\b(pra|para|pro|pras|pros) ((o|a|os|as|um|uma) )?((meus?|minhas?|outr[ao]s?) )?(pessoas?|mae|pai|pais|marido|mulher|espos[oa]|filh[oa]s?|irma|irmas|irmao|irmaos|amig[oa]s?|vizinh[oa]s?|sogr[oa]|" +
        "avo|namorad[oa]|noiv[oa]|sobrinh[oa]s?|prim[oa]s?|ti[oa]s?|cunhad[oa]|net[oa]s?|chefe|colegas?|familia|criancas?)\\b",
)

/** "Já paguei, quero fazer outro pedido": tira o pagamento, e o que sobra é só a compra. "...e é apto 32" não: isso a casa precisa ler. */
fun pagouEQuerOutro(dito: String, loja: LojaNoTurno, naTelaDoPedido: Boolean): Boolean {
    val (pagamento, resto) = dito.split(OUTRA_ORACAO).partition(::dizQuePagou)
    val compra = resto.joinToString(" ").trim()
    return pagamento.isNotEmpty() && (pedeOCardapio(compra) || (pedeOutroPedido(compra, loja, naTelaDoPedido) && sobraSoCompra(PARA_ALGUEM.replace(compra, " "), loja, naTelaDoPedido)))
}
/** [compra]: só o pedido de comprar, para a conversa seguir como se ele tivesse dito apenas isso. [recado]: o que mais ele escreveu, e em [sobrou] as palavras dali que não são da compra. */
class OutroPedido(val compra: String, val recado: String, val sobrou: List<String>)

/**
 * "É apto 32, quero fazer outro pedido", "o mesmo de sempre, minha mãe vai receber". `null`: não pede outro pedido, ou pede "nesse". O prato dito
 * junto é da compra, menos o que vem antes dela [naTelaDoPedido] feito, que pode ser para ele.
 */
fun outroPedidoComRecado(dito: String, loja: LojaNoTurno, naTelaDoPedido: Boolean): OutroPedido? {
    if (NESTE_PEDIDO.containsMatchIn(dito) || NAO_QUER_OUTRO.containsMatchIn(dito)) return null
    val outro = PEDE_OUTRO.find(dito)
    // "Cadê meu pedido? o mesmo de sempre": a pergunta é da outra oração.
    val achado = outro ?: O_DE_SEMPRE.find(dito)?.takeIf { pedeRepetir(oracaoEm(dito, it.range), loja) } ?: return null
    val antes = dito.substring(0, achado.range.first)
    val depois = dito.substring(achado.range.last + 1)
    val nega = if (outro == null) NAO_QUER_REPETIR.find(antes) else null
    val soRecusa = nega != null && NAO_QUERO.matchesAt(dito, nega.range.first) && !OUTRA_CONTA.containsMatchIn(nega.value) && !E_SO_POR_ORA.containsMatchIn(depois)
    val (doAntes, doDepois) = listOf(if (soRecusa) NAO_QUER_REPETIR.replace(antes, " ") else antes, PODE_MANDAR_E_SO.replace(depois, " ")).map { MANDA_O_CARDAPIO.replace(it, " ") }
    val sobrou = (if (naTelaDoPedido) sobra(doAntes, JUNTO_DA_COMPRA) else semAEscolha(doAntes, loja)) + semAEscolha(doDepois, loja)
    return OutroPedido(if (outro != null || nega != null) "quero fazer outro pedido" else "o mesmo de sempre", "$antes $depois".replace(Regex("\\s+"), " ").trimStart { !it.isLetterOrDigit() }, sobrou)
}
private fun oracaoEm(dito: String, onde: IntRange): String =
    dito.substring(0, onde.first).substringAfterLast('?').substringAfterLast(',').substringAfterLast('.').substringAfterLast('!') + dito.substring(onde.first, onde.last + 1) +
        dito.substring(onde.last + 1).let { depois -> depois.take(depois.indexOfFirst { it in ",.;!?" }.let { if (it < 0) depois.length else it + 1 }) }
/** Sem o prato, a quantidade e as opções que ele escolheu. Sem prato, "mais molho" e "120" ficam. */
private fun semAEscolha(parte: String, loja: LojaNoTurno): List<String> {
    val frase = semHifen(PARA_ALGUEM.replace(parte, " "))
    val semPratos = SABOR_CITADO.replace(COMIDA_CITADA.replace(semUmDestes(frase, pratosDaCasa(loja)), " "), " ")
    if (semPratos == frase) return sobra(frase, JUNTO_DA_COMPRA)
    val semOpcoes = semUmDestes(semPratos, emTodasAsFormas(loja.casa.cardapio.lista.map { semHifen(nomeSimples(it.nome)) }))
    return sobra(semOpcoes, JUNTO_DA_COMPRA + (DE_COMPRA - COMO_ELE_RECEBE)).filterNot { it.length <= 2 && it.all(Char::isDigit) }
}
/** Como ele quer receber e pagar o próximo, e onde. */
private const val DO_NOVO = "(,? (pra|para|de|no|na|em) (retir\\w*|buscar|entreg\\w*|viagem|pix|cartao|credito|debito|dinheiro)|,? (ness[ea]|nest[ea]|no|pro) (mesmo )?(endereco|lugar|local))*"
private val PEDE_OUTRO = Regex("\\b(vou (querer )?)?((quero|queria|gostaria de|posso) )?(fazer|faco|quero|queria|anota|pedir) (um |o |meu )?(outro|novo|mais um) pedido\\b( sem \\w+)?$DO_NOVO")
/** "Não quero mais fazer outro pedido". Em "não quero esse quero outro pedido", sem vírgula, o "não" é do pedido que a casa já tem. */
private val NAO_QUER_OUTRO = Regex("\\b(nao|n|nem) ((?!\\w+ (quero|queria) )(\\w+ ){0,2}(fazer|faco|pedir)|(eu |mais )?(quero|queria|anota)) (um |o |meu )?(outro|novo|mais um) pedido\\b")
/**
 * O "não" que vale para [O_DE_SEMPRE]: o carrinho não enche, e a lista abre. Em "não quero esse, o mesmo de sempre", o "não" é do pedido que
 * a casa já tem.
 */
private val NAO_QUER_REPETIR = Regex(
    "\\b(nao|n|nem) ((eu|hoje|agora|ainda|mais|vou|vai|vamos|quero|queria|queremos|querer|precisa|preciso|precisava|manda|mandar|mande|mandem|mandou|mandaram|faz|faca|fazer|fez|fizeram|que|pra|" +
        "e|eh|era|foi|ser|ta|esta|tava|estava|igual|parece|ficou|tem|veio|vieram|chegou|recebi|pedi|pediu) )*$",
)
/** Só "não quero" e "não vou querer" recusam a compra sem a casa precisar ler. "Não foi", "não manda", "não queria" e "não quero mais" podem ser do pedido que ela já tem. */
private val NAO_QUERO = Regex("(nao|n|nem) ((eu|hoje) )*(quero|queremos|(vou|vamos) (querer|repetir|pedir))\\b")
private val OUTRA_CONTA = Regex("\\b(mais|ainda|agora|que)\\b")
/** "Não quero o de sempre mais", sem vírgula: vale o mesmo que "não quero mais o de sempre". */
private val E_SO_POR_ORA = Regex("^ (hoje )?(mais|ainda|agora)\\b")
internal fun recusaRepetir(dito: String): Boolean = O_DE_SEMPRE.find(dito)?.let { NAO_QUER_REPETIR.containsMatchIn(dito.substring(0, it.range.first)) } == true
/** "O mesmo de sempre, pode mandar": só isso depois da compra é dela. "Pode mandar amanhã" e "esse pode mandar" não são. */
private val PODE_MANDAR_E_SO = Regex("^\\W*(pode |podem )?(me )?(manda|mandar|mandem)(\\W+(ai|logo|por favor|pf|pfv|(pra|para) mim))*\\W*$")
private val O_DE_SEMPRE = Regex(
    "\\b((vou querer|pode ser|da (pra|para)|tem como|quero|queria|gostaria de|manda|mandem|mandar|me ve|pode|faz|fazer|pedir|anota) )*" +
        "(((o|a) )?(mesm[oa] )?(meu )?(pedido )?de sempre|repet(e|ir|ia|ido|ita)( (o|a|meu|esse|este|ultim[oa]|mesm[oa]))*( pedido)?|((o|a) )?mesm[oa]( (pedido|coisa))?|igual (a|o|ao) (ultim[ao]|outr[ao])( (vez|pedido))?)" +
        "( (d[ao]|de) ((ultima|outra) vez|ultimo( pedido)?|ontem|antes|sempre))?\\b$DO_NOVO",
)
private val COMO_ELE_RECEBE = palavras("vem vou vao vai dar passa passar buscar retirar levar")
/** Sem "não" e sem "manda": "não quero esse", "não manda ainda" e "pode mandar amanhã" são do pedido que a casa já tem. */
private val JUNTO_DA_COMPRA = palavras(
    "quero queria gostaria posso pode podem consigo consegue dar tem como saber fazer faco pedir comprar pedido novo novamente vez mais outro outra me mim ajuda favor gentileza sim entao aproveitando " +
        "almoco almocar janta jantar amanha semana proxima depois cedo logo cardapio menu ver mostra separado separada diferente igual mesmo mesma",
)
private val MANDA_O_CARDAPIO = Regex("\\b(manda|mandar) (?=(me |pra mim |ai |aqui |de novo |o |seu )*(cardapio|menu)\\b)")
private val OUTRA_ORACAO = Regex("[,.;!?]+| (?=(?:quero|queria|posso|gostaria|manda|me|mostra) )")
private val OUTRO_PEDIDO = Regex("\\b(fazer|faco|quero|queria|anota) (um |o |meu )?(outro|novo|mais um) pedido\\b")
/** "Uma coca nesse", "junto", "no mesmo pedido". "Outro pedido nesse endereço" continua sendo outro. */
private val NESTE_PEDIDO = Regex("\\b(ness[ea]|nest[ea]|junt[oa]s?|(no|do|ao|pro|ess[ea]|dess[ea]|est[ea]|dest[ea]) mesmo pedido)\\b(?! (mesmo )?(endereco|lugar|local|casa|rua|bairro|horario|dia))")
private val QUERO = Regex("\\b(quero|queria|gostaria de)\\b")
private val QUANTIA = Regex("\\b(uma?|dois|duas|tres|quatro|cinco|outr[ao](?! (vez|pessoa))|\\d+)\\b")
/** "Posso pedir no cartão?" logo depois de confirmar deve ser para mudar o que acabou de fazer. */
private val COMO_RECEBE_E_PAGA = Regex("\\b(cartao|credito|debito|pix|dinheiro|troco|pag\\w*|retir\\w*|buscar|entreg\\w*)\\b")
private val DO_PROXIMO = palavras("cade posso pode fala nesse nessa neste nesta mesmo mesma pedido novo novamente vez logo cedo almoco almocar janta jantar lanchar semana proxima proximo")
private val PEDIDO_E_SO = setOf(setOf("outro", "pedido"), setOf("novo", "pedido"))
private val ANOTA_O_PEDIDO = Regex("\\banota (ai )?(o |um )?(meu )?pedido\\b")
private val PEDE_UM_FAVOR = Regex("\\bpedir (?!(pra|para) (viagem|levar|comer|hoje|amanha|agora|mais tarde|depois|(o )?almoco|almocar|(a )?janta|jantar)\\b)(pra|para|pro|ao|a|que|desculpas?|um favor)\\b")

/** "Qual o valor do Pix?", "quanto deu?", "qual o total?": o valor do pedido dele. "Quanto custa a marmita?" e "quanto é a entrega?" não. */
fun perguntaOValor(dito: String): Boolean = QUANTO.containsMatchIn(dito) && sobra(dito, DO_VALOR).isEmpty()
private val QUANTO = Regex("\\b(quanto(?! tempo)|valor|total)\\b")
private val DO_VALOR = palavras("qual quanto valor total conta deu ficou fica pagar pago devo transferir mando faco pix meu minha pedido compra tudo quero queria saber manda mandar passa fala diz me tenho tem mesmo desse deste")

/** "Por que deu esse valor?", "que taxa é essa?", "o valor é esse mesmo?": ele já sabe quanto é, e quer saber por quê. Só a casa explica. */
fun contestaOValor(dito: String): Boolean = CONTESTA_O_VALOR.containsMatchIn(dito)
private const val O_VALOR = "(?:valor|preco|total|taxa|frete|conta|cobranca)"
private val CONTESTA_O_VALOR = Regex(
    "(?:^\\W*|[,.;!?]\\W*|\\b(?:oi|ola|opa|e|mas|ue|nossa|gente|moca|moco|entao|dia|tarde|noite) )(?:por ?que|por q|pq) (?:\\w+ ){0,5}?(?:$O_VALOR|car[oa]|cobr\\w+|(?:deu|ficou) (?:ess[ea]|isso|tudo|tao|assim|mais))\\b" +
        "|\\bque $O_VALOR (?:e|eh|foi) ess[ea]\\b|(?<!\\bqual )(?<!\\bqual e )(?<!\\bquanto e )\\bess[ea] $O_VALOR\\b|\\bess[ea] (?:o|a) $O_VALOR\\b" +
        "|\\b$O_VALOR (?:e|eh|ta|esta|era|foi|deu|ficou|seria) (?:mesmo |so )?(?:ess[ea]|isso|cert[oa]|corret[oa]|errad[oa]|alt[oa]|car[oa])\\b" +
        "|\\b(?:$O_VALOR|cobr\\w+|car[oa])\\b(?: \\w+){0,3} (?:por ?que|por q|pq)\\W*$" +
        "|\\b(?:deu|ficou|cobr\\w+|custa) (?:tudo isso|isso tudo)\\b|\\b(?:tudo isso|isso tudo) (?:so )?(?:de|da|pela|pra) (?:$O_VALOR|entrega)\\b",
)

/** "Cardápio", "o que tem hoje no menu?", "quero ver o cardápio de novo". */
fun pedeOCardapio(dito: String): Boolean = O_CARDAPIO.containsMatchIn(dito) && sobra(dito, DE_COMPRA + DO_PROXIMO).isEmpty()
private val O_CARDAPIO = Regex("\\b(cardapio|menu)\\b")

/**
 * De qualquer jeito que se diga: "já paguei", "pix feito", "o comprovante já foi", "acabei de transferir". Vale na dúvida, porque quem confere
 * o dinheiro é a casa. "Vou pagar na entrega", "pago no cartão" e "como pago?" ainda não pagaram.
 */
fun dizQuePagou(dito: String): Boolean {
    val frase = FIZ_O_PEDIDO.replace(dito, " ")
    if (AINDA_NAO_PAGOU.containsMatchIn(frase)) return false
    return PAGUEI.containsMatchIn(frase) || ESTA_PAGO.containsMatchIn(frase) || ACABEI_DE_PAGAR.containsMatchIn(frase) || (!perguntaOValor(dito) &&
        ((O_PAGAMENTO.containsMatchIn(frase) && FEITO.containsMatchIn(frase)) || (MANDEI.containsMatchIn(frase) && O_DINHEIRO.containsMatchIn(frase)) || O_COMPROVANTE.containsMatchIn(frase)))
}

/**
 * A frase inteira diz que pagou, com cumprimento ou obrigado em volta. Qualquer palavra fora daqui ("quero retirar", "a mais", "não caiu",
 * "ontem", "no cartão") é assunto que só uma pessoa lê, e pergunta também: "tá pago?" quer saber se o dinheiro chegou.
 */
fun soDizQuePagou(dito: String): Boolean {
    val frase = TA_NO_FIM.replace(dito, "")
    return '?' !in EM_VOLTA_DO_PAGAMENTO.replace(frase, " ") && dizQuePagou(frase) &&
        EM_VOLTA_DO_PAGAMENTO.replace(frase, " ").split(SEPARA).all { it.isEmpty() || it in DE_QUEM_PAGOU }
}
/** "Já paguei, tá?" */
private val TA_NO_FIM = Regex("\\b(?:ta|ok|viu) ?\\?+\\W*$")
private val EM_VOLTA_DO_PAGAMENTO = Regex(
    "\\b(?:bom dia|boa tarde|boa noite|(?:tudo|td) (?:bem|bom|certo) ?\\??|(?:muito )?obrigad[oa]|por favor|agora mesmo|(?:pra|para) (?:voces?|vcs?)|o dinheiro|(?:segue|ta|esta) ai|" +
        "a gente (?:ja )?(?:pagou|fez|mandou|transferiu|depositou))(?!\\w)",
)
private val DE_QUEM_PAGOU = palavras(
    "oi oie ola opa moca moco amigo amiga pessoal gente obg valeu vlw ok certo pronto prontinho olha viu ta esta ja agora eu e o a de do da no pelo via meu tudo " +
        "paguei pagamos pago paga pagar transferi transferimos transferir depositei depositamos depositar acabei acabamos terminei consegui conseguimos " +
        "fiz fizemos fazer feito feita mandei mandamos mandar mandado mandada enviei enviamos enviar enviado enviada passei efetuei efetuado realizei realizado concluido finalizado foi segue " +
        "pix pagamento transferencia transf deposito ted comprovante comprovantes valor pedido",
)
private val FIZ_O_PEDIDO = Regex("\\b(fiz|fizemos|mandei) (o |um |meu |esse |outro )*pedido\\b")
private val AINDA_NAO_PAGOU = Regex("\\b(nao|nem) (\\w+ ){0,2}(paguei|pagamos|fiz|fizemos|mandei|enviei|transferi|depositei|consegui|feit[oa]|pag[oa])\\b")
private val PAGUEI = Regex("\\b(paguei|pagamos|pagou|pagaram|transferi|transferimos|transferiu|depositei|depositamos|depositou)\\b")
/** "Tá pago", "pix pago", "pago!". "Pago no cartão" e "como eu pago?" são de quem vai pagar. */
private val ESTA_PAGO = Regex("(?<!\\beu )(?<!\\bcomo )(?<!\\bonde )(?<!\\bquando )(?<!\\bquanto )\\bpag[oa]\\b(?! (no|na|em|com|ao|quando|quanto|como|onde|so|depois|amanha|agora|via|pelo|por|de|o|a|um|uma|dois|duas|\\d+)\\b)")
private val ACABEI_DE_PAGAR = Regex("\\b(acabei|acabamos|terminei|consegui|conseguimos)\\b.*\\b(pag\\w*|transf\\w*|deposit\\w*|pix|comprovante)\\b")
private val O_PAGAMENTO = Regex("\\b(pix|pagamentos?|transferencia|transf|deposito|ted|comprovantes?)\\b")
private val FEITO = Regex("\\b(fiz|fizemos|fez|feit[oa]|mandei|mandamos|mandou|mandad[oa]|enviei|enviamos|enviou|enviad[oa]|passei|efetuei|efetuad[oa]|realizei|realizad[oa]|concluid[oa]|finalizad[oa]|foi|caiu|segue|(ta|esta) ai)\\b|\\b(pix|pagamento|transferencia|deposito) ((ta|esta) )?(ok|certo|pronto)\\b")
private val MANDEI = Regex("\\b(mandei|mandamos|enviei|enviamos|passei)\\b")
private val O_DINHEIRO = Regex("\\b(valor|dinheiro)\\b")
private val O_COMPROVANTE = Regex("^(?!.*\\b(chave|qual|onde|como|precis\\w*)\\b).*\\bcomprovantes?\\b")

/** A frase cita pagamento? Junto de "já saiu?", num pedido no Pix, a casa também lê. */
fun falaEmPagar(dito: String): Boolean = FALA_EM_PAGAR.containsMatchIn(dito)
internal val FALA_EM_PAGAR = Regex("\\b(pix|pag\\w*|transf\\w*|deposit\\w*|comprovantes?)\\b")
