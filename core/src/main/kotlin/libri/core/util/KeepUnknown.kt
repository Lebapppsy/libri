package libri.core.util

/**
 * `next` with every field of `stored` that is not in [known] carried over, so a field a later version wrote survives
 * this version's write.
 */
fun keepUnknown(stored: Any?, next: Map<String, Any?>, known: Set<String>): Map<String, Any?> {
    val old = stored as? Map<*, *> ?: return next
    var out: LinkedHashMap<String, Any?>? = null
    for ((key, value) in old) {
        val k = key as? String ?: continue
        if (k in known || k in next) continue
        if (out == null) out = LinkedHashMap(next)
        out[k] = value
    }
    return out ?: next
}
