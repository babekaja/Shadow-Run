package org.example.buiderjamkotlinteam.game

internal enum class MotionState(val loop: Boolean, val legacy: Int = 0) {
    IDLE(true), WALK(true), ACCELERATE(false), DECELERATE(false), RUN(true), SPRINT(true),
    UPHILL(true), DOWNHILL(true), DODGE_LEFT(false), DODGE_RIGHT(false),
    JUMP_START(false, 1), JUMP_AIR(false, 1), JUMP_LONG(false, 1), JUMP_LAND(false, 1),
    SLIDE_START(false, 2), SLIDE_LOOP(true, 2), SLIDE_EXIT(false, 2),
    STUMBLE(false), RECOVERY(false), FALLING(false, 1), DEATH(false), VICTORY(false),
    MONSTER_RUN(true), MONSTER_SPRINT(true), MONSTER_JUMP(false, 1), MONSTER_CROUCH(false, 2),
    MONSTER_REACH(false), MONSTER_ROAR(false), MONSTER_CAPTURE(false);

    val clipName = "SR_$name"

    fun modularClip(): String = when (this) {
        IDLE, JUMP_START, JUMP_AIR, JUMP_LONG, JUMP_LAND, FALLING -> "Idle_Neutral"
        WALK, DECELERATE, RECOVERY -> "Walk"
        DODGE_LEFT -> "Run_Left"
        DODGE_RIGHT -> "Run_Right"
        SLIDE_START, SLIDE_LOOP, SLIDE_EXIT -> "Roll"
        STUMBLE -> "HitRecieve"
        DEATH -> "Death"
        VICTORY -> "Wave"
        else -> "Run"
    }
}

data class RunnerAnimation(
    val clip: Int,
    val clipName: String,
    val time: Float,
    val phase: Float,
    val loop: Boolean,
    val previousClip: Int,
    val previousName: String,
    val previousTime: Float,
    val previousPhase: Float,
    val previousLoop: Boolean,
    val blend: Float,
    val footContact: Float,
)

internal class CharacterAnimationController(private val monster: Boolean) {
    private var character = ""
    private var state = MotionState.IDLE
    private var previousState = state
    private var time = 0f
    private var phase = -1f
    private var previousTime = 0f
    private var previousPhase = -1f
    private var blend = 1f
    private var lastClock = 0f
    private var footContact = 0f
    private var lastSpeed = 0f
    private var lastLead = 0f

    fun update(name: String, game: RunnerGame, pose: Pose): RunnerAnimation {
        val clock = game.animationTime
        val delta = (clock - lastClock).coerceIn(0f, .1f)
        val desired = select(game, pose)
        if (character != name || clock < lastClock) {
            character = name
            state = desired
            previousState = desired
            time = 0f
            previousTime = 0f
            phase = -1f
            previousPhase = -1f
            blend = 1f
            footContact = 0f
        } else if (desired != state) {
            previousState = state
            previousTime = time
            previousPhase = phase
            val keepStride = isGait(state) && isGait(desired)
            state = desired
            if (!keepStride) time = 0f
            blend = 0f
        }
        val pace = when (state) {
            MotionState.RUN, MotionState.UPHILL, MotionState.DOWNHILL -> (game.speed / 9.5f).coerceIn(.65f, 1.55f)
            MotionState.SPRINT, MotionState.MONSTER_SPRINT -> (game.speed / 13.5f).coerceIn(.75f, 1.55f)
            MotionState.MONSTER_RUN -> (game.speed / 8.8f).coerceIn(.65f, 1.55f)
            else -> 1f
        }
        time += delta * pace
        phase = playerPhase(game)
        if (previousState.loop && previousPhase < 0f) previousTime += delta * pace
        val blendRate = if (state == MotionState.STUMBLE || state == MotionState.JUMP_START) 16f else 10f
        blend = (blend + delta * blendRate).coerceAtMost(1f)
        val groundTarget = if (pose.jump <= .035f && !pose.slide && game.state != RunState.OVER) 1f else 0f
        val change = delta * if (groundTarget == 1f) 6f else 14f
        footContact += (groundTarget - footContact).coerceIn(-change, change)
        lastClock = clock
        lastSpeed = game.speed
        lastLead = game.lead
        val ual = name != "rosie" && game.ualAnimations
        val oldIndex = if (name == "rosie") 0 else previousState.legacy + if (ual) 3 else 0
        val index = if (name == "rosie") 0 else state.legacy + if (ual) 3 else 0
        val alpha = blend * blend * (3f - 2f * blend)
        val modular = name.startsWith("quaternius-")
        return RunnerAnimation(
            index, if (modular) state.modularClip() else state.clipName, time, phase, state.loop,
            oldIndex, if (modular) previousState.modularClip() else previousState.clipName,
            previousTime, previousPhase, previousState.loop, alpha, if (modular) 0f else footContact,
        )
    }

