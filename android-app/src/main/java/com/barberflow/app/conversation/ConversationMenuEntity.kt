package com.barberflow.app.conversation

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

@Entity(tableName = "conversation_menus")
data class ConversationMenuEntity(@PrimaryKey val conversationId: String, val kind: String, val itemsJson: String, val createdAt: Long)

@Dao
interface ConversationMenuDao {
    @Query("SELECT * FROM conversation_menus WHERE conversationId=:id") suspend fun get(id: String): ConversationMenuEntity?
    @Upsert suspend fun save(value: ConversationMenuEntity)
    @Upsert suspend fun saveAll(values: List<ConversationMenuEntity>)
    @Query("DELETE FROM conversation_menus WHERE conversationId=:id") suspend fun delete(id: String)
}
