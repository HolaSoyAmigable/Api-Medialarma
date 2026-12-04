package com.medialarma.api.intakes

import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import java.time.Instant
import java.util.UUID

/** Toda operación recibe el userId tomado del token: un recurso ajeno se comporta como inexistente. */
interface IntakeRepository {
    /** Los borrados lógicos solo se devuelven con [includeDeleted]. */
    suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean = false): Intake?

    /** La toma no borrada que ocupa la ranura (medicamento + scheduledAt) del usuario, si existe. */
    suspend fun findActiveBySlot(userId: UUID, medicationId: UUID, scheduledAt: Instant): Intake?

    /** Devuelve false si el id ya existe o la ranura ya está ocupada por otra toma no borrada. */
    suspend fun create(userId: UUID, intake: Intake): Boolean

    /** Reemplaza estado y takenAt. Devuelve null si no existe, es ajena o está borrada. */
    suspend fun update(userId: UUID, id: UUID, input: IntakeInput, updatedAt: Instant): Intake?

    /** Devuelve true solo si ESTA llamada la borró (false si no existe, es ajena o ya estaba borrada). */
    suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean

    suspend fun listChanges(userId: UUID, query: SyncQuery, filter: IntakeFilter): Page<Intake>
}
