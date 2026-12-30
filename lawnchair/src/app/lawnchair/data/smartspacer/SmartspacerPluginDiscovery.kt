/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Inbuilt Shashwat Smartspace-compatible plugin discovery.
 */

package app.lawnchair.data.smartspacer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SmartspacerPluginDiscovery(private val context: Context) {
    private val registry = SmartspacerRegistry(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start() {
        refresh()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        context.registerReceiver(packageReceiver, filter)
    }

    fun refresh() {
        scope.launch {
            val packageManager = context.packageManager
            val providers = mutableListOf<String>()
            PROVIDER_ACTIONS.forEach { action ->
                val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    packageManager.queryIntentContentProviders(
                        Intent(action),
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.queryIntentContentProviders(Intent(action), PackageManager.MATCH_DEFAULT_ONLY)
                }
                resolved.mapNotNull { it.providerInfo }.forEach { provider ->
                    val packageName = provider.packageName
                    val label = runCatching {
                        packageManager.getApplicationLabel(
                            packageManager.getApplicationInfo(
                                packageName,
                                PackageManager.GET_META_DATA,
                            ),
                        ).toString()
                    }.getOrElse { packageName }
                    registry.registerPlugin(
                        SmartspacerPluginEntity(
                            packageName = packageName,
                            authorityPrefix = provider.authority.orEmpty(),
                            label = label,
                        ),
                    )
                }
                providers += resolved.mapNotNull { it.providerInfo?.packageName }
            }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refresh()
        }
    }

    companion object {
        const val ACTION_TARGET = "com.kieronquinn.app.smartspacer.TARGET"
        const val ACTION_COMPLICATION = "com.kieronquinn.app.smartspacer.COMPLICATION"
        const val ACTION_REQUIREMENT = "com.kieronquinn.app.smartspacer.REQUIREMENT"
        val PROVIDER_ACTIONS = listOf(ACTION_TARGET, ACTION_COMPLICATION, ACTION_REQUIREMENT)
    }
}
