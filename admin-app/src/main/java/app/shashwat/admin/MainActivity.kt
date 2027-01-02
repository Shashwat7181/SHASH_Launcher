package app.shashwat.admin

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AdminApp(applicationContext)
        }
    }
}

private enum class AdminSection {
    Overview,
    Installations,
    Events,
    Controls,
    Audit,
}

@Composable
private fun AdminApp(context: Context) {
    val prefs = context.getSharedPreferences("admin_session", Context.MODE_PRIVATE)
    var accessToken by remember { mutableStateOf(prefs.getString("access_token", null)) }
    var refreshToken by remember { mutableStateOf(prefs.getString("refresh_token", null)) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Ready") }
    var section by remember { mutableStateOf(AdminSection.Overview) }
    var installations by remember { mutableStateOf(JSONArray()) }
    var events by remember { mutableStateOf(JSONArray()) }
    var audit by remember { mutableStateOf(JSONArray()) }
    var notice by remember { mutableStateOf("") }
    var wallpaperUrl by remember { mutableStateOf("") }
    var announcement by remember { mutableStateOf("") }
    var maintenance by remember { mutableStateOf(false) }
    var betaEnabled by remember { mutableStateOf(true) }
    var minimumVersion by remember { mutableStateOf("") }
    var stableVersion by remember { mutableStateOf("") }
    var maintenancePin by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var emergencyKill by remember { mutableStateOf(false) }
    var rolloutPercentage by remember { mutableStateOf("100") }
    var targetChannel by remember { mutableStateOf("stable") }
    var minimumAndroidSdk by remember { mutableStateOf("") }
    var targetVersionCode by remember { mutableStateOf("") }
    var configVersion by remember { mutableStateOf(1L) }
    val scope = rememberCoroutineScope()

    suspend fun loadDashboard(token: String) {
        val installationsJson = supabaseRequest(
            path = "/rest/v1/launcher_installations" +
                "?select=install_id,app_version_code,app_version_name,android_sdk,device_family,first_seen_at,last_seen_at" +
                "&order=last_seen_at.desc&limit=1000",
            accessToken = token,
            method = "GET",
        )
        installations = JSONArray(installationsJson)

        val eventsJson = supabaseRequest(
            path = "/rest/v1/launcher_events" +
                "?select=id,install_id,event_name,event_time,metadata&order=event_time.desc&limit=1000",
            accessToken = token,
            method = "GET",
        )
        events = JSONArray(eventsJson)

        val auditJson = supabaseRequest(
            path = "/rest/v1/admin_actions" +
                "?select=id,actor_user_id,action,payload,created_at&order=created_at.desc&limit=500",
            accessToken = token,
            method = "GET",
        )
        audit = JSONArray(auditJson)

        val configJson = supabaseRequest(
            path = "/rest/v1/launcher_config" +
                "?select=id,admin_notice,force_wallpaper_url,maintenance_lock,maintenance_pin_hash," +
                "minimum_version_code,stable_version_code,beta_enabled,announcement," +
                "emergency_kill_switch,rollout_percentage,target_channel,minimum_android_sdk," +
                "target_version_code,scheduled_activation_at,config_version&id=eq.launcher&limit=1",
            accessToken = token,
            method = "GET",
        )
        val configRows = JSONArray(configJson)
        if (configRows.length() > 0) {
            val row = configRows.getJSONObject(0)
            notice = row.optString("admin_notice")
            wallpaperUrl = row.optString("force_wallpaper_url")
            announcement = row.optString("announcement")
            maintenance = row.optBoolean("maintenance_lock")
            betaEnabled = row.optBoolean("beta_enabled", true)
            minimumVersion = row.opt("minimum_version_code")
                ?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
            stableVersion = row.opt("stable_version_code")
                ?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
            emergencyKill = row.optBoolean("emergency_kill_switch")
            rolloutPercentage = row.optInt("rollout_percentage", 100).toString()
            targetChannel = row.optString("target_channel", "stable")
            minimumAndroidSdk = row.opt("minimum_android_sdk")
                ?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
            targetVersionCode = row.opt("target_version_code")
                ?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
            configVersion = row.optLong("config_version", 1L)
        }
        status = "Dashboard loaded"
    }

    suspend fun login(emailValue: String, passwordValue: String) {
        val payload = JSONObject()
            .put("email", emailValue.trim())
            .put("password", passwordValue)
        val response = JSONObject(
            supabaseRequest(
                path = "/auth/v1/token?grant_type=password",
                accessToken = null,
                method = "POST",
                body = payload,
            ),
        )
        val token = response.optString("access_token")
        val refresh = response.optString("refresh_token")
        if (token.isBlank()) throw IllegalStateException("Login failed")
        prefs.edit()
            .putString("access_token", token)
            .putString("refresh_token", refresh)
            .apply()
        accessToken = token
        refreshToken = refresh
        loadDashboard(token)
    }

    suspend fun saveConfig(token: String) {
        val nextVersion = configVersion + 1L
        val body = JSONObject()
            .put("admin_notice", notice)
            .put("force_wallpaper_url", wallpaperUrl)
            .put("maintenance_lock", maintenance)
            .put("beta_enabled", betaEnabled)
            .put("announcement", announcement)
            .put(
                "minimum_version_code",
                minimumVersion.trim().toLongOrNull(),
            )
            .put(
                "stable_version_code",
                stableVersion.trim().toLongOrNull(),
            )
            .put("emergency_kill_switch", emergencyKill)
            .put("rollout_percentage", rolloutPercentage.trim().toIntOrNull()?.coerceIn(0, 100) ?: 100)
            .put("target_channel", targetChannel.lowercase())
            .put("minimum_android_sdk", minimumAndroidSdk.trim().toIntOrNull())
            .put("target_version_code", targetVersionCode.trim().toLongOrNull())
            .put("config_version", nextVersion)
        if (maintenancePin.isNotBlank()) {
            val pinHash = MessageDigest.getInstance("SHA-256")
                .digest(maintenancePin.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            body.put("maintenance_pin_hash", pinHash)
        }
        supabaseRequest(
            path = "/rest/v1/launcher_config?id=eq.launcher",
            accessToken = token,
            method = "PATCH",
            body = body,
        )
        recordConfigHistory(token, nextVersion, body)
        val action = JSONObject()
            .put("action", "update_launcher_config")
            .put("payload", body)
        recordAdminAction(token, action)
        maintenancePin = ""
        configVersion = nextVersion
        status = "Configuration saved"
    }

    LaunchedEffect(accessToken) {
        val token = accessToken
        if (token != null) {
            try {
                withContext(Dispatchers.IO) { loadDashboard(token) }
            } catch (_: Exception) {
                status = "Saved session is invalid or expired"
                accessToken = null
                prefs.edit().remove("access_token").remove("refresh_token").apply()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        if (accessToken == null) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Shashwat Admin", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Admin email") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        scope.launch {
                            status = "Signing in..."
                            try {
                                withContext(Dispatchers.IO) { login(email, password) }
                            } catch (exception: Exception) {
                                status = "Login failed: ${exception.message}"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Secure sign in")
                }
                Text(status)
            }
            return@Column
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Shashwat Admin", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedButton(
                onClick = {
                    prefs.edit().remove("access_token").remove("refresh_token").apply()
                    accessToken = null
                    refreshToken = null
                },
            ) {
                Text("Logout")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AdminNavButton("Overview", section == AdminSection.Overview) {
                section = AdminSection.Overview
            }
            AdminNavButton("Apps", section == AdminSection.Installations) {
                section = AdminSection.Installations
            }
            AdminNavButton("Events", section == AdminSection.Events) {
                section = AdminSection.Events
            }
            AdminNavButton("Control", section == AdminSection.Controls) {
                section = AdminSection.Controls
            }
            AdminNavButton("Audit", section == AdminSection.Audit) {
                section = AdminSection.Audit
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(status)
            when (section) {
                AdminSection.Overview -> OverviewSection(installations, events)
                AdminSection.Installations -> InstallationsSection(
                    installations = installations,
                    search = search,
                    onSearchChange = { search = it },
                )
                AdminSection.Events -> EventsSection(events)
                AdminSection.Controls -> ControlsSection(
                    notice = notice,
                    onNoticeChange = { notice = it },
                    wallpaperUrl = wallpaperUrl,
                    onWallpaperUrlChange = { wallpaperUrl = it },
                    announcement = announcement,
                    onAnnouncementChange = { announcement = it },
                    maintenance = maintenance,
                    onMaintenanceChange = { maintenance = it },
                    betaEnabled = betaEnabled,
                    onBetaEnabledChange = { betaEnabled = it },
                    minimumVersion = minimumVersion,
                    onMinimumVersionChange = { minimumVersion = it },
                    stableVersion = stableVersion,
                    onStableVersionChange = { stableVersion = it },
                    emergencyKill = emergencyKill,
                    onEmergencyKillChange = { emergencyKill = it },
                    rolloutPercentage = rolloutPercentage,
                    onRolloutPercentageChange = { rolloutPercentage = it },
                    targetChannel = targetChannel,
                    onTargetChannelChange = { targetChannel = it },
                    minimumAndroidSdk = minimumAndroidSdk,
                    onMinimumAndroidSdkChange = { minimumAndroidSdk = it },
                    targetVersionCode = targetVersionCode,
                    onTargetVersionCodeChange = { targetVersionCode = it },
                    maintenancePin = maintenancePin,
                    onMaintenancePinChange = { maintenancePin = it },
                    onSave = {
                        val token = accessToken
                        if (token != null) {
                            scope.launch {
                                status = "Saving..."
                                try {
                                    withContext(Dispatchers.IO) { saveConfig(token) }
                                } catch (exception: Exception) {
                                    status = "Save failed: ${exception.message}"
                                }
                            }
                        }
                    },
                    onRefresh = {
                        val token = accessToken
                        if (token != null) {
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { loadDashboard(token) }
                                } catch (exception: Exception) {
                                    status = "Refresh failed: ${exception.message}"
                                }
                            }
                        }
                    },
                )
                AdminSection.Audit -> AuditSection(audit)
            }
        }
    }
}

@Composable
private fun AdminNavButton(label: String, selected: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = true) {
        Text(if (selected) "● $label" else label)
    }
}

