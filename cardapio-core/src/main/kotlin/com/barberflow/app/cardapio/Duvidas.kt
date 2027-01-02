package com.barberflow.app.cardapio

import java.time.LocalDate

/** Uma opção do menu pedida em palavras. Montar o pedido continua sendo por número: isto só abre a porta certa. */
enum class EmPalavras { PEDIR, REPETIR, PESSOA, RECADO }

private const val BAIRROS_NA_RESPOSTA = 8
internal val PEDIR_CLARO = Regex("\\b(cardapio|(fazer|faco) (um |o |meu )?(outro |novo )?pedido|(quero|queria) (um )?(outro|novo) pedido|(quero|queria|gostaria de|posso|vou|vim) (pedir|comprar))\\b")
private val PEDIR_TALVEZ = Regex("\\b(quero|queria|gostaria|pedir|pedido|comprar|encomendar|tem|vendem?|preco|precos|valor|valores|quanto|qual|quais|sabores|fome|manda|me ve|vou querer)\\b")
private val MUDANCA = Regex("\\b(tir(a|ar|arem|em|e)|troc(a|ar|arem|quem|que)|mud(a|ar|arem|em|e)|alter(a|ar|arem|em|e)|sem)\\b")
/** Correção de número ou endereço passado no pedido: "errei o número, é 125", "o endereço certo é Rua Nova, 45". */
private val CORRECAO = Regex("\\b(err(ei|amos) (o |a |no |na |meu |minha )?(numero|endereco|rua|casa|bairro|bloco|ap\\w*|cep|complemento|referencia)|endereco (certo|errado|novo))\\b")
private val ACRESCENTA = Regex("\\b(esqueci|esquecemos|acrescent\\w*|adicion\\w*|incluir|inclua|coloc\\w*|poe|bota|junta)\\b")
/** "Quero pedir pra tirar a cebola" é do pedido que já existe, e não outro. */
private val PEDE_PARA = Regex(
    "\\b(quero|queria|gostaria de|posso|vou|vim) pedir (pra|para|que) (voces |vcs )?(tir|troc|mud|alter|coloc|retir|acrescent|adicion|inclu|deix|entreg)\\w*",
)
private val RETIRAR_ALGO = Regex("\\bretirar? (a|o|as|os) ([a-z]+)")
/** Sem o artigo, só ingrediente conhecido é tirar da comida: "retirar hoje" e "retirar aí" continuam sendo buscar. */
private val RETIRAR_SOLTO = Regex("\\bretirar? ([a-z]+)")
private val LOGO_DEPOIS = Regex("^ ([a-z]+)")
internal val INGREDIENTES = (
    "cebola tomate alface picles pimenta maionese queijo bacon azeitona milho ervilha molho salada feijao arroz farofa ovo alho pepino cenoura " +
        "beterraba couve ketchup mostarda catupiry cheddar presunto coentro salsinha cebolinha oregano vinagrete batata"
    ).split(' ').toSet()
private val O_PEDIDO = setOf(
    "pedido", "encomenda", "comida", "compra", "lanche", "marmita", "quentinha", "pizza", "almoco", "janta", "jantar", "produtos", "coisas", "meu", "minha",
    "partir", "noite", "tarde", "que", "quanto", // "retirar a partir das 19h", "retirar à noite"
)
/** Quem fala que vai buscar. Pede o "vou/posso/prefiro" ou a primeira pessoa: "tem taxa pra retirar?" e "quero 2 pra buscar" não entram. */
private val VAI_BUSCAR = listOf(
    Regex("\\b(vou|vamos|irei|vai|posso|pode|podemos|consigo|conseguimos|prefiro|preferimos|quero|queria|gostaria|da|tem como|to|tou|estou)" +
        "( (de|pra|para|eu|ja|mais|mesmo|mesma|ai|aqui|la|poder|conseguir|querer|ser|ter como|ter que|ir|indo|passar|dar uma passada|dar um pulo|dar|na loja|na casa|no local|no balcao))*" +
        " (buscar|busco|retirar|retiro|retirada)\\b"),
    // "Pegar" sozinho é item ("posso pegar um refri?"): só com o ir ou o passar junto.
    Regex("\\b(passo|passar|passando|passamos|ir|indo|chegando|vou ai|vou la|dar uma passada|dar um pulo)( (ai|aqui|la|na loja|na casa|no local|no balcao|ja|mesmo))*( (pra|para))? (pegar|pego|buscar|retirar)\\b"),
    Regex("\\b(eu (mesmo |mesma )?(ai )?(busco|retiro|pego)|(busco|retiro) (ai|la|na loja|na casa|no local|no balcao)|(e|eh) (pra|para) (retirar|retirada|buscar)|(vou pegar|pego) (ai|na loja|no local|no balcao)|" +
        "mandar (alguem|(um|o) (motoboy|uber)|(o |a )?(meu|minha) \\w+) (ai )?(buscar|retirar|pegar))\\b"),
)
private val PEDE_ENTREGA = listOf(
    Regex("\\b(pode|podem|poderia|poderiam|podia|da pra|da para|tem como|tem jeito de|consegue|conseguem|quero que|queria que|prefiro que|gostaria que)" +
        "( (voces|vcs|voce|vc))?( me)?( mandar)?( me)?( ser)? (entregar|entreguem|entregue|entrega)\\b"),
    Regex("\\b(mand(a|ar|em|e) (me )?(entregar|entrega)|(prefiro|quero|queria|querer|melhor|pode ser|vai ser)( (a|por|pra|para))? (entrega|entregar)|" +
        "(quero|queria|prefiro|posso) receber( o pedido)? (em casa|aqui)|" +
        "mand(a|ar|em|e) (o |um |pelo )?(motoboy|entregador)(?! (ai )?(buscar|retirar|pegar)))\\b"),
    Regex("\\b(traz|trazer|traga|tragam|leva|levar|leve|levem|manda|mandar|mandem)( (o|a))?( (meu|minha))?( (pedido|comida|marmita|encomenda|lanche|pizza))?" +
        "( (pra|para))? (ca|aqui|em casa|la em casa|na minha casa|a minha casa|minha casa|no meu trabalho|no meu servico|no meu endereco)\\b"),
    Regex("\\b((entrega|entregar)( o( meu)? pedido)?( aqui)? (em|na minha) casa|(traz|trazer|traga|manda|mandar|mandem) (pra|para) casa)\\b"),
)
private val DISPENSA_ENTREGA = Regex("\\bnao (precisa|precisam)( mais)? (me )?(entregar|entrega|trazer)\\b")
/** "Onde posso retirar?" e "quanto é pra mandar entregar?" são dúvidas, e não mudança. Vale só dentro da mesma frase. */
private val PERGUNTA_ANTES = Regex("\\b(a?onde|taxas?|frete|quanto|valor|preco)\\b[^.,!?;]*$")
/**
 * O "não" e as palavras até o verbo: em "não tem como ir buscar", ele nega também o "ir buscar". O "vou" só conta colado no "não":
 * em "não tem jeito vou buscar aí", ele começa outra ideia.
 */
private val NAO_ANTES = Regex("\\bnao ((eu|mais) )*(vou )?((eu|mais|posso|consigo|quero|pode|da|tem|como|jeito|de|pra|para|poder|conseguir|ter|que|ir) )*$")
private val NAO_COLADO = Regex("nao ((eu|mais) )*")
/** "Não pode entregar?" continua sendo um pedido; "não vou buscar" é o contrário de buscar. */
private val PERGUNTA_COM_NAO = Regex("^(da|tem|pode|podem|podia|poderia|poderiam|consegue|conseguem)\\b")
/** O que vem depois do verbo: "buscar o troco" e "manda aqui a chave" não são o pedido. */
private val OBJETO = Regex("^ ((o|a|os|as|um|uma) ((meu|minha|meus|minhas) )?|(meu|minha|meus|minhas) )([a-z]+)")
private val VERBO_DE_PEDIR = Regex(
    "\\b(quero|queria|gostaria de|vou querer|me ve|manda|mandem|pedir|comprar|encomendar)\\b" +
        "(?! (que )?(eu )?((ir|passar) )?(buscar|retirar|pegar|entregar|entrega|entregue|entreguem|a |o |as |os |meu |minha ))",
)
/** "2 marmitas" é pedido novo; "as 2 marmitas" é o que já foi pedido. */
private val QUANTAS_DE = Regex("\\b(?:([ao]s?|meus?|minhas?) )?(\\d+|uma?|dois|duas|tres|meia) ([a-z-]+)")
private const val QUANTIDADE_ANTES = "(?:\\b([ao]s?|meus?|minhas?|ess[ea]s?|est[ea]s?|aquel[ea]s?) )?\\b(?:\\d{1,3}(?: ?x)?|uma?|dois|duas|tres|quatro|cinco|seis|meia|meio) (?:de )?"
/** Palavras que podem acompanhar um "vou buscar" sem trazer outro assunto. */
private val SO_ENFEITE = (
    "oi ola bom boa dia tarde noite ja agora ai aqui la entao ok ta esta por favor pf pfv o a meu minha pedido comida marmita quentinha lanche pizza " +
        "na no loja casa local balcao daqui pouco em meia hora as que horas e eu mesmo blz beleza obrigado obrigada vou vai ir pode posso pra para " +
        "retirar retirada buscar sim pronto ficou fica min minutos um uma mais os marmitas quentinhas pizzas pedidos"
    ).split(' ').toSet()
private val NAO_E_PALAVRA = Regex("[^a-z0-9]+")
private val NUMERO_OU_HORA = Regex("\\d+(h\\d*|hs|min)?")
private val PRAZO = Regex("\\b(quanto tempo|demora\\w*)\\b")
private val FALA_DE_ENTREGA = Regex("\\b(taxas?|frete|entreg\\w+|bairros?|(pedido|valor) minimo)\\b")
private val FALA_DE_BUSCAR = Regex("\\b(retira\\w*|buscar)\\b")
private val PERGUNTA_ONDE = Regex("\\b(a?onde|endereco)\\b")
private val MANDA = Regex("\\b(manda|mandar|mandem|leva|levar|levem|traz|traga|tragam)\\b")
/** "Leva troco pra 100", "vou pagar no cartão": é um aviso, e não a pergunta "vocês aceitam cartão?". */
private val AVISA_PAGAMENTO = Regex("\\b(lev(a|ar|em|e)|traz|tragam?|mand(a|ar|em)) .*\\b(troco|maquininha|maquina)\\b|\\btroco (pra|para)\\b|\\bvou (querer )?pagar\\b|\\bvai ser (no|em|com)\\b|\\bpago (no|em|com)\\b")
private val PERGUNTA_PAGAMENTO = Regex("\\b(aceita\\w*|tem|posso|qual|quais|como|da (pra|para)|precisa)\\b")
private val SO_PERGUNTA = Regex("\\besquec\\w+ (de )?(perguntar|saber)\\b")
/** O que se diz a quem entrega. "Entrega na portaria" não é pergunta de taxa. */
private val AO_ENTREGAR = Regex("\\b(portaria|porteir[oa]|campainha|interfone|portao)\\b")
private val PEDE_REPETIR = Regex("\\b(repet\\w*|de sempre|o mesmo|a mesma|igual (a|o|ao) (ultim[ao]|outr[ao]))\\b")
/** "Pode repetir?", "quero o mesmo?": pede o último de novo mesmo dito como pergunta. */
private val PEDE_PARA_REPETIR = Regex(
    "\\b(repet(ir|ita)|repete (o|meu|esse|pra|para)|(quero|queria|gostaria de|manda|mandem|mandar|me ve|vou querer|pode|pode ser|da (pra|para)|tem como|faz|fazer) (o |a )?(mesm[oa]|de sempre))\\b",
)
/** "O preço é o mesmo", "é a mesma massa", "vcs repetem a mistura": compara, e não pede o último pedido de novo. */
private val SO_COMPARA = Regex(
    "\\b(precos?|valor(es)?|taxa|frete|tamanho|mistura|massa|cardapio|menu|sabor(es)?|recheio|molho|borda|tempero|salada|marmita|comida|pizza|horario|endereco|chave|numero|entregador|" +
        "pagamento|pix|troco|rua|bairro|telefone|local|lugar|motoboy|dono) (\\w+ ){0,2}(e|eh|continua\\w*|segue|ta|esta|sao) (o |a |os |as )?mesm[oa]s?\\b" +
        "|\\b(e|eh) (o |a )?mesm[oa] (preco|valor|taxa|tamanho|massa|mistura|cardapio|menu|sabor|recheio)\\b" +
        "|\\brepetem\\b|\\b(mistura|cardapio|menu|comida) (\\w+ )?repete\\b" +
        // "<algo> é o mesmo", no começo da frase: "a carne é a mesma de ontem". "O pedido é o mesmo" e "almoço é o mesmo de sempre" pedem.
        "|(^|[.?!] )((o|a|os|as) )?(?!(pedido|mim|oi|ola|hoje|hj|meu|minha|obrigad[oa])\\b)[a-z]+ " +
        "(e|eh|continua\\w*|segue|ta|esta|sao|foi|era|fica) (o |a |os |as )?mesm[oa]s?\\b(?! de sempre\\b)",
)
/** "O mesmo endereço" é o que não é pedido: sai da frase antes de procurar o "o mesmo" que repete. */
private val MESMA_OUTRA_COISA = Regex(
    "\\bmesm[oa]s? (endereco|preco|valor|taxa|frete|horario|numero|chave|pix|bairro|lugar|cartao|entregador|motoboy|telefone|contato|rua|local|troco|pagamento)\\b",
)
/** "A mesma mistura nas duas": é do pedido que ele está dizendo, e não o último inteiro. */
private val MESMA_PARTE = Regex("\\bmesm[oa]s? (misturas?|saladas?|bordas?|acompanhamentos?|recheios?|molhos?|sabor(es)?|massas?|tamanhos?)\\b")
private val DO_ULTIMO = Regex("\\b(repet\\w*|de sempre|igual (a|o|ao) ultim[ao]|(do|da) ultim[ao]|ultimo pedido|ultima vez)\\b")
/** "2 marmitas, repete a mistura", "no endereço de sempre": é parte do pedido que ele está dizendo. */
private val REPETE_UMA_PARTE = Regex(
    "\\brepet(e|ir|indo|em) ((a|o|as|os) )?(mesm[oa]s? )?(misturas?|carnes?|proteinas?|guarnicao|saladas?|bordas?|acompanhamentos?|recheios?|molhos?|sabor(es)?|massas?|tamanhos?|frango|bife|peixe|arroz|feijao|bebidas?)\\b" +
        "|\\b((o|a|no|na) )?(mesm[oa]s? )?(endereco|rua|bairro|casa|lugar|local|portaria|trabalho|servico|pagamento|forma|pix|cartao|credito|debito|dinheiro|troco)( (e|eh|o|a))* (mesm[oa] )?de sempre\\b",
)
private val ERA = Regex("\\beram?\\b")
private val ELOGIA = Regex("\\b(delicia|delicios[oa]s?|gostos[oa]s?|otim[oa]s?|maravilh\\w+|perfeit[oa]s?|excelentes?|bo[ma]s?|boas)\\b")
private val PESSOA = Regex("\\b(falar com|atendente|alguem (ai|pode|me)|humano|gerente)\\b")

