package com.barberflow.app.cardapio

/** Os grupos da tela "O que sua casa vende?". */
enum class GrupoModelo { REFEICAO, LANCHE, DOCE_E_GELADO, MAIS }

data class Modelo(val id: String, val nome: String, val grupo: GrupoModelo)

/** Os modelos fechados pelo dono em 22/12/2026, na ordem da tela: os 15 da lista e o macarrão, pedido por ele no mesmo dia. */
val MODELOS: List<Modelo> = listOf(
    Modelo("marmita", "Marmita", GrupoModelo.REFEICAO),
    Modelo("macarrao", "Macarrão", GrupoModelo.REFEICAO),
    Modelo("prato", "Prato pronto", GrupoModelo.REFEICAO),
    Modelo("churrasco", "Espetinho e churrasco", GrupoModelo.REFEICAO),
    Modelo("japonesa", "Sushi e comida japonesa", GrupoModelo.REFEICAO),
    Modelo("pizza", "Pizza", GrupoModelo.LANCHE),
    Modelo("hamburguer", "Hambúrguer e lanche", GrupoModelo.LANCHE),
    Modelo("pastel", "Pastel", GrupoModelo.LANCHE),
    Modelo("esfirra", "Esfirra", GrupoModelo.LANCHE),
    Modelo("cachorro", "Cachorro-quente", GrupoModelo.LANCHE),
    Modelo("salgados", "Salgados", GrupoModelo.LANCHE),
    Modelo("acai", "Açaí", GrupoModelo.DOCE_E_GELADO),
    Modelo("sorvete", "Sorvete", GrupoModelo.DOCE_E_GELADO),
    Modelo("doces", "Doces e bolos", GrupoModelo.DOCE_E_GELADO),
    Modelo("bebidas", "Bebidas", GrupoModelo.MAIS),
    Modelo("outro", "Outro", GrupoModelo.MAIS),
)

/**
 * O cardápio inicial da casa, com nomes de exemplo e NENHUM preço: nada aparece para o cliente antes de a casa preencher.
 * O que não tem custo (o arroz da marmita) já vem com R$ 0,00; adicional pago vem vazio, e por isso também não aparece.
 * A casa muda tudo depois. Marcou só bebidas: elas viram o cardápio que abre a casa, senão o robô nunca teria o que mostrar.
 */
fun montar(ids: Set<String>, novoId: () -> String): CardapioDaCasa {
    val m = Montador(novoId)
    MODELOS.filter { it.id in ids }.forEach { m.modelo(it.id) }
    return m.pronto()
}

/** "+ Adicionar": soma os modelos à casa que já existe. Com um cardápio principal na casa, Bebidas continua acompanhando os outros. */
fun CardapioDaCasa.comModelos(ids: Set<String>, novoId: () -> String): CardapioDaCasa {
    val m = Montador(novoId)
    MODELOS.filter { it.id in ids }.forEach { m.modelo(it.id) }
    return juntar(m.pronto(jaTemPrincipal = cardapios.any { it.ativo && it.tipo == TipoCardapio.PRINCIPAL }))
}

internal class Montador(private val novoId: () -> String) {
    private val cardapios = mutableListOf<Cardapio>()
    private val categorias = mutableListOf<Categoria>()
    private val itens = mutableListOf<Item>()
    private val etapas = mutableListOf<Etapa>()
    private val opcoes = mutableListOf<OpcaoDaEtapa>()
    private val lista = mutableListOf<OpcaoDaCasa>()
    private val compartilhadas = mutableMapOf<String, String>()

    fun pronto(jaTemPrincipal: Boolean = false): CardapioDaCasa {
        if (!jaTemPrincipal && cardapios.isNotEmpty() && cardapios.none { it.tipo == TipoCardapio.PRINCIPAL }) cardapios[0] = cardapios[0].copy(tipo = TipoCardapio.PRINCIPAL)
        return CardapioDaCasa(cardapios, categorias, itens, etapas, opcoes, lista)
    }

    private fun cardapio(nome: String, tipo: TipoCardapio = TipoCardapio.PRINCIPAL): String =
        novoId().also { cardapios += Cardapio(it, nome, tipo, ordem = cardapios.size) }

    private fun categoria(cardapioId: String, nome: String): String =
        novoId().also { categorias += Categoria(it, cardapioId, nome, ordem = categorias.size) }

    /** Categoria "vários de uma vez", com itens simples. */
    private fun varios(cardapioId: String, nome: String, vararg nomes: String): String = novoId().also { id ->
        categorias += Categoria(id, cardapioId, nome, variosDeUmaVez = true, ordem = categorias.size)
        nomes.forEach { item(id, it) }
    }

