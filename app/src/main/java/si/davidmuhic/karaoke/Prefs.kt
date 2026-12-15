package si.davidmuhic.karaoke

import android.content.Context

/** User settings, edited on the setup screen. */
class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("karaoke", Context.MODE_PRIVATE)

    /** Hide lyrics while the car is moving. */
    var speedGate: Boolean
        get() = sp.getBoolean("speed_gate", false)
        set(value) = sp.edit().putBoolean("speed_gate", value).apply()

    /** Pop the lyrics up automatically whenever the car stops with music playing. */
    var autoShow: Boolean
        get() = sp.getBoolean("auto_show", false)
        set(value) = sp.edit().putBoolean("auto_show", value).apply()

    /** Start the background service when the head unit boots. */
    var autoStart: Boolean
        get() = sp.getBoolean("auto_start", true)
        set(value) = sp.edit().putBoolean("auto_start", value).apply()

    /** Lyric text size multiplier. */
    var fontScale: Float
        get() = sp.getFloat("font_scale", 1f)
        set(value) = sp.edit().putFloat("font_scale", value).apply()

    /** Show an English translation under foreign-language lines. */
    var showTranslation: Boolean
        get() = sp.getBoolean("show_translation", true)
        set(value) = sp.edit().putBoolean("show_translation", value).apply()

    /** Show romanized lyrics (e.g. Japanese in Latin letters) when the source has them. */
    var showRomanized: Boolean
        get() = sp.getBoolean("show_romanized", true)
        set(value) = sp.edit().putBoolean("show_romanized", value).apply()

    /** Optional DeepL API key; when set, DeepL translates instead of Google. */
    var deeplKey: String
        get() = sp.getString("deepl_key", "").orEmpty()
        set(value) = sp.edit().putString("deepl_key", value.trim()).apply()

    /** Bluetooth address of the phone running Karaoke Link; empty when not set up. */
    var linkAddress: String
        get() = sp.getString("link_address", "").orEmpty()
        set(value) = sp.edit().putString("link_address", value).apply()

    var linkName: String
        get() = sp.getString("link_name", "").orEmpty()
        set(value) = sp.edit().putString("link_name", value).apply()
}
