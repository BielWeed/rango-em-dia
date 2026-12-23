package com.barberflow.app.contatos

import com.barberflow.app.clientes.digitsOnly
import com.barberflow.app.clientes.normalizeSearchText
import com.barberflow.app.clientes.phoneComparisonKey
import com.barberflow.app.clientes.phoneMatchesDigitQuery
import com.barberflow.app.clientes.phonesMatchForComparison
import com.barberflow.app.clientesconversas.ehProvisorioDoRobo
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity

/** O que o app já sabe sobre um contato do celular. */
internal sealed interface Reconhecimento {
    /** O telefone do contato é o de um cliente que já está cadastrado. */
    data class JaECliente(val clientId: String) : Reconhecimento

    /**
     * O nome do contato (ou o telefone dele, quando a conversa traz o número no rótulo ou informado pelo WhatsApp) é o de uma
     * conversa do robô cujo cliente ficou sem telefone (cadastrado pelo robô): salvar completa o telefone dele, em vez de criar
     * outro cliente.
     */
    data class JaEClientePeloWhatsApp(val clientId: String) : Reconhecimento

    /** O nome do contato é o de uma conversa que já existe, mas ela não está ligada a um cliente sem telefone. */
    data class JaConversou(val bindingId: String) : Reconhecimento

    /** Nada disso: pode virar cliente novo ou ser bloqueado antes de escrever. */
    object Livre : Reconhecimento
}

/** Um contato com tudo o que a lista "Contatos do celular" precisa saber dele. */
internal data class ContatoReconhecido(
    val contato: ContatoCelular,
    val reconhecimento: Reconhecimento,
    /**
     * A conversa do robô deste contato (a de menor id, se houver várias), seja pelo nome ou pelo telefone da conversa, seja qual for o
     * [reconhecimento]. É o que põe o contato no filtro "Já conversaram" e o que o bloqueio usa para bloquear a conversa
     * de verdade em vez de criar um marcador.
     */
    val conversaId: String?,
    /** Marcador de "bloquear antes de escrever" deste contato, se já existir. Não muda a categoria. */
    val marcadorId: String?,
    /** "2 com este nome": outro contato de outra pessoa tem o mesmo nome (mesmo nome e mesmo número único conta como uma pessoa). */
    val nomeRepetido: Boolean,
    /** "2 números": o contato tem mais de um número diferente. */
    val doisNumeros: Boolean,
    /**
     * O cadastro PROVISÓRIO que o robô criou para esta pessoa na primeira mensagem, quando não há dúvida de que é dela. Escolher Cliente
     * confirma ESTE cadastro em vez de criar outro: pedidos, conversa e sessão ficam onde estão.
     */
    val provisorioId: String? = null,
    /**
     * O único número do contato provado pelo telefone da conversa (só em [Reconhecimento.JaEClientePeloWhatsApp] reconhecido
     * pelo telefone): permite completar o telefone mesmo quando o contato também tem outro número (ex.: fixo).
     */
    val numeroDoRotulo: NumeroContato? = null,
) {
    val chave: String get() = contato.chave

    /** Bloquear é pelo nome que o WhatsApp mostra: com o nome repetido bloquearia os dois. Cliente continua liberado. */
    val bloquearLiberado: Boolean get() = !nomeRepetido
}

private const val SUFIXO = 8
private const val DIGITOS_COM_DDD = 10

private fun sufixoDaChave(key: String): String = key.takeLast(SUFIXO)

/**
 * Procura o cliente de menor id cujo telefone é o de algum número do contato, seguindo a mesma regra de [mesmoTelefone]
 * (quando os dois lados têm DDD — inclusive pelo número normalizado — só as formas com DDD se comparam; quando só um ou
 * nenhum tem DDD, todas as formas entram). Dois telefones com 8+ dígitos só combinam se a chave de comparação termina nos
 * mesmos 8 dígitos; por isso os baldes por sufixo (separando clientes com e sem DDD) poupam comparações com o mesmo
 * resultado de varrer todos os clientes com [mesmoTelefone].
 */
private class ProcuraPorTelefone(clientes: List<ClientEntity>) {
    private val comDddPorSufixo = HashMap<String, MutableList<ClientEntity>>()
    private val semDddPorSufixo = HashMap<String, MutableList<ClientEntity>>()
    private val curtos = ArrayList<ClientEntity>()

