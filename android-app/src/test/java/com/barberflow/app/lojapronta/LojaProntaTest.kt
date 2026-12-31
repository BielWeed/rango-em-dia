package com.barberflow.app.lojapronta

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import androidx.room.Room
import com.barberflow.app.AvisoLimpezaPosDano
import com.barberflow.app.CopiaLimpezaPendente
import com.barberflow.app.DESTINO_E_A_COPIA
import com.barberflow.app.HOJE_GRANDE_DEMAIS
import com.barberflow.app.HOJE_NAO_GUARDADO
import com.barberflow.app.HOJE_SEM_MEMORIA
import com.barberflow.app.PEDIDOS_ANTIGOS_NAO_CABEM
import com.barberflow.app.exportBackupToUri
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.TROCA_INTERROMPIDA
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.montar
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.avisarTrocaInterrompida
import com.barberflow.app.guardarHojeETrocar
import com.barberflow.app.reconciliarLimpezaPendenteCopia
import com.barberflow.app.messaging.KeepAlive
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.messaging.RobotWatchdogReceiver
import com.barberflow.app.messaging.desligarRobo
import com.barberflow.app.messaging.ligarRobo
import com.barberflow.app.messaging.ligarRoboDetalhado
import com.barberflow.app.messaging.sharedPrefsDiskText
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** O arquivo com a loja pronta: não leva ninguém junto, abre inteiro no outro celular e nunca entra por cima de uma casa em uso. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LojaProntaTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val keepAliveStarter = KeepAlive.starter
    private val bancos = mutableListOf<AppDatabase>()
    private lateinit var db: AppDatabase
    private lateinit var token: String

    @Before fun preparar() {
        context.getSharedPreferences("loja_pronta", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        KeepAlive.starter = { _, _ -> }
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val aparelho: UUID = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val chaves = TestKeys(temporary.newFolder("vault"))
        val hora = Instant.parse("2026-03-18T15:00:00Z")
        val ativacao = ActivationController(MemoryActivationStore(), chaves.verifier, { aparelho }, MemoryClockStore()) { hora }
        token = chaves.issuer(issuedAt = hora).issuePaid(aparelho, 1, null).token
        runBlocking {
            ativacao.initialize()
            assertEquals(ActivationResult.ACTIVATED, ativacao.activate(token))
        }
        ActivationRuntime.setForTest(ativacao)
        db = banco()
    }

    @After fun fechar() {
        ActivationRuntime.resetForTest()
        KeepAlive.starter = keepAliveStarter
        MessagingSettings(context).setListenerConnected(false)
        bancos.forEach { it.close() }
    }

    private fun banco(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build().also { bancos += it }

    /** Uma casa completa, com tudo que é "de hoje" ligado. */
    private suspend fun montarCasa(em: AppDatabase = db) {
        var n = 0
        val gravou = RoomCasaRepository(em).mudar { _, _ ->
            val c = montar(setOf("marmita", "bebidas")) { "i${n++}" }
            val turnos = c.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
                .flatMap { dele -> (1..6).map { Turno("${dele.id}-$it", dele.id, it, 600, 660, 870) } }
            c.copy(
                cardapios = c.cardapios.map { it.copy(fechado = Acabou(null)) },
                itens = c.itens.map { it.copy(acabou = Acabou(LocalDate.of(2026, 12, 30))) },
                lista = c.lista.map { it.copy(acabou = Acabou(null)) },
            ) to turnos
        }
        assertEquals(ResultadoDaMudanca.Gravada, gravou)
        em.restaurante().salvar(
            em.restaurante().casa()!!.copy(
                retiradaAtiva = true,
                enderecoDaCasa = "Rua das Flores, 10",
                fechadaPelaCasa = RestauranteEntity.SEMPRE,
                pausadaAte = RestauranteEntity.ATE_EU_VOLTAR,
                atrasoMinutes = 30,
                atrasoAte = 1_900_000_000_000L,
                telefoneDaCozinha = "(34) 90000-0000",
            ),
        )
        em.store().upsertNeighborhood(NeighborhoodEntity("b1", "Centro", 600L, 0, true))
        em.store().upsertNeighborhood(NeighborhoodEntity("b2", "Jardim América", 800L, 1, true))
        em.store().upsertSettings(
            StoreSettingsEntity(
                storeName = "Cantina da Vila",
                minOrderCents = 2_000L,
                pixKey = PIX,
                pixHolderName = "José da Silva",
                newNumberPixFirst = true,
                nextOrderNumber = 121,
                cityDeliveryFeeCents = 1_200L,
            ),
        )
        em.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
    }

    /**
     * Uma linha marcada em TODA tabela que não é da loja, inclusive as que ainda vão ser criadas: cada coluna de texto leva um valor que
     * não existe em mais lugar nenhum. Assim o teste não depende de eu lembrar o nome do campo que vaza.
     */
    private fun marcarTudoQueNaoEDaLoja(): List<String> {
        val banco = db.openHelper.writableDatabase
        val tabelas = nomes("SELECT name FROM sqlite_master WHERE type='table'")
            .filterNot { it in DA_LOJA || it.startsWith("sqlite_") || it in setOf("room_master_table", "android_metadata") }
        for (minima in listOf("clients", "erased_clients", "orders", "order_items", "order_events", "messaging_bindings", "inbound_events", "conversation_sessions")) {
            assertTrue("a tabela $minima mudou de nome: reveja o que é da loja", minima in tabelas)
        }
        banco.execSQL("PRAGMA foreign_keys=OFF")
        val marcas = mutableListOf<String>()
        for (tabela in tabelas) {
            val colunas = mutableListOf<Pair<String, String>>()
            banco.query("PRAGMA table_info(`$tabela`)").use { c -> while (c.moveToNext()) colunas += c.getString(1) to c.getString(2) }
            val valores = colunas.map { (nome, tipo) ->
                if (tipo.equals("TEXT", ignoreCase = true)) "VAZOU-$tabela-$nome".also { marcas += it } else NUMERO_MARCADO
            }
            banco.execSQL(
                "INSERT INTO `$tabela` (${colunas.joinToString { "`${it.first}`" }}) VALUES (${colunas.joinToString { "?" }})",
                valores.toTypedArray(),
            )
        }
        return marcas
    }

    private fun nomes(sql: String): List<String> =
        db.openHelper.writableDatabase.query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    @Test fun `nada de cliente conversa pedido marca do dono nem ativacao aparece no arquivo`() = runBlocking {
        montarCasa()
        val marcas = marcarTudoQueNaoEDaLoja()
        db.dao().saveClient(ClientEntity("cli-9", "Marina Prado", "(34) 99333-4444", savedAddress = "Rua do Cliente, 77"))
        // Uma marca do dono de verdade, no formato que a cópia completa leva em `ownerMarks`.
        db.dao().insertEvents(listOf(InboundEventEntity("solta:wa:${"a".repeat(64)}", 1_800_000_000_000L)))
        val completa = LocalDataTransfer(db)
        // O controle: na cópia comum tudo isso existe. Sem ele, um teste que não gravou nada passaria.
        val comum = java.io.ByteArrayOutputStream().also { completa.exportToStream(it) }.toString("UTF-8")
        for (gente in listOf("Marina Prado", "(34) 99333-4444", "Rua do Cliente, 77", "a".repeat(64), "VAZOU-orders-customerNameSnapshot", "VAZOU-messaging_bindings-displayLabel")) {
            assertTrue("o controle não tem $gente", comum.contains(gente))
        }

        for (comPix in listOf(false, true)) {
            val arquivo = gerarLojaPronta(db, comPix)
            for (proibido in marcas + listOf("Marina Prado", "99333-4444", "Rua do Cliente", "a".repeat(64), "solta:", "ownerMarks", token, NUMERO_MARCADO.toString(), "VAZOU")) {
                assertFalse("vazou $proibido (comPix=$comPix)", arquivo.contains(proibido))
            }
        }
    }

    @Test fun `a loja entra inteira no outro celular sem o que era de hoje e o robo espera a conferencia`() = runBlocking {
        montarCasa()
        val outro = banco()
        LocalDataTransfer(outro, context = context).restoreJson(gerarLojaPronta(db, comPix = false))

        val antes = RoomCasaRepository(db).cardapio() as Guardado.Pronto
        val depois = RoomCasaRepository(outro).cardapio() as Guardado.Pronto
        assertEquals(semEstadoDoMomento(antes.cardapio), depois.cardapio)
        assertTrue(depois.cardapio.itens.none { it.acabou != null })
        assertTrue(depois.cardapio.lista.none { it.acabou != null })
        assertTrue(depois.cardapio.cardapios.none { it.fechado != null })
        assertEquals(antes.turnos, depois.turnos)
        val casa = outro.restaurante().casa()!!
        assertEquals(
            db.restaurante().casa()!!.copy(cardapioJson = casa.cardapioJson, fechadaPelaCasa = null, pausadaAte = null, atrasoMinutes = 0, atrasoAte = null),
            casa,
        )
        assertEquals(db.store().neighborhoods(), outro.store().neighborhoods())
        assertEquals(
            db.store().settings()!!.copy(pixKey = "", pixHolderName = "", newNumberPixFirst = false, nextOrderNumber = 1),
            outro.store().settings(),
        )
        assertEquals(BotSettingsEntity(paused = true, timezone = "America/Manaus"), outro.dao().settingsValue())
        assertEquals(PassoDaConferencia.entries, ConferenciaDaLoja(context).faltam())

        // Tudo o mais pronto: só a conferência segura o robô.
        prontoParaLigar()
        val barrado = ligarRoboDetalhado(context, outro)
        assertFalse(barrado.ligou)
        assertEquals(CONFIRA_A_LOJA_ANTES, barrado.resultado.mensagem)
        assertTrue(MessagingSettings(context).paused)
        assertEquals(
            LojaProntaActivity::class.java.name,
            shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity.component!!.className,
        )
        ConferenciaDaLoja(context).confirmar(PassoDaConferencia.HORARIO)
        ConferenciaDaLoja(context).confirmar(PassoDaConferencia.TAXAS)
        assertFalse(ligarRoboDetalhado(context, outro).ligou)
        ConferenciaDaLoja(context).confirmar(PassoDaConferencia.PIX)
        assertTrue(ligarRoboDetalhado(context, outro).ligou)
    }

    @Test fun `a pizza que cobra o sabor mais caro chega igual pela loja pronta e pela copia completa`() = runBlocking {
        montarCasa()
        var n = 0
        val gravou = RoomCasaRepository(db).mudar { _, _ ->
            val c = montar(setOf("pizza")) { "z${n++}" }
            c.copy(itens = c.itens.map { if (it.ondeFicaOPreco == OndeFicaOPreco.SABORES) it.copy(saborMaisCaro = true) else it }) to emptyList()
        }
        assertEquals(ResultadoDaMudanca.Gravada, gravou)
        for (json in listOf(gerarLojaPronta(db, comPix = false), LocalDataTransfer(db, context = context).exportJson())) {
            val outro = banco()
            LocalDataTransfer(outro, context = context).restoreJson(json)
            val pizza = (RoomCasaRepository(outro).cardapio() as Guardado.Pronto).cardapio.itens.single { it.ondeFicaOPreco == OndeFicaOPreco.SABORES }
            assertTrue(pizza.saborMaisCaro)
        }
    }

    @Test fun `a chave Pix so vai com a opcao ligada`() = runBlocking {
        montarCasa()
        val sem = gerarLojaPronta(db, comPix = false)
        assertFalse(sem.contains(PIX))
        assertFalse(sem.contains("José da Silva"))
        val outro = banco()
        LocalDataTransfer(outro, context = context).restoreJson(gerarLojaPronta(db, comPix = true))
        assertEquals(db.store().settings()!!.copy(nextOrderNumber = 1), outro.store().settings())
    }

    @Test fun `sem cardapio ou com ele estragado nao sai arquivo`() = runBlocking {
        fun recusa() = runCatching { runBlocking { gerarLojaPronta(db, comPix = false) } }.exceptionOrNull()?.message
        assertEquals(LOJA_PRONTA_SEM_CARDAPIO, recusa())
        db.restaurante().salvar(RestauranteEntity())
        assertEquals(LOJA_PRONTA_SEM_CARDAPIO, recusa())
        db.restaurante().salvar(RestauranteEntity(cardapioJson = "{estragado"))
        assertEquals(LOJA_PRONTA_CARDAPIO_ESTRAGADO, recusa())
    }

    @Test fun `a copia completa continua restaurando igual e nao pede conferencia`() = runBlocking {
        montarCasa()
        db.dao().saveClient(ClientEntity("cli-9", "Marina Prado", "(34) 99333-4444"))
        val copia = LocalDataTransfer(db).exportJson()
        assertFalse(copia.contains(LocalDataTransfer.CAMPO_LOJA_PRONTA))
        val outro = banco()
        LocalDataTransfer(outro, context = context).restoreJson(copia)
        assertEquals(db.restaurante().casa(), outro.restaurante().casa())
        assertEquals(db.store().settings(), outro.store().settings())
        assertEquals(db.store().neighborhoods(), outro.store().neighborhoods())
        assertEquals(db.dao().client("cli-9"), outro.dao().client("cli-9"))
        assertFalse(ConferenciaDaLoja(context).pendente())

        // E a conferência que tinha ficado de outra loja sai junto com ela.
        ConferenciaDaLoja(context).gravar(listOf(PassoDaConferencia.PIX))
        LocalDataTransfer(outro, context = context).restoreJson(copia)
        assertFalse(ConferenciaDaLoja(context).pendente())
    }

    @Test fun `se a troca falha no meio a conferencia volta a ser a de antes`() = runBlocking {
        montarCasa()
        val validado = LocalDataTransfer(db).validateBackupStream(gerarLojaPronta(db, comPix = false).byteInputStream())
        assertTrue(validado.lojaPronta)
        val falhou = runCatching {
            LocalDataTransfer(db, context = context).restoreValidated(validado, beforeTransactionCommit = { error("disco") })
        }
        assertTrue(falhou.isFailure)
        assertFalse(ConferenciaDaLoja(context).pendente())
        assertEquals(PIX, db.store().settings()!!.pixKey)
    }

    @Test fun `o resumo sai do arquivo com os textos do desenho`() = runBlocking {
        montarCasa()
        val validado = LocalDataTransfer(db).validateBackupStream(gerarLojaPronta(db, comPix = false).byteInputStream())
        val resumo = resumoDaLoja(validado, LocalDate.of(2026, 12, 30))!!
        assertEquals("Cantina da Vila", resumo.nome)
        assertTrue(resumo.horario, resumo.horario.contains("Segunda a sábado, 10:00 às 14:30"))
        assertEquals("Centro, Jardim América e resto da cidade", resumo.entrega)
        assertEquals("Dinheiro, cartão e Pix", resumo.pagamento)
        assertEquals("(34) 90000-0000", resumo.cozinha)
        assertEquals(resumo.precos.size, resumo.itens)
        assertTrue(resumo.itens > 0)
        assertNull(resumo.pessoas)

        db.dao().saveClient(ClientEntity("cli-9", "Marina Prado", ""))
        val completa = LocalDataTransfer(db).validateBackupStream(LocalDataTransfer(db).exportJson().byteInputStream())
        assertFalse(completa.lojaPronta)
        assertEquals("1 cliente, 0 pedidos", resumoDaLoja(completa)!!.pessoas)
    }

    @Test fun `o nome do arquivo sai so com letras e numeros`() {
        assertEquals("Loja pronta - Cantina da Vila.json", nomeDoArquivo("Cantina da Vila"))
        assertEquals("Loja pronta - a b.json", nomeDoArquivo("../a/b"))
        assertEquals("Loja pronta.json", nomeDoArquivo(" / "))
    }

    // ---- Receber

    private fun chega(conteudo: String): Intent {
        val uri = Uri.parse("content://com.whatsapp.teste/item/${UUID.randomUUID()}")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { conteudo.byteInputStream() }
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")
    }

    private fun LojaProntaFluxo.assentar(): TelaDaLoja {
        val ate = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        do {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        } while (ocupado && System.nanoTime() < ate)
        assertFalse("não terminou", ocupado)
        return tela
    }

    @Test fun `em celular vazio mostra o resumo sem gravar e so grava no sim`() = runBlocking {
        montarCasa()
        val arquivo = gerarLojaPronta(db, comPix = false)
        val vazio = banco()
        val fluxo = LojaProntaFluxo(context, vazio)
        fluxo.iniciar(chega(arquivo), recriada = false)
        val resumo = fluxo.assentar()
        assertTrue("$resumo", resumo is TelaDaLoja.Resumo)
        assertTrue(casaVazia(context, vazio))
        assertFalse(ConferenciaDaLoja(context).pendente())

        fluxo.eOMeu()
        assertEquals(TelaDaLoja.Conferir(PassoDaConferencia.HORARIO), fluxo.assentar())
        assertEquals("Cantina da Vila", vazio.store().settings()!!.storeName)
        assertEquals(PassoDaConferencia.entries, ConferenciaDaLoja(context).faltam())
        assertFalse("o arquivo ficou no celular", ArquivoRecebido(context, "recebida.json").arquivo.exists())

        // O app morreu no meio: a mesma tela refeita volta à conferência, e não ao arquivo.
        val refeita = LojaProntaFluxo(context, vazio)
        refeita.iniciar(chega(arquivo), recriada = true)
        assertEquals(TelaDaLoja.Conferir(PassoDaConferencia.HORARIO), refeita.assentar())
    }

    @Test fun `casa em uso nao passa pela entrada nova nem com copia completa`() = runBlocking {
        montarCasa()
        val pronta = gerarLojaPronta(db, comPix = true)
        val completa = LocalDataTransfer(db).exportJson()
        val emUso = banco()
        emUso.dao().saveClient(ClientEntity("cli-1", "Bruno Lima", "(34) 99111-2222"))
        for (arquivo in listOf(pronta, completa)) {
            val fluxo = LojaProntaFluxo(context, emUso)
            fluxo.iniciar(chega(arquivo), recriada = false)
            assertEquals(TelaDaLoja.JaTemLoja, fluxo.assentar())
            assertFalse(ArquivoRecebido(context, "recebida.json").arquivo.exists())
        }
        assertNull(emUso.restaurante().casa())
        assertNull(emUso.store().settings())
        assertNotNull(emUso.dao().client("cli-1"))
    }

    private fun prefs(nome: String) = context.getSharedPreferences(nome, Context.MODE_PRIVATE)

    /** Tudo o que a casa tem gravado, tabela por tabela. */
    private fun retrato(de: AppDatabase): Map<String, String> {
        val banco = de.openHelper.writableDatabase
        val tabelas = banco.query("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        return tabelas.associateWith { t ->
            banco.query("SELECT * FROM `$t`").use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).map { c.getString(it) }) } }.toString()
        }
    }

    @Test fun `arquivo recebido em celular em uso nao muda uma linha e o robo continua ligado`() = runBlocking {
        montarCasa()
        db.dao().saveClient(ClientEntity("cli-9", "Marina Prado", "(34) 99333-4444"))
        val arquivo = gerarLojaPronta(db, comPix = true)
        prontoParaLigar()
        assertTrue(ligarRoboDetalhado(context, db).ligou)
        val casaAntes = retrato(db)
        val roboAntes = prefs("messaging_safety").all.toMap()

        val fluxo = LojaProntaFluxo(context, db)
        fluxo.iniciar(chega(arquivo), recriada = false)
        assertEquals(TelaDaLoja.JaTemLoja, fluxo.assentar())
        // Nem com o arquivo já copiado e o "Sim" tocado: a segunda checagem é a do banco, já com a porta da manutenção fechada.
        ArquivoRecebido(context, RECEBIDA).arquivo.apply { parentFile?.mkdirs() }.writeText(arquivo)
        fluxo.eOMeu()
        assertEquals(TelaDaLoja.JaTemLoja, fluxo.assentar())

        assertEquals(casaAntes, retrato(db))
        assertFalse("o robô parou", MessagingSettings(context).paused)
        assertEquals(roboAntes, prefs("messaging_safety").all.toMap())
        assertFalse(ConferenciaDaLoja(context).pendente())
    }

    @Test fun `quem so atualiza o aplicativo continua com o robo ligado e sem pergunta`() = runBlocking {
        montarCasa()
        prontoParaLigar()
        MessagingSettings(context).paused = false
        // Quem vem da versão de antes não tem nenhuma marca da loja pronta.
        assertTrue(prefs("loja_pronta").all.isEmpty())
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(MessagingSettings(context).paused)
        assertNull(LojaProntaActivity.aoAbrirOApp(context, db))
        // E desligar e ligar de novo segue sem conferência.
        desligarRobo(context)
        assertTrue(ligarRoboDetalhado(context, db).ligou)
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
    }

    @Test fun `a trava fica no disco vale depois de reiniciar e em todas as chaves do robo`() = runBlocking {
        montarCasa()
        val outro = banco()
        prontoParaLigar()
        val fluxo = LojaProntaFluxo(context, outro)
        fluxo.iniciar(chega(gerarLojaPronta(db, comPix = false)), recriada = false)
        assertTrue(fluxo.assentar() is TelaDaLoja.Resumo)
        fluxo.eOMeu()
        fluxo.assentar()
        val noDisco = sharedPrefsDiskText(prefs("loja_pronta"))
        for (passo in PassoDaConferencia.entries) assertTrue("$passo só na memória", noDisco.contains(passo.name))

        // O celular reinicia e o passo a passo é refeito: nada disso liga o robô.
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("reiniciar ligou o robô", MessagingSettings(context).paused)
        prontoParaLigar(pausar = false)
        // A chave de Instalação e Clientes, e a do guia "Ligar o robô".
        assertEquals(CONFIRA_A_LOJA_ANTES, ligarRobo(context, outro).mensagem)
        assertFalse(ligarRoboDetalhado(context, outro).ligou)
        assertTrue(MessagingSettings(context).paused)
        assertNotNull(LojaProntaActivity.aoAbrirOApp(context, outro))
    }

    /** Pausa pelo limite por hora já vencida: a próxima leitura religa o robô sozinha, sem passar por [ligarRoboDetalhado]. */
    private fun pausaPorLimiteVencida() {
        prefs("messaging_safety").edit().putBoolean("operational", true).putBoolean("paused", true)
            .putBoolean("op_hourly_limit_paused", true).putLong("op_hourly_limit_resume_at", System.currentTimeMillis() - 60_000).commit()
    }

    @Test fun `a retomada automatica nao liga o robo de quem ainda nao conferiu a loja`() = runBlocking {
        montarCasa()
        val arquivo = gerarLojaPronta(db, comPix = true)
        // Controle: sem abrir a loja, este mesmo estado religa sozinho.
        pausaPorLimiteVencida()
        assertFalse("o controle não religou: o teste não mede nada", MessagingSettings(context).paused)

        val outro = banco()
        pausaPorLimiteVencida()
        val fluxo = LojaProntaFluxo(context, outro)
        fluxo.iniciar(chega(arquivo), recriada = false)
        assertTrue(fluxo.assentar() is TelaDaLoja.Resumo)
        fluxo.eOMeu()
        fluxo.assentar()
        assertTrue(ConferenciaDaLoja(context).pendente())
        // Sem `prontoParaLigar` antes de olhar: marcar o robô como configurado já o pausa e apaga a marca do limite.
        assertTrue("a retomada automática ligou o robô", MessagingSettings(context).paused)
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("a retomada automática ligou o robô", MessagingSettings(context).paused)
    }

    /** O app morre depois de pausar para trocar a loja e antes de limpar as preferências: a retomada do limite também não volta. */
    @Test fun `troca interrompida no meio nao deixa a retomada automatica para tras`() {
        pausaPorLimiteVencida()
        MessagingSettings(context).pauseForMaintenance()
        assertTrue(MessagingSettings(context).paused)
        assertTrue(MessagingSettings(context).pausedAsStored)
    }

    /**
     * Porta nova que solte o robô sem passar por [ligarRoboDetalhado] cai aqui. `MessagingSettings` é a volta sozinha do limite por hora, que
     * tem teste próprio acima.
     */
    @Test fun `so uma linha do aplicativo liga o robo pela mao da dona`() {
        val fontes = java.io.File("src/main/java").takeIf { it.isDirectory } ?: java.io.File("android-app/src/main/java")
        val ligar = Regex(
            """setPausedByOwner\([^)]*false|setPausedFromOwner\(false|(?<![\w"])paused\s*=\s*false(?!\s*[,)])|putBoolean\(\s*"paused",\s*false""",
        )
        for (porta in listOf("apply { paused = false }", "settings.paused = false", "it.putBoolean(\"paused\", false)")) {
            assertTrue("a busca não enxerga $porta", ligar.containsMatchIn(porta))
        }
        val onde = fontes.walk().filter { it.extension == "kt" }.flatMap { arq ->
            arq.readLines().filterNot { linha -> listOf("*", "//", "/*").any { linha.trim().startsWith(it) } }.filter { ligar.containsMatchIn(it) }.map { arq.name }
        }.toList()
        assertEquals(listOf("MessagingSettings.kt", "RobotToggle.kt"), onde.sorted())
    }

    @Test fun `cliente que chega entre o resumo e o sim barra a troca`() = runBlocking {
        montarCasa()
        val vazio = banco()
        val fluxo = LojaProntaFluxo(context, vazio)
        fluxo.iniciar(chega(gerarLojaPronta(db, comPix = false)), recriada = false)
        assertTrue(fluxo.assentar() is TelaDaLoja.Resumo)
        vazio.dao().saveClient(ClientEntity("cli-1", "Bruno Lima", "(34) 99111-2222"))
        fluxo.eOMeu()
        assertEquals(TelaDaLoja.JaTemLoja, fluxo.assentar())
        assertNotNull(vazio.dao().client("cli-1"))
        assertNull(vazio.restaurante().casa())
        assertFalse(ConferenciaDaLoja(context).pendente())
    }

    @Test fun `arquivo que nao e do Rango ou aponta para dentro do app nao abre`() = runBlocking {
        val vazio = banco()
        val deDentro = Intent(Intent.ACTION_VIEW).setData(Uri.fromFile(context.getDatabasePath(AppDatabase.DATABASE_NAME)))
        val proprio = Intent(Intent.ACTION_VIEW).setData(Uri.parse("content://${context.packageName}.arquivos/loja/x.json"))
        for (intent in listOf(chega("oi"), chega("{}"), chega(""), chega("""{"application":"Outro"}"""), deDentro, proprio, Intent(Intent.ACTION_SEND))) {
            val fluxo = LojaProntaFluxo(context, vazio)
            fluxo.iniciar(intent, recriada = false)
            assertEquals("$intent", TelaDaLoja.NaoAbriu(ARQUIVO_NAO_ABRIU), fluxo.assentar())
        }
        assertTrue(casaVazia(context, vazio))
    }

    /** Um disco cheio: a memória muda e a gravação responde que não deu, como o Android faz. */
    private class DiscoCheio(base: Context) : android.content.ContextWrapper(base) {
        var cheio = false
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
            val real = super.getSharedPreferences(name, mode)
            return object : android.content.SharedPreferences by real {
                override fun edit(): android.content.SharedPreferences.Editor {
                    val editor = real.edit()
                    return object : android.content.SharedPreferences.Editor by editor {
                        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { editor.putStringSet(key, values) }
                        override fun remove(key: String?) = apply { editor.remove(key) }
                        override fun commit(): Boolean = editor.commit().let { it && !cheio }
                    }
                }
            }
        }
    }

    @Test fun `conferencia que nao gravou no disco continua pendente na memoria`() {
        val disco = DiscoCheio(context)
        val conferencia = ConferenciaDaLoja(disco)
        conferencia.gravar(listOf(PassoDaConferencia.PIX))
        disco.cheio = true
        assertTrue(runCatching { conferencia.confirmar(PassoDaConferencia.PIX) }.isFailure)
        assertTrue("o robô ligaria sem a conferência", conferencia.pendente())
        // E a casa que não tinha conferência não ganha uma por causa de uma troca que não aconteceu.
        disco.cheio = false
        conferencia.gravar(emptyList())
        disco.cheio = true
        assertTrue(runCatching { conferencia.gravar(PassoDaConferencia.entries) }.isFailure)
        assertFalse(conferencia.pendente())
    }

    @Test fun `o de hoje e guardado com o robo ja parado e sem guardar nada se troca`() = runBlocking {
        montarCasa()
        val copia = LocalDataTransfer(db).exportJson()
        db.dao().saveClient(ClientEntity("cli-9", "Marina Prado", "(34) 99333-4444"))
        prontoParaLigar()
        assertTrue(ligarRoboDetalhado(context, db).ligou)
        val antes = retrato(db)
        val destino = Uri.parse("content://teste.arquivos/hoje")

        val falhou = runCatching { guardarHojeETrocar(context, db, destino, { copia.byteInputStream() }) { error("cartão cheio") } }
        assertEquals(HOJE_NAO_GUARDADO, falhou.exceptionOrNull()?.message)
        assertEquals(antes, retrato(db))
        assertFalse("o robô não voltou", MessagingSettings(context).paused)

        var guardado = ""
        guardarHojeETrocar(context, db, destino, { copia.byteInputStream() }) {
            assertTrue("um pedido ainda poderia entrar", DataMaintenanceLock.isMaintenanceActive)
            assertTrue(MessagingSettings(context).paused)
            val saida = java.io.ByteArrayOutputStream()
            LocalDataTransfer(db).exportToStream(saida).also { guardado = saida.toString("UTF-8") }
        }
        assertTrue("Marina Prado" in guardado)
        assertNull(db.dao().client("cli-9"))
    }

    private suspend fun casaComRoboLigado(): String {
        montarCasa()
        val copia = LocalDataTransfer(db).exportJson()
        db.dao().saveClient(ClientEntity("cli-9", "Marina Prado", "(34) 99333-4444"))
        prontoParaLigar()
        assertTrue(ligarRoboDetalhado(context, db).ligou)
        return copia
    }

    private suspend fun guardarEm(saida: java.io.ByteArrayOutputStream) = LocalDataTransfer(db).exportToStream(saida)

    private val destinoDeHoje = Uri.parse("content://teste.arquivos/hoje")

    @Test fun `o de hoje que nao cabe inteiro na copia impede a troca e o robo fica como estava`() = runBlocking {
        val copia = casaComRoboLigado()
        val antes = retrato(db)
        val casos = listOf<Pair<String, (LocalDataTransfer.ExportSummary) -> LocalDataTransfer.ExportSummary>>(
            // Os pedidos encerrados mais velhos ficaram de fora do arquivo, que ainda assim abre.
            PEDIDOS_ANTIGOS_NAO_CABEM to { it.copy(supportsRestore = true, ordersFromEpochMs = 1_700_000_000_000L) },
            HOJE_GRANDE_DEMAIS to { it.copy(supportsRestore = false) },
        )
        for (parado in listOf(false, true)) {
            if (parado) desligarRobo(context)
            for ((texto, mudar) in casos) {
                val falhou = runCatching {
                    guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() }) { mudar(guardarEm(java.io.ByteArrayOutputStream())) }
                }
                assertEquals(texto, falhou.exceptionOrNull()?.message)
                assertEquals(antes, retrato(db))
                assertEquals("o robô não ficou como estava: $texto", parado, MessagingSettings(context).paused)
            }
        }
    }

    @Test fun `faltar memoria ao guardar o de hoje nao deixa o robo parado`() = runBlocking {
        val copia = casaComRoboLigado()
        val antes = retrato(db)
        suspend fun confere(trocar: suspend () -> Unit) {
            assertEquals(HOJE_SEM_MEMORIA, runCatching { trocar() }.exceptionOrNull()?.message)
            assertEquals(antes, retrato(db))
            assertFalse(MessagingSettings(context).paused)
        }
        confere { guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() }) { throw OutOfMemoryError("teste") } }
        // E ao comparar o destino com a cópia, antes de guardar.
        shadowOf(context.contentResolver).registerInputStreamSupplier(destinoDeHoje) { throw OutOfMemoryError("teste") }
        confere { guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() }) }
    }

    @Test fun `com a gravacao de verdade o de hoje fica no arquivo escolhido e a copia entra`() = runBlocking {
        val copia = casaComRoboLigado()
        val saida = java.io.ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(destinoDeHoje) { saida }
        guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() })
        assertNull(db.dao().client("cli-9"))
        // O arquivo guardado abre e devolve o de hoje.
        LocalDataTransfer(db, context = context).restoreJson(saida.toString("UTF-8"))
        assertEquals("Marina Prado", db.dao().client("cli-9")?.name)
    }

    @Test fun `com a gravacao de verdade o destino que falha nao apaga nada`() = runBlocking {
        val copia = casaComRoboLigado()
        val antes = retrato(db)
        shadowOf(context.contentResolver).registerOutputStreamSupplier(destinoDeHoje) {
            object : java.io.OutputStream() {
                override fun write(b: Int): Unit = throw java.io.IOException("cartão cheio")
            }
        }
        val falhou = runCatching { guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() }) }
        assertEquals(HOJE_NAO_GUARDADO, falhou.exceptionOrNull()?.message)
        assertEquals(antes, retrato(db))
        assertFalse(MessagingSettings(context).paused)
    }

    @Test fun `guardar o de hoje por cima da propria copia e recusado antes de escrever`() = runBlocking {
        val copia = casaComRoboLigado()
        val antes = retrato(db)
        // Outro endereço, o mesmo arquivo.
        shadowOf(context.contentResolver).registerInputStreamSupplier(destinoDeHoje) { copia.byteInputStream() }
        var escreveu = false
        val falhou = runCatching {
            guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() }) {
                escreveu = true
                guardarEm(java.io.ByteArrayOutputStream())
            }
        }
        assertEquals(DESTINO_E_A_COPIA, falhou.exceptionOrNull()?.message)
        assertFalse(escreveu)
        assertEquals(antes, retrato(db))
        assertFalse(MessagingSettings(context).paused)
    }

    @Test fun `destino com o endereco da copia e recusado mesmo sem se deixar ler e destino novo vazio funciona`() = runBlocking {
        val copia = casaComRoboLigado()
        val antes = retrato(db)
        shadowOf(context.contentResolver).registerInputStreamSupplier(destinoDeHoje) { throw SecurityException("sem leitura") }
        var escreveu = false
        val falhou = runCatching {
            guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() }, copiaEm = destinoDeHoje) {
                escreveu = true
                guardarEm(java.io.ByteArrayOutputStream())
            }
        }
        assertEquals(DESTINO_E_A_COPIA, falhou.exceptionOrNull()?.message)
        assertFalse(escreveu)
        assertEquals(antes, retrato(db))
        assertFalse(MessagingSettings(context).paused)

        val novo = Uri.parse("content://teste.arquivos/novo")
        shadowOf(context.contentResolver).registerInputStreamSupplier(novo) { ByteArray(0).inputStream() }
        val saida = java.io.ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(novo) { saida }
        guardarHojeETrocar(context, db, novo, { copia.byteInputStream() }, copiaEm = destinoDeHoje)
        assertTrue("Marina Prado" in saida.toString("UTF-8"))
        assertNull(db.dao().client("cli-9"))
    }

    @Test fun `app morto antes de a loja entrar volta para o comeco e nao para uma conferencia em branco`() = runBlocking {
        ConferenciaDaLoja(context).gravar(PassoDaConferencia.entries)
        // Com a loja entrando neste instante, a conferência não se perde.
        DataMaintenanceLock.withMaintenance {
            CoroutineScope(Dispatchers.IO).launch { esquecerConferenciaSemLoja(context, db) }.join()
        }
        assertTrue(ConferenciaDaLoja(context).pendente())

        val fluxo = LojaProntaFluxo(context, db)
        fluxo.iniciar(Intent(), recriada = false)
        assertEquals(TelaDaLoja.Comeco, fluxo.assentar())
        assertFalse(ConferenciaDaLoja(context).pendente())

        // Quem já disse que vai cadastrar à mão também não é levado para a conferência ao abrir o app.
        ConferenciaDaLoja(context).gravar(PassoDaConferencia.entries)
        ConferenciaDaLoja(context).vaiCadastrar = true
        assertNull(LojaProntaActivity.aoAbrirOApp(context, db))
        assertFalse(ConferenciaDaLoja(context).pendente())

        // Com a loja gravada, a conferência continua valendo.
        montarCasa()
        ConferenciaDaLoja(context).gravar(PassoDaConferencia.entries)
        assertNotNull(LojaProntaActivity.aoAbrirOApp(context, db))
        assertTrue(ConferenciaDaLoja(context).pendente())
    }

    @Test fun `copia pela metade de um app morto e apagada e a que esta sendo escrita fica`() = runBlocking {
        montarCasa()
        fun sobra() = java.io.File.createTempFile("barber-flow-export-", ".json.tmp", context.cacheDir).apply { writeText("Marina Prado") }
        val antiga = sobra()
        esquecerQueLimpouAsSobras()
        limparSobrasDaLoja(context)
        assertFalse(antiga.exists())

        val outra = sobra()
        exportBackupToUri(
            context,
            db,
            destinoDeHoje,
            // Aqui o temporário está pronto e fechado: no Windows, um arquivo aberto não se apagaria nem sem a proteção.
            openOutputStream = { _, _ ->
                apagarArquivosDaLoja(context)
                assertFalse(outra.exists())
                assertEquals("a cópia em andamento foi apagada", 1, context.cacheDir.listFiles().orEmpty().count { it.name.endsWith(".json.tmp") })
                java.io.ByteArrayOutputStream()
            },
        )
        assertEquals(0, context.cacheDir.listFiles().orEmpty().count { it.name.endsWith(".json.tmp") })
    }

    @Test fun `o endereco e o telefone da cozinha que vao no arquivo aparecem antes do sim`() = runBlocking {
        montarCasa()
        val copia = LocalDataTransfer(db).validateBackupStream(gerarLojaPronta(db, comPix = false).byteInputStream())
        val resumo = resumoDaLoja(copia)!!
        assertEquals("Rua das Flores, 10", resumo.endereco)
        assertEquals("(34) 90000-0000", resumo.cozinha)
    }

    @Test fun `disco cheio no meio da troca desfaz tudo e o robo volta`() = runBlocking {
        val copia = casaComRoboLigado()
        // O banco recusa a gravação já depois de ter apagado as tabelas, dentro da mesma transação.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER cheio BEFORE INSERT ON store_settings BEGIN SELECT RAISE(ABORT, 'disco cheio'); END",
        )
        val antes = retrato(db)
        val falhou = runCatching {
            guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() }) { guardarEm(java.io.ByteArrayOutputStream()) }
        }
        assertTrue("a troca não falhou: o teste não mede nada", falhou.isFailure)
        assertEquals(antes, retrato(db))
        assertFalse(MessagingSettings(context).paused)
    }

    @Test fun `pedido que ja estava chegando entra na copia de hoje e o seguinte nao entra calado`() = runBlocking {
        val copia = casaComRoboLigado()
        val gravando = CompletableDeferred<Unit>()
        val solta = CompletableDeferred<Unit>()
        val chegando = launch(Dispatchers.IO) {
            DataMaintenanceLock.withProcessingIfIdle {
                gravando.complete(Unit)
                solta.await()
                db.dao().saveClient(ClientEntity("cli-10", "Otávio Reis", "(34) 99555-6666"))
            }
        }
        gravando.await()
        val saida = java.io.ByteArrayOutputStream()
        var entrouNoMeio: Unit? = Unit
        val troca = launch(Dispatchers.IO) {
            guardarHojeETrocar(context, db, destinoDeHoje, { copia.byteInputStream() }) {
                // Em outra corrotina, como o robô: com a manutenção fechada a mensagem é recusada, não gravada para sumir em seguida.
                val resumo = guardarEm(saida)
                CoroutineScope(Dispatchers.IO).launch {
                    entrouNoMeio = DataMaintenanceLock.withProcessingIfIdle { }
                }.join()
                resumo
            }
        }
        while (!DataMaintenanceLock.isMaintenanceActive) delay(5)
        solta.complete(Unit)
        chegando.join()
        troca.join()
        assertTrue("o pedido que chegava não foi guardado", "Otávio Reis" in saida.toString("UTF-8"))
        assertNull("uma mensagem entrou entre guardar e trocar", entrouNoMeio)
        assertNull(db.dao().client("cli-10"))
    }

    @Test fun `app morto antes de gravar a troca deixa a casa inteira e avisa uma vez que o robo parou`() = runBlocking {
        casaComRoboLigado()
        AvisoLimpezaPosDano.limpar(context)
        // Sem troca nenhuma, abrir o app não avisa nada nem mexe no robô.
        avisarTrocaInterrompida(context, db)
        assertNull(AvisoLimpezaPosDano.ler(context))
        assertFalse(MessagingSettings(context).paused)

        val antes = retrato(db)
        MessagingSettings(context).pauseForMaintenance() // o processo morre aqui, com o de hoje sendo guardado
        reconciliarLimpezaPendenteCopia(context, db)
        avisarTrocaInterrompida(context, db)
        assertEquals(antes, retrato(db))
        assertEquals(TROCA_INTERROMPIDA, AvisoLimpezaPosDano.ler(context))
        assertTrue(MessagingSettings(context).paused)
        AvisoLimpezaPosDano.limpar(context)
        avisarTrocaInterrompida(context, db)
        assertNull("o aviso se repetiu", AvisoLimpezaPosDano.ler(context))
        assertTrue(ligarRoboDetalhado(context, db).ligou)
    }

    @Test fun `app morto logo depois de gravar a troca termina a limpeza ao abrir`() = runBlocking {
        val copia = casaComRoboLigado()
        AvisoLimpezaPosDano.limpar(context)
        val transfer = LocalDataTransfer(db, context = context)
        MessagingSettings(context).pauseForMaintenance()
        // A troca gravada, com a marca na mesma transação; o processo morre antes de limpar as preferências.
        transfer.restoreValidated(
            transfer.validateBackupStream(copia.byteInputStream()),
            beforeTransactionCommit = { CopiaLimpezaPendente.gravarSentinela(db, CopiaLimpezaPendente.SENTINELA_RESTORE) },
        )
        assertTrue(reconciliarLimpezaPendenteCopia(context, db))
        avisarTrocaInterrompida(context, db)
        assertNull("a cliente que não estava na cópia ficou", db.dao().client("cli-9"))
        assertTrue(MessagingSettings(context).paused)
        assertFalse(MessagingSettings(context).hasMaintenancePauseMarker)
        assertFalse("a troca foi feita: dizer que nada mudou seria mentira", AvisoLimpezaPosDano.ler(context) == TROCA_INTERROMPIDA)
        AvisoLimpezaPosDano.limpar(context)
        Unit
    }

    @Test fun `reabrir pelos recentes nao repete o arquivo antigo`() = runBlocking {
        montarCasa()
        val arquivo = gerarLojaPronta(db, comPix = false)
        val emUso = LojaProntaFluxo(context, db)
        emUso.iniciar(chega(arquivo).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY), recriada = false)
        assertEquals(TelaDaLoja.Sair(Saida.APP), emUso.assentar())
        // Com a conferência pela metade, volta para ela.
        ConferenciaDaLoja(context).gravar(listOf(PassoDaConferencia.PIX))
        val noMeio = LojaProntaFluxo(context, db)
        noMeio.iniciar(chega(arquivo).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY), recriada = false)
        assertEquals(TelaDaLoja.Conferir(PassoDaConferencia.PIX), noMeio.assentar())
    }

    @Test fun `arquivo escolhido com a tela ainda ocupada abre em seguida`() = runBlocking {
        montarCasa()
        val arquivo = requireNotNull(chega(gerarLojaPronta(db, comPix = false)).data)
        val fluxo = LojaProntaFluxo(context, banco())
        fluxo.iniciar(null, recriada = true)
        assertTrue("o teste precisa pegar a tela ocupada", fluxo.ocupado)
        fluxo.abrir(arquivo)
        assertTrue(fluxo.assentar() is TelaDaLoja.Resumo)
    }

    @Test fun `gravacao que falha no giro chega a folha refeita`() = runBlocking {
        val fluxo = LojaProntaFluxo(context, banco())
        val falhas = fluxo.execucao.failureSeq
        fluxo.salvar { error("disco") }
        fluxo.assentar()
        assertEquals(falhas + 1, fluxo.execucao.failureSeq)
        assertEquals("Não foi possível salvar. Seus dados anteriores foram preservados.", fluxo.execucao.claimFailure())
        val gravadas = fluxo.execucao.commitSeq
        fluxo.salvar { }
        fluxo.assentar()
        assertEquals(gravadas + 1, fluxo.execucao.commitSeq)
        assertFalse(fluxo.execucao.busy)
    }

    @Test fun `app morto no meio nao deixa copia com clientes no celular`() = runBlocking {
        val pasta = java.io.File(context.cacheDir, "loja-recebida").apply { mkdirs() }
        for (nome in listOf(RECEBIDA, COPIA_EM_USO, COPIA_ESCOLHIDA)) java.io.File(pasta, nome).writeText("Marina Prado")
        esquecerQueLimpouAsSobras()
        // Abrir o app sem troca em andamento.
        CopiaEscolhida(context, db).apagar()
        assertEquals(emptyList<String>(), sobras())
    }

    @Test fun `a copia conferida na tela e a mesma da troca ate com o app morto no meio`() = runBlocking {
        montarCasa()
        val completa = LocalDataTransfer(db).exportJson()
        var conteudo = completa
        val uri = Uri.parse("content://teste.arquivos/copia")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { conteudo.byteInputStream() }
        CopiaEscolhida(context, db).preparar(uri, ZoneId.of("America/Sao_Paulo"))
        // Processo novo: o arquivo de fora mudou ou já não se deixa ler.
        esquecerQueLimpouAsSobras()
        conteudo = "outra coisa"
        val depois = CopiaEscolhida(context, db)
        depois.preparar(uri, ZoneId.of("America/Sao_Paulo"))
        // Confirmou: a tela fecha antes de a troca começar.
        depois.reservar(uri)
        depois.apagar()
        assertEquals(completa, depois.usar(uri) { abrir -> abrir().use { it.readBytes().decodeToString() } })
        assertEquals(emptyList<String>(), sobras())
    }

    private fun sobras() = java.io.File(context.cacheDir, "loja-recebida").walk().filter { it.isFile }.map { it.name }.toList()

    @Test fun `a copia escolhida e lida uma vez e nunca fica no celular`() = runBlocking {
        montarCasa()
        db.dao().saveClient(ClientEntity("cli-9", "Marina Prado", "(34) 99333-4444"))
        val completa = LocalDataTransfer(db).exportJson()
        var conteudo = completa
        val uri = Uri.parse("content://teste.arquivos/copia")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { conteudo.byteInputStream() }
        val escolhida = CopiaEscolhida(context, db)

        val troca = escolhida.preparar(uri, ZoneId.of("America/Sao_Paulo"))
        assertEquals(troca.hoje, troca.copia)
        assertFalse(troca.celularVazio)
        // Guardar o de hoje por cima do próprio arquivo não muda o que vai ser restaurado, e fechar a tela no meio não o apaga.
        conteudo = "outra coisa"
        val usada = escolhida.usar(uri) { abrir ->
            escolhida.apagar()
            abrir().use { it.readBytes().decodeToString() }
        }
        assertEquals(completa, usada)
        assertEquals(emptyList<String>(), sobras())

        // Recusada, cancelada ou com a troca falhando: nada fica.
        assertTrue(runCatching { escolhida.preparar(uri, ZoneId.of("America/Sao_Paulo")) }.isFailure)
        assertEquals(emptyList<String>(), sobras())
        conteudo = completa
        assertTrue(runCatching { escolhida.usar(uri) { error("disco") } }.isFailure)
        assertEquals(emptyList<String>(), sobras())
        escolhida.preparar(uri, ZoneId.of("America/Sao_Paulo"))
        assertTrue(COPIA_ESCOLHIDA in sobras())
        escolhida.apagar()
        assertEquals(emptyList<String>(), sobras())

        escolhida.preparar(uri, ZoneId.of("America/Sao_Paulo"))
        LocalDataTransfer(db, context = context).erase(context)
        assertEquals("apagar os dados leva a cópia junto", emptyList<String>(), sobras())
    }

    @Test fun `o toque no arquivo dentro do WhatsApp acha o Rango`() {
        for (tipo in listOf("application/json", "application/octet-stream", "text/json")) {
            val ver = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.whatsapp.provider.media/item/1"), tipo)
            val mandar = Intent(Intent.ACTION_SEND).setType(tipo)
            for (intent in listOf(ver, mandar)) {
                val quem = context.packageManager.queryIntentActivities(intent.setPackage(context.packageName), 0).map { it.activityInfo.name }
                assertEquals("$intent", listOf(LojaProntaActivity::class.java.name), quem)
            }
        }
        val foto = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/1"), "image/jpeg").setPackage(context.packageName)
        assertTrue(context.packageManager.queryIntentActivities(foto, 0).isEmpty())
    }

    @Test fun `a primeira abertura pergunta do arquivo so em celular vazio e so ate a pessoa escolher`() = runBlocking {
        val vazio = banco()
        assertNotNull(LojaProntaActivity.aoAbrirOApp(context, vazio))
        ConferenciaDaLoja(context).vaiCadastrar = true
        assertNull(LojaProntaActivity.aoAbrirOApp(context, vazio))
        montarCasa()
        ConferenciaDaLoja(context).vaiCadastrar = false
        assertNull(LojaProntaActivity.aoAbrirOApp(context, db))
        ConferenciaDaLoja(context).gravar(listOf(PassoDaConferencia.PIX))
        assertNotNull(LojaProntaActivity.aoAbrirOApp(context, db))
    }

    /** [pausar] `false`: não toca na pausa, para o teste ver se o app a manteve. */
    private fun prontoParaLigar(pausar: Boolean = true) {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
        )
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                applicationInfo = ApplicationInfo().apply { packageName = WHATSAPP_BUSINESS_PACKAGE }
            },
        )
        MessagingSettings(context).apply {
            operationalEnabled = true
            setListenerConnected(true)
            if (pausar) paused = true
        }
    }

    private companion object {
        const val PIX = "+5534900000000"
        const val NUMERO_MARCADO = 7_345_128L
        /** As tabelas que podem ir. Tabela nova cai no teste de vazamento até alguém decidir que é da loja. */
        val DA_LOJA = setOf(
            "neighborhoods", "store_settings", "store_hours", "restaurante", "bot_settings", "conversation_preferences",
        )
    }
}
