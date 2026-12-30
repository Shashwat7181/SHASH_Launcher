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
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SmartspacerPluginDiscovery(private val context: Context) {
    private val registry = SmartspacerRegistry(context)
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val registeredReceiver = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        refresh()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        val registered = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(packageReceiver, filter)
            }
        }.isSuccess
        if (!registered) {
            started.set(false)
            scope.cancel()
            return
        }
        registeredReceiver.set(true)
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        if (registeredReceiver.compareAndSet(true, false)) {
            runCatching { context.unregisterReceiver(packageReceiver) }
        }
        scope.cancel()
        registry.close()
    }

    fun refresh() {
        scope.launch {
            val packageManager = context.packageManager
            val providers = mutableListOf<SmartspacerPluginEntity>()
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
                    providers +=
                        SmartspacerPluginEntity(
                            packageName = packageName,
                            authorityPrefix = provider.authority.orEmpty(),
                            label = label,
                        )
                }
            }
            registry.replacePlugins(providers.distinctBy { it.packageName })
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
