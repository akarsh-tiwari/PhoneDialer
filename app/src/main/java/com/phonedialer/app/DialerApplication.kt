package com.phonedialer.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class DialerApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return

            val recordingChannel = NotificationChannel(
                CHANNEL_RECORDING,
                "Call Recording",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when a call recording is actively in progress"
                setShowBadge(false)
                setSound(null, null)
            }

            val callChannel = NotificationChannel(
                CHANNEL_CALLS,
                "Ongoing Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Active and incoming phone call notifications"
            }

            nm.createNotificationChannel(recordingChannel)
            nm.createNotificationChannel(callChannel)
        }
    }

    companion object {
        const val CHANNEL_RECORDING = "channel_call_recording"
        const val CHANNEL_CALLS = "channel_ongoing_calls"
    }
}
