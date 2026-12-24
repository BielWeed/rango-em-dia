package com.barberflow.app.cardapio

/*
 * O lembrete do resumo: quem escreveu "2 marmitas sem cebola" no começo pode achar que já foi anotado. A frase volta só para ele; para a
 * casa vai apenas o que ele escrever na observação.
 */

private val PALAVRA_OU_SINAL = Regex("[\\p{L}\\p{M}\\d]+|[^\\s\\p{L}\\p{M}\\d]")
private val ARTIGOS = setOf("a", "o", "as", "os")
/** Entre "sem" e o que se tira: "sem a cebola", "sem nenhum molho". */
private val ENCHIMENTO = ARTIGOS + setOf("de", "da", "do", "um", "uma", "muito", "muita", "nenhum", "nenhuma", "nada")
private val LIGA = setOf("e", "nem", ",")
/** Aqui a lista acabou: "sem cebola e uma coca", "sem cebola, por favor". */
private val OUTRO_ASSUNTO = setOf(
    "e", "nem", "um", "uma", "dois", "duas", "tres", "com", "sem", "nao", "por", "pra", "para", "no", "na", "ao", "pf", "favor", "obrigado", "obrigada", "que", "mais",
    "quero", "bem", "mal", "pouco", "pouca", "extra", "tira", "tirar", "outro", "outra", "entrega", "entregar", "retirada", "pix", "dinheiro", "cartao", "troco", "ta", "ok",
)
/** "Dinheiro sem troco", "casa sem número", "rua sem saída" e "sem pressa" não são sobre a comida. */
private val NAO_E_COMIDA = setOf("troco", "numero", "pressa", "saida")
/** "Não quero pagar no cartão" não é tirar nada do prato. */
private val NAO_SE_RECUSA = setOf("pagar", "cancelar", "esperar")
/** "Casa extra 5" é endereço. */
private val LUGAR = setOf("casa", "rua", "apto", "apartamento", "bloco", "lote", "quadra")
/** "Um pouco maior" e "um pouco mais tarde" não são sobre a comida. */
private val COMPARA = setOf("maior", "menor", "antes", "depois", "tarde", "cedo")

/** Um pedido especial achado no texto: as marcas dele e onde começa e acaba, em palavras. */
private data class Achado(val marcas: List<String>, val de: Int, val ate: Int)

/** O texto em palavras e sinais: como foram escritos ([trecho]) e sem acento nem maiúscula ([t]). */
private class Lido(texto: String) {
    private val original = java.text.Normalizer.normalize(texto, java.text.Normalizer.Form.NFC)
        .filter { Character.getType(it) != Character.FORMAT.toInt() }.map { if (Character.isSpaceChar(it)) ' ' else it }.joinToString("")
    private val palavras = PALAVRA_OU_SINAL.findAll(original).toList()
    val t: List<String> = palavras.map { if (it.value.first().isLetterOrDigit()) nomeSimples(it.value) else it.value }
    fun trecho(a: Achado): String = original.substring(palavras[a.de].range.first, palavras[a.ate].range.last + 1).lowercase()
    fun ehPalavra(i: Int): Boolean = t[i].firstOrNull()?.isLetterOrDigit() == true
}

