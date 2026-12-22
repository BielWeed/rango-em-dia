package com.barberflow.app.adega.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductSuggestionsTest {

    @Test
    fun `accent insensitive search finds cachaca and agua`() {
        val cachaca = ProductSuggestions.suggest("cachaca")
        assertTrue("Esperava sugestões para 'cachaca'", cachaca.isNotEmpty())
        assertTrue(cachaca.any { it.name.contains("Cachaça") })
        assertTrue(cachaca.all { ProductSuggestions.normalize(it.name).contains("cachaca") })
        assertEquals(cachaca, ProductSuggestions.suggest("  CACHAÇA  "))

        val agua = ProductSuggestions.suggest("agua")
        assertTrue("Esperava sugestões para 'agua'", agua.isNotEmpty())
        assertTrue(agua.all { it.name.startsWith("Água") })

        val aguaSemGas = ProductSuggestions.suggest("agua mineral sem gas")
        assertTrue(aguaSemGas.any { it.name == "Água mineral sem gás 500 ml" })
    }

    @Test
    fun `multi word search matches start of each word`() {
        val heinekenLata = ProductSuggestions.suggest("hei lat")
        assertTrue(heinekenLata.any { it.name == "Heineken lata 350 ml" })
        assertTrue(
            heinekenLata.all { suggestion ->
                val norm = ProductSuggestions.normalize(suggestion.name)
                norm.contains("heineken") && norm.contains("lat")
            },
        )
        val idxRegular = heinekenLata.indexOfFirst { it.name == "Heineken lata 350 ml" }
        val idxZero = heinekenLata.indexOfFirst { it.name == "Heineken 0,0% lata 350 ml" }
        assertTrue("Heineken lata deve vir antes de Heineken 0,0% lata", idxRegular in 0 until idxZero)

        val size350 = ProductSuggestions.suggest("350")
        assertEquals(6, size350.size)
        assertTrue(size350.all { it.name.contains("350") })

        val cocaSemHifen = ProductSuggestions.suggest("coca cola")
        assertTrue(cocaSemHifen.any { it.name == "Coca-Cola 2 L" })

        val jackSemApostrofo = ProductSuggestions.suggest("jack daniels")
        assertTrue(jackSemApostrofo.any { it.name == "Jack Daniel's 1 L" })
    }

    @Test
    fun `ranking places starts-with matches before mid-name matches`() {
        val limao = ProductSuggestions.suggest("limao")
        assertEquals(6, limao.size)
        assertEquals("Limão Taiti unidade", limao.first().name)
        assertTrue(limao.drop(1).all { !ProductSuggestions.normalize(it.name).startsWith("limao") })

        val chopp = ProductSuggestions.suggest("chopp", limit = 20)
        val lastStartsWithChopp = chopp.indexOfLast { ProductSuggestions.normalize(it.name).startsWith("chopp") }
        val firstMidChopp = chopp.indexOfFirst { !ProductSuggestions.normalize(it.name).startsWith("chopp") }
        assertTrue(lastStartsWithChopp >= 0)
        assertTrue(firstMidChopp > lastStartsWithChopp)

        val cachacaAll = ProductSuggestions.suggest("cachaca", limit = 30)
        val lastStartsWithCachaca = cachacaAll.indexOfLast { ProductSuggestions.normalize(it.name).startsWith("cachaca") }
        val first51Cachaca = cachacaAll.indexOfFirst { it.name.startsWith("51 Cachaça") }
        assertTrue(lastStartsWithCachaca >= 0)
        assertTrue(first51Cachaca > lastStartsWithCachaca)
    }

    @Test
    fun `default limit is 6 and non-positive limits return empty`() {
        val defaultResults = ProductSuggestions.suggest("lata")
        assertEquals(6, defaultResults.size)
        assertEquals(defaultResults.size, defaultResults.distinct().size)

        val skResults = ProductSuggestions.suggest("sk")
        assertEquals(6, skResults.size)
        assertEquals(skResults.size, skResults.distinct().size)

        assertEquals(3, ProductSuggestions.suggest("lata", limit = 3).size)
        assertTrue(ProductSuggestions.suggest("lata", limit = 0).isEmpty())
        assertTrue(ProductSuggestions.suggest("lata", limit = -2).isEmpty())
    }

    @Test
    fun `queries shorter than 2 normalized characters return empty`() {
        assertTrue(ProductSuggestions.suggest("").isEmpty())
        assertTrue(ProductSuggestions.suggest("   ").isEmpty())
        assertTrue(ProductSuggestions.suggest("a").isEmpty())
        assertTrue(ProductSuggestions.suggest(" S ").isEmpty())
        assertTrue(ProductSuggestions.suggest("á").isEmpty())
        assertTrue(ProductSuggestions.suggest("ç").isEmpty())
        assertTrue(ProductSuggestions.suggest("---").isEmpty())
    }

    @Test
    fun `exact normalized match returns empty list`() {
        assertTrue(ProductSuggestions.suggest("Heineken lata 350 ml").isEmpty())
        assertTrue(ProductSuggestions.suggest("  heineken   lata 350 ml  ").isEmpty())
        assertTrue(ProductSuggestions.suggest("agua mineral sem gas 500 ml").isEmpty())
        assertTrue(ProductSuggestions.suggest("51 cachaca 965 ml").isEmpty())
        // Mesmo havendo "Gelo de coco 200 g", texto exatamente igual a "Gelo de coco" fecha a lista.
        assertTrue(ProductSuggestions.suggest("Gelo de coco").isEmpty())
    }

    @Test
    fun `bestCategory matches existing store categories and respects order`() {
        val storeCategories = listOf(
            "Cervejas em lata",
            "Litrão e 600ml",
            "Destilados",
            "Vinhos e Espumantes",
            "Refrigerantes e Águas",
            "Gelo e Carvão",
            "Petiscos",
            "Descartáveis",
        )

        assertEquals("Cervejas em lata", ProductSuggestions.bestCategory(SuggestionKind.CERVEJA_LATA, storeCategories))
        assertEquals("Litrão e 600ml", ProductSuggestions.bestCategory(SuggestionKind.CERVEJA_GARRAFA, storeCategories))
        assertEquals("Destilados", ProductSuggestions.bestCategory(SuggestionKind.VODKA, storeCategories))
        assertEquals("Destilados", ProductSuggestions.bestCategory(SuggestionKind.WHISKY, storeCategories))
        assertEquals("Destilados", ProductSuggestions.bestCategory(SuggestionKind.GIN, storeCategories))
        assertEquals("Vinhos e Espumantes", ProductSuggestions.bestCategory(SuggestionKind.VINHO, storeCategories))
        assertEquals("Vinhos e Espumantes", ProductSuggestions.bestCategory(SuggestionKind.ESPUMANTE, storeCategories))
        assertEquals("Refrigerantes e Águas", ProductSuggestions.bestCategory(SuggestionKind.REFRIGERANTE, storeCategories))
        assertEquals("Refrigerantes e Águas", ProductSuggestions.bestCategory(SuggestionKind.AGUA, storeCategories))
        assertEquals("Gelo e Carvão", ProductSuggestions.bestCategory(SuggestionKind.GELO, storeCategories))
        assertEquals("Gelo e Carvão", ProductSuggestions.bestCategory(SuggestionKind.CARVAO, storeCategories))
        assertEquals("Petiscos", ProductSuggestions.bestCategory(SuggestionKind.PETISCO, storeCategories))
        assertEquals("Descartáveis", ProductSuggestions.bestCategory(SuggestionKind.DESCARTAVEL, storeCategories))

        // Sem categoria compatível → null.
        assertNull(ProductSuggestions.bestCategory(SuggestionKind.ENERGETICO, storeCategories))
        assertNull(ProductSuggestions.bestCategory(SuggestionKind.CERVEJA_LONG_NECK, storeCategories))
        assertNull(ProductSuggestions.bestCategory(SuggestionKind.GELO, listOf("Cervejas", "Destilados")))
        assertNull(ProductSuggestions.bestCategory(SuggestionKind.VODKA, emptyList()))
        assertNull(ProductSuggestions.bestCategory(SuggestionKind.AGUA, listOf("Aguardentes", "Destilados")))

        // Loja simples com categoria única "Cervejas" recebe qualquer cerveja como fallback.
        assertEquals("Cervejas", ProductSuggestions.bestCategory(SuggestionKind.CERVEJA_LATA, listOf("Cervejas", "Destilados")))
        assertEquals("Cervejas", ProductSuggestions.bestCategory(SuggestionKind.CERVEJA_LONG_NECK, listOf("Cervejas", "Destilados")))

        // Respeita estritamente a ordem recebida quando mais de uma categoria casa.
        assertEquals("Latinhas", ProductSuggestions.bestCategory(SuggestionKind.CERVEJA_LATA, listOf("Latinhas", "Cervejas em lata")))
        assertEquals("Cervejas em lata", ProductSuggestions.bestCategory(SuggestionKind.CERVEJA_LATA, listOf("Cervejas em lata", "Latinhas")))
        assertEquals("Destilados", ProductSuggestions.bestCategory(SuggestionKind.VODKA, listOf("Destilados", "Vodkas")))
        assertEquals("Vodkas", ProductSuggestions.bestCategory(SuggestionKind.VODKA, listOf("Vodkas", "Destilados")))
        assertEquals("Garrafas 600ml", ProductSuggestions.bestCategory(SuggestionKind.CERVEJA_GARRAFA, listOf("Garrafas 600ml", "Litrão")))
    }

    @Test
    fun `all suggestion names are unique when normalized and valid for product model`() {
        assertTrue("Esperava entre 400 e 600 sugestões, veio ${ProductSuggestions.ALL.size}", ProductSuggestions.ALL.size in 400..600)

        val seen = HashSet<String>(ProductSuggestions.ALL.size * 2)
        val duplicates = ArrayList<String>()
        for (item in ProductSuggestions.ALL) {
            assertTrue("Nome vazio ou com espaço nas pontas: '${item.name}'", item.name.isNotBlank() && item.name == item.name.trim())
            assertTrue("Nome longo demais (>80): '${item.name}'", item.name.length <= 80)
            assertFalse("Nome não pode conter preço: '${item.name}'", item.name.contains("R$"))
            val normalized = ProductSuggestions.normalize(item.name)
            if (!seen.add(normalized)) {
                duplicates.add(item.name)
            }
        }
        assertEquals("Encontrados nomes duplicados (normalizados): $duplicates", emptyList<String>(), duplicates)
    }

    @Test
    fun `catalog has no tobacco, hookah or medicine items`() {
        val forbidden = listOf(
            "cigarro",
            "tabaco",
            "narguile",
            "essencia",
            "vape",
            "palheiro",
            "charuto",
            "remedio",
            "engov",
            "epocler",
        )
        for (item in ProductSuggestions.ALL) {
            val normalized = ProductSuggestions.normalize(item.name)
            for (word in forbidden) {
                assertFalse("Item '${item.name}' contém termo proibido '$word'", normalized.contains(word))
            }
        }
    }

    @Test
    fun `alcohol free beers and non-alcoholic kinds are marked alcoholic false`() {
        val beerKinds = setOf(
            SuggestionKind.CERVEJA_LATA,
            SuggestionKind.CERVEJA_LONG_NECK,
            SuggestionKind.CERVEJA_GARRAFA,
        )
        val zeroBeers = ProductSuggestions.ALL.filter { it.kind in beerKinds && it.name.contains("0,0%") }
        assertTrue("Esperava cervejas 0,0% na lista", zeroBeers.size >= 5)
        assertTrue("Toda cerveja 0,0% deve ter alcoholic = false", zeroBeers.all { !it.alcoholic })

        val heinekenRegular = ProductSuggestions.ALL.first { it.name == "Heineken lata 350 ml" }
        val heinekenZero = ProductSuggestions.ALL.first { it.name == "Heineken 0,0% lata 350 ml" }
        assertTrue(heinekenRegular.alcoholic)
        assertFalse(heinekenZero.alcoholic)

        val nonAlcoholicKinds = setOf(
            SuggestionKind.ENERGETICO,
            SuggestionKind.REFRIGERANTE,
            SuggestionKind.SUCO,
            SuggestionKind.AGUA,
            SuggestionKind.ISOTONICO,
            SuggestionKind.GELO,
            SuggestionKind.CARVAO,
            SuggestionKind.PETISCO,
            SuggestionKind.DESCARTAVEL,
            SuggestionKind.OUTROS,
        )
        val nonAlcoholicItems = ProductSuggestions.ALL.filter { it.kind in nonAlcoholicKinds }
        assertTrue(nonAlcoholicItems.all { !it.alcoholic })

        val alwaysAlcoholicKinds = setOf(
            SuggestionKind.CHOPP,
            SuggestionKind.VODKA,
            SuggestionKind.CACHACA,
            SuggestionKind.WHISKY,
            SuggestionKind.GIN,
            SuggestionKind.RUM,
            SuggestionKind.TEQUILA,
            SuggestionKind.CONHAQUE,
            SuggestionKind.LICOR,
            SuggestionKind.APERITIVO,
            SuggestionKind.VINHO,
            SuggestionKind.ICE_E_DRINKS_PRONTOS,
        )
        val alcoholicItems = ProductSuggestions.ALL.filter { it.kind in alwaysAlcoholicKinds }
        assertTrue(alcoholicItems.all { it.alcoholic })
    }

    @Test
    fun `every suggestion kind has at least 3 items`() {
        for (kind in SuggestionKind.entries) {
            val count = ProductSuggestions.ALL.count { it.kind == kind }
            assertTrue("SuggestionKind.$kind precisa ter ao menos 3 itens (tem $count)", count >= 3)
        }
    }
}
