package com.medialarma.api.stats

import com.medialarma.api.intakes.IntakeStatus
import com.medialarma.api.suspendTest
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StatsServiceTest {

    private val userId = UUID.randomUUID()
    private val range = AdherenceRange(Instant.parse("2026-10-01T00:00:00Z"), Instant.parse("2026-11-01T00:00:00Z"))
    private val paracetamol = UUID.randomUUID()
    private val aspirin = UUID.randomUUID()

    private fun row(medicationId: UUID, name: String, status: IntakeStatus, count: Long) =
        MedicationStatusCount(medicationId, name, status, count)

    @Test
    fun `sin tomas todo es cero, el porcentaje es null y no hay medicamentos`() = suspendTest {
        val service = StatsService(FakeStatsRepository(emptyList()))

        val result = service.adherence(userId, range)

        assertEquals(range, result.range)
        assertEquals(0, result.total)
        assertEquals(0, result.taken)
        assertEquals(0, result.skipped)
        assertEquals(0, result.missed)
        assertNull(result.adherencePercent)
        assertEquals(emptyList(), result.byMedication)
    }

    @Test
    fun `el ejemplo del contrato da 42 tomas con 90 punto 5 por ciento`() = suspendTest {
        val repository = FakeStatsRepository(
            listOf(
                row(paracetamol, "Paracetamol", IntakeStatus.TAKEN, 38),
                row(paracetamol, "Paracetamol", IntakeStatus.SKIPPED, 2),
                row(paracetamol, "Paracetamol", IntakeStatus.MISSED, 2),
            ),
        )

        val result = StatsService(repository).adherence(userId, range)

        assertEquals(42, result.total)
        assertEquals(38, result.taken)
        assertEquals(2, result.skipped)
        assertEquals(2, result.missed)
        assertEquals(90.5, result.adherencePercent)
        val medication = result.byMedication.single()
        assertEquals(paracetamol, medication.medicationId)
        assertEquals("Paracetamol", medication.name)
        assertEquals(42, medication.total)
        assertEquals(38, medication.taken)
        assertEquals(90.5, medication.adherencePercent)
    }

    @Test
    fun `varios medicamentos suman en los totales y cada uno tiene su porcentaje`() = suspendTest {
        val repository = FakeStatsRepository(
            listOf(
                row(paracetamol, "Paracetamol", IntakeStatus.TAKEN, 2),
                row(paracetamol, "Paracetamol", IntakeStatus.SKIPPED, 1),
                row(paracetamol, "Paracetamol", IntakeStatus.MISSED, 1),
                row(aspirin, "Aspirina", IntakeStatus.TAKEN, 1),
            ),
        )

        val result = StatsService(repository).adherence(userId, range)

        assertEquals(5, result.total)
        assertEquals(3, result.taken)
        assertEquals(1, result.skipped)
        assertEquals(1, result.missed)
        assertEquals(60.0, result.adherencePercent)
        val byId = result.byMedication.associateBy { it.medicationId }
        assertEquals(100.0, byId.getValue(aspirin).adherencePercent)
        assertEquals(50.0, byId.getValue(paracetamol).adherencePercent)
        assertEquals(4, byId.getValue(paracetamol).total)
    }

    @Test
    fun `un medicamento sin tomadas tiene 0 por ciento, no null`() = suspendTest {
        val repository = FakeStatsRepository(listOf(row(paracetamol, "Paracetamol", IntakeStatus.MISSED, 3)))

        val medication = StatsService(repository).adherence(userId, range).byMedication.single()

        assertEquals(3, medication.total)
        assertEquals(0, medication.taken)
        assertEquals(0.0, medication.adherencePercent)
    }

    @Test
    fun `los medicamentos salen ordenados por nombre sin distinguir mayusculas`() = suspendTest {
        val zinc = UUID.randomUUID()
        val repository = FakeStatsRepository(
            listOf(
                row(zinc, "zinc", IntakeStatus.TAKEN, 1),
                row(paracetamol, "Paracetamol", IntakeStatus.TAKEN, 1),
                row(aspirin, "aspirina", IntakeStatus.TAKEN, 1),
            ),
        )

        val names = StatsService(repository).adherence(userId, range).byMedication.map { it.name }

        assertEquals(listOf("aspirina", "Paracetamol", "zinc"), names)
    }

    @Test
    fun `el servicio pasa al repositorio el usuario y el rango y consulta una sola vez`() = suspendTest {
        val repository = FakeStatsRepository()

        StatsService(repository).adherence(userId, range)

        assertEquals(1, repository.calls)
        assertEquals(userId, repository.lastUserId)
        assertEquals(range.from, repository.lastFrom)
        assertEquals(range.to, repository.lastTo)
    }
}
