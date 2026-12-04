package com.medialarma.api.auth

import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.toUtcOffset
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.util.UUID

class ExposedRefreshTokenRepository(private val database: Database) : RefreshTokenRepository {

    override suspend fun insert(token: RefreshToken) {
        database.dbQuery {
            RefreshTokensTable.insert {
                it[RefreshTokensTable.id] = token.id
                it[RefreshTokensTable.userId] = token.userId
                it[RefreshTokensTable.tokenHash] = token.tokenHash
                it[RefreshTokensTable.expiresAt] = token.expiresAt.toUtcOffset()
                it[RefreshTokensTable.revokedAt] = token.revokedAt?.toUtcOffset()
                it[RefreshTokensTable.createdAt] = token.createdAt.toUtcOffset()
            }
        }
    }

    override suspend fun findByHash(tokenHash: String): RefreshToken? = database.dbQuery {
        RefreshTokensTable.selectAll()
            .where { RefreshTokensTable.tokenHash eq tokenHash }
            .singleOrNull()
            ?.toRefreshToken()
    }

    override suspend fun revoke(id: UUID, at: Instant): Boolean = database.dbQuery {
        val updated = RefreshTokensTable.update({
            (RefreshTokensTable.id eq id) and RefreshTokensTable.revokedAt.isNull()
        }) {
            it[RefreshTokensTable.revokedAt] = at.toUtcOffset()
        }
        updated > 0
    }

    override suspend fun revokeAllForUser(userId: UUID, at: Instant): Int = database.dbQuery {
        RefreshTokensTable.update({
            (RefreshTokensTable.userId eq userId) and RefreshTokensTable.revokedAt.isNull()
        }) {
            it[RefreshTokensTable.revokedAt] = at.toUtcOffset()
        }
    }
}

private fun ResultRow.toRefreshToken() = RefreshToken(
    id = this[RefreshTokensTable.id],
    userId = this[RefreshTokensTable.userId],
    tokenHash = this[RefreshTokensTable.tokenHash],
    expiresAt = this[RefreshTokensTable.expiresAt].toInstant(),
    revokedAt = this[RefreshTokensTable.revokedAt]?.toInstant(),
    createdAt = this[RefreshTokensTable.createdAt].toInstant(),
)