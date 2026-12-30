package com.barberflow.app.cardapio

import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

data class EstadoDoCardapio(val valendo: Boolean, val titulo: String, val detalhe: String)

data class LinhaDoItem(
    val itemId: String,
    val nome: String,
    val preco: String,
    val detalhe: String,
    val alerta: String?,
    val ligado: Boolean,
)

data class LinhaDaOpcao(
    val opcaoDaCasaId: String,
    val nome: String,
    val detalhe: String,
    val alerta: String?,
    val ligado: Boolean,
)

fun topoDoCardapio(c: CardapioDaCasa, dia: LocalDate): String {
    val ativos = c.cardapios.count { it.ativo }
    val cardapios = if (ativos == 1) "1 cardápio" else "$ativos cardápios"
    val usadas = c.opcoes.filter { it.ativa }.map { it.opcaoDaCasaId }.toSet()
    val acabaram = c.itens.count { it.ativo && it.acabou?.valeEm(dia) == true } +
        c.lista.count { it.id in usadas && it.acabou?.valeEm(dia) == true }
    return when (acabaram) {
        0 -> cardapios
        1 -> "$cardapios · 1 item acabou"
        else -> "$cardapios · $acabaram itens acabaram"
    }
}

fun estadoDoCardapio(
    c: CardapioDaCasa,
    turnos: List<Turno>,
    casa: CasaAgora,
    cardapioId: String,
    agora: Instant,
    fuso: ZoneId,
): EstadoDoCardapio {
    val cardapio = c.cardapios.firstOrNull { it.id == cardapioId }
        ?: return EstadoDoCardapio(false, "Fechado agora", "")
    val dia = diaDaCasa(agora, fuso)

    val fechadoCasa = casa.fechada?.takeIf { it.valeAte(dia) }
    val fechadoCardapio = cardapio.fechado?.takeIf { it.valeEm(dia) }
    if (fechadoCasa != null || fechadoCardapio != null) {
        val ateAbrir = (fechadoCasa != null && fechadoCasa.soNoDia == null) ||
            (fechadoCardapio != null && fechadoCardapio.soNoDia == null)
        val ateCasa = fechadoCasa?.soNoDia
        val detalhe = when {
            ateAbrir -> "Até você abrir"
            ateCasa != null && ateCasa.isAfter(dia) -> "A casa volta ${diaEData(ateCasa.plusDays(1))}"
            else -> "Só hoje, volta às 6h"
        }
        return EstadoDoCardapio(false, "Fechado por você", detalhe)
    }

    val mCasa = momento(c.cardapios, turnos, casa, agora, fuso)
    if (mCasa.estado == EstadoDaCasa.PAUSADA) {
        val detalhe = when (val pausa = casa.pausa) {
            is Pausa.Ate -> "Volta ${voltaDepois(mCasa, pausa, agora, fuso) ?: "às ${hora(pausa.quando, fuso)}"}"
            Pausa.AteEuVoltar, null -> "Até você voltar"
        }
        return EstadoDoCardapio(false, "Pedidos em pausa", detalhe)
    }

    if (cardapio.tipo == TipoCardapio.ACOMPANHANTE) {
        val valendo = cardapioId in mCasa.acompanhantes
        return EstadoDoCardapio(
            valendo = valendo,
            titulo = if (valendo) "Valendo agora" else "Fechado agora",
            detalhe = "Sem horário: acompanha o que estiver aberto",
        )
    }

    if (turnos.none { it.cardapioId == cardapioId }) {
        return EstadoDoCardapio(false, "Sem horário", "Coloque os dias e as horas para o robô vender.")
    }

    // Avalia só este principal para não misturar o turno dele com o de outro cardápio.
    val mCardapio = momento(listOf(cardapio), turnos, casa, agora, fuso)
    mCardapio.valendo.firstOrNull()?.let { j ->
        return EstadoDoCardapio(true, "Valendo agora", "Hoje: pedidos das ${hora(j.aceitaDe, fuso)} às ${hora(j.aceitaAte, fuso)}")
    }
    mCardapio.aindaHoje.firstOrNull()?.let { j ->
        val dia = if (j.aceitaDe.atZone(fuso).toLocalDate() == agora.atZone(fuso).toLocalDate()) "Hoje" else "Amanhã"
        return EstadoDoCardapio(false, "Fechado agora", "$dia: pedidos a partir das ${hora(j.aceitaDe, fuso)}")
    }
    val proxima = mCardapio.proxima ?: return EstadoDoCardapio(false, "Fechado agora", "")
    return EstadoDoCardapio(
        valendo = false,
        titulo = "Fechado agora",
        detalhe = "Abre ${diaDaAbertura(proxima.aceitaDe, agora, fuso)} às ${hora(proxima.aceitaDe, fuso)}",
    )
}

