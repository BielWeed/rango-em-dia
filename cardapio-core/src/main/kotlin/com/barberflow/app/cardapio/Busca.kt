package com.barberflow.app.cardapio

import com.barberflow.app.cardapio.nomes.MAX_QUERY_LETTERS
import com.barberflow.app.cardapio.nomes.NameEntry
import com.barberflow.app.cardapio.nomes.NameMatch
import com.barberflow.app.cardapio.nomes.findByName
import com.barberflow.app.cardapio.nomes.recognizedQuery
import java.text.Normalizer
import java.util.Locale

/** O jeito como a busca casou, guardado no estado para redesenhar com o mesmo título. */
enum class TipoDeAchado { EXATO, QUIS_DIZER, TALVEZ, VARIOS, NO_LUGAR }

internal sealed interface ResultadoDaBusca {
    data class Lista(
        val tokens: List<String>,
        val tipo: TipoDeAchado,
        val procurado: String,
        val avisos: List<String> = emptyList(),
    ) : ResultadoDaBusca

    /** Achou só o que não está à venda agora, sem nenhum parecido disponível para mostrar. */
    data class EmFalta(val avisos: List<String>) : ResultadoDaBusca
}

internal const val AVISO_ALIMENTAR = "Isto é o que está escrito no cardápio. Alergia ou intolerância? Mande *falar com a casa*."

/** Palavras e frases que o cliente usa ao pedir; nunca inclui "sem". */
internal val PALAVRAS_DE_APOIO: Set<String> = setOf(
    "quero", "queria", "gostaria", "me ve", "me manda", "me traz", "me mostra", "manda", "mande", "mandem",
    "traz", "traga", "coloca", "bota", "tem", "teria", "vende", "vendem", "faz", "fazem", "serve", "servem",
    "vou querer", "vou pedir", "vou levar", "pode ser", "uma", "um", "uns", "umas", "por favor", "favor",
    "pf", "pfv", "pfvr", "hoje", "agora", "opcao", "opcoes", "prato", "pedir", "pedido", "fazer",
    "cardapio", "menu", "voces", "voce", "vcs", "vc", "eu", "algum", "alguma", "alguns", "algumas",
    "qual", "quais", "que", "ver", "mostra", "mostrar", "sabor", "sabores", "tipo", "tipos",
    "item", "itens", "algo", "coisa", "ai", "aqui", "oi", "ola", "opa", "bom dia", "boa tarde", "boa noite",
    "tudo bem", "obrigado", "obrigada", "obg", "valeu", "vlw",
)

/** Tamanho, porção e embalagem: ajudam a desempatar sem impedir o acerto quando faltam no nome. Lista fixa, nunca tirada do cardápio: é alergia. */
internal val PALAVRAS_DE_DETALHE: Set<String> = setOf(
    "pp", "p", "m", "g", "gg", "xg",
    "pequena", "pequeno", "pequenas", "pequenos", "media", "medio", "medias", "medios",
    "grande", "grandes", "gigante", "gigantes", "familia", "broto", "brotinho", "mini", "individual",
    "inteira", "inteiro", "meia", "meio", "metade",
    "lata", "latas", "latinha", "latinhas", "latao", "latoes", "garrafa", "garrafas", "garrafinha",
    "pet", "long", "neck", "longneck", "copo", "copos", "pote", "potes", "caixa", "caixas",
    "bandeja", "bandejas", "pack", "fardo",
    "ml", "mls", "l", "lt", "lts", "litro", "litros", "litrao", "litrinho",
    "gr", "grama", "gramas", "kg", "kilo", "kilos", "quilo", "quilos",
    "un", "und", "unid", "unidade", "unidades", "peca", "pecas", "fatia", "fatias", "pedaco", "pedacos",
    "porcao", "porcoes", "gelada", "gelado", "quente", "fria", "frio",
)

/** Sinônimos do restaurante. Não junta vegano com vegetariano, nem "vegetais" (yakisoba de carne tem), nem declara nada para "sem X". */
internal val EQUIVALENTES: List<Set<String>> = listOf(
    setOf("refrigerante", "refri"),
    setOf("esfirra", "esfiha"),
    setOf("hamburguer", "burguer", "hamburger", "burger"),
    setOf("marmita", "marmitex", "quentinha"),
    setOf("x", "xis"),
    setOf("bacon", "beicon", "beico"),
    setOf("feijoada", "feijuca", "feijuda"),
    setOf("strogonoff", "strogo", "estrogo"),
    setOf("coca", "coquinha"),
)

/** O que se diz em volta do prato ao pedir. Só sai da frase quando ele pede ([pedeEscrito]) e nenhum nome do cardápio usa a palavra. */
private val PALAVRAS_DE_CONVERSA: List<List<String>> = listOf(
    "por gentileza", "gentileza", "faz favor", "fazendo favor", "plis", "please", "pfv", "pff", "pls",
    "qro", "qria", "kero", "poderia", "poderiam", "podia", "pode", "podem", "consegue", "mandar", "trazer", "ver", "anotar", "anota",
    "separa", "separar", "poe", "por ai", "bota", "botar", "colocar", "prepara", "preparar", "bora", "desce", "descer", "pra descer", "vamos", "vou",
    "chefe", "chefia", "mano", "mana", "parceiro", "parceira", "patrao", "patroa", "campeao", "consagrado", "amigo", "amiga", "meu", "minha",
    "moco", "moca", "querido", "querida", "irmao", "brother", "guerreiro", "galera", "pra galera", "pra nois", "pra nos", "nois", "gente",
    "pra mim", "para mim", "p mim", "mim", "pra gente", "p gente", "pra viagem", "pra janta", "pro jantar", "janta", "jantar", "pro almoco", "pra almoco", "almoco",
    "hj", "ainda", "ta saindo", "saindo", "ta tendo", "tendo", "ta", "td bem", "td bom", "tudo bom", "tudo joia", "blz", "beleza", "fala", "eae", "e ai",
    "bem", "bastante", "bem servido", "bem servida", "servido", "servida", "caprichado", "caprichada", "caprichados", "caprichadas", "capricho", "no capricho",
    "bem quentinho", "bem quentinha", "bem quentinhos", "bem quentinhas", "geladinho", "geladinha", "geladinhos", "geladinhas", "geladas", "gelados", "trincando",
    "sequinha", "sequinho", "sequinhas", "crocante", "crocantes", "recheado", "recheada", "recheados", "recheadas", "bem passado", "passado", "passados",
    "daquele jeito", "daquela", "daquele", "jeito", "gostoso", "gostosa", "delicia", "bom", "boa", "dia", "tarde", "noite",
).map { it.split(' ') }.sortedByDescending { it.size }

/** Marcas que todo mundo chama de "refri", e que a casa cadastra só pelo nome. */
private val MARCAS_DE_REFRIGERANTE = setOf("coca", "cocacola", "guarana", "fanta", "sprite", "pepsi", "kuat", "soda", "sukita", "schweppes", "tubaina", "dolly")

private val PEDIU_ESCRITO = Regex(
    "\\b(?:quero|qro|kero|queria|qria|gostaria|manda|mande|mandar|me ve|ve ai|traz|traga|trazer|separa|bota|poe|coloca|faz|anota|bora de|desce|vou querer|vou pedir|vou levar|" +
        "tem|teria|vende|vendem|ta saindo|pode ser)\\b",
)
private const val MAX_LETRAS_DA_FRASE = 140
private val DIMINUTIVOS = listOf("zinhas", "zinhos", "zinha", "zinho", "inhas", "inhos", "inha", "inho", "zao", "zona", "ao")
private val ACOMPANHA = setOf("com", "c", "pra", "para", "p")

private val MEDIDAS = setOf(
    "ml", "mls", "l", "lt", "lts", "litro", "litros", "gr", "grama", "gramas", "g", "kg", "kilo", "kilos", "quilo", "quilos",
)

private const val MAX_PALAVRAS_TALVEZ = 3
private const val MAX_PARECIDOS = 5

