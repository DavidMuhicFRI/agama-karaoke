package si.davidmuhic.karaoke.link

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID

/**
 * Wire format shared with the Karaoke Link phone app (keep in sync with
 * phone/src/main/java/si/davidmuhic/karaokelink/LinkProtocol.kt).
 *
 * Each message is one JSON object, sent as a 4-byte big-endian length followed by UTF-8 bytes.
 * Request:  {"method": "GET"|"POST", "url": "...", "headers": {..}, "form": [["k","v"], ..], "binary": false}
 * Response: {"code": 200, "body": "..."} — or "bodyBase64" instead of "body" when binary — or {"code": -1, "error": "..."}
 */
object LinkProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("8f0e2a6c-4b1d-4c3e-9a57-6d2f1b9c7e41")

    /** Unencrypted fallback channel for head units whose Bluetooth refuses secure connections. */
    val INSECURE_SERVICE_UUID: UUID = UUID.fromString("8f0e2a6c-4b1d-4c3e-9a57-6d2f1b9c7e42")
    const val SERVICE_NAME = "KaraokeLink"
    private const val MAX_FRAME_BYTES = 8 * 1024 * 1024

    fun write(out: DataOutputStream, message: String) {
        val bytes = message.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    fun read(input: DataInputStream): String {
        val size = input.readInt()
        if (size < 0 || size > MAX_FRAME_BYTES) throw IOException("Bad frame size $size")
        val bytes = ByteArray(size)
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }
}
