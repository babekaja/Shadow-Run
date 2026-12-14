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
internal actual fun GameViewport(
    game: RunnerGame,
    modifier: Modifier,
    menuArtwork: String?,
    onStateChanged: (ViewportState) -> Unit,
) {
    val services = LocalIosGameServices.current
    val failure = remember(game, services) { mutableStateOf(false) }
    val reportState by rememberUpdatedState(onStateChanged)

    if (services == null || !services.supportsFilament() || failure.value) {
        LaunchedEffect(Unit) { reportState(ViewportState.UNAVAILABLE) }
        MenuArtwork(menuArtwork, modifier)
    } else {
        UIKitView(
            factory = {
                services.createViewport(
                    game,
                    onReady = { reportState(ViewportState.READY) },
                    onError = { failure.value = true },
                )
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
