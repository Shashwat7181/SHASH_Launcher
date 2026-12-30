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

import android.content.Context
import android.util.Xml
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

data class QuickFeedTask(
    val id: String,
    val title: String,
    val completed: Boolean = false,
)

data class QuickFeedArticle(
    val title: String,
    val link: String,
    val description: String,
    val date: String,
)

data class QuickFeedSnapshot(
    val notes: String = "",
    val tasks: List<QuickFeedTask> = emptyList(),
    val feedUrls: List<String> = emptyList(),
    val articles: List<QuickFeedArticle> = emptyList(),
)

data class FeedRefreshResult(
    val articles: List<QuickFeedArticle>,
    val error: String? = null,
)

class QuickFeedRepository(context: Context) {
    private val preferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }
    private val activeConnections = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    fun cancelRequests() {
        activeConnections.toList().forEach { it.disconnect() }
    }

    suspend fun load(): QuickFeedSnapshot = withContext(Dispatchers.IO) {
        QuickFeedSnapshot(
            notes = preferences.getString(KEY_NOTES, "").orEmpty(),
            tasks = decodeTasks(preferences.getString(KEY_TASKS, null)),
            feedUrls = decodeStrings(preferences.getString(KEY_FEEDS, null)),
            articles = decodeArticles(preferences.getString(KEY_ARTICLES, null)),
        )
    }

    fun saveNotes(notes: String) {
        preferences.edit().putString(KEY_NOTES, notes).apply()
    }

    fun saveTasks(tasks: List<QuickFeedTask>) {
        val json = JSONArray()
        tasks.forEach { task ->
            json.put(
                JSONObject()
                    .put("id", task.id)
                    .put("title", task.title)
                    .put("completed", task.completed),
            )
        }
        preferences.edit().putString(KEY_TASKS, json.toString()).apply()
    }

    fun saveFeedUrls(urls: List<String>) {
        val json = JSONArray()
        urls.forEach(json::put)
        preferences.edit().putString(KEY_FEEDS, json.toString()).apply()
    }

    suspend fun refreshArticles(): FeedRefreshResult = withContext(Dispatchers.IO) {
        val urls = decodeStrings(preferences.getString(KEY_FEEDS, null))
        val cached = decodeArticles(preferences.getString(KEY_ARTICLES, null))
        if (urls.isEmpty()) return@withContext FeedRefreshResult(cached)

        val loaded = mutableListOf<QuickFeedArticle>()
        val errors = mutableListOf<String>()
        urls.take(MAX_FEEDS).forEach { feedUrl ->
            try {
                loaded += fetchFeed(feedUrl)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                errors += exception.message ?: "Unable to load $feedUrl"
            }
        }

        if (loaded.isNotEmpty()) {
            val articles = loaded.distinctBy { it.link }.take(MAX_ARTICLES)
            preferences.edit().putString(KEY_ARTICLES, encodeArticles(articles)).apply()
            FeedRefreshResult(articles, errors.takeIf { it.isNotEmpty() }?.joinToString("\n"))
        } else {
            FeedRefreshResult(
                cached,
                errors.takeIf { it.isNotEmpty() }?.joinToString("\n") ?: "No articles were returned by these feeds.",
            )
        }
    }

    private fun fetchFeed(feedUrl: String): List<QuickFeedArticle> {
        val url = URL(feedUrl)
        require(url.protocol == "http" || url.protocol == "https") { "Only HTTP(S) feed URLs are supported." }
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECTION_TIMEOUT_MS
        connection.readTimeout = CONNECTION_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "ShashwatLauncher-QuickFeed/1.0")
        activeConnections.add(connection)
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("Feed request returned HTTP ${connection.responseCode}.")
            }
            connection.inputStream.use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
                parser.setInput(input, null)
                return parseArticles(parser)
            }
        } finally {
            activeConnections.remove(connection)
            connection.disconnect()
        }
    }

    private fun parseArticles(parser: XmlPullParser): List<QuickFeedArticle> {
        val articles = mutableListOf<QuickFeedArticle>()
        var event = parser.eventType
        var insideEntry = false
        var title = ""
        var link = ""
        var description = ""
        var date = ""
        var currentTag = ""

        while (event != XmlPullParser.END_DOCUMENT && articles.size < MAX_ARTICLES) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.lowercase()
                    if (currentTag == "item" || currentTag == "entry") {
                        insideEntry = true
                        title = ""
                        link = ""
                        description = ""
                        date = ""
                    } else if (insideEntry && currentTag == "link") {
                        link = parser.getAttributeValue(null, "href").orEmpty()
                            .ifBlank { parser.getAttributeValue(null, "url").orEmpty() }
                    }
                }

                XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (insideEntry) {
                    val text = parser.text.orEmpty().trim()
                    when (currentTag) {
                        "title" -> title = text
                        "link" -> if (link.isBlank()) link = text
                        "description", "summary", "content", "encoded" -> description = text
                        "pubdate", "published", "updated", "date" -> date = text
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase()
                    if (insideEntry && (tag == "item" || tag == "entry")) {
                        if (title.isNotBlank() && link.startsWith("http")) {
                            articles += QuickFeedArticle(title, link, description, date)
                        }
                        insideEntry = false
                    }
                    currentTag = ""
                }
            }
            event = parser.nextToken()
        }
        return articles
    }

    private fun decodeTasks(value: String?): List<QuickFeedTask> = decodeArray(value) { item ->
        QuickFeedTask(
            id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
            title = item.optString("title"),
            completed = item.optBoolean("completed"),
        )
    }.filter { it.title.isNotBlank() }

    private fun decodeStrings(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return try {
            val json = JSONArray(value)
            (0 until json.length()).map { json.optString(it).trim() }.filter(String::isNotEmpty)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun decodeArticles(value: String?): List<QuickFeedArticle> = decodeArray(value) { item ->
        QuickFeedArticle(
            title = item.optString("title"),
            link = item.optString("link"),
            description = item.optString("description"),
            date = item.optString("date"),
        )
    }

    private fun <T> decodeArray(value: String?, decode: (JSONObject) -> T): List<T> {
        if (value.isNullOrBlank()) return emptyList()
        return try {
            val json = JSONArray(value)
            (0 until json.length()).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                decode(item)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeArticles(articles: List<QuickFeedArticle>): String {
        val json = JSONArray()
        articles.forEach { article ->
            json.put(
                JSONObject()
                    .put("title", article.title)
                    .put("link", article.link)
                    .put("description", article.description)
                    .put("date", article.date),
            )
        }
        return json.toString()
    }

    private companion object {
        const val PREFERENCES_NAME = "quick_feed"
        const val KEY_NOTES = "notes"
        const val KEY_TASKS = "tasks"
        const val KEY_FEEDS = "feed_urls"
        const val KEY_ARTICLES = "articles"
        const val CONNECTION_TIMEOUT_MS = 8_000
        const val MAX_FEEDS = 8
        const val MAX_ARTICLES = 24
    }
}
