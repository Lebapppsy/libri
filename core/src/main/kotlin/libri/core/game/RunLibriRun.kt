package libri.core.game

import kotlin.math.floor

/*
 * Run Libri Run: Libri runs along a line of text and jumps what is in the way; every jump is the same, so it is all
 * timing. Books and a mug stand on the line; low punctuation flies and is jumped, high punctuation goes over Libri on
 * the line. Any hit ends the run. Pure rules: the screen calls `tap` and `step` (seconds since the last frame) and
 * paints the result. Lengths are field units (one drawn pixel).
 */

/** The field's height, and the line's top from the field's top. */
const val FIELD_H = 96
const val GROUND = 84

/** Libri: its picture's left edge, and its body inside the picture (the arms do not count). */
object LIBRI {
    const val x = 14
    const val bodyX = 2
    const val w = 6
    const val h = 9
}

/** How high the feet get, and how long a jump lasts (seconds). */
const val JUMP_HEIGHT = 17
const val JUMP_TIME = 0.56

/** Units a second: at the start, the most, and how much each point adds. */
const val SPEED_START = 50
const val SPEED_MAX = 96
private const val SPEED_PER_POINT = 0.035

const val UNITS_PER_POINT = 4

/** A tap this long before landing jumps on landing. */
private const val TAP_BUFFER = 0.12

/** After a hit Libri holds still FALL_HOLD s, hops up FALL_RISE units in FALL_UP s, then falls ever faster. */
const val FALL_HOLD = 0.3
private const val FALL_RISE = 10
private const val FALL_UP = 0.24

/** How long the fall plays before the end panel shows. */
const val HIT_FREEZE = 1.0

/** After a hit, taps wait this long, so a tap meant as a jump does not start the next run. */
const val OVER_PAUSE = 1.0

/** How much faster than the line fliers come, in units a second. */
const val FLY_SPEED = 10

/** Both boxes are taken in by this much on each side: a near miss is a miss. */
private const val PAD = 1.0

/** The fixed tick (seconds), whatever the frames. */
private const val TICK = 1.0 / 120

/** The most one step moves the game on (seconds): a long gap must not carry Libri through things. */
private const val MAX_STEP = 0.05

private const val GONE_X = -18

object ThingKind {
    const val ONE = "one"
    const val TWO = "two"
    const val THREE = "three"
    const val UP = "up"
    const val WIDE = "wide"
    const val MUG = "mug"
    const val COMMA = "comma"
    const val STAR = "star"
    const val ELLIPSIS = "ellipsis"
    const val QUOTES = "quotes"
    const val BANG = "bang"
    const val QUEST = "quest"
    const val SEMI = "semi"
    const val AMP = "amp"
}

data class ThingBox(
    /** Its solid part inside its picture: from this far in, this wide. */
    val x: Double,
    val w: Double,
    /** Its foot above the line (0 for what stands on it) and how tall it is. */
    val bottom: Double,
    val h: Double,
    /** The score from which it comes. */
    val from: Int,
    val weight: Int,
)

/** The high fliers' feet above the line: over Libri's head. */
private const val HIGH = 13.0

/** The things, in the order the dealing walks; the boxes match their drawings (RunLibriRunSprites.kt, held by a test). */
val THINGS: Map<String, ThingBox> = linkedMapOf(
    ThingKind.ONE to ThingBox(x = 1.0, w = 8.0, bottom = 0.0, h = 3.5, from = 0, weight = 3),
    ThingKind.TWO to ThingBox(x = 1.0, w = 8.0, bottom = 0.0, h = 7.0, from = 0, weight = 3),
    ThingKind.UP to ThingBox(x = 0.0, w = 4.0, bottom = 0.0, h = 11.0, from = 60, weight = 2),
    ThingKind.THREE to ThingBox(x = 1.0, w = 8.0, bottom = 0.0, h = 10.5, from = 200, weight = 2),
    ThingKind.MUG to ThingBox(x = 0.0, w = 9.0, bottom = 0.0, h = 8.0, from = 280, weight = 2),
    ThingKind.QUOTES to ThingBox(x = 0.0, w = 5.0, bottom = HIGH, h = 4.0, from = 360, weight = 2),
    ThingKind.WIDE to ThingBox(x = 1.0, w = 10.0, bottom = 0.0, h = 7.0, from = 440, weight = 1),
    ThingKind.COMMA to ThingBox(x = 0.0, w = 2.5, bottom = 2.0, h = 4.0, from = 520, weight = 2),
    ThingKind.BANG to ThingBox(x = 0.0, w = 2.5, bottom = HIGH, h = 9.0, from = 600, weight = 2),
    ThingKind.STAR to ThingBox(x = 0.0, w = 5.0, bottom = 2.5, h = 5.0, from = 680, weight = 2),
    ThingKind.QUEST to ThingBox(x = 0.0, w = 6.0, bottom = HIGH, h = 9.0, from = 760, weight = 2),
    ThingKind.ELLIPSIS to ThingBox(x = 0.0, w = 9.5, bottom = 2.5, h = 2.0, from = 840, weight = 1),
    ThingKind.SEMI to ThingBox(x = 0.0, w = 2.5, bottom = HIGH, h = 9.0, from = 920, weight = 2),
    ThingKind.AMP to ThingBox(x = 0.0, w = 10.0, bottom = HIGH, h = 9.0, from = 1000, weight = 2),
)
private val KINDS: List<String> = THINGS.keys.toList()

