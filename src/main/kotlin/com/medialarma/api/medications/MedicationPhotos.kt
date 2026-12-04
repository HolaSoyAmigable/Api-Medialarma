package com.medialarma.api.medications

import com.medialarma.api.common.AppException
import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.nowUtc
import com.medialarma.api.common.toUtcOffset
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Instant
import java.util.UUID

/** La imagen va en su propia tabla para que listar medicamentos no lea los bytes de las fotos. */
object MedicationPhotosTable : Table("medication_photos") {
    val medicationId = javaUUID("medication_id")
    val contentType = varchar("content_type", 30)
    val data = binary("data")
    val updatedAt = timestampWithTimeZone("updated_at")

    override val primaryKey = PrimaryKey(medicationId)
}

/** Foto guardada: tipo de contenido (image/jpeg o image/png) y bytes. */
class MedicationPhoto(val contentType: String, val bytes: ByteArray) {
    override fun toString() = "MedicationPhoto(contentType=$contentType, bytes=${bytes.size})"
}

interface MedicationPhotoRepository {
    /**
     * Reemplaza la foto y marca el medicamento como modificado (photoUpdatedAt y updatedAt), para que los
     * demás teléfonos se enteren al sincronizar. Devuelve null si el medicamento no existe, es ajeno o está borrado.
     */
    suspend fun save(userId: UUID, medicationId: UUID, photo: MedicationPhoto, at: Instant): Medication?

    /** Null si no hay foto, o si el medicamento no existe, es ajeno o está borrado. */
    suspend fun find(userId: UUID, medicationId: UUID): MedicationPhoto?
}

class ExposedMedicationPhotoRepository(private val database: Database) : MedicationPhotoRepository {

    override suspend fun save(userId: UUID, medicationId: UUID, photo: MedicationPhoto, at: Instant): Medication? =
        database.dbQuery {
            val now = at.toUtcOffset()
            val owned = (MedicationsTable.id eq medicationId) and
                    (MedicationsTable.userId eq userId) and
                    MedicationsTable.deletedAt.isNull()
            val updated = MedicationsTable.update({ owned }) {
                it[MedicationsTable.photoUpdatedAt] = now
                it[MedicationsTable.updatedAt] = now
            }
            if (updated == 0) return@dbQuery null

            // Misma transacción que la marca del medicamento: o se guardan las dos cosas o ninguna.
            MedicationPhotosTable.deleteWhere { MedicationPhotosTable.medicationId eq medicationId }
            MedicationPhotosTable.insert {
                it[MedicationPhotosTable.medicationId] = medicationId
                it[MedicationPhotosTable.contentType] = photo.contentType
                it[MedicationPhotosTable.data] = photo.bytes
                it[MedicationPhotosTable.updatedAt] = now
            }
            ExposedMedicationRepository.selectMedication(medicationId)
        }

    override suspend fun find(userId: UUID, medicationId: UUID): MedicationPhoto? = database.dbQuery {
        MedicationPhotosTable
            .join(MedicationsTable, JoinType.INNER, MedicationPhotosTable.medicationId, MedicationsTable.id)
            .select(MedicationPhotosTable.contentType, MedicationPhotosTable.data)
            .where {
                (MedicationPhotosTable.medicationId eq medicationId) and
                        (MedicationsTable.userId eq userId) and
                        MedicationsTable.deletedAt.isNull()
            }
            .singleOrNull()
            ?.let { MedicationPhoto(it[MedicationPhotosTable.contentType], it[MedicationPhotosTable.data]) }
    }
}

class MedicationPhotoService(
    private val photos: MedicationPhotoRepository,
    private val clock: Clock,
) {
    /** [contentType] es el tipo declarado por el cliente; se confirma con los primeros bytes de la imagen. */
    suspend fun upload(userId: UUID, medicationId: UUID, contentType: String?, bytes: ByteArray): Medication {
        val type = PhotoRules.normalizeContentType(contentType)
            ?: throw AppException.UnsupportedMediaType("La foto debe enviarse como image/jpeg o image/png")
        if (bytes.isEmpty()) throw AppException.BadRequest("INVALID_PHOTO", "La foto está vacía")
        if (bytes.size > PhotoRules.MAX_BYTES) throw PhotoRules.tooLarge()
        if (!PhotoRules.matches(type, bytes)) {
            throw AppException.BadRequest("INVALID_PHOTO", "El archivo no es una imagen ${type.substringAfter('/')} válida")
        }
        return photos.save(userId, medicationId, MedicationPhoto(type, bytes), clock.nowUtc())
            ?: throw AppException.NotFound("Medicamento")
    }

    suspend fun download(userId: UUID, medicationId: UUID): MedicationPhoto =
        photos.find(userId, medicationId) ?: throw AppException.NotFound("Foto")
}

object PhotoRules {
    /** Igual que en la app: la cámara comprime la foto por debajo de 2 MB antes de guardarla. */
    const val MAX_BYTES = 2 * 1024 * 1024

    private const val JPEG = "image/jpeg"
    private const val PNG = "image/png"

    fun tooLarge() = AppException.PayloadTooLarge("PHOTO_TOO_LARGE", "La foto no puede pesar más de 2 MB")

    /** "image/jpeg; charset=..." → "image/jpeg". Solo se aceptan JPEG y PNG. */
    fun normalizeContentType(raw: String?): String? {
        val type = raw?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return when (type) {
            JPEG, "image/jpg" -> JPEG
            PNG -> PNG
            else -> null
        }
    }

    /** Compara la "firma" del archivo: un JPEG empieza con FF D8 FF y un PNG con 89 50 4E 47. */
    fun matches(type: String, bytes: ByteArray): Boolean {
        fun startsWith(vararg sig: Int) = bytes.size >= sig.size && sig.indices.all { (bytes[it].toInt() and 0xFF) == sig[it] }
        return when (type) {
            JPEG -> startsWith(0xFF, 0xD8, 0xFF)
            PNG -> startsWith(0x89, 0x50, 0x4E, 0x47)
            else -> false
        }
    }
}
