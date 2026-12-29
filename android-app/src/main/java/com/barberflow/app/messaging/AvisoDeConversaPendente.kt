package com.barberflow.app.messaging

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.contatos.gravarMarcaComHora
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.DataMaintenanceLock
import kotlinx.coroutines.CancellationException

/**
 * O aviso de uma conversa ("quer falar com a casa", alergia, comprovante, robô que errou) que não saiu porque o Android matou o app entre
 * gravar e avisar: o cliente lia "já avisei a casa" e a casa nunca ouvia. É o par de [AvisoRecuperavel], que cuida do pedido novo.
 *
 * A marca mora em `inbound_events`, na MESMA transação do lote: lote desfeito não deixa marca, lote gravado sempre deixa. É riscada depois
 * que [OwnerNoticeDelivery] entrega, e o que sobrou sai pelos mesmos ganchos do pedido. Na dúvida se o aviso saiu, sai de novo. Sem nome nem
 * texto do cliente: só o tipo, os números do assunto e o código da conversa.
 */
internal object AvisoDeConversaPendente {
    private const val TAG = "AvisoDeConversaPendente"
    internal const val PREFIXO = "aviso_conversa:"
    /** ';' vem logo depois de ':' na tabela de caracteres: o intervalo pega todas as chaves com o prefixo. */
    private const val DEPOIS_DO_PREFIXO = "aviso_conversa;"
    private const val ARQUIVO = "aviso_de_conversa"
    private const val HA_PENDENTE = "ha_pendente"
    /** Mais novo que isto pode estar saindo agora, pelo próprio robô: espera o alarme de 35 segundos. */
    private const val SAINDO_MS = 20_000L
    private const val VALE_MS = 24 * 60 * 60_000L

    /** Barato, sem abrir o banco: pode haver aviso por dar. */
    fun haPendente(context: Context): Boolean = arquivo(context).getBoolean(HA_PENDENTE, false)

    private fun arquivo(context: Context) = context.getSharedPreferences(ARQUIVO, Context.MODE_PRIVATE)

    /** Chamado DENTRO da transação do lote. */
    suspend fun vaiGravar(context: Context, db: AppDatabase, avisos: List<OwnerNotice>) {
        var anotou = false
        for (aviso in avisos) {
            val chave = chaveDe(aviso) ?: continue
            gravarMarcaComHora(db.dao(), chave, horaDe(aviso))
            anotou = true
        }
        if (!anotou) return
        try {
            arquivo(context).edit().putBoolean(HA_PENDENTE, true).commit()
            AvisoRecuperavel.marcarAlarme(context)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui marcar o alarme do aviso: ${error.javaClass.simpleName}")
        }
    }

    /** O aviso saiu, ou já não faz falta. Nunca lança. */
    suspend fun entregue(context: Context, db: AppDatabase, aviso: OwnerNotice) {
        val chave = chaveDe(aviso) ?: return
        if (!haPendente(context)) return
        try {
            db.withTransaction {
                db.dao().deleteInboundEvent(chave)
                esquecerSeVazio(context, db)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "não consegui riscar o aviso: ${error.javaClass.simpleName}")
        }
    }

    /** Dá os avisos que ficaram. Quem chama é [AvisoRecuperavel], uma conferência por vez. */
    suspend fun conferir(context: Context, db: AppDatabase, agora: Long) {
        if (!haPendente(context) || DataMaintenanceLock.isMaintenanceActive) return
        var saindo = false
        for (chave in db.dao().chavesDeEventos(PREFIXO, DEPOIS_DO_PREFIXO)) {
            val idade = agora - (db.dao().inboundEventAt(chave) ?: continue)
            // Relógio do celular que voltou um pouco conta como agora; muito fora disso não se sabe de quando é.
            if (idade in -SAINDO_MS until SAINDO_MS) {
                saindo = true
                continue
            }
            val aviso = if (idade in -VALE_MS..VALE_MS) avisoDe(chave, agora) else null
            if (aviso == null) db.dao().deleteInboundEvent(chave) else OwnerNoticeDelivery.deliver(context, db, aviso)
        }
        // Na mesma transação: um lote que esteja gravando agora só anota antes ou depois disto, nunca no meio.
        db.withTransaction { esquecerSeVazio(context, db) }
        // O que falhou espera o próximo gancho: um alarme atrás do outro só gastaria bateria.
        if (saindo) AvisoRecuperavel.marcarAlarme(context)
    }

