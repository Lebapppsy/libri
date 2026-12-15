package libri.core

import libri.core.audio.pieces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A stretch cut into pieces for the decoder's threads: end to end, the whole of it, and no piece empty. */
class PiecesTest {
    @Test fun noPieceIsEmpty() {
        for (length in listOf(3, 5, 6, 9, 16000, 1)) {
            val p = pieces(100, 100 + length, 4)
            assertTrue("$length in four: ${p.map { it.toList() }}", p.all { it[1] > it[0] })
            assertEquals(100, p.first()[0])
            assertEquals(100 + length, p.last()[1])
            for (k in 1 until p.size) assertEquals(p[k - 1][1], p[k][0])
        }
        assertEquals(listOf(listOf(0, 2), listOf(2, 4), listOf(4, 5)), pieces(0, 5, 4).map { it.toList() })
        assertEquals(emptyList<List<Int>>(), pieces(7, 7, 4).map { it.toList() })
    }
}
