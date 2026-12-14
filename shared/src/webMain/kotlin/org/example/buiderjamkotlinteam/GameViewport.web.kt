package org.example.buiderjamkotlinteam

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.webgl.rememberWebGLRenderTarget
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import org.example.buiderjamkotlinteam.game.Pose
import org.example.buiderjamkotlinteam.game.RunnerAnimation
import org.example.buiderjamkotlinteam.game.RunnerAssets
import org.example.buiderjamkotlinteam.game.RunnerAtmosphere
import org.example.buiderjamkotlinteam.game.RunnerAudio
import org.example.buiderjamkotlinteam.game.RunnerAudioTarget
import org.example.buiderjamkotlinteam.game.RunnerGame
import org.example.buiderjamkotlinteam.game.RunnerScene
import org.example.buiderjamkotlinteam.game.RunnerSceneTarget
import org.example.buiderjamkotlinteam.game.SkeletonManager
import org.example.buiderjamkotlinteam.game.SkeletonPoseAccess
import org.khronos.webgl.WebGLRenderingContext

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun GameViewport(
    game: RunnerGame,
    modifier: Modifier,
    menuArtwork: String?,
    onStateChanged: (ViewportState) -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var drewFrame by remember(game) { mutableStateOf(false) }
    val texture = if (size.width > 0 && size.height > 0) rememberWebGLRenderTarget(size) else null
    val currentTexture by rememberUpdatedState(texture)
    val reportState by rememberUpdatedState(onStateChanged)

    LaunchedEffect(game) {
        val renderer = WebFilamentTarget(game)
        val scene = RunnerScene(game)
        try {
            while (true) {
                withFrameNanos { }
                val failure = runnerWebFailure(renderer.handle)
                if (failure != null) {
                    drewFrame = false
                    reportState(ViewportState.UNAVAILABLE)
                    break
                }
                val target = currentTexture ?: continue
                if (!runnerWebBegin(renderer.handle, size.width, size.height, game.highQuality)) continue
                scene.render(renderer, size.width.toFloat() / size.height)
                if (runnerWebEnd(renderer.handle)) {
                    target.render {
                        runnerWebPresent(renderer.handle, target.webGLContext)
                    }
                    if (!drewFrame) {
                        drewFrame = true
                        reportState(ViewportState.READY)
                    }
                }
            }
        } finally {
            runnerWebDestroy(renderer.handle)
        }
    }

    val measured = modifier.onSizeChanged { size = it }
    if (texture == null || !drewFrame) {
        MenuArtwork(menuArtwork, measured)
    } else {
        Image(painter = texture.painter, contentDescription = null, modifier = measured)
    }
}

private class WebFilamentTarget(private val game: RunnerGame) : RunnerSceneTarget {
    val handle = runnerWebCreate()
    private val skeletons = mutableMapOf<String, SkeletonManager>()

    init {
        for (model in RunnerAssets.models) runnerWebRegister(handle, model.name, model.path, model.instances, model.castsShadow)
        runnerWebStart(handle)
    }

    override fun objectAt(
        model: String, x: Float, y: Float, z: Float, angle: Float,
        scaleX: Float, scaleY: Float, scaleZ: Float, fitHeight: Float,
    ) = runnerWebObject(handle, model, x, y, z, angle, scaleX, scaleY, scaleZ, fitHeight)

    override fun actor(player: Boolean, name: String, pose: Pose, animation: RunnerAnimation) {
        if (!runnerWebPrepareActor(handle, player, name, RunnerAssets.characterPath(name))) return
        val skeleton = skeletons.getOrPut(name) {
            val names = buildMap {
                for (index in 0 until runnerWebBoneCount(handle, player)) {
                    runnerWebBoneName(handle, player, index)?.let { put(it, index) }
                }
            }
            val lower = runnerWebCharacterBound(handle, player, false)
            val upper = runnerWebCharacterBound(handle, player, true)
            val height = if (player) 2.05f else 2.25f
            SkeletonManager(WebBoneAccess(handle, player), names, lower, height / (upper - lower).coerceAtLeast(.1f))
        }
        val animated = runnerWebActor(
            handle, player, name, pose.x, pose.y, pose.z,
            animation.clip, animation.clipName, animation.time, animation.phase, animation.loop,
            animation.previousClip, animation.previousName, animation.previousTime,
            animation.previousPhase, animation.previousLoop, animation.blend, pose.yaw,
        )
        if (animated && game.highQuality) skeleton.apply(game.distance, game.animationTime, animation.footContact)
        runnerWebFinishActor(handle, player)
    }

    override fun camera(x: Float, y: Float, z: Float, focusX: Float, focusY: Float, focusZ: Float, verticalFov: Float) =
        runnerWebCamera(handle, x, y, z, focusX, focusY, focusZ, verticalFov)

