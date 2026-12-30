package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.data.isStoreRegistered
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.cardapio.oQueFaltaNoCardapio
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.GuiaAllDoneBannerBackground
import com.barberflow.app.instalacao.GuiaAllDoneBannerBody
import com.barberflow.app.instalacao.GuiaAllDoneBannerBorder
import com.barberflow.app.instalacao.InstalacaoCard
import com.barberflow.app.instalacao.InstalacaoDivider
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.rememberRobotStatus
import com.barberflow.app.safeDatabaseFlow
import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.ui.theme.BarberColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate

internal enum class AdegaOnboardingStepId {
    ACTIVATE_DEVICE,
    ENABLE_ROBOT,
    REGISTER_CATALOG,
    NEIGHBORHOODS,
    STORE_AND_PAYMENT,
}

internal data class AdegaOnboardingStep(
    val id: AdegaOnboardingStepId,
    val number: Int,
    val title: String,
    val subtitle: String,
    val done: Boolean,
    val target: Destination,
)

internal data class AdegaOnboardingState(
    val steps: List<AdegaOnboardingStep>,
) {
    val completedCount: Int get() = steps.count { it.done }
    val totalCount: Int get() = steps.size
    val allDone: Boolean get() = steps.isNotEmpty() && completedCount == totalCount
}

/**
 * Passo "Pagamento e Pix": exige loja cadastrada (`isStoreRegistered`) e ao menos uma forma de
 * pagamento aceita (`StoreSettings.accepts`, onde Pix só vale com chave cadastrada).
 */
internal fun isPaymentStepDone(settingsEntity: StoreSettingsEntity?): Boolean {
    if (!isStoreRegistered(settingsEntity) || settingsEntity == null) return false
    val settings = settingsEntity.toDomain()
    return PaymentMethod.entries.any { settings.accepts(it) }
}

/**
 * Calcula o checklist de 5 passos da orientação inicial a partir do estado real do aparelho e do banco:
 * 1. Ativar o aparelho (`robot?.licensed == true`, mesmo critério da Instalação);
 * 2. Cadastrar o cardápio (o robô já tem o que vender: produto com preço e horário);
 * 3. Bairros e taxas (entrega ligada com bairro ou taxa da cidade; ou retirada ligada, com o endereço da casa);
 * 4. Pagamento e Pix (loja cadastrada + ao menos uma forma aceita; Pix só conta com chave);
 * 5. Ligar o robô, por último: antes disso ele não teria o que responder.
 */
