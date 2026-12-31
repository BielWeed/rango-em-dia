package com.barberflow.app.cardapio

import java.text.Collator
import java.time.LocalDate
import java.util.Locale

/** Acréscimo desta opção no tamanho escolhido: o do tamanho ou, na falta dele, o geral. `null` = não preenchido. */
fun OpcaoDaEtapa.acrescimoEm(tamanhoId: String?): Long? = tamanhoId?.let { precoPorTamanho[it] } ?: precoCents

/**
 * Preço PRINCIPAL deste sabor no tamanho escolhido. Item com tamanho só aceita o preço daquele tamanho, sem valor geral de reserva:
 * criar a "Família" e esquecer um sabor tem de esconder a pizza, nunca vendê-la pelo preço da grande.
 */
fun OpcaoDaEtapa.principalEm(tamanhoId: String?): Long? = if (tamanhoId == null) precoCents else precoPorTamanho[tamanhoId]

data class OpcaoAVenda(val opcao: OpcaoDaEtapa, val casa: OpcaoDaCasa) {
    val id: String get() = opcao.id
    val nome: String get() = casa.nome
}

/** Uma etapa só com o que dá para escolher hoje. */
data class EtapaAVenda(val etapa: Etapa, val opcoes: List<OpcaoAVenda>) {
    /**
     * Acréscimo sem preço naquele tamanho não aparece: nada sai de graça por esquecimento. Sem custo é R$ 0,00 escrito.
     * Sabor que "não mistura" também some onde é preciso escolher dois ou mais: ninguém conseguiria pedir.
     */
    fun opcoesPara(tamanhoId: String?): List<OpcaoAVenda> = when (etapa.tipo) {
        TipoEtapa.TAMANHO -> opcoes
        TipoEtapa.SABORES -> if (regra(tamanhoId).min > 1) opcoes.filter { !it.opcao.naoMistura } else opcoes
        TipoEtapa.ESCOLHA -> opcoes.filter { it.opcao.acrescimoEm(tamanhoId) != null }
    }

    /** O limite do tamanho (ou o geral), nunca maior do que o que há para escolher. */
    fun limitePara(tamanhoId: String?): Limite {
        val base = regra(tamanhoId)
        return Limite(base.min, minOf(base.max, cabem(tamanhoId)))
    }

    internal fun daParaCumprir(tamanhoId: String?): Boolean = cabem(tamanhoId) >= regra(tamanhoId).min

    /** A casa deixa juntar mais de um neste tamanho, mesmo que agora só haja um à venda. */
    fun aceitaVarios(tamanhoId: String?): Boolean = regra(tamanhoId).max > 1

    private fun regra(tamanhoId: String?): Limite = tamanhoId?.let { etapa.limitePorTamanho[it] } ?: etapa.limite

    /** Quantas opções cabem numa resposta só. Sabor que "não mistura" só vai sozinho. */
    private fun cabem(tamanhoId: String?): Int {
        val lista = opcoesPara(tamanhoId)
        if (etapa.tipo != TipoEtapa.SABORES) return lista.size
        return maxOf(lista.count { !it.opcao.naoMistura }, if (lista.isEmpty()) 0 else 1)
    }
}

/** O item como o cliente pode comprar hoje. O Tamanho, quando existe, é sempre a primeira etapa. */
data class ItemAVenda(val item: Item, val etapas: List<EtapaAVenda>) {
    val tamanho: EtapaAVenda? get() = etapas.firstOrNull { it.etapa.tipo == TipoEtapa.TAMANHO }

    /** As etapas que o robô pergunta neste tamanho: a opcional que ficou sem nenhuma opção é pulada. */
    fun etapasPara(tamanhoId: String?): List<EtapaAVenda> = etapas.filter { it.opcoesPara(tamanhoId).isNotEmpty() }
}

enum class MotivoSumiu { DESLIGADO, FORA_DO_DIA, ACABOU, SEM_PRECO, SEM_OPCAO }

sealed interface Situacao {
    data class AVenda(val item: ItemAVenda) : Situacao

    /** [onde]: o que a casa precisa olhar (o próprio item, o tamanho ou sabor sem preço, a etapa sem opção). */
    data class Sumiu(val motivo: MotivoSumiu, val onde: String) : Situacao
}

/**
 * O item está à venda neste [dia] da casa? Não olha horário nem cardápio fechado: isso é de `Horarios.kt`.
 * Primeiro some o que não está à venda; só então se cobra preço do que sobrou (tamanho que acabou não precisa ter preço).
 */