    init {
        for (cliente in clientes.sortedBy { it.id }) {
            if (cliente.phone.isBlank()) continue
            val key = phoneComparisonKey(cliente.phone)
            if (key.isEmpty()) continue
            when {
                key.length < SUFIXO -> curtos += cliente
                key.length >= DIGITOS_COM_DDD -> comDddPorSufixo.getOrPut(sufixoDaChave(key)) { ArrayList() } += cliente
                else -> semDddPorSufixo.getOrPut(sufixoDaChave(key)) { ArrayList() } += cliente
            }
        }
    }

    /** [exceto]: o provisório desta mesma pessoa, que não conta como "já é cliente". */
    fun cliente(contato: ContatoCelular, exceto: String? = null): ClientEntity? {
        var melhor: ClientEntity? = null
        fun conferir(candidatos: List<ClientEntity>?, forma: String) {
            if (candidatos == null) return
            for (cliente in candidatos) {
                if (cliente.id == exceto) continue
                val atual = melhor
                if (atual != null && atual.id <= cliente.id) break
                if (phonesMatchForComparison(cliente.phone, forma)) {
                    melhor = cliente
                    break
                }
            }
        }
        for (numero in contato.numeros) {
            val formas = numero.formasParaComparar()
            if (formas.isEmpty()) continue
            val numeroTemDdd = formas.any { phoneComparisonKey(it).length >= DIGITOS_COM_DDD }
            for (forma in formas) {
                val key = phoneComparisonKey(forma)
                if (key.isEmpty()) continue
                if (key.length < SUFIXO) {
                    conferir(curtos, forma)
                } else {
                    val sufixo = sufixoDaChave(key)
                    if (!numeroTemDdd || key.length >= DIGITOS_COM_DDD) {
                        conferir(comDddPorSufixo[sufixo], forma)
                    }
                    conferir(semDddPorSufixo[sufixo], forma)
                }
            }
        }
        return melhor
    }
}

private class ConversaComTelefone(val conversa: MessagingBindingEntity, val numero: NumeroContato)
private class ContatoComTelefone(val chaveDoNome: String, val numero: NumeroContato)

private class CasamentoPorTelefone(
    val cliente: ClientEntity,
    val conversaId: String,
    /** O único número distinto do contato provado pelo telefone da conversa (nulo se dois números casam ou há dúvida). */
    val numeroUnico: NumeroContato?,
)

/**
 * Procura o único cliente (confirmado sem telefone, ou provisório do robô com uma conversa só e telefone compatível) dono de
 * todas as conversas reais cujo telefone com DDD casa com algum número do contato ([mesmoTelefoneSemDuvidaDeDdd]), desde que
 * nenhum outro contato da agenda com nome diferente tenha o mesmo número ([mesmoTelefone]). Só é montado quando há pelo menos
 * uma conversa elegível; os baldes por sufixo de 8 dígitos evitam varrer todas as conversas ou todos os contatos da agenda a
 * cada contato.
 */
