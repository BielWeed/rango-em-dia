package com.barberflow.app.adega.domain

import java.text.Normalizer
import java.util.Locale

/**
 * Tipo de produto sugerido no cadastro rápido do cardápio.
 * [categoryKeywords] contém termos sem acento e em minúsculas usados por [ProductSuggestions.bestCategory]
 * para escolher automaticamente uma categoria já existente na loja.
 */
enum class SuggestionKind(val categoryKeywords: List<String>) {
    CERVEJA_LATA(listOf("lata", "latinha", "latao", "fardo")),
    CERVEJA_LONG_NECK(listOf("long neck", "longneck", "long-neck", "330")),
    CERVEJA_GARRAFA(listOf("600", "litrao", "garrafa", "retornavel", "litrinho")),
    CHOPP(listOf("chopp", "chope", "barril")),
    VODKA(listOf("vodka", "vodca", "destilado")),
    CACHACA(listOf("cachaca", "pinga", "aguardente", "destilado")),
    WHISKY(listOf("whisky", "whiskey", "uisque", "destilado")),
    GIN(listOf("gin", "gim", "destilado")),
    RUM(listOf("rum", "destilado")),
    TEQUILA(listOf("tequila", "destilado")),
    CONHAQUE(listOf("conhaque", "brandy", "destilado")),
    LICOR(listOf("licor", "destilado")),
    APERITIVO(listOf("aperitivo", "vermute", "destilado")),
    VINHO(listOf("vinho", "espumante")),
    ESPUMANTE(listOf("espumante", "champagne", "champanhe", "prosecco", "frisante", "vinho")),
    ICE_E_DRINKS_PRONTOS(listOf("ice", "drink", "drinque", "beats", "pronto", "cooler", "coquetel")),
    ENERGETICO(listOf("energetico", "energy")),
    REFRIGERANTE(listOf("refri", "refrigerante", "soda")),
    SUCO(listOf("suco", "nectar", "cha gelado", "ice tea")),
    AGUA(listOf("agua", "tonica", "mineral")),
    ISOTONICO(listOf("isotonico", "esportiv", "gatorade", "powerade")),
    GELO(listOf("gelo")),
    CARVAO(listOf("carvao", "churrasco", "acendedor")),
    PETISCO(listOf("petisco", "salgadinho", "tira-gosto", "tira gosto", "tiragosto", "snack", "amendoim", "porcao")),
    DESCARTAVEL(listOf("copo", "descartave", "canudo", "guardanapo", "utensilio")),
    OUTROS(listOf("outro", "diverso", "conveniencia", "bomboniere", "variedade", "extra", "mercearia", "doce", "chocolate")),
}

/** Item de sugestão para autopreencher nome, categoria aproximada e flag de álcool no cadastro. */
data class ProductSuggestion(
    val name: String,
    val kind: SuggestionKind,
    val alcoholic: Boolean,
)

private val DIACRITICS_REGEX = Regex("\\p{M}+")
private val WHITESPACE_REGEX = Regex("\\s+")
private val APOSTROPHE_REGEX = Regex("['’]")
private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

private data class IndexedSuggestion(
    val suggestion: ProductSuggestion,
    val normalized: String,
    val words: List<String>,
    val wordsJoined: String,
)

private data class ScoredSuggestion(
    val item: IndexedSuggestion,
    val startsWithQuery: Boolean,
    val leadingWordMatches: Int,
)

/**
 * Catálogo fixo offline de sugestões de produtos comuns em adegas e disque-bebidas do Brasil.
 * Sem acesso à rede, sem preços e sem produtos de tabacaria ou medicamentos.
 */
object ProductSuggestions {
    private val BEER_SUBTYPE_KINDS = setOf(
        SuggestionKind.CERVEJA_LATA,
        SuggestionKind.CERVEJA_LONG_NECK,
        SuggestionKind.CERVEJA_GARRAFA,
        SuggestionKind.CHOPP,
    )

