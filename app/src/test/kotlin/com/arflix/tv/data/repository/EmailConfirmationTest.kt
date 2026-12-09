package com.arflix.tv.data.repository

import com.arflix.tv.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmailConfirmationTest {
    @Test
    fun `a sign-up that waits for its link gets the confirmation text`() {
        assertEquals(R.string.auth_email_confirmation_sent, emailConfirmationMessageRes("email_verification_required", true))
        assertEquals(R.string.auth_email_confirmation_sent, emailConfirmationMessageRes("email_verification_required", false))
    }

    @Test
    fun `signing in before the link was opened says whether a new mail was sent`() {
        assertEquals(R.string.auth_email_not_verified_sent, emailConfirmationMessageRes("email_not_verified", true))
        assertEquals(R.string.auth_email_not_verified_waiting, emailConfirmationMessageRes("email_not_verified", false))
    }

    @Test
    fun `every other answer is an ordinary failure`() {
        assertNull(emailConfirmationMessageRes(null, false))
        assertNull(emailConfirmationMessageRes("", true))
        assertNull(emailConfirmationMessageRes("password_setup_required", true))
        assertNull(emailConfirmationMessageRes("app_version_too_old", false))
    }
}
