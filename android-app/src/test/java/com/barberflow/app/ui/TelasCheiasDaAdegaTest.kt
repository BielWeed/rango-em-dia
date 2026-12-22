package com.barberflow.app.ui

import androidx.compose.runtime.Composable
import com.barberflow.app.adega.conversation.sample.TestarRoboDialog
import com.barberflow.app.contatos.ContatosCaminho
import com.barberflow.app.contatos.ContatosFonte
import com.barberflow.app.contatos.ContatosListaDialogo
import com.barberflow.app.contatos.ContatosPermissaoDialogo
import com.barberflow.app.contatos.ContatosResultadoDialogo
import com.barberflow.app.contatos.EfeitoDesfazer
import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.ReciboImportacao
import com.barberflow.app.contatos.ResultadoDesfazer
import androidx.core.view.WindowCompat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * CADA tela cheia da Adega feita com `Dialog` tem de passar pela [TelaCheiaDialog]: no Android 15 em diante a janela não se
 * encaixa entre as barras do sistema (senão o botão de baixo sai cortado sob a barrinha de gestos). Uma tela cheia nova
 * entra nesta lista. Como no [TelaCheiaDialogTest], aqui só se prova o que se PEDE à janela.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class TelasCheiasDaAdegaTest : ClientesHarness() {
    private val agendaVazia = object : ContatosFonte {
        override suspend fun ler(): LeituraContatos = LeituraContatos.Lidos(emptyList(), truncado = false)
    }

    private fun confere(iconesEscuros: Boolean, tela: @Composable () -> Unit) {
        mostrar(content = tela)
        settle()
        val janela = ShadowDialog.getShownDialogs().last { it.isShowing }.window!!
        assertEquals("nenhuma barra do sistema empurra a janela", 0, janela.attributes.fitInsetsTypes)
        assertEquals("nenhum lado é empurrado", 0, janela.attributes.fitInsetsSides)
        assertEquals(
            "cor dos ícones da barra de status",
            iconesEscuros, WindowCompat.getInsetsController(janela, janela.decorView).isAppearanceLightStatusBars,
        )
    }

    @Test
    fun `aviso antes da permissao dos contatos`() = confere(iconesEscuros = true) {
        ContatosPermissaoDialogo(ContatosCaminho.TRAZER, onLiberada = {}, onFechar = {})
    }

    @Test
    fun `lista dos contatos do celular`() = confere(iconesEscuros = true) {
        ContatosListaDialogo(agendaVazia, emptyList(), emptyList(), onSalvar = {}, onFechar = {})
    }

    @Test
    fun `resultado da importacao`() = confere(iconesEscuros = true) {
        ContatosResultadoDialogo(
            recibo = ReciboImportacao(emptyList()),
            previsao = { EfeitoDesfazer(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()) },
            desfazer = { ResultadoDesfazer.EmAndamento },
            onVerClientes = {},
            onFechar = {},
        )
    }

    /** O cabeçalho verde fica por trás da barra de status: ícones claros. */
    @Test
    fun `testar o robo`() = confere(iconesEscuros = false) { TestarRoboDialog(onDismiss = {}) }
}
