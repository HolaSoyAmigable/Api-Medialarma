package com.medialarma.api.config

import io.ktor.server.config.ApplicationConfig
import java.util.Locale

/**
 * Valores de desarrollo que trae application.yaml cuando falta una variable de entorno.
 * Deben coincidir con ese archivo (lo comprueba AppConfigTest) para que el arranque en producción los reconozca.
 */
object DevDefaults {
    const val DB_PASSWORD = "medialarma_dev"
    const val JWT_SECRET = "dev-only-secret-change-me-0123456789abcdef"
}

/** Entorno en el que corre la API. Se elige con la variable APP_ENV (por defecto, development). */
enum class AppEnvironment {
    DEVELOPMENT,
    PRODUCTION,
    ;

    companion object {
        /** Falla ante cualquier otro valor (por ejemplo "prod"): un error de escritura no debe desactivar las protecciones. */
        fun parse(raw: String): AppEnvironment = when (raw.trim().lowercase(Locale.ROOT)) {
            "development" -> DEVELOPMENT
            "production" -> PRODUCTION
            else -> throw IllegalArgumentException("APP_ENV debe ser development o production (se recibió '$raw')")
        }
    }
}

data class DatabaseConfig(
    val url: String,
    val user: String,
    val password: String,
) {
    // Evita que la contraseña aparezca si alguien imprime el objeto por accidente.
    override fun toString() = "DatabaseConfig(url=$url, user=$user, password=***)"
}

data class JwtConfig(
    val secret: String,
    val issuer: String,
    val audience: String,
) {
    init {
        require(secret.length >= 32) { "JWT_SECRET debe tener al menos 32 caracteres" }
    }

    override fun toString() = "JwtConfig(issuer=$issuer, audience=$audience, secret=***)"
}

data class AppConfig(
    val database: DatabaseConfig,
    val jwt: JwtConfig,
    val environment: AppEnvironment = AppEnvironment.DEVELOPMENT,
) {
    init {
        if (environment == AppEnvironment.PRODUCTION) requireSafeForProduction()
    }

    /**
     * En producción la API se niega a arrancar si detecta los valores de desarrollo: un olvido en el archivo .env
     * dejaría la base protegida con una clave pública y los tokens firmados con un secreto que está en el repositorio.
     * Los mensajes nombran la variable, nunca su valor.
     */
    private fun requireSafeForProduction() {
        require(jwt.secret != DevDefaults.JWT_SECRET) {
            "APP_ENV=production, pero JWT_SECRET trae el valor de desarrollo. Define un secreto propio de 32 caracteres aleatorios o más."
        }
        require(database.password != DevDefaults.DB_PASSWORD) {
            "APP_ENV=production, pero DB_PASSWORD trae el valor de desarrollo. Define una contraseña propia, larga y aleatoria."
        }
        require(database.password.length >= MIN_PRODUCTION_DB_PASSWORD_LENGTH) {
            "APP_ENV=production, pero DB_PASSWORD tiene menos de $MIN_PRODUCTION_DB_PASSWORD_LENGTH caracteres."
        }
    }

    private companion object {
        const val MIN_PRODUCTION_DB_PASSWORD_LENGTH = 16
    }
}

/** Construye la configuración tipada a partir de application.yaml (que a su vez lee variables de entorno). */
fun ApplicationConfig.toAppConfig(): AppConfig = AppConfig(
    database = DatabaseConfig(
        url = property("medialarma.database.url").getString(),
        user = property("medialarma.database.user").getString(),
        password = property("medialarma.database.password").getString(),
    ),
    jwt = JwtConfig(
        secret = property("medialarma.jwt.secret").getString(),
        issuer = property("medialarma.jwt.issuer").getString(),
        audience = property("medialarma.jwt.audience").getString(),
    ),
    environment = AppEnvironment.parse(propertyOrNull("medialarma.environment")?.getString() ?: "development"),
)
