package io.github.cyberowl7.nagare.ui.settings

import android.content.Context
import android.content.Intent

/**
 * Restarts Nagare (a fresh process), so a staged restore is put in place before anything opens the data
 * (BackupManager.applyPending in NagareApp).
 */
fun restartNagare(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    val component = launch.component ?: return
    context.startActivity(Intent.makeRestartActivityTask(component))
    Runtime.getRuntime().exit(0)
}
