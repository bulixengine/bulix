# EnderFrameLib

[Read the guides / 利用ガイド](https://nishiyu24.github.io/EnderFrameLib/) · [Local preview](scripts/docs-site/README.md) · [Documentation index](docs/README.md)

[![Java 21+ (desktop & Vulkan modules: 25)](https://img.shields.io/badge/Java-21%2B_%28desktop%2FVulkan%3A_25%29-blue.svg)](https://openjdk.org/projects/jdk/21/)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Mod License: MIT](https://img.shields.io/badge/Mod_License-MIT-green.svg)](mod/LICENSE)

This repository holds **Bulix**, an **in-process, pure-Java HTML/CSS UI rendering engine** (`:core`, `:core-gl`, `:core-lwjgl`, `:core-vulkan`, `:core-desktop`; the core runs on Java 21), and **EnderFrameLib**, an **optional Minecraft 1.21.1 (NeoForge) integration mod** built on top of the engine.

The core engine has **zero dependencies on Minecraft or NeoForge**. It parses HTML5 documents, cascades and animates CSS, runs Flexbox / Grid / Block / Table / Multicolumn / Vertical-writing layout, shapes text using OS or `@font-face` fonts, and renders through interchangeable CPU, OpenGL 3.2+, and Vulkan 1.1 backends — suitable for desktop tools, custom game engines, server-side headless image generation, and embedded UI overlays. The `mod/` build adds a full-featured Minecraft mod integration (GUI screens, HUDs, in-world block/hologram/item displays, headless `UIState` networking, and `<mc-*>` elements) as one host implementation of that engine.

> **Status:** Usable, pre-1.0 API evolution in practice (artifact version `2.0.0`). The supported public surface is the set of packages the `io.github.bulixengine.core` module exports (`web`, `ui`, `ui.css`, `host`, `extension`, `platform`, `inspect`, `testing` and their listed sub-packages); every artifact is an explicit JPMS module, so the implementation packages are not readable on the module path and are subject to change. The engine is published as **Bulix** (group and packages `io.github.bulixengine`, artifacts `bulix-core`, `bulix-gl`, `bulix-lwjgl`, `bulix-vulkan`, `bulix-desktop`, JPMS names `io.github.bulixengine.core` … `.desktop`, public entry type `BulixEngine`) from the first public release on (alpha → beta → RC → v2.0.0 GA on Maven Central); the Minecraft mod keeps its own name, mod id and package `com.nishiyu.enderframelib`.

---

## Table of Contents

- [What Is EnderFrameLib?](#what-is-enderframelib)
- [Why Not a Browser Wrapper or Hand-Coded Widgets?](#why-not-a-browser-wrapper-or-hand-coded-widgets)
- [Modular Architecture](#modular-architecture)
- [Core Engine Capabilities](#core-engine-capabilities)
- [Optional Minecraft Integration (NeoForge Mod)](#optional-minecraft-integration-neoforge-mod)
- [Scope, Performance, and Fidelity](#scope-performance-and-fidelity)
- [Using the Standalone Engine (`:core`)](#using-the-standalone-engine-core)
- [Using the Minecraft 1.21.1 Integration](#using-the-minecraft-1211-integration)
- [Supported HTML, CSS, and Extensions](#supported-html-css-and-extensions)
- [Migration & Breaking Changes](#migration--breaking-changes)
- [Not Supported](#not-supported)
- [Building from Source & Project Layout](#building-from-source--project-layout)
- [Documentation Map](#documentation-map)
- [Contributing & License](#contributing--license)

---

## What Is EnderFrameLib?

Most Java applications that want modern, flexible interfaces face an awkward choice: either hand-place widgets with ad-hoc coordinate math, or embed an external browser process (CEF / Chromium / WebView2) that brings hundreds of megabytes of native runtime, cross-process IPC, and a JavaScript boundary.

Bulix takes a third path: **a compact, deterministic HTML/CSS layout and rendering engine written directly in standard Java 21**, paired with a thin, API-neutral GPU abstraction (RHI) and a tile-parallel software rasterizer.

This repository consists of two layers:

1. **The Engine (`:core` + `:core-gl` / `:core-lwjgl` / `:core-vulkan` / `:core-desktop`)** — A standalone Java library for embedding HTML/CSS surfaces into any JVM application, game engine, or headless pipeline. It exposes a clean Java API (`BulixEngine` and its `View`s, `Window`/`Document`, `UI` DSL, and explicitly registered `extension` packages) with no game-specific assumptions.
2. **The Minecraft Integration (`mod/`, a separate Gradle build)** — A NeoForge 1.21.1 mod built on top of the published engine artifacts that showcases what a host application can build with the engine: player screens, HUD overlays, interactive in-world multiblock panels, floating holograms, held-item displays, datapack UIs, and tick-synchronized server/client state.

---

## Why Not a Browser Wrapper or Hand-Coded Widgets?

Bulix is designed specifically for **in-process, frame-budgeted UIs** (144 Hz overlays, game HUDs, interactive inspectors, diagnostic panels, automated PNG rendering) rather than arbitrary web browsing:

- **Zero external browser runtime & zero JVM flags in the core.** `:core` runs on standard JDK 21 (`ByteBuffer` + `VarHandle`) with no preview APIs, no `java.lang.foreign`, no `--add-opens`, no native library (fonts are read by a pure-Java sfnt reader), and no Chromium subprocesses. Only the optional Java 25 modules that talk to the OS (`:core-desktop`, `:core-vulkan`) use FFM and need `--enable-native-access`.
- **Direct Java-to-DOM ownership.** Application code, declarative UI builders (`ui.UI`), and data bindings mutate a single live DOM directly in Java — no JSON serialization over IPC and no virtual-DOM tree diffing.
- **Frame-budget engineering.**
  - **Idle-frame skipping:** When nothing changes, frames cost nothing (no restyle, no relayout, no draw).
  - **Off-heap columnar arena & Bloom selector filtering:** Node flags and properties are packed for cache locality, and selector matching skips non-matching subtrees early.
  - **Retained incremental patching:** `:hover`, text edits, child slice insertions/removals, and scroll offsets update only affected layout/display-list slices rather than rebuilding the whole page.
- **Three interchangeable backends with pixel parity.** Run headlessly on CPU (no GPU or window server required in CI/servers), draw via OpenGL 3.2+ Core (`:core-gl`), or draw via Vulkan 1.1 (`:core-vulkan`). Both GPU backends share the same single-source SDF shader pipeline and fall back seamlessly to CPU rasterization for rare shapes.
- **Host GPU & custom element interop.** Share an existing OpenGL or Vulkan device/context (`HostGpu`) without breaking host ownership, and register custom elements, element behaviors and host services with explicit per-view extensions (`extension.Extension`).

---

## Modular Architecture

The engine and its backends are cleanly split into six Gradle modules. `:core` does not depend on OpenGL, GLFW, Vulkan, or Minecraft; backends and window hosts are discovered dynamically via `ServiceLoader`.

| Gradle Module | Artifact (`io.github.bulixengine`) | Responsibility | Dependencies |
| :--- | :--- | :--- | :--- |
| **`:core`** | `bulix-core` | HTML5 tree builder, CSS cascade/animations, Flexbox/Grid/Block/Table/Multicol/Vertical layout, text shaping, `<scene-3d>` core, 64×64 tile-parallel CPU rasterizer, RHI, public API & SPI | Pure Java 21 (own sfnt font reader/rasterizer, no LWJGL), SLF4J (Gson at runtime only, for glTF) |
| **`:core-gl`** | `bulix-gl` | OpenGL 3.2+ Core renderer (instanced SDF renderer, `GlDevice`), written against the GL function port `GlApi` — no LWJGL, no FFM | `:core` only |
| **`:core-vulkan`** | `bulix-vulkan` | **Java 25** Vulkan 1.1 `GpuBackendProvider` (headless, swapchain, or borrowed host `VkDevice`). Calls the Vulkan loader through FFM with bindings generated from Khronos `vk.xml` — no LWJGL. Needs `--enable-native-access=ALL-UNNAMED`; not used by the mod or Java 21 consumers | `:core` only |
| **`:core-lwjgl`** | `bulix-lwjgl` | LWJGL implementation of `GlApi`, GLFW GL context (offscreen, window, or shared with a host GL context), the GL `GpuBackendProvider` and the GLFW `WindowSystem` (provisional name) | `:core`, `:core-gl`, `lwjgl-opengl`, `lwjgl-glfw` |
| **`:core-desktop`** | `bulix-desktop` | **Java 25** desktop module: calls the OS through FFM (`java.lang.foreign`) — `<video>`/`<audio>` playback with the engine's Java demuxers and the OS decoders (Media Foundation / GStreamer), found via `ServiceLoader`, and the Win32 `WindowSystem` (OpenGL through WGL with an FFM `GlApi` generated from Khronos `gl.xml`, falling back to software presentation, or Vulkan through `VK_KHR_win32_surface` with `--render vulkan`; chosen first on Windows by `StandaloneViewer` and `openWindow()`). Needs `--enable-native-access=ALL-UNNAMED` | `:core`, `:core-gl`, `:core-vulkan` (no LWJGL, no JNA, no bundled natives) |
| **mod** (`mod/`, separate build) | `enderframelib` (mod JAR) | **Optional Minecraft 1.21.1 (NeoForge) host:** GUI screens, HUDs, in-world block/hologram/item surfaces, `UIState` sync, `/enderframe` commands, `<mc-*>` tags, DevKit export | `bulix-core`, `bulix-gl`, `bulix-lwjgl` (embedded via Jar-in-Jar), NeoForge 21.1.248+, JNA |

Inside `:core`, dependencies are strictly unidirectional across 7 architectural layers (`L1`–`L7`), mechanically enforced in CI by `LayerDependencyRatchetTest`, `PackageCycleRatchetTest`, `ModulePurityRatchetTest`, and `ApiBoundaryTest` (ensuring the public API never leaks internal implementation types).

---

## Core Engine Capabilities

- **Standards-Compliant HTML & Markdown:** WHATWG-style HTML tree construction (implied `html`/`head`/`body`, adoption agency for misnested formatting tags, fragment `innerHTML` context parsing, all 2,231 named character references) plus CommonMark/GFM subset Markdown (`data-markdown`, `<script type="text/markdown">`).
- **Rich CSS Engine:** CSS nesting (`&`), `@layer`, `@container` (size & `style()` queries), `@media`, `@supports`, `@property`, `@scope` (with scoping proximity), `@starting-style`, `@counter-style`, `@keyframes`, `transition`, CSS Color 4 (`oklab`, `oklch`, `lab`, `lch`, `color()`, `color-mix()`, relative colors), math/trigonometric functions (`calc()`, `min()`, `max()`, `clamp()`, `round()`, `sin()`, etc.), Flexbox, CSS Grid (including `subgrid`), Tables, Multicolumn, Anchor Positioning (`anchor()`, `position-area`, `position-try`), Top Layer (`<dialog>.showModal()`, `popover`), and Writing Modes (`vertical-rl`, `vertical-lr`, `sideways-*`).
- **Typography & Color Emoji:** OS outline font matching, `@font-face` (TTF/OTF), UAX #14 line breaking, UAX #9 BiDi reordering, and color emoji via `COLR v1`, `COLR v0/CPAL`, and `CBDT`/`CBLC`/`sbix` bitmap strikes.
- **Declarative Pure-Java UI DSL (`ui.UI`):** Element functions (`div`, `button`, `p`, etc.) paired with signals (`signal` / `computed` / `effect` / `batch`), keyed `dynamic(...)` children and an `AutoCloseable` `Mount` that owns every subscription, mutating live DOM nodes directly. Typed CSS (`ui.css`) writes classes, custom properties and nested compound selectors in Java, generated from the engine's property table, with on-demand diagnostics (`CssCheck`).
- **Embedded 3D (`<scene-3d>`):** Declarative and Java-driven 3D scenes, opt-in per view with `.extension(OfficialExtensions.scene3d())` and driven through `view.extensions().require(Scene3D.class).controller(id)` (`extension.scene3d.Scene3DController`) with GGX PBR lighting, HDR Bloom (RGBA16F + Dual-Kawase + ACES tone mapping), glTF/GLB binary loading, BVH raycasting (`pickScene3d`), and parity across OpenGL, Vulkan, and software 3D rasterization.
- **Input, Selection & IME:** Mouse, pointer, keyboard, wheel, focus management, text selection, `MutationObserver`, `ResizeObserver`, and multi-language IME composition (`compositionStart` / `compositionUpdate` / `compositionEnd` + `imeCursorRect()`).
- **Explicit extensions (`extension`):** A host registers its extensions on the engine (as factories) or on one `View` — custom elements that expand to standard HTML (`ElementTemplate`) or resolve to an image (`ImageReference`), element and `data-*` attribute behaviors with connected / attribute-changed / disconnected callbacks, user-origin default styles and typed services read back via `view.extensions()`. Nothing is activated just by being on the classpath; conflicting tags, attributes or services fail the build naming both extensions. i18n dictionaries and resource resolvers are set per `View` without modifying `:core`.

---

## Optional Minecraft Integration (NeoForge Mod)

When installed in Minecraft 1.21.1 (NeoForge), the mod (`mod/`) wires Bulix into the game as a complete mod and host showcase:

- **Unified Document Surfaces:** Render the exact same HTML/CSS as player GUI screens, persistent HUD overlays, multiblock in-world block screens (`EnderScreenBlockEntity`), floating holograms (including interactive billboard menus), or held-item displays (`EnderScreenItem`).
- **Headless Server State (`UIState`):** For machine/block UIs, keep HTML templates on the client (`assets/<modid>/enderframe_ui/`) and hold only typed key/value state on the server. Only changed keys are synced per server tick; viewers automatically close when the owner block is removed.
- **Hybrid Client/Server Execution:** Drive documents locally on the client via `EnderFrameClientAPI` with zero network overhead, or mix server-owned and client-owned subtrees (`data-owner="server|client"`) with declared event forwarding (`data-forward`, `onclick="server:..."`) and `data-channel` pub/sub.
- **Minecraft Custom Elements & Data Binding:** Built-in `<mc-slot>`, `<mc-slot-grid>`, `<mc-inventory>`, `<mc-bar>`, `<mc-energy>`, `<mc-tank>`, `<mc-entity>`, `<mc-scene>`, `<mc-fluid>`, `<img src="item:...">`, game `lang/*.json` i18n (`{{i18n:key}}`), and reactive `data-*` attributes.
- **In-Game Tooling:** `/enderframe` commands for live opening/patching/publishing, plus `/enderframe devkit` to export a standalone browser preview kit (sharing the exact `ua.css`, the mod's element styles and built-in themes) so UI authors can iterate in Chrome/Edge/VS Code without launching the game.

---

## Scope, Performance, and Fidelity

### Scope and Design Boundaries

| Included in Scope | Deliberately Out of Scope |
| :--- | :--- |
| In-process HTML/CSS UI rendering for Java apps, tools, and games | General-purpose web browsing or untrusted web navigation |
| WHATWG DOM & UI Events driven from Java | Embedded JavaScript engines (V8 / SpiderMonkey) |
| Reactive Java UI DSL & explicit host extensions (`extension`) | Multi-process sandboxing / cross-process IPC |
| Headless CPU + OpenGL / Vulkan GPU backends with pixel parity | Bundled codecs and WebRTC stacks (`<video>` uses the OS decoders on Windows and Linux) |

### Performance Highlights & Honest Caveats

Numbers below come from the current-path section of [BENCHMARK.html](docs/BENCHMARK.html) (measured 2026-12-02 on Windows, JDK 21, 24 hardware threads, 800×600, warm JVM, OpenGL backend, Arial forced; ±10–15% run-to-run variance). Figures published before 2026-11-30 came from the old layout path that was removed in Phase M2c and are kept there only as a record. Chrome figures published until 2026-12-12 compared `:core`'s wall-clock frame with the sum of Chrome's parallel tasks and have been withdrawn; the comparison below uses the Phase M6g-0 procedure.

- **Idle frames:** Skipped completely (no restyle, layout, or draw).
- **Incremental updates (OpenGL, real frame including drawing):** `:hover` toggle on the showcase page takes `0.753 ms`; text update `0.665 ms`; one scroll step on a 2,000-row list `0.214 ms`; inserting/removing a row in a 2,000-row list `0.586 ms`; opening the showcase page in a warm JVM `3.63 ms`.
- **Document-wide `font-size` change** (measured 2026-12-15 after Phase M8-13): across 2,000 rows that each have a different design it takes `28.92 ms`; a 2,000-row list `4.20 ms`. Restyling is not parallel on the current path, so the worker count does not help.
- **Inherited style changes** (measured 2026-12-03, median of 5 alternating runs): changing the inherited `color` on `body` of the same 2,000-row document takes `1.93 ms`; before Phase M3d it took `13.29 ms` because off-screen scene layers were rebuilt.
- **Compared with Chrome** (Phase M6g-0, 2026-12-13: the same document bytes, the same inputs checked for the same work, CPU time per frame across all threads of both engines, median of the per-pair ratios over 3 alternating pairs; Chrome 158 headless with tracing on; details in [BENCHMARK.html](docs/BENCHMARK.html)):
  - **`:core` uses less CPU** for inherited `color` changes (0.52×), resizing a 2,000-row list (0.35×) and a 2,000-row list with a different design per row (0.78×), document-wide `font-size` changes (0.37–0.77×, re-measured 2026-12-15), and is about even (0.9–1.15×) for hover and scrolling on a 2,000-row list, inserting rows, and style attribute changes.
  - **`:core` uses more CPU** for wheel scrolling (2.1–3.7×), resizing the showcase page (2.7×), and hover on the showcase page (1.5× with OpenGL, 2.8–3.7× with the CPU renderer; style and layout alone are about 19× Chrome's). Opening a page is about even (cold 0.79–1.02×, warm 0.95–1.05×). These are the targets of the plan's remaining phases; see [the plan §4](docs/plan/ENGINE_REARCHITECTURE_PLAN.md).
  - **Cold start** (measured 2026-11-30): process start to first frame takes `438 ms` on JDK 21 without system fonts (`543 ms` with them) vs `290 ms` for Chrome. An optional AOT cache (JEP 483, JDK 24+) cuts it to `219 ms`; see [core/README.md](core/README.md).
- **Resizing** (measured 2026-12-04, median of 5 runs, including drawing): a width change of the showcase page takes `1.10 ms` per frame; a 2,000-row list `1.99 ms`; 2,000 rows that each have a different design `15.88 ms`.
- **Retained heap:** about 19.7 MB / 6.8 MB for the 2,000-row benchmark documents (view-retained heap, measured by `memoryAndLatencyGate`). The comparison with Chrome's heap has not been re-measured on the current path yet.
- **Process memory** (measured 2026-12-04, private working set, median of 5 runs; one JVM process on JDK 25 defaults vs. all 13 headless Chrome processes): the showcase page takes `132 MB` (Chrome: `191 MB`); 2,000 rows that each have a different design `186 MB` (Chrome: `213 MB`). Most of the JVM figure is the runtime itself; the retained heap is 12–23 MB.

### Browser Fidelity Status

Layout and rendering differences against real browsers are tracked mechanically by `WebFidelityTest`, `WptSmokeTest` and `:core:wptTiers` (see [COVERAGE.html](docs/COVERAGE.html)):
- Across WPT tier 1 (the CSS specs the engine targets, counting only tests that both Chrome and Firefox pass at the same WPT revision), **12,316 of 21,018 tests pass (59%)**, measured from the WPT tree with `:core:wptTiers`. Tests that need JavaScript are counted as failures: script tests are not run, and `check-layout-th.js` tests are judged without JavaScript only when the script just calls `checkLayout`. Only results the engine earns without running scripts are counted: reftests that contain `<script>` (1,186 of them match their references with the script skipped) and crashtests (290 do not crash) are tracked in separate lists and left out of the total, and a match where the reference did not paint the boxes it asks for is flagged as suspect rather than passed.
- An always-on WPT smoke set of **833 tests** drawn from the tier-1 passes of every targeted spec (with their resources and a fixed test font, so the result is the same on every OS) runs with the ordinary test suite (`WptSmokeTest`).
- Tests that need JavaScript are measured separately and never added to the tier totals: the engine has no script language of its own, but a host can register one through `View.Builder#scripts` (`ScriptHost`; parsing pauses at each `</script>`). A development-only GraalJS runner (`:core:wptJsSmoke`) drives a fixed set of 7 unmodified WPT tests through the public Java API — synchronous DOM, Promise and mutation-observer ordering, live `getComputedStyle`, and a `reftest-wait` reftest — and all of them pass, and the dynamic reftest mismatches with scripts disabled.
- CSS parsing and computed values: 6,537 of 10,637 cases extracted from WPT's `css/*/parsing/` tests pass when run directly against the Java engine without JavaScript (`WptParsingRatchetTest`). Declarations are validated at parse time against a value grammar written in the CSS value definition syntax for registered properties (with type checking of `calc()` and the other math functions and a backtracking budget proportional to the value size, so a long ambiguous invalid value cannot stall the parser; 2,049 of 3,047 invalid-value cases are dropped as required). Logical properties (`margin-inline`, `inset-block-start`, `border-inline`, `inline-size` and the rest of CSS Logical 1) are real properties: they keep their place in the cascade and are mapped to the physical sides once the element's `writing-mode` and `direction` are known, and `getComputedStyle` reads them and the box shorthands (`margin`, `border-top`, `inset-block`). Unitless non-zero numbers are not lengths. Computed values keep the color space of `color()`, `lab()`, `oklch()` and similar colors, simplify `calc()` with absolute units symbolically on the calculation tree (`calc(10px + 5%)` stays a mix of a percentage and a length, and `min(100%, 500px)` or `clamp(0px, 50%, 500px)` stay comparisons until the percentage basis is known), and write `display` and `aspect-ratio` in their shortest form. Syntax the engine does not support (for example `alpha()`, system colors, `text-transform: full-width`) is rejected.

---

## Using the Standalone Engine (`:core`)

For the full engine guide, AOT cache instructions, and verified runnable snippets, see [core/README.md](core/README.md) and [docs/standalone-viewer.html](docs/standalone-viewer.html).

### Publishing & Gradle Dependencies

> Artifacts are not yet on Maven Central; publish locally from source first.

```bash
./gradlew publishMavenJavaPublicationToLocalRepoRepository   # publishes :core, :core-gl, :core-lwjgl, :core-vulkan, :core-desktop to ./build/repo
./gradlew :core:verifyPublishedModules                       # verifies POMs & runs scripts/consumer-check against ./build/repo
```

```kotlin
repositories {
    mavenCentral()
    maven { url = uri("path/to/EnderFrameLib/build/repo") }
}

val lwjglVersion = "3.3.3"
val lwjglNatives = "natives-windows" // or natives-linux, natives-macos, natives-macos-arm64

dependencies {
    // CPU software rendering only (headless / PNG / custom PixelSink)
    implementation("io.github.bulixengine:bulix-core:2.0.0") // no native library (pure-Java font reader)

    // Optional GPU rendering / desktop windows / media
    // implementation("io.github.bulixengine:bulix-desktop:2.0.0") // Java 25: Win32 window + OpenGL through WGL, <video>/<audio> with the OS decoders (no LWJGL; run with --enable-native-access=ALL-UNNAMED)
    // implementation("io.github.bulixengine:bulix-lwjgl:2.0.0")   // Java 21: OpenGL via LWJGL (brings core-gl) + GLFW window + StandaloneViewer; + lwjgl-opengl & lwjgl-glfw natives
    // implementation("io.github.bulixengine:bulix-vulkan:2.0.0")  // Java 25: Vulkan through FFM (system Vulkan loader; run with --enable-native-access=ALL-UNNAMED)
}
```

On the module path, `bulix-lwjgl` uses LWJGL only when LWJGL is resolved (`requires static`): add `requires org.lwjgl.glfw;` and
`requires org.lwjgl.opengl;` to your `module-info.java` (or `--add-modules org.lwjgl.glfw,org.lwjgl.opengl`). Otherwise its GL backend
and GLFW window report themselves unavailable. The dependency is optional so that one mod JAR embedding `bulix-lwjgl` also loads on a
Minecraft dedicated server, which has no LWJGL. On the class path nothing changes.

### Quick Examples

**1. Headless rendering to PNG (no GPU or display server required):**

```java
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import java.nio.file.Path;

String html = """
    <style>
      body { margin: 0; padding: 24px; font-family: sans-serif; background: #0f172a; color: white; }
      .card { background: #1e293b; border-radius: 12px; padding: 20px; }
      h1 { margin: 0 0 8px; color: #38bdf8; }
    </style>
    <div class="card">
      <h1>Hello Bulix!</h1>
      <p>Pure Java HTML/CSS rendering.</p>
    </div>
    """;

try (View surface = BulixEngine.html(html).size(600, 300).build()) {
    surface.frame(0, true);
    surface.writePng(Path.of("output.png"));
}
```

**2. Embedding into Swing, JavaFX, or a custom renderer (`PixelSink`) / GPU (`Target.GPU`):**

```java
// Software pixel buffer callback (ARGB int[])
BulixEngine.html(html)
    .size(800, 600)
    .sink((int[] pixels, int width, int height) -> { /* upload to host texture/image */ })
    .build();

// Or GPU offscreen / shared host device (requires :core-gl or :core-vulkan)
try (View gpuSurface = BulixEngine.html(html)
        .size(800, 600)
        .target(BulixEngine.Target.GPU)
        .gpu(GpuApi.AUTO) // GL, VULKAN, or AUTO; or .hostDevice(HostGpu.openGl(...) / HostGpu.vulkan(...))
        .build()) {
    gpuSurface.frame(0, true);
    gpuSurface.texture().ifPresent(tex -> { /* native texture handle without pixel readback */ });
}
```

**3. Standalone desktop window (requires a window system: `:core-desktop` on Windows, `:core-lwjgl` elsewhere) or CLI viewer:**

```java
// Blocks until closed; handles input, timers, and animations
BulixEngine.html(html).size(1024, 768).openWindow();

// With a setup that runs once on the logic side, before the first frame and the first input
BulixEngine.html("<button id='power'>OFF</button>")
    .size(400, 300)
    .openWindow(view -> {
        var button = view.window().getDocument().querySelector("#power");
        button.addEventListener("click", event -> {
            boolean on = button.getClassList().toggle("active");
            button.setTextContent(on ? "ON" : "OFF");
        });
    });
```

`openWindow(setup)` takes the same fonts, images, translations, extensions and engine as `build()`; the window decides the size after opening, the device pixel ratio, how it draws and the clock, and the logic always runs on its own thread (`manualTime()`, `sink(...)` and `hostDevice(...)` are rejected). The setup is not run again on resize or `view.load(...)` (register again in `ViewLifecycleListener#onLoaded`). Closing the window, failing to open it or a setup that throws closes the view (and an engine made by `BulixEngine.html`/`empty`); an exception from the setup is rethrown.

```bash
# GLFW window (:core-lwjgl, Java 21)
./gradlew :core:runViewer --args="core/src/testFixtures/resources/documents/voidwave.html 1280 800"
# With <video> playback (Java 25 + :core-desktop; local videos next to the HTML file, sound via javax.sound.sampled).
# On Windows this opens a Win32 window through FFM and draws with OpenGL through WGL (FFM) — no GLFW, no OpenGL LWJGL.
# Add --render software to draw on the CPU or --render vulkan for Vulkan; --render auto (default) falls back to the CPU when OpenGL 3.2 is unavailable
./gradlew :core-desktop:runViewer --args="path/to/page.html 1280 800"
```

**4. Pure-Java reactive UI DSL (`ui.UI` and `ui.Signals`):**

```java
import static io.github.bulixengine.ui.Signals.*;
import static io.github.bulixengine.ui.UI.*;

var count = signal(0);
var app = div(className("counter-card"),
    h1("Counter"),
    p("Count: ", count),
    button(className("btn"), onClick(e -> count.update(c -> c + 1)), "Increment")
);
var mount = render(app, rootElement); // the Mount owns the subscriptions; close() or a re-render ends them
```

---

## Using the Minecraft 1.21.1 Integration

> This section applies only if you are using EnderFrameLib as a **Minecraft 1.21.1 (NeoForge) mod**. Detailed guides live in [mod/docs/](mod/README.md): [getting-started.html](mod/docs/getting-started.html), [headless-state.html](mod/docs/headless-state.html), [client-and-hybrid.html](mod/docs/client-and-hybrid.html), and [commands-and-devkit.html](mod/docs/commands-and-devkit.html).

### Mod Installation

Publish to `./build/repo` with `./gradlew publish` (requires Minecraft 1.21.1, NeoForge 21.1.248+, Java 21):

```gradle
repositories {
    maven { url = "file:///path/to/enderframelib/build/repo" }
}

dependencies {
    implementation "com.nishiyu.enderframelib:enderframelib:2.0.0"
}
```

Declare the dependency in `neoforge.mods.toml`:

```toml
[[dependencies.yourmod]]
modId = "enderframelib"
type = "required"
versionRange = "[2.0.0,)"
ordering = "AFTER"
side = "BOTH"
```

### Mod Entry Points Overview

1. **Server-driven HTML & HUDs (`EnderFrameAPI`)** — Open ad-hoc HTML strings (`Ui.html(...)`) or datapack UIs (`Ui.datapack("mymod:menu")`), attach persistent HUDs (`hud(...)`), and push live updates via pub/sub channels (`publish(...)`) with ACL checks (`addSubscriptionCheck(...)`).
2. **Machine UIs & In-World Surfaces with Headless `UIState` (Recommended)** — Ship the HTML template on the client (`assets/<modid>/enderframe_ui/<name>.html`), hold only key/value `UIState` on the server (`EnderFrameAPI.get().stateOf(blockEntity, "mymod:crusher")`), and bind values declaratively with `data-bind="key"` / `{{key}}` / `data-if`. The exact same model powers multiblock `EnderScreenBlockEntity` screens, interactive billboards (`Surfaces.hologram(...)`), and `EnderScreenItem` displays.
3. **Client-Driven UI & Hybrid Ownership (`EnderFrameClientAPI`)** — Open client-only documents with `ClientSession`, mutate the live `Document` directly, schedule `requestAnimationFrame` / `setTimeout` / `setInterval`, and combine client-owned and server-owned subtrees (`data-owner="server|client"`, `data-forward`, `onclick="server:name"`).
4. **In-Game Commands & Browser DevKit** — Use `/enderframe open`, `/enderframe hud`, `/enderframe patch`, `/enderframe publish`, `/enderframe desktop`, and `/enderframe devkit` (exports `<gameDir>/enderframe_devkit/` for live authoring in a regular browser). See [COMMAND_GUIDE.html](mod/docs/COMMAND_GUIDE.html).

---

## Supported HTML, CSS, and Extensions

**HTML Structure & Content**
- **Structure:** `html` `head` `body` `div` `section` `main` `header` `footer` `article` `nav` `aside` `span` `template` (inert `DocumentFragment`)
- **Text:** `h1`–`h6` `p` `br` `hr` `b` `strong` `i` `em` `s` `strike` `del` `u` `ins` `code` `kbd` `pre` `blockquote` `label` `output`
- **Lists & Tables:** `ul` `ol` (`start`) `li` (`value`) `table` `caption` `thead` `tbody` `tfoot` `tr` `th` `td` (`colspan`, `rowspan`) `colgroup` `col` (`span`)
- **Forms:** `form` `fieldset` `legend` `button` `input` (`text`, `number`, `checkbox`, `radio`, `range`, `color`) `select` `option` `textarea` `progress` `meter`
- **Media, Grouping & 3D:** `img` `canvas` `video` `svg` `a` `details` `summary` `dialog` `figure` `figcaption` `<scene-3d>` (with `OfficialExtensions.scene3d()`)
- **Markdown:** CommonMark / GFM subset, converted to standard HTML before parsing only when asked: `view.load(markdown, DocumentTransform.markdown())` (a plain `load` and `innerHTML` parse standard HTML only) (headings, emphasis, inline/fenced code, blockquotes, GitHub alerts `> [!NOTE]`, flat lists, task lists, GFM tables, images, links, `<hr>`).

**CSS**
- **Selectors & Nesting:** Type, `.class`, `#id`, `*`, descendant, `>`, `+`, `~`, attribute selectors (`=`, `^=`, `$=`, `*=`, `~=`, `|=`, `i`/`s`), selector lists, CSS escapes, CSS nesting (`&`), and browser-compatible invalid-selector dropping. Selectors are parsed from CSS Syntax 3 tokens (comments, escapes and `An+B` follow the spec) and keep their CSSOM `selectorText` serialization; `:is()`/`:where()` take forgiving lists, `:not()`/`:has()` do not, and `@supports selector()` is false when a forgiving list dropped an argument. `querySelector`, `querySelectorAll`, `matches` and `closest` throw a `SyntaxError` `DOMException` for an invalid selector, as browsers do. 280 of 374 selector parsing cases from WPT pass (the rest are proposals the engine does not parse yet: `::scroll-button()`, `::column`, `:heading`, `:has-slotted()` and class-prefix selectors).
- **Pseudo-classes & Pseudo-elements:** `:hover` `:active` `:focus` `:focus-visible` `:focus-within` `:checked` `:disabled` `:enabled` `:indeterminate` `:open` `:required` `:optional` `:read-only` `:read-write` `:placeholder-shown` `:valid` `:invalid` `:in-range` `:out-of-range` `:link` `:any-link` `:visited` (never matches) `:target` `:defined` `:lang()` `:dir()` `:first-child` `:last-child` `:only-child` `:first-of-type` `:last-of-type` `:only-of-type` `:nth-child()` `:nth-last-child()` `:nth-of-type()` `:nth-last-of-type()` (`An+B`, `odd`, `even`, `of S`) `:empty` `:root` `:scope` `:not()` `:is()` `:where()` `:has()`; `::before` `::after` `::first-line` `::first-letter` (including floated drop caps; the letter takes its inherited values from the box that holds it) `::marker` `::placeholder` `::selection` `::backdrop`.
- **Layout & Box Model:** `display` (`block`, `inline`, `inline-block`, `flow-root`, `flex`, `inline-flex`, `grid`, `inline-grid`, `table`, `inline-table`, `table-*`, `list-item`, `contents`, `none`, two-keyword forms), `position` (`static`, `relative`, `absolute`, `fixed`, `sticky`), `float`/`clear`, Flexbox, CSS Grid (`subgrid`, `minmax()`, `repeat()`, `auto-fill`/`auto-fit`, named lines/areas), Tables, Multicolumn (`columns`, `column-gap`, `column-fill`, `column-span: all`, `column-rule`), Anchor Positioning (`anchor-name`, `position-anchor`, `anchor()`, `anchor-size()`, `position-area`, `position-try`), `content-visibility: auto`, and Writing Modes (`writing-mode: horizontal-tb | vertical-rl | vertical-lr | sideways-rl | sideways-lr`, `text-orientation`, logical properties).
- **Typography, Color & Paint:** System/custom fonts, UAX #14 wrapping (the full Unicode line-breaking class table, and `line-break: auto | loose | normal | strict | anywhere`), UAX #9 BiDi, `COLR v0/v1` and `CBDT`/`CBLC`/`sbix` color emoji, `filter` / `backdrop-filter`, `mix-blend-mode` (16 modes + `plus-lighter`), `isolation`, `clip-path`, `mask-*`, layered `background` + linear/radial/conic gradients (`in <colorspace>`), `box-shadow`, 2D/projected `transform`, `transition`, `@keyframes`, CSS Color 4 (`rgb`, `hsl`, `hwb`, `lab`, `lch`, `oklab`, `oklch`, `color()`, `color-mix()`, relative colors), math/trig functions, `@media`, `@supports`, `@container`, `@layer`, `@property`, `@scope`, `@counter-style`, `@import`, `@font-face`.
- **Built-in Stylesheets:** `ua.css` (HTML standard defaults). A host can add default styles for the elements it brings (`ExtensionStyles#addUserSheet`), applied in the user origin between the UA defaults and the document's CSS.

**Minecraft-Only Extensions (Mod Host)**
- **Custom Elements:** `<mc-slot>`, `<mc-slot-grid>`, `<mc-inventory>`, `<mc-bar>`, `<mc-energy>`, `<mc-tank>`, `<mc-entity>`, `<mc-scene>`, `<mc-fluid>`, `<img src="item:...">`, plus `var(--mc-*)` chat palette variables and `minecraft:default` / `minecraft:uniform` / `minecraft:alt` font families. Their default styles and the palette are the mod's user-origin stylesheet, so a document's own CSS overrides them.
- **Built-in Themes:** `enderframelib:dark.css`, `enderframelib:vanilla.css`, `enderframelib:brass.css`.
- **Reactive Attributes & i18n:** `data-model`, `data-bind`, `data-if`, `data-show`, `data-for`, `data-key`, `data-row-key`, `data-class`, `data-channel`, `data-list`, `data-i18n` (`{{i18n:key}}`), `data-item`, `data-sound`, `data-syntax`, `data-hud`, `data-tracker`, `data-dropzone`, `data-slot`, `data-owner`, `data-forward`, `data-forward-action`. Tooltips use the standard `title` attribute; item and fluid images (`<img src="item:...">`) get the item name as their `title` unless the page sets one. Drag and drop uses the standard `draggable` attribute; `ondrop` names the screen action that receives the drop.

---

## Migration & Breaking Changes

Compared to pre-1.0 / early Minecraft-only builds, the engine now follows standard browser defaults:

- **System fonts & CSS text metrics:** Documents default to system fonts and standard CSS `font-size` / `line-height` metrics (use `font-family: minecraft:default` for Minecraft's bitmap font).
- **Standard UA stylesheet & HTML parsing:** `ua.css` uses browser defaults (`body { margin: 8px }`, transparent root background unless styled, standard `<style>`/`<script>` DOM retention, fragment implied `html`/`head`/`body`). Built-in themes (`dark.css`, `vanilla.css`, `brass.css`) carry the compact dark styling.
- **Standard box tree, formatting contexts & stacking:** Anonymous block wrapping, true CSS tables (`<table>` is no longer a flex column), CSS 2.2 Appendix E paint order, sub-pixel layout snapped at paint time, and standard CSS color names (`red` = `#ff0000`, `#rrggbbaa` RGBA order).
- **Live DOM & Headless State:** Virtual-DOM diffing and `setForwardEventsToServer` were replaced by single-DOM mutation records, declared forwarding (`data-forward` / `server:`), and `UIState` for machine/block UIs.

Full details and upgrade steps are in [docs/migration.html](docs/migration.html).

---

## Not Supported

Known gaps are documented here so you do not have to discover them by debugging; code-level `LIMITATION` markers and browser-measured differences are tracked in [COVERAGE.html](docs/COVERAGE.html).

- **Scripting & `MutationObserver` timing.** No JavaScript anywhere. Behaviour is driven from Java (or server-side / reactive `data-*` attributes in the mod). `onclick` is read only as an action name in the mod host, never evaluated as JS. A Java-side `MutationObserver` API is available, with notifications batched and dispatched on tick/frame or manual flush rather than JS microtasks.
- **HTML parsing in full.** Formatting elements are reconstructed by the adoption agency algorithm, but SVG and MathML elements are parsed without XML namespaces (tag and attribute names stay lower-case, e.g., `viewBox` becomes `viewbox`). Rules from `<style>` and an SVG's own `<style>` apply to presentation properties (`fill`, `stroke`, `opacity`, …), not `:hover`, pseudo-elements, `@container`, or `var()`.
- **Nested lists in Markdown.** List parsing is flat; an indented sub-list becomes a sibling `<li>`. Write nested lists as HTML.
- **Tables in full.** `border-collapse: collapse` merges cell and table borders by width only (not by `border-style` precedence) and ignores row, row-group, and column borders. A collapsed column keeps its `border-spacing`.
- **Floats in full.** A line next to a float takes its available width from the float area at the top of the line, and a float inside an inline box that does not fit moves to the next line rather than an earlier one.
- **Multi-column layout in full.** Lines, blocks (including bordered and padded ones, split with per-fragment edges), nested multicol containers, floats, and flex / grid / table containers (items, rows, and cells side by side share a column boundary) are split across columns, with `break-before` / `break-after`, `break-inside: avoid`, `orphans` / `widows`, and descendant `column-span: all`. Not yet: splitting a scroll container, a size-contained box, an image, or an out-of-flow box itself (a tall one overflows its column); when content is pushed to the next column inside a box with a specified height, the box's later siblings move down by the same amount (browsers resume after the box's used fragment height); table header and footer rows are not repeated per column; margins around spanners are taken from the laid-out positions.
- **Box-tree generation in full.** A block inside an inline box does not split the inline box, and text directly inside a flex or grid container is not wrapped in an anonymous item.
- **List markers.** `list-style-image: url(...)` shows the image followed by a space; a failed load does not fall back to `list-style-type`. `@counter-style` does not support anonymous `symbols()` or image symbols (`url(...)`); unknown style names fall back to `decimal`.
- **Flexbox in full.** `align-items: baseline` uses the first baseline of row items only. In a column, an item's automatic minimum height is its specified height if present, otherwise content height. Lines break by hypothetical sizes. In a flex container without a definite height, percentage heights resolve against the container's percentage basis instead of behaving as `auto`.
- **Grid in full.** Simplified track sizing: an item spanning multiple content-sized tracks distributes its size evenly across them. `subgrid` is supported, but there are no implicit tracks before the explicit grid and no `baseline` alignment.
- **Compositing on in-world Minecraft surfaces.** Screen-space surfaces (GUI screens, HUDs, standalone windows) composite `opacity < 1`, `filter`, `backdrop-filter`, `mix-blend-mode`, `isolation`, `clip-path`, `mask-image`, and rotated rounded clips via offscreen FBO layers (`url()` SVG references in `filter`, `clip-path` references into other documents, and `rect()`/`xywh()` are not read; `clip-path` / `mask-image` references to a `<clipPath>` / `<mask>` in the same document are). On in-world surfaces (blocks, holograms, held items), offscreen FBO compositing is omitted to preserve world depth testing: `opacity` is applied per painted part, `overflow` clipping runs in each element's local transformed space, and flex/grid items paint in document order rather than `order`-modified order.
- **Borders and outlines in full.** On boxes with `border-radius`, `solid`, `dashed`, and `dotted` borders follow the rounded/elliptical path, while `double`/`groove`/`ridge`/`inset`/`outset` draw solid; where adjacent sides of different colors meet at a rounded corner, color transitions at side width rather than along the diagonal. Outlines do not follow `border-radius` or inline fragment bounds. `inset`/`outset`/`groove`/`ridge` shading is approximated.
- **Backgrounds in full.** Multiple layers, `url()` images, and `background-size / position / repeat / clip / origin` work on block boxes; inline boxes paint background colors and borders per line fragment without background images. Gradients in non-sRGB color spaces are approximated with 32 linear sRGB segments per stop pair and require the SDF shader. `background-attachment` is always `scroll`.
- **Box shadows in full.** Blurred `box-shadow` uses a stepped Gaussian-like approximation in the SDF shader (outer shadows, blurred or not, cut out the border box).
- **Native form controls.** Controls are rendered by Bulix (styled after Chromium's light theme) rather than OS native widgets.
- **Glyph-level fidelity.** Text is shaped in pure Java with OpenType GSUB (ligatures, contextual and stylistic alternates, `locl`, vertical forms) and GPOS mark positioning, controlled by `font-variant-ligatures`, `font-feature-settings`, `font-language-override` and the caps/numeric keywords of `font-variant`; shaping does not yet continue across inline element boundaries, and there is no Arabic joining or Indic reordering. `font-weight: 500` without a 500 face picks Regular per spec. Line breaking follows UAX #14; BiDi text is reordered across the whole inline formatting context (UAX #9). No `contenteditable`; color emoji ignore text `color`.
- **Media features that need a display.** `color-gamut` is unknown (`false`); `prefers-color-scheme` is `light`; `prefers-reduced-motion` is `no-preference`; `hover` / `pointer` report a mouse; `prefers-contrast` / `forced-colors` report no preference.
- **Pseudo-elements & selectors beyond supported set.** Unsupported pseudo-elements (`::file-selector-button`, `::highlight()`, etc.) parse for specificity but do not match; unsupported pseudo-classes (`:user-valid`, `:autofill`, `:fullscreen`, etc.) invalidate the selector list per CSS spec; shadow-DOM selectors (`:host`, `::part()`, `::slotted()`, `:state()`) parse but never match; no XML namespaces (`svg|rect`; only `*|` and `|` are accepted).
- **Glyph-relative units & elliptical corners.** `ch`/`ex` measure from the element's font (falling back to `0.5em` without a font); `ic` is `1em` and `cap` is a fixed fraction of font size. Elliptical `border-radius` is drawn as true elliptical arcs on SDF backgrounds, borders, shadows, and clips, while images and non-SDF elements approximate with the smaller radius.
- **Transforms in full.** 2D matrix plus `skew*` shear are composed; 3D rotations (`rotateX`/`rotateY`/`rotate3d`) project onto the 2D plane without `perspective()` or `translateZ()` depth.
- **Clipping under rotation or scaling.** Ancestor clips are chained into local space. When an item is rotated or scaled relative to a clipping ancestor, the SDF shader applies one rounded clip exactly and further axis-aligned clips via hardware scissor (skipped if the ancestor is rotated); non-SDF items (text, images) use scissor clipping without rounded corners. In-world surfaces only apply translation-only clips.
- **Video.** The engine reads video only through the `VideoDecoder` SPI (`BulixEngine.builder().videoDecoder(…)`); without one, `<video>` draws a "not supported" placeholder (GIF is pure Java on every OS). MP4 / WebM / Ogg / MP3 play with the engine's pure-Java demuxers and the operating system's decoders (Media Foundation on Windows, GStreamer on Linux): standalone apps get them from `:core-desktop` (Java 25, FFM; sound through `javax.sound.sampled`), the Minecraft mod calls them through JNA. No native library is bundled. macOS and formats the OS cannot decode draw the placeholder; there is no hardware decoding yet. YouTube URLs require explicit opt-in (`allowExternalMedia` + `allowYtDlp`); when enabled, the official `yt-dlp` release is downloaded from GitHub, verified via `SHA2-256SUMS`, and invoked without self-updating (see [NOTICE](NOTICE)).

---

## Building from Source & Project Layout

```bash
./gradlew build test                                        # compile all engine projects + run the full engine test suite
./gradlew :core:quickTest                                   # fast :core check (~2 min, skips slow & timing tags)
./gradlew :core:test                                        # full Minecraft-free :core suite
./gradlew :core:costGate                                    # allocation & fast-path regression gate
./gradlew :core:verifyPublishedModules                      # publish engine modules to ./build/repo & verify standalone consumer
./gradlew :core:runViewer --args="page.html 1280 800"       # standalone viewer in a GLFW window (Java 21)
./gradlew :core-desktop:runViewer --args="page.html 1280 800"   # Win32 window without LWJGL, with <video> (Java 25)
./gradlew publishForMod                                     # publish bulix-{core,gl,lwjgl} to ~/.m2 for the mod
(cd mod && ./gradlew test)                                  # headless tests of the Minecraft mod (incl. the packaged-JAR check)
(cd mod && ./gradlew runClient)                             # launch Minecraft 1.21.1 client with the mod
(cd mod && ./gradlew runGameTestServer)                     # run server-side lifecycle GameTests
bash scripts/mod-standalone.sh                              # the mod outside the checkout: build, tests, GameTests on sources and on the packaged JAR
```

The root is a plain Gradle build with no plugins and does not include the mod. The mod (`mod/`) is a separate Gradle build with its own wrapper: it resolves the engine artifacts `bulix-{core,gl,lwjgl}` by version from a Maven repository and embeds them unchanged with NeoForge Jar-in-Jar, so engine tasks never set up NeoForge or Minecraft. Dependencies point one way: the mod → the engine's public API.

```text
README.md, CONTRIBUTING.md, LICENSE, NOTICE    Entry points, conventions, licenses
core/         (:core) Pure-Java 21 HTML/CSS engine, layout, DOM/events, UI DSL, <scene-3d>, fonts, CPU rasterizer, RHI, host layer, SPI
core-gl/      (:core-gl) OpenGL 3.2+ Core renderer over the GL port GlApi (no native bindings)
core-lwjgl/   (:core-lwjgl) LWJGL GlApi, GLFW context/window, GpuBackendProvider & StandaloneViewer (Java 21; used by the mod)
core-vulkan/  (:core-vulkan) Vulkan 1.1 GPU backend (Java 25, FFM)
core-desktop/ (:core-desktop) Java 25 desktop module: OS calls through FFM (Win32 window, WGL OpenGL, video/audio with the OS decoders)
docs/         Engine documentation: guides, architecture, benchmarks, fidelity ledger, and the plan (docs/plan/)
mod/          Optional NeoForge mod for Minecraft 1.21.1, a separate Gradle build — one host of the engine (see mod/README.md):
                src/.../api/      Mod-facing API (EnderFrameAPI, EnderFrameClientAPI, UIState, EnderScreenBlockEntity)
                src/.../content/  Blocks, <mc-*> custom elements and tag templates
                src/.../server/   Headless UIState, HTML sessions, pub/sub, commands, datapacks, ACL
                src/.../client/   Minecraft screen/HUD/world rendering, input synthesis, media
                src/.../network/  State delta, DOM mutation, action, and pub/sub payloads
                docs/             Mod guides, command reference, in-game test specifications
scripts/      CI (ci-linux.ps1), A/B timing gate (ab-gate.ps1), code generators, published-artifact consumer check
gradle/       Gradle wrapper and the shared publishing script for the engine modules
```

Build outputs stay under each project's `build/`; the published engine modules go to `build/repo/` at the root.

---

## Documentation Map

- **Using the engine (`:core`, no Minecraft):**
  - [core/README.md](core/README.md) — Installation, Gradle setup, AOT cache, and compilable Java quick starts (English).
  - [docs/standalone-viewer.html](docs/standalone-viewer.html) — Running HTML in a desktop window (Win32 / GLFW) or as a headless PNG without Minecraft, the demos, and hosting the engine yourself (Japanese).
  - [docs/migration.html](docs/migration.html) — Migration notes and breaking changes (English).
- **Using the Minecraft mod (`mod/`):**
  - [mod/README.md](mod/README.md) — The mod build: layout, Gradle tasks, engine artifacts, and the index of mod documents.
  - [mod/docs/getting-started.html](mod/docs/getting-started.html) — Mod installation and first server-driven UI (English).
  - [mod/docs/headless-state.html](mod/docs/headless-state.html) — Machine UIs and in-world screens with `UIState` (English).
  - [mod/docs/client-and-hybrid.html](mod/docs/client-and-hybrid.html) — Client-driven UIs and hybrid server/client DOM ownership (English).
  - [mod/docs/commands-and-devkit.html](mod/docs/commands-and-devkit.html) & [mod/docs/COMMAND_GUIDE.html](mod/docs/COMMAND_GUIDE.html) — `/enderframe` commands and DevKit browser preview.
- **Developing the engine:**
  - [docs/README.md](docs/README.md) — Index of all engine documents and reading order (Japanese).
  - [CONTRIBUTING.md](CONTRIBUTING.md) — Development setup and the Gradle command reference, language, comment, limitation, and testing conventions, branches, and commit format (Japanese).
  - [docs/plan/ENGINE_REARCHITECTURE_PLAN.md](docs/plan/ENGINE_REARCHITECTURE_PLAN.md) — The current plan: status, priorities, KPIs, and operating rules (Japanese).
  - [docs/ARCHITECTURE.html](docs/ARCHITECTURE.html) — Module layout, layer dependency rules, and architectural ratchets (Japanese).
  - [docs/BENCHMARK.html](docs/BENCHMARK.html) — Benchmark methodology and measured numbers (Japanese).
  - [docs/COVERAGE.html](docs/COVERAGE.html) — Supported HTML elements and CSS properties classified by on-screen interaction, plus the browser-measured fidelity corpus and divergence ledger (Japanese).

---

## Contributing & License

See [CONTRIBUTING.md](CONTRIBUTING.md) for code conventions, test suites, and how known limitations are recorded across code, `docs/COVERAGE.html`, and this README.

**License:** Core engine (`:core`, `:core-gl`, `:core-lwjgl`, `:core-vulkan`, `:core-desktop`) is licensed under `Apache-2.0` (see [LICENSE](LICENSE) and [NOTICE](NOTICE)); the optional Minecraft mod (`mod/`) is licensed under `MIT` (see [mod/LICENSE](mod/LICENSE)).

Third-party components — on-demand `yt-dlp`, JNA, and NeoForge MDK template files — are attributed in [NOTICE](NOTICE).