/**
 * O que falta para a casa vender, para a lista de primeiros passos; `null` = já dá para vender. Só olha os cardápios principais:
 * bebida acompanha, não abre a casa. Olha a semana inteira e ignora o "acabou": feijão que acabou hoje não desfaz o passo.
 */
fun oQueFaltaNoCardapio(c: CardapioDaCasa, turnos: List<Turno>, dia: LocalDate): String? {
    val semAcabou = c.copy(itens = c.itens.map { it.copy(acabou = null) }, lista = c.lista.map { it.copy(acabou = null) })
    val principais = c.cardapios.filter { it.ativo && it.tipo == TipoCardapio.PRINCIPAL }
    if (principais.isEmpty()) return "Escolha o que a casa vende"
    val itens = principais.associate { it.id to itensAtivosDoCardapio(semAcabou, it.id) }
    if (itens.values.all { it.isEmpty() }) return "Crie pelo menos um produto"
    val semana = (0L..6L).map { dia.plusDays(it) }
    // Dias da semana em que cada cardápio tem o que vender.
    val vende = itens.mapValues { (_, lista) -> semana.filter { d -> lista.any { situacao(semAcabou, it.id, d) is Situacao.AVenda } }.map { it.dayOfWeek.value }.toSet() }
    if (vende.values.all { it.isEmpty() }) {
        // Opção sem preço também some do cardápio: só faltam opções se, com todo preço preenchido, ainda não desse para vender.
        val comPreco = semAcabou.copy(
            itens = semAcabou.itens.map { it.copy(precoCents = it.precoCents ?: 100) },
            opcoes = semAcabou.opcoes.map { it.copy(precoCents = it.precoCents ?: 100) },
        )
        val soFaltaPreco = itens.values.flatten().any { item ->
            semana.any { d -> situacao(comPreco, item.id, d).let { it is Situacao.AVenda || (it as? Situacao.Sumiu)?.motivo == MotivoSumiu.SEM_PRECO } }
        }
        return if (soFaltaPreco) "Coloque o preço dos produtos" else "Complete as opções dos produtos"
    }
    val doPrincipal = turnos.filter { it.cardapioId in vende }
    if (doPrincipal.none { vende.getValue(it.cardapioId).isNotEmpty() }) return "Coloque os dias e as horas de atendimento"
    return if (doPrincipal.any { it.diaIso in vende.getValue(it.cardapioId) }) null else "Os produtos e os horários estão em dias diferentes"
}

private fun temPreco(o: OpcaoDaEtapa) = (o.precoPorTamanho.values + listOfNotNull(o.precoCents)).any { it > 0L }

