package com.drivecode.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.drivecode.app.platform.AndroidApp
import com.drivecode.app.ui.DriveCodeApp

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AndroidApp.context = applicationContext
        enableEdgeToEdge()
        setContent {
            DriveCodeApp()
        }
    }
}
