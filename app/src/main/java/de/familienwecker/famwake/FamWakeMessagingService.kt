package de.familienwecker.famwake

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import de.familienwecker.famwake.BuildConfig
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

/**
 * Empfängt FCM-Nachrichten und verwaltet den Token-Lifecycle.
 * Token wird bei onNewToken() in users/{uid}/fcmTokens gespeichert,
 * damit Cloud Functions Pushes an dieses Gerät senden können.
 */
class FamWakeMessagingService : FirebaseMessagingService() {

    private val lastNotifTimestamps = HashMap<String, Long>()

    companion object {
        private const val TAG = "FamWakeMessaging"

        /**
         * Beim App-Start oder nach Login aufrufen: aktuellen Token holen und speichern.
         * Prüft den Push-Toggle – bei deaktiviertem Push wird der Token aus Firestore gelöscht.
         */
        fun refreshAndSaveToken(context: Context? = null) {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run {
                if (BuildConfig.DEBUG) Log.w(TAG, "refreshAndSaveToken: kein eingeloggter User – abgebrochen")
                return
            }
            // Push-Toggle aus SharedPreferences lesen (synchron, DataStore evtl. nicht geladen).
            // Ohne expliziten Context den Application-Context verwenden.
            val appContext = context ?: try { FamWakeApplication.instance } catch (_: Exception) { null }
            val pushEnabled = appContext?.getSharedPreferences("famwake_push_prefs", Context.MODE_PRIVATE)
                ?.getBoolean("push_enabled", true) ?: true
            
            if (BuildConfig.DEBUG) Log.d(TAG, "refreshAndSaveToken: push=$pushEnabled, fordere Token an")
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token ->
                    if (pushEnabled) {
                        if (BuildConfig.DEBUG) Log.d(TAG, "FCM-Token erhalten → speichere in Firestore (alerts=true)")
                        saveTokenToFirestore(uid, token, alertsEnabled = true)
                    } else {
                        if (BuildConfig.DEBUG) Log.d(TAG, "FCM-Token erhalten, Push OFF → speichere Silent-Only (alerts=false)")
                        saveTokenToFirestore(uid, token, alertsEnabled = false)
                    }
                }
                .addOnFailureListener { e ->
                    if (BuildConfig.DEBUG) Log.e(TAG, "FCM-Token anfordern fehlgeschlagen: ${e.message}")
                }
        }

