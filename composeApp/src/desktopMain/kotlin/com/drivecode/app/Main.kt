package com.drivecode.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.drivecode.app.chat.ChatController
import com.drivecode.app.model.ImageAttachment
import com.drivecode.app.model.MAX_IMAGE_BASE64
import com.drivecode.app.model.newId
import com.drivecode.app.ui.DriveCodeApp
import java.awt.Dimension
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.awt.dnd.DropTargetListener
import java.io.File
import java.util.Base64

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Drive Code",
        state = rememberWindowState(size = DpSize(1240.dp, 860.dp)),
    ) {
        val controller = remember { ChatController() }
        LaunchedEffect(Unit) {
            window.minimumSize = Dimension(880, 600)
            installFileDrop(window, controller)
        }
        DriveCodeApp(controller)
    }
}

/** Dropping an image attaches it to the next prompt; dropping a folder opens it. */
private fun installFileDrop(window: ComposeWindow, controller: ChatController) {
    val listener = object : DropTargetListener {
        override fun dragEnter(dtde: DropTargetDragEvent) = decide(dtde)

        override fun dragOver(dtde: DropTargetDragEvent) = decide(dtde)

        override fun dropActionChanged(dtde: DropTargetDragEvent) = decide(dtde)

        override fun dragExit(dte: DropTargetEvent) = Unit

        override fun drop(dtde: DropTargetDropEvent) {
            try {
                dtde.acceptDrop(DnDConstants.ACTION_COPY)
                val transfer = dtde.transferable.getTransferData(DataFlavor.javaFileListFlavor)
                val files = (transfer as? List<*>)?.filterIsInstance<File>().orEmpty()
                val images = files
                    .filter { file -> file.isFile && file.extension.lowercase() in IMAGE_EXTENSIONS }
                    .mapNotNull { file -> readDroppedImage(file) }
                if (images.isNotEmpty()) controller.addDraftImages(images)
                files.firstOrNull { file -> file.isDirectory }?.let { folder ->
                    controller.setWorkspace(folder.absolutePath)
                }
                dtde.dropComplete(true)
            } catch (_: Throwable) {
                dtde.dropComplete(false)
            }
        }

        private fun decide(dtde: DropTargetDragEvent) {
            if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                dtde.acceptDrag(DnDConstants.ACTION_COPY)
            } else {
                dtde.rejectDrag()
            }
        }
    }
    window.contentPane.dropTarget =
        DropTarget(window.contentPane, DnDConstants.ACTION_COPY, listener)
}

private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif")

private fun readDroppedImage(file: File): ImageAttachment? = runCatching {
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
