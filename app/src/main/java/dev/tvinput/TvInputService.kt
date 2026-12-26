package dev.tvinput

import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

class TvInputService : InputMethodService() {
    private val scope = MainScope()
    private lateinit var panel: View
    private var keyboard: KeyboardPanel? = null

    override fun onEvaluateFullscreenMode() = false

    override fun onCreateInputView(): View {
        panel = layoutInflater.inflate(R.layout.keyboard, null)
        return panel
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        keyboard?.cancelPairing()
        keyboard = null
        super.onStartInput(attribute, restarting)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        keyboard?.cancelPairing()
        val action = when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> R.string.search
            EditorInfo.IME_ACTION_NEXT -> R.string.next
            else -> R.string.done
        }
        val type = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val password = when (type) {
            InputType.TYPE_CLASS_TEXT -> variation in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
        val canPair = type == InputType.TYPE_CLASS_TEXT && !password
        keyboard = KeyboardPanel(panel, scope, action, allowPhone = canPair,
            symbols = type == InputType.TYPE_CLASS_NUMBER,
            insert = { text -> isInputViewShown && currentInputConnection?.commitText(text, 1) == true },
            erase = {
                // Secure editors may expose neither the selection nor surrounding text.
                if (password) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                else currentInputConnection?.apply {
                    if (getSelectedText(0).isNullOrEmpty()) deleteSurroundingTextInCodePoints(1, 0)
                    else commitText("", 1)
                }
            },
            done = { if (!sendDefaultEditorAction(true)) requestHideSelf(0) })
        if (info.privateImeOptions == "dev.tvinput.action.SHOW_QR") keyboard?.selectPhone()
    }

    override fun onAppPrivateCommand(action: String?, data: Bundle?) {
        if (action == "dev.tvinput.action.SHOW_QR" && isInputViewShown) keyboard?.selectPhone()
        else super.onAppPrivateCommand(action, data)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val keys = keyboard
        if (isInputViewShown && keys != null && (keys.onKeyDown(keyCode, event) || keyCode in keys.navigation)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        (isInputViewShown && keyboard?.onKeyUp(keyCode, event) == true) || super.onKeyUp(keyCode, event)

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboard?.cancelPairing()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        keyboard?.cancelPairing()
        keyboard = null
        super.onFinishInput()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
