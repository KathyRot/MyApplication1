package com.ecosuma.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection
import java.net.URI

internal enum class JdbcPool(val schemas: Set<String>, val signatures: Int) {
    API(setOf("ecosuma_api", "ecosuma_operacion", "ecosuma_estadisticas"), 119),
    WORKER(setOf("ecosuma_worker"), 14),
    CORREO(setOf("ecosuma_correo"), 3)
}

object DatabaseFactory {
    @Volatile
    private var pools = emptyMap<JdbcPool, HikariDataSource>()

    @Synchronized
    fun init() {
        if (pools.isNotEmpty()) return
        val configs = configuracionesJdbc(System::getenv)
        val opened = mutableMapOf<JdbcPool, HikariDataSource>()
        try {
            for ((pool, config) in configs) {
                try {
                    val source = HikariDataSource(config)
                    opened[pool] = source
                    source.connection.use { verificarCapacidad(it, pool, config.username) }
                } catch (_: Exception) {
                    error("No se pudo inicializar o comprobar la capacidad JDBC ${pool.name}")
                }
            }
            pools = opened.toMap()
        } finally {
            if (pools.isEmpty()) opened.values.forEach(HikariDataSource::close)
        }
    }

    internal fun getConnection(pool: JdbcPool): Connection =
        checkNotNull(pools[pool]) { "Pool JDBC ${pool.name} no inicializado" }.connection

    // Los repositorios pendientes conservan su punto de entrada hasta migrar sus consultas.
    fun getConnection(): Connection = error("Operación JDBC pendiente de migración de seguridad")

    @Synchronized
    fun close() {
        val opened = pools
        pools = emptyMap()
        opened.values.forEach(HikariDataSource::close)
    }
}

internal fun configuracionesJdbc(env: (String) -> String?): Map<JdbcPool, HikariConfig> {
    val configs = JdbcPool.entries.associateWith { pool ->
        val prefix = "ECOSUMA_${pool.name}"
        fun required(suffix: String): String {
            val key = "${prefix}_$suffix"
            return requireNotNull(env(key)?.takeIf { it.isNotBlank() }) { "Falta $key" }
        }

        val url = required("JDBC_URL")
        val uri = runCatching { URI(url.removePrefix("jdbc:")) }.getOrNull()
        // La URL identifica el destino y no puede sustituir identidad, secreto ni controles JDBC.
        require(url.startsWith("jdbc:postgresql://") && uri?.host != null && uri.userInfo == null &&
            uri.fragment == null && uri.path.length > 1 && (uri.rawQuery == "sslmode=verify-full" ||
            uri.rawQuery == "sslmode=verify-full&sslrootcert=/app/certs/railway-postgres-root-ca.crt")) {
            "URL JDBC inválida para ${pool.name}; se requiere sslmode=verify-full"
        }
        val user = required("DB_USER")
        val secret = required("DB_PASSWORD")
        HikariConfig().apply {
            poolName = "EcoSuma-${pool.name}"
            jdbcUrl = url
            username = user
            password = secret
            driverClassName = "org.postgresql.Driver"
            addDataSourceProperty("logServerErrorDetail", "false")
            if (pool == JdbcPool.API || pool == JdbcPool.WORKER) {
                transactionIsolation = "TRANSACTION_READ_COMMITTED"
            }
            maximumPoolSize = 5
            minimumIdle = 1
            connectionTimeout = 30_000
            idleTimeout = 600_000
            maxLifetime = 1_800_000
        }
    }
    require(configs.values.map { it.username }.toSet().size == configs.size) {
        "Cada pool requiere un usuario JDBC diferente"
    }
    return configs
}

