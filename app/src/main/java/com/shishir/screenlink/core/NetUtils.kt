package com.shishir.screenlink.core

import java.net.Inet4Address
import java.net.NetworkInterface

object NetUtils {
    /** Primary Wi-Fi / station IPv4 address, or null. */
    fun localIpv4(): String? {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces().toList()
            val preferred = ifaces.filter { it.isUp && !it.isLoopback }
                .sortedByDescending { it.name.startsWith("wlan0") || it.name.startsWith("eth") }
            for (iface in preferred) {
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (_: Exception) {}
        return null
    }

    /** IPv4 of the soft-AP / hotspot interface. */
    fun hotspotIpv4(): String? {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces().toList()
            val ap = ifaces.filter {
                it.isUp && !it.isLoopback &&
                    (it.name.startsWith("ap") || it.name.startsWith("swlan") ||
                        it.name.startsWith("softap") || it.name == "wlan1" || it.name.startsWith("rndis"))
            }
            for (iface in ap) {
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && addr.isSiteLocalAddress) return addr.hostAddress
                }
            }
            // fallback: any site-local interface that is not the station interface
            for (iface in ifaces.filter { it.isUp && !it.isLoopback && !it.name.startsWith("wlan0") && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") && !it.name.startsWith("dummy") }) {
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && addr.isSiteLocalAddress) return addr.hostAddress
                }
            }
        } catch (_: Exception) {}
        return null
    }
}
