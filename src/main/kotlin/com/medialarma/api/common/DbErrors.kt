package com.medialarma.api.common

import java.sql.SQLException

private const val UNIQUE_VIOLATION = "23505"
private const val FOREIGN_KEY_VIOLATION = "23503"

/** Indica si el error (o alguna de sus causas) es una violación de unicidad de PostgreSQL. */
fun Throwable.isUniqueViolation(): Boolean = hasSqlState(UNIQUE_VIOLATION)

/**
 * Indica si el error es una violación de clave foránea de PostgreSQL. En la práctica significa que el registro
 * referenciado ya no existe, por ejemplo el usuario de un access token cuya cuenta fue borrada.
 */
fun Throwable.isForeignKeyViolation(): Boolean = hasSqlState(FOREIGN_KEY_VIOLATION)

private fun Throwable.hasSqlState(state: String): Boolean =
    generateSequence(this) { it.cause }
        .take(10)
        .any { it is SQLException && it.sqlState == state }