package com.simplephone.launcher.telecom

import android.os.Build
import android.os.SystemClock
import android.telecom.Call
import android.telecom.VideoProfile
import java.lang.ref.WeakReference

object CallManager {

    interface Listener {
        fun onCallUpdated(call: Call?, state: Int)
    }

    private var serviceRef: WeakReference<SimpleInCallService>? = null
    private var currentCall: Call? = null
    private var activeStartElapsedMs: Long = 0L
    private val listeners = mutableSetOf<Listener>()

    fun attachService(service: SimpleInCallService) {
        serviceRef = WeakReference(service)
    }

    fun detachService(service: SimpleInCallService) {
        if (serviceRef?.get() === service) {
            serviceRef = null
        }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
        val call = currentCall
        listener.onCallUpdated(call, getCallState(call))
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun getCurrentCall(): Call? = currentCall

    fun getActiveStartElapsedMs(): Long = activeStartElapsedMs

    fun onCallAdded(call: Call) {
        currentCall = call
        activeStartElapsedMs = 0L
        notifyListeners(call, getCallState(call))
    }

    fun onCallStateChanged(call: Call, state: Int) {
        if (call != currentCall) return
        if (state == Call.STATE_ACTIVE && activeStartElapsedMs == 0L) {
            activeStartElapsedMs = SystemClock.elapsedRealtime()
        }
        if (state == Call.STATE_DISCONNECTED) {
            activeStartElapsedMs = 0L
        }
        notifyListeners(call, state)
    }

    fun onCallRemoved(call: Call) {
        if (call == currentCall) {
            currentCall = null
            activeStartElapsedMs = 0L
            notifyListeners(null, Call.STATE_DISCONNECTED)
        }
    }

    fun answer() {
        currentCall?.answer(VideoProfile.STATE_AUDIO_ONLY)
        serviceRef?.get()?.forceSpeakerphoneNow()
    }

    fun hangUp() {
        val call = currentCall ?: return
        val state = getCallState(call)
        if (state == Call.STATE_RINGING) {
            call.reject(false, null)
        } else {
            call.disconnect()
        }
    }

    fun forceSpeakerphone() {
        serviceRef?.get()?.forceSpeakerphoneNow()
    }

    fun getCallState(call: Call?): Int {
        if (call == null) return Call.STATE_DISCONNECTED
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            @Suppress("DEPRECATION")
            call.state
        }
    }

    private fun notifyListeners(call: Call?, state: Int) {
        listeners.toList().forEach { it.onCallUpdated(call, state) }
    }
}
