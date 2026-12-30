package com.barberflow.app.instalacao

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.DESTINO_E_A_COPIA
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** "Voltar para uma cópia" no app inteiro: dos dois seletores de arquivo até o banco. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class TrocaPelaTelaTest : ShellHarness() {
    override val semAnimacao = true
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val daCopia = Uri.parse("content://teste.arquivos/copia")
    private val deHoje = Uri.parse("content://teste.arquivos/hoje")

    /** A casa de hoje tem uma cliente que a cópia não tem; a tela da troca já está aberta. */
    private fun abrirATroca(): ShellTestActivity {
        cadastrarLoja("Cantina da Vila")
        val copia = runBlocking {
            LocalDataTransfer(db).exportJson().also { db.dao().saveClient(ClientEntity("cli-9", "Marina Prado", "(34) 99333-4444")) }
        }
        shadowOf(context.contentResolver).registerInputStreamSupplier(daCopia) { copia.byteInputStream() }
        val tela = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.COPIA)))
        tela.shows("Voltar para uma cópia")
        tela.click("Voltar para uma cópia")
        tela.responder(Intent.ACTION_OPEN_DOCUMENT, daCopia)
        tela.shows("Guardar o de hoje e trocar")
        tela.click("Guardar o de hoje e trocar")
        return tela
    }

    private fun ShellTestActivity.responder(acao: String, uri: Uri?) {
        val pedido = shadowOf(this).nextStartedActivityForResult
        assertNotNull("o seletor não abriu", pedido)
        assertEquals(acao, pedido.intent.action)
        shadowOf(this).receiveResult(pedido.intent, if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, uri?.let { Intent().setData(it) })
        settle()
    }

    private fun cliente() = runBlocking { db.dao().client("cli-9") }

    @Test(timeout = 60_000)
    fun `guardar e trocar grava o de hoje no lugar escolhido e so entao troca`() {
        val saida = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(deHoje) { saida }
        val tela = abrirATroca()
        assertNotNull("trocou antes de guardar", cliente())
        tela.responder(Intent.ACTION_CREATE_DOCUMENT, deHoje)
        tela.shows("Dados restaurados")
        assertNull(cliente())
        assertTrue("Marina Prado" in saida.toString("UTF-8"))
    }

    @Test(timeout = 60_000)
    fun `desistir de guardar nao apaga nada e a tela da troca continua aberta`() {
        val tela = abrirATroca()
        tela.responder(Intent.ACTION_CREATE_DOCUMENT, null)
        tela.shows("Guardar o de hoje e trocar")
        assertNotNull(cliente())
    }

    @Test(timeout = 60_000)
    fun `escolher a propria copia para guardar o de hoje avisa e nao apaga nada`() {
        val tela = abrirATroca()
        tela.responder(Intent.ACTION_CREATE_DOCUMENT, daCopia)
        tela.shows(DESTINO_E_A_COPIA)
        assertNotNull(cliente())
    }
}
