package libri.app.screens.player

import android.graphics.Canvas
import android.graphics.Paint
import libri.core.game.FIELD_H
import libri.core.game.GLYPHS
import libri.core.game.GROUND
import libri.core.game.Game
import libri.core.game.GamePhase
import libri.core.game.HIT_FREEZE
import libri.core.game.JUMP_HEIGHT
import libri.core.game.JUMP_TIME
import libri.core.game.LIBRI
import libri.core.game.LIBRI_FRAMES
import libri.core.game.LibriFrame
import libri.core.game.THINGS
import libri.core.game.THING_RECTS
import libri.core.game.Thing
import libri.core.game.Tone
import libri.core.game.fallAt
import libri.core.game.flies
import libri.core.game.fliesHigh
import libri.core.game.frameOf
import libri.core.game.heightAt
import libri.core.game.scoreOf
import libri.core.game.speedAt
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Run Libri Run on its canvas: paints what core's RunLibriRun.kt says and keeps nothing itself. Every edge is on a whole
 * device pixel, so the pixels stay square and sharp: one Paint with no antialiasing, rectangles only. `calm` (the phone's
 * animations off) turns off the bob, the shake and the fall. It runs every frame, so it allocates nothing.
 */

/** The theme's colors; `paper` a step lighter than the page by day, darker by night. */
data class RunLook(val ink: Int, val paper: Int, val red: Int)

/** The words of a page's line before it comes round again. */
private const val WORDS = 11

/** The page's lines, six units apart, from under the score to just over the line. */
private const val PAGE_LINES = 9
private fun pageLineY(i: Int): Int = GROUND - 64 + i * 6

private fun wordW(line: Int, word: Int): Int = 4 + ((word * 7 + 3 + line * 5) % 9)

private const val EYE_A = 3
private const val EYE_B = 6
private const val EYE_ROW = 2

private val STREAK_SHARES = doubleArrayOf(0.2, 0.5, 0.8)

/** How long ago, in s, the three fading squares behind a jumping Libri were where they are drawn. */
private val TRAIL_AGO = doubleArrayOf(0.05, 0.1, 0.15)

/** GLYPHS as on-off cells, by character code (the game writes only ASCII). */
private val GLYPH_CELLS: Array<BooleanArray?> = arrayOfNulls<BooleanArray>(128).also { table ->
    for ((ch, cells) in GLYPHS) if (ch.code < 128) table[ch.code] = BooleanArray(25) { cells[it] == '#' }
}

class GamePaint {
    private val fill = Paint()

    // Set at the top of each paint, read by rect.
    private var u = 1
    private var shake = 0
    private var top = 0
    private var viewWidth = 0

    private val digits = StringBuilder(12)
    private val bestLine = StringBuilder(16)
    private val words = arrayOf(StringBuilder(16), StringBuilder(16), StringBuilder(16))
    private val wordSizes = DoubleArray(3)

    private fun rect(canvas: Canvas, x: Double, y: Double, w: Double, h: Double, color: Int, alpha: Double = 1.0) {
        if (alpha <= 0) return
        val x0 = Math.round((x + shake) * u).toInt()
        val y0 = top + Math.round(y * u).toInt()
        val x1 = Math.round((x + shake + w) * u).toInt()
        val y1 = top + Math.round((y + h) * u).toInt()
        if (x1 <= 0 || x0 >= viewWidth) return
        val a = (min(1.0, alpha) * 255 + 0.5).toInt()
        fill.color = (color and 0x00FFFFFF) or (a shl 24)
        canvas.drawRect(x0.toFloat(), y0.toFloat(), (x0 + max(1, x1 - x0)).toFloat(), (y0 + max(1, y1 - y0)).toFloat(), fill)
    }

    /** Words in the game's letters, `size` units to a letter's pixel; `right` is where they end. */
    private fun write(canvas: Canvas, text: CharSequence, right: Double, y: Double, size: Double, color: Int, alpha: Double = 1.0) {
        var x = right - (text.length * 6 - 1) * size
        for (k in 0 until text.length) {
            val code = text[k].code
            val cells = if (code < 128) GLYPH_CELLS[code] else null
            if (cells != null) {
                for (i in 0 until 25) if (cells[i]) rect(canvas, x + (i % 5) * size, y + (i / 5) * size, size, size, color, alpha)
            }
            x += 6 * size
        }
    }

    /** `n` zero-padded to four digits. */
    private fun appendPadded(to: StringBuilder, n: Int) {
        var places = 1
        var m = n
        while (m >= 10) {
            m /= 10
            places++
        }
        for (i in places until 4) to.append('0')
        to.append(n)
    }

