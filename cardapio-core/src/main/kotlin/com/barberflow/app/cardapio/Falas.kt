package com.barberflow.app.cardapio

import java.time.Instant
import java.time.ZoneId

/**
 * [temDescricao]: o que vem depois da primeira linha é a descrição do item, que pode sair se a mensagem não couber. [navega]: "Ver mais", "Voltar",
 * "Ver carrinho", que ficam com o "0 Menu principal", separados das escolhas.
 */
data class OpcaoDaFala(val texto: String, val grupo: String? = null, val temDescricao: Boolean = false, val nome: String? = null, val emoji: String? = null, val navega: Boolean = false)

/** Uma mensagem do robô, na ordem em que aparece e ainda sem enfeite: quem o põe é o [Estilo], em [texto]. [rodape]: a linha "0 Menu principal". O `0` vale até onde ela não aparece. */
data class Fala(
    val avisos: List<String> = emptyList(),
    val titulo: String? = null,
    val corpo: List<String> = emptyList(),
    val opcoes: List<OpcaoDaFala> = emptyList(),
    val extra: List<String> = emptyList(),
    val rodape: Boolean = true,
    /** "Prazer, Ana Paula!", colada na pergunta que vem embaixo. */
    val saudacao: String? = null,
    /** O item sendo montado: a primeira linha é o nome, e cada outra, o que ele já escolheu. */
    val montando: List<String> = emptyList(),
    /** Uma linha logo abaixo do título, e a primeira a sair se a mensagem não couber. */
    val lembrete: String? = null,
    /** Em cima do título. Não é aviso: vem toda vez que a tela volta, não segura o "1" de quem confirma e não sai por falta de espaço. */
    val topo: String? = null,
    /** O do título, ou o do item em "Montando", quando ele aparece. */
    val emoji: String? = null,
)

/** O texto que vai para o WhatsApp, igual às telas aprovadas (`docs/design/2026-12-restaurante`). */
fun texto(fala: Fala): String {
    val completo = montarTexto(fala, fala.avisos)
    if (completo.length <= MAX_MENSAGEM) return completo
    // O lembrete é o primeiro a sair: nem aviso nem descrição se perde por causa dele.
    if (fala.lembrete != null) return texto(fala.copy(lembrete = null))
    // Aviso vale mais que descrição: a descrição dos itens sai primeiro, e só então os avisos são cortados.
    val enxuta = fala.copy(opcoes = fala.opcoes.map { if (it.temDescricao) it.copy(texto = it.texto.substringBefore('\n')) else it })
    val semDescricao = montarTexto(enxuta, enxuta.avisos)
    if (semDescricao.length <= MAX_MENSAGEM) return semDescricao
    // Quando há muitos avisos, corta só o fim deles para nunca perder o total nem as opções no rodapé.
    for (k in enxuta.avisos.size - 1 downTo 0) {
        val tentativa = montarTexto(enxuta, enxuta.avisos.take(k) + maisAvisos(enxuta.avisos.size - k))
        if (tentativa.length <= MAX_MENSAGEM) return tentativa
    }
    return encurtado(enxuta)
}

/** As linhas de cada opção como saem na mensagem, com o nome já encurtado se foi preciso: o número dela e, embaixo, a descrição. */
internal fun linhasEscritas(fala: Fala): Map<Int, List<String>> {
    val linhas = texto(fala).lines(); val opcoes = LinkedHashMap<Int, List<String>>()
    linhas.forEachIndexed { i, l -> LINHA_DE_OPCAO.find(l)?.let { n -> opcoes[n.groupValues[1].toInt()] = listOf(l) + linhas.drop(i + 1).takeWhile { it.startsWith("_") } } }
    return opcoes
}
private val LINHA_DE_OPCAO = Regex("^\\*(\\d{1,3})\\)?\\*  ")

/** Nome comprido demais em lista sem página: encurta os nomes, nunca o preço, e nunca some opção, "Voltar" nem "0 Menu principal". */
private fun encurtado(fala: Fala): String {
    fun com(muda: (String) -> String) = montarTexto(fala.copy(opcoes = fala.opcoes.map { it.copy(texto = muda(it.texto)) }), emptyList())
    val semDescricao = com { it.substringBefore('\n') }
    if (semDescricao.length <= MAX_MENSAGEM) return semDescricao
    return (50 downTo 20 step 5).asSequence().map { max -> com { nomeEncurtado(it.substringBefore('\n'), max) } }.let { tentativas ->
        tentativas.firstOrNull { it.length <= MAX_MENSAGEM } ?: tentativas.last()
    }
}

