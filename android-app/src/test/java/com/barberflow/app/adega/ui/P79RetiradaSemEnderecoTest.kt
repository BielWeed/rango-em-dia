package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomLojaRepository
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** P79 item 3: ligar "Retirada na casa" com endereço em branco pede o endereço antes de ativar. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class P79RetiradaSemEnderecoTest : ShellHarness() {

    private val now = 1_797_540_000_000L

    private fun launchAdega(): ShellTestActivity =
        launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))

    private fun recreateActivity(): ShellTestActivity {
        ShellTestActivity.initial = null
        val active = requireNotNull(controller)
        active.recreate()
        settle()
        return active.get()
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

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.toggleState(label: String): ToggleableState? =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.ToggleableState) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }?.config?.getOrNull(SemanticsProperties.ToggleableState)

    @Test
    fun `toggling pickup on with blank address opens sheet without enabling and refuses blank save`() {
        val lojaRepo = RoomLojaRepository(db)
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })

        val activity = launchAdega()
        activity.shows("Retirada na casa")
        assertEquals(ToggleableState.Off, activity.toggleState("Retirada na casa"))

        activity.click("Retirada na casa")
        activity.shows("O robô manda este endereço para quem escolher retirar na casa.", "Salvar", "Cancelar")
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })
        assertFalse(runBlocking { db.restaurante().casa()?.retiradaAtiva ?: false })

        activity.click("Salvar")
        activity.shows("Escreva o endereço para ligar a retirada.")
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })
        assertFalse(runBlocking { db.restaurante().casa()?.retiradaAtiva ?: false })
    }

    @Test
    fun `canceling house address sheet leaves pickup off and clears activation intent`() {
        val lojaRepo = RoomLojaRepository(db)
        val activity = launchAdega()
        activity.shows("Retirada na casa")

        activity.click("Retirada na casa")
        activity.shows("O robô manda este endereço para quem escolher retirar na casa.", "Cancelar")
        activity.click("Cancelar")
        activity.doesNotShow("O robô manda este endereço para quem escolher retirar na casa.")

        assertEquals(ToggleableState.Off, activity.toggleState("Retirada na casa"))
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })
        assertEquals("", runBlocking { lojaRepo.loja("cli-1", now).enderecoDaCasa })

        // Abrir "Endereço da casa" depois e salvar endereço não deve ligar retirada por resto da intenção anterior.
        activity.click("Endereço da casa")
        activity.setText("Endereço da casa", "Rua Central, 50")
        activity.click("Salvar")
        awaitDb({ lojaRepo.loja("cli-1", now).enderecoDaCasa }, { it == "Rua Central, 50" })
        activity.shows("Endereço da casa salvo.")
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })
        assertEquals(ToggleableState.Off, activity.toggleState("Retirada na casa"))
    }

    @Test
    fun `saving address from pickup toggle writes both address and pickup in a single write`() {
        val lojaRepo = RoomLojaRepository(db)
        val sqlDb = db.openHelper.writableDatabase
        sqlDb.execSQL("CREATE TABLE _rest_writes (n INTEGER)")
        sqlDb.execSQL("CREATE TRIGGER _count_rest_ins AFTER INSERT ON restaurante BEGIN INSERT INTO _rest_writes VALUES (1); END")
        sqlDb.execSQL("CREATE TRIGGER _count_rest_upd AFTER UPDATE ON restaurante BEGIN INSERT INTO _rest_writes VALUES (1); END")
        fun countWrites(): Int = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM _rest_writes").use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

        val activity = launchAdega()
        activity.shows("Retirada na casa")
        activity.click("Retirada na casa")
        activity.shows("O robô manda este endereço para quem escolher retirar na casa.")
        assertEquals("abrir a folha não grava nada no banco", 0, countWrites())

        activity.setText("Endereço da casa", "Rua do Mercado, 120, Centro")
        activity.click("Salvar")

        val casa = awaitDb({ db.restaurante().casa() }, { it?.retiradaAtiva == true && it.enderecoDaCasa == "Rua do Mercado, 120, Centro" })
        assertTrue(casa?.retiradaAtiva == true)
        assertEquals("Rua do Mercado, 120, Centro", casa?.enderecoDaCasa)
        assertEquals(Prazo(20, 30), runBlocking { lojaRepo.loja("cli-1", now).retirada })
        assertEquals("endereço e retirada devem ser gravados na mesma gravação", 1, countWrites())
        activity.shows("Endereço salvo. Retirada na casa ativada.", "Rua do Mercado, 120, Centro")
        assertEquals(ToggleableState.On, activity.toggleState("Retirada na casa"))
    }

    @Test
    fun `toggling pickup on with address already saved enables directly without opening sheet`() {
        runBlocking {
            RoomCasaRepository(db).mudarCasa { it.copy(retiradaAtiva = false, enderecoDaCasa = "Av. Brasil, 300") }
        }
        val lojaRepo = RoomLojaRepository(db)
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })

        val activity = launchAdega()
        activity.shows("Retirada na casa", "Av. Brasil, 300")
        assertEquals(ToggleableState.Off, activity.toggleState("Retirada na casa"))

        activity.click("Retirada na casa")
        val retirada = awaitDb({ lojaRepo.loja("cli-1", now).retirada }, { it != null })
        assertEquals(Prazo(20, 30), retirada)
        activity.shows("Retirada na casa ativada.")
        activity.doesNotShow("O robô manda este endereço para quem escolher retirar na casa.")
        assertEquals(ToggleableState.On, activity.toggleState("Retirada na casa"))
    }

    @Test
    fun `rotating screen while address sheet is open preserves pickup activation intent`() {
        val lojaRepo = RoomLojaRepository(db)
        val activity = launchAdega()
        activity.shows("Retirada na casa")

        activity.click("Retirada na casa")
        activity.shows("O robô manda este endereço para quem escolher retirar na casa.")

        val rotated = recreateActivity()
        rotated.shows("O robô manda este endereço para quem escolher retirar na casa.", "Salvar")

        // Depois de girar, salvar em branco continua barrando com a mensagem certa.
        rotated.click("Salvar")
        rotated.shows("Escreva o endereço para ligar a retirada.")
        assertNull(runBlocking { lojaRepo.loja("cli-1", now).retirada })

        rotated.setText("Endereço da casa", "Rua das Palmeiras, 45")
        val rotatedAgain = recreateActivity()
        rotatedAgain.shows("Salvar")
        // O texto digitado mora no campo, e não entre os textos da tela.
        assertTrue(roots(rotatedAgain).flatMap { it.walk().toList() }.any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "Rua das Palmeiras, 45" })
        rotatedAgain.click("Salvar")

        val casa = awaitDb({ db.restaurante().casa() }, { it?.retiradaAtiva == true && it.enderecoDaCasa == "Rua das Palmeiras, 45" })
        assertTrue(casa?.retiradaAtiva == true)
        assertEquals("Rua das Palmeiras, 45", casa?.enderecoDaCasa)
        assertEquals(Prazo(20, 30), runBlocking { lojaRepo.loja("cli-1", now).retirada })
        rotatedAgain.shows("Endereço salvo. Retirada na casa ativada.", "Rua das Palmeiras, 45")
        assertEquals(ToggleableState.On, rotatedAgain.toggleState("Retirada na casa"))
    }
}
