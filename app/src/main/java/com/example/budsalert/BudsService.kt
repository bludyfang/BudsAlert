package com.example.budsalert

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import java.io.DataInputStream
import java.util.UUID
import kotlin.concurrent.thread

@SuppressLint("MissingPermission")
class BudsService : Service() {
    private val uuids = listOf("0000079a-d102-11e1-9b23-00025b00a5a5",
        "00001107-d102-11e1-9b23-00025b00a5a5", "00001101-0000-1000-8000-00805f9b34fb")
    @Volatile private var running = false
    @Volatile private var socket: BluetoothSocket? = null
    private var worker: Thread? = null
    private val levels = mutableMapOf<Int, Level>()

    @Volatile private var noise = 0   // 1 off, 2 transparency, 4/8/16 ANC levels
    @Volatile private var game: Boolean? = null
    private var seq = 0

    @Synchronized private fun send(command: Int, vararg payload: Int) {
        runCatching { socket?.outputStream?.write(Protocol.frame(command, ++seq, *payload)) }
    }

    private fun readModes() {
        send(0x010C, 1, 1)
        send(0x010D, 1, 6)
    }

    private fun toggle(action: String) = thread {
        if (action == "noise") send(0x0404, 1, 1, when (noise) { 1 -> 8; 2 -> 1; else -> 2 })
        else send(0x0403, 6, if (game == true) 0 else 1)
        Thread.sleep(1500) // the buds apply changes late, so read them back
        readModes()
    }

    private fun handle(f: Frame): Boolean {
        val p = f.payload
        val ok = p.firstOrNull() == 0
        val push = if (f.command == 0x0204) p.firstOrNull() else null
        if (p.size >= 2 && ((f.command == 0x8106 && ok) || push == 1)) {
            // 0% means unknown, so keep the last value
            levels.putAll(Protocol.battery(p).filterValues { it.percent in 1..100 })
        } else if (f.command == 0x810C && ok && p.size >= 4) noise = p[3]
        else if (push == 3 && p.size >= 4 && p[1] == 1 && p[2] == 1) noise = p[3]
        else if (f.command == 0x810D && ok && p.size >= 4 && p[2] == 6) game = p[3] == 1
        else return false
        return true
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("buds", "Earbuds battery", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { setSound(null, null) })
        startForeground(1, build(false), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        intent?.action?.let { toggle(it) }
        if (!running) {
            running = true
            worker = thread { loop() }
        }
        return START_NOT_STICKY
    }

    private fun loop() {
        var failures = 0
        while (running) {
            val adapter = getSystemService(BluetoothManager::class.java).adapter
            val buds = adapter.bondedDevices.firstOrNull { it.name?.contains("T310", true) == true }
            if (buds != null) for (uuid in uuids) {
                if (!running) break
                if (session(buds, UUID.fromString(uuid))) { failures = -1; break }
            }
            levels.clear()
            noise = 0
            game = null
            update(false)
            if (++failures >= 3) { stopSelf(); return }
            try { Thread.sleep(10_000) } catch (e: InterruptedException) { return }
        }
    }

    /** Returns true if this channel delivered battery data. */
    private fun session(device: BluetoothDevice, uuid: UUID): Boolean {
        var got = false
        try {
            device.createRfcommSocketToServiceRecord(uuid).use { s ->
                socket = s
                s.connect()
                send(0x0205, 2, 1, 3) // push battery and noise changes
                thread {
                    try {
                        while (running && s.isConnected) {
                            send(0x0106)
                            readModes()
                            Thread.sleep(if (got) 30_000 else 5_000)
                            if (!got) s.close()
                        }
                    } catch (e: Exception) { Log.d("Buds", "poll ended: $e") }
                }
                val input = DataInputStream(s.inputStream)
                while (running) {
                    val frame = Protocol.read(input) ?: continue
                    if (!handle(frame)) continue
                    if (levels.isNotEmpty()) got = true
                    update(got)
                }
            }
        } catch (e: Exception) { Log.d("Buds", "$uuid: $e") }
        return got
    }

    private fun label(id: Int) = levels[id]?.let { "${it.percent}%" + if (it.charging) " ⚡" else "" } ?: "--"

    private fun build(connected: Boolean): Notification {
        val text = if (connected) "Left ${label(1)}  ·  Right ${label(2)}  ·  Case ${label(3)}"
                   else "Connecting…"
        val builder = NotificationCompat.Builder(this, "buds")
            .setSmallIcon(R.drawable.ic_buds)
            .setContentTitle("Realme Buds T310")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            // Blank braille cell: invisible, but stops OxygenOS showing the title in the pill
            .setShortCriticalText("\u2800")
            .setRequestPromotedOngoing(connected)
        if (connected) {
            val mode = when (noise) { 1 -> "Off"; 2 -> "Transparency"; 0 -> "--"; else -> "ANC" }
            builder.addAction(0, "Noise: $mode", button("noise", 1))
            builder.addAction(0, "Game: " + when (game) { true -> "On"; false -> "Off"; null -> "--" }, button("game", 2))
        }
        return builder.build()
    }

    private fun button(action: String, code: Int) = PendingIntent.getService(this, code,
        Intent(this, BudsService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    private fun update(connected: Boolean) {
        if (running) getSystemService(NotificationManager::class.java).notify(1, build(connected))
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        runCatching { socket?.close() }
        super.onDestroy()
    }
}
