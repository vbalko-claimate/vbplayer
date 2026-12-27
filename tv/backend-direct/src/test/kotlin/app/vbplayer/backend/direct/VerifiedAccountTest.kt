package app.vbplayer.backend.direct

import app.vbplayer.contract.*
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifiedAccountTest {
    private class Stored : SessionPort {
        override val state = MutableStateFlow<SessionState>(SessionState.Guest)
        var saved: String? = null
        override suspend fun signIn(user: String, password: CharArray): Outcome<Unit> { saved = String(password); state.value = SessionState.SignedIn(user); return Outcome.Ok(Unit) }
        override suspend fun signOut() { saved = null; state.value = SessionState.Guest }
    }
    private val stored = Stored()
    private var online = true
    private fun account(verify: suspend (String, String) -> Unit) = VerifiedAccount(stored, { online }, 15_000, verify)
    private val real = account { user, password -> if (user != "divak" || password != "spravne") throw AdapterError(AdapterErrorCode.AUTH_FAILED) }
    private fun Outcome<*>.code() = (this as Outcome.Failed).error.code

    @Test fun `spravne heslo prihlasi a vstup se smaze`() = runTest {
        val typed = "spravne".toCharArray()
        assertTrue(real.signIn(" divak ", typed) is Outcome.Ok)
        assertEquals(SessionState.SignedIn("divak"), real.state.value); assertEquals("spravne", stored.saved)
        assertTrue(typed.all { it == '\u0000' })
    }

    @Test fun `spatne heslo nic neulozi a smaze vstup`() = runTest {
        val typed = "spatne".toCharArray()
        assertEquals(ErrorCode.AUTH_FAILED, real.signIn("divak", typed).code())
        assertEquals(SessionState.Guest, real.state.value); assertEquals(null, stored.saved)
        assertTrue(typed.all { it == '\u0000' })
        assertEquals(ErrorCode.AUTH_FAILED, real.signIn("divak", CharArray(0)).code())
    }

    @Test fun `spatne heslo neodhlasi platny ucet`() = runTest {
        real.signIn("divak", "spravne".toCharArray()); real.signIn("divak", "spatne".toCharArray())
        assertEquals("spravne", stored.saved)
    }

    @Test fun `kdyz overit nejde, neprihlasi`() = runTest {
        assertEquals(ErrorCode.SERVICE_DOWN, account { _, _ -> throw AdapterError(AdapterErrorCode.UPSTREAM_UNAVAILABLE) }.signIn("divak", "x".toCharArray()).code())
        assertEquals(ErrorCode.TIMEOUT, account { _, _ -> awaitCancellation() }.signIn("divak", "x".toCharArray()).code())
        assertEquals(ErrorCode.INTERNAL, account { _, _ -> error("cokoliv") }.signIn("divak", "x".toCharArray()).code())
        online = false
        assertEquals(ErrorCode.OFFLINE, account { _, _ -> awaitCancellation() }.signIn("divak", "x".toCharArray()).code())
        assertEquals(null, stored.saved)
    }
}
