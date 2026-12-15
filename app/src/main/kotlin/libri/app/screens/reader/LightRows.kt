package libri.app.screens.reader

import android.content.Context
import android.widget.LinearLayout
import libri.app.kit.Icon
import libri.app.kit.Slider
import libri.app.kit.Strings
import libri.app.kit.Switch
import libri.app.kit.libri
import libri.app.kit.sliderRow
import libri.app.shell.MainActivity
import libri.core.reader.AppSettings
import libri.core.reader.FIRST_WARMTH
import libri.core.reader.nightLightOf
import libri.core.reader.withNightLight

/**
 * The Light sheet's two rows: brightness with an Auto switch, and the night light (one level for light colors, one for
 * dark), on at FIRST_WARMTH the first time. `change` saves new settings and applies them.
 */
internal fun lightRows(host: MainActivity, context: Context, change: (AppSettings) -> Unit): Pair<LinearLayout, LinearLayout> {
    val app = context.libri
    val s = app.settings
    val phone = Switch(context, Strings.Reader.AUTO).apply { contentDescription = Strings.Reader.AUTO_BRIGHTNESS }
    val slider = Slider(context).apply { contentDescription = Strings.Reader.BRIGHTNESS }
    // Under Auto, the level last set by hand, so turning Auto off keeps it.
    slider.value = s.brightness ?: s.brightnessHand
    phone.on = s.brightness == null
    slider.onMove { v ->
        phone.on = false
        app.platform.system.setBrightness(v.coerceAtLeast(0.01).toFloat())
    }
    slider.onDone { v -> change(app.settings.copy(brightness = v.coerceAtLeast(0.01), brightnessHand = v.coerceAtLeast(0.01))) }
    phone.onChange { on -> change(app.settings.copy(brightness = if (on) null else slider.value.coerceAtLeast(0.01))) }

    val dark = app.palette.dark
    val now = nightLightOf(s.nightLights, dark)
    val warmth = Slider(context).apply { contentDescription = Strings.Reader.NIGHT_LIGHT }
    warmth.value = (if (now.on) now.level else 0) / 100.0
    val onOff = Switch(context, Strings.Reader.ON).apply { contentDescription = Strings.Reader.NIGHT_LIGHT }
    onOff.on = now.on && now.level > 0
    fun save(on: Boolean, level: Int) {
        change(app.settings.copy(nightLights = withNightLight(app.settings.nightLights, dark, on = on, level = level)))
        host.paintNightLight()
    }
    warmth.onMove { v -> onOff.on = v > 0; host.paintNightLight(Math.round(v * 100).toInt()) }
    warmth.onDone { v -> val level = Math.round(v * 100).toInt(); save(level > 0, level) }
    onOff.onChange { on ->
        val light = nightLightOf(app.settings.nightLights, dark)
        val level = if (on) (if (light.level > 0) light.level else FIRST_WARMTH) else light.level
        warmth.value = (if (on) level else 0) / 100.0
        save(on, level)
    }
    return sliderRow(context, slider, phone, Icon.Sun) to sliderRow(context, warmth, onOff, Icon.Sleep)
}
