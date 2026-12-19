package libri.app.shell

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import libri.app.kit.Grain
import libri.app.kit.noteCard
import libri.app.kit.Label
import libri.app.kit.Palette
import libri.app.kit.Panel
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.WideKey
import libri.app.platform.AndroidSystem
import libri.app.screens.library.LibraryScreen
import libri.core.reader.nightLightLevel
import libri.core.reader.nightLightOf
import libri.core.reader.warmthColor

/**
 * The app's only activity: it owns the window (edge to edge), the stack of screens and the open sheet, and passes on
 * what the system tells it. Rotation and size changes do not restart it (see the manifest): screens lay out again.
 */
class MainActivity : Activity() {
    val app: App get() = application as App
    lateinit var screens: Screens private set
    lateinit var sheets: Sheets private set

    private lateinit var root: FrameLayout
    private var insets = intArrayOf(0, 0, 0, 0)
    private val pickers = HashMap<Int, (Intent?) -> Unit>()
    private var nextPicker = 1
    private var toastView: View? = null
    private var hideToast: (() -> Unit)? = null

    /** What a volume key does while a reading screen asks for it (SystemControls.volumeKeys). */
    var volumeKeys: ((up: Boolean) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app.activity = this
        sizedFor = sizesOf(resources.configuration)
        window.setDecorFitsSystemWindows(false)
        // No scrim over the strip and the status bar: by default Android 15 puts a white one over three-button navigation.
        window.isNavigationBarContrastEnforced = false
        window.isStatusBarContrastEnforced = false
        // The page color the app last had, until the settings are read (AndroidSystem.launchColor keeps it).
        window.decorView.setBackgroundColor(AndroidSystem.savedLaunchColor(this) ?: app.palette.surface)
        paintBars()

        // The phone's own brightness again at each opening: a level set by hand in daylight is not kept for the dark.
        app.whenSettings { if (app.settings.brightness != null) app.saveSettings(app.settings.copy(brightness = null)) }

        root = FrameLayout(this)
        screenFrame = FrameLayout(this)
        sheetLayer = FrameLayout(this)
        root.addView(screenFrame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(sheetLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // The night light over everything, sheets too.
        warm = WarmLayer(this)
        root.addView(warm, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        paintNightLight()
        screens = Screens(this, screenFrame)
        sheets = Sheets(this, sheetLayer)

        root.setOnApplyWindowInsetsListener { _, windowInsets ->
            // The bars' room as if they were shown, so the page keeps its size as a reading screen hides and shows them.
            val bars = windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
            val cut = windowInsets.getInsets(WindowInsets.Type.displayCutout())
            val next = intArrayOf(maxOf(bars.top, cut.top), maxOf(bars.bottom, cut.bottom), maxOf(bars.left, cut.left), maxOf(bars.right, cut.right))
            if (!next.contentEquals(insets)) {
                insets = next
                for (s in screens.all()) sendInsets(s)
                // The docked card keeps clear of the bars and the cutout; its place is asked again at the next layout.
                docked?.let { v -> (v.layoutParams as? FrameLayout.LayoutParams)?.let { p -> dockMargins(p); v.layoutParams = p } }
                dockAsked = null
            }
            // The keyboard's height above Android's strip: the sheets stand on it; the window never moves for it.
            sheets.keyboard(maxOf(0, windowInsets.getInsets(WindowInsets.Type.ime()).bottom - next[1]))
            windowInsets
        }

        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            // Nothing left to close: to the background like Home, so an audiobook keeps playing.
            if (!screens.back()) moveTaskToBack(true)
        }

        screens.push(LibraryScreen())
        // A book sent from another app, once: Recents and a restored process hand over the same intent again.
        val fromHistory = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) intent?.let { handleView(it) }
        // Said before there was a screen to say it on.
        app.takePendingToast()?.let { toast(it) }
        // A pairing left on the window this one replaced (the display or font size changed) is called off, and said.
        app.windowMade?.invoke(this)
        if (savedInstanceState == null) tellUnexpectedEnd()
    }

    /** Libri ended on its own last time (a crash, or frozen): one line saying so, once for each such end, with Report a problem. */
    private fun tellUnexpectedEnd() {
        app.threads.load({ LastExit.read(this); app.crash.untold(LastExit.unexpectedAt) }) { at ->
            if (at <= 0L || isDestroyed) return@load
            // The shelf opens it: the shell names no screen but the shelf.
            toast(Strings.Settings.CLOSED_UNEXPECTEDLY, key = Strings.Settings.REPORT_PROBLEM) {
                (screens.all().firstOrNull() as? LibraryScreen)?.reportProblem()
            }
            app.threads.background { app.crash.toldOf(at) }
        }
    }

    /** The window's safe area (system bars, cutout), in px. */
    fun bottomInset(): Int = insets[1]
    fun topInset(): Int = insets[0]
    fun leftInset(): Int = insets[2]
    fun rightInset(): Int = insets[3]

    fun sendInsets(screen: Screen) {
        screen.onInsets(insets[0], insets[1], insets[2], insets[3])
    }

    private fun paintBars() {
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (app.palette.dark) 0 else light, light)
        // No scrim, asked again here: some of Android's own steps set it back.
        window.isNavigationBarContrastEnforced = false
        window.isStatusBarContrastEnforced = false
    }

