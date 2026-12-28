package com.barberflow.app.contatos

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.MessagingBindingEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ContatosPerfBidiAndLock05101Test {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java,
        ).build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun num(texto: String, normalizado: String? = null) =
        NumeroContato(texto, normalizado, Phone.TYPE_MOBILE, null)

    private fun contato(chave: String, nome: String, vararg numeros: NumeroContato) =
        ContatoCelular(chave.hashCode().toLong(), chave, nome, numeros.toList())

    @Test(timeout = 30_000)
    fun `numeroNormalizadoConfiavel strips bidi and ZWJ and ordenarContatosPorNome sorts pt-BR with CollationKey`() {
        assertEquals(
            "+5534991234567",
            numeroNormalizadoConfiavel("\u202A\u200E\u200B+5534991234567\u200D\u202C\uFEFF"),
        )
        assertNull(numeroNormalizadoConfiavel("\u200E34991234567\u200F"))

        val desordenados = listOf(
            contato("k3", "Zélia", num("(34) 99000-0003")),
            contato("k2", "Átila", num("(34) 99000-0002")),
            contato("k1", "ana", num("(34) 99000-0001")),
            contato("k4", "Érico", num("(34) 99000-0004")),
        )
        assertEquals(
            listOf("ana", "Átila", "Érico", "Zélia"),
            ordenarContatosPorNome(desordenados).map { it.nome },
        )

        val grandes = (2_000 downTo 1).map { i ->
            contato("k-$i", "Contato ${i.toString().padStart(4, '0')}", num("(34) 9${(1000 + i).toString().padStart(4, '0')}-0000"))
        }
        val ordenados = ordenarContatosPorNome(grandes)
        assertEquals("Contato 0001", ordenados.first().nome)
        assertEquals("Contato 2000", ordenados.last().nome)
    }

    @Test(timeout = 30_000)
    fun `saoMesmaPessoa in O(k) preserves exact pairwise semantics for DDD triangles foreign and large groups`() {
        // DDDs distintos: falso.
        assertFalse(
            saoMesmaPessoa(
                listOf(
                    contato("k1", "Ana", num("(34) 99123-4567")),
                    contato("k2", "Ana", num("(11) 99123-4567")),
                ),
            ),
        )
        // Um sem DDD e outro com DDD: falso.
        assertFalse(
            saoMesmaPessoa(
                listOf(
                    contato("k1", "Ana", num("99123-4567")),
                    contato("k2", "Ana", num("(34) 99123-4567")),
                ),
            ),
        )
        // Triângulo de 3 chaves duplas {(A,B), (B,C), (C,A)}: todos casam par a par -> true.
        val a = "(34) 99111-1111"
        val b = "+5534992222222"
        val c = "+5534993333333"
        assertTrue(
            saoMesmaPessoa(
                listOf(
                    contato("t1", "Tri", num(a, b)),
                    contato("t2", "Tri", num("(34) 99222-2222", c)),
                    contato("t3", "Tri", num("(34) 99333-3333", "+5534991111111")),
                ),
            ),
        )
        // 4ª chave quebrando o triângulo -> false.
        assertFalse(
            saoMesmaPessoa(
                listOf(
                    contato("t1", "Tri", num(a, b)),
                    contato("t2", "Tri", num("(34) 99222-2222", c)),
                    contato("t3", "Tri", num("(34) 99333-3333", "+5534994444444")),
                ),
            ),
        )
        // Estrangeiro +1 vs 001 -> true.
        assertTrue(
            saoMesmaPessoa(
                listOf(
                    contato("f1", "John", num("+1 202 555 0143")),
                    contato("f2", "John", num("001 202 555 0143")),
                ),
            ),
        )
        // Grupo grande (1000 entradas idênticas) fecha rapidamente em O(k).
        val grupoGrande = (1..1_000).map { i ->
            contato("g-$i", "Mesmo", num("(34) 99123-4567"))
        }
        assertTrue(saoMesmaPessoa(grupoGrande))
    }

    @Test(timeout = 30_000)
    fun `IndiceBuscaContatos matches buscarContatos across name accent and phone variants`() {
        val contatos = listOf(
            contato("k1", "André Souza", num("(34) 99123-4567")),
            contato("k2", "João Pedro", num("015 34 8812-3456")),
            contato("k3", "John Doe", num("+1 202 555 0143")),
        )
        val reconhecidos = reconhecerContatos(contatos, emptyList(), emptyList(), truncado = false)
        val indice = IndiceBuscaContatos(reconhecidos)
        for (q in listOf("", "andre", "JOÃO", "99123", "+55 34 9123", "0055 34 99123", "34 98812-3456", "001 202", "zzz")) {
            assertEquals("busca='$q'", buscarContatos(reconhecidos, q), indice.buscar(q))
        }
    }

    @Test(timeout = 30_000)
    fun `ContatosRenomeSync aborts without writing when DataMaintenanceLock is active or finishes during read`() = runBlocking {
        val original = contato("k-diego", "Diego Antigo", num("(34) 99123-4567"))
        val renomeado = contato("k-diego", "Diego Novo", num("(34) 99123-4567"))
        val cliente = ClientEntity(
            id = "c-diego",
            name = "Diego Antigo",
            phone = "(34) 99123-4567",
            source = encodeOrigem(origemTrazidaDoContato(original, "Diego Antigo")),
        )
        db.dao().saveClient(cliente)

        // 1) Manutenção ativa no início -> Falhou e não grava nada.
        val entrouManutencao = CompletableDeferred<Unit>()
        val liberarManutencao = CompletableDeferred<Unit>()
        val manutencao = async(Dispatchers.Default) {
            DataMaintenanceLock.withMaintenance {
                entrouManutencao.complete(Unit)
                liberarManutencao.await()
            }
        }
        entrouManutencao.await()
        val resDurante = try {
            ContatosRenomeSync(
                db = db,
                fonte = object : ContatosFonte {
                    override suspend fun ler(): LeituraContatos = LeituraContatos.Lidos(listOf(renomeado), truncado = false)
                },
            ).sincronizar()
        } finally {
            liberarManutencao.complete(Unit)
            manutencao.await()
        }
        assertEquals(ResultadoRenomeSync.Falhou, resDurante)
        assertEquals(cliente.source, db.dao().client("c-diego")?.source)

        // 2) Manutenção concluída durante fonte.ler() -> ManutencoesTerminadas muda -> Falhou e não grava nada.
        val resAposTroca = ContatosRenomeSync(
            db = db,
            fonte = object : ContatosFonte {
                override suspend fun ler(): LeituraContatos {
                    DataMaintenanceLock.withMaintenance { }
                    return LeituraContatos.Lidos(listOf(renomeado), truncado = false)
                }
            },
        ).sincronizar()
        assertEquals(ResultadoRenomeSync.Falhou, resAposTroca)
        assertEquals(cliente.source, db.dao().client("c-diego")?.source)

        // 3) Sem manutenção concorrente -> conclui e atualiza source normalmente.
        val resOk = ContatosRenomeSync(
            db = db,
            fonte = object : ContatosFonte {
                override suspend fun ler(): LeituraContatos = LeituraContatos.Lidos(listOf(renomeado), truncado = false)
            },
        ).sincronizar()
        assertEquals(ResultadoRenomeSync.Concluido(1, 0), resOk)
        val origemNova = decodeOrigem(db.dao().client("c-diego")?.source) as OrigemCliente.Contatos
        assertEquals("Diego Novo", origemNova.nomeNoWhatsApp)
        assertEquals("Diego Antigo", origemNova.apelido)
    }

    @Test(timeout = 30_000)
    fun `ContatosImportacao indexes conflicts and undo restores grouped blocked conversations with snapshot`() = runBlocking {
        val c1 = contato("k-1", "Marcos Casa", num("(34) 99111-2222"))
        val c2 = contato("k-2", "Marcos Trabalho", num("(34) 99333-4444"))
        val c3 = contato("k-3", "Outro Aberto", num("(34) 99111-2222"))
        val cliente = ClientEntity("cli-m", "Marcos", "(34) 99555-6666")
        val conv1 = MessagingBindingEntity("wa:m1", "Marcos Casa", "cli-m", paused = false, lastSeenAt = 1_000L)
        val conv2 = MessagingBindingEntity("wa:m2", "Marcos Trabalho", "cli-m", paused = false, lastSeenAt = 2_000L)
        val convAberta = MessagingBindingEntity("wa:outro", "Outro Aberto", null, paused = false, lastSeenAt = 3_000L)
        db.dao().saveClient(cliente)
        db.dao().saveMessagingBinding(conv1)
        db.dao().saveMessagingBinding(conv2)
        db.dao().saveMessagingBinding(convAberta)

        val lidos = LeituraContatos.Lidos(listOf(c1, c2, c3), truncado = false)
        val fonte = object : ContatosFonte {
            override suspend fun ler(): LeituraContatos = lidos
        }
        val lista = reconhecerContatos(lidos.contatos, listOf(cliente), listOf(conv1, conv2, convAberta), truncado = false)
        val escolhas = ContatosEscolhas(
            escolhas = listOf(
                EscolhaContato(lista.first { it.chave == "k-1" }, TipoEscolha.BLOQUEAR, null),
                EscolhaContato(lista.first { it.chave == "k-2" }, TipoEscolha.BLOQUEAR, null),
            ),
            completarTelefone = emptyList(),
        )
        val importacao = ContatosImportacao(db, fonte)
        val gravacao = importacao.gravar(escolhas) as ResultadoGravacao.Gravado
        val recibo = gravacao.recibo

        // anotarOutrosQueEscreveram deve apontar "Outro Aberto" no bloqueio de Marcos Casa (mesmo número).
        val linhaMarcosCasa = recibo.linhas.filterIsInstance<LinhaImportacao.Bloqueado>().first { it.nome == "Marcos Casa" }
        assertEquals(listOf("Outro Aberto"), linhaMarcosCasa.outrosQueEscreveram)
        assertTrue(db.dao().messagingBinding("wa:m1")?.blocked == true)
        assertTrue(db.dao().messagingBinding("wa:m2")?.blocked == true)

        // Prévia e desfazer com grupo compartilhando o mesmo cliente (cli-m) voltam juntos via snapshot.
        val previa = importacao.preverDesfazer(recibo)
        assertEquals(listOf("Marcos Casa", "Marcos Trabalho"), previa.desbloqueados)

        val desfeito = importacao.desfazer(recibo) as ResultadoDesfazer.Desfeito
        assertEquals(listOf("Marcos Casa", "Marcos Trabalho"), desfeito.efeito.desbloqueados)
        assertNotNull(db.dao().messagingBinding("wa:m1"))
        assertFalse(db.dao().messagingBinding("wa:m1")!!.blocked)
        assertFalse(db.dao().messagingBinding("wa:m2")!!.blocked)
    }
}
