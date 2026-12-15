package libri.app.kit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import libri.app.platform.Device

/**
 * Paints the one thing the whole look is made of: a rounded shape standing out of the surface or pressed into it. Every
 * key, card, well, pill and cover shadow comes from here. One runtime shader works the shadows out from the shape's
 * distance field (no offscreen picture, no blur pass), so a press is just `depth` going from +1 to -1. Where the shader
 * cannot run (software rendering crashes on runtime shaders, or a driver refuses it), plain shadow layers draw close to
 * the same picture. Cost: kit views keep their picture in a layer of their own (Part), and a scrolling cell draws
 * [picture], made once per size and theme, never [draw].
 */
class Surface private constructor() {
    /** Why the shader does not run here, for Report a problem's report: null when it does. */
    var problem: String? = null
        private set
    private val shader: RuntimeShader? =
        if (Device.emulator) { problem = "the emulator"; null }
        else try { RuntimeShader(SOURCE) } catch (e: RuntimeException) { problem = e.message ?: e.toString(); null }
    private val paint = Paint()
    private val plain = Plain()

    /** Whether the shader runs here; else the plain shadows stand in. */
    val shaded: Boolean get() = shader != null

    /**
     * Draws one shape. All lengths in px.
     *
     * @param lift how far the shape stands out when fully raised: the shadows sit this far away and are blurred 2.5 times
     *   this wide.
     * @param depth +1 raised, 0 level with the surface, -1 pressed in; anything between is a key on its way.
     */
    fun draw(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, lift: Float, depth: Float, palette: Palette, density: Float) {
        drawShape(canvas, left, top, width, height, radius, radius, lift, depth, palette, density, false)
    }

    /** The same, its left corners `radius` and its right ones `radiusRight` (the long pill's squarer end by the count well). */
    fun draw(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, radiusRight: Float, lift: Float, depth: Float, palette: Palette, density: Float) {
        drawShape(canvas, left, top, width, height, radius, radiusRight, lift, depth, palette, density, false)
    }

    /** A round part `side` across, round in every look, a square one too (the player's play key), its shadow as round. */
    fun drawRound(canvas: Canvas, left: Float, top: Float, side: Float, lift: Float, depth: Float, palette: Palette, density: Float) {
        drawShape(canvas, left, top, side, side, side / 2, side / 2, lift, depth, palette, density, false, keepRound = true)
    }

    /** As [draw], with no outline: a chosen option in a look of boxes, whose one line is the inset frame [Chosen.box]. */
    fun drawWithoutOutline(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, lift: Float, depth: Float, palette: Palette,
        density: Float) {
        drawShape(canvas, left, top, width, height, radius, radius, lift, depth, palette, density, false, outlined = false)
    }

