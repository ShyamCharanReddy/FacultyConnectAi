package com.facultyconnect.ai.ui.common

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.core.net.toUri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.FolderComment
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.util.MaterialExportHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val QUICK_REACTION_EMOJIS = listOf("👍", "🔥", "❓", "💡", "✅", "🙏")

@Composable
fun FolderCommentsSection(
    subjectCode: String,
    selectedFolder: FolderCategory?,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    viewModel: FolderCommentsViewModel = hiltViewModel()
) {
    if (subjectCode.isBlank()) return
    val folderKey = selectedFolder?.name ?: "ALL"
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var messageText by rememberSaveable { mutableStateOf("") }
    var attachedImagePath by rememberSaveable { mutableStateOf<String?>(null) }
    var zoomImageLocation by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(subjectCode, folderKey) {
        viewModel.setScope(subjectCode, folderKey)
    }

    LaunchedEffect(Unit) {
        viewModel.errors.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                attachedImagePath = withContext(Dispatchers.IO) {
                    MaterialExportHelper.copyCommentImageToAppStorage(context, uri)
                }
            }
        }
    }

    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Forum,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                val scopeTitle = selectedFolder?.displayName ?: "All Folders"
                Text(
                    text = "Discussion ($subjectCode • $scopeTitle)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(QUICK_REACTION_EMOJIS) { emoji ->
                    Surface(
                        modifier = Modifier.clickable {
                            messageText = if (messageText.isEmpty()) emoji else "$messageText$emoji"
                        },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = emoji,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            attachedImagePath?.let { path ->
                Box(modifier = Modifier.fillMaxWidth()) {
                    CommentBitmapImage(
                        location = path,
                        contentDescription = "Attachment preview",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop
                    )
                    IconButton(
                        onClick = { attachedImagePath = null },
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove image",
                                modifier = Modifier.padding(4.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = {
                        pickImageLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !uiState.isPosting
                ) {
                    Icon(
                        imageVector = Icons.Default.Image,
                        contentDescription = "Attach image",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedTextField(
                    value = messageText,
                    onValueChange = { messageText = it },
                    placeholder = { Text("Add a comment, question, or emoji...") },
                    maxLines = 3,
                    enabled = !uiState.isPosting,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = {
                        viewModel.postComment(messageText, attachedImagePath) {
                            messageText = ""
                            attachedImagePath = null
                        }
                    },
                    enabled = !uiState.isPosting &&
                        (messageText.isNotBlank() || attachedImagePath != null)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Post comment",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            HorizontalDivider()

            if (uiState.comments.isEmpty()) {
                Text(
                    text = "No comments in this folder yet. Start the discussion!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uiState.comments.forEach { comment ->
                        val canDelete = uiState.currentUser?.role == UserRole.FACULTY ||
                            uiState.currentUser?.fullName == comment.authorName
                        FolderCommentItemCard(
                            comment = comment,
                            canDelete = canDelete,
                            onDeleteClick = { viewModel.deleteComment(comment.id) },
                            onImageClick = { uri -> zoomImageLocation = uri }
                        )
                    }
                }
            }
        }
    }

    zoomImageLocation?.let { imgPath ->
        FullScreenImageDialog(
            location = imgPath,
            onDismiss = { zoomImageLocation = null }
        )
    }
}

@Composable
private fun FolderCommentItemCard(
    comment: FolderComment,
    canDelete: Boolean,
    onDeleteClick: () -> Unit,
    onImageClick: (String) -> Unit
) {
    val roleBg = if (comment.authorRole == UserRole.FACULTY) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val roleFg = if (comment.authorRole == UserRole.FACULTY) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = comment.authorName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(shape = RoundedCornerShape(50), color = roleBg) {
                        Text(
                            text = comment.authorRole.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = roleFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatTimestamp(comment.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (canDelete) {
                        IconButton(
                            onClick = onDeleteClick,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete comment",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            if (comment.messageText.isNotBlank()) {
                Text(
                    text = comment.messageText,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            comment.imageUri?.let { uriStr ->
                CommentBitmapImage(
                    location = uriStr,
                    contentDescription = "Attached comment image",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onImageClick(uriStr) },
                    contentScale = ContentScale.Crop
                )
            }
        }
    }
}

@Composable
private fun CommentBitmapImage(
    location: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit
) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = location) {
        value = withContext(Dispatchers.IO) {
            decodeSampledBitmap(context, location, maxDimensionPx = 1080)?.asImageBitmap()
        }
    }

    bitmap?.let { img ->
        Image(
            bitmap = img,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale
        )
    }
}

private fun decodeSampledBitmap(
    context: android.content.Context,
    location: String,
    maxDimensionPx: Int
): android.graphics.Bitmap? {
    return runCatching {
        val file = File(location)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        } else {
            context.contentResolver.openInputStream(location.toUri())?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
        }
        val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (maxSide / sampleSize > maxDimensionPx) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } else {
            context.contentResolver.openInputStream(location.toUri())?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }
    }.getOrNull()
}

@Composable
private fun FullScreenImageDialog(
    location: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.92f)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                CommentBitmapImage(
                    location = location,
                    contentDescription = "Zoomed comment image",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentScale = ContentScale.Fit
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(16.dp)
                ) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Close", color = Color.White)
                }
            }
        }
    }
}
