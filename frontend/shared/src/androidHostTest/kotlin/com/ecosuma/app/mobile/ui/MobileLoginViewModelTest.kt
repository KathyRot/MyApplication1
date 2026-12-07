package com.ecosuma.app.mobile.ui

import com.ecosuma.app.mobile.data.MobileAuthApiResult
import com.ecosuma.app.mobile.data.MobileAuthRepository
import com.ecosuma.app.mobile.data.MobileLoginRequestDto
import com.ecosuma.app.mobile.data.MobileLoginResponseDto
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.MobileUserDto
import com.ecosuma.app.mobile.domain.MobileLoginOutcome
import com.ecosuma.app.mobile.domain.MobileLoginUseCase
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobileLoginViewModelTest {
    @Test
    fun startsWithEmptyFormAndUpdatesFieldsAndVisibility() {
        Fixture { error("Unexpected request") }.use {
            val vm = it.viewModel
            assertEquals(MobileLoginUiState(), vm.state.value)
            vm.onEmailChange(" $email ")
            vm.onPasswordChange(" x ")
            assertEquals(" $email ", vm.state.value.email)
            assertEquals(" x ", vm.state.value.password)
            assertFalse(vm.state.value.toString().contains(email))
            assertFalse(vm.state.value.toString().contains(" x "))
            vm.togglePasswordVisibility()
            assertTrue(vm.state.value.isPasswordVisible)
            vm.togglePasswordVisibility()
            assertFalse(vm.state.value.isPasswordVisible)
        }
    }

    @Test
    fun validatesFieldsAndClearsOnlyTheCorrectedFieldError() {
        Fixture { error("Unexpected request") }.use {
            val vm = it.viewModel
            vm.login()
            assertEquals("Ingresa tu correo electrónico.", vm.state.value.emailError)
            assertEquals("Ingresa tu contraseña.", vm.state.value.passwordError)
            assertFalse(vm.state.value.isLoading)
            vm.onEmailChange("invalido")
            assertNull(vm.state.value.emailError)
            assertNotNull(vm.state.value.passwordError)
            vm.login()
            assertEquals("Ingresa un correo electrónico válido.", vm.state.value.emailError)
            vm.onPasswordChange(" ")
            assertNull(vm.state.value.passwordError)
            assertNotNull(vm.state.value.emailError)
            vm.onEmailChange(email)
            assertNull(vm.state.value.emailError)
        }
    }

    @Test
    fun blocksDuplicateSubmissionsAndReflectsOneAuthenticationTransition() {
        val response = CompletableDeferred<MobileAuthApiResult>()
        var requests = 0
        Fixture { request ->
            requests++
            assertEquals(email, request.email)
            assertEquals(" x ", request.password)
            response.await()
        }.use { fixture ->
            val vm = fixture.viewModel
            val transitions = mutableListOf<Boolean>()
            fixture.viewModelScope.launch {
                vm.state.map { it.isAuthenticated }.distinctUntilChanged().collect { transitions.add(it) }
            }
            vm.onEmailChange(" $email ")
            vm.onPasswordChange(" x ")
            vm.togglePasswordVisibility()
            vm.login()
            assertTrue(vm.state.value.isLoading)
            vm.login()
            assertEquals(1, requests)

            response.complete(success())
            assertFalse(vm.state.value.isLoading)
            assertTrue(vm.state.value.isAuthenticated)
            assertEquals("", vm.state.value.password)
            assertFalse(vm.state.value.isPasswordVisible)
            assertNull(vm.state.value.errorMessage)
            vm.login()
            assertEquals(1, requests)
            assertEquals(listOf(false, true), transitions)
            fixture.session.signOut()
            assertFalse(vm.state.value.isAuthenticated)
            assertEquals(listOf(false, true, false), transitions)
        }
    }

    @Test
    fun presentsSpanishErrorsAndClearsThemOnFieldEdit() {
        val cases = listOf(
            MobileAuthApiResult.Http(401, MobileAuthApiResult.Body.Empty) to
                "El correo o la contraseña son incorrectos.",
            success(role = "ACOPIO") to
                "Esta aplicación está destinada exclusivamente a ciudadanos. Por favor, accede mediante la aplicación web.",
            MobileAuthApiResult.ConnectionFailure to
                "No se pudo conectar. Revisa tu conexión e inténtalo de nuevo."
        )
        for ((response, expected) in cases) {
            Fixture { response }.use {
                val vm = it.viewModel
                validForm(vm)
                vm.login()
                assertEquals(expected, vm.state.value.errorMessage)
                assertFalse(vm.state.value.isLoading)
                assertFalse(vm.state.value.isAuthenticated)
                vm.onPasswordChange("corrected")
                assertNull(vm.state.value.errorMessage)
            }
        }
    }

    @Test
    fun supersededAttemptResetsLoadingWithoutShowingAnError() = runBlocking {
        val first = CompletableDeferred<MobileAuthApiResult>()
        Fixture { first.await() }.use {
            val vm = it.viewModel
            validForm(vm)
            vm.login()
            assertTrue(vm.state.value.isLoading)

            val later = MobileLoginUseCase(MobileAuthRepository { MobileAuthApiResult.Timeout }, it.session)
            assertTrue(later(email, "later-password") is MobileLoginOutcome.Failure)
            first.complete(success())

            assertFalse(vm.state.value.isLoading)
            assertFalse(vm.state.value.isAuthenticated)
            assertNull(vm.state.value.errorMessage)
        }
    }

    @Test
    fun cancellationResetsLoadingWithoutShowingAnError() {
        Fixture { awaitCancellation() }.use {
            val vm = it.viewModel
            validForm(vm)
            vm.login()
            assertTrue(vm.state.value.isLoading)
            it.viewModelScope.cancel()
            assertFalse(vm.state.value.isLoading)
            assertFalse(vm.state.value.isAuthenticated)
            assertNull(vm.state.value.errorMessage)
        }
    }

    @Test
    fun lateFailureDoesNotOverwriteCorrectedFields() {
        val response = CompletableDeferred<MobileAuthApiResult>()
        Fixture { response.await() }.use {
            val vm = it.viewModel
            validForm(vm)
            vm.login()
            vm.onEmailChange("corrected@example.invalid")
            vm.onPasswordChange(" new ")
            response.complete(MobileAuthApiResult.ConnectionFailure)
            assertEquals("corrected@example.invalid", vm.state.value.email)
            assertEquals(" new ", vm.state.value.password)
            assertNull(vm.state.value.errorMessage)
            assertFalse(vm.state.value.isLoading)
        }
    }

    private fun validForm(vm: MobileLoginViewModel) {
        vm.onEmailChange(email)
        vm.onPasswordChange("x")
    }

    private fun success(role: String = "CIUDADANO"): MobileAuthApiResult {
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"exp":4600}""".encodeToByteArray())
        val user = MobileUserDto(42L, "Test User", email, role, "Test", "User")
        return MobileAuthApiResult.Http(
            200,
            MobileAuthApiResult.Body.Decoded(
                MobileLoginResponseDto(true, "Test", "header.$payload.signature", user)
            )
        )
    }

    private class Fixture(
        request: suspend (MobileLoginRequestDto) -> MobileAuthApiResult
    ) : AutoCloseable {
        private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val viewModelScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val session = MobileSessionManager(sessionScope) { 1_000_000L }
        val viewModel = MobileLoginViewModel(
            MobileLoginUseCase(MobileAuthRepository(request), session), session, viewModelScope
        )

        override fun close() {
            viewModelScope.cancel()
            sessionScope.cancel()
        }
    }

    private val email = "test@example.invalid"
}
