package id.poulx.tools

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** Dipanggil dari HTML sebagai window.PoulX.* */
class Bridge(private val a: Activity) {
    private val st = Stats(a)

    @JavascriptInterface fun stats(): String = st.json()

    @JavascriptInterface fun apps(): String {
        val pm = a.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val arr = JSONArray()
        pm.queryIntentActivities(i, 0).map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }.filter { it.packageName != a.packageName }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
            .forEach { ai ->
                @Suppress("DEPRECATION")
                val game = ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                arr.put(JSONObject().put("n", pm.getApplicationLabel(ai).toString()).put("p", ai.packageName)
                    .put("s", "APK " + File(ai.sourceDir).length() / 1048576 + " MB").put("g", game)
                    .put("i", icon(pm.getApplicationIcon(ai))))
            }
        return arr.toString()
    }

    private fun icon(d: Drawable): String {
        val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 64, 64); d.draw(Canvas(b))
        val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
        return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP)
    }

    @JavascriptInterface fun launch(p: String) {
        a.runOnUiThread { a.packageManager.getLaunchIntentForPackage(p)?.let { a.startActivity(it) } }
    }

    @JavascriptInterface fun boostPlay(p: String) {
        Thread {
            killBg()
            try {
                val o = JSONObject(a.getSharedPreferences("px", 0).getString("cfg", "{}")!!)
                if (o.optInt("auto", 1) == 1) { o.put("mon", true); a.runOnUiThread { Overlay.apply(a, o.toString()) } }
            } catch (e: Exception) { }
            launch(p)
        }.start()
    }

    /** Menutup proses latar semua aplikasi non-sistem; mengembalikan RAM yang dibebaskan (MB). */
    private fun killBg(): Long {
        val before = st.availMb()
        val am = a.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        @Suppress("DEPRECATION")
        a.packageManager.getInstalledApplications(0).forEach {
            if (it.packageName != a.packageName && (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0)
                am.killBackgroundProcesses(it.packageName)
        }
        Thread.sleep(600)
        return (st.availMb() - before).coerceAtLeast(0)
    }

    private fun size(f: File): Long = if (f.isDirectory) (f.listFiles()?.sumOf { size(it) } ?: 0L) else f.length()
    private fun clearOwnCache(): Long {
        var n = 0L
        listOfNotNull(a.cacheDir, a.externalCacheDir).forEach { d ->
            d.listFiles()?.forEach { n += size(it); it.deleteRecursively() }
        }
        return n
    }

    @JavascriptInterface fun clean(k: String): String = when (k) {
        "ram", "cool", "net", "power" -> killBg().let { if (it > 0) "$it MB dibebaskan" else "Sudah bersih, tidak ada app latar" }
        "game" -> { killBg(); "App latar ditutup, siap main" }
        "cache" -> "${clearOwnCache() / 1048576} MB cache dibuang. Cache app lain: Setelan HP > Aplikasi"
        "junk" -> {
            clearOwnCache()
            a.runOnUiThread { try { a.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) } catch (e: Exception) { } }
            "Membuka pengaturan penyimpanan HP"
        }
        else -> "Selesai"
    }

    @JavascriptInterface fun stabilize(on: Boolean) {
        Thread { if (on) killBg() }.start()
        val nm = a.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.isNotificationPolicyAccessGranted)
            nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        else if (on) a.runOnUiThread { a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
    }

    @JavascriptInterface fun xmode(on: Boolean) { if (on) Thread { killBg() }.start() }

    @JavascriptInterface fun overlay(json: String) { a.runOnUiThread { Overlay.apply(a, json) } }

    @JavascriptInterface fun openUrl(u: String) {
        a.runOnUiThread { try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) { } }
    }

    @JavascriptInterface fun share(t: String) {
        a.runOnUiThread { a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), null)) }
    }
}