    private fun item(
        categoriaId: String,
        nome: String,
        preco: OndeFicaOPreco = OndeFicaOPreco.ITEM,
        tirar: List<String> = emptyList(),
        alcool: Boolean = false,
    ): String = novoId().also { itens += Item(it, categoriaId, nome, ondeFicaOPreco = preco, alcool = alcool, retiraveis = ingredientes(tirar), ordem = itens.size) }

    private fun ingredientes(nomes: List<String>) = nomes.map { Ingrediente(novoId(), it) }

    /** Tamanho e sabor são de um item só: acabar a "G" da marmita não acaba a do açaí. */
    private fun exclusiva(nome: String, tirar: List<String> = emptyList()): String =
        novoId().also { lista += OpcaoDaCasa(it, nome, retiraveis = ingredientes(tirar)) }

    /** Ingrediente e adicional existem uma vez só na casa: acabou o bacon, acabou em todos os lanches. */
    private fun daCasa(nome: String, tirar: List<String>): String = compartilhadas.getOrPut(nome) { exclusiva(nome, tirar) }

    private fun etapa(itemId: String, tipo: TipoEtapa, nome: String, limite: Limite, porTamanho: Map<String, Limite> = emptyMap(), ativa: Boolean = true): String =
        novoId().also { id -> etapas += Etapa(id, itemId, tipo, nome, limite, porTamanho, ordem = etapas.count { it.itemId == itemId }, ativa = ativa) }

    private fun opcao(etapaId: String, daCasaId: String, preco: Long?, grupo: String? = null): String =
        novoId().also { id -> opcoes += OpcaoDaEtapa(id, etapaId, daCasaId, preco, grupo = grupo, ordem = opcoes.count { it.etapaId == etapaId }) }

    /** Ids das opções, na ordem dos nomes, para os limites por tamanho. */
    private fun tamanho(itemId: String, vararg nomes: String): List<String> {
        val id = etapa(itemId, TipoEtapa.TAMANHO, "tamanho", Limite(1, 1))
        return nomes.map { opcao(id, exclusiva(it), null) }
    }

    /** [maximos]: quantos sabores cabem em cada tamanho, na mesma ordem. */
    private fun sabores(itemId: String, tamanhos: List<String>, maximos: List<Int>, sabores: List<Sabor>) {
        val limites = tamanhos.zip(maximos.map { Limite(1, it) }).toMap()
        val id = etapa(itemId, TipoEtapa.SABORES, "sabores", Limite(1, maximos.max()), limites)
        sabores.forEach { opcao(id, exclusiva(it.nome, it.tirar), null, it.grupo) }
    }

    /** Escolha que não muda o preço. */
    private fun incluso(itemId: String, nome: String, limite: Limite, porTamanho: Map<String, Limite> = emptyMap(), ativa: Boolean = true, escolhas: List<Sabor>) {
        val id = etapa(itemId, TipoEtapa.ESCOLHA, nome, limite, porTamanho, ativa)
        escolhas.forEach { opcao(id, daCasa(it.nome, it.tirar), 0L) }
    }

    /** Opcional e pago: fica escondido até a casa pôr o preço. */
    private fun pago(itemId: String, nome: String, max: Int, vararg nomes: String) {
        val id = etapa(itemId, TipoEtapa.ESCOLHA, nome, Limite(0, max))
        nomes.forEach { opcao(id, daCasa(it, emptyList()), null) }
    }

    private class Sabor(val nome: String, val tirar: List<String> = emptyList(), val grupo: String? = null)

    private fun s(vararg nomes: String) = nomes.map { Sabor(it) }

