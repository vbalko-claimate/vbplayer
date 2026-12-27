package app.vbplayer.backend.direct

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Uložená odpověď zdroje. [stale] = zdroj teď neodpověděl, tohle je poslední známá. */
internal data class Kept<T>(val value: T, val at: Long, val stale: Boolean = false)

/**
 * Poslední odpovědi zdroje na disku, každá v jednom souboru. Jsou postradatelné: co nejde přečíst nebo
 * zapsat, jako by nebylo. Streamy ani účet sem nepatří.
 */
class CatalogCache(private val dir: File, private val now: () -> Long = System::currentTimeMillis, private val limit: Int = 300) {
    private val json = Json { ignoreUnknownKeys = true }
    private val writes = AtomicInteger()

    @Serializable
    private class Entry<T>(val key: String, val at: Long, val value: T)

    internal fun <T> get(key: String, type: KSerializer<T>): Kept<T>? = runCatching {
        val e = json.decodeFromString(Entry.serializer(type), file(key).readText())
        Kept(e.value, e.at).takeIf { e.key == key }
    }.getOrNull()

    internal fun <T> put(key: String, type: KSerializer<T>, value: T) {
        try {
            dir.mkdirs()
            val tmp = File.createTempFile("new", ".tmp", dir)
            try {
                tmp.writeText(json.encodeToString(Entry.serializer(type), Entry(key, now(), value)))
                Files.move(tmp.toPath(), file(key).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally { tmp.delete() }
            if (writes.incrementAndGet() % 20 == 1) prune()
        } catch (_: IOException) { /* plný disk: příště se zeptáme znovu */ }
    }

    internal fun clear() { dir.listFiles()?.forEach { it.delete() } }

    private fun prune() {
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return
        if (files.size > limit) files.map { it to it.lastModified() }.sortedBy { it.second }.take(files.size - limit).forEach { it.first.delete() }
    }

    private fun file(key: String) = File(dir, MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(16).joinToString("") { "%02x".format(it) } + ".json")
}
