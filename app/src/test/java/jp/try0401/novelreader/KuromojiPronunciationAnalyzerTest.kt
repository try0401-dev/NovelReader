package jp.try0401.novelreader

import org.junit.Assert.assertTrue
import org.junit.Test

class KuromojiPronunciationAnalyzerTest {
    @Test
    fun extractsReadingsForKanjiTokens() {
        val results = KuromojiPronunciationAnalyzer.analyze("今日は図書館で小説を読んだ。")
        assertTrue(results.any { it.word == "図書館" && it.reading == "としょかん" })
        assertTrue(results.any { it.word == "小説" && it.reading == "しょうせつ" })
    }

    @Test
    fun returnedOffsetsPointToOriginalSurfaceText() {
        val source = "静かな図書館を訪れた。"
        val results = KuromojiPronunciationAnalyzer.analyze(source)
        assertTrue(results.isNotEmpty())
        results.forEach {
            assertTrue(it.start >= 0)
            assertTrue(it.end <= source.length)
            assertTrue(source.substring(it.start, it.end) == it.word)
        }
    }

    @Test
    fun emptyTextReturnsNoAnnotations() {
        assertTrue(KuromojiPronunciationAnalyzer.analyze("").isEmpty())
    }
}
