package com.barberflow.app.cardapio

import java.time.Instant
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** O que o robô diz fora do pedido, igual às telas aprovadas 06 e 07: boas-vindas, menu, casa fechada, meu pedido e apagar dados. */
object TextosDaCasa {
    const val NOME_RUIM = "Não entendi seu nome. Mande só o nome, por favor. Exemplo: Ana Paula"
    const val PESSOA = "Certo! Já avisei a casa. Alguém vai responder por aqui.\n\nPara voltar ao atendimento automático, mande 0."
    const val ALERGIA = "Para sua segurança, quem responde sobre alergia ou restrição alimentar é uma pessoa da casa. Já avisei, e alguém vai falar com você por aqui.\n\n" +
        "Para voltar ao atendimento automático, mande 0."
    /** Só para quem passou mal ou se machucou. No condicional: o reconhecedor erra para o lado que chama, e quem recebe por engano não lê absurdo. Cabelo na comida e "sou alérgica" ficam com os textos deles. */
    const val PASSOU_MAL = "Já avisei a casa. Se alguém estiver passando mal agora, ligue 192 (SAMU).\n\nPara voltar ao atendimento automático, mande 0."
    const val DESISTI = "Não consegui entender. Já avisei a casa, e alguém vai continuar por aqui.\n\nPara tentar de novo com o atendimento automático, mande 0."
    const val SO_PESSOA = "Para fechar este pedido, preciso de uma pessoa da casa. Já avisei, e seu pedido está guardado.\n\nPara voltar a ele, mande 0."
    const val PESSOA_ANOTA = "Quem anota seu pedido agora é uma pessoa da casa. Já avisei, e alguém vai responder por aqui.\n\nSe quiser, já escreva o que você quer.\n\nPara voltar ao atendimento automático, mande 0."
    const val MIDIA = "Por aqui não consigo ouvir áudio nem ver foto, mas já avisei a casa."
    const val FIGURINHA = "Aqui é o atendimento automático, e não entendo figurinha."
    /** Quem escreve "para meio-dia" ou "amanhã" não pode achar que a hora foi anotada. */
    /** Hora de hoje no recado: guarda-se tudo, e a casa fica sabendo. Calar seria aceitar a hora. */
    const val ANOTEI_SEM_HORA = "Anotei o recado, mas não marco hora: vale a previsão abaixo. Para combinar, mande *falar com a casa*."
    const val OUTRA_HORA = "Por aqui o pedido é para hoje, na hora que aparecer na previsão. Para combinar outra hora ou outro dia, mande *falar com a casa*."
    /** O robô só conhece os turnos normais de hoje: feriado e dias futuros ficam com a casa. */
    const val OUTRO_DIA = "Sobre outros dias, mande *falar com a casa*."
    const val SEM_RETIRADA = "Não temos retirada, só entrega."
    const val SEM_ULTIMO = "Ainda não tenho um pedido seu para repetir."
    /** No menu, pediu Repetir já dizendo uma mudança: a tela seguinte veio igual ao último pedido. */
    const val REPETIR_SEM_MUDANCA = "O pedido veio igual ao da última vez, e a mudança ainda não foi feita. Escolha abaixo o que mudar."
    const val SEM_PEDIDO = "Você não tem pedido em andamento."
    const val NAO_APAGUEI = "Pronto, não apaguei nada."
    const val QUAL_NOME = "*Qual é o seu nome?*"
    private val OPCOES_DE_APAGAR = listOf("Sim, apagar", "Não")
    val APAGAR = "*Apagar seus dados?*\n\nVamos apagar seu nome, telefone e endereço do cadastro desta conversa. Os pedidos ficam no histórico da casa sem o seu nome.\n\n" +
        OPCOES_DE_APAGAR.mapIndexed { i, o -> Estilo.opcao(i + 1, o) }.joinToString("\n") + "\n\n" + Estilo.menuPrincipal()
    private val DO_MENU = listOf("Fazer pedido" to Estilo.CARDAPIO, "Repetir o último" to Estilo.DE_NOVO, "Meu pedido" to Estilo.PEDIDO, "Falar com a casa" to Estilo.CONVERSA, "Apagar meus dados" to Estilo.PRIVACIDADE)
    private val MENU = DO_MENU.mapIndexed { i, (texto, emoji) -> Estilo.opcao(i + 1, texto, emoji) }.joinToString("\n")
    private val MENU_SEM_ENFEITE = Estilo.semEnfeite(MENU)

    /** Quantas opções o menu tem. A 2 aparece sempre: as boas-vindas prometem o número 5 para apagar os dados. */
    const val OPCOES_DO_MENU = 5

