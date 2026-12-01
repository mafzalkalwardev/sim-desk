package dev.simdesk.gateway

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.IBinder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class GatewayService : Service() {
    private val running = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTICE_ID, notification())
        if (running.compareAndSet(false, true)) {
            executor.execute { loop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running.set(false)
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun loop() {
        while (running.get()) {
            try {
                cycle()
            } catch (_: Exception) {
            }
            try {
                Thread.sleep(3000)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun cycle() {
        val client = DeskClient.from(this) ?: return
        val battery = batteryPercent()
        try {
            client.heartbeat(battery, LineNumber.read(this))
        } catch (_: Exception) {
        }
        try {
            flushReports(client)
        } catch (_: Exception) {
        }
        try {
            for (message in client.pending()) {
                try {
                    if (!SmsSender.send(this, message.id, message.address, message.body)) {
                        reportKnown(client, message.id)
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        try {
            syncInbox(client)
        } catch (_: Exception) {
        }
    }

    // Sends results whose first report was lost, so the desk catches up
    // as soon as the network is back instead of waiting for the lease.
    private fun flushReports(client: DeskClient) {
        for ((id, entry) in Store.unreported(this, 50)) {
            client.report(id, entry.state, if (entry.state == "failed") "carrier result" else null)
            Store.markReported(this, id)
        }
    }

    // The desk offered a text this phone already sent. Tell it what the
    // phone knows instead of sending again.
    private fun reportKnown(client: DeskClient, id: String) {
        val entry = Store.sendEntry(this, id) ?: return
        when (entry.state) {
            "sent", "delivered" -> {
                client.report(id, entry.state, null)
                Store.markReported(this, id)
            }
            "failed" -> {
                client.report(id, "failed", "carrier result")
                Store.markReported(this, id)
            }
            else -> if (System.currentTimeMillis() - entry.atMs > STUCK_MS) {
                client.report(id, "failed", "send interrupted, outcome unknown")
            }
        }
    }

    // Uploads new provider rows a page at a time and moves the cursor only
    // after the desk accepted each page, so a network drop loses nothing.
    private fun syncInbox(client: DeskClient) {
        repeat(MAX_PAGES) {
            val batch = InboxReader.readNew(this, PAGE)
            if (batch.scanned == 0) return
            if (batch.rows.length() > 0) client.inbox(batch.rows)
            Store.setLastProviderId(this, batch.max)
            if (batch.scanned < PAGE) return
        }
    }

    private fun batteryPercent(): Int {
        val filter = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0
        val level = filter.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = filter.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return (level * 100) / scale
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannel(channel)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification))
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val NOTICE_ID = 7
        private const val PAGE = 200
        private const val MAX_PAGES = 5
        private const val STUCK_MS = 10L * 60 * 1000
        private const val CHANNEL = "gateway"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, GatewayService::class.java))
        }
    }
}
