package com.barberflow.app.cardapio

/** Onde um pedaço do recado acaba: "entregar no portão, a firma paga amanhã" são dois assuntos. */
private val FIM_DO_TRECHO = Regex("[.,;!?()]")
private const val NUMERO_POR_EXTENSO = "uma|duas|tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze"
private val HORA_DITA = Regex(
    "\\b([01]?[0-9]|2[0-3]) ?(h|hs|hr|hrs|hora|horas)\\b|\\b([01]?[0-9]|2[0-3])(h|:)[0-5][0-9]\\b|\\b([0-9]{1,2}|$NUMERO_POR_EXTENSO) (em ponto|e meia)\\b|\\b($NUMERO_POR_EXTENSO) horas?\\b|" +
        "\\b([0-9]{1,2}|$NUMERO_POR_EXTENSO) (da|de) (manha|tarde|noite)\\b|\\b(as|pras|ate) (sete|oito|nove|dez|onze|doze)$|\\b(meio dia|meia noite)\\b|\\bagendar\\b|\\bagendad[oa]\\b",
)
private val DIAS_SO_DIAS = setOf("sabado", "domingo")
/** "A segunda marmita" é ordem, e "na segunda" é dia. */
private val DIAS_QUE_CONTAM = setOf("segunda", "terca", "quarta", "quinta", "sexta")
private val DEPOIS_DO_DIA = setOf("feira", "as", "ao", "a", "de", "por", "pelo", "pela", "ate", "meio", "depois", "antes", "cedo", "que", "eu", "vou", "te", "no", "na", "para", "pra", "pro", "e", "quando", "me", "ok", "ta", "viu", "obrigado", "obrigada")
private val ARTIGO = setOf("a", "as", "uma", "da", "cada")
private val PARA = setOf("para", "pra", "pro", "pras")
/** "Sexta-feira", "na segunda de manhã": a frase inteira é o dia. */
private val SO_O_DIA = setOf("pra", "pro", "para", "em", "ate", "vespera", "natal", "ano", "novo", "reveillon", "virada", "fim", "final", "depois", "do", "pode", "ser", "da", "marca", "marcar", "agenda", "melhor", "so", "e", "eh", "de", "cedo", "manha", "a", "tarde", "noite", "no", "na", "almoco", "ao", "meio", "dia", "feira", "que", "vem", "por", "favor", "proxima", "proximo")
/** "O pagamento fica pra amanhã": o "pra" é do pagamento. */
private val FICA = setOf("fica", "ficar", "ficou", "deixa", "deixo", "deixar", "vai", "ser", "sera", "so", "o", "a", "resto", "tudo")
/** "Igual de sexta", "a mesma de sábado". */
private val COMO_OUTRO = setOf("igual", "iguais", "mesma", "mesmo", "como")
private val PEDE = listOf("quer", "precis", "entreg", "busc", "receb", "cheg", "mand", "traz", "trag", "faz", "faca", "faco", "peg", "retir", "venh", "passo", "passar", "prepar", "separ", "almoc", "pront")

/** Quer a comida: entregar, buscar, "quero", "faz". "Chegou" e "mandou" já aconteceram. */
private fun ehPedir(p: String) = PEDE.any(p::startsWith) && !p.endsWith("ou") && !p.endsWith("aram")
internal fun ehEntregar(p: String) = p.startsWith("entreg") || p.startsWith("cheg") || p.startsWith("mand") || p.startsWith("traz") || p.startsWith("trag")
private fun ehPagar(p: String) = p.startsWith("pag") || p.startsWith("acert") || p.startsWith("deposit") || p.startsWith("transf")

internal fun trechosDe(escrito: String): List<List<String>> =
    FIM_DO_TRECHO.split(semHifen(nomeSimples(escrito))).map { t -> t.split(' ').filter(String::isNotEmpty) }.filter { it.isNotEmpty() }

private fun distancia(t: List<String>, i: Int, eh: (String) -> Boolean): Int? = t.indices.filter { it != i && eh(t[it]) }.minOfOrNull { kotlin.math.abs(it - i) }

