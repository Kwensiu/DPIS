package com.dpis.runtimeprobe

import android.app.Activity
import android.os.Build
import android.os.Process
import android.view.WindowManager
import org.json.JSONObject

internal object RuntimeSnapshot {
    fun capture(activity: Activity, reason: String, sequence: Long): String {
        val resources = activity.resources
        val configuration = resources.configuration
        val metrics = resources.displayMetrics
        val root = JSONObject()
            .put("schema", 1)
            .put("sequence", sequence)
            .put("reason", reason)
            .put("capturedEpochMs", System.currentTimeMillis())
            .put("capturedElapsedMs", android.os.SystemClock.elapsedRealtime())
            .put("packageName", activity.packageName)
            .put("processName", if (Build.VERSION.SDK_INT >= 28) Process.myProcessName() else "unknown")
            .put("uid", Process.myUid())
            .put("userId", Process.myUid() / 100000)
            .put("sdk", Build.VERSION.SDK_INT)
            .put("configuration", JSONObject()
                .put("screenWidthDp", configuration.screenWidthDp)
                .put("screenHeightDp", configuration.screenHeightDp)
                .put("smallestScreenWidthDp", configuration.smallestScreenWidthDp)
                .put("densityDpi", configuration.densityDpi)
                .put("fontScale", configuration.fontScale.toDouble())
                .put("orientation", configuration.orientation)
                .put("uiMode", configuration.uiMode)
            )
            .put("displayMetrics", JSONObject()
                .put("widthPixels", metrics.widthPixels)
                .put("heightPixels", metrics.heightPixels)
                .put("densityDpi", metrics.densityDpi)
                .put("density", metrics.density.toDouble())
                .put("scaledDensity", metrics.scaledDensity.toDouble())
                .put("xdpi", metrics.xdpi.toDouble())
                .put("ydpi", metrics.ydpi.toDouble())
            )
            .put("windowMetrics", windowMetrics(activity))
        return root.toString()
    }

    private fun windowMetrics(activity: Activity): JSONObject {
        val output = JSONObject()
        if (Build.VERSION.SDK_INT < 30) {
            return output.put("available", false)
        }
        val manager = activity.getSystemService(WindowManager::class.java)
        val current = manager.currentWindowMetrics.bounds
        val maximum = manager.maximumWindowMetrics.bounds
        output.put("available", true)
            .put("current", rect(current.left, current.top, current.right, current.bottom))
            .put("maximum", rect(maximum.left, maximum.top, maximum.right, maximum.bottom))
            .put("rotation", activity.display?.rotation ?: -1)
        return output
    }

    private fun rect(left: Int, top: Int, right: Int, bottom: Int) = JSONObject()
        .put("left", left)
        .put("top", top)
        .put("right", right)
        .put("bottom", bottom)
        .put("width", right - left)
        .put("height", bottom - top)
}
