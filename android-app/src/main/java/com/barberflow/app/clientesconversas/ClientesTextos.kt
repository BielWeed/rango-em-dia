package com.barberflow.app.clientesconversas

import com.barberflow.app.adega.data.PedidosAoApagar
import com.barberflow.app.adega.data.PedidosAoSeparar
import com.barberflow.app.adega.data.PedidosFora
import com.barberflow.app.data.ClientEntity

/**
 * TODOS os textos fixos da tela Clientes com conversas, nas palavras da Adega: a pessoa é cliente de PEDIDOS, o "atendente" é a
 * loja, e nenhum texto fala de barbeiro, horário ou agenda. É a fonte única da tela (o desenho do Barber Flow está em
 * docs/design/2026-12-clientes-conversas). O que muda com o dado (nome, hora, contagem) é função; o resto é constante. Hora é
 * sempre "HH:mm", já formatada por quem chama.
 *
 * "Pediu atendimento" NÃO volta sozinho (D1 da Adega, [PEDIDO_VOLTA_SOZINHO] em ConversaEstado): o texto só promete hora quando a
 * dona já respondeu no WhatsApp. Nenhuma tela grava idade nem aviso LGPD: o cliente trazido dos contatos ainda recebe do robô a
 * pergunta do nome (com o aviso) e a da idade, e os textos abaixo não prometem o contrário.
 */
internal object ClientesTextos {
    const val CANCELAR = "Cancelar"

    // ---- Topo: cabeçalho e robô geral (só o estado: a chave é a de Ajustes)
    fun cadastrados(total: Int): String = when (total) {
        0 -> "NENHUM CADASTRADO"
        1 -> "1 CADASTRADO"
        else -> "$total CADASTRADOS"
    }
    const val ROBO_LIGADO = "Robô ligado"
    fun roboLigadoAtendendo(agora: Int): String = if (agora <= 0) ROBO_LIGADO else "Robô ligado · atendendo $agora agora"
    const val ROBO_DESLIGADO = "Robô desligado para todos"
    fun roboPausaDaHora(hora: String): String = "Em pausa por muitas mensagens. Volta sozinho às $hora."
    const val ROBO_CONFERINDO = "Conferindo…"
    const val BOTAO_RESOLVER = "Resolver"
    const val BOTAO_ABRIR_AJUSTES = "Abrir Ajustes"

    // ---- Busca, filtros e atalhos
    const val BUSCA_TODOS = "Buscar por nome ou telefone"
    /** Com letra grande, quando a dica inteira não cabe: uma palavra inteira em vez de "Buscar por nome ou telef…". */
    const val BUSCA_CURTA = "Buscar"
    const val BUSCA_COM_VOCE = "Buscar em Com você"
    const val BUSCA_BLOQUEADOS = "Buscar em Bloqueados"
    const val FILTRO_TODOS = "Todos"
    const val FILTRO_COM_VOCE = "Com você"
    const val FILTRO_BLOQUEADOS = "Bloqueados"

    /** Descrição para leitor de tela: "Com você, 6". Sem número (erro de leitura) é só o nome do filtro. */
    fun filtroDescricao(nome: String, quantos: Int?): String = if (quantos == null) nome else "$nome, $quantos"
    fun resultadosEm(quantos: Int, filtro: String): String =
        if (quantos == 1) "1 resultado em $filtro" else "$quantos resultados em $filtro"
    const val LINK_TRAZER_DOS_CONTATOS = "Trazer dos contatos"
    const val LINK_BLOQUEAR_DOS_CONTATOS = "Bloquear dos contatos"
    const val BOTAO_CADASTRAR_A_MAO = "Cadastrar à mão"
    const val BOTAO_NOVO_CLIENTE = "Novo cliente"
    const val BLOQUEADOS_LEGENDA = "O robô não responde estas pessoas."

