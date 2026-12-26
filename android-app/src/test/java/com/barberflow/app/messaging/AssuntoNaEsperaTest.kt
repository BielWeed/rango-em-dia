package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import android.media.AudioManager
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import com.barberflow.app.adega.conversation.ProductionOrderEngine
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * O robô já chamou a casa e está calado. O recado comum continua sem aviso; alergia, passou mal, cancelar, queixa e dinheiro tocam, uma vez
 * por assunto a cada 30 minutos. Processador, conversa e bandeja de verdade, com a casa aberta o dia todo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [BandejaQueAnota::class])
class AssuntoNaEsperaTest : OwnerNoticeHarness() {
    private val seg = 1_000L
    private val min = 60 * seg
    private var agora = 0L
    private var seq = 0

    @Before fun abrir() = runBlocking {
        ligarOSom(context)
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio(id = "almoco", nome = "Almoço", tipo = TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria(id = "pratos", cardapioId = "almoco", nome = "Pratos do dia")),
            itens = listOf(Item(id = "feijoada", categoriaId = "pratos", nome = "Feijoada completa", precoCents = 3_500L)),
        )
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to (1..7).map { Turno("almoco-$it", "almoco", it, 360, 360, 1_800) } })
        agora = clock
        BandejaQueAnota.desdeAUltima()
        Unit
    }

    @After fun volta() {
        context.getSystemService(AudioManager::class.java).run { ringerMode = AudioManager.RINGER_MODE_NORMAL; mode = AudioManager.MODE_NORMAL }
        BandejaQueAnota.aoPostar = {}; OrderAlerts.esquecerToques()
    }

    /** Um processador novo a cada fala, como depois de o aplicativo ser fechado. Devolve o que apareceu na bandeja. */
    private fun diz(vararg falas: String, depois: Long = 5 * seg, tipo: MediaKind = MediaKind.TEXT): List<String> = runBlocking {
        agora += depois
        val eventos = falas.map { event("a-${++seq}", it, time = agora + seq, mediaKind = tipo) }
        OperationalMessageProcessor(
            db = db, adapter = fake, enabled = { true }, now = { agora + 100 }, onOwnerNotice = { OwnerNoticeDelivery.deliver(context, db, it) },
        ).process(batch(chat, *eventos.toTypedArray()))
        BandejaQueAnota.desdeAUltima()
    }

    private fun List<String>.toques() = count { it == "avisa $chat" }
    private fun pedido(numero: Int, status: OrderStatus = OrderStatus.ACCEPTED, haMinutos: Long = 20) = runBlocking {
        db.orders().insertOrder(testOrderEntity("p$numero", numero, "client", status.name, createdAt = agora - haMinutos * min))
    }
    private fun naBandeja(titulo: String): Notification? = manager.activeNotifications.map { it.notification }.firstOrNull { it.title() == titulo }
    private fun titulos() = manager.activeNotifications.map { it.notification.title() }.toSet()
    private fun esperando() = runBlocking { isWaitingForStoreNow(db, chat) }

    /** "Manda talher" com o pedido na casa: ela é chamada, e o robô se cala. */
    private fun chamaPeloTalher() { pedido(14); assertEquals(1, diz("manda talher").toques()); assertTrue(esperando()) }

    // ---- Os exemplos da decisão

    @Test fun `allergy four minutes into the wait rings again`() {
        chamaPeloTalher()
        assertEquals(1, diz("sou alérgica a camarão", depois = 4 * min).toques())
        val aviso = requireNotNull(naBandeja("Lucas Teste falou de alergia"))
        assertEquals("Pedido #14. Leia a conversa no WhatsApp: o robô está esperando você responder.", aviso.bigText())
        assertEquals("o cliente não recebe nada novo", 1, fake.sent.size); assertTrue(esperando())
    }

    @Test fun `allergy and being sick do not wait the two minutes`() {
        chamaPeloTalher()
        assertEquals(1, diz("sou alérgica a camarão", depois = 30 * seg).toques())
        assertEquals("passar mal também não", 1, diz("minha filha passou mal", depois = 10 * seg).toques())
        assertTrue(titulos().containsAll(setOf("Lucas Teste falou de alergia", "Lucas Teste disse que passou mal")))
    }

    @Test fun `three balloons in twenty seconds are one ring`() {
        pedido(14)
        assertEquals(1, diz("quero cancelar").toques() + diz("veio errado", depois = 10 * seg).toques() + diz("devolve meu dinheiro", depois = 10 * seg).toques())
        assertTrue("os mudos ficam na bandeja", titulos().containsAll(setOf("Lucas Teste reclamou do pedido", "Lucas Teste falou de dinheiro")))
    }

    @Test fun `three balloons already in the wait are one ring too`() {
        chamaPeloTalher()
        assertEquals(1, diz("quero cancelar", depois = 4 * min).toques() + diz("veio errado", depois = 10 * seg).toques() + diz("devolve meu dinheiro", depois = 10 * seg).toques())
    }

    @Test fun `the same subject rings again only after thirty minutes`() {
        pedido(14)
        assertEquals(1, diz("quero cancelar").toques())
        assertEquals(0, diz("quero cancelar", depois = 9 * min).toques()); assertTrue(titulos().toString(), "Lucas Teste quer cancelar" in titulos())
        assertEquals("aos 31 min", 1, diz("quero cancelar", depois = 22 * min).toques())
    }

    @Test fun `thanks and ordinary words make no notice`() {
        chamaPeloTalher()
        for (fala in listOf("ok, obrigada", "👍", "e manda guardanapo", "pode deixar na portaria")) assertEquals(fala, emptyList<String>(), diz(fala, depois = 3 * min / 2).filter { it.startsWith("avisa") || it.startsWith("cala") })
    }

    /** Exemplo 10: o aviso da alergia corta o pedido novo que tocava, e ele volta em 3 segundos. Nada do pedido muda. */
    @Test fun `allergy over a ringing order brings the order back`() {
        val marcas = { context.getSharedPreferences("pedido_esperando", 0).all.toMap() }
        val fila = mutableListOf<Pair<Long, () -> Unit>>(); val deVerdade = ReligarPedido.agenda; val inicio = System.currentTimeMillis()
        try {
            ReligarPedido.agenda = { espera, faz -> fila += espera to faz }; ReligarPedido.hora = { inicio }
            chamaPeloTalher(); OrderAlerts.esquecerToques()
            runBlocking { db.orders().insertOrder(testOrderEntity("novo1", 15, "client2", createdAt = inicio)); OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated("novo1")) }
            BandejaQueAnota.desdeAUltima(); val antes = marcas()
            diz("sou alérgica a camarão", depois = 4 * min)
            val posto = manager.activeNotifications.single { it.notification.title() == "Lucas Teste falou de alergia" }
            ReligarPedido.hora = { inicio + 10 * seg }
            val aviso = StatusBarNotification(context.packageName, context.packageName, posto.id, posto.tag, 0, 0, 0, posto.notification, Process.myUserHandle(), inicio + 10 * seg)
            val som = Ranking(); ReflectionHelpers.setField(som, "mKey", aviso.key); ReflectionHelpers.setField(som, "mLastAudiblyAlertedMs", inicio + 10 * seg)
            ReligarPedido.outroAviso(context, aviso, ReflectionHelpers.callConstructor(RankingMap::class.java, ClassParameter.from(Array<Ranking>::class.java, arrayOf(som)))) { db }
            // O recado do som sai da linha do ouvinte na hora, e o religar fica marcado para 3 segundos depois.
            val (naHora, recado) = fila.removeAt(0); assertEquals(0L, naHora); recado()
            val (espera, religar) = fila.single(); assertEquals(3 * seg, espera)
            ReligarPedido.hora = { inicio + 13 * seg }; religar()
            assertEquals(listOf("tira novo:novo1", "toca novo:novo1"), BandejaQueAnota.desdeAUltima())
            assertFalse("não conta como visto", PedidoVisto.foiVisto(context, "novo1")); assertEquals("não adia lembrete nem gasta toque curto", antes, marcas())
        } finally { ReligarPedido.agenda = deVerdade; ReligarPedido.hora = System::currentTimeMillis }
    }

    /** Chamou a casa, mandou "0" e voltou: o limite de 30 minutos é do pedido genérico, e não da alergia. */
    @Test fun `called again out of the wait a new grave subject rings and the plain request does not`() {
        assertEquals(1, diz("falar com a casa").toques()); diz("0"); assertFalse(esperando())
        assertEquals("o genérico, de novo", 0, diz("falar com a casa", depois = 5 * min).toques()); assertTrue(esperando()); diz("0")
        assertEquals(1, diz("sou alérgica a camarão", depois = min).toques()); diz("0")
        assertEquals("o mesmo assunto, de novo", 0, diz("sou alérgica a camarão", depois = 5 * min).toques()); diz("0")
        assertEquals("o toque da alergia não estica os 30 minutos do genérico", 1, diz("falar com a casa", depois = 20 * min).toques())
    }

    /** "Sou alérgica" ao meio-dia e a reação vinte minutos depois: a hora de um não cala o outro. */
    @Test fun `an allergic reaction twenty minutes after the allergy rings`() {
        chamaPeloTalher(); assertEquals(1, diz("sou alérgica a camarão", depois = 4 * min).toques())
        assertEquals(1, diz("tive uma reação alérgica", depois = 20 * min).toques()); assertTrue("Lucas Teste disse que passou mal" in titulos())
    }

    // ---- O recado grave e o "0" no mesmo lote (celular que ficou sem rede)

    @Test fun `being sick and zero in the same batch still ring`() {
        assertEquals(1, diz("passei mal com a marmita", "0").toques())
        assertFalse(esperando()); assertTrue(titulos().toString(), "Lucas Teste disse que passou mal" in titulos())
    }

    @Test fun `allergy and zero in the same batch ring inside the thirty minutes of the plain request`() {
        assertEquals(1, diz("falar com a casa").toques()); diz("0", depois = min)
        assertEquals(1, diz("sou alérgica a camarão", "0", depois = 5 * min).toques())
        assertFalse(esperando()); assertTrue(titulos().toString(), "Lucas Teste falou de alergia" in titulos())
    }

    @Test fun `allergy and zero in the same batch are one ring and the plain request leaves nothing`() {
        assertEquals("sem toque antes: um só, e não dois", 1, diz("sou alérgica a camarão", "0").toques())
        assertEquals("quem só chamou e desistiu", 0, diz("falar com a casa", "0", depois = 40 * min).toques())
    }

    /** A chave liga a conversa a um assunto de saúde: vai um número, e some sozinha ao abrir o aplicativo. */
    @Test fun `the ring memory does not name the subject and old ones are swept on start`() {
        val memoria = { context.getSharedPreferences("store_request_throttle", 0).all.keys }
        chamaPeloTalher(); diz("sou alérgica a camarão", depois = 4 * min); diz("passei mal", depois = min)
        assertEquals(3, memoria().size); assertTrue(memoria().toString(), memoria().none { chave -> AssuntoGrave.entries.any { it.name in chave } })
        StoreRequestThrottle(context).varrer(agora + 20 * min); assertEquals("ainda valem", 2, memoria().size - 1)
        StoreRequestThrottle(context).varrer(agora + 31 * min); assertEquals(emptySet<String>(), memoria())
    }

    // ---- As bordas

    /** Aos 11 minutos o lembrete ao cliente também vence, e o processador segue por outro caminho: o aviso tem de ser o mesmo, e um toque só. */
    @Test fun `a grave subject along with the reminder rings once`() {
        chamaPeloTalher()
        val bandeja = diz("sou alérgica a camarão", depois = 31 * min)
        assertEquals("$bandeja", 1, bandeja.toques()); assertTrue("Lucas Teste falou de alergia" in titulos())
        assertEquals("o lembrete ao cliente saiu", 2, fake.sent.size)
    }

    @Test fun `call and allergy in the same batch both notify`() {
        pedido(14); diz("manda talher", "sou alérgica a camarão")
        assertEquals(setOf("Lucas Teste quer falar com a casa", "Lucas Teste falou de alergia"), titulos())
    }

    @Test fun `what was muted does not count as given`() {
        chamaPeloTalher()
        assertEquals(0, diz("quero cancelar", depois = 30 * seg).toques())
        assertEquals("escreveu de novo", 1, diz("quero cancelar", depois = 2 * min).toques())
        assertEquals(0, diz("quero cancelar", depois = 3 * min).toques())
    }

    @Test fun `a ring the phone swallowed does not count as given`() {
        chamaPeloTalher(); val som = context.getSystemService(AudioManager::class.java)
        som.ringerMode = AudioManager.RINGER_MODE_SILENT; diz("sou alérgica a camarão", depois = 4 * min)
        som.ringerMode = AudioManager.RINGER_MODE_NORMAL; ligarOSom(context)
        assertEquals(1, diz("sou alérgica a camarão", depois = 4 * min).toques())
    }

    /** Numa ligação o toque vira bipe: três queixas são um bipe, e o que ninguém ouviu ainda toca depois. A saúde tem o limite só dela. */
    @Test fun `with the phone in a call three complaints beep once and the first one after it still rings`() {
        chamaPeloTalher(); val som = context.getSystemService(AudioManager::class.java); agora += 4 * min
        som.mode = AudioManager.MODE_IN_CALL
        assertEquals(1, listOf("veio errado", "faltou a coca", "chegou fria").sumOf { diz(it).toques() })
        assertEquals("a saúde não espera a queixa", 1, listOf("passei mal", "vomitei").sumOf { diz(it).toques() })
        assertEquals("outro bipe em 2 minutos", 1, diz("veio errado", depois = 2 * min).toques())
        som.mode = AudioManager.MODE_NORMAL
        assertEquals("acabou a ligação", 1, diz("veio errado", depois = 20 * seg).toques())
        assertEquals("agora valem os 30", 0, diz("faltou a coca", depois = 10 * min).toques())
    }

    @Test fun `throwing up ten minutes after asking for the money rings`() {
        chamaPeloTalher(); assertEquals(1, diz("quero meu dinheiro de volta", depois = 4 * min).toques())
        assertEquals(1, diz("meu filho tá devolvendo tudo", depois = 10 * min).toques()); assertTrue(titulos().toString(), "Lucas Teste disse que passou mal" in titulos())
    }

    @Test fun `two subjects with money say so in the text`() {
        chamaPeloTalher(); diz("cancela porque já paguei", depois = 4 * min)
        assertEquals("Pedido #14. Falou também de dinheiro. Leia a conversa no WhatsApp: o robô está esperando você responder.", requireNotNull(naBandeja("Lucas Teste quer cancelar")).bigText())
        diz("quero meu dinheiro de volta", depois = 4 * min); assertFalse("também" in requireNotNull(naBandeja("Lucas Teste falou de dinheiro")).bigText())
    }

    @Test fun `without an order or with two the number stays out`() {
        diz("falar com a casa"); diz("quero cancelar", depois = 4 * min)
        val semNumero = "Leia a conversa no WhatsApp: o robô está esperando você responder."
        assertEquals(semNumero, requireNotNull(naBandeja("Lucas Teste quer cancelar")).bigText())
        pedido(14); pedido(15); diz("veio errado", depois = 4 * min)
        assertEquals(semNumero, requireNotNull(naBandeja("Lucas Teste reclamou do pedido")).bigText())
    }

    /** Quem reclama do que chegou já não tem pedido aberto: vale o entregue hoje, se for um só. */
    @Test fun `a complaint about the delivered order carries its number`() {
        pedido(14, OrderStatus.DELIVERED, haMinutos = 60); diz("falar com a casa"); diz("veio errado", depois = 4 * min)
        assertTrue(requireNotNull(naBandeja("Lucas Teste reclamou do pedido")).bigText().startsWith("Pedido #14. "))
        pedido(12, OrderStatus.DELIVERED, haMinutos = 200); diz("quero cancelar", depois = 4 * min)
        assertTrue(requireNotNull(naBandeja("Lucas Teste quer cancelar")).bigText().startsWith("Leia a conversa"))
    }

    @Test fun `the locked screen shows neither name nor subject`() {
        chamaPeloTalher(); diz("sou alérgica a camarão", depois = 4 * min)
        val aviso = requireNotNull(naBandeja("Lucas Teste falou de alergia"))
        assertEquals(Notification.VISIBILITY_PRIVATE, aviso.visibility); assertEquals("Um cliente precisa da casa", aviso.publicVersion.title())
        assertNull(aviso.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.takeIf { "Lucas" in it || "alergia" in it })
    }

    /** Com a comida já na mão dele, "e o troco?" é dinheiro que não voltou. Com o pedido ainda na casa, é de quem vai pagar. */
    @Test fun `missing change rings as money only after the delivery`() {
        chamaPeloTalher(); assertEquals(0, diz("e o troco?", depois = 4 * min).toques())
        runBlocking { db.orders().updateOrder(requireNotNull(db.orders().order("p14")).copy(status = OrderStatus.DELIVERED.name, deliveredAt = agora)) }
        assertEquals(1, diz("e o troco?", depois = 4 * min).toques()); assertTrue(titulos().toString(), "Lucas Teste falou de dinheiro" in titulos())
    }

    private fun entregueEsperando(haMinutos: Long) {
        pedido(14, OrderStatus.DELIVERED, haMinutos = haMinutos + 40)
        runBlocking { db.orders().updateOrder(requireNotNull(db.orders().order("p14")).copy(deliveredAt = agora - haMinutos * min)) }
        assertEquals(1, diz("falar com a casa").toques())
    }

    /** Quem já recebeu e conta algo toca, mesmo que nenhuma regra saiba do que ele fala. Uma vez, e o mesmo assunto só de novo em 30 minutos. */
    @Test fun `any account of the delivery rings once as a complaint`() {
        val erros = mutableListOf<String>()
        fun confere(toques: Int, fala: String, depois: Long) { val teve = diz(fala, depois = depois).toques(); if (teve != toques) erros += "$fala (${depois / min} min depois): tocou $teve, e não $toques" }
        entregueEsperando(60)
        confere(1, "o rapaz deixou no vizinho e ele viajou", 4 * min)
        val texto = naBandeja("Lucas Teste escreveu sobre o pedido")?.bigText(); if (texto?.startsWith("Pedido #14. ") != true || "Lucas Teste reclamou do pedido" in titulos()) erros += "bandeja: ${titulos()} $texto"
        confere(0, "o rapaz deixou no vizinho", 4 * min)
        confere(1, "o rapaz deixou no vizinho", 28 * min)
        assertEquals(emptyList<String>(), erros)
    }

    /** O chamado que abriu a espera não é queixa, diga ele "falar com a casa" ou um relato: o primeiro relato depois dele ainda toca. */
    @Test fun `the call that opened the wait does not spend the ring of the first account`() {
        val erros = mutableListOf<String>()
        pedido(14, OrderStatus.DELIVERED, haMinutos = 100)
        for (abre in listOf("falar com a casa", "quero falar com alguém", "o rapaz deixou no vizinho")) {
            agora += 40 * min; runBlocking { db.orders().updateOrder(requireNotNull(db.orders().order("p14")).copy(deliveredAt = agora - 30 * min)) }
            if (diz(abre).toques() != 1 || !esperando()) erros += "não chamou: $abre"
            if (diz("o rapaz deixou no vizinho", depois = 4 * min).toques() != 1) erros += "calou o relato depois de: $abre"
            diz("0", depois = min)
        }
        assertEquals(emptyList<String>(), erros)
        for (comando in listOf("falar com a casa", "meu pedido", "apagar meus dados", "falar com atendente")) assertEquals(comando, emptyList<AssuntoGrave>(), assuntos(comando))
    }

    @Test fun `accounts that no rule knows ring, praise and a new order do not`() {
        val relatos = listOf("minha língua tá esquisita", "o rapaz deixou no vizinho", "o menino da entrega largou na chuva", "ninguém dormiu aqui em casa", "a comida tava boa mas o gato subiu na mesa", "adorei, só que o rapaz bateu no portão", "obrigada, minha sogra achou esquisito")
        val naoTocam = listOf(
            "veio com carinho, obrigada", "veio bem quentinha", "a comida estava ótima", "chegou certinho, obrigada", "adorei a marmita", "meu filho comeu a marmita toda", "vocês são demais", "parabéns pelo tempero",
            "quero outra marmita", "que horas vocês abrem amanhã?", "aceita cartão", "obrigada", "👍", "ok, obrigada",
            "obrigado viu", "muito obrigado pela atenção", "pode deixar", "sem problema",
        )
        val erros = mutableListOf<String>()
        entregueEsperando(60)
        for (fala in relatos) if (assuntos(fala) != listOf(AssuntoGrave.RECADO)) erros += "devia tocar: $fala ${assuntos(fala)}"
        for (fala in naoTocam) if (assuntos(fala).isNotEmpty()) erros += "não devia: $fala ${assuntos(fala)}"
        assertEquals(emptyList<String>(), erros)
        assertEquals("é recado", listOf(AssuntoGrave.RECADO), assuntos("pode deixar que o porteiro entregou"))
        assertEquals("a queixa junto do elogio continua", listOf(AssuntoGrave.QUEIXA), assuntos("veio com carinho, mas faltou a coca"))
        agora += 4 * 60 * min; for (fala in relatos.take(4)) assertEquals("entregue há 5 h: $fala", emptyList<AssuntoGrave>(), assuntos(fala))
    }

    /** O que nenhuma regra conhece pode ser elogio: o aviso não chama de reclamação. Ele não gasta o toque da queixa que vem depois. */
    @Test fun `an unknown account is not called a complaint and does not spend its ring`() {
        val erros = mutableListOf<String>()
        fun confere(fala: String, toques: Int, vararg avisos: String) {
            val teve = diz(fala, depois = 4 * min).toques(); if (teve != toques) erros += "$fala: tocou $teve, e não $toques"
            for (aviso in listOf("reclamou do pedido", "escreveu sobre o pedido")) if (("Lucas Teste $aviso" in titulos()) != (aviso in avisos)) erros += "$fala: ${titulos()}"
        }
        entregueEsperando(60)
        confere("vocês salvaram meu domingo", 1, "escreveu sobre o pedido")
        confere("veio tudo errado", 1, "escreveu sobre o pedido", "reclamou do pedido")
        agora += 30 * min; confere("faltou a coca", 1, "escreveu sobre o pedido", "reclamou do pedido")
        confere("o rapaz deixou no vizinho", 0, "escreveu sobre o pedido", "reclamou do pedido")
        assertEquals(emptyList<String>(), erros)
        receive(); assertEquals("a casa devolveu: some tudo", emptySet<String>(), titulos().filter { it.startsWith("Lucas Teste") }.toSet())
    }

    @Test fun `a complaint thirty seconds after an unknown account waits the two minutes`() {
        entregueEsperando(60); assertEquals(1, diz("vocês salvaram meu domingo", depois = 4 * min).toques())
        assertEquals(0, diz("veio tudo errado", depois = 30 * seg).toques())
        assertEquals("escreveu de novo", 1, diz("veio tudo errado", depois = 2 * min).toques())
    }

    @Test fun `after a complaint an unknown account does not ring`() {
        entregueEsperando(60); assertEquals(1, diz("veio tudo errado", depois = 4 * min).toques())
        assertEquals(0, diz("vocês salvaram meu domingo", depois = 4 * min).toques())
    }

    @Test fun `with the order still at the house an account no rule knows does not ring`() {
        chamaPeloTalher(); assertEquals(emptyList<AssuntoGrave>(), assuntos("o rapaz deixou no vizinho"))
    }

    private fun assuntos(fala: String) = runBlocking { ProductionOrderEngine.assuntosGraves(db, "client", fala, MediaKind.TEXT, agora, esperando = true) }

    @Test fun `change of a delivery five hours ago does not ring`() {
        pedido(14, OrderStatus.DELIVERED, haMinutos = 6 * 60)
        runBlocking { db.orders().updateOrder(requireNotNull(db.orders().order("p14")).copy(deliveredAt = agora - 300 * min)) }
        assertEquals(1, diz("falar com a casa").toques()); assertEquals(0, diz("e o troco?", depois = 4 * min).toques())
    }

    @Test fun `the caption of a photo counts`() {
        chamaPeloTalher(); diz("📷 sou alérgica a camarão", depois = 4 * min, tipo = MediaKind.IMAGE_WITH_CAPTION)
        assertTrue(titulos().toString(), "Lucas Teste falou de alergia" in titulos())
    }

    /** Do documento e do vídeo só a saúde conta. Nome de arquivo, enquete e outro assunto seguem como antes. */
    @Test fun `the caption of a document or a video counts only for health`() {
        fun assuntos(fala: String, tipo: MediaKind) = runBlocking { ProductionOrderEngine.assuntosGraves(db, "client", fala, tipo, agora, esperando = true) }
        entregueEsperando(60)
        for (tipo in listOf(MediaKind.DOCUMENT, MediaKind.OTHER)) {
            assertEquals(listOf(AssuntoGrave.ALERGIA), assuntos("sou alérgica a camarão, quero cancelar", tipo)); assertEquals(listOf(AssuntoGrave.PASSOU_MAL), assuntos("minha filha passou mal", tipo))
            assertEquals(listOf(AssuntoGrave.ALERGIA), assuntos("tenho alergia, veja laudo.pdf", tipo)); assertEquals(listOf(AssuntoGrave.PASSOU_MAL), assuntos("minha filha passou mal, olha o video.mp4", tipo))
            for (fala in listOf("alergia.pdf", "LAUDO ALERGIA.PDF", "laudo alergia.pdf", "cardapio sem gluten.pdf", "comprovante pix.pdf", "quero cancelar", "veio tudo errado", "devolve meu dinheiro", "a sacola rasgou no caminho", "Vídeo", "")) assertEquals("$tipo $fala", emptyList<AssuntoGrave>(), assuntos(fala, tipo))
        }
        assertEquals(emptyList<AssuntoGrave>(), assuntos("📊 Quem tem alergia a camarão?", MediaKind.OTHER)); assertEquals(emptyList<AssuntoGrave>(), assuntos("sou alérgica a camarão", MediaKind.STICKER))
        diz("🎥 sou alérgica a camarão", depois = 4 * min, tipo = MediaKind.OTHER); assertTrue(titulos().toString(), "Lucas Teste falou de alergia" in titulos())
    }

    /** Devolvida pela casa, some tudo e a conta recomeça. O "0" do cliente não apaga o que a casa ainda não leu. */
    @Test fun `the house giving back clears it and the client zero does not`() {
        pedido(14); diz("manda talher"); diz("quero cancelar", depois = 4 * min); diz("0", depois = 10 * seg)
        assertFalse(esperando()); assertTrue(titulos().toString(), "Lucas Teste quer cancelar" in titulos())
        diz("manda talher", depois = 10 * seg); assertTrue(esperando()); receive()
        assertFalse(esperando()); assertEquals(emptySet<String>(), titulos())
        assertEquals("de novo, conta do zero", 1, diz("manda talher", depois = 10 * seg).toques())
        assertEquals(1, diz("quero cancelar", depois = 3 * min).toques())
        OwnerNoticeDelivery.cancelAll(context); assertEquals("apagar tudo não deixa nome na bandeja", emptySet<String>(), titulos())
    }

    /** A casa assumiu a conversa: ela já está lendo, e o robô não toca. */
    @Test fun `with the house talking nothing rings`() = runBlocking {
        chamaPeloTalher(); bindings.pause(chat, now = agora)
        assertEquals(0, diz("sou alérgica a camarão", depois = 4 * min).toques())
        assertFalse(titulos().toString(), "Lucas Teste falou de alergia" in titulos())
    }
}
