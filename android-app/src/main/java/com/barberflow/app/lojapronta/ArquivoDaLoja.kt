package com.barberflow.app.lojapronta

import android.content.ClipData
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.barberflow.app.BackupValidationError
import com.barberflow.app.BackupValidationException
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.apagarSobrasDeExportacao
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

private const val PASTA_RECEBIDOS = "loja-recebida"
private const val PASTA_PARA_MANDAR = "loja-para-mandar"
internal const val RECEBIDA = "recebida.json"
internal const val COPIA_ESCOLHIDA = "copia-escolhida.json"
internal const val COPIA_EM_USO = "copia-em-uso.json"

/** Os tipos do seletor de arquivos: cada aparelho dá um nome diferente ao mesmo `.json`. */
internal val TIPOS_DO_ARQUIVO = arrayOf("application/json", "text/json", "text/plain", "application/octet-stream")

/**
 * O arquivo escolhido, copiado para a pasta particular do app: o que a dona conferiu na tela é exatamente o que será gravado, mesmo que
 * o outro app troque o conteúdo depois. [nome] separa as duas portas (loja recebida e "Voltar para uma cópia").
 */
internal class ArquivoRecebido(context: Context, nome: String) {
    private val app = context.applicationContext ?: context
    val arquivo = File(File(app.cacheDir, PASTA_RECEBIDOS), nome)

    /** Só `content://` de outro app: um endereço de arquivo poderia apontar para dentro do próprio Rango. */
    suspend fun guardar(uri: Uri) = withContext(Dispatchers.IO) {
        apagar()
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority == autoridade(app)) throw falhaAoLer(null)
        try {
            arquivo.parentFile?.mkdirs()
            val entrada = app.contentResolver.openInputStream(uri) ?: throw falhaAoLer(null)
            entrada.use { de ->
                arquivo.outputStream().use { para ->
                    val pedaco = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val lidos = de.read(pedaco)
                        if (lidos < 0) break
                        total += lidos
                        if (total > LocalDataTransfer.MAX_RESTORE_BYTES) throw BackupValidationException(BackupValidationError.FILE_TOO_LARGE)
                        para.write(pedaco, 0, lidos)
                    }
                }
            }
        } catch (erro: BackupValidationException) {
            apagar()
            throw erro
        } catch (erro: IOException) {
            apagar()
            throw falhaAoLer(erro)
        } catch (erro: RuntimeException) {
            // SecurityException (a permissão do outro app venceu) e o que mais o outro app deixar escapar pela leitura.
            apagar()
            throw falhaAoLer(erro)
        }
    }

    /** Pode levar clientes (cópia completa): não fica esquecido no celular. */
    fun apagar() {
        arquivo.delete()
    }

    private fun falhaAoLer(causa: Throwable?) = BackupValidationException(BackupValidationError.READ_FAILED, cause = causa)
}

private const val ARQUIVO_MANDADO_VALE_MS = 24L * 60L * 60L * 1_000L
private val sobrasLimpas = AtomicBoolean(false)

/**
 * O app que morre no meio não apaga a cópia que estava usando, e ela pode levar clientes. Uma vez por processo, antes do primeiro uso destas
 * pastas, quando nada daqui pode estar em uso. A `copia-escolhida` fica: é dela que a troca continua depois do app morto (quem não
 * continua a apaga ao abrir o app). O arquivo mandado fica um dia, porque o outro app pode estar lendo.
 */
internal fun limparSobrasDaLoja(context: Context, agora: Long = System.currentTimeMillis()): Unit = synchronized(sobrasLimpas) {
    if (!sobrasLimpas.compareAndSet(false, true)) return@synchronized
    apagarSobrasDeExportacao(context.cacheDir)
    for (nome in listOf(RECEBIDA, COPIA_EM_USO)) File(File(context.cacheDir, PASTA_RECEBIDOS), nome).delete()
    File(context.cacheDir, PASTA_PARA_MANDAR).listFiles().orEmpty()
        .filter { agora - it.lastModified() > ARQUIVO_MANDADO_VALE_MS }
        .forEach { it.delete() }
}

/** Só para teste: o próximo uso volta a se comportar como o primeiro do processo. */
internal fun esquecerQueLimpouAsSobras() = sobrasLimpas.set(false)

/** "Apagar dados do aparelho" leva também o que ficou destas duas pastas e das cópias pela metade. */
internal fun apagarArquivosDaLoja(context: Context) {
    apagarSobrasDeExportacao(context.cacheDir)
    for (pasta in listOf(PASTA_RECEBIDOS, PASTA_PARA_MANDAR)) File(context.cacheDir, pasta).deleteRecursively()
}

private fun autoridade(context: Context) = "${context.packageName}.arquivos"

/** Monta a loja pronta e abre a escolha de para quem mandar. Lança [LojaProntaException] com o texto pronto. */
internal suspend fun mandarLojaPronta(context: Context, db: AppDatabase, comPix: Boolean) {
    val app = context.applicationContext ?: context
    val arquivo = withContext(Dispatchers.IO) {
        val json = gerarLojaPronta(db, comPix)
        val pasta = File(app.cacheDir, PASTA_PARA_MANDAR)
        pasta.mkdirs()
        // O anterior pode ter ido com a chave Pix.
        pasta.listFiles()?.forEach { it.delete() }
        File(pasta, nomeDoArquivo(db.store().settings()?.storeName.orEmpty())).apply { writeText(json) }
    }
    val uri = FileProvider.getUriForFile(app, autoridade(app), arquivo)
    val mandar = Intent(Intent.ACTION_SEND)
        // Tipo aberto: com o tipo exato, alguns aparelhos não mostram o WhatsApp para um .json.
        .setType("*/*")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    mandar.clipData = ClipData.newRawUri("", uri)
    val escolher = Intent.createChooser(mandar, "Mandar a loja pronta")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // O próprio Rango também abre este arquivo, e não faz sentido mandar para ele mesmo.
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(app, LojaProntaActivity::class.java)))
    app.startActivity(escolher)
}

internal fun nomeDoArquivo(loja: String): String {
    val limpo = loja.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().replace(Regex(" +"), " ").take(40).trim()
    return if (limpo.isEmpty()) "Loja pronta.json" else "Loja pronta - $limpo.json"
}

/** O arquivo que veio no toque (abrir) ou no "compartilhar" do outro app. */
internal fun arquivoDoIntent(intent: Intent?): Uri? = try {
    when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
        else -> null
    }
} catch (_: RuntimeException) {
    // Extra de outro app que nem se deixa ler.
    null
}