/** Quem atende, dito pelo cargo. "Dona" só sozinha: "chama a dona Rita" pode ser a vizinha. */
private const val QUEM_ATENDE = "(gerente|dono|responsavel|vendedor|funcionari[oa]|proprietari[oa]|dona(?= (da|do|de|ai|pf\\w*|por favor)\\b|\\s*[,.;!?]|\\W*$))"
/** "Gente" que não seja "a gente" nem "pra gente". */
private const val DE_FALA = "((?<!a )gente|moc[ao]|rapaz|pessoal|povo)"
private const val ALGUEM = "(alguem|(alguma )?pessoa|$DE_FALA)"
/** "Quero moço uma marmita": no meio do pedido é jeito de falar. Depois de "quero", só vale no fim ou com o que vem dele. */
private const val ALGUEM_QUE_EU_QUERO = "(alguem|(alguma )?pessoa|$DE_FALA(?=\\W*$| (ai|pra|para|que|da|do|de verdade)\\b))"
private const val QUERO_FALAR_COM =
    "\\b(quero|qro|queria|preciso|posso|deixa eu|como|da pra|consigo|gostaria de|prefiro|me (poe|coloca|bota))( \\w+){0,2} (falar|conversar|tratar|resolver|trocar uma ideia|tirar (uma |umas |minha )?duvidas?)( direto)? com "
/** O pedido de falar com uma pessoa, com todas as letras: o verbo de chamar e quem atende. */
private val PEDE_GENTE = Regex(
    "\\batendentes?\\b|\\bhumano\\b|$QUERO_FALAR_COM(?!(o |a )?(meu|minha|nosso|nossa)\\b)" +
        "|^\\W*(falar|conversar) com \\w|\\bfala(r)? comigo\\b|\\bfala com (o|a) $QUEM_ATENDE|\\b(falar|conversar|resolver|pedir) (por|pelo) telefone\\b" +
        "|\\b(chama|chamar|chame|passa|passar|transfere|transferir|cade|tem)( (?!nao\\b)\\w+){0,3} $QUEM_ATENDE\\b" +
        "|\\b(chama|chamar|chame)( (a|o|uma?|por|com|de|falar|logo|ai|aqui)){0,3} ($ALGUEM|$QUEM_ATENDE)\\b" +
        "|\\b(cade|quero|qro|queria|preciso|prefiro)( (a|o|uma?|por|com|de|falar|logo|ai|aqui)){0,3} ($ALGUEM_QUE_EU_QUERO|$QUEM_ATENDE)\\b" +
        "|\\b(passa|passar|transfere|transferir)( (pra|para|pro|a|o|uma?|logo|ai)){0,3} ($ALGUEM_QUE_EU_QUERO|atendimento)\\b" +
        "|$QUERO_RECLAMAR",
)
/** Quer resposta de gente, sem dizer com todas as letras. Numa pergunta que o robô sabe responder ("me ajuda, quanto é a entrega?"), vale a resposta. */
private val CHAMA_ATENCAO = Regex(
    "\\brobo\\b|\\bfalando com (uma )?maquina\\b|\\b(vc|voce|isso|isto) (e|eh) (uma )?maquina\\b|\\b(e|eh) (uma )?(gente|pessoa) (ou|de verdade)\\b" +
        "|\\btem (alguem|gente)( (ai|atend\\w+|que atend\\w+|pra (me )?atender|de verdade|online)\\b|\\W*$)|\\bresponde alguem\\b" +
        "|\\balguem (ai|dai|da loja|do restaurante|me (atend|ajud|respond|lig|telefon)\\w*|(pode|poderia|consegue)( me)? (atend|ajud|respond|lig|telefon|fal)\\w*)\\b" +
        "|\\balguem( \\w+){1,2} (pode|poderia|consegue) me (atend|ajud|respond|lig|telefon)\\w*|\\bpreciso de (uma )?ajuda\\b|\\blig(a|ue) (pra|para) mim\\b" +
        "|\\b(posso|prefiro|quero|queria|como|consigo|pra|pra eu|para eu) ligar\\b|\\bnumero eu ligo\\b|\\b(qual|tem|me passa|manda|me da)( \\w+){0,2} telefone\\b" +
        "|\\b(vcs?|voces?|moc[oa]|alguem)( ainda)? (ta|tao|esta|estao) ai\\b",
)
private val ME_LIGA = Regex("\\bme (liga|ligue|ligar|telefona|telefonar|atende|atenda|atender|ajuda|ajude|ajudar|responde|responda)\\b(?! a escolher\\b)")
/** "Me liga quando chegar" depois, e "se não achar a casa, me liga" antes: a hora de ligar é a da entrega. */
private val SO_QUANDO = Regex("\\b(quando|qdo|se|antes|assim que)\\b")
private val SE_ACONTECER = Regex("\\bse (nao|faltar|tiver|precisar|der)\\b")
private val ME_CHAMA = Regex("\\bme (liga|ligue|chama)\\b")
/** Quem recebe ou entrega: "fala com o porteiro", "me liga ao chegar" e "deixa com a atendente da recepção" são recado da entrega. */
private val DA_ENTREGA = Regex(
    "\\b(porteir[oa]|portaria|recepc\\w*|entregador|motoboy|motoqueiro|interfone|campainha|portao|vizinh[oa]|cheg(ar|ando|arem|ada)|recebe|receber|deixa com|deixar com|pessoa so|loja de|casa da|qualquer (coisa|duvida))\\b",
)
/** O resto do recado da entrega. */
private val JEITO_DE_ENTREGAR = Regex(
    "\\b(nao ach(ar|arem|ando)|(qualquer|der( algum| um)?) problema|buzin\\w*|palmas?|garagem|balcao|escritorio|salao|me liga que eu|ajuda(r)? a (subir|carregar|descer))\\b" +
        "|\\b(entreg\\w*|lev(a|ar)|procur(a|ar|e|em)|deix(a|ar)|ped(e|ir))( (com|pra|para|pro|por|a|ao|o)){1,2} (atendente|gerente|dono|dona|moc[ao])\\b(?! me (lig|cham|atend|respond))",
)
private const val QUERO_RECLAMAR = "\\b(quero|queria|preciso|gostaria de)( \\w+){0,2} reclam(ar|acao|acoes)\\b"
private val QUERO_FALAR_COM_GENTE = Regex("$QUERO_FALAR_COM((o|a|uma?|algum|alguma) )?(alguem|pessoa|gente|humano|atendentes?|$QUEM_ATENDE)\\b|$QUERO_RECLAMAR")

private const val GENTIL = "(?:por favor|por gentileza|pf|pfv|pfvr|moc[ao]|gente|pessoal|amig[ao]|oi|ola|opa|bom dia|boa tarde|boa noite|obrigad[oa]|urgente|rapido|rapidinho|logo|agora|hoje)"
private const val DAQUI = "(?:ai|aqui|(?:d[aeo]|n[ao]) (?:loja|casa|restaurante|lugar|ai|cozinha))"
private const val ESTA_AI = "(?:ta|esta|estao|tao|se encontra|se encontram)(?: (?:$DAQUI|por ai|disponivel|livre|online))?"
private const val CARGO = "(?:gerentes?|don[oa]s?|responsave(?:l|is)|vendedor(?:es|a)?|funcionari[oa]s?|proprietari[oa]s?|encarregad[oa]|chefe|patrao|patroa|cozinheir[oa])"
/**
 * Quem atende e mais nada, com gentileza ou perguntando se está: "o gerente, por favor", "o dono tá aí?". Uma palavra a mais ("o dono é meu amigo") já é
 * outra coisa, e "dona" sem artigo pode ser o nome de alguém.
 */
private val SO_QUEM_ATENDE = Regex(
    "\\W*(?:$GENTIL\\W+)*(?:o|a|os|as|algum|alguma|seu) $CARGO(?:\\W+$DAQUI)?(?:\\W+$ESTA_AI)?(?:\\W+$GENTIL)*\\W*" +
        // Sem o artigo, "boa noite, gerente" pode só cumprimentar.
        "|\\W*(?:gerente|responsavel|alguem)(?:\\W+$DAQUI)?\\W*|\\W*(?:$GENTIL\\W+)*(?:$CARGO|alguem)(?:\\W+$DAQUI)?\\W+(?:$ESTA_AI|por favor|por gentileza|pf|pfv)(?:\\W+$GENTIL)*\\W*",
)

/** "Socorro", "me acode", "ajuda urgente". "Maria do Socorro", a rua e o pronto-socorro não. */
private val SOCORRO = Regex(
    "(?<!\\b(?:pronto|pra|para|com|do|da|de|dona|a|o|e|sou|maria|rua|av|avenida|travessa|praca|beco|vila|bairro|santa|senhora|nome|residencial|condominio|edificio)[ -])\\bsocorr+o+\\b" +
        "|\\bme (acode|acuda|acudam|socorre|socorra|socorram)\\b|\\bajuda urgente\\b|\\burgente\\W+(me )?ajuda\\b",
)
/** "Socorro que delícia", "socorro, quero tudo": é jeito de falar de quem gostou ou vai comprar. */
private val SOCORRO_DE_BRINCADEIRA = Regex(
    "k{3,}|\\b(rs)+\\b|\\b(ha){2,}|[😂🤣😍🤤😋🥰]|\\b(delici\\w*|gostos\\w*|fome|amei|amo|ador\\w+|perfeit\\w*|maravilh\\w*|divin\\w*|top|saudades?|vontade|viciad\\w*|apaixonad\\w*|coisa boa|que bom|(?:ta|esta|e|eh|muito|que|tao|mais) (?:car[oa]|barat[oa])|cardapio|quanto|preco)\\b" +
        "|\\b(quero|queria|manda|mande|mandem|me ve) (?!(?:um |uma |o |a )?(?:medic\\w*|doutor\\w*|ambulancia|samu|policia|bombeir\\w*|viatura|resgate)\\b)(?!(alguem|ajuda|socorro|falar|gente|uma pessoa|(o |a )?(meu|minha))\\b)",
)
/** "Socorro Silva": o nome inteiro. Só com sobrenome conhecido: "socorro emergência" e qualquer outra palavra chamam a casa. */
private const val SOBRENOME = "silva|santos|souza|sousa|oliveira|lima|pereira|ferreira|costa|alves|rodrigues|gomes|martins|araujo|ribeiro|barbosa|carvalho|almeida|lopes|soares|fernandes|vieira|rocha|dias|nascimento|moreira|nunes|marques|machado|mendes|freitas|cardoso|ramos|goncalves|teixeira|moura|batista"
private val SOCORRO_E_NOME = Regex("\\W*socorro(?: (?:de |da |dos? )?(?:$SOBRENOME))+\\W*")
/** Alguém e o que houve com ele: nunca é jeito de falar. "Minha mãe tá morrendo de fome" é. */
private val ACONTECEU = Regex(
    "\\b(?:mae|pai|filh[oa]s?|marido|espos[oa]|mulher|homem|crianca|bebe|vizinh[oa]|avo|vo|vovo|irma|irmao|amig[oa]|sogr[oa]|sobrinh[oa]|net[oa]|ti[oa]|prim[oa]|moc[oa]|menin[oa]|idos[oa]|el[ea]|alguem|eu)\\b(?: \\w+){0,4} " +
        "(?:caiu|cai|desmai\\w*|engasg\\w*|convuls\\w*|sangr\\w*|enfart\\w*|infart\\w*|machuc\\w*|cortou|queim\\w*|afog\\w*|apagou|sumiu|bateu|passou mal|passando mal|nao (?:respira|acorda|responde|reage)|morr(?:eu|endo)(?! de (?:fome|rir|vontade|amor|saudade)))\\b",
)

