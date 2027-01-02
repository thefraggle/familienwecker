package de.familienwecker.famwake.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import dev.gitlive.firebase.auth.FirebaseUser
import de.familienwecker.famwake.BuildConfig
import de.familienwecker.famwake.FamWakeApplication
import de.familienwecker.famwake.R
import de.familienwecker.famwake.data.AppError
import de.familienwecker.famwake.data.appErrorFromException
import de.familienwecker.famwake.data.toUiText
import de.familienwecker.famwake.data.AuthRepository
import de.familienwecker.famwake.data.FirebaseRepository
import de.familienwecker.famwake.data.GoogleSignInFailedException
import de.familienwecker.famwake.data.LoginFailedException
import de.familienwecker.famwake.data.AppSettings
import de.familienwecker.famwake.data.RegistrationFailedException
import de.familienwecker.famwake.ui.util.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.aptabase.Aptabase
import java.security.MessageDigest
import java.util.UUID

import de.familienwecker.famwake.data.IFirebaseRepository

class AuthViewModel @JvmOverloads constructor(
    application: Application,
    private val authRepository: AuthRepository = AuthRepository(),
    private val dbRepository: IFirebaseRepository = (application as FamWakeApplication).firebaseRepository
) : AndroidViewModel(application) {
    private val appSettings: AppSettings =
        (application as FamWakeApplication).appSettings

    sealed class AuthState {
        object Idle : AuthState()
        object Loading : AuthState()
        data class Authenticated(val user: FirebaseUser) : AuthState()
        data class Error(val message: UiText) : AuthState()
        object PasswordResetSuccess : AuthState()
        object AwaitingEmailVerification : AuthState()
    }

    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    /** E-Mail des aktuell eingeloggten (ggf. noch unverifiziert) Firebase-Users. */
    val currentUserEmail: String?
        get() = authRepository.currentUser?.email

    val isAnonymous: Boolean
        get() = authRepository.currentUser?.isAnonymous == true

    private val _isRestoringFamily = MutableStateFlow(false)
    val isRestoringFamily: StateFlow<Boolean> = _isRestoringFamily.asStateFlow()

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            checkCurrentUser()
        }
    }

    private fun checkCurrentUser() {
        val user = authRepository.currentUser
        if (user != null) {
            if (user.isEmailVerified || user.isAnonymous) {
                _isRestoringFamily.value = true
                // Push: Token auch bei Session-Restore sicherstellen
                de.familienwecker.famwake.FamWakeMessagingService.refreshAndSaveToken()
                _authState.value = AuthState.Authenticated(user)
                restoreUserFamily(user.uid)
            } else {
                _authState.value = AuthState.AwaitingEmailVerification
            }
        }
    }

    private fun restoreUserFamily(uid: String) {
        _isRestoringFamily.value = true
        viewModelScope.launch {
            try {
                // Primärpfad: getUserContext() via Cloud Function
                var pair: Pair<String, String>? = null
                val cfResult = withTimeoutOrNull(3000) {
                    dbRepository.getUserContext(uid)
                }
                if (cfResult != null && cfResult.isSuccess && cfResult.getOrNull() != null) {
                    pair = cfResult.getOrNull()
                } else {
                    // Fallback: Direkter Firestore-Pfad mit Cache & userIds-Query
                    if (BuildConfig.DEBUG) {
                        android.util.Log.w("AuthViewModel", "getUserContext returned null or failed, falling back to getUserFamily")
                    }
                    val fsResult = withTimeoutOrNull(2500) {
                        dbRepository.getUserFamily(uid, cachedJoinCode = appSettings.joinCode.value)
                    }
                    if (fsResult != null && fsResult.isSuccess) {
                        pair = fsResult.getOrNull()
                    }
                }

                if (pair != null) {
                    appSettings.setFamilyId(pair.first)
                    appSettings.setJoinCode(pair.second)

                    val familyName = withTimeoutOrNull(2000) { dbRepository.getFamilyName(pair.first) }
                    if (!familyName.isNullOrBlank()) {
                        appSettings.setFamilyName(familyName)
                    }

                    val claimedMember = withTimeoutOrNull(2000) { dbRepository.getClaimedMember(pair.first, uid) }

                    // Alarm-State nur bei echtem User-Wechsel auf neuem Device anpassen
                    val lastUid = appSettings.lastLoggedInUid.value
                    val isNewUser = lastUid != null && lastUid != uid
                    if (isNewUser) {
                        appSettings.setAlarmEnabled(claimedMember != null)
                    }
                    appSettings.setLastLoggedInUid(uid)

                    if (claimedMember != null) {
                        // Selbstheilung: Wenn der Member zu dieser Auth-UID gehört, verknüpfen wir ihn,
                        // selbst wenn die deviceId nach einer Neuinstallation/Clear abweicht.
                        appSettings.setMyMemberId(claimedMember.id)
                        appSettings.setMyMemberName(claimedMember.name)
                    }
                } else {
                    val lastUid = appSettings.lastLoggedInUid.value
                    if (lastUid != null && lastUid != uid) {
                        // Echter Account-Wechsel auf einen Account ohne Familie → alte lokale Familien-Daten bereinigen
                        appSettings.clearAll()
                    }
                    appSettings.setLastLoggedInUid(uid)
                    if (BuildConfig.DEBUG) {
                        android.util.Log.i("AuthViewModel", "restoreUserFamily: No family confirmed for user $uid.")
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) {
                    android.util.Log.e("AuthViewModel", "Error during restoreUserFamily: ${e.message}")
                }
            } finally {
                _isRestoringFamily.value = false
            }
        }
    }


    fun login(email: String, pass: String) {
        if (!isValidEmail(email)) {
            _authState.value = AuthState.Error(UiText.StringResource(R.string.error_invalid_email))
            return
        }
        if (pass.length < 8) {
            _authState.value = AuthState.Error(UiText.StringResource(R.string.error_password_too_short))
            return
        }
        _authState.value = AuthState.Loading

        viewModelScope.launch {
            val result = authRepository.login(email, pass)
            result.onSuccess { user ->
                if (user.isEmailVerified) {
                    if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                        android.util.Log.d("AuthViewModel", "User logged in and verified. Starting restoration...")
                    }
                    _isRestoringFamily.value = true
                    // Tracking: E-Mail-Login erfolgreich
                    Aptabase.instance.trackEvent("auth_login", mapOf("method" to "email"))
                    // Push: Token nach Login sicherstellen
                    de.familienwecker.famwake.FamWakeMessagingService.refreshAndSaveToken()
                    _authState.value = AuthState.Authenticated(user)
                    restoreUserFamily(user.uid)
                } else {
                    _authState.value = AuthState.AwaitingEmailVerification
                }
            }.onFailure { error ->
                _authState.value = AuthState.Error(appErrorFromException((error as? Exception) ?: Exception(error.message)).toUiText())
            }
        }
    }

    private fun resolvedBackendLanguage(): String {
        val stored = appSettings.language.value
        val code = if (stored.isBlank() || stored == "system") {
            de.familienwecker.famwake.data.AppSettingsImpl.normalizeLanguageCode(java.util.Locale.getDefault().toLanguageTag())
        } else {
            de.familienwecker.famwake.data.AppSettingsImpl.normalizeLanguageCode(stored)
        }
        return if (code == "zh") "zh-CN" else code
    }

    fun register(email: String, pass: String) {
        if (!isValidEmail(email)) {
            _authState.value = AuthState.Error(UiText.StringResource(R.string.error_invalid_email))
            return
        }
        if (pass.length < 8) {
            _authState.value = AuthState.Error(UiText.StringResource(R.string.error_password_too_short))
            return
        }
        _authState.value = AuthState.Loading
        val language = resolvedBackendLanguage()
        viewModelScope.launch {
            val result = authRepository.register(email, pass)
            result.onSuccess {
                val sendResult = authRepository.sendVerificationEmail(email, language)
                Aptabase.instance.trackEvent("auth_register")
                if (sendResult.isFailure) {
                    val err = sendResult.exceptionOrNull()
                    if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                        android.util.Log.e("AuthViewModel", "Failed to send verification email: $err")
                    }
                    _authState.value = AuthState.Error(appErrorFromException((err as? Exception) ?: Exception(err?.message)).toUiText())
                } else {
                    _authState.value = AuthState.AwaitingEmailVerification
                }
            }.onFailure { error ->
                _authState.value = AuthState.Error(appErrorFromException((error as? Exception) ?: Exception(error.message)).toUiText())
            }
        }
    }

    /**
     * M-5: Kompletter Google Sign-In Flow – von Nonce-Generierung bis Firebase-Auth.
     * Zwei-Stufen-Ansatz:
     * 1. Versuch mit bereits autorisierten Accounts (schnell, kein Dialog)
     * 2. Fallback: Account-Picker anzeigen (filterByAuthorizedAccounts=false, autoSelect=false)
     *    → behebt "kein Konto gefunden" bei Erstnutzung / auf nicht-Play-Store-APKs
     */
    fun signInWithGoogle(context: Context) {
        _authState.value = AuthState.Loading
        viewModelScope.launch {
            try {
                val credentialManager = CredentialManager.create(context)

                val rawNonce = UUID.randomUUID().toString()
                val hashedNonce = MessageDigest.getInstance("SHA-256")
                    .digest(rawNonce.toByteArray())
                    .fold("") { str, it -> str + "%02x".format(it) }

                val webClientId = context.getString(R.string.default_web_client_id)

                // Stufe 1: Nur bereits autorisierte Accounts (kein Dialog, schnell)
                val authorizedOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(true)
                    .setServerClientId(webClientId)
                    .setNonce(hashedNonce)
                    .setAutoSelectEnabled(true)
                    .build()

                val credential = try {
                    val request = GetCredentialRequest.Builder()
                        .addCredentialOption(authorizedOption)
                        .build()
                    credentialManager.getCredential(context, request).credential
                } catch (_: NoCredentialException) {
                    // Stufe 2: Kein autorisierter Account → Account-Picker anzeigen
                    val allAccountsOption = GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(false)
                        .setServerClientId(webClientId)
                        .setNonce(hashedNonce)
                        .setAutoSelectEnabled(false)
                        .build()

                    val fallbackRequest = GetCredentialRequest.Builder()
                        .addCredentialOption(allAccountsOption)
                        .build()
                    credentialManager.getCredential(context, fallbackRequest).credential
                }

                if (credential is androidx.credentials.CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                    // GoogleAuthProvider aus com.google.firebase.auth ist weiterhin nötig für den Credential-Typ
                    val firebaseCredential = com.google.firebase.auth.GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
                    // GitLive erwartet dev.gitlive.firebase.auth.AuthCredential
                    val gitliveCredential = dev.gitlive.firebase.auth.GoogleAuthProvider.credential(googleIdTokenCredential.idToken, null)
                    val authResult = authRepository.signInWithGoogleCredential(gitliveCredential)
                    authResult.onSuccess { user ->
                        // Tracking: Google Sign-In erfolgreich
                        Aptabase.instance.trackEvent("auth_login", mapOf("method" to "google"))
                        // Push: Token nach Google-Login sicherstellen
                        de.familienwecker.famwake.FamWakeMessagingService.refreshAndSaveToken()
                        _authState.value = AuthState.Authenticated(user)
                        restoreUserFamily(user.uid)
                    }.onFailure { error ->
                        _authState.value = AuthState.Error(appErrorFromException((error as? Exception) ?: Exception(error.message)).toUiText())
                    }
                } else {
                    _authState.value = AuthState.Error(UiText.StringResource(R.string.error_google_sign_in_failed_unknown))
                }
            } catch (_: NoCredentialException) {
                _authState.value = AuthState.Error(UiText.StringResource(R.string.login_google_error_no_account))
            } catch (e: GetCredentialException) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.w("AuthViewModel", "Google Sign-In failed: ${e.message}")
                }
                // F7: Netzwerk-Fehler vs. unbekannter Fehler differenzieren
                val isNetworkError = e.message?.contains("network", ignoreCase = true) == true
                    || e.message?.contains("timeout", ignoreCase = true) == true
                    || e.message?.contains("unable to resolve", ignoreCase = true) == true
                _authState.value = AuthState.Error(
                    if (isNetworkError) UiText.StringResource(R.string.error_network)
                    else UiText.StringResource(R.string.error_google_sign_in_failed_unknown)
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.e("AuthViewModel", "Unexpected Google Sign-In error: ${e.message}")
                }
                _authState.value = AuthState.Error(UiText.StringResource(R.string.error_google_sign_in_failed_unknown))
            }
        }
    }

    fun signInAnonymously(onSuccess: () -> Unit) {
        viewModelScope.launch {
            if (authRepository.currentUser != null) {
                onSuccess()
                return@launch
            }
            _authState.value = AuthState.Loading
            val result = authRepository.signInAnonymously()
            result.onSuccess { user ->
                Aptabase.instance.trackEvent("auth_login", mapOf("method" to "anonymous"))
                de.familienwecker.famwake.FamWakeMessagingService.refreshAndSaveToken()
                _authState.value = AuthState.Authenticated(user)
                onSuccess()
            }.onFailure { error ->
                _authState.value = AuthState.Error(appErrorFromException((error as? Exception) ?: Exception(error.message)).toUiText())
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            // Push: Token vor Logout aus Firestore entfernen (suspending mit Timeout)
            de.familienwecker.famwake.FamWakeMessagingService.deleteTokenOnLogoutAsync()
            authRepository.logout()
        }
        appSettings.clearAll()
        _authState.value = AuthState.Idle
    }

    fun deleteAccount(
        onStopSync: () -> Unit,
        onSuccess: () -> Unit,
        onRequiresRecentLogin: () -> Unit,
        onError: (UiText) -> Unit
    ) {
        viewModelScope.launch {
            executeDeleteAccount(
                deleteCurrentUser = { authRepository.deleteCurrentUser() },
                onStopSync = onStopSync,
                deletePushToken = { de.familienwecker.famwake.FamWakeMessagingService.deleteTokenOnLogoutAsync() },
                clearLocalSession = {
                    appSettings.clearAll()
                    _authState.value = AuthState.Idle
                },
                onSuccess = onSuccess,
                onRequiresRecentLogin = onRequiresRecentLogin,
                onError = onError
            )
        }
    }

    fun clearError() {
        if (_authState.value is AuthState.Error) {
            _authState.value = AuthState.Idle
        }
    }

    fun resetPassword(email: String) {
        if (email.isBlank()) {
            _authState.value = AuthState.Error(UiText.StringResource(R.string.error_empty_email))
            return
        }
        if (!isValidEmail(email)) {
            _authState.value = AuthState.Error(UiText.StringResource(R.string.error_invalid_email))
            return
        }
        _authState.value = AuthState.Loading
        val language = resolvedBackendLanguage()
        viewModelScope.launch {
            val result = authRepository.sendPasswordResetEmail(email, language)
            result.onSuccess {
                _authState.value = AuthState.PasswordResetSuccess
            }.onFailure { error ->
                val mapped = appErrorFromException((error as? Exception) ?: Exception(error.message))
                // USER_NOT_FOUND wird serverseitig bereits als Erfolg maskiert; Client-Fehler (Network/RateLimit) anzeigen
                if (mapped is AppError.UserNotFound) {
                    _authState.value = AuthState.PasswordResetSuccess
                } else {
                    _authState.value = AuthState.Error(mapped.toUiText())
                }
            }
        }
    }

    fun setError(message: UiText) {
        _authState.value = AuthState.Error(message)
    }

    fun checkEmailVerified() {
        _authState.value = AuthState.Loading
        viewModelScope.launch {
            val verified = authRepository.reloadUser()
            if (verified) {
                val user = authRepository.currentUser
                if (user != null) {
                    _authState.value = AuthState.Authenticated(user)
                    restoreUserFamily(user.uid)
                } else {
                    _authState.value = AuthState.AwaitingEmailVerification
                }
            } else {
                _authState.value = AuthState.Error(UiText.StringResource(R.string.login_verify_email_not_verified))
            }
        }
    }

    fun resendVerificationEmail() {
        val email = authRepository.currentUser?.email ?: return
        val language = resolvedBackendLanguage()
        _authState.value = AuthState.Loading
        viewModelScope.launch {
            val result = authRepository.sendVerificationEmail(email, language)
            result.onSuccess {
                _authState.value = AuthState.AwaitingEmailVerification
            }.onFailure { error ->
                _authState.value = AuthState.Error(appErrorFromException((error as? Exception) ?: Exception(error.message)).toUiText())
            }
        }
    }

    fun applyActionCode(oobCode: String) {
        _authState.value = AuthState.Loading
        viewModelScope.launch {
            val result = authRepository.applyActionCode(oobCode)
            result.onSuccess {
                checkEmailVerified()
            }.onFailure { error ->
                _authState.value = AuthState.Error(appErrorFromException((error as? Exception) ?: Exception(error.message)).toUiText())
            }
        }
    }

    private fun isValidEmail(email: String): Boolean {
        return android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    }

    companion object {
        fun factory(application: Application): androidx.lifecycle.ViewModelProvider.Factory =
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(AuthViewModel::class.java)) {
                        return AuthViewModel(application) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}

internal suspend fun executeDeleteAccount(
    deleteCurrentUser: suspend () -> Result<Unit>,
    onStopSync: () -> Unit,
    deletePushToken: suspend () -> Unit,
    clearLocalSession: () -> Unit,
    onSuccess: () -> Unit,
    onRequiresRecentLogin: () -> Unit,
    onError: (UiText) -> Unit
) {
    val result = deleteCurrentUser()
    result.onSuccess {
        onStopSync()
        deletePushToken()
        clearLocalSession()
        onSuccess()
    }.onFailure { error ->
        val message = error.message.orEmpty()
        val isRecentLoginRequired = error is com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException ||
            message.contains("RECENT_LOGIN", ignoreCase = true) ||
            message.contains("requires-recent-login", ignoreCase = true)
        if (isRecentLoginRequired) {
            onRequiresRecentLogin()
        } else {
            onError(appErrorFromException((error as? Exception) ?: Exception(error.message)).toUiText())
        }
    }
}
