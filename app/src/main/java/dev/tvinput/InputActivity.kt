package dev.tvinput

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

/** Activity Result: v1 text, v2 local password. Never attach to the caller's InputConnection. */
class InputActivity : Activity() {
    private val scope = MainScope()
    private var keyboard: KeyboardPanel? = null
    private var password = false
    private var draft = ""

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
            val version = value("apiVersion", 1) as Int
            val type = value("inputType", InputType.TYPE_CLASS_TEXT)
            mode = value("mode", "both") as String
            limit = value("maxLength", MAX_LENGTH) as Int
            require(limit in 1..MAX_LENGTH)
            password = version == 2
            if (password) {
                require(type == (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
                require(mode == "keyboard")
                require(packageManager.checkSignatures(packageName, recipient) == PackageManager.SIGNATURE_MATCH)
                title = getString(R.string.password_title)
                hint = getString(R.string.password_hint)
            } else {
                require(version == 1 && type == InputType.TYPE_CLASS_TEXT)
                require(mode in setOf("keyboard", "qr", "both"))
                title = value("title", getString(R.string.input_title)) as String
                hint = value("hint", getString(R.string.try_input)) as String
                require(title.length <= 40 && title.isSingleLine() && hint.length <= 80 && hint.isSingleLine())
            }
        } catch (_: RuntimeException) {
            setResult(RESULT_CANCELED, Intent().putExtra("error", "invalid_request"))
            finish()
            return
        }

        if (password) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.input)
        findViewById<TextView>(R.id.recipient).text = getString(R.string.recipient, recipient)
        findViewById<TextView>(R.id.prompt).text = title
        val preview = findViewById<TextView>(R.id.preview)
        preview.hint = hint
        val scroll = findViewById<ScrollView>(R.id.scroll)
        val count = findViewById<TextView>(R.id.count)
        fun update(value: String) {
            draft = value
            // The cleartext must never reach the view hierarchy, even for one frame.
            preview.text = if (password) "•".repeat(value.length) else value
            count.text = getString(R.string.count, value.length, limit)
            scroll.post { scroll.scrollTo(0, preview.height) }
        }
        update("")
        val qrOnly = mode == "qr"
        val tip = findViewById<TextView>(R.id.input_tip)
        if (password) tip.setText(R.string.password_tip)
        else if (!qrOnly) tip.setText(R.string.keyboard_tip)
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
                if (draft.isEmpty() || (!password && draft.isBlank())) {
                    Toast.makeText(this, R.string.empty, Toast.LENGTH_SHORT).show()
                } else {
                    val result = if (password) {
                        Intent().putExtra("password", draft).putExtra("apiVersion", 2)
                    } else {
                        Intent().putExtra("text", draft).putExtra("apiVersion", 1)
                    }
                    setResult(RESULT_OK, result)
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
        if (password) {
            draft = ""
            if (!isFinishing) finish()
        }
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
