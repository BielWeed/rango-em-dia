package com.barberflow.app.messaging

import androidx.room.withTransaction
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.withContextExactVm
import java.util.IdentityHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job

/**
 * Anexa [error] na raiz da cadeia de clones de mesma classe gerada pelo stack-trace recovery de
 * `kotlinx.coroutines`, evitando que um `withContext` externo descarte o clone intermediário e
 * o `suppressed` anexado a ele (além de proteger contra ciclos e auto-supressão).
 */
internal fun addSuppressedToSameClassRoot(cancellation: Throwable, error: Throwable) {
    val seen = IdentityHashMap<Throwable, Boolean>()
    var target: Throwable = cancellation
    seen[target] = true
    while (true) {
        val next = target.cause ?: break
        if (next.javaClass !== target.javaClass || seen.containsKey(next)) break
        seen[next] = true
        target = next
    }
    if (!seen.containsKey(error)) {
        target.addSuppressed(error)
    }
}

/**
 * Garante que efeitos pós-commit rodem sob [NonCancellable] mesmo se a corrotina for cancelada ao
 * sair de [withTransaction] (depois do commit SQLite), sem envolver a própria transação em
 * [NonCancellable] (preservando timeouts de I/O).
 *
 * O `withTransaction` do Room 2.6.1 devolve o cancelamento na hora, mas a transação segue no fio dela: lá dentro as leituras
 * e gravações não olham o cancelamento (só um `withTransaction` interno olha, e aí desfaz tudo), então ela pode gravar
 * depois que o chamador já foi embora. Por isso o
 * [coroutineScope]: ele só termina quando a transação (filha dele) acabou, e só aí se decide se houve gravação.
 *
 * Como `ready = true` só roda na última linha síncrona de `block` (sem ponto de suspensão antes de
 * `setTransactionSuccessful`/`endTransaction`) e a recuperação captura apenas
 * [CancellationException], rollback ou falha SQLite no commit (`commitFailed`) nunca disparam [postCommit]. Essa
 * garantia contra rollback só vale fora de transação externa (`TransactionElement` ausente); em
 * uso aninhado, os chamadores devem apenas coletar em lista local ou usar no-op. Se houve
 * cancelamento pós-commit, [postCommit] conclui (eventual falha não-[VirtualMachineError] vira
 * suprimida na raiz da cadeia de clones para não mascarar o cancelamento) e a exceção original é
 * relançada ao chamador. [VirtualMachineError] atravessa [withContextExactVm] preservando a mesma
 * instância sem alocação pelo `StackTraceRecovery`.
 */
internal suspend fun <T> AppDatabase.runCommittedTransaction(
    needsPostCommit: (T) -> Boolean,
    postCommit: suspend (T) -> Unit,
    block: suspend () -> T,
): T {
    var ready = false
    var commitFailed = false
    var committedValue: T? = null
    var failure: Throwable? = null
    try {
        coroutineScope {
            try {
                withTransaction {
                    // Cancelado, o chamador só recebe o cancelamento; a falha do COMMIT aparece aqui, no fim da transação.
                    currentCoroutineContext().job.invokeOnCompletion { end ->
                        commitFailed = end != null && end !is CancellationException
                    }
                    val value = block()
                    committedValue = value
                    ready = true
                }
            } catch (error: Throwable) {
                failure = error
            }
        }
    } catch (_: CancellationException) {
        // Cancelado enquanto esperava: o desfecho da transação já está guardado acima.
    }
    val ended = failure
    if (ended != null && (ended !is CancellationException || !ready || commitFailed)) throw ended
    val primaryCancellation = ended as CancellationException?
    @Suppress("UNCHECKED_CAST")
    val result = committedValue as T
    if (needsPostCommit(result)) {
        if (primaryCancellation != null) {
            try {
                withContextExactVm(NonCancellable) {
                    try {
                        postCommit(result)
                    } catch (vm: VirtualMachineError) {
                        throw vm
                    } catch (postError: Throwable) {
                        addSuppressedToSameClassRoot(primaryCancellation, postError)
                    }
                }
            } catch (_: CancellationException) {
                // Preserva primaryCancellation como exceção principal ao sair de NonCancellable.
            }
        } else {
            withContextExactVm(NonCancellable) {
                postCommit(result)
            }
        }
    }
    if (primaryCancellation != null) throw primaryCancellation
    return result
}
