package com.ecosuma.app.mobile.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ecosuma.app.BASE_URL
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryApi
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryApi.HttpResponse
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryRepository
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryUseCase
import java.net.ConnectException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class MobilePasswordRecoveryViewModelTest {
    @Test
    fun recoversThroughAllStagesWithAsciiCodeAndExactPassword() {
        Fixture().use { fixture ->
            val vm = fixture.vm
            vm.requestCode()
            assertNotNull(vm.state.value.emailError)
            vm.onEmailChange(" $EMAIL ")
            vm.requestCode()
            assertEquals(MobilePasswordRecoveryStage.Code, vm.state.value.stage)
            assertEquals(EMAIL, vm.state.value.email)
            assertEquals(600, vm.state.value.codeSeconds)
            assertEquals(60, vm.state.value.resendSeconds)
            assertTrue(vm.state.value.infoMessage.orEmpty().contains("Si el correo"))
            vm.verifyCode()
            assertNotNull(vm.state.value.codeError)
            vm.onCodeChange("٠0２01-23x4")
            assertEquals("001234", vm.state.value.code)
            vm.verifyCode()
            assertEquals("001234", fixture.field(1, "codigo"))
            assertEquals(MobilePasswordRecoveryStage.NewPassword, vm.state.value.stage)
            assertEquals("", vm.state.value.code)
            assertEquals(600, vm.state.value.tokenSeconds)

            vm.onPasswordChange("short")
            vm.onConfirmationChange("other")
            vm.resetPassword()
            assertNotNull(vm.state.value.passwordError)
            assertNotNull(vm.state.value.confirmationError)
            vm.onPasswordChange(PASSWORD)
            vm.onConfirmationChange(PASSWORD.trim())
            vm.resetPassword()
            assertNotNull(vm.state.value.confirmationError)
            assertEquals(2, fixture.paths.size)
            assertFalse(vm.state.value.toString().contains(PASSWORD))
            vm.onConfirmationChange(PASSWORD)
            vm.resetPassword()

            assertEquals(TOKEN, fixture.field(2, "resetToken"))
            assertEquals(PASSWORD, fixture.field(2, "nuevaPassword"))
            assertEquals(PASSWORD, fixture.field(2, "confirmarPassword"))
            assertEquals(
                MobilePasswordRecoveryUiState(stage = MobilePasswordRecoveryStage.Complete),
                vm.state.value
            )
            vm.resetPassword()
            assertEquals(3, fixture.paths.size)
        }
    }

    @Test
    fun blocksDuplicateSendsAndPreservesCooldownAcrossRestartAndNewViewModel() {
        val request = CompletableDeferred<HttpResponse>()
        Fixture { path -> if (path.endsWith("forgot-password")) request.await() else accepted }.use { fixture ->
            val vm = fixture.vm
            vm.onEmailChange(EMAIL)
            vm.requestCode()
            vm.requestCode()
            assertEquals(1, fixture.paths.size)
            assertTrue(vm.state.value.isLoading)
            fixture.now += 8_000
            request.complete(accepted)
            vm.resendCode()
            assertEquals(1, fixture.paths.size)
            vm.restart()
            assertEquals(EMAIL, vm.state.value.email)
            assertEquals(60, vm.state.value.resendSeconds)
            vm.abandon()
            assertEquals(MobilePasswordRecoveryUiState(), vm.state.value)

            val reopened = fixture.createViewModel()
            reopened.onEmailChange(" TEST@example.invalid ")
            reopened.requestCode()
            assertEquals(1, fixture.paths.size)
            fixture.now += 60_000
            reopened.requestCode()
            assertEquals(MobilePasswordRecoveryStage.Code, reopened.state.value.stage)
            reopened.onCodeChange("123456")
            fixture.now += 60_000
            reopened.resendCode()
            assertEquals(3, fixture.paths.size)
            assertEquals("", reopened.state.value.code)
            assertEquals(600, reopened.state.value.codeSeconds)
        }
    }

    @Test
    fun uncertainRequestAllowsReceivedCodeButDelaysNextSend() {
        Fixture { path ->
            if (path.endsWith("forgot-password")) throw SocketTimeoutException()
            verified
        }.use { fixture ->
            val vm = fixture.vm
            vm.onEmailChange(EMAIL)
            vm.requestCode()
            assertEquals(MobilePasswordRecoveryStage.Code, vm.state.value.stage)
            assertNull(vm.state.value.codeSeconds)
            assertEquals(60, vm.state.value.resendSeconds)
            assertEquals(MobilePasswordRecoveryOperation.RequestCode, vm.state.value.unknownOutcome?.operation)
            vm.resendCode()
            assertEquals(1, fixture.paths.size)
            vm.onCodeChange("000001")
            assertTrue(vm.state.value.canVerifyCode)
            vm.verifyCode()
            assertEquals(MobilePasswordRecoveryStage.NewPassword, vm.state.value.stage)
        }
    }

    @Test
    fun rateLimitStartsCooldownAndKnownConnectionFailureDoesNot() {
        var attempts = 0
        Fixture {
            if (++attempts == 1) throw ConnectException()
            HttpResponse(429)
        }.use { fixture ->
            val vm = fixture.vm
            vm.onEmailChange(EMAIL)
            vm.requestCode()
            assertEquals(0, vm.state.value.resendSeconds)
            vm.requestCode()
            assertEquals(60, vm.state.value.resendSeconds)
            assertEquals(MobilePasswordRecoveryStage.Email, vm.state.value.stage)
            vm.requestCode()
            assertEquals(2, fixture.paths.size)
        }
    }

    @Test
    fun abandonDiscardsLateResponseAndAppliesCooldownFromCancellation() {
        lateinit var response: Continuation<HttpResponse>
        Fixture { suspendCoroutine { response = it } }.use { fixture ->
            val vm = fixture.vm
            vm.onEmailChange(EMAIL)
            vm.requestCode()
            fixture.now += 15_000
            vm.abandon()
            vm.onEmailChange(EMAIL)
            fixture.now += 59_999
            vm.requestCode()
            assertEquals(1, vm.state.value.resendSeconds)
            assertEquals(1, fixture.paths.size)
            response.resume(accepted)
            assertEquals(MobilePasswordRecoveryStage.Email, vm.state.value.stage)
            assertNull(vm.state.value.infoMessage)
        }
    }

    @Test
    fun advisoryCodeExpiryStillLetsServerVerifyAndUncertainVerificationRequiresNewCode() {
        var verifications = 0
        Fixture { path ->
            if (path.endsWith("verify-code")) {
                verifications++
                throw SocketTimeoutException()
            }
            accepted
        }.use { fixture ->
            val vm = fixture.vm
            vm.onEmailChange(EMAIL)
            vm.requestCode()
            fixture.now += 600_000
            vm.refreshTimers()
            assertEquals(0, vm.state.value.codeSeconds)
            vm.onCodeChange("123456")
            vm.verifyCode()
            assertEquals(MobilePasswordRecoveryOperation.VerifyCode, vm.state.value.unknownOutcome?.operation)
            assertFalse(vm.state.value.canVerifyCode)
            vm.onCodeChange("123456")
            vm.verifyCode()
            assertEquals(1, verifications)
            assertEquals("", vm.state.value.code)
            vm.resendCode()
            assertNull(vm.state.value.unknownOutcome)
            assertEquals(600, vm.state.value.codeSeconds)
        }
    }

    @Test
    fun expiryBeforeSubmitClearsPasswordsAndPreventsReset() {
        Fixture().use { fixture ->
            fixture.enterNewPassword()
            fixture.now += 600_000
            fixture.vm.resetPassword()
            assertEquals("", fixture.vm.state.value.password)
            assertEquals("", fixture.vm.state.value.confirmation)
            assertFalse(fixture.vm.state.value.canResetPassword)
            assertNotNull(fixture.vm.state.value.errorMessage)
            assertEquals(2, fixture.paths.size)
        }
    }

    @Test
    fun handlesDefinitiveResetResponseAfterExpiryWithoutReusingToken() {
        for (succeeds in listOf(true, false)) {
            val response = CompletableDeferred<HttpResponse>()
            Fixture { path -> if (path.endsWith("reset-password")) response.await() else defaultResponse(path) }.use { fixture ->
                val vm = fixture.vm
                fixture.enterNewPassword()
                vm.resetPassword()
                vm.resetPassword()
                assertEquals(3, fixture.paths.size)
                fixture.now += 600_000
                vm.refreshTimers()
                assertEquals(0, vm.state.value.tokenSeconds)
                assertTrue(vm.state.value.isLoading)
                response.complete(if (succeeds) accepted else HttpResponse(503))
                assertFalse(vm.state.value.isLoading)
                if (succeeds) {
                    assertEquals(MobilePasswordRecoveryStage.Complete, vm.state.value.stage)
                } else {
                    assertEquals(MobilePasswordRecoveryStage.NewPassword, vm.state.value.stage)
                    assertTrue(vm.state.value.errorMessage.orEmpty().contains("servicio no está disponible"))
                    vm.onPasswordChange(PASSWORD)
                    vm.onConfirmationChange(PASSWORD)
                    vm.resetPassword()
                    assertEquals(3, fixture.paths.size)
                }
            }
        }
    }

    @Test
    fun uncertainResetDoesNotReuseTokenAndRestartClearsTheOutcome() {
        Fixture { path ->
            if (path.endsWith("reset-password")) throw SocketTimeoutException()
            defaultResponse(path)
        }.use { fixture ->
            val vm = fixture.vm
            fixture.enterNewPassword()
            vm.resetPassword()
            assertEquals(MobilePasswordRecoveryOperation.ResetPassword, vm.state.value.unknownOutcome?.operation)
            assertEquals("", vm.state.value.password)
            assertEquals("", vm.state.value.confirmation)
            vm.onPasswordChange(PASSWORD)
            vm.onConfirmationChange(PASSWORD)
            vm.resetPassword()
            assertEquals(3, fixture.paths.size)
            vm.restart()
            assertEquals(MobilePasswordRecoveryUiState(email = EMAIL, resendSeconds = 60), vm.state.value)
        }
    }

    @Test
    fun destroyingViewModelCancelsWorkClearsStateAndKeepsCooldown() {
        var cancelled = false
        Fixture { path ->
            if (path.endsWith("reset-password")) {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            } else defaultResponse(path)
        }.use { fixture ->
            fixture.enterNewPassword()
            fixture.vm.resetPassword()
            fixture.close()
            assertTrue(cancelled)
            assertEquals(MobilePasswordRecoveryUiState(), fixture.vm.state.value)
            assertEquals(60, fixture.timer.resendSeconds(EMAIL))
        }
    }

    private class Fixture(
        response: suspend (String) -> HttpResponse = { defaultResponse(it) }
    ) : AutoCloseable {
        var now = 1_000L
        val timer = MobilePasswordRecoveryTimer { now }
        val paths = mutableListOf<String>()
        private val bodies = mutableListOf<String>()
        private val store = ViewModelStore()
        private val useCase = MobilePasswordRecoveryUseCase(MobilePasswordRecoveryRepository(
            MobilePasswordRecoveryApi(send = { request ->
                val path = request.url.build().toString().removePrefix(BASE_URL)
                paths.add(path)
                bodies.add(assertIs<String>(request.body))
                response(path)
            })
        ))
        val vm = createViewModel("initial")

        fun createViewModel(key: String = "reopened"): MobilePasswordRecoveryViewModel {
            val factory = viewModelFactory {
                initializer {
                    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
                    MobilePasswordRecoveryViewModel(useCase, timer, scope)
                }
            }
            return ViewModelProvider.create(store, factory)[key, MobilePasswordRecoveryViewModel::class]
        }

        fun enterNewPassword() {
            vm.onEmailChange(EMAIL)
            vm.requestCode()
            vm.onCodeChange("001234")
            vm.verifyCode()
            vm.onPasswordChange(PASSWORD)
            vm.onConfirmationChange(PASSWORD)
            assertTrue(vm.state.value.canResetPassword)
        }

        fun field(index: Int, key: String) =
            Json.parseToJsonElement(bodies[index]).jsonObject.getValue(key).jsonPrimitive.content

        override fun close() = store.clear()
    }

    private companion object {
        const val EMAIL = "test@example.invalid"
        const val PASSWORD = " NewPass123 "
        val TOKEN = "A".repeat(43)
        val accepted = HttpResponse(200, """{"success":true,"message":"accepted"}""")
        val verified = HttpResponse(200, """{"success":true,"message":"verified","resetToken":"$TOKEN"}""")

        fun defaultResponse(path: String) = if (path.endsWith("verify-code")) verified else accepted
    }
}
