package com.facultyconnect.ai.ui.student

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.ui.common.ErrorStateView
import com.facultyconnect.ai.ui.common.FileExtensionBadge
import com.facultyconnect.ai.ui.common.FolderCategoryGrid
import com.facultyconnect.ai.ui.common.FolderCommentsSection
import com.facultyconnect.ai.ui.common.LoadingStateView
import com.facultyconnect.ai.ui.common.SubjectSelectorBar
import com.facultyconnect.ai.ui.common.UiState
import com.facultyconnect.ai.ui.common.formatTimestamp
import com.facultyconnect.ai.ui.common.materialFileIcon
import com.facultyconnect.ai.ui.theme.successStatusColor
import com.facultyconnect.ai.util.MaterialExportHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentMaterialsScreen(
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    initialSubjectCode: String? = null,
    initialFolderCategory: String? = null,
    initialMaterialTitle: String? = null,
    viewModel: StudentMaterialsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val quizState by viewModel.quizState.collectAsStateWithLifecycle()
    val citedMaterialToPreview by viewModel.citedMaterialToPreview.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var previewMaterial by remember { mutableStateOf<StudyMaterial?>(null) }
    var pendingDownloadAfterPermission by remember { mutableStateOf<StudyMaterial?>(null) }
    var consumedCitationKey by rememberSaveable { mutableStateOf("") }
    var hasPromptedNotificationPermission by rememberSaveable { mutableStateOf(false) }

    val citationKey = "${initialSubjectCode.orEmpty()}|${initialFolderCategory.orEmpty()}|${initialMaterialTitle.orEmpty()}"
    LaunchedEffect(citationKey) {
        if (citationKey != "||" && citationKey != consumedCitationKey) {
            consumedCitationKey = citationKey
            viewModel.applyCitedNavigation(
                subjectCode = initialSubjectCode,
                folderCategoryName = initialFolderCategory,
                materialTitle = initialMaterialTitle
            )
        }
    }

    LaunchedEffect(citedMaterialToPreview) {
        val target = citedMaterialToPreview ?: return@LaunchedEffect
        previewMaterial = target
        viewModel.clearCitedMaterialPreview()
    }

    fun executeDownload(material: StudyMaterial) {
        scope.launch {
            val remoteBytes = if (material.localUri?.startsWith("http", ignoreCase = true) == true) {
                withContext(Dispatchers.IO) {
                    viewModel.fetchRemoteMaterialBytes(material)
                }
            } else {
                null
            }
            val downloadOutcome = withContext(Dispatchers.IO) {
                MaterialExportHelper.saveMaterialToDownloads(context, material, remoteBytes)
            }
            downloadOutcome
                .onSuccess { result ->
                    viewModel.markDownloaded(material.id)
                    if (previewMaterial?.id == material.id) {
                        previewMaterial = previewMaterial?.copy(isDownloaded = true)
                    }
                    MaterialExportHelper.postDownloadNotification(
                        context = context,
                        fileName = material.fileName,
                        displayPath = result.displayPath,
                        fileUri = result.uri,
                        mimeType = result.mimeType
                    )
                    val hasNotifPerm = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    val savedMsg = if (hasNotifPerm) {
                        "Saved to ${result.displayPath}"
                    } else {
                        "Saved to ${result.displayPath} (enable notifications in Settings for download alerts)"
                    }
                    val outcome = snackbarHostState.showSnackbar(
                        message = savedMsg,
                        actionLabel = "Open / Locate",
                        duration = SnackbarDuration.Long
                    )
                    if (outcome == SnackbarResult.ActionPerformed) {
                        MaterialExportHelper.openDownloadedFile(
                            context = context,
                            fileUri = result.uri,
                            mimeType = result.mimeType
                        )
                    }
                }
                .onFailure { error ->
                    snackbarHostState.showSnackbar(
                        error.message ?: "Failed to save ${material.fileName}"
                    )
                }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingDownloadAfterPermission?.let { mat ->
            pendingDownloadAfterPermission = null
            executeDownload(mat)
        }
    }

    fun triggerDownload(material: StudyMaterial) {
        val hasNotifPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasNotifPerm || hasPromptedNotificationPermission) {
            executeDownload(material)
        } else {
            hasPromptedNotificationPermission = true
            pendingDownloadAfterPermission = material
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    when (val state = uiState) {
        is UiState.Loading -> LoadingStateView(message = "Loading study materials...")
        is UiState.Error -> ErrorStateView(
            message = state.message,
            onRetry = if (state.retryable) viewModel::retry else null
        )
        is UiState.Success -> {
            val data = state.data
            LazyColumn(
                modifier = modifier
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (data.subjects.isEmpty()) {
                    item {
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "No Study Materials Yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "No subject workspaces or lecture files have been published yet. Ask your faculty to upload course materials or tap the cloud sync pill.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    item {
                        SubjectSelectorBar(
                            subjects = data.subjects,
                            selectedSubjectCode = data.selectedSubjectCode,
                            onSelectSubject = viewModel::selectSubject
                        )
                    }

                item {
                    OutlinedTextField(
                        value = data.searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        placeholder = { Text("Search PPT slides, PDF handouts, or topics...") },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (data.searchQuery.isNotBlank()) {
                                IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    FolderCategoryGrid(
                        selectedFolder = data.selectedFolder,
                        folderCounts = data.folderCounts,
                        onSelectFolder = viewModel::selectFolder
                    )
                }

                val activeUnitFolder = data.selectedFolder?.takeIf { it != FolderCategory.MISCELLANEOUS }
                if (activeUnitFolder != null) {
                    item {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Quiz,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "${activeUnitFolder.displayName} Self-Check",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Test recall with 5 AI MCQs grounded in this unit's notes",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val bestScore = data.bestQuizScores[activeUnitFolder]
                                    if (bestScore != null) {
                                        val green = successStatusColor()
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = green.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = "Best: $bestScore/5",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = green,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                FilledTonalButton(
                                    onClick = {
                                        viewModel.startUnitQuiz(data.selectedSubjectCode, activeUnitFolder)
                                    }
                                ) {
                                    Text("Practice 5-Q AI Quiz")
                                }
                            }
                        }
                    }
                }

                item {
                    val heading = data.selectedFolder?.let {
                        "${data.selectedSubjectCode} • ${it.displayName} (${data.visibleMaterials.size})"
                    } ?: "${data.selectedSubjectCode} • All Materials (${data.visibleMaterials.size})"
                    Text(
                        text = heading,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (data.visibleMaterials.isEmpty()) {
                    item {
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "No study materials found in this folder.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    items(data.visibleMaterials, key = { it.id }) { material ->
                        StudentMaterialCard(
                            material = material,
                            onPreviewClick = { previewMaterial = material },
                            onDownloadClick = { triggerDownload(material) }
                        )
                    }
                }

                item {
                    FolderCommentsSection(
                        subjectCode = data.selectedSubjectCode,
                        selectedFolder = data.selectedFolder,
                        snackbarHostState = snackbarHostState
                    )
                }
                }
            }

            previewMaterial?.let { material ->
                MaterialPreviewBottomSheet(
                    material = material,
                    onDismiss = { previewMaterial = null },
                    onDownloadClick = {
                        triggerDownload(material)
                    }
                )
            }

            if (quizState.isVisible) {
                UnitPracticeQuizSheet(
                    state = quizState,
                    onChangeMode = viewModel::changeQuizMode,
                    onSelectOption = viewModel::selectQuizOption,
                    onCheckAnswer = viewModel::submitQuizAnswer,
                    onNextQuestion = viewModel::nextQuizQuestion,
                    onRetryQuiz = {
                        val folder = quizState.folderCategory
                        if (folder != null) {
                            viewModel.startUnitQuiz(quizState.subjectCode, folder, quizState.activeMode)
                        }
                    },
                    onDismiss = viewModel::dismissUnitQuiz
                )
            }
        }
    }
}

@Composable
private fun StudentMaterialCard(
    material: StudyMaterial,
    onPreviewClick: () -> Unit,
    onDownloadClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPreviewClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Icon(
                    imageVector = materialFileIcon(material.mimeType, material.fileName),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FileExtensionBadge(extension = material.fileExtension)
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = material.folderCategory.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    if (material.isDownloaded) {
                        val green = successStatusColor()
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = green.copy(alpha = 0.14f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = green,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "Downloaded",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = green,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Text(
                    text = material.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "${material.fileName} • ${material.fileSizeLabel} • ${formatTimestamp(material.updatedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onDownloadClick) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = "Download ${material.fileName}",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaterialPreviewBottomSheet(
    material: StudyMaterial,
    onDismiss: () -> Unit,
    onDownloadClick: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FileExtensionBadge(extension = material.fileExtension)
                Text(
                    text = "${material.subjectCode} • ${material.folderCategory.displayName} • ${material.fileSizeLabel}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = material.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${material.fileName} • Uploaded by ${material.uploadedBy} (${formatTimestamp(material.updatedAt)})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(min = 120.dp, max = 260.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = material.contentBody,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Button(
                onClick = onDownloadClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (material.isDownloaded) {
                        "Download Again (${material.fileName})"
                    } else {
                        "Download ${material.fileExtension} to Device"
                    }
                )
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text("Close")
            }
        }
    }
}
