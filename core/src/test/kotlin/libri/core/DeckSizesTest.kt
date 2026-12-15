package libri.core

import libri.core.audio.DeckSizes
import libri.core.audio.deckSizes
import libri.core.audio.deckWide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player's box laid out in the room it is given: it fits there, and stands wide only where its rows have room. */
class DeckSizesTest {
    private val densities = floatArrayOf(1f, 2.625f, 3.5f)

    private fun px(dp: Float, density: Float): Int = (dp * density + 0.5f).toInt()

    @Test fun theBoxIsNeverTallerThanItsRoom() {
        for (d in densities) for (acrossDp in intArrayOf(0, 120, 328, 400, 600, 900)) for (wide in booleanArrayOf(false, true)) {
            for (givenDp in 0..900) {
                val across = px(acrossDp.toFloat(), d)
                val given = px(givenDp.toFloat(), d)
                val b = deckSizes(across, given, d, wide)
                val at = "${if (wide) "wide" else "upright"}, $acrossDp x $givenDp dp at $d"
                assertTrue("$at: the box is ${b.tall} px in $given", b.tall <= given)
                assertTrue("$at: a size under nothing", b.coverSide >= 0 && b.lineTall >= 0 && b.seekTall >= 0 && b.transportTall >= 0)
                assertTrue("$at: the rows run past the box's foot", b.rowsTop + b.lineTall + b.seekTall + b.transportTall <= b.tall)
                assertTrue("$at: the cover runs out of the box",
                    b.coverTop >= 0 && b.coverTop + b.coverSide <= b.tall && b.coverLeft >= 0 && b.coverLeft + b.coverSide <= across)
                assertTrue("$at: the rows run past the box's side", b.rowsLeft >= 0 && b.rowsLeft + b.rowsWide <= across)
            }
        }
    }

    @Test fun uprightTheCoverCanStandOnTheChapterLinesBoxAsWideAsIt() {
        val d = 2.625f
        val across = px(390f, d)
        val edge = px(11f, d)
        val inset = px(8f, d)
        val b = deckSizes(across, px(900f, d), d, wide = false, coverEdge = edge, lineInset = inset)
        assertEquals("as wide as the box", across - 2 * edge, b.coverSide)
        assertEquals(edge, b.coverLeft)
        assertEquals("its foot on the box's top line", b.rowsTop + inset, b.coverTop + b.coverSide)
        // In a short room it gives way, and still never runs out of the box.
        val short = deckSizes(across, px(500f, d), d, wide = false, coverEdge = edge, lineInset = inset)
        assertTrue(short.coverSide < across - 2 * edge && short.coverTop + short.coverSide <= short.tall)
    }

    @Test fun wideOnlyWhereTheRowsBesideTheCoverHaveRoom() {
        for (d in densities) for (acrossDp in 0..1200 step 10) for (givenDp in 0..900 step 10) {
            val across = px(acrossDp.toFloat(), d)
            val given = px(givenDp.toFloat(), d)
            if (!deckWide(across, given, d)) continue
            val rows = deckSizes(across, given, d, wide = true).rowsWide
            assertTrue("wide in $acrossDp x $givenDp dp at $d, the rows $rows px", rows >= px(DeckSizes.ROWS_LEAST, d))
        }
        val d = 2.625f
        // A phone on its side stands wide; the top half of a split screen, wider than tall but narrow, stays upright.
        assertTrue(deckWide(px(560f, d), px(170f, d), d))
        assertFalse(deckWide(px(379f, d), px(250f, d), d))
        // Taller than wide, upright however wide; and upright while the height is free.
        assertFalse(deckWide(px(900f, d), px(901f, d), d))
        assertFalse(deckWide(px(900f, d), Int.MAX_VALUE / 4, d))
    }

    @Test fun aTallPhoneKeepsEveryPartAtItsOwnSize() {
        val d = 2.625f
        val across = px(328f, d)
        val b = deckSizes(across, px(600f, d), d)
        assertFalse(b.wide)
        // The cover four fifths of the box less the frame's margin, and each row at its own height.
        assertEquals(((across - 2 * px(DeckSizes.PAD, d)) * DeckSizes.COVER_SHARE).toInt(), b.coverSide)
        assertEquals(px(DeckSizes.LINE_H, d), b.lineTall)
        assertEquals(px(DeckSizes.SEEK_H, d), b.seekTall)
        assertEquals(px(DeckSizes.TRANSPORT_H, d), b.transportTall)
        assertEquals(b.coverSide + 2 * px(DeckSizes.PAD, d) + b.lineTall + b.seekTall + b.transportTall, b.tall)
    }

    // Wider than tall but roomy (a folding phone's inner screen upright, a tablet on its side in a held column), the cover
    // under its rows' height beside it would be smaller than over them: the box stands upright and fills the height.
    @Test fun wideOnlyWhereItGivesTheBiggerCover() {
        for (d in densities) for (acrossDp in 0..1200 step 10) for (givenDp in 0..900 step 10) {
            val across = px(acrossDp.toFloat(), d)
            val given = px(givenDp.toFloat(), d)
            if (!deckWide(across, given, d)) continue
            val wide = deckSizes(across, given, d, wide = true).coverSide
            val upright = deckSizes(across, given, d, wide = false).coverSide
            assertTrue("wide in $acrossDp x $givenDp dp at $d, its cover $wide px, upright's $upright", wide >= upright)
        }
        val d = 2.625f
        val fold = deckSizes(px(580f, d), px(595f, d), d)
        assertFalse("a folding phone upright", fold.wide)
        assertEquals("its box fills the height", px(595f, d), fold.tall)
        // A phone on its side still stands wide.
        assertTrue(deckWide(px(580f, d), px(240f, d), d))
    }

    // A cover too small to be seen (a half-height window) is none: its strip goes to the rows.
    @Test fun aCoverTooSmallToSeeIsNone() {
        for (d in densities) for (acrossDp in intArrayOf(120, 328, 400, 600)) for (givenDp in 0..900) {
            val b = deckSizes(px(acrossDp.toFloat(), d), px(givenDp.toFloat(), d), d, wide = false)
            assertTrue("$acrossDp x $givenDp dp at $d: a cover of ${b.coverSide} px",
                b.coverSide == 0 || b.coverSide >= px(DeckSizes.COVER_SMALLEST, d) - 1)
        }
        val d = 2.625f
        val half = deckSizes(px(340f, d), px(210f, d), d)
        assertEquals("no speck of a cover", 0, half.coverSide)
        assertEquals("the rows take the whole box", px(210f, d), half.lineTall + half.seekTall + half.transportTall)
    }
}
