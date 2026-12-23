package com.barberflow.app.contatos

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A mesma pessoa salva duas vezes nos contatos com o mesmo número, as duas marcadas como Cliente. Só uma tem o nome que o WhatsApp mostra (e o
 * cadastro provisório do robô). Tem de sobrar UM cadastro, o dela, em qualquer ordem. Elenco inventado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ContatosImportacaoDuasVezesNaAgendaTest {
    private lateinit var db: AppDatabase
    private var sequencia = 0

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
    }

    @After fun tearDown() = db.close()

    private fun contato(chave: String, nome: String) =
        ContatoCelular(chave.hashCode().toLong(), chave, nome, listOf(NumeroContato("(34) 99000-1111", null, Phone.TYPE_MOBILE, null)))

    private val escreveu = contato("k-joao", "João")
    private val naoEscreveu = contato("k-amigo", "Amigo João")
    private val conversa = MessagingBindingEntity(
        conversationId = "wa:joao", displayLabel = "João", clientId = "c-prov", paused = false, lastSeenAt = 5_000L, automationSince = 7L,
    )
    private val pedidoEmAndamento = ConversationSessionEntity("wa:joao", "c-prov", "HANDOFF", 7L, "k")

    private fun importarOsDois(agenda: List<ContatoCelular>) = runBlocking {
        db.dao().saveClient(ClientEntity("c-prov", "João", "", source = "whatsapp", nameConfirmed = false))
        db.dao().saveMessagingBinding(conversa)
        db.dao().saveConversation(pedidoEmAndamento)
        db.orders().insertOrder(testOrderEntity(id = "p-1", orderNumber = 1, clientId = "c-prov", status = "DELIVERED"))
        val fonte = object : ContatosFonte {
            override suspend fun ler(): LeituraContatos = LeituraContatos.Lidos(agenda, false)
        }
        val importacao = ContatosImportacao(db, fonte, agora = { 1_000_000L }, novoId = { "novo-${++sequencia}" })
        val lista = reconhecerContatos(agenda, db.clientesDao().allClients(), db.clientesDao().allMessagingBindings(), truncado = false)
        val marcas = agenda.associate { it.chave to MarcaContato(TipoEscolha.CLIENTE) }
        importacao.gravar(ContatosEscolhas(escolhasValidas(lista, marcas), emptyList()))
    }

    private fun confere() = runBlocking {
        val clientes = db.clientesDao().allClients()
        assertEquals("um cadastro só: $clientes", listOf("c-prov"), clientes.map { it.id })
        assertEquals("(34) 99000-1111", clientes.single().phone)
        assertEquals(false, clientes.single().nameConfirmed)
        assertEquals("c-prov", db.dao().messagingBinding("wa:joao")!!.clientId)
        assertEquals(pedidoEmAndamento, db.dao().conversation("wa:joao"))
        assertEquals(1, db.clientesDao().orderRowCount("c-prov"))
    }

    @Test fun `the one who wrote comes first`() {
        importarOsDois(listOf(escreveu, naoEscreveu))
        confere()
    }

    @Test fun `the one who did not write comes first`() {
        importarOsDois(listOf(naoEscreveu, escreveu))
        confere()
    }
}
