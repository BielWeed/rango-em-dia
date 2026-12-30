package com.barberflow.app.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** As quatro abas da barra inferior. [HOME] é a aba inicial: voltar de outra aba traz para ela e voltar dela fecha o app. */
enum class MainTab(val label: String) {
    PEDIDOS("Pedidos"),
    CARDAPIO("Cardápio"),
    CLIENTES("Clientes"),
    ADEGA("Ajustes"),
    ;

    companion object {
        val HOME: MainTab = PEDIDOS
    }
}

/** As telas técnicas: abrem por "Não está respondendo?" ou por "Mais ajustes". */
enum class InstallItem(val label: String) {
    ATIVACAO("Ativação"),
    FUNCIONAMENTO("Funcionamento"),
    ATUALIZACOES("Atualizações"),
    COPIA("Guardar ou mandar a loja"),
    AJUDA("Ajuda"),
    HORA("Hora da cidade"),
}

/** As páginas da aba Ajustes. [pai]: a página de onde ela se abre; nula é a própria aba. */
enum class AjusteItem(val label: String, val pai: AjusteItem? = null) {
    HORARIO("Horário de venda"),
    BEBIDA("Bebida alcoólica", HORARIO),
    ENTREGA("Entrega e taxas"),
    MINIMO("Pedido mínimo", ENTREGA),
    RETIRADA("Retirada no local"),
    PAGAMENTO("Formas de pagamento"),
    MAIS("Mais ajustes"),
    NOME("Nome do restaurante", MAIS),
    COZINHA("WhatsApp da cozinha", MAIS),
    ESCOLHE("Cliente que escolhe 2 itens", MAIS),
    APLICATIVO("Aplicativo e ajuda", MAIS),
}

/** Lugar nomeado do app. Substitui o antigo índice numérico de aba: nada navega por número. */
sealed interface Destination {
    data class Tab(val tab: MainTab) : Destination
    data class Ajuste(val item: AjusteItem) : Destination
    /** "Não está respondendo?": o que falta para o robô atender, e onde se resolve. */
    data object Instalacao : Destination
    data class InstalacaoItem(val item: InstallItem) : Destination
    /** Passo a passo "Deixar o robô sempre ligado"; abre pela linha da bateria no checklist da Instalação. */
    data object Bateria : Destination
    /** Passo a passo "Ligar o robô do WhatsApp"; abre pelas linhas de notificações, serviço e termo no checklist da Instalação. */
    data object RoboGuia : Destination
}

internal val LocalBottomBarBlocked = staticCompositionLocalOf<MutableState<Boolean>?> { null }

/**
 * Casca do app: barra inferior com as 4 abas (só quando o destino é uma aba) e o botão voltar do Android.
 * Cada tela de aba desenha o próprio cabeçalho.
 * Com [backBlocked] o voltar e a troca de aba são engolidos (ex.: exportando ou restaurando dados): sair no meio não ajudaria.
 * [bottomBarBlocked] (e [LocalBottomBarBlocked]) bloqueiam apenas a troca de aba pela barra inferior, sem mexer no [BackHandler].
 */
