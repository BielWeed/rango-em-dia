package com.barberflow.app.adega.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes unitários puros para a reescrita de chave e titular do Pix na fila de saída,
 * cobrindo os formatos exatos do restaurante (`textoRecebido` e `valorDoPix`) e da adega legada (`OrderConfirmed`).
 */
class PixQueueRewriteTest {

    private val oldKey = "pix@bistrodapraca.exemplo"
    private val newKey = "caixa@outrobanco.exemplo"

    @Test
    fun `restaurante textoRecebido troca chave e titular juntos sem tocar nome do cliente`() {
        val body = listOf(
            "João da Silva, seu aviso anterior segue aqui.",
            "",
            "✅ *Recebemos seu pedido #20.*",
            "A casa vai conferir. Para saber como está, mande *meu pedido*.",
            "🕐 Previsão: entre 12h40 e 13h.",
            "",
            "💳 *Chave Pix*",
            "",
            oldKey,
            "",
            "Para copiar só a chave, mande *chave*.",
            "João da Silva, R$ 40,00",
            "Mande o comprovante nesta conversa.",
            "",
            "NÃO É DOCUMENTO FISCAL",
        ).joinToString("\n")

        val updated = rewritePixQueueText(
            body,
            PixSettingsChange(
                oldKey = oldKey,
                newKey = newKey,
                oldHolder = "João da Silva",
                newHolder = "Maria Souza",
                oldStoreName = "Bistrô da Praça",
                newStoreName = "Bistrô da Praça",
            ),
        )

        assertTrue("nome do cliente fora do bloco Pix deve ficar intacto", updated.startsWith("João da Silva, seu aviso anterior segue aqui.\n"))
        assertTrue(newKey in updated)
        assertFalse(oldKey in updated)
        assertTrue("\nMaria Souza, R$ 40,00\n" in updated)
        assertFalse("\nJoão da Silva, R$ 40,00\n" in updated)
    }

    @Test
    fun `restaurante valorDoPix troca apenas o titular mantendo a mesma chave e preserva modo sem emoji`() {
        val body = listOf(
            "*Pix do pedido #14*",
            "",
            oldKey,
            "",
            "João da Silva, R$ 35,00",
            "Se você já pagou, não precisa pagar de novo.",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")

        val updated = rewritePixQueueText(
            body,
            PixSettingsChange(
                oldKey = oldKey,
                newKey = oldKey,
                oldHolder = "João da Silva",
                newHolder = "Carlos Pereira",
                oldStoreName = "Bistrô da Praça",
                newStoreName = "Bistrô da Praça",
            ),
        )

        val expected = listOf(
            "*Pix do pedido #14*",
            "",
            oldKey,
            "",
            "Carlos Pereira, R$ 35,00",
            "Se você já pagou, não precisa pagar de novo.",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")
        assertEquals(expected, updated)
    }

    @Test
    fun `restaurante pagamento dividido atualiza titular e limpar titular volta para nome da casa ou remove linha sem quebrar`() {
        val body = listOf(
            "💳 *Chave Pix*",
            "",
            oldKey,
            "",
            "Para copiar só a chave, mande *chave*.",
            "João da Silva",
            "Pagamento dividido: mande no Pix só a parte combinada. Total do pedido: R$ 50,00",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")

        val fallbackToStore = rewritePixQueueText(
            body,
            PixSettingsChange(
                oldKey = oldKey,
                newKey = oldKey,
                oldHolder = "João da Silva",
                newHolder = "",
                oldStoreName = "Bistrô da Praça",
                newStoreName = "Bistrô da Praça",
            ),
        )
        assertTrue("\nBistrô da Praça\nPagamento dividido:" in fallbackToStore)

        val noStoreEither = rewritePixQueueText(
            body,
            PixSettingsChange(
                oldKey = oldKey,
                newKey = newKey,
                oldHolder = "João da Silva",
                newHolder = "",
                oldStoreName = "Bistrô da Praça",
                newStoreName = "",
            ),
        )
        val expectedNoEmptyLine = listOf(
            "💳 *Chave Pix*",
            "",
            newKey,
            "",
            "Para copiar só a chave, mande *chave*.",
            "Pagamento dividido: mande no Pix só a parte combinada. Total do pedido: R$ 50,00",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n")
        assertEquals(expectedNoEmptyLine, noStoreEither)
    }

    @Test
    fun `adega legada atualiza limpa e adiciona titular sem tocar nome do cliente igual ao titular`() {
        val comTitular = listOf(
            "✅ *Pedido #1 recebido, João da Silva!*",
            "",
            "1x Cerveja — R$ 10,00",
            "*Total:* R$ 10,00 (Pix)",
            "",
            "💸 *Chave Pix:* $oldKey (João da Silva)",
            "Envie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.",
        ).joinToString("\n")

        val trocouAmbos = rewritePixQueueText(
            comTitular,
            PixSettingsChange(oldKey, newKey, "João da Silva", "Maria Ltda", "Adega", "Adega"),
        )
        assertTrue(trocouAmbos.startsWith("✅ *Pedido #1 recebido, João da Silva!*\n"))
        assertTrue("💸 *Chave Pix:* $newKey (Maria Ltda)\n" in trocouAmbos)

        val limpouTitular = rewritePixQueueText(
            comTitular,
            PixSettingsChange(oldKey, oldKey, "João da Silva", "", "Adega", "Adega"),
        )
        assertTrue(limpouTitular.startsWith("✅ *Pedido #1 recebido, João da Silva!*\n"))
        assertTrue("💸 *Chave Pix:* $oldKey\nEnvie o comprovante" in limpouTitular)

        val semTitularSemEmoji = listOf(
            "*Pedido #2 recebido, Maria!*",
            "",
            "*Chave Pix:* $oldKey",
            "Envie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.",
        ).joinToString("\n")
        val adicionouTitular = rewritePixQueueText(
            semTitularSemEmoji,
            PixSettingsChange(oldKey, oldKey, "", "Adega do Zé Ltda", "Adega", "Adega"),
        )
        assertTrue("*Chave Pix:* $oldKey (Adega do Zé Ltda)\n" in adicionouTitular)
    }

    @Test
    fun `sem oldKey no corpo nunca altera o texto mesmo contendo o titular antigo`() {
        val body = "Olá, João da Silva! Seu pedido está a caminho."
        val result = rewritePixQueueText(
            body,
            PixSettingsChange(oldKey, newKey, "João da Silva", "Maria Souza", "Bistrô", "Bistrô"),
        )
        assertEquals(body, result)
    }

    @Test
    fun `chaves com caracteres especiais de LIKE e regex sao substituidas literalmente`() {
        val specialOld = "loja_100%+a\$1@bistro.exemplo"
        val specialNew = "pix_50%+\$2\\ok@banco.exemplo"
        val body = listOf(
            "💳 *Chave Pix*",
            "",
            specialOld,
            "",
            "Para copiar só a chave, mande *chave*.",
            "João *Admin*, R$ 40,00",
            "Mande o comprovante nesta conversa.",
        ).joinToString("\n").replace("João *Admin*", "João Admin")

        val updated = rewritePixQueueText(
            body,
            PixSettingsChange(specialOld, specialNew, "João *Admin*", "Maria _Nova_", "Bistrô", "Bistrô"),
        )
        assertTrue("\n$specialNew\n" in updated)
        assertTrue("\nMaria Nova, R$ 40,00\n" in updated)
        assertFalse(specialOld in updated)
    }
}
