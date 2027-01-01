package io.github.bulixengine.demo.public_api_examples;

import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.button;
import static io.github.bulixengine.api.ui.UI.div;
import static io.github.bulixengine.api.ui.UI.h1;
import static io.github.bulixengine.api.ui.UI.id;
import static io.github.bulixengine.api.ui.UI.onClick;
import static io.github.bulixengine.api.ui.UI.p;
import static io.github.bulixengine.api.ui.UI.render;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.signal.WritableSignal;

/**
 * 公開 API だけで組む対話型のデスクトップアプリ（{@code View.Builder#openWindow(java.util.function.Consumer)}。BX-365I）。初期化は最初の表示の前に
 * 論理の側で 1 度だけ動くので、その中で DOM を組み・リスナーを登録すれば最初の表示から反映される。窓の実装（Windows は {@code bulix-desktop}、
 * 他の OS は {@code bulix-lwjgl}）をクラスパスに置いて {@code main} を動かす。
 */
public final class WindowSamples {
    private WindowSamples() {
    }

    /** 押すたびに ON と OFF が入れ替わるボタンの頁。 */
    public static final String POWER_PAGE = "<html><body style='margin:0'>"
            + "<button id='power' style='position:absolute;left:0;top:0;width:120px;height:40px'>OFF</button></body></html>";

    /** 電源のボタンを組む初期化: 押すと {@code active} の印を切り替え、文字を ON と OFF で替える。 */
    public static void power(View view) {
        Document document = view.window().getDocument();
        Element button = document.querySelector("#power");
        button.addEventListener("click", event -> {
            boolean on = button.getClassList().toggle("active");
            button.setTextContent(on ? "ON" : "OFF");
        });
    }

    /** 空の文書に Signals でカウンターを組む初期化（押すたびに数が 1 増える）。 */
    public static void counter(View view) {
        WritableSignal<Integer> count = signal(0);
        render(div(
                h1("Counter"),
                p(id("count"), "Count: ", count),
                button(id("increment"), onClick(e -> count.update(c -> c + 1)), "Increment")
        ), view.window().getDocument().getBody());
    }

    /** {@code power} で窓を開く（引数 {@code counter} ならカウンター）。窓を閉じると戻る。 */
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("counter")) {
            BulixEngine.empty().size(320, 200).openWindow(WindowSamples::counter);
        } else {
            BulixEngine.html(POWER_PAGE).size(400, 300).openWindow(WindowSamples::power);
        }
    }
}
