package io.github.bulixengine.demo.showcase;

import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static io.github.bulixengine.demo.Dom.all;
import static io.github.bulixengine.api.ui.UI.className;
import static io.github.bulixengine.api.ui.UI.fragment;
import static io.github.bulixengine.api.ui.UI.render;
import static io.github.bulixengine.api.ui.UI.span;
import static io.github.bulixengine.demo.showcase.ShowcaseApp.fmt;
import static io.github.bulixengine.demo.showcase.ShowcaseApp.px;

/**
 * Showcase のポインタと入力の仕掛け: 機能のカードがポインタへ傾いて光を追い（{@link #tilt}）、CSS Lab のつまみの {@code input} から
 * 見本のスタイルと、それを書いた CSS の文を Java が書き換える（{@link Lab}）。
 */
final class ShowcaseLab {
    private ShowcaseLab() {}

    static void wire(Document doc, ShowcaseLog log, Random rnd) {
        for (Element card : all(doc, ".tilt")) tilt(card);
        new Lab(doc, log, rnd).wire();
    }

    /** カードをポインタの側へ傾け、カードの中の光をポインタへ置く。離れると戻る（戻りは CSS の transition）。 */
    private static void tilt(Element card) {
        Element spot = card.querySelector(".spot");
        card.addEventListener("mousemove", e -> {
            if (!(e instanceof MouseEvent m)) return;
            DOMRect r = card.getBoundingClientRect();
            double x = m.getClientX() - r.getLeft(), y = m.getClientY() - r.getTop();
            double rx = (0.5 - y / Math.max(1, r.getHeight())) * 12, ry = (x / Math.max(1, r.getWidth()) - 0.5) * 14;
            card.getStyle().setProperty("transform", "perspective(900px) rotateX(" + fmt(rx) + "deg) rotateY(" + fmt(ry) + "deg) translateY(-6px)");
            if (spot != null) spot.getStyle().setProperty("transform", "translate(" + px(x) + ", " + px(y) + ")");
        });
        card.addEventListener("mouseleave", e -> card.getStyle().removeProperty("transform"));
    }

    /** CSS Lab: つまみ 5 本と動きの切り替え。見本は #labObj、動きは包みの #labAnim、CSS の文は #labCode。 */
    private static final class Lab {
        private static final String[] SLIDERS = {"labRadius", "labRotate", "labScale", "labAngle", "labGlow"};
        private static final Map<String, String> TIMING = Map.of(
                "labFloat", "2.4s ease-in-out infinite", "labWobble", "1.6s ease-in-out infinite",
                "labSpin", "3s linear infinite", "labPulse", "1.4s ease-in-out infinite");

        private final Document doc;
        private final ShowcaseLog log;
        private final Random rnd;
        private final Element obj, anim, code;
        private io.github.bulixengine.api.ui.Mount codeMount;
        private final int[] value = {24, 0, 100, 135, 40};
        private String animation = "none";

        Lab(Document doc, ShowcaseLog log, Random rnd) {
            this.doc = doc;
            this.log = log;
            this.rnd = rnd;
            this.obj = doc.getElementById("labObj");
            this.anim = doc.getElementById("labAnim");
            this.code = doc.getElementById("labCode");
        }

        void wire() {
            for (int i = 0; i < SLIDERS.length; i++) {
                int slot = i;
                Element input = doc.getElementById(SLIDERS[i]);
                input.addEventListener("input", e -> {
                    value[slot] = parse(((io.github.bulixengine.api.form.HTMLInputElement) input).getValue(), value[slot]);
                    apply();
                });
                input.addEventListener("change", e -> log.add("input", "#" + SLIDERS[slot] + " = " + value[slot]));
            }
            List<Element> modes = all(doc, "[data-anim]");
            for (Element b : modes) {
                b.addEventListener("click", e -> {
                    animation = b.getDataset().get("anim");
                    for (Element other : modes) other.getClassList().toggle("on", other == b);
                    apply();
                });
            }
            doc.getElementById("labRandom").addEventListener("click", e -> randomize());
            apply();
        }

        private void randomize() {
            int[] min = {0, -180, 50, 0, 0}, max = {50, 180, 150, 360, 90};
            for (int i = 0; i < value.length; i++) {
                value[i] = min[i] + rnd.nextInt(max[i] - min[i] + 1);
                doc.getElementById(SLIDERS[i]).setAttribute("value", String.valueOf(value[i]));
            }
            apply();
        }

        /** 見本へスタイルを当て、同じ値で CSS の文を書き直す。 */
        private void apply() {
            String radius = value[0] + "%", rotate = value[1] + "deg", scale = fmt(value[2] / 100.0), angle = value[3] + "deg", glow = value[4] + "px";
            String transform = "rotate(" + rotate + ") scale(" + scale + ")";
            String background = "linear-gradient(" + angle + ", var(--a), var(--c))";
            String shadow = "0 0 " + glow + " var(--a-soft)";
            String animationValue = "none".equals(animation) ? "none" : animation + " " + TIMING.get(animation);
            var s = obj.getStyle();
            s.setProperty("border-radius", radius);
            s.setProperty("transform", transform);
            s.setProperty("background", background);
            s.setProperty("box-shadow", shadow);
            anim.getStyle().setProperty("animation", animationValue);
            setText("vRadius", radius);
            setText("vRotate", rotate);
            setText("vScale", scale);
            setText("vAngle", angle);
            setText("vGlow", glow);

            List<Object> lines = new ArrayList<>();
            lines.add(line(span(className("f"), "#labObj"), " {"));
            lines.add(decl("border-radius", radius));
            lines.add(decl("transform", transform));
            lines.add(decl("background", background));
            lines.add(decl("box-shadow", shadow));
            lines.add(decl("animation", animationValue));
            lines.add(line("}"));
            lines.add(line(span(className("c"), "/* set from Java: element.getStyle().setProperty(...) */")));
            if (codeMount == null) codeMount = render(fragment(lines), code);
            else codeMount.render(fragment(lines));
        }

        private void setText(String id, String text) {
            doc.getElementById(id).setTextContent(text);
        }

        private static Object decl(String prop, String value) {
            return line("  ", span(className("k"), prop), ": ", span(className(value.matches("[-0-9.].*") ? "n" : "s"), value), ";");
        }

        private static Object line(Object... parts) {
            Object[] items = new Object[parts.length + 1];
            items[0] = className("ln");
            System.arraycopy(parts, 0, items, 1, parts.length);
            return span(items);
        }

        private static int parse(String raw, int fallback) {
            try {
                return (int) Math.round(Double.parseDouble(raw.trim()));
            } catch (RuntimeException e) {
                return fallback;
            }
        }
    }
}
