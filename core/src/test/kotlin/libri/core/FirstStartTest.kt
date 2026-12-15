package libri.core

import libri.core.reader.BuiltInFont
import libri.core.reader.DEFAULT_SETTINGS
import libri.core.reader.firstSettings
import libri.core.reader.isNightHalf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a reader starts with on a phone where Libri has stored nothing yet. */
class FirstStartTest {
    @Test fun readsInLiterataAt18WithDropCapsJustifiedAndHyphenated() {
        val d = DEFAULT_SETTINGS
        assertEquals(BuiltInFont.LITERATA, d.font)
        assertEquals(18.0, d.fontSize, 0.0)
        assertTrue(d.dropCaps)
        assertTrue(d.justify)
        assertTrue(d.hyphenate)
    }

    // The phone's own light or dark at first; the reader's choice in Settings holds from then on.
    @Test fun startsInThePhonesOwnLightOrDark() {
        val light = firstSettings(phoneDark = false)
        val dark = firstSettings(phoneDark = true)
        assertFalse(isNightHalf(light))
        assertTrue(isNightHalf(dark))
        assertEquals(DEFAULT_SETTINGS.dayTheme, light.theme)
        assertEquals(DEFAULT_SETTINGS.nightTheme, dark.theme)
        // Nothing else differs from the defaults.
        assertEquals(DEFAULT_SETTINGS, light.copy(theme = DEFAULT_SETTINGS.theme))
        assertEquals(DEFAULT_SETTINGS, dark.copy(theme = DEFAULT_SETTINGS.theme))
    }
}
