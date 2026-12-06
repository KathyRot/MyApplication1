package com.ecosuma.security

import com.ecosuma.firebase.FirebaseAdminApp
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import java.io.IOException
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class IdentidadGoogleFirebase(
    val proyecto: String,
    val uidFirebase: String,
    val subGoogle: String,
    val correoVerificado: String,
    val autenticadaEn: Instant
)

internal sealed interface ResultadoIdentidadFirebase {
    class Verificada(val identidad: IdentidadGoogleFirebase) : ResultadoIdentidadFirebase
    data object TokenInvalido : ResultadoIdentidadFirebase
    data object NoDisponible : ResultadoIdentidadFirebase
}

internal class FirebaseIdentityVerifier(
    private val proyecto: String? = FirebaseAdminApp.proyecto(),
    private val reloj: Clock = Clock.systemUTC(),
    private val verificarConSdk: suspend (String, Boolean) -> Map<String, Any?> = { token, comprobarRevocacion ->
        withContext(Dispatchers.IO) {
            FirebaseAuth.getInstance(FirebaseAdminApp.obtener()).verifyIdToken(token, comprobarRevocacion).claims
        }
    }
) {
    suspend fun verificar(token: String): ResultadoIdentidadFirebase {
        if (token.isBlank() || token.length > 16_384) return ResultadoIdentidadFirebase.TokenInvalido
        val proyectoEsperado = proyecto ?: return ResultadoIdentidadFirebase.NoDisponible
        val claims = try {
            verificarConSdk(token, true)
        } catch (error: FirebaseAuthException) {
            return if (error.authErrorCode in erroresDeToken) {
                ResultadoIdentidadFirebase.TokenInvalido
            } else ResultadoIdentidadFirebase.NoDisponible
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            return ResultadoIdentidadFirebase.NoDisponible
        } catch (_: IllegalArgumentException) {
            return ResultadoIdentidadFirebase.NoDisponible
        } catch (_: IllegalStateException) {
            return ResultadoIdentidadFirebase.NoDisponible
        }
        val identidad = identidadGoogle(claims, proyectoEsperado)
            ?: return ResultadoIdentidadFirebase.TokenInvalido
        return ResultadoIdentidadFirebase.Verificada(identidad)
    }

    private fun identidadGoogle(claims: Map<String, Any?>, proyecto: String): IdentidadGoogleFirebase? {
        if (claims["iss"] != "https://securetoken.google.com/$proyecto" || claims["aud"] != proyecto) return null
        val ahora = reloj.instant().epochSecond
        val expira = epoch(claims["exp"]) ?: return null
        val autenticada = epoch(claims["auth_time"]) ?: return null
        if (expira <= ahora || autenticada !in 1..ahora) return null

        val uid = identificador(claims["sub"], 128) ?: return null
        val firebase = claims["firebase"] as? Map<*, *> ?: return null
        if (firebase["sign_in_provider"] != "google.com" || firebase.containsKey("tenant")) return null
        val identidades = firebase["identities"] as? Map<*, *> ?: return null
        val cuentasGoogle = identidades["google.com"] as? List<*> ?: return null
        val subGoogle = identificador(cuentasGoogle.singleOrNull(), 255) ?: return null
        val correo = claims["email"] as? String ?: return null
        if (claims["email_verified"] != true || correo.length > 254 || !formatoCorreo.matches(correo)) return null

        return IdentidadGoogleFirebase(proyecto, uid, subGoogle, correo, Instant.ofEpochSecond(autenticada))
    }

    private fun epoch(valor: Any?): Long? = (valor as? Number)?.toString()?.toLongOrNull()

    private fun identificador(valor: Any?, maximo: Int): String? =
        (valor as? String)?.takeIf { it.length in 1..maximo && it.none { c -> c.isWhitespace() || c.isISOControl() } }

    private companion object {
        val formatoCorreo = Regex("""[^@\s\p{Cntrl}]+@[^@\s\p{Cntrl}]+""")
        val erroresDeToken = setOf(
            AuthErrorCode.INVALID_ID_TOKEN, AuthErrorCode.EXPIRED_ID_TOKEN, AuthErrorCode.REVOKED_ID_TOKEN,
            AuthErrorCode.USER_DISABLED, AuthErrorCode.USER_NOT_FOUND, AuthErrorCode.TENANT_ID_MISMATCH
        )
    }
}