/** Pede socorro, sozinho ou com o que houve. [dito] sem acento. */
fun pedeSocorro(dito: String): Boolean = SOCORRO.containsMatchIn(dito) && (ACONTECEU.containsMatchIn(dito) || !SOCORRO_DE_BRINCADEIRA.containsMatchIn(dito)) && !SOCORRO_E_NOME.matches(dito)

/** Ele quer uma pessoa, em qualquer passo do pedido. Com número na frase pode ser endereço ou telefone, e segue o passo. [dito] sem acento. */
fun pedeGente(dito: String): Boolean = dito.none { it.isDigit() } && (PEDE_GENTE.containsMatchIn(dito) || CHAMA_ATENCAO.containsMatchIn(dito) || SO_QUEM_ATENDE.matches(dito) || meLiga(dito) || pedeSocorro(dito)) &&
    (querFalarComGente(dito) || pedeSocorro(dito) || !(DA_ENTREGA.containsMatchIn(dito) || JEITO_DE_ENTREGAR.containsMatchIn(dito) || seAcontecerMeLiga(dito)))

/** "Quero falar com o dono, o motoboy foi grosso", "quero reclamar do entregador": vale mesmo citando a entrega ou um lugar. [dito] sem acento. */
fun querFalarComGente(dito: String): Boolean = QUERO_FALAR_COM_GENTE.containsMatchIn(dito)

private val FALAR_COM_QUEM = Regex("$QUERO_FALAR_COM((o|a|seu|sr|dona|uma?|alguma?) )*[a-z]+")
/** O que sobra tirado o pedido de gente: de "me atende logo que ela tá gelada" fica "logo que ela tá gelada". [dito] sem acento. */
fun semPedirGente(dito: String): String = listOf(FALAR_COM_QUEM, PEDE_GENTE, CHAMA_ATENCAO, ME_LIGA).fold(dito) { resto, regra -> regra.replace(resto, " ") }

/** "Quero falar com alguém", "atendente": não é só "moça, me responde". [dito] sem acento. */
fun pedeGenteComTodasAsLetras(dito: String): Boolean = PEDE_GENTE.containsMatchIn(dito)

private fun meLiga(dito: String): Boolean = ME_LIGA.find(dito)?.let { !SO_QUANDO.containsMatchIn(dito.substring(it.range.last + 1)) } == true
private fun seAcontecerMeLiga(dito: String): Boolean = SE_ACONTECER.find(dito)?.let { ME_CHAMA.containsMatchIn(dito.substring(it.range.last + 1)) } == true
/** Contratação, fiscal e comercial vão para a casa mesmo com "tem", "qual" ou "manda" na frase. "Trabalham com" fica de fora, e "marmita pro meu trabalho" é pedido. */
private val ASSUNTO_DA_CASA = Regex(
    "\\b(vagas? (de|para|pra|na) (emprego|trabalho|trabalhar|motoboy|entregador\\w*|cozinheir\\w*|cozinha|atendente|garco\\w*|caixa|auxiliar|ajudante|chapeiro|balconista|freela\\w*|diarista)|" +
        "empregos?|curriculos?|contrat(ando|am|ar|acao)|precis(a|am|ando) de (um |uma )?(motoboy|entregador\\w*|cozinheir\\w*|garco\\w*|ajudante|atendente)|(quero|queria|gostaria de|posso|para|pra) trabalhar (ai|aqui|com voces|com vcs|de|como|na|no)|(procur\\w+|precis\\w+ de) (um )?trabalho|notas? fisca(l|is)|boletos?|fornecedor(es|as?)?|representantes?)\\b",
)
private val NEGA = Regex("\\b(nao|cancel\\w*|desist\\w*|reclam\\w*|problema)\\b")

/** "Não precisa de talher", "não coloca cebola", "não esquece": dentro de um pedido, não o desfazem. */
private val DISPENSA = Regex(
    "\\bnao (?:(?:precisa|preciso|quero|coloca|coloque|colocar|poe|ponha|bota|bote|manda|mande|mandem)" +
        "(?: (?:de|do|da|dos|das|o|a|os|as|mandar|colocar|por|vir|com))* ([a-z]+)|(?:esquece|esqueca|esquecer|esquecam)\\b)",
)
internal val COISA_DA_MESA = "talher talheres troco sacola sacolas sacolinha guardanapo guardanapos garfo faca colher descartavel canudo copo sache saches hashi".split(' ').toSet()

/** O pedido sem o que ele dispensou. `null`: a negativa é outra ("não quero marmita", "cancela"), ou o que sobra não é um pedido. */
private fun semDispensa(dito: String, loja: LojaNoTurno): String? {
    val c = loja.casa.cardapio
    val daComida = c.lista.flatMap { nomeSimples(it.nome).split(' ') }.filter { it.length >= 3 }.toSet()
    val resto = DISPENSA.replace(dito) { achado ->
        val coisa = achado.groupValues[1]
        val dispensa = coisa.isEmpty() || coisa in COISA_DA_MESA || ((coisa in INGREDIENTES || coisa in daComida) && !citaOCardapio(coisa, loja))
        if (dispensa) " " else achado.value
    }
    return resto.trim().takeIf { !NEGA.containsMatchIn(it) && pedidoEmFrase(it, loja) }
}

private val PAGAMENTO = Regex("\\b(cartao|cartoes|credito|debito|pix|dinheiro|troco|pagamentos?|como (eu )?pag\\w+|posso pagar)\\b")

/** Vale-refeição pelo nome: estas palavras não têm outro sentido na conversa. */
private val VALE_PELO_NOME = Regex("\\b(alelo|sodexo|pluxee|vr|vale ?(refeicao|alimentacao)|cart(ao|oes) (de )?(refeicao|alimentacao))\\b")
private const val MEIO_DE_PAGAR = "cartao|cartoes|credito|debito|pix|dinheiro"
/** "Pode vá sem cebola", "vale a pena" e "vale o mesmo preço" não são o nome do vale. */
private const val VALE_COMUM = "(va(?! (sem|com|la|direto|ate|buscar|entregar)\\b)|(?<!\\b(pix|dinheiro) )vale(?! (a|o|as|os|mais|muito|quanto|pra|para|presente|compras?|desconto|gas)\\b)|(?<!do )ben|ticket|flash|caju)"
/**
 * As que são conversa comum ("vá", "vale", "suco de caju", o nome Ben) só contam coladas em pagar, aceitar, passar ou cartão. O teto de 12 é
 * para um texto repetido mil vezes não prender o robô.
 */
private val VALE_JUNTO_DE_PAGAR = listOf(
    // "Vou no pix, vale?" quer dizer "combinado?". Depois de "aceita", é mais um da lista: "aceita pix dinheiro vale?".
    Regex("\\baceita(m|r|ndo)?( (o|a|no|na|em|com|e|ou|voces|voce|vcs|vc|tambem|ai|$MEIO_DE_PAGAR)|, ($MEIO_DE_PAGAR)){0,12} vale(?! (a|o|as|os|mais|muito|quanto|pra|para|presente|compras?|desconto|gas)\\b)\\b"),
    Regex(
        "\\b(aceita(m|r|ndo)?|pag(o|a|ar|amos|am|ando|amentos?)|pass(a|o|ar|am|amos)|$MEIO_DE_PAGAR)" +
            "( (o|a|os|as|no|na|nos|nas|com|de|do|da|em|e|ou|pelo|pela|por|voces|voce|vcs|vc|tambem|ai|so|meu|vale)|,? ($MEIO_DE_PAGAR)){0,12} $VALE_COMUM\\b",
    ),
    Regex("\\baceita(m|r|ndo)?( (o|a|no|na|em|com|e|ou|voces|voce|vcs|vc|tambem|ai|$MEIO_DE_PAGAR)|, ($MEIO_DE_PAGAR)){0,12}, (va|ticket|flash|caju)\\b"),
    // "Ticket vocês aceitam?" pergunta do ticket; "suco de caju, aceita cartão?", do cartão.
    Regex("(?<!\\bde )\\b(va|vale|ticket|flash|caju)( (restaurante|voces|voce|vcs|vc|tambem|ai)){0,12},? (aceita(m|r|ndo)?|passa)\\b(?! ((o|a|no|em) )?($MEIO_DE_PAGAR)\\b)"),
)

/** Fala de vale-refeição? O cadastro só tem Pix, cartão e dinheiro, e quem sabe do vale é a casa. */
fun falaDeVale(dito: String): Boolean = semHifen(dito).let { d -> VALE_PELO_NOME.containsMatchIn(d) || VALE_JUNTO_DE_PAGAR.any { it.containsMatchIn(d) } }

private val ENTREGA = Regex("\\b(taxas?|frete|entreg\\w+|bairros?|(pedido|valor) minimo|quanto tempo|demora\\w*)\\b")
private val ONDE = Regex("\\b(onde (voces |vcs |vc |que )?(fica\\w*|e|sao)|(qual|passa) (e )?o endereco|endereco de voces|retira\\w*|buscar)\\b")
private val HORARIO = Regex("\\b(que horas|horarios?|abert[oa]s?|fecham|fechad[oa]s|abre|abrem|(vao|vai|vamos|vcs|voces|ces|cs) (\\w+ )?abrir(?! (o |a )?port)|funciona\\w*)\\b")
/** "Entrega depois da meia-noite?", "entregam até as 2h?". Exige tempo após até/depois/após para "entregar até o portão" não entrar. */
private const val TEMPO_NA_ENTREGA =
    "(?:meia[ -]noite|meio[ -]dia|madrugada|tarde|\\d{1,2} ?(?:h|hs|hrs?|horas?)|\\d{1,2}(?:h|:)\\d{2}|(?:uma|duas|tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze)(?: horas?)?)"
private val ENTREGA_ATE_HORA = Regex(
    "\\bentreg\\w* (?:(?:aqui|hoje|ainda) )?(?:ate|depois|apos) (?:(?:a|as|da|das|o|os) )?$TEMPO_NA_ENTREGA\\b",
)
/**
 * "Esfirra aberta" e "pastel de queijo fechado" são o formato da comida, e "o pote de feijão chegou aberto" é queixa: não é a casa aberta ou fechada.
 * "Marmitex tá aberto?" e "a loja da marmita tá aberta?" perguntam da casa.
 */
private const val EMBALAGEM = "embalage(m|ns)|sacolas?|sacos?|tampas?|potes?|potinhos?|copos?|garrafas?|refris?|refrigerantes?|lacres?"
private val COMIDA_ABERTA = Regex(
    "\\b(esfirras?|esfihas?|massas?|pastel|pasteis)( de [a-z]+)? (abert|fechad)[oa]s?\\b" +
        "|(?<!\\b(loja|casa) d[aeo] )\\b($EMBALAGEM|caixas?|caixinhas?|marmit(as?|ex)|quentinhas?)( d[aeo]s? [a-z]+)? (tava|tavam|estava|estavam|veio|vieram|chegou|chegaram) ((?!voces?\\b|vcs?\\b|loja\\b|ta\\b|tao\\b|esta)[a-z]+ ){0,2}(abert|fechad)[oa]s?\\b" +
        "|\\b($EMBALAGEM)( d[aeo]s? [a-z]+)? (ta|tao|esta|estao) ([a-z]+ )?(abert|fechad)[oa]s?\\b|\\b(caixas?|marmit(as?|ex)|quentinhas?) (ta|tao|esta|estao) (tod[oa]s?|mal|meio) (abert|fechad)[oa]s?\\b",
)
/** "Como funciona a marmita?" é do cardápio. "Como funciona o horário?" continua com a palavra "horário". */
private val COMO_FUNCIONA = Regex("\\bcomo (e que )?funciona\\w*(?= (o|a|os|as) )")
/**
 * Portão, porta, embalagem, interfone ou ação física ("empurra devagar q ele abre", "a porta abre pra dentro", "o interfone não funciona")
 * não são pergunta sobre o horário da casa. Pronomes soltos ("ela abre?", "eles funcionam?") e perguntas da loja na frase seguinte ficam intactas.
 */
