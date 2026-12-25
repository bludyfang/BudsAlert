package com.example.budsalert

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BudsReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        if (runCatching { device.name?.contains("T310", true) }.getOrNull() != true) return
        val service = Intent(context, BudsService::class.java)
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> context.startForegroundService(service)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> context.stopService(service)
        }
    }
}
