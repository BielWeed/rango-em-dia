package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O cliente escreve o que quer, e o robô procura. Nada entra no carrinho por palavra parecida. */
class ExemploCegaTest {
    private fun cardapio(vararg emFalta: String) = CardapioDaCasa(
        listOf(Cardapio("c", "Cardápio")),
        listOf(Categoria("pratos", "c", "Pratos"), Categoria("lan", "c", "Lanches", ordem = 1), Categoria("por", "c", "Porções", ordem = 2), Categoria("beb", "c", "Bebidas", variosDeUmaVez = true, ordem = 3), Categoria("sob", "c", "Sobremesas", ordem = 4)),
        listOf(
            Item("parm", "pratos", "Parmegiana de frango", descricao = "Com arroz e fritas", precoCents = 3200, ordem = 0),
            Item("bife", "pratos", "Bife acebolado", descricao = "Com arroz, feijão e salada", precoCents = 2800, ordem = 1),
            Item("strog", "pratos", "Strogonoff de frango", descricao = "Com arroz e batata palha", precoCents = 2900, ordem = 2),
            Item("lasanha", "pratos", "Lasanha de berinjela", descricao = "Prato vegetariano", precoCents = 3000, ordem = 3),
            Item("feij", "pratos", "Feijoada completa", descricao = "Com couve, farofa e laranja", precoCents = 3500, ordem = 4),
            Item("xsalada", "lan", "X-Salada", descricao = "Hambúrguer, queijo, alface e tomate", precoCents = 2000, ordem = 5),
            Item("xbacon", "lan", "X-Bacon", descricao = "Hambúrguer, queijo e bacon", precoCents = 2400, ordem = 6),
            Item("fritas", "por", "Batata frita", descricao = "Porção de 400 g", precoCents = 2200, ordem = 7),
            Item("coca", "beb", "Coca-Cola lata 350 ml", descricao = "", precoCents = 600, ordem = 8),
            Item("guarana", "beb", "Guaraná Antarctica 2 litros", descricao = "", precoCents = 1400, ordem = 9),
            Item("suco", "beb", "Suco de laranja 500 ml", descricao = "", precoCents = 900, ordem = 10),
            Item("agua", "beb", "Água sem gás", descricao = "", precoCents = 400, ordem = 11),
            Item("pudim", "sob", "Pudim de leite", descricao = "", precoCents = 1000, ordem = 12),
        ).map { if (it.id in emFalta) it.copy(acabou = Acabou(null)) else it },
    )

