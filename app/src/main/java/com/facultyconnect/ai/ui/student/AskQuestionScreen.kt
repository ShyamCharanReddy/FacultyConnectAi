package com.facultyconnect.ai.ui.student

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.facultyconnect.ai.domain.model.DuplicateMatch
import com.facultyconnect.ai.ui.common.AnswerAuthenticityBadge
import com.facultyconnect.ai.ui.common.ErrorStateView
import com.facultyconnect.ai.ui.common.LoadingStateView
import com.facultyconnect.ai.ui.common.QuestionStatusBadge
import com.facultyconnect.ai.ui.common.SubjectSelectorBar
import com.facultyconnect.ai.ui.common.UiState
import com.facultyconnect.ai.ui.common.formatTimestamp
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskQuestionScreen(
    snackbarHostState: SnackbarHostState,
    onNavigateToDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AskQuestionViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var previewMatch by remember { mutableStateOf<DuplicateMatch?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is AskQuestionEvent.NavigateToQuestion -> onNavigateToDetail(event.questionId)
                is AskQuestionEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    when (val state = uiState) {
        is UiState.Loading -> LoadingStateView(message = "Loading course materials & Q&A...")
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
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (data.subjects.isEmpty()) {
                    item {
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "No Courses Available Yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Ask your faculty to create a course workspace or tap the cloud sync pill in the top bar to fetch published courses.",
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
                            selectedSubjectCode = data.courseCode,
                            onSelectSubject = viewModel::selectCourse
                        )
                    }

                    item {
                        CourseContextHeaderCard(
                            courseCode = data.courseCode,
                            indexedChunksCount = data.indexedChunksCount,
                            isApiKeyConfigured = data.isApiKeyConfigured
                        )
                    }

                    item {
                        AskQuestionComposerCard(
                            data = data,
                            onTitleChange = viewModel::onTitleChanged,
                            onBodyChange = viewModel::onBodyChanged,
                            onPreviewDuplicate = { match -> previewMatch = match },
                            onDismissDuplicate = viewModel::dismissDuplicateBanner,
                            onSubmit = viewModel::submitQuestion
                        )
                    }

                    item {
                        Text(
                            text = "Recent ${data.courseCode} Questions (${data.recentQuestions.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    if (data.recentQuestions.isEmpty()) {
                        item {
                            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "No questions asked in ${data.courseCode} yet. Submit the first question above!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }
                    } else {
                        items(
                            items = data.recentQuestions,
                            key = { it.question.id }
                        ) { item ->
                            RecentQuestionCard(
                                item = item,
                                onClick = { onNavigateToDetail(item.question.id) }
                            )
                        }
                    }
                }
            }

            previewMatch?.let { match ->
                DuplicatePreviewBottomSheet(
                    match = match,
                    onDismiss = { previewMatch = null },
                    onOpenFullThread = {
                        previewMatch = null
                        onNavigateToDetail(match.matchedQuestion.id)
                    },
                    onAskAnyway = {
                        viewModel.dismissDuplicateBanner(match.matchedQuestion.id)
                        previewMatch = null
                    }
                )
            }
        }
    }
}

@Composable
private fun CourseContextHeaderCard(
    courseCode: String,
    indexedChunksCount: Int,
    isApiKeyConfigured: Boolean
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        )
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
                color = MaterialTheme.colorScheme.primary
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$courseCode • Lecture-Grounded Q&A",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                val modeLabel = if (isApiKeyConfigured) {
                    "Live AI tutoring active"
                } else {
                    "Offline mode — connect & sign in for live AI responses"
                }
                Text(
                    text = "$indexedChunksCount study sections ready • $modeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AskQuestionComposerCard(
    data: AskQuestionData,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onPreviewDuplicate: (DuplicateMatch) -> Unit,
    onDismissDuplicate: (String) -> Unit,
    onSubmit: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Ask a Course Question",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            OutlinedTextField(
                value = data.title,
                onValueChange = onTitleChange,
                label = { Text("Question Title") },
                placeholder = { Text("e.g., Why do we drop constants in Big-O notation?") },
                singleLine = true,
                enabled = !data.isSubmitting,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = data.body,
                onValueChange = onBodyChange,
                label = { Text("Details & Context") },
                placeholder = { Text("Describe what confused you in the lecture or assignment...") },
                minLines = 3,
                maxLines = 6,
                enabled = !data.isSubmitting,
                modifier = Modifier.fillMaxWidth()
            )

            if (data.isCheckingDuplicate) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            AnimatedVisibility(
                visible = data.duplicateMatch != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                data.duplicateMatch?.let { match ->
                    DuplicateAlertBanner(
                        match = match,
                        onPreviewClick = { onPreviewDuplicate(match) },
                        onDismissClick = { onDismissDuplicate(match.matchedQuestion.id) }
                    )
                }
            }

            Button(
                onClick = onSubmit,
                enabled = !data.isSubmitting && data.title.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (data.isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Generating Lecture-Grounded Draft...")
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Submit & Get AI First-Draft")
                }
            }
        }
    }
}

@Composable
private fun DuplicateAlertBanner(
    match: DuplicateMatch,
    onPreviewClick: () -> Unit,
    onDismissClick: () -> Unit
) {
    val similarityPercent = (match.similarityScore * 100f).roundToInt().coerceIn(0, 100)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPreviewClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.TravelExplore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Similar question already answered: ${match.matchedQuestion.title} - Tap to preview",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Text(
                    text = "$similarityPercent% semantic match",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                )
            }
            IconButton(onClick = onDismissClick) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Dismiss duplicate warning",
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }
    }
}

@Composable
private fun RecentQuestionCard(
    item: QuestionListItem,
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
                    text = "${item.question.courseCode} • ${formatTimestamp(item.question.createdAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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

            item.latestAnswer?.let { answer ->
                HorizontalDivider()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = answer.content,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DuplicatePreviewBottomSheet(
    match: DuplicateMatch,
    onDismiss: () -> Unit,
    onOpenFullThread: () -> Unit,
    onAskAnyway: () -> Unit
) {
    val similarityPercent = (match.similarityScore * 100f).roundToInt().coerceIn(0, 100)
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
                text = "Similar Question Found ($similarityPercent% match)",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = match.matchedQuestion.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            if (match.matchedQuestion.body.isNotBlank()) {
                Text(
                    text = match.matchedQuestion.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()

            match.existingAnswer?.let { answer ->
                AnswerAuthenticityBadge(answer = answer)
                Text(
                    text = answer.content,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (answer.citedSources.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        answer.citedSources.forEach { source ->
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = source,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            } ?: Text(
                text = "This question is already queued for answer review.",
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onAskAnyway,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Ask Anyway")
                }
                Button(
                    onClick = onOpenFullThread,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("View Full Thread")
                }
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
