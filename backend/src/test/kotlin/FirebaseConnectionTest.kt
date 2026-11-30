
package com.ecosuma

import com.ecosuma.notifications.FirebaseService
import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import java.io.ByteArrayInputStream
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FirebaseConnectionTest {

    @Test
    fun comprobarConexionFirebase() {

        if (!FirebaseService.estaHabilitado()) {
            println("Prueba omitida: Firebase no habilitado")
            return
        }

        assertTrue(FirebaseService.inicializar())

        val app = FirebaseApp.getInstance(
            "ecosuma-notifications"
        )

        assertEquals(
            System.getenv("ECOSUMA_FIREBASE_PROJECT_ID"),
            app.options.projectId
        )

        val credencialesBase64 = checkNotNull(
            System.getenv(
                "ECOSUMA_FIREBASE_CREDENTIALS_BASE64"
            )
        )

        val bytes = Base64.getDecoder()
            .decode(credencialesBase64)

        val credenciales = try {

            ByteArrayInputStream(bytes).use { input ->

                GoogleCredentials.fromStream(input)
                    .createScoped(
                        listOf(
                            "https://www.googleapis.com/auth/firebase.messaging"
                        )
                    )
            }

        } finally {

            bytes.fill(0)
        }

        credenciales.refresh()

        assertTrue(
            credenciales.accessToken?.tokenValue
                ?.isNotBlank() == true
        )

        println("Firebase Admin inicializado correctamente")
        println("Proyecto: ${app.options.projectId}")
        println("Autenticacion con Google exitosa")
    }
}
