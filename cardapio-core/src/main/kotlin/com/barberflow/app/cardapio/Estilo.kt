package com.barberflow.app.cardapio

/**
 * O jeito de toda mensagem que o cliente recebe, num lugar só. As telas nascem sem enfeite ([Fala]), e é na saída que entram negrito, itálico,
 * emoji e linha vazia: quem lê o texto da tela (o nome da opção, o preço, a pergunta) nunca esbarra neles.
 *
 * Pouco enfeite: um emoji no título e nas linhas que ajudam a achar. Só os que o Android 8 mostra (Emoji 5.0), sem cor de pele nem bandeira.
 * Mensagem séria (192, alergia, cancelamento, casa chamada, recado ou alergia) sai sem nenhum: veja [naSaida].
 */
object Estilo {
    const val OLA = "👋"
    const val PRAZER = "😊"
    const val PRIVACIDADE = "🔒"
    const val CARDAPIO = "🍽️"
    const val CARRINHO = "🛒"
    const val CONFIRA = "📋"
    const val CERTO = "✅"
    const val MAIS_UM = "➕"
    const val MENOS_UM = "➖"
    const val ESCREVER = "📝"
    const val DE_NOVO = "🔁"
    const val QUANTIDADE = "🔢"
    /** Só para ler a linha copiada de uma mensagem antiga: hoje é [LIXEIRA], porque o ❌ parecia cancelar o pedido inteiro. */
    const val REMOVER = "❌"
    const val LIXEIRA = "🗑️"
    const val MUDAR = "✏️"
    const val FESTA = "🎉"
    const val PEDIDO = "📦"
    const val CONVERSA = "💬"
    /** Só DENTRO da mensagem: no começo dela o 📍 é como o WhatsApp anuncia um pino, e a resposta do robô voltaria lida como fala da casa (18/12). */
    const val LUGAR = "📍"
    /** Endereço no título ou no começo de uma resposta, onde o [LUGAR] não pode ir. */
    const val ONDE = "🏠"
    const val PAGAR = "💳"
    const val DINHEIRO = "💵"
    const val HORA = "🕐"
    const val ENTREGA = "🛵"

    /** A primeira palavra do nome da categoria, no singular e sem acento (ou plural irregular explícito). */
    private val PARES_PRATO = listOf(
        "🍱" to "marmita marmitex quentinha prato refeicao refeicoes executivo comercial almoco janta jantar pf",
        "🍕" to "pizza calzone broto brotinho esfihao",
        "🍔" to "hamburguer burger burguer lanche sanduiche artesanal smash",
        "🌭" to "hot cachorro",
        "🥟" to "pastel pasteis esfirra esfiha salgado salgadinho coxinha empada kibe quibe empadao bolinha bolinho risole enroladinho croquete folhado guioza gyoza pastelao",
        "🍝" to "macarrao massa espaguete lasanha nhoque panqueca ravioli rondelli canelone talharim fettuccine penne fusilli capeletti ramen lamen",
        "🍣" to "sushi temaki japonesa japones japa sashimi combinado poke yakisoba oriental niguiri uramaki hossomaki harumaki sunomono ceviche",
        "🍖" to "churrasco espetinho espeto carne picanha costela assado grelhado churrasquinho alcatra cupim linguica maminha contrafile bife bisteca bacon pernil leitao",
        "🍟" to "batata porcao porcoes petisco fritas acompanhamento mandioca aipim polenta anel aneis onion aperitivo tiragosto guarnicao guarnicoes molho extra adicional adicionais",
        "🥗" to "salada fit saudavel leve bowl vegetariano vegetariana vegano vegana fitness detox entrada",
        "🍲" to "sopa caldo canja feijoada ensopado dobradinha rabada mocoto sarapatel caldinho",
        "🥤" to "bebida refrigerante refri suco agua vitamina cha energetico isotonico limonada mate smoothie iogurte achocolatado coca guarana",
        "🍺" to "cerveja chope chopp",
        "🍷" to "vinho drink drinque coquetel destilado whisky uisque vodka gin gim caipirinha caipiroska espumante licor cachaca dose batida",
        "☕" to "cafe cafeteria cappuccino expresso espresso capuccino mocha pingado",
        "🍨" to "acai sorvete picole gelado milkshake gelato paleta sundae frozen casquinha",
        "🍰" to "sobremesa doce bolo torta pudim brownie brigadeiro docinho confeitaria mousse churro waffle pave tiramisu cheesecake cookie cupcake trufa bombom alfajor donut sonho rocambole beijinho cajuzinho banoffee manjar curau pamonha canjica cocada",
        CARDAPIO to "combo kit menu cardapio monte item itens tamanho peso opcao opcoes outro outros tradicional tradicionais classico classicos casa",
        "🔥" to "promocao promocoes promo oferta ofertas destaque especial especiais novidade lancamento imperdivel",
        "🍗" to "frango galeto galinha asa asinha tulipa nuggets parmegiana file",
        "🐟" to "peixe tilapia salmao bacalhau moqueca",
        "🍤" to "camarao camaroes frutos marisco lula polvo",
        "🌮" to "tapioca crepe wrap taco burrito nacho quesadilla shawarma kebab",
        "🥖" to "pao paes baguete padaria torrada bruschetta focaccia croissant beirute panini misto bauru",
        "🧀" to "queijo",
        "🍛" to "risoto arroz feijao tropeiro baiao carreteiro virado strogonoff estrogonofe",
    ).flatMap { (emoji, nomes) -> nomes.split(' ').map { it to emoji } }
    internal val PRATO_DUPLICADOS: List<String> = PARES_PRATO.groupingBy { it.first }.eachCount().filterValues { it > 1 }.keys.toList()
    private val PRATO = PARES_PRATO.toMap()

