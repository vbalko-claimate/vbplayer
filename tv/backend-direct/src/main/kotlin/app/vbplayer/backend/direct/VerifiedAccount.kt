package app.vbplayer.backend.direct

import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.BackendError
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.SessionPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pustí údaje do uložení až potom, co je zdroj potvrdí. Dokud ověření neskončí, nic se neuloží
 * a stav zůstane Guest. Nepovedené ověření nezmění ani účet, který už je přihlášený.
 *
 * [verify] dodá modul zdroje: skončí v pořádku jen u platných údajů. Špatné hlásí jako
 * AdapterError(AUTH_FAILED), výpadek jako UPSTREAM_UNAVAILABLE. Údaje nesmí do logu ani do textu chyby.
 */
class VerifiedAccount(
    private val stored: SessionPort,
    private val online: () -> Boolean = { true },
    private val timeoutMs: Long = 15_000,
    private val verify: suspend (user: String, password: String) -> Unit,
) : SessionPort by stored {
    override suspend fun signIn(user: String, password: CharArray): Outcome<Unit> {
        try {
            val name = user.trim()
            if (name.isEmpty() || password.isEmpty()) return failed(ErrorCode.AUTH_FAILED)
            val confirmed = withTimeoutOrNull(timeoutMs) { verify(name, String(password)); true } ?: false
            if (!confirmed) return failed(if (online()) ErrorCode.TIMEOUT else ErrorCode.OFFLINE)
            return stored.signIn(name, password.copyOf())
        } catch (e: CancellationException) {
            throw e
        } catch (e: AdapterError) {
            return Outcome.Failed(e.toBackendError(online))
        } catch (e: Exception) {
            return Outcome.Failed(BackendError(ErrorCode.INTERNAL, e.javaClass.simpleName))
        } finally {
            password.fill('\u0000')
        }
    }

    private fun failed(code: ErrorCode) = Outcome.Failed(BackendError(code))
}
