package pt.ubi.di.pdm.ecotrack.auth

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Só a conversão pura de exceções; o [FirebaseAuthRepository] em si precisa de um projeto Firebase real. */
// Robolectric: os construtores das exceções do Firebase usam android.text.TextUtils.
@RunWith(RobolectricTestRunner::class)
class FirebaseAuthErrorTest {
    private fun code(c: String) = FirebaseAuthException(c, "msg")

    @Test fun byExceptionType() {
        assertEquals(AuthError.WRONG_CREDENTIALS, firebaseAuthError(FirebaseAuthInvalidCredentialsException("ERROR_INVALID_CREDENTIAL", "m")))
        assertEquals(AuthError.WRONG_CREDENTIALS, firebaseAuthError(FirebaseAuthInvalidUserException("ERROR_USER_NOT_FOUND", "m")))
        assertEquals(AuthError.EMAIL_TAKEN, firebaseAuthError(FirebaseAuthUserCollisionException("ERROR_EMAIL_ALREADY_IN_USE", "m")))
        assertEquals(AuthError.WEAK_PASSWORD, firebaseAuthError(FirebaseAuthWeakPasswordException("ERROR_WEAK_PASSWORD", "m", "curta")))
        assertEquals(AuthError.REAUTH_REQUIRED, firebaseAuthError(FirebaseAuthRecentLoginRequiredException("ERROR_REQUIRES_RECENT_LOGIN", "m")))
        assertEquals(AuthError.UNAVAILABLE, firebaseAuthError(FirebaseNetworkException("sem rede")))
    }

    @Test fun invalidEmailCodeOnCredentialsException() {
        assertEquals(AuthError.INVALID_EMAIL, firebaseAuthError(FirebaseAuthInvalidCredentialsException("ERROR_INVALID_EMAIL", "m")))
    }

    @Test fun byErrorCode() {
        assertEquals(AuthError.INVALID_EMAIL, firebaseAuthError(code("ERROR_INVALID_EMAIL")))
        assertEquals(AuthError.EMAIL_TAKEN, firebaseAuthError(code("ERROR_EMAIL_ALREADY_IN_USE")))
        assertEquals(AuthError.WEAK_PASSWORD, firebaseAuthError(code("ERROR_WEAK_PASSWORD")))
        assertEquals(AuthError.REAUTH_REQUIRED, firebaseAuthError(code("ERROR_REQUIRES_RECENT_LOGIN")))
        assertEquals(AuthError.WRONG_CREDENTIALS, firebaseAuthError(code("ERROR_WRONG_PASSWORD")))
        assertEquals(AuthError.WRONG_CREDENTIALS, firebaseAuthError(code("ERROR_USER_NOT_FOUND")))
    }

    @Test fun unknownIsUnavailable() {
        assertEquals(AuthError.UNAVAILABLE, firebaseAuthError(code("ERROR_QUALQUER_OUTRO")))
        assertEquals(AuthError.UNAVAILABLE, firebaseAuthError(IllegalStateException("?")))
    }
}
