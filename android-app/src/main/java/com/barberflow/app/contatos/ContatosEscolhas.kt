package com.barberflow.app.contatos

/**
 * O que a lista "Contatos do celular" ([ContatosListaTela]) entrega ao salvar; este arquivo é só o contrato, sem tela. No Barber Flow estes
 * tipos moram dentro do arquivo da lista; aqui ficam à parte porque a importação ([ContatosImportacao]) depende deles, e a lista
 * da Adega NÃO os redefine.
 *
 * CONTRATO com a importação (`onSalvar`): recebe um [ContatosEscolhas] e nada mais. O que a tela garante:
 * - [ContatosEscolhas.escolhas]: só contatos que existem na leitura e aceitam a escolha de hoje (Cliente: sem marcador de
 *   bloqueio; Bloquear: nome não repetido). Na ordem da lista (nome). Nunca traz quem já é cliente, quem é "pelo WhatsApp" ou
 *   quem já tem marcador de bloqueio: esses não têm seletor.
 * - [EscolhaContato.numero]: no Cliente, o telefone que o app guarda. Contato com dois números só entra depois da pergunta
 *   09g, e só com o número escolhido. No Bloquear é `null` (o bloqueio é pelo nome, nunca pelo número).
 * - [ContatosEscolhas.completarTelefone]: os "Já é cliente (pelo WhatsApp)" da leitura toda (D7): a importação completa o telefone
 *   deles ao salvar, sem o dono marcar a linha.
 * - Salvar só liga com pelo menos uma escolha; a importação reconfere tudo na hora de gravar (o banco pode ter mudado).
 */
internal enum class TipoEscolha { CLIENTE, BLOQUEAR }

internal data class EscolhaContato(
    val contato: ContatoReconhecido,
    val tipo: TipoEscolha,
    val numero: NumeroContato?,
)

internal data class ContatosEscolhas(
    val escolhas: List<EscolhaContato>,
    val completarTelefone: List<ContatoReconhecido>,
)

/** A marca de um contato na tela: o tipo e, no Cliente com dois números, qual deles (posição em `contato.numeros`). */
internal data class MarcaContato(val tipo: TipoEscolha, val indiceNumero: Int = 0)

/** Cliente ou Bloquear só se oferecem a quem é "livre" ou "já conversou" e ainda não tem marcador de bloqueio. */
internal fun ContatoReconhecido.temSeletor(): Boolean =
    (reconhecimento is Reconhecimento.Livre || reconhecimento is Reconhecimento.JaConversou) && marcadorId == null

internal fun ContatoReconhecido.aceita(tipo: TipoEscolha): Boolean =
    temSeletor() && (tipo == TipoEscolha.CLIENTE || bloquearLiberado)

/** Marcar Cliente neste contato exige a pergunta 09g (qual número é o do WhatsApp). */
internal fun ContatoReconhecido.perguntaNumero(): Boolean = doisNumeros && contato.numeros.size > 1

/**
 * As marcas que ainda valem para a [lista] de agora, na ordem dela. Marca de contato que sumiu, que deixou de aceitar a
 * escolha (o nome ficou repetido, ganhou marcador) ou cujo número escolhido não existe mais é descartada.
 */
internal fun escolhasValidas(lista: List<ContatoReconhecido>, marcas: Map<String, MarcaContato>): List<EscolhaContato> {
    if (marcas.isEmpty()) return emptyList()
    val valendo = ArrayList<EscolhaContato>(marcas.size)
    for (item in lista) {
        val marca = marcas[item.chave] ?: continue
        if (!item.aceita(marca.tipo)) continue
        val numero = if (marca.tipo == TipoEscolha.CLIENTE) item.contato.numeros.getOrNull(marca.indiceNumero) ?: continue else null
        valendo += EscolhaContato(item, marca.tipo, numero)
    }
    return valendo
}
