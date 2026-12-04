package com.medialarma.api.medications

import com.medialarma.api.MutableClock
import com.medialarma.api.common.AppException
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.suspendTest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MedicationServiceTest {

    private val clock = MutableClock(Instant.parse("2026-10-30T15:00:00Z"))
    private val repository = FakeMedicationRepository()
    private val service = MedicationService(repository, clock)
    private val oscar = UUID.randomUUID()
    private val ana = UUID.randomUUID()

    private fun input(name: String = "Paracetamol") = MedicationInput(
        name = name,
        dosage = "500 mg",
        notes = "Tomar despues de comer",
        startDate = LocalDate.of(2026, 10, 30),
        endDate = null,
        active = true,
    )

    private fun newMedication(id: UUID = UUID.randomUUID(), name: String = "Paracetamol") =
        NewMedication(id, input(name))

    private suspend fun fillQuota(userId: UUID): NewMedication {
        val first = newMedication()
        service.create(userId, first)
        repeat(MedicationService.MAX_ACTIVE_PER_USER - 1) { service.create(userId, newMedication()) }
        return first
    }

    // ---- crear ----

    @Test
    fun `crear guarda el medicamento con las marcas de tiempo del servidor`() = suspendTest {
        val request = newMedication()

        val result = service.create(oscar, request)

        assertTrue(result.created)
        assertEquals(request.id, result.medication.id)
        assertEquals("Paracetamol", result.medication.name)
        assertEquals(clock.instant(), result.medication.createdAt)
        assertEquals(clock.instant(), result.medication.updatedAt)
        assertNull(result.medication.deletedAt)
        assertEquals(result.medication, service.get(oscar, request.id))
    }

    @Test
    fun `repetir un POST devuelve lo guardado sin duplicar ni modificar`() = suspendTest {
        val id = UUID.randomUUID()
        service.create(oscar, newMedication(id, name = "Original"))
        clock.advance(Duration.ofMinutes(5))

        val replay = service.create(oscar, newMedication(id, name = "Distinto"))

        assertFalse(replay.created)
        assertEquals("Original", replay.medication.name)
        assertEquals(1L, repository.countActive(oscar))
    }

    @Test
    fun `repetir un POST de un medicamento ya borrado devuelve el borrado`() = suspendTest {
        val id = UUID.randomUUID()
        service.create(oscar, newMedication(id))
        service.delete(oscar, id)

        val replay = service.create(oscar, newMedication(id))

        assertFalse(replay.created)
        assertNotNull(replay.medication.deletedAt)
        assertEquals(0L, repository.countActive(oscar))
    }

    @Test
    fun `un id que pertenece a otro usuario da 409 ID_ALREADY_EXISTS y no toca nada`() = suspendTest {
        val id = UUID.randomUUID()
        service.create(ana, newMedication(id, name = "De Ana"))

        val error = assertFailsWith<AppException.Conflict> { service.create(oscar, newMedication(id)) }

        assertEquals(409, error.status)
        assertEquals("ID_ALREADY_EXISTS", error.code)
        assertEquals("De Ana", service.get(ana, id).name)
        assertFailsWith<AppException.NotFound> { service.get(oscar, id) }
    }

    @Test
    fun `si otra peticion crea el mismo id justo antes del insert, se devuelve lo guardado`() = suspendTest {
        val id = UUID.randomUUID()
        service.create(oscar, newMedication(id, name = "Primera"))
        repository.hideNextLookup = true // la primera búsqueda del servicio "no ve" el registro

        val result = service.create(oscar, newMedication(id, name = "Segunda"))

        assertFalse(result.created)
        assertEquals("Primera", result.medication.name)
        assertEquals(1L, repository.countActive(oscar))
    }

    // ---- cuota ----

    @Test
    fun `el medicamento 201 da 409 QUOTA_EXCEEDED`() = suspendTest {
        fillQuota(oscar)

        val error = assertFailsWith<AppException.Conflict> { service.create(oscar, newMedication()) }

        assertEquals(409, error.status)
        assertEquals("QUOTA_EXCEEDED", error.code)
        assertEquals(200L, repository.countActive(oscar))
    }

    @Test
    fun `reintentar un medicamento existente funciona aunque se haya llegado a la cuota`() = suspendTest {
        val first = fillQuota(oscar)

        val replay = service.create(oscar, first)

        assertFalse(replay.created)
        assertEquals(first.id, replay.medication.id)
    }

    @Test
    fun `borrar un medicamento libera cupo`() = suspendTest {
        val first = fillQuota(oscar)
        service.delete(oscar, first.id)

        val result = service.create(oscar, newMedication())

        assertTrue(result.created)
        assertEquals(200L, repository.countActive(oscar))
    }

    @Test
    fun `la cuota es por usuario`() = suspendTest {
        fillQuota(ana)

        assertTrue(service.create(oscar, newMedication()).created)
    }

    // ---- consultar ----

    @Test
    fun `consultar un medicamento ajeno, inexistente o borrado da 404`() = suspendTest {
        val mine = newMedication()
        val deleted = newMedication()
        service.create(oscar, mine)
        service.create(oscar, deleted)
        service.delete(oscar, deleted.id)

        assertEquals(mine.id, service.get(oscar, mine.id).id)
        listOf<suspend () -> Any?>(
            { service.get(ana, mine.id) },
            { service.get(oscar, UUID.randomUUID()) },
            { service.get(oscar, deleted.id) },
        ).forEach { call ->
            val error = assertFailsWith<AppException.NotFound> { call() }
            assertEquals(404, error.status)
            assertEquals("NOT_FOUND", error.code)
        }
    }

    // ---- modificar ----

    @Test
    fun `actualizar cambia los campos y la fecha de modificacion, no la de creacion`() = suspendTest {
        val request = newMedication()
        service.create(oscar, request)
        val createdAt = clock.instant()
        clock.advance(Duration.ofMinutes(10))
        val changes = MedicationInput("Ibuprofeno", "400 mg", null, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), false)

        val updated = service.update(oscar, request.id, changes)

        assertEquals("Ibuprofeno", updated.name)
        assertEquals("400 mg", updated.dosage)
        assertNull(updated.notes)
        assertEquals(LocalDate.of(2026, 11, 30), updated.endDate)
        assertFalse(updated.active)
        assertEquals(clock.instant(), updated.updatedAt)
        assertEquals(createdAt, updated.createdAt)
        assertEquals(updated, service.get(oscar, request.id))
    }

    @Test
    fun `actualizar un medicamento ajeno, inexistente o borrado da 404`() = suspendTest {
        val mine = newMedication()
        val deleted = newMedication()
        service.create(oscar, mine)
        service.create(oscar, deleted)
        service.delete(oscar, deleted.id)

        listOf<suspend () -> Any?>(
            { service.update(ana, mine.id, input()) },
            { service.update(oscar, UUID.randomUUID(), input()) },
            { service.update(oscar, deleted.id, input()) },
        ).forEach { call -> assertFailsWith<AppException.NotFound> { call() } }
        assertEquals("Paracetamol", service.get(oscar, mine.id).name)
    }

    // ---- borrar ----

    @Test
    fun `borrar marca la baja con la hora del servidor y repetirlo no falla ni la cambia`() = suspendTest {
        val request = newMedication()
        service.create(oscar, request)
        clock.advance(Duration.ofMinutes(1))
        val deletedAt = clock.instant()

        service.delete(oscar, request.id)
        clock.advance(Duration.ofMinutes(1))
        service.delete(oscar, request.id) // repetido: termina bien (204)

        val stored = service.list(oscar, SyncQuery(includeDeleted = true)).items.single { it.id == request.id }
        assertEquals(deletedAt, stored.deletedAt)
        assertFailsWith<AppException.NotFound> { service.get(oscar, request.id) }
    }

    @Test
    fun `borrar un medicamento ajeno o inexistente da 404 y no toca nada`() = suspendTest {
        val mine = newMedication()
        service.create(oscar, mine)

        assertFailsWith<AppException.NotFound> { service.delete(ana, mine.id) }
        assertFailsWith<AppException.NotFound> { service.delete(oscar, UUID.randomUUID()) }

        assertNull(service.get(oscar, mine.id).deletedAt)
    }

    // ---- listar ----

    @Test
    fun `el listado devuelve solo lo del usuario y respeta includeDeleted`() = suspendTest {
        val kept = newMedication()
        val deleted = newMedication()
        service.create(oscar, kept)
        service.create(oscar, deleted)
        service.create(ana, newMedication(name = "De Ana"))
        service.delete(oscar, deleted.id)

        val visible = service.list(oscar, SyncQuery()).items
        val all = service.list(oscar, SyncQuery(includeDeleted = true)).items

        assertEquals(listOf(kept.id), visible.map { it.id })
        assertEquals(setOf(kept.id, deleted.id), all.map { it.id }.toSet())
    }
}