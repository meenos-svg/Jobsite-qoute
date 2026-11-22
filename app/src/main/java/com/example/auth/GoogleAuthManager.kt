package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val AUTH_TAG = "Auth"

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Resolves and validates the Web OAuth client ID (`default_web_client_id`, `client_type: 3`)
 * generated from `app/google-services.json`. Never uses an Android `client_type: 1` ID.
 */
internal fun resolveWebClientId(context: Context): Result<String> {
    val raw = try {
        context.getString(R.string.default_web_client_id).trim()
    } catch (e: Exception) {
        return Result.failure(
            IllegalStateException(
                "[OAuth Config] Missing R.string.default_web_client_id (${e.javaClass.simpleName}: ${e.message})",
                e
            )
        )
    }
    return validateWebClientId(raw)
}

internal fun validateWebClientId(rawClientId: String?): Result<String> {
    val trimmed = rawClientId?.trim().orEmpty()
    if (trimmed.isBlank()) {
        return Result.failure(
            IllegalStateException("[OAuth Config] default_web_client_id is empty. Ensure google-services.json includes a client_type 3 Web OAuth client.")
        )
    }
    if (trimmed.startsWith("000000000000-") || trimmed.contains("placeholder", ignoreCase = true)) {
        return Result.failure(
            IllegalStateException("[OAuth Config] Build is using a placeholder default_web_client_id ($trimmed). Configure google-services.json with the real Web OAuth client ID.")
        )
    }
    return Result.success(trimmed)
}

/**
 * Formats an actionable, non-silent diagnostic error string containing the exact stage,
 * exception class, SDK error code/type, and root cause message so sign-in failures never fail silently.
 */
fun formatAuthDiagnosticError(
    stage: String,
    throwable: Throwable,
    extraHint: String? = null
): String {
    val codeSegment = when (throwable) {
        is FirebaseAuthException -> "code=${throwable.errorCode}"
        is FirebaseFirestoreException -> "code=${throwable.code.name}"
        is GetCredentialCancellationException -> "type=${throwable.type} (Cancelled)"
        is NoCredentialException -> "type=${throwable.type} (NoCredential)"
        is GetCredentialException -> "type=${throwable.type}"
        is GoogleIdTokenParsingException -> "type=GoogleIdTokenParsingException"
        else -> throwable.javaClass.simpleName
    }

    val primaryMsg = when (throwable) {
        is GetCredentialException -> throwable.errorMessage?.toString()?.takeIf { it.isNotBlank() }
            ?: throwable.localizedMessage
            ?: throwable.message
        else -> throwable.localizedMessage ?: throwable.message
    }.orEmpty().trim()

    val rootCause = generateSequence(throwable.cause) { it.cause }.lastOrNull()
    val causeDetail = if (rootCause != null) {
        val rootMsg = rootCause.localizedMessage ?: rootCause.message
        if (!rootMsg.isNullOrBlank() && rootMsg != primaryMsg) {
            " | Cause (${rootCause.javaClass.simpleName}): $rootMsg"
        } else if (rootCause.javaClass.simpleName != throwable.javaClass.simpleName) {
            " | Cause: ${rootCause.javaClass.simpleName}"
        } else {
            ""
        }
    } else {
        ""
    }

    val messagePart = primaryMsg.ifBlank { "No additional error message provided by provider." }
    val hintPart = if (!extraHint.isNullOrBlank()) "\n$extraHint" else ""
    return "[$stage • $codeSegment] $messagePart$causeDetail$hintPart"
}

/**
 * Silent auto sign-in for returning users using exclusively GetGoogleIdOption
 * in its own single-option GetCredentialRequest with the Web OAuth client ID (`default_web_client_id`).
 */
fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: (FirebaseUser) -> Unit,
    onUnauthenticated: (diagnosticError: String?) -> Unit,
    scope: CoroutineScope
) {
    val firebaseAuth = FirebaseAuth.getInstance()
    val existingUser = firebaseAuth.currentUser
    if (existingUser != null) {
        onAuthSuccess(existingUser)
        return
    }
    val clientId = resolveWebClientId(context).getOrElse { configError ->
        Log.e(AUTH_TAG, "Auto sign-in aborted due to OAuth config error", configError)
        onUnauthenticated(configError.message)
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onUnauthenticated(null)
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val response = credentialManager.getCredential(activity, request)
            val cred = response.credential
            if (cred !is CustomCredential || cred.type != TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                Log.w(AUTH_TAG, "Auto sign-in received non-Google-ID credential: ${cred.type}")
                onUnauthenticated(null)
                return@launch
            }
            val token = try {
                GoogleIdTokenCredential.createFrom(cred.data).idToken
            } catch (e: GoogleIdTokenParsingException) {
                Log.e(AUTH_TAG, "Auto sign-in failed to parse Google ID token", e)
                onUnauthenticated(formatAuthDiagnosticError("Google ID Token", e))
                return@launch
            }
            if (token.isBlank()) {
                onUnauthenticated("[Google ID Token] Auto sign-in received an empty Google ID token.")
                return@launch
            }
            val authResult = try {
                firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AUTH_TAG, "Auto sign-in FirebaseAuth.signInWithCredential failed", e)
                onUnauthenticated(formatAuthDiagnosticError("Firebase Auth", e))
                return@launch
            }
            val signedInUser = authResult.user ?: firebaseAuth.currentUser
            if (signedInUser != null) {
                onAuthSuccess(signedInUser)
            } else {
                onUnauthenticated("[Firebase Auth] Auto sign-in completed but FirebaseUser was null.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            // Normal on first launch or after sign-out; show sign-in button cleanly.
            Log.d(AUTH_TAG, "No prior authorized Google credential for silent auto sign-in: ${e.message}")
            onUnauthenticated(null)
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Silent auto sign-in cancelled: ${e.message}", e)
            onUnauthenticated(null)
        } catch (e: Exception) {
            Log.w(AUTH_TAG, "Silent auto sign-in did not complete: ${e.message}", e)
            onUnauthenticated(null)
        }
    }
}

/**
 * Interactive Google Sign-In using the Web OAuth client ID (`default_web_client_id`, `client_type: 3`):
 * 1. First attempts a single-option `GetGoogleIdOption` request with
 *    `setFilterByAuthorizedAccounts(false)` and `setAutoSelectEnabled(false)`.
 * 2. If that throws any `GetCredentialException` (including `TYPE_USER_CANCELED` / `[16]`)
 *    or `NoCredentialException`, silently falls back to a separate single-option
 *    `GetSignInWithGoogleOption` request using the same Web OAuth client ID
 *    (keeping one option per request for API 36 bottom sheet responsiveness).
 * 3. Exchanges the returned Google ID token via `FirebaseAuth.getInstance().signInWithCredential(...)`
 *    and awaits completion before calling [onAuthSuccess].
 * 4. Only surfaces an error to the UI if the fallback `GetSignInWithGoogleOption` or `FirebaseAuth` fails.
 */
fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: (FirebaseUser) -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: (diagnosticMessage: String) -> Unit = {}
) {
    val clientId = resolveWebClientId(context).getOrElse { configError ->
        Log.e(AUTH_TAG, "Google Sign-In aborted: invalid Web OAuth client ID", configError)
        onAuthError(configError.message ?: "Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("[Credential Manager] Unable to locate foreground Activity context for Google Sign-In.")
        return
    }

    val clientPrefix = clientId.take(22)
    Log.d(AUTH_TAG, "Starting interactive Google Sign-In with Web OAuth client prefix=$clientPrefix...")

    val primaryGoogleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(false)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(false)
        .build()
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(primaryGoogleIdOption)
        .build()

    val fallbackSignInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val fallbackRequest = GetCredentialRequest.Builder()
        .addCredentialOption(fallbackSignInOption)
        .build()

    scope.launch {
        // Attempt 1: GetGoogleIdOption (non-filtered, manual account choice).
        // Do NOT show the error banner if this fails; fall back cleanly to GetSignInWithGoogleOption.
        val primaryResponse = try {
            credentialManager.getCredential(activity, primaryRequest)
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Log.w(AUTH_TAG, "Primary GetGoogleIdOption returned NoCredentialException; falling back to GetSignInWithGoogleOption", e)
            null
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Primary GetGoogleIdOption cancelled (${e.message}); falling back to GetSignInWithGoogleOption", e)
            null
        } catch (e: GetCredentialException) {
            Log.w(AUTH_TAG, "Primary GetGoogleIdOption failed (${e.type}: ${e.message}); falling back to GetSignInWithGoogleOption", e)
            null
        } catch (e: Exception) {
            Log.w(AUTH_TAG, "Primary GetGoogleIdOption threw ${e.javaClass.simpleName}; falling back to GetSignInWithGoogleOption", e)
            null
        }

        // Attempt 2 (Fallback): GetSignInWithGoogleOption using the same Web OAuth client ID.
        // Only surface the red error box if this fallback fails.
        val response = primaryResponse ?: try {
            credentialManager.getCredential(activity, fallbackRequest)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            val msgLower = (e.errorMessage?.toString() ?: e.message).orEmpty().lowercase()
            val shaHint = if (msgLower.contains("[16]") || msgLower.contains("reauth") || msgLower.contains("28444")) {
                "Verify the APK signing SHA-1 fingerprint is registered in Firebase Console for com.aistudio.jobsitequote.krmvqp and google-services.json is refreshed."
            } else {
                null
            }
            onAuthCancelled(
                formatAuthDiagnosticError(
                    stage = "Credential Manager",
                    throwable = e,
                    extraHint = shaHint
                )
            )
            return@launch
        } catch (e: GetCredentialException) {
            Log.e(AUTH_TAG, "Fallback GetSignInWithGoogleOption failed (${e.type})", e)
            onAuthError(formatAuthDiagnosticError("Credential Manager", e))
            return@launch
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Unexpected error during fallback GetSignInWithGoogleOption", e)
            onAuthError(formatAuthDiagnosticError("Credential Manager", e))
            return@launch
        }

        val cred = response.credential
        if (cred !is CustomCredential || cred.type != TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val detail = "[Credential Manager] Unexpected credential returned: class=${cred.javaClass.simpleName}, type=${cred.type}"
            Log.e(AUTH_TAG, detail)
            onAuthError(detail)
            return@launch
        }

        val googleIdToken = try {
            GoogleIdTokenCredential.createFrom(cred.data).idToken
        } catch (e: GoogleIdTokenParsingException) {
            Log.e(AUTH_TAG, "Failed to parse GoogleIdTokenCredential", e)
            onAuthError(formatAuthDiagnosticError("Google ID Token", e))
            return@launch
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Unexpected error extracting Google ID token", e)
            onAuthError(formatAuthDiagnosticError("Google ID Token", e))
            return@launch
        }

        if (googleIdToken.isBlank()) {
            val detail = "[Google ID Token] Google Sign-In returned an empty ID token."
            Log.e(AUTH_TAG, detail)
            onAuthError(detail)
            return@launch
        }

        val firebaseAuth = FirebaseAuth.getInstance()
        val firebaseCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
        val authResult = try {
            firebaseAuth.signInWithCredential(firebaseCredential).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "FirebaseAuth.signInWithCredential failed", e)
            onAuthError(formatAuthDiagnosticError("Firebase Auth", e))
            return@launch
        }

        val signedInUser = authResult.user ?: firebaseAuth.currentUser
        if (signedInUser == null) {
            val detail = "[Firebase Auth] signInWithCredential completed but returned a null FirebaseUser."
            Log.e(AUTH_TAG, detail)
            onAuthError(detail)
            return@launch
        }

        Log.i(AUTH_TAG, "FirebaseAuth Google Sign-In succeeded for uid=${signedInUser.uid}")
        onAuthSuccess(signedInUser)
    }
}

/**
 * Tears down active listeners via [onBeforeSignOut] and clears Credential Manager state
 * inside NonCancellable BEFORE calling FirebaseAuth.getInstance().signOut().
 */
fun signOutWithCleanup(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onBeforeSignOut: () -> Unit,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                onBeforeSignOut()
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                FirebaseAuth.getInstance().signOut()
                onSignOutComplete()
            }
        }
    }
}
