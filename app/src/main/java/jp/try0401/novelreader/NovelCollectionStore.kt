package jp.try0401.novelreader

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import java.util.UUID

/**
 * Persists series/work/episode metadata independently of the existing saved-story format.
 * Episode text files will be stored by the download layer; this class stores metadata only.
 */
class NovelCollectionStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    @Synchronized
    fun load(): NovelCollection {
        val json = preferences.getString(KEY_COLLECTION, null) ?: return NovelCollection()
        return try {
            gson.fromJson(json, NovelCollection::class.java) ?: NovelCollection()
        } catch (_: JsonSyntaxException) {
            NovelCollection()
        } catch (_: IllegalStateException) {
            NovelCollection()
        }
    }

    @Synchronized
    fun save(collection: NovelCollection): Boolean {
        if (NovelCollectionValidator.validate(collection) != null) return false
        return preferences.edit()
            .putString(KEY_COLLECTION, gson.toJson(collection))
            .commit()
    }

    @Synchronized
    fun createSeries(title: String, author: String = ""): NovelSeries? {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return null
        val current = load()
        val series = NovelSeries(
            id = newId("series"),
            title = cleanTitle,
            author = author.trim()
        )
        return if (save(current.copy(series = current.series + series))) series else null
    }

    @Synchronized
    fun createWork(
        title: String,
        author: String = "",
        sourceUrl: String = "",
        seriesId: String? = null
    ): NovelWork? {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return null
        val current = load()
        if (seriesId != null && current.series.none { it.id == seriesId }) return null
        val work = NovelWork(
            id = newId("work"),
            seriesId = seriesId,
            title = cleanTitle,
            author = author.trim(),
            sourceUrl = sourceUrl.trim()
        )
        return if (save(current.copy(works = current.works + work))) work else null
    }

    @Synchronized
    fun addEpisode(
        workId: String,
        title: String,
        url: String,
        orderIndex: Int
    ): NovelEpisode? {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank() || orderIndex < 0) return null
        val current = load()
        if (current.works.none { it.id == workId }) return null
        if (current.episodes.any { it.workId == workId && it.orderIndex == orderIndex }) return null
        val episode = NovelEpisode(
            id = newId("episode"),
            workId = workId,
            title = cleanTitle,
            url = url.trim(),
            orderIndex = orderIndex
        )
        return if (save(current.copy(episodes = current.episodes + episode))) episode else null
    }

    @Synchronized
    fun updateEpisode(episode: NovelEpisode): Boolean {
        val current = load()
        if (current.episodes.none { it.id == episode.id }) return false
        val updated = current.episodes.map { if (it.id == episode.id) episode else it }
        return save(current.copy(episodes = updated))
    }

    @Synchronized
    fun moveEpisode(episodeId: String, direction: Int): Boolean {
        val current = load()
        val reordered = EpisodeOrderManager.move(current, episodeId, direction) ?: return false
        return save(reordered)
    }

    @Synchronized
    fun deleteEpisode(episodeId: String): Boolean {
        val current = load()
        val episode = current.episodes.firstOrNull { it.id == episodeId } ?: return false
        // Do not remove downloaded, downloading, or failed records: they may own local data.
        if (!NovelEpisodeDeletionPolicy.canDelete(episode)) return false
        return save(current.copy(
            episodes = current.episodes.filterNot { it.id == episodeId }
        ))
    }

    @Synchronized
    fun deleteSeries(seriesId: String): Boolean {
        val current = load()
        if (current.series.none { it.id == seriesId }) return false
        // Keep works and episodes; removing the grouping moves works to ungrouped.
        val updatedWorks = current.works.map {
            if (it.seriesId == seriesId) it.copy(seriesId = null) else it
        }
        return save(current.copy(
            series = current.series.filterNot { it.id == seriesId },
            works = updatedWorks
        ))
    }

    private fun newId(prefix: String): String =
        prefix + "_" + UUID.randomUUID().toString()

    companion object {
        private const val PREFS_NAME = "novel_reader_collections"
        private const val KEY_COLLECTION = "collection_json"
    }
}
