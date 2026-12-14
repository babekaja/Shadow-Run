package org.example.buiderjamkotlinteam
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.example.buiderjamkotlinteam.game.RunnerGame
internal enum class ViewportState { LOADING, READY, UNAVAILABLE }

@Composable
internal expect fun GameViewport(
    game: RunnerGame,
    modifier: Modifier,
    menuArtwork: String?,
    onStateChanged: (ViewportState) -> Unit,
)
@Composable expect fun rememberBestStore(): BestStore
interface BestStore { fun load():Int; fun save(score:Int) }

@Composable expect fun GameSound(game:RunnerGame)
@Composable expect fun GameArt(name:String,modifier:Modifier)
@Composable expect fun rememberProgress(): ProgressStore
interface ProgressStore {
    fun get(key:String, default:Int=0):Int
    fun put(key:String,value:Int)
}
