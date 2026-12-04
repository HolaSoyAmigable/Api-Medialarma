package com.medialarma.api.common

import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SyncQueryParserTest {

    private fun parse(vararg params: Pair<String, String>): SyncQuery {
        val map = params.toMap()
        return SyncQueryParser.parse { map[it] }
    }

    private fun invalidFields(vararg params: Pair<String, String>): List<String> =
        assertFailsWith<AppException.Validation> { parse(*params) }
            .details.orEmpty().map { it.field }

    @Test
    fun `sin parametros usa los valores por defecto`() {
        val query = parse()

        assertEquals(50, query.limit)
        assertNull(query.cursor)
        assertNull(query.updatedSince)
        assertEquals(false, query.includeDeleted)
    }

    @Test
    fun `acepta valores validos`() {
        val cursor = SyncCursor(Instant.parse("2026-10-30T15:04:05Z"), UUID.randomUUID())

        val query = parse(
            "limit" to "100",
            "cursor" to CursorCodec.encode(cursor),
            "updatedSince" to "2026-10-01T00:00:00Z",
            "includeDeleted" to "TRUE",
        )

        assertEquals(100, query.limit)
        assertEquals(cursor, query.cursor)
        assertEquals(Instant.parse("2026-10-01T00:00:00Z"), query.updatedSince)
        assertEquals(true, query.includeDeleted)
    }

    @Test
    fun `limit fuera de rango o no numerico es invalido`() {
        listOf("0", "101", "-5", "abc", "").forEach { value ->
            assertEquals(listOf("limit"), invalidFields("limit" to value), "limit=$value")
        }
    }

    @Test
    fun `cursor, updatedSince e includeDeleted invalidos se reportan`() {
        assertEquals(listOf("cursor"), invalidFields("cursor" to "basura"))
        assertEquals(listOf("updatedSince"), invalidFields("updatedSince" to "ayer"))
        assertEquals(listOf("includeDeleted"), invalidFields("includeDeleted" to "si"))
    }

    @Test
    fun `reporta todos los problemas juntos y en orden`() {
        val fields = invalidFields(
            "limit" to "0",
            "cursor" to "basura",
            "updatedSince" to "ayer",
            "includeDeleted" to "si",
        )

        assertEquals(listOf("limit", "cursor", "updatedSince", "includeDeleted"), fields)
    }
}