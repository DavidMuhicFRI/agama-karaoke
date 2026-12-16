package si.davidmuhic.karaokelink

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Performs the HTTP request the head unit asked for, over the phone's own internet.
 * Only lyric and translation services are allowed, so the link can't be used as a general proxy.
 */
object Fetcher {

    private val allowedHosts = setOf(
        "lrclib.net",
        "music.163.com",
        "clients5.google.com",
        "api-free.deepl.com",
        "api.deepl.com",
        // App updates (release metadata and APK downloads, which redirect to GitHub's file servers).
        "api.github.com",
        "github.com",
    )
    private const val TIMEOUT_MS = 10_000

    fun handle(request: JSONObject): JSONObject = try {
        val url = URL(request.getString("url"))
        require(url.protocol == "https") { "Only https is allowed" }
        require(url.host in allowedHosts) { "Host not allowed: ${url.host}" }
        val (code, bytes) = fetch(url, request)
        if (request.optBoolean("binary")) {
            JSONObject().put("code", code).put("bodyBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
        } else {
            JSONObject().put("code", code).put("body", String(bytes, Charsets.UTF_8))
        }
    } catch (e: Exception) {
        JSONObject().put("code", -1).put("error", e.toString())
    }

    private fun fetch(url: URL, request: JSONObject): Pair<Int, ByteArray> {
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = if (request.optBoolean("binary")) 60_000 else TIMEOUT_MS
            val headers = request.optJSONObject("headers")
            headers?.keys()?.forEach { name -> conn.setRequestProperty(name, headers.getString(name)) }

            if (request.optString("method") == "POST") {
                val form = request.optJSONArray("form")
                val encoded = (0 until (form?.length() ?: 0)).joinToString("&") { i ->
                    val pair = form!!.getJSONArray(i)
                    pair.getString(0) + "=" + URLEncoder.encode(pair.getString(1), "UTF-8")
                }
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                conn.outputStream.use { it.write(encoded.toByteArray()) }
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { it.readBytes() } ?: ByteArray(0)
            return code to body
        } finally {
            conn.disconnect()
        }
    }
}
