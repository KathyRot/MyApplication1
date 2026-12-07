package com.ecosuma.app.mobile.data

import kotlinx.serialization.Serializable

// Las clases evitan incluir datos sensibles en toString().
@Serializable
internal class MobileForgotPasswordRequest(val email: String)

@Serializable
internal class MobileVerifyCodeRequest(val email: String, val codigo: String)

@Serializable
internal class MobileResetPasswordRequest(
    val resetToken: String,
    val nuevaPassword: String,
    val confirmarPassword: String
)

@Serializable
internal class MobilePasswordRecoveryResponse(val success: Boolean, val message: String)

@Serializable
internal class MobileVerifyCodeResponse(
    val success: Boolean,
    val message: String,
    val resetToken: String? = null
)
