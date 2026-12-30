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
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lawnchair.ui.placeholder.PlaceholderHighlight
import app.lawnchair.ui.placeholder.placeholder
import app.lawnchair.ui.placeholder.shimmer
import app.lawnchair.ui.preferences.PreferenceActivity
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class QuickFeedPanelController(private val context: Context) {
    private var panel: ComposeView? = null
    private var host: ViewGroup? = null
    private var revealWidth = 0f

    fun update(progress: Float, rtl: Boolean) {
        val normalized = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
        if (normalized < 0.08f) {
            removePanel()
            return
        }
        val view = panel ?: createPanel().also { panel = it }
        if (revealWidth <= 0f) {
            revealWidth = view.width.toFloat().takeIf { it > 0f }
                ?: view.resources.displayMetrics.widthPixels.toFloat()
        }
        val reveal = normalized.coerceIn(0f, 1f)
        view.translationX = if (rtl) revealWidth * (1f - reveal) else revealWidth * (reveal - 1f)
        view.alpha = reveal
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
            view.visibility = android.view.View.VISIBLE
            view.elevation = 12.dp.value * context.resources.displayMetrics.density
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
        revealWidth = 0f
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
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun QuickFeedScreen() {
    val context = LocalContext.current
    val repository = remember(context) { QuickFeedRepository(context) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var notes by remember { mutableStateOf("") }
    val tasks = remember { mutableStateListOf<QuickFeedTask>() }
    var taskInput by remember { mutableStateOf("") }
    var feedUrls by remember { mutableStateOf("") }
    var articles by remember { mutableStateOf<List<QuickFeedArticle>>(emptyList()) }
    var settings by remember { mutableStateOf(QuickFeedSettings()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var feedError by remember { mutableStateOf<String?>(null) }
    var selectedFilter by remember { mutableStateOf(FILTER_ALL) }
    var showFeedEditor by remember { mutableStateOf(false) }
    var showCustomize by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Date()) }

    DisposableEffect(repository) {
        this.onDispose(repository::cancelRequests)
    }

    LaunchedEffect(repository) {
        val snapshot = repository.load()
        notes = snapshot.notes
        tasks.addAll(snapshot.tasks)
        feedUrls = snapshot.feedUrls.joinToString("\n")
        articles = snapshot.articles
        settings = snapshot.settings
        loading = false
        if (snapshot.feedUrls.isNotEmpty()) {
            refreshing = true
            try {
                val result = repository.refreshArticles()
                articles = mergeBookmarkState(result.articles, articles)
                feedError = result.error
            } finally {
                refreshing = false
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(CLOCK_REFRESH_MS)
            now = Date()
        }
    }

    val systemDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    val colorScheme = remember(settings.themeMode, systemDark, context) {
        createColorScheme(context, settings.themeMode, systemDark)
    }
    val animatedBackground by animateColorAsState(
        targetValue = colorScheme.background,
        animationSpec = tween(260),
        label = "feed-background",
    )
    val visibleArticles = remember(articles, selectedFilter) {
        articles.filter { article ->
            when (selectedFilter) {
                FILTER_TECH -> article.category == "Tech"
                FILTER_NEWS -> article.category != "Tech"
                FILTER_SAVED -> article.saved
                else -> true
            }
        }
    }

    fun persistSettings(updated: QuickFeedSettings) {
        settings = updated
        scope.launch { repository.saveSettings(updated) }
    }

    fun refreshArticles() {
        scope.launch {
            refreshing = true
            feedError = null
            try {
                val result = repository.refreshArticles()
                articles = mergeBookmarkState(result.articles, articles)
                feedError = result.error
            } finally {
                refreshing = false
            }
        }
    }

    MaterialTheme(colorScheme = colorScheme) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = animatedBackground,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "header") {
                    DashboardHeader(
                        now = now,
                        refreshing = refreshing,
                        onRefresh = ::refreshArticles,
                        onCustomize = { showCustomize = true },
                    )
                }
                item(key = "search") {
                    SearchBar(onSearch = { openSearch(context) })
                }
                item(key = "bento") {
                    BentoGrid(
                        visibleCards = settings.visibleCards,
                        tasks = tasks,
                        now = now,
                        onSearch = { openSearch(context) },
                        onNotes = {
                            val visibleBodyCards = settings.cardOrder.filter { it in settings.visibleCards }
                            val notesPosition = visibleBodyCards.indexOf("notes")
                            if (notesPosition >= 0) {
                                val itemsBeforeNotes = visibleBodyCards
                                    .take(notesPosition)
                                    .sumOf { if (it == CARD_NEWS) visibleArticles.size + 1 else 1 }
                                scope.launch { listState.animateScrollToItem(itemsBeforeNotes + 2) }
                            }
                        },
                        onSettings = { openSettings(context) },
                    )
                }
                settings.cardOrder.filter { it in settings.visibleCards && it in BODY_CARD_IDS }.forEach { cardId ->
                    when (cardId) {
                        CARD_NOTES -> item(key = CARD_NOTES) {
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

                        CARD_NEWS -> {
                            item(key = "$CARD_NEWS-controls") {
                                NewsCard(
                                    feedUrls = feedUrls,
                                    onFeedUrlsChange = { feedUrls = it },
                                    articleCount = visibleArticles.size,
                                    selectedFilter = selectedFilter,
                                    onFilterChange = { selectedFilter = it },
                                    loading = loading,
                                    refreshing = refreshing,
                                    showFeedEditor = showFeedEditor,
                                    onToggleFeedEditor = { showFeedEditor = !showFeedEditor },
                                    error = feedError,
                                    hasFeedUrls = feedUrls.isNotBlank(),
                                    onRetry = ::refreshArticles,
                                    onSaveFeeds = {
                                        val urls = feedUrls.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
                                        repository.saveFeedUrls(urls)
                                        refreshArticles()
                                    },
                                )
                            }
                            items(items = visibleArticles, key = { "article-${it.link}" }) { article ->
                                ArticleCard(article = article) {
                                    val updatedArticles = articles.map {
                                        if (it.link == article.link) it.copy(saved = !it.saved) else it
                                    }
                                    articles = updatedArticles
                                    repository.saveBookmarks(updatedArticles.filter { it.saved }.map { it.link }.toSet())
                                }
                            }
                        }

                        else -> Unit
                    }
                }
            }
        }

        if (showCustomize) {
            CustomizeFeedSheet(
                settings = settings,
                onSettingsChange = ::persistSettings,
                onDismiss = { showCustomize = false },
            )
        }
    }
}

@Composable
private fun DashboardHeader(
    now: Date,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onCustomize: () -> Unit,
) {
    val hour = java.util.Calendar.getInstance().apply { time = now }.get(java.util.Calendar.HOUR_OF_DAY)
    val greeting = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    Card(
        modifier = Modifier.fillMaxWidth().height(116.dp),
        shape = RoundedCornerShape(30.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF172A54)),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(64.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(Color(0xFF5B8DEF)),
                contentAlignment = Alignment.Center,
            ) {
                Text("SM", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Column(modifier = Modifier.fillMaxSize().padding(start = 20.dp, end = 92.dp, top = 16.dp, bottom = 14.dp)) {
                Text(
                    "$greeting",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFD7E2FF),
                )
                Text(
                    "Shashwat Mishra",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    "Dream Big... Achieve Bigger...",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCAD7FF),
                )
            }
            Row(modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp, top = 2.dp)) {
                IconButton(onClick = onRefresh, enabled = !refreshing) {
                    Icon(Icons.Default.Refresh, null, tint = Color.White)
                }
                IconButton(onClick = onCustomize) {
                    Icon(Icons.Default.Tune, null, tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun SearchBar(onSearch: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clickable(onClick = onSearch),
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                "Search anything...",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BentoGrid(
    visibleCards: Set<String>,
    tasks: List<QuickFeedTask>,
    now: Date,
    onSearch: () -> Unit,
    onNotes: () -> Unit,
    onSettings: () -> Unit,
) {
    val tileIds = listOf(CARD_DATE, CARD_WEATHER, CARD_SHORTCUTS, CARD_PINNED).filter { it in visibleCards }
    if (tileIds.isEmpty()) return
    val weekday = SimpleDateFormat("EEE", Locale.getDefault()).format(now)
    val day = SimpleDateFormat("MMM d", Locale.getDefault()).format(now)
    val time = SimpleDateFormat("h:mm", Locale.getDefault()).format(now)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tileIds.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { id ->
                    BentoTile(Modifier.weight(1f)) {
                        when (id) {
                            CARD_DATE -> {
                                Text("Today", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(weekday, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                                Text(day, style = MaterialTheme.typography.bodyMedium)
                            }

                            CARD_WEATHER -> {
                                Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(time, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Weather soon",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            CARD_SHORTCUTS -> {
                                Text("Shortcuts", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    IconButton(onClick = onSearch, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.size(19.dp))
                                    }
                                    IconButton(onClick = onNotes, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Edit, contentDescription = "Notes", modifier = Modifier.size(19.dp))
                                    }
                                    IconButton(onClick = onSettings, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Settings, contentDescription = "Settings", modifier = Modifier.size(19.dp))
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                            }

                            CARD_PINNED -> {
                                val nextTask = tasks.firstOrNull { !it.completed }
                                Text("Pinned task", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    nextTask?.title ?: "No open tasks",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                )
                                Text(
                                    if (nextTask == null) "Add one in Notes" else "Up next",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            else -> Unit
                        }
                    }
                }
                if (row.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun BentoTile(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.heightIn(min = 132.dp),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.Center,
            content = content,
        )
    }
}

@Composable
private fun FeedCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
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
        Text("Notes & to-do", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = notes,
            onValueChange = onNotesChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Capture a thought...") },
            minLines = 2,
            maxLines = 4,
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
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = task.completed, onCheckedChange = { onTaskToggle(task) })
                Text(
                    task.title,
                    modifier = Modifier.weight(1f),
                    textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                )
            }
        }
        if (tasks.isEmpty()) {
            Text("Your notes and tasks stay on this device.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun NewsCard(
    feedUrls: String,
    onFeedUrlsChange: (String) -> Unit,
    articleCount: Int,
    selectedFilter: String,
    onFilterChange: (String) -> Unit,
    loading: Boolean,
    refreshing: Boolean,
    showFeedEditor: Boolean,
    onToggleFeedEditor: () -> Unit,
    error: String?,
    hasFeedUrls: Boolean,
    onRetry: () -> Unit,
    onSaveFeeds: () -> Unit,
) {
    FeedCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Your reads", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onToggleFeedEditor) { Text(if (showFeedEditor) "Done" else "Feeds") }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(FILTER_ALL, FILTER_TECH, FILTER_NEWS, FILTER_SAVED).forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { onFilterChange(filter) },
                    label = { Text(filter) },
                )
            }
        }

        if (showFeedEditor) {
            OutlinedTextField(
                value = feedUrls,
                onValueChange = onFeedUrlsChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("https://example.com/feed.xml") },
                label = { Text("RSS URLs, one per line") },
                minLines = 1,
                maxLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
            )
            Button(onClick = onSaveFeeds, enabled = !refreshing) {
                Text(if (refreshing) "Refreshing..." else "Save feeds & refresh")
            }
        }

        if (loading || refreshing) {
            repeat(if (articleCount == 0) 3 else 1) {
                ArticleSkeleton()
            }
        }

        if (articleCount == 0 && !loading && !refreshing) {
            val message = when {
                selectedFilter == FILTER_SAVED -> "Saved stories will appear here."
                error != null -> "You're offline or these feeds couldn't be reached."
                !hasFeedUrls -> "Add RSS feeds to build your personal reading list."
                else -> "No stories in this category yet."
            }
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (error != null || hasFeedUrls) {
                TextButton(onClick = onRetry) { Text("Retry") }
            } else {
                TextButton(onClick = onToggleFeedEditor) { Text("Add RSS feeds") }
            }
        }

        if (error != null && articleCount > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Showing cached stories while offline.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onRetry, enabled = !refreshing) { Text("Retry") }
            }
        }
    }
}

@Composable
private fun ArticleSkeleton() {
    Row(
        modifier = Modifier.fillMaxWidth().height(104.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(RoundedCornerShape(18.dp))
                .placeholder(
                    visible = true,
                    shape = RoundedCornerShape(18.dp),
                    highlight = PlaceholderHighlight.shimmer(MaterialTheme.colorScheme.surfaceContainerHigh),
                ),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .height(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .placeholder(visible = true, highlight = PlaceholderHighlight.shimmer(MaterialTheme.colorScheme.surfaceContainerHigh)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .placeholder(visible = true, highlight = PlaceholderHighlight.shimmer(MaterialTheme.colorScheme.surfaceContainerHigh)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.56f)
                    .height(12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .placeholder(visible = true, highlight = PlaceholderHighlight.shimmer(MaterialTheme.colorScheme.surfaceContainerHigh)),
            )
        }
    }
}

@Composable
private fun ArticleCard(
    article: QuickFeedArticle,
    modifier: Modifier = Modifier,
    onToggleBookmark: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().clickable { openArticle(article.link, context) }) {
            if (article.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = article.imageUrl,
                    contentDescription = article.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(article.category, style = MaterialTheme.typography.headlineSmall)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        article.category.uppercase(Locale.getDefault()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        article.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                    )
                    Text(
                        article.description.take(MAX_DESCRIPTION_LENGTH),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                    Text(
                        articleSource(article.link),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
                IconButton(onClick = onToggleBookmark) {
                    Icon(
                        imageVector = if (article.saved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = if (article.saved) "Remove bookmark" else "Save for later",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CustomizeFeedSheet(
    settings: QuickFeedSettings,
    onSettingsChange: (QuickFeedSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Customize Feed", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                THEME_OPTIONS.forEach { (mode, label) ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { onSettingsChange(settings.copy(themeMode = mode)) },
                        label = { Text(label) },
                    )
                }
            }
            Text("Show on your dashboard", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            CARD_OPTIONS.forEach { (id, label) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = id in settings.visibleCards,
                        onCheckedChange = { checked ->
                            val visible = settings.visibleCards.toMutableSet().apply {
                                if (checked) add(id) else remove(id)
                            }
                            onSettingsChange(settings.copy(visibleCards = visible))
                        },
                    )
                }
            }
            Text("Card order", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            settings.cardOrder.forEachIndexed { index, id ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(CARD_LABELS[id].orEmpty(), modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = { onSettingsChange(settings.moveCard(index, index - 1)) },
                        enabled = index > 0,
                    ) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = "Move up")
                    }
                    IconButton(
                        onClick = { onSettingsChange(settings.moveCard(index, index + 1)) },
                        enabled = index < settings.cardOrder.lastIndex,
                    ) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = "Move down")
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

private fun QuickFeedSettings.moveCard(from: Int, to: Int): QuickFeedSettings {
    if (to !in cardOrder.indices || from !in cardOrder.indices) return this
    val reordered = cardOrder.toMutableList()
    val moved = reordered.removeAt(from)
    reordered.add(to, moved)
    return copy(cardOrder = reordered)
}

private fun mergeBookmarkState(
    refreshed: List<QuickFeedArticle>,
    current: List<QuickFeedArticle>,
): List<QuickFeedArticle> {
    val savedByLink = current.associate { it.link to it.saved }
    return refreshed.map { article ->
        article.copy(saved = savedByLink[article.link] ?: article.saved)
    }
}

private fun createColorScheme(context: Context, mode: String, systemDark: Boolean) = when (mode) {
    QuickFeedSettings.THEME_AMOLED -> {
        val darkScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dynamicDarkColorScheme(context)
        } else {
            fallbackColorScheme(context, dark = true)
        }
        darkScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceBright = Color(0xFF242424),
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF080808),
            surfaceContainer = Color(0xFF101010),
            surfaceContainerHigh = Color(0xFF171717),
            surfaceContainerHighest = Color(0xFF202020),
        )
    }

    QuickFeedSettings.THEME_LIGHT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicLightColorScheme(context)
    } else {
        fallbackColorScheme(context, dark = false)
    }

    QuickFeedSettings.THEME_DARK -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context)
    } else {
        fallbackColorScheme(context, dark = true)
    }

    else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        fallbackColorScheme(context, systemDark)
    }
}