/** "Nome bem comprido, R$ 50,00 ✓" com o nome em até [max] letras: o que vem do preço para a frente fica inteiro. */
private fun nomeEncurtado(texto: String, max: Int): String {
    val fim = listOf(", R$", ", + R$", SO_SOZINHO, " ✓").map { texto.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: texto.length
    return cortado(texto.take(fim), max) + texto.drop(fim)
}

/** "Avisos", e não "mudanças": o que sobra pode ser a taxa que mudou ou um "Não entendi". */
private fun maisAvisos(quantas: Int): String = if (quantas == 1) "E mais 1 aviso." else "E mais $quantas avisos."

/** Uma página tem 10 opções, mais a navegação: acima disto é lista sem página (sabores, vários de uma vez). */
private const val LISTA_COMPRIDA = 14

/** Um bloco por assunto, com uma linha vazia entre eles: aviso, título, corpo, escolhas, ajuda e, por último, voltar e menu. */
private fun montarTexto(fala: Fala, avisos: List<String>): String {
    // Lista comprida abre no fim, com letra grande: aviso lá em cima ninguém vê, e parece que o robô só repetiu a lista.
    val avisoEmbaixo = avisos.isNotEmpty() && fala.opcoes.size > LISTA_COMPRIDA
    // "1 300 ml" e "1 1 bola" se leem como um número só: ali a lista vira "1) 300 ml".
    val marca = if (fala.opcoes.any { it.texto.firstOrNull()?.isDigit() == true }) ")" else ""
    val navega = fala.opcoes.takeLastWhile { it.navega }.size
    fun opcoes(quais: IntRange) = buildList {
        var grupo: String? = null
        for (i in quais) {
            val opcao = fala.opcoes[i]
            val g = opcao.grupo?.let(Estilo::detalhe)
            if (g != grupo) {
                if (isNotEmpty()) add("")
                if (g != null) add(g)
            }
            grupo = g
            add(Estilo.opcao(i + 1, opcao.texto, opcao.emoji, marca))
        }
    }
    val fim = opcoes(fala.opcoes.size - navega until fala.opcoes.size) + if (fala.rodape) listOf(Estilo.menuPrincipal(marca)) else emptyList()
    val montando = fala.montando.firstOrNull()?.let { listOf(Estilo.titulo(it, fala.emoji)) + fala.montando.drop(1) }.orEmpty()
    // Um emoji só: com "Montando" em cima, ele fica lá.
    val titulo = fala.titulo?.let { Estilo.titulo(it, fala.emoji.takeIf { montando.isEmpty() }) }
    return listOf(
        listOfNotNull(fala.saudacao), if (avisoEmbaixo) emptyList() else avisos, listOfNotNull(fala.topo), montando, listOfNotNull(titulo), listOfNotNull(fala.lembrete),
        fala.corpo, opcoes(0 until fala.opcoes.size - navega), if (avisoEmbaixo) avisos else emptyList(), fala.extra, fim,
    ).map { bloco -> bloco.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() } }.filter { it.isNotEmpty() }.joinToString("\n\n") { it.joinToString("\n") }
}

/** Frases que vêm no topo da mensagem. Nenhuma culpa o cliente. */
internal object Avisos {
    const val CHEIO = "Seu pedido chegou ao limite por aqui. Para pedir mais, fale com a casa."
    const val NADA_NOVO = "Agora não dá para incluir mais nada, mas seu pedido está guardado."
    const val SO_AS_VEZES = "Mande só o número de vezes."

    /** Nome vazio = a casa apagou do cardápio, e não há mais como dizer qual era. */
    fun acabou(nomes: List<String>): String {
        val ditos = nomes.map(::limpo).filter { it.isNotEmpty() }
        return if (nomes.isEmpty()) "" else if (ditos.isEmpty()) "O que você escolheu não está mais à venda." else "Acabou agora: ${emListaCurta(ditos)}."
    }
    fun mudouNaLista(agora: List<String>): String = "A casa mudou agora: ${agora.joinToString("; ")}. Veja a lista e escolha de novo."
    const val MUDOU_A_CONTA = "A casa mudou agora a conta de mais de um sabor. Veja a lista e escolha de novo."
    fun mudouOQueTira(nome: String): String = "${limpo(nome)}: a casa mudou o que dá para tirar. Confira se ficou como você quer."
    fun encerrou(cardapio: String): String = "${limpo(cardapio)}: pedidos encerrados por agora."
    fun menor(nome: String): String = "${limpo(nome)} não pode entrar no pedido: é só para maiores de 18."
    /** Nos ingredientes "já está na lista" soaria como "vai com cebola" a quem pediu sem. */
    fun jaTirei(nomes: List<String>): String = "Já tirei: ${emListaCurta(nomes.map(::limpo))}."
    fun jaEscolhido(nomes: List<String>): String = "Já está na lista: ${emListaCurta(nomes.map(::limpo))}."
    fun tirei(nome: String): String = "Tirei do pedido: ${limpo(nome)}."

