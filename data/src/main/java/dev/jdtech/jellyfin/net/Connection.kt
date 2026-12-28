package dev.jdtech.jellyfin.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Whether the phone is on a network, as Android tells: Wi-Fi, mobile data or a cable. Not whether
 * that reaches the internet, as a server at home answers on a Wi-Fi without it too.
 *
 * A VPN such as Tailscale's stays up with Wi-Fi and mobile data off, and is then still the network
 * Android gives the app. So it takes one of the phone's own networks under it to be connected.
 */
class Connection(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val networks = MutableStateFlow(networksNow())
    private val _changes = MutableStateFlow(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        manager.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    now(networks.value.copy(used = network.networkHandle))
                }

                override fun onLost(network: Network) {
                    now(networks.value.copy(used = null))
                }
            }
        )
        // Every network but a VPN, which a request leaves out unless it's asked for
        manager.registerNetworkCallback(
            NetworkRequest.Builder().build(),
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities,
                ) {
                    val own = networks.value.own
                    val handle = network.networkHandle
                    now(
                        networks.value.copy(
                            own = if (capabilities.goesOut) own + handle else own - handle
                        )
                    )
                }

                override fun onLost(network: Network) {
                    now(networks.value.let { it.copy(own = it.own - network.networkHandle) })
                }
            },
        )
    }

    val isConnected: Boolean
        get() = networks.value.connected

    /** [isConnected] as it changes, without the gap while it goes from one network to another. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val connected: Flow<Boolean> = flow {
        emit(isConnected)
        emitAll(
            networks
                .map { it.connected }
                .distinctUntilChanged()
                .mapLatest { isOn ->
                    if (!isOn) delay(GAP_MS)
                    isOn
                }
        )
    }
        .distinctUntilChanged()

    /**
     * Goes up each time the phone gets on a network, or on another one. For asking again what
     * couldn't be reached before.
     */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /**
     * Whether the server at [url] answers at all, known within [ANSWER_MS]: a request to one that's
     * away waits a lot longer before it gives up. It only connects, so a server that takes its time
     * over a page still answers. True without an address to try, as the request then says so itself.
     */
    suspend fun reaches(url: String?): Boolean {
        val address = url?.toHttpUrlOrNull() ?: return true
        val answer = CompletableDeferred<Boolean>()
        // Not waited for once the time is up, as looking up a name can't be cut short
        scope.launch {
            val hosts =
                try {
                    InetAddress.getAllByName(address.host).toList()
                } catch (_: IOException) {
                    emptyList()
                }
            hosts
                .map { host ->
                    launch { if (answers(host, address.port)) answer.complete(true) }
                }
                .joinAll()
            answer.complete(false)
        }
        return withTimeoutOrNull(ANSWER_MS) { answer.await() } ?: false
    }

    private fun answers(host: InetAddress, port: Int): Boolean =
        try {
            Socket().use { it.connect(InetSocketAddress(host, port), ANSWER_MS.toInt()) }
            true
        } catch (_: IOException) {
            false
        }

    // Both callbacks come on the same thread, one at a time
    private fun now(next: Networks) {
        val before = networks.value
        networks.value = next
        val another = next.used != before.used || (next.own - before.own).isNotEmpty()
        if (next.connected && (!before.connected || another)) _changes.value++
    }

    // What there is to begin with, which the callbacks only tell a moment later
    @Suppress("DEPRECATION")
    private fun networksNow() =
        Networks(
            used = manager.activeNetwork?.networkHandle,
            own =
                manager.allNetworks
                    .filter { network ->
                        manager.getNetworkCapabilities(network)?.let { !it.isVpn && it.goesOut } ==
                            true
                    }
                    .map { it.networkHandle }
                    .toSet(),
        )

    /** Networks by Android's number for each. */
    private data class Networks(
        /** The one the app's traffic goes over, which can be a VPN. */
        val used: Long?,
        /** Those of the phone itself. */
        val own: Set<Long>,
    ) {
        val connected: Boolean
            get() = used != null && own.isNotEmpty()
    }

    private companion object {
        const val GAP_MS = 1_500L

        // Long enough for a VPN that has to find its way again first
        const val ANSWER_MS = 4_000L

        val NetworkCapabilities.isVpn: Boolean
            get() = !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)

        // Mobile data is also there for calls alone, which goes nowhere else
        val NetworkCapabilities.goesOut: Boolean
            get() =
                hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
