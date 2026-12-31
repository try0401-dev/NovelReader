package jp.try0401.novelreader

import com.google.gson.Gson
import java.io.File
import java.io.FileOutputStream

data class EpisodeContent(
    val displayText: String,
    val speechText: String
)

data class EpisodeContentFile(
    val fileName: String
)

/**
 * Stores the original display text and the normalized speech text together.
 * A temporary file is fully written and synced before it replaces the target.
 */
class EpisodeContentStore(private val directory: File) {
    private val gson = Gson()

    fun save(episodeId: String, displayText: String, speechText: String): EpisodeContentFile {
        require(episodeId.isNotBlank()) { "Episode ID must not be blank." }
        require(displayText.isNotBlank()) { "Episode text must not be blank." }
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Could not create episode directory.")
        }

        val target = fileFor(episodeId)
        val temporary = File(directory, target.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(gson.toJson(EpisodeContent(displayText, speechText)).toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            if (!temporary.renameTo(target)) {
                throw IllegalStateException("Could not atomically replace episode content.")
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
        return EpisodeContentFile(target.name)
    }

    fun load(episodeId: String): EpisodeContent? {
        require(episodeId.isNotBlank()) { "Episode ID must not be blank." }
        val file = fileFor(episodeId)
        if (!file.isFile) return null
        return runCatching {
            gson.fromJson(file.readText(Charsets.UTF_8), EpisodeContent::class.java)
        }.getOrNull()?.takeIf { it.displayText.isNotBlank() }
    }

    fun delete(episodeId: String): Boolean {
        require(episodeId.isNotBlank()) { "Episode ID must not be blank." }
        val file = fileFor(episodeId)
        return !file.exists() || file.delete()
    }

    private fun fileFor(episodeId: String): File {
        val encodedId = episodeId.toByteArray(Charsets.UTF_8)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return File(directory, "episode-$encodedId.json")
    }
}
