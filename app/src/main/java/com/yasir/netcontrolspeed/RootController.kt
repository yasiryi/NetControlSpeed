package com.yasir.netcontrolspeed

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.wifi.WifiManager
import java.net.Inet4Address

data class ConnectedDevice(
    val ip: String,
    val mac: String,
    val speedLimitKbps: Int = 0,
    val isBlocked: Boolean = false
)

object RootController {
    fun runSu(command: String): String {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor()
            output.trim()
        } catch (e: Exception) {
            ""
        }
    }

    fun isRootAvailable(): Boolean = runSu("id").contains("uid=0")

    fun detectHotspotInterface(): String {
        val output = runSu("ip link | grep -E 'ap0|wlan1|swlan0|rndis0' | head -n 1")
        return when {
            output.contains("ap0") -> "ap0"
            output.contains("wlan1") -> "wlan1"
            output.contains("swlan0") -> "swlan0"
            output.contains("rndis0") -> "rndis0"
            else -> "ap0"
        }
    }

    fun detectWifiInterface(): String {
        val output = runSu("ip -4 addr show up | awk '/^[0-9]+: (wlan|eth|wifi)/ {print \$2}' | tr -d ':' | head -n 1")
        if (output.isNotBlank()) return output.trim()
        val routeOut = runSu("ip route show default | awk '/dev/ {print \$5}' | head -n 1")
        return if (routeOut.isNotBlank() && !routeOut.contains("rmnet")) routeOut.trim() else "wlan0"
    }

    fun getGatewayIp(iface: String): String {
        val out = runSu("ip route show dev $iface | awk '/default/ {print \$3}' | head -n 1")
        if (out.isNotBlank()) return out.trim()
        val fallback = runSu("ip route show | awk '/default/ && !/rmnet/ {print \$3}' | head -n 1")
        return fallback.trim()
    }

    private fun getInterfaceSubnetPrefix(iface: String): String {
        val ipOut = runSu("ip -4 addr show dev $iface | awk '/inet / {print \$2}' | cut -d/ -f1 | head -n 1").trim()
        if (ipOut.contains(".")) {
            val parts = ipOut.split(".")
            if (parts.size == 4) return "${parts[0]}.${parts[1]}.${parts[2]}"
        }
        val gw = getGatewayIp(iface)
        if (gw.contains(".")) {
            val parts = gw.split(".")
            if (parts.size == 4) return "${parts[0]}.${parts[1]}.${parts[2]}"
        }
        return ""
    }

    // Fast parallel subnet ping sweep to populate the ARP / ip neigh table
    fun scanSubnetWithPing(iface: String) {
        val prefix = getInterfaceSubnetPrefix(iface)
        if (prefix.isBlank()) return
        // Ping .1 to .254 in parallel with short timeout so it finishes in ~1-2 seconds
        val cmd = "for i in \$(seq 1 254); do (ping -c 1 -W 1 $prefix.\$i >/dev/null 2>&1 &); done; wait"
        runSu(cmd)
    }

    // Non-root automatic router gateway detection for ANY Wi-Fi router
    fun detectRouterGatewayNoRoot(context: Context): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork
            val linkProps: LinkProperties? = if (network != null) cm.getLinkProperties(network) else null
            val routeGateway = linkProps?.routes
                ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                ?.gateway?.hostAddress
            if (!routeGateway.isNullOrBlank() && routeGateway != "0.0.0.0") {
                return routeGateway
            }

            @Suppress("DEPRECATION")
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val gwInt = wm.dhcpInfo?.gateway ?: 0
            if (gwInt != 0) {
                return "${gwInt and 0xFF}.${gwInt shr 8 and 0xFF}.${gwInt shr 16 and 0xFF}.${gwInt shr 24 and 0xFF}"
            }
            ""
        } catch (e: Exception) {
            ""
        }
    }

    fun getConnectedDevices(iface: String, doPingScan: Boolean = true): List<ConnectedDevice> {
        if (doPingScan) {
            scanSubnetWithPing(iface)
        }
        val output = runSu("ip neigh show dev $iface")
        val fallbackOutput = if (output.isBlank()) runSu("ip neigh show") else output
        val seen = mutableSetOf<String>()
        val devices = mutableListOf<ConnectedDevice>()
        for (line in fallbackOutput.lines()) {
            if (line.contains("lladdr") && !line.contains("FAILED") && !line.contains("INCOMPLETE")) {
                val parts = line.trim().split("\\s+".toRegex())
                val ip = parts.getOrNull(0) ?: continue
                val lladdrIdx = parts.indexOf("lladdr")
                val mac = if (lladdrIdx != -1) parts.getOrNull(lladdrIdx + 1) ?: "Unknown" else "Unknown"
                if (ip.contains(".") && !seen.contains(ip)) {
                    seen.add(ip)
                    devices.add(ConnectedDevice(ip = ip, mac = mac))
                }
            }
        }
        return devices.sortedBy { it.ip.substringAfterLast(".").toIntOrNull() ?: 0 }
    }

    fun initTrafficControl(iface: String) {
        runSu("tc qdisc del dev $iface root 2>/dev/null")
        runSu("tc qdisc add dev $iface root handle 1: htb default 1")
        runSu("tc class add dev $iface parent 1: classid 1:1 htb rate 100mbit")
    }

    fun setDeviceSpeedLimit(iface: String, ip: String, kbps: Int) {
        val classId = ip.substringAfterLast(".").toIntOrNull()?.plus(10) ?: return
        runSu("tc class del dev $iface classid 1:$classId 2>/dev/null")
        if (kbps > 0) {
            runSu("tc class add dev $iface parent 1: classid 1:$classId htb rate ${kbps}kbit ceil ${kbps}kbit")
            runSu("tc filter add dev $iface protocol ip parent 1:0 prio 1 u32 match ip dst $ip flowid 1:$classId")
        }
    }

    fun setDeviceBlocked(ip: String, block: Boolean) {
        if (block) {
            runSu("iptables -I FORWARD -s $ip -j DROP")
            runSu("iptables -I FORWARD -d $ip -j DROP")
            runSu("iptables -I INPUT -s $ip -j DROP")
            runSu("iptables -I OUTPUT -d $ip -j DROP")
        } else {
            runSu("iptables -D FORWARD -s $ip -j DROP 2>/dev/null")
            runSu("iptables -D FORWARD -d $ip -j DROP 2>/dev/null")
            runSu("iptables -D INPUT -s $ip -j DROP 2>/dev/null")
            runSu("iptables -D OUTPUT -d $ip -j DROP 2>/dev/null")
        }
    }

    fun resetAll(iface: String) {
        runSu("tc qdisc del dev $iface root 2>/dev/null")
        runSu("iptables -F FORWARD")
    }
}
