package com.barberflow.app.adega.data

import androidx.room.ColumnInfo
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
import com.barberflow.app.cardapio.FIM_DO_DIA_MINUTO
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.cardapio.Problema
import com.barberflow.app.cardapio.TOLERANCIA
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.VIRADA_MINUTO
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.cardapio.conferirTurnos
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.cardapio.momento
import com.barberflow.app.cardapio.temEntrega
import com.barberflow.app.conversation.ConversationStyles
import com.barberflow.app.data.AppDatabase
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * O que é só do restaurante, numa linha única. Fica fora de `store_settings` porque a tela de ajustes que veio da Adega regrava
 * aquela linha inteira, e apagaria em silêncio o que ela não conhece.
 * [cardapioJson]: cardápio e turnos, por [CardapioCodec]; `null` = ainda não montado. [fechadaPelaCasa]: `null` aberta, [SEMPRE]
 * até alguém abrir, ou o último dia da casa fechado (AAAA-MM-DD, inclusive: "só hoje" guarda hoje; volta marcada guarda o dia anterior).
 * [pausadaAte]: `null` sem pausa, [ATE_EU_VOLTAR], ou a hora.
 * [umPorVez]: o cliente manda um número por vez; desligado, manda todos juntos na mesma mensagem.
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
    val umPorVez: Boolean = true,
    /** "+15 min" e "+30 min": quanto o prazo está maior que o normal, até [atrasoAte]. Passada a hora, vale zero sozinho. */
    @ColumnInfo(defaultValue = "0") val atrasoMinutes: Int = 0,
    val atrasoAte: Long? = null,
    /** "Aceitar" já abre o WhatsApp com o pedido escrito para a cozinha. Quem cozinha e atende sozinho desliga. */
    @ColumnInfo(defaultValue = "1") val mandarParaCozinha: Boolean = true,
    /** WhatsApp de quem cozinha. Vazio: a casa escolhe para quem mandar a cada pedido (é assim que se manda a um grupo). */
    @ColumnInfo(defaultValue = "''") val telefoneDaCozinha: String = "",
) {
    init {
        require(singleton == 1) { "a casa é uma só" }
        require(retiradaMinMinutes in 1..600 && retiradaMaxMinutes in retiradaMinMinutes..600) { "prazo de retirada inválido" }
        require(enderecoDaCasa.length <= 200) { "endereço longo demais" }
        require(fechadaPelaCasa == null || fechadaPelaCasa == SEMPRE || runCatching { LocalDate.parse(fechadaPelaCasa) }.isSuccess) { "fechamento inválido" }
        require(pausadaAte == null || pausadaAte >= ATE_EU_VOLTAR) { "pausa inválida" }
        require(telefoneDaCozinha.length <= 40) { "telefone da cozinha longo demais" }
        require(atrasoMinutes in 0..ATRASO_MAXIMO) { "atraso inválido" }
    }

    fun atrasoEm(agora: Instant): Int = if (atrasoAte != null && agora.toEpochMilli() < atrasoAte) atrasoMinutes else 0

    fun casaAgora() = CasaAgora(
        fechada = fechadaPelaCasa?.let { Acabou(if (it == SEMPRE) null else LocalDate.parse(it)) },
        pausa = pausadaAte?.let { if (it == ATE_EU_VOLTAR) Pausa.AteEuVoltar else Pausa.Ate(Instant.ofEpochMilli(it)) },
    )

    companion object {
        const val SEMPRE: String = "SEMPRE"
        const val ATE_EU_VOLTAR: Long = -1L
        const val ATRASO_MAXIMO: Int = 120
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
    return abrirCardapio(texto)?.let { Guardado.Pronto(it.first, it.second) } ?: Guardado.Estragado
}

/** O cardápio gravado, inclusive o que se estragou por meio emoji ([aspaDevolvida]). `null`: não abre. */
internal fun abrirCardapio(texto: String?): Pair<CardapioDaCasa, List<Turno>>? =
    CardapioCodec.decode(texto) ?: texto?.let(::aspaDevolvida)?.let { CardapioCodec.decode(it) }

/** Tira a metade solta de um emoji cortado. O banco junta essa metade com a aspa que vem depois, e o cardápio inteiro deixa de abrir. */
internal fun semMeioEmoji(texto: String): String = buildString(texto.length) {
    var i = 0
    while (i < texto.length) {
        val inteiro = texto[i].isHighSurrogate() && i + 1 < texto.length && texto[i + 1].isLowSurrogate()
        if (inteiro) append(texto[i]).append(texto[i + 1]) else if (!texto[i].isSurrogate()) append(texto[i])
        i += if (inteiro) 2 else 1
    }
}

/**
 * Até a 1.0.2 a tela podia gravar meio emoji no fim de um nome, e o banco engolia a aspa seguinte: os dois viravam um caractere só, que
 * guarda o código dela nos 10 bits de baixo. `null` se não há o que devolver; quem chama só aceita se o cardápio abrir.
 */
internal fun aspaDevolvida(texto: String): String? = buildString(texto.length) {
    var i = 0
    while (i < texto.length) {
        val codigo = texto.codePointAt(i)
        if (codigo > 0xFFFF && codigo and 0x3FF == '"'.code) append('"') else appendCodePoint(codigo)
        i += Character.charCount(codigo)
    }
}.takeIf { it != texto }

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
        val (depois, pedidos) = f(antes, turnosAntes).let { (c, t) ->
            // Vale para qualquer tela, inclusive a que se esquecer de cortar o texto direito.
            val texto = CardapioCodec.encode(c, t)
            val limpo = semMeioEmoji(texto)
            if (limpo == texto) c to t else CardapioCodec.decode(limpo) ?: return@withTransaction ResultadoDaMudanca.Recusada(emptyList(), emptyList())
        }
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

    /** Entrega, retirada, endereço e o jeito de o cliente escolher. Cardápio, pausa e fechamento só mudam pelas funções deles. */
    suspend fun mudarCasa(f: (RestauranteEntity) -> RestauranteEntity) = db.withTransaction {
        val antes = db.restaurante().casa() ?: RestauranteEntity()
        db.restaurante().salvar(f(antes).copy(cardapioJson = antes.cardapioJson, fechadaPelaCasa = antes.fechadaPelaCasa, pausadaAte = antes.pausadaAte))
    }

    /** "Fechar agora": [soHoje] vale até as 6h, quando o dia da casa vira. Desfaz a pausa: um "até eu voltar" esquecido não deixaria a casa abrir amanhã. */
    suspend fun fechar(soHoje: Boolean, agora: Instant) {
        val dia = if (soHoje) diaDaCasa(agora, resolveStoreTimeZone(db)).toString() else RestauranteEntity.SEMPRE
        estado { it.copy(fechadaPelaCasa = dia, pausadaAte = null) }
    }

    /** Fecha a casa até o dia anterior a [diaDaVolta], para reabrir sozinha no horário desse dia. */
    suspend fun fecharComVolta(diaDaVolta: LocalDate) {
        estado { it.copy(fechadaPelaCasa = diaDaVolta.minusDays(1).toString(), pausadaAte = null) }
    }

    /** Abre a casa e desfaz a pausa: quem tocou em "abrir" quer receber pedido. */
    suspend fun abrir() = estado { it.copy(fechadaPelaCasa = null, pausadaAte = null) }

    /** [ate] `null` = até eu voltar. */
    suspend fun pausar(ate: Instant?) = estado { it.copy(pausadaAte = ate?.toEpochMilli() ?: RestauranteEntity.ATE_EU_VOLTAR) }

    /** Pausa até [ate] sem encurtar a pausa que já vai mais longe, como "Até eu voltar". Devolve `false` quando já havia uma dessas e nada mudou. */
    suspend fun pausarSemEncurtar(ate: Instant): Boolean {
        var mudou = false
        estado { casa ->
            val hoje = casa.pausadaAte
            mudou = hoje == null || (hoje != RestauranteEntity.ATE_EU_VOLTAR && hoje < ate.toEpochMilli())
            if (mudou) casa.copy(pausadaAte = ate.toEpochMilli()) else casa
        }
        return mudou
    }

    /**
     * Soma [minutos] ao prazo de entrega e de retirada até o fim do turno que está valendo, com a tolerância de quem ainda está confirmando. Devolve o atraso que ficou; `null` = nada mudou,
     * porque nenhum cardápio está valendo agora. Quem já confirmou continua com a previsão que recebeu.
     */
    suspend fun atrasar(minutos: Int, agora: Instant): Int? = db.withTransaction {
        val casa = db.restaurante().casa() ?: return@withTransaction null
        val g = casa.guardado() as? Guardado.Pronto ?: return@withTransaction null
        val fim = momento(g.cardapio.cardapios, g.turnos, casa.casaAgora(), agora, resolveStoreTimeZone(db)).valendo.maxOfOrNull { it.aceitaAte } ?: return@withTransaction null
        val novo = (casa.atrasoEm(agora) + minutos).coerceAtMost(RestauranteEntity.ATRASO_MAXIMO)
        db.restaurante().salvar(casa.copy(atrasoMinutes = novo, atrasoAte = fim.plus(TOLERANCIA).toEpochMilli()))
        novo
    }

    suspend fun voltarAoPrazoNormal() = estado { it.copy(atrasoMinutes = 0, atrasoAte = null) }

    suspend fun voltarDaPausa() = estado { it.copy(pausadaAte = null) }

    /**
     * Fotografia só de leitura da casa para "Testar o robô". `null` sem cardápio pronto gravado. Com [itemId], a hora do teste é uma
     * em que o cardápio DELE atende: quem edita a marmita à noite quer ver a marmita, mesmo com a pizza aberta.
     */
    suspend fun paraTestar(rascunho: CardapioDaCasa? = null, itemId: String? = null, agora: Instant): CasaParaTestar? = db.withTransaction {
        val casa = db.restaurante().casa() ?: return@withTransaction null
        val guardado = casa.guardado() as? Guardado.Pronto ?: return@withTransaction null
        // Fechado à mão não vale no teste, nem a casa nem um cardápio: quem testa quer ver o robô vender.
        val comoEsta = rascunho ?: guardado.cardapio
        val cardapio = comoEsta.copy(cardapios = comoEsta.cardapios.map { it.copy(fechado = null) })
        val ajustes = db.store().settings()?.toDomain() ?: StoreSettings()
        val fuso = resolveStoreTimeZone(db)
        val bairros = bairrosDaCasa(db.store().neighborhoods(), ajustes)
        val categoriaId = cardapio.itens.firstOrNull { it.id == itemId }?.categoriaId
        val cardapioId = cardapio.categorias.firstOrNull { it.id == categoriaId }?.cardapioId
        val olhados = cardapio.cardapios.filter { it.id == cardapioId && it.tipo == TipoCardapio.PRINCIPAL }.ifEmpty { cardapio.cardapios }
        // Cardápio sem horário nenhum só faria o robô dizer "estamos fechados": no teste ele fica aberto o dia todo, e a tela avisa.
        val (comHorario, semHorario) = olhados.filter { it.ativo && it.tipo == TipoCardapio.PRINCIPAL }
            .partition { c -> guardado.turnos.any { it.cardapioId == c.id } }
        val turnos = guardado.turnos + semHorario.flatMap { c ->
            (1..7).map { Turno("teste-${c.id}-$it", c.id, it, VIRADA_MINUTO, VIRADA_MINUTO, FIM_DO_DIA_MINUTO) }
        }
        val fingeQueE = momento(olhados, if (comHorario.isEmpty()) turnos else guardado.turnos, CasaAgora(), agora, fuso).voltaAs
        // "Fechada só hoje" e pausa de meia hora já acabaram na hora que o teste finge: avisar delas confundiria.
        val naHoraDoTeste = fingeQueE ?: agora
        val hoje = diaDaCasa(naHoraDoTeste, fuso)
        val fechados = comoEsta.cardapios.filter { it.ativo && it.fechado?.valeEm(hoje) == true }.map { it.nome.trim() }
        val deVerdade = lojaDoTurno(casa, ajustes, bairros, cardapio, turnos, CasaAgora(), agora, fuso)
        CasaParaTestar(
            nome = ajustes.storeName,
            faltaLigar = listOfNotNull("a entrega ou a retirada".takeIf { semJeitoDeReceber(deVerdade) }, "um pagamento".takeIf { deVerdade.pagamentos.isEmpty() }),
            fingeQueE = fingeQueE,
            fuso = fuso,
            ajustes = ajustes,
            casa = casa,
            bairros = bairros,
            cardapio = cardapio,
            turnos = turnos,
            fotografadaEm = agora,
            semHorario = semHorario.map { it.nome.trim() },
            fechadoNaMao = if (casa.casaAgora().fechada?.valeAte(hoje) == true) listOf("a casa") else fechados,
            pausada = when (val pausa = casa.casaAgora().pausa) { null -> false; Pausa.AteEuVoltar -> true; is Pausa.Ate -> pausa.quando.isAfter(naHoraDoTeste) },
            comEmojis = db.dao().conversationPreferences()?.let { ConversationStyles.usesDecorativeEmojis(it.stylePresetId) } ?: true,
        )
    }

    private suspend fun estado(f: (RestauranteEntity) -> RestauranteEntity) = db.withTransaction {
        db.restaurante().salvar(f(db.restaurante().casa() ?: RestauranteEntity()))
    }
}

