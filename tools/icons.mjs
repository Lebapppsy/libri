// Writes app/src/main/kotlin/libri/app/kit/Icons.kt from the old app's icons (src/ui/icons.ts), stroke for stroke.
// Every shape becomes plain absolute moves, lines and cubic curves (circles, rects, arcs and quadratics converted
// here), so the app needs no SVG path parser. Run from the repository's top: node native/tools/icons.mjs
import { writeFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import { join } from 'node:path';

const root = join(import.meta.dirname, '..', '..');
const { ICONS } = await import(pathToFileURL(join(root, 'src/ui/icons.ts')).href);

const r3 = (n) => Number(n.toFixed(3));

/** An SVG path's data as [command, ...numbers] with only M, L, C and Z, all absolute. */
function normalize(d) {
  const tokens = d.match(/[a-zA-Z]|-?(?:\d+\.?\d*|\.\d+)(?:e-?\d+)?/g) ?? [];
  const out = [];
  let i = 0;
  let cmd = '';
  let x = 0, y = 0, sx = 0, sy = 0;
  let lastC = null; // the last cubic's second control point, for S
  let lastQ = null; // the last quadratic's control point, for T
  const num = () => Number(tokens[i++]);
  const isNum = () => i < tokens.length && !/^[a-zA-Z]$/.test(tokens[i]);
  while (i < tokens.length) {
    if (/^[a-zA-Z]$/.test(tokens[i])) cmd = tokens[i++];
    const rel = cmd === cmd.toLowerCase();
    const C = cmd.toUpperCase();
    const bx = rel ? x : 0, by = rel ? y : 0;
    if (C === 'Z') {
      out.push(['Z']);
      x = sx; y = sy; lastC = lastQ = null;
      continue;
    }
    if (C === 'M') {
      x = bx + num(); y = by + num(); sx = x; sy = y;
      out.push(['M', x, y]);
      cmd = rel ? 'l' : 'L';
      lastC = lastQ = null;
      continue;
    }
    if (C === 'L') { x = bx + num(); y = by + num(); out.push(['L', x, y]); lastC = lastQ = null; }
    else if (C === 'H') { x = (rel ? x : 0) + num(); out.push(['L', x, y]); lastC = lastQ = null; }
    else if (C === 'V') { y = (rel ? y : 0) + num(); out.push(['L', x, y]); lastC = lastQ = null; }
    else if (C === 'C') {
      const x1 = bx + num(), y1 = by + num(), x2 = bx + num(), y2 = by + num();
      x = bx + num(); y = by + num();
      out.push(['C', x1, y1, x2, y2, x, y]); lastC = [x2, y2]; lastQ = null;
    } else if (C === 'S') {
      const x1 = lastC ? 2 * x - lastC[0] : x, y1 = lastC ? 2 * y - lastC[1] : y;
      const x2 = bx + num(), y2 = by + num();
      x = bx + num(); y = by + num();
      out.push(['C', x1, y1, x2, y2, x, y]); lastC = [x2, y2]; lastQ = null;
    } else if (C === 'Q' || C === 'T') {
      let qx, qy;
      if (C === 'Q') { qx = bx + num(); qy = by + num(); } else { qx = lastQ ? 2 * x - lastQ[0] : x; qy = lastQ ? 2 * y - lastQ[1] : y; }
      const ex = bx + num(), ey = by + num();
      out.push(['C', x + (2 / 3) * (qx - x), y + (2 / 3) * (qy - y), ex + (2 / 3) * (qx - ex), ey + (2 / 3) * (qy - ey), ex, ey]);
      x = ex; y = ey; lastQ = [qx, qy]; lastC = null;
    } else if (C === 'A') {
      const rx = num(), ry = num(), rot = num(), large = num(), sweep = num();
      const ex = bx + num(), ey = by + num();
      for (const c of arcToCubics(x, y, rx, ry, rot, large, sweep, ex, ey)) out.push(c);
      x = ex; y = ey; lastC = lastQ = null;
    } else throw new Error(`unknown path command ${cmd} in ${d}`);
    if (!isNum() && i < tokens.length && !/^[a-zA-Z]$/.test(tokens[i])) throw new Error(`bad path ${d}`);
  }
  return out;
}

/** An elliptical arc as cubic curves (the endpoint parameterization of SVG 1.1, F.6). */
function arcToCubics(x1, y1, rx, ry, rotDeg, large, sweep, x2, y2) {
  if (rx === 0 || ry === 0 || (x1 === x2 && y1 === y2)) return [['L', x2, y2]];
  rx = Math.abs(rx); ry = Math.abs(ry);
  const phi = (rotDeg * Math.PI) / 180;
  const cos = Math.cos(phi), sin = Math.sin(phi);
  const dx = (x1 - x2) / 2, dy = (y1 - y2) / 2;
  const x1p = cos * dx + sin * dy, y1p = -sin * dx + cos * dy;
  const lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
  if (lambda > 1) { rx *= Math.sqrt(lambda); ry *= Math.sqrt(lambda); }
  const sign = large === sweep ? -1 : 1;
  const num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p;
  const den = rx * rx * y1p * y1p + ry * ry * x1p * x1p;
  const coef = sign * Math.sqrt(Math.max(0, num / den));
  const cxp = (coef * rx * y1p) / ry, cyp = (-coef * ry * x1p) / rx;
  const cx = cos * cxp - sin * cyp + (x1 + x2) / 2, cy = sin * cxp + cos * cyp + (y1 + y2) / 2;
  const angle = (ux, uy, vx, vy) => {
    const a = Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy);
    return a;
  };
  const t1 = angle(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry);
  let dt = angle((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry);
  if (!sweep && dt > 0) dt -= 2 * Math.PI;
  else if (sweep && dt < 0) dt += 2 * Math.PI;
  const parts = Math.ceil(Math.abs(dt) / (Math.PI / 2));
  const step = dt / parts;
  const k = (4 / 3) * Math.tan(step / 4);
  const out = [];
  let t = t1;
  const point = (a) => [cx + rx * Math.cos(a) * cos - ry * Math.sin(a) * sin, cy + rx * Math.cos(a) * sin + ry * Math.sin(a) * cos];
  const deriv = (a) => [-rx * Math.sin(a) * cos - ry * Math.cos(a) * sin, -rx * Math.sin(a) * sin + ry * Math.cos(a) * cos];
  for (let p = 0; p < parts; p++) {
    const a = t, b = t + step;
    const [ax, ay] = point(a), [bx2, by2] = point(b);
    const [dax, day] = deriv(a), [dbx, dby] = deriv(b);
    out.push(['C', ax + k * dax, ay + k * day, bx2 - k * dbx, by2 - k * dby, bx2, by2]);
    t = b;
  }
  const last = out[out.length - 1];
  last[5] = x2; last[6] = y2;
  return out;
}

function circle(cx, cy, r) {
  return [['M', cx + r, cy], ...arcToCubics(cx + r, cy, r, r, 0, 0, 1, cx - r, cy), ...arcToCubics(cx - r, cy, r, r, 0, 0, 1, cx + r, cy), ['Z']];
}

function rect(x, y, w, h, rx, ry) {
  if (!rx && !ry) return [['M', x, y], ['L', x + w, y], ['L', x + w, y + h], ['L', x, y + h], ['Z']];
  rx = Math.min(rx || ry, w / 2); ry = Math.min(ry || rx, h / 2);
  return normalize(`M${x + rx} ${y}H${x + w - rx}A${rx} ${ry} 0 0 1 ${x + w} ${y + ry}V${y + h - ry}A${rx} ${ry} 0 0 1 ${x + w - rx} ${y + h}H${x + rx}A${rx} ${ry} 0 0 1 ${x} ${y + h - ry}V${y + ry}A${rx} ${ry} 0 0 1 ${x + rx} ${y}Z`);
}

const n = (attrs, key, fallback = 0) => (attrs[key] === undefined ? fallback : Number(attrs[key]));

/** One shape as the app's compact form: flags, then the commands. f fills, s strokes, r round ends and corners, w a line width. */
function shape([tag, attrs]) {
  let cmds;
  if (tag === 'path') cmds = normalize(attrs.d);
  else if (tag === 'circle') cmds = circle(n(attrs, 'cx'), n(attrs, 'cy'), n(attrs, 'r'));
  else if (tag === 'rect') cmds = rect(n(attrs, 'x'), n(attrs, 'y'), n(attrs, 'width'), n(attrs, 'height'), n(attrs, 'rx'), n(attrs, 'ry'));
  else throw new Error(`unknown shape ${tag}`);
  const fill = attrs.fill !== undefined && attrs.fill !== 'none';
  const stroke = attrs.stroke !== 'none';
  const round = attrs['stroke-linecap'] === 'round' || attrs['stroke-linejoin'] === 'round';
  let flags = `${fill ? 'f' : ''}${stroke ? 's' : ''}${round ? 'r' : ''}`;
  if (attrs['stroke-width'] !== undefined) flags += `w${attrs['stroke-width']}`;
  const body = cmds.map(([c, ...v]) => c + v.map((x) => String(r3(x))).join(' ')).join('');
  return `${flags}:${body}`;
}

const enumName = (name) => name[0].toUpperCase() + name.slice(1);
// The Aa is a filled outline edged in its own ink (base.css .icon-textSize > path: stroke, 0.55 wide, round joins).
const styled = (name, drawing) => (name === 'textSize' ? drawing.map(([tag, attrs]) => [tag, { ...attrs, stroke: 'currentColor', 'stroke-width': '0.55', 'stroke-linejoin': 'round' }]) : drawing);
const lines = Object.entries(ICONS).map(([name, drawing]) => `    ${enumName(name)}("${styled(name, drawing).map(shape).join('|')}"),`);
const kt = `package libri.app.kit

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/*
 * Written by native/tools/icons.mjs from the old app's src/ui/icons.ts: do not edit by hand, run the tool.
 */

/**
 * The app's icons: the old app's set, carried over stroke for stroke (the sharp set of 2026-11-27, most drawn after
 * Lucide's shapes, whose ISC notice ships in assets/licenses). Each is a few shapes on a 24 x 24 grid, drawn in the
 * palette's ink with 2 dp lines that keep their width at any size, square ends and mitred corners; a shape may fill, or
 * round its ends, or take its own line width.
 */
enum class Icon(private val shapes: String) {
${lines.join('\n')}
    ;

    /** The shapes as paths on the 24 grid, made on first use. */
    internal val paths: List<IconShape> by lazy { IconShape.parse(shapes) }
}

/** One shape of an icon: its path on the 24 grid and how it is drawn. */
class IconShape(val path: Path, val fill: Boolean, val stroke: Boolean, val round: Boolean, val width: Float) {
    companion object {
        /** The compact form icons.mjs writes: shapes split by "|", each "flags:commands" with M, L, C and Z only. */
        fun parse(all: String): List<IconShape> = all.split('|').map { one ->
            val colon = one.indexOf(':')
            val flags = one.substring(0, colon)
            val path = Path()
            val body = one.substring(colon + 1)
            var i = 0
            val v = FloatArray(6)
            while (i < body.length) {
                val c = body[i++]
                val count = when (c) { 'M', 'L' -> 2; 'C' -> 6; else -> 0 }
                for (k in 0 until count) {
                    var j = i
                    while (j < body.length && (body[j] == '-' || body[j] == '.' || body[j].isDigit() || body[j] == 'e')) {
                        if (j > i && body[j] == '-' && body[j - 1] != 'e') break
                        j++
                    }
                    v[k] = body.substring(i, j).toFloat()
                    i = j
                    if (i < body.length && body[i] == ' ') i++
                }
                when (c) {
                    'M' -> path.moveTo(v[0], v[1])
                    'L' -> path.lineTo(v[0], v[1])
                    'C' -> path.cubicTo(v[0], v[1], v[2], v[3], v[4], v[5])
                    'Z' -> path.close()
                }
            }
            val w = flags.indexOf('w')
            IconShape(path, 'f' in flags.substringBefore('w'), 's' in flags.substringBefore('w'), 'r' in flags.substringBefore('w'),
                if (w >= 0) flags.substring(w + 1).toFloat() else 2f)
        }
    }
}

/**
 * An icon as a Drawable, sized \`sizeDp\` square, in one color. Its lines are 2 dp (or the shape's own width) whatever
 * the size, as the old app's (vector-effect: non-scaling-stroke).
 */
class IconDrawable(val icon: Icon, color: Int, private val density: Float, val sizeDp: Float = 24f) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val placed = Path()
    private val matrix = android.graphics.Matrix()

    var color: Int
        get() = paint.color
        set(value) { paint.color = value; invalidateSelf() }

    override fun getIntrinsicWidth(): Int = (sizeDp * density + 0.5f).toInt()
    override fun getIntrinsicHeight(): Int = (sizeDp * density + 0.5f).toInt()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val scale = minOf(b.width(), b.height()) / 24f
        matrix.setScale(scale, scale)
        matrix.postTranslate(b.left + (b.width() - 24f * scale) / 2f, b.top + (b.height() - 24f * scale) / 2f)
        for (s in icon.paths) {
            placed.set(s.path)
            placed.transform(matrix)
            if (s.fill) {
                paint.style = Paint.Style.FILL
                canvas.drawPath(placed, paint)
            }
            if (s.stroke) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = s.width * density
                paint.strokeCap = if (s.round) Paint.Cap.ROUND else Paint.Cap.BUTT
                paint.strokeJoin = if (s.round) Paint.Join.ROUND else Paint.Join.MITER
                paint.strokeMiter = 4f
                canvas.drawPath(placed, paint)
            }
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in the platform") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
`;
writeFileSync(join(root, 'native/app/src/main/kotlin/libri/app/kit/Icons.kt'), kt);
console.log(`${Object.keys(ICONS).length} icons written`);
