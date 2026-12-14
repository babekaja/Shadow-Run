package org.example.buiderjamkotlinteam.game

import kotlin.math.PI
import kotlin.math.sin

data class RunnerModel(val name: String, val path: String, val instances: Int, val castsShadow: Boolean = true)

data class RunnerAtmosphere(
    val red: Float, val green: Float, val blue: Float, val density: Float, val sunlight: Float,
)

private val villageAtmosphere = RunnerAtmosphere(.088f, .19f, .158f, .054f, 85000f)
private val dungeonAtmosphere = RunnerAtmosphere(.072f, .103f, .175f, .035f, 61000f)
private val biomeAtmospheres = mapOf(
    Biome.FOREST to RunnerAtmosphere(.135f, .23f, .20f, .037f, 94000f),
    Biome.TEMPLE to RunnerAtmosphere(.245f, .22f, .167f, .038f, 99000f),
    Biome.CITY to RunnerAtmosphere(.17f, .215f, .26f, .029f, 89000f),
    Biome.RAIL to RunnerAtmosphere(.25f, .207f, .165f, .031f, 96000f),
)

object RunnerAssets {
    private val scenery = listOf(
        "tree_a", "tree_b", "bush", "pillar", "ruin", "building_a", "building_b",
        "car", "train", "traffic", "warning", "stop", "jump_sign", "slide_sign", "gap_sign",
    )

    val models: List<RunnerModel> = buildList {
        for (track in Track.entries.distinctBy { it.model }) {
            add(RunnerModel(track.model, "tracks/runner-${track.model}.glb", if (track == Track.STRAIGHT) 14 else 4,
                castsShadow = track == Track.TUNNEL || track == Track.BRIDGE))
        }
        for (hazard in Hazard.entries) {
            add(RunnerModel(hazard.model, "tracks/runner-${hazard.model}.glb", 14))
        }
        for (ground in listOf("ground", "ground-city", "ground-rail")) {
            add(RunnerModel(ground, "tracks/$ground.glb", 14, castsShadow = false))
        }
        add(RunnerModel("scatter-rocks", "tracks/scatter-rocks.glb", 24))
        add(RunnerModel("coin", "tracks/coin.glb", 65, castsShadow = false))
        add(RunnerModel("shadow", "tracks/shadow.glb", 2, castsShadow = false))
        add(RunnerModel("start-arch", "tracks/runner-start-arch.glb", 1))
        add(RunnerModel("menu-podium", "menu/character-podium.glb", 1))
        add(RunnerModel("menu-ring", "menu/selection-ring.glb", 1, castsShadow = false))
        add(RunnerModel("pine", "menu/forest-pine.glb", 28))
        add(RunnerModel("menu-arch", "menu/ruin-arch.glb", 1))
        add(RunnerModel("village-window", "menu/village-window.glb", 2))
        add(RunnerModel("village-roof", "menu/village-roof.glb", 2))
        add(RunnerModel("village-stones", "menu/village-stones.glb", 5, castsShadow = false))
        add(RunnerModel("village-wagon", "menu/village-wagon.glb", 1))
        add(RunnerModel("village-lantern", "menu/village-lantern.glb", 2))
        add(RunnerModel("village-barrel", "menu/village-barrel.glb", 2))
        add(RunnerModel("forest-fern", "menu/forest-fern.glb", 6))
        add(RunnerModel("forest-flowers", "menu/forest-flowers.glb", 4))
        add(RunnerModel("dungeon-arch", "menu/dungeon-arch.glb", 1))
        add(RunnerModel("dungeon-wall", "menu/dungeon-wall.glb", 2))
        add(RunnerModel("dungeon-column", "menu/dungeon-column.glb", 4))
        add(RunnerModel("dungeon-floor", "menu/dungeon-floor.glb", 6, castsShadow = false))
        add(RunnerModel("dungeon-torch", "menu/dungeon-torch.glb", 2))
        add(RunnerModel("ember", "menu/ember.glb", 14, castsShadow = false))
        add(RunnerModel("torch-flame", "menu/torch-flame.glb", 2, castsShadow = false))
        add(RunnerModel("torch-glow", "menu/torch-glow.glb", 2, castsShadow = false))
        add(RunnerModel("smoke", "menu/smoke.glb", 6, castsShadow = false))
        add(RunnerModel("arcane-seal", "menu/arcane-seal.glb", 1, castsShadow = false))
        add(RunnerModel("arcane-mote", "menu/arcane-mote.glb", 10, castsShadow = false))
        for (name in scenery) add(RunnerModel(name, "tracks/$name.glb", 28))
        for (power in Power.entries) add(RunnerModel(power.model, "tracks/${power.model}.glb", 4, castsShadow = false))
    }