/** Two in a row (land, tap again) come from this score. */
const val PAIRS_FROM = 480

private fun boxOf(kind: String): ThingBox = THINGS.getValue(kind)

fun flies(kind: String): Boolean = boxOf(kind).bottom > 0

/** A high flier goes over a Libri on the line; a low one has to be jumped. */
fun fliesHigh(kind: String): Boolean = flies(kind) && boxOf(kind).bottom >= LIBRI.h

data class Thing(
    /** A ThingKind. */
    val kind: String,
    /** Its picture's left edge, from the field's left. */
    val x: Double,
)

object GamePhase {
    const val READY = "ready"
    const val RUNNING = "running"
    const val OVER = "over"
}

data class Game(
    /** A GamePhase. */
    val phase: String,
    /** Seconds in this phase. */
    val since: Double,
    /** Seconds the game has been open, for idle motion (a blink, a bob). */
    val clock: Double,
    /** How wide the field shows; things come in at its right edge. */
    val fieldW: Int,
    val seed: Int,
    val distance: Double,
    val best: Int,
    val newBest: Boolean,
    /** Seconds into the jump, or null on the line. */
    val air: Double?,
    val landed: Double,
    /** Seconds a kept tap still counts. */
    val buffered: Double,
    val things: List<Thing>,
    /** Units still to run before the next thing comes in. */
    val untilNext: Double,
)

private const val LONG_AGO = 99.0

/** `seed` is taken as an unsigned 32-bit number; 0 reads as 1. */
fun newGame(best: Int = 0, fieldW: Int = FIELD_H, seed: Int = 1): Game = Game(
    phase = GamePhase.READY, since = 0.0, clock = 0.0, fieldW = fieldW, seed = if (seed == 0) 1 else seed, distance = 0.0,
    best = maxOf(0, best), newBest = false, air = null, landed = LONG_AGO,
    buffered = 0.0, things = emptyList(), untilNext = 0.0,
)

fun scoreOf(game: Game): Int = floor(game.distance / UNITS_PER_POINT).toInt()

fun speedAt(score: Int): Double = minOf(SPEED_MAX.toDouble(), SPEED_START + SPEED_PER_POINT * score)

fun speedOf(kind: String, score: Int): Double = speedAt(score) + (if (flies(kind)) FLY_SPEED else 0)

/** How far Libri has dropped (units, up is negative) `since` seconds after a hit. */
fun fallAt(since: Double): Double {
    val t = since - FALL_HOLD
    if (t <= 0) return 0.0
    val up = (2 * FALL_RISE) / FALL_UP
    val pull = up / FALL_UP
    return -(up * t - (pull * t * t) / 2)
}

/** How far the feet are above the line, `air` seconds into a jump. */
fun heightAt(air: Double?): Double {
    if (air == null) return 0.0
    val t = minOf(1.0, maxOf(0.0, air / JUMP_TIME))
    return 4 * JUMP_HEIGHT * t * (1 - t)
}

object LibriFrame {
    const val STAND = "stand"
    const val RUN1 = "run1"
    const val RUN2 = "run2"
    const val JUMP = "jump"
    const val HIT = "hit"
}

/** A LibriFrame. */
fun frameOf(game: Game): String {
    if (game.phase == GamePhase.OVER) return LibriFrame.HIT
    if (game.phase == GamePhase.READY) return LibriFrame.STAND
    if (game.air != null) return LibriFrame.JUMP
    return if (floor(game.distance / 6).toInt() % 2 == 0) LibriFrame.RUN1 else LibriFrame.RUN2
}

private class Roll(val value: Double, val seed: Int)

