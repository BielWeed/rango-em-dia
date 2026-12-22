package com.barberflow.licensetool

import com.barberflow.licensing.DeviceCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files

class DeviceCodeExtractionTest {
    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private val idA = DeviceCode.deviceIdFor("0123456789abcdef", "com.robopedidos.app")
    private val codeA = DeviceCode.format(idA)
    private val idB = DeviceCode.deviceIdFor("fedcba9876543210", "com.robopedidos.app")
    private val codeB = DeviceCode.format(idB)

    @Test
    fun `accepts plain code and common manual formatting`() {
        assertEquals(idA, parseDeviceCodeInput(codeA))
        assertEquals(idA, parseDeviceCodeInput(codeA.lowercase()))
        assertEquals(idA, parseDeviceCodeInput(codeA.replace("-", "")))
        assertEquals(idA, parseDeviceCodeInput(codeA.replace("-", " ")))
        assertEquals(idA, parseDeviceCodeInput("  \u200B$codeA\n"))
    }

    @Test
    fun `extracts device code pasted inside Rango em Dia share text and WhatsApp bubbles`() {
        val shareText = "Código do meu aparelho (Rango em Dia): $codeA"
        assertEquals(idA, parseDeviceCodeInput(shareText))

        val whatsappCopy = "[18/12/2026 14:32] João da Adega: Código do meu aparelho (Rango em Dia): $codeA\nPode liberar por favor?"
        assertEquals(idA, parseDeviceCodeInput(whatsappCopy))

        val spacedInMessage = "Oi, segue o código ${codeA.replace('-', ' ')} obrigado!"
        assertEquals(idA, parseDeviceCodeInput(spacedInMessage))

        // O app só compartilha o código em 7 grupos de 4; um bloco de 28 caracteres colado no meio de uma frase não é
        // gerado por ele e o gerador recusa (pede para copiar de novo) em vez de adivinhar onde o código começa.
        val compactInMessage = "Meu código:\n${codeA.replace("-", "")}.\nValeu!"
        assertNull(parseDeviceCodeInput(compactInMessage))
        // Sozinho, o código compacto continua valendo (entrada estrita de DeviceCode.parse).
        assertEquals(idA, parseDeviceCodeInput(codeA.replace("-", "")))

        val wrappedAcrossLine = "Código:\n${codeA.substring(0, 19)}-\n${codeA.substring(20)}"
        assertEquals(idA, parseDeviceCodeInput(wrappedAcrossLine))
    }

    @Test
    fun `uses overlapping windows when valid Crockford tokens precede the code`() {
        // Palavras/números antes do código ("Oi", "o", "codigo", "1234", "casa", "0000-") também usam caracteres
        // aceitos pelo Base32 Crockford; sem janelas sobrepostas, uma busca gulosa consumiria o início do código real.
        assertEquals(idA, parseDeviceCodeInput("Oi, segue o codigo 1234 $codeA obrigado"))
        // "0000-" colado ao código vira um 8º grupo ambíguo: na dúvida o gerador recusa (nunca adivinha qual é o aparelho).
        assertNull(parseDeviceCodeInput("0000-$codeA"))
        assertEquals(idA, parseDeviceCodeInput("casa $codeA valeu"))
        assertEquals(idA, parseDeviceCodeInput("2026 1234 ${codeA.replace('-', ' ')} 9999"))
    }

    @Test
    fun `accepts the same device code repeated twice and refuses two different device codes`() {
        assertEquals(idA, parseDeviceCodeInput("Código: $codeA\nConfirmando: $codeA"))

        assertNull(parseDeviceCodeInput("Aparelho 1: $codeA\nAparelho 2: $codeB"))
        assertNull(parseDeviceCodeInput("$codeA $codeB"))
        assertNull(parseDeviceCodeInput("$codeA-$codeB"))
    }

    @Test
    fun `accepts WhatsApp formatting markers around the code`() {
        assertEquals(idA, parseDeviceCodeInput("*$codeA*"))
        assertEquals(idA, parseDeviceCodeInput("_${codeA.lowercase()}_"))
        assertEquals(idA, parseDeviceCodeInput("~$codeA~"))
        assertEquals(idA, parseDeviceCodeInput("Código do meu aparelho (Rango em Dia): *$codeA*."))
        assertEquals(idA, parseDeviceCodeInput("Código do meu aparelho (Rango em Dia):\n$codeA"))
        assertEquals(idA, parseDeviceCodeInput("${codeA.substring(0, 15)}\n${codeA.substring(15)}"))
    }

    @Test
    fun `a valid code beside another code-shaped sequence is refused, even when the second one is mistyped`() {
        // Segunda sequência com cara de código e conferência errada: nunca escolher "o que bate" entre dois colados.
        val mistypedSecond = (if (codeB[0] == 'A') 'B' else 'A') + codeB.substring(1)
        assertNull(parseDeviceCodeInput("$codeA e $mistypedSecond"))
        assertNull(parseDeviceCodeInput("Aparelho novo: $mistypedSecond\nAparelho antigo: $codeA"))
        assertNull(parseDeviceCodeInput("$codeA e AAAA-BBBB-CCCC-DDDD-EEEE-FFFF-GGGG"))
        // Grupo extra colado ao código (8º grupo) não vale.
        assertNull(parseDeviceCodeInput("$codeA-AAAA"))
        assertNull(parseDeviceCodeInput("AAAA-$codeA"))
        // Controle: o mesmo código repetido continua valendo.
        assertEquals(idA, parseDeviceCodeInput("$codeA ($codeA)"))
    }

