package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.platform.window.WindowSpec;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 窓のポインタの形・ドラッグ領域・IME（計画書 §3.8 BX-259 ②）を、OS の窓なしで確かめる: 試験の窓の系 {@link FakeWindowSystem} と
 * {@link Clock.Manual} で、CSS の {@code cursor} が窓の形に、{@code app-region} が OS の当たり判定の答えに、IME の出来事が欄の値に、
 * フォーカス中の欄のキャレットが IME の候補の位置になることを見る。形とドラッグ領域は描いた（確定した）フレームから答える。
 */
class WindowChromeTest {
    private final Clock.Manual clock = new Clock.Manual();
    private final FakeWindowSystem system = new FakeWindowSystem(clock);

    private static WindowSpec spec(int w, int h) {
        return WindowSpec.of("test", w, h).visible(false);
    }

    private static final String CURSORS = "<html><head><style>#hov:hover{cursor:move}</style></head>"
            + "<body style='margin:0;background:#fff'>"
            + "<div style='position:absolute;left:0;top:0;width:40px;height:20px;cursor:pointer'></div>" // 透明でも当てる
            + "<p style='position:absolute;left:0;top:30px;margin:0;font-size:16px'>hello</p>"
            + "<input type='text' style='position:absolute;left:0;top:60px;width:100px;height:20px'>"
            + "<div style='position:absolute;left:0;top:90px;width:40px;height:20px;cursor:url(\"a,b.cur\") 2 2, crosshair'></div>"
            + "<div id='hov' style='position:absolute;left:60px;top:0;width:40px;height:20px;background:#0f0'></div>"
            + "<div style='position:absolute;left:120px;top:0;width:40px;height:40px;cursor:ew-resize'>"
            + "<span style='display:block;width:20px;height:20px'></span></div>"
            + "</body></html>";

