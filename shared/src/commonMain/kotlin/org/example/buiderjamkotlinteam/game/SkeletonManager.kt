package org.example.buiderjamkotlinteam.game

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

interface SkeletonPoseAccess {
    fun read(entity: Int, local: FloatArray, world: FloatArray): Boolean
    fun write(entity: Int, local: FloatArray)
}

class SkeletonManager(
    private val access: SkeletonPoseAccess,
    entities: Map<String, Int>,
    baseY: Float,
    scale: Float,
) {
    private val mapping = BoneMapping(entities)
    private val local = FloatArray(16)
    private val world = FloatArray(16)
    private val left = mapping.left?.let { Leg(it, soleDepth(it, baseY, scale)) }
    private val right = mapping.right?.let { Leg(it, soleDepth(it, baseY, scale)) }
    private var previousTime = 0f
    private var correction = 0f

    fun apply(sceneDistance: Float, clock: Float, influence: Float) {
        val elapsed = (clock - previousTime).coerceIn(0f, .1f)
        previousTime = clock
        left?.sample(sceneDistance, influence)
        right?.sample(sceneDistance, influence)
        val desired = if (influence > .05f) maxOf(left?.overreach() ?: 0f, right?.overreach() ?: 0f) else 0f
        correction += (desired.coerceAtMost(.12f) - correction) * (elapsed * 13f).coerceAtMost(1f)
        if (correction > .001f) mapping.pelvis?.let { lowerPelvis(it, correction) }
        left?.apply(sceneDistance)
        right?.apply(sceneDistance)
    }

    private inner class Leg(private val bones: LegBones, private val soleDepth: Float) {
        private val contact = FootContact()
        private var desired: JointPosition? = null

        fun sample(distance: Float, influence: Float) {
            val ankle = position(bones.ankle)
            desired = ankle?.let { contact.target(it, distance, soleDepth, influence) }
        }

        fun overreach(): Float {
            val target = desired ?: return 0f
            val hip = position(bones.thigh) ?: return 0f
            val knee = position(bones.shin) ?: return 0f
            val ankle = position(bones.ankle) ?: return 0f
            return ((target - hip).length() - (hip - knee).length() - (knee - ankle).length()).coerceAtLeast(0f)
        }

        fun apply(distance: Float) {
            val target = desired ?: return
            val hip = position(bones.thigh) ?: return
            val knee = position(bones.shin) ?: return
            val ankle = position(bones.ankle) ?: return
            val result = FootIKSolver.solve(hip, knee, ankle, target) ?: return
            rotateToward(bones.thigh, knee - hip, result.knee - hip)
            val correctedKnee = position(bones.shin) ?: return
            val correctedAnkle = position(bones.ankle) ?: return
            rotateToward(bones.shin, correctedAnkle - correctedKnee, result.ankle - correctedKnee)
            val toes = bones.toes ?: return
            val foot = position(bones.ankle) ?: return
            val toesPosition = position(toes) ?: return
            val slope = TerrainSampler.slopeAt(distance - foot.z)
            if (slope == 0f || (target - ankle).length() < .005f) return
            val line = toesPosition - foot
            rotateToward(bones.ankle, line, JointPosition(line.x, line.y - line.z * slope, line.z), .18f)
        }
    }

    private fun soleDepth(bones: LegBones, baseY: Float, scale: Float): Float =
        (((position(bones.ankle)?.y ?: baseY) - baseY) * scale).coerceIn(.06f, .25f)

    private fun position(entity: Int): JointPosition? =
        if (access.read(entity, local, world)) JointPosition(world[12], world[13], world[14]) else null

    private fun rotateToward(entity: Int, from: JointPosition, to: JointPosition, limit: Float = 1.3f) {
        val initial = from.unit()
        val final = to.unit()
        val axis = initial.cross(final)
        val sine = axis.length()
        if (sine < .001f || !access.read(entity, local, world)) return
        val angle = atan2(sine, initial.dot(final)).coerceAtMost(limit)
        val localAxis = relativeToParent(axis * (1f / sine)).unit()
        val c = cos(angle)
        val s = sin(angle)
        for (column in 0..2) {
            val original = vector(local, column)
            val rotated = original * c + localAxis.cross(original) * s + localAxis * (localAxis.dot(original) * (1f - c))
            val index = column * 4
            local[index] = rotated.x
            local[index + 1] = rotated.y
            local[index + 2] = rotated.z
        }
        access.write(entity, local)
    }

    private fun lowerPelvis(entity: Int, amount: Float) {
        if (!access.read(entity, local, world)) return
        val parentScale = vector(world, 0).length() / vector(local, 0).length().coerceAtLeast(.0001f)
        val displacement = relativeToParent(JointPosition(0f, -amount, 0f)) * (1f / parentScale.coerceAtLeast(.0001f))
        local[12] += displacement.x
        local[13] += displacement.y
        local[14] += displacement.z
        access.write(entity, local)
    }

    private fun relativeToParent(axis: JointPosition): JointPosition =
        vector(local, 0).unit() * vector(world, 0).unit().dot(axis) +
            vector(local, 1).unit() * vector(world, 1).unit().dot(axis) +
            vector(local, 2).unit() * vector(world, 2).unit().dot(axis)

    private fun vector(matrix: FloatArray, column: Int): JointPosition {
        val i = column * 4
        return JointPosition(matrix[i], matrix[i + 1], matrix[i + 2])
    }
}