    /** O número da linha que ele copiou do menu, ou de "Apagar seus dados?". `null`: não é cópia. */
    fun copiaDoMenu(escrito: String): Int? = numeroDaCopia(escrito, DO_MENU.map { it.first })
    fun copiaDeApagar(escrito: String): Int? = numeroDaCopia(escrito, OPCOES_DE_APAGAR)

    /** [resposta]: a dúvida que ele mandou na primeira mensagem ("entrega no Centro?") não fica sem resposta. */
    fun boasVindas(casa: String, resposta: String? = null, temEntrega: Boolean = true, temRetirada: Boolean = true): String {
        // Este aviso sai uma vez só: a casa pode ligar a entrega amanhã, e o endereço já precisa estar dito.
        val uso = if (temEntrega) "Usamos seu nome, endereço e telefone só para a entrega, feita pela casa ou pelo entregador dela."
            else (if (temRetirada) "Por enquanto, os pedidos são só para retirar na casa. " else "") +
                "Usamos seu nome e telefone só para o seu pedido, e o endereço só se ele for para entrega, feita pela casa ou pelo entregador dela."
        return Estilo.titulo("Olá! Que bom ter você aqui.", Estilo.OLA) + "\nEste é o atendimento automático ${daCasa(casa)}.\n\n${resposta?.let { "$it\n\n" }.orEmpty()}" +
            "${Estilo.PRIVACIDADE} _$uso Para apagar, use o número 5 do menu._\n\n$QUAL_NOME"
    }

    /** Quem escreve o pedido inteiro acha que ele foi anotado. O resumo sempre oferece a observação, na entrega e na retirada. */
    const val NAO_ANOTEI = "Ainda não anotei o que você escreveu: aqui o pedido é pelos números. Recado para a casa, como *sem cebola*, vai no fim, antes de confirmar."

    /** Junto de "Vai como recado": a restrição foi anotada, e a comida da mesma frase não. */
    const val FALTA_PEDIR = "Ainda não anotei a comida: aqui o pedido é pelos números."

    fun ola(nome: String) = "${Estilo.OLA} Olá, *${limpo(nome)}*!"

    /** [fala] sem o "Olá, Ana!" de cima: a notícia de um cancelamento entra no lugar dele. */
    fun semOla(fala: String, nome: String): String = if (fala.startsWith(ola(nome))) fala.removePrefix(ola(nome)).trimStart('\n') else fala

    const val OU_ESCREVA = "Ou só escreva o que você quer, que eu procuro no cardápio."
    fun naoAchei(procurado: String) = "Não achei *${limpo(procurado)}* no cardápio.$VEJA_O_QUE_TEMOS"
    const val VEJA_O_QUE_TEMOS = " Veja o que temos:"
    /** A frase fica guardada e é respondida assim que ele disser o nome. */
    const val JA_VEJO = "Já vejo o que você escreveu. Antes, qual é o seu nome?"
    /** [podeSerNome]: "Dona Maria" também é gente, e quem repete é aceito. "Marmita" nunca é, e a promessa seria falsa. */
    fun nomePrimeiro(procurado: String, podeSerNome: Boolean) =
        "Já procuro *${limpo(procurado)}* no cardápio. Antes, qual é o seu nome?" +
        if (podeSerNome) "\n\nSe *${limpo(procurado)}* é o seu nome, mande de novo." else ""

    /** Vale também com o recado já salvo: não diz o que mudou, só que vale o que está escrito. */
    const val VALE_O_RESUMO = "Seu pedido ainda não foi enviado. Ele vai como está escrito aqui embaixo: para confirmar, mande 1."
    /** Ele pediu uma mudança, e depois só cumprimentou ou agradeceu. O "mande N" mantém [deixouPorFazer]: o "ok" seguinte ainda não fecha. */
    fun nadaMudou(numeros: List<Int>) = "Ainda não mudei nada no seu pedido. Para mudar, mande ${numeros.joinToString(" ou ")}."
    /** Número entre asteriscos ("se mudou, mande *2*") é só sugestão, e não resposta a um pedido dele. */
    private val PEDE_OUTRA_COISA = Regex(
        "Não entendi|mande [2-9]\\b|mande \\*?cancelar|mande o número|só com o número|outra hora ou outro dia|Sobre vale-refeição|Sobre pagar depois|" +
            "Não anotei esse recado|O recado está cheio|não consigo ouvir áudio",
    )
    private val FRASE_DELE = Regex("\".*\"")

    /** O que veio em cima do resumo pede outro passo ("para mudar o endereço, mande 4")? O que ele pediu ainda não está no pedido. */
    fun deixouPorFazer(mensagem: String): Boolean = PEDE_OUTRA_COISA.containsMatchIn(FRASE_DELE.replace(mensagem.substringBefore(CONFIRA_SEU_PEDIDO, ""), ""))

