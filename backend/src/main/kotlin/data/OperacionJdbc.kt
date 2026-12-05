package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import java.sql.ResultSet

internal data class ActorOperacion(val id: Long, val version: Long)

internal suspend fun <T> SecurityJdbc.operacion(
    sql: String, vararg parametros: Any?, convertir: (ResultSet) -> T
): List<T> = run(JdbcPool.API) { conexion ->
    conexion.prepareStatement(sql).use { sentencia ->
        parametros.forEachIndexed { indice, valor -> sentencia.setObject(indice + 1, valor) }
        sentencia.executeQuery().use { filas ->
            buildList { while (filas.next()) add(convertir(filas)) }
        }
    }
}
