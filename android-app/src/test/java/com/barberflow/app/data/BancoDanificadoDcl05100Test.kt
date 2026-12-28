package com.barberflow.app.data

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.ui.FreshSandboxRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Cobertura do DCL `inicializado` em [BancoDanificado.observar] e preservacao do estado
 * durante `reabrirApp` em [BancoDanificado.tirar].
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class BancoDanificadoDcl05100Test {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val principal: File get() = context.getDatabasePath(AppDatabase.DATABASE_NAME)
    private val marca get() = context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        limpar()
    }

    @After
    fun tearDown() {
        limpar()
    }

    private fun limpar() {
        AppDatabase.closeForTest()
        BancoDanificado.resetForTest()
        marca.edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        principal.parentFile?.listFiles { f -> f.name.startsWith("${AppDatabase.DATABASE_NAME}.danificado-") }
            .orEmpty().forEach { it.deleteRecursively() }
        context.deleteDatabase(AppDatabase.DATABASE_NAME)
    }

    @Test(timeout = 30_000)
    fun `observar usa DCL inicializado sem reler disco apos primeira inicializacao e resetForTest reseta`() {
        val fluxo1 = BancoDanificado.observar(context)
        assertNull(fluxo1.value)

        // Escrita direta em SharedPreferences apos inicializado = true nao bloqueia nem altera o StateFlow em memoria
        marca.edit()
            .putLong("hora", 1234L)
            .putString("arquivo", "fake.danificado-1234")
            .putBoolean("guardado", true)
            .commit()
        val fluxo2 = BancoDanificado.observar(context)
        assertSame(fluxo1, fluxo2)
        assertNull("apos inicializado=true, observar retorna fast-path sem reler SharedPreferences", fluxo2.value)

        // Apos resetForTest (novo processo simulado), observar le a marca do disco sob trava
        BancoDanificado.resetForTest()
        val dano = BancoDanificado.observar(context).value
        assertNotNull(dano)
        assertEquals("fake.danificado-1234", dano?.arquivo)
        assertEquals(1234L, dano?.hora)
    }

    @Test(timeout = 30_000)
    fun `observar apos inicializacao nao bloqueia mesmo quando outra thread segura trava`() {
        // Inicializa o DCL antes de qualquer bloqueio
        assertNull(BancoDanificado.observar(context).value)

        val naTrava = CountDownLatch(1)
        val liberar = CountDownLatch(1)
        BancoDanificado.relogio = {
            naTrava.countDown()
            liberar.await(5, TimeUnit.SECONDS)
            1_700_000_000_000L
        }

        val worker = Thread {
            BancoDanificado.limparExpirados(context)
        }.apply {
            isDaemon = true
            start()
        }
        try {
            assertTrue("worker deve adquirir trava em limparExpirados", naTrava.await(5, TimeUnit.SECONDS))
            // Fast-path de observar() deve retornar imediatamente mesmo com trava ocupada
            val observed = AtomicReference<DanoNoBanco?>()
            val done = CountDownLatch(1)
            Thread {
                observed.set(BancoDanificado.observar(context).value)
                done.countDown()
            }.apply {
                isDaemon = true
                start()
            }
            assertTrue("observar() apos inicializado=true nao pode bloquear em trava", done.await(2, TimeUnit.SECONDS))
            assertNull(observed.get())
        } finally {
            liberar.countDown()
            worker.join(5_000)
        }
    }

    @Test(timeout = 30_000)
    fun `tirar com trocadoEmUso mantem estado durante reabrirApp e limpa apos retorno`() = runBlocking {
        val db = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(*AppMigrations.ALL)
            .build()
        db.dao().saveClient(ClientEntity("c-1", "Ana", "(34) 99999-0001"))
        val writable = db.openHelper.writableDatabase
        BancoDanificado.guardar(context, writable)
        val dano = requireNotNull(BancoDanificado.observar(context).value)

        var vistoDuranteReabrir: DanoNoBanco? = null
        BancoDanificado.reabrirApp = {
            vistoDuranteReabrir = BancoDanificado.observar(context).value
        }

        val saida = BancoDanificado.tirar(context, dano)

        assertEquals(SaidaDoDano.LIBERADO, saida)
        assertEquals("durante reabrirApp, estado deve continuar com o dano", dano, vistoDuranteReabrir)
        assertNull("apos reabrirApp retornar sem novo dano, estado e limpo", BancoDanificado.observar(context).value)
        db.close()
    }

    @Test(timeout = 30_000)
    fun `guardar com falha ao mover ainda marca inicializado e publica danoPendente`() = runBlocking {
        val db = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(*AppMigrations.ALL)
            .build()
        db.dao().saveClient(ClientEntity("c-2", "Bia", "(34) 99999-0002"))
        val writable = db.openHelper.writableDatabase
        BancoDanificado.renomear = { _, _ -> throw SQLiteException("disco falhou") }

        try {
            BancoDanificado.guardar(context, writable)
        } catch (_: Throwable) {
            // esperado
        }

        val dano = BancoDanificado.observar(context).value
        assertNotNull("danoPendente deve ficar publicado apos falha ao mover", dano)
        assertEquals("", dano?.arquivo)
        db.close()
    }
}
