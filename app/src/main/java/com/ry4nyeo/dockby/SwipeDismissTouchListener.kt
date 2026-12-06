package com.ry4nyeo.dockby

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Lets a card be tapped, or dragged sideways and flung off to clear it.
 * A card that cannot be cleared springs back.
 */
class SwipeDismissTouchListener(
    private val view: View,
    private val canDismiss: Boolean,
    private val onClick: () -> Unit,
    private val onDismiss: () -> Unit
) : View.OnTouchListener {

    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var cancelled = false
    private var done = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, event: MotionEvent): Boolean {
        if (done) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                cancelled = false
                view.isPressed = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (cancelled) return true
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging) {
                    if (abs(dy) > slop && abs(dy) > abs(dx)) {
                        // A vertical move belongs to the list.
                        cancelled = true
                        view.isPressed = false
                        return false
                    }
                    if (abs(dx) > slop && abs(dx) > abs(dy)) {
                        dragging = true
                        view.isPressed = false
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                if (dragging) {
                    // Cards that cannot be cleared only move a little.
                    val shift = if (canDismiss) dx else dx * 0.2f
                    view.translationX = shift
                    val width = view.width.coerceAtLeast(1)
                    view.alpha = (1f - abs(shift) / width).coerceIn(0.25f, 1f)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                view.isPressed = false
                view.parent?.requestDisallowInterceptTouchEvent(false)
                if (cancelled) return true
                if (!dragging) {
                    onClick()
                    return true
                }
                val dx = event.rawX - downX
                val width = view.width.coerceAtLeast(1)
                if (canDismiss && abs(dx) > width * 0.35f) {
                    done = true
                    val target = if (dx > 0) width.toFloat() else -width.toFloat()
                    view.animate().translationX(target).alpha(0f).setDuration(160).withEndAction {
                        onDismiss()
                    }.start()
                } else {
                    springBack()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                view.parent?.requestDisallowInterceptTouchEvent(false)
                if (dragging) springBack()
                return true
            }
        }
        return false
    }

    private fun springBack() {
        view.animate().translationX(0f).alpha(1f).setDuration(160).start()
    }
}