private class ProcuraPorTelefoneDaConversa private constructor(
    private val clientesPorId: Map<String, ClientEntity>,
    private val conversasPorSufixo: Map<String, List<ConversaComTelefone>>,
    private val contatosPorSufixo: Map<String, List<ContatoComTelefone>>,
) {
    fun buscar(
        contato: ContatoCelular,
        chaveDoNome: String,
        grupo: List<ContatoCelular>,
        conversasPorCliente: Map<String?, Int>,
    ): CasamentoPorTelefone? {
        var clientIdEncontrado: String? = null
        var menorConversaId: String? = null
        var achouConversa = false
        var casados: MutableList<Pair<String, NumeroContato>>? = null
        var numerosCasadosDoContato: MutableList<NumeroContato>? = null

        for (numero in contato.numeros) {
            if (!numero.temDdd()) continue
            var numeroCasou = false
            var ultimoSufixo: String? = null
            for (forma in numero.formasParaComparar()) {
                val key = phoneComparisonKey(forma)
                if (key.length < DIGITOS_COM_DDD) continue
                val sufixo = sufixoDaChave(key)
                if (sufixo == ultimoSufixo) continue
                ultimoSufixo = sufixo
                val candidatas = conversasPorSufixo[sufixo] ?: continue
                for (entrada in candidatas) {
                    if (!mesmoTelefoneSemDuvidaDeDdd(numero, entrada.numero)) continue
                    val id = entrada.conversa.clientId ?: return null
                    if (achouConversa && id != clientIdEncontrado) return null
                    achouConversa = true
                    clientIdEncontrado = id
                    val conversaId = entrada.conversa.conversationId
                    if (menorConversaId == null || conversaId < menorConversaId) {
                        menorConversaId = conversaId
                    }
                    numeroCasou = true
                    val lista = casados ?: ArrayList<Pair<String, NumeroContato>>(1).also { casados = it }
                    lista += sufixo to entrada.numero
                }
            }
            if (numeroCasou) {
                val lista = numerosCasadosDoContato ?: ArrayList<NumeroContato>(1).also { numerosCasadosDoContato = it }
                lista += numero
            }
        }

        val id = clientIdEncontrado ?: return null
        val conversaId = menorConversaId ?: return null
        val dono = clientesPorId[id] ?: return null
        val ehConfirmadoSemTelefone = dono.phone.isBlank() && !dono.ehProvisorioDoRobo()
        val ehProvisorioElegivel = dono.ehProvisorioDoRobo() &&
            conversasPorCliente[dono.id] == 1 &&
            (dono.phone.isBlank() || grupo.all { it.temOTelefone(dono.phone) })
        if (!ehConfirmadoSemTelefone && !ehProvisorioElegivel) return null

        val paresCasados = casados ?: return null
        for ((sufixo, numeroCasado) in paresCasados) {
            val outros = contatosPorSufixo[sufixo] ?: continue
            if (outros.any { it.chaveDoNome != chaveDoNome && mesmoTelefone(it.numero, numeroCasado) }) {
                return null
            }
        }
        val doContato = numerosCasadosDoContato ?: return null
        val distintos = ArrayList<NumeroContato>(doContato.size)
        for (numero in doContato) juntarNumero(distintos, numero)
        val candidatoUnico = distintos.singleOrNull()
        val numeroUnico = candidatoUnico?.takeIf { unico ->
            // Outro número distinto do contato (ex.: sem DDD) batendo com algum telefone de conversa tira a unicidade da prova.
            contato.numeros.none { outro -> !mesmoTelefone(outro, unico) && bateComAlgumaConversa(outro) }
        }
        return CasamentoPorTelefone(dono, conversaId, numeroUnico)
    }

    private fun bateComAlgumaConversa(numero: NumeroContato): Boolean {
        for (forma in numero.formasParaComparar()) {
            val key = phoneComparisonKey(forma)
            if (key.length < SUFIXO) continue
            val candidatas = conversasPorSufixo[sufixoDaChave(key)] ?: continue
            if (candidatas.any { entrada -> mesmoTelefone(numero, entrada.numero) }) return true
        }
        return false
    }

    companion object {
        fun criar(
            contatos: List<ContatoCelular>,
            clientesPorId: Map<String, ClientEntity>,
            conversas: List<MessagingBindingEntity>,
        ): ProcuraPorTelefoneDaConversa? {
            if (contatos.isEmpty() || conversas.isEmpty()) return null
            var temElegivel = false
            val entradas = ArrayList<ConversaComTelefone>()
            for (conversa in conversas) {
                if (isContactPreBlock(conversa)) continue
                val telefones = telefonesComDddDaConversa(conversa, null)
                if (telefones.isEmpty()) continue
                if (!temElegivel) {
                    val dono = conversa.clientId?.let { clientesPorId[it] }
                    if (dono != null && (dono.ehProvisorioDoRobo() || dono.phone.isBlank())) {
                        temElegivel = true
                    }
                }
                for (numero in telefones) {
                    entradas += ConversaComTelefone(conversa, numero)
                }
            }
            if (!temElegivel) return null

            val conversasPorSufixo = HashMap<String, MutableList<ConversaComTelefone>>()
            for (entrada in entradas) {
                for (forma in entrada.numero.formasParaComparar()) {
                    val key = phoneComparisonKey(forma)
                    if (key.length >= DIGITOS_COM_DDD) {
                        conversasPorSufixo.getOrPut(sufixoDaChave(key)) { ArrayList(1) } += entrada
                    }
                }
            }
            if (conversasPorSufixo.isEmpty()) return null

            val contatosPorSufixo = HashMap<String, MutableList<ContatoComTelefone>>()
            for (contato in contatos) {
                val chaveDoNome = contactNameKey(contato.nome)
                for (numero in contato.numeros) {
                    var ultimoSufixo: String? = null
                    for (forma in numero.formasParaComparar()) {
                        val key = phoneComparisonKey(forma)
                        if (key.length < SUFIXO) continue
                        val sufixo = sufixoDaChave(key)
                        if (sufixo == ultimoSufixo) continue
                        ultimoSufixo = sufixo
                        if (sufixo in conversasPorSufixo) {
                            contatosPorSufixo.getOrPut(sufixo) { ArrayList(1) } += ContatoComTelefone(chaveDoNome, numero)
                        }
                    }
                }
            }

            return ProcuraPorTelefoneDaConversa(clientesPorId, conversasPorSufixo, contatosPorSufixo)
        }
    }
}

