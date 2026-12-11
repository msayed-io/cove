package com.example.status

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File

/**
 * Result of probing local storage and persisted SAF grants for WhatsApp's `.Statuses` folder.
 */
sealed interface StatusSource {
    data class Direct(val dirs: List<File>) : StatusSource
    data class Saf(val treeUri: Uri, val statusDocumentId: String) : StatusSource
    data class NeedsAccess(val reason: AccessReason) : StatusSource
    object Empty : StatusSource
}

enum class AccessReason {
    PERMISSION_REQUIRED,
    ANDROID_10_FALLBACK,
    FOLDER_UNAVAILABLE
}

data class StatusFileCandidate(
    val fileName: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val isVideo: Boolean,
    val file: File? = null,
    val documentUri: Uri? = null
)

/**
 * Discovers WhatsApp status folders across legacy and Scoped Storage paths without assuming
 * a single device layout, and validates persisted SAF tree permissions.
 */
object WhatsAppStatusLocator {

    private const val PREFS_NAME = "cove_whatsapp_status_prefs"
    private const val KEY_SAF_TREE_URI = "saf_tree_uri"
    private const val KEY_SAF_STATUS_DOC_ID = "saf_status_doc_id"

    const val WRITE_SETTLE_WINDOW_MS = 3_000L
    private const val SAF_MAX_DEPTH = 4
    private const val SAF_MAX_DIRS_VISITED = 40

    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif")
    val VIDEO_EXTENSIONS = setOf("mp4", "3gp", "mkv")

    private const val RELATIVE_MEDIA_PATH = "Android/media/com.whatsapp/WhatsApp/Media/.Statuses"
    private const val RELATIVE_LEGACY_PATH = "WhatsApp/Media/.Statuses"

    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    fun candidateStatusDirs(
        storageRoot: File = Environment.getExternalStorageDirectory()
    ): List<File> = listOf(
        File(storageRoot, RELATIVE_MEDIA_PATH),
        File(storageRoot, RELATIVE_LEGACY_PATH)
    )

