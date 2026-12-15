package libri.core

import libri.core.sync.Features
import libri.core.sync.Laying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/*
 * The voice trial's port_check (docs/sync/reference/port_check.py, its expected
 * output in port_check.txt): the features and one laying-over on a sound made in code, a row of tones.
 */
class SyncPortTest {
    /** Syllables k0 until k1 at `tempo`, made exactly as port_check.py's sound(). */
    private fun sound(k0: Int, k1: Int, tempo: Double, other: Boolean = false): ShortArray {
        val out = ArrayList<Short>()
        for (k in k0 until k1) {
            val f = 150 + 37 * ((if (other) 11 * k + 5 else 7 * k) % 23)
            val n = Math.rint(16000 * (0.12 + 0.02 * (((if (other) 3 else 5) * k) % 7)) / tempo).toInt()
            val w = 2 * PI * f / 16000
            for (i in 0 until n) {
                val x = i.toDouble()
                out += Math.rint(6000 * sin(PI * x / n) * (sin(w * x) + 0.5 * sin(2 * w * x) + 0.25 * sin(3 * w * x))).toInt().toShort()
            }
            val silence = Math.rint(16000 * (0.04 + (if (k % 9 == 8) 0.4 else 0.0)) / tempo).toInt()
            repeat(silence) { out += 0 }
        }
        return out.toShortArray()
    }

    private fun mfcc(x: ShortArray) = Features.feats(Features.energies(x, Features.bank(1.0)))

    @Test fun matchesTheReferencesFeaturesAndLaying() {
        val a = sound(0, 200, 1.0)
        val q = sound(60, 140, 1.15)
        val r = mfcc(a)
        val w = mfcc(q)
        assertEquals(843840, a.size)
        assertEquals(2635, r.n)
        assertEquals(295834, q.size)
        assertEquals(922, w.n)
        val laid = Laying().lay(w, r)
        assertEquals(0.232, laid.fit, 0.02)
        val path = laid.path
        assertEquals(777.0, path[0].toDouble(), 2.0)
        assertEquals(1307.0, path[path.size / 2].toDouble(), 2.0)
        assertEquals(1836.0, path[path.size - 1].toDouble(), 2.0)
        val frame60 = doubleArrayOf(18.753, 6.489, -30.301, 0.824, -6.175, -19.850, 1.480, 9.228, 16.487)
        for (k in 0 until 9) assertEquals("frame 60, number $k", frame60[k], r.v[60 * 9 + k].toDouble(), 0.02)
        val far = mfcc(sound(60, 140, 1.15, other = true))
        assertEquals(2.721, Laying().lay(far, r).fit, 0.02)
    }

    /**
     * A sound's band energies by the six band numbers at once, each frame transformed once for them all, are bit for bit
     * those by each band number alone: pairing makes a sentence's six sets of features so.
     */
    @Test fun everyBandNumberFromOneTransform() {
        val x = sound(60, 140, 1.15)
        val banks = listOf(1.0, 1.1, 0.9, 1.2, 1.3, 0.8).map { Features.bank(it) }
        val together = Features.energies(x, banks)
        assertEquals(6, together.size)
        for ((k, bank) in banks.withIndex()) {
            val alone = Features.energies(x, bank)
            assertEquals(922, alone.n)
            assertEquals(alone.n, together[k].n)
            assertTrue("band number $k", alone.v.map { it.toRawBits() } == together[k].v.map { it.toRawBits() })
        }
        assertTrue("fewer than a frame gives none", Features.energies(ShortArray(799), banks).all { it.n == 0 })
    }
}
