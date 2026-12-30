package com.alhaq.amnishield.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alhaq.amnishield.utils.ReleaseStage

/**
 * Compact, theme-tinted pill badge indicating a feature's release maturity stage.
 * Uses only Material 3 semantic color tokens so contrast stays accessible in both
 * Amni Emerald Light and Dark themes.
 */
@Composable
fun BetaBadge(
    modifier: Modifier = Modifier,
    text: String = "BETA"
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
        modifier = modifier.semantics { contentDescription = "Beta feature" }
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.6.sp
            ),
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun PreviewBadge(
    modifier: Modifier = Modifier,
    text: String = "PREVIEW"
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
        modifier = modifier.semantics { contentDescription = "Pre-beta preview feature" }
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.6.sp
            ),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun ReleaseStageBadge(
    stage: ReleaseStage,
    modifier: Modifier = Modifier
) {
    when (stage) {
        ReleaseStage.BETA -> BetaBadge(modifier = modifier)
        ReleaseStage.PREVIEW -> PreviewBadge(modifier = modifier)
        ReleaseStage.STABLE -> Unit
    }
}
