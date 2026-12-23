package com.barberflow.app.contatos

import com.barberflow.app.clientes.phonesMatchForComparison
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Elenco inventado do desenho (mudancas.md): nada aqui é gente de verdade. */
class ContatosReconhecimentoTest {
    private fun numero(texto: String, tipo: Int = 2) = NumeroContato(texto, null, tipo, null)

    private fun contato(chave: String, nome: String, vararg numeros: String) =
        ContatoCelular(chave.hashCode().toLong(), chave, nome, numeros.map { numero(it) })

    private fun cliente(id: String, nome: String, telefone: String, source: String? = null, confirmado: Boolean = true) =
        ClientEntity(id, nome, telefone, source, confirmado)

    private fun conversa(
        id: String,
        rotulo: String,
        clientId: String? = null,
        visto: Long = 1_000,
        bloqueada: Boolean = false,
        detectedPhone: String? = null,
    ) =
        MessagingBindingEntity(
            conversationId = id,
            displayLabel = rotulo,
            clientId = clientId,
            paused = false,
            lastSeenAt = visto,
            blocked = bloqueada,
            detectedPhone = detectedPhone,
        )

    private val clientes = listOf(
        cliente("c-andre", "André Souza", "(34) 99811-2020"),
        cliente("c-gustavo", "Gustavo Reis", "", source = "whatsapp"),
        cliente("c-bruno", "Bruno Lima", "(34) 99444-5566"),
    )
    private val conversas = listOf(
        conversa("wa:andre", "André Souza", "c-andre"),
        conversa("wa:gustavo", "Gustavo Reis", "c-gustavo"),
        conversa("wa:bruno", "Bruno Lima", "c-bruno"),
        conversa("wa:thiago", "Thiago"),
        // Marcador de "bloquear antes de escrever": nunca é conversa de verdade (lastSeenAt 0).
        conversa("wa:marcador", "Carlos Mendes", visto = 0, bloqueada = true),
    )

    private fun reconhecer(
        vararg contatos: ContatoCelular,
        clientes: List<ClientEntity> = this.clientes,
        conversas: List<MessagingBindingEntity> = this.conversas,
        truncado: Boolean = false,
    ) = reconhecerContatos(contatos.toList(), clientes, conversas, truncado)

    @Test
    fun `andre is ja e cliente by phone`() {
        val resultado = reconhecer(
            contato("k-andre", "André Souza", "+55 34 99811-2020"),
            // Mesmo telefone escrito de outros jeitos: sem o 9, sem DDD, com zero de tronco.
            contato("k-a2", "André (trabalho)", "(34) 9811-2020"),
            contato("k-a3", "Dedé", "99811-2020"),
            contato("k-a4", "Dedé de novo", "034 99811-2020"),
            // Outro número do contato é que bate: o primeiro é de outra pessoa.
            contato("k-a5", "Dedé", "(34) 3232-1100", "34998112020"),
            contato("k-outro", "Carlos Mendes", "(34) 99321-4455"),
        )

        for (i in 0..4) assertEquals("contato $i", Reconhecimento.JaECliente("c-andre"), resultado[i].reconhecimento)
        assertEquals(Reconhecimento.Livre, resultado[5].reconhecimento)
    }

    @Test
    fun `phone match wins over name and the lowest client id wins a tie`() {
        val doisComMesmoTelefone = listOf(
            cliente("c-2", "Segundo", "(34) 99811-2020"),
            cliente("c-1", "Primeiro", "(34) 99811-2020"),
            cliente("c-sem", "Sem telefone", ""),
        )

        val resultado = reconhecer(
            contato("k-1", "Gustavo Reis", "(34) 99811-2020"),
            clientes = doisComMesmoTelefone + clientes.filter { it.id == "c-gustavo" }.map { it.copy(id = "c-3") },
        )

        // O nome é o de uma conversa de cliente sem telefone, mas o telefone já é de um cliente: o telefone manda.
        assertEquals(Reconhecimento.JaECliente("c-1"), resultado.single().reconhecimento)
    }

    @Test
    fun `cliente without phone never matches by phone`() {
        val resultado = reconhecer(contato("k-1", "Fulano de Tal", "(34) 99811-2020"), clientes = listOf(cliente("c-1", "Sem", ""), cliente("c-2", "Lixo", "abc")))

        assertEquals(Reconhecimento.Livre, resultado.single().reconhecimento)
    }

    @Test
    fun `gustavo is ja e cliente pelo whatsapp`() {
        val igual = reconhecer(contato("k-gustavo", "Gustavo Reis", "(34) 99555-0001")).single()
        // Maiúscula, espaço sem quebra e marcas invisíveis não mudam o nome.
        val outraGrafia = reconhecer(contato("k-g2", "\u202Agustavo\u00A0 REIS\u202C", "(34) 99555-0002")).single()

        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-gustavo"), igual.reconhecimento)
        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-gustavo"), outraGrafia.reconhecimento)
        assertEquals("wa:gustavo", igual.conversaId)
    }

    @Test
    fun `name keeps accents when matching a conversation`() {
        val resultado = reconhecer(contato("k-1", "Gustavo Réis", "(34) 99555-0001"))

        assertEquals(Reconhecimento.Livre, resultado.single().reconhecimento)
    }

    @Test
    fun `a conversation whose client already has a phone is only ja conversou`() {
        val resultado = reconhecer(contato("k-bruno", "Bruno Lima", "(34) 99000-7777"))

        assertEquals(Reconhecimento.JaConversou("wa:bruno"), resultado.single().reconhecimento)
        assertEquals("wa:bruno", resultado.single().conversaId)
    }

    @Test
    fun `a conversation with no client is ja conversou`() {
        val resultado = reconhecer(contato("k-thiago", "Thiago", "(34) 99102-7744"))

        assertEquals(Reconhecimento.JaConversou("wa:thiago"), resultado.single().reconhecimento)
    }

    @Test
    fun `a doubt never links a phone to a client`() {
        val contatoGustavo = contato("k-gustavo", "Gustavo Reis", "(34) 99555-0001")

        // Dois contatos com o nome: qualquer um dos dois pode ser quem escreveu.
        val repetido = reconhecer(contatoGustavo, contato("k-g2", "Gustavo Reis", "(34) 99555-0002"))
        assertTrue(repetido.all { it.reconhecimento == Reconhecimento.JaConversou("wa:gustavo") })
        assertTrue(repetido.all { it.nomeRepetido })

        // Duas conversas com o mesmo nome levando a clientes diferentes.
        val doisClientes = reconhecer(
            contatoGustavo,
            clientes = clientes + cliente("c-gustavo-2", "Outro Gustavo", ""),
            conversas = conversas + conversa("wa:gustavo-2", "Gustavo Reis", "c-gustavo-2"),
        )
        assertEquals(Reconhecimento.JaConversou("wa:gustavo"), doisClientes.single().reconhecimento)

        // Uma conversa com o cliente e outra sem cliente.
        val umaSemCliente = reconhecer(contatoGustavo, conversas = conversas + conversa("wa:gustavo-3", "Gustavo Reis"))
        assertEquals(Reconhecimento.JaConversou("wa:gustavo"), umaSemCliente.single().reconhecimento)

        // A conversa aponta para um cliente que não existe mais.
        val orfa = reconhecer(contatoGustavo, clientes = clientes.filter { it.id != "c-gustavo" })
        assertEquals(Reconhecimento.JaConversou("wa:gustavo"), orfa.single().reconhecimento)
    }

