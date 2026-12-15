package libri.core.reader

/**
 * The part of a `w` × `h` page that lies flat before a curl's fold, the line `x·nx + y·ny = d0`: the corners before it
 * and the edges' crossings, at most five points. Allocation-free: called each frame of a turn.
 */
object FoldCut {
    /** Writes the points into `out` (ten floats, x then y) and gives their count, 0 when none of the page is flat. */
    fun flat(nx: Float, ny: Float, d0: Float, w: Float, h: Float, out: FloatArray): Int {
        var n = 0
        for (i in 0..3) {
            val j = (i + 1) and 3
            val xi = cornerX(i, w)
            val yi = cornerY(i, h)
            val xj = cornerX(j, w)
            val yj = cornerY(j, h)
            val si = xi * nx + yi * ny - d0
            val sj = xj * nx + yj * ny - d0
            if (si <= 0f) n = point(out, n, xi, yi)
            if ((si < 0f && sj > 0f) || (si > 0f && sj < 0f)) {
                val k = si / (si - sj)
                n = point(out, n, xi + (xj - xi) * k, yi + (yj - yi) * k)
            }
        }
        return n
    }

    private fun point(out: FloatArray, n: Int, x: Float, y: Float): Int {
        if (n >= 5) return n
        out[n * 2] = x
        out[n * 2 + 1] = y
        return n + 1
    }

    private fun cornerX(i: Int, w: Float): Float = if (i == 1 || i == 2) w else 0f
    private fun cornerY(i: Int, h: Float): Float = if (i >= 2) h else 0f
}
