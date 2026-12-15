package libri.core

import libri.core.reader.FINE_INKS
import libri.core.reader.InkKind
import libri.core.reader.inkAmount
import libri.core.reader.inkFilter
import libri.core.reader.inkFor
import libri.core.reader.scaledInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test/ink-filter.test.ts. Its case "marks once the innermost text blocks" is fine-print.ts's, on a web page's blocks:
 * natively the ink is on the page's text layer as a whole and pictures are drawn beside it (app/page/PageView), so
 * there are no blocks to mark and the case has nothing to test here.
 */
class InkFilterTest {
    private val seeds = intArrayOf(1, 2, 3)
    private val press = FINE_INKS.getValue(InkKind.PRESS)
    private val carbon = FINE_INKS.getValue(InkKind.CARBON)
    private val faded = FINE_INKS.getValue(InkKind.FADED)

    // describe('Fine print: the ink filter')

    @Test fun scalesWithTheFontSizesByKFrequenciesDividedByK() {
        fun at(k: Double) = inkFilter("f", press, k, false, seeds)
        val base = at(1.0)
        assertTrue(base.contains("baseFrequency=\"0.9\""))
        assertTrue(base.contains("scale=\"0.32\""))
        assertTrue(base.contains("stdDeviation=\"0.24\""))
        assertTrue(base.contains("baseFrequency=\"0.03 0.045\""))
        val twice = at(2.0)
        assertTrue(twice.contains("baseFrequency=\"0.45\""))
        assertTrue(twice.contains("scale=\"0.64\""))
        assertTrue(twice.contains("stdDeviation=\"0.48\""))
        assertTrue(twice.contains("baseFrequency=\"0.015 0.0225\""))
    }

    @Test fun givesPressAHairlineBelowTheLettersOnALightPageCarbonAFainterOneNoneOnADarkPageForAnyInk() {
        val light = inkFilter("f", press, 1.0, false, seeds)
        assertTrue(light.contains("dy=\"0.5\""))
        assertTrue(light.contains("flood-color=\"#fffdf5\""))
        assertTrue(Regex("<feMergeNode in=\"hair\"/><feMergeNode in=\"out\"/></feMerge></filter>$").containsMatchIn(light))
        for (ink in listOf(InkKind.PRESS, InkKind.CARBON, InkKind.FADED)) {
            assertFalse(inkFilter("f", inkFor(ink, true, 1.0), 1.0, true, seeds).contains("feFlood"))
            assertFalse(inkFilter("f", FINE_INKS.getValue(ink), 1.0, true, seeds).contains("feFlood"))
        }
        // Carbon pressed in a hair: Press's hairline at half; Aged has none.
        val carbonF = inkFilter("f", carbon, 1.0, false, seeds)
        assertTrue(carbonF.contains("flood-opacity=\"0.425\""))
        val aged = inkFilter("f", faded, 1.0, false, seeds)
        assertFalse(aged.contains("feFlood"))
        assertTrue(Regex("result=\"out\"/></filter>$").containsMatchIn(aged))
        // Carbon's very slight blue: the ink's color moved a hair, by day toward blue-black.
        assertTrue(carbonF.contains("values=\"0.9 0 0 0 0  0 0.95 0 0 0  0 0 1 0 0.06  0 0 0 1 0\""))
        assertTrue(inkFilter("f", carbon, 1.0, true, seeds).contains("values=\"0.94 0 0 0 0  0 0.97 0 0 0  0 0 1 0 0  0 0 0 1 0\""))
    }

    @Test fun neverSetsAColorOnTheLettersOnlyAlphaIsChanged() {
        val f = inkFilter("f", faded, 1.0, false, seeds)
        // The matrices write alpha only (their first three rows are zero).
        assertEquals(2, Regex("values=\"0 0 0 0 0 {2}0 0 0 0 0 {2}0 0 0 0 0 {2}").findAll(f).count())
        assertFalse(f.contains("flood-color"))
    }

