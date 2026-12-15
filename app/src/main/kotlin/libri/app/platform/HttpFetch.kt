package libri.app.platform

import libri.core.Updates
import libri.core.dict.FetchLike
import libri.core.dict.FetchResult
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Libri's only network: a plain GET to look up a selected word (while that setting is on), and to ask GitHub for the
 * newest release ([libri.core.Updates.LATEST], no other address there) when the reader taps Check for updates. No
 * cookies, no referrer; a User-Agent naming Libri, as Wikimedia asks of API clients. Every status comes back with its
 * body; an unreachable site throws IOException, a timeout InterruptedIOException. Blocks: off the main thread.
 */
object HttpFetch : FetchLike {
    private val allowed = Regex("^https://([a-z-]+\\.)?(wiktionary\\.org|dexonline\\.ro)/")

    /**
     * Redirects are followed here, each address through the same check, never by the connection itself: it would follow
     * one to any host.
     */
    override fun get(url: String, headers: Map<String, String>, timeoutMs: Long): FetchResult {
        var address = url
        repeat(MOST_REDIRECTS + 1) {
            if (address != Updates.LATEST && !allowed.containsMatchIn(address)) throw IOException("Libri only asks the dictionaries and its releases.")
            val connection = URL(address).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = timeoutMs.toInt()
                connection.readTimeout = timeoutMs.toInt()
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.setRequestProperty("User-Agent", "Libri (an ebook reader for Android)")
                for ((k, v) in headers) connection.setRequestProperty(k, v)
                val status = connection.responseCode
                val to = connection.getHeaderField("Location")
                if (status in 300..399 && to != null) {
                    address = URL(URL(address), to).toString()
                    return@repeat
                }
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                // At most MOST_BYTES, so a huge reply cannot fill the memory; a dictionary's page is far under it.
                val body = stream?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > MOST_BYTES) throw IOException("The answer is too large.")
                        out.write(buffer, 0, n)
                    }
                    out.toString("UTF-8")
                } ?: ""
                return FetchResult(status, body)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects.")
    }

    private const val MOST_REDIRECTS = 5
    /** The largest reply read: a Wiktionary page of a long entry is some hundreds of KB. */
    private const val MOST_BYTES = 8 * 1024 * 1024
}
