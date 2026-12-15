package si.davidmuhic.karaokelink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Restarts the link after the phone reboots, if it was enabled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!MainActivity.enabled(context)) return
        try {
            LinkService.start(context)
        } catch (e: Exception) {
            Log.w("BootReceiver", "Could not start link", e)
        }
    }
}
