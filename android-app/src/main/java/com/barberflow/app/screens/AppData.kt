package com.barberflow.app.screens

import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import java.time.ZoneId

/**
 * Tudo que o dono do banco (OperationalApp) já leu, entregue a toda tela. Acrescentar um dado aqui não muda
 * a assinatura de nenhuma tela: é por isso que as telas de aba podem ser refeitas em paralelo sem tocar o host.
 */
internal data class AppData(
    val clients: List<ClientEntity>,
    val messagingBindings: List<MessagingBindingEntity>,
    /** `null` até o banco responder. Atenção: o `paused` daqui é do simulador, não do robô do WhatsApp. */
    val botSettings: BotSettingsEntity?,
    val zone: ZoneId,
    val clientsLoaded: Boolean = true,
    val messagingBindingsLoaded: Boolean = true,
    /** Sessões das conversas do robô; só o cartão "Esperando atendimento" da tela Clientes lê. */
    val conversations: List<ConversationSessionEntity> = emptyList(),
    val conversationsLoaded: Boolean = true,
    /** A leitura das sessões falhou (só elas): o cartão "Esperando atendimento" não tem de onde sair e Clientes avisa, calmo. */
    val conversationsFailed: Boolean = false,
    /** Nova tentativa de leitura das conversas (botão "Tentar de novo" do cartão 02d) em andamento. */
    val conversationsRetrying: Boolean = false,
    /** Verdadeiro depois da primeira resposta do Flow `bot_settings` (distingue tabela vazia de leitura pendente). */
    val botSettingsLoaded: Boolean = true,
)

/** O que a tela pode pedir ao host: gravar com aviso de resultado e ir a outro lugar. */
internal class ScreenHost(
    /** Há uma gravação em andamento: os botões que gravam ficam desligados. */
    val busy: Boolean,
    /** Roda a gravação, mostra o texto devolvido no topo e trata o erro. É o `execute` de sempre. */
    val execute: Execute,
    val navigate: (Destination) -> Unit,
    /** Abre a aba Clientes já no filtro "Com você". Sem chamador na Adega hoje (nenhuma tela de pedidos tem o cartão de conversas); fica pronto. */
    val openClientesComVoce: () -> Unit = { navigate(Destination.Tab(MainTab.CLIENTES)) },
    /** Abre a aba Cardápio já nos horários de atendimento. */
    val openHorarios: () -> Unit = { navigate(Destination.Tab(MainTab.CARDAPIO)) },
) {
    fun openInstalacao() = navigate(Destination.Instalacao)
}
