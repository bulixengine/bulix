package com.nishiyu.enderframelib.demo;

import com.nishiyu.enderframelib.api.dom.Document;
import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.common.StandaloneViewer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * イージングと動きを止めるボタン（{@code animation-play-state}。WCAG 2.2.2）の実証の頁（論文 PX/27 の目）。2 つの目を同じキーフレームで並べ、
 * 同じボタンで動かす: A は {@code linear} で、止める規則が瞳孔と瞼の両方を含む。B は {@code ease-in} で、止める規則から瞳孔が抜けている。
 * Light で 200 ms 後に両方の瞳孔が 0.3 s で縮み、2.7 s かけて開き直す（同じ時刻に始まり同じ時刻に終わるが、途中の大きさがイージングで違う。
 * A を ease-out にすると終わりの 0.2 s ほどが 1 px も動かず、先に終わって見えたので、終わりまで目に見えて動く linear にした）。
 * Pause で両方の目に {@code held} を付け、もう一度押すと止めた所から続く。Run script は Light 0 ms・Pause 1000 ms・Resume 2500 ms を流す。
 * 各目の下に瞳孔の算出値（{@code animation-play-state} と {@code transform} の倍率）を 50 ms ごとに出す。
 * <pre>
 * ./gradlew :core-desktop:runEyePause                          窓で表示
 * ./gradlew :core-desktop:runEyePause --args="--png out.png --after 1500"   窓なしで PNG
 * </pre>
 */
public final class EyePauseApp {
    private EyePauseApp() {}

    static final String PAGE = "core/demo/resources/eyepause.html";

    public static void main(String[] args) throws Exception {
        List<String> a = new ArrayList<>(List.of(PAGE, "760", "560", "true"));
        a.addAll(List.of(args));
        StandaloneViewer.launch(a.toArray(new String[0]), EyePauseApp::wire);
    }

    static void wire(StandaloneHost view) {
        Document doc = view.document();
        Element[] eyes = {doc.getElementById("eyeA"), doc.getElementById("eyeB")};
        Element[] pupils = {doc.getElementById("pupilA"), doc.getElementById("pupilB")};
        Element[] states = {doc.getElementById("stateA"), doc.getElementById("stateB")};
        Element hold = doc.getElementById("hold");

        Runnable light = () -> { // 押した時に外し、反射の遅れ 200 ms の後に付ける（押し直すと最初から）
            for (Element p : pupils) p.getClassList().remove("react");
            view.timers().setTimeout(() -> {
                for (Element p : pupils) p.getClassList().add("react");
            }, 200);
        };
        Runnable toggle = () -> {
            boolean held = !eyes[0].getClassList().contains("held");
            for (Element e : eyes) e.getClassList().toggle("held", held);
            hold.setTextContent(held ? "Resume" : "Pause");
        };

        doc.getElementById("light").addEventListener("click", e -> light.run());
        hold.addEventListener("click", e -> toggle.run());
        doc.getElementById("script").addEventListener("click", e -> {
            if (eyes[0].getClassList().contains("held")) toggle.run();
            light.run();
            view.timers().setTimeout(toggle, 1000);
            view.timers().setTimeout(toggle, 2500);
        });

        Runnable show = () -> {
            for (int i = 0; i < 2; i++) {
                var cs = doc.getComputedStyle(pupils[i]);
                String state = cs.getPropertyValue("animation-play-state");
                states[i].setTextContent("pupil animation-play-state: " + state + "\npupil scale: " + scale(cs.getPropertyValue("transform")));
                states[i].getClassList().toggle("paused", "paused".equals(state));
            }
        };
        show.run();
        view.timers().setInterval(show, 50);
    }

    /** {@code matrix(a, b, c, d, e, f)} の {@code a}（縦横同じ倍率）。{@code none} は 1。 */
    static String scale(String transform) {
        if (transform == null || !transform.startsWith("matrix(")) return "1.00";
        String a = transform.substring(7, transform.indexOf(','));
        return String.format(Locale.ROOT, "%.2f", Double.parseDouble(a.trim()));
    }
}
