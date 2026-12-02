package com.ecosuma.data

import com.ecosuma.models.*
import com.ecosuma.notifications.*
import java.sql.Connection
import java.sql.ResultSet
import java.time.OffsetDateTime
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

internal class ProgramaAmbiental<T>(
    val singular: String,
    val plural: String,
    val estados: Set<String>,
    val eventos: Set<TipoNotificacion>,
    val vigencias: List<String>,
    val mapear: (ResultSet, String?) -> T
) {
    val id = "id_$singular"
}

internal val Talleres = ProgramaAmbiental(
    "taller", "talleres", setOf("BORRADOR", "PUBLICADO", "CANCELADO"),
    setOf(TipoNotificacion.NUEVO_TALLER, TipoNotificacion.TALLER_FECHA_MODIFICADA, TipoNotificacion.TALLER_CANCELADO),
    listOf("PROXIMO", "EN_CURSO", "FINALIZADO", "CANCELADO")
) { r, vigencia ->
    TallerDto(r.getLong("id_taller"), r.getString("titulo"), r.getString("descripcion"), r.getString("imagen_url"),
        r.getString("modalidad"), r.getString("ubicacion"), r.fecha("fecha_inicio"), r.fecha("fecha_fin"),
        r.getObject("capacidad_informativa", Int::class.javaObjectType), r.getString("url_inscripcion"), vigencia)
}

internal val Campanas = ProgramaAmbiental(
    "campana", "campanas", setOf("BORRADOR", "PUBLICADA", "CANCELADA"),
    setOf(TipoNotificacion.NUEVA_CAMPANA, TipoNotificacion.CAMPANA_MODIFICADA_CANCELADA),
    listOf("PRÓXIMA", "VIGENTE", "FINALIZADA", "CANCELADA")
) { r, vigencia ->
    CampanaDto(r.getLong("id_campana"), r.getString("titulo"), r.getString("descripcion"),
        r.getString("objetivo_ambiental"), r.getString("imagen_url"), r.getString("ubicacion"),
        r.fecha("fecha_inicio"), r.fecha("fecha_fin"), r.getBoolean("admite_donaciones"),
        r.getString("condiciones_participacion"), vigencia)
}

internal enum class OperacionPrograma(val nombre: String, val devuelveEvento: Boolean) {
    CREAR("crear", false), EDITAR("editar", true), PUBLICAR("publicar", true),
    CANCELAR("cancelar", true), VINCULAR("vincular_anuncio", false)
}

internal data class CandidatoRecordatorio(val idCampana: Long, val fechaFin: OffsetDateTime)

