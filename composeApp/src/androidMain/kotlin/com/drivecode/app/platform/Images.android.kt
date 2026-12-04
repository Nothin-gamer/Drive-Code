package com.drivecode.app.platform

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import com.drivecode.app.model.ImageAttachment
import com.drivecode.app.model.MAX_IMAGE_BASE64
import com.drivecode.app.model.newId
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
actual fun rememberImagePicker(onPicked: (List<ImageAttachment>) -> Unit): () -> Unit {
    val current = rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val picked = uris.mapNotNull { uri -> readImage(uri) }
        if (picked.isNotEmpty()) current.value(picked)
    }
    return { launcher.launch("image/*") }
}

private fun readImage(uri: Uri): ImageAttachment? = runCatching {
    val context = AndroidApp.context
    val raw = context.contentResolver.openInputStream(uri)?.use { stream -> stream.readBytes() }
        ?: return@runCatching null
    val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@runCatching null
    val scaled = scaleDown(bitmap, MAX_IMAGE_EDGE)
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
    if (scaled !== bitmap) scaled.recycle()
    bitmap.recycle()

    val base64 = android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    if (base64.length > MAX_IMAGE_BASE64) return@runCatching null
    ImageAttachment(
        id = newId("img"),
        mimeType = "image/jpeg",
        base64 = base64,
        name = uri.lastPathSegment?.substringAfterLast('/') ?: "image",
    )
}.getOrNull()

private fun scaleDown(bitmap: Bitmap, maxEdge: Int): Bitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= maxEdge) return bitmap
    val ratio = maxEdge.toFloat() / longest
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * ratio).toInt().coerceAtLeast(1),
        (bitmap.height * ratio).toInt().coerceAtLeast(1),
        true,
    )
}

private const val MAX_IMAGE_EDGE = 1600

actual suspend fun readClipboardImage(): ImageAttachment? = withContext(Dispatchers.IO) {
    val context = AndroidApp.context
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = manager?.primaryClip
    if (clip == null || !clip.description.hasMimeType("image/*")) return@withContext null
    val uri = clip.getItemAt(0).uri ?: return@withContext null
    readImage(uri)
}
