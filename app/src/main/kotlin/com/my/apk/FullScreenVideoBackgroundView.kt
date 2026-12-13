package com.my.apk

import android.content.Context
import android.graphics.Color
import android.widget.FrameLayout

/**
 * Lightweight solid stealth background view (no bundled video to keep APK size minimal).
 */
class FullScreenVideoBackgroundView(
    context: Context,
    @Suppress("UNUSED_PARAMETER") rawResId: Int = 0
) : FrameLayout(context) {

    init {
        setBackgroundColor(Color.parseColor("#05080B"))
    }

    fun pausePlayback() {
        // No-op: video removed for lightweight APK
    }

    fun resumePlayback() {
        // No-op: video removed for lightweight APK
    }

    fun releasePlayback() {
        // No-op: video removed for lightweight APK
    }
}
