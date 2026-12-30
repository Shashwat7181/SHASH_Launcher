/*
 * Copyright 2026, Shashwat Launcher
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package app.lawnchair.quickfeed

import android.os.Bundle
import android.view.WindowManager
import com.google.android.libraries.launcherclient.ILauncherOverlay
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback

class QuickFeedOverlay : ILauncherOverlay.Stub() {
    @Volatile
    private var callback: ILauncherOverlayCallback? = null

    override fun startScroll() = Unit

    override fun onScroll(progress: Float) = Unit

    override fun endScroll() = Unit

    override fun windowAttached(
        lp: WindowManager.LayoutParams,
        cb: ILauncherOverlayCallback,
        flags: Int,
    ) {
        attach(cb)
    }

    override fun windowAttached2(bundle: Bundle, cb: ILauncherOverlayCallback) {
        attach(cb)
    }

    override fun windowDetached(isChangingConfigurations: Boolean) {
        callback?.overlayStatusChanged(0)
        callback = null
    }

    override fun closeOverlay(flags: Int) = Unit

    override fun onPause() = Unit

    override fun onResume() = Unit

    override fun openOverlay(flags: Int) = Unit

    override fun requestVoiceDetection(start: Boolean) = Unit

    override fun getVoiceSearchLanguage(): String = ""

    override fun isVoiceDetectionRunning(): Boolean = false

    override fun hasOverlayContent(): Boolean = true

    override fun unusedMethod() = Unit

    override fun setActivityState(flags: Int) = Unit

    override fun startSearch(data: ByteArray, bundle: Bundle): Boolean = false

    private fun attach(cb: ILauncherOverlayCallback) {
        callback = cb
        cb.overlayStatusChanged(1)
    }
}
