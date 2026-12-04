package com.medialarma.api.medications

import com.medialarma.api.common.CursorCodec
import com.medialarma.api.common.SyncCursor
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.toUtcOffset
import com.medialarma.api.intakes.IntakesTable
import com.medialarma.api.schedules.SchedulesTable
import com.medialarma.api.users.ExposedUserRepository
import com.medialarma.api.users.User
import com.medialarma.api.withTestDatabase
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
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

class ExposedMedicationRepositoryTest {

    private val t0 = Instant.parse("2026-10-30T15:00:00Z")

    private suspend fun createUser(db: Database, email: String = "oscar@example.com"): UUID {
        val user = User(UUID.randomUUID(), email, "Oscar", "America/Mexico_City", t0, t0)
        ExposedUserRepository(db).create(user, "hash")
        return user.id
    }

    private fun medication(
        id: UUID = UUID.randomUUID(),
        name: String = "Paracetamol",
        updatedAt: Instant = t0,
    ) = Medication(
        id = id,
        name = name,
        dosage = "500 mg",
        notes = "Tomar despues de comer",
        startDate = LocalDate.of(2026, 10, 30),
        endDate = null,
        active = true,
        createdAt = t0,
        updatedAt = updatedAt,
        deletedAt = null,
    )

    // ---- altas y lecturas ----

    @Test
    fun `crea un medicamento y lo encuentra por id`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val userId = createUser(db)
        val medication = medication()

        assertTrue(repository.create(userId, medication))

