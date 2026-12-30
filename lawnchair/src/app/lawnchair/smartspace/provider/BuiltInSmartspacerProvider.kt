/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Lightweight built-in Shashwat Smartspace providers for Shashwat Launcher.
 */

package app.lawnchair.smartspace.provider

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.drawable.Icon
import android.icu.text.SimpleDateFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import app.lawnchair.smartspace.model.SmartspaceAction
import app.lawnchair.smartspace.model.SmartspaceScores
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.util.broadcastReceiverFlow
import com.android.launcher3.R
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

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

class BuiltInCalendarProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_calendar,
        { smartspaceCalendarEvents },
    ) {
    override val isAvailable: Boolean
        get() = context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    override val internalTargets = broadcastReceiverFlow(
        context,
        IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_PROVIDER_CHANGED)
        },
    ).map {
        withContext(Dispatchers.IO) {
            listOfNotNull(loadNextEvent())
        }
    }

    private fun loadNextEvent(): SmartspaceTarget? {
        val now = System.currentTimeMillis()
        val horizon = now + 24L * 60L * 60L * 1000L
        val uri: Uri = CalendarContract.Events.CONTENT_URI
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.EVENT_LOCATION,
        )
        val selection = "(${CalendarContract.Events.DTSTART} >= ?) " +
            "AND (${CalendarContract.Events.DTSTART} <= ?) " +
            "AND (${CalendarContract.Events.DELETED} = 0)"
        val selectionArgs = arrayOf(now.toString(), horizon.toString())
        return runCatching {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Events.DTSTART} ASC",
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val title = cursor.getString(1).orEmpty().ifBlank {
                    context.getString(R.string.smartspace_calendar_event)
                }
                val start = cursor.getLong(2)
                val end = cursor.getLong(3)
                val location = cursor.getString(4).orEmpty()
                val eventId = cursor.getLong(0)
                val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date(start))
                val subtitle = when {
                    location.isNotBlank() -> "$time · $location"
                    end > start -> "$time · ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date(end))}"
                    else -> time
                }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    data = android.content.ContentUris.withAppendedId(
                        CalendarContract.Events.CONTENT_URI,
                        eventId,
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                SmartspaceTarget(
                    id = "calendar-$eventId",
                    headerAction = SmartspaceAction(
                        id = "calendar-$eventId-action",
                        icon = Icon.createWithResource(context, R.drawable.ic_lightbulb),
                        title = title,
                        subtitle = subtitle,
                        intent = intent,
                    ),
                    score = SmartspaceScores.SCORE_CALENDAR,
                    featureType = SmartspaceTarget.FeatureType.FEATURE_CALENDAR,
                )
            }
        }.getOrNull()
    }
}

class BuiltInNextAlarmProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_next_alarm,
        { smartspaceNextAlarm },
    ) {
    override val isAvailable: Boolean
        get() = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP

    override val internalTargets = broadcastReceiverFlow(
        context,
        IntentFilter().apply {
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BOOT_COMPLETED)
        },
    ).map {
        listOfNotNull(loadNextAlarm())
    }

    private fun loadNextAlarm(): SmartspaceTarget? {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return null
        val nextAlarm = alarmManager.nextAlarmClock ?: return null
        val time = SimpleDateFormat("EEE, h:mm a", Locale.getDefault())
            .format(java.util.Date(nextAlarm.triggerTime))
        val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = PendingIntent.getActivity(
            context,
            nextAlarm.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return SmartspaceTarget(
            id = "next-alarm-${nextAlarm.triggerTime}",
            headerAction = SmartspaceAction(
                id = "next-alarm-action",
                icon = Icon.createWithResource(context, R.drawable.ic_lightbulb),
                title = "Next alarm",
                subtitle = time,
                pendingIntent = pendingIntent,
            ),
            score = SmartspaceScores.SCORE_UPCOMING_ALARM,
            featureType = SmartspaceTarget.FeatureType.FEATURE_UPCOMING_ALARM,
        )
    }
}
