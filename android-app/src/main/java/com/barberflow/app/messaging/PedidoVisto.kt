package com.barberflow.app.messaging

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Quem já olhou cada pedido e que toque ninguém ouviu. Calar não é ver: encostar no celular para o barulho não prova que alguém leu.
 *
 * Fica num arquivo pequeno, fora do banco: o código do pedido (sorteado, nada do cliente) e uma hora. Perder o arquivo faz tocar de
 * novo, nunca calar. Escrevem nele a tela, o robô e o alarme, às vezes juntos: cada pedido tem a própria linha e tudo passa por uma trava.
 */
internal object PedidoVisto {
    private const val ARQUIVO = "pedido_visto"
    private const val VISTO = "visto:"
    private const val DEVENDO = "devendo:"
    private const val AVISAR = "avisar:"
    private const val CURTO = "curto:"

    /** Muda toda vez que alguém vê um pedido: a tela Pedidos refaz a conta dos toques. */
    val vistos = MutableStateFlow(0)

    private fun marcas(context: Context): SharedPreferences = (context.applicationContext ?: context).getSharedPreferences(ARQUIVO, Context.MODE_PRIVATE)

    /** Alguém viu este pedido. Vale a primeira vez: é dela que se contam os 10 minutos. */
    @Synchronized
    fun ver(context: Context, id: String, agora: Long = System.currentTimeMillis()) {
        val marcas = marcas(context)
        if (marcas.contains(VISTO + id)) return
        marcas.edit().putLong(VISTO + id, agora).apply()
        vistos.value++
    }

    /** Abriu o app pelo aviso de um pedido novo. O lembrete vale por todos e não diz qual foi visto: não marca. Aceita qualquer intenção. */
    fun tocouNoAviso(context: Context, intent: Intent?, agora: Long = System.currentTimeMillis()) {
        val endereco = intent?.data?.takeIf { it.scheme == "rangoemdia" && it.authority == "pedido" } ?: return
        OrderAlerts.pedidoNovoDe(endereco.lastPathSegment)?.let { ver(context, it, agora) }
    }

    fun vistoEm(context: Context, id: String): Long? = marcas(context).run { if (contains(VISTO + id)) getLong(VISTO + id, 0L) else null }

    fun foiVisto(context: Context, id: String): Boolean = marcas(context).contains(VISTO + id)

    /** Este pedido já provocou o toque curto dele: cada um provoca um só. */
    fun deuCurto(context: Context, id: String, agora: Long) = marcas(context).edit().putLong(CURTO + id, agora).apply()

    fun curtoDado(context: Context, id: String): Boolean = marcas(context).contains(CURTO + id)

    /** Um toque destes pedidos saiu. O que saiu [mudo] não conta como dado: fica devendo, desde a primeira vez, até um ser ouvido. */
    @Synchronized
    fun tocou(context: Context, ids: Collection<String>, mudo: Boolean, agora: Long = System.currentTimeMillis()) {
        val marcas = marcas(context)
        val mudam = ids.filter { marcas.contains(DEVENDO + it) != mudo }
        if (mudam.isEmpty()) return
        val editor = marcas.edit()
        for (id in mudam) if (mudo) editor.putLong(DEVENDO + id, agora) else editor.remove(DEVENDO + id)
        editor.apply()
    }

    /** Pedidos com toque que ninguém ouviu, e desde quando. */
    fun devendo(context: Context): Map<String, Long> = horas(marcas(context), DEVENDO)

    /** O pedido vai ser gravado e ainda não avisou ([AvisoRecuperavel]). Só volta com a anotação no disco: o app pode morrer em seguida. */
    fun vaiAvisar(context: Context, id: String, agora: Long) {
        marcas(context).edit().putLong(AVISAR + id, agora).commit()
    }

    fun avisado(context: Context, id: String) {
        marcas(context).edit().remove(AVISAR + id).commit()
    }

    /** Pedidos gravados, ou quase, cujo aviso ainda não saiu, e desde quando. */
    fun porAvisar(context: Context): Map<String, Long> = horas(marcas(context), AVISAR)

    /** Fica só o que ainda espera a casa. Marca feita depois de [agora], a hora em que [esperando] foi lido, é de pedido que a lista não conhecia. */
    @Synchronized
    fun podar(context: Context, esperando: Set<String>, agora: Long) {
        val marcas = marcas(context)
        val sobram = listOf(VISTO, DEVENDO, CURTO).flatMap { tipo -> horas(marcas, tipo).filter { (id, em) -> id !in esperando && em <= agora }.keys.map { tipo + it } }
        if (sobram.isNotEmpty()) marcas.edit().apply { sobram.forEach(::remove) }.apply()
    }

    /** Apagou os dados ou restaurou uma cópia. */
    @Synchronized
    fun esquecerTudo(context: Context) {
        marcas(context).edit().clear().commit()
    }

    private fun horas(marcas: SharedPreferences, tipo: String): Map<String, Long> =
        marcas.all.entries.filter { it.key.startsWith(tipo) }.associate { it.key.removePrefix(tipo) to (it.value as? Long ?: 0L) }
}