    // ---- Pessoas sem cadastro: quem escreveu e não é cliente (30/12/2026: cartão e página próprios, fora da lista de clientes)
    const val SEM_CADASTRO_TITULO = "Pessoas sem cadastro"
    fun escreveramNoWhatsApp(quantos: Int): String =
        if (quantos == 1) "1 escreveu no WhatsApp" else "$quantos escreveram no WhatsApp"
    fun bloquearPessoa(nome: String): String = "$BOTAO_BLOQUEAR $nome"

    /** [quando]: "há 5 min", "ontem", "25 dez", "às 08:40". */
    fun escreveu(quando: String): String = "Escreveu $quando"

    /** Onde a pessoa aparece junto de clientes (Bloqueados) ou sozinha (a ficha dela): ali é preciso dizer. */
    fun semCadastro(texto: String): String = "$texto · sem cadastro"

    // O alto da página: só diz que o robô responde quando ele está mesmo respondendo.
    const val SEM_CADASTRO_RESPONDE =
        "Elas escreveram no WhatsApp e o robô responde normalmente. Se for família ou fornecedor, bloqueie para o robô não responder."
    const val SEM_CADASTRO_RESPONDE_MENOS_COM_VOCE =
        "Elas escreveram no WhatsApp e o robô responde, menos quem está com você. Se for família ou fornecedor, bloqueie para o robô não responder."
    const val SEM_CADASTRO_TODAS_COM_VOCE =
        "Elas escreveram no WhatsApp e estão com você: o robô parou. Se for família ou fornecedor, bloqueie para o robô não responder."
    const val SEM_CADASTRO_DESLIGADO =
        "Elas escreveram no WhatsApp. O robô está desligado e não responde ninguém. Se for família ou fornecedor, bloqueie para ele não responder quando você ligar."
    const val SEM_CADASTRO_PARADO =
        "Elas escreveram no WhatsApp. O robô não está respondendo: veja o motivo no topo de Clientes. Se for família ou fornecedor, bloqueie para ele não responder quando voltar."
    const val SEM_CADASTRO_CONFERINDO =
        "Elas escreveram no WhatsApp. O app ainda está vendo se o robô pode responder. Se for família ou fornecedor, bloqueie para o robô não responder."
    const val SEM_CADASTRO_NAO_CONFERIDO =
        "Elas escreveram no WhatsApp. Se for família ou fornecedor, bloqueie para o robô não responder."
    const val SEM_CADASTRO_VAZIO_TITULO = "Ninguém sem cadastro"
    const val SEM_CADASTRO_VAZIO_TEXTO = "Quem escrever no WhatsApp e ainda não for cliente aparece aqui."

    // ---- Origem e datas da linha do cliente
    const val ORIGEM_MANUAL = "Cadastrado por você"
    const val ORIGEM_ROBO = "Cadastrado pelo robô"
    const val ORIGEM_CONTATOS = "Trazido dos contatos"
    const val AINDA_NAO_PEDIU = "Ainda não pediu"
    fun ultimoPedido(data: String): String = "Último pedido $data"

    /** A data do último pedido, à direita do nome na lista: "Pedido 28 nov". */
    fun pedido(data: String): String = "Pedido $data"

    /** A data solta numa linha própria, dita por extenso: [quando] é "09:06", "Ontem" ou "28 nov". */
    fun ultimaMensagem(quando: String): String = when {
        quando.equals("ontem", ignoreCase = true) -> "Última mensagem ontem"
        ':' in quando -> "Última mensagem às $quando"
        else -> "Última mensagem em $quando"
    }

