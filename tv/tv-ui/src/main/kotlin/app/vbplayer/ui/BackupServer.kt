package app.vbplayer.ui

import app.vbplayer.contract.LibraryPort
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.VbLog
import java.io.BufferedInputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.time.LocalDate
import kotlinx.coroutines.runBlocking

/**
 * Stránka pro telefon: stáhne zálohu, nebo ji nahraje zpátky. Běží jen po dobu otevřené obrazovky Záloha
 * a adresu s náhodným klíčem zná jen ten, kdo vidí televizi. Hlášení přijde z vlákna serveru.
 */
internal class BackupServer(private val library: LibraryPort, private val onDone: (String, Boolean) -> Unit) {
    private var server: ServerSocket? = null
    private val token = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /** Adresa pro telefon, null = server nejde spustit nebo televize není v místní síti. */
    fun start(): String? {
        val ip = localIpv4() ?: return null
        val socket = bindLocal(8776..8786) ?: return null
        server = socket
        Thread({
            while (true) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                try { client.use(::handle) } catch (e: Exception) { VbLog.w("Backup", "request failed: ${e.javaClass.simpleName}") }
            }
        }, "vbplayer-backup").apply { isDaemon = true; start() }
        return "http://$ip:${socket.localPort}/z/$token"
    }

    fun stop() { try { server?.close() } catch (_: Exception) { }; server = null }

    private fun handle(client: Socket) {
        client.soTimeout = 15_000
        val input = BufferedInputStream(client.getInputStream()); val out = client.getOutputStream()
        val (method, path) = (readHttpLine(input) ?: return).split(" ").let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
        var length = 0
        while (true) {
            val line = readHttpLine(input)?.takeIf { it.isNotEmpty() } ?: break
            if (line.startsWith("content-length:", ignoreCase = true)) length = line.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        when {
            method == "GET" && path == "/z/$token" -> respond(out, 200, "text/html; charset=utf-8", PAGE.replace("TOKEN", token))
            method == "GET" && path == "/z/$token/soubor" -> when (val o = runBlocking { library.backup() }) {
                is Outcome.Ok -> {
                    respond(out, 200, "application/json", o.value.toByteArray(), "Content-Disposition: attachment; filename=\"vbplayer-zaloha-${LocalDate.now()}.json\"\r\n")
                    onDone("Záloha je stažená", false)
                }
                is Outcome.Failed -> respond(out, 500, HTTP_TEXT, "Zálohu se nepodařilo připravit.")
            }
            method == "POST" && path == "/z/$token/soubor" -> {
                if (length !in 1..MAX_BYTES) return respond(out, 400, HTTP_TEXT, NOT_BACKUP)
                val body = ByteArray(length); var read = 0
                while (read < length) { val n = input.read(body, read, length - read); if (n < 0) break; read += n }
                val ok = read == length && runBlocking { library.restore(String(body)) } is Outcome.Ok
                respond(out, if (ok) 200 else 400, HTTP_TEXT, if (ok) "Hotovo, záloha je v televizi." else NOT_BACKUP)
                onDone(if (ok) "Záloha je obnovená" else NOT_BACKUP, !ok)
            }
            else -> respond(out, 404, HTTP_TEXT, "Stránka neexistuje. Otevřete na televizi zálohu znovu a načtěte nový kód.")
        }
    }

    private companion object {
        const val MAX_BYTES = 20 * 1024 * 1024
        const val NOT_BACKUP = "Tenhle soubor není záloha z VBPlayeru."
        val PAGE = """<!doctype html><html lang="cs"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Záloha VBPlayer</title>
<style>body{font:18px/1.5 system-ui,sans-serif;background:#0b0b0d;color:#f4f4f6;max-width:30rem;margin:0 auto;padding:2rem 1.25rem}h1{font-size:1.6rem;margin:0 0 .5rem}p{color:#b8b8c0}
a,label{display:block;box-sizing:border-box;width:100%;padding:1rem;margin-top:1rem;border-radius:.9rem;text-align:center;font-weight:600;text-decoration:none;background:#f4f4f6;color:#0b0b0d}label{background:#2a2a30;color:#f4f4f6}
input{position:absolute;opacity:0;width:1px;height:1px}input:focus+span{text-decoration:underline}#s{min-height:1.5em;color:#f4f4f6}</style>
<h1>Záloha VBPlayer</h1><p>Historie a Chci vidět. Přihlašovací údaje v záloze nejsou.</p>
<a href="/z/TOKEN/soubor" download>Stáhnout zálohu</a><label><input type="file" id="f"><span>Obnovit ze souboru</span></label>
<p>Obnovení nic nesmaže, jen přidá, co v televizi chybí.</p><p id="s" role="status"></p>
<script>f.onchange=async()=>{const x=f.files[0];if(!x)return;s.textContent='Nahrávám…';try{const r=await fetch('/z/TOKEN/soubor',{method:'POST',body:x});s.textContent=await r.text()}catch(e){s.textContent='Televize neodpovídá. Je na ní záloha pořád otevřená?'}f.value=''}</script></html>"""
    }
}
