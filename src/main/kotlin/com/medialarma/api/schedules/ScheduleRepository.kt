package com.medialarma.api.schedules

import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import java.time.Instant
import java.util.UUID

/** Toda operación recibe el userId tomado del token: un recurso ajeno se comporta como inexistente. */
interface ScheduleRepository {
    /** Los borrados lógicos solo se devuelven con [includeDeleted]. */
    suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean = false): Schedule?

    /** Devuelve false si el id ya existe (de cualquier usuario). */
    suspend fun create(userId: UUID, schedule: Schedule): Boolean

    /** Reemplaza hora y días. Devuelve null si no existe, es ajeno o está borrado. */
    suspend fun update(userId: UUID, id: UUID, input: ScheduleInput, updatedAt: Instant): Schedule?

    /** Devuelve true solo si ESTA llamada lo borró (false si no existe, es ajeno o ya estaba borrado). */
    suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean

    /** Horarios no borrados de un medicamento del usuario (para la cuota). */
    suspend fun countActiveForMedication(userId: UUID, medicationId: UUID): Long

    /** [medicationId] filtra por medicamento; null devuelve los de todos. */
    suspend fun listChanges(userId: UUID, query: SyncQuery, medicationId: UUID?): Page<Schedule>
}
