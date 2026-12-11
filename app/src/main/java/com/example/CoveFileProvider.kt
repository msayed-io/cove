package com.example

import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.util.Locale

/**
 * FileProvider subclass that guarantees accurate concrete MIME types (such as audio/mp4 for .m4a
 * and video/mp4 for .mp4 regardless of OEM/Android MimeTypeMap gaps or uppercase extensions).
 */
class CoveFileProvider : FileProvider() {

    override fun getType(uri: Uri): String? {
        val ext = uri.lastPathSegment
            ?.substringAfterLast('.', "")
            ?.lowercase(Locale.US)
            ?.takeIf { it.isNotBlank() }
        if (ext != null) {
            mimeTypeFromExtension(ext)?.let { return it }
        }
        return super.getType(uri)
    }

    companion object {
        private val CONCRETE_EXTENSION_MIME_TYPES = mapOf(
            // Video
            "mp4" to "video/mp4",
            "m4v" to "video/mp4",
            "mov" to "video/quicktime",
            "mkv" to "video/x-matroska",
            "webm" to "video/webm",
            "3gp" to "video/3gpp",
            "ts" to "video/mp2t",
            "avi" to "video/x-msvideo",
            // Audio
            "m4a" to "audio/mp4",
            "aac" to "audio/aac",
            "mp3" to "audio/mpeg",
            "ogg" to "audio/ogg",
            "opus" to "audio/ogg",
            "wav" to "audio/wav",
            "flac" to "audio/flac",
            // Image
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "webp" to "image/webp",
            "gif" to "image/gif",
            "bmp" to "image/bmp",
            "heic" to "image/heif",
            "heif" to "image/heif",
            "avif" to "image/avif"
        )

        fun mimeTypeFromExtension(extension: String): String? {
            val clean = extension.trim().lowercase(Locale.US)
            if (clean.isBlank()) return null
            CONCRETE_EXTENSION_MIME_TYPES[clean]?.let { return it }
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(clean)
        }
    }
}