private const val OBJETO_FISICO =
    "portao|portoes|portas?|porteiras?|portinhas?|janelas?|cancelas?|grades?|cadeados?|fechaduras?|trincos?|muros?|" +
        "interfones?|campainhas?|elevador(?:es)?|controles?|motores?|botoes|botao|sensores?|trancas?|chaves?|" +
        "$EMBALAGEM|caixas?|caixinhas?|pacotes?|celulares?|telefones?|maquininhas?"
private const val HORARIO_NO_MEIO =
    "voces?\\b|vcs?\\b|loja\\b|casa\\b|restaurante\\b|horas?\\b|horarios?\\b|hoje\\b|amanha\\b|abert[oa]s?\\b|fechad[oa]s?\\b|fecham\\b|abre\\b|abrem\\b|funciona\\w*\\b"
private val OBJETO_QUE_ABRE = Regex(
    "\\b(?:$OBJETO_FISICO)(?: (?!$HORARIO_NO_MEIO)[a-z0-9]+){0,4}? (?:abert[oa]s?|fechad[oa]s?|fecham|abre|abrem|funciona\\w*)\\b" +
        "|\\b(?:$OBJETO_FISICO)(?: (?!$HORARIO_NO_MEIO)[a-z0-9]+){0,4}?,? nao (?:(?:ta|esta) )?(?:abre|abrem|funciona\\w*)\\b" +
        "|\\b(?:links?|apps?|aplicativos?|sites?)(?: (?!$HORARIO_NO_MEIO)[a-z0-9]+){0,3}? nao (?:(?:ta|esta) )?(?:abre|abrem|funciona\\w*)\\b" +
        "|\\b(?:empurr|pux|bat|destrav|gir|forc|levant|abaix|solt|mex|apert|cham|toc|buzin|rasg|cort)\\w*(?: [a-z]+){0,3} (?:que|q) (?:el[ea]s? )?(?:nao )?(?:abre|abrem)\\b" +
        "|\\b(?:abert[oa]s?|fechad[oa]s?|abre|abrem) (?:pra|para) (?:dentro|fora|cima|baixo|o lado|esquerda|direita)\\b",
)
/** Feriados, datas e dias futuros: o robô nunca responde sim nem não sobre outro dia. */
private val OUTRO_DIA = Regex("\\b(amanha|natal|ano[ -]novo|reveillon|virada do ano|feriados?|vespera|dia (primeiro|0?[1-9]|[12][0-9]|3[01]))\\b")
private val DIA_DA_SEMANA = Regex("\\b(segundas?|tercas?|quartas?|quintas?|sextas?|sabados?|domingos?)\\b")

private val OUTRA_HORA = Regex(
    "\\b(meio dia|meio-dia|meia noite|meia-noite|mais tarde|amanha|depois de amanha|encomend\\w*|agendar|agendad[oa]|(para|pra|pras|as|la pelas) (as )?[0-9]{1,2} ?(h|hs|hr|hrs|horas)|[0-9]{1,2}(h|:)[0-9]{2}|(para|pra|pro) ((o|a) )?(reveillon|virada do ano))\\b",
)
private val PRA_CEIA = Regex("\\b(para|pra|pro) (a )?ceia\\b")
private val COMECO_DE_PERGUNTA = Regex(
    "^(oi |ola |e )?((voces|voce|vcs|vc|ces) )?(aceitam?|trabalham? com|entregam|fazem entrega|qual (e )?(o |a )?(valor|taxa|preco|frete|horario)|quanto (e|fica|custa|ta)|(ate )?que horas|tem (taxa|maquininha))\\b",
)
private const val ANTES_DA_PERGUNTA = "(?:(?:oi|oii|oie|ola|opa|bom dia|boa tarde|boa noite|e ai|tudo bem|td bem|tudo bom|moc[ao]|gente|pessoal|por favor|pf|pfv|desculp[ae]|entao|ei)[,.;!?]? ){0,3}"
private const val DEPOIS_DA_PERGUNTA = "(?:[,.;!]? (?:ai|aqui|hoje|agora|moc[ao]|gente|pessoal|por favor|pf|pfv|obrigad[oa]|obg|valeu|vlw)){0,3}[.! ]*"
private val PERGUNTA_INTEIRA = Regex("^$ANTES_DA_PERGUNTA(?:quanto tempo demora|demora muito|onde (?:(?:voces|vcs) ficam|fica)|qual (?:e |eh )?o endereco de (?:voces|vcs)|(?:voces|vcs) (?:estao|tao) abertos?)$DEPOIS_DA_PERGUNTA$")

internal fun ehPerguntaSemInterrogacao(dito: String): Boolean = COMECO_DE_PERGUNTA.containsMatchIn(dito) || PERGUNTA_INTEIRA.matches(dito.trim())

/** No WhatsApp quase ninguém põe o "?": "vcs aceitam cartao" também é pergunta. [dito] já vem minúsculo e sem acento. */
fun ehPergunta(dito: String): Boolean = dito.trim().endsWith('?') || ehPerguntaSemInterrogacao(dito)

/** "Quero saber a taxa da pizza" pede uma resposta, e não a pizza: na dúvida, vale a resposta pronta. */
private val QUER_SABER = Regex("\\b(saber|ver|quanto|aceita\\w*|tem|posso|qual|quais|como|da (pra|para)|taxas?|frete|valor(es)?|precos?|chave)\\b")

/** Perto de "2 marmitas", ainda é pergunta ou queixa: "vocês entregam", "onde fica", "demora muito", "cobraram". */
private val NAO_E_COMPRA = Regex("\\b(a?onde|demora\\w*|entregam|fazem|trabalham|cobra\\w*|paguei|recebi)\\b")

/** "Quero pagar a marmita no pix" pergunta como paga; "quero 2 marmitas pra pagar no pix" já disse quantas quer, e é pedido. */
private val QUER_PAGAR = Regex("\\b(quero|queria|pra|para) (eu )?pagar\\b")
private val QUANTAS = Regex("\\b(\\d+|uma?|dois|duas|tres|meia)\\b")

/** Quantidade E prato antes do "pagar": em "manda um pix pra eu pagar a marmita", o "um" é do pix. */
private fun quantasEPagar(dito: String, loja: LojaNoTurno): Boolean =
    dito.substringBefore("pagar").let { antes -> QUANTAS.containsMatchIn(antes) && citaOCardapio(antes, loja) }

/** Frase que afirma um pedido do cardápio (não é pergunta, e pede ou diz quantos): vence palavra solta de dúvida como "pix". */
fun pedidoEmFrase(dito: String, loja: LojaNoTurno): Boolean =
    '?' !in dito && !ehPergunta(dito) && !QUER_SABER.containsMatchIn(dito) &&
        (!QUER_PAGAR.containsMatchIn(dito) || quantasEPagar(dito, loja)) && !falaDeHorarioDaCasa(dito, loja) &&
        ((PEDIR_TALVEZ.containsMatchIn(dito) && citaOCardapio(dito, loja)) || (dizQuantos(dito, loja) && !NAO_E_COMPRA.containsMatchIn(dito)))

/** Falou de hora ou de outro dia ao pedir. "Troco para 100" e "Rua 12, 340" não são hora. */
fun falaDeOutraHora(dito: String, loja: LojaNoTurno? = null): Boolean =
    (OUTRA_HORA.containsMatchIn(dito) || praCeia(dito, loja)) && !falaDeHorarioDaCasa(dito, loja) &&
        // "Posso pagar amanhã?" não pede a entrega para amanhã.
        (!falaDePagarDepois(dito) || falaDeOutroDia(dito))

/** "Pra ceia", "para a ceia": prato ou categoria chamada "Ceia" no cardápio não conta. */
internal fun praCeia(dito: String, loja: LojaNoTurno?): Boolean {
    if (!PRA_CEIA.containsMatchIn(dito)) return false
    val c = loja?.casa?.cardapio ?: return true
    val nomes = c.itens.filter { it.ativo }.map { it.nome } + c.categorias.filter { it.ativa }.map { it.nome } + c.cardapios.filter { it.ativo }.map { it.nome }
    return PRA_CEIA.containsMatchIn(semNomes(dito, nomes))
}

/** Pergunta de hora da casa (ou até que horas entrega). O nome do prato ou da categoria ("Esfirras abertas") sai da frase antes. */
private fun falaDeHorario(dito: String, loja: LojaNoTurno?): Boolean =
    ENTREGA_ATE_HORA.containsMatchIn(dito) || falaDeHorarioDaCasa(dito, loja)

/** Só o horário da casa. "Quero 2 marmitas, entregar até 12h" compra, e "vão entregar até as 20h?" é do pedido dele. */
internal fun falaDeHorarioDaCasa(dito: String, loja: LojaNoTurno?): Boolean {
    if (!HORARIO.containsMatchIn(dito)) return false
    var resto = OBJETO_QUE_ABRE.replace(COMIDA_ABERTA.replace(dito, " "), " ")
    loja?.casa?.cardapio?.let { c ->
        resto = semNomes(resto, c.itens.filter { it.ativo }.map { it.nome } + c.categorias.filter { it.ativa }.map { it.nome })
    }
    return HORARIO.containsMatchIn(COMO_FUNCIONA.replace(resto, " "))
}

/** [texto] sem os [nomes] do cardápio, o mais comprido primeiro. */
internal fun semNomes(texto: String, nomes: List<String>): String = nomes.map(::nomeSimples).filter { it.length >= 3 }.sortedByDescending { it.length }
    .fold(texto) { resto, nome -> resto.replace(Regex("\\b${Regex.escape(nome)}\\b"), " ") }

private const val VI_NO_ANUNCIO =
    "\\b(vi|vimos) (\\w+ )?(no|na) ((meu|seu|teu) )?(status|insta[a-z]*|face[a-z]*|stories|story|anuncio|propaganda|panfleto)\\b|\\bno (seu|teu) status\\b"
/** "20 reais", "a 20", "por 9". Um algarismo só, em "2 marmitas", é quantidade, e não preço. */
private const val PRECO_DITO = "\\breais\\b|r\\$|\\d\\d|\\bpor \\d"

/**
 * Promoção e desconto. Uma família por linha: o nome do prato ou da categoria só responde pela família dele. "Vi no status" só vale com o
 * preço na mesma frase: sozinho, o cliente está contando como chegou.
 */
private val PROMOCOES = listOf(
    Regex("\\bpromo(c[a-z]*)?\\b"), Regex("\\bdescont[a-z]*"), Regex("\\bcup(om|ons)\\b"), Regex("\\bmais barat[oa]s?\\b"),
    Regex("^(?=.*($PRECO_DITO)).*($VI_NO_ANUNCIO)"),
)
/** A parte da frase que é só da promoção, com o que a acompanha: de "queria saber se tem promoção hoje?" sobra "hoje?". */
private val PARTE_DA_PROMOCAO = Regex(
    "\\b(((quero|queria|gostaria de) (saber|ver)|voces|vcs|se|tem|qual|quais|e|eh|sao|esta|ta|o|a|os|as|um|uma|algum|alguma|alguns|de|do|da|em|com|no|na) )*promo(c[a-z]*)?\\b" +
        "|\\b(((quero|queria|gostaria de)( (saber|ver))?|voces|vcs|se|tem|qual|quais|e|eh|o|a|os|as|um|uma|algum|alguma|alguns|de|do|da|com) )*(descont[a-z]*|cup(om|ons))\\b" +
        "|\\bmais barat[oa]s?\\b|$VI_NO_ANUNCIO",
)

/** "Tem marmita em promoção?" também quer pedir; "tem promoção?" só pergunta. */
private fun pedeComPromocao(dito: String, loja: LojaNoTurno): Boolean = falaDePromocao(dito, loja) &&
    menuEmPalavras(PARTE_DA_PROMOCAO.replace(dito, " ").split(' ').filter { it.isNotEmpty() }.joinToString(" "), loja) == EmPalavras.PEDIR