    // ---- Telas vazias e erro (01e, 02c, 03b, 02d)
    const val VAZIO_TODOS_TITULO = "Nenhum cliente ainda"
    const val VAZIO_TODOS_TEXTO = "Traga os clientes dos contatos do celular. Quem escrever no WhatsApp, o robô cadastra sozinho."
    /** Aviso na tela vazia para tirar família, fornecedor e motoboy do robô antes de ter o primeiro cliente. */
    const val VAZIO_TODOS_BLOQUEAR_TEXTO = "Família, fornecedor e motoboy: bloqueie, e o robô não responde."
    // Com o cartão "Pessoas sem cadastro" logo acima, dizer que o robô cadastra quem escreve pareceria mentira.
    const val VAZIO_TODOS_TEXTO_COM_SEM_CADASTRO = "Traga os clientes dos contatos do celular ou cadastre à mão."
    const val VAZIO_COM_VOCE_TITULO = "Ninguém esperando você"
    const val VAZIO_COM_VOCE_TEXTO = "O robô está cuidando de todas as conversas."
    // Robô desligado, pausado ou sem um passo feito: "o robô está cuidando" seria mentira.
    const val VAZIO_COM_VOCE_TEXTO_ROBO_PARADO = "Nenhuma conversa pediu você. Com o robô parado, ninguém recebe resposta dele."
    // Sem saber ainda se ele responde (o estado não foi lido): só o que os dados mostram.
    const val VAZIO_COM_VOCE_TEXTO_CONFERINDO = "Nenhuma conversa pediu você."
    const val VAZIO_BLOQUEADOS_TITULO = "Ninguém bloqueado"
    const val VAZIO_BLOQUEADOS_TEXTO =
        "Bloqueie quem não é cliente, como fornecedor ou família. O robô não responde essas pessoas."
    const val ERRO_TITULO = "Não deu para carregar agora"
    const val ERRO_TEXTO = "Nada foi apagado. Seus clientes continuam guardados."
    const val ERRO_TENTAR_DE_NOVO = "Tentar de novo"
    const val ERRO_TENTANDO = "Tentando…"

    // ---- Selos e linhas de estado (lista, telas 01 a 03)
    const val COM_VOCE = "Com você"
    const val PEDIU_ATENDIMENTO = "Pediu atendimento"
    const val DUAS_CONVERSAS = "2 conversas neste cliente"
    const val VOCE_CORRIGIU = "Você corrigiu a conversa"
    const val VOCE_RESPONDEU = "Você respondeu"
    const val ROBO_NAO_ENTENDEU = "O robô não entendeu"
    const val BLOQUEADO = "Bloqueado"
    fun comVoceVolta(hora: String): String = "Com você · volta $hora"
    fun voltaSozinho(hora: String): String = "Volta sozinho às $hora"
    const val SO_VOLTA_QUANDO_DEVOLVER = "Só volta quando você devolver"
    /** Pediu atendimento e ninguém respondeu: além de "Devolver", o robô volta se ele escrever de novo depois de 3 horas. */
    const val ESPERA_VOCE = "Espera você responder"
    const val RESOLVA_EM_CORRIGIR = "Resolva em Corrigir"

    /** Segunda linha com o robô desligado para todos (04e). [nome] é o primeiro nome. */
    fun quandoLigarContinuaAte(nome: String, hora: String, quando: String = QUANDO_LIGAR): String = "$quando, $nome continua com você até $hora"
    fun quandoLigarContinuaAteDevolver(nome: String, quando: String = QUANDO_LIGAR): String = "$quando, $nome continua com você até você devolver"
    fun quandoLigarJaVolta(nome: String, quando: String = QUANDO_LIGAR): String = "$quando, $nome já volta ao robô"
    fun quandoLigarPediuAtendimento(nome: String): String = "$nome pediu atendimento e espera você."
    fun quandoLigarDuasConversas(nome: String, quando: String = QUANDO_LIGAR): String =
        "$quando, $nome não recebe resposta até você resolver as 2 conversas em Corrigir"
    const val QUANDO_LIGAR = "Quando ligar"
    // Falta um passo: ele não foi desligado, então não é "ligar".
    const val QUANDO_VOLTAR = "Quando o robô voltar"
    fun conversaNaoConferida(nome: String): String = "Não deu para conferir a conversa de $nome agora"

