package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Repetir o último" traz a observação do pedido passado inteira, à vista no resumo. Quem não leu o resumo não pode perder a alergia. */
class RepetirTrazORecadoTest {
    private val aviso = "Trouxe também a observação do último pedido. Se mudou, mande *2* para completar ou apagar."
    private val camarao = "sou alérgica a camarão, tocar no 12"
    /** O robô não reconhece esta como saúde, e é por isso que a observação vem inteira. */
    private val empolado = "Meu filho fica todo empolado com amendoim"
    private val linhas = marmitaPronta().p.montagem.carrinho
    private val ateOResumo = arrayOf("Entregar", "Centro", "Rua das Flores, 120, portão azul", "Está certo", "Pix")

    private fun repetido(recado: String, agora: String = "") = Fechando(marmita()).also { it.p = Pedido(observacao = agora) }.repete(linhas, recado = recado)
    private fun noResumoCom(recado: String, agora: String = "") = repetido(recado, agora).faz(*ateOResumo).also { assertEquals(Parte.RESUMO, it.parte) }

    @Test fun oRecadoVemInteiroComOAvisoEmCimaEVaiParaACasa() {
        assertFalse("esta o robô não reconhece", ALERGIA_DITA.containsMatchIn(nomeSimples(empolado)) || falaDeRestricao(nomeSimples(empolado)))
        for (recado in listOf(camarao, empolado, "É aniversário hoje", "sem talher; tenho alergia; amendoim $ALERGIA_INCOMPLETA")) {
            val c = noResumoCom(recado)
            assertTrue(c.texto, c.texto.startsWith("$aviso\n\n*Confira seu pedido*\n")); assertTrue(c.texto, "\nObservação: ${limpo(recado)}\n" in c.texto)
            assertEquals("o número é o da opção", "Escrever uma observação", c.opcoes[aviso.substringAfter("mande *").substringBefore('*').toInt() - 1])
            assertEquals("o aviso não segura o 1", recado, c.diz("1").fechado.observacao)
        }
    }

    @Test fun ultimoPedidoSemObservacaoNaoMudaNada() {
        for (vazio in listOf("", "  ")) assertEquals(noResumo().texto, noResumoCom(vazio).texto)
    }

    @Test fun mexerNoRecadoTiraOAvisoDeVez() {
        val apagou = noResumoCom(camarao).diz("2"); assertTrue(apagou.texto, "Para apagar, mande 1." in apagou.texto)
        apagou.diz("1"); assertEquals(Parte.RESUMO, apagou.parte); assertEquals(noResumo().texto, apagou.texto)
        // Escrever de novo a mesma coisa é recado dele, e não trazido.
        apagou.faz("Escrever").diz(camarao); assertEquals(camarao, apagou.p.observacao); assertFalse(apagou.texto, aviso in apagou.texto)
        for (escrito in listOf("sem cebola", camarao)) {
            val c = noResumoCom(camarao).diz("2").diz(escrito)
            assertTrue(c.p.observacao, camarao in c.p.observacao && escrito in c.p.observacao); assertFalse(c.texto, aviso in c.texto)
            c.faz("Mudar entrega ou", "Pagamento", "Cartão"); assertEquals(Parte.RESUMO, c.parte); assertFalse("voltou ao resumo", aviso in c.texto)
        }
        // Só olhou, ou mudou outra coisa: o recado continua sendo o trazido.
        assertTrue(aviso in noResumoCom(camarao).diz("2").diz("voltar").texto); assertTrue(aviso in noResumoCom(camarao).faz("Mudar entrega ou", "Pagamento", "Cartão").texto)
        assertTrue(aviso in noResumoCom(camarao).deNovo().texto)
    }

    @Test fun recadoDestaConversaEOAntigoSomamSemRepetir() {
        for ((agora, antigo, junto) in listOf(
            Triple("não posso glúten", camarao, "não posso glúten; $camarao"),
            Triple("tocar a campainha", empolado, "tocar a campainha; $empolado"),
            Triple("Sou alérgica a camarão!", "sou alérgica a camarão; sem talher", "Sou alérgica a camarão!; sem talher"),
            Triple("tenho alergia $ALERGIA_INCOMPLETA", "sem talher", "tenho alergia; sem talher $ALERGIA_INCOMPLETA"),
            Triple("tenho alergia", "tenho alergia $ALERGIA_INCOMPLETA", "tenho alergia $ALERGIA_INCOMPLETA"),
        )) {
            val c = noResumoCom(antigo, agora); assertEquals(junto, c.p.observacao); assertTrue(c.texto, c.texto.startsWith(aviso))
            c.repete(linhas, recado = antigo); assertEquals("repetir de novo não dobra", junto, c.p.observacao)
        }
        val igual = noResumoCom(camarao, camarao); assertEquals(camarao, igual.p.observacao); assertFalse("nada veio do último", aviso in igual.texto)
    }