private val COM_QUE_PAGA = setOf("no", "em", "com", "na", "pelo")
private val FORMA_DITA = setOf("pix", "dinheiro", "cartao", "credito", "debito", "maquininha", "especie")
/** "Já tá pago" e "pago no pix" dizem como, e não quando: o "amanhã" da mesma frase é da comida. */
internal fun dizQuandoPaga(t: List<String>, n: Int): Boolean =
    ehPagar(t[n]) && t.getOrNull(n - 1) !in JA_PAGOU && !(t.getOrNull(n + 1) in COM_QUE_PAGA && t.getOrNull(n + 2) in FORMA_DITA)

/** Perto do dia em [i], o que se diz é pagar, e não querer a comida: "entregar no portão e a firma paga amanhã". */
private fun ehDoPagamento(t: List<String>, i: Int, comHora: () -> Boolean): Boolean {
    // "A firma paga no pix amanhã": o dia encostado na forma é o do pagamento, se ali ninguém pede a comida nem marca hora.
    if (t.getOrNull(i - 1) in FORMA_DITA && t.none(::ehPedir) && t.indices.any { ehPagar(t[it]) && t.getOrNull(it - 1) !in JA_PAGOU } && !comHora()) return true
    val pagar = t.indices.filter { it != i && dizQuandoPaga(t, it) }.minOfOrNull { kotlin.math.abs(it - i) } ?: return false
    var j = i - 1
    while (j >= 0 && (t[j] == "depois" || t[j] == "de")) j--
    if (t.getOrNull(j) in PARA) {
        var k = j - 1
        while (k >= 0 && t[k] in FICA) k--
        if (k < 0 || !ehPagar(t[k])) return false
    }
    return pagar < (distancia(t, i, ::ehPedir) ?: Int.MAX_VALUE)
}

/** O dia da semana ou a data em [i] é para quando ele quer a comida? "A de sexta veio fria" e "igual sábado passado" lembram outro pedido. */
private fun querParaEsseDia(t: List<String>, i: Int, querComida: Boolean, comHora: () -> Boolean): Boolean {
    val antes = t.getOrNull(i - 1)
    if (ehDoPagamento(t, i, comHora) || antes == "hoje" || t.getOrNull(i - 2) == "hoje" || t.drop(i + 1).take(3).any { it.startsWith("passad") }) return false
    if (antes in COMO_OUTRO || (antes in setOf("de", "do", "no", "na") && t.getOrNull(i - 2) in COMO_OUTRO + setOf("a", "o", "as", "os").filter { antes == "de" })) return false
    val para = t.take(i).lastOrNull { it != "proxima" && it != "proximo" && it != "o" && it != "a" && it != "essa" && it != "esse" } in PARA
    return para || querComida || t.withIndex().all { (n, p) -> n == i || p in SO_O_DIA || p.toIntOrNull() != null }
}

/**
 * O recado pede a comida para outro dia? Anotar calado faria a cozinha preparar hoje, e por isso a dúvida recusa: "amanhã" só passa quando ali
 * se fala de quando vão pagar ("a firma paga amanhã"). Dia da semana, data, feriado e "semana que vem" contam
 * depois de "pra", com hora, sozinhos, ou junto de entregar, buscar, "quero".
 */
fun falaDeOutroDia(escrito: String, loja: LojaNoTurno? = null): Boolean = trechosDe(escrito).any { temOutroDia(it, loja) }

/** Pede a comida para outro dia, e não só conta de outro dia: "entregar amanhã" pede; "amanhã eu vou ao médico" e "recebi no sábado" contam. */
internal fun pedeParaOutroDia(escrito: String): Boolean = trechosDe(escrito).any { t ->
    temOutroDia(t) && (t.any { ehPedir(it) && !it.startsWith("receb") && !it.startsWith("pass") } || t.indices.any { t[it] in PARA && diaPertoDe(t, it) } || t.all { it in SO_O_DIA || it == "amanha" })
}

/** "É pra amanhã", "pra próxima sexta". Em "amanhã vou pro médico", o "pro" é do médico. */
private fun diaPertoDe(t: List<String>, para: Int): Boolean =
    (para + 1..minOf(para + 3, t.lastIndex)).any { t[it] == "amanha" || t[it] in setOf("semana", "mes", "feriado", "natal", "ano", "reveillon", "virada") || ehDiaMarcado(t, it) }

