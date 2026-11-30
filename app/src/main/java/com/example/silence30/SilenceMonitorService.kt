package com.example.silenceding

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.*
import kotlin.math.sqrt

class SilenceMonitorService : Service() {

    private var audioRecord: AudioRecord? = null
    private var monitorJob: Job? = null
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val sampleRate = 16000
    private var silenceThreshold = 500.0
    private var silenceDurationMs = 30_000L
    private var ringtoneUri: String? = null
    private var shouldVibrate = true
    
    private var isCooldown = false
    private var waitingForSound = false // متغیری برای مدیریت حالت انتظار بعد از دینگ

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        silenceDurationMs = intent?.getLongExtra("silence_duration_ms", 30_000L) ?: 30_000L
        ringtoneUri = intent?.getStringExtra("ringtone_uri")
        silenceThreshold = intent?.getDoubleExtra("sensitivity_threshold", 500.0) ?: 500.0
        shouldVibrate = intent?.getBooleanExtra("should_vibrate", true) ?: true
        
        // در شروع اولیه، منتظر صدا نمی‌مانیم
        waitingForSound = false 
        
        startMonitoring()
        return START_STICKY
    }

    private fun startMonitoring() {
        if (monitorJob?.isActive == true) return

        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufferSize = maxOf(minBuf * 2, 4096)

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize
        )

        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            stopSelf()
            return
        }

        audioRecord?.startRecording()

        monitorJob = serviceScope.launch {
            val buffer = ShortArray(bufferSize / 2)
            
            // زمان شروع تایمر سکوت (در ابتدا از همین لحظه شروع می‌شود)
            var silentSince: Long = System.currentTimeMillis() 
            var lastBroadcastSecond = -1

            while (isActive) {
                if (isCooldown) {
                    delay(200) 
                    continue
                }

                val read = audioRecord?.read(buffer, 0, buffer.size) ?: break
                if (read <= 0) continue

                var sum = 0.0
                for (i in 0 until read) {
                    sum += buffer[i].toDouble() * buffer[i]
                }
                val rms = sqrt(sum / read)

                if (rms >= silenceThreshold) {
                    // 1. صدا شنیده شد
                    if (waitingForSound) {
                        // اگر منتظر صدا بودیم، حالا تایمر را استارت بزن
                        waitingForSound = false
                        silentSince = System.currentTimeMillis()
                    } else {
                        // اگر تایمر در حال کار بود، با شنیدن صدا آن را ریست کن
                        silentSince = System.currentTimeMillis()
                    }
                    
                    if (lastBroadcastSecond != -1) {
                        lastBroadcastSecond = -1
                        sendCountdownBroadcast((silenceDurationMs / 1000).toInt())
                    }
                } else {
                    // 2. سکوت است
                    if (waitingForSound) {
                        // اگر منتظر صدا هستیم، اصلاً تایمر را جلو نبر
                        continue
                    }

                    val elapsed = System.currentTimeMillis() - silentSince
                    val remaining = silenceDurationMs - elapsed
                    val remainingSeconds = (remaining / 1000).toInt().coerceAtLeast(0)
                    
                    if (remainingSeconds != lastBroadcastSecond && remainingSeconds >= 0) {
                        lastBroadcastSecond = remainingSeconds
                        sendCountdownBroadcast(remainingSeconds)
                    }

                    // 3. اگر زمان تمام شد
                    if (elapsed >= silenceDurationMs) {
                        triggerAlert()
                        
                        // تایمر را ریست می‌کنیم اما چون منتظر صدا هستیم، فعلاً شمارش نمی‌شود
                        silentSince = System.currentTimeMillis() 
                        lastBroadcastSecond = -1
                    }
                }
            }
        }
    }

    private fun triggerAlert() {
        isCooldown = true 
        sendCountdownBroadcast(0)
        
        if (shouldVibrate) {
            vibrateDevice()
        }
        
        playDing()

        serviceScope.launch {
            delay(10000) // ۱۰ ثانیه استراحت
            isCooldown = false
            waitingForSound = true // بعد از استراحت، منتظر شنیدن صدا می‌شویم
            
            // نمایش وضعیت انتظار در UI (عدد را روی 0 یا متن نگه می‌داریم)
            sendCountdownBroadcast(0) 
        }
    }

    private fun vibrateDevice() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibratorManager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }

            if (vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(1000, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(1000)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun playDing() {
        try {
            val uri = if (ringtoneUri != null) Uri.parse(ringtoneUri) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            
            val mediaPlayer = android.media.MediaPlayer().apply {
                setDataSource(applicationContext, uri)
                setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                prepare()
                start()
                setOnCompletionListener { it.release() }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun sendCountdownBroadcast(secondsLeft: Int) {
        val intent = Intent("COUNTDOWN_UPDATE").apply {
            putExtra("seconds_left", secondsLeft)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("silence_channel", "Silence Monitor", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, "silence_channel")
                .setContentTitle("در حال نظارت بر سکوت")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("در حال نظارت بر سکوت")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build()
        }
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        audioRecord?.stop()
        audioRecord?.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
