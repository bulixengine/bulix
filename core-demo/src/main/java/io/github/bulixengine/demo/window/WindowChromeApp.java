package io.github.bulixengine.demo.window;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.WindowControls;
import io.github.bulixengine.spi.window.WindowState;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.demo.DemoLaunch;


/**
 * 枠なしの窓で頁が自前の枠を描く見本（計画書 §3.8 BX-259 ②）。題の棒・閉じる・最小化・最大化のボタン・設定のモーダルは Web の標準の HTML と CSS
 * だけで書き、ボタンが窓を操作する処理と窓の状態での絵の切り替えは Java から窓の操作の口（{@link WindowControls}）で注入する。最大化のボタンを
 * OS へ示すので、Windows 11 ではその上でスナップの配置が出る。
 * <pre>
 * ./gradlew :core-desktop:runWindowChrome                                   窓で表示（枠なし・大きさを変えられる）
 * ./gradlew :core-desktop:runWindowChrome --args="--png out.png"            窓なしで PNG（窓の操作は何もしない）
 * </pre>
 */
public final class WindowChromeApp {
    private WindowChromeApp() {}

    public static final String PAGE = "core-demo/src/main/resources/window/window-chrome.html";

    public static void main(String[] args) throws Exception {
        DemoLaunch.open(PAGE, 640, 420, args, WindowChromeApp::wire, "--frameless");
    }

    /** 頁のボタンに窓の操作を付け、窓の状態で {@code <html>} の class を付け替える（論理のスレッドで呼ばれる）。 */
    public static void wire(StandaloneHost view) {
        WindowControls window = view.windowControls();
        Document doc = view.document();
        Element root = doc.getDocumentElement();
        Element maximize = doc.getElementById("maximize");
        Element state = doc.getElementById("state");
        HtmlElement dialog = (HtmlElement) doc.getElementById("settings-dialog");

        doc.getElementById("minimize").addEventListener("click", e -> window.minimize());
        maximize.addEventListener("click", e -> {
            if (window.state().displayState() == WindowState.DisplayState.MAXIMIZED) window.restore();
            else window.maximize();
        });
        doc.getElementById("close").addEventListener("click", e -> window.close());
        doc.getElementById("settings").addEventListener("click", e -> dialog.showModal());
        doc.getElementById("settings-close").addEventListener("click", e -> dialog.close());
        window.setMaximizeButton(maximize); // Windows 11 のスナップの配置

        window.addStateListener(s -> {
            boolean maximized = s.displayState() == WindowState.DisplayState.MAXIMIZED;
            root.getClassList().toggle("maximized", maximized);
            root.getClassList().toggle("inactive", !s.focused());
            maximize.setAttribute("title", maximized ? "元に戻す" : "最大化");
            state.setTextContent("窓の状態: " + s.displayState() + (s.focused() ? "・前面" : "・背面"));
        });
    }
}
