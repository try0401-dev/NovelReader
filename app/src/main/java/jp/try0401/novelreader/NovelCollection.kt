package jp.try0401.novelreader

/**
 * Independent works can belong to a series. Each work contains ordered episodes.
 * This collection is stored separately from the legacy single-story bookshelf.
 */
data class NovelCollection(
    val schemaVersion: Int = 1,
    val series: List<NovelSeries> = emptyList(),
    val works: List<NovelWork> = emptyList(),
    val episodes: List<NovelEpisode> = emptyList()
)

data class NovelSeries(
    val id: String,
    val title: String,
    val author: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class NovelWork(
    val id: String,
    val seriesId: String? = null,
    val title: String,
    val author: String = "",
    val sourceUrl: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val shelfId: String? = null,
    val isFavorite: Boolean = false
)

enum class EpisodeDownloadState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    DOWNLOADED,
    FAILED
}

data class NovelEpisodeImport(val number: Int, val title: String, val url: String)

data class NovelEpisode(
    val id: String,
    val workId: String,
    val title: String,
    val url: String,
    val orderIndex: Int,
    val downloadState: EpisodeDownloadState = EpisodeDownloadState.NOT_DOWNLOADED,
    val fileName: String? = null,
    val characterCount: Int = 0,
    val lastChunkIndex: Int = 0,
    val lastChunkOffset: Int = 0,
    val lastReadAt: Long = 0L,
    val isRead: Boolean = false,
    val archivedAt: Long? = null,
    val bookmarkChunkIndex: Int? = null,
    val bookmarkChunkOffset: Int? = null,
    val bookmarkLabel: String? = null
)

/**
 * Deletion is allowed only for episodes that have never entered a download attempt.
 * This prevents accidentally orphaning downloaded or partially downloaded local files.
 */
object NovelEpisodeDeletionPolicy {
    fun canDelete(episode: NovelEpisode): Boolean =
        episode.downloadState == EpisodeDownloadState.NOT_DOWNLOADED
}

/**
 * Validates references and state before a collection is persisted.
 * Returns a human-readable error, or null when the collection is consistent.
 */
object NovelCollectionValidator {
    fun validate(collection: NovelCollection): String? {
        if (collection.schemaVersion != 1) return "Unsupported collection schema version."

        if (hasBlankOrDuplicateIds(collection.series.map { it.id })) {
            return "Series IDs must be non-empty and unique."
        }
        if (hasBlankOrDuplicateIds(collection.works.map { it.id })) {
            return "Work IDs must be non-empty and unique."
        }
        if (hasBlankOrDuplicateIds(collection.episodes.map { it.id })) {
            return "Episode IDs must be non-empty and unique."
        }

        val seriesIds = collection.series.map { it.id }.toSet()
        val workIds = collection.works.map { it.id }.toSet()

        for (work in collection.works) {
            if (work.title.isBlank()) return "Work title must not be blank."
            if (work.seriesId != null && work.seriesId !in seriesIds) {
                return "A work refers to a series that does not exist."
            }
        }

        val episodeOrderKeys = mutableSetOf<String>()
        for (episode in collection.episodes) {
            if (episode.workId !in workIds) {
                return "An episode refers to a work that does not exist."
            }
            if (episode.title.isBlank()) return "Episode title must not be blank."
            if (episode.orderIndex < 0) return "Episode order must not be negative."
            if (episode.characterCount < 0) return "Episode character count must not be negative."
            if (episode.lastChunkIndex < 0 || episode.lastChunkOffset < 0) {
                return "Reading position must not be negative."
            }
            if ((episode.bookmarkChunkIndex != null && episode.bookmarkChunkIndex < 0) ||
                (episode.bookmarkChunkOffset != null && episode.bookmarkChunkOffset < 0)
            ) {
                return "Bookmark position must not be negative."
            }
            if (episode.archivedAt != null && !episode.isRead) {
                return "Only read episodes can be archived."
            }
            val orderKey = "${episode.workId}:${episode.orderIndex}"
            if (!episodeOrderKeys.add(orderKey)) {
                return "Episode order must be unique within each work."
            }
            if (episode.downloadState == EpisodeDownloadState.DOWNLOADED &&
                episode.fileName.isNullOrBlank()
            ) {
                return "A downloaded episode must have a saved file name."
            }
        }
        return null
    }

    private fun hasBlankOrDuplicateIds(ids: List<String>): Boolean =
        ids.any { it.isBlank() } || ids.toSet().size != ids.size
}

/**
 * Reorders episodes within one work without changing their IDs or download data.
 * Direction must be -1 (previous) or +1 (next). Returns null when movement is impossible.
 */
object EpisodeOrderManager {
    fun move(collection: NovelCollection, episodeId: String, direction: Int): NovelCollection? {
        if (direction != -1 && direction != 1) return null
        val target = collection.episodes.firstOrNull { it.id == episodeId } ?: return null
        val siblings = collection.episodes.filter { it.workId == target.workId }.sortedBy { it.orderIndex }
        val currentIndex = siblings.indexOfFirst { it.id == episodeId }
        val nextIndex = currentIndex + direction
        if (currentIndex < 0 || nextIndex !in siblings.indices) return null
        val neighbor = siblings[nextIndex]
        val updated = collection.episodes.map { episode ->
            when (episode.id) {
                target.id -> episode.copy(orderIndex = neighbor.orderIndex)
                neighbor.id -> episode.copy(orderIndex = target.orderIndex)
                else -> episode
            }
        }
        return collection.copy(episodes = updated)
    }
}
