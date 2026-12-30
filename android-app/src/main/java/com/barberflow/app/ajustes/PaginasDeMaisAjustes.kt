package com.barberflow.app.ajustes

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.room.withTransaction
import com.barberflow.app.BuildConfig
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.adega.conversation.sample.TestarRoboDialog
import com.barberflow.app.adega.data.CasaParaTestar
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.ui.OrderMessages
import com.barberflow.app.conversation.ConversationStyles
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.instalacao.startSettingsActivitySafely
import com.barberflow.app.instalacao.timezoneLabel
import com.barberflow.app.lojapronta.Acao
import com.barberflow.app.lojapronta.Cartao
import com.barberflow.app.lojapronta.Linha
import com.barberflow.app.lojapronta.Secao
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.RobotAlerts
import com.barberflow.app.messaging.rememberRobotStatus
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.screens.PRIVACY_POLICY_FALLBACK_MESSAGE
import com.barberflow.app.screens.PRIVACY_POLICY_URL
import com.barberflow.app.ui.DialogoConfirmarApagar
import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.tryAcquireTapWindow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal fun jeitoEmTexto(umPorVez: Boolean) = if (umPorVez) "Manda um número por vez" else "Manda tudo na mesma mensagem"

private class TesteAberto(val casa: CasaParaTestar?)

@Composable
internal fun PaginaMaisAjustes(p: NaPagina) {
    val casa = p.dados.casa
    val contexto = LocalContext.current
    val escopo = rememberCoroutineScope()
    val abrindoTeste = remember { AtomicBoolean(false) }
    var teste by remember { mutableStateOf<TesteAberto?>(null) }
    val somLigado = lembrarSomDePedido(contexto)
    PaginaDeAjuste("Mais ajustes", p.ocupado, p.voltar) {
        Secao("Restaurante")
        Cartao(
            { Linha("Nome do restaurante", p.dados.loja.storeName.trim().ifEmpty { "Falta colocar" }, !p.ocupado) { p.abrir(AjusteItem.NOME) } },
            { Linha("WhatsApp da cozinha", cozinhaEmTexto(casa.mandarParaCozinha, casa.telefoneDaCozinha), !p.ocupado) { p.abrir(AjusteItem.COZINHA) } },
        )
        Secao("Robô")
        Cartao(
            {
                LinhaDeChave("Emojis nas mensagens", p.dados.comEmojis, !p.ocupado) { ligar ->
                    p.host.gravarNaHora(if (ligar) "Mensagens com emojis." else "Mensagens sem emojis.") {
                        p.db.withTransaction {
                            val hoje = p.db.dao().conversationPreferences() ?: ConversationPreferencesEntity()
                            p.db.dao().saveConversationPreferences(hoje.copy(stylePresetId = if (ligar) ConversationStyles.PADRAO else ConversationStyles.ENXUTO))
                        }
                        null
                    }
                }
            },
            { Linha("Cliente que escolhe 2 itens", jeitoEmTexto(casa.umPorVez), !p.ocupado) { p.abrir(AjusteItem.ESCOLHE) } },
            {
                Linha("Testar o robô", "Nenhum cliente recebe") {
                    if (teste == null && abrindoTeste.compareAndSet(false, true)) {
                        escopo.launch {
                            try {
                                teste = TesteAberto(
                                    try {
                                        withContext(Dispatchers.IO) { RoomCasaRepository(p.db).paraTestar(agora = Instant.now()) }
                                    } catch (cancelado: CancellationException) {
                                        throw cancelado
                                    } catch (_: Exception) {
                                        null
                                    },
                                )
                            } finally {
                                abrindoTeste.set(false)
                            }
                        }
                    }
                }
            },
        )
        Secao("Celular")
        Cartao(
            { Linha("Som de pedido novo", if (somLigado) "Ligado" else "Desligado") { abrirSomDePedido(contexto) } },
            {
                Linha("Guardar ou mandar a loja", "Cópia e arquivo para outra pessoa", !p.ocupado) {
                    p.host.navigate(Destination.InstalacaoItem(InstallItem.COPIA))
                }
            },
            { Linha("Aplicativo e ajuda", "Atualizar, ativação e suporte", !p.ocupado) { p.abrir(AjusteItem.APLICATIVO) } },
        )
    }
    teste?.let { aberto -> TestarRoboDialog(casa = aberto.casa, onDismiss = { teste = null }) }
}

private fun cozinhaEmTexto(manda: Boolean, telefone: String) = when {
    !manda -> "Desligado"
    telefone.isBlank() -> "Escolher a cada pedido"
    else -> telefone.trim()
}

