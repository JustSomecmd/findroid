package dev.jdtech.jellyfin.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest

/**
 * Whether the phone is on a network, as Android tells: Wi-Fi, mobile data, a cable or a VPN. Not
 * whether that reaches the internet, as a server at home answers on a Wi-Fi without it too.
 */
class Connection(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val on = MutableStateFlow(manager.activeNetwork != null)
    private val _lastNetwork = MutableStateFlow(manager.activeNetwork?.networkHandle ?: 0L)

    init {
        manager.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    on.value = true
                    _lastNetwork.value = network.networkHandle
                }

                override fun onLost(network: Network) {
                    on.value = false
                }
            }
        )
    }

    val isConnected: Boolean
        get() = on.value

    /** [isConnected] as it changes, without the gap while it goes from one network to another. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val connected: Flow<Boolean> =
        flow {
                emit(isConnected)
                emitAll(
                    on.mapLatest { isOn ->
                        if (!isOn) delay(GAP_MS)
                        isOn
                    }
                )
            }
            .distinctUntilChanged()

    /**
     * The network it's on, or was on last, by Android's number for it: another one each time it
     * connects. For asking again what couldn't be reached before.
     */
    val lastNetwork: StateFlow<Long> = _lastNetwork.asStateFlow()

    private companion object {
        const val GAP_MS = 1_500L
    }
}
