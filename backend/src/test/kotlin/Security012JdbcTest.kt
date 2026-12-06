package com.ecosuma

import com.ecosuma.data.LoginChannel
import com.ecosuma.data.PostgresUser
import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.data.PerfilRepository
import com.ecosuma.security.JwtService
import com.ecosuma.security.PasswordService
import java.time.OffsetDateTime
import com.ecosuma.data.RecoveryRepository
import com.ecosuma.database.DatabaseFactory
import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.database.configuracionesJdbc
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.util.UUID
import com.ecosuma.routes.authRoutes
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.application.Application
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Security012JdbcTest {
    @Test
    fun poolsRequireSeparateCompleteCredentials() {
        val env = JdbcPool.entries.flatMap { pool ->
            val prefix = "ECOSUMA_${pool.name}"
            listOf(
                "${prefix}_JDBC_URL" to "jdbc:postgresql://db.example.invalid:5432/ecosuma?sslmode=verify-full",
                "${prefix}_DB_USER" to "test_${pool.name}",
                "${prefix}_DB_PASSWORD" to "test-secret-${pool.name}"
            )
        }.toMap().toMutableMap()
        assertEquals(JdbcPool.entries.toSet(), configuracionesJdbc(env::get).keys)
        env["ECOSUMA_CORREO_DB_USER"] = env.getValue("ECOSUMA_API_DB_USER")
        assertFailsWith<IllegalArgumentException> { configuracionesJdbc(env::get) }
        env.remove("ECOSUMA_CORREO_DB_PASSWORD")
        env["PGPASSWORD"] = "legacy"
        val missing = assertFailsWith<IllegalArgumentException> { configuracionesJdbc(env::get) }
        assertTrue("ECOSUMA_CORREO_DB_PASSWORD" in missing.message.orEmpty())
        assertFalse("legacy" in missing.message.orEmpty())
        assertFailsWith<IllegalStateException> { DatabaseFactory.getConnection() }
    }

    @Test
    fun mailUsesOneTransactionAndInvalidatesByReceipt() = runBlocking {
        val receipt = UUID.randomUUID()
        val fake = JdbcDouble { sql ->
            when {
                "preparar_solicitud_correo" in sql -> mapOf("id_usuario" to 42L, "correo" to "titular@example.invalid")
                "crear_solicitud_correo" in sql -> mapOf("id_recuperacion" to 9L, "comprobante_envio" to receipt)
                else -> mapOf(1 to true)
            }
        }
        val repo = RecoveryRepository(fake.jdbc)
        val request = requireNotNull(repo.crearSolicitud("titular@example.invalid"))
        assertEquals(listOf(JdbcPool.CORREO), fake.pools)
        assertEquals(listOf("begin", "commit", "close"), fake.events)
        assertEquals(listOf("titular@example.invalid"), fake.parameters[0])
        assertEquals(42L, fake.parameters[1][1])
        assertEquals(43, (fake.parameters[1][2] as String).length)
        repo.invalidarPorErrorCorreo(request)
        assertEquals(listOf(9L, receipt), fake.parameters[2])
        assertEquals(listOf(JdbcPool.CORREO, JdbcPool.CORREO), fake.pools)
    }

    @Test
    fun wrongCodeCommitsAndExpiredResetIsRejected() = runBlocking {
        val fake = JdbcDouble { sql ->
            when {
                "preparar_verificacion_codigo" in sql -> mapOf("id_usuario" to 42L, "id_recuperacion" to 9L)
                "registrar_resultado_codigo" in sql -> mapOf(1 to false)
                else -> throw SQLException("sensitive server detail", "P1201")
            }
        }
        val repo = RecoveryRepository(fake.jdbc)
        assertNull(repo.verificarCodigo("titular@example.invalid", "123456"))
        assertEquals(listOf("begin", "commit", "close"), fake.events)
        assertEquals(listOf(42L, 9L), fake.parameters[1].take(2))
        assertTrue(fake.parameters[1].drop(2).all { it is String && it.length == 43 })
        assertFalse(repo.restablecerPassword("A".repeat(43), "Secreto123"))
        assertEquals(listOf(JdbcPool.API, JdbcPool.API), fake.pools)
    }

    @Test
    fun loginAndSessionUseApiWithoutReadingUserTables() = runBlocking {
        val password = "Secreto123"
        val fake = JdbcDouble { sql ->
            when {
                "buscar_identidad_login" in sql -> mapOf(
                    "id_usuario" to 42L, "nombre" to "Luz", "apellido" to "Sol",
                    "correo" to "titular@example.invalid", "password_hash" to PasswordService.hash(password),
                    "rol" to "CIUDADANO", "telefono" to null, "fecha_registro" to OffsetDateTime.now(),
                    "activo" to true, "version_token" to 3L, "colonia" to null, "avatar_url" to null,
                    "fecha_actualizacion" to null
                )
                "consultar_identidad_jwt" in sql -> mapOf("rol" to "CIUDADANO", "activo" to true, "version_token" to 3L)
                else -> mapOf(1 to false)
            }
        }
        val repo = PostgresUserRepository(fake.jdbc)
        assertEquals(42L, repo.authenticate(" titular@example.invalid ", password, LoginChannel.MOBILE)?.id)
        assertEquals(3L, repo.consultarIdentidad(42L)?.version)
        assertFalse(repo.verificarSesion(42L, "CIUDADANO", 2L))
        assertEquals(List(3) { JdbcPool.API }, fake.pools)
        assertEquals(listOf("titular@example.invalid", "MOBILE"), fake.parameters[0])
        assertEquals(listOf(42L, "CIUDADANO", 2L), fake.parameters[2])
        assertTrue(fake.sql.all { "ecosuma_api." in it })
    }

    @Test
    fun wrongChannelReturnsForbiddenWithoutIssuingJwt() = testApplication {
        val password = "Secreto123"
        val hash = PasswordService.hash(password)
        val fake = JdbcDouble { sql ->
            assertTrue("buscar_identidad_login" in sql)
            mapOf(
                "id_usuario" to 42L, "nombre" to "Luz", "apellido" to "Sol",
                "correo" to "titular@example.invalid", "password_hash" to hash,
                "rol" to "CIUDADANO", "telefono" to null, "fecha_registro" to OffsetDateTime.now(),
                "activo" to true, "version_token" to 3L, "colonia" to null, "avatar_url" to null,
                "fecha_actualizacion" to null
            )
        }
        fake.returnNoRows = { it.last() == "WEB" }
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            instalarAutenticacion { _, _, _ -> false }
            routing { authRoutes(PostgresUserRepository(fake.jdbc)) }
        }

        val response = client.post("/api/auth/web/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"titular@example.invalid","password":"$password"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertFalse(Regex("\"token\"\\s*:\\s*\"").containsMatchIn(response.bodyAsText()))
        assertEquals(listOf("WEB", "MOBILE"), fake.parameters.map { it.last() })
    }

    @Test
    fun profileBindsJwtVersionAndSqlNullIsAConflict() = runBlocking {
        val fake = JdbcDouble { mapOf(1 to null) }
        assertFalse(PerfilRepository(fake.jdbc).actualizarPassword(42L, 3L, "anterior", "nuevo"))
        assertEquals(listOf(JdbcPool.API), fake.pools)
        assertEquals(listOf(42L, 3L, "anterior", "nuevo"), fake.parameters.single())
        assertEquals("SELECT ecosuma_api.cambiar_password_propia(?, ?, ?, ?)", fake.sql.single())
    }

    @Test
    fun sqlFailureRollsBackAndDropsServerDetails() = runBlocking {
        val fake = JdbcDouble { throw SQLException("dato sensible", "42501") }
        val error = assertFailsWith<SQLException> {
            RecoveryRepository(fake.jdbc).verificarCodigo("titular@example.invalid", "123456")
        }
        assertEquals("42501", error.sqlState)
        assertNull(error.cause)
        assertFalse("dato sensible" in error.message.orEmpty())
        assertEquals(listOf("begin", "rollback", "close"), fake.events)
    }
}