/**
 * Todos os [contatos] (de um mesmo nome) contam como UMA pessoa: se há mais de um, todos têm exatamente um número e é o mesmo
 * telefone entre todos, comparado par a par com [mesmoTelefoneSemDuvidaDeDdd]. Qualquer outro caso (números diferentes, algum
 * contato com dois números ou sem número, ou um sem DDD contra outro com DDD) devolve falso.
 */
internal fun saoMesmaPessoa(contatos: List<ContatoCelular>): Boolean {
    if (contatos.isEmpty()) return false
    if (contatos.size == 1) return true
    val unicos = contatos.map { it.numeros.singleOrNull() ?: return false }
    for (i in unicos.indices) {
        for (j in i + 1 until unicos.size) {
            if (!mesmoTelefoneSemDuvidaDeDdd(unicos[i], unicos[j])) return false
        }
    }
    return true
}

/**
 * A conversa é PROVADA de outra pessoa: o WhatsApp informou número com DDD ([telefonesComDddDaConversa] sem o cliente),
 * o contato tem ao menos um número comparável, e nenhum número do contato casa ([mesmoTelefone]) com ele nem com o telefone
 * do cadastro ([clienteDaConversa], ignorado se anonimizado). Só o telefone do cadastro diferente não é prova (pode estar velho).
 */
internal fun conversaProvadaDeOutraPessoa(
    contato: ContatoCelular,
    conversa: MessagingBindingEntity,
    clienteDaConversa: ClientEntity?,
): Boolean {
    if (contato.numeros.none { it.formasParaComparar().isNotEmpty() }) return false
    val doWhatsApp = telefonesComDddDaConversa(conversa, clienteDaConversa = null)
    if (doWhatsApp.isEmpty()) return false
    val ativo = clienteDaConversa?.takeIf { it.anonymizedAt == null }
    val telefoneCadastro = ativo?.phone?.let(::contactDisplayName).orEmpty()
    val doCadastro = telefoneCadastro.takeIf { it.isNotEmpty() }?.let { NumeroContato(it, null, 0, null) }
    return contato.numeros.none { n ->
        doWhatsApp.any { mesmoTelefone(n, it) } || (doCadastro != null && mesmoTelefone(n, doCadastro))
    }
}

/**
 * Cruza os contatos do celular com os clientes e as conversas do robô. Função pura: nada de banco, relógio ou tela.
 * A lista volta na mesma ordem dos [contatos].
 *
 * - Telefone igual ao de um cliente: [Reconhecimento.JaECliente] (vale mesmo que o nome seja outro).
 * - Senão, nome igual ao de uma conversa de cliente sem telefone: [Reconhecimento.JaEClientePeloWhatsApp], mas só quando o
 *   nome é de UM contato só e a conversa leva a UM cliente só. Com dúvida, nunca liga: um telefone no cliente errado
 *   não se percebe depois.
 * - Senão, nome igual ao de uma conversa: [Reconhecimento.JaConversou]. Vale também para quem só tem o cadastro PROVISÓRIO do robô
 *   (primeira mensagem, nome não confirmado): em Clientes ele "não é cliente" (D3), então aqui é a dona quem escolhe. Tratá-lo como
 *   cliente gravava o telefone nele sem ninguém marcar a linha.
 * - Senão, sem conversa pelo nome e com a agenda inteira ([truncado] falso), telefone com DDD que casa sem dúvida com a conversa de UM cliente (nome do contato não
 *   repetido, todas as conversas reais casadas são desse cliente e nenhum outro contato da agenda com nome diferente tem o mesmo
 *   número):
 *   - se confirmado sem telefone: [Reconhecimento.JaEClientePeloWhatsApp];
 *   - se provisório do robô (uma conversa real só e telefone compatível): [Reconhecimento.JaConversou] com [ContatoReconhecido.provisorioId]
 *     (continua com escolha na lista por D3, mas já entra em "Já conversaram" e aproveita o cadastro ao virar Cliente).
 * - Senão: [Reconhecimento.Livre].
 *
 * Nomes que não servem para reconhecer (vazio, "Conversa", começando com "~", com cara de número) nunca casam. Marcador
 * de "bloquear antes de escrever" não é conversa. Conversa provada de outra pessoa ([conversaProvadaDeOutraPessoa]) não casa
 * pelo nome. Comparação de nome ignora maiúscula, espaço e marcas invisíveis, mas não tira acento (veja [contactNameKey]).
 */
