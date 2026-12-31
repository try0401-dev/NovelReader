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
    @Test
    fun episodeOrderManagerMovesEpisodeAndPreservesDownloadData() {
        val collection = NovelCollection(
            works = listOf(NovelWork("w1", title = "作品"), NovelWork("w2", title = "別作品")),
            episodes = listOf(
                NovelEpisode("e1", "w1", "第1話", "", 0),
                NovelEpisode("e2", "w1", "第2話", "https://example.com/2", 1,
                    downloadState = EpisodeDownloadState.DOWNLOADED,
                    fileName = "episode-2.txt", characterCount = 500),
                NovelEpisode("e3", "w2", "別作品の話", "", 0)
            )
        )
        val moved = EpisodeOrderManager.move(collection, "e2", -1)!!
        assertEquals(1, moved.episodes.first { it.id == "e1" }.orderIndex)
        val movedEpisode = moved.episodes.first { it.id == "e2" }
        assertEquals(0, movedEpisode.orderIndex)
        assertEquals("episode-2.txt", movedEpisode.fileName)
        assertEquals(500, movedEpisode.characterCount)
        assertEquals(0, moved.episodes.first { it.id == "e3" }.orderIndex)
    }

    @Test
    fun episodeOrderManagerRejectsInvalidMoves() {
        val collection = NovelCollection(
            works = listOf(NovelWork("w1", title = "作品")),
            episodes = listOf(
                NovelEpisode("e1", "w1", "第1話", "", 0),
                NovelEpisode("e2", "w1", "第2話", "", 1)
            )
        )
        assertEquals(null, EpisodeOrderManager.move(collection, "e1", -1))
        assertEquals(null, EpisodeOrderManager.move(collection, "e2", 1))
        assertEquals(null, EpisodeOrderManager.move(collection, "missing", 1))
        assertEquals(null, EpisodeOrderManager.move(collection, "e1", 0))
    }

}
