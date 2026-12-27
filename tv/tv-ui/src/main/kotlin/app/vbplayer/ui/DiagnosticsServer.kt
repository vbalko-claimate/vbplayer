package app.vbplayer.ui

import android.content.Context
import android.os.Build
import app.vbplayer.contract.VbLog
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.security.SecureRandom
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class DiagnosticsServerInfo(
    val logUrl: String,
    val mcpUrl: String,
    val pushUrl: String,
    val localMcpUrl: String,
    val port: Int,
)

/**
 * Malý HTTP server jen pro diagnostiku: běží jen po dobu otevřené obrazovky Diagnostika,
 * poslouchá na lokální síti a přístup chrání náhodným tokenem v URL.
 * Nabízí logy, stav, APK a jednoduchý MCP endpoint (Streamable HTTP, JSON-RPC 2.0).
 */
internal class DiagnosticsServer(private val context: Context, private val ports: IntRange = 8765..8775) {
    private var server: ServerSocket? = null
    private val token = ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private var port = 0

    fun start(): DiagnosticsServerInfo? {
        val socket = bind() ?: return null
        server = socket
        port = socket.localPort
        Thread({
            while (true) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                try {
                    handle(client)
                } catch (_: Exception) {
                    /* chybný požadavek nesmí shodit server */
                } finally {
                    try { client.close() } catch (_: Exception) { /* ignore */ }
                }
            }
        }, "vbplayer-diagnostics").apply { isDaemon = true; start() }
        val ip = localIpv4() ?: "127.0.0.1"
        val lanBase = "http://$ip:$port/d/$token"
        return DiagnosticsServerInfo(
            "$lanBase/logs", "$lanBase/mcp", "$lanBase/update", "http://127.0.0.1:$port/d/$token/mcp", port,
        )
    }

    /** Zavřený socket ukončí i vlákno, které na něm čeká. */
    fun stop() {
        try { server?.close() } catch (_: Exception) { /* ignore */ }
        server = null
    }

    private fun bind(): ServerSocket? {
        for (candidate in ports) {
            try {
                return ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(candidate), 8)
                }
            } catch (_: Exception) { /* zkusit další port */ }
        }
        return null
    }

    private fun localIpv4(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
            ?.hostAddress
    } catch (_: Exception) { null }

    private fun handle(client: java.net.Socket) {
        client.soTimeout = 5_000
        val input = BufferedInputStream(client.getInputStream())
        val out = client.getOutputStream()
        val requestLine = readLine(input) ?: return
        var contentLength = 0
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            if (line.startsWith("content-length:", ignoreCase = true)) contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val parts = requestLine.split(" ")
        if (parts.size < 2) return respond(out, 400, TEXT, "Bad request")
        val method = parts[0]
        val path = parts[1].substringBefore('?')
        val query = parts[1].substringAfter('?', "")
        val prefix = "/d/$token/"
        if (!path.startsWith(prefix)) return respond(out, 404, TEXT, "Not found")
        val action = path.removePrefix(prefix)
        if (action == "update") {
            if (method != "POST") return respond(out, 405, TEXT, "Use POST with APK body")
            if (contentLength <= 10_000 || contentLength > MAX_PUSH_BYTES) {
                return respond(out, 400, TEXT, "Invalid APK size")
            }
            client.soTimeout = 60_000
            return receiveApk(input, contentLength, out)
        }
        if (action == "mcp") {
            if (method == "GET") return respond(out, 405, TEXT, "Use POST for MCP")
            if (method != "POST") return respond(out, 405, TEXT, "Method not allowed")
            val bytes = if (contentLength > 0) ByteArray(contentLength.coerceAtMost(2_000_000)) else ByteArray(0)
            var read = 0
            while (read < bytes.size) {
                val n = input.read(bytes, read, bytes.size - read)
                if (n < 0) break
                read += n
            }
            return handleMcp(out, String(bytes, 0, read, Charsets.UTF_8))
        }
        if (method != "GET") return respond(out, 405, TEXT, "Method not allowed")
        when (action) {
            "logs", "logs.txt" -> {
                val lines = query.split("&").firstOrNull { it.startsWith("lines=") }?.substringAfter("lines=")?.toIntOrNull() ?: 1000
                VbLog.i("DiagServer", "log requested from ${client.inetAddress.hostAddress}")
                respond(out, 200, TEXT, VbLog.recent(lines.coerceIn(1, 3000)))
            }
            "status" -> respond(out, 200, JSON, statusJson().toString())
            "apk" -> {
                val file = File(context.applicationInfo.sourceDir)
                if (!file.exists()) return respond(out, 404, TEXT, "Not found")
                respond(out, 200, "application/vnd.android.package-archive", file.readBytes())
            }
            else -> respond(out, 404, TEXT, "Not found")
        }
    }

    /** Nové APK poslané po síti. Instalaci potvrdí divák na obrazovce. */
    private fun receiveApk(input: BufferedInputStream, contentLength: Int, out: OutputStream) {
        val dir = File(context.cacheDir, "ota").apply { mkdirs() }
        val file = File(dir, "pushed.apk")
        var received = 0L
        FileOutputStream(file).use { saved ->
            val buffer = ByteArray(64 * 1024)
            while (received < contentLength) {
                val want = minOf(buffer.size.toLong(), contentLength - received).toInt()
                val n = input.read(buffer, 0, want)
                if (n < 0) break
                saved.write(buffer, 0, n)
                received += n
            }
        }
        if (received != contentLength.toLong()) {
            file.delete()
            return respond(out, 400, TEXT, "Incomplete upload")
        }
        val result = try { ApkInstaller.startInstall(context, file) } catch (e: Exception) { OtaInstall.Failed(e.javaClass.simpleName) }
        VbLog.i("DiagServer", "OTA push ${file.length()} bytes: $result")
        fun answer(code: Int, body: JSONObject) = respond(out, code, JSON, body.toString())
        when (result) {
            OtaInstall.Started -> answer(200, JSONObject().put("ok", true).put("bytes", file.length()))
            OtaInstall.NeedsPermission -> answer(409, JSONObject().put("ok", false).put("error", "install permission not granted"))
            is OtaInstall.Failed -> answer(500, JSONObject().put("ok", false).put("error", result.message))
        }
    }

    private fun statusJson(): JSONObject = JSONObject().apply {
        put("app", "VBPlayer")
        put("version", runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?")
        put("android", Build.VERSION.RELEASE ?: "?")
        put("device", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        put("port", port)
        put("logDirectory", VbLog.directoryPath())
        put("logUrl", "/d/$token/logs")
        put("mcpUrl", "/d/$token/mcp")
        put("pushUrl", "/d/$token/update")
    }

    private fun handleMcp(out: OutputStream, body: String) {
        val request = try {
            JSONObject(body)
        } catch (_: JSONException) {
            return respond(out, 200, JSON, rpcError(null, -32700, "Parse error").toString())
        }
        val method = request.optString("method", "")
        val id = request.opt("id")
        val isNotification = id == null || id == JSONObject.NULL
        if (isNotification) return respondEmpty(out, 202)
        VbLog.i("DiagServer", "MCP $method")
        val response = when (method) {
            "initialize" -> {
                val clientVersion = request.optJSONObject("params")?.optString("protocolVersion").orEmpty()
                val version = clientVersion.ifBlank { "2025-03-26" }
                val result = JSONObject().apply {
                    put("protocolVersion", version)
                    put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                    put("serverInfo", JSONObject().put("name", "vbplayer-diagnostics").put("version", "0.1.0"))
                }
                rpcResult(id, result)
            }
            "ping" -> rpcResult(id, JSONObject())
            "tools/list" -> rpcResult(id, JSONObject().put("tools", toolsJson()))
            "tools/call" -> callTool(id, request.optJSONObject("params") ?: JSONObject())
            else -> rpcError(id, -32601, "Method not found")
        }
        respond(out, 200, JSON, response.toString())
    }

    private fun toolsJson(): JSONArray = JSONArray().apply {
        put(tool("get_logs", "Vrátí poslední řádky diagnostického logu aplikace.", JSONObject().apply {
            put("type", "object")
            put("properties", JSONObject().put("lines", JSONObject().apply {
                put("type", "integer"); put("minimum", 1); put("maximum", 3000)
                put("description", "Počet posledních řádků (výchozí 500)")
            }))
        }))
        put(tool("get_status", "Vrátí stav aplikace, zařízení, portu a adresáře logu.", JSONObject().put("type", "object").put("properties", JSONObject())))
        put(tool("clear_logs", "Smaže diagnostický log v zařízení.", JSONObject().put("type", "object").put("properties", JSONObject())))
    }

    private fun tool(name: String, description: String, schema: JSONObject): JSONObject = JSONObject().apply {
        put("name", name); put("description", description); put("inputSchema", schema)
    }

    private fun callTool(id: Any?, params: JSONObject): JSONObject {
        val name = params.optString("name")
        val args = params.optJSONObject("arguments") ?: JSONObject()
        return when (name) {
            "get_logs" -> {
                val lines = args.optInt("lines", 500).coerceIn(1, 3000)
                val text = VbLog.recent(lines).ifBlank { "(log je prázdný)" }
                toolResult(id, text)
            }
            "get_status" -> toolResult(id, statusJson().toString(2))
            "clear_logs" -> { VbLog.clear(); toolResult(id, "Log smazán.") }
            else -> rpcError(id, -32602, "Unknown tool: $name")
        }
    }

    private fun toolResult(id: Any?, text: String): JSONObject = rpcResult(id, JSONObject().apply {
        put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
        put("isError", false)
    })

    private fun rpcResult(id: Any?, result: JSONObject): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0"); put("id", id); put("result", result)
    }

    private fun rpcError(id: Any?, code: Int, message: String): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0"); put("id", id ?: JSONObject.NULL)
        put("error", JSONObject().put("code", code).put("message", message))
    }

    private fun readLine(input: BufferedInputStream): String? {
        val out = StringBuilder()
        while (out.length < 4096) {
            val b = input.read()
            if (b < 0) return if (out.isEmpty()) null else out.toString()
            if (b == '\n'.code) return out.toString().trimEnd('\r')
            out.append(b.toChar())
        }
        return out.toString()
    }

    private fun respondEmpty(out: OutputStream, code: Int) {
        val reason = if (code == 202) "Accepted" else "No Content"
        out.write("HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: String) = respond(out, code, type, body.toByteArray(Charsets.UTF_8))

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; 409 -> "Conflict"; 500 -> "Internal Server Error"; else -> "Error" }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    private companion object {
        const val TEXT = "text/plain; charset=utf-8"
        const val JSON = "application/json; charset=utf-8"
        const val MAX_PUSH_BYTES = 250L * 1024 * 1024
    }
}
