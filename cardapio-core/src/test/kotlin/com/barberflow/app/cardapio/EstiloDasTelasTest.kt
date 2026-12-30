package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Percorre toda tela que o cliente recebe ([telasDoCliente]). Cada teste junta tudo o que achou de errado, para ler de uma vez. */
class EstiloDasTelasTest {
    private val telas = telasDoCliente()
    private val emoji = Estilo.EMOJIS.sortedByDescending { it.length }.joinToString("|", "(?:", ")", transform = Regex::escape)

    private fun confere(oque: String, erros: List<String>) = assertTrue("$oque, ${erros.size}:\n" + erros.take(40).joinToString("\n---\n"), erros.isEmpty())
    private fun acha(oque: String, telas: Map<String, TelaDoCliente> = this.telas, erro: (String) -> Any?) =
        confere(oque, telas.mapNotNull { (nome, t) -> erro(t.texto)?.takeIf { it != false }?.let { "$nome: $it\n${t.texto}" } })

    @Test fun percorreAsTelasTodas() {
        val vistas = telas.keys.flatMap { it.split(' ') }.toSet()
        // BUSCA só aparece quando o cliente escreve um nome fora do fluxo só por números.
        val faltam = (Tela.entries.map { it.name } - "CATEGORIAS" - "BUSCA" + Parte.entries.map { it.name } - "MONTANDO").filter { it !in vistas }
        assertEquals("telas por onde o teste não passa", emptyList<String>(), faltam); assertTrue("${telas.size}", telas.size > 500)
    }

    @Test fun umEmojiSoENoLugarDele() {
        val dois = Regex("$emoji[ \\uFE0F]*$emoji"); val noMeio = Regex("^(?!\\*\\d+\\)?\\*  $emoji)(?!$emoji ).+?$emoji(?!$)")
        acha("dois emojis seguidos") { dois.find(it)?.value }
        acha("emoji no meio da frase") { t -> t.lines().firstOrNull { noMeio.containsMatchIn(it) } }
        acha("emoji que a lista da casa não conhece") { t -> t.codePoints().toArray().firstOrNull { it > 0x1F000 && String(Character.toChars(it)).let { e -> e !in Estilo.EMOJIS && "$e\uFE0F" !in Estilo.EMOJIS } }?.let { String(Character.toChars(it)) } }
        // Android 8 mostra até o Emoji 5.0. Nada de cor de pele, bandeira, nem desenho emendado.
        for (e in Estilo.EMOJIS) assertTrue(e, e.codePointCount(0, e.length) == 1 || (e.codePointCount(0, e.length) == 2 && e.endsWith("\uFE0F")))
        val ate2017 = listOf(0x2600..0x27BF, 0x1F300..0x1F64F, 0x1F680..0x1F6D2, 0x1F6E0..0x1F6F8, 0x1F910..0x1F93E, 0x1F940..0x1F94C, 0x1F950..0x1F96B, 0x1F980..0x1F997, 0x1F9C0..0x1F9C0, 0x1F9D0..0x1F9E6)
        confere("emoji que o Android 8 não mostra", Estilo.EMOJIS.filter { e -> ate2017.none { e.codePointAt(0) in it } })
    }

    /** O texto da mensagem séria não muda: sem emoji antes, sem emoji depois. Aviso leve de "não entendi" mantém os emojis da tela embaixo. */
    @Test fun mensagemSeriaSaiSemEmoji() {
        val t = TextosDaCasa; val tela = telas.getValue("casa marmita CARRINHO 1").texto; assertTrue(tela, Regex(emoji).containsMatchIn(tela))
        val serias = listOf(
            t.PASSOU_MAL, t.ALERGIA, t.PESSOA, t.DESISTI, t.SO_PESSOA, t.PESSOA_ANOTA, t.MIDIA, t.RECADO_OU_ALERGIA, t.SE_FOR_ALERGIA, t.NAO_PARECE_ENDERECO,
            t.APAGAR, t.PIX_A_DEVOLVER, t.CASA_CONFERE_O_PIX, t.cancelado(5), t.esvaziei(null), t.esvaziei(5), t.recado(5), t.recado(null), t.avisei(5), t.pediuParaCancelar(5), t.entregueNaoChegou(5),
            t.atrasado("📦 *Pedido #5*\nEm preparo.\nPassou da hora prevista."), t.imagemDoCancelado(5), t.comprovante(5), t.avisouDoPix(5, false), t.vaiComoRecado("tenho crohn"), t.ERA_RECADO, t.RECADO_CHEIO, t.PARA_CANCELAR,
        )
        val leves = listOf(Avisos.motivo(MotivoRuim.NAO_ENTENDI, Limite(1, 1), ""), TelasDoFechamento.TROCO_RUIM, t.NOME_RUIM, t.NAO_SEI, t.NAO_SEI_ENDERECO)
        confere("séria com emoji, sozinha", serias.map { Estilo.naSaida(it) }.filter { Regex(emoji).containsMatchIn(it) })
        confere("séria com emoji na tela de baixo", serias.map { Estilo.naSaida("$it\n\n$tela") }.filter { Regex(emoji).containsMatchIn(it) })
        confere("o texto sério mudou", serias.filter { "📦" !in it && Estilo.naSaida(it) != it })
        confere("aviso leve raspou o emoji da tela de baixo", leves.filter { Estilo.ehSeria(it) || Estilo.naSaida("$it\n\n$tela") != "$it\n\n$tela" })
        confere("a tela de sempre perdeu o emoji", telas.values.map { it.texto }.filter { !it.contains("recado ou alergia") && !it.startsWith("*Apagar") && Estilo.naSaida(it) != it })
        assertTrue("a pergunta da alergia no pé da tela não é séria", !Estilo.ehSeria("Contém glúten. Tem alergia? Fale com a casa antes de pedir."))
    }

