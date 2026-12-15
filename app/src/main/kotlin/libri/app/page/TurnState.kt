package libri.app.page

/** A PageView's running turn (PageTurns): its end, the turns queued meanwhile and their pace. Main thread. */
internal class TurnState {
    /** Ends the running animation's turn, done at once if another starts. */
    var finishing: (() -> Unit)? = null
    private var queued = 0
    private var queuedWay = 0
    /** Share of a turn's time the next takes: less for a queued one. */
    var hurry = 1f
        private set
    /**
     * Content number of the Curl's picture of scrolled text (curlFromScrolled): new per turn and below any page's
     * content number, so one turn's picture is never taken for another's.
     */
    var shownContent = 0
        private set

    /** Whether a turn tapped while one runs can queue: none queued yet, or those queued go the same way. */
    fun waits(direction: Int): Boolean = queued == 0 || queuedWay == direction

    fun queue(direction: Int, most: Int) {
        queuedWay = direction
        queued = minOf(queued + 1, most)
    }

    fun reset() {
        queued = 0
        hurry = 1f
    }

    fun dropQueued() { queued = 0 }

    /** A turn ended: the way of the next queued one, taken off the queue; 0 for none (the pace back to its own). */
    fun nextQueued(): Int {
        if (queued == 0) { hurry = 1f; return 0 }
        queued--
        return queuedWay
    }

    fun quicker(share: Float) { hurry = share }

    fun newShownContent(): Int {
        shownContent = if (shownContent >= -1) -2 else shownContent - 1
        return shownContent
    }
}
