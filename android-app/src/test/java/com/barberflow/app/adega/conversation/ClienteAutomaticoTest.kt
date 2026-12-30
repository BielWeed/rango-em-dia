package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.ClienteConhecido
import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.conversation.sample.LojaDeExemplo
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.MODELOS
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.reais
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import kotlin.random.Random

/**
 * Milhares de clientes que respondem ao acaso, em todos os tipos de comida. Não confere uma conversa: confere o que nenhuma conversa pode
 * ter. Os números da lista sempre valem, o total gravado é o que o cliente viu, e o robô nunca fica mudo nem manda texto quebrado.
 */
class ClienteAutomaticoTest {
    private class Papo(val modelo: String, val semente: Int) {
        var agora = Instant.parse("2026-12-25T12:00:00-03:00").toEpochMilli()
        val memoria = InMemoryAdega(zone = SampleRestaurante.FUSO, clock = { agora }, settings = SampleRestaurante.AJUSTES)
        val runner = OrderTurnRunner(
            catalog = memoria, store = memoria, orders = memoria, customers = ClienteConhecido(memoria), writes = memoria, sessions = memoria,
            storeStatus = DefaultStoreStatusProvider, restaurante = LojaDeExemplo(SampleRestaurante.cardapio(modelo), memoria),
        )
        val linhas = mutableListOf<String>()
        val problemas = mutableListOf<String>()
        var ultima = ""
        var totalVisto: String? = null
        var respostas = 0
        var passo = OrderStep.START

        fun diz(texto: String, tipo: MediaKind = MediaKind.TEXT, espera: Long = 10_000): OrderTurnOutcome {
            agora += espera
            val r = runBlocking { runner.run("c", "cli", OrderInput(texto, tipo), agora, withEmojis = true, timeoutMinutes = 120) }
            linhas += "> " + texto.ifEmpty { "($tipo)" }
            passo = r.step
            r.reply?.let { ultima = it; respostas++; linhas += it; confere(it) } ?: run { linhas += "(silêncio)" }
            r.createdOrderId?.let { id -> gravado(memoria.allOrders().first { it.order.id == id }) }
            return r
        }

        /** Os números da lista. O endereço que o próprio cliente escreveu ("120, casa 2") também pode começar com número, mas não em negrito. */
        fun opcoes(): List<Int> = ultima.lines().mapNotNull { NUMERO_DA_OPCAO.find(it)?.groupValues?.get(1)?.toInt() }.filter { it > 0 }

        private fun problema(texto: String) { problemas += "$modelo/$semente: $texto" }

        private fun confere(fala: String) {
            val n = opcoes()
            if (n.isNotEmpty() && n != (1..n.size).toList()) problema("numeração $n em: $fala")
            if (fala.isBlank()) problema("fala vazia")
            if (fala.length > 4_096) problema("fala com ${fala.length} letras")
            // Os dois espaços são só os de "*1*  Marmitas".
            if ("  " in fala.lines().joinToString("\n") { it.replace(NUMERO_DA_OPCAO, "") }) problema("espaço sobrando em: $fala")
            fala.lines().firstOrNull { l -> l.count { it == '*' } % 2 != 0 || l.count { it == '_' } % 2 != 0 }?.let { problema("negrito ou itálico aberto em \"$it\", em: $fala") }
            for (ruim in listOf("null", " ,", ", .", "..", "\n\n\n", "loja", "adega", "R$ 0,00", "[", "{", "**", "__")) if (ruim in fala) problema("'${ruim.replace("\n", "|")}' em: $fala")
            Regex("\\*Total: (R\\$ [0-9.,]+)").find(fala)?.let { totalVisto = it.groupValues[1].trimEnd(',', '*') }
        }

