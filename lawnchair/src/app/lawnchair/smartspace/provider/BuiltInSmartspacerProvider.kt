/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Lightweight built-in Smartspacer providers for Shashwat Launcher.
 */

package app.lawnchair.smartspace.provider

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.icu.text.SimpleDateFormat
import android.provider.CalendarContract
import app.lawnchair.smartspace.model.SmartspaceAction
import app.lawnchair.smartspace.model.SmartspaceScores
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.util.broadcastReceiverFlow
import com.android.launcher3.R
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.flow.map

class BuiltInGreetingProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_onboarding,
        { smartspaceOnboarding },
    ) {
    override val internalTargets = broadcastReceiverFlow(
        context,
        IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        },
    ).map {
        listOf(createTarget())
    }

    private fun createTarget(): SmartspaceTarget {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
        return SmartspaceTarget(
            id = "shashwat-greeting",
            headerAction = SmartspaceAction(
                id = "shashwat-greeting-action",
                icon = Icon.createWithResource(context, R.drawable.ic_lightbulb),
                title = greeting,
                subtitle = "Shashwat Mishra",
            ),
            score = SmartspaceScores.SCORE_CALENDAR,
            featureType = SmartspaceTarget.FeatureType.FEATURE_CALENDAR,
        )
    }
}

class BuiltInDateProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_date,
        { smartspaceShowDate },
    ) {
    override val internalTargets = broadcastReceiverFlow(
        context,
        IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        },
    ).map {
        listOf(createTarget())
    }

    private fun createTarget(): SmartspaceTarget {
        val date = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(java.util.Date())
        val time = SimpleDateFormat(
            if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a",
            Locale.getDefault(),
        ).format(java.util.Date())
        val calendarIntent = Intent(Intent.ACTION_VIEW).apply {
            data = CalendarContract.CONTENT_URI.buildUpon()
                .appendPath("time")
                .appendQueryParameter("calendar", "1")
                .build()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return SmartspaceTarget(
            id = "shashwat-date",
            headerAction = SmartspaceAction(
                id = "shashwat-date-action",
                title = date,
                subtitle = time,
                intent = calendarIntent,
            ),
            score = SmartspaceScores.SCORE_CALENDAR,
            featureType = SmartspaceTarget.FeatureType.FEATURE_CALENDAR,
        )
    }
}
