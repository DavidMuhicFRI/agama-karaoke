package si.davidmuhic.karaokelink

import java.net.HttpURLConnection
import java.net.URL

/** Plain HTTP GET over the phone's own internet, used by the updater. Blocking. */
object Net {

    fun getText(url: String, headers: Map<String, String>): Pair<Int, String> {
        val (code, bytes) = getBytes(url, headers)
        return code to String(bytes, Charsets.UTF_8)
    }

    fun getBytes(url: String, headers: Map<String, String>): Pair<Int, ByteArray> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            headers.forEach { (name, value) -> conn.setRequestProperty(name, value) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to (stream?.use { it.readBytes() } ?: ByteArray(0))
        } finally {
            conn.disconnect()
        }
    }
}
