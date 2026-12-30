/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Guarded native Smartspace compatibility bridge.
 */

package app.lawnchair.smartspace

import android.content.Context
import android.os.Build

object SmartspacerNativeBridge {
    fun isNativeSmartspaceAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        return runCatching {
            Class.forName("android.app.smartspace.SmartspaceManager")
            true
        }.getOrDefault(false)
    }

    fun getNativeStatus(context: Context): String =
        if (isNativeSmartspaceAvailable(context)) {
            "Native Smartspace API available"
        } else {
            "Native Smartspace API unavailable; using built-in provider"
        }
}
