package com.barberflow.app.adega.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_NAME
import com.barberflow.app.adega.domain.LojaRepository
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.StoreAvailability
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.UltimoPedido
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Bairro
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.cardapio.Problema
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.cardapio.conferirTurnos
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.cardapio.momento
import com.barberflow.app.data.AppDatabase
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * O que é só do restaurante, numa linha única. Fica fora de `store_settings` porque a tela de ajustes que veio da Adega regrava
 * aquela linha inteira, e apagaria em silêncio o que ela não conhece.
 * [cardapioJson]: cardápio e turnos, por [CardapioCodec]; `null` = ainda não montado. [fechadaPelaCasa]: `null` aberta, [SEMPRE]
 * até alguém abrir, ou o dia da casa (AAAA-MM-DD) do "só hoje". [pausadaAte]: `null` sem pausa, [ATE_EU_VOLTAR], ou a hora.
 */
@Entity(tableName = "restaurante")
data class RestauranteEntity(
    @PrimaryKey val singleton: Int = 1,
    val cardapioJson: String? = null,
    val entregaAtiva: Boolean = true,
    val retiradaAtiva: Boolean = false,
    val retiradaMinMinutes: Int = 20,
    val retiradaMaxMinutes: Int = 30,
    val enderecoDaCasa: String = "",
    val fechadaPelaCasa: String? = null,
    val pausadaAte: Long? = null,
) {
    init {
        require(singleton == 1) { "a casa é uma só" }
        require(retiradaMinMinutes in 1..600 && retiradaMaxMinutes in retiradaMinMinutes..600) { "prazo de retirada inválido" }
        require(enderecoDaCasa.length <= 200) { "endereço longo demais" }
        require(fechadaPelaCasa == null || fechadaPelaCasa == SEMPRE || runCatching { LocalDate.parse(fechadaPelaCasa) }.isSuccess) { "fechamento inválido" }
        require(pausadaAte == null || pausadaAte >= ATE_EU_VOLTAR) { "pausa inválida" }
    }

    fun casaAgora() = CasaAgora(
        fechada = fechadaPelaCasa?.let { Acabou(if (it == SEMPRE) null else LocalDate.parse(it)) },
        pausa = pausadaAte?.let { if (it == ATE_EU_VOLTAR) Pausa.AteEuVoltar else Pausa.Ate(Instant.ofEpochMilli(it)) },
    )

    companion object {
        const val SEMPRE: String = "SEMPRE"
        const val ATE_EU_VOLTAR: Long = -1L
    }
}

@Dao
interface RestauranteDao {
    @Query("SELECT * FROM restaurante WHERE singleton = 1") suspend fun casa(): RestauranteEntity?

    @Query("SELECT * FROM restaurante WHERE singleton = 1") fun casaFlow(): Flow<RestauranteEntity?>

    @Upsert suspend fun salvar(casa: RestauranteEntity)
}

/** O cardápio como está gravado. [Estragado]: há um texto que não abre; ele nunca é trocado por um cardápio vazio. */
sealed interface Guardado {
    data object Nenhum : Guardado
    data object Estragado : Guardado
    data class Pronto(val cardapio: CardapioDaCasa, val turnos: List<Turno>) : Guardado
}

sealed interface ResultadoDaMudanca {
    data object Gravada : ResultadoDaMudanca
    /** Nada foi gravado. [turnos]: ids dos turnos que não podem ficar assim. As duas vazias: o cardápio não abriria de volta. */
    data class Recusada(val problemas: List<Problema>, val turnos: List<String>) : ResultadoDaMudanca
    data object Estragado : ResultadoDaMudanca
}

private fun RestauranteEntity?.guardado(): Guardado {
    val texto = this?.cardapioJson ?: return Guardado.Nenhum
    return CardapioCodec.decode(texto)?.let { Guardado.Pronto(it.first, it.second) } ?: Guardado.Estragado
}

/** O que as telas da casa leem e mudam. Tudo dentro de transação, sempre sobre o que está gravado naquele instante. */
class RoomCasaRepository(private val db: AppDatabase) {
    fun observarCardapio(): Flow<Guardado> = db.restaurante().casaFlow().map { it?.cardapioJson }.distinctUntilChanged()
        .map { RestauranteEntity(cardapioJson = it).guardado() }

    fun observarCasa(): Flow<RestauranteEntity> = db.restaurante().casaFlow().map { it ?: RestauranteEntity() }

    suspend fun cardapio(): Guardado = db.restaurante().casa().guardado()

    /**
     * A tela manda a mudança, nunca o cardápio que ela leu: duas telas ao mesmo tempo não apagam uma o trabalho da outra. Só um
     * problema novo recusa: "acabou o feijão" funciona mesmo com um defeito antigo em outro item. Turno de cardápio apagado sai junto.
     */
    suspend fun mudar(f: (CardapioDaCasa, List<Turno>) -> Pair<CardapioDaCasa, List<Turno>>): ResultadoDaMudanca = db.withTransaction {
        val casa = db.restaurante().casa() ?: RestauranteEntity()
        val (antes, turnosAntes) = when (val g = casa.guardado()) {
            Guardado.Estragado -> return@withTransaction ResultadoDaMudanca.Estragado
            Guardado.Nenhum -> CardapioDaCasa() to emptyList()
            is Guardado.Pronto -> g.cardapio to g.turnos
        }
        val (depois, pedidos) = f(antes, turnosAntes)
        val ids = depois.cardapios.map { it.id }.toSet()
        val turnos = pedidos.filter { it.cardapioId in ids }
        val problemas = conferir(depois) - conferir(antes).toSet()
        val ruins = conferirTurnos(turnos) - conferirTurnos(turnosAntes).toSet()
        if (problemas.isNotEmpty() || ruins.isNotEmpty()) return@withTransaction ResultadoDaMudanca.Recusada(problemas, ruins)
        // Só grava o que abre de volta igual: um preço absurdo num item desligado passa na conferência e estragaria o cardápio inteiro.
        val texto = CardapioCodec.encode(depois, turnos)
        if (CardapioCodec.decode(texto) != depois to turnos) return@withTransaction ResultadoDaMudanca.Recusada(emptyList(), emptyList())
        db.restaurante().salvar(casa.copy(cardapioJson = texto))
        ResultadoDaMudanca.Gravada
    }

