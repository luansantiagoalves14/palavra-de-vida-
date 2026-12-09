package br.com.palavradevida

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import java.io.Closeable
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class EmanuelState(
    val mode: EmanuelMode,
    val connected: Boolean,
    val checkingConnection: Boolean
)

class Emanuel(
    context: Context,
    onlineEndpoint: String? = null,
    private val onlineApiKey: String? = null
) : Closeable {

    private val app = context.applicationContext
    private val connectivity =
        app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val checking = AtomicBoolean(false)

    @Volatile
    private var configuredOnlineEndpoint: String? = onlineEndpoint

    @Volatile
    private var closed = false

    private var goodChecks = 0
    private var badChecks = 0

    var mode: EmanuelMode = EmanuelMode.OFFLINE
        private set

    var onModeChanged: ((EmanuelMode) -> Unit)? = null
    var onStateChanged: ((EmanuelState) -> Unit)? = null
    var onConnectionError: ((String) -> Unit)? = null

    private val monitor = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            requestConnectionCheck()
        }

        override fun onLost(network: Network) {
            mainHandler.post {
                goodChecks = 0
                badChecks = 0
                switchMode(EmanuelMode.OFFLINE)
                notifyState()
            }
        }

        override fun onCapabilitiesChanged(
            network: Network,
            capabilities: NetworkCapabilities
        ) {
            requestConnectionCheck()
        }
    }

    init {
        registerNetworkMonitor()
        requestConnectionCheck()
    }

    private fun registerNetworkMonitor() {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        try {
            connectivity.registerNetworkCallback(request, monitor)
        } catch (_: Exception) {
            reportError("Não foi possível monitorar a conexão.")
        }
    }

    fun requestConnectionCheck() {
        if (closed || !checking.compareAndSet(false, true)) return
        try {
            executor.execute {
                val result = try {
                    testInternet()
                } catch (_: Exception) {
                    false
                }
                mainHandler.post {
                    checking.set(false)
                    if (!closed) processConnectionResult(result)
                }
            }
        } catch (_: Exception) {
            checking.set(false)
        }
    }

    private fun testInternet(): Boolean {
        val network = connectivity.activeNetwork ?: return false
        val capabilities =
            connectivity.getNetworkCapabilities(network) ?: return false
        if (!capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED
            )
        ) return false

        val endpoint = configuredOnlineEndpoint ?: return true
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            connection.requestMethod = "HEAD"
            connection.setRequestProperty("Cache-Control", "no-cache")
            connection.connect()
            connection.responseCode in 200..399
        } finally {
            connection.disconnect()
        }
    }

    private fun processConnectionResult(success: Boolean) {
        if (closed) return
        if (success) {
            goodChecks++
            badChecks = 0
            if (goodChecks >= 2) switchMode(EmanuelMode.ONLINE)
        } else {
            badChecks++
            goodChecks = 0
            switchMode(EmanuelMode.OFFLINE)
        }
        notifyState()
        scheduleNextCheck()
    }

    private fun scheduleNextCheck() {
        if (closed) return
        mainHandler.postDelayed({ requestConnectionCheck() }, 10_000)
    }

    private fun switchMode(newMode: EmanuelMode) {
        if (closed || mode == newMode) return
        mode = newMode
        onModeChanged?.invoke(newMode)
        notifyState()
    }

    private fun notifyState() {
        if (closed) return
        val network = connectivity.activeNetwork
        val capabilities =
            network?.let { connectivity.getNetworkCapabilities(it) }
        val connected = capabilities?.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_VALIDATED
        ) == true
        onStateChanged?.invoke(
            EmanuelState(mode, connected, checking.get())
        )
    }

    fun isOnline(): Boolean = mode == EmanuelMode.ONLINE
    fun isOffline(): Boolean = mode == EmanuelMode.OFFLINE

    fun setOnlineEndpoint(endpoint: String) {
        require(endpoint.startsWith("https://", ignoreCase = true)) {
            "O endereço do servidor precisa usar HTTPS."
        }
        configuredOnlineEndpoint = endpoint
        goodChecks = 0
        badChecks = 0
        requestConnectionCheck()
    }

    private fun reportError(message: String) {
        mainHandler.post {
            if (!closed) onConnectionError?.invoke(message)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        mainHandler.removeCallbacksAndMessages(null)
        try {
            connectivity.unregisterNetworkCallback(monitor)
        } catch (_: Exception) {
        }
        executor.shutdownNow()
        onModeChanged = null
        onStateChanged = null
        onConnectionError = null
    }
}
