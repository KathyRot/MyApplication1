package com.ecosuma.app.mobile.navigation

import com.ecosuma.app.mobile.data.MobileSessionState
import com.ecosuma.app.mobile.data.MobileUserDto
import com.ecosuma.app.mobile.data.toDomain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MobilePasswordRecoveryNavigationTest {
    @Test
    fun onlySelectsRecoveryWhenRequestedInTheSignedOutFlow() {
        val signedOut = MobileSessionState.SignedOut
        val citizen = MobileUserDto(1L, "Test", "test@example.invalid", "CIUDADANO", "Test", "User")
        val signedIn = MobileSessionState.Authenticated(citizen.toDomain())

        assertEquals(MobileSignedOutRoute.PasswordRecovery, signedOut.signedOutDestination(MobileSignedOutRoute.PasswordRecovery))
        assertEquals(MobileSignedOutRoute.Login, signedOut.signedOutDestination(MobileSignedOutRoute.Login))
        assertNull(signedIn.signedOutDestination(MobileSignedOutRoute.PasswordRecovery))
    }
}
