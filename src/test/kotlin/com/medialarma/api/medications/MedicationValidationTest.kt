package com.medialarma.api.medications

import com.medialarma.api.common.AppException
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class MedicationValidationTest {

    private val id = "7c9e6679-7425-40de-944b-e07fc1f90ae7"

    private val valid = MedicationRequest(
        id = id,
        name = "Paracetamol",
        dosage = "500 mg",
        notes = "Tomar despues de comer",
        startDate = "2026-10-30",
        endDate = null,
        active = true,
    )

    private fun fieldsOf(block: () -> Unit): List<String> =
        assertFailsWith<AppException.Validation> { block() }.details.orEmpty().map { it.field }

    // ---- creación ----

    @Test
    fun `una peticion valida produce los datos normalizados`() {
        val result = valid.copy(name = "  Paracetamol ", notes = "  nota  ").validateForCreate()

        assertEquals(UUID.fromString(id), result.id)
        assertEquals("Paracetamol", result.input.name)
        assertEquals("500 mg", result.input.dosage)
        assertEquals("nota", result.input.notes)
        assertEquals(LocalDate.of(2026, 10, 30), result.input.startDate)
        assertNull(result.input.endDate)
        assertEquals(true, result.input.active)
    }

    @Test
    fun `un cuerpo vacio reporta los campos obligatorios en orden`() {
        assertEquals(
            listOf("id", "name", "dosage", "startDate"),
            fieldsOf { MedicationRequest().validateForCreate() },
        )
    }

    @Test
    fun `el id debe ser un UUID canonico`() {
        assertEquals(listOf("id"), fieldsOf { valid.copy(id = "no-es-uuid").validateForCreate() })
        assertEquals(listOf("id"), fieldsOf { valid.copy(id = "1-1-1-1-1").validateForCreate() })
    }

    @Test
    fun `nombre y dosis se miden despues de recortar espacios`() {
        assertEquals(listOf("name"), fieldsOf { valid.copy(name = "    ").validateForCreate() })
        valid.copy(name = "a".repeat(100)).validateForCreate()
        assertEquals(listOf("name"), fieldsOf { valid.copy(name = "a".repeat(101)).validateForCreate() })
        valid.copy(dosage = "a".repeat(50)).validateForCreate()
        assertEquals(listOf("dosage"), fieldsOf { valid.copy(dosage = "a".repeat(51)).validateForCreate() })
    }

    @Test
    fun `las notas son opcionales, de maximo 500 caracteres y en blanco se guardan como null`() {
        assertNull(valid.copy(notes = null).validateForCreate().input.notes)
        assertNull(valid.copy(notes = "   ").validateForCreate().input.notes)
        valid.copy(notes = "a".repeat(500)).validateForCreate()
        assertEquals(listOf("notes"), fieldsOf { valid.copy(notes = "a".repeat(501)).validateForCreate() })
    }

    @Test
    fun `las fechas deben ser reales y estar en formato yyyy-MM-dd`() {
        listOf("30/10/2026", "2026-1-5", "2026-02-30", "").forEach {
            assertEquals(listOf("startDate"), fieldsOf { valid.copy(startDate = it).validateForCreate() }, "inicio '$it'")
        }
        assertEquals(listOf("endDate"), fieldsOf { valid.copy(endDate = "30/11/2026").validateForCreate() })
        assertEquals(listOf("endDate"), fieldsOf { valid.copy(endDate = "").validateForCreate() })
    }

    @Test
    fun `la fecha de fin no puede ser anterior a la de inicio, pero puede ser igual`() {
        assertEquals(listOf("endDate"), fieldsOf { valid.copy(endDate = "2026-10-29").validateForCreate() })
        assertEquals(LocalDate.of(2026, 10, 30), valid.copy(endDate = "2026-10-30").validateForCreate().input.endDate)
        assertEquals(LocalDate.of(2026, 12, 1), valid.copy(endDate = "2026-12-01").validateForCreate().input.endDate)
    }

    @Test
    fun `active vale true si no viene y se respeta si viene`() {
        assertEquals(true, MedicationRequest(id = id, name = "A", dosage = "1", startDate = "2026-10-30").validateForCreate().input.active)
        assertEquals(false, valid.copy(active = false).validateForCreate().input.active)
    }

    @Test
    fun `reporta todos los campos invalidos a la vez con codigo VALIDATION_ERROR`() {
        val error = assertFailsWith<AppException.Validation> {
            valid.copy(id = "x", name = "", dosage = "", startDate = "mal").validateForCreate()
        }

        assertEquals(400, error.status)
        assertEquals("VALIDATION_ERROR", error.code)
        assertEquals(listOf("id", "name", "dosage", "startDate"), error.details.orEmpty().map { it.field })
    }

    // ---- actualización ----

    @Test
    fun `en PUT el id del cuerpo es opcional`() {
        val pathId = UUID.fromString(id)

        assertEquals("Paracetamol", valid.copy(id = null).validateForUpdate(pathId).name)
        assertEquals("Paracetamol", valid.copy(id = id).validateForUpdate(pathId).name)
    }

    @Test
    fun `en PUT un id del cuerpo distinto al de la ruta o invalido da error en id`() {
        val pathId = UUID.fromString(id)

        assertEquals(listOf("id"), fieldsOf { valid.copy(id = UUID.randomUUID().toString()).validateForUpdate(pathId) })
        assertEquals(listOf("id"), fieldsOf { valid.copy(id = "no-es-uuid").validateForUpdate(pathId) })
    }

    @Test
    fun `en PUT se validan los mismos campos que en POST`() {
        val pathId = UUID.fromString(id)

        assertEquals(
            listOf("name", "dosage", "startDate"),
            fieldsOf { MedicationRequest().validateForUpdate(pathId) },
        )
    }
}