# Aquarium — a minimal PICO Spatial SDK app

A small, extensible aquarium that lives in a **volumetric window**. A glass tank floats in space
with a shoal of procedural fish that flock and steer around each other, wagging tails, rising
bubbles, sand, rocks and seaweed. A collapsible 3D shelf in front of the tank's left side shows
roughly four real model previews at a time, including partially revealed models at its edges. Swipe
continuously through it or drag a visible translucent copy into the tank to add an item. A 3D trash
bin sits beneath the shelf and lifts its lid only once a dragged object is inside the deletion zone.
Gaze at any element to highlight it, move up to two elements at once, pop bubbles, or drag an object
onto the bin to delete it. Tap or swipe across the water's top surface to send detailed, overlapping
ripples across the tank; two hands can disturb the surface independently at the same time.

Fish have names, hunger, and digestion state. Gaze and tap a fish to show its name and food bar
above it. This clear overlay follows the fish's position while remaining upright; edit the name or
tap the bar to feed it. The panel stays open while its name field is focused, and otherwise closes
from its × control, when the fish is tapped again, or after eight seconds. Fed fish produce
collectible poop; tap the poop to remove it and earn a coin.

All geometry is generated in code from primitives (`MeshResource.createSphere/Box/Cone`) or the
water's static procedural grid, so there are no model files to download. The only custom rendering
asset is the small compiled water shader bundle.

## Requirements

- PICO OS 6 device (or the PICO emulator) with developer mode enabled
- Android Studio (Ladybug or newer) / JDK 17
- Android SDK 35, build-tools 35.0.0
- The Spatial SDK artifacts come from PICO's Maven repository, already configured in
  `settings.gradle.kts` (`https://artifact.bytedance.com/repository/Volcengine`)

## Build and run

```bash
# From this directory
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open the folder in Android Studio and press Run. The launcher activity declares the window
itself in `app/src/main/AndroidManifest.xml`:

| Key | Value | Meaning |
| --- | --- | --- |
| `pico.spatial.windowcontainer.style` | `2` | Volumetric (real depth) |
| `pico.spatial.windowcontainer.defaultsize` | `1600x1400x1200` | room for the 3D shelf and trash |
| `pico.spatial.windowcontainer.resizetype` | `2` | user-resizable within content bounds |
| `pico.spatial.windowcontainer.resizerestriction` | `1` | proportional resize |
| `pico.spatial.windowcontainer.worldscaletype` | `2` | Fixed real-world scale |
| `pico.spatial.windowcontainer.materialbackground` | `0` | No panel behind the tank |

The aquarium still uses 1200 dp as its physical reference edge; the default extra width and height
hold the shelf and trash without shrinking or obscuring the tank. Content bounds allow the volume
to resize from `240x210x180` through `3200x2800x2400` dp while keeping the default proportions. The
current width drives one uniform root scale, so the aquarium, catalog, trash, attachments, physics
world, and HUD grow or shrink together rather than exposing more empty container space.

## Project map

```
app/src/main/java/com/pico/spatial/sample/aquarium/
├── Main.kt                  # DefaultWindowContainer + PicoTheme + AquariumVolume
├── platform/                # SpatialApplication (launch) and LaunchActivity
├── ui/AquariumVolume.kt     # SpatialView gestures and clear fish food/name overlay
├── scene/AquariumConfig.kt  # fish specs, palette + tank proportions (data)
├── scene/AquariumCatalog.kt # store-ready item IDs, prices, unlock state and spawn specs
├── scene/AquariumScene.kt   # scene ownership, spawning, deletion and fish-life simulation
└── ecs/
    ├── AquariumLife.kt      # fish care, weighted sinking and catalog/runtime components
    ├── Boids.kt             # BoidComponent + BoidSystem (separation/alignment/cohesion)
    ├── Movable.kt           # Drag bounds and lifecycle state shared by fish and decor
    ├── WaterRipple.kt       # Static top-water grid and lightweight GPU ripple uniform state
    ├── TailWag.kt           # TailWagComponent + TailWagSystem
    └── Bubbles.kt           # BubbleComponent + BubbleSystem
