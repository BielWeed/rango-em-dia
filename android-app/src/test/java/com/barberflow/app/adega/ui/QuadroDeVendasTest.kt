package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** O quadro de vendas fica no alto de Pedidos, parado, e não empurra os pedidos (pedido do dono, 30/12/2026). */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class QuadroDeVendasTest : ShellHarness() {
    private val fixedNow: Long = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(21, 40), ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val twoMinutesBeforeNow: Long = fixedNow - 120_000L

    @Before fun relogio() { pedidosNowEpochMs = { fixedNow } }
    @After fun relogioDeVolta() { pedidosNowEpochMs = System::currentTimeMillis }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun lugar(activity: ShellTestActivity, texto: String) =
        requireNotNull(findRoot(activity.window.decorView)).semanticsOwner.unmergedRootSemanticsNode.walk()
            .first { no -> no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto } }.boundsInRoot

    /** Embaixo da lista, cada pedido que chegava empurrava o quadro para mais longe. */
    private fun oQuadroFicaNoLugar(letra: Float) {
        ShellTestActivity.fontScale = letra
        try {
            val activity = launch(null)
            activity.shows("PEDIDOS HOJE", "VENDIDO", "Novos · 0")
            val antes = lugar(activity, "PEDIDOS HOJE").top
            for (n in 1..12) {
                runBlocking { db.orders().insertOrder(testOrderEntity("ord-$n", n, status = "NEW", createdAt = twoMinutesBeforeNow + n * 1_000L)) }
                activity.shows("Novos · $n")
                assertEquals("com $n pedidos", antes, lugar(activity, "PEDIDOS HOJE").top, 0.5f)
            }
            assertTrue("acima dos pedidos", lugar(activity, "VENDIDO").bottom < lugar(activity, "Novos · 12").top)
        } finally {
            ShellTestActivity.fontScale = null
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h900dp")
    fun `sales card stays in place while orders arrive as text at normal size`() = oQuadroFicaNoLugar(1f)

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h900dp")
    fun `sales card stays in place while orders arrive with large font`() = oQuadroFicaNoLugar(1.3f)

    @Test
    fun `sales numbers stack with large font so no digit is cut`() {
        fun altura(activity: ShellTestActivity, texto: String) = lugar(activity, texto)
        val normal = launch(null)
        normal.shows("PEDIDOS HOJE", "VENDIDO")
        assertEquals(altura(normal, "PEDIDOS HOJE").top, altura(normal, "VENDIDO").top, 2f)
        try {
            ShellTestActivity.fontScale = 1.5f
            val grande = relaunch(null)
            grande.shows("PEDIDOS HOJE", "VENDIDO")
            assertTrue(altura(grande, "VENDIDO").top >= altura(grande, "PEDIDOS HOJE").bottom - 1f)
        } finally {
            ShellTestActivity.fontScale = null
        }
    }
}
