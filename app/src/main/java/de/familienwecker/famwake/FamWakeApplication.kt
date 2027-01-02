package de.familienwecker.famwake

import android.app.ActivityManager
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import android.provider.Settings
import de.familienwecker.famwake.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch


/**
 * Application-Klasse, die Singletons für Repositories bereitstellt.
 * Stellt sicher, dass [AppSettings] und [MemberRepository] nur einmal instanziiert werden.
 */
class FamWakeApplication : Application() {

    companion object {
        lateinit var instance: FamWakeApplication
            private set
        var isScreenshotMode = false
        var isAptabaseConfigured: Boolean = false
            private set
        @Volatile
        var isRevenueCatConfigured: Boolean = false
            private set
    }

    val appSettings: de.familienwecker.famwake.data.AppSettings by lazy {
        val settings = de.familienwecker.famwake.data.createDataStoreSettings(this)
        de.familienwecker.famwake.data.AppSettingsImpl(settings)
    }

    @Volatile
    private var unlockedInitialized = false

    val memberRepository: de.familienwecker.famwake.data.MemberRepository by lazy {
        val db = de.familienwecker.famwake.db.getDatabaseBuilder(this)
            .build()
        de.familienwecker.famwake.data.MemberRepository(db.memberDao())
    }

    val firebaseRepository: de.familienwecker.famwake.data.FirebaseRepository by lazy {
        de.familienwecker.famwake.data.FirebaseRepository()
    }


