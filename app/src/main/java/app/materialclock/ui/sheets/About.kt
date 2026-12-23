package app.materialclock.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.materialclock.BuildConfig

/**
 * Licences row and quiet suite footer.
 *
 * Every claim here is checkable against the APK: no `INTERNET` permission anywhere in the merged
 * manifest, and every bundled font binary is attributed with its SIL OFL 1.1 notice.
 */
@Composable
fun LicencesRow(position: CardPosition) {
    var open by remember { mutableStateOf(false) }

    SettingsActionRow(
        icon = Icons.Rounded.Description,
        title = "Licences",
        position = position,
        onClick = { open = true },
    )

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
            title = { Text("Licences") },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LICENCE_PARAGRAPHS.forEach {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
        )
    }
}

@Composable
fun SuiteFooter(modifier: Modifier = Modifier) {
    Text(
        text = "Samay ${BuildConfig.VERSION_NAME} · Offline · Open source",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
    )
}

private val LICENCE_PARAGRAPHS = listOf(
    "This app's own code is MIT licensed. The bundled fonts are not; they are under the " +
        "SIL Open Font License 1.1, reproduced in full at openfontlicense.org.",
    "Google Sans Flex. Copyright 2015 Google LLC. SIL Open Font License 1.1. Modified: " +
        "the per-script subsets Google serves are merged into one variable font, because " +
        "Android cannot load woff2. Outlines and all six axes are unchanged.",
    "Noto Sans Arabic. Copyright 2022 The Noto Project Authors. SIL Open Font License " +
        "1.1. Modified: a ten-glyph subset (U+0660–0669) for the widget's Eastern Arabic " +
        "numerals, because Google Sans Flex has no Arabic coverage.",
    "Jetpack Compose, AndroidX, Material Symbols and androidx.graphics.shapes are under " +
        "the Apache License 2.0, copyright The Android Open Source Project and Google LLC.",
    "Google, Google Sans, Material, Android and Pixel are trademarks of Google LLC. This " +
        "app is not affiliated with, sponsored by or endorsed by Google. It is an " +
        "independent recreation of a published Material 3 Expressive concept design.",
)
