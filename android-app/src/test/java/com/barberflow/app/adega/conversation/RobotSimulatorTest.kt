package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.RobotSimulator
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.MODELOS
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A conversa inteira no "Testar o robô", do "oi" ao pedido recebido, contra as telas aprovadas. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class RobotSimulatorTest {
    private companion object { val OPCAO = Regex("[1-9][0-9]?\\)? .+") }

    private val meioDia = java.time.Instant.parse("2026-12-25T15:00:00Z").toEpochMilli()

    private class Papo(modelo: String, inicio: Long) {
        var agora = inicio
        val robo = RobotSimulator(clock = { agora }, modeloId = modelo)
        var respostas = 0
        val fala: String get() = robo.bubbles.value.last { !it.fromClient }.text

        fun numero(comeco: String): String? =
            if (robo.bubbles.value.isEmpty()) null else fala.lines().map(Estilo::semEnfeite).firstOrNull { it.matches(OPCAO) && it.substringAfter(' ').startsWith(comeco) }?.substringBefore(' ')?.trimEnd(')')

        /** O texto como o cliente digita, ou o começo da opção que ele quer. */
        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                val antes = robo.bubbles.value.count { !it.fromClient }
                runBlocking { robo.send(numero(f) ?: f) }
                // Escolheu o que queria: termina a pergunta que aceita mais de um.
                if (f != "Pronto" && fala.contains("Escolher de novo")) { agora += 10_000; runBlocking { robo.send(numero("Pronto")!!) } }
                agora += 10_000; respostas += robo.bubbles.value.count { !it.fromClient } - antes
            }
            return this
        }
    }

    private fun papo(modelo: String = "marmita") = Papo(modelo, meioDia)

    @Test fun clienteNovoPedeMarmita() {
        val p = papo().diz("oi, tem marmita hoje?")
        assertEquals(
            "👋 *Olá! Que bom ter você aqui.*\nEste é o atendimento automático da *Cantina da Vila*.\n\n🔒 _Usamos seu nome, endereço e telefone só para a entrega, feita pela casa ou pelo entregador dela. Para apagar, use o número 5 do menu._\n\n*Qual é o seu nome?*",
            p.fala,
        )
        p.diz("Ana Paula"); assertTrue(p.fala, p.fala.startsWith("Prazer, *Ana Paula*! 😊\n\n🍽️ *O que vai ser hoje?*\n\n*1*  Marmita"))
        p.diz("Marmita", "M,", "Frango", "1 2 4", "Finalizar", "Entregar", "Centro", "Rua das Flores, 120, portão azul", "Está certo", "Pix")
        assertTrue(p.fala, p.fala.startsWith("📋 *Confira seu pedido*\n\n*1x Marmita M*")); assertTrue(p.fala, p.fala.contains("*Total: R$ 27,00*\n_com a entrega de "))
        p.diz("Confirmar")
        assertEquals(
            "🎉 *Recebemos seu pedido #1!*\nA casa vai conferir. Para saber como está, mande *meu pedido*.\n\n💳 *Chave Pix*\n\npix@cantinadavila.exemplo\n\nPara copiar só a chave, mande *chave*.\nCantina da Vila, R$ 27,00\nMande o comprovante nesta conversa.\n\nNÃO É DOCUMENTO FISCAL",
            p.fala.replace(Regex("🕐 Previsão: entre 12h[0-9]* e 13h[0-9]*\\.\n"), ""),
        )
        assertTrue(p.fala, "\n🕐 Previsão: entre 12h" in p.fala)
        assertTrue("cliente novo em até 13 respostas, com o endereço conferido: ${p.respostas}", p.respostas <= 13)
    }

    @Test fun clienteConhecidoERepetir() {
        val p = papo().diz("oi", "Ana", "Marmita", "M,", "Frango", "1 2 4", "Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Pix", "Confirmar")
        p.respostas = 0
        assertEquals("👋 Olá, *Ana*!\n\n*1*  🍽️ Fazer pedido\n*2*  🔁 Repetir o último\n*3*  📦 Meu pedido\n*4*  💬 Falar com a casa\n*5*  🔒 Apagar meus dados", p.diz("boa noite").fala)
        p.diz("Fazer pedido"); assertTrue(p.fala, p.fala.startsWith("Você já tem o pedido #1 em andamento. Este será outro pedido, separado. Para acrescentar algo no #1, mande *falar com a casa*.\n\n🍽️ *O que vai ser hoje?*"))
        p.diz("Marmita", "G,", "1 2", "1", "Finalizar")
        assertTrue(p.fala, p.fala.startsWith("🔁 *Igual à última vez?*\n\n📍 Entregar: Rua das Flores, 120, Centro · R$ 5,00\n💳 Pagar: Pix\n"))
        p.diz("Sim", "Confirmar"); assertTrue(p.fala, p.fala.startsWith("🎉 *Recebemos seu pedido #2!*"))
        assertTrue("conhecido em até 10 respostas: ${p.respostas}", p.respostas <= 10)
        p.respostas = 0
        p.diz("oi", "Repetir", "Sim", "Confirmar"); assertTrue(p.fala, p.fala.startsWith("🎉 *Recebemos seu pedido #3!*")); assertTrue("repetir em até 5: ${p.respostas}", p.respostas <= 5)
    }

    @Test fun pizzaComCervejaTrocoEObservacao() {
        val p = papo("pizza").diz("oi", "Rafael", "Pizza", "Grande", "1 3", "Sem borda", "Tirar ingrediente", "1", "Pedir mais", "Bebidas", "Cerveja")
        assertEquals("*Para incluir Cerveja lata, confirme: você tem 18 anos ou mais?*\n\n*1*  Tenho 18 anos ou mais\n*2*  Tenho menos de 18\n\n*3*  Voltar\n*0*  Menu principal", p.fala)
        p.diz("Tenho 18", "1", "Finalizar", "Entregar", "Jardim", "Rua Ipê, 45", "Está certo", "Dinheiro, com", "100", "Escrever", "cortar em 12 pedaços")
        assertTrue(p.fala, p.fala.contains("SEM cebola") && p.fala.contains("💵 Dinheiro, troco para R$ 100,00\n🕐 Previsão: 40 a 60 min\nObservação: cortar em 12 pedaços\n"))
        p.diz("Confirmar"); assertTrue(p.fala, p.fala.contains("\nTenha um documento com foto na entrega.\n"))
    }

    @Test fun menorDeIdadeSoPerdeABebida() {
        val p = papo().diz("oi", "Ana", "Marmita", "M,", "Frango", "1", "Pedir mais", "Bebidas", "Cerveja", "Tenho menos")
        assertTrue(p.fala, p.fala.contains("não pode entrar no pedido: é só para maiores de 18."))
        p.diz("0", "Fazer pedido", "Finalizar", "Retirar", "Pix", "Confirmar"); assertFalse(p.fala, p.fala.contains("documento com foto"))
    }

    @Test fun zeroGuardaOCarrinho() {
        val p = papo().diz("oi", "Ana", "Marmita", "M,", "Frango", "1", "Pedir mais", "Marmita", "0")
        assertTrue(p.fala, p.fala.startsWith("👋 Olá, *Ana*!\n\nOs itens que você escolheu estão guardados: mande 1 para continuar.\n\n*1*  🍽️ Fazer pedido")); p.diz("Fazer pedido"); assertTrue(p.fala, p.fala.contains("*Subtotal: R$ 22,00*"))
    }

    @Test fun menuSoFalaDePedidoGuardadoQuandoHaItens() {
        val p = papo().diz("oi", "Ana", "Marmita", "0"); assertFalse(p.fala, p.fala.contains("guardado"))
        p.diz("Fazer pedido", "Marmita", "M,", "Frango", "1", "cancelar", "oi"); assertFalse(p.fala, p.fala.contains("guardado"))
    }

    @Test fun itensGuardadosNaoSeConfundemComPedidoECancelarEsvazia() {
        val p = papo().diz("oi", "Ana", "Marmita", "M,", "Frango", "1", "0", "Meu pedido")
        assertTrue(p.fala, p.fala.contains("\n\nOs itens que você escolheu estão guardados: mande 1 para continuar.\n\n*1*  🍽️ Fazer pedido")); assertFalse(p.fala, p.fala.contains("pedido está guardado"))
        p.diz("cancelar"); assertTrue(p.fala, p.fala.startsWith("Pronto, cancelei")); assertFalse(p.fala, p.fala.contains("guardados"))
        p.diz("Fazer pedido"); assertFalse(p.fala, p.fala.contains("Subtotal"))
    }

    @Test fun carrinhoParadoDuasHorasSome() {
        val p = papo().diz("oi", "Ana", "Marmita", "M,", "Frango", "1")
        p.agora += 119 * 60_000L; p.diz("Mudar quantidade", "2"); assertTrue(p.fala, p.fala.contains("*Subtotal: R$ 44,00*"))
        p.agora += 121 * 60_000L; p.diz("1"); assertTrue("o número velho não vale: ${p.fala}", p.fala.startsWith("👋 Olá, *Ana*!"))
        p.diz("Fazer pedido"); assertTrue(p.fala, p.fala.startsWith("🍽️ *O que vai ser hoje?*"))
    }

    @Test fun alergiaChamaUmaPessoaEmQualquerPasso() {
        for (antes in listOf(listOf("oi"), listOf("oi", "Ana"), listOf("oi", "Ana", "Marmita", "M,", "Frango", "1", "Finalizar", "Entregar", "Centro"))) {
            val p = papo().diz(*antes.toTypedArray()); val quantas = p.robo.bubbles.value.count { !it.fromClient }
            p.diz("minha filha é ALÉRGICA a ovo")
            val nova = p.robo.bubbles.value.filter { !it.fromClient }[quantas].text; assertTrue(nova, nova.startsWith("Para sua segurança"))
            val depois = p.robo.bubbles.value.count { !it.fromClient }; p.diz("1"); assertEquals("o robô para", depois, p.robo.bubbles.value.count { !it.fromClient })
            p.diz("0"); assertTrue("o 0 devolve: ${p.fala}", p.robo.bubbles.value.count { !it.fromClient } == depois + 1)
        }
    }

    @Test fun tresVezesSemEntenderChamaACasa() {
        papo().diz("oi", "Ana", "alô?", "alô?").let { p -> assertTrue(p.fala, p.robo.bubbles.value.any { !it.fromClient && "avisei a casa" in it.text }) }
        val p = papo().diz("oi", "Ana", "zzz", "zzz"); assertTrue(p.fala, p.fala.startsWith("Não entendi."))
        val quantas = p.robo.bubbles.value.count { !it.fromClient }; p.diz("zzz")
        assertTrue(p.robo.bubbles.value.filter { !it.fromClient }[quantas].text.startsWith("Não consegui entender. Já avisei a casa"))
    }

    @Test fun audioFotoELocalizacao() {
        val p = papo().diz("oi", "Ana", "Marmita")
        runBlocking { p.robo.sendAudio() }; assertTrue(p.fala, p.fala.startsWith("Por aqui não consigo ouvir áudio") && p.fala.contains("qual tamanho?*"))
        runBlocking { p.robo.sendLocation() }; assertTrue(p.fala, p.fala.startsWith("Recebi sua localização.") && p.fala.contains("qual tamanho?*"))
        p.diz("M,", "Frango", "1", "Finalizar", "Entregar", "Centro"); assertEquals("🏠 *Qual é o número e um ponto de referência?*\n\nOu mande *voltar*.", p.fala)
        p.diz("120", "Está certo", "Pix", "Confirmar"); runBlocking { p.robo.sendPhoto() }
        assertEquals("Recebi sua imagem e avisei a casa. Quem confere o Pix do pedido #1 é ela.", p.fala)
    }

    @Test fun meuPedidoEApagarDados() {
        val p = papo().diz("oi", "Ana", "Marmita", "M,", "Frango", "1", "Finalizar", "Retirar", "Cartão", "Confirmar", "oi", "Meu pedido")
        assertTrue(p.fala, Regex("📦 \\*Pedido #1\\*\nRecebido\\. A casa vai conferir\\.\n🕐 Previsão: entre \\d+h\\d* e \\d+h\\d*\\.\n\\*Total: R\\$ 22,00\\*, cartão\n\n\\*1\\*  🍽️ Fazer pedido.*", RegexOption.DOT_MATCHES_ALL).matches(p.fala))
        assertTrue(p.diz("Apagar").fala.startsWith("*Apagar seus dados?*")); p.diz("Não"); assertTrue(p.fala, p.fala.startsWith("Pronto, não apaguei nada."))
        p.diz("Apagar", "Sim"); assertTrue(p.fala, p.fala.startsWith("Apagamos seu nome, telefone e endereço do cadastro desta conversa.")); assertTrue("quem tem pedido na cozinha sabe como falar dele: ${p.fala}", p.fala.contains("segue normalmente. Seus dados saem dele quando terminar. Para falar dele, mande *falar com a casa*.")); assertTrue(p.diz("oi").fala.endsWith("*Qual é o seu nome?*"))
    }

    @Test fun segundoPedidoIgualNuncaSePerde() {
        // Do pedido recebido até o menu, por todos os caminhos: a chave do pedido gravado não pode seguir para o próximo.
        for (volta in listOf(listOf("0"), listOf("menu"), listOf("meu pedido"), listOf("apagar", "Não"), listOf("oi"))) {
            val p = papo().diz("oi", "Ana", "Marmita", "M,", "Frango", "1", "Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Pix", "Confirmar")
            p.diz(*volta.toTypedArray()).diz("Repetir", "Sim", "Confirmar"); assertTrue("$volta: ${p.fala}", p.fala.startsWith("🎉 *Recebemos seu pedido #2!*"))
        }
    }

    @Test fun quemApagouOsDadosPodePedirDeNovo() {
        val pedir = arrayOf("oi", "Ana", "Marmita", "M,", "Frango", "1", "Finalizar", "Retirar", "Pix", "Confirmar")
        val p = papo().diz(*pedir).diz("oi", "Apagar", "Sim").diz(*pedir); assertTrue(p.fala, p.fala.startsWith("🎉 *Recebemos seu pedido #2!*"))
    }

    @Test fun osQuinzeModelosChegamAoPedidoRecebido() {
        for (m in MODELOS) {
            val p = papo(m.id).diz("oi", "Ana")
            var voltas = 0
            while (!p.fala.startsWith("🎉 *Recebemos seu pedido")) {
                val opcoes = p.fala.lines().map(Estilo::semEnfeite).filter { it.matches(Regex("[1-9][0-9]?\\)? .+")) }
                val nova = when {
                    p.fala.contains("Rua, número") -> "Rua das Flores, 120"
                    p.fala.contains(": quantas unidades?") || p.fala.contains(": quantas vezes?") -> "2"
                    p.fala.contains("Escolher de novo") -> p.numero("Pronto")!!
                    opcoes.isNotEmpty() -> "1"
                    else -> error("${m.nome} parou em: ${p.fala}")
                }
                runBlocking { p.robo.send(nova) }; p.agora += 5_000
                check(++voltas < 25) { "${m.nome} não termina: ${p.fala}" }
            }
        }
    }

    @Test fun trocarDeModeloRecomeca() {
        val p = papo().diz("oi", "Ana"); p.robo.trocarModelo("pizza"); assertTrue(p.robo.bubbles.value.isEmpty())
        p.diz("oi", "Ana"); assertTrue(p.fala, p.fala.contains("*1*  Pizza"))
    }
}