    @Test
    fun `a provisional client of the robot is only someone who wrote`() {
        val provisorio = clientes.map { if (it.id == "c-gustavo") it.copy(nameConfirmed = false) else it }
        val resultado = reconhecer(contato("k-gustavo", "Gustavo Reis", "(34) 99555-0001"), clientes = provisorio).single()
        assertEquals(Reconhecimento.JaConversou("wa:gustavo"), resultado.reconhecimento)
        assertEquals("escolher Cliente confirma o cadastro dele", "c-gustavo", resultado.provisorioId)
    }

    @Test
    fun `a provisional client is only his own when nothing is in doubt`() {
        val eu = contato("k-gustavo", "Gustavo Reis", "(34) 99555-0001")
        fun com(telefone: String) = clientes.map { if (it.id == "c-gustavo") it.copy(nameConfirmed = false, phone = telefone) else it }

        val mesmoTelefone = reconhecer(eu, clientes = com("34 99555-0001")).single()
        assertEquals("o telefone dele no provisório não o faz cliente", Reconhecimento.JaConversou("wa:gustavo"), mesmoTelefone.reconhecimento)
        assertEquals("c-gustavo", mesmoTelefone.provisorioId)

        val outroTelefone = reconhecer(eu, clientes = com("(34) 98888-7777")).single()
        assertNull("outro telefone: pode ser outra pessoa", outroTelefone.provisorioId)

        val donoDoTelefone = com("") + ClientEntity("a-real", "Outro Nome", "(34) 99555-0001")
        val jaTem = reconhecer(eu, clientes = donoDoTelefone).single()
        assertEquals(Reconhecimento.JaECliente("a-real"), jaTem.reconhecimento)
        assertNull(jaTem.provisorioId)

        val apagado = com("").map { if (it.id == "c-gustavo") it.copy(anonymizedAt = 1L) else it }
        assertNull("cliente apagado (LGPD) não é cadastro de ninguém", reconhecer(eu, clientes = apagado).single().provisorioId)

        val homonimos = reconhecer(eu, contato("k-outro", "Gustavo Reis", "(34) 97777-0002"), clientes = com(""))
        assertTrue(homonimos.all { it.provisorioId == null })
    }

    @Test
    fun `two conversations of the same client with the same name still link to that client`() {
        val resultado = reconhecer(
            contato("k-gustavo", "Gustavo Reis", "(34) 99555-0001"),
            conversas = conversas + conversa("wa:gustavo-b", "Gustavo Reis", "c-gustavo", bloqueada = true),
        )

        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-gustavo"), resultado.single().reconhecimento)
        // A conversa escolhida é sempre a de menor id.
        assertEquals("wa:gustavo", resultado.single().conversaId)
    }

    @Test
    fun `marker of a contact never counts as a conversation`() {
        val resultado = reconhecer(contato("k-carlos", "Carlos Mendes", "(34) 99321-4455"))

        assertEquals(Reconhecimento.Livre, resultado.single().reconhecimento)
        assertEquals(null, resultado.single().conversaId)
    }

    @Test
    fun `a blocked real conversation still counts as a conversation`() {
        val resultado = reconhecer(
            contato("k-rodrigo", "Rodrigo Alves", "(34) 99888-1000"),
            conversas = conversas + conversa("wa:rodrigo", "Rodrigo Alves", bloqueada = true, visto = 500),
        )

        assertEquals(Reconhecimento.JaConversou("wa:rodrigo"), resultado.single().reconhecimento)
    }

    @Test
    fun `labels that cannot identify anyone never match`() {
        val conversasRuins = listOf(
            conversa("wa:til", "~Thiago"),
            conversa("wa:conv", "Conversa"),
            conversa("wa:num", "+55 34 99877-1203"),
            conversa("wa:vazio", "   "),
        )

        val resultado = reconhecer(
            contato("k-1", "Thiago", "(34) 99000-0001"),
            contato("k-2", "Conversa", "(34) 99000-0002"),
            // Contato sem nome: o celular mostra o número como nome.
            contato("k-3", "+55 34 99877-1203", "+55 34 99877-1203"),
            contato("k-4", "~Thiago", "(34) 99000-0004"),
            conversas = conversasRuins,
        )

        assertTrue(resultado.all { it.reconhecimento == Reconhecimento.Livre && it.conversaId == null })
    }

    @Test
    fun `rafael twice disables bloquear but not cliente`() {
        val resultado = reconhecer(
            contato("k-rafael-1", "Rafael", "(34) 99771-0045"),
            contato("k-rafael-2", "rafael ", "(34) 99602-3318"),
            contato("k-paulo", "Paulo Freitas", "(34) 99876-1122"),
        )

        val rafaels = resultado.take(2)
        assertTrue(rafaels.all { it.nomeRepetido })
        assertTrue(rafaels.none { it.bloquearLiberado })
        // Cliente continua liberado: eles não são reconhecidos como ninguém, então podem virar clientes.
        assertTrue(rafaels.all { it.reconhecimento == Reconhecimento.Livre })
        assertFalse(resultado[2].nomeRepetido)
        assertTrue(resultado[2].bloquearLiberado)
    }

    @Test
    fun `paulo with two numbers is marked`() {
        val resultado = reconhecer(
            contato("k-paulo", "Paulo Freitas", "(34) 99876-1122", "(34) 3214-5566"),
            // O mesmo telefone escrito duas vezes não é "2 números".
            contato("k-andre-2", "Renato Dias", "(34) 99100-2000", "+55 34 99100-2000"),
            contato("k-um", "Marcos Silva", "(34) 99200-3000"),
        )

        assertTrue(resultado[0].doisNumeros)
        assertFalse(resultado[1].doisNumeros)
        assertFalse(resultado[2].doisNumeros)
    }