    @Test fun desligadoNosAjustesNaoSaiNenhum() = acha("emoji com o botão desligado", telas.mapValues { TelaDoCliente(Estilo.naSaida(it.value.texto, comEmojis = false)) }) { Regex(emoji).find(it)?.value }

    @Test fun chavePixSozinhaNaLinhaESemEnfeite() {
        val chave = "pix@cantinadavila.exemplo"; val comChave = telas.filter { chave in it.value.texto }; assertTrue(comChave.size > 10)
        acha("chave com enfeite", comChave) { t -> t.lines().filter { chave in it } != listOf(chave) }
    }

    /** "*1*  Texto", com o número em ordem, uma linha vazia antes das escolhas e outra antes do "Voltar" e do menu. */
    @Test fun opcaoNoFormato() {
        val linha = Regex("^\\*(\\d+)(\\)?)\\*  (?:$emoji )?\\S.*$"); val solta = Regex("^\\W{0,2}\\d+\\)? ?[*_]* +\\p{Lu}")
        val erros = telas.filter { it.value.opcoes.isNotEmpty() }.mapNotNull { (nome, t) ->
            val linhas = t.texto.lines(); val daTela = linhas.mapNotNull { l -> linha.find(l)?.let { it.groupValues[1].toInt() } }
            val esperado = (1..t.opcoes.size).toList() + if ("Menu principal" in t.texto) listOf(0) else emptyList()
            val primeira = linhas.indexOfFirst { linha.matches(it) }; val volta = linhas.indexOfFirst { Regex("^\\*\\d+\\)?\\*  (Voltar|Ver mais|Ver carrinho)$").matches(it) }; val menu = linhas.indexOfFirst { it.endsWith("*  Menu principal") }
            val nome1 = t.opcoes.any { it.first().isDigit() }
            when {
                daTela != esperado -> "números $daTela"
                linhas.any { solta.containsMatchIn(it) && !linha.matches(it) } -> "opção no jeito antigo"
                nome1 != linhas.any { Regex("^\\*\\d+\\)\\*").containsMatchIn(it) } -> "o parêntese é só da lista em que um nome começa por número"
                primeira > 0 && linhas[primeira - 1].let { it.isNotEmpty() && !it.startsWith("_") } -> "escolhas coladas no texto"
                menu >= 0 && (if (volta in 0 until menu) volta else menu).let { it > 0 && linhas[it - 1].isNotEmpty() } -> "voltar e menu colados nas escolhas"
                Regex(", (\\+ )?R\\$").containsMatchIn(linhas.filter { linha.matches(it) }.joinToString("\n")) -> "preço sem o ponto"
                else -> null
            }?.let { "$nome: $it\n${t.texto}" }
        }
        confere("opção fora do formato", erros)
    }

    @Test fun negritoEItalicoFechamNaMesmaLinha() = acha("marca aberta") { t ->
        t.lines().firstOrNull { l -> l.count { it == '*' } % 2 != 0 || l.count { it == '_' } % 2 != 0 || Regex("\\* | \\*[ .,]|\\*\\*|__").containsMatchIn(l.replace(Regex("\\*([^*\\s]|[^*\\s][^*]*[^*\\s])\\*"), "x")) }
    }

    /** O nome que a casa ou o cliente escreveu com * ou _ não abre nem fecha negrito. */
    @Test fun nomeComAsteriscoNaoQuebraONegrito() {
        val c = Fechando(marmita().item("marmita") { it.copy(nome = "Mar*mita_ da casa") }).comeca().faz("Mar", "M,", "Frango", "1 2 4")
        val textos = listOf(c.texto, c.faz("Finalizar", "Retirar", "Pix").texto, TextosDaCasa.ola("A*na_"), TextosDaCasa.prazer("*Ana"), TextosDaCasa.boasVindas("_Ze*"), Estilo.titulo("a*b_c"), Estilo.opcao(1, "x_*y"))
        confere("marca sobrando", textos.filter { t -> t.lines().any { l -> l.count { it == '*' } % 2 != 0 || l.count { it == '_' } % 2 != 0 } })
        assertTrue(c.texto, "*1x Marmita da casa M*" in c.texto)
    }

    /** A tela que cresce demais é a que o cliente não lê: o WhatsApp esconde o fim. Contra a mesma tela de antes do estilo, no arquivo ao lado. */
    @Test fun nenhumaTelaCresceuMaisDeSeisLinhas() {
        val antes = javaClass.getResource("/linhas-antes-do-estilo.txt")!!.readText().trim().lines().flatMap { l -> val (nome, linhas) = l.split('|'); linhas.split(' ').mapIndexed { i, n -> "$nome ${i + 1}" to n.toInt() } }.toMap()
        assertEquals("a tela mudou de nome ou de lugar: refaça a conta com a versão de antes", antes.keys, telas.keys)
        confere("cresceu mais de 6 linhas", telas.mapNotNull { (nome, t) -> val a = antes.getValue(nome); val d = t.texto.lines().size; if (d - a > 6) "$nome: de $a para $d\n${t.texto}" else null })
    }

    /** O WhatsApp anuncia foto, áudio e pino com um desenho no começo, e a resposta do robô que começa assim volta lida como fala da casa: ele se cala. */
    @Test fun nenhumaMensagemComecaComoFotoOuLocalizacao() = acha("começa como mídia do WhatsApp") { t -> listOf("📍", "📷", "🎥", "📹", "🎤", "🎵", "🎧", "💟", "📄", "📊", "👤", "🚫", "🎞", "👾").firstOrNull(t::startsWith) }

