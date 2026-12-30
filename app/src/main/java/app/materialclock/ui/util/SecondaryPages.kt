package app.materialclock.ui.util

import android.os.Build
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Exact screen bounds and resting shape of a tapped trigger (alarm tile, `+` FAB, or Settings gear)
 * in root coordinates so a secondary page can unfold smoothly out of that container and return
 * straight back into it on close.
 */
data class TransitionOrigin(
    val bounds: Rect,
    val cornerRadius: Dp = 24.dp,
    val containerColor: Color? = null,
)

/**
 * Clips a full-screen page to a smoothly interpolated rounded rectangle between [originBounds]
 * (with [originCornerPx]) and the full viewport (`0, 0, w, h`, radius `0`), avoiding any text or
 * aspect-ratio distortion during container-transform transitions.
 */
private class MorphRevealShape(
    private val originBounds: Rect,
    private val originCornerPx: Float,
    private val progress: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = progress.coerceIn(0f, 1f)
        val left = lerp(originBounds.left, 0f, p).coerceIn(0f, size.width)
        val top = lerp(originBounds.top, 0f, p).coerceIn(0f, size.height)
        val right = lerp(originBounds.right, size.width, p).coerceIn(left, size.width)
        val bottom = lerp(originBounds.bottom, size.height, p).coerceIn(top, size.height)
        val maxCorner = minOf(right - left, bottom - top) / 2f
        val corner = lerp(originCornerPx.coerceAtMost(maxCorner), 0f, p).coerceAtLeast(0f)
        return Outline.Rounded(
            RoundRect(
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                cornerRadius = CornerRadius(corner, corner),
            )
        )
    }
}

private val PAGE_ENTER_SPRING = spring<Float>(
    dampingRatio = 0.88f,
    stiffness = 430f,
)

private val PAGE_EXIT_SPRING = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 560f,
)

private val PREDICTIVE_CANCEL_SPRING = spring<Float>(
    dampingRatio = 0.78f,
    stiffness = 480f,
)

/**
 * Level-1 ColorOS-grade Material 3 secondary-page host.
 *
 * Keeps [rootContent] mounted underneath at all times (preserving scroll positions and pager state),
 * runs all transforms on the GPU via `graphicsLayer`, morphs the incoming full-screen page smoothly
 * out of [origin] (or pushes horizontally when no origin exists), supports optional subtle blur
 * via [LocalBlur], and tracks Android's Predictive Back gesture 1:1 with the user's finger.
 */
@Composable
fun <T : Any> SecondaryPageHost(
    activeRoute: T?,
    origin: TransitionOrigin?,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    rootContent: @Composable (Modifier) -> Unit,
    pageContent: @Composable (route: T) -> Unit,
) {
    var renderedRoute by remember { mutableStateOf<T?>(activeRoute) }
    var renderedOrigin by remember { mutableStateOf<TransitionOrigin?>(origin) }
    val openProgress = remember { Animatable(if (activeRoute != null) 1f else 0f) }
    val backProgress = remember { Animatable(0f) }
    var backSwipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var hostSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(activeRoute) {
        if (activeRoute != null) {
            renderedRoute = activeRoute
            renderedOrigin = origin
            backProgress.snapTo(0f)
            openProgress.animateTo(1f, PAGE_ENTER_SPRING)
        } else if (renderedRoute != null) {
            coroutineScope {
                launch { backProgress.animateTo(0f, PAGE_EXIT_SPRING) }
                launch { openProgress.animateTo(0f, PAGE_EXIT_SPRING) }
            }
            renderedRoute = null
            renderedOrigin = null
        }
    }

    PredictiveBackHandler(enabled = activeRoute != null) { events ->
        try {
            events.collect { event ->
                backSwipeEdge = event.swipeEdge
                backProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            onDismissRequest()
        } catch (_: CancellationException) {
            backProgress.animateTo(0f, PREDICTIVE_CANCEL_SPRING)
        }
    }

    val blurEnabled = LocalBlur.current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val density = LocalDensity.current
    val p = openProgress.value.coerceIn(0f, 1f)
    val bp = backProgress.value.coerceIn(0f, 1f)
    // Underlying root subtly scales back & un-blurs 1:1 as the user drags Predictive Back.
    val backdropDepth = (p * (1f - bp * 0.72f)).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .onSizeChanged { hostSize = it },
    ) {
        val rootCorner = lerp(0.dp, 28.dp, backdropDepth)
        val rootScale = lerp(1f, 0.935f, backdropDepth)
        val rootBlur = if (blurEnabled) lerp(0.dp, 10.dp, backdropDepth) else 0.dp
        val rootModifier = Modifier
            .fillMaxSize()
            .let { base ->
                if (rootBlur > 0.25.dp) base.blur(rootBlur, BlurredEdgeTreatment.Rectangle) else base
            }
            .graphicsLayer {
                if (backdropDepth > 0.001f) {
                    scaleX = rootScale
                    scaleY = rootScale
                    shape = RoundedCornerShape(rootCorner)
                    clip = true
                }
            }

        rootContent(rootModifier)

        // Smooth tonal depth scrim between root and secondary page.
        if (backdropDepth > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.38f * backdropDepth)),
            )
        }

        val current = renderedRoute
        if (current != null && p > 0.001f) {
            val activeOrigin = renderedOrigin
            val useMorph = activeOrigin != null && hostSize.width > 0 && hostSize.height > 0
            val originCornerPx = with(density) { (activeOrigin?.cornerRadius ?: 24.dp).toPx() }
            val contentRevealAlpha = if (useMorph) ((p - 0.08f) / 0.42f).coerceIn(0f, 1f) else 1f
            val contentScale = if (useMorph) lerp(0.92f, 1f, p) else 1f
            val originOverlayAlpha = if (useMorph) (1f - p * 2.1f).coerceIn(0f, 1f) else 0f

            // Predictive Back shrink-and-peel when dragging from screen edge.
            val backScale = lerp(1f, 0.87f, bp)
            val backCorner = lerp(0.dp, 32.dp, bp)
            val backShiftPx = with(density) { 26.dp.toPx() } * bp *
                (if (backSwipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (useMorph) {
                            shape = if (bp > 0.001f && p > 0.96f) {
                                RoundedCornerShape(backCorner)
                            } else {
                                MorphRevealShape(activeOrigin.bounds, originCornerPx, p)
                            }
                            clip = p < 0.999f || bp > 0.001f
                            if (bp > 0.001f) {
                                scaleX = backScale
                                scaleY = backScale
                                translationX = backShiftPx
                            }
                            alpha = (p * 4f).coerceIn(0f, 1f)
                        } else {
                            // Horizontal ColorOS Parallel Depth Push when opened without an origin rect.
                            val effective = (p * (1f - bp * 0.7f)).coerceIn(0f, 1f)
                            translationX = (1f - effective) * size.width
                            val leadCorner = lerp(32.dp, 0.dp, effective)
                            if (leadCorner > 0.5.dp) {
                                shape = RoundedCornerShape(topStart = leadCorner, bottomStart = leadCorner)
                                clip = true
                            }
                        }
                    }
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (useMorph && p < 0.999f) {
                                val dx = activeOrigin.bounds.center.x - hostSize.width / 2f
                                val dy = activeOrigin.bounds.center.y - hostSize.height / 2f
                                translationX = dx * (1f - p) * 0.14f
                                translationY = dy * (1f - p) * 0.14f
                                scaleX = contentScale
                                scaleY = contentScale
                                alpha = contentRevealAlpha
                            }
                        },
                ) {
                    pageContent(current)
                }

                // Tonal crossfade bridge from the originating tile/FAB color into the page surface.
                val tint = activeOrigin?.containerColor
                if (tint != null && originOverlayAlpha > 0.01f) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(tint.copy(alpha = originOverlayAlpha)),
                    )
                }
            }
        }
    }
}

