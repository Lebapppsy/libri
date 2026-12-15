package libri.core

import libri.core.game.FALL_HOLD
import libri.core.game.FIELD_H
import libri.core.game.FLY_SPEED
import libri.core.game.Field
import libri.core.game.GLYPHS
import libri.core.game.GROUND
import libri.core.game.Game
import libri.core.game.GamePhase
import libri.core.game.HIT_FREEZE
import libri.core.game.JUMP_HEIGHT
import libri.core.game.JUMP_TIME
import libri.core.game.LIBRI
import libri.core.game.LibriFrame
import libri.core.game.OVER_PAUSE
import libri.core.game.PAIRS_FROM
import libri.core.game.SPEED_MAX
import libri.core.game.SPEED_START
import libri.core.game.THINGS
import libri.core.game.THING_RECTS
import libri.core.game.Thing
import libri.core.game.ThingKind
import libri.core.game.Tone
import libri.core.game.UNITS_PER_POINT
import libri.core.game.fallAt
import libri.core.game.fitField
import libri.core.game.flies
import libri.core.game.fliesHigh
import libri.core.game.frameOf
import libri.core.game.heightAt
import libri.core.game.hits
import libri.core.game.newGame
import libri.core.game.scoreOf
import libri.core.game.speedAt
import libri.core.game.speedOf
import libri.core.game.step
import libri.core.game.tap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** test/run-libri-run.test.ts, the game's rules (and the sizes of its pictures, which the rules' boxes must match). */
class RunLibriRunTest {
    // describe('Run Libri Run')

    private val frame = 1.0 / 60
    private val kinds = THINGS.keys.toList()
    private val jumped = kinds.filter { !fliesHigh(it) }
    private val center = LIBRI.x + LIBRI.bodyX + LIBRI.w / 2.0

    /** toBeCloseTo: within half of the last of `digits` decimals. */
    private fun close(expected: Double, actual: Double, digits: Int = 2, message: String? = null) {
        val within = Math.pow(10.0, -digits.toDouble()) / 2
        assertTrue("$message: expected $expected, got $actual", Math.abs(expected - actual) < within)
    }

    /**
     * A player with perfect timing and no foresight: jumps when the next thing to be jumped is half a jump away, and never
     * under a high flier.
     */
    private val wants: (Game) -> Boolean = fun(game: Game): Boolean {
        if (game.phase != GamePhase.RUNNING || game.air != null) return false
        val score = scoreOf(game)
        val overhead = game.things.any { t ->
            fliesHigh(t.kind) && t.x + THINGS.getValue(t.kind).w > LIBRI.x && t.x < LIBRI.x + LIBRI.bodyX + LIBRI.w + speedOf(t.kind, score) * JUMP_TIME
        }
        if (overhead) return false
        var soonest = Double.POSITIVE_INFINITY
        for (t in game.things) {
            if (fliesHigh(t.kind)) continue
            val box = THINGS.getValue(t.kind)
            val ahead = t.x + box.x + box.w / 2 - center
            if (ahead < -box.w / 2) continue
            soonest = minOf(soonest, ahead / speedOf(t.kind, score))
        }
        return soonest <= JUMP_TIME / 2
    }

    private val never: (Game) -> Boolean = { false }

    private fun play(game: Game, seconds: Double, tapper: (Game) -> Boolean = wants, watch: ((Game) -> Unit)? = null): Game {
        var g = game
        var t = 0.0
        while (t < seconds && g.phase == GamePhase.RUNNING) {
            if (tapper(g)) g = tap(g)
            g = step(g, frame)
            watch?.invoke(g)
            t += frame
        }
        return g
    }

    /** A run with one thing coming and nothing after it. */
    private fun alone(kind: String, score: Int): Game =
        tap(newGame()).copy(distance = (score * UNITS_PER_POINT).toDouble(), things = listOf(Thing(kind, FIELD_H.toDouble())), untilNext = 1e9)

    /** Jumps when the one thing is half a jump away, whatever it is. */
    private val into: (Game) -> Boolean = { g -> g.air == null && g.things.any { it.x - center < (SPEED_START + FLY_SPEED) * JUMP_TIME * 0.5 } }

