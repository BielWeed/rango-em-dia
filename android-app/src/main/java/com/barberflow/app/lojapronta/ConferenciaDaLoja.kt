package com.barberflow.app.lojapronta

import android.content.Context
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BancoDanificado
import com.barberflow.app.data.DataMaintenanceLock
import java.io.IOException

/** O que a pessoa confere antes de o robô poder responder com uma loja que veio pronta. */
internal enum class PassoDaConferencia { HORARIO, TAXAS, PIX }

internal const val CONFIRA_A_LOJA_ANTES = "Antes de ligar o robô, confira o horário, as taxas e o Pix."

/**
 * A conferência que falta, guardada no aparelho: fechar o app no meio não pula nada. Fica fora de `messaging_settings`, que a própria
 * restauração limpa.
 */
internal class ConferenciaDaLoja(context: Context) {
    private val prefs = (context.applicationContext ?: context).getSharedPreferences("loja_pronta", Context.MODE_PRIVATE)

    fun faltam(): List<PassoDaConferencia> {
        val nomes = prefs.getStringSet(FALTAM, emptySet()).orEmpty()
        return PassoDaConferencia.entries.filter { it.name in nomes }
    }

    fun pendente(): Boolean = faltam().isNotEmpty()

    /** Gravado de verdade antes de voltar: se não gravar, quem chama não troca a loja nem segue adiante. */
    fun gravar(passos: List<PassoDaConferencia>) {
        val antes = faltam()
        if (guardar(passos)) return
        // commit() muda a memória antes do disco e não desfaz ao falhar: sem repor, o robô ligaria com a conferência pendente no disco.
        guardar(antes)
        throw IOException("a conferência da loja não foi gravada")
    }

    private fun guardar(passos: List<PassoDaConferencia>): Boolean = prefs.edit().apply {
        if (passos.isEmpty()) remove(FALTAM) else putStringSet(FALTAM, passos.mapTo(HashSet()) { it.name })
    }.commit()

    fun confirmar(passo: PassoDaConferencia) = gravar(faltam() - passo)

    /** A pessoa já disse que vai cadastrar à mão: a pergunta do arquivo não volta a cada abertura. */
    var vaiCadastrar: Boolean
        get() = prefs.getBoolean(VAI_CADASTRAR, false)
        set(value) { prefs.edit().putBoolean(VAI_CADASTRAR, value).commit() }

    private companion object {
        const val FALTAM = "faltam"
        const val VAI_CADASTRAR = "vai_cadastrar"
    }
}

/**
 * O app morreu entre gravar a conferência e gravar a loja: ficou conferência de uma loja que não entrou. Sem esquecê-la, a pessoa conferiria
 * uma loja em branco, e salvar algo ali faria o arquivo cair em "já tem um restaurante". Com uma troca em andamento não mexe em nada: a
 * loja pode estar entrando agora.
 */
internal suspend fun esquecerConferenciaSemLoja(context: Context, db: AppDatabase) {
    DataMaintenanceLock.withProcessingIfIdle {
        val conferencia = ConferenciaDaLoja(context)
        if (conferencia.pendente() && casaVazia(context, db)) conferencia.gravar(emptyList())
    }
}

/**
 * Celular sem nada da casa: o único em que o arquivo recebido pode entrar. Mais exigente que "sem cardápio, clientes nem pedidos": quem já
 * escreveu o nome ou um bairro também não perde nada calado. Banco danificado também parece vazio, e ali quem decide é a tela de dano.
 */
internal suspend fun casaVazia(context: Context, db: AppDatabase): Boolean {
    val semDados = db.dao().hasAnyBusinessData() == 0 && db.restaurante().casa() == null
    return semDados && BancoDanificado.observar(context).value == null
}
