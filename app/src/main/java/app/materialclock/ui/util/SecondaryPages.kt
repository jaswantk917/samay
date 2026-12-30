package app.materialclock.ui.util

import android.os.Build
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlin.coroutines.cancellation.CancellationException

/**
 * Exact screen bounds and resting shape of a tapped trigger (alarm tile, `+` FAB, or Settings gear)
 * in root coordinates so a secondary page can physically lift off that surface, expand smoothly
 * into full screen, and collapse seamlessly back into its slot on close.
 */
data class TransitionOrigin(
    val bounds: Rect,
    val cornerRadius: Dp = 24.dp,
    val containerColor: Color? = null,
    val icon: ImageVector? = null,
    val iconTint: Color? = null,
    val iconSize: Dp = 24.dp,
)

/**
 * Clips a full-viewport layer to an exact rounded rectangle [rect] with corner radius [cornerPx].
 * Combined with uniform top-left content scaling inside [rect], this produces a distortion-free
 * container transform at locked 120 Hz with zero layout passes per frame.
 */
private class FloatingRectShape(
    private val rect: Rect,
    private val cornerPx: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val left = rect.left.coerceIn(0f, size.width)
        val top = rect.top.coerceIn(0f, size.height)
        val right = rect.right.coerceIn(left, size.width)
        val bottom = rect.bottom.coerceIn(top, size.height)
        val maxR = minOf(right - left, bottom - top) / 2f
        val r = cornerPx.coerceIn(0f, maxR)
        return Outline.Rounded(
            RoundRect(
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                cornerRadius = CornerRadius(r, r),
            )
        )
    }
}

private fun lerpRect(start: Rect, stop: Rect, fraction: Float): Rect = Rect(
    left = lerp(start.left, stop.left, fraction),
    top = lerp(start.top, stop.top, fraction),
    right = lerp(start.right, stop.right, fraction),
    bottom = lerp(start.bottom, stop.bottom, fraction),
)

/**
 * Plush ColorOS-inspired spatial springs:
 * - Enter: unmistakable smooth deceleration tail (~380 ms) with gentle settle.
 * - Exit: crisp, decisive return (~280 ms) straight back into the originating tile/button.
 */
private val PAGE_ENTER_SPRING = spring<Float>(
    dampingRatio = 0.86f,
    stiffness = 285f,
)

private val PAGE_EXIT_SPRING = spring<Float>(
    dampingRatio = 0.90f,
    stiffness = 380f,
)

private val PREDICTIVE_CANCEL_SPRING = spring<Float>(
    dampingRatio = 0.78f,
    stiffness = 440f,
)

/**
 * Computes the floating rounded-card bounds during a 1:1 Predictive Back drag so the entire page
 * shrinks uniformly with zero edge cropping.
 */
