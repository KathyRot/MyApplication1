package com.ecosuma

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.database.JdbcPool
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

class DatabasePoolsRealTest {

    @Test
    fun validarTresPoolsReales() {
        assumeTrue(
            System.getenv("ECOSUMA_QA_SESSION") == "QA_KTOR_20261207" &&
            System.getenv("ECOSUMA_REAL_POOLS_TEST") == "true"
        )
        val urlEsperada = "jdbc:postgresql://127.0.0.1:55436/ecosuma_final_integral_prueba?sslmode=verify-full"

        for (pool in listOf("API", "WORKER", "CORREO")) {
            check(System.getenv("ECOSUMA_${pool}_JDBC_URL") == urlEsperada) {
                "Destino JDBC no autorizado para $pool"
            }
        }

        try {
            DatabaseFactory.init()

            for (pool in JdbcPool.entries) {
                DatabaseFactory.getConnection(pool).use { connection ->

                    assertTrue(connection.isValid(5))

                    connection.createStatement().use { statement ->

                        statement.executeQuery(
                            """
                            SELECT current_user,
                                   current_database(),
                                   ssl,
                                   version,
                                   cipher
                            FROM pg_catalog.pg_stat_ssl
                            WHERE pid = pg_backend_pid()
                            """.trimIndent()
                        ).use { result ->

                            assertTrue(result.next())

                            val usuario = result.getString(1)
                            val base = result.getString(2)
                            val tls = result.getBoolean(3)
                            val version = result.getString(4)
                            val cifrado = result.getString(5)

                            val esperado = when (pool) {
                                JdbcPool.API -> "eco_katy_api"
                                JdbcPool.WORKER -> "eco_katy_worker"
                                JdbcPool.CORREO -> "eco_katy_correo"
                            }

                            assertEquals(esperado, usuario)
                            assertEquals(
                                "ecosuma_final_integral_prueba",
                                base
                            )
                            assertTrue(tls)

                            println(
                                "POOL ${pool.name}: OK | " +
                                "Usuario: $usuario | " +
                                "Base: $base | " +
                                "TLS: $version | " +
                                "Cifrado: $cifrado"
                            )
                        }
                    }
                }
            }
        } finally {
            DatabaseFactory.close()
        }
    }
}