    fun contem(itens: List<Item>): String? {
        val nomes = itens.flatMap { it.contem }.distinct().sorted().map { NOMES_CONTEM.getValue(it) }
        return if (nomes.isEmpty()) null else "Contém ${emLista(nomes)}. Tem alergia? Fale com a casa antes de pedir."
    }

    private val NOMES_CONTEM = mapOf(
        Contem.GLUTEN to "glúten", Contem.LEITE to "leite", Contem.OVO to "ovo", Contem.AMENDOIM to "amendoim", Contem.CASTANHAS to "castanhas",
        Contem.SOJA to "soja", Contem.PEIXE to "peixe", Contem.CRUSTACEOS to "crustáceos",
    )

    fun quantidadesJuntas(quantas: Int): String = "Mande os $quantas números na mesma mensagem, com espaço."
    /** "Requeijão?": o nome com interrogação só pergunta. */
    fun qualNumero(nome: String, numero: Int) = "$nome é o número $numero. Para escolher, mande o número."
    /** O bloco inteiro de [maisDeUma]: em outra tela, os números são de outra pergunta e o "nada foi marcado" pode já ser falso. */
    private val MAIS_DE_UMA = Regex("Tem mais de uma opção com \"[\\s\\S]*?Nada foi marcado agora\\. Escolha pelo número\\.\\n?")
    private val QUAL_NUMERO = Regex("^(.+) é o número \\d+\\. Para escolher, mande o número\\.$")

    /**
     * O aviso que ficou para ir com a resposta seguinte, quando ela já traz outra tela: ali o número é de outro prato, e ele pediria errado.
     * Na lista de pratos ([deLista]), fica só que a casa tem.
     */
    fun semNumeroDeOutraTela(aviso: String, deLista: Boolean): String = MAIS_DE_UMA.replace(aviso, "").lines()
        .filter { it != TelasDoFechamento.paraConfirmar(1) }
        .mapNotNull { l -> QUAL_NUMERO.matchEntire(l)?.let { m -> "Temos *${m.groupValues[1]}*.".takeIf { deLista } } ?: soOQueNaoAnotou(l).takeIf { !QUAL_NUMERO.matches(it) } }
        .joinToString("\n").trim()

    /** O número vai no fim da linha: no começo, pareceria uma segunda lista em cima da lista. */
    fun maisDeUma(duvidas: List<Pair<String, List<String>>>, certas: List<String>): String =
        (duvidas.flatMap { (dito, linhas) -> listOf("Tem mais de uma opção com \"$dito\":") + linhas } +
            (if (certas.isEmpty()) emptyList() else listOf("Você também disse:") + certas) + "Nada foi marcado agora. Escolha pelo número.").joinToString("\n")

    fun motivo(motivo: MotivoRuim, limite: Limite, detalhe: String): String = when (motivo) {
        MotivoRuim.NAO_ENTENDI -> "Não entendi. Responda só com o número."
        MotivoRuim.FORA_DA_LISTA -> "Não achei esse número na lista."
        MotivoRuim.PASSOU -> if (limite.max == 1) "Aqui é um número só." else "Aqui dá para escolher até ${limite.max}."
        MotivoRuim.FALTOU -> "Aqui é preciso escolher pelo menos ${limite.min}."
        MotivoRuim.NENHUM_COM_OUTROS -> "Essa opção vai sozinha."
        MotivoRuim.ZERO_COM_OUTROS -> "O 0 é do menu principal e vai sozinho."
        MotivoRuim.QUANTIDADES_DIFERENTES -> "Mande uma quantidade para cada item, na mesma ordem."
        MotivoRuim.QUANTIDADE_INVALIDA -> "A quantidade vai de 1 a $QUANTIDADE_MAXIMA."
        MotivoRuim.NAO_MISTURA -> "${limpo(detalhe)} só vai sozinho."
    }

    fun mudanca(m: Mudanca): String = when (m) {
        is Mudanca.Preco -> "${limpo(m.nome)} mudou de ${reais(m.antesCents)} para ${reais(m.agoraCents)}."
        is Mudanca.Saiu -> "${limpo(m.nome)} saiu do pedido: não está mais à venda agora."
        is Mudanca.SoMaior -> menor(m.nome)
        is Mudanca.Refeita -> "${limpo(m.nome)}: a casa mudou as opções deste item."
        is Mudanca.Acabou -> if (m.opcoes.all { it.isBlank() }) "${limpo(m.nome)}: uma opção não está mais à venda." else "${limpo(m.nome)}: acabou ${emListaCurta(m.opcoes.map(::limpo).filter { it.isNotEmpty() })}."
        is Mudanca.NaoDaParaTirar -> "${limpo(m.nome)}: não dá mais para tirar ${limpo(m.ingrediente)}."
    }
}

fun texto(mudanca: Mudanca): String = Avisos.mudanca(mudanca)

// ---- A linha do pedido

