package com.dbilgin.dfiles.data.sftp

import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo

/** Bound to one pinned SSH handshake. A private key's passphrase is never a server response. */
internal class InteractiveLogin(
    private val password: String?,
    private val askCode: () -> String?
) : UserInfo, UIKeyboardInteractive {
    private var sentPassword = false
    private var interactive = false
    var askedForCode = false
        private set
    var failure: String? = null
        private set

    // JSch's built-in password matching also matches "One-time password:" when
    // Session.password is set. Supply the password here instead, once per login.
    override fun getPassword() = password
    override fun promptPassword(message: String): Boolean {
        if (interactive || sentPassword || password == null) return false
        sentPassword = true
        return true
    }

    override fun promptKeyboardInteractive(
        destination: String, name: String, instruction: String, prompts: Array<String>, echo: BooleanArray
    ): Array<String>? {
        if (prompts.isEmpty()) return emptyArray()
        interactive = true
        if (failure != null) return null
        if (prompts.size > 2 || prompts.size != echo.size) return reject("Unsupported SSH sign-in challenge.")
        val replies = mutableListOf<String>()
        for ((i, prompt) in prompts.withIndex()) {
            val label = prompt.trim().trimEnd(':').trim()
            if (label.equals("password", true)) {
                if (password == null || echo[i] || sentPassword) {
                    return reject("The server requires a password. Check the selected sign-in method.")
                }
                replies.add(password)
                sentPassword = true
            } else {
                // In particular, never respond to a password-change request with a code.
                if (!codePrompt.matches(label)) return reject("Unsupported SSH sign-in challenge.")
                if (askedForCode) return reject("Sign-in failed. Try again with a fresh code.")
                askedForCode = true
                val code = askCode() ?: return reject("Verification cancelled or expired. Try again.")
                replies.add(code)
            }
        }
        return replies.toTypedArray()
    }

    private companion object {
        val codePrompt = Regex(
            """(?:enter (?:your )?)?(?:(?:authentication|authenticator|verification|security|login|2fa|mfa) code|(?:totp|otp)(?: code)?|(?:one[- ]time )?(?:passcode|code)|one[- ]time password)""",
            RegexOption.IGNORE_CASE
        )
    }

    private fun reject(message: String): Array<String>? {
        failure = message
        return null
    }

    override fun getPassphrase(): String? = null
    override fun promptPassphrase(message: String) = false
    override fun promptYesNo(message: String) = false
    override fun showMessage(message: String) = Unit
}
