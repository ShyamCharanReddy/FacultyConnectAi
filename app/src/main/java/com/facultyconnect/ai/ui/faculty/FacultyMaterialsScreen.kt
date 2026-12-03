package com.facultyconnect.ai.ui.faculty

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.ui.common.ErrorStateView
import com.facultyconnect.ai.ui.common.FileExtensionBadge
import com.facultyconnect.ai.ui.common.FolderCategoryGrid
import com.facultyconnect.ai.ui.common.FolderCommentsSection
import com.facultyconnect.ai.ui.common.LoadingStateView
import com.facultyconnect.ai.ui.common.SubjectSelectorBar
import com.facultyconnect.ai.ui.common.UiState
import com.facultyconnect.ai.ui.common.formatTimestamp
import com.facultyconnect.ai.ui.common.materialFileIcon
import com.facultyconnect.ai.ui.theme.DraftBadgeContainer
import com.facultyconnect.ai.ui.theme.DraftBadgePurple
import com.facultyconnect.ai.util.MaterialExportHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FacultyMaterialsScreen(
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    viewModel: FacultyMaterialsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showUploadSheet by remember { mutableStateOf(false) }
    var editingMaterial by remember { mutableStateOf<StudyMaterial?>(null) }
    var deletingMaterial by remember { mutableStateOf<StudyMaterial?>(null) }
    var showAddSubjectDialog by remember { mutableStateOf(false) }
    var deletingSubject by remember { mutableStateOf<Subject?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is FacultyMaterialsEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    when (val state = uiState) {
        is UiState.Loading -> LoadingStateView(message = "Loading subject workspace...")
        is UiState.Error -> ErrorStateView(
            message = state.message,
            onRetry = if (state.retryable) viewModel::retry else null
        )
        is UiState.Success -> {
            val data = state.data
            Box(modifier = modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        SubjectSelectorBar(
                            subjects = data.subjects,
                            selectedSubjectCode = data.selectedSubjectCode,
                            onSelectSubject = viewModel::selectSubject,
                            onAddSubjectClick = { showAddSubjectDialog = true },
                            onDeleteSubjectClick = { subject -> deletingSubject = subject }
                        )
                    }

                    if (data.subjects.isEmpty()) {
                        item {
                            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "No Subject Workspaces Yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Tap \"Add Subject\" above to create your first course workspace, or upload a material directly to create its subject.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Button(
                            onClick = { showUploadSheet = true },
                            enabled = !data.isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (data.isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.UploadFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Upload / Add Material (PPTX, PDF, DOCX, TXT)")
                        }
                    }

                    if (data.subjects.isNotEmpty()) {
                        item {
                            FolderCategoryGrid(
                                selectedFolder = data.selectedFolder,
                                folderCounts = data.folderCounts,
                                onSelectFolder = viewModel::selectFolder
                            )
                        }

                        item {
                            val header = data.selectedFolder?.let {
                                "${data.selectedSubjectCode} • ${it.displayName} (${data.visibleMaterials.size})"
                            } ?: "${data.selectedSubjectCode} • Shared Materials (${data.visibleMaterials.size})"
                            Text(
                                text = header,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (data.visibleMaterials.isEmpty()) {
                            item {
                                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "No materials in this folder yet. Tap \"Upload / Add Material\" to share PPT/PDF files and auto-index them for AI tutoring.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(20.dp)
                                    )
                                }
                            }
                        } else {
                            items(data.visibleMaterials, key = { it.id }) { material ->
                                FacultyMaterialCard(
                                    material = material,
                                    onEditClick = { editingMaterial = material },
                                    onDeleteClick = { deletingMaterial = material }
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
            }

            if (showAddSubjectDialog) {
                AddSubjectDialog(
                    onDismiss = { showAddSubjectDialog = false },
                    onAdd = { code, name, desc ->
                        showAddSubjectDialog = false
                        viewModel.createSubject(code, name, desc)
                    }
                )
            }

            deletingSubject?.let { subject ->
                AlertDialog(
                    onDismissRequest = { deletingSubject = null },
                    title = { Text("Delete Subject ${subject.code}?") },
                    text = {
                        Text("This will delete \"${subject.name}\" along with its study materials, folder comments, and indexed notes.")
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val code = subject.code
                                deletingSubject = null
                                viewModel.deleteSubject(code)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text("Delete")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { deletingSubject = null }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            deletingMaterial?.let { material ->
                AlertDialog(
                    onDismissRequest = { deletingMaterial = null },
                    title = { Text("Delete Study Material?") },
                    text = {
                        Text("Remove \"${material.fileName}\" from ${material.folderCategory.displayName} and delete its indexed study notes?")
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val target = material
                                deletingMaterial = null
                                viewModel.deleteMaterial(target)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text("Delete")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { deletingMaterial = null }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            if (showUploadSheet) {
                MaterialEditorSheet(
                    existingMaterial = null,
                    initialSubjectCode = data.selectedSubjectCode,
                    initialSubjectName = data.selectedSubjectName,
                    initialFolder = data.selectedFolder ?: FolderCategory.UNIT_1,
                    onDismiss = { showUploadSheet = false },
                    onSave = { code, name, folder, title, fileName, ext, mime, content, uri, size ->
                        showUploadSheet = false
                        viewModel.uploadMaterial(
                            subjectCode = code,
                            subjectName = name,
                            folderCategory = folder,
                            title = title,
                            fileName = fileName,
                            fileExtension = ext,
                            mimeType = mime,
                            contentBody = content,
                            localUri = uri,
                            fileSizeLabel = size
                        )
                    }
                )
            }

            editingMaterial?.let { existing ->
                MaterialEditorSheet(
                    existingMaterial = existing,
                    initialSubjectCode = existing.subjectCode,
                    initialSubjectName = existing.subjectName,
                    initialFolder = existing.folderCategory,
                    onDismiss = { editingMaterial = null },
                    onSave = { _, _, folder, title, fileName, ext, mime, content, uri, size ->
                        editingMaterial = null
                        viewModel.updateMaterial(
                            materialId = existing.id,
                            folderCategory = folder,
                            title = title,
                            fileName = fileName,
                            fileExtension = ext,
                            mimeType = mime,
                            contentBody = content,
                            localUri = uri,
                            fileSizeLabel = size
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun FacultyMaterialCard(
    material: StudyMaterial,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "AI Indexed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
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

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit ${material.title}",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete ${material.title}",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddSubjectDialog(
    onDismiss: () -> Unit,
    onAdd: (code: String, name: String, description: String) -> Unit
) {
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Subject Workspace") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Subject Code") },
                    placeholder = { Text("e.g., CS405") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Subject Name") },
                    placeholder = { Text("e.g., Operating Systems") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (Optional)") },
                    placeholder = { Text("Topics covered in this course") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(code, name, description) },
                enabled = code.isNotBlank()
            ) {
                Text("Create Subject")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MaterialEditorSheet(
    existingMaterial: StudyMaterial?,
    initialSubjectCode: String,
    initialSubjectName: String,
    initialFolder: FolderCategory,
    onDismiss: () -> Unit,
    onSave: (
        subjectCode: String,
        subjectName: String,
        folder: FolderCategory,
        title: String,
        fileName: String,
        fileExtension: String,
        mimeType: String,
        contentBody: String,
        localUri: String?,
        fileSizeLabel: String
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEdit = existingMaterial != null

    var subjectCode by rememberSaveable { mutableStateOf(initialSubjectCode) }
    var subjectName by rememberSaveable { mutableStateOf(initialSubjectName) }
    var folder by rememberSaveable { mutableStateOf(initialFolder) }
    var title by rememberSaveable { mutableStateOf(existingMaterial?.title.orEmpty()) }
    var fileName by rememberSaveable { mutableStateOf(existingMaterial?.fileName.orEmpty()) }
    var fileExtension by rememberSaveable { mutableStateOf(existingMaterial?.fileExtension ?: "PDF") }
    var mimeType by rememberSaveable { mutableStateOf(existingMaterial?.mimeType ?: "application/pdf") }
    var contentBody by rememberSaveable { mutableStateOf(existingMaterial?.contentBody.orEmpty()) }
    var pickedUri by rememberSaveable { mutableStateOf(existingMaterial?.localUri) }
    var fileSizeLabel by rememberSaveable { mutableStateOf(existingMaterial?.fileSizeLabel.orEmpty()) }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val info = withContext(Dispatchers.IO) {
                    MaterialExportHelper.readPickedDocument(context, uri)
                }
                pickedUri = info.uriString
                fileName = info.fileName
                fileExtension = info.fileExtension
                mimeType = info.mimeType
                fileSizeLabel = info.fileSizeLabel
                if (title.isBlank()) {
                    title = info.fileName.substringBeforeLast('.')
                }
                if (info.extractedText.isNotBlank()) {
                    contentBody = info.extractedText
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isEdit) "Edit Study Material" else "Upload / Add Study Material",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            OutlinedButton(
                onClick = {
                    documentPickerLauncher.launch(
                        arrayOf(
                            "application/pdf",
                            "application/vnd.ms-powerpoint",
                            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                            "application/msword",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "text/*",
                            "*/*"
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.AttachFile, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (fileName.isNotBlank()) {
                        "File: $fileName ($fileExtension)"
                    } else {
                        "Pick File (PPTX, PDF, DOCX, TXT)"
                    }
                )
            }

            if (!isEdit) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = subjectCode,
                        onValueChange = { subjectCode = it },
                        label = { Text("Subject Code") },
                        singleLine = true,
                        modifier = Modifier.weight(0.42f)
                    )
                    OutlinedTextField(
                        value = subjectName,
                        onValueChange = { subjectName = it },
                        label = { Text("Subject Name") },
                        singleLine = true,
                        modifier = Modifier.weight(0.58f)
                    )
                }

                Text(
                    text = "Format (when creating from notes)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("PPTX", "PDF", "DOCX", "TXT").forEach { ext ->
                        FilterChip(
                            selected = fileExtension == ext,
                            onClick = {
                                fileExtension = ext
                                mimeType = MaterialExportHelper.inferMimeType("doc.${ext.lowercase()}")
                            },
                            label = { Text(ext) }
                        )
                    }
                }
            }

            Text(
                text = "Target Folder",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FolderCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = folder == cat,
                        onClick = { folder = cat },
                        label = { Text(cat.displayName) }
                    )
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Material Title") },
                placeholder = { Text("e.g., Unit 4 Graph Traversals") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = contentBody,
                onValueChange = { contentBody = it },
                label = { Text("Lecture Notes / Summary (for AI RAG & Preview)") },
                placeholder = { Text("Paste slide/handout text so the AI chatbot stays grounded in this unit...") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = {
                    onSave(
                        subjectCode,
                        subjectName,
                        folder,
                        title,
                        fileName,
                        fileExtension,
                        mimeType,
                        contentBody,
                        pickedUri,
                        fileSizeLabel
                    )
                },
                enabled = subjectCode.isNotBlank() && title.isNotBlank() &&
                    (contentBody.isNotBlank() || pickedUri != null),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isEdit) "Save Changes & Re-Index AI" else "Save & Auto-Index for AI")
            }
        }
    }
}
