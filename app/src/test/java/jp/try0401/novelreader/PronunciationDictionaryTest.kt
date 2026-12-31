package jp.try0401.novelreader

import org.junit.Assert.assertEquals
import org.junit.Test

class PronunciationDictionaryTest {
    @Test
    fun legacyEntriesDecodeAsCommonRules() {
        val entries = PronunciationDictionary.decode(
            """[{"word":"主に","reading":"おもに"}]"""
        )
        assertEquals(listOf(PronunciationRule("主に", "おもに", null)), entries)
    }

    @Test
    fun workSpecificRuleOverridesCommonRule() {
        val entries = listOf(
            PronunciationRule("主に", "おもに"),
            PronunciationRule("主に", "ぬしに", "work-1")
        )
        assertEquals("ぬしに進む", PronunciationDictionary.apply("主に進む", entries, "work-1"))
        assertEquals("おもに進む", PronunciationDictionary.apply("主に進む", entries, "work-2"))
    }

    @Test
    fun longerWordsAreMatchedBeforeShorterWords() {
        val entries = listOf(
            PronunciationRule("主", "ぬし"),
            PronunciationRule("主に", "おもに")
        )
        assertEquals("おもに", PronunciationDictionary.apply("主に", entries, null))
    }

    @Test
    fun replacementDoesNotReprocessInsertedReading() {
        val entries = listOf(
            PronunciationRule("甲", "乙"),
            PronunciationRule("乙", "丙")
        )
        assertEquals("乙", PronunciationDictionary.apply("甲", entries, null))
    }

    @Test
    fun encodeDecodeKeepsWorkScope() {
        val original = listOf(
            PronunciationRule("主に", "おもに"),
            PronunciationRule("主に", "ぬしに", "work-1")
        )
        assertEquals(original, PronunciationDictionary.decode(PronunciationDictionary.encode(original)))
    }
}
