package jp.try0401.novelreader

/**
 * 画面表示用の原文と、読み上げ処理用の文章を分離して保持する。
 * 読み上げ用の変換を適用しても、表示用の原文は変更しない。
 */
data class NovelTextDocument(
    val displayText: String,
    val speechText: String
) {
    companion object {
        /** 読み上げ用テキストが空または未指定なら、表示用テキストを使用する。 */
        fun from(displayText: String, speechText: String?): NovelTextDocument {
            return NovelTextDocument(
                displayText = displayText,
                speechText = speechText?.takeIf { it.isNotBlank() } ?: displayText
            )
        }
    }
}