    private const val GUARDADOS = "Os itens que você escolheu estão guardados: mande 1 para continuar."
    fun menu(nome: String, avisos: List<String> = emptyList(), guardado: Boolean = false, procura: Boolean = false): String {
        // "Pedido" aqui se confundiria com o que já foi para a casa, ou com "Você não tem pedido em andamento", logo acima.
        val guarda = if (guardado) listOf(GUARDADOS) else emptyList()
        return (listOf(if (avisos.isEmpty()) ola(nome) else avisos.joinToString("\n")) + guarda + MENU + listOfNotNull(OU_ESCREVA.takeIf { procura })).joinToString("\n\n")
    }

    /** O menu sem aviso em cima, ou só com [ainda], que não conta nada que ele precise ler. Só este pode dar lugar a outra resposta: "Pronto, cancelei" ou a situação do pedido o cliente precisa ler. O enfeite não conta: o que está na fila pode ter saído de outra versão do aplicativo. */
    fun soMenu(fala: String): Boolean = Estilo.semEnfeite(fala).removeSuffix(OU_ESCREVA).trimEnd().let { f ->
        f == MENU_SEM_ENFEITE || f == "$GUARDADOS\n$MENU_SEM_ENFEITE" || (f.startsWith("Olá, ") || f.startsWith(ainda(true)) || f.startsWith(ainda(false))) && f.endsWith(MENU_SEM_ENFEITE)
    }

    /** A fala traz as opções do menu, com ou sem aviso em cima. */
    fun trazOMenu(fala: String): Boolean = MENU_SEM_ENFEITE in Estilo.semEnfeite(fala)

    /** Em cima do menu de quem mandou "2" antes de ele chegar. [temAlgo]: itens guardados ou pedido com a casa, e "não anotei nada" seria falso. */
    fun ainda(temAlgo: Boolean) = (if (temAlgo) "" else "Ainda não anotei nada. ") + "Escolha pelo número daqui:"

    fun prazer(nome: String) = "Prazer, *${limpo(nome)}*! ${Estilo.PRAZER}"

    /** [numero] `null`: há mais de um em andamento, e o robô não sabe a qual ele quer acrescentar. */
    fun outroAberto(numero: Int?) = if (numero == null) "Você já tem pedidos em andamento. Este será outro pedido, separado. Para acrescentar algo em um deles, mande *falar com a casa*."
        else "Você já tem o pedido #$numero em andamento. Este será outro pedido, separado. Para acrescentar algo no #$numero, mande *falar com a casa*."

    /** O que só se diz ao abrir um pedido novo: depois que ele sai da montagem, não acompanha a resposta seguinte. */
    fun soDoPedidoNovo(linha: String) = "Este será outro pedido, separado." in linha || linha == OUTRA_HORA || linha == PAGAR_DEPOIS || linha == PROMOCAO

    fun limite(numero: Int) = "Seu pedido #$numero ainda está em andamento. Como é o primeiro com a gente, o próximo fica liberado quando este terminar. " +
        "Para acrescentar algo neste, mande *falar com a casa*."

    /** [enviado]: o pedido que já está com a casa. Quem escreve "cancelar" montando o segundo pode estar falando do primeiro. */
    fun esvaziei(enviado: Int?) = if (enviado == null) "Pronto, cancelei: nada foi enviado para a casa." else
        "Pronto, esvaziei o pedido que você estava montando. O pedido #$enviado continua com a casa. Para cancelar o #$enviado, mande *falar com a casa*."

    /** [numero] `null`: há mais de um aberto, e não se sabe de qual ele fala. */
    fun recado(numero: Int?) = "Avisei a casa para ler sua mensagem${numero?.let { " sobre o pedido #$it" }.orEmpty()}.\n\nPara fazer outro pedido, mande 0."

    /** A mensagem que o robô não reconheceu e não tem marca de recado: ninguém parou para ler, e ele sabe como chamar. A conversa segue. */
    const val DEIXEI = "Deixei sua mensagem para a casa ler. Se precisa de resposta, mande *falar com a casa*."

    /** A conversa segue: o recado veio junto da compra. [numero] como em [recado]. */
    fun avisei(numero: Int?) = if (numero == null) "Avisei a casa para ler sua mensagem." else "Avisei a casa sobre o pedido #$numero."

