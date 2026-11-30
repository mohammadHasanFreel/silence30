package com.example.silenceding

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var cardCountdown: CardView
    private lateinit var tvCountdown: TextView
    private lateinit var tvTimeSetting: TextView
    private lateinit var tvSensitivitySetting: TextView
    private lateinit var tvStatusHint: TextView
    private lateinit var seekBarTime: SeekBar
    private lateinit var seekBarSensitivity: SeekBar
    private lateinit var cbVibrate: CheckBox
    private lateinit var btnSelectSound: Button

    private var selectedRingtoneUri: String? = null
    private var silenceDurationSeconds = 30
    private var sensitivityThreshold = 500.0
    private var isRunning = false

    private lateinit var sharedPrefs: SharedPreferences

    private val requiredPermissions = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS,
        Manifest.permission.VIBRATE
    )

    private val updateCountdownReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            val secondsLeft = intent?.getIntExtra("seconds_left", 0) ?: 0
            if (secondsLeft == 0) {
                tvCountdown.text = "-"
                tvCountdown.setTextColor(ContextCompat.getColor(this@MainActivity, android.R.color.darker_gray))
            } else {
                tvCountdown.text = secondsLeft.toString()
                if (secondsLeft <= 5) {
                    tvCountdown.setTextColor(ContextCompat.getColor(this@MainActivity, android.R.color.holo_red_dark))
                } else {
                    tvCountdown.setTextColor(ContextCompat.getColor(this@MainActivity, android.R.color.holo_green_dark))
                }
            }
        }
    }

    private val ringtonePickerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                selectedRingtoneUri = uri.toString()
                saveSettings()
                Toast.makeText(this, "صدا انتخاب شد", Toast.LENGTH_SHORT).show()
            } else {
                selectedRingtoneUri = null
                saveSettings()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        sharedPrefs = getSharedPreferences("SilenceDingPrefs", Context.MODE_PRIVATE)

        cardCountdown = findViewById(R.id.cardCountdown)
        tvCountdown = findViewById(R.id.tvCountdown)
        tvTimeSetting = findViewById(R.id.tvTimeSetting)
        tvSensitivitySetting = findViewById(R.id.tvSensitivitySetting)
        tvStatusHint = findViewById(R.id.tvStatusHint)
        seekBarTime = findViewById(R.id.seekBarTime)
        seekBarSensitivity = findViewById(R.id.seekBarSensitivity)
        cbVibrate = findViewById(R.id.cbVibrate)
        btnSelectSound = findViewById(R.id.btnSelectSound)

        loadSettings()

        seekBarTime.max = 11
        seekBarTime.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                silenceDurationSeconds = (progress * 5) + 5
                tvTimeSetting.text = "$silenceDurationSeconds ثانیه"
                if (!isRunning) {
                    tvCountdown.text = silenceDurationSeconds.toString()
                }
                saveSettings()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        seekBarSensitivity.max = 20
        seekBarSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                sensitivityThreshold = (progress * 50.0) + 50.0
                val label = when {
                    sensitivityThreshold < 200 -> "بسیار حساس"
                    sensitivityThreshold < 500 -> "حساس"
                    sensitivityThreshold < 800 -> "متوسط"
                    else -> "کم حساس"
                }
                tvSensitivitySetting.text = "${sensitivityThreshold.toInt()} ($label)"
                saveSettings()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        cbVibrate.setOnCheckedChangeListener { _, _ -> saveSettings() }

        // تنظیم کلیک روی کارت شمارنده
        cardCountdown.setOnClickListener {
            if (isRunning) {
                // توقف
                stopMonitorService()
                updateUiState(running = false)
            } else {
                // شروع
                if (hasAllPermissions()) {
                    startMonitorService()
                } else {
                    ActivityCompat.requestPermissions(this, requiredPermissions, 1001)
                }
            }
        }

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

    private fun updateUiState(running: Boolean) {
        isRunning = running
        if (running) {
            tvStatusHint.text = "برای توقف ضربه بزنید"
            tvStatusHint.setTextColor(ContextCompat.getColor(this, android.R.color.holo_red_dark))
            btnSelectSound.isEnabled = false
            seekBarTime.isEnabled = false
            seekBarSensitivity.isEnabled = false
            cbVibrate.isEnabled = false
        } else {
            tvStatusHint.text = "برای شروع ضربه بزنید"
            tvStatusHint.setTextColor(ContextCompat.getColor(this, android.R.color.darker_gray))
            btnSelectSound.isEnabled = true
            seekBarTime.isEnabled = true
            seekBarSensitivity.isEnabled = true
            cbVibrate.isEnabled = true
            tvCountdown.text = silenceDurationSeconds.toString()
            tvCountdown.setTextColor(ContextCompat.getColor(this, android.R.color.holo_green_dark))
        }
    }

    private fun saveSettings() {
        sharedPrefs.edit().apply {
            putInt("silence_duration", silenceDurationSeconds)
            putFloat("sensitivity", sensitivityThreshold.toFloat())
            putBoolean("should_vibrate", cbVibrate.isChecked)
            putString("ringtone_uri", selectedRingtoneUri)
            apply()
        }
    }

    private fun loadSettings() {
        silenceDurationSeconds = sharedPrefs.getInt("silence_duration", 30)
        sensitivityThreshold = sharedPrefs.getFloat("sensitivity", 500f).toDouble()
        val vibrate = sharedPrefs.getBoolean("should_vibrate", true)
        selectedRingtoneUri = sharedPrefs.getString("ringtone_uri", null)

        seekBarTime.progress = (silenceDurationSeconds - 5) / 5
        tvTimeSetting.text = "$silenceDurationSeconds ثانیه"
        tvCountdown.text = silenceDurationSeconds.toString()

        seekBarSensitivity.progress = ((sensitivityThreshold - 50) / 50).toInt()
        val label = when {
            sensitivityThreshold < 200 -> "بسیار حساس"
            sensitivityThreshold < 500 -> "حساس"
            sensitivityThreshold < 800 -> "متوسط"
            else -> "کم حساس"
        }
        tvSensitivitySetting.text = "${sensitivityThreshold.toInt()} ($label)"
        
        cbVibrate.isChecked = vibrate
    }

    override fun onResume() {
        super.onResume()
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
            putExtra("sensitivity_threshold", sensitivityThreshold)
            putExtra("should_vibrate", cbVibrate.isChecked)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
        updateUiState(running = true)
    }

    private fun stopMonitorService() {
        val intent = Intent(this, SilenceMonitorService::class.java)
        stopService(intent)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startMonitorService()
            } else {
                Toast.makeText(this, "برای کارکرد برنامه، دسترسی به میکروفون الزامی است", Toast.LENGTH_LONG).show()
            }
        }
    }
}
