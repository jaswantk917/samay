package app.materialclock.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.materialclock.data.ClockSettings
import app.materialclock.data.DarkMode
import app.materialclock.ui.rememberWallTicker
import app.materialclock.ui.sheets.CardPosition
import app.materialclock.ui.sheets.SettingsGroup
import app.materialclock.ui.sheets.cardPosition
import app.materialclock.ui.sheets.cardShape
import app.materialclock.ui.theme.Numerals
import app.materialclock.ui.theme.Palette
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import app.materialclock.ui.util.stateMorph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tactile 3-page first-run welcome flow following `suite-design/HINTS.md`:
 *
 * 1. **Look & Identity:** Living animated clock emblem + live Theme/Palette swatches on second 1.
 * 2. **Tactile Micro-Playground:** Real vertically-scrubbable `07 : 00` pills so users feel the
 *    gesture and haptics immediately instead of reading a tutorial.
 * 3. **Ready to Wake You:** Only asks core reliability permissions not yet granted, plus an honest
 *    offline-only privacy card. Never asks opt-in permissions (like Calendar) here.
 */
@Composable
fun OnboardingScreen(
    settings: ClockSettings,
    onUpdateSettings: ((ClockSettings) -> ClockSettings) -> Unit,
    onNumberSwiped: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = 0) { PAGE_COUNT }

    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect { haptics.play(Haptic.Segment) }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
        ) {
            // Top bar: quiet Skip action (hidden on the final page).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = pager.currentPage < PAGE_COUNT - 1,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    TextButton(
                        onClick = {
                            haptics.play(Haptic.Tap)
                            onFinish()
                        },
                    ) {
                        Text(
                            "Skip",
                            style = MaterialTheme.typography.labelLargeEmphasized,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { page ->
                when (page) {
                    0 -> WelcomeLookPage(
                        settings = settings,
                        onUpdateSettings = onUpdateSettings,
                    )
                    1 -> GesturePlaygroundPage(
                        onSwiped = onNumberSwiped,
                    )
                    else -> ReadyPermissionsPage()
                }
            }

            // Bottom navigation bar: expressive pill indicator + morphing CTA.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PageDots(
                    count = PAGE_COUNT,
                    current = pager.currentPage,
                )

                val isLast = pager.currentPage == PAGE_COUNT - 1
                Button(
                    onClick = {
                        if (isLast) {
                            haptics.play(Haptic.Confirm)
                            onFinish()
                        } else {
                            haptics.play(Haptic.Tap)
                            scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                        }
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    modifier = Modifier.height(54.dp),
                ) {
                    AnimatedContent(
                        targetState = isLast,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "ctaLabel",
                    ) { last ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (last) "Start using Samay" else "Next",
                                style = MaterialTheme.typography.titleSmallEmphasized,
                            )
                            Icon(
                                imageVector = if (last) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ── Page 1: Living emblem + instant Look picker ─────────────────────────────────────────── */

@Composable
private fun WelcomeLookPage(
    settings: ClockSettings,
    onUpdateSettings: ((ClockSettings) -> ClockSettings) -> Unit,
) {
    val haptics = rememberHaptics()
    val systemDark = isSystemInDarkTheme()
    val previewDark = when (settings.theme.darkMode) {
        DarkMode.SYSTEM -> systemDark
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LivingClockEmblem()
        Spacer(Modifier.height(24.dp))
        Text(
            text = "Samay",
            style = MaterialTheme.typography.displaySmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Time, without the noise.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))

        // Instant Look card matching Samay's Settings grammar.
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                val modes = listOf(
                    Triple(DarkMode.SYSTEM, "Auto", Icons.Rounded.BrightnessAuto),
                    Triple(DarkMode.LIGHT, "Light", Icons.Rounded.LightMode),
                    Triple(DarkMode.DARK, "Dark", Icons.Rounded.DarkMode),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    modes.forEachIndexed { i, (mode, label, icon) ->
                        ToggleButton(
                            checked = settings.theme.darkMode == mode,
                            onCheckedChange = {
                                if (settings.theme.darkMode != mode) {
                                    haptics.play(Haptic.Segment)
                                    onUpdateSettings { it.copy(theme = it.theme.copy(darkMode = mode)) }
                                }
                            },
                            shapes = when (i) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLargeEmphasized)
                        }
                    }
                }

                OnboardingPaletteRow(
                    dark = previewDark,
                    dynamic = settings.theme.dynamicColor,
                    selected = settings.theme.palette,
                    onDynamic = { onUpdateSettings { it.copy(theme = it.theme.copy(dynamicColor = true)) } },
                    onSelect = { p -> onUpdateSettings { it.copy(theme = it.theme.copy(dynamicColor = false, palette = p)) } },
                )
            }
        }
    }
}