    // ---- Detalhe da pessoa (04 a 06c)
    const val SECAO_ROBO = "ROBÔ PARA ESTA PESSOA"
    const val SECAO_WHATSAPP = "NO WHATSAPP"
    const val BOTAO_EDITAR = "Editar"
    const val BOTAO_DEVOLVER = "Devolver ao robô"
    const val BOTAO_BLOQUEAR = "Bloquear"
    const val BOTAO_DESBLOQUEAR = "Desbloquear"
    const val BOTAO_JA_TENHO = "É um cliente que já tenho"

    const val STATUS_COM_VOCE_TITULO = "Com você — robô pausado"
    fun statusComVoceTexto(hora: String): String = "Você respondeu no WhatsApp, então o robô parou. Ele volta sozinho às $hora."
    fun statusComVoceNaoClienteTexto(hora: String): String = "Você respondeu no WhatsApp. O robô volta sozinho às $hora."
    /** Conversa que você ligou ou corrigiu (`pausedAt = 0`): o desenho só mostra o caso "você respondeu", este é o irmão dele. */
    const val STATUS_COM_VOCE_SEM_PRAZO_TEXTO = "Você assumiu esta conversa, então o robô parou. Só volta quando você devolver."

    /** [hora] nula: a pausa do anti-laço não tem hora. */
    fun statusNaoEntendeuTexto(hora: String?): String =
        if (hora == null) {
            "O robô não entendeu as últimas mensagens e parou. Só volta quando você devolver."
        } else {
            // Aqui a hora existe nos DOIS casos (o anti-laço sozinho já grava a pausa de 1 h; a dona responder também grava),
            // então o texto não diz quem causou a pausa: só diz o que é verdade nos dois.
            "O robô não entendeu as últimas mensagens e parou. Ele volta sozinho às $hora."
        }
    const val STATUS_PEDIU_TITULO = "Pediu atendimento"

    /**
     * [hora] nula: ninguém respondeu ainda. Com hora: a dona já respondeu no WhatsApp (a hora é a da pausa de 1 h dela).
     * [soADonaDevolve]: o robô errou duas vezes em 24 h com esta pessoa, e escrever de novo não a devolve.
     */
    fun statusPediuTexto(hora: String?, soADonaDevolve: Boolean = false): String =
        if (hora == null && soADonaDevolve) {
            "O robô parou e espera você. $SO_VOLTA_QUANDO_DEVOLVER."
        } else if (hora == null) {
            "O robô parou e espera você. Volta quando você devolver, ou se o cliente escrever de novo depois de 3 horas."
        } else {
            "Você respondeu no WhatsApp. O robô volta sozinho às $hora."
        }
    const val STATUS_RESPONDE_TITULO = "Respondendo"
    const val STATUS_RESPONDE_TEXTO = "O robô responde esta pessoa sozinho."
    const val STATUS_RESPONDE_NOVO_TEXTO = "Na próxima mensagem, o robô pergunta o nome e cadastra."
    const val STATUS_NAO_CONFERIDO_TITULO = "Não deu para conferir agora"
    const val STATUS_NAO_CONFERIDO_TEXTO = "Nada foi apagado. Toque em \"Tentar de novo\" na tela Clientes."
    const val STATUS_AINDA_NAO_TITULO = "Ainda não escreveu"
    const val STATUS_AINDA_NAO_TEXTO = "O robô responde quando ele escrever pela primeira vez."
    const val STATUS_AINDA_NAO_PARADO_TEXTO = "Com o robô parado, ninguém recebe resposta dele."
    const val STATUS_BLOQUEADO_TITULO = "Bloqueado"
    const val STATUS_BLOQUEADO_TEXTO =
        "O robô não responde esta pessoa. Se desbloquear, ele volta a responder na próxima mensagem."

    const val STATUS_BLOQUEADO_PARADO_TEXTO =
        "O robô não responde esta pessoa. Se desbloquear, ele responde quando voltar a funcionar."

