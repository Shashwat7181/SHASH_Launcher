/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Inbuilt expanded Shashwat Smartspace panel for Shashwat Launcher.
 */

package app.lawnchair.smartspace

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.lawnchair.smartspace.model.hasIntent
import app.lawnchair.smartspace.provider.SmartspaceProvider
import com.android.launcher3.R

class SmartspacerExpandedPanelController(private val context: Context) {
    private var panel: ComposeView? = null
    private var host: ViewGroup? = null

    fun open() {
        if (panel != null) return
        val parent = context.findActivityDecor() ?: return
        host = parent
        panel = ComposeView(context).also { view ->
            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            view.setContent {
                ExpandedSmartspacerScreen(onClose = ::close)
            }
            view.elevation = 16.dp.value * context.resources.displayMetrics.density
            parent.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
    }

    fun close() {
        panel?.disposeComposition()
        val currentPanel = panel
        val currentHost = host
        if (currentPanel != null && currentHost != null) {
            currentHost.removeView(currentPanel)
        }
        panel = null
        host = null
    }

    private fun Context.findActivityDecor(): ViewGroup? {
        var current = this
        while (current is ContextWrapper) {
            if (current is Activity) {
                return current.window?.decorView as? ViewGroup
            }
            current = current.baseContext
        }
        return null
    }
}

@Composable
private fun ExpandedSmartspacerScreen(onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val provider = SmartspaceProvider.INSTANCE.get(context)
    val targets by provider.targets.collectAsState(initial = emptyList())

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        onClick = onClose,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Text(
                    text = "Shashwat Smartspace",
                    modifier = Modifier.padding(bottom = 4.dp),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            items(items = targets, key = { it.id }) { target ->
                val action = target.headerAction ?: target.baseAction
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = action.hasIntent) {
                                runCatching {
                                    when {
                                        action?.intent != null -> context.startActivity(action.intent)
                                        action?.pendingIntent != null -> action.pendingIntent.send()
                                        action?.onClick != null -> action.onClick.run()
                                    }
                                }
                            }
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.foundation.layout.Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = action?.title?.toString().orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            action?.subtitle?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    text = it.toString(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
