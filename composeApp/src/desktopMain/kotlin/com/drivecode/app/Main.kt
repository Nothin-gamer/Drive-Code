package com.drivecode.app

import androidx.compose.runtime.LaunchedEffect
import com.drivecode.app.ui.DriveCodeApp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Drive Code",
        state = rememberWindowState(size = DpSize(1240.dp, 860.dp)),
    ) {
        LaunchedEffect(Unit) {
            window.minimumSize = Dimension(880, 600)
        }
        DriveCodeApp()
    }
}