/**
 * Fotografia da casa para o "Testar o robô", sem referência ao banco.
 * Fora do horário, [fingeQueE] guarda a próxima abertura e o relógio do teste anda a partir dela.
 */
data class CasaParaTestar(
    val nome: String,
    val fingeQueE: Instant?,
    val fuso: ZoneId,
    internal val ajustes: StoreSettings,
    internal val casa: RestauranteEntity,
    internal val bairros: List<Bairro>,
    internal val cardapio: CardapioDaCasa,
    internal val turnos: List<Turno>,
    internal val fotografadaEm: Instant,
    /** Nomes dos cardápios que ainda não têm horário: no teste ficam abertos o dia todo, e a tela avisa. */
    val semHorario: List<String> = emptyList(),
    /** O que a casa fechou na mão ("a casa" ou os cardápios): no teste vende assim mesmo, e a tela avisa. */
    val fechadoNaMao: List<String> = emptyList(),
    /** Pedidos pausados na casa de verdade: no teste vende assim mesmo, e a tela avisa. */
    val pausada: Boolean = false,
    /** O botão "Emojis nas mensagens" dos ajustes: o teste mostra o que o cliente vai ver. */
    val comEmojis: Boolean = true,
    /** O que a casa ainda não ligou e sem o que o robô chama uma pessoa: no teste vende assim mesmo, e a tela avisa. */
    val faltaLigar: List<String> = emptyList(),
) {
    fun loja(agora: Instant): LojaNoTurno = lojaNaHora(horaNoTeste(agora))

    internal fun horaNoTeste(agora: Instant): Instant {
        val base = fingeQueE ?: return agora
        // Evita voltar para antes da abertura se System.currentTimeMillis truncar abaixo de Instant.now.
        val decorrido = Duration.between(fotografadaEm, agora)
        return if (decorrido.isNegative) base else base.plus(decorrido)
    }

    internal fun lojaNaHora(hora: Instant): LojaNoTurno = lojaDoTurno(
        casa = casa,
        ajustes = ajustes,
        bairros = bairros,
        cardapio = cardapio,
        turnos = turnos,
        estado = CasaAgora(),
        agora = hora,
        fuso = fuso,
    ).let { loja ->
        // Quem está montando o cardápio quer ver o robô vender: falta de entrega ou de pagamento vira retirada e dinheiro, só aqui.
        loja.copy(
            retirada = if (semJeitoDeReceber(loja)) Prazo(casa.retiradaMinMinutes, casa.retiradaMaxMinutes) else loja.retirada,
            pagamentos = loja.pagamentos.ifEmpty { setOf(Pagamento.DINHEIRO) },
        )
    }
}

