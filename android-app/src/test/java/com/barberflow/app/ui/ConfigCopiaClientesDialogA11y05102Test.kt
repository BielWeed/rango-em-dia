package com.barberflow.app.ui

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.clientesconversas.ConfirmacaoPilula
import com.barberflow.app.contatos.ConfirmacaoDialogo
import com.barberflow.app.contatos.ContatosTextos
import com.barberflow.app.instalacao.CopiaPanel
import com.barberflow.app.lojapronta.TrocaDaCopia
import com.barberflow.app.screens.CopiaActions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Acessibilidade e legibilidade em tela estreita (w320dp) com fonte 1,0x e 2,0x para os diálogos do Rango em Dia:
 * - [ConfirmacaoPilula] (Clientes)
 * - [CopiaPanel] via TelaCheiaDialog (voltar para uma cópia) e [DialogoConfirmarApagar] (Apagar dados do aparelho)
 * - [ConfirmacaoDialogo] (ContatosListaTela)
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class ConfigCopiaClientesDialogA11y05102Test : ClientesHarness() {
    @After
    fun limpaHarness() {
        fechaHarness()
    }

    private fun esperar(oQue: String, condicao: () -> Boolean) {
        var tentativas = 0
        while (!condicao() && tentativas++ < 200) {
            Thread.sleep(25)
            settle()
        }
        assertTrue("tempo esgotado esperando: $oQue; textos: ${texts()}", condicao())
    }

    private data class JanelaDialogo(
        val root: SemanticsNode,
        val unmergedRoot: SemanticsNode,
        val alturaJanela: Float,
        val larguraJanela: Float,
    )

    @OptIn(InternalComposeUiApi::class)
    private fun acharRaiz(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                acharRaiz(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    @OptIn(InternalComposeUiApi::class)
    private fun janelaDoDialogo(titulo: String): JanelaDialogo {
        val dialogos = ShadowDialog.getShownDialogs()
            .filter { it.isShowing }
            .asReversed()
        for (dialog in dialogos) {
            val decor = dialog.window?.decorView?.takeIf { it.isAttachedToWindow } ?: continue
            val rootForTest = acharRaiz(decor) ?: continue
            val root = rootForTest.semanticsOwner.rootSemanticsNode
            val temTitulo = root.walk().any { no ->
                no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == titulo }
            }
            if (temTitulo) {
                val metrics = activity.resources.displayMetrics
                val alturaJanela = minOf(root.size.height.toFloat(), metrics.heightPixels.toFloat())
                val larguraJanela = minOf(root.size.width.toFloat(), metrics.widthPixels.toFloat())
                return JanelaDialogo(
                    root = root,
                    unmergedRoot = rootForTest.semanticsOwner.unmergedRootSemanticsNode,
                    alturaJanela = alturaJanela,
                    larguraJanela = larguraJanela,
                )
            }
        }
        error("nenhum diálogo aberto com o título '$titulo'; textos: ${texts()}")
    }

    private fun rolavelVertical(raiz: SemanticsNode): SemanticsNode? =
        raiz.walk().firstOrNull { no ->
            no.config.contains(SemanticsActions.ScrollBy) &&
                no.config.contains(SemanticsProperties.VerticalScrollAxisRange)
        }

    private fun descendenteOuProprio(ancestral: SemanticsNode, alvo: SemanticsNode): Boolean {
        var atual: SemanticsNode? = alvo
        while (atual != null) {
            if (atual.id == ancestral.id) return true
            atual = atual.parent
        }
        return false
    }

    private fun layoutOuNulo(no: SemanticsNode): TextLayoutResult? {
        val resultados = mutableListOf<TextLayoutResult>()
        val ok = no.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(resultados) == true
        return if (ok) resultados.firstOrNull() else null
    }

    private fun botaoDaJanela(janela: JanelaDialogo, rotulo: String): SemanticsNode =
        janela.root.walk().firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.walk().any { filho ->
                    filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo }
                }
        } ?: error("nenhum botão '$rotulo' na janela do diálogo; textos: ${texts()}")

    private fun textoDaJanela(janela: JanelaDialogo, esperado: String): SemanticsNode =
        janela.unmergedRoot.walk().firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == esperado
        } ?: error("nenhum texto '$esperado' na janela do diálogo; textos: ${texts()}")

    private fun textoDoBotao(janela: JanelaDialogo, botao: SemanticsNode, rotulo: String): SemanticsNode {
        val botaoUnmerged = janela.unmergedRoot.walk().firstOrNull { it.id == botao.id }
        val dentroDoBotao = botaoUnmerged?.walk()?.firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == rotulo
        }
        return dentroDoBotao ?: textoDaJanela(janela, rotulo)
    }

    private fun confereAlvo48dp(janela: JanelaDialogo, rotulo: String) {
        val botao = botaoDaJanela(janela, rotulo)
        assertEquals("botão '$rotulo' precisa expor Role.Button", Role.Button, botao.role())
        assertTrue(
            "botão '$rotulo' precisa ter altura >= 48dp; veio ${botao.heightDp()}dp",
            botao.heightDp() >= 47.5f,
        )
        assertTrue(
            "botão '$rotulo' precisa ter largura >= 48dp; veio ${botao.widthDp()}dp",
            botao.widthDp() >= 47.5f,
        )
    }

    private fun confereTextoSemPartirPalavra(no: SemanticsNode, onde: String) {
        confereInteiro(no, onde)
        val layout = layoutMedido(no)
        val texto = layout.layoutInput.text.text
        for (linha in 0 until layout.lineCount - 1) {
            val fim = layout.getLineEnd(linha)
            val anterior = texto.getOrNull(fim - 1)
            val proximo = texto.getOrNull(fim)
            val partiuToken = anterior != null && proximo != null &&
                !anterior.isWhitespace() && !proximo.isWhitespace()
            assertTrue("$onde: quebrou token '$texto' na posição $fim", !partiuToken)
        }
    }

    private fun botaoInteiroAgora(janela: JanelaDialogo, rotulo: String): Boolean {
        val botao = botaoDaJanela(janela, rotulo)
        val rolavel = rolavelVertical(janela.root)
        val dentroDeRolavel = rolavel != null && descendenteOuProprio(rolavel, botao)
        val visivelTopo = if (dentroDeRolavel) maxOf(0f, rolavel!!.positionInRoot.y) else 0f
        val visivelBase = if (dentroDeRolavel) {
            minOf(janela.alturaJanela, rolavel!!.positionInRoot.y + rolavel.size.height)
        } else {
            janela.alturaJanela
        }

        val topo = botao.positionInRoot.y
        val base = topo + botao.size.height
        val esquerda = botao.positionInRoot.x
        val direita = esquerda + botao.size.width
        if (botao.size.width <= 0 || botao.size.height <= 0 || visivelBase <= visivelTopo) return false
        if (topo < visivelTopo - 1f || base > visivelBase + 1f) return false
        if (esquerda < -1f || direita > janela.larguraJanela + 1f) return false

        val textoNo = textoDoBotao(janela, botao, rotulo)
        val layout = layoutOuNulo(textoNo) ?: return false
        if (layout.lineCount <= 0 || layout.didOverflowHeight) return false
        val ultimaLinha = layout.lineCount - 1
        if (layout.getLineEnd(ultimaLinha) != rotulo.length) return false
        if ((0 until layout.lineCount).any { layout.isLineEllipsized(it) }) return false
        val topoTexto = textoNo.positionInRoot.y
        val baseTexto = topoTexto + layout.getLineBottom(ultimaLinha)
        return topoTexto >= visivelTopo - 1f && baseTexto <= visivelBase + 1f
    }

    private fun fimDoTextoVisivelAgora(janela: JanelaDialogo, textoCorpo: String): Boolean {
        val textoNo = textoDaJanela(janela, textoCorpo)
        val layout = layoutOuNulo(textoNo) ?: return false
        if (layout.lineCount <= 0 || layout.didOverflowHeight) return false
        val ultimaLinha = layout.lineCount - 1
        if (layout.getLineEnd(ultimaLinha) != textoCorpo.length) return false
        if ((0 until layout.lineCount).any { layout.isLineEllipsized(it) }) return false

        val topoLinha = layout.getLineTop(ultimaLinha)
        val baseLinha = layout.getLineBottom(ultimaLinha)
        val rolavel = rolavelVertical(janela.unmergedRoot)

        return when {
            rolavel != null && rolavel.id == textoNo.id -> {
                val viewportTopo = maxOf(0f, textoNo.positionInRoot.y)
                val viewportBase = minOf(janela.alturaJanela, textoNo.positionInRoot.y + textoNo.size.height)
                val scrollAtual = textoNo.config[SemanticsProperties.VerticalScrollAxisRange].value()
                val topoUltima = textoNo.positionInRoot.y + topoLinha - scrollAtual
                val baseUltima = textoNo.positionInRoot.y + baseLinha - scrollAtual
                textoNo.size.height > 0 &&
                    viewportBase > viewportTopo &&
                    topoUltima >= viewportTopo - 1f &&
                    baseUltima <= viewportBase + 1f
            }
            rolavel != null && descendenteOuProprio(rolavel, textoNo) -> {
                val viewportTopo = maxOf(0f, rolavel.positionInRoot.y)
                val viewportBase = minOf(janela.alturaJanela, rolavel.positionInRoot.y + rolavel.size.height)
                val topoUltima = textoNo.positionInRoot.y + topoLinha
                val baseUltima = textoNo.positionInRoot.y + baseLinha
                textoNo.size.height > 0 &&
                    baseLinha <= textoNo.size.height + 1f &&
                    viewportBase > viewportTopo &&
                    topoUltima >= viewportTopo - 1f &&
                    baseUltima <= viewportBase + 1f
            }
            else -> {
                val topoUltima = textoNo.positionInRoot.y + topoLinha
                val baseUltima = textoNo.positionInRoot.y + baseLinha
                textoNo.size.height > 0 &&
                    baseLinha <= textoNo.size.height + 1f &&
                    topoUltima >= -1f &&
                    baseUltima <= janela.alturaJanela + 1f
            }
        }
    }

    private fun confereDialogoCompleto2x(
        titulo: String,
        textoCorpo: String,
        botaoVoltar: String,
        botaoConfirmar: String,
    ) {
        val janelaInicial = janelaDoDialogo(titulo)
        assertNotNull("diálogo '$titulo' precisa expor rolagem vertical", rolavelVertical(janelaInicial.root))
        confereTextoSemPartirPalavra(textoDaJanela(janelaInicial, titulo), "$titulo titulo 320dp 2.0x")

        var fimDoTextoAlcancado = false
        var voltarAlcancado = false
        var confirmarAlcancado = false

        fun medirAgora() {
            val janela = janelaDoDialogo(titulo)
            assertTrue("altura da janela do diálogo '$titulo' precisa ser positiva", janela.alturaJanela > 0f)
            if (!fimDoTextoAlcancado && fimDoTextoVisivelAgora(janela, textoCorpo)) {
                fimDoTextoAlcancado = true
            }
            if (!voltarAlcancado && botaoInteiroAgora(janela, botaoVoltar)) {
                voltarAlcancado = true
            }
            if (!confirmarAlcancado && botaoInteiroAgora(janela, botaoConfirmar)) {
                confirmarAlcancado = true
            }
        }

        medirAgora()
        var passos = 0
        while (!(fimDoTextoAlcancado && voltarAlcancado && confirmarAlcancado) && passos++ < 30) {
            val janela = janelaDoDialogo(titulo)
            val rolavel = rolavelVertical(janela.root) ?: break
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            val falta = eixo.maxValue() - eixo.value()
            if (falta <= 0.5f) break
            val passo = minOf(falta, maxOf(48f * density, rolavel.size.height * 0.5f))
            val rolou = rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, passo) == true
            if (!rolou) break
            settle()
            medirAgora()
        }

        assertTrue("fim do texto de '$titulo' cortado ou inalcançável em 320dp 2.0x", fimDoTextoAlcancado)
        assertTrue("botão '$botaoVoltar' de '$titulo' cortado ou fora da janela", voltarAlcancado)
        assertTrue("botão '$botaoConfirmar' de '$titulo' cortado ou fora da janela", confirmarAlcancado)

        val janelaFinal = janelaDoDialogo(titulo)
        confereAlvo48dp(janelaFinal, botaoVoltar)
        confereAlvo48dp(janelaFinal, botaoConfirmar)
        confereTextoSemPartirPalavra(textoDoBotao(janelaFinal, botaoDaJanela(janelaFinal, botaoVoltar), botaoVoltar), "$titulo $botaoVoltar")
        confereTextoSemPartirPalavra(textoDoBotao(janelaFinal, botaoDaJanela(janelaFinal, botaoConfirmar), botaoConfirmar), "$titulo $botaoConfirmar")
    }

    private fun rolarTelaPrincipalAteClicavel(texto: String): SemanticsNode {
        val limiteBaixo = roots().first().boundsInRoot.bottom
        repeat(25) {
            val achado = roots().first().walk().firstOrNull { no ->
                no.config.contains(SemanticsActions.OnClick) &&
                    no.walk().any { filho ->
                        filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto }
                    }
            }
            if (achado != null && achado.boundsInRoot.height > 0f &&
                achado.boundsInRoot.top >= 0f && achado.boundsInRoot.bottom <= limiteBaixo + 1f
            ) {
                return achado
            }
            val rolavel = roots().first().walk().firstOrNull { no ->
                no.config.contains(SemanticsActions.ScrollBy) &&
                    no.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            } ?: return checkNotNull(achado) { "botão '$texto' não encontrado e tela não rola" }
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            val falta = eixo.maxValue() - eixo.value()
            if (falta <= 1f) return checkNotNull(achado) { "botão '$texto' não encontrado após rolar" }
            val rolou = rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, minOf(180f * density, falta)) == true
            if (!rolou) return checkNotNull(achado) { "rolagem recusada procurando '$texto'" }
            settle()
        }
        return clickableWithText(texto)
    }

    // ---- 1) ConfirmacaoPilula.kt ------------------------------------------------------------------------------------

    @Test(timeout = 30_000)
    fun `ConfirmacaoPilula desbloquear com nome longo em 320dp 1_0x garante botoes de no minimo 48dp`() {
        val titulo = ClientesTextos.desbloquearTitulo("Ana Carolina Vasconcelos de Albuquerque")
        mostrar(fontScale = 1.0f) {
            ConfirmacaoPilula(
                titulo = titulo,
                mensagem = ClientesTextos.DESBLOQUEAR_AVISO,
                confirmar = ClientesTextos.BOTAO_DESBLOQUEAR,
                destrutiva = false,
                ocupado = false,
                onConfirmar = {},
                onCancelar = {},
            )
        }
        esperar("diálogo ConfirmacaoPilula abriu") { texts().any { it == titulo } }
        val janela = janelaDoDialogo(titulo)
        confereAlvo48dp(janela, ClientesTextos.CANCELAR)
        confereAlvo48dp(janela, ClientesTextos.BOTAO_DESBLOQUEAR)
    }

    @Test(timeout = 30_000)
    fun `ConfirmacaoPilula desbloquear com nome longo em 320dp 2_0x nao parte palavra rola e mantem botoes 48dp`() {
        val titulo = ClientesTextos.desbloquearTitulo("Ana Carolina Vasconcelos de Albuquerque")
        mostrar(fontScale = ESCALA_MAXIMA) {
            ConfirmacaoPilula(
                titulo = titulo,
                mensagem = ClientesTextos.DESBLOQUEAR_AVISO,
                confirmar = ClientesTextos.BOTAO_DESBLOQUEAR,
                destrutiva = false,
                ocupado = false,
                onConfirmar = {},
                onCancelar = {},
            )
        }
        esperar("diálogo ConfirmacaoPilula abriu") { texts().any { it == titulo } }
        confereDialogoCompleto2x(
            titulo = titulo,
            textoCorpo = ClientesTextos.DESBLOQUEAR_AVISO,
            botaoVoltar = ClientesTextos.CANCELAR,
            botaoConfirmar = ClientesTextos.BOTAO_DESBLOQUEAR,
        )
    }

    // ---- 2) CopiaScreen.kt (DialogoConfirmarApagar) -----------------------------------------------------------------

    @Test(timeout = 30_000)
    fun `CopiaPanel dialogo restaurar em 320dp 1_0x garante botoes de no minimo 48dp`() {
        val uri = Uri.parse("content://rango.teste/copia-2031.json")
        mostrar(fontScale = 1.0f) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                CopiaPanel(
                    busy = false,
                    actions = CopiaActions(
                        restoreUri = uri,
                        troca = TrocaDaCopia("18 itens, 34 clientes, 120 pedidos", "28 de dezembro", "18 itens, 31 clientes, 96 pedidos", celularVazio = false),
                        onExport = {},
                        onPickBackup = {},
                        onRestoreDismiss = {},
                        onRestoreConfirm = {},
                        onEraseConfirmed = {},
                    ),
                )
            }
        }
        val janela = janelaDoDialogo(RESTAURAR_TITULO)
        assertNotNull(rolavelVertical(janela.root))
        confereAlvo48dp(janela, "Não apagar nada")
        confereAlvo48dp(janela, "Guardar o de hoje e trocar")
    }

    @Test(timeout = 30_000)
    fun `CopiaPanel dialogo restaurar em 320dp 2_0x nao parte palavra no titulo rola e mantem botoes 48dp`() {
        val uri = Uri.parse("content://rango.teste/copia-2031.json")
        mostrar(fontScale = ESCALA_MAXIMA) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                CopiaPanel(
                    busy = false,
                    actions = CopiaActions(
                        restoreUri = uri,
                        troca = TrocaDaCopia("18 itens, 34 clientes, 120 pedidos", "28 de dezembro", "18 itens, 31 clientes, 96 pedidos", celularVazio = false),
                        onExport = {},
                        onPickBackup = {},
                        onRestoreDismiss = {},
                        onRestoreConfirm = {},
                        onEraseConfirmed = {},
                    ),
                )
            }
        }
        confereDialogoCompleto2x(
            titulo = RESTAURAR_TITULO,
            textoCorpo = RESTAURAR_CORPO,
            botaoVoltar = "Não apagar nada",
            botaoConfirmar = "Guardar o de hoje e trocar",
        )
    }

    @Test(timeout = 30_000)
    fun `CopiaPanel dialogo apagar dados em 320dp 1_0x garante botoes de no minimo 48dp`() {
        mostrar(fontScale = 1.0f) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                CopiaPanel(
                    busy = false,
                    actions = CopiaActions(
                        restoreUri = null,
                        onExport = {},
                        onPickBackup = {},
                        onRestoreDismiss = {},
                        onRestoreConfirm = {},
                        onEraseConfirmed = {},
                    ),
                )
            }
        }
        tocar(rolarTelaPrincipalAteClicavel("Apagar dados do aparelho"), "Apagar dados do aparelho")
        esperar("diálogo Apagar dados abriu") { texts().any { it == APAGAR_TITULO } }
        val janela = janelaDoDialogo(APAGAR_TITULO)
        assertNotNull(rolavelVertical(janela.root))
        confereAlvo48dp(janela, "Cancelar")
        confereAlvo48dp(janela, "Apagar dados")
    }

    @Test(timeout = 30_000)
    fun `CopiaPanel dialogo apagar dados em 320dp 2_0x nao corta titulo texto nem botoes`() {
        mostrar(fontScale = ESCALA_MAXIMA) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                CopiaPanel(
                    busy = false,
                    actions = CopiaActions(
                        restoreUri = null,
                        onExport = {},
                        onPickBackup = {},
                        onRestoreDismiss = {},
                        onRestoreConfirm = {},
                        onEraseConfirmed = {},
                    ),
                )
            }
        }
        tocar(rolarTelaPrincipalAteClicavel("Apagar dados do aparelho"), "Apagar dados do aparelho")
        esperar("diálogo Apagar dados abriu") { texts().any { it == APAGAR_TITULO } }
        confereDialogoCompleto2x(
            titulo = APAGAR_TITULO,
            textoCorpo = APAGAR_CORPO,
            botaoVoltar = "Cancelar",
            botaoConfirmar = "Apagar dados",
        )
    }

    // ---- 3) ContatosListaTela.kt (ConfirmacaoDialogo) ---------------------------------------------------------------

    @Test(timeout = 30_000)
    fun `ConfirmacaoDialogo em 320dp 2_0x mantem rolagem botoes de no minimo 48dp e sem corte`() {
        val titulo = ContatosTextos.marcarTitulo(12)
        val textoExtra = ContatosTextos.marcarPulados(2)
        mostrar(fontScale = ESCALA_MAXIMA) {
            ConfirmacaoDialogo(
                titulo = titulo,
                texto = ContatosTextos.MARCAR_TEXTO,
                textoExtra = textoExtra,
                cancelar = ContatosTextos.CANCELAR,
                confirmar = ContatosTextos.MARCAR,
                perigoso = false,
                sempreEmpilhado = false,
                onCancelar = {},
                onConfirmar = {},
            )
        }
        esperar("ConfirmacaoDialogo abriu") { texts().any { it == titulo } }
        confereDialogoCompleto2x(
            titulo = titulo,
            textoCorpo = textoExtra,
            botaoVoltar = ContatosTextos.CANCELAR,
            botaoConfirmar = ContatosTextos.MARCAR,
        )
    }

    private companion object {
        const val ESCALA_MAXIMA = 2.0f
        const val RESTAURAR_TITULO = "Isto apaga o que está hoje no Rango em Dia"
        const val RESTAURAR_CORPO = "Tudo fica como na cópia. O robô fica desligado até você ligar de novo. Não mexe no seu WhatsApp nem nas fotos."
        const val APAGAR_TITULO = "Apagar dados deste aparelho?"
        const val APAGAR_CORPO =
            "Clientes, cardápio, bairros, pedidos e configurações da casa serão apagados deste aparelho. Clientes que pediram exclusão continuam excluídos. Faça uma cópia antes se precisar guardar."
    }
}
