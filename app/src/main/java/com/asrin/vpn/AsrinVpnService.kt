package com.asrin.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

class AsrinVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var coreController: CoreController? = null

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
            val channel = NotificationChannel(
                channelId,
                "Asrin VPN Service",
                NotificationManager.IMPORTANCE_LOW
            )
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

            val pfd = builder.establish() ?: return
            vpnInterface = pfd

            Libv2ray.initCoreEnv(filesDir.absolutePath, "")
            coreController = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long = 0
                override fun shutdown(): Long = 0
                override fun onEmitStatus(status: Long, msg: String?): Long = 0
            })

            coreController?.startLoop(configJson, pfd.fd)
            isRunning = true
        } catch (e: Exception) {
            e.printStackTrace()
            stopVpn()
        }
    }

    private fun stopVpn() {
        isRunning = false
        try {
            coreController?.stopLoop()
            coreController = null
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