internal class ProgramasAmbientalesRepository(
    private val conectar: () -> Connection = com.ecosuma.database.DatabaseFactory::getConnection
) {
    suspend fun <T> visibles(p: ProgramaAmbiental<T>, s: SesionNotificaciones,
                             inicio: OffsetDateTime?, id: Long?, limite: Int) =
        conSesion(s, Role.CIUDADANO) { c ->
            c.consultar007("""
                SELECT * FROM public.listar_${p.plural}_visibles(?, ?, ?, ?)
                ORDER BY fecha_inicio, ${p.id}
                """.trimIndent(), s.usuario, inicio, id, limite) { p.mapear(it, it.getString("vigencia")) }
        }

    suspend fun <T> visible(p: ProgramaAmbiental<T>, s: SesionNotificaciones, id: Long) =
        conSesion(s, Role.CIUDADANO) { c ->
            c.consultar007("SELECT * FROM public.obtener_${p.singular}_visible(?, ?)", s.usuario, id) {
                p.mapear(it, it.getString("vigencia"))
            }.single()
        }

    suspend fun <T> gestion(p: ProgramaAmbiental<T>, s: SesionNotificaciones, estado: String?,
                            actualizacion: OffsetDateTime?, id: Long?, limite: Int) =
        conSesion(s, Role.ADMINISTRADOR) { c ->
            c.consultar007("""
                SELECT g.*, statement_timestamp() AS ahora
                FROM public.listar_${p.plural}_gestion(?, ?, ?, ?, ?) g
                ORDER BY fecha_actualizacion DESC, ${p.id} DESC
                """.trimIndent(), s.usuario, estado, actualizacion, id, limite) { gestion(p, it) }
        }

    suspend fun <T> detalleGestion(p: ProgramaAmbiental<T>, s: SesionNotificaciones, id: Long) =
        conSesion(s, Role.ADMINISTRADOR) { c ->
            c.consultar007("""
                SELECT g.*, statement_timestamp() AS ahora FROM public.obtener_${p.singular}_gestion(?, ?) g
                """.trimIndent(), s.usuario, id) { gestion(p, it) }.single()
        }

    suspend fun auditoria(p: ProgramaAmbiental<*>, s: SesionNotificaciones, id: Long, antes: Long?, limite: Int) =
        conSesion(s, Role.ADMINISTRADOR) { c ->
            c.consultar007("""
                SELECT revision, id_administrador_actor, operacion, fecha_operacion, datos_anteriores, datos_nuevos
                FROM public.listar_auditoria_${p.singular}(?, ?, ?, ?) ORDER BY revision DESC
                """.trimIndent(), s.usuario, id, antes, limite) {
                AuditoriaProgramaDto(it.getLong("revision"), it.getLong("id_administrador_actor"),
                    it.getString("operacion"), requireNotNull(it.fecha("fecha_operacion")),
                    it.getString("datos_anteriores")?.let { json -> Json.parseToJsonElement(json).jsonObject },
                    Json.parseToJsonElement(it.getString("datos_nuevos")).jsonObject)
            }
        }

    suspend fun <T> mutar(p: ProgramaAmbiental<T>, s: SesionNotificaciones,
                          operacion: OperacionPrograma, datos: List<Any?>): CambioProgramaDto<T> =
        conSesion(s, Role.ADMINISTRADOR, repetible = true) { c ->
            val argumentos = listOf(s.usuario) + datos
            val (cambio, evento) = c.consultar007("""
                SELECT (m.${p.singular}).*, m.aplicado, statement_timestamp() AS ahora
                       ${if (operacion.devuelveEvento) ", m.tipo_notificacion, m.clave_evento, m.fecha_evento" else ""}
                FROM public.${operacion.nombre}_${p.singular}(${marcadores(argumentos.size)}) m
                """.trimIndent(), *argumentos.toTypedArray()) {
                val aplicado = it.getBoolean("aplicado")
                CambioProgramaDto(gestion(p, it), aplicado) to
                    (if (aplicado && operacion.devuelveEvento) it.evento(p.eventos, it.getLong(p.id)) else null)
            }.single()
            c.notificar(evento, "public.listar_destinatarios_${p.singular}(?)", s.usuario)
            cambio
        }

    suspend fun centros(s: SesionNotificaciones, rol: Role, id: Long) = conSesion(s, rol) { c ->
        c.consultar007("SELECT * FROM public.listar_centros_campana(?, ?) ORDER BY id_centro", s.usuario, id) {
            CentroProgramaDto(it.getLong("id_centro"), it.getString("nombre"),
                it.getBoolean("participacion_activa"), it.getBoolean("centro_activo"))
        }
    }

    suspend fun cambiarCentro(s: SesionNotificaciones, id: Long, revision: Long, centro: Long, asignar: Boolean) =
        conSesion(s, Role.ADMINISTRADOR, repetible = true) { c ->
            val funcion = if (asignar) "asignar_centro_a_campana" else "desactivar_centro_de_campana"
            val (cambio, evento) = c.consultar007("""
                SELECT (m.campana).*, m.aplicado, m.tipo_notificacion, m.clave_evento, m.fecha_evento,
                       statement_timestamp() AS ahora, (m.participacion).id_centro AS centro,
                       (m.participacion).activo AS centro_asignado,
                       (m.participacion).fecha_asignacion, (m.participacion).fecha_desactivacion,
                       (m.participacion).id_administrador_actualizacion AS actor_centro
                FROM public.$funcion(?, ?, ?, ?) m
                """.trimIndent(), s.usuario, id, revision, centro) {
                val aplicado = it.getBoolean("aplicado")
                val participacion = ParticipacionCentroDto(it.getLong("centro"), it.getBoolean("centro_asignado"),
                    requireNotNull(it.fecha("fecha_asignacion")), it.fecha("fecha_desactivacion"), it.getLong("actor_centro"))
                CambioCentroProgramaDto(gestion(Campanas, it), aplicado, participacion) to
                    (if (aplicado) it.evento(Campanas.eventos, id) else null)
            }.single()
            c.notificar(evento, "public.listar_destinatarios_campana(?)", s.usuario)
            cambio
        }

    suspend fun candidatos() = conexion007(conectar) { c ->
        c.consultar007("SELECT id_campana, fecha_fin FROM public.listar_recordatorios_campana_pendientes(?)", 50) {
            CandidatoRecordatorio(it.getLong("id_campana"), requireNotNull(it.instante("fecha_fin")))
        }
    }

    suspend fun procesarRecordatorio(candidato: CandidatoRecordatorio): Boolean = transaccion(repetible = true) { c ->
        val (aplicado, evento) = c.consultar007("SELECT * FROM public.procesar_recordatorio_campana(?, ?)",
            candidato.idCampana, candidato.fechaFin) {
            val aplicado = it.getBoolean("aplicado")
            aplicado to if (aplicado) requireNotNull(it.evento(setOf(TipoNotificacion.CAMPANA_PROXIMA_FINALIZAR),
                candidato.idCampana)) else null
        }.single()
        c.notificar(evento, "public.listar_destinatarios_recordatorio_campana()")
        aplicado
    }

    private suspend fun <T> conSesion(
        sesion: SesionNotificaciones, rol: Role, repetible: Boolean = false, operacion: (Connection) -> T
    ): T = transaccion(repetible) { c ->
        c.verificarSesion007(sesion, rol)
        operacion(c)
    }

    private suspend fun <T> transaccion(repetible: Boolean, operacion: (Connection) -> T): T {
        val contexto = currentCoroutineContext()
        return conexion007(conectar) { c ->
            if (repetible) c.transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ
            c.transaccion007 {
                contexto.ensureActive()
                operacion(c).also { contexto.ensureActive() }
            }
        }
    }
}

