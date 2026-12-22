package com.barberflow.app.adega.conversation

import com.barberflow.app.data.AppDatabase

/**
 * Implementação Room de [OrderCustomerWrites]: confirma o nome informado no primeiro contato
 * diretamente na tabela `clients`, sem criar cliente nem alterar outros campos do cadastro.
 */
class RoomOrderCustomerWrites(
    private val db: AppDatabase,
) : OrderCustomerWrites {

    override suspend fun confirmName(clientId: String, name: String): Boolean {
        if (clientId.isBlank() || name.isBlank()) return false
        val dao = db.dao()
        val client = dao.client(clientId) ?: return false
        dao.saveClient(client.copy(name = name, nameConfirmed = true))
        return true
    }
}