    /** "Open with Libri", a file shared to it, or a tap on the player's notification. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleView(intent)
    }

    /**
     * A book sent from another app, by "Open with" or by "Share": opened to read, not added to the library
     * (LibraryScreen.visitFromIntent). A shared file comes as the intent's stream.
     */
    private fun handleView(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> try { intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) } catch (e: RuntimeException) { null }
            else -> null
        }?.toString() ?: return
        (screens.all().firstOrNull() as? LibraryScreen)?.visitFromIntent(uri)
    }

    /** Any touch or key re-arms a book's keep-awake. */
    override fun onUserInteraction() {
        (app.platform.system as? AndroidSystem)?.stillThere()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !::screens.isInitialized) return
        paintBars()
        screens.all().lastOrNull()?.onFocusBack()
    }

    /** The app came to the front: the shelf looks through the folders (LibraryScreen.entered). */
    override fun onStart() {
        super.onStart()
        if (::screens.isInitialized) (screens.all().firstOrNull() as? LibraryScreen)?.entered()
    }

    override fun onPause() {
        super.onPause()
        for (s in screens.all()) s.onPause()
        // After the screens have saved: the library's copies (App.wentAway).
        app.wentAway()
    }

    override fun onDestroy() {
        if (app.activity === this) app.activity = null
        // The screens close with the activity; one that fails to let go must not keep the others from it.
        if (::screens.isInitialized) for (s in screens.all()) try { s.destroy() } catch (e: Exception) { /* the next is let go all the same */ }
        super.onDestroy()
    }

    /** The display size, font size and bold text the screens' sizes were worked out for. */
    private var sizedFor: Triple<Int, Float, Int>? = null

    private fun sizesOf(c: Configuration) = Triple(c.densityDpi, c.fontScale, c.fontWeightAdjustment)

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // A new display size, font size or bold text makes every worked-out size wrong: the window starts again.
        val now = sizesOf(newConfig)
        val was = sizedFor
        sizedFor = now
        if (was != null && was != now) { recreate(); return }
        repaint()
    }

    private lateinit var warm: WarmLayer

    /** The night light's multiply color now, or null when it is off (a popup lays it over itself: Menu). */
    fun warmColor(): Int? = if (::warm.isInitialized) warm.color else null

    /** The night light as the settings have it for the half on screen, or `level` (0 to 100) while its bar is slid. */
    fun paintNightLight(level: Int? = null) {
        if (!::warm.isInitialized) return
        // It warms a book's page alone: the shelf, Settings, Stats and the player keep their own colors.
        if (!::screens.isInitialized || screens.depth == 0 || !screens.top.ownPaper) {
            warm.color = null
            return
        }
        val light = nightLightOf(app.settings.nightLights, app.palette.dark)
        val shown = level ?: nightLightLevel(light)
        warm.color = warmthColor(shown.toDouble())
    }

    /**
     * A new look with the whole window fading into it: a picture of the window is laid on the decor view's overlay (which
     * takes no touches, above the night light so its tint is in the picture once), `change` sets the new look under it,
     * and the picture fades out. `change` gets the picture, or null (no copy, a fade still running, or calm): the look
     * then changes at once.
     */
    fun fadeLook(change: (shot: Bitmap?) -> Unit) {
        val decor = window.decorView
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0 || lookFading || Tokens.calm) { change(null); return }
        val shot = try { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) } catch (e: OutOfMemoryError) { null }
        if (shot == null) { change(null); return }
        lookFading = true
        try {
            PixelCopy.request(window, shot, { result ->
                if (isDestroyed || result != PixelCopy.SUCCESS) {
                    lookFading = false
                    change(null)
                    return@request
                }
                val picture = BitmapDrawable(resources, shot).apply { setBounds(0, 0, w, h) }
                decor.overlay.add(picture)
                change(shot)
                val fade = ValueAnimator.ofInt(255, 0).setDuration(LOOK_FADE_MS)
                fade.addUpdateListener { picture.alpha = Math.round(255 * (1f - it.animatedFraction)) }
                fade.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        decor.overlay.remove(picture)
                        lookFading = false
                    }
                })
                fade.start()
            }, Handler(Looper.getMainLooper()))
        } catch (e: IllegalArgumentException) {
            lookFading = false
            change(null)
        }
    }

    private var lookFading = false

    /** The palette chosen again; every screen repaints when it changed. */
    fun repaint(look: App.Look? = null) = repainted(if (look == null) app.repaint() else app.repaint(look))

    /** A book's page colors over everything while its reading screen is in front; null gives the theme's back. */
    fun pageColors(page: Palette?) = repainted(app.repaint(app.look, page))

    private fun repainted(changed: Boolean) {
        paintNightLight()
        if (!changed) return
        // The page color the next start opens on, before anything else can be drawn.
        app.platform.system.launchColor(app.palette.surface)
        window.decorView.setBackgroundColor(app.palette.surface)
        paintBars()
        for (s in screens.all()) {
            s.view?.let { Grain.over(it, app.palette, s.ownPaper) }
            s.onPalette()
        }
        Label.repaintTree(window.decorView)
    }

    /**
     * Volume keys turn pages while a reading screen asks for them (SystemControls.volumeKeys), and page keys while a
     * screen asks for them ([pageKeys]). Neither is taken while a sheet or the drawer is open: the key is Android's then.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val keys = volumeKeys
        if (keys != null && sheets.open == null && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            keys(keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            takenKey = keyCode
            return true
        }
        val pk = pageKeys
        val which = pageKeyOf(keyCode, event)
        if (pk != null && which != null && sheets.open == null && pk(which)) {
            takenKey = keyCode
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == takenKey) { takenKey = -1; return true }
        return super.onKeyUp(keyCode, event)
    }

    /** The key whose press was taken, so its release is taken too. */
    private var takenKey = -1

    /** On or back through the book, or the D-pad's right or left, which a right-to-left book turns the other way. */
    enum class PageKey { ON, BACK, RIGHT, LEFT }

    /**
     * Page keys (an e-reader's buttons, a keyboard's), set by the screen that pages; it answers false to give the key
     * back (a picture or a selection is up).
     */
    var pageKeys: ((PageKey) -> Boolean)? = null

    private fun pageKeyOf(keyCode: Int, event: KeyEvent): PageKey? = when (keyCode) {
        KeyEvent.KEYCODE_PAGE_DOWN -> PageKey.ON
        KeyEvent.KEYCODE_PAGE_UP -> PageKey.BACK
        KeyEvent.KEYCODE_SPACE -> if (event.isShiftPressed) PageKey.BACK else PageKey.ON
        KeyEvent.KEYCODE_DPAD_RIGHT -> PageKey.RIGHT
        KeyEvent.KEYCODE_DPAD_LEFT -> PageKey.LEFT
        else -> null
    }

    @Deprecated("Activity's own; the app takes no AndroidX activity library to replace it")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val done = pickers.remove(requestCode)
        if (done == null) {
            super.onActivityResult(requestCode, resultCode, data)
            return
        }
        done(if (resultCode == RESULT_OK) data else null)
    }

    /** `done` gets the picker's answer (null when canceled), on the main thread. */
    fun startPicker(intent: Intent, done: (Intent?) -> Unit) {
        val code = nextPicker++
        pickers[code] = done
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, code)
        } catch (_: Exception) {
            pickers.remove(code)
            done(null)
        }
    }

    /**
     * A short message on a small raised card just under the screens' top bars. `keep`: it stays until the next message
     * (the same message again leaves it as it is); `long`: up to 5 s rather than 3; with `key`, a key beside the words
     * does `onKey` and takes the card away, and it stays as long as a long one.
     */
    fun toast(message: String, keep: Boolean = false, long: Boolean = false, key: String? = null, onKey: () -> Unit = {}) {
        hideToast?.invoke()
        hideToast = null
        val shown = toastView
        if (keep && shown != null && shownToast == message) return
        shownToast = message
        toastView?.let { root.removeView(it) }
        val keyView = if (key == null) null else WideKey(this, key, chevron = false).apply {
            onTap { hideToast?.invoke(); hideToast = null; toastView?.let { root.removeView(it) }; toastView = null; onKey() }
        }
        val view = noteCard(this, message, keyView).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        // Under the tallest of the top bars (the reader's), whichever screen is up.
        params.topMargin = insets[0] + Tokens.dp(this, Tokens.TOP_ROW_READER + Tokens.S3)
        // Under the night light, as everything else is: added on top it would be a cold card on a warm screen.
        root.addView(view, root.indexOfChild(warm).coerceAtLeast(0), params)
        toastView = view
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(Tokens.ms(Tokens.LAMP))
        if (keep) return
        hideToast = app.threads.later(Tokens.readingTime(this, toastMs(message, long || key != null))) {
            view.animate().alpha(0f).setDuration(Tokens.ms(Tokens.LAMP)).withEndAction {
                root.removeView(view)
                if (toastView === view) toastView = null
            }
        }
    }

    /** How long a toast stays: long enough to read its words. */
    private fun toastMs(message: String, long: Boolean): Long =
        (TOAST_BASE_MS + TOAST_PER_LETTER_MS * message.length).coerceIn(TOAST_LEAST_MS, if (long) TOAST_LONG_MS else TOAST_MOST_MS)

    private var shownToast: String? = null

    /**
     * A card that stays over every screen while a long piece of work goes on (a pairing), under the sheets. Where the
     * screen on top names a place for it (Screen.dockArea) it stands there, short; `form` is told before each placing
     * whether it is short. Null takes it away.
     */
    fun dock(view: View?, form: (short: Boolean) -> Unit = {}) {
        docked?.let { root.removeView(it) }
        root.viewTreeObserver.removeOnGlobalLayoutListener(placing)
        docked = view
        dockForm = form
        dockAsked = null
        dockPlaced = 0
        if (view == null) return
        val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL)
        dockMargins(params)
        root.addView(view, root.indexOfChild(sheetLayer).coerceAtLeast(0), params)
        root.viewTreeObserver.addOnGlobalLayoutListener(placing)
        placeDock()
    }

    private var dockForm: (Boolean) -> Unit = {}

    /** How many times the docked card's place was set since it was docked: a handful is right, hundreds a loop. */
    @Volatile var dockPlaced = 0
        private set

    /** The docked card placed again whenever the window lays itself out. */
    private val placing = ViewTreeObserver.OnGlobalLayoutListener { placeDock() }

    private fun placeDock() {
        val view = docked ?: return
        val area = screens.top?.dockArea()?.takeIf { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
        dockForm(area != null)
        dockOver(view, area)
    }

    /** Over the screens; the docked card stands under it. */
    private lateinit var sheetLayer: FrameLayout

    /** The docked card's sides: a margin in from the screen, and clear of the bars and the cutout at either side. */
    private fun dockMargins(params: FrameLayout.LayoutParams) {
        val side = Tokens.dp(this, Tokens.S4)
        params.leftMargin = side + insets[2]
        params.rightMargin = side + insets[3]
    }

    /**
     * The docked card laid over `area`, its box as wide as the area and centered on it; null puts it back in the middle.
     * Set only when the place asked changes (the panel grows the margins it is given, so those are not compared), so a
     * layout pass that calls this asks for no other.
     */
    private fun dockOver(view: View, area: View?) {
        if (docked !== view) return
        val want = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL)
        dockMargins(want)
        if (area != null) {
            var x = 0
            var y = 0
            var v: View = area
            while (v !== root) {
                x += v.left
                y += v.top
                val up = v.parent as? View ?: return
                x -= up.scrollX
                y -= up.scrollY
                v = up
            }
            // Measured as the frame will measure it, its shadow's room round its box included, for the box's height.
            val room = (view as? Panel)?.room ?: 0
            view.measure(View.MeasureSpec.makeMeasureSpec(area.width + 2 * room, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.AT_MOST))
            want.width = area.width
            want.gravity = Gravity.TOP or Gravity.START
            want.leftMargin = x
            want.rightMargin = 0
            // Across the area's middle; or at its foot, inside it, a little above its edge (the player's cover).
            val box = view.measuredHeight - 2 * room
            want.topMargin = if (screens.top?.dockAtFoot(area) == true) y + area.height - box - Tokens.dp(this, Tokens.S3)
            else y + (area.height - box) / 2
        }
        val asked = listOf(want.width, want.gravity, want.leftMargin, want.rightMargin, want.topMargin)
        if (asked == dockAsked) return
        dockAsked = asked
        dockPlaced++
        view.layoutParams = want
    }

    /** The place last asked for the docked card by [dockOver] (width, gravity, margins), before its panel grew them. */
    private var dockAsked: List<Int>? = null

    /** Takes `view` away if it is the docked card still. */
    fun undock(view: View) {
        if (docked === view) dock(null)
    }

    private var docked: View? = null

    /** The frame the screens stand in: kept out of TalkBack's reach while a sheet is open (Sheets). */
    lateinit var screenFrame: FrameLayout
        private set

    /** The root view, for screens that place something over everything. */
    fun overlay(): FrameLayout = root

    private companion object {
        const val TOAST_BASE_MS = 1000L
        const val TOAST_PER_LETTER_MS = 45L
        const val TOAST_LEAST_MS = 1500L
        const val TOAST_MOST_MS = 3000L
        const val TOAST_LONG_MS = 5000L
        /** How long the window takes to fade from its old look into its new one (the page's own fade is as long). */
        const val LOOK_FADE_MS = 200L
    }
}

var View.shown: Boolean
    get() = visibility == View.VISIBLE
    set(value) { visibility = if (value) View.VISIBLE else View.GONE }
