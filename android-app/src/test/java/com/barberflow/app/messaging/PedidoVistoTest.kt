package com.barberflow.app.messaging

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import kotlin.concurrent.thread

/** Quem já olhou cada pedido, e que toque ninguém ouviu: tem de sobreviver ao processo e a duas telas marcando ao mesmo tempo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PedidoVistoTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val min = 60_000L
    private val agora = 1_766_620_000_000L

    @Before @After fun limpar() = PedidoVisto.esquecerTudo(context)

    /** O Android guarda as preferências em memória por processo: sem isto o teste leria a memória, e não o que foi gravado. */
    private fun processoNovo() {
        ReflectionHelpers.callStaticMethod<Unit>(Class.forName("android.app.QueuedWork"), "waitToFinish")
        ReflectionHelpers.setStaticField(Class.forName("android.app.ContextImpl"), "sSharedPrefsCache", null)
    }

    @Test fun `what was seen and what is owed survive a new process`() {
        PedidoVisto.ver(context, "a", agora)
        PedidoVisto.tocou(context, listOf("b"), mudo = true, agora = agora + min)
        processoNovo()
        assertEquals(agora, PedidoVisto.vistoEm(context, "a"))
        assertNull("ninguém viu o b", PedidoVisto.vistoEm(context, "b"))
        assertEquals(mapOf("b" to agora + min), PedidoVisto.devendo(context))
    }

    /** O toque curto sai 10 minutos depois de visto: abrir a folha outra vez não pode empurrar essa hora. */
    @Test fun `seeing again keeps the first time`() {
        PedidoVisto.ver(context, "a", agora)
        PedidoVisto.ver(context, "a", agora + 9 * min)
        assertEquals(agora, PedidoVisto.vistoEm(context, "a"))
    }

    @Test fun `marks written at the same time are not lost`() {
        val linhas = List(4) { linha -> thread { repeat(100) { PedidoVisto.ver(context, "$linha-$it", agora); PedidoVisto.tocou(context, listOf("$linha-$it"), true, agora) } } }
        linhas.forEach { it.join() }
        assertEquals(400, (0 until 4).sumOf { linha -> (0 until 100).count { PedidoVisto.foiVisto(context, "$linha-$it") } })
        assertEquals(400, PedidoVisto.devendo(context).size)
    }

    /** Chegou com som, o lembrete saiu mudo: deve. Tocou de verdade depois: não deve mais nada. */
    @Test fun `a mute ring is owed until one is heard`() {
        PedidoVisto.tocou(context, listOf("a", "b"), mudo = false, agora = agora)
        assertTrue(PedidoVisto.devendo(context).isEmpty())
        PedidoVisto.tocou(context, listOf("a", "b"), mudo = true, agora = agora + 5 * min)
        PedidoVisto.tocou(context, listOf("a"), mudo = true, agora = agora + 15 * min)
        assertEquals("vale a primeira vez que ninguém ouviu", mapOf("a" to agora + 5 * min, "b" to agora + 5 * min), PedidoVisto.devendo(context))
        PedidoVisto.tocou(context, listOf("a"), mudo = false, agora = agora + 25 * min)
        assertEquals(setOf("b"), PedidoVisto.devendo(context).keys)
    }

    @Test fun `pruning keeps only orders still waiting`() {
        for (id in listOf("espera", "aceito", "velho")) { PedidoVisto.ver(context, id, agora); PedidoVisto.tocou(context, listOf(id), true, agora) }
        PedidoVisto.ver(context, "chegou depois da leitura", agora + 1)
        PedidoVisto.podar(context, setOf("espera"), agora)
        assertTrue(PedidoVisto.foiVisto(context, "espera"))
        assertFalse(PedidoVisto.foiVisto(context, "aceito")); assertFalse(PedidoVisto.foiVisto(context, "velho"))
        assertTrue("a lista lida antes dele não pode apagar a marca dele", PedidoVisto.foiVisto(context, "chegou depois da leitura"))
        assertEquals(setOf("espera"), PedidoVisto.devendo(context).keys)
    }

    @Test fun `erasing the data forgets everything`() {
        PedidoVisto.ver(context, "a", agora); PedidoVisto.tocou(context, listOf("a"), true, agora)
        OwnerNoticeDelivery.cancelAll(context)
        assertFalse(PedidoVisto.foiVisto(context, "a")); assertTrue(PedidoVisto.devendo(context).isEmpty())
    }
}