/** "3x Esfirra de carne, R$ 21,00"; com uma unidade, sem o "1x". */
fun tituloDaLinha(l: LinhaDoCarrinho): String = titulo(l, limpo(l.retrato.nomeEscrito))

private fun titulo(l: LinhaDoCarrinho, nome: String): String = (if (l.quantidade > 1) "${l.quantidade}x " else "") + "$nome, ${reais(l.totalCents)}"

/** O título em até [max] letras. Com a categoria no nome, o corte não leva nem ela nem o preço. */
private fun tituloCortado(l: LinhaDoCarrinho, max: Int): String =
    if (l.retrato.categoria == null) cortado(tituloDaLinha(l), max) else titulo(l, nomeCortado(l.retrato, max - titulo(l, "").length))

/** O nome em até [max] letras. O corte sai do nome: é a categoria que separa uma "Carne" da outra. */
private fun nomeCortado(r: Retrato, max: Int): String {
    val inteiro = limpo(r.nomeEscrito)
    if (inteiro.length <= max || r.categoria == null) return cortado(inteiro, max)
    // Pedido enorme deixa poucas letras para cada linha: os dois encolhem juntos.
    if (max < 12) return cortado(inteiro, max)
    val categoria = " (${cortado(limpo(r.categoria), minOf(40, (max - 3) * 2 / 3))})"
    return cortado(limpo(r.nome), max - categoria.length) + categoria
}

/** "Metade calabresa SEM cebola, metade frango." · "Com ovo e queijo a mais. SEM tomate." · `null` = nada a dizer. */
fun detalheDaLinha(l: LinhaDoCarrinho): String? = partes(l).let { frases -> if (frases.isEmpty()) null else frases.joinToString(" ") { "${maiuscula(it)}." } }

/** Um pedaço da linha para quem prepara. [troca]: o que NÃO vai, sempre em destaque. */
data class ParteDoPreparo(val texto: String, val troca: Boolean = false)

/** A linha do pedido para a cozinha, um pedaço por linha: "1/2 Calabresa" · "SEM cebola" · "Arroz, feijão". Sem preço. */
fun preparoDaLinha(l: LinhaDoCarrinho): List<ParteDoPreparo> {
    val sem = l.sem.groupBy { it.chave.substringBefore('/') }
    fun semDe(dono: String, de: String? = null) = sem[dono].orEmpty().map { ParteDoPreparo("SEM ${minuscula(limpo(it.nome))}" + (de?.let { d -> " em ${minuscula(limpo(d))}" } ?: ""), troca = true) }
    val dividida = l.retrato.detalhes.any { it.jeito == Jeito.METADES && it.opcoes.size > 1 }
    return l.retrato.detalhes.filter { it.jeito != Jeito.TAMANHO && it.opcoes.isNotEmpty() }.flatMap { d ->
        val nomes = d.opcoes.map { limpo(it.nome) }
        if (d.jeito == Jeito.METADES && d.opcoes.size > 1) {
            d.opcoes.flatMap { o -> listOf(ParteDoPreparo("1/${d.opcoes.size} ${maiuscula(limpo(o.nome))}")) + semDe(o.id) }
        } else {
            val lista = nomes.mapIndexed { i, n -> if (i == 0) n else minuscula(n) }.joinToString(", ")
            val texto = when {
                levaONome(d) -> "${maiuscula(nomeDaPergunta(d))}: ${nomes.joinToString(", ") { minuscula(it) }}"
                d.jeito == Jeito.A_MAIS -> "A mais: ${nomes.joinToString(", ") { minuscula(it) }}"
                else -> maiuscula(lista)
            }
            listOf(ParteDoPreparo(texto)) + d.opcoes.flatMap { o -> semDe(o.id, o.nome.takeIf { d.opcoes.size > 1 }) }
        }
    // Na pizza dividida, o que sai da pizza inteira não pode parecer troca da última metade.
    } + semDe("item").map { if (dividida) it.copy(texto = "${it.texto} em tudo") else it }
}

/**
 * Cada "SEM ..." da linha, sozinho e dizendo de onde sai: "1/2 Calabresa SEM cebola" · "SEM cebola em X-burger" · "SEM azeitona em tudo".
 * Quem decide é o dono do ingrediente, nunca o texto: uma opção pode se chamar "1/2 porção de fritas". Resposta que não se explica leva a pergunta
 * ("em vinagrete: sim"), e a mesma opção em duas perguntas também ("em X-burger (lanche 2)").
 */
