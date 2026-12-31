package jp.try0401.novelreader

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeContentStoreTest {
    @Test
    fun savesAndRestoresDisplayAndSpeechTextSeparately() {
        val directory = java.nio.file.Files.createTempDirectory("episode-content").toFile()
        try {
            val store = EpisodeContentStore(directory)
            val files = store.save("episode_1", "<ruby>主<rt>ぬし</rt></ruby>", "ぬし")

            val restored = store.load("episode_1")
            assertEquals("episode-657069736f64655f31.json", files.fileName)
            assertEquals("<ruby>主<rt>ぬし</rt></ruby>", restored?.displayText)
            assertEquals("ぬし", restored?.speechText)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun overwritesExistingContentWithoutLeavingTemporaryFile() {
        val directory = java.nio.file.Files.createTempDirectory("episode-content").toFile()
        try {
            val store = EpisodeContentStore(directory)
            store.save("e1", "old", "old speech")
            store.save("e1", "new", "new speech")

            assertEquals(EpisodeContent("new", "new speech"), store.load("e1"))
            assertEquals(1, directory.listFiles()?.size)
            assertFalse(File(directory, "episode-6531.json.tmp").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun missingContentReturnsNullAndDeleteIsSafe() {
        val directory = java.nio.file.Files.createTempDirectory("episode-content").toFile()
        try {
            val store = EpisodeContentStore(directory)
            assertNull(store.load("missing"))
            assertTrue(store.delete("missing"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankEpisodeId() {
        EpisodeContentStore(java.nio.file.Files.createTempDirectory("episode-content").toFile()).load(" ")
    }
}
