package jp.try0401.novelreader

import com.atilika.kuromoji.ipadic.Tokenizer

data class InferredRuby(val word: String, val reading: String, val start: Int, val end: Int)

object KuromojiPronunciationAnalyzer {
    private val lock = Any()

    fun analyze(source: String): List<InferredRuby> = synchronized(lock) {
        if (source.isEmpty()) return@synchronized emptyList()
        val tokenizer = Tokenizer.Builder().build()
        val results = mutableListOf<InferredRuby>()
        var paragraphStart = 0

        while (paragraphStart < source.length) {
            val newline = source.indexOf('\n', paragraphStart)
            val paragraphEnd = if (newline >= 0) newline else source.length
            val paragraph = source.substring(paragraphStart, paragraphEnd)
            var localStart = 0

            while (localStart < paragraph.length) {
                val localEnd = minOf(localStart + MAX_CHUNK_LENGTH, paragraph.length)
                val chunk = paragraph.substring(localStart, localEnd)
                var searchFrom = 0
                for (token in tokenizer.tokenize(chunk)) {
                    val surface = token.surface
                    if (surface.isNullOrEmpty()) continue
                    val features = token.allFeaturesArray
                    val readingKatakana = features.getOrNull(7).orEmpty()
                    if (readingKatakana.isBlank() || readingKatakana == "*" ||
                        !KANJI_REGEX.containsMatchIn(surface)) continue

                    val tokenPosition = token.position
                    val relativeStart = if (tokenPosition >= 0 &&
                        tokenPosition + surface.length <= chunk.length &&
                        chunk.regionMatches(tokenPosition, surface, 0, surface.length)) {
                        tokenPosition
                    } else {
                        chunk.indexOf(surface, searchFrom).takeIf { it >= 0 } ?: continue
                    }
                    val relativeEnd = relativeStart + surface.length
                    searchFrom = relativeEnd
                    val reading = toHiragana(readingKatakana)
                    if (reading.isBlank() || reading == surface) continue
                    results.add(InferredRuby(
                        surface,
                        reading,
                        paragraphStart + localStart + relativeStart,
                        paragraphStart + localStart + relativeEnd
                    ))
                }
                localStart = localEnd
            }
            paragraphStart = if (newline >= 0) newline + 1 else source.length
        }
        results.distinctBy { it.start.toString() + ":" + it.end + ":" + it.reading }
    }

    private fun toHiragana(value: String): String = buildString(value.length) {
        value.forEach { char ->
            append(if (char in '\u30A1'..'\u30F6') (char.code - 0x60).toChar() else char)
        }
    }

    private val KANJI_REGEX = Regex("[\\u4E00-\\u9FFF々〆ヵヶ]")
    private const val MAX_CHUNK_LENGTH = 1500
}
