package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileUser

internal sealed interface MobileLoginResult {
    class Success(
        val user: MobileUser,
        internal val token: String,
        internal val deviceBinding: MobileDeviceBindingDto? = null,
        internal val deviceToken: String? = null
    ) : MobileLoginResult

    sealed interface Failure : MobileLoginResult {
        data object InvalidInput : Failure
        data object InvalidCredentials : Failure
        data object AccessDenied : Failure
        data object RoleNotAllowed : Failure
        data object TooManyRequests : Failure
        data object ServerError : Failure
        data object ConnectionFailure : Failure
        data object Timeout : Failure
        data object EmptyResponse : Failure
        data object IncompatibleResponse : Failure
        data object MissingSessionData : Failure
        data object LoginRejected : Failure
        data class UnexpectedHttpStatus(val statusCode: Int) : Failure

        fun userMessage(): String = when (this) {
            InvalidInput -> "Revisa el correo y la contraseña."
            InvalidCredentials -> "El correo o la contraseña son incorrectos."
            AccessDenied, RoleNotAllowed -> "Esta aplicación está destinada exclusivamente a ciudadanos. " +
                "Por favor, accede mediante la aplicación web."
            TooManyRequests -> "Demasiados intentos. Espera un momento y vuelve a intentarlo."
            ServerError -> "El servicio no está disponible en este momento."
            ConnectionFailure -> "No se pudo conectar. Revisa tu conexión e inténtalo de nuevo."
            Timeout -> "La solicitud tardó demasiado. Inténtalo de nuevo."
            EmptyResponse, IncompatibleResponse, MissingSessionData, LoginRejected,
            is UnexpectedHttpStatus -> "No se pudo iniciar sesión. Inténtalo de nuevo."
        }
    }
}

internal class MobileAuthRepository(
    private val requestLogin: suspend (MobileLoginRequestDto) -> MobileAuthApiResult
) {
    constructor(api: MobileAuthApi) : this(api::login)

    suspend fun login(email: String, password: String, installation: MobileInstallationRequest? = null): MobileLoginResult =
        when (val result = requestLogin(MobileLoginRequestDto(email, password, installation))) {
            MobileAuthApiResult.ConnectionFailure -> MobileLoginResult.Failure.ConnectionFailure
            MobileAuthApiResult.Timeout -> MobileLoginResult.Failure.Timeout
            is MobileAuthApiResult.Http -> when (result.statusCode) {
                200 -> validateSuccessfulResponse(result.body, installation)
                400 -> MobileLoginResult.Failure.InvalidInput
                401 -> MobileLoginResult.Failure.InvalidCredentials
                403 -> MobileLoginResult.Failure.AccessDenied
                429 -> MobileLoginResult.Failure.TooManyRequests
                in 500..599 -> MobileLoginResult.Failure.ServerError
                else -> MobileLoginResult.Failure.UnexpectedHttpStatus(result.statusCode)
            }
        }

    private fun validateSuccessfulResponse(body: MobileAuthApiResult.Body, installation: MobileInstallationRequest?): MobileLoginResult {
        val response = when (body) {
            MobileAuthApiResult.Body.Empty -> return MobileLoginResult.Failure.EmptyResponse
            MobileAuthApiResult.Body.Incompatible -> return MobileLoginResult.Failure.IncompatibleResponse
            is MobileAuthApiResult.Body.Decoded -> body.value
        }
        val user = response.user?.toDomain()
        if (user != null && !user.isCiudadano) {
            return MobileLoginResult.Failure.RoleNotAllowed
        }
        if (!response.success) {
            return MobileLoginResult.Failure.LoginRejected
        }
        val token = response.token
        if (user == null || token.isNullOrBlank()) {
            return MobileLoginResult.Failure.MissingSessionData
        }
        val binding = response.vinculacion
        if (binding != null && (!binding.valid() || installation == null)) return MobileLoginResult.Failure.IncompatibleResponse
        return MobileLoginResult.Success(user, token, binding, installation?.tokenFcm)
    }
}