    fun characterPath(name: String): String = "characters/$name.glb"
}

interface RunnerSceneTarget {
    fun objectAt(
        model: String, x: Float, y: Float, z: Float, angle: Float,
        scaleX: Float, scaleY: Float, scaleZ: Float, fitHeight: Float,
    )

    fun actor(player: Boolean, name: String, pose: Pose, animation: RunnerAnimation)
    fun atmosphere(atmosphere: RunnerAtmosphere)
    fun camera(x: Float, y: Float, z: Float, focusX: Float, focusY: Float, focusZ: Float, verticalFov: Float)
}

class RunnerScene(private val game: RunnerGame) {
    private var cameraX = 2.3f
    private var cameraY = 6.5f
    private val playerAnimation = CharacterAnimationController(monster = false)
    private val enemyAnimation = CharacterAnimationController(monster = true)

    fun render(target: RunnerSceneTarget, aspect: Float) {
        if (game.state == RunState.MENU) {
            renderMenu(target, aspect)
            return
        }
        val distance = game.distance
        target.atmosphere(biomeAtmospheres.getValue(game.biome))
        for (segment in game.segments) {
            val z = distance - segment.index * 10f
            val model = if (segment.track == Track.TUNNEL && z in -4f..21f) {
                Track.STRAIGHT.model
            } else {
                segment.track.model
            }
            if (segment.track == Track.DOWN) {
                target.place(model, 0f, 0f, z - 10f)
            } else {
                target.place(model, 0f, 0f, z, 180f)
            }
            val biome = RunnerGame.biomeAt(segment.index)
            val ground = when (biome) {
                Biome.CITY -> "ground-city"
                Biome.RAIL -> "ground-rail"
                else -> "ground"
            }
            target.place(ground, 0f, 0f, z)
            scenery(target, segment, biome, z)

            if (segment.track == Track.GAP) {
                target.prop("gap_sign", -3.8f, 1f, z + 1.4f, 1f)
                target.prop("warning", 3.9f, 0f, z + 1.4f, 1.8f)
            }
            segment.obstacles.firstOrNull()?.let { obstacle ->
                if (obstacle.type != Hazard.CRATE) {
                    val sign = if (obstacle.type == Hazard.HIGH) "slide_sign" else "jump_sign"
                    target.prop(sign, -3.75f, 1f, z - 1.8f, .85f)
                }
            }
            segment.pickup?.takeUnless { it.collected }?.let { pickup ->
                val y = RunnerGame.heightAt(pickup.at) + .45f + .12f * sin(game.time * 4f)
                target.prop(pickup.type.model, pickup.lane * 2f, y, distance - pickup.at, .82f, game.time * 95f)
            }
            if (segment.index == 0 && distance < 2.5f) target.place("start-arch", 0f, .5f, z - 7f)
            for (obstacle in segment.obstacles) {
                val y = if (obstacle.type == Hazard.LOG) .93f else .5f
                target.place(obstacle.type.model, obstacle.lane * 2f, y, distance - obstacle.at, scaleX = .82f)
            }
            for (coin in segment.coins) {
                if (!coin.collected) {
                    target.place("coin", coin.lane * 2f, coin.height, distance - coin.at, game.time * 180f, .72f)
                }
            }
        }

        val player = game.playerPose
        val enemy = game.monsterPose
        if (game.remaining(Power.SHIELD) > 0) {
            target.prop("shield", player.x, player.y + .65f, .4f, .85f, game.time * 60f)
        }
        val heroName = game.hero.file
        val enemyName = game.enemy.file
        target.actor(true, heroName, player, playerAnimation.update(heroName, game, player))
        target.actor(false, enemyName, enemy, enemyAnimation.update(enemyName, game, enemy))
        if (!game.highQuality) {
            target.place("shadow", player.x, RunnerGame.heightAt(distance) + .014f, 0f, scaleX = .57f, scaleY = 1f, scaleZ = .4f)
            target.place("shadow", enemy.x, RunnerGame.heightAt(distance - game.lead) + .014f, enemy.z, scaleX = .63f, scaleY = 1f, scaleZ = .46f)
        }

        val portrait = aspect < 1f
        val roadY = RunnerGame.heightAt(distance) - .5f
        val focusX = game.x * .32f
        val targetX = (if (portrait) 2.3f else 2.8f) + focusX
        val targetY = (if (portrait) 6.5f else 5.45f) + roadY * .72f
        cameraX += (targetX - cameraX) * .10f
        cameraY += (targetY - cameraY) * .10f
        target.camera(
            cameraX, cameraY, if (portrait) 11.3f else 9.8f,
            focusX, 1.15f + roadY * .7f, -2.8f, if (portrait) 62f else 56f,
        )
    }