    @Test
    void theCursorFollowsTheCssUnderThePointer() {
        try (WindowApp app = new WindowApp(system, clock)) {
            app.open(spec(200, 140), new StandaloneHost(CURSORS, 200, 140), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            assertNull(w.cursor(), "ポインタが窓に入るまで形を渡さない");
            w.move(10, 10);
            system.pollEvents();
            assertEquals(CursorShape.POINTER, w.cursor(), "透明な箱の cursor: pointer");
            w.move(4, 38);
            system.pollEvents();
            assertEquals(CursorShape.TEXT, w.cursor(), "auto は選べる文字の上で I の形");
            w.move(10, 70);
            system.pollEvents();
            assertEquals(CursorShape.TEXT, w.cursor(), "auto は文字を打てる欄の上で I の形");
            w.move(10, 100);
            system.pollEvents();
            assertEquals(CursorShape.CROSSHAIR, w.cursor(), "画像のカーソルは読まず、後ろの予備のキーワード");
            w.move(130, 10);
            system.pollEvents();
            assertEquals(CursorShape.EW_RESIZE, w.cursor(), "cursor は継承する（子の箱の上でも親の形）");
            w.move(180, 120);
            system.pollEvents();
            assertEquals(CursorShape.DEFAULT, w.cursor(), "何も無い所は矢印");

            int calls = w.cursorCalls();
            w.move(181, 121);
            system.pollEvents();
            assertEquals(calls, w.cursorCalls(), "形が変わらなければ窓へ渡さない");

            w.move(70, 10);
            system.pollEvents();
            assertEquals(CursorShape.DEFAULT, w.cursor(), "描いたフレームにはまだ :hover が無い");
            app.step();
            assertEquals(CursorShape.MOVE, w.cursor(), ":hover で変わった形は、それを描いたフレームで窓へ渡す");

            w.leave();
            w.move(10, 10);
            system.pollEvents();
            assertEquals(CursorShape.POINTER, w.cursor(), "窓へ戻ったら形を渡し直す");
        }
    }

    @Test
    void theCursorIsFoundInCssPxOnAHighDpiScreen() {
        try (WindowApp app = new WindowApp(system, clock)) {
            app.open(spec(200, 140), new StandaloneHost(CURSORS, 200, 140), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            w.moveToScreen(2f);
            system.pollEvents();
            w.move(20, 20); // 画素 (20, 20) = CSS px (10, 10)
            system.pollEvents();
            assertEquals(CursorShape.POINTER, w.cursor());
            w.move(260, 20); // CSS px (130, 10)
            system.pollEvents();
            assertEquals(CursorShape.EW_RESIZE, w.cursor());
        }
    }

    private static final String TITLE_BAR = "<html><body style='margin:0;background:#fff'>"
            + "<header id='bar' style='position:absolute;left:0;top:0;width:200px;height:30px;app-region:drag'>"
            + "<span style='display:inline-block;width:50px;height:30px'>title</span>"
            + "<button style='position:absolute;left:150px;top:0;width:40px;height:30px;app-region:no-drag'>x</button>"
            + "</header>"
            + "<div style='position:absolute;left:0;top:40px;width:200px;height:30px;-webkit-app-region:drag'></div>"
            + "</body></html>";

    @Test
    void dragRegionsAnswerFromTheDrawnFrame() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = app.open(spec(200, 120), new StandaloneHost(TITLE_BAR, 200, 120), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            assertFalse(w.dragAt(100, 10), "描いたフレームが無い間は頁の中");
            app.step();
            assertTrue(w.dragAt(100, 10), "app-region: drag の箱は題の棒");
            assertTrue(w.dragAt(10, 10), "その中の値の無い箱も題の棒（決めるのは値を持つ最も手前の箱）");
            assertFalse(w.dragAt(160, 10), "その中の no-drag の箱は頁の入力を受ける");
            assertTrue(w.dragAt(10, 50), "-webkit-app-region は app-region の別名");
            assertFalse(w.dragAt(10, 100), "値の無い所は頁の中");

            win.view().post(() -> win.view().root().getNodeById("bar").setAttribute("style",
                    "position:absolute;left:0;top:0;width:200px;height:30px"));
            assertTrue(w.dragAt(100, 10), "変えた頁は描くまで答えに出ない（描いた絵と当たり判定がずれない）");
            app.step();
            assertFalse(w.dragAt(100, 10), "描いたら新しい頁で答える");

            w.moveToScreen(2f);
            system.pollEvents();
            assertTrue(w.dragAt(20, 100), "窓の画素を倍率で割って CSS px で答える（画素 (20, 100) = CSS px (10, 50)）");
            assertFalse(w.dragAt(20, 20));
        }
    }

    private static final String FIELD = "<html><body style='margin:0;background:#fff'>"
            + "<input id='field' type='text' style='position:absolute;left:20px;top:50px;width:120px;height:20px'>"
            + "</body></html>";

    @Test
    void imeCompositionReachesTheFocusedFieldAndTheCandidatesFollowTheCaret() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = app.open(spec(200, 120), new StandaloneHost(FIELD, 200, 120), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            assertNull(w.caret(), "打てる欄が無い間は IME を切る");

            w.click(30, 60);
            app.step();
            assertNotNull(w.caret(), "欄にフォーカスが移ったらキャレットを渡す");
            float[] at1 = w.caret().clone();
            assertTrue(at1[0] >= 20 && at1[0] < 40 && at1[1] >= 50 && at1[1] < 70, "キャレットは欄の中: " + java.util.Arrays.toString(at1));

            w.compose("にほ", 2);
            app.step();
            assertNull(win.view().root().getNodeById("field").getAttribute("value"), "未確定の文字列は値に入らない");
            w.commit("日本");
            app.step();
            assertEquals("日本", win.view().root().getNodeById("field").getAttribute("value"), "確定した文字列が欄に入る");
            assertTrue(w.caret()[0] > at1[0], "確定した文字の分だけキャレットが進む");

            w.compose("abc", 3);
            w.commit("");
            app.step();
            assertEquals("日本", win.view().root().getNodeById("field").getAttribute("value"), "取り消しは何も入れない");

            float[] before = w.caret().clone();
            w.moveToScreen(2f);
            system.pollEvents();
            app.step();
            assertEquals(before[0] * 2, w.caret()[0], 0.01f, "キャレットは窓の画素（倍率を掛ける）");
            assertEquals(before[1] * 2, w.caret()[1], 0.01f);

            w.click(380, 200); // 欄の外（CSS px (190, 100)）
            app.step();
            assertNull(w.caret(), "欄からフォーカスが外れたら IME を切る");
        }
    }

