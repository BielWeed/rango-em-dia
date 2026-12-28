package com.barberflow.app.data

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RobotAlerts
import com.barberflow.app.messaging.clearLocalDataAndStopRobotExtras
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

/** A marca durável: quando o arquivo se danificou, com que nome foi guardado e se a guarda deu certo. */
internal data class DanoNoBanco(
    val hora: Long,
    val arquivo: String,
    val guardado: Boolean = true,
    /** O primeiro arquivo guardado desde a última escolha da dona: num dano atrás do outro, é o que tem os dados da casa. */
    val origem: String = "",
)

/** Resultado de tentar tirar a marca de dano depois que a dona escolheu restaurar ou começar do zero. */
internal enum class SaidaDoDano {
    LIBERADO,
    MARCA_MANTIDA,
}

/**
 * O padrão do Android, quando o arquivo do banco está danificado, APAGA tudo em silêncio. Aqui ele é guardado ao lado,
 * o robô é desligado e fica uma marca para a tela avisar. Só o `onCorruption` muda: a abertura normal é a do framework.
 */
internal object BancoDanificado {
    private const val PREFERENCIAS = "banco_danificado"
    private const val SUFIXO = ".danificado-"
    private val LADOS = listOf("-wal", "-shm", "-journal")
    private const val CONJUNTOS_GUARDADOS = 2
    internal const val VALIDADE_GUARDADOS_MS: Long = 30L * 24L * 60L * 60L * 1_000L

    private val trava = Any()
    private val estado = MutableStateFlow<DanoNoBanco?>(null)
    @Volatile private var inicializado = false
    // Conexões já guardadas: um segundo aviso atrasado da mesma conexão não pode levar embora o arquivo novo.
    private val tratadas = Collections.newSetFromMap(WeakHashMap<SupportSQLiteDatabase, Boolean>())

    /** O arquivo foi trocado com uma conexão aberta: o Room não religa nela o aviso de mudança, e as listas parariam de atualizar. */
    private var trocadoEmUso = false

    private val renomearPadrao: (File, File) -> Boolean = { de, para -> de.renameTo(para) }
    private val reabrirAppPadrao: (Context) -> Unit = { context ->
        runCatching { Thread.sleep(300) } // O que foi gravado com apply() ainda pode estar a caminho do disco.
        runCatching {
            val tela = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: return@runCatching
            context.startActivity(Intent.makeRestartActivityTask(tela))
        }
        Runtime.getRuntime().exit(0)
    }

    /** Costura de teste: a troca de nome que pode falhar. */
    @Volatile internal var renomear: (File, File) -> Boolean = renomearPadrao

    /** Costura de teste: reabre o app num processo novo (não volta). */
    @Volatile internal var reabrirApp: (Context) -> Unit = reabrirAppPadrao

    /** Costura de teste: relógio usado para carimbar o dano e expirar arquivos guardados após 30 dias. */
    @Volatile internal var relogio: () -> Long = System::currentTimeMillis

    /** Costura de teste: a última gravação do arquivo de dados. */
    @Volatile internal var modificadoEm: (File) -> Long = File::lastModified