    private suspend fun esquecerSeVazio(context: Context, db: AppDatabase) {
        if (db.dao().chavesDeEventos(PREFIXO, DEPOIS_DO_PREFIXO).isNotEmpty()) return
        arquivo(context).edit().remove(HA_PENDENTE).commit()
        AvisoRecuperavel.soltarAlarmeSeNadaFalta(context)
    }

    private fun horaDe(aviso: OwnerNotice): Long = when (aviso) {
        is OwnerNotice.StoreRequested -> aviso.at
        is OwnerNotice.AssuntoNaEspera -> aviso.at
        is OwnerNotice.RoboParou -> aviso.at
        is OwnerNotice.PrecisaOlhar -> aviso.at
        else -> 0L
    }

    /** `null`: aviso que se recupera por outro caminho ou não faz falta. O código da conversa vai por último porque tem ':'. */
    internal fun chaveDe(aviso: OwnerNotice): String? = when (aviso) {
        is OwnerNotice.StoreRequested -> "${PREFIXO}casa:${numeros(aviso.assuntos)}:${aviso.conversationId}"
        is OwnerNotice.AssuntoNaEspera -> "${PREFIXO}assunto:${numeros(aviso.assuntos)};${aviso.pedido ?: ""}:${aviso.conversationId}"
        is OwnerNotice.RoboParou -> "${PREFIXO}parou:${bit(aviso.comCarrinho)};${bit(aviso.deNovo)};${bit(aviso.lembrete)}:${aviso.conversationId}"
        is OwnerNotice.PrecisaOlhar -> "${PREFIXO}olhar:${aviso.motivo.name};${aviso.pedido ?: ""};${bit(aviso.escrito)}:${aviso.conversationId}"
        else -> null
    }

    /** O aviso da marca, com a hora de [agora]; `null` se não der para ler (marca de outra versão). */
    internal fun avisoDe(chave: String, agora: Long): OwnerNotice? {
        val partes = chave.removePrefix(PREFIXO).split(':', limit = 3)
        if (partes.size != 3 || partes[2].isBlank()) return null
        val dados = partes[1].split(';')
        val conversa = partes[2]
        return when (partes[0]) {
            "casa" -> OwnerNotice.StoreRequested(conversa, agora, assuntos(dados[0]))
            "assunto" -> assuntos(dados[0]).takeIf { it.isNotEmpty() }?.let { OwnerNotice.AssuntoNaEspera(conversa, it, agora, dados.getOrNull(1)?.toIntOrNull()) }
            "parou" -> if (dados.size != 3) null else OwnerNotice.RoboParou(conversa, dados[0] == "1", dados[1] == "1", agora, dados[2] == "1")
            "olhar" -> AttentionReason.entries.firstOrNull { it.name == dados[0] }?.takeIf { dados.size == 3 }
                ?.let { OwnerNotice.PrecisaOlhar(conversa, it, agora, dados[1].toIntOrNull(), dados[2] == "1") }
            else -> null
        }
    }

    private fun numeros(assuntos: List<AssuntoGrave>) = assuntos.joinToString(",") { it.numero.toString() }
    private fun assuntos(texto: String) = texto.split(',').mapNotNull { n -> AssuntoGrave.entries.firstOrNull { it.numero.toString() == n } }
    private fun bit(valor: Boolean) = if (valor) "1" else "0"
}
