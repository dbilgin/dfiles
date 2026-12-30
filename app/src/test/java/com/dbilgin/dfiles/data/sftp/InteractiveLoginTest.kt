package com.dbilgin.dfiles.data.sftp

import org.junit.Assert.*
import org.junit.Test

class InteractiveLoginTest {
    private fun InteractiveLogin.challenge(vararg labels: String) =
        promptKeyboardInteractive("tester@host", "", "", arrayOf(*labels), BooleanArray(labels.size))

    @Test fun oneTimePasswordIsNotTheSavedPassword() {
        val login = InteractiveLogin("fixture") { "012345" }
        assertArrayEquals(arrayOf("fixture", "012345"), login.challenge("Password: ", "One-time password:"))
        assertFalse(login.promptPassword("Password"))
        assertNull(login.challenge("Verification code: "))
    }

    @Test fun privateKeyPassphraseCannotBeSentAsPassword() {
        val login = InteractiveLogin(null) { error("Unexpected verification") }
        assertNull(login.getPassword())
        assertNull(login.getPassphrase())
        assertNull(login.challenge("Password:"))
    }

    @Test fun cancelStopsPasswordFallback() {
        val login = InteractiveLogin("fixture") { null }
        assertNull(login.challenge("Authentication code: "))
        assertFalse(login.promptPassword("Password"))
        assertTrue(login.failure.orEmpty().contains("cancelled"))
    }

    @Test fun unrecognizedChallengesDoNotReceiveSecrets() {
        val login = InteractiveLogin("fixture") { error("Unexpected verification") }
        assertNull(login.challenge("New Password:"))
        assertFalse(login.promptYesNo("Trust host?"))
    }

    @Test fun passwordIsSuppliedOnlyOnce() {
        val login = InteractiveLogin("fixture") { error("Unexpected verification") }
        assertTrue(login.promptPassword("Password"))
        assertEquals("fixture", login.getPassword())
        assertFalse(login.promptPassword("Password"))
        assertNull(login.challenge("Password:"))
    }
}