    @Test
    fun `ja conversaram counts contacts whose name matches a conversation`() {
        val lista = reconhecer(
            contato("k-andre", "André Souza", "(34) 99811-2020"),
            contato("k-carlos", "Carlos Mendes", "(34) 99321-4455"),
            contato("k-gustavo", "Gustavo Reis", "(34) 99555-0001"),
            contato("k-thiago", "Thiago", "(34) 99102-7744"),
            contato("k-paulo", "Paulo Freitas", "(34) 99876-1122", "(34) 3214-5566"),
            contato("k-rafael-1", "Rafael", "(34) 99771-0045"),
            contato("k-rafael-2", "Rafael", "(34) 99602-3318"),
        )

        val contagens = contagensContatos(lista, busca = "", escolhidos = setOf("k-carlos", "k-paulo", "k-sumiu"))

        // André (cliente) também conversou; Carlos só tem marcador, Paulo e os Rafael nunca escreveram.
        assertEquals(ContatosContagens(todos = 7, jaConversaram = 3, escolhidos = 2), contagens)
    }

    @Test
    fun `counts follow the search except escolhidos`() {
        val lista = reconhecer(
            contato("k-andre", "André Souza", "(34) 99811-2020"),
            contato("k-rafael-1", "Rafael", "(34) 99771-0045"),
            contato("k-rafael-2", "Rafael", "(34) 99602-3318"),
            contato("k-thiago", "Thiago", "(34) 99102-7744"),
        )
        val escolhidos = setOf("k-andre", "k-thiago")

        assertEquals(ContatosContagens(2, 0, 2), contagensContatos(lista, "rafael", escolhidos))
        assertEquals(ContatosContagens(1, 1, 2), contagensContatos(lista, "ANDRE", escolhidos))
        assertEquals(ContatosContagens(0, 0, 2), contagensContatos(lista, "Zezinho", escolhidos))
        // Pelo número: com máscara, sem máscara, com +55 e sem o 9.
        assertEquals(listOf("k-andre"), buscarContatos(lista, "99811").map { it.chave })
        assertEquals(listOf("k-andre"), buscarContatos(lista, "+55 34 99811-2020").map { it.chave })
        assertEquals(listOf("k-andre"), buscarContatos(lista, "3498112020").map { it.chave })
        assertEquals(4, buscarContatos(lista, "   ").size)
    }

    @Test
    fun `empty inputs give empty or free results`() {
        assertTrue(reconhecerContatos(emptyList(), clientes, conversas, truncado = false).isEmpty())
        val semNada = reconhecerContatos(listOf(contato("k-1", "Fulano", "(34) 99000-0001")), emptyList(), emptyList(), truncado = false)
        assertEquals(Reconhecimento.Livre, semNada.single().reconhecimento)
        assertEquals(ContatosContagens(0, 0, 0), contagensContatos(emptyList(), "", emptySet()))
    }

    @Test
    fun `result keeps the order and the size of the contacts`() {
        val entrada = listOf(
            contato("k-z", "Zeca Teste", "(34) 99000-0001"),
            contato("k-a", "André Souza", "(34) 99811-2020"),
            contato("k-m", "Marcos Silva", "(34) 99000-0003"),
        )

        assertEquals(entrada, reconhecerContatos(entrada, clientes, conversas, truncado = false).map { it.contato })
    }

    @Test
    fun `phone lookup by index gives the same answer as comparing with every client`() {
        val random = Random(20261220)
        val base = (0 until 40).map { "34" + (if (it % 4 == 0) "3" else "9") + "%08d".format(random.nextInt(90_000_000) + 10_000_000) }
        val formatos: List<(String) -> String> = listOf(
            { it },
            { "(${it.take(2)}) ${it.drop(2).take(5)}-${it.drop(7)}" },
            { "+55 ${it.take(2)} ${it.drop(2)}" },
            { "0${it}" },
            { it.drop(2) },
            { it.take(2) + it.drop(3) },
            { it.drop(3) },
            { "+1 202 " + it.takeLast(7) },
            { it.takeLast(5) },
            { "+55 12" },
            { "(11) abc" },
        )
        fun qualquer() = formatos[random.nextInt(formatos.size)](base[random.nextInt(base.size)])
        val todosClientes = (0 until 60).map { cliente("c-%02d".format(it), "Cliente $it", if (it % 9 == 0) "" else qualquer()) }
        val todosContatos = (0 until 300).map { i ->
            contato("k-$i", "Contato $i", *Array(1 + random.nextInt(3)) { qualquer() })
        }

        val resultado = reconhecerContatos(todosContatos, todosClientes, emptyList(), truncado = false)

        var achados = 0
        for ((i, contato) in todosContatos.withIndex()) {
            val esperado = todosClientes.sortedBy { it.id }
                .firstOrNull { cliente -> contato.numeros.any { phonesMatchForComparison(cliente.phone, it.numero) } }
            val obtido = (resultado[i].reconhecimento as? Reconhecimento.JaECliente)?.clientId
            assertEquals("contato $i ${contato.numeros.map { it.numero }}", esperado?.id, obtido)
            if (esperado != null) achados++
        }
        // O teste só vale se houve casamentos de verdade, em vários formatos.
        assertTrue("achados=$achados", achados > 20)
    }

    @Test
    fun `operator code number is recognized through the normalized number`() {
        val resultado = reconhecer(
            ContatoCelular(1, "k-a", "Dedé", listOf(NumeroContato("015 34 99811-2020", "+5534998112020", 2, null))),
            // O NUMBER já veio trocado pelo normalizado porque o original era recusado.
            ContatoCelular(2, "k-b", "Dedé 2", listOf(NumeroContato("+5534998112020", "+5534998112020", 2, null))),
        )

        assertEquals(Reconhecimento.JaECliente("c-andre"), resultado[0].reconhecimento)
        assertEquals(Reconhecimento.JaECliente("c-andre"), resultado[1].reconhecimento)
    }

    @Test
    fun `normalized number never creates a match with the wrong area code`() {
        val resultado = reconhecer(
            // Operadora + DDD 31: o André é DDD 34.
            ContatoCelular(1, "k-a", "Dedé", listOf(NumeroContato("015 31 99811-2020", "+5531998112020", 2, null))),
            // Normalizado sem o "+" não vale, mesmo apontando para o telefone do André.
            ContatoCelular(2, "k-b", "Dedé 2", listOf(NumeroContato("(31) 99811-2020", "5534998112020", 2, null))),
            // Normalizado de outro país.
            ContatoCelular(3, "k-c", "Dedé 3", listOf(NumeroContato("015 99811-2020", "+14155550143", 2, null))),
        )

        assertTrue(resultado.all { it.reconhecimento == Reconhecimento.Livre })
    }

