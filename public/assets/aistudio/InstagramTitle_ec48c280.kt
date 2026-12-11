package com.example.data

/**
 * Naming rules for Instagram downloads: the post caption becomes the title.
 *
 * Instagram and Threads (both Meta) — every other platform keeps its previous naming.
 * Pure Kotlin (no Android types) so it can be unit tested.
 */
internal object InstagramTitle {

    /**
     * The title travels inside WorkManager input data, which is capped at 10 KB for the whole
     * payload (title + CDN URLs + paths). 4000 bytes still holds about 2000 Arabic characters.
     */
    private const val MAX_TITLE_BYTES = 4000

    /**
     * A file name may not exceed 255 bytes. "Media_<millis>_", ".thumb.jpg" and yt-dlp's
     * temporary suffixes share that budget with the caption.
     */
    private const val MAX_FILE_STEM_BYTES = 150

    private const val FALLBACK_FILE_STEM = "انستجرام"
    private const val THREADS_FALLBACK_FILE_STEM = "ثريدز"

    private val whitespaceAndControls = Regex("""[\p{Cc}\p{Z}]+""")
    private val emojiLeftovers = Regex("""[\u20D0-\u20FF\uFE00-\uFE0F]""")
    private val unsafeInFileName = Regex("""[^\p{L}\p{M}\p{Nd}_ \u0600-\u06FF]""")
    private val itemNumber = Regex(""" \(\d{1,2}\)$""")

    private fun hostOf(url: String): String = url.substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .substringBefore(':')
        .lowercase()

    fun isInstagramSource(url: String): Boolean {
        val host = hostOf(url)
        return host == "instagram.com" || host.endsWith(".instagram.com")
    }

    fun isThreadsSource(url: String): Boolean {
        val host = hostOf(url)
        return host == "threads.net" || host.endsWith(".threads.net") ||
            host == "threads.com" || host.endsWith(".threads.com")
    }

    /** Posts whose title is the author's caption and whose files are named after it. */
    fun isCaptionNamedSource(url: String): Boolean = isInstagramSource(url) || isThreadsSource(url)

    /** The caption as a single line, or null when the post has none. */
    fun fromCaption(caption: String?): String? {
        val line = caption?.replace(whitespaceAndControls, " ")?.trim()
        if (line.isNullOrEmpty()) return null
        val fitted = fit(line, MAX_TITLE_BYTES)
        return if (fitted.length == line.length) line else "$fitted…"
    }

    /** Title of one item of a carousel. */
    fun numbered(title: String, number: Int): String = "$title ($number)"

    /** File-name part derived from a title. A carousel number survives truncation. */
    fun fileStem(title: String, sourceUrl: String = ""): String {
        val fallback = if (isThreadsSource(sourceUrl)) THREADS_FALLBACK_FILE_STEM else FALLBACK_FILE_STEM
        val number = itemNumber.find(title)?.value.orEmpty()
        val safe = title.dropLast(number.length)
            .replace(whitespaceAndControls, " ")
            .replace(emojiLeftovers, "")
            .replace(unsafeInFileName, "")
            .replace(whitespaceAndControls, " ")
            .trim()
        return fit(safe, MAX_FILE_STEM_BYTES - number.length).ifEmpty { fallback } + number
    }

    /**
     * Longest prefix of [text] within [maxBytes] that never splits a character and prefers a
     * word boundary. Sizes are those of modified UTF-8 (what WorkManager stores), which is
     * also an upper bound for the UTF-8 used by the file system.
     */
    fun fit(text: String, maxBytes: Int): String {
        var bytes = 0
        var end = 0
        while (end < text.length) {
            val codePoint = text.codePointAt(end)
            bytes += when {
                codePoint < 0x80 -> 1
                codePoint < 0x800 -> 2
                codePoint < 0x10000 -> 3
                else -> 6
            }
            if (bytes > maxBytes) break
            end += Character.charCount(codePoint)
        }
        if (end == text.length) return text

        val cut = text.substring(0, end)
        val lastSpace = cut.lastIndexOf(' ')
        val endsOnWord = text[end] == ' '
        // Back up to the previous word only if that keeps more than half of the budget.
        return (if (!endsOnWord && lastSpace > cut.length / 2) cut.substring(0, lastSpace) else cut).trimEnd()
    }
}
