package io.github.bulixengine.demo.svgimage;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.demo.DemoLaunch;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * SVG の {@code <image>} 要素の見本（BX-323B ②）: 固有の大きさ・寸法の省略・CSS の寸法・{@code preserveAspectRatio}・EXIF の向きと
 * {@code image-orientation}・画像としての SVG・変換・切り抜き・マスク・{@code <use>} を節ごとに並べ、最後の節は Java から属性を書き換えて試す。
 * 画像は頁と同じフォルダの PNG・JPEG（向きつき）・SVG（{@code ImageProvider.web(頁のフォルダ)} が読む）。
 * <pre>
 * ./gradlew :core-desktop:runSvgImage                                   窓で表示
 * ./gradlew :core-desktop:runSvgImage --args="--png out.png --after 1500"   窓なしで PNG
 * </pre>
 */
public final class SvgImageApp {
    private SvgImageApp() {}

    static final String PAGE = "core-demo/src/main/resources/svgimage/svgimage.html";
    /** 窓の大きさ（CSS px）。 */
    static final int WIDTH = 1140, HEIGHT = 900;

    public static void main(String[] args) throws Exception {
        DemoLaunch.open(PAGE, WIDTH, HEIGHT, args, SvgImageApp::wire);
    }

    /** 「試す」の節の状態（揃え・meet/slice/none・枠・画像・向き・回転・不透明度）。 */
    private static final class Playground {
        String align = "xMidYMid", mode = "meet", src = "photo.png";
        int w = 400, h = 180;
        boolean storedOrientation, faded;
        double angle;
        int spinTimer = -1;
    }

    static void wire(StandaloneHost view) {
        Document doc = view.document();
        Element image = doc.getElementById("play");
        Element frame = doc.getElementById("pvp");
        Element state = doc.getElementById("state");
        Playground p = new Playground();

        Runnable apply = () -> {
            int x = 280 - p.w / 2, y = 40; // 枠は svg の横の中央
            for (Element e : new Element[]{image, frame}) {
                e.setAttribute("x", String.valueOf(x));
                e.setAttribute("y", String.valueOf(y));
                e.setAttribute("width", String.valueOf(p.w));
                e.setAttribute("height", String.valueOf(p.h));
            }
            String par = p.mode.equals("none") ? "none" : p.align + " " + p.mode;
            image.setAttribute("preserveAspectRatio", par);
            image.setAttribute("href", p.src);
            image.setAttribute("style", "image-orientation: " + (p.storedOrientation ? "none" : "from-image"));
            image.setAttribute("opacity", p.faded ? "0.45" : "1");
            if (p.angle == 0) {
                image.removeAttribute("transform");
            } else {
                image.setAttribute("transform", String.format(Locale.ROOT, "rotate(%.1f %d %d)", p.angle, x + p.w / 2, y + p.h / 2));
            }
            state.setTextContent(String.format(Locale.ROOT,
                    "<image href=\"%s\" x=\"%d\" y=\"%d\" width=\"%d\" height=\"%d\"%n       preserveAspectRatio=\"%s\" opacity=\"%s\"%n       style=\"image-orientation: %s\"%s/>",
                    p.src, x, y, p.w, p.h, par, p.faded ? "0.45" : "1", p.storedOrientation ? "none" : "from-image",
                    p.angle == 0 ? "" : String.format(Locale.ROOT, " transform=\"rotate(%.0f …)\"", p.angle)));
        };

        choices(doc.getElementById("align"), "xMidYMid", v -> { p.align = v; apply.run(); });
        choices(doc.getElementById("mode"), "meet", v -> { p.mode = v; apply.run(); });
        choices(doc.getElementById("box"), "400 180", v -> {
            String[] wh = v.split(" ");
            p.w = Integer.parseInt(wh[0]);
            p.h = Integer.parseInt(wh[1]);
            apply.run();
        });
        choices(doc.getElementById("src"), "photo.png", v -> { p.src = v; apply.run(); });

        Element orient = doc.getElementById("orient");
        orient.addEventListener("click", e -> {
            p.storedOrientation = !p.storedOrientation;
            orient.setTextContent("image-orientation: " + (p.storedOrientation ? "none" : "from-image"));
            orient.getClassList().toggle("on", p.storedOrientation);
            apply.run();
        });
        Element fade = doc.getElementById("fadebtn");
        fade.addEventListener("click", e -> {
            p.faded = !p.faded;
            fade.setTextContent(p.faded ? "opacity 0.45" : "opacity 1");
            fade.getClassList().toggle("on", p.faded);
            apply.run();
        });
        Element spin = doc.getElementById("spin");
        spin.addEventListener("click", e -> {
            if (p.spinTimer >= 0) { // 止めて正立へ戻す
                view.timers().clearInterval(p.spinTimer);
                p.spinTimer = -1;
                p.angle = 0;
                spin.setTextContent("回す");
                spin.getClassList().remove("on");
            } else {
                p.spinTimer = view.timers().setInterval(() -> {
                    p.angle = (p.angle + 3) % 360;
                    apply.run();
                }, 33);
                spin.setTextContent("止める");
                spin.getClassList().add("on");
            }
            apply.run();
        });
        apply.run();
    }

    /** 容器 {@code group} の中のボタンを 1 つだけ選べる組にする（{@code data-v} の値を {@code pick} へ渡し、選んだボタンに {@code on}）。 */
    private static void choices(Element group, String initial, Consumer<String> pick) {
        List<Element> buttons = new ArrayList<>();
        for (Node n : group.querySelectorAll("button")) buttons.add((Element) n);
        for (Element b : buttons) {
            String v = b.getAttribute("data-v");
            b.getClassList().toggle("on", v.equals(initial));
            b.addEventListener("click", e -> {
                for (Element o : buttons) o.getClassList().toggle("on", o == b);
                pick.accept(v);
            });
        }
    }
}