    /** As telas de verdade não chegam perto, e por isso vai junto a maior lista que o cadastro deixa, com nome de 80 letras, emoji, preço e descrição em cada linha. */
    @Test fun nadaPassaDoLimite() {
        val enormes = listOf(20, MAX_SABORES).associate { n ->
            "lista de $n" to TelaDoCliente(texto(Fala(listOf("Acabou agora: Coca."), "Bebidas", emptyList(), (1..n).map { OpcaoDaFala("${"Bebida $it de nome comprido".padEnd(80, 'o')}, R$ 112,00\n${"feita na hora ".repeat(6)}", temDescricao = true, emoji = Estilo.CARDAPIO) }, emoji = Estilo.CARDAPIO)))
        }
        acha("acima de $MAX_MENSAGEM", telas + enormes) { if (it.length > MAX_MENSAGEM) it.length else null }
        for ((nome, t) in enormes) assertTrue("$nome: ${t.texto}", t.texto.contains("*20*  ") && t.texto.endsWith("*0*  Menu principal"))
    }

    /** O tipo do produto não é gravado: o emoji sai do nome da categoria, herda do cardápio pai nos genéricos ou vira 🍽️ nas misturas; e na lista nada fica sem emoji. */
    @Test fun emojiDaCategoria() {
        val certos = mapOf(
            // As 9 categorias do print real do WhatsApp
            "Sushi e comida japonesa" to "🍣", "Marmitas e pratos" to "🍱", "Hambúrgueres e lanches" to "🍔", "Pastéis, esfirras e salgados" to "🥟",
            "Churrasco e espetinhos" to "🍖", "Açaí e sorvetes" to "🍨", "Doces e bolos" to "🍰", "Pizzas" to "🍕", "Bebidas" to "🥤",
            // Os 15+ modelos de Modelos.kt e suas variações
            "Marmita" to "🍱", "Marmitas" to "🍱", "Marmitex" to "🍱", "Prato pronto" to "🍱", "Pratos" to "🍱", "Refeições" to "🍱",
            "Macarrão" to "🍝", "Lasanha" to "🍝", "Espetinho e churrasco" to "🍖", "Churrasco" to "🍖", "Espetinhos" to "🍖", "Carne por peso" to "🍖",
            "Sushi" to "🍣", "Comida japonesa" to "🍣", "Combinados" to "🍣", "Temakis" to "🍣", "Pizza" to "🍕", "Mini pizzas" to "🍕", "Pizzas doces" to "🍕",
            "Hambúrguer e lanche" to "🍔", "Hambúrgueres" to "🍔", "Burgers" to "🍔", "Lanches" to "🍔",
            "Pastel" to "🥟", "Pastéis" to "🥟", "Esfirra" to "🥟", "Esfirras" to "🥟", "Salgados" to "🥟", "Cento de salgados" to "🥟",
            "Cachorro-quente" to "🌭", "Hot dog" to "🌭", "Açaí" to "🍨", "Sorvete" to "🍨", "Sorvetes" to "🍨",
            "Doces" to "🍰", "Sobremesas" to "🍰", "Bolos" to "🍰", "Tortas" to "🍰",
            "Refrigerantes" to "🥤", "Sucos" to "🥤", "Bebida e refrigerante" to "🥤",
            "Cervejas" to "🍺", "Vinhos" to "🍷", "Cafés" to "☕", "Batatas" to "🍟", "Porções" to "🍟", "Saladas" to "🥗", "Sopas" to "🍲",
            // Misturas de grupos diferentes, novidades e novos pratos
            "Pizzas e bebidas" to "🍽️", "Destilados e Combos" to "🍽️", "Marmitas, pizzas" to "🍽️", "Pizzas/Esfirras" to "🍽️", "Doces e bebidas" to "🍽️",
            "Lanches e porções" to "🍽️", "Bebidas e comida" to "🍽️", "Comida e bebidas" to "🍽️", "Doces e salgadas" to "🍽️", "Açaí e sorvetes" to "🍨",
            "Combos" to "🍽️", "Combo pizza" to "🍽️", "Outro" to "🍽️", "Itens" to "🍽️", "Tradicionais" to "🍽️", "Casa" to "🍽️", "Opções" to "🍽️",
            "Promoções" to "🔥", "Promoção da pizza" to "🔥", "Especiais" to "🔥",
            "X-burger" to "🍔", "X-salada" to "🍔", "X-tudo" to "🍔", "X-bacon" to "🍔", "X-salada e X-bacon" to "🍔", "Refrigerante 1,5L" to "🥤",
            "Frango" to "🍗", "Peixes" to "🐟", "Camarão" to "🍤", "Tapiocas" to "🌮", "Padaria" to "🥖", "Pães" to "🥖", "Queijos" to "🧀", "Risotos" to "🍛", "Strogonoff" to "🍛",
            // Sem palavra de prato: ficam sem emoji sozinhos, e herdam/usam 🍽️ na lista
            "Peças avulsas" to null, "Caixas" to null, "Cremes" to null, "Naturais" to null, "X" to null, "" to null, "Comida" to null, "Pizzaria" to null, "Da Vovó" to null, "Linha do Chef" to null,
        )
        confere("emoji da categoria", certos.mapNotNull { (nome, e) -> Estilo.daCategoria(nome).let { if (it == e) null else "$nome: esperado $e, saiu $it" } })
        confere("modelo sem emoji", MODELOS.filter { Estilo.daCategoria(it.nome) == null }.map { it.nome })
        val subcategoriasSemEmoji = MODELOS.flatMap { m ->
            var n = 0; val casa = montar(setOf(m.id)) { "id${n++}" }
            val cardapios = casa.cardapios.associate { it.id to it.nome }
            casa.categorias.filter { Estilo.daCategoria(it.nome, cardapios[it.cardapioId]) == null }.map { "${m.id}/${it.nome}" }
        }
        confere("subcategoria de modelo sem emoji", subcategoriasSemEmoji)
        confere("tipo de produto sem emoji em daCategoria", TipoDeProduto.entries.filter { Estilo.daCategoria(it.categoria, "Pizzas") == null }.map { "${it.name}/${it.categoria}" })
        assertEquals("doces no cardápio de pizzas", "🍕", Estilo.daCategoria("Doces", "Pizzas")); assertEquals("🍰", Estilo.daCategoria("Doces", "Sobremesas"))
        assertEquals("🍣", Estilo.daCategoria("Peças avulsas", "Comida japonesa")); assertEquals("🍰", Estilo.daCategoria("Caixas", "Doces e bolos"))
        assertEquals("🍕", Estilo.daCategoria("Tradicionais", "Pizzas")); assertEquals("🍕", Estilo.daCategoria("Especiais", "Pizzas"))
        assertEquals("🥤", Estilo.daCategoria("Mais opções", "Bebidas")); assertEquals("🍖", Estilo.daCategoria("Por tamanho", "Churrasco"))
        assertEquals("🍽️", Estilo.daCategoria("Combos", "Hambúrgueres e lanches")); assertEquals("🍔", Estilo.daCategoria("Da Vovó", "Hambúrgueres e lanches"))
        assertEquals("🔥", Estilo.daCategoria("Especiais", "Linha do Chef")); assertNull(Estilo.daCategoria("Linha do Chef"))
        assertEquals("🍰", Estilo.daCategoria("Doces", "Pizzas e bebidas"))
        assertEquals("🔥", Estilo.daCategoria("Especiais", "Pizzas e Pratos"))
        assertEquals("🍕", Estilo.daCategoria("Brotos", "Pizzas e bebidas"))
        assertEquals("🍰", Estilo.daCategoria("Doces", "Outro"))
        assertEquals("🍕", Estilo.daCategoria("Casa", "Pizzas"))
        assertEquals("🍕", Estilo.daCategoria("Opções", "Pizzas"))
        assertEquals("🍽️", Estilo.daCategoria("Doces e salgadas", "Pizzas"))
        assertEquals("🍨", Estilo.daCategoria("Cremes", "Sorvetes"))
        assertEquals("🥤", Estilo.daCategoria("Naturais", "Sucos"))
        assertTrue(pareceLinhaDeOpcao("2 🍽 Combos"))
        assertTrue(pareceLinhaDeOpcao("2 🍽️ Combos"))
        assertEquals("chaves duplicadas em PRATO", emptyList<String>(), Estilo.PRATO_DUPLICADOS)
        assertTrue(telas.getValue("casa marmita MUDAR 1").texto.startsWith("🔁 *O que quer mudar?*"))
    }

