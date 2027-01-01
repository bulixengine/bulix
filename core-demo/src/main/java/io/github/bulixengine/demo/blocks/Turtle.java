package io.github.bulixengine.demo.blocks;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import java.util.Locale;

/**
 * ステージの亀（{@code #turtle}）と描いた線。線は 1 本ずつ {@code .seg} の要素（幅が長さ、{@code transform: rotate} が向き）。
 * 向きは度で、0 が上、右回りが正。
 */
final class Turtle {
    static final int SIZE = 360;
    private static final String[] COLORS = {"#2563eb", "#dc2626", "#16a34a", "#9333ea", "#ea580c"};

    private final Document doc;
    private final Element stage;
    private final Element turtle;
    private double x, y, heading;
    private int color;

    Turtle(Document doc) {
        this.doc = doc;
        this.stage = doc.getElementById("stage");
        this.turtle = doc.getElementById("turtle");
        reset();
    }

    /** 線を消し、亀を真ん中で上向きに戻す。 */
    void reset() {
        for (var seg : stage.querySelectorAll(".seg")) ((Element) seg).remove();
        x = SIZE / 2.0;
        y = SIZE / 2.0;
        heading = 0;
        color = 0;
        place();
    }

    /** 1 つの命令を動かす（{@code repeat}・{@code end} は {@link Program#expand} が開いているので来ない）。 */
    void step(Program.Command c) {
        switch (c.op()) {
            case "move" -> move(c.arg());
            case "right" -> heading = (heading + c.arg()) % 360;
            case "left" -> heading = (heading - c.arg() + 360) % 360;
            case "pen" -> color = (color + 1) % COLORS.length;
            default -> { }
        }
        place();
    }

    private void move(int steps) {
        double rad = Math.toRadians(heading);
        double nx = x + steps * Math.sin(rad), ny = y - steps * Math.cos(rad);
        Element seg = doc.createElement("div");
        seg.setAttribute("class", "seg");
        var st = seg.getStyle();
        st.setProperty("left", px(x));
        st.setProperty("top", px(y - 1));
        st.setProperty("width", px(Math.abs(steps)));
        st.setProperty("background", COLORS[color]);
        st.setProperty("transform", "rotate(" + num(heading - 90 + (steps < 0 ? 180 : 0)) + "deg)");
        stage.insertBefore(seg, turtle); // 亀を線の上に描く
        x = nx;
        y = ny;
    }

    private void place() {
        var st = turtle.getStyle();
        st.setProperty("left", px(x - 9));
        st.setProperty("top", px(y - 9));
        st.setProperty("transform", "rotate(" + num(heading) + "deg)");
    }

    /** 線の数（試験が読む）。 */
    int segments() {
        return stage.querySelectorAll(".seg").getLength();
    }

    double x() { return x; }

    double y() { return y; }

    double heading() { return heading; }

    private static String px(double v) {
        return num(v) + "px";
    }

    private static String num(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
