package de.familienwecker.famwake.util

import android.content.Context
import android.util.Log
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.IntegrityTokenRequest
import com.google.firebase.functions.FirebaseFunctions
import com.aptabase.Aptabase
import de.familienwecker.famwake.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class DeviceTrustLevel {
    TRUSTED,   // Gerät besteht den Integritätscheck
    UNTRUSTED, // Gerät ist manipuliert (Root, modifizierte App, etc.)
    UNKNOWN    // Check nicht möglich (kein Netz, API-Fehler, Timeout) → fail-open
}

/**
 * Führt den Play Integrity Check durch und loggt das Ergebnis via Aptabase.
 *
 * Monitoring-Modus (v1.7.7): ENFORCEMENT_ENABLED = false.
 * In diesem Modus wird der Check immer durchgeführt und geloggt,
 * aber nie blockiert – der Rückgabewert ist immer UNKNOWN.
 * Erst wenn ENFORCEMENT_ENABLED = true gesetzt wird (v1.7.8+),
 * greift die echte Sperre für UNTRUSTED-Geräte.
 *
 * v1.7.10: Server-side Verification via Cloud Function statt lokalem JWT-Decode.
 * Gibt erstmals echte TRUSTED-Werte zurück (lokaler Decode lieferte immer UNKNOWN).
 */
class DeviceTrustManager(private val context: Context) {

    companion object {
        private const val TAG = "DeviceTrustManager"
        private const val FIREBASE_REGION = "europe-west3"

        // Monitoring-Phase Default: auf true setzbar, wenn echte Nutzungsdaten
        // aus Aptabase zeigen, dass keine legitimen Nutzer betroffen sind.
        const val DEFAULT_ENFORCEMENT_ENABLED = false

        // Nonce muss mind. 16 Zeichen lang sein (Play Integrity Anforderung)
        private val secureRandom = java.security.SecureRandom()
        private fun generateNonce(): String {
            val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
            return (1..24).map { chars[secureRandom.nextInt(chars.length)] }.joinToString("")
        }
    }

    /** Steuert ob UNTRUSTED-Geräte gesperrt werden (Enforcement) oder nur geloggt wird (Monitoring). */
    var isEnforcementEnabled: Boolean = DEFAULT_ENFORCEMENT_ENABLED

    /**
     * Prüft die Geräteintegrität via Play Integrity API.
     *
     * Im Monitoring-Modus (isEnforcementEnabled = false):
     *   → Check + Log läuft, gibt aber immer UNKNOWN zurück (kein Blocking).
     *
     * Im Enforcement-Modus (isEnforcementEnabled = true):
     *   → UNTRUSTED-Geräte erhalten keinen Firebase-Sync.
     */
    suspend fun checkTrust(): DeviceTrustLevel = withContext(Dispatchers.IO) {
        val verdict = fetchVerdict()
        logVerdict(verdict)

        // Monitoring: Immer fail-open, Sync wird nie gesperrt
        if (!isEnforcementEnabled) return@withContext DeviceTrustLevel.UNKNOWN

        verdict
    }

    private suspend fun fetchVerdict(): DeviceTrustLevel {
        return try {
            val nonce = generateNonce()
            val token = withTimeoutOrNull(5000L) {
                val manager = IntegrityManagerFactory.create(context)
                val request = IntegrityTokenRequest.builder()
                    .setNonce(nonce)
                    .build()
                manager.requestIntegrityToken(request).await().token()
            } ?: return DeviceTrustLevel.UNKNOWN // Timeout → fail-open

            // Token serverseitig via Cloud Function verifizieren.
            // Lokales JWT-Decoding liefert immer UNKNOWN, da das Token signiert ist
            // und die Signatur nur mit dem Google-Schlüssel serverseitig prüfbar ist.
            verifyTokenServerSide(token, nonce)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "Play Integrity check failed: ${e.message}")
            }
            DeviceTrustLevel.UNKNOWN // Jeder Fehler → fail-open
        }
    }

    /**
     * Sendet das Integrity-Token an die Cloud Function `verifyIntegrityToken`,
     * die es serverseitig via Google Play Integrity API verifiziert.
     * Gibt UNKNOWN zurück wenn die Cloud Function nicht erreichbar ist (fail-open).
     */
    private suspend fun verifyTokenServerSide(token: String, nonce: String): DeviceTrustLevel {
        return try {
            val functions = FirebaseFunctions.getInstance(FIREBASE_REGION)
            val data = hashMapOf("token" to token, "nonce" to nonce)

            val result = withTimeoutOrNull(8000L) {
                functions.getHttpsCallable("verifyIntegrityToken")
                    .call(data)
                    .await()
            } ?: run {
                if (BuildConfig.DEBUG) Log.w(TAG, "Cloud Function timeout → UNKNOWN")
                return DeviceTrustLevel.UNKNOWN
            }

            @Suppress("UNCHECKED_CAST")
            val resultMap = result.data as? Map<String, Any>
            val trusted = resultMap?.get("trusted") as? Boolean

            when (trusted) {
                true  -> DeviceTrustLevel.TRUSTED
                false -> DeviceTrustLevel.UNTRUSTED
                null  -> DeviceTrustLevel.UNKNOWN // API_ERROR oder kein Ergebnis
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "Server verification failed: ${e.message}")
            }
            DeviceTrustLevel.UNKNOWN
        }
    }

    /**
     * Loggt das Ergebnis in Aptabase (privacy-first, kein User-Identifier).
     * Sichtbar im Aptabase-Dashboard unter "integrity_check".
     *
     * Nur in Release-Builds: Debug/Emulator-Daten würden die Monitoring-Statistik verfälschen.
     */
    private fun logVerdict(verdict: DeviceTrustLevel) {
        val verdictLabel = verdict.name // "TRUSTED", "UNTRUSTED", "UNKNOWN"
        if (!BuildConfig.DEBUG && de.familienwecker.famwake.FamWakeApplication.isAptabaseConfigured) {
            Aptabase.instance.trackEvent(
                "integrity_check",
                mapOf(
                    "verdict" to verdictLabel,
                    "enforcement" to isEnforcementEnabled.toString()
                )
            )
        }
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Integrity verdict: $verdictLabel (enforcement=$isEnforcementEnabled, telemetry skipped in debug)")
        }
    }
}