    /** Steps a game frame by frame for this long. */
    private fun run(game: Game, seconds: Double): Game {
        var g = game
        var t = 0.0
        while (t < seconds) {
            g = step(g, frame)
            t += frame
        }
        return g
    }

    @Test fun waitsForATapThenRunsTheFirstTapDoesNotJump() {
        val ready = newGame(12)
        assertEquals(GamePhase.READY, ready.phase)
        assertEquals(LibriFrame.STAND, frameOf(ready))
        assertEquals(0.0, step(ready, 1.0).distance, 0.0)
        val running = tap(ready)
        assertEquals(GamePhase.RUNNING, running.phase)
        assertNull(running.air)
        assertTrue(step(running, frame).distance > 0)
    }

    @Test fun jumpsTheSameJumpEveryTimeUpToTheTopAtHalfTimeBackOnTheLineAtTheEnd() {
        assertEquals(0.0, heightAt(null), 0.0)
        assertEquals(0.0, heightAt(0.0), 0.0)
        close(JUMP_HEIGHT.toDouble(), heightAt(JUMP_TIME / 2))
        close(0.0, heightAt(JUMP_TIME))
        var g = tap(tap(newGame()))
        assertEquals(0.0, g.air!!, 0.0)
        assertEquals(LibriFrame.JUMP, frameOf(g))
        g = run(g.copy(untilNext = 1e9), JUMP_TIME + 0.05)
        assertNull(g.air)
        // Just landed: the painter squashes Libri and puffs dust off this.
        assertTrue(g.landed < 0.1)
    }

    @Test fun ignoresATapInTheAirUnlessItComesJustBeforeLanding() {
        var g = tap(tap(newGame())).copy(untilNext = 1e9)
        g = run(g, 0.2)
        g = tap(g)
        g = run(g, 0.4)
        assertNull(g.air)
        g = tap(g)
        g = run(g, JUMP_TIME - 0.06)
        g = tap(g)
        g = run(g, 0.1)
        assertNotNull(g.air)
    }

    @Test fun getsFasterWithTheScoreUpToATopSpeed() {
        assertEquals(SPEED_START.toDouble(), speedAt(0), 0.0)
        assertTrue(speedAt(500) > speedAt(100))
        assertEquals(SPEED_MAX.toDouble(), speedAt(100000), 0.0)
    }

    @Test fun makesFliersOfThePunctuationAndOfNothingElseFourOfThemLowAndSixHigh() {
        assertEquals(listOf("amp", "bang", "comma", "ellipsis", "quest", "quotes", "semi", "star"), kinds.filter(::flies).sorted())
        assertEquals(listOf("comma", "ellipsis", "star"), kinds.filter { flies(it) && !fliesHigh(it) }.sorted())
        // High: a clear gap over the head of a Libri on the line. Low: nowhere to run under.
        for (kind in kinds.filter(::fliesHigh)) assertTrue(kind, THINGS.getValue(kind).bottom - LIBRI.h >= 3)
        for (kind in kinds.filter { flies(it) && !fliesHigh(it) }) assertTrue(kind, THINGS.getValue(kind).bottom < LIBRI.h - 4)
    }

    @Test fun letsEveryThingThatHasToBeJumpedBeClearedByAWellTimedJumpSlowAndFast() {
        for (kind in jumped) {
            for (score in listOf(0, 400, 5000)) {
                val g = play(alone(kind, score), 4.0)
                assertEquals("$kind at $score", GamePhase.RUNNING, g.phase)
                assertEquals("$kind at $score", 0, g.things.size)
            }
        }
    }

    @Test fun endsTheRunWhenLibriDoesNotJumpAThingOnTheLineOrALowFlier() {
        for (kind in jumped) assertEquals(kind, GamePhase.OVER, play(alone(kind, 0), 4.0, never).phase)
    }

