package com.mediclog.medicationlogger.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Light enough to keep the card's text readable on it, in either theme
private const val NOTES_TINT_ALPHA = 0.12f

/** A record's notes on its card, in a box of the card's accent so they stand apart from its details. */
@Composable
fun NotesText(notes: String, modifier: Modifier = Modifier) {
    Surface(
        // Inside a status card, primary is the status's accent
        color = MaterialTheme.colorScheme.primary.copy(alpha = NOTES_TINT_ALPHA),
        contentColor = LocalContentColor.current,
        shape = MaterialTheme.shapes.small,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = notes,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