    @Test
    fun `a different second code is found even after many repeated copies of the first one`() {
        // Sem teto de janelas: 45 cópias do código A geram centenas de janelas sobrepostas e o código B, no fim, ainda conta.
        val manyCopies = List(45) { codeA }.joinToString("\n")
        assertEquals(idA, parseDeviceCodeInput(manyCopies))
        assertNull(parseDeviceCodeInput("$manyCopies\nTrocou para: $codeB"))
        assertNull(parseDeviceCodeInput("$codeB\n$manyCopies"))
    }

    @Test
    fun `never accepts a code with a wrong check digit, not even inside a message`() {
        val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        val digits = codeA.replace("-", "")
        var checked = 0
        for (i in digits.indices) {
            for (other in alphabet) {
                if (other == digits[i]) continue
                val changed = StringBuilder(digits).also { it.setCharAt(i, other) }.toString()
                // O/I/L valem como 0/1 no parse; só interessa a troca que muda o valor do caractere.
                if (DeviceCode.parse(changed) != null) continue
                checked++
                val pasted = "Código do meu aparelho (Rango em Dia): " + changed.chunked(4).joinToString("-")
                assertNull("posição $i trocada por $other foi aceita: $pasted", parseDeviceCodeInput(pasted))
                assertNull("posição $i trocada por $other foi aceita sozinha", parseDeviceCodeInput(changed))
            }
        }
        assertTrue("o laço precisa ter exercitado centenas de códigos errados (foram $checked)", checked > 500)
    }

    @Test
    fun `refuses invalid, corrupted, glued or empty inputs`() {
        assertNull(parseDeviceCodeInput(""))
        assertNull(parseDeviceCodeInput("   \n\t "))
        assertNull(parseDeviceCodeInput("Oi, boa noite! Ainda não copiei o código do aparelho da adega."))
        assertNull(parseDeviceCodeInput("X$codeA"))
        assertNull(parseDeviceCodeInput("${codeA}X"))

        // Alterar 1 caractere quebra a conferência mod 1021.
        val replacement = if (codeA[0] == '0') '1' else '0'
        val typo = replacement + codeA.substring(1)
        assertNull(parseDeviceCodeInput("Código do meu aparelho (Rango em Dia): $typo"))

        // Entrada exageradamente grande é recusada.
        assertNull(parseDeviceCodeInput("a ".repeat(2_500) + codeA))
    }

    @Test
    fun `cli gerar accepts WhatsApp message and rejects message containing two different device codes`() {
        val dir = File(tempFolder.root, "cofre-m1")
        KeyVault(dir).create("af-teste-m1")

        val outOk = ByteArrayOutputStream()
        val errOk = ByteArrayOutputStream()
        val whatsappMessage = "Código do meu aparelho (Rango em Dia): $codeA"
        val exitOk = runCli(
            args = arrayOf("gerar", "--pasta", dir.absolutePath, "--cliente", "Adega do Zé", whatsappMessage),
            out = PrintStream(outOk, true, Charsets.UTF_8),
            err = PrintStream(errOk, true, Charsets.UTF_8),
        )
        assertEquals("err=${errOk.toString(Charsets.UTF_8)}", 0, exitOk)
        val token = outOk.toString(Charsets.UTF_8).trim()
        assertTrue("deve gerar token de ativação não vazio", token.isNotBlank())
        assertEquals("", errOk.toString(Charsets.UTF_8))

        val registerText = Files.readString(File(dir, KeyVault.REGISTER_FILE).toPath(), Charsets.UTF_8)
        assertTrue("registro.csv deve gravar o código canônico extraído", registerText.contains(codeA))

        // Com dois códigos diferentes na mesma mensagem, gerar recusa (exit 2) e não grava nada novo.
        val outDup = ByteArrayOutputStream()
        val errDup = ByteArrayOutputStream()
        val exitDup = runCli(
            args = arrayOf("gerar", "--pasta", dir.absolutePath, "--cliente", "Adega 2", "$codeA e $codeB"),
            out = PrintStream(outDup, true, Charsets.UTF_8),
            err = PrintStream(errDup, true, Charsets.UTF_8),
        )
        assertEquals(2, exitDup)
        assertEquals("", outDup.toString(Charsets.UTF_8))
        assertTrue(errDup.toString(Charsets.UTF_8).contains("Código do aparelho inválido"))
        val registerAfter = Files.readString(File(dir, KeyVault.REGISTER_FILE).toPath(), Charsets.UTF_8)
        assertFalse("não pode registrar o segundo código em entrada ambígua", registerAfter.contains(codeB))
    }
}
