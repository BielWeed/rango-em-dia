package com.barberflow.app.clientesconversas

import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.clientes.MAX_PHONE_LENGTH
import com.barberflow.app.clientes.clientPhoneErrorText
import com.barberflow.app.clientes.filterClients
import com.barberflow.app.clientes.formatPhone
import com.barberflow.app.clientes.isValidClientPhone
import com.barberflow.app.clientes.limitClientPhone
import com.barberflow.app.clientes.phoneMatchesDigitQuery
import com.barberflow.app.clientes.preparePhoneDigitQuery
import com.barberflow.app.clientes.preparePhoneSearchKey
import com.barberflow.app.contatos.contactDisplayName
import com.barberflow.app.contatos.marcaInvisivel
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import com.barberflow.app.screens.calcularDelayProximoTick
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientesSearchPerfAndSanitize05101Test {
    private val zone = ZoneId.of("America/Sao_Paulo")

    private fun ms(isoLocal: String): Long =
        LocalDateTime.parse(isoLocal).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `contactDisplayName strips C0 DEL C1 and invisible marks collapses NEL and unicode spaces and preserves ZWJ`() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals("Ana Silva", contactDisplayName("\u0000\u0007\u202EAna\u0085\u00A0\u2007\u202FSilva\u007F\u009B\u200E\uFEFF"))
        assertEquals("João $family", contactDisplayName("\u200BJoão\u0085$family\u2060\u2063"))
        assertEquals("", contactDisplayName("\u0001\u0008\u007F\u009F\u0085\u200B\u200E"))
        assertTrue(marcaInvisivel('\u200B'))
        assertTrue(marcaInvisivel('\u2063'))
        assertFalse(marcaInvisivel('\u200D'))
    }

    @Test
    fun `ClientPresentation sanitizes C0 DEL C1 and unicode spaces in validation formatting and limiting`() {
        assertEquals("+55 34 99123-4567", limitClientPhone("\u202E\u0007+55 34 99123-4567\u007F\u009B\u200D"))
        assertEquals(MAX_PHONE_LENGTH, limitClientPhone("9".repeat(MAX_PHONE_LENGTH + 20)).length)

        assertTrue(isValidClientPhone("\u00A0\u0007(34) 99123-4567\u200E\u007F\u202F"))
        assertTrue(isValidClientPhone("+55 34 99123-4567#12"))
        assertTrue(isValidClientPhone("0055 34 99123-4567"))
        assertFalse(isValidClientPhone("0055 99123-4567"))
        assertFalse(isValidClientPhone("0055 34 99123-45678"))
        assertFalse(isValidClientPhone("9".repeat(MAX_PHONE_LENGTH + 1)))

        assertEquals(
            "Com +55, há dígitos a mais: por exemplo +55 34 99999-9999.",
            clientPhoneErrorText("\u0007+55 34 99123-45678\u007F"),
        )
        assertEquals(
            "Com 0055, coloque o DDD: por exemplo 0055 34 99999-9999.",
            clientPhoneErrorText("0055 99123-4567"),
        )
        assertEquals(
            "Com 0055, há dígitos a mais: por exemplo 0055 34 99999-9999.",
            clientPhoneErrorText("0055 34 99123-45678"),
        )
        assertEquals("(34) 99123-4567", formatPhone("\u00A0\u200E\u0007+55 34 99123-4567\u009B\u202F"))
        assertEquals("0055 34 99123-4567", formatPhone("0055 34 99123-4567"))
        assertEquals("(34) 3212-4567#12", formatPhone("(34) 3212-4567#12"))
    }

    @Test
    fun `preparePhoneSearchKey and preparePhoneDigitQuery match phoneMatchesDigitQuery across full matrix`() {
        val phones = listOf(
            "(34) 99123-4567",
            "+55 34 99123-4567",
            "0055 34 99123-4567",
            "015 34 99123-4567",
            "034 9123-4567",
            "99123-4567",
            "(34) 3212-4567,12",
            "(34) 3212-4567#99",
            "+55 99123-4567",
            "+1 202 555 0143",
            "001 202 555 0143",
            "\u202E\u0007+55 (34) 99123-4567\u007F",
            "",
        )
        val queries = listOf(
            "99123",
            "34991234567",
            "+55",
            "+55 34 991",
            "0055",
            "0055 34 991",
            "0055 99123-4567",
            "015 34 9123",
            "034 991",
            "9123-4567",
            "3212-4567",
            "+1 202",
            "001 202",
            "202 555",
            "\u0007\u200E+55 34 991\u007F",
            "   ",
        )
        for (phone in phones) {
            val key = preparePhoneSearchKey(phone)
            for (q in queries) {
                val pq = preparePhoneDigitQuery(q)
                val expected = phoneMatchesDigitQuery(phone, q)
                val actual = pq != null && key != null && pq.matches(key)
                assertEquals("phone='$phone' query='$q'", expected, actual)
            }
        }
    }

    @Test
    fun `prepararIndiceClientes sanitizes client names preserves mostraFiltros rule and handles LGPD anonymized clients`() {
        val now = ms("2026-12-20T10:00:00")
        val c1 = ClientEntity("c1", "\u202E\u0007Maria\u0085Clara\u007F", "(34) 99123-4567")
        val c2 = ClientEntity("c2", "\u200D", "(34) 99811-2020")
        val c3 = ClientEntity("c3", "wa:deadbeef", "(34) 99777-1111")
        val apagado = ClientEntity("c4", "Apagado", "(34) 99666-0000", anonymizedAt = now - 10_000L)

        val modelo = prepararIndiceClientes(
            clients = listOf(c1, c2, c3, apagado),
            bindings = emptyList(),
            sessions = emptyList(),
            zone = zone,
        ).paraInstante(now).montar(FiltroClientes.TODOS)

        assertEquals(3, modelo.cadastrados)
        assertTrue(modelo.mostraFiltros)
        val nomesPorId = modelo.linhas.associate { it.clientId to it.nome }
        assertEquals("Maria Clara", nomesPorId["c1"])
        assertEquals("Cliente", nomesPorId["c2"])
        assertEquals("Cliente", nomesPorId["c3"])
        assertNull(nomesPorId["c4"])

        // Com alguém sem cadastro esperando o dono, mostraFiltros fica true (Com você é onde ela aparece); sem ninguém esperando, false.
        val soNaoClienteComVoce = MessagingBindingEntity(
            conversationId = "wa:s1",
            displayLabel = "João",
            clientId = null,
            paused = true,
            lastSeenAt = now - 5 * 60_000L,
            pausedAt = now - 5 * 60_000L,
        )
        val semCadastradosComVoce = prepararIndiceClientes(
            clients = emptyList(),
            bindings = listOf(soNaoClienteComVoce),
            sessions = emptyList(),
            zone = zone,
        ).paraInstante(now).montar(FiltroClientes.TODOS)
        assertEquals(1, semCadastradosComVoce.comVoce)
        assertTrue("com pessoa esperando o dono, mostraFiltros deve ser true", semCadastradosComVoce.mostraFiltros)

        val semCadastradosNormal = prepararIndiceClientes(
            clients = emptyList(),
            bindings = listOf(soNaoClienteComVoce.copy(paused = false, pausedAt = 0L)),
            sessions = emptyList(),
            zone = zone,
        ).paraInstante(now).montar(FiltroClientes.TODOS)
        assertEquals(0, semCadastradosNormal.comVoce)
        assertFalse("sem cadastrados, bloqueados nem comVoce, mostraFiltros continua false", semCadastradosNormal.mostraFiltros)
    }

    @Test
    fun `IndiceClientes transitions across midnight pause expiry 30min window and computes proximoFimDePausaMs`() {
        val tBase = ms("2026-12-20T23:40:00")
        val c1 = ClientEntity("c1", "Ana", "(34) 99123-4567", lastOrderAt = ms("2026-12-18T14:00:00"))
        val c2 = ClientEntity("c2", "Bruno", "(34) 99811-2020")
        val pausaInicio = tBase - 50 * 60_000L
        val fimPausa = pausaInicio + PAUSE_AUTO_RESUME_MS // 23:50
        val bAtivo = MessagingBindingEntity("w1", "Ana", "c1", paused = false, lastSeenAt = tBase - 5 * 60_000L)
        val bPausado = MessagingBindingEntity("w2", "Bruno", "c2", paused = true, lastSeenAt = tBase - 10 * 60_000L, pausedAt = pausaInicio)
        val bLoop = MessagingBindingEntity(
            conversationId = "w3",
            displayLabel = "Carlos",
            clientId = null,
            paused = false,
            lastSeenAt = tBase - 2 * 60_000L,
            attentionReason = AttentionReason.LOOP.name,
            attentionAt = tBase - 40 * 60_000L,
        )
        val sLoop = ConversationSessionEntity("w3", "", "HANDOFF", tBase - 40 * 60_000L, "")

        val indice = prepararIndiceClientes(
            clients = listOf(c1, c2),
            bindings = listOf(bAtivo, bPausado, bLoop),
            sessions = listOf(sLoop),
            zone = zone,
        )

        // Antes do fim da pausa (23:40): Bruno vence em 23:50 (antes do loop que vence em 00:00).
        assertEquals(fimPausa, indice.proximoFimDePausaMs(tBase))
        val mAntes = indice.paraInstante(tBase).montar(FiltroClientes.COM_VOCE)
        assertEquals(2, mAntes.comVoce)
        assertEquals(1, mAntes.atendendoAgora)

        // Depois do fim da pausa (23:55): Bruno voltou pro robô; próximo fim agora é o loop às 00:00.
        val tDepoisPausa = ms("2026-12-20T23:55:00")
        assertEquals(ms("2026-12-21T00:00:00"), indice.proximoFimDePausaMs(tDepoisPausa))
        val mMeio = indice.paraInstante(tDepoisPausa).montar(FiltroClientes.COM_VOCE)
        assertEquals(1, mMeio.comVoce)
        assertEquals(2, mMeio.atendendoAgora)

        // Depois da meia-noite (00:07): janela de 30 min expira para Ana/Bruno; sem cadastro em Todos mostra "há 29 min" e depois de 1 h vira "ontem".
        val tMadrugada = ms("2026-12-21T00:07:00")
        assertNull(indice.proximoFimDePausaMs(tMadrugada))
        val mDepois = indice.paraInstante(tMadrugada).montar(FiltroClientes.TODOS)
        assertEquals(0, mDepois.comVoce)
        assertEquals(1, mDepois.atendendoAgora)
        assertNull(mDepois.queEscreveram.single().data)
        assertEquals("Escreveu há 29 min", mDepois.queEscreveram.single().segundaLinha)
        val mUmaHoraDepois = indice.paraInstante(ms("2026-12-21T01:07:00")).montar(FiltroClientes.TODOS)
        assertEquals("Escreveu ontem", mUmaHoraDepois.queEscreveram.single().segundaLinha)

        // calcularDelayProximoTick respeita mínimo 1s, padrão 30s e ausência de overflow.
        assertEquals(30_000L, calcularDelayProximoTick(1_000L, null))
        assertEquals(30_000L, calcularDelayProximoTick(1_000L, 1_000L))
        assertEquals(1_000L, calcularDelayProximoTick(1_000L, 1_200L))
        assertEquals(12_000L, calcularDelayProximoTick(1_000L, 13_000L))
        assertEquals(30_000L, calcularDelayProximoTick(1_000L, 60_000L))
        assertEquals(30_000L, calcularDelayProximoTick(-10_000L, Long.MAX_VALUE))
    }

    @Test(timeout = 30_000)
    fun `IndiceClientes scales to 2000 clients and matches montarClientes`() {
        val now = Instant.parse("2026-12-20T15:00:00Z").toEpochMilli()
        val clients = (1..2_000).map { i ->
            ClientEntity(
                id = "c-$i",
                name = "Cliente $i",
                phone = "(34) 9${(1000 + i).toString().padStart(4, '0')}-${(1000 + i % 8999).toString().padStart(4, '0')}",
            )
        }
        val indice = prepararIndiceClientes(clients, emptyList(), emptyList(), zone)
        val base = indice.paraInstante(now)
        val viaIndice = base.montar(FiltroClientes.TODOS, busca = "91234")
        val viaAtalho = montarClientes(clients, emptyList(), emptyList(), now, zone, FiltroClientes.TODOS, busca = "91234")
        assertEquals(viaAtalho, viaIndice)
        assertEquals(1, viaIndice.linhas.size)
        assertEquals("c-234", viaIndice.linhas.single().clientId)
        assertEquals(listOf("c-234"), filterClients(clients, "91234").map { it.id })
    }
}
