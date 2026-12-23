package com.yasir.netcontrolspeed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var message by remember { mutableStateOf("اگلے اسٹیپ پر جانے کے لیے پہلے روٹ پرمیشن دینا ضروری ہے") }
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
                        message = "روٹ پرمیشن چیک ہو رہی ہے..."
                        scope.launch {
                            val granted = withContext(Dispatchers.IO) {
                                RootController.isRootAvailable()
                            }
                            checking = false
                            if (granted) {
                                onRootGranted()
                            } else {
                                isError = true
                                message = "روٹ پرمیشن نہیں ملی! براہِ کرم Magisk/Superuser میں Allow کریں اور دوبارہ دبائیں۔"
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
    val scope = rememberCoroutineScope()
    var iface by remember { mutableStateOf("ap0") }
    var devices by remember { mutableStateOf(listOf<ConnectedDevice>()) }
    var statusText by remember { mutableStateOf("اسکین کرنے کے لیے Refresh دبائیں") }

    fun refreshDevices() {
        scope.launch {
            statusText = "ڈیوائس اسکین ہو رہے ہیں..."
            val result = withContext(Dispatchers.IO) {
                val detected = RootController.detectHotspotInterface()
                val list = RootController.getConnectedDevices(detected)
                detected to list
            }
            iface = result.first
            devices = result.second
            statusText = if (result.second.isEmpty()) {
                "کوئی ڈیوائس کنیکٹ نہیں ملا ($iface)"
            } else {
                "${result.second.size} ڈیوائس جڑے ہیں ($iface)"
            }
        }
    }

    LaunchedEffect(Unit) { refreshDevices() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Net Control Speed", color = Color.White, fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SkyBluePrimary),
                actions = {
                    IconButton(onClick = { refreshDevices() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Color.White)
                    }
                }
            )
        }
    ) { padding ->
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
                    Text(statusText, fontWeight = FontWeight.Medium, color = Color(0xFF01579B))
                    OutlinedButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            RootController.resetAll(iface)
                            withContext(Dispatchers.Main) {
                                devices = devices.map { it.copy(speedLimitKbps = 0, isBlocked = false) }
                                statusText = "تمام لمٹ ری سیٹ ہو گئیں"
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
