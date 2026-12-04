package com.drivecode.app.platform

import androidx.compose.runtime.Composable
import com.drivecode.app.model.ImageAttachment

/** Returns an action that opens the system picker for one or more images. */
@Composable
expect fun rememberImagePicker(onPicked: (List<ImageAttachment>) -> Unit): () -> Unit

/** Reads a screenshot or copied image from the system clipboard, or null. */
expect suspend fun readClipboardImage(): ImageAttachment?
