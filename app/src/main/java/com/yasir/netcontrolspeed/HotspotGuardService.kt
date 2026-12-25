package com.yasir.netcontrolspeed

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.*

class HotspotGuardService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var guardJob: Job? = null
    private val appliedState = mutableMapOf<String, String>()
    private var lastIface = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        startGuardLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        if (guardJob == null || guardJob?.isActive != true) {
            startGuardLoop()
        }
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "netcontrol_guard_channel"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "NetControl Speed Guard",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("Net Control Speed Active")
            .setContentText("Enforcing Download/Upload limits & blocks in background")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build()
        startForeground(1001, notification)
    }

    private fun startGuardLoop() {
        guardJob = serviceScope.launch {
            while (isActive) {
                try {
                    val appPrefs = getSharedPreferences("app_state_prefs", Context.MODE_PRIVATE)
                    val running = appPrefs.getBoolean("service_running", true)
                    if (!running) {
                        appliedState.clear()
                        delay(3_000L)
                        continue
                    }

                    val iface = RootController.detectHotspotInterface()
                    if (iface.isNotBlank()) {
                        if (iface != lastIface) {
                            lastIface = iface
                            appliedState.clear()
                            RootController.disableTetheringOffload()
                        }
                        val blockedMacs = RootController.getBlockedMacs(this@HotspotGuardService)
                        val devices = RootController.getConnectedDevices(
                            iface = iface,
                            doPingScan = false,
                            excludeGateway = false
                        )
                        val activeKeys = mutableSetOf<String>()
                        for (dev in devices) {
                            val macKey = dev.mac.trim().uppercase()
                            activeKeys.add(macKey)
                            val isBlk = blockedMacs.contains(macKey) || blockedMacs.contains(dev.ip.trim())
                            val masterDown = RootController.getMasterDownloadLimit(this@HotspotGuardService)
                            val masterUp = RootController.getMasterUploadLimit(this@HotspotGuardService)
                            val savedDown = RootController.getDeviceDownloadLimit(this@HotspotGuardService, dev.mac)
                            val savedUp = RootController.getDeviceUploadLimit(this@HotspotGuardService, dev.mac)
                            val effectiveDown = if (savedDown != -1) savedDown else masterDown
                            val effectiveUp = if (savedUp != -1) savedUp else masterUp
                            val signature = "${dev.ip}|$isBlk|$effectiveDown|$effectiveUp"

                            // Only re-apply rules when a device is new, reconnected, or its settings changed
                            if (appliedState[macKey] != signature) {
                                if (isBlk) {
                                    RootController.setDeviceBlocked(dev.ip, dev.mac, true)
                                } else {
                                    RootController.setDeviceDownloadLimit(iface, dev.ip, effectiveDown)
                                    RootController.setDeviceUploadLimit(iface, dev.ip, effectiveUp)
                                }
                                appliedState[macKey] = signature
                            }
                        }
                        appliedState.keys.retainAll(activeKeys)
                    } else {
                        lastIface = ""
                        appliedState.clear()
                    }
                } catch (_: Exception) {
                }
                delay(2_500L)
            }
        }
    }

    override fun onDestroy() {
        guardJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, HotspotGuardService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, HotspotGuardService::class.java)
            context.stopService(intent)
        }
    }
}
