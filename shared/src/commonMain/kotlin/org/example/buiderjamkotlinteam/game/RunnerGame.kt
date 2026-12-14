package org.example.buiderjamkotlinteam.game

import kotlin.math.*

enum class RunState { MENU, RUNNING, PAUSED, OVER }
internal enum class RunEnding { FALL, CAPTURE }
enum class Track(val model: String) { STRAIGHT("track-straight"), GAP("track-gap"), BRIDGE("track-bridge"), UP("track-ramp"), DOWN("track-ramp"), TUNNEL("track-tunnel") }
enum class Hazard(val model: String) { LOW("low-barrier"), HIGH("high-bar"), CRATE("crate-wall"), LOG("rolling-log") }
enum class Biome(val title:String){ FOREST("Forêt"), TEMPLE("Temple"), CITY("Ville"), RAIL("Voie ferrée") }
enum class Power(val model:String,val label:String,val duration:Float){ MAGNET("magnet","Aimant",12f),SHIELD("shield","Bouclier",18f),TURBO("turbo","Turbo",6f),DIAMOND("diamond","Diamant",0f),CHEST("chest","Coffre",0f),DOUBLE("double","Score x2",12f) }
data class Pickup(val type:Power,val lane:Int,val at:Float,var collected:Boolean=false)
enum class Move { LEFT, RIGHT, JUMP, SLIDE }
enum class Hero(val file: String, val title: String) {
    ROSIE("rosie", "Rosie"),
    KYLE("Kyle", "Kyle"),
    CAPPY("Cappy", "Cappy"),
    JENNIFER("Jennifer", "Jennifer"),
    MOON("MoonGirl", "Moon Girl"),
    ADVENTURER("quaternius-adventurer", "Aventurière"),
    CASUAL("quaternius-casual", "Citadine"),
    FORMAL("quaternius-formal", "Élégante"),
    MEDIEVAL("quaternius-medieval", "Médiévale"),
    PUNK("quaternius-punk", "Punk"),
    SCI_FI("quaternius-scifi", "Exploratrice"),
    SOLDIER("quaternius-soldier", "Soldate"),
    SUIT("quaternius-suit", "Agente"),
    WITCH("quaternius-witch", "Sorcière"),
    WORKER("quaternius-worker", "Mécanicienne"),
}
enum class Enemy(val file: String, val title: String) { NIGHTMARE("Nightmare","Nightmare"), WOLF("Wolfman","Wolfman"), ZOMBIE("Zombie","Zombie") }

internal data class MenuPreview(val hero: Hero, val enemy: Enemy, val showEnemy: Boolean = false)
internal enum class MenuCue(val file: String) { NAVIGATE("menu-navigate"), CONFIRM("menu-confirm") }

data class Obstacle(val type: Hazard, val lane: Int, val at: Float, var checked: Boolean = false)
data class Coin(val lane: Int, val at: Float, val height: Float, var collected: Boolean = false)
data class Segment(val index: Int, val track: Track, val obstacles: List<Obstacle>, val coins: List<Coin>, val pickup:Pickup?=null)
data class Pose(val x: Float, val y: Float, val z: Float, val jump: Float, val slide: Boolean, val yaw: Float = 0f)
data class Hud(val state: RunState, val score: Int, val coins: Int, val meters: Int, val speed: Int, val lead: Float, val best: Int, val hit: Int, val reason: String, val demo: Boolean, val seconds: Int, val gems:Int=0, val powers:Map<Power,Int> = emptyMap(), val biome:Biome=Biome.FOREST, val warning:String="", val reward:Int=0)

