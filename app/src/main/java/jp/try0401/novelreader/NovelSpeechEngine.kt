package jp.try0401.novelreader

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * 音声合成エンジンの差し替え点。
 * MainActivity は Android の TextToSpeech 実装に直接依存せず、
 * この契約を満たすエンジンを利用する。
 */
interface NovelSpeechEngine {
    val isSpeaking: Boolean

    fun setLanguage(locale: Locale): Int
    fun setSpeechRate(rate: Float)
    fun setOnUtteranceProgressListener(listener: UtteranceProgressListener)
    fun speak(text: String, queueMode: Int, params: Bundle?, utteranceId: String): Int
    fun stop()
    fun shutdown()
}

/** 現行の Android 標準 TextToSpeech エンジン用アダプター。 */
class AndroidTextToSpeechEngine(
    private val delegate: TextToSpeech
) : NovelSpeechEngine {
    override val isSpeaking: Boolean
        get() = delegate.isSpeaking

    override fun setLanguage(locale: Locale): Int =
        delegate.setLanguage(locale)

    override fun setSpeechRate(rate: Float) {
        delegate.setSpeechRate(rate)
    }

    override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener) {
        delegate.setOnUtteranceProgressListener(listener)
    }

    override fun speak(
        text: String,
        queueMode: Int,
        params: Bundle?,
        utteranceId: String
    ): Int = delegate.speak(text, queueMode, params, utteranceId)

    override fun stop() {
        delegate.stop()
    }

    override fun shutdown() {
        delegate.shutdown()
    }
}
