package com.barberflow.app.messaging

import android.app.Application
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.cardapio.Turno
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Escreve conversas inteiras como o cliente as ve. Nao julga nada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ConversasInteirasTest : OwnerNoticeHarness() {
    @Test fun escreve() = runBlocking {
        val sai = StringBuilder(); var n = 0
        for (linha in File(System.getenv("CONV_ENTRADA")).readLines().filter { it.isNotBlank() }) {
            val j = JSONObject(linha); val modelo = j.optString("modelo", "marmita")
            var c = SampleRestaurante.cardapio(modelo)
            val falta = j.optString("falta")
            if (falta.isNotEmpty()) c = c.copy(itens = c.itens.map { if (it.nome == falta) it.copy(ativo = false) else it })
            val (de, ate) = if (j.optBoolean("fechada")) 660 to 900 else 360 to 1_800
            val turnos = c.cardapios.flatMap { k -> (1..7).map { Turno("${k.id}-$it", k.id, it, de, de, ate) } }
            val casa = RoomCasaRepository(db)
            assertEquals(ResultadoDaMudanca.Gravada, casa.mudar { _, _ -> c to turnos })
            casa.mudarCasa { it.copy(entregaAtiva = true, retiradaAtiva = j.optBoolean("retirada", true), enderecoDaCasa = "Rua do Mercado, 10") }
            val loja = RoomStoreRepository(db)
            loja.saveSettings(SampleRestaurante.AJUSTES.copy(minOrderCents = 0L, acceptPix = true, acceptCash = true, acceptCardOnDelivery = true))
            val chatId = "wa:" + (++n).toString().padStart(64, '0')
            if (!j.optBoolean("novo")) registerLinkedClient(chatId, "cli-$n", "Bruna Teste")
            var agora = clock; var respostas = 0; var letras = 0
            sai.append("\n######## ${j.getString("nome")}\n")
            val falas = j.getJSONArray("falas")
            val fila = ArrayDeque((0 until falas.length()).map { falas.getString(it) }); var i = 0; var voltas = 0
            suspend fun estado() = RoomOrderSessionStore(db).load(chatId)?.state
            while (fila.isNotEmpty()) {
                var f = fila.removeFirst(); i++
                if (f.startsWith("@ate ")) {
                    val alvo = f.drop(5); val p = estado()?.pedido
                    if (p?.parte?.name == alvo || voltas > 25) { voltas = 0; continue }
                    voltas++; fila.addFirst(f); f = if (estado()?.step?.name == "PEDIDO" && p?.parte?.name == "ENDERECO") "Rua das Flores, 120" else {
                        val ls = fake.sent.lastOrNull { it.first == chatId }?.second.orEmpty().lines()
                        listOf("pronto", "fechar", "entregar", "sem troco").firstNotNullOfOrNull { q -> ls.firstNotNullOfOrNull { l -> Regex("^\\W*(\\d+)\\W+(.*)$").find(l.trim())?.takeIf { q in it.groupValues[2].lowercase() }?.groupValues?.get(1) } } ?: "1"
                    }
                }
                // "#texto": o cliente responde com o numero da opcao que tem esse texto na ultima mensagem. Varias: "#a|b", a primeira que houver.
                if (f.startsWith("#")) {
                    val ultima = fake.sent.lastOrNull { it.first == chatId }?.second.orEmpty().lines()
                    val achou = f.drop(1).split("|").firstNotNullOfOrNull { quer -> ultima.firstNotNullOfOrNull { l -> Regex("^\\W*(\\d+)\\W+(.*)$").find(l.trim())?.takeIf { quer.lowercase() in it.groupValues[2].lowercase() }?.groupValues?.get(1) } }
                    if (achou == null) { sai.append("\n(nao ha a opcao $f)\n"); continue }
                    f = achou
                }
                if (f == "@amanha") { agora += 86_400_000L; sai.append("\n----- no dia seguinte\n"); continue }
                if (f.startsWith("@acaba ")) { casa.mudar { k, t -> k.copy(itens = k.itens.map { if (it.nome == f.drop(7)) it.copy(ativo = false) else it }) to t }; sai.append("\n----- a casa tira do cardapio: ${f.drop(7)}\n"); continue }
                agora += 5_000L; val antes = fake.sent.size; val avisos = mutableListOf<OwnerNotice>()
                OperationalMessageProcessor(db = db, adapter = fake, enabled = { true }, now = { agora + 100 }, onOwnerNotice = { avisos += it })
                    .process(OperationalBatch(chatId, OperationalIdentitySource.SHORTCUT, "Bruna", listOf(event("c-${n}-$i", f, time = agora))))
                sai.append("\n[CLIENTE] $f\n")
                val rs = fake.sent.drop(antes).map { it.second }
                if (rs.isEmpty()) sai.append("[ROBO] (nao respondeu)\n")
                for (r in rs) { respostas++; letras += r.length; sai.append("[ROBO ${respostas}, ${r.length} letras, ${r.lines().size} linhas]\n${r.prependIndent("    ")}\n") }
                estado()?.let { e -> val p = e.pedido; sai.append("    {${e.step} ${p.parte} end=${p.endereco} obs=${p.observacao} itens=${p.montagem.carrinho.size}x${p.montagem.carrinho.sumOf { it.quantidade }} erros=${e.invalidCount} nome=${db.dao().messagingBinding(chatId)?.clientId?.let { db.dao().client(it)?.name }}}\n") }
                val casaSoube = avisos.filterNot { it is OwnerNotice.Contagem }.joinToString { it.javaClass.simpleName }; if (casaSoube.isNotEmpty()) sai.append("    -> casa avisada: $casaSoube\n")
            }
            sai.append("\n==== ${j.getString("nome")}: $respostas respostas, $letras letras\n")
        }
        File(System.getenv("CONV_SAIDA")).writeText(sai.toString())
    }
}
