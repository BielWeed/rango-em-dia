package com.barberflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.*
import com.barberflow.app.messaging.MessagingSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Apagar tudo: o banco já foi apagado quando a limpeza do aparelho (robô) falha. Isso nunca pode subir como "Seus dados
 * anteriores foram preservados" nem deixar o robô ligado. (A adega não tem a preferência de encaixe da agenda do Barber
 * Flow, então só a falha de memória na limpeza do robô se aplica.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BackupEraseCleanupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try { block(db) } finally { db.close() }
    }

    private suspend fun seed(db: AppDatabase) {
        db.dao().saveClient(ClientEntity("client", "Pessoa fictícia", "+5511999999999"))
        db.dao().saveSettings(BotSettingsEntity())
    }

    private fun freshMessaging(operational: Boolean = true, paused: Boolean = false): MessagingSettings {
        val messaging = MessagingSettings(context)
        messaging.clearLocalData()
        messaging.operationalEnabled = operational
        messaging.paused = paused
        return messaging
    }

    private suspend fun eraseEverything(db: AppDatabase, messaging: MessagingSettings, target: Context): RestoreCompletion {
        val pause = MaintenancePause(messaging)
        return eraseAllLocalData(
            pauseBeforeWrite = pause::pause,
            undoPauseOnFailure = pause::undo,
            erase = { LocalDataTransfer(db).erase(target) },
            clearPreferences = { messaging.clearLocalData() },
        )
    }

    @Test fun `erase whose robot cleanup runs out of memory reports cleanup pending instead of crashing`() = withDatabase { db ->
        seed(db)
        val messaging = freshMessaging()
        try {
            val result = eraseAllLocalData(
                pauseBeforeWrite = { messaging.paused = true },
                erase = { LocalDataTransfer(db).erase(context) },
                clearPreferences = { throw OutOfMemoryError("oom") },
            )
            assertEquals(RestoreCompletion.PREFERENCES_CLEANUP_PENDING, result)
            assertNull(db.dao().client("client"))
        } finally { messaging.clearLocalData() }
    }

    @Test fun `plain erase still completes`() = withDatabase { db ->
        seed(db)
        val messaging = freshMessaging()
        try {
            assertEquals(RestoreCompletion.COMPLETE, eraseEverything(db, messaging, context))
            assertNull(db.dao().client("client"))
            assertFalse(messaging.operationalEnabled)
        } finally { messaging.clearLocalData() }
    }
}
