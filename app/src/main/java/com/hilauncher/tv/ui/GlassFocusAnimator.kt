package com.hilauncher.tv.ui

import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator

object GlassFocusAnimator {

    private val interpolator = DecelerateInterpolator(2.0f)

    fun attach(view: View, focusedScale: Float = 1.06f, focusedElevationDp: Float = 10f) {
        val density = view.resources.displayMetrics.density
        val targetZ = focusedElevationDp * density

        view.setOnFocusChangeListener { v, hasFocus ->
            v.animate().cancel()
            v.animate()
                .scaleX(if (hasFocus) focusedScale else 1f)
                .scaleY(if (hasFocus) focusedScale else 1f)
                .translationZ(if (hasFocus) targetZ else 0f)
                .setDuration(155L)
                .setInterpolator(interpolator)
                .start()
        }
    }

    fun applyRoundedClip(view: View, radiusDp: Float) {
        val radiusPx = radiusDp * view.resources.displayMetrics.density
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        view.clipToOutline = true
    }
}
