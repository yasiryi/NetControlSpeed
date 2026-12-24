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
                        delay(3_000L)
                        continue
                    }

                    val iface = RootController.detectHotspotInterface()
                    if (iface.isNotBlank()) {
                        RootController.disableTetheringOffload()
                        val blockedMacs = RootController.getBlockedMacs(this@HotspotGuardService)
                        val devices = RootController.getConnectedDevices(
                            iface = iface,
                            doPingScan = false,
                            excludeGateway = false
                        )
                        for (dev in devices) {
                            val isBlk = blockedMacs.contains(dev.mac.trim().uppercase()) ||
                                blockedMacs.contains(dev.ip.trim())
                            if (isBlk) {
                                RootController.setDeviceBlocked(dev.ip, dev.mac, true)
                            } else {
                                val savedDown = RootController.getDeviceDownloadLimit(this@HotspotGuardService, dev.mac)
                                val savedUp = RootController.getDeviceUploadLimit(this@HotspotGuardService, dev.mac)
                                if (savedDown > 0) {
                                    RootController.setDeviceDownloadLimit(iface, dev.ip, savedDown)
                                }
                                if (savedUp > 0) {
                                    RootController.setDeviceUploadLimit(iface, dev.ip, savedUp)
                                }
                            }
                        }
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
