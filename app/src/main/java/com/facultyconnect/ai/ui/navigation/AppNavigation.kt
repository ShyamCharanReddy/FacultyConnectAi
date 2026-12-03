package com.facultyconnect.ai.ui.navigation

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SupervisorAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import com.facultyconnect.ai.util.CitationParser
import com.facultyconnect.ai.util.PrivacyHelper
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.facultyconnect.ai.data.sync.CloudSyncWorker
import com.facultyconnect.ai.domain.model.SyncState
import com.facultyconnect.ai.domain.model.SyncStatus
import com.facultyconnect.ai.domain.model.User
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.AnnouncementsRepository
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import com.facultyconnect.ai.ui.announcements.AnnouncementsScreen
import com.facultyconnect.ai.ui.auth.AuthScreen
import com.facultyconnect.ai.ui.chatbot.FloatingAiChatbotSheet
import com.facultyconnect.ai.ui.common.LoadingStateView
import com.facultyconnect.ai.ui.faculty.FacultyInboxScreen
import com.facultyconnect.ai.ui.faculty.FacultyMaterialsScreen
import com.facultyconnect.ai.ui.faculty.ReplyReviewScreen
import com.facultyconnect.ai.ui.faculty.StruggleReportScreen
import com.facultyconnect.ai.ui.student.AskQuestionScreen
import com.facultyconnect.ai.ui.student.QuestionDetailScreen
import com.facultyconnect.ai.ui.student.StudentMaterialsScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SessionState {
    data object Loading : SessionState
    data object Unauthenticated : SessionState
    data class Authenticated(val user: User) : SessionState
}

@HiltViewModel
class AppSessionViewModel @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val authRepository: AuthRepository,
    announcementsRepository: AnnouncementsRepository,
    private val supabaseSyncRepository: SupabaseSyncRepository
) : ViewModel() {

    private var lastAutoSyncMs: Long = 0L

    val sessionState: StateFlow<SessionState> = authRepository.currentUserFlow
        .map { user ->
            if (user == null) SessionState.Unauthenticated else SessionState.Authenticated(user)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = SessionState.Loading
        )

    val unreadAnnouncementsCount: StateFlow<Int> = announcementsRepository.observeUnreadCount()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = 0
        )

    val syncStatus: StateFlow<SyncStatus> = supabaseSyncRepository.syncStatus

    init {
        viewModelScope.launch {
            authRepository.currentUserFlow.collect { user ->
                if (user != null) {
                    if (supabaseSyncRepository.isConfigured) {
                        CloudSyncWorker.enqueuePeriodicSync(appContext)
                    }
                } else {
                    lastAutoSyncMs = 0L
                    CloudSyncWorker.cancelPeriodicSync(appContext)
                }
            }
        }
    }

    fun syncOnResumeIfNeeded() {
        val currentState = sessionState.value
        if (currentState !is SessionState.Authenticated || !supabaseSyncRepository.isConfigured) return
        val now = System.currentTimeMillis()
        if (now - lastAutoSyncMs < RESUME_SYNC_COOLDOWN_MS) return
        lastAutoSyncMs = now
        viewModelScope.launch {
            supabaseSyncRepository.syncNow()
        }
    }

    fun triggerCloudSync() {
        lastAutoSyncMs = System.currentTimeMillis()
        viewModelScope.launch {
            supabaseSyncRepository.syncNow()
        }
    }

    fun logout() {
        viewModelScope.launch {
            CloudSyncWorker.cancelPeriodicSync(appContext)
            authRepository.logout()
        }
    }

    fun deleteAccount(onComplete: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val res = authRepository.deleteAccount()
            if (res.isSuccess) {
                CloudSyncWorker.cancelPeriodicSync(appContext)
            }
            onComplete(res)
        }
    }

    companion object {
        private const val RESUME_SYNC_COOLDOWN_MS = 15_000L
    }
}

