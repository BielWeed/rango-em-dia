package com.barberflow.app.lojapronta

import android.content.Context
import android.net.Uri
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.ZoneId

/**
 * O arquivo de "Voltar para uma cópia", lido uma vez para a pasta do app: as contagens da tela são do mesmo arquivo que será restaurado,
 * mesmo que a pessoa guarde o de hoje por cima dele. A trava é uma só no app: girar a tela refaz este objeto com a leitura no meio.
 */
internal class CopiaEscolhida(context: Context, private val db: AppDatabase) {
    private val app = context.applicationContext ?: context
    private val escolhida = ArquivoRecebido(app, COPIA_ESCOLHIDA)

    /** A cópia da troca já confirmada: fechar a tela apaga a escolhida, nunca esta. */
    private val emUso = ArquivoRecebido(app, COPIA_EM_USO)

    /** De que endereço veio a escolhida. Em arquivo: com o app morto enquanto a pessoa guarda o de hoje, o endereço já não se deixa ler. */
    private val origem = File(escolhida.arquivo.path + ".origem")

    /** Lança a recusa da validação: arquivo errado nem chega a perguntar nada. Recusada ou cancelada no meio, não deixa sobra. */
    suspend fun preparar(uri: Uri, fuso: ZoneId): TrocaDaCopia = trava.withLock {
        limparSobrasDaLoja(app)
        var pronta = false
        try {
            if (!temGuardada(uri)) ler(uri)
            withContext(Dispatchers.IO) {
                val copia = escolhida.arquivo.inputStream().use { LocalDataTransfer(db, context = app).validateBackupStream(it) }
                trocaDaCopia(db, copia, casaVazia(app, db), fuso)
            }.also { pronta = true }
        } finally {
            if (!pronta) esquecerSemTroca()
        }
    }

    /** A troca de [uri] foi confirmada: a partir daqui fechar a tela não apaga a cópia, mesmo antes de [usar] começar. */
    fun reservar(uri: Uri) {
        reservada = uri
    }

    /** Entrega a cópia de [uri] a [trocar] e apaga a sobra no fim, dê certo ou não. */
    suspend fun <T> usar(uri: Uri, trocar: suspend (abrir: () -> InputStream) -> T): T = try {
        trava.withLock {
            limparSobrasDaLoja(app)
            if (!temGuardada(uri)) ler(uri)
            withContext(Dispatchers.IO) { escolhida.arquivo.copyTo(emUso.arquivo, overwrite = true) }
            esquecer()
        }
        trocar { emUso.arquivo.inputStream() }
    } finally {
        reservada = null
        emUso.apagar()
        // Falhou antes de separar a cópia: a escolhida também não fica.
        withContext(NonCancellable) { apagar() }
    }

    /** A tela da troca fechou. */
    suspend fun apagar() = trava.withLock {
        limparSobrasDaLoja(app)
        esquecerSemTroca()
    }

    private suspend fun ler(uri: Uri) {
        esquecer()
        escolhida.guardar(uri)
        withContext(Dispatchers.IO) { origem.writeText(uri.toString()) }
    }

    private suspend fun temGuardada(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            escolhida.arquivo.exists() && origem.readText() == uri.toString()
        } catch (_: IOException) {
            false
        }
    }

    private fun esquecerSemTroca() {
        if (reservada == null) esquecer()
    }

    private fun esquecer() {
        origem.delete()
        escolhida.apagar()
    }

    private companion object {
        val trava = Mutex()

        @Volatile var reservada: Uri? = null
    }
}
