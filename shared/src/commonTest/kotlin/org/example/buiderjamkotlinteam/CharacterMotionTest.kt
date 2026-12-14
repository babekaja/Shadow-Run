package org.example.buiderjamkotlinteam

import org.example.buiderjamkotlinteam.game.CharacterAnimationController
import org.example.buiderjamkotlinteam.game.CharacterPhysics
import org.example.buiderjamkotlinteam.game.FootIKSolver
import org.example.buiderjamkotlinteam.game.JointPosition
import org.example.buiderjamkotlinteam.game.MotionState
import org.example.buiderjamkotlinteam.game.Move
import org.example.buiderjamkotlinteam.game.RunnerGame
import org.example.buiderjamkotlinteam.game.TerrainSampler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CharacterMotionTest {
    @Test
    fun ballisticJumpHasOppositeTakeoffAndLandingSpeeds() {
        val duration = CharacterPhysics.JUMP_DURATION
        assertEquals(0f, CharacterPhysics.jumpHeight(duration), .0001f)
        assertEquals(1.6f, CharacterPhysics.jumpHeight(duration / 2), .0001f)
        assertTrue(CharacterPhysics.verticalSpeed(duration) > 0f)
        assertTrue(CharacterPhysics.verticalSpeed(.01f) < 0f)
        assertEquals(0f, CharacterPhysics.jumpHeight(0f), .0001f)
    }

    @Test
    fun groundedLegUsesAForwardKneeWithoutStretching() {
        val hip = JointPosition(0f, 1.8f, 0f)
        val knee = JointPosition(0f, .95f, .14f)
        val ankle = JointPosition(0f, .1f, 0f)
        val target = JointPosition(.03f, .34f, -.08f)
        val solved = assertNotNull(FootIKSolver.solve(hip, knee, ankle, target))
        assertTrue(solved.knee.z < solved.ankle.z)
        assertEquals((knee - hip).length(), (solved.knee - hip).length(), .0001f)
        assertEquals((ankle - knee).length(), (solved.ankle - solved.knee).length(), .0001f)
        assertEquals(target.y, solved.ankle.y, .0001f)
    }

    @Test
    fun feetSampleTheRampAndDoNotAttachAcrossAHole() {
        assertEquals(1.5f, TerrainSampler.heightAt(105f), .0001f)
        assertEquals(1.5f, TerrainSampler.heightAt(115f), .0001f)
        assertEquals(.2f, TerrainSampler.slopeAt(105f), .0001f)
        assertTrue(TerrainSampler.supportsFoot(81f))
        assertTrue(!TerrainSampler.supportsFoot(85f))
    }

    @Test
    fun jumpTransitionsAndPauseKeepTheCurrentPose() {
        val game = RunnerGame()
        val player = CharacterAnimationController(monster = false)
        fun tick(frames: Int) = repeat(frames) { game.advance(RunnerGame.STEP); player.update("rosie", game, game.playerPose) }
        fun clip() = player.update("rosie", game, game.playerPose)
        assertEquals(MotionState.IDLE.clipName, clip().clipName)
        game.start()
        tick(20)
        game.move(Move.JUMP)
        assertEquals(MotionState.JUMP_START.clipName, clip().clipName)
        tick(18)
        assertEquals(MotionState.JUMP_AIR.clipName, clip().clipName)
        game.pause()
        val held = clip()
        tick(10)
        assertEquals(held, clip())
        game.resume()
        tick(38)
        assertEquals(MotionState.JUMP_LAND.clipName, clip().clipName)
    }
}
