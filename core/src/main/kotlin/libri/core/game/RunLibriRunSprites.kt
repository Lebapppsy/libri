package libri.core.game

import kotlin.math.ceil
import kotlin.math.floor

/*
 * Run Libri Run's pictures as data: Libri's frames, the things in the way, and the score's letters. One drawn pixel is
 * one field unit; the punctuation is traced from Literata Bold onto half units. Kept beside the rules so their tests can
 * hold the two together.
 */

/** Device pixels to a unit, and how many units then show across. */
data class Field(val unit: Int, val fieldW: Int)

/** The whole number of device pixels a unit gets on a canvas this big. */
fun fitField(widthPx: Int, heightPx: Int): Field {
    val unit = maxOf(1, floor(minOf(widthPx, heightPx).toDouble() / FIELD_H).toInt())
    return Field(unit, ceil(widthPx.toDouble() / unit).toInt())
}

/**
 * Libri, 10 × 9 units, by LibriFrame: '#' ink, 'o' paper, '_' a thin paper line across the pixel's middle, '(' and ')'
 * the halves of a small smile, '.' nothing.
 */
val LIBRI_FRAMES: Map<String, Array<String>> = mapOf(
    LibriFrame.STAND to arrayOf("..######..", "..######..", "..#o##o#..", "..######..", ".###__###.", "#.######.#", "..######..", "..##..##..", "..#....#.."),
    LibriFrame.RUN1 to arrayOf("..######..", "..######..", "..#o##o#..", "..######..", ".###__###.", "#.######.#", "..######..", "..##..##..", "..#......."),
    LibriFrame.RUN2 to arrayOf("..######..", "..######..", "..#o##o#..", "..######..", "####__####", "..######..", "..######..", "..##..##..", ".......#.."),
    LibriFrame.JUMP to arrayOf("..######..", "..######..", "..#o##o#..", "#.######.#", ".###()###.", "..######..", "..######..", "..##..##..", "..#....#.."),
    LibriFrame.HIT to arrayOf("..######..", "..######..", "..#o##o#..", "..######..", ".###oo###.", "#.##oo##.#", "..######..", "..##..##..", "..#....#.."),
)

/** A sprite rectangle's color: the theme's ink, its paper, or the red (the accent). */
object Tone {
    const val INK = "ink"
    const val PAPER = "paper"
    const val RED = "red"
}

/** x, y, width, height in units (x from the thing's left, y from the line, up is negative), its Tone and its strength. */
data class SpriteRect(val x: Double, val y: Double, val w: Double, val h: Double, val tone: String, val alpha: Double)

private fun r(x: Double, y: Double, w: Double, h: Double, tone: String, alpha: Double) = SpriteRect(x, y, w, h, tone, alpha)

/** A book lying down, seen from its fore edge, the pages showing at the left with `openLeft`, else at the right. */
private fun lying(x: Double, top: Double, w: Double, tone: String, openLeft: Boolean): List<SpriteRect> {
    val pagesX = if (openLeft) x else x + 1.5
    return listOf(
        r(x, top, w, 3.5, tone, 1.0), r(pagesX, top + 0.75, w - 1.5, 2.0, Tone.PAPER, 1.0),
        r(pagesX, top + 1.5, w - 1.5, 0.25, Tone.INK, 0.35), r(pagesX, top + 2.1, w - 1.5, 0.25, Tone.INK, 0.2),
    )
}

/** A book on end, seen from its spine. */
private fun standing(x: Double, h: Double, tone: String): List<SpriteRect> = listOf(
    r(x, -h, 4.0, h, tone, 1.0), r(x, -h, 0.5, 0.5, Tone.PAPER, 1.0), r(x + 3.5, -h, 0.5, 0.5, Tone.PAPER, 1.0),
    r(x, -h + 1.5, 4.0, 0.5, Tone.PAPER, 0.6), r(x, -h + 2.5, 4.0, 0.25, Tone.PAPER, 0.4), r(x, -2.0, 4.0, 0.5, Tone.PAPER, 0.6), r(x, -3.0, 4.0, 0.25, Tone.PAPER, 0.4),
)

private val QUOTES = arrayOf(
    "###...###.", "####.#####", "####.#####", "####..####",
    "..##...###", ".##....##.", "##....##..", "......#...",
)
private val BANG = arrayOf(
    "####.", "#####", "#####", "#####", "####.", "####.", ".###.", ".###.", ".###.",
    ".###.", ".###.", ".###.", "..#..", ".....", ".###.", "#####", "#####", "####.",
)
private val QUEST = arrayOf(
    "..########..", ".##########.", "###....#####", "####....####", "####...#####", ".......#####",
    "......#####.", ".....#####..", "....#####...", "....####....", "....###.....", "....###.....",
    "....##......", "............", "....###.....", "...#####....", "...#####....", "...####.....",
)
private val COMMA = arrayOf(
    ".###.", "#####", "#####", "#####", "..##.", "..##.", ".##..", "##...",
)
private val SEMI = arrayOf(
    "..#..", "####.", "#####", "#####", "####.", ".....", ".....", ".....", ".....",
    ".....", ".###.", "#####", "#####", "#####", "..##.", "..##.", ".##..", "##...",
)
private val STAR = arrayOf(
    "....##....", ".#..##....", "###.##.###", "#########.", "...####...",
    ".#######..", "#########.", "###.##.##.", "...###....", "....##....",
)
private val AMP = arrayOf(
    "....#######.........", "...####.###.........", "..####...###........",
    "..###....###........", "..####...###........", "..####...##.....##..",
    "..#########...#####.", "...######....#######", "....#####....##.###.",
    "..########..##...##.", ".####.#####.##......", "####...#######......",
    "####....#####.......", "####.....#####......", "####......#####.....",
    "#####....###########", ".##########.#######.", "..########....####..",
)
private val ELLIPSIS = arrayOf(
    "####...####...####.", "#####..#####..#####",
    "#####..#####..#####", "####...####...####.",
)