@Composable
fun AppShell(
    state: AppNavigationState,
    onStateChange: (AppNavigationState) -> Unit,
    backBlocked: Boolean = false,
    bottomBarBlocked: Boolean = backBlocked,
    /** Pedidos que ninguém aceitou nem recusou: o número fica na aba, para quem está em outra tela. */
    pedidosNovos: Int = 0,
    /** Pedidos NEW que chegaram depois da última vista de Pedidos: acendem a faixa fora da aba. */
    pedidosChegaram: Int = 0,
    content: @Composable ColumnScope.() -> Unit,
) {
    val back = state.onBack()
    BackHandler(enabled = backBlocked || back != null) { if (!backBlocked) back?.let(onStateChange) }
    val localBottomBarBlocked = remember { mutableStateOf(false) }
    val effectiveBottomBarBlocked = backBlocked || bottomBarBlocked || localBottomBarBlocked.value
    val destination = state.destination
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // Inclui o recorte da câmera sem puxar o teclado (ime), que cada tela já trata sem levantar o FAB.
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.displayCutout),
        bottomBar = {
            // Durante cópia ou restauração (backBlocked) e dentro de Pedidos a faixa nunca aparece.
            val mostrarFaixa = !effectiveBottomBarBlocked && destination != Destination.Tab(MainTab.PEDIDOS) && pedidosChegaram > 0
            val temBarra = destination is Destination.Tab
            if (mostrarFaixa || temBarra) {
                Column(Modifier.fillMaxWidth()) {
                    if (mostrarFaixa) {
                        FaixaPedidoNovo(
                            quantidade = pedidosChegaram,
                            onVer = {
                                if (!effectiveBottomBarBlocked && !localBottomBarBlocked.value) {
                                    onStateChange(state.navigate(Destination.Tab(MainTab.PEDIDOS)))
                                }
                            },
                            // Sem a barra inferior (páginas e guias), a própria faixa respeita a barra de gestos do aparelho.
                            modifier = if (temBarra) Modifier else Modifier.navigationBarsPadding(),
                        )
                    }
                    if (destination is Destination.Tab) {
                        val barWindowInsets = NavigationBarDefaults.windowInsets.union(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
                        )
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val density = LocalDensity.current
                            val layoutDirection = LocalLayoutDirection.current
                            val horizontalInsetsDp = with(density) {
                                (barWindowInsets.getLeft(density, layoutDirection) +
                                    barWindowInsets.getRight(density, layoutDirection)).toDp()
                            }
                            val usefulWidthDp = (maxWidth - horizontalInsetsDp).coerceAtLeast(0.dp)
                            // Teto pela largura útil interna (descontando recorte e barra lateral): com letra grande, "Clientes" não pode partir.
                            val tetoRotulo = (usefulWidthDp / 20f).coerceAtLeast(1.dp)
                            val tamanhoRotulo = with(density) { minOf(12.sp.toDp(), tetoRotulo).toSp() }
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                windowInsets = barWindowInsets,
                            ) {
                                MainTab.entries.forEach { tab ->
                                    val selected = destination.tab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        enabled = !effectiveBottomBarBlocked,
                                        onClick = {
                                            if (!effectiveBottomBarBlocked && !localBottomBarBlocked.value) {
                                                onStateChange(state.navigate(Destination.Tab(tab)))
                                            }
                                        },
                                        icon = {
                                            if (tab == MainTab.PEDIDOS && pedidosNovos > 0) {
                                                BadgedBox(badge = { Badge { Text(if (pedidosNovos > 99) "99+" else "$pedidosNovos") } }) {
                                                    Icon(tab.icon(), contentDescription = null)
                                                }
                                            } else {
                                                Icon(tab.icon(), contentDescription = null)
                                            }
                                        },
                                        label = {
                                            // A barra não lê o ícone em voz alta: o número vai no nome da aba.
                                            val dito = if (pedidosNovos == 1) "1 pedido novo" else "$pedidosNovos pedidos novos"
                                            val fala = if (tab == MainTab.PEDIDOS && pedidosNovos > 0) Modifier.semantics { contentDescription = "${tab.label}, $dito" } else Modifier
                                            Text(
                                                text = tab.label,
                                                modifier = fala,
                                                maxLines = 1,
                                                softWrap = false,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    letterSpacing = 0.sp,
                                                    fontSize = tamanhoRotulo,
                                                    lineHeight = tamanhoRotulo * 4 / 3,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { inner ->
        CompositionLocalProvider(LocalBottomBarBlocked provides localBottomBarBlocked) {
            Column(Modifier.padding(inner).consumeWindowInsets(inner).fillMaxSize(), content = content)
        }
    }
}

private fun MainTab.icon(): ImageVector = when (this) {
    MainTab.CLIENTES -> Icons.Outlined.Person
    MainTab.PEDIDOS -> Icons.AutoMirrored.Outlined.ReceiptLong
    MainTab.CARDAPIO -> Icons.AutoMirrored.Outlined.MenuBook
    MainTab.ADEGA -> Icons.Outlined.Settings
}