    /** Reproduz o print real do WhatsApp (com "Combos" dentro de "Hambúrgueres e lanches") e garante 100% dos cardápios e categorias com emoji na lista. */
    @Test fun printDoDonoTodasAsOpcoesDeCardapioECategoriaComEmoji() {
        val hamburgueres = Cardapio("h", "Hambúrgueres e lanches", ordem = 0)
        val catsH = listOf("Hambúrgueres", "Combos", "Cachorro-quente", "Porções", "Da Vovó")
            .mapIndexed { i, nome -> Categoria("ch$i", hamburgueres.id, nome, ordem = i) }
        val inventado = Cardapio("inv", "Linha do Chef", ordem = 1)
        val catInv = listOf(Categoria("ci0", inventado.id, "Especialidade", ordem = 0), Categoria("ci1", inventado.id, "Outro jeito", ordem = 1))
        val especial = Cardapio("esp", "Especial do Zé", ordem = 2)
        val catEsp = listOf(Categoria("ce0", especial.id, "Combos", ordem = 0), Categoria("ce1", especial.id, "Da casa", ordem = 1))
        val comEmoji = Cardapio("piz", "🍕 Pizzas", ordem = 3)
        val catEmoji = listOf(Categoria("cp0", comEmoji.id, "🍕 Pizzas", ordem = 0), Categoria("cp1", comEmoji.id, "Tradicionais", ordem = 1))

        val todasCats = catsH + catInv + catEsp + catEmoji
        val itens = todasCats.mapIndexed { i, cat -> Item("it$i", cat.id, "Item $i", precoCents = 1_500L, ordem = 0) }
        val casa = CardapioDaCasa(listOf(hamburgueres, inventado, especial, comEmoji), todasCats, itens)

        val inicio = Fechando(casa).comeca()
        assertTrue(
            inicio.texto,
            listOf("*1*  🍔 Hambúrgueres e lanches", "*2*  🍽️ Linha do Chef", "*3*  🔥 Especial do Zé", "*4*  🍕 Pizzas").all { it in inicio.texto },
        )
        for (i in 1..4) {
            val linha = inicio.texto.lines().first { it.startsWith("*$i*  ") }
            assertEquals(linha, i, copiaDaTela(inicio.p, linha, null, inicio.loja))
        }
        assertFalse("comEmojis = false tira emojis da lista", Regex(emoji).containsMatchIn(Estilo.naSaida(inicio.texto, comEmojis = false)))

        val subH = Fechando(casa).comeca().diz("1")
        assertTrue(
            subH.texto,
            subH.texto.contains("*1*  🍔 Hambúrgueres\n*2*  🍽️ Combos\n*3*  🌭 Cachorro-quente\n*4*  🍟 Porções\n*5*  🍔 Da Vovó"),
        )
        for (i in 1..5) {
            val linha = subH.texto.lines().first { it.startsWith("*$i*  ") }
            assertEquals(linha, i, copiaDaTela(subH.p, linha, null, subH.loja))
        }

        val subInv = Fechando(casa).comeca().diz("2")
        assertTrue(subInv.texto, subInv.texto.startsWith("🍽️ *Linha do Chef*\n\n*1*  🍽️ Especialidade\n*2*  🍽️ Outro jeito"))
        val casaQuantas = CardapioDaCasa(
            listOf(inventado),
            listOf(catInv[0].copy(variosDeUmaVez = true)),
            listOf(Item("iq0", catInv[0].id, "Prato da casa", precoCents = 2_000L)),
        )
        val quantasInv = Fechando(casaQuantas).comeca().diz("1")
        assertTrue("QUANTAS sem emoji da categoria usa 🍽️:\n${quantasInv.texto}", quantasInv.texto.startsWith("🍽️ *Prato da casa: quantas unidades?*"))
        val casaComoQuer = CardapioDaCasa(
            listOf(inventado),
            listOf(catInv[0]),
            listOf(Item("iq", catInv[0].id, "Prato da casa", precoCents = 2_000L, retiraveis = listOf(Ingrediente("ing1", "Cebola")))),
        )
        val comoQuerInv = Fechando(casaComoQuer).comeca().diz("1")
        assertTrue("COMO_QUER sem emoji da categoria usa 🍽️:\n${comoQuerInv.texto}", comoQuerInv.texto.startsWith("🍽️ *Prato da casa"))
        val tirarInv = Fechando(casaComoQuer).comeca().faz("1", "2")
        assertTrue("INGREDIENTES sem emoji da categoria usa 🍽️:\n${tirarInv.texto}", tirarInv.texto.startsWith("🍽️ *O que quer tirar?*"))

        val subEmoji = Fechando(casa).comeca().diz("4")
        assertTrue(subEmoji.texto, subEmoji.texto.startsWith("*🍕 Pizzas*\n\n*1*  🍕 Pizzas\n*2*  🍕 Tradicionais"))
        assertFalse("não duplica emoji em nome que já tem emoji:\n${subEmoji.texto}", "🍕 🍕" in subEmoji.texto)

        // ZERO TipoDeProduto e ZERO modelo (inclusive "outro") fica sem emoji na lista entrada().
        val tiposCats = TipoDeProduto.entries.mapIndexed { i, t -> Categoria("tc$i", "m", t.categoria, ordem = i) }
        val casaTipos = CardapioDaCasa(
            listOf(Cardapio("m", "Linha do Chef")),
            tiposCats,
            tiposCats.mapIndexed { i, cat -> Item("ti$i", cat.id, "Prato $i", precoCents = 1_000L) },
        )
        val listaTipos = Fechando(casaTipos).comeca()
        val linhaOpcao = Regex("^\\*(\\d+)\\*  ($emoji) \\S.*$")
        val linhasTipos = listaTipos.texto.lines().filter {
            Regex("^\\*\\d+\\*  ").containsMatchIn(it) && !it.endsWith("Menu principal")
        }
        assertEquals(tiposCats.size, linhasTipos.size)
        confere("TipoDeProduto sem emoji na lista", linhasTipos.filter { !linhaOpcao.matches(it) })

        val comTodosModelos = montar(MODELOS.map { it.id }.toSet()) { "m-${java.util.UUID.randomUUID()}" }.let { base ->
            val existentes = base.itens.map { it.categoriaId }.toSet()
            val extras = base.categorias.filter { it.id !in existentes }.mapIndexed { i, c -> Item("ex$i", c.id, "Item $i", precoCents = 1_000L) }
            base.copy(itens = (base.itens + extras).map { it.copy(precoCents = it.precoCents ?: 1_000L) }).comTodosOsPrecos()
        }
        val p1 = Fechando(comTodosModelos).comeca()
        val p2 = Fechando(comTodosModelos).comeca().diz("11") // Ver mais
        val linhasModelos = (p1.texto.lines() + p2.texto.lines()).filter {
            Regex("^\\*\\d+\\*  ").containsMatchIn(it) &&
                !it.endsWith("Menu principal") && !it.endsWith("Ver mais") && !it.endsWith("Ver os anteriores")
        }
        confere("Modelo sem emoji na lista", linhasModelos.filter { !linhaOpcao.matches(it) })
    }