    private val GENERIC_BEER_KEYWORDS = listOf("cerveja", "breja")

    val ALL: List<ProductSuggestion> = listOf(
        // CERVEJA_LATA
        ProductSuggestion("Skol lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Skol lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Skol latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Skol Puro Malte lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Skol Puro Malte latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Brahma Chopp lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Brahma Chopp lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Brahma Chopp latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Brahma Duplo Malte lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Brahma Duplo Malte lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Brahma Duplo Malte latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Brahma Malzbier lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Brahma 0,0% lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = false),
        ProductSuggestion("Antarctica lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Antarctica lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Antarctica latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Antarctica Sub Zero lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Original lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Original lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Original latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Heineken lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Heineken lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Heineken latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Heineken 0,0% lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = false),
        ProductSuggestion("Amstel lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Amstel lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Amstel latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Budweiser lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Budweiser lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Budweiser latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Budweiser Zero 0,0% lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = false),
        ProductSuggestion("Stella Artois lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Stella Artois lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Stella Artois latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Spaten lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Spaten lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Spaten latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Bohemia Puro Malte lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Bohemia Puro Malte latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Itaipava lata 269 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Itaipava lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Itaipava latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Itaipava 100% Malte lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Itaipava 0,0% lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = false),
        ProductSuggestion("Petra Puro Malte lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Petra Puro Malte latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Eisenbahn Pilsen lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Eisenbahn Pilsen latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Eisenbahn IPA lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Império Puro Malte lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Império Puro Malte latão 473 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Devassa Puro Malte lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Kaiser lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Bavaria lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Bavaria 0,0% lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = false),
        ProductSuggestion("Crystal lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Schin lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Lokal lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Corona Extra lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Beck's lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Sol lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Estrella Galicia lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = true),
        ProductSuggestion("Estrella Galicia 0,0% lata 350 ml", SuggestionKind.CERVEJA_LATA, alcoholic = false),

        // CERVEJA_LONG_NECK
        ProductSuggestion("Heineken long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Heineken 0,0% long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = false),
        ProductSuggestion("Budweiser long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Budweiser Zero 0,0% long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = false),
        ProductSuggestion("Stella Artois long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Stella Artois Pure Gold long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Corona Extra long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Coronita 210 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Corona Cero 0,0% long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = false),
        ProductSuggestion("Spaten long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Amstel long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Amstel Ultra long neck 275 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Sol long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Eisenbahn Pilsen long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Eisenbahn IPA long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Eisenbahn Weizenbier long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Beck's long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Brahma Duplo Malte long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Brahma 0,0% long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = false),
        ProductSuggestion("Skol long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Bohemia long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Original long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Império Puro Malte long neck 275 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Petra Puro Malte long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Estrella Galicia long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Estrella Galicia 0,0% long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = false),
        ProductSuggestion("Michelob Ultra long neck 330 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),
        ProductSuggestion("Blue Moon long neck 355 ml", SuggestionKind.CERVEJA_LONG_NECK, alcoholic = true),

        // CERVEJA_GARRAFA
        ProductSuggestion("Skol 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Brahma Chopp 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Brahma Duplo Malte 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Antarctica 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Original 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Heineken 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Amstel 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Budweiser 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Stella Artois 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Spaten 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Bohemia 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Itaipava 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Petra Puro Malte 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Eisenbahn Pilsen 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Império Puro Malte 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Devassa 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Serramalte 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Colorado Appia 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Baden Baden Cristal 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Baden Baden IPA 600 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Patagonia Weisse 740 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Patagonia Amber Lager 740 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Skol litrão 1 L", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Brahma litrão 1 L", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Antarctica litrão 1 L", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Original litrão 1 L", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Itaipava litrão 1 L", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Amstel litrão 1 L", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Budweiser litrão 990 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Crystal litrão 1 L", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Skol litrinho 300 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Brahma litrinho 300 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Antarctica litrinho 300 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),
        ProductSuggestion("Original litrinho 300 ml", SuggestionKind.CERVEJA_GARRAFA, alcoholic = true),

        // CHOPP
        ProductSuggestion("Chopp Heineken barril 5 L", SuggestionKind.CHOPP, alcoholic = true),
        ProductSuggestion("Chopp Brahma Claro barril 30 L", SuggestionKind.CHOPP, alcoholic = true),
        ProductSuggestion("Chopp Brahma Claro barril 50 L", SuggestionKind.CHOPP, alcoholic = true),
        ProductSuggestion("Chopp Brahma Black barril 30 L", SuggestionKind.CHOPP, alcoholic = true),
        ProductSuggestion("Chopp Pilsen growler 1 L", SuggestionKind.CHOPP, alcoholic = true),
        ProductSuggestion("Chopp IPA growler 1 L", SuggestionKind.CHOPP, alcoholic = true),
        ProductSuggestion("Chopp de vinho Draft 600 ml", SuggestionKind.CHOPP, alcoholic = true),
        ProductSuggestion("Chopp de vinho Draft 1 L", SuggestionKind.CHOPP, alcoholic = true),
        ProductSuggestion("Chopp Germânia 600 ml", SuggestionKind.CHOPP, alcoholic = true),

        // VODKA
        ProductSuggestion("Smirnoff 998 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Smirnoff 600 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Smirnoff 1,75 L", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Absolut 1 L", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Absolut 750 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Absolut Citron 750 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Orloff 1 L", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Orloff 1,75 L", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Askov 900 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Askov Frutas Vermelhas 900 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Askov Limão 900 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Askov Maracujá 900 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Balalaika 1 L", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Natasha 900 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Slova 965 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Skyy Vodka 980 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Cîroc 750 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Cîroc Red Berry 750 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Grey Goose 750 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Belvedere 700 ml", SuggestionKind.VODKA, alcoholic = true),
        ProductSuggestion("Ketel One 1 L", SuggestionKind.VODKA, alcoholic = true),

        // CACHACA
        ProductSuggestion("51 Cachaça 965 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("51 Cachaça lata 350 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("51 Ouro 965 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Velho Barreiro 910 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Velho Barreiro Gold 910 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Pitú 965 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Pitú lata 350 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Pitú Gold 965 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Ypióca Prata 965 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Ypióca Ouro 965 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Ypióca Empalhada Ouro 965 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Jamel 965 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça São Francisco 970 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Salinas Tradicional 700 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Seleta 670 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Boazinha 670 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Sagatiba Pura 700 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Cabaré Prata 700 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Cabaré Ouro 700 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Gabriela Cravo e Canela 750 ml", SuggestionKind.CACHACA, alcoholic = true),
        ProductSuggestion("Cachaça Bananinha 900 ml", SuggestionKind.CACHACA, alcoholic = true),

        // WHISKY
        ProductSuggestion("Red Label 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Red Label 750 ml", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Black Label 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Black Label 750 ml", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Double Black 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Gold Label Reserve 750 ml", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Blue Label 750 ml", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Jack Daniel's 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Jack Daniel's 750 ml", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Jack Daniel's Honey 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Jack Daniel's Fire 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("White Horse 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Ballantine's Finest 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Passport Scotch 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Teacher's 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Natú Nobilis 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Drury's 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Old Eight 900 ml", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Chanceler 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Chivas Regal 12 Anos 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Old Parr 12 Anos 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Buchanan's 12 Anos 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Jameson Irish Whiskey 750 ml", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Jim Beam White 1 L", SuggestionKind.WHISKY, alcoholic = true),
        ProductSuggestion("Grant's 1 L", SuggestionKind.WHISKY, alcoholic = true),

        // GIN
        ProductSuggestion("Tanqueray 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Tanqueray Sevilla 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Tanqueray Royale 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Beefeater London Dry 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Beefeater Pink 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Gordon's 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Gordon's Pink 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Bombay Sapphire 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Seager's 980 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Rocks Gin 1 L", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Rocks Gin Watermelon 1 L", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Eternity Gin 900 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Intencion Gin 900 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Amázzoni Gin 750 ml", SuggestionKind.GIN, alcoholic = true),
        ProductSuggestion("Hendrick's Gin 750 ml", SuggestionKind.GIN, alcoholic = true),

        // RUM
        ProductSuggestion("Bacardi Carta Blanca 980 ml", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Bacardi Carta Ouro 980 ml", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Bacardi Big Apple 980 ml", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Bacardi Mojito 980 ml", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Montilla Carta Branca 1 L", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Montilla Carta Ouro 1 L", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Montilla Cristal 1 L", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Havana Club 3 Anos 750 ml", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Captain Morgan Spiced 750 ml", SuggestionKind.RUM, alcoholic = true),
        ProductSuggestion("Malibu 750 ml", SuggestionKind.RUM, alcoholic = true),

        // TEQUILA
        ProductSuggestion("José Cuervo Especial 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("José Cuervo Silver 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("El Jimador Reposado 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("El Jimador Blanco 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("Olmeca Gold 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("Olmeca Blanco 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("Sauza Gold 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("Sauza Silver 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("Don Julio Blanco 750 ml", SuggestionKind.TEQUILA, alcoholic = true),
        ProductSuggestion("Patrón Silver 750 ml", SuggestionKind.TEQUILA, alcoholic = true),

        // CONHAQUE
        ProductSuggestion("Dreher 900 ml", SuggestionKind.CONHAQUE, alcoholic = true),
        ProductSuggestion("Presidente 900 ml", SuggestionKind.CONHAQUE, alcoholic = true),
        ProductSuggestion("Domecq 1 L", SuggestionKind.CONHAQUE, alcoholic = true),
        ProductSuggestion("São João da Barra 900 ml", SuggestionKind.CONHAQUE, alcoholic = true),
        ProductSuggestion("Alcatrão São João da Barra 900 ml", SuggestionKind.CONHAQUE, alcoholic = true),
        ProductSuggestion("Conhaque de Gengibre 900 ml", SuggestionKind.CONHAQUE, alcoholic = true),
        ProductSuggestion("Hennessy VS 700 ml", SuggestionKind.CONHAQUE, alcoholic = true),
        ProductSuggestion("Rémy Martin VSOP 700 ml", SuggestionKind.CONHAQUE, alcoholic = true),

        // LICOR
        ProductSuggestion("Licor 43 700 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Jägermeister 700 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Baileys Original 750 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Amarula 750 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Cointreau 700 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Stock Curaçau Blue 720 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Stock Menta 720 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Stock Marula 720 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Stock Pêssego 720 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Bols Curaçau Blue 700 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Bols Pêssego 700 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Fireball 750 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Sheridan's 700 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Frangelico 700 ml", SuggestionKind.LICOR, alcoholic = true),
        ProductSuggestion("Licor de Café Kahlúa 750 ml", SuggestionKind.LICOR, alcoholic = true),

        // APERITIVO
        ProductSuggestion("Campari 900 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Aperol 750 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Martini Bianco 750 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Martini Rosso 750 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Martini Extra Dry 750 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Cinzano Rosso 900 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Catuaba Selvagem 1 L", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Catuaba Selvagem Açaí 1 L", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Jurupinga 975 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Cynar 900 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Fernet Branca 750 ml", SuggestionKind.APERITIVO, alcoholic = true),
        ProductSuggestion("Steinhäger Doble W 900 ml", SuggestionKind.APERITIVO, alcoholic = true),

        // VINHO
        ProductSuggestion("Vinho Pérgola tinto suave 1 L", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Pérgola tinto seco 1 L", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Pérgola branco suave 1 L", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Garrafão Pérgola tinto suave 4,6 L", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Sangue de Boi tinto suave 1 L", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Sangue de Boi tinto seco 1 L", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Cantina da Serra tinto suave 1 L", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Cantina da Serra tinto seco 1 L", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Quinta do Morgado tinto suave 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Quinta do Morgado tinto seco 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Country Wine tinto suave 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Dom Bosco tinto suave 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Chalise tinto suave 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Góes tinto suave 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Casillero del Diablo Cabernet Sauvignon 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Casillero del Diablo Carménère 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Casillero del Diablo Malbec 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Concha y Toro Reservado Cabernet 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Concha y Toro Reservado Carménère 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Gato Negro Cabernet Sauvignon 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Santa Helena Cabernet Sauvignon 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Santa Helena Carménère 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Marcus James tinto seco 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Miolo Seleção Cabernet 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Salton Classic Cabernet 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Mateus Rosé 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Casal Garcia Branco 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Frisante Lambrusco tinto suave 750 ml", SuggestionKind.VINHO, alcoholic = true),
        ProductSuggestion("Vinho Frisante Lambrusco branco suave 750 ml", SuggestionKind.VINHO, alcoholic = true),

        // ESPUMANTE
        ProductSuggestion("Chandon Brut 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Chandon Passion 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Chandon Rosé 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Chandon Demi-Sec 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Salton Brut 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Salton Moscatel 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Salton Demi-Sec 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Casa Perini Moscatel 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Casa Perini Brut 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Freixenet Cordon Negro 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Freixenet Prosecco 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Miolo Terranova Moscatel 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Aurora Moscatel 750 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Sidra Cereser 660 ml", SuggestionKind.ESPUMANTE, alcoholic = true),
        ProductSuggestion("Espumante Cereser sem álcool 660 ml", SuggestionKind.ESPUMANTE, alcoholic = false),

        // ICE_E_DRINKS_PRONTOS
        ProductSuggestion("Smirnoff Ice 275 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Smirnoff Ice lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Smirnoff Ice Storm 275 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Skol Beats Senses lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Skol Beats Senses long neck 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Skol Beats GT lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Skol Beats Tropical lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Skol Beats Red Mix lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Skol Beats Caipirinha lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("51 Ice Limão 275 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("51 Ice Balada 275 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("51 Ice Maracujá 275 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Syn Ice Limão 275 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Xeque Mate lata 355 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Xeque Mate latão 473 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Schweppes Mixed Gin Tônica lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Schweppes Mixed Vodka Citrus lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Jack Daniel's & Coca-Cola lata 350 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Tanqueray Gin Tônica lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Beefeater Gin Tônica lata 250 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Mike's Hard Lemonade lata 269 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Ousadia 500 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Corote Limão 500 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Corote Morango 500 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Corote Maracujá 500 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),
        ProductSuggestion("Corote Pêssego 500 ml", SuggestionKind.ICE_E_DRINKS_PRONTOS, alcoholic = true),

        // ENERGETICO
        ProductSuggestion("Red Bull 250 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Red Bull 355 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Red Bull 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Red Bull Sugarfree 250 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Red Bull Tropical 250 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Red Bull Melancia 250 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Red Bull Coco e Açaí 250 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Monster 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Monster Zero Ultra 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Monster Mango Loco 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Monster Pacific Punch 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Monster Ultra Paradise 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Monster Zero Açúcar 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Baly 2 L", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Baly Melancia 2 L", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Baly Tropical 2 L", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Baly Maçã Verde 2 L", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Baly lata 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Baly Melancia lata 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("TNT Original 269 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("TNT Original 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("TNT Zero 473 ml", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Fusion 2 L", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Vibe 2 L", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Vibe Melancia 2 L", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Vibe Tropical 2 L", SuggestionKind.ENERGETICO, alcoholic = false),
        ProductSuggestion("Burn 260 ml", SuggestionKind.ENERGETICO, alcoholic = false),

        // REFRIGERANTE
        ProductSuggestion("Coca-Cola mini lata 220 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola 600 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola 1 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola 1,5 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola retornável 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola Sem Açúcar lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola Sem Açúcar 600 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Coca-Cola Sem Açúcar 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Antarctica lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Antarctica 600 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Antarctica 1 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Antarctica 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Antarctica Zero lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Antarctica Zero 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Fanta Laranja lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Fanta Laranja 600 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Fanta Laranja 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Fanta Uva lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Fanta Uva 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Fanta Guaraná 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Sprite lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Sprite 600 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Sprite 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Sprite Lemon Fresh 510 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Pepsi lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Pepsi 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Pepsi Black lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Pepsi Black 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Pepsi Twist 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Sukita Laranja 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Soda Limonada Antarctica lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Soda Limonada Antarctica 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Schweppes Citrus lata 350 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Schweppes Citrus 1,5 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("H2OH! Limão 500 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("H2OH! Limoneto 500 ml", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("H2OH! Limão 1,5 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Kuat 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Dolly 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Guaraná Jesus 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),
        ProductSuggestion("Itubaína 2 L", SuggestionKind.REFRIGERANTE, alcoholic = false),

        // SUCO
        ProductSuggestion("Suco Del Valle Uva 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Del Valle Pêssego 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Del Valle Manga 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Del Valle Maracujá 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Del Valle Goiaba 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Del Valle Laranja 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Del Valle lata 290 ml", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Del Valle Kapo 200 ml", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Maguary Uva 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Maguary Pêssego 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Maguary Manga 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Maguary Maracujá 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Aurora Integral Uva 1,5 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Natural One Laranja 900 ml", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Natural One Uva 900 ml", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Prats Laranja 900 ml", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Sufresh Uva 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Suco Sufresh Laranja 1 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Chá Matte Leão Limão 1,5 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Chá Matte Leão Pêssego 1,5 L", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Ice Tea Leão Limão 450 ml", SuggestionKind.SUCO, alcoholic = false),
        ProductSuggestion("Ice Tea Leão Pêssego 450 ml", SuggestionKind.SUCO, alcoholic = false),

        // AGUA
        ProductSuggestion("Água mineral sem gás 500 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral com gás 500 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral sem gás 1,5 L", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral com gás 1,5 L", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral copo 200 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral galão 5 L", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral Crystal sem gás 500 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral Crystal com gás 500 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral Bonafont 500 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral Minalba sem gás 500 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água mineral São Lourenço com gás 300 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água tônica Schweppes lata 350 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água tônica Schweppes Sem Açúcar lata 350 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água tônica Schweppes 1,5 L", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água tônica Antarctica lata 350 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água tônica Antarctica Zero lata 350 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água de coco Kero Coco 200 ml", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água de coco Kero Coco 1 L", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água de coco Sococo 1 L", SuggestionKind.AGUA, alcoholic = false),
        ProductSuggestion("Água de coco Ducoco 1 L", SuggestionKind.AGUA, alcoholic = false),

        // ISOTONICO
        ProductSuggestion("Gatorade Limão 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Gatorade Laranja 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Gatorade Tangerina 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Gatorade Uva 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Gatorade Frutas Cítricas 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Gatorade Morango e Maracujá 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Gatorade Berry Blue 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Powerade Mountain Blast 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Powerade Limão 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Powerade Laranja 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),
        ProductSuggestion("Powerade Uva 500 ml", SuggestionKind.ISOTONICO, alcoholic = false),

        // GELO
        ProductSuggestion("Gelo saco 2 kg", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo saco 3 kg", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo saco 5 kg", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo saco 10 kg", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo filtrado 5 kg", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo em cubos 5 kg", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo de coco", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo de coco 200 g", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo de melancia", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo de maracujá", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo de morango", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo de maçã verde", SuggestionKind.GELO, alcoholic = false),
        ProductSuggestion("Gelo de limão", SuggestionKind.GELO, alcoholic = false),

        // CARVAO
        ProductSuggestion("Carvão 2 kg", SuggestionKind.CARVAO, alcoholic = false),
        ProductSuggestion("Carvão 3 kg", SuggestionKind.CARVAO, alcoholic = false),
        ProductSuggestion("Carvão 4 kg", SuggestionKind.CARVAO, alcoholic = false),
        ProductSuggestion("Carvão 5 kg", SuggestionKind.CARVAO, alcoholic = false),
        ProductSuggestion("Carvão 8 kg", SuggestionKind.CARVAO, alcoholic = false),
        ProductSuggestion("Carvão 10 kg", SuggestionKind.CARVAO, alcoholic = false),
        ProductSuggestion("Acendedor de carvão", SuggestionKind.CARVAO, alcoholic = false),
        ProductSuggestion("Acendedor em gel para carvão 500 ml", SuggestionKind.CARVAO, alcoholic = false),
        ProductSuggestion("Sal grosso para churrasco 1 kg", SuggestionKind.CARVAO, alcoholic = false),

        // PETISCO
        ProductSuggestion("Amendoim japonês", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Amendoim japonês 150 g", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Amendoim torrado salgado", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Amendoim sem pele salgado", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Amendoim apimentado", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Amendoim crocante cebola e salsa", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Amendoim Mendorato 150 g", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Batata Ruffles Original", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Batata Ruffles Churrasco", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Batata Ruffles Cebola e Salsa", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Batata Lay's Clássica", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Batata Pringles Original", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Batata Pringles Creme e Cebola", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Batata palha 120 g", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Doritos Queijo Nacho", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Doritos Sweet Chili", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Cheetos Requeijão", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Fandangos Presunto", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Fandangos Queijo", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Baconzitos", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Cebolitos", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Torcida Pimenta Mexicana", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Torcida Churrasco", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Torcida Bacon", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Torcida Queijo", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Stiksy", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Pingo d'Ouro Bacon", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Torresmo pururuca", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Castanha de caju torrada", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Salame fatiado 100 g", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Azeitona verde sachê 100 g", SuggestionKind.PETISCO, alcoholic = false),
        ProductSuggestion("Ovo de codorna em conserva", SuggestionKind.PETISCO, alcoholic = false),

        // DESCARTAVEL
        ProductSuggestion("Copo descartável 200 ml (100 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Copo descartável 300 ml (50 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Copo descartável 300 ml (100 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Copo descartável 400 ml (50 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Copo descartável 500 ml (50 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Copo descartável 700 ml (25 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Copo térmico isopor 300 ml", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Copo térmico isopor 500 ml", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Canudo biodegradável (50 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Guardanapo de papel (50 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Prato descartável (10 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Talher descartável garfo e faca", SuggestionKind.DESCARTAVEL, alcoholic = false),
        ProductSuggestion("Espeto de bambu para churrasco (50 un)", SuggestionKind.DESCARTAVEL, alcoholic = false),

        // OUTROS
        ProductSuggestion("Halls Mentol", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Halls Extra Forte", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Halls Cereja", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Trident Hortelã", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Trident Menta", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Trident Tutti-Frutti", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Chocolate Bis", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Chocolate Lacta Ao Leite", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Chocolate Snickers", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Chocolate KitKat", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Paçoquita rolha", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Limão Taiti unidade", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Xarope de groselha 1 L", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Xarope de maçã verde 750 ml", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Leite condensado 395 g", SuggestionKind.OUTROS, alcoholic = false),
        ProductSuggestion("Pão de alho tradicional", SuggestionKind.OUTROS, alcoholic = false),
    )

    private val indexed: List<IndexedSuggestion> by lazy {
        ALL.map { suggestion ->
            val normalized = normalize(suggestion.name)
            val words = tokenize(normalized)
            IndexedSuggestion(
                suggestion = suggestion,
                normalized = normalized,
                words = words,
                wordsJoined = words.joinToString(" "),
            )
        }
    }

    private val normalizedNames: Set<String> by lazy {
        indexed.mapTo(HashSet(indexed.size * 2)) { it.normalized }
    }

    private val allBeerSubtypeKeywords: List<String> by lazy {
        BEER_SUBTYPE_KINDS.flatMap { it.categoryKeywords }.map(::normalize)
    }

    /** Até [limit] sugestões para o texto digitado; vazio se o texto normalizado tem menos de 2 caracteres. */
    fun suggest(query: String, limit: Int = 6): List<ProductSuggestion> {
        if (limit <= 0) return emptyList()
        val normalizedQuery = normalize(query)
        if (normalizedQuery.length < 2) return emptyList()
        if (normalizedQuery in normalizedNames) return emptyList()

        val queryWords = tokenize(normalizedQuery)
        if (queryWords.isEmpty()) return emptyList()
        val queryWordsJoined = queryWords.joinToString(" ")

        val matches = ArrayList<ScoredSuggestion>()
        for (item in indexed) {
            if (!queryWords.all { qw -> item.words.any { nw -> nw.startsWith(qw) } }) continue
            val startsWithQuery =
                item.normalized.startsWith(normalizedQuery) ||
                    item.wordsJoined.startsWith(queryWordsJoined)
            var leadingMatches = 0
            for (word in item.words) {
                if (queryWords.any { qw -> word.startsWith(qw) }) {
                    leadingMatches++
                } else {
                    break
                }
            }
            matches.add(ScoredSuggestion(item, startsWithQuery, leadingMatches))
        }

        matches.sortWith(
            compareByDescending<ScoredSuggestion> { it.startsWithQuery }
                .thenByDescending { it.leadingWordMatches }
                .thenBy { it.item.suggestion.name.length }
                .thenBy { it.item.normalized }
                .thenBy { it.item.suggestion.name },
        )

        return matches.take(limit).map { it.item.suggestion }
    }

    /** Categoria já existente que combina com a sugestão (nomes das categorias da loja), ou null. */
    fun bestCategory(kind: SuggestionKind, categoryNames: List<String>): String? {
        if (categoryNames.isEmpty()) return null
        val normalizedKeywords = kind.categoryKeywords.map(::normalize)
        val normalizedCategories = categoryNames.map { it to normalize(it) }

        for ((original, normalized) in normalizedCategories) {
            if (normalizedKeywords.any { kw -> containsKeyword(normalized, kw) }) {
                return original
            }
        }

        // Quando a loja não separa cerveja por embalagem (ex.: só existe "Cervejas"),
        // cai na categoria genérica de cervejas sem invadir categorias de outro subtipo (ex.: "Cervejas em lata").
        if (kind in BEER_SUBTYPE_KINDS) {
            for ((original, normalized) in normalizedCategories) {
                val isBeerCategory = GENERIC_BEER_KEYWORDS.any { kw -> containsKeyword(normalized, kw) }
                if (!isBeerCategory) continue
                val hasSubtypeKeyword = allBeerSubtypeKeywords.any { kw -> containsKeyword(normalized, kw) }
                if (!hasSubtypeKeyword) return original
            }
        }

        return null
    }

    internal fun normalize(text: String): String =
        Normalizer.normalize(text.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")

    private fun tokenize(normalized: String): List<String> =
        normalized
            .replace(APOSTROPHE_REGEX, "")
            .split(NON_ALNUM_REGEX)
            .filter { it.isNotEmpty() }

    private fun containsKeyword(normalizedCategory: String, normalizedKeyword: String): Boolean {
        if (normalizedKeyword.isEmpty()) return false
        var start = 0
        while (true) {
            val index = normalizedCategory.indexOf(normalizedKeyword, start)
            if (index < 0) return false
            val atWordStart = index == 0 || !normalizedCategory[index - 1].isLetterOrDigit()
            val isAguardenteFalseMatch =
                normalizedKeyword == "agua" && normalizedCategory.startsWith("aguard", index)
            if (atWordStart && !isAguardenteFalseMatch) return true
            start = index + 1
        }
    }
}
