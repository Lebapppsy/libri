package libri.app.screens.stats

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import libri.app.kit.Card
import libri.app.kit.CellRow
import libri.app.kit.Label
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.libri
import libri.app.shell.App
import libri.app.shell.Screen
import libri.core.stats.Span
import libri.core.stats.SpanBar
import libri.core.stats.SpanRange
import libri.core.stats.SpanTotals
import libri.core.stats.StatsData
import libri.core.stats.StatsKind
import libri.core.stats.chartTime
import libri.core.stats.dayKey
import libri.core.stats.dayParts
import libri.core.stats.formatDuration
import libri.core.stats.periodRecord
import libri.core.stats.previousName
import libri.core.stats.spanBars
import libri.core.stats.spanKeys
import libri.core.stats.spanNumbers
import libri.core.stats.spanRange
import libri.core.stats.spanTitle
import libri.core.stats.spanTotals
import libri.core.util.shortDate

/** Less than this is no time at all: a dash, or nothing. */
internal const val MINUTE = 60_000L

/** The rhythm rows' name, time and share columns, in dp. */
private const val NAME_DP = 92f
private const val TIME_DP = 52f
private const val SHARE_DP = 38f

/** The most days a period's grid holds: a leap year's. */
private const val MAX_DAYS = 366

/** A day's or a bar's time, split into reading and listening. */
internal class Split(val read: Long, val listen: Long) {
    val total: Long get() = read + listen
}

/** A stats day key ("2026-11-21") as its local midnight. */
internal fun keyDate(key: String): Long {
    val parts = key.split('-').map { it.toIntOrNull() ?: 0 }
    return Calendar.getInstance().run {
        clear()
        set(parts.getOrElse(0) { 0 }, parts.getOrElse(1) { 1 } - 1, parts.getOrElse(2) { 1 })
        timeInMillis
    }
}

internal fun yearOf(at: Long): Int = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)

/** A day's place in the week, Monday 0 (Strings.Dates' order). */
internal fun weekdayOf(c: Calendar): Int = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7

/** A time in words for TalkBack, "none" under a minute where the screen shows a dash. */
private fun spoken(ms: Long): String = if (ms >= MINUTE) Strings.Speak.duration(ms) else Strings.Speak.NONE

/** Insights, opened on this week; books and audiobooks counted together, or only the one that is on. */
class ReadingStatsScreen : Screen() {
    private lateinit var app: App
    private lateinit var frame: OverlayFrame
    private lateinit var period: PeriodPill
    private var span = Span.WEEK
    private var offset = 0
    private var kind: String? = null
    private var stats = StatsData(emptyMap())
    private var known: Map<String, CoverSubject> = emptyMap()
    private var finishedOn: List<Long> = emptyList()

    override fun create(context: Context): View {
        app = context.libri
        val s = app.settings
        kind = if (s.books && s.audiobooks) null else if (s.audiobooks && !s.books) StatsKind.LISTEN else StatsKind.READ
        frame = OverlayFrame(context, Strings.Stats.INSIGHTS) { host.screens.pop() }
        period = PeriodPill(context, PERIOD_KINDS, ::holds, { stats.days.keys.minOrNull()?.let { yearOf(keyDate(it)) } }) { k, o -> span = k; offset = o; render() }
        frame.end(period.view)
        app.threads.load({
            app.takeHeard()
            val snapshot = app.stats.snapshot()
            val books = app.library.books()
            val audio = app.audiobooks.list()
            val finished = FinishedParts.load(app)
            val map = HashMap<String, CoverSubject>()
            for (b in books) map["book:${b.id}"] = CoverSubject(StatsCovers.key(false, b.id), b.title, b.author, false, b.hasCover)
            for (a in audio) map["audio:${a.id}"] = CoverSubject(StatsCovers.key(true, a.id), a.title, a.author, true, a.hasCover)
            Triple(snapshot, map, finished.map { it.finishedOn })
        }) { (snapshot, map, done) ->
            stats = snapshot
            known = map
            finishedOn = done
            render()
        }
        return frame
    }

    override fun onInsets(top: Int, bottom: Int, left: Int, right: Int) = frame.insets(top, bottom, left, right)
    override fun onPalette() { frame.repaint(); render() }

    /** Whether a stretch of days has any reading or listening: the picker's faint cells. */
    private fun holds(from: Long, to: Long): Boolean = stats.days.keys.any { key ->
        val day = keyDate(key)
        day in from until to && splitOfDay(key).total > 0
    }

