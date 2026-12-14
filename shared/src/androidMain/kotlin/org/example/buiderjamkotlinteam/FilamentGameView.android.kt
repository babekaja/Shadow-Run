package org.example.buiderjamkotlinteam

import android.content.Context
import android.opengl.Matrix
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View as AndroidViewBase
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.filament.*
import com.google.android.filament.gltfio.*
import org.example.buiderjamkotlinteam.game.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

@Composable
internal actual fun GameViewport(
    game: RunnerGame,
    modifier: Modifier,
    menuArtwork: String?,
    onStateChanged: (ViewportState) -> Unit,
) {
    var failed by remember(game) { mutableStateOf(false) }
    val reportState by rememberUpdatedState(onStateChanged)
    if (failed) {
        MenuArtwork(menuArtwork, modifier)
    } else {
        AndroidView(
            factory = { context ->
                FilamentGameView(
                    context, game,
                    onReady = { reportState(ViewportState.READY) },
                    onError = {
                        failed = true
                        reportState(ViewportState.UNAVAILABLE)
                    },
                )
            },
            modifier = modifier,
        )
    }
}

@Composable
actual fun rememberBestStore(): BestStore {
    val context = LocalContext.current
    return remember(context) {
        val prefs = context.getSharedPreferences("shadow-run",Context.MODE_PRIVATE)
        object: BestStore {
            override fun load() = prefs.getInt("record",0)
            override fun save(score:Int) { prefs.edit().putInt("record",score).apply() }
        }
    }
}

private class FilamentGameView(
    context: Context,
    private val game: RunnerGame,
    private val onReady: () -> Unit,
    private val onError: () -> Unit,
) :
    SurfaceView(context), SurfaceHolder.Callback, Choreographer.FrameCallback {
    private var world: NativeWorld? = null
    private var scheduled=false
    private var failed=false
    private var drewFrame = false
    init { holder.addCallback(this); keepScreenOn=true }
    override fun surfaceCreated(h:SurfaceHolder) {
        if(failed)return
        try {
            val w=world?:NativeWorld(context,game).also{world=it}
            w.attach(h)
            schedule()
        } catch(e:Throwable){ fail(e) }
    }
    override fun surfaceChanged(h:SurfaceHolder,format:Int,width:Int,height:Int){
        world?.resize(width,height)
    }
    override fun surfaceDestroyed(h:SurfaceHolder){unschedule();world?.detach();if(game.state==RunState.RUNNING&&!game.demo)game.pause()}
    override fun onWindowVisibilityChanged(visibility:Int){
        super.onWindowVisibilityChanged(visibility)
        if(visibility!=AndroidViewBase.VISIBLE){unschedule();game.pause()}else if(holder.surface.isValid)schedule()
    }
    override fun onDetachedFromWindow(){unschedule();world?.close();world=null;super.onDetachedFromWindow()}
    private fun fail(error: Throwable) {
        if (failed) return
        failed = true
        unschedule()
        game.pause()
        Log.e("ShadowRun3D", "Filament indisponible", error)
        onError()
    }
    private fun schedule(){if(!scheduled&&!failed&&world!=null&&windowVisibility==AndroidViewBase.VISIBLE){scheduled=true;Choreographer.getInstance().postFrameCallback(this)}}
    private fun unschedule(){if(scheduled){Choreographer.getInstance().removeFrameCallback(this);scheduled=false}}
    override fun doFrame(frameTimeNanos: Long) {
        scheduled = false
        try {
            val rendered = world?.render(frameTimeNanos) == true
            if (rendered && !drewFrame) {
                drewFrame = true
                onReady()
            }
            schedule()
        } catch (error: Throwable) {
            fail(error)
        }
    }
}

