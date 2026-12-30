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

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.onDispose
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.lawnchair.ui.preferences.PreferenceActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch

class QuickFeedPanelController(private val context: Context) {
    private var panel: ComposeView? = null
    private var host: ViewGroup? = null

    fun update(progress: Float, rtl: Boolean) {
        val normalized = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
        if (normalized <= MIN_VISIBLE_PROGRESS) {
            removePanel()
            return
        }
        val view = panel ?: createPanel().also { panel = it }
        view.post {
            val width = view.width.toFloat()
            view.translationX = if (rtl) width * (1f - normalized) else width * (normalized - 1f)
            view.alpha = normalized
        }
    }

    fun close() {
        removePanel()
    }

    private fun createPanel(): ComposeView {
        val parent = context.findActivityDecor()
            ?: throw IllegalStateException("Quick Feed requires an attached launcher window.")
        host = parent
        return ComposeView(context).also { view ->
            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            view.setContent { QuickFeedScreen() }
            view.visibility = View.VISIBLE
            view.elevation = 24.dp.value * context.resources.displayMetrics.density
            parent.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
    }

    private fun removePanel() {
        panel?.let { view ->
            view.disposeComposition()
            host?.removeView(view)
        }
        panel = null
        host = null
    }

    private fun Context.findActivityDecor(): ViewGroup? {
        var current = this
        while (current is android.content.ContextWrapper) {
            if (current is android.app.Activity) {
                return current.window?.decorView as? ViewGroup
            }
            current = current.baseContext
        }
        return null
    }

    private companion object {
        const val MIN_VISIBLE_PROGRESS = 0.015f
    }
}

@Composable
private fun QuickFeedScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repository = remember(context) { QuickFeedRepository(context) }
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf("") }
    val tasks = remember { mutableStateListOf<QuickFeedTask>() }
    var taskInput by remember { mutableStateOf("") }
    var feedUrls by remember { mutableStateOf("") }
    var articles by remember { mutableStateOf<List<QuickFeedArticle>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var feedError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(repository) {
        onDispose(repository::cancelRequests)
    }

    LaunchedEffect(repository) {
        val snapshot = repository.load()
        notes = snapshot.notes
        tasks.addAll(snapshot.tasks)
        feedUrls = snapshot.feedUrls.joinToString("\n")
        articles = snapshot.articles
        loading = false
        if (snapshot.feedUrls.isNotEmpty()) {
            refreshing = true
            val result = repository.refreshArticles()
            articles = result.articles
            feedError = result.error
            refreshing = false
        }
    }

    val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    val colors = remember(dark, context) {
        val primary = context.themeColor(android.R.attr.colorAccent, Color(0xFF6750A4))
        val background = context.themeColor(android.R.attr.colorBackground, Color(0xFFF7F5FA))
        if (dark) {
            darkColorScheme(primary = primary, background = background, surface = background)
        } else {
            lightColorScheme(primary = primary, background = background, surface = background)
        }
    }

    MaterialTheme(colorScheme = colors) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background.copy(alpha = 0.97f),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    top = 28.dp,
                    end = 16.dp,
                    bottom = 36.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    SmartCard(onSearch = { openSearch(context) }, onSettings = { openSettings(context) })
                }
                item {
                    NotesCard(
                        notes = notes,
                        onNotesChange = {
                            notes = it
                            repository.saveNotes(it)
                        },
                        tasks = tasks,
                        taskInput = taskInput,
                        onTaskInputChange = { taskInput = it },
                        onAddTask = {
                            val title = taskInput.trim()
                            if (title.isNotEmpty()) {
                                tasks.add(QuickFeedTask(UUID.randomUUID().toString(), title))
                                taskInput = ""
                                repository.saveTasks(tasks.toList())
                            }
                        },
                        onTaskToggle = { task ->
                            val index = tasks.indexOfFirst { it.id == task.id }
                            if (index >= 0) {
                                tasks[index] = tasks[index].copy(completed = !tasks[index].completed)
                                repository.saveTasks(tasks.toList())
                            }
                        },
                    )
                }
                item {
                    NewsCard(
                        feedUrls = feedUrls,
                        onFeedUrlsChange = { feedUrls = it },
                        articles = articles,
                        loading = loading,
                        refreshing = refreshing,
                        error = feedError,
                        onSaveFeeds = {
                            val urls = feedUrls.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
                            scope.launch {
                                repository.saveFeedUrls(urls)
                                refreshing = true
                                feedError = null
                                val result = repository.refreshArticles()
                                articles = result.articles
                                feedError = result.error
                                refreshing = false
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartCard(onSearch: () -> Unit, onSettings: () -> Unit) {
    FeedCard {
        val now = Date()
        val day = remember(now) { SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now) }
        val greeting = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
        Text(greeting, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(day, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSearch) { Text("Search") }
            TextButton(onClick = onSettings) { Text("Settings") }
        }
    }
}

@Composable
private fun NotesCard(
    notes: String,
    onNotesChange: (String) -> Unit,
    tasks: List<QuickFeedTask>,
    taskInput: String,
    onTaskInputChange: (String) -> Unit,
    onAddTask: () -> Unit,
    onTaskToggle: (QuickFeedTask) -> Unit,
) {
    FeedCard {
        Text("Quick notes & to-do", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = notes,
            onValueChange = onNotesChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Write a note...") },
            minLines = 2,
            maxLines = 5,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = taskInput,
                onValueChange = onTaskInputChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Add a task") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            TextButton(onClick = onAddTask, enabled = taskInput.isNotBlank()) { Text("Add") }
        }
        tasks.forEach { task ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = task.completed, onCheckedChange = { onTaskToggle(task) })
                Text(
                    task.title,
                    modifier = Modifier.weight(1f),
                    textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (tasks.isEmpty()) {
            Text("Tasks stay on this device.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun NewsCard(
    feedUrls: String,
    onFeedUrlsChange: (String) -> Unit,
    articles: List<QuickFeedArticle>,
    loading: Boolean,
    refreshing: Boolean,
    error: String?,
    onSaveFeeds: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    FeedCard {
        Text("RSS news", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = feedUrls,
            onValueChange = onFeedUrlsChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://example.com/feed.xml") },
            label = { Text("RSS URLs (one per line)") },
            minLines = 1,
            maxLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
        )
        TextButton(onClick = onSaveFeeds, enabled = !refreshing) { Text(if (refreshing) "Refreshing..." else "Save feeds & refresh") }
        if (loading) {
            Text("Loading saved articles...", style = MaterialTheme.typography.bodyMedium)
        } else if (articles.isEmpty() && error == null && feedUrls.isBlank()) {
            Text("Add one or more RSS URLs to see articles here.", style = MaterialTheme.typography.bodyMedium)
        } else if (articles.isEmpty() && error == null && !refreshing) {
            Text("No articles available yet. Check the feed URLs or try again.", style = MaterialTheme.typography.bodyMedium)
        }
        if (error != null) {
            Text(
                if (articles.isEmpty()) "Offline or feed unavailable: $error" else "Showing cached articles. $error",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        articles.forEach { article ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openArticle(article.link, context) }
                    .padding(vertical = 7.dp),
            ) {
                Text(article.title, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                if (article.description.isNotBlank()) {
                    Text(
                        article.description.take(MAX_DESCRIPTION_LENGTH),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (article.date.isNotBlank()) {
                    Text(article.date, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun FeedCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

private fun openSearch(context: Context) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_WEB_SEARCH)
                .putExtra(SearchManager.QUERY, "")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (exception: ActivityNotFoundException) {
        Toast.makeText(context, "No search app is available.", Toast.LENGTH_SHORT).show()
    }
}

private fun openSettings(context: Context) {
    context.startActivity(Intent(context, PreferenceActivity::class.java))
}

private fun openArticle(link: String, context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
    } catch (exception: ActivityNotFoundException) {
        Toast.makeText(context, "No app can open this article.", Toast.LENGTH_SHORT).show()
    }
}

private fun Context.themeColor(attribute: Int, fallback: Color): Color {
    val value = android.util.TypedValue()
    return if (theme.resolveAttribute(attribute, value, true) && value.resourceId != 0) {
        Color(androidx.core.content.ContextCompat.getColor(this, value.resourceId))
    } else if (value.type in android.util.TypedValue.TYPE_FIRST_COLOR_INT..android.util.TypedValue.TYPE_LAST_COLOR_INT) {
        Color(value.data)
    } else {
        fallback
    }
}

private const val NOTE_SAVE_DELAY_MS = 350L
private const val MAX_DESCRIPTION_LENGTH = 180
