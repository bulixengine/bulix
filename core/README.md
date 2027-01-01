# Bulix (`:core`) — High-Performance Pure-Java HTML/CSS Engine

[![Java 21+](https://img.shields.io/badge/Java-21%2B-blue.svg)](https://openjdk.org/projects/jdk/21/)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](../LICENSE)

Bulix (`:core`) is an independent, lightweight HTML/CSS UI rendering engine written in pure Java 21, built for the per-frame budgets of in-process UIs (game HUDs, tool panels).

It packs drawing commands into immutable arrays, rejects selectors early with Bloom filters, reuses unchanged layout fragments and scene layers between frames, and draws through an instanced SDF GPU shader behind a thin API-neutral device layer (RHI) or a strip-parallel CPU software rasterizer that shades whole rows at a time. It needs only the standard JDK 21: no preview APIs, no JVM flags, no `java.lang.foreign`. It has **zero dependencies on Minecraft or game frameworks** and can be embedded into desktop apps, game engines, tools, or run headlessly for automated image generation.

---

## ⚡ Highlights

- **Built for a 144 Hz frame budget (6.94 ms)**. These are measured values on one machine, not guarantees (see *Performance notes* below):
  - Idle frames are skipped entirely: nothing is restyled, laid out, or drawn.
  - `:hover` toggle (OpenGL, real frame including drawing, showcase page): `0.753 ms`
  - Text update (showcase page): `0.665 ms`
  - One scroll step on a 2,000-row list: `0.214 ms`
  - Opening the showcase page in a warm JVM: `3.63 ms`
  - Document-wide `font-size` change across 2,000 rows that each have a different design: `28.92 ms` (measured 2026-12-15)
  - Compared with headless Chrome 159 on the same documents and inputs (CPU time per frame across all threads, re-measured 2026-12-30), the result depends on the warm-up. After 8,000 frames (about 2 minutes at 60 Hz) all 65 comparable scenes are at or below 1.15×. After about one second (600 frames) 25 of them are above it, mostly hover, text, and style changes, because the JIT compiler is still working. See [BENCHMARK.html](../docs/BENCHMARK.html)
- **Three interchangeable backends with pixel parity**:
  - **CPU** (in `:core`): multithreaded rasterizer that paints row by row in full-width strips. No GPU and no window needed; works in headless, CI, and server environments.
  - **OpenGL 3.2+ Core** (`:core-gl`) and **Vulkan 1.1** (`:core-vulkan`): an SDF shader batches rounded rectangles, borders, shadows, gradients, and glyphs into instanced draws. Shapes the GPU path refuses fall back to a CPU layer.
  - `:core` itself has no compile or runtime dependency on OpenGL, GLFW, Vulkan, or LWJGL, and no native library (fonts are read and rasterized by a pure-Java sfnt reader). GPU backends and window systems (`:core-desktop`'s Win32 window, `:core-lwjgl`'s GLFW window) are discovered through `ServiceLoader`.
- **A subset of web standards** (this is not a browser; see [COVERAGE.html](../docs/COVERAGE.html) for supported elements and properties and known divergences):
  - Layout: Block, Inline, Flexbox, Grid, Table, and Container Queries (`@container`). Multicolumn layout splits lines, blocks, floats, nested multicol, and flex / grid / table containers into per-column box fragments (see the root README for its limits). Coverage is partial (see the root README for the WPT tier-1 numbers); an always-on WPT smoke set of **833 tests** drawn from every targeted spec runs with the unit tests (`WptSmokeTest`). For parsing and computed values, 6,661 of 10,637 cases extracted from WPT's `css/*/parsing/` tests pass (`WptParsingRatchetTest`; all 304 properties, including the CSS Logical 1 properties, are validated at parse time against a value grammar, including math-function type checking).
  - Colors: RGB, HSL, `oklch`, `display-p3`, and gradients.
  - CSS `@keyframes` and `transition` animations.
  - WHATWG DOM interfaces and UI Events (Mouse, Pointer, Keyboard, Wheel, Focus, Clipboard, and IME Composition) for Java callers. There is no JavaScript engine.
- **Architectural Rigor**:
  - 5-layer unidirectional architecture (`l1_base` → `l5_host`) mechanically enforced by `LayerDependencyRatchetTest` (0 upward dependencies).
  - The public API is defined by the packages exported from `io.github.bulixengine.core`. Start with `io.github.bulixengine.api.BulixEngine`.

### Performance notes

All numbers come from [BENCHMARK.html](../docs/BENCHMARK.html) (section "公開している性能値（今の経路）", measured 2026-12-02): one development machine (Windows, JDK 21, 24 hardware threads, 800×600, warm JVM, OpenGL backend), median of 3 runs, ±10–15% run-to-run variation. The font is forced to Arial. Chrome figures published until 2026-12-12 compared `:core`'s wall-clock frame with the sum of Chrome's parallel tasks and have been withdrawn; the Chrome comparison now uses the stage BX-331 procedure (same document bytes, same inputs checked for the same work, only intervals defined the same way on both sides, median of per-pair ratios over at least 3 alternating pairs), and its results are in BENCHMARK.html. The comparison covers this engine's scope only (no JavaScript, single process, a subset of CSS), so it says how much work the same change to the same document takes, not which engine is better overall. Values published before 2026-11-30 were measured on the old layout path (removed in stage BX-176) and are kept in BENCHMARK.html only as a record.

Where `:core` is behind:

- **Restyling is single-threaded.** A document-wide font-size change on a 2,000-row document whose rows each have a different design takes `28.92 ms` (0.74× Chrome's CPU time per frame, re-measured 2026-12-15 after stage BX-336), and `BulixEngine.builder().workerThreads(n)` does not change it (parallel restyling is planned after GA). Changing the inherited `color` on `body` of the same document takes `1.93 ms` since stage BX-220 (measured 2026-12-03; about half of Chrome's CPU time per frame in the BX-331 comparison).
- **Cold start** (process start → first frame, JDK 21, measured 2026-11-30): `438 ms` without system fonts and `543 ms` with them, against `290 ms` for Chrome (see "Faster Cold Start" below for the AOT cache and for packaged apps).
- **Retained heap**: about 12.4 MB and 2.7 MB for the 2,000-row benchmark documents. The comparison with Chrome's heap has not been re-measured on the current path.

Measured 2026-12-04 (median of 5 runs): **resizing** the showcase page takes `1.10 ms` per frame including drawing, and a 2,000-row list `1.99 ms`. **Process memory** (private working set, one JVM process on JDK 25 defaults vs. all headless Chrome processes) is `132 MB` for the showcase page (Chrome: `191 MB`) and `186 MB` for the 2,000-row document with varied designs (Chrome: `213 MB`); most of the JVM figure is the runtime itself.

---

## 📦 Installation

> **Build from source before the first release on Maven Central.** All five Bulix modules publish to a local Maven repository. Use the same version of each module in your application.

```
./gradlew publishMavenJavaPublicationToLocalRepoRepository   # writes all five modules to <repo root>/build/repo
./gradlew :core:verifyPublishedModules                       # publishes, checks the POMs and the JAR contents, and runs a separate consumer project (dev branch)
                                                             # (scripts/release/consumer-check: POM and JAR only, classpath and module path, JDK 21 and 25)
```

### Gradle (Kotlin DSL)

```kotlin
repositories {
    mavenCentral()
    maven { url = uri("path/to/repository/build/repo") }
}

val lwjglVersion = "3.3.3"
val lwjglNatives = "natives-windows" // or natives-linux, natives-macos, natives-macos-arm64, ...

dependencies {
    // CPU rendering only: this is all you need (fonts are read by the engine's own pure-Java sfnt reader; no native library)
    implementation("io.github.bulixengine:bulix-core:2.0.0")

    // GPU rendering or a window: add the modules you use (artifacts of the same version)
    // implementation("io.github.bulixengine:bulix-desktop:2.0.0") Java 25: Win32 window + OpenGL through WGL (FFM, no LWJGL),
    //                                                                            <video>/<audio> with the OS decoders; run with --enable-native-access=ALL-UNNAMED
    // implementation("io.github.bulixengine:bulix-lwjgl:2.0.0")  OpenGL through LWJGL + GLFW window system
    //                                                                            (brings core-gl) + runtimeOnly lwjgl-opengl and lwjgl-glfw natives
    // implementation("io.github.bulixengine:bulix-vulkan:2.0.0") Java 25: Vulkan through FFM and the system Vulkan loader
    //                                                                            (no LWJGL; run with --enable-native-access=ALL-UNNAMED)
}
```

Without a GPU module on the classpath, `Target.SOFTWARE` works and `Target.GPU` fails at `build()` with a message naming the module to add.

---

## 🚀 Quick Start

### 1. Headless Rendering to PNG (No GPU required)

```java
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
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
              <h1>Hello Bulix!</h1>
              <p>Pure Java HTML/CSS rendering in a few lines of code.</p>
            </div>
            """;

        try (View surface = BulixEngine.html(html).size(600, 300).build()) {
            surface.frame(0, true);
            surface.writePng(Path.of("output.png"));
        }
    }
}
```

### 2. Custom Host Embedding (Swing / JavaFX / Game Engines)

```java
BulixEngine.html(html)
    .size(800, 600)
    .sink((int[] pixels, int width, int height) -> {
        // Upload pixels (ARGB) to your game engine texture, Swing BufferedImage, etc.
        // Images decode in the background: one that is not ready yet appears in a later frame.
    })
    .build();
```

### 3. GPU Offscreen (requires `:core-gl` or `:core-vulkan`)

```java
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.frame.GpuApi;

try (View surface = BulixEngine.html(html).size(800, 600)
        .target(BulixEngine.Target.GPU).gpu(GpuApi.AUTO) // GL, VULKAN, or AUTO
        .build()) {
    surface.frame(0, true);
    surface.texture().ifPresent(tex -> { /* native texture handle, no pixel copy */ });
}
```

### One Engine, Several Views

An engine owns the worker threads, the total pixel budget and the video decoder; each view owns its size, DPR, input, render target, clock, resource and i18n resolvers and fonts. `BulixEngine.html(…)` is a shortcut that builds a private engine and closes it with the view. Closing an engine closes its views first.

```java
try (BulixEngine engine = BulixEngine.builder()
        .workerThreads(2)                           // layout and tile workers for all views of this engine
        .resourceBudget(64L << 20, 256L << 20)      // CPU heap pixels, GPU bytes, shared by the views
        .build()) {
    View a = engine.createView().html(html).size(800, 600).build();
    View b = engine.createView().html(html).size(400, 300).workerThread().build(); // logic on the view's own thread

    // DOM work runs on the view's logic queue; post() works from any thread and returns a future
    b.post(window -> window.getDocument().getElementById("title").setTextContent("Ready")).join();

    engine.budget().limits(16L << 20, 64L << 20); // shrink: views give back work layers, then retained layers
    engine.budget().trim();                       // low-memory signal: drop everything that can be regenerated
    engine.budget().usage();                      // totals, peaks, allocations and reclaimed bytes; a.resourceUsage() per view
}
```

Reclaiming happens on each view's own render thread at its next `frame(...)`; a view that has nothing to draw reports `untilNextFrameMs() == 0` until it has given its share back. The picture does not depend on the budget: a view short of memory redraws without retaining layers, and the work layers one frame needs (blur and other effects) are used even above the limit and given back when the frame ends. A hidden view (`setVisible(false)`) gives back everything it draws with, its render target included, and draws the same picture again when it is shown. `view.load(html)` ends the old document's timers, animation frames, listeners and `@font-face` rules and gives the view a new `Window`; the view's settings and `state()` are kept. DOM access (`window()`, `document()`, timers) belongs to the logic side and device access (`frame`, `pixels`, `texture`, `resize`) to the render side; calling either from the wrong side throws `IllegalStateException`.

### Resources in Your Own JAR

`classpath:/web/logo.png`, an image `src` starting with `/` and a stylesheet `ns:path` (read from `/assets/<ns>/path`) are looked up first among the engine's own resources, then through the view's resource opener. By default the opener is the context class loader of the thread that calls `build()` or `openWindow(…)`, read once at that moment, which finds your resources on the classpath. On the module path a class loader does not see the resources of another named module (directories such as `web/` and `assets/<ns>/` count as packages), so pass the lookup of a class in your own module (for example `MyApp.class::getResourceAsStream`); it needs no `opens`:

```java
View view = BulixEngine.html(html).size(800, 600)
        .classpathResources(getClass()::getResourceAsStream) // a class of your module; receives names such as "/web/logo.png"
        .build();
```

Names that are not absolute or that contain `..` are not read, and the engine closes every stream it is given.

### 4. Standalone Desktop Window (requires a window system: `:core-desktop` on Windows, `:core-lwjgl` elsewhere)

```java
import static io.github.bulixengine.api.signal.Signals.*;
import static io.github.bulixengine.api.ui.UI.*;

// Blocks until the window is closed. Input and the frame loop are built in.
BulixEngine.html(html).size(1024, 768).openWindow();

// A setup runs once on the logic side with the public View, after the first document and before the first frame and input
BulixEngine.empty().size(320, 200).openWindow(view -> {
    var count = signal(0);
    render(div(p("Count: ", count), button(onClick(e -> count.update(c -> c + 1)), "Increment")),
            view.window().getDocument().getBody());
});
```

The window appears before the view is ready: the window and the view are prepared at the same time, the window shows the clear colour meanwhile, and input that arrives early is handed to the page after the setup. The view (and the `install` of its extensions) is therefore made on another thread than the one that called `openWindow`. The Win32 and Wayland windows draw the first frames on the CPU and change to the GPU, in the same window, as soon as the GPU is ready; if it is not available they stay on the CPU.

The window is opened by the first available `WindowSystem` on the class path: the Win32 window of `:core-desktop` (Java 25, FFM, no LWJGL; OpenGL through WGL, or the CPU when OpenGL 3.2 is unavailable) on Windows, otherwise the GLFW window of `:core-lwjgl`. `openWindow(setup)` uses the builder's fonts, images, translations, extensions and engine. The window decides the size after opening, the device pixel ratio, how it draws and the clock; the logic runs on its own thread; `manualTime()`, `sink(...)` and `hostDevice(...)` are rejected before the window opens. The window draws the view, so `frame`, `render`, `pixels` and `resize` throw on it. The setup is not run again on resize or `view.load(...)` (use `ViewLifecycleListener#onLoaded`). When the window closes, fails to open or the setup throws, the view is closed, together with a dedicated engine (`BulixEngine.html`/`empty`); an engine passed with `engine.createView()` and its other views stay open. Exceptions from the setup are rethrown. `core-demo/src/main/java/io/github/bulixengine/demo/public_api_examples/WindowSamples.java` builds both examples with the public API only.

The `StandaloneViewer` command line (a development tool, not public API) opens a file or URL: add `--window win32|glfw` to pick the window system and `--render auto|software|gpu|vulkan` to choose how it draws (`vulkan` needs the Win32 window and `:core-vulkan`).

---

## 🧭 Which Package Do I Import?

There are two roots, and each package under them is one feature. Nothing has to be read in order: import the packages you use.

**`io.github.bulixengine.api` — you call it**

| Package | For | Main types |
| :--- | :--- | :--- |
| `api` | Start here: the engine and its views | `BulixEngine`, `View`, `ViewLifecycleListener` |
| `api.dom` | The page: window, document, elements (DOM) | `Window`, `Document`, `Element`, `Node` |
| `api.event` | Events and listeners, mouse and keyboard events | `Event`, `EventTarget`, `EventListener`, `MouseEvent`, `KeyboardEvent` |
| `api.html` | `HTMLElement`, images, video, audio, dialogs | `HTMLElement`, `HTMLImageElement`, `HTMLVideoElement` |
| `api.form` | Forms, inputs, selects, `FormData` | `HTMLFormElement`, `HTMLInputElement`, `HTMLSelectElement`, `FormData` |
| `api.canvas` | `<canvas>` and 2D drawing | `HTMLCanvasElement`, `CanvasRenderingContext2D` |
| `api.cssom` | Style sheets, computed styles, media queries, scrolling options | `CSSStyleSheet`, `CSSStyleDeclaration`, `MediaQueryList` |
| `api.selection` | Selection and text ranges | `Selection`, `Range` |
| `api.transfer` | Drag and drop, clipboard events, files | `DataTransfer`, `DragEvent`, `ClipboardEvent`, `File` |
| `api.observer` | Mutation, resize and intersection observers | `MutationObserver`, `ResizeObserver`, `IntersectionObserver` |
| `api.input` | Input you pass to a view: pointer, keys, text, drags, clipboard | `ViewInput`, `HostInput`, `EditState` |
| `api.frame` | What was drawn: snapshots, hit tests, pixels, textures, budgets | `ViewFrames`, `FrameSnapshot`, `PixelSink`, `TextureHandle` |
| `api.accessibility` | The accessibility tree for screen readers | `ViewAccessibility`, `AccessibilityTree`, `AccessibilityNode` |
| `api.ui` | Build pages in Java | `UI`, `Mount`, `VNode`, `Prop` |
| `api.ui.css` | Typed CSS in Java | `CssClass`, `CssValue` |
| `api.signal` | Signals: values that update what reads them | `Signals`, `Signal`, `WritableSignal`, `Effect` |
| `api.scene3d` | 3D scenes in a page | `Scene3D`, `Scene`, `Viewport3D`, `Object3D`, `Mesh` |
| `api.scene3d.material` | Geometry, materials, textures | `BufferGeometry`, `Material`, `Texture` |
| `api.scene3d.light` | Lights | `DirectionalLight`, `PointLight`, `SpotLight`, `AmbientLight` |
| `api.scene3d.camera` | Cameras | `PerspectiveCamera`, `OrthographicCamera` |
| `api.scene3d.animation` | Animation clips and key frames | `AnimationClip`, `KeyframeTrack` |
| `api.scene3d.math` | Vectors, rotations, matrices, colors | `Vector3`, `Quaternion`, `Matrix4`, `Color` |
| `api.devtools` | Diagnostics (experimental) | `Inspector`, `ElementReport` |
| `api.testing` | UI tests: replay input, compare versions (experimental) | `UiDiff`, `UiCase`, `InputScript` |

**`io.github.bulixengine.spi` — you implement it and plug it in**

| Package | For | Main types |
| :--- | :--- | :--- |
| `spi` | Register an extension | `Extension`, `ExtensionContext` |
| `spi.element` | Custom elements, behaviors, and their drawing | `ElementSpec`, `ElementBehavior`, `ElementRenderer` |
| `spi.font` | Fonts drawn by the host | `HostFont`, `HostTextRun` |
| `spi.image` | Where images come from | `ImageSource`, `HostImage` |
| `spi.gpu` | GPU devices: OpenGL, Vulkan, or your own renderer | `GpuBackendProvider`, `GpuDevice`, `GpuSurface`, `HostGpu` |
| `spi.gpu.description` | Descriptions of buffers, textures, pipelines, shaders | `PipelineDesc`, `TextureDesc`, `BufferDesc`, `ShaderProgram` |
| `spi.window` | Window systems | `WindowSystem`, `PlatformWindow`, `WindowEvents` |
| `spi.media` | Video decoders, audio output, native calls | `VideoDecoder`, `VideoStream`, `AudioOutput` |
| `spi.lifetime` | Close device resources in order | `OwnedResources` |

Most pages need two lines: `import io.github.bulixengine.api.*;` and `import io.github.bulixengine.api.dom.*;`. On Java 25 a single `import module io.github.bulixengine.core;` covers every package; then import `Color` and `Declaration` by name, because two packages have a type with that name. Packages before `2.0.0-rc.13` had other names; [the migration guide](../docs/migration.html#packages) has the table and a tool that rewrites your imports.

---

## ⚛️ Declarative UI DSL in Pure Java

`io.github.bulixengine.api.ui` builds pages from Java with element functions (`UI`) and signals (`Signals`, in `api.signal`). It depends only on the DOM types and writes to the live DOM directly: there is no virtual-DOM diffing and no hook lifecycle.

```java
import static io.github.bulixengine.api.signal.Signals.*;
import static io.github.bulixengine.api.ui.UI.*;
import io.github.bulixengine.api.ui.Mount;

// 1. Signals: a writable value and a value derived from it (dependencies are passed explicitly)
var count = signal(0);
var doubled = computed(count, n -> n * 2);

// 2. Declarative element tree
var app = div(className("counter-card"),
    h1("Bulix UI DSL"),
    p("Count: ", count), // the text node follows the signal
    p(text(doubled, n -> "Doubled: " + n)),
    button(className("btn primary"), onClick(e -> count.update(c -> c + 1)), "Increment"),
    button(className("btn"), onClick(e -> count.set(0)), "Reset")
);

// 3. Render into a DOM node; the Mount owns every subscription made for it
Mount mount = render(app, rootElement);
mount.close(); // or render again into the same node: mount.render(...)
```

### Highlights:
- **Signals**: `signal(initial)` (`get` / `set` / `update`), `computed(...)`, `effect(...)` and `batch(tx -> ...)`. A computed value listens to its sources only while something listens to it; each change (and each batch) runs an effect once, even through diamond-shaped dependencies. There is no process-wide state, so a model works without a document or a view.
- **Element functions**: `div(...)`, `span(...)`, `button(...)`, `element(tag, ...)` and more, with props `id`, `className`, `htmlFor`, `attr`, `style`, `on(...)` / `onClick(...)`, `key`, `ref` and `bind(signal, (el, value) -> ...)`. Event listeners receive the DOM `Event`. Finding elements is left to the DOM (`querySelector`, `getElementById`).
- **Conditions and lists**: `dynamic(signal, value -> children)` re-renders its children when the value changes. Children with the same `key(...)` keep their nodes and subscriptions; other children are disposed in place. No wrapper element is added.
- **Subscription lifetime**: `render(vnode, container)` returns an `AutoCloseable` `Mount`. Its subscriptions end when it renders again into the same container, when it is closed, when its nodes are removed from the document from outside (checked by a `MutationObserver` at the microtask checkpoint, so nodes moved elsewhere in the same task stay live), or when the document ends (the view fires `pagehide` at the old `Window` when it closes or loads another document).

### Typed CSS (`api.ui.css`)

`io.github.bulixengine.api.ui.css` writes stylesheets in Java with CSS's own concepts: classes (`CssClass`), custom properties (`CustomProperty`) and nested compound selectors (`nested("&.active", ...)`). Property functions are generated from the engine's property table, so keyword enums hold only the values each property's grammar accepts, and length functions reject percentages or negative values where the grammar does. Declarations can also be written as strings; both go through the same CSS parser as the document's stylesheets.

```java
import static io.github.bulixengine.api.signal.Signals.*;
import static io.github.bulixengine.api.ui.UI.*;
import static io.github.bulixengine.api.ui.css.Css.*;
import io.github.bulixengine.api.ui.css.Color;
import io.github.bulixengine.api.ui.css.CssCheck;
import io.github.bulixengine.api.ui.css.CssClass;
import io.github.bulixengine.api.ui.css.CustomProperty;
import io.github.bulixengine.api.ui.css.Keyword.Display;

CustomProperty<Color> accent = CustomProperty.of("accent");
CssClass dark = CssClass.of("theme-dark", accent.is(hex(0x38bdf8)));          // a theme is a class that declares custom properties
CssClass chip = CssClass.of("chip", display(Display.INLINE_BLOCK), padding(px(6), px(12)), borderRadius(px(999)),
    "cursor: pointer",                                                        // string declarations use the same parser
    nested("&.active", background(accent)), nested("&:hover", opacity(0.9)));

var active = signal(false);
render(div(dark, span(chip, toggleClass("active", active), onClick(e -> active.update(a -> !a)), "Chip")), rootElement);

// Development-time diagnostics, run on demand: same-name definitions, equal-specificity conflicts,
// undefined/unused custom properties, !important, raw values and declarations the parser dropped.
CssCheck.run(rootElement.getOwnerDocument(), dark, chip).forEach(System.err::println);
```

---

## ⌨️ Input & IME (Multi-language / Japanese Composition)

`view.input()` takes pointer, keyboard, text and IME composition input from any thread. Keys use the DOM `key` / `code` names (the window adapter converts its own key numbers), and each input reports what the document did with it:

```java
import io.github.bulixengine.api.input.*;

try (View view = BulixEngine.html("<input id='name'>").size(400, 100).build()) {
    view.frame(0, true);
    ViewInput in = view.input();
    in.dispatch(HostInput.pointerMove(20, 10));
    in.dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
    in.dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
    in.dispatch(HostInput.keyDown("a", "KeyA", KeyMods.CONTROL))
      .thenAccept(r -> { if (!r.consumed()) System.out.println("not for the UI: pass it to the game"); }); // defaultPrevented() and consumed() are separate
    in.dispatch(HostInput.text("A"));

    // IME composition (Japanese / Asian text input)
    in.dispatch(HostInput.compositionStart());
    in.dispatch(HostInput.compositionUpdate("にほんご", 2));
    // Place the OS candidate window at the caret (CSS px); selection and composition are UTF-16 offsets
    in.edit().ifPresent(e -> System.out.println("candidate window at " + e.caret()));
    in.dispatch(HostInput.compositionEnd("日本語"));
}
```

To route a press between the UI and a game without waiting for the logic side, read the last drawn frame: `view.frames().drawn()` answers `hitTest(x, y)` with the element and what a press would do (`HitResult.Interaction`: `ACTIVATE`, `EDIT`, `SCROLLBAR`, `NONE`), and `in.pointerCapture()` tells which element holds the current press. `in.focus()` returns the focused element as a handle. A host asks for a redraw with `view.requestFrame()`, reports outside changes with `view.invalidate().paint(handle)` / `.layout(handle)`, and may sleep while `view.untilNextFrameMs()` is above 0 (a `double`; positive infinity means "until input arrives", so round up with `(long) Math.ceil(ms)` before passing it to a millisecond sleep). Pages read and set the selection of text fields with the DOM members (`selectionStart`, `setSelectionRange`, `setRangeText`, `select`).

The text of a password field is drawn as `•`, and the input port does not hand it out: `in.focus()` reports `hints().password()` as `true`, and `in.edit()` leaves the surrounding text empty. If your host draws its own text box over the field, hide the text there too.

Tell a view when nobody can see it, for example while its game screen is closed but kept: `view.setVisible(false)`. The page then reads `document.isHidden()` as `true` and gets `visibilitychange`; `requestAnimationFrame`, animations, and drawing stop, and timers run at most once a second, as in a background browser tab. Forced frames (`view.frame(now, true)`) still draw. A view opened with `openWindow(…)` does this by itself while its window is minimized.

Images and videos tell the page how loading went. An `<img>` gets `load` or `error` after each change of `src`, also when it is hidden or not in the document yet, and `HTMLImageElement` answers `isComplete()`, `getCurrentSrc()`, `getNaturalWidth()`, and `getNaturalHeight()`. A `<video>` or `<audio>` gets `loadeddata` or `error` when it opens, and `getError()` gives the reason. If your `ImageSource` is still fetching an image, return `true` from `isPending(src)` and call `view.invalidate().images()` when it arrives; without it, a missing image is an error at once. The engine calls `unused(src)` when the view stops using an image, so the source can free it or count how much a page uses. `image-rendering: pixelated` keeps the pixels of enlarged images sharp on the CPU, OpenGL, and Vulkan.

```java
import io.github.bulixengine.api.html.HTMLImageElement;

View view = BulixEngine.html("<img id='icon' src='icon.png'>").size(200, 100).build();
HTMLImageElement icon = (HTMLImageElement) view.window().getDocument().getElementById("icon");
icon.addEventListener("error", e -> icon.setSrc("fallback.png"));
```

A host can play videos and sounds that are not files, for example entries of a compressed JAR. Pass `OfficialDecoders.osVideo` a function from a name such as `mymod:media/intro.mp4` to a `MediaResource` that opens a new stream (or a channel, if you can read from any position). The engine keeps neither a copy on disk nor the whole contents in memory; it opens the stream again to go back. The engine does not know where a page came from, so give the view `mediaNames(…)` to turn `<video src='intro.mp4'>` into that name.

```java
import io.github.bulixengine.api.*;
import io.github.bulixengine.spi.media.NativeCall;
import io.github.bulixengine.spi.media.VideoDecoder;
import java.net.URL;

public class ModVideos {
    /** {@code nativeCall} is your bridge to the operating system's decoders (FFM, or JNA on Java 21). */
    static VideoDecoder decoder(NativeCall nativeCall) {
        HttpFetcher http = HttpFetcher.create(NetworkPolicy.publicOnly());
        return OfficialDecoders.osVideo(nativeCall, http, () -> 512L << 20, name -> {
            URL found = ModVideos.class.getResource("/assets/" + name.replace(':', '/'));
            return found == null ? null : found::openStream;
        });
    }

    static View page(BulixEngine engine) {   // built with BulixEngine.builder().videoDecoder(decoder(…))
        return engine.createView().html("<video src='intro.mp4'></video>").size(320, 180).videos(true)
                .mediaNames(src -> src.contains(":") ? null : "mymod:media/" + src)
                .build();
    }
}
```

To draw text of a host font on a `<canvas>`, implement `HostFont.rasterize(HostTextRun)`. `FrameSnapshot.visibleBounds(handle)` gives the part of an element that is left after the clipping of its ancestors and the viewport, for example to place a native widget over it.

Copy, cut, and paste go through the clipboard you connect with `in.setClipboard(...)`, which carries plain text only. Pages can listen for `copy`, `cut`, and `paste` (`ClipboardEvent`), read or replace the data, and cancel them. Formats other than text stay inside the view that copied them.

---

## 🔊 Reading a Page Aloud (Accessibility Tree)

`view.accessibility()` gives a host what a screen reader needs, without an OS window. The tree holds the role, name, description, value, and state of every element that is on the page. Names follow the W3C *Accessible Name and Description Computation*, and roles follow *ARIA in HTML*, so ordinary HTML and `aria-*` attributes are all a page needs.

```java
try (View view = BulixEngine.html("<title>Shop</title><button id='buy'>Buy</button><p role='status' id='note'></p>").size(300, 100).build()) {
    view.accessibility().onUpdate(update -> {
        update.tree().focused().ifPresent(node -> System.out.println(node.name() + " " + node.role().ariaName())); // "Buy button"
        update.announcements().forEach(said -> System.out.println(said.text())); // aria-live, role=status, role=alert
    });
    view.frame(0, true);
}
```

- `tree()` and the nodes are immutable values. Take the tree on the logic side (inside `view.post(…)` or a listener), then read it from any thread. For the position of a node, pass `node.element()` to `FrameSnapshot.bounds`.
- `onUpdate` calls you only when the tree changed. Changes in a row are gathered for about 0.1 seconds; a focus move is reported at once. A page without a listener pays nothing.
- `focus`, `press`, `setValue`, and `scrollIntoView` act for the user. The page gets the same events as from a key or a click.
- The engine does not talk to the screen readers of the operating system yet.

---

## 🔍 Inspecting a View

`Inspector.of(view)` (package `io.github.bulixengine.api.devtools`, experimental) reads diagnostics on demand only; nothing is scanned or timed while you do not ask:

```java
import io.github.bulixengine.api.devtools.*;
import io.github.bulixengine.api.frame.ElementHandle;

try (View view = BulixEngine.html("<style>p { color: red } .note { color: blue }</style><p class='note' id='n'>hi</p>").size(200, 100).build()) {
    view.frame(0, true);
    Inspector inspector = Inspector.of(view);
    ElementHandle p = view.elements().handle(view.window().getDocument().getElementById("n"));
    inspector.element(p).ifPresent(r -> {
        System.out.println(r.selector() + " " + r.borderBox().getWidth());       // p#n.note and the border-box width
        System.out.println(r.declarations().get("color").value());               // blue (the winning declaration)
        r.rules().forEach(m -> System.out.println(m.origin() + " " + m.selector())); // the matched rules, in cascade order
    });
    inspector.profile(true);   // per-view stage timings from now on
    view.frame(16, true);
    inspector.stages().forEach(t -> System.out.println(t.stage() + " " + t.meanMs() + " ms"));
}
```

GPU views of one `BulixEngine` share a single device that the engine owns and releases after its views; a device passed with `hostDevice(...)` stays the host's.

---

## 🎯 Scope and Design Boundaries

Bulix (`:core`) is purpose-built as an **in-process embedded UI engine** (e.g., game HUDs, desktop tool panels, diagnostics dashboards, reactive forms), NOT a full-featured web browser.

| Supported | Deliberately Excluded / Out of Scope |
| :--- | :--- |
| ✅ Flexbox, Grid, Blocks, Inline formatting (subset; see the WPT numbers above) | ❌ JavaScript engines (V8 / SpiderMonkey) |
| ✅ WHATWG DOM mutation & UI Events from Java (subset) | ❌ Bundled video codecs & WebRTC |
| ✅ CSS animations, transforms, opacity, shadows | ❌ Cross-process IPC / Chromium multi-process overhead |
| ✅ System outline fonts & TTF/OTF `@font-face` | ❌ Full Web browser navigation / arbitrary web browsing |
| ✅ GPU (OpenGL / Vulkan) & CPU software rasterizer with pixel parity | ❌ Heavy browser sandbox isolation |

---

## ⏱️ Faster Cold Start

### Prewarm in the background (any JDK)

Most of the time to the first screen in a new JVM is one-time work: loading classes, parsing the built-in style sheet, and running code that is not compiled yet. Call `BulixEngine.prewarm()` as early as you can, for example while your application or game is still loading. It draws a small sample page on a low-priority daemon thread, once per process, and keeps no view. You do not have to wait for the returned `CompletableFuture`.

```java
BulixEngine.prewarm(); // returns at once
```

Measured on Windows with JDK 21 and system fonts (2026-12-26, new JVM for each run, median of 7 alternating rounds, `ColdStartMain`): opening the showcase page and drawing its first frame takes `631 ms` without the call and `116 ms` after it has finished. The prewarm itself takes about `694 ms` in the background.

### Ship a desktop app that starts fast

Much of a start goes into loading and linking classes. The JDK can do that once, when you build the app, and keep the result in a file: an **AOT cache** on Java 25, an **AppCDS archive** on Java 21. Ship that file inside the app, next to its own Java runtime. The code does not change.

Process start to a visible window, and to the first frame with the page in it (showcase page, 800×600, Windows, system fonts, median of 7 alternating rounds, 2027-01-01, `./gradlew :core-desktop:packagedStartAb`; the Java 25 rows use the Win32 window, the Java 21 rows the GLFW window):

| | Window | Page |
| :--- | ---: | ---: |
| Java 25, started with `java` | `229 ms` | `598 ms` |
| Java 25 + AOT cache, packaged as below | `252 ms` | `340 ms` |
| Java 21, started with `java` | `344 ms` | `725 ms` |
| Java 21 + AppCDS, packaged as below | `313 ms` | `469 ms` |

The Win32 window draws its first frames on the CPU; in the packaged Java 25 app the GPU takes over after `492 ms`.

You need a JDK 25 (`jlink` and `jpackage` are in its `bin` folder), your app as a named module (`my.app` here), and every JAR it needs, its own included, in one folder `libs`. Build on the OS you ship for. The app must be able to end by itself, because the JVM writes the file when the app ends normally:

```java
package my.app;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;

public class Main {
    static final String PAGE = "<h1>Hello</h1>";

    public static void main(String[] args) {
        boolean training = args.length > 0 && args[0].equals("--train");
        if (training) {
            // A window draws on the CPU until the GPU is ready. Draw one frame that way first: the window alone may not get that far
            try (View once = BulixEngine.html(PAGE).size(1024, 768).build()) {
                once.frame(0, true);
            }
        }
        BulixEngine.html(PAGE).size(1024, 768).openWindow(view -> {
            // Use the features your first screen needs here: only classes loaded in this run are saved
            // Stay open until the window has changed to the GPU
            if (training) view.window().setTimeout(() -> System.exit(0), 5_000);
        });
    }
}
```

The same lines work in PowerShell and in a Linux shell (Java 25 on Windows; the table below has the other targets):

```shell
# 1. Link the app, the engine and the JDK modules they use into one runtime
jlink --module-path libs --add-modules "my.app,io.github.bulixengine.desktop" --no-header-files --no-man-pages --output runtime

# 2. Train: run the app once with that runtime (it opens its window and ends)
./runtime/bin/java "-XX:AOTCacheOutput=runtime/lib/app.aot" "-Xmx512m" "--enable-native-access=io.github.bulixengine.desktop,io.github.bulixengine.vulkan" -m my.app/my.app.Main --train

# 3. Add the launcher: the options of step 2, with the file now read instead of written
jpackage --type app-image --name MyApp --module my.app/my.app.Main --runtime-image runtime --java-options '-XX:AOTCache=$APPDIR/../runtime/lib/app.aot' --java-options "-Xmx512m" --java-options "--enable-native-access=io.github.bulixengine.desktop,io.github.bulixengine.vulkan" --dest dist
```

Then pack the folder `dist/MyApp`: a zip on Windows, a `tar.gz` on Linux (it keeps the executable bit). If you use an SLF4J provider such as `org.slf4j.simple`, add its module in step 1 too.

| Target | Step 1 | Steps 2 and 3 |
| :--- | :--- | :--- |
| Java 25 on Windows | as above | as above |
| Java 25 on Linux (GLFW window) | add `io.github.bulixengine.lwjgl` | add `,org.lwjgl` at the end of `--enable-native-access=…` |
| Java 21 (GLFW window) | `io.github.bulixengine.lwjgl` instead of `io.github.bulixengine.desktop`, `jdk.crypto.ec` for https pages, and the option `--generate-cds-archive` | `-XX:ArchiveClassesAtExit=runtime/lib/app.jsa` in step 2 and `-XX:SharedArchiveFile=$APPDIR/../runtime/lib/app.jsa` in step 3, instead of the two AOT options; no `--enable-native-access` |

For the GLFW window, name LWJGL in your `module-info.java`, because `bulix-lwjgl` only uses it when it is there: `requires org.lwjgl.natives; requires org.lwjgl.glfw.natives; requires org.lwjgl.opengl.natives;`. The natives JARs of the target OS go into `libs` with the others.

When the file does not fit, the JVM says nothing and starts at the normal speed. These rules keep it fitting:

- **Link the JARs; do not ship them as files.** Java 25 refuses the file when the modification time of a JAR has changed, and unpacking a zip changes it (zip times have 2-second steps and no time zone).
- **Set `-Xmx`.** Without it, a PC with 128 GB of memory or more gets a heap above 32 GB, where the JVM lays out objects differently and refuses the file. For the same reason, use the same garbage collector in steps 2 and 3.
- **Use one kind of file.** A JVM that is given both an AOT cache and an AppCDS archive does not start.
- **Build it again for every release, every OS and every JDK update.**
- **Train with a real window.** A run that only renders to an image leaves the window's classes out. On a build server without a screen, run step 2 under Xvfb.

**Check it** once the app is packed, unpacked somewhere else and started from there: set the environment variable `JAVA_TOOL_OPTIONS` to `-Xlog:class+load:file=classes.log`, start the app, close it, and look at the `io.github.bulixengine` lines of `classes.log`. They end in `source: shared objects file` (Java 21: `source: shared objects file (top)`), except for a few classes the training did not reach. If all of them end in `source: jrt:/…`, the file was refused.

**If your app or one of its libraries is not a named module**, keep the JARs on the class path. Run `jpackage` with `--input libs`, `--main-jar`, `--main-class` and a runtime linked from JDK modules only; train by starting that launcher with the option of step 2 in `JAVA_TOOL_OPTIONS`, writing the file into `libs`; then run `jpackage` again with the option of step 3 (`$APPDIR/app.aot` or `$APPDIR/app.jsa`). On Java 25, give every JAR a modification time in whole seconds before you start, and ship a `tar.gz`: a zip shifts the times in another time zone. AppCDS on Java 21 has neither limit.

This repository builds `StandaloneViewer` this way: `./gradlew :core-desktop:packageViewer` (Java 25) and `./gradlew :core-desktop:packageViewerOnJava21`. `checkPackagedViewer` and `checkPackagedViewerOnJava21` unpack the archive elsewhere, start it, and fail when the file is not used.

### AOT cache without packaging (JDK 25+)

A program that you start with `java` from JARs can use the cache too:

```
java -XX:AOTCacheOutput=app.aot -cp <your classpath as jars> YourMain     # training run (once, per build)
java -XX:AOTCache=app.aot        -cp <same jars>             YourMain     # normal runs
```

Measured on Windows (`./gradlew :core:coldStartAb`, median of 7 alternating rounds, 800x600, no window, no system fonts, 2026-11-30): process start to first frame on the showcase page is 443 ms on JDK 21, 385 ms on JDK 25, and `219 ms` on JDK 25 with the cache; a 2,000-row list goes from 630 ms (JDK 21) to 303 ms. With system fonts, the showcase page takes `477 / 421 / 202 ms` open + first frame (`0.42x`). The cache must be built from the same jars (directories are rejected) and the same JDK. Minecraft 1.21.1 runs on Java 21, so the mod does not benefit.

### System font catalog

The first start scans the OS font folders (opening every font file with the pure-Java sfnt reader) and writes a catalog to the per-user cache folder (`%LOCALAPPDATA%\Bulix`, `~/Library/Caches/Bulix`, or `$XDG_CACHE_HOME/bulix`). Later starts read the catalog instead (about 25 ms) as long as the font folders' modification times are unchanged; installing or removing a font invalidates it. To control the location, build the resolver yourself with `SystemFonts.load(roots, catalogPath, locale)` (`null` disables the catalog).

---

## 📖 Further Reading

- [BENCHMARK.html](../docs/BENCHMARK.html): Measured numbers, conditions, and how to reproduce them (Japanese).
- [ARCHITECTURE.html](../docs/ARCHITECTURE.html): Module layout, layers, and the mechanical checks that guard them (Japanese).
- [COVERAGE.html](../docs/COVERAGE.html): Supported HTML elements and CSS properties, classified by how they interact on screen, plus the ledger of known differences from browsers.
