package com.ecosuma.database

import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal class SecurityJdbc(private val connect: (JdbcPool) -> Connection = DatabaseFactory::getConnection) {
    suspend fun <T> run(
        pool: JdbcPool, transaction: Boolean = false, readOnlySnapshot: Boolean = false,
        retryAborted: Boolean = true, operation: (Connection) -> T
    ): T =
        withContext(Dispatchers.IO) {
            var attempt = 1
            while (true) {
                try {
                    return@withContext connect(pool).use { connection ->
                        if (readOnlySnapshot) {
                            connection.transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ
                            connection.isReadOnly = true
                        }
                        if (transaction || readOnlySnapshot) connection.inTransaction(operation) else operation(connection)
                    }
                } catch (error: SQLException) {
                    // Estos estados garantizan que PostgreSQL abortó la operación.
                    if (!retryAborted || attempt == 3 || (error.sqlState != "40001" && error.sqlState != "40P01")) {
                        throw SQLException("Error PostgreSQL de seguridad", error.sqlState)
                    }
                    delay(25L * attempt)
                    attempt++
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("Reintentos JDBC agotados")
        }
}

private fun <T> Connection.inTransaction(operation: (Connection) -> T): T {
    autoCommit = false
    try {
        val result = operation(this)
        commit()
        return result
    } catch (error: Throwable) {
        try {
            rollback()
        } catch (_: SQLException) {
            // use cierra la conexión. Evitar reintentar si no se pudo confirmar la reversión.
            if (error is SQLException) throw SQLException("No se pudo revertir JDBC", "08007")
        }
        throw error
    }
}

internal fun <T> Connection.fila(sql: String, vararg params: Any?, read: (ResultSet) -> T): T? =
    prepareStatement(sql).use { statement ->
        params.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
        statement.executeQuery().use { rows -> if (rows.next()) read(rows) else null }
    }
