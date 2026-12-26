package com.barberflow.app.adega.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.util.TreeMap
import java.util.jar.JarFile
import java.util.regex.Pattern

/**
 * Nenhuma mensagem pode parar o robô. Uma regra de texto em que duas repetições aceitam a mesma letra é instantânea na frase comum e leva
 * minutos numa mensagem absurda: a do troco levava 17 s com 800 linhas em branco. E uma conversa parada para todas.
 *
 * Aqui cada regra do app lê mensagens de 400 letras feitas para ela: as palavras dela mesma, números, espaços, pontuação e linhas, repetidos.
 * Regra nova entra sozinha, sem ninguém lembrar de cadastrar:
 * - as guardadas em campo (também dentro de lista, conjunto, mapa e par) são achadas nas classes compiladas;
 * - as escritas dentro de função são lidas no código-fonte;
 * - ficam de fora só as montadas na hora com um nome do cardápio, uma a uma em [NA_HORA]. A que não está lá derruba o teste pelo nome.
 *
 * O que ele NÃO prova: o celular usa outro motor de regras (ICU), e o do computador escapa sozinho de alguns casos.
 */
class NenhumaRegraTravaTest {

    @Test fun `no rule of the app hangs on an absurd message`() {
        // O motor do computador gasta pilha por letra; o do celular, não. Com a pilha grande sobra só o que interessa aqui: o tempo.
        var erro: Throwable? = null
        Thread(null, { erro = runCatching { confere() }.exceptionOrNull() }, "regras", 1L shl 29).apply { start(); join() }
        erro?.let { throw it }
    }

    /** A regra montada na função logo abaixo de um campo passava por ele, e ninguém a media. */
    @Test fun `a rule built inside a function is never taken for the field above it`() {
        val codigo = "private val CAMPO = Regex(\"a\" + OUTRA)\nprivate fun semUmDestes(nome: String) = Regex(nome)\n\n" +
            "fun String.semDois(nome: String): String {\n    val dito = replace(Regex(nome), \"\")\n    return dito.replace(Regex(\"$\" + nome), \"\")\n}\n"
        val lida = regrasDoTexto("Casa.kt", codigo, setOf("CAMPO"))
        assertEquals(mapOf("Casa.kt semUmDestes" to 2, "Casa.kt semDois" to 5, "Casa.kt semDois 2" to 6), lida.naHora)
        assertEquals(4, lida.lidas)
        assertEquals("o campo que ninguém achou nas classes também aparece", "Casa.kt CAMPO", regrasDoTexto("Casa.kt", codigo, emptySet()).naHora.keys.first())
    }

    private fun confere() {
        val inicio = System.nanoTime()
        // O próprio teste acusa a regra que travou o robô: sem isto, um erro na medição o deixaria verde para sempre.
        val aQueTravou = Pattern.compile("(.+?)(?:\\s*[,;.!\\n]+\\s*(?:e )?|\\s+e\\s+)(?:preciso de troco)", Pattern.CASE_INSENSITIVE)
        assertTrue("a medição não acusa mais a regra do troco como ela era", trava("TROCO", aQueTravou) != null)
        maisLenta = "" to 0L

        val (guardadas, naoCarregaram) = regrasGuardadas()
        val (escritas, fora, lidas) = regrasDoFonte(guardadas)
        val resumo = "guardadas=${guardadas.size} dentro de função=${escritas.size} fora=${fora.size} lidas no código=$lidas classes que não abriram=$naoCarregaram"
        assertTrue("achou menos regras do que existem, e ficaria verde sem olhar: $resumo", guardadas.size >= GUARDADAS_NO_MINIMO)
        assertTrue(
            "regra do cardápio e da conversa têm de estar aqui: $resumo",
            listOf("FechamentoKt.TROCO_NO_FIM", "ConversaDoRestauranteKt.NAO_CHEGOU").all { it in guardadas },
        )
        assertTrue("leu menos regras no código do que existem: $resumo", lidas >= LIDAS_NO_MINIMO)
        assertEquals("regra montada dentro de função não é medida aqui: guarde num campo ou, se leva nome do cardápio, ponha em NA_HORA. Linhas de todas as regras da função: ${linhasDasNovas(fora)}", emptyMap<String, Int>(), fora - NA_HORA.keys)
        assertEquals("saiu do código: tire de NA_HORA", emptySet<String>(), NA_HORA.keys - fora.keys)
        assertTrue("classe com regra que não abre fora do celular: $resumo", naoCarregaram.size <= SEM_ABRIR_NO_MAXIMO)

        val travadas = (guardadas + escritas).mapNotNull { (nome, regra) -> trava(nome, regra) }
        println("NenhumaRegraTrava: $resumo em ${(System.nanoTime() - inicio) / 1_000_000} ms; a mais lenta: $maisLenta ms")
        assertEquals("regra que para o robô ($resumo)", "", travadas.joinToString("\n"))
    }