    private fun select(game: RunnerGame, pose: Pose): MotionState {
        when (game.state) {
            RunState.MENU -> return MotionState.IDLE
            RunState.PAUSED -> return state
            RunState.OVER -> return if (monster) {
                if (game.ending == RunEnding.CAPTURE) MotionState.MONSTER_CAPTURE else MotionState.MONSTER_ROAR
            } else if (game.ending == RunEnding.FALL && (state != MotionState.FALLING || time < .65f) && state != MotionState.DEATH) {
                MotionState.FALLING
            } else {
                MotionState.DEATH
            }
            RunState.RUNNING -> Unit
        }
        if (monster) {
            return when {
                pose.slide -> MotionState.MONSTER_CROUCH
                pose.jump > .06f -> MotionState.MONSTER_JUMP
                game.lead < 1.6f -> MotionState.MONSTER_REACH
                game.lead > 4.2f && game.time > 2f && game.time % 8f < .18f -> MotionState.MONSTER_ROAR
                game.lead - lastLead > .1f && game.time > 2f -> MotionState.MONSTER_ROAR
                state == MotionState.MONSTER_ROAR && time < .48f -> state
                game.speed > 12f || game.lead < 2.8f -> MotionState.MONSTER_SPRINT
                else -> MotionState.MONSTER_RUN
            }
        }
        if (game.jumpTime > 0f) {
            if (game.jumpTime > CharacterPhysics.JUMP_DURATION - .13f) return MotionState.JUMP_START
            return if (state == MotionState.JUMP_LONG || RunnerGame.trackAt(RunnerGame.segmentIndex(game.distance + 2f)) == Track.GAP) {
                MotionState.JUMP_LONG
            } else {
                MotionState.JUMP_AIR
            }
        }
        if (game.slideTime > 0f) {
            return when {
                game.slideTime > CharacterPhysics.SLIDE_DURATION - .12f -> MotionState.SLIDE_START
                game.slideTime < .16f -> MotionState.SLIDE_EXIT
                else -> MotionState.SLIDE_LOOP
            }
        }
        val sinceImpact = game.time - game.lastImpact
        if (sinceImpact < .28f) return MotionState.STUMBLE
        if (sinceImpact < .55f) return MotionState.RECOVERY
        if (game.time - game.lastLanding < .16f) return MotionState.JUMP_LAND
        val lateral = CharacterPhysics.lateralDirection(pose.x, game.lane)
        if (lateral < 0 || state == MotionState.DODGE_LEFT && time < .18f && lateral == 0) return MotionState.DODGE_LEFT
        if (lateral > 0 || state == MotionState.DODGE_RIGHT && time < .18f && lateral == 0) return MotionState.DODGE_RIGHT
        if (game.time - game.lastReward < .42f) return MotionState.VICTORY
        if (game.time < .25f || game.targetSpeed - game.speed > .55f || state == MotionState.ACCELERATE && time < .24f) return MotionState.ACCELERATE
        if (game.speed - game.targetSpeed > .55f || lastSpeed - game.speed > .5f || state == MotionState.DECELERATE && time < .22f) return MotionState.DECELERATE
        val slope = TerrainSampler.slopeAt(game.distance)
        return when {
            slope > 0f -> MotionState.UPHILL
            slope < 0f -> MotionState.DOWNHILL
            game.speed >= 12.5f -> MotionState.SPRINT
            game.speed < 4f -> MotionState.WALK
            else -> MotionState.RUN
        }
    }

    private fun playerPhase(game: RunnerGame): Float {
        if (monster) return -1f
        val jump = CharacterPhysics.JUMP_DURATION - game.jumpTime
        val slide = CharacterPhysics.SLIDE_DURATION - game.slideTime
        return when (state) {
            MotionState.JUMP_START -> jump / .13f
            MotionState.JUMP_AIR, MotionState.JUMP_LONG -> (jump - .13f) / (CharacterPhysics.JUMP_DURATION - .13f)
            MotionState.JUMP_LAND -> (game.time - game.lastLanding) / .16f
            MotionState.SLIDE_START -> slide / .12f
            MotionState.SLIDE_EXIT -> (.16f - game.slideTime) / .16f
            else -> return -1f
        }.coerceIn(0f, 1f)
    }

    private fun isGait(state: MotionState) = state.loop && state != MotionState.IDLE && state != MotionState.SLIDE_LOOP
}
