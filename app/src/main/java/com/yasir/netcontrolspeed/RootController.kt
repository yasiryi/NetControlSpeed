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
        val output = runSu("ip link | grep -E 'ap0|wlan1|swlan0' | head -n 1")
        return when {
            output.contains("ap0") -> "ap0"
            output.contains("wlan1") -> "wlan1"
            output.contains("swlan0") -> "swlan0"
            else -> "ap0"
        }
    }

    fun detectWifiInterface(): String {
        val output = runSu("ip route show default | awk '/dev/ {print \$5}' | head -n 1")
        return if (output.isNotBlank() && !output.contains("rmnet")) output.trim() else "wlan0"
    }

    fun getGatewayIp(iface: String): String {
        val out = runSu("ip route show dev $iface | awk '/default/ {print \$3}' | head -n 1")
        return out.trim()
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

    fun getConnectedDevices(iface: String): List<ConnectedDevice> {
        val output = runSu("ip neigh show dev $iface")
        val devices = mutableListOf<ConnectedDevice>()
        for (line in output.lines()) {
            if (line.contains("lladdr") && !line.contains("FAILED")) {
                val parts = line.split("\\s+".toRegex())
                val ip = parts.getOrNull(0) ?: continue
                val lladdrIdx = parts.indexOf("lladdr")
                val mac = if (lladdrIdx != -1) parts.getOrNull(lladdrIdx + 1) ?: "Unknown" else "Unknown"
                if (ip.contains(".")) {
                    devices.add(ConnectedDevice(ip = ip, mac = mac))
                }
            }
        }
        return devices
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