private fun predictiveCardRect(
    hostW: Float,
    hostH: Float,
    backProgress: Float,
    swipeEdge: Int,
    maxShiftPx: Float,
): Rect {
    val scale = lerp(1f, 0.84f, backProgress)
    val cardW = hostW * scale
    val cardH = hostH * scale
    val shiftX = maxShiftPx * backProgress * (if (swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f)
    val left = (hostW - cardW) / 2f + shiftX
    val top = (hostH - cardH) / 2f
    return Rect(left, top, left + cardW, top + cardH)
}

/**
 * Level-1 ColorOS-grade Material 3 Expressive secondary-page host.
 *
 * Key properties that make the motion physically convincing:
 * 1. **Zero first-frame hitch**: mounts the incoming page at `p = 0f` and waits one Choreographer
 *    frame (`withFrameNanos`) for initial composition/font measurement before starting the spring.
 * 2. **True aspect-preserving container transform**: interpolates the container bounds from
 *    [origin] to full screen while uniformly scaling inner content (`scale = curRect.width / hostW`)
 *    anchored to `(curRect.left, curRect.top)` — works identically for top, middle, or bottom tiles
 *    with zero cropping and zero squished text.
 * 3. **Continuous Predictive Back handoff**: dragging from either screen edge shrinks the whole
 *    page into a floating rounded card; committing back smoothly folds *that exact floating rect*
 *    straight back into [origin] with zero visual snap.
 * 4. **AMOLED-visible silhouette**: adds a subtle tonal surface & hairline border while airborne
 *    so the morphing rounded card reads clearly even over pure `#000000` AMOLED black.
 */
@Composable
fun <T : Any> SecondaryPageHost(
    activeRoute: T?,
    origin: TransitionOrigin?,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    rootContent: @Composable (modifier: Modifier, airborneRoute: T?) -> Unit,
    pageContent: @Composable (route: T) -> Unit,
) {
    var renderedRoute by remember { mutableStateOf<T?>(activeRoute) }
    var renderedOrigin by remember { mutableStateOf<TransitionOrigin?>(origin) }
    val openProgress = remember { Animatable(if (activeRoute != null) 1f else 0f) }
    val backProgress = remember { Animatable(0f) }
    var backSwipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var hostSize by remember { mutableStateOf(IntSize.Zero) }

    // Captured when Predictive Back commits so the return morph starts from the exact floating
    // card rect where the user released their finger (C0 continuity, zero snap).
    var closeStartRect by remember { mutableStateOf<Rect?>(null) }
    var closeStartCornerPx by remember { mutableStateOf<Float?>(null) }

    val density = LocalDensity.current

    LaunchedEffect(activeRoute) {
        if (activeRoute != null) {
            val freshLaunch = renderedRoute == null || openProgress.value < 0.05f
            renderedRoute = activeRoute
            renderedOrigin = origin
            closeStartRect = null
            closeStartCornerPx = null
            backProgress.snapTo(0f)
            if (freshLaunch) {
                openProgress.snapTo(0f)
                // Let initial composition finish cleanly on frame 0 so the spring starts at 120 Hz.
                withFrameNanos { }
            }
            openProgress.animateTo(1f, PAGE_ENTER_SPRING)
        } else if (renderedRoute != null) {
            openProgress.animateTo(0f, PAGE_EXIT_SPRING)
            backProgress.snapTo(0f)
            closeStartRect = null
            closeStartCornerPx = null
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
            // Freeze the current floating card geometry so closing folds smoothly from this exact rect.
            val bpNow = backProgress.value.coerceIn(0f, 1f)
            if (bpNow > 0.01f && hostSize.width > 0 && hostSize.height > 0) {
                val maxShiftPx = with(density) { 22.dp.toPx() }
                closeStartRect = predictiveCardRect(
                    hostW = hostSize.width.toFloat(),
                    hostH = hostSize.height.toFloat(),
                    backProgress = bpNow,
                    swipeEdge = backSwipeEdge,
                    maxShiftPx = maxShiftPx,
                )
                closeStartCornerPx = with(density) { lerp(0.dp, 32.dp, bpNow).toPx() }
                backProgress.snapTo(0f)
            }
            onDismissRequest()
        } catch (_: CancellationException) {
            backProgress.animateTo(0f, PREDICTIVE_CANCEL_SPRING)
        }
    }

    val blurEnabled = LocalBlur.current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val p = openProgress.value.coerceIn(0f, 1f)
    val bp = backProgress.value.coerceIn(0f, 1f)
    val backdropDepth = (p * (1f - bp * 0.65f)).coerceIn(0f, 1f)
    val airborneRoute = renderedRoute?.takeIf { p > 0.001f }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .onSizeChanged { hostSize = it },
    ) {
        val rootCorner = lerp(0.dp, 28.dp, backdropDepth)
        val rootScale = lerp(1f, 0.93f, backdropDepth)
        val rootBlur = if (blurEnabled) lerp(0.dp, 12.dp, backdropDepth) else 0.dp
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

        rootContent(rootModifier, airborneRoute)

        if (backdropDepth > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.44f * backdropDepth)),
            )
        }

        val current = renderedRoute
        if (current != null && hostSize.width > 0 && hostSize.height > 0) {
            val hostW = hostSize.width.toFloat()
            val hostH = hostSize.height.toFloat()
            val fullRect = Rect(0f, 0f, hostW, hostH)
            val activeOrigin = renderedOrigin
            val useMorph = activeOrigin != null
            val originCornerPx = with(density) { (activeOrigin?.cornerRadius ?: 24.dp).toPx() }
            val maxShiftPx = with(density) { 22.dp.toPx() }
            val outlineColor = MaterialTheme.colorScheme.outlineVariant
            val surfaceColor = MaterialTheme.colorScheme.surface
            val airborneFill = MaterialTheme.colorScheme.surfaceContainerLow

            if (useMorph) {
                val endRect = closeStartRect ?: fullRect
                val endCornerPx = closeStartCornerPx ?: 0f

                val curRect: Rect
                val curCornerPx: Float
                if (bp > 0.001f) {
                    curRect = predictiveCardRect(hostW, hostH, bp, backSwipeEdge, maxShiftPx)
                    curCornerPx = with(density) { lerp(0.dp, 32.dp, bp).toPx() }
                } else {
                    curRect = lerpRect(activeOrigin.bounds, endRect, p)
                    curCornerPx = lerp(originCornerPx, endCornerPx, p)
                }

                // Uniform scale derived from container width: zero horizontal clipping, zero aspect distortion.
                val contentScale = (curRect.width / hostW).coerceIn(0.32f, 1f)
                // Strict two-stage absorption: page dissolves completely by p=0.24, container settles
                // into 100% solid button fill by p=0.14, and ONLY in the final 0.14 -> 0.0 touchdown
                // does the origin icon (Settings gear / + FAB) bloom back in before handing off.
                val contentAlpha = ((p - 0.24f) / 0.34f).coerceIn(0f, 1f)
                val originTintAlpha = (1f - ((p - 0.14f) / 0.34f)).coerceIn(0f, 1f)
                val iconPhase = (1f - p / 0.14f).coerceIn(0f, 1f)
                val isAirborne = p < 0.995f || bp > 0.001f
                // Subtle surface lift & hairline rim mid-flight (tapered smoothly to 0 at both
                // p=1 and p=0 so AMOLED cards read crisply in motion with zero touchdown snap).
                val rimEnvelope = ((1f - p) * 2.4f).coerceIn(0f, 1f) * (p / 0.16f).coerceIn(0f, 1f)
                val rimAlpha = if (!isAirborne) 0f else maxOf(rimEnvelope * 0.42f, bp * 0.36f)
                val containerAlpha = if (p <= 0.001f) 0f else 1f

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = containerAlpha
                            if (isAirborne) {
                                shape = FloatingRectShape(curRect, curCornerPx)
                                clip = true
                            }
                        }
                        .background(if (isAirborne && surfaceColor == Color.Black) airborneFill else surfaceColor)
                        .pointerInput(Unit) { detectTapGestures {} }
                        .drawWithContent {
                            drawContent()
                            if (rimAlpha > 0.01f) {
                                val strokePx = 1.dp.toPx()
                                val maxR = minOf(curRect.width, curRect.height) / 2f
                                val r = curCornerPx.coerceIn(0f, maxR)
                                drawRoundRect(
                                    color = outlineColor.copy(alpha = rimAlpha),
                                    topLeft = Offset(curRect.left + strokePx / 2f, curRect.top + strokePx / 2f),
                                    size = Size(
                                        (curRect.width - strokePx).coerceAtLeast(0f),
                                        (curRect.height - strokePx).coerceAtLeast(0f),
                                    ),
                                    cornerRadius = CornerRadius(r, r),
                                    style = Stroke(width = strokePx),
                                )
                            }
                        },
                ) {
                    // Page content rides locked to the container's top-left at uniform aspect ratio.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                translationX = curRect.left
                                translationY = curRect.top
                                scaleX = contentScale
                                scaleY = contentScale
                                alpha = contentAlpha
                            },
                    ) {
                        pageContent(current)
                    }

                    // Smooth tonal bridge from the tapped tile/FAB/gear color into the page surface.
                    val tint = activeOrigin.containerColor
                    if (tint != null && originTintAlpha > 0.01f) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(tint.copy(alpha = originTintAlpha)),
                        )
                    }

                    // Origin icon (Settings gear / + FAB): dissolves out on lift and re-emerges ONLY
                    // after the page has fully absorbed back down into the compact button container.
                    val originIcon = activeOrigin.icon
                    if (originIcon != null && iconPhase > 0.01f) {
                        val iconSizePx = with(density) { activeOrigin.iconSize.toPx() }
                        val iconScale = lerp(0.62f, 1f, iconPhase)
                        Icon(
                            imageVector = originIcon,
                            contentDescription = null,
                            tint = activeOrigin.iconTint ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(activeOrigin.iconSize)
                                .graphicsLayer {
                                    translationX = curRect.center.x - iconSizePx / 2f
                                    translationY = curRect.center.y - iconSizePx / 2f
                                    scaleX = iconScale
                                    scaleY = iconScale
                                    alpha = iconPhase
                                },
                        )
                    }
                }
            } else {
                // Horizontal ColorOS Parallel Depth Push when opened without an origin rect.
                val effective = (p * (1f - bp * 0.72f)).coerceIn(0f, 1f)
                val leadCorner = lerp(32.dp, 0.dp, effective)
                if (effective > 0.001f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = (1f - effective) * hostW
                                if (leadCorner > 0.5.dp) {
                                    shape = RoundedCornerShape(topStart = leadCorner, bottomStart = leadCorner)
                                    clip = true
                                }
                            }
                            .background(surfaceColor)
                            .pointerInput(Unit) { detectTapGestures {} },
                    ) {
                        pageContent(current)
                    }
                }
            }
        }
    }
}

