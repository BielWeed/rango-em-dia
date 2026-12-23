package com.barberflow.app.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migrações do banco `rango-em-dia.db`. Regras: toda migração é ADITIVA (não apaga tabela, coluna nem linha), roda
 * dentro da transação que o Room abre para a atualização do banco (tudo ou nada) e pode rodar de novo sem erro.
 * Sem `fallbackToDestructiveMigration`: um caminho que falte derruba a abertura em vez de apagar a loja do cliente.
 */
object AppMigrations {
    /**
     * 1 -> 2: "Taxa para o resto da cidade" (`store_settings.cityDeliveryFeeCents`, centavos). `NULL` = em branco
     * (a loja só atende os bairros da lista, igual a antes); `0` é entrega grátis. As linhas que já existem ficam
     * como estão e passam a ler o campo novo como `NULL`.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "store_settings", "cityDeliveryFeeCents", "INTEGER")
        }
    }

    /**
     * 2 -> 3: contagem de estoque por embalagem (`product_variants.stockCount` e `product_variants.stockSetAt`).
     * `NULL` em ambos = contagem desligada (as variações já existentes continuam se comportando igual a antes).
     */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "product_variants", "stockCount", "INTEGER")
            addColumnIfMissing(db, "product_variants", "stockSetAt", "INTEGER")
        }
    }

    /**
     * 3 -> 4: a pausa da conversa volta sozinha 1 hora depois da última fala do dono (`messaging_bindings.pausedAt`, ms;
     * `0` = nunca volta sozinha). Nenhuma linha some e nenhuma coluna antiga muda. As pausas que já existem (pausada e não
     * bloqueada) ganham 1 hora A PARTIR DA ATUALIZAÇÃO (não temos a hora da fala antiga); conversa não pausada e conversa
     * bloqueada ficam em `0`. A carimbada só acontece junto com a criação da coluna: rodar de novo não mexe em nada.
     *
     * Exceção: pedido que está com a loja e ainda sem resposta que a 0.2.x pausou por limite por conversa
     * (`pause(needsAttention = true)` deixa `invalidStreak >= 3` com a sessão em HANDOFF ou HUMAN) continua em `0`, pausa
     * permanente como antes; com hora, uma hora depois da atualização o robô voltaria e responderia por cima do pedido.
     * Quando a loja falar, a fala dela grava a hora. O limite de `3` é `OperationalMessageProcessor.LOOP_BREAKER_LIMIT`
     * (copiado aqui porque uma migração não pode depender do código vivo).
     */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (addColumnIfMissing(db, "messaging_bindings", "pausedAt", "INTEGER NOT NULL DEFAULT 0")) {
                db.execSQL(
                    "UPDATE messaging_bindings SET pausedAt = CAST(strftime('%s','now') AS INTEGER) * 1000 " +
                        "WHERE paused = 1 AND blocked = 0 AND NOT (invalidStreak >= 3 AND conversationId IN " +
                        "(SELECT conversationId FROM conversation_sessions WHERE step IN ('HANDOFF', 'HUMAN')))",
                )
            }
        }
    }

    /**
     * 4 -> 5: o pedido do restaurante. Os pedidos que já existem são todos de entrega, sem observação, sem previsão em hora do
     * relógio e sem o detalhe da linha (`NULL`: "Repetir o último" avisa que aquele item não abre mais).
     */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "orders", "recebimento", "TEXT NOT NULL DEFAULT 'ENTREGA'")
            addColumnIfMissing(db, "orders", "observacao", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "orders", "previsaoDe", "INTEGER")
            addColumnIfMissing(db, "orders", "previsaoAte", "INTEGER")
            addColumnIfMissing(db, "order_items", "detailsJson", "TEXT")
        }
    }

    /** 5 -> 6: a tabela do restaurante (cardápio, retirada, pausa e "fechar agora"). Nasce vazia; nada que existe muda. */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `restaurante` (`singleton` INTEGER NOT NULL, `cardapioJson` TEXT, `entregaAtiva` INTEGER NOT NULL, " +
                    "`retiradaAtiva` INTEGER NOT NULL, `retiradaMinMinutes` INTEGER NOT NULL, `retiradaMaxMinutes` INTEGER NOT NULL, " +
                    "`enderecoDaCasa` TEXT NOT NULL, `fechadaPelaCasa` TEXT, `pausadaAte` INTEGER, `umPorVez` INTEGER NOT NULL, PRIMARY KEY(`singleton`))",
            )
        }
    }

    /** 6 -> 7: "+15 min" no prazo e "Aceitar e mandar para a cozinha". Nenhuma casa nasce atrasada; nada que existe muda. */
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "restaurante", "atrasoMinutes", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "restaurante", "atrasoAte", "INTEGER")
            addColumnIfMissing(db, "restaurante", "mandarParaCozinha", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "restaurante", "telefoneDaCozinha", "TEXT NOT NULL DEFAULT ''")
        }
    }

    /**
     * 7 -> 8: data de criação em `outbox` (`0` = linha antiga sem data) e índices para consultas por conversa/estado
     * em `outbox` e por cliente em `messaging_bindings`. Aditiva e idempotente.
     */
    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "outbox", "createdAt", "INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_conversationId_state` ON `outbox` (`conversationId`, `state`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_state` ON `outbox` (`state`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_messaging_bindings_clientId` ON `messaging_bindings` (`clientId`)")
            for (coluna in listOf("acceptedAt", "deliveredAt", "cancelledAt")) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_orders_$coluna` ON `orders` (`$coluna`)")
            }
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)

    /** Devolve `true` quando a coluna foi criada agora, `false` quando já existia. */
    private fun addColumnIfMissing(db: SupportSQLiteDatabase, table: String, column: String, type: String): Boolean {
        val exists = db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            var found = false
            while (!found) {
                if (!cursor.moveToNext()) break
                found = cursor.getString(nameIndex) == column
            }
            found
        }
        if (!exists) db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $type")
        return !exists
    }
}
