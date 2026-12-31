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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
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
import androidx.compose.ui.util.lerp
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.pow
import kotlin.math.roundToInt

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
 * Value-typed rounded-rect clip shape applied inside `graphicsLayer { ... }` so RenderNode
 * outlines update directly during the draw phase with zero composition or layout passes.
 */
private data class FloatingRectShape(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerPx: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val l = left.coerceIn(0f, size.width)
        val t = top.coerceIn(0f, size.height)
        val r = right.coerceIn(l, size.width)
        val b = bottom.coerceIn(t, size.height)
        val maxR = minOf(r - l, b - t) / 2f
        val cr = cornerPx.coerceIn(0f, maxR)
        return Outline.Rounded(
            RoundRect(
                left = l,
                top = t,
                right = r,
                bottom = b,
                cornerRadius = CornerRadius(cr, cr),
            )
        )
    }
}

/**
 * Aspect-balanced container interpolation: compact square icon buttons (Settings gear / `+` FAB)
 * expand width slightly ahead of height so the silhouette morphs cleanly from circle -> squircle
 * -> rounded card -> full screen without ever stretching into a tall thin vertical strip.
 */
private fun computeMorphRect(
    origin: TransitionOrigin,
    endRect: Rect,
    p: Float,
): Rect {
    val clamped = p.coerceIn(0f, 1f)
    if (clamped <= 0f) return origin.bounds
    if (clamped >= 1f) return endRect
    val isIconTrigger = origin.icon != null
    val pW = clamped.pow(if (isIconTrigger) 0.80f else 0.92f)
    val pH = clamped.pow(if (isIconTrigger) 1.24f else 1.06f)
    return Rect(
        left = lerp(origin.bounds.left, endRect.left, pW),
        top = lerp(origin.bounds.top, endRect.top, pH),
        right = lerp(origin.bounds.right, endRect.right, pW),
        bottom = lerp(origin.bounds.bottom, endRect.bottom, pH),
    )
}

/**
 * ColorOS-inspired spatial springs with tight `visibilityThreshold = 0.002f` so springs settle
 * cleanly onto the resting button without a sluggish asymptotic hang.
 */
private val PAGE_ENTER_SPRING = spring<Float>(
    dampingRatio = 0.88f,
    stiffness = 360f,
    visibilityThreshold = 0.002f,
)

private val PAGE_EXIT_SPRING = spring<Float>(
    dampingRatio = 0.92f,
    stiffness = 460f,
    visibilityThreshold = 0.002f,
)

private val PREDICTIVE_CANCEL_SPRING = spring<Float>(
    dampingRatio = 0.80f,
    stiffness = 480f,
    visibilityThreshold = 0.002f,
)

/**
 * Pre-allocated 7-step `BlurEffect` LUT assigned inside `graphicsLayer { renderEffect = ... }`:
 * eliminates per-frame `RenderEffect` allocations and modifier-chain attach/detach hitches at 120 Hz.
 */