/** A mark's rectangles from its drawing ('#' ink, half a unit a cell), its foot at its box's height above the line. */
private fun drawn(kind: String, rows: Array<String>): List<SpriteRect> {
    val rects = ArrayList<SpriteRect>()
    val top = -(THINGS.getValue(kind).bottom + rows.size / 2.0)
    rows.forEachIndexed { row, cells ->
        var start = -1
        for (c in 0..cells.length) {
            val on = c < cells.length && cells[c] == '#'
            if (on && start < 0) start = c
            if (!on && start >= 0) {
                rects += r(start / 2.0, top + row / 2.0, (c - start) / 2.0, 0.5, Tone.INK, 1.0)
                start = -1
            }
        }
    }
    return rects
}

/** Each ThingKind's picture, as rectangles drawn in order. */
val THING_RECTS: Map<String, Array<SpriteRect>> = mapOf(
    ThingKind.ONE to lying(1.0, -3.5, 8.0, Tone.INK, openLeft = false),
    ThingKind.TWO to lying(1.0, -3.5, 8.0, Tone.RED, openLeft = false) + lying(1.5, -7.0, 7.0, Tone.INK, openLeft = true),
    ThingKind.THREE to lying(1.0, -3.5, 8.0, Tone.INK, openLeft = false) + lying(1.0, -7.0, 8.0, Tone.RED, openLeft = true) + lying(1.5, -10.5, 7.0, Tone.INK, openLeft = false),
    ThingKind.UP to standing(0.0, 11.0, Tone.INK),
    ThingKind.WIDE to lying(1.0, -3.5, 10.0, Tone.INK, openLeft = false) + lying(1.5, -7.0, 9.0, Tone.RED, openLeft = true),
    ThingKind.MUG to listOf(
        r(0.0, -8.0, 7.0, 8.0, Tone.INK, 1.0), r(7.0, -6.5, 2.0, 1.0, Tone.INK, 1.0), r(8.0, -5.5, 1.0, 3.0, Tone.INK, 1.0),
        r(7.0, -2.5, 2.0, 1.0, Tone.INK, 1.0), r(1.0, -7.0, 1.0, 5.0, Tone.PAPER, 0.5), r(2.0, -11.0, 1.0, 1.5, Tone.INK, 0.3),
        r(4.0, -12.5, 1.0, 1.5, Tone.INK, 0.3),
    ),
    ThingKind.COMMA to drawn(ThingKind.COMMA, COMMA),
    ThingKind.STAR to drawn(ThingKind.STAR, STAR),
    ThingKind.ELLIPSIS to drawn(ThingKind.ELLIPSIS, ELLIPSIS),
    ThingKind.QUOTES to drawn(ThingKind.QUOTES, QUOTES),
    ThingKind.BANG to drawn(ThingKind.BANG, BANG),
    ThingKind.QUEST to drawn(ThingKind.QUEST, QUEST),
    ThingKind.SEMI to drawn(ThingKind.SEMI, SEMI),
    ThingKind.AMP to drawn(ThingKind.AMP, AMP),
).mapValues { it.value.toTypedArray() }

/** The letters the game writes, five by five, row by row. */
val GLYPHS: Map<Char, String> = mapOf(
    ' ' to ".........................",
    '0' to ".###.#...##...##...#.###.",
    '1' to "..#...##....#....#...###.",
    '2' to "####.....#.###.#....#####",
    '3' to "####.....#.###.....#####.",
    '4' to "#..#.#..#.#####...#....#.",
    '5' to "######....####.....#####.",
    '6' to ".###.#....####.#...#.###.",
    '7' to "#####....#...#...#....#..",
    '8' to ".###.#...#.###.#...#.###.",
    '9' to ".###.#...#.####....#.###.",
    'A' to ".###.#...#######...##...#",
    'B' to "####.#...#####.#...#####.",
    'C' to ".#####....#....#.....####",
    'E' to "######....####.#....#####",
    'G' to ".#####....#..###...#.####",
    'I' to ".###...#....#....#...###.",
    'J' to "..###...#....#.#..#..##..",
    'L' to "#....#....#....#....#####",
    'M' to "#...###.###.#.##...##...#",
    'N' to "#...###..##.#.##..###...#",
    'O' to ".###.#...##...##...#.###.",
    'P' to "####.#...#####.#....#....",
    'R' to "####.#...#####.#..#.#...#",
    'S' to ".#####.....###.....#####.",
    'T' to "#####..#....#....#....#..",
    'U' to "#...##...##...##...#.###.",
    'W' to "#...##...##.#.###.###...#",
)