private class NativeWorld(private val context:Context,private val game:RunnerGame): RunnerSceneTarget {
    init { Gltfio.init() }
    private val engine=Engine.create(Engine.Backend.OPENGL)
    private val em=EntityManager.get()
    private val scene=engine.createScene()
    private val view=engine.createView()
    private val renderer=engine.createRenderer()
    private val cameraEntity=em.create()
    private val camera=engine.createCamera(cameraEntity)
    private val provider=UbershaderProvider(engine)
    private val loader=AssetLoader(engine,provider,em)
    private val resources=ResourceLoader(engine,true)
    private val tm=engine.transformManager
    private val assets=mutableListOf<FilamentAsset>()
    private val pools=mutableMapOf<String,Pool>()
    private val sun=em.create()
    private val renderables=engine.renderableManager
    private val sky=Skybox.Builder().color(.135f,.23f,.20f,1f).build(engine)
    private val indirect=IndirectLight.Builder().irradiance(1,floatArrayOf(.64f,.78f,1f)).intensity(26000f).build(engine)
    private var lastAtmosphere: RunnerAtmosphere? = null
    private var lastQuality: Boolean? = null
    private var swap:SwapChain?=null
    private var aspect=1f
    private val layout = RunnerScene(game)
    private var currentHero:Hero?=null
    private var currentEnemy:Enemy?=null
    private var player:Character?=null
    private var monster:Character?=null
    private var closed=false
    private val matrix=FloatArray(16)
    init {
        view.scene=scene;view.camera=camera
        scene.skybox=sky;scene.indirectLight=indirect
        camera.setExposure(16f,1f/125f,125f)
        LightManager.Builder(LightManager.Type.DIRECTIONAL).color(1f,.86f,.69f).intensity(94000f)
            .direction(-.52f,-.77f,.38f).castShadows(true)
            .shadowOptions(LightManager.ShadowOptions().apply {
                mapSize = 2048
                shadowFar = 42f
                stable = true
            }).build(engine,sun)
        scene.addEntity(sun)
        for (model in RunnerAssets.models) pool(model)
    }

    override fun atmosphere(atmosphere: RunnerAtmosphere) {
        if (atmosphere == lastAtmosphere) return
        lastAtmosphere = atmosphere
        val (red, green, blue, extinction, sunlight) = atmosphere
        sky.setColor(red, green, blue, 1f)
        engine.lightManager.setIntensity(engine.lightManager.getInstance(sun), sunlight)
        view.fogOptions = View.FogOptions().apply {
            enabled = true
            distance = 8f
            density = extinction
            heightFalloff = .13f
            color = floatArrayOf(red, green, blue)
            maximumOpacity = .97f
            inScatteringStart = 18f
            inScatteringSize = 42f
        }
    }

    private fun configureQuality(high: Boolean) {
        if (lastQuality == high) return
        lastQuality = high
        view.setShadowingEnabled(high)
        view.antiAliasing = if (high) View.AntiAliasing.FXAA else View.AntiAliasing.NONE
        view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply {
            enabled = high
            radius = .7f
            intensity = .85f
            resolution = .5f
            power = 1.1f
        }
        view.bloomOptions = View.BloomOptions().apply {
            enabled = high
            strength = .07f
            resolution = 192
            levels = 5
            threshold = true
        }
    }

