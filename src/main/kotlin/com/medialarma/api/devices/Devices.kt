package com.medialarma.api.devices

import com.medialarma.api.auth.userId
import com.medialarma.api.care.CaregiverLinksTable
import com.medialarma.api.common.AppException
import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.hasNulChar
import com.medialarma.api.common.nowUtc
import com.medialarma.api.common.toUtcOffset
import com.medialarma.api.common.validateFields
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.koin.dsl.module
import java.time.Clock
import java.time.Instant
import java.util.UUID

// ---------------------------------------------------------------- tabla y repositorio

/** Tokens de Firebase Cloud Messaging. Un token pertenece a una sola cuenta: el último que lo registró. */
object DevicesTable : Table("devices") {
    val token = varchar("token", DeviceRules.TOKEN_MAX_LENGTH)
    val userId = javaUUID("user_id")
    val platform = varchar("platform", 20)
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")

    override val primaryKey = PrimaryKey(token)
}

interface DeviceRepository {
    /** Registra el token para el usuario; si otra cuenta lo tenía (se cambió de sesión en el teléfono), pasa a esta. */
    suspend fun register(userId: UUID, token: String, platform: String, at: Instant)

    /** Solo borra el token si es del usuario. */
    suspend fun unregister(userId: UUID, token: String)

    /** Tokens de todos los cuidadores vinculados al paciente (para los avisos push). */
    suspend fun caregiverTokens(patientId: UUID): List<String>

    /** Firebase avisa que estos tokens ya no existen (app desinstalada): se borran. */
    suspend fun deleteTokens(tokens: Collection<String>)
}

class ExposedDeviceRepository(private val database: Database) : DeviceRepository {

    override suspend fun register(userId: UUID, token: String, platform: String, at: Instant) {
        database.dbQuery {
            val now = at.toUtcOffset()
            DevicesTable.deleteWhere { DevicesTable.token eq token }
            DevicesTable.insert {
                it[DevicesTable.token] = token
                it[DevicesTable.userId] = userId
                it[DevicesTable.platform] = platform
                it[DevicesTable.createdAt] = now
                it[DevicesTable.updatedAt] = now
            }
        }
    }

    override suspend fun unregister(userId: UUID, token: String) {
        database.dbQuery {
            DevicesTable.deleteWhere { (DevicesTable.token eq token) and (DevicesTable.userId eq userId) }
        }
    }

    override suspend fun caregiverTokens(patientId: UUID): List<String> = database.dbQuery {
        DevicesTable
            .join(CaregiverLinksTable, JoinType.INNER, DevicesTable.userId, CaregiverLinksTable.caregiverId)
            .select(DevicesTable.token)
            .where { CaregiverLinksTable.patientId eq patientId }
            .map { it[DevicesTable.token] }
            .distinct()
    }

    override suspend fun deleteTokens(tokens: Collection<String>) {
        if (tokens.isEmpty()) return
        database.dbQuery { DevicesTable.deleteWhere { DevicesTable.token inList tokens } }
    }
}

// ---------------------------------------------------------------- reglas, servicio y rutas

object DeviceRules {
    /** Los tokens de FCM rondan los 160 caracteres; el margen cubre cambios de formato. */
    const val TOKEN_MAX_LENGTH = 512
    val PLATFORMS = setOf("android")

    fun tokenIssue(token: String): String? = when {
        token.isBlank() -> "Es obligatorio"
        token.length > TOKEN_MAX_LENGTH -> "Debe tener máximo $TOKEN_MAX_LENGTH caracteres"
        token.hasNulChar() || token.any { it.isWhitespace() } -> "No puede tener espacios ni caracteres de control"
        else -> null
    }

    fun platformIssue(platform: String): String? = if (platform in PLATFORMS) null else "Debe ser android"
}

/** Cuerpo de POST /devices. */
@Serializable
data class DeviceRequest(val token: String = "", val platform: String = "android") {
    override fun toString() = "DeviceRequest(platform=$platform)" // el token no se imprime en los logs
}

class DeviceService(private val devices: DeviceRepository, private val clock: Clock) {
    suspend fun register(userId: UUID, request: DeviceRequest) {
        validateFields {
            field("token", DeviceRules.tokenIssue(request.token))
            field("platform", DeviceRules.platformIssue(request.platform))
        }
        devices.register(userId, request.token, request.platform, clock.nowUtc())
    }

    /** Idempotente: dar de baja un token que no existe (o ajeno) también termina bien. */
    suspend fun unregister(userId: UUID, token: String) {
        if (DeviceRules.tokenIssue(token) != null) throw AppException.NotFound("Dispositivo")
        devices.unregister(userId, token)
    }
}

/** El teléfono registra su token al iniciar sesión y lo da de baja al cerrarla. */
fun Route.deviceRoutes(service: DeviceService) {
    route("/devices") {
        post {
            service.register(call.userId(), call.receive<DeviceRequest>())
            call.respond(HttpStatusCode.NoContent)
        }
        delete("/{token}") {
            service.unregister(call.userId(), call.parameters["token"].orEmpty())
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

val devicesModule = module {
    single<DeviceRepository> { ExposedDeviceRepository(get()) }
    single { DeviceService(get(), get()) }
}
