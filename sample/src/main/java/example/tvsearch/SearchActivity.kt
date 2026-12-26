package example.tvsearch

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

// Platform-only demo for TV apps that don't use AndroidX. See docs/API.md for ComponentActivity.
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class SearchActivity : Activity() {
    private lateinit var query: EditText
    private lateinit var status: TextView
    private var pending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.search)
        query = findViewById(R.id.query)
        status = findViewById(R.id.status)
        for ((id, mode) in listOf(R.id.both to "both", R.id.keyboard to "keyboard", R.id.qr to "qr")) {
            findViewById<Button>(id).setOnClickListener {
                val request = Intent("dev.tvinput.action.INPUT").setPackage("dev.tvinput")
                    .putExtra("apiVersion", 1).putExtra("mode", mode).putExtra("maxLength", 64)
                    .putExtra("title", getString(R.string.title)).putExtra("hint", getString(R.string.hint))
                try {
                    startActivityForResult(request, 1)
                    pending = true
                } catch (_: ActivityNotFoundException) {
                    status.setText(R.string.unavailable)
                    openKeyboard()
                } catch (_: SecurityException) {
                    status.setText(R.string.unavailable)
                    openKeyboard()
                }
            }
        }
        findViewById<Button>(R.id.ime).setOnClickListener { openKeyboard() }
        query.privateImeOptions = "dev.tvinput.action.SHOW_QR"
        query.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            status.text = getString(R.string.searched, query.text)
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(query.windowToken, 0)
            true
        }
    }

    private fun openKeyboard() {
        if (query.requestFocus()) query.post {
            getSystemService(InputMethodManager::class.java).showSoftInput(query, 0)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // Some systems also send RESULT_CANCELED when launch threw ActivityNotFoundException.
        if (requestCode != 1 || !pending) return
        pending = false
        val text = data?.getStringExtra("text")
        if (resultCode == RESULT_OK && data?.getIntExtra("apiVersion", 0) == 1 &&
            !text.isNullOrBlank() && text.length <= 64 && text.none { it.isISOControl() }) {
            query.setText(text)
            query.setSelection(text.length)
            status.setText(R.string.received)
        } else {
            status.setText(if (data?.hasExtra("error") == true) R.string.invalid else R.string.canceled)
        }
    }
}