    @Test fun noLimiteOQueFalaDeSaudeEDeAgoraFicaEOCorteEMarcado() {
        val agora = "sou alérgica a camarão. " + "tocar a campainha ".repeat(9).trim()
        val antigo = "portão azul ".repeat(25).trim() + "; tenho alergia a amendoim; " + "deixar na portaria ".repeat(14).trim()
        assertTrue("${antigo.length}", antigo.length <= MAX_SAUDE && agora.length + antigo.length > MAX_SAUDE)
        val obs = noResumoCom(antigo, agora).p.observacao
        assertTrue("${obs.length}", obs.length <= MAX_SAUDE); assertTrue(obs, obs.endsWith(ALERGIA_INCOMPLETA))
        assertTrue(obs, obs.startsWith("sou alérgica a camarão.")); assertTrue(obs, "tenho alergia a amendoim" in obs)
        assertTrue("o de agora vem antes do comum antigo: $obs", obs.indexOf("tocar a campainha") in 0 until obs.indexOf("portão azul"))
        // Já cortado, com outro recado de agora: continua no limite, com uma marca só.
        val cheio = noResumoCom("tenho alergia a leite " + "a".repeat(500) + " $ALERGIA_INCOMPLETA", "não posso ovo; " + "b".repeat(150)).p.observacao
        assertTrue(cheio, cheio.length <= MAX_SAUDE && cheio.startsWith("não posso ovo") && "tenho alergia a leite" in cheio); assertEquals(cheio, 2, cheio.split(ALERGIA_INCOMPLETA).size)
    }

    @Test fun comItemQueMudouOCarrinhoVemAntesEORecadoEspera() {
        val c = Fechando(marmita().opcao("tam.m") { it.copy(precoCents = 2_500) }).repete(linhas, listOf("Pastel"), camarao)
        assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertFalse("o aviso é do resumo", aviso in c.texto); assertEquals(camarao, c.p.observacao)
        c.faz("Fechar", *ateOResumo); assertTrue(c.texto, c.texto.startsWith(aviso)); assertEquals(camarao, c.diz("1").fechado.observacao)
        val nada = Fechando(marmita()).repete(emptyList(), listOf("Pastel"), camarao)
        assertEquals("nada foi repetido", "" to Tela.ITENS, nada.p.observacao to nada.p.montagem.tela)
    }

    @Test fun oRecadoAtravessaAPerguntaNoMeioESomeSeEleDesiste() {
        val chope = marmitaPronta(marmita().comBebidas()).faz("Pedir mais", "Bebidas", "Cerveja", "Tenho 18", "1").p.montagem.carrinho
        val c = marmitaPronta(marmita().comBebidas()).also { it.p = it.p.copy(observacao = "não posso ovo") }.repete(chope, recado = camarao)
        assertEquals(Tela.IDADE, c.p.montagem.tela); assertEquals("ainda não trocou de pedido", "não posso ovo", c.p.observacao)
        val desistiu = c.p; c.diz("1").faz(*ateOResumo)
        assertEquals("não posso ovo; $camarao", c.p.observacao); assertTrue(c.texto, c.texto.startsWith(aviso))
        c.p = desistiu; c.diz("0"); assertEquals("não posso ovo", c.p.observacao)
        c.comeca().faz("Ver carrinho", "Fechar", *ateOResumo); assertFalse(c.texto, aviso in c.texto); assertFalse(c.texto, "camarão" in c.texto)
    }

    /** O lembrete da frase sai quando a mensagem enche; este aviso não: é por ele que o cliente sabe que há recado antigo. */
    @Test fun oAvisoFicaNoPedidoGrandeEJuntoDaFraseDoComeco() {
        val c = noResumoCom("tenho alergia a leite " + "a".repeat(570))
        c.p = c.p.copy(fraseDoComeco = "2 marmitas sem cebola", montagem = c.p.montagem.copy(carrinho = List(MAX_LINHAS) { linhas.single().copy(quantidade = it + 1) }))
        c.deNovo(); val t = texto(c.falar.fala.copy(avisos = (1..12).map { "Marmita executiva especial $it mudou de R$ 22,00 para R$ 25,00 agora." }, corpo = c.falar.fala.corpo + "c".repeat(MAX_MENSAGEM - c.texto.length)))
        assertTrue("${t.length}", t.length <= MAX_MENSAGEM); assertTrue(t, aviso in t); assertFalse(t, "Você escreveu no começo" in t); assertTrue(t, "*Total" in t)
        val curto = noResumoCom(camarao); curto.p = curto.p.copy(fraseDoComeco = "2 marmitas sem cebola"); curto.deNovo()
        assertTrue(curto.texto, curto.texto.startsWith("$aviso\n\n*Confira seu pedido*\nVocê escreveu no começo: "))
    }
}
