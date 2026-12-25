package com.example.budsalert

import android.Manifest
import android.app.Activity
import android.os.Bundle
import android.widget.Button

class MainActivity : Activity() {
    private val perms = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(Button(this).apply {
            text = "Allow permissions, then reconnect your buds"
            setOnClickListener { requestPermissions(perms, 1) }
        })
    }
}
