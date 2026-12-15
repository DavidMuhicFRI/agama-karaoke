package si.davidmuhic.karaoke.lyrics

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import si.davidmuhic.karaoke.Prefs
import si.davidmuhic.karaoke.link.PhoneLink
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Finds lyrics by asking each source in turn (LRCLIB first, then NetEase), adds an English
 * translation for foreign songs, and caches everything on disk so songs heard before work offline.
 */
class LyricsRepository(context: Context) {

    private val prefs = Prefs(context)

    init {
        PhoneLink.init(context)
    }

    private val sources: List<LyricSource> = listOf(LrclibSource(), NetEaseSource())
    private val cacheDir = File(context.filesDir, "lyrics").apply { mkdirs() }
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /**
     * Loads lyrics on a background thread and delivers them on the main thread.
     * For foreign songs the callback fires a second time once the translation is ready.
     */
    fun load(track: Track, callback: (Lyrics) -> Unit) {
        executor.execute {
            val file = cacheFile(track)
            val json = try {
                resolve(track, file)
            } catch (e: Exception) {
                Log.w(TAG, "Lyrics lookup failed for ${track.key}", e)
                main.post { callback(Lyrics.Error(if (PhoneLink.isConfigured()) "No internet — is Karaoke Link running on the phone?" else "No connection — lyrics will load once online")) }
                return@execute
            }
            // Build results here: json is still being modified on this thread.
            val untranslated = toLyrics(json)
            main.post { callback(untranslated) }
            if (addTranslation(json)) {
                file.writeText(json.toString())
                val translated = toLyrics(json)
                main.post { callback(translated) }
            }
        }
    }

    fun shutdown() {
        executor.shutdownNow()
        PhoneLink.disconnect()
    }

    private fun cacheFile(track: Track) = File(cacheDir, sha1(track.key) + ".json")

    private fun resolve(track: Track, file: File): JSONObject {
        if (file.exists()) {
            val cached = JSONObject(file.readText())
            if (!isStaleMiss(cached)) return cached
        }
        val fetched = toJson(fetch(track))
        file.writeText(fetched.toString())
        return fetched
    }

    /**
     * Translates the synced lines once per song (English songs are just marked as such).
     * Returns true if [json] changed. Failures are silent: lyrics still show untranslated.
     */
    private fun addTranslation(json: JSONObject): Boolean {
        if (!prefs.showTranslation || json.has("trLang") || !json.optBoolean("found")) return false
        val texts = LrcParser.parse(json.optString("synced")).map { it.text }.filter { it.isNotBlank() }.distinct()
        if (texts.isEmpty()) return false

        val translators = buildList {
            prefs.deeplKey.takeIf { it.isNotBlank() }?.let { add(DeepLTranslator(it)) }
            add(GoogleTranslator())
        }
        for (translator in translators) {
            val result = try {
                translator.translate(texts)
            } catch (e: Exception) {
                Log.w(TAG, "Translation failed with ${translator.javaClass.simpleName}", e)
                continue
            }
            json.put("trLang", result.sourceLanguage).put("trProvider", result.provider)
            if (result.lines.isNotEmpty()) {
                val map = JSONObject()
                texts.forEachIndexed { i, text -> map.put(text, result.lines[i]) }
                json.put("tr", map)
            }
            return true
        }
        return false
    }

    /**
     * Returns the first synced (or instrumental) result; plain-text lyrics are kept only
     * as a last resort. Throws if nothing was found and a source failed, so offline misses aren't cached.
     */
    private fun fetch(track: Track): FoundLyrics? {
        val variants = queryVariants(track)
        var fallback: FoundLyrics? = null
        var failure: Exception? = null
        for (source in sources) {
            val found = (
                try {
                    source.find(track, variants)
                } catch (e: Exception) {
                    Log.w(TAG, "${source.name} failed for ${track.key}", e)
                    failure = e
                    null
                }
                ) ?: continue
            if (found.hasSynced || found.instrumental) return found
            if (fallback == null && found.plain.isNotBlank()) fallback = found
        }
        if (fallback == null) failure?.let { throw it }
        return fallback
    }

    /** Misses are retried after a while, and immediately after a new source is added. */
    private fun isStaleMiss(cached: JSONObject): Boolean =
        !cached.optBoolean("found") && (
            cached.optInt("v") < CACHE_VERSION ||
                System.currentTimeMillis() - cached.optLong("ts") > MISS_RETRY_MS
            )

    private fun toJson(found: FoundLyrics?): JSONObject {
        val json = JSONObject().put("v", CACHE_VERSION).put("ts", System.currentTimeMillis())
        if (found == null) return json.put("found", false)
        return json.put("found", true)
            .put("source", found.source)
            .put("instrumental", found.instrumental)
            .put("synced", found.synced)
            .put("plain", found.plain)
            .put("roma", found.romanized)
    }

    private fun toLyrics(o: JSONObject): Lyrics {
        if (!o.optBoolean("found")) return Lyrics.NotFound
        if (o.optBoolean("instrumental")) return Lyrics.Instrumental
        val source = o.optString("source", "LRCLIB")
        val synced = LrcParser.parse(o.optString("synced"))
        if (synced.isNotEmpty()) {
            val romanized = LrcParser.parse(o.optString("roma")).associate { it.timeMs to it.text }
            val translations = o.optJSONObject("tr")
            val lines = synced.map { line ->
                line.copy(
                    romanized = romanized[line.timeMs].orEmpty(),
                    translated = translations?.optString(line.text).orEmpty(),
                )
            }
            val credit = o.optString("trProvider").takeIf { translations != null }
            return Lyrics.Synced(lines, if (credit != null) "$source · translated by $credit" else source)
        }
        val plain = o.optString("plain")
        if (plain.isNotBlank()) return Lyrics.Plain(plain.lines(), source)
        return Lyrics.NotFound
    }

    companion object {
        private const val TAG = "LyricsRepository"
        private const val CACHE_VERSION = 2
        private const val MISS_RETRY_MS = 7L * 24 * 60 * 60 * 1000

        private val bracketNoise = Regex(
            """\s*[(\[][^)\]]*\b(feat|ft|with|remaster|remastered|live|version|edit|mix|mono|stereo|bonus)\b[^)\]]*[)\]]""",
            RegexOption.IGNORE_CASE,
        )
        private val dashNoise = Regex(
            """\s+-\s+.*\b(remaster|remastered|live|version|edit|mix|mono|stereo|single|radio)\b.*$""",
            RegexOption.IGNORE_CASE,
        )
        private val artistSeparators = Regex("""\s*(,|&| feat\.? | ft\.? | x )\s*""", RegexOption.IGNORE_CASE)

        /** Spotify titles like "Song - Remastered 2011" often miss; try cleaned-up forms too. */
        fun queryVariants(track: Track): List<Pair<String, String>> {
            val artists = linkedSetOf(track.artist, track.artist.split(artistSeparators).first())
            val titles = linkedSetOf(track.title, track.title.replace(bracketNoise, "").replace(dashNoise, "").trim())
            return artists.flatMap { a -> titles.map { t -> a.trim() to t.trim() } }
                .filter { it.first.isNotBlank() && it.second.isNotBlank() }
                .distinct()
        }

        private fun sha1(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}