    private fun renderMenu(target: RunnerSceneTarget, aspect: Float) {
        val selection = game.menuPreview
        val heroName = (selection?.hero ?: game.hero).file
        val enemyName = (selection?.enemy ?: game.enemy).file
        val showEnemy = selection?.showEnemy == true
        val clock = if (game.highQuality) game.animationTime else .35f
        val podiumHeight = if (selection == null) .015f else .055f

        if (selection == null) {
            target.atmosphere(villageAtmosphere)
            renderVillageStage(target, clock)
        } else {
            target.atmosphere(dungeonAtmosphere)
            renderDungeonStage(target, clock)
            target.place("menu-ring", 0f, .33f + podiumHeight, 0f, scaleX = .8f)
        }
        target.place("menu-podium", 0f, podiumHeight, 0f)

        // Both actor slots are shared with the race. Keep the inactive slot outside the camera frustum.
        val turn = if (game.highQuality) sin(clock * .55f) * 17f else 0f
        val heroYaw = if (heroName.startsWith("quaternius-")) 0f else 180f
        val footHeight = .32f + podiumHeight
        val hero = Pose(if (showEnemy) 1000f else 0f, footHeight, 0f, 0f, false, heroYaw + turn)
        val enemy = Pose(if (showEnemy) 0f else 1000f, footHeight, 0f, 0f, false, 180f + turn)
        target.actor(true, heroName, hero, playerAnimation.update(heroName, game, hero).copy(footContact = 0f))
        target.actor(false, enemyName, enemy, enemyAnimation.update(enemyName, game, enemy).copy(footContact = 0f))

        val distance = (if (selection == null) 5.35f else 5.05f) / aspect.coerceIn(.72f, 1f)
        target.camera(.24f, 1.6f, distance, 0f, 1.28f, 0f, 40f)
    }

    private fun renderVillageStage(target: RunnerSceneTarget, clock: Float) {
        target.place("ground", 0f, -.12f, -2.6f, scaleX = 1.6f, scaleZ = 1.5f)
        for (tile in -2..2) {
            target.place("village-stones", 0f, .01f, tile * 2.6f - 1f, scaleX = 1.9f, scaleY = 1f, scaleZ = 1.31f)
        }
        target.prop("menu-arch", 0f, 0f, -4.65f, 3.9f)
        for (side in listOf(-1f, 1f)) {
            target.prop("village-window", side * 2.28f, 0f, -4.8f, 3.45f)
            target.place("village-roof", side * 2.65f, 3.75f, -5.65f, side * 11f, .60f)
            target.prop("village-lantern", side * 1.55f, 1.63f, -4.11f, .88f, side * 38f)
            target.place("torch-glow", side * 1.49f, 1.83f, -3.66f, scaleX = .8f)
            target.prop("village-barrel", side * 1.65f, .02f, -1.65f, if (side < 0f) .76f else .50f, side * 40f)
            target.prop("pine", side * 3.55f, 0f, -2.4f, 6f, side * 60f)
            target.prop("pine", side * 5.1f, 0f, -6.1f, 7.1f, side * 100f)
            target.prop("pine", side * 1.95f, 0f, -8.6f, 6.2f, side * 150f)
            for (index in 0..2) {
                target.prop("forest-fern", side * (1.58f + index * .58f), 0f, .33f - index * 1.67f, .33f, 50f * index)
            }
            target.prop("forest-flowers", side * 1.47f, .015f, -.1f, .36f, side * 23f)
            target.prop("forest-flowers", side * 2.6f, .015f, -2.7f, .49f, side * 60f)
        }
        target.prop("village-wagon", 2.97f, 0f, -2.65f, .94f, -48f)
        menuMotes(target, "ember", clock, 14)
    }