internal fun reconhecerContatos(
    contatos: List<ContatoCelular>,
    clientes: List<ClientEntity>,
    conversas: List<MessagingBindingEntity>,
    truncado: Boolean,
): List<ContatoReconhecido> {
    // LGPD: o cliente apagado ("Cliente removido") segue na tabela por causa dos pedidos antigos, mas não é cliente de ninguém
    // aqui: não recebe telefone de volta e o contato fica livre para ser cadastrado como pessoa nova.
    val cadastrados = clientes.filter { it.anonymizedAt == null }
    val clientesPorId = cadastrados.associateBy { it.id }
    val porTelefone = ProcuraPorTelefone(cadastrados)
    // Agenda cortada pode deixar de fora outro contato com o mesmo número: a prova pelo telefone da conversa deixa de valer.
    val porTelefoneConversa = if (truncado) null else ProcuraPorTelefoneDaConversa.criar(contatos, clientesPorId, conversas)
    val conversasPorNome: Map<String, List<MessagingBindingEntity>> = conversas
        .filter { !isContactPreBlock(it) && isMatchableLabel(it.displayLabel) }
        .groupBy { contactNameKey(it.displayLabel) }
        .mapValues { (_, lista) -> lista.sortedBy { it.conversationId } }
    val marcadores: Set<String> = conversas.filter { isContactPreBlock(it) }.map { it.conversationId }.toSet()
    val marcadoresPorCliente = HashMap<String, String>()
    for (conversa in conversas) {
        if (!isContactPreBlock(conversa)) continue
        val cid = conversa.clientId ?: continue
        val existente = marcadoresPorCliente[cid]
        if (existente == null || conversa.conversationId < existente) marcadoresPorCliente[cid] = conversa.conversationId
    }
    val conversasPorCliente: Map<String?, Int> = conversas
        .filter { !isContactPreBlock(it) }
        .groupingBy { it.clientId }
        .eachCount()
    val contatosPorNome: Map<String, List<ContatoCelular>> = contatos.groupBy { contactNameKey(it.nome) }
    val nomesRepetidos: Set<String> = contatosPorNome.filterValues { !saoMesmaPessoa(it) }.keys

    return contatos.map { contato ->
        val chaveDoNome = contactNameKey(contato.nome)
        val grupo = contatosPorNome.getValue(chaveDoNome)
        val repetido = chaveDoNome in nomesRepetidos
        val candidatasDoNome = if (isMatchableLabel(contato.nome)) conversasPorNome[chaveDoNome] else null
        val conversasDoNome = if (candidatasDoNome.isNullOrEmpty()) {
            emptyList()
        } else {
            // Só roda para contato cujo nome casa com alguma conversa: ignora a que o WhatsApp provou ser de outra pessoa.
            candidatasDoNome.filterNot { conversa ->
                conversaProvadaDeOutraPessoa(contato, conversa, conversa.clientId?.let { clientesPorId[it] })
            }
        }
        val casamentoPorTelefone = if (!repetido && conversasDoNome.isEmpty()) {
            porTelefoneConversa?.buscar(contato, chaveDoNome, grupo, conversasPorCliente)
        } else {
            null
        }
        val provisorio = if (repetido) null else {
            val candidato = conversasDoNome.singleOrNull()?.clientId?.let { clientesPorId[it] }
                ?: casamentoPorTelefone?.cliente?.takeIf { it.ehProvisorioDoRobo() }
            candidato?.takeIf {
                it.ehProvisorioDoRobo() &&
                    conversasPorCliente[it.id] == 1 &&
                    (it.phone.isBlank() || grupo.all { c -> c.temOTelefone(it.phone) })
            }
        }
        val porTelefoneCliente = porTelefone.cliente(contato, exceto = provisorio?.id)
        val reconhecimento: Reconhecimento = when {
            porTelefoneCliente != null -> Reconhecimento.JaECliente(porTelefoneCliente.id)
            conversasDoNome.isEmpty() -> when {
                casamentoPorTelefone == null -> Reconhecimento.Livre
                casamentoPorTelefone.cliente.ehProvisorioDoRobo() -> Reconhecimento.JaConversou(casamentoPorTelefone.conversaId)
                else -> Reconhecimento.JaEClientePeloWhatsApp(casamentoPorTelefone.cliente.id)
            }
            else -> {
                val donos = conversasDoNome.map { it.clientId }.toSet()
                val dono = donos.singleOrNull()?.let { clientesPorId[it] }
                if (!repetido && dono != null && dono.phone.isBlank() && !dono.ehProvisorioDoRobo()) {
                    Reconhecimento.JaEClientePeloWhatsApp(dono.id)
                } else {
                    Reconhecimento.JaConversou(conversasDoNome.first().conversationId)
                }
            }
        }
        val clienteDoContato = when (reconhecimento) {
            is Reconhecimento.JaECliente -> reconhecimento.clientId
            is Reconhecimento.JaEClientePeloWhatsApp -> reconhecimento.clientId
            is Reconhecimento.JaConversou -> provisorio?.id
            Reconhecimento.Livre -> null
        }
        val marcadorId = if (marcadores.isEmpty()) null else {
            preBlockId(contato.chave).takeIf { it in marcadores }
                ?: (if (!repetido && grupo.size > 1) grupo.firstNotNullOfOrNull { preBlockId(it.chave).takeIf { id -> id in marcadores } } else null)
                ?: clienteDoContato?.let { preBlockId("cliente:$it").takeIf { id -> id in marcadores } ?: marcadoresPorCliente[it] }
        }
        ContatoReconhecido(
            contato = contato,
            reconhecimento = reconhecimento,
            conversaId = conversasDoNome.firstOrNull()?.conversationId
                ?: casamentoPorTelefone?.conversaId.takeIf { reconhecimento !is Reconhecimento.JaECliente },
            marcadorId = marcadorId,
            nomeRepetido = repetido,
            doisNumeros = numerosDiferentes(contato) > 1,
            provisorioId = provisorio?.id.takeIf { reconhecimento is Reconhecimento.JaConversou },
            numeroDoRotulo = casamentoPorTelefone?.numeroUnico.takeIf { reconhecimento is Reconhecimento.JaEClientePeloWhatsApp },
        )
    }
}

