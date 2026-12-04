package com.medialarma.api.schedules

import com.medialarma.api.MutableClock
import com.medialarma.api.common.AppException
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.medications.FakeMedicationRepository
import com.medialarma.api.medications.Medication
import com.medialarma.api.suspendTest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScheduleServiceTest {

    private val clock = MutableClock(Instant.parse("2026-10-30T15:00:00Z"))
    private val schedules = FakeScheduleRepository()
    private val medications = FakeMedicationRepository()
    private val service = ScheduleService(schedules, medications, clock)
    private val oscar = UUID.randomUUID()
    private val ana = UUID.randomUUID()

    private suspend fun addMedication(userId: UUID, deleted: Boolean = false): UUID {
        val id = UUID.randomUUID()
        val now = clock.instant()
        medications.create(
            userId,
            Medication(
                id = id,
                name = "Paracetamol",
                dosage = "500 mg",
                notes = null,
                startDate = LocalDate.of(2026, 10, 30),
                endDate = null,
                active = true,
                createdAt = now,
                updatedAt = now,
                deletedAt = if (deleted) now else null,
            ),
        )
        return id
    }

    private fun input(time: LocalTime = LocalTime.of(8, 0), days: List<Int> = listOf(1, 2, 3, 4, 5)) =
        ScheduleInput(time, days)

    private fun newSchedule(medicationId: UUID, id: UUID = UUID.randomUUID(), time: LocalTime = LocalTime.of(8, 0)) =
        NewSchedule(id, medicationId, input(time))

    private suspend fun fillQuota(userId: UUID, medicationId: UUID): NewSchedule {
        val first = newSchedule(medicationId)
        service.create(userId, first)
        repeat(ScheduleRules.MAX_PER_MEDICATION - 1) { service.create(userId, newSchedule(medicationId)) }
        return first
    }

    // ---- crear ----

    @Test
    fun `crear guarda el horario con las marcas de tiempo del servidor`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newSchedule(medicationId, time = LocalTime.of(22, 30))

        val result = service.create(oscar, request)

        assertTrue(result.created)
        val saved = result.schedule
        assertEquals(request.id, saved.id)
        assertEquals(medicationId, saved.medicationId)
        assertEquals(LocalTime.of(22, 30), saved.timeOfDay)
        assertEquals(listOf(1, 2, 3, 4, 5), saved.daysOfWeek)
        assertEquals(clock.instant(), saved.createdAt)
        assertEquals(clock.instant(), saved.updatedAt)
        assertNull(saved.deletedAt)
    }

    @Test
    fun `repetir un POST devuelve lo guardado sin duplicar ni modificar`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newSchedule(medicationId)
        service.create(oscar, request)
        clock.advance(Duration.ofMinutes(5))

        val again = service.create(oscar, request.copy(input = input(LocalTime.of(9, 0))))

        assertFalse(again.created)
        assertEquals(LocalTime.of(8, 0), again.schedule.timeOfDay)
        assertEquals(1, service.list(oscar, SyncQuery(), null).items.size)
    }

    @Test
    fun `repetir un POST de un horario ya borrado devuelve el borrado`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newSchedule(medicationId)
        service.create(oscar, request)
        service.delete(oscar, request.id)

        val again = service.create(oscar, request)

        assertFalse(again.created)
        assertNotNull(again.schedule.deletedAt)
    }

    @Test
    fun `un medicamento inexistente, ajeno o borrado da 400 INVALID_REFERENCE y no guarda nada`() = suspendTest {
        val others = addMedication(ana)
        val deleted = addMedication(oscar, deleted = true)

        for (medicationId in listOf(UUID.randomUUID(), others, deleted)) {
            val error = assertFailsWith<AppException.BadRequest> {
                service.create(oscar, newSchedule(medicationId))
            }
            assertEquals(400, error.status)
            assertEquals("INVALID_REFERENCE", error.code)
        }
        assertTrue(service.list(oscar, SyncQuery(), null).items.isEmpty())
    }

    @Test
    fun `el decimotercer horario de un medicamento da 409 QUOTA_EXCEEDED`() = suspendTest {
        val medicationId = addMedication(oscar)
        fillQuota(oscar, medicationId)

        val error = assertFailsWith<AppException.Conflict> { service.create(oscar, newSchedule(medicationId)) }

        assertEquals(409, error.status)
        assertEquals("QUOTA_EXCEEDED", error.code)
    }

    @Test
    fun `reintentar un horario existente funciona aunque se haya llegado a la cuota`() = suspendTest {
        val medicationId = addMedication(oscar)
        val first = fillQuota(oscar, medicationId)

        val again = service.create(oscar, first)

        assertFalse(again.created)
        assertEquals(first.id, again.schedule.id)
    }

    @Test
    fun `borrar un horario libera cupo y la cuota es por medicamento`() = suspendTest {
        val medicationId = addMedication(oscar)
        val otherMedicationId = addMedication(oscar)
        val first = fillQuota(oscar, medicationId)

        // Otro medicamento del mismo usuario tiene su propio cupo.
        assertTrue(service.create(oscar, newSchedule(otherMedicationId)).created)

        service.delete(oscar, first.id)
        assertTrue(service.create(oscar, newSchedule(medicationId)).created)
    }

    @Test
    fun `un id que pertenece a otro usuario da 409 ID_ALREADY_EXISTS y no toca nada`() = suspendTest {
        val oscarsMedication = addMedication(oscar)
        val anasMedication = addMedication(ana)
        val request = newSchedule(oscarsMedication)
        service.create(oscar, request)

        val error = assertFailsWith<AppException.Conflict> {
            service.create(ana, NewSchedule(request.id, anasMedication, input(LocalTime.of(23, 0))))
        }

        assertEquals("ID_ALREADY_EXISTS", error.code)
        assertEquals(LocalTime.of(8, 0), service.get(oscar, request.id).timeOfDay)
        assertTrue(service.list(ana, SyncQuery(), null).items.isEmpty())
    }

    @Test
    fun `si otra peticion crea el mismo id justo antes del insert, se devuelve lo guardado`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newSchedule(medicationId)
        service.create(oscar, request)
        schedules.hideNextLookup = true

        val result = service.create(oscar, request)

        assertFalse(result.created)
        assertEquals(request.id, result.schedule.id)
    }

    // ---- consultar ----

    @Test
    fun `consultar un horario ajeno, inexistente o borrado da 404`() = suspendTest {
        val medicationId = addMedication(oscar)
        val mine = newSchedule(medicationId)
        val deleted = newSchedule(medicationId)
        service.create(oscar, mine)
        service.create(oscar, deleted)
        service.delete(oscar, deleted.id)

        assertEquals(mine.id, service.get(oscar, mine.id).id)
        for (id in listOf(mine.id to ana, UUID.randomUUID() to oscar, deleted.id to oscar)) {
            val error = assertFailsWith<AppException.NotFound> { service.get(id.second, id.first) }
            assertEquals(404, error.status)
            assertEquals("NOT_FOUND", error.code)
        }
    }

    // ---- modificar ----

    @Test
    fun `actualizar cambia hora y dias y la fecha de modificacion, no la de creacion`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newSchedule(medicationId)
        service.create(oscar, request)
        val createdAt = clock.instant()
        clock.advance(Duration.ofMinutes(10))

        val updated = service.update(oscar, request.id, ScheduleUpdate(input(LocalTime.of(21, 15), listOf(6, 7)), null))

        assertEquals(LocalTime.of(21, 15), updated.timeOfDay)
        assertEquals(listOf(6, 7), updated.daysOfWeek)
        assertEquals(medicationId, updated.medicationId)
        assertEquals(clock.instant(), updated.updatedAt)
        assertEquals(createdAt, updated.createdAt)
        assertEquals(updated, service.get(oscar, request.id))
    }

    @Test
    fun `un horario no puede cambiar de medicamento pero indicar el mismo es valido`() = suspendTest {
        val medicationId = addMedication(oscar)
        val otherMedicationId = addMedication(oscar)
        val request = newSchedule(medicationId)
        service.create(oscar, request)

        val error = assertFailsWith<AppException.Validation> {
            service.update(oscar, request.id, ScheduleUpdate(input(LocalTime.of(9, 0)), otherMedicationId))
        }
        assertEquals(listOf("medicationId"), error.details.orEmpty().map { it.field })
        assertEquals(LocalTime.of(8, 0), service.get(oscar, request.id).timeOfDay)

        val ok = service.update(oscar, request.id, ScheduleUpdate(input(LocalTime.of(9, 0)), medicationId))
        assertEquals(LocalTime.of(9, 0), ok.timeOfDay)
    }

    @Test
    fun `actualizar un horario ajeno, inexistente o borrado da 404`() = suspendTest {
        val medicationId = addMedication(oscar)
        val mine = newSchedule(medicationId)
        val deleted = newSchedule(medicationId)
        service.create(oscar, mine)
        service.create(oscar, deleted)
        service.delete(oscar, deleted.id)
        val update = ScheduleUpdate(input(LocalTime.of(10, 0)), null)

        assertFailsWith<AppException.NotFound> { service.update(ana, mine.id, update) }
        assertFailsWith<AppException.NotFound> { service.update(oscar, UUID.randomUUID(), update) }
        assertFailsWith<AppException.NotFound> { service.update(oscar, deleted.id, update) }
        assertEquals(LocalTime.of(8, 0), service.get(oscar, mine.id).timeOfDay)
    }

    // ---- borrar ----

    @Test
    fun `borrar marca la baja con la hora del servidor y repetirlo no falla ni la cambia`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newSchedule(medicationId)
        service.create(oscar, request)
        clock.advance(Duration.ofMinutes(3))
        val deletedAt = clock.instant()

        service.delete(oscar, request.id)
        clock.advance(Duration.ofMinutes(3))
        service.delete(oscar, request.id)

        val stored = service.list(oscar, SyncQuery(includeDeleted = true), null).items.single()
        assertEquals(deletedAt, stored.deletedAt)
        assertEquals(deletedAt, stored.updatedAt)
    }

    @Test
    fun `borrar un horario ajeno o inexistente da 404 y no toca nada`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newSchedule(medicationId)
        service.create(oscar, request)

        assertFailsWith<AppException.NotFound> { service.delete(ana, request.id) }
        assertFailsWith<AppException.NotFound> { service.delete(oscar, UUID.randomUUID()) }
        assertNull(service.get(oscar, request.id).deletedAt)
    }

    // ---- listar ----

    @Test
    fun `el listado devuelve solo lo del usuario, filtra por medicamento y respeta includeDeleted`() = suspendTest {
        val medicationA = addMedication(oscar)
        val medicationB = addMedication(oscar)
        val anasMedication = addMedication(ana)
        val a = newSchedule(medicationA)
        val b = newSchedule(medicationB)
        val deleted = newSchedule(medicationA)
        service.create(oscar, a)
        service.create(oscar, b)
        service.create(oscar, deleted)
        service.create(ana, newSchedule(anasMedication))
        service.delete(oscar, deleted.id)

        val all = service.list(oscar, SyncQuery(), null).items.map { it.id }.toSet()
        val onlyA = service.list(oscar, SyncQuery(), medicationA).items.map { it.id }
        val withDeleted = service.list(oscar, SyncQuery(includeDeleted = true), medicationA).items.map { it.id }.toSet()

        assertEquals(setOf(a.id, b.id), all)
        assertEquals(listOf(a.id), onlyA)
        assertEquals(setOf(a.id, deleted.id), withDeleted)
        assertTrue(service.list(oscar, SyncQuery(), anasMedication).items.isEmpty())
    }
}
