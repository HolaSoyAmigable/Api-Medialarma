package com.medialarma.api.intakes

import com.medialarma.api.common.CursorCodec
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.medications.ExposedMedicationRepository
import com.medialarma.api.medications.Medication
import com.medialarma.api.schedules.ExposedScheduleRepository
import com.medialarma.api.schedules.Schedule
import com.medialarma.api.users.ExposedUserRepository
import com.medialarma.api.users.User
import com.medialarma.api.withTestDatabase
import org.jetbrains.exposed.v1.jdbc.Database
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExposedIntakeRepositoryTest {

    private val t0 = Instant.parse("2026-10-30T15:00:00Z")
    private val slot = Instant.parse("2026-10-30T14:00:00Z")

    private suspend fun createUser(db: Database, email: String = "oscar@example.com"): UUID {
        val user = User(UUID.randomUUID(), email, "Oscar", "America/Mexico_City", t0, t0)
        ExposedUserRepository(db).create(user, "hash")
        return user.id
    }

    private suspend fun createMedication(db: Database, userId: UUID): UUID {
        val medication = Medication(
            id = UUID.randomUUID(),
            name = "Paracetamol",
            dosage = "500 mg",
            notes = null,
            startDate = LocalDate.of(2026, 10, 30),
            endDate = null,
            active = true,
            createdAt = t0,
            updatedAt = t0,
            deletedAt = null,
        )
        ExposedMedicationRepository(db).create(userId, medication)
        return medication.id
    }

    private suspend fun createSchedule(db: Database, userId: UUID, medicationId: UUID): UUID {
        val schedule = Schedule(UUID.randomUUID(), medicationId, LocalTime.of(8, 0), listOf(1, 2, 3, 4, 5), t0, t0, null)
        ExposedScheduleRepository(db).create(userId, schedule)
        return schedule.id
    }

    private fun intake(
        medicationId: UUID,
        id: UUID = UUID.randomUUID(),
        scheduleId: UUID? = null,
        scheduledAt: Instant = slot,
        status: IntakeStatus = IntakeStatus.TAKEN,
        updatedAt: Instant = t0,
    ) = Intake(
        id = id,
        medicationId = medicationId,
        scheduleId = scheduleId,
        scheduledAt = scheduledAt,
        status = status,
        takenAt = if (status == IntakeStatus.TAKEN) scheduledAt.plusSeconds(312) else null,
        createdAt = t0,
        updatedAt = updatedAt,
        deletedAt = null,
    )

    // ---- altas y lecturas ----

    @Test
    fun `crea una toma TAKEN y otra SKIPPED y las encuentra por id con todos sus campos`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val scheduleId = createSchedule(db, userId, medicationId)
        val taken = intake(medicationId, scheduleId = scheduleId)
        val skipped = intake(medicationId, scheduledAt = slot.plusSeconds(3600), status = IntakeStatus.SKIPPED)

        assertTrue(repository.create(userId, taken))
        assertTrue(repository.create(userId, skipped))

        assertEquals(taken, repository.findById(userId, taken.id))
        assertEquals(skipped, repository.findById(userId, skipped.id))
        assertNull(repository.findById(userId, skipped.id)?.takenAt)
    }

    @Test
    fun `un id repetido no se inserta, ni del mismo usuario ni de otro`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val oscarsMedication = createMedication(db, oscar)
        val anasMedication = createMedication(db, ana)
        val item = intake(oscarsMedication)
        assertTrue(repository.create(oscar, item))

        assertFalse(repository.create(oscar, item.copy(scheduledAt = slot.plusSeconds(60))))
        assertFalse(repository.create(ana, item.copy(medicationId = anasMedication)))
        assertEquals(item, repository.findById(oscar, item.id))
    }

    @Test
    fun `la ranura de un medicamento solo admite una toma no borrada`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val otherMedicationId = createMedication(db, userId)
        val first = intake(medicationId)
        assertTrue(repository.create(userId, first))

        // Mismo medicamento y misma hora, otro id: la base lo rechaza (ux_intake_slot).
        assertFalse(repository.create(userId, intake(medicationId)))
        // Otro medicamento a la misma hora, u otra hora del mismo medicamento: sin problema.
        assertTrue(repository.create(userId, intake(otherMedicationId)))
        assertTrue(repository.create(userId, intake(medicationId, scheduledAt = slot.plusSeconds(3600))))

        // Al borrar la primera, la ranura queda libre.
        assertTrue(repository.softDelete(userId, first.id, t0.plusSeconds(5)))
        assertTrue(repository.create(userId, intake(medicationId)))
    }

    @Test
    fun `findActiveBySlot devuelve la toma no borrada del usuario que ocupa la ranura`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val medicationId = createMedication(db, oscar)
        val item = intake(medicationId)
        repository.create(oscar, item)

        assertEquals(item.id, repository.findActiveBySlot(oscar, medicationId, slot)?.id)
        assertNull(repository.findActiveBySlot(oscar, medicationId, slot.plusSeconds(1)))
        assertNull(repository.findActiveBySlot(ana, medicationId, slot))

        repository.softDelete(oscar, item.id, t0)
        assertNull(repository.findActiveBySlot(oscar, medicationId, slot))
    }

    @Test
    fun `una toma ajena o inexistente no se encuentra y una borrada solo con includeDeleted`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val item = intake(createMedication(db, oscar))
        repository.create(oscar, item)

        assertNull(repository.findById(ana, item.id))
        assertNull(repository.findById(oscar, UUID.randomUUID()))

        repository.softDelete(oscar, item.id, t0.plusSeconds(60))
        assertNull(repository.findById(oscar, item.id))
        val deleted = assertNotNull(repository.findById(oscar, item.id, includeDeleted = true))
        assertEquals(t0.plusSeconds(60), deleted.deletedAt)
    }

    // ---- modificar y borrar ----

    @Test
    fun `actualiza estado y takenAt y conserva el resto`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val item = intake(medicationId, status = IntakeStatus.MISSED)
        repository.create(userId, item)

        val taken = repository.update(userId, item.id, IntakeInput(IntakeStatus.TAKEN, slot.plusSeconds(900)), t0.plusSeconds(600))
        assertNotNull(taken)
        assertEquals(IntakeStatus.TAKEN, taken.status)
        assertEquals(slot.plusSeconds(900), taken.takenAt)
        assertEquals(t0.plusSeconds(600), taken.updatedAt)
        assertEquals(item.scheduledAt, taken.scheduledAt)
        assertEquals(item.createdAt, taken.createdAt)

        val skipped = repository.update(userId, item.id, IntakeInput(IntakeStatus.SKIPPED, null), t0.plusSeconds(700))
        assertNotNull(skipped)
        assertEquals(IntakeStatus.SKIPPED, skipped.status)
        assertNull(skipped.takenAt)
    }

    @Test
    fun `no actualiza tomas ajenas, inexistentes ni borradas`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val medicationId = createMedication(db, oscar)
        val mine = intake(medicationId)
        val deleted = intake(medicationId, scheduledAt = slot.plusSeconds(60))
        repository.create(oscar, mine)
        repository.create(oscar, deleted)
        repository.softDelete(oscar, deleted.id, t0)
        val input = IntakeInput(IntakeStatus.SKIPPED, null)

        assertNull(repository.update(ana, mine.id, input, t0))
        assertNull(repository.update(oscar, UUID.randomUUID(), input, t0))
        assertNull(repository.update(oscar, deleted.id, input, t0))
        assertEquals(mine, repository.findById(oscar, mine.id))
    }

    @Test
    fun `borrar funciona una sola vez y solo para el dueno`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val item = intake(createMedication(db, oscar))
        repository.create(oscar, item)

        assertFalse(repository.softDelete(ana, item.id, t0))
        assertTrue(repository.softDelete(oscar, item.id, t0.plusSeconds(10)))
        assertFalse(repository.softDelete(oscar, item.id, t0.plusSeconds(20)))
        assertFalse(repository.softDelete(oscar, UUID.randomUUID(), t0))
        val stored = assertNotNull(repository.findById(oscar, item.id, includeDeleted = true))
        assertEquals(t0.plusSeconds(10), stored.deletedAt)
    }

    @Test
    fun `borrar el medicamento o el horario conserva las tomas`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val scheduleId = createSchedule(db, userId, medicationId)
        val item = intake(medicationId, scheduleId = scheduleId)
        repository.create(userId, item)

        ExposedScheduleRepository(db).softDelete(userId, scheduleId, t0.plusSeconds(10))
        ExposedMedicationRepository(db).softDelete(userId, medicationId, t0.plusSeconds(20))

        // El historial se conserva: la toma sigue visible y sin marca de borrado.
        val stored = assertNotNull(repository.findById(userId, item.id))
        assertNull(stored.deletedAt)
        assertEquals(scheduleId, stored.scheduleId)
        assertEquals(listOf(item.id), repository.listChanges(userId, SyncQuery(), IntakeFilter()).items.map { it.id })
    }

    // ---- listado ----

    @Test
    fun `lista solo lo propio, ordenado por fecha de cambio y luego por id`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val medicationId = createMedication(db, oscar)
        val anasMedication = createMedication(db, ana)
        val late = intake(medicationId, scheduledAt = slot, updatedAt = t0.plusSeconds(20))
        val early = intake(medicationId, scheduledAt = slot.plusSeconds(60), updatedAt = t0.plusSeconds(10))
        repository.create(oscar, late)
        repository.create(oscar, early)
        repository.create(ana, intake(anasMedication))

        val items = repository.listChanges(oscar, SyncQuery(), IntakeFilter()).items

        assertEquals(listOf(early.id, late.id), items.map { it.id })
    }

    @Test
    fun `los filtros de medicamento y estado funcionan solos y combinados`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val medicationA = createMedication(db, oscar)
        val medicationB = createMedication(db, oscar)
        val anasMedication = createMedication(db, ana)
        val a1 = intake(medicationA, scheduledAt = slot)
        val a2 = intake(medicationA, scheduledAt = slot.plusSeconds(60), status = IntakeStatus.MISSED)
        val b1 = intake(medicationB, scheduledAt = slot, status = IntakeStatus.MISSED)
        listOf(a1, a2, b1).forEach { repository.create(oscar, it) }

        fun ids(items: List<Intake>) = items.map { it.id }.toSet()
        suspend fun list(filter: IntakeFilter) = ids(repository.listChanges(oscar, SyncQuery(), filter).items)

        assertEquals(setOf(a1.id, a2.id), list(IntakeFilter(medicationId = medicationA)))
        assertEquals(setOf(a2.id, b1.id), list(IntakeFilter(status = IntakeStatus.MISSED)))
        assertEquals(setOf(a2.id), list(IntakeFilter(medicationId = medicationA, status = IntakeStatus.MISSED)))
        // Filtrar por el medicamento de otro usuario no revela nada.
        assertTrue(list(IntakeFilter(medicationId = anasMedication)).isEmpty())
    }

    @Test
    fun `from es inclusivo y to es exclusivo sobre scheduledAt`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val hours = (0..3).map { intake(medicationId, scheduledAt = slot.plusSeconds(3600L * it)) }
        hours.forEach { repository.create(userId, it) }

        suspend fun list(filter: IntakeFilter) =
            repository.listChanges(userId, SyncQuery(), filter).items.map { it.scheduledAt }.toSet()

        assertEquals(setOf(hours[1].scheduledAt, hours[2].scheduledAt), list(IntakeFilter(from = hours[1].scheduledAt, to = hours[3].scheduledAt)))
        assertEquals(setOf(hours[0].scheduledAt), list(IntakeFilter(to = hours[1].scheduledAt)))
        assertEquals(setOf(hours[3].scheduledAt), list(IntakeFilter(from = hours[3].scheduledAt)))
        assertTrue(list(IntakeFilter(from = hours[1].scheduledAt, to = hours[1].scheduledAt)).isEmpty())
    }

    @Test
    fun `los borrados solo aparecen con includeDeleted y updatedSince incluye el instante exacto`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val old = intake(medicationId, scheduledAt = slot, updatedAt = t0)
        val recent = intake(medicationId, scheduledAt = slot.plusSeconds(60), updatedAt = t0.plusSeconds(100))
        val gone = intake(medicationId, scheduledAt = slot.plusSeconds(120), updatedAt = t0.plusSeconds(50))
        listOf(old, recent, gone).forEach { repository.create(userId, it) }
        repository.softDelete(userId, gone.id, t0.plusSeconds(200))

        suspend fun ids(query: SyncQuery) = repository.listChanges(userId, query, IntakeFilter())

        assertEquals(setOf(old.id, recent.id), ids(SyncQuery()).items.map { it.id }.toSet())
        assertEquals(setOf(old.id, recent.id, gone.id), ids(SyncQuery(includeDeleted = true)).items.map { it.id }.toSet())
        assertEquals(listOf(recent.id), ids(SyncQuery(updatedSince = t0.plusSeconds(100))).items.map { it.id })
    }

    @Test
    fun `recorrer los cursores con filtros no repite ni omite registros`() = withTestDatabase { db ->
        val repository = ExposedIntakeRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val otherMedicationId = createMedication(db, userId)
        val expected = (1..7).map { index ->
            intake(medicationId, scheduledAt = slot.plusSeconds(3600L * index), updatedAt = t0.plusSeconds(index.toLong())).also {
                repository.create(userId, it)
            }.id
        }
        repository.create(userId, intake(otherMedicationId))
        val filter = IntakeFilter(medicationId = medicationId, status = IntakeStatus.TAKEN)

        for (limit in 1..4) {
            val seen = mutableListOf<UUID>()
            var cursor: String? = null
            var pages = 0
            do {
                val page = repository.listChanges(
                    userId,
                    SyncQuery(limit = limit, cursor = cursor?.let { CursorCodec.decode(it) }),
                    filter,
                )
                seen += page.items.map { it.id }
                cursor = page.next?.let { CursorCodec.encode(it) }
                pages++
            } while (cursor != null && pages < 20)

            assertEquals(expected, seen, "limit=$limit")
        }
    }
}