private fun temOutroDia(t: List<String>, loja: LojaNoTurno? = null): Boolean {
    val hora by lazy { temHora(t, loja) }
    val querComida by lazy { t.any(::ehPedir) || HORA_DITA.containsMatchIn(t.joinToString(" ")) }
    return t.indices.any { i ->
        when {
            t[i] == "amanha" -> !ehDoPagamento(t, i) { hora }
            t[i] == "feriado" || ehFesta(t, i) -> "hoje" !in t && querParaEsseDia(t, i, querComida) { hora }
            t[i] == "semana" || t[i] == "mes" -> (ehOQueVem(t, i) || ehFimDeSemana(t, i)) && querParaEsseDia(t, i, querComida) { hora }
            else -> ehDiaMarcado(t, i) && querParaEsseDia(t, i, querComida) { hora }
        }
    }
}

private val CUMPRIMENTO = setOf("boas", "bom", "feliz", "otimo")
/** "No Natal", "depois do ano novo", "pro réveillon", "pra virada do ano". "Feliz Natal", "vou passar o Natal sozinha" e "ceia de Natal" não são dia. */
private fun ehFesta(t: List<String>, i: Int): Boolean =
    (t[i] == "natal" || t[i] == "reveillon" || (t[i] == "ano" && t.getOrNull(i + 1) == "novo") || (t[i] == "virada" && t.getOrNull(i + 1) == "do" && t.getOrNull(i + 2) == "ano")) &&
        t.getOrNull(i - 1).let {
            it in PARA || it == "no" || it == "na" || it == "ate" ||
                (it in setOf("o", "a") && t.getOrNull(i - 2) in PARA) ||
                (it in setOf("do", "de", "da") && t.getOrNull(i - 2) in setOf("depois", "antes", "dia", "vespera"))
        } &&
        t.indices.none { t[it] in CUMPRIMENTO && !(t[it] == "bom" && t.getOrNull(it + 1) == "dia") }
private fun ehOQueVem(t: List<String>, i: Int) = (t.getOrNull(i + 1) == "que" && t.getOrNull(i + 2) == "vem") || t.getOrNull(i - 1).orEmpty().startsWith("proxim")
internal fun ehFimDeSemana(t: List<String>, i: Int) = t[i] == "semana" && t.getOrNull(i - 1) in setOf("de", "da") && t.getOrNull(i - 2) in setOf("fim", "final")

private val ANTES_DA_DATA = setOf("em", "para", "pra", "pro", "ate")
private val PARA_QUANTIDADE = setOf("para", "pra")
private val UTENSILIO_OU_PESSOA = setOf(
    "talher", "talheres", "garfo", "garfos", "colher", "colheres", "prato", "pratos",
    "copo", "copos", "guardanapo", "guardanapos", "hashi", "hashis", "pessoa", "pessoas",
)
private val ADJETIVO_UTENSILIO = setOf("descartavel", "descartaveis", "extra", "extras")
/** O que vem depois de uma data: a hora, a parte do dia, a gentileza. Outra palavra faz de "1/2" ou "2/3" uma quantidade. */
private val DEPOIS_DA_DATA = setOf("as", "ate", "cedo", "meio", "depois", "antes", "por", "pf", "pfv", "pfvr", "ok", "ta", "viu", "obrigado", "obrigada")
private val PARTE_DO_DIA = setOf("manha", "tarde", "noite", "almoco", "jantar", "janta")