    /** Com 2+ conversas bloqueadas, desbloquear traz todas de volta e o robô não responde até o dono corrigir (D2). */
    fun statusBloqueadoTexto(conversas: Int, roboParado: Boolean = false): String =
        if (conversas < 2) {
            if (roboParado) STATUS_BLOQUEADO_PARADO_TEXTO else STATUS_BLOQUEADO_TEXTO
        } else {
            "Se desbloquear, as $conversas conversas voltam e você indica qual é dele em Corrigir; até lá o robô não responde."
        }

    /** Desbloquear quem também tem uma conversa ativa: o robô para nela até o dono corrigir. */
    fun desbloquearTitulo(nome: String): String = "Desbloquear $nome?"
    const val DESBLOQUEAR_AVISO =
        "Esta pessoa tem outra conversa ativa. Ao desbloquear, o robô vai parar de responder até você indicar em Corrigir qual conversa é dele."
    // Falta um passo (ativação, permissão, conexão): ele não foi desligado, mas não responde ninguém.
    const val STATUS_PARADO_TITULO = "O robô não está respondendo"
    const val STATUS_PARADO_TEXTO = "Veja o motivo no topo de Clientes."
    const val STATUS_CONFERINDO_TITULO = "Conferindo o robô…"
    const val STATUS_CONFERINDO_TEXTO = "O app ainda está vendo se ele pode responder."
    const val STATUS_DESLIGADO_TEXTO = "Ligue no topo de Clientes. Enquanto estiver desligado, ninguém recebe resposta."
    const val STATUS_DUAS_TEXTO =
        "Para ninguém ver os pedidos de outra pessoa, o robô parou nas duas. Toque em Corrigir na conversa que não é dele."

    fun apareceComo(nome: String): String = "Aparece como “$nome”"
    const val CORRIGIR = "Corrigir"
    const val NOME_NO_APP = "Nome no app"
    const val NOME_NO_WHATSAPP = "Nome no WhatsApp"
    const val RECONHECE_PELO_NOME =
        "O robô reconhece pelo nome dos contatos do celular. Mudou o nome de alguém nos contatos? Abra Clientes uma vez para o robô aprender o nome novo."

    /** Bloquear de quem nunca escreveu é por NOME (o robô só vê o nome no WhatsApp): com nome repetido bloquearia os dois. */
    const val DICA_NOME_REPETIDO = "Mude um dos nomes nos contatos para escolher Bloquear"

    /** D9: cliente cadastrado à mão que nunca escreveu não tem Bloquear (o robô não sabe o nome dele no WhatsApp). */
    const val DICA_SEM_CONVERSA = "Quando ele escrever, você pode bloquear aqui"

    // ---- Corrigir conversa (06b)
    const val CORRIGIR_TITULO = "Corrigir conversa"
    fun corrigirIntro(nome: String): String =
        "$nome tem 2 conversas no WhatsApp. Para ninguém ver os pedidos de outra pessoa, o robô parou nas duas."
    fun corrigirEstaConversa(nomeNoWhatsApp: String): String = "ESTA CONVERSA APARECE COMO “${nomeNoWhatsApp.uppercase()}”"
    const val OUTRO_CLIENTE = "É outro cliente"
    const val OUTRO_CLIENTE_SUB = "Escolher o cliente certo"
    const val SEPARAR = "Separar"
    fun separarDe(nome: String): String = "Separar de $nome"
    const val SEPARAR_SUB = "O robô pergunta o nome de novo"

