package si.davidmuhic.karaokelink

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * Listens for the head unit over Bluetooth and answers its lyric requests using the
 * phone's mobile data. Runs as a foreground service so Android doesn't stop it.
 */
class LinkService : Service() {

    private val serverSockets = java.util.concurrent.ConcurrentHashMap<Boolean, BluetoothServerSocket>()
    @Volatile private var stopping = false
    private val handler = Handler(Looper.getMainLooper())
    private val updateCheck = object : Runnable {
        override fun run() {
            Thread {
                Updater(this@LinkService, "karaoke-link.apk", Net::getText, Net::getBytes)
                    .notifyIfUpdateAvailable("Karaoke Link", R.drawable.ic_notification, Intent(this@LinkService, MainActivity::class.java))
            }.start()
            handler.postDelayed(this, Updater.CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startInForeground()
        running = true
        stopping = false
        // Secure (encrypted) and insecure listeners: some head units can only open the latter.
        Thread({ acceptLoop(insecure = false) }, "link-accept").start()
        Thread({ acceptLoop(insecure = true) }, "link-accept-insecure").start()
        handler.postDelayed(updateCheck, 60_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        running = false
        handler.removeCallbacks(updateCheck)
        status = "Stopped"
        serverSockets.values.forEach {
            try {
                it.close()
            } catch (_: IOException) {
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Accepts head unit connections; retries if Bluetooth is off or the socket breaks. */
    @SuppressLint("MissingPermission")
    private fun acceptLoop(insecure: Boolean) {
        while (!stopping) {
            try {
                val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
                if (adapter == null || !adapter.isEnabled) {
                    status = "Waiting for Bluetooth to be turned on"
                    Thread.sleep(RETRY_MS)
                    continue
                }
                val server = if (insecure) {
                    adapter.listenUsingInsecureRfcommWithServiceRecord(LinkProtocol.SERVICE_NAME, LinkProtocol.INSECURE_SERVICE_UUID)
                } else {
                    adapter.listenUsingRfcommWithServiceRecord(LinkProtocol.SERVICE_NAME, LinkProtocol.SERVICE_UUID)
                }
                serverSockets[insecure] = server
                if (connectedTo == null) status = "Ready — waiting for the car"
                while (!stopping) {
                    val socket = server.accept()
                    Thread({ serve(socket) }, "link-client").start()
                }
            } catch (e: SecurityException) {
                status = "Bluetooth permission missing — open the app"
                sleepQuietly()
            } catch (e: Exception) {
                if (!stopping) {
                    Log.w(TAG, "Accept loop error", e)
                    status = "Restarting: ${e.message}"
                    sleepQuietly()
                }
            } finally {
                try {
                    serverSockets.remove(insecure)?.close()
                } catch (_: IOException) {
                }
            }
        }
    }

    /** Answers requests from one connected head unit until it disconnects. */
    @SuppressLint("MissingPermission")
    private fun serve(socket: BluetoothSocket) {
        val name = try {
            socket.remoteDevice.name ?: socket.remoteDevice.address
        } catch (_: SecurityException) {
            "car"
        }
        connectedTo = name
        status = "Connected to $name"
        try {
            val input = DataInputStream(socket.inputStream)
            val output = DataOutputStream(socket.outputStream)
            while (!stopping) {
                val request = JSONObject(LinkProtocol.read(input))
                val response = Fetcher.handle(request)
                LinkProtocol.write(output, response.toString())
                requestsServed++
                lastRequest = request.optString("url").substringAfter("://").substringBefore("/")
            }
        } catch (e: IOException) {
            // Head unit disconnected (car turned off, out of range…) — normal.
        } finally {
            try {
                socket.close()
            } catch (_: IOException) {
            }
            if (connectedTo == name) connectedTo = null
            if (!stopping) status = "Ready — waiting for the car"
        }
    }

    private fun sleepQuietly() {
        try {
            Thread.sleep(RETRY_MS)
        } catch (_: InterruptedException) {
        }
    }

    private fun startInForeground() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Karaoke Link", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Karaoke Link")
            .setContentText("Sharing lyrics with the car over Bluetooth")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        const val ACTION_STOP = "si.davidmuhic.karaokelink.STOP"
        private const val TAG = "LinkService"
        private const val CHANNEL_ID = "link"
        private const val NOTIFICATION_ID = 1
        private const val RETRY_MS = 5_000L

        // Shown on the main screen.
        @Volatile var running = false
            private set
        @Volatile var status = "Stopped"
        @Volatile var connectedTo: String? = null
        @Volatile var requestsServed = 0
        @Volatile var lastRequest = ""

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, LinkService::class.java))

        fun stop(context: Context) =
            context.startService(Intent(context, LinkService::class.java).setAction(ACTION_STOP))
    }
}
