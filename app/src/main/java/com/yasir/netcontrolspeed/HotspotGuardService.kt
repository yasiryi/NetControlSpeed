package com.yasir.netcontrolspeed

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class HotspotGuardService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Monitoring hotspot limits & blocks"))
        startMonitoring()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startMonitoring() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            while (isActive) {
                try {
                    val iface = RootController.detectHotspotInterface()
                    if (iface.isNotBlank()) {
                        val blockedSet = RootController.getBlockedMacs(applicationContext)
                        val devices = RootController.getConnectedDevices(
                            iface = iface,
                            doPingScan = false,
                            excludeGateway = false
                        )
                        for (dev in devices) {
                            val cleanMac = dev.mac.trim().uppercase()
                            val cleanIp = dev.ip.trim()
                            val isBlk = blockedSet.contains(cleanMac) || blockedSet.contains(cleanIp)
                            if (isBlk) {
                                RootController.setDeviceBlocked(cleanIp, cleanMac, true)
                            } else {
                                val savedDown = RootController.getDeviceDownloadLimit(applicationContext, cleanMac)
                                val savedUp = RootController.getDeviceUploadLimit(applicationContext, cleanMac)
                                if (savedDown != -1) {
                                    RootController.setDeviceDownloadLimit(iface, cleanIp, savedDown)
                                }
                                if (savedUp != -1) {
                                    RootController.setDeviceUploadLimit(iface, cleanIp, savedUp)
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                delay(10_000L)
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Net Control Speed Background",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps hotspot speed limits and blocks active in background"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Net Control Speed Active")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_tether_wifi)
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "netcontrol_bg_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_STOP = "com.yasir.netcontrolspeed.STOP_SERVICE"

        fun start(context: Context) {
            val intent = Intent(context, HotspotGuardService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, HotspotGuardService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
