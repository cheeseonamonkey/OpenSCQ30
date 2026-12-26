package com.oppzippy.openscq30.features.masking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.IBinder
import android.util.Log
import com.oppzippy.openscq30.MainActivity
import com.oppzippy.openscq30.R
import kotlin.concurrent.thread

/** User-initiated foreground playback; never routes masking to the phone speaker. */
class MaskingService : Service() {
    companion object {
        const val ACTION_START = "com.oppzippy.openscq30.masking.START"
        const val ACTION_STOP = "com.oppzippy.openscq30.masking.STOP"
        const val EXTRA_LEVEL = "level"
        const val EXTRA_ADAPTIVE = "adaptive"
        private const val CHANNEL = "masking"
        private const val NOTIFICATION = 76
        private fun isHeadphones(device: AudioDeviceInfo) = device.type in setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )
    }

    @Volatile private var level = 0.06f
    @Volatile private var adaptive = false
    private var engine: MaskingEngine? = null
    private var worker: Thread? = null
    @Volatile private var generation = 0
    private lateinit var audioManager: AudioManager
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (removedDevices.any(::isHeadphones)) stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService<AudioManager>()!!
        audioManager.registerAudioDeviceCallback(deviceCallback, null)
        getSystemService<NotificationManager>()!!.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.masking_title), NotificationManager.IMPORTANCE_LOW))
    }

    private fun selectedOutput(): AudioDeviceInfo? = audioManager
        .getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull(::isHeadphones)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_START -> {
                val device = selectedOutput() ?: run { stopSelf(); return START_NOT_STICKY }
                level = intent.getFloatExtra(EXTRA_LEVEL, 0.06f).coerceIn(0f, 0.2f)
                adaptive = intent.getBooleanExtra(EXTRA_ADAPTIVE, false) && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
                startForeground(NOTIFICATION, notification())
                if (worker?.isAlive != true) {
                    val instance = MaskingEngine(device, { level }, { adaptive })
                    engine = instance
                    val currentGeneration = ++generation
                    worker = thread(name = "OpenSCQ30 masking") {
                        try { instance.run() } catch (error: Exception) { Log.e("MaskingService", "Masking playback failed", error) }
                        finally { if (generation == currentGeneration) stopSelf() }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val stop = Intent(this, MaskingService::class.java).setAction(ACTION_STOP)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.openscq30_logo_foreground)
            .setContentTitle(getString(R.string.masking_title))
            .setContentText(getString(R.string.masking_active))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(Notification.Action.Builder(null, getString(R.string.masking_stop), PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
            .build()
    }

    override fun onDestroy() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        generation++
        engine?.stop()
        worker?.interrupt()
        engine = null
        worker = null
        super.onDestroy()
    }
}
