package com.barberflow.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.barberflow.app.instalacao.EstadoPasso
import com.barberflow.app.instalacao.GuiaAllDoneBannerCard
import com.barberflow.app.instalacao.GuiaPrimaryStepButton
import com.barberflow.app.instalacao.GuiaProgressHeader
import com.barberflow.app.instalacao.GuiaStepCard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regressões de acessibilidade e legibilidade do Lote 9 para [GuiaStepCard], [GuiaAllDoneBannerCard]
 * e [GuiaProgressHeader] (`GuiaComponents.kt`) no Rango em Dia em tela estreita (320dp, 2.0x).
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h800dp-xhdpi")
class HojeGuiaA11yPolish05102Test : ClientesHarness() {
    @After
    fun limpaHarness() {
        fechaHarness()
    }

    @Test(timeout = 30_000)
    fun `GuiaStepCard merges informative cards in FEITO and FUTURO and keeps GuiaCardTitleText intact at 320dp 2_0x`() {
        val doneTitle = "Notificações autorizadas"
        val futureWithExpTitle = "Configurações pendentes"
        val futureWithExpBody = "Abra os ajustes do aparelho para continuar."
        val futureCompactTitle = "Atendimento automático"

        mostrar(fontScale = 2.0f) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GuiaStepCard(
                    number = 1,
                    title = doneTitle,
                    explanation = "Tudo liberado.",
                    state = EstadoPasso.FEITO,
                    errorMessage = null,
                    actionContent = {},
                )
                GuiaStepCard(
                    number = 2,
                    title = futureWithExpTitle,
                    explanation = futureWithExpBody,
                    state = EstadoPasso.FUTURO,
                    errorMessage = null,
                    showFutureExplanation = true,
                    actionContent = {},
                )
                GuiaStepCard(
                    number = 3,
                    title = futureCompactTitle,
                    explanation = "Último passo.",
                    state = EstadoPasso.FUTURO,
                    errorMessage = null,
                    showFutureExplanation = false,
                    actionContent = {},
                )
            }
        }

        val doneCard = nodeWithText(doneTitle)
        assertEquals("Feito", doneCard.config.getOrNull(SemanticsProperties.StateDescription))
        val doneTexts = doneCard.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertTrue("cartão FEITO mesclado deve incluir título e 'Feito'; veio=$doneTexts", doneTitle in doneTexts && "Feito" in doneTexts)
        assertTrue("cartão FEITO informativo deve mesclar descendentes", doneCard.children.isEmpty())

        val futureWithExpCard = nodeWithText(futureWithExpTitle)
        assertEquals("Próximo passo", futureWithExpCard.config.getOrNull(SemanticsProperties.StateDescription))
        val futureExpTexts = futureWithExpCard.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertTrue(
            "cartão FUTURO com explicação deve mesclar número, título e explicação; veio=$futureExpTexts",
            "2" in futureExpTexts && futureWithExpTitle in futureExpTexts && futureWithExpBody in futureExpTexts,
        )
        assertTrue("cartão FUTURO informativo deve mesclar descendentes", futureWithExpCard.children.isEmpty())

        val futureCompactCard = nodeWithText(futureCompactTitle)
        assertEquals("Próximo passo", futureCompactCard.config.getOrNull(SemanticsProperties.StateDescription))
        val futureCompactTexts = futureCompactCard.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertTrue(
            "cartão FUTURO compacto deve mesclar número e título; veio=$futureCompactTexts",
            "3" in futureCompactTexts && futureCompactTitle in futureCompactTexts,
        )
        assertTrue("cartão FUTURO compacto informativo deve mesclar descendentes", futureCompactCard.children.isEmpty())

        confereInteiro(textoSolto(doneTitle), "GuiaStepCard FEITO 320dp 2.0x")
        confereInteiro(textoSolto(futureWithExpTitle), "GuiaStepCard FUTURO com explicação 320dp 2.0x")
        confereInteiro(textoSolto(futureCompactTitle), "GuiaStepCard FUTURO compacto 320dp 2.0x")
    }

    @Test(timeout = 30_000)
    fun `GuiaStepCard in ATUAL merges header without swallowing action buttons and preserves compact clicks`() {
        var atualClicks = 0
        var compactDoneClicks = 0
        var compactFutureClicks = 0

        mostrar(fontScale = 1.0f) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GuiaStepCard(
                    number = 1,
                    title = "Liberar notificações",
                    explanation = "Ligue na lista para funcionar.",
                    state = EstadoPasso.ATUAL,
                    errorMessage = null,
                    actionContent = {
                        GuiaPrimaryStepButton(
                            label = "Abrir ajustes",
                            onClick = { atualClicks++ },
                        )
                    },
                )
                GuiaStepCard(
                    number = 2,
                    title = "Passo concluído compacto",
                    explanation = "Feito.",
                    state = EstadoPasso.FEITO,
                    errorMessage = null,
                    onCompactClick = { compactDoneClicks++ },
                    actionContent = {},
                )
                GuiaStepCard(
                    number = 3,
                    title = "Passo futuro compacto",
                    explanation = "Depois.",
                    state = EstadoPasso.FUTURO,
                    errorMessage = null,
                    showFutureExplanation = false,
                    onCompactClick = { compactFutureClicks++ },
                    actionContent = {},
                )
            }
        }

        val headerNode = nodeWithText("Liberar notificações")
        val headerTexts = headerNode.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertTrue(
            "cabeçalho de ATUAL deve mesclar número, título e explicação; veio=$headerTexts",
            "1" in headerTexts && "Liberar notificações" in headerTexts && "Ligue na lista para funcionar." in headerTexts,
        )
        assertFalse("cabeçalho mesclado de ATUAL não pode engolir o botão de ação", "Abrir ajustes" in headerTexts)
        assertTrue("cabeçalho de ATUAL deve fechar como folha na árvore mesclada", headerNode.children.isEmpty())

        val actionButton = clickableWithText("Abrir ajustes")
        assertEquals(Role.Button, actionButton.role())
        assertFalse(
            "botão de ação não pode ser mesclado com o título",
            actionButton.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Liberar notificações" },
        )
        tocar(actionButton, "Abrir ajustes")
        assertEquals(1, atualClicks)

        clicar("Passo concluído compacto")
        assertEquals(1, compactDoneClicks)

        clicar("Passo futuro compacto")
        assertEquals(1, compactFutureClicks)
    }

    @Test(timeout = 30_000)
    fun `GuiaAllDoneBannerCard exposes polite liveRegion and keeps title intact at 320dp 2_0x`() {
        val bannerTitle = "Pronto! O robô está respondendo seus clientes."
        val bannerBody = "O pedido novo toca neste celular."
        mostrar(fontScale = 2.0f) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            ) {
                GuiaAllDoneBannerCard(
                    title = bannerTitle,
                    body = bannerBody,
                )
            }
        }

        val bannerNode = nodeWithText(bannerTitle)
        assertEquals(LiveRegionMode.Polite, bannerNode.config.getOrNull(SemanticsProperties.LiveRegion))
        confereInteiro(textoSolto(bannerTitle), "GuiaAllDoneBannerCard 320dp 2.0x")
    }

    @Test(timeout = 30_000)
    fun `GuiaProgressHeader supports optional liveRegion at 320dp 2_0x`() {
        var headerLive by mutableStateOf<LiveRegionMode?>(LiveRegionMode.Polite)
        var headerLabel by mutableStateOf("Carregando…")
        mostrar(fontScale = 2.0f) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            ) {
                GuiaProgressHeader(
                    states = listOf(EstadoPasso.FEITO, EstadoPasso.ATUAL, EstadoPasso.FUTURO),
                    currentStep = 2,
                    label = headerLabel,
                    liveRegion = headerLive,
                )
            }
        }

        assertEquals(
            LiveRegionMode.Polite,
            textoSolto("Carregando…").config.getOrNull(SemanticsProperties.LiveRegion),
        )

        headerLive = null
        headerLabel = "Passo 2 de 3"
        Snapshot.sendApplyNotifications()
        settle()

        assertNull(textoSolto("Passo 2 de 3").config.getOrNull(SemanticsProperties.LiveRegion))
        confereInteiro(textoSolto("Passo 2 de 3"), "GuiaProgressHeader 320dp 2.0x")
    }
}