/** Casa que tem "Promoção" no cardápio mostra o cardápio; as outras só ensinam a perguntar à casa. */
private fun sobrePromocao(dito: String, loja: LojaNoTurno): String? {
    val c = loja.casa.cardapio
    val nomes = (c.itens.filter { it.ativo }.map { it.nome } + c.categorias.filter { it.ativa }.map { it.nome }).map(::nomeSimples)
    return TextosDaCasa.PROMOCAO.takeIf { PROMOCOES.any { familia -> familia.containsMatchIn(dito) && nomes.none(familia::containsMatchIn) } }
}

/** A linha de [TextosDaCasa.PROMOCAO] cabe nesta frase? */
fun falaDePromocao(dito: String, loja: LojaNoTurno): Boolean = sobrePromocao(dito, loja) != null

/** Saúde: glúten, lactose, contaminação e "não posso comer". Leite, açúcar, vegano e "sem carne" ficam de fora. */
private val RESTRICAO = Regex("\\b(gluten|glutem|lactose)\\b|\\bcontamina\\w*|\\bnao (posso|pode) comer\\b(?! (ai|aqui|agora|hoje)\\b)")
/**
 * Restrição contada pelo efeito ou pelo alimento, sem a palavra "alergia". "Não como cebola" é gosto, e não entra. Entre o "não pode" e a
 * comida cabem cinco palavras ("nem encostar em"), menos outro verbo: "não posso buscar o peixe" e "não pode faltar queijo" são recado.
 */
private const val FAZ_ADOECER =
    "(leite|ovos?|camarao|camaroes|amendoim|castanhas?|nozes|gergelim|frutos do mar|peixes?|mariscos?|crustaceos?|soja|trigo|queijo|corantes?|sal|gordura|acucar|gluten|glutem|lactose|fermento)"
private const val COMER = "comer|ter|consumir|ingerir|tomar|beber|almocar|jantar|engolir|encostar|chegar perto|provar|sentir|cheirar|misturar|abusar|exagerar|qualquer|sequer"
private const val OUTRO_VERBO = "vim|vem|manda|falta|esquece|busca|tira|coloca|bota|por|poe|troca|deixa|paga|faz|da|hoje|agora"
private val NAO_PODE_ALIMENTO = Regex("\\b(nao|n|num) (posso|pode|podem|podemos)( (?!($OUTRO_VERBO)\\b)((?=($COMER)\\b)|(?!\\w*[aei]r\\b))\\w+){0,5} $FAZ_ADOECER\\b")
private val PASSA_MAL_COM = Regex("\\b(passo|passa|passam|passamos)( (muito|bem|meio))? mal (com|se (eu |ele |ela )?comer)\\b")
/** "Passo mal" e "faz mal" sozinhos são exagero ("passo mal de fome"): só valem com o alimento ou com "não como"/"não posso" na frase. */
private val PASSA_MAL = Regex("\\b(passo|passa|passam|passamos|fico|fica)( (muito|bem|meio))? mal\\b(?! (passad|assad|cozid|frit|fechad|tampad|embalad|temperad|cortad|servid|acostumad))|\\b(me|nos|lhe) (faz|fazem) (muito )?mal\\b|\\b(faz|fazem) (muito )?mal (pra|para|pro) (mim|ele|ela|meu|minha)\\b")
private val ALIMENTO = Regex(
    "\\b(leite|lactose|gluten|glutem|queijo|iogurte|manteiga|creme de leite|ovos?|camarao|camaroes|amendoim|castanhas?|nozes|frutos do mar|" +
        "peixes?|soja|trigo|mariscos?|acucar|pimenta|pimentao|cebola|alho|tomate|carne|porco|frango|molho|maionese|gordura|fritura|corante|conservante|glutamato|chocolate|mel|" +
        "abacaxi|banana|kiwi|morango|milho|feijao|coentro|linguica|berinjela|salsicha|azeitona|gergelim|crustaceos?|caranguejos?|siris?|lagostas?|lulas?|polvos?|mostarda|aipo|fermento)\\b",
)
private val NAO_PODE_COMER = Regex("\\bnao (como|posso|pode|podemos)\\b")
/** Basta a palavra: ninguém diz isto por gosto. "Uma gota de pimenta" e "gota de limão" ficam de fora. */
private val CONDICAO = Regex(
    "\\b(urticaria\\w*|glote|empol[aeo]\\w*|diabet\\w*|hipertens\\w*|pressao alta|problemas? (de|no|nos) (rim|rins)|doenca renal|restric(ao|oes) alimentar\\w*|crohn|gastrite|colesterol|refluxo|(?<!uma )(?<!nenhuma )(?<!alguma )(?<!meia )(?<!sem )gota(?! (?:de|do|da)\\b))\\b",
)
private val PROIBIDO_PELO_MEDICO = Regex(
    "\\b(medic[oa]|doutora?|dra?)( \\w+){0,2} (proibi\\w*|cort(ou|aram)|tirou|(mandou|pediu|falou|disse)( (pra|para|que|eu|ele|ela)){0,2} (tirar|cortar|evitar|nao comer))\\b",
)
/** O que a comida causa no corpo. Só vale com a comida, ou com "se eu comer", na mesma frase. */
private val NO_CORPO = Regex(
    "\\b(inch\\w*|glote|internad[oa]|placas? vermelhas?|coceira|cocando|falta de ar|sem ar|nao consig\\w+ respirar|vomit\\w*|reac(ao|oes)(?! d[ao]s? )|(da|deu|dao|dar|tenho|teve|tive) (uma )?crise)\\b" +
        "|\\bgarganta( \\w+){0,2} (fech|inch|coc|trav|apert)|\\b(fech|inch|coc|trav|apert)\\w*( \\w+){0,2} garganta\\b|\\b(atac|embrulh|queim|doi|dor)\\w*( \\w+){0,2} estomago\\b" +
        "|\\b(par(ar|o|ei|ou|amos) (no|na|num)|(vou|fui|ia|vai|foi) (pro|pra|para o|para a)) (hospital|upa|pronto socorro)\\b" +
        "|\\bmorr(e|em|er|eria)\\b|\\b(eu morro|quase morri|quase morreu)\\b|\\b(me mata|mata (ele|ela))\\b" +
        "|\\btod[oa] vermelh[oa]|\\bmanchas? vermelhas?|\\b(pele|rosto|corpo)( \\w+){0,2} vermelh|\\bchei[oa] de (bolinha|mancha|ferida|pinta)",
)
/** "Morrendo de fome", "essa pimenta me mata", "sem ar condicionado", a carne vermelha e quem trabalha no hospital não são o que a comida causou. */
private val JEITO_DE_FALAR = Regex(
    "\\b((de|pra|para) morrer|morr\\w+ (de|por|se nao)|(eu )?quase morr\\w+ (de|por)|me mata de|(fome|demora|espera|saudade|preco|de voces|de vcs|de vc|daqui|dai)( \\w+){0,2} me mata|ess[ea]s?( \\w+){1,4} me mata)\\b" +
        "|\\bsem ar (condicionado|fresco)\\b|\\b(pes?|pernas?|joelhos?|maos?|dentes?|bracos?|tornozelos?)( \\w+){0,2} inch\\w*|\\binch\\w*( \\w+){0,2} (pes?|pernas?|joelhos?|dentes?|tornozelos?)\\b" +
        "|\\b(gat[oa]|cachorr[oa]|bebad[oa])( \\w+){0,2} vomit\\w*|\\bestomago( \\w+){0,3} fome\\b|\\b(hospital|upa|pronto socorro) (trabalhar|visitar|ver|buscar|levar|ficar|cuidar|acompanhar|dar plantao)\\b" +
        "|\\b(carnes?|bifes?|frangos?|linguicas?|files?|hamburguer)( (?!(eu|me|fic\\w*|deix\\w*)\\b)\\w+){0,3} tod[oa] vermelh[oa]\\b",
)
private val SE_COMER = Regex("\\b(se|quando|qdo|q|que)( (eu|ele|ela))? (comer|como|come|comi|comeu)\\b")
private val SAL = Regex("\\bsal\\b")
/** [dito] sem acento. */
fun citaAlimento(dito: String): Boolean = ALIMENTO.containsMatchIn(dito)
/** As palavras de um nome que só diz a restrição: "Sem glúten", "Zero lactose", "Opções sem glúten". */
private val PALAVRAS_SO_DE_RESTRICAO = setOf(
    "sem", "zero", "0", "livre", "de", "e", "free", "adicao", "opcao", "opcoes", "versao", "linha", "gluten", "glutem", "lactose", "acucar", "leite",
    "para", "diabetico", "diabeticos", "diabetica", "diabeticas",
)

/**
 * O nome de um prato, categoria ou opção da casa não é restrição: "Pizza sem glúten" é o que ela vende. Nome que é só a restrição ("Sem
 * glúten") não sai da frase, senão calaria o aviso na casa inteira: só vale como nome quando é a mensagem toda. [cardapio] `null`: sem a
 * casa para olhar, o robô prefere chamar a pessoa.
 */
fun falaDeRestricao(dito: String, cardapio: CardapioDaCasa? = null): Boolean =
    contaOQueFazMal(dito, cardapio) || foraDosNomes(RESTRICAO, dito, cardapio)

/** Conta o que a comida causa em alguém, ou o que ele não pode: é afirmação mesmo com "?" na frase. [dito] sem acento. */
fun contaOQueFazMal(dito: String, cardapio: CardapioDaCasa? = null): Boolean {
    if (NAO_PODE_ALIMENTO.containsMatchIn(dito) || PASSA_MAL_COM.containsMatchIn(dito) || (PASSA_MAL.containsMatchIn(dito) && (NAO_PODE_COMER.containsMatchIn(dito) || citaAlimento(dito)))) return true
    val comComida = citaAlimento(dito) || SAL.containsMatchIn(dito)
    if (comComida && PROIBIDO_PELO_MEDICO.containsMatchIn(dito)) return true
    if ((comComida || SE_COMER.containsMatchIn(dito)) && NO_CORPO.containsMatchIn(JEITO_DE_FALAR.replace(dito, " "))) return true
    return foraDosNomes(CONDICAO, dito, cardapio)
}

/** A [regra] vale na frase sem os nomes que a casa vende. */
private fun foraDosNomes(regra: Regex, dito: String, cardapio: CardapioDaCasa?): Boolean {
    if (!regra.containsMatchIn(dito)) return false
    val c = cardapio ?: return true
    val emUso = c.opcoes.filter { it.ativa }.map { it.opcaoDaCasaId }.toSet()
    val nomes = c.itens.filter { it.ativo }.map { it.nome } + c.categorias.filter { it.ativa }.map { it.nome } + c.lista.filter { it.id in emUso }.map { it.nome }
    val (soRestricao, deComida) = nomes.partition { nome -> nomeSimples(nome).split(NAO_E_LETRA_NEM_NUMERO).all { it.isEmpty() || it in PALAVRAS_SO_DE_RESTRICAO } }
    if (dito.trim().trimEnd('.', '!') in soRestricao.map(::nomeSimples)) return false
    // "2 bolos para diabéticos" é o "Bolo para diabético" do cardápio. Nome que não tem todas as palavras na frase nem vira regra, e o "s" que já
    // casou não volta atrás ("?+"): com duzentos nomes compridos e uma mensagem enorme, é o que não deixa o robô parar.
    val semOsNomes = deComida.map(::nomeSimples).filter { it.length >= 3 }.distinct().sortedByDescending { it.length }.fold(dito) { resto, nome ->
        val palavras = nome.split(' ').map { if (it.length > 3) it.removeSuffix("s") else it }
        if (palavras.all { it in resto }) resto.replace(Regex(palavras.joinToString("(?:e?s)?+ ", "\\b", "(?:e?s)?\\b") { Regex.escape(it) }), " ") else resto
    }
    return regra.containsMatchIn(semOsNomes)
}

private val NAO_E_LETRA_NEM_NUMERO = Regex("[^a-z0-9]+")

/** "Quero o mesmo" repete. "O preço é o mesmo?" só pergunta, e não pode trocar o carrinho pelo último pedido. */
internal fun pedeRepetir(dito: String, loja: LojaNoTurno): Boolean {
    val quantos = dizQuantos(dito, loja)
    val frase = if (quantos) REPETE_UMA_PARTE.replace(dito, " ") else dito
    val resto = MESMA_OUTRA_COISA.replace(frase, " ")
    if ((MESMA_PARTE.containsMatchIn(dito) || quantos) && !DO_ULTIMO.containsMatchIn(frase)) return false
    return PEDE_REPETIR.containsMatchIn(resto) && !SO_COMPARA.containsMatchIn(resto) &&
        (PEDE_PARA_REPETIR.containsMatchIn(resto) || !('?' in dito || ehPergunta(dito) || dito.startsWith("sera que")))
}

