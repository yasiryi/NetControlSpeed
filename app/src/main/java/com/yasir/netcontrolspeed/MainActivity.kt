package com.yasir.netcontrolspeed

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val SkyBluePrimary = Color(0xFF0288D1)
private val SkyBlueLight = Color(0xFFE1F5FE)
private val SkyBlueCard = Color(0xFFFFFFFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val themePrefs = remember { getSharedPreferences("app_state_prefs", Context.MODE_PRIVATE) }
            var isDarkMode by remember { mutableStateOf(themePrefs.getBoolean("dark_mode", false)) }

            val colorScheme = if (isDarkMode) {
                darkColorScheme(
                    primary = Color(0xFF0288D1),
                    background = Color(0xFF121212),
                    surface = Color(0xFF1E1E1E),
                    onPrimary = Color.White,
                    onBackground = Color(0xFFECEFF1),
                    onSurface = Color(0xFFECEFF1)
                )
            } else {
                lightColorScheme(
                    primary = SkyBluePrimary,
                    background = SkyBlueLight,
                    surface = SkyBlueCard
                )
            }

            MaterialTheme(colorScheme = colorScheme) {
                var isRootGranted by remember { mutableStateOf(false) }

                if (!isRootGranted) {
                    RootPermissionGateScreen(
                        onRootGranted = { isRootGranted = true }
                    )
                } else {
                    NetControlSpeedScreen(
                        isDarkMode = isDarkMode,
                        onToggleDarkMode = { nextDark ->
                            isDarkMode = nextDark
                            themePrefs.edit().putBoolean("dark_mode", nextDark).apply()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun RootPermissionGateScreen(onRootGranted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Grant Root permission first to continue") }
    var isError by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Root Required",
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Net Control Speed",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF01579B)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    fontSize = 14.sp,
                    color = if (isError) Color(0xFFC62828) else Color.Gray,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(22.dp))
                Button(
                    onClick = {
                        checking = true
                        isError = false
                        message = "Checking root permission..."
                        scope.launch {
                            val granted = withContext(Dispatchers.IO) {
                                RootController.isRootAvailable()
                            }
                            checking = false
                            if (granted) {
                                onRootGranted()
                            } else {
                                isError = true
                                message = "Root permission denied. Please allow in Magisk/Superuser and try again."
                            }
                        }
                    },
                    enabled = !checking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary)
                ) {
                    if (checking) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = "Grant Root Permission",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetControlSpeedScreen(
    isDarkMode: Boolean = false,
    onToggleDarkMode: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf(0) } // 0 = Hotspot, 1 = Wi-Fi, 2 = Router Auto
    val tabs = listOf("Hotspot", "Wi-Fi", "Router Auto")

    var iface by remember { mutableStateOf("ap0") }
    var gatewayIp by remember { mutableStateOf("") }
    var connectionType by remember { mutableStateOf("") }
    var routerIpNoRoot by remember { mutableStateOf("") }
    var devices by remember { mutableStateOf(listOf<ConnectedDevice>()) }
    var statusText by remember { mutableStateOf("Tap Refresh to scan devices") }
    var isScanning by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf(0) }
    val appPrefs = remember { context.getSharedPreferences("app_state_prefs", Context.MODE_PRIVATE) }
    var isServiceRunning by remember { mutableStateOf(appPrefs.getBoolean("service_running", true)) }
    var showBlockedDialog by remember { mutableStateOf(false) }
    var blockedList by remember { mutableStateOf(RootController.getBlockedDevicesList(context)) }
    var masterDownKbps by remember { mutableStateOf(RootController.getMasterDownloadLimit(context)) }
    var masterUpKbps by remember { mutableStateOf(RootController.getMasterUploadLimit(context)) }
    var savedNamesList by remember { mutableStateOf(RootController.getAllCustomDeviceNames(context)) }
    var manualMacInput by remember { mutableStateOf("") }
    var manualNameInput by remember { mutableStateOf("") }
    var saveNameMacInput by remember { mutableStateOf("") }
    var saveNameCustomInput by remember { mutableStateOf("") }

    fun refreshDevices(tab: Int = selectedTab) {
        if (tab == 2) {
            routerIpNoRoot = RootController.detectRouterGatewayNoRoot(context)
            return
        }
        if (isScanning || !isServiceRunning) return
        scope.launch {
            isScanning = true
            scanProgress = 1
            statusText = "Scanning devices..."
            val progressJob = launch {
                while (scanProgress < 92) {
                    delay(120)
                    scanProgress = (scanProgress + if (scanProgress < 50) 4 else 2).coerceAtMost(92)
                }
            }
            val result = withContext(Dispatchers.IO) {
                val detected = if (tab == 0) {
                    RootController.detectHotspotInterface()
                } else {
                    RootController.detectWifiInterface()
                }
                if (tab == 0 && detected.isBlank()) {
                    Triple("", "", emptyList())
                } else {
                    val gw = if (tab == 1) {
                        RootController.getGatewayIp(detected).ifBlank {
                            RootController.detectRouterGatewayNoRoot(context)
                        }
                    } else ""
                    val blockedMacs = RootController.getBlockedMacs(context)
                    val rawList = RootController.getConnectedDevices(
                        iface = detected,
                        doPingScan = true,
                        excludeGateway = (tab == 1),
                        knownGatewayIp = gw
                    )
                    val durationMap = RootController.updateAndGetConnectedSeconds(rawList.map { it.mac }.toSet())
                    val usageMap = if (tab == 0) RootController.readAccountingBytes(rawList.map { it.ip }) else emptyMap()
                    val list = rawList.map { dev ->
                        val isBlk = blockedMacs.contains(dev.mac.trim().uppercase()) || blockedMacs.contains(dev.ip.trim())
                        if (isBlk) {
                            RootController.setDeviceBlocked(dev.ip, dev.mac, true)
                        }
                        val mDown = RootController.getMasterDownloadLimit(context)
                        val mUp = RootController.getMasterUploadLimit(context)
                        val rawDown = RootController.getDeviceDownloadLimit(context, dev.mac)
                        val rawUp = RootController.getDeviceUploadLimit(context, dev.mac)
                        val savedDown = if (rawDown != -1) rawDown else mDown
                        val savedUp = if (rawUp != -1) rawUp else mUp
                        if (tab == 0 && !isBlk) {
                            if (savedDown != -1) RootController.setDeviceDownloadLimit(detected, dev.ip, savedDown)
                            if (savedUp != -1) RootController.setDeviceUploadLimit(detected, dev.ip, savedUp)
                        }
                        val customName = RootController.getCustomDeviceName(context, dev.mac)
                        val displayName = if (customName.isNotBlank()) customName else dev.deviceName
                        val (downBytes, upBytes) = usageMap[dev.ip] ?: (0L to 0L)
                        val secs = durationMap[dev.mac.trim().uppercase()] ?: 0L
                        dev.copy(
                            deviceName = displayName,
                            downloadLimitKbps = savedDown,
                            uploadLimitKbps = savedUp,
                            isBlocked = isBlk,
                            connectedSeconds = secs,
                            downloadedBytes = downBytes,
                            uploadedBytes = upBytes
                        )
                    }
                    Triple(detected, gw, list)
                }
            }
            iface = result.first
            gatewayIp = result.second
            devices = result.third
            connectionType = if (tab == 1) {
                RootController.detectConnectionType(result.second, result.third)
            } else {
                ""
            }
            progressJob.cancel()
            scanProgress = 100
            delay(250)
            isScanning = false
            statusText = if (tab == 0 && result.first.isBlank()) {
                "Hotspot is OFF (No active hotspot interface)"
            } else if (result.third.isEmpty()) {
                "No devices found ($iface)"
            } else {
                val modeLabel = if (tab == 0) "Hotspot" else "Wi-Fi"
                "${result.third.size} $modeLabel devices ($iface)"
            }
        }
    }

    val restoreFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val (ok, msg) = withContext(Dispatchers.IO) {
                    try {
                        val jsonText = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() } ?: ""
                        RootController.restoreBackupFromJson(context, jsonText)
                    } catch (e: Exception) {
                        false to (e.message ?: "Could not read selected file")
                    }
                }
                if (ok) {
                    blockedList = RootController.getBlockedDevicesList(context)
                    savedNamesList = RootController.getAllCustomDeviceNames(context)
                    refreshDevices(selectedTab)
                }
                Toast.makeText(
                    context,
                    if (ok) "Restored! All settings applied." else "Error: $msg",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // Live 1-second timer + 2-second accurate MB accounting update while Hotspot/Wi-Fi tab is open
    LaunchedEffect(selectedTab, isServiceRunning) {
        if (!isServiceRunning || (selectedTab != 0 && selectedTab != 1)) return@LaunchedEffect
        var tick = 0
        while (true) {
            delay(1_000L)
            tick++
            if (devices.isNotEmpty() && !isScanning) {
                val activeMacs = devices.map { it.mac }.toSet()
                val durMap = RootController.updateAndGetConnectedSeconds(activeMacs)
                if (selectedTab == 0 && tick % 2 == 0) {
                    val usageMap = withContext(Dispatchers.IO) {
                        RootController.readAccountingBytes(devices.map { it.ip })
                    }
                    devices = devices.map { dev ->
                        val secs = durMap[dev.mac.trim().uppercase()] ?: dev.connectedSeconds
                        val (downB, upB) = usageMap[dev.ip] ?: (dev.downloadedBytes to dev.uploadedBytes)
                        dev.copy(
                            connectedSeconds = secs,
                            downloadedBytes = maxOf(dev.downloadedBytes, downB),
                            uploadedBytes = maxOf(dev.uploadedBytes, upB)
                        )
                    }
                } else {
                    devices = devices.map { dev ->
                        val secs = durMap[dev.mac.trim().uppercase()] ?: (dev.connectedSeconds + 1L)
                        dev.copy(connectedSeconds = secs)
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (isServiceRunning) {
            HotspotGuardService.start(context)
        }
    }
    LaunchedEffect(selectedTab, isServiceRunning) {
        if (!isServiceRunning) {
            statusText = "App Stopped (Tap Power icon to Start)"
            return@LaunchedEffect
        }
        refreshDevices(selectedTab)
        if (selectedTab == 0 || selectedTab == 1) {
            while (true) {
                delay(10_000L)
                if (!isScanning && isServiceRunning) {
                    val result = withContext(Dispatchers.IO) {
                        val detected = if (selectedTab == 0) {
                            RootController.detectHotspotInterface()
                        } else {
                            RootController.detectWifiInterface()
                        }
                        if (selectedTab == 0 && detected.isBlank()) {
                            Triple("", "", emptyList())
                        } else {
                            val gw = if (selectedTab == 1) {
                                RootController.getGatewayIp(detected).ifBlank {
                                    RootController.detectRouterGatewayNoRoot(context)
                                }
                            } else ""
                            val blockedMacs = RootController.getBlockedMacs(context)
                            val rawList = RootController.getConnectedDevices(
                                iface = detected,
                                doPingScan = true,
                                excludeGateway = (selectedTab == 1),
                                knownGatewayIp = gw
                            )
                            val durationMap = RootController.updateAndGetConnectedSeconds(rawList.map { it.mac }.toSet())
                            val usageMap = if (selectedTab == 0) RootController.readAccountingBytes(rawList.map { it.ip }) else emptyMap()
                            val list = rawList.map { dev ->
                                val isBlk = blockedMacs.contains(dev.mac.trim().uppercase()) || blockedMacs.contains(dev.ip.trim())
                                val mDown = RootController.getMasterDownloadLimit(context)
                                val mUp = RootController.getMasterUploadLimit(context)
                                val rawDown = RootController.getDeviceDownloadLimit(context, dev.mac)
                                val rawUp = RootController.getDeviceUploadLimit(context, dev.mac)
                                val savedDown = if (rawDown != -1) rawDown else mDown
                                val savedUp = if (rawUp != -1) rawUp else mUp
                                val customName = RootController.getCustomDeviceName(context, dev.mac)
                                val displayName = if (customName.isNotBlank()) customName else dev.deviceName
                                val (downBytes, upBytes) = usageMap[dev.ip] ?: (0L to 0L)
                                val secs = durationMap[dev.mac.trim().uppercase()] ?: 0L
                                dev.copy(
                                    deviceName = displayName,
                                    downloadLimitKbps = savedDown,
                                    uploadLimitKbps = savedUp,
                                    isBlocked = isBlk,
                                    connectedSeconds = secs,
                                    downloadedBytes = downBytes,
                                    uploadedBytes = upBytes
                                )
                            }
                            Triple(detected, gw, list)
                        }
                    }
                    if (!isScanning) {
                        iface = result.first
                        gatewayIp = result.second
                        devices = result.third
                        connectionType = if (selectedTab == 1) {
                            RootController.detectConnectionType(result.second, result.third)
                        } else ""
                        statusText = if (selectedTab == 0 && result.first.isBlank()) {
                            "Hotspot is OFF (No active hotspot interface)"
                        } else if (result.third.isEmpty()) {
                            "No devices found ($iface)"
                        } else {
                            val modeLabel = if (selectedTab == 0) "Hotspot" else "Wi-Fi"
                            "${result.third.size} $modeLabel devices ($iface)"
                        }
                    }
                }
            }
        }
    }

    if (showBlockedDialog) {
        Dialog(
            onDismissRequest = { showBlockedDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = "Settings & Blocked (${blockedList.size})",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { showBlockedDialog = false }) {
                                Icon(
                                    imageVector = Icons.Default.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White
                                )
                            }
                        },
                        actions = {
                            TextButton(onClick = {
                                val toClear = blockedList
                                RootController.clearAllBlockedMacs(context)
                                RootController.clearAllSpeedLimits(context)
                                masterDownKbps = -1
                                masterUpKbps = -1
                                HotspotGuardService.stop(context)
                                scope.launch(Dispatchers.IO) {
                                    if (iface.isNotBlank()) {
                                        RootController.resetAll(iface)
                                    }
                                    toClear.forEach { (mac, _) ->
                                        RootController.setDeviceBlocked("", mac, false)
                                    }
                                }
                                blockedList = emptyList()
                                devices = devices.map { it.copy(downloadLimitKbps = -1, uploadLimitKbps = -1, isBlocked = false) }
                                statusText = if (iface.isNotBlank()) "All limits & blocks reset ($iface)" else "All limits & blocks reset"
                                Toast.makeText(context, "Reset All completed", Toast.LENGTH_SHORT).show()
                            }) {
                                Text("Reset All", color = Color(0xFFFFCDD2), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = SkyBluePrimary)
                    )
                }
            ) { dialogPadding ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(dialogPadding)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    // 0. Theme Mode (Dark / Light) Switch
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isDarkMode) Icons.Default.DarkMode else Icons.Default.LightMode,
                                        contentDescription = "Theme Mode",
                                        tint = SkyBluePrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column {
                                        Text(
                                            text = if (isDarkMode) "Dark Mode" else "Light Mode",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Switch between Light and Dark theme",
                                            fontSize = 11.sp,
                                            color = Color.Gray
                                        )
                                    }
                                }
                                Switch(
                                    checked = isDarkMode,
                                    onCheckedChange = { onToggleDarkMode(it) }
                                )
                            }
                        }
                    }

                    // 1. Backup & Restore section
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Backup & Restore (Download Folder)",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF01579B)
                                )
                                Text(
                                    text = "File: Download/NetControlSpeed_Backup.json",
                                    fontSize = 11.sp,
                                    color = Color.DarkGray
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                val (ok, msg) = withContext(Dispatchers.IO) {
                                                    RootController.createBackupFile(context)
                                                }
                                                Toast.makeText(
                                                    context,
                                                    if (ok) "Backup saved: $msg" else "Error: $msg",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                                        contentPadding = PaddingValues(vertical = 10.dp)
                                    ) {
                                        Text("Backup", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            restoreFilePickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(vertical = 10.dp)
                                    ) {
                                        Text("Restore", color = Color(0xFF01579B), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    // 2. Add Custom Device Name Form
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Saved Device Names (${savedNamesList.size})",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF01579B)
                                )
                                OutlinedTextField(
                                    value = saveNameMacInput,
                                    onValueChange = { saveNameMacInput = it },
                                    label = { Text("MAC Address (e.g. AA:BB:CC:DD:EE:FF)", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = saveNameCustomInput,
                                    onValueChange = { saveNameCustomInput = it },
                                    label = { Text("Device Name", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        val cleanMac = saveNameMacInput.trim().replace("-", ":").uppercase()
                                        val cleanName = saveNameCustomInput.trim()
                                        if (!RootController.isValidMacOrIp(cleanMac)) {
                                            Toast.makeText(context, "Enter valid MAC address", Toast.LENGTH_SHORT).show()
                                        } else if (cleanName.isBlank()) {
                                            Toast.makeText(context, "Enter a device name", Toast.LENGTH_SHORT).show()
                                        } else {
                                            RootController.saveCustomDeviceName(context, cleanMac, cleanName)
                                            savedNamesList = RootController.getAllCustomDeviceNames(context)
                                            devices = devices.map { dev ->
                                                if (dev.mac.equals(cleanMac, ignoreCase = true) || dev.ip == cleanMac) {
                                                    dev.copy(deviceName = cleanName)
                                                } else dev
                                            }
                                            saveNameMacInput = ""
                                            saveNameCustomInput = ""
                                            Toast.makeText(context, "Saved name: $cleanName", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                                    contentPadding = PaddingValues(vertical = 10.dp)
                                ) {
                                    Text("Save Device Name", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // 3. Saved Device Names List (scrolls seamlessly with full screen)
                    if (savedNamesList.isEmpty()) {
                        item {
                            Text(
                                text = "No custom device names saved yet.",
                                color = Color.Gray,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    } else {
                        itemsIndexed(savedNamesList) { _, item ->
                            val (mac, name) = item
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF01579B),
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "MAC: $mac",
                                            fontSize = 11.sp,
                                            color = Color.DarkGray
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboard.setPrimaryClip(ClipData.newPlainText("MAC Address", mac))
                                                Toast.makeText(context, "MAC copied: $mac", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ContentCopy,
                                                contentDescription = "Copy MAC",
                                                tint = SkyBluePrimary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                RootController.saveCustomDeviceName(context, mac, "")
                                                savedNamesList = RootController.getAllCustomDeviceNames(context)
                                                Toast.makeText(context, "Removed name: $name", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = "Delete Saved Name",
                                                tint = Color(0xFFC62828),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Add New MAC Address to Auto-Block Form
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Add MAC to Auto-Block (${blockedList.size})",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF01579B)
                                )
                                OutlinedTextField(
                                    value = manualMacInput,
                                    onValueChange = { manualMacInput = it },
                                    label = { Text("MAC or IP (e.g. 192.168.1.5)", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = manualNameInput,
                                    onValueChange = { manualNameInput = it },
                                    label = { Text("Device Name (Optional)", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        val normalizedEntry = manualMacInput.trim().replace("-", ":").uppercase()
                                        if (!RootController.isValidMacOrIp(normalizedEntry)) {
                                            Toast.makeText(
                                                context,
                                                "Enter valid MAC or IP address",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } else {
                                            val isIp = normalizedEntry.contains(".")
                                            val finalName = manualNameInput.trim().ifBlank { if (isIp) "Manual IP Block" else "Manual MAC Block" }
                                            RootController.saveBlockedDeviceInfo(context, normalizedEntry, finalName, true)
                                            scope.launch(Dispatchers.IO) {
                                                if (isIp) {
                                                    val matchedMac = devices.firstOrNull { it.ip == normalizedEntry }?.mac ?: ""
                                                    RootController.setDeviceBlocked(normalizedEntry, matchedMac, true)
                                                } else {
                                                    val matchedIp = devices.firstOrNull { it.mac.equals(normalizedEntry, ignoreCase = true) }?.ip ?: ""
                                                    RootController.setDeviceBlocked(matchedIp, normalizedEntry, true)
                                                }
                                            }
                                            blockedList = RootController.getBlockedDevicesList(context)
                                            devices = devices.map { dev ->
                                                if (dev.mac.equals(normalizedEntry, ignoreCase = true) || dev.ip == normalizedEntry) {
                                                    dev.copy(isBlocked = true)
                                                } else dev
                                            }
                                            manualMacInput = ""
                                            manualNameInput = ""
                                            Toast.makeText(context, "Added & Blocked: $normalizedEntry", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                                    contentPadding = PaddingValues(vertical = 10.dp)
                                ) {
                                    Text("Add & Block MAC", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // 5. Blocked Devices List (scrolls seamlessly with full screen)
                    if (blockedList.isEmpty()) {
                        item {
                            Text(
                                text = "No blocked MAC addresses saved yet.",
                                color = Color.Gray,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    } else {
                        itemsIndexed(blockedList) { _, item ->
                            val (mac, name) = item
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF01579B),
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "MAC: $mac",
                                            fontSize = 11.sp,
                                            color = Color.DarkGray
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboard.setPrimaryClip(ClipData.newPlainText("MAC Address", mac))
                                                Toast.makeText(context, "MAC copied: $mac", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ContentCopy,
                                                contentDescription = "Copy MAC",
                                                tint = SkyBluePrimary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                RootController.saveBlockedDeviceInfo(context, mac, name, false)
                                                scope.launch(Dispatchers.IO) {
                                                    RootController.setDeviceBlocked("", mac, false)
                                                }
                                                blockedList = RootController.getBlockedDevicesList(context)
                                                devices = devices.map { dev ->
                                                    if (dev.mac.equals(mac, ignoreCase = true)) dev.copy(isBlocked = false) else dev
                                                }
                                                Toast.makeText(context, "Unblocked: $name", Toast.LENGTH_SHORT).show()
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text("Unblock", fontSize = 12.sp, color = Color(0xFFC62828), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 6. Bottom Close Button
                    item {
                        Button(
                            onClick = { showBlockedDialog = false },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                            contentPadding = PaddingValues(vertical = 12.dp)
                        ) {
                            Text("Close", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Net Control Speed", color = Color.White, fontWeight = FontWeight.Bold) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SkyBluePrimary),
                    actions = {
                        IconButton(onClick = {
                            val nextState = !isServiceRunning
                            isServiceRunning = nextState
                            appPrefs.edit().putBoolean("service_running", nextState).apply()
                            if (nextState) {
                                HotspotGuardService.start(context)
                                Toast.makeText(context, "All services started!", Toast.LENGTH_SHORT).show()
                                refreshDevices(selectedTab)
                            } else {
                                HotspotGuardService.stop(context)
                                statusText = "App Stopped (Tap Power icon to Start)"
                                Toast.makeText(context, "All background services stopped!", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Default.PowerSettingsNew,
                                contentDescription = if (isServiceRunning) "Stop All Services" else "Start All Services",
                                tint = if (isServiceRunning) Color(0xFF69F0AE) else Color(0xFFFF8A80)
                            )
                        }
                        IconButton(onClick = {
                            blockedList = RootController.getBlockedDevicesList(context)
                            savedNamesList = RootController.getAllCustomDeviceNames(context)
                            showBlockedDialog = true
                        }) {
                            Icon(Icons.Default.Settings, contentDescription = "Blocked List", tint = Color.White)
                        }
                        val infiniteTransition = rememberInfiniteTransition(label = "refresh_spin")
                        val spinAngle by infiniteTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 800, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart
                            ),
                            label = "spin_angle"
                        )
                        IconButton(
                            onClick = { refreshDevices() },
                            enabled = !isScanning
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh",
                                tint = Color.White,
                                modifier = Modifier.rotate(if (isScanning) spinAngle else 0f)
                            )
                        }
                    }
                )
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = SkyBluePrimary,
                    contentColor = Color.White
                ) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            text = {
                                Text(
                                    text = title,
                                    fontSize = 13.sp,
                                    fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Normal,
                                    color = Color.White
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { padding ->
        if (selectedTab == 2) {
            RouterInAppWebViewTab(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(padding),
                routerIp = routerIpNoRoot,
                onDetect = { routerIpNoRoot = RootController.detectRouterGatewayNoRoot(context) }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(padding)
                    .padding(12.dp)
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(statusText, fontWeight = FontWeight.Medium, color = Color(0xFF01579B))
                                if (isScanning) {
                                    Text(
                                        text = "${scanProgress}%",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SkyBluePrimary
                                    )
                                }
                            }
                            if (isScanning) {
                                val animatedProgress by animateFloatAsState(
                                    targetValue = (scanProgress / 100f).coerceIn(0.01f, 1f),
                                    animationSpec = tween(durationMillis = 150, easing = LinearEasing),
                                    label = "scan_progress"
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { animatedProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = SkyBluePrimary,
                                    trackColor = SkyBlueLight
                                )
                            }
                            if (selectedTab == 0 && devices.isNotEmpty()) {
                                val totalDown = devices.sumOf { it.downloadedBytes }
                                val totalUp = devices.sumOf { it.uploadedBytes }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Total: ${RootController.formatBytes(totalDown)} Down  |  ${RootController.formatBytes(totalUp)} Up",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF00838F),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                                    )
                                    Surface(
                                        onClick = {
                                            scope.launch(Dispatchers.IO) {
                                                RootController.resetAllDataUsageCounters()
                                            }
                                            devices = devices.map {
                                                it.copy(downloadedBytes = 0L, uploadedBytes = 0L)
                                            }
                                            Toast.makeText(context, "All devices MB reset to 0!", Toast.LENGTH_SHORT).show()
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFFE53935)
                                    ) {
                                        Text(
                                            text = "Reset All MBs",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                            if (selectedTab == 1 && gatewayIp.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                val badgeColor = if (connectionType.contains("Hotspot", ignoreCase = true)) {
                                    Color(0xFFE65100)
                                } else {
                                    Color(0xFF0277BD)
                                }
                                Text(
                                    text = "$connectionType ($gatewayIp)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor
                                )
                            }
                        }
                        if (selectedTab == 1 && connectionType.isNotBlank()) {
                            val isHotspotSig = connectionType.contains("Hotspot", ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isHotspotSig) Color(0xFFFFF3E0) else Color(0xFFE1F5FE)
                            ) {
                                Text(
                                    text = if (isHotspotSig) "Mobile Hotspot" else "Wi-Fi Router",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isHotspotSig) Color(0xFFE65100) else Color(0xFF0277BD),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                if (selectedTab == 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    MasterSpeedControlCard(
                        masterDownKbps = masterDownKbps,
                        masterUpKbps = masterUpKbps,
                        onApplyMasterDownload = { kbps ->
                            masterDownKbps = kbps
                            RootController.saveMasterDownloadLimit(context, kbps)
                            val curDevices = devices
                            val limitPrefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
                            val editor = limitPrefs.edit()
                            limitPrefs.all.keys.filter { it.startsWith("down_") }.forEach { editor.remove(it) }
                            editor.apply()
                            curDevices.forEach { dev ->
                                RootController.saveDeviceDownloadLimit(context, dev.mac, kbps)
                            }
                            if (iface.isNotBlank()) {
                                scope.launch(Dispatchers.IO) {
                                    curDevices.filter { !it.isBlocked }.forEach { dev ->
                                        RootController.setDeviceDownloadLimit(iface, dev.ip, kbps)
                                    }
                                }
                            }
                            devices = curDevices.map { it.copy(downloadLimitKbps = kbps) }
                        },
                        onApplyMasterUpload = { kbps ->
                            masterUpKbps = kbps
                            RootController.saveMasterUploadLimit(context, kbps)
                            val curDevices = devices
                            val limitPrefs = context.getSharedPreferences("device_speed_limits_prefs", Context.MODE_PRIVATE)
                            val editor = limitPrefs.edit()
                            limitPrefs.all.keys.filter { it.startsWith("up_") }.forEach { editor.remove(it) }
                            editor.apply()
                            curDevices.forEach { dev ->
                                RootController.saveDeviceUploadLimit(context, dev.mac, kbps)
                            }
                            if (iface.isNotBlank()) {
                                scope.launch(Dispatchers.IO) {
                                    curDevices.filter { !it.isBlocked }.forEach { dev ->
                                        RootController.setDeviceUploadLimit(iface, dev.ip, kbps)
                                    }
                                }
                            }
                            devices = curDevices.map { it.copy(uploadLimitKbps = kbps) }
                        }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(devices) { index, device ->
                        DeviceSlotCard(
                            device = device,
                            showDataUsage = (selectedTab == 0),
                            onApplyDownloadLimit = { kbps ->
                                RootController.saveDeviceDownloadLimit(context, device.mac, kbps)
                                if (selectedTab == 0 && iface.isNotBlank()) {
                                    scope.launch(Dispatchers.IO) {
                                        RootController.setDeviceDownloadLimit(iface, device.ip, kbps)
                                    }
                                }
                                devices = devices.toMutableList().apply {
                                    this[index] = device.copy(downloadLimitKbps = kbps)
                                }
                            },
                            onApplyUploadLimit = { kbps ->
                                RootController.saveDeviceUploadLimit(context, device.mac, kbps)
                                if (selectedTab == 0 && iface.isNotBlank()) {
                                    scope.launch(Dispatchers.IO) {
                                        RootController.setDeviceUploadLimit(iface, device.ip, kbps)
                                    }
                                }
                                devices = devices.toMutableList().apply {
                                    this[index] = device.copy(uploadLimitKbps = kbps)
                                }
                            },
                            onToggleBlock = { block ->
                                RootController.saveBlockedDeviceInfo(context, device.mac, device.deviceName, block)
                                blockedList = RootController.getBlockedDevicesList(context)
                                scope.launch(Dispatchers.IO) {
                                    RootController.setDeviceBlocked(device.ip, device.mac, block)
                                }
                                devices = devices.toMutableList().apply {
                                    this[index] = device.copy(isBlocked = block)
                                }
                            },
                            onRename = { newName ->
                                RootController.saveCustomDeviceName(context, device.mac, newName)
                                savedNamesList = RootController.getAllCustomDeviceNames(context)
                                devices = devices.toMutableList().apply {
                                    this[index] = device.copy(deviceName = newName.ifBlank { device.deviceName })
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun injectAutoFillJs(webView: WebView?, username: String, password: String) {
    if (webView == null || (username.isBlank() && password.isBlank())) return
    val escUser = username.replace("'", "\\'")
    val escPass = password.replace("'", "\\'")
    val js = """
        (function() {
            var passInputs = document.querySelectorAll('input[type="password"]');
            if (passInputs.length > 0) {
                passInputs[0].value = '$escPass';
                passInputs[0].dispatchEvent(new Event('input', { bubbles: true }));
                passInputs[0].dispatchEvent(new Event('change', { bubbles: true }));
            }
            var userInputs = document.querySelectorAll('input[type="text"], input[type="email"], input[name*="user" i], input[id*="user" i], input[name*="name" i]');
            if (userInputs.length > 0) {
                userInputs[0].value = '$escUser';
                userInputs[0].dispatchEvent(new Event('input', { bubbles: true }));
                userInputs[0].dispatchEvent(new Event('change', { bubbles: true }));
            }
        })();
    """.trimIndent()
    webView.evaluateJavascript(js, null)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RouterInAppWebViewTab(
    modifier: Modifier,
    routerIp: String,
    onDetect: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("router_creds_prefs", Context.MODE_PRIVATE) }
    val routerUrl = if (routerIp.isNotBlank()) "http://$routerIp" else ""

    var showWebView by remember(routerIp) { mutableStateOf(routerIp.isNotBlank()) }
    var currentUrl by remember(routerUrl) { mutableStateOf(routerUrl) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    var showCredsDialog by remember { mutableStateOf(false) }
    var savedUser by remember(routerIp) { mutableStateOf(prefs.getString("user_$routerIp", "") ?: "") }
    var savedPass by remember(routerIp) { mutableStateOf(prefs.getString("pass_$routerIp", "") ?: "") }

    fun openInChrome(urlToOpen: String) {
        if (urlToOpen.isBlank()) return
        try {
            val chromeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(urlToOpen)).apply {
                setPackage("com.android.chrome")
            }
            context.startActivity(chromeIntent)
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urlToOpen)))
            } catch (ex: Exception) {
                Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (showCredsDialog) {
        var userInput by remember { mutableStateOf(savedUser) }
        var passInput by remember { mutableStateOf(savedPass) }
        AlertDialog(
            onDismissRequest = { showCredsDialog = false },
            title = { Text("Save Router Login ($routerIp)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = userInput,
                        onValueChange = { userInput = it },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = passInput,
                        onValueChange = { passInput = it },
                        label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    prefs.edit()
                        .putString("user_$routerIp", userInput.trim())
                        .putString("pass_$routerIp", passInput)
                        .apply()
                    savedUser = userInput.trim()
                    savedPass = passInput
                    showCredsDialog = false
                    injectAutoFillJs(webViewRef, savedUser, savedPass)
                    Toast.makeText(context, "Saved & Auto-filled!", Toast.LENGTH_SHORT).show()
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCredsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Column(modifier = modifier.padding(10.dp)) {
        // Top Bar with Router Link + Copy + Open in Chrome (Arrow) + Save/AutoFill
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Router,
                            contentDescription = "Router",
                            tint = SkyBluePrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (currentUrl.isNotBlank()) currentUrl else "No router detected",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (currentUrl.isNotBlank()) Color(0xFF01579B) else Color.Gray,
                            maxLines = 1
                        )
                    }
                    if (currentUrl.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Router URL", currentUrl))
                                Toast.makeText(context, "Link copied: $currentUrl", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy Link",
                                    tint = SkyBluePrimary
                                )
                            }
                            IconButton(onClick = { openInChrome(currentUrl) }) {
                                Icon(
                                    imageVector = Icons.Default.OpenInBrowser,
                                    contentDescription = "Open in Chrome",
                                    tint = SkyBluePrimary
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = {
                            onDetect()
                            showWebView = true
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Text("Detect", color = Color.White, fontSize = 12.sp)
                    }
                    if (routerUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = { showCredsDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Key, contentDescription = "Save Login", modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Login", fontSize = 11.sp)
                        }
                        if (savedUser.isNotBlank() || savedPass.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    injectAutoFillJs(webViewRef, savedUser, savedPass)
                                    Toast.makeText(context, "Auto-filled login!", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text("Auto-Fill", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // In-App WebView for Router Admin Login
        if (showWebView && routerUrl.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                    }
                                    if (savedUser.isNotBlank() || savedPass.isNotBlank()) {
                                        injectAutoFillJs(view, savedUser, savedPass)
                                    }
                                }
                            }
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            webViewRef = this
                            loadUrl(routerUrl)
                        }
                    },
                    update = { webView ->
                        webViewRef = webView
                        if (webView.url == null) {
                            webView.loadUrl(routerUrl)
                        }
                    }
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Connect to any Wi-Fi and tap Detect",
                    color = Color.Gray,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@Composable
fun DeviceSlotCard(
    device: ConnectedDevice,
    showDataUsage: Boolean = false,
    onApplyDownloadLimit: (Int) -> Unit,
    onApplyUploadLimit: (Int) -> Unit,
    onToggleBlock: (Boolean) -> Unit,
    onRename: (String) -> Unit
) {
    val presets = listOf(-1 to "Full", 128 to "128k", 256 to "256k", 512 to "512k", 1024 to "1M")
    var showRenameDialog by remember { mutableStateOf(false) }
    if (showRenameDialog) {
        var nameInput by remember { mutableStateOf(device.deviceName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Set Device Name", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "MAC: ${device.mac}",
                        fontSize = 12.sp,
                        color = Color.Gray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Custom Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRename(nameInput.trim())
                    showRenameDialog = false
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val isDark = MaterialTheme.colorScheme.background == Color(0xFF121212)
    val pillBg = if (isDark) Color(0xFF263238) else Color(0xFFE0F7FA)
    val pillFg = if (isDark) Color(0xFF80DEEA) else Color(0xFF006064)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            val context = LocalContext.current
            // Top Row: Device info (weighted, ellipsis-safe) + Active/Blocked Switch (never pushed off-screen)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = device.deviceName,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0277BD),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        IconButton(
                            onClick = { showRenameDialog = true },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Rename Device",
                                tint = SkyBluePrimary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Text(
                        text = device.ip,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) Color(0xFF81D4FA) else Color(0xFF01579B),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "MAC: ${device.mac}",
                            fontSize = 11.sp,
                            color = Color.Gray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("MAC Address", device.mac))
                                Toast.makeText(context, "MAC copied: ${device.mac}", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy MAC",
                                tint = SkyBluePrimary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
                var localBlocked by remember(device.mac, device.isBlocked) { mutableStateOf(device.isBlocked) }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (localBlocked) "Blocked" else "Active",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (localBlocked) Color(0xFFE53935) else Color(0xFF2E7D32),
                        maxLines = 1
                    )
                    Switch(
                        checked = localBlocked,
                        onCheckedChange = { next ->
                            localBlocked = next
                            onToggleBlock(next)
                        }
                    )
                }
            }

            // Responsive Stats Pill (auto-fits inside card width on every phone)
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = pillBg
            ) {
                if (showDataUsage) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "⏱ ${RootController.formatDuration(device.connectedSeconds)}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pillFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "↓ ${RootController.formatBytes(device.downloadedBytes)}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pillFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "↑ ${RootController.formatBytes(device.uploadedBytes)}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pillFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        text = "⏱ Connected: ${RootController.formatDuration(device.connectedSeconds)}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = pillFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Helper: 1%–100% slider strictly capped under 1 Mbps (1024 Kbps)
            // 100% = Unlimited (-1), 1%–99% = 10 Kbps up to 1014 Kbps (always < 1 Mbps)
            val maxSpeedKbps = 1024f
            fun kbpsToPercent(kbps: Int): Float {
                if (kbps <= 0 || kbps >= 1024) return 100f
                val raw = ((kbps / maxSpeedKbps) * 100f).coerceIn(2f, 98f)
                return ((raw / 2f).toInt() * 2).coerceIn(2, 98).toFloat()
            }
            fun percentToKbps(percent: Int): Int {
                return if (percent >= 100) -1 else ((percent / 100f) * maxSpeedKbps).toInt().coerceIn(20, 1023)
            }
            fun formatSpeedLabel(kbps: Int): String {
                return if (kbps <= 0) "Unlimited" else "$kbps Kbps"
            }

            var dlSliderVal by remember(device.mac, device.downloadLimitKbps) {
                mutableStateOf(kbpsToPercent(device.downloadLimitKbps))
            }
            var ulSliderVal by remember(device.mac, device.uploadLimitKbps) {
                mutableStateOf(kbpsToPercent(device.uploadLimitKbps))
            }

            val dlPercent = dlSliderVal.toInt().coerceIn(1, 100)
            val ulPercent = ulSliderVal.toInt().coerceIn(1, 100)

            val haptic = LocalHapticFeedback.current
            // Download Speed Slider (1% – 100%)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (dlPercent >= 100) "Download: Unlimited" else "Download: ${formatSpeedLabel(percentToKbps(dlPercent))}",
                    fontSize = 11.sp,
                    color = SkyBluePrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$dlPercent%",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = SkyBluePrimary
                )
            }
            Slider(
                value = dlSliderVal,
                onValueChange = { raw ->
                    val snapped = ((raw / 2f).toInt() * 2).coerceIn(2, 100).toFloat()
                    if (snapped != dlSliderVal) {
                        dlSliderVal = snapped
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                },
                onValueChangeFinished = {
                    val p = ((dlSliderVal / 2f).toInt() * 2).coerceIn(2, 100)
                    dlSliderVal = p.toFloat()
                    onApplyDownloadLimit(percentToKbps(p))
                },
                valueRange = 2f..100f,
                steps = 48,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                colors = SliderDefaults.colors(
                    thumbColor = SkyBluePrimary,
                    activeTrackColor = SkyBluePrimary,
                    inactiveTrackColor = if (isDark) Color(0xFF37474F) else Color(0xFFE1F5FE)
                )
            )

            // Upload Speed Slider (1% – 100%)
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (ulPercent >= 100) "Upload: Unlimited" else "Upload: ${formatSpeedLabel(percentToKbps(ulPercent))}",
                    fontSize = 11.sp,
                    color = Color(0xFF00838F),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$ulPercent%",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF00838F)
                )
            }
            Slider(
                value = ulSliderVal,
                onValueChange = { raw ->
                    val snapped = ((raw / 2f).toInt() * 2).coerceIn(2, 100).toFloat()
                    if (snapped != ulSliderVal) {
                        ulSliderVal = snapped
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                },
                onValueChangeFinished = {
                    val p = ((ulSliderVal / 2f).toInt() * 2).coerceIn(2, 100)
                    ulSliderVal = p.toFloat()
                    onApplyUploadLimit(percentToKbps(p))
                },
                valueRange = 2f..100f,
                steps = 48,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF00838F),
                    activeTrackColor = Color(0xFF00838F),
                    inactiveTrackColor = if (isDark) Color(0xFF37474F) else Color(0xFFE0F7FA)
                )
            )
        }
    }
}


@Composable
fun MasterSpeedControlCard(
    masterDownKbps: Int,
    masterUpKbps: Int,
    onApplyMasterDownload: (Int) -> Unit,
    onApplyMasterUpload: (Int) -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background == Color(0xFF121212)
    val haptic = LocalHapticFeedback.current
    val maxSpeedKbps = 1024f
    fun kbpsToPercent(kbps: Int): Float {
        return if (kbps <= 0 || kbps >= 1024) 100f else ((kbps / maxSpeedKbps) * 100f).coerceIn(2f, 98f)
    }
    fun percentToKbps(percent: Int): Int {
        return if (percent >= 100) -1 else ((percent / 100f) * maxSpeedKbps).toInt().coerceIn(20, 1023)
    }
    fun formatSpeedLabel(kbps: Int): String {
        return if (kbps <= 0) "Unlimited" else "$kbps Kbps"
    }

    var dlVal by remember(masterDownKbps) { mutableStateOf(kbpsToPercent(masterDownKbps)) }
    var ulVal by remember(masterUpKbps) { mutableStateOf(kbpsToPercent(masterUpKbps)) }
    val dlPercent = ((dlVal / 2f).toInt() * 2).coerceIn(2, 100)
    val ulPercent = ((ulVal / 2f).toInt() * 2).coerceIn(2, 100)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                text = "Master Speed Control (All Devices)",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDark) Color(0xFF81D4FA) else Color(0xFF01579B)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (dlPercent >= 100) "All Download: Unlimited" else "All Download: ${formatSpeedLabel(percentToKbps(dlPercent))}",
                    fontSize = 11.sp,
                    color = SkyBluePrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "$dlPercent%",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = SkyBluePrimary
                )
            }
            Slider(
                value = dlVal,
                onValueChange = { raw ->
                    val snapped = ((raw / 2f).toInt() * 2).coerceIn(2, 100).toFloat()
                    if (snapped != dlVal) {
                        dlVal = snapped
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                },
                onValueChangeFinished = {
                    val p = ((dlVal / 2f).toInt() * 2).coerceIn(2, 100)
                    dlVal = p.toFloat()
                    onApplyMasterDownload(percentToKbps(p))
                },
                valueRange = 2f..100f,
                steps = 48,
                modifier = Modifier.fillMaxWidth().height(28.dp),
                colors = SliderDefaults.colors(
                    thumbColor = SkyBluePrimary,
                    activeTrackColor = SkyBluePrimary,
                    inactiveTrackColor = if (isDark) Color(0xFF37474F) else Color(0xFFE1F5FE)
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (ulPercent >= 100) "All Upload: Unlimited" else "All Upload: ${formatSpeedLabel(percentToKbps(ulPercent))}",
                    fontSize = 11.sp,
                    color = Color(0xFF00838F),
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "$ulPercent%",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF00838F)
                )
            }
            Slider(
                value = ulVal,
                onValueChange = { raw ->
                    val snapped = ((raw / 2f).toInt() * 2).coerceIn(2, 100).toFloat()
                    if (snapped != ulVal) {
                        ulVal = snapped
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                },
                onValueChangeFinished = {
                    val p = ((ulVal / 2f).toInt() * 2).coerceIn(2, 100)
                    ulVal = p.toFloat()
                    onApplyMasterUpload(percentToKbps(p))
                },
                valueRange = 2f..100f,
                steps = 48,
                modifier = Modifier.fillMaxWidth().height(28.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF00838F),
                    activeTrackColor = Color(0xFF00838F),
                    inactiveTrackColor = if (isDark) Color(0xFF37474F) else Color(0xFFE0F7FA)
                )
            )
        }
    }
}
