package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.messaging.OperationalEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Pizza" e, antes de a pergunta do tamanho sair, "e uma coca": a segunda mensagem dentro das perguntas do prato e do fechamento. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MedirMontagemTest : RestauranteWhatsAppHarness() {
    override val dbName: String = "medir-montagem.db"
    private var clientes = 0

    private suspend fun casa() {
        seedCasaDaPraca()
        val mudou = RoomCasaRepository(db).mudar { c, turnos ->
            c.copy(
                itens = listOf(
                    Item("marmita", "pratos", "Marmita", precoCents = 2_200L, ordem = 1),
                    Item("pizza", "pratos", "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES, ordem = 2),
                    Item("coca", "pratos", "Coca-Cola lata", precoCents = 600L, ordem = 3),
                ) + c.itens.map { it.copy(ordem = 4) },
                etapas = listOf(
                    Etapa("mistura", "marmita", TipoEtapa.ESCOLHA, "mistura", Limite(1, 1)),
                    Etapa("tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 1),
                    Etapa("sab", "pizza", TipoEtapa.SABORES, "sabores", Limite(1, 2), ordem = 2),
                ),
                opcoes = listOf(
                    OpcaoDaEtapa("m-frango", "mistura", "frango", precoCents = 0L, ordem = 1), OpcaoDaEtapa("m-bife", "mistura", "bife", precoCents = 0L, ordem = 2),
                    OpcaoDaEtapa("t-g", "tam", "grande", ordem = 1), OpcaoDaEtapa("t-b", "tam", "broto", ordem = 2),
                    OpcaoDaEtapa("s-c", "sab", "calabresa", precoPorTamanho = mapOf("t-g" to 4_600L, "t-b" to 3_000L), ordem = 1),
                    OpcaoDaEtapa("s-p", "sab", "portuguesa", precoPorTamanho = mapOf("t-g" to 4_700L, "t-b" to 3_100L), ordem = 2),
                    OpcaoDaEtapa("s-f", "sab", "frango", precoPorTamanho = mapOf("t-g" to 4_500L, "t-b" to 2_900L), ordem = 3),
                ),
                lista = listOf("frango", "bife", "grande", "broto", "calabresa", "portuguesa").map { OpcaoDaCasa(it, it.replaceFirstChar(Char::uppercase)) },
            ) to turnos
        }
        assertEquals(ResultadoDaMudanca.Gravada, mudou)
    }

    private val caminhos = linkedMapOf("menu" to (emptyList<String>() to "Oi"), "lista" to (listOf("Oi") to "1"), "busca" to (listOf("Oi", "1") to "coca"), "pedirMais" to (listOf("Oi", "1", "3") to "2"),
        "tamanho" to (listOf("Oi", "1") to "2"),
        "sabor" to (listOf("Oi", "1", "2") to "1"),
        "mistura" to (listOf("Oi", "1") to "1"),
        "depoisDaMistura" to (listOf("Oi", "1", "1") to "1"),
        "depoisDoSabor" to (listOf("Oi", "1", "2", "1") to "1"),
        "quantas" to (listOf("Oi", "1") to "3,4"),
        "quantidade" to (listOf("Oi", "1", "3") to "3"),
        "carrinho" to (listOf("Oi", "1") to "3"),
        "bairro" to (listOf("Oi", "1", "3") to "1"),
        "endereco" to (listOf("Oi", "1", "3", "1") to "1"),
        "confere" to (listOf("Oi", "1", "3", "1", "1") to "Rua das Flores, 120"),
        "pagamento" to (listOf("Oi", "1", "3", "1", "1", "Rua das Flores, 120") to "1"),
        "resumo" to (listOf("Oi", "1", "3", "1", "1", "Rua das Flores, 120", "1") to "3"),
    )

    private val frases = listOf("", "e uma coca", "coca", "tem coca?", "quero uma feijoada também", "feijoada", "tem opção vegana?", "tem lasanha?", "frango", "calabresa", "sem cebola", "obrigado",
        "e duas cocas", "pizza grande", "duas", "grande", "pix", "sim", "voltar", "sin", "confima", "pixx", "capricha no feijão", "troca a coca", "tira a coca", "asdfg", "só isso", "pode fechar", "mais nada", "quero pagar no pix", "vou buscar", "manda talher", "bem passado", "sem gelo e com limão", "frango bem passado", "não quero cebola", "troco pra 50", "é pra viagem", "deixa na portaria", "fecha", "quero mais uma", "cancela", "feijoada sem cebola", "uma coca sem gelo", "uma feijoada pra minha vó que tem gastrite")

    private suspend fun outroCliente(): String { val quem = "wa:" + (++clientes).toString().padStart(64, '0'); seedClient(quem, "c-$clientes", "Lucas"); return quem }
    private suspend fun manda(quem: String, vararg e: OperationalEvent) = processor().process(batch(*e, conversationId = quem))
    private fun desde(quem: String, n: Int) = fake.sent.drop(n).filter { it.first == quem }.joinToString(" --- ") { it.second }.replace("\n", " / ")
    private suspend fun guardado(quem: String) = RoomOrderSessionStore(db).load(quem)?.state?.let { s ->
        "${s.step}/${s.pedido.parte}/${s.pedido.montagem.tela} carrinho=${s.pedido.montagem.carrinho.map { it.itemId to it.quantidade }} rascunho=${s.pedido.montagem.rascunho?.itemId} obs=${s.pedido.observacao}"
    }

    @Test
    fun medir() = runBlocking<Unit> {
        casa()
        for ((onde, caminho) in caminhos) for (frase in frases) for (calma in listOf(true, false)) {
            val (ida, abre) = caminho; val quem = outroCliente(); for (f in ida) say(f, conversationId = quem)
            val n: Int
            if (calma || frase.isEmpty()) {
                if (frase.isEmpty()) { if (!calma) continue; n = fake.sent.size; say(abre, conversationId = quem) } else { say(abre, conversationId = quem); n = fake.sent.size; say(frase, conversationId = quem) }
            } else {
                n = fake.sent.size; now += 10_000L; manda(quem, event(abre, time = now - 900L), event(frase, time = now - 300L))
            }
            println("@@M $onde | ${if (calma) "CALMA " else "PRESSA"} | $frase | ${desde(quem, n).take(700)} || ${guardado(quem)}")
        }
    }

    /** Três mensagens seguidas: o aviso da segunda não pode sumir, nem levar para outra tela um número que é dela. */
    @Test
    fun tresMensagens() = runBlocking<Unit> {
        casa()
        val ultimas = listOf("e um suco", "e uma feijoada", "sem cebola", "obrigado", "2", "0", "tem coca?")
        for ((onde, caminho) in caminhos) for (meio in listOf("e uma coca", "sem cebola", "frango")) for (fim in ultimas) {
            val (ida, abre) = caminho; val quem = outroCliente(); for (f in ida) say(f, conversationId = quem)
            val n = fake.sent.size; now += 10_000L
            manda(quem, event(abre, time = now - 900L), event(meio, time = now - 600L), event(fim, time = now - 300L))
            println("@@T $onde | $meio | $fim | ${desde(quem, n).take(700)} || ${guardado(quem)}")
        }
    }
}
