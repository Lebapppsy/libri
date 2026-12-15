package libri.core.reader

/*
 * The lab inks, Typed and Worn: numbers for the app's second ink shader (app/ink/Shaders.kt LAB) on a light, a dark and
 * a true-black page. Lengths are CSS px at a type size of 17, scaled with the type. An ink never colors the text.
 */

/** One lab ink on one kind of page. */
data class LabInk(
    /** How much ink at full contact. */
    val strength: Double,
    /** How thin ink looks on a dark page: 0 thin and faint, 1 full. */
    val body: Double,
    /** The least ink a letter keeps where it breaks up. */
    val floor: Double,
    /** The outline moved out by `weight × 0.22` px (in, below 0). */
    val weight: Double,
    /** The edge's ramp, `softness × 0.55` px to each side. */
    val softness: Double,
    /** The outline pushed in and out by up to `roughness × 0.25` px, by noise with cells of [roughGrain] px. */
    val roughness: Double,
    val roughGrain: Double,
    /** More ink in heavy stems than in hairlines (0 none). */
    val heavy: Double,
    /** More ink toward the baseline (0 none). */
    val foot: Double,
    /** The rim darker, the middle lighter (0 none). */
    val rim: Double,
    /** The ink breaking into grain: how dry, its grain in px, how much it follows the paper's relief. */
    val dryness: Double,
    val dryGrain: Double,
    val grip: Double,
    /** A halo of ink outside the letters: how much, how far (px), how broken up. */
    val bleed: Double = 0.0,
    val reach: Double = 0.0,
    val feather: Double = 0.0,
    /** The page lit or shaded beside the letters as if pressed in (positive) or raised. */
    val dent: Double = 0.0,
    /** The light and shade of a dent kept inside the letters: nothing lit outside them (0 none). */
    val carved: Double = 0.0,
    /** The text-to-page luminance ratio fixed in the alpha curve, 0 for the colors' own (Worn by day keeps a soft gray). */
    val fixedRatio: Double = 0.0,
)

class LabInkSet(val day: LabInk, val night: LabInk, val black: LabInk)

enum class LabPage { LIGHT, DARK, BLACK }

/** A page by its own color: black (every channel under 12), dark (luminance under 0.18) or light; unread, by the half. */
fun labPageOf(bg: String, darkHalf: Boolean): LabPage {
    if (isNearBlack(bg)) return LabPage.BLACK
    val rgb = parseRgb(bg) ?: return if (darkHalf) LabPage.DARK else LabPage.LIGHT
    return if (rgbLuminance(rgb) < 0.18) LabPage.DARK else LabPage.LIGHT
}

val LAB_INKS: Map<String, LabInkSet> = linkedMapOf(
    // A soft, rough-edged ink gone dry and grainy; on black the grain only, inside a crisp outline, no halo.
    InkKind.TYPED to LabInk(
        strength = 1.6, body = 0.0, floor = 0.0, weight = -0.45, softness = 0.35, roughness = 0.53, roughGrain = 0.30,
        heavy = 0.40, foot = 0.65, rim = 0.48, dryness = 0.80, dryGrain = 1.11, grip = 0.24,
        bleed = 0.39, reach = 0.39, feather = 0.51,
    ).let { day ->
        val night = day.copy(strength = 0.95, body = 0.10, floor = 0.52, weight = -0.35, softness = 0.18, dryness = 0.85, bleed = 0.12)
        LabInkSet(day, night, night.copy(softness = 0.10, bleed = 0.0, reach = 0.0, feather = 0.0))
    },
    // Thin letters pressed into the page, the ink in coarse grain; dark pages add a carved edge, black keeps only that.
    InkKind.WORN to LabInk(
        strength = 0.82, body = 0.0, floor = 0.0, weight = -0.27, softness = 0.31, roughness = 0.32, roughGrain = 1.5,
        heavy = 1.0, foot = 0.65, rim = 0.48, dryness = 0.80, dryGrain = 2.0, grip = 0.24,
        bleed = 0.05, reach = 0.17, feather = 0.31, dent = 0.67, fixedRatio = 0.04,
    ).let { day ->
        val night = day.copy(
            strength = 0.80, body = 0.15, floor = 0.82, weight = -0.22, softness = 0.12, heavy = 0.30, rim = 0.0, dryness = 0.30,
            bleed = 0.0, reach = 0.0, feather = 0.0, dent = 0.50, carved = 0.80, fixedRatio = 0.0,
        )
        LabInkSet(day, night, night.copy(weight = -0.20, softness = 0.08, dent = 0.0, carved = 1.0))
    },
)

/**
 * A lab ink on a kind of page at `amount` (1 as tuned, 0 clean type, up to 5/3): what makes it uneven grows with the
 * amount, slower past 1; its body and strength stay. Null for any other ink.
 */
fun labInkFor(ink: String, page: LabPage, amount: Double): LabInk? {
    val set = LAB_INKS[ink] ?: return null
    val l = when (page) { LabPage.BLACK -> set.black; LabPage.DARK -> set.night; LabPage.LIGHT -> set.day }
    val s = maxOf(0.0, amount)
    val e = if (s <= 1) s else 1 + (s - 1) * 0.4
    val grip = gripAt(l.grip, s)
    if (e == 1.0) return l.copy(grip = grip)
    return l.copy(
        weight = l.weight * e, softness = l.softness * minOf(e, 1.0), roughness = l.roughness * e, heavy = l.heavy * e,
        foot = l.foot * e, rim = l.rim * e, dryness = l.dryness * e, bleed = l.bleed * e, dent = l.dent * e, carved = l.carved * e,
        grip = grip,
    )
}
