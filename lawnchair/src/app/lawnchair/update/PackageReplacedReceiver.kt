/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Custom modules & administration engine for Shashwat Launcher.
 */

/*
 * Copyright 2026, Shashwat Launcher
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import app.lawnchair.ui.preferences.PreferenceActivity

class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        SoftwareUpdateManager.getInstance(context).updateInstallComplete()
        val updateIntent = Intent(context, PreferenceActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("lawnchair://settings/software-update"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            context.startActivity(updateIntent)
        } catch (exception: android.content.ActivityNotFoundException) {
            Log.e(TAG, "Software Update screen was not found after package replacement", exception)
        }
    }

    private companion object {
        const val TAG = "PackageReplacedReceiver"
    }
}
