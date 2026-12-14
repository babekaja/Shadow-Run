#import "RunnerFilamentView.h"
#import <Shared/Shared.h>
#import <TargetConditionals.h>

#if !TARGET_OS_SIMULATOR
#import <QuartzCore/CAMetalLayer.h>
#import <QuartzCore/CADisplayLink.h>
#pragma clang diagnostic push
// Filament 1.56 predates the libc++ diagnostic for its half-float traits.
#pragma clang diagnostic ignored "-Winvalid-specialization"
#include <filament/Camera.h>
#include <filament/Engine.h>
#include <filament/IndirectLight.h>
#include <filament/LightManager.h>
#include <filament/RenderableManager.h>
#include <filament/Renderer.h>
#include <filament/Scene.h>
#include <filament/Skybox.h>
#include <filament/SwapChain.h>
#include <filament/TransformManager.h>
#include <filament/View.h>
#include <filament/Viewport.h>
#include <gltfio/Animator.h>
#include <gltfio/AssetLoader.h>
#include <gltfio/FilamentAsset.h>
#include <gltfio/FilamentInstance.h>
#include <gltfio/MaterialProvider.h>
#include <gltfio/ResourceLoader.h>
#include <gltfio/TextureProvider.h>
#include <gltfio/materials/uberarchive.h>
#include <math/mat4.h>
#include <utils/EntityManager.h>
#pragma clang diagnostic pop
#include <algorithm>
#include <array>
#include <cmath>
#include <string>
#include <unordered_map>
#include <vector>

using namespace filament;
using namespace filament::gltfio;
using filament::math::float3;
using filament::math::mat4f;

namespace {
struct Pool {
    FilamentAsset* asset = nullptr;
    std::vector<FilamentInstance*> instances;
    size_t used = 0;
    size_t visible = 0;
};

struct Character {
    std::string name;
    FilamentAsset* asset = nullptr;
    std::unordered_map<std::string, size_t> clips;
    SharedSkeletonManager* skeleton = nil;
    float size = 1;
    float3 offset{};
};

constexpr float radians = 0.017453292519943295f;

float animationTime(Animator& animator, size_t clip, bool named, float time, float phase, bool loop) {
    const float duration = std::max(animator.getAnimationDuration(clip), .01f);
    if (named && phase >= 0) return phase * duration;
    const bool repeat = named ? loop : clip == 0 || clip == 3 || clip == 5;
    return repeat ? std::fmod(time, duration) : std::min(time, duration);
}

void place(TransformManager& transforms, utils::Entity root, float3 position,
           float3 scale, float angle, float tilt, float3 offset) {
    auto instance = transforms.getInstance(root);
    if (!instance) return;
    const auto matrix = mat4f::translation(position)
        * mat4f::rotation(angle * radians, float3{0, 1, 0})
        * mat4f::rotation(tilt * radians, float3{1, 0, 0})
        * mat4f::scaling(scale) * mat4f::translation(offset);
    transforms.setTransform(instance, matrix);
}

void configureShadows(Engine& engine, const utils::Entity* entities, size_t count, bool casts, bool receives) {
    auto& renderables = engine.getRenderableManager();
    for (size_t index = 0; index < count; ++index) {
        const auto instance = renderables.getInstance(entities[index]);
        if (!instance) continue;
        renderables.setCastShadows(instance, casts);
        renderables.setReceiveShadows(instance, receives);
    }
}
}

@interface RunnerSkeletonPose : NSObject <SharedSkeletonPoseAccess>
- (instancetype)initWithTransforms:(TransformManager *)transforms instance:(FilamentInstance *)instance;
- (NSDictionary<NSString *, SharedInt *> *)namesInAsset:(FilamentAsset *)asset;
@end

@implementation RunnerSkeletonPose {
    TransformManager *_transforms;
    std::vector<utils::Entity> _entities;
}

- (instancetype)initWithTransforms:(TransformManager *)transforms instance:(FilamentInstance *)instance {
    self = [super init];
    if (self) {
        _transforms = transforms;
        _entities.assign(instance->getEntities(), instance->getEntities() + instance->getEntityCount());
    }
    return self;
}

- (NSDictionary<NSString *, SharedInt *> *)namesInAsset:(FilamentAsset *)asset {
    NSMutableDictionary<NSString *, SharedInt *> *names = [NSMutableDictionary dictionary];
    for (size_t index = 0; index < _entities.size(); ++index) {
        if (const char *name = asset->getName(_entities[index])) names[@(name)] = [SharedInt numberWithInt:int(index)];
    }
    return names;
}

