(() => {
    "use strict";

    const scenes = new Map();
    const audioPlayers = new Map();
    let nextHandle = 1;
    let filamentReady;
    const radians = Math.PI / 180;

    function sdk() {
        if (!filamentReady) {
            filamentReady = new Promise((resolve, reject) => {
                const filament = globalThis.Filament;
                if (!filament) {
                    reject(new Error("Le SDK Filament Web est introuvable."));
                    return;
                }
                if (filament.isReady) {
                    resolve(filament);
                    return;
                }
                const timeout = setTimeout(() => reject(new Error("Filament Web ne répond pas.")), 30000);
                filament.ready?.catch(error => {
                    clearTimeout(timeout);
                    reject(error);
                });
                filament.init([], () => {
                    clearTimeout(timeout);
                    // The SDK replaces its global factory with the initialized WASM module.
                    resolve(globalThis.Filament);
                });
            });
        }
        return filamentReady;
    }

    const assetUrl = path => new URL("shadow/" + path, document.baseURI).href;

    function setTransform(world, instance, x, y, z, angle, tilt, sx, sy, sz, ox = 0, oy = 0, oz = 0) {
        const cy = Math.cos(angle * radians);
        const syaw = Math.sin(angle * radians);
        const cx = Math.cos(tilt * radians);
        const sp = Math.sin(tilt * radians);
        const ax = cy * sx, az = -syaw * sx;
        const bx = syaw * sp * sy, by = cx * sy, bz = cy * sp * sy;
        const cxz = syaw * cx * sz, cyz = -sp * sz, czz = cy * cx * sz;
        const tx = x + ax * ox + bx * oy + cxz * oz;
        const ty = y + by * oy + cyz * oz;
        const tz = z + az * ox + bz * oy + czz * oz;
        const transform = world.transforms.getInstance(instance.getRoot());
        world.transforms.setTransform(transform, [
            ax, 0, az, 0, bx, by, bz, 0, cxz, cyz, czz, 0, tx, ty, tz, 1,
        ]);
        transform.delete();
    }

    function instanceEntities(filament, instance) {
        const entities = instance.getEntities();
        const array = filament.vectorToArray(entities);
        entities.delete();
        return array;
    }

    function addSun(world) {
        const { filament, engine, scene } = world;
        const entity = filament.EntityManager.get().create();
        const light = filament.LightManager.Builder(filament.LightManager$Type.DIRECTIONAL);
        // The Filament 1.56 Web builder releases itself from build().
        // ShadowOptions is not bound by this WebAssembly build. Use its default shadow map.
        light.color([1, .86, .69]).intensity(94000).direction([-.52, -.77, .38])
            .castShadows(true).build(engine, entity);
        scene.addEntity(entity);
        world.sun = entity;
    }

    function configureShadows(world, entities, castsShadow, receivesShadow = true) {
        const renderables = world.engine.getRenderableManager();
        for (const entity of entities) {
            if (!renderables.hasComponent(entity)) continue;
            const renderable = renderables.getInstance(entity);
            renderables.setCastShadows(renderable, castsShadow);
            renderables.setReceiveShadows(renderable, receivesShadow);
            renderable.delete();
        }
    }

    async function loadAsset(world, path, copies) {
        const url = assetUrl(path);
        const response = await fetch(url, { signal: world.abort.signal });
        if (!response.ok) throw new Error(`Modèle Filament introuvable : ${path}`);
        const bytes = new Uint8Array(await response.arrayBuffer());
        world.abort.signal.throwIfAborted();
        const asset = world.loader.createAsset(bytes);
        if (!asset) throw new Error(`Modèle Filament invalide : ${path}`);
        world.assets.add(asset);
        const instances = [asset.getInstance()];
        // The 1.56 Web runtime cannot expose the vector returned by createInstancedAsset.
        // Create the reusable instances while the loader still has the source hierarchy.
        for (let index = 1; index < (copies || 1); ++index) {
            const instance = world.loader.createInstance(asset);
            if (!instance) throw new Error(`Impossible d’instancier le modèle Filament : ${path}`);
            instances.push(instance);
        }
        await new Promise(resolve => asset.loadResources(resolve, null, url, 10));
        asset.releaseSourceData();
        const bounds = asset.getBoundingBox();
        return { asset, instances, bounds };
    }

    function sampleAnimation(animator, index, named, time, phase, loop) {
        const duration = Math.max(.01, animator.getAnimationDuration(index));
        if (named && phase >= 0) return phase * duration;
        const repeat = named ? loop : index === 0 || index === 3 || index === 5;
        return repeat ? time % duration : Math.min(time, duration);
    }

    function track(world, promise) {
        world.pending.add(promise);
        promise.then(() => world.pending.delete(promise), () => world.pending.delete(promise));
        return promise;
    }

    async function start(world) {
        const filament = await sdk();
        world.abort.signal.throwIfAborted();
        world.filament = filament;
        world.canvas = document.createElement("canvas");
        world.canvas.width = world.canvas.height = 1;
        world.engine = filament.Engine.create(world.canvas, { preserveDrawingBuffer: true });
        if (!world.engine) throw new Error("WebGL 2 est indisponible pour Filament.");
        const gl = world.canvas.getContext("webgl2");
        world.textureLimit = gl.getParameter(gl.MAX_TEXTURE_SIZE);
        world.viewportLimits = gl.getParameter(gl.MAX_VIEWPORT_DIMS);
        const { engine } = world;
        world.scene = engine.createScene();
        world.view = engine.createView();
        world.renderer = engine.createRenderer();
        world.swap = engine.createSwapChain();
        world.cameraEntity = filament.EntityManager.get().create();
        world.camera = engine.createCamera(world.cameraEntity);
        world.camera.setExposure(16, 1 / 125, 125);
        world.view.setCamera(world.camera);
        world.view.setScene(world.scene);
        const sky = filament.Skybox.Builder();
        world.sky = sky.color([.135, .23, .20, 1]).build(engine);
        world.scene.setSkybox(world.sky);
        const ambient = filament.IndirectLight.Builder();
        world.ambient = ambient.irradianceSh(1, [.64, .78, 1]).intensity(26000).build(engine);
        world.scene.setIndirectLight(world.ambient);
        addSun(world);
        world.loader = engine.createAssetLoader();

        const models = world.models.map(([name, path, copies, castsShadow]) => track(world, (async () => {
            const loaded = await loadAsset(world, path, copies);
            const entities = loaded.instances.map(instance => instanceEntities(filament, instance));
            for (const group of entities) configureShadows(world, group, castsShadow, name !== "shadow");
            world.pools.set(name, {
                ...loaded, used: 0, visible: 0, entities,
            });
        })()));
        await Promise.all(models);
        world.ready = true;
    }

    function dispose(world) {
        if (!world.engine) return;
        const { filament, engine, loader, scene } = world;
        for (const asset of world.assets) {
            scene.removeEntities(asset.getEntities());
            loader.destroyAsset(asset);
        }
        loader?.delete();
        scene.setSkybox(null);
        scene.setIndirectLight(null);
        if (world.sun) {
            scene.remove(world.sun);
            engine.destroyEntity(world.sun);
            filament.EntityManager.get().destroy(world.sun);
        }
        engine.destroyView(world.view);
        engine.destroyCameraComponent(world.cameraEntity);
        filament.EntityManager.get().destroy(world.cameraEntity);
        engine.destroySkybox(world.sky);
        engine.destroyIndirectLight(world.ambient);
        engine.destroyRenderer(world.renderer);
        engine.destroyScene(scene);
        engine.destroySwapChain(world.swap);
        filament.Engine.destroy(engine);
        if (world.blit) {
            const { gl, program, vao, texture } = world.blit;
            gl.deleteProgram(program);
            gl.deleteVertexArray(vao);
            gl.deleteTexture(texture);
        }
    }

    function setupBlit(gl) {
        function shader(type, source) {
            const handle = gl.createShader(type);
            gl.shaderSource(handle, source);
            gl.compileShader(handle);
            if (!gl.getShaderParameter(handle, gl.COMPILE_STATUS)) {
                const error = new Error(gl.getShaderInfoLog(handle));
                gl.deleteShader(handle);
                throw error;
            }
            return handle;
        }
        const vertex = shader(gl.VERTEX_SHADER, `#version 300 es
            out vec2 uv;
            void main() {
                uv = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
                gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
            }`);
        const fragment = shader(gl.FRAGMENT_SHADER, `#version 300 es
            precision mediump float;
            in vec2 uv;
            uniform sampler2D frameTexture;
            out vec4 color;
            void main() { color = texture(frameTexture, uv); }`);
        const program = gl.createProgram();
        gl.attachShader(program, vertex);
        gl.attachShader(program, fragment);
        gl.linkProgram(program);
        gl.deleteShader(vertex);
        gl.deleteShader(fragment);
        if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
            const error = new Error(gl.getProgramInfoLog(program));
            gl.deleteProgram(program);
            throw error;
        }
        return { gl, program, vao: gl.createVertexArray(), texture: gl.createTexture(), width: 0, height: 0,
            uniform: gl.getUniformLocation(program, "frameTexture") };
    }

    function present(world, gl) {
        if (!world.blit || world.blit.gl !== gl) world.blit = setupBlit(gl);
        const { program, vao, texture, uniform } = world.blit;
        const previousProgram = gl.getParameter(gl.CURRENT_PROGRAM);
        const previousVAO = gl.getParameter(gl.VERTEX_ARRAY_BINDING);
        const activeTexture = gl.getParameter(gl.ACTIVE_TEXTURE);
        const viewport = gl.getParameter(gl.VIEWPORT);
        const mask = gl.getParameter(gl.COLOR_WRITEMASK);
        const flip = gl.getParameter(gl.UNPACK_FLIP_Y_WEBGL);
        const unpack = gl.getParameter(gl.PIXEL_UNPACK_BUFFER_BINDING);
        const states = [gl.BLEND, gl.DEPTH_TEST, gl.SCISSOR_TEST, gl.CULL_FACE, gl.STENCIL_TEST];
        const enabled = states.map(state => gl.isEnabled(state));
        gl.activeTexture(gl.TEXTURE0);
        const previousTexture = gl.getParameter(gl.TEXTURE_BINDING_2D);
        const previousSampler = gl.getParameter(gl.SAMPLER_BINDING);
        try {
            states.forEach(state => gl.disable(state));
            // Compose binds the preview framebuffer but retains its previous viewport.
            gl.viewport(0, 0, world.outputWidth, world.outputHeight);
            gl.colorMask(true, true, true, true);
            gl.bindBuffer(gl.PIXEL_UNPACK_BUFFER, null);
            gl.bindSampler(0, null);
            gl.bindTexture(gl.TEXTURE_2D, texture);
            gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, true);
            if (world.blit.width !== world.canvas.width || world.blit.height !== world.canvas.height) {
                world.blit.width = world.canvas.width;
                world.blit.height = world.canvas.height;
                gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
                gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
                gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
                gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
                gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, world.blit.width, world.blit.height,
                    0, gl.RGBA, gl.UNSIGNED_BYTE, null);
            }
            gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, gl.RGBA, gl.UNSIGNED_BYTE, world.canvas);
            gl.bindVertexArray(vao);
            gl.useProgram(program);
            gl.uniform1i(uniform, 0);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
        } finally {
            gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, flip);
            gl.bindTexture(gl.TEXTURE_2D, previousTexture);
            gl.bindSampler(0, previousSampler);
            gl.bindBuffer(gl.PIXEL_UNPACK_BUFFER, unpack);
            gl.activeTexture(activeTexture);
            gl.bindVertexArray(previousVAO);
            gl.useProgram(previousProgram);
            gl.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            gl.colorMask(...mask);
            states.forEach((state, index) => { if (enabled[index]) gl.enable(state); });
        }
    }

    function getCharacter(world, player, name, path) {
        const slot = player ? 0 : 1;
        const current = world.current[slot];
        if (current?.name !== name) {
            if (current?.loaded) world.scene.removeEntities(current.loaded.entities);
            const selected = { name };
            world.current[slot] = selected;
            let cached = world.characters.get(name);
            if (!cached) {
                cached = track(world, (async () => {
                    const { asset, instances: [instance], bounds } = await loadAsset(world, path);
                    const entities = instanceEntities(world.filament, instance);
                    configureShadows(world, entities, true);
                    return { asset, instance, bounds, entities };
                })());
                world.characters.set(name, cached);
            }
            selected.promise = cached.then(loaded => {
                if (!world.abort.signal.aborted && world.current[slot] === selected) {
                    selected.loaded = loaded;
                    world.scene.addEntities(loaded.entities);
                }
            }, error => { if (!world.abort.signal.aborted) world.failure = error.message; });
        }
        return world.current[slot]?.loaded;
    }

    Object.assign(globalThis, {
        runnerWebCreate() {
            const id = nextHandle++;
            scenes.set(id, { models: [], pools: new Map(), characters: new Map(), current: [],
                pending: new Set(), abort: new AbortController(), assets: new Set(), failure: null });
            return id;
        },
        runnerWebRegister(id, name, path, instances, castsShadow) { scenes.get(id).models.push([name, path, instances, castsShadow]); },
        runnerWebStart(id) {
            const world = scenes.get(id);
            track(world, start(world)).catch(error => {
                if (!world.abort.signal.aborted) {
                    console.error("Initialisation Filament", error);
                    world.failure = error.message;
                }
            });
        },
        runnerWebFailure(id) { return scenes.get(id).failure; },
        runnerWebBegin(id, width, height, highQuality) {
            const world = scenes.get(id);
            if (!world.ready || world.failure || width < 1 || height < 1) return false;
            const limit = Math.min(highQuality ? 3840 : 1100, world.textureLimit);
            const pixelBudget = highQuality ? 3840 * 2160 : 1100 * 720;
            const scale = Math.min(1, limit / Math.max(width, height),
                Math.sqrt(pixelBudget / (width * height)),
                world.viewportLimits[0] / width, world.viewportLimits[1] / height);
            const w = Math.max(1, Math.floor(width * scale));
            const h = Math.max(1, Math.floor(height * scale));
            if (world.canvas.width !== w || world.canvas.height !== h) {
                world.canvas.width = w;
                world.canvas.height = h;
                world.view.setViewport([0, 0, w, h]);
            }
            world.aspect = width / height;
            world.outputWidth = width;
            world.outputHeight = height;
            if (world.highQuality !== highQuality) {
                const aa = world.filament.View$AntiAliasing;
                const lights = world.engine.getLightManager();
                const sun = lights.getInstance(world.sun);
                lights.setShadowCaster(sun, highQuality);
                sun.delete();
                world.view.setAntiAliasing(highQuality ? aa.FXAA : aa.NONE);
                world.view.setAmbientOcclusionOptions({ enabled: highQuality, radius: .7,
                    intensity: .85, resolution: .5, power: 1.1 });
                world.view.setBloomOptions({ enabled: highQuality, strength: .07,
                    resolution: 192, levels: 5, threshold: true });
                world.highQuality = highQuality;
            }
            if (!world.transforms) world.transforms = world.engine.getTransformManager();
            for (const pool of world.pools.values()) pool.used = 0;
            return true;
        },
        runnerWebAtmosphere(id, red, green, blue, density, sunlight) {
            const world = scenes.get(id);
            if (world.density === density) return;
            world.density = density;
            world.sky.setColor([red, green, blue, 1]);
            const lights = world.engine.getLightManager();
            const sun = lights.getInstance(world.sun);
            lights.setIntensity(sun, sunlight);
            sun.delete();
            world.view.setFogOptions({ enabled: true, distance: 8, density, heightFalloff: .13,
                color: [red, green, blue], maximumOpacity: .97, inScatteringStart: 18, inScatteringSize: 42 });
        },
        runnerWebObject(id, name, x, y, z, angle, sx, sy, sz, height) {
            const world = scenes.get(id);
            const pool = world.pools.get(name);
            if (!pool || pool.used >= pool.instances.length) return;
            const instance = pool.instances[pool.used++];
            if (height > 0) {
                const { min, max } = pool.bounds;
                const scale = height / Math.max(max[1] - min[1], .12);
                setTransform(world, instance, x, y, z, angle, 0, scale, scale, scale,
                    -(max[0] + min[0]) / 2, -min[1], -(max[2] + min[2]) / 2);
            } else {
                setTransform(world, instance, x, y, z, angle, 0, sx, sy, sz);
            }
        },
        runnerWebPrepareActor(id, player, name, path) {
            return Boolean(getCharacter(scenes.get(id), player, name, path));
        },
        runnerWebActor(id, player, name, x, y, z, clip, clipName, time, phase, loop,
            previous, previousName, previousTime, previousPhase, previousLoop, blend, yaw = 0) {
            const world = scenes.get(id);
            const loaded = world.current[player ? 0 : 1].loaded;
            const { instance, bounds: { min, max } } = loaded;
            if (!loaded.animator) {
                loaded.animator = instance.getAnimator();
                loaded.clips = new Map();
                for (let index = 0; index < loaded.animator.getAnimationCount(); index++) {
                    loaded.clips.set(loaded.animator.getAnimationName(index), index);
                }
            }
            const animator = loaded.animator;
            const count = animator.getAnimationCount();
            const named = loaded.clips.get(clipName);
            if (count > 0) {
                clip = named ?? Math.min(clip, count - 1);
                animator.applyAnimation(clip, sampleAnimation(animator, clip, named !== undefined, time, phase, loop));
                if (blend < 1) {
                    const previousNamed = loaded.clips.get(previousName);
                    previous = previousNamed ?? Math.min(previous, count - 1);
                    if (previous !== clip) animator.applyCrossFade(previous, sampleAnimation(animator, previous,
                        previousNamed !== undefined, previousTime, previousPhase, previousLoop), blend);
                }
            }
            const rosie = name === "rosie";
            const scale = (player ? 2.05 : 2.25) / Math.max(.1, max[1] - min[1]);
            setTransform(world, instance, x, y, z, (rosie ? 90 : 0) + yaw, 0,
                scale, scale, scale, -(max[0] + min[0]) / 2, -min[1], -(max[2] + min[2]) / 2);
            return named !== undefined;
        },
        runnerWebFinishActor(id, player) {
            scenes.get(id).current[player ? 0 : 1].loaded.animator.updateBoneMatrices();
        },
        runnerWebBoneCount(id, player) {
            return scenes.get(id).current[player ? 0 : 1].loaded.entities.length;
        },
        runnerWebBoneName(id, player, index) {
            const loaded = scenes.get(id).current[player ? 0 : 1].loaded;
            return loaded.asset.getName(loaded.entities[index]) || null;
        },
        runnerWebCharacterBound(id, player, upper) {
            const bounds = scenes.get(id).current[player ? 0 : 1].loaded.bounds;
            return (upper ? bounds.max : bounds.min)[1];
        },
        runnerWebBoneBuffer() {
            return { values: new Float32Array(16), get(index) { return this.values[index]; },
                set(index, value) { this.values[index] = value; } };
        },
        runnerWebReadBone(id, player, index, local, worldTransform) {
            const world = scenes.get(id);
            const entity = world.current[player ? 0 : 1].loaded.entities[index];
            const transforms = world.engine.getTransformManager();
            if (!transforms.hasComponent(entity)) return false;
            const bone = transforms.getInstance(entity);
            local.values.set(transforms.getTransform(bone));
            worldTransform.values.set(transforms.getWorldTransform(bone));
            return true;
        },
        runnerWebWriteBone(id, player, index, local) {
            const world = scenes.get(id);
            const entity = world.current[player ? 0 : 1].loaded.entities[index];
            const transforms = world.engine.getTransformManager();
            transforms.setTransform(transforms.getInstance(entity), local.values);
        },
        runnerWebCamera(id, x, y, z, fx, fy, fz, fov) {
            const world = scenes.get(id);
            world.camera.setProjectionFov(fov, world.aspect, .1, 160, world.filament.Camera$Fov.VERTICAL);
            world.camera.lookAt([x, y, z], [fx, fy, fz], [0, 1, 0]);
        },
        runnerWebEnd(id) {
            const world = scenes.get(id);
            for (const pool of world.pools.values()) {
                for (let index = pool.visible; index < pool.used; ++index) world.scene.addEntities(pool.entities[index]);
                for (let index = pool.used; index < pool.visible; ++index) world.scene.removeEntities(pool.entities[index]);
                pool.visible = pool.used;
            }
            world.renderer.render(world.swap, world.view);
            return true;
        },
        runnerWebPresent(id, gl) {
            const world = scenes.get(id);
            try { present(world, gl); }
            catch (error) { world.failure = error.message; }
        },
        runnerWebDestroy(id) {
            const world = scenes.get(id);
            if (!world) return;
            scenes.delete(id);
            world.abort.abort();
            // Wait for asset loads to settle before destroying the engine they use.
            Promise.allSettled([...world.pending]).then(() => dispose(world));
        },
    });

    function soundBuffer(audio, name) {
        if (!audio.buffers.has(name)) {
            const extension = ["coin", "click", "heartbeat"].includes(name) ? "wav" : "m4a";
            const promise = fetch(assetUrl(`audio/${name}.${extension}`), { signal: audio.abort.signal })
                .then(response => {
                    if (!response.ok) throw new Error(`Son introuvable : ${name}`);
                    return response.arrayBuffer();
                })
                .then(bytes => audio.context.decodeAudioData(bytes));
            audio.buffers.set(name, promise);
        }
        return audio.buffers.get(name);
    }

    function setMusic(audio, name) {
        if (audio.name === name && (audio.music || audio.loadingMusic || name === null)) return;
        if (audio.music) audio.music.stop();
        audio.music = null;
        audio.loadingMusic = false;
        audio.name = name;
        const revision = ++audio.revision;
        if (!name || !audio.unlocked) return;
        audio.loadingMusic = true;
        soundBuffer(audio, name).then(buffer => {
            if (revision !== audio.revision || audio.abort.signal.aborted) return;
            const source = audio.context.createBufferSource();
            const gain = audio.context.createGain();
            gain.gain.value = .28;
            source.buffer = buffer;
            source.loop = true;
            source.connect(gain).connect(audio.context.destination);
            source.start();
            audio.music = source;
        }).catch(() => {}).finally(() => {
            if (revision === audio.revision) audio.loadingMusic = false;
        });
    }

    Object.assign(globalThis, {
        runnerWebAudioCreate() {
            const id = nextHandle++;
            const Context = window.AudioContext || window.webkitAudioContext;
            if (!Context) return id;
            const audio = { context: new Context(), buffers: new Map(), abort: new AbortController(),
                name: null, music: null, loadingMusic: false, revision: 0, unlocked: false };
            const unlock = () => {
                if (document.hidden || (audio.unlocked && audio.context.state === "running")) return;
                audio.context.resume().then(() => {
                    if (audio.abort.signal.aborted || audio.context.state !== "running") return;
                    audio.unlocked = true;
                    setMusic(audio, audio.name);
                }).catch(() => {});
            };
            const activation = { capture: true, signal: audio.abort.signal };
            window.addEventListener("pointerdown", event => {
                if (event.pointerType === "mouse") unlock();
            }, activation);
            window.addEventListener("pointerup", event => {
                if (event.pointerType !== "mouse") unlock();
            }, activation);
            window.addEventListener("touchend", unlock, activation);
            window.addEventListener("keydown", unlock, activation);
            document.addEventListener("visibilitychange", () => {
                if (document.hidden) audio.context.suspend().catch(() => {});
                else if (audio.unlocked) unlock();
            }, { signal: audio.abort.signal });
            audioPlayers.set(id, audio);
            return id;
        },
        runnerWebAudioEffect(id, name, volume) {
            const audio = audioPlayers.get(id);
            if (!audio?.unlocked) return;
            soundBuffer(audio, name).then(buffer => {
                if (audio.abort.signal.aborted) return;
                const source = audio.context.createBufferSource();
                const gain = audio.context.createGain();
                source.buffer = buffer;
                gain.gain.value = volume;
                source.connect(gain).connect(audio.context.destination);
                source.onended = () => { source.disconnect(); gain.disconnect(); };
                source.start();
            }).catch(() => {});
        },
        runnerWebAudioMusic(id, name) {
            const audio = audioPlayers.get(id);
            if (audio) setMusic(audio, name);
        },
        runnerWebAudioDestroy(id) {
            const audio = audioPlayers.get(id);
            if (!audio) return;
            audioPlayers.delete(id);
            audio.abort.abort();
            audio.context.close().catch(() => {});
        },
        runnerWebVibrate() { navigator.vibrate?.(100); },
    });
})();
