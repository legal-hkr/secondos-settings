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
import androidx.compose.ui.platform.PlatformTextInputSessionScope
import androidx.compose.ui.platform.establishTextInputSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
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
    this then TextEntryElement(state, spec, null, { onAction(it.toString()) }, state.session) then Modifier.focusRequester(state.focus).focusable()

/**
 * A PIN's typing (SPEC §3.11): as [textEntry], but what is made of the digits never goes through a `String` – [onTyped] gets the editor's own text, to make a credential of and clear – and the typing ends by itself once [complete] says the digits are all there (the fields that check themselves), as with the keyboard's action.
 */
fun Modifier.pinEntry(state: TextEntryState, spec: TextEntrySpec, complete: (CharSequence) -> Boolean, onTyped: (Editable) -> Unit): Modifier =
    this then TextEntryElement(state, spec, complete, onTyped, state.session) then Modifier.focusRequester(state.focus).focusable()

private data class TextEntryElement(
    val state: TextEntryState,
    val spec: TextEntrySpec,
    val complete: ((CharSequence) -> Boolean)?,
    val onAction: (Editable) -> Unit,
    val session: Int,
) : ModifierNodeElement<TextEntryNode>() {
    override fun create() = TextEntryNode(state, spec, complete, onAction, session)

    override fun update(node: TextEntryNode) = node.update(state, spec, complete, onAction, session)

    override fun InspectorInfo.inspectableProperties() {
        name = "textEntry"
    }
}

private class TextEntryNode(
    private var state: TextEntryState,
    private var spec: TextEntrySpec,
    private var complete: ((CharSequence) -> Boolean)?,
    private var onAction: (Editable) -> Unit,
    private var session: Int,
) : Modifier.Node(), PlatformTextInputModifierNode, FocusEventModifierNode {
    private var focused = false
    private var started = 0
    private var job: Job? = null

    fun update(state: TextEntryState, spec: TextEntrySpec, complete: ((CharSequence) -> Boolean)?, onAction: (Editable) -> Unit, session: Int) {
        this.state = state
        this.spec = spec
        this.complete = complete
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

    // The session while it runs: a field opened again in it restarts there (start)
    private var input: PlatformTextInputSessionScope? = null

    private fun start() {
        started = session
        val text = SpannableStringBuilder(state.initial).also { Selection.setSelection(it, it.length) }
        fun request(view: View) = object : PlatformTextInputMethodRequest {
            override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                outAttributes.inputType = spec.inputType
                outAttributes.imeOptions = spec.imeAction
                outAttributes.hintText = spec.hint
                outAttributes.initialSelStart = Selection.getSelectionStart(text)
                outAttributes.initialSelEnd = Selection.getSelectionEnd(text)
                return EntryConnection(view, text, { complete?.invoke(it) == true }, ::done)
            }
        }
        val running = input
        if (running != null) {
            // The next field of the same typing ("Powtórz PIN" after "Nowy PIN"): the keyboard stays and restarts with
            // the new field – a new request replaces the one before (Compose cancels it). Ending the session and starting
            // another raced Android's hiding the keyboard against showing it, which sometimes won (owner's test).
            running.launch { running.startInputMethod(request(running.view)) }
            return
        }
        job?.cancel()
        job = coroutineScope.launch {
            establishTextInputSession {
                input = this
                try {
                    // Compose restarts the keyboard on the request and shows it; ending the session hides it. The request
                    // runs as a child, so a later one can replace it without ending the session.
                    launch { startInputMethod(request(view)) }
                    awaitCancellation()
                } finally {
                    input = null
                }
            }
        }
    }

    private fun done(text: Editable) {
        val asked = state.session
        onAction(text)
        // The session ends with the action – the keyboard closes and a later wake-up doesn't bring it back – unless the
        // row opened its field again at once, for the next step: that restarts within this session (start)
        if (state.session == asked) stop()
    }

    private fun stop() {
        job?.cancel()
        job = null
    }
}

/**
 * The keyboard's connection to the row's text: Android's own editing over an [Editable] (`BaseInputConnection` as a full editor), with what a text view adds itself – the selection reported after every change and the extracted text the keyboard's preview reads (and follows when it asks to monitor it).
 */
private class EntryConnection(
    private val view: View,
    private val text: Editable,
    private val complete: (CharSequence) -> Boolean,
    private val onAction: (Editable) -> Unit,
) : BaseInputConnection(view, true) {
    private val input = view.context.getSystemService(InputMethodManager::class.java)
    private var batch = 0
    private var monitor = -1

    // The action came: the row gets the text and a new typing gets a new connection; what still reaches this one (keys
    // typed fast after a field ended itself) acts no more (review: a second action from the old connection)
    private var ended = false

    private fun act() {
        if (ended) return
        ended = true
        onAction(text)
    }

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
            KeyEvent.KEYCODE_ENTER -> act()
            // A dead key's accent (the combining bit, negative) types nothing
            else -> event.unicodeChar.takeIf { it > 0 }?.let { commitText(String(Character.toChars(it)), 1) }
        }
        return true
    }

    override fun performEditorAction(actionCode: Int): Boolean {
        act()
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
        // After the action nothing more is reported or acted on. The text is left as it is: closing the session itself
        // calls in here (finishComposingText) before the row has read the text it was handed
        if (ended) return
        input.updateSelection(view, Selection.getSelectionStart(text), Selection.getSelectionEnd(text), getComposingSpanStart(text), getComposingSpanEnd(text))
        if (monitor >= 0) input.updateExtractedText(view, monitor, extracted())
        // A field that checks itself ends the typing once its text is whole, as the action would
        if (complete(text)) act()
    }

    /** What the keyboard asks for to show the text, a PIN's too: the last digit shows for a moment, as Android's "Show passwords" says. */
    private fun extracted() = ExtractedText().apply {
        text = this@EntryConnection.text.toString()
        startOffset = 0
        partialStartOffset = -1
        partialEndOffset = -1
        selectionStart = Selection.getSelectionStart(this@EntryConnection.text)
        selectionEnd = Selection.getSelectionEnd(this@EntryConnection.text)
    }
}
