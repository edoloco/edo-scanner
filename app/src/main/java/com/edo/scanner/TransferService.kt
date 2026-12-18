package com.edo.scanner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Mantiene vivo el servidor mientras la conexión con el PC esté activa. */
class TransferService : Service() {

    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (server == null) {
            val pin = (1000..9999).random().toString()
            val s = TransferServer(applicationContext, pin)
            try { s.start(30_000, false) } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
            server = s
            wake = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "edo:transfer").apply { acquire(6 * 60 * 60 * 1000L) }
        }
        val notif = buildNotification()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, Notifier.ID_SERVER, notif, type)
        Store.notifyServerState()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        server?.stop(); server = null
        wake?.let { if (it.isHeld) it.release() }
        Store.notifyServerState()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        Notifier.ensureChannels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, TransferService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, Notifier.CH_SERVER)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("Conexión con el PC activa")
            .setContentText("Abre ${url() ?: "la dirección"} · PIN ${server?.pin}")
            .setContentIntent(open)
            .addAction(0, "Detener", stop)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.edo.scanner.STOP"
        @Volatile var server: TransferServer? = null
            private set

        val running get() = server != null
        fun url(): String? = TransferServer.localAddresses().firstOrNull()?.let { "http://$it:${TransferServer.PORT}" }

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, TransferService::class.java))
        fun stop(ctx: Context) = ctx.startService(Intent(ctx, TransferService::class.java).setAction(ACTION_STOP))
    }
}

object Notifier {
    const val CH_SERVER = "server"
    const val CH_RECEIVED = "received"
    const val ID_SERVER = 1

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SERVER, "Conexión con el PC", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_RECEIVED, "Recibido desde el PC", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun received(ctx: Context, text: String) {
        ensureChannels(ctx)
        val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CH_RECEIVED)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Edo-Scanner").setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify((System.currentTimeMillis() % 100000).toInt() + 10, n) }
    }
}
