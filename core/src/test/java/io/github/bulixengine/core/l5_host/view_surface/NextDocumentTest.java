package io.github.bulixengine.core.l5_host.view_surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.spi.element.HostDrawing;
import io.github.bulixengine.spi.image.SurfaceImage;
import io.github.bulixengine.api.scene3d.Scene;
import io.github.bulixengine.api.scene3d.Scene3D;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.OfficialExtensions;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewExtensions;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.KeyCodes;
import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.api.dom.Window;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;

/**
 * 文書を替えたときに続く物と作り直す物（BX-382）: 文書に属する途中経過（開いた一覧・ドラッグ・ツールチップ・最大化のボタン・タイマー・描き手の状態）は
 * 前の文書と一緒に消え、ビューとホストに属する物（ポインタの位置と押しているボタン・差し込んだ口・番号の出所）は続く。閉じたビューは、ホストが差し込んだ
 * 口をもう呼ばない。
 */
class NextDocumentTest {
    private static final String PAGE = "<body style='margin:0'>"
            + "<select id=s style='position:absolute;left:10px;top:10px;width:120px;height:24px'><option>A</option><option>B</option></select>"
            + "<div id=d draggable=true style='position:absolute;left:10px;top:60px;width:80px;height:40px'>drag me</div>"
            + "<a id=a href='next.html' style='position:absolute;left:10px;top:120px;width:80px;height:20px;display:block'>away</a>";

    @Test
    void whatTheUserWasDoingEndsWithTheDocument() {
        try (StandaloneHost v = new StandaloneHost(PAGE, 320, 240, FontResolver.FALLBACK)) {
            assertTrue(v.input().select().open(v.root().getElementById("s")));
            v.load(PAGE);
            assertFalse(v.input().select().isOpen(), "開いた一覧は、前の文書の要素のもの");

            v.mouseMove(20, 70);
            v.mouseButton(true, 0);
            v.mouseMove(60, 90);
            assertTrue(v.router().drag().snapshot().active(), "ドラッグの途中");
            v.windowControls().setMaximizeButton((io.github.bulixengine.api.dom.Element) v.root().getElementById("d"));
            v.load(PAGE);
            assertFalse(v.router().drag().snapshot().active());
            assertNull(v.router().heldNode());
            assertNull(v.windowControls().maximizeButton());
            v.mouseMove(30, 80);
            assertFalse(v.router().drag().snapshot().active(), "前の文書で始めた押下は、新しい文書のドラッグにならない");
        }
    }

    @Test
    void whatTheHostPluggedInAndThePointerStay() {
        Clipboard clipboard = Clipboard.inMemory();
        IntFunction<String> names = code -> "k" + code;
        List<String> navigated = new ArrayList<>();
        Clock.Manual time = new Clock.Manual();
        try (StandaloneHost v = new StandaloneHost(PAGE, 320, 240, FontResolver.FALLBACK)) {
            v.clock(time);
            v.setClipboard(clipboard);
            v.device().keyNames(names);
            v.device().wheelStep(12);
            v.onNavigate(navigated::add);
            v.mouseMove(20, 130);
            v.mouseButton(true, 0);
            v.load(PAGE);
            assertSame(names, v.device().keyNames());
            assertEquals(12, v.device().wheelStep());
            assertEquals(20, v.router().pointerX(), "ポインタは動いていない");
            assertEquals(130, v.router().pointerY());

            List<Integer> buttons = new ArrayList<>();
            HtmlNode a = v.root().getElementById("a");
            a.addEventListener("mousemove", e -> buttons.add((int) ((MouseEvent) e).getButtons()));
            v.mouseMove(21, 130);
            v.mouseButton(false, 0);
            time.advanceMillis(100); // 同じ要素の上の移動は、間隔をおいて知らせる
            v.mouseMove(22, 130);
            assertEquals(List.of(1, 0), buttons, "指は文書が替わっても離れない");
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            assertEquals(List.of("next.html"), navigated);

            clipboard.set("held");
            v.load("<!DOCTYPE html><input id=i>");
            HtmlElement field = (HtmlElement) v.root().getElementById("i");
            field.focus();
            v.keyDown(KeyCodes.V, KeyCodes.MOD_CONTROL);
            assertEquals("held", TextControls.value(field));
        }
    }

