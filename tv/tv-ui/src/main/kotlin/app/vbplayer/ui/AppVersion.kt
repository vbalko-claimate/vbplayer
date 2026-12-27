package app.vbplayer.ui

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build

/** Nainstalovaná verze aplikace, např. "0.2.3 (1000002003)". */
internal fun appVersion(context: Context): String = try {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val name = info.versionName?.takeIf { it.isNotBlank() } ?: "?"
    "$name (${versionCode(info)})"
} catch (_: Exception) {
    "?"
}

internal fun versionCode(info: PackageInfo): Long =
    if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
