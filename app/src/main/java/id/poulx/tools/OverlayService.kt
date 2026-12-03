package id.poulx.tools

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.TextView
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

object Overlay {
    @Volatile var appVisible = true
    private var asked = false
    fun apply(c: Context, json: String) {
        val o = JSONObject(json)
        c.getSharedPreferences("px", 0).edit().putString("cfg", json).apply()
        val i = Intent(c, OverlayService::class.java)
        if (o.optBoolean("mon") || o.optBoolean("cross")) {
            if (Settings.canDrawOverlays(c)) c.startForegroundService(i)
            else if (!asked) {
                asked = true
                c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } else c.stopService(i)
    }
}

class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        try {
            val o = JSONObject(c.getSharedPreferences("px", 0).getString("cfg", "{}")!!)
            if (o.optInt("boot") == 1 && Settings.canDrawOverlays(c) && (o.optBoolean("mon") || o.optBoolean("cross")))
                c.startForegroundService(Intent(c, OverlayService::class.java))
        } catch (e: Exception) { }
    }
}

class Cross(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 255, 120); strokeWidth = 3f; style = Paint.Style.STROKE }
    override fun onDraw(cv: Canvas) {
        val m = width / 2f
        cv.drawLine(m, 2f, m, m - 8f, p); cv.drawLine(m, m + 8f, m, height - 2f, p)
        cv.drawLine(2f, m, m - 8f, m, p); cv.drawLine(m + 8f, m, width - 2f, m, p)
        cv.drawCircle(m, m, 2f, p)
    }
}

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var st: Stats
    private val h = Handler(Looper.getMainLooper())
    private var cfg = JSONObject()
    private var hud: TextView? = null
    private var xh: View? = null
    private var wl: PowerManager.WakeLock? = null
    private var prevDnd = -1
    private val t0 = System.currentTimeMillis()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        st = Stats(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("px", "Monitor PoulXTools", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "px").setContentTitle("PoulXTools aktif")
            .setContentText("Monitor game berjalan").setSmallIcon(R.drawable.ic_launcher).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rebuild() {
        hud?.let { wm.removeView(it) }; xh?.let { wm.removeView(it) }; hud = null; xh = null
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val fl = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (cfg.optBoolean("mon")) {
            val tv = TextView(this)
            tv.setTextColor(Color.WHITE); tv.typeface = Typeface.DEFAULT_BOLD
            tv.textSize = 12f * cfg.optDouble("size", 1.0).toFloat()
            tv.setPadding(dp(14), dp(8), dp(14), dp(8))
            tv.background = GradientDrawable().apply { setColor(Color.parseColor("#F21B1F2E")); setStroke(dp(1), Color.parseColor("#565C70")); cornerRadius = dp(14).toFloat() }
            tv.alpha = cfg.optInt("alpha", 95) / 100f
            val lp = WindowManager.LayoutParams(-2, -2, type, fl, PixelFormat.TRANSLUCENT)
            when (cfg.optString("pos", "top")) {
                "bottom" -> { lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; lp.y = dp(12) }
                "left" -> { lp.gravity = Gravity.START or Gravity.CENTER_VERTICAL; lp.x = dp(12) }
                "right" -> { lp.gravity = Gravity.END or Gravity.CENTER_VERTICAL; lp.x = dp(12) }
                else -> { lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; lp.y = dp(12) }
            }
            tv.setOnTouchListener(object : View.OnTouchListener {
                var dx = 0f; var dy = 0f; var sx = 0; var sy = 0
                override fun onTouch(v: View, e: MotionEvent): Boolean {
                    if (e.action == MotionEvent.ACTION_DOWN) {
                        if (lp.gravity != (Gravity.TOP or Gravity.START)) {
                            val loc = IntArray(2); v.getLocationOnScreen(loc)
                            lp.gravity = Gravity.TOP or Gravity.START; lp.x = loc[0]; lp.y = loc[1]; wm.updateViewLayout(v, lp)
                        }
                        sx = lp.x; sy = lp.y; dx = e.rawX; dy = e.rawY
                    } else if (e.action == MotionEvent.ACTION_MOVE) {
                        lp.x = sx + (e.rawX - dx).toInt(); lp.y = sy + (e.rawY - dy).toInt(); wm.updateViewLayout(v, lp)
                    }
                    return true
                }
            })
            wm.addView(tv, lp); hud = tv
        }
        if (cfg.optBoolean("cross")) {
            val v = Cross(this)
            wm.addView(v, WindowManager.LayoutParams(dp(56), dp(56), type, fl or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER })
            xh = v
        }
    }

    @Suppress("DEPRECATION")
    private fun policy() {
        if (cfg.optInt("awake") == 1) {
            if (wl == null) wl = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "px:awake").also { it.acquire() }
        } else { wl?.release(); wl = null }
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.isNotificationPolicyAccessGranted) {
            if (cfg.optInt("dnd") == 1) {
                if (prevDnd < 0) prevDnd = nm.currentInterruptionFilter
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            } else if (prevDnd >= 0) { nm.setInterruptionFilter(prevDnd); prevDnd = -1 }
        }
    }

    private fun f(d: Double) = String.format(Locale("id", "ID"), "%.2f", d)

    private fun text(): String {
        val o = cfg.optJSONObject("items") ?: JSONObject()
        val p = ArrayList<String>()
        fun on(k: String) = o.optInt(k, 1) == 1
        if (on("clk")) p.add(SimpleDateFormat("HH.mm", Locale.getDefault()).format(Date()))
        if (on("fps")) p.add("${st.hz()}Hz")
        if (on("cpu")) { val c = st.cpu(); p.add(if (c >= 0) "CPU $c%" else "CPU --") }
        if (on("tmp")) { val t = st.temp(); p.add(if (cfg.optInt("f") == 1) "${(t * 1.8 + 32).roundToInt()}°F" else "${t.roundToInt()}°C") }
        if (on("net")) { val k = st.netKB(); p.add(if (k >= 1000) "${f(k / 1000)} MB/S" else "${f(k)} KB/S") }
        if (on("bat")) p.add("${st.level()}%")
        if (on("tm")) p.add(String.format(Locale("id", "ID"), "%.1fh", (System.currentTimeMillis() - t0) / 3600000.0))
        return p.joinToString("   |   ")
    }

    private val tick = object : Runnable {
        override fun run() {
            val vis = if (Overlay.appVisible) View.GONE else View.VISIBLE  // sembunyi saat PoulXTools sedang dibuka
            hud?.let { it.visibility = vis; if (vis == View.VISIBLE) it.text = text() }
            xh?.visibility = vis
            h.postDelayed(this, cfg.optLong("iv", 1000))
        }
    }

    override fun onStartCommand(i: Intent?, fl: Int, id: Int): Int {
        cfg = JSONObject(getSharedPreferences("px", 0).getString("cfg", "{}")!!)
        rebuild(); policy()
        h.removeCallbacks(tick); h.post(tick)
        return START_STICKY
    }

    override fun onDestroy() {
        h.removeCallbacks(tick)
        hud?.let { wm.removeView(it) }; xh?.let { wm.removeView(it) }
        cfg = JSONObject(); policy()
        super.onDestroy()
    }
}