/**
 * Level-2 ColorOS Parallel Depth Push host (e.g. `Settings → Widgets Studio`).
 *
 * Pre-composes on frame 0 (`withFrameNanos`) for zero launch hitch, then slides [childContent] in
 * from the right with rounded leading corners settling flat while [parentContent] parallaxes `-18%`
 * left, scales to `0.94`, and softly blurs underneath. Supports 1:1 Predictive Back.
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
            val fresh = !rendered || pushProgress.value < 0.05f
            rendered = true
            backProgress.snapTo(0f)
            if (fresh) {
                pushProgress.snapTo(0f)
                withFrameNanos { }
            }
            pushProgress.animateTo(1f, PAGE_ENTER_SPRING)
        } else if (rendered) {
            val startP = (pushProgress.value * (1f - backProgress.value * 0.72f)).coerceIn(0f, 1f)
            backProgress.snapTo(0f)
            pushProgress.snapTo(startP)
            pushProgress.animateTo(0f, PAGE_EXIT_SPRING)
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
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val parentScale = lerp(1f, 0.94f, effective)
        val parentCorner = lerp(0.dp, 26.dp, effective)
        val parentBlur = if (blurEnabled) lerp(0.dp, 10.dp, effective) else 0.dp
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
                    .background(Color.Black.copy(alpha = 0.36f * effective)),
            )
        }

        if (rendered) {
            val leadCorner = lerp(32.dp, 0.dp, effective)
            val rimAlpha = ((1f - effective) * 1.4f).coerceIn(0f, 0.35f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = size.width * (1f - effective)
                        alpha = if (effective <= 0.001f) 0f else 1f
                        if (leadCorner > 0.5.dp) {
                            shape = RoundedCornerShape(topStart = leadCorner, bottomStart = leadCorner)
                            clip = true
                        }
                    }
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(Unit) { detectTapGestures {} }
                    .drawWithContent {
                        drawContent()
                        if (rimAlpha > 0.01f) {
                            val strokePx = 1.dp.toPx()
                            drawLine(
                                color = outlineColor.copy(alpha = rimAlpha),
                                start = Offset(strokePx / 2f, 0f),
                                end = Offset(strokePx / 2f, size.height),
                                strokeWidth = strokePx,
                            )
                        }
                    },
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
