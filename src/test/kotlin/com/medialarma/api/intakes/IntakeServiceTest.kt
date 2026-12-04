package com.medialarma.api.intakes

import com.medialarma.api.MutableClock
import com.medialarma.api.common.AppException
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.medications.FakeMedicationRepository
import com.medialarma.api.medications.Medication
import com.medialarma.api.schedules.FakeScheduleRepository
import com.medialarma.api.schedules.Schedule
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

class IntakeServiceTest {

    private val clock = MutableClock(Instant.parse("2026-10-30T15:00:00Z"))
    private val intakes = FakeIntakeRepository()
    private val medications = FakeMedicationRepository()
    private val schedules = FakeScheduleRepository()
    private val service = IntakeService(intakes, medications, schedules, clock)
    private val oscar = UUID.randomUUID()
    private val ana = UUID.randomUUID()

    private val slot = Instant.parse("2026-10-30T14:00:00Z")
    private val takenTime = Instant.parse("2026-10-30T14:05:12Z")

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

    private suspend fun addSchedule(userId: UUID, medicationId: UUID, deleted: Boolean = false): UUID {
        val id = UUID.randomUUID()
        val now = clock.instant()
        schedules.create(
            userId,
            Schedule(id, medicationId, LocalTime.of(8, 0), listOf(1, 2, 3, 4, 5), now, now, if (deleted) now else null),
        )
        return id
    }

    private fun taken(at: Instant = takenTime) = IntakeInput(IntakeStatus.TAKEN, at)
    private val skipped = IntakeInput(IntakeStatus.SKIPPED, null)

    private fun newIntake(
        medicationId: UUID,
        id: UUID = UUID.randomUUID(),
        scheduleId: UUID? = null,
        scheduledAt: Instant = slot,
        input: IntakeInput = taken(),
    ) = NewIntake(id, medicationId, scheduleId, scheduledAt, input)

    // ---- crear ----

    @Test
    fun `crear guarda la toma con las marcas de tiempo del servidor`() = suspendTest {
        val medicationId = addMedication(oscar)
        val scheduleId = addSchedule(oscar, medicationId)
        val request = newIntake(medicationId, scheduleId = scheduleId)

        val result = service.create(oscar, request)

        assertTrue(result.created)
        val saved = result.intake
        assertEquals(request.id, saved.id)
        assertEquals(medicationId, saved.medicationId)
        assertEquals(scheduleId, saved.scheduleId)
        assertEquals(slot, saved.scheduledAt)
        assertEquals(IntakeStatus.TAKEN, saved.status)
        assertEquals(takenTime, saved.takenAt)
        assertEquals(clock.instant(), saved.createdAt)
        assertEquals(clock.instant(), saved.updatedAt)
        assertNull(saved.deletedAt)
    }

    @Test
    fun `una toma omitida se guarda sin takenAt y sin horario`() = suspendTest {
        val medicationId = addMedication(oscar)

        val result = service.create(oscar, newIntake(medicationId, input = skipped))

        assertEquals(IntakeStatus.SKIPPED, result.intake.status)
        assertNull(result.intake.takenAt)
        assertNull(result.intake.scheduleId)
    }

    @Test
    fun `repetir un POST devuelve lo guardado sin duplicar ni modificar`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newIntake(medicationId)
        service.create(oscar, request)
        clock.advance(Duration.ofMinutes(5))

        val again = service.create(oscar, request.copy(input = skipped))

