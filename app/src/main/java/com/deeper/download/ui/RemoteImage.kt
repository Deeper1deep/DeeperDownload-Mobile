package com.deeper.download.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.deeper.download.engine.Http
import com.deeper.download.engine.Io
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private const val MAX_IMAGE_BYTES = 3L * 1024 * 1024
private const val MAX_IMAGE_WIDTH = 1024

private suspend fun fetchImage(client: OkHttpClient, url: String): ImageBitmap? = withContext(Io.dispatcher) {
    try {
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body ?: return@use null
            val bytes = body.source().let { src ->
                src.request(MAX_IMAGE_BYTES)
                src.buffer.readByteArray(minOf(src.buffer.size, MAX_IMAGE_BYTES))
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= MAX_IMAGE_WIDTH) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.asImageBitmap()
        }
    } catch (e: Exception) {
        null
    }
}

/** A thumbnail loaded from the web. Shows nothing while loading or if it fails, so no placeholder promises an image. */
@Composable
fun RemoteImage(url: String, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val client = remember { Http.newClient() }
    var image by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) { image = fetchImage(client, url) }
    image?.let { Image(it, contentDescription = contentDescription, modifier = modifier, contentScale = ContentScale.Crop) }
}
