package libri.app.screens.library

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.max
import libri.app.kit.EmptyPlace
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.emptyLine
import libri.core.library.ShelfView
import libri.core.model.BookRecord

/**
 * The search's page: while the top row's search holds words, the books whose title or author hold them, in one grid in
 * place of the tabs' pages, in the shelf's order, whatever the shelf's filters show. No tab is marked while it is up
 * (LibraryScreen.searching). A tap opens one, a hold shows its details; nothing is selected here. The grid or the list
 * as the Read shelf shows its books.
 */
class SearchPage(context: Context, private val screen: LibraryScreen) : FrameLayout(context) {
    private val grid = ShelfGrid(context)
    private val none = emptyLine(context, EmptyPlace.SCREEN)
    private var found: List<BookRecord> = emptyList()
    private var words = ""

    private val list: Boolean get() = screen.shelf.view == ShelfView.LIST

    init {
        grid.gapX = Tokens.dp(context, ShelfPage.GRID_GAP)
        // As on the shelves: the outer covers' edges fall on the bars' frame lines.
        grid.side = Tokens.dp(context, Tokens.SIDE - CoverFrame.SIDE)
        grid.padTop = Tokens.dp(context, Tokens.S4)
        grid.columnsFor = { inner -> if (list) 1 else max(1, (inner + grid.gapX) / (ShelfPage.leastCover(context) + grid.gapX)) }
        grid.heightFor = { w, _ -> if (list) ShelfRow.height(context, BookCell.LIST_COVER_W * BookCell.RATIO) else BookCell.cardHeight(context, w) }
        addView(grid, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        none.text = Strings.Library.NOTHING_FOUND
        none.visibility = GONE
        addView(none, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    /** Shows what these words find; again with the same words when the shelf changed under it. Main thread. */
    fun show(words: String) {
        val fresh = words != this.words
        this.words = words
        found = screen.shelf.matching(words)
        none.visibility = if (found.isEmpty()) VISIBLE else GONE
        grid.gapY = if (list) 0 else Tokens.dp(context, BookCell.ROW_GAP)
        grid.requestLayout()
        grid.show(found.size, ::makeCell) { v, i -> (v as BookCell).also { it.list = list; it.picking = false }.bind(found[i], screen.shelf.sort) }
        if (fresh) grid.scrollToTop()
    }

    fun topRoom(px: Int) = grid.roomAbove(px)

    fun bottomRoom(px: Int) = grid.roomBelow(px)

    /** A book's cell as the shelf makes it, opened by a tap and its details shown by a hold. */
    private fun makeCell(): View {
        val cell = screen.shelf.bareCell()
        cell.isClickable = true
        cell.setOnClickListener { item(cell)?.let { screen.open(it) } }
        cell.setOnLongClickListener { item(cell)?.let { screen.host.sheets.show(BookSheet(screen, it)) }; true }
        return cell
    }

    private fun item(cell: View): BookRecord? = grid.indexOf(cell).takeIf { it >= 0 }?.let { found.getOrNull(it) }
}
