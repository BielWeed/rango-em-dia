package com.barberflow.app.adega.domain

import java.text.Normalizer
import java.time.ZonedDateTime
import java.util.Locale

enum class PaymentMethod { PIX, CARD, CASH }

/**
 * Regras da adega (tabela `store_settings`, linha única). O contador de pedidos NÃO mora aqui: ele é
 * do banco e só o `OrderStore` o avança.
 * - `useSchedule = false`: aberta = [isOpen]. `true`: aberta = [isOpen] E dentro de algum [StoreHours].
 * - Corte de álcool: com [alcoholCutoffEnabled], álcool só se vende entre [alcoholStartMinute]
 *   (incluso) e [alcoholEndMinute] (excluso), hora local; fim menor que início cruza a meia-noite.
 * - [newNumberPixFirst] vem DESLIGADO (decisão do sócio).
 */
data class StoreSettings(
    val storeName: String = "",
    val isOpen: Boolean = false,
    val useSchedule: Boolean = false,
    val alcoholCutoffEnabled: Boolean = false,
    val alcoholStartMinute: Int = 480,
    val alcoholEndMinute: Int = 1380,
    val minOrderCents: Long = 0L,
    val estimatedDeliveryMinMinutes: Int = 30,
    val estimatedDeliveryMaxMinutes: Int = 45,
    val acceptPix: Boolean = true,
    val acceptCardOnDelivery: Boolean = true,
    val acceptCash: Boolean = true,
    val pixKey: String = "",
    /** Nome do titular da chave Pix, mostrado ao cliente ({{pix_holder}} do roteiro). Vazio = não mostra. */
    val pixHolderName: String = "",
    val newNumberPixFirst: Boolean = false,
    /**
     * LEGADO, sem efeito desde 18/12/2026: o limite de pedidos em andamento agora é a regra de [OpenOrderPolicy]
     * (número novo = 1, conhecido = sem limite, aberto há 12 h ou mais não conta). O campo segue gravado e validado só
     * para lojas existentes e cópias de segurança antigas continuarem restaurando, sem migração de banco.
     */
    val maxOpenOrdersPerClient: Int = 2,
    val maxUnitsPerItem: Int = 50,
    val inactiveClientRetentionDays: Int = 180,
    /**
     * "Taxa para o resto da cidade": cobrada de quem mora fora dos bairros da lista. `null` = a loja
     * não atende fora da lista (nada muda); `0` = entrega grátis para o resto da cidade (NÃO é `null`).
     */
    val cityDeliveryFeeCents: Long? = null,
) {
    init {
        require(storeName.length <= 60) { "nome da loja longo demais" }
        require(alcoholStartMinute in 0..1439 && alcoholEndMinute in 0..1439) { "horário do álcool inválido" }
        require(alcoholStartMinute != alcoholEndMinute) { "início e fim do álcool iguais" }
        require(Cents.isValid(minOrderCents)) { "pedido mínimo inválido" }
        require(estimatedDeliveryMinMinutes in 1..600 && estimatedDeliveryMaxMinutes in 1..600) { "prazo inválido" }
        require(estimatedDeliveryMinMinutes <= estimatedDeliveryMaxMinutes) { "prazo mínimo maior que o máximo" }
        require(pixKey.length <= 77 && pixKey.none { it == '\n' || it == '\r' }) { "chave Pix inválida" }
        require(pixHolderName.length <= 60 && pixHolderName.none { it == '\n' || it == '\r' }) { "titular do Pix inválido" }
        require(maxOpenOrdersPerClient in 1..20) { "limite de pedidos abertos inválido" }
        require(maxUnitsPerItem in 1..999) { "limite de unidades inválido" }
        require(inactiveClientRetentionDays in 30..3650) { "retenção inválida" }
        require(cityDeliveryFeeCents == null || Cents.isValid(cityDeliveryFeeCents)) { "taxa do resto da cidade inválida" }
    }

    /**
     * O "bairro" sintético que cobra [cityDeliveryFeeCents]: existe só enquanto a taxa estiver preenchida.
     * Nunca é gravado na tabela de bairros: quem recebe o id [CITY_NEIGHBORHOOD_ID] pergunta a esta função, com a taxa de AGORA.
     */
    fun cityNeighborhood(): Neighborhood? = cityDeliveryFeeCents?.let {
        Neighborhood(
            id = CITY_NEIGHBORHOOD_ID,
            name = CITY_NEIGHBORHOOD_NAME,
            deliveryFeeCents = it,
            sortOrder = Int.MAX_VALUE,
            active = true,
        )
    }

    /** Pix só vale com chave cadastrada. */
    fun accepts(method: PaymentMethod): Boolean = when (method) {
        PaymentMethod.PIX -> acceptPix && pixKey.isNotBlank()
        PaymentMethod.CARD -> acceptCardOnDelivery
        PaymentMethod.CASH -> acceptCash
    }

    /** "30 a 45 min", ou "30 min" quando mínimo = máximo. Congelado no pedido. */
    val estimatedDeliveryLabel: String
        get() = if (estimatedDeliveryMinMinutes == estimatedDeliveryMaxMinutes) "$estimatedDeliveryMinMinutes min"
        else "$estimatedDeliveryMinMinutes a $estimatedDeliveryMaxMinutes min"
}

