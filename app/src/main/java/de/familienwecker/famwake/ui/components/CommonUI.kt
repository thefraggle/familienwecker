package de.familienwecker.famwake.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Returns true when system-wide animations are disabled (prefers-reduced-motion equivalent on Android).
 */
fun isReducedMotionEnabled(): Boolean = !ValueAnimator.areAnimatorsEnabled()

/**
 * Subtle press-scale feedback without bounce easings, respecting Reduced Motion.
 */
@Composable
fun Modifier.bounceClick(interactionSource: MutableInteractionSource): Modifier {
    if (isReducedMotionEnabled()) return this
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "pressScale"
    )

    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