/** O som é um ajuste do Android: aqui só se lê, e se relê quando a pessoa volta de lá. */
@Composable
private fun lembrarSomDePedido(contexto: Context): Boolean {
    var ligado by remember { mutableStateOf(somDePedidoLigado(contexto)) }
    val dono = LocalLifecycleOwner.current
    LaunchedEffect(dono) { dono.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { ligado = somDePedidoLigado(contexto) } }
    return ligado
}

internal fun somDePedidoLigado(contexto: Context): Boolean {
    if (!RobotAlerts.canPost(contexto)) return false
    // Canal que ainda não existe nasce com som.
    val canal = contexto.getSystemService(NotificationManager::class.java)?.getNotificationChannel(OrderAlerts.CHANNEL_ID) ?: return true
    return canal.importance >= NotificationManager.IMPORTANCE_DEFAULT && canal.sound != null
}

private fun abrirSomDePedido(contexto: Context) {
    OrderAlerts(contexto).ensureChannel()
    val doCanal = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, contexto.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, OrderAlerts.CHANNEL_ID)
    val doApp = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, contexto.packageName)
    // Com os avisos do aplicativo desligados, a tela do canal não resolve: a do aplicativo, sim.
    val primeiro = if (RobotAlerts.canPost(contexto)) doCanal else doApp
    if (!startSettingsActivitySafely(contexto, primeiro) && !startSettingsActivitySafely(contexto, doApp)) {
        Toast.makeText(contexto, "Abra os ajustes do celular, em Notificações, Rango em Dia.", Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun PaginaNome(p: NaPagina) {
    val hoje = p.dados.loja.storeName
    var nome by rememberSaveable { mutableStateOf(hoje) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, p.fechar)
    val escrito = nome.trim()
    val erro = when {
        escrito.isEmpty() -> "Coloque o nome. Sem ele o robô não responde."
        escrito.length > 60 -> "Use no máximo 60 caracteres."
        else -> null
    }
    PaginaDeAjuste(
        titulo = "Nome do restaurante",
        ocupado = p.ocupado,
        aoVoltar = p.voltar,
        mudou = nome != hoje,
        erro = gravacao.erro,
        salvar = Acao("Salvar") {
            conferido = true
            if (erro == null) gravacao.gravar("Nome salvo.") { mudarLoja(p.db) { it.copy(storeName = escrito) } }
        },
    ) {
        Explicacao("O cliente vê esse nome nas mensagens do robô.")
        Campo(
            "Nome", nome, { nome = it; gravacao.mexeu() }, p.ocupado,
            erro = erro.takeIf { conferido },
            exemplo = "Ex.: Cantina da Vila",
            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        )
    }
}

@Composable
internal fun PaginaCozinha(p: NaPagina) {
    val casa = p.dados.casa
    var numero by rememberSaveable { mutableStateOf(casa.telefoneDaCozinha) }
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, p.fechar)
    val escrito = numero.trim()
    val erro = "Escreva o telefone com DDD, sem o zero na frente.".takeIf { escrito.isNotEmpty() && OrderMessages.waMeDigits(escrito) == null }
    PaginaDeAjuste(
        titulo = "WhatsApp da cozinha",
        ocupado = p.ocupado,
        aoVoltar = p.voltar,
        mudou = numero != casa.telefoneDaCozinha,
        erro = gravacao.erro,
        salvar = Acao("Salvar") {
            conferido = true
            if (erro == null) {
                gravacao.gravar(if (escrito.isEmpty()) "Você escolhe para quem mandar a cada pedido." else "WhatsApp da cozinha salvo.") {
                    mudarCasa(p.db) { it.copy(telefoneDaCozinha = escrito) }
                }
            }
        },
    ) {
        Campo(
            "Número", numero, { numero = safeTake(it, 40); gravacao.mexeu() }, p.ocupado,
            erro = erro.takeIf { conferido },
            ajuda = "Para mandar a um grupo, deixe em branco e escolha a cada pedido.",
            exemplo = "Ex.: 34 99999-0000",
            teclado = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
        )
        Cartao({
            LinhaDeChave("Mandar quando eu aceitar", casa.mandarParaCozinha, !p.ocupado, "O WhatsApp abre e você toca em enviar") { ligar ->
                p.host.gravarNaHora(if (ligar) "Ao aceitar, o WhatsApp abre com o pedido escrito." else "Aceitar não abre mais o WhatsApp.") {
                    mudarCasa(p.db) { it.copy(mandarParaCozinha = ligar) }
                }
            }
        })
        Explicacao("Se o robô responder à cozinha, bloqueie o contato dela em Clientes.")
    }
}

@Composable
internal fun PaginaEscolhe(p: NaPagina) {
    PaginaDeAjuste("Cliente que escolhe 2 itens", p.ocupado, p.voltar) {
        Explicacao("Quando ele pode escolher mais de uma coisa, como 2 misturas:")
        Cartao(
            { Jeito(p, umPorVez = true, "Um número por mensagem", "Ele manda 1 e, depois, manda 2.") },
            { Jeito(p, umPorVez = false, "Tudo na mesma mensagem", "Ele manda 1 e 2 de uma vez.") },
        )
    }
}

@Composable
private fun Jeito(p: NaPagina, umPorVez: Boolean, nome: String, exemplo: String) {
    val marcado = p.dados.casa.umPorVez == umPorVez
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = marcado, enabled = !p.ocupado, role = Role.RadioButton) {
                if (!marcado) {
                    p.host.gravarNaHora(if (umPorVez) "O cliente manda um número por mensagem." else "O cliente manda tudo na mesma mensagem.") {
                        mudarCasa(p.db) { it.copy(umPorVez = umPorVez) }
                    }
                }
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = marcado, onClick = null, enabled = !p.ocupado)
        NomeEEstado(nome, exemplo, Modifier.weight(1f))
    }
}

