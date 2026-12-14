package org.example.buiderjamkotlinteam

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.window.ComposeUIViewController
import org.example.buiderjamkotlinteam.game.RunnerGame
import platform.UIKit.UIView

fun MainViewController() = ComposeUIViewController { App() }

fun MainViewController(services: IosGameServices) = ComposeUIViewController {
    CompositionLocalProvider(LocalIosGameServices provides services) {
        App()
    }
}

interface IosGameServices {
    fun supportsFilament(): Boolean
    fun createViewport(game: RunnerGame, onReady: () -> Unit, onError: (String) -> Unit): UIView
    fun createAudio(game: RunnerGame): IosGameAudio
}

interface IosGameAudio {
    fun update()
    fun close()
}

internal val LocalIosGameServices = staticCompositionLocalOf<IosGameServices?> { null }
