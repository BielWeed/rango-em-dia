package com.barberflow.app.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.cardapio.Recebimento
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Banco 4 -> 5, montado do `4.json` selado: o pedido antigo continua igual e vira "entrega, sem observação". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PedidoDoRestauranteMigrationTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val name = "migration-pedido-do-restaurante.db"

    @Before fun setUp() { context.deleteDatabase(name) }
    @After fun tearDown() { context.deleteDatabase(name) }

    private fun esquema(versao: Int): JSONObject {
        val relativo = "schemas/com.barberflow.app.data.AppDatabase/$versao.json"
        return JSONObject((File(relativo).takeIf { it.isFile } ?: File("android-app/$relativo")).readText(Charsets.UTF_8)).getJSONObject("database")
    }

    private fun criar(versao: Int, semear: (SupportSQLiteDatabase) -> Unit) {
        val e = esquema(versao); val comandos = ArrayList<String>(); val tabelas = e.getJSONArray("entities")
        for (i in 0 until tabelas.length()) {
            val t = tabelas.getJSONObject(i); val nome = t.getString("tableName")
            comandos += t.getString("createSql").replace("\${TABLE_NAME}", nome)
            t.optJSONArray("indices")?.let { x -> for (j in 0 until x.length()) comandos += x.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", nome) }
        }
        e.getJSONArray("setupQueries").let { q -> for (i in 0 until q.length()) comandos += q.getString(i) }
        val ajudante = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(object : SupportSQLiteOpenHelper.Callback(versao) {
                override fun onCreate(db: SupportSQLiteDatabase) = comandos.forEach(db::execSQL)
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build(),
        )
        semear(ajudante.writableDatabase); ajudante.close()
    }

    private fun abrir() = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(*AppMigrations.ALL).allowMainThreadQueries().build()

    @Test fun oPedidoAntigoContinuaIgual() {
        criar(4) { db ->
            db.execSQL(
                "INSERT INTO orders (id, orderNumber, clientId, conversationId, status, subtotalCents, depositTotalCents, deliveryFeeCents, totalCents, paymentMethod, " +
                    "cashChangeForCents, pixPrepayRequired, neighborhoodId, neighborhoodName, deliveryAddress, deliveryReference, hasLocationPin, customerNameSnapshot, " +
                    "customerPhoneSnapshot, isNewCustomer, containsAlcohol, age18ConfirmedAt, needsBottleExchange, estimatedDeliveryLabel, createdAt) VALUES " +
                    "('o1', 7, 'c1', 'conv', 'NEW', 6490, 0, 700, 7190, 'CASH', 10000, 0, 'b1', 'Centro', 'Rua A, 1', 'portão', 0, 'Ana', '34999990000', 1, 1, 5, 0, '30 a 45 min', 1000)",
            )
            db.execSQL(
                "INSERT INTO order_items (id, orderId, productId, variantId, productNameSnapshot, variantLabelSnapshot, temperature, quantity, unitPriceCents, lineTotalCents, " +
                    "isAlcoholicSnapshot, hasReturnableDepositSnapshot, customerBringsDeposit, depositUnitCentsSnapshot, depositLineTotalCents) VALUES " +
                    "('o1:0', 'o1', 'p', 'v', 'Heineken', 'Fardo', 'COLD', 1, 6490, 6490, 1, 0, NULL, 0, 0)",
            )
        }
        val db = abrir()
        try {
            val lido = runBlocking { OrderStore(db).order("o1") }!!
            assertEquals(7, db.openHelper.writableDatabase.version)
            assertEquals(listOf(7, 7_190L, 10_000L, "Rua A, 1", "Ana"), listOf(lido.order.orderNumber, lido.order.totalCents, lido.order.cashChangeForCents, lido.order.deliveryAddress, lido.order.customerNameSnapshot))
            assertEquals(Recebimento.ENTREGA, lido.order.recebimento); assertEquals("", lido.order.observacao); assertNull(lido.order.previsaoDe); assertNull(lido.order.previsaoAte)
            assertEquals("Heineken", lido.items.single().productNameSnapshot); assertNull(lido.items.single().detailsJson)
        } finally { db.close() }
    }

    /** 5 -> 6: a tabela do restaurante nasce vazia, a casa vale com os padrões e os ajustes da loja não mudam. */
    @Test fun aTabelaDoRestauranteNasceVazia() {
        criar(5) { db ->
            db.execSQL("INSERT INTO neighborhoods (id, name, deliveryFeeCents, sortOrder, active) VALUES ('b1', 'Centro', 700, 0, 1)")
        }
        val db = abrir()
        try {
            assertNull(runBlocking { db.restaurante().casa() })
            assertEquals("Centro", runBlocking { db.store().neighborhoods() }.single().name)
            runBlocking { db.restaurante().salvar(RestauranteEntity(retiradaAtiva = true, enderecoDaCasa = "Rua do Mercado, 10", umPorVez = false)) }
            assertEquals("Rua do Mercado, 10", runBlocking { db.restaurante().casa() }!!.enderecoDaCasa)
            assertEquals(false, runBlocking { db.restaurante().casa() }!!.umPorVez)
        } finally { db.close() }
    }

    /** 6 -> 7: a casa que já estava montada continua igual, sem atraso nenhum. */
    @Test fun aCasaMontadaNaoNasceAtrasada() {
        criar(6) { db ->
            db.execSQL(
                "INSERT INTO restaurante (singleton, cardapioJson, entregaAtiva, retiradaAtiva, retiradaMinMinutes, retiradaMaxMinutes, enderecoDaCasa, fechadaPelaCasa, pausadaAte, umPorVez) " +
                    "VALUES (1, '{\"v\":1}', 1, 1, 15, 25, 'Rua do Mercado, 10', 'SEMPRE', -1, 0)",
            )
        }
        val db = abrir()
        try {
            assertEquals(
                RestauranteEntity(1, "{\"v\":1}", true, true, 15, 25, "Rua do Mercado, 10", "SEMPRE", -1L, false, atrasoMinutes = 0, atrasoAte = null),
                runBlocking { db.restaurante().casa() },
            )
        } finally { db.close() }
    }

    /** O Room confere sozinho as colunas ao abrir; isto garante que o arquivo 7.json guardado é o do código. */
    @Test fun bancoNovoEBancoAtualizadoTemAsMesmasColunas() {
        fun colunas(db: AppDatabase, tabela: String) = db.openHelper.writableDatabase.query("PRAGMA table_info($tabela)").use { c -> buildSet { while (c.moveToNext()) add(listOf(c.getString(1), c.getString(2), c.getString(3), c.getString(4))) } }
        criar(4) {}
        val atualizado = abrir(); val velhas = listOf("orders", "order_items", "restaurante").map { colunas(atualizado, it) }; atualizado.close()
        context.deleteDatabase(name)
        val novo = abrir(); val novas = listOf("orders", "order_items", "restaurante").map { colunas(novo, it) }; novo.close()
        assertEquals(novas, velhas)
        for ((i, tabela) in listOf("orders", "order_items", "restaurante").withIndex()) {
            val campos = esquema(7).getJSONArray("entities").let { a -> (0 until a.length()).map(a::getJSONObject) }.first { it.getString("tableName") == tabela }.getJSONArray("fields")
            assertEquals(tabela, novas[i].map { it[0] }.toSet(), (0 until campos.length()).map { campos.getJSONObject(it).getString("columnName") }.toSet())
        }
    }
}
