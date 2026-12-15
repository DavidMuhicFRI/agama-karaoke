package si.davidmuhic.karaoke.lyrics

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Result of translating a song's lines; [lines] is empty when the song is already in the target language. */
data class Translation(val lines: List<String>, val sourceLanguage: String, val provider: String)

/** Machine translation of lyric lines into English. Blocking; call from a background thread. */
interface Translator {
    /** Returns one translated line per input line, in order. Throws on network errors. */
    fun translate(lines: List<String>): Translation
}

/** Google Translate's free endpoint used by its Chrome extension: no key needed, but unofficial. */
class GoogleTranslator : Translator {

    override fun translate(lines: List<String>): Translation {
        val translated = mutableListOf<String>()
        var language = ""
        for (chunk in chunks(lines)) {
            val url = "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=en&" +
                Http.query("q" to chunk.joinToString("\n"))
            val (code, body) = Http.get(url, mapOf("User-Agent" to USER_AGENT))
            if (code != 200) throw IOException("Google Translate returned $code")
            // Response: [["translated text", "detected language"]]
            val first = JSONArray(body).get(0)
            val text = if (first is JSONArray) first.optString(0) else first.toString()
            if (language.isEmpty() && first is JSONArray) language = first.optString(1)
            val parts = text.split("\n").map { it.trim() }
            // Google keeps line breaks almost always; a misaligned translation is worse than none.
            if (parts.size != chunk.size) throw IOException("Google Translate changed the line count")
            translated += parts
        }
        if (language.startsWith("en")) return Translation(emptyList(), language, NAME)
        return Translation(translated, language, NAME)
    }

    /** Splits lines into groups that keep the request URL comfortably short. */
    private fun chunks(lines: List<String>): List<List<String>> {
        val result = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        var size = 0
        for (line in lines) {
            val encoded = Http.query("q" to line).length
            if (current.isNotEmpty() && size + encoded > MAX_ENCODED_CHARS) {
                result += current
                current = mutableListOf()
                size = 0
            }
            current += line
            size += encoded
        }
        if (current.isNotEmpty()) result += current
        return result
    }

    private companion object {
        const val NAME = "Google Translate"
        const val MAX_ENCODED_CHARS = 6_000
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    }
}

/** DeepL's official API; better quality. Free keys (ending in ":fx") use the free endpoint. */
class DeepLTranslator(private val key: String) : Translator {

    override fun translate(lines: List<String>): Translation {
        val host = if (key.endsWith(":fx")) "api-free.deepl.com" else "api.deepl.com"
        val items = mutableListOf<JSONObject>()
        // DeepL accepts at most 50 texts per request.
        for (chunk in lines.chunked(50)) {
            val form = chunk.map { "text" to it } + ("target_lang" to "EN-US")
            val (code, body) = Http.post(
                "https://$host/v2/translate",
                form,
                mapOf("Authorization" to "DeepL-Auth-Key $key"),
            )
            if (code != 200) throw IOException("DeepL returned $code")
            val results = JSONObject(body).getJSONArray("translations")
            for (i in 0 until results.length()) items += results.getJSONObject(i)
        }
        // Lines are detected one by one; the song's language is the most common one.
        val language = items.groupingBy { it.optString("detected_source_language").lowercase() }
            .eachCount().maxByOrNull { it.value }?.key.orEmpty()
        if (language == "en") return Translation(emptyList(), language, NAME)
        val translated = items.map { it.optString("text").trim() }
        return Translation(translated, language, NAME)
    }

    private companion object {
        const val NAME = "DeepL"
    }
}
