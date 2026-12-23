package example.consumer;

import static io.github.bulixengine.ui.UI.div;
import static io.github.bulixengine.ui.UI.render;
import static io.github.bulixengine.ui.UI.style;

import io.github.bulixengine.extension.ElementTemplate;
import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.extension.scene3d.Intersection;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.host.OfficialExtensions;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.platform.window.WindowSystem;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.ServiceLoader;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * 外部利用例（M6f-7H-6）。公開の面だけで、窓なしの利用例を順に試し、1 件ずつ {@code CHECK <名前> PASS|FAIL|SKIP <詳細>} を出す。
 * 1 件でも FAIL なら終了コード 1。
 *
 * <pre>
 * 引数: --expect=core|gl|desktop   置いた成果物（core 単独・core＋gl＋lwjgl・core＋gl＋vulkan＋desktop）。見つかるべき実装が決まる
 *       --gpu-optional             GPU の初期化の失敗を FAIL でなく SKIP にする（GPU の無い CI）
 * </pre>
 *
 * <p>同じ JAR をクラスパスでもモジュールパスでも動かす。どちらで動いているかは自分のモジュールに名前があるかで分かる。</p>
 */
public final class ConsumerCheck {
    static final int RED = 0xFFFF0000;
    static final int GREEN = 0xFF00FF00;
    static final int BLUE = 0xFF0000FF;
    static final int WHITE = 0xFFFFFFFF;

    private final List<String> failures = new ArrayList<>();
    private final String expect;
    private final boolean gpuOptional;
    private final boolean modulePath = ConsumerCheck.class.getModule().isNamed();

    ConsumerCheck(String expect, boolean gpuOptional) {
        this.expect = expect;
        this.gpuOptional = gpuOptional;
    }

    public static void main(String[] args) {
        String expect = "core";
        boolean gpuOptional = false;
        for (String a : args) {
            if (a.startsWith("--expect=")) expect = a.substring("--expect=".length());
            else if (a.equals("--gpu-optional")) gpuOptional = true;
            else throw new IllegalArgumentException("知らない引数: " + a);
        }
        if (!List.of("core", "gl", "desktop").contains(expect)) throw new IllegalArgumentException("--expect は core|gl|desktop: " + expect);
        ConsumerCheck c = new ConsumerCheck(expect, gpuOptional);
        System.out.println("CONSUMER java=" + Runtime.version().feature() + " path=" + (c.modulePath ? "module" : "class") + " expect=" + expect
                + " os=" + System.getProperty("os.name"));
        c.runAll();
        if (!c.failures.isEmpty()) {
            System.out.println("CONSUMER-CHECK FAILED " + c.failures);
            System.exit(1);
        }
        System.out.println("CONSUMER-CHECK OK");
    }

    void runAll() {
        check("png", this::png);
        check("sink", this::sink);
        check("java-ui", this::javaUi);
        check("image-source", this::imageSource);
        check("extension", this::extension);
        check("worker-thread", this::workerThread);
        check("font-from-jar", this::fontFromJar);
        check("resources-default", this::resourcesDefault);
        check("resources-opener", this::resourcesOpener);
        check("scene3d", () -> scene3d(b -> { }));
        gpu();
        windowSystems();
    }

    // ---- 窓なしの利用例 ----

