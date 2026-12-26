package dev.tvinput

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.*
import java.net.Inet4Address
import kotlin.math.ceil

/** Shared presentation. Only the host knows which editor or result owns the text. */
internal class KeyboardPanel(
    private val panel: View,
    private val scope: CoroutineScope,
    private val action: Int,
    private val allowPhone: Boolean,
    private val phoneOnly: Boolean = false,
    private val inputTip: TextView? = null,
    private var symbols: Boolean = false,
    private val remaining: () -> Int = { MAX_LENGTH },
    private val insert: (String) -> Boolean,
    private val erase: () -> Unit,
    private val done: () -> Unit,
) {
    private val context = panel.context
    private val rows = panel.findViewById<LinearLayout>(R.id.rows)
    private val phone = panel.findViewById<View>(R.id.phone)
    private var pairing: Job? = null
    private var unregisterBack: (() -> Unit)? = null
    private var received = false
    private var row = 0
    private var column = 0
    private var verticalAnchor: Double? = null
    private var eraseKey: View? = null
    private var eraseDownTime = -1L
    private var nextErase = 0L
    private var upper = false
    private val activeRow get() = rows.getChildAt(row) as LinearLayout
    private val activeKey get() = activeRow.getChildAt(column) as TextView
    private val controls = mutableListOf<Pair<String, () -> Unit>>()

    init {
        // A new editor needs new callbacks. Page and case changes reuse this editor's views.
        rows.removeAllViews()
        phone.isSelected = false
        phone.visibility = if (allowPhone && !phoneOnly) View.VISIBLE else View.GONE
        phone.setOnClickListener {
            selectPhone()
            startPairing()
        }
        renderKeys()
    }

    private fun renderKeys() {
        val letters = when {
            phoneOnly -> emptyList()
            symbols -> listOf("1234567890", "@#%&*-_+=/", ".,:;?!()'\"")
            upper -> listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM,.")
            else -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm,.")
        }
        controls.clear()
        if (!phoneOnly) {
            controls += (if (symbols) "ABC" else "123") to {
                symbols = !symbols
                renderKeys()
            }
            if (!symbols) controls += (if (upper) "abc" else "ABC") to {
                upper = !upper
                renderKeys()
            }
            controls += context.getString(R.string.space) to { insert(" "); Unit }
            controls += context.getString(R.string.erase) to erase
        } else {
            controls += context.getString(if (received) R.string.rescan else R.string.open_qr) to ::startPairing
        }
        if (!phoneOnly || received) controls += context.getString(action) to done

        val density = context.resources.displayMetrics.density
        val gap = (3 * density).toInt()
        for (y in 0..letters.size) {
            val line = rows.getChildAt(y) as? LinearLayout ?: LinearLayout(context).also {
                rows.addView(it, LinearLayout.LayoutParams.MATCH_PARENT, (52 * density).toInt())
            }
            val chars = letters.getOrNull(y)
            val size = chars?.length ?: controls.size
            if (line.childCount > size) line.removeViews(size, line.childCount - size)
            while (line.childCount < size) {
                val x = line.childCount
                val key = TextView(context, null, 0, R.style.Key).apply {
                    setOnClickListener {
                        if (pairing != null) return@setOnClickListener
                        select(y, x)
                        if (y == rows.childCount - 1) controls[x].second() else insert(text.toString())
                    }
                    // The IME handles D-pad selection; system focus would also highlight the first key.
                    isFocusable = false
                }
                line.addView(key, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(gap, gap, gap, gap)
                })
            }
            for (x in 0 until size) {
                val key = line.getChildAt(x) as TextView
                val label = chars?.get(x)?.toString() ?: controls[x].first
                if (chars == null && controls[x].second === erase) eraseKey = key
                if (key.text != label) key.text = label
            }
        }
        verticalAnchor = null
        activeKey.isSelected = true
    }

    private fun select(y: Int, x: Int) {
        if (!phone.isSelected && y == row && x == column) return
        if (phone.isSelected) inputTip?.setText(R.string.keyboard_tip)
        phone.isSelected = false
        verticalAnchor = null
        eraseDownTime = -1L
        activeKey.isSelected = false
        row = y.coerceIn(0, rows.childCount - 1)
        column = x.coerceIn(0, activeRow.childCount - 1)
        activeKey.isSelected = true
    }

    fun selectPhone() {
        if (phone.visibility == View.VISIBLE && pairing == null) {
            // Keep row and column so Right always returns to the exact key we left.
            activeKey.isSelected = false
            phone.isSelected = true
            inputTip?.setText(R.string.phone_tip)
            eraseDownTime = -1L
        }
    }

    fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (pairing != null) {
            return keyCode in navigation || keyCode == KeyEvent.KEYCODE_BACK
        }
        if (phone.isSelected) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> select(row, column)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (event.repeatCount == 0) startPairing()
            }
            return keyCode in navigation
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (column == 0) selectPhone() else select(row, column - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> select(row, column + 1)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val y = row + if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                val target = rows.getChildAt(y) as? LinearLayout ?: return false
                // Do not accumulate rounding error when crossing rows of different widths.
                val anchor = verticalAnchor ?: ((column + 0.5) / activeRow.childCount)
                // When exactly between two keys prefer the outside key (123 → q, Done → p).
                val x = anchor * target.childCount
                select(y, if (anchor <= 0.5) ceil(x).toInt() - 1 else x.toInt())
                verticalAnchor = anchor
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.repeatCount == 0) {
                    eraseDownTime = if (activeKey === eraseKey) event.downTime else -1L
                    nextErase = event.eventTime + 400
                    activeKey.callOnClick()
                } else if (activeKey === eraseKey && event.downTime == eraseDownTime &&
                    (event.isLongPress || event.eventTime >= nextErase)) {
                    erase()
                    nextErase = event.eventTime + 120
                }
            }
            else -> return false
        }
        return true
    }

    val navigation = setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)

    fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        // Keep the overlay registered through key-down; a stray key-up can close the IME.
        if (keyCode != KeyEvent.KEYCODE_BACK || pairing == null) return keyCode in navigation
        if (!event.isCanceled) cancelPairing()
        return true
    }

    private fun startPairing() {
        if (pairing != null || !allowPhone) return
        val limit = remaining()
        if (limit <= 0) {
            Toast.makeText(context, R.string.full, Toast.LENGTH_SHORT).show()
            return
        }
        val status = panel.findViewById<TextView>(R.id.scan_status)
        val timer = panel.findViewById<TextView>(R.id.scan_time)
        status.setText(R.string.preparing)
        timer.setText(R.string.cancel_scan)
        inputTip?.visibility = View.INVISIBLE
        panel.findViewById<View>(R.id.keys).visibility = View.GONE
        panel.findViewById<View>(R.id.pairing).visibility = View.VISIBLE
        // A predictive Back can otherwise dismiss the entire IME without sending a key event.
        if (Build.VERSION.SDK_INT >= 33) {
            panel.findOnBackInvokedDispatcher()?.let { dispatcher ->
                val callback = OnBackInvokedCallback { cancelPairing() }
                dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
                unregisterBack = { dispatcher.unregisterOnBackInvokedCallback(callback) }
            }
        }
        pairing = scope.launch {
            val session = coroutineContext.job
            var server: PhoneServer? = null
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    val network = context.getSystemService(ConnectivityManager::class.java)
                    val active = network.activeNetwork ?: return@withContext null
                    val caps = network.getNetworkCapabilities(active) ?: return@withContext null
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return@withContext null
                    val ip = network.getLinkProperties(active)?.linkAddresses
                        ?.firstOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress }
                        ?.address?.hostAddress ?: return@withContext null
                    val page = context.assets.open("index.html").bufferedReader().use { it.readText() }
                    ensureActive()
                    val listener = PhoneServer(ip, page, limit) { text ->
                        withContext(Dispatchers.Main) commit@{
                            if (!session.isActive || !insert(text)) return@commit false
                            received = true
                            if (phoneOnly) renderKeys()
                            val last = rows.getChildAt(rows.childCount - 1) as LinearLayout
                            select(rows.childCount - 1, last.childCount - 1)
                            true
                        }
                    }
                    server = listener
                    // One pixel per QR module, including the quiet zone. Scale without interpolation.
                    val code = QRCodeWriter().encode(listener.start(), BarcodeFormat.QR_CODE, 0, 0)
                    val pixels = IntArray(code.width * code.height) { i ->
                        if (code[i % code.width, i / code.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                    }
                    Bitmap.createBitmap(pixels, code.width, code.height, Bitmap.Config.RGB_565)
                }
                if (bitmap == null) {
                    Toast.makeText(context, R.string.network_error, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                panel.findViewById<ImageView>(R.id.qr).setImageDrawable(BitmapDrawable(context.resources, bitmap).apply {
                    isFilterBitmap = false
                })
                status.setText(R.string.scan)
                val deadline = SystemClock.uptimeMillis() + 120_000
                val countdown = launch {
                    while (true) {
                        val left = deadline - SystemClock.uptimeMillis()
                        if (left <= 0) break
                        val seconds = (left + 999) / 1000
                        timer.text = context.getString(R.string.scan_time, seconds / 60, seconds % 60)
                        delay((left - 1) % 1000 + 1)
                    }
                }
                val result = withTimeoutOrNull(120_000) { server?.result?.await() }
                countdown.cancel()
                when (result) {
                    null -> Toast.makeText(context, R.string.expired, Toast.LENGTH_SHORT).show()
                    false -> Toast.makeText(context, R.string.rejected, Toast.LENGTH_SHORT).show()
                    true -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, R.string.network_error, Toast.LENGTH_SHORT).show()
            } finally {
                if (pairing == session) cancelPairing()
                withContext(NonCancellable + Dispatchers.IO) { server?.stop() }
            }
        }
    }

    fun cancelPairing(): Boolean {
        val session = pairing ?: return false
        session.cancel()
        pairing = null
        unregisterBack?.invoke()
        unregisterBack = null
        inputTip?.visibility = View.VISIBLE
        panel.findViewById<View>(R.id.keys).visibility = View.VISIBLE
        panel.findViewById<View>(R.id.pairing).visibility = View.GONE
        panel.findViewById<ImageView>(R.id.qr).setImageDrawable(null)
        return true
    }
}
