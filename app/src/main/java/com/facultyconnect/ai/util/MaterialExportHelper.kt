package com.facultyconnect.ai.util

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.facultyconnect.ai.domain.model.StruggleReport
import com.facultyconnect.ai.domain.model.StudyMaterial
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class PickedDocumentInfo(
    val uriString: String,
    val fileName: String,
    val fileExtension: String,
    val mimeType: String,
    val fileSizeLabel: String,
    val extractedText: String
)

data class DownloadResult(
    val uri: Uri,
    val displayPath: String,
    val mimeType: String
)

/**
 * Handles reading OpenDocument selections, copying comment images safely, saving
 * real binary PPTX/PDF/DOCX/TXT materials to MediaStore Downloads, posting status-bar
 * download notifications, opening files in external viewers, and sharing Struggle Reports.
 */
object MaterialExportHelper {

    private const val DOWNLOADS_CHANNEL_ID = "downloads_channel"
    private const val DOWNLOADS_CHANNEL_NAME = "Study Material Downloads"

    fun readPickedDocument(
        context: Context,
        uri: Uri,
        mimeTypeHint: String? = null,
        fileNameHint: String? = null
    ): PickedDocumentInfo {
        val resolver = context.contentResolver
        runCatching {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        var displayName = fileNameHint?.takeIf { it.isNotBlank() } ?: "Uploaded_Material.txt"
        var byteSize = -1L
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) {
                        displayName = cursor.getString(nameIdx) ?: displayName
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        byteSize = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        val mimeType = mimeTypeHint?.takeIf { it.isNotBlank() }
            ?: runCatching { resolver.getType(uri) }.getOrNull()
            ?: inferMimeType(displayName)
        val extension = inferExtension(displayName, mimeType)
        val extractedText = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                DocumentTextExtractor.extractFromStream(
                    inputStream = stream,
                    mimeType = mimeType,
                    fileName = displayName
                )
            }
        }.getOrNull().orEmpty()

        val sizeLabel = if (byteSize > 0) formatByteSize(byteSize) else "Uploaded"

