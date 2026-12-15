package libri.app.screens.sync

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.util.Locale
import libri.app.kit.Confirm
import libri.app.kit.Label
import libri.app.kit.Row
import libri.app.kit.SheetPanel
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.sheetLead
import libri.app.shell.App
import libri.app.shell.Sheet
import libri.core.model.AudiobookRecord
import libri.core.model.BookRecord
import libri.core.sync.likelyAudiobooks
import libri.core.sync.likelyBooks
import libri.core.sync.titleWords

/**
 * Picks the other half of a pair: a book from the player, an audiobook from the reader, likely ones first. Picking one
 * paired already asks first; then the pairing card matches the two.
 */
class PairSheet private constructor(private val audio: AudiobookRecord?, private val book: BookRecord?) : Sheet() {
    private lateinit var app: App
    private lateinit var panel: SheetPanel

    override fun create(context: Context): View {
        app = context.applicationContext as App
        panel = SheetPanel(context, Strings.Sync.PAIR_TITLE, host.bottomInset())
        load()
        return panel
    }

    private class Loaded(val books: List<BookRecord>, val audiobooks: List<AudiobookRecord>)

    private fun load() {
        app.threads.load({
            val books = if (audio != null) likelyBooks(audio, app.library.books()).take(MOST) else emptyList()
            val audiobooks = if (book != null) likelyAudiobooks(book, app.audiobooks.list()).take(MOST) else emptyList()
            Loaded(books, audiobooks)
        }) { loaded ->
            panel.body.removeAllViews()
            chooser(loaded)
        }
    }

    private fun chooser(loaded: Loaded) {
        val context = panel.context
        val ofAudio = audio != null
        panel.body.addView(sheetLead(context, if (ofAudio) Strings.Sync.PICK_BOOK else Strings.Sync.PICK_AUDIO))
        panel.body.addView(Label(context, Tokens.SMALL, muted = true).apply {
            text = if (ofAudio) Strings.Sync.PICK_BOOK_WORDS else Strings.Sync.PICK_AUDIO_WORDS
            setPadding(0, Tokens.dp(context, 4f), 0, Tokens.dp(context, Tokens.S3))
        })
        if (ofAudio) {
            if (loaded.books.isEmpty()) { note(Strings.Sync.NO_BOOKS); return }
            val heard = titleWords(audio!!.title + " " + audio.author)
            val likely = loaded.books.filter { b -> titleWords(b.title + " " + b.author).any { it in heard } }
            group(Strings.Sync.LIKELY, likely.map { it.title to byLine(it) }) { i -> pickBook(likely[i]) }
            val rest = loaded.books - likely.toSet()
            group(if (likely.isEmpty()) null else Strings.Sync.OTHERS, rest.map { it.title to byLine(it) }) { i -> pickBook(rest[i]) }
        } else {
            if (loaded.audiobooks.isEmpty()) { note(Strings.Sync.NO_AUDIOBOOKS); return }
            val read = titleWords(book!!.title + " " + book.author)
            val likely = loaded.audiobooks.filter { a -> titleWords(a.title + " " + a.author).any { it in read } }
            group(Strings.Sync.LIKELY, likely.map { it.title to it.author }) { i -> pickAudio(likely[i]) }
            val rest = loaded.audiobooks - likely.toSet()
            group(if (likely.isEmpty()) null else Strings.Sync.OTHERS, rest.map { it.title to it.author }) { i -> pickAudio(rest[i]) }
        }
    }

    private fun group(title: String?, rows: List<Pair<String, String>>, pick: (Int) -> Unit) {
        if (rows.isEmpty()) return
        if (title != null) panel.heading(title)
        rows.forEachIndexed { i, (t, a) ->
            val row = Row(panel.context, t, a.ifEmpty { null }, chevron = false, dish = false)
            row.onTap { pick(i) }
            panel.body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun note(words: String) {
        panel.body.addView(Label(panel.context, Tokens.SMALL, muted = true).apply { text = words })
    }

    /** From the player: this audiobook with `b`. A book paired with another audiobook asks first. */
    private fun pickBook(b: BookRecord) {
        val a = audio ?: return
        app.threads.load({ app.sync.store.forBook(b.id)?.takeIf { it.audioId != a.id } }) { other ->
            if (other == null) match(b, a)
            else Confirm(host, Strings.Sync.movePair(b.title), Strings.Sync.MOVE, Strings.Sync.CANCEL).show { yes -> if (yes) match(b, a) }
        }
    }

    /** From the reader: this book with `a`. An audiobook paired with another book asks first. */
    private fun pickAudio(a: AudiobookRecord) {
        val b = book ?: return
        app.threads.load({ app.sync.store.of(a.id)?.takeIf { it.bookId != b.id } }) { other ->
            if (other == null) match(b, a)
            else Confirm(host, Strings.Sync.movePair(a.title), Strings.Sync.MOVE, Strings.Sync.CANCEL).show { yes -> if (yes) match(b, a) }
        }
    }

    private fun match(b: BookRecord, a: AudiobookRecord) {
        host.sheets.close()
        PairingCard.start(host, b, a)
    }

    companion object {
        /** The books or audiobooks listed at most, the likely ones first. */
        private const val MOST = 400

        /** A book's line under its title: its author and its kind, so two copies of one book can be told apart. */
        private fun byLine(b: BookRecord): String = listOf(b.author, b.format.uppercase(Locale.ROOT)).filter { it.isNotEmpty() }.let(Strings.Common::apart)

        /** From the player: pick the book this audiobook reads. */
        fun forAudio(a: AudiobookRecord) = PairSheet(a, null)

        /** From the reader: pick the audiobook that reads this book. */
        fun forBook(b: BookRecord) = PairSheet(null, b)
    }
}