    // ---- A linha copiada de volta

    /** O cliente copia a linha da opção, com o enfeite, sem ele, ou só o nome com o emoji, e manda: vale o número dela. */
    @Test fun aLinhaCopiadaDeCadaOpcaoVale() {
        val erros = ArrayList<String>(); var linhas = 0; var digitadas = 0
        for ((nome, t) in telas) {
            val c = t.pedido ?: continue; if (t.opcoes.isEmpty()) continue
            val naTela = Regex("^\\*(\\d+)\\)?\\*  .+$")
            fun le(copia: String) = copiaDaTela(t.estado!!, copia, t.habitual, c.loja)
            // Com os emojis e com eles desligados, é a mesma tela.
            for (tela in listOf(t.texto, Estilo.naSaida(t.texto, comEmojis = false)).map { it.lines() }) tela.forEachIndexed { i, l ->
                val n = naTela.find(l)?.groupValues?.get(1)?.toInt() ?: return@forEachIndexed
                val inteira = (listOf(l) + tela.drop(i + 1).takeWhile { it.startsWith("_") }).joinToString("\n")
                for (copia in listOf(l, inteira, l.replace("*", ""), inteira.replace("*", "").replace("_", ""), "  $l ").distinct()) { linhas++; val lido = le(copia); if (lido != n) erros += "$nome: \"$copia\" lido como $lido" }
            }
            // E o que o cliente digita, com número, nome e um carinho, nunca é cópia.
            if (t.estado!!.parte == Parte.MONTANDO) t.estado.montagem.mostrados.forEachIndexed { i, token ->
                if (':' !in token) return@forEachIndexed
                val dito = "${i + 1} ${t.opcoes[i].lines().first().substringBefore(", R$").substringBefore(", + R$").removeSuffix(" ✓")}"
                for (f in listOf(dito, "$dito 😊", "$dito 🥤", "$dito🍕", "🍕 $dito", "🍕$dito", "*$dito*", "$dito R$ 10", "${dito.lowercase()} 😊")) { digitadas++; le(f)?.let { erros += "$nome: digitou \"$f\", lido como $it" } }
            }
        }
        confere("linha copiada", erros); assertTrue("$linhas $digitadas", linhas > 6_000 && digitadas > 3_000)
    }

