package si.davidmuhic.karaoke.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONArray
import org.json.JSONObject
import si.davidmuhic.karaoke.Prefs
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Sends HTTP requests to the Karaoke Link app on the paired phone over Bluetooth,
 * which performs them with its mobile data. Used whenever the head unit has no internet.
 */
object PhoneLink {

    private const val REQUEST_TIMEOUT_SEC = 20L

    private lateinit var appContext: Context
    private val watchdog = Executors.newSingleThreadScheduledExecutor()

    private var socket: BluetoothSocket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private val prefs get() = Prefs(appContext)

    fun isConfigured(): Boolean = ::appContext.isInitialized && prefs.linkAddress.isNotBlank()

    /** True when a phone is chosen and the head unit has no working internet of its own. */
    fun shouldUse(): Boolean = isConfigured() && !hasInternet()

    private fun hasInternet(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Performs a request through the phone; returns (HTTP code, body). Retries once on a stale connection. */
    @Synchronized
    fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        form: List<Pair<String, String>> = emptyList(),
    ): Pair<Int, String> {
        val request = JSONObject()
            .put("method", method)
            .put("url", url)
            .put("headers", JSONObject(headers))
            .put("form", JSONArray(form.map { JSONArray(listOf(it.first, it.second)) }))
            .toString()

        var lastError: IOException? = null
        repeat(2) {
            try {
                connect()
                val response = JSONObject(roundTrip(request))
                val code = response.optInt("code", -1)
                if (code == -1) throw IOException("Phone could not fetch: ${response.optString("error")}")
                return code to response.optString("body")
            } catch (e: IOException) {
                lastError = e
                disconnect()
            }
        }
        throw lastError ?: IOException("Phone link failed")
    }

    /** Sends one request and waits for the answer; a watchdog closes the socket if the phone hangs. */
    private fun roundTrip(request: String): String {
        val s = socket ?: throw IOException("Not connected")
        val timeout = watchdog.schedule({ closeQuietly(s) }, REQUEST_TIMEOUT_SEC, TimeUnit.SECONDS)
        try {
            LinkProtocol.write(output!!, request)
            return LinkProtocol.read(input!!)
        } finally {
            timeout.cancel(false)
        }
    }

    @SuppressLint("MissingPermission")
    private fun connect() {
        if (socket?.isConnected == true) return
        val adapter: BluetoothAdapter = (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            ?: throw IOException("No Bluetooth on this device")
        if (!adapter.isEnabled) throw IOException("Bluetooth is off")
        try {
            val device = adapter.getRemoteDevice(prefs.linkAddress)
            val s = device.createRfcommSocketToServiceRecord(LinkProtocol.SERVICE_UUID)
            s.connect()
            socket = s
            input = DataInputStream(s.inputStream)
            output = DataOutputStream(s.outputStream)
        } catch (e: SecurityException) {
            throw IOException("Bluetooth permission missing", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("Invalid phone address", e)
        }
    }

    @Synchronized
    fun disconnect() {
        socket?.let { closeQuietly(it) }
        socket = null
        input = null
        output = null
    }

    private fun closeQuietly(s: BluetoothSocket) {
        try {
            s.close()
        } catch (_: IOException) {
        }
    }
}