/** Seeded mulberry32: the same seed gives the same run, so tests can replay one. */
private fun random(seed: Int): Roll {
    val next = seed + 0x6d2b79f5
    var t = next
    t = (t xor (t ushr 15)) * (t or 1)
    t = t xor (t + (t xor (t ushr 7)) * (t or 61))
    return Roll(((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0, next)
}

/** The run begun: the first thing comes a little over half a field on. */
private fun started(game: Game): Game = game.copy(phase = GamePhase.RUNNING, since = 0.0, untilNext = game.fieldW * 0.6)

/** A tap: starts the run, jumps (or is kept for the landing), or, after a hit, starts the next run. */
fun tap(game: Game): Game {
    if (game.phase == GamePhase.READY) return started(game)
    if (game.phase == GamePhase.OVER) {
        if (game.since < OVER_PAUSE) return game
        return started(newGame(game.best, game.fieldW, game.seed).copy(clock = game.clock))
    }
    return if (game.air == null) game.copy(air = 0.0, buffered = 0.0) else game.copy(buffered = TAP_BUFFER)
}

private fun touching(game: Game): Thing? {
    val feet = heightAt(game.air)
    val left = LIBRI.x + LIBRI.bodyX + PAD
    val right = LIBRI.x + LIBRI.bodyX + LIBRI.w - PAD
    for (thing in game.things) {
        val box = boxOf(thing.kind)
        val pad = minOf(PAD, box.w / 4)
        if (thing.x + box.x + box.w - pad <= left || thing.x + box.x + pad >= right) continue
        if (feet < box.bottom + box.h - 0.5 && feet + LIBRI.h > box.bottom + 0.5) return thing
    }
    return null
}

fun hits(game: Game): Boolean = touching(game) != null

/** The next thing's kind, a weighted pick among those the score allows; `roll` is 0 to 1. */
private fun nextKind(game: Game, roll: Double): String {
    val score = scoreOf(game)
    val candidates = KINDS.filter { boxOf(it).from <= score }
    var weightLeft = roll * candidates.sumOf { boxOf(it).weight }
    for (k in candidates) {
        weightLeft -= boxOf(k).weight
        if (weightLeft < 0) return k
    }
    return ThingKind.ONE
}

/** Sends the next thing in, and sets how far behind it the one after comes. */
private fun spawn(game: Game): Game {
    val score = scoreOf(game)
    val speed = speedAt(score)
    val kindRoll = random(game.seed)
    val restRoll = random(kindRoll.seed)
    val pairRoll = random(restRoll.seed)
    val kind = nextKind(game, kindRoll.value)
    val box = boxOf(kind)
    // Seconds of rest after a jump's worth of room, shorter as the score climbs; a low thing may be followed at once.
    val ease = minOf(1.0, score / 1200.0)
    val pair = score >= PAIRS_FROM && box.bottom == 0.0 && box.h <= 8 && pairRoll.value < 0.2
    val rest = if (pair) 0.1 else 0.25 - 0.1 * ease + restRoll.value * (0.95 - 0.35 * ease)
    // A flier starts further off by as much as it is faster, so it arrives when a thing on the line would.
    val edge = game.fieldW + 1
    val x = if (flies(kind)) LIBRI.x + ((edge - LIBRI.x) * speedOf(kind, score)) / speed else edge.toDouble()
    return game.copy(
        seed = pairRoll.seed,
        things = game.things + Thing(kind, x),
        untilNext = box.x + box.w + speed * (JUMP_TIME + rest),
    )
}

/** The running game `dt` seconds later (TICK at most). */
private fun tick(game: Game, dt: Double): Game {
    val scoreBefore = scoreOf(game)
    val run = speedAt(scoreBefore) * dt
    var air = if (game.air == null) null else game.air + dt
    var buffered = maxOf(0.0, game.buffered - dt)
    var landed = game.landed + dt
    if (air != null && air >= JUMP_TIME) {
        air = if (buffered > 0) 0.0 else null
        buffered = 0.0
        landed = 0.0
    }
    var next = game.copy(
        since = game.since + dt,
        clock = game.clock + dt,
        distance = game.distance + run,
        air = air,
        landed = landed,
        buffered = buffered,
        things = game.things.map { Thing(it.kind, it.x - speedOf(it.kind, scoreBefore) * dt) }.filter { it.x > GONE_X },
        untilNext = game.untilNext - run,
    )
    if (next.untilNext <= 0) next = spawn(next)
    if (!hits(next)) return next
    val score = scoreOf(next)
    return next.copy(phase = GamePhase.OVER, since = 0.0, newBest = score > next.best, best = maxOf(next.best, score))
}

/** The game `seconds` later; a longer gap than MAX_STEP counts as MAX_STEP. */
fun step(game: Game, seconds: Double): Game {
    if (!(seconds > 0)) return game
    val span = minOf(seconds, MAX_STEP)
    if (game.phase != GamePhase.RUNNING) return game.copy(since = game.since + span, clock = game.clock + span)
    var left = span
    var next = game
    while (left > 1e-9 && next.phase == GamePhase.RUNNING) {
        val dt = minOf(TICK, left)
        next = tick(next, dt)
        left -= dt
    }
    return next
}
