package de.familienwecker.famwake.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri

object BatteryUtils {
    /**
     * Prüft, ob die App von der Akku-Optimierung ausgenommen ist.
     * Ohne Ausnahme kann der Alarm durch "Doze Mode" verzögert werden.
     */
    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Öffnet die Systemeinstellungen, damit der Nutzer die Akku-Optimierung deaktivieren kann.
     */
    fun requestIgnoreBatteryOptimizations(context: Context) {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = "package:${context.packageName}".toUri()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        try {
            context.startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                android.util.Log.w("BatteryUtils", "No activity for battery optimization settings: ${e.message}")
            }
            runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                })
            }
        }
    }
}
