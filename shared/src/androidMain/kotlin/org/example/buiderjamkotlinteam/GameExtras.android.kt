package org.example.buiderjamkotlinteam

import android.content.Context
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Vibrator
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.example.buiderjamkotlinteam.game.*

@Composable actual fun rememberProgress():ProgressStore{
    val context=LocalContext.current
    return remember(context){
        val p=context.getSharedPreferences("shadow-v2",Context.MODE_PRIVATE)
        object:ProgressStore{
            override fun get(key:String,default:Int)=p.getInt(key,default)
            override fun put(key:String,value:Int){p.edit().putInt(key,value).apply()}
        }
    }
}

@Composable actual fun GameArt(name:String,modifier:Modifier){
    val context=LocalContext.current
    val bitmap=remember(name){runCatching{context.assets.open("shadow/$name.png").use{BitmapFactory.decodeStream(it).asImageBitmap()}}.getOrNull()}
    bitmap?.let{Image(it,contentDescription=null,modifier=modifier)}
}

@Composable
actual fun GameSound(game: RunnerGame) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(game, context, lifecycle) {
        val effectAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val musicAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val sound = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(effectAttributes).build()
        val readySamples = mutableSetOf<Int>()
        sound.setOnLoadCompleteListener { _, sample, status ->
            if (status == 0) readySamples.add(sample)
            else Log.w("ShadowRunAudio", "SoundPool sample $sample failed to load ($status)")
        }
        val ids = RunnerAudio.effects.mapNotNull { name ->
            runCatching {
                context.assets.openFd("shadow/audio/$name.${RunnerAudio.sourceExtension(name)}").use {
                    val sample = sound.load(it, 1)
                    check(sample != 0)
                    name to sample
                }
            }.onFailure { Log.w("ShadowRunAudio", "Could not load $name", it) }.getOrNull()
        }.toMap()
        var effectsPlaying = false
        fun stopEffects() {
            if (!effectsPlaying) return
            sound.autoPause()
            effectsPlaying = false
        }
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        var musicPlayer: MediaPlayer? = null
        var musicKey: String? = null
        var retryMusicAt = 0L
        fun releaseMusic() {
            val player = musicPlayer
            musicPlayer = null
            player?.release()
        }
        fun musicFailed(player: MediaPlayer) {
            if (player !== musicPlayer) return
            releaseMusic()
            retryMusicAt = SystemClock.elapsedRealtime() + 2_000
        }
        val target = object : RunnerAudioTarget {
            override fun effect(name: String, volume: Float) {
                val sample = ids[name] ?: return
                if (sample !in readySamples) return
                if (sound.play(sample, volume, volume, 1, 0, 1f) != 0) effectsPlaying = true
            }

            override fun music(name: String?) {
                if (name == musicKey && (name == null || musicPlayer != null || SystemClock.elapsedRealtime() < retryMusicAt)) return
                releaseMusic()
                musicKey = name
                retryMusicAt = 0L
                if (name == null) return
                val player = MediaPlayer()
                musicPlayer = player
                try {
                    player.setAudioAttributes(musicAttributes)
                    player.setOnErrorListener { failed, what, extra ->
                        Log.w("ShadowRunAudio", "MediaPlayer failed for $name ($what, $extra)")
                        musicFailed(failed)
                        true
                    }
                    player.setOnPreparedListener { prepared ->
                        if (prepared === musicPlayer) {
                            try {
                                prepared.isLooping = true
                                prepared.setVolume(.28f, .28f)
                                prepared.start()
                            } catch (error: IllegalStateException) {
                                Log.w("ShadowRunAudio", "Could not start $name", error)
                                musicFailed(prepared)
                            }
                        }
                    }
                    context.assets.openFd("shadow/audio/$name.ogg").use {
                        player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                    }
                    player.prepareAsync()
                } catch (error: Exception) {
                    Log.w("ShadowRunAudio", "Could not prepare $name", error)
                    musicFailed(player)
                }
            }

            override fun collisionFeedback() {
                runCatching { vibrator?.vibrate(100L) }
            }
        }
        val audio = RunnerAudio(game)
        val handler = Handler(Looper.getMainLooper())
        val task = object : Runnable {
            override fun run() {
                if (!game.soundEnabled) stopEffects()
                audio.update(target)
                handler.postDelayed(this, 65)
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> handler.post(task)
                Lifecycle.Event.ON_PAUSE -> {
                    handler.removeCallbacks(task)
                    target.music(null)
                    stopEffects()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            handler.removeCallbacks(task)
            releaseMusic()
            sound.release()
        }
    }
}