        private fun gravado(p: OrderWithItems) {
            val o = p.order
            if (reais(o.totalCents) != totalVisto) problema("gravou ${reais(o.totalCents)}, mostrou $totalVisto")
            if (p.items.any { it.lineTotalCents != it.unitPriceCents * it.quantity }) problema("linha com conta errada")
            if (p.items.sumOf { it.lineTotalCents } != o.subtotalCents) problema("subtotal não é a soma")
            if (o.subtotalCents + o.deliveryFeeCents != o.totalCents) problema("total não é subtotal mais taxa")
            if (o.recebimento == Recebimento.RETIRADA && o.deliveryFeeCents != 0L) problema("taxa em retirada")
            o.cashChangeForCents?.let { if (it <= o.totalCents) problema("troco menor que o total") }
        }

        /** O que um cliente que lê a mensagem mandaria. */
        fun respostaBoa(r: Random): String {
            val n = opcoes()
            if (n.isNotEmpty()) return "${n.random(r)}"
            return when {
                "Qual é o seu nome" in ultima || "seu nome" in ultima -> "Ana Paula"
                "ponto de referência" in ultima || "endereço completo" in ultima -> "Rua das Flores, 120, portão azul"
                "Troco para quanto" in ultima || "não cobre" in ultima || "valor" in ultima -> listOf("100", "200", "troco para 500", "2.000,00").random(r)
                "observação" in ultima -> "mandar talher"
                "Quantas de cada" in ultima || "Quantos de cada" in ultima -> {
                    val l = ultima.lines(); val i = l.indexOfFirst { "de cada" in it }
                    l.drop(i + 1).first { it.isNotBlank() }.split(", ").joinToString(" ") { "${r.nextInt(1, 4)}" }
                }
                "uant" in ultima -> "${r.nextInt(1, 4)}"
                else -> "0"
            }
        }

        fun respostaRuim(r: Random): Pair<String, MediaKind> = listOf(
            "2 marmitas" to MediaKind.TEXT, "sim" to MediaKind.TEXT, "ok" to MediaKind.TEXT, "99" to MediaKind.TEXT, "1 2 3" to MediaKind.TEXT, "1, 2 e 4" to MediaKind.TEXT, "0" to MediaKind.TEXT,
            "oi" to MediaKind.TEXT, "meu pedido" to MediaKind.TEXT, "pronto" to MediaKind.TEXT, "1️⃣" to MediaKind.TEXT, "-1" to MediaKind.TEXT, "9999999999999" to MediaKind.TEXT, "👍" to MediaKind.TEXT,
            "" to MediaKind.AUDIO, "" to MediaKind.IMAGE, "" to MediaKind.LOCATION, "" to MediaKind.STICKER,
        ).random(r)
    }

    private companion object { val NUMERO_DA_OPCAO = Regex("^\\*(\\d+)\\)?\\*  ") }

    private fun rodar(erra: Int, conversas: Int, falas: Int): List<Papo> = MODELOS.flatMap { m ->
        (1..conversas).map { semente ->
            val r = Random(semente * 1_000L + m.id.hashCode())
            Papo(m.id, semente).apply {
                try {
                    diz("oi")
                    repeat(falas) {
                        if (passo == OrderStep.HANDOFF) { memoria.allOrders(); return@apply }
                        if (r.nextInt(100) < erra) {
                            val (t, tipo) = respostaRuim(r)
                            diz(t, tipo, if (r.nextInt(20) == 0) 3 * 3_600_000L else 10_000L)
                        } else {
                            val antes = opcoes(); val t = respostaBoa(r)
                            // 4 e 5 no menu chamam a casa e apagam os dados: fora daqui, a conversa acabaria logo.
                            val fala = if (passo == OrderStep.MAIN_MENU && t in listOf("4", "5")) "1" else t
                            val o = diz(fala)
                            if (antes.isNotEmpty() && o.reply != null && ("Não entendi" in o.reply!! || "Não achei" in o.reply!!)) problemas += "$modelo/$semente: recusou o $fala que estava na lista:\n" + linhas.takeLast(3).joinToString("\n")
                            if (antes.isNotEmpty() && o.reply == null && o.step != OrderStep.HANDOFF) problemas += "$modelo/$semente: silêncio para o $fala\n" + linhas.takeLast(4).joinToString("\n")
                        }
                    }
                } catch (e: Exception) {
                    problemas += "$modelo/$semente: ${e.javaClass.simpleName} ${e.message} em ${e.stackTrace.firstOrNull()}\n" + linhas.takeLast(4).joinToString("\n")
                }
            }
        }
    }