    @Test
    fun `same phone written two ways in one contact is not two numbers`() {
        val resultado = reconhecer(
            ContatoCelular(1, "k-a", "André (a)", listOf(NumeroContato("99811-2020", null, 2, null), NumeroContato("(34) 99811-2020", null, 2, null))),
            ContatoCelular(2, "k-b", "André (b)", listOf(NumeroContato("(34) 99811-2020", null, 2, null), NumeroContato("015 34 99811-2020", "+5534998112020", 2, null))),
            ContatoCelular(3, "k-c", "Paulo", listOf(NumeroContato("(34) 99811-2020", null, 2, null), NumeroContato("(31) 99811-2020", null, 2, null))),
        )

        assertFalse(resultado[0].doisNumeros)
        assertFalse(resultado[1].doisNumeros)
        assertTrue(resultado[2].doisNumeros)
    }

    @Test
    fun `contact with a block marker brings the marker id without changing the category`() {
        val marcadorDoCarlos = conversa(preBlockId("k-carlos"), "Carlos Mendes", visto = 0, bloqueada = true)
        val marcadorDoAndre = conversa(preBlockId("cliente:c-andre"), "André Souza", clientId = "c-andre", visto = 0, bloqueada = true)
        // Conversa de verdade com o mesmo id não é marcador (lastSeenAt maior que zero).
        val conversaComIdDeMarcador = conversa(preBlockId("k-thiago"), "Thiago", visto = 10, bloqueada = true)

        val resultado = reconhecer(
            contato("k-carlos", "Carlos Mendes", "(34) 99321-4455"),
            contato("k-andre", "André Souza", "(34) 99811-2020"),
            contato("k-thiago", "Thiago", "(34) 99102-7744"),
            contato("k-livre", "Fulano de Tal", "(34) 99000-0001"),
            conversas = conversas + marcadorDoCarlos + marcadorDoAndre + conversaComIdDeMarcador,
        )

        assertEquals(preBlockId("k-carlos"), resultado[0].marcadorId)
        assertEquals(Reconhecimento.Livre, resultado[0].reconhecimento)
        // Quem já é cliente e foi bloqueado pelo cliente: o marcador tem a semente do cliente.
        assertEquals(preBlockId("cliente:c-andre"), resultado[1].marcadorId)
        assertEquals(Reconhecimento.JaECliente("c-andre"), resultado[1].reconhecimento)
        assertEquals(null, resultado[2].marcadorId)
        assertEquals(null, resultado[3].marcadorId)
    }

    @Test
    fun `a client erased by lgpd is not a client anymore for the recognition`() {
        val apagado = cliente("c-apagado", "Cliente removido", "").copy(anonymizedAt = 1L)
        val resultado = reconhecer(
            contato("k-carlos", "Carlos Mendes", "(34) 99321-4455"),
            clientes = listOf(apagado),
            conversas = listOf(conversa("wa:carlos", "Carlos Mendes", "c-apagado", bloqueada = true)),
        )

        assertEquals(Reconhecimento.JaConversou("wa:carlos"), resultado.single().reconhecimento)
    }

    @Test
    fun `same person twice with same name and same single phone is not repeated`() {
        val provisorio = clientes.map { if (it.id == "c-gustavo") it.copy(nameConfirmed = false) else it }
        val resultado = reconhecer(
            contato("k-g1", "Gustavo Reis", "(34) 99555-0001"),
            contato("k-g2", "gustavo  REIS", "+55 34 99555-0001"),
            clientes = provisorio,
        )

        assertTrue(resultado.none { it.nomeRepetido })
        assertTrue(resultado.all { it.bloquearLiberado })
        assertTrue(resultado.all { it.provisorioId == "c-gustavo" })
    }

    @Test
    fun `same name with different phones, two numbers, or area code conflict stays repeated`() {
        val provisorio = clientes.map { if (it.id == "c-gustavo") it.copy(nameConfirmed = false) else it }

        val umComDois = reconhecer(
            contato("k-g1", "Gustavo Reis", "(34) 99555-0001"),
            contato("k-g2", "Gustavo Reis", "(34) 99555-0001", "(34) 3232-5000"),
            clientes = provisorio,
        )
        assertTrue(umComDois.all { it.nomeRepetido && !it.bloquearLiberado && it.provisorioId == null })

        // Contato sem DDD contra dois DDDs diferentes: comparação par a par pega o conflito entre DDD 34 e DDD 11.
        val conflitoDdd = reconhecer(
            contato("k-g0", "Gustavo Reis", "99555-0001"),
            contato("k-g1", "Gustavo Reis", "(34) 99555-0001"),
            contato("k-g2", "Gustavo Reis", "(11) 99555-0001"),
            clientes = provisorio,
        )
        assertTrue(conflitoDdd.all { it.nomeRepetido && !it.bloquearLiberado && it.provisorioId == null })

        // Um contato sem DDD contra outro com DDD também é dúvida: continua homônimo e não confirma o provisório.
        val provDdd11 = clientes.map { if (it.id == "c-gustavo") it.copy(nameConfirmed = false, phone = "(11) 99555-0001") else it }
        val semDddContraDdd = reconhecer(
            contato("k-g0", "Gustavo Reis", "99555-0001"),
            contato("k-g1", "Gustavo Reis", "(34) 99555-0001"),
            clientes = provDdd11,
        )
        assertTrue(semDddContraDdd.all { it.nomeRepetido && !it.bloquearLiberado && it.provisorioId == null })
    }

    @Test
    fun `same name with normalized area code and another area code or missing area code stays homonym`() {
        val joaoNorm34 = ContatoCelular(1, "k-j1", "João", listOf(NumeroContato("99000-1111", "+5534990001111", 2, null)))
        val joaoDdd11 = contato("k-j2", "João", "(11) 99000-1111")
        val joaoDdd34 = contato("k-j3", "João", "(34) 99000-1111")
        val joaoSemDdd = contato("k-j4", "João", "99000-1111")
        val joaoSemDddSemNove = contato("k-j5", "João", "9000-1111")

        // Forma sem DDD nunca casa quando os dois lados têm DDD (inclusive pelo número normalizado).
        assertFalse(saoMesmaPessoa(listOf(joaoNorm34, joaoDdd11)))
        val dddsDiferentes = reconhecer(joaoNorm34, joaoDdd11)
        assertTrue(dddsDiferentes.all { it.nomeRepetido && !it.bloquearLiberado })

        // Mesmo DDD (um via normalizado, outro explícito): continua sendo a mesma pessoa.
        assertTrue(saoMesmaPessoa(listOf(joaoNorm34, joaoDdd34)))
        val mesmoDdd = reconhecer(joaoNorm34, joaoDdd34)
        assertTrue(mesmoDdd.none { it.nomeRepetido } && mesmoDdd.all { it.bloquearLiberado })

        // Um sem DDD contra outro com DDD: dúvida, continua homônimo.
        assertFalse(saoMesmaPessoa(listOf(joaoSemDdd, joaoDdd34)))
        assertFalse(saoMesmaPessoa(listOf(joaoSemDdd, joaoNorm34)))
        val umSemDdd = reconhecer(joaoSemDdd, joaoDdd34)
        assertTrue(umSemDdd.all { it.nomeRepetido && !it.bloquearLiberado })

        // Nenhum dos dois tem DDD: continua contando como uma pessoa.
        assertTrue(saoMesmaPessoa(listOf(joaoSemDdd, joaoSemDddSemNove)))
    }

