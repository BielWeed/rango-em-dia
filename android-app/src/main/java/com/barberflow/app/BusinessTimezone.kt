package com.barberflow.app

import androidx.room.withTransaction
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import java.time.ZoneId

/** Salva o fuso horário da adega em `bot_settings`. É o fuso que vale para "hoje" e para o dia do caixa. */
suspend fun saveBusinessTimezone(db: AppDatabase, newZone: ZoneId) = db.withTransaction {
    val dao = db.dao()
    val current = dao.settingsValue() ?: BotSettingsEntity()
    dao.saveSettings(current.copy(timezone = newZone.id))
}