/**
 * [dito] sem acento e em minúsculas. `null`: não dá para ter certeza, e o robô segue pedindo o número. [temPedido]: já há um pedido com a
 * casa, então "manda talher" ou "quero sem cebola" é [EmPalavras.RECADO] para ela, e não um segundo pedido. [soCompra]: não há pedido
 * nenhum de que ele possa estar falando, e "uma calabresa" ou "uma marmita, não precisa de talher" só pode ser compra.
 */
fun menuEmPalavras(dito: String, loja: LojaNoTurno, temPedido: Boolean = false, soCompra: Boolean = !temPedido): EmPalavras? = when {
    // "Não é na Rua Ipê, muda para a Rua Nova" e "esqueci uma coca" mexem no pedido que a casa já tem.
    temPedido && mudaOPedidoFeito(dito, loja) -> EmPalavras.RECADO
    assuntoDaCasa(dito, loja) -> EmPalavras.PESSOA
    NEGA.containsMatchIn(dito) -> if (soCompra) semDispensa(dito, loja)?.let { menuEmPalavras(it, loja) } else null
    PESSOA.containsMatchIn(dito) -> EmPalavras.PESSOA
    pedeRepetir(dito, loja) && !recusaRepetir(dito) -> EmPalavras.REPETIR
    PEDIR_CLARO.containsMatchIn(dito) -> EmPalavras.PEDIR
    // Perguntou se é o mesmo, sem resposta pronta para isso: o cardápio mostra o de hoje, e o carrinho fica como está.
    PEDE_REPETIR.containsMatchIn(dito) && respostaDaCasa(dito, loja, comPromocao = !temPedido) == null -> EmPalavras.PEDIR
    // Pedido inteiro numa mensagem ("quero 2 marmitas..., pix") abre o cardápio em vez de responder dúvida de pagamento.
    pedidoEmFrase(dito, loja) && (soCompra || (PEDIR_TALVEZ.containsMatchIn(dito) && citaOCardapio(dito, loja))) -> EmPalavras.PEDIR
    !temPedido && pedeComPromocao(dito, loja) -> EmPalavras.PEDIR
    soCompra && pedidoComDuvida(dito, loja) -> EmPalavras.PEDIR
    respostaDaCasa(dito, loja, comPromocao = !temPedido) != null -> null
    citaOCardapio(dito, loja) || (soCompra && escreveOPedido(dito, loja)) -> EmPalavras.PEDIR
    PEDIR_TALVEZ.containsMatchIn(dito) -> if (temPedido) EmPalavras.RECADO else EmPalavras.PEDIR
    else -> null
}

/**
 * "Esqueci de perguntar, aceita cartão?" tem resposta pronta. "Pode trocar o pagamento pra cartão?" não: responder "aceitamos cartão" soaria
 * como um sim, e a casa ficaria sem saber.
 */
fun mexeNoPedido(dito: String, loja: LojaNoTurno): Boolean = when {
    MUDANCA.containsMatchIn(dito) || CORRECAO.containsMatchIn(dito) || pedeParaRetirar(dito, loja) || AO_ENTREGAR.containsMatchIn(dito) -> true
    ACRESCENTA.containsMatchIn(dito) -> !(SO_PERGUNTA.containsMatchIn(dito) && respostaDaCasa(dito, loja, comPromocao = false) != null)
    else -> false
}

/**
 * Mudança no pedido que a casa já tem, mesmo junto de outra coisa: "já paguei, troca o endereço", "já saiu? leva troco pra 100".
 * "Quero fazer outro pedido sem cebola" e "o mesmo de sempre, sem cebola" são do próximo.
 */
fun mudaOPedidoFeito(dito: String, loja: LojaNoTurno): Boolean =
    (!PEDIR_CLARO.containsMatchIn(dito) || PEDE_PARA.containsMatchIn(dito)) && !PEDE_REPETIR.containsMatchIn(dito) &&
        (mexeNoPedido(dito, loja) || avisaPagamento(dito))

/**
 * "Manda talher, por favor" com a conversa no começo e um pedido aberto, talvez de horas atrás. Mais estreito que no menu: "gostaria de pedir",
 * "tem refrigerante?" e "manda uma marmita" abrem o menu.
 */
fun pedeParaMandar(dito: String, loja: LojaNoTurno): Boolean =
    MANDA.containsMatchIn(dito) && !PEDIR_CLARO.containsMatchIn(dito) && !PEDE_REPETIR.containsMatchIn(dito) && respostaDaCasa(dito, loja, comPromocao = false) == null &&
        !citaOCardapio(dito, loja)

/** "Pode retirar a cebola?" é tirar da comida. "Posso retirar o pedido?" e "retirar a marmita" são buscar na casa. */
private fun pedeParaRetirar(dito: String, loja: LojaNoTurno): Boolean =
    RETIRAR_ALGO.findAll(dito).any { val oQue = it.groupValues[2]; oQue !in O_PEDIDO && !citaOCardapio(oQue, loja) } ||
        RETIRAR_SOLTO.findAll(dito).any { eIngrediente(it.groupValues[1], loja) }

private fun eIngrediente(palavra: String, loja: LojaNoTurno): Boolean {
    val c = loja.casa.cardapio
    val daCasa = { c.itens.flatMap { it.retiraveis }.plus(c.lista.flatMap { it.retiraveis }).any { nomeSimples(it.nome) == palavra } }
    return (palavra in INGREDIENTES || daCasa()) && !citaOCardapio(palavra, loja)
}

private fun avisaPagamento(dito: String) =
    (PAGAMENTO.containsMatchIn(dito) || "maqui" in dito) && AVISA_PAGAMENTO.containsMatchIn(dito) && !PERGUNTA_PAGAMENTO.containsMatchIn(dito)

/**
 * Com a casa fechada e um pedido já feito: [dito] é sobre esse pedido? "Vocês abrem amanhã?" e "o mesmo de sempre" são do próximo, e
 * recebem o aviso de casa fechada, que diz quando ela volta.
 */
fun recadoDoPedido(dito: String, loja: LojaNoTurno): Boolean = when {
    mudaOPedidoFeito(dito, loja) -> true
    PEDIR_CLARO.containsMatchIn(dito) || PEDE_REPETIR.containsMatchIn(dito) -> false
    listOf(PAGAMENTO, ENTREGA, ONDE).any { it.containsMatchIn(dito) } || falaDeHorario(dito, loja) -> false
    else -> !citaOCardapio(dito, loja)
}

/** Sem olhar o cardápio: parece mudança num pedido feito? Serve para não engolir a mensagem, e não para decidir a resposta. */
fun falaDeMudanca(dito: String): Boolean = (listOf(MUDANCA, CORRECAO, ACRESCENTA, AO_ENTREGAR, DISPENSA_ENTREGA) + VAI_BUSCAR + PEDE_ENTREGA).any { it.containsMatchIn(dito) }

/** Vaga, nota fiscal, boleto, fornecedor: é com a casa. "Quero fazer um pedido com nota fiscal" continua sendo pedido. */
fun assuntoDaCasa(dito: String, loja: LojaNoTurno): Boolean =
    ASSUNTO_DA_CASA.containsMatchIn(dito) && !PEDIR_CLARO.containsMatchIn(dito) && !citaOCardapio(dito, loja)

/** Fala de pedir, pagar, entregar, horário ou de chamar alguém: vale responder mesmo com o menu ainda saindo. */
fun dizAlgoDoMenu(dito: String): Boolean = falaDeVale(dito) || falaDePagarDepois(dito) ||
    (listOf(PEDIR_CLARO, PEDIR_TALVEZ, PEDE_REPETIR, PESSOA, ASSUNTO_DA_CASA, PAGAMENTO, ENTREGA, ONDE, HORARIO, ENTREGA_ATE_HORA, OUTRA_HORA, PRA_CEIA) + PROMOCOES).any { it.containsMatchIn(dito) } || falaDeMudanca(dito)

/**
 * O jeito de receber que [dito] pede para um pedido já feito. Vazio: não pede (pedido novo, pergunta de taxa ou de lugar, outra coisa). Os
 * dois juntos: ele está em dúvida, e quem responde é a casa.
 */
fun recebimentoFalado(dito: String, loja: LojaNoTurno): Set<Recebimento> {
    if (pedidoNovo(dito, loja)) return emptySet()
    return jeitoFalado(comoMarmita(dito, loja), loja)
}

/** [dito]: já com o prato da casa como marmita ([comoMarmita]), para "buscar meu pastel" valer o mesmo que "buscar minha marmita". */
private fun jeitoFalado(dito: String, loja: LojaNoTurno): Set<Recebimento> {
    val falados = mutableSetOf<Recebimento>()
    if (PARA_RETIRAR.matches(nomeSimples(dito)) || DISPENSA_ENTREGA.containsMatchIn(dito)) falados += Recebimento.RETIRADA
    fun ouve(regras: List<Regex>, jeito: Recebimento, oContrario: Recebimento) {
        for (achado in regras.flatMap { it.findAll(dito).toList() }) {
            val antes = dito.substring(0, achado.range.first)
            if (PERGUNTA_ANTES.containsMatchIn(antes) || falaDeOutraCoisa(dito.substring(achado.range.last + 1), loja)) continue
            val nao = NAO_ANTES.find(antes)?.takeIf { !achado.value.startsWith("vou") || NAO_COLADO.matches(it.value) }
            // "Não dá pra buscar" sem "?" na mesma frase diz que não vem; "não dá pra entregar" quase sempre é pedido.
            val perguntando = nao != null && PERGUNTA_COM_NAO.containsMatchIn(dito.substring(nao.range.first).removePrefix("nao ")) &&
                (jeito == Recebimento.ENTREGA || dito.substring(achado.range.last + 1).firstOrNull { it in ".,;!?" } == '?')
            falados += if (nao != null && !perguntando) oContrario else jeito
        }
    }
    ouve(VAI_BUSCAR, Recebimento.RETIRADA, Recebimento.ENTREGA)
    ouve(PEDE_ENTREGA, Recebimento.ENTREGA, Recebimento.RETIRADA)
    return falados
}

/** "Posso buscar?" sozinho se responde com a situação do pedido; com outro assunto junto, a situação o engoliria. */
fun soVaiBuscar(dito: String): Boolean = (VAI_BUSCAR + DISPENSA_ENTREGA).fold(dito) { resto, regra -> regra.replace(resto, " ") }
    .split(NAO_E_PALAVRA).all { it.isEmpty() || it in SO_ENFEITE || NUMERO_OU_HORA.matches(it) }

private fun pedidoNovo(dito: String, loja: LojaNoTurno): Boolean =
    PEDIR_CLARO.containsMatchIn(dito) || PEDE_REPETIR.containsMatchIn(dito) || QUANTAS_DE.findAll(dito).any { it.groupValues[1].isEmpty() && citaOCardapio(it.groupValues[3], loja) } ||
        (VERBO_DE_PEDIR.containsMatchIn(dito) && citaOCardapio(dito, loja))

private fun falaDeOutraCoisa(depois: String, loja: LojaNoTurno): Boolean {
    // "Posso retirar tomate?" é tirar da comida, e não vir buscar.
    if (LOGO_DEPOIS.find(depois)?.let { eIngrediente(it.groupValues[1], loja) } == true) return true
    val oQue = OBJETO.find(depois)?.groupValues?.last() ?: return false
    return oQue !in O_PEDIDO && oQue !in setOf("pe", "pouco", "de", "hora") && !citaOCardapio(oQue, loja)
}

/** "Uma marmita", "calabresa": nome que está no cardápio desta casa. */
private fun citaOCardapio(dito: String, loja: LojaNoTurno): Boolean {
    val c = loja.casa.cardapio
    val nomes = c.cardapios.filter { it.ativo }.map { it.nome } + c.categorias.map { it.nome } + c.itens.filter { it.ativo }.map { it.nome }
    return nomes.any { citado(dito, nomeSimples(it)) || citado(dito, nomeSimples(it).removeSuffix("s")) } || familiasDePrato(loja).any { citado(dito, it) }
}

/** Prato, categoria ou sabor: o que se pede pelo nome. */
private fun nomesDoPedido(loja: LojaNoTurno): List<String> {
    val c = loja.casa.cardapio
    val sabores = c.etapas.filter { it.ativa && it.tipo == TipoEtapa.SABORES }.map { it.id }.toSet().let { s -> c.opcoes.filter { it.ativa && it.etapaId in s }.map { it.opcaoDaCasaId }.toSet() }
    val nomes = c.categorias.filter { it.ativa }.map { it.nome } + c.itens.filter { it.ativo }.map { it.nome } + c.lista.filter { it.id in sabores }.map { it.nome }
    return nomes.map { semHifen(nomeSimples(it)) }.flatMap { listOf(it, it.removeSuffix("s")) }.filter { it.length >= 3 }.plus(familiasDePrato(loja)).distinct()
}