private val ACENTOS = Regex("\\p{Mn}+")
private val NAO_PALAVRA = Regex("[^a-z0-9]+")
private val NAO_ABREVIADO = Regex("(?<![\\p{L}\\d])ñ(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
private val GORDURA_VEGETAL = Regex("\\b(?:[oó]leos?|gorduras?)\\s+vegeta(?:l|is)\\b", RegexOption.IGNORE_CASE)

private val RECUSAS = setOf(
    "nao", "nem", "nunca", "nada", "menos", "exceto",
    "tira", "tirar", "tire", "tirando", "retira", "retirar", "retire", "retirando",
    "remove", "remover", "remova", "removendo", "dispenso", "dispensar",
    "evito", "evitar", "evita", "evitando", "odeio", "detesto",
)
/** Só estes "sem X" são característica de produto; qualquer outro ("sem cebola") é recusa. */
private val SEM_PERMITIDO = setOf("gluten", "lactose", "acucar", "acucares", "alcool", "gas")

private val SEM_GAS = Regex("\\bsem g[aá]s\\b", RegexOption.IGNORE_CASE)
/** "Marmita pra quem fez bariátrica", "to com labirintite, me vê uma sopa": o robô não conhece toda doença, então a frase vai para a casa ler. */
private val CONTA_DE_ALGUEM = Regex(
    "\\b(?:pra|para|p) quem (?!vai|quer|gosta|ama|chega|mora|esta aqui|ta aqui)\\w+|\\bbariatric\\w*" +
        "|\\b(?:to|tou|estou|ta|esta|anda|ando) com (?!(?:muita|muito|uma|um|a|o)?\\s*(?:fome|sede|pressa|vontade|desejo|saudades?|preguica|visitas?|gente|pix|dinheiro|cartao|trocado|duvidas?|agua|larica|galera|familia|pessoal|amigos?)\\b)\\w+",
)
private val ALIMENTAR_PALAVRA = Regex("\\b(?:vegetarian[oa]s?|vegeta(?:l|is)|vegan[oa]s?|integra(?:l|is))\\b")
private val ALIMENTAR_SEM = Regex("\\bsem\\s+(?:gluten|lactose|acucar(?:es)?)\\b")

private val FALA_DE_ALGUEM = Regex("\\b(?:sou|somos|virei|estou|to|tou|e|eh|minh\\w*|meus?|noss\\w*|ele|ela|tenho|temos|como|comer|posso|pode|filh\\w*|espos\\w*|marido|mulher|amig\\w*|gravidas?|gestantes?|bebes?|criancas?)\\b")

/** O que ele procura, sem "quero" e "tem". Vazio: não sobrou nada para procurar. */
fun oQueProcura(escrito: String): String = recognizedQuery(escrito, PALAVRAS_DE_APOIO)

/** "Quero duas marmitas" e "2 marmitas": ele disse quantas, e a busca não anota quantidade. */
fun dizQuantas(escrito: String): Boolean = escrito.any(Char::isDigit) || comecaComQuantas(escrito)

/** O número vem na frente: em "coca 2 l" ele é do produto. */
fun comecaComQuantas(escrito: String): Boolean = oQueProcura(escrito).substringBefore(' ').let { it in POR_EXTENSO || VEZES.matches(it) }

/** [oQueProcura] com as letras dele: "Arroz e feijão", e não "arroz feijao". */
fun comoEscreveu(escrito: String): String {
    val procurado = oQueProcura(escrito).split(' ').toSet()
    val ditas = escrito.trim().split(Regex("\\s+"))
    val dele = ditas.indices.filter { i -> normalizar(ditas[i]).split(NAO_PALAVRA).any { it.isNotEmpty() && it in procurado } }
    if (dele.isEmpty()) return oQueProcura(escrito)
    return ditas.subList(dele.first(), dele.last() + 1).joinToString(" ").trim { !it.isLetterOrDigit() }
}

/** "Manda um x-bacon no capricho": pede, com verbo de quem compra. */
fun pedeEscrito(escrito: String): Boolean = PEDIU_ESCRITO.containsMatchIn(normalizar(escrito))

/**
 * A frase sem a conversa em volta do prato. Com "sem" (fora "sem gás") fica como está: tirar palavra ou vírgula ali
 * mudaria o que ele quer evitar.
 */
internal fun semConversa(escrito: String, c: CardapioDaCasa): String {
    if (escrito.length > MAX_LETRAS_DA_FRASE || !pedeEscrito(escrito)) return escrito
    val ditas = NAO_PALAVRA.replace(normalizar(escrito), " ").trim().split(' ')
    if (ditas.indices.any { ditas[it] == "sem" && ditas.getOrNull(it + 1) != "gas" }) return escrito
    val daCasa = palavrasDosNomes(c)
    val saida = ArrayList<String>()
    var i = 0
    while (i < ditas.size) {
        val fala = PALAVRAS_DE_CONVERSA.firstOrNull { f -> i + f.size <= ditas.size && f.indices.all { ditas[i + it] == f[it] } && f.none { it in daCasa } }
        if (fala != null) i += fala.size else saida += semDiminutivo(ditas[i++], daCasa)
    }
    // "Tem feijoada? Manda 1": o número no fim é quantidade, menos quando a casa usa ("Combo 1").
    while (saida.size > 1 && saida.last().let { it.length <= 2 && it.all(Char::isDigit) && it !in daCasa }) saida.removeAt(saida.lastIndex)
    return saida.joinToString(" ")
}

/** "Dois guaranás" no meio da frase, ou algo além do prato ("bem recheado"): a busca acha, mas não anota nada disso. */
fun dizMaisQueOPrato(escrito: String, loja: LojaNoTurno): Boolean {
    val limpa = semConversa(escrito, loja.casa.cardapio)
    if (escrito.length > MAX_QUERY_LETTERS || comecaComQuantas(limpa)) return true
    val palavras = NAO_PALAVRA.replace(normalizar(escrito), " ").trim().split(' ')
    // "Marmita grande, frango, arroz. Cartão na entrega": o que sobra além do prato também não ficou anotado.
    return sobraDoPrato(palavras, loja) >= (if ('?' in escrito) 2 else 1) || palavras.any { it in PEDE_PREPARO || it in POR_EXTENSO || it == "duzia" || it == "duzias" } || palavras.any { it in ACOMPANHA && it != "pra" && it != "para" && it != "p" }
}

/** Quantas palavras não são do prato, nem do jeito de pedir. A que parece o prato com letra trocada só é perdoada se nenhuma outra disser qual ele é. */
private fun sobraDoPrato(palavras: List<String>, loja: LojaNoTurno): Int {
    val c = loja.casa.cardapio
    val daCasa = palavrasDosNomes(c)
    val nomes = c.itens.map { NameEntry(it.id, it.nome, "") }
    val ditas = juntaOX(palavras, daCasa)
    val estranhas = ditas.filter { it.length > 2 && it.any(Char::isLetter) && it !in SO_APOIA && it !in LIGACOES && it !in PALAVRAS_DE_DETALHE && it !in POR_EXTENSO && it !in SEM_IMPORTANCIA && it !in daCasa && semDiminutivo(it, daCasa) == it }
        .associateWith { findByName(it, nomes, emptySet(), emptySet(), EQUIVALENTES, emptySet()) }.filterValues { it is NameMatch.None || it is NameMatch.Maybe }
    val disseOPrato = ditas.any { it.length > 2 && it !in estranhas && (it in daCasa || semDiminutivo(it, daCasa) != it) }
    val perdoada = if (disseOPrato) 0 else estranhas.entries.count { it.key.length >= 6 && it.value is NameMatch.Maybe }.coerceAtMost(1)
    return estranhas.size - perdoada
}

/** Além do prato, a frase conta alguma coisa ("pra minha mãe que faz hemodiálise", "zero queijo"): a casa precisa ler, e o robô não precisa saber o que é. */
fun contaAlemDoPrato(escrito: String, loja: LojaNoTurno): Boolean {
    val dito = NAO_PALAVRA.replace(normalizar(escrito), " ").trim()
    return sobraDoPrato(dito.split(' '), loja) >= 1 || tiraSemDizerSem(escrito)
}

/** "Zero nozes", "livre de porco", "pouco sal". */
fun tiraSemDizerSem(escrito: String): Boolean =
    TIRA_SEM_DIZER_SEM.findAll(NAO_PALAVRA.replace(normalizar(escrito), " ")).any { it.groupValues[1] !in PALAVRAS_DE_DETALHE }

/**
 * A frase inteira é o prato (que a casa tem ou não) e o jeito de pedir, ou é só elogio: não há recado a perder. Qualquer palavra que o robô não
 * conhece, qualquer "sem" e qualquer restrição fazem dela mais do que isso.
 */
fun soDizOPrato(escrito: String, loja: LojaNoTurno): Boolean {
    val c = loja.casa.cardapio
    if (soElogiaAComida(escrito, c)) return true
    val dito = NAO_PALAVRA.replace(normalizar(escrito), " ").trim()
    return !temRecusa(escrito) && !RESTRICAO.containsMatchIn(dito) && !contaAlemDoPrato(naoTemAssim(escrito, c)?.resto ?: escrito, loja)
}
private val TIRA_SEM_DIZER_SEM = Regex("\\b(?:zero|livre de|pouc[oa]) ([a-z]+)")
/** Não dizem nada à cozinha. */
private val SEM_IMPORTANCIA = setOf("fome", "varado", "varada", "cheguei", "larica", "morrendo", "morto", "morta", "doido", "doida", "louco", "louca", "vontade", "desejo", "muita", "muito", "pressa", "com", "aquela", "aquele", "estou", "tou", "hein", "caramba", "nossa")

/** "O strogonoff leva leite?", "tem amendoim no pudim?", "a feijoada serve quantas pessoas?": pergunta sobre o prato, e não se ele existe. */
fun perguntaAlemDoPrato(escrito: String, loja: LojaNoTurno): Boolean {
    if (comecaComQuantas(escrito)) return false
    val dito = NAO_PALAVRA.replace(normalizar(escrito), " ").trim()
    if (COMPRA.containsMatchIn(dito)) return false
    val noPrato = dito.startsWith("tem ") && NO_PRATO.containsMatchIn(dito) && sobraDoPrato(dito.split(' '), loja) >= 1
    // Muita gente pergunta sem a interrogação: "tem amendoim no pudim", "o strogonoff leva leite", "a feijoada vem com torresmo".
    if ('?' !in escrito) return noPrato || (!dizQuantas(escrito) && LEVA.containsMatchIn(dito)) || DO_PRATO_SEM_INTERROGACAO.containsMatchIn(dito)
    // O preço está escrito na tela: ali "não sei responder" seria mentira.
    if (PRECO_DO_PRATO.containsMatchIn(dito)) return false
    return noPrato || SOBRE_O_PRATO.containsMatchIn(dito) || COMO_E_O_PRATO.containsMatchIn(normalizarSoCaixa(escrito))
}
private fun normalizarSoCaixa(texto: String) = texto.lowercase(Locale.ROOT)
private val PRECO_DO_PRATO = Regex("\\b(?:quanto (?:e|eh|custa|custam|ta|sai|fica|q|que)|preco|valor|quanto)\\b")
/** "O bife é na chapa ou frito?", "a batata é grande?": com o acento, para não confundir com "feijoada e coca?". */
private val COMO_E_O_PRATO = Regex("(?<![\\p{L}\\d])(?:é|eh|são|sao|fica|ficam|usa|usam|como (?:é|eh|e|vem|vai|fazem)|qual|quais|d[áa] pra|d[áa] para)(?![\\p{L}\\d])|^\\s*(?:o|a|os|as|esse|essa|ess[ea]s)\\s.*\\s(?:e|tem|ta|tá)\\s")
private val DO_PRATO_SEM_INTERROGACAO = Regex("^(?:o|a|os|as|esse|essa) (?:\\w+ ){1,6}(?:(?:e|eh|sao) (?:apimentad|picante|congelad|natura(?:l|is)|caseir|grande)|vem com|vem sem|serve quant[oa]s|e de que|e feit[oa]|acompanha|da pra quant[oa]s) ?\\w*")
private val SOBRE_O_PRATO = Regex("\\b(?:lev(?:a|am)|contem|vai|vem|vao|serve(?:m)?|quant[oa]s (?:pessoas?|gramas?|pedacos?|fatias?)|e feit[oa]|ingredientes?|trocar|acompanha(?:m)?|apimentad[oa]|picante|fresc[oa]|de que)\\b")
private val COMPRA = Regex("\\b(?:quero|queria|manda|mande|me ve|traz|bota|coloca|vou querer)\\b")
/** "Leva uma feijoada pra minha mãe", sem interrogação, é entrega; com ela, "leva um ovo?" pergunta do prato. */
private val LEVA = Regex("\\b(?:lev(?:a|am)(?! (?:uma?|umas|uns|pra|para|pro|la|ai|\\d+)\\b)|contem) \\w+")
private val NO_PRATO = Regex("\\b(?:no|na|nos|nas)\\b")

private val PEDE_PREPARO = setOf("bem", "bastante", "passado", "passados", "crocante", "crocantes", "sequinha", "sequinho", "recheado", "recheados", "recheada", "recheadas")

private fun palavrasDosNomes(c: CardapioDaCasa): Set<String> =
    (c.itens.map { it.nome } + c.lista.map { it.nome } + c.categorias.map { it.nome })
        .flatMap { normalizar(it).split(NAO_PALAVRA) }.filterTo(HashSet()) { it.isNotEmpty() }

/** "Feijoadinha" e "guaranazão" viram a palavra do cardápio; sem uma que sirva, fica como ele escreveu. */
private fun semDiminutivo(palavra: String, daCasa: Set<String>): String {
    if (palavra in daCasa) return palavra
    for (fim in DIMINUTIVOS) {
        // "Suquinho" e "coquinha" trocam o "c" por "qu".
        val raiz = palavra.removeSuffix(fim).let { if (it.length > 3 && it.endsWith("qu") && it.length < palavra.length) it.dropLast(2) + "c" else it }
        if (raiz == palavra || raiz.length < (if (fim == "ao") 3 else 2)) continue
        daCasa.firstOrNull { nome -> nome.length >= 4 && (nome == raiz || (nome.length == raiz.length + 1 && nome.startsWith(raiz) && nome.last() in "aoe")) }?.let { return it }
    }
    return palavra
}

/** Há algo para achar agora? Sem nada à venda, convidar a escrever seria promessa falsa. */
fun temOQueProcurar(loja: LojaNoTurno): Boolean = Listas(loja.casa).itensAVenda(Montagem()).isNotEmpty()

/** "Tem opção vegetariana?" procura; "sou vegetariana" conta da pessoa. "Sem glúten" fica no caminho sério. */
fun procuraCaracteristica(escrito: String): Boolean = oQueProcura(escrito).let {
    ALIMENTAR_PALAVRA.containsMatchIn(it) && it.split(' ').size <= MAX_PALAVRAS_TALVEZ && !FALA_DE_ALGUEM.containsMatchIn(normalizar(escrito)) && !temRecusa(escrito)
}

/** Alergia, saúde, recado, lista colada, outro dia e promoção já têm resposta própria: nada disso vira busca. */
fun podeProcurar(escrito: String, loja: LojaNoTurno): Boolean {
    // "Água sem gás" é o nome da bebida, e não um cuidado.
    val dito = SEM_GAS.replace(nomeSimples(escrito), " ")
    if (temRecusa(escrito) || riscado(escrito) || colouALista(escrito, loja)) return false
    if (procuraCaracteristica(escrito)) return true
    return !contaSaudeOuRestricao(dito) && !CONTA_DE_ALGUEM.containsMatchIn(dito) && !temParaOPapel(SEM_GAS.replace(escrito, " "), loja) && !falaDeOutraHora(dito, loja) && !falaDeOutroDia(escrito) && !falaDePromocao(dito, loja)
}

internal fun ehBuscaAlimentar(procurado: String): Boolean =
    ALIMENTAR_PALAVRA.containsMatchIn(procurado) || ALIMENTAR_SEM.containsMatchIn(procurado)

/** Quebra `sabor:<itemId>:<opcaoDaEtapaId>` em `(itemId, opcaoDaEtapaId)`. */
internal fun parseSabor(token: String): Pair<String, String>? {
    if (!token.startsWith("sabor:")) return null
    val resto = token.removePrefix("sabor:")
    val sep = resto.indexOf(':')
    if (sep <= 0 || sep >= resto.lastIndex) return null
    return resto.substring(0, sep) to resto.substring(sep + 1)
}

internal fun procurar(m: Montagem, escrito: String, casa: CasaNoTurno, listas: Listas): ResultadoDaBusca? {
    if (temRecusa(escrito)) return null
    val frase = semConversa(escrito, casa.cardapio)
    val procurado = (if (frase.length > MAX_QUERY_LETTERS) "" else recognizedQuery(frase, PALAVRAS_DE_APOIO)).ifEmpty { cumprimentoQueEPrato(escrito, casa.cardapio) }
    val curta = procurado.any { it.isLetter() } && !soQuantidade(procurado)
    if (!curta && frase.length <= MAX_QUERY_LETTERS) return null
    val pedido = if (curta) semAQuantidade(procurado, casa.cardapio) else ""

    val aVenda = listas.itensAVenda(m).filter { m.maiorDeIdade != false || !it.item.alcool }
    val entradas = montarEntradasAVenda(m, casa.cardapio, listas, aVenda)
    val porId = entradas.associateBy { it.id }
    fun achar(texto: String) = findByName(texto, entradas, if (texto in CUMPRIMENTOS) emptySet() else PALAVRAS_DE_APOIO, PALAVRAS_DE_DETALHE, EQUIVALENTES, PALAVRAS_DE_DETALHE)
    fun certo(texto: String, achado: NameMatch): ResultadoDaBusca? {
        if (achado !is NameMatch.None && achado !is NameMatch.Maybe) {
            val tokens = deduplicar(idsDe(achado), achado, texto, porId)
            if (tokens.isNotEmpty()) return ResultadoDaBusca.Lista(tokens, tipoDe(achado, tokens, texto, porId), texto)
        }
        return procurarEmFalta(m, texto, texto, casa, listas, aVenda, porId.keys)
    }

    // "Suco de maracujá" numa casa que só tem o de laranja: diz que não tem, e só então mostra o que há.
    if (!ehBuscaAlimentar(normalizar(escrito)) && (m.carrinho.isEmpty() || pedeEscrito(escrito) || pedido.split(' ').size in 1..4 && curta)) {
        naoTemAssim(escrito, casa.cardapio)?.let { v ->
            val aviso = "Não achei *${limpo(v.nome)}* no cardápio."
            val tokens = entradas.map { it.id }.filter { id -> v.parecidos.any { id == "item:$it" } }.take(MAX_PARECIDOS)
            return if (tokens.isEmpty()) ResultadoDaBusca.EmFalta(listOf("$aviso Veja o que temos:")) else ResultadoDaBusca.Lista(tokens, TipoDeAchado.NO_LUGAR, v.nome, listOf(aviso))
        }
    }

    val achado = if (curta) achar(pedido) else NameMatch.None
    if (curta && !citaDoisPratos(escrito, casa.cardapio)) certo(pedido, achado)?.let { return it }

    // "Hambúrguer vegano" não vira "É um desses?" com o de carne: característica, só o que a casa escreveu.
    if (ehBuscaAlimentar(normalizar(escrito))) return null
    // Com comida no carrinho a frase pode ser recado ("capricha na feijoada"): só procura dentro dela se ele pede.
    if (m.carrinho.isEmpty() || pedeEscrito(escrito)) {
        // Procura entre todos os ligados: o que acabou é respondido como "acabou", e não trocado por outro calado.
        val ligados = montarLigados(m, casa, listas).map { it.entry }
        val citados = nomesNaFrase(escrito, ligados, casa.cardapio)
        if (citados.isNotEmpty() && citados.none { it in porId }) {
            val nome = ligados.first { it.id == citados.first() }.name
            procurarEmFalta(m, nome, nome, casa, listas, aVenda, porId.keys)?.let { return it }
        }
        val nomes = nomesNaFrase(escrito, entradas, casa.cardapio)
        if (nomes.isNotEmpty()) {
            val tokens = deduplicar(nomes, NameMatch.Several(nomes), nomes.first(), porId).take(MAX_NA_FRASE)
            return ResultadoDaBusca.Lista(tokens, if (tokens.size == 1) TipoDeAchado.QUIS_DIZER else TipoDeAchado.VARIOS, pedido.ifEmpty { porId.getValue(tokens.first()).name })
        }
    }

    // A primeira palavra diz o que ele quer: "fanta laranja" não vira o suco, nem "pizza de frango" a parmegiana.
    val primeira = pedido.split(' ').firstOrNull { it !in PALAVRAS_DE_DETALHE && it.any(Char::isLetter) }
    if (achado is NameMatch.Maybe && pedido.split(' ').size <= MAX_PALAVRAS_TALVEZ && (' ' !in pedido || primeira == null || achar(primeira) !is NameMatch.None)) {
        val tokens = deduplicar(achado.ids, achado, pedido, porId)
        if (tokens.isNotEmpty()) return ResultadoDaBusca.Lista(tokens, TipoDeAchado.TALVEZ, pedido)
    }
    return null
}

/** A casa que vende o "Opa Burguer": "opa" sozinho é o lanche. Vazio: é só cumprimento. */
private fun cumprimentoQueEPrato(escrito: String, c: CardapioDaCasa): String {
    val dito = NAO_PALAVRA.replace(normalizar(escrito), " ").trim()
    return if (dito in CUMPRIMENTOS && dito.split(' ').let { p -> palavrasDosNomes(c).containsAll(p) }) dito else ""
}
private val CUMPRIMENTOS = setOf("oi", "ola", "opa", "bom dia", "boa tarde", "boa noite", "tudo bem", "valeu", "vlw")

/**
 * Os itens cujo nome aparece no meio da frase, por comprida que seja: "cheguei varado de fome, bota pra descer uma parmegiana".
 * Só olha nomes (nunca a descrição). A primeira palavra do nome vale mais: em "strogonoff com batata palha" ganha o strogonoff.
 * Palavra do meio do nome só vale sozinha se antes dela não vier outra coisa: "fanta laranja" não é o suco de laranja.
 */
private fun nomesNaFrase(escrito: String, entradas: List<NameEntry>, c: CardapioDaCasa): List<String> {
    val daCasa = palavrasDosNomes(c)
    val ditas = juntaOX(NAO_PALAVRA.replace(normalizar(escrito), " ").trim().split(' '), daCasa)
    if (ditas.size > MAX_PALAVRAS_DA_FRASE || ditas.indices.any { ditas[it] == "sem" && ditas.getOrNull(it + 1) != "gas" }) return emptyList()
    // Fora o nome, só dois jeitos de chamar valem: o "refri" pela marca e o "hambúrguer" pela descrição.
    val soNomes = entradas.map { NameEntry(it.id, it.name, if (ehRefrigerante(it.name)) "refrigerante" else if (it.extraTexts.any { t -> CITA_HAMBURGUER.containsMatchIn(normalizar(t)) }) "hamburguer" else "") }
    val grupos = c.categorias.map { NameEntry(it.id, it.nome, "") }
    val pede = pedeEscrito(escrito)
    val cabecas = soNomes.associate { e -> e.id to normalizar(e.name).split(NAO_PALAVRA).filter { it.isNotEmpty() }.let { n -> if (n.firstOrNull() == "x") n.take(2).joinToString("") else n.firstOrNull { it !in LIGACOES }.orEmpty() } }
    val pontos = HashMap<String, Int>()
    var antes: Boolean? = null // o que veio antes: null = nada que atrapalhe, true = palavra do cardápio, false = outra coisa
    var acompanha = false
    for (dita in ditas) {
        // "Esfirra com batata": a batata é da esfirra que a casa não tem.
        if ((dita == "com" || dita == "c") && antes == false) acompanha = true
        if (dita in LIGACOES) continue
        if (dita in PALAVRAS_DE_DETALHE || dita.all(Char::isDigit) || dita in POR_EXTENSO) { if (antes != false) antes = null; continue }
        if (dita in SO_APOIA && dita !in daCasa) { antes = null; continue }
        if (acompanha) { acompanha = false; continue }
        val palavra = abreviada(semDiminutivo(dita, daCasa), cabecas.values)
        val achado = if (palavra.length < 3 || palavra in NUNCA_SOZINHA) NameMatch.None else findByName(palavra, soNomes, emptySet(), emptySet(), EQUIVALENTES, emptySet())
        val ids = if (achado is NameMatch.Maybe) emptyList() else idsDe(achado)
        // "Lanche de bacon": a palavra do grupo não diz que é outra comida.
        if (ids.isEmpty() && palavra.length >= 4 && findByName(palavra, grupos).let { it is NameMatch.Clear || it is NameMatch.Several }) { antes = null; continue }
        // "Fejoada" e "batats" têm uma letra trocada: palavra comprida, no começo do nome e de quem está pedindo.
        if (achado is NameMatch.Maybe && pede && palavra.length >= 6 && palavra !in PARECE_COMIDA) {
            val quase = achado.ids.filter { id -> cabecas[id].orEmpty().let { h -> h.isNotEmpty() && nomeCasou(palavra, NameEntry(id, h, "")) !is NameMatch.None } }
            if (quase.isNotEmpty()) { quase.forEach { pontos.merge(it, 2, Int::plus) }; antes = true; continue }
        }
        val daCabeca = ids.filter { id -> cabecas[id].orEmpty().let { h -> h.isNotEmpty() && nomeCasou(palavra, NameEntry(id, h, "")) is NameMatch.Clear } }
        when {
            daCabeca.isNotEmpty() -> { ids.forEach { pontos.merge(it, if (it in daCabeca) 3 else 1, Int::plus) }; antes = true }
            ids.isNotEmpty() && antes != false -> { ids.forEach { pontos.merge(it, if (antes == true) 1 else 2, Int::plus) }; antes = true }
            else -> antes = achado is NameMatch.Maybe
        }
    }
    val melhor = pontos.values.maxOrNull() ?: return emptyList()
    if (melhor < 2) return emptyList()
    val juntos = outrosPratosDaFrase(escrito, c, pontos.filterValues { it == melhor }.keys, pontos)
    return entradas.map { it.id }.filter { pontos[it] == melhor || it in juntos }
}

/** O que ele pediu e a casa não faz assim: [nome] com as palavras dele, os [parecidos] que ela tem e o [resto] da frase, sem esse nome. */
class NaoTemAssim(val nome: String, val parecidos: List<String>, val resto: String)

/**
 * "Suco de maracujá", "bife a cavalo", "água com gás", "coca 2 litros": o prato existe, mas não desse jeito.
 * Olha o que vem logo depois do nome do prato. Se algum item da casa serve, ou se é só letra trocada, não é o caso: `null`.
 */
fun naoTemAssim(escrito: String, c: CardapioDaCasa): NaoTemAssim? {
    val cru = escrito.trim().split(ESPACOS).filter { p -> p.any(Char::isLetterOrDigit) }
    if (cru.size > MAX_PALAVRAS_DA_FRASE) return null
    val ditas = comMedida(cru)
    val itens = c.itens.filter { it.ativo }
    if (itens.isEmpty()) return null
    val citados = pratosCitados(ditas, itens)
    fun falta(comeco: Int, fim: Int, parecidos: List<Item>): NaoTemAssim {
        val nome = cru.subList(comeco, fim + 1).joinToString(" ").trim { !it.isLetterOrDigit() }
        // "Suco de uva e uma feijoada": a feijoada, que a casa tem, vem na frente do parecido.
        val outros = citados.filter { it.pelaCabeca && (it.onde < comeco || it.onde > fim) }.flatMap { it.itens }
        return NaoTemAssim(nome, (outros + parecidos).map { it.id }.distinct(), (cru.take(comeco) + cru.drop(fim + 1)).joinToString(" "))
    }
    // "X-egg" e "xis calabresa", numa casa que só tem X-Salada e X-Bacon.
    val xis = itens.filter { cabecaDe(it).let { k -> k.length > 1 && k.startsWith("x") && normalizar(it.nome).startsWith("x") && !normalizar(it.nome).getOrElse(1) { 'a' }.isLetter() } }
    for (i in ditas.indices) if (xis.isNotEmpty()) {
        val junto = ditas[i].length > 3 && cru[i].length > 2 && cru[i][0] in "xX" && !cru[i][1].isLetterOrDigit()
        val qual = if (junto) ditas[i].drop(1) else if (ditas[i] == "x" || ditas[i] == "xis") ditas.getOrNull(i + 1).orEmpty() else continue
        if (qual.length < 3 || qual.any(Char::isDigit) || CITA_HAMBURGUER.matches(qual) || qual in LIGACOES || (qual in SO_APOIA && qual != "tudo")) continue
        // "X-catupiry" numa casa com "X-Frango Catupiry": vale qualquer palavra do nome, e não só a primeira.
        if (xis.any { x -> nomeCasou(qual, NameEntry(x.id, cabecaDe(x).drop(1), "")) !is NameMatch.None || normalizar(x.nome).split(NAO_PALAVRA).any { it.length > 2 && nomeCasou(qual, NameEntry(x.id, it, "")) !is NameMatch.None } }) continue
        if (c.lista.any { nomeCasou(qual, NameEntry(it.id, it.nome, "")) !is NameMatch.None } || itens.any { it !in xis && qual in normalizar(it.nome).split(NAO_PALAVRA) && it.nome.contains("x", true) && cabecaDe(it).startsWith("x") }) continue
        if (qual !in SABORES && qual !in SO_PREPARO && qual !in LANCHES_X) continue
        // "2 x feijoada" é quantas.
        if (itens.any { it !in xis && nomeCasou(qual, NameEntry(it.id, cabecaDe(it), "")) !is NameMatch.None }) continue
        return falta(i, if (junto) i else i + 1, xis)
    }
    val daCasa = palavrasDosNomes(c)
    val temCabeca = citados.any { it.pelaCabeca && ditas.getOrNull(it.onde - 1) !in DE_QUE }
    // "Purê de batata" e "coxinha de frango": a comida que ele quer é a primeira.
    if (!temCabeca) for (i in ditas.indices) {
        if (ditas[i] !in OUTRA_COMIDA || ditas[i] in daCasa || itens.any { ditas[i] in normalizar(it.descricao) }) continue
        val dito = citados.firstOrNull { it.onde == i + 2 && ditas[i + 1] in DE_QUE } ?: continue
        // "Filé de frango" numa casa com "Frango grelhado" é a mesma carne: mostra o prato, como sempre.
        if (ditas[i] in CORTES && dito.pelaCabeca) continue
        return falta(i, dito.onde, emptyList())
    }
    // Só o primeiro prato da frase diz o que ele quer: em "uma feijoada, laranja à parte" a laranja não é um suco.
    // Em "salada de batata" o que ele quer é a salada, ainda que a casa só conheça a batata.
    val alvo = citados.firstOrNull { it.pelaCabeca }?.let { k -> citados.firstOrNull { !it.pelaCabeca && it.onde == k.onde - 2 && ditas[k.onde - 1] == "de" } ?: k } ?: citados.firstOrNull() ?: return null
    val fim = fimDaVariacao(alvo.pelaCabeca, ditas[alvo.onde], ditas, alvo.onde, alvo.itens, c, c.lista.map { NameEntry(it.id, it.nome, "") }) ?: return null
    if (cru.subList(alvo.onde, fim).any { it.last() in ",.;!" }) return null
    // "Salada de frutas" não é parente do X-Salada, nem "frango a passarinho" da parmegiana de frango.
    return falta(if (alvo.comXis) alvo.onde - 1 else alvo.onde, fim, if (alvo.pelaCabeca) alvo.itens else emptyList())
}

/** Um prato da casa citado na frase. [pelaCabeca]: pela palavra que diz o que ele é ("strogonoff"), e não por uma do meio ("frango"). */
private class PratoCitado(val onde: Int, val itens: List<Item>, val pelaCabeca: Boolean, val comXis: Boolean)

private fun pratosCitados(ditas: List<String>, itens: List<Item>): List<PratoCitado> {
    val nomes = itens.map { i ->
        NameEntry(i.id, i.nome, if (ehRefrigerante(i.nome)) "refrigerante" else if (CITA_HAMBURGUER.containsMatchIn(normalizar(i.descricao))) "hamburguer" else "")
    }
    return ditas.indices.mapNotNull { i ->
        val prato = ditas[i]
        if (prato.length < 3 || prato in NUNCA_SOZINHA || prato in LIGACOES || prato in PALAVRAS_DE_DETALHE || prato in SO_APOIA || prato.all(Char::isDigit)) return@mapNotNull null
        val casou = findByName(prato, nomes, emptySet(), emptySet(), EQUIVALENTES, emptySet())
        if (casou is NameMatch.None || (casou is NameMatch.Maybe && prato.length < 6)) return@mapNotNull null
        val ids = idsDe(casou)
        val daqui = itens.filter { it.id in ids }
        val comXis = ditas.getOrNull(i - 1).let { it == "x" || it == "xis" }
        val dito = if (comXis) "x$prato" else prato
        val pelaCabeca = if (casou is NameMatch.Type || casou is NameMatch.Related) daqui
        else daqui.filter { item -> cabecaDe(item).let { k -> k.startsWith("x") == dito.startsWith("x") && nomeCasou(dito, NameEntry(item.id, k, "")) !is NameMatch.None } }
        PratoCitado(i, pelaCabeca.ifEmpty { daqui }, pelaCabeca.isNotEmpty(), comXis)
    }
}

/** A palavra que diz o que o item é: "strogonoff", "batata", "xsalada". */
private fun cabecaDe(item: Item): String = normalizar(item.nome).split(NAO_PALAVRA).filter { it.isNotEmpty() }
    .let { p -> if (p.firstOrNull() == "x") p.take(2).joinToString("") else p.firstOrNull { it !in LIGACOES }.orEmpty() }

/** Até que palavra vai o jeito que a casa não faz. `null`: algum dos itens serve, ou ele não disse jeito nenhum. */
private fun fimDaVariacao(peloNome: Boolean, prato: String, ditas: List<String>, i: Int, itens: List<Item>, c: CardapioDaCasa, opcoes: List<NameEntry>): Int? {
    fun textoDe(item: Item) = normalizar(listOf(item.nome, item.descricao, c.categorias.firstOrNull { it.id == item.categoriaId }?.nome.orEmpty()).plus(item.retiraveis.map { it.nome }).joinToString(" "))
    // Pode ser opção cadastrada ("Suco", com "Uva" nas opções), outro prato na mesma mensagem ou item de um grupo com esse nome.
    fun conhecida(palavra: String) = opcoes.any { nomeCasou(palavra, it) !is NameMatch.None } ||
        peloNome && c.itens.any { (palavra !in SABORES || palavra == cabecaDe(it).removePrefix("x")) && nomeCasou(palavra, NameEntry(it.id, cabecaDe(it).removePrefix("x").ifEmpty { cabecaDe(it) }, "")) !is NameMatch.None } ||
        c.itens.any { item -> palavra in normalizar(item.nome) && c.categorias.any { it.id == item.categoriaId && nomeCasou(prato, NameEntry(it.id, it.nome, "")) !is NameMatch.None } } ||
        itens.any { item -> textoDe(item).split(NAO_PALAVRA).any { it.length > 2 && nomeCasou(palavra, NameEntry(item.id, it, "")) !is NameMatch.None } }
    val dasOpcoes = opcoes.map { NAO_PALAVRA.replace(normalizar(it.name), " ").trim() }
    fun diz(k: Int) = ditas.getOrNull(k).orEmpty()
    var j = i + 1
    while ((diz(j) in PALAVRAS_DE_DETALHE && diz(j) !in MEDIDAS && diz(j) != "lata") || diz(j) in SO_CAPRICHO) j++
    // Com gás ou sem gás.
    val gas = if ((diz(j) == "com" || diz(j) == "c") && diz(j + 1) == "gas") "com gas" else if (diz(j) == "sem" && diz(j + 1) == "gas") "sem gas" else null
    if (gas != null) {
        val outro = if (gas == "com gas") "sem gas" else "com gas"
        return (j + 1).takeIf { dasOpcoes.none { gas in it } && itens.all { item -> outro in NAO_PALAVRA.replace(textoDe(item), " ") } }
    }
    // Outro tamanho: só quando o nome de todos os itens diz o tamanho, e nenhum é o que ele quer.
    for (k in i + 1..minOf(i + 6, ditas.lastIndex)) {
        if (itens.none { diz(k) in normalizar(it.nome).split(NAO_PALAVRA) } && diz(k) !in PALAVRAS_DE_DETALHE && diz(k) !in LIGACOES && diz(k).none(Char::isDigit) && diz(k) !in EM_VOLTA_DO_TAMANHO) break
        val lata = diz(k) == "lata" || diz(k) == "latinha"
        val quer = if (lata) null else mililitros(diz(k), diz(k + 1))
        if (!lata && quer == null) continue
        val tamanhos = itens.map { item -> comMedida(item.nome.trim().split(ESPACOS)).let { p -> p.indices.firstNotNullOfOrNull { mililitros(p[it], p.getOrNull(it + 1).orEmpty()) } } }
        val naOpcao = opcoes.any { o -> comMedida(o.name.trim().split(ESPACOS)).let { p -> p.indices.any { x -> mililitros(p[x], p.getOrNull(x + 1).orEmpty()).let { t -> t != null && t == quer } || (lata && p[x].startsWith("lat")) } } }
        val serve = naOpcao || tamanhos.any { t -> t == null || (if (lata) t < 600 else t == quer) }
        if (serve) return null
        val ate = if (diz(k + 1) in MEDIDAS) k + 1 else k
        return if (diz(ate + 1) == "e" && diz(ate + 2) == "meio") ate + 2 else ate
    }
    if (diz(j) == "zero" || diz(j) == "diet" || diz(j) == "light")
        return j.takeIf { itens.all { ehRefrigerante(it.nome) } && !conhecida(diz(j)) }
    // A casa que só escreveu "Lasanha" não disse de quê: dizer que não tem seria chute.
    if (itens.any { item -> !cabecaDe(item).startsWith("x") && normalizar(item.nome).split(NAO_PALAVRA).count { it.isNotEmpty() && it !in LIGACOES && it !in PALAVRAS_DE_DETALHE && it.any(Char::isLetter) } < 2 }) return null
    if ((diz(j) == "4" || diz(j) == "quatro") && diz(j + 1) == "queijos") return (j + 1).takeIf { !conhecida("queijos") }
    // "Batata recheada com cheddar" é outro prato; "bem recheada" é capricho.
    if (diz(j) in OUTRO_PREPARO && !conhecida(diz(j)))
        return if (diz(j + 1) in setOf("com", "de", "c") && diz(j + 2).length > 2) j + 2 else j
    val liga = diz(j)
    val jeito = diz(j + 1)
    // Na dúvida é pedido: sem "de", só vale o que não pode ser acompanhamento, gíria nem outro prato ("batata palha", "suco uva").
    if (liga !in setOf("de", "da", "do", "a", "ao", "d")) {
        val bebidaOuDoce = prato in setOf("suco", "sucos", "refrigerante", "refri", "fanta", "sorvete", "mousse", "pudim", "bolo", "torta", "vitamina", "acai")
        // "Zero queijo" tira o queijo; só o "zero" sozinho é a versão da bebida.
        if (liga == "zero" && diz(j + 1).let { it.isNotEmpty() && it !in SO_APOIA && it !in PALAVRAS_DE_DETALHE }) return null
        return j.takeIf { (liga in SO_PREPARO || (bebidaOuDoce && liga in SABORES)) && !conhecida(liga) }
    }
    if (jeito.length < 3 || jeito.any(Char::isDigit) || jeito in SO_APOIA || jeito in NUNCA_SOZINHA || jeito in PALAVRAS_DE_DETALHE || jeito in LIGACOES || jeito in NAO_E_JEITO || (jeito !in SABORES && jeito !in SO_PREPARO && jeito !in OUTRO_PREPARO)) return null
    if (jeito == "carne" && CITA_HAMBURGUER.containsMatchIn(prato)) return null
    // "Suco da casa", "coca do lado": depois de "da", "do" e "a" cabe muita coisa que não é comida.
    if ((liga == "da" || liga == "do") && jeito !in SABORES) return null
    return (j + 1).takeIf { !conhecida(jeito) }
}

/** "1,5l", "1.5 L" e "0,5 litro" viram "1500ml" e "500ml", do cliente e do nome da casa: sem a vírgula, 1,5 litro virava 15. */
private fun comMedida(palavras: List<String>): List<String> = palavras.mapIndexed { i, p ->
    val litros = LITROS_QUEBRADOS.matchEntire(normalizar(p).trim { !it.isLetterOrDigit() })
    // "1 litro e meio" é como se fala 1,5 L.
    fun dita(k: Int) = palavras.getOrNull(k)?.let { NAO_PALAVRA.replace(normalizar(it), "") }.orEmpty()
    val inteiro = dita(i).let { d -> UM_OU_DOIS[d] ?: d.takeWhile(Char::isDigit).takeIf { it.length in 1..2 }?.toInt() }
    val junto = dita(i).dropWhile(Char::isDigit) in LITROS
    if (inteiro != null && (junto && dita(i + 1) == "e" && dita(i + 2) == "meio" || dita(i + 1) in LITROS && dita(i + 2) == "e" && dita(i + 3) == "meio")) return@mapIndexed "${inteiro * 1_000 + 500}ml"
    // "Coca de 10,00" é o preço, e não 1.000 ml.
    if (PRECO_ESCRITO.matches(normalizar(p).trim { !it.isLetterOrDigit() }) && dita(i + 1) !in MEDIDAS) return@mapIndexed "r"
    val emLitros = litros != null && (litros.groupValues[3].isNotEmpty() || palavras.getOrNull(i + 1)?.let { NAO_PALAVRA.replace(normalizar(it), "") in LITROS } == true)
    if (litros != null && emLitros) "${litros.groupValues[1].toInt() * 1_000 + litros.groupValues[2].padEnd(3, '0').toInt()}ml" else semHifenNoNome(p)
}
private val LITROS_QUEBRADOS = Regex("(\\d{1,2})[.,](\\d{1,3})(l|lt|lts|litros?)?")
private val PRECO_ESCRITO = Regex("(?:r\\$)?\\d{1,4}[.,]\\d{2}")
private val UM_OU_DOIS = mapOf("um" to 1, "dois" to 2)
private val LITROS = setOf("l", "lt", "lts", "litro", "litros")

/** "2 litros", "2l", "600ml" e "litrão", em mililitros. Número sem medida não é tamanho. */
private fun mililitros(palavra: String, seguinte: String): Int? {
    if (palavra == "litrao") return 1_000
    val achado = TAMANHO.matchEntire(palavra) ?: return null
    val numero = achado.groupValues[1].toIntOrNull() ?: return null
    return when (achado.groupValues[2].ifEmpty { seguinte.takeIf { it in MEDIDAS }.orEmpty() }) {
        "ml", "mls" -> numero
        "l", "lt", "lts", "litro", "litros" -> if (numero > 20) null else numero * 1_000
        "" -> numero.takeIf { it >= 200 }
        else -> null
    }
}

private val ESPACOS = Regex("\\s+")
private val TAMANHO = Regex("(\\d{1,4})(ml|mls|l|lt|lts|litros?)?")
private val EM_VOLTA_DO_TAMANHO = setOf("cola", "antarctica", "antartica", "coca")
private val OUTRO_PREPARO = setOf("recheada", "recheado", "recheadas", "recheados", "gratinada", "gratinado", "assada", "assado", "assadas", "cozida", "cozido", "grelhada", "grelhado", "empanada", "empanado", "rustica", "rusticas", "xadrez", "caesar", "cesar", "agridoce", "tropical", "noisette", "smile", "canoa", "verde", "milanesa", "parmegiana", "parmigiana")
private val SO_PREPARO = setOf(
    "palha", "xadrez", "caesar", "cesar", "agridoce", "tropical", "noisette", "smile", "smiles", "sorriso", "canoa", "rustica", "rusticas", "milanesa", "bolonhesa", "detox", "doce", "zero", "diet", "tonica", "russa", "maionese",
    "passarinho", "cavalo", "sugo", "carbonara", "napolitana", "portuguesa", "gorgonzola", "madeira", "role", "suina", "suino", "chapa", "alho", "vinagrete", "grega", "piamontese", "oswaldo", "baiana", "mineira",
)
private val SO_CAPRICHO = setOf("artesanal", "caseiro", "caseira", "bom", "boa", "delicioso", "deliciosa")
private val LANCHES_X = setOf("tudo", "egg", "eggs", "ovo", "burguer", "picanha", "frango", "calabresa", "coracao", "vegetariano", "catupiry", "especial", "file", "costela", "monstro", "duplo", "tropical")
private val DE_QUE = setOf("de", "da", "do", "com", "d")
private val CORTES = setOf("file", "peito", "coxa", "sobrecoxa", "asinha", "asinhas")
private val OUTRA_COMIDA = setOf(
    "pure", "caldo", "torta", "sopa", "risoto", "escondidinho", "pastel", "pasteis", "coxinha", "coxinhas", "empada", "empadas", "empadao", "esfirra", "esfirras", "esfiha", "esfihas", "pizza", "pizzas",
    "espetinho", "espetinhos", "espeto", "file", "salpicao", "croquete", "bolinho", "bolinhos", "omelete", "panqueca", "panquecas", "nhoque", "macarrao", "macarronada", "tapioca", "crepe", "wrap", "sorvete",
    "mousse", "bolo", "vitamina", "kibe", "quibe", "nuggets", "asinha", "asinhas", "coxa", "peito", "sobrecoxa", "farofa", "vinagrete", "creme", "geladinho", "picole", "refresco",
)
private val SABORES = setOf(
    "carne", "frango", "peixe", "picanha", "batata", "arroz", "macarrao", "camarao", "calabresa", "queijo", "queijos", "presunto", "palmito", "costela", "porco", "soja", "cheddar", "catupiry", "atum", "bacalhau", "bolonhesa", "alcatra", "contrafile", "patinho", "cupim",
    "maminha", "file", "mignon", "salmao", "tilapia", "merluza", "linguica", "salsicha", "pernil", "lombo", "cordeiro", "figado", "lingua", "cogumelo", "cogumelos", "champignon", "espinafre", "brocolis", "abobora", "abobrinha", "berinjela", "ovo", "ovos",
    "mucarela", "mussarela", "parmesao", "provolone", "ricota", "milho", "ervilha", "mandioca", "aipim", "macaxeira", "mandioquinha", "inhame", "cenoura", "beterraba", "repolho", "rucula", "alface", "tomate", "feijao", "grao", "lentilha", "quinoa",
    "uva", "limao", "maracuja", "morango", "abacaxi", "manga", "goiaba", "acerola", "caju", "caja", "cupuacu", "graviola", "melancia", "melao", "mamao", "laranja", "tangerina", "mexerica", "maca", "pera", "pessego", "ameixa", "banana", "kiwi", "acai",
    "coco", "chocolate", "nutella", "doce", "fruta", "frutas", "frutos", "misto", "mista", "legumes", "verduras", "folhas", "mel", "amendoim", "castanha", "nozes", "pistache", "cafe", "baunilha", "creme", "ninho", "flocos", "brigadeiro", "pao", "gengibre", "hortela", "guarana",
)
/** Depois de "de", "a" e "ao" dizem quando, onde ou para quê, e não outro prato. */
private val NAO_E_JEITO = setOf(
    "ontem", "hoje", "amanha", "sempre", "novo", "vez", "manha", "sabado", "domingo", "segunda", "terca", "quarta", "quinta", "sexta", "semana", "feriado", "verdade", "sobremesa", "entrada",
    "promocao", "vontade", "vista", "domicilio", "gosto", "ponto", "restaurante", "cidade", "bairro", "mundo", "lado", "jeito", "preferencia", "costume", "menos", "graca", "volta", "voces", "vcs", "entrega", "retirada", "cardapio", "menu",
)

/**
 * "A feijoada de ontem tava boa demais, parabéns": a mensagem inteira é elogio. Na dúvida é pedido, porque perder um pedido é pior do que
 * oferecer prato a quem elogiou. Então: toda palavra é do elogio ou do nome do prato, cada trecho que cita prato também elogia, e o prato vem
 * dito como coisa conhecida ("a feijoada"). "Sensacional, feijoada", "que saudade, me vê uma feijoada" e "feijoada maravilhosa" são pedido.
 */
fun soElogiaAComida(escrito: String, c: CardapioDaCasa): Boolean {
    if ('?' in escrito || escrito.length > MAX_LETRAS_DA_FRASE) return false
    val itens = c.itens.filter { it.ativo }
    val daCasa = palavrasDosNomes(c)
    var elogiou = false
    var citou = false
    for (trecho in escrito.split(FIM_DE_TRECHO)) {
        val dito = NAO_PALAVRA.replace(normalizar(trecho), " ").trim()
        if (dito.isEmpty()) continue
        val palavras = dito.split(' ')
        val pratos = pratosCitados(palavras, itens).filter { it.pelaCabeca }
        val doPrato = pratos.map { it.onde }.toSet()
        val semNota = NOTA_DEZ.replace(dito, "").trim()
        if (semNota.split(' ').any { it.isNotEmpty() && it !in DO_ELOGIO && it !in daCasa && palavras.indexOf(it) !in doPrato && !RISO.matches(it) && !ADJETIVO_SO.matches(it) }) return false
        val elogia = ELOGIO_CLARO.containsMatchIn(dito)
        if (pratos.isNotEmpty() && !elogia) return false
        // "Amei a parmegiana e coca": o que vem sem "a", "o" ou "de" na frente é pedido. No começo da frase ele é o assunto.
        if (pratos.any { p -> p.onde > 0 && palavras[p.onde - 1].let { it !in ANTES_DO_PRATO && !(it == "x" || it == "xis") && pratos.none { o -> o.onde == p.onde - 1 } } }) return false
        elogiou = elogiou || elogia
        citou = citou || pratos.isNotEmpty()
    }
    return elogiou && citou
}
private val FIM_DE_TRECHO = Regex("[,.;!\n]+|\\s-+\\s")
private val NOTA_DEZ = Regex("\\bnota (?:10|dez|mil|1000)\\b")
private val RISO = Regex("(?:k{2,}|(?:ha|he|rs|hua)+)")
private const val BOM_FORTE = "otim[oa]s?|delicios[oa]s?|gostos[oa]s?|maravilhos[oa]s?|perfeit[oa]s?|excelentes?|sensaciona(?:l|is)|top|topz[ae]ra|brab[oa]s?|incrive(?:l|is)|divin[oa]s?|saboros[oa]s?|show|espetacular|surreal|impecave(?:l|is)|fantastic[oa]s?"
private val ADJETIVO_SO = Regex("(?:$BOM_FORTE|bo[ma]s?|boas|delicia|maravilha)")
private const val MUITO = "(?:(?:muito|mt|mto|bem|tao|super|sempre|uma|simplesmente|realmente) ){0,2}"
private val ELOGIO_CLARO = Regex(
    "\\b(?:amei|amamos|ador(?:ei|amos|ou|aram)|am(?:ou|aram)|gost(?:ei|amos|ou|aram)|curti|parabens|arrasa(?:m|ram)|arrasou|mand(?:am|ou|aram) (?:muito )?bem|nota (?:10|dez|mil|1000)|^(?:nossa )?(?:que|q) delicia|" +
        "(?:tava|tavam|estava|estavam|foi|foram|ficou|veio|chegou) $MUITO(?:$BOM_FORTE|bo[ma]s?|boas|uma delicia|delicia)|(?:e|eh|sao|ta) $MUITO(?:$BOM_FORTE|(?:bo[ma]|boas|delicia)(?: demais))|(?:$BOM_FORTE|bo[ma]s?|boas) demais|" +
        "(?:e|eh|sao|foi) (?:o|a|os|as) melhor(?:es)?|^(?:o |a )?melhor \\w+(?: \\w+){0,4} (?:da|do|que|q)|^(?:(?:nossa|caraca|gente|eita) )?(?:que|q) \\w+ (?:$BOM_FORTE|bo[ma])|acertaram em cheio|(?:tava|estava|foi) um espetaculo|(?:perfeit[oa]|otim[oa]) como sempre|tava \\w+ do jeit(?:o|inho) (?:que|q) eu gosto)(?![a-z0-9])",
)
private val DO_ELOGIO = (
    "a o as os e eh de da do das dos desse dessa deste desta esse essa este esta na no nas nos nessa nesse pela pelo que q muito mt mto bem tao super demais sempre simplesmente realmente mesmo vcs voces vc ai aqui casa ontem " +
        "segunda terca quarta quinta sexta sabado domingo semana passada almoco janta noite dia hoje tava tavam estava estavam foi foram ficou veio chegou sao ta uma amei amamos adorei adoramos adorou adoraram amou amaram gostei gostamos gostou gostaram curti " +
        "parabens arrasam arrasaram arrasou mandam mandou mandaram gente nossa caraca eita viu hein slc pessoal galera cozinheiro cozinheira cozinha chef equipe cidade bairro regiao mundo vida ja comi provei comemos melhor melhores obrigado obrigada valeu todo todos " +
        "minha meu mae pai filha filho filhos marido esposa familia nota pelo pela eu nois oi ola ao aos aquela aquele como espetaculo um acertaram em cheio jeito jeitinho gosto gelada gelado quentinha quentinho crocante fresquinha sequinha caprichada bola pelo atendimento"
    ).split(' ').toSet()
private val ANTES_DO_PRATO = setOf("a", "o", "as", "os", "da", "do", "das", "dos", "de", "desse", "dessa", "deste", "desta", "esse", "essa", "este", "esta", "na", "no", "nas", "nos", "nessa", "nesse", "pela", "pelo", "que", "q", "melhor", "delicia", "minha", "meu")

/** "X-bacon e batata frita", "2 parmegianas 3 cocas": cada prato que ele enumera aparece, e não só o que casou com mais palavras. */
private fun outrosPratosDaFrase(escrito: String, c: CardapioDaCasa, melhores: Set<String>, pontos: Map<String, Int>): Set<String> {
    val cru = escrito.trim().split(ESPACOS)
    val ditas = cru.map(::semHifenNoNome)
    val saida = LinkedHashSet<String>()
    val citados = pratosCitados(ditas, c.itens.filter { it.ativo }).filter { it.pelaCabeca }
    if (citados.size < 2) return saida
    for ((n, p) in citados.withIndex()) {
        val ids = p.itens.map { "item:${it.id}" }
        val inicio = if (p.comXis) p.onde - 1 else p.onde
        val antes = ditas.getOrNull(inicio - 1).orEmpty()
        val enumera = n == 0 || antes == "e" || antes !in LIGACOES || cru[inicio - 1].last() in ",;+"
        if (!enumera || ids.any { it in melhores }) continue
        val melhor = ids.maxOf { pontos[it] ?: 0 }
        saida += ids.filter { (pontos[it] ?: 0) == melhor }
    }
    return saida
}
/** "Coca-Cola" e "X-Bacon" chegam como uma palavra só. */
private fun semHifenNoNome(palavra: String): String = NAO_PALAVRA.replace(normalizar(palavra), "").let { if (it == "cocacola") "coca" else it }

/** Dois pratos de verdade na mesma frase, sem "de" nem "com" ligando um ao outro: "marmita parmegiana", "suco e coca". */
private fun citaDoisPratos(escrito: String, c: CardapioDaCasa): Boolean {
    val ditas = escrito.trim().split(ESPACOS).map(::semHifenNoNome)
    val citados = pratosCitados(ditas, c.itens.filter { it.ativo }).filter { it.pelaCabeca }
    return citados.zipWithNext().any { (a, b) -> a.itens.none { it in b.itens } && ditas.getOrNull((if (b.comXis) b.onde - 1 else b.onde) - 1).let { it == "e" || it !in LIGACOES } }
}

/** "0% lactose", "sem glúten", "diet", "vegano": quem escreve isso pode ter alergia ou estar de dieta. "Sem cebola" é modo de preparo, e não entra. */
private val RESTRICAO = Regex(
    "\\b(?:(?:sem|zero|0|livre de|nao (?:tem|tenha|leva|vai)) (?:adicao de )?(gluten|lactose|leite|acucar(?:es)?|ovos?|carnes?|amendoim|soja|trigo|alcool|sodio|sal|castanhas?|camarao|camaroes|frutos do mar|gorduras?|glutem|queijos?|nozes|gergelim|peixes?|mariscos?|crustaceos?|corantes?|conservantes?|fermento|porco|glutamato)" +
        "|(diet|light|ligth|ligh|(?<!to )(?<!tou )(?<!estou )(?<!sou )fitness|(?<!to )(?<!tou )(?<!estou )(?<!sou )fit|low carb|lowcarb|cetogenic[oa]|keto|hall?al|kosher|vegan[oa]s?|vegetarian[oa]s?|integra(?:l|is)|gluten free|lac free)|(gluten|lactose|acucar|alcool|gordura) zero)\\b",
)

/** Ele pediu uma restrição, e algum dos itens [mostrados] não traz isso escrito pela casa: mostrar sem dizer nada daria a entender que atende. */
fun restricaoSemRegistro(escrito: String, mostrados: List<String>, c: CardapioDaCasa): Boolean {
    val dito = " " + NAO_PALAVRA.replace(normalizar(escrito), " ").trim() + " "
    if (!RESTRICAO.containsMatchIn(dito)) return false
    val itens = mostrados.mapNotNull { token ->
        val sabor = parseSabor(token)
        val item = c.itens.firstOrNull { it.id == (sabor?.first ?: token.removePrefix("item:")) } ?: return@mapNotNull null
        val opcao = sabor?.let { (_, id) -> c.opcoes.firstOrNull { it.id == id } }?.let { o -> c.lista.firstOrNull { it.id == o.opcaoDaCasaId }?.nome }.orEmpty()
        // O ";" separa os campos: em "Coca zero" com "Bem gelada" na descrição, "zero" é o fim do nome.
        item to " " + listOf(item.nome, item.descricao, c.categorias.firstOrNull { it.id == item.categoriaId }?.nome.orEmpty(), opcao).joinToString(" ; ") { NAO_PALAVRA.replace(normalizar(it), " ").trim() }.replace("adicao de ", "") + " "
    }
    fun atende(item: Item, texto: String, p: MatchResult): Boolean {
        val oQue = (p.groupValues[1] + p.groupValues[3]).let { if (it.startsWith("acucar")) "acucar" else if (it == "glutem") "gluten" else if (' ' in it) it else it.removeSuffix("s") }
        if (oQue.isEmpty()) return dizQueE(texto, p.groupValues[2].let { COMO_A_CASA_ESCREVE[it] ?: it }) || opcaoDiz(item, dito, p, c)
        return listOf(oQue, oQue + "s", oQue + "es").any { q -> listOf("sem", "zero", "0", "livre de").any { " $it $q " in texto } || " $q free " in texto || " $q zero " in texto } ||
            (oQue == "acucar" && (SEM_ACUCAR_NO_NOME.containsMatchIn(texto) || opcaoDiz(item, dito, p, c)))
    }
    return RESTRICAO.findAll(dito).any { p ->
        // "X-bacon e coca light": light é a coca, e o x-bacon não precisa ser.
        val dela = if (p.groupValues[2] in LIGHT_OU_DIET) itensDaPalavra(escrito, p.groupValues[2], c) else emptySet()
        val desses = itens.filter { it.first.id in dela }
        if (desses.isEmpty() || desses.size == itens.size) itens.any { (item, texto) -> !atende(item, texto, p) } else desses.none { (item, texto) -> atende(item, texto, p) }
    }
}
private val LIGHT_OU_DIET = setOf("light", "ligth", "ligh", "diet")

/** Os itens do prato que vem colado antes de [palavra]: em "x-bacon e coca cola light", as cocas. */
private fun itensDaPalavra(escrito: String, palavra: String, c: CardapioDaCasa): Set<String> {
    val ditas = escrito.trim().split(ESPACOS).map(::semHifenNoNome)
    val i = ditas.indexOf(palavra)
    if (i < 1 || ditas.lastIndexOf(palavra) != i) return emptySet()
    val dono = pratosCitados(ditas, c.itens.filter { it.ativo }).lastOrNull { it.pelaCabeca && it.onde < i } ?: return emptySet()
    val entre = ditas.subList(dono.onde + 1, i)
    return if (entre.all { e -> dono.itens.any { e in normalizar(it.nome).split(NAO_PALAVRA) } && e !in LIGACOES }) dono.itens.map { it.id }.toSet() else emptySet()
}

/**
 * A casa cadastrou isso como opção do item, e ele escreveu a opção pelo nome inteiro: "coca light" com "Light", "marmita com arroz integral"
 * com "Arroz integral". "Maionese light" não faz o x-salada ser light. Só light, diet, integral e açúcar: no que é alergia, a opção não fala do prato.
 */
private fun opcaoDiz(item: Item, dito: String, pedida: MatchResult, c: CardapioDaCasa): Boolean {
    if (!OPCAO_DE_DIETA.containsMatchIn(pedida.value)) return false
    val etapas = c.etapas.filter { it.itemId == item.id && it.ativa }.map { it.id }.toSet()
    return c.opcoes.filter { it.ativa && it.etapaId in etapas }.any { o ->
        val nome = c.lista.firstOrNull { it.id == o.opcaoDaCasaId && it.acabou == null }?.let { NAO_PALAVRA.replace(normalizar(it.nome), " ").trim() }.orEmpty()
        // Em "x-salada light com maionese light", a opção só responde pelo segundo "light".
        val onde = if (nome.isEmpty()) -1 else dito.lastIndexOf(" $nome ")
        onde >= 0 && pedida.range.first > onde && pedida.range.last <= onde + nome.length
    }
}
private val OPCAO_DE_DIETA = Regex("light|diet|integra(?:l|is)|acucar")
/** "Zero lactose" não diz nada do açúcar. */
private val SEM_ACUCAR_NO_NOME = Regex("\\bdiet\\b|\\bzero\\b(?=\\s*(?:;|$)| (?:acucar|cal|calorias?|lata|latinha|pet|garrafa|gelad[ao]|\\d))")
private val COMO_A_CASA_ESCREVE = mapOf("ligth" to "light", "ligh" to "light", "hallal" to "halal", "fitness" to "fit")

/** A casa escreveu isso do prato: a palavra começa assim ("vegano", "vegana"), e não vem negada ("não é diet"). "Confit" não é "fit". */
private fun dizQueE(texto: String, oQue: String): Boolean {
    if (' ' in oQue) return " $oQue" in " $texto"
    val palavras = texto.split(' ')
    val comeco = oQue.removeSuffix("s").let { if (it.length > 4) it.dropLast(1) else it }.take(6)
    return palavras.indices.any { i -> palavras[i].startsWith(comeco) && palavras.subList(maxOf(0, i - 2), i).none { it == "nao" || it == "nem" } }
}

private val SEM_ISTO = "(?:cebol\\w*|tomat\\w*|alfac\\w*|couve|maionese|molho|salada|picles|azeiton\\w*|coentro|alho|pimenta|pimentao|farofa|arroz|feijao|gelo|ervilha|milho|oregano|salsinha|cheiro verde|repolho|cenoura|laranja|bacon|ketchup|mostarda|catupiry|cheddar)"
/** "Sem batata frita" tira a batata; em "sem tomate e batata frita" ela é outro pedido. */
private val MODO_DE_PREPARO = Regex(",?\\s*\\bsem (?:a |o |as |os )?(?:$SEM_ISTO|batatas?(?: fritas?)?)(?:(?: nem|,? sem| e sem) (?:a |o |as |os )?(?:$SEM_ISTO|batatas?(?: fritas?)?)|(?:,| e)? (?:$SEM_ISTO|batatas?(?! fritas?)))*\\b", RegexOption.IGNORE_CASE)

/** "X-salada sem tomate" é pedido de x-salada: devolve a frase sem o modo de preparo. `null`: não há um, ou não sobrou prato da casa. */
fun semModoDePreparo(escrito: String, c: CardapioDaCasa): String? =
    MODO_DE_PREPARO.replace(escrito, " ").trim().takeIf { it != escrito.trim() && pratosCitados(it.split(ESPACOS).map(::semHifenNoNome), c.itens.filter { i -> i.ativo }).any { p -> p.pelaCabeca } }

/** "Pudim diet" que a casa só tem comum: o pudim aparece como parecido ("Temos também"), e nunca como o que ele pediu. */
internal fun semRegistroVemComoParecido(r: ResultadoDaBusca?, escrito: String, c: CardapioDaCasa): ResultadoDaBusca? =
    if (r is ResultadoDaBusca.Lista && r.tipo != TipoDeAchado.NO_LUGAR && r.tipo != TipoDeAchado.TALVEZ && ('?' !in escrito || PERGUNTA_SE_TEM.containsMatchIn(normalizar(escrito))) && restricaoSemRegistro(escrito, r.tokens, c))
        r.copy(tipo = TipoDeAchado.NO_LUGAR) else r
private val PERGUNTA_SE_TEM = Regex("\\b(?:tem|teria|vende|vendem|fazem|faz)\\b")

/** O prato de que a pergunta fala, pelo nome da casa, quando é um só: "dá pra tirar o tomate do x-salada?". */
fun pratoDaPergunta(escrito: String, c: CardapioDaCasa): String? =
    pratosCitados(escrito.trim().split(ESPACOS).map(::semHifenNoNome), c.itens.filter { it.ativo }).filter { it.pelaCabeca }.flatMap { it.itens }.distinct().singleOrNull()?.nome


/** "Xis bacon" e "x salada" viram "xbacon" e "xsalada" quando a casa vende assim. */
private fun juntaOX(ditas: List<String>, daCasa: Set<String>): List<String> {
    if ("x" !in daCasa) return ditas // "xbeicon" também é "xbacon"
    val saida = ArrayList<String>()
    for (p in ditas.map { it.replace("beicon", "bacon") }) if (saida.lastOrNull().let { it == "x" || it == "xis" }) saida[saida.lastIndex] = "x$p" else saida += p
    return saida
}

/** "Parme", "strog" e "feijo": o começo do nome de um prato só. */
private fun abreviada(palavra: String, cabecas: Collection<String>): String =
    if (palavra.length < 4) palavra else cabecas.filter { it.length > palavra.length + 1 && it.startsWith(palavra) }.distinct().singleOrNull() ?: palavra

private const val MAX_PALAVRAS_DA_FRASE = 40
private const val MAX_NA_FRASE = 8
private val LIGACOES = setOf("e", "de", "da", "do", "das", "dos", "com", "c", "para", "pra", "pro", "p", "em", "no", "na", "nos", "nas", "a", "o", "as", "os", "ao", "aos", "q", "que", "x")
/** Podem vir antes do nome sem dizer que é outra comida: "me vê um", "aquela", "prato de", "um belo". */
private val SO_APOIA: Set<String> = (PALAVRAS_DE_APOIO + PALAVRAS_DE_CONVERSA.map { it.joinToString(" ") }).flatMap { it.split(' ') }.toSet() +
    setOf("aquele", "aquela", "aqueles", "aquelas", "esse", "essa", "este", "esta", "belo", "bela", "mais", "so", "ser", "vai", "logo", "solta", "sai", "me", "ve", "nos", "seu", "sua", "disponivel", "pronto", "pronta", "naquele", "naquela", "desse", "dessa", "daquele", "daquela", "nesse", "nessa") - setOf("quentinha", "quentinhas")
/** Fazem parte de muito nome e de muita conversa: sozinhas não dizem qual prato é. */
private val NUNCA_SOZINHA = setOf("casa", "dia", "hoje", "noite", "tarde", "especial", "completo", "completa", "simples", "tradicional", "natural", "leite", "grande", "comida", "almoco", "janta", "jantar", "familia", "gas", "chefe", "moda")
/** Uma letra de diferença de batata, coxinha, salada e lanche, e outra coisa na conversa. */
private val PARECE_COMIDA = setOf("barata", "baratas", "barato", "cozinha", "salgada", "salgado", "lances")
private val CITA_HAMBURGUER = Regex("\\b(?:hamburguer|burguer|hamburger|burger)\\b")
private fun ehRefrigerante(nome: String) = normalizar(nome).split(NAO_PALAVRA).any { it in MARCAS_DE_REFRIGERANTE }

/** "Quero 2 latas": quantidade e embalagem, sem dizer de quê. "2 litros" é medida e pode ser procurada. */
private fun soQuantidade(procurado: String): Boolean = procurado.split(' ').let { palavras ->
    (palavras.first().all(Char::isDigit) || palavras.first() in POR_EXTENSO) && palavras.drop(1).all { it in PALAVRAS_DE_DETALHE && it !in MEDIDAS }
}

private val VEZES = Regex("\\d{1,2}x?")
private val POR_EXTENSO = mapOf(
    "dois" to "2", "duas" to "2", "tres" to "3", "quatro" to "4", "cinco" to "5", "seis" to "6", "sete" to "7", "oito" to "8", "nove" to "9", "dez" to "10",
)

/** "3 esfirras" e "duas cocas" procuram esfirra e coca. "2 litros" é medida, e "4 queijos" fica, do jeito que a casa escreve no nome. */
private fun semAQuantidade(procurado: String, c: CardapioDaCasa): String {
    val palavras = procurado.split(' ')
    val depois = palavras.getOrNull(1) ?: return procurado
    val numero = POR_EXTENSO[palavras[0]] ?: palavras[0].takeIf(VEZES::matches) ?: return procurado
    if (depois in MEDIDAS || depois[0].isDigit()) return procurado
    val nomes = (c.itens.map { it.nome } + c.lista.map { it.nome }).map { " " + NAO_PALAVRA.replace(normalizar(it), " ").trim() }
    val formas = listOf(palavras[0], numero) + POR_EXTENSO.filterValues { it == numero }.keys
    val daCasa = formas.firstOrNull { f -> nomes.any { " $f ${depois.removeSuffix("s")}" in it } }
    return (listOfNotNull(daCasa) + palavras.drop(1)).joinToString(" ")
}

/** O adicional que ele pode não pôr não faz o prato ser vegano: "Maionese vegana" no hambúrguer de carne vale só como "maionese". */
private fun textoDaOpcao(nome: String, etapa: Etapa): String =
    if ((etapa.limitePorTamanho.values + etapa.limite).all { it.min > 0 }) nome else ALIMENTAR_PALAVRA.replace(normalizar(nome), " ")

private fun normalizar(texto: String): String =
    ACENTOS.replace(Normalizer.normalize(texto, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

private fun temRecusa(escrito: String): Boolean {
    if (NAO_ABREVIADO.containsMatchIn(escrito)) return true
    val norm = normalizar(escrito)
    if (ALERGIA_DITA.containsMatchIn(norm)) return true
    val palavras = norm.split(NAO_PALAVRA).filter { it.isNotEmpty() }
    if (palavras.any { it in RECUSAS }) return true
    for (i in palavras.indices) {
        if (palavras[i] == "sem" && palavras.getOrNull(i + 1) !in SEM_PERMITIDO) return true
    }
    return false
}

private fun semGorduraVegetal(descricao: String): String = GORDURA_VEGETAL.replace(descricao, " ")

private fun montarEntradasAVenda(
    m: Montagem,
    c: CardapioDaCasa,
    listas: Listas,
    aVenda: List<ItemAVenda>,
): List<NameEntry> {
    val categorias = c.categorias.associateBy { it.id }
    val saida = ArrayList<NameEntry>()
    for (itemAVenda in aVenda) {
        val item = itemAVenda.item
        val grupo = categorias[item.categoriaId]?.nome.orEmpty()
        val desc = semGorduraVegetal(item.descricao).trim()
        val extras = buildList {
            if (desc.isNotEmpty()) add(desc)
            item.retiraveis.forEach { add(it.nome) }
            if (ehRefrigerante(item.nome)) add("refrigerante")
            listas.escolhasDisponiveis(m, itemAVenda)
                .forEach { op -> add(textoDaOpcao(op.nome, itemAVenda.etapas.first { it.etapa.id == op.opcao.etapaId }.etapa)) }
        }
        saida += NameEntry("item:${item.id}", item.nome, grupo, extras)
        for (sabor in listas.saboresDisponiveis(m, itemAVenda)) {
            saida += NameEntry("sabor:${item.id}:${sabor.id}", sabor.nome, item.nome, sabor.casa.retiraveis.map { it.nome })
        }
    }
    return saida
}

private fun idsDe(match: NameMatch): List<String> = when (match) {
    is NameMatch.Clear -> listOf(match.id)
    is NameMatch.Several -> match.ids
    is NameMatch.Maybe -> match.ids
    is NameMatch.Type -> match.ids
    is NameMatch.Related -> match.ids
    NameMatch.None -> emptyList()
}

private fun nomeCasou(escrito: String, entry: NameEntry): NameMatch =
    findByName(escrito, listOf(NameEntry(entry.id, entry.name, "", emptyList())), PALAVRAS_DE_APOIO, PALAVRAS_DE_DETALHE, EQUIVALENTES, PALAVRAS_DE_DETALHE)

/** Quando item e sabor do mesmo item aparecem juntos, esconde os sabores se o próprio nome do item casou. */
private fun deduplicar(ids: List<String>, match: NameMatch, escrito: String, porId: Map<String, NameEntry>): List<String> {
    val distintos = ids.distinct()
    val itensComNomeCasado = HashSet<String>()
    val itensPresentes = distintos.filter { it.startsWith("item:") }.map { it.removePrefix("item:") }.toSet()
    val saboresPorItem = distintos.mapNotNull(::parseSabor).map { it.first }.toSet()
    for (itemId in itensPresentes.intersect(saboresPorItem)) {
        val entry = porId["item:$itemId"] ?: continue
        val res = nomeCasou(escrito, entry)
        if (res is NameMatch.Clear || (match is NameMatch.Maybe && res is NameMatch.Maybe)) {
            itensComNomeCasado += itemId
        }
    }
    if (itensComNomeCasado.isEmpty()) return distintos
    return distintos.filterNot { token -> parseSabor(token)?.first in itensComNomeCasado }
}

private fun tipoDe(match: NameMatch, tokens: List<String>, escrito: String, porId: Map<String, NameEntry>): TipoDeAchado = when (match) {
    is NameMatch.Clear -> if (match.exact) TipoDeAchado.EXATO else TipoDeAchado.QUIS_DIZER
    is NameMatch.Maybe -> TipoDeAchado.TALVEZ
    is NameMatch.Type -> {
        // Quando a categoria tem o mesmo nome do único item ("Marmitas" / "Marmita"), trata como acerto no nome.
        val unico = tokens.singleOrNull()?.let { porId[it] }?.let { nomeCasou(escrito, it) }
        if (unico is NameMatch.Clear) {
            if (unico.exact) TipoDeAchado.EXATO else TipoDeAchado.QUIS_DIZER
        } else {
            TipoDeAchado.VARIOS
        }
    }
    is NameMatch.Several, is NameMatch.Related, NameMatch.None -> TipoDeAchado.VARIOS
}

// ---- Em falta

private data class Ligado(
    val entry: NameEntry,
    val item: Item,
    val acabou: Boolean,
    val nomeNoAviso: String,
    val ehSabor: Boolean = false,
)

private fun procurarEmFalta(
    m: Montagem,
    escrito: String,
    procurado: String,
    casa: CasaNoTurno,
    listas: Listas,
    aVenda: List<ItemAVenda>,
    idsAVenda: Set<String>,
): ResultadoDaBusca? {
    val ligados = montarLigados(m, casa, listas)
    if (ligados.isEmpty()) return null
    val porId = ligados.associateBy { it.entry.id }
    val porEntry = ligados.associate { it.entry.id to it.entry }
    val achado = findByName(escrito, ligados.map { it.entry }, PALAVRAS_DE_APOIO, PALAVRAS_DE_DETALHE, EQUIVALENTES, PALAVRAS_DE_DETALHE)

    val candidatos = when (achado) {
        is NameMatch.Clear -> listOf(achado.id)
        is NameMatch.Several -> deduplicar(achado.ids, achado, escrito, porEntry)
        is NameMatch.Type -> {
            val dedup = deduplicar(achado.ids, achado, escrito, porEntry)
            dedup.takeIf { it.isNotEmpty() && it.all { id -> porEntry[id]?.let { e -> nomeCasou(escrito, e) } is NameMatch.Clear } }
                ?: return null
        }
        else -> return null
    }

    val faltando = candidatos.filter { it !in idsAVenda }.mapNotNull { porId[it] }
    if (faltando.isEmpty()) return null

    val avisos = faltando.map { l ->
        val nome = limpo(l.nomeNoAviso)
        if (l.acabou) "*$nome* acabou por hoje." else "*$nome* não está disponível agora."
    }.distinct()

    val parecidos = parecidosAVenda(m, listas, aVenda, faltando)
    return if (parecidos.isEmpty()) {
        ResultadoDaBusca.EmFalta(avisos)
    } else {
        ResultadoDaBusca.Lista(parecidos, TipoDeAchado.NO_LUGAR, procurado, avisos)
    }
}

private fun montarLigados(m: Montagem, casa: CasaNoTurno, listas: Listas): List<Ligado> {
    val c = casa.cardapio
    val hoje = casa.momento.dia
    val cardapios = c.cardapios.filter { it.ativo }.sortedBy { it.ordem }
    val categoriasPorCardapio = c.categorias.filter { it.ativa }
        .sortedWith(compareBy<Categoria> { it.ordem }.thenBy { it.id })
        .groupBy { it.cardapioId }
    val itensPorCategoria = c.itens.filter { it.ativo }
        .sortedWith(compareBy<Item> { it.ordem }.thenBy { it.nome.lowercase(Locale.ROOT) }.thenBy { it.id })
        .groupBy { it.categoriaId }
    val etapasPorItem = c.etapas.filter { it.ativa }
        .sortedWith(compareBy<Etapa> { it.tipo != TipoEtapa.TAMANHO }.thenBy { it.ordem }.thenBy { it.id })
        .groupBy { it.itemId }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }
        .sortedWith(compareBy<OpcaoDaEtapa> { it.ordem }.thenBy { it.id })
        .groupBy { it.etapaId }
    val daCasaPorId = c.lista.associateBy { it.id }

    val saida = ArrayList<Ligado>()
    for (cardapio in cardapios) {
        for (categoria in categoriasPorCardapio[cardapio.id].orEmpty()) {
            for (item in itensPorCategoria[categoria.id].orEmpty()) {
                if (m.maiorDeIdade == false && item.alcool) continue
                val sit = situacao(c, item.id, hoje)
                if (sit is Situacao.Sumiu && (sit.motivo == MotivoSumiu.DESLIGADO || sit.motivo == MotivoSumiu.SEM_PRECO)) continue
                val etapas = etapasPorItem[item.id].orEmpty()
                if (semPrecoCadastrado(item, etapas, opcoesPorEtapa)) continue

                val acabouItem = sit is Situacao.Sumiu && sit.motivo == MotivoSumiu.ACABOU
                val cat = listas.categoriaADizer(item)
                val nomeItem = if (cat == null) limpo(item.nome) else "${limpo(item.nome)} ($cat)"
                val desc = semGorduraVegetal(item.descricao).trim()
                val escolhas = etapas.filter { it.tipo == TipoEtapa.ESCOLHA }.flatMap { etapa ->
                    opcoesPorEtapa[etapa.id].orEmpty().mapNotNull { daCasaPorId[it.opcaoDaCasaId] }
                        .filter { m.maiorDeIdade != false || !it.alcool }
                        .map { textoDaOpcao(it.nome, etapa) }
                }
                val extras = buildList {
                    if (desc.isNotEmpty()) add(desc)
                    item.retiraveis.forEach { add(it.nome) }
                    addAll(escolhas)
                }
                saida += Ligado(NameEntry("item:${item.id}", item.nome, categoria.nome, extras), item, acabouItem, nomeItem)

                for (etapa in etapas.filter { it.tipo == TipoEtapa.SABORES }) {
                    for (op in opcoesPorEtapa[etapa.id].orEmpty()) {
                        val daCasa = daCasaPorId[op.opcaoDaCasaId] ?: continue
                        if (m.maiorDeIdade == false && daCasa.alcool) continue
                        if (item.ondeFicaOPreco == OndeFicaOPreco.SABORES &&
                            (op.precoCents ?: 0L) <= 0L && op.precoPorTamanho.values.none { it > 0L }
                        ) {
                            continue
                        }
                        val acabouSabor = acabouItem || daCasa.acabou?.valeEm(hoje) == true
                        val nomeSabor = "$nomeItem, sabor ${limpo(daCasa.nome)}"
                        saida += Ligado(
                            NameEntry("sabor:${item.id}:${op.id}", daCasa.nome, item.nome, daCasa.retiraveis.map { it.nome }),
                            item,
                            acabouSabor,
                            nomeSabor,
                            ehSabor = true,
                        )
                    }
                }
            }
        }
    }
    return saida
}

/** Rascunho sem preço não entra como "em falta", mesmo quando também está fora do dia ou acabou. */
private fun semPrecoCadastrado(item: Item, etapas: List<Etapa>, opcoesPorEtapa: Map<String, List<OpcaoDaEtapa>>): Boolean = when (item.ondeFicaOPreco) {
    OndeFicaOPreco.ITEM -> item.faltaOPreco(etapas) { id -> opcoesPorEtapa[id].orEmpty() }
    OndeFicaOPreco.TAMANHO -> etapas.filter { it.tipo == TipoEtapa.TAMANHO }
        .flatMap { opcoesPorEtapa[it.id].orEmpty() }.none { (it.precoCents ?: 0L) > 0L }
    OndeFicaOPreco.SABORES -> etapas.filter { it.tipo == TipoEtapa.SABORES }
        .flatMap { opcoesPorEtapa[it.id].orEmpty() }.none { (it.precoCents ?: 0L) > 0L || it.precoPorTamanho.values.any { p -> p > 0L } }
}

private fun parecidosAVenda(m: Montagem, listas: Listas, aVenda: List<ItemAVenda>, faltando: List<Ligado>): List<String> {
    val parecidos = LinkedHashSet<String>()
    val aVendaPorId = aVenda.associateBy { it.item.id }
    for (falta in faltando) {
        if (falta.ehSabor) {
            val itemVivo = aVendaPorId[falta.item.id]
            if (itemVivo != null) {
                for (sabor in listas.saboresDisponiveis(m, itemVivo)) {
                    parecidos += "sabor:${itemVivo.item.id}:${sabor.id}"
                    if (parecidos.size >= MAX_PARECIDOS) return parecidos.toList()
                }
                continue
            }
        }
        for (outro in aVenda) {
            if (outro.item.categoriaId == falta.item.categoriaId) {
                parecidos += "item:${outro.item.id}"
                if (parecidos.size >= MAX_PARECIDOS) return parecidos.toList()
            }
        }
    }
    return parecidos.toList()
}
