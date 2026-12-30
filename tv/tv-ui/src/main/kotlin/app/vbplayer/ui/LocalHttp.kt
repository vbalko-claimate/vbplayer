package app.vbplayer.ui

import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket

// Společné pro oba malé servery na místní síti: diagnostiku a zálohu.

internal const val HTTP_TEXT = "text/plain; charset=utf-8"
internal const val HTTP_JSON = "application/json; charset=utf-8"

internal fun bindLocal(ports: IntRange): ServerSocket? {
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

internal fun localIpv4(): String? = try {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }
        ?.hostAddress
} catch (_: Exception) { null }

internal fun readHttpLine(input: BufferedInputStream): String? {
    val out = StringBuilder()
    while (out.length < 4096) {
        val b = input.read()
        if (b < 0) return if (out.isEmpty()) null else out.toString()
        if (b == '\n'.code) return out.toString().trimEnd('\r')
        out.append(b.toChar())
    }
    return out.toString()
}

internal fun respond(out: OutputStream, code: Int, type: String, body: String) = respond(out, code, type, body.toByteArray(Charsets.UTF_8))

/** [header] = celé řádky navíc včetně konce řádku. */
internal fun respond(out: OutputStream, code: Int, type: String, body: ByteArray, header: String = "") {
    val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; 409 -> "Conflict"; 500 -> "Internal Server Error"; else -> "Error" }
    val head = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\n${header}Connection: close\r\n\r\n"
    out.write(head.toByteArray(Charsets.US_ASCII))
    out.write(body)
    out.flush()
}