@Composable
fun AppNavigation(
    modifier: Modifier = Modifier,
    sessionViewModel: AppSessionViewModel = hiltViewModel()
) {
    val sessionState by sessionViewModel.sessionState.collectAsStateWithLifecycle()
    val unreadAnnouncementsCount by sessionViewModel.unreadAnnouncementsCount.collectAsStateWithLifecycle()
    val syncStatus by sessionViewModel.syncStatus.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, sessionState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                sessionViewModel.syncOnResumeIfNeeded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    when (val state = sessionState) {
        SessionState.Loading -> {
            LoadingStateView(
                message = "Restoring session...",
                modifier = modifier
            )
        }
        SessionState.Unauthenticated, is SessionState.Authenticated -> {
            AuthenticatedNavShell(
                sessionState = state,
                unreadAnnouncementsCount = unreadAnnouncementsCount,
                syncStatus = syncStatus,
                onSyncClick = sessionViewModel::triggerCloudSync,
                onLogout = sessionViewModel::logout,
                onDeleteAccount = sessionViewModel::deleteAccount,
                modifier = modifier
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedNavShell(
    sessionState: SessionState,
    unreadAnnouncementsCount: Int,
    syncStatus: SyncStatus,
    onSyncClick: () -> Unit,
    onLogout: () -> Unit,
    onDeleteAccount: ((Result<Unit>) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val startDestination = remember {
        when (sessionState) {
            is SessionState.Authenticated -> when (sessionState.user.role) {
                UserRole.STUDENT -> Screen.StudentAsk.route
                UserRole.FACULTY -> Screen.FacultyInbox.route
            }
            else -> Screen.Auth.route
        }
    }

    LaunchedEffect(sessionState, currentRoute) {
        when (sessionState) {
            SessionState.Unauthenticated -> {
                if (currentRoute != null && currentRoute != Screen.Auth.route) {
                    navController.navigate(Screen.Auth.route) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
            is SessionState.Authenticated -> {
                when (sessionState.user.role) {
                    UserRole.STUDENT -> {
                        val isAllowed = currentRoute == Screen.StudentAsk.route ||
                            currentRoute == Screen.StudentMaterials.route ||
                            currentRoute?.startsWith(Screen.StudentMaterials.baseRoute) == true ||
                            currentRoute == Screen.QuestionDetail.route ||
                            currentRoute == Screen.Announcements.route
                        if (currentRoute != null && !isAllowed) {
                            navController.navigate(Screen.StudentAsk.route) {
                                popUpTo(0) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                    UserRole.FACULTY -> {
                        val isAllowed = currentRoute == Screen.FacultyInbox.route ||
                            currentRoute == Screen.FacultyMaterials.route ||
                            currentRoute == Screen.ReplyReview.route ||
                            currentRoute == Screen.StruggleReport.route ||
                            currentRoute == Screen.Announcements.route
                        if (currentRoute != null && !isAllowed) {
                            navController.navigate(Screen.FacultyInbox.route) {
                                popUpTo(0) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                }
            }
            SessionState.Loading -> Unit
        }
    }

    val activeUser = (sessionState as? SessionState.Authenticated)?.user
    val isDetailRoute = currentRoute == Screen.QuestionDetail.route ||
        currentRoute == Screen.ReplyReview.route ||
        currentRoute == Screen.StruggleReport.route

    val topBarTitle = when (currentRoute) {
        Screen.QuestionDetail.route -> "Question Thread"
        Screen.ReplyReview.route -> "Review & Reply"
        Screen.StruggleReport.route -> "AI Struggle Report"
        Screen.FacultyInbox.route -> "Faculty Portal"
        Screen.FacultyMaterials.route -> "Subject Materials"
        Screen.StudentMaterials.route, Screen.StudentMaterials.baseRoute -> "Study Materials"
        Screen.Announcements.route -> "Announcements"
        else -> "FacultyConnect AI"
    }

    val bottomTabs = remember(activeUser?.role, unreadAnnouncementsCount) {
        when (activeUser?.role) {
            UserRole.STUDENT -> listOf(
                BottomNavTab(Screen.StudentAsk.route, "Ask AI & Q&A", Icons.Default.AutoAwesome),
                BottomNavTab(Screen.StudentMaterials.baseRoute, "Materials", Icons.Default.FolderCopy),
                BottomNavTab(
                    route = Screen.Announcements.route,
                    label = "Announcements",
                    icon = Icons.Default.Campaign,
                    badgeCount = unreadAnnouncementsCount
                )
            )
            UserRole.FACULTY -> listOf(
                BottomNavTab(Screen.FacultyInbox.route, "Q&A Inbox", Icons.Default.Inbox),
                BottomNavTab(Screen.FacultyMaterials.route, "Materials", Icons.Default.FolderCopy),
                BottomNavTab(Screen.Announcements.route, "Announcements", Icons.Default.Campaign)
            )
            null -> emptyList()
        }
    }
    val showBottomBar = activeUser != null &&
        bottomTabs.any { currentRoute?.startsWith(it.route) == true }
    val showChatbotFab = activeUser != null && currentRoute != Screen.Auth.route
    val context = LocalContext.current
    var showChatbotSheet by remember { mutableStateOf(false) }
    var pendingChatbotSubject by remember { mutableStateOf<String?>(null) }
    var pendingChatbotPrompt by remember { mutableStateOf<String?>(null) }
    var showAccountMenu by remember { mutableStateOf(false) }
    var showAccountPrivacyDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }

    fun openCitedMaterial(citationLabel: String, fallbackSubjectCode: String? = null) {
        val parsed = CitationParser.parse(citationLabel, fallbackSubjectCode)
        showChatbotSheet = false
        if (activeUser?.role == UserRole.FACULTY) {
            navController.navigate(Screen.FacultyMaterials.route) {
                launchSingleTop = true
            }
            scope.launch {
                val targetTitle = parsed?.materialTitle ?: citationLabel
                val subjectPrefix = parsed?.subjectCode?.let { "$it • " }.orEmpty()
                snackbarHostState.showSnackbar("Cited material: $subjectPrefix$targetTitle")
            }
        } else {
            navController.navigate(
                Screen.StudentMaterials.createRoute(
                    subjectCode = parsed?.subjectCode,
                    folderCategory = parsed?.folderCategory?.name,
                    materialTitle = parsed?.materialTitle ?: citationLabel
                )
            ) {
                launchSingleTop = true
            }
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (showChatbotFab) {
                FloatingActionButton(
                    onClick = { showChatbotSheet = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "Open AI Assistant"
                    )
                }
            }
        },
        topBar = {
            if (activeUser != null && currentRoute != Screen.Auth.route) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        if (isDetailRoute) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back"
                                )
                            }
                        }
                    },
                    title = {
                        Text(
                            text = topBarTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        CloudSyncStatusPill(
                            syncStatus = syncStatus,
                            onClick = {
                                onSyncClick()
                                scope.launch {
                                    snackbarHostState.showSnackbar(syncStatus.detail)
                                }
                            }
                        )
                        Box {
                            UserSessionBadge(
                                user = activeUser,
                                onClick = { showAccountMenu = true }
                            )
                            DropdownMenu(
                                expanded = showAccountMenu,
                                onDismissRequest = { showAccountMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Account & Privacy") },
                                    leadingIcon = {
                                        Icon(Icons.Default.ManageAccounts, contentDescription = null)
                                    },
                                    onClick = {
                                        showAccountMenu = false
                                        showAccountPrivacyDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Privacy Policy") },
                                    leadingIcon = {
                                        Icon(Icons.Default.PrivacyTip, contentDescription = null)
                                    },
                                    onClick = {
                                        showAccountMenu = false
                                        if (!PrivacyHelper.openPrivacyPolicy(context)) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    "Privacy Policy: ${PrivacyHelper.PRIVACY_POLICY_URL}"
                                                )
                                            }
                                        }
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Sign Out") },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                                    },
                                    onClick = {
                                        showAccountMenu = false
                                        onLogout()
                                    }
                                )
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomTabs.forEach { tab ->
                        val isTabSelected = currentRoute?.startsWith(tab.route) == true
                        NavigationBarItem(
                            selected = isTabSelected,
                            onClick = {
                                if (!isTabSelected) {
                                    navController.navigate(tab.route) {
                                        popUpTo(bottomTabs.first().route) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                if (tab.badgeCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge {
                                                Text(
                                                    if (tab.badgeCount > 9) "9+" else tab.badgeCount.toString()
                                                )
                                            }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            composable(route = Screen.Auth.route) {
                AuthScreen()
            }

            composable(route = Screen.StudentAsk.route) {
                AskQuestionScreen(
                    snackbarHostState = snackbarHostState,
                    onNavigateToDetail = { questionId ->
                        navController.navigate(Screen.QuestionDetail.createRoute(questionId))
                    }
                )
            }

            composable(
                route = Screen.StudentMaterials.route,
                arguments = listOf(
                    navArgument("subjectCode") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("folderCategory") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("materialTitle") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                StudentMaterialsScreen(
                    snackbarHostState = snackbarHostState,
                    initialSubjectCode = backStackEntry.arguments?.getString("subjectCode"),
                    initialFolderCategory = backStackEntry.arguments?.getString("folderCategory"),
                    initialMaterialTitle = backStackEntry.arguments?.getString("materialTitle")
                )
            }

            composable(
                route = Screen.QuestionDetail.route,
                arguments = listOf(
                    navArgument("questionId") { type = NavType.StringType }
                )
            ) {
                QuestionDetailScreen(
                    onCitationClick = { subjectCode, citationLabel ->
                        openCitedMaterial(citationLabel, subjectCode)
                    }
                )
            }

            composable(route = Screen.FacultyInbox.route) {
                FacultyInboxScreen(
                    snackbarHostState = snackbarHostState,
                    onQuestionClick = { questionId ->
                        navController.navigate(Screen.ReplyReview.createRoute(questionId))
                    },
                    onOpenStruggleReport = { subjectCode ->
                        navController.navigate(Screen.StruggleReport.createRoute(subjectCode))
                    }
                )
            }

            composable(route = Screen.FacultyMaterials.route) {
                FacultyMaterialsScreen(snackbarHostState = snackbarHostState)
            }

            composable(
                route = Screen.ReplyReview.route,
                arguments = listOf(
                    navArgument("questionId") { type = NavType.StringType }
                )
            ) {
                ReplyReviewScreen(
                    snackbarHostState = snackbarHostState,
                    onApprovedNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }

            composable(
                route = Screen.StruggleReport.route,
                arguments = listOf(
                    navArgument("subjectCode") { type = NavType.StringType }
                )
            ) {
                StruggleReportScreen()
            }

            composable(route = Screen.Announcements.route) {
                AnnouncementsScreen(
                    snackbarHostState = snackbarHostState,
                    onAskChatbotAboutAnnouncement = { subjectCode, prompt ->
                        pendingChatbotSubject = subjectCode
                        pendingChatbotPrompt = prompt
                        showChatbotSheet = true
                    }
                )
            }
        }
    }

    if (showChatbotSheet && showChatbotFab) {
        FloatingAiChatbotSheet(
            onDismiss = { showChatbotSheet = false },
            initialSubjectCode = pendingChatbotSubject,
            initialPrompt = pendingChatbotPrompt,
            onInitialPromptConsumed = {
                pendingChatbotPrompt = null
                pendingChatbotSubject = null
            },
            onCitationClick = { citationLabel ->
                openCitedMaterial(citationLabel)
            }
        )
    }

    if (showAccountPrivacyDialog && activeUser != null) {
        AlertDialog(
            onDismissRequest = { if (!isDeletingAccount) showAccountPrivacyDialog = false },
            title = { Text("Account & Privacy") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${activeUser.fullName} • ${activeUser.role.label}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = activeUser.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            if (!PrivacyHelper.openPrivacyPolicy(context)) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        "Privacy Policy: ${PrivacyHelper.PRIVACY_POLICY_URL}"
                                    )
                                }
                            }
                        },
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PrivacyTip,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("View Privacy Policy")
                    }
                    Button(
                        onClick = { showDeleteConfirmDialog = true },
                        enabled = !isDeletingAccount,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Delete My Account")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showAccountPrivacyDialog = false },
                    enabled = !isDeletingAccount
                ) {
                    Text("Close")
                }
            }
        )
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDeletingAccount) showDeleteConfirmDialog = false },
            title = { Text("Permanently Delete Account?") },
            text = {
                Text(
                    "This permanently deletes your cloud authentication account, synced user profile, authored Q&A items, and all local cached workspace data on this device. This action cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        isDeletingAccount = true
                        onDeleteAccount { result ->
                            isDeletingAccount = false
                            result.onSuccess {
                                showDeleteConfirmDialog = false
                                showAccountPrivacyDialog = false
                            }.onFailure { err ->
                                showDeleteConfirmDialog = false
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        err.message ?: "Account deletion failed."
                                    )
                                }
                            }
                        }
                    },
                    enabled = !isDeletingAccount,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    if (isDeletingAccount) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Delete Forever")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirmDialog = false },
                    enabled = !isDeletingAccount
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0
)

@Composable
private fun CloudSyncStatusPill(
    syncStatus: SyncStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val icon = when (syncStatus.state) {
        SyncState.CLOUD_SYNCED -> Icons.Default.CloudDone
        SyncState.SYNCING -> Icons.Default.CloudSync
        SyncState.LOCAL_OFFLINE, SyncState.SYNC_ERROR -> Icons.Default.CloudOff
    }
    val containerColor = when (syncStatus.state) {
        SyncState.CLOUD_SYNCED -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
        SyncState.SYNCING -> MaterialTheme.colorScheme.tertiaryContainer
        SyncState.LOCAL_OFFLINE -> MaterialTheme.colorScheme.surfaceVariant
        SyncState.SYNC_ERROR -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (syncStatus.state) {
        SyncState.CLOUD_SYNCED -> MaterialTheme.colorScheme.onPrimaryContainer
        SyncState.SYNCING -> MaterialTheme.colorScheme.onTertiaryContainer
        SyncState.LOCAL_OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
        SyncState.SYNC_ERROR -> MaterialTheme.colorScheme.onErrorContainer
    }

    Surface(
        modifier = modifier
            .padding(end = 6.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = syncStatus.state.label,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = when (syncStatus.state) {
                    SyncState.CLOUD_SYNCED -> "Cloud Synced"
                    SyncState.LOCAL_OFFLINE -> "Local Offline Mode"
                    SyncState.SYNCING -> "Syncing..."
                    SyncState.SYNC_ERROR -> "Sync Error"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UserSessionBadge(
    user: User,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    val icon = if (user.role == UserRole.STUDENT) {
        Icons.Default.School
    } else {
        Icons.Default.SupervisorAccount
    }
    val containerColor = if (user.role == UserRole.STUDENT) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (user.role == UserRole.STUDENT) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        modifier = modifier
            .widthIn(max = 140.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(15.dp)
            )
            Column {
                Text(
                    text = user.fullName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = user.role.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.85f)
                )
            }
        }
    }
}
