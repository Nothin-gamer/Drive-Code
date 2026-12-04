package com.drivecode.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.drivecode.app.model.ImageAttachment
import com.drivecode.app.model.MAX_IMAGE_BASE64
import com.drivecode.app.model.newId
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext

@Composable
actual fun rememberImagePicker(onPicked: (List<ImageAttachment>) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            val files = withContext(Dispatchers.Swing) {
                val chooser = JFileChooser().apply {
                    isMultiSelectionEnabled = true
                    fileFilter = FileNameExtensionFilter("Images", "png", "jpg", "jpeg", "webp", "gif")
                }
                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                    chooser.selectedFiles.toList()
                } else {
                    emptyList()
                }
            }
            val picked = files.mapNotNull { file -> readImageFile(file) }
            if (picked.isNotEmpty()) onPicked(picked)
        }
    }
}

private fun readImageFile(file: File): ImageAttachment? = runCatching {
    val base64 = Base64.getEncoder().encodeToString(file.readBytes())
    if (base64.length > MAX_IMAGE_BASE64) return@runCatching null
    val mime = when (file.extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/png"
    }
    ImageAttachment(id = newId("img"), mimeType = mime, base64 = base64, name = file.name)
}.getOrNull()

actual suspend fun readClipboardImage(): ImageAttachment? = withContext(Dispatchers.Swing) {
    runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) return@runCatching null
        val image = clipboard.getData(DataFlavor.imageFlavor) as? Image ?: return@runCatching null
        val width = image.getWidth(null)
        val height = image.getHeight(null)
        if (width <= 0 || height <= 0) return@runCatching null

        val buffered = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        buffered.createGraphics().apply {
            drawImage(image, 0, 0, null)
            dispose()
        }
        val out = ByteArrayOutputStream()
        ImageIO.write(buffered, "png", out)
        val base64 = Base64.getEncoder().encodeToString(out.toByteArray())
        if (base64.length > MAX_IMAGE_BASE64) return@runCatching null
        ImageAttachment(
            id = newId("img"),
            mimeType = "image/png",
            base64 = base64,
            name = "clipboard.png",
        )
    }.getOrNull()
}