fun linhasDosItens(c: CardapioDaCasa, cardapioId: String, dia: LocalDate): List<LinhaDoItem> {
    val listaPorId = c.lista.associateBy { it.id }
    val etapasPorItem = c.etapas.filter { it.ativa }.groupBy { it.itemId }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }.groupBy { it.etapaId }
    return itensAtivosDoCardapio(c, cardapioId).map { item ->
        val etapas = etapasPorItem[item.id].orEmpty()
            .sortedWith(compareBy<Etapa> { it.tipo != TipoEtapa.TAMANHO }.thenBy { it.ordem }.thenBy { it.id })
        val acabouHoje = item.acabou?.valeEm(dia) == true
        // Desligado explica sempre, mesmo no dia em que o item não vale: a chave apagada sem motivo parece defeito.
        val alerta = if (acabouHoje) alertaAcabou(item.acabou) else when (val s = situacao(c, item.id, dia)) {
            is Situacao.AVenda -> avisoDeTamanho(c, item.id, dia)
            is Situacao.Sumiu -> when (s.motivo) {
                // Um sabor sem preço entre quarenta tira a pizza inteira do ar: sem o nome dele, a dona procura às cegas.
                MotivoSumiu.SEM_PRECO -> "Não aparece: falta o preço" +
                    if (item.ondeFicaOPreco == OndeFicaOPreco.SABORES && etapas.filter { it.tipo == TipoEtapa.SABORES }.any { e -> opcoesPorEtapa[e.id].orEmpty().any(::temPreco) }) " de ${limpo(s.onde)}" else ""
                MotivoSumiu.SEM_OPCAO -> "Não aparece: faltam opções em ${minuscula(limpo(s.onde))}"
                MotivoSumiu.ACABOU, MotivoSumiu.FORA_DO_DIA, MotivoSumiu.DESLIGADO -> null
            }
        }
        LinhaDoItem(
            itemId = item.id,
            nome = limpo(item.nome),
            preco = precoDoItem(item, etapas, opcoesPorEtapa, listaPorId),
            detalhe = detalheDoItem(item, etapas, dia),
            alerta = alerta,
            ligado = !acabouHoje,
        )
    }
}

/** O mesmo produto escrito em outro lugar do cardápio: o refrigerante de Bebidas e o do Combo. [onde]: como a casa chama cada lugar. */
data class MesmoNome(val itens: Set<String>, val opcoes: Set<String>, val onde: List<String>)

/**
 * Onde mais está um produto com este [nome], ligado de um jeito diferente do que a casa acabou de deixar ([ligado]). O nome igual não prova
 * que é a mesma coisa (o adicional "Queijo" e o pastel "Queijo"): por isso a tela pergunta, e não desliga sozinha.
 */
fun mesmoNomeEmOutroLugar(c: CardapioDaCasa, nome: String, ligado: Boolean, dia: LocalDate, foraItem: String? = null, foraOpcao: String? = null): MesmoNome? {
    val chave = nomeSimples(nome).ifEmpty { return null }
    val cardapios = c.cardapios.filter { it.ativo }.map { it.id }.toSet()
    val categorias = c.categorias.filter { it.ativa && it.cardapioId in cardapios }.associateBy { it.id }
    val ativos = c.itens.filter { it.ativo && it.categoriaId in categorias }.associateBy { it.id }
    fun diferente(acabou: Acabou?) = (acabou?.valeEm(dia) == true) == ligado
    val itens = ativos.values.filter { it.id != foraItem && nomeSimples(it.nome) == chave && diferente(it.acabou) }
    val iguais = c.lista.filter { it.id != foraOpcao && nomeSimples(it.nome) == chave && diferente(it.acabou) }.map { it.id }.toSet()
    val donoDaEtapa = c.etapas.filter { (it.ativa || it.ehVemTudo) && it.tipo != TipoEtapa.TAMANHO && it.itemId in ativos }.associate { it.id to ativos.getValue(it.itemId) }
    val usadas = c.opcoes.filter { it.ativa && it.opcaoDaCasaId in iguais && it.etapaId in donoDaEtapa }
    if (itens.isEmpty() && usadas.isEmpty()) return null
    val onde = itens.map { categorias.getValue(it.categoriaId).nome } + usadas.map { donoDaEtapa.getValue(it.etapaId).nome }
    return MesmoNome(itens.map { it.id }.toSet(), usadas.map { it.opcaoDaCasaId }.toSet(), onde.map(::limpo).filter { it.isNotEmpty() }.distinct())
}