fun trocasDaLinha(l: LinhaDoCarrinho): List<String> {
    val detalhes = l.retrato.detalhes.filter { it.jeito != Jeito.TAMANHO }
    val dividida = detalhes.any { it.jeito == Jeito.METADES && it.opcoes.size > 1 }
    val escolhidas = detalhes.flatMap { d -> d.opcoes.map { d to it } }
    val rotulos = rotulosDe(escolhidas)
    return l.sem.flatMap { r ->
        val dono = r.chave.substringBefore('/')
        val sem = "SEM ${minuscula(limpo(r.nome))}"
        val onde = escolhidas.indices.filter { escolhidas[it].second.id == dono }
        when {
            onde.isEmpty() -> listOf(if (dividida) "$sem em tudo" else sem)
            else -> onde.map { i ->
                val (d, o) = escolhidas[i]
                if (d.jeito == Jeito.METADES && d.opcoes.size > 1) "1/${d.opcoes.size} ${maiuscula(limpo(o.nome))} $sem" else if (escolhidas.size > 1) "$sem em ${rotulos[i]}" else sem
            }
        }
    }.distinct()
}

/** Um nome para cada escolha da linha, sem dois iguais: o da opção, com a pergunta quando ele não basta e a ordem quando nem ela separa. */
private fun rotulosDe(escolhidas: List<Pair<DetalheDaEtapa, OpcaoEscolhida>>): List<String> {
    fun igualA(todos: List<String>, i: Int) = todos.indices.filter { nomeSimples(todos[it]) == nomeSimples(todos[i]) }
    val nomes = escolhidas.map { minuscula(limpo(it.second.nome)) }
    val comPergunta = escolhidas.mapIndexed { i, (d, _) ->
        val pergunta = minuscula(nomeDaPergunta(d))
        if (NAO_SE_EXPLICA.matches(nomeSimples(nomes[i]))) "$pergunta: ${nomes[i]}" else if (igualA(nomes, i).size > 1) "${nomes[i]} ($pergunta)" else nomes[i]
    }
    return comPergunta.mapIndexed { i, n -> igualA(comPergunta, i).let { if (it.size > 1) "$n (${it.indexOf(i) + 1}º)" else n } }
}

/** "Borda de requeijão" na pergunta "borda" já diz tudo: "Borda: borda de requeijão" repete. */
private fun jaDizAEtapa(d: DetalheDaEtapa) = d.opcoes.isNotEmpty() && d.opcoes.all { minuscula(limpo(it.nome)).startsWith(minuscula(nomeDaPergunta(d))) }

/** "Quer talher?" antes da resposta é "Quer talher". */
private fun nomeDaPergunta(d: DetalheDaEtapa) = limpo(d.etapa).trimEnd { it == '?' || it == ':' || it.isWhitespace() }

/** Respostas que sozinhas não dizem nada a quem prepara. Vale a resposta inteira: "Sem gelo" se explica. O nome chega aqui sem acento. */
private val NAO_SE_EXPLICA = Regex("sim|nao|com|sem|quero|nao quero|nenhuma?|normal|pouco|medio|muito|ambos|os dois|\\d+([.,]\\d+)?")

/** "Borda: catupiry" e "Quer talher: sim": a que cobra e só aceita uma sempre leva o nome; as outras, quando alguma resposta não se explica. */
private fun levaONome(d: DetalheDaEtapa) = !jaDizAEtapa(d) && (d.jeito == Jeito.COM_NOME || d.opcoes.any { NAO_SE_EXPLICA.matches(nomeSimples(limpo(it.nome))) })

private fun partes(l: LinhaDoCarrinho, semPrimeiro: Boolean = false): List<String> {
    val sem = l.sem.groupBy { it.chave.substringBefore('/') }
    fun semDe(dono: String) = sem[dono].orEmpty().map { "SEM ${minuscula(limpo(it.nome))}" }
    fun opcao(o: OpcaoEscolhida) = (listOf(minuscula(limpo(o.nome))) + if (semPrimeiro) emptyList() else semDe(o.id)).joinToString(" ")
    val escolhas = l.retrato.detalhes.filter { it.jeito != Jeito.TAMANHO }.map { d ->
        val nomes = d.opcoes.map(::opcao)
        val lista = if (d.jeito == Jeito.LISTA) nomes.joinToString(", ") else emLista(nomes)
        when {
            d.jeito == Jeito.METADES && nomes.size > 1 -> nomes.joinToString(", ") { if (nomes.size == 2) "metade $it" else "1/${nomes.size} $it" }
            levaONome(d) -> "${nomeDaPergunta(d)}: $lista"
            d.jeito == Jeito.A_MAIS -> "com $lista a mais"
            else -> lista
        }
    }
    if (!semPrimeiro) return escolhas + listOf(semDe("item").joinToString(", ")).filter { it.isNotEmpty() }
    // Ao cortar o texto, o que NÃO vai precisa vir antes das escolhas para nunca sumir no corte.
    val todosSem = l.sem.map { r ->
        "SEM ${minuscula(limpo(r.nome))}" + r.de?.takeIf { l.retrato.retiraveis.count { t -> t.nome == r.nome } > 1 }?.let { " ${em(limpo(it))}" }.orEmpty()
    }
    return listOf(todosSem.joinToString(", ")).filter { it.isNotEmpty() } + escolhas
}