    private inner class Papo(val c: CardapioDaCasa = cardapio(), nome: String? = "Ana") {
        val conversa = ConversaDoRestaurante { "k" }
        var cliente = if (nome == null) AdegaTestFixture.newCustomer() else AdegaTestFixture.confirmedCustomer()
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String get() = (d.reply as OrderReply.Texto).corpo
        val m get() = s.pedido.montagem

        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                val agora = Instant.parse("2026-12-25T12:00:00-03:00")
                val turnos = c.cardapios.flatMap { k -> (1..7).map { Turno("t${k.id}$it", k.id, it, 660, 660, 840) } }
                val loja = SampleRestaurante.loja(c, agora).copy(casa = casaNoTurno(c, turnos, CasaAgora(), agora, SampleRestaurante.FUSO))
                val ctx = AdegaTestFixture.context(customer = cliente, now = agora.toEpochMilli()).copy(loja = loja)
                val r = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx)
                if (r !is OrderDecision.Reply) { println("@@R (PEDIDO CONFIRMADO)"); return this }
                d = r
                s = d.next
                d.effects.filterIsInstance<OrderEffect.ConfirmName>().forEach { cliente = cliente.copy(name = it.name, nameConfirmed = true) }
            }
            return this
        }
    }

    private fun Papo.ateOResumo(): Papo {
        repeat(14) {
            val p = s.pedido
            if (p.parte == Parte.RESUMO) return this
            fun num(vararg rotulos: String) = rotulos.firstNotNullOfOrNull { r -> fala.lines().firstOrNull { l -> r in l && l.startsWith("*") }?.substringAfter("*")?.substringBefore("*") }
            diz(if (p.parte == Parte.ENDERECO) "Rua das Flores, 120" else num("Fechar", "Entregar", "Centro", "Está certo", "Pix", "Dinheiro, sem troco") ?: "1")
        }
        return this
    }

    @Test fun cega() {
        val linhas = requireNotNull(javaClass.getResourceAsStream("/cega.txt")).bufferedReader().readLines().filter { it.isNotBlank() }
        for ((onde, antes) in listOf("menu" to listOf("oi"), "cardapio" to listOf("oi", "1"))) for (f in linhas) {
            println("@@T $onde: $f")
            try { val p = Papo(); for (a in antes) p.diz(a); p.diz(f); println("@@R " + (p.d.reply as? OrderReply.Texto)?.corpo?.replace("\n", "\u00b6") + " @carrinho=" + p.m.carrinho.size) } catch (e: Throwable) { println("@@E $e") }
        }
    }
    private fun casaComOpcoes(): CardapioDaCasa {
        val cat = listOf(Categoria("m", "c", "Marmitas"), Categoria("l", "c", "Lanches", ordem = 1), Categoria("s", "c", "Sucos", ordem = 2), Categoria("b", "c", "Bebidas", ordem = 3))
        val itens = listOf(
            Item("marm", "m", "Marmita", precoCents = 2000), Item("parm", "m", "Parmegiana", precoCents = 3000, ordem = 1), Item("xegg", "l", "X-Egg", precoCents = 1800), Item("xtudo", "l", "X-Tudo", precoCents = 2800, ordem = 1),
            Item("batata", "l", "Batata frita", precoCents = 1800, ordem = 2), Item("pastel", "l", "Pastel de feira", precoCents = 900, ordem = 3),
            Item("suco", "s", "Suco natural 500 ml", precoCents = 900), Item("caju", "s", "Caju", precoCents = 900, ordem = 1),
            Item("coca", "b", "Coca-Cola lata", precoCents = 600), Item("agua", "b", "Água mineral", precoCents = 400, ordem = 1), Item("guar", "b", "Guaraná", precoCents = 600, ordem = 2),
        )
        val nomes = mapOf("marm" to listOf("Bife de fígado", "Frango grelhado"), "batata" to listOf("Cheddar", "Bacon"), "pastel" to listOf("Carne", "Queijo", "Palmito"), "suco" to listOf("Uva", "Morango", "Maracujá"), "coca" to listOf("Zero", "2 litros"), "agua" to listOf("Com gás", "Sem gás"), "guar" to listOf("Lata", "1 litro"))
        val lista = nomes.flatMap { (i, l) -> l.map { com.barberflow.app.cardapio.OpcaoDaCasa("$i-$it", it) } }
        return CardapioDaCasa(listOf(Cardapio("c", "Cardápio")), cat, itens,
            etapas = nomes.keys.map { com.barberflow.app.cardapio.Etapa("e-$it", it, com.barberflow.app.cardapio.TipoEtapa.SABORES, "sabor", com.barberflow.app.cardapio.Limite(1, 1)) },
            opcoes = nomes.flatMap { (i, l) -> l.map { com.barberflow.app.cardapio.OpcaoDaEtapa("o-$i-$it", "e-$i", "$i-$it") } }, lista = lista)
    }

    /** Cada prato e cada opção com muitos jeitos de pedir. A mesma lista roda na versão de antes, e o que ela achava não pode sumir. */
    @Test fun cruza() {
        val jeitos = listOf("%", "quero %", "me vê uma %", "manda % aí", "bom dia, %", "muito boa noite, %", "opa véio, %", "e aí parceiro, manda %", "salve, % parceiro", "% parceiro", "% meu consagrado", "% de responsa", "% no grau", "% na moral",
            "2 %", "2 % 3 #", "% e #", "% # e mais nada", "quero % e uma #", "uma % uma #", "que saudade, me vê %", "sensacional, quero mais uma %", "tava top ontem, % de novo", "amei a de ontem, manda %", "% maravilhosa", "adorei! % hoje", "% top",
            "vcs tem %?", "tem % aí?", "% urgente", "% pra 2", "% bem caprichada", "faz um % aí mano", "bora de %", "hoje vai ser %", "faltou %", "só %", "% pra viagem", "ô meu bom, desce %", "parabéns pelo atendimento, quero %", "% a jato", "% daquele jeito")
        val casas = listOf("treze" to cardapio(), "opcoes" to casaComOpcoes(), "marmita" to SampleRestaurante.cardapio("marmita"), "pizza" to SampleRestaurante.cardapio("pizza"))
        for ((casa, c) in casas) {
            val pratos = (c.itens.filter { it.ativo }.map { it.nome } + c.etapas.flatMap { e -> val item = c.itens.first { it.id == e.itemId }.nome.substringBefore(' '); c.opcoes.filter { it.etapaId == e.id }.map { o -> "$item " + c.lista.first { it.id == o.opcaoDaCasaId }.nome } }).distinct().take(34)
            for ((n, prato) in pratos.withIndex()) for (j in jeitos) for ((tela, antes) in listOf("menu" to listOf("oi"), "lista" to listOf("oi", "1"), "busca" to listOf("oi", pratos[0]))) {
                val f = j.replace("%", prato.lowercase()).replace("#", pratos[(n + 1) % pratos.size].lowercase())
                val r = try { val p = Papo(c); for (a in antes) p.diz(a); p.diz(f); (p.d.reply as? OrderReply.Texto)?.corpo?.replace("\n", "\u00b6") + " @carrinho=" + p.m.carrinho.size } catch (e: Throwable) { "ERRO $e" }
                println("@@X $casa|$tela|$prato|$f|$r")
            }
        }
    }

    /** O recado que a versão no ar entrega à cozinha não pode sumir: prato (e o que não existe) × modo de preparo × saúde, restrição, recado e nome. */
    @Test fun recados() {
        val modos = listOf("", " sem cebola", " sem couve e tomate", " bem passada")
        val conta = listOf("", " pra minha mãe que faz hemodiálise", ", meu marido é diabético", ", sou alérgica a camarão", " sem glúten", " zero lactose", " zero nozes", " livre de porco", " vegana", " light", ", estou grávida", ", a nutri liberou só 200g", ", minha filha tem lúpus", " sem amendoim por favor", " que não leva leite",
            ", manda talher", ", deixa na portaria", ", é pro João", ", meu nome é Ana Paula", ", capricha no molho", " pra 2 pessoas", ", troco pra 50", " com pouco sal", ", não posso comer pimenta")
        val formas = listOf("quero uma %", "%", "me vê 2 %")
        val casas = listOf(Triple("treze", cardapio(), listOf("feijoada", "x-salada", "strogonoff", "strogonoff de carne", "suco de uva")), Triple("opcoes", casaComOpcoes(), listOf("marmita", "suco de uva", "lasanha à bolonhesa")),
            Triple("marmita", SampleRestaurante.cardapio("marmita"), listOf("marmita", "suco de cupuaçu")), Triple("pizza", SampleRestaurante.cardapio("pizza"), listOf("pizza de calabresa", "pizza de camarão")))
        for ((casa, c, pratos) in casas) for (prato in pratos) for (m in modos) for (k in conta) for (j in formas) for ((tela, antes) in listOf("nome" to listOf("oi"), "menu" to listOf("oi"), "lista" to listOf("oi", "1"), "busca" to listOf("oi", pratos[0]))) {
            val f = j.replace("%", prato + m + k)
            val r = try {
                val p = Papo(c, if (tela == "nome") null else "Ana"); for (a in antes) p.diz(a); p.diz(f); if (tela == "nome") { if (p.s.step == OrderStep.ASK_NAME) p.diz("Ana") }
                val fala = (p.d.reply as? OrderReply.Texto)?.corpo?.replace("\n", "\u00b6"); val passo = p.s.step; val obs = p.s.pedido.observacao; val ef = p.d.effects.joinToString("+") { it.toString() }
                var fim = "-"
                if (tela == "menu" && j == formas[0] && passo != OrderStep.HANDOFF) { p.diz("1"); p.ateOResumo(); fim = if (p.s.pedido.parte == Parte.RESUMO) p.s.pedido.observacao else "PAROU em ${p.s.step}/${p.s.pedido.parte}" }
                "$passo|${p.m.carrinho.size}|$obs|$fim|$ef|$fala"
            } catch (e: Throwable) { "ERRO $e" }
            println("@@Z $casa|$tela|$prato|$m|$k|$f|" + r.replace("\n", "\u00b6"))
        }
    }

    @Test fun palavras() {
        for (f in requireNotNull(javaClass.getResourceAsStream("/cega.txt")).bufferedReader().readLines().filter { it.isNotBlank() }) for ((tela, antes) in listOf("menu" to listOf("oi"), "lista" to listOf("oi", "1"), "nome" to listOf("oi"), "inicio" to listOf<String>(), "novo" to listOf<String>())) {
            val p = if (tela == "nome" || tela == "novo") Papo(nome = null) else Papo(); for (a in antes) p.diz(a); p.diz(f); if (tela == "nome") { if (p.s.step == OrderStep.ASK_NAME) p.diz("Ana") }
            println("@@Z treze|$tela|-|-|-|$f|${p.s.step}|${p.m.carrinho.size}|${p.s.pedido.observacao}|-||${(p.d.reply as? OrderReply.Texto)?.corpo}".replace("\n", "\u00b6"))
        }
    }
    /** Conversas inteiras para o dono ler: cada fala do cliente e a resposta de verdade, da primeira mensagem ao resumo. */
    @Test fun conversasInteiras() {
        val comFrango = cardapio().let { it.copy(itens = it.itens + Item("fra", "pratos", "Frango assado", precoCents = 3000, ordem = 20)) }
        val renal = "quero uma parmegiana, meu marido é renal crônico"
        for ((nome, casa, falas) in listOf(
            Triple("comum", cardapio(), listOf("oi", "Ana", "quero uma parmegiana", ">")), Triple("comum no lugar do nome", cardapio(), listOf("oi", "quero uma parmegiana", "Ana", ">")),
            Triple("saude", cardapio(), listOf("oi", "Ana", renal, ">")), Triple("saude no lugar do nome", cardapio(), listOf("oi", renal, "Ana", ">")),
            Triple("alergia no lugar do nome", cardapio(), listOf("oi", "quero uma parmegiana, tenho alergia a camarão")),
            Triple("limite sobrenome", comFrango, listOf("oi", "Ana Franco", "Ana Franco")), Triple("limite pergunta com pedido", cardapio(), listOf("oi", "quero uma feijoada, vou pagar no alelo", "Ana")),
            Triple("limite saude com pergunta", cardapio(), listOf("oi", "Ana", "0", "vocês entregam no Centro? quero uma feijoada, sou cardíaco")), Triple("limite gestante", cardapio(), listOf("oi", "Ana", "0", "vocês entregam pra gestante no Centro?")),
        )) {
            println("@@C $nome"); val p = Papo(casa, null)
            fun diz(f: String) { p.diz(f); println("@@V $f"); println("@@R " + (p.d.reply as? OrderReply.Texto)?.corpo?.replace("\n", "\u00b6") + " @carrinho=" + p.m.carrinho.size + " @recado=" + p.s.pedido.observacao + " @passo=" + p.s.step) }
            fun num(vararg r: String) = r.firstNotNullOfOrNull { x -> p.fala.lines().firstOrNull { l -> x in l && l.startsWith("*") }?.substringAfter("*")?.substringBefore("*") }
            for (f in falas) if (f != ">") diz(f) else for (i in 1..18) {
                if (p.s.pedido.parte == Parte.RESUMO || p.s.step == OrderStep.HANDOFF) break
                diz(if (p.s.pedido.parte == Parte.ENDERECO) "Rua das Flores, 120" else if (p.m.carrinho.isEmpty()) num("Parmegiana de frango", "Pratos", "Fazer pedido") ?: "1" else num("Fechar", "Entregar", "Centro", "Está certo", "Dinheiro, sem troco", "Dinheiro") ?: "1")
            }
        }
    }
}