/**
 * "Uma pizza", "Calabresa grande", "Já sou cliente": respondeu à pergunta do nome com o que quer, e o cadastro ficaria com esse nome. Só o COMEÇO
 * conta: "Pedro Leite" e "Maria Beleza" são gente. [nome] já vem sem "me chamo" e "sou o".
 */
fun ehPedidoNoLugarDoNome(nome: String): Boolean = semHifen(nomeSimples(nome)).let { dito ->
    NAO_E_NOME.containsMatchIn(dito) || ALERGIA_DITA.containsMatchIn(dito) || falaDeRestricao(dito) || SAUDE_NO_LUGAR_DO_NOME.containsMatchIn(dito)
}

/** Saúde ou restrição dita no lugar do nome ("minha sogra tem lúpus", "sou vegana", "tô no hospital", "sem fermento"). */
private val SAUDE_NO_LUGAR_DO_NOME = Regex(
    "\\b(?:meus?|minhas?|noss[oa]s?) \\w+(?: \\w+){0,2} (?:tem|tinha|teve|(?:es)?ta(?:va)? com)\\b" +
        "|^(?:tenho|temos|tive|nada de) \\S|^(?:estou|to|tou) (?:com|no|na|em|passando|mal|de dieta)\\b" +
        "|^sem (?:lactose|gluten|glutem|acucar|sal|leite|carne|porco|cebola|tomate|alface|pimenta|maionese|queijo|alho|molho|salada|feijao|arroz|talher|talheres|troco|gelo|milho|ovo|bacon|azeitona|picles|fermento|trigo|soja|camarao|amendoim|peixe|gordura|fritura|tempero)\\b" +
        "|\\b(?:hospital|vegan[oa]s?|vegetarian[oa]s?|gravid[oa]s?|gestantes?|bariatric[oa]s?|transplantad[oa]s?|operad[oa]s?|internad[oa]s?|cirurgia|dieta|lupus|anemia|autis\\w*|enxaqueca)\\b",
)

/** O nome é o de um prato ou sabor desta casa. "Dona Maria" e "Margarida" também são gente: quem repete a resposta é aceito. */
fun ehNomeDoCardapio(nome: String, loja: LojaNoTurno): Boolean =
    semHifen(nomeSimples(nome)).let { dito -> nomesDoPedido(loja).any { dito == it || dito.startsWith("$it com ") || dito.startsWith("$it sem ") || dito.startsWith("$it de ") } }

/** Comida que não é nome de ninguém. Margarida, Romeu, Leite, Pimenta e Oliveira ficam de fora: são. */
private const val COMIDA_QUE_NAO_E_GENTE = "marmitas?|marmitex|quentinhas?|pizzas?|lanches?|hamburguer(es)?|burger|sanduiches?|past(el|eis)|esfi(rra|ha)s?|coxinhas?|(k|ku|qu)ibes?|" +
    "empad(a|ao|inha)s?|salgad(o|inho)s?|espet(o|inho)s?|churrasco|sushi|temaki|sashimi|yakiss?oba|acai|sorvetes?|bolos?|pudim|sobremesas?|porc(ao|oes)|combos?|pratos?|comida|almoco|" +
    "janta|macarrao|lasanha|feijoada|parmegiana|[se]?strogonoff?e?|caldos?|sopas?|omelete|mistura|calabresa|muc?s?s?arela|portuguesa|catupiry|cheddar|requeijao|presunto|bacon|queijos?|" +
    "frango|carnes?|bifes?|picanha|costela|linguica|arroz|feijao|salada|farofa|batatas? fritas?|bordas?|grande|media|pequen[oa]|broto|bebidas?|refris?|refrigerantes?|cocas?( cola)?|" +
    "guarana|sucos?|agua|cervejas?|x ?(tudo|bacon|salada|egg|burguer|frango|calabresa)"
private val NAO_E_NOME = Regex(
    "^(e )?(so )?([oa] )?((uma?|uns|umas|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez|mei[ao]|mais|outr[oa]s?) \\S|na verdade\\b|(sao|era|eram) (uma?|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez)\\b|(clientes?|mesm[oa]|de sempre|$COMIDA_QUE_NAO_E_GENTE)\\b)|" +
        "^(eu|me|vou|por favor|moc[ao]|(estou|to) com|delivery|pf|ja|pode|da (pra|para)|hoje|amanha|agora|(segunda|terca|quarta|quinta|sexta) feira|(na|no) (segunda|terca|quarta|quinta|sexta|sabado|domingo)|mais tarde|(de|a|pela) (manha|tarde|noite)|" +
        "quando|onde|que|como|aceitam?|precos?|valor|endereco|fala (ai|mano|irmao|chefe|parceiro|amigo|meu)|salve|tudo|beleza|blz|vlw|o+i+e*|k{2,}|ta)\\b",
)

private const val DIZ_O_QUE_QUER = ",|\\b(?:sem|\\d+x?|uma?|dois|duas|tres|quatro|cinco|seis|meia|meio)\\b"
private val DESCREVE = Regex("$DIZ_O_QUE_QUER|\\bcom\\b")
private val DESCREVE_BEM = Regex(DIZ_O_QUE_QUER)
/** "Boa noite, marmita, por favor" é só "marmita". */
private val EDUCACAO = Regex("^((oi+|ola|opa|bom dia|boa tarde|boa noite|e ai|tudo bem)\\b\\W*)+|(\\W+(por favor|pf|pfv|(muito )?obrigad[oa]))+\\W*$")

/** Em texto enorme a saudação não é procurada: ela não muda o resultado, e a busca leva quase meio segundo ou estoura a pilha. */
internal fun semEducacao(dito: String) = if (dito.length > 500) dito else EDUCACAO.replace(dito, "")

/**
 * "2 marmitas sem cebola", "marmita grande de frango": ele escreveu o pedido, e pode achar que foi anotado. "Marmita" sozinho só quer ver a
 * lista, e pergunta não é pedido.
 */
fun escreveOPedido(dito: String, loja: LojaNoTurno): Boolean = semEducacao(dito).let { oQue ->
    '?' !in dito && !ehPergunta(oQue) && !QUER_SABER.containsMatchIn(dito) && !NAO_E_COMPRA.containsMatchIn(dito) &&
        (DESCREVE.containsMatchIn(oQue) || oQue.split(' ').count { p -> p.any(Char::isLetterOrDigit) } >= 4) && nomesDoPedido(loja).any { citado(oQue, it) || citado(oQue, it + "s") }
}

/**
 * "João: frango" e, na outra linha, "Maria: bife sem cebola": a lista da firma, colada de uma vez, sem dizer "marmita". Só com duas linhas que
 * citem uma opção da casa: numa linha só, "sem cebola" pode ser recado de outra coisa.
 */
fun colouALista(escrito: String, loja: LojaNoTurno): Boolean {
    val linhas = escrito.lines().map { semHifen(nomeSimples(it)) }.filter { it.isNotEmpty() }
    val dito = linhas.joinToString(" ")
    if (linhas.size < 2 || '?' in escrito || ehPergunta(dito) || QUER_SABER.containsMatchIn(dito) || NAO_E_COMPRA.containsMatchIn(dito)) return false
    if (menuEmPalavras(dito, loja).let { it != null && it != EmPalavras.PEDIR }) return false
    val c = loja.casa.cardapio
    // "Frango grelhado" no cardápio é "frango" na lista dele.
    val nomes = c.lista.map { semHifen(nomeSimples(it.nome)) }.flatMap { listOf(it, it.substringBefore(' ')) }.filter { it.length >= 4 }.distinct()
    return linhas.count { linha -> nomes.any { citado(linha, it) } } >= 2
}

/** "Marmita grande, frango, arroz. Cartão na entrega": o pedido vence a dúvida de pagamento e de taxa. "Entrega de marmita no Centro" não. */
private fun pedidoComDuvida(dito: String, loja: LojaNoTurno): Boolean = escreveOPedido(dito, loja) && DESCREVE_BEM.containsMatchIn(semEducacao(dito)) &&
    !QUER_PAGAR.containsMatchIn(dito) && !falaDeHorarioDaCasa(dito, loja)

/** "2 marmitas", "uma de calabresa": quantidade e o nome de um prato, categoria ou sabor. "As 2 marmitas" é o que já foi pedido. */
internal fun dizQuantos(dito: String, loja: LojaNoTurno): Boolean {
    val frase = semHifen(dito)
    return nomesDoPedido(loja).any { nome -> Regex("$QUANTIDADE_ANTES${Regex.escape(nome)}s?\\b").findAll(frase).any { it.groupValues[1].isEmpty() } }
}

/**
 * "Era x-salada", "a marmita era g", "não é x-bacon", "e a marmita?": com o pedido na casa, corrige ou cobra o que ele pediu. Pergunta do
 * prato ("quanto era a marmita?") não corrige nada.
 */
fun corrigeOPrato(dito: String, loja: LojaNoTurno): Boolean {
    if (cobraOuNegaOPrato(dito, loja)) return true
    if ('?' in dito || ehPergunta(dito) || ELOGIA.containsMatchIn(dito)) return false
    val frase = semHifen(dito).replace(Regex(" +"), " ")
    // "Quero marmita, era só isso" fecha um pedido novo. "X-bacon, era sem cebola" corrige o que já foi.
    val pausa = if (QUER_ALGO.containsMatchIn(frase)) "" else ",?"
    return ERA.containsMatchIn(frase) && nomesDoPedido(loja).flatMap { listOf(it, it.replace(" ", "")) }.filter { it.length >= 4 }.any { nome ->
        val prato = "\\b${Regex.escape(nome)}s?\\b"
        Regex("\\beram?( (?!quero\\b|queria\\b)\\w+){0,3}? $prato").containsMatchIn(frase) ||
            Regex("(?:(\\bquero|\\bqueria)\\b[^,]*)?$prato(?: \\w+){0,2}?$pausa eram?\\b(?! so isso)").findAll(frase).any { it.groupValues[1].isEmpty() }
    }
}

/** "E o x-bacon?" é a frase inteira: "e a marmita, quanto é?" pergunta o preço. "A marmita não é picante?" também pergunta. */
private fun cobraOuNegaOPrato(dito: String, loja: LojaNoTurno): Boolean {
    val frase = semHifen(dito)
    if (!COBRA_OU_NEGA.containsMatchIn(frase) || falaDePromocao(dito, loja)) return false
    val pergunta = '?' in dito || ehPergunta(dito)
    return nomesDoPedido(loja).flatMap { listOf(it, it.replace(" ", "")) }.distinct().any { nome ->
        val prato = "\\b${Regex.escape(nome)}s?\\b"
        Regex("^e (cade )?((o|a|os|as) ((meus?|minhas?) )?|(meus?|minhas?) )$prato$TAMANHO_DITO\\W*$").matches(frase) ||
            Regex("\\bnao (e|eh|era) ((o|a|os|as|um|uma|esse|essa|meu|minha) ){0,2}$prato").containsMatchIn(frase) ||
            Regex("$prato$TAMANHO_DITO nao (e|eh|era)\\b" + if (pergunta) "\\W*$" else "").containsMatchIn(frase)
    }
}
private val QUER_ALGO = Regex("\\b(quero|queria)\\b")
private const val TAMANHO_DITO = "( (p|m|g|gg|pequen[oa]s?|medi[oa]s?|grandes?))?"
private val COBRA_OU_NEGA = Regex("^e (cade )?(o|a|os|as|meus?|minhas?) |\\bnao (e|eh|era)\\b")

/** Hífen vale espaço, e nome de duas palavras também se escreve junto ("xtudo"). */
internal fun citado(dito: String, nome: String): Boolean {
    val frase = semHifen(dito)
    val separado = semHifen(nome)
    fun tem(forma: String) = Regex("\\b${Regex.escape(forma)}\\b").containsMatchIn(frase)
    val junto = separado.replace(" ", "")
    return nome.length >= 3 && (tem(separado) || (junto != separado && junto.length >= 4 && tem(junto)))
}

/**
 * As dúvidas que todo cliente tem antes de pedir, respondidas com o que a casa cadastrou: como paga, onde entrega e por quanto, onde
 * fica e até que horas. O que a casa não cadastrou não se inventa: `null`.
 */
