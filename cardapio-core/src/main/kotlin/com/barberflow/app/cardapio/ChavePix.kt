package com.barberflow.app.cardapio

/*
 * "Qual a chave pix?", "manda a chave", "tem copia e cola?". A frase inteira precisa ser só isso: uma palavra fora destas listas ("portão",
 * "cebola", "erro") quer dizer que ele falou de outra coisa, ou de mais alguma coisa, e responder só a chave engoliria o resto.
 */
private val PEDE_E_ENFEITA = (
    "e eh a o as os um uma qual quais sua seu teu cade kd me mim pra para por favor pf pfv de da do dnv novo novamente ai la so ainda nao agora entao ok tem teria tens " +
        "manda mande mandem mandar passa passe passar envia envie enviar pode podem poderia quero queria preciso falta faltou recebi chegou veio mandou mandaram apareceu " +
        "oi ola opa bom boa dia tarde noite moca moco gente voces vcs voce vc loja eu pagar"
    ).split(' ').toSet()
/** Com "chave", "qr" ou "copia e cola" na frase, falar do pagamento só acompanha. */
private val DO_PAGAMENTO = (
    "chave chaves pix qr code qrcode codigo copia cola copiar colar vou ja fazer faco fazendo pagamento pago paga transferir transferencia no na em deixar meu pedido restaurante numero como outra vez"
    ).split(' ').toSet()
private val PEDE_O_PIX = Regex("\\b(qual|manda|mande|mandem|mandar|passa|passe|passar|envia|envie|enviar) ((e|eh|me|ai|pra mim|o|seu|teu|um|numero|do) )*pix\\b")
private val CHEGOU_OU_NAO = Regex("\\b(recebi|chegou|veio|mandou|mandaram|apareceu)\\b")
private val SEPARA = Regex("[^a-z0-9]+")

/** Ele só está pedindo a chave Pix da casa? */
fun pedeAChavePix(texto: String): Boolean {
    val palavras = palavrasDe(semOQueJaFez(texto))
    val frase = palavras.joinToString(" ")
    // "Recebi a chave" e "a chave chegou" não pedem nada.
    if (CHEGOU_OU_NAO.containsMatchIn(frase) && "nao" !in palavras) return false
    return if (dizChavePix(palavras)) palavras.all { it in PEDE_E_ENFEITA || it in DO_PAGAMENTO } else PEDE_O_PIX.containsMatchIn(frase) && palavras.all { it == "pix" || it in PEDE_E_ENFEITA || it == "numero" }
}

/** "Já fiz o pedido, me manda a chave" só pede a chave: o que ele fez antes não é pagamento. */
internal fun semOQueJaFez(texto: String): String = O_QUE_JA_FEZ.replace(nomeSimples(texto), " ")
private val O_QUE_JA_FEZ = Regex(
    "\\b(?:eu )?(?:ja )?(?:fiz|fizemos|mandei|mandamos|enviei|enviamos|passei|preenchi|confirmei|terminei|escolhi|coloquei|informei) (?:(?:o|a|os|as|meu|minha|todo|toda|todos) )*(?:pedidos?|endereco|nome|mensagem|localizacao|recado|observacao|cadastro|foto|itens|bairro|tudo)\\b",
)

/** A frase diz "chave", "qr" ou "copia e cola"? "Manda o pix", sem nada disso, também pode ser "devolva o meu Pix". */
fun dizChavePix(texto: String): Boolean = dizChavePix(palavrasDe(texto))

private fun dizChavePix(palavras: List<String>) = palavras.any { it == "chave" || it == "chaves" || it == "qr" || it == "qrcode" } || "copia e cola" in palavras.joinToString(" ")
private fun palavrasDe(texto: String) = nomeSimples(texto).split(SEPARA).filter { it.isNotEmpty() }

/**
 * Resposta a quem pede a chave no pagamento, no resumo ou na observação: quando ela vem, e a pergunta da vez de novo. Nada é escolhido.
 * [doAberto]: o que dizer a quem tem outro pedido, já gravado, no Pix. Vai no lugar do aviso.
 */
fun chavePix(p: Pedido, habitual: Habitual?, loja: LojaNoTurno, doAberto: String? = null): Andamento = Fechador(loja, habitual).chavePix(p, doAberto)