internal fun evaluateAdegaOnboarding(
    robot: RobotStatus?,
    cardapio: Guardado,
    neighborhoods: List<NeighborhoodEntity>,
    storeSettings: StoreSettingsEntity?,
    casa: RestauranteEntity = RestauranteEntity(),
    hoje: LocalDate = LocalDate.now(),
): AdegaOnboardingState {
    val activated = robot?.licensed == true
    val robotOn = robot?.isActive == true
    val faltaNoCardapio = when (cardapio) {
        is Guardado.Pronto -> oQueFaltaNoCardapio(cardapio.cardapio, cardapio.turnos, hoje)
        Guardado.Nenhum -> "Escolha o que a casa vende"
        Guardado.Estragado -> "O cardápio não abriu. Toque para ver o que fazer"
    }
    // Tudo do aparelho pronto e só o nome da casa em branco: o passo de ligar diz isso e leva aonde se escreve o nome.
    val faltaSoALoja = robot != null && !robot.storeRegistered && robot.copy(storeRegistered = true, paused = false).isActive
    val hasActiveNeighborhood = neighborhoods.any { it.active }
    // Loja que só atende "o resto da cidade" (taxa preenchida, 0 = grátis) também está pronta para entregar.
    val cityFeeSet = storeSettings?.cityDeliveryFeeCents != null
    val canDeliver = casa.entregaAtiva && (hasActiveNeighborhood || cityFeeSet)
    val canPickUp = casa.retiradaAtiva && casa.enderecoDaCasa.isNotBlank()
    val paymentReady = isPaymentStepDone(storeSettings)

    val steps = listOf(
        AdegaOnboardingStep(
            id = AdegaOnboardingStepId.ACTIVATE_DEVICE,
            number = 1,
            title = "Ativar o aparelho",
            subtitle = if (activated) {
                "Aparelho ativado"
            } else {
                "Coloque o código de ativação deste celular"
            },
            done = activated,
            target = Destination.InstalacaoItem(InstallItem.ATIVACAO),
        ),
        AdegaOnboardingStep(
            id = AdegaOnboardingStepId.REGISTER_CATALOG,
            number = 2,
            title = "Cadastrar o cardápio",
            subtitle = faltaNoCardapio ?: "Cardápio pronto para vender",
            done = faltaNoCardapio == null,
            target = Destination.Tab(MainTab.CARDAPIO),
        ),
        AdegaOnboardingStep(
            id = AdegaOnboardingStepId.NEIGHBORHOODS,
            number = 3,
            title = "Entrega e taxas",
            subtitle = when {
                canDeliver && hasActiveNeighborhood -> "Bairros de entrega cadastrados"
                canDeliver -> "Taxa dos outros bairros definida"
                canPickUp -> "Retirada na casa configurada"
                !casa.entregaAtiva && !casa.retiradaAtiva -> "Ligue a entrega ou a retirada"
                casa.retiradaAtiva -> "Coloque o endereço da casa para quem vai retirar"
                else -> "Cadastre pelo menos um bairro e a taxa de entrega"
            },
            done = canDeliver || canPickUp,
            target = Destination.Ajuste(if (casa.retiradaAtiva && !canDeliver) AjusteItem.RETIRADA else AjusteItem.ENTREGA),
        ),
        AdegaOnboardingStep(
            id = AdegaOnboardingStepId.STORE_AND_PAYMENT,
            number = 4,
            title = "Formas de pagamento",
            subtitle = when {
                paymentReady -> "Casa e pagamento configurados"
                !isStoreRegistered(storeSettings) -> "Coloque o nome da casa. Sem ele o robô não responde"
                else -> "Ligue uma forma de pagamento (Pix pede chave)"
            },
            done = paymentReady,
            target = Destination.Ajuste(if (isStoreRegistered(storeSettings)) AjusteItem.PAGAMENTO else AjusteItem.NOME),
        ),
        AdegaOnboardingStep(
            id = AdegaOnboardingStepId.ENABLE_ROBOT,
            number = 5,
            title = "Ligar o robô",
            subtitle = when {
                robotOn -> "Robô atendendo no WhatsApp"
                faltaSoALoja -> UNREGISTERED_STORE_WARNING
                else -> "Libere o acesso e ligue o robô do WhatsApp"
            },
            done = robotOn,
            target = if (faltaSoALoja) Destination.Ajuste(AjusteItem.NOME) else Destination.RoboGuia,
        ),
    )
    return AdegaOnboardingState(steps = steps)
}

/** O que falta na casa, e onde se resolve. [vende]: o robô já fecha pedido assim mesmo (retirada sem o endereço da casa). */
data class FaltaNaCasa(val oQue: String, val onde: Destination, val vende: Boolean = false) {
    val aviso: String get() = if (vende) "O robô já vende, mas falta uma coisa. $oQue." else "O robô está ligado, mas ainda não consegue vender. $oQue."
}

internal fun oQueFaltaNaCasa(
    cardapio: Guardado,
    casa: RestauranteEntity,
    neighborhoods: List<NeighborhoodEntity>,
    storeSettings: StoreSettingsEntity?,
    hoje: LocalDate = LocalDate.now(),
): FaltaNaCasa? {
    val passos = evaluateAdegaOnboarding(null, cardapio, neighborhoods, storeSettings, casa, hoje).steps
        .filter { !it.done && it.id != AdegaOnboardingStepId.ACTIVATE_DEVICE && it.id != AdegaOnboardingStepId.ENABLE_ROBOT }
        .map { FaltaNaCasa(it.subtitle, it.target, vende = it.id == AdegaOnboardingStepId.NEIGHBORHOODS && casa.retiradaAtiva) }
    // Mesmo entregando, retirada ligada sem endereço da casa precisa avisar; a casa continua vendendo e o passo a passo não reabre.
    val faltaRetirada = if (casa.retiradaAtiva && casa.enderecoDaCasa.isBlank()) {
        FaltaNaCasa("Coloque o endereço da casa para quem vai retirar", Destination.Ajuste(AjusteItem.RETIRADA), vende = true)
    } else {
        null
    }
    return (passos + listOfNotNull(faltaRetirada)).minByOrNull { it.vende } // primeiro o que impede de vender
}