    private val DA_CASA = setOf(OLA, PRAZER, PRIVACIDADE, CARDAPIO, CARRINHO, CONFIRA, CERTO, MAIS_UM, MENOS_UM, ESCREVER, DE_NOVO, QUANTIDADE, REMOVER, LIXEIRA, MUDAR, FESTA, PEDIDO, CONVERSA, LUGAR, ONDE, PAGAR, DINHEIRO, HORA, ENTREGA)
    /** Todos os que o robô usa. Outro emoji no texto é do nome que a casa cadastrou, ou do que o cliente escreveu. */
    val EMOJIS: Set<String> = DA_CASA + PRATO.values

    /**
     * "Pizzas", "Mini pizzas", "Pizzas doces": 🍕. "Combos", "Combo pizza": 🍽️. "Promoções": 🔥.
     * Misturas de grupos ("Pizzas e bebidas", "Marmitas, pizzas"): 🍽️; todas no mesmo grupo ("Açaí e sorvetes"): 🍨.
     * Genéricos ("Doces", "Tradicionais", "Caixas") ou nomes próprios da casa ("Da Vovó") herdam do [cardapio] pai, quando houver.
     */
    fun daCategoria(nome: String, cardapio: String? = null): String? {
        val limpo = semHifen(nomeSimples(nome))
        val palavras = limpo.split(NAO_E_LETRA_NEM_NUMERO).filter { it.isNotEmpty() }
        val nomes = palavras.dropWhile { it in ANTES_DO_PRATO }
        val primeira = nomes.firstOrNull() ?: return null
        val juntaOutro = nomes.any { it == "e" } || JUNTA.containsMatchIn(nome)
        // "Doces" num cardápio de pizzas são as pizzas doces; "Tradicionais", "Peças avulsas", "Caixas" e "Mais opções" herdam do cardápio pai quando específico.
        if (!juntaOutro) {
            if ((primeira in HERDA_DO_CARDAPIO || primeira.removeSuffix("s") in HERDA_DO_CARDAPIO) && cardapio != null) {
                daCategoria(cardapio, null)?.takeIf { it != CARDAPIO }?.let { return it }
            }
            return pratoDaParte(nomes) ?: cardapio?.let { daCategoria(it, null) }
        }
        val partes = limpo.split(SEPARA_JUNTO)
            .map { it.split(NAO_E_LETRA_NEM_NUMERO).filter(String::isNotEmpty) }
            .filter { it.isNotEmpty() }
            .map(::pratoDaParte)
        return when {
            partes.isNotEmpty() && partes.all { it != null } && partes.distinct().size == 1 -> partes.first()
            partes.any { it != null } -> CARDAPIO
            else -> cardapio?.let { daCategoria(it, null) }
        }
    }

    private fun pratoDaParte(palavras: List<String>): String? {
        val nomes = palavras.dropWhile { it in ANTES_DO_PRATO }
        val primeira = nomes.firstOrNull() ?: return null
        if (primeira == "x" && nomes.size > 1) return "🍔"
        return prato(primeira)
    }

    private fun prato(nome: String): String? = nomeSimples(nome).substringBefore(' ').let { p -> PRATO[p] ?: PRATO[p.removeSuffix("s")] ?: PRATO[p.removeSuffix("es")] }
    private val HERDA_DO_CARDAPIO = setOf(
        "doce", "peca", "caixa", "tradicional", "tradicionais", "especial", "especiais",
        "classico", "classicos", "broto", "brotinho", "mais", "outro", "item", "itens", "monte", "tamanho", "por",
        "casa", "opcao", "opcoes",
    )
    private val ANTES_DO_PRATO = setOf("mini", "nossa", "nossas", "nosso", "nossos", "as", "os", "super", "comida", "cento", "de")
    private val NAO_E_LETRA_NEM_NUMERO = Regex("[^a-z0-9]+")
    private val JUNTA = Regex("(?<!\\d),(?!\\d)|[/&+]")
    private val SEPARA_JUNTO = Regex("(?<!\\d),(?!\\d)|[/&+]|\\be\\b")

