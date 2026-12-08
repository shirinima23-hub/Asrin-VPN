package com.asrin.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import libv2ray.Libv2ray
import libv2ray.V2RayPoint
import libv2ray.V2RayVPNServiceSupportsSet

class AsrinVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var v2rayPoint: V2RayPoint? = null

    companion object {
        const val ACTION_CONNECT = "com.asrin.vpn.CONNECT"
        const val ACTION_DISCONNECT = "com.asrin.vpn.DISCONNECT"
        var isRunning = false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            stopVpn()
            return START_NOT_STICKY
        }

        val configJson = intent?.getStringExtra("CONFIG_JSON") ?: return START_NOT_STICKY
        startForegroundNotification()
        startVpnTunnel(configJson)
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "asrin_vpn_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Asrin VPN Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Asrin VPN")
            .setContentText("اتصال امن برقرار است")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()
        startForeground(1, notification)
    }

    private fun startVpnTunnel(configJson: String) {
        try {
            stopVpn()
            val builder = Builder()
                .setSession("Asrin VPN")
                .setMtu(1500)
                .addAddress("10.0.0.2", 24)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .addDisallowedApplication(packageName)

            vpnInterface = builder.establish()

            Libv2ray.initV2Env(filesDir.absolutePath, "")
            v2rayPoint = Libv2ray.newV2RayPoint(object : V2RayVPNServiceSupportsSet {
                override fun onEmitStatus(p0: Long, p1: String?): Long = 0
                override fun prepare(): Long = 0
                override fun protect(fd: Long): Boolean = this@AsrinVpnService.protect(fd.toInt())
                override fun setup(p0: String?): Long = 0
                override fun shutdown(): Long = 0
            }, false)

            v2rayPoint?.configureFileContent = configJson
            v2rayPoint?.domainName = "127.0.0.1:10808"
            v2rayPoint?.runLoop(false)
            isRunning = true
        } catch (e: Exception) {
            e.printStackTrace()
            stopVpn()
        }
    }

    private fun stopVpn() {
        isRunning = false
        try {
            v2rayPoint?.stopLoop()
            v2rayPoint = null
            vpnInterface?.close()
            vpnInterface = null
        } catch (_: Exception) { }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
