package io.github.bulixengine.core.l5_host.view_surface.standalone_view;

import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;

import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.demo.window.WindowChromeApp;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 見本の自前の枠（{@link WindowChromeApp}。計画書 §3.8 BX-259 ②）を試験の窓の系で動かす: Web の標準だけの頁に Java で注入した処理で、頁の
 * 閉じる・最小化・最大化のボタンが窓を操作し、窓の状態で最大化のボタンの絵と題の棒の色が替わり、設定のモーダルが開き、最大化のボタンを
 * OS へ示す。
 */
class WindowChromeAppTest {
    private final Clock.Manual clock = new Clock.Manual();
    private final FakeWindowSystem system = new FakeWindowSystem(clock);

    private static double[] center(StandaloneHost view, String id) {
        DOMRect r = view.document().getElementById(id).getBoundingClientRect();
        return new double[] {r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2};
    }

    private void click(WindowApp app, FakeWindowSystem.FakeWindow w, double[] at) {
        w.click(at[0], at[1]);
        app.step(); // 入力（論理のスレッドは呼び手。ボタンの処理が求めを出す）
        app.step(); // 窓のスレッドが求めを行う
        app.step(); // 結果の状態の知らせを配る
    }

    @Test
    void thePageDrawnFrameOperatesTheWindowThroughTheInjectedJava() throws Exception {
        String html = Files.readString(Path.of(WindowChromeApp.PAGE));
        assertFalse(html.contains("data-"), "頁に独自の印を足さない（窓の操作は Java から注入する）");
        try (WindowApp app = new WindowApp(system, clock)) {
            StandaloneHost view = new StandaloneHost(html, 640, 420);
            app.open(WindowSpec.of("chrome", 640, 420).visible(false).decorated(false), view, null);
            WindowChromeApp.wire(view);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            Element root = view.document().getDocumentElement();

            double[] max = center(view, "maximize");
            assertEquals(WindowEvents.Region.MAXIMIZE_BUTTON, w.regionAt(max[0], max[1]), "最大化のボタンを OS へ示す（スナップの配置）");
            assertEquals(WindowEvents.Region.CAPTION, w.regionAt(40, 18), "題の棒");
            double[] settings = center(view, "settings");
            assertEquals(WindowEvents.Region.CLIENT, w.regionAt(settings[0], settings[1]), "他のボタンは頁の中");

            click(app, w, max);
            assertEquals(List.of(PlatformWindow.Command.MAXIMIZE), w.performed);
            assertTrue(root.getClassList().contains("maximized"), "最大化している間は元に戻すの絵");
            assertEquals("元に戻す", view.document().getElementById("maximize").getAttribute("title"));
            click(app, w, max);
            assertEquals(PlatformWindow.Command.RESTORE, w.performed.get(1));
            assertFalse(root.getClassList().contains("maximized"));

            w.osFocus(true);
            app.step();
            assertFalse(root.getClassList().contains("inactive"));
            w.osFocus(false);
            app.step();
            assertTrue(root.getClassList().contains("inactive"), "背面の窓は題の棒の色を変える");

            click(app, w, settings);
            HtmlElement dialog = (HtmlElement) view.document().getElementById("settings-dialog");
            assertTrue(dialog.isModalOpen(), "設定のモーダルを開く");
            click(app, w, center(view, "settings-close"));
            assertFalse(dialog.isModalOpen());

            click(app, w, center(view, "minimize"));
            assertEquals(PlatformWindow.Command.MINIMIZE, w.performed.get(2));
            click(app, w, center(view, "close"));
            assertEquals(PlatformWindow.Command.CLOSE, w.performed.get(3));
            assertTrue(app.windows().isEmpty(), "閉じるのボタンで窓を閉じる");
        }
    }
}
