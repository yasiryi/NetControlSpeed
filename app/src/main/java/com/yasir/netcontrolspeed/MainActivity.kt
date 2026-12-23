package com.yasir.netcontrolspeed

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SkyBluePrimary = Color(0xFF0288D1)
private val SkyBlueLight = Color(0xFFE1F5FE)
private val SkyBlueCard = Color(0xFFFFFFFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = SkyBluePrimary,
                    background = SkyBlueLight,
                    surface = SkyBlueCard
                )
            ) {
                var isRootGranted by remember { mutableStateOf(false) }

                if (!isRootGranted) {
                    RootPermissionGateScreen(
                        onRootGranted = { isRootGranted = true }
                    )
                } else {
                    NetControlSpeedScreen()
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
            .background(SkyBlueLight)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SkyBlueCard),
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
fun NetControlSpeedScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf(0) } // 0 = Hotspot, 1 = Wi-Fi, 2 = Router Auto
    val tabs = listOf("Hotspot", "Wi-Fi", "Router Auto")

    var iface by remember { mutableStateOf("ap0") }
    var gatewayIp by remember { mutableStateOf("") }
    var routerIpNoRoot by remember { mutableStateOf("") }
    var devices by remember { mutableStateOf(listOf<ConnectedDevice>()) }
    var statusText by remember { mutableStateOf("Tap Refresh to scan devices") }

    fun refreshDevices(tab: Int = selectedTab) {
        if (tab == 2) {
            routerIpNoRoot = RootController.detectRouterGatewayNoRoot(context)
            return
        }
        scope.launch {
            statusText = "Scanning devices..."
            val result = withContext(Dispatchers.IO) {
                val detected = if (tab == 0) {
                    RootController.detectHotspotInterface()
                } else {
                    RootController.detectWifiInterface()
                }
                val gw = if (tab == 1) RootController.getGatewayIp(detected) else ""
                val list = RootController.getConnectedDevices(detected)
                Triple(detected, gw, list)
            }
            iface = result.first
            gatewayIp = result.second
            devices = result.third
            statusText = if (result.third.isEmpty()) {
                "No devices found ($iface)"
            } else {
                val modeLabel = if (tab == 0) "Hotspot" else "Wi-Fi"
                "${result.third.size} $modeLabel devices ($iface)"
            }
        }
    }

    LaunchedEffect(selectedTab) { refreshDevices(selectedTab) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Net Control Speed", color = Color.White, fontWeight = FontWeight.Bold) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SkyBluePrimary),
                    actions = {
                        IconButton(onClick = { refreshDevices() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Color.White)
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
                    .background(SkyBlueLight)
                    .padding(padding),
                routerIp = routerIpNoRoot,
                onDetect = { routerIpNoRoot = RootController.detectRouterGatewayNoRoot(context) }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SkyBlueLight)
                    .padding(padding)
                    .padding(12.dp)
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = SkyBlueCard)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(statusText, fontWeight = FontWeight.Medium, color = Color(0xFF01579B))
                            if (selectedTab == 1 && gatewayIp.isNotBlank()) {
                                Text(
                                    text = "Auto Root • Router: $gatewayIp",
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                        }
                        OutlinedButton(onClick = {
                            scope.launch(Dispatchers.IO) {
                                RootController.resetAll(iface)
                                withContext(Dispatchers.Main) {
                                    devices = devices.map { it.copy(speedLimitKbps = 0, isBlocked = false) }
                                    statusText = "All limits reset ($iface)"
                                }
                            }
                        }) {
                            Text("Reset All")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(devices) { index, device ->
                        DeviceSlotCard(
                            device = device,
                            onApplyLimit = { kbps ->
                                scope.launch(Dispatchers.IO) {
                                    RootController.initTrafficControl(iface)
                                    RootController.setDeviceSpeedLimit(iface, device.ip, kbps)
                                }
                                devices = devices.toMutableList().apply {
                                    this[index] = device.copy(speedLimitKbps = kbps)
                                }
                            },
                            onToggleBlock = { block ->
                                scope.launch(Dispatchers.IO) {
                                    RootController.setDeviceBlocked(device.ip, block)
                                }
                                devices = devices.toMutableList().apply {
                                    this[index] = device.copy(isBlocked = block)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RouterInAppWebViewTab(
    modifier: Modifier,
    routerIp: String,
    onDetect: () -> Unit
) {
    val context = LocalContext.current
    val routerUrl = if (routerIp.isNotBlank()) "http://$routerIp" else ""
    var showWebView by remember(routerIp) { mutableStateOf(routerIp.isNotBlank()) }

    Column(modifier = modifier.padding(10.dp)) {
        // Top Bar with Router Link + Copy Button + Detect Button
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = SkyBlueCard)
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
                            text = if (routerUrl.isNotBlank()) routerUrl else "No router detected",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (routerUrl.isNotBlank()) Color(0xFF01579B) else Color.Gray
                        )
                    }
                    if (routerUrl.isNotBlank()) {
                        IconButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Router URL", routerUrl))
                            Toast.makeText(context, "Link copied: $routerUrl", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy Link",
                                tint = SkyBluePrimary
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            onDetect()
                            showWebView = true
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary)
                    ) {
                        Text("Auto Detect", color = Color.White, fontSize = 12.sp)
                    }
                    if (routerUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Router URL", routerUrl))
                                Toast.makeText(context, "Link copied for browser!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Copy Link", fontSize = 12.sp)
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
                colors = CardDefaults.cardColors(containerColor = SkyBlueCard)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewClient = WebViewClient()
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            loadUrl(routerUrl)
                        }
                    },
                    update = { webView ->
                        if (webView.url != routerUrl) {
                            webView.loadUrl(routerUrl)
                        }
                    }
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SkyBlueLight),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Connect to any Wi-Fi and tap Auto Detect",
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
    onApplyLimit: (Int) -> Unit,
    onToggleBlock: (Boolean) -> Unit
) {
    val presets = listOf(0 to "Full", 128 to "128k", 256 to "256k", 512 to "512k", 1024 to "1M")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SkyBlueCard)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(device.ip, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF01579B))
                    Text("MAC: ${device.mac}", fontSize = 12.sp, color = Color.Gray)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (device.isBlocked) "Blocked" else "Active", fontSize = 12.sp)
                    Spacer(Modifier.width(6.dp))
                    Switch(
                        checked = device.isBlocked,
                        onCheckedChange = { onToggleBlock(it) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (device.speedLimitKbps == 0) "Speed: Unlimited" else "Limit: ${device.speedLimitKbps} kbps",
                fontSize = 13.sp,
                color = SkyBluePrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                presets.forEach { (kbps, label) ->
                    FilterChip(
                        selected = device.speedLimitKbps == kbps,
                        onClick = { onApplyLimit(kbps) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
        }
    }
}