    /** 番号の出所はビューに 1 つ: 前の文書のタイマーの番号で、新しい文書のタイマーは消えない。3D の世界の番号も重ならない。 */
    @Test
    void numbersAreNotReusedByTheNextDocument() {
        try (View v = BulixEngine.html("<p>a").size(100, 100).manualTime().build()) {
            Window old = v.window();
            List<String> ran = new ArrayList<>();
            int first = old.setTimeout(() -> ran.add("old"), 10);
            long world = ((EngineSurface) v).view().scene3d().createWorld().worldId();
            v.load("<p>b");
            int second = v.window().setTimeout(() -> ran.add("new"), 10);
            assertNotEquals(first, second);
            assertNotEquals(world, ((EngineSurface) v).view().scene3d().createWorld().worldId());
            v.window().clearTimeout(first);
            assertThrows(IllegalStateException.class, () -> old.clearTimeout(second), "終わった Window は、ビューのタイマーに触れない");
            v.frame(0, true);
            v.frame(20, true);
            assertEquals(List.of("new"), ran, "前の文書のタイマーは動かず、新しい文書のタイマーは消えない");
        }
    }

    /** 描き手の状態は要素の持ち物: 前の文書の画素は残らず、次の文書の要素は（番号が同じでも）新しい版で描く。閉じたら 1 枚も残らない。 */
    @Test
    void whatARendererDrewBelongsToItsElement() throws InterruptedException {
        List<Long> versions = new ArrayList<>();
        List<WeakReference<SurfaceImage>> drawn = new ArrayList<>();
        String html = "<x-host id=h style='width:20px;height:20px'></x-host><p id=p>text";
        try (View v = BulixEngine.html(html).size(100, 100).manualTime().extension(ctx -> ctx.elements().define("x-host").renderer(slot -> {
            if (!versions.isEmpty() && versions.getLast() == slot.version()) return drawn.isEmpty() ? null : image(drawn.getLast().get());
            versions.add(slot.version());
            SurfaceImage made = SurfaceImage.of(20, 20, new int[400]);
            drawn.add(new WeakReference<>(made));
            return image(made);
        }).register()).build()) {
            v.frame(0, true);
            v.frame(16, true);
            assertEquals(1, versions.size(), "変わらない間は同じ版");
            v.load(html);
            v.frame(32, true);
            assertEquals(2, versions.size(), "次の文書の要素は、前の文書の同じ番号の要素の画を使わない");
            assertTrue(versions.get(1) > versions.get(0), versions.toString());
            assertCollected(drawn.subList(0, 1));
            v.close();
            assertCollected(drawn);
        }
    }

    private static HostDrawing image(SurfaceImage of) {
        return HostDrawing.pixels(of);
    }

    private static void assertCollected(List<WeakReference<SurfaceImage>> all) throws InterruptedException {
        for (int i = 0; i < 40 && all.stream().anyMatch(r -> r.get() != null); i++) {
            System.gc();
            Thread.sleep(25);
        }
        assertTrue(all.stream().allMatch(r -> r.get() == null), "終わった文書の画素が残った");
    }

    /** 閉じたビューは拡張とその値を持たず、3D の場面も作れない。利用者のコードの例外は、もうホストの受け口へ渡さない（ログへ書く）。 */
    @Test
    void aClosedViewNoLongerCallsTheHost() {
        List<Object> reports = new ArrayList<>(), navigated = new ArrayList<>();
        View v = BulixEngine.html("<a id=a href='next.html' style='display:block;width:80px;height:20px'>x</a>").size(100, 100).manualTime()
                .extension(OfficialExtensions.scene3d()).onError(reports::add).build();
        v.onNavigate(navigated::add);
        v.frame(0, true);
        ViewExtensions extensions = v.extensions();
        Scene3D api = extensions.require(Scene3D.class);
        Scene scene = api.createScene();
        var a = v.window().getDocument().getElementById("a");
        a.addEventListener("click", e -> { throw new IllegalStateException("試験"); });
        v.close();

        assertEquals(Optional.empty(), extensions.find(Scene3D.class));
        assertEquals(List.of(), extensions.installed());
        assertTrue(assertThrows(IllegalStateException.class, () -> extensions.require(Scene3D.class)).getMessage().contains("閉じた"));
        assertTrue(assertThrows(IllegalStateException.class, api::createScene).getMessage().contains("閉じた"));
        assertTrue(scene.isDisposed());
        ((io.github.bulixengine.api.html.HTMLElement) a).click();
        v.input().dispatch(HostInput.pointerMove(5, 5));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
        v.onNavigate(navigated::add);
        assertEquals(List.of(), reports);
        assertEquals(List.of(), navigated);
    }
}
