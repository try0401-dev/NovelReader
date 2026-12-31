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

    /**
     * Imports a Narou work and its episode index in one atomic collection save.
     * Re-importing the same work URL adds only episode URLs that are not present yet.
     * Returns the number of newly added episodes, or -1 when validation/save fails.
     */
    @Synchronized
    fun importNarouSeries(
        title: String,
        author: String,
        sourceUrl: String,
        episodes: List<NovelEpisodeImport>
    ): Int {
        val cleanTitle = title.trim()
        val baseUrl = sourceUrl.trim().trimEnd('/') + "/"
        val cleanEpisodes = episodes.map {
            NovelEpisodeImport(it.number, it.title.trim(), it.url.trim())
        }.filter { it.number > 0 && it.title.isNotBlank() && it.url.startsWith("http") }
        if (cleanTitle.isBlank() || baseUrl == "/" || cleanEpisodes.isEmpty()) return -1

        val current = load()
        val existingWork = current.works.firstOrNull {
            it.sourceUrl.trim().trimEnd('/') + "/" == baseUrl
        }
        val series: NovelSeries
        var work: NovelWork
        var updatedSeries = current.series
        var updatedWorks = current.works

        if (existingWork != null) {
            work = existingWork
            val existingSeries = current.series.firstOrNull { it.id == existingWork.seriesId }
            if (existingSeries != null) {
                series = existingSeries
            } else {
                series = NovelSeries(id = newId("series"), title = cleanTitle, author = author.trim())
                updatedSeries = updatedSeries + series
                work = existingWork.copy(seriesId = series.id, title = cleanTitle,
                    author = author.trim().ifBlank { existingWork.author })
                updatedWorks = updatedWorks.map { if (it.id == existingWork.id) work else it }
            }
        } else {
            series = NovelSeries(id = newId("series"), title = cleanTitle, author = author.trim())
            work = NovelWork(
                id = newId("work"),
                seriesId = series.id,
                title = cleanTitle,
                author = author.trim(),
                sourceUrl = baseUrl
            )
            updatedSeries = updatedSeries + series
            updatedWorks = updatedWorks + work
        }

        val existingUrls = current.episodes.filter { it.workId == work.id }.map { it.url }.toSet()
        val existingOrders = current.episodes.filter { it.workId == work.id }
            .map { it.orderIndex }.toSet()
        val additions = cleanEpisodes.distinctBy { it.url }.distinctBy { it.number }
            .filter { it.url !in existingUrls && (it.number - 1) !in existingOrders }
            .sortedBy { it.number }
            .map { item ->
                NovelEpisode(
                    id = newId("episode"),
                    workId = work.id,
                    title = item.title,
                    url = item.url,
                    orderIndex = item.number - 1
                )
            }
        val updated = current.copy(
            series = updatedSeries,
            works = updatedWorks,
            episodes = current.episodes + additions
        )
        return if (save(updated)) additions.size else -1
    }

    @Synchronized
    fun updateWork(work: NovelWork): Boolean {
        val current = load()
        if (current.works.none { it.id == work.id }) return false
        val updated = current.works.map { if (it.id == work.id) work else it }
        return save(current.copy(works = updated))
    }

    @Synchronized
    fun updateEpisode(episode: NovelEpisode): Boolean {
        val current = load()
        if (current.episodes.none { it.id == episode.id }) return false
        val updated = current.episodes.map { if (it.id == episode.id) episode else it }
        return save(current.copy(episodes = updated))
    }

    @Synchronized
    fun setFavorite(workId: String, favorite: Boolean): Boolean {
        val current = load()
        val work = current.works.firstOrNull { it.id == workId } ?: return false
        return updateWork(work.copy(isFavorite = favorite))
    }

    @Synchronized
    fun setEpisodeRead(episodeId: String, read: Boolean): Boolean {
        val current = load()
        val episode = current.episodes.firstOrNull { it.id == episodeId } ?: return false
        return updateEpisode(episode.copy(
            isRead = read,
            archivedAt = if (read) episode.archivedAt else null
        ))
    }

    @Synchronized
    fun archiveEpisode(episodeId: String): Boolean {
        val current = load()
        val episode = current.episodes.firstOrNull { it.id == episodeId } ?: return false
        if (!episode.isRead || episode.downloadState != EpisodeDownloadState.DOWNLOADED) return false
        return updateEpisode(episode.copy(archivedAt = System.currentTimeMillis()))
    }

    @Synchronized
    fun restoreArchivedEpisode(episodeId: String): Boolean {
        val current = load()
        val episode = current.episodes.firstOrNull { it.id == episodeId } ?: return false
        if (episode.archivedAt == null) return false
        return updateEpisode(episode.copy(archivedAt = null))
    }

    @Synchronized
    fun saveBookmark(
        episodeId: String,
        chunkIndex: Int,
        chunkOffset: Int,
        label: String = ""
    ): Boolean {
        if (chunkIndex < 0 || chunkOffset < 0) return false
        val current = load()
        val episode = current.episodes.firstOrNull { it.id == episodeId } ?: return false
        return updateEpisode(episode.copy(
            bookmarkChunkIndex = chunkIndex,
            bookmarkChunkOffset = chunkOffset,
            bookmarkLabel = label.trim().ifBlank { null }
        ))
    }

    @Synchronized
    fun clearBookmark(episodeId: String): Boolean {
        val current = load()
        val episode = current.episodes.firstOrNull { it.id == episodeId } ?: return false
        if (episode.bookmarkChunkIndex == null) return false
        return updateEpisode(episode.copy(
            bookmarkChunkIndex = null,
            bookmarkChunkOffset = null,
            bookmarkLabel = null
        ))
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
