package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.auth.authStateFlow
import com.example.auth.signOutWithCleanup
import com.example.data.CompanyRoles
import com.example.data.FirestoreCloudSyncRepository
import com.example.data.GeminiAiService
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.SettingsStore
import com.example.data.WeatherService
import com.example.data.configureAppCheck
import com.example.ui.AuthScreen
import com.example.ui.CompanyOnboardingScreen
import com.example.ui.JobSiteApp
import com.example.ui.JobSiteViewModel
import com.example.ui.theme.JobSiteQuoteTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.persistentCacheSettings
import kotlinx.coroutines.flow.catch

private sealed interface CompanyMembershipState {
    data object Loading : CompanyMembershipState
    data class NeedsOnboarding(val noticeMessage: String? = null) : CompanyMembershipState
    data class Linked(val companyId: String, val role: String) : CompanyMembershipState
    data class Error(val message: String) : CompanyMembershipState
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            JobSiteQuoteTheme {
                JobSiteRoot()
            }
        }
    }
}

@Composable
private fun JobSiteRoot(
    auth: FirebaseAuth = Firebase.auth
) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        // Unauthenticated session: render Google Sign-In screen only; feature ViewModels & Firestore listeners stay inactive.
        AuthScreen(onAuthSuccess = { /* authStateFlow updates automatically */ })
    } else {
        val uid = user.uid
        val displayName = user.displayName.orEmpty()
        val email = user.email.orEmpty()
        val context = LocalContext.current
        val appContext = context.applicationContext
        val scope = rememberCoroutineScope()
        val credentialManager = remember(context) { CredentialManager.create(context) }

        val settingsStore = remember(appContext) { SettingsStore(appContext) }
        val firestore = remember(appContext) {
            val databaseId = appContext.getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(databaseId).apply {
                // Guarantee persistent disk cache for weak-signal jobsite offline mode
                runCatching {
                    firestoreSettings = firestoreSettings {
                        setLocalCacheSettings(persistentCacheSettings {})
                    }
                }
            }
        }
        val cloudSyncRepository = remember(firestore) { FirestoreCloudSyncRepository(firestore) }

        var membershipState by remember(uid) {
            mutableStateOf<CompanyMembershipState>(CompanyMembershipState.Loading)
        }
        var hadLinkedCompany by remember(uid) { mutableStateOf(false) }
        var retryToken by remember(uid) { mutableIntStateOf(0) }

        // Observe /users/{uid} in real time to route Onboarding <-> Active Company Workspace
        // and gracefully handle live removal by a company admin.
        LaunchedEffect(uid, retryToken) {
            membershipState = CompanyMembershipState.Loading
            cloudSyncRepository.observeUserProfile(uid)
                .catch { error ->
                    membershipState = CompanyMembershipState.Error(
                        error.localizedMessage ?: "Unable to load your workspace profile."
                    )
                }
                .collect { profile ->
                    val linkedCompanyId = profile?.companyId?.takeIf { it.isNotBlank() }
                    val linkedRole = profile?.role?.takeIf {
                        it == CompanyRoles.ADMIN || it == CompanyRoles.MEMBER
                    }
                    if (linkedCompanyId != null && linkedRole != null) {
                        hadLinkedCompany = true
                        membershipState = CompanyMembershipState.Linked(
                            companyId = linkedCompanyId,
                            role = linkedRole
                        )
                    } else {
                        val notice = if (hadLinkedCompany) {
                            "You are no longer linked to that company workspace. Create a new company or enter a 6-character invite code to join a team."
                        } else {
                            null
                        }
                        membershipState = CompanyMembershipState.NeedsOnboarding(noticeMessage = notice)
                    }
                }
        }

        when (val session = membershipState) {
            is CompanyMembershipState.Loading -> {
                WorkspaceLoadingScreen()
            }

            is CompanyMembershipState.Error -> {
                WorkspaceErrorScreen(
                    message = session.message,
                    onRetry = { retryToken++ },
                    onSignOut = {
                        signOutWithCleanup(
                            credentialManager = credentialManager,
                            scope = scope,
                            onBeforeSignOut = {}
                        )
                    }
                )
            }

            is CompanyMembershipState.NeedsOnboarding -> {
                CompanyOnboardingScreen(
                    displayName = displayName,
                    email = email,
                    noticeMessage = session.noticeMessage,
                    onCreateCompany = { companyName ->
                        val currentSettings = settingsStore.getCurrentSettingsSnapshot()
                        cloudSyncRepository.createCompanyWorkspace(
                            userId = uid,
                            displayName = displayName,
                            email = email,
                            companyName = companyName,
                            initialSettings = currentSettings
                        ).map { Unit }
                    },
                    onJoinCompany = { inviteCode ->
                        cloudSyncRepository.joinCompanyByInviteCode(
                            userId = uid,
                            displayName = displayName,
                            email = email,
                            rawInviteCode = inviteCode
                        ).map { Unit }
                    },
                    onSignOut = {
                        signOutWithCleanup(
                            credentialManager = credentialManager,
                            scope = scope,
                            onBeforeSignOut = {}
                        )
                    }
                )
            }

            is CompanyMembershipState.Linked -> {
                val companyId = session.companyId
                val workspaceKey = "${uid}_${companyId}"

                // Key composition and ViewModel by uid + companyId so signing out, switching companies,
                // or admin removal cleanly disposes all company-scoped Firestore listeners and state.
                key(workspaceKey) {
                    val viewModel: JobSiteViewModel = viewModel(
                        key = workspaceKey,
                        factory = remember(workspaceKey) {
                            val database = JobSiteDatabase.getInstance(appContext)
                            val repository = JobSiteRepository(appContext, database, settingsStore)
                            val aiService = GeminiAiService()
                            val weatherService = WeatherService(appContext)
                            JobSiteViewModel.Factory(
                                repository = repository,
                                aiService = aiService,
                                weatherService = weatherService,
                                cloudSyncRepository = cloudSyncRepository,
                                settingsStore = settingsStore,
                                currentUserId = uid,
                                companyId = companyId,
                                userRole = session.role,
                                userDisplayName = displayName,
                                userEmail = email
                            )
                        }
                    )

                    JobSiteApp(
                        viewModel = viewModel,
                        userDisplayName = displayName,
                        userEmail = email,
                        onSignOut = {
                            signOutWithCleanup(
                                credentialManager = credentialManager,
                                scope = scope,
                                onBeforeSignOut = { viewModel.prepareForSignOut() }
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceLoadingScreen() {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(36.dp))
                Text(
                    text = "Loading your company workspace…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WorkspaceErrorScreen(
    message: String,
    onRetry: () -> Unit,
    onSignOut: () -> Unit
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Could not load workspace",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Button(onClick = onRetry) {
                    Text("Retry")
                }
                TextButton(onClick = onSignOut) {
                    Text("Sign Out")
                }
            }
        }
    }
}
