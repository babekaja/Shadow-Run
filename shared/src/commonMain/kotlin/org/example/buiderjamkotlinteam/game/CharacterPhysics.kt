package org.example.buiderjamkotlinteam.game

import kotlin.math.abs

internal object CharacterPhysics {
    const val JUMP_DURATION = .92f
    const val SLIDE_DURATION = .82f
    private const val JUMP_APEX = 1.6f
    private const val GRAVITY = 8f * JUMP_APEX / (JUMP_DURATION * JUMP_DURATION)

    fun jumpHeight(remaining: Float): Float {
        val phase = remaining.coerceIn(0f, JUMP_DURATION)
        return .5f * GRAVITY * phase * (JUMP_DURATION - phase)
    }

    fun verticalSpeed(remaining: Float): Float {
        val phase = remaining.coerceIn(0f, JUMP_DURATION)
        return if (phase == 0f) 0f else GRAVITY * (phase - JUMP_DURATION / 2f)
    }

    fun speedTowards(current: Float, target: Float, elapsed: Float): Float =
        current + (target - current).coerceIn(-6f * elapsed, 5f * elapsed)

    fun fallDistance(elapsed: Float): Float {
        val time = elapsed.coerceIn(0f, .8f)
        return .5f * GRAVITY * time * time
    }

    fun heightDuringSlide(remaining: Float): Float {
        val entry = ((SLIDE_DURATION - remaining) / .12f).coerceIn(0f, 1f)
        val exit = (remaining / .14f).coerceIn(0f, 1f)
        return 2.05f - 1.47f * minOf(entry, exit)
    }

    fun intersects(hazard: Hazard, jumpHeight: Float, slideRemaining: Float): Boolean = when (hazard) {
        Hazard.HIGH -> jumpHeight + heightDuringSlide(slideRemaining) > 1.12f
        Hazard.CRATE -> true
        Hazard.LOG -> jumpHeight < .85f
        Hazard.LOW -> jumpHeight < .75f
    }

    fun lateralDirection(x: Float, lane: Int): Int {
        val remaining = lane * 2f - x
        return if (abs(remaining) < .58f) 0 else if (remaining < 0f) -1 else 1
    }
}

object TerrainSampler {
    private const val TILE_LENGTH = 10f

    fun heightAt(distance: Float): Float {
        val index = RunnerGame.segmentIndex(distance)
        val offset = distance - index * TILE_LENGTH
        return when (RunnerGame.trackAt(index)) {
            Track.UP -> .5f + offset * .2f
            Track.DOWN -> 2.5f - offset * .2f
            else -> .5f
        }
    }

    fun slopeAt(distance: Float): Float = when (RunnerGame.trackAt(RunnerGame.segmentIndex(distance))) {
        Track.UP -> .2f
        Track.DOWN -> -.2f
        else -> 0f
    }

    fun supportsFoot(distance: Float): Boolean {
        val index = RunnerGame.segmentIndex(distance)
        return RunnerGame.trackAt(index) != Track.GAP || distance - index * TILE_LENGTH !in 3.65f..6.35f
    }
}
