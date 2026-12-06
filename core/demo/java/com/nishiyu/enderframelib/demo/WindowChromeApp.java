package com.nishiyu.enderframelib.demo;

import com.nishiyu.enderframelib.api.dom.Document;
import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.common.StandaloneViewer;
import com.nishiyu.enderframelib.common.WindowControls;
import com.nishiyu.enderframelib.common.WindowState;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;

import java.util.ArrayList;
import java.util.List;

/**
 * 枠なしの窓で頁が自前の枠を描く見本（計画書 §3.8 M6c ②）。題の棒・閉じる・最小化・最大化のボタン・設定のモーダルは Web の標準の HTML と CSS
 * だけで書き、ボタンが窓を操作する処理と窓の状態での絵の切り替えは Java から窓の操作の口（{@link WindowControls}）で注入する。最大化のボタンを
 * OS へ示すので、Windows 11 ではその上でスナップの配置が出る。
 * <pre>
 * ./gradlew :core-desktop:runWindowChrome                                   窓で表示（枠なし・大きさを変えられる）
 * ./gradlew :core-desktop:runWindowChrome --args="--png out.png"            窓なしで PNG（窓の操作は何もしない）
 * </pre>
 */
public final class WindowChromeApp {
    private WindowChromeApp() {}

    public static final String PAGE = "core/demo/resources/window-chrome.html";

    public static void main(String[] args) throws Exception {
        List<String> a = new ArrayList<>(List.of(PAGE, "640", "420", "true", "--frameless"));
        a.addAll(List.of(args));
        StandaloneViewer.launch(a.toArray(new String[0]), WindowChromeApp::wire);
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
