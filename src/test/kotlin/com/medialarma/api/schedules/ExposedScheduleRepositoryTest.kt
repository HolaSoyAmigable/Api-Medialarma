package com.medialarma.api.schedules

import com.medialarma.api.common.CursorCodec
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.common.dbQuery
import com.medialarma.api.medications.ExposedMedicationRepository
import com.medialarma.api.medications.Medication
import com.medialarma.api.users.ExposedUserRepository
import com.medialarma.api.users.User
import com.medialarma.api.withTestDatabase
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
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

class ExposedScheduleRepositoryTest {

    private val t0 = Instant.parse("2026-10-30T15:00:00Z")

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

    private fun schedule(
        medicationId: UUID,
        id: UUID = UUID.randomUUID(),
        time: LocalTime = LocalTime.of(8, 0),
        days: List<Int> = listOf(1, 2, 3, 4, 5),
        updatedAt: Instant = t0,
    ) = Schedule(
        id = id,
        medicationId = medicationId,
        timeOfDay = time,
        daysOfWeek = days,
        createdAt = t0,
        updatedAt = updatedAt,
        deletedAt = null,
    )

    // ---- altas y lecturas ----

    @Test
    fun `crea un horario y lo encuentra por id con hora y dias intactos`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val userId = createUser(db)
        val item = schedule(createMedication(db, userId), time = LocalTime.of(22, 30), days = listOf(2, 4, 7))

        assertTrue(repository.create(userId, item))

