package com.barberflow.app.clientesconversas

import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Se o cliente [clientId] pode ser removido, AO VIVO: a folha de editar mostra "Remover cliente" ou "Tem pedidos. Não dá para
 * remover." sem esperar o banco e se corrige sozinha quando um pedido entra com a folha aberta (a mesma regra de [podeRemoverDe],
 * lida da tabela `orders`, em qualquer estado). No Barber Flow a tela já carrega os horários; a Adega não carrega os pedidos
 * (a lista de pedidos é grande), então esta leitura é só do cliente da folha aberta: uma contagem.
 *
 * Só INFORMA. Quem decide mesmo é [ClientesAcoes.removerCliente], dentro da transação, e a recusa de lá chega à folha do mesmo jeito.
 * Por isso, se a leitura falhar, o fluxo devolve [PodeRemover.Pode] em vez de calar: a folha abre, o link aparece, e se a pessoa
 * tiver pedido o toque é recusado com o texto certo. A tela nunca fica esperando uma resposta que não vem.
 */
internal fun remocaoAoVivo(db: AppDatabase, clientId: String): Flow<PodeRemover> =
    db.clientesDao().orderRowCountFlow(clientId)
        .map { if (it > 0) PodeRemover.TemPedidos else PodeRemover.Pode }
        .catch { erro ->
            if (erro is CancellationException) throw erro
            if (erro !is Exception) throw erro
            emit(PodeRemover.Pode)
        }
