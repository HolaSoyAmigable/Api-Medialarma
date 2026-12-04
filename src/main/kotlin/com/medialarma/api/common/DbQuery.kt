package com.medialarma.api.common

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * Ejecuta un bloque dentro de una transacción de Exposed, en un hilo de Dispatchers.IO.
 * JDBC es bloqueante: si corriera en los hilos de Netty, frenaría la atención de otras peticiones.
 */
suspend fun <T> Database.dbQuery(block: JdbcTransaction.() -> T): T =
    withContext(Dispatchers.IO) {
        transaction(this@dbQuery) { block() }
    }