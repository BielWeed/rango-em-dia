package com.barberflow.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.messaging.ErroNaConversa
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * O robô errou duas vezes em 24 h com a mesma pessoa: a ficha dela não promete a volta depois de 3 horas, que nesse prazo não acontece.
 * Agora são 09:10 de 20/12/2026.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1800dp-xhdpi")
class ClientesErroNaConversaTest : ClientesTelaHarness() {
    private val soVoce = "O robô parou e espera você. Só volta quando você devolver."
    private val comPrazo = "O robô parou e espera você. Volta quando você devolver, ou se o cliente escrever de novo depois de 3 horas."

    /** André espera a casa desde [desde]; a marca do segundo erro tem a hora [marcada]. */
    private fun abrirFichaDoAndre(desde: Long, marcada: Long) {
        val id = conversaAndre.conversationId
        semear(
            clientes = listOf(andre),
            conversas = listOf(conversaAndre.copy(attentionReason = "HUMAN", attentionAt = desde)),
            sessoes = listOf(ConversationSessionEntity(id, andre.id, "HANDOFF", desde, "k")),
        )
        runBlocking { db.dao().insertEvent(InboundEventEntity(ErroNaConversa.marcaDeNovo(id), marcada)) }
        abrirTela()
        clicarLinha("André Souza")
    }

    private fun clicarLinha(nome: String) {
        val linha = allNodes().firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    .any { it == nome || it.startsWith("$nome, ") }
        } ?: error("linha '$nome' não encontrada; descrições: ${descriptions()}")
        check(linha.config[SemanticsActions.OnClick].action!!.invoke()) { "linha '$nome' recusou o toque" }
        settle()
    }

    @Test
    fun `depois do segundo erro a ficha diz que so volta quando voce devolver`() {
        abrirFichaDoAndre(desde = at("09:06"), marcada = at("09:06"))
        esperar("a ficha leu a marca do erro") { soVoce in texts() }
        mostra(ClientesTextos.STATUS_PEDIU_TITULO, ClientesTextos.BOTAO_DEVOLVER)
        naoMostra(comPrazo)
    }

    @Test
    fun `completadas 24 horas a ficha volta a falar das 3 horas`() {
        abrirFichaDoAndre(desde = at("09:00", "2026-12-19"), marcada = at("09:00", "2026-12-19"))
        settle()
        mostra(comPrazo)
        naoMostra(soVoce)
    }

    @Test
    fun `marca de um erro de antes nao muda a ficha de quem depois pediu uma pessoa`() {
        abrirFichaDoAndre(desde = at("09:06"), marcada = at("08:30"))
        settle()
        mostra(comPrazo)
        naoMostra(soVoce)
    }
}
