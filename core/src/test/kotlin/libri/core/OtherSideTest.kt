package libri.core

import libri.core.audio.ReadFrom
import libri.core.audio.heardPlace
import libri.core.audio.readFrom
import libri.core.model.AudioSource
import libri.core.model.AudioTrack
import libri.core.model.AudiobookRecord
import libri.core.model.ReadingPosition
import libri.core.platform.PlayerState
import libri.core.platform.SavedPosition
import libri.engine.place.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the other side of a pair is: the one answer a menu's row and its jump both take. */
class OtherSideTest {
    private fun book(resumeIndex: Int = -1, resumeMs: Long = 0, startOver: Boolean = false) = AudiobookRecord(
        id = "a", title = "T", author = "A", narrator = "",
        tracks = listOf(AudioTrack("u1", "1", "1", -1), AudioTrack("u2", "2", "2", -1)), marks = emptyList(),
        hasCover = false, added = 0, opened = null, progress = 0.0, source = AudioSource("folder", null, null, null),
        resumeIndex = resumeIndex, resumePositionMs = resumeMs, startOver = startOver,
    )

    private fun live(id: String?, index: Int, ms: Long) = PlayerState(id, true, index, 2, ms, 60_000, 1f, -1, false, false, false)

    private fun at(p: SavedPosition?) = p?.let { listOf(it.index.toLong(), it.positionMs) }

    @Test fun theAudiobooksPlaceFromThePlayerItsMemoryOrItsRecord() {
        // The player holding this book: its place, whatever else is kept.
        assertEquals(listOf(1, 9000L), at(heardPlace(book(resumeIndex = 0, resumeMs = 5), live("a", 1, 9000), SavedPosition(0, 1, 1f))))
        // The player holding another: this book's memory, as the player would open it.
        assertEquals(listOf(0, 3000L), at(heardPlace(book(), live("other", 1, 9000), SavedPosition(0, 3000, 1f))))
        // A place only in the record gives the row.
        assertEquals(listOf(1, 7000L), at(heardPlace(book(resumeIndex = 1, resumeMs = 7000), null, null)))
        // No place kept at all: none.
        assertNull(heardPlace(book(), null, null))
    }

    @Test fun aBookSetToStartOverHasNoPlace() {
        assertNull(heardPlace(book(resumeIndex = 1, resumeMs = 7000, startOver = true), null, SavedPosition(0, 3000, 1f)))
        // Unless the player is playing it now.
        assertEquals(listOf(0, 500L), at(heardPlace(book(startOver = true), live("a", 0, 500), null)))
    }

    @Test fun theBooksPlaceFromItsPageElseItsSavedPosition() {
        val page = Place(2, 5, 0)
        val saved = ReadingPosition("epubcfi(/6/4!/4/2)", 0.1, "c", 0)
        assertTrue((readFrom(page, saved) as ReadFrom.Page).place === page)
        assertEquals("epubcfi(/6/4!/4/2)", (readFrom(null, saved) as ReadFrom.Saved).cfi)
        assertNull(readFrom(null, null))
    }
}