    @Test
    fun `block marker on one duplicate of the same person is also seen on the other`() {
        val marcador = conversa(preBlockId("k-g1"), "João", visto = 0, bloqueada = true)
        val resultado = reconhecer(
            contato("k-g1", "João", "(34) 99000-1111"),
            contato("k-g2", "João", "+55 34 99000-1111"),
            conversas = conversas + marcador,
        )

        assertTrue(resultado.none { it.nomeRepetido })
        assertTrue(resultado.all { it.marcadorId == preBlockId("k-g1") })
    }

    @Test
    fun `contact typed without area code normalized to 34 never matches or confirms a 11 client with the same subscriber`() {
        val contatoMg = ContatoCelular(1L, "k-maria", "Maria", listOf(NumeroContato("99877-1203", "+5534998771203", 2, null)))
        val clienteSp = cliente("c-sp", "Maria SP", "(11) 99877-1203")
        val clienteMg = cliente("c-mg", "Maria MG", "(34) 99877-1203")
        val clienteSemDdd = cliente("c-sem", "Maria Sem DDD", "99877-1203")

        // Contra cliente confirmado (11): não é cliente.
        val contraSp = reconhecer(contatoMg, clientes = listOf(clienteSp), conversas = emptyList()).single()
        assertEquals(Reconhecimento.Livre, contraSp.reconhecimento)

        // Contra cliente provisório (11) com mesmo nome na conversa: não é cliente e não confirma provisório.
        val provSp = cliente("c-prov-sp", "Maria", "(11) 99877-1203", source = "whatsapp", confirmado = false)
        val convMaria = conversa("wa:maria", "Maria", "c-prov-sp")
        val contraProvSp = reconhecer(contatoMg, clientes = listOf(provSp), conversas = listOf(convMaria)).single()
        assertEquals(Reconhecimento.JaConversou("wa:maria"), contraProvSp.reconhecimento)
        assertNull("DDD 34 (normalizado) não pode confirmar provisório de DDD 11", contraProvSp.provisorioId)

        // Mesmo DDD (34): continua reconhecendo cliente e confirmando provisório.
        val contraMg = reconhecer(contatoMg, clientes = listOf(clienteMg), conversas = emptyList()).single()
        assertEquals(Reconhecimento.JaECliente("c-mg"), contraMg.reconhecimento)
        val provMg = cliente("c-prov-mg", "Maria", "(34) 99877-1203", source = "whatsapp", confirmado = false)
        val convMariaMg = conversa("wa:maria", "Maria", "c-prov-mg")
        val contraProvMg = reconhecer(contatoMg, clientes = listOf(provMg), conversas = listOf(convMariaMg)).single()
        assertEquals(Reconhecimento.JaConversou("wa:maria"), contraProvMg.reconhecimento)
        assertEquals("c-prov-mg", contraProvMg.provisorioId)

        // Só um lado com DDD: segue a regra de mesmoTelefone e continua casando.
        val contraSemDdd = reconhecer(contatoMg, clientes = listOf(clienteSemDdd), conversas = emptyList()).single()
        assertEquals(Reconhecimento.JaECliente("c-sem"), contraSemDdd.reconhecimento)
        val contatoSemDdd = contato("k-sem", "Maria", "99877-1203")
        val semDddContraSp = reconhecer(contatoSemDdd, clientes = listOf(clienteSp), conversas = emptyList()).single()
        assertEquals(Reconhecimento.JaECliente("c-sp"), semDddContraSp.reconhecimento)
    }

    @Test
    fun `phone lookup by index with normalized numbers gives the same answer as mesmoTelefone`() {
        val random = Random(20261222)
        val ddds = listOf("34", "11", "21")
        val assinantes = (0 until 20).map { (if (it % 4 == 0) "3" else "9") + "%08d".format(random.nextInt(90_000_000) + 10_000_000) }
        fun telefoneCliente(): String {
            val ass = assinantes[random.nextInt(assinantes.size)]
            val ddd = ddds[random.nextInt(ddds.size)]
            return when (random.nextInt(9)) {
                0 -> "($ddd) ${ass.take(5)}-${ass.drop(5)}"
                1 -> "+55 $ddd $ass"
                2 -> ass
                3 -> if (ass.startsWith("9")) "($ddd) ${ass.drop(1)}" else "($ddd) $ass"
                4 -> "0$ddd $ass,12"
                5 -> "+1 415 ${ass.takeLast(7)}"
                6 -> ass.takeLast(5)
                7 -> ""
                else -> "+55 12"
            }
        }
        fun numeroContato(): NumeroContato {
            val ass = assinantes[random.nextInt(assinantes.size)]
            val ddd = ddds[random.nextInt(ddds.size)]
            val dddNorm = ddds[random.nextInt(ddds.size)]
            val texto = when (random.nextInt(6)) {
                0 -> ass
                1 -> "($ddd) $ass"
                2 -> "+55 $ddd $ass"
                3 -> "+1 415 ${ass.takeLast(7)}"
                4 -> ass.takeLast(5)
                else -> "015 $ddd $ass"
            }
            val normalizado = when (random.nextInt(3)) {
                0 -> "+55$dddNorm$ass"
                1 -> "+1415${ass.takeLast(7)}"
                else -> null
            }
            return NumeroContato(texto, normalizado, 2, null)
        }
        val todosClientes = (0 until 50).map { cliente("c-%02d".format(it), "Cliente $it", telefoneCliente()) }
        val todosContatos = (0 until 250).map { i ->
            ContatoCelular(i.toLong(), "k-$i", "Contato $i", List(1 + random.nextInt(2)) { numeroContato() })
        }

        val resultado = reconhecerContatos(todosContatos, todosClientes, emptyList(), truncado = false)

        var achados = 0
        var conflitosDdd = 0
        for ((i, contato) in todosContatos.withIndex()) {
            val esperado = todosClientes.sortedBy { it.id }.firstOrNull { cli ->
                val alvo = NumeroContato(cli.phone, null, 0, null)
                contato.numeros.any { mesmoTelefone(it, alvo) }
            }
            val obtido = (resultado[i].reconhecimento as? Reconhecimento.JaECliente)?.clientId
            assertEquals("contato $i ${contato.numeros}", esperado?.id, obtido)
            if (esperado != null) {
                achados++
            } else {
                val casariaSemFiltro = todosClientes.any { cli ->
                    contato.numeros.any { n -> n.formasParaComparar().any { phonesMatchForComparison(cli.phone, it) } }
                }
                if (casariaSemFiltro) conflitosDdd++
            }
        }
        assertTrue("achados=$achados", achados > 20)
        assertTrue("conflitosDdd=$conflitosDdd", conflitosDdd > 10)
    }

