package jp.try0401.novelreader

import com.google.gson.Gson
import com.google.gson.JsonNull
import com.google.gson.JsonParser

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
    private val gson = Gson()

    fun decode(json: String?): List<PronunciationRule> {
        return try {
            val array = JsonParser.parseString(json ?: "[]").asJsonArray
            array.mapNotNull { element ->
                if (!element.isJsonObject) return@mapNotNull null
                val item = element.asJsonObject
                val word = item.get("word")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val reading = item.get("reading")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                if (word.isBlank() || reading.isBlank()) return@mapNotNull null
                val workId = item.get("workId")
                    ?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                    ?.asString
                    ?.takeIf { it.isNotBlank() && it != "null" }
                PronunciationRule(word, reading, workId)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun encode(entries: List<PronunciationRule>): String {
        val array = entries
            .filter { it.word.isNotBlank() && it.reading.isNotBlank() }
            .map { entry ->
                com.google.gson.JsonObject().apply {
                    addProperty("word", entry.word)
                    addProperty("reading", entry.reading)
                    add("workId", entry.workId?.let { com.google.gson.JsonPrimitive(it) } ?: JsonNull.INSTANCE)
                }
            }
        return gson.toJson(array)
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
