package dev.tvinput

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

class SetupActivity : Activity() {
    private val keyboardObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = updateStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.setup)
        findViewById<Button>(R.id.settings).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.manual, Toast.LENGTH_LONG).show()
            }
        }
        findViewById<Button>(R.id.choose).setOnClickListener {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, keyboardObserver
        )
        updateStatus()
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(keyboardObserver)
        super.onStop()
    }

    private fun updateStatus() {
        val enabled = getSystemService(InputMethodManager::class.java).enabledInputMethodList
            .firstOrNull { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        findViewById<TextView>(R.id.status).setText(when {
            enabled == null -> R.string.setup
            selected == enabled.id -> R.string.ready
            else -> R.string.enabled
        })
    }
}
