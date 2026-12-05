package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.CentroAcopio
import com.ecosuma.models.CentroMaterial
import java.sql.ResultSet
import java.sql.SQLException
import kotlinx.serialization.json.JsonPrimitive

internal class CentroMaterialRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    private val centros = CentroAcopioRepository(jdbc)
    private val materiales = MaterialRepository(jdbc)

    suspend fun materialesPublicos(idCentro: Long): List<CentroMaterial>? {
        val filas = jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_materiales_centro(?)", idCentro) {
            convertirMaterial(it, vinculoActivo = true, materialActivo = true)
        }
        return filas.takeIf { it.isNotEmpty() || centros.buscarPorId(idCentro) != null }
    }

    suspend fun centrosPublicos(idMaterial: Long): List<CentroAcopio>? {
        val filas = centros.obtenerTodos(idMaterial = idMaterial)
        return filas.takeIf { it.isNotEmpty() || materiales.existeActivo(idMaterial) }
    }

    suspend fun materialesDeMiCentro(actor: ActorOperacion): List<CentroMaterial>? {
        val filas = jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_materiales_mi_centro(?, ?)",
            actor.id, actor.version) {
            convertirMaterial(it, it.getBoolean("vinculo_activo"), it.getBoolean("material_activo"))
        }
        return filas.takeIf { it.isNotEmpty() || centros.miCentro(actor) != null }
    }

    enum class CambioMaterial { APLICADO, NO_ENCONTRADO, YA_ASIGNADO, SIN_CENTRO }

    suspend fun gestionarMaterial(actor: ActorOperacion, idMaterial: Long, activo: Boolean, crear: Boolean): CambioMaterial =
        try {
            val aplicado = jdbc.operacion("SELECT ecosuma_operacion.gestionar_material_mi_centro(?, ?, ?, ?, ?)",
                actor.id, actor.version, idMaterial, activo, crear) { it.getBoolean(1) }.single()
            when {
                aplicado -> CambioMaterial.APLICADO
                crear -> CambioMaterial.YA_ASIGNADO
                else -> CambioMaterial.NO_ENCONTRADO
            }
        } catch (error: SQLException) {
            if (error.sqlState != "P0002") throw error
            if (centros.miCentro(actor) == null) CambioMaterial.SIN_CENTRO else CambioMaterial.NO_ENCONTRADO
        }

    private fun convertirMaterial(fila: ResultSet, vinculoActivo: Boolean, materialActivo: Boolean) = CentroMaterial(
        idMaterial = fila.getLong("id_material"),
        nombre = fila.getString("nombre"),
        puntosPorUnidad = JsonPrimitive(fila.getBigDecimal("puntos_por_unidad")),
        activo = vinculoActivo,
        materialActivo = materialActivo
    )
}