    private fun drawShape(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius0: Float, radiusRight0: Float, lift0: Float, depth: Float, palette: Palette,
        density: Float, hollow: Boolean, keepRound: Boolean = false, outlined: Boolean = true) {
        val st = Style.of(palette.dark)
        // A hard ink shadow falls alike under every raised part, a card's: a popup or a key casts no deeper or shallower one.
        val lift = if (st.shadowInk && lift0 > 0f) Tokens.LIFT_CARD * density else lift0
        // A fully round corner (a round key, a pill's end) takes the round parts' knob; any other the corners'.
        val full = minOf(width, height) / 2f - 0.5f
        val radius = if (keepRound) radius0 else radius0 * (if (radius0 >= full) st.round else st.corners)
        val radiusRight = if (keepRound) radiusRight0 else radiusRight0 * (if (radiusRight0 >= full) st.round else st.corners)
        val dist = st.distance
        // The way the shadow falls, as (1, 1) is at 45 degrees: the drawn look.
        val dx: Float
        val dy: Float
        if (st.angle == 45f) { dx = 1f; dy = 1f } else {
            val a = Math.toRadians(st.angle.toDouble())
            dx = (Math.cos(a) * SQRT2).toFloat()
            dy = (Math.sin(a) * SQRT2).toFloat()
        }
        // The shadow never reaches past the room a part keeps for it (margin): its reach along either side and twice the
        // blur within 3.5 lifts.
        val blurK = minOf(st.blur, (3.5f - dist * maxOf(Math.abs(dx), Math.abs(dy))) / 2f)
        val depthK = depth.coerceIn(-1f, 1f).let { if (it < 0f) it * st.wells else it }
        val edgeK = st.rimWidth
        val dark = if (st.shadowInk) (((st.shade.coerceAtMost(1f) * 255).toInt() shl 24) or (palette.ink and 0xFFFFFF)) else scaled(palette.shadowDark, st.shade)
        val light = scaled(palette.shadowLight, st.glow)
        val edgeLight = scaled(palette.edgeLight, st.rim)
        val edgeShade = scaled(palette.edgeShade, st.rim)
        val s = shader
        if (s == null) {
            plain.draw(canvas, left, top, width, height, radius, radiusRight, lift, depthK, palette, density, hollow, blurK, dist, dark, light, edgeLight, edgeShade, dx, dy, edgeK)
            if (!hollow && outlined) outline(canvas, left, top, width, height, radius, radiusRight, palette, density, st)
            return
        }
        s.setFloatUniform("origin", left, top)
        s.setFloatUniform("size", width, height)
        s.setFloatUniform("radius", radius)
        s.setFloatUniform("radiusRight", radiusRight)
        s.setFloatUniform("lift", lift)
        s.setFloatUniform("depth", depthK)
        s.setFloatUniform("edge", EDGE * density * edgeK)
        s.setFloatUniform("dir", dx, dy)
        s.setFloatUniform("hollow", if (hollow) 1f else 0f)
        s.setFloatUniform("blurK", blurK)
        s.setFloatUniform("distK", dist)
        s.setColorUniform("base", palette.surface)
        s.setColorUniform("dark", dark)
        s.setColorUniform("light", light)
        s.setColorUniform("edgeLight", edgeLight)
        s.setColorUniform("edgeShade", edgeShade)
        paint.shader = s
        val m = margin(lift)
        canvas.drawRect(left - m, top - m, left + width + m, top + height + m, paint)
        if (!hollow && outlined) outline(canvas, left, top, width, height, radius, radiusRight, palette, density, st)
    }

    /**
     * Clips `canvas` to the inside of the shape [draw] makes at these numbers, within its outline: what is drawn next fills
     * the part and leaves its outline showing (a book's paper in a box, Style.pageBoxes). Save the canvas first.
     */
    fun clipInside(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius0: Float, radiusRight0: Float, palette: Palette, density: Float) {
        val st = Style.of(palette.dark)
        val full = minOf(width, height) / 2f - 0.5f
        val radius = radius0 * (if (radius0 >= full) st.round else st.corners)
        val radiusRight = radiusRight0 * (if (radiusRight0 >= full) st.round else st.corners)
        val w = if (st.outline > 0f && st.outlineStrength > 0f) maxOf(st.outline * density, 1f) else 0f
        clipRect.set(left + w, top + w, left + width - w, top + height - w)
        val r = (minOf(radius, width / 2, height / 2) - w).coerceAtLeast(0f)
        val rr = (minOf(radiusRight, width / 2, height / 2) - w).coerceAtLeast(0f)
        clipRadii[0] = r; clipRadii[1] = r; clipRadii[2] = rr; clipRadii[3] = rr; clipRadii[4] = rr; clipRadii[5] = rr; clipRadii[6] = r; clipRadii[7] = r
        clipPath.reset()
        clipPath.addRoundRect(clipRect, clipRadii, Path.Direction.CW)
        canvas.clipPath(clipPath)
    }
    private val clipPath = Path()
    private val clipRect = RectF()
    private val clipRadii = FloatArray(8)

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val outlinePath = Path()
    private val outlineRect = RectF()
    private val outlineRadii = FloatArray(8)

    /** The look's outline round a box, drawn over what is in it (a chosen part's inset frame, a picture's frame). */
    fun outlineBox(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, palette: Palette, density: Float) {
        val r = radiusOf(radius, width, height, palette)
        outline(canvas, left, top, width, height, r, r, palette, density, Style.of(palette.dark))
    }

    /** The look's outline round a part, a stroke inside the shape's edge. */
    private fun outline(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, radiusRight: Float, palette: Palette, density: Float, st: Style) {
        if (st.outline <= 0f || st.outlineStrength <= 0f) return
        val w = maxOf(st.outline * density, 1f)
        val half = w / 2f
        outlineRect.set(left + half, top + half, left + width - half, top + height - half)
        val r = (minOf(radius, width / 2, height / 2) - half).coerceAtLeast(0f)
        val rr = (minOf(radiusRight, width / 2, height / 2) - half).coerceAtLeast(0f)
        outlineRadii[0] = r; outlineRadii[1] = r; outlineRadii[2] = rr; outlineRadii[3] = rr; outlineRadii[4] = rr; outlineRadii[5] = rr; outlineRadii[6] = r; outlineRadii[7] = r
        outlinePath.reset()
        outlinePath.addRoundRect(outlineRect, outlineRadii, Path.Direction.CW)
        outlinePaint.strokeWidth = w
        // One solid gray, not the ink seen through: lines that cross would add up to a whiter spot by night.
        outlinePaint.color = lineGray(palette)
        canvas.drawPath(outlinePath, outlinePaint)
    }

