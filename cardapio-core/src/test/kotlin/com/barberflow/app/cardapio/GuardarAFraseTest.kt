package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A frase que nenhuma pergunta entendeu vai no recado do pedido, e o cliente lê isso (decisão da caça 68, itens g a l). */
class GuardarAFraseTest {
    private val ateOPagamento = arrayOf("Fechar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo")
    private val crohn = "tenho crohn, nada de verdura crua"
    private val seFor = "Se for alergia, mande *falar com a casa*."

    /** O que a conversa faz com a mensagem que não escolheu nada. */
    private fun Fechando.guarda(vararg baloes: String): Fechando {
        val antes = p; diz(*baloes); a = guardarAFrase(antes, falar, baloes.toList(), habitual, loja); p = a.pedido; return this
    }
    private fun vai(frase: String) = "Vai como recado junto com o seu pedido: \"$frase\"\nEle não muda os itens nem o preço. Se for alergia ou precisar de resposta, mande *falar com a casa*."
    private fun passos(): Map<String, () -> Fechando> = mapOf(
        "lista" to { Fechando(marmita()).comeca().faz("Marmita") }, "carrinho" to { marmitaPronta() }, "receber" to { marmitaPronta().faz("Fechar") }, "bairro" to { marmitaPronta().faz("Fechar", "Entregar") },
        "pagamento" to { marmitaPronta().faz(*ateOPagamento) }, "troco" to { marmitaPronta().faz(*ateOPagamento, "Dinheiro, com") }, "resumo" to { noResumo() },
    )
    private fun noEndereco() = marmitaPronta().faz("Fechar", "Entregar", "Centro")

    @Test fun aFraseQueNinguemEntendeuVaiNoRecadoEEleLe() {
        for ((onde, abre) in passos()) for (fala in listOf(crohn, "to com 8 meses de gravidez, nada cru", "bife bem passado e sem casca de pão por favor")) {
            val c = abre(); val parte = c.parte; val opcoes = c.opcoes; c.guarda(fala)
            assertEquals("$onde | $fala", fala, c.p.observacao); assertEquals("$onde | $fala", vai(fala), c.avisos)
            assertEquals(onde, parte, c.parte); assertEquals("$onde repete a pergunta", opcoes, c.opcoes); assertFalse("$onde continua contando como não entendida", c.falar.entendeu)
        }
        // No resumo volta a tela inteira, já com a observação.
        val r = noResumo().guarda(crohn); assertTrue(r.texto, "\nObservação: $crohn\n" in r.texto); assertTrue(r.texto, "*Confira seu pedido*" in r.texto)
        assertEquals("o 1 depois de ler leva o recado", crohn, r.faz("Confirmar").fechado.observacao)
    }

    @Test fun oSegundoRecadoSeJuntaEORepetidoNao() {
        val c = marmitaPronta().guarda(crohn).guarda("meu sogro não mastiga nada duro"); assertEquals("$crohn; meu sogro não mastiga nada duro", c.p.observacao)
        assertEquals("$crohn; meu sogro não mastiga nada duro", c.guarda(crohn).p.observacao)
    }

    @Test fun doisBaloesONumeroNaoEntraNemEscolhe() {
        val c = noResumo().guarda("tenho gastrite", "1"); assertEquals("tenho gastrite", c.p.observacao); assertEquals(Parte.RESUMO, c.parte)
    }

    /** Copiou a opção de uma tela que já passou: não escolhe, e também não é recado. A frase que veio junto é. */
    @Test fun linhaDeOpcaoCopiadaNaoViraRecado() {
        for ((onde, abre) in passos()) for (linha in listOf("*9*  Capricha no tempero", "9  Capricha no tempero", "*9)*  Capricha no tempero", "9 📝 Capricha no tempero")) {
            val c = abre().guarda(linha); assertEquals("$onde | $linha", "", c.p.observacao); assertFalse("$onde | $linha", "Vai como recado" in c.texto)
            assertEquals("$onde | $linha e a frase", crohn, abre().guarda(linha, crohn).p.observacao)
        }
        assertEquals("", noEndereco().guarda("*9*  Não tirar nada").p.observacao); assertEquals(null, recadoDoMenu(Pedido(), "*9*  Capricha no tempero", marmitaPronta().loja))
        for (fala in listOf("2 crianças vão comer, capricha no tempero", "*capricha no tempero*")) assertTrue(fala, marmitaPronta().guarda(fala).p.observacao.isNotEmpty())
    }