@Composable
private fun rememberBlurBuckets(enabled: Boolean, maxRadius: Dp): List<RenderEffect?>? {
    val density = LocalDensity.current
    return remember(enabled, maxRadius, density) {
        if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            null
        } else {
            val maxPx = with(density) { maxRadius.toPx() }
            List(7) { i ->
                if (i == 0) {
                    null
                } else {
                    val r = (maxPx * i / 6f).coerceAtLeast(1f)
                    BlurEffect(r, r, TileMode.Clamp)
                }
            }
        }
    }
}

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
 * Built for locked 120 Hz smoothness:
 * 1. **Zero per-frame recomposition**: `openProgress` and `backProgress` are never read during
 *    composition — all transforms, clips, scrims, tint bridges, and icon handoffs execute strictly
 *    in RenderNode `graphicsLayer` / `drawWithContent` phases.
 * 2. **Zero-allocation cached backdrop blur**: uses a pre-built 7-step `BlurEffect` LUT inside
 *    `graphicsLayer` and releases it (`null`) whenever the secondary page rests opaque full-screen.
 * 3. **Aspect-balanced container morph + two-stage icon absorption**: square triggers bloom into
 *    plush cards (never tall skinny strips), and on return the page absorbs fully into solid button
 *    tint before the Settings gear / `+` glyph smoothly blooms back in.
 * 4. **100% interruptible & C0-continuous Predictive Back**: touches pass straight through a
 *    closing page so rapid re-taps reverse cleanly mid-flight, and `backProgress` always resets
 *    unconditionally on commit.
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

    // Captured when Predictive Back commits so closing folds smoothly from that exact floating card.
    var closeStartRect by remember { mutableStateOf<Rect?>(null) }
    var closeStartCornerPx by remember { mutableStateOf<Float?>(null) }

    val density = LocalDensity.current
    val blurEnabled = LocalBlur.current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val rootBlurBuckets = rememberBlurBuckets(enabled = blurEnabled, maxRadius = 7.dp)

    LaunchedEffect(activeRoute) {
        if (activeRoute != null) {
            val sameRouteInFlight = renderedRoute == activeRoute && openProgress.value > 0.02f
            renderedRoute = activeRoute
            renderedOrigin = origin
            backProgress.snapTo(0f)
            if (sameRouteInFlight) {
                // Re-opening the same route mid-close: smoothly reverse without resetting to 0.
                if (closeStartRect != null) {
                    openProgress.snapTo((openProgress.value * 0.90f).coerceIn(0f, 1f))
                    closeStartRect = null
                    closeStartCornerPx = null
                }
            } else {
                closeStartRect = null
                closeStartCornerPx = null
                openProgress.snapTo(0f)
                // Let frame-0 composition finish cleanly before starting the 120 Hz spring.
                withFrameNanos { }
            }
            openProgress.animateTo(1f, PAGE_ENTER_SPRING)
        } else if (renderedRoute != null) {
            // Belt-and-suspenders reset so a tiny backProgress flick can never stall curRect.
            backProgress.snapTo(0f)
            openProgress.animateTo(0f, PAGE_EXIT_SPRING)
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
            val bpNow = backProgress.value.coerceIn(0f, 1f)
            if (bpNow > 0.005f && hostSize.width > 0 && hostSize.height > 0) {
                val maxShiftPx = with(density) { 22.dp.toPx() }
                closeStartRect = predictiveCardRect(
                    hostW = hostSize.width.toFloat(),
                    hostH = hostSize.height.toFloat(),
                    backProgress = bpNow,
                    swipeEdge = backSwipeEdge,
                    maxShiftPx = maxShiftPx,
                )
                closeStartCornerPx = with(density) { lerp(0f, 32.dp.toPx(), bpNow) }
            } else {
                closeStartRect = null
                closeStartCornerPx = null
            }
            // Always reset backProgress unconditionally before requesting dismiss.
            backProgress.snapTo(0f)
            onDismissRequest()
        } catch (_: CancellationException) {
            backProgress.animateTo(0f, PREDICTIVE_CANCEL_SPRING)
        }
    }

    // Coarse derived flag: flips only twice per open/close cycle (0 recompositions mid-flight).
    // Card origins (AlarmTile, icon == null) hand off at p=0.018 while the morph container is
    // still 100% opaque so the landed tile surface blends seamlessly as its details bloom back in.
    val isRouteVisiblyAirborne by remember {
        derivedStateOf {
            if (renderedRoute == null) return@derivedStateOf false
            val p = openProgress.value
            val isCardOrigin = renderedOrigin != null && renderedOrigin?.icon == null
            if (isCardOrigin) p > 0.018f else p > 0.001f
        }
    }
    val airborneRoute = if (isRouteVisiblyAirborne) renderedRoute else null

    val rootMaxCornerPx = with(density) { 28.dp.toPx() }
    val maxShiftPx = with(density) { 22.dp.toPx() }
    val maxPredictiveCornerPx = with(density) { 32.dp.toPx() }
    val strokePx = with(density) { 1.dp.toPx() }
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val airborneFill = MaterialTheme.colorScheme.surfaceContainerLow

    // Built once per blur-LUT change; all animation reads happen inside graphicsLayer on draw phase.
    val rootModifier = remember(rootBlurBuckets, rootMaxCornerPx) {
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = openProgress.value.coerceIn(0f, 1f)
                val bp = backProgress.value.coerceIn(0f, 1f)
                val depth = (p * (1f - bp * 0.65f)).coerceIn(0f, 1f)
                val coveredOpaque = p >= 0.995f && bp <= 0.001f
                if (depth > 0.001f && !coveredOpaque) {
                    val s = lerp(1f, 0.935f, depth)
                    scaleX = s
                    scaleY = s
                    shape = RoundedCornerShape(lerp(0f, rootMaxCornerPx, depth))
                    clip = true
                    renderEffect = if (rootBlurBuckets != null) {
                        val idx = (depth * (rootBlurBuckets.size - 1))
                            .roundToInt()
                            .coerceIn(0, rootBlurBuckets.lastIndex)
                        rootBlurBuckets[idx]
                    } else {
                        null
                    }
                } else {
                    scaleX = 1f
                    scaleY = 1f
                    shape = RectangleShape
                    clip = false
                    renderEffect = null
                }
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(surfaceColor)
            .onSizeChanged { hostSize = it },
    ) {
        rootContent(rootModifier, airborneRoute)

        // Zero-recomposition backdrop dim scrim.
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val p = openProgress.value.coerceIn(0f, 1f)
                    val bp = backProgress.value.coerceIn(0f, 1f)
                    val depth = (p * (1f - bp * 0.65f)).coerceIn(0f, 1f)
                    val coveredOpaque = p >= 0.995f && bp <= 0.001f
                    if (depth > 0.001f && !coveredOpaque) {
                        drawRect(Color.Black.copy(alpha = 0.42f * depth))
                    }
                },
        )

        val current = renderedRoute
        if (current != null && hostSize.width > 0 && hostSize.height > 0) {
            val hostW = hostSize.width.toFloat()
            val hostH = hostSize.height.toFloat()
            val fullRect = Rect(0f, 0f, hostW, hostH)
            val activeOrigin = renderedOrigin
            // Pass touches straight through while closing so rapid re-taps interrupt smoothly.
            val touchBlocker = if (activeRoute != null) {
                Modifier.pointerInput(Unit) { detectTapGestures {} }
            } else {
                Modifier
            }

            if (activeOrigin != null) {
                val originCornerPx = with(density) { activeOrigin.cornerRadius.toPx() }
                val originTint = activeOrigin.containerColor
                val originIcon = activeOrigin.icon
                val isCardOrigin = originIcon == null
                val originIconTint = activeOrigin.iconTint ?: MaterialTheme.colorScheme.onSurfaceVariant
                val iconSizePx = with(density) { activeOrigin.iconSize.toPx() }

                fun currentRectAndCorner(p: Float, bp: Float): Pair<Rect, Float> {
                    val targetRect = when {
                        bp > 0.001f -> predictiveCardRect(hostW, hostH, bp, backSwipeEdge, maxShiftPx)
                        closeStartRect != null -> closeStartRect!!
                        else -> fullRect
                    }
                    val targetCorner = when {
                        bp > 0.001f -> lerp(0f, maxPredictiveCornerPx, bp)
                        closeStartCornerPx != null -> closeStartCornerPx!!
                        else -> 0f
                    }
                    val rect = computeMorphRect(activeOrigin, targetRect, p)
                    val cornerFrac = if (targetCorner > 1f) p else p * p
                    val corner = lerp(originCornerPx, targetCorner, cornerFrac)
                    return rect to corner
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = openProgress.value.coerceIn(0f, 1f)
                            val bp = backProgress.value.coerceIn(0f, 1f)
                            val isAirborne = p < 0.995f || bp > 0.001f
                            alpha = if (isCardOrigin) {
                                // Reaches 1.0 at p=0.016 (strictly before tile hides at p=0.018),
                                // then melts cleanly into the landed AlarmTile across p=0.016..0.001.
                                ((p - 0.001f) / 0.015f).coerceIn(0f, 1f)
                            } else {
                                if (p <= 0.001f) 0f else 1f
                            }
                            if (isAirborne) {
                                val (curRect, curCornerPx) = currentRectAndCorner(p, bp)
                                shape = FloatingRectShape(
                                    left = curRect.left,
                                    top = curRect.top,
                                    right = curRect.right,
                                    bottom = curRect.bottom,
                                    cornerPx = curCornerPx,
                                )
                                clip = true
                            } else {
                                shape = RectangleShape
                                clip = false
                            }
                        }
                        .then(touchBlocker)
                        .drawWithContent {
                            val p = openProgress.value.coerceIn(0f, 1f)
                            val bp = backProgress.value.coerceIn(0f, 1f)
                            val isAirborne = p < 0.995f || bp > 0.001f
                            drawRect(if (isAirborne && surfaceColor == Color.Black) airborneFill else surfaceColor)
                            drawContent()
                            if (isAirborne) {
                                val rimEnvelope = ((1f - p) * 2.4f).coerceIn(0f, 1f) * (p / 0.16f).coerceIn(0f, 1f)
                                val rimAlpha = maxOf(rimEnvelope * 0.42f, bp * 0.36f)
                                if (rimAlpha > 0.01f) {
                                    val (curRect, curCornerPx) = currentRectAndCorner(p, bp)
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
                            }
                        },
                ) {
                    // Page content locked to container top-left at uniform aspect scale.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val p = openProgress.value.coerceIn(0f, 1f)
                                val bp = backProgress.value.coerceIn(0f, 1f)
                                val (curRect, _) = currentRectAndCorner(p, bp)
                                val contentScale = (curRect.width / hostW).coerceIn(0.28f, 1f)
                                val contentAlpha = ((p - 0.22f) / 0.34f).coerceIn(0f, 1f)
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

                    // Smooth tonal bridge drawn strictly in draw phase (zero recomposition).
                    if (originTint != null) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawBehind {
                                    val p = openProgress.value.coerceIn(0f, 1f)
                                    val tintAlpha = (1f - ((p - 0.14f) / 0.32f)).coerceIn(0f, 1f)
                                    if (tintAlpha > 0.005f) {
                                        drawRect(originTint.copy(alpha = tintAlpha))
                                    }
                                },
                        )
                    }

                    // Origin icon (Settings gear / + FAB): stays hidden while page absorbs into
                    // solid button tint, then smoothly blooms in during the final 0.16 -> 0 landing.
                    if (originIcon != null) {
                        Icon(
                            imageVector = originIcon,
                            contentDescription = null,
                            tint = originIconTint,
                            modifier = Modifier
                                .size(activeOrigin.iconSize)
                                .graphicsLayer {
                                    val p = openProgress.value.coerceIn(0f, 1f)
                                    val bp = backProgress.value.coerceIn(0f, 1f)
                                    val raw = (1f - p / 0.16f).coerceIn(0f, 1f)
                                    val iconVis = raw * raw * (3f - 2f * raw)
                                    if (iconVis > 0.005f) {
                                        val (curRect, _) = currentRectAndCorner(p, bp)
                                        val s = lerp(0.70f, 1f, iconVis)
                                        translationX = curRect.center.x - iconSizePx / 2f
                                        translationY = curRect.center.y - iconSizePx / 2f
                                        scaleX = s
                                        scaleY = s
                                        alpha = iconVis
                                    } else {
                                        alpha = 0f
                                    }
                                },
                        )
                    }
                }
            } else {
                // Horizontal ColorOS Parallel Depth Push when opened without an origin rect.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = openProgress.value.coerceIn(0f, 1f)
                            val bp = backProgress.value.coerceIn(0f, 1f)
                            val effective = (p * (1f - bp * 0.72f)).coerceIn(0f, 1f)
                            val leadCornerPx = lerp(maxPredictiveCornerPx, 0f, effective)
                            translationX = (1f - effective) * hostW
                            alpha = if (effective <= 0.001f) 0f else 1f
                            if (leadCornerPx > 1f) {
                                shape = RoundedCornerShape(topStart = leadCornerPx, bottomStart = leadCornerPx)
                                clip = true
                            } else {
                                shape = RectangleShape
                                clip = false
                            }
                        }
                        .background(surfaceColor)
                        .then(touchBlocker),
                ) {
                    pageContent(current)
                }
            }
        }
    }
}

