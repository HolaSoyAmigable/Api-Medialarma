package com.medialarma.api.care

import kotlinx.serialization.Serializable

@Serializable
data class LinkCodeResponse(val code: String, val expiresAt: String)

/** Cuerpo de POST /caregiver/patients. */
@Serializable
data class LinkPatientRequest(val code: String = "")

@Serializable
data class LinkedUserResponse(
    val id: String,
    val displayName: String,
    val email: String,
    val linkedAt: String,
    val phone: String?,
)

// Sin valores por defecto: así takenAt (null si no se tomó) sí aparece en el JSON.
@Serializable
data class PatientIntakeResponse(
    val id: String,
    val medicationId: String,
    val medicationName: String,
    val scheduledAt: String,
    val status: String,
    val takenAt: String?,
)

fun LinkCode.toResponse() = LinkCodeResponse(code, expiresAt.toString())

fun LinkedUser.toResponse() = LinkedUserResponse(id.toString(), displayName, email, linkedAt.toString(), phone)

fun PatientIntake.toResponse() = PatientIntakeResponse(
    id = id.toString(),
    medicationId = medicationId.toString(),
    medicationName = medicationName,
    scheduledAt = scheduledAt.toString(),
    status = status.name,
    takenAt = takenAt?.toString(),
)