private const val TETO_LINHAS = 3_000
private const val MIN_DETALHE = 10

/** O que fica livre no resumo cheio, para a saudação e um aviso. */
private const val FOLGA_DO_RESUMO = 200

/** Quantas letras as linhas do pedido podem ter para o [resto] do resumo sair inteiro. O lembrete não conta: ele já é o primeiro a sair. */
internal fun tetoDasLinhas(resto: Fala): Int =
    minOf(TETO_LINHAS, MAX_MENSAGEM - FOLGA_DO_RESUMO - montarTexto(resto.copy(lembrete = null), emptyList()).length).coerceAtLeast(MAX_LINHAS * MIN_DETALHE)

/** Procura por busca binária o maior tamanho de detalhe que cabe em [teto], sem degrau brusco; `null` = nem o mínimo cabe. */
private fun maiorDetalheQueCabe(max: Int, teto: Int = TETO_LINHAS, montar: (Int) -> List<LinhaDita>): List<LinhaDita>? {
    if (max <= 0) return null
    val min = minOf(MIN_DETALHE, max)
    fun cabe(n: Int) = montar(n).sumOf { it.ocupa } <= teto
    if (!cabe(min)) return null
    if (cabe(max)) return montar(max)
    var lo = min
    var hi = max
    while (lo < hi) {
        val meio = (lo + hi + 1) / 2
        if (cabe(meio)) lo = meio else hi = meio - 1
    }
    return montar(lo)
}

/** O que o cliente pediu e o detalhe, ainda sem enfeite: "2x Marmita M" e "frango grelhado, arroz". */
internal data class LinhaDita(val nome: String, val detalhe: String = "") {
    val simples: String get() = if (detalhe.isEmpty()) nome else "$nome: $detalhe"
    /** Com os sinais do negrito e do itálico, e a quebra da linha. */
    val ocupa: Int get() = simples.length + if (detalhe.isEmpty()) 3 else 4
}

/** Até este tanto de linhas com detalhe, cada uma ganha a linha de baixo, em itálico. Com mais, a tela cresceria demais, e o WhatsApp esconde o fim. */
internal const val DETALHE_EMBAIXO = 2

/** O nome em negrito, e o detalhe em itálico embaixo. No pedido grande ele continua do lado. */
internal fun escritas(linhas: List<LinhaDita>, embaixo: Boolean = linhas.count { it.detalhe.isNotEmpty() } <= DETALHE_EMBAIXO): List<String> = linhas.flatMap { l ->
    val nome = "*${l.nome}*"
    if (l.detalhe.isEmpty()) listOf(nome) else if (embaixo) listOfNotNull(nome, Estilo.detalhe(maiuscula(l.detalhe))) else listOf("$nome: ${l.detalhe}")
}

private fun linhaInteira(l: LinhaDoCarrinho): LinhaDita {
    val p = partes(l).joinToString(", ")
    return if (p.isEmpty()) LinhaDita(nomeNoResumo(l)) else LinhaDita("${l.quantidade}x ${limpo(l.retrato.nomeEscrito)}", p)
}

private const val LINHAS_DO_REPETIDO = 6
private const val LINHA_DO_REPETIDO = 120

/** A comida em "Igual à última vez?": curta para caber na tela do celular, porque o resumo vem logo depois. Ao cortar, o "SEM ..." vem primeiro. */
internal fun linhasDoRepetido(linhas: List<LinhaDoCarrinho>): List<String> {
    val cabem = if (linhas.size > LINHAS_DO_REPETIDO) LINHAS_DO_REPETIDO - 1 else linhas.size
    val ditas = linhas.take(cabem).map { l ->
        linhaInteira(l).takeIf { it.simples.length <= LINHA_DO_REPETIDO }
            ?: nomeNoResumo(l, 70).let { nome -> LinhaDita(nome, cortado(partes(l, semPrimeiro = true).joinToString(", "), LINHA_DO_REPETIDO - nome.length - 2)) }
    }.let { escritas(it, embaixo = false) }
    return if (cabem == linhas.size) ditas else ditas + "e mais ${linhas.size - cabem} itens, que aparecem no resumo."
}

/**
 * As linhas do resumo: "1x Marmita M: frango grelhado, arroz, feijão". Pedido enorme perde detalhe, nunca linha: a mensagem inteira
 * precisa caber no WhatsApp, e quando precisa cortar o "SEM ..." vem primeiro para não sumir.
 */
