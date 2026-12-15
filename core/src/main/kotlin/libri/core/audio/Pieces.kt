package libri.core.audio

/**
 * Samples `from` until `until` cut into `count` nearly equal pieces, one decoding thread each: their start and end, in
 * order. An empty piece is left out, so no thread starts for it.
 */
fun pieces(from: Int, until: Int, count: Int): List<IntArray> {
    val n = maxOf(1, count)
    val each = (until - from + n - 1) / n
    return (0 until n).map { k -> val a = from + k * each; intArrayOf(a, minOf(until, a + each)) }.filter { it[1] > it[0] }
}