private fun semJeitoDeReceber(loja: LojaNoTurno): Boolean = loja.retirada == null && !loja.temEntrega

internal fun lojaDoTurno(
    casa: RestauranteEntity,
    ajustes: StoreSettings,
    bairros: List<Bairro>,
    cardapio: CardapioDaCasa,
    turnos: List<Turno>,
    estado: CasaAgora,
    agora: Instant,
    fuso: ZoneId,
): LojaNoTurno {
    val atraso = casa.atrasoEm(agora)
    val vendeAlcool = StoreAvailability.alcoholAllowed(ajustes, agora.atZone(fuso).toLocalTime())
    return LojaNoTurno(
        casa = casaNoTurno(cardapio, turnos, estado, agora, fuso, vendeAlcool, casa.umPorVez),
        agora = agora,
        voltaAs = momento(cardapio.cardapios, turnos, estado, agora, fuso).voltaAs,
        nome = ajustes.storeName,
        entrega = Prazo(ajustes.estimatedDeliveryMinMinutes, ajustes.estimatedDeliveryMaxMinutes).comAtraso(atraso).takeIf { casa.entregaAtiva },
        retirada = Prazo(casa.retiradaMinMinutes, casa.retiradaMaxMinutes).comAtraso(atraso).takeIf { casa.retiradaAtiva },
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

private fun bairrosDaCasa(bairros: List<NeighborhoodEntity>, ajustes: StoreSettings): List<Bairro> =
    bairros.filter { it.active }.map { Bairro(it.id, it.name, it.deliveryFeeCents) } +
        listOfNotNull(ajustes.cityDeliveryFeeCents?.let { Bairro(CITY_NEIGHBORHOOD_ID, CITY_NEIGHBORHOOD_NAME, it) })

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
        val bairros = bairrosDaCasa(db.store().neighborhoods(), ajustes)
        return lojaDoTurno(
            casa = casa,
            ajustes = ajustes,
            bairros = bairros,
            cardapio = guardado.cardapio,
            turnos = guardado.turnos,
            estado = casa.casaAgora(),
            agora = agora,
            fuso = fuso,
        )
    }
}
