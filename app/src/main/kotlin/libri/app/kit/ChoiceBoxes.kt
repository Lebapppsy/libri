package libri.app.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeProvider
import kotlin.math.ceil

/**
 * Choices in rows (the sort and filter sheet), drawn as one view: every box a raised pill, the chosen one pressed in. A
 * box may carry a count, after its name in two columns or fewer, under it in more. With [multi] on, any number are
 * [chosen], each with a tick, and a tap turns one on or off.
 */
class ChoiceBoxes(context: Context, private val columns: Int) : View(context) {
    class Choice(val label: String, val count: Int? = null, val icon: Icon? = null)

    private var choices: List<Choice> = emptyList()
    var selected = -1
        set(value) { field = value; invalidate() }
    /** The chosen box's arrow: true up, false down, null none. */
    var arrowUp: Boolean? = null
        set(value) { field = value; invalidate() }
    /** Many boxes may be chosen at once: [chosen] holds them, and a tap turns one on or off. */
    var multi = false
    var chosen: Set<Int> = emptySet()
        set(value) { field = value; invalidate() }
    private var pick: ((Int) -> Unit)? = null
    private var pressed = -1
    private val name = textPaint(context, Tokens.KEY_TEXT, 500)
    private val count = textPaint(context, Tokens.SMALL)
    private val icons = HashMap<Icon, Drawable>()
    private val density = resources.displayMetrics.density
    private val room = ceil(Surface.margin(Tokens.LIFT_KEY_WIDE * density)).toInt()
    private val rooms = Room(room)
    private val gap = Tokens.GAP * density

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    override fun setLayoutParams(params: ViewGroup.LayoutParams) {
        rooms.grow(params)
        super.setLayoutParams(params)
    }

    fun show(choices: List<Choice>) {
        this.choices = choices
        requestLayout()
        invalidate()
        targets.changed()
    }

    fun onPick(action: (Int) -> Unit) { pick = action }

    private val rows get() = ceil(choices.size / columns.toFloat()).toInt()
    /** The counts after the names on one line, whatever the columns (the file types: "✓ EPUB 42"). */
    var countsAfter = false
        set(value) { field = value; requestLayout(); invalidate() }

