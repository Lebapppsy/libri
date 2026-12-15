package libri.core.reader

/*
 * The two reading halves, Day and Night. A half the reader edits becomes their own theme in the themes list (id "day"
 * or "night"), made from the one in use. Which half is on is the reader's choice alone: nothing switches it by the clock
 * or the phone's dark mode.
 */

const val DAY_THEME = "day"
const val NIGHT_THEME = "night"

fun isNightHalf(s: AppSettings): Boolean = s.theme == s.nightTheme && s.nightTheme != s.dayTheme

fun halfTheme(s: AppSettings, night: Boolean): ReadingTheme = findTheme(s.themes, if (night) s.nightTheme else s.dayTheme)

fun withHalf(s: AppSettings, night: Boolean): AppSettings = s.copy(theme = if (night) s.nightTheme else s.dayTheme)

/** What a first start reads with, nothing stored yet: the defaults in the phone's own light or dark. */
fun firstSettings(phoneDark: Boolean): AppSettings = withHalf(DEFAULT_SETTINGS, phoneDark)

/** A half's page color (`bg`) or text color (`fg`, each #rrggbb) changed; the half stays on the page if it was. */
fun withHalfColors(s: AppSettings, night: Boolean, bg: String? = null, fg: String? = null): AppSettings =
    withHalfTheme(s, night) { base ->
        base.copy(bg = bg?.let { parseColor(it, base.bg) } ?: base.bg, fg = fg?.let { parseColor(it, base.fg) } ?: base.fg)
    }

/** A half's paper, size, edges or ink changed: values held in range, an unknown paper or ink ignored. */
fun withHalfLook(
    s: AppSettings,
    night: Boolean,
    paper: String? = null,
    paperScale: Int? = null,
    vignette: Int? = null,
    ink: String? = null,
    inkStrength: Int? = null,
): AppSettings = withHalfTheme(s, night) { base ->
    base.copy(
        paper = paper?.let { parsePaper(it, base.paper) } ?: base.paper,
        paperScale = paperScale?.coerceIn(50, 200) ?: base.paperScale,
        vignette = vignette?.coerceIn(0, 100) ?: base.vignette,
        ink = ink?.let { parseInk(it, base.ink) } ?: base.ink,
        inkStrength = inkStrength?.coerceIn(0, 100) ?: base.inkStrength,
    )
}

/** A half back to its built-in theme, the reader's own theme for it dropped; it stays on the page if it was. */
fun withHalfReset(s: AppSettings, night: Boolean): AppSettings {
    val own = if (night) NIGHT_THEME else DAY_THEME
    val built = if (night) DEFAULT_SETTINGS.nightTheme else DEFAULT_SETTINGS.dayTheme
    val on = s.theme == (if (night) s.nightTheme else s.dayTheme)
    return s.copy(
        themes = s.themes.filter { it.id != own },
        dayTheme = if (night) s.dayTheme else built,
        nightTheme = if (night) built else s.nightTheme,
        theme = if (on) built else s.theme,
    )
}

/**
 * The E-ink switch. On: the day half takes White's colors at full strength, no paper, ink or edges, put on the
 * page with the app's day look, and keepScreenOn off. Off: only the switch changes.
 */
fun withStillScreen(s: AppSettings, on: Boolean): AppSettings {
    if (!on) return s.copy(stillScreen = false)
    val white = BUILT_IN_THEMES.first { it.id == "light" }
    val plain = withHalfTheme(s, night = false) { base ->
        base.copy(bg = white.bg, fg = white.fg, paper = "none", ink = "none", vignette = 0, textOpacity = 100)
    }
    return withHalf(plain, night = false).copy(stillScreen = true, keepScreenOn = false, uiNight = false)
}

/** The half made the reader's own theme from the one it was, with `edit` done to it. */
private fun withHalfTheme(s: AppSettings, night: Boolean, edit: (ReadingTheme) -> ReadingTheme): AppSettings {
    val id = if (night) NIGHT_THEME else DAY_THEME
    val next = edit(halfTheme(s, night)).copy(id = id, name = if (night) "Night" else "Day", builtIn = false)
    val on = s.theme == (if (night) s.nightTheme else s.dayTheme)
    return s.copy(
        themes = s.themes.filter { it.id != id } + next,
        dayTheme = if (night) s.dayTheme else id,
        nightTheme = if (night) id else s.nightTheme,
        theme = if (on) id else s.theme,
    )
}
