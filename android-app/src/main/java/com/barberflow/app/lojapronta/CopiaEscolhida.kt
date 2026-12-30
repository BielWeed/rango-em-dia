package com.barberflow.app.lojapronta

import android.content.Context
import android.net.Uri
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.time.ZoneId

/**
 * O arquivo de "Voltar para uma cópia", lido uma vez para a pasta do app: as contagens da tela são do mesmo arquivo que será restaurado,
 * mesmo que a pessoa guarde o de hoje por cima dele. A trava é uma só no app: girar a tela refaz este objeto com a leitura no meio.
 */
internal class CopiaEscolhida(context: Context, private val db: AppDatabase) {
    private val app = context.applicationContext ?: context
    private val escolhida = ArquivoRecebido(app, "copia-escolhida.json")

    /** A cópia da troca já confirmada: fechar a tela apaga a escolhida, nunca esta. */
    private val emUso = ArquivoRecebido(app, "copia-em-uso.json")

    /** Lança a recusa da validação: arquivo errado nem chega a perguntar nada. Recusada ou cancelada no meio, não deixa sobra. */
    suspend fun preparar(uri: Uri, fuso: ZoneId): TrocaDaCopia = trava.withLock {
        var pronta = false
        try {
            ler(uri)
            withContext(Dispatchers.IO) {
                val copia = escolhida.arquivo.inputStream().use { LocalDataTransfer(db, context = app).validateBackupStream(it) }
                trocaDaCopia(db, copia, casaVazia(app, db), fuso)
            }.also { pronta = true }
        } finally {
            if (!pronta) esquecer()
        }
    }

    /** Entrega a cópia de [uri] a [trocar] e apaga a sobra no fim, dê certo ou não. */
    suspend fun <T> usar(uri: Uri, trocar: suspend (abrir: () -> InputStream) -> T): T = try {
        trava.withLock {
            if (lida != uri || !escolhida.arquivo.exists()) ler(uri)
            withContext(Dispatchers.IO) { escolhida.arquivo.copyTo(emUso.arquivo, overwrite = true) }
            esquecer()
        }
        trocar { emUso.arquivo.inputStream() }
    } finally {
        emUso.apagar()
    }

    /** A tela da troca fechou. */
    suspend fun apagar() = trava.withLock { esquecer() }

    private suspend fun ler(uri: Uri) {
        lida = null
        escolhida.guardar(uri)
        lida = uri
    }

    private fun esquecer() {
        lida = null
        escolhida.apagar()
    }

    private companion object {
        val trava = Mutex()
        var lida: Uri? = null
    }
}