    /** Quem pergunta o valor do Pix: a chave fica sozinha na linha, para copiar. */
    fun valorDoPix(numero: Int, totalCents: Long, loja: LojaNoTurno, dividido: Boolean = false): String {
        val chave = sanitizePixKeyForMessage(loja.pixChave)
        val blocoChave = if (chave.isNotEmpty()) "\n\n$chave\n\n" else "\n\n"
        return Estilo.titulo("Pix do pedido #$numero", Estilo.PAGAR) + blocoChave + "${titularEValor(totalCents, loja, dividido)}\n" +
            "Se você já pagou, não precisa pagar de novo.\nMande o comprovante nesta conversa."
    }

    /** Embaixo da chave Pix: em nome de quem e quanto. Com a conta dividida, o total no Pix cobraria também a parte em dinheiro. [totalCents] `null`: ele escolheu outra forma, e o total ali pareceria o valor do Pix. */
    internal fun titularEValor(totalCents: Long?, loja: LojaNoTurno, dividido: Boolean): String = limpo(loja.pixTitular.ifBlank { loja.nome }) +
        if (dividido) "\nPagamento dividido: mande no Pix só a parte combinada." + totalCents?.let { " Total do pedido: ${reais(it)}" }.orEmpty() else totalCents?.let { ", ${reais(it)}" }.orEmpty()

    private const val PARA_DIVIDIR = "Para dividir, "

    /** Em "Como vai pagar?", quem escreveu "9 no pix e 3 em dinheiro". O 2 é "Escrever uma observação", sempre a segunda opção do resumo. */
    fun paraDividir(noPix: Boolean): String = PARA_DIVIDIR +
        (if (noPix) "escolha *Pix* aqui: a chave vai depois de confirmar." else "escolha uma das formas aqui.") + " No resumo, mande *2* e escreva quem paga como."
    fun ensinaADividir(avisos: List<String>): Boolean = avisos.any { it.startsWith(PARA_DIVIDIR) }

    /** Na conferência do endereço, o motor já explicou sobre troco ou pagamento: a resposta pronta das formas de pagamento não toma o lugar dele. */
    fun avisoDaConferencia(avisos: List<String>): Boolean = avisos.any {
        it == TelasDoFechamento.TROCO_NAO_ANOTADO ||
            it == TelasDoFechamento.PAGAMENTO_DEPOIS_DO_ENDERECO ||
            it == TelasDoFechamento.MUDE_PAGAMENTO_NO_RESUMO
    }

    /** No lugar do "Não entendi" quando ele escreveu uma frase: quem contou uma alergia que o robô não reconheceu precisa saber como falar dela. */
    const val RECADO_OU_ALERGIA = "Não entendi. Se é um recado ou alergia, mande *falar com a casa*."

    /** Junto do pedido do nome, que costuma ser a primeira resposta que ele lê: uma linha só. */
    const val NAO_ANOTEI_CURTO = "Ainda não anotei. Alergia ou saúde? Mande *falar com a casa*."

    /** Depois do aviso da tela que já ensina outra coisa: o recado no resumo e o bairro que não está na lista. */
    const val SE_FOR_ALERGIA = "Se for alergia, mande *falar com a casa*."

    /** A frase que o robô não entendeu e guardou. Nunca diz que a casa já leu: quem tem alergia ainda precisa falar com ela. */
    const val VAI_COMO_RECADO = "Vai como recado junto com o seu pedido:"
    fun vaiComoRecado(frase: String): String = "$VAI_COMO_RECADO \"${limpo(frase)}\"\n" +
        RECADO_NAO_MUDA

    private const val RECADO_NAO_MUDA = "Ele não muda os itens nem o preço. Se for alergia ou precisar de resposta, mande *falar com a casa*."

    /** A mesma tela sem prometer recado: no lugar de "vai como recado", ele lê que não foi anotado e como avisar a casa. */
    fun semPrometerRecado(fala: String): String {
        val aviso = "$NAO_ANOTEI\n$SE_FOR_ALERGIA"
        val de = fala.indexOf(VAI_COMO_RECADO); val ate = if (de < 0) -1 else fala.indexOf(RECADO_NAO_MUDA, de)
        if (ate < 0) return if (SE_FOR_ALERGIA in fala) fala else "$aviso\n\n$fala"
        return fala.take(de) + aviso + fala.drop(ate + RECADO_NAO_MUDA.length).removePrefix("\n$FALTA_PEDIR")
    }

    /** A mesma frase escrita no lugar do endereço: já está guardada, qualquer que seja a resposta à conferência. */
    const val ERA_RECADO = "Se era um recado, ele já vai com o pedido. Mande 2 e escreva o endereço."
    const val RECADO_CHEIO = "Não anotei esse recado. Mande *falar com a casa*."
    const val PARA_CANCELAR = "Para cancelar o pedido, mande *cancelar*."

