package com.orbit.app.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orbit.app.core.designsystem.motion.LocalOrbitMotion
import com.orbit.app.core.designsystem.motion.OrbitMotionTokens
import com.orbit.app.core.designsystem.motion.rememberOrbitInfiniteTransition
import com.orbit.app.core.domain.model.AgentState
import kotlin.math.cos
import kotlin.math.sin

/**
 * AgentOrb - High-Impact Interactive 3D Metallic Planet Sphere.
 * Rendered with multi-color gradient shading, specular glints, dual rotating 3D orbital rings,
 * and orbiting satellite glow particles.
 */
@Composable
fun AgentOrb(
    state: AgentState,
    modifier: Modifier = Modifier,
    amplitude: Float = 0f,
    size: Dp = 180.dp,
    contentDescriptionText: String? = "Agent Orb"
) {
    val reducedMotion = LocalOrbitMotion.current.reducedMotion

    // Target multi-color gradient shifts based on state
    val targetColor1 = when (state) {
        is AgentState.Idle -> Color(0xFFFF5500)
        is AgentState.Listening -> Color(0xFFFF8800)
        is AgentState.Thinking -> Color(0xFFFFCC00)
        is AgentState.Acting -> Color(0xFFFF3366)
        is AgentState.Error -> Color(0xFFEF4444)
    }

    val targetColor2 = when (state) {
        is AgentState.Idle -> Color(0xFFFF2266)
        is AgentState.Listening -> Color(0xFFFF5500)
        is AgentState.Thinking -> Color(0xFFFF8800)
        is AgentState.Acting -> Color(0xFFFF22BB)
        is AgentState.Error -> Color(0xFF990022)
    }

    val color1 by animateColorAsState(targetValue = targetColor1, animationSpec = OrbitMotionTokens.gentle(), label = "color1")
    val color2 by animateColorAsState(targetValue = targetColor2, animationSpec = OrbitMotionTokens.gentle(), label = "color2")

    val infiniteTransition = rememberOrbitInfiniteTransition("AgentOrbAnimation")

    val orbitAngle1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(if (reducedMotion) 0 else 4000, easing = OrbitMotionTokens.EasingLinear),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        ),
        label = "orbitAngle1"
    )

    val orbitAngle2 by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(if (reducedMotion) 0 else 6000, easing = OrbitMotionTokens.EasingLinear),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        ),
        label = "orbitAngle2"
    )

    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (reducedMotion) 1f else 1.09f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(OrbitMotionTokens.DurationSlow, easing = OrbitMotionTokens.EasingStandard),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val currentAmplitudeScale by animateFloatAsState(
        targetValue = 1.0f + (amplitude.coerceIn(0f, 1f) * 0.35f),
        animationSpec = OrbitMotionTokens.snappy(),
        label = "amplitudeScale"
    )

    Box(
        modifier = modifier
            .size(size)
            .semantics { contentDescriptionText?.let { contentDescription = it } },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = (this.size.width / 2f) * 0.46f
            val activeRadius = baseRadius * pulseScale * currentAmplitudeScale

            // 1. Multi-Color Radial Ambient Aura Glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color1.copy(alpha = 0.45f), color2.copy(alpha = 0.2f), Color.Transparent),
                    center = center,
                    radius = activeRadius * 1.8f
                ),
                radius = activeRadius * 1.8f,
                center = center
            )

            // 2. Dual Rotating 3D Orbital Rings
            rotate(degrees = orbitAngle1, pivot = center) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(color1, Color(0xFF00E5FF), color2, Color.Transparent, color1)
                    ),
                    startAngle = 0f,
                    sweepAngle = 260f,
                    useCenter = false,
                    topLeft = Offset(center.x - activeRadius * 1.35f, center.y - activeRadius * 0.75f),
                    size = Size(activeRadius * 2.7f, activeRadius * 1.5f),
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }

            rotate(degrees = orbitAngle2, pivot = center) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(color2, Color(0xFFFFDD66), color1, Color.Transparent, color2)
                    ),
                    startAngle = 180f,
                    sweepAngle = 220f,
                    useCenter = false,
                    topLeft = Offset(center.x - activeRadius * 0.75f, center.y - activeRadius * 1.35f),
                    size = Size(activeRadius * 1.5f, activeRadius * 2.7f),
                    style = Stroke(width = 2.0.dp.toPx())
                )
            }

            // 3. 3D Spherical Metallic Body with Multi-Color Shading
            val lightSourceOffset = Offset(center.x - activeRadius * 0.38f, center.y - activeRadius * 0.38f)
            val sphereBrush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFFFFF), // Specular light highlight point
                    Color(0xFFFFEEAA), // Gold secondary highlight
                    color1,            // Flame Amber
                    color2,            // Ruby Magenta
                    Color(0xFF380802), // Shaded shadow core
                    Color(0xFF100200)
                ),
                center = lightSourceOffset,
                radius = activeRadius * 1.4f
            )

            drawCircle(brush = sphereBrush, radius = activeRadius, center = center)

            // 4. Top-Left Specular Surface Glint
            val glintOffset = Offset(center.x - activeRadius * 0.30f, center.y - activeRadius * 0.30f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.85f), Color.Transparent),
                    center = glintOffset,
                    radius = activeRadius * 0.4f
                ),
                radius = activeRadius * 0.4f,
                center = glintOffset
            )

            // 5. Orbiting Satellite Glow Particles
            val rad1 = Math.toRadians(orbitAngle1.toDouble())
            val sat1X = center.x + activeRadius * 1.35f * cos(rad1).toFloat()
            val sat1Y = center.y + activeRadius * 0.75f * sin(rad1).toFloat()

            drawCircle(
                color = Color(0xFFFFEE88),
                radius = 4.dp.toPx(),
                center = Offset(sat1X, sat1Y)
            )

            val rad2 = Math.toRadians((orbitAngle2 + 90).toDouble())
            val sat2X = center.x + activeRadius * 0.75f * cos(rad2).toFloat()
            val sat2Y = center.y + activeRadius * 1.35f * sin(rad2).toFloat()

            drawCircle(
                color = Color(0xFF00E5FF),
                radius = 3.dp.toPx(),
                center = Offset(sat2X, sat2Y)
            )
        }
    }
}
