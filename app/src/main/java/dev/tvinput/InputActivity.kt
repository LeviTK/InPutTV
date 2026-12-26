package dev.tvinput

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

/** Activity Result API v1. Never attach to the caller's current InputConnection. */
class InputActivity : Activity() {
    private val scope = MainScope()
    private var keyboard: KeyboardPanel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val recipient = callingPackage
        if (recipient == null || intent.action != "dev.tvinput.action.INPUT" || savedInstanceState != null) {
            finish()
            return
        }
        val mode: String
        val limit: Int
        val title: String
        val hint: String
        try {
            val extras = intent.extras ?: Bundle.EMPTY
            // Read exact types: a malformed extra must not silently enable another mode.
            @Suppress("DEPRECATION")
            fun value(name: String, default: Any): Any = if (extras.containsKey(name)) requireNotNull(extras[name]) else default
            require(value("apiVersion", 1) == 1)
            require(value("inputType", InputType.TYPE_CLASS_TEXT) == InputType.TYPE_CLASS_TEXT)
            mode = value("mode", "both") as String
            require(mode in setOf("keyboard", "qr", "both"))
            limit = value("maxLength", MAX_LENGTH) as Int
            require(limit in 1..MAX_LENGTH)
            title = value("title", getString(R.string.input_title)) as String
            hint = value("hint", getString(R.string.try_input)) as String
            require(title.length <= 40 && title.isSingleLine() && hint.length <= 80 && hint.isSingleLine())
        } catch (_: RuntimeException) {
            setResult(RESULT_CANCELED, Intent().putExtra("error", "invalid_request"))
            finish()
            return
        }

        setContentView(R.layout.input)
        findViewById<TextView>(R.id.recipient).text = getString(R.string.recipient, recipient)
        findViewById<TextView>(R.id.prompt).text = title
        val preview = findViewById<TextView>(R.id.preview)
        preview.hint = hint
        val scroll = findViewById<ScrollView>(R.id.scroll)
        val count = findViewById<TextView>(R.id.count)
        var draft = ""
        fun update(value: String) {
            draft = value
            preview.text = value
            count.text = getString(R.string.count, value.length, limit)
            scroll.post { scroll.scrollTo(0, preview.height) }
        }
        update("")
        val qrOnly = mode == "qr"
        val tip = findViewById<TextView>(R.id.input_tip)
        if (!qrOnly) tip.setText(R.string.keyboard_tip)
        keyboard = KeyboardPanel(findViewById(R.id.panel), scope, R.string.confirm,
            allowPhone = mode != "keyboard", phoneOnly = qrOnly, inputTip = tip,
            remaining = { if (qrOnly) limit else limit - draft.length },
            insert = { text ->
                val next = if (qrOnly) text else draft + text
                if (next.length > limit) Toast.makeText(this, R.string.full, Toast.LENGTH_SHORT).show()
                else update(next)
                next.length <= limit
            },
            erase = { if (draft.isNotEmpty()) update(draft.substring(0, draft.offsetByCodePoints(draft.length, -1))) },
            done = {
                if (draft.isBlank()) Toast.makeText(this, R.string.empty, Toast.LENGTH_SHORT).show()
                else {
                    setResult(RESULT_OK, Intent().putExtra("text", draft).putExtra("apiVersion", 1))
                    finish()
                }
            })
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyboard?.onKeyDown(keyCode, event) == true) return true
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            val scroll = findViewById<ScrollView>(R.id.scroll)
            scroll.pageScroll(if (keyCode == KeyEvent.KEYCODE_DPAD_UP) View.FOCUS_UP else View.FOCUS_DOWN)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        keyboard?.onKeyUp(keyCode, event) == true || super.onKeyUp(keyCode, event)

    override fun onPause() {
        keyboard?.cancelPairing()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