    private fun splitOfDay(key: String): Split {
        val day = stats.days[key]
        return Split(if (kind == StatsKind.LISTEN) 0 else day?.read ?: 0, if (kind == StatsKind.READ) 0 else day?.listen ?: 0)
    }

    /** The days whose keys start with `prefix` (a month "2026-11", a year "2026"), summed. */
    private fun splitOfPrefix(prefix: String): Split {
        var read = 0L
        var listen = 0L
        for ((key, day) in stats.days) {
            if (!key.startsWith(prefix)) continue
            if (kind != StatsKind.LISTEN) read += day.read
            if (kind != StatsKind.READ) listen += day.listen
        }
        return Split(read, listen)
    }

    private fun render() {
        val context = frame.context
        val today = System.currentTimeMillis()
        val range = spanRange(span, offset, today, stats)
        val totals = spanTotals(stats, range, today, kind)
        val before = if (span == Span.ALL) null else spanTotals(stats, spanRange(span, offset - 1, today, stats), today, kind)
        period.set(span, offset, periodName(range))
        val column = pageColumn(context)
        column.addCard(headCard(context, range, today, totals, compareWords(totals, before, range)))
        rhythmCard(context, range, today, totals)?.let { column.addCard(it) }
        column.addCard(daysCard(context, range, today))
        column.addCard(habitsCard(context, range, today))
        for (card in averageCards(context, today, range)) column.addCard(card)
        frame.body.removeAllViews()
        frame.body.addView(column, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** The headline: the period's time big, reading against listening when both are counted, then the period's bars. */
    private fun headCard(context: Context, range: SpanRange, today: Long, totals: SpanTotals, compared: String): View {
        val card = Card(context, periodName(range), compared, noteAtEnd = true)
        // The big time says the comparison already.
        card.note.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val top = looseColumn(context)
        top.addView(Label(context, Tokens.FIGURE_BIG, 700).apply {
            text = if (totals.ms > 0) timeWithUnits(totals.ms, app.palette.muted) else "–"
            fontFeatureSettings = "'tnum'"
        }.saidAs(Strings.Speak.total(Strings.Speak.duration(totals.ms), compared)))
        if (kind == null && totals.ms > 0) {
            top.addView(SplitBar(context, totals.read, totals.listen),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, Tokens.S3) })
            val key = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            key.addView(keyed(context, false, totals.read), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            key.addView(keyed(context, true, totals.listen), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            top.addView(key, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, Tokens.S2) })
        }
        card.section(top)
        val shownBars = bars(range, today)
        card.section(StackedBars(context, range, shownBars) { bar -> openBar(bar, range, today) }.saidAs(barsSaid(range, shownBars)))
        return card
    }

