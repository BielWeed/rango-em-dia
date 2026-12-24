package com.barberflow.app.cardapio

/*
 * O lembrete do resumo: quem escreveu "2 marmitas sem cebola" no começo pode achar que já foi anotado. A frase volta só para ele; para a
 * casa vai apenas o que ele escrever na observação.
 */

private val PALAVRA_OU_SINAL = Regex("[\\p{L}\\d]+|[^\\s\\p{L}\\d]")
private val ARTIGOS = setOf("a", "o", "as", "os")
/** Entre "sem" e o que se tira: "sem a cebola", "sem nenhum molho". */
private val ENCHIMENTO = ARTIGOS + setOf("de", "da", "do", "um", "uma", "muito", "muita", "nenhum", "nenhuma", "nada")
private val LIGA = setOf("e", "nem", ",")
/** Aqui a lista acabou: "sem cebola e uma coca", "sem cebola, por favor". */
private val OUTRO_ASSUNTO = setOf(
    "e", "nem", "um", "uma", "dois", "duas", "tres", "com", "sem", "nao", "por", "pra", "para", "no", "na", "pf", "favor", "obrigado", "obrigada", "que", "mais",
    "quero", "bem", "pouco", "pouca", "extra", "entrega", "entregar", "retirada", "pix", "dinheiro", "cartao", "troco", "ta", "ok",
)
/** "Dinheiro sem troco", "casa sem número" e "sem pressa" não são sobre a comida. */
private val NAO_E_COMIDA = setOf("troco", "numero", "pressa")

/**
 * O que o texto pede de especial, uma marca por coisa: "sem:cebola", "pouco:sal", "extra:bacon", "ponto:bem passado". Serve para saber se a
 * frase do começo tem o que lembrar e se o recado já disse o mesmo. "?" no lugar da coisa: pediu, mas não dá para saber o quê.
 */
fun pedidosEspeciais(texto: String): Set<String> {
    val t = PALAVRA_OU_SINAL.findAll(nomeSimples(texto)).map { it.value }.toList()
    fun coisa(i: Int) = t.getOrNull(i)?.takeIf { it.first().isLetter() && it !in OUTRO_ASSUNTO && it !in ENCHIMENTO }
    fun semOEnchimento(i: Int): Int { var j = i; while (t.getOrNull(j) in ENCHIMENTO) j++; return j }
    // A coisa que começa em [i] e as que vêm presas a ela por "e", "nem" ou vírgula.
    fun coisas(i: Int): List<String> {
        var j = semOEnchimento(i)
        val achadas = mutableListOf(coisa(j) ?: return emptyList())
        while (t.getOrNull(j + 1) in LIGA) {
            var k = j + 2
            while (t.getOrNull(k) in ARTIGOS) k++
            achadas += coisa(k) ?: break
            j = k
        }
        return achadas
    }
    val marcas = mutableSetOf<String>()
    fun marca(tipo: String, achadas: List<String>) = achadas.ifEmpty { listOf("?") }.forEach { marcas += "$tipo:${it.removeSuffix("s")}" }
    fun tira(i: Int) { if (t.getOrNull(semOEnchimento(i)) !in NAO_E_COMIDA) marca("sem", coisas(i)) }
    // "Pouco sal" e "arroz pouco", "extra bacon" e "bacon extra".
    fun aoRedor(tipo: String, i: Int) = marca(tipo, coisas(i + 1).ifEmpty { listOfNotNull(coisa(i - 1)) })
    for ((i, palavra) in t.withIndex()) when (palavra) {
        "sem" -> tira(i + 1)
        "nao" -> if (t.getOrNull(i + 1)?.startsWith("coloc") == true) tira(i + 2)
        // "Chego daqui a pouco" não é sobre a comida.
        "pouco", "pouca", "poucos", "poucas" -> if (t.getOrNull(i - 1) != "a") aoRedor("pouco", i)
        "extra" -> aoRedor("extra", i)
        "passado", "passada", "passados", "passadas" -> if (t.getOrNull(i - 1) == "bem") marcas += "ponto:bem passado"
    }
    return marcas
}

/** No recado, "tirar a cebola" e "alergia a cebola" também dizem "sem cebola". */
private val OUTRO_JEITO_DE_DIZER_SEM = Regex("\\b((re)?tira[rm]?|(alergi[ac]\\w*|intoleran\\w*)( (a|ao))?)\\b")

/** O recado diz tudo que a frase pediu? Na dúvida, não. */
private fun recadoCobre(frase: String, recado: String): Boolean =
    pedidosEspeciais(nomeSimples(recado).replace(OUTRO_JEITO_DE_DIZER_SEM, "sem")).filterNot { it.endsWith("?") }.containsAll(pedidosEspeciais(frase))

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
    if (p.fraseDoComeco.isEmpty() || p.montagem.carrinho.any { it.escolhas.semIngredientes.isNotEmpty() }) return null
    if (recadoCobre(p.fraseDoComeco, p.observacao)) return null
    return "Você escreveu no começo: \"${cortadoInteiro(p.fraseDoComeco, FRASE_NO_RESUMO)}\". Se faltou algo, mande *$numero* e escreva."
}
