package com.barberflow.app.lojapronta

import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.data.abrirCardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.diasIguais
import com.barberflow.app.cardapio.linhasDosItens
import com.barberflow.app.cardapio.textoDosDias
import com.barberflow.app.data.AppDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Uma linha de cartão: o nome em cima e o estado embaixo. */
internal data class LinhaDaLoja(val titulo: String, val texto: String)

/** O que a pessoa confere antes de gravar; nada aqui vem do banco, só do arquivo. */
internal data class ResumoDaLoja(
    val nome: String,
    val itens: Int,
    val precos: List<LinhaDaLoja>,
    val horario: String,
    val entrega: String,
    val pagamento: String,
    val endereco: String,
    val cozinha: String,
    /** `null` na loja pronta; na cópia completa, "34 clientes, 120 pedidos". */
    val pessoas: String?,
)

/** `null`: o cardápio do arquivo não abre, e sem ele não há loja para instalar. */
internal fun resumoDaLoja(copia: LocalDataTransfer.ValidatedBackup, hoje: LocalDate = LocalDate.now()): ResumoDaLoja? {
    val casa = copia.restaurante ?: return null
    val (cardapio, turnos) = abrirCardapio(casa.cardapioJson) ?: return null
    val precos = precosDoCardapio(cardapio, hoje)
    val semGente = copia.clients.isEmpty() && copia.orders.isEmpty()
    return ResumoDaLoja(
        nome = copia.storeSettings.storeName.trim().ifEmpty { "Restaurante sem nome" },
        itens = precos.size,
        precos = precos,
        horario = horarios(cardapio, turnos).joinToString("\n") { "${it.titulo}, ${it.texto}" }.ifEmpty { "Sem horário" },
        entrega = entregaEmTexto(casa, copia.neighborhoods, copia.storeSettings),
        pagamento = pagamentoEmTexto(copia.storeSettings),
        endereco = casa.enderecoDaCasa.trim().ifEmpty { "Sem endereço" },
        cozinha = casa.telefoneDaCozinha.trim().ifEmpty { "Escolher a cada pedido" },
        pessoas = if (semGente) null else contagemDePessoas(copia.clients.size, copia.orders.size),
    )
}

internal fun precosDoCardapio(c: CardapioDaCasa, hoje: LocalDate): List<LinhaDaLoja> = c.cardapios
    .filter { it.ativo }
    .sortedBy { it.ordem }
    .flatMap { linhasDosItens(c, it.id, hoje) }
    .map { LinhaDaLoja(it.nome, it.preco.ifBlank { "Sem preço" }) }

/** Uma linha por grupo de dias iguais. Com mais de um cardápio com horário, cada linha diz de qual ele é. */
internal fun horarios(c: CardapioDaCasa, turnos: List<Turno>, comFechados: Boolean = false): List<LinhaDaLoja> {
    val principais = c.cardapios.filter { it.ativo && it.tipo == TipoCardapio.PRINCIPAL }.sortedBy { it.ordem }
    val linhas = principais.flatMap { cardapio ->
        val prefixo = if (principais.size > 1) "${cardapio.nome}: " else ""
        diasIguais(turnos, cardapio.id).map { (dias, doDia) ->
            LinhaDaLoja(prefixo + textoDosDias(dias), emLista(doDia.map { "${relogio(it.aceitaDe)} às ${relogio(it.aceitaAte)}" }))
        }
    }
    if (!comFechados) return linhas
    val ids = principais.mapTo(HashSet()) { it.id }
    val fechados = (1..7).toSet() - turnos.filter { it.cardapioId in ids }.mapTo(HashSet()) { it.diaIso }
    return if (fechados.isEmpty()) linhas else linhas + LinhaDaLoja(textoDosDias(fechados), "Fechado")
}

private fun relogio(minuto: Int): String = "%02d:%02d".format(minuto / 60 % 24, minuto % 60)

private fun entregaEmTexto(casa: RestauranteEntity, bairros: List<NeighborhoodEntity>, ajustes: StoreSettingsEntity): String {
    if (!casa.entregaAtiva) return if (casa.retiradaAtiva) "Só retirada no local" else "Desligada"
    val nomes = bairros.filter { it.active }.sortedBy { it.sortOrder }.map { it.name }
    val lugares = nomes.take(MAX_BAIRROS) + when {
        nomes.size > MAX_BAIRROS -> listOf("mais ${nomes.size - MAX_BAIRROS}")
        ajustes.cityDeliveryFeeCents != null -> listOf("resto da cidade")
        else -> emptyList()
    }
    return emLista(lugares).ifEmpty { "Nenhum bairro" }.replaceFirstChar { it.uppercase() }
}

internal fun pagamentoEmTexto(s: StoreSettingsEntity): String = emLista(
    listOfNotNull("dinheiro".takeIf { s.acceptCash }, "cartão".takeIf { s.acceptCardOnDelivery }, "Pix".takeIf { s.acceptPix }),
).ifEmpty { "Nenhuma forma ligada" }.replaceFirstChar { it.uppercase() }

internal fun emLista(partes: List<String>): String =
    if (partes.size < 2) partes.joinToString() else partes.dropLast(1).joinToString() + " e " + partes.last()

private fun contar(quantos: Int, um: String, varios: String) = if (quantos == 1) "1 $um" else "$quantos $varios"

internal fun itensEmTexto(quantos: Int) = contar(quantos, "item", "itens")

private fun contagemDePessoas(clientes: Int, pedidos: Int) =
    "${contar(clientes, "cliente", "clientes")}, ${contar(pedidos, "pedido", "pedidos")}"

/** "Voltar para uma cópia": o que sai e o que entra, lado a lado, antes de apagar qualquer coisa. */
internal data class TrocaDaCopia(val hoje: String, val dataDaCopia: String, val copia: String, val celularVazio: Boolean)

internal suspend fun trocaDaCopia(
    db: AppDatabase,
    copia: LocalDataTransfer.ValidatedBackup,
    celularVazio: Boolean,
    fuso: ZoneId,
): TrocaDaCopia {
    val hoje = LocalDate.now(fuso)
    fun itens(casa: RestauranteEntity?) = abrirCardapio(casa?.cardapioJson)?.first?.let { precosDoCardapio(it, hoje).size } ?: 0
    fun linha(casa: RestauranteEntity?, clientes: Int, pedidos: Int) = "${itensEmTexto(itens(casa))}, ${contagemDePessoas(clientes, pedidos)}"
    val dia = Instant.ofEpochMilli(copia.exportedAtMs).atZone(fuso).toLocalDate()
    val ano = if (dia.year == hoje.year) "" else " de ${dia.year}"
    return TrocaDaCopia(
        hoje = linha(db.restaurante().casa(), contarLinhas(db, "clients"), contarLinhas(db, "orders")),
        dataDaCopia = "${dia.dayOfMonth} de ${MESES[dia.monthValue - 1]}$ano",
        copia = linha(copia.restaurante, copia.clients.size, copia.orders.size),
        celularVazio = celularVazio,
    )
}

/** [tabela] é sempre um nome escrito aqui, nunca texto de fora. */
private fun contarLinhas(db: AppDatabase, tabela: String): Int =
    db.query("SELECT COUNT(*) FROM $tabela", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

private const val MAX_BAIRROS = 3
private val MESES = listOf(
    "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
)
