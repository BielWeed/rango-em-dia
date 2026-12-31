package com.barberflow.app.instalacao

import com.barberflow.app.adega.ui.UNREGISTERED_STORE_WARNING
import com.barberflow.app.diagnostics.DiagnosticOutboxCounts
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.RobotAlertsState
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.StoppedWithoutWarningCounts
import com.barberflow.app.messaging.UNSUPPORTED_ANDROID_ROBOT_MESSAGE
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PRESENTATION_LOCALE: Locale = Locale.forLanguageTag("pt-BR")
private val REPLY_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", PRESENTATION_LOCALE)
private val BACKUP_DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm", PRESENTATION_LOCALE)

/** Cor semântica da bolinha de status na tela Funcionamento. */
enum class FuncionamentoStatusTone { OK, ATTENTION, ERROR, CHECKING }

/** Uma linha do cartão "Como está o robô". */
data class FuncionamentoStatusLine(
    val id: String,
    val text: String,
    val tone: FuncionamentoStatusTone,
)

/** Uma opção de horário da adega exibida como escolha de rádio. */
data class TimezoneOption(
    val id: String,
    val label: String,
)

/** Fusos do Brasil apresentados em linguagem simples para o dono. */
val BRAZIL_TIMEZONE_OPTIONS: List<TimezoneOption> = listOf(
    TimezoneOption("America/Sao_Paulo", "Horário de Brasília"),
    TimezoneOption("America/Cuiaba", "Mato Grosso e Mato Grosso do Sul"),
    TimezoneOption("America/Manaus", "Amazonas, Rondônia e Roraima"),
    TimezoneOption("America/Rio_Branco", "Acre"),
    TimezoneOption("America/Noronha", "Fernando de Noronha"),
)

/** Converte um identificador IANA (ex.: "America/Sao_Paulo") no rótulo simples para a tela. */
fun timezoneLabel(zoneId: String): String {
    val clean = zoneId.trim()
    return BRAZIL_TIMEZONE_OPTIONS.firstOrNull { it.id == clean }?.label ?: "Outro: $clean"
}

/**
 * Monta a lista de opções para o cartão "Horário da casa".
 * Se o fuso salvo não estiver entre os 5 do Brasil, inclui "Outro: {id}" ao fim.
 */
fun timezoneOptionsFor(savedZoneId: String): List<TimezoneOption> {
    val clean = savedZoneId.trim()
    if (clean.isEmpty() || BRAZIL_TIMEZONE_OPTIONS.any { it.id == clean }) {
        return BRAZIL_TIMEZONE_OPTIONS
    }
    return BRAZIL_TIMEZONE_OPTIONS + TimezoneOption(id = clean, label = "Outro: $clean")
}

/** Identificadores IANA do Brasil (canônicos e aliases legados): fora deles o fuso do celular não serve de palpite. */
private val BRAZIL_TIMEZONE_IDS: Set<String> = setOf(
    "America/Araguaina",
    "America/Bahia",
    "America/Belem",
    "America/Boa_Vista",
    "America/Campo_Grande",
    "America/Cuiaba",
    "America/Eirunepe",
    "America/Fortaleza",
    "America/Maceio",
    "America/Manaus",
    "America/Noronha",
    "America/Porto_Acre",
    "America/Porto_Velho",
    "America/Recife",
    "America/Rio_Branco",
    "America/Santarem",
    "America/Sao_Paulo",
    "Brazil/Acre",
    "Brazil/DeNoronha",
    "Brazil/East",
    "Brazil/West",
)

/**
 * Escolhe qual opção de [BRAZIL_TIMEZONE_OPTIONS] corresponde a [deviceZone] em [now]:
 * primeiro pelo identificador exato (mantém Manaus distinto de Cuiabá), depois pela primeira
 * opção com a mesma diferença de UTC agora. Fuso de fora do Brasil devolve `null`: Nova York viraria "Acre".
 */
internal fun resolveBrazilTimezoneOptionId(
    deviceZone: ZoneId,
    now: Instant = Instant.now(),
): String? {
    val cleanId = deviceZone.id.trim()
    BRAZIL_TIMEZONE_OPTIONS.firstOrNull { it.id == cleanId }?.let { return it.id }
    if (!isBrazilTimezone(deviceZone)) return null
    // A tela chama America/Manaus de "Amazonas, Rondônia e Roraima": quem é de lá não pode ver "Mato Grosso".
    if (cleanId in setOf("America/Porto_Velho", "America/Boa_Vista", "Brazil/West")) return "America/Manaus"
    val deviceOffset = deviceZone.rules.getOffset(now)
    return BRAZIL_TIMEZONE_OPTIONS.firstOrNull { option ->
        ZoneId.of(option.id).rules.getOffset(now) == deviceOffset
    }?.id
}