        /**
         * Markiert den FCM Token in Firestore als silent-only (Push-Toggle OFF),
         * damit stille Background-Alarm-Resyncs weiterhin zugestellt werden (#85).
         */
        fun deleteToken() {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                saveTokenToFirestore(uid, token, alertsEnabled = false)
            }
        }

        /**
         * Beim Logout aufrufen: Token aus Firestore entfernen + lokalen Token löschen.
         */
        fun deleteTokenOnLogout() {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                deleteTokenFromFirestore(uid, token)
            }
            // FCM-Token auf Gerät ungültig machen
            FirebaseMessaging.getInstance().deleteToken()
                .addOnFailureListener { if (BuildConfig.DEBUG) Log.w(TAG, "FCM deleteToken fehlgeschlagen: ${it.message}") }
        }

        /**
         * Suspending-Variante: Wartet bis max. 3s auf die Firestore-Token-Löschung
         * (sofern noch eine Session aktiv ist) und invalidiert anschließend immer den lokalen Token.
         */
        suspend fun deleteTokenOnLogoutAsync() {
            val uid = FirebaseAuth.getInstance().currentUser?.uid
            kotlinx.coroutines.withTimeoutOrNull(3000L) {
                if (uid != null) {
                    try {
                        val token = FirebaseMessaging.getInstance().token.await()
                        val docId = sha256(token)
                        FirebaseFirestore.getInstance()
                            .collection("users").document(uid)
                            .collection("fcmTokens").document(docId)
                            .delete()
                            .await()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (BuildConfig.DEBUG) Log.w(TAG, "deleteTokenOnLogoutAsync Firestore delete failed: ${e.message}")
                    }
                }
                try {
                    FirebaseMessaging.getInstance().deleteToken().await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "deleteTokenOnLogoutAsync local deleteToken failed: ${e.message}")
                }
            }
        }

        private fun deleteTokenFromFirestore(uid: String, token: String) {
            val docId = sha256(token)
            FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .collection("fcmTokens").document(docId)
                .delete()
                .addOnSuccessListener { if (BuildConfig.DEBUG) Log.d(TAG, "Token aus Firestore gelöscht") }
                .addOnFailureListener { if (BuildConfig.DEBUG) Log.w(TAG, "Token-Delete fehlgeschlagen: ${it.message}") }
        }

        private fun saveTokenToFirestore(uid: String, token: String, alertsEnabled: Boolean = true) {
            // FCM-Tokens enthalten `:` – als Firestore-ID verboten.
            // SHA-256-Hash als sichere Dokument-ID; Token selbst als Feld.
            val docId = sha256(token)
            val tokenData = mapOf(
                "token"         to token,
                "platform"      to "android",
                "alertsEnabled" to alertsEnabled,
                "lastRefresh"   to com.google.firebase.Timestamp.now()
            )
            FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .collection("fcmTokens").document(docId)
                .set(tokenData, SetOptions.merge())
                .addOnSuccessListener { if (BuildConfig.DEBUG) Log.d(TAG, "Token erfolgreich in Firestore gespeichert") }
                .addOnFailureListener { if (BuildConfig.DEBUG) Log.e(TAG, "Token-Save fehlgeschlagen: ${it.message}") }
        }

        private fun sha256(input: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }

    /** Wird von Firebase aufgerufen wenn ein neuer Token generiert wird. */
    override fun onNewToken(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        // Push-Toggle prüfen – Token bleibt auch bei OFF für Silent-Resync registriert
        val pushEnabled = getSharedPreferences("famwake_push_prefs", MODE_PRIVATE)
            .getBoolean("push_enabled", true)
        saveTokenToFirestore(uid, token, alertsEnabled = pushEnabled)
    }

    /** Verarbeitet eingehende FCM-Datennachrichten und zeigt Notifications an. */
    override fun onMessageReceived(message: RemoteMessage) {
        val type = message.data["type"] ?: return

        // Stiller Background-Wecker-Resync läuft unabhängig vom Banner-Toggle (#85)
        if (type == "schedule_change") {
            kotlinx.coroutines.runBlocking {
                runCatching { de.familienwecker.famwake.alarm.BackgroundAlarmResyncer.resync(applicationContext) }
            }
        }

        // Push-Benachrichtigungen in der App deaktiviert oder explizit silentOnly → kein Banner.
        // SharedPreferences direkt lesen (synchron), weil DataStore bei Kaltstart
        // durch den FCM-Service noch nicht geladen sein kann (gibt Default=true zurück).
        val prefs = getSharedPreferences("famwake_push_prefs", MODE_PRIVATE)
        if (!prefs.getBoolean("push_enabled", true) || message.data["silentOnly"] == "true") return

        // Client-Debounce: doppelte Pushes desselben Typs innerhalb 10s ignorieren
        val now = System.currentTimeMillis()
        val lastTime = lastNotifTimestamps[type] ?: 0L
        if (now - lastTime < 10_000) return
        lastNotifTimestamps[type] = now
        val channel = when (type) {
            "schedule_change" -> NotificationChannels.SCHEDULE_CHANGE
            "bathroom_free" -> NotificationChannels.BATHROOM_FREE
            "family_joined", "family_left" -> NotificationChannels.FAMILY_EVENTS
            else -> NotificationChannels.FAMILY_EVENTS
        }
        // Lokalisierung via String-Ressourcen – unabhängig vom Server-Text
        val (title, body) = when (type) {
            "schedule_change" ->
                getString(R.string.notif_schedule_changed_title) to
                getString(R.string.notif_schedule_changed_body)
            "family_joined" ->
                getString(R.string.notif_member_joined_title) to
                getString(R.string.notif_member_joined_body)
            "family_left" ->
                getString(R.string.notif_member_left_title) to
                getString(R.string.notif_member_left_body)
            "bathroom_free" -> {
                val senderName = message.data["senderName"]
                val b = if (!senderName.isNullOrBlank()) {
                    getString(R.string.notif_bathroom_free_body_arg, senderName)
                } else {
                    getString(R.string.notif_bathroom_free_body)
                }
                getString(R.string.notif_bathroom_free_title) to b
            }
            else -> return
        }

        // Haptisches 2-Puls-Signal für "Bad ist frei!"
        if (type == "bathroom_free") {
            try {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 200, 100, 300), -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(longArrayOf(0, 200, 100, 300), -1)
                }
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) Log.w(TAG, "Vibrator trigger failed: ${e.message}")
            }
        }

        // Feste ID pro Typ: Falls doch ein Doppel-Push durchkommt, überschreibt er sich selbst
        val notifId = when (type) {
            "schedule_change" -> 1001
            "family_joined"   -> 1002
            "family_left"     -> 1003
            "bathroom_free"   -> 1004
            else              -> 1000
        }
        showNotification(title, body, channel, notifId)
    }

    private fun showNotification(title: String, body: String, channelId: String, notifId: Int) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notifId, notification)
    }
}
