package jp.try0401.novelreader

/**
 * One episode in the ordered episode list.
 * characterCount must count extracted story-body characters only.
 */
data class DownloadEpisode(
    val id: String,
    val characterCount: Int,
    val downloaded: Boolean = false
)

enum class DownloadLimitMode {
    EPISODE_COUNT,
    CHARACTER_TARGET
}

/**
 * Selects complete, not-yet-downloaded episodes for a bulk download.
 *
 * CHARACTER_TARGET is a threshold, not a hard cap: selection stops only
 * after the cumulative body-character count becomes greater than target.
 * Therefore the final selected episode is never truncated.
 */
object EpisodeDownloadPlanner {
    fun select(
        episodes: List<DownloadEpisode>,
        mode: DownloadLimitMode,
        limit: Int
    ): List<DownloadEpisode> {
        require(limit > 0) { "Download limit must be greater than zero." }

        val pending = episodes.filterNot { it.downloaded }

        return when (mode) {
            DownloadLimitMode.EPISODE_COUNT -> pending.take(limit)
            DownloadLimitMode.CHARACTER_TARGET -> {
                val selected = mutableListOf<DownloadEpisode>()
                var totalCharacters = 0
                for (episode in pending) {
                    selected += episode
                    totalCharacters += episode.characterCount
                    if (totalCharacters > limit) break
                }
                selected
            }
        }
    }
}
