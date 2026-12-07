package com.ecosuma.app.mobile.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MobileProgramImage(url: String?) {
    if (url == null) return
    val bitmap by produceState<Bitmap?>(initialValue = null, url) {
        value = null
        value = withContext(Dispatchers.IO) { readProgramImage(url) }
    }
    bitmap?.let {
        Image(
            bitmap = it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f).clip(MobileComponentShapes.card)
        )
    }
}

private fun readProgramImage(source: String): Bitmap? {
    val uri = runCatching { URI(source).parseServerAuthority() }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
    val connection = try {
        uri.toURL().openConnection() as? HttpsURLConnection ?: return null
    } catch (_: IOException) {
        return null
    }
    return try {
        val max = 2 * 1024 * 1024
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        if (connection.responseCode != 200 || connection.contentLength > max ||
            connection.contentType?.startsWith("image/", ignoreCase = true) != true
        ) return null
        val bytes = connection.inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                if (output.size() + size > max) return null
                output.write(buffer, 0, size)
            }
            output.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1600) sampleSize *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    } catch (_: IOException) {
        null
    } finally {
        connection.disconnect()
    }
}