    // ---- As peças

    /** "🛒 *Seu pedido até agora*". O nome que a casa já cadastrou com emoji não ganha outro, aqui e em [opcao]. */
    fun titulo(texto: String, emoji: String? = null): String = comEmoji(emoji.takeUnless { temDesenho(texto) }, "*${comPreco(limpo(texto))}*")

    fun comEmoji(emoji: String?, texto: String): String = if (emoji == null) texto else "$emoji $texto"

    /** "*1*  🍱 Marmitas", e embaixo a descrição em itálico. [marca]: ")" na lista em que um nome começa por número ("10 mini coxinhas"). */
    fun opcao(numero: Int, texto: String, emoji: String? = null, marca: String = ""): String {
        val linhas = texto.lines()
        return (listOf("*$numero$marca*  " + comEmoji(emoji.takeUnless { temDesenho(linhas.first()) }, comPreco(limpo(linhas.first())))) + linhas.drop(1).mapNotNull(::detalhe)).joinToString("\n")
    }

    private fun temDesenho(texto: String): Boolean = DESENHO.containsMatchIn(texto)

    fun menuPrincipal(marca: String = ""): String = opcao(0, "Menu principal", marca = marca)

    /** Em itálico. Vazio não vira "__". */
    fun detalhe(texto: String): String? = limpo(texto).ifEmpty { null }?.let { "_${it}_" }

    /** "Média, R$ 22,00" vira "Média · R$ 22,00". A vírgula que não é do preço fica. */
    fun comPreco(texto: String): String = texto.replace(ANTES_DO_PRECO, " · ")
    private val ANTES_DO_PRECO = Regex(", (?=(\\+ )?R\\$ \\d|entrega grátis$)")

    /** "*Total: R$ 33,00*" e, embaixo, "_com a entrega de R$ 5,00_". */
    fun total(rotulo: String, cents: Long, detalhe: String = ""): List<String> = listOfNotNull("*$rotulo: ${reais(cents)}*", detalhe(detalhe))

    // ---- A saída

    /**
     * O texto como ele sai. Em mensagem séria nenhum emoji, nem o da tela que vai embaixo dela: carinha ao lado de "ligue 192" ou "foi
     * cancelado" é falta de respeito. [comEmojis]: a casa pode desligar todos nos ajustes.
     */
    fun naSaida(texto: String, comEmojis: Boolean = true): String = if (comEmojis && !ehSeria(texto)) texto else semEmoji(texto)

    fun ehSeria(texto: String): Boolean = SERIA.containsMatchIn(texto)
    private val SERIA = Regex(
        "192 \\(SAMU\\)|sobre alergia ou restrição|A alergia não coube|recado ou alergia, mande|Se for alergia, mande|Apagar seus dados|Apagamos seu nome" +
            "|[Aa]visei a casa|(?:preciso de|é) uma pessoa da casa|já foi avisada" +
            "|foi cancelado|cancelei|esvaziei o pedido|casa devolver o valor|Passou da hora prevista" +
            // A frase guardada no recado: pode ser uma doença que o robô não conhece.
            "|Se for alergia ou precisar de resposta|Se era um recado, ele já vai|Não anotei esse recado\\. Mande|Para cancelar o pedido, mande",
    )

    /** Tira só os do robô, e só onde ele os põe: no começo da linha, depois do número da opção e no fim. O nome da casa pode ter o dele. */
    fun semEmoji(texto: String): String = texto.lines().joinToString("\n") { NO_LUGAR.replace(it) { m -> m.groupValues[1] } }
    private val NO_LUGAR = EMOJIS.joinToString("|") { Regex.escape(it.removeSuffix("\uFE0F")) + "\uFE0F?" }.let { Regex("^(\\s*\\*?\\d+\\)?\\*?\\s+|\\s+)?(?:$it) | (?:$it)$") }