        return PickedDocumentInfo(
            uriString = uri.toString(),
            fileName = displayName,
            fileExtension = extension,
            mimeType = mimeType,
            fileSizeLabel = sizeLabel,
            extractedText = extractedText
        )
    }

    fun copyCommentImageToAppStorage(context: Context, sourceUri: Uri): String {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                sourceUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val copiedFile = runCatching {
            val dir = File(context.filesDir, "comment_images").apply { mkdirs() }
            val target = File(dir, "img_${UUID.randomUUID()}.jpg")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            if (target.exists() && target.length() > 0) target.absolutePath else null
        }.getOrNull()

        return copiedFile ?: sourceUri.toString()
    }

    fun saveMaterialToDownloads(
        context: Context,
        material: StudyMaterial,
        preDownloadedBytes: ByteArray? = null
    ): Result<DownloadResult> = runCatching {
        val resolver = context.contentResolver
        val relativeFolder =
            "${Environment.DIRECTORY_DOWNLOADS}/FacultyConnectAI/${material.subjectCode}/${material.folderCategory.folderDirName}"
        val resolvedMime = material.mimeType.ifBlank { inferMimeType(material.fileName) }

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, material.fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val destinationUri = resolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            contentValues
        ) ?: error("Could not create file in $relativeFolder")

        try {
            resolver.openOutputStream(destinationUri)?.use { out ->
                if (preDownloadedBytes != null && preDownloadedBytes.isNotEmpty()) {
                    out.write(preDownloadedBytes)
                } else {
                    val sourceUri = material.localUri
                        ?.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
                        ?.let { raw -> runCatching { raw.toUri() }.getOrNull() }
                    val copiedFromSource = if (sourceUri != null) {
                        runCatching {
                            resolver.openInputStream(sourceUri)?.use { input ->
                                input.copyTo(out)
                                true
                            } ?: false
                        }.getOrDefault(false)
                    } else {
                        false
                    }

                    if (!copiedFromSource) {
                        val generatedBytes = DocumentBinaryGenerator.generateBytesForMaterial(
                            fileExtension = material.fileExtension,
                            title = material.title,
                            subtitle = "${material.subjectCode} (${material.subjectName}) • ${material.folderCategory.displayName}",
                            bodyText = material.contentBody
                        )
                        out.write(generatedBytes)
                    }
                }
            } ?: error("Unable to open output stream for download")

            val completed = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(destinationUri, completed, null, null)

            DownloadResult(
                uri = destinationUri,
                displayPath = "$relativeFolder/${material.fileName}",
                mimeType = resolvedMime
            )
        } catch (ex: Exception) {
            resolver.delete(destinationUri, null, null)
            throw ex
        }
    }

    fun postDownloadNotification(
        context: Context,
        fileName: String,
        displayPath: String,
        fileUri: Uri,
        mimeType: String
    ) {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            DOWNLOADS_CHANNEL_ID,
            DOWNLOADS_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications when study materials finish downloading"
        }
        manager.createNotificationChannel(channel)

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val notificationId = displayPath.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, DOWNLOADS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download Complete: $fileName")
            .setContentText("Saved to $displayPath")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Saved to $displayPath"))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    fun openDownloadedFile(context: Context, fileUri: Uri, mimeType: String) {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(viewIntent, "Open downloaded material").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(chooser)
        }.onFailure {
            val downloadsFallback = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(downloadsFallback) }
        }
    }

    fun shareStruggleReport(context: Context, report: StruggleReport): Boolean {
        val formatted = formatStruggleReportMarkdown(report)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${report.subjectCode} Faculty AI Struggle Report")
            putExtra(Intent.EXTRA_TEXT, formatted)
        }
        val chooser = Intent.createChooser(shareIntent, "Export / Share Struggle Report").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun formatStruggleReportMarkdown(report: StruggleReport): String {
        val timestamp = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())
            .format(Date(report.generatedAt))
        return buildString {
            appendLine("# ${report.subjectCode} — AI Struggle & Comprehension Report")
            appendLine("Generated: $timestamp")
            appendLine("Queries Analyzed: ${report.totalQueriesAnalyzed} | Most Queried Unit: ${report.mostQueriedUnit} | High-Friction Topics: ${report.highFrictionCount}")
            appendLine()
            appendLine("## Executive Summary")
            appendLine(report.executiveSummary)
            appendLine()
            appendLine("## Top Struggling Topics & Units")
            report.strugglingTopics.forEachIndexed { idx, topic ->
                appendLine("${idx + 1}. **${topic.topicOrUnit}** [${topic.severity.label}] — ${topic.queryCount} queries (avg match ${(topic.averageConfidence * 100).toInt()}%)")
                topic.sampleQuestions.forEach { sample ->
                    appendLine("   - \"$sample\"")
                }
            }
            appendLine()
            appendLine("## Common Student Misconceptions")
            report.commonMisconceptions.forEach { item ->
                appendLine("- $item")
            }
            appendLine()
            appendLine("## Recommended Faculty Actions")
            report.recommendedActions.forEach { action ->
                appendLine("- $action")
            }
        }.trim()
    }

    fun inferExtension(fileName: String, mimeType: String = ""): String {
        val fromName = fileName.substringAfterLast('.', "").uppercase()
        if (fromName in setOf("PPTX", "PPT", "PDF", "DOCX", "DOC", "TXT", "MD")) {
            return when (fromName) {
                "PPT" -> "PPTX"
                "DOC" -> "DOCX"
                else -> fromName
            }
        }
        return when {
            mimeType.contains("presentation", ignoreCase = true) -> "PPTX"
            mimeType.contains("pdf", ignoreCase = true) -> "PDF"
            mimeType.contains("wordprocessingml", ignoreCase = true) ||
                mimeType.contains("msword", ignoreCase = true) -> "DOCX"
            else -> "TXT"
        }
    }

    fun inferMimeType(fileName: String): String {
        return when {
            fileName.endsWith(".pptx", ignoreCase = true) ->
                "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            fileName.endsWith(".ppt", ignoreCase = true) -> "application/vnd.ms-powerpoint"
            fileName.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
            fileName.endsWith(".docx", ignoreCase = true) ->
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            fileName.endsWith(".doc", ignoreCase = true) -> "application/msword"
            else -> "text/plain"
        }
    }

    fun formatByteSize(bytes: Long): String {
        return when {
            bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576f)
            bytes >= 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
            else -> "$bytes B"
        }
    }
}