fun oQueTemHoje(c: CardapioDaCasa, cardapioId: String, dia: LocalDate): List<LinhaDaOpcao> {
    val listaPorId = c.lista.associateBy { it.id }
    val etapasPorItem = c.etapas.filter { (it.ativa || it.ehVemTudo) && it.tipo != TipoEtapa.TAMANHO }.groupBy { it.itemId }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }.groupBy { it.etapaId }
    val etapasPorOpcao = LinkedHashMap<String, LinkedHashSet<String>>()
    // Adicional sem preço em lugar nenhum não aparece para o cliente: ligado e verde, a casa acharia que está vendendo.
    val aparece = mutableSetOf<String>()

    for (item in itensAtivosDoCardapio(c, cardapioId)) {
        val etapas = etapasPorItem[item.id].orEmpty()
            .sortedWith(compareBy<Etapa> { it.ordem }.thenBy { it.id })
        for (etapa in etapas) {
            val nomeEtapa = minuscula(limpo(etapa.nome))
            for ((op, daCasa) in opcoesAtivas(opcoesPorEtapa, listaPorId, etapa.id)) {
                if (etapa.tipo != TipoEtapa.ESCOLHA || op.precoCents != null || op.precoPorTamanho.isNotEmpty()) aparece += daCasa.id
                val nomes = etapasPorOpcao.getOrPut(daCasa.id) { LinkedHashSet() }
                if (nomeEtapa.isNotEmpty()) nomes += nomeEtapa
            }
        }
    }

    return etapasPorOpcao.map { (id, nomesEtapas) ->
        val daCasa = listaPorId.getValue(id)
        val acabouHoje = daCasa.acabou?.valeEm(dia) == true
        LinhaDaOpcao(
            opcaoDaCasaId = daCasa.id,
            nome = limpo(daCasa.nome),
            detalhe = maiuscula(nomesEtapas.joinToString(", ")),
            alerta = when {
                acabouHoje -> alertaAcabou(daCasa.acabou)
                id !in aparece -> "Não aparece: falta o preço"
                dia !in daCasa.dias -> "Hoje não aparece: só ${minuscula(textoDosDias(daCasa.dias.iso))}"
                else -> null
            },
            ligado = !acabouHoje,
        )
    }
}

private fun itensAtivosDoCardapio(c: CardapioDaCasa, cardapioId: String): List<Item> {
    val categorias = c.categorias.filter { it.cardapioId == cardapioId && it.ativa }.associateBy { it.id }
    return c.itens.filter { it.ativo && it.categoriaId in categorias }
        .sortedWith(
            compareBy<Item> { categorias.getValue(it.categoriaId).ordem }
                .thenBy(porNome) { categorias.getValue(it.categoriaId).nome }
                .thenBy { categorias.getValue(it.categoriaId).id }
                .thenBy { it.ordem }
                .thenBy(porNome) { it.nome }
                .thenBy { it.id },
        )
}

private fun opcoesAtivas(
    opcoesPorEtapa: Map<String, List<OpcaoDaEtapa>>,
    listaPorId: Map<String, OpcaoDaCasa>,
    etapaId: String,
): List<Pair<OpcaoDaEtapa, OpcaoDaCasa>> = opcoesPorEtapa[etapaId].orEmpty()
    .mapNotNull { opcao -> listaPorId[opcao.opcaoDaCasaId]?.let { opcao to it } }
    .sortedWith(compareBy<Pair<OpcaoDaEtapa, OpcaoDaCasa>> { it.first.ordem }.thenBy(porNome) { it.second.nome }.thenBy { it.first.id })
    .groupBy { it.first.grupo }.values.flatten()