- (BOOL)readEntity:(int32_t)entity local:(SharedKotlinFloatArray *)local world:(SharedKotlinFloatArray *)world {
    const auto bone = _transforms->getInstance(_entities[entity]);
    if (!bone) return NO;
    const auto& relative = _transforms->getTransform(bone);
    const auto& global = _transforms->getWorldTransform(bone);
    for (int32_t index = 0; index < 16; ++index) {
        [local setIndex:index value:relative[index / 4][index % 4]];
        [world setIndex:index value:global[index / 4][index % 4]];
    }
    return YES;
}

- (void)writeEntity:(int32_t)entity local:(SharedKotlinFloatArray *)local {
    const auto bone = _transforms->getInstance(_entities[entity]);
    if (!bone) return;
    mat4f matrix;
    for (int32_t index = 0; index < 16; ++index) matrix[index / 4][index % 4] = [local getIndex:index];
    _transforms->setTransform(bone, matrix);
}
@end

@interface RunnerFilamentView () <SharedRunnerSceneTarget>
- (void)renderFrame:(CADisplayLink *)link;
@end

@interface RunnerFrameLink : NSObject
@property (nonatomic, weak) RunnerFilamentView *view;
- (void)tick:(CADisplayLink *)link;
@end

@implementation RunnerFrameLink
- (void)tick:(CADisplayLink *)link {
    [self.view renderFrame:link];
}
@end

@implementation RunnerFilamentView {
    SharedRunnerGame *_game;
    SharedRunnerScene *_layout;
    void (^_onReady)(void);
    void (^_onError)(NSString *);
    CADisplayLink *_displayLink;
    BOOL _failed;
    Engine *_engine;
    Scene *_scene;
    View *_renderView;
    Renderer *_renderer;
    Camera *_camera;
    SwapChain *_swap;
    Skybox *_sky;
    IndirectLight *_ambient;
    MaterialProvider *_materials;
    AssetLoader *_loader;
    ResourceLoader *_resources;
    TextureProvider *_textures;
    utils::Entity _cameraEntity;
    utils::Entity _sun;
    SharedRunnerAtmosphere *_lastAtmosphere;
    BOOL _hasQuality;
    BOOL _lastQuality;
    std::unordered_map<std::string, Pool> _pools;
    std::array<Character, 2> _characters;
    float _aspect;
}

+ (Class)layerClass { return CAMetalLayer.class; }

- (instancetype)initWithGame:(SharedRunnerGame *)game onReady:(void (^)(void))onReady onError:(void (^)(NSString *))onError {
    self = [super initWithFrame:CGRectZero];
    if (self) {
        _game = game;
        _layout = [[SharedRunnerScene alloc] initWithGame:game];
        _onReady = [onReady copy];
        _onError = [onError copy];
        self.userInteractionEnabled = NO;
        self.opaque = YES;
        CAMetalLayer *layer = (CAMetalLayer *)self.layer;
        layer.pixelFormat = MTLPixelFormatBGRA8Unorm;
        layer.opaque = YES;
        NSNotificationCenter *notifications = NSNotificationCenter.defaultCenter;
        [notifications addObserver:self selector:@selector(resignActive)
                              name:UIApplicationWillResignActiveNotification object:nil];
        [notifications addObserver:self selector:@selector(becomeActive)
                              name:UIApplicationDidBecomeActiveNotification object:nil];
    }
    return self;
}

- (void)didMoveToWindow {
    [super didMoveToWindow];
    if (!self.window) {
        [_displayLink invalidate];
        _displayLink = nil;
        return;
    }
    if (_failed || _displayLink) return;
    if (!_engine && ![self setupFilament]) {
        return;
    }
    [self setNeedsLayout];
    [self layoutIfNeeded];
    RunnerFrameLink *target = [RunnerFrameLink new];
    target.view = self;
    _displayLink = [CADisplayLink displayLinkWithTarget:target selector:@selector(tick:)];
    _displayLink.preferredFramesPerSecond = 60;
    [_displayLink addToRunLoop:NSRunLoop.mainRunLoop forMode:NSRunLoopCommonModes];
    _displayLink.paused = UIApplication.sharedApplication.applicationState != UIApplicationStateActive;
}

- (void)layoutSubviews {
    [super layoutSubviews];
    if (!_renderView) return;
    const CGFloat scale = self.traitCollection.displayScale;
    const CGSize size = CGSizeMake(self.bounds.size.width * scale, self.bounds.size.height * scale);
    if (size.width < 1 || size.height < 1) {
        _aspect = 0;
        return;
    }
    ((CAMetalLayer *)self.layer).drawableSize = size;
    _renderView->setViewport({0, 0, (uint32_t)size.width, (uint32_t)size.height});
    _aspect = (float)(size.width / size.height);
}

