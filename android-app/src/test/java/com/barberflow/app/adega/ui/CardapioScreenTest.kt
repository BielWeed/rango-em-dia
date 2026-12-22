package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductSuggestions
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Testes de tela da aba Cardápio (contagem, em falta num toque, cadastro/edição, validação e busca). */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class CardapioScreenTest : ShellHarness() {

    private fun launchCardapio(): ShellTestActivity {
        return launch(AppNavigationState().navigate(Destination.Tab(MainTab.CARDAPIO)))
    }

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.findTextFields(label: String): List<SemanticsNode> =
        roots(this).asReversed().flatMap { it.walk().toList() }.filter { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.setText(label: String, value: String, occurrence: Int = 0) {
        val fields = findTextFields(label)
        assertTrue(
            "esperava ao menos ${occurrence + 1} campo(s) '$label'; encontrou ${fields.size}; textos: ${texts(this)}",
            fields.size > occurrence,
        )
        val ok = fields[occurrence].config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' (#$occurrence) recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.setTextByContentDescription(description: String, value: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.SetText) &&
                candidate.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
        } ?: error("nenhum campo com descrição '$description'; textos: ${texts(this)}")
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$description' recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.toggleSwitchByContentDescription(description: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsProperties.ToggleableState) &&
                candidate.config.contains(SemanticsActions.OnClick) &&
                candidate.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
                }
        } ?: error("nenhum interruptor com descrição '$description'; textos: ${texts(this)}")
        val ok = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ok) { "o interruptor '$description' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.editableText(label: String, occurrence: Int = 0): String {
        val fields = findTextFields(label)
        assertTrue(
            "esperava ao menos ${occurrence + 1} campo(s) '$label'; encontrou ${fields.size}; textos: ${texts(this)}",
            fields.size > occurrence,
        )
        return fields[occurrence].config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    }

    private fun ShellTestActivity.editableTextByContentDescription(description: String): String {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.SetText) &&
                candidate.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
        } ?: error("nenhum campo com descrição '$description'; textos: ${texts(this)}")
        return node.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    }

    private fun ShellTestActivity.toggleState(label: String): ToggleableState? =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.ToggleableState) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }?.config?.getOrNull(SemanticsProperties.ToggleableState)

    private fun ShellTestActivity.isSelectedInTopWindow(label: String): Boolean =
        roots(this).last().walk().any { node ->
            node.config.getOrNull(SemanticsProperties.Selected) == true &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    /** Abre a folha da embalagem pela linha (ou, sem [row], assume que a folha já está aberta). */
    private fun ShellTestActivity.openRow(row: String) {
        click(row)
        shows("QUAL EMBALAGEM?")
    }

    private fun ShellTestActivity.done() {
        click("Pronto")
        awaitNotShowing("QUAL EMBALAGEM?")
    }

    /** Preenche a folha aberta: embalagem livre ("Outra…") e preços. */
    private fun ShellTestActivity.fillOpenSheet(label: String? = null, natural: String? = null, cold: String? = null, single: String? = null, n: Int = 1) {
        if (label != null) {
            click("Outra…")
            setText("Embalagem", label)
        }
        if (natural != null) setTextByContentDescription("Preço natural da embalagem $n", natural)
        if (cold != null) setTextByContentDescription("Preço gelada da embalagem $n", cold)
        if (single != null) setTextByContentDescription("Preço da embalagem $n", single)
    }

    private fun ShellTestActivity.topTexts(): List<String> =
        roots(this).last().walk().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }.toList()

    private fun ShellTestActivity.rowDescriptions(): List<String> =
        roots(this).last().walk()
            .filter { it.config.contains(SemanticsActions.OnClick) }
            .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().asSequence() }
            .toList()

    private fun ShellTestActivity.dismissTopSheet() {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { it.config.contains(SemanticsActions.Dismiss) }
            ?: error("nenhuma folha com ação de fechar; textos: ${texts(this)}")
        check(node.config[SemanticsActions.Dismiss].action!!.invoke()) { "a folha recusou fechar" }
        settle()
        Thread.sleep(100)
        settle()
    }

    private fun ShellTestActivity.awaitNotShowing(label: String) {
        var tries = 0
        while (texts(this).any { it == label } && tries++ < 40) {
            Thread.sleep(25)
            settle()
        }
    }

    private fun ShellTestActivity.awaitEnabled(label: String) {
        var tries = 0
        while (tries++ < 40) {
            val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
                candidate.config.contains(SemanticsActions.OnClick) &&
                    candidate.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                    }
            }
            if (node != null && !node.config.contains(SemanticsProperties.Disabled)) return
            Thread.sleep(25)
            settle()
        }
    }

    @Test
    fun `shows count and out of stock line`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1-lata", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 650L, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1-fardo", "p1", "Fardo 12", naturalPriceCents = 6990L, coldPriceCents = 6990L, sortOrder = 2))

            repo.saveProduct(Product("p2", "cat-beer", "Brahma Litrão", isAlcoholic = true, inStock = true, sortOrder = 2))
            repo.saveVariant(
                ProductVariant(
                    id = "v2",
                    productId = "p2",
                    label = "1 L",
                    naturalPriceCents = 999L,
                    coldPriceCents = 999L,
                    hasReturnableDeposit = true,
                    depositPriceCents = 800L,
                ),
            )

            repo.saveProduct(Product("p3", "cat-beer", "Skol 350 ml", isAlcoholic = true, inStock = false, sortOrder = 3))
            repo.saveVariant(ProductVariant("v3", "p3", "Lata", naturalPriceCents = 450L, coldPriceCents = 490L))

            // Produto arquivado não entra na contagem nem aparece na lista.
            repo.saveProduct(Product("p4", "cat-beer", "Antarctica Antiga", active = false, inStock = false, sortOrder = 4))
            repo.saveVariant(ProductVariant("v4", "p4", "Lata", naturalPriceCents = 400L, coldPriceCents = null))
        }

        val activity = launchCardapio()
        activity.shows(
            "3 PRODUTOS · 1 EM FALTA",
            "Cardápio",
            "Cervejas",
            "+ Categoria",
            "+ Produto",
            "Heineken 350 ml",
            "Lata R$ 6,50 · Fardo 12 R$ 69,90",
            "Gelada ou natural",
            "Brahma Litrão",
            "R$ 9,99 · sem casco para trocar + R$ 8",
            "Skol 350 ml",
            "EM FALTA — o robô não oferece",
        )
        activity.doesNotShow("Antarctica Antiga")
    }

    @Test
    fun `switch marks product out of stock`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p-hnk", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true))
            repo.saveVariant(ProductVariant("v-lata", "p-hnk", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L))
        }

        val activity = launchCardapio()
        activity.shows("1 PRODUTO · 0 EM FALTA", "Heineken 350 ml")
        activity.doesNotShow("EM FALTA — o robô não oferece")

        activity.toggleSwitchByContentDescription("Estoque de Heineken 350 ml")

        val snap = awaitDb({ repo.snapshot() }, { it.product("p-hnk")?.inStock == false })
        assertFalse(
            "tocar no interruptor deve gravar inStock = false",
            snap.product("p-hnk")!!.inStock,
        )
        activity.shows("1 PRODUTO · 1 EM FALTA", "EM FALTA — o robô não oferece")
    }

    @Test
    fun `new product with two packages is saved`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
        }

        val activity = launchCardapio()
        activity.shows("Cervejas", "+ Produto")
        activity.click("+ Produto")
        activity.shows("Novo produto", "Nome do produto", "Nova embalagem", "Salvar produto")

        activity.setText("Nome do produto", "Heineken 350 ml")
        activity.openRow("Nova embalagem")
        activity.click("Lata")
        activity.fillOpenSheet(natural = "6,50", cold = "6,90")
        activity.done()
        activity.shows("Lata", "R$ 6,50", "R$ 6,90")

        activity.click("+ Adicionar embalagem")
        activity.shows("QUAL EMBALAGEM?")
        activity.fillOpenSheet(label = "Fardo 12", natural = "69,90", n = 2)
        activity.done()
        activity.shows("Fardo 12", "R$ 69,90")

        activity.click("Salvar produto")
        activity.shows("Produto salvo.", "Heineken 350 ml")

        val snap = awaitDb({ repo.snapshot() }, { it.products.size == 1 && it.variants.size == 2 })
        assertEquals(1, snap.products.size)
        val savedProduct = snap.products.single()
        assertEquals("Heineken 350 ml", savedProduct.name)
        assertEquals("cat-beer", savedProduct.categoryId)
        assertTrue(savedProduct.isAlcoholic)
        assertTrue(savedProduct.temperatureApplies)

        val variants = snap.variants
            .filter { it.productId == savedProduct.id }
            .sortedBy { it.sortOrder }
        assertEquals(2, variants.size)
        assertEquals("Lata", variants[0].label)
        assertEquals(650L, variants[0].naturalPriceCents)
        assertEquals(690L, variants[0].coldPriceCents)
        assertEquals("Fardo 12", variants[1].label)
        assertEquals(6990L, variants[1].naturalPriceCents)
        assertNull(variants[1].coldPriceCents)
    }

    @Test
    fun `invalid price is refused without saving`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
        }

        val activity = launchCardapio()
        activity.shows("Cervejas", "+ Produto")
        activity.click("+ Produto")
        activity.shows("Novo produto", "Salvar produto")

        activity.setText("Nome do produto", "Brahma 350 ml")
        activity.openRow("Nova embalagem")
        activity.click("Lata")
        activity.fillOpenSheet(natural = "abc")
        activity.done()
        activity.click("Salvar produto")
        activity.shows("Confira o preço")

        // A mensagem exata está dentro da folha da embalagem.
        activity.openRow("Lata")
        val expectedError = "Preço inválido. Ex.: 6,50"
        activity.shows(expectedError)
        val allRoots = roots(activity)
        assertTrue("folhas precisam continuar abertas após erro de preço", allRoots.size >= 3)
        val assertiveError = allRoots.drop(1).flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Assertive &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == expectedError }
                }
        }
        assertNotNull("mensagem de erro de preço deve aparecer com liveRegion Assertive", assertiveError)

        Thread.sleep(100)
        settle()
        val snap = runBlocking { repo.snapshot() }
        assertTrue("nenhum produto pode ser salvo com preço inválido", snap.products.isEmpty())
        assertTrue("nenhuma variação pode ser salva com preço inválido", snap.variants.isEmpty())
    }

    @Test
    fun `zero price and returnable without deposit are refused, thousands saved`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
        }

        val activity = launchCardapio()
        activity.shows("Cervejas", "+ Produto")
        activity.click("+ Produto")
        activity.shows("Novo produto", "Salvar produto")

        activity.setText("Nome do produto", "Brahma Litrão 1 L")
        activity.openRow("Nova embalagem")
        activity.fillOpenSheet(label = "1 L", natural = "0,00")
        activity.done()
        activity.click("Salvar produto")
        activity.openRow("1 L")
        activity.shows("O preço precisa ser maior que zero.")

        // Revisão Opus T4: casco ligado sem preço gravava R$ 0 e o robô dava o casco de graça.
        activity.fillOpenSheet(natural = "1.000")
        activity.click("Retornável (casco)")
        activity.shows("Preço do casco")
        activity.done()
        activity.click("Salvar produto")
        activity.openRow("1 L")
        activity.shows("Informe o preço do casco.")
        Thread.sleep(100)
        settle()
        val before = runBlocking { repo.snapshot() }
        assertTrue("nada pode ser salvo com casco sem preço", before.products.isEmpty() && before.variants.isEmpty())

        activity.setText("Preço do casco", "8")
        activity.done()
        activity.click("Salvar produto")
        activity.shows("Produto salvo.")

        val snap = awaitDb({ repo.snapshot() }, { it.variants.size == 1 })
        val variant = snap.variants.single()
        assertEquals(100_000L, variant.naturalPriceCents)
        assertTrue(variant.hasReturnableDeposit)
        assertEquals(800L, variant.depositPriceCents)
    }

    @Test
    fun `search finds across categories ignoring accents`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveCategory(Category("cat-soft", "Sem álcool", sortOrder = 2))
            repo.saveProduct(Product("p-beer", "cat-beer", "Heineken 350 ml", isAlcoholic = true))
            repo.saveVariant(ProductVariant("v-beer", "p-beer", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L))
            repo.saveProduct(Product("p-water", "cat-soft", "Água 500 ml", isAlcoholic = false))
            repo.saveVariant(ProductVariant("v-water", "p-water", "Garrafa", naturalPriceCents = 300L, coldPriceCents = 350L))
        }

        val activity = launchCardapio()
        // Primeira categoria selecionada por padrão: mostra Heineken e não mostra Água (de outra categoria).
        activity.shows("Cervejas", "Sem álcool", "Heineken 350 ml")
        activity.doesNotShow("Água 500 ml")

        activity.setTextByContentDescription("Buscar bebida, gelo, combo…", "agua")

        activity.shows("Água 500 ml")
        activity.doesNotShow("Heineken 350 ml")
    }

    @Test
    fun `category creation, temperature off clearing cold price, and archiving work end to end`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p-gelo", "cat-beer", "Gelo 5 kg", temperatureApplies = true))
            repo.saveVariant(ProductVariant("v-gelo", "p-gelo", "5 kg", naturalPriceCents = 1400L, coldPriceCents = 1600L))
        }

        val activity = launchCardapio()
        activity.shows("Cervejas", "Gelo 5 kg")

        // 1) Criar categoria nova via chip "+ Categoria".
        activity.click("+ Categoria")
        activity.shows("Nova categoria", "Nome da categoria", "Salvar categoria")
        activity.setText("Nome da categoria", "Gelo e carvão")
        activity.setText("Ordem", "2")
        activity.click("Salvar categoria")
        activity.shows("Categoria salva.", "Gelo e carvão")
        activity.awaitNotShowing("Nova categoria")
        val afterCat = awaitDb({ repo.snapshot() }, { snap -> snap.categories.any { it.name == "Gelo e carvão" } })
        val createdCat = afterCat.categories.single { it.name == "Gelo e carvão" }
        assertTrue(createdCat.active)
        assertEquals(2, createdCat.sortOrder)

        // 2) Voltar para Cervejas, editar Gelo 5 kg, desligar "Vende gelada/natural" -> coldPriceCents vira null.
        activity.awaitEnabled("Cervejas")
        activity.click("Cervejas")
        activity.shows("Gelo 5 kg")
        activity.awaitEnabled("Gelo 5 kg")
        activity.click("Gelo 5 kg")
        activity.shows("Editar produto", "Vende gelada/natural", "Gelada")

        activity.click("Vende gelada/natural")
        activity.doesNotShow("Gelada")
        activity.openRow("5 kg")
        assertEquals("14,00", activity.editableTextByContentDescription("Preço da embalagem 1"))
        activity.done()
        activity.click("Salvar produto")
        activity.shows("Produto salvo.")
        activity.awaitNotShowing("Editar produto")

        val afterTempOff = awaitDb(
            { repo.snapshot() },
            { snap -> snap.product("p-gelo")?.temperatureApplies == false && snap.variant("v-gelo")?.coldPriceCents == null },
        )
        assertFalse(afterTempOff.product("p-gelo")!!.temperatureApplies)
        assertEquals(1400L, afterTempOff.variant("v-gelo")!!.naturalPriceCents)
        assertNull(afterTempOff.variant("v-gelo")!!.coldPriceCents)

        // 3) Tirar do cardápio -> arquiva (active = false) sem apagar do banco.
        activity.awaitEnabled("Gelo 5 kg")
        activity.click("Gelo 5 kg")
        activity.shows("Editar produto", "Tirar do cardápio")
        activity.awaitEnabled("Tirar do cardápio")
        activity.click("Tirar do cardápio")
        activity.shows("Tirar do cardápio?", "Confirmar")
        activity.awaitEnabled("Confirmar")
        activity.click("Confirmar")

        val afterArchive = awaitDb({ repo.snapshot() }, { it.product("p-gelo")?.active == false })
        assertNotNull("tirar do cardápio não pode apagar o produto do banco", afterArchive.product("p-gelo"))
        assertFalse(afterArchive.product("p-gelo")!!.active)
        activity.shows("0 PRODUTOS · 0 EM FALTA")
        activity.awaitNotShowing("Editar produto")
        activity.doesNotShow("Gelo 5 kg")
    }

    @Test
    fun `new product starts with alcohol on and existing non-alcoholic keeps it off`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p-agua", "cat-beer", "Água 500 ml", isAlcoholic = false, sortOrder = 1))
            repo.saveVariant(ProductVariant("v-agua", "p-agua", "Garrafa", naturalPriceCents = 300L, coldPriceCents = 350L))
        }

        val activity = launchCardapio()
        activity.shows("Cervejas", "Água 500 ml", "+ Produto")

        activity.click("+ Produto")
        activity.shows("Novo produto", "Tem álcool (+18)", "Já vem ligado em produto novo")
        activity.doesNotShow("Copiar produto")
        assertEquals(ToggleableState.On, activity.toggleState("Tem álcool (+18)"))

        activity.setText("Nome do produto", "Skol 350 ml")
        activity.openRow("Nova embalagem")
        activity.click("Lata")
        activity.fillOpenSheet(natural = "4,50")
        activity.done()
        activity.click("Salvar produto")
        activity.awaitNotShowing("Novo produto")

        val snap = awaitDb({ repo.snapshot() }, { it.products.any { prod -> prod.name == "Skol 350 ml" } })
        assertTrue(
            "produto novo deve gravar isAlcoholic = true por padrão",
            snap.products.single { it.name == "Skol 350 ml" }.isAlcoholic,
        )

        // Produto existente sem álcool mantém desligado ao abrir para editar.
        activity.awaitEnabled("Água 500 ml")
        activity.click("Água 500 ml")
        activity.shows("Editar produto", "Tem álcool (+18)")
        activity.doesNotShow("Já vem ligado em produto novo")
        assertEquals(ToggleableState.Off, activity.toggleState("Tem álcool (+18)"))
    }

    @Test
    fun `stock switch requires count when empty, steps with plus and minus, and turning off saves null`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
        }

        val activity = launchCardapio()
        activity.shows("Cervejas", "+ Produto")
        activity.click("+ Produto")
        activity.shows("Novo produto")

        activity.setText("Nome do produto", "Heineken 350 ml")
        activity.openRow("Nova embalagem")
        activity.click("Lata")
        activity.fillOpenSheet(natural = "6,50")
        activity.shows("Estoque acabando")

        assertEquals(ToggleableState.Off, activity.toggleState("Estoque acabando"))
        activity.doesNotShow("Quantas ainda tem?")

        activity.click("Estoque acabando")
        assertEquals(ToggleableState.On, activity.toggleState("Estoque acabando"))
        activity.shows(
            "Quantas ainda tem?",
            "Cada pedido do robô desconta na hora. No zero ele para de vender esta embalagem.",
        )
        assertEquals("", activity.editableTextByContentDescription("Quantas ainda tem da embalagem 1"))
        activity.done()

        // Salvar com estoque ligado sem número mostra erro e não grava.
        activity.click("Salvar produto")
        activity.shows("Diga quantas ainda tem")
        activity.openRow("Lata")
        val expectedError = "Diga quantas ainda tem."
        activity.shows(expectedError)
        val allRoots = roots(activity)
        assertTrue("folhas precisam continuar abertas após erro de estoque", allRoots.size >= 3)
        val assertiveError = allRoots.drop(1).flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Assertive &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == expectedError }
                }
        }
        assertNotNull("erro de estoque deve ter liveRegion Assertive", assertiveError)
        Thread.sleep(100)
        settle()
        assertTrue("nada pode ser salvo com estoque ligado sem número", runBlocking { repo.snapshot().products }.isEmpty())

        // Número acima do teto também é recusado sem salvar; limpar volta ao campo vazio.
        activity.setTextByContentDescription("Quantas ainda tem da embalagem 1", "100000")
        activity.done()
        activity.click("Salvar produto")
        activity.openRow("Lata")
        activity.shows("Informe um número entre 0 e 99.999.")
        activity.setTextByContentDescription("Quantas ainda tem da embalagem 1", "")

        // + e − ajustam o número e Salvar grava stockCount.
        activity.click("+")
        assertEquals("1", activity.editableTextByContentDescription("Quantas ainda tem da embalagem 1"))
        activity.click("+")
        activity.click("+")
        assertEquals("3", activity.editableTextByContentDescription("Quantas ainda tem da embalagem 1"))
        activity.click("−")
        assertEquals("2", activity.editableTextByContentDescription("Quantas ainda tem da embalagem 1"))
        activity.done()
        activity.shows("Restam 2")

        activity.click("Salvar produto")
        activity.awaitNotShowing("Novo produto")

        val snapWithStock = awaitDb({ repo.snapshot() }, { it.variants.singleOrNull()?.stockCount == 2 })
        assertEquals(2, snapWithStock.variants.single().stockCount)
        activity.shows("Heineken 350 ml", "Restam 2")

        // Desligar "Estoque acabando" e salvar grava null.
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Restam 2")
        activity.openRow("Lata")
        assertEquals(ToggleableState.On, activity.toggleState("Estoque acabando"))
        assertEquals("2", activity.editableTextByContentDescription("Quantas ainda tem da embalagem 1"))

        activity.click("Estoque acabando")
        assertEquals(ToggleableState.Off, activity.toggleState("Estoque acabando"))
        activity.doesNotShow("Quantas ainda tem?")
        activity.done()
        activity.click("Salvar produto")
        activity.awaitNotShowing("Editar produto")

        val snapWithoutStock = awaitDb({ repo.snapshot() }, { it.variants.singleOrNull()?.stockCount == null })
        assertNull(snapWithoutStock.variants.single().stockCount)
        activity.awaitNotShowing("Restam 2")
        activity.doesNotShow("Restam 2")
    }

    @Test
    fun `tapping a row opens only that packaging sheet, Pronto applies and closing discards`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L, sortOrder = 0))
            repo.saveVariant(ProductVariant("v2", "p1", "Fardo com 12", naturalPriceCents = 6990L, coldPriceCents = 7490L, sortOrder = 1))
        }

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Natural", "Gelada", "R$ 6,50", "R$ 74,90")
        activity.doesNotShow("QUAL EMBALAGEM?")

        activity.openRow("Lata")
        activity.shows("Tem agora", "Deixe o preço vazio se não vende essa temperatura.", "Remover embalagem")
        assertTrue("chip Lata marcado", activity.isSelectedInTopWindow("Lata"))

        // Fechar sem "Pronto" descarta a edição.
        activity.setTextByContentDescription("Preço natural da embalagem 1", "9,99")
        activity.dismissTopSheet()
        activity.awaitNotShowing("QUAL EMBALAGEM?")
        activity.doesNotShow("R$ 9,99")
        activity.shows("R$ 6,50")

        // "Pronto" aplica na linha (mas o banco só muda no Salvar do produto).
        activity.openRow("Lata")
        activity.setTextByContentDescription("Preço natural da embalagem 1", "9,99")
        activity.done()
        activity.shows("R$ 9,99")
        assertEquals(650L, runBlocking { repo.snapshot() }.variant("v1")!!.naturalPriceCents)
        activity.click("Salvar produto")
        val snap = awaitDb({ repo.snapshot() }, { it.variant("v1")?.naturalPriceCents == 999L })
        assertEquals(999L, snap.variant("v1")!!.naturalPriceCents)
        assertEquals(690L, snap.variant("v1")!!.coldPriceCents)
    }

    @Test
    fun `Tem agora off saves the temperature as out of stock and the row warns`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Long neck", naturalPriceCents = 690L, coldPriceCents = 790L))
        }

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.openRow("Long neck")
        activity.toggleSwitchByContentDescription("Gelada tem agora da embalagem 1")
        activity.done()
        activity.shows("Gelada em falta")
        activity.click("Salvar produto")

        val snap = awaitDb({ repo.snapshot() }, { it.variant("v1")?.coldInStock == false })
        assertFalse(snap.variant("v1")!!.coldInStock)
        assertTrue(snap.variant("v1")!!.naturalInStock)
        assertEquals(790L, snap.variant("v1")!!.coldPriceCents)
    }

    private fun seedCountedProduct(repo: RoomCatalogRepository) = runBlocking {
        repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
        repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, sortOrder = 1))
        repo.saveVariant(
            ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L, stockCount = 5, sortOrder = 0),
        )
    }

    @Test
    fun `saving without touching the count keeps what the robot sold while the sheet was open`() {
        val repo = RoomCatalogRepository(db)
        seedCountedProduct(repo)

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Restam 5")

        // Com a folha aberta, o robô vende 2 (desconto real do banco, como o OrderStore faz).
        assertEquals(1, runBlocking { db.catalog().decrementStock("v1", 2) })
        assertEquals(3, runBlocking { repo.snapshot() }.variant("v1")!!.stockCount)

        // A dona só muda o preço e salva, sem tocar na contagem.
        activity.openRow("Lata")
        activity.setTextByContentDescription("Preço natural da embalagem 1", "7,00")
        activity.done()
        activity.click("Salvar produto")

        val snap = awaitDb({ repo.snapshot() }, { it.variant("v1")?.naturalPriceCents == 700L })
        assertEquals(700L, snap.variant("v1")!!.naturalPriceCents)
        assertEquals("a venda do robô não pode ser desfeita", 3, snap.variant("v1")!!.stockCount)
    }

    @Test
    fun `saving a count the owner typed wins over what the robot sold`() {
        val repo = RoomCatalogRepository(db)
        seedCountedProduct(repo)

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Restam 5")

        assertEquals(1, runBlocking { db.catalog().decrementStock("v1", 2) })

        activity.openRow("Lata")
        activity.setTextByContentDescription("Quantas ainda tem da embalagem 1", "10")
        activity.done()
        activity.click("Salvar produto")

        val snap = awaitDb({ repo.snapshot() }, { it.variant("v1")?.stockCount == 10 })
        assertEquals(10, snap.variant("v1")!!.stockCount)
    }

    private fun seedSuggestionCategories(repo: RoomCatalogRepository) = runBlocking {
        repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
        repo.saveCategory(Category("cat-lata", "Cervejas em lata", sortOrder = 2))
        repo.saveCategory(Category("cat-agua", "Água", sortOrder = 3))
    }

    private fun ShellTestActivity.suggestionNamesShown(): List<String> {
        val shown = texts(this).toSet()
        return ProductSuggestions.ALL.map { it.name }.filter { it in shown }
    }

    @Test
    fun `two letters show up to six name suggestions and one letter shows none`() {
        val repo = RoomCatalogRepository(db)
        seedSuggestionCategories(repo)

        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")

        activity.setText("Nome do produto", "s")
        assertTrue("1 letra não sugere nada", activity.suggestionNamesShown().isEmpty())

        activity.setText("Nome do produto", "sk")
        val expected = ProductSuggestions.suggest("sk")
        assertTrue(expected.isNotEmpty() && expected.size <= 6)
        activity.shows(expected.first().name)
        assertEquals(expected.map { it.name }.toSet(), activity.suggestionNamesShown().toSet())
        activity.shows("tem álcool")
    }

    @Test
    fun `tapping a suggestion fills name, category and alcohol but never the price`() {
        val repo = RoomCatalogRepository(db)
        seedSuggestionCategories(repo)

        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")
        assertTrue("começa na primeira categoria", activity.isSelectedInTopWindow("Cervejas"))

        activity.setText("Nome do produto", "skol lata")
        val pick = ProductSuggestions.suggest("skol lata").first()
        val expectedCategory = ProductSuggestions.bestCategory(pick.kind, listOf("Cervejas", "Cervejas em lata", "Água"))
        assertEquals("Cervejas em lata", expectedCategory)
        activity.click(pick.name)

        assertEquals(pick.name, activity.editableText("Nome do produto"))
        assertTrue(activity.isSelectedInTopWindow("Cervejas em lata"))
        assertEquals(ToggleableState.On, activity.toggleState("Tem álcool (+18)"))
        assertTrue("a lista some depois da escolha", activity.suggestionNamesShown().isEmpty())
        // O preço continua com a dona: a embalagem segue vazia.
        activity.shows("Nova embalagem")
        activity.openRow("Nova embalagem")
        assertEquals("", activity.editableTextByContentDescription("Preço natural da embalagem 1"))
        assertEquals("", activity.editableTextByContentDescription("Preço gelada da embalagem 1"))
    }

    @Test
    fun `agua suggestion turns alcohol off`() {
        val repo = RoomCatalogRepository(db)
        seedSuggestionCategories(repo)

        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")
        assertEquals(ToggleableState.On, activity.toggleState("Tem álcool (+18)"))

        activity.setText("Nome do produto", "agua")
        val pick = ProductSuggestions.suggest("agua").first()
        assertFalse(pick.alcoholic)
        activity.click(pick.name)

        assertEquals(ToggleableState.Off, activity.toggleState("Tem álcool (+18)"))
        assertTrue(activity.isSelectedInTopWindow("Água"))
    }

    @Test
    fun `a suggestion does not override the category or alcohol the owner already chose`() {
        val repo = RoomCatalogRepository(db)
        seedSuggestionCategories(repo)

        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")
        activity.click("Água")
        activity.click("Tem álcool (+18)")
        assertEquals(ToggleableState.Off, activity.toggleState("Tem álcool (+18)"))

        activity.setText("Nome do produto", "sk")
        val pick = ProductSuggestions.suggest("sk").first()
        activity.click(pick.name)

        assertEquals(pick.name, activity.editableText("Nome do produto"))
        assertTrue("categoria escolhida pela dona fica", activity.isSelectedInTopWindow("Água"))
        assertEquals(ToggleableState.Off, activity.toggleState("Tem álcool (+18)"))
    }

    private fun seedTwoPackages(repo: RoomCatalogRepository, inStock: Boolean = true) = runBlocking {
        repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
        repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = inStock, sortOrder = 1))
        repo.saveVariant(ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L, sortOrder = 0))
        repo.saveVariant(
            ProductVariant("v2", "p1", "Fardo com 12", naturalPriceCents = 4290L, coldPriceCents = 4790L, stockCount = 3, sortOrder = 1),
        )
    }

    @Test
    fun `row description says which price is natural and which is gelada, and hides the chevron`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = null, sortOrder = 0))
            repo.saveVariant(
                ProductVariant("v2", "p1", "Fardo com 12", naturalPriceCents = 4290L, coldPriceCents = 4790L, stockCount = 3, sortOrder = 1),
            )
        }
        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Fardo com 12")

        val descriptions = activity.rowDescriptions()
        assertTrue(
            "descrições: $descriptions",
            "Fardo com 12. Natural R$ 42,90. Gelada R$ 47,90. Restam 3. Toque para editar" in descriptions,
        )
        assertTrue(
            "preço vazio vira 'não vende': $descriptions",
            "Lata. Natural R$ 6,50. não vende gelada. Toque para editar" in descriptions,
        )
        activity.doesNotShow("›")
    }

    @Test
    fun `table rows show Natural em falta and Esgotado`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, sortOrder = 1))
            repo.saveVariant(
                ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L, naturalInStock = false, sortOrder = 0),
            )
            repo.saveVariant(
                ProductVariant("v2", "p1", "Fardo com 12", naturalPriceCents = 4290L, coldPriceCents = 4790L, stockCount = 0, sortOrder = 1),
            )
        }
        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Fardo com 12")
        val top = activity.topTexts()
        assertTrue("Natural em falta na linha da Lata: $top", "Natural em falta" in top)
        assertTrue("Esgotado na linha do Fardo: $top", "Esgotado" in top)
    }

    @Test
    fun `table follows the cardapio - product em falta beats Esgotado and a temperature without price is not em falta`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = false, sortOrder = 1))
            repo.saveVariant(
                ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = null, coldInStock = false, sortOrder = 0),
            )
            repo.saveVariant(
                ProductVariant("v2", "p1", "Fardo com 12", naturalPriceCents = 4290L, coldPriceCents = 4790L, stockCount = 0, sortOrder = 1),
            )
        }
        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Fardo com 12")
        val top = activity.topTexts()
        assertTrue("Em falta do produto aparece: $top", top.count { it == "Em falta" } == 2)
        assertFalse("Esgotado não aparece com produto em falta: $top", "Esgotado" in top)
    }

    @Test
    fun `a temperature without price is never marked em falta in the table`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, sortOrder = 1))
            repo.saveVariant(
                ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = null, coldInStock = false, sortOrder = 0),
            )
        }
        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Lata")
        val top = activity.topTexts()
        assertFalse("Gelada em falta não aparece sem preço gelada: $top", "Gelada em falta" in top)
        assertFalse("Em falta não aparece: $top", "Em falta" in top)
    }

    @Test
    fun `Remover embalagem drops the row only after Salvar produto`() {
        val repo = RoomCatalogRepository(db)
        seedTwoPackages(repo)

        // Fechar sem salvar mantém a embalagem.
        var activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.openRow("Fardo com 12")
        activity.click("Remover embalagem")
        activity.awaitNotShowing("QUAL EMBALAGEM?")
        assertFalse("linha some na tela", activity.topTexts().contains("Fardo com 12"))
        activity.dismissTopSheet()
        Thread.sleep(100)
        settle()
        assertTrue("sem salvar, a embalagem continua ativa", runBlocking { repo.snapshot() }.variant("v2")!!.active)
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Fardo com 12")

        // Remover e salvar desativa.
        activity.openRow("Fardo com 12")
        activity.click("Remover embalagem")
        activity.awaitNotShowing("QUAL EMBALAGEM?")
        activity.click("Salvar produto")
        val snap = awaitDb({ repo.snapshot() }, { it.variant("v2")?.active == false })
        assertFalse(snap.variant("v2")!!.active)
        assertTrue(snap.variant("v1")!!.active)
    }

    @Test
    fun `saving with an incomplete packaging announces it on the product screen and names what is missing`() {
        val repo = RoomCatalogRepository(db)
        runBlocking { repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1)) }

        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")
        activity.setText("Nome do produto", "Brahma 350 ml")
        activity.openRow("Nova embalagem")
        activity.click("Lata")
        activity.done()
        activity.click("Salvar produto")

        val notice = "Confira as embalagens marcadas em vermelho."
        activity.shows(notice, "Falta o preço")
        val announced = roots(activity).last().walk().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Assertive &&
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == notice }
        }
        assertNotNull("aviso com liveRegion Assertive na tela do produto", announced)
        assertTrue(runBlocking { repo.snapshot().products }.isEmpty())
    }

    @Test
    fun `editing an existing product does not open the suggestion list by itself, typing does`() {
        val repo = RoomCatalogRepository(db)
        seedCountedProduct(repo)
        assertTrue(
            "o nome salvo precisa casar com sugestões, senão o teste não prova nada",
            ProductSuggestions.suggest("Heineken 350 ml").isNotEmpty(),
        )

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto")
        assertTrue("nenhuma sugestão sem digitar", activity.suggestionNamesShown().isEmpty())

        activity.setText("Nome do produto", "Heinek")
        assertTrue("digitar abre a lista", activity.suggestionNamesShown().isNotEmpty())
    }

    @Test
    fun `a suggestion never sends the product to a hidden category`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveCategory(Category("cat-lata", "Cervejas em lata", sortOrder = 2, active = false))
        }
        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")
        activity.setText("Nome do produto", "skol lata")
        val pick = ProductSuggestions.suggest("skol lata").first()
        activity.click(pick.name)

        assertEquals(pick.name, activity.editableText("Nome do produto"))
        assertTrue("fica em Cervejas (ativa)", activity.isSelectedInTopWindow("Cervejas"))
        assertFalse("não vai para a oculta", activity.isSelectedInTopWindow("Cervejas em lata (oculta)"))
    }

    @Test
    fun `the incomplete packaging notice is announced again on every Salvar`() {
        val repo = RoomCatalogRepository(db)
        runBlocking { repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1)) }
        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")
        activity.setText("Nome do produto", "Brahma 350 ml")
        activity.openRow("Nova embalagem")
        activity.click("Lata")
        activity.done()

        fun notice(): String? = roots(activity).last().walk().firstNotNullOfOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                .firstOrNull { it.startsWith("Confira as embalagens marcadas em vermelho.") }
        }
        activity.click("Salvar produto")
        val first = notice()
        assertNotNull(first)
        activity.click("Salvar produto")
        val second = notice()
        assertNotNull(second)
        assertTrue("o texto muda para o leitor de tela reanunciar: [$first] [$second]", first != second)
    }

    @Test
    fun `Outra shows the free text field and an old label opens already on Outra`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Guaraná", isAlcoholic = false, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Garrafa 2 L", naturalPriceCents = 900L, coldPriceCents = 990L, sortOrder = 0))
            repo.saveVariant(ProductVariant("v2", "p1", "Lata", naturalPriceCents = 450L, coldPriceCents = 490L, sortOrder = 1))
        }

        val activity = launchCardapio()
        activity.awaitEnabled("Guaraná")
        activity.click("Guaraná")

        activity.openRow("Garrafa 2 L")
        assertTrue("Outra… marcado para rótulo antigo", activity.isSelectedInTopWindow("Outra…"))
        assertEquals("Garrafa 2 L", activity.editableText("Embalagem"))
        activity.done()

        activity.openRow("Lata")
        assertFalse(activity.isSelectedInTopWindow("Outra…"))
        assertTrue(activity.findTextFields("Embalagem").isEmpty())
        activity.click("Outra…")
        assertTrue(activity.isSelectedInTopWindow("Outra…"))
        assertEquals("Lata", activity.editableText("Embalagem"))
    }

    @Test
    fun `without gelada and natural the sheet has a single price`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Gelo 5 kg", temperatureApplies = false, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Unidade", naturalPriceCents = 1400L, coldPriceCents = null))
        }

        val activity = launchCardapio()
        activity.awaitEnabled("Gelo 5 kg")
        activity.click("Gelo 5 kg")
        activity.openRow("Unidade")
        assertEquals("14,00", activity.editableTextByContentDescription("Preço da embalagem 1"))
        activity.doesNotShow("Gelada", "Natural")
        activity.shows("Tem agora")
    }

    @Test
    fun `copy product opens new sheet with copia name, copied details, new ids, and stock off`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveCategory(Category("cat-soft", "Sem álcool", sortOrder = 2))
            repo.saveProduct(
                Product(
                    id = "p-orig",
                    categoryId = "cat-soft",
                    name = "Água Tônica",
                    isAlcoholic = false,
                    isCombo = false,
                    temperatureApplies = true,
                    inStock = true,
                    sortOrder = 1,
                ),
            )
            repo.saveVariant(
                ProductVariant(
                    id = "v-orig",
                    productId = "p-orig",
                    label = "1 L",
                    naturalPriceCents = 999L,
                    coldPriceCents = 1099L,
                    hasReturnableDeposit = true,
                    depositPriceCents = 800L,
                    stockCount = 5,
                    sortOrder = 0,
                ),
            )
        }

        val activity = launchCardapio()
        activity.shows("Cervejas", "Sem álcool")
        activity.click("Sem álcool")
        activity.shows("Água Tônica", "Restam 5")

        activity.click("Água Tônica")
        activity.shows("Editar produto", "Copiar produto", "Salvar produto")

        activity.click("Copiar produto")
        activity.shows("Novo produto", "Salvar produto")
        activity.doesNotShow("Copiar produto", "Tirar do cardápio", "Quantas ainda tem?")

        assertEquals("Água Tônica (cópia)", activity.editableText("Nome do produto"))
        assertTrue("cópia deve manter a categoria original", activity.isSelectedInTopWindow("Sem álcool"))
        assertEquals(ToggleableState.Off, activity.toggleState("Tem álcool (+18)"))
        assertEquals(ToggleableState.On, activity.toggleState("Vende gelada/natural"))
        activity.shows("1 L", "R$ 9,99", "R$ 10,99")

        activity.openRow("1 L")
        assertEquals("1 L", activity.editableText("Embalagem"))
        assertEquals("9,99", activity.editableTextByContentDescription("Preço natural da embalagem 1"))
        assertEquals("10,99", activity.editableTextByContentDescription("Preço gelada da embalagem 1"))
        assertEquals(ToggleableState.On, activity.toggleState("Retornável (casco)"))
        assertEquals("8,00", activity.editableText("Preço do casco"))
        assertEquals(ToggleableState.Off, activity.toggleState("Estoque acabando"))
        activity.done()

        activity.click("Salvar produto")
        activity.awaitNotShowing("Novo produto")

        val snap = awaitDb({ repo.snapshot() }, { it.products.size == 2 && it.variants.size == 2 })
        val originalProduct = snap.product("p-orig")
        assertNotNull(originalProduct)
        assertEquals("Água Tônica", originalProduct!!.name)
        assertEquals(5, snap.variant("v-orig")!!.stockCount)

        val copiedProduct = snap.products.single { it.id != "p-orig" }
        assertEquals("Água Tônica (cópia)", copiedProduct.name)
        assertEquals("cat-soft", copiedProduct.categoryId)
        assertFalse(copiedProduct.isAlcoholic)
        assertTrue(copiedProduct.temperatureApplies)
        assertTrue(copiedProduct.inStock)

        val copiedVariant = snap.variants.single { it.productId == copiedProduct.id }
        assertTrue("cópia precisa gerar id novo para a embalagem", copiedVariant.id != "v-orig")
        assertEquals("1 L", copiedVariant.label)
        assertEquals(999L, copiedVariant.naturalPriceCents)
        assertEquals(1099L, copiedVariant.coldPriceCents)
        assertTrue(copiedVariant.hasReturnableDeposit)
        assertEquals(800L, copiedVariant.depositPriceCents)
        assertNull("contagem de estoque deve começar desligada na cópia", copiedVariant.stockCount)
    }

    @Test
    fun `cardapio shows Restam 3, Esgotado, and Em falta wins over stock count`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))

            repo.saveProduct(Product("p-low", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true, sortOrder = 1))
            repo.saveVariant(
                ProductVariant(
                    id = "v-low",
                    productId = "p-low",
                    label = "Lata",
                    naturalPriceCents = 650L,
                    coldPriceCents = 690L,
                    stockCount = 3,
                ),
            )

            repo.saveProduct(Product("p-zero", "cat-beer", "Brahma 350 ml", isAlcoholic = true, inStock = true, sortOrder = 2))
            repo.saveVariant(
                ProductVariant(
                    id = "v-zero",
                    productId = "p-zero",
                    label = "Lata",
                    naturalPriceCents = 490L,
                    coldPriceCents = 550L,
                    stockCount = 0,
                ),
            )

            repo.saveProduct(Product("p-missing", "cat-beer", "Skol 350 ml", isAlcoholic = true, inStock = false, sortOrder = 3))
            repo.saveVariant(
                ProductVariant(
                    id = "v-missing",
                    productId = "p-missing",
                    label = "Lata",
                    naturalPriceCents = 450L,
                    coldPriceCents = 490L,
                    stockCount = 4,
                ),
            )
        }

        val activity = launchCardapio()
        activity.shows(
            "Heineken 350 ml",
            "Restam 3",
            "Brahma 350 ml",
            "Esgotado",
            "Skol 350 ml",
            "EM FALTA — o robô não oferece",
        )
        activity.doesNotShow("Restam 4")
    }
}
