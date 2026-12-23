package com.barberflow.app.data

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RobotAlerts
import com.barberflow.app.messaging.diskBoolean
import com.barberflow.app.messaging.sharedPrefsDiskText
import com.barberflow.app.ui.FreshSandboxRunner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Arquivo do banco danificado: guardar em vez de apagar, desligar o robô e deixar a marca (arquivos SQLite de verdade). */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class DanoNoBancoTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val principal: File get() = context.getDatabasePath(AppDatabase.DATABASE_NAME)
    private val marca get() = context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE)

    @Before fun preparar() {
        limparEstado()
    }

    @After fun fechar() {
        limparEstado()
    }

    private fun limparEstado() {
        AppDatabase.closeForTest()
        BancoDanificado.resetForTest()
        marca.edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        guardados().forEach { it.deleteRecursively() }
        if (principal.isDirectory) principal.deleteRecursively()
        context.deleteDatabase(AppDatabase.DATABASE_NAME)
    }

    private fun abrir() = AppDatabase.open(context)

    private fun guardados(): List<File> =
        principal.parentFile?.listFiles { f -> f.name.startsWith("${AppDatabase.DATABASE_NAME}.danificado-") }
            .orEmpty().sortedBy { it.name }

    private fun principaisGuardados() =
        guardados().filterNot { it.name.endsWith("-wal") || it.name.endsWith("-shm") || it.name.endsWith("-journal") }

    /** Cria o arquivo por fora do singleton (como um processo anterior), com dados inventados da adega. */
    private fun semear(clientes: Int = 1) = runBlocking {
        val db = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(*AppMigrations.ALL).build()
        val catalog = RoomCatalogRepository(db)
        catalog.saveCategory(Category("cat-cervejas", "Cervejas", sortOrder = 1))
        assertTrue(catalog.saveProduct(Product("p-hnk", "cat-cervejas", "Heineken 350 ml", isAlcoholic = true)))
        assertTrue(catalog.saveVariant(ProductVariant("v-lata", "p-hnk", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L)))
        for (i in 1..clientes) {
            db.dao().saveClient(ClientEntity("cli-$i", "Bruno Lima $i ${"z".repeat(120)}", "(34) 99333-${1000 + i}"))
        }
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        db.close()
    }

    private fun estragarCabecalho(): ByteArray {
        val bytes = principal.readBytes()
        val lixo = "ISTO-NAO-E-UM-BANCO ".toByteArray()
        for (i in 0 until 100) bytes[i] = lixo[i % lixo.size]
        principal.writeBytes(bytes)
        return bytes
    }

    /** Estraga a folha de `clients` que guarda o cliente 140: o resto do arquivo continua abrindo. */
    private fun estragarPaginaDoMeio(): ByteArray {
        val bytes = principal.readBytes()
        val tamanho = (((bytes[16].toInt() and 0xFF) shl 8) or (bytes[17].toInt() and 0xFF)).let { if (it == 1) 65_536 else it }
        val achado = String(bytes, Charsets.ISO_8859_1).indexOf("Bruno Lima 140 ", tamanho)
        assertTrue("esperava a página de clientes depois do cabeçalho", achado >= tamanho)
        val inicio = achado / tamanho * tamanho
        for (i in inicio until inicio + 256) bytes[i] = 0xFF.toByte()
        principal.writeBytes(bytes)
        return bytes
    }

    private fun ligarRobo() {
        val robo = MessagingSettings(context)
        robo.operationalEnabled = true
        robo.paused = false
    }

    private fun roboNoDisco(): String =
        sharedPrefsDiskText(context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE))

    @Test fun `cabecalho estragado guarda o arquivo, deixa a marca e reabre vazio`() = runBlocking {
        semear()
        val estragado = estragarCabecalho()

        assertTrue(abrir().dao().clients().first().isEmpty())

        val guardado = principaisGuardados().single()
        assertArrayEquals(estragado, guardado.readBytes())
        assertEquals(guardado.name, marca.getString("arquivo", null))
        assertTrue(marca.getLong("hora", 0L) > 0L)
        assertTrue(marca.getBoolean("guardado", false))
    }

    @Test fun `auxiliares wal, shm e journal sao guardados junto com o arquivo danificado`() = runBlocking {
        semear()
        // Captura a conexão real do arquivo e fecha (como no onCorruption de abertura, antes de o pager tocar nos auxiliares).
        val semente = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(*AppMigrations.ALL).build()
        val conexao = semente.openHelper.writableDatabase
        semente.close()

        val estragado = estragarCabecalho()
        val wal = File(principal.path + "-wal").apply { writeBytes("wal-da-adega".toByteArray()) }
        val shm = File(principal.path + "-shm").apply { writeBytes("shm-da-adega".toByteArray()) }
        val journal = File(principal.path + "-journal").apply { writeBytes("journal-da-adega".toByteArray()) }

        BancoDanificado.guardar(context, conexao)

        val nome = requireNotNull(marca.getString("arquivo", null))
        val pasta = requireNotNull(principal.parentFile)
        assertArrayEquals(estragado, File(pasta, nome).readBytes())
        assertArrayEquals("wal-da-adega".toByteArray(), File(pasta, "$nome-wal").readBytes())
        assertArrayEquals("shm-da-adega".toByteArray(), File(pasta, "$nome-shm").readBytes())
        assertArrayEquals("journal-da-adega".toByteArray(), File(pasta, "$nome-journal").readBytes())
        assertFalse("o principal saiu do lugar original", principal.exists())
        assertFalse("o wal saiu do lugar original", wal.exists())
        assertFalse("o shm saiu do lugar original", shm.exists())
        assertFalse("o journal saiu do lugar original", journal.exists())
    }

    @Test fun `pagina do meio estragada com o app aberto guarda o arquivo e a mesma instancia segue`() = runBlocking {
        semear(clientes = 220)
        val estragado = estragarPaginaDoMeio()
        val db = abrir()
        assertEquals("Cervejas", db.catalog().categories().single().name)
        assertTrue(guardados().isEmpty())

        val falha = runCatching { db.dao().clients().first() }.exceptionOrNull()

        assertTrue("esperava corrupção; veio $falha", falha is SQLiteDatabaseCorruptException)
        assertArrayEquals(estragado, principaisGuardados().single().readBytes())
        assertEquals(principaisGuardados().single().name, marca.getString("arquivo", null))
        // A mesma instância reabre um arquivo novo, vazio, e grava nele.
        assertTrue(db.dao().clients().first().isEmpty())
        db.dao().saveClient(ClientEntity("novo", "Carlos Mendes", "(34) 99111-2222"))
        assertEquals("Carlos Mendes", db.dao().client("novo")?.name)
    }

    @Test fun `robo ligado fica desligado no disco`() = runBlocking {
        semear()
        ligarRobo()
        assertEquals(true, diskBoolean(roboNoDisco(), "operational"))
        estragarCabecalho()

        abrir().dao().clients().first()

        assertEquals(false, diskBoolean(roboNoDisco(), "operational"))
        assertEquals(true, diskBoolean(roboNoDisco(), "paused"))
    }

    @Test fun `banco sao nao cria marca nem arquivo`() = runBlocking {
        semear()
        ligarRobo()

        assertEquals(1, abrir().dao().clients().first().size)

        assertTrue(guardados().isEmpty())
        assertTrue(marca.all.isEmpty())
        assertEquals(true, diskBoolean(roboNoDisco(), "operational"))
    }

    @Test fun `banco de versao mais nova nao e corrupcao e nao move arquivo nem desliga o robo`() = runBlocking {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val avisos = shadowOf(context.getSystemService(NotificationManager::class.java))
        semear()
        // Sobe user_version para 99 (maior que a versão 4 do app).
        val semente = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(*AppMigrations.ALL).build()
        semente.openHelper.writableDatabase.version = 99
        semente.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        semente.close()
        val bytesAntes = principal.readBytes()
        ligarRobo()

        val falha = runCatching { abrir().dao().clients().first() }.exceptionOrNull()

        assertNotNull("versão mais nova deve falhar sem migração", falha)
        assertFalse("versão mais nova não é corrupção: $falha", falha is SQLiteDatabaseCorruptException)
        assertArrayEquals(bytesAntes, principal.readBytes())
        assertTrue(guardados().isEmpty())
        assertTrue(marca.all.isEmpty())
        assertNull(BancoDanificado.observar(context).value)
        assertEquals(true, diskBoolean(roboNoDisco(), "operational"))
        assertEquals(false, diskBoolean(roboNoDisco(), "paused"))
        assertNull(avisos.getNotification(RobotAlerts.DATA_DAMAGED_ID))
    }

    /** Prende a conexão principal: no WAL, um PRAGMA solto pode cair numa conexão de leitura do pool. */
    private fun naConexaoPrincipal(banco: SupportSQLiteDatabase, bloco: () -> Unit) {
        banco.beginTransaction()
        try {
            bloco()
            banco.setTransactionSuccessful()
        } finally {
            banco.endTransaction()
        }
    }

    private fun prepararRoboLigado() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        semear()
        ligarRobo()
    }

    private fun assertNaoTratadoComoDano(erro: Throwable?) {
        assertFalse("não é corrupção: $erro", erro is SQLiteDatabaseCorruptException)
        assertTrue(guardados().isEmpty())
        assertTrue(marca.all.isEmpty())
        assertNull(BancoDanificado.observar(context).value)
        assertEquals(true, diskBoolean(roboNoDisco(), "operational"))
        assertEquals(false, diskBoolean(roboNoDisco(), "paused"))
        val avisos = shadowOf(context.getSystemService(NotificationManager::class.java))
        assertNull(avisos.getNotification(RobotAlerts.DATA_DAMAGED_ID))
    }

    @Test fun `disco cheio nao e corrupcao, nao move arquivo nem desliga o robo`() = runBlocking {
        prepararRoboLigado()
        val db = abrir()
        val writable = db.openHelper.writableDatabase
        // Trava o teto de páginas no tamanho atual: crescer o arquivo dá o erro real de disco cheio do SQLite.
        naConexaoPrincipal(writable) {
            val paginasAtuais = writable.query("PRAGMA page_count").use { c -> require(c.moveToFirst()); c.getInt(0) }
            writable.query("PRAGMA max_page_count = $paginasAtuais").use { c ->
                require(c.moveToFirst())
                assertEquals(paginasAtuais, c.getInt(0))
            }
        }

        // Comando solto: dentro de uma transação o SQLite a desfaz sozinho, e o erro ao desfazer de novo esconde o de disco cheio.
        val erroCheio = runCatching { writable.execSQL("UPDATE clients SET phone = hex(zeroblob(400000))") }.exceptionOrNull()
        assertTrue("esperava SQLiteFullException de disco cheio; veio $erroCheio", erroCheio is SQLiteFullException)
        assertNaoTratadoComoDano(erroCheio)

        // O caminho do app (transação do Room) também falha sem virar dano.
        val erroNoApp = runCatching {
            db.dao().saveClient(ClientEntity("cheio", "Diego Costa ${"x".repeat(800_000)}", "(34) 99444-1111"))
        }.exceptionOrNull()
        assertTrue("esperava falha do SQLite; veio $erroNoApp", erroNoApp is SQLiteException)
        assertNaoTratadoComoDano(erroNoApp)
    }

    @Test fun `banco somente leitura nao e corrupcao, nao move arquivo nem desliga o robo`() = runBlocking {
        prepararRoboLigado()
        val db = abrir()
        val writable = db.openHelper.writableDatabase
        naConexaoPrincipal(writable) {
            writable.execSQL("PRAGMA query_only = ON")
            val ativo = writable.query("PRAGMA query_only").use { c -> require(c.moveToFirst()); c.getInt(0) }
            assertEquals(1, ativo)
        }

        val erro = runCatching {
            db.dao().saveClient(ClientEntity("somente-leitura", "Gustavo Reis", "(34) 99222-2222"))
        }.exceptionOrNull()

        assertTrue("esperava SQLiteReadOnlyDatabaseException; veio $erro", erro is SQLiteReadOnlyDatabaseException)
        assertNaoTratadoComoDano(erro)
    }

    @Test fun `caminho bloqueado na abertura nao e corrupcao, nao move arquivo nem desliga o robo`() = runBlocking {
        prepararRoboLigado()
        context.deleteDatabase(AppDatabase.DATABASE_NAME)
        File(principal, "bloqueado").apply { parentFile!!.mkdirs(); createNewFile() }

        val erro = runCatching { abrir().dao().clients().first() }.exceptionOrNull()

        assertTrue("esperava falha ao abrir caminho bloqueado; veio $erro", erro is SQLiteException)
        assertNaoTratadoComoDano(erro)
    }
}