    /** 変換の途中で頁がフォーカスを移したら、窓は IME を 1 度切って残った変換を終わらせ、次の欄のために付け直す（BX-392。不具合 22）。 */
    @Test
    void aStrandedCompositionTurnsTheImeOffOnce() {
        String two = "<html><body style=\"margin:0\"><input id=\"a\"><input id=\"b\"></body></html>";
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = app.open(spec(400, 120), new StandaloneHost(two, 400, 120), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            win.view().post(() -> ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) win.view().root().getNodeById("a")).focus());
            app.step();
            assertNotNull(w.caret());
            w.compose("ka", 2);
            app.step();
            assertNotNull(w.caret(), "続いている変換は切らない");

            win.view().post(() -> ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) win.view().root().getNodeById("b")).focus());
            app.step();
            assertNull(w.caret(), "受ける欄の無い変換は、IME を切って終わらせる");
            w.commit(""); // 切られた IME の終わりの知らせ
            app.step();
            assertNotNull(w.caret(), "終わったら、次の欄のために付け直す");
            w.compose("ni", 2);
            w.commit("NI");
            app.step();
            assertEquals("ka", win.view().root().getNodeById("a").getAttribute("value"));
            assertEquals("NI", win.view().root().getNodeById("b").getAttribute("value"));
        }
    }

    /** 編集する所の無い時に始まった変換は、後で欄へフォーカスが移っても入らない。窓は IME を 1 度切って終わらせ、その欄のために付け直す（BX-394。不具合 25）。 */
    @Test
    void aCompositionStartedOnAButtonNeverReachesTheNextField() {
        String page = "<html><body style=\"margin:0\"><button id=\"a\">x</button><input id=\"b\" value=\"DRAFT\"></body></html>";
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = app.open(spec(400, 120), new StandaloneHost(page, 400, 120), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            win.view().post(() -> ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) win.view().root().getNodeById("a")).focus());
            app.step();
            w.compose("ka", 2);
            app.step();
            assertNull(w.caret(), "ボタンに IME は要らない");

            win.view().post(() -> ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) win.view().root().getNodeById("b")).focus());
            app.step();
            assertNull(w.caret(), "ボタンで始めた変換が続く間は、欄のために IME を付けない");
            w.commit("KA");
            app.step();
            assertEquals("DRAFT", win.view().root().getNodeById("b").getAttribute("value"));
            assertNotNull(w.caret(), "終わったら、欄のために付ける");
            w.compose("ni", 2);
            w.commit("NI");
            app.step();
            assertTrue(win.view().root().getNodeById("b").getAttribute("value").contains("NI"));
        }
    }

    @Test
    void cursorValuesParseTheFallbackKeyword() {
        assertEquals(CursorShape.POINTER, Cursors.parse("url(a,b.cur) 1 2, pointer"));
        assertEquals(CursorShape.TEXT, Cursors.parse("url('x,y.png'), url(\"z\"), text"));
        assertEquals(CursorShape.EW_RESIZE, Cursors.parse("e-resize"));
        assertEquals(CursorShape.NWSE_RESIZE, Cursors.parse("SE-RESIZE"));
        assertEquals(CursorShape.NONE, Cursors.parse("none"));
        assertNull(Cursors.parse("auto"), "auto は箱で決める");
        assertNull(Cursors.parse("bogus"));
        assertNull(Cursors.parse(null));
    }
}