    private fun tone(t: String, look: RunLook): Int = when (t) {
        Tone.INK -> look.ink
        Tone.RED -> look.red
        else -> look.paper
    }

    /**
     * The game on a canvas `width` by `height` device pixels, a whole `unit` of them to a unit so every drawn pixel is the
     * same size; [room]: px kept free at the view's foot, under the line (a docked card's place).
     */
    fun paintRunLibriRun(canvas: Canvas, game: Game, look: RunLook, unit: Int, width: Int, height: Int, calm: Boolean, room: Int = 0) {
        u = unit
        viewWidth = width
        val over = game.phase == GamePhase.OVER
        // A hit rocks the picture back a unit for an instant.
        shake = if (over && !calm && game.since < 0.12) -1 else 0
        // Centered; with room kept at the foot, at the top, so all that is left over goes under the line.
        top = if (room > 0) 0 else max(0, floor((height - FIELD_H * u) / 2.0).toInt())
        val fieldW = width.toDouble() / u
        val score = scoreOf(game)
        val speed = speedAt(score)
        val running = game.phase == GamePhase.RUNNING
        val things = game.things

        fill.color = look.paper
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)

        for (line in 0 until PAGE_LINES) {
            val y = pageLineY(line).toDouble()
            var period = 0
            for (word in 0 until WORDS) period += wordW(line, word) + 2
            var x = -((game.distance + line * 13) % period)
            var word = 0
            while (x < fieldW) {
                val w = wordW(line, word)
                if (x + w > 0) rect(canvas, x, y, w.toDouble(), 1.5, look.ink, 0.08)
                x += w + 2
                word = (word + 1) % WORDS
            }
        }
        rect(canvas, -1.0, GROUND.toDouble(), fieldW + 2, 1.0, look.ink)

        for (n in 0 until things.size) {
            val thing = things[n]
            val box = THINGS.getValue(thing.kind)
            val flier = flies(thing.kind)
            val bob = if (calm || !flier) 0.0 else sin(game.clock * 6 + thing.x * 0.05) * 0.5
            for (r in THING_RECTS.getValue(thing.kind)) {
                rect(canvas, thing.x + r.x, GROUND + r.y + bob, r.w, r.h, tone(r.tone, look), r.alpha)
            }
            if (flier && running) {
                val tail = thing.x + box.x + box.w + 1
                val streaks = if (box.h > 3) 3 else 1
                for (i in 0 until streaks) {
                    val share = if (streaks == 3) STREAK_SHARES[i] else 0.5
                    val slide = (game.clock * 14 + i * 1.3) % 3
                    rect(canvas, tail + slide, GROUND - box.bottom - box.h * (1 - share) + bob - 0.25, 3.5 - i * 0.75, 0.5, look.ink, 0.5 * (1 - slide / 3))
                }
            }
        }

        // On a hit the mouth opens after the rock back, not with it.
        val base = LIBRI_FRAMES.getValue(if (over && game.since < 0.12) LibriFrame.RUN1 else frameOf(game))
        // After a hit, the hop and the fall off the screen, unless calm.
        val feet = GROUND - heightAt(game.air) + (if (over && !calm) fallAt(game.since) else 0.0)
        val air = game.air
        val leaving = running && air != null && air < 0.07
        val landing = running && air == null && game.landed < 0.08
        // Leaving, the top row twice (a pixel taller); landing, the second row left out (a pixel shorter).
        val rowCount = base.size + (if (leaving) 1 else if (landing) -1 else 0)
        val libriTop = feet - rowCount
        val eyeRowShift = rowCount - base.size

        // Up at what flies over; straight ahead otherwise.
        var gaze = 0
        if (running) {
            var ahead: Thing? = null
            for (n in 0 until things.size) {
                val t = things[n]
                if (t.x > LIBRI.x + LIBRI.w && t.x < LIBRI.x + 40 && (ahead == null || t.x < ahead.x)) ahead = t
            }
            if (ahead != null && fliesHigh(ahead.kind)) gaze = -1
        }
        val blink = !over && game.clock % 3.2 < 0.12

