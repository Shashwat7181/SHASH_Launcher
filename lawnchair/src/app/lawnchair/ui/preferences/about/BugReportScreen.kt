/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Custom bug reporting for Shashwat Launcher.
 */

package app.lawnchair.ui.preferences.about

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import com.android.launcher3.BuildConfig
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val reportCategories = listOf("Bug", "Crash", "Feed", "UI", "Performance", "Suggestion")

@Composable
fun BugReportScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var category by remember { mutableStateOf(reportCategories.first()) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var expectedResult by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    PreferenceLayout(
        label = "Report a problem",
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        Text(
            text = "Help Shashwat Mishra improve Shashwat Launcher.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            reportCategories.forEach { item ->
                FilterChip(
                    selected = category == item,
                    onClick = { category = item },
                    label = { Text(item) },
                )
            }
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(100) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Short title") },
            placeholder = { Text("Example: Feed refresh freezes the launcher") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it.take(2000) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("What happened?") },
            minLines = 4,
            maxLines = 7,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        OutlinedTextField(
            value = steps,
            onValueChange = { steps = it.take(2000) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Steps to reproduce") },
            placeholder = { Text("1. Open Feed\n2. Tap refresh\n3. ...") },
            minLines = 3,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        OutlinedTextField(
            value = expectedResult,
            onValueChange = { expectedResult = it.take(1000) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Expected result") },
            minLines = 2,
            maxLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )

        Spacer(Modifier.height(4.dp))
        Button(
            onClick = {
                if (title.trim().isEmpty() || description.trim().isEmpty()) {
                    Toast.makeText(context, "Add a title and description.", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                submitting = true
                statusMessage = null
                scope.launch {
                    val report = createStructuredReport(
                        context = context,
                        category = category,
                        title = title.trim(),
                        description = description.trim(),
                        steps = steps.trim(),
                        expectedResult = expectedResult.trim(),
                    )
                    val submitted = withContext(Dispatchers.IO) {
                        submitToAdminBackend(report)
                    }
                    saveReportLocally(context, report)
                    statusMessage = if (submitted) {
                        "Report sent to Shashwat Mishra."
                    } else {
                        "Report saved on this device. Open GitHub to submit it."
                    }
                    submitting = false
                    if (!submitted) {
                        openGitHubIssue(context, report)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !submitting,
        ) {
            Text(if (submitting) "Sending report..." else "Send report")
        }

        statusMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private data class ShashwatReport(
    val category: String,
    val title: String,
    val description: String,
    val steps: String,
    val expectedResult: String,
    val deviceInfo: String,
)

private fun createStructuredReport(
    context: Context,
    category: String,
    title: String,
    description: String,
    steps: String,
    expectedResult: String,
): ShashwatReport {
    val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
    val deviceInfo = buildString {
        appendLine("- Brand: ${Build.BRAND}")
        appendLine("- Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("- Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("- App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("- Commit: ${BuildConfig.COMMIT_HASH}")
        appendLine("- Device ID: ${androidId.take(12)}")
    }.trim()
    return ShashwatReport(category, title, description, steps, expectedResult, deviceInfo)
}

private fun submitToAdminBackend(report: ShashwatReport): Boolean {
    val connection = URL(REPORT_BACKEND_URL).openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = 7000
        connection.readTimeout = 7000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.useCaches = false
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setRequestProperty("Accept", "application/json")
        val payload = JSONObject()
            .put("title", report.title)
            .put("category", report.category)
            .put("description", report.description)
            .put("steps", report.steps)
            .put("expectedResult", report.expectedResult)
            .put("deviceInfo", report.deviceInfo)
        connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(payload.toString()) }
        connection.responseCode in 200..299
    } catch (_: Exception) {
        false
    } finally {
        connection.disconnect()
    }
}

private suspend fun saveReportLocally(context: Context, report: ShashwatReport): File? = withContext(Dispatchers.IO) {
    try {
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val folder = File(context.filesDir, "reports").apply { mkdirs() }
        val file = File(folder, "report-$timestamp.txt")
        file.writeText(formatReport(report))
        file
    } catch (_: IOException) {
        null
    }
}

private fun formatReport(report: ShashwatReport): String = buildString {
    appendLine("SHASHWAT LAUNCHER USER REPORT")
    appendLine("Category: ${report.category}")
    appendLine("Title: ${report.title}")
    appendLine()
    appendLine("Description:")
    appendLine(report.description)
    appendLine()
    appendLine("Steps to reproduce:")
    appendLine(report.steps.ifBlank { "Not provided" })
    appendLine()
    appendLine("Expected result:")
    appendLine(report.expectedResult.ifBlank { "Not provided" })
    appendLine()
    appendLine("Device information:")
    appendLine(report.deviceInfo)
}

private fun openGitHubIssue(context: Context, report: ShashwatReport) {
    val body = formatReport(report)
    val url = Uri.parse("https://github.com/Shashwat7181/SHASH_Launcher/issues/new").buildUpon()
        .appendQueryParameter("template", "bug_report.yaml")
        .appendQueryParameter("title", "[${report.category}] ${report.title}")
        .appendQueryParameter("labels", "bug,status: needs triage")
        .appendQueryParameter("body", body)
        .build()
    context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private const val REPORT_BACKEND_URL =
    "https://django-backened-portfolio.onrender.com/api/launcher/report/"
