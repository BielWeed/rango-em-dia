package com.barberflow.app.ui

import android.os.Looper
import androidx.activity.ComponentDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.OperationalExecutionState
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.ui.AdegaNeighborhoodsSheet
import com.barberflow.app.adega.ui.AdegaStoreHoursSheet
import com.barberflow.app.adega.ui.AdegaStoreNameSheet
import com.barberflow.app.adega.ui.OrderDetailSheet
import com.barberflow.app.clientesconversas.ClienteDetalheSheet
import com.barberflow.app.clientesconversas.ClienteEditarSheet
import com.barberflow.app.clientesconversas.PodeRemover
import com.barberflow.app.clientesconversas.candidatosDeCliente
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/**
 * O voltar do celular nas folhas que gravam. A folha escondida continua na árvore de telas, então "o texto existe" não prova nada:
 * cada teste mede a POSIÇÃO de um texto da folha na janela dela, que muda quando a folha desliza para fora.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class FolhasDaAdegaVoltarTest : ClientesSheetHarness() {
    override val desabilitarAnimacoes: Boolean = false
    private var fechadas = 0

    private companion object {
        const val ERRO_DO_BANCO = "Não foi possível salvar. Seus dados anteriores foram preservados."
    }

    private fun assentar() = repeat(6) { settle() }

    private fun temTexto(texto: String) =
        roots().last().walk().any { no -> no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto } }

    private fun topoDe(texto: String): Float = roots().last().walk()
        .first { no -> no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto } }
        .positionInWindow.y

    private fun voltar() =
        (ShadowDialog.getShownDialogs().last { it.isShowing } as ComponentDialog).onBackPressedDispatcher.onBackPressed()

    private fun gravando(valor: Boolean) {
        ocupado = valor
        Snapshot.sendApplyNotifications()
    }

    private fun esperarTexto(texto: String) {
        var tentativas = 0
        while (!temTexto(texto) && tentativas++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertTrue("esperava '$texto' na folha; tem: ${texts()}", temTexto(texto))
    }

    private fun confereNoLugar(ancora: String, antes: Float, quando: String) {
        assertEquals("a folha saiu do lugar: $quando", antes, topoDe(ancora), 1f)
        assertEquals("a folha não pode fechar: $quando", 0, fechadas)
    }

    /** O roteiro de toda folha que grava. [ancora] é um texto do topo dela. */
    private fun confereVoltarDaFolha(ancora: String) {
        esperarTexto(ancora)
        assentar()
        val antes = topoDe(ancora)

        gravando(true)
        assentar()
        voltar()
        assentar()
        confereNoLugar(ancora, antes, "voltar enquanto grava")
        roots().last().walk()
            .filter { it.config.contains(SemanticsActions.Dismiss) }
            .forEach { it.config[SemanticsActions.Dismiss].action?.invoke() }
        assentar()
        confereNoLugar(ancora, antes, "arrastar ou tocar fora enquanto grava")

        // A gravação falhou (a folha ficou). Agora salvar e voltar quase juntos: a gravação começa com a folha já deslizando.
        gravando(false)
        assentar()
        voltar()
        gravando(true)
        assentar()
        assentar()
        confereNoLugar(ancora, antes, "voltar junto com o salvar")

        // Ninguém fica preso: sem gravação o voltar fecha.
        gravando(false)
        assentar()
        voltar()
        var tentativas = 0
        while (fechadas == 0 && tentativas++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertEquals("sem gravação o voltar fecha a folha", 1, fechadas)
    }

    /** Dentro de uma etapa: o voltar anda um passo (e é engolido enquanto grava); só o seguinte fecha a folha. */
    private fun confereUmPasso(abrirEtapa: String, dentroDaEtapa: String, antesDaEtapa: String) {
        esperarTexto(antesDaEtapa)
        clicar(abrirEtapa)
        esperarTexto(dentroDaEtapa)
        assentar()

        gravando(true)
        assentar()
        val antes = topoDe(dentroDaEtapa)
        voltar()
        assentar()
        confereNoLugar(dentroDaEtapa, antes, "voltar na etapa enquanto grava")
        gravando(false)
        assentar()

        voltar()
        assentar()
        assertEquals("voltar da etapa não fecha a folha", 0, fechadas)
        assertTrue("voltar tem de retornar à lista; tem: ${texts()}", temTexto(antesDaEtapa) && !temTexto(dentroDaEtapa))

        voltar()
        var tentativas = 0
        while (fechadas == 0 && tentativas++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertEquals("da lista, o voltar fecha", 1, fechadas)
    }

    private fun abrirBairros() {
        mostrar {
            AdegaNeighborhoodsSheet(
                neighborhoods = emptyList(),
                busy = ocupado,
                onSaveNeighborhood = { _, _, _ -> },
                settings = StoreSettings(storeName = "Casa Teste"),
                onSaveSettings = { _, _, _, _ -> },
                onDismiss = { fechadas++ },
            )
        }
    }

    private fun abrirHorarios() {
        mostrar {
            AdegaStoreHoursSheet(
                settings = StoreSettings(storeName = "Casa Teste"),
                hours = emptyList(),
                busy = ocupado,
                onToggleUseSchedule = { _, _, _ -> },
                onSaveShift = { _, _, _ -> },
                onDeleteShift = { _, _ -> },
                onDismiss = { fechadas++ },
            )
        }
    }

    @Test
    fun `store settings sheet stays put on back while saving`() {
        mostrar {
            AdegaStoreNameSheet(
                settings = StoreSettings(storeName = "Casa Teste"),
                busy = ocupado,
                onSaveSettings = { _, _, _, _ -> },
                onDismiss = { fechadas++ },
            )
        }
        confereVoltarDaFolha("Nome da casa")
    }

    @Test
    fun `back in the neighborhood form returns to the list before closing the sheet`() {
        abrirBairros()
        confereUmPasso(abrirEtapa = "+ Bairro", dentroDaEtapa = "Novo bairro", antesDaEtapa = "Bairros e taxas")
    }

    @Test
    fun `back in the shift form returns to the hours before closing the sheet`() {
        abrirHorarios()
        confereUmPasso(abrirEtapa = "+ Turno", dentroDaEtapa = "Novo turno", antesDaEtapa = "Horário de funcionamento")
    }

    @Test
    fun `order sheet stays put on back while saving`() {
        runBlocking {
            db.orders().insertOrder(testOrderEntity(id = "p1").copy(customerNameSnapshot = "Carlos Mendes"))
        }
        mostrar {
            OrderDetailSheet(
                db = db,
                host = hostAgora(),
                orderId = "p1",
                liveOrder = null,
                nowEpochMs = agora,
                zone = zone,
                mandarAoAceitar = false,
                onDismiss = { fechadas++ },
            )
        }
        confereVoltarDaFolha("Carlos Mendes")
    }

    @Test
    fun `client detail sheet stays put on back while saving`() {
        val bruno = cliente("Bruno Lima", "(34) 99702-3344")
        semear(listOf(bruno))
        abrirDetalhe("Bruno Lima")
        confereVoltarDaFolha("Bruno Lima")
    }

    @Test
    fun `client detail back goes one step at a time and only closes the sheet from the detail`() {
        val diego = cliente("Diego Costa", "(34) 99633-1290")
        val carlos = cliente("Carlos Mendes", "(34) 99811-2020")
        semear(listOf(diego, carlos), listOf(conversa("m1", "Diego", diego, paused = true), conversa("m2", "Diego Costa", diego, paused = true)))
        abrirDetalhe("Diego Costa")
        clicar("Corrigir")
        clicar("É outro cliente")
        mostra("Carlos Mendes", "Confirmar")

        voltar()
        assentar()
        assertEquals("do seletor não fecha", 0, fechadas)
        mostra("Corrigir conversa")
        naoMostra("Confirmar")

        voltar()
        assentar()
        assertEquals("de Corrigir não fecha", 0, fechadas)
        mostra("NO WHATSAPP")
        naoMostra("Corrigir conversa")

        voltar()
        var tentativas = 0
        while (fechadas == 0 && tentativas++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertEquals("da ficha, fecha", 1, fechadas)
    }

    @Test
    fun `client edit sheet stays put on back while saving`() {
        val bruno = cliente("Bruno Lima", "(34) 99702-3344")
        semear(listOf(bruno))
        mostrar {
            ClienteEditarSheet(
                cliente = bruno,
                clientes = listOf(bruno),
                nomeNoWhatsApp = null, conversasDoCliente = emptyList(),
                remocao = PodeRemover.Pode,
                zone = zone,
                nomesDosBairros = emptyMap(),
                db = db,
                acoes = acoes,
                host = hostAgora(),
                onFechar = { fechadas++ },
                onUsarCliente = {},
            )
        }
        confereVoltarDaFolha("Editar cliente")
    }

    // ---- Gravação que começa com a folha descendo e falha antes de a descida acabar ---------------------------------

    private val soltaGravacao = CompletableDeferred<Unit>()

    /** O `execute` de verdade do app, com a gravação segurada em [soltaGravacao] para o teste decidir quando ela termina. */
    @Composable
    private fun hostComGravacaoSegurada(): ScreenHost {
        val escopo = rememberCoroutineScope()
        val executar = remember(escopo) {
            operationalExecute(scope = escopo, onBusyChange = { gravando(it) }, onFeedback = { _, _ -> })
        }
        return ScreenHost(
            busy = ocupado,
            execute = { bloco ->
                executar {
                    soltaGravacao.await()
                    bloco()
                }
            },
            navigate = {},
        )
    }

    /** O banco recusa a escrita: é o jeito de a gravação de verdade falhar dentro da folha. */
    private fun recusar(tabela: String, vararg operacoes: String) = operacoes.forEach { operacao ->
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER recusa_${tabela}_$operacao BEFORE $operacao ON $tabela BEGIN SELECT RAISE(ABORT, 'recusado'); END",
        )
    }

    private fun avancar(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        flushPendingLayout()
    }

    private fun tocarFora() {
        val fundo = roots().last().walk().first { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.config.getOrNull(SemanticsProperties.Text).isNullOrEmpty() &&
                !no.config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty()
        }
        assertTrue("o toque fora foi recusado", fundo.config[SemanticsActions.OnClick].action!!.invoke())
    }

    /**
     * Fecha a folha ([fechar]) e, com ela descendo, toca em [salvar]; a gravação termina em erro ([falhar]) antes de a descida acabar.
     * A folha tem de voltar, mostrando [erro].
     */
    private fun confereErroNaDescida(
        ancora: String,
        salvar: String,
        erro: String = ERRO_DO_BANCO,
        falhar: () -> Unit = { soltaGravacao.complete(Unit) },
        fechar: () -> Unit,
    ) {
        esperarTexto(ancora)
        assentar()
        val antes = topoDe(ancora)
        // Sem isto o Robolectric roda a descida inteira num idle só, e não existe "enquanto a folha desce".
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))

        fechar()
        repeat(4) { avancar(20) }
        assertTrue("esperava a folha já descendo", topoDe(ancora) > antes)
        val botao = clickableWithText(salvar)
        assertTrue("'$salvar' recusou o toque", botao.config[SemanticsActions.OnClick].action!!.invoke())
        avancar(20)
        assertTrue("salvar tem de marcar a gravação", ocupado)

        falhar()
        var tentativas = 0
        while (ocupado && tentativas++ < 80) {
            Thread.sleep(25)
            shadowOf(Looper.getMainLooper()).idle()
            flushPendingLayout()
        }
        assertFalse("a gravação tem de ter falhado antes de a descida acabar", ocupado)
        avancar(20)

        repeat(4) { assentar() }
        assertEquals("a folha não pode fechar com a gravação que falhou", 0, fechadas)
        // O aviso de erro pode deixar a folha mais alta (o topo sobe); escondida ela estaria abaixo de onde estava.
        assertTrue("a folha não voltou ao lugar: antes=$antes agora=${topoDe(ancora)}", topoDe(ancora) <= antes + 1f)
        assertTrue("o erro tem de aparecer na folha; tem: ${texts()}", temTexto(erro))

        voltar()
        tentativas = 0
        while (fechadas == 0 && tentativas++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertEquals("depois do erro, o voltar fecha", 1, fechadas)
    }

    private fun erroNosAjustes(fechar: () -> Unit) {
        var aoFalhar: ((String) -> Unit)? = null
        mostrar {
            AdegaStoreNameSheet(
                settings = StoreSettings(storeName = "Casa Teste"),
                busy = ocupado,
                onSaveSettings = { _, onError, _, _ ->
                    aoFalhar = onError
                    gravando(true)
                },
                onDismiss = { fechadas++ },
            )
        }
        confereErroNaDescida(
            ancora = "Nome da casa",
            salvar = "Salvar",
            erro = "Não deu para salvar a casa.",
            falhar = {
                requireNotNull(aoFalhar).invoke("Não deu para salvar a casa.")
                gravando(false)
            },
            fechar = fechar,
        )
    }

    private fun erroNoPedido(fechar: () -> Unit) {
        runBlocking {
            db.orders().insertOrder(testOrderEntity(id = "p1").copy(customerNameSnapshot = "Carlos Mendes"))
        }
        recusar("orders", "UPDATE")
        mostrar {
            OrderDetailSheet(
                db = db,
                host = hostComGravacaoSegurada(),
                orderId = "p1",
                liveOrder = null,
                nowEpochMs = agora,
                zone = zone,
                mandarAoAceitar = false,
                onDismiss = { fechadas++ },
            )
        }
        confereErroNaDescida("Carlos Mendes", "Aceitar", fechar = fechar)
    }

    private fun erroNaFicha(fechar: () -> Unit) {
        val bruno = cliente("Bruno Lima", "(34) 99702-3344")
        semear(listOf(bruno), listOf(conversa("b1", "Bruno Lima", bruno, paused = true, pausedAt = at("08:58"))))
        recusar("messaging_bindings", "INSERT", "UPDATE")
        val detalhe = detalheDe("Bruno Lima", true)
        mostrar {
            ClienteDetalheSheet(
                detalhe = detalhe,
                candidatos = emptyList(),
                acoes = acoes,
                bindings = bindings,
                host = hostComGravacaoSegurada(),
                onFechar = { fechadas++ },
                onEditar = {},
                onBloqueou = { _, _ -> },
            )
        }
        confereErroNaDescida("Bruno Lima", "Devolver ao robô", fechar = fechar)
    }

    private fun erroAoEditarCliente(fechar: () -> Unit) {
        val bruno = cliente("Bruno Lima", "(34) 99702-3344")
        semear(listOf(bruno))
        recusar("clients", "INSERT", "UPDATE")
        mostrar {
            ClienteEditarSheet(
                cliente = bruno,
                clientes = listOf(bruno),
                nomeNoWhatsApp = null, conversasDoCliente = emptyList(),
                remocao = PodeRemover.Pode,
                zone = zone,
                nomesDosBairros = emptyMap(),
                db = db,
                acoes = acoes,
                host = hostComGravacaoSegurada(),
                onFechar = { fechadas++ },
                onUsarCliente = {},
            )
        }
        confereErroNaDescida("Editar cliente", "Salvar cliente", fechar = fechar)
    }

    @Test
    fun `store settings sheet comes back when back and a failing save race`() = erroNosAjustes(::voltar)

    @Test
    fun `store settings sheet comes back when tapping outside and a failing save race`() = erroNosAjustes(::tocarFora)

    @Test
    fun `order sheet comes back when back and a failing save race`() = erroNoPedido(::voltar)

    @Test
    fun `order sheet comes back when tapping outside and a failing save race`() = erroNoPedido(::tocarFora)

    @Test
    fun `client detail sheet comes back when back and a failing save race`() = erroNaFicha(::voltar)

    @Test
    fun `client detail sheet comes back when tapping outside and a failing save race`() = erroNaFicha(::tocarFora)

    @Test
    fun `client edit sheet comes back when back and a failing save race`() = erroAoEditarCliente(::voltar)

    @Test
    fun `client edit sheet comes back when tapping outside and a failing save race`() = erroAoEditarCliente(::tocarFora)

    // ---- Nenhuma folha deixa o voltar com a biblioteca ----------------------------------------------------------------

    /**
     * No aparelho (Android 13 em diante) a biblioteca registra o voltar dela na janela, ACIMA do [VoltarDaFolha]; o despachante que
     * os testes acima chamam não passa por ali. Por isso aqui se lê a configuração com que cada janela de folha foi aberta.
     */
    private fun bibliotecaTrataOVoltar(): Boolean {
        val janela = ShadowDialog.getShownDialogs().last { it.isShowing }
        val campo = janela.javaClass.getDeclaredField("properties").apply { isAccessible = true }
        return (campo.get(janela) as ModalBottomSheetProperties).shouldDismissOnBackPress
    }

    @Test
    fun `no sheet that saves leaves the back button to the library`() {
        val bruno = cliente("Bruno Lima", "(34) 99702-3344")
        semear(listOf(bruno))
        runBlocking {
            db.orders().insertOrder(testOrderEntity(id = "p1").copy(customerNameSnapshot = "Carlos Mendes"))
        }
        val detalhe = detalheDe("Bruno Lima", true)
        val ancoras = listOf("Nome da casa", "Carlos Mendes", "Bruno Lima", "Editar cliente")
        var qual by mutableStateOf(0)
        mostrar {
            when (qual) {
                0 -> AdegaStoreNameSheet(
                    settings = StoreSettings(storeName = "Casa Teste"),
                    busy = false,
                    onSaveSettings = { _, _, _, _ -> },
                    onDismiss = {},
                )
                1 -> OrderDetailSheet(
                    db = db, host = hostAgora(), orderId = "p1", liveOrder = null, nowEpochMs = agora, zone = zone, mandarAoAceitar = false, onDismiss = {},
                )
                2 -> ClienteDetalheSheet(
                    detalhe = detalhe, candidatos = emptyList(), acoes = acoes, bindings = bindings, host = hostAgora(),
                    onFechar = {}, onEditar = {}, onBloqueou = { _, _ -> },
                )
                else -> ClienteEditarSheet(
                    cliente = bruno, clientes = listOf(bruno), nomeNoWhatsApp = null, conversasDoCliente = emptyList(), remocao = PodeRemover.Pode, zone = zone,
                    nomesDosBairros = emptyMap(), db = db, acoes = acoes, host = hostAgora(), onFechar = {}, onUsarCliente = {},
                )
            }
        }
        val comOVoltarDaBiblioteca = ancoras.mapIndexedNotNull { indice, ancora ->
            qual = indice
            Snapshot.sendApplyNotifications()
            assentar()
            esperarTexto(ancora)
            ancora.takeIf { bibliotecaTrataOVoltar() }
        }
        assertEquals("folhas que deixaram o voltar com a biblioteca", emptyList<String>(), comOVoltarDaBiblioteca)
    }

    private fun abrirDetalhe(nome: String) {
        val detalhe = detalheDe(nome, true)
        val candidatos = candidatosDeCliente(clientesNoBanco, conversasNoBanco)
        mostrar {
            ClienteDetalheSheet(
                detalhe = detalhe,
                candidatos = candidatos,
                acoes = acoes,
                bindings = bindings,
                host = hostAgora(),
                onFechar = { fechadas++ },
                onEditar = {},
                onBloqueou = { _, _ -> },
            )
        }
    }

    @Test
    fun `store settings sheet follows updated executionState instance via rememberUpdatedState in podeFecharAoVivo`() {
        val firstState = OperationalExecutionState()
        val secondState = OperationalExecutionState()
        var currentState by mutableStateOf(firstState)
        mostrar {
            CompositionLocalProvider(LocalOperationalExecutionState provides currentState) {
                AdegaStoreNameSheet(
                    settings = StoreSettings(storeName = "Casa Teste"),
                    busy = false,
                    onSaveSettings = { _, _, _, _ -> },
                    onDismiss = { fechadas++ },
                )
            }
        }
        esperarTexto("Nome da casa")
        assentar()
        val topoInicial = topoDe("Nome da casa")

        currentState = secondState
        Snapshot.sendApplyNotifications()
        assentar()

        secondState.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        assentar()

        voltar()
        assentar()
        confereNoLugar("Nome da casa", topoInicial, "troca de executionState sem recriar rememberFechamentoDaFolha")

        secondState.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        assentar()
        voltar()
        var tentativas = 0
        while (fechadas == 0 && tentativas++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertEquals("ao liberar o executionState atualizado a folha fecha", 1, fechadas)
    }

    @Test
    fun `order detail sheet follows updated executionState instance via rememberUpdatedState in podeFecharAoVivo`() {
        runBlocking {
            db.orders().insertOrder(testOrderEntity(id = "p-upd").copy(customerNameSnapshot = "Carlos Mendes"))
        }
        val firstState = OperationalExecutionState()
        val secondState = OperationalExecutionState()
        var currentState by mutableStateOf(firstState)
        mostrar {
            CompositionLocalProvider(LocalOperationalExecutionState provides currentState) {
                OrderDetailSheet(
                    db = db,
                    host = hostAgora(),
                    orderId = "p-upd",
                    liveOrder = null,
                    nowEpochMs = agora,
                    zone = zone,
                    mandarAoAceitar = false,
                    onDismiss = { fechadas++ },
                )
            }
        }
        esperarTexto("Carlos Mendes")
        assentar()
        val topoInicial = topoDe("Carlos Mendes")

        currentState = secondState
        Snapshot.sendApplyNotifications()
        assentar()

        secondState.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        assentar()

        voltar()
        assentar()
        confereNoLugar("Carlos Mendes", topoInicial, "troca de executionState sem recriar rememberFechamentoDaFolha")

        secondState.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        assentar()
        voltar()
        var tentativas = 0
        while (fechadas == 0 && tentativas++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertEquals("ao liberar o executionState atualizado a folha fecha", 1, fechadas)
    }
}
