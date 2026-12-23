package com.barberflow.app

import androidx.room.withTransaction
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import java.time.Instant
import java.time.ZoneId

/**
 * Casa nova nasce com a hora do celular: em Manaus ou Cuiabá, "abre às 11h" lido no horário de Brasília abriria uma hora antes. Só quando
 * ninguém escolheu ainda; depois disso vale o que está em "Horário da casa". Celular fora do Brasil fica no de Brasília.
 */
suspend fun comecarNoFusoDoCelular(db: AppDatabase, celular: ZoneId = ZoneId.systemDefault(), agora: Instant = Instant.now()) = db.withTransaction {
    // Casa já montada pode ter acertado os horários contando com a hora de Brasília: não muda por baixo dela.
    if (db.dao().settingsValue() == null && db.restaurante().casa()?.cardapioJson == null) db.dao().saveSettings(BotSettingsEntity(timezone = fusoDoBrasil(celular, agora)))
}

/** Um dos cinco que a tela oferece. Os outros nomes do Brasil (Campo Grande, Fortaleza, Porto Velho) entram pela hora que marcam. */
internal fun fusoDoBrasil(celular: ZoneId, agora: Instant): String = when {
    celular.id in setOf("America/Sao_Paulo", "America/Cuiaba", "America/Manaus", "America/Rio_Branco", "America/Noronha") -> celular.id
    celular.id == "America/Campo_Grande" -> "America/Cuiaba"
    else -> when (celular.rules.getOffset(agora).totalSeconds) { -4 * 3_600 -> "America/Manaus"; -5 * 3_600 -> "America/Rio_Branco"; -2 * 3_600 -> "America/Noronha"; else -> "America/Sao_Paulo" }
}

/** Salva o fuso horário da adega em `bot_settings`. É o fuso que vale para "hoje" e para o dia do caixa. */
suspend fun saveBusinessTimezone(db: AppDatabase, newZone: ZoneId) = db.withTransaction {
    val dao = db.dao()
    val current = dao.settingsValue() ?: BotSettingsEntity()
    dao.saveSettings(current.copy(timezone = newZone.id))
}
