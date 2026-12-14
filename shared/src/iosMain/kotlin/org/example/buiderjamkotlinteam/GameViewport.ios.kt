package org.example.buiderjamkotlinteam

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.coroutines.delay
import kotlinx.cinterop.ExperimentalForeignApi
import org.example.buiderjamkotlinteam.game.RunnerGame

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
@Composable
actual fun GameViewport(game: RunnerGame, modifier: Modifier, menuArtwork: String?, onError: (String) -> Unit) {
    val services = LocalIosGameServices.current
    val failure = remember(game, services) { mutableStateOf(false) }
    val reportError by rememberUpdatedState(onError)

    if (services == null || !services.supportsFilament() || failure.value) {
        FallbackScene(game, modifier, menuArtwork)
    } else {
        UIKitView(
            factory = {
                services.createViewport(game) { message ->
                    failure.value = true
                    reportError(message)
                }
            },
            modifier = modifier,
            properties = UIKitInteropProperties(interactionMode = null),
        )
    }
}

@Composable actual fun rememberBestStore():BestStore=remember{object:BestStore{private var record=0;override fun load()=record;override fun save(score:Int){record=score}}}

@Composable
actual fun GameSound(game: RunnerGame) {
    val services = LocalIosGameServices.current
    LaunchedEffect(game, services) {
        val audio = services?.createAudio(game) ?: return@LaunchedEffect
        try {
            while (true) {
                audio.update()
                delay(65)
            }
        } finally {
            audio.close()
        }
    }
}

@Composable actual fun GameArt(name:String,modifier:Modifier){}
@Composable actual fun rememberProgress():ProgressStore=remember{object:ProgressStore{
    private val values=mutableMapOf<String,Int>()
    override fun get(key:String,default:Int)=values[key]?:default
    override fun put(key:String,value:Int){values[key]=value}
}}
