package com.medialarma.api.intakes

import com.medialarma.api.common.AppException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class IntakeValidationTest {

    private val intakeId = UUID.randomUUID().toString()
    private val medicationId = UUID.randomUUID().toString()
    private val scheduleId = UUID.randomUUID().toString()
    private val scheduledAt = "2026-10-30T14:00:00Z"
    private val takenAt = "2026-10-30T14:05:12Z"

    private fun request(
        id: String? = intakeId,
        medicationId: String? = this.medicationId,
        scheduleId: String? = null,
        scheduledAt: String? = this.scheduledAt,
        status: String = "TAKEN",
        takenAt: String? = this.takenAt,
    ) = IntakeRequest(id, medicationId, scheduleId, scheduledAt, status, takenAt)

    private fun failedFields(block: () -> Unit): List<String> =
        assertFailsWith<AppException.Validation> { block() }.details.orEmpty().map { it.field }

    // ---- POST ----

    @Test
    fun `una toma TAKEN valida produce los datos normalizados`() {
        val result = request(scheduleId = scheduleId).validateForCreate()

        assertEquals(intakeId, result.id.toString())
        assertEquals(medicationId, result.medicationId.toString())
        assertEquals(scheduleId, result.scheduleId.toString())
        assertEquals(Instant.parse(scheduledAt), result.scheduledAt)
        assertEquals(IntakeStatus.TAKEN, result.input.status)
        assertEquals(Instant.parse(takenAt), result.input.takenAt)
    }

    @Test
    fun `SKIPPED y MISSED sin takenAt son validos y scheduleId es opcional`() {
        listOf("SKIPPED", "MISSED").forEach { status ->
            val result = request(status = status, takenAt = null).validateForCreate()

            assertEquals(IntakeStatus.valueOf(status), result.input.status)
            assertNull(result.input.takenAt)
            assertNull(result.scheduleId)
        }
    }

    @Test
    fun `takenAt es obligatorio cuando el estado es TAKEN`() {
        assertEquals(listOf("takenAt"), failedFields { request(status = "TAKEN", takenAt = null).validateForCreate() })
    }

    @Test
    fun `takenAt debe ser null cuando el estado no es TAKEN`() {
        listOf("SKIPPED", "MISSED").forEach { status ->
            assertEquals(listOf("takenAt"), failedFields { request(status = status, takenAt = takenAt).validateForCreate() }, status)
        }
    }

    @Test
    fun `un estado fuera de la lista o con otras mayusculas es invalido`() {
        listOf("taken", "Taken", "DONE", "").forEach { status ->
            assertEquals(listOf("status"), failedFields { request(status = status, takenAt = null).validateForCreate() }, status)
        }
    }

    @Test
    fun `los instantes deben ser ISO 8601`() {
        assertEquals(listOf("scheduledAt"), failedFields { request(scheduledAt = "ayer").validateForCreate() })
        assertEquals(listOf("takenAt"), failedFields { request(takenAt = "30/10/2026").validateForCreate() })
        assertEquals(listOf("scheduledAt"), failedFields { request(scheduledAt = "2026-10-30").validateForCreate() })
    }

    @Test
    fun `los instantes se truncan a milisegundos`() {
        val result = request(scheduledAt = "2026-10-30T14:00:00.123456789Z").validateForCreate()

        assertEquals(Instant.parse("2026-10-30T14:00:00.123Z"), result.scheduledAt)
    }

    @Test
    fun `un cuerpo vacio reporta los campos obligatorios en orden`() {
        val fields = failedFields { IntakeRequest().validateForCreate() }

        assertEquals(listOf("id", "medicationId", "scheduledAt", "status"), fields)
    }

    @Test
    fun `los identificadores deben ser UUID canonicos`() {
        assertEquals(listOf("id"), failedFields { request(id = "123").validateForCreate() })
        assertEquals(listOf("medicationId"), failedFields { request(medicationId = "abc").validateForCreate() })
        assertEquals(listOf("scheduleId"), failedFields { request(scheduleId = "abc").validateForCreate() })
        assertEquals(listOf("scheduleId"), failedFields { request(scheduleId = "").validateForCreate() })
    }

    @Test
    fun `reporta todos los campos invalidos a la vez`() {
        val fields = failedFields {
            request(id = "x", medicationId = "y", scheduleId = "z", scheduledAt = "w", status = "v", takenAt = null)
                .validateForCreate()
        }

        assertEquals(listOf("id", "medicationId", "scheduleId", "scheduledAt", "status"), fields)
    }

    // ---- PUT ----

    @Test
    fun `en PUT solo status y takenAt son necesarios`() {
        val update = request(id = null, medicationId = null, scheduledAt = null).validateForUpdate(UUID.randomUUID())

        assertEquals(IntakeStatus.TAKEN, update.input.status)
        assertNull(update.medicationId)
        assertNull(update.scheduleId)
        assertNull(update.scheduledAt)
    }

    @Test
    fun `en PUT los campos opcionales se conservan para compararlos con lo guardado`() {
        val pathId = UUID.fromString(intakeId)

        val update = request(scheduleId = scheduleId).validateForUpdate(pathId)

        assertEquals(medicationId, update.medicationId.toString())
        assertEquals(scheduleId, update.scheduleId.toString())
        assertEquals(Instant.parse(scheduledAt), update.scheduledAt)
    }

    @Test
    fun `en PUT un id distinto al de la ruta o invalido da error en id`() {
        val pathId = UUID.randomUUID()

        assertEquals(listOf("id"), failedFields { request().validateForUpdate(pathId) })
        assertEquals(listOf("id"), failedFields { request(id = "no-uuid").validateForUpdate(pathId) })
    }

    @Test
    fun `en PUT se validan los opcionales y la regla de takenAt igual que en POST`() {
        val pathId = UUID.randomUUID()

        val fields = failedFields {
            request(id = null, medicationId = "a", scheduleId = "b", scheduledAt = "c", status = "SKIPPED", takenAt = takenAt)
                .validateForUpdate(pathId)
        }

        assertEquals(listOf("medicationId", "scheduleId", "scheduledAt", "takenAt"), fields)
    }
}