    override fun onCreate() {
        super.onCreate()
        instance = this
        // Push: Notification Channels einmalig registrieren (Android 8+, idempotent, Direct-Boot-sicher)
        NotificationChannels.register(this)

        // Direct Boot Guard: Credential-Encrypted Storage (DataStore, Room, Firebase)
        // ist vor dem ersten Entsperren nach einem Reboot noch nicht verfügbar.
        val userManager = getSystemService(android.os.UserManager::class.java)
        val isUserUnlocked = userManager?.isUserUnlocked ?: true
        if (!isUserUnlocked) {
            val filter = android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED)
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                    if (intent?.action == android.content.Intent.ACTION_USER_UNLOCKED) {
                        runCatching { unregisterReceiver(this) }
                        ensureUnlockedInitialized()
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
            return
        }

        ensureUnlockedInitialized()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            com.airbnb.lottie.LottieCompositionFactory.clearCache(this)
        }
    }

    @Synchronized
    fun ensureUnlockedInitialized() {
        if (unlockedInitialized) return
        unlockedInitialized = true

        // App Check vor dem ersten Firestore-/Functions-Zugriff initialisieren (#84)
        val isDebugBuild = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 || BuildConfig.DEBUG
        de.familienwecker.famwake.util.AppCheckInstaller.install(this, isDebugBuild)

        // O7: Persistente Firestore-Offline-Persistenz konfigurieren – muss VOR dem ersten Firestore-Zugriff sein
        de.familienwecker.famwake.data.FirebaseRepository.configurePersistentCache()
        // S2: Debug-Logging im shared-Modul an BuildConfig koppeln
        de.familienwecker.famwake.data.FirebaseRepository.debugLogging = BuildConfig.DEBUG
        de.familienwecker.famwake.data.MemberRepository.debugLogging = BuildConfig.DEBUG
        // Aptabase – anonyme Nutzungsanalyse (nur in produktiven Release-Builds mit gesetzter Config)
        val isTestLab = try {
            Settings.System.getString(contentResolver, "firebase.test.lab") == "true"
        } catch (_: Exception) { false }
        val isTestHarness = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && try {
            ActivityManager.isRunningInUserTestHarness()
        } catch (_: Exception) { false }
        val isEmulator = Build.FINGERPRINT.startsWith("generic") ||
                Build.FINGERPRINT.startsWith("unknown") ||
                Build.MODEL.contains("google_sdk") ||
                Build.MODEL.contains("Emulator") ||
                Build.MODEL.contains("Android SDK built for x86") ||
                Build.HARDWARE.contains("goldfish") ||
                Build.HARDWARE.contains("ranchu") ||
                Build.PRODUCT.contains("sdk_google") ||
                Build.PRODUCT.contains("google_sdk") ||
                Build.PRODUCT.contains("sdk") ||
                Build.PRODUCT.contains("sdk_x86") ||
                Build.PRODUCT.contains("vbox86p") ||
                Build.PRODUCT.contains("emulator") ||
                Build.PRODUCT.contains("simulator") ||
                Build.DEVICE.contains("cuttlefish")
        val isDebug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 || isTestLab || isTestHarness || isEmulator || BuildConfig.DEBUG

        val aptaKey = BuildConfig.APTABASE_APP_KEY
        val aptaHost = BuildConfig.APTABASE_HOST
        if (!isDebug && aptaKey.isNotBlank() && aptaHost.isNotBlank()) {
            com.aptabase.Aptabase.instance.initialize(
                this,
                aptaKey,
                com.aptabase.InitOptions(host = aptaHost)
            )
            isAptabaseConfigured = true
            com.aptabase.Aptabase.instance.trackEvent("app_launched", mapOf("debug" to false))
        }
        if (appSettings.isEveningReminderEnabled.value) {
            de.familienwecker.famwake.alarm.EveningReminderScheduler.schedule(this)
        }

        // Ausstehende Firestore-Writes (z.B. lastModifiedByUid) können nach einem
        // Familienwechsel mit PERMISSION_DENIED abgelehnt werden → dies ist erwartet
        // und darf nicht crashen. Echte Crashes werden weiter an den System-Handler geleitet.
        val systemHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val isFirestorePermissionDenied = throwable is com.google.firebase.firestore.FirebaseFirestoreException &&
                throwable.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
            val isMainThread = android.os.Looper.getMainLooper().thread == thread
            if (isFirestorePermissionDenied && !isMainThread) {
                if (BuildConfig.DEBUG) android.util.Log.w("FamWakeApp", "Ignoring expected background PERMISSION_DENIED: ${throwable.message}")
            } else {
                systemHandler?.uncaughtException(thread, throwable)
            }
        }
        // Installations-Zeitstempel setzen (nur beim allerersten Start)
        if (appSettings.installTime.value == 0L) {
            appSettings.setInstallTime(System.currentTimeMillis())
        }

        // Sprache "system" bleibt als Sentinel erhalten (Android 13+ App-Locale bzw. System-Fallback)
        // Initialize RevenueCat
        if (BuildConfig.DEBUG) {
            android.util.Log.d("FamWakeDonation", "Initializing RevenueCat...")
        }
        if (BuildConfig.REVENUECAT_PUBLIC_API_KEY.isEmpty()) {
            if (BuildConfig.DEBUG) {
                android.util.Log.e("FamWakeDonation", "RevenueCat API Key is empty! Please check local.properties or GitHub Secrets.")
            }
            // Kein return – rest von onCreate() soll weiter laufen
        } else {
            kotlinx.coroutines.MainScope().launch {
                try {
                    // N2: logLevel ersetzt das deprecated debugLogsEnabled
                    com.revenuecat.purchases.Purchases.logLevel =
                        if (BuildConfig.DEBUG) com.revenuecat.purchases.LogLevel.DEBUG
                        else com.revenuecat.purchases.LogLevel.WARN
                    val currentLang = appSettings.language.value
                    val fullLocale = when (currentLang) {
                        "da" -> "da-DK"
                        "de" -> "de-DE"
                        "en" -> "en-US"
                        "es" -> "es-ES"
                        "fr" -> "fr-FR"
                        "it" -> "it-IT"
                        "ja" -> "ja-JP"
                        "ko" -> "ko-KR"
                        "nl" -> "nl-NL"
                        "no" -> "nb-NO"
                        "pl" -> "pl-PL"
                        "pt" -> "pt-BR"
                        "ru" -> "ru-RU"
                        "sv" -> "sv-SE"
                        "tr" -> "tr-TR"
                        "uk" -> "uk-UA"
                        "zh" -> "zh-CN"
                        "id" -> "id-ID"
                        "vi" -> "vi-VN"
                        "bn" -> "bn-BD"
                        "mr" -> "mr-IN"
                        "hi" -> "hi-IN"
                        "system", "" -> java.util.Locale.getDefault().let { "${it.language}-${it.country}" }
                        else -> "en-US"
                    }
                    com.revenuecat.purchases.Purchases.configure(
                        com.revenuecat.purchases.PurchasesConfiguration.Builder(
                            this@FamWakeApplication,
                            BuildConfig.REVENUECAT_PUBLIC_API_KEY
                        )
                        .preferredUILocaleOverride(fullLocale)
                        .build()
                    )
                    isRevenueCatConfigured = true
                    if (BuildConfig.DEBUG) {
                        android.util.Log.d("FamWakeDonation", "RevenueCat initialized with key from BuildConfig")
                    }
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG) {
                        android.util.Log.e("FamWakeDonation", "RevenueCat initialization failed: ${e.message}")
                    }
                }
            }
        }
    }
}