internal fun isBrazilTimezone(zone: ZoneId): Boolean = zone.id.trim() in BRAZIL_TIMEZONE_IDS

/**
 * Monta as linhas do cartão "Como está o robô" usando apenas dados reais vindos do
 * [RobotStatus] e do diagnóstico local ([DiagnosticOutboxCounts] + restrição de bateria).
 *
 * `lastReplySentAtEpochMs` só entra quando a fonte trouxer um instante real (> 0); nunca inventa horário.
 */
fun buildFuncionamentoStatusLines(
    robot: RobotStatus?,
    outbox: DiagnosticOutboxCounts?,
    batteryRestricted: Boolean?,
    diagnosticFailed: Boolean = false,
    lastReplySentAtEpochMs: Long? = null,
    zone: ZoneId = ZoneId.of("America/Sao_Paulo"),
    dismissedConfirmations: Int = 0,
): List<FuncionamentoStatusLine> {
    val lines = ArrayList<FuncionamentoStatusLine>(6)

    val whatsappReady = robot != null &&
        robot.operationalConsent &&
        robot.notificationPermission &&
        robot.listenerConnected

    lines += when {
        robot == null -> FuncionamentoStatusLine(
            id = "robot",
            text = "Conferindo se o robô está ligado…",
            tone = FuncionamentoStatusTone.CHECKING,
        )
        !robot.androidSupported -> FuncionamentoStatusLine(
            id = "robot",
            text = UNSUPPORTED_ANDROID_ROBOT_MESSAGE,
            tone = FuncionamentoStatusTone.ERROR,
        )
        robot.isActive -> FuncionamentoStatusLine(
            id = "robot",
            text = "Robô ligado",
            tone = FuncionamentoStatusTone.OK,
        )
        !robot.licensed -> FuncionamentoStatusLine(
            id = "robot",
            text = robot.licenseEnded?.status ?: "Aparelho não ativado",
            tone = FuncionamentoStatusTone.ERROR,
        )
        !whatsappReady -> FuncionamentoStatusLine(
            id = "robot",
            text = "Robô desligado — falta configurar o WhatsApp",
            tone = FuncionamentoStatusTone.ERROR,
        )
        !robot.whatsappBusinessInstalled -> FuncionamentoStatusLine(
            id = "robot",
            text = "Robô desligado — falta o WhatsApp Business",
            tone = FuncionamentoStatusTone.ERROR,
        )
        !robot.storeRegistered -> FuncionamentoStatusLine(
            id = "robot",
            text = UNREGISTERED_STORE_WARNING,
            tone = FuncionamentoStatusTone.ERROR,
        )
        else -> FuncionamentoStatusLine(
            id = "robot",
            text = "Robô pausado",
            tone = FuncionamentoStatusTone.ATTENTION,
        )
    }

    lines += when {
        robot == null -> FuncionamentoStatusLine(
            id = "whatsapp",
            text = "Conferindo mensagens do WhatsApp…",
            tone = FuncionamentoStatusTone.CHECKING,
        )
        !robot.androidSupported -> FuncionamentoStatusLine(
            id = "whatsapp",
            text = "Android 8 não permite resposta automática do robô",
            tone = FuncionamentoStatusTone.ERROR,
        )
        !whatsappReady -> FuncionamentoStatusLine(
            id = "whatsapp",
            text = "Não está recebendo — abra Ligar o robô",
            tone = FuncionamentoStatusTone.ERROR,
        )
        !robot.whatsappBusinessInstalled -> FuncionamentoStatusLine(
            id = "whatsapp",
            text = "Instale o WhatsApp Business para o robô responder",
            tone = FuncionamentoStatusTone.ERROR,
        )
        !robot.licensed -> FuncionamentoStatusLine(
            id = "whatsapp",
            text = robot.licenseEnded?.let { "Não está respondendo. ${it.hint}" } ?: "Não está respondendo — ative o aparelho",
            tone = FuncionamentoStatusTone.ERROR,
        )
        !robot.storeRegistered -> FuncionamentoStatusLine(
            id = "whatsapp",
            text = "Não está respondendo — coloque o nome do restaurante em Ajustes",
            tone = FuncionamentoStatusTone.ERROR,
        )
        else -> FuncionamentoStatusLine(
            id = "whatsapp",
            text = "Recebendo mensagens do WhatsApp",
            tone = FuncionamentoStatusTone.OK,
        )
    }

    lines += when {
        batteryRestricted == false -> FuncionamentoStatusLine(
            id = "battery",
            text = "Bateria liberada",
            tone = FuncionamentoStatusTone.OK,
        )
        batteryRestricted == true -> FuncionamentoStatusLine(
            id = "battery",
            text = "Bateria pode pausar o robô",
            tone = FuncionamentoStatusTone.ATTENTION,
        )
        diagnosticFailed || outbox != null -> FuncionamentoStatusLine(
            id = "battery",
            text = "Não foi possível conferir a bateria",
            tone = FuncionamentoStatusTone.ATTENTION,
        )
        else -> FuncionamentoStatusLine(
            id = "battery",
            text = "Conferindo a bateria…",
            tone = FuncionamentoStatusTone.CHECKING,
        )
    }

    lines += when {
        diagnosticFailed -> FuncionamentoStatusLine(
            id = "pending_replies",
            text = "Não foi possível conferir as respostas",
            tone = FuncionamentoStatusTone.ERROR,
        )
        outbox == null -> FuncionamentoStatusLine(
            id = "pending_replies",
            text = "Conferindo respostas…",
            tone = FuncionamentoStatusTone.CHECKING,
        )
        outbox.pending <= 0L -> FuncionamentoStatusLine(
            id = "pending_replies",
            text = "Nenhuma resposta esperando para sair",
            tone = FuncionamentoStatusTone.OK,
        )
        outbox.pending == 1L -> FuncionamentoStatusLine(
            id = "pending_replies",
            text = "1 resposta esperando para sair",
            tone = FuncionamentoStatusTone.ATTENTION,
        )
        else -> FuncionamentoStatusLine(
            id = "pending_replies",
            text = "${outbox.pending} respostas esperando para sair",
            tone = FuncionamentoStatusTone.ATTENTION,
        )
    }

    if (!diagnosticFailed && outbox != null) {
        if (outbox.uncertain > 0L) {
            lines += FuncionamentoStatusLine(
                id = "uncertain_replies",
                text = if (outbox.uncertain == 1L) {
                    "1 resposta precisa de conferência em Clientes"
                } else {
                    "${outbox.uncertain} respostas precisam de conferência em Clientes"
                },
                tone = FuncionamentoStatusTone.ERROR,
            )
        }
        if (outbox.unknown > 0L) {
            lines += FuncionamentoStatusLine(
                id = "unknown_replies",
                text = if (outbox.unknown == 1L) {
                    "1 registro de resposta não reconhecido — confira em Ferramentas de suporte"
                } else {
                    "${outbox.unknown} registros de resposta não reconhecidos — confira em Ferramentas de suporte"
                },
                tone = FuncionamentoStatusTone.ATTENTION,
            )
        }
        if (outbox.uncertain < 0L || outbox.unknown < 0L) {
            lines += FuncionamentoStatusLine(
                id = "inconsistent_diagnostic",
                text = "Diagnóstico inconsistente — atualize em Ferramentas de suporte",
                tone = FuncionamentoStatusTone.ATTENTION,
            )
        }
    }

    if (dismissedConfirmations > 0) {
        lines += FuncionamentoStatusLine(
            id = "dismissed_confirmations",
            text = if (dismissedConfirmations == 1) {
                "1 confirmação de pedido não foi enviada — confira no WhatsApp"
            } else {
                "$dismissedConfirmations confirmações de pedido não foram enviadas — confira no WhatsApp"
            },
            tone = FuncionamentoStatusTone.ERROR,
        )
    }

    if (lastReplySentAtEpochMs != null && lastReplySentAtEpochMs > 0L) {
        val formattedTime = Instant.ofEpochMilli(lastReplySentAtEpochMs)
            .atZone(zone)
            .format(REPLY_TIME_FORMATTER)
        lines += FuncionamentoStatusLine(
            id = "last_reply",
            text = "Última resposta enviada às $formattedTime",
            tone = FuncionamentoStatusTone.OK,
        )
    }

    return lines
}