    /** Whether the counts stand under the names (three columns or more) rather than after them. */
    private val stacked get() = columns > 2 && !countsAfter && choices.any { it.count != null }
    private val boxH get() = Tokens.dp(context, if (stacked) 56f else Tokens.TOUCH)
    private val boxW get() = (width - 2 * room - gap * (columns - 1)) / columns

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (rows * boxH + (rows - 1).coerceAtLeast(0) * gap).toInt() + 2 * room)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val i = at(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = i; if (i >= 0) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); invalidate() }
            MotionEvent.ACTION_UP -> {
                if (i == pressed && i >= 0) choose(i)
                pressed = -1
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
        }
        return true
    }

    private fun choose(i: Int) {
        if (multi) chosen = if (i in chosen) chosen - i else chosen + i else selected = i
        pick?.invoke(i)
    }

    /** Each box is a node of its own to TalkBack, its count read after its name. */
    private val targets = DrawnTargets(this, object : DrawnTargets.Targets {
        override fun count() = choices.size
        override fun label(i: Int) = choices[i].let { c -> if (c.count != null) "${c.label}, ${c.count}" else c.label }
        override fun bounds(i: Int, out: Rect) {
            val x = room + (i % columns) * (boxW + gap)
            val y = room + (i / columns) * (boxH + gap)
            out.set(x.toInt(), y.toInt(), (x + boxW).toInt(), (y + boxH).toInt())
        }
        override fun role(i: Int) = if (multi) Part.ROLE_CHECKBOX else Part.ROLE_RADIO
        override fun checked(i: Int) = if (multi) i in chosen else i == selected
        override fun pick(i: Int): Boolean { choose(i); return true }
        override fun hostRole() = "android.widget.RadioGroup"
    })

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = targets

    override fun dispatchHoverEvent(event: MotionEvent): Boolean = targets.hover(event) || super.dispatchHoverEvent(event)

    private fun at(x: Float, y: Float): Int {
        val col = ((x - room) / (boxW + gap)).toInt().coerceIn(0, columns - 1)
        val row = ((y - room) / (boxH + gap)).toInt().coerceAtLeast(0)
        val i = row * columns + col
        return if (i in choices.indices) i else -1
    }

    override fun onDraw(canvas: Canvas) {
        val p = context.libri.palette
        val w = boxW
        val h = boxH.toFloat()
        choices.forEachIndexed { i, c ->
            val x = room + (i % columns) * (w + gap)
            val y = room + (i / columns) * (h + gap)
            val on = if (multi) i in chosen else i == selected
            // A choice of many stands raised, its tick saying which; the chosen one of a choice of one is pressed in (Chosen).
            val chosen = on && !multi
            Surface.shared.draw(canvas, x, y, w, h, h / 2, Tokens.LIFT_KEY_WIDE * density, if (chosen || i == pressed) -1f else 1f, p, density)
            if (chosen) Chosen.box(canvas, x, y, w, h, h / 2, p, density)
            val fg = if (chosen) Chosen.on(p) else if (on) p.accent else p.muted
            name.color = fg
            name.typeface = context.libri.type.ui(if (on) Chosen.WEIGHT else 500)
            val fm = name.fontMetrics
            val arrow = if (on) arrowUp else null
            val arrowW = if (arrow != null) Tokens.dpf(context, 16f) else 0f
            val icon = c.icon ?: if (multi && on) Icon.Check else null
            val iconW = if (icon != null) Tokens.dpf(context, 22f) else 0f
            count.fontFeatureSettings = "'tnum'"
            val n = c.count?.toString()
            val after = if (n != null && !stacked) Tokens.dpf(context, 6f) + count.measureText(n) else 0f
            // Narrow boxes (five in a row) keep less room at their ends, so a short word is not cut.
            val pad = if (columns >= 4) Tokens.dpf(context, 4f) else Tokens.dpf(context, 12f)
            val label = TextUtils.ellipsize(c.label, name, w - pad * 2 - arrowW - iconW - after, TextUtils.TruncateAt.END).toString()
            val tw = name.measureText(label) + arrowW + iconW + after
            var tx = x + (w - tw) / 2
            val baseline = if (stacked) y + h / 2 - Tokens.dpf(context, 2f) else y + h / 2 - (fm.ascent + fm.descent) / 2
            icon?.let { ic ->
                val d = icons.getOrPut(ic) { ic.drawable(context, fg, 18f) }
                d.setTint(if (on && !chosen) p.accent else fg)
                canvas.save()
                canvas.translate(tx, y + (h - d.bounds.height()) / 2)
                d.draw(canvas)
                canvas.restore()
                tx += iconW
            }
            canvas.drawText(label, tx, baseline, name)
            if (arrow != null) {
                val ic = if (arrow) Icon.ArrowUp else Icon.ArrowDown
                val d = icons.getOrPut(ic) { ic.drawable(context, fg, 14f) }
                d.setTint(if (chosen) fg else p.accent)
                canvas.save()
                canvas.translate(tx + name.measureText(label) + Tokens.dpf(context, 2f), y + (h - d.bounds.height()) / 2)
                d.draw(canvas)
                canvas.restore()
            }
            if (n != null) {
                count.color = if (chosen) fg else if (on) p.ink else p.muted
                if (stacked) {
                    val cfm = count.fontMetrics
                    canvas.drawText(n, tx + (name.measureText(label) - count.measureText(n)) / 2, y + h / 2 + Tokens.dpf(context, 4f) - cfm.ascent, count)
                } else {
                    canvas.drawText(n, tx + name.measureText(label) + arrowW + Tokens.dpf(context, 6f), baseline, count)
                }
            }
        }
    }
}
