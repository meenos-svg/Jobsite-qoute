package com.example

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.auth.formatAuthDiagnosticError
import com.example.auth.validateWebClientId
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoogleAuthDiagnosticsTest {

    @Test
    fun validateWebClientId_rejectsBlankAndPlaceholderValues() {
        assertTrue(validateWebClientId("").isFailure)
        assertTrue(validateWebClientId("   ").isFailure)
        assertTrue(validateWebClientId("000000000000-placeholder.apps.googleusercontent.com").isFailure)
        assertTrue(validateWebClientId("347121675983-validwebclientid").isSuccess)
    }

    @Test
    fun formatAuthDiagnosticError_includesStageCodeAndCauseDetails() {
        val cancelErr = GetCredentialCancellationException("activity is cancelled by the user")
        val cancelMsg = formatAuthDiagnosticError("Credential Manager", cancelErr)
        assertTrue(cancelMsg.contains("Credential Manager"))
        assertTrue(cancelMsg.contains("Cancelled"))
        assertTrue(cancelMsg.contains("activity is cancelled by the user"))

        val noCredErr = NoCredentialException("No credentials available")
        val noCredMsg = formatAuthDiagnosticError("Credential Manager", noCredErr)
        assertTrue(noCredMsg.contains("NoCredential"))
        assertTrue(noCredMsg.contains("No credentials available"))

        val authErr = FirebaseAuthException("ERROR_INVALID_CREDENTIAL", "The supplied auth credential is incorrect.")
        val authMsg = formatAuthDiagnosticError("Firebase Auth", authErr)
        assertTrue(authMsg.contains("Firebase Auth"))
        assertTrue(authMsg.contains("ERROR_INVALID_CREDENTIAL"))
        assertTrue(authMsg.contains("The supplied auth credential is incorrect."))

        val firestoreErr = FirebaseFirestoreException(
            "Missing or insufficient permissions.",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        val fsMsg = formatAuthDiagnosticError("Firestore Profile", firestoreErr)
        assertTrue(fsMsg.contains("Firestore Profile"))
        assertTrue(fsMsg.contains("PERMISSION_DENIED"))
        assertTrue(fsMsg.contains("Missing or insufficient permissions."))
    }
}
