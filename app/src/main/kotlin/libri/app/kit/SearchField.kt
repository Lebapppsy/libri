package libri.app.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout

/** The search box: a pressed pill with the search icon and the words, an X once there are words. */
class SearchField(context: Context, hint: String) : FrameLayout(context) {
    val input: EditText
    private val clear: IconTap
    private var mark: Drawable? = null
    private var change: ((String) -> Unit)? = null
    private val density = resources.displayMetrics.density
    private val lip = (2 * density).toInt()

    var text: String
        get() = input.text.toString()
        set(value) { input.setText(value) }

    init {
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)
        val p = context.libri.palette
        input = EditText(context).apply {
            background = null
            typeface = context.libri.type.ui()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.BODY)
            this.hint = hint
            setHintTextColor(p.muted)
            setTextColor(p.ink)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(0, 0, 0, 0)
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = hint
        }
        clear = IconTap(context, Icon.Close, Strings.Book.CLEAR_SEARCH, 16f, muted = true)
        clear.visibility = GONE
        clear.onTap {
            input.setText("")
            input.requestFocus()
        }
        val h = Tokens.dp(context, Tokens.TOUCH)
        addView(input, LayoutParams(LayoutParams.MATCH_PARENT, h, Gravity.CENTER_VERTICAL).apply {
            leftMargin = lip + Tokens.dp(context, 14f + 20f + 8f)
            rightMargin = lip + Tokens.dp(context, EMPTY_END)
        })
        addView(clear, LayoutParams(h, h, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = lip })
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val words = s?.toString() ?: ""
                clear.visibility = if (words.isEmpty()) GONE else VISIBLE
                // Room for the clear key only while it shows, or an empty field in a crowded bar would cut its own hint.
                val end = lip + Tokens.dp(context, if (words.isEmpty()) EMPTY_END else 36f)
                (input.layoutParams as LayoutParams).let { lp -> if (lp.rightMargin != end) { lp.rightMargin = end; input.requestLayout() } }
                change?.invoke(words)
            }
        })
    }

    fun onChange(action: (String) -> Unit) { change = action }

    /** The field is a cell of a boxed bar (TopRow): it draws no shape of its own, only its mark and its words. */
    var inBox: Boolean = false
        set(value) { if (field != value) { field = value; invalidate() } }

    /** Off, its mark and words stand gray and a tap does nothing. */
    fun enabled(on: Boolean) {
        if (isEnabled == on) return
        isEnabled = on
        input.isEnabled = on
        clear.isEnabled = on
        if (!on) leave()
        paint()
    }

    /** Closes the keyboard and lets go of the focus (Back on an empty search). */
    fun leave() {
        input.clearFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(Tokens.dp(context, Tokens.TOUCH) + 2 * lip, MeasureSpec.EXACTLY))
    }

    override fun onDraw(canvas: Canvas) {
        val p = context.libri.palette
        val l = lip.toFloat()
        val h = height - 2 * l
        if (!inBox) Surface.shared.draw(canvas, l, l, width - 2 * l, h, h / 2, Tokens.LIFT_KEY_WIDE * density, -1f, p, density)
        val quiet = if (isEnabled) p.muted else p.second
        val d = mark ?: Icon.Search.drawable(context, quiet, 20f).also { mark = it }
        d.setTint(quiet)
        canvas.save()
        canvas.translate(l + Tokens.dpf(context, 14f), height / 2f - d.bounds.height() / 2f)
        d.draw(canvas)
        canvas.restore()
    }

    fun paint() {
        val p = context.libri.palette
        input.setTextColor(if (isEnabled) p.ink else p.second)
        input.setHintTextColor(if (isEnabled) p.muted else p.second)
        clear.invalidate()
        invalidate()
    }

    private companion object {
        /** The room at the words' end while the field is empty (no clear key), in dp. */
        const val EMPTY_END = 8f
    }
}