    /**
     * Best initial document URI hint for `ACTION_OPEN_DOCUMENT_TREE` so the system picker
     * opens directly at or near WhatsApp's `.Statuses` directory.
     */
    fun buildInitialPickerUri(
        storageRoot: File = Environment.getExternalStorageDirectory()
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val mediaParent = File(storageRoot, "Android/media/com.whatsapp")
        val legacyParent = File(storageRoot, "WhatsApp")
        val docId = when {
            mediaParent.exists() || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                "primary:$RELATIVE_MEDIA_PATH"
            legacyParent.exists() ->
                "primary:$RELATIVE_LEGACY_PATH"
            else ->
                "primary:$RELATIVE_MEDIA_PATH"
        }
        return runCatching {
            DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, docId)
        }.getOrNull()
    }

    /**
     * Resolves the active status source using the crucial `dir.list() != null` check,
     * falling back to a validated persisted SAF tree URI or an access prompt.
     */
    fun locate(
        context: Context,
        hasStoragePermission: Boolean,
        storageRoot: File = Environment.getExternalStorageDirectory(),
        sdkInt: Int = Build.VERSION.SDK_INT
    ): StatusSource {
        val candidates = candidateStatusDirs(storageRoot)
        val readableDirs = findReadableDirectDirs(candidates)
        if (readableDirs.isNotEmpty()) {
            return StatusSource.Direct(readableDirs)
        }

        val savedSaf = getValidSavedSafSource(context)
        if (savedSaf != null) {
            return savedSaf
        }

        val anyCandidateExists = candidates.any { runCatching { it.exists() }.getOrDefault(false) }
        return resolveFallbackSource(
            hasStoragePermission = hasStoragePermission,
            anyCandidateExists = anyCandidateExists,
            sdkInt = sdkInt
        )
    }

    /**
     * Crucial check: `dir.list() != null`. `exists()` and `canRead()` can return misleading
     * results under Scoped Storage.
     */
    internal fun findReadableDirectDirs(candidateDirs: List<File>): List<File> {
        return candidateDirs.filter { dir ->
            runCatching {
                dir.isDirectory && dir.list() != null
            }.getOrDefault(false)
        }
    }

    internal fun resolveFallbackSource(
        hasStoragePermission: Boolean,
        anyCandidateExists: Boolean,
        sdkInt: Int
    ): StatusSource {
        if (!hasStoragePermission) {
            return StatusSource.NeedsAccess(AccessReason.PERMISSION_REQUIRED)
        }
        if (sdkInt <= Build.VERSION_CODES.Q) {
            // On Android 10 (targetSdk 35) requestLegacyExternalStorage may be ignored by the OS.
            return StatusSource.NeedsAccess(AccessReason.ANDROID_10_FALLBACK)
        }
        return if (!anyCandidateExists) {
            StatusSource.Empty
        } else {
            StatusSource.NeedsAccess(AccessReason.FOLDER_UNAVAILABLE)
        }
    }

    fun isSupportedMediaFileName(name: String): Boolean {
        if (name.isBlank() || name.startsWith(".") || name.equals(".nomedia", ignoreCase = true)) {
            return false
        }
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in IMAGE_EXTENSIONS || ext in VIDEO_EXTENSIONS
    }

    fun isVideoFileName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in VIDEO_EXTENSIONS
    }

    /**
     * Filters out `.nomedia`, hidden files, zero-byte files, unsupported extensions, and files
     * actively being written (size changed recently or modified within [settleWindowMs] without
     * matching a stable prior observation). Merges multiple sources, deduplicates by filename,
     * and sorts newest first.
     */
    fun filterAndMergeCandidates(
        candidates: List<StatusFileCandidate>,
        nowMs: Long,
        previousSizes: Map<String, Long> = emptyMap(),
        settleWindowMs: Long = WRITE_SETTLE_WINDOW_MS
    ): List<StatusFileCandidate> {
        val mergedByName = LinkedHashMap<String, StatusFileCandidate>()

        for (candidate in candidates) {
            if (!isSupportedMediaFileName(candidate.fileName)) continue
            if (candidate.sizeBytes <= 0L) continue

            val recentlyModified = candidate.lastModified > 0L && (nowMs - candidate.lastModified) in 0L until settleWindowMs
            val priorSize = previousSizes[candidate.fileName]
            if (priorSize != null && priorSize != candidate.sizeBytes) {
                // File size changed since previous probe -> still being written by WhatsApp.
                continue
            }
            if (recentlyModified && priorSize == null) {
                // Brand new file modified within last few seconds -> wait one cycle to confirm size settled.
                continue
            }

            val existing = mergedByName[candidate.fileName]
            if (existing == null || candidate.lastModified > existing.lastModified) {
                mergedByName[candidate.fileName] = candidate
            }
        }

        return mergedByName.values.sortedByDescending { it.lastModified }
    }

    fun listDirectCandidates(
        dirs: List<File>,
        nowMs: Long = System.currentTimeMillis(),
        previousSizes: Map<String, Long> = emptyMap()
    ): Pair<List<StatusFileCandidate>, Map<String, Long>> {
        val raw = mutableListOf<StatusFileCandidate>()
        val observedSizes = LinkedHashMap<String, Long>()

        for (dir in dirs) {
            val files = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (file in files) {
                val isRegular = runCatching { file.isFile }.getOrDefault(false)
                if (!isRegular) continue
                val name = file.name
                if (!isSupportedMediaFileName(name)) continue
                val size = runCatching { file.length() }.getOrDefault(0L)
                val modified = runCatching { file.lastModified() }.getOrDefault(0L)
                if (size > 0L) {
                    observedSizes[name] = size
                }
                raw.add(
                    StatusFileCandidate(
                        fileName = name,
                        sizeBytes = size,
                        lastModified = modified,
                        isVideo = isVideoFileName(name),
                        file = file
                    )
                )
            }
        }

        return filterAndMergeCandidates(raw, nowMs, previousSizes) to observedSizes
    }

    fun listSafCandidates(
        context: Context,
        treeUri: Uri,
        statusDocumentId: String,
        nowMs: Long = System.currentTimeMillis(),
        previousSizes: Map<String, Long> = emptyMap()
    ): Pair<List<StatusFileCandidate>, Map<String, Long>> {
        val raw = mutableListOf<StatusFileCandidate>()
        val observedSizes = LinkedHashMap<String, Long>()

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, statusDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) else continue
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (!isSupportedMediaFileName(name)) continue

                    val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                    val modified = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
                    if (size > 0L) {
                        observedSizes[name] = size
                    }
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    raw.add(
                        StatusFileCandidate(
                            fileName = name,
                            sizeBytes = size,
                            lastModified = modified,
                            isVideo = isVideoFileName(name),
                            documentUri = docUri
                        )
                    )
                }
            }
        }

        return filterAndMergeCandidates(raw, nowMs, previousSizes) to observedSizes
    }

    /**
     * Validates a user-chosen SAF tree URI: it must be `.Statuses` itself or contain `.Statuses`
     * within a bounded search depth. Persists the URI permission and returns the resolved [StatusSource.Saf].
     */
    fun acceptAndPersistSafTree(context: Context, treeUri: Uri): StatusSource.Saf? {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val statusDocId = findStatusesDocumentId(context, treeUri) ?: return null
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAF_TREE_URI, treeUri.toString())
            .putString(KEY_SAF_STATUS_DOC_ID, statusDocId)
            .apply()

        return StatusSource.Saf(treeUri, statusDocId)
    }

    fun clearSavedSaf(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_SAF_TREE_URI)
            .remove(KEY_SAF_STATUS_DOC_ID)
            .apply()
    }

    private fun getValidSavedSafSource(context: Context): StatusSource.Saf? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uriString = prefs.getString(KEY_SAF_TREE_URI, null) ?: return null
        val treeUri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null

        val hasPersistedGrant = runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == treeUri && perm.isReadPermission
            }
        }.getOrDefault(false)

        if (!hasPersistedGrant) {
            clearSavedSaf(context)
            return null
        }

        val docId = prefs.getString(KEY_SAF_STATUS_DOC_ID, null)
            ?.takeIf { isSafDocumentReadable(context, treeUri, it) }
            ?: findStatusesDocumentId(context, treeUri)

        if (docId == null || !isSafDocumentReadable(context, treeUri, docId)) {
            clearSavedSaf(context)
            return null
        }

        return StatusSource.Saf(treeUri, docId)
    }

    private fun isSafDocumentReadable(context: Context, treeUri: Uri, documentId: String): Boolean {
        return runCatching {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null
            )?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun findStatusesDocumentId(context: Context, treeUri: Uri): String? {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        if (rootDocId.endsWith("/.Statuses") || rootDocId.endsWith(":.Statuses") || rootDocId == ".Statuses") {
            return if (isSafDocumentReadable(context, treeUri, rootDocId)) rootDocId else null
        }

        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootDocId to 0)
        var visitedDirs = 0

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        while (queue.isNotEmpty() && visitedDirs < SAF_MAX_DIRS_VISITED) {
            val (currentDocId, depth) = queue.removeFirst()
            visitedDirs++

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
            val subDirs = mutableListOf<String>()

            val queryOk = runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                    while (cursor.moveToNext()) {
                        val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol) else continue
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (name == ".Statuses") {
                                return docId
                            }
                            if (depth + 1 < SAF_MAX_DEPTH) {
                                subDirs.add(docId)
                            }
                        }
                    }
                    true
                } ?: false
            }.getOrDefault(false)

            if (queryOk && depth + 1 < SAF_MAX_DEPTH) {
                // Prioritize WhatsApp/Media folders during traversal.
                subDirs.sortByDescending {
                    it.contains("WhatsApp", ignoreCase = true) ||
                        it.contains("com.whatsapp", ignoreCase = true) ||
                        it.contains("Media", ignoreCase = true)
                }
                for (sub in subDirs) {
                    queue.add(sub to depth + 1)
                }
            }
        }
        return null
    }
}
