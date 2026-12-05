package com.medialarma.api.users

import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.isUniqueViolation
import com.medialarma.api.common.toUtcOffset
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.util.Locale
import java.util.UUID

// Nota: dentro de los bloques de Exposed, un nombre sin calificar (id, email...) se refiere al parámetro
// de la función y no a la columna: por eso las columnas siempre se escriben como UsersTable.xxx.
class ExposedUserRepository(private val database: Database) : UserRepository {

    override suspend fun create(user: User, passwordHash: String): Boolean =
        try {
            database.dbQuery {
                UsersTable.insert {
                    it[UsersTable.id] = user.id
                    it[UsersTable.email] = user.email
                    it[UsersTable.passwordHash] = passwordHash
                    it[UsersTable.displayName] = user.displayName
                    it[UsersTable.timezone] = user.timezone
                    it[UsersTable.createdAt] = user.createdAt.toUtcOffset()
                    it[UsersTable.updatedAt] = user.updatedAt.toUtcOffset()
                    it[UsersTable.role] = user.role.name
                }
            }
            true
        } catch (e: Exception) {
            if (e.isUniqueViolation()) false else throw e
        }

    override suspend fun findById(id: UUID): User? = database.dbQuery {
        UsersTable.selectAll().where { UsersTable.id eq id }.singleOrNull()?.toUser()
    }

    override suspend fun findCredentialsByEmail(email: String): UserCredentials? = database.dbQuery {
        // lower(email) es la misma expresión del índice único, así PostgreSQL lo aprovecha.
        UsersTable.selectAll()
            .where { UsersTable.email.lowerCase() eq email.lowercase(Locale.ROOT) }
            .singleOrNull()
            ?.let { UserCredentials(it.toUser(), it[UsersTable.passwordHash]) }
    }

    override suspend fun updateProfile(
        id: UUID,
        displayName: String,
        timezone: String,
        updatedAt: Instant,
        phone: String?,
    ): User? = database.dbQuery {
        val updated = UsersTable.update({ UsersTable.id eq id }) {
            it[UsersTable.displayName] = displayName
            it[UsersTable.timezone] = timezone
            it[UsersTable.phone] = phone
            it[UsersTable.updatedAt] = updatedAt.toUtcOffset()
        }
        if (updated == 0) {
            null
        } else {
            UsersTable.selectAll().where { UsersTable.id eq id }.single().toUser()
        }
    }

    override suspend fun delete(id: UUID): Boolean = database.dbQuery {
        UsersTable.deleteWhere { UsersTable.id eq id } > 0
    }
}

private fun ResultRow.toUser() = User(
    id = this[UsersTable.id],
    email = this[UsersTable.email],
    displayName = this[UsersTable.displayName],
    timezone = this[UsersTable.timezone],
    createdAt = this[UsersTable.createdAt].toInstant(),
    updatedAt = this[UsersTable.updatedAt].toInstant(),
    role = Role.fromText(this[UsersTable.role]) ?: Role.PATIENT,
    phone = this[UsersTable.phone],
)