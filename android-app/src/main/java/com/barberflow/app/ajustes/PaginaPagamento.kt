package com.barberflow.app.ajustes

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.adega.ui.pedidosNowEpochMs
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.lojapronta.Acao
import com.barberflow.app.lojapronta.Cartao
import com.barberflow.app.mensagens.describePixKey
import com.barberflow.app.mensagens.erroDaChavePix
import com.barberflow.app.mensagens.normalizePixKey
import kotlinx.coroutines.flow.first

private const val MAX_PEDIDOS_NO_AVISO = 5

/** O que o dono precisa saber depois de salvar a chave. Fica na tela até ele fechar. */
internal fun ressalvaDoPix(antes: StoreSettings, depois: StoreSettings, noPix: List<Int>): String? {
    val numeros = noPix.sorted().map { "#$it" }
    // Ninguém lê vinte números num aviso: passou de cinco, os outros estão na tela Pedidos.
    val quais = if (numeros.size > MAX_PEDIDOS_NO_AVISO) numeros.take(MAX_PEDIDOS_NO_AVISO) + "mais ${numeros.size - MAX_PEDIDOS_NO_AVISO}" else numeros
    val receberam = when {
        antes.pixKey.isBlank() || antes.pixKey == depois.pixKey || quais.isEmpty() -> null
        quais.size == 1 -> "O pedido ${quais.single()} recebeu a chave"
        else -> "Os pedidos ${quais.dropLast(1).joinToString(", ")} e ${quais.last()} receberam a chave"
    }
    if (depois.pixKey.isBlank()) return receberam?.let { "Chave Pix removida. $it que você tirou." }
    val antiga = receberam?.let { "$it antiga. Se ela não vale mais, avise ${if (quais.size == 1) "o cliente" else "os clientes"}." }
    val titular = "Falta o nome do titular: sem ele o cliente vê o nome da casa.".takeIf { depois.pixHolderName.isBlank() }
    return listOfNotNull(antiga, titular).ifEmpty { null }?.joinToString(" ", prefix = "Pix salvo. ")
}

/** Pedidos abertos no Pix, os das últimas horas: o que ficou esquecido aberto ontem não é mais de ninguém que ainda vá pagar. */
private suspend fun pedidosNoPix(db: AppDatabase): List<Int> =
    OpenOrderPolicy.countingOpenOrders(db.orders().openOrdersFlow().first().map { it.toDomain() }, pedidosNowEpochMs()).filter { it.temParteNoPix }.map { it.orderNumber }

/** As chaves gravam na hora; a chave Pix e o nome gravam no botão. Pix sem chave não liga: a página pede a chave primeiro. */
@Composable
internal fun PaginaPagamento(p: NaPagina) {
    val loja = p.dados.loja
    val pixLigado = loja.accepts(PaymentMethod.PIX)
    var querPix by rememberSaveable { mutableStateOf(false) }
    var chave by rememberSaveable { mutableStateOf(loja.pixKey) }
    var titular by rememberSaveable { mutableStateOf(loja.pixHolderName) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, p.fechar)
    val pedindoAChave = pixLigado || querPix

    val escrita = chave.trim()
    val quebrada = chave.any { it == '\n' || it == '\r' }
    val normalizada: String? = when {
        quebrada -> null
        escrita.isEmpty() -> ""
        escrita == loja.pixKey -> escrita
        else -> normalizePixKey(escrita)
    }
    val erroChave = when {
        normalizada == null -> erroDaChavePix(escrita)
        // Ligando agora e sem chave: não há o que mandar ao cliente. Apagar a chave de quem já tem Pix é o jeito antigo de tirar.
        normalizada.isEmpty() && !pixLigado -> "Escreva a sua chave Pix."
        else -> null
    }
    val erroTitular = when {
        titular.any { it == '\n' || it == '\r' } -> "O nome não pode ter quebra de linha."
        titular.trim().length > 60 -> "Use no máximo 60 caracteres."
        else -> null
    }

    PaginaDeAjuste(
        titulo = "Formas de pagamento",
        ocupado = p.ocupado,
        aoVoltar = p.voltar,
        mudou = pedindoAChave && (chave != loja.pixKey || titular != loja.pixHolderName),
        erro = gravacao.erro,
        salvar = if (!pedindoAChave) null else Acao("Salvar") {
            conferido = true
            if (erroChave == null && erroTitular == null && normalizada != null) {
                gravacao.gravar(if (normalizada.isEmpty()) "Chave Pix removida." else "Pix salvo.") {
                    mudarLoja(p.db, { antes, depois -> ressalvaDoPix(antes, depois, pedidosNoPix(p.db)) }) {
                        it.copy(
                            acceptPix = normalizada.isNotEmpty() && (querPix || it.pixKey.isBlank() || it.acceptPix),
                            pixKey = normalizada,
                            pixHolderName = titular.trim(),
                        )
                    }
                }
            }
        },
    ) {
        Cartao(
            {
                LinhaDeChave("Dinheiro", loja.acceptCash, !p.ocupado) { ligar ->
                    p.host.gravarNaHora(if (ligar) "Dinheiro ligado." else "Dinheiro desligado.") { mudarLoja(p.db) { it.copy(acceptCash = ligar) } }
                }
            },
            {
                LinhaDeChave("Cartão na maquininha", loja.acceptCardOnDelivery, !p.ocupado) { ligar ->
                    p.host.gravarNaHora(if (ligar) "Cartão ligado." else "Cartão desligado.") { mudarLoja(p.db) { it.copy(acceptCardOnDelivery = ligar) } }
                }
            },
            {
                LinhaDeChave("Pix", pedindoAChave, !p.ocupado) { ligar ->
                    when {
                        !ligar && !pixLigado -> querPix = false
                        !ligar -> {
                            querPix = false
                            p.host.gravarNaHora("Pix desligado.") { mudarLoja(p.db) { it.copy(acceptPix = false) } }
                        }
                        loja.pixKey.isBlank() -> querPix = true
                        else -> p.host.gravarNaHora("Pix ligado.") { mudarLoja(p.db) { it.copy(acceptPix = it.pixKey.isNotBlank()) } }
                    }
                }
            },
        )
        if (pedindoAChave) {
            Campo(
                "Sua chave Pix", chave, { chave = it; gravacao.mexeu() }, p.ocupado,
                erro = erroChave.takeIf { conferido },
                ajuda = when {
                    normalizada.isNullOrEmpty() -> "Celular com DDD, CPF, CNPJ, e-mail ou chave aleatória."
                    escrita == loja.pixKey -> null
                    // Só repete a chave quando ela vai ser guardada de outro jeito.
                    normalizada == escrita -> describePixKey(normalizada)
                    else -> "${describePixKey(normalizada)}: $normalizada"
                },
                teclado = KeyboardOptions(imeAction = ImeAction.Next),
            )
            Campo(
                "Nome que aparece no banco", titular, { titular = it; gravacao.mexeu() }, p.ocupado,
                erro = erroTitular.takeIf { conferido },
                exemplo = "Ex.: José da Silva",
                teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            )
        }
    }
}
