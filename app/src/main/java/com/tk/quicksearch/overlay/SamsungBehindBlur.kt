package com.tk.quicksearch.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.Build
import android.util.Log
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * Isolated helper for Samsung One UI real-time window blur via SemBlurInfo.
 * Kept in a separate file to minimize rebase conflicts with upstream OverlayBehindBlur.kt.
 */
internal object SamsungBehindBlur {
    private const val BLUR_ANIM_DURATION_MS = 1000L
    private var blurAnimator: ValueAnimator? = null
    private var currentRadiusPx = 0

    val isSamsung: Boolean
        get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    fun isSupported(): Boolean {
        if (!isSamsung || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return try {
            Class.forName("android.view.SemBlurInfo")
            Class.forName("android.view.SemBlurInfo\$Builder")
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Smoothly animates the Samsung window blur in or out. */
    fun apply(decorView: View, targetRadiusPx: Int, enable: Boolean): Boolean {
        if (!isSupported()) return false

        // Animate down to 1px instead of 0/null to avoid Samsung One UI's black flash on teardown.
        val finalRadius = if (enable) targetRadiusPx else 1
        blurAnimator?.cancel()

        if (currentRadiusPx == finalRadius) {
            return applyImmediate(decorView, finalRadius, enable)
        }

        val startRadius = currentRadiusPx
        blurAnimator = ValueAnimator.ofInt(startRadius, finalRadius).apply {
            duration = BLUR_ANIM_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val radius = animator.animatedValue as Int
                currentRadiusPx = radius
                applyImmediate(decorView, radius, true)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!enable) {
                        currentRadiusPx = 0
                    }
                }
            })
            start()
        }
        return enable && finalRadius > 0
    }

    fun cancelAnimation() {
        blurAnimator?.cancel()
        blurAnimator = null
    }

    private fun applyImmediate(decorView: View, radiusPx: Int, enable: Boolean): Boolean {
        return try {
            val semBlurInfoClass = Class.forName("android.view.SemBlurInfo")
            val builderClass = Class.forName("android.view.SemBlurInfo\$Builder")

            val blurInfo = if (enable) {
                val safeRadius = radiusPx.coerceAtLeast(1)
                val builder = builderClass.getConstructor(Int::class.javaPrimitiveType).newInstance(0)
                try {
                    builderClass.getMethod("setRadius", Int::class.javaPrimitiveType)
                        .invoke(builder, safeRadius)
                } catch (_: NoSuchMethodException) {
                    builderClass.getMethod("setBitmapBlurRadius", Int::class.javaPrimitiveType)
                        .invoke(builder, safeRadius)
                }
                builderClass.getMethod("build").invoke(builder)
            } else {
                null
            }

            View::class.java.getMethod("semSetBlurInfo", semBlurInfoClass)
                .invoke(decorView, blurInfo)
            enable && radiusPx > 0
        } catch (e: Exception) {
            Log.w("SamsungBehindBlur", "SemBlurInfo failed", e)
            false
        }
    }
}
