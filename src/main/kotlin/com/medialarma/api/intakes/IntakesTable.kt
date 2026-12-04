package com.medialarma.api.intakes

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object IntakesTable : Table("intakes") {
    val id = javaUUID("id")
    val userId = javaUUID("user_id")
    val medicationId = javaUUID("medication_id")
    val scheduleId = javaUUID("schedule_id").nullable()
    val scheduledAt = timestampWithTimeZone("scheduled_at")
    val status = varchar("status", 10)
    val takenAt = timestampWithTimeZone("taken_at").nullable()
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    val deletedAt = timestampWithTimeZone("deleted_at").nullable()

    override val primaryKey = PrimaryKey(id)
}