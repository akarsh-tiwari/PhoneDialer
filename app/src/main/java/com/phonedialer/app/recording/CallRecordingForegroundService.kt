package com.phonedialer.app.recording

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.phonedialer.app.DialerApplication
import com.phonedialer.app.ui.incall.InCallActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

class CallRecordingForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            _isForegroundActive.value = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    0
                }
                startForeground(NOTIFICATION_ID, notification, serviceType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            _isForegroundActive.value = true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enter microphone foreground service: ${e.message}", e)
            _isForegroundActive.value = false
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        _isForegroundActive.value = false
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val openCallIntent = Intent(this, InCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, DialerApplication.CHANNEL_RECORDING)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Call recording active")
            .setContentText("Recording audio via permitted microphone input")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "CallRecFgService"
        private const val NOTIFICATION_ID = 4001
        private const val ACTION_START = "com.phonedialer.app.action.START_REC_FG"
        private const val ACTION_STOP = "com.phonedialer.app.action.STOP_REC_FG"

        private val _isForegroundActive = MutableStateFlow(false)
        val isForegroundActive: StateFlow<Boolean> = _isForegroundActive.asStateFlow()

        /**
         * Starts the microphone foreground service and suspends until Android has
         * actually promoted it to FOREGROUND_SERVICE_TYPE_MICROPHONE (up to 1.5s).
         * This prevents Android 11-15 from silencing AudioRecord due to a race condition.
         */
        suspend fun startAndAwaitForeground(context: Context): Boolean {
            if (_isForegroundActive.value) return true
            val intent = Intent(context, CallRecordingForegroundService::class.java).apply {
                action = ACTION_START
            }
            val started = runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
            if (!started) return false

            return withTimeoutOrNull(1500L) {
                _isForegroundActive.first { it }
            } ?: _isForegroundActive.value
        }

        fun stop(context: Context) {
            _isForegroundActive.value = false
            val intent = Intent(context, CallRecordingForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.startService(intent)
            }
        }
    }
}