private fun achados(l: Lido): List<Achado> {
    val t = l.t
    fun coisa(i: Int) = t.getOrNull(i)?.let { it.firstOrNull()?.isLetter() == true && it !in OUTRO_ASSUNTO && it !in ENCHIMENTO } == true
    fun semOEnchimento(i: Int): Int { var j = i; while (t.getOrNull(j) in ENCHIMENTO) j++; return j }
    // Onde estão a coisa que começa em [i] e as que vêm presas a ela por "e", "nem" ou vírgula.
    fun coisas(i: Int): List<Int> {
        var j = semOEnchimento(i)
        if (!coisa(j)) return emptyList()
        val achadas = mutableListOf(j)
        while (t.getOrNull(j + 1) in LIGA) {
            var k = j + 2
            while (t.getOrNull(k) in ARTIGOS) k++
            if (!coisa(k)) break
            achadas += k
            j = k
        }
        return achadas
    }
    val achados = mutableListOf<Achado>()
    fun marcas(tipo: String, onde: List<Int>) = onde.map { "$tipo:${t[it].removeSuffix("s")}" }.ifEmpty { listOf("$tipo:?") }
    // [soComCoisa]: "tira" e "não quero" sozinhos são outra conversa.
    fun tira(de: Int, i: Int, soComCoisa: Boolean = false) {
        if (t.getOrNull(semOEnchimento(i)) in NAO_E_COMIDA) return
        val onde = coisas(i)
        if (onde.isNotEmpty() || !soComCoisa) achados += Achado(marcas("sem", onde), de, onde.lastOrNull() ?: (i - 1))
    }
    // "Pouco sal" e "arroz pouco", "extra bacon" e "bacon extra".
    fun aoRedor(tipo: String, i: Int) {
        val onde = coisas(i + 1).ifEmpty { listOf(i - 1).filter(::coisa) }
        achados += Achado(marcas(tipo, onde), minOf(i, onde.firstOrNull() ?: i), maxOf(i, onde.lastOrNull() ?: i))
    }
    for ((i, palavra) in t.withIndex()) {
        val antes = t.getOrNull(i - 1)
        val depois = t.getOrNull(i + 1)
        when (palavra) {
            "sem" -> tira(i, i + 1)
            "tira", "tirar", "tire", "tirando" -> tira(i, i + 1, soComCoisa = true)
            "nao" -> if (depois?.startsWith("coloc") == true) tira(i, i + 2)
                else if ((depois == "quero" || depois == "quer" || depois == "queria") && t.getOrNull(i + 2) !in NAO_SE_RECUSA) tira(i, i + 2, soComCoisa = true)
            // "Chego daqui a pouco" não é sobre a comida.
            "pouco", "pouca", "poucos", "poucas" ->
                if (antes != "a" && depois !in COMPARA && !(depois == "mais" && t.getOrNull(i + 2) in COMPARA)) aoRedor("pouco", i)
            "extra" -> if (!(antes in LUGAR && depois?.firstOrNull()?.isDigit() == true)) aoRedor("extra", i)
            "passado", "passada", "passados", "passadas" -> if (antes == "bem" || antes == "mal") achados += Achado(listOf("ponto:$antes passado"), i - 1, i)
            // "Ao ponto de ônibus" é lugar.
            "ponto" -> if (antes == "ao" && depois != "de" && depois != "da" && depois != "do") achados += Achado(listOf("ponto:ao ponto"), i - 1, i)
        }
    }
    return achados
}

/**
 * O que o texto pede de especial, uma marca por coisa: "sem:cebola", "pouco:sal", "extra:bacon", "ponto:bem passado". Serve para saber se a
 * frase do começo tem o que lembrar e se o recado já disse o mesmo. "?" no lugar da coisa: pediu, mas não dá para saber o quê.
 */
fun pedidosEspeciais(texto: String): Set<String> = achados(Lido(texto)).flatMap { it.marcas }.toSet()

private val QUANTIDADE = setOf("um", "uma", "dois", "duas", "tres", "quatro", "cinco", "seis", "meia", "meio")
private fun ehQuantidade(palavra: String?) = palavra != null && (palavra.firstOrNull()?.isDigit() == true || palavra in QUANTIDADE)
private val GENTILEZA = setOf("oi", "ola", "bom", "boa", "dia", "tarde", "noite", "por", "favor", "pf", "pfv", "obrigado", "obrigada", "muito")
private val PEDE = setOf("quero", "queria", "gostaria", "de", "manda", "mandar", "me", "ve", "vou", "querer", "pedir", "pode", "ser")

/** O trecho acaba aqui mesmo: "sem cebola roxa", "sem molho de alho" e "sem cebola não" continuam. */
private fun acabaInteiro(l: Lido, a: Achado, todos: List<Achado>): Boolean {
    val i = a.ate + 1
    fun outroEm(j: Int) = todos.any { it.de == j }
    return i >= l.t.size || !l.ehPalavra(i) || outroEm(i) || l.t[i] in GENTILEZA || (l.t[i] == "e" || l.t[i] == "mais") && (outroEm(i + 1) || ehQuantidade(l.t.getOrNull(i + 1)))
}