    /** 1. 窓なしで PNG に書く。 */
    void png() throws IOException {
        Path png = Files.createTempFile("consumer", ".png");
        try (View v = BulixEngine.html("<body style='margin:0;background:#0f172a;color:#fff'><h1>Hello</h1></body>").size(200, 100).build()) {
            v.frame(0, true);
            v.writePng(png);
        }
        byte[] head = Arrays.copyOf(Files.readAllBytes(png), 8);
        Files.delete(png);
        require(Arrays.equals(head, new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'}), "PNG の署名でない");
    }

    /** 2. 描くたびに画素を受け取る。 */
    void sink() {
        int[] got = new int[3];
        try (View v = BulixEngine.html("<body style='margin:0;background:#00ff00'></body>").size(80, 40)
                .sink((px, w, h) -> {
                    got[0] = w;
                    got[1] = h;
                    got[2] = px[0];
                }).build()) {
            v.frame(0, true);
        }
        require(got[0] == 80 && got[1] == 40 && got[2] == GREEN, "sink の大きさか色が違う: " + got[0] + "x" + got[1] + " " + hex(got[2]));
    }

    /** 3. Java UI（{@code ui}）で DOM を組む。 */
    void javaUi() {
        try (View v = BulixEngine.html("<body style='margin:0'></body>").size(40, 40).clearColor(WHITE).build()) {
            render(div(style("width:20px;height:20px;background:#0000ff")), v.window().getDocument().getBody());
            v.frame(0, true);
            require(at(v, 5, 5) == BLUE && at(v, 30, 30) == WHITE, "Java UI の箱: " + hex(at(v, 5, 5)) + " " + hex(at(v, 30, 30)));
        }
    }

    /** 4. 独自の画像の出所。 */
    void imageSource() {
        int[] green = new int[16];
        Arrays.fill(green, GREEN);
        String html = "<body style='margin:0'><img src='app:logo' style='display:block;width:10px;height:10px'></body>";
        try (View v = BulixEngine.html(html).size(20, 20).clearColor(WHITE)
                .images(src -> src.equals("app:logo") ? SurfaceImage.of(4, 4, green) : null).build()) {
            v.frame(0, true);
            require(at(v, 5, 5) == GREEN, "差し込んだ画像: " + hex(at(v, 5, 5)));
        }
    }

    /** 5. 利用者が実装する拡張（独自要素の展開）。 */
    void extension() {
        Extension ext = ctx -> ctx.elements().define("x-swatch").expand((attrs, inner) ->
                "<div style='width:10px;height:10px;background:" + ElementTemplate.escape(attrs.getOrDefault("color", "#000")) + "'></div>").register();
        try (View v = BulixEngine.html("<body style='margin:0'><x-swatch color='#ff0000'></x-swatch></body>").size(20, 20).clearColor(WHITE)
                .extension(ext).build()) {
            v.frame(0, true);
            require(at(v, 5, 5) == RED, "拡張の要素: " + hex(at(v, 5, 5)));
        }
    }

    /** 6. 分離駆動（論理をビューのスレッドで動かし、DOM は post の中から触る）。 */
    void workerThread() {
        try (View v = BulixEngine.html("<body style='margin:0'><div id='box' style='width:10px;height:10px;background:#ff0000'></div></body>")
                .size(20, 20).clearColor(WHITE).manualTime().workerThread().build()) {
            v.post(w -> w.getDocument().getElementById("box").setAttribute("style", "width:10px;height:10px;background:#00ff00")).join();
            // ワーカー方式の frame は論理を待たない: 論理の 1 フレームを頼み、後に入れた空の仕事を待つ（論理の列は入れた順に動く）と、
            // その前に頼んだフレームは確定している。実時間の速さに依らない
            v.stepLogic(16);
            v.post(w -> { }).join();
            v.frame(16, true);
            int c = at(v, 5, 5);
            require(c == GREEN, "post の変更が描かれない: " + hex(c));
        }
    }

    /** 7. 利用者の JAR の書体（Ahem: 字は 1em 四方の黒）。 */
    void fontFromJar() throws IOException {
        byte[] ahem;
        try (InputStream in = ConsumerCheck.class.getResourceAsStream("/fonts/Ahem.ttf")) {
            require(in != null, "JAR に書体が無い");
            ahem = in.readAllBytes();
        }
        try (View v = BulixEngine.html("<body style='margin:0'><span style='font:20px/1 Ahem;color:#000'>X</span></body>").size(40, 40)
                .clearColor(WHITE).systemFonts(false).font("Ahem", ahem).build()) {
            v.frame(0, true);
            int dark = 0;
            for (int px : v.pixels()) if ((px & 0xFFFFFF) == 0) dark++;
            require(dark >= 380 && dark <= 420, "Ahem の X が 20×20 の黒でない: " + dark + " 画素");
        }
    }

    static final String RESOURCE_PAGE = "<html><head><link rel='stylesheet' href='consumer:page.css'></head><body style='margin:0'>"
            + "<img src='classpath:/web/mark.svg' style='display:block;width:10px;height:10px'>"
            + "<img src='/web/mark.svg' style='display:block;width:10px;height:10px'></body></html>";

    /** 資源の頁の 3 点（classpath: の SVG・先頭 / の SVG・ns:path の CSS が塗る地）。 */
    static int[] resourceProbe(Consumer<View.Builder> setup) {
        View.Builder b = BulixEngine.html(RESOURCE_PAGE).size(40, 40).clearColor(WHITE);
        setup.accept(b);
        try (View v = b.build()) {
            v.frame(0, true);
            return new int[] {at(v, 5, 5), at(v, 5, 15), at(v, 30, 5)};
        }
    }

    /**
     * 8. 既定の探索範囲（組み立てたスレッドの文脈のクラスローダー）。資源は {@code assets/consumer/}・{@code web/}（どちらもモジュールでは
     * パッケージ）にある: クラスパスでは見え、モジュールパスでは JPMS の規則で（{@code opens} しないので）見えない。
     */
    void resourcesDefault() {
        int[] c = resourceProbe(b -> { });
        boolean visible = c[0] == RED && c[1] == RED && c[2] == BLUE;
        boolean hidden = c[0] == WHITE && c[1] == WHITE && c[2] == WHITE;
        if (modulePath) require(hidden, "モジュールパスの既定では opens しない資源は見えない: " + hexes(c));
        else require(visible, "クラスパスの既定では利用者の JAR の資源が見える: " + hexes(c));
    }

    /** 9. ホストから明示的に渡す口（自分のクラスから開く）。どちらの載せ方でも見える。 */
    void resourcesOpener() {
        int[] c = resourceProbe(b -> b.classpathResources(ConsumerCheck.class::getResourceAsStream));
        require(c[0] == RED && c[1] == RED && c[2] == BLUE, "自分のクラスから開く口で資源が見える: " + hexes(c));
    }

    /** 10. 公式の 3D 拡張: Java で組んだ世界が頁の窓に描かれ、当たりが取れる（GPU では 3D のシェーダーが JAR に入っているかも確かめる）。 */
    static void scene3d(Consumer<View.Builder> setup) {
        View.Builder b = BulixEngine.html("<body style='margin:0'><viewport-3d id='v' style='display:block;width:32px;height:24px'></viewport-3d></body>")
                .size(32, 24).clearColor(WHITE).extension(OfficialExtensions.scene3d());
        setup.accept(b);
        try (View v = b.build()) {
            Scene3D scene3d = v.extensions().require(Scene3D.class);
            Scene scene = scene3d.createScene();
            Viewport3D window = scene3d.viewport("v").orElseThrow();
            Mesh box = scene.createMesh(scene.createBoxGeometry(9, 9, 1), scene.createMaterial().setColor(0xFF0000).setUnlit(true));
            scene.add(box);
            window.setScene(scene);
            v.frame(0, true);
            v.frame(16, true);
            require(at(v, 16, 12) == RED, "3D の箱: " + hex(at(v, 16, 12)));
            Intersection hit = window.pick(16, 12);
            require(hit != null && hit.object() == box, "3D の当たり: " + hit);
        }
    }

    // ---- 装置の発見 ----

    /** 11. GPU の実装を公開の口で見つけ、使えるものは初期化して描く。装置が無い（使えない）のと初期化の失敗を分ける。 */
    void gpu() {
        List<GpuBackendProvider> providers = new ArrayList<>();
        ServiceLoader.load(GpuBackendProvider.class).forEach(providers::add);
        TreeSet<String> ids = new TreeSet<>();
        for (GpuBackendProvider p : providers) ids.add(p.id());
        TreeSet<String> want = new TreeSet<>(switch (expect) {
            case "gl" -> List.of("gl");
            // bulix-desktop は GPU の実装を出さない（Win32 の窓の GL は窓の中の WGL）。GL の GpuBackendProvider は bulix-lwjgl だけ
            case "desktop" -> List.of("vulkan");
            default -> List.<String>of();
        });
        result("gpu-discovery", ids.equals(want) ? null : "見つけた " + ids + "、期待 " + want, "providers=" + ids);
        for (GpuBackendProvider p : providers) {
            String name = "gpu-" + p.id();
            boolean available;
            try {
                available = p.available();
            } catch (RuntimeException | LinkageError e) {
                result(name, "available() が投げた: " + e, null);
                continue;
            }
            if (!available) {
                System.out.println("CHECK " + name + " SKIP 装置不在（available() が false）");
                continue;
            }
            try (View v = BulixEngine.html("<body style='margin:0;background:#ff0000'></body>").size(32, 24)
                    .target(BulixEngine.Target.GPU).gpu(p.api()).build()) {
                v.frame(0, true);
                String kind = v.texture().map(t -> String.valueOf(t.kind())).orElse(null);
                int c = v.pixels()[0];
                result(name, kind != null && c == RED ? null : "texture=" + kind + " 左上=" + hex(c), "texture=" + kind);
                check(name + "-scene3d", () -> scene3d(b -> b.target(BulixEngine.Target.GPU).gpu(p.api())));
            } catch (RuntimeException | LinkageError e) {
                if (gpuOptional) System.out.println("CHECK " + name + " SKIP 初期化の失敗（--gpu-optional）: " + e);
                else result(name, "初期化の失敗: " + e, null);
            }
        }
    }

    /** 12. 窓の系を公開の口で見つける（窓は開かない。実窓は {@link WindowCheck}）。 */
    void windowSystems() {
        TreeSet<String> names = new TreeSet<>();
        List<String> usable = new ArrayList<>();
        for (WindowSystem s : ServiceLoader.load(WindowSystem.class)) {
            names.add(s.name());
            if (s.available()) usable.add(s.name());
        }
        TreeSet<String> want = new TreeSet<>(switch (expect) {
            case "gl" -> List.of("glfw");
            case "desktop" -> List.of("wayland", "win32");
            default -> List.<String>of();
        });
        result("window-discovery", names.equals(want) ? null : "見つけた " + names + "、期待 " + want, "systems=" + names + " usable=" + usable);
    }

    // ---- 小道具 ----

    interface Body {
        void run() throws Exception;
    }

    void check(String name, Body body) {
        try {
            body.run();
            result(name, null, null);
        } catch (Exception | AssertionError e) {
            result(name, String.valueOf(e.getMessage()), null);
        } catch (LinkageError e) {
            result(name, e.toString(), null);
        }
    }

    void result(String name, String failure, String detail) {
        if (failure == null) {
            System.out.println("CHECK " + name + " PASS" + (detail == null ? "" : " " + detail));
        } else {
            System.out.println("CHECK " + name + " FAIL " + failure);
            failures.add(name);
        }
    }

    static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static int at(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    static String hex(int argb) {
        return String.format("%08x", argb);
    }

    static String hexes(int[] c) {
        StringBuilder sb = new StringBuilder();
        for (int x : c) sb.append(sb.isEmpty() ? "" : " ").append(hex(x));
        return sb.toString();
    }
}
