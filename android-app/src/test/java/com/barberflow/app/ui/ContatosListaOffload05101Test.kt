package com.barberflow.app.ui

import androidx.compose.runtime.mutableStateOf
import com.barberflow.app.contatos.ContatosListaEstado
import com.barberflow.app.contatos.ContatosListaTela
import com.barberflow.app.contatos.ContatosTextos
import com.barberflow.app.contatos.LISTA_CONFERINDO
import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.MarcaContato
import com.barberflow.app.contatos.TipoEscolha
import com.barberflow.app.data.MessagingBindingEntity
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
internal class ContatosListaOffload05101Test : ContatosListaHarness() {
    private class ManualDispatcher : CoroutineDispatcher() {
        private val queue = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.add(block)
        }
        fun drainAll() {
            while (true) {
                val next = queue.poll() ?: break
                next.run()
            }
        }
    }

    @Test(timeout = 30_000)
    fun `back on SemPermissao closes directly without opening discard dialog even with saved marks`() {
        val estado = ContatosListaEstado().apply {
            marcas = mapOf("k-carlos" to MarcaContato(TipoEscolha.CLIENTE))
        }
        mostrar {
            ContatosListaTela(
                estado = estado,
                leitura = LeituraContatos.SemPermissao,
                clientes = emptyList(),
                conversas = emptyList(),
                onSalvar = { salvos += it },
                onFechar = { fechou++ },
            )
        }
        assertTrue(texts().any { it == ContatosTextos.SEM_ACESSO_TITULO })
        activity.onBackPressedDispatcher.onBackPressed()
        settle()

        assertEquals("voltar em SemPermissao deve fechar direto", 1, fechou)
        assertFalse("não deve abrir diálogo Sair sem salvar?", estado.confirmarSair)
        assertTrue(texts().none { it == ContatosTextos.SAIR_TITULO })
    }

    @Test(timeout = 30_000)
    fun `large list offloads preparation preserves list and sheet on conversation update and resets on new lidos`() {
        val dispatcher = ManualDispatcher()
        val contatos70 = (1..70).map { i ->
            if (i == 1) {
                contato("k-multi", "AA Multi", num("(34) 99100-0001", tipo = 2), num("(34) 3210-0001", tipo = 3))
            } else {
                contato("k-$i", "Contato ${i.toString().padStart(3, '0')}", num("(34) 9${(1000 + i).toString().padStart(4, '0')}-0000"))
            }
        }
        val leituraState = mutableStateOf<LeituraContatos?>(lidos(contatos70))
        val conversasState = mutableStateOf<List<MessagingBindingEntity>>(emptyList())
        val estado = ContatosListaEstado()

        mostrar {
            ContatosListaTela(
                estado = estado,
                leitura = leituraState.value,
                clientes = emptyList(),
                conversas = conversasState.value,
                onSalvar = { salvos += it },
                onFechar = { fechou++ },
                calculoDispatcher = dispatcher,
            )
        }

        // Enquanto o cálculo > 64 ainda não terminou no dispatcher, mostra LISTA_CONFERINDO.
        assertTrue("deve exibir LISTA_CONFERINDO enquanto calcula fora da main; textos: ${texts()}", texts().any { it == LISTA_CONFERINDO })
        assertTrue("lista ainda não aparece antes de concluir cálculo", texts().none { it == "AA Multi" })

        dispatcher.drainAll()
        settle()
        assertTrue("após concluir cálculo, lista aparece", texts().any { it == "AA Multi" })
        assertTrue("LISTA_CONFERINDO some após concluir", texts().none { it == LISTA_CONFERINDO })

        // Abre QualNumeroSheet em AA Multi.
        marcar("Cliente", "AA Multi")
        assertEquals("k-multi", estado.perguntarChave)

        // Atualiza apenas conversas (mesmo lidos): stale-while-revalidate preserva a lista e o sheet aberto.
        conversasState.value = listOf(conversa("wa:novo", "Contato 002"))
        settle()
        assertTrue("atualização de conversas preserva a lista visível", texts().any { it == "AA Multi" })
        assertEquals("QualNumeroSheet permanece aberto durante recálculo", "k-multi", estado.perguntarChave)
        assertTrue("não volta para LISTA_CONFERINDO no mesmo lidos", texts().none { it == LISTA_CONFERINDO })

        dispatcher.drainAll()
        settle()
        assertTrue(texts().any { it == "AA Multi" })
        assertEquals("k-multi", estado.perguntarChave)

        // Nova leitura (lidos distinto estruturalmente) volta ao esqueleto e LISTA_CONFERINDO.
        val contatos71 = contatos70 + contato("k-71", "Contato 071", num("(34) 91071-0000"))
        leituraState.value = lidos(contatos71)
        settle()
        assertTrue("novo lidos deve voltar a mostrar LISTA_CONFERINDO; textos: ${texts()}", texts().any { it == LISTA_CONFERINDO })

        dispatcher.drainAll()
        settle()
        assertTrue("após concluir novo lidos, lista volta a aparecer", texts().any { it == "AA Multi" })
        assertTrue("LISTA_CONFERINDO some após concluir novo lidos", texts().none { it == LISTA_CONFERINDO })
    }
}
