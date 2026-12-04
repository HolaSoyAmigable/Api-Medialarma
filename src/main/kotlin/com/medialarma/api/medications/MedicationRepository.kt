package com.medialarma.api.medications

import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import java.time.Instant
import java.util.UUID

/** Toda operación recibe el userId tomado del token: un recurso ajeno se comporta como inexistente. */
interface MedicationRepository {
    /** Los borrados lógicos solo se devuelven con [includeDeleted]. */
    suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean = false): Medication?

    /** Devuelve false si el id ya existe (de cualquier usuario). */
    suspend fun create(userId: UUID, medication: Medication): Boolean

    /** Reemplaza los campos editables. Devuelve null si no existe, es ajeno o está borrado. */
    suspend fun update(userId: UUID, id: UUID, input: MedicationInput, updatedAt: Instant): Medication?

    /**
     * Borrado lógico del medicamento y de sus horarios, en la misma transacción. Las tomas se conservan.
     * Devuelve true solo si ESTA llamada lo borró (false si no existe, es ajeno o ya estaba borrado).
     */
    suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean

    /** Medicamentos no borrados del usuario (para la cuota). */
    suspend fun countActive(userId: UUID): Long

    suspend fun listChanges(userId: UUID, query: SyncQuery): Page<Medication>
}