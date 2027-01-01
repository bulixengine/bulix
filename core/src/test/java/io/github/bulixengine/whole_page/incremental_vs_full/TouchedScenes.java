package io.github.bulixengine.whole_page.incremental_vs_full;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.OfficialExtensions;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.canvas.HTMLCanvasElement;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.html.HTMLDialogElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.html.HTMLMediaElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.observer.IntersectionObserver;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.ResizeObserver;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.spi.element.ElementBehavior;
import io.github.bulixengine.spi.element.HostDrawing;
import io.github.bulixengine.spi.image.SurfaceImage;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 要素を触る場面の一覧（ホバー・フォーカス・選択・Top Layer・捕捉・スクロール・観測者・補間・部品ほか）と、それを動かす 1 つのビュー。
 * {@code RemovedElementsTest} は触ってから外した要素が残らないことを、{@link ChangePathMatrixTest} は触った要素を全ての経路で変えても
 * 画面と状態が食い違わないことを、この同じ一覧で確かめる。場面を足せば両方の点検に入る。
 */
public final class TouchedScenes {
    private TouchedScenes() { }

    public static final String BOX = "<div id=e class=row title=tip style='width:80px;height:20px'><b>text</b> more</div>";
    public static final String SCROLLER = "<div id=e style='height:20px;overflow:auto'><p>1<p>2<p>3<p>4</div>";

    /** 1 つのビューと、その中で触る口。 */
    public static final class Page implements AutoCloseable {
        public final View v;
        public final Document d;
        public final Element host;
        final MutationObserver changes;
        final ResizeObserver sizes;
        final IntersectionObserver sights;
        /** {@link #sizes} と {@link #sights} が最後に知らせた値（まだ無ければ null）。 */
        Double width;
        Boolean visible;
        double t;

        public Page() {
            v = BulixEngine.html("<style>.row:hover{color:red}.fade{transition:opacity 1s}.fade.on{opacity:.2}@keyframes spin{to{transform:rotate(1turn)}}</style>"
                            + "<p id=keep>{{x}} keep</p><div id=host></div>")
                    .size(200, 200).manualTime().extension(OfficialExtensions.scene3d()).extension(ctx -> {
                        ctx.elements().define("x-host").renderer(slot -> HostDrawing.pixels(SurfaceImage.of(20, 20, new int[400]))).register();
                        ctx.elements().define("x-b").behavior(el -> new ElementBehavior() { }).register();
                    }).build();
            frame();
            Window w = v.window();
            d = w.getDocument();
            host = d.getElementById("host");
            changes = w.newMutationObserver((r, o) -> { });
            sizes = w.newResizeObserver((r, o) -> r.forEach(x -> width = x.getContentRect().getWidth()));
            sights = w.newIntersectionObserver((r, o) -> r.forEach(x -> visible = x.isIntersecting()));
        }

        public void frame() { v.frame(t += 60, true); }

        public void move(Element el, double dx) {
            var r = el.getBoundingClientRect();
            v.input().dispatch(HostInput.pointerMove((float) (r.getX() + r.getWidth() / 2 + dx), (float) (r.getY() + r.getHeight() / 2)));
        }