    @Test
    fun `conversation with tilde label and detected phone matches confirmed client without phone`() {
        val maria = cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val chatMaria = conversa("wa:maria", "~Maria", "c-maria", detectedPhone = "5534998771203")

        val resultado = reconhecer(
            contato("k-maria", "Maria Souza", "(34) 99877-1203"),
            clientes = listOf(maria),
            conversas = listOf(chatMaria),
        ).single()

        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-maria"), resultado.reconhecimento)
        assertEquals("wa:maria", resultado.conversaId)
    }

    @Test
    fun `conversation with phone label matches confirmed client without phone`() {
        val maria = cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val chatMaria = conversa("wa:maria", "+55 34 99877-1203", "c-maria")

        val resultado = reconhecer(
            contato("k-maria", "Maria Souza", "(34) 99877-1203"),
            clientes = listOf(maria),
            conversas = listOf(chatMaria),
        ).single()

        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-maria"), resultado.reconhecimento)
        assertEquals("wa:maria", resultado.conversaId)
    }

    @Test
    fun `conversation phone fallback stays livre for missing area code or client with phone, and reaches a provisional client`() {
        val mariaConfirmada = cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val chatMaria = conversa("wa:maria", "~Maria", "c-maria", detectedPhone = "5534998771203")

        val semDdd = reconhecer(
            contato("k-maria", "Maria Souza", "99877-1203"),
            clientes = listOf(mariaConfirmada),
            conversas = listOf(chatMaria),
        ).single()
        assertEquals(Reconhecimento.Livre, semDdd.reconhecimento)
        assertNull(semDdd.conversaId)

        val provisoria = cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = false)
        val comProvisoria = reconhecer(
            contato("k-maria", "Maria Souza", "(34) 99877-1203"),
            clientes = listOf(provisoria),
            conversas = listOf(chatMaria),
        ).single()
        assertEquals(Reconhecimento.JaConversou("wa:maria"), comProvisoria.reconhecimento)
        assertEquals("c-maria", comProvisoria.provisorioId)

