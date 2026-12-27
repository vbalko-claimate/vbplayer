package app.vbplayer.backend.sosac

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.vbplayer.backend.direct.AdapterError
import app.vbplayer.backend.direct.AdapterErrorCode
import app.vbplayer.contract.BackendError
import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.SessionPort
import app.vbplayer.contract.SessionState
import app.vbplayer.contract.VbLog
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Lokální účet ke Streamuj.tv. Heslo je uložené šifrovaně přes Android Keystore, jen v tomto zařízení. */
class VbAccount(context: Context, private val adapter: VbAdapter) : SessionPort {
    private val prefs = context.getSharedPreferences("vbplayer.sosac.account", Context.MODE_PRIVATE)
    private val stateFlow = MutableStateFlow<SessionState>(SessionState.Guest)
    override val state: StateFlow<SessionState> = stateFlow.asStateFlow()

    init { restore() }

    private fun restore() {
        val user = prefs.getString(KEY_USER, null)?.takeIf { it.isNotBlank() } ?: return
        val pass = runCatching { decrypt(prefs.getString(KEY_PASS, null)) }.getOrNull()
        if (pass != null) {
            adapter.useCredentials(user, pass)
            stateFlow.value = SessionState.SignedIn(user)
            VbLog.i("Account", "saved account restored")
        } else {
            prefs.edit().clear().apply()
            VbLog.w("Account", "stored account could not be decrypted")
        }
    }

    override suspend fun signIn(user: String, password: CharArray): Outcome<Unit> {
        val name = user.trim()
        val secret = String(password)
        password.fill('\u0000')
        if (name.isBlank() || secret.isBlank()) {
            VbLog.w("Account", "sign-in rejected: empty credentials")
            return Outcome.Failed(BackendError(ErrorCode.AUTH_FAILED, "empty credentials"))
        }
        return withContext(Dispatchers.IO) {
            val check = check(name, secret)
            if (check is Outcome.Failed) return@withContext check
            try {
                val encrypted = encrypt(secret)
                prefs.edit().putString(KEY_USER, name).putString(KEY_PASS, encrypted).apply()
                adapter.useCredentials(name, secret)
                stateFlow.value = SessionState.SignedIn(name)
                VbLog.i("Account", "sign-in ok")
                Outcome.Ok(Unit)
            } catch (_: Exception) {
                VbLog.e("Account", "credential store failed")
                Outcome.Failed(BackendError(ErrorCode.INTERNAL, "credential store"))
            }
        }
    }

    override suspend fun verify(user: String, password: CharArray): Outcome<Unit> {
        val name = user.trim()
        val secret = String(password)
        password.fill('\u0000')
        if (name.isBlank() || secret.isBlank()) return Outcome.Failed(BackendError(ErrorCode.AUTH_FAILED, "empty credentials"))
        return withContext(Dispatchers.IO) { check(name, secret).also { VbLog.i("Account", "credential verify: ${if (it is Outcome.Ok) "ok" else "failed"}") } }
    }

    private suspend fun check(name: String, secret: String): Outcome<Unit> = try {
        if (adapter.verifyCredentials(name, secret)) Outcome.Ok(Unit)
        else Outcome.Failed(BackendError(ErrorCode.AUTH_FAILED, "invalid credentials"))
    } catch (e: AdapterError) {
        val code = when (e.code) {
            AdapterErrorCode.AUTH_FAILED -> ErrorCode.AUTH_FAILED
            AdapterErrorCode.SESSION_EXPIRED -> ErrorCode.AUTH_REQUIRED
            AdapterErrorCode.SOURCE_ACCESS_DENIED -> ErrorCode.SOURCE_DENIED
            AdapterErrorCode.RATE_LIMITED -> ErrorCode.RATE_LIMITED
            AdapterErrorCode.UPSTREAM_UNAVAILABLE, AdapterErrorCode.INVALID_RESPONSE -> ErrorCode.SERVICE_DOWN
            else -> ErrorCode.INTERNAL
        }
        Outcome.Failed(BackendError(code, e.code.name))
    } catch (_: Exception) {
        VbLog.e("Account", "credential check crashed")
        Outcome.Failed(BackendError(ErrorCode.INTERNAL, "verify failed"))
    }

    override suspend fun signOut() {
        prefs.edit().clear().apply()
        adapter.clearCredentials()
        stateFlow.value = SessionState.Guest
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String?): String? {
        val parts = value?.split(":") ?: return null
        if (parts.size != 2) return null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val data = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), Charsets.UTF_8)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "vbplayer.streamuj.account"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_USER = "user"
        const val KEY_PASS = "pass"
    }
}