    @Test fun aCopiaSoValeQuandoNumeroETextoSaoDaMesmaOpcao() {
        val categorias = listOf("Marmitas", "Pizzas", "Bebidas")
        for ((escrito, n) in listOf("1 Marmitas" to 1, "1. marmitas" to 1, "*2*  🍕 Pizzas" to 2, "🍕 Pizzas" to 2, "*3*" to 3, "0 Menu principal" to 0, "*0*  Menu principal" to 0, "0) menu principal" to 0))
            assertEquals(escrito, n, numeroDaCopia(escrito, categorias))
        for (escrito in listOf("2 Marmitas", "1 marmita de frango", "Marmitas", "1", "4 Pizzas", "quero 1 Marmitas", "*9*", "1 Marmitas 2 Pizzas", "")) assertNull(escrito, numeroDaCopia(escrito, categorias))
        val itens = listOf("Água, R$ 4,00", "Coca-Cola, R$ 6,00\nLata gelada")
        fun naLista(escrito: String, lista: List<String>, marca: String = "", emoji: String? = null) = numeroDaCopia(escrito, lista) { Estilo.opcao(it + 1, lista[it], emoji, marca).lines() }
        for (f in listOf("2 Coca-Cola", "2 coca-cola, R$ 9,00", "2 Coca-Cola, R$ 6,00", "2 Coca-Cola 😊", "2 Coca-Cola 🥤", "🥤 2 Coca-Cola", "*2 Coca-Cola*", "2 Coca-Cola · R$ 9,00", "1 Água", "1 água 😊")) assertNull(f, naLista(f, itens))
        for (copia in listOf("*2*  Coca-Cola · R$ 6,00", "2 Coca-Cola · R$ 6,00", "Coca-Cola · R$ 6,00", "*2*  Coca-Cola · R$ 6,00\n_Lata gelada_", "2  Coca-Cola · R$ 6,00\nLata gelada")) assertEquals(copia, 2, naLista(copia, itens))
        // Sem emoji nem preço, só o negrito do número ou os dois espaços do robô provam a cópia.
        for (copia in listOf("*2*  Filé", "*2* Filé", "2  Filé")) assertEquals(copia, 2, naLista(copia, listOf("Frango", "Filé")))
        for (f in listOf("2 Filé", "2  Filé 😊", "2  filé", "*2 Filé*")) assertNull(f, naLista(f, listOf("Frango", "Filé")))
        assertEquals(2, naLista("2 🥤 Bebidas", listOf("Pizzas", "Bebidas"), emoji = "🥤")); assertNull(naLista("2 Bebidas 🥤", listOf("Pizzas", "Bebidas"), emoji = "🥤")); assertEquals("com os emojis desligados", 2, naLista("2  Bebidas", listOf("Pizzas", "Bebidas"), emoji = "🥤"))
        // O nome que começa por número: "1) 10 mini coxinhas" não pode virar dez, nem onze.
        val coxinhas = listOf("10 mini coxinhas, R$ 12,00", "25 mini coxinhas, R$ 25,00")
        assertEquals(1, naLista("*1)*  10 mini coxinhas · R$ 12,00", coxinhas, ")")); assertEquals(2, naLista("2) 25 mini coxinhas · R$ 25,00", coxinhas, ")")); assertNull(naLista("10 mini coxinhas", coxinhas, ")"))
    }

    /** "2 bebidas", com Bebidas no 2, pode ser duas bebidas: escolher calado faria o cliente achar que anotou as duas. O mesmo em toda linha que sai do cardápio. */
    @Test fun numeroENomeDoCardapioPodeSerQuantidade() {
        val umaCarta = CardapioDaCasa(
            listOf(Cardapio("c", "Comida")), listOf("Pizzas", "Marmitas", "Bebidas").mapIndexed { i, n -> Categoria("cat$i", "c", n, ordem = i) },
            (0..2).flatMap { c -> (1..2).map { Item("i$c$it", "cat$c", "Prato $c$it", precoCents = 1_000L * it) } },
        )
        val tipos = LinkedHashSet<String>()
        for ((carta, falas) in listOf(umaCarta to listOf("2 marmitas", "3 bebidas"), marmita().comBebidas() to listOf("2 bebidas"))) {
            val c = Fechando(carta).comeca(); tipos += c.p.montagem.mostrados.map { it.substringBefore(':') }
            for (f in falas) assertNull(f, copiaDaTela(c.p, f, null, c.loja))
            for (l in c.texto.lines().filter { it.startsWith("*2*") }) assertEquals(l, 2, copiaDaTela(c.p, l, null, c.loja))
        }
        assertTrue("$tipos", tipos.containsAll(listOf("categoria", "cardapio")))
        var vistas = 0
        confere("número e nome do cardápio lidos como cópia", telas.values.filter { it.estado?.parte == Parte.MONTANDO }.flatMap { t ->
            t.estado!!.montagem.mostrados.mapIndexedNotNull { i, token ->
                val dito = "${i + 1} ${t.opcoes.getOrNull(i)?.lines()?.first()}"
                if (i == 0 || ':' !in token || "R$" in dito) null else { vistas++; copiaDaTela(t.estado, dito, t.habitual, t.pedido!!.loja)?.let { "$token: $dito" } }
            }
        }); assertTrue("$vistas", vistas > 100)
    }

