package app.vbplayer.ui

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.vbplayer.contract.VbLog
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Co je v manifestu aktualizace na síti. */
internal data class OtaUpdate(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String?,
)

internal sealed interface OtaCheck {
    data class Available(val update: OtaUpdate) : OtaCheck
    data object UpToDate : OtaCheck
    data class Failed(val message: String) : OtaCheck
}

internal sealed interface OtaInstall {
    data object Started : OtaInstall
    data object NeedsPermission : OtaInstall
    data class Failed(val message: String) : OtaInstall
}

/**
 * Stažení a spuštění instalace nového APK. Manifest je jednoduché JSON: versionCode, versionName, apkUrl, sha256.
 * Výchozí zdroj je GitHub Releases API: [DEFAULT_MANIFEST_URL] vrátí poslední vydání, ze kterého se bere asset update.json.
 */
internal class OtaManager(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("vbplayer.ota", Context.MODE_PRIVATE)

    var manifestUrl: String
        get() = prefs.getString("manifest_url", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_MANIFEST_URL
        set(value) {
            prefs.edit().putString("manifest_url", value.trim()).apply()
        }

    /** Automatická kontrola maximálně jednou za 12 hodin. */
    fun isAutoCheckDue(now: Long = System.currentTimeMillis()): Boolean {
        val last = prefs.getLong("last_check", 0L)
        return last <= 0L || now - last >= AUTO_CHECK_INTERVAL_MS
    }

    /** Každá dokončená kontrola, i neúspěšná, odloží tu automatickou. */
    suspend fun check(url: String): OtaCheck = lookUp(url).also { prefs.edit().putLong("last_check", System.currentTimeMillis()).apply() }

    private suspend fun lookUp(url: String): OtaCheck = withContext(Dispatchers.IO) {
        try {
            val target = url.trim()
            if (!target.startsWith("http://") && !target.startsWith("https://")) {
                return@withContext OtaCheck.Failed("Adresa musí začínat http:// nebo https://")
            }
            val manifestUrl = if (isGitHubReleaseApi(target)) {
                val release = JSONObject(httpText(target, accept = "application/vnd.github+json"))
                val assets = release.optJSONArray("assets") ?: org.json.JSONArray()
                (0 until assets.length()).asSequence()
                    .mapNotNull { assets.optJSONObject(it) }
                    .firstOrNull { it.optString("name").equals("update.json", ignoreCase = true) }
                    ?.optString("browser_download_url")
                    ?.takeIf { it.isNotBlank() }
                    ?: return@withContext OtaCheck.Failed("Vydání nemá update.json")
            } else target
            val obj = JSONObject(httpText(manifestUrl, accept = "application/octet-stream"))
            val versionCode = obj.optLong("versionCode", 0L)
            val versionName = obj.optString("versionName", "").ifBlank { versionCode.toString() }
            val apkRaw = obj.optString("apkUrl", "").ifBlank { obj.optString("url", "") }
            if (versionCode <= 0L || apkRaw.isBlank()) {
                return@withContext OtaCheck.Failed("Neplatný manifest aktualizace")
            }
            val apkUrl = URL(URL(manifestUrl), apkRaw).toString()
            val sha256 = obj.optString("sha256", "").takeIf { it.isNotBlank() }
            val installed = versionCode(app.packageManager.getPackageInfo(app.packageName, 0))
            if (versionCode < installed) return@withContext OtaCheck.UpToDate
            if (versionCode == installed) {
                // Stejné číslo verze (např. časté vývojové buildy) poznáme podle obsahu APK.
                if (sha256 == null) return@withContext OtaCheck.UpToDate
                val actual = try { sha256(File(app.applicationInfo.sourceDir)) } catch (_: Exception) { "" }
                if (actual.isEmpty() || actual.equals(sha256, ignoreCase = true)) {
                    return@withContext OtaCheck.UpToDate
                }
            }
            VbLog.i("OTA", "update available: $versionName ($versionCode)")
            OtaCheck.Available(OtaUpdate(versionCode, versionName, apkUrl, sha256))
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            VbLog.w("OTA", "check failed: ${e.message ?: e.javaClass.simpleName}")
            if (e.message == "HTTP 404") OtaCheck.Failed("Zatím není vydaná žádná aktualizace")
            else OtaCheck.Failed("Aktualizaci se nepodařilo zjistit (${e.javaClass.simpleName})")
        } catch (e: Exception) {
            VbLog.w("OTA", "check failed: ${e.javaClass.simpleName}")
            OtaCheck.Failed("Aktualizaci se nepodařilo zjistit (${e.javaClass.simpleName})")
        }
    }

    suspend fun downloadAndInstall(context: Context, update: OtaUpdate): OtaInstall = withContext(Dispatchers.IO) {
        try {
            if (!ApkInstaller.canInstall(context)) return@withContext OtaInstall.NeedsPermission
            val dir = File(context.cacheDir, "ota").apply { mkdirs() }
            val file = File(dir, "update.apk")
            if (file.exists()) file.delete()
            download(update.apkUrl, file)
            if (update.sha256 != null && !sha256(file).equals(update.sha256, ignoreCase = true)) {
                file.delete()
                return@withContext OtaInstall.Failed("Stažený soubor nesedí (kontrolní součet)")
            }
            ApkInstaller.startInstall(context, file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VbLog.w("OTA", "download failed: ${e.javaClass.simpleName}")
            OtaInstall.Failed("Stažení se nepovedlo (${e.javaClass.simpleName})")
        }
    }

    private fun isGitHubReleaseApi(url: String): Boolean =
        url.startsWith("https://api.github.com/repos/") && url.contains("/releases")

    private fun connection(url: String, connectMs: Int, readMs: Int, accept: String = "*/*"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            requestMethod = "GET"
            connectTimeout = connectMs
            readTimeout = readMs
            setRequestProperty("User-Agent", "VBPlayer-OTA")
            setRequestProperty("Accept", accept)
        }

    private fun httpText(url: String, accept: String = "*/*"): String {
        val conn = connection(url, 10_000, 15_000, accept)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun download(url: String, file: File) {
        val conn = connection(url, 15_000, 60_000)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            conn.inputStream.use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_APK_BYTES) throw IOException("APK too large")
                        output.write(buffer, 0, n)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** Poslední GitHub Release; z jeho assetů se čte update.json a APK. */
        const val DEFAULT_MANIFEST_URL = "https://api.github.com/repos/vbalko-claimate/vbplayer/releases/latest"
        const val AUTO_CHECK_INTERVAL_MS = 12L * 60 * 60 * 1000
        private const val MAX_APK_BYTES = 250L * 1024 * 1024
    }
}

/** Vytvoří instalační session Androidu; potvrzení instalace ukáže systémová obrazovka. */
internal object ApkInstaller {
    const val ACTION_INSTALL = "app.vbplayer.ui.OTA_INSTALL_STATUS"
    const val EXTRA_SESSION = "session"

    /** Proč se potvrzená instalace nepovedla, větou pro diváka. Výsledek přijde až po zavření okna s nabídkou. */
    val failure = MutableStateFlow<String?>(null)

    fun canInstall(context: Context): Boolean =
        try { context.packageManager.canRequestPackageInstalls() } catch (_: Exception) { false }

    fun openPermissionSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) { /* zařízení nastavení nemá */ }
        }
    }

    fun startInstall(context: Context, apk: File): OtaInstall {
        if (!canInstall(context)) return OtaInstall.NeedsPermission
        failure.value = null
        val installer = context.packageManager.packageInstaller
        var opened: Int? = null
        return try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setSize(apk.length())
                // Cizí APK systém odmítne, jinak by ho nainstaloval jako novou aplikaci.
                setAppPackageName(context.packageName)
            }
            val sessionId = installer.createSession(params)
            opened = sessionId
            val session = installer.openSession(sessionId)
            try {
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { input -> input.copyTo(out) }
                    session.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val intent = Intent(context, UpdateInstallReceiver::class.java)
                    .setAction(ACTION_INSTALL)
                    .putExtra(EXTRA_SESSION, sessionId)
                val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
                session.commit(pending.intentSender)
            } finally {
                session.close()
            }
            VbLog.i("OTA", "install session $sessionId started")
            OtaInstall.Started
        } catch (e: Exception) {
            VbLog.w("OTA", "install session failed: ${e.javaClass.simpleName}")
            // Zavřená relace by v zařízení zůstala i s částí APK.
            opened?.let { id -> try { installer.abandonSession(id) } catch (_: Exception) { /* systém ji už uklidil */ } }
            OtaInstall.Failed("Instalaci se nepodařilo spustit (${e.javaClass.simpleName})")
        }
    }
}