    fun modelo(id: String) {
        when (id) {
            "marmita" -> marmita(categoria(cardapio("Marmitas"), "Marmitas"))
            "macarrao" -> macarrao(categoria(cardapio("Macarrão"), "Macarrão"))
            "prato" -> {
                val categoria = categoria(cardapio("Pratos"), "Pratos")
                item(categoria, "Filé de frango com fritas")
                item(categoria, "Bife acebolado com arroz e feijão", tirar = listOf("Cebola"))
                item(categoria, "Parmegiana de frango")
            }
            "churrasco" -> {
                val cardapio = cardapio("Churrasco")
                varios(cardapio, "Espetinhos", "Espetinho de carne", "Espetinho de frango", "Espetinho de linguiça", "Pão de alho")
                val porPeso = categoria(cardapio, "Carne por peso")
                for (nome in listOf("Picanha assada", "Costela assada", "Linguiça assada")) tamanho(item(porPeso, nome, OndeFicaOPreco.TAMANHO), "300 g", "500 g", "1 kg")
            }
            "japonesa" -> {
                val cardapio = cardapio("Comida japonesa")
                val combinados = categoria(cardapio, "Combinados")
                for (nome in listOf("Combinado de 20 peças", "Combinado de 40 peças")) pago(item(combinados, nome), "adicionais", 4, "Shoyu", "Gengibre", "Hashi", "Wasabi")
                varios(cardapio, "Peças avulsas", "Sushi de salmão, 4 unidades", "Hot roll, 8 unidades", "Sashimi de salmão, 5 fatias")
                val temakis = categoria(cardapio, "Temakis")
                for (nome in listOf("Temaki de salmão", "Temaki de camarão")) pago(item(temakis, nome, tirar = listOf("Cebolinha")), "adicionais", 3, "Cream cheese", "Shoyu", "Hashi")
            }
            "pizza" -> pizza(categoria(cardapio("Pizzas"), "Pizzas"))
            "hamburguer" -> {
                val categoria = categoria(cardapio("Lanches"), "Lanches")
                for (nome in listOf("Hambúrguer", "X-salada", "X-bacon")) {
                    val item = item(categoria, nome, tirar = listOf("Cebola", "Tomate", "Alface", "Molho"))
                    incluso(item, "ponto da carne", Limite(1, 1), ativa = false, escolhas = s("Mal passado", "Ao ponto", "Bem passado"))
                    pago(item, "adicionais", 5, "Bacon", "Ovo", "Queijo", "Hambúrguer extra")
                }
            }
            "pastel" -> {
                val categoria = categoria(cardapio("Pastéis"), "Pastéis")
                for (nome in listOf("Pastel de carne", "Pastel de queijo", "Pastel de frango", "Pastel de pizza")) pago(item(categoria, nome), "adicionais", 3, "Queijo", "Requeijão", "Bacon")
            }
            "esfirra" -> {
                val cardapio = cardapio("Esfirras")
                varios(cardapio, "Esfirras abertas", "Esfirra de carne", "Esfirra de queijo", "Esfirra de frango")
                varios(cardapio, "Esfirras fechadas", "Esfirra fechada de carne", "Esfirra fechada de calabresa")
                varios(cardapio, "Esfirras doces", "Esfirra de chocolate", "Esfirra de banana com canela")
            }
            "cachorro" -> {
                val categoria = categoria(cardapio("Cachorro-quente"), "Cachorro-quente")
                for (nome in listOf("Cachorro-quente simples", "Cachorro-quente completo")) {
                    pago(item(categoria, nome, tirar = listOf("Milho", "Ervilha", "Vinagrete", "Batata palha", "Molho")), "adicionais", 5, "Salsicha extra", "Bacon", "Queijo", "Purê")
                }
            }
            "salgados" -> {
                val cardapio = cardapio("Salgados")
                varios(cardapio, "Salgados por unidade", "Coxinha", "Quibe", "Bolinha de queijo", "Risole de carne")
                val item = item(categoria(cardapio, "Cento de salgados"), "Salgados de festa", OndeFicaOPreco.TAMANHO)
                sabores(item, tamanho(item, "25 unidades", "50 unidades", "100 unidades"), listOf(2, 3, 4), s("Coxinha", "Quibe", "Bolinha de queijo", "Risole de carne"))
            }
            "acai" -> acai(categoria(cardapio("Açaí"), "Açaí"))
            "sorvete" -> {
                val item = item(categoria(cardapio("Sorvetes"), "Sorvetes"), "Sorvete", OndeFicaOPreco.TAMANHO)
                sabores(item, tamanho(item, "1 bola", "2 bolas", "3 bolas"), listOf(1, 2, 3), s("Chocolate", "Creme", "Morango", "Flocos"))
                pago(item, "coberturas", 2, "Calda de chocolate", "Calda de morango", "Chocolate granulado")
            }
            "doces" -> {
                val cardapio = cardapio("Doces e bolos")
                varios(cardapio, "Doces", "Brigadeiro", "Beijinho", "Pudim", "Brownie")
                val caixa = item(categoria(cardapio, "Caixas"), "Caixa de doces", OndeFicaOPreco.TAMANHO)
                sabores(caixa, tamanho(caixa, "4 unidades", "6 unidades", "12 unidades"), listOf(2, 3, 4), s("Brigadeiro", "Beijinho", "Cajuzinho", "Doce de leite"))
                val bolos = categoria(cardapio, "Bolos")
                item(bolos, "Fatia de bolo de chocolate")
                item(bolos, "Bolo de chocolate inteiro")
            }
            "bebidas" -> {
                val categoria = varios(cardapio("Bebidas", TipoCardapio.ACOMPANHANTE), "Bebidas", "Água", "Refrigerante lata", "Refrigerante 2 litros", "Suco natural")
                item(categoria, "Cerveja lata", alcool = true)
            }
            "outro" -> categoria(cardapio("Meu cardápio"), "Itens")
        }
    }