        assertFalse(again.created)
        assertEquals(IntakeStatus.TAKEN, again.intake.status)
        assertEquals(1, service.list(oscar, SyncQuery(), IntakeFilter()).items.size)
    }

    @Test
    fun `repetir un POST de una toma ya borrada devuelve la borrada`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newIntake(medicationId)
        service.create(oscar, request)
        service.delete(oscar, request.id)

        val again = service.create(oscar, request)

        assertFalse(again.created)
        assertNotNull(again.intake.deletedAt)
    }

    @Test
    fun `un medicamento inexistente, ajeno o borrado da 400 INVALID_REFERENCE y no guarda nada`() = suspendTest {
        val others = addMedication(ana)
        val deleted = addMedication(oscar, deleted = true)

        for (medicationId in listOf(UUID.randomUUID(), others, deleted)) {
            val error = assertFailsWith<AppException.BadRequest> { service.create(oscar, newIntake(medicationId)) }
            assertEquals(400, error.status)
            assertEquals("INVALID_REFERENCE", error.code)
        }
        assertTrue(service.list(oscar, SyncQuery(), IntakeFilter()).items.isEmpty())
    }

    @Test
    fun `un horario inexistente, ajeno o de otro medicamento da 400 INVALID_REFERENCE`() = suspendTest {
        val medicationId = addMedication(oscar)
        val otherMedicationId = addMedication(oscar)
        val anasMedication = addMedication(ana)
        val ofOtherMedication = addSchedule(oscar, otherMedicationId)
        val anas = addSchedule(ana, anasMedication)

        for (scheduleId in listOf(UUID.randomUUID(), ofOtherMedication, anas)) {
            val error = assertFailsWith<AppException.BadRequest> {
                service.create(oscar, newIntake(medicationId, scheduleId = scheduleId))
            }
            assertEquals("INVALID_REFERENCE", error.code)
        }
        assertTrue(service.list(oscar, SyncQuery(), IntakeFilter()).items.isEmpty())
    }

    @Test
    fun `un horario ya borrado sigue aceptandose para no perder el historial`() = suspendTest {
        val medicationId = addMedication(oscar)
        val scheduleId = addSchedule(oscar, medicationId, deleted = true)

        val result = service.create(oscar, newIntake(medicationId, scheduleId = scheduleId))

        assertTrue(result.created)
        assertEquals(scheduleId, result.intake.scheduleId)
    }

    // ---- duplicados ----

    @Test
    fun `otra toma del mismo medicamento a la misma hora da 409 DUPLICATE_INTAKE`() = suspendTest {
        val medicationId = addMedication(oscar)
        service.create(oscar, newIntake(medicationId))

        val error = assertFailsWith<AppException.Conflict> { service.create(oscar, newIntake(medicationId)) }

        assertEquals(409, error.status)
        assertEquals("DUPLICATE_INTAKE", error.code)
        assertEquals(1, service.list(oscar, SyncQuery(), IntakeFilter()).items.size)
    }

    @Test
    fun `la misma hora en otro medicamento, o otra hora en el mismo, no es duplicado`() = suspendTest {
        val medicationId = addMedication(oscar)
        val otherMedicationId = addMedication(oscar)
        service.create(oscar, newIntake(medicationId))

        assertTrue(service.create(oscar, newIntake(otherMedicationId)).created)
        assertTrue(service.create(oscar, newIntake(medicationId, scheduledAt = slot.plusSeconds(3600))).created)
    }

    @Test
    fun `una ranura liberada al borrar la toma se puede volver a usar`() = suspendTest {
        val medicationId = addMedication(oscar)
        val first = newIntake(medicationId)
        service.create(oscar, first)
        service.delete(oscar, first.id)

        val second = service.create(oscar, newIntake(medicationId))

        assertTrue(second.created)
    }

    @Test
    fun `si otra peticion identica crea la toma justo antes, se devuelve lo guardado`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newIntake(medicationId)
        service.create(oscar, request)
        intakes.hideNextLookup = true

        val result = service.create(oscar, request)

        assertFalse(result.created)
        assertEquals(request.id, result.intake.id)
    }

    @Test
    fun `un id que pertenece a otro usuario da 409 ID_ALREADY_EXISTS y no toca nada`() = suspendTest {
        val oscarsMedication = addMedication(oscar)
        val anasMedication = addMedication(ana)
        val request = newIntake(oscarsMedication)
        service.create(oscar, request)

        val error = assertFailsWith<AppException.Conflict> {
            service.create(ana, newIntake(anasMedication, id = request.id, input = skipped))
        }

        assertEquals("ID_ALREADY_EXISTS", error.code)
        assertEquals(IntakeStatus.TAKEN, service.get(oscar, request.id).status)
        assertTrue(service.list(ana, SyncQuery(), IntakeFilter()).items.isEmpty())
    }

    // ---- consultar ----

    @Test
    fun `consultar una toma ajena, inexistente o borrada da 404`() = suspendTest {
        val medicationId = addMedication(oscar)
        val mine = newIntake(medicationId)
        val deleted = newIntake(medicationId, scheduledAt = slot.plusSeconds(60))
        service.create(oscar, mine)
        service.create(oscar, deleted)
        service.delete(oscar, deleted.id)

        assertEquals(mine.id, service.get(oscar, mine.id).id)
        assertFailsWith<AppException.NotFound> { service.get(ana, mine.id) }
        assertFailsWith<AppException.NotFound> { service.get(oscar, UUID.randomUUID()) }
        assertFailsWith<AppException.NotFound> { service.get(oscar, deleted.id) }
    }

    // ---- modificar ----

    private fun update(input: IntakeInput) = IntakeUpdate(input, null, null, null)

    @Test
    fun `pasar de omitida a tomada guarda takenAt y la fecha de modificacion, no la de creacion`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newIntake(medicationId, input = skipped)
        service.create(oscar, request)
        val createdAt = clock.instant()
        clock.advance(Duration.ofMinutes(10))

        val updated = service.update(oscar, request.id, update(taken()))

        assertEquals(IntakeStatus.TAKEN, updated.status)
        assertEquals(takenTime, updated.takenAt)
        assertEquals(clock.instant(), updated.updatedAt)
        assertEquals(createdAt, updated.createdAt)
        assertEquals(updated, service.get(oscar, request.id))
    }

    @Test
    fun `pasar de tomada a omitida deja takenAt en null`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newIntake(medicationId)
        service.create(oscar, request)

        val updated = service.update(oscar, request.id, update(skipped))

        assertEquals(IntakeStatus.SKIPPED, updated.status)
        assertNull(updated.takenAt)
    }

    @Test
    fun `una toma no puede cambiar de medicamento, horario ni hora programada pero repetirlos es valido`() = suspendTest {
        val medicationId = addMedication(oscar)
        val scheduleId = addSchedule(oscar, medicationId)
        val request = newIntake(medicationId, scheduleId = scheduleId)
        service.create(oscar, request)

        val error = assertFailsWith<AppException.Validation> {
            service.update(
                oscar,
                request.id,
                IntakeUpdate(skipped, UUID.randomUUID(), UUID.randomUUID(), slot.plusSeconds(1)),
            )
        }
        assertEquals(listOf("medicationId", "scheduleId", "scheduledAt"), error.details.orEmpty().map { it.field })
        assertEquals(IntakeStatus.TAKEN, service.get(oscar, request.id).status)

        val same = service.update(oscar, request.id, IntakeUpdate(skipped, medicationId, scheduleId, slot))
        assertEquals(IntakeStatus.SKIPPED, same.status)
    }

    @Test
    fun `actualizar una toma ajena, inexistente o borrada da 404`() = suspendTest {
        val medicationId = addMedication(oscar)
        val mine = newIntake(medicationId)
        val deleted = newIntake(medicationId, scheduledAt = slot.plusSeconds(60))
        service.create(oscar, mine)
        service.create(oscar, deleted)
        service.delete(oscar, deleted.id)

        assertFailsWith<AppException.NotFound> { service.update(ana, mine.id, update(skipped)) }
        assertFailsWith<AppException.NotFound> { service.update(oscar, UUID.randomUUID(), update(skipped)) }
        assertFailsWith<AppException.NotFound> { service.update(oscar, deleted.id, update(skipped)) }
        assertEquals(IntakeStatus.TAKEN, service.get(oscar, mine.id).status)
    }

    // ---- borrar ----

    @Test
    fun `borrar marca la baja con la hora del servidor y repetirlo no falla ni la cambia`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newIntake(medicationId)
        service.create(oscar, request)
        clock.advance(Duration.ofMinutes(3))
        val deletedAt = clock.instant()

        service.delete(oscar, request.id)
        clock.advance(Duration.ofMinutes(3))
        service.delete(oscar, request.id)

        val stored = service.list(oscar, SyncQuery(includeDeleted = true), IntakeFilter()).items.single()
        assertEquals(deletedAt, stored.deletedAt)
        assertEquals(deletedAt, stored.updatedAt)
    }

    @Test
    fun `borrar una toma ajena o inexistente da 404 y no toca nada`() = suspendTest {
        val medicationId = addMedication(oscar)
        val request = newIntake(medicationId)
        service.create(oscar, request)

        assertFailsWith<AppException.NotFound> { service.delete(ana, request.id) }
        assertFailsWith<AppException.NotFound> { service.delete(oscar, UUID.randomUUID()) }
        assertNull(service.get(oscar, request.id).deletedAt)
    }

    // ---- listar ----

    @Test
    fun `el listado devuelve solo lo del usuario y aplica los cuatro filtros`() = suspendTest {
        val medicationA = addMedication(oscar)
        val medicationB = addMedication(oscar)
        val anasMedication = addMedication(ana)
        val a1 = newIntake(medicationA, scheduledAt = slot)
        val a2 = newIntake(medicationA, scheduledAt = slot.plusSeconds(3600), input = skipped)
        val b1 = newIntake(medicationB, scheduledAt = slot.plusSeconds(7200))
        service.create(oscar, a1)
        service.create(oscar, a2)
        service.create(oscar, b1)
        service.create(ana, newIntake(anasMedication))

        suspend fun ids(filter: IntakeFilter) = service.list(oscar, SyncQuery(), filter).items.map { it.id }.toSet()

        assertEquals(setOf(a1.id, a2.id, b1.id), ids(IntakeFilter()))
        assertEquals(setOf(a1.id, a2.id), ids(IntakeFilter(medicationId = medicationA)))
        assertEquals(setOf(a2.id), ids(IntakeFilter(status = IntakeStatus.SKIPPED)))
        // from es inclusivo y to es exclusivo.
        assertEquals(setOf(a2.id, b1.id), ids(IntakeFilter(from = slot.plusSeconds(3600))))
        assertEquals(setOf(a1.id), ids(IntakeFilter(to = slot.plusSeconds(3600))))
        assertEquals(setOf(a2.id), ids(IntakeFilter(from = slot.plusSeconds(3600), to = slot.plusSeconds(7200))))
    }
}
