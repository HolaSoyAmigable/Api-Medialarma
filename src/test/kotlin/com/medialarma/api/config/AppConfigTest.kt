package com.medialarma.api.config

import io.ktor.server.config.MapApplicationConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Arranque seguro (Fase 8, 5.6): en producción se rechazan los valores de desarrollo. */
class AppConfigTest {

    private val goodPassword = "una-clave-larga-y-aleatoria-1" // 29 caracteres
    private val goodSecret = "s".repeat(40)

    private fun database(password: String = goodPassword) =
        DatabaseConfig("jdbc:postgresql://db:5432/medialarma", "medialarma", password)

    private fun jwt(secret: String = goodSecret) = JwtConfig(secret, "medialarma-api", "medialarma-app")

    private fun production(db: DatabaseConfig = database(), jwt: JwtConfig = jwt()) =
        AppConfig(db, jwt, AppEnvironment.PRODUCTION)

    @Test
    fun `en desarrollo se aceptan los valores de desarrollo`() {
        val config = AppConfig(database(DevDefaults.DB_PASSWORD), jwt(DevDefaults.JWT_SECRET))

        assertEquals(AppEnvironment.DEVELOPMENT, config.environment)
    }

    @Test
    fun `en produccion se aceptan valores propios`() {
        assertEquals(AppEnvironment.PRODUCTION, production().environment)
    }

    @Test
    fun `en produccion se rechaza el secreto JWT de desarrollo sin repetir su valor`() {
        val error = assertFailsWith<IllegalArgumentException> { production(jwt = jwt(DevDefaults.JWT_SECRET)) }

        assertTrue(error.message.orEmpty().contains("JWT_SECRET"))
        assertFalse(error.message.orEmpty().contains(DevDefaults.JWT_SECRET))
    }

    @Test
    fun `en produccion se rechaza la contrasena de base de datos de desarrollo sin repetir su valor`() {
        val error = assertFailsWith<IllegalArgumentException> { production(db = database(DevDefaults.DB_PASSWORD)) }

        assertTrue(error.message.orEmpty().contains("DB_PASSWORD"))
        assertFalse(error.message.orEmpty().contains(DevDefaults.DB_PASSWORD))
    }

    @Test
    fun `en produccion la contrasena de base de datos debe tener al menos 16 caracteres`() {
        assertFailsWith<IllegalArgumentException> { production(db = database("a".repeat(15))) }
        assertFailsWith<IllegalArgumentException> { production(db = database("")) }
        assertEquals(AppEnvironment.PRODUCTION, production(db = database("a".repeat(16))).environment)
    }

    @Test
    fun `APP_ENV acepta mayusculas y espacios y rechaza cualquier otro valor`() {
        assertEquals(AppEnvironment.PRODUCTION, AppEnvironment.parse(" Production "))
        assertEquals(AppEnvironment.DEVELOPMENT, AppEnvironment.parse("DEVELOPMENT"))
        assertFailsWith<IllegalArgumentException> { AppEnvironment.parse("prod") }
        assertFailsWith<IllegalArgumentException> { AppEnvironment.parse("") }
    }

    @Test
    fun `los valores por defecto de application yaml son los que DevDefaults reconoce`() {
        val yaml = requireNotNull(javaClass.classLoader.getResourceAsStream("application.yaml")) {
            "No se encontró application.yaml en resources"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

        assertTrue(yaml.contains("\$JWT_SECRET:${DevDefaults.JWT_SECRET}"), "El secreto de desarrollo de application.yaml cambió")
        assertTrue(yaml.contains("\$DB_PASSWORD:${DevDefaults.DB_PASSWORD}"), "La contraseña de desarrollo de application.yaml cambió")
        assertTrue(yaml.contains("\$APP_ENV:development"), "Falta la variable APP_ENV en application.yaml")
    }

    @Test
    fun `toAppConfig usa development si no hay APP_ENV y respeta production`() {
        fun config(environment: String?, password: String, secret: String) = MapApplicationConfig().apply {
            environment?.let { put("medialarma.environment", it) }
            put("medialarma.database.url", "jdbc:postgresql://db:5432/medialarma")
            put("medialarma.database.user", "medialarma")
            put("medialarma.database.password", password)
            put("medialarma.jwt.secret", secret)
            put("medialarma.jwt.issuer", "medialarma-api")
            put("medialarma.jwt.audience", "medialarma-app")
        }

        assertEquals(
            AppEnvironment.DEVELOPMENT,
            config(null, DevDefaults.DB_PASSWORD, DevDefaults.JWT_SECRET).toAppConfig().environment,
        )
        assertEquals(AppEnvironment.PRODUCTION, config("production", goodPassword, goodSecret).toAppConfig().environment)
        assertFailsWith<IllegalArgumentException> {
            config("production", DevDefaults.DB_PASSWORD, DevDefaults.JWT_SECRET).toAppConfig()
        }
        assertFailsWith<IllegalArgumentException> { config("prod", goodPassword, goodSecret).toAppConfig() }
    }
}
