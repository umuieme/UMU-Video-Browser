package com.umuieme.videowebbrowser.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.data.sites.SiteLabels

/** Eight colours for tiles and badges; an address always gets the same one (see [SiteLabels.tileColorIndex]). */
internal val TilePalette = listOf(
    Color(0xFF1E88E5), Color(0xFF43A047), Color(0xFFE53935), Color(0xFF8E24AA),
    Color(0xFFF4511E), Color(0xFF00897B), Color(0xFF3949AB), Color(0xFFC0A000),
)

/**
 * A small coloured square with the first letter of [title] (or of the address's host when there is
 * no title). The colour comes from the address's domain, so all pages of a site match its tile.
 */
@Composable
fun LetterBadge(title: String?, url: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(40.dp)
            .background(TilePalette[SiteLabels.tileColorIndex(url, TilePalette.size)], RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = SiteLabels.letter(title.orEmpty(), url),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}
