package com.barberflow.app.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.barberflow.app.instalacao.CheckState
import com.barberflow.app.instalacao.FuncionamentoStatusTone
import com.barberflow.app.instalacao.InstallStatus
import com.barberflow.app.instalacao.circuloDoChecklist
import com.barberflow.app.instalacao.corDaBolinha
import com.barberflow.app.instalacao.fundoDoResumo
import com.barberflow.app.instalacao.seloDoResumo
import com.barberflow.app.instalacao.tituloDoResumo
import com.barberflow.app.ui.theme.BarberTheme
import com.barberflow.app.update.UpdateStatusTone
import com.barberflow.app.update.statusDotColor
import com.barberflow.app.update.statusTextColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A cor da marca é verde. Pintar com ela o que falta fazer deixava "Avisos desligados" igual às linhas que estão certas (25/12). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AtencaoNaoTemCorDeTudoCertoTest {
    private class Par(val onde: String, val certo: Color, val atencao: Color)

    @Composable
    private fun pares() = listOf(
        Par("bolinha do Funcionamento", corDaBolinha(FuncionamentoStatusTone.OK), corDaBolinha(FuncionamentoStatusTone.ATTENTION)),
        Par("fundo do resumo da Instalação", fundoDoResumo(InstallStatus.OK), fundoDoResumo(InstallStatus.ATTENTION)),
        Par("selo do resumo da Instalação", seloDoResumo(InstallStatus.OK), seloDoResumo(InstallStatus.ATTENTION)),
        Par("título do resumo da Instalação", tituloDoResumo(InstallStatus.OK), tituloDoResumo(InstallStatus.ATTENTION)),
        Par("círculo da lista da Instalação", circuloDoChecklist(CheckState.OK), circuloDoChecklist(CheckState.PENDING)),
        Par("bolinha da atualização", statusDotColor(UpdateStatusTone.GREEN), statusDotColor(UpdateStatusTone.ORANGE)),
        Par("texto da atualização", statusTextColor(UpdateStatusTone.GREEN), statusTextColor(UpdateStatusTone.ORANGE)),
    )

    private fun contraste(a: Color, b: Color): Float = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

    @Test fun `what is missing is amber, never the green of all right nor of the brand`() {
        lateinit var pares: List<Par>
        lateinit var marca: List<Color>
        val tela = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        tela.get().setContent {
            BarberTheme {
                pares = pares()
                marca = MaterialTheme.colorScheme.run { listOf(primary, primaryContainer, onPrimaryContainer) }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(7, pares.size)
        for (par in pares) {
            assertTrue("${par.onde}: igual a tudo certo", par.certo != par.atencao)
            assertTrue("${par.onde}: cor da marca", par.atencao !in marca)
            assertTrue("${par.onde}: atenção puxa para o vermelho, não para o verde", par.atencao.red > par.atencao.green)
            assertTrue("${par.onde}: tudo certo continua verde", par.certo.green > par.certo.red)
        }
        fun cor(onde: String) = pares.first { it.onde == onde }.atencao
        val titulo = cor("título do resumo da Instalação"); val fundo = cor("fundo do resumo da Instalação")
        assertTrue("texto âmbar no fundo dele: ${contraste(titulo, fundo)}", contraste(titulo, fundo) >= 4.5f)
        assertTrue("texto âmbar no branco: ${contraste(titulo, Color.White)}", contraste(titulo, Color.White) >= 4.5f)
        assertTrue("símbolo branco no selo", contraste(Color.White, cor("selo do resumo da Instalação")) >= 3f)
    }
}
