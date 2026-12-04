package com.medialarma.api.care

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object LinkCodesTable : Table("link_codes") {
    val code = char("code", 6)
    val patientId = javaUUID("patient_id")
    val expiresAt = timestampWithTimeZone("expires_at")
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(code)
}

object CaregiverLinksTable : Table("caregiver_links") {
    val patientId = javaUUID("patient_id")
    val caregiverId = javaUUID("caregiver_id")
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(patientId, caregiverId)
}
