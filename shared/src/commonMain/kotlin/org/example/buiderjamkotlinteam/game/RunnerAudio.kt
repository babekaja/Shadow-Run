package org.example.buiderjamkotlinteam.game

interface RunnerAudioTarget {
    fun effect(name: String, volume: Float)
    fun music(name: String?)
    fun collisionFeedback()
}

class RunnerAudio(private val game: RunnerGame) {
    private var state = game.state
    private var coins = game.coins
    private var hits = game.hits
    private var jumps = game.jumps
    private var slides = game.slides
    private var pickups = game.pickupCount
    private var wasAirborne = false
    private var nextStep = 0f
    private var nextMonster = 0f
    private var lastTime = game.time

    fun update(target: RunnerAudioTarget) {
        if (game.time < lastTime) {
            nextStep = 0f
            nextMonster = 0f
            wasAirborne = false
        }
        lastTime = game.time

        fun play(name: String, volume: Float = .5f) {
            if (game.soundEnabled) target.effect(name, volume)
        }

        val music = when {
            !game.musicEnabled || game.state == RunState.PAUSED || game.state == RunState.OVER -> null
            game.state == RunState.RUNNING -> "run"
            else -> "menu"
        }
        target.music(music)
        game.menuCue?.let {
            play(it.file, .44f)
            game.menuCue = null
        }
        if (state != game.state) {
            play(if (game.state == RunState.OVER) "over" else "click")
            state = game.state
        }
        if (game.state == RunState.RUNNING) {
            if (game.coins > coins) play("coin", .35f)
            if (game.hits > hits) {
                play("hit", .8f)
                if (game.vibrationEnabled) target.collisionFeedback()
            }
            if (game.jumps > jumps) play("jump")
            if (game.slides > slides) play("slide")
            if (game.pickupCount > pickups) play("reward", .65f)

            val airborne = game.jumpTime > 0f
            if (wasAirborne && !airborne) play("land")
            if (game.time >= nextStep && !airborne && game.slideTime <= 0f) {
                val step = when {
                    RunnerGame.trackAt(RunnerGame.segmentIndex(game.distance)) == Track.BRIDGE -> "wood"
                    game.biome == Biome.FOREST -> "grass"
                    else -> "step"
                }
                play(step, .22f)
                nextStep = game.time + .28f
            }
            if (game.time >= nextMonster) {
                val close = game.lead < 2.8f
                play(if (close) "heartbeat" else "monster", if (close) .8f else .27f)
                nextMonster = game.time + if (close) 1.2f else 6f
            }
            wasAirborne = airborne
        }
        coins = game.coins
        hits = game.hits
        jumps = game.jumps
        slides = game.slides
        pickups = game.pickupCount
    }

    companion object {
        val effects = listOf(
            "step", "wood", "grass", "land", "hit", "jump", "slide",
            "coin", "click", "reward", "over", "monster", "heartbeat",
            MenuCue.NAVIGATE.file, MenuCue.CONFIRM.file,
        )
        fun sourceExtension(name: String): String =
            if (name == "coin" || name == "click" || name == "heartbeat") "wav" else "ogg"
    }
}