    private fun keyed(context: Context, listen: Boolean, ms: Long): View = swatchRow(context, listen).apply {
        val name = if (listen) Strings.Stats.LISTENING_KEY else Strings.Stats.READING_KEY
        addView(Label(context, Tokens.SMALL, muted = true).apply { text = name }.oneLine())
        addView(Label(context, Tokens.SMALL, 700).apply { text = if (ms >= MINUTE) formatDuration(ms) else "–"; fontFeatureSettings = "'tnum'" }.oneLine(),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = Tokens.dp(context, 6f) })
        contentDescription = Strings.Speak.named(name, spoken(ms))
    }

    /** The days: the period's grid (none for all time), a dish tapped opening its day, then the streak and the best. */
    private fun daysCard(context: Context, range: SpanRange, today: Long): View {
        val n = spanNumbers(stats, range, today, finishedOn, kind)
        val card = Card(context, Strings.Stats.DAYS_ACTIVE, Strings.Stats.daysOf(n.activeDays, n.days), noteAtEnd = true)
        if (range.span != Span.ALL) {
            val grid = DayGrid(context, range.span, dayCells(range, today)) { key -> host.sheets.show(DaySheet(key, stats, known)) }
            card.section(grid.saidAs(Strings.Speak.named(Strings.Stats.DAYS_ACTIVE, Strings.Stats.daysOf(n.activeDays, n.days))))
        }
        val row = CellRow(context)
        row.cell(CountCell(context, listOf(n.streak.now.toString() to true, Strings.Stats.daysWord(n.streak.now) to false), Strings.Stats.STREAK)
            .saidAs(Strings.Speak.streak(n.streak.now, n.streak.best)))
        row.cell(CountCell(context, listOf(n.streak.best.toString() to true, Strings.Stats.daysWord(n.streak.best) to false), Strings.Stats.BEST_STREAK))
        card.section(row, bare = true)
        return card
    }

    /** Every day of the period, the days to come too, each with its time; Monday is a week's first day. */
    private fun dayCells(range: SpanRange, today: Long): List<DayCell> {
        val out = ArrayList<DayCell>()
        val c = Calendar.getInstance().apply { timeInMillis = range.start }
        val todayKey = dayKey(today)
        while (c.timeInMillis < range.end && out.size < MAX_DAYS) {
            val key = dayKey(c.timeInMillis)
            out += DayCell(key, splitOfDay(key).total, weekdayOf(c), c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH),
                future = keyDate(key) > keyDate(todayKey), today = key == todayKey)
            c.add(Calendar.DAY_OF_MONTH, 1)
        }
        return out
    }

    /** The time in all, said with `words`; with `split`, reading's and listening's after it, each with its swatch. */
    private fun timeCells(context: Context, ms: Long, words: String, read: Long, listen: Long, split: Boolean): View {
        val row = CellRow(context)
        row.cell(CountCell(context, figure(context, timeParts(ms)), Strings.Stats.IN_ALL).saidAs(Strings.Speak.total(Strings.Speak.duration(ms), words)))
        if (!split) return row
        row.cell(CountCell(context, swatched(context, false, read), Strings.Stats.READING).saidAs(Strings.Speak.named(Strings.Stats.READING, Strings.Speak.duration(read))))
        row.cell(CountCell(context, swatched(context, true, listen), Strings.Stats.LISTENING).saidAs(Strings.Speak.named(Strings.Stats.LISTENING, Strings.Speak.duration(listen))))
        return row
    }

    private fun swatched(context: Context, listen: Boolean, ms: Long): View = swatchRow(context, listen).apply { addView(figure(context, timeParts(ms))) }

    /** A row starting with reading's swatch (the accent) or listening's (the second tone). */
    private fun swatchRow(context: Context, listen: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val s = Tokens.dp(context, LegendMark.SIZE)
        addView(LegendMark(context) { context.libri.palette.let { p -> if (listen) p.second else p.accent } },
            LinearLayout.LayoutParams(s, s).apply { rightMargin = Tokens.dp(context, 6f) })
    }

    /** The total against the period before ("+42 min on last week"); for all time, its days with reading. */
    private fun compareWords(totals: SpanTotals, before: SpanTotals?, range: SpanRange): String {
        if (before == null) return Strings.Stats.withReading(totals.activeDays)
        if (before.ms <= 0) return Strings.Stats.nothingIn(previousName(range))
        return Strings.Stats.onPrevious(totals.ms >= before.ms, formatDuration(abs(totals.ms - before.ms)), previousName(range))
    }

    /** The period's name: "This week", "Last week", "Nov 2026", "2026", "All time". */
    private fun periodName(range: SpanRange): String {
        if (range.span == Span.WEEK && range.offset == -1) return Strings.Stats.LAST_WEEK
        if (range.span == Span.MONTH) {
            val c = Calendar.getInstance().apply { timeInMillis = range.start }
            return Strings.Dates.shortMonthYear(c.get(Calendar.MONTH), c.get(Calendar.YEAR))
        }
        return spanTitle(range)
    }

    /** The bars with their split; a year's bars are its months and all time's its years, keyed by prefix. */
    private fun bars(range: SpanRange, today: Long): List<Pair<SpanBar, Split>> {
        val byPrefix = range.span == Span.ALL || range.span == Span.YEAR
        return spanBars(stats, range, today, kind).map { it to if (byPrefix) splitOfPrefix(it.key) else splitOfDay(it.key) }
    }

    /** The bars in words for TalkBack: a week's every day so far; over a longer period only the bars with time in them. */
    private fun barsSaid(range: SpanRange, bars: List<Pair<SpanBar, Split>>): String {
        val said = bars.filter { (bar, split) -> !bar.future && (range.span == Span.WEEK || split.total >= MINUTE) }.map { (bar, split) ->
            val name = when (range.span) {
                Span.WEEK -> Strings.Dates.WEEKDAYS[weekdayOf(Calendar.getInstance().apply { timeInMillis = keyDate(bar.key) })]
                Span.MONTH -> Calendar.getInstance().apply { timeInMillis = keyDate(bar.key) }
                    .let { Strings.Dates.dayOfMonth(it.get(Calendar.DAY_OF_MONTH), it.get(Calendar.MONTH)) }
                Span.YEAR -> Strings.Dates.MONTHS[((bar.key.substringAfter('-').toIntOrNull() ?: 1) - 1).coerceIn(0, 11)]
                else -> bar.key
            }
            Strings.Speak.named(name, spoken(split.total))
        }
        return if (said.isEmpty()) Strings.Speak.NONE else Strings.Speak.chart(said)
    }

    /** A bar tapped: a year of all time or a month of the year becomes the period; a day opens its sheet. */
    private fun openBar(bar: SpanBar, range: SpanRange, today: Long) {
        if (bar.future) return
        val now = Calendar.getInstance().apply { timeInMillis = today }
        when (range.span) {
            Span.ALL -> { span = Span.YEAR; offset = (bar.key.toIntOrNull() ?: now.get(Calendar.YEAR)) - now.get(Calendar.YEAR); render() }
            Span.YEAR -> {
                val parts = bar.key.split('-').map { it.toIntOrNull() ?: 0 }
                span = Span.MONTH
                offset = (parts[0] - now.get(Calendar.YEAR)) * 12 + (parts.getOrElse(1) { 1 } - 1 - now.get(Calendar.MONTH))
                render()
            }
            else -> host.sheets.show(DaySheet(bar.key, stats, known))
        }
    }

    /** Habits, two by two: the average active day, the longest sitting, the pages turned and the books finished. */
    private fun habitsCard(context: Context, range: SpanRange, today: Long): View {
        val n = spanNumbers(stats, range, today, finishedOn, kind)
        val card = Card(context, Strings.Stats.HABITS)
        val longestNote = n.longest.key?.let { key -> val d = keyDate(key); shortDate(d, yearOf(d) != yearOf(today)) } ?: ""
        val longestSaid = if (n.longest.ms >= MINUTE && longestNote.isNotEmpty()) Strings.Speak.onDay(spoken(n.longest.ms), longestNote) else spoken(n.longest.ms)
        // Each: its name, its cell, its words for TalkBack.
        val cells = listOf(
            Triple(Strings.Stats.AVERAGE_DAY, CountCell(context, timeParts(n.averageDay.toLong()), Strings.Stats.AVERAGE_DAY),
                if (n.averageDay > 0) Strings.Speak.duration(n.averageDay.toLong()) else Strings.Speak.NONE),
            Triple(Strings.Stats.LONGEST,
                CountCell(context, timeParts(n.longest.ms), if (longestNote.isNotEmpty()) Strings.Stats.longestOn(longestNote) else Strings.Stats.LONGEST), longestSaid),
            Triple(Strings.Stats.PAGES_TURNED, CountCell(context, listOf((if (kind == StatsKind.LISTEN) "–" else counted(n.pages)) to true), Strings.Stats.PAGES_TURNED),
                if (kind == StatsKind.LISTEN) Strings.Speak.NONE else counted(n.pages)),
            Triple(Strings.Stats.BOOKS_FINISHED, CountCell(context, n.finished, Strings.Stats.BOOKS_FINISHED), counted(n.finished)),
        )
        for (r in 0 until 2) {
            val row = CellRow(context)
            for (c in 0 until 2) {
                val (name, cell, said) = cells[r * 2 + c]
                row.cell(cell.saidAs(Strings.Speak.named(name, said)))
            }
            card.section(row, bare = true)
        }
        return card
    }

    /** The average week, month or year and the best one; none when everything kept falls in the period shown. */
    private fun averageCards(context: Context, today: Long, range: SpanRange): List<View> {
        val unit = if (span == Span.ALL) Span.YEAR else span
        val record = periodRecord(stats, unit, today, kind)
        val average = (record.read + record.listen).toLong()
        if (average < MINUTE) return emptyList()
        if (span != Span.ALL && record.since >= range.start) return emptyList()
        val since = Strings.Stats.since(shortDate(record.since, true))
        val averageCard = Card(context, Strings.Stats.onAverage(unit), since, noteAtEnd = true)
        // The time's cell says since when.
        averageCard.note.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        averageCard.section(timeCells(context, average, since, record.read.toLong(), record.listen.toLong(), kind == null), bare = true)
        val out = mutableListOf<View>(averageCard)
        // A week's best is not shown.
        if (unit == Span.WEEK) return out
        val best = record.best ?: return out
        val at = bestWhen(unit, best.start)
        val line = Label(context, Tokens.SMALL, muted = true).apply {
            text = Strings.Stats.bestLine(at, formatDuration(best.ms))
            gravity = Gravity.CENTER
        }.saidAs(Strings.Speak.best(Strings.Stats.best(unit), at, Strings.Speak.duration(best.ms)))
        averageCard.section(line)
        return out
    }

    /** When the best month or year was: "November 2026", "2026". */
    private fun bestWhen(unit: String, start: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = start }
        return if (unit == Span.MONTH) Strings.Dates.monthYear(c.get(Calendar.MONTH), c.get(Calendar.YEAR)) else c.get(Calendar.YEAR).toString()
    }

    /** Your rhythm, when both kinds are counted and a day kept its hours: the weekdays (a month or longer), the times of day. */
    private fun rhythmCard(context: Context, range: SpanRange, today: Long, totals: SpanTotals): View? {
        if (kind != null) return null
        val keys = spanKeys(range, today)
        if (keys.none { key -> stats.days[key]?.hours?.any { it > 0 } == true }) return null
        val parts = dayParts(totals.hours, totals.listenHours)
        val most = if (parts.best in Strings.Stats.PART_WORDS.indices) Strings.Stats.mostIn(parts.best) else ""
        val card = Card(context, Strings.Stats.RHYTHM, most, noteAtEnd = true)
        if (range.span != Span.WEEK) {
            val dayCounts = IntArray(7)
            for (key in keys) {
                val c = Calendar.getInstance().apply { timeInMillis = keyDate(key) }
                dayCounts[weekdayOf(c)]++
            }
            val averages = totals.week.mapIndexed { i, p -> p.sum().toDouble() / max(1, dayCounts[i]) }
            val bestDay = averages.indexOf(averages.maxOrNull() ?: 0.0).coerceAtLeast(0)
            val week = looseColumn(context)
            week.addView(Label(context, Tokens.KEY_TEXT, 600)
                .apply { text = Strings.Stats.bestWhen(bestDay, if (parts.best in Strings.Stats.PART_WORDS.indices) parts.best else 2) })
            val said = Strings.Speak.weekdays(averages.mapIndexed { i, a -> Strings.Speak.named(Strings.Dates.WEEKDAYS[i], spoken(a.toLong())) }, Strings.Dates.WEEKDAYS[bestDay])
            week.addView(WeekdayBars(context, averages, bestDay).saidAs(said),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Tokens.dp(context, 8f) })
            card.section(week)
        }
        // Four rows in the clock's order, the fullest bold.
        val names = listOf(Strings.Stats.MORNING, Strings.Stats.AFTERNOON, Strings.Stats.EVENING, Strings.Stats.NIGHT)
        val reads = names.indices.map { parts.parts.getOrNull(it)?.read ?: 0.0 }
        val listens = names.indices.map { parts.parts.getOrNull(it)?.listen ?: 0.0 }
        val times = names.indices.map { (reads[it] + listens[it]).toLong() }
        val sum = times.sum()
        if (sum < MINUTE) return card
        val fullest = times.maxOrNull() ?: 0L
        val lead = times.indexOf(fullest)
        val rows = looseColumn(context)
        val pad = Tokens.dp(context, Tokens.S5)
        rows.setPadding(pad, Tokens.dp(context, Tokens.S3), pad, Tokens.dp(context, Tokens.S3))
        names.forEachIndexed { i, name ->
            val ms = times[i]
            val said = if (ms >= MINUTE) Strings.Speak.rhythmRow(name, spoken(ms), spoken(reads[i].toLong()), spoken(listens[i].toLong()))
                else Strings.Speak.named(name, Strings.Speak.NONE)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val y = Tokens.dp(context, Tokens.S2)
                setPadding(0, y, 0, y)
                addView(Label(context, Tokens.KEY_TEXT, if (i == lead) 700 else 400).apply { text = name }.oneLine(),
                    LinearLayout.LayoutParams(Tokens.dp(context, NAME_DP), ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(PartGroove(context, reads[i].toLong(), listens[i].toLong(), fullest),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = Tokens.dp(context, 10f) })
                addView(Label(context, Tokens.KEY_TEXT, 700).apply { text = if (ms >= MINUTE) chartTime(ms) else if (ms > 0) Strings.Stats.UNDER_A_MINUTE else "–"; fontFeatureSettings = "'tnum'"; gravity = Gravity.END }.oneLine(),
                    LinearLayout.LayoutParams(Tokens.dp(context, TIME_DP), ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = Tokens.dp(context, 10f) })
                addView(Label(context, Tokens.SMALL, muted = true).apply { text = "${(ms * 100.0 / sum).roundToInt()}%"; gravity = Gravity.END }.oneLine(),
                    LinearLayout.LayoutParams(Tokens.dp(context, SHARE_DP), ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = Tokens.dp(context, 6f) })
                contentDescription = said
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            }
            rows.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        card.section(rows, bare = true)
        return card
    }
}
