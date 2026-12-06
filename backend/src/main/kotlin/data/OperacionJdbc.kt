package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import java.sql.Connection
import java.sql.ResultSet

internal data class ActorOperacion(val id: Long, val version: Long)

internal suspend fun <T> SecurityJdbc.operacion(
    sql: String, vararg parametros: Any?, transaction: Boolean = false, convertir: (ResultSet) -> T
): List<T> = run(JdbcPool.API, transaction) { conexion ->
    conexion.filasOperacion(sql, *parametros, convertir = convertir)
}

internal suspend fun <T> SecurityJdbc.trabajo(
    sql: String, vararg parametros: Any?, retryAborted: Boolean = true, convertir: (ResultSet) -> T
): List<T> = run(JdbcPool.WORKER, transaction = true, retryAborted = retryAborted) { conexion ->
    conexion.filasOperacion(sql, *parametros, convertir = convertir)
}

internal fun <T> Connection.filasOperacion(
    sql: String, vararg parametros: Any?, convertir: (ResultSet) -> T
): List<T> =
    prepareStatement(sql).use { sentencia ->
        parametros.forEachIndexed { indice, valor ->
            if (valor is ByteArray) sentencia.setBytes(indice + 1, valor)
            else sentencia.setObject(indice + 1, valor)
        }
        sentencia.executeQuery().use { filas ->
            buildList { while (filas.next()) add(convertir(filas)) }
        }
    }
