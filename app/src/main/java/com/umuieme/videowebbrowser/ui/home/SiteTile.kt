package com.umuieme.videowebbrowser.ui.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.data.sites.SiteLabels
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Eight tile colours; a site always gets the same one (see [SiteLabels.tileColorIndex]). */
private val TILE_PALETTE = listOf(
    Color(0xFF1E88E5), Color(0xFF43A047), Color(0xFFE53935), Color(0xFF8E24AA),
    Color(0xFFF4511E), Color(0xFF00897B), Color(0xFF3949AB), Color(0xFFC0A000),
)

private val TILE_SHAPE = RoundedCornerShape(12.dp)

/**
 * One site on the grid: a 16:9 face with its icon (or the first letter on a colour) and the name
 * below. OK opens it, holding OK opens the options.
 *
 * @param faviconFile where the site's icon would be stored; decoded only if the site has an icon.
 * @param moving the tile is being moved: it gets a highlighted border and arrow marks.
 */
@Composable
fun SiteTile(
    site: Site,
    faviconFile: File,
    moving: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        border = tileBorder(moving),
        modifier = modifier,
    ) {
        Column {
            TileFace(site, faviconFile, moving)
            Text(
                text = site.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

/** The last tile of the grid; the only one on an empty Home. */
@Composable
fun AddSiteTile(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(onClick = onClick, modifier = modifier) {
        Column {
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(FACE_ASPECT_RATIO),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "+", style = MaterialTheme.typography.displayMedium)
            }
            Text(
                text = stringResource(R.string.home_add_site),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun TileFace(site: Site, faviconFile: File, moving: Boolean) {
    val color = TILE_PALETTE[SiteLabels.tileColorIndex(site.url, TILE_PALETTE.size)]
    // Decoded off the main thread, again only when the site or its icon changes.
    val favicon by produceState<ImageBitmap?>(initialValue = null, site.id, site.faviconUpdatedAt) {
        value = if (site.faviconUpdatedAt == null) {
            null
        } else {
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(faviconFile.path)?.asImageBitmap() }
        }
    }
    Box(
        modifier = Modifier.fillMaxWidth().aspectRatio(FACE_ASPECT_RATIO).background(color),
        contentAlignment = Alignment.Center,
    ) {
        val icon = favicon
        if (icon != null) {
            // Icons are small (up to 128 px): shown at a modest size, not stretched to the tile.
            Image(
                bitmap = icon,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(24.dp),
            )
        } else {
            Text(
                text = SiteLabels.letter(site.name, site.url),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        if (moving) {
            Text(
                text = stringResource(R.string.home_move_marks),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun tileBorder(moving: Boolean) = if (moving) {
    val border = Border(BorderStroke(4.dp, MaterialTheme.colorScheme.primary), shape = TILE_SHAPE)
    CardDefaults.border(border = border, focusedBorder = border)
} else {
    CardDefaults.border()
}

private const val FACE_ASPECT_RATIO = 16f / 9f
