package libri.app

import libri.app.kit.Strings
import libri.app.screens.player.StartCheck
import libri.app.screens.player.inPickedFolder
import libri.app.screens.player.startCheck
import libri.app.screens.player.troubleSaid
import libri.core.platform.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the player's book does not play (screens/player/PlayerTrouble): Play pressed with nothing playing is left alone,
 * waited on or followed by a look at the files, by the player's state; a file that would not play is named, and one of a
 * kind the phone cannot play is not called damaged; a book from a picked folder is asked for its folder again.
 */
class PlayerTroubleTest {
    private fun state(
        id: String? = "a1",
        playing: Boolean = false,
        durationMs: Long = -1,
        ended: Boolean = false,
        buffering: Boolean = false,
    ) = PlayerState(id, playing, 0, 3, 0, durationMs, 1f, -1, false, ended, buffering)

    @Test fun aBookPlayingOrAtItsEndIsLeftAlone() {
        assertEquals(StartCheck.FINE, startCheck(state(playing = true), "a1", 0))
        assertEquals(StartCheck.FINE, startCheck(state(ended = true), "a1", 0))
    }

    @Test fun anotherBookInThePlayerIsLeftAlone() {
        assertEquals(StartCheck.FINE, startCheck(state(id = "a2"), "a1", 30_000))
    }

    @Test fun anOpenFileHeldBySomethingElseIsLeftToPlayWhenThatIsOver() {
        // Its length is known and it is not loading: a call holds the sound.
        assertEquals(StartCheck.FINE, startCheck(state(durationMs = 3_600_000), "a1", 0))
    }

    @Test fun aFileStillLoadingIsWaitedForUpToTwentySeconds() {
        assertEquals(StartCheck.WAIT, startCheck(state(buffering = true), "a1", 0))
        assertEquals(StartCheck.WAIT, startCheck(state(buffering = true), "a1", 18_000))
        assertEquals(StartCheck.LOOK, startCheck(state(buffering = true), "a1", 20_000))
        // Loading again with its length known is waited for the same way.
        assertEquals(StartCheck.WAIT, startCheck(state(buffering = true, durationMs = 3_600_000), "a1", 0))
        assertEquals(StartCheck.LOOK, startCheck(state(buffering = true, durationMs = 3_600_000), "a1", 20_000))
    }

    @Test fun nothingLoadingAndNoLengthMeansTheFilesAreLookedAt() {
        assertEquals(StartCheck.LOOK, startCheck(state(), "a1", 0))
        assertEquals(StartCheck.LOOK, startCheck(state(durationMs = 0), "a1", 0))
    }

    @Test fun aFileThatWouldNotPlayIsNamedAndOneOfAnUnknownKindIsNotCalledDamaged() {
        val kind = troubleSaid("Part 3.opus", unsupported = true)
        assertTrue(kind, kind.contains("Part 3.opus"))
        assertFalse(kind, kind.contains("damaged"))
        val damaged = troubleSaid("Part 3.mp3", unsupported = false)
        assertTrue(damaged, damaged.contains("Part 3.mp3"))
        assertTrue(damaged, damaged.contains("damaged"))
    }

    @Test fun aFileWithNoNameIsToldOnlyAsDamaged() {
        assertEquals(Strings.Player.DAMAGED, troubleSaid(null, unsupported = true))
        assertEquals(Strings.Player.DAMAGED, troubleSaid(null, unsupported = false))
    }

    @Test fun aFileFromAPickedFolderAsksForTheFolderAndAFilePickedAloneForItself() {
        val storage = "content://com.android.externalstorage.documents"
        assertTrue(inPickedFolder("$storage/tree/primary%3AAudiobooks/document/primary%3AAudiobooks%2FPart%201.mp3"))
        assertFalse(inPickedFolder("$storage/document/primary%3AAudiobooks%2FPart%201.mp3"))
        assertFalse(inPickedFolder("content://com.android.providers.media.documents/document/audio%3A1234"))
        // A file picked alone from a folder named "tree" is still a file: the slashes in its address are escaped.
        assertFalse(inPickedFolder("$storage/document/primary%3Atree%2FPart%201.mp3"))
    }
}