    @Test fun letsAHighFlierPassOverALibriThatStaysDownAndHitsOneThatJumpsIntoIt() {
        for (kind in kinds.filter(::fliesHigh)) {
            assertEquals(kind, GamePhase.RUNNING, play(alone(kind, 0), 4.0, never).phase)
            assertEquals(kind, GamePhase.OVER, play(alone(kind, 0), 4.0, into).phase)
        }
    }

    @Test fun bringsAFlierInFasterThanTheLineToReachLibriWhenAThingOnTheLineSentInWithItWould() {
        assertEquals((SPEED_START + FLY_SPEED).toDouble(), speedOf(ThingKind.COMMA, 0), 0.0)
        assertEquals(SPEED_START.toDouble(), speedOf(ThingKind.ONE, 0), 0.0)
        var g = tap(newGame(0, FIELD_H, 3))
        var checked = 0
        var t = 0.0
        while (t < 120 && g.phase == GamePhase.RUNNING) {
            t += frame
            if (wants(g)) g = tap(g)
            val before = g.things.lastOrNull()
            g = step(g, frame)
            val last = g.things.lastOrNull()
            if (last == null || last === before || last.kind == before?.kind || !flies(last.kind)) continue
            val score = scoreOf(g)
            assertTrue(last.x > g.fieldW + 1)
            close((g.fieldW + 1 - LIBRI.x) / speedAt(score), (last.x - LIBRI.x) / speedOf(last.kind, score), 1)
            checked++
        }
        assertTrue(checked > 10)
    }

    @Test fun drawsEveryThingExactlyAsBigAsTheRulesTakeItToBe() {
        for (kind in kinds) {
            val box = THINGS.getValue(kind)
            val solid = THING_RECTS.getValue(kind).filter { it.tone != Tone.PAPER && it.alpha == 1.0 }
            assertEquals(kind, box.x, solid.minOf { it.x }, 0.0)
            assertEquals(kind, box.x + box.w, solid.maxOf { it.x + it.w }, 0.0)
            assertEquals(kind, -(box.bottom + box.h), solid.minOf { it.y }, 0.0)
            close(-box.bottom, solid.maxOf { it.y + it.h }, message = kind)
        }
    }

    @Test fun neverDealsARunThatPerfectTimingCannotSurvive() {
        for (seed in listOf(1, 2, 3, 7, 11, 42, 99, 2026)) {
            val g = play(tap(newGame(0, FIELD_H, seed)), 240.0, wants)
            assertEquals("seed $seed ended at ${scoreOf(g)}", GamePhase.RUNNING, g.phase)
            assertTrue(scoreOf(g) > 3000)
        }
        // A wider screen (a tablet, the phone on its side) deals the same fair run.
        assertEquals(GamePhase.RUNNING, play(tap(newGame(0, 190, 5)), 120.0).phase)
    }

    @Test fun bringsTheThingsInByTheScoreTheEasyOnesFirst() {
        var g = tap(newGame(0, FIELD_H, 3))
        val seenAt = LinkedHashMap<String, Int>()
        var pairs = 0
        var t = 0.0
        while (t < 240 && g.phase == GamePhase.RUNNING) {
            t += frame
            if (wants(g)) g = tap(g)
            val before = g.things.size
            g = step(g, frame)
            val last = g.things.lastOrNull()
            if (g.things.size > before && last != null && !seenAt.containsKey(last.kind)) seenAt[last.kind] = scoreOf(g)
            if (g.things.size >= 2 && scoreOf(g) < PAIRS_FROM) {
                val a = g.things[g.things.size - 2]
                val b = g.things[g.things.size - 1]
                if (!flies(a.kind) && !flies(b.kind) && b.x - a.x < speedAt(scoreOf(g)) * (JUMP_TIME + 0.15)) pairs++
            }
        }
        for ((kind, score) in seenAt) assertTrue(kind, score >= THINGS.getValue(kind).from)
        assertEquals(kinds.sorted(), seenAt.keys.sorted())
        assertEquals(0, pairs)
    }

    @Test fun dealsTheSameRunFromTheSameSeedAndAnotherFromAnother() {
        val run = { seed: Int -> play(tap(newGame(0, FIELD_H, seed)), 30.0).things.joinToString(" ") { "${it.kind}@${String.format(Locale.ROOT, "%.2f", it.x)}" } }
        assertEquals(run(5), run(5))
        assertNotEquals(run(5), run(6))
    }

