package app.materialclock.ui.util

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide cache of polygon feature-mapping [Morph] instances so opening sheets with morphing
 * controls (e.g. Settings palette swatches, ringing knob) never recomputes geometry on frame 0.
 */
private val morphCache = ConcurrentHashMap<Pair<RoundedPolygon, RoundedPolygon>, Morph>()

private fun cachedMorph(from: RoundedPolygon, to: RoundedPolygon): Morph =
    morphCache.computeIfAbsent(from to to) { Morph(from, to) }

/** one frame of a morph; a fresh instance per progress value is what tells Compose the outline changed */
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress, Path())
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }
}

/**
 * Melts [rest] into [pressed] while the button is held. M3's own `shapes` only animates rounded
 * corners, so two different polygons there swap in a single frame.
 */
@Composable
fun pressMorph(rest: RoundedPolygon, pressed: RoundedPolygon, interaction: InteractionSource): Shape {
    val morph = remember(rest, pressed) { cachedMorph(rest, pressed) }
    val isPressed by interaction.collectIsPressedAsState()
    val progress by animateFloatAsState(
        if (isPressed) 1f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pressMorph",
    )
    return remember(morph, progress) { MorphShape(morph, progress) }
}

/** Melts [off] into [on] as [isOn] flips, for a selection that should change shape, not only fill. */
@Composable
fun stateMorph(off: RoundedPolygon, on: RoundedPolygon, isOn: Boolean): Shape {
    val morph = remember(off, on) { cachedMorph(off, on) }
    val progress by animateFloatAsState(
        if (isOn) 1f else 0f,
        MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "stateMorph",
    )
    return remember(morph, progress) { MorphShape(morph, progress) }
}
