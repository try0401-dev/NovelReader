package jp.try0401.novelreader

import org.json.JSONArray
import org.json.JSONObject

/** 読み辞書の1規則。workId が null の規則は共通辞書として扱う。 */
data class PronunciationRule(
    val word: String,
    val reading: String,
    val workId: String? = null
)

/**
 * 共通辞書と作品別辞書の読み込み・適用を担当する。
 * 旧形式（word / reading のみ）の保存データは共通辞書として読み込む。
 */
object PronunciationDictionary {
    fun decode(json: String?): List<PronunciationRule> {
        val array = try {
            JSONArray(json ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val word = item.optString("word").trim()
            val reading = item.optString("reading").trim()
            if (word.isBlank() || reading.isBlank()) return@mapNotNull null
            PronunciationRule(
                word = word,
                reading = reading,
                workId = item.optString("workId").takeIf { it.isNotBlank() && it != "null" }
            )
        }
    }

    fun encode(entries: List<PronunciationRule>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            if (entry.word.isNotBlank() && entry.reading.isNotBlank()) {
                array.put(JSONObject().apply {
                    put("word", entry.word)
                    put("reading", entry.reading)
                    if (entry.workId == null) put("workId", JSONObject.NULL)
                    else put("workId", entry.workId)
                })
            }
        }
        return array.toString()
    }

    /**
     * 共通辞書を適用した後、作品別辞書の同一見出し語を優先する。
     * 置換は一度の正規表現処理で行い、読み仮名に別の規則が再適用されるのを防ぐ。
     */
    fun apply(source: String, entries: List<PronunciationRule>, workId: String?): String {
        if (source.isEmpty()) return source
        val applicable = LinkedHashMap<String, String>()
        entries.filter { it.workId == null }.forEach { applicable[it.word] = it.reading }
        if (workId != null) {
            entries.filter { it.workId == workId }.forEach { applicable[it.word] = it.reading }
        }
        if (applicable.isEmpty()) return source
        val orderedWords = applicable.keys.sortedWith(
            compareByDescending<String> { it.length }.thenBy { it }
        )
        val pattern = Regex(orderedWords.joinToString("|") { Regex.escape(it) })
        return pattern.replace(source) { match -> applicable[match.value] ?: match.value }
    }
}