    // ---- É outro cliente / É um cliente que já tenho (a lista para escolher, na mesma folha)
    const val ESCOLHER_CLIENTE_TEXTO = "Escolha qual cliente cadastrado corresponde a esta conversa."
    /** O que a troca faz com os pedidos da conversa, dito antes de confirmar. Sem pedido, nada. */
    internal fun pedidosDaTroca(troca: PedidosDaTroca, dono: String, alvo: ClientEntity): String? {
        val frases = mutableListOf<String>()
        val n = troca.passam.size
        if (n > 0) {
            val de = troca.passam.map { it.nome.trim() }.distinct().singleOrNull()?.takeIf { it.isNotEmpty() }?.let { "de $it nesta conversa" } ?: "desta conversa"
            val verbo = if (troca.passam.all { it.origem == alvo.id }) (if (n == 1) "volta" else "voltam") else (if (n == 1) "passa" else "passam")
            frases += (if (n == 1) "O pedido" else "Os $n pedidos") + " $de $verbo para ${alvo.name}."
        }
        val ficam = troca.ficam
        if (ficam > 0) {
            val outro = n > 0
            frases += if (ficam == 1) {
                "O " + (if (outro) "outro " else "") + "pedido " + (if (troca.ficamAbertos == 1) "em andamento " else "") + "feito por esta conversa continua com $dono."
            } else {
                "Os " + (if (outro) "outros " else "") + "$ficam pedidos feitos por esta conversa continuam com $dono" +
                    (if (troca.ficamAbertos > 0) ", inclusive ${troca.ficamAbertos} em andamento." else ".")
            }
        }
        return frases.joinToString(" ").ifEmpty { null }
    }
    /** O que separar faz com os pedidos que tinham vindo de outro cadastro. Nulo: nenhum veio, e vale o texto de sempre. */
    internal fun pedidosAoSeparar(s: PedidosAoSeparar, dono: String): String? {
        val presos = s.presos.size
        if (s.voltam.isEmpty() && presos == 0) return null
        val frases = s.voltam.mapTo(mutableListOf()) { (_, nome, pedidos) ->
            if (pedidos.size == 1) "O pedido de $nome volta para $nome." else "Os ${pedidos.size} pedidos de $nome voltam para $nome."
        }
        if (presos > 0) {
            val de = s.nomeDosPresos?.takeIf { it.isNotEmpty() }?.let { "de $it" } ?: "de outros cadastros"
            frases += if (presos == 1) "O pedido $de continua com $dono, porque o cadastro de onde veio não existe mais."
                else "Os $presos pedidos $de continuam com $dono, porque o cadastro de onde vieram não existe mais."
        }
        if (s.outros == 1) frases += "O outro continua com $dono."
        if (s.outros > 1) frases += "Os outros continuam com $dono."
        return frases.joinToString(" ")
    }
    const val PEDIDOS_MUDARAM = "Os pedidos desta conversa mudaram agora. Confira e confirme de novo."
    const val CONFIRMAR = "Confirmar"
    const val VOLTAR = "Voltar"

    // ---- O que as ações dizem no topo da tela (os mesmos textos do painel antigo)
    const val DEVOLVIDA = "Conversa devolvida ao robô."
    const val DEVOLVER_FALHOU = "Não foi possível devolver ao robô."
    const val DESBLOQUEADA = "Conversa desbloqueada."
    const val DESBLOQUEADA_COM_MARCADOR =
        "Conversa desbloqueada. Ainda há outro bloqueio em Bloqueados: se for a mesma pessoa, desbloqueie lá também."
    const val CONVERSA_NAO_ENCONTRADA = "Conversa não encontrada."
    const val CLIENTE_ATUALIZADO = "Cliente da conversa atualizado."
    const val TROCAR_FALHOU = "Não foi possível trocar o cliente."
    const val CONVERSA_SEPARADA = "Conversa separada do cliente."
    const val SEPARAR_FALHOU = "Não foi possível separar do cliente."
    const val CLIENTE_SALVO = "Cliente salvo."
    const val CLIENTE_REMOVIDO = "Cliente removido."