private class JdbcDouble(private val row: (String) -> Map<Any, Any?>?) {
    var returnNoRows: (List<Any?>) -> Boolean = { false }
    val pools = mutableListOf<JdbcPool>()
    val sql = mutableListOf<String>()
    val parameters = mutableListOf<List<Any?>>()
    val events = mutableListOf<String>()
    val jdbc = SecurityJdbc { pool ->
        pools += pool
        proxy<Connection> { method, args ->
            when (method) {
                "prepareStatement" -> statement(args[0] as String)
                "setAutoCommit" -> events.add("begin")
                "commit", "rollback", "close" -> events.add(method)
                else -> error(method)
            }
        }
    }

    private fun statement(query: String): PreparedStatement {
        sql += query
        val argsByIndex = sortedMapOf<Int, Any?>()
        return proxy { method, args ->
            when (method) {
                "setObject" -> argsByIndex.put(args[0] as Int, args[1])
                "executeQuery" -> {
                    parameters.add(argsByIndex.values.toList())
                    result(if (returnNoRows(parameters.last())) null else row(query))
                }
                "close" -> null
                else -> error(method)
            }
        }
    }

    private fun result(row: Map<Any, Any?>?): ResultSet {
        var wasNull = false
        return proxy { method, args ->
            when (method) {
                "next" -> row != null
                "wasNull" -> wasNull
                "close" -> null
                "getLong", "getBoolean", "getString", "getObject" -> {
                    val value = requireNotNull(row).getValue(requireNotNull(args[0]))
                    wasNull = value == null
                    if (method == "getLong" && wasNull) 0L else value
                }
                else -> error(method)
            }
        }
    }

    private inline fun <reified T> proxy(crossinline invoke: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            invoke(method.name, args ?: emptyArray())
        } as T
}

internal fun Application.configureSecurity(buscarUsuario: suspend (Long) -> PostgresUser?) {
    instalarAutenticacion { id, role, version ->
        val user = buscarUsuario(id)
        user != null && user.activo && user.role.name == role &&
            JwtService.versionTokenValida(version, user.versionToken)
    }
}