private fun fallbackColorScheme(context: Context, dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = context.themeColor(android.R.attr.colorAccent, Color(0xFFD0BCFF)),
        background = Color(0xFF121212),
        surface = Color(0xFF1B1B1B),
    )
} else {
    lightColorScheme(
        primary = context.themeColor(android.R.attr.colorAccent, Color(0xFF6750A4)),
        background = context.themeColor(android.R.attr.colorBackground, Color(0xFFF7F5FA)),
        surface = Color(0xFFFFFBFE),
    )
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

private fun articleSource(link: String): String = Uri.parse(link).host.orEmpty().removePrefix("www.")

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

private const val CARD_DATE = "date"
private const val CARD_WEATHER = "weather"
private const val CARD_SHORTCUTS = "shortcuts"
private const val CARD_NOTES = "notes"
private const val CARD_NEWS = "news"
private const val CARD_PINNED = "pinned"
private const val FILTER_ALL = "All"
private const val FILTER_TECH = "Tech"
private const val FILTER_NEWS = "News"
private const val FILTER_SAVED = "Saved"
private const val CLOCK_REFRESH_MS = 30_000L
private const val MAX_DESCRIPTION_LENGTH = 180
private val BODY_CARD_IDS = setOf(CARD_NOTES, CARD_NEWS)
private val CARD_OPTIONS = listOf(
    CARD_DATE to "Greeting & date",
    CARD_WEATHER to "Time & weather",
    CARD_SHORTCUTS to "Shortcuts",
    CARD_PINNED to "Pinned task",
    CARD_NOTES to "Notes & to-do",
    CARD_NEWS to "RSS reader",
)
private val CARD_LABELS = mapOf(CARD_NOTES to "Notes & to-do", CARD_NEWS to "RSS reader")
private val THEME_OPTIONS = listOf(
    QuickFeedSettings.THEME_SYSTEM to "System",
    QuickFeedSettings.THEME_LIGHT to "Light",
    QuickFeedSettings.THEME_DARK to "Dark",
    QuickFeedSettings.THEME_AMOLED to "AMOLED",
)