    private fun renderDungeonStage(target: RunnerSceneTarget, clock: Float) {
        target.prop("dungeon-arch", 0f, 0f, -4.8f, 4.5f)
        for (side in listOf(-1f, 1f)) {
            for (index in 0..2) {
                target.place("dungeon-floor", side * 2f, 0f, 2f - index * 4f, 90f * index)
            }
            target.prop("dungeon-wall", side * 4.47f, 0f, -4.8f, 4.5f, side * 9f)
            target.prop("dungeon-column", side * 2.5f, 0f, -2.15f, 4.45f, side * 12f)
            target.prop("dungeon-column", side * 2.06f, 0f, -6.55f, 4.9f, side * 26f)

            val torchX = side * 1.71f
            val torchZ = -1.90f
            target.prop("dungeon-torch", torchX, .62f, torchZ, 1.29f)
            val flicker = 1f + .12f * sin(clock * 7.1f + side)
            target.place("torch-flame", torchX, 1.85f, torchZ + .09f, scaleX = .54f, scaleY = .95f * flicker)
            target.place("torch-glow", torchX, 1.81f, torchZ + .12f, scaleX = 1.04f * flicker)
            for (puff in 0..2) {
                val phase = (clock * .32f + puff / 3f + if (side > 0f) .17f else 0f) % 1f
                val puffSize = (.35f + phase * .6f) * sin(phase * PI.toFloat())
                target.place("smoke", torchX + side * phase * .42f, 2.08f + phase * 1.24f, torchZ + .06f, scaleX = puffSize)
            }
        }
        target.place("arcane-seal", 0f, 2.53f, -4.1f, scaleX = 2.05f + .10f * sin(clock * 1.6f))
        menuMotes(target, "arcane-mote", clock + .65f, 10)
    }

    private fun menuMotes(target: RunnerSceneTarget, model: String, clock: Float, count: Int) {
        for (index in 0 until count) {
            val phase = (clock * .17f + index * .269f) % 1f
            val side = if (index % 2 == 0) -1f else 1f
            val x = side * (1.27f + index % 5 * .27f) + sin(clock * 1.34f + index) * .23f
            val z = -2.96f + index % 4 * .52f
            val size = (.17f + index % 3 * .085f) * sin(phase * PI.toFloat())
            target.place(model, x, .25f + phase * 2.95f, z, scaleX = size)
        }
    }

    private fun scenery(target: RunnerSceneTarget, segment: Segment, biome: Biome, z: Float) {
        val even = segment.index % 2 == 0
        val variation = ((segment.index * 17).mod(11) - 5) * .3f
        when (biome) {
            Biome.FOREST -> {
                target.prop(if (even) "tree_a" else "tree_b", -6.5f + variation, 0f, z - 3, 7.8f + variation, variation * 90f)
                target.prop("pine", 7.2f - variation, 0f, z - 7, 8.6f + variation, 90f)
                target.prop("bush", -4.9f, 0f, z - 6 + variation, .9f)
                if (game.highQuality) {
                    target.prop("pine", -12.5f, 0f, z - 7 + variation, 11f + variation, 210f)
                    target.prop("tree_a", 13f + variation, 0f, z - 3, 9.5f - variation, 140f)
                }
            }
            Biome.TEMPLE -> {
                target.prop("pillar", -5.3f, 0f, z - 3, 4.2f)
                target.prop("pillar", 5.3f, 0f, z - 7, 3.6f)
                if (even) target.prop("ruin", 8f, 0f, z - 5, 2.6f, 90f)
            }
            Biome.CITY -> {
                target.prop("building_a", -9f, 0f, z - 3, 6.8f)
                target.prop("building_b", 9f, 0f, z - 6, 6f, 180f)
                if (even) {
                    target.prop("car", 5.5f, 0f, z - 5, 1.6f, 90f)
                    target.prop("traffic", -4.5f, 0f, z - 7, 2.8f)
                }
            }
            Biome.RAIL -> {
                target.prop("train", 7.5f, 0f, z - 5, 3f, 90f)
                target.prop("pillar", -6f, 0f, z - 3, 3.5f)
                if (even) target.prop("stop", -4.5f, 0f, z - 7, 1.9f)
            }
        }
        if (game.highQuality) {
            if (even && biome != Biome.CITY) target.prop("bush", 4.7f, 0f, z - 6, .65f)
            if (biome != Biome.CITY) {
                target.place("scatter-rocks", if (even) -4.8f else 5.4f, 0f, z - 2f + variation, variation * 120f)
            }
        }
    }
}

private fun RunnerSceneTarget.place(
    model: String, x: Float, y: Float, z: Float, angle: Float = 0f,
    scaleX: Float = 1f, scaleY: Float = scaleX, scaleZ: Float = scaleX,
) = objectAt(model, x, y, z, angle, scaleX, scaleY, scaleZ, 0f)

private fun RunnerSceneTarget.prop(
    model: String, x: Float, y: Float, z: Float, height: Float, angle: Float = 0f,
) = objectAt(model, x, y, z, angle, 1f, 1f, 1f, height)

