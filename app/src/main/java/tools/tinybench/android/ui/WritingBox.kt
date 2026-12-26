package tools.tinybench.android.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import tools.tinybench.android.R
import tools.tinybench.android.desk.DeskJob

/** The box a long text is typed or pasted in. Android's own stays quick with a whole book in it, which Compose's doesn't. */
@Composable
fun WritingBox(job: DeskJob, isTyping: Boolean, modifier: Modifier = Modifier, focus: (Boolean) -> Unit) {
    val words = job.desk.words ?: return
    val hint = stringResource(words.hint)
    val ink = Theme.ink.toArgb()
    val muted = Theme.muted.toArgb()
    val changes = job.changes
    Box(modifier.background(Theme.surface).border(Theme.rule, Theme.ink)) {
        AndroidView(
            { context ->
                BookBox(context).apply {
                    typeface = if (words.isCode) Typeface.MONOSPACE else ResourcesCompat.getFont(context, R.font.inter_regular)
                    // What someone types is what the tool gets.
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        if (words.isCode) InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        else if (words.isExact) InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    if (words.isCode) typeface = Typeface.MONOSPACE
                    show(job.text, changes)
                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
                        override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit
                        override fun afterTextChanged(text: Editable) { if (!isShowing) job.typed(text.toString()) }
                    })
                }
            },
            Modifier.fillMaxSize().testTag("text"),
            update = { box ->
                box.hint = hint
                box.setTextColor(ink)
                box.setHintTextColor(muted)
                box.told = focus
                if (box.shown != changes) box.show(job.text, changes)
                if (!isTyping && box.isFocused) box.stop()
            },
        )
        if (job.isReading) Box(Modifier.fillMaxSize().background(Theme.surface), Alignment.Center) { CircularProgressIndicator(color = Theme.ink) }
    }
}

@SuppressLint("AppCompatCustomView", "ViewConstructor") // The app has no AppCompat.
private class BookBox(context: Context) : EditText(context) {
    /** The change of the job's text that is in the box. */
    var shown = -1
    var isShowing = false
    var told: (Boolean) -> Unit = {}

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        val inset = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, resources.displayMetrics).toInt()
        setPadding(inset, inset, inset, inset)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        // The job keeps the text. Android would also keep it, and can't if it is long.
        isSaveEnabled = false
        isVerticalScrollBarEnabled = true
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }

    fun show(text: String, change: Int) {
        isShowing = true
        shown = change
        setText(text)
        isShowing = false
        scrollTo(0, 0)
    }

    fun stop() {
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        clearFocus()
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        told(focused)
    }

    /** The page around it only scrolls if there is nothing to scroll in here. */
    @SuppressLint("ClickableViewAccessibility") // It only looks at where the finger is.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (canScrollVertically(1) || canScrollVertically(-1)) parent?.requestDisallowInterceptTouchEvent(event.actionMasked != MotionEvent.ACTION_UP)
        return super.onTouchEvent(event)
    }
}