    /** Na conferência do endereço que não parece endereço. */
    const val NAO_PARECE_ENDERECO = "Se isto é um recado ou alergia, mande *falar com a casa*."

    /** A mensagem inteira foi elogio. */
    const val QUE_BOM = "Que bom que você gostou!"
    /** Junto de "Não achei *suco de uva*": o outro prato da mesma frase também não está como ele pediu. */
    const val O_RESTO_TAMBEM_NAO = "O que mostro aqui também não está no cardápio do jeito que você pediu. Se for alergia, dieta ou restrição, mande *falar com a casa* antes de pedir."
    /** O prato existe, mas a casa não escreveu a restrição que ele pediu. */
    const val CARDAPIO_NAO_DIZ = "Não achei assim no cardápio. Se for alergia, dieta ou restrição, mande *falar com a casa* antes de pedir."
    /** No lugar do "Não entendi" quando ele fez uma pergunta que o robô não sabe. */
    const val NAO_SEI = "Essa eu não sei responder. Para perguntar à casa, mande *falar com a casa*. Para seguir, mande o número."
    const val NAO_SEI_ENDERECO = "Essa eu não sei responder. Para perguntar à casa, mande *falar com a casa*. Para seguir, mande o endereço."

    /** Em cima do resumo que ficou parado. A primeira frase importa mais: sem ela, quem mandou "1" acha que já pediu. */
    const val AINDA_NAO_ENVIADO = "Seu pedido ainda não foi enviado. Como passou um tempo, confira e mande *1* de novo."

    /** O robô nunca promete nem nega desconto: quem sabe é a casa. */
    const val PROMOCAO = "Sobre promoção e desconto, mande *falar com a casa*."

    /** O cadastro não diz se a casa aceita vale: "Aceitamos cartão" para quem perguntou do Alelo é um sim que ninguém deu. */
    const val VALE = "Sobre vale-refeição, mande *falar com a casa*."

    /** Fiado, na conta, "pago sexta": igual ao vale, só a casa sabe. */
    const val PAGAR_DEPOIS = "Sobre pagar depois, mande *falar com a casa*."

    fun cancelado(numero: Int) = "O pedido #$numero foi cancelado."

    /** Como [cancelado], e o que diz a foto do comprovante, contam a notícia: é o que se procura no que já foi enviado. */
    fun contaOCancelado(fala: String, numero: Int): Boolean = "pedido #$numero foi cancelado" in fala

    /** "#1" não é o "#14". */
    fun citaOPedido(fala: String, numero: Int): Boolean = fala.split("#$numero").drop(1).any { it.firstOrNull()?.isDigit() != true }

    /** Sem isto, quem pediu duas vezes acharia que perdeu tudo. [comACasa] `false`: já saiu para entrega, ou está pronto para retirar. */
    fun outroContinua(numero: Int, comACasa: Boolean) = if (comACasa) "O pedido #$numero continua com a casa." else "O pedido #$numero continua valendo."

    /** [aviso] sem a notícia do cancelamento que [resposta] já traz: as duas vão na mesma mensagem. */
    fun semNoticiaRepetida(aviso: String, resposta: String): String? {
        val linhas = aviso.lines(); val repetida = linhas.map { l -> FOI_CANCELADO.find(l)?.let { contaOCancelado(resposta, it.groupValues[1].toInt()) } == true }
        if (repetida.none { it }) return aviso
        return linhas.filterIndexed { i, l -> !repetida[i] && !(l == PIX_A_DEVOLVER && i > 0 && repetida[i - 1] && l in resposta) }.joinToString("\n").trim().ifEmpty { null }
    }
    private val FOI_CANCELADO = Regex("^O pedido #(\\d{1,9}) foi cancelado\\.")

    /** [fala] sem a notícia dos cancelados [porContar], em cima dela: se esta não sair, a próxima resposta conta de novo. */
    fun semANoticia(fala: String, porContar: Set<Int>): String = fala.split("\n\n").dropWhile { bloco ->
        val linhas = bloco.lines(); FOI_CANCELADO.find(linhas[0])?.let { it.groupValues[1].toInt() in porContar } == true && linhas.drop(1).all { it == PIX_A_DEVOLVER }
    }.joinToString("\n\n")

    /** Vai no recado da recusa e no "Meu pedido" de quem teve um Pix cancelado. */
    const val PIX_A_DEVOLVER = "Se você já fez o Pix, responda aqui para a casa devolver o valor."

    /** Os avisos de Pix cancelado que uma resposta leva, cada um com a linha que diz qual pedido foi. `null`: nenhum. */
    fun pixADevolverEm(fala: String): String? =
        fala.lines().zipWithNext().filter { (_, pede) -> pede == PIX_A_DEVOLVER }.joinToString("\n\n") { (qual, pede) -> "$qual\n$pede" }.ifEmpty { null }

