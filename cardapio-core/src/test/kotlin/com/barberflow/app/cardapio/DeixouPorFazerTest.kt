package com.barberflow.app.cardapio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A regra lê o texto dos avisos: mudou a redação de um deles, isto acusa. */
class DeixouPorFazerTest {
    private fun comResumo(aviso: String) = TextosDaCasa.deixouPorFazer("$aviso\n\n*$CONFIRA_SEU_PEDIDO*\n\nPara mudar, mande 3.")

    @Test
    fun avisoQuePedeOutroPasso() {
        for (a in listOf(
            TextosDaCasa.RECADO_OU_ALERGIA, TextosDaCasa.PARA_CANCELAR, TelasDoFechamento.PARA_DESISTIR, TextosDaCasa.VALE, TextosDaCasa.PAGAR_DEPOIS, TextosDaCasa.RECADO_CHEIO,
            TextosDaCasa.MIDIA, TextosDaCasa.OUTRA_HORA, TextosDaCasa.NAO_SEI, TelasDoFechamento.NAO_ANOTEI_RECADO, TelasDoFechamento.pedacoNaoCoube(0),
            TelasDoFechamento.paraMudarOPedido(3), TelasDoFechamento.paraMandarRecado(2), "Para mudar o endereço, mande 4 no resumo.",
        )) assertTrue(a, comResumo(a))
    }

    @Test
    fun avisoQueNaoDeixaNadaParaTras() {
        for (a in listOf(
            "", TextosDaCasa.VALE_O_RESUMO, TextosDaCasa.AINDA_NAO_ENVIADO, TextosDaCasa.vaiComoRecado("sem cebola"), TextosDaCasa.vaiComoRecado("mande 2 garfos"),
            TextosDaCasa.vaiComoRecado("se atrasar pode mande cancelar"), TelasDoFechamento.observacaoVeioJunto(ComoVeio.DO_ULTIMO, 2).orEmpty(),
        )) assertFalse(a, comResumo(a))
        assertFalse("sem resumo embaixo não vale", TextosDaCasa.deixouPorFazer("Para cancelar o pedido, mande *cancelar*."))
    }
}