    override fun atmosphere(atmosphere: RunnerAtmosphere) = with(atmosphere) {
        runnerWebAtmosphere(handle, red, green, blue, density, sunlight)
    }
}

private class WebBoneAccess(private val handle: Int, private val player: Boolean) : SkeletonPoseAccess {
    private val localBuffer = runnerWebBoneBuffer()
    private val worldBuffer = runnerWebBoneBuffer()

    override fun read(entity: Int, local: FloatArray, world: FloatArray): Boolean {
        if (!runnerWebReadBone(handle, player, entity, localBuffer, worldBuffer)) return false
        for (index in local.indices) {
            local[index] = localBuffer.get(index)
            world[index] = worldBuffer.get(index)
        }
        return true
    }

    override fun write(entity: Int, local: FloatArray) {
        for (index in local.indices) localBuffer.set(index, local[index])
        runnerWebWriteBone(handle, player, entity, localBuffer)
    }
}

@Composable
actual fun GameSound(game: RunnerGame) {
    LaunchedEffect(game) {
        val handle = runnerWebAudioCreate()
        val audio = RunnerAudio(game)
        val target = object : RunnerAudioTarget {
            override fun effect(name: String, volume: Float) = runnerWebAudioEffect(handle, name, volume)
            override fun music(name: String?) = runnerWebAudioMusic(handle, name)
            override fun collisionFeedback() = runnerWebVibrate()
        }
        try {
            while (true) {
                audio.update(target)
                delay(65)
            }
        } finally {
            runnerWebAudioDestroy(handle)
        }
    }
}

@Composable
actual fun rememberBestStore(): BestStore = remember {
    object : BestStore {
        private var record = 0
        override fun load() = record
        override fun save(score: Int) { record = score }
    }
}

@Composable
actual fun rememberProgress(): ProgressStore = remember {
    object : ProgressStore {
        private val values = mutableMapOf<String, Int>()
        override fun get(key: String, default: Int) = values[key] ?: default
        override fun put(key: String, value: Int) { values[key] = value }
    }
}

@Composable
actual fun GameArt(name: String, modifier: Modifier) {}

private external fun runnerWebCreate(): Int
private external fun runnerWebRegister(handle: Int, name: String, path: String, instances: Int, castsShadow: Boolean)
private external fun runnerWebAtmosphere(handle: Int, red: Float, green: Float, blue: Float, density: Float, sunlight: Float)
private external fun runnerWebStart(handle: Int)
private external fun runnerWebFailure(handle: Int): String?
private external fun runnerWebBegin(handle: Int, width: Int, height: Int, highQuality: Boolean): Boolean
private external fun runnerWebEnd(handle: Int): Boolean
private external fun runnerWebDestroy(handle: Int)
private external fun runnerWebPresent(handle: Int, context: WebGLRenderingContext)
private external fun runnerWebObject(
    handle: Int, model: String, x: Float, y: Float, z: Float, angle: Float,
    scaleX: Float, scaleY: Float, scaleZ: Float, fitHeight: Float,
)
private external fun runnerWebActor(
    handle: Int, player: Boolean, name: String, x: Float, y: Float, z: Float,
    clip: Int, clipName: String, time: Float, phase: Float, loop: Boolean,
    previous: Int, previousName: String, previousTime: Float, previousPhase: Float,
    previousLoop: Boolean, blend: Float, yaw: Float,
): Boolean
private external fun runnerWebPrepareActor(handle: Int, player: Boolean, name: String, path: String): Boolean
private external fun runnerWebFinishActor(handle: Int, player: Boolean)
private external fun runnerWebBoneCount(handle: Int, player: Boolean): Int
private external fun runnerWebBoneName(handle: Int, player: Boolean, index: Int): String?
private external fun runnerWebCharacterBound(handle: Int, player: Boolean, upper: Boolean): Float
private external fun runnerWebReadBone(handle: Int, player: Boolean, index: Int, local: WebBoneBuffer, world: WebBoneBuffer): Boolean
private external fun runnerWebWriteBone(handle: Int, player: Boolean, index: Int, local: WebBoneBuffer)
private external fun runnerWebBoneBuffer(): WebBoneBuffer
private external interface WebBoneBuffer {
    fun get(index: Int): Float
    fun set(index: Int, value: Float)
}
private external fun runnerWebCamera(
    handle: Int, x: Float, y: Float, z: Float, focusX: Float, focusY: Float, focusZ: Float, verticalFov: Float,
)
private external fun runnerWebAudioCreate(): Int
private external fun runnerWebAudioEffect(handle: Int, name: String, volume: Float)
private external fun runnerWebAudioMusic(handle: Int, name: String?)
private external fun runnerWebAudioDestroy(handle: Int)
private external fun runnerWebVibrate()