    @Test fun countsAPointEveryFourUnitsKeepsTheBestAndSaysWhenItIsBeaten() {
        val ended = play(alone(ThingKind.TWO, 0), 4.0, never)
        assertEquals(GamePhase.OVER, ended.phase)
        assertEquals(LibriFrame.HIT, frameOf(ended))
        assertEquals(Math.floor(ended.distance / UNITS_PER_POINT).toInt(), scoreOf(ended))
        assertEquals(scoreOf(ended), ended.best)
        assertTrue(ended.newBest)
        val again = play(alone(ThingKind.TWO, 0).copy(best = 9999), 4.0, never)
        assertEquals(9999, again.best)
        assertFalse(again.newBest)
    }

    @Test fun startsTheNextRunOnATapButNotOnTheTapThatCameWithTheHit() {
        var g = play(alone(ThingKind.TWO, 0), 4.0, never)
        assertSame(g, tap(g))
        assertTrue(OVER_PAUSE >= HIT_FREEZE)
        g = run(g, OVER_PAUSE + 0.1)
        val next = tap(g)
        assertEquals(GamePhase.RUNNING, next.phase)
        assertEquals(0.0, next.distance, 0.0)
        assertEquals(0, next.things.size)
        assertEquals(g.best, next.best)
        // What moves by itself carries on from where it was: no jump in the blink or the bob.
        assertEquals(g.clock, next.clock, 0.0)
    }

    @Test fun fallsDownLikeMarioOffTheScreenStillAMomentAHopUpThenDownPastTheFootBeforeTheEndPanel() {
        assertEquals(0.0, fallAt(0.0), 0.0)
        assertEquals(0.0, fallAt(FALL_HOLD), 0.0)
        // Up first (less than 0), then down, faster and faster.
        assertTrue(fallAt(FALL_HOLD + 0.15) < -5)
        assertTrue(fallAt(FALL_HOLD + 0.6) > 0)
        assertTrue(fallAt(FALL_HOLD + 0.8) - fallAt(FALL_HOLD + 0.7) > fallAt(FALL_HOLD + 0.7) - fallAt(FALL_HOLD + 0.6))
        // Hit on the line, Libri's head is under the field's foot when the end panel shows.
        assertTrue(GROUND + fallAt(HIT_FREEZE) - LIBRI.h > FIELD_H)
    }

    @Test fun keepsItsClockGoingAtTheStartAndTheEndSoLibriCanBlinkThere() {
        val ready = newGame()
        close(frame, step(ready, frame).clock)
        val ended = play(alone(ThingKind.TWO, 0), 4.0, never)
        assertTrue(step(ended, frame).clock > ended.clock)
    }

    @Test fun doesNotLetALongFrameCarryLibriThroughAThing() {
        var g = alone(ThingKind.UP, 0)
        var t = 0.0
        while (t < 4 && g.phase == GamePhase.RUNNING) {
            g = step(g, 0.5)
            t += 0.5
        }
        // Half-second frames count as a twentieth each: the run only ends by a hit, never by skipping past.
        var slow = alone(ThingKind.UP, 0)
        var i = 0
        while (i < 400 && slow.phase == GamePhase.RUNNING) {
            slow = step(slow, 0.5)
            i++
        }
        assertEquals(GamePhase.OVER, slow.phase)
        assertTrue(hits(slow))
        assertTrue(g.distance <= SPEED_START * 0.05 * 8 + 1)
    }

    @Test fun fitsTheFieldToTheCanvasInWholeDevicePixelsAndHasALetterForEveryWordItWrites() {
        assertEquals(Field(unit = 8, fieldW = 99), fitField(788, 788))
        assertEquals(6, fitField(600, 600).unit)
        assertEquals(1, fitField(50, 50).unit)
        for (ch in "RUN LIBRI RUN TAP TO START SCORE BEST NEW 0123456789") assertNotNull(ch.toString(), GLYPHS[ch])
    }
}
