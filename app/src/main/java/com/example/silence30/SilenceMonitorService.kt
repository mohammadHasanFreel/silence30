package com.example.silenceding

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.*
import kotlin.math.sqrt

class SilenceMonitorService : Service() {

    private var audioRecord: AudioRecord? = null
    private var monitorJob: Job? = null
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val sampleRate = 16000
    private val silenceThreshold = 500.0   // آستانه RMS
    private var silenceDurationMs = 30_000L // مقدار پیش‌فرض
    private var ringtoneUri: String? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        silenceDurationMs = intent?.getLongExtra("silence_duration_ms", 30_000L) ?: 30_000L
        ringtoneUri = intent?.getStringExtra("ringtone_uri")
        
        startMonitoring()
        return START_STICKY
    }

    private fun startMonitoring() {
        if (monitorJob?.isActive == true) return

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBuf * 2, 4096)

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            stopSelf()
            return
        }

        audioRecord?.startRecording()

        monitorJob = serviceScope.launch {
            val buffer = ShortArray(bufferSize / 2)
            var silentSince: Long? = null
            var lastBroadcastSecond = -1

            while (isActive) {
                val read = audioRecord?.read(buffer, 0, buffer.size) ?: break
                if (read <= 0) continue

                var sum = 0.0
                for (i in 0 until read) {
                    sum += buffer[i].toDouble() * buffer[i]
                }
                val rms = sqrt(sum / read)

                if (rms < silenceThreshold) {
                    if (silentSince == null) {
                        silentSince = System.currentTimeMillis()
                    } else {
                        val elapsed = System.currentTimeMillis() - silentSince!!
                        val remaining = silenceDurationMs - elapsed
                        
                        // محاسبه ثانیه‌های باقی‌مانده برای ارسال به UI
                        val remainingSeconds = (remaining / 1000).toInt().coerceAtLeast(0)
                        
                        if (remainingSeconds != lastBroadcastSecond && remainingSeconds >= 0) {
                            lastBroadcastSecond = remainingSeconds
                            sendCountdownBroadcast(remainingSeconds)
                        }

                        if (elapsed >= silenceDurationMs) {
                            playDing()
                            silentSince = null // بازنشانی
                            lastBroadcastSecond = -1
                            sendCountdownBroadcast((silenceDurationMs / 1000).toInt())
                        }
                    }
                } else {
                    if (silentSince != null) {
                        silentSince = null
                        lastBroadcastSecond = -1
                        sendCountdownBroadcast((silenceDurationMs / 1000).toInt()) // بازگشت به عدد اولیه
                    }
                }
            }
        }
    }

    private fun sendCountdownBroadcast(secondsLeft: Int) {
        val intent = Intent("COUNTDOWN_UPDATE").apply {
            putExtra("seconds_left", secondsLeft)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun playDing() {
        try {
            val uri = if (ringtoneUri != null) Uri.parse(ringtoneUri) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(applicationContext, uri)
            ringtone.play()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "silence_channel",
                "Silence Monitor",
                NotificationManager.IMPORTANCE_LOW
            )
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