internal fun observarOQueFaltaNaCasa(db: AppDatabase): Flow<FaltaNaCasa?> {
    val repo = RoomCasaRepository(db)
    return combine(repo.observarCardapio(), repo.observarCasa(), db.store().neighborhoodsFlow(), db.store().settingsFlow()) { cardapio, casa, bairros, ajustes ->
        oQueFaltaNaCasa(cardapio, casa, bairros, ajustes)
    }
}

/** Enquanto lê, ou se a leitura falhar, não acusa nada: cada tela já tem o próprio aviso de falha. */
@Composable
internal fun lembrarOQueFaltaNaCasa(db: AppDatabase): FaltaNaCasa? =
    remember(db) { safeDatabaseFlow({ observarOQueFaltaNaCasa(db) }, {}) }.collectAsState(initial = null).value

/**
 * Orientação inicial da adega (item "Ajuda" da Instalação): checklist de 5 passos marcados pelo
 * estado real, cada um com atalho para a tela onde se faz.
 */
@Composable
internal fun AdegaOnboarding(
    db: AppDatabase,
    onNavigate: (Destination) -> Unit,
) {
    var readRetry by remember(db) { mutableIntStateOf(0) }
    var readFailed by remember(db, readRetry) { mutableStateOf(false) }
    val onReadFailure: () -> Unit = { readFailed = true }

    val cardapio by remember(db, readRetry) {
        safeDatabaseFlow({ RoomCasaRepository(db).observarCardapio() }, onReadFailure)
    }.collectAsState(initial = Guardado.Nenhum)
    val neighborhoods by remember(db, readRetry) {
        safeDatabaseFlow({ db.store().neighborhoodsFlow() }, onReadFailure)
    }.collectAsState(initial = emptyList())
    val storeSettings by remember(db, readRetry) {
        safeDatabaseFlow({ db.store().settingsFlow() }, onReadFailure)
    }.collectAsState(initial = null)
    val casa by remember(db, readRetry) {
        safeDatabaseFlow({ RoomCasaRepository(db).observarCasa() }, onReadFailure)
    }.collectAsState(initial = RestauranteEntity())
    val robot by rememberRobotStatus(db)

    val state = remember(robot, cardapio, neighborhoods, storeSettings, casa) {
        evaluateAdegaOnboarding(
            robot = robot,
            cardapio = cardapio,
            neighborhoods = neighborhoods,
            storeSettings = storeSettings,
            casa = casa,
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Primeiros passos da casa",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )

        if (readFailed) {
            InstalacaoCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Não foi possível conferir os dados da casa.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedButton(
                        onClick = {
                            readFailed = false
                            readRetry += 1
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Tentar novamente")
                    }
                }
            }
        } else {
            if (state.allDone) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = GuiaAllDoneBannerBackground,
                    border = BorderStroke(1.dp, GuiaAllDoneBannerBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Tudo pronto para atender",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = BarberColors.OkText,
                        )
                        Text(
                            text = "${state.completedCount} de ${state.totalCount} passos concluídos. Sua casa já pode receber pedidos no WhatsApp.",
                            style = MaterialTheme.typography.bodySmall,
                            color = GuiaAllDoneBannerBody,
                        )
                    }
                }
            } else {
                Text(
                    text = "${state.completedCount} de ${state.totalCount} passos concluídos. Toque em um passo para abrir a tela.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            InstalacaoCard {
                state.steps.forEachIndexed { index, step ->
                    if (index > 0) InstalacaoDivider()
                    OnboardingStepRow(
                        step = step,
                        onClick = { onNavigate(step.target) },
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun OnboardingStepRow(
    step: AdegaOnboardingStep,
    onClick: () -> Unit,
) {
    val stateLabel = if (step.done) "Concluído" else "Pendente"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = stateLabel }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 28.dp, minHeight = 28.dp)
                .clip(CircleShape)
                .let { base ->
                    if (step.done) {
                        base.background(BarberColors.Ok)
                    } else {
                        base
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    }
                }
                .padding(horizontal = 4.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (step.done) "✓" else step.number.toString(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (step.done) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = step.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = if (step.done) FontWeight.Medium else FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = step.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (step.done) BarberColors.OkText else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
