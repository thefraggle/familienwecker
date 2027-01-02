package de.familienwecker.famwake.ui.viewmodel

import de.familienwecker.famwake.ui.util.UiText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthViewModelDeleteAccountTest {

    @Test
    fun executeDeleteAccount_onRequiresRecentLogin_doesNotStopSyncOrDeletePushToken() = runBlocking {
        val recentLoginMessages = listOf(
            "CREDENTIAL_TOO_OLD_LOGIN_AGAIN: requires-recent-login",
            "ERROR_REQUIRES_RECENT_LOGIN"
        )
        for (msg in recentLoginMessages) {
            var stopSyncCalled = false
            var deletePushTokenCalled = false
            var clearSessionCalled = false
            var successCalled = false
            var requiresRecentLoginCount = 0
            var errorCalled = false

            executeDeleteAccount(
                deleteCurrentUser = { Result.failure(Exception(msg)) },
                onStopSync = { stopSyncCalled = true },
                deletePushToken = { deletePushTokenCalled = true },
                clearLocalSession = { clearSessionCalled = true },
                onSuccess = { successCalled = true },
                onRequiresRecentLogin = { requiresRecentLoginCount++ },
                onError = { errorCalled = true }
            )

            assertFalse("onStopSync must not run on recent-login failure ($msg)", stopSyncCalled)
            assertFalse("deletePushToken must not run on recent-login failure ($msg)", deletePushTokenCalled)
            assertFalse("clearLocalSession must not run on recent-login failure ($msg)", clearSessionCalled)
            assertFalse("onSuccess must not run on recent-login failure ($msg)", successCalled)
            assertFalse("onError must not run on recent-login failure ($msg)", errorCalled)
            assertEquals(1, requiresRecentLoginCount)
        }
    }

    @Test
    fun executeDeleteAccount_onNetworkFailure_doesNotStopSyncOrDeletePushTokenAndReportsError() = runBlocking {
        var stopSyncCalled = false
        var deletePushTokenCalled = false
        var clearSessionCalled = false
        var successCalled = false
        var requiresRecentLoginCalled = false
        val errors = mutableListOf<UiText>()

        executeDeleteAccount(
            deleteCurrentUser = { Result.failure(Exception("UNAVAILABLE: network error")) },
            onStopSync = { stopSyncCalled = true },
            deletePushToken = { deletePushTokenCalled = true },
            clearLocalSession = { clearSessionCalled = true },
            onSuccess = { successCalled = true },
            onRequiresRecentLogin = { requiresRecentLoginCalled = true },
            onError = { errors.add(it) }
        )

        assertFalse("onStopSync must not run on network failure", stopSyncCalled)
        assertFalse("deletePushToken must not run on network failure", deletePushTokenCalled)
        assertFalse("clearLocalSession must not run on network failure", clearSessionCalled)
        assertFalse("onSuccess must not run on network failure", successCalled)
        assertFalse("onRequiresRecentLogin must not run on network failure", requiresRecentLoginCalled)
        assertEquals(1, errors.size)
        assertTrue(errors.single() is UiText.StringResource)
    }

    @Test
    fun executeDeleteAccount_onSuccess_stopsSyncAndDeletesPushTokenAfterUserDeletion() = runBlocking {
        val events = mutableListOf<String>()

        executeDeleteAccount(
            deleteCurrentUser = {
                events.add("deleteCurrentUser")
                Result.success(Unit)
            },
            onStopSync = { events.add("onStopSync") },
            deletePushToken = { events.add("deletePushToken") },
            clearLocalSession = { events.add("clearLocalSession") },
            onSuccess = { events.add("onSuccess") },
            onRequiresRecentLogin = { events.add("onRequiresRecentLogin") },
            onError = { events.add("onError") }
        )

        assertEquals(
            listOf("deleteCurrentUser", "onStopSync", "deletePushToken", "clearLocalSession", "onSuccess"),
            events
        )
    }

    @Test
    fun authViewModel_exposesPublicSingleArgApplicationConstructor() {
        val ctor = AuthViewModel::class.java.getConstructor(android.app.Application::class.java)
        assertTrue(java.lang.reflect.Modifier.isPublic(ctor.modifiers))
        org.junit.Assert.assertNotNull(AuthViewModel.factory(android.app.Application()))
    }
}