    /** A casa que já pôs emoji no nome não ganha outro, nem na opção nem no título, e a linha copiada continua valendo. */
    @Test fun nomeComEmojiNaoGanhaOutro() {
        val base = pizza().comBebidas()
        val casa = base.copy(
            cardapios = base.cardapios.map { if (it.id == "beb") it.copy(nome = "Bebidas 🥤") else it.copy(nome = "🍕 Pizzas") }, categorias = base.categorias.map { if (it.id == "bebidas") it.copy(nome = "Bebidas 🥤") else it.copy(nome = "🍕 Pizzas") } + Categoria("past", "beb", "🥟 Pastéis") + Categoria("esfs", base.categorias.first().cardapioId, "Esfirras", ordem = 5),
            itens = base.itens.map { it.copy(nome = if (it.categoriaId == "bebidas") "🍺 ${it.nome}" else "Pizza 🍕") } + listOf(Item("esf", "esfs", "Esfirra", precoCents = 700), Item("p1", "past", "Pastel de queijo 🧀", precoCents = 900), Item("p2", "past", "🥟 Pastel de carne", precoCents = 900)),
        )
        val desenho = Regex("[\\x{1F000}-\\x{1FAFF}\\u2600-\\u26FF]"); val erros = ArrayList<String>(); val tudo = StringBuilder()
        for (caminho in listOf(listOf(), listOf("1"), listOf("1", "2"), listOf("3"), listOf("3", "1"), listOf("3", "2"), listOf("3", "1", "1"))) {
            val c = Fechando(casa).comeca(); caminho.forEach { c.diz(it) }; tudo.append(c.texto).append('\n')
            for (l in c.texto.lines()) if (desenho.findAll(l).count() > 1) erros += "dois em \"$l\""
            c.p.montagem.mostrados.indices.forEach { i -> c.texto.lines().filter { it.startsWith("*${i + 1}*") }.forEach { l -> copiaDaTela(c.p, l, null, c.loja).let { if (it != i + 1) erros += "\"$l\" lido como $it" } } }
        }
        confere("nome com emoji", erros + listOf("*1*  🍕 Pizzas", "Bebidas 🥤", "🥟 Pastéis").filter { it !in tudo }.map { "não apareceu: $it\n$tudo" })
    }

    /** Sem o 📍, só o endereço numa linha não diz o que é. */
    @Test fun oResumoDizEntregaComOuSemEmoji() {
        val t = telas.getValue("casa marmita RESUMO 1").texto
        assertTrue(t, "\n📍 Entrega: Rua das Flores, 120, portão azul, Centro\n" in t); assertTrue("\nEntrega: Rua das Flores, 120, portão azul, Centro\n" in Estilo.naSaida(t, comEmojis = false))
    }

    @Test fun oMenuEApagarTambemAceitamACopia() {
        for ((nome, ler) in mapOf<String, (String) -> Int?>("menu 1" to TextosDaCasa::copiaDoMenu, "apagar 1" to TextosDaCasa::copiaDeApagar)) for (l in telas.getValue(nome).texto.lines()) {
            val n = Regex("^\\*(\\d)\\*").find(l)?.groupValues?.get(1)?.toInt() ?: continue
            assertEquals(l, n, ler(l)); assertEquals(l, n, ler(l.replace("*", ""))); assertEquals(l, n, ler("$n ${Estilo.semEnfeite(l).drop(2)}"))
        }
    }

    /** O que já foi enviado pela versão de antes, na hora da atualização, continua sendo o menu. */
    @Test fun oMenuDaVersaoDeAntesContinuaSendoMenu() {
        val menu = "1 Fazer pedido\n2 Repetir o último\n3 Meu pedido\n4 Falar com a casa\n5 Apagar meus dados"
        for (m in listOf(menu, "Olá, Ana!\n$menu", "Olá, Ana!\nOs itens que você escolheu estão guardados: mande 1 para continuar.\n$menu", TextosDaCasa.menu("Ana"), TextosDaCasa.menu("Ana", guardado = true), Estilo.semEmoji(TextosDaCasa.menu("Ana")))) { assertTrue(m, TextosDaCasa.soMenu(m)); assertTrue(m, TextosDaCasa.trazOMenu(m)) }
        for (m in listOf("Pronto, cancelei.\n\n$menu", TextosDaCasa.menu("Ana", listOf("Pronto, cancelei.")))) { assertTrue(m, !TextosDaCasa.soMenu(m)); assertTrue(m, TextosDaCasa.trazOMenu(m)) }
        assertEquals(TextosDaCasa.menu("Ana").substringAfter("\n\n"), TextosDaCasa.semOla(TextosDaCasa.menu("Ana"), "Ana"))
    }

    /** Grupos de sabores (Tradicionais, Especiais, Premium, Doces) têm uma linha em branco entre eles e antes das ações finais, e o próximo grupo não gruda em linhasEscritas. */
    @Test fun gruposSeparadosPorLinhaEmBrancoENaoGrudamNaOpcaoAnterior() {
        val cardapio = pizza()
            .opcao("sab.calabresa") { it.copy(grupo = "Tradicionais", ordem = 0) }
            .opcao("sab.portuguesa") { it.copy(grupo = "Especiais", ordem = 1) }
            .opcao("sab.frangoc") { it.copy(grupo = "Premium", ordem = 2) }
            .opcao("sab.dacasa") { it.copy(grupo = "Doces", ordem = 3) }
        val c = Conversa(cardapio).comeca().dizTudo("1", "2").diz("1")
        assertTrue(
            c.texto,
            c.texto.contains(
                "*1*  Calabresa · R$ 48,00 ✓\n\n" +
                    "_Especiais_\n*2*  Portuguesa · R$ 56,00\n\n" +
                    "_Premium_\n*3*  Frango com catupiry · R$ 54,00\n\n" +
                    "_Doces_\n*4*  Da casa · R$ 70,00 (só sozinho)\n\n" +
                    "*5*  Pronto, pode seguir\n*6*  Escolher de novo",
            ),
        )
        assertTrue("sem linha em branco extra antes do primeiro grupo:\n${c.texto}", "*Pode escolher mais 1 sabor*\n\n_Tradicionais_\n*1*  " in c.texto)
        val escritas = linhasEscritas(c.fala)
        assertEquals(listOf("*1*  Calabresa · R$ 48,00 ✓"), escritas[1])
        assertEquals(listOf("*2*  Portuguesa · R$ 56,00"), escritas[2])
        assertEquals(listOf("*3*  Frango com catupiry · R$ 54,00"), escritas[3])
        assertEquals(listOf("*4*  Da casa · R$ 70,00 (só sozinho)"), escritas[4])

        val semGrupo = texto(Fala(titulo = "Escolha", opcoes = listOf(OpcaoDaFala("Um"), OpcaoDaFala("Dois"))))
        assertEquals("*Escolha*\n\n*1*  Um\n*2*  Dois\n\n*0*  Menu principal", semGrupo)
    }

