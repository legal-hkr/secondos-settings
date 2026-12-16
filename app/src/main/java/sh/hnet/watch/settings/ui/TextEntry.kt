package sh.hnet.watch.settings.ui

import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputModifierNode
import androidx.compose.ui.platform.establishTextInputSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What a field is for the keyboard (SPEC §2.3): its type, its action and its short hint ("Hasło", "PIN"). */
data class TextEntrySpec(val inputType: Int, val imeAction: Int, val hint: String)

/**
 * A row's typing (SPEC §2.3, LOGIKA §3): [open] starts it with a value and shows the keyboard; the keyboard's action hands the text to the row. The text is kept here, not in a view, so a keyboard that starts again (the screen woke up) goes on with it.
 */
@Stable
class TextEntryState {
    internal val focus = FocusRequester()
    internal var session by mutableIntStateOf(0)
    internal var initial: String = ""

    /** Typing starts again from [value], the cursor at its end. */
    fun open(value: String) {
        initial = value
        session++
        focus.requestFocus()
    }
}

/**
 * The row as a text editor without a field on screen (LOGIKA §3): the keyboard is full screen and its preview shows the text, so the row only needs Compose's own text input session (`PlatformTextInputModifierNode`), whose `EditorInfo` it fills itself – the hint too, which Compose's text fields don't pass.
 */
fun Modifier.textEntry(state: TextEntryState, spec: TextEntrySpec, onAction: (String) -> Unit): Modifier =
    this then TextEntryElement(state, spec, onAction, state.session) then Modifier.focusRequester(state.focus).focusable()

private data class TextEntryElement(
    val state: TextEntryState,
    val spec: TextEntrySpec,
    val onAction: (String) -> Unit,
    val session: Int,
) : ModifierNodeElement<TextEntryNode>() {
    override fun create() = TextEntryNode(state, spec, onAction, session)

    override fun update(node: TextEntryNode) = node.update(state, spec, onAction, session)

    override fun InspectorInfo.inspectableProperties() {
        name = "textEntry"
    }
}

private class TextEntryNode(
    private var state: TextEntryState,
    private var spec: TextEntrySpec,
    private var onAction: (String) -> Unit,
    private var session: Int,
) : Modifier.Node(), PlatformTextInputModifierNode, FocusEventModifierNode {
    private var focused = false
    private var started = 0
    private var job: Job? = null

    fun update(state: TextEntryState, spec: TextEntrySpec, onAction: (String) -> Unit, session: Int) {
        this.state = state
        this.spec = spec
        this.onAction = onAction
        if (session != this.session) {
            this.session = session
            if (focused) start()
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        focused = focusState.isFocused
        if (focused && session > started) start()
        if (!focused) stop()
    }

    override fun onDetach() {
        stop()
    }

    private fun start() {
        started = session
        job?.cancel()
        val text = SpannableStringBuilder(state.initial).also { Selection.setSelection(it, it.length) }
        job = coroutineScope.launch {
            establishTextInputSession {
                val request = object : PlatformTextInputMethodRequest {
                    override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                        outAttributes.inputType = spec.inputType
                        outAttributes.imeOptions = spec.imeAction
                        outAttributes.hintText = spec.hint
                        outAttributes.initialSelStart = Selection.getSelectionStart(text)
                        outAttributes.initialSelEnd = Selection.getSelectionEnd(text)
                        return EntryConnection(view, text, ::done)
                    }
                }
                // Compose restarts the keyboard on the request and shows it; ending the session hides it
                startInputMethod(request)
            }
        }
    }

    private fun done(text: String) {
        // The session ends with the action: the keyboard closes and a later wake-up doesn't bring it back
        stop()
        onAction(text)
    }

    private fun stop() {
        job?.cancel()
        job = null
    }
}

/**
 * The keyboard's connection to the row's text: Android's own editing over an [Editable] (`BaseInputConnection` as a full editor), with what a text view adds itself – the selection reported after every change and the extracted text the keyboard's preview reads (and follows when it asks to monitor it).
 */
private class EntryConnection(private val view: View, private val text: Editable, private val onAction: (String) -> Unit) : BaseInputConnection(view, true) {
    private val input = view.context.getSystemService(InputMethodManager::class.java)
    private var batch = 0
    private var monitor = -1

    override fun getEditable(): Editable = text

    override fun beginBatchEdit(): Boolean {
        batch++
        return true
    }

    override fun endBatchEdit(): Boolean {
        batch = (batch - 1).coerceAtLeast(0)
        if (batch == 0) report()
        return batch > 0
    }

    // The editing calls report through their own batch (BaseInputConnection wraps them in begin/endBatchEdit); a selection change doesn't
    override fun setSelection(start: Int, end: Int) = super.setSelection(start, end).also { changed() }

    /** Keys a keyboard sends as events: Delete edits the text, a character is typed; the view has nothing else for them. */
    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return true
        when (event.keyCode) {
            KeyEvent.KEYCODE_DEL -> {
                beginBatchEdit()
                val start = Selection.getSelectionStart(text)
                val end = Selection.getSelectionEnd(text)
                if (start != end) text.delete(minOf(start, end), maxOf(start, end)) else if (start > 0) text.delete(start - 1, start)
                endBatchEdit()
            }
            KeyEvent.KEYCODE_ENTER -> onAction(text.toString())
            // A dead key's accent (the combining bit, negative) types nothing
            else -> event.unicodeChar.takeIf { it > 0 }?.let { commitText(String(Character.toChars(it)), 1) }
        }
        return true
    }

    override fun performEditorAction(actionCode: Int): Boolean {
        onAction(text.toString())
        return true
    }

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText {
        if (flags and GET_EXTRACTED_TEXT_MONITOR != 0) monitor = request?.token ?: 0
        return extracted()
    }

    private fun changed() {
        if (batch == 0) report()
    }

    private fun report() {
        input.updateSelection(view, Selection.getSelectionStart(text), Selection.getSelectionEnd(text), getComposingSpanStart(text), getComposingSpanEnd(text))
        if (monitor >= 0) input.updateExtractedText(view, monitor, extracted())
    }

    private fun extracted() = ExtractedText().apply {
        text = this@EntryConnection.text.toString()
        startOffset = 0
        partialStartOffset = -1
        partialEndOffset = -1
        selectionStart = Selection.getSelectionStart(this@EntryConnection.text)
        selectionEnd = Selection.getSelectionEnd(this@EntryConnection.text)
    }
}
