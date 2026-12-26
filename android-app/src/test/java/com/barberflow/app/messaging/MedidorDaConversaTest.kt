package com.barberflow.app.messaging

import android.app.Application
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.testOrderEntity
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Mede frases na conversa inteira: processador, fila, motor e banco de verdade. O arquivo vem de `-Dmedidor.frases=CAMINHO`, com uma frase por
 * linha (cada uma nos quatro estados) ou um JSON por linha com `mensagens`, a lista de balões de um pedido. Não julga nada: só conta.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MedidorDaConversaTest : OwnerNoticeHarness() {
    private enum class Estado(val nome: String) { SEM_PEDIDO("sem pedido"), ABERTO("pedido aberto"), ENTREGUE("entregue ha 1 h"), ESPERA("espera, entregue ha 1 h") }

    /** [casa]: a casa foi chamada, ou, na espera, o celular dela toca de novo. */
    private data class Medida(val casa: Boolean, val assuntos: List<AssuntoGrave>, val olhar: List<String>, val leuSamu: Boolean, val lido: String)

    private val min = 60_000L
    private var agora = 0L
    private var n = 0
    private val avisos = mutableListOf<OwnerNotice>()

    @Before fun abrir() = runBlocking {
        val cardapio: CardapioDaCasa = SampleRestaurante.cardapio("marmita")
        val turnos = cardapio.cardapios.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to turnos })
        agora = clock
    }

    private suspend fun diz(conversa: String, fala: String, depois: Long = 5_000L): String {
        agora += depois; val saiu = fake.sent.size; avisos.clear()
        OperationalMessageProcessor(db = db, adapter = fake, enabled = { true }, now = { agora + 100 }, onOwnerNotice = { avisos += it }).process(batch(conversa, event("m-${++n}", fala, time = agora)))
        return fake.sent.drop(saiu).joinToString("\n") { it.second }
    }

    private suspend fun conversaNova(): Pair<String, String> {
        val conversa = "wa:" + (++n).toString().padStart(64, '0'); val cliente = "medida-$n"
        registerLinkedClient(conversa, cliente, "Cliente Teste"); return conversa to cliente
    }

    private suspend fun mede(fala: String, estado: Estado): Medida {
        val (conversa, cliente) = conversaNova()
        if (estado != Estado.SEM_PEDIDO) {
            val aberto = estado == Estado.ABERTO; val haMinutos = if (aberto) 20L else 100L
            db.orders().insertOrder(testOrderEntity("pedido-$n", n, cliente, (if (aberto) OrderStatus.ACCEPTED else OrderStatus.DELIVERED).name, createdAt = agora - haMinutos * min).copy(deliveredAt = if (aberto) null else agora - 60 * min))
        }
        if (estado == Estado.SEM_PEDIDO) diz(conversa, "oi")
        if (estado == Estado.ESPERA) { diz(conversa, "falar com a casa"); check(isWaitingForStoreNow(db, conversa)) }
        val lido = diz(conversa, fala, depois = if (estado == Estado.ESPERA) 5 * min else 5_000L)
        val naEspera = avisos.filterIsInstance<OwnerNotice.AssuntoNaEspera>().flatMap { it.assuntos }
        val chamou = avisos.filterIsInstance<OwnerNotice.StoreRequested>()
        return Medida(
            casa = if (estado == Estado.ESPERA) naEspera.isNotEmpty() else chamou.isNotEmpty(),
            assuntos = (naEspera + chamou.flatMap { it.assuntos }).distinct(),
            olhar = avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo.name } + avisos.filterIsInstance<OwnerNotice.DeixouMensagem>().map { "BANDEJA" }, leuSamu = "192" in lido, lido = lido,
        )
    }

    /** O que fica depois dos balões de um pedido: a última tela e o que iria ao papel. */
    private suspend fun pedidoDe(baloes: List<String>): String {
        val (conversa, _) = conversaNova(); val lido = baloes.map { diz(conversa, it) }.lastOrNull().orEmpty()
        val p = RoomOrderSessionStore(db).load(conversa)?.state?.pedido
        return "itens=${p?.montagem?.carrinho?.size ?: 0} | casa=${sim(isWaitingForStoreNow(db, conversa))} | Observacao: ${p?.observacao.orEmpty()}\n$lido"
    }

    private fun sim(b: Boolean) = if (b) "SIM" else "nao"
    private fun Medida.linha() = "casa=${sim(casa)} assunto=${assuntos.joinToString("+").ifEmpty { if (casa) "RECADO" else "-" }} 192=${sim(leuSamu)}" + if (olhar.isEmpty()) "" else " olhar=${olhar.joinToString("+")}"

    @Test fun medeOArquivoDeFrases() = runBlocking {
        val caminho = System.getProperty("medidor.frases"); assumeTrue("sem -Dmedidor.frases", caminho != null)
        val linhas = File(requireNotNull(caminho)).readLines().map { it.removePrefix("\uFEFF").trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val casas = mutableMapOf<Estado, Int>(); val samus = mutableMapOf<Estado, Int>()
        for ((i, linha) in linhas.withIndex()) {
            if (linha.startsWith("{")) {
                val json = JSONObject(linha); val baloes = json.getJSONArray("mensagens").let { a -> (0 until a.length()).map(a::getString) }
                println("MEDIDA ${json.optString("id", "${i + 1}")} | ${baloes.joinToString(" / ")}\n${pedidoDe(baloes).prependIndent("    ")}"); continue
            }
            println("MEDIDA ${i + 1} | $linha")
            for (estado in Estado.entries) {
                val m = mede(linha, estado); println("    ${estado.nome.padEnd(24)} ${m.linha()}")
                if (m.casa) casas.merge(estado, 1, Int::plus); if (m.leuSamu) samus.merge(estado, 1, Int::plus)
            }
        }
        val frases = linhas.count { !it.startsWith("{") }
        if (frases > 0) for (estado in Estado.entries) println("MEDIDA TOTAL ${estado.nome.padEnd(24)} casa=${casas[estado] ?: 0} de $frases, 192=${samus[estado] ?: 0} de $frases")
    }

    /** O medidor mede: cada estado responde diferente, e um pedido em balões chega ao carrinho. */
    @Test fun oMedidorSeparaOsQuatroEstados() = runBlocking {
        val casa = { fala: String -> Estado.entries.map { runBlocking { mede(fala, it).casa } } }
        assertEquals(listOf(true, true, true, true), casa("passei mal com a marmita"))
        assertEquals("só quem recebeu conta o que houve", listOf(false, true), listOf(mede("a sacola rasgou no caminho", Estado.SEM_PEDIDO).casa, mede("a sacola rasgou no caminho", Estado.ENTREGUE).casa))
        assertEquals(listOf(AssuntoGrave.RECADO), mede("a sacola rasgou no caminho", Estado.ESPERA).assuntos)
        assertEquals(listOf(false, false, false, false), casa("obrigada"))
        assertTrue(mede("passei mal com a marmita", Estado.ENTREGUE).leuSamu); assertTrue(!mede("o rapaz deixou no vizinho", Estado.ENTREGUE).leuSamu)
        assertTrue(pedidoDe(listOf("oi", "sou alérgica a camarão")), "Observacao: sou alérgica a camarão" in pedidoDe(listOf("oi", "sou alérgica a camarão")))
    }
}
