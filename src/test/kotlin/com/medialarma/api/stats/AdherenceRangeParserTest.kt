package com.medialarma.api.stats

import com.medialarma.api.common.AppException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AdherenceRangeParserTest {

    private fun parse(vararg params: Pair<String, String>): AdherenceRange {
        val map = params.toMap()
        return AdherenceRangeParser.parse { map[it] }
    }

    private fun failures(vararg params: Pair<String, String>): List<Pair<String, String>> =
        assertFailsWith<AppException.Validation> { parse(*params) }.details.orEmpty().map { it.field to it.issue }

    @Test
    fun `un rango valido se lee tal cual`() {
        val range = parse("from" to "2026-10-01T00:00:00Z", "to" to "2026-11-01T00:00:00Z")

        assertEquals(Instant.parse("2026-10-01T00:00:00Z"), range.from)
        assertEquals(Instant.parse("2026-11-01T00:00:00Z"), range.to)
    }

    @Test
    fun `from y to son obligatorios y se reportan juntos`() {
        val issues = failures()

        assertEquals(listOf("from", "to"), issues.map { it.first })
    }

    @Test
    fun `un instante mal escrito señala solo ese campo`() {
        assertEquals(listOf("from"), failures("from" to "ayer", "to" to "2026-11-01T00:00:00Z").map { it.first })
        assertEquals(listOf("to"), failures("from" to "2026-10-01T00:00:00Z", "to" to "2026-11-01").map { it.first })
        assertEquals(listOf("from", "to"), failures("from" to "", "to" to "x").map { it.first })
    }

    @Test
    fun `to debe ser posterior a from`() {
        val same = "2026-10-01T00:00:00Z"

        assertEquals(listOf("to"), failures("from" to same, "to" to same).map { it.first })
        assertEquals(listOf("to"), failures("from" to "2026-11-01T00:00:00Z", "to" to "2026-10-01T00:00:00Z").map { it.first })
    }

    @Test
    fun `el rango puede durar hasta 366 dias exactos pero no mas`() {
        val from = "2026-01-01T00:00:00Z"
        // 2026-01-01 + 366 dias = 2027-01-02.
        assertEquals(Instant.parse("2027-01-02T00:00:00Z"), parse("from" to from, "to" to "2027-01-02T00:00:00Z").to)

        val issues = failures("from" to from, "to" to "2027-01-02T00:00:01Z")
        assertEquals(listOf("to"), issues.map { it.first })
        assertEquals("El rango no puede superar 366 días", issues.single().second)
    }
}