    /**
     * The shadow of a raised shape as a picture for scrolling lists, the shape's own area left clear, [margin] + 1 px
     * larger on every side. A runtime shader cannot draw into a bitmap's canvas, so the shape is recorded and made a
     * hardware bitmap. Callers keep one per size and theme.
     */
    fun picture(width: Int, height: Int, radius: Float, lift: Float, palette: Palette, density: Float): Bitmap {
        val m = margin(lift).toInt() + 1
        val recording = Picture()
        val canvas = recording.beginRecording(width + 2 * m, height + 2 * m)
        drawShape(canvas, m.toFloat(), m.toFloat(), width.toFloat(), height.toFloat(), radius, radius, lift, 1f, palette, density, true)
        recording.endRecording()
        return Bitmap.createBitmap(recording)
    }

    /**
     * The same shapes with Android's own shadow layers, for where the shader cannot run. Raised: two shadows, the face,
     * the eased edge. Pressed: the face, two inner shadows thrown by a frame round it, the lip.
     */
    private class Plain {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        private val rect = RectF()
        private val shape = Path()
        private val frame = Path()
        private val radii = FloatArray(8)

        fun draw(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, radiusRight: Float, lift: Float, depth: Float, palette0: Palette,
                 density: Float, hollow: Boolean,
                 blurK: Float, dist: Float, shadowDark: Int, shadowLight: Int, edgeLight: Int, edgeShade: Int, dx: Float, dy: Float, edgeK: Float) {
            val palette = Shades(palette0.surface, shadowDark, shadowLight, edgeLight, edgeShade)
            val r = minOf(radius, width / 2, height / 2)
            val rr = minOf(radiusRight, width / 2, height / 2)
            rect.set(left, top, left + width, top + height)
            radii[0] = r; radii[1] = r; radii[2] = rr; radii[3] = rr; radii[4] = rr; radii[5] = rr; radii[6] = r; radii[7] = r
            shape.reset()
            shape.addRoundRect(rect, radii, Path.Direction.CW)
            val up = maxOf(depth, 0f)
            val down = maxOf(-depth, 0f)
            val blur = maxOf(lift * 2.1f * blurK / 1.25f, 0.5f)
            val off = lift * dist
            // The rim's light and shade run along the way the shadow falls: from the light's corner to the shade's.
            val cx = left + width / 2
            val cy = top + height / 2
            val gx = width / 2 * dx
            val gy = height / 2 * dy
            if (up > 0f) {
                fill.color = palette.surface
                fill.setShadowLayer(blur, off * up * dx, off * up * dy, scaled(palette.shadowDark, up))
                canvas.drawPath(shape, fill)
                fill.setShadowLayer(blur, -off * up * dx, -off * up * dy, scaled(palette.shadowLight, up))
                canvas.drawPath(shape, fill)
                fill.clearShadowLayer()
                if (hollow) { canvas.drawPath(shape, clear); return }
            }
            fill.color = palette.surface
            canvas.drawPath(shape, fill)
            val edge = EDGE * density * edgeK
            if (up > 0f) {
                line.strokeWidth = edge * 0.6f
                line.shader = LinearGradient(cx - gx, cy - gy, cx + gx, cy + gy,
                    intArrayOf(scaled(palette.edgeLight, up), 0, scaled(palette.edgeShade, up)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                val inset = edge * 0.3f
                // Each end its own corner, or a round rim would be drawn over the pill's squarer end.
                canvas.drawPath(rimPath(left + inset, top + inset, left + width - inset, top + height - inset, r - inset, rr - inset), line)
                line.shader = null
            }
            if (down > 0f) {
                frame.reset()
                frame.fillType = Path.FillType.EVEN_ODD
                val m = lift * 4
                frame.addRect(left - m, top - m, left + width + m, top + height + m, Path.Direction.CW)
                frame.addRoundRect(rect, radii, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(shape)
                fill.color = palette.surface
                fill.setShadowLayer(blur, lift * down * dx, lift * down * dy, scaled(palette.shadowDark, down))
                canvas.drawPath(frame, fill)
                fill.setShadowLayer(blur, -lift * down * dx, -lift * down * dy, scaled(palette.shadowLight, down))
                canvas.drawPath(frame, fill)
                fill.clearShadowLayer()
                canvas.restore()
                line.strokeWidth = edge * 0.5f
                line.shader = LinearGradient(cx - gx, cy - gy, cx + gx, cy + gy,
                    intArrayOf(scaled(palette.edgeShade, down), 0, scaled(palette.edgeLight, down)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                val out = edge * 0.25f
                canvas.drawPath(rimPath(left - out, top - out, left + width + out, top + height + out, r + out, rr + out), line)
                line.shader = null
            }
        }

        private val rim = Path()
        private val rimRect = RectF()
        private val rimRadii = FloatArray(8)

        private fun rimPath(l: Float, t: Float, r2: Float, b: Float, r: Float, rr: Float): Path {
            rimRect.set(l, t, r2, b)
            val a = maxOf(r, 0f)
            val c = maxOf(rr, 0f)
            rimRadii[0] = a; rimRadii[1] = a; rimRadii[2] = c; rimRadii[3] = c; rimRadii[4] = c; rimRadii[5] = c; rimRadii[6] = a; rimRadii[7] = a
            rim.reset()
            rim.addRoundRect(rimRect, rimRadii, Path.Direction.CW)
            return rim
        }

        private fun scaled(color: Int, k: Float): Int = ((((color ushr 24) * k).toInt().coerceIn(0, 255)) shl 24) or (color and 0xFFFFFF)

        /** The colors the plain shadows paint with, the style's strengths already in them. */
        private class Shades(val surface: Int, val shadowDark: Int, val shadowLight: Int, val edgeLight: Int, val edgeShade: Int)
    }

    private val separatorPaint = Paint()

    /**
     * The gray of the lines round a card and between its parts: the ink at the outline strength over the surface, solid
     * so lines that meet show no whiter spot.
     */
    fun lineGray(palette: Palette): Int {
        val st = Style.of(palette.dark)
        val strength = if (st.outline > 0f && st.outlineStrength > 0f) st.outlineStrength else 0.25f
        return blend(palette.surface, palette.ink, strength)
    }

    /**
     * A line between two cells of a bar or a box, from `top` to `bottom` at `x`, or across from `x` to `toX` at `top`
     * when `across`: the outline's width (1 dp at least), in the line gray.
     */
    fun separator(canvas: Canvas, x: Float, top: Float, bottom: Float, palette: Palette, density: Float, across: Boolean = false, toX: Float = 0f) {
        val st = Style.of(palette.dark)
        val w = maxOf(st.outline, 1f) * density
        separatorPaint.color = lineGray(palette)
        if (across) canvas.drawRect(x, top - w / 2, toX, top + w / 2, separatorPaint)
        else canvas.drawRect(x - w / 2, top, x + w / 2, bottom, separatorPaint)
    }

    private val washPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** A corner of `radius` on a shape `width` by `height` as the look rounds it (square in e-ink): for a fill that must meet the outline. */
    fun radiusOf(radius: Float, width: Float, height: Float, palette: Palette): Float {
        val st = Style.of(palette.dark)
        return radius * (if (radius >= minOf(width, height) / 2f - 0.5f) st.round else st.corners)
    }

    /** A flat cell's press or on state (Style.flatKeys): a wash of `color` at `amount` (0 to 1) of [WASH]. */
    fun wash(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int, amount: Float, palette: Palette) {
        if (amount <= 0f) return
        val st = Style.of(palette.dark)
        val full = minOf(right - left, bottom - top) / 2f - 0.5f
        val r = radius * (if (radius >= full) st.round else st.corners)
        washPaint.color = (((amount.coerceIn(0f, 1f) * WASH * 255).toInt()) shl 24) or (color and 0xFFFFFF)
        canvas.drawRoundRect(left, top, right, bottom, r, r, washPaint)
    }

    /** The color's alpha times `k`. */
    private fun scaled(color: Int, k: Float): Int = ((((color ushr 24) * k).toInt().coerceIn(0, 255)) shl 24) or (color and 0xFFFFFF)

    companion object {
        /** The one painter, made on first use; drawing happens on the main thread only. */
        val shared: Surface by lazy { Surface() }

        /** The eased edge's width, in dp: the light line inside a raised rim is this far in. */
        private const val EDGE = 2f

        /** A flat cell's wash at its strongest (Style.flatKeys). */
        const val WASH = 0.14f

        /** The length of (1, 1): the drawn way the shadow falls, at 45 degrees. */
        private const val SQRT2 = 1.4142135623730951

        /** The room a shape needs around itself for its shadows, in px. A parent must not clip closer than this. */
        fun margin(lift: Float): Float = lift * 3.6f

        /*
         * `box` is the distance from a point to the rounded shape, negative inside.
         * `soft` turns a distance into a soft step: 1 well inside, 0 well outside, `blur` wide.
         * Outside the shape: the dark shadow is the shape moved down-right, the light one the shape
         * moved up-left, both softened. Inside: an inner shadow is what an offset copy of the shape
         * does NOT cover. Raised gets two thin ones (the eased edge), pressed gets two wide ones and a
         * lip of half the edge round it. Colors go out premultiplied.
         */
        private const val SOURCE = """
            uniform float2 origin;
            uniform float2 size;
            uniform float radius;
            uniform float radiusRight;
            uniform float lift;
            uniform float depth;
            uniform float edge;
            uniform float hollow;
            uniform float blurK;
            uniform float distK;
            uniform float2 dir;
            layout(color) uniform half4 base;
            layout(color) uniform half4 dark;
            layout(color) uniform half4 light;
            layout(color) uniform half4 edgeLight;
            layout(color) uniform half4 edgeShade;

            // The left corners round by rl, the right ones by rr.
            float box(float2 p, float2 hs, float rl, float rr) {
                float r = p.x > 0.0 ? rr : rl;
                float2 q = abs(p) - hs + r;
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
            }
            float soft(float d, float blur) {
                return 1.0 - smoothstep(-blur, blur, d);
            }
            half4 main(float2 xy) {
                float2 hs = size * 0.5;
                float2 p = xy - origin - hs;
                float r = min(radius, min(hs.x, hs.y));
                float rr = min(radiusRight, min(hs.x, hs.y));
                float d = box(p, hs, r, rr);
                float inside = clamp(0.5 - d, 0.0, 1.0);
                float up = max(depth, 0.0);
                float down = max(-depth, 0.0);
                float2 off = dir * lift * distK;
                float blur = max(lift * blurK, 0.5);
                float lip = edge * 0.5;

                // outside: what a raised shape throws on the surface
                float sd = soft(box(p - off * up, hs, r, rr), blur) * dark.a * up;
                float sl = soft(box(p + off * up, hs, r, rr), blur) * light.a * up;
                float sa = 1.0 - (1.0 - sd) * (1.0 - sl);
                half3 shadow = mix(light.rgb, dark.rgb, sd / max(sd + sl, 0.0001));
                // a pressed shape has a thin lip instead: light below-right, shade above-left
                float ld = min(soft(box(p + dir * lip, hs, r, rr), lip) * edgeShade.a * down, 1.0);
                float ll = min(soft(box(p - dir * lip, hs, r, rr), lip) * edgeLight.a * down, 1.0);
                float la = 1.0 - (1.0 - ld) * (1.0 - ll);
                half3 lipColor = mix(edgeShade.rgb, edgeLight.rgb, ll / max(ld + ll, 0.0001));
                half4 outside = half4(shadow * sa, sa);
                outside = outside * (1.0 - la) + half4(lipColor * la, la);

                // inside: the surface itself, then what its depth adds
                half3 face = base.rgb;
                float el = (1.0 - soft(box(p - dir * edge, hs, r, rr), edge * 0.75)) * edgeLight.a * up;
                float es = (1.0 - soft(box(p + dir * edge, hs, r, rr), edge)) * edgeShade.a * up;
                face = mix(face, edgeLight.rgb, el);
                face = mix(face, edgeShade.rgb, es);
                float pd = min((1.0 - soft(box(p - off * down, hs, r, rr), blur)) * dark.a * down, 1.0);
                float pl = min((1.0 - soft(box(p + off * down, hs, r, rr), blur)) * light.a * down, 1.0);
                face = mix(face, light.rgb, pl);
                face = mix(face, dark.rgb, pd);

                float fill = inside * (1.0 - hollow);
                return half4(face * fill, fill) + outside * (1.0 - inside);
            }
        """
    }
}