```

### Flocking

Every fish is its own entity with a `BoidComponent` (velocity, speed/force limits, tank bounds and
neighbour radii). `BoidSystem` runs each frame and adds four steering forces:

- **Separation** — push away from close neighbours, strongest at zero distance.
- **Alignment** — turn towards the average heading of nearby fish.
- **Cohesion** — drift towards the centre of the local group.
- **Bounds + wander** — soft repulsion from the glass and sand, plus a slow drift so lone fish still
  explore.

Each force is clamped to a maximum steering force, then the velocity is limited to the fish's cruise
speed. Orientation comes from the velocity: yaw faces the heading, pitch follows vertical movement,
and roll banks into turns. While a fish is dragged, its flock update pauses until it is released.

Neighbour search is O(n²), which is fine for tens of fish. For hundreds, swap the inner loop for a
spatial hash grid.

### Catalog and fish care

- Swipe vertically on the shelf or one of its previews to move the inventory continuously. Models
  slide smoothly and remain partially visible behind the shelf's edge masks; an outward drag
  instead moves a translucent, foreground-sorted copy into the aquarium, where releasing it
  spawns the opaque item. The small side control collapses the shelf.
- Drag an existing fish, rock, or plant onto the 3D trash bin beneath the shelf, then release to
  delete it. The lid stays shut until that exact release position would delete the object.
  Releasing elsewhere outside the tank returns it to valid tank bounds.
- Rocks use dynamic rigid bodies, full-response sphere colliders, reduced underwater gravity, and a
  frictional material, allowing them to collide, rebound, settle, and stack on each other. Plants
  and poop retain their lighter weighted descent. Drag sessions are tracked by stable spatial
  pointer ID and target, allowing two different objects to be moved simultaneously.
- Tap a fish to show its upright name and food bar. Edit the name or tap the bar to feed it; hunger
  rises over time and feeding schedules another poop.
- Tap highlighted poop to collect one coin. Coins are shown in the top status panel.
- Tap a highlighted bubble to pop it.
- Tap or swipe across the water surface to create overlapping, outward-moving ripples. Two hands
  can draw separate ripple trails at the same time.
- Moving a fish, rock, plant, or other movable object through the water surface in either direction
  creates a ripple whose strength follows its vertical speed. Each bubble creates a short, subtle
  ripple when it reaches the top of its rise cycle.

The water grid is uploaded once and remains immutable. Tap and interpolated swipe samples rotate
through eight `Vector4` shader slots; movable surface crossings and bubble arrivals feed those same
slots. `WaterRippleSystem` otherwise sends only one scene-time float per active frame. The vertex
shader in `water_ripple.bundle` evaluates the detailed primary, fine, and trailing rings, edge fade,
displacement, and matching lit normals for all 1,600 vertices. No per-frame vertex array calculation
or mesh-buffer upload remains on the CPU.

`AquariumCatalog` already gives every item a stable catalog ID, future coin price, unlock flag, and
spawn specification. `SceneElementComponent` gives every spawned element a stable runtime instance
ID. A future store can replace `initiallyUnlocked` with persisted ownership without changing scene
construction or the 3D shelf.

### Extending it

- **Add fish in code**: call `scene.addFish(FishSpec(...))` with any colours you like, or use
  `scene.addRandomFish()` to pick a random palette colour, size, and speed.
- **Change the starting shoal**: append a `FishSpec` to `AquariumConfig.FISH`, or edit the colour
  palette in `AquariumConfig.PALETTE`.
- **Add catalog inventory**: add a `CatalogItem` to `AquariumCatalog.items`. Fish entries carry a
  `FishSpec`; decor entries select a procedural family and scale.
- **Tune the flock**: the steering weights, acceleration cap, and drag-shake settings are constants
  at the bottom of `ecs/Boids.kt`; neighbour and separation radii are set per fish in `spawnFish`.
- **Add behaviour**: create a `Component` (override `clone()`) and a `System`, then register the
  system in `AquariumVolume` with `registerSystem<MySystem>()`. Systems query entities with
  `EntityQueryCondition.hasComponent(...)` and run every frame with `context.deltaTime`.
- **Change the environment**: tank ratios live in `AquariumConfig`; rocks, plants and bubbles are
  small lists inside `AquariumScene`.
- **Replace primitives with models**: swap `MeshResource` construction for
  `MeshResource.createWithMeshModel(...)` or an asset bundle, keeping the entity hierarchy.

## Uploading to VibeLab

1. **Push the project to GitHub.** VibeLab builds from a repository, not from an uploaded APK.
   Public repos work directly; private repos need a Deploy Key added in Creator Center.
   Do **not** commit `local.properties` (already in `.gitignore`).
2. **Note the full commit SHA** of the revision you want reviewed (40 characters, not the short
   hash). VibeLab packages that exact commit.
3. **Open Creator Center → VibeLab** at https://developer-global.picoxr.com/vibelab/ and sign in.
   Use a non-US region account: ROW packaging is supported, US packaging is not finished yet.
4. **Create the work** and choose tech stack **Android Spatial**. Paste the GitHub repository URL
   and the full commit ID.
5. **Fill the listing**:
   - Work name ≤ 50 characters, short description ≤ 80, full description ≤ 1000 (Markdown,
     H1–H3 only)
   - Poster 2560×1440 JPG/PNG ≤ 5 MB; icon 1024×1024 ≤ 4 MB (a ready-made icon is in
     `store/icon-1024.png`)
   - 1–7 screenshots at 2560×1440; up to 3 videos (1080p/1440p MP4 ≤ 500 MB each)
   - Required feature tags, plus the AI IDE and model fields
6. **Submit.** VibeLab builds and verifies the package automatically, then the work goes to manual
   review. To ship a new version, update the commit ID (or repo URL) and resubmit.

Build and device testing still need a headset or the PICO emulator (`pico-cli setup`), but none of
that is required at upload time — the repository must simply build.