/**
 * Level-2 ColorOS Parallel Depth Push host (e.g. `Settings → Widgets Studio`).
 *
 * Slides [childContent] in from the right with rounded leading corners settling flat while
 * [parentContent] parallaxes `-18%` left, scales to `0.94`, and softly blurs underneath.
 * Integrates 1:1 with Android's Predictive Back gesture so dragging from the edge smoothly
 * returns to the parent page.
 */
@Composable
fun NestedDepthPushHost(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    parentContent: @Composable (Modifier) -> Unit,
    childContent: @Composable () -> Unit,
) {
    var rendered by remember { mutableStateOf(visible) }
    val pushProgress = remember { Animatable(if (visible) 1f else 0f) }
    val backProgress = remember { Animatable(0f) }

    LaunchedEffect(visible) {
        if (visible) {
            rendered = true
            backProgress.snapTo(0f)
            pushProgress.animateTo(1f, PAGE_ENTER_SPRING)
        } else if (rendered) {
            coroutineScope {
                launch { backProgress.animateTo(0f, PAGE_EXIT_SPRING) }
                launch { pushProgress.animateTo(0f, PAGE_EXIT_SPRING) }
            }
            rendered = false
        }
    }

    PredictiveBackHandler(enabled = visible) { events ->
        try {
            events.collect { event ->
                backProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            onDismissRequest()
        } catch (_: CancellationException) {
            backProgress.animateTo(0f, PREDICTIVE_CANCEL_SPRING)
        }
    }

    val blurEnabled = LocalBlur.current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val effective = (pushProgress.value * (1f - backProgress.value * 0.72f)).coerceIn(0f, 1f)

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val parentScale = lerp(1f, 0.94f, effective)
        val parentCorner = lerp(0.dp, 26.dp, effective)
        val parentBlur = if (blurEnabled) lerp(0.dp, 8.dp, effective) else 0.dp
        val parentModifier = Modifier
            .fillMaxSize()
            .let { base ->
                if (parentBlur > 0.25.dp) base.blur(parentBlur, BlurredEdgeTreatment.Rectangle) else base
            }
            .graphicsLayer {
                if (effective > 0.001f) {
                    translationX = -size.width * 0.18f * effective
                    scaleX = parentScale
                    scaleY = parentScale
                    shape = RoundedCornerShape(parentCorner)
                    clip = true
                }
            }

        parentContent(parentModifier)

        if (effective > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f * effective)),
            )
        }

        if (rendered && effective > 0.001f) {
            val leadCorner = lerp(32.dp, 0.dp, effective)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = size.width * (1f - effective)
                        if (leadCorner > 0.5.dp) {
                            shape = RoundedCornerShape(topStart = leadCorner, bottomStart = leadCorner)
                            clip = true
                        }
                    }
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                childContent()
            }
        }
    }
}

/**
 * Shared pinned Material 3 Expressive top bar for all full-screen secondary pages in Samay.
 */
@Composable
fun SecondaryPageTopBar(
    title: String,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    navIcon: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack,
    navDescription: String = "Back",
    horizontalPadding: Dp = 16.dp,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val haptics = rememberHaptics()
    val press = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = horizontalPadding, end = horizontalPadding, top = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalIconButton(
            onClick = {
                haptics.play(Haptic.Tap)
                onNavigateUp()
            },
            shapes = IconButtonDefaults.shapes(
                shape = CircleShape,
                pressedShape = RoundedCornerShape(14.dp),
            ),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            interactionSource = press,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(navIcon, contentDescription = navDescription)
        }

        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = trailing,
        )
    }
}
