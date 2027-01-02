package app.lawnchair.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.net.Uri
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.admin.LauncherTelemetry
import org.json.JSONObject

class UpdateCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == SoftwareUpdateManager.ACTION_UPDATE_INSTALL_STATUS) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                val userActionIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
                }
                userActionIntent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
                return
            }
            val manager = SoftwareUpdateManager.getInstance(context)
            val message = when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> null
                PackageInstaller.STATUS_SUCCESS -> null
                PackageInstaller.STATUS_FAILURE_CONFLICT,
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                    context.getString(com.android.launcher3.R.string.software_update_package_conflict)
                else -> context.getString(com.android.launcher3.R.string.software_update_install_failed)
            }
            if (message != null) {
                manager.updateInstallMessage(message)
            }
            if (status == PackageInstaller.STATUS_SUCCESS) {
                LauncherTelemetry.recordEvent(
                    context,
                    "update_install_success",
                    JSONObject().put("status", status),
                )
                manager.updateInstallComplete()
                val launchIntent = Intent(context, PreferenceActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    data = Uri.parse("lawnchair://settings/software-update")
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                }
                context.startActivity(launchIntent)
            } else {
                LauncherTelemetry.recordEvent(
                    context,
                    "update_install_failed",
                    JSONObject().put("status", status),
                )
            }
            return
        }
        val pendingResult = goAsync()
        SoftwareUpdateManager.getInstance(context).runScheduledCheck()
            .invokeOnCompletion { pendingResult.finish() }
    }
}

class UpdateCheckBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val pendingResult = goAsync()
            SoftwareUpdateManager.getInstance(context).runScheduledCheck()
                .invokeOnCompletion { pendingResult.finish() }
        }
    }
}