- (void)resignActive {
    _displayLink.paused = YES;
    [_game pause];
}

- (void)becomeActive { _displayLink.paused = NO; }

- (void)fail:(NSString *)message {
    if (_failed) return;
    _failed = YES;
    _displayLink.paused = YES;
    NSLog(@"Filament : %@", message);
    dispatch_async(dispatch_get_main_queue(), ^{
        self->_onError(message);
    });
}

- (void)addSun {
    _sun = utils::EntityManager::get().create();
    LightManager::ShadowOptions shadows;
    shadows.mapSize = 2048;
    shadows.shadowFar = 42;
    shadows.stable = true;
    LightManager::Builder(LightManager::Type::DIRECTIONAL)
        .color({1, .86f, .69f}).intensity(94000).direction({-.52f, -.77f, .38f})
        .castShadows(true).shadowOptions(shadows).build(*_engine, _sun);
    _scene->addEntity(_sun);
}

- (void)atmosphereAtmosphere:(SharedRunnerAtmosphere *)atmosphere {
    if (_lastAtmosphere == atmosphere) return;
    _lastAtmosphere = atmosphere;
    const float3 color{atmosphere.red, atmosphere.green, atmosphere.blue};
    _sky->setColor({color.r, color.g, color.b, 1});
    auto& lights = _engine->getLightManager();
    lights.setIntensity(lights.getInstance(_sun), atmosphere.sunlight);
    View::FogOptions fog;
    fog.enabled = true;
    fog.distance = 8;
    fog.density = atmosphere.density;
    fog.heightFalloff = .13f;
    fog.color = color;
    fog.maximumOpacity = .97f;
    fog.inScatteringStart = 18;
    fog.inScatteringSize = 42;
    _renderView->setFogOptions(fog);
}

- (void)configureQuality {
    const BOOL high = _game.highQuality;
    if (_hasQuality && _lastQuality == high) return;
    _hasQuality = YES;
    _lastQuality = high;
    _renderView->setShadowingEnabled(high);
    _renderView->setAntiAliasing(high ? View::AntiAliasing::FXAA : View::AntiAliasing::NONE);
    View::AmbientOcclusionOptions occlusion;
    occlusion.enabled = high;
    occlusion.radius = .7f;
    occlusion.intensity = .85f;
    occlusion.resolution = .5f;
    occlusion.power = 1.1f;
    _renderView->setAmbientOcclusionOptions(occlusion);
    View::BloomOptions bloom;
    bloom.enabled = high;
    bloom.strength = .07f;
    bloom.resolution = 192;
    bloom.levels = 5;
    bloom.threshold = true;
    _renderView->setBloomOptions(bloom);
}

- (NSData *)modelData:(NSString *)relativePath {
    NSBundle *bundle = NSBundle.mainBundle;
    NSURL *url = [[bundle.bundleURL URLByAppendingPathComponent:@"ShadowAssets" isDirectory:YES]
                  URLByAppendingPathComponent:relativePath];
    NSData *data = [NSData dataWithContentsOfURL:url];
    NSURL *resources = bundle.resourceURL;
    if (!data && resources && ![resources isEqual:bundle.bundleURL]) {
        url = [[resources URLByAppendingPathComponent:@"ShadowAssets" isDirectory:YES]
               URLByAppendingPathComponent:relativePath];
        data = [NSData dataWithContentsOfURL:url];
    }
    return data;
}

