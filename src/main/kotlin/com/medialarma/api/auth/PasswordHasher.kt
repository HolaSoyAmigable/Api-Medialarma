package com.medialarma.api.auth

import at.favre.lib.crypto.bcrypt.BCrypt
import com.medialarma.api.users.UserRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** El servicio de autenticación depende de esta interfaz, no de BCrypt (así las pruebas usan un doble rápido). */
interface PasswordHasher {
    suspend fun hash(password: String): String
    suspend fun verify(password: String, hash: String): Boolean
}

/**
 * BCrypt es a propósito lento (con costo 12, unos 250 ms): hace carísimo probar contraseñas por fuerza bruta.
 * Usa mucha CPU, así que corre en Dispatchers.Default y no bloquea los hilos de Netty.
 */
class BcryptPasswordHasher(private val cost: Int = 12) : PasswordHasher {

    override suspend fun hash(password: String): String = withContext(Dispatchers.Default) {
        BCrypt.withDefaults().hashToString(cost, password.toCharArray())
    }

    override suspend fun verify(password: String, hash: String): Boolean {
        // BCrypt lanza excepción con más de 72 bytes; una contraseña así nunca pudo guardarse, luego no coincide.
        if (password.toByteArray(Charsets.UTF_8).size > UserRules.PASSWORD_MAX_BYTES) return false
        return withContext(Dispatchers.Default) {
            BCrypt.verifyer().verify(password.toCharArray(), hash).verified
        }
    }
}