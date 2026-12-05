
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

enum class EmanuelMode {
    ONLINE,
    OFFLINE
}

data class EmanuelMessage(
    val role: String,
    val content: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class EmanuelState(
    val mode: EmanuelMode,
    val connected: Boolean,
    val checkingConnection: Boolean
)

class Emanuel(
    context: Context,
    private val onlineEndpoint: String? = null,
    private val onlineApiKey: String? = null
) : Closeable {

    private val app = context.applicationContext
    private val connectivity =
        app.getSystemService(Context.CONNECTIVITY_SERVICE)
                as ConnectivityManager

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val checking = AtomicBoolean(false)

    private var lastProbe = 0L
    private var goodChecks = 0
    private var badChecks = 0
    private var closed = false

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
            goodChecks = 0
            badChecks = 0
            switchMode(EmanuelMode.OFFLINE)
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
            .addCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET
            )
            .build()

        try {
            connectivity.registerNetworkCallback(request, monitor)
        } catch (e: Exception) {
            reportError("Não foi possível monitorar a conexão.")
        }
    }

    fun requestConnectionCheck() {
        if (closed || !checking.compareAndSet(false, true)) return

        executor.execute {
            try {
                val result = testInternet()

                mainHandler.post {
                    checking.set(false)
                    processConnectionResult(result)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    checking.set(false)
                    processConnectionResult(false)
                }
            }
        }
    }

    private fun testInternet(): Boolean {
        val network = connectivity.activeNetwork ?: return false
        val capabilities =
            connectivity.getNetworkCapabilities(network) ?: return false

        val validated = capabilities.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_VALIDATED
        )

        if (!validated) return false

        val endpoint = onlineEndpoint ?: return true

        return try {
            val connection = URL(endpoint).openConnection()
                    as HttpURLConnection

            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            connection.requestMethod = "HEAD"
            connection.setRequestProperty(
                "Cache-Control",
                "no-cache"
            )

            connection.connect()

            val success = connection.responseCode in 200..399
            connection.disconnect()
            success
        } catch (e: Exception) {
            false
        }
    }

    private fun processConnectionResult(success: Boolean) {
        if (closed) return

        if (success) {
            goodChecks++
            badChecks = 0

            if (goodChecks >= 2) {
                switchMode(EmanuelMode.ONLINE)
            }
        } else {
            badChecks++
            goodChecks = 0

            if (badChecks >= 1) {
                switchMode(EmanuelMode.OFFLINE)
            }
        }

        notifyState()
        scheduleNextCheck()
    }

    private fun scheduleNextCheck() {
        mainHandler.postDelayed({
            requestConnectionCheck()
        }, 10000)
    }

    private fun switchMode(newMode: EmanuelMode) {
        if (closed || mode == newMode) return

        mode = newMode

        mainHandler.post {
            onModeChanged?.invoke(newMode)
            notifyState()
        }
    }

    private fun notifyState() {
        val network = connectivity.activeNetwork
        val capabilities =
            network?.let { connectivity.getNetworkCapabilities(it) }

        val connected = capabilities?.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_VALIDATED
        ) == true

        onStateChanged?.invoke(
            EmanuelState(
                mode = mode,
                connected = connected,
                checkingConnection = checking.get()
            )
        )
    }

    fun getMode(): EmanuelMode = mode

    fun isOnline(): Boolean = mode == EmanuelMode.ONLINE

    fun isOffline(): Boolean = mode == EmanuelMode.OFFLINE

    fun setOnlineEndpoint(endpoint: String) {
        require(endpoint.startsWith("https://")) {
            "O endereço do servidor precisa usar HTTPS."
        }
        requestConnectionCheck()
    }

    private fun reportError(message: String) {
        mainHandler.post {
            onConnectionError?.invoke(message)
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
