# EnderFrameLib `:core` — High-Performance Pure-Java HTML/CSS Engine

[![Java 21+](https://img.shields.io/badge/Java-21%2B-blue.svg)](https://openjdk.org/projects/jdk/21/)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](../LICENSE)

EnderFrameLib `:core` is an independent, lightweight HTML/CSS UI rendering engine written in pure Java 21, built for the per-frame budgets of in-process UIs (game HUDs, tool panels).

It combines off-heap columns on direct `ByteBuffer` + `VarHandle` (standard JDK 21 only: no preview APIs, no JVM flags, no `java.lang.foreign`), Bloom-filter selector rejection, retained incremental patching, an instanced SDF GPU shader behind a thin API-neutral device layer (RHI), and a 64×64 tile-parallel CPU software rasterizer. It has **zero dependencies on Minecraft or game frameworks** and can be embedded into desktop apps, game engines, tools, or run headlessly for automated image generation.

---

## ⚡ Highlights

- **Built for a 144 Hz frame budget (6.94 ms)**. These are measured values on one machine, not guarantees (see *Performance notes* below):
  - Idle frames are skipped entirely: nothing is restyled, laid out, or drawn.
  - `:hover` toggle (OpenGL, real frame including drawing, showcase page): `0.753 ms` (headless Chrome 158: `1.14 ms`)
  - Text update (showcase page): `0.665 ms` (Chrome: `0.978 ms`)
  - One scroll step on a 2,000-row list: `0.214 ms` (Chrome: `0.455 ms`)
  - Opening the showcase page in a warm JVM: `3.63 ms` (Chrome: `5.10 ms`)
  - Document-wide `font-size` change across 2,000 rows that each have a different design: `38.67 ms` (Chrome: `39.81 ms`)
- **Three interchangeable backends with pixel parity**:
  - **CPU** (in `:core`): 64×64 multithreaded tile rasterizer. No GPU and no window needed; works in headless, CI, and server environments.
  - **OpenGL 3.2+ Core** (`:core-gl`) and **Vulkan 1.1** (`:core-vulkan`): an SDF shader batches rounded rectangles, borders, shadows, gradients, and glyphs into instanced draws. Shapes the GPU path refuses fall back to a CPU layer.
  - `:core` itself has no compile or runtime dependency on OpenGL, GLFW, Vulkan, or LWJGL, and no native library (fonts are read and rasterized by a pure-Java sfnt reader). GPU backends and window systems (`:core-desktop`'s Win32 window, `:core-lwjgl`'s GLFW window) are discovered through `ServiceLoader`.
- **A subset of web standards** (this is not a browser; see [COVERAGE.md](../docs/COVERAGE.md) for supported elements and properties and known divergences):
  - Layout: Block, Inline, Flexbox, Grid, Table, and Container Queries (`@container`). Multicolumn layout splits lines and plain blocks into per-column box fragments (see the root README for its limits). Coverage is partial: on a 300-pair subset of WPT reftests, **187 pass (62%)**: flexbox 110/120, grid 29/80 (46 of the grid pairs are the out-of-scope `grid-lanes`), text 31/60, multicol 17/40 (tracked by `WptV3BaselineTest`). For parsing and computed values, 4,831 of 10,263 cases extracted from WPT's `css/*/parsing/` tests pass (`WptParsingRatchetTest`; 178 of the 248 properties are validated at parse time against a value grammar, including math-function type checking, and the rest by shorthand expansion, color, and keyword checks).
  - Colors: RGB, HSL, `oklch`, `display-p3`, and gradients.
  - CSS `@keyframes` and `transition` animations.
  - WHATWG DOM interfaces and UI Events (Mouse, Pointer, Keyboard, Wheel, Focus, and IME Composition) for Java callers. There is no JavaScript engine.
- **Architectural Rigor**:
  - 7-layer unidirectional architecture (L1–L7) mechanically enforced by `LayerDependencyRatchetTest` (0 upward dependencies).
  - The public API (`com.nishiyu.enderframelib.api.*`) does not reference implementation packages (`ApiBoundaryTest`).

### Performance notes

All numbers come from [BENCHMARK.md](../docs/BENCHMARK.md) (section "公開している性能値（今の経路）", measured 2026-12-02): one development machine (Windows, JDK 21, 24 hardware threads, 800×600, warm JVM, OpenGL backend), median of 3 runs, ±10–15% run-to-run variation. Both engines were forced to the same font (Arial), and `:core` and Chrome alternate on each scenario (Chrome's speed drifts during a session, so measuring one engine after the other skews the ratio). Chrome figures are per-frame CPU time from traces of headless Chrome 158 on the same documents. The comparison covers this engine's scope only (no JavaScript, single process, a subset of CSS), so it says how long the same change to the same document takes, not which engine is better overall. Values published before 2026-11-30 were measured on the old layout path (removed in Phase M2c) and are kept in BENCHMARK.md only as a record.

Where `:core` is behind:

- **Restyling is single-threaded.** A document-wide font-size change on a 2,000-row document whose rows each have a different design is on par with Chrome (`38.67 ms` vs `39.81 ms`), and `EnderEngine.workerThreads(n)` does not change it (parallel restyling is planned after GA). Changing the inherited `color` on `body` of the same document is faster than Chrome since Phase M3d: `1.93 ms` (Chrome: `4.73 ms`, measured 2026-12-03, median of 5 alternating runs).
- **Cold start** (process start → first frame, JDK 21, measured 2026-11-30): `438 ms` without system fonts and `543 ms` with them, against `290 ms` for Chrome (see the AOT cache section below).
- **Retained heap**: about 19.7 MB and 6.8 MB for the 2,000-row benchmark documents. The comparison with Chrome's heap has not been re-measured on the current path.

Measured 2026-12-04 (median of 5 alternating runs): **resizing** the showcase page takes `1.10 ms` per frame including drawing (Chrome: `1.38 ms`), and a 2,000-row list `1.99 ms` (Chrome: `5.67 ms`). **Process memory** (private working set, one JVM process on JDK 25 defaults vs. all headless Chrome processes) is `132 MB` for the showcase page (Chrome: `191 MB`) and `186 MB` for the 2,000-row document with varied designs (Chrome: `213 MB`); most of the JVM figure is the runtime itself.

---

## 📦 Installation

> **Not yet on Maven Central.** Until it is published, build from source. All engine modules (`:core`, `:core-gl`, `:core-lwjgl`, `:core-vulkan`, `:core-desktop`) have Maven publications. Before the first public release the engine will be renamed to **Bulix** (`io.github.bulixengine`, artifacts `bulix-core` and so on, entry type `BulixEngine`), so the coordinates and package names below will change.

```
./gradlew publishMavenJavaPublicationToLocalRepoRepository   # writes all five modules to <repo root>/build/repo
./gradlew :core:verifyPublishedModules                       # publishes, checks the POMs, and runs the Quick Start from a separate project that sees only build/repo/
```

### Gradle (Kotlin DSL)

```kotlin
repositories {
    mavenCentral()
    maven { url = uri("path/to/EnderFrameLib/build/repo") }
}

val lwjglVersion = "3.3.3"
val lwjglNatives = "natives-windows" // or natives-linux, natives-macos, natives-macos-arm64, ...

dependencies {
    // CPU rendering only: this is all you need (fonts are read by the engine's own pure-Java sfnt reader; no native library)
    implementation("com.nishiyu.enderframelib:enderframelib-core:2.0.0")

    // GPU rendering or a window: add the modules you use (artifacts of the same version)
    // implementation("com.nishiyu.enderframelib:enderframelib-core-desktop:2.0.0") Java 25: Win32 window + OpenGL through WGL (FFM, no LWJGL),
    //                                                                            <video>/<audio> with the OS decoders; run with --enable-native-access=ALL-UNNAMED
    // implementation("com.nishiyu.enderframelib:enderframelib-core-lwjgl:2.0.0")  OpenGL through LWJGL + GLFW window system
    //                                                                            (brings core-gl) + runtimeOnly lwjgl-opengl and lwjgl-glfw natives
    // implementation("com.nishiyu.enderframelib:enderframelib-core-vulkan:2.0.0") Java 25: Vulkan through FFM and the system Vulkan loader
    //                                                                            (no LWJGL; run with --enable-native-access=ALL-UNNAMED)
}
```

Without a GPU module on the classpath, `Target.SOFTWARE` works and `Target.GPU` fails at `build()` with a message naming the module to add.

---

## 🚀 Quick Start

### 1. Headless Rendering to PNG (No GPU required)

```java
import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.WebViewSurface;
import java.nio.file.Path;

public class HeadlessExample {
    public static void main(String[] args) throws Exception {
        String html = """
            <style>
              body { margin: 0; padding: 24px; font-family: sans-serif; background: #0f172a; color: white; }
              .card { background: #1e293b; border-radius: 12px; padding: 20px; box-shadow: 0 8px 16px rgba(0,0,0,0.3); }
              h1 { margin: 0 0 8px; color: #38bdf8; }
            </style>
            <div class="card">
              <h1>Hello EnderFrameLib!</h1>
              <p>Pure Java HTML/CSS rendering in a few lines of code.</p>
            </div>
            """;

        try (WebViewSurface surface = EnderEngine.html(html).size(600, 300).build()) {
            surface.frame(0, true);
            surface.writePng(Path.of("output.png"));
        }
    }
}
```

### 2. Custom Host Embedding (Swing / JavaFX / Game Engines)

```java
EnderEngine.html(html)
    .size(800, 600)
    .sink((int[] pixels, int width, int height) -> {
        // Upload pixels (ARGB) to your game engine texture, Swing BufferedImage, etc.
    })
    .build();
```

### 3. GPU Offscreen (requires `:core-gl` or `:core-vulkan`)

```java
import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.GpuApi;

try (WebViewSurface surface = EnderEngine.html(html).size(800, 600)
        .target(EnderEngine.Target.GPU).gpu(GpuApi.AUTO) // GL, VULKAN, or AUTO
        .build()) {
    surface.frame(0, true);
    surface.texture().ifPresent(tex -> { /* native texture handle, no pixel copy */ });
}
```

### 4. Standalone Desktop Window (requires a window system: `:core-desktop` on Windows, `:core-lwjgl` elsewhere)

```java
// Blocks until the window is closed. Input and the frame loop are built in.
EnderEngine.html(html).size(1024, 768).openWindow();
```

The window is opened by the first available `WindowSystem` on the class path: the Win32 window of `:core-desktop` (Java 25, FFM, no LWJGL; OpenGL through WGL, or the CPU when OpenGL 3.2 is unavailable) on Windows, otherwise the GLFW window of `:core-lwjgl`. To load a file and attach Java callbacks, use `StandaloneViewer` (add `--window win32|glfw` to pick one, `--render auto|software|gpu|vulkan` to choose how it draws; `vulkan` needs the Win32 window and `:core-vulkan`):

```java
import com.nishiyu.enderframelib.common.StandaloneViewer;

StandaloneViewer.launch(new String[]{"path/to/page.html", "1024", "768"}, view -> {
    // Optional: attach Java callbacks or inspect the live DOM
});
```

---

## ⚛️ Declarative UI DSL in Pure Java

`com.nishiyu.enderframelib.api.ui.UI` is a small hyperscript-style builder with reactive `State` bindings. It writes to the live DOM directly: there is no virtual-DOM diffing and no hook lifecycle.

```java
import static com.nishiyu.enderframelib.api.ui.UI.*;
import com.nishiyu.enderframelib.api.ui.State;

// 1. Reactive state
State<Integer> count = State.of(0);

// 2. Declarative element tree
var app = div(cls("counter-card"),
    h1("EnderFrameLib UI DSL"),
    p("Count: ", count), // the text node follows the state
    button(cls("btn primary"), onClick(e -> count.update(c -> c + 1)), "Increment"),
    button(cls("btn"), onClick(e -> count.set(0)), "Reset")
);

// 3. Mount into a DOM node
mount(rootElement, app);
```

### Highlights:
- **Element builders**: `div(...)`, `span(...)`, `h1(...)`, `p(...)`, `button(...)`, and more, with props `cls(...)`, `style(...)`, `sx(...)`, `attr(...)`, `on(...)`.
- **Reactive bindings**: `State.of(initial)`, `State.derive(...)`, `state.onChange(...)`, `bindText`, `bindValue`, and the reactive slots `watch(state, renderer)` / `each(listState, itemRenderer)`. `Ref` with `ref(...)` gives typed element references.
- **DOM helpers**: `$(selector, root)`, `$$(selector, root)`, `byId(id, root)`, and `classList(el)`.
- **Batched insertion**: `mount` builds into a `DocumentFragment` and inserts once.

---

## ⌨️ Input & IME (Multi-language / Japanese Composition)

`WebViewSurface` takes pointer, keyboard, and IME composition input:

```java
// Focus & standard inputs
surface.mouseMove(x, y);
surface.mouseButton(MouseButton.LEFT, true);
surface.charTyped('A');

// IME Composition (Japanese / Asian text input)
surface.compositionStart();
surface.compositionUpdate("にほんご", 2);

// Position OS IME candidate window right below the caret
float[] cursorRect = surface.imeCursorRect(); // [x, y, width, height] in CSS pixels

surface.compositionEnd("日本語");
```

---

## 🎯 Scope and Design Boundaries

EnderFrameLib `:core` is purpose-built as an **in-process embedded UI engine** (e.g., game HUDs, desktop tool panels, diagnostics dashboards, reactive forms), NOT a full-featured web browser.

| Supported | Deliberately Excluded / Out of Scope |
| :--- | :--- |
| ✅ Flexbox, Grid, Blocks, Inline formatting (subset; see the WPT numbers above) | ❌ JavaScript engines (V8 / SpiderMonkey) |
| ✅ WHATWG DOM mutation & UI Events from Java (subset) | ❌ Bundled video codecs & WebRTC |
| ✅ CSS animations, transforms, opacity, shadows | ❌ Cross-process IPC / Chromium multi-process overhead |
| ✅ System outline fonts & TTF/OTF `@font-face` | ❌ Full Web browser navigation / arbitrary web browsing |
| ✅ GPU (OpenGL / Vulkan) & CPU software rasterizer with pixel parity | ❌ Heavy browser sandbox isolation |

---

## ⏱️ Faster Cold Start (optional, JDK 24+)

The engine itself targets Java 21, but on JDK 24+ you can ship an AOT cache (JEP 483) to cut process-to-first-frame time by roughly 2x — no code change:

```
java -XX:AOTCacheOutput=app.aot -cp <your classpath as jars> YourMain     # training run (once, per build)
java -XX:AOTCache=app.aot        -cp <same jars>             YourMain     # normal runs
```

Measured on Windows (`./gradlew :core:coldStartAb`, median of 7 alternating rounds, 800x600, no system fonts): process start to first frame on the showcase page is 443 ms on JDK 21, 385 ms on JDK 25, and `219 ms` on JDK 25 with the cache; a 2,000-row list goes from 630 ms (JDK 21) to 303 ms. The cache must be built from the same jars (directories are rejected) and the same JDK.

To reproduce in this repository: `./gradlew :core:coldStartAb` trains a cache with a JDK 25 toolchain (only that task uses JDK 25; the engine and the mod still build and run on Java 21) and alternates fresh JVMs on JDK 21, JDK 25, and JDK 25 + cache. With system fonts, the showcase page takes `477 / 421 / 202 ms` open + first frame (`0.42x`). The cache is only used at runtime on the JDK that built it; Minecraft 1.21.1 runs on Java 21, so the mod does not benefit.

System fonts: the first start scans the OS font folders (opening every font file with the pure-Java sfnt reader) and writes a catalog to the per-user cache folder (`%LOCALAPPDATA%\EnderFrame`, `~/Library/Caches/EnderFrame`, or `$XDG_CACHE_HOME/enderframe`). Later starts read the catalog instead (about 25 ms) as long as the font folders' modification times are unchanged; installing or removing a font invalidates it. To control the location, build the resolver yourself with `SystemFonts.load(roots, catalogPath, locale)` (`null` disables the catalog).

---

## 📖 Further Reading

- [BENCHMARK.md](../docs/BENCHMARK.md): Measured numbers, conditions, and how to reproduce them (Japanese).
- [ARCHITECTURE.md](../docs/ARCHITECTURE.md): Module layout, layers, and the mechanical checks that guard them (Japanese).
- [COVERAGE.md](../docs/COVERAGE.md): Supported HTML elements and CSS properties, classified by how they interact on screen, plus the ledger of known differences from browsers.
