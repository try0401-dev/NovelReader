package jp.try0401.novelreader

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class NovelCollectionValidatorTest {
    private val series = NovelSeries(id = "s1", title = "シリーズ")
    private val work = NovelWork(id = "w1", seriesId = "s1", title = "作品")
    private val episode = NovelEpisode(
        id = "e1",
        workId = "w1",
        title = "第1話",
        url = "https://example.com/1",
        orderIndex = 0
    )

    @Test
    fun acceptsValidSeriesWorkEpisodeHierarchy() {
        assertNull(NovelCollectionValidator.validate(
            NovelCollection(series = listOf(series), works = listOf(work), episodes = listOf(episode))
        ))
    }

    @Test
    fun rejectsWorkWithMissingSeries() {
        val result = NovelCollectionValidator.validate(
            NovelCollection(
                series = listOf(series),
                works = listOf(work.copy(seriesId = "missing"))
            )
        )
        assertNotNull(result)
    }

    @Test
    fun rejectsEpisodeWithMissingWork() {
        val result = NovelCollectionValidator.validate(
            NovelCollection(episodes = listOf(episode))
        )
        assertNotNull(result)
    }

    @Test
    fun rejectsDuplicateEpisodeOrderWithinOneWork() {
        val second = episode.copy(id = "e2", title = "第2話")
        val result = NovelCollectionValidator.validate(
            NovelCollection(
                series = listOf(series),
                works = listOf(work),
                episodes = listOf(episode, second)
            )
        )
        assertNotNull(result)
    }

    @Test
    fun allowsSameEpisodeOrderInDifferentWorks() {
        val otherWork = NovelWork(id = "w2", title = "別作品")
        val otherEpisode = episode.copy(id = "e2", workId = "w2")
        assertNull(NovelCollectionValidator.validate(
            NovelCollection(
                series = listOf(series),
                works = listOf(work, otherWork),
                episodes = listOf(episode, otherEpisode)
            )
        ))
    }

    @Test
    fun downloadedEpisodeMustHaveFileName() {
        val invalid = episode.copy(downloadState = EpisodeDownloadState.DOWNLOADED)
        assertNotNull(NovelCollectionValidator.validate(
            NovelCollection(
                series = listOf(series),
                works = listOf(work),
                episodes = listOf(invalid)
            )
        ))
    }

    @Test
    fun deletionPolicyAllowsOnlyNeverDownloadedEpisodes() {
        assertEquals(true, NovelEpisodeDeletionPolicy.canDelete(episode))
        assertEquals(false, NovelEpisodeDeletionPolicy.canDelete(
            episode.copy(downloadState = EpisodeDownloadState.DOWNLOADED, fileName = "saved.txt")
        ))
        assertEquals(false, NovelEpisodeDeletionPolicy.canDelete(
            episode.copy(downloadState = EpisodeDownloadState.DOWNLOADING)
        ))
        assertEquals(false, NovelEpisodeDeletionPolicy.canDelete(
            episode.copy(downloadState = EpisodeDownloadState.FAILED)
        ))
    }

    @Test
    fun rejectsBlankEpisodeTitle() {
        val invalid = episode.copy(title = "  ")
        assertNotNull(NovelCollectionValidator.validate(
            NovelCollection(
                series = listOf(series),
                works = listOf(work),
                episodes = listOf(invalid)
            )
        ))
    }

    @Test
    fun rejectsNegativeReadingPosition() {
        val invalid = episode.copy(lastChunkOffset = -1)
        assertNotNull(NovelCollectionValidator.validate(
            NovelCollection(
                series = listOf(series),
                works = listOf(work),
                episodes = listOf(invalid)
            )
        ))
    }

    @Test
    fun gsonRoundTripPreservesHierarchyAndDownloadState() {
        val collection = NovelCollection(
            series = listOf(series),
            works = listOf(work),
            episodes = listOf(episode.copy(
                downloadState = EpisodeDownloadState.DOWNLOADED,
                fileName = "episode-1.txt",
                characterCount = 1200,
                lastChunkIndex = 2,
                lastChunkOffset = 30
            ))
        )
        val restored = Gson().fromJson(Gson().toJson(collection), NovelCollection::class.java)
        assertEquals(collection, restored)
    }
}
