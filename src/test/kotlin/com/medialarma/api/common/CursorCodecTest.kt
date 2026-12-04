package com.medialarma.api.common

import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CursorCodecTest {

    private val id = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7")

    private fun base64(text: String) =
        Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())

    @Test
    fun `codificar y decodificar no pierde precision de microsegundos`() {
        val cursor = SyncCursor(Instant.parse("2026-10-30T15:04:05.123456Z"), id)

        assertEquals(cursor, CursorCodec.decode(CursorCodec.encode(cursor)))
    }

    @Test
    fun `el cursor solo contiene caracteres seguros para una URL`() {
        val encoded = CursorCodec.encode(SyncCursor(Instant.parse("2026-10-30T15:04:05Z"), id))

        assertTrue(Regex("[A-Za-z0-9_-]+").matches(encoded))
    }

    @Test
    fun `un cursor invalido devuelve null`() {
        val invalid = listOf(
            "",
            "no-es-base64!!",
            base64("sin-separador"),
            base64("abc|$id"),
            base64("123|no-es-un-uuid"),
            base64("1|$id|extra"),
        )

        invalid.forEach { assertNull(CursorCodec.decode(it), "Debía ser inválido: '$it'") }
    }
}