    val fabrica = SupportSQLiteOpenHelper.Factory { c ->
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(c.context)
                .name(c.name)
                .callback(Guarda(c.context, c.name, c.callback))
                .noBackupDirectory(c.useNoBackupDirectory)
                .allowDataLossOnRecovery(c.allowDataLossOnRecovery)
                .build(),
        )
    }

    internal class Guarda(
        private val context: Context,
        private val nome: String?,
        private val dono: SupportSQLiteOpenHelper.Callback,
    ) : SupportSQLiteOpenHelper.Callback(dono.version) {
        // Última conexão aberta neste helper: um aviso atrasado da conexão velha chega num invólucro novo,
        // já fechado, e não pode levar embora o arquivo novo que está em uso.
        private var ultimaAberta: SupportSQLiteDatabase? = null

        override fun onConfigure(db: SupportSQLiteDatabase) {
            synchronized(trava) { ultimaAberta = db }
            dono.onConfigure(db)
        }
        override fun onCreate(db: SupportSQLiteDatabase) = dono.onCreate(db)
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = dono.onUpgrade(db, oldVersion, newVersion)
        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = dono.onDowngrade(db, oldVersion, newVersion)
        override fun onOpen(db: SupportSQLiteDatabase) = dono.onOpen(db)
        override fun onCorruption(db: SupportSQLiteDatabase) {
            if (nome == null || nome == ":memory:") {
                dono.onCorruption(db)
            } else {
                guardar(context, db) { ultimaAberta }
            }
        }
    }

    /** Só para teste: devolve o singleton ao estado inicial para não vazar entre classes na mesma JVM. */
    internal fun resetForTest() = synchronized(trava) {
        estado.value = null
        inicializado = false
        trocadoEmUso = false
        tratadas.clear()
        renomear = renomearPadrao
        reabrirApp = reabrirAppPadrao
        relogio = System::currentTimeMillis
        modificadoEm = File::lastModified
    }

    /** A marca para a tela: acende também se o dano aparecer com o app aberto. */
    fun observar(context: Context): StateFlow<DanoNoBanco?> {
        if (inicializado) return estado
        val app = context.applicationContext ?: context
        synchronized(trava) {
            if (!inicializado) {
                estado.compareAndSet(null, ler(app))
                inicializado = true
            }
        }
        return estado
    }

    /** Há uma marca durável pendente no disco (sem abrir o banco)? Usado no caminho de boot para repor o aviso. */
    fun temDanoPendente(context: Context): Boolean {
        val app = context.applicationContext ?: context
        return synchronized(trava) { ler(app) != null }
    }

    /** Confere se a marca no disco ainda é a que a dona estava vendo (ou o mesmo dano concluindo uma guarda pendente). */
    internal fun aindaNaMesmaMarca(context: Context, vista: DanoNoBanco): Boolean {
        val app = context.applicationContext ?: context
        return synchronized(trava) { mesmaMarca(ler(app), vista) }
    }

    internal fun mesmaMarca(atual: DanoNoBanco?, vista: DanoNoBanco): Boolean =
        atual == vista || (atual != null && !vista.guardado && atual.guardado && atual.hora == vista.hora)

    /** Tira a marca só se ainda for a que a dona viu: um dano novo no meio do caminho fica. */
    fun tirar(context: Context, vista: DanoNoBanco): SaidaDoDano {
        val app = context.applicationContext ?: context
        val precisaReabrir = synchronized(trava) {
            if (!mesmaMarca(ler(app), vista) || !gravar(app, null)) return SaidaDoDano.MARCA_MANTIDA
            RobotAlerts(app).cancelDataDamaged()
            val emUso = trocadoEmUso
            if (!emUso) {
                estado.value = null
            }
            emUso
        }
        if (!precisaReabrir) return SaidaDoDano.LIBERADO
        reabrirApp(app)
        synchronized(trava) {
            if (ler(app) == null) {
                trocadoEmUso = false
                estado.value = null
            }
        }
        return SaidaDoDano.LIBERADO
    }

    /** Arquivos já guardados ao lado do banco [nome]. */
    fun guardados(context: Context, nome: String): List<File> {
        val app = context.applicationContext ?: context
        return aoLado(app.getDatabasePath(nome))
    }

    /**
     * Arquivos guardados têm dados de clientes e expiram 30 dias depois do dano.
     * Roda ao abrir o app; ignora arquivos com carimbo futuro (relógio atrasado) e nunca lança. Enquanto a dona não escolheu
     * não apaga nada: uma data errada do celular levaria a única cópia dos dados.
     */
    internal fun limparExpirados(
        context: Context,
        nome: String = AppDatabase.DATABASE_NAME,
    ) = synchronized(trava) {
        runCatching {
            val app = context.applicationContext ?: context
            if (ler(app) != null) return@runCatching
            val agora = relogio()
            val principal = app.getDatabasePath(nome)
            val prefixo = principal.name + SUFIXO
            for (arquivo in aoLado(principal)) {
                val hora = arquivo.name.removePrefix(prefixo).substringBefore('-').toLongOrNull() ?: continue
                if (agora >= hora && agora - hora >= VALIDADE_GUARDADOS_MS) {
                    arquivo.delete()
                }
            }
        }
    }

    private fun aoLado(principal: File): List<File> =
        principal.parentFile?.listFiles { f -> f.name.startsWith(principal.name + SUFIXO) }.orEmpty().toList()

    private fun preferencias(context: Context) = context.getSharedPreferences(PREFERENCIAS, Context.MODE_PRIVATE)

    private fun ler(context: Context): DanoNoBanco? {
        val p = preferencias(context)
        val arquivo = p.getString("arquivo", null) ?: return null
        return DanoNoBanco(
            hora = p.getLong("hora", 0L),
            arquivo = arquivo,
            guardado = p.getBoolean("guardado", arquivo.isNotEmpty()),
            origem = p.getString("origem", null).orEmpty(),
        )
    }

    private fun gravar(context: Context, dano: DanoNoBanco?): Boolean {
        val p = preferencias(context)
        val anterior = ler(context)
        fun montar(valor: DanoNoBanco?) = p.edit().clear().apply {
            if (valor != null) {
                putLong("hora", valor.hora)
                    .putString("arquivo", valor.arquivo)
                    .putBoolean("guardado", valor.guardado)
                    .putString("origem", valor.origem)
            }
        }
        if (montar(dano).commit()) return true
        // commit() muda a memória antes do disco e não desfaz ao falhar: repõe o que estava antes.
        montar(anterior).apply()
        return false
    }

    internal fun guardar(
        context: Context,
        db: SupportSQLiteDatabase,
        ultimaAberta: () -> SupportSQLiteDatabase? = { null },
    ): Unit = synchronized(trava) {
        if (db in tratadas) return
        if (!db.isOpen && ultimaAberta()?.isOpen == true) return
        val app = context.applicationContext ?: context
        val principal = File(requireNotNull(db.path))
        // Celular que voltou de bateria zerada com data antiga: vale a última gravação, senão o prazo já nasceria vencido.
        var horaArquivo = maxOf(relogio(), modificadoEm(principal), modificadoEm(File(principal.path + "-wal")))
        while (
            File(principal.path + SUFIXO + horaArquivo).exists() ||
            LADOS.any { File(principal.path + SUFIXO + horaArquivo + it).exists() }
        ) {
            horaArquivo++
        }
        val destino = File(principal.path + SUFIXO + horaArquivo)
        val anterior = ler(app)
        // Se um dano anterior não tinha conseguido guardar o arquivo (disco cheio), mantém a mesma hora ao concluir agora.
        val horaMarca = if (anterior != null && !anterior.guardado) anterior.hora else horaArquivo
        val origem = anterior?.origem.orEmpty()
        val danoPendente = DanoNoBanco(hora = horaMarca, arquivo = "", guardado = false, origem = origem)
        val danoGuardado = DanoNoBanco(hora = horaMarca, arquivo = destino.name, guardado = true, origem = origem.ifEmpty { destino.name })

        // Ordem que importa: marca durável primeiro; se nem ela gravar, nada foi mexido (nem robô, nem arquivo).
        if (!gravar(app, danoPendente)) {
            throw SQLiteException("Não deu para registrar o dano; nada foi movido")
        }

        // A partir daqui o dano está registrado: o robô fica desligado e o aviso sai mesmo se mover o arquivo falhar.
        runCatching {
            clearLocalDataAndStopRobotExtras(app) {
                MessagingSettings(app).run {
                    clearLocalData()
                    operationalEnabled = false
                }
            }
        }
        val aberta = db.isOpen
        if (aberta) {
            runCatching { db.close() }
            trocadoEmUso = true
        }

        try {
            // O SQLite pode já ter consumido o -wal ao fechar a conexão com defeito (as páginas válidas vão para o
            // arquivo principal). Guarda o que existir neste momento.
            mover(principal, destino)
        } catch (falha: Throwable) {
            // Não volta atrás na marca nem deixa o robô desligado sem explicação; o original não foi apagado.
            estado.value = danoPendente
            inicializado = true
            RobotAlerts(app).raiseDataDamaged()
            throw falha
        }

        if (aberta) tratadas.add(db)
        val marcaFinal = if (gravar(app, danoGuardado)) danoGuardado else danoPendente
        estado.value = marcaFinal
        inicializado = true
        RobotAlerts(app).raiseDataDamaged()
        val prefixo = principal.name + SUFIXO
        val chaveOrigem = danoGuardado.origem.removePrefix(prefixo)
        // Fica o de agora e, dos outros, o do primeiro dano ainda sem escolha da dona; se não houver, o maior.
        aoLado(principal).groupBy { it.name.removePrefix(prefixo).substringBefore('-') }
            .filterKeys { it != horaArquivo.toString() }
            .entries.sortedWith(
                compareByDescending<Map.Entry<String, List<File>>> { it.key == chaveOrigem }
                    .thenByDescending { c -> c.value.sumOf { it.length() } }
                    .thenByDescending { it.key.toLongOrNull() },
            )
            .drop(CONJUNTOS_GUARDADOS - 1)
            .forEach { conjunto -> conjunto.value.forEach { it.delete() } }
    }

    /** Tudo ou nada: renomeia; o que não renomear é copiado e só some depois de TODAS as cópias darem certo. */
    private fun mover(de: File, para: File) {
        val renomeados = mutableListOf<Pair<File, File>>()
        val copiados = mutableListOf<Pair<File, File>>()
        try {
            for (lado in listOf("") + LADOS) {
                val par = File(de.path + lado) to File(para.path + lado)
                if (!par.first.exists()) continue
                if (renomear(par.first, par.second)) {
                    renomeados += par
                } else {
                    copiados += par
                    par.first.copyTo(par.second)
                }
            }
            copiados.forEach {
                if (!it.first.delete() && it.first.exists()) throw SQLiteException("Arquivo copiado, mas o original não saiu")
            }
        } catch (falha: Exception) {
            // Um original que já saiu volta da cópia; só se apaga a cópia de quem continua no lugar.
            copiados.forEach { (original, copia) ->
                if (original.exists()) {
                    copia.delete()
                } else if (!copia.renameTo(original)) {
                    runCatching {
                        copia.copyTo(original)
                        copia.delete()
                    }
                }
            }
            renomeados.forEach { it.second.renameTo(it.first) }
            throw SQLiteException("Não deu para guardar o arquivo danificado; nada foi apagado", falha)
        }
    }
}