    @Test fun noEnderecoFicaGuardadaEAConferenciaAparece() {
        for (fala in listOf(crohn, "meu filho de 2 anos tem refluxo", "dona Rita do bar")) {
            val c = noEndereco().guarda(fala); assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte); assertEquals(fala, fala, c.p.observacao); assertTrue(fala, c.falar.entendeu)
            assertTrue(c.texto, "Se era um recado, ele já vai com o pedido. Mande 2 e escreva o endereço." in c.texto); assertFalse(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto)
        }
        val um = noEndereco().guarda(crohn).faz("Está certo"); assertEquals(Parte.PAGAMENTO, um.parte); assertEquals(crohn, um.p.observacao)
        val dois = noEndereco().guarda(crohn).faz("Corrigir"); assertEquals(Parte.ENDERECO, dois.parte); assertEquals(crohn, dois.p.observacao)
        for (fala in listOf("jardim das acacias, porta verde", "Tiradentes 450", "Getúlio Vargas 45", "Rua das Flores, 120, sem campainha")) {
            val c = noEndereco().guarda(fala); assertEquals(fala, "", c.p.observacao); assertFalse(c.texto, "recado" in c.texto)
        }
        // Dinheiro e troca de item não vão ao papel nem por aqui: fica a linha de sempre.
        noEndereco().guarda("ja paguei o outro").let { c -> assertEquals("", c.p.observacao); assertTrue(c.texto, TextosDaCasa.NAO_PARECE_ENDERECO in c.texto) }
        noEndereco().guarda("troca a coca por suco").let { c -> assertEquals("", c.p.observacao); assertEquals("nem vira a rua", null, c.p.endereco); assertTrue(c.texto, TelasDoFechamento.MUDE_NO_RESUMO in c.texto) }
    }

    @Test fun oQueTemOutroCaminhoNaoVaiAoPapel() {
        for (fala in listOf(
            "quero aquele", "pode ser esse mesmo", "o mesmo de sempre", "de calabresa", "só um minuto", "boa noite", "sim, pode mandar", "tudo certo", "não sei", "abacaxi", "12", "arroz e feijão", "marmita m",
            "ja paguei o outro", "vou pagar metade agora", "o pix caiu", "troco pra cinquenta", "tem batata frita?", "qual a mais pedida", "quanto tempo leva",
        )) for ((onde, abre) in passos()) { val c = abre().guarda(fala); assertEquals("$onde | $fala", "", c.p.observacao); assertFalse("$onde | $fala", "Vai como recado" in c.texto) }
        for (fala in listOf("Santa Mônica", "Parque do Ipê", "eu moro no Parque do Ipê")) assertEquals(fala, "", passos().getValue("bairro")().guarda(fala).p.observacao)
        assertEquals("", passos().getValue("troco")().guarda("pra cinquenta").p.observacao)
    }

    @Test fun perguntaComAfirmacaoJuntoVaiEPerguntaPuraNao() {
        for (fala in listOf("minha tia não pode cafeína, qual refri não tem?", "fiz redução de estômago, dá pra vir menos?", "tem que ser sem tempero pronto, faço diálise")) assertEquals(fala, fala, marmitaPronta().guarda(fala).p.observacao)
        for (fala in listOf("tem alguma coisa sem molho?", "qual vem mais cheia?", "moça, dá pra vir menos?")) assertEquals(fala, "", marmitaPronta().guarda(fala).p.observacao)
    }

    @Test fun trocarOuTirarItemEnsinaOCaminho() {
        for (fala in listOf("tira a coca", "troca a coca por um suco", "bota mais uma marmita grande", "em vez da marmita manda uma pizza", "esquece o refrigerante", "deixa só a marmita")) {
            val r = noResumo().guarda(fala); assertEquals(fala, "", r.p.observacao); assertEquals(fala, "Para mudar o pedido, mande 3. $seFor", r.avisos)
            val p = marmitaPronta().faz(*ateOPagamento).guarda(fala); assertEquals(fala, "", p.p.observacao); assertEquals(fala, "Para mudar o pedido, faça isso no resumo. $seFor", p.avisos)
            val c = marmitaPronta().guarda(fala); assertEquals(fala, "", c.p.observacao)
        }
        val tira = marmitaPronta().guarda("tira a coca"); assertEquals("Para mudar o pedido, mande ${tira.opcoes.indexOf("Tirar um item") + 1}. $seFor", tira.avisos)
        // Ingrediente é recado, e a saúde de alguém na mesma frase vale mais do que a troca.
        for (fala in listOf("tira a cebola", "tira o feijão", "manda bastante guardanapo", "capricha no molho", "em vez de tocar a campainha me liga", "troca o suco por água, meu pai não pode açúcar nenhum")) assertEquals(fala, fala, marmitaPronta().guarda(fala).p.observacao)
    }

    @Test fun cancelarDeOutroJeitoEnsinaENaoEsvazia() {
        for (fala in listOf("acho que vou cancelar tudo", "desisti, vou comer fora", "apaga tudo que eu vou começar de novo")) for (abre in listOf(::marmitaPronta0, ::noResumo0)) {
            val c = abre().guarda(fala); assertEquals(fala, "Para cancelar o pedido, mande *cancelar*.", c.avisos); assertEquals(fala, 1, c.p.montagem.carrinho.size); assertEquals(fala, "", c.p.observacao)
        }
    }
    private fun marmitaPronta0() = marmitaPronta()
    private fun noResumo0() = noResumo()

    @Test fun oQueNaoCabeNaoSome() {
        val cheio = noResumo().faz("Escrever", "a".repeat(195), "Escrever", "b".repeat(195)); val antes = cheio.p.observacao
        cheio.guarda("manda dois garfos e bastante guardanapo"); assertEquals(antes, cheio.p.observacao); assertEquals("Não anotei esse recado. Mande *falar com a casa*.", cheio.avisos)
        assertTrue("as letras da alergia continuam reservadas", "sou alérgica a camarão" in cheio.faz("Escrever", "sou alérgica a camarão").p.observacao)
    }

    @Test fun noMenuSoARecado() {
        val loja = marmitaPronta().loja
        assertEquals(crohn to vai(crohn), recadoDoMenu(Pedido(), crohn, loja)?.let { (p, texto) -> p.observacao to texto })
        for (fala in listOf("tira a coca", "acho que vou cancelar", "tem batata?", "quero aquele", "ja paguei o outro")) assertEquals(fala, null, recadoDoMenu(Pedido(), fala, loja))
    }

    /** Verbo de mudar com o tamanho, a quantidade ou o item: o papel contradiria a conta. */
    @Test fun mudarTamanhoEQuantidadeEnsinaOCaminho() {
        for (fala in listOf("aumenta pra duas marmitas", "muda a marmita pra M", "na verdade quero a grande", "coloca mais uma igual", "troca o suco por refrigerante")) {
            val r = noResumo().guarda(fala); assertEquals(fala, "", r.p.observacao); assertEquals(fala, "Para mudar o pedido, mande 3. $seFor", r.avisos)
            for ((onde, abre) in passos() - "lista" - "resumo") { val c = abre().guarda(fala); assertEquals("$onde | $fala", "", c.p.observacao); assertTrue("$onde | $fala | ${c.avisos}", "Para mudar o pedido, " in c.avisos) }
        }
        for (fala in listOf("aumenta o molho", "diminui a pimenta", "acrescenta um pouco de farofa", "troca a colher por garfo", "na verdade eu gosto bem passado")) for (onde in listOf("carrinho", "pagamento", "resumo")) { val c = passos().getValue(onde)().guarda(fala); assertEquals("$onde | $fala", fala, c.p.observacao); assertEquals("$onde | $fala", vai(fala), c.avisos) }
    }

    @Test fun preparoETalherVaoAoPapel() {
        for (fala in listOf("coloca o arroz separado", "manda 2 garfos")) { val r = noResumo().guarda(fala); assertEquals(fala, fala, r.p.observacao); assertEquals(fala, vai(fala), r.avisos) }
        for (fala in listOf("troca o bife, não como carne vermelha", "tira a linguiça, nada de porco", "muda o arroz, evito glúten")) assertEquals(fala, fala, noResumo().guarda(fala).p.observacao)
    }

    /** Com qualquer outra coisa junto, a frase vai, e ele lê que o tamanho ainda depende dele. */
    @Test fun trocaComRestricaoVaiEEnsinaOCaminho() {
        for (fala in listOf("na verdade quero a grande sem salada", "muda pra G sem leite", "na verdade são três marmitas, uma é da vó hipertensa", "aumenta pra 3 marmitas, uma é de quem opera amanhã")) {
            val r = noResumo().guarda(fala); assertEquals(fala, fala, r.p.observacao); assertEquals(fala, vai(fala) + "\nPara mudar o pedido, mande 3.", r.avisos)
        }
    }

    /** Quem acha que confirmou não pode ler que virou recado: o pedido ficaria parado. */
    @Test fun quemAchaQueConfirmouLeComoConfirmar() {
        for (fala in listOf("confirmado pode fazer", "pode preparar", "fechou então", "pode separar meu pedido, por favor", "tá certo, pode liberar", "isso, manda ver")) { val r = noResumo().guarda(fala); assertEquals(fala, "", r.p.observacao); assertEquals(fala, "Para confirmar, mande 1.", r.avisos); assertEquals(fala, Parte.RESUMO, r.p.parte); assertTrue(fala, r.a !is Andamento.Confirmado) }
        for (fala in listOf("pode fazer sem cebola", "manda bastante farofa", "pode preparar bem passado", "fecha bem a tampa", "pode mandar com o molho à parte")) assertEquals(fala, fala, noResumo().guarda(fala).p.observacao)
    }
}
