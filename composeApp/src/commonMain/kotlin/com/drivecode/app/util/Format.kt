package com.drivecode.app.util

/** Short label for an attachment size, e.g. "840 KB" or "1.4 MB". */
fun formatBytes(bytes: Int): String {
    val kb = bytes / 1024.0
    return if (kb >= 1024) {
        val mb = (kb / 1024.0 * 10).toInt() / 10.0
        "$mb MB"
    } else {
        val rounded = (kb * 10).toInt() / 10.0
        "$rounded KB"
    }
}
