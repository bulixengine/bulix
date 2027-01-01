package io.github.bulixengine.core.l5_host.view_surface.view_ports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.WindowControls;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.architecture_guards.state_and_lifetime.Reachable;
import io.github.bulixengine.core.l2_document.dom.document_object.DomWindow;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.spi.element.HostDrawing;
import io.github.bulixengine.spi.image.SurfaceImage;
import io.github.bulixengine.api.scene3d.animation.AnimationClip;
import io.github.bulixengine.api.scene3d.AnimationMixer;
import io.github.bulixengine.api.scene3d.material.BufferAttribute;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import io.github.bulixengine.api.scene3d.Camera;
import io.github.bulixengine.api.scene3d.animation.KeyframeInterpolation;
import io.github.bulixengine.api.scene3d.animation.KeyframeTrack;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.Mesh;
import io.github.bulixengine.api.scene3d.Object3D;
import io.github.bulixengine.api.scene3d.Panel3D;
import io.github.bulixengine.api.scene3d.Scene;
import io.github.bulixengine.api.scene3d.Scene3D;
import io.github.bulixengine.api.scene3d.material.Texture;
import io.github.bulixengine.api.scene3d.Viewport3D;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.OfficialExtensions;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.devtools.Inspector;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.canvas.HTMLCanvasElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.dom.Window;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 閉じた物の取っ手（BX-382。{@code ownership.txt}）: 利用者が取っ手を持ったままでも、閉じたビュー・替えた文書・終わった場面の中身は残らない。
 * 同じ手順で中身の量だけを変えた 2 つのビューを作って閉じ、取っ手から届く物が増えないことを、全ての種類の取っ手と閉じる順で確かめる。
 */
class ClosedHandlesTest {
    /** DOM の取っ手（文書の木は、ブラウザと同じく取っ手を持つ間は残る。ビューの中身は残らない）。 */
    private static final Set<String> DOM = Set.of("Window", "Document", "Element", "Selection", "computed style", "classList", "style", "matchMedia", "Event",
            "Object3DEvent", "Viewport3D", "Panel3D element", "canvas context");
    private static final String[] DOM_TYPES = {"core.l2_document.dom.", "core.l2_document.css.", "web."};
    /** 値（持っている間は中身を読める。ビューの開いた物へは届かない）。 */
    private static final Set<String> VALUES = Set.of("FrameSnapshot", "HitResult", "AnimationClip");
    /** 場面だけを終えたときに、中身の残らない取っ手。 */
    private static final Set<String> OF_SCENE = Set.of("Scene", "Geometry frozen", "Geometry own", "Geometry draft", "Material", "Texture", "Mesh", "Camera",
            "Panel3D", "AnimationMixer", "AnimationAction", "Skeleton", "Raycaster", "Intersection", "Object3DEvent");

    /** 開いたビューと、その全ての種類の取っ手。 */
    private static final class Opened {
        final Map<String, Object> handles = new LinkedHashMap<>();
        final View view;
        final Scene scene;
        final Material material;
        final List<BufferGeometry> geometry;

        /** 利用者の受け手が持つ物（受け手ごとに中身の量が違う）。 */
        private static Runnable keeping(int n) {
            int[] big = new int[n * 100];
            return () -> big[0]++;
        }

