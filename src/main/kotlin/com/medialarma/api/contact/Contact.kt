package com.medialarma.api.contact

import com.medialarma.api.common.NUL_CHAR_ISSUE
import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.hasNulChar
import com.medialarma.api.common.nowUtc
import com.medialarma.api.common.toUtcOffset
import com.medialarma.api.common.validateFields
import com.medialarma.api.users.UserRules
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.koin.dsl.module
import java.time.Clock
import java.time.Instant
import java.util.UUID

object ContactMessagesTable : Table("contact_messages") {
    val id = javaUUID("id")
    val name = varchar("name", 60)
    val email = varchar("email", 254)
    val message = varchar("message", ContactRules.MESSAGE_MAX_LENGTH)
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}

data class ContactMessage(val id: UUID, val name: String, val email: String, val message: String, val createdAt: Instant) {
    override fun toString() = "ContactMessage(id=$id)" // datos personales: no se imprimen
}

interface ContactRepository {
    suspend fun save(message: ContactMessage)
}

class ExposedContactRepository(private val database: Database) : ContactRepository {
    override suspend fun save(message: ContactMessage) {
        database.dbQuery {
            ContactMessagesTable.insert {
                it[ContactMessagesTable.id] = message.id
                it[ContactMessagesTable.name] = message.name
                it[ContactMessagesTable.email] = message.email
                it[ContactMessagesTable.message] = message.message
                it[ContactMessagesTable.createdAt] = message.createdAt.toUtcOffset()
            }
        }
    }
}

object ContactRules {
    const val MESSAGE_MAX_LENGTH = 2000

    fun messageIssue(message: String): String? = when {
        message.hasNulChar() -> NUL_CHAR_ISSUE
        message.length in 1..MESSAGE_MAX_LENGTH -> null
        else -> "Debe tener entre 1 y $MESSAGE_MAX_LENGTH caracteres"
    }
}

/** Cuerpo de POST /contact. */
@Serializable
data class ContactRequest(val name: String = "", val email: String = "", val message: String = "") {
    override fun toString() = "ContactRequest()"
}

@Serializable
data class ContactResponse(val id: String, val receivedAt: String)

class ContactService(private val contacts: ContactRepository, private val clock: Clock) {
    suspend fun send(request: ContactRequest): ContactMessage {
        val name = UserRules.normalizeDisplayName(request.name)
        val email = UserRules.normalizeEmail(request.email)
        val message = request.message.trim()
        validateFields {
            field("name", UserRules.displayNameIssue(name))
            field("email", UserRules.emailIssue(email))
            field("message", ContactRules.messageIssue(message))
        }
        val saved = ContactMessage(UUID.randomUUID(), name, email, message, clock.nowUtc())
        contacts.save(saved)
        return saved
    }
}

/** Formulario "Contáctame". Es público (se usa desde el login), así que va con su propio límite por IP. */
fun Route.contactRoutes(service: ContactService) {
    post("/contact") {
        val saved = service.send(call.receive<ContactRequest>())
        call.respond(HttpStatusCode.Created, ContactResponse(saved.id.toString(), saved.createdAt.toString()))
    }
}

val contactModule = module {
    single<ContactRepository> { ExposedContactRepository(get()) }
    single { ContactService(get(), get()) }
}
