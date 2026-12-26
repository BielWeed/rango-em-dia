package com.barberflow.app.adega.conversation

import com.barberflow.app.cardapio.CardapioDaCasa

/**
 * A mensagem que o robô não reconheceu, de quem já tem pedido: só vai para a bandeja sem som quando claramente agrada (marca de agrado,
 * saudação ou emoji de agrado, com no máximo uma palavra desconhecida) e não tem nenhuma marca de recado ([temSinalDeRecado]). O resto toca.
 */
internal fun soAgrada(escrito: String, normalizado: String, cardapio: CardapioDaCasa): Boolean {
    if (temSinalDeRecado(escrito, normalizado, cardapio)) return false
    val emojis = escrito.codePoints().toArray().filter { it >= 0x2100 && !Character.isLetterOrDigit(it) && it != 0xFE0F && it != 0x200D && it !in 0x1F3FB..0x1F3FF }
    if (emojis.any { it !in EMOJI_AGRADO }) return false
    val base = LETRA_ESTICADA.replace(normalizado, "$1")
    if (emojis.isEmpty() && !VOTO_DE_BOM_DIA.containsMatchIn(base) && !AGRADO.containsMatchIn(base)) return false
    for (trecho in base.split(SEPARADOR_DE_TRECHO)) {
        val semAgrado = AGRADO.replace(VOTO_DE_BOM_DIA.replace(trecho, " "), " ")
        // Uma palavra que ele não conhece basta para tocar: em "kancela obrigada" é ela que importa.
        if (semAgrado.split(FORA_DE_PALAVRA).any { it.isNotEmpty() && it !in NEUTRAS }) return false
    }
    return true
}

/**
 * Há na mensagem alguma marca de recado (número, "sem", portão, mãe, manda, item do cardápio)? Basta uma para impedir a bandeja sem som.
 * Quem chama já tirou da frente a saúde, o dinheiro, a queixa, o cancelamento e a mudança.
 */
internal fun temSinalDeRecado(escrito: String, normalizado: String, cardapio: CardapioDaCasa): Boolean {
    val dito = VOTO_DE_BOM_DIA.replace(normalizado, " ")
    val palavras = dito.split(FORA_DE_PALAVRA).filter { it.isNotEmpty() }
    // Letra que não é nossa: o robô não sabe o que ela diz.
    if (palavras.size > MAIS_DE || '?' in escrito || dito.any { it.isDigit() || (it.isLetter() && it !in 'a'..'z') }) return true
    if (escrito.codePoints().anyMatch { it in EMOJI_SERIO } || ENDERECO_NA_INTERNET.containsMatchIn(dito)) return true
    // "Naaao", "portaaao": a letra esticada esconde a palavra.
    val formas = listOf(dito, LETRA_ESTICADA.replace(dito, "$1"))
    return formas.any { f -> SINAIS.any { it.containsMatchIn(f) } } || citaNomeDaCasa(palavras, cardapio)
}

/** O que esta casa vende, pelo nome que ela deu: a lista de comidas abaixo não conhece "Trem Bão" nem "acarajé". */
private fun citaNomeDaCasa(palavras: List<String>, c: CardapioDaCasa): Boolean {
    val nomes = c.itens.map { it.nome } + c.categorias.map { it.nome } + c.lista.map { it.nome }
    val daCasa = nomes.flatMap { normalizeCommand(it).split(FORA_DE_PALAVRA) }.filter { it.length >= 3 }.map { it.removeSuffix("s") }.toSet()
    return palavras.any { it.length >= 3 && it.removeSuffix("s") in daCasa }
}

private const val MAIS_DE = 8
private val FORA_DE_PALAVRA = Regex("[^a-z0-9]+")
private val LETRA_ESTICADA = Regex("([a-z])\\1{2,}")
private val ENDERECO_NA_INTERNET = Regex("://|\\bwww\\.|[a-z]\\.(com|br|gl|app|net|org)\\b")
/** 👎 😡 😠 🤬 🤢 🤮 😤 😢 😞 😒 🙄 💩, e 😭 🤒 🤕 😷 🤧 💔 🆘 🚨 🚑 🏥 🚫. */
private val EMOJI_SERIO = EMOJI_DE_QUEIXA + setOf(0x1F62D, 0x1F912, 0x1F915, 0x1F637, 0x1F927, 0x1F494, 0x1F198, 0x1F6A8, 0x1F691, 0x1F3E5, 0x1F6AB)
/** "Bom dia" e "bom fim de semana" não falam de tempo. */
private val VOTO_DE_BOM_DIA = Regex("\\b(bom|boa|otim[oa]|feliz) (dia|tarde|noite|madrugada|(fim|final) de semana|semana|fds|domingo|sabado|natal|ano novo|feriado)\\b")

