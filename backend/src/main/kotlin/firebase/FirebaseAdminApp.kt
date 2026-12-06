package com.ecosuma.firebase

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import java.io.ByteArrayInputStream
import java.util.Base64

internal object FirebaseAdminApp {
    private const val APP_NAME = "ecosuma-notifications"
    private var app: FirebaseApp? = null

    fun proyecto(): String? =
        System.getenv("ECOSUMA_FIREBASE_PROJECT_ID")?.takeIf { it.isNotBlank() }

    @Synchronized
    fun obtener(): FirebaseApp {
        app?.let { return it }
        val proyecto = checkNotNull(proyecto()) { "Falta el identificador del proyecto Firebase" }
        val credencialesBase64 = checkNotNull(System.getenv("ECOSUMA_FIREBASE_CREDENTIALS_BASE64")) {
            "Faltan las credenciales de Firebase"
        }
        val bytes = Base64.getDecoder().decode(credencialesBase64)
        val credenciales = try {
            ByteArrayInputStream(bytes).use { GoogleCredentials.fromStream(it) }
        } finally {
            bytes.fill(0)
        }
        val opciones = FirebaseOptions.builder()
            .setCredentials(credenciales)
            .setProjectId(proyecto)
            .setConnectTimeout(10_000)
            .setReadTimeout(20_000)
            .setWriteTimeout(10_000)
            .build()
        val instancia = FirebaseApp.getApps().firstOrNull { it.name == APP_NAME }
            ?: FirebaseApp.initializeApp(opciones, APP_NAME)
        check(instancia.options.projectId == proyecto) { "El proyecto Firebase no coincide con la configuración" }
        app = instancia
        return instancia
    }
}
