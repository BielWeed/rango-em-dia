package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.textoRecebido
import com.barberflow.app.mensagens.chavePixParaLer
import com.barberflow.app.mensagens.describePixKey
import com.barberflow.app.mensagens.erroDaChavePix
import com.barberflow.app.mensagens.normalizePixKey
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cobertura da sanitizacao de chaves Pix (code points, tags Unicode suplementares, fillers,
 * bidi, C0/DEL/C1 e NEL) em [com.barberflow.app.mensagens.normalizePixKey],
 * [OrderReplyFormatter] e [TextosDaCasa].
 */
class PixSanitizeLote5Test {
    private val formatter = OrderReplyFormatter(withEmojis = true)

    private val sampleItem = CartLine(
        productId = "p-1",
        variantId = "v-1",
        temperature = Temperature.NONE,
        quantity = 1,
        unitPriceCents = 2500L,
        productName = "Marmita",
        variantLabel = "Média",
        isAlcoholic = false,
        hasReturnableDeposit = false,
        depositUnitCents = 0L,
    )

    @Test
    fun `normalizePixKey limpa controles C0 DEL C1 bidi e espacos Unicode e rejeita quebras e NEL`() {
        assertEquals(
            "pix_user*+~`@restaurante-centro.com.br",
            normalizePixKey("\u200B\u0007\u009B\u00A0pix_user*+~`@restaurante-centro.com.br\u202F\uFEFF"),
        )
        assertEquals("+5534999991234", normalizePixKey("\u202E(34)\u00A099999-1234\u0007\u009B"))
        assertEquals("52998224725", normalizePixKey("\u200E529.982.247-25\u007F"))

        // Quebras de linha e NEL sao rejeitados em normalizePixKey
        for (broken in listOf("a@b.com\u0085", "\u0085a@b.com", "a\u0085@b.com", "a@b.com\u2028", "a@b.com\u2029")) {
            assertNull("quebra/NEL deve ser rejeitada: $broken", normalizePixKey(broken))
        }

        // Chaves legadas com NEL na borda ou controles continuam descritas e lidas corretamente
        assertEquals("Celular", describePixKey("\u0085+5534999991234\u0085"))
        assertEquals("34 99999-1234", chavePixParaLer("\u0085\u200B+5534999991234\u0007"))
        assertEquals("E-mail", describePixKey("\u202Epixo@casa.com.br\u009B"))
        assertEquals(
            "Escreva o CNPJ com pontos e barra: 00.000.000/0001-00.",
            erroDaChavePix("\u00A0\u200B00000000000191\u0007"),
        )
    }

    @Test
    fun `sanitizePixKeyForMessage preserva email e fast-path e remove bidi controles fillers tags suplementares e surrogates`() {
        val cleanEmail = "pix_loja*+~`@cantina-boa.com.br"
        assertSame("fast-path zero-alloc retorna a mesma String", cleanEmail, sanitizePixKeyForMessage(cleanEmail))

        val unicodeTagA = String(Character.toChars(0xE0061))
        val unicodeTagSpace = String(Character.toChars(0xE0020))
        val polluted = "\u0000\u0007\u007F\u009B\u202E\u2066\u200D\u034F\u180E\u2800" +
            "\u115F\u1160\u17B4\u17B5\u2065\u3164\uFFA0\uFE0F" +
            unicodeTagSpace + unicodeTagA +
            "\uD800" + cleanEmail + "\uDFFF\n\r\t\u0085"
        assertEquals(cleanEmail, sanitizePixKeyForMessage(polluted))

        // Chave composta apenas por lixo invisivel vira vazia
        assertEquals("", sanitizePixKeyForMessage("\u202E\u3164\u0007\u009B$unicodeTagA\uD800"))
    }

