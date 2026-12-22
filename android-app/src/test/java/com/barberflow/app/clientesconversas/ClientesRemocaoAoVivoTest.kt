package com.barberflow.app.clientesconversas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * "Pode remover?" ao vivo, que a folha de editar lê no lugar da lista de pedidos inteira. A regra é a de [podeRemoverDe] e de
 * [ClientesAcoes.podeRemover]: qualquer linha em `orders`, de qualquer estado, impede. Só clientes inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ClientesRemocaoAoVivoTest {
    private lateinit var db: AppDatabase

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
    }

    @After fun tearDown() = db.close()

    @Test fun `client without orders can be removed and a client with any order cannot`() = runBlocking {
        db.dao().saveClient(ClientEntity("c-diego", "Diego Costa", "34996547788"))
        db.dao().saveClient(ClientEntity("c-carlos", "Carlos Mendes", "34993214455"))
        db.orders().insertOrder(testOrderEntity("o-1", orderNumber = 1, clientId = "c-carlos", status = "CANCELLED"))

        assertEquals(PodeRemover.Pode, remocaoAoVivo(db, "c-diego").first())
        // Cancelado também conta: a linha continua no banco e o histórico precisa de dono.
        assertEquals(PodeRemover.TemPedidos, remocaoAoVivo(db, "c-carlos").first())
        // O pedido do outro cliente não conta, e um id que nunca existiu cai no "pode" (quem sabe se existe é a tela).
        assertEquals(PodeRemover.Pode, remocaoAoVivo(db, "c-nunca-existiu").first())
    }

    @Test fun `the answer follows the table while the sheet is open`() = runBlocking {
        db.dao().saveClient(ClientEntity("c-diego", "Diego Costa", "34996547788"))
        val vistas = CopyOnWriteArrayList<PodeRemover>()
        val coleta = launch(Dispatchers.IO) { remocaoAoVivo(db, "c-diego").collect { vistas += it } }
        try {
            withTimeout(10_000) { while (vistas.isEmpty()) delay(10) }
            assertEquals(PodeRemover.Pode, vistas.last())

            // Um pedido entra enquanto a folha está aberta: a recusa aparece sem reabrir.
            db.orders().insertOrder(testOrderEntity("o-1", orderNumber = 1, clientId = "c-diego", status = "NEW"))
            withTimeout(10_000) { while (vistas.last() != PodeRemover.TemPedidos) delay(10) }
            assertEquals(PodeRemover.TemPedidos, vistas.last())
        } finally {
            coleta.cancel()
        }
    }

    @Test fun `a read that fails answers pode instead of leaving the sheet waiting`() = runBlocking {
        db.close()
        // Banco fechado: a leitura quebra. A folha não pode ficar esperando; a transação de remover decide de qualquer jeito.
        assertEquals(PodeRemover.Pode, remocaoAoVivo(db, "c-diego").first())
    }
}
