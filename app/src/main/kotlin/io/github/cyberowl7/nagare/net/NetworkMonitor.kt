package io.github.cyberowl7.nagare.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.model.NetworkIds
import io.github.cyberowl7.nagare.core.model.NetworkKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

/** The network Android routes traffic over, as Nagare tells networks apart (see [NetworkIds]). */
data class CurrentNetwork(
    val id: String,
    val kind: NetworkKind,
    val autoName: String,
    val metered: Boolean,
    /** Android's rough estimate of the link's speed, bytes per second (null = none). */
    val systemDownBytesPerSec: Long?,
    val systemUpBytesPerSec: Long?,
    /** The device's own addresses on it; empty until Android reports them. */
    val addresses: Set<String>,
)

/** Follows the default network with no permission beyond network state: no location, no phone state. */
@Singleton
class NetworkMonitor @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val _current = MutableStateFlow<CurrentNetwork?>(null)
    val current: StateFlow<CurrentNetwork?> = _current.asStateFlow()

    private var started = false
    private var network: Network? = null
    private var caps: NetworkCapabilities? = null
    private var link: LinkProperties? = null

    @Synchronized
    fun start() {
        if (started) return
        started = true
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
                    update(network) { caps = networkCapabilities }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                    update(network) { link = linkProperties }

                override fun onLost(network: Network) {
                    synchronized(this@NetworkMonitor) {
                        if (network == this@NetworkMonitor.network) {
                            this@NetworkMonitor.network = null
                            caps = null
                            link = null
                            _current.value = null
                        }
                    }
                }
            })
        }
    }

    private fun update(network: Network, change: () -> Unit) {
        synchronized(this) {
            if (network != this.network) {
                // Another network became the default: what was known belongs to the old one.
                this.network = network
                caps = null
                link = null
            }
            change()
            val c = caps ?: return
            describe(c, link)?.let { _current.value = it }
        }
    }

    private fun describe(c: NetworkCapabilities, lp: LinkProperties?): CurrentNetwork? {
        val kind = when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> NetworkKind.VPN
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkKind.WIFI
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.MOBILE
            c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkKind.ETHERNET
            else -> NetworkKind.OTHER
        }
        val (id, detail) = if (kind == NetworkKind.MOBILE) {
            val tm = telephony()
            NetworkIds.mobile(tm?.networkOperator) to tm?.networkOperatorName
        } else {
            // The router's details arrive with the link properties, a moment after the capabilities.
            lp ?: return null
            val gateway = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
            val subnet = lp.linkAddresses.firstOrNull { it.address is Inet4Address }?.let(::subnetOf)
            val dns = lp.dnsServers.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
            val domains = lp.domains?.takeIf { it.isNotBlank() }
            NetworkIds.local(kind, gateway, subnet, dns, domains) to (domains ?: gateway)
        }
        val metered = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            !(Build.VERSION.SDK_INT >= 30 && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED))
        return CurrentNetwork(
            id = id,
            kind = kind,
            autoName = NetworkIds.defaultName(kind, detail),
            metered = metered,
            systemDownBytesPerSec = c.linkDownstreamBandwidthKbps.takeIf { it > 0 }?.let { it * 125L },
            systemUpBytesPerSec = c.linkUpstreamBandwidthKbps.takeIf { it > 0 }?.let { it * 125L },
            addresses = lp?.linkAddresses.orEmpty().mapNotNullTo(mutableSetOf()) { it.address.hostAddress },
        )
    }

    /** The mobile data subscription's view; the network code and carrier name need no permission. */
    private fun telephony(): TelephonyManager? {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return null
        val sub = SubscriptionManager.getDefaultDataSubscriptionId()
        return if (sub == SubscriptionManager.INVALID_SUBSCRIPTION_ID) tm else runCatching { tm.createForSubscriptionId(sub) }.getOrDefault(tm)
    }

    /** "192.168.1.0/24" for 192.168.1.23/24. */
    private fun subnetOf(address: LinkAddress): String {
        val bytes = address.address.address.copyOf()
        val prefix = address.prefixLength.coerceIn(0, 32)
        for (i in bytes.indices) {
            val keep = (prefix - i * 8).coerceIn(0, 8)
            bytes[i] = (bytes[i].toInt() and (0xFF shl (8 - keep)) and 0xFF).toByte()
        }
        return "${InetAddress.getByAddress(bytes).hostAddress}/$prefix"
    }
}
