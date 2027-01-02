package de.familienwecker.famwake.util

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import de.familienwecker.famwake.BuildConfig

/**
 * Initialisiert Firebase App Check vor dem ersten Firestore-/Functions-Zugriff.
 * Debug-Builds laden die DebugAppCheckProviderFactory dynamisch, damit `firebase-appcheck-debug`
 * strikt als `debugImplementation` deklariert bleibt und 0 Bytes im Release landet.
 */
object AppCheckInstaller {
    private const val TAG = "AppCheckInstaller"

    @Volatile
    private var installed = false

    @Synchronized
    fun install(context: Context, isDebug: Boolean) {
        if (installed) return
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            val factory: AppCheckProviderFactory = if (isDebug) {
                runCatching {
                    val clazz = Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
                    clazz.getMethod("getInstance").invoke(null) as AppCheckProviderFactory
                }.getOrElse { PlayIntegrityAppCheckProviderFactory.getInstance() }
            } else {
                PlayIntegrityAppCheckProviderFactory.getInstance()
            }
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(factory)
            installed = true
        }.onFailure { err ->
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "AppCheck initialization failed (non-fatal): ${err.message}")
            }
        }
    }
}
