package com.medialarma.api.plugins

import com.auth0.jwt.exceptions.TokenExpiredException
import com.medialarma.api.auth.TokenService
import com.medialarma.api.auth.userIdOrNull
import com.medialarma.api.common.AppException
import com.medialarma.api.users.UserRepository
import io.ktor.http.auth.HttpAuthHeader
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import org.koin.ktor.ext.inject

/** Nombre del proveedor de autenticación; se usa en authenticate(...) al declarar rutas protegidas. */
const val JWT_AUTH = "auth-jwt"

fun Application.configureSecurity() {
    val tokenService by inject<TokenService>()
    val users by inject<UserRepository>()

    install(Authentication) {
        jwt(JWT_AUTH) {
            realm = "medialarma"
            verifier(tokenService.verifier)
            validate { credential ->
                // El subject debe ser un UUID; si no, el token no sirve aunque la firma sea válida.
                val principal = JWTPrincipal(credential.payload)
                val userId = principal.userIdOrNull() ?: return@validate null
                // Decisión de seguridad (ver cambios-al-contrato.md, sección 3.2): una cuenta borrada
                // pierde el acceso en la siguiente petición, aunque el token siga vigente.
                if (users.findById(userId) == null) return@validate null
                principal
            }
            challenge { _, _ ->
                // StatusPages convierte la excepción en la respuesta de error con el formato uniforme.
                if (call.hasExpiredToken(tokenService)) {
                    throw AppException.Unauthorized("TOKEN_EXPIRED", "El token de acceso expiró")
                }
                throw AppException.Unauthorized("UNAUTHORIZED", "No autenticado")
            }
        }
    }
}

/** True solo si la firma es válida y lo único que falla es la expiración (así no se revela nada más). */
private fun ApplicationCall.hasExpiredToken(tokenService: TokenService): Boolean {
    val token = (request.parseAuthorizationHeader() as? HttpAuthHeader.Single)?.blob ?: return false
    return try {
        tokenService.verifier.verify(token)
        false
    } catch (e: TokenExpiredException) {
        true
    } catch (e: Exception) {
        false
    }
}
