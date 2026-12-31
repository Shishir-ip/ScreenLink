package com.shishir.screenlink.core

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow

data class FoundDevice(val name: String, val host: String, val port: Int)

/** mDNS (NSD) discovery — the "same Wi-Fi" path. */
class DiscoveryHelper(context: Context) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    val devices = MutableStateFlow<List<FoundDevice>>(emptyList())
    val discovering = MutableStateFlow(false)

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolved = java.util.concurrent.ConcurrentHashMap<String, FoundDevice>()

    fun register(name: String, port: Int) {
        unregister()
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = Proto.SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
        }
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            registrationListener = listener
        } catch (_: Exception) {}
    }

    fun unregister() {
        registrationListener?.let { try { nsd.unregisterService(it) } catch (_: Exception) {} }
        registrationListener = null
    }

    fun startDiscovery() {
        stopDiscovery()
        resolved.clear()
        devices.value = emptyList()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(type: String, code: Int) { discovering.value = false }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onDiscoveryStarted(type: String) { discovering.value = true }
            override fun onDiscoveryStopped(type: String) { discovering.value = false }
            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceType.trimEnd('.') != Proto.SERVICE_TYPE.trimEnd('.')) return
                @Suppress("DEPRECATION")
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, code: Int) {}
                    override fun onServiceResolved(resolvedInfo: NsdServiceInfo) {
                        val host = resolvedInfo.host?.hostAddress ?: return
                        val d = FoundDevice(resolvedInfo.serviceName, host, resolvedInfo.port)
                        resolved[resolvedInfo.serviceName] = d
                        devices.value = resolved.values.sortedBy { it.name }
                    }
                })
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                resolved.remove(info.serviceName)
                devices.value = resolved.values.sortedBy { it.name }
            }
        }
        try {
            nsd.discoverServices(Proto.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            discoveryListener = listener
        } catch (_: Exception) { discovering.value = false }
    }

    fun stopDiscovery() {
        discoveryListener?.let { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {} }
        discoveryListener = null
        discovering.value = false
    }
}
