package com.yasir.netcontrolspeed

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.InetAddress

data class ConnectedDevice(
    val ip: String,
    val mac: String,
    val deviceName: String = "Unknown Device",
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

    private fun getActiveIpv4Interfaces(): List<Pair<String, String>> {
        val out = runSu("ip -4 -o addr show up")
        val list = mutableListOf<Pair<String, String>>()
        for (line in out.lines()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size >= 4) {
                val iface = parts[1].trimEnd(':')
                val inetIdx = parts.indexOf("inet")
                val ip = if (inetIdx != -1 && inetIdx + 1 < parts.size) {
                    parts[inetIdx + 1].substringBefore("/")
                } else ""
                if (iface.isNotBlank() && iface != "lo" && !iface.startsWith("rmnet") && !iface.startsWith("ccmni") && !iface.startsWith("pdp") && ip.contains(".")) {
                    list.add(iface to ip)
                }
            }
        }
        return list
    }

    fun detectHotspotInterface(): String {
        val active = getActiveIpv4Interfaces()
        val hotspotNames = listOf("ap_br_", "ap0", "ap1", "softap", "swlan", "wlan2", "wlan1", "rndis", "tether", "bt-pan")
        for (pattern in hotspotNames) {
            val match = active.firstOrNull { it.first.contains(pattern, ignoreCase = true) }
            if (match != null) return match.first
        }
        val nonWlan0 = active.firstOrNull { it.first != "wlan0" }
        if (nonWlan0 != null) return nonWlan0.first
        return active.firstOrNull()?.first ?: "ap0"
    }

    fun detectWifiInterface(): String {
        val active = getActiveIpv4Interfaces()
        val wlanMatch = active.firstOrNull { it.first == "wlan0" }
        if (wlanMatch != null) return wlanMatch.first
        val anyWifi = active.firstOrNull { it.first.contains("wlan") || it.first.contains("eth") || it.first.contains("wifi") }
        if (anyWifi != null) return anyWifi.first
        return "wlan0"
    }

    fun getGatewayIp(iface: String): String {
        val out = runSu("ip route show dev $iface")
        for (line in out.lines()) {
            if (line.startsWith("default via ")) {
                return line.removePrefix("default via ").substringBefore(" ").trim()
            }
        }
        val all = runSu("ip route show")
        for (line in all.lines()) {
            if (line.startsWith("default via ") && !line.contains("rmnet") && !line.contains("ccmni")) {
                return line.removePrefix("default via ").substringBefore(" ").trim()
            }
        }
        return ""
    }

    private fun getInterfaceSubnetPrefix(iface: String): String {
        val active = getActiveIpv4Interfaces()
        val ip = active.firstOrNull { it.first == iface }?.second ?: ""
        if (ip.contains(".")) {
            val parts = ip.split(".")
            if (parts.size == 4) return "${parts[0]}.${parts[1]}.${parts[2]}"
        }
        val gw = getGatewayIp(iface)
        if (gw.contains(".")) {
            val parts = gw.split(".")
            if (parts.size == 4) return "${parts[0]}.${parts[1]}.${parts[2]}"
        }
        return ""
    }

    fun scanSubnetWithPing(iface: String) {
        val prefix = getInterfaceSubnetPrefix(iface)
        if (prefix.isBlank()) return
        val cmd = "i=1; while [ ${'$'}i -le 254 ]; do ping -c 1 -W 1 $prefix.${'$'}i >/dev/null 2>&1 & i=${'$'}((i+1)); done; wait"
        runSu(cmd)
        try {
            for (host in listOf(1, 2, 100, 101, 102, 103, 104, 105)) {
                InetAddress.getByName("$prefix.$host").isReachable(120)
            }
        } catch (_: Exception) {
        }
    }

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

    private fun resolveHostname(ip: String): String {
        return try {
            val host = InetAddress.getByName(ip).canonicalHostName
            if (!host.isNullOrBlank() && host != ip) host else ""
        } catch (_: Exception) {
            ""
        }
    }

    fun getConnectedDevices(iface: String, doPingScan: Boolean = true): List<ConnectedDevice> {
        if (doPingScan) {
            scanSubnetWithPing(iface)
        }
        val seen = mutableSetOf<String>()
        val namesByIp = mutableMapOf<String, String>()
        val devices = mutableListOf<ConnectedDevice>()

        fun addDevice(ip: String, mac: String, hostname: String = "") {
            val cleanIp = ip.trim()
            val cleanMac = mac.trim().uppercase()
            val cleanName = hostname.trim()
            if (cleanName.isNotBlank() && cleanName != "*" && !cleanName.equals("unknown", ignoreCase = true)) {
                namesByIp[cleanIp] = cleanName
            }
            if (cleanIp.contains(".") &&
                cleanMac.contains(":") &&
                cleanMac != "00:00:00:00:00:00" &&
                !seen.contains(cleanIp)
            ) {
                seen.add(cleanIp)
                val finalName = namesByIp[cleanIp] ?: resolveHostname(cleanIp).ifBlank { "Unknown Device" }
                devices.add(ConnectedDevice(ip = cleanIp, mac = cleanMac, deviceName = finalName))
            }
        }

        // Source 1: Common Android hotspot DHCP leases files (checked first to grab device names)
        val leaseFiles = listOf(
            "/data/misc/dhcp/dnsmasq.leases",
            "/data/vendor/var/run/hostapd.leases"
        )
        for (path in leaseFiles) {
            val leaseOut = runSu("cat $path 2>/dev/null")
            for (line in leaseOut.lines()) {
                val parts = line.trim().split(Regex("\\s+"))
                // dnsmasq.leases format: <timestamp> <mac> <ip> <hostname> <client-id>
                if (parts.size >= 3 && parts[1].contains(":") && parts[2].contains(".")) {
                    val host = parts.getOrNull(3) ?: ""
                    addDevice(parts[2], parts[1], host)
                }
            }
        }

        // Source 2: ip neigh show (specific interface + all interfaces)
        val neighIface = runSu("ip neigh show dev $iface")
        val neighAll = if (neighIface.isBlank()) runSu("ip neigh show") else "$neighIface\n${runSu("ip neigh show")}"
        for (line in neighAll.lines()) {
            if (line.contains("lladdr") && !line.contains("FAILED") && !line.contains("INCOMPLETE")) {
                val parts = line.trim().split(Regex("\\s+"))
                val ip = parts.getOrNull(0) ?: continue
                val lladdrIdx = parts.indexOf("lladdr")
                val mac = if (lladdrIdx != -1) parts.getOrNull(lladdrIdx + 1) ?: "" else ""
                addDevice(ip, mac)
            }
        }

        // Source 3: /proc/net/arp
        val arpOut = runSu("cat /proc/net/arp")
        for (line in arpOut.lines().drop(1)) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size >= 4) {
                addDevice(parts[0], parts[3])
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
