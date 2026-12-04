package com.medialarma.api.schedules

import com.medialarma.api.common.AppException
import java.time.LocalTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ScheduleValidationTest {

    private val scheduleId = UUID.randomUUID().toString()
    private val medicationId = UUID.randomUUID().toString()

    private fun request(
        id: String? = scheduleId,
        medicationId: String? = this.medicationId,
        timeOfDay: String = "08:00",
        daysOfWeek: List<Int> = listOf(1, 2, 3, 4, 5),
    ) = ScheduleRequest(id, medicationId, timeOfDay, daysOfWeek)

    private fun failedFields(block: () -> Unit): List<String> =
        assertFailsWith<AppException.Validation> { block() }.details.orEmpty().map { it.field }

    @Test
    fun `una peticion valida produce los datos normalizados`() {
        val result = request(timeOfDay = " 22:30 ", daysOfWeek = listOf(5, 1, 3)).validateForCreate()

        assertEquals(scheduleId, result.id.toString())
        assertEquals(medicationId, result.medicationId.toString())
        assertEquals(LocalTime.of(22, 30), result.input.timeOfDay)
        assertEquals(listOf(1, 3, 5), result.input.daysOfWeek)
    }

    @Test
    fun `un cuerpo vacio reporta todos los campos obligatorios en orden`() {
        val fields = failedFields { ScheduleRequest().validateForCreate() }

        assertEquals(listOf("id", "medicationId", "timeOfDay", "daysOfWeek"), fields)
    }

    @Test
    fun `id y medicationId deben ser UUID canonicos`() {
        assertEquals(listOf("id"), failedFields { request(id = "123").validateForCreate() })
        assertEquals(listOf("medicationId"), failedFields { request(medicationId = "abc").validateForCreate() })
    }

    @Test
    fun `la hora debe ser HH-mm de 24 horas`() {
        listOf("8:00", "24:00", "12:60", "08:00:30", "0800", "8am", "").forEach { raw ->
            assertEquals(listOf("timeOfDay"), failedFields { request(timeOfDay = raw).validateForCreate() }, raw)
        }
        listOf("00:00", "08:05", "23:59").forEach { raw ->
            assertEquals(LocalTime.parse(raw), request(timeOfDay = raw).validateForCreate().input.timeOfDay)
        }
    }

    @Test
    fun `los dias no pueden estar vacios, repetidos ni fuera de 1 a 7`() {
        listOf(emptyList(), listOf(0), listOf(8), listOf(-1, 2), listOf(1, 1), listOf(1, 2, 2)).forEach { days ->
            assertEquals(listOf("daysOfWeek"), failedFields { request(daysOfWeek = days).validateForCreate() }, "$days")
        }
    }

    @Test
    fun `reporta todos los campos invalidos a la vez`() {
        val fields = failedFields {
            request(id = "x", medicationId = "y", timeOfDay = "99:99", daysOfWeek = emptyList()).validateForCreate()
        }

        assertEquals(listOf("id", "medicationId", "timeOfDay", "daysOfWeek"), fields)
    }

    @Test
    fun `en PUT id y medicationId son opcionales`() {
        val update = request(id = null, medicationId = null).validateForUpdate(UUID.randomUUID())

        assertNull(update.medicationId)
        assertEquals(LocalTime.of(8, 0), update.input.timeOfDay)
    }

    @Test
    fun `en PUT un id distinto al de la ruta o invalido da error en id`() {
        val pathId = UUID.randomUUID()

        assertEquals(listOf("id"), failedFields { request(id = UUID.randomUUID().toString()).validateForUpdate(pathId) })
        assertEquals(listOf("id"), failedFields { request(id = "no-uuid").validateForUpdate(pathId) })
        // Un id igual al de la ruta es válido.
        request(id = pathId.toString()).validateForUpdate(pathId)
    }

    @Test
    fun `en PUT un medicationId invalido da error y uno valido se conserva para compararlo`() {
        val pathId = UUID.randomUUID()

        assertEquals(listOf("medicationId"), failedFields { request(id = null, medicationId = "abc").validateForUpdate(pathId) })
        assertEquals(medicationId, request(id = null).validateForUpdate(pathId).medicationId.toString())
    }

    @Test
    fun `en PUT se validan la hora y los dias igual que en POST`() {
        val fields = failedFields { request(id = null, timeOfDay = "7", daysOfWeek = listOf(9)).validateForUpdate(UUID.randomUUID()) }

        assertEquals(listOf("timeOfDay", "daysOfWeek"), fields)
    }
}
