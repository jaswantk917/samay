package app.materialclock.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import app.materialclock.data.ClockSettings
import app.materialclock.data.ColourSource
import app.materialclock.data.DarkMode
import app.materialclock.data.WidgetAppearance
import app.materialclock.data.WidgetConfig
import app.materialclock.data.WidgetThemeConfig
import app.materialclock.ui.theme.toAmoledBlack

/**
 * The widget's colours, resolved without Compose.
 *
 * Every Samay widget (both the configurable Analog Clock and all 10 expressive/utility widgets)
 * resolves its Material 3 [ColorScheme] through [resolveScheme], supporting completely independent
 * per-widget Colour Source (`App` / `Wallpaper` / `Palette`), Appearance (`App` / `Light` / `Dark`),
 * and AMOLED pure black overrides while staying 100% live-synced when set to follow the app.
 */
object WidgetColours {

    /** Resolves the app's active Material 3 ColorScheme (palette/wallpaper + AMOLED) without Compose. */
    fun resolveAppScheme(context: Context, appSettings: ClockSettings): ColorScheme =
        resolveScheme(context, appSettings, null)

    /**
     * Resolves the effective Material 3 [ColorScheme] for one placed widget instance, applying
     * any independent [theme] override on top of [appSettings].
     */
    fun resolveScheme(
        context: Context,
        appSettings: ClockSettings,
        theme: WidgetThemeConfig? = null,
    ): ColorScheme {
        val sysDark = systemDark(context)
        val dynProvider: ((Boolean) -> ColorScheme)? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            { dark ->
                runCatching { dynamic(context, dark) }.getOrNull()
                    ?: if (dark) appSettings.theme.palette.dark else appSettings.theme.palette.light
            }
        } else {
            null
        }
        return resolveSchemePure(
            appSettings = appSettings,
            theme = theme ?: WidgetThemeConfig(),
            systemDark = sysDark,
            dynamicScheme = dynProvider,
        )
    }

    /** Pure JVM-testable core color resolution shared across all 11 widgets. */
    internal fun resolveSchemePure(
        appSettings: ClockSettings,
        theme: WidgetThemeConfig,
        systemDark: Boolean,
        dynamicScheme: ((Boolean) -> ColorScheme)? = null,
    ): ColorScheme {
        val appTheme = appSettings.theme
        val dark = when (theme.appearance) {
            WidgetAppearance.FOLLOW_APP -> when (appTheme.darkMode) {
                DarkMode.SYSTEM -> systemDark
                DarkMode.LIGHT -> false
                DarkMode.DARK -> true
            }
            WidgetAppearance.LIGHT -> false
            WidgetAppearance.DARK -> true
        }

        val base: ColorScheme = when (theme.colour) {
            ColourSource.FOLLOW_APP -> {
                if (appTheme.dynamicColor && dynamicScheme != null) {
                    dynamicScheme(dark)
                } else if (dark) {
                    appTheme.palette.dark
                } else {
                    appTheme.palette.light
                }
            }
            ColourSource.DYNAMIC -> {
                if (dynamicScheme != null) {
                    dynamicScheme(dark)
                } else if (dark) {
                    theme.palette.dark
                } else {
                    theme.palette.light
                }
            }
            ColourSource.PALETTE -> if (dark) theme.palette.dark else theme.palette.light
        }

        val amoled = if (theme.isDefaultFollowApp) {
            appTheme.amoledBlack
        } else {
            theme.amoledBlack || (theme.appearance == WidgetAppearance.FOLLOW_APP && theme.colour == ColourSource.FOLLOW_APP && appTheme.amoledBlack)
        }
        return if (dark && amoled) base.toWidgetAmoledBlack() else base
    }

    /**
     * Widgets sit directly on the wallpaper and use `surfaceContainerHigh` as their outer card
     * canvas, so widget AMOLED mode drives `surfaceContainerHigh` to true `#000000` black while
     * keeping `surfaceContainerHighest` at `#121212` for crisp inner flip tiles and badges.
     */
    private fun ColorScheme.toWidgetAmoledBlack(): ColorScheme = toAmoledBlack().copy(
        surfaceContainer = androidx.compose.ui.graphics.Color(0xFF0A0A0A),
        surfaceContainerHigh = androidx.compose.ui.graphics.Color.Black,
        surfaceContainerHighest = androidx.compose.ui.graphics.Color(0xFF121212),
    )

    fun resolve(context: Context, config: WidgetConfig, appSettings: ClockSettings): FaceRenderer.Colours {
        val scheme = resolveScheme(
            context = context,
            appSettings = appSettings,
            theme = WidgetThemeConfig(
                colour = config.colour,
                palette = config.palette,
                appearance = config.appearance,
                amoledBlack = config.amoledBlack,
            ),
        )

        // Seven roles, not one accent repeated: drawn on the neutral surface family so primary,
        // tertiary, and secondary hands stay clearly distinct across dynamic & custom palettes.
        return FaceRenderer.Colours(
            face = scheme.surfaceContainerHigh.toArgb(),
            onFace = scheme.onSurface.toArgb(),
            minor = scheme.onSurfaceVariant.toArgb(),
            outline = scheme.outlineVariant.toArgb(),
            accent = scheme.primary.toArgb(),
            hourHand = scheme.primary.toArgb(),
            minuteHand = scheme.tertiary.toArgb(),
            secondHand = scheme.secondary.toArgb(),
            pin = scheme.onSurface.toArgb(),
        )
    }

    private fun dynamic(context: Context, dark: Boolean): ColorScheme =
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

    private fun systemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
}