private fun marcadores(cantidad: Int) = List(cantidad) { "?" }.joinToString(", ")

private fun ResultSet.instante(columna: String) = getObject(columna, OffsetDateTime::class.java)
private fun ResultSet.fecha(columna: String) = instante(columna)?.toString()

private fun <T> gestion(p: ProgramaAmbiental<T>, r: ResultSet): GestionProgramaDto<T> {
    val estado = r.getString("estado")
    val publicacion = r.fecha("fecha_publicacion")
    val ahora = requireNotNull(r.instante("ahora"))
    val (proximo, enCurso, finalizado, cancelado) = p.vigencias
    val vigencia = when {
        estado == cancelado -> cancelado
        publicacion == null -> null
        !ahora.isBefore(requireNotNull(r.instante("fecha_fin"))) -> finalizado
        !ahora.isBefore(requireNotNull(r.instante("fecha_inicio"))) -> enCurso
        else -> proximo
    }
    return GestionProgramaDto(p.mapear(r, vigencia), estado, r.getLong("revision"),
        requireNotNull(r.fecha("fecha_creacion")), requireNotNull(r.fecha("fecha_actualizacion")),
        publicacion, r.fecha("fecha_cancelacion"), r.getString("motivo_cancelacion"),
        r.fecha("fecha_fin_aviso_cancelacion"), r.getObject("id_anuncio", Long::class.javaObjectType))
}

private data class EventoPrograma(
    val tipo: TipoNotificacion, val id: Long, val clave: String, val fecha: OffsetDateTime
)

private fun ResultSet.evento(tipos: Set<TipoNotificacion>, id: Long): EventoPrograma? {
    val tipo = getString("tipo_notificacion")?.let(TipoNotificacion::valueOf) ?: return null
    check(tipo in tipos)
    return EventoPrograma(tipo, id, getString("clave_evento"), requireNotNull(instante("fecha_evento")))
}

private fun Connection.notificar(evento: EventoPrograma?, audiencia: String, vararg argumentos: Any?) {
    if (evento == null) return
    val contenido = NotificationCatalog.crear(evento.tipo, evento.id)
    // La función de audiencia SQL ordena por usuario y comparte la transacción REPEATABLE READ.
    consultar007("SELECT id_usuario FROM $audiencia ORDER BY id_usuario", *argumentos) { it.getLong(1) }
        .forEach { ciudadano ->
            consultar007("SELECT public.crear_notificacion(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                ciudadano, evento.tipo.name, contenido.titulo, contenido.mensaje, contenido.modulo,
                contenido.canal, evento.id, evento.clave, evento.fecha, true) { Unit }.single()
        }
}
