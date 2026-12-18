package io.github.carrisma1978.carpilink

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/** Bound by Android during calls when CarPi Link may manage ongoing calls (companion route). */
class CallService : InCallService() {
    override fun onCreate() {
        super.onCreate()
        CallControl.service = this
        LinkService.start(this)
    }

    override fun onDestroy() {
        if (CallControl.service == this) CallControl.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) = CallControl.onCallAdded(this, call)
    override fun onCallRemoved(call: Call) = CallControl.onCallRemoved(this, call)

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) =
        CallControl.onAudioState(audioState)
}
