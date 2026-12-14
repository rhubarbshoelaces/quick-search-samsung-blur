package com.tk.quicksearch.overlay

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import java.util.function.Consumer

/** Blur applied to the app behind the overlay, in dp. */
private const val BEHIND_BLUR_RADIUS_DP = 28 // bumped from 12; Samsung blur looks best around 25-40dp

internal class OverlayBehindBlur(private val activity: Activity) {
    private val active = mutableStateOf(false)
    val isActive: State<Boolean> get() = active

    private var requested = false
    private var usingSamsungBlur = false
    private var listener: Consumer<Boolean>? = null

    /** Turns the blur on or off for this window; call again whenever the overlay's mode changes. */
    fun setRequested(requested: Boolean) {
        this.requested = requested
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return

        val window = activity.window
        val radiusPx = (BEHIND_BLUR_RADIUS_DP * activity.resources.displayMetrics.density).toInt()
        val systemAllowsAospBlur = activity.windowManager.isCrossWindowBlurEnabled

        if (systemAllowsAospBlur) {
            usingSamsungBlur = false
            window.attributes = window.attributes.apply {
                blurBehindRadius = if (requested) radiusPx else 0
            }
            if (requested) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
            updateActive(true)
        } else {
            // Clear AOSP flags so they don't conflict with One UI's compositor
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            usingSamsungBlur = applySamsungBlur(window.decorView, radiusPx, requested)
            updateActive(usingSamsungBlur)
        }
    }

    private fun applySamsungBlur(decorView: View, radiusPx: Int, enable: Boolean): Boolean {
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return false
        return try {
            val semBlurInfoClass = Class.forName("android.view.SemBlurInfo")
            val builderClass = Class.forName("android.view.SemBlurInfo\$Builder")

            val blurInfo = if (enable) {
                // 0 = BLUR_MODE_WINDOW (blurs real-time content behind the window)
                val builder = builderClass.getConstructor(Int::class.javaPrimitiveType).newInstance(0)
                try {
                    builderClass.getMethod("setRadius", Int::class.javaPrimitiveType)
                        .invoke(builder, radiusPx)
                } catch (e: NoSuchMethodException) {
                    builderClass.getMethod("setBitmapBlurRadius", Int::class.javaPrimitiveType)
                        .invoke(builder, radiusPx)
                }
                builderClass.getMethod("build").invoke(builder)
            } else {
                null
            }

            val semSetBlurInfo = View::class.java.getMethod("semSetBlurInfo", semBlurInfoClass)
            semSetBlurInfo.invoke(decorView, blurInfo)
            enable
        } catch (e: Exception) {
            Log.w("OverlayBehindBlur", "Samsung SemBlurInfo failed", e)
            false
        }
    }

    fun register() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || listener != null) return
        registerListener()
    }

    fun unregister() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        listener?.let { activity.windowManager.removeCrossWindowBlurEnabledListener(it) }
        listener = null
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerListener() {
        val newListener = Consumer<Boolean> { systemAllowsBlur ->
            if (!usingSamsungBlur) {
                updateActive(systemAllowsBlur)
            }
        }
        listener = newListener
        activity.windowManager.addCrossWindowBlurEnabledListener(activity.mainExecutor, newListener)
    }

    private fun updateActive(systemAllowsBlur: Boolean) {
        active.value = requested && systemAllowsBlur
    }
}
