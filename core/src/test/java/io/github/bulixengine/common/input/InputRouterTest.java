package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.OverlayOps;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M4-4b: 窓の入力の振り分け（{@link InputRouter}。{@link UiInput#router()}）が、ホストなしで 1 画面の核 {@link EngineView} と入力の部品だけで
 * 動くこと。以前は {@code StandaloneView} が押下を一覧・編集・フォーカスへ配り、キーの既定動作・ホイールの減速・アンカーへの移動を持っていた。
 * 窓のホスト（{@code StandaloneHost}）は座標を渡すだけなので、ここで確かめた振り分けがそのままホストの振る舞いになる。
 */
class InputRouterTest {
    private static final String HTML = "<html><body style='margin:0'>"
            + "<input id='t' style='position:absolute;left:10px;top:10px;width:120px;height:24px'>"
            + "<button id='b' style='position:absolute;left:10px;top:50px;width:80px;height:24px'>go</button>"
            + "<a id='near' href='#target' style='position:absolute;left:10px;top:90px;width:80px;height:20px;display:block'>jump</a>"
            + "<a id='far' href='next.html' style='position:absolute;left:10px;top:120px;width:80px;height:20px;display:block'>away</a>"
            + "<select id='s' style='position:absolute;left:10px;top:160px;width:120px;height:24px'>"
            + "<option value='a'>A</option><option value='b'>B</option></select>"
            + "<div id='box' style='position:absolute;left:150px;top:10px;width:150px;height:100px;overflow:auto'>"
            + "<div style='height:600px'></div><p id='target' style='margin:0;height:20px'>here</p><div style='height:600px'></div></div>"
            + "</body></html>";

    private static EngineView view() {
        EngineView v = new EngineView("input-router");
        v.loadLocalHtml(HTML, 320, 240);
        return v;
    }

    private static void click(InputRouter r, double x, double y) {
        r.mouseMove(x, y);
        r.mouseButton(true, 0);
        r.mouseButton(false, 0);
    }

    @Test
    void routesPressesAndKeysToTheEditFocusAndClickWithoutAHost() {
        try (EngineView v = view()) {
            InputRouter r = new InputRouter(v, new UiInput(v));
            HtmlNode button = v.findNode("b");
            List<String> clicks = new ArrayList<>();
            button.addEventListener("click", e -> clicks.add("click"));

            click(r, 20, 20);
            assertEquals("t", v.interactionState().focusedNode().key(), "押したテキスト欄へフォーカスが移る");
            assertTrue(r.takeRedraw(), "キャレットを置いたので描き直す");
            assertFalse(r.takeRedraw(), "一度読んだら下りる");
            assertTrue(r.charTyped('h'));
            assertTrue(r.charTyped('i'));
            assertEquals("hi", v.findNode("t").getAttribute("value"), "文字はフォーカス中の欄の編集（TextEditController）へ届く");
            assertNotNull(r.imeCursorRect(), "テキスト欄ならキャレットの矩形がある");

            r.keyDown(KeyCodes.TAB, 0);
            assertEquals("b", v.interactionState().focusedNode().key(), "Tab で次のフォーカスへ");
            assertNull(r.imeCursorRect());
            r.keyDown(KeyCodes.ENTER, 0);
            assertEquals(List.of("click"), clicks, "ボタンの Enter は click");
            r.keyDown(KeyCodes.SPACE, 0);
            assertEquals(List.of("click", "click"), clicks, "ボタンの Space も click");
        }
    }

    @Test
    void selectListSwallowsTheReleaseAndClosesWhenTheDocumentIsReplaced() {
        try (EngineView v = view()) {
            UiInput input = new UiInput(v);
            InputRouter r = new InputRouter(v, input);
            click(r, 20, 170);
            assertTrue(input.select().isOpen(), "select を押すと一覧が開く");
            OverlayOps out = new OverlayOps();
            r.overlay(out, 320, 240);
            assertNotEquals(0, out.build().count(), "開いた一覧を重ね描きに足す");

            List<String> clicks = new ArrayList<>();
            v.findNode("b").addEventListener("click", e -> clicks.add("click"));
            r.mouseMove(300, 230);
            r.mouseButton(true, 0); // 一覧の外の押下は閉じて、文書へも渡る
            assertFalse(input.select().isOpen());
            r.mouseButton(false, 0);

            click(r, 20, 170);
            assertTrue(input.select().isOpen());
            r.mouseMove(20, 170);
            r.mouseButton(true, 2); // 中ボタンは一覧を閉じるだけ。その解放は文書へ渡さない
            assertFalse(input.select().isOpen());
            r.mouseButton(false, 2);

            click(r, 20, 170);
            assertTrue(input.select().isOpen());
            r.documentReplaced();
            assertFalse(input.select().isOpen(), "文書を差し替えたら一覧を閉じる");
            assertTrue(r.takeRedraw());
            assertEquals(List.of(), clicks);
        }
    }

    @Test
    void wheelGlidesTheBoxUnderThePointerFromThePreviousTargetUnlessPrevented() {
        try (EngineView v = view()) {
            InputRouter r = new InputRouter(v, new UiInput(v));
            HtmlNode box = v.findNode("box");
            r.mouseMove(200, 50);
            assertTrue(r.scroll(0, -1));
            assertEquals(40f, v.smoothScrolls().target(box)[1], 0f, "1 目盛り 40 px の目標を置く（すぐには動かさない）");
            assertEquals(0f, v.scrollState().getScrollY(box), 0f);
            assertTrue(r.scroll(0, -1));
            assertEquals(80f, v.smoothScrolls().target(box)[1], 0f, "続けて回すと前の目標から積む");

            box.addEventListener("wheel", e -> e.preventDefault());
            assertTrue(r.scroll(0, -1), "止めた wheel も使ったことにする");
            assertEquals(80f, v.smoothScrolls().target(box)[1], 0f, "止められたら動かさない");

            r.mouseMove(5, 230);
            assertFalse(r.scroll(0, -1), "スクロールする箱の外では動かさない");
        }
    }

    @Test
    void linksScrollInsideThePageOrGoToTheHost() {
        try (EngineView v = view()) {
            InputRouter r = new InputRouter(v, new UiInput(v));
            List<String> navigated = new ArrayList<>();
            r.onNavigate(navigated::add);
            HtmlNode box = v.findNode("box");

            click(r, 20, 95);
            float[] target = v.smoothScrolls().target(box);
            assertNotNull(target, "#id のリンクは、それを囲むスクロールする箱を寄せる");
            assertEquals(600f, target[1], 1f);
            assertEquals(List.of(), navigated, "#id はホストへ渡さない");

            click(r, 20, 125);
            assertEquals(List.of("next.html"), navigated, "ほかの href はホストのナビゲーションへ");
            assertFalse(r.scrollToAnchor("missing"));
        }
    }

    @Test
    void f12TogglesTheInspectorWhichFollowsThePointer() {
        try (EngineView v = view()) {
            InputRouter r = new InputRouter(v, new UiInput(v));
            r.mouseMove(20, 55);
            assertNull(r.inspected());
            r.keyDown(KeyCodes.F12, 0);
            assertTrue(r.inspectorEnabled());
            assertTrue(r.takeRedraw());
            assertNotNull(r.inspected(), "ポインタの下の要素を見る");
            r.mouseMove(21, 55);
            assertTrue(r.takeRedraw(), "開いている間はポインタの移動で描き直す");
            OverlayOps out = new OverlayOps();
            r.overlay(out, 320, 240);
            assertNotEquals(0, out.build().count());
            r.mouseLeave();
            assertNull(r.inspected(), "窓の外ではポインタの下が無い");
            assertEquals(-1, r.pointerX());
            r.keyDown(KeyCodes.F12, 0);
            assertFalse(r.inspectorEnabled());
        }
    }
}
