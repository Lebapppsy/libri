package libri.app.shell

/**
 * The words for a failure the reader sees: an IllegalStateException's message (the app's `error(Strings…)` and core's
 * sentences are made to be read), else `fallback`. Never another exception's words: they mean nothing to a reader.
 */
fun said(e: Throwable, fallback: String): String =
    if (e is IllegalStateException) e.message?.takeIf { it.isNotBlank() } ?: fallback else fallback