/** [aoApagar] é a mesma exclusão de sempre, com a mesma confirmação. */
@Composable
internal fun PaginaAplicativo(p: NaPagina, aoApagar: () -> Unit) {
    val contexto = LocalContext.current
    val robo by rememberRobotStatus(p.db)
    val toque = remember { AtomicLong(-1L) }
    PaginaDeAjuste("Aplicativo e ajuda", p.ocupado, p.voltar) {
        Cartao(
            { Linha("Atualizar o aplicativo", "Versão ${BuildConfig.VERSION_NAME}", !p.ocupado) { p.host.navigate(Destination.InstalacaoItem(InstallItem.ATUALIZACOES)) } },
            {
                val ativado = robo?.licensed
                val texto = if (ativado == null) "Conferindo…" else if (ativado) "Ativado" else "Falta ativar"
                Linha("Código de ativação", texto, !p.ocupado) { p.host.navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO)) }
            },
            {
                val fuso = if (p.data.botSettingsLoaded) timezoneLabel(p.data.zone.id) else "Conferindo…"
                Linha("Hora da cidade", fuso, !p.ocupado) { p.host.navigate(Destination.InstalacaoItem(InstallItem.HORA)) }
            },
        )
        Cartao(
            {
                Linha("Pedir ajuda pelo WhatsApp") {
                    if (tryAcquireTapWindow(toque, SystemClock.elapsedRealtime())) pedirAjuda(contexto)
                }
            },
            {
                Linha("Política de privacidade") {
                    if (tryAcquireTapWindow(toque, SystemClock.elapsedRealtime()) &&
                        !startSettingsActivitySafely(contexto, Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)))
                    ) {
                        Toast.makeText(contexto, PRIVACY_POLICY_FALLBACK_MESSAGE, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
        ApagarDados(p.ocupado, aoApagar)
    }
}

/** Apagar tudo deste celular, com a pergunta antes. Enquanto algo grava, nada aqui responde, nem o segundo toque de um toque duplo. */
@Composable
internal fun ApagarDados(ocupado: Boolean, aoApagar: () -> Unit) {
    val execucao = LocalOperationalExecutionState.current
    val execucaoAgora by rememberUpdatedState(execucao)
    val ocupadoAgora by rememberUpdatedState(ocupado)
    val travado = ocupado || execucao?.busy == true
    fun gravando(): Boolean = ocupadoAgora || execucaoAgora?.busy == true || execucaoAgora?.inFlight?.get() == true
    var perguntando by rememberSaveable { mutableStateOf(false) }
    Cartao({ Linha("Apagar dados do aplicativo", habilitada = !travado, cor = MaterialTheme.colorScheme.error) { if (!gravando()) perguntando = true } })
    if (perguntando) {
        DialogoConfirmarApagar(
            titulo = "Apagar dados deste aparelho?",
            texto = "Clientes, cardápio, bairros, pedidos e configurações da casa serão apagados deste aparelho. Clientes que pediram exclusão continuam excluídos. Faça uma cópia antes se precisar guardar.",
            botao = "Apagar dados",
            habilitado = !travado,
            onCancelar = { if (!gravando()) perguntando = false },
            onConfirmar = {
                if (perguntando && !gravando()) {
                    perguntando = false
                    aoApagar()
                }
            },
        )
    }
}

/** O aplicativo não sabe o número de quem vendeu: abre a escolha de conversa com a mensagem começada. */
private fun pedirAjuda(contexto: Context) {
    val mensagem = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "Preciso de ajuda com o Rango em Dia (versão ${BuildConfig.VERSION_NAME}).")
    if (!startSettingsActivitySafely(contexto, Intent.createChooser(mensagem, "Pedir ajuda pelo WhatsApp"))) {
        Toast.makeText(contexto, "Abra o WhatsApp e fale com quem te vendeu o aplicativo.", Toast.LENGTH_LONG).show()
    }
}