class RunnerGame(initialBest: Int = 0) {
    var state = RunState.MENU; private set
    var hero = Hero.ROSIE
    internal var menuPreview: MenuPreview? = null
    internal var menuCue: MenuCue? = null
    var musicEnabled=true
    var soundEnabled=true
    var vibrationEnabled=true
    var highQuality=true
    var ualAnimations=false
    var magnetLevel=0
    var shieldLevel=0
    var gems=0; private set
    var reward=0; private set
    var pickupCount=0; private set
    var lastPower:Power?=null; private set
    private val effects=mutableMapOf<Power,Float>()
    fun remaining(p:Power)=effects[p]?:0f
    fun activate(p:Power){
        if(state!=RunState.RUNNING)return
        lastPower=p;pickupCount++
        if (p == Power.CHEST) lastReward = time
        when(p){
            Power.DIAMOND->gems++
            Power.CHEST->{gems++;coins+=20;reward+=20;score+=200}
            else->effects[p]=p.duration+when(p){Power.MAGNET->magnetLevel*3f;Power.SHIELD->shieldLevel*4f;else->0f}
        }
    }
    val biome get()=biomeAt(segmentIndex(distance))
    val warning:String get(){
        val si=segmentIndex(distance)
        if((si..si+2).any{trackAt(it)==Track.GAP&&it*10+5-distance in 0f..14f})return "SAUTE — passage dangereux"
        val o=segments.asSequence().flatMap{it.obstacles.asSequence()}.firstOrNull{!it.checked&&it.lane==lane&&it.at-distance in 0f..10f}
        return when(o?.type){Hazard.HIGH->"GLISSE sous la barre";Hazard.LOW,Hazard.LOG->"SAUTE par-dessus";Hazard.CRATE->"CHANGE DE VOIE";else->""}
    }
    var enemy = Enemy.NIGHTMARE
    var demo = false; private set
    var distance = 0f; private set
    var time = 0f; private set
    var animationTime = 0f; private set
    internal var lastLanding = Float.NEGATIVE_INFINITY; private set
    internal var lastImpact = Float.NEGATIVE_INFINITY; private set
    internal var lastReward = Float.NEGATIVE_INFINITY; private set
    internal var ending: RunEnding? = null; private set
    private var endingStarted = 0f
    var speed = 8f; private set
    internal val targetSpeed get() = min(17f, 8f + time * .12f + if (remaining(Power.TURBO) > 0f) 2f else 0f)
    var lane = 0; private set
    var x = 0f; private set
    var lead = 3.9f; private set
    var score = 0; private set
    var coins = 0; private set
    var best = initialBest; private set
    var hits = 0; private set
    var jumps = 0; private set
    var slides = 0; private set
    var reason = ""; private set
    var jumpTime = 0f; private set
    var slideTime = 0f; private set
    var invulnerable = 0f; private set
    val segments = mutableListOf<Segment>()
    private data class Trail(val d: Float, val x: Float, val jump: Float, val slide: Boolean)
    private val trail = ArrayDeque<Trail>()
    private val autoDone = mutableSetOf<Int>()
    private var previousGap = Int.MIN_VALUE
    private var accumulator = 0f
    private var scoreFraction=0f
    val jumpHeight get() = CharacterPhysics.jumpHeight(jumpTime)
    val playerPose get(): Pose {
        val fall = if (ending == RunEnding.FALL) CharacterPhysics.fallDistance(animationTime - endingStarted) else 0f
        return Pose(x, heightAt(distance) + jumpHeight - fall, 0f, jumpHeight, slideTime > 0)
    }
    val monsterPose: Pose get() {
        val d = distance - lead
        var before = trail.firstOrNull() ?: Trail(d,0f,0f,false)
        var after = trail.lastOrNull() ?: before
        for (i in 1 until trail.size) if (trail[i].d >= d) { before = trail[i-1]; after = trail[i]; break }
        val f = ((d - before.d) / max(.001f, after.d-before.d)).coerceIn(0f,1f)
        val j = (before.jump + (after.jump-before.jump)*f)*.85f
        return Pose(before.x+(after.x-before.x)*f, heightAt(d)+j, lead, j, if(f<.5f)before.slide else after.slide)
    }
    init { reset() }
    fun hud() = Hud(state, score, coins, distance.toInt(), speed.toInt(), lead, best, hits, reason, demo, time.toInt(),gems,effects.mapValues{ceil(it.value).toInt()},biome,warning,reward)
    fun start(autoplay: Boolean = false) { reset(); demo=autoplay; state=RunState.RUNNING }
    fun menu() { reset(); demo=false; state=RunState.MENU }
    fun pause() { if (state==RunState.RUNNING) state=RunState.PAUSED }
    fun resume() { if (state==RunState.PAUSED) { accumulator=0f; state=RunState.RUNNING } }
    fun move(m: Move) { if(state!=RunState.RUNNING)return; when(m) {
        Move.LEFT -> lane=(lane-1).coerceAtLeast(-1)
        Move.RIGHT -> lane=(lane+1).coerceAtMost(1)
        Move.JUMP -> if(jumpTime<=0f && slideTime<=0f){jumpTime=CharacterPhysics.JUMP_DURATION;jumps++}
        Move.SLIDE -> if(jumpTime<=0f && slideTime<=0f){slideTime=CharacterPhysics.SLIDE_DURATION;slides++}
    } }
    fun advance(dt: Float) {
        val elapsed = dt.coerceIn(0f, .15f)
        if (state != RunState.PAUSED) animationTime += elapsed
        if (state != RunState.RUNNING) return
        accumulator += elapsed
        while (accumulator >= STEP && state == RunState.RUNNING) {
            tick(STEP)
            accumulator -= STEP
        }
    }
    private fun reset() {
        scoreFraction=0f;effects.clear();gems=0;reward=0;pickupCount=0;lastPower=null;distance=0f;time=0f;speed=8f;lane=0;x=0f;lead=3.9f;score=0;coins=0;hits=0;jumps=0;slides=0
        jumpTime=0f;slideTime=0f;invulnerable=0f;reason="";accumulator=0f;previousGap=Int.MIN_VALUE
        animationTime=0f;lastLanding=Float.NEGATIVE_INFINITY;lastImpact=Float.NEGATIVE_INFINITY;lastReward=Float.NEGATIVE_INFINITY;ending=null
        segments.clear();trail.clear();trail.add(Trail(-10f,0f,0f,false));trail.add(Trail(0f,0f,0f,false));autoDone.clear();recycle()
    }
    private fun finish(cause: RunEnding, msg: String) {
        if (state != RunState.RUNNING) return
        ending = cause
        endingStarted = animationTime
        reason = msg
        if (!demo) best = max(best, score)
        state = RunState.OVER
        lead = lead.coerceAtLeast(.85f)
    }

