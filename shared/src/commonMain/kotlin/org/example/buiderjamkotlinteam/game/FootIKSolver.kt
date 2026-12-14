package org.example.buiderjamkotlinteam.game

import kotlin.math.abs
import kotlin.math.sqrt

data class JointPosition(val x: Float, val y: Float, val z: Float) {
    operator fun plus(other: JointPosition) = JointPosition(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: JointPosition) = JointPosition(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Float) = JointPosition(x * scale, y * scale, z * scale)
    fun dot(other: JointPosition) = x * other.x + y * other.y + z * other.z
    fun cross(other: JointPosition) = JointPosition(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x)
    fun length() = sqrt(dot(this))
    fun unit(): JointPosition = this * (1f / length().coerceAtLeast(.0001f))
}

data class LegSolution(val knee: JointPosition, val ankle: JointPosition)

object FootIKSolver {
    private val down = JointPosition(0f, -1f, 0f)
    private val side = JointPosition(1f, 0f, 0f)
    private val forward = JointPosition(0f, 0f, -1f)

    fun solve(hip: JointPosition, knee: JointPosition, ankle: JointPosition, target: JointPosition): LegSolution? {
        val thigh = (knee - hip).length()
        val shin = (ankle - knee).length()
        if (thigh < .001f || shin < .001f) return null
        val change = target - hip
        val desired = change.length()
        val direction = if (desired < .001f) down else change * (1f / desired)
        val reach = desired.coerceIn(abs(thigh - shin) + .0005f, thigh + shin - .0005f)
        val along = (thigh * thigh - shin * shin + reach * reach) / (2f * reach)
        val span = sqrt((thigh * thigh - along * along).coerceAtLeast(0f))
        val currentBend = knee - hip - direction * (knee - hip).dot(direction)
        val preferred = forward - direction * forward.dot(direction)
        val bend = when {
            currentBend.dot(preferred) > .0001f -> currentBend.unit()
            preferred.length() > .001f -> preferred.unit()
            else -> (side - direction * side.dot(direction)).unit()
        }
        return LegSolution(hip + direction * along + bend * span, hip + direction * reach)
    }
}

internal class FootContact {
    private var anchored = false
    private var x = 0f
    private var distance = 0f

    fun target(ankle: JointPosition, sceneDistance: Float, soleDepth: Float, influence: Float): JointPosition? {
        val currentDistance = sceneDistance - ankle.z
        if (influence < .05f || !TerrainSampler.supportsFoot(currentDistance)) {
            anchored = false
            return null
        }
        val ground = TerrainSampler.heightAt(currentDistance) + soleDepth
        val clearance = ankle.y - ground
        if (clearance > .15f) {
            anchored = false
            return null
        }
        if (!anchored && clearance < .075f) {
            x = ankle.x
            distance = currentDistance
            anchored = true
        }
        val pin = anchored && abs(distance - currentDistance) < .32f && abs(x - ankle.x) < .22f &&
            TerrainSampler.supportsFoot(distance)
        if (!pin) anchored = false
        val strength = influence * (1f - (clearance / .15f).coerceIn(0f, 1f))
        val contactX = if (pin) x else ankle.x
        val contactZ = if (pin) sceneDistance - distance else ankle.z
        val groundAtContact = TerrainSampler.heightAt(sceneDistance - contactZ) + soleDepth
        val y = ankle.y + (groundAtContact - ankle.y).coerceIn(-.24f, .32f) * strength
        return JointPosition(ankle.x + (contactX - ankle.x) * strength, y, ankle.z + (contactZ - ankle.z) * strength)
    }
}