        assertEquals(medication, repository.findById(userId, medication.id))
    }

    @Test
    fun `un id repetido no se inserta, ni del mismo usuario ni de otro`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val oscar = createUser(db, "oscar@example.com")
        val ana = createUser(db, "ana@example.com")
        val original = medication(name = "Original")
        assertTrue(repository.create(oscar, original))

        assertFalse(repository.create(oscar, medication(id = original.id, name = "Otro")))
        assertFalse(repository.create(ana, medication(id = original.id, name = "Intruso")))

        assertEquals("Original", repository.findById(oscar, original.id)?.name)
        assertNull(repository.findById(ana, original.id))
    }

    @Test
    fun `un medicamento ajeno o inexistente no se encuentra`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val oscar = createUser(db, "oscar@example.com")
        val ana = createUser(db, "ana@example.com")
        val medication = medication()
        repository.create(oscar, medication)

        assertNull(repository.findById(ana, medication.id))
        assertNull(repository.findById(oscar, UUID.randomUUID()))
    }

    @Test
    fun `un medicamento borrado solo se encuentra con includeDeleted`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val userId = createUser(db)
        val medication = medication()
        repository.create(userId, medication)
        val deletedAt = t0.plusSeconds(10)
        repository.softDelete(userId, medication.id, deletedAt)

        assertNull(repository.findById(userId, medication.id))
        val deleted = repository.findById(userId, medication.id, includeDeleted = true)
        assertNotNull(deleted)
        assertEquals(deletedAt, deleted.deletedAt)
    }

    // ---- modificación ----

    @Test
    fun `actualiza los campos editables y conserva el resto`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val userId = createUser(db)
        val medication = medication()
        repository.create(userId, medication)
        val input = MedicationInput(
            name = "Ibuprofeno",
            dosage = "400 mg",
            notes = null,
            startDate = LocalDate.of(2026, 11, 1),
            endDate = LocalDate.of(2026, 11, 30),
            active = false,
        )
        val later = t0.plusSeconds(60)

        val updated = repository.update(userId, medication.id, input, later)

        assertNotNull(updated)
        assertEquals(medication.id, updated.id)
        assertEquals("Ibuprofeno", updated.name)
        assertEquals("400 mg", updated.dosage)
        assertNull(updated.notes)
        assertEquals(LocalDate.of(2026, 11, 1), updated.startDate)
        assertEquals(LocalDate.of(2026, 11, 30), updated.endDate)
        assertFalse(updated.active)
        assertEquals(later, updated.updatedAt)
        assertEquals(t0, updated.createdAt)
        assertNull(updated.deletedAt)
        assertEquals(updated, repository.findById(userId, medication.id))
    }

    @Test
    fun `no actualiza medicamentos ajenos, inexistentes ni borrados`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val oscar = createUser(db, "oscar@example.com")
        val ana = createUser(db, "ana@example.com")
        val medication = medication()
        repository.create(oscar, medication)
        val input = MedicationInput("Otro", "1 mg", null, LocalDate.of(2026, 10, 30), null, true)

        assertNull(repository.update(ana, medication.id, input, t0.plusSeconds(1)))
        assertNull(repository.update(oscar, UUID.randomUUID(), input, t0.plusSeconds(1)))
        repository.softDelete(oscar, medication.id, t0.plusSeconds(2))
        assertNull(repository.update(oscar, medication.id, input, t0.plusSeconds(3)))

        assertEquals("Paracetamol", repository.findById(oscar, medication.id, includeDeleted = true)?.name)
    }

    // ---- borrado lógico ----

    @Test
    fun `borrar funciona una sola vez y solo para el dueno`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val oscar = createUser(db, "oscar@example.com")
        val ana = createUser(db, "ana@example.com")
        val medication = medication()
        repository.create(oscar, medication)
        val at = t0.plusSeconds(30)

        assertFalse(repository.softDelete(ana, medication.id, at))
        assertFalse(repository.softDelete(oscar, UUID.randomUUID(), at))
        assertTrue(repository.softDelete(oscar, medication.id, at))
        assertFalse(repository.softDelete(oscar, medication.id, at.plusSeconds(5)))

        val deleted = repository.findById(oscar, medication.id, includeDeleted = true)
        assertEquals(at, deleted?.deletedAt)
        assertEquals(at, deleted?.updatedAt)
    }

    @Test
    fun `borrar marca tambien sus horarios y conserva las tomas`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val userId = createUser(db)
        val target = medication()
        val other = medication(name = "Otro")
        repository.create(userId, target)
        repository.create(userId, other)
        val targetSchedule = insertSchedule(db, userId, target.id)
        val otherSchedule = insertSchedule(db, userId, other.id)
        val intake = insertIntake(db, userId, target.id)
        val at = t0.plusSeconds(30)

        assertTrue(repository.softDelete(userId, target.id, at))

        assertEquals(at, scheduleDeletedAt(db, targetSchedule))
        assertEquals(at, scheduleUpdatedAt(db, targetSchedule)) // sube updated_at para que la baja se sincronice
        assertNull(scheduleDeletedAt(db, otherSchedule))
        assertNull(intakeDeletedAt(db, intake))
    }

    @Test
    fun `la cuota cuenta solo los medicamentos propios y no borrados`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val oscar = createUser(db, "oscar@example.com")
        val ana = createUser(db, "ana@example.com")
        val toDelete = medication()
        repository.create(oscar, medication())
        repository.create(oscar, medication())
        repository.create(oscar, toDelete)
        repository.create(ana, medication())
        repository.create(ana, medication())
        repository.softDelete(oscar, toDelete.id, t0.plusSeconds(1))

        assertEquals(2L, repository.countActive(oscar))
        assertEquals(2L, repository.countActive(ana))
    }

    // ---- listado y sincronización ----

    @Test
    fun `lista solo lo propio, ordenado por fecha de cambio y luego por id`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val oscar = createUser(db, "oscar@example.com")
        val ana = createUser(db, "ana@example.com")
        val mine = listOf(
            medication(updatedAt = t0.plusSeconds(2)),
            medication(updatedAt = t0.plusSeconds(1)),
            medication(updatedAt = t0.plusSeconds(1)), // misma fecha: desempata el id
            medication(updatedAt = t0),
        )
        mine.forEach { repository.create(oscar, it) }
        repository.create(ana, medication(name = "De Ana"))

        val page = repository.listChanges(oscar, SyncQuery())

        assertEquals(expectedOrder(mine), page.items.map { it.id })
        assertNull(page.next)
    }

    @Test
    fun `los borrados solo aparecen con includeDeleted`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val userId = createUser(db)
        val kept = medication()
        val deleted = medication()
        repository.create(userId, kept)
        repository.create(userId, deleted)
        repository.softDelete(userId, deleted.id, t0.plusSeconds(10))

        val withoutDeleted = repository.listChanges(userId, SyncQuery()).items
        val withDeleted = repository.listChanges(userId, SyncQuery(includeDeleted = true)).items

        assertEquals(listOf(kept.id), withoutDeleted.map { it.id })
        assertEquals(setOf(kept.id, deleted.id), withDeleted.map { it.id }.toSet())
        assertNotNull(withDeleted.single { it.id == deleted.id }.deletedAt)
        assertNull(withDeleted.single { it.id == kept.id }.deletedAt)
    }

    @Test
    fun `updatedSince incluye el instante exacto`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val userId = createUser(db)
        val old = medication(updatedAt = t0)
        val boundary = medication(updatedAt = t0.plusSeconds(10))
        val recent = medication(updatedAt = t0.plusSeconds(20))
        listOf(old, boundary, recent).forEach { repository.create(userId, it) }

        val items = repository.listChanges(userId, SyncQuery(updatedSince = t0.plusSeconds(10))).items

        assertEquals(listOf(boundary.id, recent.id), items.map { it.id })
    }

    @Test
    fun `recorrer los cursores no repite ni omite registros, con cualquier limite`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val userId = createUser(db)
        // 7 medicamentos con solo 3 fechas distintas: hay empates que resuelve el id.
        val all = (0 until 7).map { medication(updatedAt = t0.plusSeconds((it % 3).toLong())) }
        all.forEach { repository.create(userId, it) }
        val expected = expectedOrder(all)

        listOf(1, 2, 3, 7, 100).forEach { limit ->
            val pages = repository.pages(userId, limit)

            assertEquals(expected, pages.flatten().map { it.id }, "limit=$limit")
            assertTrue(pages.all { it.size <= limit }, "limit=$limit")
            // Sin página vacía al final: 7 registros caben exactamente en ceil(7 / limit) páginas.
            assertEquals((7 + limit - 1) / limit, pages.size, "limit=$limit")
        }
    }

    @Test
    fun `un cursor de otro usuario no revela datos ajenos`() = withTestDatabase { db ->
        val repository = ExposedMedicationRepository(db)
        val oscar = createUser(db, "oscar@example.com")
        val ana = createUser(db, "ana@example.com")
        val oscarMedications = (0 until 3).map { medication(updatedAt = t0.plusSeconds(it.toLong())) }
        val anaMedications = (0 until 2).map { medication(updatedAt = t0.plusSeconds(it.toLong())) }
        oscarMedications.forEach { repository.create(oscar, it) }
        anaMedications.forEach { repository.create(ana, it) }

        val oscarCursor = repository.listChanges(oscar, SyncQuery(limit = 1)).next
        assertNotNull(oscarCursor)
        val items = repository.listChanges(ana, SyncQuery(cursor = oscarCursor)).items

        assertTrue(items.all { item -> anaMedications.any { it.id == item.id } })
    }

    // ---- utilidades de la prueba ----

    /**
     * Orden esperado: por fecha de cambio y luego por id. El id se compara como TEXTO, porque PostgreSQL ordena
     * los UUID byte a byte sin signo y UUID.compareTo de Java los compara como números con signo.
     */
    private fun expectedOrder(medications: List<Medication>): List<UUID> =
        medications.sortedWith(compareBy({ it.updatedAt }, { it.id.toString() })).map { it.id }

    /** Recorre todas las páginas pasando el cursor por su codificación, como haría un cliente HTTP. */
    private suspend fun MedicationRepository.pages(userId: UUID, limit: Int): List<List<Medication>> {
        val pages = mutableListOf<List<Medication>>()
        var cursor: SyncCursor? = null
        do {
            val page = listChanges(userId, SyncQuery(limit = limit, cursor = cursor))
            pages += page.items
            cursor = page.next?.let { CursorCodec.decode(CursorCodec.encode(it)) }
            check(pages.size <= 100) { "El recorrido de cursores no termina" }
        } while (cursor != null)
        return pages
    }

    private suspend fun insertSchedule(db: Database, userId: UUID, medicationId: UUID): UUID {
        val scheduleId = UUID.randomUUID()
        db.dbQuery {
            SchedulesTable.insert {
                it[SchedulesTable.id] = scheduleId
                it[SchedulesTable.userId] = userId
                it[SchedulesTable.medicationId] = medicationId
                it[SchedulesTable.timeOfDay] = LocalTime.of(8, 0)
                it[SchedulesTable.daysOfWeek] = 31.toShort()
                it[SchedulesTable.createdAt] = t0.toUtcOffset()
                it[SchedulesTable.updatedAt] = t0.toUtcOffset()
            }
        }
        return scheduleId
    }

    private suspend fun insertIntake(db: Database, userId: UUID, medicationId: UUID): UUID {
        val intakeId = UUID.randomUUID()
        db.dbQuery {
            IntakesTable.insert {
                it[IntakesTable.id] = intakeId
                it[IntakesTable.userId] = userId
                it[IntakesTable.medicationId] = medicationId
                it[IntakesTable.scheduledAt] = t0.toUtcOffset()
                it[IntakesTable.status] = "MISSED"
                it[IntakesTable.createdAt] = t0.toUtcOffset()
                it[IntakesTable.updatedAt] = t0.toUtcOffset()
            }
        }
        return intakeId
    }

    private suspend fun scheduleDeletedAt(db: Database, id: UUID): Instant? = db.dbQuery {
        SchedulesTable.selectAll().where { SchedulesTable.id eq id }.single()[SchedulesTable.deletedAt]?.toInstant()
    }

    private suspend fun scheduleUpdatedAt(db: Database, id: UUID): Instant = db.dbQuery {
        SchedulesTable.selectAll().where { SchedulesTable.id eq id }.single()[SchedulesTable.updatedAt].toInstant()
    }

    private suspend fun intakeDeletedAt(db: Database, id: UUID): Instant? = db.dbQuery {
        IntakesTable.selectAll().where { IntakesTable.id eq id }.single()[IntakesTable.deletedAt]?.toInstant()
    }
}