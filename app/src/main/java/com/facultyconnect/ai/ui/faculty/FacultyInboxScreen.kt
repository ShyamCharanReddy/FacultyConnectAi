package com.facultyconnect.ai.ui.faculty

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.facultyconnect.ai.ui.common.ErrorStateView
import com.facultyconnect.ai.ui.common.LoadingStateView
import com.facultyconnect.ai.ui.common.QuestionStatusBadge
import com.facultyconnect.ai.ui.common.SubjectSelectorBar
import com.facultyconnect.ai.ui.common.UiState
import com.facultyconnect.ai.ui.common.formatTimestamp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FacultyInboxScreen(
    snackbarHostState: SnackbarHostState,
    onQuestionClick: (String) -> Unit,
    onOpenStruggleReport: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FacultyInboxViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showIngestDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is FacultyInboxEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    when (val state = uiState) {
        is UiState.Loading -> LoadingStateView(message = "Loading faculty inbox...")
        is UiState.Error -> ErrorStateView(
            message = state.message,
            onRetry = if (state.retryable) viewModel::retry else null
        )
        is UiState.Success -> {
            val data = state.data
            Column(modifier = modifier.fillMaxSize()) {
                PrimaryScrollableTabRow(
                    selectedTabIndex = InboxTab.entries.indexOf(data.selectedTab),
                    edgePadding = 12.dp
                ) {
                    InboxTab.entries.forEach { tab ->
                        val count = data.countsByTab[tab] ?: 0
                        Tab(
                            selected = data.selectedTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            text = { Text("${tab.label} ($count)") }
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (data.subjects.isEmpty()) {
                        item {
                            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "No Courses Configured Yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Open the Materials tab to create your first subject workspace and upload lecture notes.",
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
                            Button(
                                onClick = { onOpenStruggleReport(data.selectedSubjectCode) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Analytics,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Generate Struggle Report (${data.selectedSubjectCode})")
                            }
                        }

                        item {
                            LectureKnowledgeBar(
                                indexedChunksCount = data.totalIndexedChunks,
                                isIngesting = data.isIngestingNotes,
                                onAddNotesClick = { showIngestDialog = true }
                            )
                        }

                        if (data.filteredItems.isEmpty()) {
                            item {
                                EmptyInboxCard(tab = data.selectedTab)
                            }
                        } else {
                            items(
                                items = data.filteredItems,
                                key = { it.question.id }
                            ) { item ->
                                FacultyQuestionCard(
                                    item = item,
                                    onClick = { onQuestionClick(item.question.id) }
                                )
                            }
                        }
                    }
                }
            }

            if (showIngestDialog) {
                IngestLectureNotesDialog(
                    initialCourseCode = data.selectedSubjectCode,
                    onDismiss = { showIngestDialog = false },
                    onIngest = { courseCode, title, notes ->
                        showIngestDialog = false
                        viewModel.ingestNotes(courseCode, title, notes)
                    }
                )
            }
        }
    }
}

@Composable
private fun LectureKnowledgeBar(
    indexedChunksCount: Int,
    isIngesting: Boolean,
    onAddNotesClick: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Course Study Knowledge Base",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "$indexedChunksCount study sections indexed",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onAddNotesClick,
                enabled = !isIngesting
            ) {
                if (isIngesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ingest Notes")
                }
            }
        }
    }
}

@Composable
private fun FacultyQuestionCard(
    item: FacultyInboxItem,
    onClick: () -> Unit
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${item.question.courseCode} • ${item.question.authorName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                QuestionStatusBadge(status = item.question.status)
            }

            Text(
                text = item.question.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (item.question.body.isNotBlank()) {
                Text(
                    text = item.question.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            item.draftOrAnswer?.let { answer ->
                HorizontalDivider()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = if (answer.isApproved) "Approved reply: ${answer.content}" else "AI draft: ${answer.content}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = formatTimestamp(item.question.createdAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyInboxCard(tab: InboxTab) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Inbox,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = "No questions in \"${tab.label}\"",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Questions submitted by students for this subject will appear here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun IngestLectureNotesDialog(
    initialCourseCode: String,
    onDismiss: () -> Unit,
    onIngest: (courseCode: String, lectureTitle: String, rawNotes: String) -> Unit
) {
    var courseCode by rememberSaveable { mutableStateOf(initialCourseCode) }
    var lectureTitle by rememberSaveable { mutableStateOf("") }
    var rawNotes by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ingest Lecture Notes") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Notes are automatically indexed for AI answers and student study quizzes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = courseCode,
                    onValueChange = { courseCode = it },
                    label = { Text("Course Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = lectureTitle,
                    onValueChange = { lectureTitle = it },
                    label = { Text("Lecture Title") },
                    placeholder = { Text("e.g., Lecture 4: Graph Traversals (BFS & DFS)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rawNotes,
                    onValueChange = { rawNotes = it },
                    label = { Text("Lecture Slides / Notes Text") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = { onIngest(courseCode, lectureTitle, rawNotes) },
                enabled = courseCode.isNotBlank() && lectureTitle.isNotBlank() && rawNotes.isNotBlank()
            ) {
                Text("Chunk & Index")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
