package com.shubab.app

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal val StudioColors = darkColorScheme(primary=Color(0xFFE0E6ED),onPrimary=Color(0xFF101E2B),
            primaryContainer=Color(0xFF1B2C3A),onPrimaryContainer=Color(0xFFF0F4F8),
            background=Color(0xFF101E2B),surface=Color(0xFF101E2B),surfaceContainerHigh=Color(0xFF1B2C3A), surfaceContainerHighest=Color(0xFF293A49), surfaceContainerLow=Color(0xFF16232F), surfaceContainerLowest=Color(0xFF101E2B), surfaceVariant=Color(0xFF1B2C3A), surfaceContainer=Color(0xFF16232F), outline=Color(0xFF596C7F),
            onSurface=Color(0xFFF0F4F8),onSurfaceVariant=Color(0xFF9BAAB6),tertiary=Color(0xFFED903B))

/** Same palette and tone in the workspace and in dialogs that live above it. */
@Composable
internal fun StudioDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { ProvideTextStyle(MaterialTheme.typography.titleLarge, title) },
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        shape = RoundedCornerShape(20.dp),
        containerColor = colors.surfaceContainerHigh,
        titleContentColor = colors.onSurface,
        textContentColor = colors.onSurfaceVariant,
        tonalElevation = 0.dp,
    )
}
