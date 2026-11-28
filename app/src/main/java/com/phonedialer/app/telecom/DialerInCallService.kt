package com.phonedialer.app.telecom

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import androidx.core.app.NotificationCompat
import com.phonedialer.app.DialerApplication
import com.phonedialer.app.ui.incall.InCallActivity

class DialerInCallService : InCallService() {

    override fun onCreate() {
        super.onCreate()
        CallManager.attachService(this)
    }

    override fun onDestroy() {
        cancelCallNotification()
        CallManager.detachService(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallManager.onCallAdded(call, applicationContext)

        showOngoingCallNotification()

        val intent = Intent(this, InCallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        CallManager.onCallRemoved(call)
        cancelCallNotification()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        CallManager.onAudioStateChanged(audioState)
    }

    private fun showOngoingCallNotification() {
        val state = CallManager.uiState.value
        val openCallIntent = Intent(this, InCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            101,
            openCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, DialerApplication.CHANNEL_CALLS)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(state.displayName)
            .setContentText(if (state.isIncoming) "Incoming call" else "Ongoing call • Tap to return")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setFullScreenIntent(pendingIntent, true)
            .build()

        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(CALL_NOTIFICATION_ID, notification)
        }
    }

    private fun cancelCallNotification() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(CALL_NOTIFICATION_ID)
        }
    }

    companion object {
        private const val CALL_NOTIFICATION_ID = 4002
    }
}
