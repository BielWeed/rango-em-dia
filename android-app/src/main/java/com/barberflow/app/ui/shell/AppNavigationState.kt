package com.barberflow.app.ui.shell

import androidx.compose.runtime.saveable.Saver

/**
 * Onde o usuário está, de qual aba ele veio e se alguém pediu a aba Clientes já no filtro "Com você" ([clientesComVoce]).
 * Máquina de estados pura e imutável: não conhece Compose, Android nem banco. É o que sobrevive à rotação e à
 * morte do processo ([Saver], só tipos simples) e o que o teste exercita sem precisar de tela.
 *
 * Regra do voltar ([onBack], a única fonte dela): item da Instalação, Bateria ou RoboGuia -> a página dos Ajustes que o abriu, ou a
 * Instalação; Instalação -> aba de origem; página dos Ajustes -> a página que a abriu, ou a aba de origem; aba que não é a [MainTab.HOME] -> [MainTab.HOME]; [MainTab.HOME] -> `null` (o Android fecha o app).
 * Diálogo ou folha aberta fecha antes, por conta do próprio componente.
 */
data class AppNavigationState(
    val destination: Destination = Destination.Tab(MainTab.HOME),
    /** Aba de onde a Instalação foi aberta. Só importa enquanto o destino não é uma aba. */
    val origin: MainTab = MainTab.HOME,
    /**
     * Pedido de quem navegou: abrir Clientes no filtro "Com você". É um PEDIDO, não um filtro: a tela de Clientes o atende uma vez e o
     * aplicativo o apaga ([consumeClientesComVoce]), senão girar a tela devolveria o filtro que a dona já tinha trocado.
     */
    val clientesComVoce: Boolean = false,
    /** Pedido de Ajustes: abrir o Cardápio já nos horários. Não vai para o estado salvo: se o Android matar o app no meio, é só tocar de novo. */
    val horarios: Boolean = false,
    /** A página dos Ajustes que abriu esta tela: é para ela que o voltar leva. */
    val ajuste: AjusteItem? = null,
) {
    /** Ir para [target]; a aba de origem passa a ser a aba onde o usuário estava. */
    fun navigate(target: Destination): AppNavigationState {
        val from = (destination as? Destination.Tab)?.tab ?: origin
        return when (target) {
            is Destination.Tab -> AppNavigationState(target, target.tab)
            is Destination.Ajuste -> AppNavigationState(target, from, ajuste = (destination as? Destination.Ajuste)?.item)
            // Dali em diante o voltar é para ela, não para a página que abriu a tela anterior.
            Destination.Instalacao -> AppNavigationState(target, from)
            else -> AppNavigationState(target, from, ajuste = (destination as? Destination.Ajuste)?.item ?: ajuste)
        }
    }

    /** Abre a aba Clientes pedindo o filtro "Com você". */
    fun openClientesComVoce(): AppNavigationState =
        navigate(Destination.Tab(MainTab.CLIENTES)).copy(clientesComVoce = true)

    /** O pedido já foi atendido: quem estiver em Clientes fica onde a dona pôs o filtro. */
    fun consumeClientesComVoce(): AppNavigationState = if (clientesComVoce) copy(clientesComVoce = false) else this

    /** Abre a aba Cardápio já na tela de horários. */
    fun openHorarios(): AppNavigationState = navigate(Destination.Tab(MainTab.CARDAPIO)).copy(horarios = true)

    fun consumeHorarios(): AppNavigationState = if (horarios) copy(horarios = false) else this

    /** O estado depois de apertar voltar, ou `null` quando não há para onde voltar dentro do app. */
    fun onBack(): AppNavigationState? = when (val current = destination) {
        is Destination.InstalacaoItem, Destination.Bateria, Destination.RoboGuia ->
            if (ajuste == null) AppNavigationState(Destination.Instalacao, origin) else deVoltaA(ajuste)
        is Destination.Ajuste -> if (ajuste == null) AppNavigationState(Destination.Tab(origin), origin) else deVoltaA(ajuste)
        Destination.Instalacao -> AppNavigationState(Destination.Tab(origin), origin)
        is Destination.Tab -> if (current.tab == MainTab.HOME) null else AppNavigationState(Destination.Tab(MainTab.HOME), MainTab.HOME)
    }

    /** Só tipos simples (texto): cabem no Bundle sem Parcelable. */
    private fun deVoltaA(pagina: AjusteItem) = AppNavigationState(Destination.Ajuste(pagina), origin, ajuste = pagina.pai)

    fun encode(): ArrayList<Any> = arrayListOf(
        when (val current = destination) {
            is Destination.Tab -> "tab:${current.tab.name}"
            Destination.Instalacao -> "inst"
            Destination.Bateria -> "bateria"
            Destination.RoboGuia -> "robo-guia"
            is Destination.InstalacaoItem -> "item:${current.item.name}"
            is Destination.Ajuste -> "ajuste:${current.item.name}"
        },
        origin.name,
        clientesComVoce,
        ajuste?.name.orEmpty(),
    )

    companion object {
        val Initial = AppNavigationState()

        /** Qualquer coisa que não seja reconhecida (versão antiga, lixo, aba ou item que não existe mais) volta ao início em vez de derrubar o app. */
        fun decode(raw: List<*>?): AppNavigationState {
            // 4 itens desde a aba Ajustes (o 4º é a página que abriu a tela técnica). O estado salvo antes da atualização volta ao início.
            if (raw == null || raw.size != 4) return Initial
            val code = raw[0] as? String ?: return Initial
            val origin = MainTab.entries.firstOrNull { it.name == raw[1] } ?: return Initial
            val comVoce = raw[2] as? Boolean ?: return Initial
            val destination = when {
                code == "inst" -> Destination.Instalacao
                code == "bateria" -> Destination.Bateria
                code == "robo-guia" -> Destination.RoboGuia
                code.startsWith("tab:") -> MainTab.entries.firstOrNull { it.name == code.removePrefix("tab:") }?.let { Destination.Tab(it) }
                code.startsWith("item:") -> InstallItem.entries.firstOrNull { it.name == code.removePrefix("item:") }?.let { Destination.InstalacaoItem(it) }
                code.startsWith("ajuste:") -> AjusteItem.entries.firstOrNull { it.name == code.removePrefix("ajuste:") }?.let { Destination.Ajuste(it) }
                else -> null
            } ?: return Initial
            return AppNavigationState(destination, origin, comVoce, ajuste = AjusteItem.entries.firstOrNull { it.name == raw[3] })
        }

        val Saver: Saver<AppNavigationState, List<Any>> = Saver(save = { it.encode() }, restore = { decode(it) })
    }
}
