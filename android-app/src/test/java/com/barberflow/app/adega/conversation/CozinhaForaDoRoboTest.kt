package com.barberflow.app.adega.conversation

import android.app.Application
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.contatos.AndroidContatosFonte
import com.barberflow.app.contatos.ContatoCelular
import com.barberflow.app.contatos.ContatosFonte
import com.barberflow.app.contatos.ContatosProviderFalso
import com.barberflow.app.contatos.FonteDeContatos
import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.NumeroContato
import com.barberflow.app.contatos.PERMISSAO_CONTATOS
import com.barberflow.app.contatos.temPermissaoDeContatos
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.SendResult
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Garante que o número da cozinha fica fora do robô mesmo quando a notificação chega sem telefone (`@lid`):
 * pelo telefone já guardado no vínculo ou no cadastro ligado, ou pelo contato único da agenda com permissão.
 * Todos os nomes e telefones aqui são inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CozinhaForaDoRoboTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val baseClock: Long = LocalDate.of(2026, 12, 22)
        .atTime(12, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    private val chatCozinha: String = "wa:" + "9".repeat(64)
    private val chatCliente: String = "wa:" + "8".repeat(64)
    private val chatOutro: String = "wa:" + "7".repeat(64)
    private val telefoneCozinha: String = "(34) 99999-1111"

    private lateinit var db: AppDatabase
    private lateinit var fake: FakeMessagingAdapter
    private lateinit var fonte: FonteFalsa
    private var fonteAnterior: ContatosFonte? = null
    private var now: Long = 0L
    private var eventSeq: Int = 0

    /** Agenda falsa que conta leituras e acusa se alguém tentar lê-la dentro de transação do Room. */
    private inner class FonteFalsa : ContatosFonte {
        var leitura: LeituraContatos = LeituraContatos.Lidos(emptyList(), truncado = false)
        var chamadas: Int = 0
        var lidaDentroDeTransacao: Boolean = false

        override suspend fun ler(): LeituraContatos {
            chamadas++
            if (db.inTransaction()) lidaDentroDeTransacao = true
            return leitura
        }
    }

    @Before
    fun setUp() = runBlocking<Unit> {
        fonteAnterior = FonteDeContatos.atual
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        fake = FakeMessagingAdapter()
        fonte = FonteFalsa()
        FonteDeContatos.atual = fonte
        now = baseClock
        eventSeq = 0
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedCasa()
    }

    @After
    fun tearDown() {
        FonteDeContatos.atual = fonteAnterior
        ContatosProviderFalso.zerar()
        db.close()
    }

    private suspend fun seedCasa(telefoneDaCozinha: String = telefoneCozinha) {
        val store = RoomStoreRepository(db)
        store.saveSettings(
            StoreSettings(
                storeName = "Bistrô da Praça",
                isOpen = true,
                pixKey = "pix@bistrodapraca.exemplo",
                acceptPix = true,
                acceptCardOnDelivery = true,
                acceptCash = true,
            ),
        )
        store.saveNeighborhood(Neighborhood(id = "centro", name = "Centro", deliveryFeeCents = 500L))
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio(id = "almoco", nome = "Almoço", tipo = TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria(id = "pratos", cardapioId = "almoco", nome = "Pratos do dia")),
            itens = listOf(Item(id = "feijoada", categoriaId = "pratos", nome = "Feijoada completa", precoCents = 3_500L)),
        )
        val turnos = (1..7).map { Turno("almoco-$it", "almoco", it, 360, 360, 1_800) }
        val casa = RoomCasaRepository(db)
        assertEquals(ResultadoDaMudanca.Gravada, casa.mudar { _, _ -> cardapio to turnos })
        db.restaurante().salvar(db.restaurante().casa()!!.copy(telefoneDaCozinha = telefoneDaCozinha))
    }

    private fun processor(): OperationalMessageProcessor = OperationalMessageProcessor(
        db = db,
        adapter = fake,
        enabled = { true },
        now = { now },
    )

    private fun contato(id: Long, nome: String, telefone: String): ContatoCelular = ContatoCelular(
        contactId = id,
        chave = "k-$id",
        nome = nome,
        numeros = listOf(NumeroContato(telefone, null, Phone.TYPE_MOBILE, null)),
    )

    private fun lote(
        conversationId: String,
        label: String,
        body: String = "oi, já está saindo",
        detectedPhone: String? = null,
    ): OperationalBatch {
        now += 3_000L
        return OperationalBatch(
            identityHash = conversationId,
            identitySource = OperationalIdentitySource.SHORTCUT,
            displayLabel = label,
            events = listOf(
                OperationalEvent(
                    eventKey = "ev-${++eventSeq}",
                    body = body,
                    timestamp = now,
                    own = false,
                ),
            ),
            detectedPhone = detectedPhone,
        )
    }

    @Test
    fun `kitchen recognized by saved binding detectedPhone when notification has no phone`() = runBlocking<Unit> {
        // Conversa já tinha o telefone guardado no vínculo (sem o 9º dígito, como o WhatsApp costuma mandar); esta notificação veio sem telefone.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatCozinha,
                displayLabel = "Dona Cida",
                clientId = null,
                paused = false,
                lastSeenAt = baseClock - 60_000L,
                detectedPhone = "553499991111",
            ),
        )

        val result = processor().process(lote(chatCozinha, "Dona Cida", detectedPhone = null))

        assertNull(result)
        assertTrue("cozinha deve ficar em silêncio", fake.sent.isEmpty())
        assertTrue("nenhum cliente pode ser criado", db.dao().clients().first().isEmpty())
        assertEquals("com vínculo já existente a agenda não é lida", 0, fonte.chamadas)
    }

    @Test
    fun `kitchen recognized by linked client phone when notification has no phone`() = runBlocking<Unit> {
        db.dao().saveClient(ClientEntity(id = "c-cozinha", name = "Dona Cida", phone = "(34) 99999-1111"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatCozinha,
                displayLabel = "Dona Cida",
                clientId = "c-cozinha",
                paused = false,
                lastSeenAt = baseClock - 60_000L,
                detectedPhone = null,
            ),
        )

        val result = processor().process(lote(chatCozinha, "Dona Cida", detectedPhone = null))

        assertNull(result)
        assertTrue("cozinha reconhecida pelo telefone do cadastro fica em silêncio", fake.sent.isEmpty())
        assertEquals("não cria segundo cliente", 1, db.dao().clients().first().size)
        assertEquals("com vínculo já existente a agenda não é lida", 0, fonte.chamadas)
    }

    /** O marido foi cadastrado com o telefone da cozinheira: o número da notificação é o dele, e ele é atendido. */
    @Test
    fun `customer registered with the kitchen phone is still served when the notification brings another phone`() = runBlocking<Unit> {
        db.dao().saveClient(ClientEntity(id = "c-marido", name = "Seu Nilo", phone = "(34) 99999-1111"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatCliente,
                displayLabel = "Seu Nilo",
                clientId = "c-marido",
                paused = false,
                lastSeenAt = baseClock - 60_000L,
                detectedPhone = null,
            ),
        )

        assertEquals(SendResult.Sent, processor().process(lote(chatCliente, "Seu Nilo", detectedPhone = "5534988882222")))
        assertEquals(1, fake.sent.size)
    }

    /** A cozinheira já tinha escrito antes de a dona cadastrar o telefone. Depois a dona salva outra pessoa com o mesmo nome. */
    @Test
    fun `kitchen that had already talked is recognized and a namesake added later is served`() = runBlocking<Unit> {
        fonte.leitura = LeituraContatos.Lidos(contatos = listOf(contato(1L, "Dona Cida", "+55 34 99999-1111")), truncado = false)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatCozinha,
                displayLabel = "Dona Cida",
                clientId = null,
                paused = false,
                lastSeenAt = baseClock - 60_000L,
                detectedPhone = null,
            ),
        )

        repeat(2) { assertNull(processor().process(lote(chatCozinha, "Dona Cida", detectedPhone = null))) }
        assertTrue("cozinha fica em silêncio", fake.sent.isEmpty())

        fonte.leitura = LeituraContatos.Lidos(
            contatos = listOf(contato(1L, "Dona Cida", "+55 34 99999-1111"), contato(2L, "Dona Cida", "+55 34 97777-3333")),
            truncado = false,
        )
        assertEquals("na dúvida, atende", SendResult.Sent, processor().process(lote(chatCliente, "Dona Cida", detectedPhone = null)))
    }

    /** Cliente comum sem telefone na notificação nem no cadastro: a agenda é lida de novo só depois de 10 minutos. */
    @Test
    fun `address book is not read at every message of a customer without phone`() = runBlocking<Unit> {
        fonte.leitura = LeituraContatos.Lidos(contatos = listOf(contato(1L, "Dona Cida", "+55 34 99999-1111")), truncado = false)
        repeat(3) { processor().process(lote(chatCliente, "Carla Nunes", detectedPhone = null)) }
        assertEquals(1, fonte.chamadas)
        now += 11 * 60_000L
        processor().process(lote(chatCliente, "Carla Nunes", detectedPhone = null))
        assertEquals(2, fonte.chamadas)
    }

    @Test
    fun `kitchen recognized by unique contact in address book when conversation is new and has no phone`() = runBlocking<Unit> {
        fonte.leitura = LeituraContatos.Lidos(
            contatos = listOf(contato(1L, "Dona Cida", "+55 34 99999-1111")),
            truncado = false,
        )

        // Marca invisível e diferença de caixa no rótulo do WhatsApp continuam batendo pelo contactNameKey.
        val result = processor().process(lote(chatCozinha, "\u200Edona  CIDA", detectedPhone = null))

        assertNull(result)
        assertTrue("cozinha fica em silêncio", fake.sent.isEmpty())
        assertNull("não cria vínculo para a cozinha", db.dao().messagingBinding(chatCozinha))
        assertTrue("não cria cliente para a cozinha", db.dao().clients().first().isEmpty())
        assertEquals(1, fonte.chamadas)
        assertFalse("agenda não pode ser lida dentro de transação", fonte.lidaDentroDeTransacao)
    }

    @Test
    fun `repeated contact name in address book is treated as customer`() = runBlocking<Unit> {
        // Dois contatos com o mesmo nome e telefones diferentes: na dúvida o robô não cala quem pode ser cliente.
        fonte.leitura = LeituraContatos.Lidos(
            contatos = listOf(
                contato(1L, "Dona Cida", "(34) 99999-1111"),
                contato(2L, "Dona Cida", "(34) 98888-2222"),
            ),
            truncado = false,
        )

        val result = processor().process(lote(chatCozinha, "Dona Cida", body = "Oi", detectedPhone = null))

        assertEquals(SendResult.Sent, result)
        assertEquals(1, fake.sent.size)
        assertNotNull(db.dao().messagingBinding(chatCozinha))
    }

    @Test
    fun `without contacts permission behaves as before and with permission silences the kitchen`() = runBlocking<Unit> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ContatosProviderFalso.zerar()
        Robolectric.setupContentProvider(ContatosProviderFalso::class.java, ContactsContract.AUTHORITY)
        ContatosProviderFalso.linhas = listOf(
            mapOf(
                Phone.CONTACT_ID to 1L,
                Phone.LOOKUP_KEY to "k-cida",
                Phone.DISPLAY_NAME_PRIMARY to "Dona Cida",
                Phone.NUMBER to "(34) 99999-1111",
                Phone.NORMALIZED_NUMBER to "+5534999991111",
                Phone.TYPE to Phone.TYPE_MOBILE,
                Phone.LABEL to null,
            ),
        )
        FonteDeContatos.atual = AndroidContatosFonte(app.contentResolver, temPermissao = { temPermissaoDeContatos(app) })

        // Sem permissão: não consulta o provedor e comporta-se como hoje (atende normalmente).
        shadowOf(app).denyPermissions(PERMISSAO_CONTATOS)
        val semPermissao = processor().process(lote(chatOutro, "Dona Cida", body = "Oi", detectedPhone = null))
        assertEquals(SendResult.Sent, semPermissao)
        assertEquals("sem permissão não consulta a agenda", 0, ContatosProviderFalso.consultas.size)

        // Com permissão: consulta a agenda, reconhece a cozinha e fica em silêncio sem criar vínculo nem cliente.
        shadowOf(app).grantPermissions(PERMISSAO_CONTATOS)
        val enviadosAntes = fake.sent.size
        val clientesAntes = db.dao().clients().first().size
        val comPermissao = processor().process(lote(chatCozinha, "Dona Cida", body = "acabou o frango", detectedPhone = null))
        assertNull(comPermissao)
        assertEquals(enviadosAntes, fake.sent.size)
        assertEquals(clientesAntes, db.dao().clients().first().size)
        assertNull(db.dao().messagingBinding(chatCozinha))
        assertEquals(1, ContatosProviderFalso.consultas.size)
    }

    @Test
    fun `ordinary customer with kitchen configured keeps being served without reading address book on next messages`() = runBlocking<Unit> {
        fonte.leitura = LeituraContatos.Lidos(
            contatos = listOf(
                contato(1L, "Dona Cida", "(34) 99999-1111"),
                contato(2L, "Carla Nunes", "(34) 97777-3333"),
            ),
            truncado = false,
        )

        // 1ª mensagem da cliente sem vínculo e sem telefone: lê a agenda uma vez, confirma que não é a cozinha e responde.
        assertEquals(SendResult.Sent, processor().process(lote(chatCliente, "Carla Nunes", body = "Oi", detectedPhone = null)))
        assertEquals(1, fake.sent.size)
        assertEquals(1, fonte.chamadas)
        assertNotNull(db.dao().messagingBinding(chatCliente))

        // 2ª mensagem da mesma cliente (já tem vínculo): não volta a ler a agenda e segue sendo atendida.
        assertEquals(SendResult.Sent, processor().process(lote(chatCliente, "Carla Nunes", body = "Carla", detectedPhone = null)))
        assertEquals(2, fake.sent.size)
        assertEquals("conversa já vinculada não volta a ler a agenda", 1, fonte.chamadas)
    }

    @Test
    fun `address book is not read when no kitchen phone is configured`() = runBlocking<Unit> {
        db.restaurante().salvar(db.restaurante().casa()!!.copy(telefoneDaCozinha = ""))
        fonte.leitura = LeituraContatos.Lidos(
            contatos = listOf(contato(1L, "Dona Cida", "(34) 99999-1111")),
            truncado = false,
        )

        val result = processor().process(lote(chatCozinha, "Dona Cida", body = "Oi", detectedPhone = null))

        assertEquals(SendResult.Sent, result)
        assertEquals(1, fake.sent.size)
        assertEquals("sem telefone da cozinha a agenda nunca é lida", 0, fonte.chamadas)
    }
}
