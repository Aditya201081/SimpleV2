package com.simplephone.launcher.telecom

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import androidx.core.app.NotificationCompat
import com.simplephone.launcher.CallActivity
import com.simplephone.launcher.MainActivity
import com.simplephone.launcher.R

class SimpleInCallService : InCallService() {

    companion object {
        private const val CHANNEL_ID = "simple_phone_calls"
        private const val NOTIFICATION_ID = 7001
    }

    private val handler = Handler(Looper.getMainLooper())

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            CallManager.onCallStateChanged(call, state)
            if (state == Call.STATE_DIALING || state == Call.STATE_CONNECTING || state == Call.STATE_ACTIVE) {
                forceSpeakerphoneNow()
                boostVoiceCallVolumeIfEnabled()
            } else if (state == Call.STATE_DISCONNECTED) {
                cancelCallNotification()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        CallManager.attachService(this)
        createNotificationChannel()
    }

    override fun onDestroy() {
        CallManager.detachService(this)
        cancelCallNotification()
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        call.registerCallback(callCallback)
        CallManager.onCallAdded(call)

        forceSpeakerphoneNow()
        boostVoiceCallVolumeIfEnabled()
        handler.postDelayed({ forceSpeakerphoneNow() }, 400L)
        handler.postDelayed({ forceSpeakerphoneNow() }, 1200L)

        showCallUi(call)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callCallback)
        CallManager.onCallRemoved(call)
        cancelCallNotification()
        clearCommunicationDevice()
    }

    @Deprecated("Maintained for full Android 8-15 compatibility")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        @Suppress("DEPRECATION")
        super.onCallAudioStateChanged(audioState)
        if (CallManager.getCurrentCall() != null && audioState != null) {
            if (audioState.route != CallAudioState.ROUTE_SPEAKER) {
                forceSpeakerphoneNow()
            }
        }
    }

    fun forceSpeakerphoneNow() {
        try {
            @Suppress("DEPRECATION")
            setAudioRoute(CallAudioState.ROUTE_SPEAKER)
        } catch (_: Exception) {
        }

        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val speakerDevice = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speakerDevice != null) {
                    audioManager.setCommunicationDevice(speakerDevice)
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
            }
        } catch (_: Exception) {
        }
    }

    private fun clearCommunicationDevice() {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
        } catch (_: Exception) {
        }
    }

    private fun boostVoiceCallVolumeIfEnabled() {
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(MainActivity.KEY_FORCE_MAX_VOLUME, true)) return
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
            val targetVol = (maxVol * 0.9f).toInt().coerceAtLeast(1)
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
            if (currentVol < targetVol) {
                audioManager.setStreamVolume(AudioManager.STREAM_VOICE_CALL, targetVol, 0)
            }
        } catch (_: Exception) {
        }
    }

    private fun showCallUi(call: Call) {
        val callIntent = Intent(this, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            0,
            callIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val number = call.details.handle?.schemeSpecificPart ?: getString(R.string.unknown_caller)
        val state = CallManager.getCallState(call)
        val title = if (state == Call.STATE_RINGING) {
            getString(R.string.incoming_status)
        } else {
            getString(R.string.app_name)
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_phone)
            .setContentTitle(title)
            .setContentText(number)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setContentIntent(fullScreenPendingIntent)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }

        try {
            startActivity(callIntent)
        } catch (_: Exception) {
        }
    }

    private fun cancelCallNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIFICATION_ID)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Phone Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Active and incoming phone call alerts"
                setSound(null, null)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }
}