/**
 * Level-2 ColorOS Parallel Depth Push host (e.g. `Settings -> Widgets Studio`).
 *
 * Zero-recomposition RenderNode pipeline: pre-composes on frame 0 (`withFrameNanos`), slides
 * [childContent] in from the right while [parentContent] parallaxes `-18%` left, scales to `0.94`,
 * and applies cached lightweight blur underneath with 1:1 Predictive Back.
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

    val density = LocalDensity.current
    val blurEnabled = LocalBlur.current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val parentBlurBuckets = rememberBlurBuckets(enabled = blurEnabled, maxRadius = 6.dp)

    LaunchedEffect(visible) {
        if (visible) {
            val fresh = !rendered || pushProgress.value < 0.02f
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
            val startP = (pushProgress.value * (1f - backProgress.value * 0.72f)).coerceIn(0f, 1f)
            backProgress.snapTo(0f)
            pushProgress.snapTo(startP)
            onDismissRequest()
        } catch (_: CancellationException) {
            backProgress.animateTo(0f, PREDICTIVE_CANCEL_SPRING)
        }
    }

    val parentMaxCornerPx = with(density) { 26.dp.toPx() }
    val leadMaxCornerPx = with(density) { 32.dp.toPx() }
    val strokePx = with(density) { 1.dp.toPx() }
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val surfaceColor = MaterialTheme.colorScheme.surface

    val parentModifier = remember(parentBlurBuckets, parentMaxCornerPx) {
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val effective = (pushProgress.value * (1f - backProgress.value * 0.72f)).coerceIn(0f, 1f)
                val coveredOpaque = effective >= 0.995f
                if (effective > 0.001f && !coveredOpaque) {
                    val s = lerp(1f, 0.94f, effective)
                    translationX = -size.width * 0.18f * effective
                    scaleX = s
                    scaleY = s
                    shape = RoundedCornerShape(lerp(0f, parentMaxCornerPx, effective))
                    clip = true
                    renderEffect = if (parentBlurBuckets != null) {
                        val idx = (effective * (parentBlurBuckets.size - 1))
                            .roundToInt()
                            .coerceIn(0, parentBlurBuckets.lastIndex)
                        parentBlurBuckets[idx]
                    } else {
                        null
                    }
                } else {
                    translationX = 0f
                    scaleX = 1f
                    scaleY = 1f
                    shape = RectangleShape
                    clip = false
                    renderEffect = null
                }
            }
    }

    Box(modifier.fillMaxSize().background(surfaceColor)) {
        parentContent(parentModifier)

        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val effective = (pushProgress.value * (1f - backProgress.value * 0.72f)).coerceIn(0f, 1f)
                    if (effective > 0.001f && effective < 0.995f) {
                        drawRect(Color.Black.copy(alpha = 0.36f * effective))
                    }
                },
        )

        if (rendered) {
            val touchBlocker = if (visible) {
                Modifier.pointerInput(Unit) { detectTapGestures {} }
            } else {
                Modifier
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val effective = (pushProgress.value * (1f - backProgress.value * 0.72f)).coerceIn(0f, 1f)
                        val leadCornerPx = lerp(leadMaxCornerPx, 0f, effective)
                        translationX = size.width * (1f - effective)
                        alpha = if (effective <= 0.001f) 0f else 1f
                        if (leadCornerPx > 1f) {
                            shape = RoundedCornerShape(topStart = leadCornerPx, bottomStart = leadCornerPx)
                            clip = true
                        } else {
                            shape = RectangleShape
                            clip = false
                        }
                    }
                    .background(surfaceColor)
                    .then(touchBlocker)
                    .drawWithContent {
                        drawContent()
                        val effective = (pushProgress.value * (1f - backProgress.value * 0.72f)).coerceIn(0f, 1f)
                        val rimAlpha = ((1f - effective) * 1.4f).coerceIn(0f, 0.35f) * (effective / 0.12f).coerceIn(0f, 1f)
                        if (rimAlpha > 0.01f) {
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
            .windowInsetsPadding(
                androidx.compose.foundation.layout.WindowInsets.displayCutout
                    .only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal),
            )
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
