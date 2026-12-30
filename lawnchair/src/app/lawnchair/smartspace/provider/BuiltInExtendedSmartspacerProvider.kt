/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Inbuilt Shashwat Smartspace notification and wellbeing providers.
 */

package app.lawnchair.smartspace.provider

import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Process
import android.provider.Settings
import android.service.notification.StatusBarNotification
import app.lawnchair.NotificationManager
import app.lawnchair.getAppName
import app.lawnchair.smartspace.model.SmartspaceAction
import app.lawnchair.smartspace.model.SmartspaceScores
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.ui.preferences.components.isNotificationServiceEnabled
import app.lawnchair.util.broadcastReceiverFlow
import com.android.launcher3.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BuiltInNotificationProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_notifications,
        { smartspaceNotifications },
    ) {
    override suspend fun requiresSetup(): Boolean = !isNotificationServiceEnabled(context)

    override suspend fun startSetup(activity: Activity) {
        activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    override val internalTargets = callbackFlow {
        if (!isNotificationServiceEnabled(context)) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val manager = NotificationManager.INSTANCE.get(context)
        val job = launch {
            manager.notifications.collect { notifications ->
                trySend(notifications.mapNotNull(::createTarget).take(4))
            }
        }
        awaitClose { job.cancel() }
    }

    private fun createTarget(notification: StatusBarNotification): SmartspaceTarget? {
        val androidNotification = notification.notification
        if ((androidNotification.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0) return null
        val title = androidNotification.extras
            .getCharSequence(android.app.Notification.EXTRA_TITLE)
            ?.toString()
            ?.trim()
            .orEmpty()
        val text = androidNotification.extras
            .getCharSequence(android.app.Notification.EXTRA_TEXT)
            ?.toString()
            ?.trim()
            .orEmpty()
        if (title.isBlank() && text.isBlank()) return null
        val appName = notification.getAppName(context)
        val smallIcon = androidNotification.smallIcon ?: return null
        val missedCall = notification.packageName == "com.android.dialer" ||
            notification.packageName == "com.google.android.dialer" ||
            title.contains("missed call", ignoreCase = true)
        val sms = notification.packageName.contains("mms", ignoreCase = true) ||
            notification.packageName.contains("messaging", ignoreCase = true) ||
            notification.packageName.contains("sms", ignoreCase = true)
        return SmartspaceTarget(
            id = "notification-${notification.key}",
            headerAction = SmartspaceAction(
                id = "notification-${notification.key}-action",
                icon = smallIcon,
                title = title.ifBlank { appName },
                subtitle = text.ifBlank { appName },
                pendingIntent = androidNotification.contentIntent,
            ),
            score = if (missedCall) SmartspaceScores.SCORE_MISSED_CALL else SmartspaceScores.SCORE_REMINDER,
            featureType = if (missedCall) {
                SmartspaceTarget.FeatureType.FEATURE_MISSED_CALL
            } else if (sms) {
                SmartspaceTarget.FeatureType.FEATURE_REMINDER
            } else {
                SmartspaceTarget.FeatureType.FEATURE_REMINDER
            },
        )
    }
}

class BuiltInDigitalWellbeingProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_digital_wellbeing,
        { smartspaceDigitalWellbeing },
    ) {
    override val isAvailable: Boolean
        get() = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP

    override val internalTargets = broadcastReceiverFlow(
        context,
        IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_USER_PRESENT)
        },
    ).map {
        withContext(Dispatchers.IO) {
            listOfNotNull(loadUsageTarget())
        }
    }

    private fun loadUsageTarget(): SmartspaceTarget? {
        if (!hasUsageAccess()) return null
        val usageManager = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val end = System.currentTimeMillis()
        val start = end - 24L * 60L * 60L * 1000L
        val usage = usageManager.queryAndAggregateUsageStats(start, end)
            .values
            .filter { it.totalTimeInForeground > 60_000L }
            .sortedByDescending { it.totalTimeInForeground }
            .firstOrNull()
            ?: return null
        val packageName = usage.packageName
        val appName = context.getAppName(packageName).toString()
        val minutes = (usage.totalTimeInForeground / 60_000L).coerceAtLeast(1L)
        val packageIcon = runCatching {
            Icon.createWithBitmap(
                context.packageManager.getApplicationIcon(packageName)
                    .let { drawable ->
                        val bitmap = android.graphics.Bitmap.createBitmap(
                            drawable.intrinsicWidth.coerceAtLeast(1),
                            drawable.intrinsicHeight.coerceAtLeast(1),
                            android.graphics.Bitmap.Config.ARGB_8888,
                        )
                        val canvas = android.graphics.Canvas(bitmap)
                        drawable.setBounds(0, 0, canvas.width, canvas.height)
                        drawable.draw(canvas)
                        bitmap
                    },
            )
        }.getOrNull()
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        return SmartspaceTarget(
            id = "digital-wellbeing-$packageName",
            headerAction = SmartspaceAction(
                id = "digital-wellbeing-action",
                icon = packageIcon,
                title = "Digital wellbeing",
                subtitle = "$appName · ${minutes}m today",
                intent = intent,
            ),
            score = SmartspaceScores.SCORE_REMINDER,
            featureType = SmartspaceTarget.FeatureType.FEATURE_STEP_COUNTING,
        )
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }
}
