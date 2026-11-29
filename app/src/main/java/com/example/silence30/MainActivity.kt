package com.example.silenceding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private val requiredPermissions = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        val statusText = TextView(this).apply {
            text = "برای شروع نظارت بر سکوت، دکمه زیر را فشار دهید"
            textSize = 16f
            setPadding(0, 0, 0, 32)
        }

        val startButton = Button(this).apply {
            text = "شروع نظارت"
            setOnClickListener {
                if (hasAllPermissions()) {
                    startMonitorService()
                    statusText.text = "در حال نظارت... پس از ۳۰ ثانیه سکوت صدای دینگ پخش می‌شود"
                } else {
                    ActivityCompat.requestPermissions(
                        this@MainActivity,
                        requiredPermissions,
                        1001
                    )
                }
            }
        }

        layout.addView(statusText)
        layout.addView(startButton)
        setContentView(layout)
    }

    private fun hasAllPermissions(): Boolean {
        return requiredPermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun startMonitorService() {
        val intent = Intent(this, SilenceMonitorService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001 && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startMonitorService()
        }
    }
}