        assertEquals(item, repository.findById(userId, item.id))
    }

    @Test
    fun `los dias se guardan como mascara de bits en la base`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val weekdays = schedule(medicationId, days = listOf(1, 2, 3, 4, 5))
        val everyDay = schedule(medicationId, days = listOf(1, 2, 3, 4, 5, 6, 7))
        repository.create(userId, weekdays)
        repository.create(userId, everyDay)

        val masks = db.dbQuery {
            SchedulesTable.selectAll().associate { it[SchedulesTable.id] to it[SchedulesTable.daysOfWeek] }
        }

        assertEquals(31.toShort(), masks[weekdays.id])
        assertEquals(127.toShort(), masks[everyDay.id])
    }

    @Test
    fun `un id repetido no se inserta, ni del mismo usuario ni de otro`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val oscarsMedication = createMedication(db, oscar)
        val anasMedication = createMedication(db, ana)
        val item = schedule(oscarsMedication)
        assertTrue(repository.create(oscar, item))

        assertFalse(repository.create(oscar, item))
        assertFalse(repository.create(ana, item.copy(medicationId = anasMedication)))
        assertEquals(item, repository.findById(oscar, item.id))
    }

    @Test
    fun `un horario ajeno o inexistente no se encuentra`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val item = schedule(createMedication(db, oscar))
        repository.create(oscar, item)

        assertNull(repository.findById(ana, item.id))
        assertNull(repository.findById(oscar, UUID.randomUUID()))
    }

    @Test
    fun `un horario borrado solo se encuentra con includeDeleted`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val userId = createUser(db)
        val item = schedule(createMedication(db, userId))
        repository.create(userId, item)
        repository.softDelete(userId, item.id, t0.plusSeconds(60))

        assertNull(repository.findById(userId, item.id))
        val deleted = assertNotNull(repository.findById(userId, item.id, includeDeleted = true))
        assertEquals(t0.plusSeconds(60), deleted.deletedAt)
    }

    // ---- modificar y borrar ----

    @Test
    fun `actualiza hora y dias y conserva el resto`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val item = schedule(medicationId)
        repository.create(userId, item)

        val updated = repository.update(userId, item.id, ScheduleInput(LocalTime.of(21, 5), listOf(6, 7)), t0.plusSeconds(600))

        assertNotNull(updated)
        assertEquals(LocalTime.of(21, 5), updated.timeOfDay)
        assertEquals(listOf(6, 7), updated.daysOfWeek)
        assertEquals(t0.plusSeconds(600), updated.updatedAt)
        assertEquals(medicationId, updated.medicationId)
        assertEquals(item.createdAt, updated.createdAt)
        assertNull(updated.deletedAt)
    }

    @Test
    fun `no actualiza horarios ajenos, inexistentes ni borrados`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val medicationId = createMedication(db, oscar)
        val mine = schedule(medicationId)
        val deleted = schedule(medicationId)
        repository.create(oscar, mine)
        repository.create(oscar, deleted)
        repository.softDelete(oscar, deleted.id, t0)
        val input = ScheduleInput(LocalTime.of(10, 0), listOf(1))

        assertNull(repository.update(ana, mine.id, input, t0))
        assertNull(repository.update(oscar, UUID.randomUUID(), input, t0))
        assertNull(repository.update(oscar, deleted.id, input, t0))
        assertEquals(mine, repository.findById(oscar, mine.id))
    }

    @Test
    fun `borrar funciona una sola vez y solo para el dueno`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val item = schedule(createMedication(db, oscar))
        repository.create(oscar, item)

        assertFalse(repository.softDelete(ana, item.id, t0))
        assertTrue(repository.softDelete(oscar, item.id, t0.plusSeconds(10)))
        assertFalse(repository.softDelete(oscar, item.id, t0.plusSeconds(20)))
        assertFalse(repository.softDelete(oscar, UUID.randomUUID(), t0))
        // La segunda llamada no cambia la fecha de baja.
        val stored = assertNotNull(repository.findById(oscar, item.id, includeDeleted = true))
        assertEquals(t0.plusSeconds(10), stored.deletedAt)
    }

    @Test
    fun `borrar el medicamento marca sus horarios y estos aparecen con includeDeleted`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val item = schedule(medicationId)
        repository.create(userId, item)

        ExposedMedicationRepository(db).softDelete(userId, medicationId, t0.plusSeconds(30))

        assertTrue(repository.listChanges(userId, SyncQuery(), null).items.isEmpty())
        val deleted = repository.listChanges(userId, SyncQuery(includeDeleted = true), null).items.single()
        assertEquals(item.id, deleted.id)
        assertEquals(t0.plusSeconds(30), deleted.deletedAt)
    }

    // ---- cuota ----

    @Test
    fun `la cuota cuenta solo los horarios propios, no borrados y del medicamento pedido`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val medicationA = createMedication(db, oscar)
        val medicationB = createMedication(db, oscar)
        val anasMedication = createMedication(db, ana)
        repository.create(oscar, schedule(medicationA))
        repository.create(oscar, schedule(medicationA))
        val deleted = schedule(medicationA)
        repository.create(oscar, deleted)
        repository.softDelete(oscar, deleted.id, t0)
        repository.create(oscar, schedule(medicationB))
        repository.create(ana, schedule(anasMedication))

        assertEquals(2L, repository.countActiveForMedication(oscar, medicationA))
        assertEquals(1L, repository.countActiveForMedication(oscar, medicationB))
        assertEquals(0L, repository.countActiveForMedication(oscar, anasMedication))
        assertEquals(0L, repository.countActiveForMedication(ana, medicationA))
    }

    // ---- listado ----

    @Test
    fun `lista solo lo propio, ordenado por fecha de cambio y luego por id`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val medicationId = createMedication(db, oscar)
        val anasMedication = createMedication(db, ana)
        val late = schedule(medicationId, updatedAt = t0.plusSeconds(20))
        val early = schedule(medicationId, updatedAt = t0.plusSeconds(10))
        repository.create(oscar, late)
        repository.create(oscar, early)
        repository.create(ana, schedule(anasMedication))

        val items = repository.listChanges(oscar, SyncQuery(), null).items

        assertEquals(listOf(early.id, late.id), items.map { it.id })
    }

    @Test
    fun `el filtro por medicamento devuelve solo los horarios de ese medicamento`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val oscar = createUser(db)
        val ana = createUser(db, "ana@example.com")
        val medicationA = createMedication(db, oscar)
        val medicationB = createMedication(db, oscar)
        val anasMedication = createMedication(db, ana)
        val a = schedule(medicationA)
        val b = schedule(medicationB)
        repository.create(oscar, a)
        repository.create(oscar, b)

        assertEquals(listOf(a.id), repository.listChanges(oscar, SyncQuery(), medicationA).items.map { it.id })
        assertEquals(listOf(b.id), repository.listChanges(oscar, SyncQuery(), medicationB).items.map { it.id })
        // Filtrar por el medicamento de otro usuario no revela nada.
        assertTrue(repository.listChanges(oscar, SyncQuery(), anasMedication).items.isEmpty())
    }

    @Test
    fun `los borrados solo aparecen con includeDeleted y updatedSince incluye el instante exacto`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val old = schedule(medicationId, updatedAt = t0)
        val recent = schedule(medicationId, updatedAt = t0.plusSeconds(100))
        val gone = schedule(medicationId, updatedAt = t0.plusSeconds(50))
        repository.create(userId, old)
        repository.create(userId, recent)
        repository.create(userId, gone)
        repository.softDelete(userId, gone.id, t0.plusSeconds(200))

        assertEquals(setOf(old.id, recent.id), repository.listChanges(userId, SyncQuery(), null).items.map { it.id }.toSet())
        assertEquals(
            setOf(old.id, recent.id, gone.id),
            repository.listChanges(userId, SyncQuery(includeDeleted = true), null).items.map { it.id }.toSet(),
        )
        assertEquals(
            listOf(recent.id),
            repository.listChanges(userId, SyncQuery(updatedSince = t0.plusSeconds(100)), null).items.map { it.id },
        )
    }

    @Test
    fun `recorrer los cursores con filtro no repite ni omite registros`() = withTestDatabase { db ->
        val repository = ExposedScheduleRepository(db)
        val userId = createUser(db)
        val medicationId = createMedication(db, userId)
        val otherMedicationId = createMedication(db, userId)
        val expected = (1..7).map { index ->
            schedule(medicationId, time = LocalTime.of(index, 0), updatedAt = t0.plusSeconds(index.toLong())).also {
                repository.create(userId, it)
            }.id
        }
        repository.create(userId, schedule(otherMedicationId))

        for (limit in 1..4) {
            val seen = mutableListOf<UUID>()
            var cursor: String? = null
            var pages = 0
            do {
                val page = repository.listChanges(
                    userId,
                    SyncQuery(limit = limit, cursor = cursor?.let { CursorCodec.decode(it) }),
                    medicationId,
                )
                seen += page.items.map { it.id }
                cursor = page.next?.let { CursorCodec.encode(it) }
                pages++
            } while (cursor != null && pages < 20)

            assertEquals(expected, seen, "limit=$limit")
        }
    }
}
