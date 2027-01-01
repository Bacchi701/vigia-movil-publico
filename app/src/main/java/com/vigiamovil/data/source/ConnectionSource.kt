package com.vigiamovil.data.source

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.vigiamovil.R
import com.vigiamovil.core.logic.connectionReading
import com.vigiamovil.core.model.ActiveNetwork
import com.vigiamovil.core.model.ConnectionReading
import com.vigiamovil.data.ConnectionInfo

private val TRANSPORTS = listOf(
    NetworkCapabilities.TRANSPORT_WIFI to R.string.transport_wifi,
    NetworkCapabilities.TRANSPORT_CELLULAR to R.string.transport_mobile,
    NetworkCapabilities.TRANSPORT_VPN to R.string.transport_vpn,
    NetworkCapabilities.TRANSPORT_ETHERNET to R.string.transport_ethernet,
)

/** La red activa. Sin red, la lista de transportes está vacía. */
class ConnectionSource(private val context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    fun info(): ConnectionInfo {
        val active = manager.activeNetwork
        val capabilities = active?.let(manager::getNetworkCapabilities)
        val link = active?.let(manager::getLinkProperties)

        return ConnectionInfo(
            transports = TRANSPORTS
                .filter { (transport, _) -> capabilities?.hasTransport(transport) == true }
                .map { (_, name) -> context.getString(name) },
            vpnActive = vpnActive(allNetworks()),
            privateDnsActive = link?.isPrivateDnsActive == true,
            privateDnsServer = link?.privateDnsServerName,
            dnsServers = link?.dnsServers.orEmpty().mapNotNull { it.hostAddress },
            addresses = link?.linkAddresses.orEmpty().mapNotNull { it.address.hostAddress },
            interfaceName = link?.interfaceName,
        )
    }

    /** Lo que anota el historial: sin direcciones ni nombres de red. `null` si no se sabe. */
    fun sample(): ConnectionReading? {
        val active = manager.activeNetwork
        val capabilities = active?.let(manager::getNetworkCapabilities)
        val link = active?.let(manager::getLinkProperties)
        val inUse = if (capabilities == null || link == null) {
            null
        } else {
            ActiveNetwork(
                wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                mobile = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                privateDns = link.isPrivateDnsActive,
            )
        }
        val all = allNetworks()
        return connectionReading(
            inUse,
            anyInternet = all.any { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) },
            vpn = vpnActive(all),
        )
    }

    @Suppress("DEPRECATION")
    private fun allNetworks(): List<NetworkCapabilities> =
        manager.allNetworks.mapNotNull(manager::getNetworkCapabilities)

    /** Una VPN puede no ser la red activa de Vigía (si la excluye): hay que mirar todas. */
    private fun vpnActive(networks: List<NetworkCapabilities>) =
        networks.any { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
}