private fun precoDoItem(
    item: Item,
    etapas: List<Etapa>,
    opcoesPorEtapa: Map<String, List<OpcaoDaEtapa>>,
    listaPorId: Map<String, OpcaoDaCasa>,
): String = when (item.ondeFicaOPreco) {
    OndeFicaOPreco.ITEM -> item.precoCents?.takeUnless { item.faltaOPreco(etapas) { id -> opcoesPorEtapa[id].orEmpty() } }?.let(::dinheiro) ?: "Coloque o preço"
    OndeFicaOPreco.TAMANHO -> {
        val tamanhos = etapas.firstOrNull { it.tipo == TipoEtapa.TAMANHO }
            ?.let { opcoesAtivas(opcoesPorEtapa, listaPorId, it.id) }.orEmpty()
        if (tamanhos.isEmpty() || tamanhos.all { (it.first.precoCents ?: 0L) == 0L }) {
            "Coloque o preço"
        } else {
            tamanhos.joinToString(" · ") { (op, casa) ->
                val nome = limpo(casa.nome)
                op.precoCents?.takeIf { it > 0L }?.let { "$nome ${dinheiro(it)}" } ?: "$nome sem preço"
            }
        }
    }
    OndeFicaOPreco.SABORES -> {
        val sabores = etapas.firstOrNull { it.tipo == TipoEtapa.SABORES }
            ?.let { opcoesAtivas(opcoesPorEtapa, listaPorId, it.id) }.orEmpty()
        if (sabores.isEmpty()) {
            "Coloque o preço"
        } else {
            val tamanhos = etapas.firstOrNull { it.tipo == TipoEtapa.TAMANHO }
                ?.let { opcoesAtivas(opcoesPorEtapa, listaPorId, it.id) }.orEmpty()
            if (tamanhos.isEmpty()) {
                val valores = sabores.mapNotNull { it.first.principalEm(null)?.takeIf { v -> v > 0L } }
                if (valores.isEmpty()) "Coloque o preço" else faixaDePreco(valores)
            } else {
                val porTamanho = tamanhos.map { (tam, casa) ->
                    limpo(casa.nome) to sabores.mapNotNull { it.first.principalEm(tam.id)?.takeIf { v -> v > 0L } }
                }
                if (porTamanho.all { it.second.isEmpty() }) {
                    "Coloque o preço"
                } else {
                    porTamanho.joinToString(" · ") { (nome, valores) ->
                        if (valores.isEmpty()) "$nome sem preço" else "$nome ${faixaDePreco(valores)}"
                    }
                }
            }
        }
    }
}

private fun faixaDePreco(valores: List<Long>): String {
    val min = valores.min()
    val max = valores.max()
    return if (min == max) dinheiro(min) else "${dinheiro(min)} a ${dinheiro(max)}"
}

private fun detalheDoItem(item: Item, etapas: List<Etapa>, dia: LocalDate): String {
    if (item.dias != Dias.TODOS) {
        val dias = "Só ${minuscula(textoDosDias(item.dias.iso))}."
        return if (dia in item.dias) dias else "$dias Hoje não aparece"
    }
    val nomes = etapas.map { minuscula(limpo(it.nome)) }.filter { it.isNotEmpty() }
    return if (nomes.isEmpty()) "" else maiuscula(nomes.joinToString(", "))
}

private fun alertaAcabou(acabou: Acabou?): String =
    if (acabou?.soNoDia != null) "ACABOU · só hoje, volta às 6h" else "ACABOU · até você religar"

private fun dinheiro(cents: Long): String = reais(cents).removeSuffix(",00")

private val porNome: Comparator<String> = run {
    val collator = Collator.getInstance(Locale("pt", "BR")).apply { strength = Collator.SECONDARY }
    Comparator { a, b -> synchronized(collator) { collator.compare(a, b) } }
}