        val comOutroTelefone = cliente("c-maria", "Maria Souza", "(34) 99111-2222", source = "whatsapp", confirmado = true)
        val jaTemTelefone = reconhecer(
            contato("k-maria", "Maria Souza", "(34) 99877-1203"),
            clientes = listOf(comOutroTelefone),
            conversas = listOf(chatMaria),
        ).single()
        assertEquals(Reconhecimento.Livre, jaTemTelefone.reconhecimento)
    }

    @Test
    fun `conversation phone fallback stays livre when same number has two clients or an unlinked conversation`() {
        val maria1 = cliente("c-maria-1", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val maria2 = cliente("c-maria-2", "Maria Clara", "", source = "whatsapp", confirmado = true)
        val chat1 = conversa("wa:m1", "~Maria", "c-maria-1", detectedPhone = "5534998771203")
        val chat2OutroCliente = conversa("wa:m2", "+55 34 99877-1203", "c-maria-2")
        val chat2SemCliente = conversa("wa:m3", "+55 34 99877-1203", clientId = null)

        val doisClientes = reconhecer(
            contato("k-maria", "Maria Souza", "(34) 99877-1203"),
            clientes = listOf(maria1, maria2),
            conversas = listOf(chat1, chat2OutroCliente),
        ).single()
        assertEquals(Reconhecimento.Livre, doisClientes.reconhecimento)

        val umaSemCliente = reconhecer(
            contato("k-maria", "Maria Souza", "(34) 99877-1203"),
            clientes = listOf(maria1),
            conversas = listOf(chat1, chat2SemCliente),
        ).single()
        assertEquals(Reconhecimento.Livre, umaSemCliente.reconhecimento)
    }

    @Test
    fun `conversation phone fallback stays livre when two different names share the number`() {
        val maria = cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val chatMaria = conversa("wa:maria", "~Maria", "c-maria", detectedPhone = "5534998771203")

        val resultado = reconhecer(
            contato("k-maria", "Maria Souza", "(34) 99877-1203"),
            contato("k-joao", "João Souza", "(34) 99877-1203"),
            clientes = listOf(maria),
            conversas = listOf(chatMaria),
        )

        assertEquals(Reconhecimento.Livre, resultado[0].reconhecimento)
        assertEquals(Reconhecimento.Livre, resultado[1].reconhecimento)
    }

    @Test
    fun `conversation phone fallback stays livre when area code differs with same last eight digits`() {
        val maria = cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val chatMaria = conversa("wa:maria", "~Maria", "c-maria", detectedPhone = "5534998771203")

        val resultado = reconhecer(
            contato("k-maria-sp", "Maria SP", "(11) 99877-1203"),
            clientes = listOf(maria),
            conversas = listOf(chatMaria),
        ).single()

        assertEquals(Reconhecimento.Livre, resultado.reconhecimento)
    }

    @Test
    fun `conversation phone fallback matches same person twice with same name and refuses homonyms`() {
        val maria = cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val chatMaria = conversa("wa:maria", "~Maria", "c-maria", detectedPhone = "5534998771203")

        // Mesma pessoa salva duas vezes com o mesmo nome e o mesmo número: pode casar.
        val mesmaPessoa = reconhecer(
            contato("k-m1", "Maria Souza", "(34) 99877-1203"),
            contato("k-m2", "maria  SOUZA", "+55 34 99877-1203"),
            clientes = listOf(maria),
            conversas = listOf(chatMaria),
        )
        assertTrue(mesmaPessoa.all { it.reconhecimento == Reconhecimento.JaEClientePeloWhatsApp("c-maria") && it.conversaId == "wa:maria" })

        // Homônimos (mesmo nome, números diferentes): repetido é dúvida e fica Livre.
        val homonimos = reconhecer(
            contato("k-m1", "Maria Souza", "(34) 99877-1203"),
            contato("k-m2", "Maria Souza", "(34) 99111-2222"),
            clientes = listOf(maria),
            conversas = listOf(chatMaria),
        )
        assertTrue(homonimos.all { it.reconhecimento == Reconhecimento.Livre })
    }

    // ---- Conversa provada de outra pessoa pelo detectedPhone não casa pelo nome -------------------------------------

    @Test
    fun `confirmed client conversation proved to be another person by detectedPhone stays livre`() {
        val freguesa = cliente("c-ana-x", "Ana", "", source = "whatsapp", confirmado = true)
        val chatX = conversa("wa:ana-x", "Ana", "c-ana-x", detectedPhone = "5534993000003")

        val unico = reconhecer(
            contato("k-ana-y", "Ana", "(34) 99100-0001"),
            clientes = listOf(freguesa),
            conversas = listOf(chatX),
        ).single()

        assertEquals(Reconhecimento.Livre, unico.reconhecimento)
        assertNull(unico.conversaId)
        assertNull(unico.provisorioId)
        assertTrue(unico.bloquearLiberado)

        // Mesma pessoa salva duas vezes na agenda (saoMesmaPessoa): vale igual para cada um.
        val duplicados = reconhecer(
            contato("k-ana-y1", "Ana", "(34) 99100-0001"),
            contato("k-ana-y2", "ana ", "+55 34 99100-0001"),
            clientes = listOf(freguesa),
            conversas = listOf(chatX),
        )
        assertTrue(duplicados.all { it.reconhecimento == Reconhecimento.Livre && it.conversaId == null && !it.nomeRepetido })
    }

    @Test
    fun `provisional client conversation proved to be another person by detectedPhone stays livre with null provisorioId`() {
        val provisoria = cliente("c-ana-prov", "Ana", "", source = "whatsapp", confirmado = false)
        val chatX = conversa("wa:ana-x", "Ana", "c-ana-prov", detectedPhone = "5534993000003")

        val resultado = reconhecer(
            contato("k-ana-y", "Ana", "(34) 99100-0001"),
            clientes = listOf(provisoria),
            conversas = listOf(chatX),
        ).single()

        assertEquals(Reconhecimento.Livre, resultado.reconhecimento)
        assertNull(resultado.conversaId)
        assertNull(resultado.provisorioId)
    }

    @Test
    fun `without detectedPhone name matching stays as before even with another phone in client record`() {
        val confirmada = cliente("c-ana-conf", "Ana", "", source = "whatsapp", confirmado = true)
        val chatConf = conversa("wa:ana-conf", "Ana", "c-ana-conf", detectedPhone = null)
        val resConf = reconhecer(
            contato("k-ana-y", "Ana", "(34) 99100-0001"),
            clientes = listOf(confirmada),
            conversas = listOf(chatConf),
        ).single()
        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-ana-conf"), resConf.reconhecimento)
        assertEquals("wa:ana-conf", resConf.conversaId)

        val provisoria = cliente("c-ana-prov", "Ana", "", source = "whatsapp", confirmado = false)
        val chatProv = conversa("wa:ana-prov", "Ana", "c-ana-prov", detectedPhone = null)
        val resProv = reconhecer(
            contato("k-ana-y", "Ana", "(34) 99100-0001"),
            clientes = listOf(provisoria),
            conversas = listOf(chatProv),
        ).single()
        assertEquals(Reconhecimento.JaConversou("wa:ana-prov"), resProv.reconhecimento)
        assertEquals("c-ana-prov", resProv.provisorioId)

        // Só telefone diferente no cadastro não é prova (pode estar velho).
        val cadastroVelho = cliente("c-ana-velho", "Ana", "(34) 99300-0003", source = "whatsapp", confirmado = true)
        val chatVelho = conversa("wa:ana-velho", "Ana", "c-ana-velho", detectedPhone = null)
        val resVelho = reconhecer(
            contato("k-ana-y", "Ana", "(34) 99100-0001"),
            clientes = listOf(cadastroVelho),
            conversas = listOf(chatVelho),
        ).single()
        assertEquals(Reconhecimento.JaConversou("wa:ana-velho"), resVelho.reconhecimento)
        assertEquals("wa:ana-velho", resVelho.conversaId)
    }

    @Test
    fun `detectedPhone without ninth digit of same number still matches by name`() {
        val freguesa = cliente("c-ana", "Ana", "", source = "whatsapp", confirmado = true)
        val chatSemNono = conversa("wa:ana", "Ana", "c-ana", detectedPhone = "553491000001")

        val resultado = reconhecer(
            contato("k-ana", "Ana", "(34) 99100-0001"),
            clientes = listOf(freguesa),
            conversas = listOf(chatSemNono),
        ).single()

        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-ana"), resultado.reconhecimento)
        assertEquals("wa:ana", resultado.conversaId)
    }

    @Test
    fun `contact without area code and same final digits still matches detectedPhone by name`() {
        val freguesa = cliente("c-ana", "Ana", "", source = "whatsapp", confirmado = true)
        val chat = conversa("wa:ana", "Ana", "c-ana", detectedPhone = "5534991000001")

        val resultado = reconhecer(
            contato("k-ana-sem-ddd", "Ana", "99100-0001"),
            clientes = listOf(freguesa),
            conversas = listOf(chat),
        ).single()

        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-ana"), resultado.reconhecimento)
        assertEquals("wa:ana", resultado.conversaId)
    }

    @Test
    fun `two same-name conversations with one proved another person and one without phone match only the second`() {
        val outra = cliente("c-ana-x", "Ana", "", source = "whatsapp", confirmado = true)
        val semNumero = cliente("c-ana-sem", "Ana", "", source = "whatsapp", confirmado = true)
        // A provada de outra tem id menor: sem ignorá-la, causaria dúvida e viraria conversaId.
        val chatOutra = conversa("wa:ana-1", "Ana", "c-ana-x", detectedPhone = "5534993000003")
        val chatSemNumero = conversa("wa:ana-2", "Ana", "c-ana-sem", detectedPhone = null)

        val confirmada = reconhecer(
            contato("k-ana-y", "Ana", "(34) 99100-0001"),
            clientes = listOf(outra, semNumero),
            conversas = listOf(chatOutra, chatSemNumero),
        ).single()

        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-ana-sem"), confirmada.reconhecimento)
        assertEquals("wa:ana-2", confirmada.conversaId)

        // O mesmo quando a segunda conversa é de cadastro provisório.
        val provisoria = semNumero.copy(nameConfirmed = false)
        val resProv = reconhecer(
            contato("k-ana-y", "Ana", "(34) 99100-0001"),
            clientes = listOf(outra, provisoria),
            conversas = listOf(chatOutra, chatSemNumero),
        ).single()

        assertEquals(Reconhecimento.JaConversou("wa:ana-2"), resProv.reconhecimento)
        assertEquals("wa:ana-2", resProv.conversaId)
        assertEquals("c-ana-sem", resProv.provisorioId)
    }

    // ---- Provisório do robô reconhecido pelo telefone da conversa (rótulo ou detectedPhone) -------------------------

    @Test
    fun `provisional client with phone label or tilde and detectedPhone is recognized as ja conversou with provisorioId`() {
        val provisoria = cliente("c-maria-prov", "Contato", "", source = "whatsapp", confirmado = false)
        val maria = contato("k-maria", "Maria Souza", "(34) 99877-1203")

        // Por rótulo de telefone com DDD.
        val chatRotulo = conversa("wa:maria-tel", "+55 34 99877-1203", "c-maria-prov")
        val porRotulo = reconhecer(maria, clientes = listOf(provisoria), conversas = listOf(chatRotulo)).single()
        assertEquals(Reconhecimento.JaConversou("wa:maria-tel"), porRotulo.reconhecimento)
        assertEquals("wa:maria-tel", porRotulo.conversaId)
        assertEquals("c-maria-prov", porRotulo.provisorioId)
        assertNull(porRotulo.numeroDoRotulo)

        // Por "~nome" + detectedPhone informado pelo WhatsApp.
        val chatDetectado = conversa("wa:maria-til", "~Maria", "c-maria-prov", detectedPhone = "5534998771203")
        val porDetectado = reconhecer(maria, clientes = listOf(provisoria), conversas = listOf(chatDetectado)).single()
        assertEquals(Reconhecimento.JaConversou("wa:maria-til"), porDetectado.reconhecimento)
        assertEquals("wa:maria-til", porDetectado.conversaId)
        assertEquals("c-maria-prov", porDetectado.provisorioId)
        assertNull(porDetectado.numeroDoRotulo)

        // Contato com dois números (um bate com a conversa): continua reconhecido, e a importação confere o número escolhido.
        val mariaDois = contato("k-maria-2", "Maria Souza", "(34) 99877-1203", "(34) 3214-5566")
        val comDois = reconhecer(mariaDois, clientes = listOf(provisoria), conversas = listOf(chatDetectado)).single()
        assertEquals(Reconhecimento.JaConversou("wa:maria-til"), comDois.reconhecimento)
        assertEquals("wa:maria-til", comDois.conversaId)
        assertEquals("c-maria-prov", comDois.provisorioId)
        assertTrue(comDois.doisNumeros)
    }

    @Test
    fun `provisional client by conversation phone stays livre on doubt, different or missing area code, two chats or erased`() {
        val provisoria = cliente("c-maria-prov", "Contato", "", source = "whatsapp", confirmado = false)
        val maria = contato("k-maria", "Maria Souza", "(34) 99877-1203")
        val joaoMesmoNumero = contato("k-joao-num", "João Souza", "(34) 99877-1203")
        val chatRotulo = conversa("wa:maria-tel", "+55 34 99877-1203", "c-maria-prov")
        val chatDetectado = conversa("wa:maria-til", "~Maria", "c-maria-prov", detectedPhone = "5534998771203")

        // Dois contatos com nomes diferentes compartilhando o número: dúvida, não aproveita.
        for (chat in listOf(chatRotulo, chatDetectado)) {
            val doisContatos = reconhecer(maria, joaoMesmoNumero, clientes = listOf(provisoria), conversas = listOf(chat))
            assertTrue(doisContatos.all { it.reconhecimento == Reconhecimento.Livre && it.conversaId == null && it.provisorioId == null })
        }

        // DDD diferente ou sem DDD: não aproveita.
        val dddDiferente = reconhecer(
            contato("k-maria-sp", "Maria SP", "(11) 99877-1203"),
            clientes = listOf(provisoria),
            conversas = listOf(chatDetectado),
        ).single()
        assertEquals(Reconhecimento.Livre, dddDiferente.reconhecimento)
        assertNull(dddDiferente.conversaId)
        assertNull(dddDiferente.provisorioId)

        val semDdd = reconhecer(
            contato("k-maria-sem-ddd", "Maria Souza", "99877-1203"),
            clientes = listOf(provisoria),
            conversas = listOf(chatDetectado),
        ).single()
        assertEquals(Reconhecimento.Livre, semDdd.reconhecimento)
        assertNull(semDdd.conversaId)
        assertNull(semDdd.provisorioId)

        // Provisório com duas conversas reais: dúvida, não aproveita.
        val duasConversas = reconhecer(
            maria,
            clientes = listOf(provisoria),
            conversas = listOf(chatRotulo, conversa("wa:maria-2", "~Maria", "c-maria-prov")),
        ).single()
        assertEquals(Reconhecimento.Livre, duasConversas.reconhecimento)
        assertNull(duasConversas.provisorioId)

        // Provisório apagado (LGPD): nunca é aproveitado.
        val apagada = provisoria.copy(anonymizedAt = 1L)
        val comApagada = reconhecer(maria, clientes = listOf(apagada), conversas = listOf(chatDetectado)).single()
        assertEquals(Reconhecimento.Livre, comApagada.reconhecimento)
        assertNull(comApagada.conversaId)
        assertNull(comApagada.provisorioId)
    }

    @Test
    fun `provisional client by conversation phone ignores pre-block marker in conversation count and exposes marcadorId`() {
        val provisoria = cliente("c-maria-prov", "Contato", "", source = "whatsapp", confirmado = false)
        val chatDetectado = conversa("wa:maria-til", "~Maria", "c-maria-prov", detectedPhone = "5534998771203")
        val marcador = conversa(preBlockId("cliente:c-maria-prov"), "Maria Souza", "c-maria-prov", visto = 0, bloqueada = true)

        val resultado = reconhecer(
            contato("k-maria", "Maria Souza", "(34) 99877-1203"),
            clientes = listOf(provisoria),
            conversas = listOf(chatDetectado, marcador),
        ).single()

        assertEquals(Reconhecimento.JaConversou("wa:maria-til"), resultado.reconhecimento)
        assertEquals("wa:maria-til", resultado.conversaId)
        assertEquals("c-maria-prov", resultado.provisorioId)
        assertEquals(preBlockId("cliente:c-maria-prov"), resultado.marcadorId)
    }

    @Test
    fun `confirmed client without phone matched by conversation phone exposes numeroDoRotulo even with two numbers`() {
        val mariaConfirmada = cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val chatDetectado = conversa("wa:maria", "~Maria", "c-maria", detectedPhone = "5534998771203")
        val mariaDois = contato("k-maria-2", "Maria Souza", "(34) 99877-1203", "(34) 3214-5566")

        val resultado = reconhecer(mariaDois, clientes = listOf(mariaConfirmada), conversas = listOf(chatDetectado)).single()

        assertEquals(Reconhecimento.JaEClientePeloWhatsApp("c-maria"), resultado.reconhecimento)
        assertEquals("wa:maria", resultado.conversaId)
        assertEquals("(34) 99877-1203", resultado.numeroDoRotulo?.numero)
    }
}
