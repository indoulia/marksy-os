package com.marksy.os.gateway

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.format.DateTimeParseException

/** The single place that decides "is there a usable session right now" --
 * every API client reads through this, never `AuthSessionStore` directly.
 * Refreshes proactively (within [REFRESH_BUFFER_MS] of expiry) because
 * `POST /auth/refresh` only succeeds on a still-valid token; refreshing too
 * late means a hard sign-out instead of a silent renewal. */
class AuthRepository(private val client: AuthApiClient, private val store: AuthSessionStore) {
    suspend fun currentToken(): String? = withContext(Dispatchers.IO) {
        val token = store.getToken()
        val expiresAt = store.getExpiresAtEpochMs()
        if (token == null || expiresAt == null) {
            if (!store.canSignInSilently()) return@withContext null
            return@withContext refreshMutex.withLock { store.getToken()?.takeIf { store.isSessionActive() } ?: signInAgain() }
        }
        val now = System.currentTimeMillis()
        if (expiresAt - now > REFRESH_BUFFER_MS) return@withContext token

        // marksy-api's refresh rotates and revokes the old token, so two concurrent callers
        // refreshing the same near-expiry token would otherwise race: the second one gets a
        // 401 on the now-dead token and would clear the session the first one just renewed.
        // The mutex is shared process-wide (not per-instance) because MarksyGatewayProvider
        // constructs a fresh AuthRepository per call -- there is only ever one real session.
        refreshMutex.withLock {
            // Re-read after acquiring the lock: another caller may have already refreshed
            // this exact session while this one was waiting.
            val lockedToken = store.getToken() ?: return@withLock signInAgain()
            val lockedExpiresAt = store.getExpiresAtEpochMs() ?: return@withLock signInAgain()
            val lockedNow = System.currentTimeMillis()
            if (lockedExpiresAt - lockedNow > REFRESH_BUFFER_MS) return@withLock lockedToken

            try {
                val refreshed = client.refresh(lockedToken)
                val expiresAtMs = parseEpochMs(refreshed.expiresAt) ?: (lockedNow + FALLBACK_TTL_MS)
                store.saveSession(refreshed.sessionToken, refreshed.userId, expiresAtMs, store.isRemembered())
                refreshed.sessionToken
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: AuthApiException) {
                // The only case `POST /auth/refresh` fails deterministically: the token is
                // truly dead server-side (MRA_SESSION_EXPIRED, revoked, etc.) -- terminal.
                store.clearSession()
                signInAgain()
            } catch (error: Exception) {
                // Network blip, 5xx, a JSON-parse failure, or a Keystore/crypto error saving
                // the new session -- none of these mean the *existing* token is invalid. Never
                // destroy a session that might still be genuinely valid, and never let a
                // non-IOException (e.g. GeneralSecurityException) crash the caller.
                if (lockedExpiresAt > lockedNow) lockedToken else signInAgain()
            }
        }
    }

    suspend fun login(userId: String, password: String, remember: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val session = client.login(userId, password)
            val expiresAtMs = parseEpochMs(session.expiresAt) ?: (System.currentTimeMillis() + FALLBACK_TTL_MS)
            store.saveSession(session.sessionToken, session.userId, expiresAtMs, remember)
            if (remember) store.saveCredentials(userId, password) else store.forgetCredentials()
            Result.success(Unit)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // Broad on purpose: a malformed response (JSONException) or a Keystore failure
            // while saving must surface as a login failure, never crash the caller.
            Result.failure(error)
        }
    }

    fun savedUserId(): String? = store.lastUserId()
    fun hasSavedPassword(): Boolean = store.hasCredentials()

    /** Sign-in form's "Saved password": the remembered password for [userId], if there is one. */
    suspend fun loginWithSavedPassword(userId: String, remember: Boolean): Result<Unit> {
        val saved = store.rememberedCredentials()?.takeIf { it.first == userId }
            ?: return Result.failure(AuthApiException(NO_SAVED_PASSWORD))
        return login(userId, saved.second, remember).onFailure { if (it is AuthApiException) store.forgetPassword() }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        val token = store.getToken()
        if (token != null) {
            runCatching { client.logout(token) }
        }
        store.clearSession()
        store.markSignedOut()
    }

    /** Deletes the account on the server, then forgets the session and saved password; local data is the caller's to wipe. */
    suspend fun deleteAccount(): AccountDeletion = withContext(Dispatchers.IO) {
        val token = currentToken() ?: return@withContext AccountDeletion.SIGN_IN_NEEDED
        try {
            client.deleteAccount(token)
            store.clearSession()
            store.forgetCredentials()
            AccountDeletion.DELETED
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: AuthApiException) {
            when (error.status) {
                401, 403 -> AccountDeletion.SIGN_IN_NEEDED
                404, 405 -> AccountDeletion.UNAVAILABLE
                else -> AccountDeletion.FAILED
            }
        } catch (error: AuthServerException) {
            if (error.status in UNAVAILABLE_STATUSES) AccountDeletion.UNAVAILABLE else AccountDeletion.FAILED
        } catch (error: Exception) {
            AccountDeletion.FAILED
        }
    }

    /** Silent sign-in with "Remember me" credentials; call under [refreshMutex]. */
    private suspend fun signInAgain(): String? {
        if (!store.canSignInSilently()) return null
        val (userId, password) = store.rememberedCredentials() ?: return null
        return try {
            val session = client.login(userId, password)
            val expiresAtMs = parseEpochMs(session.expiresAt) ?: (System.currentTimeMillis() + FALLBACK_TTL_MS)
            store.saveSession(session.sessionToken, session.userId, expiresAtMs, remember = true)
            session.sessionToken
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: AuthApiException) {
            // Rejected (password changed or account revoked): stop retrying it.
            store.forgetPassword()
            null
        } catch (error: Exception) {
            null
        }
    }

    private fun parseEpochMs(iso: String): Long? =
        try {
            Instant.parse(iso).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }

    private companion object {
        // Generous enough that a backgrounded WorkManager run, which can be
        // delayed hours by the OS, still lands comfortably inside the window.
        const val REFRESH_BUFFER_MS = 60 * 60 * 1000L // 1 hour
        const val FALLBACK_TTL_MS = 8 * 60 * 60 * 1000L // matches marksy-api's DEFAULT_SESSION_TTL_SECONDS

        // Shared across every AuthRepository instance in the process, not per-instance --
        // MarksyGatewayProvider constructs a fresh AuthRepository on every call, but they all
        // back the same one real session, so the lock must too.
        val refreshMutex = Mutex()

        // Not deployed yet, or the server is down: say so plainly rather than "failed".
        val UNAVAILABLE_STATUSES = setOf(501, 502, 503, 504)
    }
}

/** `DELETE /me/account` as the Settings sheet tells it. */
enum class AccountDeletion { DELETED, UNAVAILABLE, SIGN_IN_NEEDED, FAILED }

const val NO_SAVED_PASSWORD = "No saved password on this device. Type your password."

/** What the sign-in screen says for a failed sign-in; never the server's own text (owner 2026-12-05). */
internal fun signInProblem(error: Throwable): String = when ((error as? AuthApiException)?.status) {
    401, 403 -> "Wrong username or password."
    429 -> "Too many tries. Wait a minute, then try again."
    null -> com.marksy.os.market.PracticeCopy.UNREACHABLE
    0 -> if (error.message == NO_SAVED_PASSWORD) NO_SAVED_PASSWORD else com.marksy.os.market.PracticeCopy.UNREACHABLE
    else -> "Couldn't sign in. Check your username and password."
}