    /**
     * O robô não cancela pedido gravado: só a casa. [numero] `null`: há mais de um aberto, e não se sabe de qual ele fala. [montando]: ele
     * tinha outro pedido com itens, que não foi cancelado nem enviado.
     */
    fun pediuParaCancelar(numero: Int?, montando: Boolean = false) = ("Avisei a casa que você quer cancelar${numero?.let { " o pedido #$it. Ele" } ?: ". O pedido"} " +
        "só está cancelado quando ela confirmar por aqui.\n\n$VOLTAR").let { if (montando) comOMontando(it) else it }

    private const val VOLTAR = "Para voltar ao atendimento automático, mande 0."

    /** Uma [fala] que chama a casa, para quem tinha outro pedido por confirmar. O "para fazer outro pedido" dela sai: ele já tem um, guardado. */
    fun comOMontando(fala: String) = fala.substringBeforeLast("\n\n") + "\n\nO pedido que você estava montando está guardado e ainda não foi enviado.\n\n$VOLTAR"

    fun entregue(numero: Int) = "O pedido #$numero consta como entregue."

    fun entregueNaoChegou(numero: Int) = "${entregue(numero)} Avisei a casa para conferir e falar com você por aqui.\n\nPara fazer outro pedido, mande 0."

    fun atrasado(situacao: String) = "$situacao\n\nAvisei a casa, e alguém vai responder por aqui.\n\nPara voltar ao atendimento automático, mande 0."

    fun imagemDoCancelado(numero: Int) = "Recebi sua imagem. O pedido #$numero foi cancelado, e avisei a casa para conferir o Pix.\n\nPara fazer outro pedido, mande 0."

    /** [numero] nulo: há mais de um Pix, e o robô não sabe de qual é a foto. */
    fun comprovante(numero: Int?) = "Recebi sua imagem e avisei a casa. Quem confere o Pix ${numero?.let { "do pedido #$it " }.orEmpty()}é ela."
    /** Na rua ou pronto no balcão, já não há o que liberar. */
    fun comprovanteDoQueSaiu(numero: Int?, podeSerOutraCoisa: Boolean = false) = comprovante(numero) +
        if (podeSerOutraCoisa) " Se a foto é de outra coisa, escreva aqui." else ""

    /** Pediu a chave com um pedido no Pix por confirmar e [numeros] já gravados no Pix. A do outro se pede: a confirmação dele pode ter uma chave que a casa já trocou. */
    fun chaveDoNovo(numeros: List<Int>) = "A chave deste pedido novo vai na próxima mensagem, assim que você confirmar. " +
        "Para a chave ${numeros.singleOrNull()?.let { "do pedido #$it" } ?: "dos outros pedidos"}, mande 0 e depois *chave*."

    /** Pediu a chave com outro pedido guardado no Pix, ainda por confirmar: diz de quem é a chave, e que o guardado não foi enviado. */
    fun chaveComOutroGuardado(numeros: List<Int>, chave: String) =
        (numeros.singleOrNull()?.let { chaveDoPedido(listOf(it), chave) } ?: chaveSozinha("Chave Pix dos pedidos que você já confirmou:", chave)) +
            "\n\nO pedido que você estava montando ainda não foi enviado."

    /** Para quem monta outro pedido. A chave que é número não se confunde com as opções da tela de baixo, que têm o número em negrito e o nome. */
    fun chaveDoPedido(numeros: List<Int>, chave: String): String {
        val quais = numeros.map { "#$it" }
        return chaveSozinha("Chave Pix " + (if (quais.size == 1) "do pedido ${quais.single()}" else "dos pedidos ${quais.dropLast(1).joinToString(", ")} e ${quais.last()}") + ":", chave)
    }

    /** Sozinha na linha e sem enfeite: é para copiar. */
    private fun chaveSozinha(titulo: String, chave: String) = Estilo.titulo(titulo, Estilo.PAGAR) + "\n\n" + sanitizePixKeyForMessage(chave)

    private fun isStrippedPixKeyCodePoint(cp: Int): Boolean =
        cp in 0x0000..0x001F ||
            cp in 0x007F..0x009F ||
            cp == 0x00AD ||
            cp == 0x034F ||
            cp == 0x061C ||
            cp in 0x115F..0x1160 ||
            cp in 0x17B4..0x17B5 ||
            cp == 0x180E ||
            cp in 0x200B..0x200F ||
            cp in 0x2028..0x2029 ||
            cp in 0x202A..0x202E ||
            cp in 0x2060..0x2069 ||
            cp == 0x2800 ||
            cp == 0x3164 ||
            cp in 0xD800..0xDFFF ||
            cp in 0xFE00..0xFE0F ||
            cp == 0xFEFF ||
            cp == 0xFFA0 ||
            Character.getType(cp) == Character.FORMAT.toInt()