    /** Entrega, retirada e endereço. Cardápio, pausa e fechamento só mudam pelas funções deles. */
    suspend fun mudarCasa(f: (RestauranteEntity) -> RestauranteEntity) = db.withTransaction {
        val antes = db.restaurante().casa() ?: RestauranteEntity()
        db.restaurante().salvar(f(antes).copy(cardapioJson = antes.cardapioJson, fechadaPelaCasa = antes.fechadaPelaCasa, pausadaAte = antes.pausadaAte))
    }

    /** "Fechar agora": [soHoje] vale até as 6h, quando o dia da casa vira. */
    suspend fun fechar(soHoje: Boolean, agora: Instant) {
        val dia = if (soHoje) diaDaCasa(agora, resolveStoreTimeZone(db)).toString() else RestauranteEntity.SEMPRE
        estado { it.copy(fechadaPelaCasa = dia) }
    }

    /** Abre a casa e desfaz a pausa: quem tocou em "abrir" quer receber pedido. */
    suspend fun abrir() = estado { it.copy(fechadaPelaCasa = null, pausadaAte = null) }

    /** [ate] `null` = até eu voltar. */
    suspend fun pausar(ate: Instant?) = estado { it.copy(pausadaAte = ate?.toEpochMilli() ?: RestauranteEntity.ATE_EU_VOLTAR) }

    suspend fun voltarDaPausa() = estado { it.copy(pausadaAte = null) }

    private suspend fun estado(f: (RestauranteEntity) -> RestauranteEntity) = db.withTransaction {
        db.restaurante().salvar(f(db.restaurante().casa() ?: RestauranteEntity()))
    }
}

/** A casa de verdade para a conversa. Sem cardápio, ou com ele estragado, nada está à venda: o robô age como casa fechada. */
class RoomLojaRepository(private val db: AppDatabase, private val pedidos: OrderStore = OrderStore(db)) : LojaRepository {
    override suspend fun loja(clientId: String, agora: Long): LojaNoTurno = db.withTransaction { lojaDoBanco(Instant.ofEpochMilli(agora)) }

    override suspend fun ultimo(clientId: String): UltimoPedido? = pedidos.ultimoDoRestaurante(clientId)

    override suspend fun gravar(chave: String, clientId: String, conversationId: String?, pedido: Pedido, agora: Long): ResultadoDaGravacao =
        pedidos.gravarDoRestaurante(chave, clientId, conversationId, pedido, agora) { lojaDoBanco(Instant.ofEpochMilli(agora)) }

    private suspend fun lojaDoBanco(agora: Instant): LojaNoTurno {
        val casa = db.restaurante().casa() ?: RestauranteEntity()
        val guardado = casa.guardado() as? Guardado.Pronto ?: Guardado.Pronto(CardapioDaCasa(), emptyList())
        val ajustes = db.store().settings()?.toDomain() ?: StoreSettings()
        val fuso = resolveStoreTimeZone(db)
        val estado = casa.casaAgora()
        val bairros = db.store().neighborhoods().filter { it.active }.map { Bairro(it.id, it.name, it.deliveryFeeCents) } +
            listOfNotNull(ajustes.cityDeliveryFeeCents?.let { Bairro(CITY_NEIGHBORHOOD_ID, CITY_NEIGHBORHOOD_NAME, it) })
        val vendeAlcool = StoreAvailability.alcoholAllowed(ajustes, agora.atZone(fuso).toLocalTime())
        return LojaNoTurno(
            casa = casaNoTurno(guardado.cardapio, guardado.turnos, estado, agora, fuso, vendeAlcool),
            agora = agora,
            voltaAs = momento(guardado.cardapio.cardapios, guardado.turnos, estado, agora, fuso).voltaAs,
            nome = ajustes.storeName,
            entrega = Prazo(ajustes.estimatedDeliveryMinMinutes, ajustes.estimatedDeliveryMaxMinutes).takeIf { casa.entregaAtiva },
            retirada = Prazo(casa.retiradaMinMinutes, casa.retiradaMaxMinutes).takeIf { casa.retiradaAtiva },
            enderecoDaCasa = casa.enderecoDaCasa,
            bairros = bairros,
            minimoCents = ajustes.minOrderCents,
            pagamentos = setOfNotNull(
                Pagamento.PIX.takeIf { ajustes.acceptPix && ajustes.pixKey.isNotBlank() },
                Pagamento.CARTAO.takeIf { ajustes.acceptCardOnDelivery },
                Pagamento.DINHEIRO.takeIf { ajustes.acceptCash },
            ),
            pixChave = ajustes.pixKey,
            pixTitular = ajustes.pixHolderName,
        )
    }
}