        Opened(int n) {
            StringBuilder rows = new StringBuilder(), css = new StringBuilder(), options = new StringBuilder();
            for (int i = 0; i < n; i++) {
                rows.append("<p class='r r").append(i).append("' id=r").append(i).append(">row <b>text</b> {{k}}</p><img src='host:").append(i).append("'>");
                css.append(".r").append(i).append("{padding-left:").append(i).append("px}");
                options.append("<option>").append(i);
            }
            Runnable sink = keeping(n), navigate = keeping(n), timer = keeping(n), frame = keeping(n), user = keeping(n);
            view = BulixEngine.html("<!doctype html><style>.r{color:#123;transition:color 1s}#ed{border:1px solid}" + css
                            + "#m{animation:m 9s linear infinite;width:9px;height:9px}@keyframes m{to{transform:translateX(90px);opacity:.5}}</style>"
                            + "<viewport-3d id=v style='display:block;width:200px;height:100px'></viewport-3d><div id=ed contenteditable>edit me</div>"
                            + "<input id=in value=abc><select id=sel>" + options + "</select><canvas id=c width=40 height=40></canvas><x-host id=h></x-host>"
                            + "<div id=m></div><div id=sc style='height:40px;overflow:auto'><div style='height:" + 100 * n + "px'></div></div>"
                            + "<ul data-list=l><li>{{a}}</li></ul>" + rows)
                    .size(800, 600).manualTime().sink((p, w, h) -> sink.run()).extension(OfficialExtensions.scene3d())
                    .images(src -> src.startsWith("host:") ? SurfaceImage.of(n, 4, new int[4 * n]) : null)
                    .extension(ctx -> {
                        ctx.onClose(user);
                        ctx.elements().define("x-host").renderer(slot -> HostDrawing.pixels(SurfaceImage.of(n, n, new int[n * n]))).register();
                    })
                    .onError(e -> user.run())
                    .resources(src -> { user.run(); return null; })
                    .i18n(key -> { user.run(); return key; })
                    .audio(e -> { user.run(); return null; })
                    .scripts((w, script) -> user.run())
                    .lifecycleListener(new ViewLifecycleListener() {
                        @Override public void onLoaded() { user.run(); }
                    })
                    .build();
            View v = view;
            v.onNavigate(url -> navigate.run());
            v.input().setExternalDragHandler(data -> { user.run(); return false; });
            v.input().setClipboard(new Clipboard() {
                @Override public String get() { user.run(); return ""; }
                @Override public void set(String text) { user.run(); }
            });
            WindowControls window = ((EngineSurface) v).view().windowControls();
            window.addStateListener(st -> user.run());
            handles.put("WindowControls", window);
            v.frame(0, true);
            handles.put("View", v);
            handles.put("engine", v.engine());
            handles.put("input", v.input());
            handles.put("state", v.state());
            handles.put("frames", v.frames());
            handles.put("extensions", v.extensions());
            handles.put("elements", v.elements());
            handles.put("invalidate", v.invalidate());
            handles.put("Inspector", Inspector.of(v));
            handles.put("ViewOutput", v.openOutput(1f));
            handles.put("Subscription watch", v.state().watch("k", x -> timer.run()));
            handles.put("Subscription bind", v.state().bind("k2", () -> { timer.run(); return "1"; }));
            v.state().set("k", "1");
            List<Map<String, String>> list = new ArrayList<>();
            for (int i = 0; i < n; i++) list.add(Map.of("a", "b"));
            v.state().setList("l", list);
            Window w = v.window();
            Document d = w.getDocument();
            HTMLElement row = (HTMLElement) d.getElementById("r3"), editor = (HTMLElement) d.getElementById("ed");
            handles.put("Window", w);
            handles.put("Document", d);
            handles.put("Element", row);
            window.setMaximizeButton(row);
            handles.put("ElementHandle", v.elements().handle(row));
            handles.put("Selection", d.getSelection());
            handles.put("computed style", w.getComputedStyle(row));
            handles.put("classList", row.getClassList());
            handles.put("style", row.getStyle());
            handles.put("matchMedia", w.matchMedia("(min-width: 1px)"));
            var canvas = ((HTMLCanvasElement) d.getElementById("c")).getContext("2d");
            for (int i = 0; i < n; i++) canvas.fillRect(i, i, 1, 1);
            handles.put("canvas context", canvas);
            w.setTimeout(timer, 1_000_000);
            w.setInterval(timer, 1_000_000);
            w.requestAnimationFrame(t -> frame.run());
            w.newResizeObserver((e, o) -> frame.run()).observe(row);

            Scene3D api = v.extensions().require(Scene3D.class);
            Viewport3D viewport = api.viewport("v").orElseThrow();
            Scene s = scene = api.createScene();
            viewport.setScene(s);
            BufferGeometry frozen = s.createSphereGeometry(1, 8 + n / 4, 8 + n / 4), own = s.createBufferGeometry(), draft = s.createBufferGeometry();
            float[] xyz = new float[n * 9];
            for (int i = 0; i < xyz.length; i++) xyz[i] = i % 7;
            own.setAttribute("position", new BufferAttribute(xyz, 3));
            own.update();
            draft.setAttribute("position", new BufferAttribute(xyz.clone(), 3));
            geometry = List.of(frozen, own, draft);
            Material mat = material = s.createMaterial();
            Texture texture = s.createTexture(n, n, new int[n * n]);
            mat.setMap(texture);
            Mesh m = s.createMesh(frozen, mat), m2 = s.createMesh(own, mat);
            s.add(m);
            s.add(m2);
            for (int i = 0; i < n * 4; i++) s.add(s.createGroup());
            Camera camera = s.createPerspectiveCamera(50, 0.1, 100);
            s.add(camera);
            viewport.setCamera(camera);
            m.setPosition(0, 0, -3);
            Object[] caught = new Object[2]; // 受け手は取っ手の表を持たない（文書の木は残るので、受け手から全てに届いてしまう）
            m.addEventListener("click", e -> {
                timer.run();
                caught[0] = e;
            });
            row.addEventListener("click", e -> caught[1] = e);
            m.addEventListener("pointerenter", e -> timer.run());
            Panel3D panel = s.createPanel();
            ((HTMLElement) panel.getElement()).setInnerHTML("<div style='width:50px;height:20px'>panel</div>");
            s.add(panel);
            float[] times = new float[n], values = new float[n * 3];
            for (int i = 0; i < n; i++) times[i] = i;
            AnimationClip clip = s.createAnimationClip("a", n, List.of(new KeyframeTrack("x.position", times, values, KeyframeInterpolation.LINEAR)));
            AnimationMixer mixer = s.createAnimationMixer(m);
            handles.put("Scene3D", api);
            handles.put("Viewport3D", viewport);
            handles.put("Scene", s);
            handles.put("Geometry frozen", frozen);
            handles.put("Geometry own", own);
            handles.put("Geometry draft", draft);
            handles.put("Material", mat);
            handles.put("Texture", texture);
            handles.put("Mesh", m);
            handles.put("Camera", camera);
            handles.put("Panel3D", panel);
            handles.put("Panel3D element", panel.getElement());
            handles.put("AnimationClip", clip);
            handles.put("AnimationMixer", mixer);
            handles.put("AnimationAction", mixer.clipAction(clip).play());
            List<Object3D> bones = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                bones.add(s.createGroup());
                s.add(bones.getLast());
            }
            handles.put("Skeleton", s.createSkeleton(bones));
            handles.put("Raycaster", s.createRaycaster());

