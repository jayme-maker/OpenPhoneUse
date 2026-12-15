package com.phoneuse.service

import android.graphics.Rect

/** Implemented by the overlay manager so gestures and screenshots are not blocked or polluted by it. */
interface OverlayHooks {
    suspend fun <T> passThrough(starts: List<Pair<Int, Int>>, block: suspend () -> T): T
    suspend fun <T> hiddenForCapture(block: suspend () -> T): T

    /** The bubble's on-screen rect, or null when it is not drawn (erased from fallback shots instead of hidden). */
    suspend fun miniScreenBounds(): Rect? = null

    /** Takes input focus away from the dock so keys and the IME go to the app underneath. */
    suspend fun releaseInputFocus()

    /** Shows where the agent touches: a ripple at ([x], [y]), a trail to ([x2], [y2]) for a swipe. Visual only. */
    fun showTouch(x: Int, y: Int, x2: Int? = null, y2: Int? = null, long: Boolean = false) = Unit
}
