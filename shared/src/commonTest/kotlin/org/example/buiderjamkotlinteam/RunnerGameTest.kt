package org.example.buiderjamkotlinteam

import org.example.buiderjamkotlinteam.game.*
import kotlin.test.*
import kotlin.math.abs

class RunnerGameTest {
    @Test fun endurance120Seconds(){
        val g=RunnerGame();g.start(true)
        repeat(7201){g.advance(1f/60f);assertTrue(g.lead>=.85f);assertTrue(g.x in -2.001f..2.001f);assertTrue(g.segments.size<=13)}
        assertEquals(RunState.RUNNING,g.state)
        assertTrue(g.time>=119.9f)
        assertEquals(0,g.hits)
        assertTrue(g.coins>100)
        assertTrue(g.jumps>0)
        assertTrue(g.slides>0)
    }
    @Test fun controlsPauseAndRetry(){
        val g=RunnerGame();g.start();g.move(Move.RIGHT);repeat(30){g.advance(1f/60f)};assertTrue(g.x>1.9f)
        g.move(Move.JUMP);repeat(20){g.advance(1f/60f)};assertTrue(g.jumpHeight>1f)
        g.pause();val d=g.distance;g.advance(.1f);assertEquals(d,g.distance);g.resume()
        repeat(1800){g.advance(1f/60f)};assertEquals(RunState.OVER,g.state)
        g.start();assertEquals(0f,g.distance);assertEquals(0,g.coins);assertEquals(0,g.hits)
    }
    @Test fun rampContinuity(){
        assertTrue(abs(RunnerGame.heightAt(109.999f)-RunnerGame.heightAt(110.001f))<.01f)
        assertTrue(abs(RunnerGame.heightAt(119.999f)-RunnerGame.heightAt(120.001f))<.01f)
    }
    @Test fun powerUpsAndReset(){
        val g=RunnerGame();g.start()
        g.activate(Power.MAGNET);assertEquals(12f,g.remaining(Power.MAGNET))
        g.activate(Power.SHIELD);assertEquals(18f,g.remaining(Power.SHIELD))
        g.activate(Power.DIAMOND);assertEquals(1,g.gems)
        g.activate(Power.CHEST);assertEquals(2,g.gems);assertEquals(20,g.coins)
        g.activate(Power.DOUBLE);assertTrue(g.remaining(Power.DOUBLE)>0)
        g.activate(Power.TURBO)
        g.advance(1f/60f)
        assertTrue(g.speed in 8.01f..8.2f)
        repeat(20) { g.advance(1f/60f) }
        assertTrue(g.speed > 9f)
        g.start();assertEquals(0,g.gems);assertEquals(0,g.coins);assertEquals(0f,g.remaining(Power.MAGNET))
        assertEquals(Biome.TEMPLE,RunnerGame.biomeAt(24));assertEquals(Biome.CITY,RunnerGame.biomeAt(48));assertEquals(Biome.RAIL,RunnerGame.biomeAt(72))
    }
}