/** Formata a data/hora da última cópia ("Última cópia: 16/12 às 14:32") quando houver instante válido. */
fun formatLastBackupLabel(epochMs: Long?, zone: ZoneId = ZoneId.of("America/Sao_Paulo")): String? {
    if (epochMs == null || epochMs <= 0L) return null
    val formatted = Instant.ofEpochMilli(epochMs).atZone(zone).format(BACKUP_DATE_TIME_FORMATTER)
    return "Última cópia: $formatted"
}

/**
 * Linhas novas do cartão "Como está o robô" (spec A e D): os avisos no celular estão ligados? e quantas vezes o
 * celular parou o robô sem avisar (esta, por decisão da dona em 17/12, fica escondida nas Ferramentas de suporte). Ficam numa função à parte para [buildFuncionamentoStatusLines] seguir igual.
 *
 * `robot == null` (ainda lendo) não mostra a linha de avisos: nada de inventar estado. Sem contagem lida, nada de número.
 * O texto do contador é nosso (a spec só pede que apareça): troque aqui se a dona preferir outra frase.
 */
internal fun buildFuncionamentoAvisosLines(
    robot: RobotStatus?,
    stopped: StoppedWithoutWarningCounts?,
    zone: ZoneId = ZoneId.of("America/Sao_Paulo"),
): List<FuncionamentoStatusLine> {
    val lines = ArrayList<FuncionamentoStatusLine>(2)
    if (robot != null) {
        lines += when (val alerts = robot.effectiveAlertsState) {
            RobotAlertsState.Enabled -> FuncionamentoStatusLine(
                id = ALERTS_LINE_ID,
                text = "Avisos ligados: o celular toca no pedido novo e avisa se o robô parar. Precisa estar com som e fora do Não perturbe.",
                tone = FuncionamentoStatusTone.OK,
            )
            RobotAlertsState.StopAlertsOff -> FuncionamentoStatusLine(
                id = ALERTS_LINE_ID,
                text = ALERTS_OFF_TEXT,
                tone = FuncionamentoStatusTone.ATTENTION,
            )
            is RobotAlertsState.ChannelsOff -> FuncionamentoStatusLine(
                id = ALERTS_LINE_ID,
                text = blockedAlertsText(alerts.channelNames),
                tone = FuncionamentoStatusTone.ATTENTION,
            )
        }
    }
    if (stopped != null) {
        lines += if (stopped.total <= 0) {
            FuncionamentoStatusLine(
                id = STOPPED_WITHOUT_WARNING_LINE_ID,
                text = "O celular ainda não parou o robô sem avisar",
                tone = FuncionamentoStatusTone.OK,
            )
        } else {
            val times = if (stopped.total == 1) "1 vez" else "${stopped.total} vezes"
            val last = if (stopped.lastAt > 0L) {
                " (última em " + Instant.ofEpochMilli(stopped.lastAt).atZone(zone).format(BACKUP_DATE_TIME_FORMATTER) + ")"
            } else {
                ""
            }
            FuncionamentoStatusLine(
                id = STOPPED_WITHOUT_WARNING_LINE_ID,
                text = "O celular parou o robô sem avisar $times$last",
                tone = FuncionamentoStatusTone.ATTENTION,
            )
        }
    }
    return lines
}