@Composable
private fun LivingClockEmblem() {
    val nowMillis by rememberWallTicker(1000L)
    val time = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalTime()
    val infinite = rememberInfiniteTransition(label = "emblemSpin")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 36_000, easing = LinearEasing)),
        label = "emblemAngle",
    )

    val container = MaterialTheme.colorScheme.primaryContainer
    val hourHand = MaterialTheme.colorScheme.onPrimaryContainer
    val minHand = MaterialTheme.colorScheme.primary
    val secHand = MaterialTheme.colorScheme.tertiary

    Box(
        modifier = Modifier.size(144.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = spin }
                .clip(MaterialShapes.Cookie12Sided.toShape())
                .background(container),
        )
        Canvas(modifier = Modifier.size(104.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f

            // Four subtle quarter dots
            for (q in 0..3) {
                val ang = q * (PI / 2.0) - PI / 2.0
                drawCircle(
                    color = hourHand.copy(alpha = 0.25f),
                    radius = 2.5.dp.toPx(),
                    center = Offset(c.x + cos(ang).toFloat() * r * 0.80f, c.y + sin(ang).toFloat() * r * 0.80f),
                )
            }

            val hAng = ((time.hour % 12) + time.minute / 60f) * 30f * (PI / 180.0) - PI / 2.0
            val mAng = (time.minute + time.second / 60f) * 6f * (PI / 180.0) - PI / 2.0
            val sAng = time.second * 6f * (PI / 180.0) - PI / 2.0

            drawLine(
                color = hourHand,
                start = c,
                end = Offset(c.x + cos(hAng).toFloat() * r * 0.48f, c.y + sin(hAng).toFloat() * r * 0.48f),
                strokeWidth = 6.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = minHand,
                start = c,
                end = Offset(c.x + cos(mAng).toFloat() * r * 0.72f, c.y + sin(mAng).toFloat() * r * 0.72f),
                strokeWidth = 4.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = secHand,
                start = c,
                end = Offset(c.x + cos(sAng).toFloat() * r * 0.78f, c.y + sin(sAng).toFloat() * r * 0.78f),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(color = secHand, radius = 4.dp.toPx(), center = c)
        }
    }
}

@Composable
private fun OnboardingPaletteRow(
    dark: Boolean,
    dynamic: Boolean,
    selected: Palette,
    onDynamic: () -> Unit,
    onSelect: (Palette) -> Unit,
) {
    val context = LocalContext.current
    val wallpaper = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }

    LazyRow(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = Palette.CONCEPT.name) {
            OnboardingSwatch(
                name = Palette.CONCEPT.displayName,
                scheme = if (dark) Palette.CONCEPT.dark else Palette.CONCEPT.light,
                selected = !dynamic && selected == Palette.CONCEPT,
                onClick = { onSelect(Palette.CONCEPT) },
            )
        }
        if (wallpaper != null) {
            item(key = "wallpaper") {
                OnboardingSwatch("Wallpaper", wallpaper, dynamic, onDynamic)
            }
        }
        items(Palette.entries.filter { it != Palette.CONCEPT }, key = { it.name }) { palette ->
            OnboardingSwatch(
                name = palette.displayName,
                scheme = if (dark) palette.dark else palette.light,
                selected = !dynamic && palette == selected,
                onClick = { onSelect(palette) },
            )
        }
    }
}