    private fun isPixKeyEdgeWhitespace(ch: Char): Boolean =
        ch.isWhitespace() || Character.isSpaceChar(ch)

    /**
     * Remove controles C0/C1/DEL, quebras de linha/tab, marcas/isolates bidi, fillers invisíveis,
     * Unicode Tags / `Cf` suplementares e surrogates desemparelhados da chave Pix antes de inseri-la em
     * mensagens ao cliente, preservando integralmente caracteres válidos de e-mail
     * (`_`, `*`, `~`, `` ` ``, `+`, `.`, `-`, `@`), telefone, CPF, CNPJ e EVP.
     */
    fun sanitizePixKeyForMessage(raw: String): String {
        var firstBad = -1
        var firstBadLen = 0
        var i = 0
        while (i < raw.length) {
            val cp = Character.codePointAt(raw, i)
            val charCount = Character.charCount(cp)
            if (isStrippedPixKeyCodePoint(cp)) {
                firstBad = i
                firstBadLen = charCount
                break
            }
            i += charCount
        }
        val cleaned = if (firstBad < 0) {
            raw
        } else {
            buildString(raw.length - firstBadLen) {
                append(raw, 0, firstBad)
                var j = firstBad + firstBadLen
                while (j < raw.length) {
                    val cp = Character.codePointAt(raw, j)
                    val charCount = Character.charCount(cp)
                    if (!isStrippedPixKeyCodePoint(cp)) {
                        append(raw, j, j + charCount)
                    }
                    j += charCount
                }
            }
        }
        return cleaned.trim(::isPixKeyEdgeWhitespace)
    }

    /** "Já paguei" no meio de outro pedido. [numero] nulo: há mais de um no Pix. */
    fun avisouDoPix(numero: Int?, naObservacao: Boolean) = "Avisei a casa para conferir o Pix${numero?.let { " do pedido #$it" }.orEmpty()}." +
        if (naObservacao) " Isso não entrou na observação deste pedido." else ""

    const val CASA_CONFERE_O_PIX = "Avisei a casa. Quem confere o Pix é ela."

    fun localizacaoDoPedido(numero: Int) = "Recebi sua localização para o pedido #$numero. A casa vai ver por aqui."

    /** Com pedido na casa, "estamos fechados" e "demos uma pausa" fariam parecer que ele também parou. */
    private const val PEDIDO_CONTINUA = "Seu pedido continua valendo. Só não estamos recebendo pedido novo agora."

    private const val MONTANDO_GUARDADO = "O pedido que você estava montando está guardado por 2 horas."
    private val PARADA_OU_FECHADA = Regex("^(Demos uma pausa nos pedidos|Estamos fechados agora)\\.")

    /** Embaixo da situação do pedido, com a casa fechada ou em pausa. [paraRetirar]: está pronto, e o robô não sabe se ainda há alguém lá. */
    fun pedidoContinua(loja: LojaNoTurno, paraRetirar: Boolean, guardado: Boolean = false): String =
        PEDIDO_CONTINUA + (if (paraRetirar && loja.casa.momento.estado != EstadoDaCasa.ABERTA) "\nPara saber até que horas dá para buscar, mande *falar com a casa*." else "") +
            if (guardado) "\n$MONTANDO_GUARDADO" else ""