    // ---- Editar e remover cliente (04g a 04i)
    const val EDITAR_TITULO = "Editar cliente"
    const val ADICIONAR_CLIENTE = "Adicionar cliente"
    const val TELEFONE_EXEMPLO = "(34) 99999-9999"
    const val INFORME_NOME = "Informe o nome do cliente."
    const val USAR_ESSE_CLIENTE = "Usar esse cliente"
    const val SALVAR_MESMO_ASSIM = "Salvar mesmo assim"
    const val CAMPO_NOME = "Nome"
    const val CAMPO_TELEFONE = "Telefone"
    const val SEM_TELEFONE = "Sem telefone"
    fun noWhatsAppApareceComo(nome: String): String =
        "No WhatsApp aparece como “$nome”. Mudar o nome aqui não muda isso: o robô continua reconhecendo."
    const val SALVAR_CLIENTE = "Salvar cliente"
    const val REMOVER_CLIENTE = "Remover cliente"
    const val REMOVER_AVISO = "Só dá para remover quem nunca fez pedido."
    fun removerTitulo(nome: String): String = "Remover $nome?"
    private const val REMOVER_MENSAGEM =
        "Ele sai de Clientes. Se escrever de novo, volta a aparecer em “Pessoas sem cadastro” e o robô pergunta o nome."

    /** Remover não desbloqueia: com conversa bloqueada, prometer que o robô pergunta o nome seria falso. */
    fun removerMensagem(temBloqueada: Boolean, temAtiva: Boolean): String = when {
        !temBloqueada -> REMOVER_MENSAGEM
        !temAtiva -> "Ele sai de Clientes, mas continua bloqueado: o robô não responde."
        else -> "Ele sai de Clientes. A conversa bloqueada continua bloqueada; na outra, o robô volta a perguntar o nome."
    }
    /** Os pedidos dele que estão com outro cliente: sem o cadastro, não há mais para onde voltarem. */
    internal fun removerPedidosFora(fora: PedidosFora): String? {
        val n = fora.pedidos.size
        if (n == 0) return null
        val com = fora.donos.singleOrNull()?.nome?.trim()?.ifEmpty { "outro cliente" } ?: "outros clientes"
        return if (n == 1) "O pedido que hoje está com $com fica lá de vez." else "Os $n pedidos que hoje estão com $com ficam lá de vez."
    }
    const val REMOVER_CONFIRMAR = "Remover"
    const val REMOVER_NAO_CONFERIDO = "Não deu para conferir os pedidos agora. Tente de novo."

    /** Qualquer pedido (em andamento, entregue ou cancelado) impede: a linha continua no banco e o histórico precisa de dono. */
    const val REMOVER_RECUSADO_PEDIDOS = "Tem pedidos. Não dá para remover."

    /** O cliente sumiu enquanto a folha estava aberta (outra tela removeu ou a dona apagou os dados). */
    const val CLIENTE_APAGADO = "Este cliente foi apagado. Feche e confira a lista."

