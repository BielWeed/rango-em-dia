package com.barberflow.app.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.EtapaInstalacao
import com.barberflow.app.instalacao.rememberEtapasPendentes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class UiDelaysMainImmediate05115Test : ClientesHarness() {

    private val openDbs = mutableListOf<AppDatabase>()

    @After
    fun closeDbs() {
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
    }

    private fun openInMemoryDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs += it }

    private fun awaitWithoutAdvancingClock(description: String, condition: () -> Boolean) {
        var tries = 0
        while (!condition() && tries++ < 500) {
            shadowOf(Looper.getMainLooper()).idle()
            flushPendingLayout()
            Thread.sleep(10)
        }
        assertTrue(description, condition())
    }

    private fun countingMessagingPrefsContext(
        base: Context,
        calls: AtomicInteger,
        secondRead: CountDownLatch,
        failFromSecondRead: AtomicBoolean,
        firstTickAnchorNanos: AtomicLong,
        secondCallNanos: AtomicLong,
    ): Context = object : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            if (name == "messaging_safety") {
                val count = calls.incrementAndGet()
                if (count == 2) {
                    secondCallNanos.set(System.nanoTime())
                    secondRead.countDown()
                }
                if (failFromSecondRead.get() && count >= 2) {
                    throw RuntimeException("falha simulada na 2ª leitura")
                }
            }
            return base.getSharedPreferences(name, mode)
        }

        override fun getSystemService(name: String): Any? {
            if (name == Context.POWER_SERVICE) {
                firstTickAnchorNanos.compareAndSet(0L, System.nanoTime())
            }
            return base.getSystemService(name)
        }
    }

    @Test(timeout = 30_000)
    fun `rememberEtapasPendentes polling wakes immediately under ShadowLooper idleFor`() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val database = openInMemoryDb()
        val calls = AtomicInteger(0)
        val secondRead = CountDownLatch(1)
        val firstTickAnchorNanos = AtomicLong(0L)
        val secondCallNanos = AtomicLong(0L)
        val countingContext = countingMessagingPrefsContext(
            base = base,
            calls = calls,
            secondRead = secondRead,
            failFromSecondRead = AtomicBoolean(true),
            firstTickAnchorNanos = firstTickAnchorNanos,
            secondCallNanos = secondCallNanos,
        )
        val observed = AtomicReference<List<EtapaInstalacao>?>(null)

        mostrar {
            CompositionLocalProvider(LocalContext provides countingContext) {
                observed.set(rememberEtapasPendentes(database))
            }
        }

        awaitWithoutAdvancingClock("esperava 1ª leitura de rememberEtapasPendentes concluir") {
            calls.get() == 1 && observed.get() != null
        }

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400L))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("rememberEtapasPendentes não deve reler antes de 1,5 s", 1, calls.get())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_200L))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(
            "rememberEtapasPendentes deve iniciar o 2º poll imediatamente após idleFor(1_500ms)",
            secondRead.await(1_000L, TimeUnit.MILLISECONDS),
        )
        val elapsedMs = (secondCallNanos.get() - firstTickAnchorNanos.get()) / 1_000_000L
        assertTrue(
            "rememberEtapasPendentes não deve depender de tempo de parede; elapsed=${elapsedMs}ms",
            elapsedMs < 1_000L,
        )

        awaitWithoutAdvancingClock("esperava 2ª leitura de rememberEtapasPendentes encerrar") {
            observed.get() == null
        }
    }
}
