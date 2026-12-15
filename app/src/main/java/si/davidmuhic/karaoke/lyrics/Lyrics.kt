package si.davidmuhic.karaoke.lyrics

/** The song currently reported by the media session. */
data class Track(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
) {
    val durationSec: Int get() = ((durationMs + 500) / 1000).toInt()

    /** Identity used for caching and for detecting song changes. */
    val key: String get() = "$artist|$title|$durationSec"
}

/**
 * One timestamped lyric line, optionally with a romanized form
 * (e.g. Japanese in Latin letters) and an English translation.
 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val romanized: String = "",
    val translated: String = "",
)

/** Everything the overlay can display for the current song. */
sealed class Lyrics {
    object NothingPlaying : Lyrics()
    object Loading : Lyrics()
    object NotFound : Lyrics()
    object Instrumental : Lyrics()
    data class Synced(val lines: List<LyricLine>, val source: String) : Lyrics()
    data class Plain(val lines: List<String>, val source: String) : Lyrics()
    data class Error(val message: String) : Lyrics()
}