/** "28/12", "28/12/26", "01/01", "em 4/1". "1/2 frango", "talher para 2/3", "em 1/2 hora" e "apto 01/02" não são data. */
private fun ehData(t: List<String>, i: Int): Boolean {
    val partes = t[i].split('/')
    val n = partes.map { it.toIntOrNull() ?: return false }
    if (n.size !in 2..3 || n[0] !in 1..31 || n[1] !in 1..12) return false
    val antes = t.getOrNull(i - 1)
    if (antes in LUGAR_COM_BARRA) return false
    val depois = t.getOrNull(i + 1)
    val temParteDoDia = depois == "as" || (depois in setOf("de", "a", "no", "na") && t.getOrNull(i + 2) in PARTE_DO_DIA)
    val antesDoPara = t.getOrNull(i - 2).let { if (it in ADJETIVO_UTENSILIO) t.getOrNull(i - 3) else it }
    if (n.size == 2 && n[0] < n[1] && n[1] - n[0] <= 2 && n[0] <= 6 && partes.none { it.length == 2 && it[0] == '0' } && antes in PARA_QUANTIDADE && antesDoPara in UTENSILIO_OU_PESSOA && !temParteDoDia) return false
    if (n.size == 3 || n[0] > 4 || n[1] > 4) return true
    if (partes[0].length == 2 && partes[0][0] == '0' && partes[1].length == 2 && partes[1][0] == '0') return true
    // "Dia 4/1 no almoço" é data com qualquer palavra depois. Em "bom dia 1/2 calabresa" e "ao meio-dia 1/2 calabresa" o dia é outro.
    if (antes == "dia" && t.getOrNull(i - 2) !in setOf("bom", "meio")) return true
    return antes in ANTES_DA_DATA && (depois == null || depois in DEPOIS_DA_DATA || (depois in setOf("de", "a", "no", "na") && t.getOrNull(i + 2) in PARTE_DO_DIA))
}

/** Datas reconhecidas por [ehData] no texto: mesma regra usada aqui e em `Duvidas.kt`. */
internal fun datasNoTexto(escrito: String): List<List<Int>> =
    trechosDe(escrito).flatMap { t -> t.indices.filter { '/' in t[it] && ehData(t, it) }.map { t[it].split('/').map(String::toInt) } }

internal fun temData(escrito: String): Boolean = datasNoTexto(escrito).isNotEmpty()

private val LUGAR_COM_BARRA = setOf("apto", "ap", "apartamento", "sala", "bloco", "casa", "lote", "quadra", "torre", "unidade", "conjunto", "galpao")

/** "Sexta", "na segunda", "dia 28", "28/12". Logo depois de "entregar" ou "pago", "segunda" é o dia, siga o que seguir. */
internal fun ehDiaMarcado(t: List<String>, i: Int): Boolean {
    val depois = t.getOrNull(i + 1)
    val lado = depois == "a" && t.getOrNull(i + 2).let { it == "esquerda" || it == "direita" }
    return t[i] in DIAS_SO_DIAS || (t[i] in DIAS_QUE_CONTAM && !lado && t.getOrNull(i - 1) !in ARTIGO && (depois == null || depois in DEPOIS_DO_DIA || depois[0].isDigit() || t.getOrNull(i - 1).orEmpty().let { ehEntregar(it) || ehPagar(it) })) ||
        (t[i] == "dia" && t.getOrNull(i - 1) != "meio" && (depois == "primeiro" || depois?.trimEnd('o', 'º')?.toIntOrNull() in 1..31)) || ('/' in t[i] && ehData(t, i))
}

/**
 * O recado marca hora? O robô anota e avisa que não marca: na dúvida ("o portão fecha 12h") sobra só um aviso. "Mais tarde" conta com "pra" ou
 * perto de querer a comida: "vou comer mais tarde" não é hora de entrega.
 */
fun falaDeHora(escrito: String, loja: LojaNoTurno? = null): Boolean = trechosDe(escrito).any { temHora(it, loja) }

private fun temHora(t: List<String>, loja: LojaNoTurno? = null): Boolean {
    val frase = t.joinToString(" ")
    return HORA_DITA.containsMatchIn(frase) || praCeia(frase, loja) || t.indices.any { i ->
        val depois = t.getOrNull(i + 1)
        when (t[i]) {
            "mais" -> depois == "tarde" && (t.getOrNull(i - 1) in PARA || t.any(::ehPedir)) && !ehDoPagamento(t, i) { false }
            // "Chegar até 12", "às 12". "As 2 marmitas" e "todas as 12" contam marmita.
            "ate", "as", "pras" -> depois?.toIntOrNull() in (if (t.any(::ehEntregar)) 1 else 6)..23 && t.getOrNull(i - 1) != "todas" && t.getOrNull(i + 2) in setOf(null, "no", "na", "por", "em", "ok")
            else -> false
        }
    }
}

/** "Entregar no setor de encomendas" é lugar, e não encomenda para outro dia. */
fun falaDeEncomenda(escrito: String): Boolean = trechosDe(escrito).any { t -> t.any { it.startsWith("encomend") } }
