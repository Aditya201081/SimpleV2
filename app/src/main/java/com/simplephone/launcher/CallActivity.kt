package com.simplephone.launcher

import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.telecom.Call
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.simplephone.launcher.telecom.CallManager
import java.util.Locale

class CallActivity : AppCompatActivity(), CallManager.Listener {

    private lateinit var tvCallerName: TextView
    private lateinit var tvCallStatus: TextView
    private lateinit var tvCallInitials: TextView
    private lateinit var ivCallPhoto: ImageView
    private lateinit var layoutIncomingButtons: LinearLayout
    private lateinit var btnAnswerCall: LinearLayout
    private lateinit var btnDeclineCall: LinearLayout
    private lateinit var btnEndCall: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private var lastResolvedNumber: String? = null

    private val timerRunnable = object : Runnable {
        override fun run() {
            val call = CallManager.getCurrentCall()
            if (call != null && CallManager.getCallState(call) == Call.STATE_ACTIVE) {
                val startMs = CallManager.getActiveStartElapsedMs()
                if (startMs > 0L) {
                    val elapsedSec = ((SystemClock.elapsedRealtime() - startMs) / 1000L).coerceAtLeast(0L)
                    val mins = elapsedSec / 60L
                    val secs = elapsedSec % 60L
                    tvCallStatus.text = String.format(Locale.US, "%02d:%02d", mins, secs)
                }
                CallManager.forceSpeakerphone()
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_call)
        enableImmersiveFullscreen()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Intentionally frozen during calls
            }
        })

        tvCallerName = findViewById(R.id.tvCallerName)
        tvCallStatus = findViewById(R.id.tvCallStatus)
        tvCallInitials = findViewById(R.id.tvCallInitials)
        ivCallPhoto = findViewById(R.id.ivCallPhoto)
        layoutIncomingButtons = findViewById(R.id.layoutIncomingButtons)
        btnAnswerCall = findViewById(R.id.btnAnswerCall)
        btnDeclineCall = findViewById(R.id.btnDeclineCall)
        btnEndCall = findViewById(R.id.btnEndCall)

        btnAnswerCall.setOnClickListener { CallManager.answer() }
        btnDeclineCall.setOnClickListener { CallManager.hangUp() }
        btnEndCall.setOnClickListener { CallManager.hangUp() }
    }

    override fun onStart() {
        super.onStart()
        CallManager.addListener(this)
    }

    override fun onStop() {
        handler.removeCallbacks(timerRunnable)
        CallManager.removeListener(this)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    override fun onCallUpdated(call: Call?, state: Int) {
        runOnUiThread {
            if (call == null || state == Call.STATE_DISCONNECTED) {
                handler.removeCallbacks(timerRunnable)
                tvCallStatus.text = getString(R.string.call_ended)
                layoutIncomingButtons.visibility = View.GONE
                btnEndCall.visibility = View.GONE
                handler.postDelayed({ finish() }, 650L)
                return@runOnUiThread
            }

            val rawNumber = call.details.handle?.schemeSpecificPart
            if (!rawNumber.isNullOrBlank() && rawNumber != lastResolvedNumber) {
                lastResolvedNumber = rawNumber
                resolveCallerDisplay(rawNumber, call.details.callerDisplayName)
            } else if (rawNumber.isNullOrBlank()) {
                tvCallerName.text = call.details.callerDisplayName ?: getString(R.string.unknown_caller)
                tvCallInitials.text = "?"
            }

            when (state) {
                Call.STATE_RINGING -> {
                    handler.removeCallbacks(timerRunnable)
                    tvCallStatus.text = getString(R.string.incoming_status)
                    layoutIncomingButtons.visibility = View.VISIBLE
                    btnEndCall.visibility = View.GONE
                }

                Call.STATE_ACTIVE -> {
                    layoutIncomingButtons.visibility = View.GONE
                    btnEndCall.visibility = View.VISIBLE
                    CallManager.forceSpeakerphone()
                    handler.removeCallbacks(timerRunnable)
                    handler.post(timerRunnable)
                }

                else -> {
                    handler.removeCallbacks(timerRunnable)
                    tvCallStatus.text = getString(R.string.calling_status)
                    layoutIncomingButtons.visibility = View.GONE
                    btnEndCall.visibility = View.VISIBLE
                    CallManager.forceSpeakerphone()
                }
            }
        }
    }

    private fun resolveCallerDisplay(phoneNumber: String, fallbackName: String?) {
        var displayName: String? = fallbackName
        var photoUri: String? = null

        try {
            val lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber)
            )
            contentResolver.query(
                lookupUri,
                arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_URI
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    displayName = cursor.getString(0) ?: displayName
                    photoUri = cursor.getString(1)
                }
            }
        } catch (_: Exception) {
        }

        val finalName = if (!displayName.isNullOrBlank()) displayName!! else phoneNumber
        tvCallerName.text = finalName
        tvCallInitials.text = finalName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"

        if (!photoUri.isNullOrBlank()) {
            try {
                ivCallPhoto.setImageURI(Uri.parse(photoUri))
                ivCallPhoto.visibility = View.VISIBLE
                tvCallInitials.visibility = View.GONE
            } catch (_: Exception) {
                ivCallPhoto.visibility = View.GONE
                tvCallInitials.visibility = View.VISIBLE
            }
        } else {
            ivCallPhoto.visibility = View.GONE
            tvCallInitials.visibility = View.VISIBLE
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
