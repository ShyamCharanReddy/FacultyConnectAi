package com.facultyconnect.ai.ui.faculty

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.facultyconnect.ai.ui.common.AnswerAuthenticityBadge
import com.facultyconnect.ai.ui.common.ErrorStateView
import com.facultyconnect.ai.ui.common.ExpandableLectureContextCard
import com.facultyconnect.ai.ui.common.LoadingStateView
import com.facultyconnect.ai.ui.common.QuestionStatusBadge
import com.facultyconnect.ai.ui.common.UiState
import com.facultyconnect.ai.ui.theme.SuccessGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReplyReviewScreen(
    snackbarHostState: SnackbarHostState,
    onApprovedNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReplyReviewViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showRefineSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ReplyReviewEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is ReplyReviewEvent.ApprovedAndNotified -> onApprovedNavigateBack()
            }
        }
    }

    when (val state = uiState) {
        is UiState.Loading -> LoadingStateView(message = "Loading reply editor...")
        is UiState.Error -> ErrorStateView(
            message = state.message,
            onRetry = if (state.retryable) viewModel::loadCitedLectures else null
        )
        is UiState.Success -> {
            val data = state.data
            Box(modifier = modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${data.question.courseCode} • ${data.question.authorName}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    QuestionStatusBadge(status = data.question.status)
                                }
                                Text(
                                    text = data.question.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (data.question.body.isNotBlank()) {
                                    Text(
                                        text = data.question.body,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }

                    item {
                        ExpandableLectureContextCard(
                            title = "Cited Lecture Materials (${data.citedChunks.size})",
                            chunks = data.citedChunks,
                            emptyMessage = "No lecture materials matched this query."
                        )
                    }

                    item {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                data.primaryAnswer?.let { answer ->
                                    AnswerAuthenticityBadge(answer = answer)
                                }

                                if (data.isRefining) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }

                                OutlinedTextField(
                                    value = data.draftText,
                                    onValueChange = viewModel::onDraftChanged,
                                    label = { Text("Faculty Reply Draft (Editable)") },
                                    placeholder = { Text("Edit the Gemini draft or tap Refine with AI...") },
                                    minLines = 6,
                                    maxLines = 14,
                                    enabled = !data.isRefining && !data.isApproving,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                FilledTonalButton(
                                    onClick = { showRefineSheet = true },
                                    enabled = !data.isRefining && !data.isApproving,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Refine with AI")
                                }

                                Button(
                                    onClick = { viewModel.oneClickApprove() },
                                    enabled = !data.isApproving && !data.isRefining && data.draftText.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SuccessGreen,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (data.isApproving) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = Color.White
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Approving...")
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("One-Click Approve")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (showRefineSheet) {
                RefineWithAiSheet(
                    onDismiss = { showRefineSheet = false },
                    onSelectPrompt = { prompt ->
                        showRefineSheet = false
                        viewModel.refineWithAi(prompt)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RefineWithAiSheet(
    onDismiss: () -> Unit,
    onSelectPrompt: (String) -> Unit
) {
    var customInstruction by rememberSaveable { mutableStateOf("") }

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
                text = "Refine Reply with Gemini AI",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Choose a quick action or enter a custom instruction:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            ReplyReviewViewModel.QUICK_REFINE_PROMPTS.forEach { quickPrompt ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectPrompt(quickPrompt) },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = quickPrompt,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            OutlinedTextField(
                value = customInstruction,
                onValueChange = { customInstruction = it },
                label = { Text("Custom refinement instruction") },
                placeholder = { Text("e.g., Add a concrete Big-O numeric example") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { onSelectPrompt(customInstruction) },
                enabled = customInstruction.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Apply Custom Refinement")
            }
        }
    }
}