            v.frame(16, true);
            click(v, 100, 50); // 3D の物の押下
            row.click();
            handles.put("Object3DEvent", caught[0]);
            handles.put("Event", caught[1]);
            java.util.Arrays.fill(caught, null);
            click(v, 30, 110); // 編集する所へフォーカス
            editor.focus();
            for (int i = 0; i < n; i++) v.input().dispatch(HostInput.text("x")); // 取り消しの履歴
            row.getClassList().add("next"); // 遷移の途中
            row.getStyle().setProperty("color", "red");
            d.getElementById("sc").setScrollTop(30);
            v.input().dispatch(HostInput.wheel(0, -1)); // 減速の途中
            v.frame(32, true);
            v.frame(48, true);
            handles.put("Intersection", viewport.pick(100, 50));
            FrameSnapshot snapshot = v.frames().committed().orElseThrow();
            handles.put("FrameSnapshot", snapshot);
            handles.put("HitResult", snapshot.hitTest(100, 50).orElseThrow());
            assertFalse(handles.containsValue(null), handles.toString());
        }

        private static void click(View v, double x, double y) {
            v.input().dispatch(HostInput.pointerMove(x, y));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
        }

        /** 文字 1 つが 1 つの手順（v ビュー・e エンジン・l 文書・s 場面・m 材質・g 形を閉じる）。 */
        Opened then(String order) {
            for (char c : order.toCharArray()) {
                switch (c) {
                    case 'v' -> view.close();
                    case 'e' -> view.engine().close();
                    case 'l' -> {
                        view.load("<p>next");
                        view.frame(64, true);
                    }
                    case 's' -> scene.dispose();
                    case 'm' -> material.dispose();
                    case 'g' -> geometry.forEach(BufferGeometry::dispose);
                    default -> throw new IllegalArgumentException(order);
                }
            }
            return this;
        }
    }

    /** ビューを閉じた後は、どの取っ手から届く物も中身の量に依らない。 */
    @TestFactory
    Stream<DynamicTest> aClosedViewKeepsNoContents() {
        return Stream.of("v", "e", "sv", "lv", "msgv", "vsmg").map(order -> DynamicTest.dynamicTest(order, () -> aClosedViewKeepsNoContents(order)));
    }

    private static void aClosedViewKeepsNoContents(String order) {
        Opened small = new Opened(20).then(order), large = new Opened(60).then(order);
        StringBuilder left = new StringBuilder();
        for (String name : small.handles.keySet()) {
            Reachable a = Reachable.from(small.handles.get(name)), b = Reachable.from(large.handles.get(name));
            String found = VALUES.contains(name) ? b.pathToType(ViewResources.class.getName()).orElse("")
                    : a.growthIn(b, 3, DOM.contains(name) ? DOM_TYPES : new String[0]);
            if (!found.isEmpty()) left.append('\n').append(name).append(": ").append(found);
        }
        assertEquals("", left.toString(), "閉じた取っ手から中身へ届く（" + order + "）");
    }

    /** 場面だけを終えたとき（ビューは開いたまま）も、場面の取っ手から届く物は中身の量に依らない。 */
    @TestFactory
    Stream<DynamicTest> aDisposedSceneKeepsNoContents() {
        return Stream.of("s", "msg", "smg", "gsm").map(order -> DynamicTest.dynamicTest(order, () -> aDisposedSceneKeepsNoContents(order)));
    }

    private static void aDisposedSceneKeepsNoContents(String order) {
        Opened small = new Opened(20).then(order), large = new Opened(60).then(order);
        StringBuilder left = new StringBuilder();
        for (String name : OF_SCENE) {
            Class<?>[] edge = {EngineSurface.class, StandaloneHost.class, EngineView.class, HtmlNode.class, DomWindow.class}; // 開いたままのビューと文書
            String found = Reachable.from(small.handles.get(name), edge).growthIn(Reachable.from(large.handles.get(name), edge), 3, DOM_TYPES);
            if (!found.isEmpty()) left.append('\n').append(name).append(": ").append(found);
        }
        small.view.close();
        large.view.close();
        assertEquals("", left.toString(), "終わった場面の取っ手から中身へ届く（" + order + "）");
    }

    /** 文書を替えたら、ビューは前の文書とその場面を持たない。 */
    @Test
    void aViewForgetsTheDocumentItReplaced() {
        Opened o = new Opened(20);
        Object document = o.handles.get("Document"), scene = o.handles.get("Scene");
        o.then("l");
        for (Object handle : List.of(o.view, o.view.window(), o.view.state(), o.view.input())) {
            Reachable now = Reachable.from(handle);
            assertEquals("", now.pathTo(document).orElse(""));
            assertEquals("", now.pathTo(scene).orElse(""));
        }
        o.view.close();
    }

    /** 替えた文書の要素に触っても、今の文書は変わらない（前は対話の状態を分け合っていて、今の文書のフォーカスが動いた）。 */
    @Test
    void aReplacedDocumentNoLongerTouchesTheView() {
        try (View v = BulixEngine.html("<input id=a>").size(100, 100).manualTime().build()) {
            v.frame(0, true);
            Document old = v.window().getDocument();
            v.load("<input id=b>");
            v.frame(16, true);
            Document now = v.window().getDocument();
            ((HTMLElement) now.getElementById("b")).focus();
            assertSame(old.getBody(), old.getActiveElement(), "前の文書のフォーカスは前の文書のもの");
            ((HTMLElement) old.getElementById("a")).focus();
            assertEquals("b", now.getActiveElement().getId());
            assertEquals("b", v.elements().resolve(v.input().focus().orElseThrow().element()).orElseThrow().getId());
            v.frame(32, false);
            double caret = v.untilNextFrameMs(); // 今の文書の欄のキャレットの点滅
            assertTrue(caret > 0, "" + caret);
            old.getElementById("a").setAttribute("style", "width:9px");
            assertEquals(caret, v.untilNextFrameMs(), "前の文書を変えても、フレームは要らない");
        }
    }

    /** 閉じた後も {@code get} は最後の値を返す。受け手と供給元は残らず、値はもう変わらない。 */
    @Test
    void theStateOfAClosedViewIsReadOnly() {
        List<String> seen = new ArrayList<>();
        View v = BulixEngine.html("<p>{{k}}").size(100, 100).build();
        var watching = v.state().watch("k", seen::add);
        v.state().set("k", "1").setList("l", List.of(Map.of("a", "b")));
        v.close();
        v.state().set("k", "2").setList("l", List.of());
        v.state().forceSync();
        v.state().watch("k", seen::add).close();
        v.state().bind("k", () -> "3").close();
        watching.close();
        assertEquals("1", v.state().get("k"));
        assertEquals(List.of("1"), seen);
    }

    /** static の欄やスレッドが持ち続けていないこと（取っ手を全て持ったまま GC で消える）。 */
    @Test
    void theContentsAreCollectedWhileEveryHandleIsHeld() throws InterruptedException {
        Opened o = new Opened(20);
        EngineSurface surface = (EngineSurface) o.view;
        Map<String, WeakReference<Object>> contents = new LinkedHashMap<>();
        surface.view().post(() -> {
            contents.put("シーン", new WeakReference<>(surface.view().ui().scene().root));
            contents.put("描いた画素", new WeakReference<>(surface.backend().pixmap()));
            contents.put("確定したフレーム", new WeakReference<>(surface.view().committedFrame()));
        });
        o.handles.keySet().removeAll(VALUES);
        o.view.close();
        for (int i = 0; i < 40 && contents.values().stream().anyMatch(r -> r.get() != null); i++) {
            System.gc();
            Thread.sleep(25);
        }
        contents.values().removeIf(r -> r.get() == null);
        assertEquals(Set.of(), contents.keySet());
        assertNotEquals(0, o.handles.size());
        assertTrue(o.view.isClosed());
    }
}