    /**
     * O pedido de quem sabe o que quer: um prato, uma escolha por pergunta, entrega e Pix. Mede quantas respostas o robô gasta, que é o que
     * decide o teto por hora ([com.barberflow.app.messaging.MessagingSettings.MAX_HOURLY_REPLIES]).
     */
    @Test fun quantasRespostasUmPedidoDiretoGasta() {
        val medidas = MODELOS.associate { m ->
            val p = Papo(m.id, 0)
            fun pedir(): Int {
                val antes = p.respostas; val feitos = p.memoria.allOrders().size
                p.diz("oi")
                repeat(40) {
                    if (p.memoria.allOrders().size > feitos) return p.respostas - antes
                    fun n(texto: String) = p.ultima.lines().map(Estilo::semEnfeite).firstOrNull { Regex("\\d+\\)? .*").matches(it) && texto in it }?.substringBefore(' ')
                    val resposta = if (p.opcoes().isEmpty()) p.respostaBoa(Random(1)) else n("Finalizar pedido") ?: n("Está certo") ?: n("Pronto, pode seguir") ?: n("Quero assim mesmo") ?: n("Confirmar") ?: n("Tudo igual") ?: "1"
                    p.diz(resposta)
                }
                error("não fechou: " + p.linhas.takeLast(6).joinToString("\n"))
            }
            m.id to (pedir() to pedir())
        }
        File("build/cliente-automatico").mkdirs(); File("build/cliente-automatico/respostas-por-pedido.txt").writeText(medidas.map { (m, r) -> "$m: novo ${r.first}, conhecido ${r.second}" }.joinToString("\n"))
        assertTrue("$medidas", medidas.values.all { it.first <= 22 && it.second <= it.first })
    }

    private fun escrever(nome: String, papos: List<Papo>) {
        val pasta = File("build/cliente-automatico").apply { mkdirs() }
        File(pasta, "$nome-problemas.txt").writeText(papos.flatMap { it.problemas }.joinToString("\n----\n"))
        File(pasta, "$nome-conversas.txt").writeText(papos.filter { it.semente <= 2 }.joinToString("\n\n") { "######## ${it.modelo} ${it.semente}\n" + it.linhas.joinToString("\n") })
        val pedidos = papos.sumOf { it.memoria.allOrders().size }
        File(pasta, "$nome-resumo.txt").writeText("conversas ${papos.size}, falas ${papos.sumOf { it.linhas.size }}, pedidos $pedidos, respostas por pedido ${papos.sumOf { it.respostas } / maxOf(1, pedidos)}\n" +
            papos.groupBy { it.modelo }.map { (m, p) -> "$m: ${p.sumOf { it.memoria.allOrders().size }} pedidos, ${p.sumOf { it.respostas } / maxOf(1, p.sumOf { it.memoria.allOrders().size })} respostas cada" }.joinToString("\n"))
    }

    @Test fun quemRespondeCertoNuncaVeMensagemQuebrada() {
        val papos = rodar(erra = 0, conversas = 40, falas = 60).also { escrever("certo", it) }
        val problemas = papos.flatMap { it.problemas }
        assertTrue("${problemas.size} problemas. Primeiros:\n" + problemas.take(5).joinToString("\n----\n"), problemas.isEmpty())
        assertTrue("todo tipo de comida fecha pedido", papos.groupBy { it.modelo }.all { (_, p) -> p.any { it.memoria.allOrders().isNotEmpty() } })
    }

    @Test fun quemErraTambemNaoQuebraNada() {
        val papos = rodar(erra = 25, conversas = 40, falas = 60).also { escrever("erra", it) }
        val problemas = papos.flatMap { it.problemas }
        assertTrue("${problemas.size} problemas. Primeiros:\n" + problemas.take(5).joinToString("\n----\n"), problemas.isEmpty())
    }
}
