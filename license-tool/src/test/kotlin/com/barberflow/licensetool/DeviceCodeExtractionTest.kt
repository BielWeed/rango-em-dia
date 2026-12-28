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
import java.util.UUID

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

        // Invisíveis (CharCategory.FORMAT) e traços tipográficos vindos do WhatsApp / celular.
        val withBidiMarks = "\u200E$codeA\u200F"
        val withBidiInside = codeA.replaceFirst("-", "-\u200E").replace("-", "\u200F-")
        val withFormatChars = "\uFEFF\u2060${codeA.replace("-", "\u00AD-")}\u200B"
        val withAlternateDashes = codeA
            .replaceFirst('-', '\u2013')
            .replaceFirst('-', '\u2014')
            .replaceFirst('-', '\u2212')
            .replaceFirst('-', '\uFF0D')
        assertEquals(idA, parseDeviceCodeInput(withBidiMarks))
        assertEquals(idA, parseDeviceCodeInput("Código:\u200E $withBidiInside\u200F"))
        assertEquals(idA, parseDeviceCodeInput(withFormatChars))
        assertEquals(idA, parseDeviceCodeInput(withAlternateDashes))
        assertNull(parseDeviceCodeInput("X\u200E$codeA"))
        assertNull(parseDeviceCodeInput("\u200E$codeA\u200F\n\u200E$codeB\u200F"))
    }

    @Test
    fun `accepts Unicode spaces and common 4-letter prose without blocking valid code`() {
        val unicodeSpaces = listOf('\u2009', '\u2003', '\u3000', '\u205F')
        for (space in unicodeSpaces) {
            val label = "space U+%04X".format(space.code)
            val embedded = "Código do meu aparelho (Rango em Dia): ${codeA.replace('-', space)}"
            assertEquals(label, idA, parseDeviceCodeInput(embedded))
        }
        assertEquals(
            idA,
            parseDeviceCodeInput("Código do meu aparelho (Rango em Dia): ${codeA.replace("-", "\u2009-\u2003")}"),
        )
        assertNull(parseDeviceCodeInput("$codeA\u2028$codeB"))
        assertNull(parseDeviceCodeInput("$codeA\u2029$codeB"))

        val goldenId = UUID.fromString("438b45d7-3454-88a4-a4fd-c8872a3939ef")
        val goldenCode = "8E5M-BNSM-AJ4A-997X-S23J-ME9S-XWME"
        assertEquals(goldenId, parseDeviceCodeInput("Esse aqui sera para voce usar hoje $goldenCode"))
        assertEquals(
            goldenId,
            parseDeviceCodeInput("Esse aqui sera para voce usar hoje ${goldenCode.replace('-', ' ')}"),
        )
        assertNull(parseDeviceCodeInput("$codeA 1234 5678 9012 3456 7890 1234 5678"))
    }

    @Test
    fun `scans past 256 four-letter windows within input limit`() {
        val filler = "aaaa ".repeat(265)
        assertTrue(("$codeA $filler$codeB").length <= 4_096)
        assertNull(parseDeviceCodeInput("$codeA $filler$codeB"))
        assertEquals(idA, parseDeviceCodeInput("$filler$codeA"))
        assertEquals(idA, parseDeviceCodeInput("$codeA $filler"))
        assertNull(parseDeviceCodeInput("$codeA ${filler}AAAA-BBBB-CCCC-DDDD-EEEE-FFFF-GGGG"))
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
