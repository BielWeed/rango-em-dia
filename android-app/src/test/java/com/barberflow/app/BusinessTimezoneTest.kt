package com.barberflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.instalacao.resolveBrazilTimezoneOptionId
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BusinessTimezoneTest {
    private val agora = Instant.parse("2026-12-23T12:00:00Z")

    @Test fun cadaCelularDoBrasilCaiNumDosCinco() {
        val espera = mapOf(
            "America/Sao_Paulo" to "America/Sao_Paulo", "America/Fortaleza" to "America/Sao_Paulo", "America/Bahia" to "America/Sao_Paulo",
            "America/Cuiaba" to "America/Cuiaba", "America/Campo_Grande" to "America/Cuiaba", "America/Manaus" to "America/Manaus",
            "America/Porto_Velho" to "America/Manaus", "America/Boa_Vista" to "America/Manaus", "America/Rio_Branco" to "America/Rio_Branco",
            "America/Eirunepe" to "America/Rio_Branco", "America/Noronha" to "America/Noronha",
        )
        for ((celular, casa) in espera) assertEquals(celular, casa, resolveBrazilTimezoneOptionId(ZoneId.of(celular), agora))
        // Celular fora do Brasil não grava nada: vale o de sempre.
        assertNull(resolveBrazilTimezoneOptionId(ZoneId.of("UTC"), agora)); assertEquals("America/Sao_Paulo", BotSettingsEntity().timezone)
    }

    @Test fun casaNovaNasceNaHoraDoCelularEDepoisNinguemMexe() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            db.restaurante().salvar(RestauranteEntity(cardapioJson = "{}")); initializeStoreTimezoneIfEmpty(db, ZoneId.of("America/Manaus"), agora)
            assertNull("casa já montada não muda sozinha", db.dao().settingsValue()); db.restaurante().salvar(RestauranteEntity())
            initializeStoreTimezoneIfEmpty(db, ZoneId.of("America/Manaus"), agora); assertEquals("America/Manaus", db.dao().settingsValue()?.timezone)
            saveBusinessTimezone(db, ZoneId.of("America/Cuiaba")); initializeStoreTimezoneIfEmpty(db, ZoneId.of("America/Sao_Paulo"), agora)
            assertEquals("a escolha da casa fica", "America/Cuiaba", db.dao().settingsValue()?.timezone)
        } finally { db.close() }
    }
}
