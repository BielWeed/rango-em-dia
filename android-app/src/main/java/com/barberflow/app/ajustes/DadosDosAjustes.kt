package com.barberflow.app.ajustes

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.OperationalExecutionState
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.ui.SheetSaveTracker
import com.barberflow.app.adega.ui.applyPixGuard
import com.barberflow.app.adega.ui.rememberSheetSaveTracker
import com.barberflow.app.conversation.ConversationStyles
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.lojapronta.Cartao
import com.barberflow.app.safeDatabaseFlow
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.runInsideOverlay
import com.barberflow.app.ui.updateScreenAfterSave
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** O que a dona já preencheu, lido de uma vez: as telas dos Ajustes só mostram e mudam isto. */
internal class DadosDosAjustes(
    /** `null`: a loja nunca foi salva. */
    val cadastrada: StoreSettingsEntity?,
    val casa: RestauranteEntity,
    val cardapio: Guardado,
    val bairros: List<Neighborhood>,
    val comEmojis: Boolean,
) {
    val loja: StoreSettings = cadastrada?.toDomain() ?: StoreSettings()
}

internal fun observarAjustes(db: AppDatabase): Flow<DadosDosAjustes> {
    val casas = RoomCasaRepository(db)
    return combine(
        db.store().settingsFlow(),
        casas.observarCasa(),
        casas.observarCardapio(),
        RoomStoreRepository(db).observeNeighborhoods(),
        db.dao().conversationPreferencesFlow(),
    ) { loja, casa, cardapio, bairros, preferencias ->
        DadosDosAjustes(loja, casa, cardapio, bairros, ConversationStyles.usesDecorativeEmojis(preferencias?.stylePresetId ?: ConversationStyles.PADRAO))
    }
}

/** Mostra [conteudo] quando a leitura chega. Se ela falhar, oferece tentar de novo em vez de mostrar valores que não são os da casa. */
@Composable
internal fun ComOsAjustes(
    db: AppDatabase,
    /** Numa página, o aviso de falha também tem título e seta. */
    naFalha: @Composable (aviso: @Composable () -> Unit) -> Unit = { it() },
    conteudo: @Composable (DadosDosAjustes) -> Unit,
) {
    var tentativa by remember(db) { mutableIntStateOf(0) }
    var falhou by remember(db, tentativa) { mutableStateOf(false) }
    val dados: DadosDosAjustes? by remember(db, tentativa) {
        safeDatabaseFlow({ observarAjustes(db) }, { falhou = true })
    }.collectAsState(initial = null)
    val lidos = dados
    if (falhou) naFalha {
        Cartao(
            {
                Text(
                    text = "Não foi possível carregar as configurações da casa.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            },
            {
                OutlinedButton(
                    onClick = { tentativa += 1 },
                    modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 48.dp),
                ) { Text("Tentar novamente") }
            },
        )
    } else if (lidos != null) {
        conteudo(lidos)
    }
}

internal const val SEM_ENTREGA_NEM_RETIRADA = "Sem entrega e sem retirada, o robô não fecha pedido."
internal const val SEM_PAGAMENTO = "Sem nenhuma forma de pagamento, o robô não fecha pedido."

private fun StoreSettings.recebe() = PaymentMethod.entries.any { accepts(it) }

/** Muda só o que [mudar] diz, sobre o que está gravado naquele instante. Devolve o aviso que a dona precisa ler, ou `null`. */
internal suspend fun mudarLoja(
    db: AppDatabase,
    avisar: suspend (antes: StoreSettings, depois: StoreSettings) -> String? = { _, _ -> null },
    mudar: (StoreSettings) -> StoreSettings,
): String? {
    val repo = RoomStoreRepository(db)
    val antes = repo.settings()
    val depois = applyPixGuard(antes, mudar(antes))
    val ressalva = avisar(antes, depois.settings)
    repo.saveSettings(depois.settings)
    val desligou = depois.notice ?: SEM_PAGAMENTO.takeIf { antes.recebe() && !depois.settings.recebe() }
    return listOfNotNull(ressalva, desligou).ifEmpty { null }?.joinToString(" ")
}

/** O mesmo para o que mora na casa: entrega, retirada, endereço, cozinha e o jeito de escolher. */
internal suspend fun mudarCasa(
    db: AppDatabase,
    avisar: (antes: RestauranteEntity, depois: RestauranteEntity) -> String? = { _, _ -> null },
    mudar: (RestauranteEntity) -> RestauranteEntity,
): String? {
    var aviso: String? = null
    RoomCasaRepository(db).mudarCasa { antes -> mudar(antes).also { aviso = avisar(antes, it) } }
    return aviso
}

internal fun semJeitoDeReceber(casa: RestauranteEntity): String? =
    SEM_ENTREGA_NEM_RETIRADA.takeIf { !casa.entregaAtiva && !casa.retiradaAtiva }

/** Chave liga/desliga: grava na hora. Girar no meio não perde a gravação nem o aviso dela. */
internal fun ScreenHost.gravarNaHora(mensagem: String, gravar: suspend () -> String?) = execute {
    finishDespiteRotation { gravar() }?.let { throw FeedbackNotice(it) }
    mensagem
}

/** Botão "Salvar" de uma página: se falhar, o motivo fica na página; se gravar, a página fecha, mesmo que a tela tenha girado no meio. */
internal class GravacaoDaPagina(
    private val host: ScreenHost,
    private val execucao: OperationalExecutionState?,
    private val erroGuardado: MutableState<String>,
    private val acompanha: SheetSaveTracker,
    private val aoGravar: () -> Unit,
) {
    val erro: String get() = erroGuardado.value

    fun mexeu() {
        acompanha.clear()
        erroGuardado.value = ""
    }

    fun gravar(mensagem: String, gravar: suspend () -> String?) {
        erroGuardado.value = ""
        acompanha.arm()
        host.execute {
            var aviso: String? = null
            val resultado = runInsideOverlay(onError = { acompanha.clear(); erroGuardado.value = it }) {
                aviso = finishDespiteRotation { gravar() }
                execucao?.markCommitted()
                updateScreenAfterSave { acompanha.clear(); aoGravar() }
                mensagem
            }
            aviso?.let { throw FeedbackNotice(it) }
            resultado
        }
    }
}

@Composable
internal fun rememberGravacao(host: ScreenHost, aoGravar: () -> Unit): GravacaoDaPagina {
    val erro = rememberSaveable { mutableStateOf("") }
    val fechar by rememberUpdatedState(aoGravar)
    val acompanha = rememberSheetSaveTracker(
        busy = host.busy,
        onCommitted = { _, _ -> fechar() },
        onFailed = { _, motivo -> erro.value = motivo },
    )
    return GravacaoDaPagina(host, LocalOperationalExecutionState.current, erro, acompanha) { fechar() }
}
