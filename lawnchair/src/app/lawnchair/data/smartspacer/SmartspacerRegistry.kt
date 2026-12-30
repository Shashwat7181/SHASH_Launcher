/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Inbuilt Shashwat Smartspace target and plugin registry.
 */

package app.lawnchair.data.smartspacer

import android.content.Context
import app.lawnchair.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class SmartspacerRegistry(context: Context) {
    private val dao = AppDatabase.INSTANCE.get(context).smartspacerDao()
    private var scope = CoroutineScope(Dispatchers.IO)

    val targets: Flow<List<SmartspacerTargetEntity>> =
        dao.getEnabledTargets().shareIn(scope, SharingStarted.WhileSubscribed(), replay = 1)

    val complications: Flow<List<SmartspacerComplicationEntity>> =
        dao.getEnabledComplications().shareIn(scope, SharingStarted.WhileSubscribed(), replay = 1)

    val plugins: Flow<List<SmartspacerPluginEntity>> =
        dao.getEnabledPlugins().shareIn(scope, SharingStarted.WhileSubscribed(), replay = 1)

    fun registerTarget(target: SmartspacerTargetEntity) {
        scope.launch { dao.upsertTarget(target) }
    }

    fun registerTargets(targets: List<SmartspacerTargetEntity>) {
        if (targets.isEmpty()) return
        scope.launch { dao.upsertTargets(targets) }
    }

    fun removeTarget(id: String) {
        scope.launch { dao.deleteTarget(id) }
    }

    fun registerComplication(complication: SmartspacerComplicationEntity) {
        scope.launch { dao.upsertComplication(complication) }
    }

    fun removeComplication(id: String) {
        scope.launch { dao.deleteComplication(id) }
    }

    fun registerRequirement(requirement: SmartspacerRequirementEntity) {
        scope.launch { dao.upsertRequirement(requirement) }
    }

    fun removeRequirements(targetId: String) {
        scope.launch { dao.deleteRequirements(targetId) }
    }

    fun registerPlugin(plugin: SmartspacerPluginEntity) {
        scope.launch { dao.upsertPlugin(plugin) }
    }

    fun replacePlugins(plugins: List<SmartspacerPluginEntity>) {
        scope.launch { dao.replacePlugins(plugins) }
    }

    fun removePlugin(packageName: String) {
        scope.launch { dao.deletePlugin(packageName) }
    }

    fun requirements(targetId: String): Flow<List<SmartspacerRequirementEntity>> = dao.getRequirements(targetId)

    suspend fun exportBackupJson(): String {
        val json = JSONObject()
        val targets = dao.getEnabledTargets().first()
        val targetArray = JSONArray()
        targets.forEach { target ->
            targetArray.put(
                JSONObject()
                    .put("id", target.id)
                    .put("authority", target.authority)
                    .put("packageName", target.packageName)
                    .put("label", target.label)
                    .put("configurationJson", target.configurationJson)
                    .put("enabled", target.enabled)
                    .put("rank", target.rank),
            )
        }
        json.put("targets", targetArray)
        return json.toString()
    }

    fun close() {
        scope.cancel()
    }
}
