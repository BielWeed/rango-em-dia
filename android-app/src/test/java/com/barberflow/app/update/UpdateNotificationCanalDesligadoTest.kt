package com.barberflow.app.update

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Canal de avisos desligado pela dona: o Android descarta o aviso sem erro, e a versão não pode ficar marcada como avisada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdateNotificationCanalDesligadoTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val store = SharedPrefsUpdateCheckStore(context)
    private val update = VerifiedUpdate(
        versionCode = 99,
        versionName = "9.9.9",
        downloadUrl = "https://updates.example.test/v99.apk",
        sha256 = "a".repeat(64),
        expiresAt = 1_900_000_000_000L,
    )

    @Before fun limpar() = zerar()

    @After fun desfazer() = zerar()

    private fun zerar() {
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        manager.cancelAll()
        manager.deleteNotificationChannel(UpdateNotification.CHANNEL_ID)
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * O que a dona faz nos Ajustes do Android. Apagar e recriar o canal não serve: o Android devolve o canal apagado com a
     * importância antiga.
     */
    private fun canal(importancia: Int) {
        val atual = manager.getNotificationChannel(UpdateNotification.CHANNEL_ID)
        if (atual != null) {
            atual.importance = importancia
        } else {
            manager.createNotificationChannel(NotificationChannel(UpdateNotification.CHANNEL_ID, UpdateNotification.CHANNEL_NAME, importancia))
        }
        assertEquals(importancia, manager.getNotificationChannel(UpdateNotification.CHANNEL_ID).importance)
    }

    @Test fun `canal desligado nao queima o aviso e ao religar a versao e avisada uma vez`() {
        canal(NotificationManager.IMPORTANCE_NONE)
        assertFalse("canal desligado: nada foi entregue", UpdateNotification(context).notifyIfNew(update, installedVersionCode = 1, manifestIssuedAt = 5L))
        assertEquals("a versao nao ficou marcada como avisada", 0, store.readLastNotifiedVersionCode().coerceAtLeast(0))

        canal(NotificationManager.IMPORTANCE_DEFAULT)
        assertTrue("religado, o aviso sai", UpdateNotification(context).notifyIfNew(update, installedVersionCode = 1, manifestIssuedAt = 5L))
        assertEquals(1, shadowOf(manager).size())
        assertFalse("e nao repete", UpdateNotification(context).notifyIfNew(update, installedVersionCode = 1, manifestIssuedAt = 5L))
    }
}
