package libri.app.screens.stats

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.util.Calendar
import kotlin.math.max
import libri.app.kit.BookRow
import libri.app.kit.EmptyPlace
import libri.app.kit.Label
import libri.app.kit.SheetPanel
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.emptyLine
import libri.app.kit.libri
import libri.app.shell.Sheet
import libri.core.stats.ItemTime
import libri.core.stats.StatsData
import libri.core.stats.formatDuration

/** A day: its time and totals, its 24 hours as a strip, and what took its time, each with a line as long as its share. */
internal class DaySheet(private val key: String, private val stats: StatsData, private val known: Map<String, CoverSubject>) : Sheet() {
    override fun create(context: Context): View {
        val day = stats.days[key]
        val c = Calendar.getInstance().apply { timeInMillis = keyDate(key) }
        val title = Strings.Dates.day(weekdayOf(c), c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH))
        val panel = SheetPanel(context, title, host.bottomInset())
        val ms = (day?.read ?: 0) + (day?.listen ?: 0)
        val words = listOfNotNull(
            Strings.Stats.pages(day?.pages ?: 0),
            day?.listen?.takeIf { it > 0 }?.let { Strings.Stats.listened(formatDuration(it)) },
            day?.longest?.takeIf { it > 0 }?.let { Strings.Stats.longestSitting(formatDuration(it)) },
        ).let(Strings.Common::apart)
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        head.addView(Label(context, Tokens.TITLE, 600).apply { text = timeWithUnits(ms, context.libri.palette.muted) })
        head.addView(Label(context, Tokens.SMALL, muted = true).apply { text = words; gravity = Gravity.END },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = Tokens.dp(context, Tokens.S3) })
        val column = looseColumn(context)
        column.addView(head.saidAs(Strings.Speak.total(Strings.Speak.duration(ms), words)))
        val below = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, 12f) } }
        day?.hours?.let { column.addView(HourStrip(context, it).saidAs(hoursSaid(it)), below()) }
        val items = day?.items?.entries?.sortedByDescending { it.value.ms } ?: emptyList()
        // A day with time but no books kept is from before books were counted: its time alone is shown.
        if (items.isEmpty()) {
            if (ms <= 0) column.addView(emptyLine(context, EmptyPlace.CARD, Strings.Stats.NOTHING_THAT_DAY), below())
        } else {
            val most = max(1L, items.maxOf { it.value.ms })
            for ((k, time) in items) column.addView(itemRow(context, k, time, most), below())
        }
        panel.body.addView(column)
        return panel
    }

    /** The hour strip for a screen reader. */
    private fun hoursSaid(hours: List<Long>): String {
        val bars = hours.mapIndexedNotNull { h, ms -> if (ms >= MINUTE) Strings.Speak.named(Strings.Dates.hour(h), Strings.Speak.duration(ms)) else null }
        return if (bars.isEmpty()) Strings.Speak.NONE else Strings.Speak.chart(bars)
    }

    private fun itemRow(context: Context, key: String, time: ItemTime, most: Long): View {
        val item = known[key]
        val row = looseRow(context)
        val cover = FinishedCover(context, Tokens.LIFT_WELL).apply {
            subject = item ?: CoverSubject("", Strings.Stats.NO_BOOK, "", key.startsWith("audio:"), false)
            framed = false
            unmarked = true
            small = true
            isEnabled = false
        }
        row.addView(cover, LinearLayout.LayoutParams(Tokens.dp(context, BookRow.COVER_COMPACT), ViewGroup.LayoutParams.WRAP_CONTENT))
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        line.addView(Label(context, BookRow.TITLE_COMPACT, BookRow.TITLE_WEIGHT).apply { this.text = item?.title ?: Strings.Stats.NO_BOOK }.oneLine(),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        line.addView(Label(context, Tokens.SMALL, 600, muted = true).apply { this.text = formatDuration(time.ms) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = Tokens.dp(context, Tokens.S3) })
        text.addView(line)
        val heard = item?.audio == true || key.startsWith("audio:")
        text.addView(ShareTrack(context, time.ms.toDouble() / most, heard),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Tokens.dp(context, 12f)).apply { topMargin = Tokens.dp(context, 2f) })
        val sub = if (heard) Strings.Stats.LISTENED else if (time.pages > 0) Strings.Stats.pages(time.pages) else ""
        if (sub.isNotEmpty()) text.addView(Label(context, Tokens.SMALL, muted = true).apply { this.text = sub },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, 2f) })
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = Tokens.dp(context, BookRow.GAP) })
        return row
    }
}