        void button(boolean down) { v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, down)); }

        public void click(Element el) {
            move(el, 0);
            button(true);
            button(false);
        }

        public void type(String s) { v.input().dispatch(HostInput.text(s)); }

        @Override
        public void close() { v.close(); }
    }

    public interface Touch { void on(Page p, HTMLElement e); }

    /** {@code kept} は、編集の取り消しの履歴が要素を持つ場面（外した後に残る数を数えない）。 */
    public record Scene(String html, Touch touch, boolean kept) { }

    public static final Map<String, Scene> SCENES = new LinkedHashMap<>();

    private static void add(String name, String html, Touch touch) { SCENES.put(name, new Scene(html, touch, false)); }

    private static void edited(String name, String html, Touch touch) { SCENES.put(name, new Scene(html, touch, true)); }

    static {
        add("何もしない", BOX, (p, e) -> { });
        add("一意の id", BOX, (p, e) -> e.setId("u" + (long) p.t));
        add("ホバー", BOX, (p, e) -> p.move(e, 0));
        add("クリック", BOX, (p, e) -> p.click(e));
        add("押したまま", BOX, (p, e) -> { p.move(e, 0); p.button(true); });
        add("フォーカス", "<button id=e>go</button>", (p, e) -> e.focus());
        add("文字の選択", BOX, (p, e) -> p.d.getSelection().selectAllChildren(e));
        add("範囲", BOX, (p, e) -> { Range r = p.d.createRange(); r.selectNodeContents(e); });
        add("スクロール", SCROLLER, (p, e) -> e.setScrollTop(7));
        add("滑らかなスクロール", SCROLLER.replace("auto", "auto;scroll-behavior:smooth"), (p, e) -> e.setScrollTop(7));
        add("ホイール", SCROLLER, (p, e) -> { p.move(e, 0); p.v.input().dispatch(HostInput.wheel(0, 3)); });
        add("sticky と fixed", "<div id=e style='height:30px;overflow:auto'><i style='position:sticky;top:0'>s</i><u style='position:fixed;left:3px;top:3px'>f</u><p>1<p>2</div>",
                (p, e) -> e.setScrollTop(4));
        add("transition", "<div id=e class=fade style='width:80px;height:20px'>x</div>", (p, e) -> e.getClassList().add("on"));
        add("animation", "<div id=e style='width:80px;height:20px;animation:spin 1s infinite'>x</div>", (p, e) -> { });
        add("popover", "<div id=e popover>pop</div>", (p, e) -> e.showPopover());
        add("dialog", "<dialog id=e>modal <button>ok</button></dialog>", (p, e) -> ((HTMLDialogElement) e).showModal());
        add("select の一覧", "<select id=e><option>A<option>B</select>", (p, e) -> p.click(e));
        add("ツールチップ", BOX, (p, e) -> { p.move(e, 0); for (int i = 0; i < 12; i++) p.frame(); });
        add("ドラッグ", "<div id=e draggable=true style='width:80px;height:20px'>drag</div>", (p, e) -> {
            p.move(e, 0);
            p.button(true);
            p.move(e, 20);
            p.frame();
            p.button(false);
        });
        add("状態の値", "<div id=e title='{{x}}' style='width:{{w}}px'>v {{x}}</div>", (p, e) -> p.v.state().set("x", "" + p.t).set("w", "" + (20 + p.t % 50)));
        add("画像", "<img id=e width=20 height=20 src='data:image/svg+xml,<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"9\" height=\"9\"><rect width=\"9\" height=\"9\"/></svg>'>", (p, e) -> { });
        add("canvas", "<canvas id=e width=20 height=20></canvas>", (p, e) -> ((HTMLCanvasElement) e).getContext("2d"));
        add("svg", "<div id=e><svg width=20 height=20><circle r=5 cx=9 cy=9 /></svg></div>", (p, e) -> { });
        add("切り抜きの参照", "<div id=e style='width:20px;height:20px;clip-path:url(#cut)'><svg width=0 height=0><clipPath id=cut><rect width=9 height=9 /></clipPath></svg></div>", (p, e) -> { });
        add("style 要素", "<div id=e><style>.zz{color:red}</style></div>", (p, e) -> { });
        add("ホストの描く要素", "<x-host id=e style='width:20px;height:20px'></x-host>", (p, e) -> { });
        add("振る舞い", "<x-b id=e>b</x-b>", (p, e) -> { });
        add("リスナー", BOX, (p, e) -> { e.addEventListener("click", x -> e.getId()); p.click(e); });
        add("MutationObserver", BOX, (p, e) -> { p.changes.observe(e, MutationObserverInit.builder().attributes(true).subtree(true).build()); e.setAttribute("title", "x" + p.t); });
        add("ResizeObserver", BOX, (p, e) -> p.sizes.observe(e));
        add("IntersectionObserver", BOX, (p, e) -> p.sights.observe(e));
        add("要素を握る観測者", BOX, (p, e) -> {
            p.v.window().newMutationObserver((r, o) -> e.getId()).observe(e, MutationObserverInit.builder().childList(true).build());
            p.v.window().newResizeObserver((r, o) -> e.getId()).observe(e);
            p.v.window().newIntersectionObserver((r, o) -> e.getId()).observe(e);
        });
        add("details", "<details id=e open><summary>s</summary>body</details>", (p, e) -> p.click(e.getFirstElementChild()));
        add("checkbox", "<label id=e><input type=checkbox name=c> c</label>", (p, e) -> p.click(e.getFirstElementChild()));
        add("radio", "<form id=e><input type=radio name=r value=1><input type=radio name=r value=2></form>", (p, e) -> p.click(e.getFirstElementChild()));
        add("range", "<input id=e type=range min=0 max=9>", (p, e) -> p.click(e));
        add("viewport-3d", "<viewport-3d id=e style='width:30px;height:20px'></viewport-3d>", (p, e) -> { });
        add("ポインタの捕捉", "<button id=e>p</button>", (p, e) -> { p.click(e); e.requestPointerLock(); });
        add("算出スタイル", BOX, (p, e) -> p.v.window().getComputedStyle(e).getPropertyValue("color"));
        add("当たり判定", BOX, (p, e) -> p.v.frames().drawn().ifPresent(f -> f.hitTest(20, 60)));
        add("フォームの持ち主", "<form id=e><input name=a value=1><button>b</button></form><input name=c form=e value=2>", (p, e) -> p.click(e.getFirstElementChild()));
        add("無効の組", "<fieldset id=e disabled><legend><input name=a></legend><input name=b></fieldset>", (p, e) -> p.click(e.getLastElementChild()));
        add("動画", "<video id=e style='width:20px;height:10px'></video>", (p, e) -> {
            HTMLMediaElement m = (HTMLMediaElement) e;
            m.pause();
            m.setCurrentTime(2);
            m.setPlaybackRate(2);
            m.play();
        });
        edited("欄へ打つ", "<input id=e value=abc>", (p, e) -> { p.click(e); p.type("x"); });
        edited("欄を全部選ぶ", "<textarea id=e>abc def</textarea>", (p, e) -> { e.focus(); p.type("x"); ((HTMLTextAreaElement) e).select(); });
        edited("変換の途中", "<input id=e value=abc>", (p, e) -> {
            e.focus();
            p.v.input().dispatch(HostInput.compositionStart());
            p.v.input().dispatch(HostInput.compositionUpdate("ka", 2));
        });
        edited("contenteditable へ打って取り消す", "<div id=e contenteditable style='width:80px'>text <b>bold</b></div>", (p, e) -> {
            p.click(e);
            p.type("x");
            p.v.input().dispatch(HostInput.keyDown("z", "KeyZ", KeyMods.CONTROL));
            p.type("y");
        });
    }
}
