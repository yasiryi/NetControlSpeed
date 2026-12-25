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
    val downloadLimitKbps: Int = -1,
    val uploadLimitKbps: Int = -1,
    val isBlocked: Boolean = false,
    val connectedSeconds: Long = 0L,
    val downloadedBytes: Long = 0L,
    val uploadedBytes: Long = 0L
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
        // Strictly ignore wlan0/eth0 so Wi-Fi never shows up inside the Hotspot tab
        val nonWlan = active.firstOrNull { it.first != "wlan0" && !it.first.equals("eth0", ignoreCase = true) }
        return nonWlan?.first ?: ""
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
            if (line.startsWith("default via ") && line.contains("dev $iface")) {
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

    // Auto-tuned batch size based on device CPU cores so the phone never hangs or lags
    private fun getOptimalBatchSize(): Int {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        return (cores * 4).coerceIn(12, 32)
    }

    fun scanSubnetWithPing(iface: String) {
        val prefix = getInterfaceSubnetPrefix(iface)
        if (prefix.isBlank()) return
        val batchSize = getOptimalBatchSize()
        // 1. Safe CPU-scaled ping sweep to wake up all connected clients into ARP/neigh table
        val cmd = "i=1; c=0; while [ ${'$'}i -le 254 ]; do ping -c 1 -W 1 -I $iface $prefix.${'$'}i >/dev/null 2>&1 & c=${'$'}((c+1)); if [ ${'$'}c -ge $batchSize ]; then wait; c=0; fi; i=${'$'}((i+1)); done; wait"
        runSu(cmd)
        // 2. Also send a tiny UDP probe packet via Java DatagramSocket for devices that block ICMP ping
        try {
            val socket = java.net.DatagramSocket()
            val data = byteArrayOf(0)
            for (i in 1..254) {
                try {
                    val addr = InetAddress.getByName("$prefix.$i")
                    val packet = java.net.DatagramPacket(data, data.size, addr, 5353)
                    socket.send(packet)
                } catch (_: Exception) {
                }
            }
            socket.close()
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

    private fun isLocallyAdministeredMac(mac: String): Boolean {
        val parts = mac.split(":")
        if (parts.isEmpty() || parts[0].length < 2) return false
        val firstByte = parts[0].toIntOrNull(16) ?: return false
        return (firstByte and 0x02) != 0
    }

    private fun lookupVendorByMac(mac: String): String {
        val prefix = mac.uppercase().replace("-", ":")
        val oui = if (prefix.length >= 8) prefix.substring(0, 8) else return ""
        val map = mapOf(
            // Transsion (Infinix / Tecno / itel)
            "30:74:96" to "Infinix / Tecno",
            "8C:DF:2C" to "Infinix / Tecno",
            "44:01:BB" to "Infinix / Tecno",
            "A8:6E:84" to "Infinix / Tecno",
            // Samsung
            "00:12:FB" to "Samsung",
            "00:15:99" to "Samsung",
            "00:1D:25" to "Samsung",
            "00:21:19" to "Samsung",
            "00:26:37" to "Samsung",
            "10:1D:C0" to "Samsung",
            "18:3A:2D" to "Samsung",
            "24:4B:81" to "Samsung",
            "34:23:BA" to "Samsung",
            "50:01:BB" to "Samsung",
            "5C:0A:5B" to "Samsung",
            "78:47:1D" to "Samsung",
            "84:25:DB" to "Samsung",
            "94:35:0A" to "Samsung",
            "A0:82:1F" to "Samsung",
            "BC:14:85" to "Samsung",
            "C4:73:1E" to "Samsung",
            "D0:22:BE" to "Samsung",
            "E4:40:E2" to "Samsung",
            "F0:25:B7" to "Samsung",
            // Xiaomi / Redmi / Poco
            "0C:1D:AF" to "Xiaomi / Redmi",
            "14:F6:5A" to "Xiaomi / Redmi",
            "18:59:36" to "Xiaomi / Redmi",
            "28:6C:07" to "Xiaomi / Redmi",
            "34:80:B3" to "Xiaomi / Redmi",
            "3C:BD:3E" to "Xiaomi / Redmi",
            "50:8F:4C" to "Xiaomi / Redmi",
            "64:09:80" to "Xiaomi / Redmi",
            "64:CC:2E" to "Xiaomi / Redmi",
            "78:11:DC" to "Xiaomi / Redmi",
            "8C:BE:BE" to "Xiaomi / Redmi",
            "9C:99:A0" to "Xiaomi / Redmi",
            "A4:50:46" to "Xiaomi / Redmi",
            "B0:E2:35" to "Xiaomi / Redmi",
            "C4:0B:CB" to "Xiaomi / Redmi",
            "D4:97:0B" to "Xiaomi / Redmi",
            "F4:8B:32" to "Xiaomi / Redmi",
            "F8:A4:5F" to "Xiaomi / Redmi",
            // Oppo / Realme / OnePlus / Vivo
            "18:87:96" to "OPPO / Realme",
            "2C:59:8A" to "OPPO / Realme",
            "3C:91:57" to "OPPO / Realme",
            "70:77:81" to "OPPO / Realme",
            "94:65:2D" to "OnePlus",
            "AC:37:43" to "OnePlus",
            "C0:EE:FB" to "OnePlus",
            "00:1E:75" to "Vivo",
            "1C:67:58" to "Vivo",
            "5C:E8:83" to "Vivo",
            "A0:93:47" to "Vivo",
            // Apple
            "00:03:93" to "Apple (iPhone/Mac)",
            "00:1B:63" to "Apple (iPhone/Mac)",
            "18:E7:F4" to "Apple (iPhone/Mac)",
            "28:CF:E9" to "Apple (iPhone/Mac)",
            "3C:15:C2" to "Apple (iPhone/Mac)",
            "54:26:96" to "Apple (iPhone/Mac)",
            "70:DE:E2" to "Apple (iPhone/Mac)",
            "88:66:5A" to "Apple (iPhone/Mac)",
            "A4:5E:60" to "Apple (iPhone/Mac)",
            "BC:52:B7" to "Apple (iPhone/Mac)",
            "D0:03:4B" to "Apple (iPhone/Mac)",
            "F0:18:98" to "Apple (iPhone/Mac)",
            // Huawei / Honor
            "00:18:82" to "Huawei",
            "00:25:9E" to "Huawei",
            "04:F9:38" to "Huawei",
            "28:31:52" to "Huawei",
            "48:46:FB" to "Huawei",
            "70:72:3C" to "Huawei",
            "88:28:B3" to "Huawei",
            "A4:DC:BE" to "Huawei",
            // Routers (TP-Link / Tenda / D-Link / Fiberhome)
            "00:27:19" to "TP-Link Router",
            "14:CC:20" to "TP-Link Router",
            "50:C7:BF" to "TP-Link Router",
            "60:E3:27" to "TP-Link Router",
            "C0:4A:00" to "TP-Link Router",
            "D8:0D:17" to "TP-Link Router",
            "F4:EC:38" to "TP-Link Router",
            "C8:3A:35" to "Tenda Router",
            "CC:2D:21" to "Tenda Router",
            "00:17:9A" to "D-Link Router",
            "1C:7E:E5" to "D-Link Router",
            "28:10:7B" to "D-Link Router",
            "00:0A:C2" to "FiberHome Router"
        )
        return map[oui] ?: ""
    }

    private fun smartDeviceName(ip: String, mac: String, gatewayIp: String, rawHost: String): String {
        val cleanHost = rawHost.trim()
        if (cleanHost.isNotBlank() && cleanHost != "*" && !cleanHost.equals("unknown", ignoreCase = true) && cleanHost != ip) {
            return cleanHost
        }
        if (gatewayIp.isNotBlank() && ip == gatewayIp) {
            val vendor = lookupVendorByMac(mac)
            return if (vendor.isNotBlank()) "$vendor (Gateway)" else "Wi-Fi Router (Gateway)"
        }
        val rdns = resolveHostname(ip)
        if (rdns.isNotBlank()) return rdns

        val vendor = lookupVendorByMac(mac)
        if (vendor.isNotBlank()) return vendor

        if (isLocallyAdministeredMac(mac)) {
            return "Mobile Device (Tap edit to name)"
        }
        return "Unknown Device"
    }

    // Strict interface isolation: only return devices belonging to the requested iface (Hotspot OR Wi-Fi)
    fun getConnectedDevices(iface: String, doPingScan: Boolean = true, excludeGateway: Boolean = false, knownGatewayIp: String = ""): List<ConnectedDevice> {
        if (doPingScan) {
            scanSubnetWithPing(iface)
        }
        val isHotspotIface = iface != "wlan0" && !iface.equals("eth0", ignoreCase = true)
        val subnetPrefix = getInterfaceSubnetPrefix(iface)
        val gatewayIp = knownGatewayIp.ifBlank { getGatewayIp(iface) }.trim()
        val seen = mutableSetOf<String>()
        val namesByIp = mutableMapOf<String, String>()
        val devices = mutableListOf<ConnectedDevice>()

        fun addDevice(ip: String, mac: String, hostname: String = "") {
            val cleanIp = ip.trim()
            val cleanMac = mac.trim().uppercase()
            val cleanName = hostname.trim()

            // Strict subnet guard: ignore IPs from the other interface's subnet
            if (subnetPrefix.isNotBlank() && !cleanIp.startsWith("$subnetPrefix.")) {
                return
            }
            // Exclude the hotspot host phone / router gateway from the client list when requested
            if (excludeGateway) {
                if (gatewayIp.isNotBlank() && cleanIp == gatewayIp) return
                if (subnetPrefix.isNotBlank() && cleanIp == "$subnetPrefix.1") return
            }

            if (cleanName.isNotBlank() && cleanName != "*" && !cleanName.equals("unknown", ignoreCase = true)) {
                namesByIp[cleanIp] = cleanName
            }
            val lastOctet = cleanIp.substringAfterLast(".").toIntOrNull() ?: -1
            if (cleanIp.contains(".") &&
                lastOctet in 1..254 &&
                cleanMac.contains(":") &&
                cleanMac != "00:00:00:00:00:00" &&
                !seen.contains(cleanIp)
            ) {
                seen.add(cleanIp)
                val finalName = smartDeviceName(cleanIp, cleanMac, gatewayIp, namesByIp[cleanIp] ?: "")
                devices.add(ConnectedDevice(ip = cleanIp, mac = cleanMac, deviceName = finalName))
            }
        }

        val namesByMac = mutableMapOf<String, String>()
        // Source 1: Deep Auto-Detect DHCP leases & Android Tethering/Wi-Fi/Connectivity dumpsys for Hotspot tab
        if (isHotspotIface) {
            val leaseCmd = "for f in /data/misc/dhcp/*.leases /data/misc/dhcp/dnsmasq.leases* /data/misc/apexdata/com.android.tethering/misc/dhcp/* /data/vendor/var/run/hostapd.leases /data/vendor/dhcp/* /data/misc/tethering/* /data/misc/wifi/softap* /data/vendor/wifi/*leases*; do [ -f \"${'$'}f\" ] && cat \"${'$'}f\" 2>/dev/null; done; find /data/misc /data/vendor -maxdepth 4 -iname '*lease*' -o -iname '*dhcp*' 2>/dev/null | head -n 20 | xargs -r grep -hE '([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}' 2>/dev/null"
            val leaseOut = runSu(leaseCmd)
            for (line in leaseOut.lines()) {
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 3 && parts[1].contains(":") && parts[2].contains(".")) {
                    val macKey = parts[1].trim().uppercase()
                    val ipKey = parts[2].trim()
                    val host = parts.getOrNull(3)?.trim() ?: ""
                    if (host.isNotBlank() && host != "*" && !host.equals("unknown", ignoreCase = true) && host != ipKey) {
                        namesByMac[macKey] = host
                        namesByIp[ipKey] = host
                    }
                    addDevice(ipKey, macKey, namesByMac[macKey] ?: namesByIp[ipKey] ?: "")
                }
            }
            // Root Ultra Boost: ONLY collect clean names from dumpsys (never add fake IPs from dumpsys!)
            val dumpOut = runSu(
                "dumpsys tethering 2>/dev/null; " +
                "dumpsys wifi 2>/dev/null | grep -iE 'hostname|hostName|deviceName|clientName|lease|station' | head -n 120; " +
                "cat /data/misc/apexdata/com.android.tethering/misc/dhcp/* /data/misc/dhcp/*.leases /data/vendor/dhcp/* 2>/dev/null; " +
                "hostapd_cli -i $iface all_sta 2>/dev/null"
            )
            val ipRegex = Regex("((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)")
            val macRegex = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
            val hostKeyRegex = Regex("(?:hostname|hostName|mHostname|mHostName|deviceName|mDeviceName|device_name|clientName|mClientName|displayName|mDisplayName)[=:\\s]+['\"]?([A-Za-z0-9._-]{2,32})['\"]?", RegexOption.IGNORE_CASE)
            val blacklistWords = setOf("unknown", "null", "none", "true", "false", "linkaddresses", "wlan2", "wlan0", "wlan1", "ap0", "interface", "tether", "default")

            for (line in dumpOut.lines()) {
                val lower = line.lowercase()
                if (lower.contains("linkaddresses") || lower.contains("dnsservers") || lower.contains("routes")) continue
                val mMac = macRegex.find(line)?.value?.uppercase() ?: continue
                val mIp = ipRegex.find(line)?.value ?: ""
                val hostMatch = hostKeyRegex.find(line)
                val cleanHost = hostMatch?.groupValues?.getOrNull(1)?.trim()?.trimEnd(',', ';', ')', '}', ']') ?: ""
                val isValidHost = cleanHost.isNotBlank() &&
                    cleanHost != "*" &&
                    !blacklistWords.contains(cleanHost.lowercase()) &&
                    !cleanHost.contains("LinkAddresses", ignoreCase = true) &&
                    cleanHost.length >= 2

                if (isValidHost) {
                    namesByMac[mMac] = cleanHost
                    if (mIp.isNotBlank()) namesByIp[mIp] = cleanHost
                }
            }
        }

        // Source 2: Strict interface-only ip neigh show dev $iface
        val neighIface = runSu("ip neigh show dev $iface")
        for (line in neighIface.lines()) {
            if (line.contains("lladdr") && !line.contains("FAILED") && !line.contains("INCOMPLETE")) {
                val parts = line.trim().split(Regex("\\s+"))
                val ip = parts.getOrNull(0) ?: continue
                val lladdrIdx = parts.indexOf("lladdr")
                val mac = if (lladdrIdx != -1) parts.getOrNull(lladdrIdx + 1) ?: "" else ""
                addDevice(ip, mac, namesByMac[mac.trim().uppercase()] ?: namesByIp[ip.trim()] ?: "")
            }
        }

        // Source 3: /proc/net/arp strictly filtered by 6th column (interface name)
        val arpOut = runSu("cat /proc/net/arp")
        for (line in arpOut.lines().drop(1)) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size >= 6) {
                val arpIface = parts[5].trim()
                if (arpIface == iface) {
                    addDevice(parts[0], parts[3], namesByMac[parts[3].trim().uppercase()] ?: namesByIp[parts[0].trim()] ?: "")
                }
            }
        }

        return devices.sortedBy { it.ip.substringAfterLast(".").toIntOrNull() ?: 0 }
    }

    fun disableTetheringOffload() {
        // Disable Android tethering hardware/BPF offload so packets always hit iptables & tc HTB
        runSu(
            "settings put global tether_offload_disabled 1 2>/dev/null || true; " +
            "iptables -t mangle -D FORWARD -j bw_global_alert 2>/dev/null || true"
        )
    }

    private fun getAllTrafficControlIfaces(primary: String): List<String> {
        val active = getActiveIpv4Interfaces().map { it.first }
            .filter { it != "wlan0" && !it.equals("eth0", ignoreCase = true) }
        val defaults = listOf(primary, "ap0", "ap_br_ap0", "swlan0", "wlan1", "wlan2", "softap0")
        return (listOf(primary) + active + defaults).filter { it.isNotBlank() }.distinct()
    }

    fun initTrafficControl(iface: String) {
        disableTetheringOffload()
        // Only initialize root qdisc if htb 1: is not already attached (preserves other devices' limits)
        val existing = runSu("tc qdisc show dev $iface 2>/dev/null")
        if (!existing.contains("htb 1:")) {
            runSu("tc qdisc del dev $iface root 2>/dev/null; tc qdisc del dev $iface ingress 2>/dev/null")
            runSu("tc qdisc add dev $iface root handle 1: htb default 1 2>/dev/null || tc qdisc add dev $iface root handle 1: prio 2>/dev/null || true")
            runSu("tc class add dev $iface parent 1: classid 1:1 htb rate 100mbit ceil 100mbit 2>/dev/null || true")
        }
    }

    // Separate Download (dst) limit: -1 = Full (Unlimited), >0 = kbps
    // Universal dual-engine: tc HTB (with tight burst/cburst) + iptables hashlimit fallback
    fun setDeviceDownloadLimit(iface: String, ip: String, kbps: Int) {
        if (iface.isBlank() || !ip.contains(".")) return
        val lastOctet = ip.substringAfterLast(".").toIntOrNull()?.coerceIn(1, 254) ?: return
        val classIdDown = lastOctet + 10
        val prioDown = lastOctet + 100
        val prioDown6 = lastOctet + 360
        val hName = "ncs_d_$lastOctet"
        val hName6 = "ncs_d6_$lastOctet"

        val kbPerSec = (kbps / 8).coerceAtLeast(2)
        // Clean old rules on iptables + ip6tables hashlimit + tc safely
        runSu(
            "iptables -D FORWARD -d $ip -j DROP 2>/dev/null; " +
            "iptables -S FORWARD 2>/dev/null | grep '$hName' | while read -r r; do iptables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "ip6tables -S FORWARD 2>/dev/null | grep '$hName6' | while read -r r; do ip6tables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "iptables -D FORWARD -d $ip -m hashlimit --hashlimit-mode dstip --hashlimit-above ${kbPerSec}kb/s --hashlimit-burst ${kbPerSec}kb --hashlimit-name $hName -j DROP 2>/dev/null || true"
        )
        initTrafficControl(iface)
        runSu(
            "tc filter del dev $iface protocol ip parent 1:0 prio $prioDown 2>/dev/null; " +
            "tc filter del dev $iface protocol ipv6 parent 1:0 prio $prioDown6 2>/dev/null; " +
            "tc class del dev $iface classid 1:$classIdDown 2>/dev/null"
        )

        if (kbps > 0) {
            val burst = (kbps / 16).coerceIn(4, 16)
            val v6List = getIpv6NeighborsByIpv4(listOf(ip))[ip].orEmpty()
            val cmd = StringBuilder()
            cmd.append("tc class add dev $iface parent 1: classid 1:$classIdDown htb rate ${kbps}kbit ceil ${kbps}kbit burst ${burst}k cburst ${burst}k 2>/dev/null || true; ")
            cmd.append("tc filter add dev $iface protocol ip parent 1:0 prio $prioDown u32 match ip dst $ip flowid 1:$classIdDown 2>/dev/null || true; ")
            cmd.append("iptables -I FORWARD 1 -d $ip -m hashlimit --hashlimit-mode dstip --hashlimit-above ${kbPerSec}kb/s --hashlimit-burst ${kbPerSec}kb --hashlimit-name $hName -j DROP 2>/dev/null || true; ")
            for (v6 in v6List) {
                cmd.append("tc filter add dev $iface protocol ipv6 parent 1:0 prio $prioDown6 u32 match ip6 dst $v6 flowid 1:$classIdDown 2>/dev/null || true; ")
                cmd.append("ip6tables -I FORWARD 1 -d $v6 -m hashlimit --hashlimit-mode dstip --hashlimit-above ${kbPerSec}kb/s --hashlimit-burst ${kbPerSec}kb --hashlimit-name $hName6 -j DROP 2>/dev/null || true; ")
            }
            runSu(cmd.toString())
        }
    }

    // Separate Upload (src) limit: -1 = Full (Unlimited), >0 = kbps
    // Universal dual-engine: tc ingress policer + iptables hashlimit fallback
    fun setDeviceUploadLimit(iface: String, ip: String, kbps: Int) {
        if (iface.isBlank() || !ip.contains(".")) return
        disableTetheringOffload()
        val lastOctet = ip.substringAfterLast(".").toIntOrNull()?.coerceIn(1, 254) ?: return
        val prioUp = lastOctet + 600
        val prioUp6 = lastOctet + 860
        val hName = "ncs_u_$lastOctet"
        val hName6 = "ncs_u6_$lastOctet"

        // Clean up any old IPv4 + IPv6 rules safely
        runSu(
            "iptables -D FORWARD -s $ip -j DROP 2>/dev/null; " +
            "iptables -S FORWARD 2>/dev/null | grep '$hName' | while read -r r; do iptables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "ip6tables -S FORWARD 2>/dev/null | grep '$hName6' | while read -r r; do ip6tables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "tc filter del dev $iface protocol ip parent 1:0 prio $prioUp 2>/dev/null; " +
            "tc filter del dev $iface protocol ip parent ffff: prio $prioUp 2>/dev/null; " +
            "tc filter del dev $iface protocol ipv6 parent ffff: prio $prioUp6 2>/dev/null"
        )

        if (kbps > 0) {
            val ingCheck = runSu("tc qdisc show dev $iface 2>/dev/null")
            val isClsact = ingCheck.contains("clsact ffff:")
            if (!isClsact && !ingCheck.contains("ingress ffff:")) {
                runSu("tc qdisc add dev $iface handle ffff: ingress 2>/dev/null || true")
            }
            val burst = (kbps / 16).coerceIn(4, 16)
            val kbPerSec = (kbps / 8).coerceAtLeast(2)
            val v6List = getIpv6NeighborsByIpv4(listOf(ip))[ip].orEmpty()
            val cmd = StringBuilder()
            cmd.append("tc filter add dev $iface parent ffff: ${if (isClsact) "ingress " else ""}protocol ip prio $prioUp u32 match ip src $ip police rate ${kbps}kbit burst ${burst}k drop flowid :1 2>/dev/null || true; ")
            cmd.append("iptables -I FORWARD 1 -s $ip -m hashlimit --hashlimit-mode srcip --hashlimit-above ${kbPerSec}kb/s --hashlimit-burst ${kbPerSec}kb --hashlimit-name $hName -j DROP 2>/dev/null || true; ")
            for (v6 in v6List) {
                cmd.append("tc filter add dev $iface parent ffff: ${if (isClsact) "ingress " else ""}protocol ipv6 prio $prioUp6 u32 match ip6 src $v6 police rate ${kbps}kbit burst ${burst}k drop flowid :1 2>/dev/null || true; ")
                cmd.append("ip6tables -I FORWARD 1 -s $v6 -m hashlimit --hashlimit-mode srcip --hashlimit-above ${kbPerSec}kb/s --hashlimit-burst ${kbPerSec}kb --hashlimit-name $hName6 -j DROP 2>/dev/null || true; ")
            }
            runSu(cmd.toString())
        }
    }

    private fun getAllHostapdInterfaces(): List<String> {
        val active = getActiveIpv4Interfaces().map { it.first }
            .filter { it != "wlan0" && !it.equals("eth0", ignoreCase = true) }
        val defaults = listOf("ap0", "ap_br_ap0", "ap1", "swlan0", "wlan1", "wlan2", "softap0", "uap0", "p2p0")
        return (active + defaults).distinct()
    }

    private fun getHostapdCtrlDirs(): List<String> {
        return listOf(
            "/data/vendor/wifi/hostapd/ctrl",
            "/data/vendor/wifi/hostapd",
            "/data/misc/wifi/hostapd",
            "/var/run/hostapd",
            "/run/hostapd"
        )
    }

    fun kickFromHotspot(mac: String) {
        val cleanMac = mac.trim().lowercase()
        if (!cleanMac.contains(":") && !cleanMac.contains(".")) return
        val ifaces = getAllHostapdInterfaces()
        val ctrlDirs = getHostapdCtrlDirs()
        val sb = StringBuilder()
        for (ifc in ifaces) {
            sb.append("hostapd_cli -i $ifc deauthenticate $cleanMac 2>/dev/null; ")
            sb.append("hostapd_cli -i $ifc disassociate $cleanMac 2>/dev/null; ")
            for (dir in ctrlDirs) {
                sb.append("hostapd_cli -p $dir -i $ifc deauthenticate $cleanMac 2>/dev/null; ")
                sb.append("hostapd_cli -p $dir -i $ifc disassociate $cleanMac 2>/dev/null; ")
            }
        }
        runSu(sb.toString())
    }

    fun setDeviceBlocked(ip: String, mac: String, block: Boolean) {
        disableTetheringOffload()
        val cleanMac = mac.trim().uppercase()
        if (block) {
            // Internet-only block: keep the device connected to the hotspot, drop ALL forwarded traffic
            // across filter FORWARD, mangle PREROUTING/FORWARD, tetherctrl_FORWARD, and IPv6 (ip6tables).
            val cmd = StringBuilder()
            if (cleanMac.contains(":")) {
                cmd.append("iptables -D FORWARD -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("iptables -I FORWARD 1 -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("iptables -t mangle -D PREROUTING -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("iptables -t mangle -I PREROUTING 1 -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("iptables -D tetherctrl_FORWARD -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("iptables -I tetherctrl_FORWARD 1 -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("ip6tables -D FORWARD -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("ip6tables -I FORWARD 1 -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("ip6tables -t mangle -D PREROUTING -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("ip6tables -t mangle -I PREROUTING 1 -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("ip6tables -D tetherctrl_FORWARD -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
                cmd.append("ip6tables -I tetherctrl_FORWARD 1 -m mac --mac-source $cleanMac -j DROP 2>/dev/null; ")
            }
            if (ip.contains(".")) {
                cmd.append("iptables -D FORWARD -s $ip -j DROP 2>/dev/null; iptables -I FORWARD 1 -s $ip -j DROP 2>/dev/null; ")
                cmd.append("iptables -D FORWARD -d $ip -j DROP 2>/dev/null; iptables -I FORWARD 1 -d $ip -j DROP 2>/dev/null; ")
                cmd.append("iptables -t mangle -D PREROUTING -s $ip -j DROP 2>/dev/null; iptables -t mangle -I PREROUTING 1 -s $ip -j DROP 2>/dev/null; ")
                cmd.append("iptables -t mangle -D FORWARD -d $ip -j DROP 2>/dev/null; iptables -t mangle -I FORWARD 1 -d $ip -j DROP 2>/dev/null; ")
                cmd.append("iptables -t mangle -D POSTROUTING -d $ip -j DROP 2>/dev/null; iptables -t mangle -I POSTROUTING 1 -d $ip -j DROP 2>/dev/null; ")
                cmd.append("iptables -D tetherctrl_FORWARD -s $ip -j DROP 2>/dev/null; iptables -I tetherctrl_FORWARD 1 -s $ip -j DROP 2>/dev/null; ")
                cmd.append("iptables -D tetherctrl_FORWARD -d $ip -j DROP 2>/dev/null; iptables -I tetherctrl_FORWARD 1 -d $ip -j DROP 2>/dev/null; ")
                cmd.append("conntrack -D -s $ip 2>/dev/null; conntrack -D -d $ip 2>/dev/null; conntrack -F 2>/dev/null || true")
            }
            runSu(cmd.toString())
        } else {
            val cmd = StringBuilder()
            if (cleanMac.contains(":")) {
                // Remove ALL duplicate copies across IPv4 and IPv6 chains (case-insensitive MAC match)
                cmd.append("iptables -S FORWARD 2>/dev/null | grep -i '$cleanMac' | grep ' -j DROP' | while read -r r; do iptables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("iptables -t mangle -S PREROUTING 2>/dev/null | grep -i '$cleanMac' | grep ' -j DROP' | while read -r r; do iptables -t mangle $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("iptables -S tetherctrl_FORWARD 2>/dev/null | grep -i '$cleanMac' | grep ' -j DROP' | while read -r r; do iptables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("ip6tables -S FORWARD 2>/dev/null | grep -i '$cleanMac' | grep ' -j DROP' | while read -r r; do ip6tables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("ip6tables -t mangle -S PREROUTING 2>/dev/null | grep -i '$cleanMac' | grep ' -j DROP' | while read -r r; do ip6tables -t mangle $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("ip6tables -S tetherctrl_FORWARD 2>/dev/null | grep -i '$cleanMac' | grep ' -j DROP' | while read -r r; do ip6tables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
            }
            if (ip.contains(".")) {
                // Remove ALL duplicate IP-based DROP rules across FORWARD, mangle, and tetherctrl_FORWARD
                cmd.append("iptables -S FORWARD 2>/dev/null | grep -E '(-s|-d) $ip(/32)? ' | grep ' -j DROP' | while read -r r; do iptables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("iptables -t mangle -S PREROUTING 2>/dev/null | grep -E '(-s|-d) $ip(/32)? ' | grep ' -j DROP' | while read -r r; do iptables -t mangle $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("iptables -t mangle -S FORWARD 2>/dev/null | grep -E '(-s|-d) $ip(/32)? ' | grep ' -j DROP' | while read -r r; do iptables -t mangle $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("iptables -t mangle -S POSTROUTING 2>/dev/null | grep -E '(-s|-d) $ip(/32)? ' | grep ' -j DROP' | while read -r r; do iptables -t mangle $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("iptables -S tetherctrl_FORWARD 2>/dev/null | grep -E '(-s|-d) $ip(/32)? ' | grep ' -j DROP' | while read -r r; do iptables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; ")
                cmd.append("conntrack -D -s $ip 2>/dev/null; conntrack -D -d $ip 2>/dev/null; ")
            }
            // Flush stale/dropped conntrack sessions so the unblocked device reconnects immediately
            cmd.append("conntrack -F 2>/dev/null || true")
            runSu(cmd.toString())
        }
    }

    fun getBlockedMacs(context: Context): Set<String> {
        val prefs = context.getSharedPreferences("blocked_devices_prefs", Context.MODE_PRIVATE)
        return prefs.getStringSet("blocked_macs", emptySet())?.toSet() ?: emptySet()
    }

    fun saveBlockedMac(context: Context, mac: String, block: Boolean) {
        val cleanMac = mac.trim().uppercase()
        if (!cleanMac.contains(":") && !cleanMac.contains(".")) return
        val prefs = context.getSharedPreferences("blocked_devices_prefs", Context.MODE_PRIVATE)
        val current = prefs.getStringSet("blocked_macs", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (block) {
            current.add(cleanMac)
        } else {
            current.remove(cleanMac)
        }
        prefs.edit().putStringSet("blocked_macs", current).apply()
    }

    fun clearAllBlockedMacs(context: Context) {
        val prefs = context.getSharedPreferences("blocked_devices_prefs", Context.MODE_PRIVATE)
        prefs.edit().remove("blocked_macs").apply()
    }

    fun resetAll(iface: String) {
        if (iface.isNotBlank()) {
            runSu("tc qdisc del dev $iface root 2>/dev/null; tc qdisc del dev $iface ingress 2>/dev/null")
        }
        // Safe targeted cleanup: do NOT run `iptables -F FORWARD` (preserves Android hotspot system rules)
        runSu(
            "iptables -S FORWARD 2>/dev/null | grep -E 'ncs_d_|ncs_u_|--mac-source' | while read -r r; do iptables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "iptables -t mangle -S PREROUTING 2>/dev/null | grep -- '--mac-source' | while read -r r; do iptables -t mangle $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "iptables -S tetherctrl_FORWARD 2>/dev/null | grep -- '--mac-source' | while read -r r; do iptables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "ip6tables -S FORWARD 2>/dev/null | grep -E 'ncs_d6_|ncs_u6_|--mac-source' | while read -r r; do ip6tables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "ip6tables -t mangle -S PREROUTING 2>/dev/null | grep -- '--mac-source' | while read -r r; do ip6tables -t mangle $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "ip6tables -S tetherctrl_FORWARD 2>/dev/null | grep -- '--mac-source' | while read -r r; do ip6tables $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "iptables -t mangle -S POSTROUTING 2>/dev/null | grep -- ' -j DROP' | while read -r r; do iptables -t mangle $(echo ${'$'}r | sed 's/^-A /-D /') 2>/dev/null; done; " +
            "iptables -t mangle -Z NCS_ACCT 2>/dev/null || true; " +
            "iptables -Z NCS_ACCT 2>/dev/null || true; ip6tables -t mangle -Z NCS_ACCT6 2>/dev/null || true; ip6tables -Z NCS_ACCT6 2>/dev/null || true"
        )
    }

    fun detectConnectionType(gatewayIp: String, devices: List<ConnectedDevice>): String {
        if (gatewayIp.isBlank()) return "Not Connected"
        // Common mobile hotspot gateway subnets
        if (gatewayIp.startsWith("192.168.43.") ||   // Android default hotspot
            gatewayIp.startsWith("192.168.225.") ||  // Jio / some Android hotspots
            gatewayIp.startsWith("172.20.10.") ||    // iPhone hotspot
            gatewayIp.startsWith("192.168.137.")     // Windows / some phone hotspots
        ) {
            return "Mobile Hotspot Signal"
        }
        val gwDevice = devices.firstOrNull { it.ip == gatewayIp }
        if (gwDevice != null) {
            val name = gwDevice.deviceName.lowercase()
            val isRouterBrand = name.contains("tp-link") ||
                name.contains("tenda") ||
                name.contains("d-link") ||
                name.contains("fiberhome") ||
                name.contains("router")
            if (isRouterBrand) return "Wi-Fi Router Signal"
            if (name.contains("private mac") ||
                name.contains("infinix") ||
                name.contains("tecno") ||
                name.contains("samsung") ||
                name.contains("xiaomi") ||
                name.contains("redmi") ||
                name.contains("oppo") ||
                name.contains("realme") ||
                name.contains("oneplus") ||
                name.contains("vivo") ||
                name.contains("apple") ||
                name.contains("iphone")
            ) {
                return "Mobile Hotspot Signal"
            }
        }
        // Common home/shop router gateway IPs
        if (gatewayIp.endsWith(".1.1") ||
            gatewayIp.endsWith(".0.1") ||
            gatewayIp.endsWith(".10.1") ||
            gatewayIp.endsWith(".100.1") ||
            gatewayIp.endsWith(".18.1")
        ) {
            return "Wi-Fi Router Signal"
        }
        return "Wi-Fi Network"
    }


    fun saveBlockedDeviceInfo(context: Context, mac: String, name: String, block: Boolean) {
        val cleanMac = mac.trim().uppercase()
        if (!cleanMac.contains(":") && !cleanMac.contains(".")) return
        saveBlockedMac(context, cleanMac, block)
        val prefs = context.getSharedPreferences("blocked_devices_prefs", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (block) {
            editor.putString("name_$cleanMac", name.ifBlank { "Unknown Device" })
        } else {
            editor.remove("name_$cleanMac")
        }
        editor.apply()
    }

    fun getBlockedDevicesList(context: Context): List<Pair<String, String>> {
        val prefs = context.getSharedPreferences("blocked_devices_prefs", Context.MODE_PRIVATE)
        val macs = getBlockedMacs(context)
        return macs.sorted().map { mac ->
            val name = prefs.getString("name_$mac", "Blocked Device") ?: "Blocked Device"
            mac to name
        }
    }


    fun saveCustomDeviceName(context: Context, mac: String, customName: String) {
        val cleanMac = mac.trim().uppercase()
        if (!cleanMac.contains(":") && !cleanMac.contains(".")) return
        val prefs = context.getSharedPreferences("custom_device_names_prefs", Context.MODE_PRIVATE)
        val trimmed = customName.trim()
        if (trimmed.isBlank()) {
            prefs.edit().remove(cleanMac).apply()
        } else {
            prefs.edit().putString(cleanMac, trimmed).apply()
        }
    }

    fun getCustomDeviceName(context: Context, mac: String): String {
        val cleanMac = mac.trim().uppercase()
        val prefs = context.getSharedPreferences("custom_device_names_prefs", Context.MODE_PRIVATE)
        return prefs.getString(cleanMac, "") ?: ""
    }

    fun getAllCustomDeviceNames(context: Context): List<Pair<String, String>> {
        val prefs = context.getSharedPreferences("custom_device_names_prefs", Context.MODE_PRIVATE)
        return prefs.all.entries
            .mapNotNull { (mac, name) ->
                val n = name?.toString()?.trim().orEmpty()
                if (mac.isNotBlank() && n.isNotBlank()) mac to n else null
            }
            .sortedBy { it.second.lowercase() }
    }


    fun isValidMacOrIp(entry: String): Boolean {
        val clean = entry.trim().replace("-", ":").uppercase()
        val macRegex = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")
        val ipRegex = Regex("^((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$")
        return macRegex.matches(clean) || ipRegex.matches(clean)
    }


    fun saveDeviceDownloadLimit(context: Context, mac: String, kbps: Int) {
        val cleanMac = mac.trim().uppercase()
        if (!cleanMac.contains(":") && !cleanMac.contains(".")) return
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        if (kbps == -1) {
            prefs.edit().remove("down_$cleanMac").apply()
        } else {
            prefs.edit().putInt("down_$cleanMac", kbps).apply()
        }
    }

    fun getDeviceDownloadLimit(context: Context, mac: String): Int {
        val cleanMac = mac.trim().uppercase()
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        val v = prefs.getInt("down_$cleanMac", -1); return if (v == 0) -1 else v
    }

    fun saveDeviceUploadLimit(context: Context, mac: String, kbps: Int) {
        val cleanMac = mac.trim().uppercase()
        if (!cleanMac.contains(":") && !cleanMac.contains(".")) return
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        if (kbps == -1) {
            prefs.edit().remove("up_$cleanMac").apply()
        } else {
            prefs.edit().putInt("up_$cleanMac", kbps).apply()
        }
    }

    fun getDeviceUploadLimit(context: Context, mac: String): Int {
        val cleanMac = mac.trim().uppercase()
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        val v = prefs.getInt("up_$cleanMac", -1); return if (v == 0) -1 else v
    }


    fun saveMasterDownloadLimit(context: Context, kbps: Int) {
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        if (kbps == -1) prefs.edit().remove("master_down").apply()
        else prefs.edit().putInt("master_down", kbps).apply()
    }

    fun getMasterDownloadLimit(context: Context): Int {
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        val v = prefs.getInt("master_down", -1)
        return if (v == 0) -1 else v
    }

    fun saveMasterUploadLimit(context: Context, kbps: Int) {
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        if (kbps == -1) prefs.edit().remove("master_up").apply()
        else prefs.edit().putInt("master_up", kbps).apply()
    }

    fun getMasterUploadLimit(context: Context): Int {
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        val v = prefs.getInt("master_up", -1)
        return if (v == 0) -1 else v
    }

    fun clearAllSpeedLimits(context: Context) {
        val prefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
    }


    fun createBackupFile(context: Context): Pair<Boolean, String> {
        return try {
            val rootObj = org.json.JSONObject()
            val prefsNames = listOf(
                "blocked_devices_prefs",
                "custom_device_names_prefs",
                "device_speed_limits_prefs",
                "router_creds_prefs"
            )
            for (name in prefsNames) {
                val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                val section = org.json.JSONObject()
                for ((k, v) in prefs.all) {
                    when (v) {
                        is Set<*> -> {
                            val arr = org.json.JSONArray()
                            v.forEach { if (it != null) arr.put(it.toString()) }
                            section.put(k, arr)
                        }
                        is Int, is Long, is Float, is Double, is Boolean, is String -> section.put(k, v)
                    }
                }
                rootObj.put(name, section)
            }
            val filePath = "/sdcard/Download/NetControlSpeed_Backup.json"
            val jsonText = rootObj.toString(2)
            val tmpFile = java.io.File(context.cacheDir, "NetControlSpeed_Backup.json")
            tmpFile.writeText(jsonText, Charsets.UTF_8)
            val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val destFile = java.io.File(downloadsDir, "NetControlSpeed_Backup.json")
            try {
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                tmpFile.copyTo(destFile, overwrite = true)
            } catch (_: Exception) {
                runSu("cp '${tmpFile.absolutePath}' '$filePath' && chmod 644 '$filePath'")
            }
            tmpFile.delete()
            true to destFile.absolutePath
        } catch (e: Exception) {
            false to (e.message ?: "Backup failed")
        }
    }

    fun restoreBackupFile(context: Context): Pair<Boolean, String> {
        return try {
            val filePath = "/sdcard/Download/NetControlSpeed_Backup.json"
            var jsonText = ""
            val directFile = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "NetControlSpeed_Backup.json")
            if (directFile.exists() && directFile.canRead()) {
                jsonText = directFile.readText(Charsets.UTF_8)
            } else {
                jsonText = runSu("cat '$filePath' 2>/dev/null")
            }
            if (jsonText.isBlank()) {
                return false to "Backup file not found in Download folder"
            }
            val rootObj = org.json.JSONObject(jsonText)
            val prefsNames = listOf(
                "blocked_devices_prefs",
                "custom_device_names_prefs",
                "device_speed_limits_prefs",
                "router_creds_prefs"
            )
            for (name in prefsNames) {
                if (!rootObj.has(name)) continue
                val section = rootObj.getJSONObject(name)
                val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                val editor = prefs.edit().clear()
                val keys = section.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = section.get(key)
                    when (value) {
                        is org.json.JSONArray -> {
                            val set = mutableSetOf<String>()
                            for (i in 0 until value.length()) {
                                set.add(value.getString(i))
                            }
                            editor.putStringSet(key, set)
                        }
                        is Int -> editor.putInt(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is String -> editor.putString(key, value)
                        is Long -> editor.putLong(key, value)
                    }
                }
                editor.apply()
            }
            true to "All settings restored successfully"
        } catch (e: Exception) {
            false to (e.message ?: "Restore failed")
        }
    }


    fun restoreBackupFromJson(context: Context, jsonText: String): Pair<Boolean, String> {
        return try {
            if (jsonText.isBlank()) {
                return false to "Selected file is empty"
            }
            val rootObj = org.json.JSONObject(jsonText)
            val prefsNames = listOf(
                "blocked_devices_prefs",
                "custom_device_names_prefs",
                "device_speed_limits_prefs",
                "router_creds_prefs"
            )
            for (name in prefsNames) {
                if (!rootObj.has(name)) continue
                val section = rootObj.getJSONObject(name)
                val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                val editor = prefs.edit().clear()
                val keys = section.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = section.get(key)
                    when (value) {
                        is org.json.JSONArray -> {
                            val set = mutableSetOf<String>()
                            for (i in 0 until value.length()) {
                                set.add(value.getString(i))
                            }
                            editor.putStringSet(key, set)
                        }
                        is Int -> editor.putInt(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is String -> editor.putString(key, value)
                        is Long -> editor.putLong(key, value)
                    }
                }
                editor.apply()
            }
            true to "All settings restored successfully"
        } catch (e: Exception) {
            false to (e.message ?: "Invalid backup file")
        }
    }


    private val firstSeenByMac = mutableMapOf<String, Long>()

    fun updateAndGetConnectedSeconds(activeMacs: Set<String>): Map<String, Long> {
        val now = System.currentTimeMillis()
        val upperActive = activeMacs.map { it.trim().uppercase() }.toSet()
        // Remove disconnected devices so timer resets on reconnect
        firstSeenByMac.keys.retainAll(upperActive)
        val result = mutableMapOf<String, Long>()
        for (mac in upperActive) {
            if (mac.isBlank()) continue
            val start = firstSeenByMac.getOrPut(mac) { now }
            result[mac] = ((now - start) / 1000L).coerceAtLeast(0L)
        }
        return result
    }

    fun formatDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        val hrs = s / 3600L
        val mins = (s % 3600L) / 60L
        val secs = s % 60L
        return when {
            hrs > 0L -> String.format("%dh %02dm %02ds", hrs, mins, secs)
            mins > 0L -> String.format("%dm %02ds", mins, secs)
            else -> "${secs}s"
        }
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        return when {
            b >= 1024.0 * 1024.0 * 1024.0 -> String.format("%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
            b >= 1024.0 * 1024.0 -> String.format("%.1f MB", b / (1024.0 * 1024.0))
            b >= 1024.0 -> String.format("%.0f KB", b / 1024.0)
            else -> "${bytes.coerceAtLeast(0L)} B"
        }
    }

    private fun getIpv6NeighborsByIpv4(ips: List<String>): Map<String, List<String>> {
        val ipSet = ips.map { it.trim() }.toSet()
        val macToIpv4 = mutableMapOf<String, String>()
        val neigh4 = runSu("ip -4 neigh show 2>/dev/null")
        for (line in neigh4.lines()) {
            if (!line.contains("lladdr")) continue
            val parts = line.trim().split(Regex("\\s+"))
            val ipv4 = parts.getOrNull(0)?.trim() ?: continue
            val idx = parts.indexOf("lladdr")
            val mac = if (idx != -1) parts.getOrNull(idx + 1)?.trim()?.uppercase() ?: "" else ""
            if (ipSet.contains(ipv4) && mac.contains(":")) {
                macToIpv4[mac] = ipv4
            }
        }
        val ipv4ToIpv6 = mutableMapOf<String, MutableList<String>>()
        val neigh6 = runSu("ip -6 neigh show 2>/dev/null")
        for (line in neigh6.lines()) {
            if (!line.contains("lladdr") || line.contains("FAILED")) continue
            val parts = line.trim().split(Regex("\\s+"))
            val ipv6 = parts.getOrNull(0)?.trim() ?: continue
            if (!ipv6.contains(":") || ipv6.startsWith("fe80:", ignoreCase = true)) continue
            val idx = parts.indexOf("lladdr")
            val mac = if (idx != -1) parts.getOrNull(idx + 1)?.trim()?.uppercase() ?: "" else ""
            val ipv4 = macToIpv4[mac] ?: continue
            val list = ipv4ToIpv6.getOrPut(ipv4) { mutableListOf() }
            if (!list.contains(ipv6)) list.add(ipv6)
        }
        return ipv4ToIpv6
    }

    fun ensureAccountingRules(ips: List<String>) {
        disableTetheringOffload()
        // IPv4 accounting in mangle POSTROUTING + filter FORWARD fallback
        runSu("iptables -t mangle -N NCS_ACCT 2>/dev/null || true")
        val checkPre = runSu("iptables -t mangle -C POSTROUTING -j NCS_ACCT 2>/dev/null && echo OK || echo MISSING")
        if (!checkPre.contains("OK")) {
            runSu("iptables -t mangle -I POSTROUTING 1 -j NCS_ACCT 2>/dev/null || true")
        }
        runSu("iptables -N NCS_ACCT 2>/dev/null || true")
        val checkFilter = runSu("iptables -C FORWARD -j NCS_ACCT 2>/dev/null && echo OK || echo MISSING")
        if (!checkFilter.contains("OK")) {
            runSu("iptables -I FORWARD 1 -j NCS_ACCT 2>/dev/null || true")
        }
        // IPv6 accounting in mangle POSTROUTING (captures YouTube/Facebook/WhatsApp IPv6 data)
        runSu("ip6tables -t mangle -N NCS_ACCT6 2>/dev/null || true")
        val checkV6 = runSu("ip6tables -t mangle -C POSTROUTING -j NCS_ACCT6 2>/dev/null && echo OK || echo MISSING")
        if (!checkV6.contains("OK")) {
            runSu("ip6tables -t mangle -I POSTROUTING 1 -j NCS_ACCT6 2>/dev/null || true")
        }
        val cmd4 = StringBuilder()
        for (ip in ips) {
            val cleanIp = ip.trim()
            if (!cleanIp.contains(".")) continue
            cmd4.append("iptables -t mangle -C NCS_ACCT -d $cleanIp -j RETURN 2>/dev/null || iptables -t mangle -A NCS_ACCT -d $cleanIp -j RETURN; ")
            cmd4.append("iptables -t mangle -C NCS_ACCT -s $cleanIp -j RETURN 2>/dev/null || iptables -t mangle -A NCS_ACCT -s $cleanIp -j RETURN; ")
            cmd4.append("iptables -C NCS_ACCT -d $cleanIp -j RETURN 2>/dev/null || iptables -A NCS_ACCT -d $cleanIp -j RETURN; ")
            cmd4.append("iptables -C NCS_ACCT -s $cleanIp -j RETURN 2>/dev/null || iptables -A NCS_ACCT -s $cleanIp -j RETURN; ")
        }
        if (cmd4.isNotEmpty()) runSu(cmd4.toString())

        val v6Map = getIpv6NeighborsByIpv4(ips)
        val cmd6 = StringBuilder()
        for ((_, v6List) in v6Map) {
            for (v6 in v6List) {
                cmd6.append("ip6tables -t mangle -C NCS_ACCT6 -d $v6 -j RETURN 2>/dev/null || ip6tables -t mangle -A NCS_ACCT6 -d $v6 -j RETURN 2>/dev/null; ")
                cmd6.append("ip6tables -t mangle -C NCS_ACCT6 -s $v6 -j RETURN 2>/dev/null || ip6tables -t mangle -A NCS_ACCT6 -s $v6 -j RETURN 2>/dev/null; ")
            }
        }
        if (cmd6.isNotEmpty()) runSu(cmd6.toString())
    }

    private fun parseIptablesAccounting(out: String): Pair<Map<String, Long>, Map<String, Long>> {
        val downMap = mutableMapOf<String, Long>()
        val upMap = mutableMapOf<String, Long>()
        for (line in out.lines()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size >= 9) {
                val bytes = parts[1].toLongOrNull() ?: continue
                val src = parts[7].trim()
                val dst = parts[8].trim()
                if (dst != "0.0.0.0/0" && dst.contains(".")) {
                    downMap[dst] = (downMap[dst] ?: 0L) + bytes
                }
                if (src != "0.0.0.0/0" && src.contains(".")) {
                    upMap[src] = (upMap[src] ?: 0L) + bytes
                }
            }
        }
        return downMap to upMap
    }

    private fun parseIp6tablesAccounting(out: String): Pair<Map<String, Long>, Map<String, Long>> {
        val downMap = mutableMapOf<String, Long>()
        val upMap = mutableMapOf<String, Long>()
        for (line in out.lines()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size >= 8) {
                val bytes = parts[1].toLongOrNull() ?: continue
                val src = parts[6].trim()
                val dst = parts[7].trim()
                if (dst != "::/0" && dst.contains(":")) {
                    downMap[dst] = (downMap[dst] ?: 0L) + bytes
                }
                if (src != "::/0" && src.contains(":")) {
                    upMap[src] = (upMap[src] ?: 0L) + bytes
                }
            }
        }
        return downMap to upMap
    }

    fun readAccountingBytes(ips: List<String>): Map<String, Pair<Long, Long>> {
        if (ips.isEmpty()) return emptyMap()
        ensureAccountingRules(ips)
        val (mDown, mUp) = parseIptablesAccounting(runSu("iptables -t mangle -L NCS_ACCT -nvx 2>/dev/null"))
        val (fDown, fUp) = parseIptablesAccounting(runSu("iptables -L NCS_ACCT -nvx 2>/dev/null"))
        val (v6Down, v6Up) = parseIp6tablesAccounting(runSu("ip6tables -t mangle -L NCS_ACCT6 -nvx 2>/dev/null"))
        val v6Map = getIpv6NeighborsByIpv4(ips)
        val result = mutableMapOf<String, Pair<Long, Long>>()
        for (ip in ips) {
            var d = maxOf(mDown[ip] ?: 0L, fDown[ip] ?: 0L)
            var u = maxOf(mUp[ip] ?: 0L, fUp[ip] ?: 0L)
            val v6List = v6Map[ip].orEmpty()
            for (v6 in v6List) {
                d += v6Down[v6] ?: 0L
                u += v6Up[v6] ?: 0L
            }
            result[ip] = d to u
        }
        return result
    }


    fun resetAllDataUsageCounters() {
        runSu(
            "iptables -t mangle -Z NCS_ACCT 2>/dev/null || true; " +
            "iptables -Z NCS_ACCT 2>/dev/null || true; ip6tables -t mangle -Z NCS_ACCT6 2>/dev/null || true; ip6tables -Z NCS_ACCT6 2>/dev/null || true"
        )
    }

}