@Composable
private fun OverviewSection(installations: JSONArray, events: JSONArray) {
    val byVersion = mutableMapOf<String, Int>()
    val byAndroid = mutableMapOf<String, Int>()
    val active = mutableSetOf<String>()
    val now = System.currentTimeMillis()
    for (index in 0 until installations.length()) {
        val row = installations.optJSONObject(index) ?: continue
        val version = row.optLong("app_version_code", 0L).toString()
        val android = row.optInt("android_sdk", 0).toString()
        byVersion[version] = byVersion.getOrDefault(version, 0) + 1
        byAndroid[android] = byAndroid.getOrDefault(android, 0) + 1
        active += row.optString("install_id")
    }

    val updateSuccess = (0 until events.length()).count {
        events.optJSONObject(it)?.optString("event_name") == "update_install_success"
    }
    val updateFailure = (0 until events.length()).count {
        events.optJSONObject(it)?.optString("event_name") == "update_install_failed"
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricCard("Installations", installations.length().toString(), Modifier.weight(1f))
        MetricCard("Recent events", events.length().toString(), Modifier.weight(1f))
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricCard("Update success", updateSuccess.toString(), Modifier.weight(1f))
        MetricCard("Update failures", updateFailure.toString(), Modifier.weight(1f))
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Launcher versions", fontWeight = FontWeight.Bold)
            byVersion.toSortedMap(compareByDescending<String> { it.toLongOrNull() ?: 0L })
                .forEach { (version, count) -> Text("Build $version: $count") }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Android SDK", fontWeight = FontWeight.Bold)
            byAndroid.toSortedMap(compareByDescending<String> { it.toIntOrNull() ?: 0 })
                .forEach { (sdk, count) -> Text("SDK $sdk: $count") }
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(title, fontSize = 12.sp)
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun InstallationsSection(
    installations: JSONArray,
    search: String,
    onSearchChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = search,
        onValueChange = onSearchChange,
        label = { Text("Search install ID, model or version") },
        modifier = Modifier.fillMaxWidth(),
    )
    val query = search.trim().lowercase()
    for (index in 0 until installations.length()) {
        val row = installations.optJSONObject(index) ?: continue
        val installId = row.optString("install_id")
        val model = row.optString("device_family")
        val version = row.optLong("app_version_code", 0L).toString()
        val sdk = row.optInt("android_sdk", 0).toString()
        val haystack = "$installId $model $version $sdk".lowercase()
        if (query.isNotBlank() && !haystack.contains(query)) continue
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(model.ifBlank { "Unknown device" }, fontWeight = FontWeight.Bold)
                Text("Build $version • Android SDK $sdk")
                Text("Last seen: ${row.optString("last_seen_at")}", fontSize = 12.sp)
                Text(installId, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun EventsSection(events: JSONArray) {
    val eventsByType = mutableMapOf<String, Int>()
    for (index in 0 until events.length()) {
        val row = events.optJSONObject(index) ?: continue
        val name = row.optString("event_name", "unknown")
        eventsByType[name] = eventsByType.getOrDefault(name, 0) + 1
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Event totals", fontWeight = FontWeight.Bold)
            eventsByType.toSortedMap().forEach { (name, count) -> Text("$name: $count") }
        }
    }
    for (index in 0 until events.length()) {
        val row = events.optJSONObject(index) ?: continue
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(row.optString("event_name", "unknown"), fontWeight = FontWeight.Bold)
                Text(row.optString("event_time"), fontSize = 12.sp)
                val metadata = row.opt("metadata")
                if (metadata != null && metadata != JSONObject.NULL) {
                    Text(metadata.toString(), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun ControlsSection(
    notice: String,
    onNoticeChange: (String) -> Unit,
    wallpaperUrl: String,
    onWallpaperUrlChange: (String) -> Unit,
    announcement: String,
    onAnnouncementChange: (String) -> Unit,
    maintenance: Boolean,
    onMaintenanceChange: (Boolean) -> Unit,
    betaEnabled: Boolean,
    onBetaEnabledChange: (Boolean) -> Unit,
    minimumVersion: String,
    onMinimumVersionChange: (String) -> Unit,
    stableVersion: String,
    onStableVersionChange: (String) -> Unit,
    emergencyKill: Boolean,
    onEmergencyKillChange: (Boolean) -> Unit,
    rolloutPercentage: String,
    onRolloutPercentageChange: (String) -> Unit,
    targetChannel: String,
    onTargetChannelChange: (String) -> Unit,
    minimumAndroidSdk: String,
    onMinimumAndroidSdkChange: (String) -> Unit,
    targetVersionCode: String,
    onTargetVersionCodeChange: (String) -> Unit,
    maintenancePin: String,
    onMaintenancePinChange: (String) -> Unit,
    onSave: () -> Unit,
    onRefresh: () -> Unit,
) {
    OutlinedTextField(
        value = notice,
        onValueChange = onNoticeChange,
        label = { Text("Admin notice") },
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
    )
    OutlinedTextField(
        value = wallpaperUrl,
        onValueChange = onWallpaperUrlChange,
        label = { Text("Forced HTTPS wallpaper URL") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = announcement,
        onValueChange = onAnnouncementChange,
        label = { Text("Launcher announcement") },
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
    )
    OutlinedTextField(
        value = minimumVersion,
        onValueChange = onMinimumVersionChange,
        label = { Text("Minimum version code") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = stableVersion,
        onValueChange = onStableVersionChange,
        label = { Text("Stable version code") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = rolloutPercentage,
        onValueChange = onRolloutPercentageChange,
        label = { Text("Rollout percentage (0-100)") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = targetChannel,
        onValueChange = onTargetChannelChange,
        label = { Text("Target channel: stable, beta, alpha, nightly") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = minimumAndroidSdk,
        onValueChange = onMinimumAndroidSdkChange,
        label = { Text("Minimum Android SDK") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = targetVersionCode,
        onValueChange = onTargetVersionCodeChange,
        label = { Text("Target exact version code") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = maintenancePin,
        onValueChange = onMaintenancePinChange,
        label = { Text("Set new maintenance PIN") },
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Maintenance lock")
                Switch(checked = maintenance, onCheckedChange = onMaintenanceChange)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Beta channel enabled")
                Switch(checked = betaEnabled, onCheckedChange = onBetaEnabledChange)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Emergency update kill switch")
                Switch(checked = emergencyKill, onCheckedChange = onEmergencyKillChange)
            }
        }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onRefresh, modifier = Modifier.weight(1f)) {
            Text("Refresh")
        }
        Button(onClick = onSave, modifier = Modifier.weight(1f)) {
            Text("Save configuration")
        }
    }
}

@Composable
private fun AuditSection(audit: JSONArray) {
    if (audit.length() == 0) {
        Text("No admin actions recorded.")
        return
    }
    for (index in 0 until audit.length()) {
        val row = audit.optJSONObject(index) ?: continue
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(row.optString("action"), fontWeight = FontWeight.Bold)
                Text(row.optString("created_at"), fontSize = 12.sp)
                val payload = row.opt("payload")
                if (payload != null && payload != JSONObject.NULL) {
                    Text(payload.toString(), fontSize = 11.sp)
                }
            }
        }
    }
}

private suspend fun recordAdminAction(token: String, action: JSONObject) {
    val userId = getAuthenticatedUserId(token)
    val payload = JSONObject()
        .put("actor_user_id", userId)
        .put("action", action.optString("action"))
        .put("payload", action.optJSONObject("payload"))
    supabaseRequest(
        path = "/rest/v1/admin_actions",
        accessToken = token,
        method = "POST",
        body = payload,
    )
}

private suspend fun recordConfigHistory(token: String, version: Long, config: JSONObject) {
    val userId = getAuthenticatedUserId(token)
    val payload = JSONObject()
        .put("actor_user_id", userId)
        .put("config_version", version)
        .put("config", config)
    supabaseRequest(
        path = "/rest/v1/launcher_config_history",
        accessToken = token,
        method = "POST",
        body = payload,
    )
}

private suspend fun getAuthenticatedUserId(token: String): String {
    val userJson = JSONObject(
        supabaseRequest(
            path = "/auth/v1/user",
            accessToken = token,
            method = "GET",
        ),
    )
    val userId = userJson.optString("id")
    if (userId.isBlank()) throw IllegalStateException("Could not identify admin user")
    return userId
}

private suspend fun supabaseRequest(
    path: String,
    accessToken: String?,
    method: String,
    body: JSONObject? = null,
): String = withContext(Dispatchers.IO) {
    val connection = URL("${BuildConfig.SUPABASE_URL}$path").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.useCaches = false
        connection.requestMethod = method
        connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
        val token = accessToken ?: BuildConfig.SUPABASE_PUBLISHABLE_KEY
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body.toString()) }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IOException("Supabase returned HTTP $code: $text")
        text
    } finally {
        connection.disconnect()
    }
}
