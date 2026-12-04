package com.medialarma.api.stats

import com.medialarma.api.intakes.ExposedIntakeRepository
import com.medialarma.api.intakes.Intake
import com.medialarma.api.intakes.IntakeStatus
import com.medialarma.api.medications.ExposedMedicationRepository
import com.medialarma.api.medications.Medication
import com.medialarma.api.users.ExposedUserRepository
import com.medialarma.api.users.User
import com.medialarma.api.withTestDatabase
import org.jetbrains.exposed.v1.jdbc.Database
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExposedStatsRepositoryTest {

    private val t0 = Instant.parse("2026-10-30T15:00:00Z")
    private val monthStart = Instant.parse("2026-10-01T00:00:00Z")
    private val monthEnd = Instant.parse("2026-11-01T00:00:00Z")

    private suspend fun createUser(db: Database, email: String = "oscar@example.com"): UUID {
        val user = User(UUID.randomUUID(), email, "Oscar", "America/Mexico_City", t0, t0)
        ExposedUserRepository(db).create(user, "hash")
        return user.id
    }

    private suspend fun createMedication(db: Database, userId: UUID, name: String): UUID {
        val medication = Medication(
            id = UUID.randomUUID(),
            name = name,
            dosage = "500 mg",
            notes = null,
            startDate = LocalDate.of(2026, 10, 1),
            endDate = null,
            active = true,
            createdAt = t0,
            updatedAt = t0,
            deletedAt = null,
        )
        ExposedMedicationRepository(db).create(userId, medication)
        return medication.id
    }

    /** Registra una toma con una ranura distinta en cada llamada (hora = [hour] del 15 de octubre). */
    private suspend fun addIntake(
        db: Database,
        userId: UUID,
        medicationId: UUID,
        status: IntakeStatus,
        scheduledAt: Instant,
        deleted: Boolean = false,
    ): UUID {
        val intake = Intake(
            id = UUID.randomUUID(),
            medicationId = medicationId,
            scheduleId = null,
            scheduledAt = scheduledAt,
            status = status,
            takenAt = if (status == IntakeStatus.TAKEN) scheduledAt.plusSeconds(60) else null,
            createdAt = t0,
            updatedAt = t0,
            deletedAt = null,
        )
        val repository = ExposedIntakeRepository(db)
        repository.create(userId, intake)
        if (deleted) repository.softDelete(userId, intake.id, t0.plusSeconds(1))
        return intake.id
    }

    private fun at(day: Int, hour: Int): Instant = Instant.parse("2026-10-%02dT%02d:00:00Z".format(day, hour))

    private suspend fun ExposedStatsRepository.counts(userId: UUID, from: Instant = monthStart, to: Instant = monthEnd) =
        countByMedicationAndStatus(userId, from, to)
            .associate { (it.medicationId to it.status) to it.count }

    @Test
    fun `agrupa por medicamento y estado en una sola consulta con el nombre del medicamento`() = withTestDatabase { db ->
        val repository = ExposedStatsRepository(db)
        val userId = createUser(db)
        val paracetamol = createMedication(db, userId, "Paracetamol")
        val aspirin = createMedication(db, userId, "Aspirina")
        addIntake(db, userId, paracetamol, IntakeStatus.TAKEN, at(1, 8))
        addIntake(db, userId, paracetamol, IntakeStatus.TAKEN, at(2, 8))
        addIntake(db, userId, paracetamol, IntakeStatus.SKIPPED, at(3, 8))
        addIntake(db, userId, paracetamol, IntakeStatus.MISSED, at(4, 8))
        addIntake(db, userId, aspirin, IntakeStatus.TAKEN, at(1, 9))

        val rows = repository.countByMedicationAndStatus(userId, monthStart, monthEnd)

        assertEquals(4, rows.size)
        assertEquals(setOf("Paracetamol", "Aspirina"), rows.map { it.name }.toSet())
        assertEquals(
            mapOf(
                (paracetamol to IntakeStatus.TAKEN) to 2L,
                (paracetamol to IntakeStatus.SKIPPED) to 1L,
                (paracetamol to IntakeStatus.MISSED) to 1L,
                (aspirin to IntakeStatus.TAKEN) to 1L,
            ),
            repository.counts(userId),
        )
    }

    @Test
    fun `no cuenta las tomas borradas`() = withTestDatabase { db ->
        val repository = ExposedStatsRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId, "Paracetamol")
        addIntake(db, userId, medicationId, IntakeStatus.TAKEN, at(1, 8))
        addIntake(db, userId, medicationId, IntakeStatus.TAKEN, at(2, 8), deleted = true)
        addIntake(db, userId, medicationId, IntakeStatus.MISSED, at(3, 8), deleted = true)

        assertEquals(mapOf((medicationId to IntakeStatus.TAKEN) to 1L), repository.counts(userId))
    }

    @Test
    fun `no mezcla datos de otros usuarios`() = withTestDatabase { db ->
        val repository = ExposedStatsRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val oscarsMedication = createMedication(db, oscar, "Paracetamol")
        val anasMedication = createMedication(db, ana, "Paracetamol")
        addIntake(db, oscar, oscarsMedication, IntakeStatus.TAKEN, at(1, 8))
        addIntake(db, ana, anasMedication, IntakeStatus.MISSED, at(1, 8))
        addIntake(db, ana, anasMedication, IntakeStatus.MISSED, at(2, 8))

        assertEquals(mapOf((oscarsMedication to IntakeStatus.TAKEN) to 1L), repository.counts(oscar))
        assertEquals(mapOf((anasMedication to IntakeStatus.MISSED) to 2L), repository.counts(ana))
    }

    @Test
    fun `from es inclusivo y to es exclusivo sobre scheduledAt`() = withTestDatabase { db ->
        val repository = ExposedStatsRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId, "Paracetamol")
        addIntake(db, userId, medicationId, IntakeStatus.TAKEN, at(10, 8))
        addIntake(db, userId, medicationId, IntakeStatus.SKIPPED, at(11, 8))
        addIntake(db, userId, medicationId, IntakeStatus.MISSED, at(12, 8))

        // [10 08:00, 12 08:00): entran la del 10 (from inclusivo) y la del 11; la del 12 queda fuera (to exclusivo).
        val counts = repository.counts(userId, from = at(10, 8), to = at(12, 8))

        assertEquals(
            mapOf((medicationId to IntakeStatus.TAKEN) to 1L, (medicationId to IntakeStatus.SKIPPED) to 1L),
            counts,
        )
    }

    @Test
    fun `un rango sin tomas devuelve una lista vacia`() = withTestDatabase { db ->
        val repository = ExposedStatsRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId, "Paracetamol")
        addIntake(db, userId, medicationId, IntakeStatus.TAKEN, at(1, 8))

        val rows = repository.countByMedicationAndStatus(userId, Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-02-01T00:00:00Z"))

        assertTrue(rows.isEmpty())
    }

    @Test
    fun `las tomas de un medicamento ya borrado se siguen contando`() = withTestDatabase { db ->
        val repository = ExposedStatsRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId, "Paracetamol")
        addIntake(db, userId, medicationId, IntakeStatus.TAKEN, at(1, 8))
        ExposedMedicationRepository(db).softDelete(userId, medicationId, t0.plusSeconds(30))

        val rows = repository.countByMedicationAndStatus(userId, monthStart, monthEnd)

        // El historial se conserva (contrato 7.5), así que también cuenta en las estadísticas, con su nombre.
        assertEquals(1, rows.size)
        assertEquals("Paracetamol", rows.single().name)
        assertEquals(1L, rows.single().count)
    }
}
