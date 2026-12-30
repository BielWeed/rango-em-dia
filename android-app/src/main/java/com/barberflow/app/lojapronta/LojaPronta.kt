package com.barberflow.app.lojapronta

import androidx.room.withTransaction
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.data.CardapioCodec
import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.StoreHoursEntity
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.data.abrirCardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Não dá para montar o arquivo; [message] já é o texto para a dona. */
internal class LojaProntaException(message: String) : IllegalStateException(message)

internal const val LOJA_PRONTA_SEM_CARDAPIO = "Cadastre o cardápio antes de mandar a loja."
internal const val LOJA_PRONTA_CARDAPIO_ESTRAGADO = "O cardápio não abriu. Veja a tela Cardápio antes de mandar a loja."

/**
 * O arquivo "loja pronta": o restaurante sem ninguém dentro, para quem instala em outro celular. É uma cópia comum (mesma versão de
 * formato) com o campo [LocalDataTransfer.CAMPO_LOJA_PRONTA] na raiz, que versões antigas ignoram.
 *
 * Montado pela lista do que ENTRA, campo por campo, e nunca copiando tabela: tabela ou coluna nova não vaza sozinha. Clientes, apagados,
 * conversas, pedidos e marcas do dono não são nem lidos. As tabelas que a leitura exige vão vazias.
 */
internal suspend fun gerarLojaPronta(db: AppDatabase, comPix: Boolean, agora: Instant = Instant.now()): String {
    val json = db.withTransaction {
        val casa = db.restaurante().casa() ?: throw LojaProntaException(LOJA_PRONTA_SEM_CARDAPIO)
        val texto = casa.cardapioJson ?: throw LojaProntaException(LOJA_PRONTA_SEM_CARDAPIO)
        val (cardapio, turnos) = abrirCardapio(texto) ?: throw LojaProntaException(LOJA_PRONTA_CARDAPIO_ESTRAGADO)
        val limpo = CardapioCodec.encode(semEstadoDoMomento(cardapio), turnos)
        val tabelas = JSONObject()
        for (vazia in listOf("clients", "categories", "products", "product_variants", "orders", "order_items", "order_events")) {
            tabelas.put(vazia, JSONArray())
        }
        tabelas.put("neighborhoods", JSONArray(db.store().neighborhoods().map(::bairro)))
        tabelas.put("store_settings", JSONArray(listOfNotNull(db.store().settings()?.let { ajustes(it, comPix) })))
        tabelas.put("store_hours", JSONArray(db.store().hours().map(::horario)))
        tabelas.put("restaurante", JSONArray(listOf(restaurante(casa, limpo))))
        tabelas.put("bot_settings", JSONArray(listOfNotNull(db.dao().settingsValue()?.let(::robo))))
        tabelas.put("conversation_preferences", JSONArray(listOfNotNull(db.dao().conversationPreferences()?.let(::jeitoDeFalar))))
        JSONObject()
            .put("application", LocalDataTransfer.APPLICATION_NAME)
            .put("databaseVersion", LocalDataTransfer.BACKUP_FORMAT_VERSION)
            .put("exportedAt", agora.toString())
            .put(LocalDataTransfer.CAMPO_LOJA_PRONTA, true)
            .put("tables", tabelas)
            .toString()
    }
    // Só sai arquivo que abre: quem recebe está longe e não tem como consertar.
    LocalDataTransfer(db).validateBackup(json)
    return json
}

/** O cardápio sem o que é de hoje: "acabou" de item e de opção, e cardápio fechado na mão. */
internal fun semEstadoDoMomento(c: CardapioDaCasa): CardapioDaCasa = c.copy(
    cardapios = c.cardapios.map { it.copy(fechado = null) },
    itens = c.itens.map { it.copy(acabou = null) },
    lista = c.lista.map { it.copy(acabou = null) },
)

private fun Boolean.numero() = if (this) 1 else 0

private fun bairro(b: NeighborhoodEntity) = JSONObject()
    .put("id", b.id)
    .put("name", b.name)
    .put("deliveryFeeCents", b.deliveryFeeCents)
    .put("sortOrder", b.sortOrder)
    .put("active", b.active.numero())

private fun ajustes(s: StoreSettingsEntity, comPix: Boolean) = JSONObject()
    .put("singleton", 1)
    .put("storeName", s.storeName)
    .put("isOpen", s.isOpen.numero())
    .put("useSchedule", s.useSchedule.numero())
    .put("alcoholCutoffEnabled", s.alcoholCutoffEnabled.numero())
    .put("alcoholStartMinute", s.alcoholStartMinute)
    .put("alcoholEndMinute", s.alcoholEndMinute)
    .put("minOrderCents", s.minOrderCents)
    .put("estimatedDeliveryMinMinutes", s.estimatedDeliveryMinMinutes)
    .put("estimatedDeliveryMaxMinutes", s.estimatedDeliveryMaxMinutes)
    .put("acceptPix", s.acceptPix.numero())
    .put("acceptCardOnDelivery", s.acceptCardOnDelivery.numero())
    .put("acceptCash", s.acceptCash.numero())
    .put("pixKey", if (comPix) s.pixKey else "")
    .put("pixHolderName", if (comPix) s.pixHolderName else "")
    // Exigir Pix antes sem chave deixaria o cliente novo sem como pagar.
    .put("newNumberPixFirst", (s.newNumberPixFirst && comPix && s.pixKey.isNotBlank()).numero())
    .put("maxOpenOrdersPerClient", s.maxOpenOrdersPerClient)
    .put("maxUnitsPerItem", s.maxUnitsPerItem)
    .put("inactiveClientRetentionDays", s.inactiveClientRetentionDays)
    .put("nextOrderNumber", 1)
    .put("cityDeliveryFeeCents", s.cityDeliveryFeeCents ?: JSONObject.NULL)

private fun horario(h: StoreHoursEntity) = JSONObject()
    .put("id", h.id)
    .put("dayOfWeek", h.dayOfWeek)
    .put("openMinute", h.openMinute)
    .put("closeMinute", h.closeMinute)

/** Sem fechamento, pausa e atraso: são da casa de onde o arquivo saiu, naquela hora. */
private fun restaurante(r: RestauranteEntity, cardapioJson: String) = JSONObject()
    .put("singleton", 1)
    .put("cardapioJson", cardapioJson)
    .put("entregaAtiva", r.entregaAtiva.numero())
    .put("retiradaAtiva", r.retiradaAtiva.numero())
    .put("retiradaMinMinutes", r.retiradaMinMinutes)
    .put("retiradaMaxMinutes", r.retiradaMaxMinutes)
    .put("enderecoDaCasa", r.enderecoDaCasa)
    .put("umPorVez", r.umPorVez.numero())
    .put("mandarParaCozinha", r.mandarParaCozinha.numero())
    .put("telefoneDaCozinha", r.telefoneDaCozinha)

private fun robo(b: BotSettingsEntity) = JSONObject().put("singleton", 1).put("paused", 1).put("timezone", b.timezone)

private fun jeitoDeFalar(p: ConversationPreferencesEntity) = JSONObject()
    .put("singleton", 1)
    .put("timeoutMinutes", p.timeoutMinutes)
    .put("stylePresetId", p.stylePresetId)
