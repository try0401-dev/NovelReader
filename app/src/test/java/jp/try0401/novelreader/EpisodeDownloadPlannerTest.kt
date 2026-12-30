package jp.try0401.novelreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EpisodeDownloadPlannerTest {

    @Test
    fun episodeCountLimitSelectsOnlyRequestedNumber() {
        val episodes = listOf(
            DownloadEpisode("1", 100),
            DownloadEpisode("2", 200),
            DownloadEpisode("3", 300)
        )

        val result = EpisodeDownloadPlanner.select(
            episodes, DownloadLimitMode.EPISODE_COUNT, 2
        )

        assertEquals(listOf("1", "2"), result.map { it.id })
    }

    @Test
    fun characterTargetStopsAfterWholeEpisodeCrossesThreshold() {
        val episodes = listOf(
            DownloadEpisode("1", 40),
            DownloadEpisode("2", 35),
            DownloadEpisode("3", 40),
            DownloadEpisode("4", 50)
        )

        val result = EpisodeDownloadPlanner.select(
            episodes, DownloadLimitMode.CHARACTER_TARGET, 100
        )

        assertEquals(listOf("1", "2", "3"), result.map { it.id })
        assertEquals(115, result.sumOf { it.characterCount })
    }

    @Test
    fun alreadyDownloadedEpisodesAreSkippedWhenResuming() {
        val episodes = listOf(
            DownloadEpisode("1", 40, downloaded = true),
            DownloadEpisode("2", 35, downloaded = true),
            DownloadEpisode("3", 60),
            DownloadEpisode("4", 70)
        )

        val result = EpisodeDownloadPlanner.select(
            episodes, DownloadLimitMode.EPISODE_COUNT, 1
        )

        assertEquals(listOf("3"), result.map { it.id })
    }

    @Test
    fun characterTargetCountsOnlyEpisodesNotYetDownloaded() {
        val episodes = listOf(
            DownloadEpisode("1", 80, downloaded = true),
            DownloadEpisode("2", 60),
            DownloadEpisode("3", 60)
        )

        val result = EpisodeDownloadPlanner.select(
            episodes, DownloadLimitMode.CHARACTER_TARGET, 100
        )

        assertEquals(listOf("2", "3"), result.map { it.id })
        assertEquals(120, result.sumOf { it.characterCount })
    }

    @Test
    fun zeroOrNegativeLimitIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            EpisodeDownloadPlanner.select(
                emptyList(), DownloadLimitMode.EPISODE_COUNT, 0
            )
        }
    }
}