        if (running && air == null) {
            // Streaks behind a running Libri, longer as it gets faster.
            for (i in 0 until 3) {
                val slide = (game.clock * 16 + i * 1.7) % 4
                rect(canvas, LIBRI.x - 2 - slide - (3 + speed / 30 - i), feet - 2.5 - i * 2, 3 + speed / 30 - i, 0.5, look.ink, 0.45 * (1 - slide / 4))
            }
            // Dust at the feet for a moment after landing.
            if (game.landed < 0.22) {
                val t = game.landed / 0.22
                rect(canvas, LIBRI.x + 1 - t * 3, feet - 1 - t, 1.0, 0.5, look.ink, 0.5 * (1 - t))
                rect(canvas, LIBRI.x + 8 + t * 3, feet - 1 - t, 1.0, 0.5, look.ink, 0.5 * (1 - t))
                rect(canvas, LIBRI.x - 0.5 - t * 4, feet - 0.5, 1.0, 0.5, look.ink, 0.35 * (1 - t))
            }
        }
        if (running && air != null) {
            // Fading squares where the body just was, along the arc.
            for (i in 0 until 3) {
                val ago = TRAIL_AGO[i]
                val airThen = air - ago
                if (airThen < 0 || airThen > JUMP_TIME) continue
                val size = 2 - i * 0.5
                rect(canvas, LIBRI.x + 5 - speed * ago * 0.6 - size / 2, GROUND - heightIn(airThen) - 4.5 - size / 2, size, size, look.ink, 0.3 - i * 0.09)
            }
        }
        for (r in 0 until rowCount) {
            val row = base[if (r == 0) 0 else if (leaving) r - 1 else if (landing) r + 1 else r]
            for (c in 0 until row.length) {
                val pixel = row[c]
                if (pixel == '.') continue
                val x = (LIBRI.x + c).toDouble()
                val y = libriTop + r
                val inEyeCol = c == EYE_A || c == EYE_B
                val baseRow = r - eyeRowShift
                val isEye = inEyeCol && !over && baseRow == EYE_ROW + gaze
                val movedEye = inEyeCol && !over && baseRow == EYE_ROW && gaze != 0
                val paper = if (isEye) !blink else if (movedEye) false else pixel == 'o' && !(blink && inEyeCol)
                rect(canvas, x, y, 1.0, 1.0, if (paper) look.paper else look.ink)
                if (pixel == '_') rect(canvas, x, y + 0.3, 1.0, 0.4, look.paper)
                // The tiny smile: the outer half of each pixel a little higher than the inner.
                if (pixel == '(' || pixel == ')') {
                    val outer = if (pixel == '(') x else x + 0.5
                    val inner = if (pixel == '(') x + 0.5 else x
                    rect(canvas, outer, y + 0.15, 0.5, 0.4, look.paper)
                    rect(canvas, inner, y + 0.45, 0.5, 0.4, look.paper)
                }
            }
        }
        val right = fieldW - 4
        digits.setLength(0)
        appendPadded(digits, score)
        write(canvas, digits, right, 4.0, 1.0, if (game.newBest || (running && score > game.best && game.best > 0)) look.red else look.ink)
        bestLine.setLength(0)
        bestLine.append("BEST ")
        appendPadded(bestLine, game.best)
        write(canvas, bestLine, right, 11.0, 0.5, look.ink, 0.5)

        // The words at the start, and at the end once the picture has held still.
        var count = 0
        for (w in words) w.setLength(0)
        if (game.phase == GamePhase.READY) {
            words[0].append("RUN LIBRI RUN"); wordSizes[0] = 0.75
            words[1].append("TAP TO START"); wordSizes[1] = 0.5
            count = 2
        } else if (over && game.since >= HIT_FREEZE) {
            if (game.newBest) {
                words[0].append("NEW BEST"); wordSizes[0] = 1.0
                words[1].append("SCORE ").append(score); wordSizes[1] = 0.5
            } else {
                words[0].append("SCORE ").append(score); wordSizes[0] = 1.0
                words[1].append("BEST ").append(game.best); wordSizes[1] = 0.5
            }
            words[2].append("TAP TO RUN"); wordSizes[2] = 0.5
            count = 3
        }
        if (count > 0) {
            val boxW = 66.0
            var boxH = 5.0
            for (i in 0 until count) boxH += 5 * wordSizes[i] + 3.5
            val x = (fieldW - boxW) / 2
            val y = 24.0
            rect(canvas, x - 1, y - 1, boxW + 2, boxH + 2, look.ink)
            rect(canvas, x, y, boxW, boxH, look.paper)
            var ty = y + 4
            for (i in 0 until count) {
                val text = words[i]
                val size = wordSizes[i]
                write(canvas, text, x + boxW / 2 + ((text.length * 6 - 1) * size) / 2, ty, size, look.ink)
                ty += 5 * size + 3.5
            }
        }
    }

    /** heightAt's arc without boxing a Double? every frame. */
    private fun heightIn(air: Double): Double {
        val t = min(1.0, max(0.0, air / JUMP_TIME))
        return 4 * JUMP_HEIGHT * t * (1 - t)
    }
}