    // ---- Resumo do cadastro e "Apagar dados" (LGPD; a Adega já tinha, e fica na folha de editar)
    fun enderecoSalvo(endereco: String): String = "Endereço salvo: $endereco"
    const val SELO_18_CONFIRMADO = "18+ confirmado"
    const val APAGAR_DADOS = "Apagar dados"
    fun apagarDadosTitulo(nome: String): String = if (nome.isNotBlank()) "Apagar dados de ${nome.trim()}?" else "Apagar dados deste cliente?"
    const val APAGAR_DADOS_MENSAGEM =
        "Nome, telefone e endereço somem do cadastro. Os pedidos ficam no histórico sem identificar a pessoa, e o número não volta a ser reconhecido. Se houver pedido em andamento, a entrega segue e os dados somem ao finalizar."
    /** Os pedidos dele que hoje estão com outro cliente e vão junto. [podeRemover]: só manda para "Remover cliente" se o botão existe. */
    internal fun apagarDadosPedidosFora(fora: PedidosFora, nome: String, podeRemover: Boolean): String? {
        val n = fora.pedidos.size
        if (n == 0) return null
        val dono = fora.donos.singleOrNull()?.nome?.trim()
        val com = dono?.ifEmpty { "outro cliente" } ?: "outros clientes"
        val inclui = if (n == 1) {
            "Inclui 1 pedido que hoje está com $com" + if (fora.abertos == 1) ", em andamento." else "."
        } else {
            "Inclui $n pedidos que hoje estão com $com" + if (fora.abertos > 0) ", ${fora.abertos} em andamento." else "."
        }
        val se = if (nome.isEmpty() || dono?.isEmpty() == true) "Se é a mesma pessoa" else "Se $nome e ${dono ?: "um deles"} são a mesma pessoa"
        return "$inclui $se, " + if (podeRemover) "use $REMOVER_CLIENTE." else "não apague."
    }
    /** Os pedidos que vieram de outro cliente e vão junto. Só manda separar se dá para separar dali. */
    internal fun apagarDadosPedidosDeOutros(p: PedidosAoApagar): String? {
        val n = p.deOutros.pedidos.size
        if (n == 0) return null
        val varios = p.deOutros.donos.size > 1
        val nome = p.deOutros.donos.singleOrNull()?.nome?.trim().orEmpty()
        val de = nome.ifEmpty { if (varios) "outros clientes" else "outro cliente" }
        val abertos = p.deOutros.abertos
        val inclui = if (n == 1) "Inclui 1 pedido de $de" + (if (abertos == 1) ", em andamento." else ".") else "Inclui $n pedidos de $de" + if (abertos > 0) ", $abertos em andamento." else "."
        val se = if (varios) "Se algum é de outra pessoa" else if (nome.isEmpty()) "Se é de outra pessoa" else "Se $nome é outra pessoa"
        val separe = if (p.desbloquear) "desbloqueie e separe" else "separe"
        val caminho = when (p.separar) {
            0 -> "não apague."
            1 -> "$separe a conversa antes."
            else -> "$separe as conversas antes."
        }
        return "$inclui $se, $caminho"
    }
    const val APAGAR_PEDIDOS_MUDARAM = "Os pedidos deste cliente mudaram agora. Confira e confirme de novo."
    fun apagarDadosMensagem(bloqueadoAntes: Boolean, pedidos: List<String> = emptyList()): String =
        APAGAR_DADOS_MENSAGEM + pedidos.joinToString("") { " $it" } + if (bloqueadoAntes) " O bloqueio também sai: se ela escrever de um número novo, o robô responde." else ""
    const val APAGAR_DADOS_CONFIRMAR = "Confirmar exclusão"
    const val DADOS_APAGADOS = "Dados do cliente apagados."
    const val DADOS_APAGADOS_PEDIDO_ABERTO = "Dados apagados. O pedido em andamento segue até finalizar."
    const val DADOS_JA_APAGADOS = "Os dados desse cliente já estavam apagados."

    // ---- Faixa depois de bloquear (03d)
    fun bloqueadoAviso(nome: String): String = "$nome bloqueado."
    fun bloqueadoSemDesfazerAviso(nome: String): String =
        "$nome bloqueado. Para desbloquear, toque nessa pessoa em Clientes › Bloqueados."
    fun bloqueadoAntes(nome: String): String = "$nome bloqueado. O robô não vai responder quando ele escrever."
    const val DESFAZER = "Desfazer"

    // ---- Tela Clientes: busca, cartão "Esperando atendimento" e faixa Desfazer
    const val DESCRICAO_BUSCA = "Buscar cliente por nome ou telefone"
    const val LIMPAR_BUSCA = "Limpar busca"
    const val SEM_RESULTADO_TITULO = "Nenhum cliente encontrado"
    const val SEM_RESULTADO_TEXTO = "Tente buscar por outro nome ou número de telefone."
    fun esperandoTitulo(quantos: Int): String = "Esperando atendimento ($quantos)"
    const val ESPERANDO_AJUDA = "Pediram para falar com a casa. Enquanto você não devolver, o robô só avisa o cliente que a casa vai responder."
    const val ESPERANDO_JA_NAO = "Essa conversa já não está esperando atendimento."
    const val AGUARDE_COPIA = "Espere a cópia ou o apagamento de dados terminar e tente de novo."
    const val BLOQUEIO_DESFEITO = "Bloqueio desfeito."
    const val DESFAZER_RECUSADO = "Não deu para desfazer: a conversa mudou nesse meio tempo. Se quiser, desbloqueie pela pessoa."
}