    /** Pausada, fechada na mão ou fora do horário. [guardado]: ele tem um pedido começado. [pedidoNaCasa]: ele já tem outro em andamento. [emDia]: nenhum passou da hora prometida. */
    fun fechada(loja: LojaNoTurno, guardado: Boolean, saudacao: String? = null, pedidoNaCasa: Boolean = false, emDia: Boolean = true): String {
        val m = loja.casa.momento
        val abre = m.proxima
        // Parada fora do turno não promete a abertura normal: sem hora de volta não há previsão; com volta vale o mais tarde.
        val quando = when {
            !loja.casa.parada -> abre?.aceitaDe
            loja.voltaAs == null -> null
            abre == null -> loja.voltaAs
            else -> maxOf(loja.voltaAs, abre.aceitaDe)
        }
        val avisos = when {
            loja.casa.parada && m.estado == EstadoDaCasa.ABERTA ->
                listOf("Demos uma pausa nos pedidos." + (loja.voltaAs?.let {
                    // Volta no mesmo dia da casa (ex.: 23h45 -> 0h10) sai sem "amanhã".
                    val mesmoDia = diaDaCasa(it, loja.casa.fuso) == m.dia
                    val quandoDia = if (mesmoDia) "" else dia(it, loja).takeIf { d -> d != "hoje" }?.plus(" ").orEmpty()
                    " Voltamos ${quandoDia}às ${hora(it, loja.casa.fuso)}."
                } ?: " Voltamos em breve."))
            quando == null -> listOf("Estamos fechados agora. Quando abrirmos, é só mandar uma mensagem.")
            else -> {
                val janela = (listOfNotNull(abre) + m.aindaHoje).firstOrNull { it.aceitaEm(quando) }
                val cardapio = janela?.let { j -> loja.casa.cardapio.cardapios.firstOrNull { it.id == j.cardapioId }?.nome }?.let(::limpo).orEmpty()
                val prefixo = if (cardapio.isEmpty()) "Voltamos " else "$cardapio: "
                listOf("Estamos fechados agora.", "$prefixo${dia(quando, loja, loja.casa.voltaMarcada)} a partir das ${hora(quando, loja.casa.fuso)}")
            }
        }
        val linhas = (if (pedidoNaCasa && emDia) listOf(avisos.first().replace(PARADA_OU_FECHADA, PEDIDO_CONTINUA)) + avisos.drop(1) else avisos)
            .let { listOf(Estilo.comEmoji(Estilo.HORA, it.first())) + it.drop(1) }
        val guarda = if (guardado) listOf(if (pedidoNaCasa) MONTANDO_GUARDADO else "Seu pedido está guardado por 2 horas.") else emptyList()
        return saudacao?.let { it.trimEnd() + "\n\n" }.orEmpty() + (linhas + guarda).joinToString("\n")
    }

    /** Aberta e sem nada à venda: diz o que ainda abre hoje, se abrir. */
    fun nadaAVenda(loja: LojaNoTurno): String = (listOf("Não temos nada à venda agora.") + Listas(loja.casa).aindaHoje()).joinToString("\n")

    private fun dia(quando: Instant, loja: LojaNoTurno, comData: Boolean = false): String {
        val data = quando.atZone(loja.casa.fuso).toLocalDate()
        val dias = ChronoUnit.DAYS.between(loja.agora.atZone(loja.casa.fuso).toLocalDate(), data)
        return when {
            dias == 0L -> "hoje"
            dias == 1L -> "amanhã"
            else -> {
                val nome = data.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.forLanguageTag("pt-BR"))
                when {
                    // Com volta marcada pela casa, a data aparece já a partir de 2 dias para não parecer um fechamento comum.
                    comData && dias >= 2L -> "$nome, ${dataCurta(data)},"
                    // Com 7 dias ou mais de distância, só o dia da semana soaria como hoje.
                    dias >= 7L -> "$nome, ${dataCurta(data)}"
                    else -> nome
                }
            }
        }
    }

    /** "da Cantina", "do Restaurante", "do Espetinho"; quando o nome não deixa claro, "de" serve para todos. */
    private fun daCasa(nome: String): String {
        if (nome.isBlank()) return "da casa"
        val primeira = limpo(nome).substringBefore(' ').lowercase()
        val liga = when {
            primeira.length < 2 -> "de"
            primeira.endsWith("o") || primeira in setOf("restaurante", "bar", "açaí", "acai", "empório", "sushi", "point", "chef") -> "do"
            primeira.endsWith("a") || primeira == "lanchonete" -> "da"
            else -> "de"
        }
        return "$liga *${limpo(nome)}*"
    }
}

/** A casa entrega de fato: a entrega está ligada e há algum bairro. */
val LojaNoTurno.temEntrega: Boolean get() = entrega != null && bairros.isNotEmpty()

/** A casa aceita pedido novo agora. */
val LojaNoTurno.recebendo: Boolean get() = !casa.parada && casa.momento.estado == EstadoDaCasa.ABERTA

/**
 * Não dá mais para terminar este pedido: passaram os 15 minutos, ou a casa fechou na mão. A pausa fica de fora: quem está montando só
 * recebe o aviso ao confirmar (§4.5, regra 9).
 */
fun LojaNoTurno.acabou(p: Pedido): Boolean = casa.momento.estado != EstadoDaCasa.ABERTA && !algumFecha(p)

/** O carrinho dele ainda pode ser fechado, pela tolerância de 15 minutos, mesmo com a casa já fechada. */
fun LojaNoTurno.aindaFecha(p: Pedido): Boolean =
    !casa.parada && algumFecha(p)

private fun LojaNoTurno.algumFecha(p: Pedido): Boolean =
    p.montagem.semPendencia().carrinho.any { (casa.conferencias[it.cardapioId]?.pode ?: Confirmacao.NAO) != Confirmacao.NAO }