/** O pedido especial dele, se sair inteiro da frase, para o lembrete mostrar o que escrever. */
private fun exemploDeRecado(frase: String): String {
    val l = Lido(frase)
    val todos = achados(l)
    return todos.firstOrNull { a -> a.marcas.none { it.endsWith("?") } && acabaInteiro(l, a, todos) }?.let(l::trecho) ?: "sem cebola"
}

/** Antes de um pedido especial, diz a qual prato ele vale ("um sem cebola", "só 1 sem") ou o vira do avesso ("não é sem cebola"). */
private val AMARRA = setOf("um", "uma", "outro", "outra", "metade", "meia", "so", "apenas", "somente", "nao", "nem")
/** Num pedaço que sobra, isso é recado e não item. */
private val NAO_E_ITEM = setOf("outro", "outra", "so", "apenas", "somente", "metade", "nao", "na", "no", "dele", "dela", "deles", "delas", "cada")
private val SEPARA = setOf(",", ".", ";", ":", "!", "+", "e", "mais")

/** Um pedaço da frase fora dos pedidos especiais, da palavra [de] à [ate]. [nome]: o do item, sem a quantidade; `null`: não é claramente um item. */
private data class Pedaco(val de: Int, val ate: Int, val nome: List<Int>?)

/** Os pedaços que não são só cumprimento. */
private fun sobras(l: Lido, especiais: List<Achado>): List<Pedaco> {
    val sobras = mutableListOf<Pedaco>()
    var palavras = mutableListOf<Int>()
    fun fecha() {
        if (palavras.any { l.t[it] !in GENTILEZA }) {
            val dito = palavras.dropWhile { l.t[it] in PEDE || l.t[it] in GENTILEZA }
            val nome = dito.drop(1)
            // Duas quantidades no mesmo pedaço ("2 x-bacon 1 coca") são dois itens colados: não dá para saber de qual é o quê.
            val item = ehQuantidade(dito.firstOrNull()?.let(l.t::get)) && nome.none { ehQuantidade(l.t[it]) } && palavras.none { l.t[it] in NAO_E_ITEM }
            sobras += Pedaco(palavras.first(), palavras.last(), nome.takeIf { item })
        }
        palavras = mutableListOf()
    }
    for (i in l.t.indices) when {
        especiais.any { i in it.de..it.ate } || l.t[i] in SEPARA -> fecha()
        l.ehPalavra(i) -> palavras += i
    }
    fecha()
    return sobras
}

/**
 * Com mais de um item, cada pedido especial vai com o nome do item logo antes dele ("x-bacon sem cebola"). `null`: algum não está preso a um
 * item, ou dois têm o mesmo nome.
 */
private fun comONomeDoItem(l: Lido, especiais: List<Achado>, itens: List<Pedaco>): String? {
    // De cada item, até onde vão os pedidos especiais presos a ele. "Sem cebola e bem passado": o segundo segue o primeiro.
    val presos = linkedMapOf<Pedaco, Int>()
    for (a in especiais) {
        val dono = itens.lastOrNull { it.ate < a.de } ?: return null
        val ate = presos[dono]
        if (ate == null && (dono.ate != a.de - 1 || dono.nome.isNullOrEmpty())) return null
        presos[dono] = maxOf(ate ?: a.ate, a.ate)
    }
    if (presos.keys.map { dono -> dono.nome.orEmpty().map { l.t[it].removeSuffix("s") } }.toSet().size < presos.size) return null
    return presos.entries.joinToString("; ") { (dono, ate) -> l.trecho(Achado(emptyList(), dono.nome.orEmpty().first(), ate)) }
}

/**
 * A frase copiada na observação vira só o que ela pede de especial: os itens já estão cobrados, e a cozinha não pode ler item que ninguém
 * cobrou. Com mais de um item, o nome dele vai junto, para ela saber de qual é. Só quando o resto é claramente item ou cumprimento e nada
 * muda o sentido do pedido; na dúvida, fica como ele escreveu.
 */
