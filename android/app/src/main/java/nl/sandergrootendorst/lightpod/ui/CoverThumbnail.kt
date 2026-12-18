package nl.sandergrootendorst.lightpod.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withContext
import nl.sandergrootendorst.lightpod.Catalog
import nl.sandergrootendorst.lightpod.CoverQueue
import nl.sandergrootendorst.lightpod.Library

// Tegenhanger van CoverThumbnail en CoverImageCache in ContentView.swift (sinds iOS 21e6f63):
// een klein, afgerond hoesje van een podcast. Zolang er geen hoesje is, staat er een antenne.
// Alleen het tabblad in beeld bestaat, dus verborgen lijsten laden geen hoesjes (isEnabled op iOS, sinds babe014).
// Met localOnly (sinds iOS 4a16bcc) alleen een hoesje dat al op het toestel staat, buiten de rij om en zonder internet.

/** Hooguit twee hoesjes tegelijk laden, en de laatste 96 in het geheugen (CoverImageCache op iOS, sinds babe014). */
private val coverImages = CoverQueue<ImageBitmap>(MainScope())

@Composable
fun CoverThumbnail(
    library: Library,
    file: String?,
    url: String?,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
    localOnly: Boolean = false,
) {
    val key = file ?: url?.let(Catalog::coverName)
    var image by remember(key) { mutableStateOf(key?.let(coverImages::cached)) }
    LaunchedEffect(key) {
        if (key == null || image != null) return@LaunchedEffect
        if (localOnly) {
            val local = library.localCover(file, url) ?: return@LaunchedEffect
            val loaded = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(local.path)?.asImageBitmap() }
            if (loaded != null) {
                coverImages.store(key, loaded)
                image = loaded
            }
            return@LaunchedEffect
        }
        image = coverImages.image(key) {
            library.cover(file, url)?.let { local ->
                withContext(Dispatchers.IO) { BitmapFactory.decodeFile(local.path)?.asImageBitmap() }
            }
        }
    }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(6.dp))
            .background(Teal.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        val current = image
        if (current != null) {
            Image(current, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            Icon(LightpodIcons.Antenna, contentDescription = null, tint = Teal)
        }
    }
}