internal fun linhasDoResumo(linhas: List<LinhaDoCarrinho>, teto: Int = TETO_LINHAS): List<LinhaDita> {
    // Só os nomes já têm de caber: trinta nomes de 90 letras passam do que sobra ao lado de observação e endereço compridos.
    val maxNome = minOf(90, teto / linhas.size.coerceAtLeast(1) - 3)
    val inteiras = linhas.map(::linhaInteira)
    if (inteiras.sumOf { it.ocupa } <= teto) return inteiras
    val preparadas = linhas.map { l -> nomeNoResumo(l, maxNome) to partes(l, semPrimeiro = true).joinToString(", ") }
    val max = preparadas.maxOfOrNull { it.second.length } ?: 0
    return maiorDetalheQueCabe(max, teto) { detalhe ->
        preparadas.map { (nome, p) -> LinhaDita(nome, if (p.isEmpty()) "" else cortado(p, detalhe)) }
    } ?: preparadas.map { LinhaDita(it.first) }
}

private fun nomeNoResumo(l: LinhaDoCarrinho, max: Int = 90): String = "${l.quantidade}x ".let { it + nomeCortado(l.retrato, max - it.length) }

/** Carrinho grande sem destaque: mantém um detalhe curto (com o "SEM ..." primeiro) enquanto couber; só tira o detalhe se não couber. */
internal fun linhasDoCarrinho(linhas: List<LinhaDoCarrinho>): List<LinhaDita> {
    val preparadas = linhas.map { l -> tituloCortado(l, 110) to partes(l, semPrimeiro = true).joinToString(", ") }
    val max = minOf(160, preparadas.maxOfOrNull { it.second.length } ?: 0)
    return maiorDetalheQueCabe(max) { detalhe ->
        preparadas.map { (titulo, p) -> LinhaDita(titulo, if (p.isEmpty()) "" else cortado(p, detalhe)) }
    } ?: preparadas.map { LinhaDita(it.first) }
}

/** No carrinho: "*1x Marmita M* · R$ 22,00", e o [detalhe] em itálico embaixo. */
internal fun noCarrinho(l: LinhaDoCarrinho, detalhe: String?): List<String> =
    listOfNotNull("*${l.quantidade}x ${limpo(l.retrato.nomeEscrito)}* · ${reais(l.totalCents)}", detalhe?.let(Estilo::detalhe))

/** Para as telas que mostram muitas linhas: a mensagem inteira precisa caber no WhatsApp. Ao cortar, o "SEM ..." vem primeiro. */
internal fun detalheCurto(l: LinhaDoCarrinho): String? = detalheDaLinha(l)?.let { inteiro ->
    if (inteiro.length <= 160) inteiro else cortado(partes(l, semPrimeiro = true).joinToString(" ") { "${maiuscula(it)}." }, 160)
}

internal fun cortado(texto: String, max: Int): String = if (texto.length <= max) texto else texto.take((max - 1).coerceAtLeast(0)).trimEnd() + "…"

/** O maior texto que o robô manda de uma vez. O envio corta em 4.000 (`MAX_OUTBOUND_BODY_LENGTH`): acima disso, sumia o fim da lista. */
const val MAX_MENSAGEM: Int = 4_000

// ---- Perguntas

/** "Marmita M: escolha até 3 acompanhamentos" · "X-Bacon: quer adicionais? Até 3" · "Pizza grande: escolha 1 ou 2 sabores". */
internal fun pergunta(item: String, etapa: EtapaAVenda, limite: Limite): String {
    val nome = limpo(etapa.etapa.nome)
    return when {
        etapa.etapa.tipo == TipoEtapa.TAMANHO -> "$item: qual ${minuscula(nome)}?"
        limite.min == 0 && etapa.paga -> "$item: quer ${noNumero(nome, limite.max)}?" + (if (limite.max > 1) " Até ${limite.max}" else "")
        limite.min == 0 && limite.max == 1 -> "$item: escolha 1 ${noNumero(nome, 1)}, se quiser"
        else -> "$item: escolha ${quantos(nome, limite, exato = true)}"
    }
}

/** "1 mistura" · "até 2 misturas". Com [exato], diz também o mínimo: "1 ou 2 sabores", "de 2 a 4 doces". */
internal fun quantos(nome: String, limite: Limite, exato: Boolean = false): String {
    val quanto = when {
        limite.min == limite.max || limite.max == 1 -> "${limite.max}"
        limite.min == 0 || !exato -> "até ${limite.max}"
        limite.max == limite.min + 1 -> "${limite.min} ou ${limite.max}"
        else -> "de ${limite.min} a ${limite.max}"
    }
    return "$quanto ${noNumero(nome, limite.max)}"
}

internal fun semEscolha(etapa: String, max: Int): String = if (max == 1) "Sem ${noNumero(limpo(etapa), 1)}" else "Nenhum"

/** Depois da primeira escolha: "Pode escolher mais 1 mistura" · "Escolha mais 2 sabores", quando ainda falta para o mínimo. */
internal fun perguntaDeNovo(nome: String, falta: Int, cabem: Int): String =
    if (falta > 0) "Escolha mais $falta ${noNumero(limpo(nome), falta)}" else "Pode escolher mais $cabem ${noNumero(limpo(nome), cabem)}"