internal fun recadoSemOsItens(escrito: String, frase: String): String {
    fun palavras(l: Lido) = l.t.indices.filter(l::ehPalavra).map { l.t[it] }
    val l = Lido(fraseLimpa(escrito))
    if (frase.isEmpty() || palavras(l) != palavras(Lido(frase))) return escrito
    val todos = achados(l)
    val inteiros = todos.all { a ->
        val antes = l.t.getOrNull(a.de - 1)
        a.marcas.none { it.endsWith("?") } && acabaInteiro(l, a, todos) && antes !in AMARRA && antes?.firstOrNull()?.isDigit() != true
    }
    val itens = sobras(l, todos)
    if (todos.isEmpty() || !inteiros || itens.any { it.nome == null }) return escrito
    if (itens.size > 1) return comONomeDoItem(l, todos, itens) ?: escrito
    return todos.joinToString("; ") { l.trecho(it) }
}

/** No recado, "tirar a cebola" e "alergia a cebola" também dizem "sem cebola". */
private val OUTRO_JEITO_DE_DIZER_SEM = Regex("\\b((re)?tira[rm]?|(alergi[ac]\\w*|intoleran\\w*)( (a|ao))?)\\b")

/** O recado, junto com os ingredientes já tirados, diz tudo que a frase pediu? Na dúvida, não. */
private fun recadoCobre(frase: String, recado: String, tirados: List<String>): Boolean =
    (pedidosEspeciais(nomeSimples(recado).replace(OUTRO_JEITO_DE_DIZER_SEM, "sem")).filterNot { it.endsWith("?") } + tirados).containsAll(pedidosEspeciais(frase))

private val ENTRE_PALAVRAS = Regex("[\\s\\p{Z}\\p{Cc}]+")
/** Fins de endereço que o WhatsApp transforma em link. */
private val FINS_DE_SITE = setOf("com", "net", "org", "br", "io", "me", "ly", "app", "link", "xyz", "info", "site", "online", "shop", "store")

private fun ehLink(palavra: String): Boolean {
    if ("://" in palavra || palavra.startsWith("www.", ignoreCase = true)) return true
    val partes = palavra.substringBefore('/').trim { !it.isLetterOrDigit() }.split('.')
    return partes.size > 1 && partes.all { it.isNotEmpty() } && partes.last().lowercase() in FINS_DE_SITE
}

/**
 * O texto do cliente pronto para voltar a ele numa linha só: sem quebra de linha, sem link, sem marca de negrito e sem o que ninguém vê
 * (menos o que junta um desenho ao outro), com no máximo [letras].
 */
fun fraseLimpa(texto: String, letras: Int = MAX_FRASE): String = texto.split(ENTRE_PALAVRAS).filterNot(::ehLink)
    .map { p -> limpo(p.filter { Character.getType(it) != Character.FORMAT.toInt() || it == '\u200D' }).replace('"', '\'') }
    .filter { it.isNotEmpty() }.joinToString(" ").let { cortadoInteiro(it, letras) }

/** [cortado] sem partir um desenho ao meio. */
private fun cortadoInteiro(texto: String, max: Int): String = cortado(texto, max).let {
    if (it.length < texto.length && it.length > 1 && it[it.length - 2].isHighSurrogate()) it.dropLast(2) + "…" else it
}

/** O que se guarda da frase, e o que dela aparece no resumo. */
private const val MAX_FRASE = 500
private const val FRASE_NO_RESUMO = 120

/** [numero]: o da observação neste resumo. `null`: não há o que lembrar. */
internal fun lembreteDaFrase(p: Pedido, numero: Int): String? {
    if (p.fraseDoComeco.isEmpty()) return null
    // Nome de duas palavras ("Cebola roxa") não casa com "sem cebola", e o lembrete fica: é o erro barato.
    val tirados = p.montagem.carrinho.flatMap { it.sem }.map { "sem:${nomeSimples(it.nome).removeSuffix("s")}" }
    if (recadoCobre(p.fraseDoComeco, p.observacao, tirados)) return null
    return "Você escreveu no começo: \"${cortadoInteiro(p.fraseDoComeco, FRASE_NO_RESUMO)}\". " +
        "Se faltou algum recado, como *${exemploDeRecado(p.fraseDoComeco)}*, mande *$numero* e escreva só o recado."
}
