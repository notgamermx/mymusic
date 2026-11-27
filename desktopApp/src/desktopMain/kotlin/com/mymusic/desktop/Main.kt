package com.mymusic.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.mymusic.shared.ui.MyMusicApp

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "MyMusic",
        state = rememberWindowState(width = 1000.dp, height = 720.dp)
    ) {
        MyMusicApp()
    }
}
