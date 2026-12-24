package com.barberflow.app.messaging

import android.database.SQLException
import android.database.sqlite.SQLiteConstraintException
import com.barberflow.app.data.InboundEventEntity
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

/**
 * O turno de UMA conversa lançou erro: só ela vai para a casa, e o robô segue com as outras (decisão de 24/12/2026).
 * Aqui moram os textos, as marcas e a regra do que pode ser isolado; quem grava é o [OperationalMessageProcessor].
 */
internal object ErroNaConversa {
    const val COM_CARRINHO = "Tive um problema neste pedido, e ele *ainda não foi confirmado*. Já avisei a casa, e alguém vai continuar por aqui." +
        "\n\nPara começar de novo com o atendimento automático, mande 0."
    const val SEM_CARRINHO = "Tive um problema por aqui. Já avisei a casa, e alguém vai continuar esta conversa." +
        "\n\nPara começar de novo com o atendimento automático, mande 0."
    const val DE_NOVO = "O problema voltou. Já avisei a casa, e alguém vai continuar por aqui."

    /** O lembrete de sempre manda "0", que na segunda vez não vale. */
    const val LEMBRETE_SEM_ZERO = "A casa já foi avisada e vai te responder em breve."

    /** Errar de novo dentro deste prazo é "o problema voltou"; pelo mesmo prazo, contado desse segundo erro, só a dona devolve. */
    const val DE_NOVO_EM_MS = 24 * 60 * 60_000L

    fun texto(deNovo: Boolean, comCarrinho: Boolean): String = when {
        deNovo -> DE_NOVO
        comCarrinho -> COM_CARRINHO
        else -> SEM_CARRINHO
    }

    fun tituloDoAviso(nome: String, deNovo: Boolean): String {
        val quem = nome.trim().takeUnless { StoreRequestAlerts.isPlaceholderName(it) } ?: "um cliente"
        return if (deNovo) "O robô parou de novo na conversa de $quem" else "O robô parou na conversa de $quem"
    }

    fun textoDoAviso(deNovo: Boolean, comCarrinho: Boolean): String = when {
        deNovo -> "Atenda este cliente pelo WhatsApp até o fim. Os outros clientes seguem atendidos."
        comCarrinho -> "O pedido ainda não foi confirmado. Continue pelo WhatsApp. Os outros clientes seguem atendidos."
        else -> "Continue pelo WhatsApp. Os outros clientes seguem atendidos."
    }

    /**
     * Marca em `inbound_events` com a hora do último erro da conversa: sem coluna nova e na mesma transação do isolamento. Leva só o id
     * interno da conversa, uma por conversa; não é podada por idade (tem ':') nem vai na cópia de segurança.
     */
    fun marca(conversationId: String): String = "erro:$conversationId"

    /** Marca do segundo erro em 24 h. Vale só para a espera que ele abriu: a hora dela é a mesma do `attentionAt` do vínculo. */
    fun marcaDeNovo(conversationId: String): String = "$PREFIXO_DE_NOVO$conversationId"

    const val PREFIXO_DE_NOVO = "erro-de-novo:"

    /** ';' vem logo depois de ':' na tabela de caracteres: o intervalo pega todas as chaves com o prefixo. */
    const val DEPOIS_DO_PREFIXO_DE_NOVO = "erro-de-novo;"

    /** Esta espera é a do segundo erro ([marcadaDeNovo] tem a hora dela) e ainda não deu 24 h: nem o "0" nem o tempo a devolvem. */
    fun soADonaDevolve(marcadaDeNovo: Long?, attentionAt: Long?, agora: Long): Boolean =
        marcadaDeNovo != null && marcadaDeNovo == attentionAt && recente(marcadaDeNovo, agora)

    /** As conversas em que [soADonaDevolve] vale agora, para a tela Clientes não prometer outra volta. */
    fun conversasQueSoADonaDevolve(marcas: List<InboundEventEntity>, bindings: List<ConversationBinding>, agora: Long): Set<String> {
        if (marcas.isEmpty()) return emptySet()
        val horas = marcas.associate { it.eventKey to it.receivedAt }
        return bindings.filter { soADonaDevolve(horas[marcaDeNovo(it.conversationId)], it.attentionAt, agora) }
            .mapTo(HashSet()) { it.conversationId }
    }

    /** [marcada] há menos de 24 h? Um pouco no futuro (relógio acertado) ainda conta; muito no futuro, não. */
    fun recente(marcada: Long?, agora: Long): Boolean =
        marcada != null && agora - marcada in -FUTURE_GENERATION_TOLERANCE_MS until DE_NOVO_EM_MS

    /**
     * O erro é só desta conversa? Banco ou disco ruim, falta de memória e cancelamento nunca são, nem como causa de outro erro.
     * `SQLiteConstraintException` é o dado desta conversa que não coube na regra da tabela: o banco está bom.
     */
    fun soDestaConversa(erro: Throwable): Boolean =
        (erro is Exception || erro is StackOverflowError) && !temCausaDaCasa(erro, 0)

    private fun temCausaDaCasa(erro: Throwable, nivel: Int): Boolean {
        if (nivel > MAX_CAUSAS) return false
        if (erro is CancellationException || erro is OutOfMemoryError || erro is IOException) return true
        val doBanco = erro is SQLException || erro.javaClass.name.startsWith("android.database.")
        if (doBanco && erro !is SQLiteConstraintException) return true
        return erro.cause?.let { temCausaDaCasa(it, nivel + 1) } == true || erro.suppressed.any { temCausaDaCasa(it, nivel + 1) }
    }

    /**
     * O erro como a fila sabe parar: ela só pega `Exception`, e um `StackOverflowError` solto derrubaria o aplicativo em vez de pausar
     * o robô e avisar a dona. O resto (inclusive `OutOfMemoryError`) sobe como veio.
     */
    fun paraTudo(erro: Throwable): Throwable =
        if (erro is StackOverflowError) IllegalStateException("Estouro de pilha no turno", erro) else erro

    /** "Arquivo.kt:123" do ponto do nosso código mais perto do erro. Nunca a mensagem do erro, que pode citar o cliente. */
    fun ponto(erro: Throwable): String {
        val pilha = erro.stackTrace
        val onde = pilha.firstOrNull { it.className.startsWith("com.barberflow.app.") } ?: pilha.firstOrNull() ?: return "?"
        return "${onde.fileName ?: "?"}:${onde.lineNumber}"
    }

    private const val MAX_CAUSAS = 10
}

/**
 * Conversas diferentes que erraram sem nenhum cliente atendido no meio: três em até 30 minutos é defeito do robô, e não de uma conversa.
 * Só na memória do processo (o processador nasce de novo a cada mensagem). Religar o robô zera ([MessagingSettings.paused]).
 */
internal object ErrosSeguidos {
    const val LIMITE = 3
    const val JANELA_MS = 30 * 60_000L
    private val ultimoErro = HashMap<String, Long>()

    /** Soma o erro desta conversa (a mesma de novo não soma) e diz se é hora de parar tudo. */
    @Synchronized
    fun somar(conversationId: String, agora: Long): Boolean {
        ultimoErro.values.removeAll { abs(agora - it) > JANELA_MS }
        ultimoErro[conversationId] = agora
        return ultimoErro.size >= LIMITE
    }

    @Synchronized
    fun zerar() = ultimoErro.clear()
}
