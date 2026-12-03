package com.facultyconnect.ai.ui.announcements

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import com.facultyconnect.ai.domain.model.Announcement
import com.facultyconnect.ai.domain.model.AnnouncementPriority
import com.facultyconnect.ai.domain.model.AnnouncementThread
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.ui.common.ErrorStateView
import com.facultyconnect.ai.ui.common.LoadingStateView
import com.facultyconnect.ai.ui.common.UiState
import com.facultyconnect.ai.ui.common.formatTimestamp
import com.facultyconnect.ai.util.MaterialExportHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnouncementsScreen(
    snackbarHostState: SnackbarHostState,
    onAskChatbotAboutAnnouncement: (subjectCode: String, prompt: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AnnouncementsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val replyDrafts = remember { mutableStateMapOf<String, String>() }

    var showEditorSheet by remember { mutableStateOf(false) }
    var editingAnnouncement by remember { mutableStateOf<Announcement?>(null) }
    var deleteCandidate by remember { mutableStateOf<Announcement?>(null) }

    LaunchedEffect(Unit) {
        viewModel.markAllAsReadIfStudent()
    }

    when (val state = uiState) {
        is UiState.Loading -> LoadingStateView(message = "Loading announcements...")
        is UiState.Error -> ErrorStateView(
            message = state.message,
            onRetry = if (state.retryable) viewModel::retry else null
        )
        is UiState.Success -> {
            val data = state.data
            val isFaculty = data.currentUserRole == UserRole.FACULTY

            LazyColumn(
                modifier = modifier
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Course Announcements",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isFaculty) {
                                    "Broadcast urgent updates, deadlines & optional reply threads"
                                } else {
                                    "Pinned notices and course broadcasts from faculty"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isFaculty) {
                            Button(
                                onClick = {
                                    editingAnnouncement = null
                                    showEditorSheet = true
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("New Notice", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = data.selectedSubjectFilter == "ALL",
                                onClick = { viewModel.selectSubjectFilter("ALL") },
                                label = { Text("All Subjects") }
                            )
                        }
                        items(data.subjects, key = { it.code }) { subject ->
                            FilterChip(
                                selected = data.selectedSubjectFilter == subject.code,
                                onClick = { viewModel.selectSubjectFilter(subject.code) },
                                label = { Text(subject.code) }
                            )
                        }
                    }
                }

                if (data.threads.isEmpty()) {
                    item {
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Campaign,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "No announcements for this filter yet.",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                } else {
                    items(data.threads, key = { it.announcement.id }) { thread ->
                        AnnouncementCard(
                            thread = thread,
                            isFaculty = isFaculty,
                            replyDraft = replyDrafts[thread.announcement.id].orEmpty(),
                            onReplyDraftChange = { text ->
                                replyDrafts[thread.announcement.id] = text
                            },
                            onSendReply = {
                                val draft = replyDrafts[thread.announcement.id].orEmpty()
                                viewModel.postComment(thread.announcement.id, draft) { res ->
                                    res.onSuccess {
                                        replyDrafts[thread.announcement.id] = ""
                                    }.onFailure { err ->
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                err.message ?: "Unable to post reply"
                                            )
                                        }
                                    }
                                }
                            },
                            onAskChatbot = {
                                val ann = thread.announcement
                                val subjectLabel = if (ann.subjectCode == "ALL") "Course" else ann.subjectCode
                                val prompt = "Explain key points and study advice for this $subjectLabel announcement: \"${ann.title}\" — ${ann.body}"
                                onAskChatbotAboutAnnouncement(ann.subjectCode, prompt)
                            },
                            onTogglePin = { viewModel.togglePin(thread.announcement) },
                            onEdit = {
                                editingAnnouncement = thread.announcement
                                showEditorSheet = true
                            },
                            onDelete = { deleteCandidate = thread.announcement }
                        )
                    }
                }
            }

            if (showEditorSheet && isFaculty) {
                AnnouncementEditorSheet(
                    existing = editingAnnouncement,
                    subjects = data.subjects,
                    onDismiss = {
                        showEditorSheet = false
                        editingAnnouncement = null
                    },
                    onSave = { subjectCode, title, body, priority, pinned, allowReplies, attName, attUri ->
                        viewModel.saveAnnouncement(
                            editingAnnouncement = editingAnnouncement,
                            subjectCode = subjectCode,
                            title = title,
                            body = body,
                            priority = priority,
                            isPinned = pinned,
                            allowStudentComments = allowReplies,
                            attachmentName = attName,
                            attachmentUri = attUri
                        ) { res ->
                            res.onSuccess {
                                showEditorSheet = false
                                editingAnnouncement = null
                                scope.launch {
                                    snackbarHostState.showSnackbar("Announcement saved")
                                }
                            }.onFailure { err ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        err.message ?: "Failed to save announcement"
                                    )
                                }
                            }
                        }
                    }
                )
            }

            deleteCandidate?.let { target ->
                AlertDialog(
                    onDismissRequest = { deleteCandidate = null },
                    title = { Text("Delete Announcement?") },
                    text = { Text("Delete \"${target.title}\" and any attached replies?") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val id = target.id
                                deleteCandidate = null
                                viewModel.deleteAnnouncement(id) { result ->
                                    scope.launch {
                                        val msg = result.fold(
                                            onSuccess = { "Announcement deleted" },
                                            onFailure = { it.message ?: "Failed to delete announcement." }
                                        )
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                }
                            }
                        ) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { deleteCandidate = null }) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AnnouncementCard(
    thread: AnnouncementThread,
    isFaculty: Boolean,
    replyDraft: String,
    onReplyDraftChange: (String) -> Unit,
    onSendReply: () -> Unit,
    onAskChatbot: () -> Unit,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ann = thread.announcement
    val context = LocalContext.current
    val priorityBg = when (ann.priority) {
        AnnouncementPriority.URGENT -> MaterialTheme.colorScheme.errorContainer
        AnnouncementPriority.ASSIGNMENT -> MaterialTheme.colorScheme.primaryContainer
        AnnouncementPriority.GENERAL -> MaterialTheme.colorScheme.surfaceVariant
    }
    val priorityFg = when (ann.priority) {
        AnnouncementPriority.URGENT -> MaterialTheme.colorScheme.onErrorContainer
        AnnouncementPriority.ASSIGNMENT -> MaterialTheme.colorScheme.onPrimaryContainer
        AnnouncementPriority.GENERAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = priorityBg,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = ann.priority.displayLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = priorityFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = if (ann.subjectCode == "ALL") "ALL SUBJECTS" else ann.subjectCode,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (ann.isPinned) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PushPin,
                                    contentDescription = "Pinned",
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "PINNED",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }

                if (isFaculty) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onTogglePin, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = "Toggle Pin",
                                tint = if (ann.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit Announcement",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete Announcement",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Text(
                text = ann.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = ann.body,
                style = MaterialTheme.typography.bodyMedium
            )

            if (!ann.attachmentName.isNullOrBlank()) {
                val attachmentUri = ann.attachmentUri?.takeIf { it.isNotBlank() }
                if (attachmentUri != null) {
                    AssistChip(
                        onClick = {
                            val openIntent = Intent(Intent.ACTION_VIEW, attachmentUri.toUri()).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(openIntent)
                            }.onFailure {
                                android.widget.Toast.makeText(
                                    context,
                                    "Unable to open attachment on this device.",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = "Open attachment",
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = ann.attachmentName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = ann.attachmentName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${ann.authorName} • ${formatTimestamp(ann.createdAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onAskChatbot,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Ask AI Chatbot",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            HorizontalDivider()

            if (!ann.allowStudentComments) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "One-way faculty announcement — replies disabled",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Text(
                    text = "Class Discussion (${thread.comments.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                thread.comments.forEach { comment ->
                    Surface(
                        color = if (comment.authorRole == UserRole.FACULTY) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${comment.authorName} (${comment.authorRole.label}) • ${formatTimestamp(comment.createdAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = comment.commentText,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = replyDraft,
                        onValueChange = onReplyDraftChange,
                        placeholder = { Text("Write a reply...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onSendReply,
                        enabled = replyDraft.isNotBlank()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send Reply"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnnouncementEditorSheet(
    existing: Announcement?,
    subjects: List<Subject>,
    onDismiss: () -> Unit,
    onSave: (
        subjectCode: String,
        title: String,
        body: String,
        priority: AnnouncementPriority,
        isPinned: Boolean,
        allowStudentComments: Boolean,
        attachmentName: String?,
        attachmentUri: String?
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedSubject by rememberSaveable(existing?.id) { mutableStateOf(existing?.subjectCode ?: "ALL") }
    var title by rememberSaveable(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
    var body by rememberSaveable(existing?.id) { mutableStateOf(existing?.body.orEmpty()) }
    var priority by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.priority ?: AnnouncementPriority.GENERAL)
    }
    var isPinned by rememberSaveable(existing?.id) { mutableStateOf(existing?.isPinned ?: false) }
    var allowReplies by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.allowStudentComments ?: true)
    }
    var attachmentName by rememberSaveable(existing?.id) { mutableStateOf(existing?.attachmentName) }
    var attachmentUri by rememberSaveable(existing?.id) { mutableStateOf(existing?.attachmentUri) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val picked = withContext(Dispatchers.IO) {
                    MaterialExportHelper.readPickedDocument(context, uri)
                }
                attachmentUri = picked.uriString
                attachmentName = picked.fileName
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (existing == null) "Broadcast Announcement" else "Edit Announcement",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "Target Subject",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedSubject == "ALL",
                        onClick = { selectedSubject = "ALL" },
                        label = { Text("All Subjects") }
                    )
                }
                items(subjects, key = { it.code }) { subj ->
                    FilterChip(
                        selected = selectedSubject == subj.code,
                        onClick = { selectedSubject = subj.code },
                        label = { Text(subj.code) }
                    )
                }
            }

            Text(
                text = "Priority",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AnnouncementPriority.entries.forEach { item ->
                    FilterChip(
                        selected = priority == item,
                        onClick = { priority = item },
                        label = { Text(item.displayLabel) }
                    )
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Announcement Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Message Body") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Pin Notice to Top", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = isPinned, onCheckedChange = { isPinned = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Allow Student Replies", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = if (allowReplies) "Students can discuss in thread" else "One-way faculty broadcast",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = allowReplies, onCheckedChange = { allowReplies = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.AttachFile,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(attachmentName ?: "Attach PDF / File (Optional)")
                    }
                )
                if (attachmentName != null) {
                    TextButton(onClick = {
                        attachmentName = null
                        attachmentUri = null
                    }) {
                        Text("Clear")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        onSave(
                            selectedSubject,
                            title,
                            body,
                            priority,
                            isPinned,
                            allowReplies,
                            attachmentName,
                            attachmentUri
                        )
                    },
                    enabled = title.isNotBlank() && body.isNotBlank()
                ) {
                    Text(if (existing == null) "Publish" else "Save Changes")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