/** Quantidade por extenso. */
private val QUANTIDADE = Regex("\\b(?:dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze|quinze|vinte|trinta|quarenta|cinquenta|cem|meia|metade|outr[oa]s?|mais uma?|so uma?|uma? so|primeir[oa]|segund[oa]|ultim[oa])\\b")
/** Diz que não. */
private val DIZ_QUE_NAO = Regex("\\b(?:nao|n|num|sem|nem|nunca|nada|ninguem|nenhum|nenhuma)\\b")
/** Lugar e como se entra nele. */
private val LUGAR = Regex(
    "\\b(?:portao|portoes|porta|portas|portaria|rua|r|av|avenida|travessa|beco|praca|rodovia|estrada|quadra|qd|lote|bloco|bl|torre|predio|condominio|apto|apt|ap|apartamento|casa|kitnet|sobrado|fundos?|frente|lado|esquina|" +
        "andar|terreo|elevador|escadas?|campainha|interfone|garagem|muro|grade|corredor|entrada|saida|bairro|vila|centro|endereco|cep|ponto|referencia|perto|proximo|atras|embaixo|em cima|dentro|fora|aqui|ali|la|" +
        "trabalho|servico|escritorio|empresa|loja|obra|hospital|escola|faculdade|igreja|mercado|padaria|farmacia|posto|balcao|recepcao|localizacao|mapa|gps|cachorr[oa]s?)\\b",
)
/** Quem recebe, ou de quem ele fala. */
private val QUEM_RECEBE = Regex(
    "\\b(?:mae|mamae|pai|papai|avo|vo|vovo|marido|esposa|esposo|mulher|namorad[oa]|noiv[oa]|filh[oa]s?|irma|irmao|ti[oa]|prim[oa]|sogr[oa]|cunhad[oa]|sobrinh[oa]|net[oa]|vizinh[oa]s?|porteir[oa]|zeladora?|seguranca|" +
        "amig[oa]s?|colegas?|chefe|secretaria|funcionari[oa]|empregada|baba|motoboy|moto boy|motoqueiro|entregadora?|menin[oa]s?|rapaz|alguem|criancas?|bebe|ele|ela|eles|elas|dele|dela|presente)\\b",
)
/** Ordem ou vontade. */
private val ORDEM = Regex(
    "\\b(?:mand(?:a|e|ar|em|a ai)|troc(?:a|ar|ue|o|ou)|tir(?:a|e|ar|em)|lig(?:a|ue|ar|uem)|deix(?:a|e|ar|em)|quer(?:o|ia|em|er|emos|iamos)?|pod(?:e|em|ia|eria|er)|poe|por favor|por gentileza|favor|pf|pfv|bot(?:a|e|ar)|coloc(?:a|ar|que)|" +
        "acrescent(?:a|ar|e)|aument(?:a|ar|e)|diminu(?:i|ir|a)|mud(?:a|ar|e|ou)|bat(?:e|er|a)|toc(?:a|ar|que)|buzin(?:a|ar|e)|cham(?:a|ar|e|em)|avis(?:a|ar|e|em)|esper(?:a|ar|e|em)|tra(?:z|zer|ga|gam)|lev(?:a|ar|e|em))\\b",
)
private val MAIS_ORDEM = Regex(
    "\\b(?:entreg(?:a|ar|ue|uem)|anot(?:a|ar|e)|separ(?:a|ar|e)|cort(?:a|ar|e)|faz|faca|fazer|facam|fal(?:a|ar|e|em)|confirm(?:a|ar|e)|segur(?:a|ar|e)|adiant(?:a|ar|e|em)|pass(?:a|ar|e|em)|caprich(?:a|ar|e|em)|precis(?:o|a|ava|amos)|" +
        "volt(?:a|ar|e|em)|vem|venha|vir|esquec(?:e|a|er)|ignor(?:a|ar|e)|desconsider(?:a|ar|e)|tem|teria|gostaria|prefiro|cuida|cuidado|olha|olhar|ve|ver|vejam|junt(?:a|ar|o)|embal(?:a|ar|e))\\b",
)
/** Conta algo dele. */
private val CONTA_DELE = Regex(
    "\\b(?:to|tou|estou|tamo|estamos|vou|vamos|mudei|esqueci|errei|fui|sai|saindo|saimos|cheguei|chegando|moro|tenho|coloquei|escrevi|mandei|pedi|achei|anotei|confundi|lembrei|sou|fico|fiquei|marquei|digitei|" +
        "passei|perdi|quebrei|tive|tava|estava|dei|falei|avisei|deixei|botei|comprei|combinei|tranquei|desci|descendo|subindo|indo|voltando|esperando|aguardando|era)\\b",
)
/** Quando. */
private val QUANDO = Regex(
    "\\b(?:hoje|amanha|ontem|agora|horas?|hr|hrs|minut(?:o|os|inho|inhos)|min|cedo|tarde|noite|manha|meio dia|depois|antes|ja|ainda|logo|rapid[oa]|demor\\w*|atras(?:o|a|ar|ado|ada|ou|ando)|segunda|terca|quarta|quinta|sexta|sabado|domingo|" +
        "semana|mes|quando|enquanto|daqui|pressa)\\b",
)
/** Dinheiro. */
private val DINHEIRO = Regex("\\b(?:pix|dinheiro|troco|trocad[oa]|cartao|maquin\\w+|credito|debito|especie|nota|notinha|recibo|reais|real|conta|pag\\w+|valor|preco|taxa|desconto|chave|banco|comprovante|cobr\\w+|car[oa]|barat[oa]|cupom|vale|moedas?|cpf|cnpj|devo|devendo)\\b")
/** Comida, e o que vai com ela. */
private val COMIDA_PEDIDA = Regex(
    "\\b(?:marmitas?|bebidas?|frango|grelhado|carne|panela|bife|acebolado|arroz|feijao|macarrao|salada|farofa|ovo|ovos|refrigerante|agua|suco|" +
        "comidas?|quentinhas?|pizzas?|lanches?|pratos?|porcao|porcoes|mistura|misturas|almoco|janta|jantar|sobremesa|doce|coca|cocas|guarana|refri|refris|cerveja|gelo|gelad[oa]s?|quentes?|quentinh[oa]s?|" +
        "fri[oa]s?|morn[oa]|peixe|porco|linguica|batatas?|pure|queijo|presunto|bacon|calabresa|borda|massa|recheio|molhos?|caldo|sal|acucar|adocante|pimentas?|tempero|cebolas?|alho|tomates?|alface|azeitonas?|milho|ervilha)\\b",
)
private val ACOMPANHA_A_COMIDA = Regex(
    "\\b(?:coentro|cheiro verde|limao|vinagre|azeite|ketchup|maionese|mostarda|talher(?:es)?|garfos?|facas?|colher(?:es)?|guardanapos?|copos?|canudos?|sacolas?|embalagem|pote|potes|isopor|grandes?|pequen[oa]s?|medi[oa]s?|tamanho|" +
        "passad[oa]|assad[oa]|frit[oa]|cozid[oa]|crocante|pedido|pedidos)\\b",
)
/** Palavra solta que pode ser séria. */
private val PALAVRA_SOLTA_SERIA = Regex("\\b(?:fechad[oa]s?|fechou|abert[oa]s?|errad[oa]s?|erro|engano|diret[oa]|trancad[oa]|quebrad[oa]|perdid[oa]|sozinh[oa]|parad[oa]|sumiu|estragad[oa]|problemas?|urgente|urgencia|socorro|ajuda|atencao|duvida|cancel\\w*)\\b")
/** Não se consegue falar com ele. */
private val SEM_CONTATO = Regex("\\b(?:celular|cel|telefone|fone|bateria|carregador|internet|wifi|wi fi|sinal|creditos?|ligacao|whats\\w*|zap|mensagem|msg|audio|chip)\\b")
/** Imprevisto. */
private val IMPREVISTO = Regex(
    "\\b(?:alag\\w*|enchente|chuva|chovendo|chov\\w+|temporal|luz|energia|apagao|caiu|bateu|acidente|fogo|incendio|policia|assalt\\w*|roub\\w*|briga|quebrou|entupi\\w*|vaz(?:ou|ando)|preso|presa|travad[oa]|travou|emperr\\w*|" +
        "interditad[oa]|bloquead[oa])\\b",
)
/** O corpo: quem o reconhecedor de saúde não pegou ainda é da casa ("azia que tá queimando tudo"). */
private val DO_CORPO = Regex(
    "\\b(?:alergi\\w*|azia|barriga|boca|cabeca|coca(?:ndo|ndu)|coceira|desmai\\w*|diarr?\\w*|do(?:i|ia|eu|endo|res?)|enjo\\w*|engasg\\w*|estomago|falta de ar|febre|garganta|hospital|inch\\w*|intoxic\\w*|lingua|mal|medic[oa]|morr\\w*|" +
        "nausea\\w*|pele|queim\\w*|reacao|remedio|respir\\w*|sangue|sintomas?|sufoc\\w*|tont\\w*|upa|vomit\\w*)\\b",
)
private val SINAIS = listOf(
    QUANTIDADE, DIZ_QUE_NAO, LUGAR, QUEM_RECEBE, ORDEM, MAIS_ORDEM, CONTA_DELE, QUANDO, DINHEIRO, COMIDA_PEDIDA, ACOMPANHA_A_COMIDA, PALAVRA_SOLTA_SERIA, SEM_CONTATO, IMPREVISTO, DO_CORPO,
)
private val AGRADO = Regex(
    "\\b(?:arras(?:ou|aram|ando)|sucesso|top(?:zeira|per)?|feras?|(?:sou|muito|virei) fa|(?:o|a|os|as) melhor(?:es)?|profissiona(?:l|is)|parabens|show|" +
        "maravilha|maravilhos[oa]s?|perfeit[oa]s?|excelentes?|otim[oa]s?|delicia|delicios[oa]s?|felicidades?|saudades?|prosper(?:e|em|ar|idade)|(?:deus (?:te |os |vos )?)?abenco\\w*|" +
        "amo|amei|amamos|recomendo|mandaram bem|capricharam|lind[oa]s?|fantastic[oa]s?|espetaculo|adorei|adoramos|legal demais|bom demais|boa sorte|valeu|obrigad[oa]s?|tmj|tamo junto|nois|partiu comer|ai sim|arretad[oa]s?)\\b",
)
private val SEPARADOR_DE_TRECHO = Regex("[,;.!\\n]+")
private val NEUTRAS = setOf(
    "que", "o", "a", "de", "do", "da", "voces", "vcs", "vc", "hein", "demais", "muito", "mesmo", "e", "eh", "os", "as", "no", "na", "com",
    "esse", "essa", "tudo", "todos", "sempre", "gente", "galera", "pessoal", "equipe", "time", "moca", "moco", "negocio", "povo", "viu", "ne",
    "bom", "boa", "um", "uma", "meu", "minha", "caraca", "eita", "sao", "pra", "para", "como", "cozinheira", "linha", "regiao", "cheirinho", "flor", "flores", "deus",
)
/** 😍 🥰 😘 ❤ (e outras cores de coração) 👏 🙌 🔥 😋 🤤 💪 🎉 🥳 😊 😁 🤩 💯. 👍 e 🙏 ficam de fora. */
private val EMOJI_AGRADO = setOf(
    0x1F60D, 0x1F970, 0x1F618, 0x2764, 0x2763, 0x1F9E1, 0x1F49B, 0x1F49A, 0x1F499, 0x1F49C, 0x1F90E, 0x1F5A4, 0x1F90D,
    0x1FA77, 0x1FA75, 0x1FA76, 0x1F496, 0x1F495, 0x1F497, 0x1F493, 0x1F49E, 0x1F498, 0x1F49D,
    0x1F44F, 0x1F64C, 0x1F525, 0x1F60B, 0x1F924, 0x1F4AA, 0x1F389, 0x1F973, 0x1F60A, 0x1F601, 0x1F929, 0x1F4AF,
)
