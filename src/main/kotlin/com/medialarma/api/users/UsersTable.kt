package com.medialarma.api.users

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object UsersTable : Table("users") {
    val id = javaUUID("id")
    val email = varchar("email", 254)
    val passwordHash = varchar("password_hash", 100)
    val displayName = varchar("display_name", 60)
    val timezone = varchar("timezone", 64)
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    val role = varchar("role", 10)
    val phone = varchar("phone", 20).nullable()

    override val primaryKey = PrimaryKey(id)
}