private fun ContatoCelular.temOTelefone(telefone: String): Boolean {
    val alvo = NumeroContato(telefone, null, 0, null)
    return numeros.any { mesmoTelefone(it, alvo) }
}

/** Quantos telefones diferentes o contato tem (o mesmo telefone com e sem DDD, +55 ou operadora conta uma vez). */
private fun numerosDiferentes(contato: ContatoCelular): Int {
    val lista = ArrayList<NumeroContato>(contato.numeros.size)
    for (numero in contato.numeros) juntarNumero(lista, numero)
    return lista.size
}

/** Os números nas abas da lista. Todos e Já conversaram acompanham a busca; Escolhidos não (09b). */
internal data class ContatosContagens(val todos: Int, val jaConversaram: Int, val escolhidos: Int)

/** Contatos que a busca deixa passar: pelo nome (sem acento nem maiúscula) ou pelo número (com ou sem máscara, +55 ou 9º dígito). */
internal fun buscarContatos(lista: List<ContatoReconhecido>, busca: String): List<ContatoReconhecido> {
    val termo = busca.trim()
    if (termo.isEmpty()) return lista
    val termoNormalizado = normalizeSearchText(termo)
    val porDigitos = digitsOnly(termo).isNotEmpty() && termoNormalizado.none { it.isLetter() }
    return lista.filter { item ->
        normalizeSearchText(item.contato.nome).contains(termoNormalizado) ||
            item.contato.numeros.any { numero ->
                normalizeSearchText(numero.numero).contains(termoNormalizado) ||
                    (porDigitos && phoneMatchesDigitQuery(numero.numero, termo))
            }
    }
}

/**
 * [escolhidos] são as chaves ([ContatoCelular.chave]) que o dono marcou. Marca de contato que sumiu dos contatos não conta.
 */
internal fun contagensContatos(lista: List<ContatoReconhecido>, busca: String, escolhidos: Set<String>): ContatosContagens {
    val passam = buscarContatos(lista, busca)
    return ContatosContagens(
        todos = passam.size,
        jaConversaram = passam.count { it.conversaId != null },
        escolhidos = lista.count { it.chave in escolhidos },
    )
}