@Composable
private fun OnboardingSwatch(
    name: String,
    scheme: ColorScheme,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val haptics = rememberHaptics()
    val shape = stateMorph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided, selected)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(48.dp)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        0f to scheme.primary,
                        0.5f to scheme.tertiary,
                        1f to scheme.secondary,
                    ),
                )
                .clickable(role = Role.RadioButton) {
                    if (!selected) haptics.play(Haptic.Segment)
                    onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(selected, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = "$name selected",
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/* ── Page 2: Tactile Gesture Micro-Playground ────────────────────────────────────────────── */

@Composable
private fun GesturePlaygroundPage(
    onSwiped: () -> Unit,
) {
    val haptics = rememberHaptics()
    var hour by remember { mutableIntStateOf(7) }
    var minute by remember { mutableIntStateOf(0) }
    var tried by remember { mutableStateOf(false) }

    fun markTried() {
        if (!tried) {
            tried = true
            haptics.play(Haptic.Success)
            onSwiped()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Touch to set",
            style = MaterialTheme.typography.headlineMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Drag right over any number to roll it.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    PlaygroundPill(
                        value = hour,
                        emphasized = true,
                        showNudge = !tried,
                        stepDp = 24f,
                        onStep = { d ->
                            hour = (hour + d).mod(24)
                            haptics.play(Haptic.Segment)
                            markTried()
                        },
                    )
                    Text(
                        ":",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    PlaygroundPill(
                        value = minute,
                        emphasized = false,
                        showNudge = false,
                        stepDp = 16f,
                        onStep = { d ->
                            minute = (minute + d).mod(60)
                            haptics.play(if (minute % 5 == 0) Haptic.Tap else Haptic.Segment)
                            markTried()
                        },
                    )
                }

                Spacer(Modifier.height(18.dp))

                val badgeFill by animateColorAsState(
                    if (tried) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "badgeFill",
                )
                val badgeInk by animateColorAsState(
                    if (tried) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "badgeInk",
                )
                Surface(
                    color = badgeFill,
                    shape = CircleShape,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AnimatedVisibility(tried) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = badgeInk,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = if (tried) "Feels right" else "Swipe up or down",
                            style = MaterialTheme.typography.labelLargeEmphasized,
                            color = badgeInk,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            FeatureTag(Icons.Rounded.Schedule, "24h Horizon")
            FeatureTag(Icons.Rounded.Widgets, "5 Widgets")
            FeatureTag(Icons.Rounded.Shield, "Offline")
        }
    }
}

@Composable
private fun PlaygroundPill(
    value: Int,
    emphasized: Boolean,
    showNudge: Boolean,
    stepDp: Float,
    onStep: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val onStepState by rememberUpdatedState(onStep)
    val prev = remember { mutableIntStateOf(value) }
    val increasing = value >= prev.intValue
    LaunchedEffect(value) { prev.intValue = value }

    var dragging by remember { mutableStateOf(false) }
    val nudgeY = remember { Animatable(0f) }
    LaunchedEffect(showNudge) {
        if (showNudge) {
            delay(450L)
            if (!dragging) {
                val upPx = with(density) { -7.dp.toPx() }
                val downPx = with(density) { 4.dp.toPx() }
                nudgeY.animateTo(upPx, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
                nudgeY.animateTo(downPx, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
                nudgeY.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium))
            }
        }
    }

    val fill = if (emphasized) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = if (emphasized) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val chevAlpha by animateFloatAsState(
        when {
            dragging -> 0.75f
            emphasized -> 0.40f
            else -> 0.22f
        },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "pgChevAlpha",
    )

    Surface(
        color = fill,
        shape = CircleShape,
        modifier = Modifier.pointerInput(stepDp) {
            val stepPx = stepDp.dp.toPx()
            var accum = 0f
            detectVerticalDragGestures(
                onDragStart = { accum = 0f; dragging = true },
                onDragEnd = { accum = 0f; dragging = false },
                onDragCancel = { accum = 0f; dragging = false },
            ) { change, dragAmount ->
                change.consume()
                accum -= dragAmount
                while (accum >= stepPx) {
                    accum -= stepPx
                    onStepState(1)
                }
                while (accum <= -stepPx) {
                    accum += stepPx
                    onStepState(-1)
                }
            }
        },
    ) {
        Box(
            modifier = Modifier.drawWithContent {
                drawContent()
                val cx = size.width / 2f
                val hw = 4.5.dp.toPx()
                val hhPx = 2.5.dp.toPx()
                val stroke = 1.4.dp.toPx()
                val topY = 6.dp.toPx()
                val botY = size.height - 6.dp.toPx()
                val c = ink.copy(alpha = chevAlpha)
                drawLine(c, Offset(cx - hw, topY + hhPx), Offset(cx, topY), stroke, StrokeCap.Round)
                drawLine(c, Offset(cx, topY), Offset(cx + hw, topY + hhPx), stroke, StrokeCap.Round)
                drawLine(c, Offset(cx - hw, botY - hhPx), Offset(cx, botY), stroke, StrokeCap.Round)
                drawLine(c, Offset(cx, botY), Offset(cx + hw, botY - hhPx), stroke, StrokeCap.Round)
            },
            contentAlignment = Alignment.Center,
        ) {
            val formatted = "%02d".format(value)
            Row(
                modifier = Modifier
                    .padding(horizontal = 22.dp, vertical = 16.dp)
                    .graphicsLayer { translationY = nudgeY.value },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                formatted.forEachIndexed { idx, ch ->
                    AnimatedContent(
                        targetState = ch,
                        transitionSpec = {
                            val dir = if (increasing) 1 else -1
                            (slideInVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)) { dir * it / 2 } + fadeIn(tween(80)))
                                .togetherWith(slideOutVertically { -dir * it / 2 } + fadeOut(tween(60)))
                                .using(SizeTransform(clip = false))
                        },
                        label = "pgDigit$idx",
                    ) { digit ->
                        Numerals(
                            text = digit.toString(),
                            capHeight = 34.dp,
                            color = ink,
                            width = 140f,
                            weight = 460,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureTag(icon: ImageVector, label: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = CircleShape,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/* ── Page 3: Core Essentials & Offline Privacy ───────────────────────────────────────────── */

@Composable
private fun ReadyPermissionsPage() {
    val context = LocalContext.current
    val haptics = rememberHaptics()

    val needsNotifApi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    var notifGranted by remember {
        mutableStateOf(
            !needsNotifApi || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifGranted = granted
        if (granted) haptics.play(Haptic.Success)
    }

    fun checkFullScreen(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            context.getSystemService(android.app.NotificationManager::class.java)?.canUseFullScreenIntent() != false

    var fullScreenGranted by remember { mutableStateOf(checkFullScreen()) }
    val showFullScreenRow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !fullScreenGranted

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                fullScreenGranted = checkFullScreen()
                if (needsNotifApi) {
                    notifGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val totalCards = (if (needsNotifApi) 1 else 0) + (if (showFullScreenRow) 1 else 0) + 1
    var cursor = 0

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(MaterialShapes.SoftBurst.toShape())
                .background(MaterialTheme.colorScheme.tertiaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(38.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Ready to wake you",
            style = MaterialTheme.typography.headlineMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Only what alarms and timers need.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))

        SettingsGroup {
            if (needsNotifApi) {
                OnboardingPermissionCard(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Notifications",
                    subtitle = "Snooze and live timers",
                    granted = notifGranted,
                    position = cardPosition(cursor++, totalCards),
                    onClick = {
                        if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            haptics.play(Haptic.Tap)
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }

            if (showFullScreenRow) {
                OnboardingPermissionCard(
                    icon = Icons.Rounded.Fullscreen,
                    title = "Lock-screen alarms",
                    subtitle = "Show ring screen when locked",
                    granted = false,
                    position = cardPosition(cursor++, totalCards),
                    onClick = {
                        haptics.play(Haptic.Tap)
                        runCatching {
                            context.startActivity(
                                Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                                    .setData(Uri.parse("package:${context.packageName}")),
                            )
                        }
                    },
                )
            }

            // Honest local-privacy card (bottom).
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = cardShape(cardPosition(cursor, totalCards)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "100% offline & open source",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "No ads, no internet permission",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingPermissionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    position: CardPosition,
    onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val pillBg by animateColorAsState(
        if (granted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "permPillBg",
    )
    val pillInk by animateColorAsState(
        if (granted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "permPillInk",
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = cardShape(position),
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(press, pressed = 0.985f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = !granted,
                    interactionSource = press,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = onClick,
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (granted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (granted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                color = pillBg,
                shape = CircleShape,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (granted) {
                        Icon(Icons.Rounded.Check, null, tint = pillInk, modifier = Modifier.size(15.dp))
                    }
                    Text(
                        text = if (granted) "Allowed" else "Allow",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = pillInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun PageDots(count: Int, current: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { idx ->
            val selected = idx == current
            val w by animateDpAsState(
                if (selected) 28.dp else 8.dp,
                MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "onbDotW$idx",
            )
            val color by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "onbDotC$idx",
            )
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(w)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

private const val PAGE_COUNT = 3
