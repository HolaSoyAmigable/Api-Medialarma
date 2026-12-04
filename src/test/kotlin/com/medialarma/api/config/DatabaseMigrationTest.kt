package com.medialarma.api.config

import com.medialarma.api.TestPostgres
import com.medialarma.api.auth.RefreshTokensTable
import com.medialarma.api.intakes.IntakesTable
import com.medialarma.api.medications.MedicationsTable
import com.medialarma.api.schedules.SchedulesTable
import com.medialarma.api.users.UsersTable
import com.medialarma.api.care.CaregiverLinksTable
import com.medialarma.api.care.LinkCodesTable
import com.medialarma.api.contact.ContactMessagesTable
import com.medialarma.api.devices.DevicesTable
import com.medialarma.api.medications.MedicationPhotosTable
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DatabaseMigrationTest {

    private val tables: List<Table> = listOf(
        UsersTable, RefreshTokensTable, MedicationsTable, SchedulesTable, IntakesTable,
        // Unidad 4 (migración V2)
        MedicationPhotosTable, LinkCodesTable, CaregiverLinksTable, DevicesTable, ContactMessagesTable,
    )

    @Test
    fun `las migraciones se aplican en una base vacia y se pueden repetir`() {
        DatabaseFactory.createDataSource(TestPostgres.newDatabaseConfig()).use { dataSource ->
            DatabaseFactory.migrate(dataSource)
            DatabaseFactory.migrate(dataSource) // la segunda vez no debe hacer nada ni fallar
        }
    }

    @Test
    fun `las tablas de Exposed coinciden con el esquema de la migracion`() {
        DatabaseFactory.createDataSource(TestPostgres.newDatabaseConfig()).use { dataSource ->
            DatabaseFactory.migrate(dataSource)
            val database = DatabaseFactory.connect(dataSource)

            // selectAll() nombra cada columna declarada: si alguna no existe en la BD, la consulta falla.
            transaction(database) {
                tables.forEach { table -> assertEquals(0, table.selectAll().toList().size) }
            }
        }
    }

    @Test
    fun `el indice unico de correo no distingue mayusculas`() {
        DatabaseFactory.createDataSource(TestPostgres.newDatabaseConfig()).use { dataSource ->
            DatabaseFactory.migrate(dataSource)

            dataSource.connection.use { connection ->
                connection.autoCommit = true
                val insert = """
                    INSERT INTO users (id, email, password_hash, display_name)
                    VALUES (gen_random_uuid(), ?, 'hash', 'Prueba')
                """.trimIndent()

                connection.prepareStatement(insert).use { it.setString(1, "Oscar@Example.com"); it.executeUpdate() }

                val error = assertFailsWith<SQLException> {
                    connection.prepareStatement(insert).use { it.setString(1, "oscar@example.com"); it.executeUpdate() }
                }
                assertEquals("23505", error.sqlState) // 23505 = violación de unicidad
            }
        }
    }
}