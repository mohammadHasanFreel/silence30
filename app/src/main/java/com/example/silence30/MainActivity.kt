package com.example.silenceding

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvCountdown: TextView
    private lateinit var tvTimeSetting: TextView
    private lateinit var seekBarTime: SeekBar
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var btnSelectSound: Button

    private var selectedRingtoneUri: String? = null
    private var silenceDurationSeconds = 30

    private val requiredPermissions = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS
    )

    // برای دریافت نتیجه از سرویس (شمارنده معکوس)
    private val updateCountdownReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            val secondsLeft = intent?.getIntExtra("seconds_left", 0) ?: 0
            tvCountdown.text = secondsLeft.toString()
            if (secondsLeft <= 5) {
                tvCountdown.setTextColor(ContextCompat.getColor(this@MainActivity, android.R.color.holo_red_dark))
            } else {
                tvCountdown.setTextColor(ContextCompat.getColor(this@MainActivity, android.R.color.holo_green_dark))
            }
        }
    }

    // برای انتخاب فایل صوتی
    private val ringtonePickerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                selectedRingtoneUri = uri.toString()
                Toast.makeText(this, "صدا انتخاب شد", Toast.LENGTH_SHORT).show()
            } else {
                selectedRingtoneUri = null
                Toast.makeText(this, "صدای پیش‌فرض استفاده می‌شود", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvCountdown = findViewById(R.id.tvCountdown)
        tvTimeSetting = findViewById(R.id.tvTimeSetting)
        seekBarTime = findViewById(R.id.seekBarTime)
        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        btnSelectSound = findViewById(R.id.btnSelectSound)

        // تنظیم اسلایدر زمان
        seekBarTime.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                silenceDurationSeconds = progress + 5 // حداقل ۵ ثانیه
                tvTimeSetting.text = "$silenceDurationSeconds ثانیه"
                tvCountdown.text = silenceDurationSeconds.toString()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // تنظیم دکمه شروع
        btnStart.setOnClickListener {
            if (hasAllPermissions()) {
                startMonitorService()
                btnStart.visibility = Button.GONE
                btnStop.visibility = Button.VISIBLE
                btnSelectSound.isEnabled = false
                seekBarTime.isEnabled = false
            } else {
                ActivityCompat.requestPermissions(this, requiredPermissions, 1001)
            }
        }

        // تنظیم دکمه توقف
        btnStop.setOnClickListener {
            stopMonitorService()
            btnStart.visibility = Button.VISIBLE
            btnStop.visibility = Button.GONE
            btnSelectSound.isEnabled = true
            seekBarTime.isEnabled = true
            tvCountdown.text = silenceDurationSeconds.toString()
        }

        // تنظیم دکمه انتخاب صدا
        btnSelectSound.setOnClickListener {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "انتخاب صدای دینگ")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                if (selectedRingtoneUri != null) {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(selectedRingtoneUri))
                }
            }
            ringtonePickerLauncher.launch(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        // ثبت گیرنده شمارنده معکوس
        val filter = android.content.IntentFilter("COUNTDOWN_UPDATE")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(updateCountdownReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(updateCountdownReceiver, filter)
        }
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(updateCountdownReceiver)
    }

    private fun hasAllPermissions(): Boolean {
        return requiredPermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun startMonitorService() {
        val intent = Intent(this, SilenceMonitorService::class.java).apply {
            putExtra("silence_duration_ms", silenceDurationSeconds * 1000L)
            putExtra("ringtone_uri", selectedRingtoneUri)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    private fun stopMonitorService() {
        val intent = Intent(this, SilenceMonitorService::class.java)
        stopService(intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001 && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startMonitorService()
            btnStart.visibility = Button.GONE
            btnStop.visibility = Button.VISIBLE
        } else {
            Toast.makeText(this, "برای کارکرد برنامه، دسترسی به میکروفون الزامی است", Toast.LENGTH_LONG).show()
        }
    }
}