/** Id da linha do contador "parou sem avisar": a tela a mostra dentro das Ferramentas de suporte, não no cartão principal. */
internal const val STOPPED_WITHOUT_WARNING_LINE_ID = "stopped_without_warning"

/** Id da linha dos avisos: em atenção, a tela põe o botão "Ligar avisos" embaixo dela. */
internal const val ALERTS_LINE_ID = "alerts"

/** A frase aprovada para "os avisos estão desligados": a mesma na tela de Pedidos e aqui. */
internal const val ALERTS_OFF_TEXT = "Avisos desligados: pedido novo não toca, e você não fica sabendo se o robô parar."

/** A frase aprovada para só o canal dos pedidos desligado ou sem som. */
internal const val ORDER_ALERTS_OFF_TEXT =
    "Pedido novo não toca: o aviso \"${OrderAlerts.CHANNEL_NAME}\" está desligado ou sem som."

/**
 * Frase para quando o app pode avisar, mas canais específicos foram desligados no celular. O dos pedidos vem primeiro e
 * diz o que se perde; os outros não calam o pedido, então só são citados pelo nome.
 */
internal fun blockedAlertsText(channelNames: List<String>): String {
    if (OrderAlerts.CHANNEL_NAME !in channelNames) return blockedChannelsText(channelNames)
    val others = channelNames - OrderAlerts.CHANNEL_NAME
    return if (others.isEmpty()) ORDER_ALERTS_OFF_TEXT else "$ORDER_ALERTS_OFF_TEXT ${blockedChannelsText(others)}"
}

/** Só os nomes dos canais desligados, sem dizer o que cada um deixa de avisar. */
internal fun blockedChannelsText(channelNames: List<String>): String = when (channelNames.size) {
    0 -> "Há avisos desligados no celular"
    1 -> "Aviso desligado ou sem som no celular: ${channelNames[0]}"
    else -> "Avisos desligados ou sem som no celular: ${channelNames.dropLast(1).joinToString(", ")} e ${channelNames.last()}"
}
