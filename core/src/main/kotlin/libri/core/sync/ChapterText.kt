package libri.core.sync

import libri.engine.xml.Dom
import libri.engine.xml.Name

/**
 * A chapter's text for pairing, taken from its tree as the trial's HTML reader took it: a line break at each block, the
 * head, scripts and styles left out, and notes with all they hold (SyncText.isNote), since a narrator reads none.
 */
object ChapterText {
    /**
     * Appends the text to `out`, with each char's node and offset (as far as `nodes` and `offsets` reach). Returns the
     * characters left out as notes.
     */
    fun walk(dom: Dom, out: StringBuilder, nodes: IntArray, offsets: IntArray): Int {
        val role = dom.names.find("role")
        fun put(c: Char, node: Int, offset: Int) {
            if (out.length < nodes.size) { nodes[out.length] = node; offsets[out.length] = offset }
            out.append(c)
        }
        var notes = 0
        // Document order without recursion: a block's line break as it is entered and as it is left.
        var node = dom.first[0]
        if (node == 0) return 0
        while (true) {
            var down = false
            if (dom.isText(node)) {
                val a0 = dom.a0[node]
                for (i in a0 until dom.a1[node]) put(dom.chars[i], node, i - a0)
            } else if (dom.tag[node] !in SKIP) {
                if (SyncText.isNote(dom.attrText(node, Name.EPUB_TYPE), dom.attrText(node, role))) notes += textUnder(dom, node)
                else {
                    val block = dom.tag[node] in BLOCKS
                    if (block) put('\n', node, 0)
                    if (dom.first[node] != 0) down = true else if (block) put('\n', node, 0)
                }
            }
            if (down) { node = dom.first[node]; continue }
            while (dom.next[node] == 0) {
                node = dom.parent[node]
                if (node == 0) return notes
                if (dom.tag[node] in BLOCKS) put('\n', node, 0)
            }
            node = dom.next[node]
        }
    }

    /** The characters of the text inside element `top`. */
    private fun textUnder(dom: Dom, top: Int): Int {
        var n = 0
        var node = dom.first[top]
        if (node == 0) return 0
        while (true) {
            if (dom.isText(node)) n += dom.a1[node] - dom.a0[node]
            else if (dom.first[node] != 0) { node = dom.first[node]; continue }
            while (dom.next[node] == 0) {
                node = dom.parent[node]
                if (node == top || node == 0) return n
            }
            node = dom.next[node]
        }
    }

    private val BLOCKS = setOf(
        Name.P, Name.DIV, Name.H1, Name.H2, Name.H3, Name.H4, Name.H5, Name.H6, Name.LI, Name.BR, Name.BLOCKQUOTE, Name.TR,
        Name.SECTION, Name.DT, Name.DD, Name.FIGCAPTION, Name.TITLE,
    )
    private val SKIP = setOf(Name.HEAD, Name.SCRIPT, Name.STYLE)
}
