package jp.try0401.novelreader

import org.junit.Assert.assertEquals
import org.junit.Test

class NovelTextDocumentTest {
    @Test
    fun keepsDisplayedOriginalSeparateFromSpeechText() {
        val document = NovelTextDocument.from("漢字《かんじ》", "かんじ")
        assertEquals("漢字《かんじ》", document.displayText)
        assertEquals("かんじ", document.speechText)
    }

    @Test
    fun fallsBackToDisplayedTextWhenSpeechTextIsBlank() {
        val document = NovelTextDocument.from("本文", "  ")
        assertEquals("本文", document.displayText)
        assertEquals("本文", document.speechText)
    }

    @Test
    fun usesDisplayedTextWhenSpeechTextIsMissing() {
        val document = NovelTextDocument.from("本文", null)
        assertEquals("本文", document.speechText)
    }
}