    @Test fun drawsCarbonApartFromPressAndBothApartFromClean() {
        // Press a touch thinner than clean type, Carbon thinner still and lighter.
        assertTrue(press.weight in 385 until 400)
        assertTrue(carbon.weight < press.weight)
        assertTrue(carbon.strength < press.strength)
        // Carbon's edge finer and its grain fine and strong; Press's density drifts word to word.
        assertTrue(carbon.roughF[0] > press.roughF[0])
        assertTrue(carbon.densMul > press.densMul)
        assertTrue(carbon.densF[0] > 10 * press.densF[0])
        assertTrue(carbon.hairStrength!! < 1)
        // Press's alpha table falls off past full ink (a lighter middle); Carbon's does not.
        assertTrue(press.table.last() < 1)
        assertEquals(1.0, carbon.table.last(), 0.0)
    }

    @Test fun scalesAnInkByItsStrength60AsTuned0CleanType100Stronger() {
        assertEquals(1.0, inkAmount(60), 0.0)
        assertEquals(0.0, inkAmount(0), 0.0)
        assertEquals(5.0 / 3, inkAmount(100), 1e-9)
        // As tuned at 1, but for its grip of the paper, all of it only at 100.
        assertEquals(press.copy(grip = press.grip * 0.6), scaledInk(press, 1.0))
        assertEquals(press.grip, scaledInk(press, 5.0 / 3).grip, 1e-9)
        val none = scaledInk(press, 0.0)
        assertEquals(0.0, none.rough, 0.0)
        assertEquals(0.0, none.blur, 0.0)
        assertEquals(0.0, none.densMul, 0.0)
        assertEquals(1.0, none.densAdd, 0.0)
        assertEquals(400, none.weight)
        assertEquals(400, none.weightDark)
        assertEquals(1.0, none.strength, 0.0)
        listOf(0.0, 1.0 / 6, 2.0 / 6, 3.0 / 6, 4.0 / 6, 5.0 / 6, 1.0).forEachIndexed { i, v -> assertEquals(v, none.table[i], 1e-6) }
        // No breaks at all: the step never falls under full.
        assertTrue(none.holesAdd + none.holesMul >= 1)
        val more = scaledInk(faded, inkAmount(100))
        assertTrue(more.rough > faded.rough)
        // Stronger is never blurrier; every ink stays under a quarter pixel.
        assertEquals(faded.blur, more.blur, 0.0)
        for (p in FINE_INKS.values) assertTrue(p.blur <= 0.25)
        assertTrue(more.strength < faded.strength)
        assertTrue(more.table.all { it in 0.0..1.0 })
        // At 0 the hairline goes too.
        assertFalse(inkFilter("f", inkFor(InkKind.PRESS, false, 0.0), 1.0, false, seeds, 0.0).contains("feFlood"))
    }

    // describe('the inks on a dark page')

    @Test fun scalesCarbonsDarkFormByItsStrengthTheRestOfItAsByDay() {
        assertEquals(
            carbon.copy(table = listOf(0.0, 0.085, 0.433, 0.782, 0.867, 0.933, 1.0), densF = listOf(1.1, 1.5), densMul = 0.42, densAdd = 0.82, rough = 0.4, strength = 0.95, hairline = false, grip = carbon.grip * 0.6),
            inkFor(InkKind.CARBON, true, 1.0),
        )
        assertEquals(0.2, inkFor(InkKind.CARBON, true, 0.5).rough, 1e-9)
        assertEquals(carbon.copy(grip = carbon.grip * 0.6), inkFor(InkKind.CARBON, false, 1.0))
    }