    /** Carrinho, resumo e "O que quer mudar?" trazem emoji em todas as opções de ação, e desligar ou copiar continua funcionando. */
    @Test fun opcoesDeAcaoNoCarrinhoEResumoComEmoji() {
        val carrinho = marmitaPronta()
        assertTrue(
            carrinho.texto,
            carrinho.texto.contains(
                "*1*  ✅ Finalizar pedido\n*2*  ➕ Pedir mais\n*3*  🔢 Mudar quantidade\n*4*  🗑️ Tirar um item\n*5*  🔁 Repetir com mudança\n\n*0*  Menu principal",
            ),
        )
        assertEquals(3, copiaDaTela(carrinho.p, "*3*  🔢 Mudar quantidade", carrinho.habitual, carrinho.loja))
        assertEquals(4, copiaDaTela(carrinho.p, "*4*  🗑️ Tirar um item", carrinho.habitual, carrinho.loja))
        assertEquals(5, copiaDaTela(carrinho.p, "*5*  🔁 Repetir com mudança", carrinho.habitual, carrinho.loja))
        assertTrue(pareceLinhaDeOpcao("3 🔢 Mudar quantidade"))
        assertTrue(pareceLinhaDeOpcao("4 🗑️ Tirar um item"))
        assertFalse("🔢" in Estilo.semEmoji(carrinho.texto))
        assertFalse("🗑️" in Estilo.naSaida(carrinho.texto, comEmojis = false))

        val comIngrediente = Fechando(marmita()).comeca().faz("Marmita", "M,", "Bife", "1 2 4")
        assertTrue(
            comIngrediente.texto,
            comIngrediente.texto.contains(
                "*1*  ✅ Finalizar pedido\n*2*  ➕ Pedir mais\n*3*  🔢 Mudar quantidade\n*4*  🗑️ Tirar um item\n*5*  ➖ Tirar ingrediente\n*6*  🔁 Repetir com mudança\n\n*0*  Menu principal",
            ),
        )
        assertEquals(5, copiaDaTela(comIngrediente.p, "*5*  ➖ Tirar ingrediente", comIngrediente.habitual, comIngrediente.loja))
        assertTrue(pareceLinhaDeOpcao("5 ➖ Tirar ingrediente"))
        assertFalse("➖" in Estilo.semEmoji(comIngrediente.texto))
        assertFalse("➖" in Estilo.naSaida(comIngrediente.texto, comEmojis = false))

        val comoQuer = Conversa(hamburguer()).comeca().escolhe("X-salada")
        assertTrue(comoQuer.texto, "\n*4*  Tirar ingrediente\n" in comoQuer.texto)
        assertFalse(comoQuer.texto, "➖" in comoQuer.texto)

        val resumo = noResumo()
        assertTrue(
            resumo.texto,
            resumo.texto.contains(
                "*1*  ✅ Confirmar pedido\n*2*  📝 Escrever uma observação\n*3*  ✏️ Mudar o pedido\n*4*  🔁 Mudar entrega ou pagamento\n\n*0*  Menu principal",
            ),
        )
        assertEquals(3, copiaDaTela(resumo.p, "*3*  ✏️ Mudar o pedido", resumo.habitual, resumo.loja))
        assertEquals(4, copiaDaTela(resumo.p, "*4*  🔁 Mudar entrega ou pagamento", resumo.habitual, resumo.loja))

        val soRetira = marmitaPronta().casa { it.copy(entrega = null) }.faz("Finalizar", "Pix")
        assertTrue(soRetira.texto, "*4*  💳 Mudar pagamento" in soRetira.texto)
        assertEquals(4, copiaDaTela(soRetira.p, "*4*  💳 Mudar pagamento", soRetira.habitual, soRetira.loja))

        val soPix = marmitaPronta().casa { it.copy(pagamentos = setOf(Pagamento.PIX)) }.faz("Finalizar", "Retirar")
        assertTrue(soPix.texto, "*4*  🛵 Mudar entrega" in soPix.texto)
        assertEquals(4, copiaDaTela(soPix.p, "*4*  🛵 Mudar entrega", soPix.habitual, soPix.loja))

        val mudar = resumo.faz("Mudar entrega ou pagamento")
        assertTrue(mudar.texto, "*1*  🛵 Entrega ou retirada\n*2*  💳 Pagamento\n\n*3*  Voltar" in mudar.texto)
        assertEquals(1, copiaDaTela(mudar.p, "*1*  🛵 Entrega ou retirada", mudar.habitual, mudar.loja))
        assertEquals(2, copiaDaTela(mudar.p, "*2*  💳 Pagamento", mudar.habitual, mudar.loja))
    }
}