fun situacao(c: CardapioDaCasa, itemId: String, dia: LocalDate): Situacao {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return Situacao.Sumiu(MotivoSumiu.DESLIGADO, itemId)
    fun sumiu(motivo: MotivoSumiu, onde: String = item.nome) = Situacao.Sumiu(motivo, onde)
    val categoria = c.categorias.firstOrNull { it.id == item.categoriaId }
    val cardapio = c.cardapios.firstOrNull { it.id == categoria?.cardapioId }
    if (!item.ativo || categoria?.ativa != true || cardapio?.ativo != true) return sumiu(MotivoSumiu.DESLIGADO)
    if (dia !in item.dias) return sumiu(MotivoSumiu.FORA_DO_DIA)
    if (item.acabou?.valeEm(dia) == true) return sumiu(MotivoSumiu.ACABOU)

    val etapas = etapasDeHoje(c, itemId, dia)
    val doTamanho = etapas.firstOrNull { it.etapa.tipo == TipoEtapa.TAMANHO }
    val outras = etapas.filter { it !== doTamanho }
    fun travada(tamanhoId: String?) = outras.firstOrNull { !it.daParaCumprir(tamanhoId) }

    val prontas = if (doTamanho == null) {
        travada(null)?.let { return sumiu(MotivoSumiu.SEM_OPCAO, it.etapa.nome) }
        etapas
    } else {
        val tamanhos = doTamanho.opcoes.filter { travada(it.id) == null }
        if (tamanhos.isEmpty()) {
            val onde = doTamanho.opcoes.firstOrNull()?.let { travada(it.id) } ?: doTamanho
            return sumiu(MotivoSumiu.SEM_OPCAO, onde.etapa.nome)
        }
        listOf(doTamanho.copy(opcoes = tamanhos)) + outras
    }
    val aVenda = ItemAVenda(itemComVemTudo(c, item, prontas, dia), prontas)
    return semPrecoPrincipal(aVenda)?.let { sumiu(MotivoSumiu.SEM_PRECO, it) } ?: Situacao.AVenda(aVenda)
}

/** Tamanho ligado que o cliente não vê porque uma pergunta obrigatória não tem opção para ele: "GG não aparece: ...". `null` = todos saem. */
fun avisoDeTamanho(c: CardapioDaCasa, itemId: String, dia: LocalDate): String? {
    val saem = (situacao(c, itemId, dia) as? Situacao.AVenda)?.item?.tamanho?.opcoes ?: return null
    val etapas = etapasDeHoje(c, itemId, dia)
    val fora = etapas.first { it.etapa.tipo == TipoEtapa.TAMANHO }.opcoes.filter { t -> saem.none { it.id == t.id } }.ifEmpty { return null }
    val onde = etapas.first { it.etapa.tipo != TipoEtapa.TAMANHO && !it.daParaCumprir(fora.first().id) }
    val semPreco = onde.etapa.tipo == TipoEtapa.ESCOLHA && onde.opcoes.any { it.opcao.acrescimoEm(fora.first().id) == null }
    return "${fora.joinToString(", ") { it.nome }} ${if (fora.size == 1) "não aparece" else "não aparecem"}: ${if (semPreco) "falta o acréscimo" else "faltam opções"} em ${minuscula(limpo(onde.etapa.nome))}"
}

/** Os itens que o cliente vê na categoria, na ordem da casa e depois por nome. */
fun itensDaCategoria(c: CardapioDaCasa, categoriaId: String, dia: LocalDate): List<ItemAVenda> =
    c.itens.filter { it.categoriaId == categoriaId }
        .sortedWith(compareBy<Item> { it.ordem }.thenBy(porNome) { it.nome }.thenBy { it.id })
        .mapNotNull { (situacao(c, it.id, dia) as? Situacao.AVenda)?.item }

private fun etapasDeHoje(c: CardapioDaCasa, itemId: String, dia: LocalDate): List<EtapaAVenda> {
    val lista = c.lista.associateBy { it.id }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }.groupBy { it.etapaId }
    return c.etapas.filter { it.itemId == itemId }.filter { it.ativa }
        .sortedWith(compareBy<Etapa> { it.tipo != TipoEtapa.TAMANHO }.thenBy { it.ordem }.thenBy { it.id })
        .map { etapa -> EtapaAVenda(etapa, opcoesDeHoje(opcoesPorEtapa, lista, etapa.id, dia)) }
}

private fun opcoesDeHoje(
    opcoesPorEtapa: Map<String, List<OpcaoDaEtapa>>,
    lista: Map<String, OpcaoDaCasa>,
    etapaId: String,
    dia: LocalDate,
): List<OpcaoAVenda> = opcoesPorEtapa[etapaId].orEmpty()
    .mapNotNull { opcao -> lista[opcao.opcaoDaCasaId]?.let { OpcaoAVenda(opcao, it) } }
    .filter { dia in it.casa.dias }
    .filter { it.casa.acabou?.valeEm(dia) != true }
    .sortedWith(compareBy<OpcaoAVenda> { it.opcao.ordem }.thenBy(porNome) { it.nome }.thenBy { it.id })
    // Os grupos (Tradicionais, Especiais) ficam juntos, na ordem em que o primeiro de cada um aparece.
    .groupBy { it.opcao.grupo }.values.flatten()

/**
 * Etapas "vem tudo" não são perguntadas: o que está disponível hoje e sem acréscimo entra em "Vem com ..." na descrição,
 * nos retiráveis (sem repetir nome) e na marca de álcool do item à venda. Nada disso é gravado.
 */
