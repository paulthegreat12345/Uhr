package de.watchmouse.airmouse

enum class WristSide { LEFT, RIGHT }

enum class GestureAction {
    LEFT_CLICK,
    RIGHT_CLICK,
    DRAG_TOGGLE,
    BACK_BUTTON,
    SCROLL_MODE,
    RECENTER
}

/**
 * Vorkonfigurierte Parameter aus Watch7 AirMouse Studio.
 * Optimiert für Samsung Galaxy Watch 7 (Wear OS 5/6) -> Samsung Galaxy S25 (One UI 7/8).
 */
data class MouseConfig(
    val deviceName: String = "Watch7 AirMouse",
    val wristSide: WristSide = WristSide.LEFT,
    val sensitivity: Float = 1.80f,
    val acceleration: Float = 1.45f,
    val deadzoneRadSec: Float = 0.060f,
    val smoothingAlpha: Float = 0.42f,
    val pinchThresholdG: Float = 0.72f,
    val doublePinchWindowMs: Long = 360L,
    val holdDragDelayMs: Long = 420L,
    val hapticFeedback: Boolean = true,
    val invertVertical: Boolean = false,
    val scrollSpeed: Int = 3,
    val singlePinchAction: GestureAction = GestureAction.LEFT_CLICK,
    val doublePinchAction: GestureAction = GestureAction.RIGHT_CLICK,
    val holdPinchAction: GestureAction = GestureAction.DRAG_TOGGLE
)
