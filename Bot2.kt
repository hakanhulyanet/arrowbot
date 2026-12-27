package bot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.*
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*

class BotService : AccessibilityService() {
    private val ui = Handler(Looper.getMainLooper())
    private var running = false
    private var target: String? = null
    private var away = 0
    private var tries = 0
    private val closeText = Regex("^(x|×|✕|>>|>\\|)$|close|kapat|skip|atla|reklamı geç", RegexOption.IGNORE_CASE)
    private lateinit var button: Button
    private val step = Runnable { shoot() }

    override fun onServiceConnected() {
        button = Button(this).apply { text = "BAŞLAT"; setOnClickListener { set(!running) } }
        val lp = WindowManager.LayoutParams(-2, -2,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.y = resources.displayMetrics.heightPixels / 8
        getSystemService(WindowManager::class.java).addView(button, lp)
    }

    private fun set(on: Boolean) {
        running = on
        if (on) { target = rootInActiveWindow?.packageName?.toString(); away = 0; tries = 0 }
        button.text = if (on) "DURDUR" else "BAŞLAT"
        ui.removeCallbacks(step)
        if (on) ui.postDelayed(step, 400)
    }

    private fun stop(msg: String) { set(false); button.text = msg; Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }

    private fun shoot() {
        val root = rootInActiveWindow ?: return again(1000)
        if (root.packageName?.toString() != target) {
            // Play Store, browser etc. opened by an ad
            if (++away > 5) return stop("Oyundan çıkıldı")
            performGlobalAction(GLOBAL_ACTION_BACK)
            return again(1500)
        }
        away = 0
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(s: ScreenshotResult) {
                val bmp = Bitmap.wrapHardwareBuffer(s.hardwareBuffer, s.colorSpace)!!
                    .copy(Bitmap.Config.ARGB_8888, false)
                s.hardwareBuffer.close()
                Thread {
                    val px = IntArray(bmp.width * bmp.height)
                    bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    // The game has a cream background; ads do not.
                    var cream = 0; var all = 0
                    for (i in px.indices step 37) {
                        val c = px[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
                        all++; if (r > 235 && g > 228 && b > 205 && r >= b + 8) cream++
                    }
                    val game = cream * 100 / all > 55
                    val move = if (game) findMove(px, bmp.width, bmp.height) else null
                    ui.post {
                        if (!running) return@post
                        if (!game) {
                            val now = rootInActiveWindow
                            return@post if (++tries > 3 && now != null) closeAd(now) else again(700)
                        }
                        tries = 0
                        button.text = if (move == null) "DURDUR: hamle yok" else "DURDUR: oynuyor"
                        if (move == null) return@post again(1500)
                        tap(move.first.toFloat(), move.second.toFloat())
                        again(900)
                    }
                }.start()
            }
            override fun onFailure(code: Int) = stop("Ekran alınamadı: $code")
        })
    }

    private fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50)).build(), null, null)
    }

    private fun again(ms: Long) {
        ui.removeCallbacks(step)
        if (running) ui.postDelayed(step, ms)
    }

    private fun findClose(n: AccessibilityNodeInfo): Rect? {
        val label = (n.contentDescription ?: n.text)?.toString()?.trim()
        if (label != null && n.isVisibleToUser && closeText.containsMatchIn(label)) {
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (r.width() in 1 until resources.displayMetrics.widthPixels / 2) return r
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { c -> findClose(c)?.let { return it } }
        return null
    }

    private fun closeAd(root: AccessibilityNodeInfo) {
        if (tries > 45) return stop("Reklam kapanmadı")
        button.text = "REKLAM"
        val r = findClose(root)
        val w = resources.displayMetrics.widthPixels.toFloat()
        if (r != null) tap(r.exactCenterX(), r.exactCenterY())
        else if (tries > 5) when (tries % 3) {
            // unlabeled X or arrow: usually in a top corner
            0 -> tap(w * .93f, w * .13f)
            1 -> tap(w * .07f, w * .13f)
            else -> performGlobalAction(GLOBAL_ACTION_BACK)
        }
        again(2000)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