    private fun marmita(categoriaId: String) {
        val item = item(categoriaId, "Marmita", OndeFicaOPreco.TAMANHO)
        val (_, _, g) = tamanho(item, "P", "M", "G")
        incluso(item, "mistura", Limite(1, 1), mapOf(g to Limite(1, 2)),
            escolhas = s("Frango grelhado", "Carne de panela") + Sabor("Bife acebolado", listOf("Cebola")))
        incluso(item, "acompanhamentos", Limite(0, 3), escolhas = s("Arroz", "Feijão", "Macarrão", "Salada", "Farofa"))
    }

    private fun macarrao(categoriaId: String) {
        val item = item(categoriaId, "Macarrão", OndeFicaOPreco.TAMANHO)
        tamanho(item, "P", "M", "G")
        incluso(item, "massa", Limite(1, 1), escolhas = s("Espaguete", "Penne", "Talharim"))
        incluso(item, "molho", Limite(1, 1), escolhas = s("Bolonhesa", "Molho branco", "Ao sugo", "Alho e óleo"))
        incluso(item, "ingredientes", Limite(0, 4), escolhas = s("Frango desfiado", "Presunto", "Milho", "Brócolis", "Azeitona"))
        pago(item, "adicionais", 3, "Queijo ralado", "Camarão", "Carne moída extra")
    }

    private fun pizza(categoriaId: String) {
        val item = item(categoriaId, "Pizza", OndeFicaOPreco.SABORES)
        sabores(item, tamanho(item, "Broto", "Grande"), listOf(1, 2), listOf(
            Sabor("Calabresa", listOf("Cebola"), "Tradicionais"),
            Sabor("Muçarela", grupo = "Tradicionais"),
            Sabor("Portuguesa", listOf("Cebola", "Ovo", "Azeitona"), "Tradicionais"),
            Sabor("Frango com requeijão", grupo = "Especiais"),
            Sabor("Quatro queijos", grupo = "Especiais"),
        ))
        pago(item, "borda", 1, "Borda de requeijão", "Borda de cheddar")
    }

    private fun acai(categoriaId: String) {
        val item = item(categoriaId, "Açaí", OndeFicaOPreco.TAMANHO)
        val (pequeno, _, _) = tamanho(item, "300 ml", "500 ml", "700 ml")
        incluso(item, "acompanhamentos", Limite(0, 3), mapOf(pequeno to Limite(0, 2)), escolhas = s("Granola", "Banana", "Leite em pó", "Leite condensado", "Paçoca"))
        pago(item, "adicionais", 5, "Morango", "Creme de avelã", "Chocolate granulado", "Castanha")
    }

    /** Um produto só, com as perguntas do [tipo] já montadas e nenhum preço. */
    fun produto(tipo: TipoDeProduto, categoriaId: String) {
        when (tipo) {
            TipoDeProduto.SIMPLES -> item(categoriaId, "Novo item")
            TipoDeProduto.COM_MUDANCAS -> pago(item(categoriaId, "Novo lanche", tirar = listOf("Cebola", "Tomate", "Alface", "Molho")), "adicionais", 5, "Bacon", "Ovo", "Queijo")
            TipoDeProduto.MARMITA -> marmita(categoriaId)
            TipoDeProduto.MACARRAO -> macarrao(categoriaId)
            TipoDeProduto.ACAI -> acai(categoriaId)
            TipoDeProduto.MONTE -> {
                val item = item(categoriaId, "Monte o seu", OndeFicaOPreco.TAMANHO)
                tamanho(item, "P", "M", "G")
                incluso(item, "escolhas", Limite(1, 2), escolhas = s("Primeira opção", "Segunda opção", "Terceira opção"))
                pago(item, "adicionais", 3, "Primeiro adicional", "Segundo adicional")
            }
            TipoDeProduto.PIZZA -> pizza(categoriaId)
            TipoDeProduto.COMBO -> {
                val item = item(categoriaId, "Combo", tirar = listOf("Cebola", "Tomate"))
                incluso(item, "lanche", Limite(1, 1), escolhas = s("Hambúrguer", "X-salada", "X-bacon"))
                incluso(item, "acompanhamento", Limite(1, 1), escolhas = s("Batata frita", "Mandioca frita"))
                incluso(item, "bebida", Limite(1, 1), escolhas = s("Refrigerante lata", "Suco natural"))
            }
            TipoDeProduto.POR_TAMANHO -> tamanho(item(categoriaId, "Novo produto", OndeFicaOPreco.TAMANHO), "300 g", "500 g", "1 kg")
            TipoDeProduto.CAIXA -> {
                val item = item(categoriaId, "Salgados de festa", OndeFicaOPreco.TAMANHO)
                sabores(item, tamanho(item, "25 unidades", "50 unidades", "100 unidades"), listOf(2, 3, 4), s("Coxinha", "Quibe", "Bolinha de queijo", "Risole de carne"))
            }
        }
    }
}
