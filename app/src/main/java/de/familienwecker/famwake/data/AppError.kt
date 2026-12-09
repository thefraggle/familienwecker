package de.familienwecker.famwake.data

import de.familienwecker.famwake.R
import de.familienwecker.famwake.ui.util.UiText

/**
 * Mappt einen plattform-unabhängigen AppError auf einen Android-spezifischen UiText.
 * Bleibt im app-Modul, da R.string Android-only ist.
 */
fun AppError.toUiText(): UiText = when (this) {
    is AppError.EmailOrPasswordEmpty  -> UiText.StringResource(R.string.error_invalid_credentials)
    is AppError.LoginFailed           -> UiText.StringResource(R.string.error_login_failed_unknown)
    is AppError.RegistrationFailed    -> UiText.StringResource(R.string.error_registration_failed_unknown)
    is AppError.GoogleSignInFailed    -> UiText.StringResource(R.string.error_login_failed_unknown)
    is AppError.UserNotFound          -> UiText.StringResource(R.string.error_user_not_found)
    is AppError.InvalidEmail          -> UiText.StringResource(R.string.error_invalid_email)
    is AppError.TooManyRequests       -> UiText.StringResource(R.string.error_too_many_requests)
    is AppError.ResetFailed           -> UiText.StringResource(R.string.error_password_reset_failed)
    is AppError.EmailAlreadyInUse     -> UiText.StringResource(R.string.error_email_already_in_use)
    is AppError.WeakPassword          -> UiText.StringResource(R.string.error_weak_password)
    is AppError.FamilyNotFound        -> UiText.StringResource(R.string.error_family_not_found)
    is AppError.CodeGenerationFailed  -> UiText.StringResource(R.string.error_code_generation_failed)
    is AppError.PermissionDenied      -> UiText.StringResource(R.string.error_permission_denied)
    is AppError.LoadMembersFailed     -> UiText.StringResource(R.string.error_load_members, "")
    is AppError.Network               -> UiText.StringResource(R.string.error_network)
    is AppError.Unknown               -> UiText.StringResource(R.string.error_unknown)
}

/**
 * Mappt eine Exception auf den passenden AppError.
 * Bleibt im app-Modul, da com.google.firebase.auth Android-only ist.
 */
fun appErrorFromException(e: Throwable): AppError {
    var current: Throwable? = e
    var depth = 0
    while (current != null && depth < 4) {
        when (current) {
            is AppErrorException -> return current.appError
            is LoginFailedException -> return AppError.LoginFailed
            is RegistrationFailedException -> return AppError.RegistrationFailed
            is GoogleSignInFailedException -> return AppError.GoogleSignInFailed
            is kotlinx.coroutines.TimeoutCancellationException -> return AppError.Network
            is com.google.firebase.FirebaseNetworkException,
            is java.io.IOException -> return AppError.Network
            is com.google.firebase.auth.FirebaseAuthInvalidUserException -> return AppError.UserNotFound
            is com.google.firebase.auth.FirebaseAuthInvalidCredentialsException -> return AppError.EmailOrPasswordEmpty
            is com.google.firebase.auth.FirebaseAuthUserCollisionException -> return AppError.EmailAlreadyInUse
            is com.google.firebase.auth.FirebaseAuthWeakPasswordException -> return AppError.WeakPassword
            is com.google.firebase.firestore.FirebaseFirestoreException -> {
                when (current.code) {
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        return AppError.PermissionDenied(current.localizedMessage)
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                        return AppError.Network
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.NOT_FOUND ->
                        return AppError.FamilyNotFound
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED ->
                        return AppError.TooManyRequests
                    else -> Unit
                }
            }
            is com.google.firebase.functions.FirebaseFunctionsException -> {
                when (current.code) {
                    com.google.firebase.functions.FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED ->
                        return AppError.TooManyRequests
                    com.google.firebase.functions.FirebaseFunctionsException.Code.UNAVAILABLE,
                    com.google.firebase.functions.FirebaseFunctionsException.Code.DEADLINE_EXCEEDED ->
                        return AppError.Network
                    com.google.firebase.functions.FirebaseFunctionsException.Code.PERMISSION_DENIED ->
                        return AppError.PermissionDenied(current.localizedMessage)
                    com.google.firebase.functions.FirebaseFunctionsException.Code.NOT_FOUND ->
                        return AppError.FamilyNotFound
                    else -> Unit
                }
            }
        }
        current = current.cause
        depth++
    }

    val msg = e.message?.uppercase() ?: ""
    return when {
        msg.contains("UNAVAILABLE")
                || msg.contains("DEADLINE_EXCEEDED")
                || msg.contains("TIMED OUT")
                || msg.contains("NETWORK")                 -> AppError.Network
        msg.contains("USER_NOT_FOUND")                     -> AppError.UserNotFound
        msg.contains("INVALID_CREDENTIALS")
                || msg.contains("INVALID_LOGIN_CREDENTIALS")
                || msg.contains("AUTH CREDENTIAL IS INCORRECT")
                || msg.contains("EMAIL_OR_PASSWORD_EMPTY") -> AppError.EmailOrPasswordEmpty
        msg.contains("EMAIL_EXISTS")
                || msg.contains("EMAIL_ALREADY_IN_USE")    -> AppError.EmailAlreadyInUse
        msg.contains("WEAK_PASSWORD")                      -> AppError.WeakPassword
        msg.contains("INVALID_EMAIL")                      -> AppError.InvalidEmail
        msg.contains("RESOURCE_EXHAUSTED")
                || msg.contains("TOO_MANY")                -> AppError.TooManyRequests
        msg.contains("PERMISSION_DENIED")
                || msg.contains("INSUFFICIENT PERMISSIONS") -> AppError.PermissionDenied(e.localizedMessage)
        msg.contains("FAMILY_NOT_FOUND")                   -> AppError.FamilyNotFound
        msg.contains("CODE_GENERATION_FAILED")             -> AppError.CodeGenerationFailed
        else -> {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                AppError.Unknown(e.localizedMessage ?: e.toString())
            } else {
                AppError.Unknown(null)
            }
        }
    }
}
