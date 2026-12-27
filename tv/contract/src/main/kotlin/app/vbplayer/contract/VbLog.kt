package app.vbplayer.contract

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Jednoduchý souborový log s rotací. Bez Android závislostí, aby ho mohly používat všechny moduly.
 * Log nikdy nesmí obsahovat hesla, tokeny ani celé URL streamů – proto [redact].
 */
object VbLog {
    private const val FILE_NAME = "vbplayer.log"
    private const val MAX_BYTES = 512 * 1024L
    private const val KEEP_FILES = 3
    private val SECRET = Regex("(?i)(pass|password|token|authorization|api[_-]?key)=([^&\\s]+)")
    private val BEARER = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._-]+")
    private val lock = Any()
    @Volatile private var directory: File? = null

    fun init(dir: File) {
        synchronized(lock) {
            directory = dir
            try { dir.mkdirs() } catch (_: Throwable) { /* adresář se vytvoří při prvním zápisu */ }
        }
    }

    fun directoryPath(): String = directory?.absolutePath ?: "(log není inicializován)"

    fun i(tag: String, message: String) = write("I", tag, message, null)
    fun w(tag: String, message: String) = write("W", tag, message, null)
    fun e(tag: String, message: String, error: Throwable? = null) = write("E", tag, message, error)

    fun recent(maxLines: Int = 400, maxChars: Int = 120_000): String {
        return synchronized(lock) {
            val dir = directory ?: return@synchronized "(log není inicializován)"
            val files = logFiles(dir).sortedBy { it.lastModified() }
            val text = runCatching { files.joinToString("\n") { it.readText(Charsets.UTF_8) } }.getOrDefault("")
            val lines = text.lines().filter { it.isNotEmpty() }.takeLast(maxLines.coerceAtLeast(1))
            lines.joinToString("\n").takeLast(maxChars.coerceAtLeast(1000))
        }
    }

    fun clear() {
        synchronized(lock) {
            val dir = directory ?: return
            try { logFiles(dir).forEach { it.delete() } } catch (_: Throwable) { /* úklid nesmí shodit aplikaci */ }
        }
    }

    private fun logFiles(dir: File): List<File> = buildList {
        File(dir, FILE_NAME).takeIf { it.exists() }?.let(::add)
        for (i in 1..KEEP_FILES) File(dir, "$FILE_NAME.$i").takeIf { it.exists() }?.let(::add)
    }

    private fun write(level: String, tag: String, message: String, error: Throwable?) {
        val clean = redact(message)
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val stack = error?.let { e ->
            val trace = e.stackTraceToString().lineSequence().take(12).joinToString("\n")
            "\n" + redact(trace)
        }.orEmpty()
        val line = "$time $level/$tag $clean$stack\n"
        synchronized(lock) {
            val dir = directory
            if (dir != null) {
                try {
                    dir.mkdirs()
                    val file = File(dir, FILE_NAME)
                    if (file.exists() && file.length() + line.toByteArray(Charsets.UTF_8).size > MAX_BYTES) rotate(dir)
                    file.appendText(line, Charsets.UTF_8)
                } catch (_: Throwable) { /* zápis logu nesmí shodit aplikaci */ }
            }
        }
        try { println("VBLog $level/$tag $clean") } catch (_: Throwable) { /* jen debug výstup */ }
    }

    private fun rotate(dir: File) {
        val current = File(dir, FILE_NAME)
        for (i in KEEP_FILES downTo 1) {
            val src = if (i == 1) current else File(dir, "$FILE_NAME.${i - 1}")
            val dst = File(dir, "$FILE_NAME.$i")
            if (src.exists()) {
                try { dst.delete() } catch (_: Throwable) { /* starší soubor může chybět */ }
                try { src.renameTo(dst) } catch (_: Throwable) { /* rotace je best effort */ }
            }
        }
    }

    /** Skryje hodnoty parametrů, které mohou nést přihlašovací údaje nebo tokeny. */
    fun redact(text: String): String = text
        .replace(SECRET, "$1=***")
        .replace(BEARER, "$1***")
}