    /** O texto sem enfeite nenhum, linha por linha: serve para comparar com o que já foi enviado, no jeito de hoje ou no antigo. */
    fun semEnfeite(texto: String): String =
        semEmoji(texto).lines().map { l -> l.filterNot { it == '*' || it == '_' }.replace(" · ", ", ").replace(ESPACOS_JUNTOS, " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    private val ESPACOS_JUNTOS = Regex("[ \\u00A0\\u202F]+")
}

/**
 * O cliente copiou a linha da opção e mandou de volta: "*1*  🍱 Marmitas", "1 Marmitas" ou "🍱 Marmitas · R$ 22,00". Vale quando o número e o
 * texto são os da mesma opção. [opcoes]: as linhas da tela, na ordem, sem enfeite. [escrita]: as linhas como o robô as escreveu, nas opções em que
 * o número pode ser quantidade ("2 Coca" são duas): nessas, número e nome juntos só valem iguais ao que ele escreveu ([ehALinhaEscrita]). `null` = não é cópia.
 */
internal fun numeroDaCopia(escrito: String, opcoes: List<String>, escrita: (Int) -> List<String>? = { null }): Int? {
    fun simples(t: String) = nomeSimples(Estilo.semEnfeite(DESENHO.replace(t, " ")).replace("\n", " ")).replace(DEPOIS_DO_NUMERO, "$1 ")
    if (riscado(escrito)) return null
    val dito = simples(escrito)
    // "*1*": só o número, com o negrito que veio junto na cópia.
    if ('*' in escrito) dito.toIntOrNull()?.takeIf { it in 0..opcoes.size }?.let { return it }
    if (ehMenuPrincipal(escrito)) return 0
    val copiado = SINAL_DE_COPIA.containsMatchIn(escrito.trim()) || Estilo.semEmoji(escrito) != escrito
    return opcoes.indices.filter { i ->
        val inteira = simples(opcoes[i]); val primeira = simples(opcoes[i].lines().first())
        val linhas = escrita(i)
        (copiado && (dito == primeira || dito == inteira)) || if (linhas != null) ehALinhaEscrita(escrito, linhas) else dito == "${i + 1} $primeira" || dito == "${i + 1} $inteira"
    }.singleOrNull()?.plus(1)
}

/**
 * Igual à linha que o robô escreveu, inteira ou só o começo dela, com os emojis ligados ou desligados: fora só o negrito e o itálico, que o WhatsApp
 * às vezes não copia. "2 coca 😊" é carinho do cliente, e não enfeite nosso. Um espaço só, em vez dos dois, vale quando outra coisa prova a
 * cópia: o negrito no número, o emoji no lugar dele ou o preço.
 */
private fun ehALinhaEscrita(escrito: String, linhas: List<String>): Boolean {
    fun semMarca(t: String) = t.lines().joinToString("\n") { l -> l.filterNot { it == '*' || it == '_' || it == '\uFE0F' }.trim() }.trim()
    fun umEspaco(t: String) = t.replace(MAIS_DE_UM_ESPACO, " ")
    val dito = semMarca(escrito); val negrito = NUMERO_EM_NEGRITO.containsMatchIn(escrito.trim())
    return linhas.indices.any { ate ->
        val nossa = linhas.take(ate + 1).joinToString("\n")
        listOf(nossa, Estilo.semEmoji(nossa)).any { t ->
            val nome = t.replace(NUMERO_EM_NEGRITO, "").trim(); val provado = negrito || " · " in nome.lines().first() || DESENHO.find(nome)?.range?.first == 0
            dito == semMarca(t) || (provado && umEspaco(dito) == umEspaco(semMarca(t)))
        }
    }
}
private val NUMERO_EM_NEGRITO = Regex("^\\*\\d{1,2}\\)?\\*")
private val MAIS_DE_UM_ESPACO = Regex("[ \\u00A0\\u202F]+")

/**
 * "*4*  Mudar entrega" ou "2  📝 Escrever uma observação": tem a cara de uma linha de opção nossa, mesmo que a tela dela já tenha passado. Não
 * escolhe nada ([numeroDaCopia] é que escolhe), só não é recado para a cozinha.
 */
internal fun pareceLinhaDeOpcao(escrito: String): Boolean = LINHA_DE_OPCAO.containsMatchIn(escrito.trim())
private val LINHA_DE_OPCAO = Regex("^(?:\\*\\d{1,2}\\)?\\*|\\d{1,2}\\)?(?: {2}| (?=" + Estilo.EMOJIS.joinToString("|") { Regex.escape(it.removeSuffix("\uFE0F")) + "\uFE0F?" } + "))) *\\S")

/** "*0*  Menu principal", copiado de qualquer tela. Roda em toda mensagem: a que não tem "menu" sai logo. */
fun ehMenuPrincipal(escrito: String): Boolean = escrito.length <= 40 && escrito.contains("menu", ignoreCase = true) && nomeSimples(Estilo.semEnfeite(escrito)).replace(DEPOIS_DO_NUMERO, "$1 ") == "0 menu principal"

/** Qualquer emoji, os do robô e os que a casa pôs no nome. */
private val DESENHO = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2300}-\\x{23FF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}]")

/** "1) Marmitas" e "1. Marmitas". */
private val DEPOIS_DO_NUMERO = Regex("^(\\d{1,2})[.)-] ")
private val SINAL_DE_COPIA = Regex("[*·]| {2}|R\\$")
