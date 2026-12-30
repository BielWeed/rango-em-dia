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
 * mesmo que a pessoa guarde o de hoje por cima dele.
 */
internal class CopiaEscolhida(context: Context, private val db: AppDatabase) {
    private val app = context.applicationContext ?: context
    private val recebido = ArquivoRecebido(app, "copia-escolhida.json")
    private val trava = Mutex()
    private var lida: Uri? = null

    /** Lança a recusa da validação: arquivo errado nem chega a perguntar nada. */
    suspend fun preparar(uri: Uri, fuso: ZoneId): TrocaDaCopia = trava.withLock {
        ler(uri)
        withContext(Dispatchers.IO) {
            val copia = recebido.arquivo.inputStream().use { LocalDataTransfer(db, context = app).validateBackupStream(it) }
            trocaDaCopia(db, copia, casaVazia(app, db), fuso)
        }
    }

    suspend fun pronta(uri: Uri): () -> InputStream = trava.withLock {
        if (lida != uri || !recebido.arquivo.exists()) ler(uri)
        return@withLock { recebido.arquivo.inputStream() }
    }

    private suspend fun ler(uri: Uri) {
        lida = null
        recebido.guardar(uri)
        lida = uri
    }

    fun apagar() {
        lida = null
        recebido.apagar()
    }
}
