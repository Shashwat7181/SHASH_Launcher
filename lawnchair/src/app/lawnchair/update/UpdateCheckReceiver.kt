package app.lawnchair.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class UpdateCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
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