fun respostaDaCasa(dito: String, loja: LojaNoTurno, recebimento: Recebimento? = null, comPromocao: Boolean = true): String? = listOfNotNull(
    if (falaDeVale(dito)) TextosDaCasa.VALE else null,
    if (falaDePagarDepois(dito)) TextosDaCasa.PAGAR_DEPOIS else if (!falaDeVale(dito) && PAGAMENTO.containsMatchIn(dito)) pagamentos(loja) else null,
    if (ENTREGA.containsMatchIn(dito)) entrega(dito, loja, recebimento) else null,
    if (ONDE.containsMatchIn(dito) && !pedeParaRetirar(dito, loja)) onde(dito, loja) else null,
    if (falaDeHorario(dito, loja)) respostaDeHorario(dito, loja) else null,
    if (comPromocao) sobrePromocao(dito, loja) else null,
).ifEmpty { null }?.joinToString("\n")

private fun pagamentos(loja: LojaNoTurno): String? = loja.pagamentos.sorted()
    .map { when (it) { Pagamento.PIX -> "Pix"; Pagamento.CARTAO -> "cartão"; Pagamento.DINHEIRO -> "dinheiro" } }
    .ifEmpty { null }?.let { Estilo.comEmoji(Estilo.PAGAR, "Aceitamos ${emLista(it)}.") }

/** [recebimento]: o que ele já escolheu no pedido em montagem. Só muda a resposta de "quanto tempo?", que não fala em entrega. */
private fun entrega(dito: String, loja: LojaNoTurno, recebimento: Recebimento?): String? {
    val soPrazo = PRAZO.containsMatchIn(dito) && !FALA_DE_ENTREGA.containsMatchIn(dito)
    // Quem pergunta de buscar já lê o prazo da retirada em [onde]: aqui seria a mesma linha duas vezes.
    val jaDito = ONDE.containsMatchIn(dito)
    if (soPrazo && loja.retirada != null && (recebimento == Recebimento.RETIRADA || !loja.temEntrega))
        return if (jaDito) null else retirada(loja)?.let { Estilo.comEmoji(Estilo.ONDE, it) }
    val daEntrega = prazoDaEntrega(dito, loja) ?: return null
    val junto = soPrazo && recebimento == null && !jaDito && loja.temEntrega && loja.recebendo
    return listOfNotNull(daEntrega, if (junto) retirada(loja)?.let { Estilo.comEmoji(Estilo.ONDE, it) } else null).joinToString("\n")
}

private fun prazoDaEntrega(dito: String, loja: LojaNoTurno): String? {
    val prazo = loja.entrega ?: return if (loja.retirada != null) Estilo.comEmoji(Estilo.ONDE, "Não fazemos entrega. Dá para retirar na casa.") else null
    val outros = loja.bairros.firstOrNull { it.id == OUTRO_BAIRRO }
    val doNome = loja.bairros.filter { it.id != OUTRO_BAIRRO }
    if (loja.bairros.isEmpty()) return null
    // "São José Operário" também contém "São José": só descarta quando o outro nome é mais longo (nomes iguais não se anulam).
    val citados = doNome.filter { citado(dito, nomeSimples(it.nome)) }.let { c ->
        c.filter { b -> val nb = nomeSimples(b.nome); c.none { val ni = nomeSimples(it.nome); ni.length > nb.length && citado(ni, nb) } }
    }
    val lugares = when {
        citados.isNotEmpty() -> "Entregamos em ${emLista(citados.map(::comTaxa))}."
        doNome.isEmpty() -> "Entregamos na cidade toda, ${taxa(outros!!.taxaCents)}."
        doNome.size <= BAIRROS_NA_RESPOSTA -> "Entregamos em ${emLista(doNome.map(::comTaxa) + listOfNotNull(outros?.let { "outros bairros, ${taxa(it.taxaCents)}" }))}."
        else -> {
            val taxas = loja.bairros.map { it.taxaCents }
            val quanto = if (taxas.min() == taxas.max()) taxa(taxas.min()) else "com taxa de ${reais(taxas.min())} a ${reais(taxas.max())}"
            "Entregamos em ${doNome.size} bairros${if (outros != null) " e no resto da cidade" else ""}, $quanto. Você escolhe o seu ao fechar o pedido."
        }
    }
    val minimo = if (loja.minimoCents > 0) " Pedido mínimo para entrega: ${reais(loja.minimoCents)}." else ""
    // Casa sem receber não promete prazo de entrega.
    val leva = if (!loja.recebendo) "" else " " + (comeca(loja, prazo)?.let { "Hoje a entrega começa às $it." } ?: "Leva de ${prazo.minMin} a ${prazo.maxMin} min.")
    return Estilo.comEmoji(Estilo.ENTREGA, "$lugares$leva$minimo")
}

/** A casa já aceita pedido, mas ainda não entrega: "40 a 60 min" seria promessa falsa. `null`: o prazo normal vale. */
private fun comeca(loja: LojaNoTurno, prazo: Prazo): String? = loja.casa.momento.valendo.minOfOrNull { it.entregaDe }
    ?.takeIf { it.isAfter(loja.agora.plusSeconds(prazo.minMin * 60L)) }?.let { hora(it, loja.casa.fuso) }

private fun comTaxa(b: Bairro) = "${limpo(b.nome)} (${taxa(b.taxaCents).removePrefix("com taxa de ")})"
private fun taxa(cents: Long) = if (cents == 0L) "sem taxa" else "com taxa de ${reais(cents)}"

private fun onde(dito: String, loja: LojaNoTurno): String? {
    val lugar = limpo(loja.enderecoDaCasa).takeIf { it.isNotEmpty() }?.let { Estilo.comEmoji(Estilo.ONDE, "Ficamos em $it.") }
    if (loja.retirada == null && loja.temEntrega && FALA_DE_BUSCAR.containsMatchIn(dito))
        return listOfNotNull(TextosDaCasa.SEM_RETIRADA, lugar.takeIf { PERGUNTA_ONDE.containsMatchIn(dito) }).joinToString("\n")
    val ret = retirada(loja)
    return when {
        lugar != null && ret != null -> "$lugar $ret"
        lugar != null -> lugar
        ret != null -> Estilo.comEmoji(Estilo.ONDE, ret)
        else -> null
    }
}

/** Casa sem receber não promete prazo de retirada. */
private fun retirada(loja: LojaNoTurno): String? = loja.retirada?.let { r ->
    if (!loja.recebendo) "Dá para retirar na casa."
    else comeca(loja, r)?.let { "Para retirar, hoje fica pronto a partir das $it." } ?: "Para retirar, fica pronto em ${r.minMin} a ${r.maxMin} min."
}

/** Fora do turno a casa não tem horário para responder, mas "que horas abre?" continua sendo pergunta de quem vai comprar. */
fun perguntaDeHorario(dito: String, loja: LojaNoTurno? = null): Boolean = falaDeHorario(dito, loja)

fun horarioDaCasa(loja: LojaNoTurno): String? {
    // O [Momento] do turno não conta a pausa: quem está no meio do pedido termina. Quem pergunta "estão abertos?" precisa saber dela.
    if (loja.casa.parada) return "Agora não estamos recebendo pedidos."
    return horarioDeHoje(loja)
}

private fun respostaDeHorario(dito: String, loja: LojaNoTurno): String? {
    if (!falaDeOutroDia(dito, loja)) return horarioDaCasa(loja)
    // Com volta marcada pela casa, pergunta dentro do período fechado já tem resposta certa: a própria volta.
    if (perguntaDentroDoFechamento(dito, loja)) return TextosDaCasa.fechada(loja, guardado = false)
    // Só antecipa o horário de hoje se a casa está aberta ou abre ainda hoje; parada ou fechada não promete hoje nem outro dia.
    val hoje = if (loja.casa.parada) null else horarioDeHoje(loja)
    return listOfNotNull(hoje, TextosDaCasa.OUTRO_DIA).joinToString("\n")
}

private fun horarioDeHoje(loja: LojaNoTurno): String? {
    val m = loja.casa.momento
    fun nome(j: Janela) = limpo(loja.casa.cardapio.cardapios.firstOrNull { it.id == j.cardapioId }?.nome.orEmpty())
    // Reusa Listas.aindaHoje para manter a mesma regra da madrugada ("amanhã") e só anunciar cardápio com item à venda.
    return (m.valendo.map { "${nome(it)}: agora, até as ${hora(it.aceitaAte, loja.casa.fuso)}." } +
        Listas(loja.casa).aindaHoje().map { "$it." }).ifEmpty { null }?.joinToString("\n")?.let { Estilo.comEmoji(Estilo.HORA, it) }
}

private fun falaDeOutroDia(dito: String, loja: LojaNoTurno): Boolean {
    if (OUTRO_DIA.containsMatchIn(dito) || temData(dito)) return true
    if (!DIA_DA_SEMANA.containsMatchIn(dito)) return false
    // Um dia da semana que faz parte do nome de um item do cardápio não conta como pergunta sobre outro dia.
    return DIA_DA_SEMANA.containsMatchIn(semNomes(dito, loja.casa.cardapio.itens.filter { it.ativo }.map { it.nome }))
}

private val DATA_SEM_DIA = Regex("\\b(natal|ano[ -]novo|reveillon|virada do ano|feriados?|vespera)\\b")
private val DEPOIS_DE_AMANHA = Regex("\\bdepois de amanha\\b")
private val SO_AMANHA = Regex("(?<!\\bdepois de )\\bamanha\\b")
private val DIA_DO_MES = Regex("\\bdia (primeiro|0?[1-9]|[12][0-9]|3[01])\\b(?!/)")

/**
 * Com volta marcada, a pergunta sobre outro dia cai inteira dentro do período fechado (antes de [LojaNoTurno.voltaAs])?
 * Feriado sem data, data além da volta ou texto incerto devolvem `false`, mantendo [TextosDaCasa.OUTRO_DIA].
 */
private fun perguntaDentroDoFechamento(dito: String, loja: LojaNoTurno): Boolean {
    if (!loja.casa.parada || !loja.casa.voltaMarcada) return false
    val volta = loja.voltaAs?.atZone(loja.casa.fuso)?.toLocalDate() ?: return false
    val hoje = loja.agora.atZone(loja.casa.fuso).toLocalDate()
    if (!hoje.isBefore(volta) || DATA_SEM_DIA.containsMatchIn(dito)) return false
    val dias = mutableListOf<LocalDate>()
    if (DEPOIS_DE_AMANHA.containsMatchIn(dito)) dias += hoje.plusDays(2)
    if (SO_AMANHA.containsMatchIn(dito)) dias += hoje.plusDays(1)
    for (m in DIA_DO_MES.findAll(dito)) {
        val d = if (m.groupValues[1] == "primeiro") 1 else m.groupValues[1].toIntOrNull() ?: return false
        dias += proximoDiaDoMes(hoje, d) ?: return false
    }
    for (data in datasNoTexto(dito)) {
        dias += dataDaBarra(hoje, data) ?: return false
    }
    val semItens = semNomes(dito, loja.casa.cardapio.itens.filter { it.ativo }.map { it.nome })
    for (m in DIA_DA_SEMANA.findAll(semItens)) {
        // "Abrem aos domingos?" pergunta do costume, e não deste domingo.
        if (m.value.endsWith("s")) return false
        val iso = diaDaSemanaIso(m.value) ?: return false
        val falta = ((iso - hoje.dayOfWeek.value) + 7) % 7
        dias += hoje.plusDays(if (falta == 0) 7L else falta.toLong())
    }
    return dias.isNotEmpty() && dias.all { it.isBefore(volta) }
}

private fun proximoDiaDoMes(hoje: LocalDate, dia: Int): LocalDate? {
    if (dia >= hoje.dayOfMonth && dia <= hoje.lengthOfMonth()) return hoje.withDayOfMonth(dia)
    for (meses in 1L..2L) {
        val base = hoje.withDayOfMonth(1).plusMonths(meses)
        if (dia <= base.lengthOfMonth()) return base.withDayOfMonth(dia)
    }
    return null
}

private fun dataDaBarra(hoje: LocalDate, n: List<Int>): LocalDate? {
    if (n.size == 3) {
        val ano = if (n[2] < 100) 2000 + n[2] else n[2]
        return runCatching { LocalDate.of(ano, n[1], n[0]) }.getOrNull()
    }
    val esteAno = runCatching { LocalDate.of(hoje.year, n[1], n[0]) }.getOrNull()
    if (esteAno != null && !esteAno.isBefore(hoje)) return esteAno
    return runCatching { LocalDate.of(hoje.year + 1, n[1], n[0]) }.getOrNull()
}

private fun diaDaSemanaIso(palavra: String): Int? = when (palavra) {
    "segunda" -> 1
    "terca" -> 2
    "quarta" -> 3
    "quinta" -> 4
    "sexta" -> 5
    "sabado" -> 6
    "domingo" -> 7
    else -> null
}
