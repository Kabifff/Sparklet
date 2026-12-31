// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ota

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DiscoveredOtaDevice(
    val serviceName: String,
    val hostIp: String,
    val port: Int,
    val serviceType: String,
    val suggestedProtocol: OtaProtocolType,
)

/**
 * Discovers ESP32 devices advertising OTA services on the local Wi-Fi LAN using
 * Android's built-in `NsdManager` (`_arduino._tcp.`, `_wled._tcp.`, `_esphomelib._tcp.`).
 */
class OtaMdnsDiscovery(
    context: Context,
    private val onLog: (String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null

    private val _devices = MutableStateFlow<List<DiscoveredOtaDevice>>(emptyList())
    val devices: StateFlow<List<DiscoveredOtaDevice>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()

    fun startScan() {
        stopScan()
        val mgr = nsdManager ?: run {
            onLog("WARN: NsdManager unavailable on this device.")
            return
        }
        runCatching {
            multicastLock = wifiManager?.createMulticastLock("sparklet_mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        _devices.value = emptyList()
        _isScanning.value = true
        onLog("Scanning local Wi-Fi LAN via mDNS (_arduino, _wled, _esphomelib)...")

        val serviceTypes = listOf(
            "_arduino._tcp." to OtaProtocolType.ARDUINO_OTA,
            "_wled._tcp." to OtaProtocolType.WLED_HTTP,
            "_esphomelib._tcp." to OtaProtocolType.WLED_HTTP,
        )

        serviceTypes.forEach { (serviceType, protocol) ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) = Unit
                override fun onServiceFound(service: NsdServiceInfo) {
                    resolveService(mgr, service, serviceType, protocol)
                }
                override fun onServiceLost(service: NsdServiceInfo) {
                    _devices.update { list -> list.filterNot { it.serviceName == service.serviceName } }
                }
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    runCatching { mgr.stopServiceDiscovery(this) }
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
            runCatching {
                mgr.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                activeListeners.add(listener)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(
        mgr: NsdManager,
        service: NsdServiceInfo,
        serviceType: String,
        protocol: OtaProtocolType,
    ) {
        runCatching {
            mgr.resolveService(
                service,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val ip = resolved.host?.hostAddress ?: return
                        val port = resolved.port.takeIf { it > 0 } ?: protocol.defaultPort
                        val found = DiscoveredOtaDevice(
                            serviceName = resolved.serviceName,
                            hostIp = ip,
                            port = port,
                            serviceType = serviceType,
                            suggestedProtocol = protocol,
                        )
                        _devices.update { current ->
                            val filtered = current.filterNot { it.hostIp == ip && it.port == port }
                            filtered + found
                        }
                        onLog("mDNS found ${found.serviceName} at $ip:$port (${protocol.label})")
                    }
                },
            )
        }
    }

    fun stopScan() {
        val mgr = nsdManager
        activeListeners.forEach { listener ->
            runCatching { mgr?.stopServiceDiscovery(listener) }
        }
        activeListeners.clear()
        runCatching { multicastLock?.release() }
        multicastLock = null
        _isScanning.value = false
    }
}
