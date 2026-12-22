package com.fajarnuha.skil

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.fajarnuha.skil.data.FileSkillRepository
import com.fajarnuha.skil.ui.AppState
import com.fajarnuha.skil.ui.SkilTheme
import java.awt.Desktop
import java.awt.Dimension

/** Set by the launcher of a packaged app, null when running from source. */
private val version: String? = System.getProperty("jpackage.app-version")

fun main() {
    System.setProperty("apple.awt.application.name", "Skil")
    System.setProperty("apple.awt.application.appearance", "system")
    application {
        val scope = rememberCoroutineScope()
        val state = remember { AppState(FileSkillRepository(), scope) }
        val searchFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.APP_QUIT_HANDLER)) return@LaunchedEffect
            // ⌘Q skips onCloseRequest and would drop unsaved edits.
            Desktop.getDesktop().setQuitHandler { _, response ->
                if (state.file?.dirty == true) {
                    response.cancelQuit()
                    state.guarded(::exitApplication)
                } else response.performQuit()
            }
        }
        Window(
            onCloseRequest = { state.guarded(::exitApplication) },
            state = rememberWindowState(size = DpSize(1180.dp, 780.dp)),
            title = "Skil",
            onPreviewKeyEvent = { state.handleShortcut(it, searchFocus) },
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(960, 600)
                // Let the content run under the macOS title bar; other systems ignore these.
                window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
                window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
                window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
            }
            SkilTheme { App(state, searchFocus, version) }
        }
    }
}