    @Test fun drawsPressCarvedAndAgedWornTheSameAtAnyStrengthAbove0CleanTypeAt0() {
        for (amount in listOf(0.05, 1.0, inkAmount(100))) {
            val p = inkFor(InkKind.PRESS, true, amount)
            assertEquals(listOf(0.28, 0.18, 9.8, 0.2, 0.9, 1.0), listOf(p.rough, p.blur, p.holesAdd, p.densMul, p.densAdd, p.strength))
            assertEquals(398, p.weightDark)
            assertEquals("carved", p.finish)
            val a = inkFor(InkKind.FADED, true, amount)
            assertEquals(listOf(0.6, 0.14, 6.9, 2.0, 0.0, 1.0), listOf(a.rough, a.blur, a.holesAdd, a.densMul, a.densAdd, a.strength))
            assertEquals(listOf(0.85, 1.05), a.densF)
            assertEquals(400, a.weightDark)
            assertEquals("specked", a.finish)
        }
        for (ink in listOf(InkKind.PRESS, InkKind.FADED)) {
            val zero = inkFor(ink, true, 0.0)
            assertEquals(listOf(0.0, 0.0, 0.0, 1.0, 1.0), listOf(zero.rough, zero.blur, zero.densMul, zero.densAdd, zero.strength))
            assertEquals(400, zero.weightDark)
            assertNull(zero.finish)
            assertNull(inkFor(ink, false, 1.0).finish)
        }
    }

    @Test fun carvesAThreeToneEdgeSizedWithTheLetters55PercentAbove90InTheBodyAllOfItAtTheFoot() {
        val f = inkFilter("f", inkFor(InkKind.PRESS, true, 1.0), 2.0, true, seeds)
        assertTrue(f.contains("<feOffset in=\"SourceAlpha\" dy=\"1\" result=\"down\"/>"))
        assertTrue(f.contains("<feOffset in=\"SourceAlpha\" dy=\"-1\" result=\"up\"/>"))
        assertTrue(Regex("slope=\"0.35\" intercept=\"0.55\".*k1=\"1\" k2=\"0\" k3=\"-1\" k4=\"1\" result=\"edge\"/><feComposite in=\"out\" in2=\"edge\" operator=\"in\"/></filter>$").containsMatchIn(f))
        // The mask: the letter half a pixel down (there above it or not) and up (there below it or not).
        fun mask(down: Double, up: Double) = (0.55 + 0.35 * down) * up - up + 1
        assertEquals(listOf(55L, 90L, 100L, 100L), listOf(mask(0.0, 1.0), mask(1.0, 1.0), mask(1.0, 0.0), mask(0.0, 0.0)).map { Math.round(it * 100) })
        // The worn letters are named once: each naming draws all their noise again.
        assertEquals(1, Regex("in2?=\"out\"").findAll(f).count())
    }

    @Test fun keepsTheMiddleOfEveryStrokeUnderTheWear() {
        val f = inkFilter("f", inkFor(InkKind.FADED, true, 1.0), 1.0, true, seeds)
        assertTrue(f.contains("<feGaussianBlur in=\"SourceGraphic\" stdDeviation=\"0.45\" result=\"wide\"/>"))
        assertTrue(f.contains("tableValues=\"0 0 0 0 0.2 1 1\""))
        assertTrue(Regex("slope=\"0.62\".*<feMerge><feMergeNode in=\"core\"/><feMergeNode in=\"out\"/></feMerge></filter>$").containsMatchIn(f))
        // No finish by day.
        assertFalse(inkFilter("f", inkFor(InkKind.FADED, false, 1.0), 1.0, false, seeds).contains("feMerge"))
    }

    @Test fun leavesAgedAndCarbonByDayAsTheyWereBeforeIt() {
        assertEquals(listOf(0.5, 0.7, 7.3, 0.9), listOf(faded.densMul, faded.densAdd, faded.holesAdd, faded.strength))
        assertEquals(listOf(0.6, 0.76, 9.4, 0.93), listOf(carbon.densMul, carbon.densAdd, carbon.holesAdd, carbon.strength))
    }
}