- (BOOL)setupFilament {
    _engine = Engine::create(Engine::Backend::METAL);
    if (!_engine) {
        [self fail:@"Le moteur Metal de Filament n’a pas démarré."];
        return NO;
    }
    _swap = _engine->createSwapChain((__bridge void *)self.layer);
    _scene = _engine->createScene();
    _renderView = _engine->createView();
    _renderer = _engine->createRenderer();
    _cameraEntity = utils::EntityManager::get().create();
    _camera = _engine->createCamera(_cameraEntity);
    _renderView->setScene(_scene);
    _renderView->setCamera(_camera);
    _camera->setExposure(16, 1.f / 125, 125);
    _sky = Skybox::Builder().color({.135f, .23f, .20f, 1}).build(*_engine);
    const float3 irradiance{.64f, .78f, 1};
    _ambient = IndirectLight::Builder().irradiance(1, &irradiance).intensity(26000).build(*_engine);
    _scene->setSkybox(_sky);
    _scene->setIndirectLight(_ambient);
    [self addSun];

    _materials = createUbershaderProvider(_engine, UBERARCHIVE_DEFAULT_DATA, UBERARCHIVE_DEFAULT_SIZE);
    _loader = AssetLoader::create({_engine, _materials});
    if (!_loader) {
        [self fail:@"Le chargeur GLB de Filament n’a pas démarré."];
        return NO;
    }
    _resources = new ResourceLoader({_engine, nullptr, true});
    _textures = createStbProvider(_engine);
    _resources->addTextureProvider("image/png", _textures);
    _resources->addTextureProvider("image/jpeg", _textures);
    for (SharedRunnerModel *model in SharedRunnerAssets.shared.models) {
        NSData *data = [self modelData:model.path];
        if (data.length == 0) {
            [self fail:[NSString stringWithFormat:@"Le modèle %@ est illisible dans le paquet iOS.", model.path]];
            return NO;
        }
        auto& pool = _pools[model.name.UTF8String];
        pool.instances.resize(model.instances);
        pool.asset = _loader->createInstancedAsset(static_cast<const uint8_t *>(data.bytes),
                                                   (uint32_t)data.length, pool.instances.data(),
                                                   pool.instances.size());
        if (!pool.asset) {
            [self fail:[NSString stringWithFormat:@"Filament ne peut pas ouvrir le modèle %@.", model.path]];
            return NO;
        }
        // ResourceLoader returns false only if the asset's resources were already loaded.
        _resources->loadResources(pool.asset);
        pool.asset->releaseSourceData();
        for (auto *instance : pool.instances) {
            configureShadows(*_engine, instance->getEntities(), instance->getEntityCount(),
                model.castsShadow, ![model.name isEqualToString:@"shadow"]);
        }
    }
    return YES;
}

- (void)renderFrame:(CADisplayLink *)link {
    if (_failed || !_swap || _aspect <= 0) return;
    [self configureQuality];
    for (auto& entry : _pools) entry.second.used = 0;
    [_layout renderTarget:self aspect:_aspect];
    for (auto& entry : _pools) {
        auto& pool = entry.second;
        for (size_t i = pool.visible; i < pool.used; ++i) {
            auto *instance = pool.instances[i];
            _scene->addEntities(instance->getEntities(), instance->getEntityCount());
        }
        for (size_t i = pool.used; i < pool.visible; ++i) {
            auto *instance = pool.instances[i];
            _scene->removeEntities(instance->getEntities(), instance->getEntityCount());
        }
        pool.visible = pool.used;
    }
    if (_renderer->beginFrame(_swap, uint64_t(link.timestamp * 1e9))) {
        _renderer->render(_renderView);
        _renderer->endFrame();
        if (!_failed && _onReady) {
            void (^ready)(void) = _onReady;
            _onReady = nil;
            ready();
        }
    }
}

- (void)objectAtModel:(NSString *)model x:(float)x y:(float)y z:(float)z angle:(float)angle
               scaleX:(float)sx scaleY:(float)sy scaleZ:(float)sz fitHeight:(float)height {
    const auto found = _pools.find(model.UTF8String);
    if (found == _pools.end()) return;
    auto& pool = found->second;
    if (pool.used >= pool.instances.size()) return;
    auto root = pool.instances[pool.used++]->getRoot();
    float3 scale{sx, sy, sz};
    float3 offset{0};
    if (height > 0) {
        const auto bounds = pool.asset->getBoundingBox();
        const auto center = bounds.center();
        scale = float3(height / std::max(bounds.max.y - bounds.min.y, .12f));
        offset = {-center.x, -bounds.min.y, -center.z};
    }
    place(_engine->getTransformManager(), root, {x, y, z}, scale, angle, 0, offset);
}

- (void)removeCharacter:(Character&)character {
    if (!character.asset) return;
    _scene->removeEntities(character.asset->getEntities(), character.asset->getEntityCount());
    _loader->destroyAsset(character.asset);
    character = {};
}

