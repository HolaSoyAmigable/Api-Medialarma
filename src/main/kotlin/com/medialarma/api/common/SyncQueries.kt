package com.medialarma.api.common

import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import java.time.OffsetDateTime
import java.util.UUID

/** Las columnas que toda tabla sincronizable debe tener. */
class SyncColumns(
    val userId: Column<UUID>,
    val id: Column<UUID>,
    val updatedAt: Column<OffsetDateTime>,
    val deletedAt: Column<OffsetDateTime?>,
)

/**
 * Comparación de filas de SQL: (updated_at, id) > (?, ?).
 * Exposed no la trae, así que se escribe como operador propio; los valores van como parámetros.
 */
private class RowGreaterThanOp(
    private val timeColumn: Column<OffsetDateTime>,
    private val time: OffsetDateTime,
    private val idColumn: Column<UUID>,
    private val id: UUID,
) : Op<Boolean>() {
    override fun toQueryBuilder(queryBuilder: QueryBuilder) {
        queryBuilder.append("(")
        queryBuilder.append(timeColumn)
        queryBuilder.append(", ")
        queryBuilder.append(idColumn)
        queryBuilder.append(") > (")
        queryBuilder.registerArgument(timeColumn, time)
        queryBuilder.append(", ")
        queryBuilder.registerArgument(idColumn, id)
        queryBuilder.append(")")
    }
}

/**
 * Devuelve una página de la tabla, siempre filtrada por [userId] y ordenada por (updated_at, id).
 * Debe llamarse dentro de dbQuery { }. [extraFilter] permite añadir filtros propios del recurso
 * (por ejemplo medicationId en horarios).
 */
fun <T> Table.fetchSyncPage(
    columns: SyncColumns,
    userId: UUID,
    query: SyncQuery,
    extraFilter: Op<Boolean>? = null,
    mapRow: (ResultRow) -> T,
    cursorOf: (T) -> SyncCursor,
): Page<T> {
    var predicate: Op<Boolean> = columns.userId eq userId

    val since = query.updatedSince
    if (since != null) {
        predicate = predicate and (columns.updatedAt greaterEq since.toUtcOffset())
    }
    val cursor = query.cursor
    if (cursor != null) {
        predicate = predicate and RowGreaterThanOp(columns.updatedAt, cursor.updatedAt.toUtcOffset(), columns.id, cursor.id)
    }
    if (!query.includeDeleted) {
        predicate = predicate and columns.deletedAt.isNull()
    }
    if (extraFilter != null) {
        predicate = predicate and extraFilter
    }

    // Se pide una fila de más: si llega, existe una página siguiente.
    val rows = selectAll()
        .where { predicate }
        .orderBy(columns.updatedAt to SortOrder.ASC, columns.id to SortOrder.ASC)
        .limit(query.limit + 1)
        .map(mapRow)

    val hasMore = rows.size > query.limit
    val items = if (hasMore) rows.take(query.limit) else rows
    return Page(items, if (hasMore) cursorOf(items.last()) else null)
}