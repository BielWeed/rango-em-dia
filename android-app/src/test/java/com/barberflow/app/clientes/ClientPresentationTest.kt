package com.barberflow.app.clientes

import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.data.ClientEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ClientPresentationTest {
    @Test
    fun `normalizeSearchText strips accents casing and outer whitespace`() {
        assertEquals("joao pedro", normalizeSearchText("  João Pedro  "))
        assertEquals("andre souza", normalizeSearchText("ANDRÉ SOUZA"))
        assertEquals("tiago goncalves", normalizeSearchText("Tiago Gonçalves"))
        assertEquals("erico muller", normalizeSearchText("Érico Müller"))
    }

    @Test
    fun `filterClients matches names ignoring accents and case and matches phones by digits`() {
        val clients = listOf(
            ClientEntity("1", "André Souza", "+5534998112020"),
            ClientEntity("2", "João Pedro", "(34) 99123-4567"),
            ClientEntity("3", "Tiago Gonçalves", "34997023344"),
            ClientEntity("4", "Bruno Lima", ""),
        )

        assertEquals(clients, filterClients(clients, ""))
        assertEquals(clients, filterClients(clients, "   "))

        assertEquals(listOf("2"), filterClients(clients, "joao").map { it.id })
        assertEquals(listOf("2"), filterClients(clients, "JOÃO").map { it.id })
        assertEquals(listOf("1"), filterClients(clients, "andre").map { it.id })
        assertEquals(listOf("3"), filterClients(clients, "goncalves").map { it.id })

        assertEquals(listOf("2"), filterClients(clients, "99123").map { it.id })
        assertEquals(listOf("2"), filterClients(clients, "34991234567").map { it.id })
        assertEquals(listOf("1"), filterClients(clients, "(34) 99811-2020").map { it.id })
        assertEquals(listOf("3"), filterClients(clients, "99702-3344").map { it.id })

        assertTrue(filterClients(clients, "zzz").isEmpty())
        assertTrue(filterClients(clients, "9999999").isEmpty())
    }

    @Test
    fun `formatPhone handles Brazilian formats country code empty and non-BR numbers`() {
        assertEquals("(34) 99123-4567", formatPhone("34991234567"))
        assertEquals("(34) 99123-4567", formatPhone("+5534991234567"))
        assertEquals("(34) 99123-4567", formatPhone("5534991234567"))
        assertEquals("(34) 99123-4567", formatPhone("(34) 99123-4567"))
        assertEquals("(34) 3212-4567", formatPhone("3432124567"))
        assertEquals("(34) 3212-4567", formatPhone("+553432124567"))
        assertEquals("99123-4567", formatPhone("991234567"))
        assertEquals("3212-4567", formatPhone("32124567"))
        assertEquals("", formatPhone(""))
        assertEquals("", formatPhone("   "))
        assertEquals("+1 202 555 0143", formatPhone("+1 202 555 0143"))
        assertEquals("1234", formatPhone(" 1234 "))
        assertEquals("ramal 12345678", formatPhone("ramal 12345678"))
    }

    @Test
    fun `isValidClientPhone allows empty and 8 to 15 digits without letters and rejects invalid inputs`() {
        assertTrue(isValidClientPhone(""))
        assertTrue(isValidClientPhone("   "))
        assertTrue(isValidClientPhone("32124567"))
        assertTrue(isValidClientPhone("3212-4567"))
        assertTrue(isValidClientPhone("(34) 99123-4567"))
        assertTrue(isValidClientPhone("+55 34 99123-4567"))
        assertTrue(isValidClientPhone("123456789012345"))

        assertFalse(isValidClientPhone("1"))
        assertFalse(isValidClientPhone("1234567"))
        assertFalse(isValidClientPhone("1234567890123456"))
        assertFalse(isValidClientPhone("---"))
        assertFalse(isValidClientPhone("() - +"))
        assertFalse(isValidClientPhone("abc"))
        assertFalse(isValidClientPhone("3499123456a"))
        assertFalse(isValidClientPhone("ramal 12345678"))
    }

    @Test
    fun `nameInitials builds one or two uppercase initials`() {
        assertEquals("AS", nameInitials("André Souza"))
        assertEquals("JP", nameInitials("João Pedro"))
        assertEquals("PS", nameInitials("Pedro da Silva"))
        assertEquals("M", nameInitials("Maria"))
        assertEquals("R", nameInitials("Rafael", maxChars = 1))
        assertEquals("B", nameInitials("Bruno Lima", maxChars = 1))
        assertEquals("?", nameInitials("   "))
    }

    @Test
    fun `nameInitials skips emojis and punctuation by code point and falls back to question mark`() {
        assertEquals("J", nameInitials("💈 João"))
        assertEquals("JS", nameInitials("João 💈 Silva"))
        assertEquals("?", nameInitials("💈"))
        assertEquals("J", nameInitials("💈João"))
        assertEquals("JS", nameInitials("💈João 🔥Silva"))
        assertEquals("AM", nameInitials("✂️ Ana Maria"))
        assertEquals("?", nameInitials("💈🔥"))
        assertEquals("?", nameInitials("---"))
        assertEquals("J", nameInitials("💈 João", maxChars = 1))
        assertEquals("51", nameInitials("+55 11"))
        assertEquals("𐐏S", nameInitials("𐐷 Silva"))
    }

    @Test
    fun `findDuplicateClientByPhone ignores mask and DDI 55 skips empty phones and respects edit state`() {
        val maria = ClientEntity("c1", "Maria", "(34) 99123-4567")
        val joao = ClientEntity("c2", "João", "+5534998112020")
        val fixo = ClientEntity("c3", "Barbearia Fixo", "(34) 3212-4567")
        val ddd55 = ClientEntity("c4", "Sulista", "(55) 99123-4567")
        val semTel = ClientEntity("c5", "Sem Telefone", "")
        val clients = listOf(maria, joao, fixo, ddd55, semTel)

        // Salvo sem DDI bate com consulta/entrada com DDI 55 (13 dígitos) e com máscara
        assertEquals(maria, findDuplicateClientByPhone("+55 34 99123-4567", clients))
        assertEquals(maria, findDuplicateClientByPhone("+5534991234567", clients))
        assertEquals(maria, findDuplicateClientByPhone("5534991234567", clients))
        assertEquals(maria, findDuplicateClientByPhone("34991234567", clients))

        // Salvo com DDI 55 bate com entrada sem DDI
        assertEquals(joao, findDuplicateClientByPhone("(34) 99811-2020", clients))
        assertEquals(joao, findDuplicateClientByPhone("34998112020", clients))

        // Fixo (10 dígitos / 12 com DDI 55)
        assertEquals(fixo, findDuplicateClientByPhone("+55 34 3212-4567", clients))
        assertEquals(fixo, findDuplicateClientByPhone("553432124567", clients))

        // DDD 55 (11 dígitos) só tira o DDI quando tiver 12/13 dígitos
        assertEquals(ddd55, findDuplicateClientByPhone("+55 (55) 99123-4567", clients))
        assertNull(findDuplicateClientByPhone("(55) 99999-0000", clients))

        // Telefone vazio não compara com ninguém
        assertNull(findDuplicateClientByPhone("", clients))
        assertNull(findDuplicateClientByPhone("   ", clients))

        // Edição: nunca compara consigo mesmo; se não mudou o telefone, não avisa nem se pai e filho dividirem número
        val filho = ClientEntity("c6", "Filho da Maria", "34991234567")
        val withShared = clients + filho
        assertNull(findDuplicateClientByPhone("(34) 99123-4567", clients, excludeClientId = maria.id))
        assertNull(
            findDuplicateClientByPhone(
                phone = "(34) 99123-4567",
                clients = withShared,
                excludeClientId = filho.id,
                originalPhone = filho.phone,
            ),
        )
        assertEquals(
            joao,
            findDuplicateClientByPhone(
                phone = "(34) 99811-2020",
                clients = withShared,
                excludeClientId = filho.id,
                originalPhone = filho.phone,
            ),
        )

        assertEquals("Já existe um cliente com esse telefone: Maria.", formatDuplicatePhoneWarning(" Maria "))
    }

    @Test
    fun `filterClients matches phones with or without Brazilian DDI 55 in both directions`() {
        val semDdi = ClientEntity("c1", "João Pedro", "(34) 99123-4567")
        val comDdi = ClientEntity("c2", "André Souza", "+5534998112020")
        val fixoSemDdi = ClientEntity("c3", "Carlos Fixo", "(34) 3212-4567")
        val ddd55 = ClientEntity("c4", "Lucas RS", "(55) 99123-4567")
        val clients = listOf(semDdi, comDdi, fixoSemDdi, ddd55)

        // Salvo sem DDI achado por busca com +55
        assertEquals(listOf("c1"), filterClients(clients, "+55 34 99123-4567").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "+5534991234567").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "5534991234567").map { it.id })
        assertEquals(listOf("c3"), filterClients(clients, "+55 34 3212-4567").map { it.id })
        assertEquals(listOf("c4"), filterClients(clients, "+55 55 99123-4567").map { it.id })

        // Inverso: salvo com +55 achado por busca sem DDI
        assertEquals(listOf("c2"), filterClients(clients, "(34) 99811-2020").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "34998112020").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "+55 34 99811-2020").map { it.id })
    }

    @Test
    fun `findDuplicateClientByPhone matches trunk zero, missing ninth digit, and no-DDD phones while rejecting different numbers`() {
        val maria = ClientEntity("c1", "Maria", "(34) 99123-4567")
        val brunoSem9 = ClientEntity("c2", "Bruno", "(34) 8812-3456")
        val carlosTronco = ClientEntity("c3", "Carlos", "034 97654-3210")
        val fixo = ClientEntity("c4", "Barbearia Fixo", "(34) 3212-4567")
        val semDdd = ClientEntity("c5", "Pedro Local", "96111-2222")
        val fixoSemDdd = ClientEntity("c6", "Fixo Local", "3344-5566")
        val ddd55 = ClientEntity("c7", "Lucas RS", "(55) 99123-4567")
        val estrangeiro = ClientEntity("c8", "John", "+1 202 555 0143")
        val gratis = ClientEntity("c9", "SAC", "0800 123 4567")
        val clients = listOf(maria, brunoSem9, carlosTronco, fixo, semDdd, fixoSemDdd, ddd55, estrangeiro, gratis)

        // Zero de tronco antes do DDD (com ou sem DDI 55, celular ou fixo)
        assertEquals(maria, findDuplicateClientByPhone("034 99123-4567", clients))
        assertEquals(maria, findDuplicateClientByPhone("(034) 99123-4567", clients))
        assertEquals(maria, findDuplicateClientByPhone("+55 034 99123-4567", clients))
        assertEquals(fixo, findDuplicateClientByPhone("034 3212-4567", clients))
        assertEquals(fixo, findDuplicateClientByPhone("+55 034 3212-4567", clients))
        assertEquals(carlosTronco, findDuplicateClientByPhone("(34) 97654-3210", clients))
        assertEquals(ddd55, findDuplicateClientByPhone("055 99123-4567", clients))

        // Celular sem o 9º dígito (iniciando em 6..9) em ambas as direções
        assertEquals(maria, findDuplicateClientByPhone("34 9123-4567", clients))
        assertEquals(maria, findDuplicateClientByPhone("034 9123-4567", clients))
        assertEquals(maria, findDuplicateClientByPhone("+55 34 9123-4567", clients))
        assertEquals(maria, findDuplicateClientByPhone("+55 034 9123-4567", clients))
        assertEquals(brunoSem9, findDuplicateClientByPhone("(34) 98812-3456", clients))
        assertEquals(brunoSem9, findDuplicateClientByPhone("+55 34 98812-3456", clients))
        assertEquals(carlosTronco, findDuplicateClientByPhone("34 7654-3210", clients))
        assertEquals(semDdd, findDuplicateClientByPhone("(34) 6111-2222", clients))

        // Número sem DDD (8–9 dígitos) compara com o final do outro em ambas as direções
        assertEquals(maria, findDuplicateClientByPhone("99123-4567", clients))
        assertEquals(maria, findDuplicateClientByPhone("9123-4567", clients))
        assertEquals(brunoSem9, findDuplicateClientByPhone("98812-3456", clients))
        assertEquals(brunoSem9, findDuplicateClientByPhone("8812-3456", clients))
        assertEquals(fixo, findDuplicateClientByPhone("3212-4567", clients))
        assertEquals(semDdd, findDuplicateClientByPhone("(34) 96111-2222", clients))
        assertEquals(semDdd, findDuplicateClientByPhone("+55 34 6111-2222", clients))
        assertEquals(fixoSemDdd, findDuplicateClientByPhone("(34) 3344-5566", clients))

        // Edição reformatando o próprio telefone equivalente não gera falso aviso mesmo com número compartilhado
        val filho = ClientEntity("c10", "Filho", "034 9123-4567")
        assertNull(
            findDuplicateClientByPhone(
                phone = "(34) 99123-4567",
                clients = clients + filho,
                excludeClientId = filho.id,
                originalPhone = filho.phone,
            ),
        )

        // Estrangeiro igual continua detectado
        assertEquals(estrangeiro, findDuplicateClientByPhone("+1 (202) 555-0143", clients))

        // Números realmente diferentes NÃO batem
        assertNull(findDuplicateClientByPhone("(11) 99123-4567", clients))
        assertNull(findDuplicateClientByPhone("(34) 99123-4568", clients))
        assertNull(findDuplicateClientByPhone("(34) 98123-4567", clients))
        assertNull(findDuplicateClientByPhone("(34) 93212-4567", clients))
        assertNull(findDuplicateClientByPhone("(34) 93344-5566", clients))
        assertNull(findDuplicateClientByPhone("(34) 5812-3456", clients))
        assertNull(findDuplicateClientByPhone("+1 202 555 0144", clients))
        assertNull(findDuplicateClientByPhone("(12) 02555-0143", clients))
        assertNull(findDuplicateClientByPhone("2555-0143", clients))
        assertNull(findDuplicateClientByPhone("0800 123 4568", clients))
        assertNull(findDuplicateClientByPhone("001234567", clients))

        // normalizedPhoneDigits mantém o comportamento existente sem alterar persistência ou outros usos
        assertEquals("034991234567", normalizedPhoneDigits("034 99123-4567"))
        assertEquals("3491234567", normalizedPhoneDigits("34 9123-4567"))
        assertEquals("34991234567", normalizedPhoneDigits("+55 34 99123-4567"))
    }

    @Test
    fun `filterClients and phoneMatchesDigitQuery handle partial +55, trunk zero, ninth digit and no-DDD without false matches`() {
        val maria = ClientEntity("c1", "Maria", "(34) 99123-4567")
        val brunoSem9 = ClientEntity("c2", "Bruno", "(34) 8812-3456")
        val carlosTronco = ClientEntity("c3", "Carlos", "034 97654-3210")
        val fixo = ClientEntity("c4", "Barbearia Fixo", "(34) 3212-4567")
        val ddd55 = ClientEntity("c5", "Lucas RS", "(55) 99123-4567")
        val outroDddCom34NoMeio = ClientEntity("c6", "Rafael SP", "(11) 95534-9910")
        val semDdd = ClientEntity("c7", "Pedro Local", "96111-2222")
        val estrangeiro = ClientEntity("c8", "John", "+1 202 555 0143")
        val clients = listOf(maria, brunoSem9, carlosTronco, fixo, ddd55, outroDddCom34NoMeio, semDdd, estrangeiro)

        // Busca parcial começando com "+55"
        assertEquals(listOf("c1"), filterClients(clients, "+55 34 991").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "+55 34 9123").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "+55 034 991").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "+55 34 988").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "+55 34 8812").map { it.id })
        assertEquals(listOf("c5"), filterClients(clients, "+55 55 991").map { it.id })
        assertEquals(listOf("c1", "c2", "c3", "c4"), filterClients(clients, "+55 34").map { it.id })

        // Zero de tronco
        assertEquals(listOf("c1"), filterClients(clients, "034 99123-4567").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "034 991").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "034 9123-4567").map { it.id })
        assertEquals(listOf("c4"), filterClients(clients, "034 3212-4567").map { it.id })
        assertEquals(listOf("c1", "c2", "c3", "c4"), filterClients(clients, "034").map { it.id })
        assertEquals(listOf("c3"), filterClients(clients, "(34) 97654-3210").map { it.id })

        // Celular com e sem o 9º dígito
        assertEquals(listOf("c1"), filterClients(clients, "34 9123-4567").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "34 9123").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "34 8812-3456").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "34 98812-3456").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "98812").map { it.id })
        assertEquals(listOf("c3"), filterClients(clients, "34 7654-3210").map { it.id })

        // Número sem DDD em ambas as direções
        assertEquals(listOf("c7"), filterClients(clients, "(34) 96111-2222").map { it.id })
        assertEquals(listOf("c7"), filterClients(clients, "+55 34 6111-2222").map { it.id })
        assertEquals(listOf("c7"), filterClients(clients, "6111-2222").map { it.id })
        assertEquals(listOf("c1", "c5"), filterClients(clients, "9123-4567").map { it.id })

        // Busca por DDD 55 sem "+" não é confundida com DDI
        assertEquals(listOf("c5"), filterClients(clients, "55 991").map { it.id })

        // Números realmente diferentes NÃO batem
        assertTrue(filterClients(clients, "+55 11 99123").isEmpty())
        assertTrue(filterClients(clients, "(34) 93212-4567").isEmpty())
        assertTrue(filterClients(clients, "(34) 99123-4568").isEmpty())
        assertFalse(phoneMatchesDigitQuery("(34) 3212-4567", "(34) 93212-4567"))
        assertFalse(phoneMatchesDigitQuery("(34) 93212-4567", "(34) 3212-4567"))
        assertFalse(phoneMatchesDigitQuery("(34) 99123-4567", "(11) 99123-4567"))
        assertFalse(phoneMatchesDigitQuery("+1 202 555 0143", "+55 12 02"))
        assertFalse(phoneMatchesDigitQuery("(34) 99123-4567", "+1 34 991"))
        assertTrue(phoneMatchesDigitQuery("+1 202 555 0143", "+1 202"))
    }

    @Test
    fun `sortClientsForDisplay orders Brazilian Portuguese names ignoring case and grouping accents`() {
        val sqliteBinaryOrder = listOf(
            ClientEntity("1", "Carlos", ""),
            ClientEntity("2", "Zélia", ""),
            ClientEntity("3", "ana", ""),
            ClientEntity("4", "Átila", ""),
            ClientEntity("5", "Érico", ""),
        )

        val sorted = sortClientsForDisplay(sqliteBinaryOrder)
        assertEquals(
            listOf("ana", "Átila", "Carlos", "Érico", "Zélia"),
            sorted.map { it.name },
        )

        // Lista vazia e unitária continuam estáveis; espaços e desempates são determinísticos
        assertTrue(sortClientsForDisplay(emptyList()).isEmpty())
        assertEquals(listOf("Zélia"), sortClientsForDisplay(listOf(ClientEntity("1", "Zélia", ""))).map { it.name })
        val tieBreak = sortClientsForDisplay(
            listOf(
                ClientEntity("b", "Átila", ""),
                ClientEntity("a", "Atila", ""),
                ClientEntity("c", "  ana", ""),
            ),
        )
        assertEquals(listOf("c", "a", "b"), tieBreak.map { it.id })
    }

    @Test
    fun `visibleClients excludes anonymized clients and duplicate phone lookup ignores them`() {
        val active = ClientEntity("c1", "Ana Paula", "34991234567")
        val anonymized = ClientEntity("c2", "Cliente removido", "34998887777", anonymizedAt = 1_700_000_000_000L)

        assertEquals(listOf("c1"), visibleClients(listOf(active, anonymized)).map { it.id })
        assertNull(findDuplicateClientByPhone("34998887777", listOf(active, anonymized)))
        assertEquals(active, findDuplicateClientByPhone("34991234567", listOf(active, anonymized)))
    }

    @Test
    fun `formatLastOrderLabel formats dd_MM in store timezone or falls back to Ainda sem pedido`() {
        val sp = ZoneId.of("America/Sao_Paulo")
        val utc = ZoneId.of("UTC")
        // 4h30 da madrugada em São Paulo ainda é o dia 17 da casa; em UTC já são 7h30 do dia 18.
        val instantMs = Instant.parse("2026-12-18T07:30:00Z").toEpochMilli()

        assertEquals("Ainda sem pedido", formatLastOrderLabel(null, sp))
        assertEquals("Ainda sem pedido", formatLastOrderLabel(0L, sp))
        assertEquals("Ainda sem pedido", formatLastOrderLabel(-10L, sp))
        assertEquals("Último pedido: 17/12", formatLastOrderLabel(instantMs, sp))
        assertEquals("Último pedido: 18/12", formatLastOrderLabel(instantMs, utc))
    }

    @Test
    fun `formatClientSavedAddress combines address reference and neighborhood and returns null when blank`() {
        assertNull(formatClientSavedAddress(null))
        assertNull(formatClientSavedAddress("   ", "portão azul", "Centro"))
        assertEquals("Rua A, 10", formatClientSavedAddress("  Rua A, 10  "))
        assertEquals(
            "Rua A, 10 — portão azul",
            formatClientSavedAddress("Rua A, 10", "portão azul", null),
        )
        assertEquals(
            "Rua A, 10 · Centro",
            formatClientSavedAddress("Rua A, 10", "  ", "Centro"),
        )
        assertEquals(
            "Rua A, 10 — portão azul · Centro",
            formatClientSavedAddress("Rua A, 10", "portão azul", "Centro"),
        )
    }

    @Test
    fun `neighborhoodLabelsById names registered neighborhoods even paused and the city sentinel as Outro bairro`() {
        val labels = neighborhoodLabelsById(
            listOf(
                NeighborhoodEntity("nb-centro", "Centro", 500L),
                NeighborhoodEntity("nb-jardim", "Jardim", 1_000L, active = false),
            ),
        )
        assertEquals("Centro", labels["nb-centro"])
        assertEquals("Jardim", labels["nb-jardim"])
        assertEquals("Outro bairro", labels[CITY_NEIGHBORHOOD_ID])
        assertNull(labels["nb-sumiu"])
        // Sem nenhum bairro cadastrado (só a taxa da cidade) o rótulo do "Outro bairro" continua existindo.
        assertEquals("Outro bairro", neighborhoodLabelsById(emptyList())[CITY_NEIGHBORHOOD_ID])
        // Um bairro cadastrado nunca é sobrescrito pelo rótulo sintético.
        assertEquals(
            "Centro",
            neighborhoodLabelsById(listOf(NeighborhoodEntity("nb-centro", "Centro", 500L)))["nb-centro"],
        )
    }

    @Test
    fun `explicit +55 requires area code and is never read as DDD 55 while preserving non-plus and foreign phones`() {
        val maria = ClientEntity("c1", "Maria", "(34) 99123-4567")
        val ddd55 = ClientEntity("c2", "Sulista", "(55) 99123-4567")
        val fixoDdd55 = ClientEntity("c3", "Fixo RS", "(55) 3212-4567")
        val legadoSemDdd = ClientEntity("c4", "Legado", "+55 99123-4567")

        // +55 sem DDD não vira DDD 55 em formatação, validação nem chave de comparação
        assertNotEquals("(55) 99123-4567", formatPhone("+55 99123-4567"))
        assertEquals("+55 99123-4567", formatPhone("+55 99123-4567"))
        assertNotEquals("(55) 3212-4567", formatPhone("+55 3212-4567"))
        assertEquals("+55 3212-4567", formatPhone("+55 3212-4567"))
        assertEquals("+55991234567", formatPhone("+55991234567"))

        assertFalse(isValidClientPhone("+55 99123-4567"))
        assertFalse(isValidClientPhone("+55991234567"))
        assertFalse(isValidClientPhone("+55 3212-4567"))
        assertFalse(isValidClientPhone("+55 123456"))
        assertFalse(isValidClientPhone("+55 034 123-4567"))
        assertFalse(isValidClientPhone("+55 00 99123-4567"))
        assertFalse(isValidClientPhone("+55 34 99123-45678"))
        assertFalse(isValidClientPhone("+55 004 99123-4567"))
        assertFalse(isValidClientPhone("+55 034 99123-45678"))

        // +55 com DDD (12–13 dígitos ou 13–14 com 0 de tronco) continua válido, formatado e comparável
        assertTrue(isValidClientPhone("+55 34 99123-4567"))
        assertTrue(isValidClientPhone("+55 34 3212-4567"))
        assertTrue(isValidClientPhone("+55 034 99123-4567"))
        assertTrue(isValidClientPhone("+55 034 3212-4567"))
        assertTrue(isValidClientPhone("+55 (55) 99123-4567"))
        assertEquals("(34) 99123-4567", formatPhone("+55 34 99123-4567"))
        assertEquals("(34) 99123-4567", formatPhone("+55 034 99123-4567"))
        assertEquals("(34) 3212-4567", formatPhone("+55 034 3212-4567"))
        assertEquals("(55) 99123-4567", formatPhone("+55 (55) 99123-4567"))

        assertNotEquals("55991234567", phoneComparisonKey("+55 99123-4567"))
        assertEquals("", phoneComparisonKey("+55 99123-4567"))
        assertEquals("", phoneComparisonKey("+55 3212-4567"))
        assertEquals(maria, findDuplicateClientByPhone("+55 34 99123-4567", listOf(maria)))
        assertEquals(maria, findDuplicateClientByPhone("+55 034 99123-4567", listOf(maria, ddd55)))
        assertNull(findDuplicateClientByPhone("+55 99123-4567", listOf(ddd55)))
        assertNull(findDuplicateClientByPhone("+55 99123-4567", listOf(maria, ddd55)))
        assertNull(findDuplicateClientByPhone("+55 3212-4567", listOf(fixoDdd55)))
        assertNull(findDuplicateClientByPhone("(55) 99123-4567", listOf(legadoSemDdd)))
        assertEquals(ddd55, findDuplicateClientByPhone("+55 55 99123-4567", listOf(maria, ddd55)))

        // Busca por dígitos não lê "+55" de registro legado como DDD 55, mas ainda encontra pelos dígitos locais
        assertTrue(phoneMatchesDigitQuery("+55 99123-4567", "991234567"))
        assertTrue(phoneMatchesDigitQuery("+55 99123-4567", "+55 991"))
        assertFalse(phoneMatchesDigitQuery("+55 99123-4567", "55 991"))
        assertFalse(phoneMatchesDigitQuery("+55 99123-4567", "+55 55 991"))

        // Regressão: telefones sem "+" e estrangeiros permanecem inalterados
        assertTrue(isValidClientPhone("(34) 99123-4567"))
        assertTrue(isValidClientPhone("34991234567"))
        assertTrue(isValidClientPhone("5534991234567"))
        assertTrue(isValidClientPhone("(55) 99123-4567"))
        assertTrue(isValidClientPhone("55991234567"))
        assertTrue(isValidClientPhone("+1 202 555 0143"))
        assertEquals("(34) 99123-4567", formatPhone("(34) 99123-4567"))
        assertEquals("(34) 99123-4567", formatPhone("34991234567"))
        assertEquals("(34) 99123-4567", formatPhone("5534991234567"))
        assertEquals("(55) 99123-4567", formatPhone("(55) 99123-4567"))
        assertEquals("(55) 99123-4567", formatPhone("55991234567"))
        assertEquals("+1 202 555 0143", formatPhone("+1 202 555 0143"))
        assertEquals(maria, findDuplicateClientByPhone("5534991234567", listOf(maria, ddd55)))
        assertEquals(ddd55, findDuplicateClientByPhone("55991234567", listOf(maria, ddd55)))
    }

    @Test
    fun `phone error text tells the owner to add the area code after +55`() {
        assertEquals("Com +55, coloque o DDD: por exemplo +55 34 99999-9999.", clientPhoneErrorText("+55 99123-4567"))
        assertEquals("Informe de 8 a 15 dígitos, sem letras, ou deixe em branco.", clientPhoneErrorText("12a"))
        assertEquals("Informe de 8 a 15 dígitos, sem letras, ou deixe em branco.", clientPhoneErrorText("123"))
    }

    @Test
    fun `filterClients preserves explicit plus prefix for partial +55 and foreign phone queries`() {
        val maria = ClientEntity("cli-maria", "Maria", "(34) 99123-4567")
        val rafaelClient = ClientEntity("cli-rafael", "Rafael", "(11) 91202-5500")
        val john = ClientEntity("cli-john", "John", "+1 202 555 0143")

        assertEquals(listOf(maria), filterClients(listOf(maria, rafaelClient, john), "+55 34 991"))
        assertEquals(listOf(maria), filterClients(listOf(maria, rafaelClient, john), "+55 034 991"))
        assertTrue(filterClients(listOf(maria, rafaelClient), "+1 202").isEmpty())
        assertEquals(listOf(john), filterClients(listOf(maria, rafaelClient, john), "+1 202"))
    }

    @Test
    fun `phoneComparisonKey normalizes carrier code and 0055 for complete Brazilian numbers only`() {
        // Celular com 9 dígitos: normal, operadora (0 + 2 dígitos) e 0055 viram a mesma chave
        assertEquals("34991234567", phoneComparisonKey("(34) 99123-4567"))
        assertEquals("34991234567", phoneComparisonKey("015 34 99123-4567"))
        assertEquals("34991234567", phoneComparisonKey("0055 34 99123-4567"))
        assertEquals("34991234567", phoneComparisonKey("0055 034 99123-4567"))

        // Celular de 8 dígitos (sem o 9º) com operadora e 0055
        assertEquals("34991234567", phoneComparisonKey("015 34 9123-4567"))
        assertEquals("34991234567", phoneComparisonKey("0055 34 9123-4567"))
        assertEquals("34988123456", phoneComparisonKey("021 34 8812-3456"))
        assertEquals("34988123456", phoneComparisonKey("0055 34 8812-3456"))

        // Fixo (8 dígitos) com operadora e 0055
        assertEquals("3432124567", phoneComparisonKey("(34) 3212-4567"))
        assertEquals("3432124567", phoneComparisonKey("015 34 3212-4567"))
        assertEquals("3432124567", phoneComparisonKey("0055 34 3212-4567"))
        assertEquals("3432124567", phoneComparisonKey("0055 034 3212-4567"))

        // DDD 55 com operadora e 0055
        assertEquals("55991234567", phoneComparisonKey("041 55 99123-4567"))
        assertEquals("55991234567", phoneComparisonKey("0055 55 99123-4567"))

        // Duplicidade em ambas as direções (salvo com operadora/0055 ou sem)
        val salvoComOperadora = ClientEntity("c1", "Maria", "015 34 99123-4567")
        val salvoCom0055Fixo = ClientEntity("c2", "Depósito Fixo", "0055 34 3212-4567")
        val salvoNormalSem9 = ClientEntity("c3", "Bruno", "(34) 8812-3456")
        val clients = listOf(salvoComOperadora, salvoCom0055Fixo, salvoNormalSem9)

        assertEquals(salvoComOperadora, findDuplicateClientByPhone("(34) 99123-4567", clients))
        assertEquals(salvoComOperadora, findDuplicateClientByPhone("0055 34 99123-4567", clients))
        assertEquals(salvoComOperadora, findDuplicateClientByPhone("021 34 9123-4567", clients))
        assertEquals(salvoCom0055Fixo, findDuplicateClientByPhone("(34) 3212-4567", clients))
        assertEquals(salvoCom0055Fixo, findDuplicateClientByPhone("031 34 3212-4567", clients))
        assertEquals(salvoNormalSem9, findDuplicateClientByPhone("015 34 98812-3456", clients))
        assertEquals(salvoNormalSem9, findDuplicateClientByPhone("0055 34 8812-3456", clients))

        // Casos que precisam continuar recusando (0800, curtos, DDD inválido, longos, estrangeiros, +55 015)
        assertEquals("08001234567", phoneComparisonKey("0800 123 4567"))
        assertEquals("0800123456789", phoneComparisonKey("0800 123 456789"))
        assertEquals("01500991234567", phoneComparisonKey("015 00 99123-4567"))
        assertEquals("01530991234567", phoneComparisonKey("015 30 99123-4567"))
        assertEquals("0055991234567", phoneComparisonKey("0055 99123-4567"))
        assertEquals("005500991234567", phoneComparisonKey("0055 00 99123-4567"))
        assertEquals("0055341234", phoneComparisonKey("0055 34 1234"))
        assertEquals("015349912345678", phoneComparisonKey("015 34 99123-45678"))
        assertEquals("0055349912345678", phoneComparisonKey("0055 34 99123-45678"))
        assertEquals("0012125550143", phoneComparisonKey("001 212 555 0143"))
        assertEquals("00351912345678", phoneComparisonKey("00351 912 345 678"))
        assertEquals("12025550143", phoneComparisonKey("+1 202 555 0143"))
        assertEquals("", phoneComparisonKey("+55 015 34 99123-4567"))

        assertFalse(phonesMatchForComparison("(34) 99123-4567", "015 11 99123-4567"))
        assertFalse(phonesMatchForComparison("(34) 99123-4567", "0055 11 99123-4567"))
        assertFalse(phonesMatchForComparison("(34) 99123-4567", "015 99123-4567"))
        assertFalse(phonesMatchForComparison("(34) 99123-4567", "0055 99123-4567"))
        assertFalse(phonesMatchForComparison("(55) 99123-4567", "0055 99123-4567"))
        assertFalse(phonesMatchForComparison("(34) 99123-4567", "+0055 34 99123-4567"))
        assertFalse(phonesMatchForComparison("(51) 91234-5678", "00351 912 345 678"))
        assertFalse(phonesMatchForComparison("(21) 2555-0143", "001 212 555 0143"))
        assertFalse(phonesMatchForComparison("(34) 3212-4567", "015 34 93212-4567"))

        // normalizedPhoneDigits não altera o que existe fora da chave de comparação
        assertEquals("01534991234567", normalizedPhoneDigits("015 34 99123-4567"))
        assertEquals("005534991234567", normalizedPhoneDigits("0055 34 99123-4567"))
    }

    @Test
    fun `phoneMatchesDigitQuery handles carrier code and 0055 in both directions without false matches`() {
        val comOperadora = ClientEntity("c1", "Maria", "015 34 99123-4567")
        val com0055Sem9 = ClientEntity("c2", "Carlos", "0055 34 8812-3456")
        val fixoNormal = ClientEntity("c3", "Depósito Fixo", "(34) 3212-4567")
        val ddd15 = ClientEntity("c4", "Sorocaba", "(15) 3222-1234")
        val clients = listOf(comOperadora, com0055Sem9, fixoNormal, ddd15)

        // Salvo com operadora ou 0055 achado por busca normal, +55, sem 9º ou prefixo original
        assertEquals(listOf("c1"), filterClients(clients, "(34) 99123-4567").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "+55 34 991").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "34 9123-4567").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "0055 34 99123-4567").map { it.id })
        assertEquals(listOf("c1"), filterClients(clients, "015 34").map { it.id })

        assertEquals(listOf("c2"), filterClients(clients, "(34) 98812-3456").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "+55 34 988").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "015 34 8812-3456").map { it.id })
        assertEquals(listOf("c2"), filterClients(clients, "+55").map { it.id })

        // Salvo normal achado por busca completa com operadora ou 0055
        assertEquals(listOf("c3"), filterClients(clients, "015 34 3212-4567").map { it.id })
        assertEquals(listOf("c3"), filterClients(clients, "0055 34 3212-4567").map { it.id })
        assertTrue(phoneMatchesDigitQuery("(34) 99123-4567", "015 34 9123-4567"))
        assertTrue(phoneMatchesDigitQuery("(34) 99123-4567", "0055 34 9123-4567"))

        // Busca parcial com zero de tronco + DDD 15 continua encontrando o cliente de DDD 15
        assertEquals(listOf("c4"), filterClients(clients, "015 3222").map { it.id })

        // Casos que precisam continuar recusando na busca
        assertFalse(phoneMatchesDigitQuery("(34) 99123-4567", "015 11 99123-4567"))
        assertFalse(phoneMatchesDigitQuery("(34) 99123-4567", "0055 11 99123-4567"))
        assertFalse(phoneMatchesDigitQuery("(34) 99123-4567", "0055 99123-4567"))
        assertFalse(phoneMatchesDigitQuery("(55) 99123-4567", "0055 99123-4567"))
        assertFalse(phoneMatchesDigitQuery("(51) 91234-5678", "00351 912 345 678"))
    }

    @Test
    fun `phone comparison ignores pause and extension after comma or semicolon without changing display or storage`() {
        assertEquals("1132456789", phoneComparisonKey("011 3245-6789,12"))
        assertEquals("1132456789", phoneComparisonKey("011 3245-6789;12"))
        assertEquals("3432456789", phoneComparisonKey("(34) 3245-6789,12,34"))
        assertEquals("3432456789", phoneComparisonKey("(34) 3245-6789;12,34"))
        assertEquals("3432456789", phoneComparisonKey("+55 34 3245-6789,12"))
        assertEquals("3432456789", phoneComparisonKey("+55 34 3245-6789"))
        assertEquals("12025550143", phoneComparisonKey("+1 202 555 0143,12"))
        assertEquals("", phoneComparisonKey(",12"))
        assertEquals("", phoneComparisonKey(";12"))

        assertTrue(phonesMatchForComparison("011 3245-6789,12", "(11) 3245-6789"))
        assertTrue(phonesMatchForComparison("011 3245-6789;12", "(11) 3245-6789"))
        assertTrue(phonesMatchForComparison("011 3245-6789,12", "011 3245-6789,99"))
        assertFalse(phonesMatchForComparison("011 3245-6789,12", "(34) 3245-6789"))
        assertTrue(phonesMatchForComparison("+1 202 555 0143,12", "+1 (202) 555-0143"))
        assertFalse(phonesMatchForComparison(",12", "12"))

        val fixoSp = ClientEntity("c1", "Fixo SP", "(11) 3245-6789")
        assertEquals(fixoSp, findDuplicateClientByPhone("011 3245-6789,12", listOf(fixoSp)))
        assertEquals(fixoSp, findDuplicateClientByPhone("011 3245-6789;12", listOf(fixoSp)))

        assertTrue(phoneMatchesDigitQuery("011 3245-6789,12", "(11) 3245-6789"))
        assertTrue(phoneMatchesDigitQuery("(11) 3245-6789", "011 3245-6789,12"))
        assertFalse(phoneMatchesDigitQuery("011 3245-6789,12", "678912"))

        // O que é gravado, validado e mostrado continua igual.
        assertEquals("011 3245-6789,12", formatPhone("011 3245-6789,12"))
        assertEquals("(34) 3245-6789", formatPhone("+55 34 3245-6789"))
        assertEquals("0113245678912", normalizedPhoneDigits("011 3245-6789,12"))
        assertTrue(isValidClientPhone("011 3245-6789,12"))
    }

    @Test
    fun `normalizeSearchText collapses NEL and unicode spaces and strips C0 DEL C1 and bidi while preserving ZWJ`() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals("joao pedro", normalizeSearchText("João\u0085Pedro"))
        assertEquals("joao pedro", normalizeSearchText("\u0085João\u00A0\u2007\u202FPedro\u0085"))
        assertEquals("ana silva", normalizeSearchText("\u0001\u0007\u202EAna\u0008\u0085\u009BSilva\u007F\u200E\uFEFF"))
        assertEquals("ana $family", normalizeSearchText("\u202EAna\u200E $family\u2066"))

        val clean = "Rango em Dia"
        assertSame(clean, stripControlAndInvisibleMarks(clean))
        assertSame(clean, stripControlAndInvisibleMarks(clean, preserveZwj = false))
        assertEquals("A\u200DB", stripControlAndInvisibleMarks("A\u0007\u202E\u200D\u009BB", preserveZwj = true))
        assertEquals("AB", stripControlAndInvisibleMarks("A\u0007\u202E\u200D\u009BB", preserveZwj = false))

        val joao = ClientEntity("1", "\u202EJoão\u0085Pedro\u0007", "(34) 99123-4567")
        val maria = ClientEntity("2", "Maria\u00A0Clara", "(34) 99811-2020")
        assertEquals(listOf("1"), filterClients(listOf(joao, maria), "joao\u0085pedro").map { it.id })
        assertEquals(listOf("1"), filterClients(listOf(joao, maria), "\u200Ejoao\u0007 pedro").map { it.id })
        assertEquals(listOf(joao, maria), filterClients(listOf(joao, maria), "\u0085\u200E\u0007"))
    }
}
