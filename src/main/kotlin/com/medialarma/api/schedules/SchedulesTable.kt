package com.medialarma.api.schedules

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.time
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object SchedulesTable : Table("schedules") {
    val id = javaUUID("id")
    val userId = javaUUID("user_id")
    val medicationId = javaUUID("medication_id")
    val timeOfDay = time("time_of_day")
    val daysOfWeek = short("days_of_week")
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    val deletedAt = timestampWithTimeZone("deleted_at").nullable()

    override val primaryKey = PrimaryKey(id)
}