    /** Uma regra nova no começo da função empurra o número das outras, e a acusada seria a última: por isso vão as linhas de todas. */
    private fun linhasDasNovas(fora: Map<String, Int>): Map<String, List<Int>> {
        fun funcao(nome: String) = nome.split(' ').take(2).joinToString(" ")
        val novas = (fora.keys - NA_HORA.keys).map(::funcao).toSet()
        return fora.entries.groupBy({ funcao(it.key) }, { it.value }).filterKeys { it in novas }
    }

    // ---------- a medição ----------

    /** A mais lenta das que passaram, para se ver no registro quanto falta para o limite. */
    private var maisLenta = "" to 0L

    private class Demorou : RuntimeException(null, null, false, false)

    /** Conta as leituras e interrompe a regra no prazo: ela não sabe parar sozinha. */
    private class Texto(private val texto: String, private val ate: Long) : CharSequence {
        private var lidas = 0
        override val length get() = texto.length
        override fun get(index: Int): Char {
            if ((++lidas and 1023) == 0 && System.nanoTime() > ate) throw Demorou()
            return texto[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = texto.subSequence(startIndex, endIndex)
        override fun toString() = texto
    }

    private fun demora(regra: Pattern, texto: String): Boolean = try {
        val ate = System.nanoTime() + LIMITE_MS * 1_000_000
        // Inteira e em pedaços: cada jeito esbarra em regras diferentes.
        regra.matcher(Texto(texto, ate)).matches()
        val achador = regra.matcher(Texto(texto, ate))
        while (achador.find()) Unit
        false
    } catch (_: Demorou) {
        true
    }

    private fun trava(nome: String, regra: Pattern): String? {
        val palavras = Regex("[a-zà-ú]{2,}").findAll(regra.pattern().replace(Regex("\\\\."), " ")).map { it.value + " " }.distinct().toList()
        val mensagens = (ESSENCIAIS + OUTROS + palavras.take(8)).map { "" to it } +
            // Depois de cada palavra da regra bastam os tipos de letra: a lista inteira levava um minuto.
            palavras.take(12).flatMap { comeco -> (ESSENCIAIS + palavras.take(4)).map { comeco to it } }
        for ((comeco, repete) in mensagens) {
            // O fim que nenhuma regra espera: é ele que a obriga a tentar todas as divisões.
            val texto = comeco + repete.repeat(LETRAS / repete.length) + "#z"
            val inicio = System.nanoTime()
            val demorou = demora(regra, texto)
            val ms = (System.nanoTime() - inicio) / 1_000_000
            if (!demorou && ms > maisLenta.second) maisLenta = nome to ms
            // Duas vezes: uma pausa da máquina não acusa a regra.
            if (demorou && demora(regra, texto)) return "$nome: '$comeco' + '${repete.replace("\n", "\\n")}' até $LETRAS letras + '#z'"
        }
        return null
    }

    // ---------- as regras guardadas em campo ----------

    private fun regrasGuardadas(): Pair<Map<String, Pattern>, List<String>> {
        val regras = TreeMap<String, Pattern>()
        val naoCarregaram = mutableListOf<String>()
        for (nome in classesComRegra()) {
            try {
                for (campo in Class.forName(nome).declaredFields) {
                    if (!Modifier.isStatic(campo.modifiers) || campo.type.isPrimitive) continue
                    campo.isAccessible = true
                    junta(regras, "${nome.substringAfterLast('.')}.${campo.name}", campo.get(null), 0)
                }
            } catch (erro: Throwable) {
                naoCarregaram += "${nome.substringAfterLast('.')} (${erro.javaClass.simpleName})"
            }
        }
        return regras to naoCarregaram
    }

    private fun junta(regras: MutableMap<String, Pattern>, nome: String, valor: Any?, fundo: Int) {
        if (valor == null || fundo > 4) return
        when (valor) {
            is Regex -> regras[nome] = valor.toPattern()
            is Pattern -> regras[nome] = valor
            is Map<*, *> -> { junta(regras, "$nome.chave", valor.keys, fundo + 1); junta(regras, "$nome.valor", valor.values, fundo + 1) }
            is Iterable<*> -> valor.forEachIndexed { i, um -> junta(regras, "$nome[$i]", um, fundo + 1) }
            is Array<*> -> valor.forEachIndexed { i, um -> junta(regras, "$nome[$i]", um, fundo + 1) }
            is Pair<*, *> -> { junta(regras, "$nome.1", valor.first, fundo + 1); junta(regras, "$nome.2", valor.second, fundo + 1) }
            is Lazy<*> -> junta(regras, nome, valor.value, fundo + 1)
        }
    }

    /** As classes do app e do cardápio que citam uma regra. Abrir só elas poupa as telas. */
    private fun classesComRegra(): List<String> {
        val doCardapio = Class.forName("com.barberflow.app.cardapio.FechamentoKt")
        val dosTestes = lugar(javaClass)
        val pastas = System.getProperty("java.class.path").orEmpty().split(File.pathSeparator).map(::File).filter { it.isDirectory }
        return (listOf(lugar(OrderConversationCoordinator::class.java), lugar(doCardapio)) + pastas).map { it.canonicalFile }.distinct()
            .filter { it != dosTestes }.flatMap { if (it.isDirectory) daPasta(it) else doPacote(it) }.distinct().sorted()
    }

    private fun lugar(classe: Class<*>): File = File(classe.protectionDomain.codeSource.location.toURI()).canonicalFile

    private fun daPasta(raiz: File): List<String> = File(raiz, "com/barberflow").walk()
        .filter { it.extension == "class" && citaRegra(it.readBytes()) }.map { nomeDaClasse(it.relativeTo(raiz).invariantSeparatorsPath) }.toList()

    private fun doPacote(jar: File): List<String> = JarFile(jar).use { pacote ->
        pacote.entries().asSequence().filter { it.name.startsWith("com/barberflow/") && it.name.endsWith(".class") }
            .filter { citaRegra(pacote.getInputStream(it).readBytes()) }.map { nomeDaClasse(it.name) }.toList()
    }

    private fun nomeDaClasse(caminho: String) = caminho.removeSuffix(".class").replace('/', '.')

    private fun citaRegra(bytes: ByteArray): Boolean = String(bytes, Charsets.ISO_8859_1).let { "kotlin/text/Regex" in it || "java/util/regex/Pattern" in it }

    // ---------- as escritas dentro de função ----------

    /** [porExtenso]: a regra inteira, pelo lugar em que está. [naHora]: a que é montada com outra coisa e nenhum campo guarda, pela função, e a linha. */
    private class RegrasDoTexto(val porExtenso: Map<String, String>, val naHora: Map<String, Int>, val lidas: Int)

    private fun regrasDoTexto(arquivo: String, texto: String, campos: Set<String>): RegrasDoTexto {
        val escritas = TreeMap<String, String>()
        val naHora = LinkedHashMap<String, Int>()
        val achados = COMECO_DE_REGRA.findAll(texto).toList()
        for (achado in achados) {
            val antes = texto.substring(0, achado.range.first)
            val linha = antes.count { it == '\n' } + 1
            val regra = porExtenso(texto, achado.range.last + 1)
            if (regra != null) { escritas["$arquivo:$linha:${achado.range.first}"] = regra; continue }
            val campo = DECLARACAO.findAll(antes).lastOrNull()
            val funcao = FUNCAO.findAll(antes).lastOrNull()
            // Montada com outras, mas guardada num campo: já foi achada na classe. Com uma função no meio, ela é da função.
            if (campo?.groupValues?.get(1) in campos && (funcao == null || funcao.range.first < campo!!.range.first)) continue
            val nome = "$arquivo ${(funcao ?: campo)?.groupValues?.get(1)}"
            val qual = naHora.keys.count { it == nome || it.substringBeforeLast(' ') == nome } + 1
            naHora[if (qual == 1) nome else "$nome $qual"] = linha
        }
        return RegrasDoTexto(escritas, naHora, achados.size)
    }

    /** O que o código-fonte escreve por extenso e nenhum campo guarda, e o que não dá para ler: a regra montada na hora. */
    private fun regrasDoFonte(guardadas: Map<String, Pattern>): Triple<Map<String, Pattern>, Map<String, Int>, Int> {
        val conhecidas = guardadas.values.mapTo(HashSet()) { it.pattern() }
        val campos = guardadas.keys.mapTo(HashSet()) { it.substringAfter('.').substringBefore('.').substringBefore('[') }
        val escritas = TreeMap<String, Pattern>()
        val fora = LinkedHashMap<String, Int>()
        var lidas = 0
        val projeto = listOf(File(".."), File(".")).first { File(it, "cardapio-core/src/main").isDirectory }
        val fontes = listOf("cardapio-core/src/main", "android-app/src/main").flatMap { File(projeto, it).walk().filter { f -> f.extension == "kt" }.toList() }
        for (fonte in fontes) {
            val lida = regrasDoTexto(fonte.name, fonte.readText().replace("\r\n", "\n"), campos)
            lida.porExtenso.filterValues { it !in conhecidas }.forEach { (onde, regra) -> escritas[onde] = Pattern.compile(regra) }
            fora += lida.naHora
            lidas += lida.lidas
        }
        return Triple(escritas, fora, lidas)
    }

    /** O texto entre aspas a partir de [inicio], somando os pedaços com "+". `null`: tem nome de variável no meio. */
    private fun porExtenso(texto: String, inicio: Int): String? {
        var i = inicio
        val regra = StringBuilder()
        while (true) {
            while (texto[i].isWhitespace()) i++
            if (texto[i] != '"' || texto.startsWith("\"\"\"", i)) return null
            i++
            while (texto[i] != '"') {
                if (texto[i] == '$' && (texto[i + 1].isLetter() || texto[i + 1] == '{')) return null
                if (texto[i] != '\\') { regra.append(texto[i++]); continue }
                when (val c = texto[i + 1]) {
                    'n' -> regra.append('\n')
                    'r' -> regra.append('\r')
                    't' -> regra.append('\t')
                    'u' -> { regra.append(texto.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }
                    else -> regra.append(c)
                }
                i += 2
            }
            i++
            while (texto[i].isWhitespace()) i++
            if (texto[i] != '+') return regra.toString()
            i++
        }
    }

    private companion object {
        const val LETRAS = 400
        /** A pior regra boa levou 46 ms (155 com o computador cheio). A do troco passava de meio segundo com as mesmas 400 letras. */
        const val LIMITE_MS = 500L
        val ESSENCIAIS = listOf("1 ", "1", "a ", "a", " ", "\n", "!", ",")
        /** O "no " parou o robô no celular, e aqui a regra passava: o motor do computador anota onde já tentou, e o do Android não. Verde aqui não basta. */
        val OUTROS = listOf("oi ", "1-", "1.", "1,", "a, ", "sim ", "e ", "no ", "nº ", "de ", "um ", "2 x ", " \n", "!\n", ". ", "- ", "r$ 1 ")
        val COMECO_DE_REGRA = Regex("(?<!\\w)(?:Regex|Pattern\\.compile)\\(")
        val DECLARACAO = Regex("(?m)^ *(?:[a-z]+ )*va[lr] (\\w+)")
        val FUNCAO = Regex("\\bfun (?:<[^>]*> )?(?:[\\w.<>?]+\\.)?(\\w+)\\(")

        /**
         * As que ninguém mede: arquivo, função e, da segunda em diante, qual é na função. Todas levam um nome que só a casa sabe.
         * A lista guarda a função, e não a regra: trocar a regra dentro de uma função listada não é percebido. Quem mexer numa delas mede à mão.
         */
        val NA_HORA = mapOf(
            "Duvidas.kt semNomes" to "cada nome do cardápio sai da frase",
            "Duvidas.kt foraDosNomes" to "cada nome do cardápio, no singular ou no plural; DuvidasTest mede com 200 nomes e 4.000 letras",
            "Duvidas.kt dizQuantos" to "a quantidade antes de cada prato pedido",
            "Duvidas.kt corrigeOPrato" to "\"era\" antes do prato da casa",
            "Duvidas.kt corrigeOPrato 2" to "\"era\" depois do prato da casa",
            "Duvidas.kt cobraOuNegaOPrato" to "\"e cadê\" o prato da casa",
            "Duvidas.kt cobraOuNegaOPrato 2" to "\"não é\" o prato da casa",
            "Duvidas.kt cobraOuNegaOPrato 3" to "o prato da casa \"não é\"",
            "Duvidas.kt tem" to "o nome escrito junto ou separado",
            "RecadoDoPedido.kt comoMarmita" to "o prato da casa vira marmita ou lanche",
            "RecadoDoPedido.kt compraInteira" to "a frase inteira é a compra, com os nomes da casa",
            "RecadoDoPedido.kt pedeComida" to "quantas, e o prato da casa; DuvidasTest mede com 200 nomes, e a frase para em 160 letras",
            "RecadoDoPedido.kt pedeComida 2" to "\"quero\" o prato da casa",
            "RecadoDoPedido.kt pedeComida 3" to "começa pelo prato da casa",
            "RecadoDoPedido.kt semUmDestes" to "os nomes da casa saem da frase",
            "ConversaDoRestaurante.kt semPratos" to "o nome que parece queixa sai da frase",
            "ConversaDoRestaurante.kt simples" to "em comoComida: o prato da casa vira comida",
        )

        const val GUARDADAS_NO_MINIMO = 370
        const val LIDAS_NO_MINIMO = 390
        const val SEM_ABRIR_NO_MAXIMO = 0
    }
}