- (void)actorPlayer:(BOOL)player name:(NSString *)name pose:(SharedPose *)pose animation:(SharedRunnerAnimation *)motion {
    auto& character = _characters[player ? 0 : 1];
    if (character.name != name.UTF8String) {
        [self removeCharacter:character];
        NSData *data = [self modelData:[SharedRunnerAssets.shared characterPathName:name]];
        if (data.length) {
            character.asset = _loader->createAsset(static_cast<const uint8_t *>(data.bytes), (uint32_t)data.length);
        }
        if (!character.asset) {
            [self fail:[NSString stringWithFormat:@"Impossible de charger le personnage %@.", name]];
            return;
        }
        _resources->loadResources(character.asset);
        character.name = name.UTF8String;
        auto *instance = character.asset->getInstance();
        auto *animator = instance->getAnimator();
        for (size_t index = 0; index < animator->getAnimationCount(); ++index) {
            if (const auto *clip = animator->getAnimationName(index)) character.clips.emplace(clip, index);
        }
        const auto bounds = character.asset->getBoundingBox();
        const auto center = bounds.center();
        character.size = (player ? 2.05f : 2.25f) / std::max(bounds.max.y - bounds.min.y, .1f);
        character.offset = {-center.x, -bounds.min.y, -center.z};
        RunnerSkeletonPose *poseAccess = [[RunnerSkeletonPose alloc]
            initWithTransforms:&_engine->getTransformManager() instance:instance];
        character.skeleton = [[SharedSkeletonManager alloc] initWithAccess:poseAccess
            entities:[poseAccess namesInAsset:character.asset] baseY:bounds.min.y scale:character.size];
        character.asset->releaseSourceData();
        configureShadows(*_engine, instance->getEntities(), instance->getEntityCount(), true, true);
        _scene->addEntities(character.asset->getEntities(), character.asset->getEntityCount());
    }
    auto *instance = character.asset->getInstance();
    auto *animator = instance->getAnimator();
    const auto count = animator->getAnimationCount();
    place(_engine->getTransformManager(), instance->getRoot(),
          {pose.x, pose.y, pose.z}, float3(character.size),
          (character.name == "rosie" ? 90 : 0) + pose.yaw, 0, character.offset);
    if (count) {
        const auto named = character.clips.find(motion.clipName.UTF8String);
        const bool found = named != character.clips.end();
        const auto clip = found ? named->second : std::min(size_t(motion.clip), count - 1);
        animator->applyAnimation(clip, animationTime(*animator, clip, found, motion.time, motion.phase, motion.loop));
        if (motion.blend < 1) {
            const auto previousNamed = character.clips.find(motion.previousName.UTF8String);
            const bool previousFound = previousNamed != character.clips.end();
            const auto previous = previousFound ? previousNamed->second : std::min(size_t(motion.previousClip), count - 1);
            if (previous != clip) {
                animator->applyCrossFade(previous, animationTime(*animator, previous, previousFound,
                    motion.previousTime, motion.previousPhase, motion.previousLoop), motion.blend);
            }
        }
        if (found && _game.highQuality) {
            [character.skeleton applySceneDistance:_game.distance clock:_game.animationTime influence:motion.footContact];
        }
        animator->updateBoneMatrices();
    }
}

- (void)cameraX:(float)x y:(float)y z:(float)z focusX:(float)fx focusY:(float)fy
         focusZ:(float)fz verticalFov:(float)fov {
    _camera->setProjection(fov, _aspect, .1, 160, Camera::Fov::VERTICAL);
    _camera->lookAt({x, y, z}, {fx, fy, fz}, {0, 1, 0});
}

- (void)dealloc {
    [NSNotificationCenter.defaultCenter removeObserver:self];
    [_displayLink invalidate];
    if (!_engine) return;
    for (auto& character : _characters) [self removeCharacter:character];
    for (const auto& entry : _pools) {
        if (entry.second.asset) {
            auto *asset = entry.second.asset;
            _scene->removeEntities(asset->getEntities(), asset->getEntityCount());
            _loader->destroyAsset(asset);
        }
    }
    delete _resources;
    delete _textures;
    AssetLoader::destroy(&_loader);
    if (_materials) _materials->destroyMaterials();
    delete _materials;
    if (_sun) {
        _scene->remove(_sun);
        _engine->destroy(_sun);
        utils::EntityManager::get().destroy(_sun);
    }
    _scene->setSkybox(nullptr);
    _scene->setIndirectLight(nullptr);
    _engine->destroy(_ambient);
    _engine->destroy(_sky);
    _engine->destroy(_renderView);
    _engine->destroyCameraComponent(_cameraEntity);
    utils::EntityManager::get().destroy(_cameraEntity);
    _engine->destroy(_scene);
    _engine->destroy(_renderer);
    _engine->destroy(_swap);
    Engine::destroy(&_engine);
}
@end

#else

@implementation RunnerFilamentView
- (instancetype)initWithGame:(SharedRunnerGame *)game onReady:(void (^)(void))onReady onError:(void (^)(NSString *))onError {
    return [super initWithFrame:CGRectZero];
}
@end

#endif