    private fun hit() {
        if (invulnerable > 0f) return
        if (remaining(Power.SHIELD) > 0f) {
            effects.remove(Power.SHIELD)
            invulnerable = .7f
            return
        }
        hits++
        lastImpact = time
        lead = (lead - 1.45f).coerceAtLeast(.85f)
        invulnerable = 1.05f
        if (lead <= 1.05f) finish(RunEnding.CAPTURE, "Le monstre t’a rattrapé.")
    }
    private fun tick(dt: Float) {
        time+=dt;for(p in effects.keys.toList()){val t=remaining(p)-dt;if(t<=0)effects.remove(p)else effects[p]=t}
        speed=CharacterPhysics.speedTowards(speed,targetSpeed,dt);distance+=speed*dt;lead=min(4.8f,lead+dt*.21f)
        val wasAirborne = jumpTime > 0f
        jumpTime=max(0f,jumpTime-dt);slideTime=max(0f,slideTime-dt);invulnerable=max(0f,invulnerable-dt)
        if (wasAirborne && jumpTime == 0f) lastLanding = time
        recycle()
        if(demo) autopilot()
        x+=(lane*2f-x)*(1-exp(-15f*dt))
        val j=jumpHeight
        val beforeCoins=coins
        for(seg in segments) {
            seg.pickup?.let{p->if(!p.collected&&abs(distance-p.at)<.65f&&abs(x-p.lane*2)<.85f&&j<1.2f){p.collected=true;activate(p.type)}}
            for(o in seg.obstacles) if(!o.checked && abs(distance-o.at)<.55f && abs(x-o.lane*2f)<.80f) {
                o.checked=true
                if (CharacterPhysics.intersects(o.type, j, slideTime)) hit()
            }
            for(c in seg.coins) if(!c.collected && abs(distance-c.at)<.82f && (remaining(Power.MAGNET)>0f || (abs(x-c.lane*2f)<.85f && abs(heightAt(distance)+.75f+j-c.height)<1.15f))) {c.collected=true;coins++}
        }
        score+=(dt*speed*8f+ (coins-beforeCoins)*25f).let{v->val points=v*(if(remaining(Power.DOUBLE)>0f)2 else 1);scoreFraction+=points;val whole=scoreFraction.toInt();scoreFraction-=whole;whole}
        if (!TerrainSampler.supportsFoot(distance) && j < .22f) finish(RunEnding.FALL, "Tu es tombé dans le vide.")
        if(distance-(trail.lastOrNull()?.d?:-10f)>.12f)trail.add(Trail(distance,x,j,slideTime>0))
        while(trail.size>2&&trail[1].d<distance-14f)trail.removeFirst()
        if(state==RunState.OVER&&!demo)best=max(best,score)
    }
    private fun recycle() {
        val current=segmentIndex(distance)
        while(segments.isNotEmpty()&&segments.first().index<current-2){autoDone.remove(segments.removeAt(0).index)}
        var last=segments.lastOrNull()?.index?:current-3
        while(last<current+9){last++;segments.add(build(last))}
    }
    private fun build(i:Int):Segment {
        val type=trackAt(i)
        val obstacles=mutableListOf<Obstacle>()
        val l=rand(i,17,3)-1
        if(i>=1&&type in listOf(Track.STRAIGHT,Track.BRIDGE)){
            obstacles.add(Obstacle(Hazard.entries[rand(i,25,4)],l,i*10+5.5f))
            if(i%4==0)obstacles.add(Obstacle(Hazard.CRATE,if(l==1)-1 else l+1,i*10+5.5f))
        }
        val cLane=if(obstacles.isEmpty())rand(i,4,3)-1 else l
        val c=if(i<1||type==Track.GAP)emptyList() else List(5){j->
            val at=i*10+1+j*1.4f
            Coin(cLane,at,heightAt(at)+.75f+if(i%5==3)sin(j*PI.toFloat()/4)*.65f else 0f)
        }
        val pickup=if(i>2&&i%6==3&&type==Track.STRAIGHT){
            val safe=listOf(0,-1,1).firstOrNull{l->obstacles.none{it.lane==l}}?:0
            Pickup(Power.entries[(i/6)%Power.entries.size],safe,i*10+3.8f)
        }else null
        return Segment(i,type,obstacles,c,pickup)
    }
    private fun autopilot(){
        val si=segmentIndex(distance);val gi=if(trackAt(si)==Track.GAP)si else si+1
        val gd=gi*10+5-distance;val gap=trackAt(gi)==Track.GAP
        if(gap&&gd>0&&gd<speed*.46f+.25f){if(previousGap!=gi&&jumpTime<=0&&slideTime<=0){previousGap=gi;move(Move.JUMP)};return}
        val near=segments.flatMap{it.obstacles}.filter{!it.checked&&it.at>=distance-1&&it.at-distance<max(8f,speed*.8f)}.sortedBy{it.at}
        if(near.isNotEmpty()){
            val o=near.first();val group=near.filter{abs(it.at-o.at)<.2f};val idx=segmentIndex(o.at)
            val show=speed<11.6f&&trackAt(idx+1)!=Track.GAP&&group.size==1&&o.type!=Hazard.CRATE&&idx%3!=0
            if(show){lane=o.lane;if(idx !in autoDone&&o.at-distance in 0f..(speed*(if(o.type==Hazard.HIGH).34f else .43f)+.22f)&&jumpTime<=0&&slideTime<=0){move(if(o.type==Hazard.HIGH)Move.SLIDE else Move.JUMP);autoDone.add(idx)}}
            else lane=listOf(lane,0,-1,1).firstOrNull{l->group.none{it.lane==l}}?:0
            return
        }
        if(gap&&gd<speed*1.1f)return
        segments.asSequence().flatMap{it.coins.asSequence()}.firstOrNull{!it.collected&&it.at>distance+.4f&&it.at<distance+8f}?.let{lane=it.lane}
    }
    companion object {
        const val STEP=1f/60f
        fun segmentIndex(d:Float)=floor(d/10f).toInt()
        fun biomeAt(i:Int):Biome=Biome.entries[(i.coerceAtLeast(0)/24)%Biome.entries.size]
        fun trackAt(i:Int):Track=if(i<4)Track.STRAIGHT else when(i%13){5->Track.TUNNEL;8->Track.GAP;9->Track.BRIDGE;10->Track.UP;11->Track.DOWN;else->Track.STRAIGHT}
        fun heightAt(d:Float):Float = TerrainSampler.heightAt(d)
        private fun rand(i:Int,salt:Int,n:Int):Int { val h=(i*1103515245+salt*12345).ushr(16);return h%n }
    }
}