/** Přijme výsledek instalace; u potvrzení systémové obrazovky ji sám otevře. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { context.startActivity(confirm) } catch (e: Exception) {
                        VbLog.w("OTA", "install confirmation failed: ${e.javaClass.simpleName}")
                        ApkInstaller.failure.value = installFailure(PackageInstaller.STATUS_FAILURE)
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> VbLog.i("OTA", "update installed")
            else -> {
                VbLog.w("OTA", "install failed status=$status ${message.orEmpty().take(120)}")
                ApkInstaller.failure.value = installFailure(status)
            }
        }
    }
}

/** null = divák instalaci sám odmítl. */
internal fun installFailure(status: Int): String? = when (status) {
    PackageInstaller.STATUS_FAILURE_ABORTED -> null
    PackageInstaller.STATUS_FAILURE_STORAGE -> "V zařízení není dost místa. Uvolněte ho a zkuste aktualizaci znovu."
    PackageInstaller.STATUS_FAILURE_CONFLICT -> "Nová verze je podepsaná jinak než nainstalovaná aplikace, proto ji nejde nahradit."
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Nová verze na tomto zařízení nefunguje."
    PackageInstaller.STATUS_FAILURE_BLOCKED -> "Instalaci zablokovalo zařízení."
    PackageInstaller.STATUS_FAILURE_INVALID -> "Stažený soubor není platná aktualizace VBPlayer."
    else -> "Zůstává nainstalovaná dosavadní verze. Zkuste to znovu později."
}
