package si.davidmuhic.karaoke.lyrics

import si.davidmuhic.karaoke.link.PhoneLink
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Minimal blocking HTTP for the lyric sources; call only from a background thread.
 * Without internet on the head unit, requests go through the phone over Bluetooth ([PhoneLink]).
 */
object Http {

    private const val TIMEOUT_MS = 8_000

    fun get(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> =
        route({ PhoneLink.execute("GET", url, headers) }) { directGet(url, headers) }

    fun post(url: String, form: List<Pair<String, String>>, headers: Map<String, String> = emptyMap()): Pair<Int, String> =
        route({ PhoneLink.execute("POST", url, headers, form) }) { directPost(url, form, headers) }

    /** Uses the phone when offline; if a direct request fails and a phone is set up, tries the phone too. */
    private fun route(viaPhone: () -> Pair<Int, String>, direct: () -> Pair<Int, String>): Pair<Int, String> {
        if (PhoneLink.shouldUse()) return viaPhone()
        return try {
            direct()
        } catch (e: IOException) {
            if (PhoneLink.isConfigured()) viaPhone() else throw e
        }
    }

    private fun directGet(url: String, headers: Map<String, String>): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            headers.forEach { (name, value) -> conn.setRequestProperty(name, value) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return code to body
        } finally {
            conn.disconnect()
        }
    }

    /** POST of a URL-encoded form; [form] may repeat keys. */
    private fun directPost(url: String, form: List<Pair<String, String>>, headers: Map<String, String>): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            headers.forEach { (name, value) -> conn.setRequestProperty(name, value) }
            conn.outputStream.use { it.write(query(*form.toTypedArray()).toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return code to body
        } finally {
            conn.disconnect()
        }
    }

    fun query(vararg params: Pair<String, String>): String =
        params.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
}