    private fun configureShadows(entities: IntArray, casts: Boolean, receives: Boolean) {
        for (entity in entities) {
            val renderable = renderables.getInstance(entity)
            if (renderable == 0) continue
            renderables.setCastShadows(renderable, casts)
            renderables.setReceiveShadows(renderable, receives)
        }
    }
    private fun bytes(path:String):ByteBuffer {
        val data=context.assets.open("shadow/$path").use{it.readBytes()}
        return ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder()).apply{put(data);flip()}
    }
    private inner class Pool(val asset:FilamentAsset,val instances:Array<FilamentInstance?>){
        var used=0;private var visible=0
        fun take():FilamentInstance {check(used<instances.size){"Pool exhausted"};return requireNotNull(instances[used++])}
        fun sync(){
            if(used>visible)for(i in visible until used)scene.addEntities(requireNotNull(instances[i]).entities)
            if(used<visible)for(i in used until visible)scene.removeEntities(requireNotNull(instances[i]).entities)
            visible=used
        }
    }
    private fun pool(model: RunnerModel) {
        val instances = arrayOfNulls<FilamentInstance>(model.instances)
        val asset = checkNotNull(loader.createInstancedAsset(bytes(model.path), instances)) {
            "GLB invalide: ${model.name}"
        }
        assets.add(asset);resources.loadResources(asset);asset.releaseSourceData()
        for (instance in instances) {
            configureShadows(requireNotNull(instance).entities, model.castsShadow, model.name != "shadow")
        }
        pools[model.name] = Pool(asset, instances)
    }
    private fun place(root:Int,x:Float,y:Float,z:Float,angle:Float=0f,sx:Float=1f,sy:Float=sx,sz:Float=sx,tilt:Float=0f,offset:FloatArray?=null){
        Matrix.setIdentityM(matrix,0);Matrix.translateM(matrix,0,x,y,z)
        if(angle!=0f)Matrix.rotateM(matrix,0,angle,0f,1f,0f)
        if(tilt!=0f)Matrix.rotateM(matrix,0,tilt,1f,0f,0f)
        Matrix.scaleM(matrix,0,sx,sy,sz)
        if(offset!=null)Matrix.translateM(matrix,0,offset[0],offset[1],offset[2])
        val ti=tm.getInstance(root);if(ti!=0)tm.setTransform(ti,matrix)
    }
    override fun objectAt(
        model: String, x: Float, y: Float, z: Float, angle: Float,
        scaleX: Float, scaleY: Float, scaleZ: Float, fitHeight: Float,
    ) {
        val pool = pools.getValue(model)
        val root = pool.take().root
        if (fitHeight > 0f) {
            val bounds = pool.asset.boundingBox
            val center = bounds.center
            val half = bounds.halfExtent
            val scale = fitHeight / (half[1] * 2f).coerceAtLeast(.12f)
            place(root, x, y, z, angle, scale, scale, scale, offset = floatArrayOf(-center[0], half[1] - center[1], -center[2]))
        } else {
            place(root, x, y, z, angle, scaleX, scaleY, scaleZ)
        }
    }

    private inner class Character(
        val asset: FilamentAsset, val instance: FilamentInstance, val size: Float,
        val offset: FloatArray, val yaw: Float,
    ) {
        private val animator = instance.animator
        private val clips = (0 until animator.animationCount).associateBy(animator::getAnimationName)
        private val skeleton = SkeletonManager(object : SkeletonPoseAccess {
            override fun read(entity: Int, local: FloatArray, world: FloatArray): Boolean {
                val transform = tm.getInstance(entity)
                if (transform == 0) return false
                tm.getTransform(transform, local)
                tm.getWorldTransform(transform, world)
                return true
            }

            override fun write(entity: Int, local: FloatArray) {
                tm.setTransform(tm.getInstance(entity), local)
            }
        }, buildMap {
            for (entity in instance.entities) asset.getName(entity)?.let { put(it, entity) }
        },
            -offset[1], size)

        private fun sample(clip: Int, named: Boolean, elapsed: Float, phase: Float, loop: Boolean): Float {
            val duration = animator.getAnimationDuration(clip).coerceAtLeast(.01f)
            if (named && phase >= 0f) return phase * duration
            val repeat = if (named) loop else clip == 0 || clip == 3 || clip == 5
            return if (repeat) elapsed % duration else elapsed.coerceAtMost(duration)
        }

        fun draw(pose: Pose, motion: RunnerAnimation) {
            place(instance.root, pose.x, pose.y, pose.z, yaw + pose.yaw, size, size, size, offset = offset)
            if (animator.animationCount > 0) {
                val named = clips[motion.clipName]
                val clip = named ?: motion.clip.coerceAtMost(animator.animationCount - 1)
                animator.applyAnimation(clip, sample(clip, named != null, motion.time, motion.phase, motion.loop))
                if (motion.blend < 1f) {
                    val previousNamed = clips[motion.previousName]
                    val previous = previousNamed ?: motion.previousClip.coerceAtMost(animator.animationCount - 1)
                    if (previous != clip) animator.applyCrossFade(previous, sample(previous, previousNamed != null,
                        motion.previousTime, motion.previousPhase, motion.previousLoop), motion.blend)
                }
                if (named != null && game.highQuality) {
                    skeleton.apply(game.distance, game.animationTime, motion.footContact)
                }
                animator.updateBoneMatrices()
            }
        }
    }

    override fun actor(player: Boolean, name: String, pose: Pose, animation: RunnerAnimation) {
        val character = if (player) this.player else monster
        character?.draw(pose, animation)
    }

    override fun camera(x: Float, y: Float, z: Float, focusX: Float, focusY: Float, focusZ: Float, verticalFov: Float) {
        camera.setProjection(verticalFov.toDouble(), aspect.toDouble(), .1, 160.0, Camera.Fov.VERTICAL)
        camera.lookAt(x.toDouble(), y.toDouble(), z.toDouble(), focusX.toDouble(), focusY.toDouble(), focusZ.toDouble(), 0.0, 1.0, 0.0)
    }
    private fun character(file:String,height:Float):Character{
        val a=checkNotNull(loader.createAsset(bytes(RunnerAssets.characterPath(file)))){"Personnage invalide: $file"}
        assets.add(a);resources.loadResources(a);a.releaseSourceData()
        val b=a.boundingBox;val c=b.center;val he=b.halfExtent
        val i=checkNotNull(a.instance);scene.addEntities(i.entities)
        configureShadows(i.entities, casts = true, receives = true)
        return Character(a,i,height/(he[1]*2).coerceAtLeast(.1f),floatArrayOf(-c[0],-(c[1]-he[1]),-c[2]),if(file=="rosie")90f else 0f)
    }
    private fun remove(c:Character?){if(c==null)return;scene.removeEntities(c.instance.entities);loader.destroyAsset(c.asset);assets.remove(c.asset)}
    private fun characters(){
        val preview = game.menuPreview.takeIf { game.state == RunState.MENU }
        val hero = preview?.hero ?: game.hero
        val enemy = preview?.enemy ?: game.enemy
        if (currentHero != hero) {
            remove(player)
            player = null
            player = character(hero.file, 2.05f)
            currentHero = hero
        }
        if (currentEnemy != enemy) {
            remove(monster)
            monster = null
            monster = character(enemy.file, 2.25f)
            currentEnemy = enemy
        }
    }
    fun attach(holder:SurfaceHolder){detach();swap=engine.createSwapChain(holder.surface);resize(holder.surfaceFrame.width(),holder.surfaceFrame.height())}
    fun resize(width:Int,height:Int){if(width<=0||height<=0)return;aspect=width.toFloat()/height;view.viewport=Viewport(0,0,width,height)}
    fun detach(){swap?.let{engine.destroySwapChain(it);engine.flushAndWait()};swap=null}
    fun render(nanos: Long): Boolean {
        val chain = swap ?: return false
        characters()
        configureQuality(game.highQuality)
        pools.values.forEach{it.used=0}
        layout.render(this, aspect)
        pools.values.forEach { it.sync() }
        if (!renderer.beginFrame(chain, nanos)) return false
        renderer.render(view)
        renderer.endFrame()
        return true
    }
    fun close(){
        if(closed)return;closed=true
        detach();view.scene=null;view.camera=null;scene.skybox=null;scene.indirectLight=null
        for(a in assets.toList()){scene.removeEntities(a.entities);loader.destroyAsset(a)};assets.clear()
        resources.destroy();loader.destroy();provider.destroyMaterials();provider.destroy()
        scene.removeEntity(sun);engine.destroyEntity(sun);em.destroy(sun)
        engine.destroySkybox(sky);engine.destroyIndirectLight(indirect);engine.destroyCameraComponent(cameraEntity);em.destroy(cameraEntity)
        engine.destroyRenderer(renderer);engine.destroyView(view);engine.destroyScene(scene);engine.destroy()
    }
}