internal const val UM_POR_VEZ = "Mande um número por vez."
internal const val TUDO_JUNTO = "Mande os números juntos, com espaço."

/** A frase com um exemplo que o robô aceitaria: só números de [validos] (os que podem ir juntos), dentro do limite. */
internal fun exemplo(frase: String, validos: List<Int>, max: Int, min: Int = 1): List<String> {
    if (validos.size < 2 || max < 2) return emptyList()
    val numeros = when {
        min > 2 -> validos.take(min)
        max >= 3 && validos.size >= 4 -> listOf(validos[0], validos[1], validos[3])
        validos.size >= 3 -> listOf(validos[0], validos[2])
        else -> validos
    }
    return listOf("$frase Exemplo: ${numeros.joinToString(" ")}")
}

// ---- Português

/** A casa escreve "mistura" ou "sabores"; a pergunta concorda com o número. Mexe só na primeira palavra: "pontos da carne". */
internal fun noNumero(nome: String, quantos: Int): String {
    val primeira = minuscula(nome.substringBefore(' '))
    val resto = nome.drop(nome.substringBefore(' ').length)
    return (if (quantos == 1) singular(primeira) else plural(primeira)) + resto
}

private fun troca(palavra: String, regras: List<Pair<String, String>>): String =
    regras.firstOrNull { palavra.endsWith(it.first) }?.let { palavra.dropLast(it.first.length) + it.second } ?: palavra

private fun singular(p: String) = troca(p, listOf("ões" to "ão", "ães" to "ão", "ais" to "al", "ores" to "or", "ens" to "em", "s" to ""))

private fun plural(p: String) = troca(
    p, listOf("s" to "s", "ão" to "ões", "al" to "ais", "m" to "ns", "r" to "res", "z" to "zes", "a" to "as", "e" to "es", "i" to "is", "o" to "os", "u" to "us"),
)

internal fun emLista(nomes: List<String>): String = if (nomes.size < 2) nomes.joinToString() else nomes.dropLast(1).joinToString(", ") + " e " + nomes.last()

/** Com muitos nomes, diz os primeiros e quantos faltam. */
internal fun emListaCurta(nomes: List<String>): String = if (nomes.size <= 6) emLista(nomes) else nomes.take(5).joinToString(", ") + " e mais ${nomes.size - 5}"

/** Ver [Avisos.semNumeroDeOutraTela]. */
fun semNumeroDeOutraTela(aviso: String, deLista: Boolean): String = Avisos.semNumeroDeOutraTela(aviso, deLista)

/** "Já no pedido: 1x Feijoada completa e 2x Coca-Cola lata." */
internal fun jaNoPedido(linhas: List<LinhaDoCarrinho>): String =
    "Já no pedido: ${emListaCurta(linhas.map { "${it.quantidade}x ${limpo(it.retrato.nomeEscrito)}" })}."

/** "na calabresa", "no frango com requeijão", "nos ovos". */
internal fun em(nome: String): String {
    val primeira = nome.substringBefore(' ').lowercase()
    val artigo = when { primeira.endsWith("as") -> "nas"; primeira.endsWith("os") -> "nos"; primeira.endsWith("a") -> "na"; else -> "no" }
    return "$artigo ${minuscula(nome)}"
}

/** Nome no meio da frase: "Grande" vira "grande", mas "M", "X-Bacon" e "500 ml" ficam como estão. */
internal fun minuscula(nome: String): String = if (nome.length > 1 && nome[1].isLowerCase()) nome.replaceFirstChar { it.lowercase() } else nome

internal fun maiuscula(nome: String): String = nome.replaceFirstChar { it.uppercase() }

internal fun comTamanho(item: String, tamanho: String?): String = if (tamanho == null) item else "$item ${minuscula(tamanho)}"

private val LINK = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

/** Texto digitado, sem os sinais que o WhatsApp usa para negrito e itálico. O "_" de dentro de um link fica: sem ele o link abre outro lugar. */
internal fun limpo(nome: String): String {
    val links = LINK.findAll(nome).map { it.range }.toList()
    return nome.filterIndexed { i, c -> c !in "*_~`" || (c == '_' && links.any { i in it }) }.trim()
}

/** 5100 → "R$ 51,00"; 123456 → "R$ 1.234,56". */
fun reais(cents: Long): String {
    val inteiros = (cents / 100).toString().reversed().chunked(3).joinToString(".").reversed()
    return "R$ $inteiros,${(cents % 100).toString().padStart(2, '0')}"
}

/** "18h" ou "18h30". */
fun hora(quando: Instant, fuso: ZoneId): String = quando.atZone(fuso).let { if (it.minute == 0) "${it.hour}h" else "${it.hour}h${it.minute.toString().padStart(2, '0')}" }
