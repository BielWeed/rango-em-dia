package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Onde o dono configura a "Taxa para o resto da cidade": dentro de "Bairros e taxas". */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class CityFeeSettingsScreenTest : ShellHarness() {
    private val explanation =
        "Cobrada de quem mora fora dos bairros da lista. Deixe em branco para atender só os bairros da lista."

    private fun launchAdega(): ShellTestActivity =
        launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))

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

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")
        check(node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))) {
            "o campo '$label' recusou '$value'"
        }
        settle()
    }

    private fun seed(cityFee: Long? = null): RoomStoreRepository = runBlocking {
        val repo = RoomStoreRepository(db)
        repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = cityFee))
        repo.saveNeighborhood(Neighborhood("b1", "Centro", 500L, sortOrder = 1))
        repo
    }

    @Test
    fun `sheet explains the city fee and saves it in cents`() {
        val repo = seed()
        val activity = launchAdega()
        activity.click("Bairros e taxas")
        activity.shows("Taxa para o resto da cidade", explanation)

        activity.setText("Taxa para o resto da cidade", "9,50")
        activity.click("Salvar taxa")

        val saved = awaitDb({ repo.settings() }, { it.cityDeliveryFeeCents != null })
        assertEquals(950L, saved.cityDeliveryFeeCents)
        activity.shows("Taxa do resto da cidade salva.", "Salvar taxa")
    }

    @Test
    fun `zero is saved as free delivery and blank removes the fee`() {
        val repo = seed(cityFee = 900L)
        val activity = launchAdega()
        activity.click("Bairros e taxas")

        activity.setText("Taxa para o resto da cidade", "0,00")
        activity.click("Salvar taxa")
        assertEquals(0L, awaitDb({ repo.settings() }, { it.cityDeliveryFeeCents == 0L }).cityDeliveryFeeCents)

        activity.setText("Taxa para o resto da cidade", "")
        activity.click("Salvar taxa")
        assertNull(awaitDb({ repo.settings() }, { it.cityDeliveryFeeCents == null }).cityDeliveryFeeCents)
    }

    @Test
    fun `garbage is refused and the stored fee stays`() {
        val repo = seed(cityFee = 900L)
        val activity = launchAdega()
        activity.click("Bairros e taxas")

        activity.setText("Taxa para o resto da cidade", "abc")
        activity.click("Salvar taxa")
        activity.shows("Valor inválido. Ex.: 7,00")
        assertEquals(900L, runBlocking { repo.settings() }.cityDeliveryFeeCents)
    }
}
