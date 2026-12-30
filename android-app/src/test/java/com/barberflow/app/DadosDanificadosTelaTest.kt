package com.barberflow.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteAccessPermException
import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.AppMigrations
import com.barberflow.app.data.BancoDanificado
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.messaging.BrokenDisk
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.seedAdegaCatalog
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.theme.BarberTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import java.util.Collections
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class DadosDanificadosTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = requireNotNull(conteudo)
        setContent { BarberTheme { content() } }
    }

    companion object {
        var conteudo: (@Composable () -> Unit)? = null
    }
}

/** A tela que toma o lugar do app quando o arquivo se danifica, e as duas únicas saídas dela. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class DadosDanificadosTelaTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val principal: File get() = context.getDatabasePath(AppDatabase.DATABASE_NAME)
    private val marca get() = context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE)
    private var controller: ActivityController<DadosDanificadosTestActivity>? = null
    private var bancoAvulso: AppDatabase? = null

    /** Uma entrada por reabertura pedida: se a marca ainda estava no disco naquele momento. */
    private val reaberturas = Collections.synchronizedList(mutableListOf<Boolean>())

    @Before fun preparar() {
        limparEstado()
        // Sem isto a barra de progresso anima sem fim e o relógio do Robolectric não devolve o controle com um trabalho em curso.
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        reaberturas.clear()
        BancoDanificado.reabrirApp = { reaberturas += marca.contains("arquivo") }
        context.getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().putBoolean("completed", true).commit()
    }

    @After fun encerrar() {
        destruirTela()
        DadosDanificadosTestActivity.conteudo = null
        limparEstado()
    }

    private fun destruirTela() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        controller = null
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun limparEstado() {
        bancoAvulso?.close()
        bancoAvulso = null
        AppDatabase.closeForTest()
        BancoDanificado.resetForTest()
        EstadoSaidaDoDano.limpar()
        marca.edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        principal.parentFile?.listFiles { f -> f.name.startsWith("${AppDatabase.DATABASE_NAME}.danificado-") }
            .orEmpty().forEach { it.deleteRecursively() }
        context.deleteDatabase(AppDatabase.DATABASE_NAME)
    }

    private fun abrir() = AppDatabase.open(context)

    private fun semear(): Unit = runBlocking {
        val db = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(*AppMigrations.ALL).build()
        try {
            seedAdegaCatalog(db)
            db.dao().saveClient(ClientEntity("antigo", "Bruno Lima", "(34) 99333-4444"))
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        } finally {
            db.close()
        }
    }

    private fun estragarCabecalho(): ByteArray {
        val bytes = principal.readBytes()
        val lixo = "ISTO-NAO-E-UM-BANCO ".toByteArray()
        for (i in 0 until 100) bytes[i] = lixo[i % lixo.size]
        principal.writeBytes(bytes)
        return bytes
    }

    /** Dano novo com o app no ar: o mesmo ponto que o SQLite chama ao achar o defeito numa conexão aberta. */
    private fun danificarDeNovo(db: AppDatabase) = BancoDanificado.guardar(context, db.openHelper.writableDatabase)

    private fun appInteiroComDano(): Pair<AppDatabase, DadosDanificadosTestActivity> {
        semear()
        estragarCabecalho()
        val db = abrir()
        val tela = montar { OperationalApp(db) }.also { it.mostra(TITULO_DADOS_DANIFICADOS) }
        return db to tela
    }

    private fun montar(content: @Composable () -> Unit): DadosDanificadosTestActivity {
        DadosDanificadosTestActivity.conteudo = content
        val started = Robolectric.buildActivity(DadosDanificadosTestActivity::class.java).setup()
        controller = started
        assentar()
        return started.get()
    }

    private fun assentar() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            medir()
        }
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun medir() {
        raizes().forEach { it.measureAndLayoutForTest() }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun raizes(): List<RootForTest> {
        val activity = controller?.get() ?: return emptyList()
        val janelas = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return janelas.filter { it.isAttachedToWindow }.mapNotNull { achar(it) }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun achar(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) achar(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun SemanticsNode.arvore(): Sequence<SemanticsNode> = sequence {
        yield(this@arvore)
        children.forEach { yieldAll(it.arvore()) }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun nos(): List<SemanticsNode> = raizes().flatMap { it.semanticsOwner.rootSemanticsNode.arvore().toList() }

    private fun textos(): List<String> =
        nos().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }

    private fun esperar(oQue: () -> String, condicao: () -> Boolean) {
        var tentativas = 0
        while (!condicao() && tentativas++ < 120) {
            Thread.sleep(25)
            assentar()
        }
        assertTrue(oQue(), condicao())
    }

    private fun DadosDanificadosTestActivity.mostra(texto: String) =
        esperar({ "esperava '$texto'; tem: ${textos()}" }) { textos().any { it.contains(texto) } }

    private fun DadosDanificadosTestActivity.tocar(rotulo: String) {
        fun botao() = nos().asReversed().firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.arvore().any { f -> f.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        }
        esperar({ "sem botão '$rotulo'; tem: ${textos()}" }) { botao() != null }
        botao()!!.config[SemanticsActions.OnClick].action!!.invoke()
        assentar()
    }

    private fun DadosDanificadosTestActivity.escolherArquivo(bytes: ByteArray) {
        val uri = Uri.parse("content://teste/copia-${bytes.size}.json")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        tocar("Restaurar uma cópia")
        val pedido = shadowOf(this).nextStartedActivityForResult
        shadowOf(this).receiveResult(pedido.intent, Activity.RESULT_OK, Intent().setData(uri))
        assentar()
    }

    private fun copiaBoa(pix: String = ""): ByteArray = runBlocking {
        val origem = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            origem.dao().saveSettings(BotSettingsEntity())
            seedAdegaCatalog(origem)
            origem.store().upsertSettings(requireNotNull(origem.store().settings()).copy(pixKey = pix))
            origem.dao().saveClient(ClientEntity("da-copia", "Carlos Mendes", "(34) 99111-2222"))
            val saida = ByteArrayOutputStream()
            LocalDataTransfer(origem).exportToStream(saida, context)
            saida.toByteArray()
        } finally {
            origem.close()
        }
    }

    private fun clientes(db: AppDatabase) = runBlocking { db.dao().clients().first().map { it.name } }

    private fun arquivosGuardados() =
        principal.parentFile?.listFiles { f -> f.name.startsWith("${AppDatabase.DATABASE_NAME}.danificado-") }
            .orEmpty().map { it.name }.sorted()

    private fun telaComSaidas(
        db: AppDatabase,
        restaurar: suspend () -> RestoreCompletion = { RestoreCompletion.COMPLETE },
        zerar: suspend () -> RestoreCompletion = { RestoreCompletion.COMPLETE },
    ) = montar {
        val dano by remember { BancoDanificado.observar(context) }.collectAsState()
        dano?.let { DadosDanificadosTela(db, it, restaurar = { _, _ -> restaurar() }, zerar = { zerar() }) }
    }

    private fun girar(): DadosDanificadosTestActivity {
        val girada = requireNotNull(controller).recreate().get()
        assentar()
        return girada
    }

    private fun desligado(rotulo: String) = nos().any { no ->
        no.config.contains(SemanticsProperties.Disabled) &&
            no.arvore().any { f -> f.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
    }

    @Test(timeout = 30_000) fun `dano na abertura mostra a tela propria no lugar do app sem termo tecnico nem de barbearia`() {
        val (_, tela) = appInteiroComDano()

        tela.mostra("O robô foi desligado para não responder sem o cardápio e os pedidos.")
        tela.mostra("o cardápio e os pedidos")
        tela.mostra("o que mudou depois dela se perde")
        tela.mostra("Restaurar uma cópia")
        tela.mostra("Começar do zero")
        val tudo = textos().joinToString("\n").lowercase()
        assertFalse("não pode mostrar a barra do app: $tudo", textos().any { it == "Pedidos" })
        for (proibido in listOf("agend", "horário marcado", "serviço", "profissional", "barbearia", "barber flow", "banco", "sqlite", "corromp")) {
            assertFalse("texto não pode conter '$proibido': $tudo", tudo.contains(proibido))
        }
    }

    @Test(timeout = 30_000) fun `dano com o app aberto troca para a tela`() {
        val db = abrir()
        val tela = montar { OperationalApp(db) }
        tela.mostra("Pedidos")

        danificarDeNovo(db)

        tela.mostra(TITULO_DADOS_DANIFICADOS)
    }

    @Test(timeout = 30_000) fun `comecar do zero pede confirmacao, zera, tira a marca e guarda o arquivo`() {
        val (db, tela) = appInteiroComDano()
        runBlocking { db.dao().saveClient(ClientEntity("sobra", "Gustavo Reis", "(34) 99222-2222")) }
        val guardados = arquivosGuardados()

        tela.tocar("Começar do zero")
        tela.mostra("Começar do zero?")
        tela.mostra("Os pedidos, o cardápio, os clientes, as configurações da casa e os contatos bloqueados começam vazios.")
        val dialogo = textos().joinToString("\n").lowercase()
        assertFalse("diálogo não pode falar de barbearia: $dialogo", dialogo.contains("agend") || dialogo.contains("serviço"))
        assertTrue(marca.contains("arquivo"))
        tela.tocar("Sim, começar do zero")

        tela.mostra("Pedidos")
        assertTrue(marca.all.isEmpty())
        assertTrue(clientes(db).isEmpty())
        assertFalse(MessagingSettings(context).operationalEnabled)
        assertEquals(guardados, arquivosGuardados())
    }

    @Test(timeout = 30_000) fun `comecar do zero adota o fuso do celular sem reabrir o app nem religar o robo`() {
        val fusoAnterior = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            val (db, tela) = appInteiroComDano()

            tela.tocar("Começar do zero")
            tela.tocar("Sim, começar do zero")
            tela.mostra("Pedidos")

            assertEquals("America/Manaus", runBlocking { db.dao().settingsValue()?.timezone })
            assertFalse(MessagingSettings(context).operationalEnabled)
        } finally {
            TimeZone.setDefault(fusoAnterior)
        }
    }

    @Test(timeout = 30_000) fun `falha ao adotar o fuso no comecar do zero nao prende na tela nem vira erro`() {
        val fusoAnterior = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            val (db, tela) = appInteiroComDano()
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER recusa_fuso BEFORE INSERT ON bot_settings BEGIN SELECT RAISE(ABORT, 'disk full'); END",
            )

            tela.tocar("Começar do zero")
            tela.tocar("Sim, começar do zero")
            tela.mostra("Pedidos")

            assertTrue(marca.all.isEmpty())
            assertNull("o gatilho precisava barrar a gravação do fuso", runBlocking { db.dao().settingsValue() })
        } finally {
            TimeZone.setDefault(fusoAnterior)
        }
    }

    @Test(timeout = 30_000) fun `restaurar uma copia traz os dados e tira a marca`() {
        val bytes = copiaBoa()
        val (db, tela) = appInteiroComDano()

        tela.escolherArquivo(bytes)

        tela.mostra("Pedidos")
        assertTrue(marca.all.isEmpty())
        assertEquals(listOf("Carlos Mendes"), clientes(db))
        assertFalse(MessagingSettings(context).operationalEnabled)
        assertEquals(1, arquivosGuardados().size)
    }

    @Test(timeout = 30_000) fun `restauracao com limpeza pendente mostra aviso antes de liberar o app`() {
        semear()
        estragarCabecalho()
        val db = abrir()
        clientes(db)
        val tela = telaComSaidas(db, restaurar = { RestoreCompletion.PREFERENCES_CLEANUP_PENDING })

        tela.escolherArquivo(ByteArray(1))

        tela.mostra("Dados restaurados")
        tela.mostra(TEXTO_LIMPEZA_PENDENTE_RESTAURACAO)
        tela.mostra("Continuar")
        assertTrue("marca só sai depois de a dona ver o aviso", marca.contains("arquivo"))

        tela.tocar("Continuar")
        esperar({ "a marca devia ter saído ao tocar Continuar" }) { marca.all.isEmpty() }
    }

    @Test(timeout = 30_000) fun `limpeza pendente ao zerar cita contatos bloqueados e avisa se falhar ao concluir`() {
        semear()
        estragarCabecalho()
        val db = abrir()
        clientes(db)
        val tela = telaComSaidas(db, zerar = { RestoreCompletion.PREFERENCES_CLEANUP_PENDING })

        tela.tocar("Começar do zero")
        tela.tocar("Sim, começar do zero")

        tela.mostra("Dados apagados")
        tela.mostra(TEXTO_LIMPEZA_PENDENTE_ZERAR)

        val disco = BrokenDisk(marca)
        disco.breakIt()
        try {
            tela.tocar("Continuar")
            tela.mostra(MENSAGEM_FALHA_CONCLUIR)
            assertTrue("a marca continua pendente enquanto não dá para gravar", marca.contains("arquivo"))
        } finally {
            disco.heal()
        }

        tela.tocar("Continuar")
        esperar({ "a marca devia ter saído ao tentar Continuar de novo" }) { marca.all.isEmpty() }
    }

    @Test(timeout = 30_000) fun `quando nao da para tirar a marca mostra erro para tentar de novo e libera quando o disco volta`() {
        semear()
        estragarCabecalho()
        val db = abrir()
        clientes(db)
        val disco = BrokenDisk(marca)
        val quebrarAoZerar = AtomicBoolean(true)
        val tela = telaComSaidas(
            db,
            zerar = {
                if (quebrarAoZerar.compareAndSet(true, false)) {
                    disco.breakIt()
                }
                RestoreCompletion.COMPLETE
            },
        )
        try {
            tela.tocar("Começar do zero")
            tela.tocar("Sim, começar do zero")

            tela.mostra(MENSAGEM_FALHA_CONCLUIR)
            assertTrue("a marca continua ativa quando o disco recusa", marca.contains("arquivo"))
        } finally {
            disco.heal()
        }

        tela.tocar("Começar do zero")
        tela.tocar("Sim, começar do zero")
        esperar({ "a marca devia ter saído quando o disco voltou" }) { marca.all.isEmpty() }
    }

    @Test(timeout = 30_000) fun `girar durante a restauracao nao libera comecar do zero`() {
        semear()
        estragarCabecalho()
        val db = abrir()
        clientes(db)
        val solta = CompletableDeferred<Unit>()
        telaComSaidas(db, restaurar = { solta.await(); RestoreCompletion.COMPLETE }).escolherArquivo(ByteArray(1))
        try {
            girar()

            assertTrue("a cópia ainda está entrando; tem: ${textos()}", desligado("Começar do zero") && desligado("Restaurar uma cópia"))
        } finally {
            solta.complete(Unit)
        }
        esperar({ "a marca não saiu" }) { !marca.contains("arquivo") && !EstadoSaidaDoDano.emCurso }
    }

    @Test(timeout = 30_000) fun `copia ruim avisa mesmo se o celular girou no meio`() {
        semear()
        estragarCabecalho()
        val db = abrir()
        clientes(db)
        val solta = CompletableDeferred<Unit>()
        telaComSaidas(db, restaurar = { solta.await(); error("cópia ruim") }).escolherArquivo(ByteArray(1))
        val girada = try {
            girar()
        } finally {
            solta.complete(Unit)
        }

        girada.mostra("Não deu para restaurar essa cópia")
        esperar({ "dá para tentar de novo" }) { !desligado("Restaurar uma cópia") }
    }

    @Test(timeout = 30_000) fun `comecar do zero nao apaga dados restaurados se a marca saiu enquanto esperava a trava`() = runBlocking {
        semear()
        estragarCabecalho()
        val db = abrir()
        assertTrue(clientes(db).isEmpty())
        val vista = requireNotNull(BancoDanificado.observar(context).value)
        val entrouNaTrava = CompletableDeferred<Unit>()
        val soltarTrava = CompletableDeferred<Unit>()

        val restauracao = launch(Dispatchers.IO) {
            DataMaintenanceLock.withMaintenance {
                entrouNaTrava.complete(Unit)
                soltarTrava.await()
                db.dao().saveClient(ClientEntity("restaurado", "Carlos Mendes", "(34) 99111-2222"))
                BancoDanificado.tirar(context, vista)
            }
        }
        entrouNaTrava.await()
        val zerando = async(Dispatchers.IO) { comecarDoZero(context, db, vista) }
        delay(50)
        soltarTrava.complete(Unit)
        restauracao.join()
        zerando.await()

        assertEquals(listOf("Carlos Mendes"), clientes(db))
    }

    @Test(timeout = 30_000) fun `copia que nao presta mantem a marca sem prometer dados preservados`() {
        val (_, tela) = appInteiroComDano()

        tela.escolherArquivo("isto nao e uma copia".toByteArray())

        tela.mostra("não é uma cópia do Rango em Dia")
        assertTrue(marca.contains("arquivo"))
        assertFalse(textos().toString(), textos().any { it.contains("preservados") })
    }

    @Test(timeout = 30_000) fun `copia cortada pela metade usa aviso simples, sem termo tecnico`() {
        val bytes = copiaBoa()
        val (_, tela) = appInteiroComDano()

        tela.escolherArquivo(bytes.copyOf(bytes.size / 2))

        tela.mostra("Não deu para restaurar essa cópia")
        assertTrue(marca.contains("arquivo"))
        assertFalse(textos().toString(), textos().any { it.contains("preservados") || it.contains("corrompido") })
    }

    @Test(timeout = 30_000) fun `novo dano no meio da restauracao mantem a marca`() {
        semear()
        estragarCabecalho()
        val db = abrir()
        clientes(db)
        val primeira = marca.getString("arquivo", null)
        var terminou = false
        val tela = telaComSaidas(db, restaurar = { danificarDeNovo(db); terminou = true; RestoreCompletion.COMPLETE })

        tela.escolherArquivo(ByteArray(1))
        esperar({ "a restauração não rodou" }) { terminou }
        assentar()

        assertTrue(marca.getString("arquivo", null) != null && marca.getString("arquivo", null) != primeira)
        tela.mostra(TITULO_DADOS_DANIFICADOS)
        assertFalse("dano novo não mostra erro de conclusão", textos().any { it.contains(MENSAGEM_FALHA_CONCLUIR) })
    }

    @Test(timeout = 30_000) fun `novo dano no meio do comecar do zero mantem a marca`() {
        semear()
        estragarCabecalho()
        val db = abrir()
        clientes(db)
        val primeira = marca.getString("arquivo", null)
        var terminou = false
        val tela = telaComSaidas(db, zerar = { danificarDeNovo(db); terminou = true; RestoreCompletion.COMPLETE })

        tela.tocar("Começar do zero")
        tela.tocar("Sim, começar do zero")
        esperar({ "o começar do zero não rodou" }) { terminou }
        assentar()

        assertTrue(marca.getString("arquivo", null) != null && marca.getString("arquivo", null) != primeira)
        tela.mostra(TITULO_DADOS_DANIFICADOS)
        assertFalse("dano novo não mostra erro de conclusão", textos().any { it.contains(MENSAGEM_FALHA_CONCLUIR) })
    }

    @Test(timeout = 30_000) fun `dano com o app aberto reabre o app ao sair, com a marca ja fora do disco`() {
        val db = abrir()
        clientes(db)
        val tela = montar { OperationalApp(db) }
        tela.mostra("Pedidos")
        danificarDeNovo(db)
        tela.mostra(TITULO_DADOS_DANIFICADOS)
        assertEquals("só reabre depois que a dona escolhe", emptyList<Boolean>(), reaberturas)

        tela.tocar("Começar do zero")
        tela.tocar("Sim, começar do zero")
        tela.mostra("Pedidos")

        assertEquals("reabre uma vez, já sem a marca", listOf(false), reaberturas)
    }

    /** Quem trocou de conta depois da cópia receberia os próximos Pix na antiga, sem nada na tela dizendo que a chave voltou. */
    @Test(timeout = 30_000) fun `copia restaurada depois do dano mostra a chave Pix que voltou, uma vez`() {
        val (_, tela) = appInteiroComDano()
        tela.escolherArquivo(copiaBoa(pix = "+5534999990000"))
        tela.mostra("A chave Pix voltou a ser 34 99999-0000. Confira em Ajustes, Formas de pagamento, se ainda é a sua.")
        destruirTela()
        montar { OperationalApp(abrir()) }.mostra("Pedidos")
        assertFalse("${textos()}", textos().any { "A chave Pix voltou" in it })
    }

    /** O dano com o app aberto encerra o processo ao sair: o aviso espera no aparelho. Quem começa do zero não tem chave a conferir. */
    @Test(timeout = 30_000) fun `aviso da chave restaurada espera o app reabrir e nao aparece para quem comeca do zero`() {
        ChaveRestaurada.lembrar(context); semear()
        val db = abrir(); runBlocking { db.store().upsertSettings(requireNotNull(db.store().settings()).copy(pixKey = "casa@exemplo.com")) }
        montar { OperationalApp(db) }.mostra("A chave Pix voltou a ser casa@exemplo.com. Confira em Ajustes, Formas de pagamento, se ainda é a sua.")
        runBlocking { db.store().upsertSettings(requireNotNull(db.store().settings()).copy(pixKey = "")) }
        ChaveRestaurada.lembrar(context); assertNull(runBlocking { ChaveRestaurada.aviso(context, db) })
        runBlocking { db.store().upsertSettings(requireNotNull(db.store().settings()).copy(pixKey = "casa@exemplo.com")) }
        assertNull("já foi dado", runBlocking { ChaveRestaurada.aviso(context, db) })
    }

    @Test(timeout = 30_000) fun `dano achado ao abrir o app nao precisa reabrir e a lista acompanha o que se grava`() {
        val (db, tela) = appInteiroComDano()
        tela.tocar("Começar do zero")
        tela.tocar("Sim, começar do zero")
        tela.mostra("Pedidos")
        assertEquals(emptyList<Boolean>(), reaberturas)

        val vistos = AtomicReference<List<String>?>(null)
        val coleta = CoroutineScope(Dispatchers.IO).launch {
            db.dao().clients().collect { lista -> vistos.set(lista.map { it.name }) }
        }
        esperar({ "o fluxo não emitiu" }) { vistos.get() == emptyList<String>() }
        runBlocking { db.dao().saveClient(ClientEntity("depois", "Diego Costa", "(34) 99444-1111")) }
        esperar({ "o fluxo não viu a gravação nova; tem ${vistos.get()}" }) { vistos.get() == listOf("Diego Costa") }
        coleta.cancel()
    }

    @Test(timeout = 30_000) fun `falha ao guardar o arquivo ainda mostra a tela de dados danificados sem apagar o original`() {
        semear()
        val robo = MessagingSettings(context)
        robo.operationalEnabled = true
        robo.paused = false
        val estragado = estragarCabecalho()
        BancoDanificado.renomear = { _, para ->
            File(para, "ocupado").apply { parentFile!!.mkdirs() }.createNewFile()
            false
        }

        val db = abrir()
        val tela = montar { OperationalApp(db) }

        tela.mostra(TITULO_DADOS_DANIFICADOS)
        tela.mostra("sem espaço")
        tela.mostra("nada foi apagado")
        assertArrayEquals("arquivo original intacto", estragado, principal.readBytes())
        assertFalse("robô continua desligado", MessagingSettings(context).operationalEnabled)
    }

    @Test(timeout = 30_000) fun `abrir o app apos 30 dias apaga o arquivo guardado expirado`() {
        val t0 = 1_797_500_000_000L
        var agora = t0
        BancoDanificado.relogio = { agora }
        BancoDanificado.modificadoEm = { 0L }
        semear()
        estragarCabecalho()
        val db = abrir()
        clientes(db)
        val nomePrincipal = requireNotNull(marca.getString("arquivo", null))
        File(principal.parentFile, "$nomePrincipal-wal").writeText("wal-antigo")
        BancoDanificado.tirar(context, requireNotNull(BancoDanificado.observar(context).value))

        // Antes dos 30 dias: abrir o app mantém os arquivos guardados.
        agora = t0 + BancoDanificado.VALIDADE_GUARDADOS_MS - 60_000L
        val telaAntes = montar { OperationalApp(db) }
        telaAntes.mostra("Pedidos")
        assentar()
        assertEquals(listOf(nomePrincipal, "$nomePrincipal-wal"), arquivosGuardados())
        destruirTela()

        // 30 dias depois do dano: abrir o app apaga os arquivos guardados expirados.
        agora = t0 + BancoDanificado.VALIDADE_GUARDADOS_MS
        val telaDepois = montar { OperationalApp(db) }
        telaDepois.mostra("Pedidos")
        esperar({ "guardados expirados deviam ter sido apagados ao abrir o app; sobrou: ${arquivosGuardados()}" }) {
            arquivosGuardados().isEmpty()
        }
    }

    @Test(timeout = 30_000) fun `disco cheio, versao mais nova e falta de permissao nao acionam a tela de dados danificados`() {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also { bancoAvulso = it }
        db.openHelper.writableDatabase
        val erros: List<Throwable> = listOf(
            SQLiteFullException("database or disk is full"),
            SQLiteAccessPermException("access permission denied"),
            IllegalStateException("A migration from 99 to 4 was required but not found."),
        )
        for (erro in erros) {
            val flows = OperationalDataFlows(
                clients = { flow { throw erro } },
                messagingBindings = { db.dao().messagingBindings() },
                settings = { db.dao().settings() },
            )
            val tela = montar { OperationalApp(db = db, dataFlows = flows) }
            tela.mostra("Não deu para abrir seus dados")
            assertFalse("erro ${erro.javaClass.simpleName} não aciona a tela de dados danificados", textos().any { it.contains(TITULO_DADOS_DANIFICADOS) })
            assertTrue(marca.all.isEmpty())
            assertTrue(arquivosGuardados().isEmpty())
            destruirTela()
        }
    }
}