private fun itemComVemTudo(c: CardapioDaCasa, item: Item, prontas: List<EtapaAVenda>, dia: LocalDate): Item {
    val etapasVemTudo = c.etapas.filter { it.itemId == item.id && it.ehVemTudo }
        .sortedWith(compareBy<Etapa> { it.ordem }.thenBy { it.id })
    if (etapasVemTudo.isEmpty()) return item

    val tamanhosIds = prontas.firstOrNull { it.etapa.tipo == TipoEtapa.TAMANHO }?.opcoes?.map { it.id } ?: listOf(null)
    val lista = c.lista.associateBy { it.id }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }.groupBy { it.etapaId }
    val doVemTudo = etapasVemTudo.flatMap { opcoesDeHoje(opcoesPorEtapa, lista, it.id, dia) }
        .filter { gratisEm(it.opcao, tamanhosIds) }
    if (doVemTudo.isEmpty()) return item

    val nomes = doVemTudo.map { minuscula(limpo(it.nome)) }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    val descricao = if (nomes.isEmpty()) {
        item.descricao
    } else {
        val vemCom = "Vem com ${emLista(nomes)}"
        val base = item.descricao.trim()
        when {
            base.isEmpty() -> vemCom
            base.last() in ".!?" -> "$base $vemCom"
            else -> "$base. $vemCom"
        }
    }

    val nomesJa = item.retiraveis.mapTo(HashSet()) { limpo(it.nome).lowercase() }
    val idsJa = item.retiraveis.mapTo(HashSet()) { it.id }
    val novosRetiraveis = buildList {
        for (op in doVemTudo) {
            val chave = limpo(op.nome).lowercase()
            if (chave.isNotEmpty() && chave !in nomesJa && op.id !in idsJa) {
                nomesJa += chave
                idsJa += op.id
                add(Ingrediente(op.id, op.nome))
            }
        }
    }

    return item.copy(
        descricao = descricao,
        retiraveis = item.retiraveis + novosRetiraveis,
        alcool = item.alcool || doVemTudo.any { it.casa.alcool },
    )
}

/** Opção de "vem tudo" precisa ser gratuita (R$ 0,00) em todos os tamanhos disponíveis: nada pago ou sem preço sai de graça. */
private fun gratisEm(op: OpcaoDaEtapa, tamanhos: List<String?>): Boolean =
    tamanhos.all { op.acrescimoEm(it) == 0L } && (op.precoCents ?: 0L) == 0L && op.precoPorTamanho.values.all { it == 0L }

/**
 * Nome da peça à venda cujo preço principal ninguém preencheu; `null` = está tudo preenchido. Item, tamanho ou sabor a R$ 0,00
 * conta como vazio: quem digita 0 para o aviso sumir deixaria o cliente levar o produto de graça.
 */
private fun semPrecoPrincipal(aVenda: ItemAVenda): String? {
    val item = aVenda.item
    return when (item.ondeFicaOPreco) {
        OndeFicaOPreco.ITEM -> if (item.faltaOPreco(aVenda.etapas.map { it.etapa }) { id -> aVenda.etapas.first { it.etapa.id == id }.opcoes.map { it.opcao } }) item.nome else null
        OndeFicaOPreco.TAMANHO -> {
            val tamanho = aVenda.tamanho ?: return item.nome
            tamanho.opcoes.firstOrNull { (it.opcao.precoCents ?: 0L) == 0L }?.nome
        }
        OndeFicaOPreco.SABORES -> {
            val sabores = aVenda.etapas.firstOrNull { it.etapa.tipo == TipoEtapa.SABORES } ?: return item.nome
            val tamanhos = aVenda.tamanho?.opcoes?.map { it.id } ?: listOf(null)
            tamanhos.firstNotNullOfOrNull { t -> sabores.opcoesPara(t).firstOrNull { (it.opcao.principalEm(t) ?: 0L) == 0L } }?.nome
        }
    }
}

/**
 * O preço fixo do item está por preencher? R$ 0,00 também conta, menos quando uma pergunta obrigatória sempre cobra: "Monte seu açaí" a zero com o copo de
 * R$ 12 ou R$ 16 nunca sai de graça. [opcoes]: as opções ligadas da etapa.
 */
internal fun Item.faltaOPreco(etapas: List<Etapa>, opcoes: (String) -> List<OpcaoDaEtapa>): Boolean {
    val preco = precoCents ?: return true
    return preco == 0L && etapas.none { e ->
        e.ativa && e.tipo == TipoEtapa.ESCOLHA && (e.limitePorTamanho.values + e.limite).all { it.min >= 1 } &&
            opcoes(e.id).flatMap { it.precoPorTamanho.values + listOfNotNull(it.precoCents) }.let { precos -> precos.isNotEmpty() && precos.all { it > 0L } }
    }
}

/** Ordem pt-BR, sem diferenciar maiúscula nem acento: "Água" antes de "Refrigerante". */
private val porNome: Comparator<String> = run {
    val collator = Collator.getInstance(Locale("pt", "BR")).apply { strength = Collator.SECONDARY }
    Comparator { a, b -> synchronized(collator) { collator.compare(a, b) } }
}