private fun verificarCapacidad(connection: Connection, pool: JdbcPool, user: String) {
    connection.prepareStatement("""
        SELECT current_user = ? AND session_user = current_user
           AND NOT EXISTS (
               SELECT FROM pg_catalog.pg_roles r
               WHERE pg_catalog.pg_has_role(r.oid, 'MEMBER')
                 AND (r.rolsuper OR r.rolcreaterole OR r.rolcreatedb OR r.rolreplication
                      OR r.rolbypassrls OR left(r.rolname, 3) = 'pg_'
                      OR r.rolname IN ('eco012_identidad_codigo', 'eco012_correo_codigo',
                                      'eco012_operacion_codigo', 'eco012_worker_codigo')
                      OR (r.rolname IN ('eco012_api_prueba', 'eco012_worker_prueba', 'eco012_correo_prueba')
                          AND r.rolname <> ?))
           )
           AND NOT pg_catalog.has_database_privilege(current_database(), 'CREATE,TEMP')
           AND NOT EXISTS (
               SELECT FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
               WHERE n.nspname NOT IN ('pg_catalog', 'information_schema')
                 AND CASE WHEN c.relkind = 'S' THEN pg_catalog.has_sequence_privilege(c.oid, 'USAGE,SELECT,UPDATE')
                          WHEN c.relkind IN ('r','p','v','m','f') THEN
                              pg_catalog.has_table_privilege(c.oid, 'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')
                              OR pg_catalog.has_any_column_privilege(c.oid, 'SELECT,INSERT,UPDATE,REFERENCES')
                          ELSE false END
           )
           AND NOT EXISTS (
               SELECT FROM pg_catalog.pg_namespace n
               WHERE pg_catalog.has_schema_privilege(n.oid, 'CREATE')
           )
    """.trimIndent()).use { statement ->
        statement.setString(1, user)
        statement.setString(2, "eco012__prueba")
        statement.executeQuery().use { check(it.next() && it.getBoolean(1)) }
    }
    connection.prepareStatement("""
        SELECT n.nspname, p.prosecdef
        FROM pg_catalog.pg_proc p JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname NOT IN ('pg_catalog', 'information_schema')
          AND pg_catalog.has_function_privilege(p.oid, 'EXECUTE')
          AND pg_catalog.has_schema_privilege(n.oid, 'USAGE')
    """.trimIndent()).use { statement ->
        statement.executeQuery().use { rows ->
            var count = 0
            while (rows.next()) {
                check(rows.getString(1) in pool.schemas && rows.getBoolean(2))
                count++
            }
            check(count == pool.signatures)
        }
    }
    val required = when (pool) {
        JdbcPool.API -> listOf(
            "ecosuma_api.buscar_identidad_login(text,text)",
            "ecosuma_api.consultar_identidad_jwt(bigint)",
            "ecosuma_api.verificar_sesion(bigint,text,bigint)",
            "ecosuma_api.consultar_perfil_propio(bigint,bigint)",
            "ecosuma_api.actualizar_perfil_propio(bigint,bigint,text,text,text,text)",
            "ecosuma_api.contexto_password_propia(bigint,bigint)",
            "ecosuma_api.cambiar_password_propia(bigint,bigint,text,text)",
            "ecosuma_api.preparar_verificacion_codigo(text)",
            "ecosuma_api.registrar_resultado_codigo(bigint,bigint,text,text)",
            "ecosuma_api.restablecer_password_por_token(text,text)",
            "ecosuma_operacion.registrar_dispositivo_usuario(bigint,uuid,bytea,text,bigint,boolean)",
            "ecosuma_operacion.reasignar_instalacion_usuario(bigint,uuid,bytea,text,bigint,bigint,bigint)",
            "ecosuma_operacion.consultar_preferencias_notificaciones(bigint,bigint)",
            "ecosuma_operacion.actualizar_preferencia_notificacion(bigint,bigint,text,boolean,bigint)",
            "ecosuma_operacion.marcar_notificaciones_leidas(bigint,bigint,uuid)",
            "ecosuma_api.iniciar_sesion_google(text,text)",
            "ecosuma_api.registrar_ciudadano_google(text,text,text,text,text)",
            "ecosuma_api.vincular_google(bigint,text,text,bigint)",
            "ecosuma_api.obtener_personalizacion(bigint,bigint)",
            "ecosuma_api.actualizar_personalizacion(bigint,bigint,text,text,text,text,text[],text,bigint)",
            "ecosuma_operacion.obtener_mi_centro(bigint,bigint)"
        )
        JdbcPool.WORKER -> listOf(
            "ecosuma_worker.reclamar_eventos_outbox(integer)",
            "ecosuma_worker.procesar_evento_outbox(bigint,uuid,integer)",
            "ecosuma_worker.registrar_error_evento_outbox(bigint,uuid,text,text,boolean)",
            "ecosuma_worker.recuperar_evento_outbox(bigint,text)",
            "ecosuma_worker.purgar_outbox_completado(integer)"
        )
        JdbcPool.CORREO -> listOf(
            "ecosuma_correo.preparar_solicitud_correo(text)",
            "ecosuma_correo.crear_solicitud_correo(text,bigint,text)",
            "ecosuma_correo.invalidar_envio_fallido(bigint,uuid)"
        )
    }
    val sql = """
        SELECT pg_catalog.has_function_privilege(p.oid, 'EXECUTE')
           AND pg_catalog.has_schema_privilege(p.pronamespace, 'USAGE')
        FROM pg_catalog.pg_proc p WHERE p.oid = pg_catalog.to_regprocedure(?)
    """.trimIndent()
    connection.prepareStatement(sql).use { statement ->
        for (signature in required) {
            statement.setString(1, signature)
            statement.executeQuery().use { check(it.next() && it.getBoolean(1)) }
        }
    }
}