    @Test
    fun `OrderReplyFormatter sanitiza chave Pix omite bloco vazio e limpa C0 C1 bidi e VT FF NEL em textos`() {
        val withSpoof = OrderReply.OrderConfirmed(
            orderNumber = 12,
            name = "\u202EAna\u0007\u0085Paula\u009B",
            cart = listOf(sampleItem),
            totalCents = 2500L,
            paymentMethod = PaymentMethod.PIX,
            addressDisplay = "Rua A, 10",
            eta = "30 min",
            pixKey = "\u202Epix_casa*+~`@exemplo.com\u0007\u009B\u3164",
            pixHolder = "Casa\u000Bda\u000CAna\u009B",
        )
        val formatted = formatter.format(withSpoof)
        assertTrue("nome deve ter controles removidos e NEL convertido em espaco: $formatted", "*Pedido #12 recebido, Ana Paula!*" in formatted)
        assertTrue("chave Pix limpa preservando simbolos de email: $formatted", "*Chave Pix:* pix_casa*+~`@exemplo.com (Casa da Ana)" in formatted)
        assertFalse(formatted.contains('\u202E'))
        assertFalse(formatted.contains('\u0007'))
        assertFalse(formatted.contains('\u009B'))
        assertFalse(formatted.contains('\u3164'))

        // Chave Pix que fica vazia apos limpeza omite o bloco Pix por completo
        val emptyAfterClean = withSpoof.copy(pixKey = "\u202E\u0007\u3164\u009B")
        val withoutPix = formatter.format(emptyAfterClean)
        assertFalse("bloco Pix deve ser omitido quando chave fica vazia apos limpeza", "*Chave Pix:*" in withoutPix)

        // Menu/categoria limpa C0/C1/bidi e VT/FF/NEL em cleanMenuPart e safe
        val menuReply = OrderReply.ChooseProduct(
            categoryName = "Pratos\u000BQuentes\u0085\u009B\u202E",
            offers = listOf(
                OfferLine(
                    label = "Feijoada\u000CCompleta\u0007\u009B",
                    unitPriceCents = 3000L,
                    fromPrice = false,
                    hasReturnableDeposit = false,
                ),
            ),
        )
        val formattedMenu = formatter.format(menuReply)
        assertTrue("*Pratos Quentes*" in formattedMenu)
        assertTrue("Feijoada Completa — R$ 30,00" in formattedMenu)
    }

    @Test
    fun `TextosDaCasa sanitiza chave Pix em chaveDoPedido e chaveComOutroGuardado`() {
        val dirtyKey = "\u202E+5534999990000\u0007\u3164\u009B"
        val pedido = TextosDaCasa.chaveDoPedido(listOf(7), dirtyKey)
        assertTrue("+5534999990000" in pedido)
        assertFalse(pedido.contains('\u202E'))
        assertFalse(pedido.contains('\u0007'))
        assertFalse(pedido.contains('\u3164'))

        val outro = TextosDaCasa.chaveComOutroGuardado(listOf(7, 8), dirtyKey)
        assertTrue("+5534999990000" in outro)
        assertFalse(outro.contains('\u202E'))
    }

    @Test
    fun `TelasDoFechamento textoRecebido sanitiza chave Pix e omite bloco quando chave fica vazia`() {
        val agora = Instant.parse("2026-12-28T15:00:00Z")
        val fuso = ZoneId.of("America/Sao_Paulo")
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio("p", "Pratos", TipoCardapio.PRINCIPAL)),
            categorias = emptyList(),
            itens = emptyList(),
        )
        val casa = casaNoTurno(cardapio, emptyList(), CasaAgora(), agora, fuso)
        val lojaSuja = LojaNoTurno(
            casa = casa,
            agora = agora,
            nome = "Cantina da Vila",
            pagamentos = Pagamento.entries.toSet(),
            pixChave = "\u202Epix_casa*+~`@cantina.exemplo\u0007\u3164\u009B",
        )

        val recebidoPix = textoRecebido(
            numero = 20,
            conferirIdade = false,
            recebimento = Recebimento.ENTREGA,
            pagamento = Pagamento.PIX,
            totalCents = 2500L,
            previsaoDe = null,
            previsaoAte = null,
            loja = lojaSuja,
        )
        assertTrue("chave Pix sanitizada deve aparecer em textoRecebido: $recebidoPix", "pix_casa*+~`@cantina.exemplo" in recebidoPix)
        assertFalse(recebidoPix.contains('\u202E'))
        assertFalse(recebidoPix.contains('\u0007'))
        assertFalse(recebidoPix.contains('\u3164'))
        assertFalse(recebidoPix.contains('\u009B'))

        // Parte no Pix com dinheiro tambem sanitiza
        val recebidoParte = textoRecebido(
            numero = 21,
            conferirIdade = false,
            recebimento = Recebimento.ENTREGA,
            pagamento = Pagamento.DINHEIRO,
            totalCents = 2500L,
            previsaoDe = null,
            previsaoAte = null,
            loja = lojaSuja,
            parteNoPix = true,
        )
        assertTrue("pix_casa*+~`@cantina.exemplo" in recebidoParte)
        assertFalse(recebidoParte.contains('\u202E'))

        // Chave composta apenas por lixo invisivel omite o bloco Pix
        val lojaChaveVazia = lojaSuja.copy(pixChave = "\u202E\u0007\u3164\u009B")
        val semBlocoPix = textoRecebido(
            numero = 22,
            conferirIdade = false,
            recebimento = Recebimento.ENTREGA,
            pagamento = Pagamento.PIX,
            totalCents = 2500L,
            previsaoDe = null,
            previsaoAte = null,
            loja = lojaChaveVazia,
        )
        assertFalse("bloco Chave Pix deve ser omitido quando chave fica vazia apos limpeza", "Chave Pix" in semBlocoPix)
    }
}