/**
 * Turno de atendimento. [dayOfWeek] é ISO (1 = segunda … 7 = domingo) e é o dia em que o turno
 * ABRE. `closeMinute < openMinute` = fecha no dia seguinte (15:00–03:00 de sexta cobre a 01:00 de
 * sábado). Fechamento exclusivo.
 */
data class StoreHours(
    val id: String,
    val dayOfWeek: Int,
    val openMinute: Int,
    val closeMinute: Int,
) {
    init {
        require(id.isNotBlank()) { "id vazio" }
        require(dayOfWeek in 1..7) { "dia inválido" }
        require(openMinute in 0..1439 && closeMinute in 0..1439) { "minuto inválido" }
        require(openMinute != closeMinute) { "abertura e fechamento iguais" }
    }

    val crossesMidnight: Boolean get() = closeMinute < openMinute
}

/**
 * Id reservado do "Outro bairro" (resto da cidade). Começa com `@` para nunca colidir com o id de um bairro
 * cadastrado (a tela gera UUID). O pedido grava este id e o nome [CITY_NEIGHBORHOOD_NAME] congelados.
 */
const val CITY_NEIGHBORHOOD_ID: String = com.barberflow.app.cardapio.OUTRO_BAIRRO
const val CITY_NEIGHBORHOOD_NAME: String = "Outro bairro"

/** Bairro atendido e a taxa de entrega dele (0 = grátis; "Retirar na loja" é um bairro a R$ 0,00). */
data class Neighborhood(
    val id: String,
    val name: String,
    val deliveryFeeCents: Long,
    val sortOrder: Int = 0,
    val active: Boolean = true,
) {
    init {
        require(id.isNotBlank()) { "id vazio" }
        require(name.isNotBlank() && name.length <= 60) { "nome do bairro inválido" }
        require(Cents.isValid(deliveryFeeCents)) { "taxa inválida" }
    }
}

/**
 * O dono acabou de CADASTRAR um bairro ou de REATIVAR um pausado ([wasActive] = como estava salvo, null se o bairro não
 * existia): só aí quem tinha o endereço salvo como "Outro bairro" pode morar nele, e o atalho cobraria a taxa da cidade.
 * Esses clientes esquecem o bairro salvo e escolhem na lista uma vez. Taxa, nome, ordem ou pausar não contam.
 */
fun neighborhoodBecomesAvailable(wasActive: Boolean?, isActive: Boolean): Boolean = isActive && wasActive != true

const val DUPLICATE_NEIGHBORHOOD_MESSAGE: String = "Já existe um bairro com esse nome."

/** Recusa de gravação quando outro bairro ativo já usa o mesmo nome. */
class DuplicateNeighborhoodException : IllegalStateException(DUPLICATE_NEIGHBORHOOD_MESSAGE)

/** Chave para comparar nomes de bairro sem contar maiúsculas, acentos nem espaços. */
fun neighborhoodNameKey(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFD)
    .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
    .lowercase(Locale.ROOT)
    .filterNot { it.isWhitespace() }

/**
 * true quando outro bairro ativo já tem o mesmo nome. Editar o próprio pode, e mudar a taxa de um que já era repetido (cópia antiga)
 * também: só o nome novo ou o religado é recusado.
 */
fun hasActiveNeighborhoodWithSameName(
    neighborhoods: List<Neighborhood>,
    candidateName: String,
    excludeId: String? = null,
): Boolean {
    val key = neighborhoodNameKey(candidateName)
    if (neighborhoods.any { it.id == excludeId && it.active && neighborhoodNameKey(it.name) == key }) return false
    return key.isNotEmpty() && neighborhoods.any { it.active && it.id != excludeId && neighborhoodNameKey(it.name) == key }
}

enum class StoreClosedReason { MANUALLY_CLOSED, OUTSIDE_HOURS }

/**
 * Resultado de `StoreAvailability.evaluate` (Tarefa 2): se a loja aceita pedido agora, se o álcool
 * pode ser vendido agora e, quando fechada por horário, quando abre de novo (null se não há turno
 * cadastrado ou se está fechada à mão).
 */
data class StoreStatus(
    val open: Boolean,
    val closedReason: StoreClosedReason?,
    val alcoholAllowed: Boolean,
    val nextOpeningAt: ZonedDateTime?,
)
