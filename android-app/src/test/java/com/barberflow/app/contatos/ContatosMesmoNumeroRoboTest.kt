package com.barberflow.app.contatos

import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.adegaRoomEngine
import com.barberflow.app.messaging.seedAdegaCatalog
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * O mesmo número na agenda, de ponta a ponta: o leitor de contatos de verdade, a importação e o robô. Mesma pessoa salva duas vezes
 * vira um cadastro só; duas pessoas com o mesmo número nunca fazem o robô levar o endereço, os pedidos ou a maioridade de uma para
 * a outra. Elenco inventado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ContatosMesmoNumeroRoboTest {
    private lateinit var db: AppDatabase
    private val enviado = FakeMessagingAdapter()
    private var sequencia = 0
    private var evento = 0
    private val t0 = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val doJoao = "wa:" + "b".repeat(64)
    private val daMae = "wa:" + "c".repeat(64)

    @Before fun setUp() = runBlocking<Unit> {
        ContatosProviderFalso.zerar()
        Robolectric.setupContentProvider(ContatosProviderFalso::class.java, ContactsContract.AUTHORITY)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedAdegaCatalog(db)
    }

    @After fun tearDown() = db.close()

    private fun linha(id: Long, nome: String, numero: String): Map<String, Any?> = mapOf(
        Phone.CONTACT_ID to id, Phone.LOOKUP_KEY to "k$id", Phone.DISPLAY_NAME_PRIMARY to nome, Phone.NUMBER to numero,
        Phone.NORMALIZED_NUMBER to null, Phone.TYPE to Phone.TYPE_MOBILE, Phone.LABEL to null,
    )

    private val fonte: ContatosFonte
        get() = AndroidContatosFonte(ApplicationProvider.getApplicationContext<Context>().contentResolver)

    private fun agenda(): List<ContatoCelular> = runBlocking { (fonte.ler() as LeituraContatos.Lidos).contatos }

    private fun escreve(chat: String, nome: String, texto: String, quando: Long) = runBlocking {
        ConversationBindings(db).observe(chat, nome, quando)
        OperationalMessageProcessor(db, enviado, { true }, now = { quando }, conversationEngine = adegaRoomEngine())
            .process(OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, nome, listOf(OperationalEvent("m-${++evento}", texto, quando, false))))
    }

    /** Marca como Cliente os contatos com estes nomes (na ordem da lista) e grava, como a tela faz. */
    private fun marcar(quais: (Int, ContatoCelular) -> Boolean): ReciboImportacao = runBlocking {
        val lidos = agenda()
        val lista = reconhecerContatos(lidos, db.clientesDao().allClients(), db.clientesDao().allMessagingBindings(), truncado = false)
        val marcas = lidos.filterIndexed(quais).associate { it.chave to MarcaContato(TipoEscolha.CLIENTE) }
        val importacao = ContatosImportacao(db, fonte, agora = { t0 + 10_000L }, novoId = { "novo-${++sequencia}" })
        val escolhas = ContatosEscolhas(
            escolhasValidas(lista, marcas), lista.filter { it.reconhecimento is Reconhecimento.JaEClientePeloWhatsApp },
        )
        (importacao.gravar(escolhas) as ResultadoGravacao.Gravado).recibo
    }

    private fun clientes(): List<ClientEntity> = runBlocking { db.clientesDao().allClients() }

    private fun conversaDe(chat: String) = runBlocking { db.dao().messagingBinding(chat)!! }

    private fun joaoSalvoDuasVezes() {
        escreve(doJoao, "João", "oi", t0)
        ContatosProviderFalso.linhas = listOf(linha(1, "João", "(34) 99000-1111"), linha(2, "João", "+55 34 99000-1111"))
        assertEquals("o celular não juntou: são dois contatos", 2, agenda().size)
    }

    private fun confereUmCadastroSo(provisorio: String) {
        val unico = clientes().single()
        assertEquals(provisorio, unico.id)
        assertEquals("(34) 99000-1111", unico.phone.replace("+55 34 ", "(34) "))
        assertEquals("o robô ainda pergunta o nome, com o aviso", false, unico.nameConfirmed)
        assertEquals(provisorio, conversaDe(doJoao).clientId)
    }

    @Test fun `the same name and number twice in the address book is one record when both are chosen`() {
        joaoSalvoDuasVezes()
        val provisorio = clientes().single().id
        marcar { _, _ -> true }
        confereUmCadastroSo(provisorio)
    }

    @Test fun `the same name and number twice in the address book is one record when only one is chosen`() {
        joaoSalvoDuasVezes()
        val provisorio = clientes().single().id
        marcar { indice, _ -> indice == 1 }
        confereUmCadastroSo(provisorio)
    }

    private fun mesmoFixoNaAgenda() {
        ContatosProviderFalso.linhas = listOf(linha(1, "João", "(34) 3232-5000"), linha(2, "Mãe do João", "(34) 3232-5000"))
    }

    /** A mãe escreve do WhatsApp dela: cadastro próprio, sem nada do João, e o robô pergunta nome e idade do começo. */
    private fun aMaeRecebeSoOQueEDela(doJoaoId: String) {
        escreve(daMae, "Mãe do João", "oi", t0 + 40_000L)
        val dela = conversaDe(daMae).clientId!!
        assertNotEquals(doJoaoId, dela)
        val cadastro = runBlocking { db.dao().client(dela)!! }
        assertNull(cadastro.savedAddress)
        assertNull("a maioridade não passa de um para o outro", cadastro.age18ConfirmedAt)
        assertEquals(0, runBlocking { db.clientesDao().orderRowCount(dela) })
        assertTrue(enviado.sent.filter { it.first == daMae }.none { it.second.contains("Rua das Flores") })
        assertEquals("o João segue com o cadastro dele", doJoaoId, conversaDe(doJoao).clientId)
    }

    @Test fun `shared number and only the one who never wrote is chosen - nothing of the one who wrote reaches her`() {
        escreve(doJoao, "João", "oi", t0)
        val joao = clientes().single()
        // Um provisório normal não tem endereço, idade nem pedido; aqui eles são postos à mão para provar que nem assim passam.
        runBlocking {
            db.dao().saveClient(joao.copy(age18ConfirmedAt = 1L, savedAddress = "Rua das Flores, 120"))
            db.orders().insertOrder(testOrderEntity(id = "p-1", clientId = joao.id, status = "DELIVERED"))
        }
        mesmoFixoNaAgenda()
        marcar { _, contato -> contato.nome == "Mãe do João" }

        aMaeRecebeSoOQueEDela(joao.id)
        assertEquals("Rua das Flores, 120", runBlocking { db.dao().client(joao.id)!! }.savedAddress)
        assertEquals(1, runBlocking { db.clientesDao().orderRowCount(joao.id) })
    }

    @Test fun `shared number when the one who wrote already ordered - he keeps his record and she gets her own`() {
        escreve(doJoao, "João", "oi", t0)
        val joao = clientes().single()
        runBlocking {
            db.dao().saveClient(joao.copy(name = "João", nameConfirmed = true, age18ConfirmedAt = 1L, savedAddress = "Rua das Flores, 120"))
        }
        mesmoFixoNaAgenda()
        marcar { _, contato -> contato.nome == "Mãe do João" }

        aMaeRecebeSoOQueEDela(joao.id)
        val dele = runBlocking { db.dao().client(joao.id)!! }
        assertEquals("João", dele.name)
        assertNotNull(dele.age18ConfirmedAt)
    }
}
