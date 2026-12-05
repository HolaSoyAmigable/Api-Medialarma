package com.medialarma.api.medications

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.date
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object MedicationsTable : Table("medications") {
    val id = javaUUID("id")
    val userId = javaUUID("user_id")
    val name = varchar("name", 100)
    val dosage = varchar("dosage", 50)
    val notes = varchar("notes", 500).nullable()
    val startDate = date("start_date")
    val endDate = date("end_date").nullable()
    val active = bool("active")
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    val deletedAt = timestampWithTimeZone("deleted_at").nullable()
    val photoUpdatedAt = timestampWithTimeZone("photo_updated_at").nullable()
    val stock = integer("stock").nullable()
    val refillThreshold = integer("refill_threshold").nullable()
    val asNeeded = bool("as_needed")
    val maxDailyDoses = integer("max_daily_doses").nullable()
    val instructions = varchar("instructions", 100)

    override val primaryKey = PrimaryKey(id)
}