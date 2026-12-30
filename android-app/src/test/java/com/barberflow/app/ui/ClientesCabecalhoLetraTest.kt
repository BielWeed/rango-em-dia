package com.barberflow.app.ui

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Item 1: o cabeçalho da tela Clientes com a letra grande; a pílula Instalação desce quando não cabe ao lado. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class ClientesCabecalhoLetraTest : ClientesTelaHarness() {
    @Test
    fun `header keeps every word whole at 1_0x`() = confere(1.0f)

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun `header keeps every word whole at 1_0x on a narrow screen`() = confere(1.0f)

    @Test
    fun `header keeps every word whole at 1_3x`() = confere(1.3f)

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun `header keeps every word whole at 1_3x on a narrow screen`() = confere(1.3f)

    @Test
    fun `header keeps every word whole at 2_0x`() = confere(2.0f)

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun `header keeps every word whole at 2_0x on a narrow screen`() = confere(2.0f)

    private fun confere(escala: Float) {
        semearElenco()
        abrirTela(escala = escala)
        for (texto in listOf("4 CADASTRADOS", "Clientes")) confereInteiro(textoSolto(texto), "cabeçalho ${escala}x")
    }
}
